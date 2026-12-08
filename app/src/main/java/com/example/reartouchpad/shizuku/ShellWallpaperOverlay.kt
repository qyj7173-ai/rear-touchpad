package com.example.reartouchpad.shizuku

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.util.Log
import android.view.Surface
import android.view.SurfaceControl

class ShellWallpaperOverlay(private val initialContext: Context?) {
    private var overlaySc: SurfaceControl? = null
    private var overlaySurface: Surface? = null
    private var currentBitmap: Bitmap? = null
    private var rearWakeLock: PowerManager.WakeLock? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val lock = Any()

    init {
        runCatching {
            Runtime.getRuntime().addShutdownHook(Thread {
                detach()
            })
        }
    }

    private fun resolveShellContext(): Context {
        if (initialContext != null && initialContext.packageName == "com.android.shell") {
            return initialContext
        }
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val at = activityThreadClass.getMethod("currentActivityThread").invoke(null)
            ?: activityThreadClass.getMethod("systemMain").invoke(null)
        val systemContext = activityThreadClass.getMethod("getSystemContext").invoke(at) as Context
        return systemContext.createPackageContext("com.android.shell", Context.CONTEXT_IGNORE_SECURITY)
    }

    private fun acquireRearWakeLock() {
        runCatching {
            if (rearWakeLock?.isHeld == true) {
                rearWakeLock?.release()
            }
            rearWakeLock = null
            val shellCtx = resolveShellContext()
            val pm = shellCtx.getSystemService(PowerManager::class.java) ?: return
            val newWakeLockMethod = PowerManager::class.java.getMethod(
                "newWakeLock",
                Int::class.javaPrimitiveType,
                String::class.java,
                Int::class.javaPrimitiveType
            )
            val wakeLock = newWakeLockMethod.invoke(
                pm,
                0x1000000a,
                "com.android.shell:RearTouchpad",
                1
            ) as PowerManager.WakeLock
            wakeLock.javaClass.getMethod(
                "setReferenceCounted",
                Boolean::class.javaPrimitiveType
            ).invoke(wakeLock, false)
            wakeLock.acquire()
            rearWakeLock = wakeLock
        }.onFailure { e ->
            Log.e("RearTouchpad", "acquireRearWakeLock failed: ${e.message}", e)
        }
    }

    private fun drawCurrentFrame() {
        val s = overlaySurface ?: return
        val canvas = s.lockCanvas(null)
        try {
            canvas.drawColor(Color.BLACK)
            val bmp = currentBitmap
            if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
                val w = 904f
                val h = 572f
                val scale = maxOf(w / bmp.width, h / bmp.height)
                matrix.reset()
                matrix.setScale(scale, scale)
                matrix.postTranslate((w - bmp.width * scale) * 0.5f, (h - bmp.height * scale) * 0.5f)
                canvas.drawBitmap(bmp, matrix, paint)
            }
        } finally {
            s.unlockCanvasAndPost(canvas)
        }
    }

    fun attach(wallpaperFd: ParcelFileDescriptor?, onStatus: (String) -> Unit) {
        val decoded = runCatching {
            wallpaperFd?.use { BitmapFactory.decodeFileDescriptor(it.fileDescriptor) }
        }.getOrNull()
        synchronized(lock) {
            if (currentBitmap != decoded) {
                currentBitmap?.recycle()
                currentBitmap = decoded
            }
            acquireRearWakeLock()
            if (overlaySc != null && overlaySurface != null) {
                runCatching { drawCurrentFrame() }
                return
            }
            try {
                val sc = SurfaceControl.Builder()
                    .setName("RearActiveOverlay")
                    .setBufferSize(904, 572)
                    .setOpaque(true)
                    .build()
                val smClass = Class.forName("android.os.ServiceManager")
                val binder = smClass.getMethod("getService", String::class.java)
                    .invoke(null, "accessibility") as IBinder
                val stubClass = Class.forName("android.view.accessibility.IAccessibilityManager\$Stub")
                val iam = stubClass.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
                iam.javaClass.getMethod(
                    "attachAccessibilityOverlayToDisplay",
                    Int::class.javaPrimitiveType,
                    SurfaceControl::class.java
                ).invoke(iam, 1, sc)

                val tx = SurfaceControl.Transaction()
                    .setVisibility(sc, true)
                    .setLayer(sc, Int.MAX_VALUE)
                tx.apply()
                tx.close()

                val surface = Surface(sc)
                overlaySc = sc
                overlaySurface = surface
                drawCurrentFrame()
                val msg = "背屏覆盖层已挂载 (Display 1, 904x572, 壁纸=${decoded != null})"
                Log.d("RearTouchpad", msg)
                onStatus(msg)
            } catch (e: Throwable) {
                val err = "背屏覆盖层挂载失败: ${e.javaClass.simpleName}: ${e.cause?.message ?: e.message}"
                Log.e("RearTouchpad", err, e)
                onStatus(err)
            }
        }
    }

    fun updateWallpaper(wallpaperFd: ParcelFileDescriptor?) {
        val decoded = runCatching {
            wallpaperFd?.use { BitmapFactory.decodeFileDescriptor(it.fileDescriptor) }
        }.getOrNull()
        synchronized(lock) {
            currentBitmap?.recycle()
            currentBitmap = decoded
            runCatching { drawCurrentFrame() }
        }
    }

    fun detach() {
        synchronized(lock) {
            runCatching {
                if (rearWakeLock?.isHeld == true) {
                    rearWakeLock?.release()
                }
            }
            rearWakeLock = null

            val sc = overlaySc
            val surf = overlaySurface
            overlaySc = null
            overlaySurface = null

            if (sc != null) {
                runCatching {
                    val tx = SurfaceControl.Transaction()
                        .setVisibility(sc, false)
                        .reparent(sc, null)
                    val syncApply = runCatching {
                        SurfaceControl.Transaction::class.java.getMethod(
                            "apply",
                            Boolean::class.javaPrimitiveType
                        )
                    }.getOrNull()
                    if (syncApply != null) {
                        syncApply.invoke(tx, true)
                    } else {
                        tx.apply()
                        Thread.sleep(60L)
                    }
                    tx.close()
                }
                runCatching { sc.release() }
            }
            runCatching { surf?.release() }
            currentBitmap?.recycle()
            currentBitmap = null
        }
    }
}
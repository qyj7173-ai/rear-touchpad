package com.example.reartouchpad.rear

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.WindowManager
import com.example.reartouchpad.data.TouchpadEventBus
import com.example.reartouchpad.model.TouchSample

class RearOverlayManager(
    private val context: Context,
    private val windowType: Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
    private val onTouchSample: (TouchSample) -> Unit
) {
    private var rearWindowManager: WindowManager? = null
    private var touchView: RearTouchView? = null
    private var currentWallpaperPath: String = ""

    fun findRearDisplay(): Display? {
        val dm = context.getSystemService(DisplayManager::class.java) ?: return null
        val presDisplays = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        return dm.getDisplay(1)
            ?: presDisplays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
            ?: dm.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
    }

    fun attach(wallpaperPath: String = currentWallpaperPath): Boolean {
        currentWallpaperPath = wallpaperPath
        if (touchView != null) {
            touchView?.setWallpaperPath(wallpaperPath)
            return true
        }
        val rearDisplay = findRearDisplay()
        if (rearDisplay == null) {
            TouchpadEventBus.logEvent("未检测到背屏 (Display 1)")
            return false
        }

        val resolution = "${rearDisplay.mode.physicalWidth}x${rearDisplay.mode.physicalHeight}"
        return try {
            // Android 14+ 严格要求通过 createWindowContext(rearDisplay, windowType, null) 绑定到副屏与对应窗口类型
            val windowContext = context.createWindowContext(
                rearDisplay,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                null
            )
            val wm = windowContext.getSystemService(WindowManager::class.java)
                ?: throw IllegalStateException("WindowManager is null")

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.OPAQUE
            ).apply {
                title = "RearTouchpadOverlay"
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }

            val view = RearTouchView(windowContext, onTouchSample).apply {
                setWallpaperPath(wallpaperPath)
            }
            wm.addView(view, params)
            rearWindowManager = wm
            touchView = view
            TouchpadEventBus.updateState {
                it.copy(isOverlayAttached = true, rearDisplayResolution = resolution)
            }
            TouchpadEventBus.logEvent("背屏覆盖层已挂载 (display=${rearDisplay.displayId}, $resolution)")
            true
        } catch (e: Throwable) {
            TouchpadEventBus.logEvent("挂载背屏覆盖层失败: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    fun updateWallpaper(path: String) {
        currentWallpaperPath = path
        touchView?.setWallpaperPath(path)
    }

    fun detach() {
        val view = touchView ?: return
        val wm = rearWindowManager
        runCatching { wm?.removeViewImmediate(view) }
        touchView = null
        rearWindowManager = null
        TouchpadEventBus.updateState { it.copy(isOverlayAttached = false) }
        TouchpadEventBus.logEvent("背屏覆盖层已卸载")
    }
}

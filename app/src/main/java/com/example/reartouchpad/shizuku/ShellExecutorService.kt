package com.example.reartouchpad.shizuku

import java.io.FileDescriptor
import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.BufferedReader
import java.io.InputStreamReader
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import android.os.IBinder

class ShellExecutorService(context: Context?) : IShellExecutor.Stub() {
    constructor() : this(null)

    private val wallpaperOverlay = ShellWallpaperOverlay(context)

    private var inputManagerInstance: Any? = null
    private var injectMethod: Method? = null
    private var setDisplayIdMotionMethod: Method? = null
    private var setDisplayIdKeyMethod: Method? = null

    @Volatile
    private var mainW: Float = 1220f
    @Volatile
    private var mainH: Float = 2656f
    private var deadzonePx = 0f
    private var sensitivity = 0f
    private var invertHorizontal = false

    private var eventFd: FileDescriptor? = null
    private var monitorProcess: Process? = null
    private var isMonitorRunning = false
    private var isMonitorStopped = false
    private val stopFlag = AtomicBoolean(false)
    private var currentSlot = 0
    private var lastX = 0f
    private var lastY = 0f
    private var activeSlots = mutableSetOf<Int>()
    private var startX = 0f
    private var startY = 0f
    private var wasActive = false
    private var isDragging = false
    private var edgeBackTriggered = false
    private var touchDownWallMs = 0L
    private var isRightEdgeStart = false
    private var ignoredMultiTouch = false
    private var injectDownUptime = 0L
    private var lastInjectUptime = 0L
    private var anchorX = 0f
    private var anchorY = 0f
    private var smoothX = 0f
    private var smoothY = 0f
    private var currentTargetX = 0f
    private var currentTargetY = 0f
    private var lastXValue = 0
    private var lastYValue = 0
    private var maxX = 90399
    private var maxY = 57199
    private var monitorThread: Thread? = null
    @Volatile
    private var activeCallback: ITouchEventCallback? = null
    @Volatile
    private var clientBinder: IBinder? = null
    @Volatile
    private var deathRecipient: IBinder.DeathRecipient? = null

    @Synchronized
    private fun ensureInputInjector(): Boolean {
        if (inputManagerInstance != null && injectMethod != null) return true
        return try {
            val clazz = runCatching {
                Class.forName("android.hardware.input.InputManagerGlobal")
            }.getOrElse {
                Class.forName("android.hardware.input.InputManager")
            }
            val instance = clazz.getMethod("getInstance").invoke(null) ?: return false
            inputManagerInstance = instance
            injectMethod = instance.javaClass.getMethod(
                "injectInputEvent",
                InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
            setDisplayIdMotionMethod = runCatching {
                MotionEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
            }.getOrNull()
            setDisplayIdKeyMethod = runCatching {
                KeyEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
            }.getOrNull()
            true
        } catch (e: Throwable) {
            Log.w("RearTouchpad", "Input injector not available: ${e.message}")
            false
        }
    }

    private fun injectMainTouch(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float) {
        if (!ensureInputInjector()) return
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x; this.y = y
            this.pressure = if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) 0f else 1f
            this.size = 1f
        })
        val ev = MotionEvent.obtain(downTime, eventTime, action, 1, props, coords, 0, 0, 1f, 1f, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        try {
            setDisplayIdMotionMethod?.invoke(ev, 0)
            injectMethod?.invoke(inputManagerInstance, ev, 0)
        } catch (e: Throwable) {
            Log.e("RearTouchpad", "Failed to inject touch event: ${e.cause?.message ?: e.message}")
        } finally {
            ev.recycle()
        }
    }

    private fun injectMainBackKey() {
        if (ensureInputInjector()) {
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(
                now,
                now,
                KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_BACK,
                0,
                0,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_KEYBOARD
            )
            setDisplayIdKeyMethod?.invoke(down, 0)
            injectMethod?.invoke(inputManagerInstance, down, 0)

            val up = KeyEvent(
                now,
                now,
                KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_BACK,
                0,
                0,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_KEYBOARD
            )
            setDisplayIdKeyMethod?.invoke(up, 0)
            injectMethod?.invoke(inputManagerInstance, up, 0)
        } else {
            Thread {
                try {
                    exec("input -d 0 keyevent 4")
                } catch (e: Exception) {
                    Log.e("RearTouchpad", "Failed to execute input command: ${e.message}")
                }
            }.start()
        }
    }

    override fun exec(command: String): String {
        return try {
            val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            val output = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                output.append(line).append("\n")
            }
            process.waitFor()
            output.toString()
        } catch (e: Exception) {
            Log.e("RearTouchpad", "Failed to execute command: ${e.message}")
            "Error: ${e.message}"
        }
    }

    private fun discoverRearTouchDevice(): Triple<String, Int, Int> {
        val out = exec("getevent -lp 2>/dev/null")
        var cur = ""; var matched = false; var dev = ""; var mx = 90399; var my = 57199
        val re = Regex("max\\s+(\\d+)")
        for (raw in out.lineSequence()) {
            val l = raw.trim()
            if (l.startsWith("add device")) {
                if (matched && dev.isNotEmpty()) break
                cur = l.substringAfter(":", "").trim(); matched = false
            } else if (l.startsWith("name:") && l.contains("Xiaomi_Touch_Input_1")) {
                matched = true; dev = cur
            } else if (matched) {
                if (l.contains("ABS_MT_POSITION_X") || l.startsWith("0035")) re.find(l)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { if (it > 0) mx = it }
                else if (l.contains("ABS_MT_POSITION_Y") || l.startsWith("0036")) re.find(l)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { if (it > 0) my = it }
            }
        }
        val finalDev = dev.ifEmpty { "/dev/input/event7" }
        Log.d("RearTouchpad", "Discovered rear touch: $finalDev (${mx}x${my})")
        return Triple(finalDev, mx, my)
    }

    override fun updateTouchConfig(deadzonePx: Float, sensitivity: Float, invertHorizontal: Boolean) {
        this.deadzonePx = deadzonePx
        this.sensitivity = sensitivity
        this.invertHorizontal = invertHorizontal
    }

    @Synchronized
    override fun startRearTouchMonitor(
        callback: ITouchEventCallback?,
        mainWidth: Int,
        mainHeight: Int,
        deadzonePx: Float,
        sensitivity: Float,
        invertHorizontal: Boolean,
        wallpaperFd: ParcelFileDescriptor?
    ) {
        stopRearTouchMonitor()
        stopFlag.set(false)
        activeSlots.clear()
        wasActive = false
        isDragging = false
        edgeBackTriggered = false
        ignoredMultiTouch = false
        mainW = mainWidth.toFloat()
        mainH = mainHeight.toFloat()
        this.deadzonePx = deadzonePx
        this.sensitivity = sensitivity
        this.invertHorizontal = invertHorizontal

        wallpaperOverlay.attach(wallpaperFd) { msg ->
            Log.d("RearTouchpad", msg)
            runCatching { callback?.onStatus(msg) }
        }

        activeCallback = callback

        callback?.asBinder()?.let { binder ->
            val recipient = IBinder.DeathRecipient {
                Log.w("RearTouchpad", "App process died, auto-detaching rear overlay and killing self")
                stopRearTouchMonitor()
                android.os.Process.killProcess(android.os.Process.myPid())
            }
            val linked = runCatching {
                binder.linkToDeath(recipient, 0)
                true
            }.getOrDefault(false)
            if (!linked) {
                stopRearTouchMonitor()
                return
            }
            clientBinder = binder
            deathRecipient = recipient
        }

        monitorThread = Thread {
            try {
                val myPid = android.os.Process.myPid()
                runCatching {
                    exec("ps -A -o PID,ARGS | while read p a rest; do if [ \"\$a\" = \"com.example.reartouchpad:touch_monitor\" ] && [ \"\$p\" != \"$myPid\" ]; then kill -15 \"\$p\" 2>/dev/null; fi; done; input -d 1 keyevent KEYCODE_WAKEUP")
                }
                Thread.sleep(150L)
                val (devicePath, discoveredMaxX, discoveredMaxY) = discoverRearTouchDevice()
                this.maxX = discoveredMaxX
                this.maxY = discoveredMaxY

                var fd: FileDescriptor? = null
                try {
                    fd = android.system.Os.open(devicePath, android.system.OsConstants.O_RDWR, 0)
                } catch (e: Exception) {
                    try {
                        fd = android.system.Os.open(devicePath, android.system.OsConstants.O_RDONLY, 0)
                    } catch (e2: Exception) {
                        fd = null
                    }
                }

                if (fd != null) {
                    eventFd = fd
                    try {
                        var grabbed = false
                        for (attempt in 1..3) {
                            val res = runCatching {
                                val libcore = Class.forName("libcore.io.Libcore")
                                val osObj = libcore.getDeclaredField("os").apply { isAccessible = true }.get(null)
                                val ioctlInt = osObj.javaClass.getMethod(
                                    "ioctlInt",
                                    FileDescriptor::class.java,
                                    Int::class.javaPrimitiveType
                                )
                                ioctlInt.invoke(osObj, fd, 0x40044590)
                                true
                            }
                            if (res.isSuccess) {
                                grabbed = true
                                break
                            } else {
                                val cause = res.exceptionOrNull()?.let { it.cause ?: it }
                                Log.w("RearTouchpad", "EVIOCGRAB attempt $attempt failed: ${cause?.javaClass?.simpleName}: ${cause?.message}")
                                if (attempt < 3) Thread.sleep(150L)
                            }
                        }
                        runCatching { callback?.onStatus("硬件背屏触控就绪: $devicePath (内核独占=$grabbed)") }
                        val bytes = ByteArray(24 * 16)
                        while (!stopFlag.get()) {
                            val n = android.system.Os.read(fd, bytes, 0, bytes.size)
                            if (n > 0) {
                                val buffer = ByteBuffer.wrap(bytes, 0, n).order(ByteOrder.LITTLE_ENDIAN)
                                for (i in 0 until n / 24) {
                                    val sec = buffer.long
                                    val usec = buffer.long
                                    val type = buffer.short.toInt() and 0xFFFF
                                    val code = buffer.short.toInt() and 0xFFFF
                                    val value = buffer.int

                                    when (type) {
                                        0x03 -> {
                                            when (code) {
                                                0x2f -> currentSlot = value
                                                0x39 -> if (value < 0) activeSlots.remove(currentSlot) else activeSlots.add(currentSlot)
                                                0x35 -> if (currentSlot == 0) lastX = value * 904f / maxX.coerceAtLeast(1)
                                                0x36 -> if (currentSlot == 0) lastY = value * 572f / maxY.coerceAtLeast(1)
                                            }
                                        }
                                        0x00 -> {
                                            if (code == 0x00) {
                                                handleFrame()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("RearTouchpad", "Error in monitor loop: ${e.message}")
                    } finally {
                        if (eventFd === fd) eventFd = null
                        runCatching { android.system.Os.close(fd) }
                    }
                }
            } catch (e: Exception) {
                Log.e("RearTouchpad", "Error in monitor thread: ${e.message}")
            }
        }.also { it.start() }
    }

    private fun handleFrame() {
        val count = activeSlots.size
        if (!wasActive && count > 0) {
            wasActive = true
            startX = lastX
            startY = lastY
            touchDownWallMs = System.currentTimeMillis()
            ignoredMultiTouch = count > 1
            isDragging = false
            isRightEdgeStart = (startX >= 740f)
            edgeBackTriggered = false
        } else if (wasActive && count > 0) {
            if (count > 1) {
                if (isDragging) {
                    injectMainTouch(injectDownUptime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, currentTargetX, currentTargetY)
                    isDragging = false
                }
                ignoredMultiTouch = true
            } else if (!ignoredMultiTouch) {
                if (isRightEdgeStart && !isDragging && !edgeBackTriggered) {
                    if ((startX - lastX) >= 48f && abs(lastY - startY) < 140f) {
                        edgeBackTriggered = true
                        injectMainBackKey()
                        activeCallback?.onStatus("背屏右侧左划 -> 主屏返回上一级")
                    }
                    if (edgeBackTriggered || abs(lastY - startY) < deadzonePx * 1.3f) {
                        return
                    }
                }
                if (!edgeBackTriggered) {
                    if (!isDragging && hypot((lastX - startX).toDouble(), (lastY - startY).toDouble()) >= deadzonePx) {
                        isDragging = true
                        injectDownUptime = SystemClock.uptimeMillis()
                        lastInjectUptime = injectDownUptime
                        anchorX = mainW * 0.50f
                        anchorY = mainH * 0.55f
                        injectMainTouch(injectDownUptime, SystemClock.uptimeMillis(), MotionEvent.ACTION_DOWN, anchorX, anchorY)
                        startX = lastX
                        startY = lastY
                        smoothX = lastX
                        smoothY = lastY
                        currentTargetX = anchorX
                        currentTargetY = anchorY
                    }
                    if (isDragging) {
                        smoothX += 0.32f * (lastX - smoothX)
                        smoothY += 0.32f * (lastY - smoothY)
                        if (SystemClock.uptimeMillis() - lastInjectUptime >= 10L) {
                            val mappedDx = if (invertHorizontal) -(smoothX - startX) else (smoothX - startX)
                            val mappedDy = smoothY - startY
                            val nextX = (anchorX + mappedDx * sensitivity).coerceIn(mainW * 0.12f, mainW * 0.88f)
                            val nextY = (anchorY + mappedDy * sensitivity).coerceIn(mainH * 0.10f, mainH * 0.90f)
                            if (hypot((nextX - currentTargetX).toDouble(), (nextY - currentTargetY).toDouble()) >= 2.0) {
                                currentTargetX = nextX
                                currentTargetY = nextY
                                lastInjectUptime = SystemClock.uptimeMillis()
                                injectMainTouch(injectDownUptime, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, currentTargetX, currentTargetY)
                            }
                        }
                    }
                }
            }
        } else if (wasActive && count == 0) {
            wasActive = false
            if (isDragging) {
                injectMainTouch(injectDownUptime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, currentTargetX, currentTargetY)
                isDragging = false
            } else if (!ignoredMultiTouch && !edgeBackTriggered && (System.currentTimeMillis() - touchDownWallMs) >= 750L) {
                runCatching { activeCallback?.onTouchSample(99, lastX, lastY, System.currentTimeMillis(), 1) }
            }
            ignoredMultiTouch = false
        }
    }

    override fun updateWallpaper(wallpaperFd: ParcelFileDescriptor?) {
        wallpaperOverlay.updateWallpaper(wallpaperFd)
    }

    @Synchronized
    override fun stopRearTouchMonitor() {
        val b = clientBinder
        val dr = deathRecipient
        if (b != null && dr != null) {
            runCatching { b.unlinkToDeath(dr, 0) }
        }
        clientBinder = null
        deathRecipient = null

        stopFlag.set(true)
        activeCallback = null
        wallpaperOverlay.detach()
        runCatching { eventFd?.let { android.system.Os.close(it) } }
        eventFd = null
        runCatching { monitorProcess?.destroyForcibly() }
        monitorProcess = null
        isMonitorRunning = false
        isMonitorStopped = true
        monitorThread?.interrupt()
        monitorThread = null
    }

    override fun destroy() {
        stopRearTouchMonitor()
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}
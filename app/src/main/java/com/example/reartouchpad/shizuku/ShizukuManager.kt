package com.example.reartouchpad.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import java.io.File

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

object ShizukuManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isBinderAlive = MutableStateFlow(false)
    val isBinderAlive: StateFlow<Boolean> = _isBinderAlive.asStateFlow()

    private val _hasPermission = MutableStateFlow(false)
    val hasPermission: StateFlow<Boolean> = _hasPermission.asStateFlow()

    private val _isMonitorConnected = MutableStateFlow(false)
    val isMonitorConnected: StateFlow<Boolean> = _isMonitorConnected.asStateFlow()

    private var isBindingMonitor = false
    private var initialized = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshState()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        _isBinderAlive.value = false
        _hasPermission.value = false
        _isMonitorConnected.value = false
        monitorExecutor = null
        monitorConnection = null
        monitorArgs = null
        isBindingMonitor = false
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { _, grantResult ->
            _hasPermission.value = grantResult == PackageManager.PERMISSION_GRANTED
        }

    fun init(context: Context) {
        if (initialized) {
            refreshState()
            return
        }
        initialized = true
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        refreshState()
    }

    fun refreshState() {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        _isBinderAlive.value = alive
        _hasPermission.value = alive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun requestPermission(requestCode: Int = 1001) {
        if (Shizuku.pingBinder() &&
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
        ) {
            Shizuku.requestPermission(requestCode)
        }
    }

    suspend fun enableAccessibilityViaShizuku(context: Context): Result<Unit> =
        execShellCommand(
            context,
            "cur=$(settings get secure enabled_accessibility_services); " +
                "target='com.example.reartouchpad/.injector.RearAccessibilityService'; " +
                "if [ \"\$cur\" = \"null\" ] || [ -z \"\$cur\" ]; then " +
                "settings put secure enabled_accessibility_services \"\$target\"; " +
                "elif ! echo \"\$cur\" | grep -q \"\$target\"; then " +
                "settings put secure enabled_accessibility_services \"\$cur:\$target\"; fi; " +
                "settings put secure accessibility_enabled 1"
        ).map { }

    suspend fun execShellCommand(context: Context, command: String): Result<String> =
        suspendCancellableCoroutine { cont ->
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, ShellExecutorService::class.java.name)
            )
                .daemon(false)
                .processNameSuffix("shell")
                .debuggable(false)
                .version(1)

            lateinit var connection: ServiceConnection
            connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    val executor = IShellExecutor.Stub.asInterface(service)
                    scope.launch {
                        val result = runCatching {
                            executor.exec(command)
                        }
                        runCatching { Shizuku.unbindUserService(args, connection, true) }
                        runCatching { executor.destroy() }
                        if (cont.isActive) cont.resume(result)
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    if (cont.isActive) {
                        cont.resume(Result.failure(IllegalStateException("Shizuku UserService disconnected")))
                    }
                }
            }

            try {
                Shizuku.bindUserService(args, connection)
            } catch (e: Throwable) {
                if (cont.isActive) cont.resume(Result.failure(e))
            }
        }

    private var monitorArgs: Shizuku.UserServiceArgs? = null
    private var monitorConnection: ServiceConnection? = null
    private var monitorExecutor: IShellExecutor? = null

    private fun openWallpaperFd(path: String): ParcelFileDescriptor? {
        if (path.isBlank()) return null
        val f = File(path)
        if (!f.exists()) return null
        return runCatching { ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
    }

    @Synchronized
    fun startRearTouchMonitor(
        context: Context,
        mainWidth: Int,
        mainHeight: Int,
        deadzonePx: Float,
        sensitivity: Float,
        invertHorizontal: Boolean,
        wallpaperPath: String,
        onTouchSample: (action: Int, xPx: Float, yPx: Float, timestampMs: Long, pointerCount: Int) -> Unit,
        onStatus: (String) -> Unit
    ) {
        if (isBindingMonitor || _isMonitorConnected.value) {
            return
        }
        if (!isBinderAlive.value || !hasPermission.value) {
            onStatus("Shizuku 未就绪，无法监听硬件背屏触控")
            return
        }
        isBindingMonitor = true

        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShellExecutorService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("touch_monitor")
            .debuggable(false)
            .version(6)

        val callback = object : ITouchEventCallback.Stub() {
            override fun onTouchSample(
                action: Int,
                xPx: Float,
                yPx: Float,
                timestampMs: Long,
                pointerCount: Int
            ) {
                onTouchSample(action, xPx, yPx, timestampMs, pointerCount)
            }

            override fun onStatus(message: String?) {
                if (!message.isNullOrBlank()) onStatus(message)
            }
        }

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                runCatching {
                    service?.linkToDeath({
                        monitorExecutor = null
                        _isMonitorConnected.value = false
                        isBindingMonitor = false
                    }, 0)
                }
                val exec = IShellExecutor.Stub.asInterface(service)
                monitorExecutor = exec
                val pfd = openWallpaperFd(wallpaperPath)
                try {
                    runCatching {
                        exec.startRearTouchMonitor(
                            callback,
                            mainWidth,
                            mainHeight,
                            deadzonePx,
                            sensitivity,
                            invertHorizontal,
                            pfd
                        )
                    }.onSuccess {
                        _isMonitorConnected.value = true
                    }.onFailure {
                        _isMonitorConnected.value = false
                        onStatus("启动 Shizuku 背屏触控监听失败: ${it.message}")
                    }
                } finally {
                    runCatching { pfd?.close() }
                }
                isBindingMonitor = false
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                monitorExecutor = null
                _isMonitorConnected.value = false
                isBindingMonitor = false
                onStatus("Shizuku 背屏触控监听已断开")
            }
        }

        runCatching {
            Shizuku.bindUserService(args, connection)
        }.onFailure {
            isBindingMonitor = false
            onStatus("绑定 Shizuku 触控服务失败: ${it.message}")
        }

        monitorArgs = args
        monitorConnection = connection
    }

    fun updateTouchConfig(deadzonePx: Float, sensitivity: Float, invertHorizontal: Boolean) {
        runCatching {
            monitorExecutor?.updateTouchConfig(deadzonePx, sensitivity, invertHorizontal)
        }
    }

    fun updateWallpaper(wallpaperPath: String) {
        val exec = monitorExecutor ?: return
        val pfd = openWallpaperFd(wallpaperPath)
        try {
            runCatching { exec.updateWallpaper(pfd) }
        } finally {
            runCatching { pfd?.close() }
        }
    }

    @Synchronized
    fun stopRearTouchMonitor() {
        val exec = monitorExecutor
        val args = monitorArgs
        val conn = monitorConnection
        monitorExecutor = null
        monitorConnection = null
        monitorArgs = null
        _isMonitorConnected.value = false
        isBindingMonitor = false

        runCatching { exec?.stopRearTouchMonitor() }
        if (args != null && conn != null) {
            runCatching {
                if (Shizuku.pingBinder()) {
                    Shizuku.unbindUserService(args, conn, true)
                }
            }
        }
        runCatching { exec?.destroy() }
    }
}
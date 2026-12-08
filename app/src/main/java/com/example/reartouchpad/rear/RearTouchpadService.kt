package com.example.reartouchpad.rear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.view.WindowManager
import com.example.reartouchpad.agent.DefaultAgentTriggerHandler
import com.example.reartouchpad.data.TouchpadEventBus
import com.example.reartouchpad.data.TouchpadRepository
import com.example.reartouchpad.injector.RearAccessibilityService
import com.example.reartouchpad.shizuku.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class RearTouchpadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var agentHandler: DefaultAgentTriggerHandler
    private val isScreenInteractive = MutableStateFlow(true)
    private var receiverRegistered = false
    private var lastWallpaperPath: String? = null

    private data class MonitorTrigger(
        val wantTouchActive: Boolean,
        val shizukuReady: Boolean,
        val monitorConnected: Boolean,
        val screenInteractive: Boolean
    )

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive.value = false
                }
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive.value = true
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        TouchpadRepository.init(this)
        ShizukuManager.init(this)
        agentHandler = DefaultAgentTriggerHandler(this)
        isScreenInteractive.value = getSystemService(PowerManager::class.java)?.isInteractive ?: true

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenStateReceiver, filter)
        receiverRegistered = true

        createNotificationChannel()
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("背屏触控板运行中")
            .setContentText("正在接管背屏触控 (1:1实时跟手)")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()

        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        TouchpadEventBus.updateState { it.copy(isServiceRunning = true) }

        serviceScope.launch {
            val fgPkgFlow = TouchpadEventBus.runtimeState
                .map { it.activeForegroundPackage }
                .distinctUntilChanged()

            val connAndScreenFlow = combine(
                ShizukuManager.isMonitorConnected,
                isScreenInteractive
            ) { connected, interactive ->
                connected to interactive
            }.distinctUntilChanged()

            combine(
                TouchpadRepository.configFlow,
                fgPkgFlow,
                ShizukuManager.isBinderAlive,
                ShizukuManager.hasPermission,
                connAndScreenFlow
            ) { config, fgPkg, binderAlive, hasPerm, (monitorConnected, interactive) ->
                val wantOverlay = config.isMasterEnabled &&
                    (!config.whitelistModeEnabled || fgPkg in config.whitelistedPackages)
                val shizukuReady = binderAlive && hasPerm
                MonitorTrigger(
                    wantTouchActive = wantOverlay && interactive,
                    shizukuReady = shizukuReady,
                    monitorConnected = monitorConnected,
                    screenInteractive = interactive
                )
            }.distinctUntilChanged().collectLatest { trigger ->
                if (!trigger.wantTouchActive) {
                    stopHardwareMonitor()
                } else if (!trigger.shizukuReady) {
                    TouchpadEventBus.logEvent("等待 Shizuku 就绪...")
                } else if (!trigger.monitorConnected) {
                    while (!ShizukuManager.isMonitorConnected.value) {
                        startHardwareMonitor()
                        delay(1500L)
                    }
                }
            }
        }

        serviceScope.launch {
            TouchpadRepository.configFlow.collectLatest { cfg ->
                if (ShizukuManager.isMonitorConnected.value) {
                    val density = resources.displayMetrics.density
                    ShizukuManager.updateTouchConfig(
                        deadzonePx = cfg.deadzoneDp * density,
                        sensitivity = cfg.touchSensitivity,
                        invertHorizontal = cfg.invertHorizontalAxis
                    )
                    if (lastWallpaperPath != null && lastWallpaperPath != cfg.wallpaperPath) {
                        ShizukuManager.updateWallpaper(cfg.wallpaperPath)
                    }
                }
                lastWallpaperPath = cfg.wallpaperPath
            }
        }
    }

    private fun startHardwareMonitor() {
        val wm = getSystemService(WindowManager::class.java)
        val bounds = wm?.currentWindowMetrics?.bounds
        val mainW = bounds?.width() ?: 1220
        val mainH = bounds?.height() ?: 2656
        val cfg = TouchpadRepository.configFlow.value
        val density = resources.displayMetrics.density

        ShizukuManager.startRearTouchMonitor(
            context = this,
            mainWidth = mainW,
            mainHeight = mainH,
            deadzonePx = cfg.deadzoneDp * density,
            sensitivity = cfg.touchSensitivity,
            invertHorizontal = cfg.invertHorizontalAxis,
            wallpaperPath = cfg.wallpaperPath,
            onTouchSample = { action, _, _, timestampMs, _ ->
                if (action == 99) {
                    serviceScope.launch {
                        agentHandler.onLongPressTriggered(timestampMs)
                    }
                }
            },
            onStatus = { msg ->
                if (msg.contains("已挂载")) {
                    TouchpadEventBus.updateState {
                        it.copy(isOverlayAttached = true, rearDisplayResolution = "904x572")
                    }
                }
                TouchpadEventBus.logEvent(msg)
            }
        )
    }

    private fun stopHardwareMonitor() {
        ShizukuManager.stopRearTouchMonitor()
        TouchpadEventBus.updateState { it.copy(isOverlayAttached = false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TouchpadEventBus.updateState { it.copy(isServiceRunning = true) }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        TouchpadEventBus.logEvent("App 已关闭，自动卸载背屏覆盖层")
        TouchpadEventBus.updateState { it.copy(isServiceRunning = false, isOverlayAttached = false) }
        RearAccessibilityService.instance?.detachWallpaperOverlay()
        stopHardwareMonitor()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenStateReceiver) }
            receiverRegistered = false
        }
        TouchpadEventBus.updateState { it.copy(isServiceRunning = false, isOverlayAttached = false) }
        RearAccessibilityService.instance?.detachWallpaperOverlay()
        stopHardwareMonitor()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "背屏触控板服务",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "rear_touchpad_channel"
        private const val NOTIFICATION_ID = 1001
    }
}
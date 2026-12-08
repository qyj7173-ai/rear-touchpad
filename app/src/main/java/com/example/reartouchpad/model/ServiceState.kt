package com.example.reartouchpad.model

import java.util.*

data class TouchpadRuntimeState(
    val isServiceRunning: Boolean = false,
    val isOverlayAttached: Boolean = false,
    val rearDisplayResolution: String = "未检测",
    val activeForegroundPackage: String = "",
    val recentLogs: List<String> = emptyList()
)

data class PermissionStatus(
    val hasOverlayPermission: Boolean = false,
    val hasAccessibilityPermission: Boolean = false,
    val isShizukuAvailable: Boolean = false,
    val hasShizukuPermission: Boolean = false,
    val hasNotificationPermission: Boolean = false
)
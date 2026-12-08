package com.example.reartouchpad.model

/**
 * TouchpadConfig holds configuration parameters for touchpad behavior.
 */
data class TouchpadConfig(
    val isMasterEnabled: Boolean = false,
    val deadzoneDp: Float = 30f,
    val minFlingDistanceDp: Float = 45f,
    val minFlingVelocityDpPerSec: Float = 250f,
    val invertHorizontalAxis: Boolean = true,
    val doubleTapTimeoutMs: Long = 260L,
    val longPressTimeoutMs: Long = 800L,
    val swipeDurationMs: Long = 160L,
    val whitelistModeEnabled: Boolean = false,
    val whitelistedPackages: Set<String> = setOf("com.ss.android.ugc.aweme"),
    val wallpaperPath: String = "",
    val touchSensitivity: Float = 1.8f
)
package com.example.reartouchpad.data

import android.content.Context
import android.content.SharedPreferences
import com.example.reartouchpad.model.TouchpadConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object TouchpadRepository {
    private var prefs: SharedPreferences? = null
    private val _configFlow = MutableStateFlow(TouchpadConfig())
    val configFlow: StateFlow<TouchpadConfig> = _configFlow.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences("reartouchpad_prefs", Context.MODE_PRIVATE)
        prefs = sp
        val defaultCfg = TouchpadConfig()
        _configFlow.value = TouchpadConfig(
            isMasterEnabled = sp.getBoolean("isMasterEnabled", defaultCfg.isMasterEnabled),
            deadzoneDp = sp.getFloat("deadzoneDp", defaultCfg.deadzoneDp),
            minFlingDistanceDp = sp.getFloat("minFlingDistanceDp", defaultCfg.minFlingDistanceDp),
            minFlingVelocityDpPerSec = sp.getFloat("minFlingVelocityDpPerSec", defaultCfg.minFlingVelocityDpPerSec),
            invertHorizontalAxis = sp.getBoolean("invertHorizontalAxis", defaultCfg.invertHorizontalAxis),
            doubleTapTimeoutMs = sp.getLong("doubleTapTimeoutMs", defaultCfg.doubleTapTimeoutMs),
            longPressTimeoutMs = sp.getLong("longPressTimeoutMs", defaultCfg.longPressTimeoutMs),
            swipeDurationMs = sp.getLong("swipeDurationMs", defaultCfg.swipeDurationMs),
            whitelistModeEnabled = sp.getBoolean("whitelistModeEnabled", defaultCfg.whitelistModeEnabled),
            whitelistedPackages = sp.getStringSet("whitelistedPackages", defaultCfg.whitelistedPackages)
                ?.toSet() ?: defaultCfg.whitelistedPackages,
            wallpaperPath = sp.getString("wallpaperPath", defaultCfg.wallpaperPath) ?: "",
            touchSensitivity = sp.getFloat("touchSensitivity", defaultCfg.touchSensitivity)
        )
    }

    fun updateConfig(transform: (TouchpadConfig) -> TouchpadConfig) {
        val updated = transform(_configFlow.value)
        _configFlow.value = updated
        prefs?.edit()?.apply {
            putBoolean("isMasterEnabled", updated.isMasterEnabled)
            putFloat("deadzoneDp", updated.deadzoneDp)
            putFloat("minFlingDistanceDp", updated.minFlingDistanceDp)
            putFloat("minFlingVelocityDpPerSec", updated.minFlingVelocityDpPerSec)
            putBoolean("invertHorizontalAxis", updated.invertHorizontalAxis)
            putLong("doubleTapTimeoutMs", updated.doubleTapTimeoutMs)
            putLong("longPressTimeoutMs", updated.longPressTimeoutMs)
            putLong("swipeDurationMs", updated.swipeDurationMs)
            putBoolean("whitelistModeEnabled", updated.whitelistModeEnabled)
            putStringSet("whitelistedPackages", updated.whitelistedPackages)
            putString("wallpaperPath", updated.wallpaperPath)
            putFloat("touchSensitivity", updated.touchSensitivity)
            apply()
        }
    }
}

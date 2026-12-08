package com.example.reartouchpad.injector

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.example.reartouchpad.data.TouchpadEventBus
import com.example.reartouchpad.data.TouchpadRepository

class RearAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        TouchpadRepository.init(this)
        TouchpadEventBus.logEvent("无障碍服务已连接 (白名单监听就绪)")
    }

    fun detachWallpaperOverlay() {
        TouchpadEventBus.updateState { it.copy(isOverlayAttached = false) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui" ||
            pkg == "com.xiaomi.subscreencenter" ||
            pkg.contains("inputmethod", ignoreCase = true)
        ) {
            return
        }
        TouchpadEventBus.updateState { it.copy(activeForegroundPackage = pkg) }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: RearAccessibilityService? = null
    }
}
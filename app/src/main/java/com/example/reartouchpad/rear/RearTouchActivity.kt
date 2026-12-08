package com.example.reartouchpad.rear

import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.os.BundleCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.reartouchpad.rear.RearTouchView
import com.example.reartouchpad.model.TouchSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class RearTouchActivity : ComponentActivity() {

    companion object {
        const val ACTION_CLOSE_REAR = "com.example.reartouchpad.ACTION_CLOSE_REAR"
        const val ACTION_UPDATE_WALLPAPER = "com.example.reartouchpad.ACTION_UPDATE_WALLPAPER"
        const val EXTRA_WALLPAPER_PATH = "wallpaperPath"
    }

    private lateinit var touchView: RearTouchView
    private var receiver: BroadcastReceiver? = null
    private var lifecycleJob: Job = Job()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        touchView = RearTouchView(this) { /* 吞掉触摸事件，阻止穿透到小米背屏桌面与拍照手势 */ }
        val wallpaperPath = intent.getStringExtra(EXTRA_WALLPAPER_PATH) ?: ""
        touchView.setWallpaperPath(wallpaperPath)
        setContentView(touchView)

        registerReceiver()

        lifecycleScope.launch {
            delay(1500L)
            if (display?.displayId != 1) {
                finishAndRemoveTask()
            }
        }
    }

    private fun registerReceiver() {
        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    ACTION_CLOSE_REAR -> finishAndRemoveTask()
                    ACTION_UPDATE_WALLPAPER -> {
                        val path = intent.getStringExtra(EXTRA_WALLPAPER_PATH) ?: ""
                        touchView.setWallpaperPath(path)
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(ACTION_CLOSE_REAR)
            addAction(ACTION_UPDATE_WALLPAPER)
        }

        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val wallpaperPath = intent.getStringExtra(EXTRA_WALLPAPER_PATH) ?: ""
        touchView.setWallpaperPath(wallpaperPath)
    }

    override fun onDestroy() {
        super.onDestroy()
        lifecycleJob.cancel()
        receiver?.let { unregisterReceiver(it) }
    }
}
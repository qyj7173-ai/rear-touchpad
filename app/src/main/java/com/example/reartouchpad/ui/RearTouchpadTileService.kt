package com.example.reartouchpad.ui

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.reartouchpad.data.TouchpadRepository
import com.example.reartouchpad.injector.RearAccessibilityService
import com.example.reartouchpad.rear.RearTouchpadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class RearTouchpadTileService : TileService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartListening() {
        super.onStartListening()
        TouchpadRepository.init(this)
        updateTileState(TouchpadRepository.configFlow.value.isMasterEnabled)
    }

    override fun onClick() {
        super.onClick()
        TouchpadRepository.init(this)
        val nextEnabled = !TouchpadRepository.configFlow.value.isMasterEnabled
        TouchpadRepository.updateConfig { it.copy(isMasterEnabled = nextEnabled) }
        updateTileState(nextEnabled)
        if (nextEnabled) {
            startForegroundService(Intent(this, RearTouchpadService::class.java))
        } else {
            RearAccessibilityService.instance?.detachWallpaperOverlay()
            stopService(Intent(this, RearTouchpadService::class.java))
        }
    }

    private fun updateTileState(enabled: Boolean) {
        qsTile?.let { tile ->
            tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.updateTile()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}

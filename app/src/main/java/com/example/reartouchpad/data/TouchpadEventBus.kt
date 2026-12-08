package com.example.reartouchpad.data

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import com.example.reartouchpad.model.TouchpadAction
import com.example.reartouchpad.model.TouchpadRuntimeState
import kotlinx.coroutines.flow.*

object TouchpadEventBus {
    private val _actions = MutableSharedFlow<TouchpadAction>(extraBufferCapacity = 32)
    val actions: SharedFlow<TouchpadAction> = _actions

    private val _runtimeState = MutableStateFlow(TouchpadRuntimeState())
    val runtimeState: StateFlow<TouchpadRuntimeState> = _runtimeState

    fun emitAction(action: TouchpadAction) {
        _actions.tryEmit(action)
    }

    fun updateState(transform: (TouchpadRuntimeState) -> TouchpadRuntimeState) {
        _runtimeState.value = transform(_runtimeState.value)
    }

    fun logEvent(message: String) {
        Log.d("RearTouchpad", message)
        val currentTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val newLogEntry = "$currentTime - $message"
        val updatedLogs = listOf(newLogEntry) + _runtimeState.value.recentLogs.take(19)
        updateState {
            it.copy(recentLogs = updatedLogs)
        }
    }
}
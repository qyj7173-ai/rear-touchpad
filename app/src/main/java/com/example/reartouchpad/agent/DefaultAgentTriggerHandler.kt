package com.example.reartouchpad.agent

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager

class DefaultAgentTriggerHandler(
    private val context: Context,
    private val onDebugLog: (String) -> Unit = {}
) : RearAgentCallback {
    override fun onLongPressTriggered(timestampMs: Long) {
        // 触发短震动反馈
        val vibratorManager = context.getSystemService(VibratorManager::class.java)
        val vibrator = vibratorManager?.defaultVibrator
        vibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))

        // 记录调试日志
        onDebugLog("LongPressAgentTrigger @ $timestampMs")

        // TODO: 后续可扩展对接本地/远程 AI Agent 的逻辑，不引入任何网络或大模型依赖
    }
}
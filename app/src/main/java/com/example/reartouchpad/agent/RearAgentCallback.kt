package com.example.reartouchpad.agent

/**
 * 用于长按 800ms 触发预留 AI Agent 回调钩子
 */
interface RearAgentCallback {
    fun onLongPressTriggered(timestampMs: Long)
}
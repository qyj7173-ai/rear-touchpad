package com.example.reartouchpad.gesture

import com.example.reartouchpad.model.TouchSample
import com.example.reartouchpad.model.TouchpadAction
import com.example.reartouchpad.model.TouchpadConfig
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 纯 Kotlin 背屏手势识别与防误触状态机。
 */
class GestureMappingEngine {

    private enum class State {
        IDLE,
        TRACKING,
        LONG_PRESSED,
        IGNORED
    }

    private var state: State = State.IDLE
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var downTimeMs: Long = 0L
    private var maxDistanceDp: Float = 0f

    private var lastTapUpTimeMs: Long = 0L
    private var lastTapUpX: Float = 0f
    private var lastTapUpY: Float = 0f
    private var hasLastTap: Boolean = false

    fun onTouchSample(
        sample: TouchSample,
        density: Float,
        config: TouchpadConfig
    ): TouchpadAction? {
        val safeDensity = if (density > 0f) density else 1f

        if (sample.pointerCount > 1 && state != State.IDLE) {
            state = State.IGNORED
        }

        return when (sample.action) {
            ACTION_DOWN -> {
                if (sample.pointerCount > 1) {
                    state = State.IGNORED
                    return null
                }
                state = State.TRACKING
                downX = sample.xPx
                downY = sample.yPx
                downTimeMs = sample.timestampMs
                maxDistanceDp = 0f
                null
            }

            ACTION_POINTER_DOWN -> {
                state = State.IGNORED
                null
            }

            ACTION_MOVE -> {
                if (state != State.TRACKING) return null
                val distDp = hypot(
                    ((sample.xPx - downX) / safeDensity).toDouble(),
                    ((sample.yPx - downY) / safeDensity).toDouble()
                ).toFloat()
                if (distDp > maxDistanceDp) {
                    maxDistanceDp = distDp
                }
                val elapsedMs = sample.timestampMs - downTimeMs
                if (elapsedMs >= config.longPressTimeoutMs &&
                    maxDistanceDp < config.deadzoneDp * 0.6f
                ) {
                    state = State.LONG_PRESSED
                    hasLastTap = false
                    return TouchpadAction.LongPressAgentTrigger
                }
                null
            }

            ACTION_UP -> {
                val prevState = state
                state = State.IDLE
                if (prevState != State.TRACKING) {
                    return null
                }

                val dxDp = (sample.xPx - downX) / safeDensity
                val dyDp = (sample.yPx - downY) / safeDensity
                val totalDistDp = hypot(dxDp.toDouble(), dyDp.toDouble()).toFloat()
                if (totalDistDp > maxDistanceDp) {
                    maxDistanceDp = totalDistDp
                }
                val durationMs = (sample.timestampMs - downTimeMs).coerceAtLeast(1L)

                // 1. 双击判定：轻触（位移 < deadzoneDp * 0.6f 且按压 < 220ms）
                if (maxDistanceDp < config.deadzoneDp * 0.6f && durationMs < 220L) {
                    if (hasLastTap) {
                        val gapMs = sample.timestampMs - lastTapUpTimeMs
                        val tapDistDp = hypot(
                            ((sample.xPx - lastTapUpX) / safeDensity).toDouble(),
                            ((sample.yPx - lastTapUpY) / safeDensity).toDouble()
                        ).toFloat()
                        if (gapMs <= config.doubleTapTimeoutMs && tapDistDp < 40f) {
                            hasLastTap = false
                            return TouchpadAction.DoubleTapCenter
                        }
                    }
                    hasLastTap = true
                    lastTapUpTimeMs = sample.timestampMs
                    lastTapUpX = sample.xPx
                    lastTapUpY = sample.yPx
                    return null
                }

                hasLastTap = false

                // 2. 死区过滤
                if (totalDistDp < config.deadzoneDp) {
                    return null
                }

                // 3. 四向惯性滑动判定
                val velocityDpPerSec = totalDistDp * 1000f / durationMs
                if (totalDistDp < config.minFlingDistanceDp ||
                    velocityDpPerSec < config.minFlingVelocityDpPerSec
                ) {
                    return null
                }

                val intensity = ((totalDistDp - config.minFlingDistanceDp) / 150f).coerceIn(0.2f, 1.0f)
                return if (abs(dxDp) > abs(dyDp) * 1.15f) {
                    if (config.invertHorizontalAxis) {
                        if (dxDp > 0f) TouchpadAction.SwipeLeft(intensity)
                        else TouchpadAction.SwipeRight(intensity)
                    } else {
                        if (dxDp > 0f) TouchpadAction.SwipeRight(intensity)
                        else TouchpadAction.SwipeLeft(intensity)
                    }
                } else {
                    if (dyDp < 0f) TouchpadAction.SwipeUp(intensity)
                    else TouchpadAction.SwipeDown(intensity)
                }
            }

            ACTION_CANCEL -> {
                state = State.IDLE
                hasLastTap = false
                null
            }

            else -> null
        }
    }

    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
        const val ACTION_POINTER_DOWN = 5
    }
}

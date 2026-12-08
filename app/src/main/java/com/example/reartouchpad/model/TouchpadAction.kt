package com.example.reartouchpad.model

/**
 * 表示触控板的用户操作动作。
 */
sealed interface TouchpadAction {
    /**
     * 表示向上滑动操作。
     * @property intensity 滑动强度，范围 [0.0, 1.0]
     */
    data class SwipeUp(val intensity: Float) : TouchpadAction

    /**
     * 表示向下滑动操作。
     * @property intensity 滑动强度，范围 [0.0, 1.0]
     */
    data class SwipeDown(val intensity: Float) : TouchpadAction

    /**
     * 表示向左滑动操作。
     * @property intensity 滑动强度，范围 [0.0, 1.0]
     */
    data class SwipeLeft(val intensity: Float) : TouchpadAction

    /**
     * 表示向右滑动操作。
     * @property intensity 滑动强度，范围 [0.0, 1.0]
     */
    data class SwipeRight(val intensity: Float) : TouchpadAction

    /**
     * 表示中心双击操作。
     */
    data object DoubleTapCenter : TouchpadAction

    /**
     * 表示长按触发操作。
     */
    data object LongPressAgentTrigger : TouchpadAction
}
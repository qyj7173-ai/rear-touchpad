package com.example.reartouchpad.model

/**
 * Represents a standardized touch sample for gesture state machine.
 * This is a pure Kotlin data class, not dependent on Android View.
 *
 * @property action The touch action code (e.g., MotionEvent.ACTION_DOWN, ACTION_MOVE, etc.)
 * @property xPx The X coordinate in pixels
 * @property yPx The Y coordinate in pixels
 * @property timestampMs The timestamp in milliseconds
 * @property pointerCount The number of pointers (touch points)
 */
data class TouchSample(
    val action: Int,
    val xPx: Float,
    val yPx: Float,
    val timestampMs: Long,
    val pointerCount: Int
)
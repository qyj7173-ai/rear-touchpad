package com.example.reartouchpad.gesture

import com.example.reartouchpad.model.TouchSample
import com.example.reartouchpad.model.TouchpadAction
import com.example.reartouchpad.model.TouchpadConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GestureMappingEngineTest {
    private lateinit var engine: GestureMappingEngine
    private lateinit var config: TouchpadConfig
    private val density = 2.0f

    @Before
    fun setUp() {
        engine = GestureMappingEngine()
        config = TouchpadConfig(
            deadzoneDp = 20f,
            minFlingDistanceDp = 30f,
            minFlingVelocityDpPerSec = 100f,
            longPressTimeoutMs = 800,
            doubleTapTimeoutMs = 300,
            invertHorizontalAxis = false
        )
    }

    @Test
    fun testDeadzoneFilter() {
        val sampleDown = TouchSample(
            action = GestureMappingEngine.ACTION_DOWN,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 0,
            pointerCount = 1
        )
        val sampleUp = TouchSample(
            action = GestureMappingEngine.ACTION_UP,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 100,
            pointerCount = 1
        )
        engine.onTouchSample(sampleDown, density, config)
        val result = engine.onTouchSample(sampleUp, density, config)
        assertEquals(null, result)
    }

    @Test
    fun testMultiPointerFilter() {
        val sampleDown = TouchSample(
            action = GestureMappingEngine.ACTION_DOWN,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 0,
            pointerCount = 2
        )
        val sampleMove = TouchSample(
            action = GestureMappingEngine.ACTION_MOVE,
            xPx = 110f,
            yPx = 110f,
            timestampMs = 100,
            pointerCount = 2
        )
        val sampleUp = TouchSample(
            action = GestureMappingEngine.ACTION_UP,
            xPx = 110f,
            yPx = 110f,
            timestampMs = 200,
            pointerCount = 2
        )
        engine.onTouchSample(sampleDown, density, config)
        val resultMove = engine.onTouchSample(sampleMove, density, config)
        val resultUp = engine.onTouchSample(sampleUp, density, config)
        assertEquals(null, resultMove)
        assertEquals(null, resultUp)
    }

    @Test
    fun testSwipeUpDown() {
        val sampleDown = TouchSample(
            action = GestureMappingEngine.ACTION_DOWN,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 0,
            pointerCount = 1
        )
        val sampleMove = TouchSample(
            action = GestureMappingEngine.ACTION_MOVE,
            xPx = 100f,
            yPx = 220f,
            timestampMs = 100,
            pointerCount = 1
        )
        val sampleUp = TouchSample(
            action = GestureMappingEngine.ACTION_UP,
            xPx = 100f,
            yPx = 220f,
            timestampMs = 150,
            pointerCount = 1
        )
        engine.onTouchSample(sampleDown, density, config)
        val resultMove = engine.onTouchSample(sampleMove, density, config)
        val resultUp = engine.onTouchSample(sampleUp, density, config)
        assertEquals(null, resultMove)
        assertTrue(resultUp is TouchpadAction.SwipeDown)
    }

    @Test
    fun testSwipeLeftRight() {
        val config = TouchpadConfig(
            deadzoneDp = 20f,
            minFlingDistanceDp = 30f,
            minFlingVelocityDpPerSec = 100f,
            longPressTimeoutMs = 800,
            doubleTapTimeoutMs = 300,
            invertHorizontalAxis = true
        )
        val sampleDown = TouchSample(
            action = GestureMappingEngine.ACTION_DOWN,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 0,
            pointerCount = 1
        )
        val sampleMove = TouchSample(
            action = GestureMappingEngine.ACTION_MOVE,
            xPx = 220f,
            yPx = 100f,
            timestampMs = 100,
            pointerCount = 1
        )
        val sampleUp = TouchSample(
            action = GestureMappingEngine.ACTION_UP,
            xPx = 220f,
            yPx = 100f,
            timestampMs = 150,
            pointerCount = 1
        )
        engine.onTouchSample(sampleDown, density, config)
        val resultMove = engine.onTouchSample(sampleMove, density, config)
        val resultUp = engine.onTouchSample(sampleUp, density, config)
        assertEquals(null, resultMove)
        assertTrue(resultUp is TouchpadAction.SwipeLeft)
    }

    @Test
    fun testDoubleTapCenter() {
        val sampleDown1 = TouchSample(
            action = GestureMappingEngine.ACTION_DOWN,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 0,
            pointerCount = 1
        )
        val sampleUp1 = TouchSample(
            action = GestureMappingEngine.ACTION_UP,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 50,
            pointerCount = 1
        )
        val sampleDown2 = TouchSample(
            action = GestureMappingEngine.ACTION_DOWN,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 100,
            pointerCount = 1
        )
        val sampleUp2 = TouchSample(
            action = GestureMappingEngine.ACTION_UP,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 150,
            pointerCount = 1
        )
        engine.onTouchSample(sampleDown1, density, config)
        engine.onTouchSample(sampleUp1, density, config)
        engine.onTouchSample(sampleDown2, density, config)
        val result = engine.onTouchSample(sampleUp2, density, config)
        assertEquals(TouchpadAction.DoubleTapCenter, result)
    }

    @Test
    fun testLongPressTrigger() {
        val sampleDown = TouchSample(
            action = GestureMappingEngine.ACTION_DOWN,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 0,
            pointerCount = 1
        )
        val sampleMove = TouchSample(
            action = GestureMappingEngine.ACTION_MOVE,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 800,
            pointerCount = 1
        )
        val sampleUp = TouchSample(
            action = GestureMappingEngine.ACTION_UP,
            xPx = 100f,
            yPx = 100f,
            timestampMs = 900,
            pointerCount = 1
        )
        engine.onTouchSample(sampleDown, density, config)
        val resultMove = engine.onTouchSample(sampleMove, density, config)
        val resultUp = engine.onTouchSample(sampleUp, density, config)
        assertEquals(TouchpadAction.LongPressAgentTrigger, resultMove)
        assertEquals(null, resultUp)
    }
}
package com.example.reartouchpad.rear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import com.example.reartouchpad.model.TouchSample
import java.io.File

class RearTouchView(
    context: Context,
    private val onTouchSample: (TouchSample) -> Unit
) : View(context) {

    private var wallpaperBitmap: Bitmap? = null
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val drawMatrix = Matrix()

    init {
        setBackgroundColor(Color.BLACK)
    }

    fun setWallpaperPath(path: String) {
        wallpaperBitmap?.recycle()
        wallpaperBitmap = null
        if (path.isNotBlank()) {
            val file = File(path)
            if (file.exists()) {
                wallpaperBitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = wallpaperBitmap ?: return
        if (width <= 0 || height <= 0 || bmp.width <= 0 || bmp.height <= 0) return

        // Center-crop scaling to fill rear display cleanly
        val scale = maxOf(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        val dx = (width - bmp.width * scale) * 0.5f
        val dy = (height - bmp.height * scale) * 0.5f
        drawMatrix.reset()
        drawMatrix.setScale(scale, scale)
        drawMatrix.postTranslate(dx, dy)
        canvas.drawBitmap(bmp, drawMatrix, bitmapPaint)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (width > 0 && height > 0) {
            systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val sample = TouchSample(
            action = event.actionMasked,
            xPx = event.x,
            yPx = event.y,
            timestampMs = event.eventTime,
            pointerCount = event.pointerCount
        )
        onTouchSample(sample)
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        wallpaperBitmap?.recycle()
        wallpaperBitmap = null
    }
}

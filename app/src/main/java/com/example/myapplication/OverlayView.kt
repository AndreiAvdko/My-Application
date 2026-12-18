package com.example.myapplication

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

class OverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    // Список дефектов: (cx, cy, radius) в координатах кадра
    private var defects: List<Triple<Float, Float, Float>> = emptyList()
    private var frameWidth: Int = 0
    private var frameHeight: Int = 0

    private val circlePaint = Paint().apply {
        color = Color.RED
        style = Paint.Style.STROKE
        strokeWidth = 8f
        isAntiAlias = true
    }

    private val textPaint = Paint().apply {
        color = Color.GREEN
        textSize = 40f
        isAntiAlias = true
    }

    /**
     * Вызывается из MainActivity при получении результата из Python.
     * defects — список (cx, cy, radius) в координатах кадра (width x height).
     */
    fun updateDefects(newDefects: List<Triple<Float, Float, Float>>, w: Int, h: Int) {
        defects = newDefects
        frameWidth = w
        frameHeight = h
        postInvalidate()  // перерисовать на UI-потоке
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (defects.isEmpty() || frameWidth == 0 || frameHeight == 0) return

        // Масштабируем координаты кадра в координаты View
        val scaleX = width.toFloat() / frameWidth
        val scaleY = height.toFloat() / frameHeight

        defects.forEachIndexed { index, (cx, cy, radius) ->
            val sx = cx * scaleX
            val sy = cy * scaleY
            val sr = radius * scaleX

            canvas.drawCircle(sx, sy, sr, circlePaint)
            canvas.drawText("#${index + 1}", sx + sr, sy - sr, textPaint)
        }
    }
}
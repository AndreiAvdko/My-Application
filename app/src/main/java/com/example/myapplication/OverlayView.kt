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

    data class Region(
        val cx: Float,
        val cy: Float,
        val radius: Float,
        val filterNumber: Int
    )

    private var regions: List<Region> = emptyList()
    private var imageWidth: Int = 0
    private var imageHeight: Int = 0

    private val circlePaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        isAntiAlias = true
    }

    private val textPaint = Paint().apply {
        color = Color.YELLOW
        textSize = 40f
        isAntiAlias = true
        setShadowLayer(4f, 2f, 2f, Color.BLACK)
    }

    private val filterColors = mapOf(
        1 to Color.CYAN,
        2 to Color.GREEN,
        3 to Color.MAGENTA,
        4 to Color.YELLOW,
        5 to Color.RED
    )

    fun updateRegions(newRegions: List<Region>, imgW: Int, imgH: Int) {
        if (regions == newRegions && imageWidth == imgW && imageHeight == imgH) return
        regions = newRegions
        imageWidth = imgW
        imageHeight = imgH
        postInvalidate()
    }

    fun clear() {
        regions = emptyList()
        imageWidth = 0
        imageHeight = 0
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (regions.isEmpty() || imageWidth == 0 || imageHeight == 0) return

        val viewW = width.toFloat()
        val viewH = height.toFloat()
        val scale = minOf(viewW / imageWidth, viewH / imageHeight)
        val scaledW = imageWidth * scale
        val scaledH = imageHeight * scale
        val offsetX = (viewW - scaledW) / 2f
        val offsetY = (viewH - scaledH) / 2f

        for (r in regions) {
            val sx = r.cx * scale + offsetX
            val sy = r.cy * scale + offsetY
            val sr = r.radius * scale

            circlePaint.color = filterColors[r.filterNumber] ?: Color.WHITE
            canvas.drawCircle(sx, sy, sr, circlePaint)

            canvas.drawText("#${r.filterNumber}", sx + sr + 8f, sy - sr - 8f, textPaint)
        }
    }
}
package com.konovalov.vad.example.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.konovalov.vad.example.R
import java.util.ArrayDeque

/**
 * Simple waveform view that draws bars based on incoming audio levels [0f..1f].
 */
class WaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val maxPoints = 100
    private val levels = ArrayDeque<Float>(maxPoints)

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorAccent)
        style = Paint.Style.FILL
    }

    fun addLevel(level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        if (levels.size >= maxPoints) levels.removeFirst()
        levels.addLast(clamped)
        invalidate()
    }

    fun clear() {
        levels.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val count = levels.size
        if (count == 0) return

        val barWidth = w / maxPoints
        var x = w - (count * barWidth)
        for (lvl in levels) {
            val barHeight = h * lvl
            canvas.drawRoundRect(
                x,
                h - barHeight,
                x + barWidth * 0.8f,
                h,
                6f,
                6f,
                barPaint
            )
            x += barWidth
        }
    }
}


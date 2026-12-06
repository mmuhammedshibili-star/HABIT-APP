package com.shibili.focuspulse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * A clean, straight-edged gradient fill that rises from the bottom as focus time passes.
 * Deliberately no wave path, wobble, or decorative oscillation.
 */
class LiquidFillView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var progress = 0f

    fun setProgress(value: Float) {
        val newValue = value.coerceIn(0f, 1f)
        if (kotlin.math.abs(newValue - progress) > 0.0005f) {
            progress = newValue
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (progress <= 0f || w <= 0f || h <= 0f) return

        val top = h * (1f - progress)
        fillPaint.shader = LinearGradient(
            0f, top, 0f, h,
            intArrayOf(
                0xFF6366F1.toInt(),
                0xFF3B82F6.toInt(),
                0xFF06B6D4.toInt()
            ),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, top, w, h, fillPaint)
        fillPaint.shader = null
    }
}

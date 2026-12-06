package com.shibili.focuspulse.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.LinearGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.sin

class LiquidFillView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var progress = 0f
    private var phase = 0f
    private var waveAnimator: ValueAnimator? = null

    init {
        waveAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedFraction * (Math.PI * 2).toFloat()
                invalidate()
            }
            start()
        }
    }

    fun setProgress(value: Float) {
        progress = value.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = height.toFloat()
        val w = width.toFloat()
        if (progress <= 0f || h <= 0f || w <= 0f) return
        val top = h * (1f - progress)
        fillPaint.shader = LinearGradient(0f, top, w, h,
            intArrayOf(0xFF4F46E5.toInt(), 0xFF2563EB.toInt(), 0xFF06B6D4.toInt()),
            null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, top, w, h, fillPaint)
        val wave = Path().apply {
            moveTo(0f, top)
            val amp = (h * 0.012f).coerceAtLeast(4f)
            val length = w / 120f
            var x = 0f
            while (x <= w + 2f) {
                val y = top + sin((x / length) + phase).toFloat() * amp
                lineTo(x, y)
                x += 4f
            }
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        wavePaint.color = 0xAA93C5FD.toInt()
        canvas.drawPath(wave, wavePaint)
    }

    override fun onDetachedFromWindow() {
        waveAnimator?.cancel()
        waveAnimator = null
        super.onDetachedFromWindow()
    }
}

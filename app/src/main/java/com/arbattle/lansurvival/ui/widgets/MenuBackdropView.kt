package com.arbattle.lansurvival.ui.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Lightweight animated tactical radar/grid backdrop for Main Menu & Lobby screens.
 */
class MenuBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var angle = 0f
    private val bgPaint = Paint()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x1A00E5FF
        strokeWidth = 1.5f
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x2200E5FF
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFB300
        strokeWidth = 3f
    }
    private val blipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAAFF3B30.toInt() }
    private val tickRunnable = object : Runnable {
        override fun run() {
            angle = (angle + 1.4f) % 360f
            invalidate()
            postDelayed(this, 40L) // 25 FPS ultra-light on Redmi A2
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(tickRunnable)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tickRunnable)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bgPaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0xFF070C17.toInt(), 0xFF0F1B2D.toInt(), 0xFF1A1416.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Subtle tactical grid
        val step = 64f
        var x = 0f
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, gridPaint)
            x += step
        }
        var y = 0f
        while (y < h) {
            canvas.drawLine(0f, y, w, y, gridPaint)
            y += step
        }

        // Radar rings centered slightly right
        val cx = w * 0.72f
        val cy = h * 0.52f
        val maxR = min(w, h) * 0.44f
        canvas.drawCircle(cx, cy, maxR * 0.35f, ringPaint)
        canvas.drawCircle(cx, cy, maxR * 0.68f, ringPaint)
        canvas.drawCircle(cx, cy, maxR, ringPaint)

        val rad = Math.toRadians(angle.toDouble())
        canvas.drawLine(cx, cy, cx + cos(rad).toFloat() * maxR, cy + sin(rad).toFloat() * maxR, sweepPaint)

        // Simulated squad blips
        canvas.drawCircle(cx - maxR * 0.38f, cy - maxR * 0.22f, 5f, blipPaint)
        canvas.drawCircle(cx + maxR * 0.46f, cy + maxR * 0.18f, 5f, blipPaint)
        canvas.drawCircle(cx - maxR * 0.12f, cy + maxR * 0.55f, 4.5f, blipPaint)
    }
}

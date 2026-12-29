package com.arbattle.lansurvival.ui.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/**
 * Multi-touch virtual movement joystick inspired by Free Fire / BGMI.
 * Reports normalized x (-1..1 strafe) and y (-1..1 forward, up = +1).
 */
class VirtualJoystickView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onMove: ((x: Float, y: Float) -> Unit)? = null

    private var baseX = 0f
    private var baseY = 0f
    private var thumbX = 0f
    private var thumbY = 0f
    private var baseRadius = 0f
    private var thumbRadius = 0f
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var isSprinting = false

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x550B1220
        style = Paint.Style.FILL
    }
    private val ringStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x9900E5FF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x44FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFB300.toInt()
        style = Paint.Style.FILL
    }
    private val thumbCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xEEFFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val sprintRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC00E676.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        baseX = w * 0.5f
        baseY = h * 0.5f
        baseRadius = min(w, h) * 0.36f
        thumbRadius = baseRadius * 0.42f
        thumbX = baseX
        thumbY = baseY
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(baseX, baseY, baseRadius, ringPaint)
        canvas.drawCircle(baseX, baseY, baseRadius, if (isSprinting) sprintRing else ringStroke)
        canvas.drawLine(baseX - baseRadius * 0.7f, baseY, baseX + baseRadius * 0.7f, baseY, crossPaint)
        canvas.drawLine(baseX, baseY - baseRadius * 0.7f, baseX, baseY + baseRadius * 0.7f, crossPaint)

        // Thumb knob
        canvas.drawCircle(thumbX, thumbY, thumbRadius, thumbPaint)
        canvas.drawCircle(thumbX, thumbY, thumbRadius * 0.38f, thumbCore)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) {
                    activePointerId = event.getPointerId(idx)
                    updateThumb(event.getX(idx), event.getY(idx))
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx >= 0) {
                    updateThumb(event.getX(idx), event.getY(idx))
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val idx = event.actionIndex
                if (event.getPointerId(idx) == activePointerId || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    thumbX = baseX
                    thumbY = baseY
                    isSprinting = false
                    onMove?.invoke(0f, 0f)
                    invalidate()
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateThumb(tx: Float, ty: Float) {
        val dx = tx - baseX
        val dy = ty - baseY
        val dist = hypot(dx, dy)
        val clamped = min(dist, baseRadius)
        val angle = if (dist > 0.001f) 1f / dist else 0f
        thumbX = baseX + dx * angle * clamped
        thumbY = baseY + dy * angle * clamped

        val nx = (thumbX - baseX) / baseRadius
        val ny = -(thumbY - baseY) / baseRadius // up = forward (+1)
        isSprinting = ny > 0.80f
        onMove?.invoke(nx, ny)
        invalidate()
    }
}

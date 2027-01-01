package com.wincontroller.ets2

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

class TouchMovePadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onMoveDelta: ((Float, Float) -> Unit)? = null
    var onTap: (() -> Unit)? = null
    var label: String = "SCREEN / CAMERA MOVE PAD"
    var sensitivity: Float = 1.0f
    var accentColor: Int = Color.parseColor("#EF4444")
        set(value) {
            field = value
            borderPaint.color = value
            ripplePaint.color = value
            invalidate()
        }

    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var touchX = -1f
    private var touchY = -1f
    private var movedDist = 0f
    private var touching = false

    private val rect = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#AA0B0B10")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#26FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = 4f
        rect.set(pad, pad, width - pad, height - pad)
        val r = 18f
        canvas.drawRoundRect(rect, r, r, bgPaint)

        // Subtle crosshair guide
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawLine(pad + 14f, cy, width - pad - 14f, cy, gridPaint)
        canvas.drawLine(cx, pad + 10f, cx, height - pad - 10f, gridPaint)

        borderPaint.alpha = if (touching) 255 else 130
        canvas.drawRoundRect(rect, r, r, borderPaint)

        if (touching && touchX >= 0f && touchY >= 0f) {
            ripplePaint.alpha = 95
            canvas.drawCircle(touchX, touchY, 26f, ripplePaint)
            ripplePaint.alpha = 210
            canvas.drawCircle(touchX, touchY, 9f, ripplePaint)
        }

        textPaint.textSize = (height * 0.24f).coerceIn(18f, 28f)
        textPaint.alpha = if (touching) 120 else 210
        canvas.drawText(label, cx, cy + textPaint.textSize * 0.36f, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                touching = true
                lastX = event.x
                lastY = event.y
                downX = event.x
                downY = event.y
                touchX = event.x
                touchY = event.y
                movedDist = 0f
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.x - lastX) * sensitivity * 1.45f
                val dy = (event.y - lastY) * sensitivity * 1.45f
                movedDist += hypot(event.x - lastX, event.y - lastY)
                lastX = event.x
                lastY = event.y
                touchX = event.x
                touchY = event.y
                if (hypot(dx, dy) > 0.4f) {
                    onMoveDelta?.invoke(dx, dy)
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP && movedDist < 14f) {
                    onTap?.invoke()
                }
                touching = false
                touchX = -1f
                touchY = -1f
                invalidate()
            }
        }
        return true
    }
}

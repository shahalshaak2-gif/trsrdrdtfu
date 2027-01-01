package com.wincontroller.ets2

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

class VirtualStickView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onMove: ((Float, Float) -> Unit)? = null
    var onPositionChanged: ((Float, Float) -> Unit)? = null
    var label: String = "MOVE"
    var deadzone: Float = 0.08f
    var stickScale: Float = 1.0f
        set(value) {
            field = value.coerceIn(0.65f, 1.35f)
            invalidate()
        }
    var editMode: Boolean = false
        set(value) {
            field = value
            invalidate()
        }
    var accentColor: Int = Color.parseColor("#EF4444")
        set(value) {
            field = value
            ringPaint.color = value
            editRingPaint.color = value
            invalidate()
        }

    private var normX = 0f
    private var normY = 0f
    private var active = false
    private var springBack = false

    private var dragDownRawX = 0f
    private var dragDownRawY = 0f
    private var dragStartTx = 0f
    private var dragStartTy = 0f

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val editRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeWidth = 4f
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#66FCA5A5")
        style = Paint.Style.STROKE
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val knobRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CCFECACA")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val returnRunnable = object : Runnable {
        override fun run() {
            if (active || !springBack) return
            normX *= 0.72f
            normY *= 0.72f
            if (abs(normX) < 0.02f && abs(normY) < 0.02f) {
                normX = 0f
                normY = 0f
                springBack = false
                onMove?.invoke(0f, 0f)
                invalidate()
                return
            }
            val outX = if (abs(normX) < deadzone) 0f else normX
            val outY = if (abs(normY) < deadzone) 0f else normY
            onMove?.invoke(outX, outY)
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun currentOuterRadius(): Float {
        val baseR = min(width, height) * 0.36f
        val maxR = min(width, height) * 0.47f
        return (baseR * stickScale).coerceIn(28f, maxR)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val outerR = currentOuterRadius()
        val knobR = outerR * 0.36f
        val travelR = outerR - knobR * 0.65f

        basePaint.shader = RadialGradient(
            cx, cy, outerR,
            Color.parseColor("#CC1A0B10"),
            Color.parseColor("#CC07070A"),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, outerR, basePaint)

        if (editMode) {
            editRingPaint.alpha = 240
            canvas.drawCircle(cx, cy, outerR + 6f, editRingPaint)
        }

        ringPaint.alpha = if (active || editMode) 255 else 160
        canvas.drawCircle(cx, cy, outerR, ringPaint)

        val tIn = outerR * 0.72f
        val tOut = outerR * 0.86f
        canvas.drawLine(cx, cy - tIn, cx, cy - tOut, tickPaint)
        canvas.drawLine(cx, cy + tIn, cx, cy + tOut, tickPaint)
        canvas.drawLine(cx - tIn, cy, cx - tOut, cy, tickPaint)
        canvas.drawLine(cx + tIn, cy, cx + tOut, cy, tickPaint)

        val kx = cx + normX * travelR
        val ky = cy + normY * travelR
        if (hypot(normX, normY) > 0.06f && !editMode) {
            trailPaint.color = accentColor
            trailPaint.alpha = 155
            canvas.drawLine(cx, cy, kx, ky, trailPaint)
        }

        knobPaint.shader = RadialGradient(
            kx - knobR * 0.25f, ky - knobR * 0.25f, knobR * 1.25f,
            if (active || editMode) accentColor else Color.parseColor("#475569"),
            Color.parseColor("#0B0B10"),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(kx, ky, knobR, knobPaint)
        canvas.drawCircle(kx, ky, knobR * 0.92f, knobRimPaint)

        labelPaint.textSize = (knobR * 0.34f).coerceIn(11f, 18f)
        val txt = if (editMode) "DRAG" else label
        canvas.drawText(txt, kx, ky + labelPaint.textSize * 0.35f, labelPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (editMode) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    dragDownRawX = event.rawX
                    dragDownRawY = event.rawY
                    dragStartTx = translationX
                    dragStartTy = translationY
                    alpha = 0.85f
                }
                MotionEvent.ACTION_MOVE -> {
                    translationX = (dragStartTx + (event.rawX - dragDownRawX)).coerceIn(-140f, 140f)
                    translationY = (dragStartTy + (event.rawY - dragDownRawY)).coerceIn(-110f, 110f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    alpha = 1f
                    onPositionChanged?.invoke(translationX, translationY)
                }
            }
            return true
        }

        val cx = width / 2f
        val cy = height / 2f
        val outerR = currentOuterRadius()
        val travelR = (outerR * 0.76f).coerceAtLeast(10f)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                active = true
                springBack = false
                var dx = event.x - cx
                var dy = event.y - cy
                val d = hypot(dx, dy)
                if (d > travelR) {
                    dx = dx / d * travelR
                    dy = dy / d * travelR
                }
                normX = (dx / travelR).coerceIn(-1f, 1f)
                normY = (dy / travelR).coerceIn(-1f, 1f)
                val outX = if (abs(normX) < deadzone) 0f else normX
                val outY = if (abs(normY) < deadzone) 0f else normY
                invalidate()
                onMove?.invoke(outX, outY)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                active = false
                springBack = true
                postOnAnimation(returnRunnable)
            }
        }
        return true
    }
}

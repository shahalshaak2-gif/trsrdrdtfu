package com.wincontroller.ets2

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

class PedalView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var isGas: Boolean = true
    var label: String = "GAS"
    var onPedal: ((Float) -> Unit)? = null

    private var pressure = 0f  // 0.0 .. 1.0
    private var springBack = false
    private val rect = RectF()
    private val fillRect = RectF()

    private val wellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#66EF4444")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val armPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        style = Paint.Style.FILL
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#AA03060C")
        style = Paint.Style.FILL
    }
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val bevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#55FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val gripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B111E")
        style = Paint.Style.FILL
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val releaseAnim = object : Runnable {
        override fun run() {
            if (!springBack) return
            pressure *= 0.72f
            if (pressure < 0.02f) {
                pressure = 0f
                springBack = false
                onPedal?.invoke(0f)
                invalidate()
                return
            }
            onPedal?.invoke(pressure)
            invalidate()
            postOnAnimation(this)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = 5f
        val accent = if (isGas) Color.parseColor("#22C55E") else Color.parseColor("#EF4444")

        // Frosted glass dark footwell housing
        wellPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            Color.parseColor("#E00A0A0E"), Color.parseColor("#EB15080C"),
            Shader.TileMode.CLAMP
        )
        rect.set(pad, pad, w - pad, h - pad)
        canvas.drawRoundRect(rect, 18f, 18f, wellPaint)
        canvas.drawRoundRect(rect, 18f, 18f, framePaint)

        // Glowing hydraulic pressure fill bar
        if (pressure > 0.02f) {
            barPaint.color = accent
            barPaint.alpha = 85
            val fillTop = h - pad - (h - pad * 2f) * pressure
            fillRect.set(pad + 3f, fillTop, w - pad - 3f, h - pad - 3f)
            canvas.drawRoundRect(fillRect, 14f, 14f, barPaint)
        }

        // Top metallic hinge rod
        val armW = w * 0.18f
        canvas.drawRect(w / 2f - armW / 2f, pad + 6f, w / 2f + armW / 2f, pad + 34f + pressure * 12f, armPaint)

        // Live percentage HUD at top
        pctPaint.color = accent
        pctPaint.textSize = (w * 0.15f).coerceIn(14f, 22f)
        canvas.drawText("${(pressure * 100f).roundToInt()}%", w / 2f, pad + 22f, pctPaint)

        // Realistic 3D compressed brushed stainless steel pedal plate
        val pressShift = pressure * 18f
        val shrinkX = pressure * 3.5f
        val marginX = (if (isGas) w * 0.17f else w * 0.11f) + shrinkX
        val plateTop = pad + 30f + pressShift
        val plateBottom = h - pad - 14f + pressShift * 0.35f

        // Dynamic pedal drop shadow (shrinks as pedal presses down)
        val shOff = (1f - pressure) * 8f + 2f
        rect.set(marginX - 2f, plateTop + shOff, w - marginX + 2f, plateBottom + shOff)
        canvas.drawRoundRect(rect, 14f, 14f, shadowPaint)

        // Brushed steel gradient face
        rect.set(marginX, plateTop, w - marginX, plateBottom)
        platePaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            Color.parseColor("#94A3B8"), Color.parseColor("#1E293B"),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, 14f, 14f, platePaint)
        canvas.drawRoundRect(rect, 14f, 14f, bevelPaint)

        // Anti-slip rubber grip slots (horizontal machined ribs)
        val ribCount = if (isGas) 7 else 5
        val span = (rect.height() - 54f).coerceAtLeast(20f)
        for (i in 0 until ribCount) {
            val ry = rect.top + 14f + (span / ribCount) * i
            fillRect.set(rect.left + 10f, ry, rect.right - 10f, ry + 6.5f)
            canvas.drawRoundRect(fillRect, 3.5f, 3.5f, gripPaint)
        }

        // Accent LED strip + Label
        barPaint.color = accent
        barPaint.alpha = if (pressure > 0.05f) 255 else 150
        fillRect.set(rect.left + 12f, rect.bottom - 30f, rect.right - 12f, rect.bottom - 24f)
        canvas.drawRoundRect(fillRect, 3f, 3f, barPaint)

        textPaint.textSize = (w * 0.17f).coerceIn(15f, 25f)
        canvas.drawText(label, w / 2f, rect.bottom - 6f, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                springBack = false
                val raw = 1f - (event.y / height.toFloat().coerceAtLeast(1f))
                pressure = raw.coerceIn(0.35f, 1f)
                invalidate()
                onPedal?.invoke(pressure)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                springBack = true
                postOnAnimation(releaseAnim)
            }
        }
        return true
    }
}

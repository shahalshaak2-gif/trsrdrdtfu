package com.wincontroller.ets2

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

class SteeringWheelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onSteer: ((Float) -> Unit)? = null
    var onHorn: ((Boolean) -> Unit)? = null
    var sensitivity: Float = 1.0f
    var autoCenter: Boolean = true
    var hapticEnabled: Boolean = true
    var accentColor: Int = Color.parseColor("#EF4444")
        set(value) {
            field = value
            hubRingPaint.color = value
            stitchPaint.color = value
            arcGlowPaint.color = value
            invalidate()
        }

    var isTouched = false
        private set

    private var steerValue = 0f          // -1.0 .. +1.0
    private var lastAngleDeg = 0f
    private var pressingHorn = false
    private var crossedCenter = true
    private var springReturning = false

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8802050A")
        style = Paint.Style.STROKE
    }
    private val rimBasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#131820")
        style = Paint.Style.STROKE
    }
    private val rimLeatherPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val rimSpecularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#44FFFFFF")
        style = Paint.Style.STROKE
    }
    private val stitchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(9f, 9f), 0f)
    }
    private val topMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }
    private val spokeDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#273244")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val spokeMetalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        style = Paint.Style.FILL
    }
    private val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val hubRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
    }
    private val arcBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#283852")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val hubTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val degTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val arcRect = RectF()
    private val outerArcRect = RectF()

    private val springRunnable = object : Runnable {
        override fun run() {
            if (isTouched || !springReturning) return
            steerValue *= 0.80f
            if (abs(steerValue) < 0.015f) {
                steerValue = 0f
                springReturning = false
                onSteer?.invoke(0f)
                invalidate()
                return
            }
            onSteer?.invoke(steerValue)
            invalidate()
            postOnAnimation(this)
        }
    }

    fun setExternalSteer(value: Float) {
        if (!isTouched) {
            springReturning = false
            steerValue = value.coerceIn(-1f, 1f)
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) * 0.41f
        val rimThick = radius * 0.21f
        val hubRadius = radius * 0.31f

        // Outer glass steering degree arc (stationary HUD ring)
        val outerR = radius + rimThick * 0.68f
        outerArcRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        arcBgPaint.strokeWidth = 5f
        arcGlowPaint.strokeWidth = 5.5f
        canvas.drawArc(outerArcRect, -150f, 120f, false, arcBgPaint)
        if (abs(steerValue) > 0.02f) {
            canvas.drawArc(outerArcRect, -90f, steerValue * 60f, false, arcGlowPaint)
        }

        // Subtle drop shadow behind the wheel
        shadowPaint.strokeWidth = rimThick * 1.08f
        canvas.drawCircle(cx, cy + 7f, radius, shadowPaint)

        canvas.save()
        canvas.rotate(steerValue * 270f, cx, cy)

        // Brushed aluminum 3-spoke assembly (left, right, bottom)
        spokeDarkPaint.strokeWidth = rimThick * 1.02f
        spokeMetalPaint.strokeWidth = rimThick * 0.48f
        spokeMetalPaint.shader = LinearGradient(
            cx - radius, cy - radius * 0.3f, cx + radius, cy + radius,
            Color.parseColor("#94A3B8"), Color.parseColor("#334155"),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(cx - radius + rimThick * 0.35f, cy + radius * 0.09f, cx - hubRadius * 0.5f, cy, spokeDarkPaint)
        canvas.drawLine(cx + radius - rimThick * 0.35f, cy + radius * 0.09f, cx + hubRadius * 0.5f, cy, spokeDarkPaint)
        canvas.drawLine(cx, cy + hubRadius * 0.55f, cx, cy + radius - rimThick * 0.35f, spokeDarkPaint)

        canvas.drawLine(cx - radius + rimThick * 0.55f, cy + radius * 0.09f, cx - hubRadius * 0.65f, cy, spokeMetalPaint)
        canvas.drawLine(cx + radius - rimThick * 0.55f, cy + radius * 0.09f, cx + hubRadius * 0.65f, cy, spokeMetalPaint)
        canvas.drawLine(cx, cy + hubRadius * 0.68f, cx, cy + radius - rimThick * 0.55f, spokeMetalPaint)

        // 3D Stitched Leather Wheel Rim
        rimBasePaint.strokeWidth = rimThick
        canvas.drawCircle(cx, cy, radius, rimBasePaint)

        rimLeatherPaint.strokeWidth = rimThick * 0.82f
        rimLeatherPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            Color.parseColor("#334155"), Color.parseColor("#0B0F17"),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, rimLeatherPaint)

        // Specular leather edge sheen + contrast stitching
        rimSpecularPaint.strokeWidth = rimThick * 0.14f
        canvas.drawCircle(cx, cy, radius + rimThick * 0.28f, rimSpecularPaint)
        canvas.drawCircle(cx, cy, radius - rimThick * 0.34f, stitchPaint)

        // Red 12-o'clock motorsport/truck centering stripe
        topMarkerPaint.strokeWidth = rimThick * 1.04f
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(arcRect, -95.5f, 11f, false, topMarkerPaint)

        // Sculpted Center Airbag / Horn Hub
        hubPaint.shader = RadialGradient(
            cx - hubRadius * 0.28f,
            cy - hubRadius * 0.28f,
            hubRadius * 1.35f,
            if (pressingHorn) accentColor else Color.parseColor("#3B4C66"),
            Color.parseColor("#0A101D"),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, hubRadius, hubPaint)
        canvas.drawCircle(cx, cy, hubRadius * 0.86f, hubRingPaint)

        // Machined hub bolts
        val boltR = hubRadius * 0.68f
        for (deg in arrayOf(-30.0, 30.0, 90.0, 150.0, 210.0, 270.0)) {
            val rad = Math.toRadians(deg)
            canvas.drawCircle(
                cx + (kotlin.math.cos(rad) * boltR).toFloat(),
                cy + (kotlin.math.sin(rad) * boltR).toFloat(),
                2.5f,
                boltPaint
            )
        }

        hubTextPaint.textSize = hubRadius * 0.33f
        canvas.drawText("HORN", cx, cy + hubTextPaint.textSize * 0.15f, hubTextPaint)

        degTextPaint.textSize = hubRadius * 0.25f
        val degVal = (steerValue * 450f).roundToInt()
        canvas.drawText("${degVal}\u00B0", cx, cy + hubRadius * 0.50f, degTextPaint)

        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) * 0.41f
        val hubRadius = radius * 0.31f
        val dist = hypot(event.x - cx, event.y - cy)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                springReturning = false
                if (dist <= hubRadius) {
                    pressingHorn = true
                    if (hapticEnabled) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    invalidate()
                    onHorn?.invoke(true)
                    return true
                }
                isTouched = true
                lastAngleDeg = Math.toDegrees(atan2((event.y - cy).toDouble(), (event.x - cx).toDouble())).toFloat()
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressingHorn) return true
                val currAngle = Math.toDegrees(atan2((event.y - cy).toDouble(), (event.x - cx).toDouble())).toFloat()
                var delta = currAngle - lastAngleDeg
                if (delta > 180f) delta -= 360f
                if (delta < -180f) delta += 360f
                lastAngleDeg = currAngle
                val prev = steerValue
                steerValue = (steerValue + (delta / 240f) * sensitivity).coerceIn(-1f, 1f)
                if ((prev < 0f && steerValue >= 0f) || (prev > 0f && steerValue <= 0f)) {
                    if (!crossedCenter) {
                        crossedCenter = true
                        if (hapticEnabled) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                } else if (abs(steerValue) > 0.12f) {
                    crossedCenter = false
                }
                invalidate()
                onSteer?.invoke(steerValue)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pressingHorn) {
                    pressingHorn = false
                    invalidate()
                    onHorn?.invoke(false)
                    return true
                }
                isTouched = false
                if (autoCenter) {
                    springReturning = true
                    postOnAnimation(springRunnable)
                }
            }
        }
        return true
    }
}

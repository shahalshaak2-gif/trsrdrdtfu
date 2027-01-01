package com.wincontroller.ets2

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class DashboardClusterView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var speedKmh = 0f
    var rpmRatio = 0.12f   // 0..1
    var gearText = "N"
    var modeBadge = "ETS2 CAB"
    var accentColor = Color.parseColor("#EF4444")
    var engineOn = true
    var parkingBrake = false
    var lightsOn = false
    var highBeamOn = false
    var cruiseOn = false
    var leftBlinker = false
    var rightBlinker = false
    var blinkPhase = true

    private var dispSpeed = 0f
    private var dispRpm = 0.12f
    private var sheenPhase = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#80EF4444")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#44FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val arcBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A1218")
        style = Paint.Style.STROKE
        strokeWidth = 9f
        strokeCap = Paint.Cap.ROUND
    }
    private val arcFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 9f
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()

        // Smooth 60fps interpolated telemetry
        dispSpeed += (speedKmh - dispSpeed) * 0.22f
        val targetRpm = if (engineOn) rpmRatio else 0f
        dispRpm += (targetRpm - dispRpm) * 0.24f
        sheenPhase += 0.04f

        // Frosted liquid glass housing
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            Color.parseColor("#E60B0B10"),
            Color.parseColor("#EB17080C"),
            Shader.TileMode.CLAMP
        )
        rect.set(3f, 3f, w - 3f, h - 3f)
        canvas.drawRoundRect(rect, 22f, 22f, bgPaint)
        canvas.drawRoundRect(rect, 22f, 22f, bezelPaint)

        // Animated top glass specular sheen
        val sheenX = 28f + ((sin(sheenPhase.toDouble()).toFloat() + 1f) * 0.5f) * (w - 110f).coerceAtLeast(20f)
        canvas.drawLine(sheenX, 4.5f, sheenX + 54f, 4.5f, sheenPaint)

        val dialR = min(h * 0.37f, w * 0.165f)
        val dialCy = h * 0.54f
        val leftCx = w * 0.21f
        val rightCx = w * 0.79f

        // Left Futuristic Neon Gauge: RPM (turns red above 80%)
        val rpmColor = if (dispRpm > 0.80f) Color.parseColor("#EF4444") else Color.parseColor("#38BDF8")
        drawNeonArcGauge(canvas, leftCx, dialCy, dialR, dispRpm, "${(dispRpm * 30).toInt()}00", "RPM", rpmColor)

        // Right Futuristic Neon Gauge: Speed (KM/H)
        drawNeonArcGauge(canvas, rightCx, dialCy, dialR, (dispSpeed / 140f).coerceIn(0f, 1f), "${dispSpeed.toInt()}", "KM/H", accentColor)

        // Center Holographic Digital Pod
        val midX = w * 0.5f
        // Top mode pill
        pillPaint.color = Color.parseColor("#3B0F18")
        rect.set(midX - w * 0.13f, h * 0.09f, midX + w * 0.13f, h * 0.25f)
        canvas.drawRoundRect(rect, 10f, 10f, pillPaint)
        subPaint.color = accentColor
        subPaint.textSize = (h * 0.095f).coerceIn(8f, 12f)
        canvas.drawText(modeBadge, midX, h * 0.205f, subPaint)

        // Blinker arrows
        textPaint.textSize = (h * 0.15f).coerceIn(12f, 20f)
        textPaint.color = if (leftBlinker && blinkPhase) Color.parseColor("#22C55E") else Color.parseColor("#1E293B")
        canvas.drawText("\u25C0", midX - w * 0.17f, h * 0.22f, textPaint)
        textPaint.color = if (rightBlinker && blinkPhase) Color.parseColor("#22C55E") else Color.parseColor("#1E293B")
        canvas.drawText("\u25B6", midX + w * 0.17f, h * 0.22f, textPaint)

        // Big glowing Gear readout
        textPaint.textSize = (h * 0.30f).coerceIn(20f, 38f)
        textPaint.color = if (engineOn) Color.parseColor("#34D399") else Color.parseColor("#64748B")
        canvas.drawText(gearText, midX, h * 0.58f, textPaint)

        subPaint.color = Color.parseColor("#94A3B8")
        subPaint.textSize = (h * 0.10f).coerceIn(9f, 13f)
        canvas.drawText("GEAR", midX, h * 0.72f, subPaint)

        // Bottom Glowing Telltale Pill Strip
        val ledY = h * 0.89f
        subPaint.textSize = (h * 0.10f).coerceIn(8.5f, 13f)
        drawLed(canvas, midX - w * 0.15f, ledY, "P", parkingBrake, Color.parseColor("#EF4444"))
        drawLed(canvas, midX - w * 0.075f, ledY, "ENG", engineOn, Color.parseColor("#22C55E"))
        drawLed(canvas, midX, ledY, "L", lightsOn, Color.parseColor("#FACC15"))
        drawLed(canvas, midX + w * 0.075f, ledY, "HI", highBeamOn, Color.parseColor("#38BDF8"))
        drawLed(canvas, midX + w * 0.15f, ledY, "CC", cruiseOn, Color.parseColor("#C084FC"))
    }

    private fun drawLed(canvas: Canvas, x: Float, y: Float, label: String, on: Boolean, activeColor: Int) {
        if (on) {
            pillPaint.color = activeColor
            pillPaint.alpha = 48
            rect.set(x - 16f, y - 12f, x + 16f, y + 4f)
            canvas.drawRoundRect(rect, 7f, 7f, pillPaint)
        }
        subPaint.color = if (on) activeColor else Color.parseColor("#334155")
        canvas.drawText(label, x, y, subPaint)
    }

    private fun drawNeonArcGauge(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        ratio: Float,
        valueText: String,
        unitText: String,
        accent: Int
    ) {
        val clamped = ratio.coerceIn(0f, 1f)
        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, 135f, 270f, false, arcBgPaint)

        if (clamped > 0.01f) {
            arcFillPaint.color = accent
            canvas.drawArc(rect, 135f, 270f * clamped, false, arcFillPaint)

            // Glowing tip dot at end of arc
            val deg = 135f + 270f * clamped
            val rad = Math.toRadians(deg.toDouble())
            val dx = cx + (r * cos(rad)).toFloat()
            val dy = cy + (r * sin(rad)).toFloat()
            dotPaint.color = Color.WHITE
            canvas.drawCircle(dx, dy, 4.5f, dotPaint)
        }

        textPaint.color = Color.parseColor("#F8FAFC")
        textPaint.textSize = (r * 0.44f).coerceIn(12f, 24f)
        canvas.drawText(valueText, cx, cy + textPaint.textSize * 0.25f, textPaint)

        subPaint.color = Color.parseColor("#94A3B8")
        subPaint.textSize = (r * 0.26f).coerceIn(8f, 13f)
        canvas.drawText(unitText, cx, cy + r * 0.62f, subPaint)
    }
}

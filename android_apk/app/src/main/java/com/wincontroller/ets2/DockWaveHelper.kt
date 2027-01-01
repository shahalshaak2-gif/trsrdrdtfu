package com.wincontroller.ets2

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import kotlin.math.abs
import kotlin.math.exp

/**
 * Provides macOS-Dock-style smooth hover & touch magnification wave:
 * - Hovered/touched button zooms up and lifts with a floating shadow
 * - Neighboring buttons smoothly slide aside in a wave without overlapping
 * - Clicking triggers a tactile spring bounce animation
 */
object DockWaveHelper {
    var animationsEnabled: Boolean = true

    fun attachRow(container: ViewGroup, maxScale: Float = 1.16f, liftDp: Float = 5f, pushDp: Float = 8f) {
        val density = container.resources.displayMetrics.density
        val liftPx = liftDp * density
        val pushPx = pushDp * density

        container.clipChildren = false
        container.clipToPadding = false

        val children = mutableListOf<View>()
        for (i in 0 until container.childCount) {
            children.add(container.getChildAt(i))
        }

        fun applyWave(focusIndex: Int) {
            if (!animationsEnabled) return
            for (i in children.indices) {
                val v = children[i]
                if (focusIndex < 0) {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationX(0f)
                        .translationY(0f)
                        .translationZ(0f)
                        .setDuration(180L)
                        .setInterpolator(OvershootInterpolator(1.2f))
                        .start()
                } else {
                    val dist = abs(i - focusIndex).toFloat()
                    val influence = exp(-(dist * dist) / 1.35f)
                    val targetScale = 1f + (maxScale - 1f) * influence
                    val targetLift = -liftPx * influence
                    val shiftDir = when {
                        i < focusIndex -> -1f
                        i > focusIndex -> 1f
                        else -> 0f
                    }
                    val neighborPush = if (shiftDir != 0f) shiftDir * pushPx * (1f / (dist + 0.35f)) else 0f
                    v.animate()
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .translationX(neighborPush)
                        .translationY(targetLift)
                        .translationZ(if (i == focusIndex) 12f * density else 3f * density)
                        .setDuration(130L)
                        .start()
                }
            }
        }

        for (i in children.indices) {
            val child = children[i]
            child.setOnHoverListener { _, event ->
                if (!animationsEnabled) return@setOnHoverListener false
                when (event.actionMasked) {
                    MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> applyWave(i)
                    MotionEvent.ACTION_HOVER_EXIT -> applyWave(-1)
                }
                false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachBounce(view: View) {
        val density = view.resources.displayMetrics.density
        view.setOnTouchListener { v, event ->
            if (!animationsEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(1.12f)
                        .scaleY(1.12f)
                        .translationY(-4f * density)
                        .translationZ(10f * density)
                        .setDuration(90L)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationY(0f)
                        .translationZ(0f)
                        .setDuration(240L)
                        .setInterpolator(OvershootInterpolator(2.4f))
                        .start()
                }
            }
            false
        }
    }
}

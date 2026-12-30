package com.bharath.ammu

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

class GesturePadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onCustomSwipe: ((x1: Float, y1: Float, x2: Float, y2: Float) -> Unit)? = null
    var onCustomTap: ((x: Float, y: Float) -> Unit)? = null

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#223254")
        strokeWidth = 2f
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(10f, 10f), 0f)
    }

    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00D4AA")
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        style = Paint.Style.STROKE
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#445B9BFF")
        strokeWidth = 26f
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5B9BFF")
        style = Paint.Style.FILL
    }

    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#667494")
        textSize = 34f
        textAlign = Paint.Align.CENTER
    }

    private val trailPath = Path()
    private val startPt = PointF()
    private val endPt = PointF()
    private var hasTrail = false
    private var isDragging = false

    private val clearTrailRunnable = Runnable {
        hasTrail = false
        trailPath.reset()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()

        // Subtle crosshair guide
        canvas.drawLine(w / 2f, 24f, w / 2f, h - 24f, gridPaint)
        canvas.drawLine(24f, h / 2f, w - 24f, h / 2f, gridPaint)

        if (!hasTrail) {
            canvas.drawText(
                "Drag to dispatch custom swipe • Tap to click",
                w / 2f,
                h / 2f + 12f,
                hintPaint
            )
            return
        }

        canvas.drawPath(trailPath, glowPaint)
        canvas.drawPath(trailPath, trailPaint)
        canvas.drawCircle(startPt.x, startPt.y, 12f, dotPaint)
        canvas.drawCircle(endPt.x, endPt.y, 16f, trailPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                removeCallbacks(clearTrailRunnable)
                startPt.set(event.x.coerceIn(0f, w), event.y.coerceIn(0f, h))
                endPt.set(startPt)
                trailPath.reset()
                trailPath.moveTo(startPt.x, startPt.y)
                hasTrail = true
                isDragging = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging) {
                    endPt.set(event.x.coerceIn(0f, w), event.y.coerceIn(0f, h))
                    trailPath.lineTo(endPt.x, endPt.y)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                isDragging = false
                val dist = hypot((endPt.x - startPt.x).toDouble(), (endPt.y - startPt.y).toDouble())
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    if (dist < 24f) {
                        onCustomTap?.invoke(endPt.x / w, endPt.y / h)
                    } else {
                        onCustomSwipe?.invoke(
                            startPt.x / w,
                            startPt.y / h,
                            endPt.x / w,
                            endPt.y / h
                        )
                    }
                }
                postDelayed(clearTrailRunnable, 650L)
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

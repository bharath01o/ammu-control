package com.bharath.ammu

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class DrawableShape(val displayName: String, val keywords: List<String>) {
    HEART("Heart", listOf("heart", "love", "dil", "ಹೃದಯ", "दिल", "இதயம்", "గుండె", "ഹൃദയം")),
    STAR("Star", listOf("star", "ನಕ್ಷತ್ರ", "तारा", "सितारा", "நட்சத்திரம்", "నక్షత్రం", "നക്ഷത്രം")),
    CIRCLE("Circle", listOf("circle", "round", "ವೃತ್ತ", "वृत्त", "गोला", "வட்டம்", "వృత్తం", "വൃത്തം")),
    SQUARE("Square", listOf("square", "box", "ಚೌಕ", "वर्ग", "சதுரம்", "చతురస్రం", "ചതുരം")),
    TRIANGLE("Triangle", listOf("triangle", "ತ್ರಿಕೋನ", "त्रिभुज", "முக்கோணம்", "త్రిభుజం", "ത്രികോണം")),
    HOUSE("House", listOf("house", "home", "ಮನೆ", "घर", "வீடு", "ఇల్లు", "വീട്")),
    SMILEY("Smiley Face", listOf("smiley", "smile", "face", "ನಗು", "चेहरा", "स्माइली", "சிரிப்பு")),
    SPIRAL("Spiral", listOf("spiral", "swirl", "ಸುರುಳಿ", "सर्पिल")),
    FLOWER("Flower", listOf("flower", "ಹೂವು", "फूल", "பூ", "పువ్వు", "പൂവ്"));

    companion object {
        fun fromText(text: String): DrawableShape? {
            val low = text.lowercase()
            return entries.firstOrNull { shape ->
                shape.keywords.any { low.contains(it) }
            }
        }
    }
}

class GestureDrawingEngine(private val service: AccessibilityService) {

    private val handler = Handler(Looper.getMainLooper())

    fun draw(shape: DrawableShape, onDone: (Boolean) -> Unit = {}) {
        val dm = service.resources.displayMetrics
        val cx = dm.widthPixels * 0.5f
        val cy = dm.heightPixels * 0.48f
        val r = min(dm.widthPixels, dm.heightPixels) * 0.28f

        val strokes: List<Pair<Path, Long>> = when (shape) {
            DrawableShape.CIRCLE -> listOf(circlePath(cx, cy, r) to 700L)
            DrawableShape.SQUARE -> listOf(squarePath(cx, cy, r) to 650L)
            DrawableShape.TRIANGLE -> listOf(trianglePath(cx, cy, r) to 600L)
            DrawableShape.STAR -> listOf(starPath(cx, cy, r, r * 0.42f) to 950L)
            DrawableShape.HEART -> listOf(heartPath(cx, cy, r * 0.9f) to 900L)
            DrawableShape.SPIRAL -> listOf(spiralPath(cx, cy, r) to 1100L)
            DrawableShape.FLOWER -> flowerPaths(cx, cy, r)
            DrawableShape.HOUSE -> housePaths(cx, cy, r)
            DrawableShape.SMILEY -> smileyPaths(cx, cy, r)
        }

        dispatchSequential(strokes, 0, onDone)
    }

    private fun dispatchSequential(
        strokes: List<Pair<Path, Long>>,
        index: Int,
        onDone: (Boolean) -> Unit
    ) {
        if (index >= strokes.size) {
            onDone(true)
            return
        }
        val (path, durationMs) = strokes[index]
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(120L, 1800L)))
            .build()

        val ok = service.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    handler.postDelayed({ dispatchSequential(strokes, index + 1, onDone) }, 80L)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onDone(false)
                }
            },
            handler
        )
        if (!ok) onDone(false)
    }

    private fun circlePath(cx: Float, cy: Float, r: Float, steps: Int = 48): Path {
        return Path().apply {
            for (i in 0..steps) {
                val a = (2.0 * PI * i) / steps
                val x = cx + (r * cos(a)).toFloat()
                val y = cy + (r * sin(a)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
    }

    private fun squarePath(cx: Float, cy: Float, r: Float): Path = Path().apply {
        moveTo(cx - r, cy - r)
        lineTo(cx + r, cy - r)
        lineTo(cx + r, cy + r)
        lineTo(cx - r, cy + r)
        lineTo(cx - r, cy - r)
    }

    private fun trianglePath(cx: Float, cy: Float, r: Float): Path = Path().apply {
        moveTo(cx, cy - r)
        lineTo(cx + r, cy + r * 0.85f)
        lineTo(cx - r, cy + r * 0.85f)
        lineTo(cx, cy - r)
    }

    private fun starPath(cx: Float, cy: Float, outerR: Float, innerR: Float): Path = Path().apply {
        val points = 10
        for (i in 0..points) {
            val angle = -PI / 2.0 + (PI * i) / 5.0
            val rad = if (i % 2 == 0) outerR else innerR
            val x = cx + (rad * cos(angle)).toFloat()
            val y = cy + (rad * sin(angle)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
    }

    private fun heartPath(cx: Float, cy: Float, scale: Float): Path = Path().apply {
        val s = scale / 16f
        val steps = 56
        for (i in 0..steps) {
            val t = (2.0 * PI * i) / steps
            val x = 16.0 * sin(t) * sin(t) * sin(t)
            val y = -(13.0 * cos(t) - 5.0 * cos(2.0 * t) - 2.0 * cos(3.0 * t) - cos(4.0 * t))
            val px = cx + (x * s).toFloat()
            val py = cy + (y * s).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
    }

    private fun spiralPath(cx: Float, cy: Float, maxR: Float): Path = Path().apply {
        val steps = 72
        for (i in 0..steps) {
            val frac = i.toFloat() / steps
            val a = frac * 6.0 * PI
            val r = frac * maxR
            val x = cx + (r * cos(a)).toFloat()
            val y = cy + (r * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
    }

    private fun flowerPaths(cx: Float, cy: Float, r: Float): List<Pair<Path, Long>> {
        val list = mutableListOf<Pair<Path, Long>>()
        val petals = 6
        val pr = r * 0.42f
        val orbit = r * 0.52f
        for (i in 0 until petals) {
            val a = (2.0 * PI * i) / petals
            val px = cx + (orbit * cos(a)).toFloat()
            val py = cy + (orbit * sin(a)).toFloat()
            list += circlePath(px, py, pr, 24) to 280L
        }
        list += circlePath(cx, cy, r * 0.25f, 20) to 240L
        return list
    }

    private fun housePaths(cx: Float, cy: Float, r: Float): List<Pair<Path, Long>> {
        val wall = Path().apply {
            moveTo(cx - r * 0.75f, cy - r * 0.1f)
            lineTo(cx + r * 0.75f, cy - r * 0.1f)
            lineTo(cx + r * 0.75f, cy + r * 0.9f)
            lineTo(cx - r * 0.75f, cy + r * 0.9f)
            lineTo(cx - r * 0.75f, cy - r * 0.1f)
        }
        val roof = Path().apply {
            moveTo(cx - r * 0.9f, cy - r * 0.1f)
            lineTo(cx, cy - r * 0.95f)
            lineTo(cx + r * 0.9f, cy - r * 0.1f)
        }
        val door = Path().apply {
            moveTo(cx - r * 0.2f, cy + r * 0.9f)
            lineTo(cx - r * 0.2f, cy + r * 0.35f)
            lineTo(cx + r * 0.2f, cy + r * 0.35f)
            lineTo(cx + r * 0.2f, cy + r * 0.9f)
        }
        return listOf(wall to 550L, roof to 450L, door to 380L)
    }

    private fun smileyPaths(cx: Float, cy: Float, r: Float): List<Pair<Path, Long>> {
        val face = circlePath(cx, cy, r, 40)
        val leftEye = circlePath(cx - r * 0.35f, cy - r * 0.25f, r * 0.10f, 16)
        val rightEye = circlePath(cx + r * 0.35f, cy - r * 0.25f, r * 0.10f, 16)
        val smile = Path().apply {
            val steps = 24
            for (i in 0..steps) {
                val a = PI * 0.18 + (PI * 0.64 * i) / steps
                val x = cx + (r * 0.52f * cos(a)).toFloat()
                val y = cy + (r * 0.45f * sin(a)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        return listOf(face to 650L, leftEye to 180L, rightEye to 180L, smile to 380L)
    }
}

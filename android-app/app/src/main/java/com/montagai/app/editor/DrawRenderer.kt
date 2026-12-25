package com.montagai.app.editor

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.montagai.app.data.DrawStroke
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Renders freehand drawing overlays (pen, neon, marker, dotted, arrow + eraser) onto an
 * [android.graphics.Canvas]. Shared by the native preview/exporter overlay and the drawing editor,
 * so what you draw is exactly what is rendered.
 */
object DrawRenderer {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val brushStyles: List<Pair<String, String>> = listOf(
        "solid" to "قلم",
        "neon" to "نيون",
        "marker" to "قلم عريض",
        "dots" to "منقّط",
        "arrow" to "سهم",
    )

    fun parse(raw: String): List<DrawStroke> =
        runCatching { json.decodeFromString<List<DrawStroke>>(raw) }.getOrDefault(emptyList())

    fun encode(strokes: List<DrawStroke>): String = json.encodeToString(strokes)

    fun draw(canvas: Canvas, strokes: List<DrawStroke>, width: Float, height: Float, alphaMul: Float = 1f) {
        if (strokes.isEmpty() || width <= 0f || height <= 0f) return
        val shortSide = min(width, height)
        // Eraser strokes need an offscreen layer so they only remove drawing pixels, never the video
        // below. Skip the layer when there is nothing to erase (saves a full-canvas copy per frame).
        val hasEraser = strokes.any { it.erase }
        val layer = if (hasEraser) canvas.saveLayer(0f, 0f, width, height, null) else -1
        for (s in strokes) {
            if (s.points.size < 2) continue
            val baseWidth = (s.width * shortSide).coerceAtLeast(1.5f)
            val alpha = (s.alpha * alphaMul).coerceIn(0f, 1f)
            if (alpha <= 0.004f) continue
            if (s.erase) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    strokeWidth = baseWidth * 2.2f
                    color = Color.BLACK
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                }
                if (s.points.size == 2) {
                    canvas.drawCircle(s.points[0] * width, s.points[1] * height, baseWidth * 1.1f, p)
                } else {
                    canvas.drawPath(buildPath(s, width, height), p)
                }
                continue
            }
            when (s.style) {
                "neon" -> drawNeon(canvas, s, width, height, baseWidth, alpha)
                "marker" -> drawMarker(canvas, s, width, height, baseWidth, alpha)
                "dots" -> drawDots(canvas, s, width, height, baseWidth, alpha)
                "arrow" -> drawArrow(canvas, s, width, height, baseWidth, alpha)
                else -> drawSolid(canvas, s, width, height, baseWidth, alpha)
            }
        }
        if (hasEraser) canvas.restoreToCount(layer)
    }

    private fun buildPath(s: DrawStroke, width: Float, height: Float): Path {
        val path = Path()
        path.moveTo(s.points[0] * width, s.points[1] * height)
        var i = 2
        while (i + 1 < s.points.size) {
            path.lineTo(s.points[i] * width, s.points[i + 1] * height)
            i += 2
        }
        return path
    }

    private fun strokePaint(color: Int, alpha: Float, strokeWidth: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.strokeWidth = strokeWidth
        this.color = color
        this.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
    }

    private fun withAlpha(colorLong: Long, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        return Color.argb(a, Color.red(colorLong.toInt()), Color.green(colorLong.toInt()), Color.blue(colorLong.toInt()))
    }

    private fun drawSolid(canvas: Canvas, s: DrawStroke, w: Float, h: Float, strokeWidth: Float, alpha: Float) {
        val paint = strokePaint(withAlpha(s.color, alpha), 1f, strokeWidth)
        if (s.points.size == 2) {
            canvas.drawCircle(s.points[0] * w, s.points[1] * h, strokeWidth / 2f, paint.apply { style = Paint.Style.FILL })
        } else {
            canvas.drawPath(buildPath(s, w, h), paint)
        }
    }

    private fun drawDot(canvas: Canvas, s: DrawStroke, w: Float, h: Float, radius: Float, alpha: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = withAlpha(s.color, alpha)
        }
        canvas.drawCircle(s.points[0] * w, s.points[1] * h, radius, paint)
    }

    private fun drawNeon(canvas: Canvas, s: DrawStroke, w: Float, h: Float, strokeWidth: Float, alpha: Float) {
        if (s.points.size == 2) {
            drawDot(canvas, s, w, h, strokeWidth * 0.9f, alpha * 0.35f)
            drawDot(canvas, s, w, h, strokeWidth * 0.45f, alpha)
            return
        }
        val c = s.color.toInt()
        val core = Color.rgb(
            (Color.red(c) + (255 - Color.red(c)) * 0.55f).toInt(),
            (Color.green(c) + (255 - Color.green(c)) * 0.55f).toInt(),
            (Color.blue(c) + (255 - Color.blue(c)) * 0.55f).toInt(),
        )
        val path = buildPath(s, w, h)
        canvas.drawPath(path, strokePaint(withAlpha(s.color, alpha * 0.20f), 1f, strokeWidth * 2.4f))
        canvas.drawPath(path, strokePaint(withAlpha(s.color, alpha * 0.45f), 1f, strokeWidth * 1.5f))
        canvas.drawPath(path, strokePaint(withAlpha(core.toLong() and 0xFFFFFFFFL, alpha), 1f, strokeWidth * 0.72f))
    }

    private fun drawMarker(canvas: Canvas, s: DrawStroke, w: Float, h: Float, strokeWidth: Float, alpha: Float) {
        if (s.points.size == 2) {
            drawDot(canvas, s, w, h, strokeWidth * 0.95f, alpha * 0.6f)
            return
        }
        val path = buildPath(s, w, h)
        canvas.drawPath(path, strokePaint(withAlpha(s.color, alpha * 0.42f), 1f, strokeWidth * 1.9f))
        canvas.drawPath(path, strokePaint(withAlpha(s.color, alpha * 0.75f), 1f, strokeWidth * 1.15f))
    }

    private fun drawDots(canvas: Canvas, s: DrawStroke, w: Float, h: Float, strokeWidth: Float, alpha: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = withAlpha(s.color, alpha)
        }
        val radius = strokeWidth * 0.62f
        val spacing = (strokeWidth * 2.6f).coerceAtLeast(radius * 2.2f)
        var carry = 0f
        var px = s.points[0] * w
        var py = s.points[1] * h
        canvas.drawCircle(px, py, radius, paint)
        var i = 2
        while (i + 1 < s.points.size) {
            val nx = s.points[i] * w
            val ny = s.points[i + 1] * h
            val dx = nx - px
            val dy = ny - py
            val len = hypot(dx, dy)
            if (len > 0.01f) {
                var dist = spacing - carry
                while (dist <= len) {
                    val t = dist / len
                    canvas.drawCircle(px + dx * t, py + dy * t, radius, paint)
                    dist += spacing
                }
                carry = (carry + len) % spacing
                px = nx
                py = ny
            }
            i += 2
        }
    }

    private fun drawArrow(canvas: Canvas, s: DrawStroke, w: Float, h: Float, strokeWidth: Float, alpha: Float) {
        // A tap without movement has only one point (2 floats) — draw a dot instead of crashing
        // while looking for a previous segment to aim the arrow head.
        if (s.points.size < 4) {
            drawDot(canvas, s, w, h, strokeWidth * 0.7f, alpha)
            return
        }
        val path = buildPath(s, w, h)
        val paint = strokePaint(withAlpha(s.color, alpha), 1f, strokeWidth)
        canvas.drawPath(path, paint)
        // Arrow head at the last point, pointing along the last segment.
        var i = s.points.size - 2
        var x2 = s.points[i] * w
        var y2 = s.points[i + 1] * h
        var x1 = s.points[i - 2] * w
        var y1 = s.points[i - 1] * h
        while (i >= 4 && hypot(x2 - x1, y2 - y1) < 0.5f) {
            i -= 2
            x1 = s.points[i - 2] * w
            y1 = s.points[i - 1] * h
        }
        val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
        val headLen = (strokeWidth * 3.2f).coerceAtLeast(12f)
        val spread = Math.toRadians(30.0)
        val head = Path().apply {
            moveTo(x2, y2)
            lineTo(
                (x2 - headLen * cos(angle - spread)).toFloat(),
                (y2 - headLen * sin(angle - spread)).toFloat(),
            )
            moveTo(x2, y2)
            lineTo(
                (x2 - headLen * cos(angle + spread)).toFloat(),
                (y2 - headLen * sin(angle + spread)).toFloat(),
            )
        }
        canvas.drawPath(head, paint)
    }
}

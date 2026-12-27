package dev.sabahat.photos.ui.places

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import dev.sabahat.photos.R
import dev.sabahat.photos.ui.dp
import kotlin.random.Random

/**
 * Decoration that reads as a city map: bent side streets, a few main roads, a river and parks. Made up, the same every
 * time, and built once per size, so drawing it is four paths.
 */
internal class StreetPattern(private val context: Context) {
    private val streets = Path()
    private val roads = Path()
    private val river = Path()
    private val parks = Path()

    private fun stroke(widthDp: Float, alpha: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = context.getColor(R.color.map_line)
        this.alpha = alpha
        strokeWidth = widthDp * context.resources.displayMetrics.density
    }

    private val streetPaint = stroke(1f, 200)
    private val roadPaint = stroke(3f, 255)
    private val riverPaint = stroke(14f, 150)
    private val parkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.map_line); alpha = 80 }

    fun layOut(width: Int, height: Int) {
        listOf(streets, roads, river, parks).forEach { it.rewind() }
        if (width == 0 || height == 0) return
        val random = Random(SEED)
        fun jitter(d: Float) = (random.nextFloat() - 0.5f) * 2 * d
        val w = width.toFloat()
        val h = height.toFloat()
        val gap = context.dp(30).toFloat()

        // Side streets: a loose grid with bends and missing stretches, turned a little.
        val reach = maxOf(w, h)
        val columns = ((w + 2 * reach / 4) / gap).toInt()
        val rows = ((h + 2 * reach / 4) / gap).toInt()
        val points = Array(rows + 1) { r ->
            Array(columns + 1) { c ->
                val x = c * gap - reach / 4 + jitter(gap * 0.22f)
                val y = r * gap - reach / 4 + jitter(gap * 0.22f)
                floatArrayOf(x + (y - h / 2) * TILT, y - (x - w / 2) * TILT)
            }
        }
        fun street(a: FloatArray, b: FloatArray) {
            if (random.nextFloat() < 0.22f) return
            streets.moveTo(a[0], a[1])
            streets.lineTo(b[0], b[1])
        }
        for (r in 0..rows) for (c in 0..columns) {
            if (c < columns) street(points[r][c], points[r][c + 1])
            if (r < rows) street(points[r][c], points[r + 1][c])
        }

        // Main roads cross the whole picture.
        fun road(x0: Float, y0: Float, x1: Float, y1: Float) {
            roads.moveTo(x0 * w, y0 * h)
            roads.cubicTo((x0 + (x1 - x0) / 3) * w + jitter(gap * 2), (y0 + (y1 - y0) / 3) * h + jitter(gap * 2),
                (x0 + (x1 - x0) * 2 / 3) * w + jitter(gap * 2), (y0 + (y1 - y0) * 2 / 3) * h + jitter(gap * 2), x1 * w, y1 * h)
        }
        road(-0.05f, 0.72f, 1.05f, 0.38f)
        road(0.30f, -0.05f, 0.46f, 1.05f)
        road(-0.05f, 0.18f, 1.05f, 0.86f)
        road(0.78f, -0.05f, 0.66f, 1.05f)

        river.moveTo(-0.05f * w, 0.50f * h)
        river.cubicTo(0.25f * w, 0.30f * h, 0.45f * w, 0.95f * h, 0.70f * w, 0.74f * h)
        river.cubicTo(0.86f * w, 0.60f * h, 0.90f * w, 0.90f * h, 1.05f * w, 0.82f * h)

        for ((x, y) in listOf(0.12f to 0.62f, 0.55f to 0.28f, 0.84f to 0.55f)) {
            parks.addRoundRect(x * w, y * h, x * w + gap * (1.4f + random.nextFloat()), y * h + gap * (0.8f + random.nextFloat()),
                gap / 3, gap / 3, Path.Direction.CW)
        }
    }

    fun draw(c: Canvas) {
        c.drawPath(parks, parkPaint)
        c.drawPath(river, riverPaint)
        c.drawPath(streets, streetPaint)
        c.drawPath(roads, roadPaint)
    }

    private companion object {
        const val SEED = 7
        const val TILT = 0.18f
    }
}

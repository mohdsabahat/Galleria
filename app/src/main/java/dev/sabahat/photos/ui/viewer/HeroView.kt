package dev.sabahat.photos.ui.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * One photo on its way between a grid tile ([progress] 0, cropped to the square) and the full screen
 * ([progress] 1, fitted whole, or where a finger dragged it: [setOpen]). Only draws: no layout while it moves.
 */
class HeroView(context: Context) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tile = RectF()
    private val frame = RectF()
    private val dest = RectF()
    private var bitmap: Bitmap? = null
    var progress = 0f
        set(value) { field = value; invalidate() }

    private var openScale = 1f
    private var openX = 0f
    private var openY = 0f

    /** The open end of the way: the fitted photo scaled around the middle and moved. */
    fun setOpen(scale: Float, x: Float, y: Float) { openScale = scale; openX = x; openY = y }

    fun set(bmp: Bitmap, from: RectF) { bitmap = bmp; tile.set(from); invalidate() }

    override fun onDraw(c: Canvas) {
        val b = bitmap ?: return
        val p = progress
        fun mix(a: Float, z: Float) = a + (z - a) * p
        val fit = min(width / b.width.toFloat(), height / b.height.toFloat()) * openScale
        val crop = max(tile.width() / b.width, tile.height() / b.height)
        val fitW = b.width * fit
        val fitH = b.height * fit
        // The visible window grows from the tile to the fitted photo; the picture inside scales with it.
        frame.set(mix(tile.left, (width - fitW) / 2 + openX), mix(tile.top, (height - fitH) / 2 + openY), mix(tile.right, (width + fitW) / 2 + openX), mix(tile.bottom, (height + fitH) / 2 + openY))
        val s = mix(crop, fit)
        dest.set(frame.centerX() - b.width * s / 2, frame.centerY() - b.height * s / 2, frame.centerX() + b.width * s / 2, frame.centerY() + b.height * s / 2)
        c.clipRect(frame)
        c.drawBitmap(b, null, dest, paint)
    }
}

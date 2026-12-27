package dev.sabahat.photos.ui.grid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.ImageView
import dev.sabahat.photos.R
import dev.sabahat.photos.ui.dp

class SquareImageView(context: Context) : ImageView(context) {
    /** Exact height in px, or 0 for as high as wide. */
    var side = 0
        set(value) { if (field != value) { field = value; requestLayout() } }

    init { scaleType = ScaleType.CENTER_CROP }

    /** Marks a video with a small play sign. */
    var video = false
        set(value) { if (field != value) { field = value; invalidate() } }

    /** A few words at the bottom right. */
    var note: String? = null
        set(value) { if (field != value) { field = value; invalidate() } }
    private val words by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; textSize = 12 * resources.displayMetrics.scaledDensity; isFakeBoldText = true } }

    private fun drawNote(c: Canvas, text: String) {
        val m = dp(6).toFloat()
        val w = words.measureText(text)
        val h = words.descent() - words.ascent()
        c.drawRoundRect(width - w - 3 * m, height - h - 1.6f * m, width - m, height - m, h / 2, h / 2, shade)
        c.drawText(text, width - w - 2 * m, height - 1.3f * m - words.descent(), words)
    }

    /** While choosing photos: 0 not choosing, 1 an empty circle, 2 ticked. */
    var mark = 0
        set(value) { if (field != value) { field = value; invalidate() } }
    private val ring by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat() } }
    private val fill by lazy { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val tick by lazy { context.getDrawable(R.drawable.ic_check)!!.mutate().apply { setTint(0xFF000000.toInt()) } }

    private fun drawMark(c: Canvas) {
        val r = dp(12).toFloat()
        val x = width - r - dp(8)
        val y = r + dp(8)
        fill.color = if (mark == 2) -1 else 0x66000000
        c.drawCircle(x, y, r, fill)
        c.drawCircle(x, y, r, ring)
        if (mark != 2) return
        val s = dp(9)
        tick.setBounds(x.toInt() - s, y.toInt() - s, x.toInt() + s, y.toInt() + s)
        tick.draw(c)
    }

    override fun onDraw(c: Canvas) {
        if (mark == 2) { // drawn smaller, not scaled: the pinch and the flow own the view's scale
            c.drawColor(context.getColor(R.color.background))
            c.save()
            c.scale(CHOSEN, CHOSEN, width / 2f, height / 2f)
            super.onDraw(c)
            c.restore()
        } else super.onDraw(c)
        if (mark != 0) drawMark(c)
        note?.let { drawNote(c, it) }
        if (!video) return
        val s = dp(20)
        val m = dp(6)
        play.setBounds(m, height - m - s, m + s, height - m)
        c.drawCircle(m + s / 2f, height - m - s / 2f, s * 0.62f, shade)
        play.draw(c)
    }
    private val play by lazy { context.getDrawable(R.drawable.ic_play)!!.mutate().apply { setTint(-1) } }
    private val shade by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x80000000.toInt() } }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        super.onMeasure(widthMeasureSpec, if (side > 0) MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY) else widthMeasureSpec)

    private companion object { const val CHOSEN = 0.86f }

    /** Cut off by the right edge while tiles flow: the rest is drawn on the next row. */
    var wraps = false

    fun resetTransform() {
        scaleX = 1f; scaleY = 1f
        translationX = 0f; translationY = 0f
        alpha = 1f
        wraps = false
    }
}

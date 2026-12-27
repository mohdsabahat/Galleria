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

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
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

    /** Cut off by the right edge while tiles flow: the rest is drawn on the next row. */
    var wraps = false

    fun resetTransform() {
        scaleX = 1f; scaleY = 1f
        translationX = 0f; translationY = 0f
        alpha = 1f
        wraps = false
    }
}

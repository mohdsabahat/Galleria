package dev.sabahat.photos.ui.collections

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.ThumbnailLoader
import dev.sabahat.photos.ui.*

/**
 * Photos of this day in earlier years, fading slowly from one to the next, up to the top edge of the screen.
 * It moves only while [playing] says it can be seen, and not at all when the owner has turned animations off.
 */
class OnThisDay(context: Context, private val loader: ThumbnailLoader, private val playing: () -> Boolean, private val onOpen: (Slide) -> Unit) : FrameLayout(context) {
    /** One photo and what stands under it. [set]: which memory it belongs to. */
    class Slide(val id: Long, val set: Int, val over: String, val title: String, val sub: String)

    /** Fills its frame; what does not fit is cut more at the bottom than at the top, where heads are. */
    private class Picture(context: Context) : ImageView(context) {
        init { scaleType = ScaleType.MATRIX }

        fun show(b: Bitmap) { setImageBitmap(b); place() }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); place() }

        private fun place() {
            val d = drawable ?: return
            if (width == 0 || d.intrinsicWidth <= 0) return
            val s = maxOf(width / d.intrinsicWidth.toFloat(), height / d.intrinsicHeight.toFloat())
            imageMatrix = Matrix().apply {
                setScale(s, s)
                postTranslate((width - d.intrinsicWidth * s) / 2, (height - d.intrinsicHeight * s) * 0.3f)
            }
        }
    }

    private var slides = emptyList<Slide>()
    private var at = 0
    private var front = Picture(context)
    private var back = Picture(context)
    private var task: ThumbnailLoader.Task? = null
    private val over = context.label("", 14, 0xE6FFFFFF.toInt(), bold = true).singleLine()
    private val title = context.label("", 28, -1, bold = true).singleLine()
    private val sub = context.label("", 15, 0xE6FFFFFF.toInt()).singleLine()
    private val next = Runnable { advance() }

    init {
        setBackgroundColor(context.getColor(R.color.surface))
        addView(back, LayoutParams(MATCH, MATCH))
        addView(front, LayoutParams(MATCH, MATCH))
        addView(context.column {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, 0x99000000.toInt(), 0xCC000000.toInt()))
            setPadding(dp(16), dp(56), dp(16), dp(16))
            addView(over); addView(title); addView(sub)
        }, LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        foreground = context.ripple(null, 0)
        asButton()
        setOnClickListener { slides.getOrNull(at)?.let(onOpen) }
    }

    /** The same photos again change nothing, so a library update does not restart the show. */
    fun show(new: List<Slide>) {
        if (new.map { it.id } == slides.map { it.id }) return
        slides = new
        at = 0
        load(fade = false)
    }

    private fun load(fade: Boolean) {
        val s = slides.getOrNull(at) ?: return
        task?.cancel()
        // Not kept in memory: a few screen-wide pictures would push out the library's tiles.
        task = loader.load(s.id, resources.displayMetrics.widthPixels, keep = false) { b ->
            write(s)
            front.animate().cancel()
            if (!fade) { front.alpha = 1f; front.show(b); back.setImageDrawable(null); rest(); return@load }
            back.alpha = 1f
            val old = front
            front = back
            back = old
            front.alpha = 0f
            front.show(b)
            removeView(front)
            addView(front, 1) // over the old one, under the text
            front.animate().alpha(1f).setDuration(FADE_MS).withEndAction { back.setImageDrawable(null); rest() }.start()
        }
    }

    private fun write(s: Slide) {
        over.text = s.over
        title.text = s.title
        sub.text = s.sub
        contentDescription = context.getString(R.string.hero_description, s.over, s.title, s.sub)
    }

    private fun rest() {
        removeCallbacks(next)
        if (isAttachedToWindow && windowVisibility == View.VISIBLE && slides.size > 1 && ValueAnimator.areAnimatorsEnabled()) postDelayed(next, STAY_MS)
    }

    private fun advance() {
        if (!playing()) { rest(); return }
        at = (at + 1) % slides.size
        load(fade = true)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); rest() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); removeCallbacks(next) }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); if (visibility == View.VISIBLE) rest() else removeCallbacks(next) }

    private companion object {
        const val FADE_MS = 1500L
        const val STAY_MS = 4500L
    }
}

package dev.sabahat.photos.ui.grid

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import dev.sabahat.photos.R
import dev.sabahat.photos.ui.WRAP
import dev.sabahat.photos.ui.column
import dev.sabahat.photos.ui.dp
import dev.sabahat.photos.ui.iconButton
import dev.sabahat.photos.ui.label
import dev.sabahat.photos.ui.lp
import dev.sabahat.photos.ui.singleLine

/**
 * Not a bar: a gradient that content scrolls under, heading on the left, buttons on the right.
 * Over photos ([onPhotos]) it is dark with white text. On plain screens it fades from the background colour,
 * because white text on a white page could not be read in the light theme.
 */
class HeaderOverlay(context: Context, private var title: String, onPhotos: Boolean, onBack: (() -> Unit)? = null) : FrameLayout(context) {
    private val content = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private var subtitle = ""
    private var chosen: Pair<String, String>? = null // instead of title and subtitle while choosing photos
    private var onDone: () -> Unit = {}
    private val buttons = ArrayList<View>()
    // The header scrim is the one gradient in the app.
    private val scrim = GradientDrawable().apply { orientation = GradientDrawable.Orientation.TOP_BOTTOM }
    private var shades = IntArray(5)
    private val blend = ArgbEvaluator()
    private var fading: ValueAnimator? = null
    private val heading = context.label(title, if (onBack == null) 24 else 20, bold = true).singleLine().apply {
        typeface = Typeface.DEFAULT_BOLD
        paint.isFakeBoldText = true // some phones' fonts have no bold of their own
        isAccessibilityHeading = true
    }
    private val sub = context.label("", 13).singleLine().apply { visibility = View.GONE }
    private val done = context.iconButton(R.drawable.ic_close, context.getString(R.string.stop_choosing)) { onDone() }.apply { visibility = View.GONE }

    /** Over photos: dark gradient, white and bold. On a plain page: the page's own colours. */
    var onPhotos = onPhotos
        set(value) { if (field != value) { field = value; colour(fade = true) } }

    init {
        onBack?.let { content.addView(context.iconButton(R.drawable.ic_back, context.getString(R.string.back), onClick = it).also(buttons::add), lp(48, 48, start = 4)) }
        content.addView(context.column { addView(heading); addView(sub) }, lp(0, WRAP, 1f, start = if (onBack == null) 16 else 4, end = 8))
        content.addView(done, lp(48, 48))
        background = scrim
        content.setPaddingRelative(0, 0, dp(8), 0)
        colour(fade = false)
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, dp(CONTENT_DP)))
    }

    fun addAction(icon: Int, desc: String, onClick: () -> Unit) =
        context.iconButton(icon, desc, foreground(), onClick).also { content.addView(it, lp(48, 48)); buttons += it }

    fun addAction(v: View) { content.addView(v, lp(WRAP, 48)); buttons += v }

    private fun foreground() = if (onPhotos) Color.WHITE else context.getColor(R.color.text)

    private fun shade(colours: IntArray) {
        shades = colours
        scrim.colors = colours
    }

    private fun colour(fade: Boolean) {
        val bg = context.getColor(R.color.background) and 0xFFFFFF
        val from = shades
        val to = if (onPhotos) intArrayOf(0xB3000000.toInt(), 0x8C000000.toInt(), 0x66000000, 0x33000000, 0)
        else intArrayOf(0xFF000000.toInt() or bg, 0xFA000000.toInt() or bg, 0xF5000000.toInt() or bg, 0xEB000000.toInt() or bg, bg) // solid until below the title
        fading?.cancel()
        if (fade) fading = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FADE_MS
            addUpdateListener { a -> shade(IntArray(to.size) { blend.evaluate(a.animatedFraction, from[it], to[it]) as Int }) }
            start()
        } else shade(to)
        val fg = foreground()
        heading.setTextColor(fg)
        sub.setTextColor(if (onPhotos) fg else context.getColor(R.color.text_secondary))
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (onPhotos) 15f else 13f)
        sub.typeface = if (onPhotos) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        sub.paint.isFakeBoldText = onPhotos
        sub.invalidate()
        for (t in listOf(heading, sub)) if (onPhotos) t.setShadowLayer(dp(3).toFloat(), 0f, 0f, 0x80000000.toInt()) else t.setShadowLayer(0f, 0f, 0f, 0)
        (buttons + done).forEach { (it as? ImageView)?.imageTintList = ColorStateList.valueOf(fg) }
    }

    /** While choosing photos: [text] and [detail] in place of the title, and one button to stop. Null: back to normal. */
    fun choose(text: String?, detail: String = "", onDone: () -> Unit = {}) {
        this.onDone = onDone
        val was = chosen != null
        chosen = text?.let { it to detail }
        write()
        if (was == (text != null)) return
        buttons.forEach { it.visibility = if (text == null) View.VISIBLE else View.GONE }
        done.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    private fun write() {
        heading.text = chosen?.first ?: title
        val line = chosen?.second ?: subtitle
        if (sub.text.toString() != line) sub.text = line
        sub.visibility = if (line.isEmpty()) View.GONE else View.VISIBLE
    }

    /** [extra] px more gradient below the heading, for controls that float there. */
    fun setTopInset(px: Int, extra: Int = 0) {
        setPadding(0, px, 0, 0)
        layoutParams = layoutParams.apply { height = px + dp(CONTENT_DP) + extra }
    }

    fun setTitle(text: String) { title = text; write() }

    fun setSubtitle(text: String) {
        if (subtitle == text) return
        subtitle = text
        write()
    }

    companion object {
        const val CONTENT_DP = 64
        private const val FADE_MS = 150L
    }
}

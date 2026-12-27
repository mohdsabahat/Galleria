package dev.sabahat.photos.ui.grid

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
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
class HeaderOverlay(context: Context, title: String, onPhotos: Boolean, onBack: (() -> Unit)? = null) : FrameLayout(context) {
    private val content = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val fg = if (onPhotos) Color.WHITE else context.getColor(R.color.text)
    private val heading = context.label(title, if (onBack == null) 24 else 20, fg, bold = true).singleLine().apply { isAccessibilityHeading = true }
    private val sub = context.label("", 13, if (onPhotos) 0xCCFFFFFF.toInt() else context.getColor(R.color.text_secondary)).singleLine().apply { visibility = View.GONE }

    init {
        val bg = context.getColor(R.color.background) and 0xFFFFFF
        // The header scrim is the one gradient in the app.
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            if (onPhotos) intArrayOf(0xB3000000.toInt(), 0x66000000, Color.TRANSPARENT)
            else intArrayOf(0xFF000000.toInt() or bg, 0xF2000000.toInt() or bg, 0xE6000000.toInt() or bg, bg),
        )
        onBack?.let { content.addView(context.iconButton(R.drawable.ic_back, context.getString(R.string.back), fg, it), lp(48, 48, start = 4)) }
        content.addView(context.column { addView(heading); addView(sub) }, lp(0, WRAP, 1f, start = if (onBack == null) 16 else 4, end = 8))
        content.setPaddingRelative(0, 0, dp(8), 0)
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, dp(CONTENT_DP)))
    }

    fun addAction(icon: Int, desc: String, onClick: () -> Unit) =
        context.iconButton(icon, desc, fg, onClick).also { content.addView(it, lp(48, 48)) }

    fun addAction(v: View) = content.addView(v, lp(WRAP, 48))

    /** [extra] px more gradient below the heading, for controls that float there. */
    fun setTopInset(px: Int, extra: Int = 0) {
        setPadding(0, px, 0, 0)
        layoutParams = layoutParams.apply { height = px + dp(CONTENT_DP) + extra }
    }

    fun setTitle(text: String) { heading.text = text }

    fun setSubtitle(text: String) {
        if (sub.text.toString() == text) return
        sub.text = text
        sub.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    companion object { const val CONTENT_DP = 64 }
}

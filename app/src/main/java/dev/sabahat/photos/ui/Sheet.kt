package dev.sabahat.photos.ui

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.dynamicanimation.animation.DynamicAnimation
import dev.sabahat.photos.R

/** Bottom sheet, at most 480 dp wide. Tap outside or press back to close. */
class Sheet(private val shell: AppShell, title: String, fill: LinearLayout.(Sheet) -> Unit) : Screen(shell.context) {
    override val darkTop = true
    private val scrim = View(context).apply {
        setBackgroundColor(0x99000000.toInt()); alpha = 0f
        contentDescription = context.getString(R.string.close)
        setOnClickListener { shell.pop() }
    }
    private val panel = context.column {
        background = context.rounded(context.getColor(R.color.sheet), 20)
        isClickable = true
        addView(context.label(title, 20, bold = true).apply { isAccessibilityHeading = true }, lp(MATCH, WRAP, start = 20, end = 20, top = 20, bottom = 8))
        fill(this@Sheet)
    }
    private val scroll = ScrollView(context).apply { clipToPadding = false; addView(panel, LayoutParams(MATCH, WRAP)) }

    override fun animateIn() = true // starts itself below

    init {
        addView(scrim, LayoutParams(MATCH, MATCH))
        val width = minOf(resources.displayMetrics.widthPixels, dp(480))
        addView(scroll, LayoutParams(width, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        scrim.animate().alpha(1f).setDuration(200).start()
        scroll.translationY = resources.displayMetrics.heightPixels / 2f
        scroll.springTo(DynamicAnimation.TRANSLATION_Y, 0f)
    }

    /** The panel runs 20 dp past the bottom edge so only its top corners look round. */
    override fun onInsets(top: Int, bottom: Int) {
        panel.setPadding(0, 0, 0, bottom + dp(36))
        (scroll.layoutParams as LayoutParams).apply { topMargin = top + dp(24); bottomMargin = -dp(20) }
        scroll.requestLayout()
    }

    override fun animateOut(done: () -> Unit): Boolean {
        scrim.animate().alpha(0f).setDuration(160).start()
        scroll.animate().translationY(scroll.height.toFloat()).setDuration(180).withEndAction(done).start()
        return true
    }
}

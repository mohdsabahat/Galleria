package dev.sabahat.photos.ui

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.doOnLayout
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import dev.sabahat.photos.R

/** One line of a [GlassMenu]. [picture]: a coloured icon, such as that of an app. [bind] may change the line later on. */
class MenuItem(val icon: Int, val text: String, val picture: Drawable? = null, val bind: (LinearLayout) -> Unit = {}, val run: () -> Unit)

/**
 * A short menu that grows out of [anchor], the button that opened it: downwards from the upper half of the screen,
 * upwards from the lower one. Null in [items] is a dividing line. Tap outside or press back to close.
 */
class GlassMenu(private val shell: AppShell, anchor: View, items: List<MenuItem?>, night: Boolean) : Screen(shell.context) {
    override val darkTop = shell.topIsDark
    private val down: Boolean
    private val panel: GlassBox

    init {
        accessibilityPaneTitle = context.getString(R.string.more)
        addView(View(context).apply {
            contentDescription = context.getString(R.string.close)
            setOnClickListener { shell.close(this@GlassMenu) }
        }, LayoutParams(MATCH, MATCH))

        val colour = if (night) Color.WHITE else context.getColor(R.color.text)
        panel = GlassBox(shell, shell.topView, RADIUS_DP, night)
        panel.addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(context.column {
                setPadding(0, dp(8), 0, dp(8))
                items.forEach { item ->
                    if (item == null) addView(View(context).apply { setBackgroundColor(colour and 0xFFFFFF or 0x2E000000) }, lp(MATCH, 1, start = 18, end = 18, top = 6, bottom = 6))
                    else addView(line(item, colour), lp(MATCH, WRAP))
                }
            }, LayoutParams(MATCH, WRAP))
        }, LayoutParams(MATCH, WRAP))

        val at = IntArray(2).also(anchor::getLocationInWindow)
        val origin = IntArray(2).also(shell::getLocationInWindow)
        val top = at[1] - origin[1]
        val side = (shell.width - (at[0] - origin[0]) - anchor.width).coerceAtLeast(dp(12))
        down = top + anchor.height / 2 < shell.height / 2
        addView(panel, LayoutParams(dp(WIDTH_DP), WRAP, (if (down) Gravity.TOP else Gravity.BOTTOM) or Gravity.RIGHT).apply {
            rightMargin = side
            if (down) topMargin = top else bottomMargin = shell.height - top + dp(8)
        })
    }

    private fun line(item: MenuItem, colour: Int) = context.row {
        minimumHeight = dp(48)
        setPadding(dp(18), dp(4), dp(18), dp(4))
        background = context.ripple(null, 0)
        addView(if (item.picture == null) context.icon(item.icon, colour) else ImageView(context).apply { setImageDrawable(item.picture) }, lp(24, 24, end = 14))
        addView(context.label(item.text, 15, colour), lp(0, WRAP, 1f))
        contentDescription = item.text
        asButton()
        setOnClickListener { shell.close(this@GlassMenu); item.run() }
        item.bind(this)
    }

    /** Room for the bars at the other end, for a menu longer than the screen. */
    override fun onInsets(top: Int, bottom: Int) {
        (panel.layoutParams as LayoutParams).apply { if (down) bottomMargin = bottom + dp(16) else topMargin = top + dp(16) }
        panel.requestLayout()
    }

    override fun animateIn(): Boolean {
        panel.alpha = 0f
        panel.scaleX = START; panel.scaleY = START
        panel.doOnLayout {
            panel.pivotX = panel.width.toFloat()
            panel.pivotY = if (down) 0f else panel.height.toFloat()
            panel.animate().alpha(1f).setDuration(120).start()
            scaleTo(1f)
        }
        return true
    }

    private var springs = emptyList<SpringAnimation>()

    /** Closing during the opening turns round where it is. */
    private fun scaleTo(target: Float) {
        springs.forEach { it.cancel() }
        springs = listOf(DynamicAnimation.SCALE_X, DynamicAnimation.SCALE_Y).map { panel.springTo(it, target) }
    }

    /** The opening backwards: it shrinks into the button, and fades on the last part of the way. */
    override fun animateOut(done: () -> Unit): Boolean {
        scaleTo(START)
        panel.animate().alpha(0f).setStartDelay(80).setDuration(120).withEndAction { springs.forEach { it.cancel() }; done() }.start()
        return true
    }

    private companion object {
        const val WIDTH_DP = 248
        const val RADIUS_DP = 24
        const val START = 0.4f
    }
}

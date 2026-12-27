package dev.sabahat.photos.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Photos
import dev.sabahat.photos.ui.grid.HeaderOverlay

/** One full screen. The shell tells it how much the system bars, the keyboard and the dock cover. */
abstract class Screen(context: Context) : FrameLayout(context) {
    /** True when the top of the screen is always dark, so status bar icons must be white. */
    open val darkTop = false

    /** Set while the closing animation runs: touches go to the screen underneath. */
    var closing = false

    override fun dispatchTouchEvent(e: MotionEvent) = !closing && super.dispatchTouchEvent(e)

    open fun onInsets(top: Int, bottom: Int) {}

    /** How far down the content reaches, in px from the top. The glass dock has no base while nothing is behind it. */
    open fun contentBottom() = 0f

    /** On top again, after the screen above it closed or its tab was chosen. */
    open fun onShown() {}

    /** Photos were put in the trash or came back ([restored]). */
    open fun onTrashChanged(restored: Long?) {}

    /** The library changed. [visible]: this screen is on top, so it is worth animating. */
    open fun onPhotos(photos: Photos, visible: Boolean) {}

    /** Own entrance. False: the shell fades the screen in. */
    open fun animateIn() = false

    /** Own exit, ending with [done]. False: the shell fades the screen out. */
    open fun animateOut(done: () -> Unit) = false

    /** Return true when the back press was used inside the screen. */
    open fun onBack() = false
    open fun onRemoved() {}
}

fun RecyclerView.contentBottom(): Float {
    var bottom = 0f
    for (i in 0 until childCount) getChildAt(i).let { bottom = maxOf(bottom, it.y + it.height * it.scaleY) }
    return bottom
}

fun ScrollView.contentBottom(): Float = ((getChildAt(0)?.bottom ?: 0) - scrollY).toFloat()

/** Pushed page with a back button and a scrolling column: settings and its sub pages. */
open class PageScreen(protected val shell: AppShell, title: String, subtitle: String? = null) : Screen(shell.context) {
    protected val header = HeaderOverlay(context, title, onPhotos = false, onBack = { shell.pop() }).apply { subtitle?.let { setSubtitle(it) } }
    protected val body = context.column {}
    private val scroll = ScrollView(context).apply { clipToPadding = false; addView(body, LayoutParams(MATCH, WRAP)) }

    init {
        setBackgroundColor(context.getColor(R.color.background))
        isClickable = true
        addView(scroll, LayoutParams(MATCH, MATCH))
        addView(header, LayoutParams(MATCH, WRAP))
    }

    protected fun add(v: View, top: Int = 0, side: Int = 16, bottom: Int = 0) = body.addView(v, body.lp(MATCH, WRAP, start = side, end = side, top = top, bottom = bottom))

    /** Icon, title, value underneath, and whatever sits at the end (a chevron by default). */
    protected fun settingRow(icon: Int, title: String, value: String?, end: View? = context.icon(R.drawable.ic_chevron, context.getColor(R.color.text_secondary)), onClick: () -> Unit) =
        context.row {
            minimumHeight = dp(64)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = context.ripple(null, 0)
            if (icon != 0) addView(context.icon(icon), lp(24, 24, end = 16))
            addView(context.column {
                addView(context.label(title, 16))
                value?.let { addView(context.secondary(it)) }
            }, lp(0, WRAP, 1f))
            end?.let { addView(it, lp(WRAP, WRAP, start = 12)) }
            setOnClickListener { onClick() }
            asButton()
        }

    override fun onInsets(top: Int, bottom: Int) {
        header.setTopInset(top)
        scroll.setPadding(0, top + dp(HeaderOverlay.CONTENT_DP), 0, bottom + dp(24))
    }
}

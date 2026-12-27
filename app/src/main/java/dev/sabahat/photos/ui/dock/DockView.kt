package dev.sabahat.photos.ui.dock

import android.animation.ArgbEvaluator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.sabahat.photos.R
import dev.sabahat.photos.ui.WRAP
import dev.sabahat.photos.ui.asButton
import dev.sabahat.photos.ui.dp
import dev.sabahat.photos.ui.icon
import dev.sabahat.photos.ui.label
import dev.sabahat.photos.ui.lp
import dev.sabahat.photos.ui.ripple
import dev.sabahat.photos.ui.rounded
import kotlin.math.abs

/**
 * Floating dock: Library, Collections, People in one bar, Search in its own round button.
 * [styleA]: a solid capsule slides under the selected tab and its icon and label invert.
 * Style B: no capsule; the selected tab has a filled icon and a bold label, the others are outlined and dimmed.
 */
class DockView(context: Context, private val onTab: (Int) -> Unit) : LinearLayout(context) {
    var styleA = true
        set(value) { field = value; setPosition(position) }

    /** No own background: [DockGlass] draws the base underneath. */
    var glass = false
        set(value) {
            field = value
            val color = context.getColor(R.color.dock)
            val outline = context.getColor(R.color.dock_outline)
            for (v in listOf(bar, searchButton)) {
                v.background = if (value) null else context.rounded(color, HEIGHT_DP / 2, outline)
                v.elevation = if (value) 0f else dp(6).toFloat()
            }
        }

    private class Item(val root: View, val icon: ImageView, val label: TextView?, val outline: Int, val filled: Int)

    private val text = context.getColor(R.color.text)
    private val dim = context.getColor(R.color.text_secondary)
    private val inverse = context.getColor(R.color.background)
    private val argb = ArgbEvaluator()
    private val items = ArrayList<Item>()
    private var position = 0f

    private val bar = object : LinearLayout(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = text }
        override fun dispatchDraw(c: Canvas) {
            if (styleA) {
                // Slides with the page; fades out on the way to Search, whose own button fills in instead.
                val p = position.coerceIn(0f, 2f)
                val step = (width - paddingLeft - paddingRight) / 3f
                val left = paddingLeft + p * step
                paint.alpha = ((3f - position).coerceIn(0f, 1f) * 255).toInt()
                val r = (height - 2 * paddingTop) / 2f
                c.drawRoundRect(left, paddingTop.toFloat(), left + step, (height - paddingTop).toFloat(), r, r, paint)
            }
            super.dispatchDraw(c)
        }
    }
    private val searchButton = FrameLayout(context)
    private val searchFill = context.rounded(text, HEIGHT_DP / 2)

    init {
        clipChildren = false
        bar.setPadding(dp(5), dp(5), dp(5), dp(5))
        addTab(context.getString(R.string.heading_library), R.drawable.ic_library, R.drawable.ic_library_filled)
        addTab(context.getString(R.string.collections), R.drawable.ic_collections, R.drawable.ic_collections_filled)
        addTab(context.getString(R.string.people), R.drawable.ic_people, R.drawable.ic_people_filled)
        addView(bar, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        val icon = context.icon(R.drawable.ic_search)
        searchButton.apply {
            addView(View(context).apply { background = searchFill }, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
            addView(icon, FrameLayout.LayoutParams(-1, -1))
            foreground = context.ripple(null, HEIGHT_DP / 2)
            contentDescription = context.getString(R.string.search)
            asButton()
            setOnClickListener { onTab(3) }
        }
        items += Item(searchButton, icon, null, R.drawable.ic_search, R.drawable.ic_search_filled)
        addView(searchButton, lp(HEIGHT_DP, HEIGHT_DP, start = GAP_DP))
        glass = false
        setPosition(0f)
    }

    private fun addTab(name: String, outline: Int, filled: Int) {
        val index = items.size
        val icon = context.icon(outline)
        val label = context.label(name, 12)
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            background = context.ripple(null, HEIGHT_DP / 2)
            contentDescription = name
            addView(icon, lp(24, 24))
            addView(label.apply { maxLines = 1; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, lp(WRAP, WRAP))
            asButton()
            setOnClickListener { onTab(index) }
        }
        items += Item(root, icon, label, outline, filled)
        bar.addView(root, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
    }

    /** 0 = Library … 3 = Search; fractional while a page is being dragged. */
    fun setPosition(p: Float) {
        position = p
        items.forEachIndexed { i, item ->
            val near = (1f - abs(p - i)).coerceIn(0f, 1f) // 1 = selected
            val selected = near > 0.5f
            val color = argb.evaluate(near, if (styleA) text else dim, if (styleA) inverse else text) as Int
            item.icon.imageTintList = ColorStateList.valueOf(color)
            item.label?.setTextColor(color)
            val res = if (selected && !styleA) item.filled else item.outline
            if (item.icon.tag != res) { item.icon.tag = res; item.icon.setImageResource(res) }
            if (item.root.isSelected != selected || item.label?.tag != styleA) {
                item.root.isSelected = selected
                item.label?.tag = styleA
                item.label?.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
        }
        searchFill.alpha = if (styleA) ((p - 2f).coerceIn(0f, 1f) * 255).toInt() else 0
        bar.invalidate()
    }

    companion object {
        const val HEIGHT_DP = 64
        const val GAP_DP = 8 // between the bar and the search button
    }
}

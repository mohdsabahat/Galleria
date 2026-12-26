package dev.sabahat.photos.ui.grid

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import dev.sabahat.photos.R

/** Not a bar: a dark top gradient with the heading on the left and a settings button on the right. */
class HeaderOverlay(context: Context) : FrameLayout(context) {
    private val d = resources.displayMetrics.density
    private val content = FrameLayout(context)
    private val month = TextView(context)

    var onSettings: () -> Unit = {}

    init {
        // The header scrim is the one gradient in the app.
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xB3000000.toInt(), 0x66000000, Color.TRANSPARENT))
        val heading = TextView(context).apply {
            setText(R.string.heading_library)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        month.apply {
            setTextColor(0xCCFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(heading)
            addView(month)
        }
        content.addView(texts, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = (16 * d).toInt() })
        val button = ImageButton(context).apply {
            setImageResource(R.drawable.ic_settings)
            setBackgroundResource(R.drawable.ripple_circle_light)
            contentDescription = context.getString(R.string.settings)
            setOnClickListener { onSettings() }
        }
        content.addView(button, LayoutParams((48 * d).toInt(), (48 * d).toInt(), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = (8 * d).toInt() })
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, (CONTENT_DP * d).toInt()))
    }

    fun setTopInset(px: Int) {
        setPadding(0, px, 0, 0)
        layoutParams = (layoutParams as LayoutParams).apply { height = px + (CONTENT_DP * d).toInt() }
    }

    fun setMonth(text: String) { if (month.text != text) month.text = text }

    private companion object { const val CONTENT_DP = 64 }
}

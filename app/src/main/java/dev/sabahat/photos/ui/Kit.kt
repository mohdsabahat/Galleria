package dev.sabahat.photos.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import dev.sabahat.photos.R
import kotlin.math.roundToInt

// Small building blocks shared by every screen. Neutral colours only: photos are the only colour.

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).roundToInt()
fun View.dp(v: Number): Int = context.dp(v)

val Context.isNight get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

fun Context.label(text: CharSequence, sp: Number = 15, color: Int = getColor(R.color.text), bold: Boolean = false) = TextView(this).apply {
    this.text = text
    setTextColor(color)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sp.toFloat())
    if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}

fun Context.secondary(text: CharSequence, sp: Number = 13) = label(text, sp, getColor(R.color.text_secondary))

fun Context.sectionTitle(text: CharSequence) = label(text, 17, bold = true).apply { isAccessibilityHeading = true }

fun Context.rounded(color: Int, radiusDp: Number, stroke: Int? = null) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radiusDp).toFloat()
    stroke?.let { setStroke(dp(1), it) }
}

fun Context.ripple(content: Drawable?, radiusDp: Number = 24) =
    RippleDrawable(ColorStateList.valueOf(0x33888888), content, rounded(-1, radiusDp))

fun Context.icon(res: Int, tint: Int = getColor(R.color.text)) = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(tint)
    scaleType = ImageView.ScaleType.CENTER
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

fun Context.iconButton(res: Int, desc: String, tint: Int = getColor(R.color.text), onClick: () -> Unit) = ImageButton(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(tint)
    background = ripple(null)
    contentDescription = desc
    tooltipText = desc
    setOnClickListener { onClick() }
}

/** Solid button in the text colour ([primary]) or in the surface colour. */
fun Context.button(text: String, primary: Boolean = true, onClick: () -> Unit) = label(
    text, 15, getColor(if (primary) R.color.background else R.color.text), bold = true,
).apply {
    gravity = Gravity.CENTER
    minHeight = dp(48)
    setPadding(dp(20), dp(8), dp(20), dp(8))
    background = ripple(rounded(getColor(if (primary) R.color.text else R.color.surface), 24))
    asButton()
    setOnClickListener { onClick() }
}

/** Icon with a short label underneath, for a row of actions. */
fun Context.iconAction(icon: Int, name: String, color: Int = getColor(R.color.text), onClick: () -> Unit) = column {
    gravity = Gravity.CENTER_HORIZONTAL
    minimumHeight = dp(64)
    setPadding(dp(4), dp(10), dp(4), dp(8))
    background = ripple(null, 16)
    addView(icon(icon, color), lp(24, 24))
    addView(label(name, 11, color).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER }, lp(WRAP, WRAP, top = 4))
    contentDescription = name
    asButton()
    setOnClickListener { onClick() }
}

/** 36 dp pill in a 48 dp touch target. */
fun Context.chip(text: String, selected: Boolean = false, iconRes: Int = 0, trailing: Int = 0, onClick: () -> Unit) = label(text, 14).apply {
    gravity = Gravity.CENTER_VERTICAL
    minHeight = dp(48)
    minWidth = dp(48)
    setPadding(dp(14), 0, dp(14), 0)
    compoundDrawablePadding = dp(6)
    val start = if (iconRes != 0) context.getDrawable(iconRes)!!.mutate().apply { setBounds(0, 0, dp(18), dp(18)) } else null
    val end = if (trailing != 0) context.getDrawable(trailing)!!.mutate().apply { setBounds(0, 0, dp(16), dp(16)) } else null
    setCompoundDrawablesRelative(start, null, end, null)
    setChipSelected(selected)
    asButton()
    setOnClickListener { onClick() }
}

fun TextView.setChipSelected(on: Boolean) {
    val fg = context.getColor(if (on) R.color.background else R.color.text)
    isSelected = on
    setTextColor(fg)
    compoundDrawableTintList = ColorStateList.valueOf(fg)
    background = InsetDrawable(context.ripple(context.rounded(context.getColor(if (on) R.color.text else R.color.surface), 18), 18), 0, dp(6), 0, dp(6))
    setPadding(dp(14), 0, dp(14), 0) // a new background resets the padding
}

/** One row of chips that scrolls sideways. */
fun Context.chipRow(chips: List<View>, sideDp: Int = 16) = HorizontalScrollView(this).apply {
    isHorizontalScrollBarEnabled = false
    clipToPadding = false
    setPadding(dp(sideDp), 0, dp(sideDp - 8), 0)
    addView(row { chips.forEach { addView(it, lp(WRAP, WRAP, end = 8)) } })
}

/** Exactly one chip selected. */
fun Context.choiceChips(options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
    val chips = ArrayList<TextView>()
    options.forEachIndexed { i, o ->
        chips += chip(o, i == selected) { chips.forEachIndexed { n, c -> c.setChipSelected(n == i) }; onPick(i) }
    }
    return chipRow(chips)
}

fun View.asButton() {
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = "android.widget.Button"
        }
    }
}

fun TextView.singleLine() = apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }

fun View.clipRound(radiusDp: Number) {
    val r = dp(radiusDp).toFloat()
    clipOutline { v, o -> o.setRoundRect(0, 0, v.width, v.height, r) }
}

fun View.clipCircle() = clipOutline { v, o -> o.setOval(0, 0, v.width, v.height) }

private fun View.clipOutline(block: (View, Outline) -> Unit) {
    outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = block(v, o) }
    clipToOutline = true
}

fun Context.column(block: LinearLayout.() -> Unit) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; block() }
fun Context.row(block: LinearLayout.() -> Unit) = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; block() }

/** Linear layout params; positive sizes and all margins in dp. */
fun View.lp(w: Int, h: Int, weight: Float = 0f, start: Int = 0, top: Int = 0, end: Int = 0, bottom: Int = 0) =
    LinearLayout.LayoutParams(if (w > 0) dp(w) else w, if (h > 0) dp(h) else h, weight).apply {
        marginStart = dp(start); topMargin = dp(top); marginEnd = dp(end); bottomMargin = dp(bottom)
    }

/** Frame layout params; positive sizes and all margins in dp. */
fun View.fp(w: Int, h: Int, gravity: Int = Gravity.TOP or Gravity.START, start: Int = 0, top: Int = 0, end: Int = 0, bottom: Int = 0) =
    FrameLayout.LayoutParams(if (w > 0) dp(w) else w, if (h > 0) dp(h) else h, gravity).apply {
        marginStart = dp(start); topMargin = dp(top); marginEnd = dp(end); bottomMargin = dp(bottom)
    }

/** The app's one spring: interruptible, no bounce, about 0.35 s. */
fun View.springTo(property: DynamicAnimation.ViewProperty, target: Float, velocity: Float = 0f, onEnd: () -> Unit = {}): SpringAnimation =
    SpringAnimation(this, property, target).apply {
        spring.setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY).stiffness = 320f
        setStartVelocity(velocity)
        addEndListener { _, canceled, _, _ -> if (!canceled) onEnd() }
        start()
    }

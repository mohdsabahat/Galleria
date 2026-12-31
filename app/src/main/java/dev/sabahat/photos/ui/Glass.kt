package dev.sabahat.photos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import dev.sabahat.photos.R
import dev.sabahat.photos.ui.dock.DockGlass

/** Holds what lies behind glass, and has the glass drawn again whenever something in it moves or changes. */
class GlassStage(context: Context) : FrameLayout(context) {
    internal val glasses = ArrayList<View>()

    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        for (g in glasses) g.invalidate()
    }
}

/**
 * A floating panel with round corners: glass over [behind], as in the dock, or solid before Android 13 and when glass
 * is off. [night]: dark glass for white text, whatever the theme. [behind] is a [GlassStage] when it changes under the
 * glass; anything else is taken as standing still.
 */
open class GlassBox(shell: AppShell, behind: View, private val radiusDp: Int, night: Boolean) : FrameLayout(shell.context) {
    private val base: View? = if (shell.glassOn) GlassBase(context, behind, dp(radiusDp).toFloat(), night) else null

    init {
        isClickable = true // touches do not fall through to the photo
        elevation = dp(6).toFloat()
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, minOf(dp(radiusDp).toFloat(), v.height / 2f))
        }
        clipToOutline = true
        if (base != null) {
            addView(base, LayoutParams(0, 0))
            (behind as? GlassStage)?.glasses?.add(base)
        } else background = context.rounded(if (night) SOLID_NIGHT else context.getColor(R.color.dock), radiusDp, context.getColor(R.color.dock_outline))
    }

    // The base takes the size of the panel and never asks for any itself.
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, h)
        base?.measure(MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        base?.layout(0, 0, r - l, b - t)
    }

    private companion object { const val SOLID_NIGHT = 0xF21C1C1C.toInt() }
}

@RequiresApi(33)
private class GlassBase(context: Context, private val behind: View, private val radius: Float, night: Boolean) : View(context) {
    private val shader = RuntimeShader(DockGlass.GLASS)
    private val node = RenderNode("glass")
    private val here = IntArray(2)
    private val there = IntArray(2)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        shader.setFloatUniform("px", resources.displayMetrics.density)
        shader.setFloatUniform("night", if (night) 1f else 0f)
        shader.setFloatUniform("lift", if (night) 0.09f else 0f) // must also show on the black of the viewer
        shader.setFloatUniform("knob", -100_000f, -100_000f, 0f) // one shape only
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        shader.setFloatUniform("bar", 0f, 0f, w.toFloat(), h.toFloat())
        shader.setFloatUniform("corner", minOf(radius, h / 2f, w / 2f))
        node.setPosition(0, 0, w, h)
        val blur = dp(DockGlass.BLUR_DP).toFloat()
        node.setRenderEffect(RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)))
    }

    /** Where a view lies in the window by its layout, without the scaling of opening menus. */
    private fun place(v: View, into: IntArray) {
        var x = 0f
        var y = 0f
        var at: View? = v
        while (at != null) {
            x += at.left + at.translationX
            y += at.top + at.translationY
            at = at.parent as? View
            if (at != null) { x -= at.scrollX; y -= at.scrollY }
        }
        into[0] = x.toInt(); into[1] = y.toInt()
    }

    override fun onDraw(c: Canvas) {
        if (!c.isHardwareAccelerated || width == 0) return
        place(this, here)
        place(behind, there)
        val rec = node.beginRecording()
        rec.translate((there[0] - here[0]).toFloat(), (there[1] - here[1]).toFloat())
        behind.draw(rec) // re-uses the display lists the screen has just drawn with
        node.endRecording()
        c.drawRenderNode(node)
    }
}

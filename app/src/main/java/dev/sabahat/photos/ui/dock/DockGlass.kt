package dev.sabahat.photos.ui.dock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.View
import androidx.annotation.RequiresApi
import dev.sabahat.photos.R
import dev.sabahat.photos.ui.dp
import dev.sabahat.photos.ui.isNight

/**
 * The glass base of the dock: what lies behind it, blurred, bent along the edge like a thick lens, and held to a
 * brightness on which the labels stay readable over any photo. Done by the GPU, only for the dock's own area.
 *
 * [strength] is asked at every draw: 0 = nothing behind the dock, so only a hairline shows where it is; 1 = full
 * glass, whose own bright rim takes the hairline's place.
 * The view is [MARGIN_DP] larger than the dock on every side, for the shadow.
 */
@RequiresApi(33)
class DockGlass(context: Context, private val behind: View, private val strength: () -> Float) : View(context) {
    private val shader = RuntimeShader(GLASS)
    private val node = RenderNode("dockGlass")
    private val shapes = Path()
    private val hairline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = resources.displayMetrics.density }
    private val hairlineColor = context.getColor(R.color.dock_hairline)
    private val outline = Path()
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        shader.setFloatUniform("px", resources.displayMetrics.density)
        shader.setFloatUniform("night", if (context.isNight) 1f else 0f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val m = dp(MARGIN_DP).toFloat()
        val r = dp(DockView.HEIGHT_DP) / 2f
        val barRight = w - m - 2 * r - dp(DockView.GAP_DP)
        shader.setFloatUniform("bar", m, m, barRight, m + 2 * r)
        shader.setFloatUniform("knob", w - m - r, m + r, r)
        shader.setFloatUniform("corner", r)
        shader.setFloatUniform("lift", 0f)
        shapes.reset()
        shapes.addRoundRect(m, m, barRight, m + 2 * r, r, r, Path.Direction.CW)
        shapes.addCircle(w - m - r, m + r, r, Path.Direction.CW)
        val i = hairline.strokeWidth / 2 // the line stays inside the shape
        outline.reset()
        outline.addRoundRect(m + i, m + i, barRight - i, m + 2 * r - i, r - i, r - i, Path.Direction.CW)
        outline.addCircle(w - m - r, m + r, r - i, Path.Direction.CW)
        node.setPosition(0, 0, w, h)
        val blur = RenderEffect.createBlurEffect(dp(BLUR_DP).toFloat(), dp(BLUR_DP).toFloat(), Shader.TileMode.CLAMP)
        node.setRenderEffect(RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), blur))
    }

    override fun onDraw(c: Canvas) {
        val a = strength()
        if (a < 1f) {
            hairline.color = hairlineColor
            hairline.alpha = (Color.alpha(hairlineColor) * (1 - a)).toInt()
            c.drawPath(outline, hairline)
        }
        if (a <= 0f || !c.isHardwareAccelerated) return
        val rec = node.beginRecording()
        rec.translate((behind.left - left).toFloat(), (behind.top - top).toFloat())
        behind.draw(rec) // re-uses the display lists the page has just drawn with
        node.endRecording()
        node.alpha = a

        shadow.setShadowLayer(dp(10).toFloat(), 0f, dp(3).toFloat(), ((a * 0x38).toInt() shl 24))
        c.save()
        c.clipOutPath(shapes)
        c.drawPath(shapes, shadow.apply { color = (a * 255).toInt() shl 24 })
        c.restore()
        c.drawRenderNode(node)
    }

    companion object {
        const val MARGIN_DP = 16
        const val BLUR_DP = 10

        /** One rounded bar and one round button; [dev.sabahat.photos.ui.GlassBox] uses only the bar. */
        internal const val GLASS = """
            uniform shader content;
            uniform float4 bar;
            uniform float corner;
            uniform float lift;
            uniform float3 knob;
            uniform float px;
            uniform float night;

            float shape(float2 p) { // distance to the edge, negative inside
                float2 h = (bar.zw - bar.xy) * 0.5;
                float2 q = abs(p - (bar.xy + bar.zw) * 0.5) - (h - float2(corner));
                float pill = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - corner;
                return min(pill, length(p - knob.xy) - knob.z);
            }

            half4 main(float2 p) {
                float d = shape(p);
                if (d > 1.0) return half4(0.0);
                float2 n = float2(shape(p + float2(1.0, 0.0)) - shape(p - float2(1.0, 0.0)),
                                  shape(p + float2(0.0, 1.0)) - shape(p - float2(0.0, 1.0)));
                n = n / max(length(n), 0.001);

                // The edge bends the picture inwards, more and more towards the rim.
                float t = clamp(1.0 + d / (16.0 * px), 0.0, 1.0);
                float3 c = float3(content.eval(p - n * t * t * t * 26.0 * px).rgb);

                // Richer colour, then a narrow brightness range: dark under light labels, light under dark ones.
                float grey = dot(c, float3(0.2126, 0.7152, 0.0722));
                c = clamp(mix(float3(grey), c, 1.6), 0.0, 1.0);
                c = night > 0.5 ? c * 0.40 + 0.045 + lift : 1.0 - (1.0 - c) * 0.42;

                // Light from above left catches the rim there and, weaker, on the opposite side.
                float rim = smoothstep(-1.6 * px, -0.4 * px, d);
                float facing = dot(n, float2(-0.45, -0.89));
                float light = facing > 0.0 ? facing * facing : 0.45 * facing * facing;
                c += rim * (night > 0.5 ? 0.05 + 0.30 * light : 0.08 + 0.35 * light);

                float cover = clamp(0.5 - d, 0.0, 1.0);
                return half4(half3(clamp(c, 0.0, 1.0)) * half(cover), half(cover));
            }
        """
    }
}

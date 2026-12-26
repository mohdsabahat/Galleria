package dev.sabahat.photos.ui.grid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/**
 * Thin draggable handle on the right edge. Appears while scrolling; a date bubble shows while dragging
 * or flinging fast. Passes every touch that does not start on the handle to the grid underneath.
 */
class FastScroller(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val thumbW = 6 * d
    private val thumbH = 56 * d
    private val touchW = 40 * d
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC888888.toInt() }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6161616.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2F2F2.toInt(); textSize = 15 * d; textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    lateinit var rv: RecyclerView
    var labelForFraction: (Float) -> String = { "" }
    var trackTop = 0
    var trackBottomInset = 0

    private var thumbTop = 0f
    private var dragging = false
    private var bubbleOn = false
    private var label = ""
    private val hide = Runnable { animate().alpha(0f).setDuration(250).start() }
    private val bubbleOff = Runnable { bubbleOn = false; invalidate() }

    init { alpha = 0f }

    private fun trackH() = height - trackTop - trackBottomInset - thumbH

    private fun fractionNow(): Float {
        val denom = rv.computeVerticalScrollRange() - rv.computeVerticalScrollExtent()
        return if (denom <= 0) 0f else (rv.computeVerticalScrollOffset().toFloat() / denom).coerceIn(0f, 1f)
    }

    fun onScrolled(dy: Int) {
        if (dragging) return
        val f = fractionNow()
        thumbTop = trackTop + f * trackH()
        if (abs(dy) > 40 * d) {
            bubbleOn = true
            label = labelForFraction(f)
            removeCallbacks(bubbleOff); postDelayed(bubbleOff, 500)
        }
        animate().cancel(); alpha = 1f
        removeCallbacks(hide); postDelayed(hide, 1200)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        rect.set(width - thumbW - 4 * d, thumbTop, width - 4 * d, thumbTop + thumbH)
        c.drawRoundRect(rect, thumbW / 2, thumbW / 2, thumbPaint)
        if (bubbleOn || dragging) {
            val w = textPaint.measureText(label) + 32 * d
            val h = 40 * d
            val top = (thumbTop + thumbH / 2 - h / 2).coerceIn(trackTop.toFloat(), (height - trackBottomInset - h))
            rect.set(width - 20 * d - w, top, width - 20 * d, top + h)
            c.drawRoundRect(rect, h / 2, h / 2, bubblePaint)
            c.drawText(label, rect.centerX(), rect.centerY() + textPaint.textSize / 3, textPaint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (alpha < 0.1f || e.x < width - touchW || e.y < thumbTop - 12 * d || e.y > thumbTop + thumbH + 12 * d) return false
                dragging = true
                parent.requestDisallowInterceptTouchEvent(true)
                animate().cancel(); alpha = 1f; removeCallbacks(hide)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                val f = ((e.y - thumbH / 2 - trackTop) / trackH()).coerceIn(0f, 1f)
                thumbTop = trackTop + f * trackH()
                label = labelForFraction(f)
                val target = f * (rv.computeVerticalScrollRange() - rv.computeVerticalScrollExtent())
                rv.scrollBy(0, (target - rv.computeVerticalScrollOffset()).toInt())
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                postDelayed(hide, 1200)
                invalidate()
                return true
            }
        }
        return false
    }
}

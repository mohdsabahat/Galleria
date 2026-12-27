package dev.sabahat.photos.ui.grid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView

/**
 * Handle on the right edge with a date label beside it. Both appear while scrolling and both can be dragged.
 * Passes every touch that starts elsewhere to the grid underneath.
 */
class FastScroller(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val thumbW = 6 * d
    private val thumbH = 56 * d
    private val labelH = 40 * d
    private val slack = 8 * d // extra touch area around handle and label
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC888888.toInt() }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6161616.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2F2F2.toInt(); textSize = 15 * d; textAlign = Paint.Align.CENTER }
    private val thumbRect = RectF()
    private val labelRect = RectF()
    private val exclusion = Rect()
    private val exclusions = listOf(exclusion)

    lateinit var rv: RecyclerView
    var labelForFraction: (Float) -> String = { "" }
    var trackTop = 0
    var trackBottomInset = 0

    private var thumbTop = 0f
    private var grabbedAt = 0f // finger position inside the handle, so grabbing it does not move it
    var dragging = false
        private set
    var onRelease: () -> Unit = {}
    private var label = ""
    private val hide = Runnable {
        animate().alpha(0f).setDuration(250).withEndAction { systemGestureExclusionRects = emptyList() }.start()
    }

    /** A drag starting on the handle must not count as the system's back gesture. */
    private val exclude = Runnable {
        exclusion.set((width - 40 * d).toInt(), thumbTop.toInt(), width, (thumbTop + thumbH).toInt())
        systemGestureExclusionRects = exclusions
    }

    init { alpha = 0f }

    private fun trackH() = height - trackTop - trackBottomInset - thumbH

    private fun fractionNow(): Float {
        val denom = rv.computeVerticalScrollRange() - rv.computeVerticalScrollExtent()
        return if (denom <= 0) 0f else (rv.computeVerticalScrollOffset().toFloat() / denom).coerceIn(0f, 1f)
    }

    fun onScrolled(dy: Int) {
        if (dragging || dy == 0) return
        val f = fractionNow()
        moveTo(trackTop + f * trackH(), f)
        show()
        postDelayed(hide, LINGER_MS)
    }

    private fun show() {
        removeCallbacks(hide)
        animate().cancel()
        alpha = 1f
    }

    private fun moveTo(top: Float, fraction: Float) {
        thumbTop = top
        label = labelForFraction(fraction)
        thumbRect.set(width - thumbW - 4 * d, thumbTop, width - 4 * d, thumbTop + thumbH)
        val w = textPaint.measureText(label) + 32 * d
        val y = (thumbRect.centerY() - labelH / 2).coerceIn(trackTop.toFloat(), maxOf(trackTop.toFloat(), height - trackBottomInset - labelH))
        labelRect.set(width - 20 * d - w, y, width - 20 * d, y + labelH)
        // Telling the system costs a call to it, so not on every scroll frame: once the handle rests.
        removeCallbacks(exclude); postDelayed(exclude, 100)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        c.drawRoundRect(thumbRect, thumbW / 2, thumbW / 2, thumbPaint)
        if (label.isEmpty()) return
        c.drawRoundRect(labelRect, labelH / 2, labelH / 2, bubblePaint)
        c.drawText(label, labelRect.centerX(), labelRect.centerY() + textPaint.textSize / 3, textPaint)
    }

    private fun hits(x: Float, y: Float): Boolean {
        val onThumb = x >= width - 40 * d && y >= thumbRect.top - slack && y <= thumbRect.bottom + slack
        val onLabel = label.isNotEmpty() && x >= labelRect.left - slack && y >= labelRect.top - slack && y <= labelRect.bottom + slack
        return onThumb || onLabel
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (alpha < 0.1f || !hits(e.x, e.y)) return false
                dragging = true
                grabbedAt = e.y - thumbTop
                parent.requestDisallowInterceptTouchEvent(true)
                rv.stopScroll()
                show()
                return true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                val track = trackH()
                if (track <= 0) return true
                val f = ((e.y - grabbedAt - trackTop) / track).coerceIn(0f, 1f)
                moveTo(trackTop + f * track, f)
                val target = f * (rv.computeVerticalScrollRange() - rv.computeVerticalScrollExtent())
                rv.scrollBy(0, (target - rv.computeVerticalScrollOffset()).toInt())
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                postDelayed(hide, LINGER_MS)
                onRelease()
                return true
            }
        }
        return false
    }

    private companion object { const val LINGER_MS = 1500L }
}

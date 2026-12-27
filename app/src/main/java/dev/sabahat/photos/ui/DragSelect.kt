package dev.sabahat.photos.ui

import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import androidx.recyclerview.widget.RecyclerView

/**
 * Hold an item, then glide over others to take them in one move. Near the top or bottom the list scrolls along.
 * [onStart] gets the held item, [onRange] every item between it and the finger.
 */
class DragSelect(private val rv: RecyclerView, private val onStart: (Int) -> Unit, private val onRange: (IntRange) -> Unit) : RecyclerView.OnItemTouchListener {
    private var from = -1
    private var last = -1
    private var x = 0f
    private var y = 0f
    private val edge = rv.dp(120)

    private val hold = GestureDetector(rv.context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onLongPress(e: MotionEvent) {
            val p = position(e.x, e.y) ?: return
            from = p; last = p; x = e.x; y = e.y
            rv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            rv.parent.requestDisallowInterceptTouchEvent(true)
            onStart(p)
            rv.postOnAnimation(scroll)
        }
    })

    private val scroll = object : Runnable {
        override fun run() {
            if (from < 0) return
            val into = if (y < rv.paddingTop + edge) y - rv.paddingTop - edge else (y - (rv.height - rv.paddingBottom - edge)).coerceAtLeast(0f)
            if (into != 0f) { rv.scrollBy(0, (into / edge * rv.dp(14)).toInt()); extend() }
            rv.postOnAnimation(this)
        }
    }

    private fun position(x: Float, y: Float) = rv.findChildViewUnder(x, y)?.let(rv::getChildAdapterPosition)?.takeIf { it >= 0 }

    private fun extend() {
        val p = position(x, y) ?: return
        if (p != last) { last = p; onRange(minOf(from, p)..maxOf(from, p)) }
    }

    /** Once held, the item under the finger gets a cancel, so letting go does not open it. */
    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) from = -1
        hold.onTouchEvent(e)
        val held = from >= 0
        if (held) onTouchEvent(rv, e)
        return held
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        x = e.x; y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> extend()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> from = -1
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallow: Boolean) {}
}

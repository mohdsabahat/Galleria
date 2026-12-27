package dev.sabahat.photos.ui

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Two-finger pinch. Android's own ScaleGestureDetector ignores fingers less than about 27 mm apart, so a pinch
 * starts late and stops early. This one follows them at any distance, once they moved a few millimetres.
 */
class PinchDetector(context: Context, private val listener: Listener) {
    interface Listener {
        fun onBegin(x: Float, y: Float)
        /** [factor] since the last call, > 1 = fingers moving apart; [x], [y] = point between them. */
        fun onPinch(factor: Float, x: Float, y: Float)
        fun onEnd()
    }

    var active = false
        private set
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val least = context.dp(24).toFloat() // closer than this, noise would look like huge zoom steps
    private var startSpan = 0f
    private var lastSpan = 0f

    fun onTouchEvent(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) { startSpan = span(e); lastSpan = startSpan }
            MotionEvent.ACTION_MOVE -> if (e.pointerCount >= 2) {
                val span = span(e)
                val x = (e.getX(0) + e.getX(1)) / 2
                val y = (e.getY(0) + e.getY(1)) / 2
                if (!active && abs(span - startSpan) > slop) {
                    active = true
                    lastSpan = span // start from here, so nothing jumps
                    listener.onBegin(x, y)
                } else if (active) {
                    listener.onPinch(span / lastSpan, x, y)
                    lastSpan = span
                }
            }
            // Any change of fingers ends it; the two that count might not be the same afterwards.
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (active) { active = false; listener.onEnd() }
        }
    }

    private fun span(e: MotionEvent) = max(least, hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)))
}

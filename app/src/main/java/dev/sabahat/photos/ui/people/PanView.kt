package dev.sabahat.photos.ui.people

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.max

/**
 * Drags one child that may be larger than the screen in both directions, like a map. A sideways drag that starts
 * where the map cannot move further is left to the tab swipe, and so is every sideways drag when it all fits.
 */
class PanView(context: Context) : FrameLayout(context) {
    var insetTop = 0
    var insetBottom = 0
    private val scroller = OverScroller(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var panning = false
    private var placed = false

    private val child: View? get() = getChildAt(0)
    private fun maxX() = max(0, (child?.width ?: 0) - width)
    private fun minY() = -insetTop
    private fun maxY() = max(minY(), (child?.height ?: 0) + insetBottom - height)

    /** Show the middle (the most photographed person) first. */
    fun recentre() { placed = false; requestLayout() }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h)) // first: the child asks for this size
        val any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        child?.measure(any, any)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val c = child ?: return
        c.layout(0, 0, c.measuredWidth, c.measuredHeight)
        if (!placed && width > 0) {
            placed = true
            scrollTo(maxX() / 2, (minY() + maxY()) / 2)
        } else scrollTo(scrollX.coerceIn(0, maxX()), scrollY.coerceIn(minY(), maxY()))
    }

    override fun canScrollHorizontally(direction: Int) = if (direction > 0) scrollX < maxX() else scrollX > 0
    override fun canScrollVertically(direction: Int) = if (direction > 0) scrollY < maxY() else scrollY > minY()

    private fun track(e: MotionEvent) { (tracker ?: VelocityTracker.obtain().also { tracker = it }).addMovement(e) }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                panning = !scroller.isFinished // touching a gliding map stops it and does not open a person
                scroller.forceFinished(true)
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                tracker?.recycle(); tracker = null
                track(e)
            }
            MotionEvent.ACTION_MOVE -> { track(e); startIfDragged(e) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { panning = false; tracker?.recycle(); tracker = null }
        }
        return panning
    }

    private fun startIfDragged(e: MotionEvent) {
        val dx = e.x - downX
        val dy = e.y - downY
        if (panning || max(abs(dx), abs(dy)) < slop) return
        val can = if (abs(dx) > abs(dy)) canScrollHorizontally(if (dx < 0) 1 else -1) else true
        if (can) {
            panning = true
            lastX = e.x; lastY = e.y
            parent.requestDisallowInterceptTouchEvent(true)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) return true
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                startIfDragged(e)
                if (panning) {
                    scrollTo((scrollX + lastX - e.x).toInt().coerceIn(0, maxX()), (scrollY + lastY - e.y).toInt().coerceIn(minY(), maxY()))
                    lastX = e.x; lastY = e.y
                }
            }
            MotionEvent.ACTION_UP -> {
                if (panning) tracker?.let {
                    it.computeCurrentVelocity(1000)
                    scroller.fling(scrollX, scrollY, -it.xVelocity.toInt(), -it.yVelocity.toInt(), 0, maxX(), minY(), maxY())
                    postInvalidateOnAnimation()
                }
                panning = false
            }
            MotionEvent.ACTION_CANCEL -> panning = false
        }
        return true
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) { scrollTo(scroller.currX, scroller.currY); postInvalidateOnAnimation() }
    }

    /** A screen reader or keyboard moved to a person outside the visible part. */
    override fun requestChildRectangleOnScreen(c: View, r: android.graphics.Rect, immediate: Boolean): Boolean {
        val rect = android.graphics.Rect(r)
        if (c !== child) offsetDescendantRectToMyCoords(c, rect) else rect.offset(c.left, c.top)
        val x = if (rect.left < scrollX) rect.left else if (rect.right > scrollX + width) rect.right - width else scrollX
        val y = if (rect.top < scrollY + insetTop) rect.top - insetTop else if (rect.bottom > scrollY + height - insetBottom) rect.bottom - height + insetBottom else scrollY
        scrollTo(x.coerceIn(0, maxX()), y.coerceIn(minY(), maxY()))
        return true
    }
}

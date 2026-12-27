package dev.sabahat.photos.ui.viewer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Matrix
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.OverScroller
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import dev.sabahat.photos.ui.PinchDetector
import dev.sabahat.photos.ui.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One photo in the viewer: pinch and double tap to zoom, drag to look around. While zoomed it keeps the drag for
 * itself until the photo's edge is reached; a drag further out then turns the page.
 *
 * Zoom and position are relative to the fitted photo, so a sharper bitmap can replace the first one unnoticed.
 */
class ZoomImageView(context: Context) : ImageView(context) {
    /** Called once when zooming starts: time to load a sharper version. */
    var onZoomStart: () -> Unit = {}
    /** Zoom and offset changed: a video on top moves along. */
    var onMoved: (zoom: Float, cx: Float, cy: Float) -> Unit = { _, _, _ -> }
    var zoom = 1f
        private set
    val isZoomed get() = zoom > 1.01f

    private var cx = 0f // offset of the photo's centre from the view's centre
    private var cy = 0f
    private val m = Matrix()
    private var sharpAsked = false
    private var spring: SpringAnimation? = null
    private val scroller = OverScroller(context)
    private var tracker: VelocityTracker? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var decided = false

    private val pinch = PinchDetector(context, object : PinchDetector.Listener {
        private var fx = 0f
        private var fy = 0f
        override fun onBegin(x: Float, y: Float) { stop(); fx = x; fy = y }
        override fun onPinch(factor: Float, x: Float, y: Float) {
            if (drawable == null) return
            cx += x - fx; cy += y - fy // two fingers can also move the photo
            fx = x; fy = y
            zoomAbout((zoom * factor).coerceIn(0.7f, MAX * 1.2f), fx, fy)
            clamp(); apply()
        }
        override fun onEnd() {
            if (zoom < 1f) animateTo(1f, width / 2f, height / 2f) else if (zoom > MAX) animateTo(MAX, fx, fy)
        }
    })

    init { scaleType = ScaleType.MATRIX }

    private var face: RectF? = null // as parts of the photo
    private var faceShade = 0f
    private val box = RectF()
    private val line by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }
    private val fade = ValueAnimator.ofFloat(1f, 0f).apply {
        duration = 300
        addUpdateListener { faceShade = it.animatedValue as Float; invalidate() }
    }
    private val startFade = Runnable { fade.start() }

    /** A square around one face for a moment; it follows zooming. Null takes it away. */
    fun pointOut(at: RectF?) {
        removeCallbacks(startFade)
        fade.cancel()
        face = at
        faceShade = if (at == null) 0f else 1f
        if (at != null) postDelayed(startFade, 1200)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val f = face ?: return
        val d = drawable ?: return
        if (faceShade <= 0f) return
        box.set(f.left * d.intrinsicWidth, f.top * d.intrinsicHeight, f.right * d.intrinsicWidth, f.bottom * d.intrinsicHeight)
        imageMatrix.mapRect(box)
        val round = context.dp(10).toFloat()
        for ((width, colour, alpha) in listOf(Triple(4, 0, 0x80), Triple(2, 0xFFFFFF, 0xFF))) { // dark edge, so it shows on white too
            line.strokeWidth = context.dp(width).toFloat()
            line.color = colour
            line.alpha = (alpha * faceShade).toInt()
            c.drawRoundRect(box, round, round, line)
        }
    }

    /** A different photo. */
    fun show(bmp: Bitmap?) { pointOut(null); sharpAsked = false; setImageBitmap(bmp); reset() }

    /** The same photo, sharper. */
    fun sharpen(bmp: Bitmap) { setImageBitmap(bmp); apply() }

    fun reset() { stop(); zoom = 1f; cx = 0f; cy = 0f; apply() }

    fun toggleZoom(x: Float, y: Float) {
        if (drawable == null) return
        stop()
        if (isZoomed) animateTo(1f, x, y) else animateTo(DOUBLE_TAP, x, y)
    }

    internal fun state() = "zoom=%.2f offset=%.0f,%.0f limit=%.0f,%.0f bitmap=%d".format(zoom, cx, cy, maxX(), maxY(), drawable?.intrinsicWidth ?: 0)

    private fun stop() { spring?.cancel(); spring = null; scroller.forceFinished(true) }

    private fun animateTo(target: Float, x: Float, y: Float) {
        askSharp(target)
        spring = SpringAnimation(FloatValueHolder(zoom)).apply {
            spring = SpringForce(target).setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY).setStiffness(320f)
            setMinimumVisibleChange(0.002f)
            addUpdateListener { _, v, _ -> zoomAbout(v, x, y); clamp(); apply() }
            start()
        }
    }

    /** Keep the point under ([x], [y]) where it is. */
    private fun zoomAbout(new: Float, x: Float, y: Float) {
        val f = new / zoom
        val px = x - width / 2f
        val py = y - height / 2f
        cx = px + (cx - px) * f
        cy = py + (cy - py) * f
        zoom = new
        askSharp(new)
    }

    private fun askSharp(z: Float) { if (z > 1.05f && !sharpAsked) { sharpAsked = true; onZoomStart() } }

    private fun fit(): Float {
        val d = drawable ?: return 1f
        return min(width / d.intrinsicWidth.toFloat(), height / d.intrinsicHeight.toFloat())
    }
    private fun maxX() = drawable?.let { max(0f, (it.intrinsicWidth * fit() * zoom - width) / 2) } ?: 0f
    private fun maxY() = drawable?.let { max(0f, (it.intrinsicHeight * fit() * zoom - height) / 2) } ?: 0f
    private fun clamp() { val x = maxX(); val y = maxY(); cx = cx.coerceIn(-x, x); cy = cy.coerceIn(-y, y) }

    private fun apply() {
        val d = drawable ?: return
        if (width == 0) return
        val s = fit() * zoom
        m.setScale(s, s)
        m.postTranslate(width / 2f + cx - d.intrinsicWidth * s / 2, height / 2f + cy - d.intrinsicHeight * s / 2)
        imageMatrix = m
        onMoved(zoom, cx, cy)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); reset() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        pinch.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                decided = false
                downX = e.x; downY = e.y
                tracker = VelocityTracker.obtain()
                parent.requestDisallowInterceptTouchEvent(isZoomed)
            }
            MotionEvent.ACTION_POINTER_DOWN -> { decided = true; parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1 && isZoomed && !pinch.active) {
                val dx = e.x - lastX
                val dy = e.y - lastY
                if (!decided && max(abs(e.x - downX), abs(e.y - downY)) > slop) {
                    decided = true
                    val sideways = abs(e.x - downX) > abs(e.y - downY)
                    val atEdge = if (e.x > downX) cx >= maxX() - 1 else cx <= -maxX() + 1
                    if (sideways && atEdge) parent.requestDisallowInterceptTouchEvent(false) // the pager turns the page
                }
                if (decided) { cx += dx; cy += dy; clamp(); apply() }
            }
            MotionEvent.ACTION_UP -> if (isZoomed && decided && spring?.isRunning != true) {
                tracker?.addMovement(e)
                tracker?.computeCurrentVelocity(1000)
                val x = maxX().toInt(); val y = maxY().toInt()
                scroller.fling(cx.toInt(), cy.toInt(), (tracker?.xVelocity ?: 0f).toInt(), (tracker?.yVelocity ?: 0f).toInt(), -x, x, -y, y)
                postInvalidateOnAnimation()
            }
        }
        tracker?.addMovement(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) { tracker?.recycle(); tracker = null }
        // After a finger lifts, follow the one that stays, without a jump.
        val keep = if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && e.actionIndex == 0) 1 else 0
        lastX = e.getX(keep); lastY = e.getY(keep)
        return true
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            cx = scroller.currX.toFloat(); cy = scroller.currY.toFloat()
            clamp(); apply()
            postInvalidateOnAnimation()
        }
    }

    private companion object { const val MAX = 6f; const val DOUBLE_TAP = 2.5f }
}

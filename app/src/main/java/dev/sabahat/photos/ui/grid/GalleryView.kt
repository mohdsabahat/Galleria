package dev.sabahat.photos.ui.grid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.util.SparseArray
import android.view.Choreographer
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Photos
import dev.sabahat.photos.data.ThumbnailLoader
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * The library grid: continuous square tiles filled from the bottom, header overlay with the current month,
 * fast scroller with a date bubble, and pinch zoom.
 *
 * Pinch zoom: while the fingers move, the grid is scaled continuously (1:1 with the fingers, about the point
 * between them). The real column count is always ceil(columns) so the scale is never below 1 (no empty edges);
 * when it changes, the layout is re-flowed with the photo under the fingers kept in place and a short crossfade
 * hides the re-flow. On release a spring (damping 1.0, stiffness 320) carries the finger speed and settles on a
 * whole number of columns. A new pinch interrupts the spring.
 *
 * [stress] logs scroll metrics (tag GridSpike) for tools/bench-scroll.sh. [pinchDemo] plays a scripted pinch.
 */
class GalleryView(
    context: Context,
    private val photos: Photos,
    spanOverride: Int?,
    private val stress: Boolean,
    pinchDemo: Boolean,
) : FrameLayout(context) {
    private val d = resources.displayMetrics.density
    private val prefs = context.getSharedPreferences("grid", Context.MODE_PRIVATE)
    private val widthDp = resources.displayMetrics.widthPixels / d
    private val wide = widthDp >= 600
    private val defaultSpan = if (wide) (widthDp / 140f).roundToInt().coerceIn(4, 8) else 3
    private val minSpan = 2
    private val maxSpan = if (wide) defaultSpan + 3 else 6
    private var span = (spanOverride ?: prefs.getInt(PREF_SPAN, defaultSpan)).coerceIn(minSpan, maxSpan)
    private val gap = (1.5f * d).roundToInt()

    private val loader = ThumbnailLoader(context, tilePx())
    private val adapter = PhotoGridAdapter(photos.ids, loader, context.getColor(R.color.surface))
    private val lm = GridLayoutManager(context, span)
    private val rv = RecyclerView(context)
    private val crossfade = ImageView(context)
    private val header = HeaderOverlay(context)
    private val fast = FastScroller(context)

    private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy")
    private val monthNames = SparseArray<String>()

    private var scrollFrames = 0
    private var scrollTiles = 0
    private var scrollEmptyTiles = 0

    // --- pinch state
    private var rawColumns = span.toFloat()      // follows the fingers, unbounded
    private var columns = span.toFloat()         // what is shown (after rubber-banding)
    private var velocity = 0f                    // columns per second
    private var lastColumnsAt = 0L
    private var settle: SpringAnimation? = null
    private var snapshot: Bitmap? = null
    private var lastSnapshotAt = 0L

    private val detector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean { beginPinch(detector.focusX, detector.focusY); return true }
        override fun onScale(detector: ScaleGestureDetector): Boolean { pinchBy(detector.scaleFactor); return true }
        override fun onScaleEnd(detector: ScaleGestureDetector) = endPinch()
    }).also { it.isQuickScaleEnabled = false }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
            updateMonth() // also on dy == 0, which is how RecyclerView reports the first layout
            if (dy == 0) return
            fast.onScrolled(dy)
            val first = lm.findFirstVisibleItemPosition()
            val last = lm.findLastVisibleItemPosition()
            val window = span * PRELOAD_ROWS
            val range = if (dy > 0) (last + 1)..(last + window) else (first - window) until first
            loader.setPreload(range.mapNotNull { p -> if (p in 0 until adapter.itemCount) adapter.idAt(p) else null })
            if (stress) {
                for (i in 0 until rv.childCount) {
                    val c = rv.getChildAt(i) as SquareImageView
                    if (c.visibility == View.VISIBLE) { scrollTiles++; if (c.drawable == null) scrollEmptyTiles++ }
                }
                scrollFrames++
            }
        }

        override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
            if (!stress || state != RecyclerView.SCROLL_STATE_IDLE) return
            val pct = if (scrollTiles == 0) 0f else 100f * scrollEmptyTiles / scrollTiles
            Log.i(TAG, "scroll: frames=$scrollFrames emptyTileShare=${"%.1f".format(pct)}%")
            scrollFrames = 0; scrollTiles = 0; scrollEmptyTiles = 0
            rv.postDelayed({ Log.i(TAG, "idle: ${loader.summary()}") }, 400)
        }
    }

    init {
        setBackgroundColor(context.getColor(R.color.background))
        adapter.setSpan(span)
        rv.apply {
            layoutManager = lm
            adapter = this@GalleryView.adapter
            setHasFixedSize(true)
            setItemViewCacheSize(span * 2)
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            itemAnimator = null
            addItemDecoration(object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(out: Rect, v: View, p: RecyclerView, s: RecyclerView.State) {
                    val pos = p.getChildAdapterPosition(v)
                    val col = pos % span
                    out.left = col * gap / span
                    out.right = gap - (col + 1) * gap / span
                    out.top = if (pos >= span) gap else 0
                }
            })
            addOnScrollListener(scrollListener)
        }
        crossfade.apply { scaleType = ImageView.ScaleType.FIT_XY; alpha = 0f; isClickable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        addView(rv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(crossfade, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        fast.rv = rv
        fast.labelForFraction = { f -> monthLabel(((f * (adapter.itemCount - 1)).roundToInt() - adapter.pad)) }
        addView(fast, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            header.setTopInset(bars.top)
            rv.setPadding(0, 0, 0, bars.bottom)
            fast.trackTop = bars.top + (64 * d).toInt()
            fast.trackBottomInset = bars.bottom + (16 * d).toInt()
            insets
        }
        rv.post {
            rv.scrollToPosition(adapter.itemCount - 1)
            updateMonth()
            if (pinchDemo) postDelayed({ playPinchDemo() }, 1500)
        }
    }

    // ---------------------------------------------------------------- touch: the detector watches the
    // unscaled parent so its scale factor is not distorted by the grid's own scaling.
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean { detector.onTouchEvent(e); return detector.isInProgress }
    override fun onTouchEvent(e: MotionEvent): Boolean { detector.onTouchEvent(e); return true }

    // ---------------------------------------------------------------- pinch

    private fun beginPinch(fx: Float, fy: Float) {
        settle?.cancel()
        settle = null
        if (abs(rv.scaleX - 1f) < 0.001f) { // keep the old pivot while still scaled, so an interrupted spring does not jump
            rv.pivotX = fx; rv.pivotY = fy
            crossfade.pivotX = fx; crossfade.pivotY = fy
        }
        rawColumns = columns
        velocity = 0f
        lastColumnsAt = SystemClock.uptimeMillis()
    }

    /** [factor] > 1 means the fingers moved apart (bigger photos, fewer columns). */
    private fun pinchBy(factor: Float) {
        rawColumns /= factor
        val shown = rubberBand(rawColumns)
        val now = SystemClock.uptimeMillis()
        val dt = (now - lastColumnsAt).coerceAtLeast(1)
        velocity = 0.6f * velocity + 0.4f * (shown - columns) / dt * 1000f
        lastColumnsAt = now
        showColumns(shown)
    }

    private fun endPinch() {
        // Project a little ahead along the finger velocity, then settle on a whole number of columns.
        val target = (columns + velocity * 0.12f).roundToInt().coerceIn(minSpan, maxSpan)
        settleTo(target, velocity)
    }

    private fun settleTo(target: Int, startVelocity: Float) {
        settle?.cancel()
        if (abs(columns - target) < 0.001f && abs(rv.scaleX - 1f) < 0.001f) { showColumns(target.toFloat()); return }
        settle = SpringAnimation(FloatValueHolder(columns)).apply {
            spring = SpringForce(target.toFloat()).setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY).setStiffness(STIFFNESS)
            setStartVelocity(startVelocity)
            setMinimumVisibleChange(0.002f)
            addUpdateListener { _, value, _ -> showColumns(value) }
            addEndListener { _, canceled, _, _ -> if (!canceled) { showColumns(target.toFloat()); rv.scaleX = 1f; rv.scaleY = 1f } }
            start()
        }
    }

    private fun rubberBand(raw: Float): Float = when {
        raw < minSpan -> minSpan - RUBBER * (1f - exp(-(minSpan - raw) / RUBBER))
        raw > maxSpan -> maxSpan + RUBBER * (1f - exp(-(raw - maxSpan) / RUBBER))
        else -> raw
    }

    /** Show [c] columns: real layout = ceil(c) columns, scaled up by ceil(c) / c (never below 1 except in the rubber band). */
    private fun showColumns(c: Float) {
        columns = c
        val s = ceil(c - 0.002f).toInt().coerceIn(minSpan, maxSpan)
        if (s != span) reflow(s)
        val f = span / c
        rv.scaleX = f; rv.scaleY = f
        crossfade.scaleX = f; crossfade.scaleY = f
    }

    /** Change the real column count, keeping the photo under the fingers in place. */
    private fun reflow(newSpan: Int) {
        takeSnapshot()
        val under = rv.findChildViewUnder(rv.pivotX, rv.pivotY)
        val pos = if (under != null) rv.getChildAdapterPosition(under) else (lm.findFirstVisibleItemPosition() + lm.findLastVisibleItemPosition()) / 2
        val anchorIndex = (pos - adapter.pad).coerceIn(0, photos.size - 1)
        span = newSpan
        prefs.edit().putInt(PREF_SPAN, span).apply()
        if (stress) Log.i(TAG, "span=$span tile=${tilePx()}px")
        loader.sizePx = tilePx()
        lm.spanCount = span
        rv.setItemViewCacheSize(span * 2)
        adapter.setSpan(span)
        rv.invalidateItemDecorations()
        lm.scrollToPositionWithOffset(anchorIndex + adapter.pad, (rv.pivotY - tilePx() / 2f).toInt())
        // Lay out now so the next change (possibly in the same frame) sees real children.
        rv.measure(MeasureSpec.makeMeasureSpec(rv.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rv.height, MeasureSpec.EXACTLY))
        rv.layout(rv.left, rv.top, rv.right, rv.bottom)
        updateMonth()
    }

    /** Half-size picture of the grid before a re-flow, faded out over the new layout. */
    private fun takeSnapshot() {
        val now = SystemClock.uptimeMillis()
        if (now - lastSnapshotAt < 100 || rv.width == 0) return
        lastSnapshotAt = now
        val w = rv.width / 2
        val h = rv.height / 2
        val bmp = snapshot?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { snapshot = it }
        bmp.eraseColor(context.getColor(R.color.background))
        rv.draw(Canvas(bmp).apply { scale(0.5f, 0.5f) })
        crossfade.setImageBitmap(bmp)
        crossfade.animate().cancel()
        crossfade.alpha = 1f
        crossfade.animate().alpha(0f).setDuration(CROSSFADE_MS).start()
    }

    private fun tilePx() = resources.displayMetrics.widthPixels / span

    private fun monthLabel(index: Int): String {
        if (photos.size == 0) return ""
        val key = photos.months[index.coerceIn(0, photos.size - 1)]
        return monthNames.get(key) ?: LocalDate.of(key / 12, key % 12 + 1, 1).format(monthFormat).also { monthNames.put(key, it) }
    }

    private fun updateMonth() {
        val first = lm.findFirstVisibleItemPosition()
        if (first >= 0) header.setMonth(monthLabel(first - adapter.pad))
    }

    fun onStop() = loader.saveColors()

    // ---------------------------------------------------------------- test: scripted pinch (adb ... --ez pinchdemo true)

    private fun playPinchDemo() {
        val choreographer = Choreographer.getInstance()
        // zoom out 3 -> 5.6 in 700 ms, hold, release; then zoom in 5 -> 2.3 in 600 ms, release.
        val script = listOf(Triple(span.toFloat(), 5.6f, 700L), Triple(5f, 2.3f, 600L))
        fun run(i: Int) {
            if (i >= script.size) { Log.i(TAG, "pinchdemo done span=$span columns=$columns"); return }
            val (from, to, ms) = script[i]
            beginPinch(width / 2f, height / 2f)
            rawColumns = from
            val t0 = SystemClock.uptimeMillis()
            var prev = from
            choreographer.postFrameCallback(object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    val p = ((SystemClock.uptimeMillis() - t0).toFloat() / ms).coerceAtMost(1f)
                    val target = from + (to - from) * p
                    pinchBy(prev / target) // rawColumns /= factor  =>  target
                    prev = target
                    if (p < 1f) choreographer.postFrameCallback(this) else {
                        endPinch()
                        postDelayed({ run(i + 1) }, 1500)
                    }
                }
            })
        }
        run(0)
    }

    private companion object {
        const val TAG = "GridSpike"
        const val PREF_SPAN = "span"
        const val PRELOAD_ROWS = 4
        const val STIFFNESS = 320f
        const val RUBBER = 0.3f
        const val CROSSFADE_MS = 140L
    }
}

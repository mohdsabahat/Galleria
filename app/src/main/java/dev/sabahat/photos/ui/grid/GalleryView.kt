package dev.sabahat.photos.ui.grid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.util.SparseArray
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Photos
import dev.sabahat.photos.data.Videos
import dev.sabahat.photos.ui.AppShell
import dev.sabahat.photos.ui.PinchDetector
import dev.sabahat.photos.ui.Screen
import dev.sabahat.photos.ui.Selection
import dev.sabahat.photos.ui.GlassStage
import dev.sabahat.photos.ui.SelectionBar
import dev.sabahat.photos.ui.contentBottom
import dev.sabahat.photos.ui.dock.DockView
import dev.sabahat.photos.ui.dp
import dev.sabahat.photos.ui.settings.SettingsScreen
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The library grid: continuous square tiles filled from the bottom, header overlay with the current month,
 * fast scroller with a date bubble, and pinch zoom.
 *
 * Pinch zoom: the photos flow like text. At any fractional column count the tiles fill every row edge to edge; a
 * tile sliding out on the right comes in on the left of the next row, so there are no holes and no overlaps.
 * It is driven directly by the fingers (tile size tracks them 1:1). The real layout is always ceil(columns)
 * columns; [morph] moves its tiles towards the next larger layout, and when it gets there the real layout is
 * swapped for the one it already looks like, so the swap is not visible. On release a spring (damping 1.0,
 * stiffness 320) carries the finger speed and settles on a whole number of columns. A new pinch interrupts it.
 *
 * When the library changes, the scroll position is kept (at the newest photo it stays there) and [GridShift]
 * flows the tiles to their new places. A change waits while the user scrolls or pinches.
 *
 * [stress] logs scroll metrics (tag GridSpike) for tools/bench-scroll.sh. [pinchDemo] plays a scripted pinch.
 */
class GalleryView(
    private val shell: AppShell,
    spanOverride: Int?,
    private val stress: Boolean,
    pinchDemo: Boolean,
) : Screen(shell.context) {
    override val darkTop = true
    private var photos = shell.photos
    private var pending: Photos? = null          // a change that arrived while the grid was in use
    private val loader = shell.loader
    private val d = resources.displayMetrics.density
    private val prefs = context.getSharedPreferences("grid", Context.MODE_PRIVATE)
    private val widthDp = resources.displayMetrics.widthPixels / d
    private val wide = widthDp >= 600
    private val defaultSpan = if (wide) (widthDp / 140f).roundToInt().coerceIn(4, 8) else 3
    private val minSpan = 2
    private val maxSpan = if (wide) defaultSpan + 3 else 6
    private var span = (spanOverride ?: prefs.getInt(PREF_SPAN, defaultSpan)).coerceIn(minSpan, maxSpan)
    private val gap = (1.5f * d).roundToInt()

    private val adapter: PhotoGridAdapter =
        PhotoGridAdapter(photos.ids, loader, context.getColor(R.color.surface)) { if (!selection.tap(photos.ids[it])) shell.openViewer(photos.ids, it, adapter.tiles(rv)) }
    private val lm = object : GridLayoutManager(context, span) {
        // While pinching, lay out two extra rows on each side: gliding tiles come in from there.
        override fun calculateExtraLayoutSpace(state: RecyclerView.State, extra: IntArray) {
            val px = if (morphing || shifting) 2 * pitch(spanCount) else 0
            extra[0] = px; extra[1] = px
        }
    }
    private val rv = object : RecyclerView(context) {
        /** A tile cut off by the right edge is drawn again, continuing on the left of the next row. */
        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            val more = super.drawChild(canvas, child, drawingTime)
            if ((child as SquareImageView).wraps && child.visibility == View.VISIBLE) {
                canvas.save()
                canvas.translate(-(width + gap).toFloat(), morphPitch)
                super.drawChild(canvas, child, drawingTime)
                canvas.restore()
            }
            return more
        }
    }
    private val stage = GlassStage(context).apply { addView(rv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
    private val shift = GridShift(rv)
    private var shifting = false                 // laying out for a shift: tiles glide in from off screen
    private val header = HeaderOverlay(context, context.getString(R.string.heading_library), onPhotos = true)
    private val fast = FastScroller(context)
    private val selection = Selection(rv, { adapter.idAt(it) }) { onSelection() }
    private val bar = SelectionBar(shell, header, selection, stage) { photos.ids }

    private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy")
    private val monthNames = SparseArray<String>()
    private val shortMonth = DateTimeFormatter.ofPattern("MMM")
    private val shortMonthYear = DateTimeFormatter.ofPattern("MMM yyyy")
    private var shownFrom = -1                   // months in the header now
    private var shownTo = -1

    private var scrollFrames = 0
    private var scrollTiles = 0
    private var scrollEmptyTiles = 0

    // --- pinch state
    private var rawColumns = span.toFloat()      // follows the fingers, unbounded
    private var columns = span.toFloat()         // what is shown (after rubber-banding)
    private var velocity = 0f                    // columns per second
    private var lastColumnsAt = 0L
    private var settle: SpringAnimation? = null
    private var morphing = false
    private var anchorIndex = 0                  // photo under the fingers
    private var anchorFrac = 0.5f                // where inside that photo, 0 = top, 1 = bottom
    private var focalY = 0f
    private var flowIndex = 0                    // photo the flow is counted from
    private var morphPitch = 0f
    private var scrolledWhileMorphing = 0f

    private val pinch = PinchDetector(context, object : PinchDetector.Listener {
        override fun onBegin(x: Float, y: Float) = beginPinch(x, y)
        override fun onPinch(factor: Float, x: Float, y: Float) = pinchBy(factor)
        override fun onEnd() = endPinch()
    })
    private var pinchOwnsTouch = false

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
            updateMonth() // also on dy == 0, which is how RecyclerView reports the first layout
            if (dy == 0) return
            if (morphing) scrolledWhileMorphing += dy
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
            if (state != RecyclerView.SCROLL_STATE_IDLE) return
            rv.post(::applyPending) // the list must not change inside a scroll callback
            if (!stress) return
            val pct = if (scrollTiles == 0) 0f else 100f * scrollEmptyTiles / scrollTiles
            Log.i(TAG, "scroll: frames=$scrollFrames emptyTileShare=${"%.1f".format(pct)}%")
            scrollFrames = 0; scrollTiles = 0; scrollEmptyTiles = 0
            rv.postDelayed({ Log.i(TAG, "idle: ${loader.summary()}") }, 400)
        }
    }

    init {
        loader.sizePx = tilePx()
        setBackgroundColor(context.getColor(R.color.background))
        header.setSubtitle(" ") // keeps its line from the start: the month arrives during a layout pass
        header.addAction(R.drawable.ic_settings, context.getString(R.string.settings)) { shell.push(SettingsScreen(shell)) }
        adapter.describe = { context.getString(if (photos.ids[it] in Videos) R.string.video_in_month else R.string.photo_in_month, monthLabel(it)) }
        adapter.tileHeight = (resources.displayMetrics.widthPixels - (span - 1) * gap) / span
        adapter.setSpan(span)
        rv.apply {
            layoutManager = lm
            adapter = this@GalleryView.adapter
            setHasFixedSize(true)
            setItemViewCacheSize(span * 2)
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            itemAnimator = null
            recycledViewPool.setMaxRecycledViews(0, 200) // a re-flow re-uses every tile instead of creating views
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
        addView(stage, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        fast.rv = rv
        fast.onRelease = { rv.post(::applyPending) }
        fast.labelForFraction = { f -> monthLabel(((f * (adapter.itemCount - 1)).roundToInt() - adapter.pad)) }
        addView(fast, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        addView(bar, bar.params(0))

        rv.post {
            rv.scrollToPosition(adapter.itemCount - 1)
            updateMonth()
            if (pinchDemo) postDelayed({ playPinchDemo() }, 1500)
        }
    }

    override fun contentBottom() = rv.contentBottom()

    private fun onSelection() {
        shell.choosing = selection.active
        selection.mark(rv)
        bar.update()
    }

    override fun onBack() = selection.clear()

    override fun onInsets(top: Int, bottom: Int) {
        header.setTopInset(top)
        bar.layoutParams = bar.params(bottom - dp(DockView.HEIGHT_DP + 16)) // [bottom] covers the dock too
        val atEnd = !rv.canScrollVertically(1)
        if (rv.paddingBottom != bottom) {
            rv.setPadding(0, 0, 0, bottom)
            if (atEnd) rv.post { rv.scrollToPosition(adapter.itemCount - 1) }
        }
        fast.trackTop = top + (64 * d).toInt()
        fast.trackBottomInset = bottom + (8 * d).toInt()
    }

    // ---------------------------------------------------------------- touch: the pinch sees every event first,
    // so it also works when one finger was already scrolling. From then on the grid gets nothing until all are up.
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            pinchOwnsTouch = false
            shift.finish() // touches land on the real positions
        }
        pinch.onTouchEvent(e)
        if (pinch.active && !pinchOwnsTouch) {
            pinchOwnsTouch = true
            val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        return pinchOwnsTouch || super.dispatchTouchEvent(e)
    }
    override fun onTouchEvent(e: MotionEvent) = true

    // ---------------------------------------------------------------- pinch

    private fun beginPinch(fx: Float, fy: Float) {
        settle?.cancel()
        settle = null
        shift.finish()
        parent?.requestDisallowInterceptTouchEvent(true)
        if (!morphing) { // an interrupted glide keeps its anchor, so it does not jump
            rv.stopScroll()
            focalY = fy
            scrolledWhileMorphing = 0f
            rv.pivotX = fx; rv.pivotY = fy
            var best = Float.MAX_VALUE
            for (i in 0 until rv.childCount) {
                val c = rv.getChildAt(i)
                val pos = rv.getChildAdapterPosition(c)
                if (c.visibility != View.VISIBLE || pos < adapter.pad) continue
                val dist = hypot(c.left + c.width / 2f - fx, c.top + c.height / 2f - fy)
                if (dist < best) { best = dist; anchorIndex = pos - adapter.pad; anchorFrac = (fy - c.top) / c.height }
            }
            morphing = true
            chooseFlowIndex()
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
        if (abs(columns - target) < 0.001f) { finishMorph(target); return }
        settle = SpringAnimation(FloatValueHolder(columns)).apply {
            spring = SpringForce(target.toFloat()).setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY).setStiffness(STIFFNESS)
            setStartVelocity(startVelocity)
            setMinimumVisibleChange(0.002f)
            addUpdateListener { _, value, _ -> showColumns(value) }
            addEndListener { _, canceled, _, _ -> if (!canceled) finishMorph(target) }
            start()
        }
    }

    private fun rubberBand(raw: Float): Float = when {
        raw < minSpan -> minSpan - RUBBER * (1f - exp(-(minSpan - raw) / RUBBER))
        raw > maxSpan -> maxSpan + RUBBER * (1f - exp(-(raw - maxSpan) / RUBBER))
        else -> raw
    }

    private fun finishMorph(target: Int) {
        showColumns(target.toFloat())
        morphing = false
        prefs.edit().putInt(PREF_SPAN, span).apply()
        post(::applyPending)
    }

    /** Show [c] columns, fractional while pinching. */
    private fun showColumns(c: Float) {
        columns = c
        val s = ceil(c - 0.002f).toInt().coerceIn(minSpan, maxSpan)
        if (s != span) reflow(s)
        // Past either end there is no layout to glide to: scale the whole grid (rubber band).
        val f = if (c < minSpan || c > maxSpan) span / c else 1f
        rv.scaleX = f; rv.scaleY = f
        // Progress towards span - 1 columns, measured in tile size so it follows the fingers exactly.
        val inside = c.coerceIn(minSpan.toFloat(), maxSpan.toFloat())
        morph(if (span == minSpan) 0f else ((1f / inside - 1f / span) / (1f / (span - 1) - 1f / span)).coerceIn(0f, 1f))
    }

    /**
     * Rows slide faster the further they are from the flow photo, so it is the one under the fingers. Near the end
     * of the library it is the newest photo instead, which keeps the last row full.
     */
    private fun chooseFlowIndex() {
        val last = rv.getChildAt(rv.childCount - 1)?.let { rv.getChildAdapterPosition(it) } ?: -1
        flowIndex = if (last == adapter.itemCount - 1) photos.size - 1 else anchorIndex
    }

    /** Flow every tile [t] of the way from this layout to the one with one column less. */
    private fun morph(t: Float) {
        if (t <= 0.0005f) {
            for (n in 0 until rv.childCount) (rv.getChildAt(n) as SquareImageView).resetTransform()
            rv.invalidate()
            return
        }
        val from = span
        val to = span - 1
        fun mix(a: Float, b: Float) = a + (b - a) * t
        val rowWidth = (rv.width + gap).toFloat()
        val step = mix(rowWidth / from, rowWidth / to)
        val scale = mix(1f, tileHeight(to) / tileHeight(from).toFloat())
        val tile = step - gap
        morphPitch = mix(pitch(from).toFloat(), pitch(to).toFloat())
        val a = flowIndex + padFor(from)
        val b = flowIndex + padFor(to)
        val flowX = mix(a % from * rowWidth / from, b % to * rowWidth / to)
        val flowY = mix(a / from * pitch(from) - scrollOffset(from), b / to * pitch(to) - scrollOffset(to))
        val offset = scrollOffset(from)
        for (n in 0 until rv.childCount) {
            val v = rv.getChildAt(n) as SquareImageView
            val i = rv.getChildAdapterPosition(v) - adapter.pad
            if (i < 0) { v.resetTransform(); continue }
            val along = flowX + (i - flowIndex) * step
            val row = floor((along + 0.5f) / rowWidth)
            val x = along - row * rowWidth
            val cell = i + padFor(from)
            v.pivotX = 0f; v.pivotY = 0f
            v.scaleX = scale; v.scaleY = scale
            v.translationX = x - cell % from * rowWidth / from
            v.translationY = flowY + row * morphPitch - (cell / from * pitch(from) - offset)
            v.wraps = x + tile > rv.width + 1f
        }
        rv.invalidate() // the second copy of a cut-off tile is drawn by the RecyclerView itself
    }

    // Grid geometry for any column count, so tiles can glide to a layout that does not exist yet.
    private fun tileHeight(s: Int) = (rv.width - (s - 1) * gap) / s
    private fun pitch(s: Int) = tileHeight(s) + gap
    private fun padFor(s: Int) = PhotoGridAdapter.padFor(photos.size, s)

    /** Scroll offset that keeps the anchor photo under the fingers with [s] columns, within the ends of the list. */
    private fun scrollOffset(s: Int): Float {
        val wanted = (anchorIndex + padFor(s)) / s * pitch(s) + anchorFrac * tileHeight(s) - focalY + scrolledWhileMorphing
        val content = (photos.size + padFor(s)) / s * pitch(s) - gap
        return wanted.coerceIn(0f, (content + rv.paddingBottom - rv.height).coerceAtLeast(0).toFloat())
    }

    /** Change the real column count. The anchor photo stays at the height where [morph] already shows it. */
    private fun reflow(newSpan: Int) {
        span = newSpan
        if (stress) Log.i(TAG, "span=$span tile=${tilePx()}px")
        loader.sizePx = tilePx()
        lm.spanCount = span
        rv.setItemViewCacheSize(span * 2)
        adapter.tileHeight = tileHeight(span)
        adapter.setSpan(span)
        rv.invalidateItemDecorations()
        val pos = anchorIndex + adapter.pad
        val row = pos / span
        lm.scrollToPositionWithOffset(pos, (row * pitch(span) - (if (row > 0) gap else 0) - scrollOffset(span)).roundToInt())
        layoutNow() // so this same frame can move the new tiles
        chooseFlowIndex()
        updateMonth()
    }

    private fun layoutNow() {
        rv.measure(MeasureSpec.makeMeasureSpec(rv.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rv.height, MeasureSpec.EXACTLY))
        rv.layout(rv.left, rv.top, rv.right, rv.bottom)
    }

    // ---------------------------------------------------------------- library changes

    override fun onPhotos(photos: Photos, visible: Boolean) {
        pending = photos
        applyPending(visible)
    }

    private fun applyPending() = applyPending(visible = true)

    private fun applyPending(visible: Boolean) {
        val next = pending ?: return
        if (morphing || fast.dragging || rv.scrollState != RecyclerView.SCROLL_STATE_IDLE) return
        pending = null
        apply(next, animate = visible && isShown)
    }

    /** A photo tile on screen: adapter position and top edge. */
    private class Seen(val cell: Int, val top: Int, val view: SquareImageView)

    private fun seenTiles() = (0 until rv.childCount).mapNotNull { n ->
        val v = rv.getChildAt(n) as SquareImageView
        val cell = rv.getChildAdapterPosition(v)
        if (cell >= adapter.pad) Seen(cell, v.top, v) else null
    }

    private fun apply(next: Photos, animate: Boolean) {
        shift.finish()
        val old = photos
        val oldPad = adapter.pad
        val atEnd = !rv.canScrollVertically(1)
        val before = seenTiles()
        // The first tile that is fully on screen and still exists tells how far the content moved.
        val newIndex = indicesOf(next.ids, before.map { old.ids[it.cell - oldPad] })
        val anchor = before.filter { old.ids[it.cell - oldPad] in newIndex }.let { kept -> kept.firstOrNull { it.top >= 0 } ?: kept.firstOrNull() }

        photos = next
        adapter.submit(next.ids, span)
        val last = adapter.itemCount - 1
        if (rv.width == 0 || before.isEmpty() || last < 0) { // nothing on screen to keep in place
            if (last >= 0) rv.scrollToPosition(last)
            return
        }
        if (atEnd || anchor == null) {
            lm.scrollToPositionWithOffset(last, rv.height - rv.paddingBottom - pitch(span))
        } else {
            val cell = newIndex.getValue(old.ids[anchor.cell - oldPad]) + adapter.pad
            // Scroll by the whole rows nearest to that, not by the tile's own row: a tile that only wrapped to
            // the end of the row above must not drag the whole screen a row down with it.
            val rows = ((cell - anchor.cell) / span.toFloat()).roundToInt()
            val top = anchor.top + (cell / span - anchor.cell / span - rows) * pitch(span)
            lm.scrollToPositionWithOffset(cell, top - if (cell >= span) gap else 0)
        }
        shifting = animate
        layoutNow()
        shifting = false
        if (selection.active) next.ids.toHashSet().let { now -> selection.keepOnly { it in now } }
        updateMonth()
        if (animate) startShift(old, oldPad, before.first())
    }

    /** Send every tile now on screen from where it was with the [old] list to where it is. */
    private fun startShift(old: Photos, oldPad: Int, sample: Seen) {
        val after = seenTiles()
        val first = after.firstOrNull() ?: return
        val pitch = pitch(span)
        // How far the scroll position moved: whole rows become cells in the flow, the rest is a plain slide.
        val moved = (first.cell / span * pitch - first.top) - (sample.cell / span * pitch - sample.top)
        val rows = (moved.toFloat() / pitch).roundToInt()
        val oldIndex = indicesOf(old.ids, after.map { photos.ids[it.cell - adapter.pad] })
        val tiles = after.map { t ->
            val was = oldIndex[photos.ids[t.cell - adapter.pad]]
            GridShift.Tile(t.view, t.cell, was?.let { it + oldPad + rows * span - t.cell })
        }
        // A big change (bulk copy or delete) would send tiles racing across many rows: just show the result.
        if (tiles.any { abs(it.from ?: 0) > MAX_FLOW_ROWS * span }) return
        morphPitch = pitch.toFloat()
        shift.start(tiles.filter { it.from != 0 || moved != rows * pitch }, span, pitch, gap, (moved - rows * pitch).toFloat())
    }

    /** Where each of [wanted] is in [ids]; one pass over the library. */
    private fun indicesOf(ids: LongArray, wanted: List<Long>): Map<Long, Int> {
        val set = wanted.toHashSet()
        val found = HashMap<Long, Int>(set.size * 2)
        for (i in ids.indices) if (ids[i] in set) found[ids[i]] = i
        return found
    }

    private fun tilePx() = resources.displayMetrics.widthPixels / span

    private fun monthLabel(index: Int): String {
        if (photos.size == 0) return ""
        val key = photos.months[index.coerceIn(0, photos.size - 1)]
        return monthNames.get(key) ?: LocalDate.of(key / 12, key % 12 + 1, 1).format(monthFormat).also { monthNames.put(key, it) }
    }

    private fun updateMonth() {
        val first = lm.findFirstVisibleItemPosition()
        val last = lm.findLastVisibleItemPosition()
        if (first < 0 || photos.size == 0) return
        val from = photos.months[(first - adapter.pad).coerceIn(0, photos.size - 1)]
        val to = photos.months[(last - adapter.pad).coerceIn(0, photos.size - 1)]
        if (from == shownFrom && to == shownTo) return // called on every frame of a scroll
        shownFrom = from; shownTo = to
        header.setSubtitle(if (from == to) monthLabel(first - adapter.pad) else {
            val a = LocalDate.of(from / 12, from % 12 + 1, 1)
            val b = LocalDate.of(to / 12, to % 12 + 1, 1)
            context.getString(R.string.month_range, a.format(if (a.year == b.year) shortMonth else shortMonthYear), b.format(shortMonthYear))
        })
    }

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
        const val MAX_FLOW_ROWS = 2
        const val STIFFNESS = 320f
        const val RUBBER = 0.3f
    }
}

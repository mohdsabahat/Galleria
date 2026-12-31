package dev.sabahat.photos.ui

import dev.sabahat.photos.R
import dev.sabahat.photos.data.FaceRef
import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import dev.sabahat.photos.data.Favourites
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.data.Photos
import dev.sabahat.photos.data.PlaceNames
import dev.sabahat.photos.data.ThumbnailLoader
import dev.sabahat.photos.ml.FaceModel
import dev.sabahat.photos.ui.collections.CollectionsScreen
import dev.sabahat.photos.ui.dock.DockGlass
import dev.sabahat.photos.ui.dock.DockView
import dev.sabahat.photos.ui.people.PeopleScreen
import dev.sabahat.photos.ui.search.SearchScreen
import dev.sabahat.photos.ui.viewer.TileSource
import dev.sabahat.photos.ui.viewer.ViewerScreen
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Holds the four tabs side by side (Library, Collections, People, Search), the floating dock above them, and a stack
 * of pushed screens above both. Tabs change by tapping the dock or swiping sideways; both drive the same
 * [position], which the dock follows.
 */
class AppShell(
    private val activity: Activity,
    initialPhotos: Photos,
    val loader: ThumbnailLoader,
    private val library: (AppShell) -> Screen,
) : FrameLayout(activity) {
    val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    var photos = initialPhotos
        private set

    val favourites = Favourites(context)
    val actions = PhotoActions(activity) { toast(it) }
    private val trashed = HashSet<Long>()               // by this app since launch; lists already open leave them out
    private var snack: View? = null

    private val pages = arrayOfNulls<Screen>(TABS)      // built when first shown, to keep launch fast
    private val pageHost = object : FrameLayout(context) {
        // Anything that moves or changes in a page also changes what the glass shows.
        override fun onDescendantInvalidated(child: View, target: View) {
            super.onDescendantInvalidated(child, target)
            glass?.invalidate()
        }
    }
    private val dock = DockView(context) { goTo(it) }
    private var glass: View? = null
    private val stack = ArrayList<Screen>()
    private var insetTop = 0
    private var insetBottom = 0
    private var insetIme = 0

    private var position = 0f
    private var settle: SpringAnimation? = null
    private var tab = 0

    private val slop = ViewConfiguration.get(context).scaledPagingTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var startPosition = 0f
    private var mayDrag = false
    private var dragging = false
    private var tracker: VelocityTracker? = null

    init {
        addView(pageHost, LayoutParams(MATCH, MATCH))
        addView(dock, LayoutParams(minOf(resources.displayMetrics.widthPixels - dp(32), dp(360)), dp(DockView.HEIGHT_DP), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        dock.styleA = !prefs.getBoolean(PREF_DOCK_B, false)
        showDockGlass(prefs.getBoolean(PREF_DOCK_GLASS, true))
        page(0)
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()) // nothing moves when they hide
            insetTop = bars.top
            insetBottom = bars.bottom
            insetIme = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            (dock.layoutParams as LayoutParams).bottomMargin = maxOf(bars.bottom, dp(8)) + dp(8)
            placeGlass()
            dock.requestLayout()
            pages.forEach { it?.let(::applyInsets) }
            stack.forEach(::applyInsets)
            insets
        }
        updateStatusBar()
    }

    // ---------------------------------------------------------------- tabs

    private fun page(i: Int): Screen = pages[i] ?: when (i) {
        0 -> library(this)
        1 -> CollectionsScreen(this)
        2 -> PeopleScreen(this)
        else -> SearchScreen(this)
    }.also {
        pages[i] = it
        pageHost.addView(it, LayoutParams(MATCH, MATCH))
        applyInsets(it)
        it.translationX = (i - position) * width
    }

    fun goTo(i: Int) = settleTo(i, 0f)

    private fun settleTo(target: Int, velocity: Float) {
        settle?.cancel()
        page(target)
        tab = target
        pages[target]?.onShown()
        hideKeyboard()
        updateStatusBar()
        settle = SpringAnimation(FloatValueHolder(position)).apply {
            spring = SpringForce(target.toFloat()).setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY).setStiffness(320f)
            setStartVelocity(velocity)
            setMinimumVisibleChange(0.001f)
            addUpdateListener { _, v, _ -> show(v) }
            start()
        }
    }

    private fun show(p: Float) {
        position = p
        dock.setPosition(p)
        for (i in 0 until TABS) {
            val near = abs(i - p) < 0.999f
            val v = (if (near) page(i) else pages[i]) ?: continue
            v.visibility = if (near) View.VISIBLE else View.INVISIBLE
            v.translationX = ((i - p) * width).roundToInt().toFloat()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        show(position)
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        Indexer.touched() // indexing waits while the owner is busy
        return super.dispatchTouchEvent(e)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (stack.isNotEmpty() || choosing) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                dragging = false
                mayDrag = e.y < dock.top
            }
            MotionEvent.ACTION_POINTER_DOWN -> mayDrag = false // a pinch
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(e.x - downX)
                if (mayDrag && dx > slop && dx > 2 * abs(e.y - downY)) {
                    // Chips and the bubble map move first; the tabs only when those are at their end.
                    if (pages[tab]?.let { canScroll(it, if (e.x < downX) 1 else -1, downX, downY) } == true) { mayDrag = false; return false }
                    dragging = true
                    settle?.cancel()
                    downX = e.x
                    startPosition = position
                    tracker = VelocityTracker.obtain()
                    return true
                }
            }
        }
        return false
    }

    /** Is there something under ([x], [y]) that can still move sideways? */
    private fun canScroll(v: View, direction: Int, x: Float, y: Float): Boolean {
        if (v is ViewGroup) for (i in v.childCount - 1 downTo 0) {
            val c = v.getChildAt(i)
            val cx = x + v.scrollX - c.left
            val cy = y + v.scrollY - c.top
            if (c.visibility == View.VISIBLE && cx >= 0 && cy >= 0 && cx < c.width && cy < c.height && canScroll(c, direction, cx, cy)) return true
        }
        return v.canScrollHorizontally(direction)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!dragging) return false
        tracker?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val raw = startPosition - (e.x - downX) / width
                val last = TABS - 1f
                show(if (raw < 0f) raw / 4 else if (raw > last) last + (raw - last) / 4 else raw)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                tracker?.computeCurrentVelocity(1000)
                val v = -(tracker?.xVelocity ?: 0f) / width
                tracker?.recycle(); tracker = null
                val from = startPosition.roundToInt()
                settleTo((position + v * 0.15f).roundToInt().coerceIn(from - 1, from + 1).coerceIn(0, TABS - 1), v)
            }
        }
        return true
    }

    // ---------------------------------------------------------------- pushed screens

    fun push(s: Screen) {
        dismissSnack()
        hideKeyboard()
        stack += s
        addView(s, LayoutParams(MATCH, MATCH))
        applyInsets(s)
        if (!s.animateIn()) {
            s.alpha = 0f
            if (s !is ViewerScreen) s.translationX = width / 6f
            s.animate().alpha(1f).translationX(0f).setDuration(200).start()
        }
        updateBelow()
    }

    fun pop() {
        val s = stack.removeLastOrNull() ?: return
        hideKeyboard()
        s.closing = true
        s.onRemoved()
        (stack.lastOrNull() ?: pages[tab])?.onShown()
        updateBelow()
        if (!s.animateOut { removeView(s) }) {
            s.animate().alpha(0f).translationX(if (s is ViewerScreen) 0f else width / 6f).setDuration(160).withEndAction { removeView(s) }.start()
        }
    }

    /** Takes [s] away, also from under other screens. */
    fun close(s: Screen) {
        if (stack.lastOrNull() === s) { pop(); return }
        if (!stack.remove(s)) return
        s.onRemoved()
        removeView(s)
        updateBelow()
    }

    /** True when there was something to go back from. */
    fun back(): Boolean {
        val top = stack.lastOrNull()
        when {
            top != null -> if (!top.onBack()) pop()
            pages[tab]?.onBack() == true -> {}
            tab != 0 -> goTo(0)
            else -> return false
        }
        return true
    }

    fun suggestUpdate() = UpdateHint(this).run { stack.isEmpty() && isShown && activity.hasWindowFocus() }

    /** Only the library, the collections and search follow changes; screens already open keep the list they were opened with. */
    fun updatePhotos(next: Photos) {
        photos = next
        pages[0]?.onPhotos(next, visible = tab == 0 && stack.isEmpty())
        pages[1]?.onPhotos(next, visible = tab == 1 && stack.isEmpty())
        pages[3]?.onPhotos(next, visible = tab == 3 && stack.isEmpty())
    }

    /** With [tiles] the photo grows out of its tile and shrinks back into it. */
    fun openViewer(ids: LongArray, index: Int, tiles: TileSource? = null, showCopies: Boolean = true, outline: ((Long) -> FaceRef?)? = null) =
        push(ViewerScreen(this, ids, index, tiles, showCopies = showCopies, outline = outline))

    // ---------------------------------------------------------------- trash

    fun isTrashed(id: Long) = id in trashed

    /** To the trash, with a way back on screen. Android 10 has no trash, so there the owner is asked first. */
    fun delete(id: Long) = delete(listOf(id)) {}

    /** [done] runs when it really happened, before the screens change. */
    fun delete(ids: List<Long>, done: () -> Unit) {
        if (actions.hasTrash) actions.setTrashed(ids, true) {
            trashed += ids
            done()
            trashChanged(null)
            showSnack(context.getString(R.string.moved_to_trash), context.getString(R.string.undo)) { restore(ids) }
        } else push(Sheet(this, context.getString(R.string.delete_forever_question)) { _ ->
            addView(context.secondary(context.getString(R.string.no_trash_here), 15), lp(MATCH, WRAP, start = 20, end = 20))
            addView(context.button(context.getString(R.string.delete_forever)) {
                pop()
                actions.deleteForever(ids) { trashed += ids; done(); trashChanged(null) }
            }, lp(MATCH, WRAP, start = 20, end = 20, top = 20))
        })
    }

    fun restore(ids: List<Long>, done: () -> Unit = {}) = actions.setTrashed(ids, false) {
        trashed -= ids.toSet()
        done()
        trashChanged(ids.first())
    }

    fun deleteForever(ids: List<Long>, done: () -> Unit) = actions.deleteForever(ids) { done(); trashChanged(null) }

    /** Files called identical were not: every open screen looks again. */
    fun copiesChanged() = trashChanged(null)

    private fun trashChanged(restored: Long?) {
        pages.forEach { it?.onTrashChanged(restored) }
        stack.toList().forEach { it.onTrashChanged(restored) } // a viewer without photos left closes itself
    }

    /** One line with one action, above the controls at the bottom. */
    private fun showSnack(text: String, action: String, onAction: () -> Unit) {
        dismissSnack()
        val v = context.row {
            background = context.rounded(0xFF2A2A2A.toInt(), 24)
            elevation = dp(6).toFloat()
            setPadding(dp(20), 0, dp(4), 0)
            isClickable = true
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            addView(context.label(text, 15, -1), lp(WRAP, WRAP, end = 8))
            addView(context.label(action, 15, -1, bold = true).apply {
                gravity = Gravity.CENTER
                minHeight = dp(48)
                setPadding(dp(16), 0, dp(16), 0)
                background = context.ripple(null)
                asButton()
                setOnClickListener { dismissSnack(); onAction() }
            })
        }
        snack = v
        val above = if (stack.lastOrNull() is ViewerScreen) 156 else DockView.HEIGHT_DP + 32
        addView(v, LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = insetBottom + dp(above) })
        v.alpha = 0f
        v.animate().alpha(1f).setDuration(150).start()
        val ms = context.getSystemService(AccessibilityManager::class.java)
            .getRecommendedTimeoutMillis(SNACK_MS, AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS)
        v.postDelayed({ if (snack === v) dismissSnack() }, ms.toLong())
    }

    private fun dismissSnack() {
        val v = snack ?: return
        snack = null
        v.animate().alpha(0f).setDuration(150).withEndAction { removeView(v) }.start()
    }

    fun openTrashed(ids: LongArray, index: Int, tiles: TileSource) = push(ViewerScreen(this, ids, index, tiles, inTrash = true))

    /** Everything that is only a design so far ends here. */

    fun toast(res: Int) = toast(context.getString(res))
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun setDockStyleB(b: Boolean) {
        prefs.edit().putBoolean(PREF_DOCK_B, b).apply()
        dock.styleA = !b
    }

    /** Is glass wanted, and can this phone draw it? */
    val glassOn get() = Build.VERSION.SDK_INT >= 33 && prefs.getBoolean(PREF_DOCK_GLASS, true)

    /** What the owner sees now, for a menu that opens over it. */
    val topView: View get() = stack.lastOrNull() ?: pageHost
    val topIsDark get() = (stack.lastOrNull() ?: pages[tab])?.darkTop == true

    /** Glass needs Android 13; before that the dock keeps its solid base. */
    fun setDockGlass(on: Boolean) {
        prefs.edit().putBoolean(PREF_DOCK_GLASS, on).apply()
        showDockGlass(on)
    }

    private fun showDockGlass(on: Boolean) {
        glass?.let(::removeView)
        glass = null
        if (on && Build.VERSION.SDK_INT >= 33) {
            glass = DockGlass(context, pageHost, ::glassStrength).also { addView(it, indexOfChild(dock)) }
            placeGlass()
        }
        dock.glass = glass != null
    }

    private fun placeGlass() {
        val g = glass ?: return
        val d = dock.layoutParams as LayoutParams
        val m = dp(DockGlass.MARGIN_DP)
        g.layoutParams = LayoutParams(d.width + 2 * m, d.height + 2 * m, d.gravity).apply { bottomMargin = d.bottomMargin - m }
    }

    /** Fades in over the first [GLASS_FADE_DP] that slide behind the dock; between two tabs it blends. */
    private fun glassStrength(): Float {
        fun of(i: Int) = pages.getOrNull(i)?.let { ((it.contentBottom() - dock.top) / dp(GLASS_FADE_DP)).coerceIn(0f, 1f) } ?: 0f
        val p = position.coerceIn(0f, TABS - 1f)
        val left = p.toInt()
        val part = p - left
        return if (part == 0f) of(left) else of(left) * (1 - part) + of(left + 1) * part
    }

    // ---------------------------------------------------------------- face models

    /** Downloads what is missing, then tells [done] on the main thread whether everything is there. */
    fun downloadModels(models: List<FaceModel> = FaceModel.entries, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        Thread {
            val ok = models.all { it.download(app) }
            post {
                if (!ok) toast(R.string.download_failed)
                Indexer.poke()
                done(ok)
            }
        }.start()
    }

    /** The owner has agreed to face grouping: fetch the models if need be, and only then switch it on. */
    fun turnOnFaces(done: (Boolean) -> Unit) = downloadModels { ok ->
        if (ok) {
            prefs.edit().putBoolean(PeopleScreen.PREF_GROUPING, true).apply()
            Indexer.poke()
            refreshPeople()
        }
        done(ok)
    }

    /** The owner has agreed to the download of the place names. */
    fun downloadPlaces(done: () -> Unit) {
        val app = context.applicationContext
        Thread {
            val ok = PlaceNames.download(app)
            post { if (!ok) toast(R.string.download_failed); done() }
        }.start()
    }

    fun refreshPeople() { (pages[2] as? PeopleScreen)?.fill() }

    fun restart() = activity.recreate()

    /** Only the top screen can be reached by a screen reader. */
    private fun updateBelow() {
        val hide = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val auto = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        pageHost.importantForAccessibility = if (stack.isEmpty()) auto else hide
        dock.importantForAccessibility = pageHost.importantForAccessibility
        stack.forEachIndexed { i, s -> s.importantForAccessibility = if (i == stack.size - 1) auto else hide }
        updateStatusBar()
    }

    private fun applyInsets(s: Screen) {
        val isTab = pages.any { it === s }
        val bottom = if (isTab) maxOf(insetBottom, dp(8)) + dp(DockView.HEIGHT_DP + 16) else insetBottom
        s.onInsets(insetTop, maxOf(bottom, insetIme))
    }

    /** While photos are chosen in a tab, its actions take the dock's place and the tabs stay put. */
    var choosing = false
        set(value) {
            if (field == value) return
            field = value
            val v = if (value) View.INVISIBLE else View.VISIBLE
            dock.visibility = v
            glass?.visibility = v
        }

    /** Is this tab what the owner sees, with nothing over it? */
    fun onTop(s: Screen) = stack.isEmpty() && pages[tab] === s

    /** Call when the [Screen.darkTop] of a screen has changed. */
    fun updateStatusBar() {
        WindowInsetsControllerCompat(activity.window, this).isAppearanceLightStatusBars = !topIsDark && !context.isNight
    }

    /** Nothing but the photo or video: the system bars go too. A swipe from the edge brings them back for a moment. */
    fun setImmersive(on: Boolean) = WindowInsetsControllerCompat(activity.window, this).run {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
    }

    private fun hideKeyboard() {
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
    }

    companion object {
        const val TABS = 4
        const val PREF_DOCK_B = "dock_b"
        const val PREF_DOCK_GLASS = "dock_glass"
        private const val GLASS_FADE_DP = 20
        private const val SNACK_MS = 6000
        const val PREF_THEME = "theme" // 0 system, 1 light, 2 dark
    }
}

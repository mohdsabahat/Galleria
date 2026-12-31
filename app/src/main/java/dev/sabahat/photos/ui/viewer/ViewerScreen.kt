package dev.sabahat.photos.ui.viewer

import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.Size
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.doOnPreDraw
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import androidx.print.PrintHelper
import dev.sabahat.photos.data.AppFolder
import dev.sabahat.photos.data.CleanCopy
import dev.sabahat.photos.data.ExactCopies
import dev.sabahat.photos.data.FaceRef
import dev.sabahat.photos.data.PeopleStore
import dev.sabahat.photos.data.PhotoDetails
import dev.sabahat.photos.data.PhotoFiles
import dev.sabahat.photos.data.Places
import dev.sabahat.photos.data.PrivacyCheck
import dev.sabahat.photos.data.Videos
import dev.sabahat.photos.data.FaceCrops
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.ui.people.PersonScreen
import dev.sabahat.photos.ui.people.pickPerson
import dev.sabahat.photos.data.photoUri
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.dock.DockView
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Photo viewer, always black. Works: swiping, zoom, the thumbnail strip, tap to hide the controls, swipe up for
 * details, drag down to close: the photo follows the finger. It grows out of the tapped tile and shrinks back into it ([tiles]).
 * Videos play in place. For photos in the trash ([inTrash]) the actions are restore and delete forever.
 * A pill says when the photo has exact copies ([showCopies]).
 *
 * "One dock" (D-96): the controls are the dock of the tabs with other buttons, at the same place; back, place and date
 * are in a pill at the top, everything else in a menu next to it. All of it is glass over [stage].
 */
class ViewerScreen(
    private val shell: AppShell,
    private val all: LongArray,
    private var index: Int,
    private val tiles: TileSource? = null,
    private val inTrash: Boolean = false,
    private val showCopies: Boolean = true,
    private val outline: ((Long) -> FaceRef?)? = null, // whose face to point out, opened from a person
) : Screen(shell.context) {
    override val darkTop = true
    private var ids = all
    private val gone = HashSet<Long>()           // left the trash while it was being looked through
    private val video = VideoLayer(context, ::onVideoPlaying) { shell.toast(R.string.cannot_play) }
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var closed = false
    @Volatile private var shown = -1L            // id of the photo on screen, for the threads
    private val pager: RecyclerView = object : RecyclerView(context) {
        // Before anything else: a zoomed photo keeps its touches from the RecyclerView, but not from the gestures.
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            fingers = if (e.actionMasked == MotionEvent.ACTION_DOWN) 1 else max(fingers, e.pointerCount)
            if (dragToClose(e)) {
                if (e.actionMasked != MotionEvent.ACTION_CANCEL) return true
            }
            gestures.onTouchEvent(e)
            return super.dispatchTouchEvent(e)
        }
    }
    private val strip: RecyclerView = object : RecyclerView(context) {
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); spread() }
        override fun onScrolled(dx: Int, dy: Int) = spread()

        /** The photo in the centre is larger, with space around it. */
        private fun spread() {
            for (i in 0 until childCount) getChildAt(i).let { v ->
                val far = ((v.left + v.right - width) / 2f / thumb).coerceIn(-1f, 1f) // 0 = in the centre
                v.scaleX = 1f + 0.25f * (1f - abs(far)); v.scaleY = v.scaleX
                v.translationX = far * dp(12)
            }
        }
    }
    private val stage = GlassStage(context)      // what shows through the glass
    private val header = FrameLayout(context)
    private val heading = context.label("", 15, Color.WHITE, bold = true).singleLine().apply { isAccessibilityHeading = true }
    private val sub = context.label("", 13, Color.WHITE).singleLine()
    private val bottomBar = context.column { clipChildren = false; clipToPadding = false }
    private val copies = context.label("", 13, Color.WHITE, bold = true)
    private var identical = emptyList<ExactCopies.Copy>() // the shown photo and its copies
    private var details: PhotoDetails? = null
    private var chrome = true
    private val heart: ImageView
    private val thumb = dp(36)

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var fingers = 0 // most fingers down at once in this gesture

    private val backdrop = ColorDrawable(Color.BLACK)
    private val hero = HeroView(context)
    private var progress = 1f                    // 0 = in the tile, 1 = open
    private var spring: SpringAnimation? = null
    private var hiddenTile: View? = null
    private var afterClose: (() -> Unit)? = null

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { toggleChrome(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { current()?.toggleZoom(e.x, e.y); return true }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (fingers > 1 || current()?.isZoomed == true || abs(vy) < 1.5f * abs(vx) || abs(vy) < dp(400)) return false
            if (vy < 0) showDetails()
            return true
        }
    })

    // --- drag down to close
    private var downX = 0f
    private var downY = 0f
    private var pull = 0f                        // px dragged down; 0 = at rest
    private var pullX = 0f
    private var pulling = false
    private var mayPull = false
    private var pullTracker: VelocityTracker? = null
    private var pullBack: SpringAnimation? = null
    private var lastFrame: Bitmap? = null        // of a video, kept for the way back into the tile

    /**
     * True while the drag belongs to closing; the pager and the photo then get nothing. Measured on the screen: the
     * pager itself moves with the finger.
     */
    private fun dragToClose(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY
                pulling = false
                mayPull = current()?.isZoomed != true && pager.scrollState == RecyclerView.SCROLL_STATE_IDLE && spring?.isRunning != true
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (!pulling) mayPull = false // a pinch
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (!pulling && mayPull && max(abs(dx), abs(dy)) > slop) {
                    if (dy > 1.2f * abs(dx)) startPull(e) else mayPull = false
                }
                if (pulling) { MotionEvent.obtain(e).run { setLocation(e.rawX, e.rawY); pullTracker?.addMovement(this); recycle() }; showPull(max(0f, e.rawY - downY), e.rawX - downX) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (pulling) {
                pulling = false
                pullTracker?.computeCurrentVelocity(1000)
                val v = pullTracker?.yVelocity ?: 0f
                pullTracker?.recycle(); pullTracker = null
                val close = e.actionMasked == MotionEvent.ACTION_UP && v > -dp(200) && (pull > dp(110) || v > dp(600))
                if (close) shell.pop() else springBack(v)
                return true
            }
        }
        return pulling
    }

    private fun startPull(e: MotionEvent) {
        pulling = true
        pullBack?.cancel()
        downX = e.rawX; downY = e.rawY // from here on, so the photo does not jump by the slop
        pullTracker = VelocityTracker.obtain()
        MotionEvent.obtain(e).run { // whoever had the touch lets go: no tap, no zoom, no page turn
            action = MotionEvent.ACTION_CANCEL
            gestures.onTouchEvent(this)
            for (i in 0 until pager.childCount) pager.getChildAt(i).dispatchTouchEvent(this)
            pager.onTouchEvent(this)
            recycle()
        }
    }

    private fun pullScale() = 1f - 0.4f * (pull / height).coerceIn(0f, 1f)

    /** How much of the black and of the controls is left. */
    private fun pullShade() = 1f - (pull / (height * 0.45f)).coerceIn(0f, 1f)

    private fun showPull(y: Float, x: Float) {
        pull = y; pullX = x
        for (v in listOf(pager, video)) {
            v.pivotX = width / 2f; v.pivotY = height / 2f
            v.scaleX = pullScale(); v.scaleY = pullScale()
            v.translationX = pullX; v.translationY = pull
        }
        backdrop.alpha = (pullShade() * 255).toInt()
        if (chrome) listOf(header, bottomBar, copies).forEach { it.alpha = (1f - pull / dp(80)).coerceIn(0f, 1f) }
    }

    private fun springBack(velocity: Float) {
        val fromX = pullX
        val from = pull.coerceAtLeast(1f)
        pullBack = SpringAnimation(FloatValueHolder(pull)).apply {
            spring = SpringForce(0f).setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY).setStiffness(STIFFNESS)
            setStartVelocity(velocity)
            setMinimumVisibleChange(0.5f)
            addUpdateListener { _, v, _ -> showPull(v.coerceAtLeast(0f), fromX * (v / from).coerceIn(0f, 1f)) }
            start()
        }
    }

    // --- a playing video gets the whole screen
    private val autoHide = Runnable { if (chrome && video.isPlaying && !video.seeking && !pulling) toggleChrome() }

    private fun onVideoPlaying(playing: Boolean) {
        removeCallbacks(autoHide)
        if (closed) return
        if (playing) hideSoon(FIRST_HIDE_MS) else if (!chrome) toggleChrome()
    }

    private fun hideSoon(ms: Long) {
        removeCallbacks(autoHide)
        val reading = context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled
        if (!reading) postDelayed(autoHide, ms) // a screen reader needs the controls to stay
    }

    /** On its own thread: reading a long video must not hold up the next photo. Stops when that is swiped to. */
    private val findCopies: Runnable = Runnable {
        val id = ids[index]
        val app = context.applicationContext
        Thread {
            val found = ExactCopies.of(app, id) { closed || shown != id }
            if (found.isNotEmpty()) post { if (!closed && shown == id) showCopies(found) }
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    private val pointOut = Runnable {
        val f = outline?.invoke(ids[index])
        current()?.pointOut(f?.let { RectF(it.x, it.y, it.x + it.w, it.y + it.h) })
    }

    private fun current(): ZoomImageView? = pager.findViewHolderForAdapterPosition(index)?.itemView as? ZoomImageView

    init {
        background = backdrop
        isClickable = true
        pager.apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = Pages()
            itemAnimator = null
            overScrollMode = OVER_SCROLL_NEVER
            PagerSnapHelper().attachToRecyclerView(this)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                    if (state == RecyclerView.SCROLL_STATE_DRAGGING) video.show(null) // back when the page has settled
                    if (state == RecyclerView.SCROLL_STATE_IDLE) showVideo()
                }
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dx == 0 || rv.scrollState == RecyclerView.SCROLL_STATE_IDLE || rv.width == 0) return
                    centred(rv)?.let { if (it != index) { setIndex(it); centreStrip() } }
                }
            })
        }
        strip.apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = Thumbs()
            itemAnimator = null
            clipToPadding = false
            overScrollMode = OVER_SCROLL_NEVER
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            LinearSnapHelper().attachToRecyclerView(this)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dx == 0 || rv.scrollState == RecyclerView.SCROLL_STATE_IDLE) return
                    centred(rv)?.let { if (it != index) { setIndex(it); pager.scrollToPosition(it) } }
                }
            })
        }
        stage.addView(pager, LayoutParams(MATCH, MATCH))
        stage.addView(video, LayoutParams(MATCH, MATCH))
        stage.addView(hero, LayoutParams(MATCH, MATCH))
        addView(stage, LayoutParams(MATCH, MATCH))
        hero.visibility = View.GONE

        copies.apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            background = android.graphics.drawable.InsetDrawable(context.ripple(context.rounded(0xB3161616.toInt(), 16), 16), 0, dp(8), 0, dp(8))
            setPadding(dp(14), 0, dp(14), 0)
            asButton()
            setOnClickListener { shell.push(CopiesScreen(shell, identical, ids[index])) }
        }
        val screen = resources.displayMetrics.widthPixels
        heading.maxWidth = screen - dp(12 + 48 + 18 + 8 + 48 + 12)
        sub.maxWidth = heading.maxWidth
        header.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x66000000, 0)) // for the status bar's icons
        header.addView(GlassBox(shell, stage, 24, night = true).apply {
            addView(context.row {
                minimumHeight = dp(48)
                addView(context.iconButton(R.drawable.ic_back, context.getString(R.string.back), Color.WHITE) { shell.pop() }, lp(48, 48))
                addView(context.column { addView(heading); addView(sub) }, lp(WRAP, WRAP, end = 18))
            }, LayoutParams(WRAP, WRAP))
        }, fp(WRAP, WRAP, start = 12))

        /** Its own round button, like Search in the dock. */
        fun knob(icon: Int, name: Int, size: Int, color: Int = Color.WHITE, onClick: (View) -> Unit) = GlassBox(shell, stage, size / 2, night = true).apply {
            lateinit var button: View
            button = context.iconButton(icon, context.getString(name), color) { onClick(button) }
            addView(button, LayoutParams(dp(size), dp(size)))
        }
        if (!inTrash) header.addView(knob(R.drawable.ic_more, R.string.more, 48, onClick = ::openMenu), fp(48, 48, Gravity.TOP or Gravity.END, end = 12))

        video.bar.background = context.rounded(0xB3161616.toInt(), 24)
        bottomBar.addView(video.bar, bottomBar.lp(MATCH, WRAP, start = 16, end = 16))
        bottomBar.addView(strip, bottomBar.lp(MATCH, STRIP_DP, top = 8, bottom = 8))
        fun action(icon: Int, name: Int, onClick: () -> Unit) = context.iconAction(icon, context.getString(name), Color.WHITE, onClick)
        val fav = action(R.drawable.ic_heart, R.string.favourite) { toggleFavourite() }
        heart = fav.getChildAt(0) as ImageView
        val info = action(R.drawable.ic_info, R.string.details) { showDetails() }
        bottomBar.addView(context.row {
            clipChildren = false
            addView(GlassBox(shell, stage, DockView.HEIGHT_DP / 2, night = true).apply {
                addView(context.row {
                    setPadding(dp(8), 0, dp(8), 0)
                    (if (inTrash) listOf(action(R.drawable.ic_restore, R.string.restore_photos) { shell.restore(listOf(ids[index])) }, info)
                    else listOf(
                        action(R.drawable.ic_share, R.string.share) { shell.actions.send(Intent.ACTION_SEND, ids[index], R.string.share) },
                        fav,
                        info,
                        action(R.drawable.ic_edit, R.string.edit) { shell.actions.send(Intent.ACTION_EDIT, ids[index], R.string.edit_in) },
                    )).forEach { addView(it, lp(0, WRAP, 1f)) }
                }, LayoutParams(MATCH, MATCH))
            }, lp(0, DockView.HEIGHT_DP, 1f))
            addView(
                if (inTrash) knob(R.drawable.ic_delete, R.string.delete_forever, DockView.HEIGHT_DP, RED) { ids[index].let { id -> shell.deleteForever(listOf(id)) { gone += id } } }
                else knob(R.drawable.ic_delete, R.string.delete, DockView.HEIGHT_DP, RED) { shell.delete(ids[index]) },
                lp(DockView.HEIGHT_DP, DockView.HEIGHT_DP, start = DockView.GAP_DP),
            )
        }, LinearLayout.LayoutParams(minOf(screen - dp(32), dp(360)), WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL }) // exactly where the dock is
        addView(bottomBar, LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        addView(header, LayoutParams(MATCH, WRAP))
        addView(copies, LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        copies.visibility = View.GONE

        pager.scrollToPosition(index)
        setIndex(index)
        strip.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
            if (r - l != or - ol) strip.post { // half the width on both sides, so every photo can be in the centre
                strip.setPadding((strip.width - thumb) / 2, 0, (strip.width - thumb) / 2, 0)
                centreStrip()
            }
        }
    }

    // ---------------------------------------------------------------- open from and close into the tile

    override fun animateIn(): Boolean {
        val tile = tiles?.tile(ids[index]) ?: return false
        val bmp = shell.loader.cachedAnySize(ids[index]) ?: return false
        if (!ValueAnimator.areAnimatorsEnabled()) return false
        showProgress(0f) // nothing of the viewer shows before the first frame of the flight
        doOnPreDraw { if (!closing) fly(bmp, tile, 1f) }
        return true
    }

    override fun animateOut(done: () -> Unit): Boolean {
        if (current()?.isZoomed == true || !ValueAnimator.areAnimatorsEnabled()) return false
        val tile = tiles?.reveal(ids[index])?.takeIf { it.isShown && onScreen(it) }
        if (tile == null) {
            if (pull == 0f) return false
            // No tile to go back to: carry on the way the finger was going.
            backdrop.alpha = 0
            pager.animate().translationY(height.toFloat()).alpha(0f).setDuration(200).withEndAction(done).start()
            return true
        }
        val bmp = lastFrame ?: (current()?.drawable as? BitmapDrawable)?.bitmap ?: shell.loader.cachedAnySize(ids[index]) ?: return false
        pullBack?.cancel()
        hero.setOpen(pullScale(), pullX, pull)
        openShade = if (pull > 0f) pullShade() else 1f
        openChrome = if (chrome) header.alpha else 0f
        afterClose = done
        fly(bmp, tile, 0f)
        return true
    }

    private fun onScreen(tile: View) = tile.getGlobalVisibleRect(Rect())

    /** One spring for both directions, so closing during the opening turns round where it is. */
    private fun fly(bmp: Bitmap, tile: View, target: Float) {
        val at = IntArray(2).also(tile::getLocationInWindow)
        val origin = IntArray(2).also(::getLocationInWindow)
        val left = (at[0] - origin[0]).toFloat()
        val top = (at[1] - origin[1]).toFloat()
        if (hiddenTile !== tile) { hiddenTile?.alpha = 1f; hiddenTile = tile; tile.alpha = 0f }
        hero.set(bmp, RectF(left, top, left + tile.width, top + tile.height))
        hero.visibility = View.VISIBLE
        showProgress(progress)
        spring?.cancel()
        spring = SpringAnimation(FloatValueHolder(progress)).apply {
            spring = SpringForce(target).setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY).setStiffness(STIFFNESS)
            setMinimumVisibleChange(0.002f)
            addUpdateListener { _, v, _ -> showProgress(v.coerceIn(0f, 1f)) }
            addEndListener { _, canceled, _, _ -> if (!canceled) land(target) }
            start()
        }
    }

    private var openShade = 1f                   // black and controls at the open end of the way
    private var openChrome = 1f

    private fun showProgress(p: Float) {
        progress = p
        hero.progress = p
        backdrop.alpha = (p * openShade * 255).toInt()
        pager.alpha = 0f
        if (chrome) listOf(header, bottomBar, copies).forEach { it.alpha = p * openChrome }
        video.alpha = p
    }

    private fun land(target: Float) {
        hiddenTile?.alpha = 1f
        hiddenTile = null
        if (target == 0f) { afterClose?.invoke(); return }
        pager.alpha = 1f
        hero.visibility = View.GONE
    }

    /** For [ZoomDemo]. */
    internal fun state() = "photo=$index ${current()?.state()}"

    private fun centred(rv: RecyclerView): Int? =
        rv.findChildViewUnder(rv.width / 2f, rv.height / 2f)?.let { rv.getChildAdapterPosition(it) }?.takeIf { it >= 0 }

    private fun centreStrip() {
        (strip.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(index, 0)
    }

    /** Work off the main thread. A closing viewer can still be scrolling, so late work is dropped, not refused. */
    private fun background(block: () -> Unit) { if (!closed) worker.execute(block) }

    private fun setIndex(i: Int) {
        if (i != index) current()?.reset()
        index = i
        val id = ids[i]
        shown = id
        showFavourite(id in shell.favourites)
        if (pager.scrollState == RecyclerView.SCROLL_STATE_IDLE) showVideo()
        identical = emptyList()
        copies.animate().cancel()
        copies.visibility = View.GONE
        removeCallbacks(pointOut)
        if (outline != null && id !in Videos) postDelayed(pointOut, POINT_OUT_MS) // once the photo has settled
        removeCallbacks(findCopies)
        if (showCopies && !inTrash) postDelayed(findCopies, SETTLED_MS) // not for photos that are only swiped past
        background {
            if (ids[index] != id) return@background // already swiped on
            val d = PhotoDetails.load(context.contentResolver, id)
            val place = Places.short(context.applicationContext, id)
            post {
                if (ids[index] != id) return@post
                details = d
                heading.text = place ?: d?.date ?: ""
                sub.text = if (place == null || d == null) d?.time ?: "" else context.getString(R.string.date_and_time, d.date, d.clock)
            }
        }
    }

    private fun showCopies(found: List<ExactCopies.Copy>) {
        identical = found
        copies.text = resources.getQuantityString(R.plurals.copies, found.size - 1, found.size - 1)
        copies.visibility = if (chrome) View.VISIBLE else View.INVISIBLE
        if (!chrome || spring?.isRunning == true || pull > 0f) return // these set how much of it shows
        copies.alpha = 0f
        copies.animate().alpha(1f).setDuration(150).withEndAction(null).start()
    }

    private fun toggleFavourite() {
        val id = ids[index]
        val on = id !in shell.favourites
        shell.favourites.set(id, on)
        showFavourite(on)
        heart.scaleX = 0.7f; heart.scaleY = 0.7f
        heart.springTo(DynamicAnimation.SCALE_X, 1f)
        heart.springTo(DynamicAnimation.SCALE_Y, 1f)
    }

    private fun showFavourite(on: Boolean) {
        heart.setImageResource(if (on) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        (heart.parent as View).isSelected = on // read out as "selected"
    }

    /** Leaves out what went to the trash and moves on to the next photo; a [restored] one is shown again. */
    override fun onTrashChanged(restored: Long?) {
        if (closed) return
        val now = ids.getOrNull(index)
        if (inTrash) restored?.let { gone += it }
        ids = all.filterNot { if (inTrash) it in gone else shell.isTrashed(it) }.toLongArray()
        if (ids.isEmpty()) { shell.close(this); return }
        val target = listOfNotNull(restored?.takeUnless { inTrash }, now).map { ids.indexOf(it) }.firstOrNull { it >= 0 } ?: -1
        index = if (target >= 0) target else index.coerceAtMost(ids.size - 1)
        pager.adapter?.notifyDataSetChanged()
        strip.adapter?.notifyDataSetChanged()
        pager.scrollToPosition(index)
        setIndex(index)
        centreStrip()
    }

    // ---------------------------------------------------------------- the menu

    private fun openMenu(button: View) {
        val id = ids[index]
        val photo = id !in Videos
        fun item(icon: Int, name: Int, bind: (LinearLayout) -> Unit = {}, run: () -> Unit) = MenuItem(icon, context.getString(name), bind = bind, run = run)
        shell.push(GlassMenu(shell, button, listOfNotNull(
            item(R.drawable.ic_open, R.string.open_with) { shell.actions.send(Intent.ACTION_VIEW, id, R.string.open_with) },
            item(R.drawable.ic_shield, R.string.privacy_check, bind = ::markPrivacy) { privacyCheck() },
            item(R.drawable.ic_location_off, R.string.share_private) { cleanCopy(id, share = true) },
            item(R.drawable.ic_wallpaper, R.string.wallpaper, run = ::wallpaper).takeIf { photo },
            item(R.drawable.ic_print, R.string.print, run = ::print).takeIf { photo },
        ) + null + pinned().mapNotNull(shell.actions::app).map { app -> MenuItem(0, app.name, picture = app.icon) { shell.actions.openIn(app.key, id) } } +
            item(R.drawable.ic_pin, R.string.pin_an_app, run = ::pickApps), night = true))
    }

    /** Back from a menu or a sheet: a playing video hides the controls again. */
    override fun onShown() { if (!closed && chrome && video.isPlaying) hideSoon(NEXT_HIDE_MS) }

    private fun wallpaper() = shell.actions.send(Intent.ACTION_ATTACH_DATA, ids[index], R.string.wallpaper)

    private fun print() = try {
        PrintHelper(context).apply { scaleMode = PrintHelper.SCALE_MODE_FIT }.printBitmap(details?.name ?: "", photoUri(ids[index]))
    } catch (_: Exception) { shell.toast(R.string.no_app) }

    /** Colours the button when something serious is in the file. Only with the location right already given. */
    private fun markPrivacy(button: LinearLayout) {
        val id = ids[index]
        val name = details?.name ?: ""
        val app = context.applicationContext
        if (app.checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        background {
            val n = PrivacyCheck.run(app.contentResolver, id, name).orEmpty().count { it.kind.serious }
            if (n > 0) post {
                val warn = RED // on dark glass in both themes
                (button.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(warn)
                (button.getChildAt(1) as TextView).apply { text = resources.getQuantityString(R.plurals.privacy_warnings, n, n); setTextColor(warn); button.contentDescription = text }
            }
        }
    }

    /** What the file gives away, the serious things first. */
    private fun privacyCheck() = shell.actions.withLocationPermission {
        val id = ids[index]
        val name = details?.name ?: ""
        shell.push(Sheet(shell, context.getString(R.string.privacy_check)) { _ ->
            val list = context.column { addView(context.secondary(context.getString(R.string.checking), 15)) }
            addView(list, lp(MATCH, WRAP, start = 20, end = 20))
            background {
                val issues = PrivacyCheck.run(context.contentResolver, id, name)
                post { list.removeAllViews(); fillPrivacy(list, issues, id) }
            }
        })
    }

    private fun fillPrivacy(list: LinearLayout, issues: List<PrivacyCheck.Issue>?, id: Long) = list.run {
        val serious = issues.orEmpty().count { it.kind.serious }
        addView(context.label(when {
            issues == null -> context.getString(R.string.privacy_failed)
            serious > 0 -> resources.getQuantityString(R.plurals.privacy_serious, serious, serious)
            issues.isNotEmpty() -> context.getString(R.string.privacy_minor)
            else -> context.getString(R.string.privacy_clean)
        }, 15, context.getColor(if (serious > 0) R.color.delete else R.color.text), bold = true), lp(MATCH, WRAP, bottom = 4))
        issues.orEmpty().forEach { issue ->
            val (icon, title, why) = when (issue.kind) {
                PrivacyCheck.Kind.LOCATION -> Triple(R.drawable.ic_places, R.string.p_location, R.string.p_location_why)
                PrivacyCheck.Kind.OWNER -> Triple(R.drawable.ic_people, R.string.p_owner, R.string.p_owner_why)
                PrivacyCheck.Kind.SERIAL -> Triple(R.drawable.ic_device, R.string.p_serial, R.string.p_serial_why)
                PrivacyCheck.Kind.HIDDEN_VIDEO -> Triple(R.drawable.ic_video, R.string.p_video, R.string.p_video_why)
                PrivacyCheck.Kind.THUMBNAIL -> Triple(R.drawable.ic_library, R.string.p_thumbnail, R.string.p_thumbnail_why)
                PrivacyCheck.Kind.TIME -> Triple(R.drawable.ic_calendar, R.string.p_time, R.string.p_time_why)
                PrivacyCheck.Kind.DEVICE -> Triple(R.drawable.ic_device, R.string.p_device, R.string.p_device_why)
                PrivacyCheck.Kind.SOFTWARE -> Triple(R.drawable.ic_edit, R.string.p_software, R.string.p_software_why)
                PrivacyCheck.Kind.NOTES -> Triple(R.drawable.ic_type, R.string.p_notes, R.string.p_notes_why)
                PrivacyCheck.Kind.FILE_NAME -> Triple(R.drawable.ic_info, R.string.p_name, R.string.p_name_why)
            }
            addView(context.row {
                gravity = Gravity.TOP
                addView(context.icon(icon, context.getColor(if (issue.kind.serious) R.color.delete else R.color.text_secondary)), lp(24, 24, end = 16))
                addView(context.column {
                    addView(context.label(context.getString(title), 15, bold = true))
                    addView(context.label(issue.detail, 14).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
                    addView(context.secondary(context.getString(why)))
                    if (issue.kind == PrivacyCheck.Kind.LOCATION && id !in Videos && !inTrash) addView(context.button(context.getString(R.string.remove_location), primary = false) { shell.pop(); removeLocation(id) }, lp(WRAP, WRAP, top = 8))
                }, lp(0, WRAP, 1f))
            }, lp(MATCH, WRAP, top = 14))
        }
        if (!issues.isNullOrEmpty() && !inTrash) {
            addView(context.sectionTitle(context.getString(R.string.clean_title)), lp(MATCH, WRAP, top = 20))
            addView(context.secondary(context.getString(R.string.clean_about)), lp(MATCH, WRAP, top = 2))
            addView(context.row {
                addView(context.button(context.getString(R.string.save_clean), primary = false) { shell.pop(); cleanCopy(id, share = false) }, lp(0, WRAP, 1f, end = 6))
                addView(context.button(context.getString(R.string.share_clean)) { shell.pop(); cleanCopy(id, share = true) }, lp(0, WRAP, 1f, start = 6))
            }, lp(MATCH, WRAP, top = 10))
        }
        addView(context.secondary(context.getString(R.string.privacy_limits), 12), lp(MATCH, WRAP, top = 18))
    }

    private fun cleanCopy(id: Long, share: Boolean) {
        shell.toast(R.string.making_copy)
        val app = context.applicationContext
        Thread { // its own: a long video must not hold up the viewer, or be cut off when it closes
            val copy = CleanCopy.make(app, id)
            val saved = copy != null && !share && AppFolder.save(app, copy.file, copy.mime) != null
            shell.post {
                when {
                    copy != null && share -> shell.actions.shareFile(copy.file, copy.mime, R.string.share_clean)
                    saved -> shell.toast(app.getString(R.string.saved_to, AppFolder.path(app)))
                    else -> shell.toast(R.string.copy_failed)
                }
            }
        }.start()
    }

    private fun removeLocation(id: Long) {
        val app = context.applicationContext
        shell.actions.withLocationPermission {
            background {
                val has = PhotoFiles.hasLocation(app.contentResolver, id)
                post {
                    if (has != true) shell.toast(if (has == null) R.string.location_failed else R.string.location_none)
                    else shell.actions.withWriteAccess(id) {
                        // Its own thread: closing the viewer must not interrupt a file being written.
                        Thread {
                            val ok = PhotoFiles.removeLocation(app, id)
                            shell.post { shell.toast(if (ok) R.string.location_removed else R.string.location_failed) }
                        }.start()
                    }
                }
            }
        }
    }

    private fun pinned() = shell.prefs.getString(PREF_PINNED, "")!!.split('\n').filter { it.isNotEmpty() }

    /** Pick up to [MAX_PINNED] apps; they then sit in the menu of every photo. */
    private fun pickApps() = shell.push(Sheet(shell, context.getString(R.string.pin_an_app)) { _ ->
        addView(context.secondary(context.getString(R.string.pin_about, MAX_PINNED)), lp(MATCH, WRAP, start = 20, end = 20, bottom = 8))
        val list = context.column {}
        addView(list, lp(MATCH, WRAP))
        Thread {
            val apps = shell.actions.apps()
            shell.post {
                apps.forEach { app ->
                    list.addView(context.row {
                        minimumHeight = dp(56)
                        setPadding(dp(20), dp(4), dp(20), dp(4))
                        background = context.ripple(null, 0)
                        addView(ImageView(context).apply { setImageDrawable(app.icon) }, lp(32, 32, end = 16))
                        addView(context.label(app.name, 16).singleLine(), lp(0, WRAP, 1f))
                        val check = context.icon(R.drawable.ic_check)
                        addView(check, lp(24, 24))
                        fun mark() { isSelected = app.key in pinned(); check.visibility = if (isSelected) View.VISIBLE else View.INVISIBLE }
                        mark()
                        asButton()
                        setOnClickListener {
                            val p = pinned()
                            if (app.key !in p && p.size >= MAX_PINNED) { shell.toast(R.string.pin_full); return@setOnClickListener }
                            shell.prefs.edit().putString(PREF_PINNED, (if (app.key in p) p - app.key else p + app.key).joinToString("\n")).apply()
                            mark()
                        }
                    })
                }
            }
        }.start()
    })

    private fun showVideo() = video.show(ids.getOrNull(index)?.takeIf { it in Videos })

    private fun toggleChrome() {
        if (spring?.isRunning == true) return
        chrome = !chrome
        video.setChrome(chrome)
        shell.setImmersive(!chrome)
        removeCallbacks(autoHide)
        if (chrome && video.isPlaying) hideSoon(NEXT_HIDE_MS)
        listOfNotNull(header, bottomBar, copies.takeIf { identical.isNotEmpty() }).forEach { v ->
            v.animate().cancel()
            if (chrome) v.visibility = View.VISIBLE
            v.animate().alpha(if (chrome) 1f else 0f).setDuration(150).withEndAction { if (!chrome) v.visibility = View.INVISIBLE }.start()
        }
    }

    private fun showDetails() {
        val d = details ?: return
        shell.push(Sheet(shell, context.getString(R.string.details)) { _ ->
            fun line(name: String, value: String) = addView(context.column {
                addView(context.secondary(name, 12))
                addView(context.label(value, 15))
            }, lp(MATCH, WRAP, start = 20, end = 20, top = 10))
            line(context.getString(R.string.date), context.getString(R.string.date_and_time, d.date, d.time))
            line(context.getString(R.string.file), d.name)
            line(context.getString(R.string.size), context.getString(R.string.size_and_pixels, d.size, d.pixels))
            line(context.getString(R.string.folder), d.folder)
            val place = context.label("", 15)
            val placeLine = context.column { addView(context.secondary(context.getString(R.string.place), 12)); addView(place) }.apply { visibility = View.GONE }
            addView(placeLine, lp(MATCH, WRAP, start = 20, end = 20, top = 10))
            val (app, id) = context.applicationContext to ids[index]
            Thread { Places.of(app, id)?.let { name -> placeLine.post { place.text = name; placeLine.visibility = View.VISIBLE } } }.start()
            showPeople(this, ids[index])
        })
    }

    /** Every face in this photo. Tap somebody for all their photos, or a face that belongs to nobody to say who it is. */
    private fun showPeople(sheet: LinearLayout, id: Long) {
        val found = Indexer.people.inPhoto(id)
        sheet.addView(context.secondary(context.getString(R.string.people), 12), sheet.lp(MATCH, WRAP, start = 20, end = 20, top = 10))
        if (found.isEmpty()) {
            sheet.addView(context.label(context.getString(R.string.nobody_found), 15), sheet.lp(MATCH, WRAP, start = 20, end = 20))
            return
        }
        sheet.addView(context.chipRow(found.map { p ->
            val unknown = p.person <= 0
            val name = if (unknown) context.getString(R.string.unknown_face) else p.name.ifEmpty { context.getString(R.string.unnamed) }
            context.column {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(context.getColor(R.color.surface))
                    clipCircle()
                    FaceCrops.into(this, p.face)
                }, lp(56, 56))
                addView(context.label(name, 13).apply { gravity = Gravity.CENTER }.singleLine(), lp(72, WRAP, top = 4))
                contentDescription = if (unknown) context.getString(R.string.unknown_face_about) else name
                asButton()
                setOnClickListener {
                    if (unknown) { whoIs(p.row); return@setOnClickListener }
                    val person = Indexer.people.people().firstOrNull { it.id == p.person } ?: return@setOnClickListener
                    shell.pop() // the sheet
                    shell.push(PersonScreen(shell, person) { shell.refreshPeople() })
                }
            }
        }, sideDp = 20), sheet.lp(MATCH, WRAP, top = 6))
    }

    /** The owner says whose face this is; the details open again and show it. */
    private fun whoIs(row: Long) {
        shell.pop() // the details
        shell.pickPerson(PeopleStore.NOBODY) { to ->
            val face = Indexer.people.face(row)
            if (face.isEmpty()) return@pickPerson
            Indexer.people.move(PeopleStore.NOBODY, face, to)
            shell.refreshPeople()
            shell.toast(R.string.moved)
            showDetails()
        }
    }

    override fun onInsets(top: Int, bottom: Int) {
        header.setPadding(0, top + dp(8), 0, dp(16))
        (copies.layoutParams as LayoutParams).topMargin = top + dp(64)
        bottomBar.setPadding(0, 0, 0, maxOf(bottom, dp(8)) + dp(8)) // as the dock
    }

    override fun onRemoved() {
        closed = true
        removeCallbacks(autoHide)
        removeCallbacks(findCopies)
        removeCallbacks(pointOut)
        shell.setImmersive(false)
        lastFrame = video.frame()
        video.stop()
        video.visibility = View.GONE
        pager.stopScroll()
        strip.stopScroll()
        worker.shutdownNow()
    }

    override fun onDetachedFromWindow() {
        spring?.cancel()
        hiddenTile?.alpha = 1f
        super.onDetachedFromWindow()
    }

    // ----------------------------------------------------------------

    private class Holder(val image: ImageView) : RecyclerView.ViewHolder(image)

    private inner class Pages : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = ids.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(ZoomImageView(context).apply {
            layoutParams = RecyclerView.LayoutParams(MATCH, MATCH)
        })
        override fun onBindViewHolder(h: Holder, position: Int) {
            val id = ids[position]
            h.image.contentDescription = context.getString(R.string.photo_of, position + 1, ids.size)
            h.image.tag = id
            val image = h.image as ZoomImageView
            image.show(shell.loader.cachedAnySize(id))
            image.onMoved = { z, x, y -> if (image.tag == ids.getOrNull(index)) video.follow(z, x, y) }
            fun load(sharp: Boolean) = background {
                if (image.tag != id) return@background
                val bmp = decode(id, sharp) ?: return@background
                post { if (image.tag == id) image.sharpen(bmp) }
            }
            load(sharp = false)
            image.onZoomStart = { if (id !in Videos) load(sharp = true) }
        }
        override fun onViewRecycled(h: Holder) { h.image.tag = null; h.image.setImageDrawable(null) }
    }

    /** The photo at screen size, or [sharp]: for zooming, as large as 12 megapixels. */
    private fun decode(id: Long, sharp: Boolean): Bitmap? = try {
        val uri = photoUri(id)
        val m = resources.displayMetrics
        if (id in Videos) context.contentResolver.loadThumbnail(uri, Size(m.widthPixels, m.widthPixels), null)
        else ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { dec, info, _ ->
            val f = if (sharp) sqrt(info.size.width.toFloat() * info.size.height / 12_000_000f)
            else max(info.size.width / m.widthPixels.toFloat(), info.size.height / m.heightPixels.toFloat())
            if (f > 1f) dec.setTargetSize((info.size.width / f).toInt().coerceAtLeast(1), (info.size.height / f).toInt().coerceAtLeast(1))
        }
    } catch (_: Exception) { null }

    private inner class Thumbs : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = ids.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = RecyclerView.LayoutParams(thumb - 2 * dp(1), MATCH).apply { setMargins(dp(1), dp(STRIP_DP * 0.1f), dp(1), dp(STRIP_DP * 0.1f)) } // room to grow in the centre
            clipRound(5)
        })
        override fun onBindViewHolder(h: Holder, position: Int) {
            shell.loader.into(h.image, ids[position], thumb)
            h.image.setOnClickListener { pager.scrollToPosition(position); setIndex(position); centreStrip() }
        }
    }
}

/** Finds the grid tile the viewer can grow out of. */
fun interface TileSource {
    fun tile(id: Long): View?

    /** The same, but scrolls to the photo first when it is not on screen. */
    fun reveal(id: Long): View? = tile(id)
}

private const val STIFFNESS = 380f
private const val STRIP_DP = 56
private const val RED = 0xFFFF6B5E.toInt()
private const val FIRST_HIDE_MS = 1500L
private const val NEXT_HIDE_MS = 2500L
private const val SETTLED_MS = 250L
private const val POINT_OUT_MS = 400L
private const val PREF_PINNED = "pinned_apps"
private const val MAX_PINNED = 4

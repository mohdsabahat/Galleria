package dev.sabahat.photos.ui.viewer

import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.provider.MediaStore
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.PhotoDetails
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.grid.HeaderOverlay
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

/**
 * Photo viewer, always black. Works: swiping, the thumbnail strip, tap to hide the controls, swipe up for details,
 * swipe down to close. Design only: every action, copies, and (M2.1) zoom and the photo growing from its tile.
 */
class ViewerScreen(private val shell: AppShell, private val ids: LongArray, private var index: Int) : Screen(shell.context) {
    override val darkTop = true
    private val worker = Executors.newSingleThreadExecutor()
    private val pager = RecyclerView(context)
    private val strip = RecyclerView(context)
    private val header = HeaderOverlay(context, "", onPhotos = true, onBack = { shell.pop() })
    private val bottomBar = context.column { setBackgroundColor(0xCC000000.toInt()); isClickable = true }
    private val copies = context.label("2 copies · sample", 13, Color.WHITE, bold = true)
    private var details: PhotoDetails? = null
    private var chrome = true
    private var favourite = false
    private val heart: ImageView
    private val thumb = dp(46)

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapUp(e: MotionEvent): Boolean { toggleChrome(); return true }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (abs(vy) < 1.5f * abs(vx) || abs(vy) < dp(400)) return false
            if (vy > 0) shell.pop() else showDetails()
            return true
        }
    })

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        pager.apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = Pages()
            itemAnimator = null
            overScrollMode = OVER_SCROLL_NEVER
            PagerSnapHelper().attachToRecyclerView(this)
            addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
                override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean { gestures.onTouchEvent(e); return false }
            })
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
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
        addView(pager, LayoutParams(MATCH, MATCH))

        copies.apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            background = android.graphics.drawable.InsetDrawable(context.ripple(context.rounded(0xB3161616.toInt(), 16), 16), 0, dp(8), 0, dp(8))
            setPadding(dp(14), 0, dp(14), 0)
            asButton()
            setOnClickListener { shell.push(CopiesScreen(shell, ids[index])) }
        }
        header.addAction(R.drawable.ic_info, "Details") { showDetails() }

        header.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xE6000000.toInt(), 0xCC000000.toInt(), 0),
        ) // darker than over the grid: the date must stay readable on any photo
        bottomBar.addView(FrameLayout(context).apply {
            addView(strip, LayoutParams(MATCH, MATCH))
            addView(View(context).apply { background = context.rounded(0, 2, Color.WHITE) }, LayoutParams(thumb, MATCH, Gravity.CENTER)) // current photo
        }, bottomBar.lp(MATCH, 58, top = 8))
        fun action(icon: Int, name: String, color: Int = Color.WHITE, onClick: () -> Unit) = context.column {
            gravity = Gravity.CENTER
            minimumHeight = dp(60)
            background = context.ripple(null, 16)
            addView(context.icon(icon, color), lp(24, 24))
            addView(context.label(name, 11, color).singleLine(), lp(WRAP, WRAP, top = 4))
            contentDescription = name
            asButton()
            setOnClickListener { onClick() }
        }
        val fav = action(R.drawable.ic_heart, "Favourite") { toggleFavourite() }
        heart = fav.getChildAt(0) as ImageView
        bottomBar.addView(context.row {
            listOf(
                action(R.drawable.ic_share, "Share") { shell.notBuilt() },
                fav,
                action(R.drawable.ic_edit, "Edit in") { shell.notBuilt() },
                action(R.drawable.ic_open, "Open with") { shell.notBuilt() },
                action(R.drawable.ic_delete, "Delete", 0xFFFF6B5E.toInt()) { shell.notBuilt() },
            ).forEach { addView(it, lp(0, WRAP, 1f)) }
        }, bottomBar.lp(MATCH, WRAP, start = 4, end = 4, top = 4))
        addView(bottomBar, LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        addView(header, LayoutParams(MATCH, WRAP))
        addView(copies, LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        pager.scrollToPosition(index)
        setIndex(index)
        strip.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
            if (r - l != or - ol) strip.post { // half the width on both sides, so every photo can be in the centre
                strip.setPadding((strip.width - thumb) / 2, 0, (strip.width - thumb) / 2, 0)
                centreStrip()
            }
        }
    }

    private fun centred(rv: RecyclerView): Int? =
        rv.findChildViewUnder(rv.width / 2f, rv.height / 2f)?.let { rv.getChildAdapterPosition(it) }?.takeIf { it >= 0 }

    private fun centreStrip() {
        (strip.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(index, 0)
    }

    private fun setIndex(i: Int) {
        index = i
        favourite = false
        heart.setImageResource(R.drawable.ic_heart)
        val id = ids[i]
        worker.execute {
            if (ids[index] != id) return@execute // already swiped on
            val d = PhotoDetails.load(context.contentResolver, id)
            post {
                if (ids[index] != id) return@post
                details = d
                header.setTitle(d?.date ?: "")
                header.setSubtitle(d?.time ?: "")
            }
        }
    }

    private fun toggleFavourite() {
        favourite = !favourite
        heart.setImageResource(if (favourite) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        shell.notBuilt()
    }

    private fun toggleChrome() {
        chrome = !chrome
        listOf(header, bottomBar, copies).forEach { v ->
            v.animate().cancel()
            if (chrome) v.visibility = View.VISIBLE
            v.animate().alpha(if (chrome) 1f else 0f).setDuration(150).withEndAction { if (!chrome) v.visibility = View.INVISIBLE }.start()
        }
    }

    private fun showDetails() {
        val d = details ?: return
        shell.push(Sheet(shell, "Details") { _ ->
            fun line(name: String, value: String) = addView(context.column {
                addView(context.secondary(name, 12))
                addView(context.label(value, 15))
            }, lp(MATCH, WRAP, start = 20, end = 20, top = 10))
            line("Date", "${d.date}, ${d.time}")
            line("File", d.name)
            line("Size", "${d.size} · ${d.pixels}")
            line("Folder", d.folder)
            line("Place", "Comes with Places")
            line("People", "Comes with People")
            addView(View(context).apply { setBackgroundColor(context.getColor(R.color.dock_outline)) }, lp(MATCH, 1, top = 16, bottom = 4))
            listOf("Set as wallpaper", "Print", "Remove location", "Pin an app").forEach { name ->
                addView(context.label(name, 16).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = dp(52)
                    setPadding(dp(20), 0, dp(20), 0)
                    background = context.ripple(null, 0)
                    asButton()
                    setOnClickListener { shell.notBuilt() }
                }, lp(MATCH, WRAP))
            }
        })
    }

    override fun onInsets(top: Int, bottom: Int) {
        header.setTopInset(top)
        (copies.layoutParams as LayoutParams).topMargin = top + dp(64)
        bottomBar.setPadding(0, 0, 0, bottom + dp(4))
    }

    override fun onRemoved() { worker.shutdownNow() }

    // ----------------------------------------------------------------

    private class Holder(val image: ImageView) : RecyclerView.ViewHolder(image)

    private inner class Pages : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = ids.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = RecyclerView.LayoutParams(MATCH, MATCH)
        })
        override fun onBindViewHolder(h: Holder, position: Int) {
            val id = ids[position]
            h.image.contentDescription = "Photo ${position + 1} of ${ids.size}"
            h.image.tag = id
            h.image.setImageBitmap(shell.loader.cachedAnySize(id))
            worker.execute {
                if (h.image.tag != id) return@execute
                val bmp = decode(id) ?: return@execute
                post { if (h.image.tag == id) h.image.setImageBitmap(bmp) }
            }
        }
        override fun onViewRecycled(h: Holder) { h.image.tag = null; h.image.setImageDrawable(null) }
    }

    /** The photo at screen size. */
    private fun decode(id: Long): Bitmap? = try {
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        val m = resources.displayMetrics
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { dec, info, _ ->
            val f = max(info.size.width / m.widthPixels.toFloat(), info.size.height / m.heightPixels.toFloat())
            if (f > 1f) dec.setTargetSize((info.size.width / f).toInt().coerceAtLeast(1), (info.size.height / f).toInt().coerceAtLeast(1))
        }
    } catch (_: Exception) { null }

    private inner class Thumbs : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = ids.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = RecyclerView.LayoutParams(thumb, MATCH)
            setPadding(dp(1), 0, dp(1), 0)
        })
        override fun onBindViewHolder(h: Holder, position: Int) {
            shell.loader.into(h.image, ids[position], thumb)
            h.image.setOnClickListener { pager.scrollToPosition(position); setIndex(position); centreStrip() }
        }
    }
}

/** Identical files: thumbnail and location of each. Tapping one opens it; closing it comes back here. */
class CopiesScreen(shell: AppShell, id: Long) : PageScreen(shell, "Exact copies", "Sample data") {
    init {
        val folders = listOf("DCIM/Camera/", "Pictures/WhatsApp Images/")
        var keep = 0
        val marks = ArrayList<TextView>()
        fun refresh() = marks.forEachIndexed { i, m -> m.setChipSelected(i == keep); m.text = if (i == keep) "Keep" else "Delete" }
        folders.forEachIndexed { i, folder ->
            add(context.row {
                minimumHeight = dp(88)
                background = context.ripple(null, 12)
                addView(ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    clipRound(12)
                    shell.loader.into(this, id, dp(72))
                }, lp(72, 72))
                addView(context.column {
                    addView(context.label(folder, 15))
                    addView(context.secondary("Tap to view"))
                }, lp(0, WRAP, 1f, start = 14, end = 8))
                addView(context.chip("") { keep = i; refresh() }.also { marks += it })
                contentDescription = "Copy in $folder"
                asButton()
                setOnClickListener { shell.openViewer(longArrayOf(id), 0) }
            }, top = if (i == 0) 8 else 4)
        }
        refresh()
        add(context.button("Keep one, delete the rest", primary = false) { shell.notBuilt() }.apply { setTextColor(context.getColor(R.color.delete)) }, top = 20)
        add(context.secondary("Deleted copies go to Android's trash. Android asks you to confirm first."), top = 10)
    }
}

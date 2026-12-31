package dev.sabahat.photos.ui

import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.FaceRef
import dev.sabahat.photos.data.Videos
import dev.sabahat.photos.ui.dock.DockView
import dev.sabahat.photos.ui.grid.HeaderOverlay
import dev.sabahat.photos.ui.grid.PhotoGridAdapter
import dev.sabahat.photos.ui.settings.SettingsScreen

/** Pushed grid of some photos: an album, a person, a place. Hold to select. [chips] is an optional row under the header. */
open class PhotoListScreen(protected val shell: AppShell, title: String, subtitle: String, ids: LongArray) : Screen(shell.context) {
    protected val header = HeaderOverlay(context, title, onPhotos = false, onBack = { shell.pop() }).apply { setSubtitle(subtitle) }
    protected val rv = photoGrid(shell)
    private val stage = GlassStage(context).apply { addView(rv, LayoutParams(MATCH, MATCH)) }
    protected var shown = ids
        private set
    protected val selection = Selection(rv, { (rv.adapter as PhotoGridAdapter).idAt(it) }) { onSelection() }
    private val bar by lazy { SelectionBar(shell, header, selection, stage) { shown }.also { addView(it, it.params(insetBottom)) } }
    protected var insetBottom = 0
        private set
    protected var chips: View? = null
        set(value) { field = value; value?.let { addView(it, LayoutParams(MATCH, WRAP)) } }

    /** For a person: tiles show this face in place of the photo. */
    protected var tileFace: ((Long) -> FaceRef?)? = null

    /** For a person: the face the viewer points out. */
    protected var outline: ((Long) -> FaceRef?)? = null

    /** A few words on each tile, such as its size. */
    protected var tileNote: ((Long) -> String)? = null

    init {
        setBackgroundColor(context.getColor(R.color.background))
        isClickable = true
        addView(stage, LayoutParams(MATCH, MATCH))
        addView(header, LayoutParams(MATCH, WRAP))
        show(ids)
        header.addAction(R.drawable.ic_settings, context.getString(R.string.settings)) { shell.push(SettingsScreen(shell)) }
    }

    protected fun show(ids: LongArray) {
        shown = ids
        rv.showPhotos(shell, ids, selection::tap, tileFace, outline, tileNote)
        if (selection.active) selection.mark(rv)
    }

    /** The choice changed: tiles, actions and room for them. */
    protected open fun onSelection() {
        selection.mark(rv)
        bar.update()
        makeRoom(DockView.HEIGHT_DP + 16)
    }

    /** Space at the end of the grid for [barDp] of controls, only while choosing. */
    protected fun makeRoom(barDp: Int) = rv.setPadding(0, rv.paddingTop, 0, insetBottom + if (selection.active) dp(barDp) else 0)

    override fun onBack() = selection.clear()

    override fun onTrashChanged(restored: Long?) {
        val place = rv.layoutManager?.onSaveInstanceState()
        selection.keepOnly { !shell.isTrashed(it) }
        show(shown)
        rv.layoutManager?.onRestoreInstanceState(place)
    }

    override fun onInsets(top: Int, bottom: Int) {
        insetBottom = bottom
        if (selection.active) onSelection()
        header.setTopInset(top, if (chips != null) dp(64) else 0) // one gradient behind heading and chips
        val headerBottom = top + dp(HeaderOverlay.CONTENT_DP)
        chips?.let {
            (it.layoutParams as LayoutParams).topMargin = headerBottom
            it.requestLayout()
        }
        rv.setPadding(0, headerBottom + if (chips != null) dp(52) else 0, 0, maxOf(bottom, if (selection.active) rv.paddingBottom else 0))
        rv.scrollToPosition(0)
    }
}

private const val PRELOAD_ROWS = 6

/** The plain 3-column (more on wide screens) photo grid used outside the library. */
fun photoGrid(shell: AppShell): RecyclerView {
    val c = shell.context
    val span = (c.resources.configuration.screenWidthDp / 140).coerceIn(3, 8)
    val gap = c.dp(1.5)
    return RecyclerView(c).apply {
        layoutManager = GridLayoutManager(c, span)
        clipToPadding = false
        itemAnimator = null
        setHasFixedSize(true)
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) { // dy is 0 after the first layout
                val lm = rv.layoutManager as GridLayoutManager
                val first = lm.findFirstVisibleItemPosition()
                val last = lm.findLastVisibleItemPosition()
                if (first < 0) return
                val window = span * PRELOAD_ROWS
                (rv.adapter as? PhotoGridAdapter)?.preload(c, if (dy >= 0) (last + 1)..(last + window) else (first - window) until first)
            }
        })
        addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(out: Rect, v: View, p: RecyclerView, s: RecyclerView.State) {
                val col = p.getChildAdapterPosition(v) % span
                out.set(col * gap / span, 0, gap - (col + 1) * gap / span, gap)
            }
        })
    }
}

fun RecyclerView.showPhotos(
    shell: AppShell, all: LongArray, tap: (Long) -> Boolean = { false },
    tileFace: ((Long) -> FaceRef?)? = null, outline: ((Long) -> FaceRef?)? = null, note: ((Long) -> String)? = null,
) {
    val ids = all.filterNot(shell::isTrashed).toLongArray()
    lateinit var photos: PhotoGridAdapter
    photos = PhotoGridAdapter(ids, shell.loader, context.getColor(R.color.surface)) { if (!tap(ids[it])) shell.openViewer(ids, it, photos.tiles(this), outline = outline) }
    photos.pictureSize = resources.displayMetrics.widthPixels / (layoutManager as GridLayoutManager).spanCount
    photos.face = tileFace
    photos.note = note
    if (note != null) photos.describe = { context.getString(R.string.name_and_count, context.getString(if (ids[it] in Videos) R.string.video_number else R.string.photo_number, it + 1), note(ids[it])) }
    adapter = photos
}

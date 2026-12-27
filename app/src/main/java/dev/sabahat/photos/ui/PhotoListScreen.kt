package dev.sabahat.photos.ui

import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.FaceRef
import dev.sabahat.photos.ui.grid.HeaderOverlay
import dev.sabahat.photos.ui.grid.PhotoGridAdapter
import dev.sabahat.photos.ui.settings.SettingsScreen

/** Pushed grid of some photos: a person, a place. [chips] is an optional row under the header. */
open class PhotoListScreen(protected val shell: AppShell, title: String, subtitle: String, ids: LongArray) : Screen(shell.context) {
    protected val header = HeaderOverlay(context, title, onPhotos = false, onBack = { shell.pop() }).apply { setSubtitle(subtitle) }
    protected val rv = photoGrid(shell)
    protected var shown = ids
        private set
    protected var chips: View? = null
        set(value) { field = value; value?.let { addView(it, LayoutParams(MATCH, WRAP)) } }

    /** For a person: tiles show this face in place of the photo. */
    protected var tileFace: ((Long) -> FaceRef?)? = null

    /** For a person: the face the viewer points out. */
    protected var outline: ((Long) -> FaceRef?)? = null

    init {
        setBackgroundColor(context.getColor(R.color.background))
        isClickable = true
        addView(rv, LayoutParams(MATCH, MATCH))
        addView(header, LayoutParams(MATCH, WRAP))
        show(ids)
        header.addAction(R.drawable.ic_settings, context.getString(R.string.settings)) { shell.push(SettingsScreen(shell)) }
    }

    protected fun show(ids: LongArray) { shown = ids; rv.showPhotos(shell, ids, ::tap, tileFace, outline) }

    /** True when the tap was used here, so the photo does not open. */
    protected open fun tap(id: Long) = false

    override fun onTrashChanged(restored: Long?) {
        val place = rv.layoutManager?.onSaveInstanceState()
        show(shown)
        rv.layoutManager?.onRestoreInstanceState(place)
    }

    override fun onInsets(top: Int, bottom: Int) {
        header.setTopInset(top, if (chips != null) dp(64) else 0) // one gradient behind heading and chips
        val headerBottom = top + dp(HeaderOverlay.CONTENT_DP)
        chips?.let {
            (it.layoutParams as LayoutParams).topMargin = headerBottom
            it.requestLayout()
        }
        rv.setPadding(0, headerBottom + if (chips != null) dp(52) else 0, 0, bottom)
        rv.scrollToPosition(0)
    }
}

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
    tileFace: ((Long) -> FaceRef?)? = null, outline: ((Long) -> FaceRef?)? = null,
) {
    val ids = all.filterNot(shell::isTrashed).toLongArray()
    lateinit var photos: PhotoGridAdapter
    photos = PhotoGridAdapter(ids, shell.loader, context.getColor(R.color.surface)) { if (!tap(ids[it])) shell.openViewer(ids, it, photos.tiles(this), outline = outline) }
    photos.face = tileFace
    adapter = photos
}

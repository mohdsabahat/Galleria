package dev.sabahat.photos.ui.people

import android.view.Gravity
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.data.PeopleStore
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.grid.HeaderOverlay
import dev.sabahat.photos.ui.grid.PhotoGridAdapter

/** Every face that belongs to nobody. Tap one for its photo; hold to choose several and say who they are. */
class UnknownScreen(private val shell: AppShell, private val onChanged: () -> Unit) : Screen(shell.context) {
    private val header = HeaderOverlay(context, context.getString(R.string.unknown_faces), onPhotos = false, onBack = { shell.pop() })
    private val rv = photoGrid(shell)
    private var faces = emptyMap<Long, PeopleStore.Seen>()
    private val selection = Selection(rv, { (rv.adapter as? PhotoGridAdapter)?.idAt(it) }) { onSelection() }
    private val bar = context.column {
        isClickable = true
        visibility = View.GONE
        setBackgroundColor(context.getColor(R.color.background))
        addView(context.button(context.getString(R.string.move_to)) { shell.pickPerson(PeopleStore.NOBODY, ::move) }, lp(MATCH, WRAP))
    }
    private val nothing = context.secondary(context.getString(R.string.no_unknown_faces), 15).apply { gravity = Gravity.CENTER; visibility = View.GONE }
    private var insetBottom = 0

    init {
        setBackgroundColor(context.getColor(R.color.background))
        isClickable = true
        addView(rv, LayoutParams(MATCH, MATCH))
        addView(nothing, LayoutParams(MATCH, WRAP, Gravity.CENTER))
        addView(header, LayoutParams(MATCH, WRAP))
        addView(bar, LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        load()
    }

    /** Somebody may have got a name in the viewer meanwhile. */
    override fun onShown() = load()
    override fun onTrashChanged(restored: Long?) = load()
    override fun onBack() = selection.clear()

    private fun load() = PeopleScreen.reader.execute {
        val found = Indexer.people.unknown()
        post { show(found) }
    }

    private fun show(found: List<PeopleStore.Seen>) {
        val next = found.associateBy { it.row + OFFSET }
        if (rv.adapter != null && next.keys == faces.keys) return
        faces = next
        val ids = next.keys.toLongArray()
        val place = rv.layoutManager?.onSaveInstanceState()
        rv.adapter = PhotoGridAdapter(ids, shell.loader, context.getColor(R.color.surface)) { if (!selection.tap(ids[it])) open(ids[it]) }.apply {
            pictureSize = resources.displayMetrics.widthPixels / (rv.layoutManager as GridLayoutManager).spanCount
            face = { faces[it]?.face }
            describe = { context.getString(R.string.unknown_number, it + 1) }
        }
        rv.layoutManager?.onRestoreInstanceState(place)
        nothing.visibility = if (ids.isEmpty()) View.VISIBLE else View.GONE
        header.setSubtitle(if (ids.isEmpty()) "" else resources.getQuantityString(R.plurals.face_count, ids.size, ids.size))
        selection.keepOnly { it in next }
        if (selection.active) selection.mark(rv)
    }

    private fun open(id: Long) {
        val face = faces.getValue(id).face
        val photos = faces.values.map { it.face.photo }.distinct().toLongArray()
        val first = faces.values.associateBy({ it.face.photo }, { it.face })
        shell.openViewer(photos, photos.indexOf(face.photo), outline = { if (it == face.photo) face else first[it] })
    }

    private fun onSelection() {
        if (rv.adapter == null) return
        selection.mark(rv)
        bar.visibility = if (selection.active) View.VISIBLE else View.GONE
        rv.setPadding(0, rv.paddingTop, 0, insetBottom + if (selection.active) dp(76) else 0)
        header.choose(if (selection.active) context.getString(R.string.selected_count, selection.size) else null) { selection.clear() }
    }

    private fun move(to: Int) {
        val moving = selection.ids.mapNotNull { faces[it] }
        selection.clear()
        PeopleScreen.reader.execute {
            Indexer.people.move(PeopleStore.NOBODY, moving, to)
            post { shell.toast(R.string.moved); load(); onChanged() }
        }
    }

    override fun onInsets(top: Int, bottom: Int) {
        insetBottom = bottom
        header.setTopInset(top)
        bar.setPadding(dp(16), dp(12), dp(16), bottom + dp(12))
        rv.setPadding(0, top + dp(HeaderOverlay.CONTENT_DP), 0, bottom + if (selection.active) dp(76) else 0)
    }

    private companion object {
        /** Tiles are numbered by face; this keeps the numbers apart from those of photos and videos. */
        const val OFFSET = 1L shl 40
    }
}

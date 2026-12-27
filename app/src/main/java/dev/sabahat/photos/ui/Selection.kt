package dev.sabahat.photos.ui

import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.CleanCopy
import dev.sabahat.photos.data.PhotoFiles
import dev.sabahat.photos.ui.dock.DockView
import dev.sabahat.photos.ui.grid.HeaderOverlay
import dev.sabahat.photos.ui.grid.PhotoGridAdapter

/**
 * The photos chosen in one grid: hold one and glide over more, then tap to add or leave out. Kept by photo, not by
 * place, so the list may change meanwhile. [changed] runs after every change.
 */
class Selection(rv: RecyclerView, private val idAt: (Int) -> Long?, private val changed: () -> Unit) {
    private val chosen = LinkedHashSet<Long>()
    private var before = emptySet<Long>()
    private var adding = true

    val ids: Set<Long> get() = chosen
    val size get() = chosen.size
    val active get() = chosen.isNotEmpty()

    init {
        rv.addOnItemTouchListener(DragSelect(rv, { p ->
            before = chosen.toSet()
            adding = idAt(p) !in before
            take(p..p)
        }, ::take))
    }

    private fun take(range: IntRange) {
        chosen.clear()
        chosen += before
        range.forEach { p -> idAt(p)?.let { if (adding) chosen += it else chosen -= it } }
        changed()
    }

    /** True when the tap was used here. */
    fun tap(id: Long): Boolean {
        if (!active) return false
        if (!chosen.remove(id)) chosen += id
        changed()
        return true
    }

    fun add(ids: Collection<Long>) { chosen += ids; changed() }

    /** Photos that are gone cannot stay chosen. */
    fun keepOnly(present: (Long) -> Boolean) { if (chosen.retainAll { present(it) }) changed() }

    /** True when there was something to clear. */
    fun clear(): Boolean {
        if (!active) return false
        chosen.clear()
        changed()
        return true
    }

    fun mark(rv: RecyclerView) = (rv.adapter as PhotoGridAdapter).mark(rv, if (active) ({ id -> if (id in chosen) 2 else 1 }) else null)
}

/**
 * What can be done with the chosen photos: Share, Favourite, Delete, More. Floats where the dock is, in its shape.
 * It also keeps the count and the total size in [header]. [all]: every photo of the grid it belongs to.
 */
class SelectionBar(private val shell: AppShell, private val header: HeaderOverlay, private val selection: Selection, private val all: () -> LongArray) : FrameLayout(shell.context) {
    private lateinit var favourite: android.widget.LinearLayout
    private var sizes: Map<Long, Long>? = null // read again each time choosing starts

    init {
        visibility = View.GONE
        isClickable = true
        background = context.rounded(context.getColor(R.color.dock), DockView.HEIGHT_DP / 2, context.getColor(R.color.dock_outline))
        elevation = dp(6).toFloat()
        addView(context.row {
            setPadding(dp(12), 0, dp(12), 0)
            fun action(icon: Int, name: Int, color: Int = context.getColor(R.color.text), run: () -> Unit) =
                context.iconAction(icon, context.getString(name), color, run).also { addView(it, lp(0, MATCH, 1f)) }
            action(R.drawable.ic_share, R.string.share) { share() }
            favourite = action(R.drawable.ic_heart, R.string.favourite) { favourite() }
            action(R.drawable.ic_delete, R.string.delete, context.getColor(R.color.delete)) { delete() }
            action(R.drawable.ic_more, R.string.more) { more() }
        }, LayoutParams(MATCH, MATCH))
    }

    /** Where it goes, given how much the system bar covers at the bottom. */
    fun params(insetBottom: Int) = LayoutParams(minOf(resources.displayMetrics.widthPixels - dp(32), dp(360)), dp(DockView.HEIGHT_DP), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        .apply { bottomMargin = maxOf(insetBottom, dp(8)) + dp(8) }

    /** Call after every change of the selection. */
    fun update() {
        val on = selection.active
        if (on != (visibility == View.VISIBLE)) {
            visibility = if (on) View.VISIBLE else View.GONE
            if (on) loadSizes() else sizes = null
        }
        if (!on) { header.choose(null); return }
        val loved = allLoved()
        (favourite.getChildAt(0) as ImageView).setImageResource(if (loved) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        val name = context.getString(if (loved) R.string.unfavourite else R.string.favourite)
        (favourite.getChildAt(1) as TextView).text = name
        favourite.contentDescription = name
        header.choose(
            context.getString(R.string.selected_count, selection.size),
            sizes?.let { s -> Formatter.formatShortFileSize(context, selection.ids.sumOf { s[it] ?: 0L }) } ?: " ",
        ) { selection.clear() }
    }

    private fun loadSizes() {
        val cr = context.applicationContext.contentResolver
        Thread {
            val read = PhotoFiles.sizes(cr)
            post { if (selection.active) { sizes = read; update() } }
        }.start()
    }

    private fun allLoved() = selection.ids.all { it in shell.favourites }

    private fun favourite() {
        val on = !allLoved()
        val n = selection.size
        shell.favourites.set(selection.ids, on)
        selection.clear()
        shell.toast(resources.getQuantityString(if (on) R.plurals.favourites_added else R.plurals.favourites_removed, n, n))
    }

    private fun share() {
        if (selection.size > MAX_SHARED) { shell.toast(context.getString(R.string.share_limit, MAX_SHARED)); return }
        shell.actions.sendAll(selection.ids.toList(), R.string.share)
    }

    private fun delete() {
        if (selection.size > TrashScreen.MAX_AT_ONCE) shell.toast(context.getString(R.string.delete_limit, TrashScreen.MAX_AT_ONCE))
        shell.delete(selection.ids.take(TrashScreen.MAX_AT_ONCE)) { selection.clear() }
    }

    private fun more() = shell.push(Sheet(shell, context.getString(R.string.selected_count, selection.size)) { sheet ->
        fun line(icon: Int, title: Int, about: Int, run: () -> Unit) = addView(context.row {
            minimumHeight = dp(64)
            setPadding(dp(20), dp(8), dp(20), dp(8))
            background = context.ripple(null, 0)
            addView(context.icon(icon), lp(24, 24, end = 16))
            addView(context.column { addView(context.label(context.getString(title), 16)); addView(context.secondary(context.getString(about))) }, lp(0, WRAP, 1f))
            asButton()
            setOnClickListener { shell.close(sheet); run() }
        }, lp(MATCH, WRAP))
        line(R.drawable.ic_location_off, R.string.share_private, R.string.share_private_about) { shareClean() }
        line(R.drawable.ic_calendar, R.string.select_days, R.string.select_days_about) { selectDays() }
    })

    private fun selectDays() {
        val days = HashSet<Int>()
        val dayOf = shell.photos.dayOf()
        selection.ids.forEach { id -> dayOf[id]?.let(days::add) }
        selection.add(all().filter { !shell.isTrashed(it) && dayOf[it] in days })
    }

    /** Copies without hidden details. One that could not be cleaned is never shared as it is: it is left out and said so. */
    private fun shareClean() {
        val ids = selection.ids.toList()
        if (ids.size > MAX_CLEAN) { shell.toast(context.getString(R.string.share_limit, MAX_CLEAN)); return }
        shell.toast(R.string.making_copies)
        val app = context.applicationContext
        Thread {
            val copies = ids.mapNotNull { CleanCopy.make(app, it) }
            post {
                if (copies.size < ids.size) shell.toast(resources.getQuantityString(R.plurals.copies_left_out, ids.size - copies.size, ids.size - copies.size))
                if (copies.isNotEmpty()) shell.actions.shareFiles(copies.map { it.file to it.mime }, R.string.share_private)
            }
        }.start()
    }

    private companion object {
        const val MAX_SHARED = 500 // more addresses do not fit in one message to another app
        const val MAX_CLEAN = 50   // each is a full copy in the cache
    }
}

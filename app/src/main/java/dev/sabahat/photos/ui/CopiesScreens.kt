package dev.sabahat.photos.ui

import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.ExactCopies
import dev.sabahat.photos.data.ExactCopies.Copy
import dev.sabahat.photos.data.Videos
import dev.sabahat.photos.ui.grid.HeaderOverlay
import dev.sabahat.photos.ui.grid.SquareImageView
import dev.sabahat.photos.ui.viewer.TileSource

private fun View.size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

/** Identical files: thumbnail and location of each. Tapping one opens it; closing it comes back here. */
class CopiesScreen(shell: AppShell, private var copies: List<Copy>, private var keep: Long) : PageScreen(shell, shell.context.getString(R.string.exact_copies)) {
    private val thumbs = HashMap<Long, View>()
    private val tiles = TileSource { thumbs[it] }
    private val deleteRest: TextView = context.button(context.getString(R.string.keep_one), primary = false) { checkAndDelete() }.apply { setTextColor(context.getColor(R.color.delete)) }
    private var closed = false

    init { fill() }

    private fun fill() {
        header.setSubtitle(resources.getQuantityString(R.plurals.identical_files, copies.size, copies.size, size(copies[0].size)))
        body.removeAllViews()
        thumbs.clear()
        val marks = ArrayList<TextView>()
        fun mark() = marks.forEachIndexed { i, m ->
            val on = copies[i].id == keep
            m.setChipSelected(on)
            m.setText(if (on) R.string.keep else R.string.delete)
        }
        copies.forEachIndexed { i, copy ->
            add(context.row {
                minimumHeight = dp(88)
                background = context.ripple(null, 12)
                addView(SquareImageView(context).apply {
                    clipRound(12)
                    video = copy.id in Videos
                    shell.loader.into(this, copy.id, dp(72))
                    thumbs[copy.id] = this
                }, lp(72, 72))
                addView(context.column {
                    addView(context.label(copy.folder.trimEnd('/'), 15).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.START })
                    addView(context.secondary(copy.name).singleLine())
                }, lp(0, WRAP, 1f, start = 14, end = 8))
                addView(context.chip("") { keep = copy.id; mark() }.also { marks += it })
                contentDescription = context.getString(R.string.copy_in, copy.folder.trimEnd('/'))
                asButton()
                setOnClickListener { shell.openViewer(copies.map { it.id }.toLongArray(), i, tiles, showCopies = false) }
            }, top = if (i == 0) 8 else 4)
        }
        mark()
        add(deleteRest, top = 20)
        if (shell.actions.hasTrash) add(context.secondary(context.getString(R.string.trash_note)), top = 10)
    }

    /** Checks the files once more first: one may have changed, or differ in the location Android had blanked. */
    private fun checkAndDelete() = shell.actions.withLocationPermission {
        val keep = keep
        val others = copies.map { it.id } - keep
        val app = context.applicationContext
        deleteRest.isEnabled = false
        deleteRest.setText(R.string.checking)
        Thread {
            val same = ExactCopies.identical(app, keep, others) { closed }
            post {
                deleteRest.isEnabled = true
                deleteRest.setText(R.string.keep_one)
                if (closed) return@post
                if (!same) { shell.toast(R.string.copies_differ); shell.close(this); shell.copiesChanged() }
                else shell.delete(others) { if (others.any { it in shell.favourites }) shell.favourites.set(keep, true) } // the heart stays with the photo
            }
        }.start()
    }

    override fun onTrashChanged(restored: Long?) {
        if (closed) return
        val left = copies.filterNot { shell.isTrashed(it.id) }
        if (left.size < 2) { shell.close(this); return }
        copies = left
        if (left.none { it.id == keep }) keep = left[0].id
        fill()
    }

    override fun onRemoved() { closed = true }
}

/** All identical files on the phone, the most wasted space first. */
class AllCopiesScreen(private val shell: AppShell) : Screen(shell.context) {
    private val header = HeaderOverlay(context, context.getString(R.string.exact_copies), onPhotos = false, onBack = { shell.pop() })
    private val list = RecyclerView(context)
    private var groups = emptyList<List<Copy>>()
    @Volatile private var search = 0 // the newest search; older ones stop

    init {
        setBackgroundColor(context.getColor(R.color.background))
        isClickable = true
        list.apply {
            layoutManager = LinearLayoutManager(context)
            adapter = Rows()
            itemAnimator = null
            clipToPadding = false
        }
        addView(list, LayoutParams(MATCH, MATCH))
        addView(header, LayoutParams(MATCH, WRAP))
        find()
    }

    private fun find() {
        val mine = ++search
        val app = context.applicationContext
        header.setSubtitle(context.getString(R.string.checking))
        Thread {
            val found = ExactCopies.all(app, { search != mine }) { done, total ->
                if (done % 20 == 0) post { if (search == mine) header.setSubtitle(context.getString(R.string.checking_files, done, total)) }
            }
            post {
                if (search != mine) return@post
                groups = found.orEmpty()
                list.adapter?.notifyDataSetChanged()
                header.setSubtitle(when {
                    found == null -> context.getString(R.string.copies_failed)
                    found.isEmpty() -> context.getString(R.string.copies_none)
                    else -> context.getString(R.string.copies_waste, size(found.sumOf { it[0].size * (it.size - 1) }))
                })
            }
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** What was read already is remembered, so this is quick. */
    override fun onTrashChanged(restored: Long?) = find()

    override fun onRemoved() { search++ }

    override fun onInsets(top: Int, bottom: Int) {
        header.setTopInset(top)
        list.setPadding(0, top + dp(HeaderOverlay.CONTENT_DP), 0, bottom + dp(24))
    }

    private class Holder(row: View, val thumb: SquareImageView, val title: TextView, val folders: TextView, val size: TextView) : RecyclerView.ViewHolder(row)

    private inner class Rows : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = groups.size

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val thumb = SquareImageView(context).apply { clipRound(12); setBackgroundColor(context.getColor(R.color.surface)) }
            val title = context.label("", 15)
            val folders = context.secondary("").apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
            val size = context.secondary("", 15)
            return Holder(context.row {
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = context.ripple(null, 0)
                addView(thumb, lp(72, 72))
                addView(context.column { addView(title); addView(folders) }, lp(0, WRAP, 1f, start = 14, end = 8))
                addView(size)
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                asButton()
            }, thumb, title, folders, size)
        }

        override fun onBindViewHolder(h: Holder, position: Int) {
            val g = groups[position]
            h.thumb.video = g[0].id in Videos
            shell.loader.into(h.thumb, g[0].id, dp(72))
            h.title.text = resources.getQuantityString(R.plurals.identical_count, g.size, g.size)
            h.folders.text = g.map { it.folder.trimEnd('/').substringAfterLast('/') }.distinct().joinToString(", ")
            h.size.text = size(g[0].size * (g.size - 1))
            h.itemView.setOnClickListener { shell.push(CopiesScreen(shell, g, g[0].id)) }
        }
    }
}

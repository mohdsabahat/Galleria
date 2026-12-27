package dev.sabahat.photos.ui

import android.graphics.Color
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.PhotoFiles
import dev.sabahat.photos.data.TrashedPhoto
import dev.sabahat.photos.data.Videos
import dev.sabahat.photos.ui.grid.HeaderOverlay
import dev.sabahat.photos.ui.grid.SquareImageView
import dev.sabahat.photos.ui.viewer.TileSource

/**
 * Android's trash: last deleted first, with the days each photo has left. Tap opens a photo or video; hold one to
 * select, and glide on to select more. Then restore or delete for good. It is the phone's trash, so photos deleted in other apps are here too.
 */
@RequiresApi(30)
class TrashScreen(private val shell: AppShell) : Screen(shell.context) {
    private val header = HeaderOverlay(context, context.getString(R.string.trash), onPhotos = false, onBack = { shell.pop() })
    private val span = (resources.configuration.screenWidthDp / 140).coerceIn(3, 8)
    private val gap = dp(1.5)
    private val list = RecyclerView(context)
    private val empty = context.column { gravity = Gravity.CENTER; setPadding(dp(32), 0, dp(32), 0); visibility = View.GONE }
    private val selectAll: TextView
    private val restore = context.button(context.getString(R.string.restore_photos)) { restore() }
    private val delete = context.button(context.getString(R.string.delete_forever), primary = false) { deleteForever() }.apply { setTextColor(context.getColor(R.color.delete)) }
    private val bar = context.row { setPadding(dp(16), dp(12), dp(16), dp(12)); isClickable = true; setBackgroundColor(context.getColor(R.color.background)) }
    private var photos = emptyList<TrashedPhoto>()
    private val selected = LinkedHashSet<Long>()
    private var bottom = 0
    private val selecting get() = selected.isNotEmpty()

    init {
        setBackgroundColor(context.getColor(R.color.background))
        isClickable = true
        list.apply {
            layoutManager = GridLayoutManager(context, span)
            adapter = Tiles()
            itemAnimator = null
            clipToPadding = false
            var before = emptySet<Long>()
            var adding = true
            fun take(range: IntRange) {
                selected.clear()
                selected += before
                range.forEach { i -> photos.getOrNull(i)?.let { if (adding) selected += it.id else selected -= it.id } }
                refresh()
            }
            addOnItemTouchListener(DragSelect(this, { p ->
                before = selected.toSet()
                adding = photos.getOrNull(p)?.id !in before
                take(p..p)
            }, ::take))
            addItemDecoration(object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(out: Rect, v: View, p: RecyclerView, s: RecyclerView.State) {
                    val col = p.getChildAdapterPosition(v) % span
                    out.set(col * gap / span, 0, gap - (col + 1) * gap / span, gap)
                }
            })
        }
        empty.apply {
            addView(context.icon(R.drawable.ic_delete), lp(48, 48))
            addView(context.label(context.getString(R.string.trash_empty), 20, bold = true), lp(WRAP, WRAP, top = 12))
            addView(context.secondary(context.getString(R.string.trash_about), 15).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP, top = 8))
        }
        bar.apply {
            addView(delete, lp(0, WRAP, 1f, end = 6))
            addView(restore, lp(0, WRAP, 1f, start = 6))
        }
        addView(list, LayoutParams(MATCH, MATCH))
        addView(empty, LayoutParams(MATCH, MATCH))
        addView(header, LayoutParams(MATCH, WRAP))
        addView(bar, LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        selectAll = context.button(context.getString(R.string.select_all), primary = false) {
            if (selected.size == photos.size) selected.clear() else photos.forEach { selected += it.id }
            refresh()
        }.apply { background = context.ripple(null); setPadding(dp(12), 0, dp(12), 0) }
        header.addAction(selectAll)
        refresh()
        load()
    }

    private fun load() {
        val cr = context.contentResolver
        Thread {
            val found = PhotoFiles.trashed(cr)
            post {
                photos = found.orEmpty()
                selected.retainAll(photos.mapTo(HashSet()) { it.id })
                empty.visibility = if (photos.isEmpty()) View.VISIBLE else View.GONE
                list.adapter?.notifyDataSetChanged()
                refresh()
            }
        }.start()
    }

    private fun refresh() {
        header.setSubtitle(when {
            photos.isEmpty() -> ""
            selected.isEmpty() -> context.getString(R.string.hold_to_select)
            else -> context.getString(R.string.selected_count, selected.size)
        })
        selectAll.visibility = if (photos.isEmpty()) View.GONE else View.VISIBLE
        selectAll.setText(if (selected.isNotEmpty() && selected.size == photos.size) R.string.select_none else R.string.select_all)
        bar.visibility = if (selected.isEmpty()) View.GONE else View.VISIBLE
        placeList()
        list.adapter?.notifyItemRangeChanged(0, photos.size, MARKS)
    }

    private fun restore() = shell.restore(selected.take(MAX_AT_ONCE)) { selected.clear() }

    private fun deleteForever() = shell.deleteForever(selected.take(MAX_AT_ONCE)) { selected.clear() }

    override fun onTrashChanged(restored: Long?) = load()

    override fun onBack(): Boolean {
        if (selected.isEmpty()) return false
        selected.clear()
        refresh()
        return true
    }

    private var top = 0
    override fun onInsets(top: Int, bottom: Int) {
        this.top = top
        this.bottom = bottom
        header.setTopInset(top)
        bar.setPadding(dp(16), dp(12), dp(16), bottom + dp(12))
        placeList()
    }

    private fun placeList() = list.setPadding(0, top + dp(HeaderOverlay.CONTENT_DP), 0, bottom + if (selected.isEmpty()) 0 else dp(72))

    /** The tile the preview grows out of. */
    private val tiles = TileSource { id ->
        (0 until list.childCount).map { list.getChildViewHolder(list.getChildAt(it)) as Holder }.firstOrNull { it.id == id }?.photo
    }

    private class Holder(val cell: View, val photo: SquareImageView, val days: TextView, val check: ImageView) : RecyclerView.ViewHolder(cell) { var id = -1L }

    private inner class Tiles : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = photos.size

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val photo = SquareImageView(context).apply { setBackgroundColor(context.getColor(R.color.surface)) }
            val days = context.label("", 11, -1).apply { setPadding(dp(6), dp(3), dp(6), dp(3)); background = context.rounded(0x99000000.toInt(), 8) }
            val check = context.icon(R.drawable.ic_check, Color.BLACK)
            val cell = object : FrameLayout(context) {
                override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w), MeasureSpec.EXACTLY))
            }
            cell.apply {
                foreground = context.ripple(null, 0)
                addView(photo, FrameLayout.LayoutParams(MATCH, MATCH))
                addView(days, fp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END, end = 6, bottom = 6)) // the video sign is on the left
                addView(check, fp(28, 28, Gravity.TOP or Gravity.END, top = 6, end = 6))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                asButton()
            }
            return Holder(cell, photo, days, check)
        }

        override fun onBindViewHolder(h: Holder, position: Int) {
            val p = photos[position]
            h.id = p.id
            h.photo.video = p.id in Videos
            shell.loader.into(h.photo, p.id, resources.displayMetrics.widthPixels / span)
            h.days.text = resources.getQuantityString(R.plurals.days_left, p.daysLeft, p.daysLeft)
            h.cell.contentDescription = context.getString(R.string.name_and_count, context.getString(if (h.photo.video) R.string.video_number else R.string.photo_number, position + 1), h.days.text)
            h.cell.setOnClickListener {
                if (selecting) { if (!selected.remove(p.id)) selected += p.id; refresh() }
                else shell.openTrashed(photos.map { it.id }.toLongArray(), photos.indexOf(p), tiles)
            }
            mark(h, p.id)
        }

        override fun onBindViewHolder(h: Holder, position: Int, payloads: List<Any>) {
            if (payloads.isEmpty()) onBindViewHolder(h, position) else mark(h, photos[position].id)
        }

        /** Circles to tick appear on every photo while selecting. */
        private fun mark(h: Holder, id: Long) {
            val on = id in selected
            h.photo.scaleX = if (on) 0.86f else 1f
            h.photo.scaleY = h.photo.scaleX
            h.check.visibility = if (selecting) View.VISIBLE else View.GONE
            h.check.background = context.rounded(if (on) -1 else 0x66000000, 14, -1)
            h.check.imageAlpha = if (on) 255 else 0
            h.cell.isSelected = on
        }
    }

    companion object {
        const val MAX_AT_ONCE = 2000 // Android refuses larger requests
        private const val MARKS = "marks"
    }
}

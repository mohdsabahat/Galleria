package dev.sabahat.photos.ui.grid

import dev.sabahat.photos.R
import dev.sabahat.photos.data.FaceCrops
import dev.sabahat.photos.data.FaceRef
import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.data.ThumbnailLoader
import dev.sabahat.photos.data.Videos
import dev.sabahat.photos.ui.ripple
import dev.sabahat.photos.ui.viewer.TileSource

/**
 * [pad] invisible cells sit at the very top so the grid is bottom-anchored:
 * the newest row is always full and any short row is at the very top.
 */
class PhotoGridAdapter(
    private var ids: LongArray,
    private val loader: ThumbnailLoader,
    private val placeholder: Int,
    private val onOpen: (index: Int) -> Unit = {},
) : RecyclerView.Adapter<PhotoGridAdapter.Holder>() {

    var pad = 0
        private set

    /** Exact tile height, the same for every column, so grid positions can be computed. 0 = as high as wide. */
    var tileHeight = 0

    /** Width of a picture in px. 0 = what the library uses now, which is small at many columns. */
    var pictureSize = 0
    private fun size() = if (pictureSize > 0) pictureSize else loader.sizePx

    /** Have the pictures at these positions ready before they are scrolled to. */
    fun preload(context: Context, positions: IntRange) {
        val next = positions.mapNotNull { if (it in 0 until itemCount) idAt(it) else null }
        val face = face
        if (face == null) loader.setPreload(next, size())
        else {
            FaceCrops.prepare(context, next.mapNotNull(face))
            loader.setPreload(next.filter { face(it) == null }, size())
        }
    }

    /** While choosing photos: the [SquareImageView.mark] of each. */
    var mark: ((id: Long) -> Int)? = null
        private set

    fun mark(rv: RecyclerView, of: ((id: Long) -> Int)?) {
        mark = of
        for (i in 0 until rv.childCount) (rv.getChildViewHolder(rv.getChildAt(i)) as Holder).let { if (it.id >= 0) show(it) }
        notifyItemRangeChanged(0, itemCount, MARKS) // the cached ones too
    }

    private fun show(h: Holder) {
        val m = mark?.invoke(h.id) ?: 0
        h.view.mark = m
        h.view.isSelected = m == 2
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: List<Any>) {
        if (payloads.isEmpty()) onBindViewHolder(holder, position) else if (holder.id >= 0) show(holder)
    }

    /** Set to show a face in place of a photo's picture. */
    var face: ((id: Long) -> FaceRef?)? = null

    /** A few words in the corner of a tile. */
    var note: ((id: Long) -> String)? = null

    /** What a screen reader says for a photo. */
    var describe: ((index: Int) -> String)? = null

    /** The attached tile of a photo, if there is one. By photo, not position: the list may have changed. */
    fun tiles(rv: RecyclerView) = object : TileSource {
        override fun tile(id: Long): View? =
            (0 until rv.childCount).map { rv.getChildAt(it) }.firstOrNull { (rv.getChildViewHolder(it) as Holder).id == id }

        /** Swiped on to a photo that is not on screen: scroll there, so closing ends in its own tile. */
        override fun reveal(id: Long): View? {
            tile(id)?.let { if (it.top >= rv.paddingTop && it.bottom <= rv.height - rv.paddingBottom) return it }
            val index = ids.indexOf(id)
            if (index < 0 || rv.height == 0) return null
            rv.stopScroll()
            (rv.layoutManager as GridLayoutManager).scrollToPositionWithOffset(index + pad, rv.height / 3)
            rv.measure(View.MeasureSpec.makeMeasureSpec(rv.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(rv.height, View.MeasureSpec.EXACTLY))
            rv.layout(rv.left, rv.top, rv.right, rv.bottom)
            return tile(id)
        }
    }

    class Holder(val view: SquareImageView) : RecyclerView.ViewHolder(view) {
        var task: ThumbnailLoader.Task? = null
        var id = -1L
    }

    /** Re-pad for a new column count. */
    fun setSpan(span: Int) {
        pad = padFor(ids.size, span)
        notifyDataSetChanged()
    }

    /** Show another list; lay out again afterwards. */
    fun submit(newIds: LongArray, span: Int) {
        ids = newIds
        setSpan(span)
    }

    override fun getItemCount() = pad + ids.size

    fun idAt(position: Int): Long? = if (position < pad) null else ids[position - pad]

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        SquareImageView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            foreground = context.ripple(null, 0)
        },
    ).also { h ->
        h.view.setOnClickListener { h.bindingAdapterPosition.let { if (it >= pad) onOpen(it - pad) } }
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.task?.cancel()
        holder.task = null
        val v = holder.view
        v.side = tileHeight
        v.resetTransform()
        v.tag = null // a face still being cut must not land here
        val id = idAt(position)
        if (id == null) {
            holder.id = -1L
            v.video = false
            v.note = null
            v.mark = 0
            v.setImageDrawable(null)
            v.visibility = View.INVISIBLE
            return
        }
        v.visibility = View.VISIBLE
        v.video = id in Videos
        v.note = note?.invoke(id)
        v.contentDescription = describe?.invoke(position - pad) ?: v.context.getString(if (v.video) R.string.video_number else R.string.photo_number, position - pad + 1)
        holder.id = id
        show(holder)
        face?.invoke(id)?.let {
            v.setImageDrawable(null)
            v.setBackgroundColor(placeholder)
            FaceCrops.into(v, it)
            return
        }
        loader.binds.incrementAndGet()
        val bmp = loader.cached(id, size())
        if (bmp != null) {
            loader.memoryHits.incrementAndGet()
            v.setImageBitmap(bmp)
        } else {
            v.setImageBitmap(loader.cachedAnySize(id)) // a smaller picture beats a flat colour
            v.setBackgroundColor(loader.averageColor(id) ?: placeholder)
            holder.task = loader.load(id, size()) { b -> if (holder.id == id) v.setImageBitmap(b) }
        }
    }

    override fun onViewRecycled(holder: Holder) {
        holder.task?.cancel()
        holder.task = null
    }

    companion object {
        private const val MARKS = "marks"
        fun padFor(count: Int, span: Int) = (span - count % span) % span
    }
}

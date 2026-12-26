package dev.sabahat.photos.ui

import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.data.ThumbnailLoader

/**
 * [pad] invisible cells sit at the very top so the grid is bottom-anchored:
 * the newest row is always full and any short row is at the top.
 */
class PhotoGridAdapter(
    private val ids: LongArray,
    val pad: Int,
    private val loader: ThumbnailLoader,
    private val placeholder: Int,
) : RecyclerView.Adapter<PhotoGridAdapter.Holder>() {

    class Holder(val view: SquareImageView) : RecyclerView.ViewHolder(view) {
        var task: ThumbnailLoader.Task? = null
        var id = -1L
    }

    override fun getItemCount() = pad + ids.size

    fun idAt(position: Int): Long? = if (position < pad) null else ids[position - pad]

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        SquareImageView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        },
    )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.task?.cancel()
        holder.task = null
        val v = holder.view
        val id = idAt(position)
        if (id == null) {
            holder.id = -1L
            v.visibility = android.view.View.INVISIBLE
            return
        }
        v.visibility = android.view.View.VISIBLE
        holder.id = id
        loader.binds.incrementAndGet()
        val bmp = loader.cached(id)
        if (bmp != null) {
            loader.memoryHits.incrementAndGet()
            v.setImageBitmap(bmp)
        } else {
            v.setImageDrawable(null)
            v.setBackgroundColor(loader.averageColor(id) ?: placeholder)
            holder.task = loader.load(id) { b -> if (holder.id == id) v.setImageBitmap(b) }
        }
    }

    override fun onViewRecycled(holder: Holder) {
        holder.task?.cancel()
        holder.task = null
    }
}

package dev.sabahat.photos.ui.collections

import android.widget.TextView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Videos
import dev.sabahat.photos.ui.*

/** A list that may hold photos and videos: with both, chips show all, only the photos or only the videos. */
class MixedListScreen(shell: AppShell, title: String, subtitle: String, private val all: LongArray) : PhotoListScreen(shell, title, subtitle, all) {
    private val videos = all.filter { it in Videos }.toLongArray()
    private val photos = all.filterNot { it in Videos }.toLongArray()
    private val kinds = listOf(R.string.all_videos to all, R.string.all_photos to photos, R.string.videos to videos)
    private val views = ArrayList<TextView>()

    init {
        if (photos.any { !shell.isTrashed(it) } && videos.any { !shell.isTrashed(it) }) {
            kinds.forEachIndexed { i, (_, ids) ->
                views += context.chip("", i == 0) {
                    views.forEachIndexed { n, v -> v.setChipSelected(n == i) }
                    selection.clear()
                    show(ids)
                }
            }
            count()
            chips = context.chipRow(views)
        }
    }

    private fun count() = views.forEachIndexed { i, v ->
        v.text = context.getString(R.string.filter_chip, context.getString(kinds[i].first), kinds[i].second.count { !shell.isTrashed(it) })
    }

    override fun onTrashChanged(restored: Long?) { super.onTrashChanged(restored); count() }
}

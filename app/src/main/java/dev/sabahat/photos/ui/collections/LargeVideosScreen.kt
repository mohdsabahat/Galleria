package dev.sabahat.photos.ui.collections

import android.text.format.Formatter
import android.widget.TextView
import dev.sabahat.photos.R
import dev.sabahat.photos.ui.*

/** Videos with the largest first and their size on each tile, to free space. [bytes] is the size of each of [videos]. */
class LargeVideosScreen(shell: AppShell, videos: LongArray, bytes: LongArray) : PhotoListScreen(shell, shell.context.getString(R.string.large_videos), "", LongArray(0)) {
    private val sizes = videos.indices.associate { videos[it] to bytes[it] }
    private val largestFirst = videos.sortedByDescending { sizes[it] }.toLongArray()
    private val large = largestFirst.filter { sizes.getValue(it) >= LARGE }.toLongArray()

    init {
        tileNote = { Formatter.formatShortFileSize(context, sizes[it] ?: 0L) }
        // Without any large one there is nothing to choose between.
        if (large.isNotEmpty() && large.size < largestFirst.size) {
            val views = ArrayList<TextView>()
            listOf(context.getString(R.string.over_size, Formatter.formatShortFileSize(context, LARGE)) to large, context.getString(R.string.all_videos) to largestFirst).forEachIndexed { i, (name, ids) ->
                views += context.chip(name, i == 0) {
                    views.forEachIndexed { n, v -> v.setChipSelected(n == i) }
                    selection.clear()
                    list(ids)
                }
            }
            chips = context.chipRow(views)
        }
        list(if (large.isEmpty()) largestFirst else large)
    }

    private fun list(ids: LongArray) { show(ids); total() }

    private fun total() {
        val left = shown.filterNot(shell::isTrashed)
        header.setSubtitle(context.getString(R.string.count_and_size, resources.getQuantityString(R.plurals.video_count, left.size, left.size), Formatter.formatShortFileSize(context, left.sumOf { sizes[it] ?: 0L })))
    }

    override fun onTrashChanged(restored: Long?) { super.onTrashChanged(restored); total() }

    companion object {
        const val LARGE = 100_000_000L
    }
}

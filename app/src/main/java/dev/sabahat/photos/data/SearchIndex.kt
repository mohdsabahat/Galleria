package dev.sabahat.photos.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import dev.sabahat.photos.domain.Search
import java.time.Instant
import java.time.ZoneId

/** What a search looks through: every file with its day, newest first, and which are videos and screenshots. */
class SearchIndex(val photos: List<Search.Photo>, val videos: Set<Long>, val screenshots: Set<Long>) {
    companion object {
        /** Blocking. Null when MediaStore could not be read. */
        fun load(cr: ContentResolver): SearchIndex? = try {
            val rows = ArrayList<Pair<Long, Long>>(8192) // time ms to id
            val videos = HashSet<Long>()
            val screenshots = HashSet<Long>()
            fun read(from: Uri, video: Boolean) {
                val columns = arrayOf(MediaColumns._ID, MediaColumns.DATE_TAKEN, MediaColumns.DATE_ADDED, MediaColumns.RELATIVE_PATH)
                cr.query(from, columns, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        rows += (c.getLong(1).takeIf { it > 0 } ?: (c.getLong(2) * 1000)) to id
                        if (video) videos += id
                        else if (c.getString(3)?.contains("Screenshots/", ignoreCase = true) == true) screenshots += id
                    }
                }
            }
            read(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false)
            read(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
            Videos.add(videos)
            rows.sortByDescending { it.first }
            val zone = ZoneId.systemDefault()
            SearchIndex(rows.map { Search.Photo(it.second, Instant.ofEpochMilli(it.first).atZone(zone).toLocalDate()) }, videos, screenshots)
        } catch (_: Exception) { null }
    }
}

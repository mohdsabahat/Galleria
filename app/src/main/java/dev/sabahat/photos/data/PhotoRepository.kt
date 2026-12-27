package dev.sabahat.photos.data

import android.content.ContentResolver
import android.provider.MediaStore
import java.time.Instant
import java.time.ZoneId

/** Photos oldest first (newest last = bottom of the grid). [months] is year*12+month0 per photo. */
class Photos(val ids: LongArray, val months: IntArray) {
    val size get() = ids.size

    fun sameAs(other: Photos) = ids.contentEquals(other.ids) && months.contentEquals(other.months)

    /** Up to [limit] photos, newest first, that [other] does not have. */
    fun newestNotIn(other: Photos, limit: Int): List<Long> {
        val known = other.ids.copyOf().apply { sort() }
        return ids.indices.reversed().asSequence().map { ids[it] }.filter { known.binarySearch(it) < 0 }.take(limit).toList()
    }

    /** Repeat the list to [count] items. Only for the speed test (see tools/bench-scroll.sh). */
    fun cycled(count: Int) = Photos(LongArray(count) { ids[it % ids.size] }, IntArray(count) { months[it % months.size] })
}

class PhotoRepository(private val cr: ContentResolver) {

    /** Null when MediaStore could not be read. */
    fun load(): Photos? {
        val m = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val rows = ArrayList<LongArray>(8192) // [time ms, id]
        val cursor = cr.query(
            m,
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_ADDED,
            ),
            null,
            null,
            null,
        ) ?: return null
        cursor.use { c ->
            while (c.moveToNext()) {
                val taken = c.getLong(1)
                val time = if (taken > 0) taken else c.getLong(2) * 1000
                rows.add(longArrayOf(time, c.getLong(0)))
            }
        }
        rows.sortWith(compareBy<LongArray> { it[0] }.thenBy { it[1] })
        val zone = ZoneId.systemDefault()
        var lastDay = Long.MIN_VALUE
        var lastKey = 0
        val ids = LongArray(rows.size)
        val months = IntArray(rows.size)
        for ((i, r) in rows.withIndex()) {
            ids[i] = r[1]
            val day = r[0] / 86_400_000L
            if (day != lastDay) { // one date conversion per day, not per photo
                val d = Instant.ofEpochMilli(r[0]).atZone(zone)
                lastKey = d.year * 12 + d.monthValue - 1
                lastDay = day
            }
            months[i] = lastKey
        }
        return Photos(ids, months)
    }
}

package dev.sabahat.photos.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore
import java.time.Instant
import java.time.ZoneId

/** Photos and videos ([Videos] knows which) oldest first (newest last = bottom of the grid). [months] is year*12+month0 per photo, [days] the local day (days since 1970). */
class Photos(val ids: LongArray, val months: IntArray, val days: IntArray) {
    val size get() = ids.size

    fun dayOf(): Map<Long, Int> = HashMap<Long, Int>(size * 2).also { m -> for (i in ids.indices) m[ids[i]] = days[i] }

    fun sameAs(other: Photos) = ids.contentEquals(other.ids) && months.contentEquals(other.months)

    /** Up to [limit] photos, newest first, that [other] does not have. */
    fun newestNotIn(other: Photos, limit: Int): List<Long> {
        val known = other.ids.copyOf().apply { sort() }
        return ids.indices.reversed().asSequence().map { ids[it] }.filter { known.binarySearch(it) < 0 }.take(limit).toList()
    }

    /** Repeat the list to [count] items. Only for the speed test (see tools/bench-scroll.sh). */
    fun cycled(count: Int) = Photos(LongArray(count) { ids[it % ids.size] }, IntArray(count) { months[it % months.size] }, IntArray(count) { days[it % days.size] })
}

class PhotoRepository(private val cr: ContentResolver) {

    /** Null when MediaStore could not be read. */
    fun load(): Photos? {
        val rows = ArrayList<LongArray>(8192) // [time ms, id]
        if (!read(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, rows)) return null
        val photos = rows.size
        read(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, rows) // nothing without the permission
        Videos.add(rows.subList(photos, rows.size).map { it[1] })
        rows.sortWith(compareBy<LongArray> { it[0] }.thenBy { it[1] })
        val zone = ZoneId.systemDefault()
        var lastDay = Long.MIN_VALUE
        var lastKey = 0
        val ids = LongArray(rows.size)
        val months = IntArray(rows.size)
        val days = IntArray(rows.size)
        var offset = 0L // of local time, in ms
        for ((i, r) in rows.withIndex()) {
            ids[i] = r[1]
            val day = r[0] / 86_400_000L
            if (day != lastDay) { // one date conversion per day, not per photo
                val d = Instant.ofEpochMilli(r[0]).atZone(zone)
                lastKey = d.year * 12 + d.monthValue - 1
                lastDay = day
                offset = d.offset.totalSeconds * 1000L
            }
            months[i] = lastKey
            days[i] = Math.floorDiv(r[0] + offset, 86_400_000L).toInt()
        }
        return Photos(ids, months, days)
    }

    private fun read(from: Uri, rows: ArrayList<LongArray>): Boolean {
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_ADDED)
        val cursor = cr.query(from, columns, null, null, null) ?: return false
        cursor.use { c ->
            while (c.moveToNext()) {
                val taken = c.getLong(1)
                rows.add(longArrayOf(if (taken > 0) taken else c.getLong(2) * 1000, c.getLong(0)))
            }
        }
        return true
    }
}

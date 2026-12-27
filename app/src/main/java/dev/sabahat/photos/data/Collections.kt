package dev.sabahat.photos.data

import android.content.ContentResolver
import android.provider.MediaStore.Images
import android.provider.MediaStore.Video
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** What the Collections tab shows. Everything comes from MediaStore; lists are newest first, memories oldest first. */
class Collections(val today: List<Memory>, val memories: List<Memory>, val photos: LongArray, val screenshots: LongArray, val videos: LongArray, val videoBytes: LongArray, val albums: List<Album>, val all: Set<Long>) {
    class Album(val name: String, val ids: LongArray)

    /** [yearsAgo] 0: a whole month, [day] is its first day. [exact]: from that very day, not the days around it. */
    class Memory(val yearsAgo: Int, val day: LocalDate, val ids: LongArray, val exact: Boolean = false) { val cover get() = ids[ids.size / 2] }

    private class Row(val id: Long, val day: LocalDate, val time: Long, val bucket: Long, val name: String, val path: String)

    companion object {
        private const val NEAR_DAYS = 3L
        private const val ENOUGH = 4

        /** Blocking. Null when MediaStore could not be read. */
        fun load(cr: ContentResolver, today: LocalDate = LocalDate.now()): Collections? = try {
            val rows = images(cr)
            val (clips, clipBytes) = videos(cr)
            val shots = rows.filter { it.path.contains("Screenshots/", ignoreCase = true) }
            val camera = rows.filter { it.path.startsWith("DCIM/", ignoreCase = true) && !it.path.contains("Screenshots/", ignoreCase = true) }
            Collections(
                onThisDay(camera, today),
                months(camera, today),
                rows.map { it.id }.toLongArray(),
                shots.map { it.id }.toLongArray(),
                clips,
                clipBytes,
                albums(rows),
                rows.mapTo(HashSet(rows.size * 2)) { it.id }.apply { addAll(clips.asList()) },
            )
        } catch (_: Exception) { null }

        /** Two folders with the same name also get the name of the folder they are in. */
        private fun albums(rows: List<Row>): List<Album> {
            val folders = rows.groupBy { it.bucket }.values.sortedByDescending { it.size }
            val names = folders.groupingBy { it[0].name }.eachCount()
            return folders.map { f ->
                val parent = f[0].path.trimEnd('/').substringBeforeLast('/', "").substringAfterLast('/')
                Album(if (names.getValue(f[0].name) > 1 && parent.isNotEmpty()) "${f[0].name} ($parent)" else f[0].name, f.map { it.id }.toLongArray())
            }
        }

        private fun images(cr: ContentResolver): List<Row> {
            val m = Images.Media.EXTERNAL_CONTENT_URI
            val columns = arrayOf(Images.Media._ID, Images.Media.DATE_TAKEN, Images.Media.DATE_ADDED, Images.Media.BUCKET_ID, Images.Media.BUCKET_DISPLAY_NAME, Images.Media.RELATIVE_PATH)
            val rows = ArrayList<Row>(8192)
            val zone = ZoneId.systemDefault()
            cr.query(m, columns, null, null, null)!!.use { c ->
                while (c.moveToNext()) {
                    val time = c.getLong(1).takeIf { it > 0 } ?: (c.getLong(2) * 1000)
                    rows += Row(c.getLong(0), Instant.ofEpochMilli(time).atZone(zone).toLocalDate(), time, c.getLong(3), c.getString(4) ?: "", c.getString(5) ?: "")
                }
            }
            return rows.sortedByDescending { it.time }
        }

        /** Ids, newest first, and the size of each. */
        private fun videos(cr: ContentResolver): Pair<LongArray, LongArray> {
            val found = ArrayList<Long>()
            val bytes = ArrayList<Long>()
            cr.query(Video.Media.EXTERNAL_CONTENT_URI, arrayOf(Video.Media._ID, Video.Media.SIZE), null, null, "${Video.Media.DATE_ADDED} DESC")?.use { while (it.moveToNext()) { found += it.getLong(0); bytes += it.getLong(1) } }
            Videos.add(found)
            return found.toLongArray() to bytes.toLongArray()
        }

        private fun memory(years: Int, day: LocalDate, rows: List<Row>, exact: Boolean = false) = Memory(years, day, rows.reversed().map { it.id }.toLongArray(), exact)

        /** This very day in earlier years, newest year first. Too few photos: the days around it instead. */
        private fun onThisDay(camera: List<Row>, today: LocalDate): List<Memory> {
            val byDay = camera.groupBy { it.day }
            val exact = (1..20).mapNotNull { y -> today.minusYears(y.toLong()).let { day -> byDay[day]?.let { memory(y, day, it, exact = true) } } }
            if (exact.sumOf { it.ids.size } >= ENOUGH) return exact
            return (1..20).mapNotNull { y ->
                val day = today.minusYears(y.toLong())
                camera.filter { abs(ChronoUnit.DAYS.between(day, it.day)) <= NEAR_DAYS }.takeIf { it.size >= ENOUGH }?.let { memory(y, day, it) }
            }
        }

        /** Whole months of the past year. */
        private fun months(camera: List<Row>, today: LocalDate) = listOf(1L, 3L, 6L, 9L).mapNotNull { back ->
            val first = today.minusMonths(back).withDayOfMonth(1)
            camera.filter { it.day.year == first.year && it.day.month == first.month }.takeIf { it.size >= ENOUGH }?.let { memory(0, first, it) }
        }
    }
}

/** Ids known to be videos: they live under another address than photos. */
object Videos {
    private val ids = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    fun add(more: Collection<Long>) { ids.addAll(more) }
    operator fun contains(id: Long) = id in ids
}

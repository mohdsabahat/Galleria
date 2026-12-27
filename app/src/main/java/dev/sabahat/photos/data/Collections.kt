package dev.sabahat.photos.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore.Images
import android.provider.MediaStore.MediaColumns
import android.provider.MediaStore.Video
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** What the Collections tab shows. Everything comes from MediaStore; lists are newest first, memories oldest first. Albums and memories hold photos and videos. */
class Collections(val today: List<Memory>, val memories: List<Memory>, val photos: LongArray, val screenshots: LongArray, val videos: LongArray, val videoBytes: LongArray, val albums: List<Album>, val all: Set<Long>) {
    class Album(val name: String, val ids: LongArray)

    /** [yearsAgo] 0: a whole month, [day] is its first day. [exact]: from that very day, not the days around it. */
    class Memory(val yearsAgo: Int, val day: LocalDate, val ids: LongArray, val exact: Boolean = false) {
        /** From the middle; a photo if there is one, as a frame of a video is often blurred. */
        val cover = ids.filterNot { it in Videos }.ifEmpty { ids.asList() }.let { it[it.size / 2] }
    }

    private class Row(val id: Long, val day: LocalDate, val time: Long, val added: Long, val bytes: Long, val bucket: Long, val name: String, val path: String) {
        /** Taken with the camera: some phones keep screenshots and screen recordings in DCIM too. */
        val camera get() = path.startsWith("DCIM/", ignoreCase = true) && SCREEN.none { path.contains(it, ignoreCase = true) }
    }

    companion object {
        private const val NEAR_DAYS = 3L
        private const val ENOUGH = 4
        private val SCREEN = listOf("Screenshots/", "ScreenRecorder/", "Screen recordings/")

        /** Blocking. Null when MediaStore could not be read. */
        fun load(cr: ContentResolver, today: LocalDate = LocalDate.now()): Collections? = try {
            val photos = rows(cr, Images.Media.EXTERNAL_CONTENT_URI)
            val videos = rows(cr, Video.Media.EXTERNAL_CONTENT_URI).sortedByDescending { it.added }
            Videos.add(videos.map { it.id })
            val all = (photos + videos).sortedByDescending { it.time }
            val shots = photos.filter { it.path.contains("Screenshots/", ignoreCase = true) }
            val camera = all.filter { it.camera }
            Collections(
                onThisDay(camera, today),
                months(camera, today),
                photos.map { it.id }.toLongArray(),
                shots.map { it.id }.toLongArray(),
                videos.map { it.id }.toLongArray(),
                videos.map { it.bytes }.toLongArray(),
                albums(all),
                all.mapTo(HashSet(all.size * 2)) { it.id },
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

        private fun rows(cr: ContentResolver, from: Uri): List<Row> {
            val columns = arrayOf(MediaColumns._ID, MediaColumns.DATE_TAKEN, MediaColumns.DATE_ADDED, MediaColumns.BUCKET_ID, MediaColumns.BUCKET_DISPLAY_NAME, MediaColumns.RELATIVE_PATH, MediaColumns.SIZE)
            val rows = ArrayList<Row>(8192)
            val zone = ZoneId.systemDefault()
            cr.query(from, columns, null, null, null)!!.use { c ->
                while (c.moveToNext()) {
                    val time = c.getLong(1).takeIf { it > 0 } ?: (c.getLong(2) * 1000)
                    rows += Row(c.getLong(0), Instant.ofEpochMilli(time).atZone(zone).toLocalDate(), time, c.getLong(2), c.getLong(6), c.getLong(3), c.getString(4) ?: "", c.getString(5) ?: "")
                }
            }
            return rows.sortedByDescending { it.time }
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

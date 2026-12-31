package dev.sabahat.photos.data

import android.content.ContentResolver
import android.provider.MediaStore.Images.Media
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Real file facts for the viewer. [time] is with the day of the week, [clock] without. */
class PhotoDetails(val date: String, val time: String, val clock: String, val name: String, val size: String, val pixels: String, val folder: String) {
    companion object {
        /** Blocking: call off the main thread. */
        fun load(cr: ContentResolver, id: Long): PhotoDetails? = try {
            cr.query(
                photoUri(id),
                arrayOf(Media.DATE_TAKEN, Media.DATE_ADDED, Media.DISPLAY_NAME, Media.SIZE, Media.WIDTH, Media.HEIGHT, Media.RELATIVE_PATH),
                null, null, null,
            )?.use { c ->
                if (!c.moveToFirst()) return null
                val ms = c.getLong(0).takeIf { it > 0 } ?: (c.getLong(1) * 1000)
                val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
                val mb = c.getLong(3) / 1_000_000.0
                PhotoDetails(
                    t.format(DateTimeFormatter.ofPattern("d MMMM yyyy")), t.format(DateTimeFormatter.ofPattern("EEEE, HH:mm")), t.format(DateTimeFormatter.ofPattern("HH:mm")),
                    c.getString(2) ?: "", if (mb >= 1) "%.1f MB".format(mb) else "${c.getLong(3) / 1000} KB",
                    "${c.getInt(4)} × ${c.getInt(5)}", c.getString(6) ?: "",
                )
            }
        } catch (_: Exception) { null }
    }
}

package dev.sabahat.photos.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.Images.Media
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException

/** Address of a photo, or of a video when [Videos] knows it is one. */
fun photoUri(id: Long): Uri = ContentUris.withAppendedId(if (id in Videos) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else Media.EXTERNAL_CONTENT_URI, id)

/** Favourites are kept by the app: Android's own flag would ask for permission at every tap. */
class Favourites(context: Context) {
    private val prefs = context.getSharedPreferences("favourites", Context.MODE_PRIVATE)
    operator fun contains(id: Long) = prefs.contains(id.toString())
    fun newestFirst() = prefs.all.keys.map { it.toLong() }.sortedDescending()
    fun set(id: Long, on: Boolean) = set(listOf(id), on)
    fun set(ids: Collection<Long>, on: Boolean) = prefs.edit().apply { ids.forEach { if (on) putBoolean(it.toString(), true) else remove(it.toString()) } }.apply()
}

class TrashedPhoto(val id: Long, val expires: Long, val daysLeft: Int)

object PhotoFiles {
    /** The size in bytes of every photo and video. Blocking. */
    fun sizes(cr: ContentResolver): Map<Long, Long> {
        val found = HashMap<Long, Long>(16384)
        for (from in listOf(Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) try {
            cr.query(from, arrayOf(Media._ID, Media.SIZE), null, null, null)?.use { while (it.moveToNext()) found[it.getLong(0)] = it.getLong(1) }
        } catch (_: Exception) {}
        return found
    }

    /** What is in Android's trash, last deleted first. Null when it could not be read. Blocking. */
    @RequiresApi(30)
    fun trashed(cr: ContentResolver): List<TrashedPhoto>? {
        val photos = trashed(cr, Media.EXTERNAL_CONTENT_URI) ?: return null
        val videos = trashed(cr, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).orEmpty() // empty without the permission
        Videos.add(videos.map { it.id })
        return (photos + videos).sortedWith(compareByDescending<TrashedPhoto> { it.expires }.thenByDescending { it.id })
    }

    @RequiresApi(30)
    private fun trashed(cr: ContentResolver, from: Uri): List<TrashedPhoto>? = try {
        val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
        cr.query(from, arrayOf(Media._ID, Media.DATE_EXPIRES), args, null)?.use { c ->
            val now = System.currentTimeMillis() / 1000
            List(c.count) {
                c.moveToNext()
                TrashedPhoto(c.getLong(0), c.getLong(1), ((c.getLong(1) - now + DAY - 1) / DAY).toInt().coerceAtLeast(0))
            }
        }
    } catch (_: Exception) { null }

    /** Null when the file cannot be read. Needs ACCESS_MEDIA_LOCATION, or Android hides the location. Blocking. */
    fun hasLocation(cr: ContentResolver, id: Long): Boolean? = try {
        cr.openInputStream(MediaStore.setRequireOriginal(photoUri(id)))?.use { hasLocation(ExifInterface(it)) }
    } catch (_: Exception) { null }

    internal fun hasLocation(exif: ExifInterface) =
        GPS_TAGS.any { exif.getAttribute(it) != null } || xmpHasLocation(exif)

    private fun xmpHasLocation(exif: ExifInterface) =
        exif.getAttributeBytes(ExifInterface.TAG_XMP)?.toString(Charsets.ISO_8859_1)?.contains("GPSL") == true

    /**
     * Take the location out of the file; the picture itself is not touched. Worked out and checked on a copy
     * first, so a file that cannot be handled is left alone. Needs write access to the photo. Blocking.
     */
    fun removeLocation(context: Context, id: Long): Boolean {
        val cr = context.contentResolver
        val before = File(context.cacheDir, "location_before")
        val after = File(context.cacheDir, "location_after")
        return try {
            val from = cr.openInputStream(MediaStore.setRequireOriginal(photoUri(id))) ?: return false
            from.use { i -> before.outputStream().use { i.copyTo(it) } }
            before.copyTo(after, overwrite = true)
            ExifInterface(after.path).apply {
                GPS_TAGS.forEach { setAttribute(it, null) }
                if (xmpHasLocation(this)) setAttribute(ExifInterface.TAG_XMP, null)
                saveAttributes()
            }
            if (hasLocation(ExifInterface(after.path)) || size(after) != size(before)) return false
            try { write(cr, id, after); true } catch (e: IOException) { write(cr, id, before); false }
        } catch (_: Exception) { false } finally { before.delete(); after.delete() }
    }

    private fun size(f: File) = BitmapFactory.Options().apply { inJustDecodeBounds = true; BitmapFactory.decodeFile(f.path, this) }.let { it.outWidth to it.outHeight }

    private fun write(cr: ContentResolver, id: Long, f: File) {
        val out = cr.openOutputStream(photoUri(id), "rwt") ?: throw IOException("no stream")
        out.use { o -> f.inputStream().use { it.copyTo(o) } }
    }

    private const val DAY = 86_400L
    private val GPS_TAGS = ExifInterface::class.java.fields
        .filter { it.name.startsWith("TAG_GPS_") }.map { it.get(null) as String }
}

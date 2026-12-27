package dev.sabahat.photos.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Files that are the same byte for byte: equal size first, then SHA-256 of those only. A file that cannot be read is
 * never called a copy.
 *
 * Without ACCESS_MEDIA_LOCATION Android blanks the location in what it lets this app read, so files that differ only
 * there look the same. Good enough to show, not to delete: [identical] insists on the real files.
 */
object ExactCopies {
    class Copy(val id: Long, val size: Long, val changed: Long, val folder: String, val name: String)

    private data class Key(val id: Long, val size: Long, val changed: Long, val original: Boolean)
    private val known = ConcurrentHashMap<Key, String>()

    /** The file [id] and all its copies, or nothing when it is the only one. Blocking; ends early on [stop]. */
    fun of(context: Context, id: Long, stop: () -> Boolean): List<Copy> = try {
        val size = read(context, "${MediaColumns._ID} = ?", id).firstOrNull()?.size ?: 0L
        if (size == 0L) emptyList()
        else group(read(context, "${MediaColumns.SIZE} = ?", size), hasher(context, stop)).firstOrNull { g -> g.any { it.id == id } }.orEmpty()
    } catch (_: Exception) { emptyList() }

    /** Every set of identical files, the one that wastes most first. Null when MediaStore could not be read. Blocking. */
    fun all(context: Context, stop: () -> Boolean, progress: (done: Int, total: Int) -> Unit): List<List<Copy>>? = try {
        val sameSize = sameSize(read(context, null, null))
        val total = sameSize.sumOf { it.size }
        val hash = hasher(context, stop)
        var done = 0
        sameSize.flatMap { files -> group(files) { f -> hash(f).also { progress(++done, total) } } }.sortedByDescending { it[0].size * (it.size - 1) }
    } catch (_: Exception) { null }

    /** Reads all of them again, with the location. Only then may the others be deleted. Blocking. */
    fun identical(context: Context, keep: Long, others: List<Long>, stop: () -> Boolean): Boolean {
        val first = hash(context, keep, true, stop) ?: return false
        return others.all { it != keep && hash(context, it, true, stop) == first }
    }

    private fun sameSize(files: List<Copy>) = files.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }

    /** Sets of two or more; in each the camera's own file first, then the oldest. */
    internal fun group(files: List<Copy>, hash: (Copy) -> String?): List<List<Copy>> = sameSize(files).flatMap { same ->
        same.mapNotNull { f -> hash(f)?.let { it to f } }.groupBy({ it.first }, { it.second }).values.filter { it.size > 1 }
    }.map { g -> g.sortedWith(compareBy<Copy> { !it.folder.startsWith("DCIM/", ignoreCase = true) }.thenBy { it.changed }.thenBy { it.id }) }

    private fun hasher(context: Context, stop: () -> Boolean): (Copy) -> String? {
        val original = context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
        return { f ->
            val key = Key(f.id, f.size, f.changed, original)
            known[key] ?: hash(context, f.id, original, stop)?.also { known[key] = it }
        }
    }

    private fun hash(context: Context, id: Long, original: Boolean, stop: () -> Boolean): String? = try {
        val uri = photoUri(id)
        context.contentResolver.openInputStream(if (original) MediaStore.setRequireOriginal(uri) else uri)?.use { file ->
            val sha = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1 shl 17)
            while (true) {
                if (stop()) return null
                val n = file.read(buffer)
                if (n < 0) break
                sha.update(buffer, 0, n)
            }
            sha.digest().joinToString("") { "%02x".format(it) }
        }
    } catch (_: Exception) { null }

    private fun read(context: Context, where: String?, value: Long?): List<Copy> {
        val found = ArrayList<Copy>()
        fun from(table: Uri) = context.contentResolver.query(
            table, arrayOf(MediaColumns._ID, MediaColumns.SIZE, MediaColumns.DATE_MODIFIED, MediaColumns.RELATIVE_PATH, MediaColumns.DISPLAY_NAME),
            where, value?.let { arrayOf(it.toString()) }, null,
        )?.use { c -> while (c.moveToNext()) found += Copy(c.getLong(0), c.getLong(1), c.getLong(2), c.getString(3) ?: "", c.getString(4) ?: "") }
        from(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        val photos = found.size
        from(MediaStore.Video.Media.EXTERNAL_CONTENT_URI) // nothing without the permission
        Videos.add(found.subList(photos, found.size).map { it.id })
        return found
    }
}

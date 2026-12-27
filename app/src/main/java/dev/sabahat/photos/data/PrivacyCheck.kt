package dev.sabahat.photos.data

import android.content.ContentResolver
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * What a photo or video file tells whoever receives it, beyond the picture itself. Reads the file only; nothing
 * leaves the phone. It cannot judge what the picture shows (faces, documents, number plates).
 */
object PrivacyCheck {
    enum class Kind(val serious: Boolean) {
        LOCATION(true), OWNER(true), SERIAL(true), HIDDEN_VIDEO(true), THUMBNAIL(false),
        TIME(false), DEVICE(false), SOFTWARE(false), NOTES(false), FILE_NAME(false),
    }
    class Issue(val kind: Kind, val detail: String)

    /** Null when the file could not be read. Needs ACCESS_MEDIA_LOCATION to see the location. Blocking. */
    fun run(cr: ContentResolver, id: Long, name: String): List<Issue>? = try {
        val found = ArrayList<Issue>()
        fun add(kind: Kind, vararg parts: String?) {
            val text = parts.mapNotNull { it?.trim { c -> c <= ' ' }?.takeIf(String::isNotEmpty) }.distinct().joinToString(" ")
            if (text.isNotEmpty()) found += Issue(kind, text)
        }
        if (id in Videos) video(cr, id, ::add) else image(cr, id, ::add)
        if (Regex("(19|20)\\d{2}[-_.]?[01]\\d[-_.]?[0-3]\\d").containsMatchIn(name) || Regex("WhatsApp|WA\\d{4}|Screenshot|com\\.", RegexOption.IGNORE_CASE).containsMatchIn(name)) add(Kind.FILE_NAME, name)
        found.sortedBy { it.kind }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    private fun video(cr: ContentResolver, id: Long, add: (Kind, Array<out String?>) -> Unit) {
        cr.openFileDescriptor(MediaStore.setRequireOriginal(photoUri(id)), "r")!!.use { fd ->
            val tags = VideoTags.read(FileInputStream(fd.fileDescriptor).channel)
            fun tag(vararg names: String) = tags.entries.firstOrNull { t -> names.any { t.key == it || t.key.endsWith(".$it") } }?.value
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(fd.fileDescriptor)
                add(Kind.LOCATION, arrayOf(VideoTags.location(tags) ?: r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)))
                add(Kind.OWNER, arrayOf(tag("©ART", "©aut", "author", "artist"), r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR), r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)))
                add(Kind.TIME, arrayOf(tag("creationdate") ?: r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.takeUnless { it.startsWith("1904") }))
            } finally { r.release() }
            add(Kind.DEVICE, arrayOf(tag("©mak", "make", "manufacturer"), tag("©mod", "model")))
            add(Kind.SOFTWARE, arrayOf(tag("©swr", "©too", "software")))
            add(Kind.NOTES, arrayOf(tag("©nam", "title"), tag("©cmt", "©des", "comment", "description")))
        }
    }

    private fun image(cr: ContentResolver, id: Long, add: (Kind, Array<out String?>) -> Unit) {
        val bytes = cr.openInputStream(MediaStore.setRequireOriginal(photoUri(id)))!!.use { it.readBytes() }
        val exif = ExifInterface(bytes.inputStream())
        fun tag(name: String) = exif.getAttribute(name)
        val at = FloatArray(2)
        if (exif.getLatLong(at)) add(Kind.LOCATION, arrayOf("%.5f, %.5f".format(at[0], at[1])))
        else if (PhotoFiles.hasLocation(exif)) add(Kind.LOCATION, arrayOf("GPS"))
        val more = extraTags(bytes)
        add(Kind.OWNER, arrayOf(tag(ExifInterface.TAG_ARTIST), tag(ExifInterface.TAG_COPYRIGHT), more[CAMERA_OWNER]))
        add(Kind.SERIAL, arrayOf(more[BODY_SERIAL], more[LENS_SERIAL]))
        val xmp = exif.getAttributeBytes(ExifInterface.TAG_XMP)?.toString(Charsets.ISO_8859_1).orEmpty()
        if (Regex("MotionPhoto(>|=\")\\s*1|MicroVideo(>|=\")\\s*1").containsMatchIn(xmp)) add(Kind.HIDDEN_VIDEO, arrayOf("Motion photo"))
        exif.thumbnailRange?.let { add(Kind.THUMBNAIL, arrayOf("${it[1] / 1000} KB")) }
        add(Kind.TIME, arrayOf(tag(ExifInterface.TAG_DATETIME_ORIGINAL) ?: tag(ExifInterface.TAG_DATETIME), tag(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)))
        add(Kind.DEVICE, arrayOf(tag(ExifInterface.TAG_MAKE), tag(ExifInterface.TAG_MODEL)))
        add(Kind.SOFTWARE, arrayOf(tag(ExifInterface.TAG_SOFTWARE), Regex("CreatorTool(?:>|=\")([^<\"]+)").find(xmp)?.groupValues?.get(1)))
        add(Kind.NOTES, arrayOf(tag(ExifInterface.TAG_IMAGE_DESCRIPTION), tag(ExifInterface.TAG_USER_COMMENT)?.removePrefix("ASCII")?.filter { it >= ' ' }))
    }

    // Android's reader does not know the owner and serial number tags, so these few are looked up by hand.
    private const val CAMERA_OWNER = 0xA430
    private const val BODY_SERIAL = 0xA431
    private const val LENS_SERIAL = 0xA435
    private const val EXIF_POINTER = 0x8769

    internal fun extraTags(file: ByteArray): Map<Int, String> {
        val start = tiffStart(file)
        if (start < 0) return emptyMap()
        val b = ByteBuffer.wrap(file, start, file.size - start).slice()
        b.order(if (file[start] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val found = HashMap<Int, String>()
        fun directory(at: Int, follow: Boolean) {
            for (i in 0 until (b.getShort(at).toInt() and 0xFFFF)) {
                val e = at + 2 + i * 12
                val tag = b.getShort(e).toInt() and 0xFFFF
                if (tag == EXIF_POINTER && follow) directory(b.getInt(e + 8), false)
                if (tag != CAMERA_OWNER && tag != BODY_SERIAL && tag != LENS_SERIAL) continue
                val n = b.getInt(e + 4)
                val from = if (n <= 4) e + 8 else b.getInt(e + 8)
                if (n in 1..200) found[tag] = String(ByteArray(n) { b.get(from + it) }, Charsets.UTF_8).substringBefore('\u0000')
            }
        }
        try { directory(b.getInt(4), true) } catch (_: RuntimeException) {} // damaged tags: keep what was read
        return found
    }

    /** "Exif", two zeros and a byte order mark; the same in JPEG, HEIC and WebP. */
    private fun tiffStart(f: ByteArray): Int {
        for (i in 0 until minOf(f.size - 14, 4_000_000)) {
            if (f[i] == 'E'.code.toByte() && f[i + 1] == 'x'.code.toByte() && f[i + 2] == 'i'.code.toByte() && f[i + 3] == 'f'.code.toByte() &&
                f[i + 4] == 0.toByte() && (f[i + 6] == 'I'.code.toByte() && f[i + 7] == 'I'.code.toByte() || f[i + 6] == 'M'.code.toByte() && f[i + 7] == 'M'.code.toByte())) return i + 6
        }
        return -1
    }
}

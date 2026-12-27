package dev.sabahat.photos.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import dev.sabahat.photos.R
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import kotlin.random.Random

/** The one folder this app saves files to: Pictures/<app name>. Anything the app saves must go through here. */
object AppFolder {
    fun path(context: Context) = "${Environment.DIRECTORY_PICTURES}/${context.getString(R.string.app_name)}"

    /** Blocking. The new file shows up in the library by itself. */
    fun save(context: Context, file: File, mime: String): Uri? {
        val cr = context.contentResolver
        val video = mime.startsWith("video/")
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, path(context))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = try { cr.insert(if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) } catch (_: Exception) { null } ?: return null
        return try {
            cr.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (_: Exception) { cr.delete(uri, null, null); null }
    }
}

/**
 * A copy without anything [PrivacyCheck] looks for, under a name that says nothing. The original is not touched.
 * JPEG, PNG and video keep their exact quality: only the extra data is left out. Other kinds become a JPEG.
 */
object CleanCopy {
    class Result(val file: File, val mime: String)

    /** Blocking. Null when it cannot be done; a copy that still holds something is never returned. */
    fun make(context: Context, id: Long): Result? {
        val dir = File(context.cacheDir, "clean").apply { mkdirs() }
        dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3_600_000) it.delete() } // an app may still be reading a new one
        val name = "photo_%06d".format(Random.nextInt(1_000_000))
        return try {
            if (id in Videos) return File(dir, name.replace("photo", "video") + ".mp4").let { f -> video(context, id, f); Result(f, "video/mp4") }
            val bytes = context.contentResolver.openInputStream(photoUri(id))!!.use { it.readBytes() }
            val png = bytes.size > 8 && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()
            val jpeg = bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
            val f = File(dir, name + if (png) ".png" else ".jpg")
            f.outputStream().buffered().use { out ->
                when {
                    jpeg -> jpeg(bytes, ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1), out)
                    png -> png(bytes, out)
                    else -> ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
                        .compress(Bitmap.CompressFormat.JPEG, 95, out)
                }
            }
            if (isClean(f)) Result(f, if (png) "image/png" else "image/jpeg") else { f.delete(); null }
        } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
    }

    private fun isClean(f: File): Boolean {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.path, o)
        val exif = ExifInterface(f.path)
        return o.outWidth > 0 && !PhotoFiles.hasLocation(exif) && exif.getAttributeBytes(ExifInterface.TAG_XMP) == null &&
            listOf(ExifInterface.TAG_MODEL, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_ARTIST, ExifInterface.TAG_SOFTWARE).all { exif.getAttribute(it) == null }
    }

    /** Copies the picture's own parts and the colour profile, and stops at its end: motion clips sit behind it. */
    internal fun jpeg(b: ByteArray, orientation: Int, out: OutputStream) {
        out.write(b, 0, 2)
        if (orientation in 2..8) out.write(orientationOnly(orientation)) // or the photo would lie on its side
        var i = 2
        while (i + 4 <= b.size) {
            require(b[i] == 0xFF.toByte()) { "damaged" }
            val marker = b[i + 1].toInt() and 0xFF
            if (marker == 0xFF) { i++; continue }
            if (marker == 0xD9) break
            val end = i + 2 + ((b[i + 2].toInt() and 0xFF) shl 8 or (b[i + 3].toInt() and 0xFF))
            val profile = marker == 0xE2 && String(b, i + 4, 11, Charsets.ISO_8859_1) == "ICC_PROFILE"
            val keep = marker !in 0xE0..0xEF && marker != 0xFE || marker == 0xE0 || marker == 0xEE || profile
            if (keep) out.write(b, i, end - i)
            i = end
            if (marker == 0xDA) { // picture data runs until the next real marker
                val from = i
                while (i + 1 < b.size && !(b[i] == 0xFF.toByte() && b[i + 1] != 0.toByte() && (b[i + 1].toInt() and 0xFF) !in 0xD0..0xD7)) i++
                out.write(b, from, i - from)
            }
        }
        out.write(0xFF); out.write(0xD9)
    }

    private fun orientationOnly(o: Int): ByteArray {
        val tiff = byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, o.toByte(), 0, 0, 0, 0, 0, 0)
        val body = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff
        return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, (body.size + 2).toByte()) + body
    }

    internal fun png(b: ByteArray, out: OutputStream) {
        out.write(b, 0, 8)
        var i = 8
        while (i + 12 <= b.size) {
            val type = String(b, i + 4, 4, Charsets.ISO_8859_1)
            val end = i + 12 + ByteBuffer.wrap(b, i, 4).int
            if (type !in setOf("eXIf", "tEXt", "zTXt", "iTXt", "tIME")) out.write(b, i, end - i)
            i = end
            if (type == "IEND") break
        }
    }

    /** Moves the picture and sound tracks into a new file; the location and other tags stay behind. */
    private fun video(context: Context, id: Long, f: File) {
        val extractor = MediaExtractor()
        val info = MediaMetadataRetriever()
        val muxer = MediaMuxer(f.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            extractor.setDataSource(context, photoUri(id), null)
            info.setDataSource(context, photoUri(id))
            muxer.setOrientationHint(info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0)
            var largest = 1 shl 20
            val tracks = HashMap<Int, Int>()
            for (t in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(t)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                tracks[t] = muxer.addTrack(format)
                extractor.selectTrack(t)
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) largest = maxOf(largest, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
            muxer.start()
            val buffer = ByteBuffer.allocate(largest)
            val sample = MediaCodec.BufferInfo()
            while (true) {
                val n = extractor.readSampleData(buffer, 0)
                if (n < 0) break
                val key = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                sample.set(0, n, extractor.sampleTime, key)
                muxer.writeSampleData(tracks.getValue(extractor.sampleTrackIndex), buffer, sample)
                extractor.advance()
            }
            muxer.stop()
            VideoTags.scrub(f) // Android writes its own version and the time of copying
            check(FileInputStream(f).use { VideoTags.read(it.channel) }.isEmpty())
        } catch (e: Exception) { f.delete(); throw e } finally { muxer.release(); extractor.release(); info.release() }
    }
}

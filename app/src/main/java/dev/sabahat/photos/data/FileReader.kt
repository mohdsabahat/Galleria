package dev.sabahat.photos.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Size
import java.io.FileInputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** What the indexer reads: the list of files, and from one file its colour, fingerprint, location and pixels. Blocking. */
object FileReader {
    /** Every photo and video, the trashed ones too (they may come back). Null when MediaStore could not be read. */
    fun files(context: Context): List<MediaFile>? = try {
        val found = ArrayList<MediaFile>(8192)
        fun from(video: Boolean) {
            val table = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val columns = mutableListOf(MediaColumns._ID, MediaColumns.SIZE, MediaColumns.DATE_MODIFIED, MediaColumns.DATE_TAKEN, MediaColumns.DATE_ADDED)
            var args: Bundle? = null
            if (Build.VERSION.SDK_INT >= 30) {
                columns += MediaColumns.IS_TRASHED
                args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
            }
            val before = found.size
            context.contentResolver.query(table, columns.toTypedArray(), args, null)!!.use { c ->
                while (c.moveToNext()) {
                    val taken = c.getLong(3).takeIf { it > 0 } ?: (c.getLong(4) * 1000)
                    found += MediaFile(c.getLong(0), c.getLong(1), c.getLong(2), video, taken, c.columnCount > 5 && c.getInt(5) == 1)
                }
            }
            if (video) Videos.add(found.subList(before, found.size).map { it.id })
        }
        from(false)
        from(true)
        found
    } catch (_: Exception) { null }

    /** From Android's thumbnail: cheap, and enough for a colour and a fingerprint. */
    fun info(context: Context, id: Long): IndexDb.Info = try {
        val thumb = context.contentResolver.loadThumbnail(photoUri(id), Size(THUMB_PX, THUMB_PX), null)
            .copy(Bitmap.Config.ARGB_8888, false)
        IndexDb.Info(Bitmap.createScaledBitmap(thumb, 1, 1, true).getPixel(0, 0), print(thumb))
    } catch (_: Exception) { IndexDb.Info(null, null) }

    /** dHash: is each of 8 × 8 points brighter than its neighbour to the right? */
    private fun print(picture: Bitmap): Long {
        var b = picture
        while (b.width >= 18 && b.height >= 16) b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        val small = Bitmap.createScaledBitmap(b, 9, 8, true)
        var bits = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            bits = bits shl 1
            if (Color.luminance(small.getPixel(x, y)) > Color.luminance(small.getPixel(x + 1, y))) bits = bits or 1
        }
        return bits
    }

    /** Null when it could not be read this time. Needs ACCESS_MEDIA_LOCATION, or Android blanks the location. */
    fun place(context: Context, id: Long): IndexDb.Place? = try {
        val uri = MediaStore.setRequireOriginal(photoUri(id))
        context.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
            val at = if (id in Videos) videoPlace(FileInputStream(fd.fileDescriptor)) else {
                val out = FloatArray(2)
                if (ExifInterface(fd.fileDescriptor).getLatLong(out)) out[0].toDouble() to out[1].toDouble() else null
            }
            // 0, 0 is what a phone writes when it did not know.
            val real = at?.takeIf { (lat, lon) -> (lat != 0.0 || lon != 0.0) && lat in -90.0..90.0 && lon in -180.0..180.0 }
            IndexDb.Place(real?.first, real?.second)
        }
    } catch (_: Exception) { null }

    private fun videoPlace(file: FileInputStream): Pair<Double, Double>? {
        var text = try { VideoTags.location(VideoTags.read(file.channel)) } catch (_: Exception) { null }
        if (text == null) {
            val r = MediaMetadataRetriever()
            text = try {
                file.channel.position(0)
                r.setDataSource(file.fd)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
            } catch (_: Exception) { null } finally { r.release() }
        }
        val n = DEGREES.findAll(text ?: return null).map { it.value.toDouble() }.take(2).toList()
        return if (n.size == 2) n[0] to n[1] else null
    }

    /** Upright, at most [maxSide] on the long side, sRGB. Null when the picture cannot be decoded. */
    fun picture(context: Context, id: Long, maxSide: Int): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, photoUri(id))) { decoder, info, _ ->
            val long = max(info.size.width, info.size.height)
            if (long > maxSide) {
                val s = maxSide.toFloat() / long
                decoder.setTargetSize((info.size.width * s).roundToInt().coerceAtLeast(1), (info.size.height * s).roundToInt().coerceAtLeast(1))
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    private const val THUMB_PX = 256
    private val DEGREES = Regex("[+-]?\\d+(\\.\\d+)?")
}

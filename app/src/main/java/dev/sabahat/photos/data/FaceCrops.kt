package dev.sabahat.photos.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.LruCache
import android.widget.ImageView
import dev.sabahat.photos.ml.FaceReader
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/** A square picture of one face, cut once from its photo and kept in the cache folder. */
object FaceCrops {
    private const val PX = 360
    private val memory = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "faces")
    }
    private val main = Handler(Looper.getMainLooper())

    /** For screenshots of the design: colours without anybody's face. */
    var mosaic = false

    fun into(view: ImageView, face: FaceRef) {
        val context = view.context.applicationContext
        val key = "${face.photo}_${(face.x * 10_000).roundToInt()}_${(face.y * 10_000).roundToInt()}"
        view.tag = key
        memory.get(key)?.let { view.setImageBitmap(it); return }
        worker.execute {
            if (view.tag != key) return@execute // scrolled past while waiting
            var picture = load(context, key, face) ?: return@execute
            if (mosaic) picture = Bitmap.createScaledBitmap(picture, 3, 3, true)
            memory.put(key, picture)
            main.post { if (view.tag == key) view.setImageBitmap(picture) }
        }
    }

    private fun load(context: Context, key: String, face: FaceRef): Bitmap? {
        val file = File(File(context.cacheDir, "faces").apply { mkdirs() }, "$key.jpg")
        BitmapFactory.decodeFile(file.path)?.let { return it }
        val photo = FileReader.picture(context, face.photo, FaceReader.MAX_SIDE) ?: return null
        // Half again as wide as the face, moved inside the picture where it sticks out.
        val side = (max(face.w * photo.width, face.h * photo.height) * 1.5f).roundToInt().coerceIn(1, minOf(photo.width, photo.height))
        val left = ((face.x + face.w / 2) * photo.width - side / 2f).roundToInt().coerceIn(0, photo.width - side)
        val top = ((face.y + face.h / 2) * photo.height - side / 2f).roundToInt().coerceIn(0, photo.height - side)
        var crop = Bitmap.createBitmap(photo, left, top, side, side)
        if (side > PX) crop = Bitmap.createScaledBitmap(crop, PX, PX, true)
        try { file.outputStream().use { crop.compress(Bitmap.CompressFormat.JPEG, 90, it) } } catch (_: Exception) {}
        return crop
    }
}

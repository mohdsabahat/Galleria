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
import java.lang.ref.SoftReference
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A square picture of one face, cut once from its photo and kept in the cache folder. */
object FaceCrops {
    private const val PX = 360
    private const val WORKERS = 2
    private val memory = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val workers = ThreadPoolExecutor(WORKERS, WORKERS, 0, TimeUnit.SECONDS, PriorityBlockingQueue<Runnable>()) { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "faces")
    }
    private val count = AtomicLong()
    @Volatile private var ahead = emptySet<String>() // faces about to be scrolled to
    @Volatile private var last = SoftReference<Decoded>(null)

    /** Faces on screen go before those [ahead]; otherwise in the order asked for. */
    private class Job(val later: Boolean, val number: Long, val work: () -> Unit) : Runnable, Comparable<Job> {
        override fun run() = work()
        override fun compareTo(other: Job) = compareValuesBy(this, other, Job::later, Job::number)
    }

    /** The photo a face was last cut from: the next face is often in the same one. */
    private class Decoded(val photo: Long, val side: Int, val picture: Bitmap)
    private val main = Handler(Looper.getMainLooper())

    /** For screenshots of the design: colours without anybody's face. */
    var mosaic = false

    fun into(view: ImageView, face: FaceRef) {
        val context = view.context.applicationContext
        val key = key(face)
        view.tag = key
        memory.get(key)?.let { view.setImageBitmap(it); return }
        workers.execute(Job(later = false, count.incrementAndGet()) {
            if (view.tag != key) return@Job // scrolled past while waiting
            val picture = memory.get(key) ?: load(context, key, face) ?: return@Job
            main.post { if (view.tag == key) view.setImageBitmap(picture) }
        })
    }

    /** Cut these before they are scrolled to; a newer call replaces an older one. */
    fun prepare(context: Context, faces: List<FaceRef>) {
        val app = context.applicationContext
        val wanted = faces.associateBy(::key)
        val before = ahead
        ahead = wanted.keys
        for ((key, face) in wanted) if (key !in before && memory.get(key) == null) workers.execute(Job(later = true, count.incrementAndGet()) {
            if (key in ahead && memory.get(key) == null) load(app, key, face)
        })
    }

    private fun key(face: FaceRef) = "${face.photo}_${(face.x * 10_000).roundToInt()}_${(face.y * 10_000).roundToInt()}"

    private fun load(context: Context, key: String, face: FaceRef): Bitmap? {
        var picture = cut(context, key, face) ?: return null
        if (mosaic) picture = Bitmap.createScaledBitmap(picture, 3, 3, true)
        memory.put(key, picture)
        return picture
    }

    /** Only as large as this face needs: a large face can be cut from a small picture, which is read much faster. */
    private fun photo(context: Context, face: FaceRef): Bitmap? {
        val side = ceil(PX / (1.5f * min(face.w, face.h).coerceAtLeast(0.001f))).toInt().coerceIn(PX, FaceReader.MAX_SIDE)
        last.get()?.let { if (it.photo == face.photo && it.side >= side) return it.picture }
        return FileReader.picture(context, face.photo, side)?.also { last = SoftReference(Decoded(face.photo, side, it)) }
    }

    private fun cut(context: Context, key: String, face: FaceRef): Bitmap? {
        val file = File(File(context.cacheDir, "faces").apply { mkdirs() }, "$key.jpg")
        BitmapFactory.decodeFile(file.path)?.let { return it }
        val photo = photo(context, face) ?: return null
        // Half again as wide as the face, moved inside the picture where it sticks out.
        val side = (max(face.w * photo.width, face.h * photo.height) * 1.5f).roundToInt().coerceIn(1, minOf(photo.width, photo.height))
        val left = ((face.x + face.w / 2) * photo.width - side / 2f).roundToInt().coerceIn(0, photo.width - side)
        val top = ((face.y + face.h / 2) * photo.height - side / 2f).roundToInt().coerceIn(0, photo.height - side)
        var crop = Bitmap.createBitmap(photo, left, top, side, side)
        if (side > PX) crop = Bitmap.createScaledBitmap(crop, PX, PX, true)
        try { // under another name until it is whole: the other worker may look for it
            val part = File(file.path + "." + Thread.currentThread().id)
            part.outputStream().use { crop.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            part.renameTo(file)
        } catch (_: Exception) {}
        return crop
    }
}

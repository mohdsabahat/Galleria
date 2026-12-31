package dev.sabahat.photos.data

import android.content.Context
import android.graphics.Bitmap
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Loads thumbnails off the main thread with a newest-request-first queue.
 * Priority 0 = visible tile, 1 = preload. Android's MediaProvider keeps the on-disk thumbnail cache.
 */
class ThumbnailLoader(context: Context, @Volatile var sizePx: Int) {
    private val cr = context.applicationContext.contentResolver
    private val memory = object : LruCache<Long, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }
    private val colors = ConcurrentHashMap<Long, Int>()
    private val colorFile = File(context.filesDir, "avg_colors.bin")
    private val queue = PriorityBlockingQueue<Task>()
    private val inFlightPreloads = ConcurrentHashMap.newKeySet<Long>()
    private val seq = AtomicLong()
    private val main = Handler(Looper.getMainLooper())

    /** For screenshots of the design: colours without anybody's pictures. */
    @Volatile var mosaic = false

    // spike metrics
    val binds = AtomicInteger()
    val memoryHits = AtomicInteger()
    private val latencies = ArrayList<Long>()

    class Task(
        val id: Long,
        val size: Int,
        val priority: Int,
        val seq: Long,
        val onDone: ((Bitmap) -> Unit)?,
        val keep: Boolean = true,
    ) : Comparable<Task> {
        @Volatile var cancelled = false
        val signal = CancellationSignal()
        val queuedAt = SystemClock.uptimeMillis()
        fun cancel() { cancelled = true; signal.cancel() }
        override fun compareTo(other: Task): Int =
            if (priority != other.priority) priority.compareTo(other.priority) else other.seq.compareTo(seq)
    }

    init {
        loadColors()
        repeat(WORKERS) {
            Thread {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                while (true) run(queue.take())
            }.apply { isDaemon = true; name = "thumb-$it" }.start()
        }
    }

    /** Cache is keyed by photo and size bucket; a larger cached thumbnail also satisfies a smaller request. */
    fun cached(id: Long, size: Int = sizePx): Bitmap? {
        for (b in bucket(size)..2) memory.get(key(id, b))?.let { return it }
        return null
    }

    /** Whatever size is in memory, to show while the right size loads. */
    fun cachedAnySize(id: Long): Bitmap? {
        for (b in 2 downTo 0) memory.get(key(id, b))?.let { return it }
        return null
    }
    fun averageColor(id: Long): Int? = colors[id]
    fun addColor(id: Long, color: Int) { colors.putIfAbsent(id, color) }

    /** [keep] false: too large for the memory the tiles share. */
    fun load(id: Long, size: Int = sizePx, keep: Boolean = true, onDone: (Bitmap) -> Unit): Task =
        Task(id, size, 0, seq.incrementAndGet(), onDone, keep).also { queue.add(it) }

    /** Show photo [id] in [view], at about [size] px. Safe with recycled views: a newer call replaces an older one. */
    fun into(view: ImageView, id: Long, size: Int) {
        (view.tag as? Task)?.cancel()
        view.tag = null
        val bmp = cached(id, size)
        view.setImageBitmap(bmp ?: cachedAnySize(id))
        if (bmp == null) view.tag = load(id, size) { view.setImageBitmap(it) }
    }

    /** Blocking: have [id] in memory before it is first shown. Not for the main thread. */
    fun prime(id: Long) = run(Task(id, sizePx, 1, seq.incrementAndGet(), null))

    /** Replace the current preload window. Stale preloads are dropped. */
    fun setPreload(ids: List<Long>, size: Int = sizePx) {
        queue.removeIf { if (it.priority == 1) { inFlightPreloads.remove(it.id); true } else false }
        for (id in ids) {
            if (cached(id, size) == null && inFlightPreloads.add(id)) {
                queue.add(Task(id, size, 1, seq.incrementAndGet(), null))
            }
        }
    }

    private fun run(task: Task) {
        if (task.cancelled) { inFlightPreloads.remove(task.id); return }
        var bmp = try {
            cr.loadThumbnail(
                photoUri(task.id),
                Size(task.size, task.size),
                task.signal,
            )
        } catch (e: Exception) {
            null
        }
        inFlightPreloads.remove(task.id)
        if (bmp == null) return
        if (mosaic) bmp = Bitmap.createScaledBitmap(bmp.copy(Bitmap.Config.ARGB_8888, false), 3, 3, true)
        if (task.keep) memory.put(key(task.id, bucket(task.size)), bmp)
        colors.putIfAbsent(task.id, Bitmap.createScaledBitmap(bmp, 1, 1, true).getPixel(0, 0))
        synchronized(latencies) { latencies.add(SystemClock.uptimeMillis() - task.queuedAt) }
        val done = task.onDone ?: return
        main.post { if (!task.cancelled) done(bmp) }
    }

    /** One-line summary of load latency (queue to ready) since the last call, then reset. */
    fun summary(): String {
        val l = synchronized(latencies) { latencies.sorted().also { latencies.clear() } }
        val b = binds.getAndSet(0)
        val h = memoryHits.getAndSet(0)
        if (l.isEmpty()) return "binds=$b memHits=$h loads=0"
        return "binds=$b memHits=$h loads=${l.size} p50=${l[l.size / 2]}ms p95=${l[(l.size * 95) / 100]}ms max=${l.last()}ms"
    }

    fun saveColors() {
        try {
            DataOutputStream(colorFile.outputStream().buffered()).use { out ->
                out.writeInt(colors.size)
                for ((k, v) in colors) { out.writeLong(k); out.writeInt(v) }
            }
        } catch (_: Exception) {}
    }

    private fun loadColors() {
        if (!colorFile.exists()) return
        try {
            DataInputStream(colorFile.inputStream().buffered()).use { inp ->
                repeat(inp.readInt()) { colors[inp.readLong()] = inp.readInt() }
            }
        } catch (_: Exception) {}
    }

    private fun bucket(px: Int) = when { px <= 256 -> 0; px <= 512 -> 1; else -> 2 }
    private fun key(id: Long, bucket: Int) = id * 4 + bucket

    private companion object {
        const val WORKERS = 3
        const val MEMORY_BYTES = 48 * 1024 * 1024
    }
}

package dev.sabahat.photos.data

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore

/**
 * The photo list, kept up to date between [start] and [stop]. MediaStore is read and watched on one own thread.
 * A burst of changes (camera burst, bulk copy) becomes one reload: [QUIET_MS] after the last change, but never
 * later than [MAX_WAIT_MS] after the first. Nothing is read while stopped; [start] catches up.
 *
 * [prime] gets the newest added photos before [onChanged] (main thread) shows them, so they arrive with a picture.
 */
class PhotoLibrary(
    private val cr: ContentResolver,
    private val prime: (id: Long) -> Unit,
    private val onChanged: (Photos) -> Unit,
) {
    private val repository = PhotoRepository(cr)
    private val thread = HandlerThread("library").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())

    private var watching = false          // main thread only
    private var known: Photos? = null     // worker only
    private var firstChangeAt = 0L        // worker only; 0 = no reload waiting

    private val reload = Runnable {
        firstChangeAt = 0L
        val next = repository.load() ?: return@Runnable // a failed read keeps what is shown
        val last = known
        if (last != null) {
            if (next.sameAs(last)) return@Runnable
            next.newestNotIn(last, PRIME_LIMIT).forEach(prime)
        }
        known = next
        main.post { onChanged(next) }
    }

    private val observer = object : ContentObserver(worker) {
        override fun onChange(selfChange: Boolean) {
            val now = SystemClock.uptimeMillis()
            if (firstChangeAt == 0L) firstChangeAt = now
            worker.removeCallbacks(reload)
            worker.postDelayed(reload, minOf(QUIET_MS, firstChangeAt + MAX_WAIT_MS - now).coerceAtLeast(0L))
        }
    }

    fun start() {
        if (watching) return
        watching = true
        cr.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        cr.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        worker.post(reload)
    }

    fun stop() {
        if (!watching) return
        watching = false
        cr.unregisterContentObserver(observer)
        worker.removeCallbacks(reload)
    }

    fun close() {
        stop()
        thread.quitSafely()
    }

    private companion object {
        const val QUIET_MS = 250L
        const val MAX_WAIT_MS = 1000L
        const val PRIME_LIMIT = 12
    }
}

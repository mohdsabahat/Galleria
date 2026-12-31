package dev.sabahat.photos.data

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import dev.sabahat.photos.ml.FaceModel
import dev.sabahat.photos.ml.FaceReader

/**
 * Reads every file once: colour, picture fingerprint, location, faces. One low-priority thread, one file at a time,
 * newest first, saved after each. It runs only while somebody holds it (the app on screen, or the charging job),
 * is not paused, and waits while the screen is being touched so it never competes with scrolling.
 */
@SuppressLint("StaticFieldLeak") // holds the application context only
object Indexer {
    class Status(val counts: IndexCounts, val paused: Boolean, val running: Boolean, val facesWanted: Boolean)

    private const val TAG = "Indexer"
    private const val TOUCH_QUIET_MS = 2000L
    private const val PREF_PAUSED = "index_paused"
    private const val GROUP_EVERY = 2000
    const val PREF_FACES = "face_grouping"

    private lateinit var app: Context
    private lateinit var db: IndexDb
    private val main = Handler(Looper.getMainLooper())

    /** Held while one file or the grouping is worked on. */
    private val busy = ReentrantLock(true) // fair: a waiting backup gets its turn between two files

    /** Run [work] on the index while the indexer does nothing. Blocking. */
    fun <T> alone(work: (IndexDb) -> T): T = busy.withLock { work(db) }

    // All guarded by `lock`.
    private val lock = Object()
    private var onScreen = false
    private var job: (() -> Unit)? = null
    private var thread: Thread? = null
    private var stale = true // the list of files has to be read again

    @Volatile private var touchedAt = 0L

    lateinit var people: PeopleStore
        private set
    /** Called on the main thread when the grouping of faces has changed. */
    var peopleListener: (() -> Unit)? = null

    /** Called on the main thread after each file and when the state changes. */
    var listener: (() -> Unit)? = null
    /** Average colours for the grid's empty tiles; called on the indexer's thread. */
    var colors: ((Long, Int) -> Unit)? = null

    /** Where photos were taken. */
    val places: IndexDb get() = db

    @Synchronized
    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        db = IndexDb(app)
        people = PeopleStore(db)
    }

    private val prefs get() = app.getSharedPreferences("ui", Context.MODE_PRIVATE)

    var paused: Boolean
        get() = prefs.getBoolean(PREF_PAUSED, false)
        set(value) {
            prefs.edit().putBoolean(PREF_PAUSED, value).apply()
            if (value) wake() else start()
            notifyChanged()
        }

    fun status(): Status {
        val wanted = prefs.getBoolean(PREF_FACES, false)
        val running = synchronized(lock) { thread != null }
        return Status(db.counts(wanted && FaceModel.ready(app), mayLocate()), paused, running, wanted)
    }

    fun touched() { touchedAt = SystemClock.uptimeMillis() }

    fun appShown() { synchronized(lock) { onScreen = true }; start() }

    fun appHidden() { synchronized(lock) { onScreen = false }; wake() }

    /** The library, the models, a permission or a setting changed. */
    fun poke() { synchronized(lock) { stale = true }; start() }

    /** Group all faces once more, in the background. Waits while reading is [paused]. Blocking for a moment. */
    fun matchAgain() { people.startOver(); poke() }

    /** The charging job: run until [done] or until [releaseJob]. */
    fun holdForJob(done: () -> Unit) { synchronized(lock) { job = done; stale = true }; start() }

    fun releaseJob() { synchronized(lock) { job = null }; wake() }

    private fun wanted() = (onScreen || job != null) && !paused

    private fun wake() = synchronized(lock) { lock.notifyAll() }

    private fun start() = synchronized(lock) {
        lock.notifyAll()
        if (thread == null && wanted()) thread = Thread(::work, "indexer").also { it.start() }
    }

    private fun mayLocate() = app.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun work() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        var reader: FaceReader? = null
        var colorsSent = false
        var files = 0
        var busyMs = 0L
        val spent = LongArray(4) // thumbnail, location, decoding, faces
        fun <T> timed(part: Int, work: () -> T): T {
            val from = SystemClock.elapsedRealtime()
            return work().also { spent[part] += SystemClock.elapsedRealtime() - from }
        }
        fun report() = "$files files, ${busyMs / files} ms each (thumbnail ${spent[0] / files}, location ${spent[1] / files}, decoding ${spent[2] / files}, faces ${spent[3] / files})"
        try {
            FaceModel.takeCopied(app)
            while (true) {
                val reread = synchronized(lock) {
                    if (!wanted()) { thread = null; return }
                    stale.also { stale = false }
                }
                if (reread) {
                    FileReader.files(app)?.let(db::sync)
                    if (!colorsSent) colors?.let { sink -> db.colors(sink); colorsSent = true }
                    notifyChanged()
                }
                val quiet = touchedAt + TOUCH_QUIET_MS - SystemClock.uptimeMillis()
                if (quiet > 0) { synchronized(lock) { lock.wait(quiet) }; continue }

                val faces = prefs.getBoolean(PREF_FACES, false) && FaceModel.ready(app)
                if (!faces) { reader?.close(); reader = null }
                busy.withLock {
                    val next = db.next(faces, mayLocate())
                    if (next == null) {
                        reader?.close(); reader = null
                        if (faces) group()
                        synchronized(lock) {
                            if (stale) return@synchronized
                            job?.let { main.post(it) }
                            job = null
                            thread = null
                            return
                        }
                        return@withLock
                    }
                    val from = SystemClock.elapsedRealtime()
                    db.attempt(next.id)
                    val info = if (next.info) timed(0) { FileReader.info(app, next.id) } else null
                    info?.color?.let { colors?.invoke(next.id, it) }
                    val place = if (next.location) timed(1) { FileReader.place(app, next.id) } else null
                    val found = if (!next.faces) null else if (next.video) emptyList() else {
                        val r = reader ?: FaceReader(app).also { reader = it }
                        // A picture that cannot be decoded counts as looked at: trying again would not help.
                        timed(2) { FileReader.picture(app, next.id, FaceReader.MAX_SIDE) }?.let { p -> timed(3) { r.read(p) }.also { p.recycle() } } ?: emptyList()
                    }
                    // An unreadable location is not tried for ever: it is saved as "none".
                    db.save(next.id, info, place ?: if (next.location) IndexDb.Place(null, null) else null, found)
                    busyMs += SystemClock.elapsedRealtime() - from
                    if (++files % 100 == 0) Log.i(TAG, report())
                    notifyChanged()
                    if (files % GROUP_EVERY == 0 && faces) group() // the first run is long: people show up on the way
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "stopped", e) // tried again the next time the app is opened
            synchronized(lock) { job?.let { main.post(it) }; job = null }
        } finally {
            reader?.close()
            if (files > 0) Log.i(TAG, "stopped: ${report()}")
            synchronized(lock) { if (thread === Thread.currentThread()) thread = null }
            notifyChanged()
        }
    }

    private fun group() {
        people.update()
        main.post { peopleListener?.invoke() }
    }

    private val tell = Runnable { listener?.invoke() }

    private fun notifyChanged() {
        if (listener == null || main.hasCallbacks(tell)) return
        main.postDelayed(tell, 300)
    }
}

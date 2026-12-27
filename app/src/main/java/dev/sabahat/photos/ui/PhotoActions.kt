package dev.sabahat.photos.ui

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.SparseArray
import androidx.core.content.FileProvider
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Videos
import dev.sabahat.photos.data.photoUri
import java.io.File

/**
 * Everything that needs Android or another app: the system's delete and edit questions, sharing, editing.
 * Android 10 has no trash: there a delete is final, and the caller has to say so ([hasTrash]).
 */
class PhotoActions(private val activity: Activity, private val fail: (Int) -> Unit) {
    val hasTrash = Build.VERSION.SDK_INT >= 30
    private val cr = activity.contentResolver
    private val waiting = SparseArray<(Boolean) -> Unit>()
    private var lastCode = 100

    private fun expect(done: (Boolean) -> Unit) = (++lastCode).also { waiting.put(it, done) }

    private fun ask(sender: IntentSender, done: (Boolean) -> Unit) {
        val code = expect(done)
        try { activity.startIntentSenderForResult(sender, code, null, 0, 0, 0) } catch (_: IntentSender.SendIntentException) { onResult(code, false) }
    }

    private var picked: Uri? = null

    fun onResult(code: Int, ok: Boolean, data: Uri? = null) {
        picked = data
        waiting.get(code)?.let { waiting.remove(code); it(ok) }
    }

    /** The owner chooses any file; [done] gets it only when one was chosen. */
    fun pickFile(done: (Uri) -> Unit) {
        val code = expect { ok -> picked?.takeIf { ok }?.let(done) }
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        try { activity.startActivityForResult(i, code) } catch (_: Exception) { fail(R.string.no_app) }
    }

    /** The owner chooses where a new file goes: this phone or a cloud app. */
    fun createFile(name: String, done: (Uri) -> Unit) {
        val code = expect { ok -> picked?.takeIf { ok }?.let(done) }
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name)
        try { activity.startActivityForResult(i, code) } catch (_: Exception) { fail(R.string.no_app) }
    }

    /** Android asks the owner to confirm; [done] runs only when it happened. */
    fun setTrashed(ids: List<Long>, trashed: Boolean, done: () -> Unit) {
        if (hasTrash) ask(MediaStore.createTrashRequest(cr, ids.map(::photoUri), trashed).intentSender) { if (it) done() }
    }

    fun deleteForever(ids: List<Long>, done: () -> Unit) {
        if (hasTrash) ask(MediaStore.createDeleteRequest(cr, ids.map(::photoUri)).intentSender) { if (it) done() }
        else withAccess29({ ids.forEach { cr.delete(photoUri(it), null, null) } }, done)
    }

    fun withWriteAccess(id: Long, done: () -> Unit) {
        if (hasTrash) ask(MediaStore.createWriteRequest(cr, listOf(photoUri(id))).intentSender) { if (it) done() }
        else withAccess29({ cr.openFileDescriptor(photoUri(id), "rw")?.close() }, done)
    }

    /** Android 10 way: try, and when refused, let Android ask and try once more. */
    private fun withAccess29(work: () -> Unit, done: () -> Unit, retry: Boolean = true) {
        try { work(); done() } catch (e: RecoverableSecurityException) {
            if (retry) ask(e.userAction.actionIntent.intentSender) { if (it) withAccess29(work, done, retry = false) }
        }
    }

    fun withLocationPermission(done: () -> Unit) {
        val name = Manifest.permission.ACCESS_MEDIA_LOCATION
        if (activity.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED) done()
        else activity.requestPermissions(arrayOf(name), expect { if (it) done() else fail(R.string.location_permission) })
    }

    // ---------------------------------------------------------------- other apps

    /**
     * An intent carrying the photo and the right to read it. Not to change it, also when editing: Android refuses to
     * pass on a right this app does not have, and editors save a copy anyway.
     */
    private fun intent(action: String, id: Long) = Intent(action).apply {
        val uri = photoUri(id)
        val type = cr.getType(uri) ?: "image/*"
        if (action == Intent.ACTION_SEND) { this.type = type; putExtra(Intent.EXTRA_STREAM, uri) } else setDataAndType(uri, type)
        if (action == Intent.ACTION_ATTACH_DATA) putExtra("mimeType", type)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Let the owner choose an app for [action]. */
    fun send(action: String, id: Long, title: Int) = start(Intent.createChooser(intent(action, id), activity.getString(title)))

    private fun start(i: Intent) = try { activity.startActivity(i) } catch (_: Exception) { fail(R.string.no_app) }

    /** Share photos and videos as they are. */
    fun sendAll(ids: List<Long>, title: Int) =
        if (ids.size == 1) send(Intent.ACTION_SEND, ids[0], title) else sendUris(ids.map(::photoUri), ids.map { if (it in Videos) "video/*" else "image/*" }, title)

    /** Share a file this app made itself. */
    fun shareFile(file: File, mime: String, title: Int) = shareFiles(listOf(file to mime), title)

    /** Share files this app made itself, each with its kind. */
    fun shareFiles(files: List<Pair<File, String>>, title: Int) =
        sendUris(files.map { FileProvider.getUriForFile(activity, "${activity.packageName}.files", it.first) }, files.map { it.second }, title)

    private fun sendUris(uris: List<Uri>, types: List<String>, title: Int) =
        start(Intent.createChooser(Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = types.distinct().singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0]) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } } // the right to read goes with these
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, activity.getString(title)))

    class App(val key: String, val name: String, val icon: Drawable)

    /** Apps that can edit, receive or show a photo; one entry per app, editing first. Slow: not for the main thread. */
    fun apps(): List<App> {
        val pm = activity.packageManager
        return ACTIONS.flatMap { action ->
            val probe = Intent(action).apply { if (action == Intent.ACTION_SEND) type = "image/jpeg" else setDataAndType(photoUri(1), "image/jpeg") }
            pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY).map { action to it }
        }.filter { (_, r) -> r.activityInfo.packageName != activity.packageName && r.activityInfo.exported }
            .distinctBy { (_, r) -> r.activityInfo.packageName }
            .map { (action, r) -> App("$action|${ComponentName(r.activityInfo.packageName, r.activityInfo.name).flattenToString()}", r.activityInfo.applicationInfo.loadLabel(pm).toString(), r.activityInfo.applicationInfo.loadIcon(pm)) }
            .sortedBy { it.name.lowercase() }
    }

    /** Null when the app is gone. */
    fun app(key: String): App? = try {
        val pm = activity.packageManager
        val info = pm.getActivityInfo(component(key), 0).applicationInfo
        App(key, info.loadLabel(pm).toString(), info.loadIcon(pm))
    } catch (_: Exception) { null }

    fun openIn(key: String, id: Long) = start(intent(key.substringBefore('|'), id).setComponent(component(key)))

    private fun component(key: String) = ComponentName.unflattenFromString(key.substringAfter('|'))!!

    private companion object { val ACTIONS = listOf(Intent.ACTION_EDIT, Intent.ACTION_SEND, Intent.ACTION_VIEW) }
}

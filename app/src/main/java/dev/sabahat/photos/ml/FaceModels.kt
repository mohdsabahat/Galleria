package dev.sabahat.photos.ml

import android.content.Context
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The two face models. They are data, not part of the APK: downloaded once from the `models` branch of the app's
 * repository when the owner asks, or loaded from a file. Either way a file is taken in only when its SHA-256 is one
 * of these (D-07, D-13). This is the only time the app goes online.
 */
enum class FaceModel(val title: String, val fileName: String, val bytes: Long, private val sha256: String) {
    FINDER("BlazeFace", "blaze_face_short_range.tflite", 229_746L, "b4578f35940bf5a1a655214a1cce5cab13eba73c1297cd78e1a04c2380b0152f"),
    MATCHER("EdgeFace-XS", "edgeface_dynamic_int8.tflite", 2_306_752L, "78c7240f71741ea67046a90cff9265a4d792b6968e0828a2e59e4684b8f436e2");

    val checksum get() = sha256

    fun file(context: Context) = File(File(context.filesDir, "models"), fileName)
    fun installed(context: Context) = file(context).length() == bytes

    fun delete(context: Context) { file(context).delete() }

    /** True when the model is in place afterwards. Blocking. */
    fun download(context: Context) = installed(context) || take(context) {
        (URL(SOURCE + fileName).openConnection() as HttpURLConnection).run {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            inputStream
        }
    } == this

    companion object {
        fun ready(context: Context) = entries.all { it.installed(context) }

        /** A fixed commit: what is there never changes. */
        private const val SOURCE = "https://raw.githubusercontent.com/mohdsabahat/Galleria/add4f52d4f6baed9e83d42e1e446e8df6d96d3fa/"
        private const val TIMEOUT_MS = 20_000

        /** Keep the file behind [open] if it is one of the models; null when it is not. Blocking. */
        @Synchronized
        fun take(context: Context, open: () -> InputStream?): FaceModel? {
            val dir = File(context.filesDir, "models").apply { mkdirs() }
            val part = File(dir, "incoming")
            return try {
                val sha = MessageDigest.getInstance("SHA-256")
                var size = 0L
                (open() ?: return null).use { from ->
                    part.outputStream().use { to ->
                        val buffer = ByteArray(1 shl 16)
                        while (size <= MATCHER.bytes) { // anything bigger is not a model
                            val n = from.read(buffer)
                            if (n < 0) break
                            sha.update(buffer, 0, n)
                            to.write(buffer, 0, n)
                            size += n
                        }
                    }
                }
                val hex = sha.digest().joinToString("") { "%02x".format(it) }
                entries.firstOrNull { it.sha256 == hex }?.takeIf { part.renameTo(it.file(context)) }
            } catch (_: Exception) { null } finally { part.delete() }
        }

        /** Models copied by cable into the app's own folder on shared storage are taken in too. */
        fun takeCopied(context: Context) {
            val from = File(context.getExternalFilesDir(null) ?: return, "models")
            entries.filter { !it.installed(context) }.forEach { m ->
                val f = File(from, m.fileName)
                if (f.exists()) take(context) { f.inputStream() }
            }
        }
    }
}

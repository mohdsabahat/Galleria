package dev.sabahat.photos.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.util.Half
import dev.sabahat.photos.ml.FaceModel
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Everything the owner has taught the app, in one file: people, faces, answers, corrections, favourites, settings.
 * No photos. A photo is known by its size and a hash of parts of its content, because Android numbers the same photos
 * differently on another phone.
 *
 * The file: "GALB", format version, salt, rounds, nonce, then AES-256-GCM over gzip. The key comes from the password
 * by PBKDF2. GCM also covers the header, so a changed or damaged file does not open.
 */
object Backup {
    enum class Problem { PASSWORD, NOT_A_BACKUP, NEWER, OTHER_MODEL, FAILED }
    class Failed(val problem: Problem) : Exception()

    /** [faces] is -1 when the photo was not searched for faces; [finder] is the one that did (see [IndexDb]). */
    internal class Item(val size: Long, val hash: ByteArray, val faces: Int, val favourite: Boolean, val finder: Int)
    internal class SavedFace(val item: Int, val x: Float, val y: Float, val w: Float, val h: Float, val score: Float, val px: Int, val person: Int, val look: ByteArray)
    internal class SavedPerson(val id: Int, val name: String, val relation: String, val cover: Int, val coverX: Float)
    internal class Move(val item: Int, val x: Float, val person: Int, val away: Int)
    /** An answer ([value] = which), or an open question ([value] = size of the smaller group) between people [a] and [b]. */
    internal class Pair2(val item1: Int, val x1: Float, val item2: Int, val x2: Float, val value: Int, val a: Int = 0, val b: Int = 0)

    /** An opened backup. */
    class Content internal constructor(
        val made: Long, internal val settings: JSONObject, private val items: List<Item>, private val faces: List<SavedFace>, private val people: List<SavedPerson>,
        private val moves: List<Move>, private val answers: List<Pair2>, private val questions: List<Pair2>,
    ) {
        val photos get() = items.size
        val named get() = people.count { it.name.isNotEmpty() }
        val favourites get() = items.count { it.favourite }

        /**
         * People, corrections and answers become those of the backup; favourites are added to the ones here. Photos the
         * backup does not know keep their faces, which are matched again. All or nothing. Returns how many of [photos]
         * are on this phone. Blocking.
         */
        fun restore(context: Context): Int = Indexer.alone { db ->
            FileReader.files(context)?.let(db::sync) ?: throw Failed(Problem.FAILED)
            val sizes = items.mapTo(HashSet()) { it.size }
            val here = ArrayList<kotlin.Pair<Long, Long>>()
            db.readableDatabase.rawQuery("SELECT id, size FROM photos WHERE trashed = 0 ORDER BY id", null).use { c ->
                while (c.moveToNext()) if (c.getLong(1) in sizes) here += c.getLong(0) to c.getLong(1)
            }
            // Identical files share a key: the first in the backup takes the first here, and so on.
            val byKey = HashMap<String, ArrayDeque<Long>>()
            hashes(context, here).forEachIndexed { i, h -> if (h != null) byKey.getOrPut(key(here[i].second, h)) { ArrayDeque() } += here[i].first }
            val ids = items.map { byKey[key(it.size, it.hash)]?.removeFirstOrNull() }

            val d = db.writableDatabase
            d.beginTransaction()
            try {
                for (table in listOf("people", "moves", "answers", "questions")) d.execSQL("DELETE FROM $table")
                d.execSQL("UPDATE faces SET person = -1") // numbers mean the backup's people from here on
                items.forEachIndexed { i, item ->
                    val id = ids[i] ?: return@forEachIndexed
                    if (item.faces < 0) return@forEachIndexed
                    d.delete("faces", "photo = $id", null)
                    d.execSQL("UPDATE photos SET faces = ${item.faces}, finder = ${item.finder}, tries = 0 WHERE id = $id")
                }
                for (f in faces) if (ids[f.item] != null) d.insertOrThrow("faces", null, ContentValues().apply {
                    put("photo", ids[f.item]); put("x", f.x); put("y", f.y); put("w", f.w); put("h", f.h)
                    put("score", f.score); put("px", f.px); put("person", f.person); put("look", f.look)
                })
                for (p in people) d.insertOrThrow("people", null, ContentValues().apply {
                    put("id", p.id); put("name", p.name); put("relation", p.relation.ifEmpty { null })
                    ids.getOrNull(p.cover)?.let { put("cover_photo", it); put("cover_x", p.coverX) }
                })
                for (m in moves) if (ids[m.item] != null) d.insertOrThrow("moves", null, ContentValues().apply {
                    put("photo", ids[m.item]); put("x", m.x); put("person", m.person); put("away", m.away)
                })
                fun pair(p: Pair2): ContentValues? {
                    val one = ids[p.item1] ?: return null
                    val two = ids[p.item2] ?: return null
                    return ContentValues().apply { put("photo1", one); put("x1", p.x1); put("photo2", two); put("x2", p.x2) }
                }
                for (a in answers) pair(a)?.let { it.put("answer", a.value); d.insertOrThrow("answers", null, it) }
                for (q in questions) pair(q)?.let { it.put("a", q.a); it.put("b", q.b); it.put("size", q.value); d.insertOrThrow("questions", null, it) }
                if (items.any { it.finder < IndexDb.FINDER }) d.execSQL("INSERT INTO outdated VALUES(1)") // read again, then grouped again
                d.setTransactionSuccessful()
            } finally { d.endTransaction() }
            Favourites(context).set(items.indices.filter { items[it].favourite }.mapNotNull { ids[it] }, true)
            restoreSettings(context, settings)
            ids.count { it != null }
        }
    }

    // ---------------------------------------------------------------- making and opening

    /** Blocking, some seconds. */
    fun make(context: Context, password: CharArray): ByteArray {
        val plain = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(plain)).use { write(context, it) }
        val salt = ByteArray(SALT).also { SecureRandom().nextBytes(it) }
        val nonce = ByteArray(NONCE).also { SecureRandom().nextBytes(it) }
        val header = ByteArrayOutputStream().also { o -> DataOutputStream(o).run { write(MAGIC); writeByte(VERSION); write(salt); writeInt(ROUNDS); write(nonce) } }.toByteArray()
        return header + cipher(Cipher.ENCRYPT_MODE, password, salt, ROUNDS, nonce, header).doFinal(plain.toByteArray())
    }

    /** Blocking. Throws [Failed]. The rest is read only when the start is that of a backup: the owner may pick a long video. */
    fun open(from: InputStream, password: CharArray): Content {
        val header = ByteArray(HEADER)
        try { DataInputStream(from).readFully(header) } catch (_: EOFException) { throw Failed(Problem.NOT_A_BACKUP) }
        if (!header.copyOf(MAGIC.size).contentEquals(MAGIC)) throw Failed(Problem.NOT_A_BACKUP)
        val head = DataInputStream(ByteArrayInputStream(header, MAGIC.size, HEADER - MAGIC.size))
        val version = head.readUnsignedByte()
        if (version > VERSION) throw Failed(Problem.NEWER)
        val salt = ByteArray(SALT).also(head::readFully)
        val rounds = head.readInt()
        val nonce = ByteArray(NONCE).also(head::readFully)
        if (rounds !in 1..MAX_ROUNDS) throw Failed(Problem.NOT_A_BACKUP) // anybody can write a header: do not work for hours
        val plain = try {
            cipher(Cipher.DECRYPT_MODE, password, salt, rounds, nonce, header).doFinal(from.readBytes())
        } catch (_: AEADBadTagException) { throw Failed(Problem.PASSWORD) }
        return DataInputStream(GZIPInputStream(ByteArrayInputStream(plain)).buffered()).use { read(it, version) }
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, rounds: Int, nonce: ByteArray, header: ByteArray): Cipher {
        val spec = PBEKeySpec(password, salt, rounds, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)); updateAAD(header) }
    }

    // ---------------------------------------------------------------- what is inside

    private fun write(context: Context, out: DataOutputStream) = Indexer.alone { db ->
        val d = db.readableDatabase
        val loved = Favourites(context).newestFirst().toHashSet()
        class Known(val id: Long, val size: Long, val faces: Int, val finder: Int)
        val known = ArrayList<Known>()
        d.rawQuery("SELECT id, size, faces, video, finder FROM photos WHERE trashed = 0 ORDER BY id", null).use { c ->
            while (c.moveToNext()) if (c.getLong(0) in loved || c.getInt(3) == 0 && c.getInt(2) >= 0) known += Known(c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(4))
        }
        val hashes = hashes(context, known.map { it.id to it.size })
        val saved = known.indices.filter { hashes[it] != null } // an unreadable file could not be found again
        val at = HashMap<Long, Int>()
        saved.forEachIndexed { i, k -> at[known[k].id] = i }

        out.writeUTF(FaceModel.MATCHER.checksum)
        out.writeLong(System.currentTimeMillis())
        out.writeUTF(settings(context).toString())
        out.writeInt(saved.size)
        for (k in saved) known[k].let { out.writeLong(it.size); out.write(hashes[k]!!); out.writeInt(it.faces); out.writeBoolean(it.id in loved); out.writeByte(it.finder) }

        /** Each row that [row] accepts, with a sign in front of it and one at the end. */
        fun rows(sql: String, row: (android.database.Cursor) -> (() -> Unit)?) {
            d.rawQuery(sql, null).use { c -> while (c.moveToNext()) row(c)?.let { out.writeBoolean(true); it() } }
            out.writeBoolean(false)
        }
        rows("SELECT photo, x, y, w, h, score, px, person, look FROM faces ORDER BY rowid") { c ->
            at[c.getLong(0)]?.let { i -> {
                out.writeInt(i)
                for (n in 1..5) out.writeFloat(c.getFloat(n))
                out.writeInt(c.getInt(6)); out.writeInt(c.getInt(7))
                val look = halves(c.getBlob(8))
                out.writeInt(look.size); out.write(look)
            } }
        }
        rows("SELECT id, name, relation, cover_photo, cover_x FROM people") { c -> {
            out.writeInt(c.getInt(0)); out.writeUTF(c.getString(1) ?: ""); out.writeUTF(c.getString(2) ?: "")
            out.writeInt(if (c.isNull(3)) -1 else at[c.getLong(3)] ?: -1); out.writeFloat(c.getFloat(4))
        } }
        rows("SELECT photo, x, person, away FROM moves") { c ->
            at[c.getLong(0)]?.let { i -> { out.writeInt(i); out.writeFloat(c.getFloat(1)); out.writeInt(c.getInt(2)); out.writeInt(c.getInt(3)) } }
        }
        for (sql in listOf("SELECT photo1, x1, photo2, x2, answer, 0, 0 FROM answers", "SELECT photo1, x1, photo2, x2, size, a, b FROM questions ORDER BY rowid")) rows(sql) { c ->
            val a = at[c.getLong(0)]
            val b = at[c.getLong(2)]
            if (a == null || b == null) null else ({
                out.writeInt(a); out.writeFloat(c.getFloat(1)); out.writeInt(b); out.writeFloat(c.getFloat(3))
                for (n in 4..6) out.writeInt(c.getInt(n))
            })
        }
    }

    private fun read(from: DataInputStream, version: Int): Content {
        // Face descriptions only compare with those of the same matcher. Version 1 named the finder before it.
        if (from.readUTF().substringAfter('+') != FaceModel.MATCHER.checksum) throw Failed(Problem.OTHER_MODEL)
        val made = from.readLong()
        val settings = JSONObject(from.readUTF())
        fun <T> rows(row: () -> T) = ArrayList<T>().apply { while (from.readBoolean()) add(row()) }
        fun pair() = Pair2(from.readInt(), from.readFloat(), from.readInt(), from.readFloat(), from.readInt(), from.readInt(), from.readInt())
        return Content(
            made, settings,
            List(from.readInt()) { Item(from.readLong(), ByteArray(HASH).also(from::readFully), from.readInt(), from.readBoolean(), if (version == 1) 1 else from.readUnsignedByte()) },
            rows {
                SavedFace(
                    from.readInt(), from.readFloat(), from.readFloat(), from.readFloat(), from.readFloat(), from.readFloat(), from.readInt(), from.readInt(),
                    floats(ByteArray(from.readInt()).also(from::readFully)),
                )
            },
            rows { SavedPerson(from.readInt(), from.readUTF(), from.readUTF(), from.readInt(), from.readFloat()) },
            rows { Move(from.readInt(), from.readFloat(), from.readInt(), from.readInt()) },
            rows { pair() },
            rows { pair() },
        )
    }

    /** Half precision: half the size, and far finer than matching needs. */
    private fun halves(look: ByteArray): ByteArray {
        val from = ByteBuffer.wrap(look).order(ByteOrder.LITTLE_ENDIAN)
        val to = ByteBuffer.allocate(look.size / 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(look.size / 4) { to.putShort(Half.toHalf(from.getFloat())) }
        return to.array()
    }

    private fun floats(look: ByteArray): ByteArray {
        val from = ByteBuffer.wrap(look).order(ByteOrder.LITTLE_ENDIAN)
        val to = ByteBuffer.allocate(look.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(look.size / 2) { to.putFloat(Half.toFloat(from.getShort())) }
        return to.array()
    }

    // ---------------------------------------------------------------- settings: no searches, nothing about this phone

    private val UI = listOf("theme", "dock_b", "dock_glass", "people_bubbles", "pinned_apps", "face_grouping")
    private fun ui(c: Context): SharedPreferences = c.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private fun grid(c: Context): SharedPreferences = c.getSharedPreferences("grid", Context.MODE_PRIVATE)

    private fun settings(context: Context) = JSONObject().apply {
        ui(context).all.forEach { (k, v) -> if (k in UI) put(k, v) }
        if (grid(context).contains("span")) put("span", grid(context).getInt("span", 3))
    }

    private fun restoreSettings(context: Context, from: JSONObject) {
        val ui = ui(context).edit()
        for (k in UI) when (val v = from.opt(k)) { is Boolean -> ui.putBoolean(k, v); is Int -> ui.putInt(k, v); is String -> ui.putString(k, v) }
        ui.commit()
        if (from.has("span")) grid(context).edit().putInt("span", from.getInt("span")).commit()
    }

    // ---------------------------------------------------------------- which photo is which

    private fun key(size: Long, hash: ByteArray) = "$size:" + hash.joinToString("") { "%02x".format(it) }

    /**
     * A hash of three pieces from inside each file (small files: all of it); null for one that cannot be read. The
     * start is left out: Android blanks the location there when this app may not see it.
     */
    private fun hashes(context: Context, files: List<kotlin.Pair<Long, Long>>): List<ByteArray?> {
        val original = context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
        val pool = Executors.newFixedThreadPool(4)
        try {
            return files.map { (id, size) -> pool.submit(Callable { hash(context, id, size, original) }) }.map { it.get() }
        } finally { pool.shutdownNow() }
    }

    private fun hash(context: Context, id: Long, size: Long, original: Boolean): ByteArray? = try {
        val uri: Uri = photoUri(id).let { if (original) MediaStore.setRequireOriginal(it) else it }
        context.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
            val file = FileInputStream(fd.fileDescriptor).channel
            val sha = MessageDigest.getInstance("SHA-256")
            fun piece(from: Long, bytes: Int) {
                val b = ByteBuffer.allocate(bytes)
                while (b.hasRemaining() && file.read(b, from + b.position()) > 0) { /* until full or the end */ }
                b.flip()
                sha.update(b)
            }
            if (size <= 4 * PIECE) piece(0, size.toInt()) else for (n in 1..3) piece(size / 4 * n, PIECE)
            sha.digest().copyOf(HASH)
        }
    } catch (_: Exception) { null }

    private val MAGIC = "GALB".toByteArray()
    private const val VERSION = 2 // 2: which face finder looked at each photo
    private const val SALT = 16
    private const val NONCE = 12
    private const val HEADER = 4 + 1 + SALT + 4 + NONCE
    private const val ROUNDS = 600_000
    private const val MAX_ROUNDS = 5_000_000
    private const val HASH = 16
    private const val PIECE = 16 * 1024
}

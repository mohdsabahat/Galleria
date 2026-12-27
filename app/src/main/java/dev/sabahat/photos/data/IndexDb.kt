package dev.sabahat.photos.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.sabahat.photos.ml.Face
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A file as MediaStore has it now. */
class MediaFile(val id: Long, val size: Long, val changed: Long, val video: Boolean, val taken: Long, val trashed: Boolean)

/** A file the indexer still has work on. */
class Pending(val id: Long, val video: Boolean, val info: Boolean, val faces: Boolean, val location: Boolean)

/** [total] files, [done] of them with nothing left to do; [faces] found in [withFaces] files. */
class IndexCounts(val total: Int, val done: Int, val faces: Int, val withFaces: Int)

/**
 * What was read from each file, saved file by file so that stopping at any moment loses nothing (D-47).
 * `faces` is -1 until the file has been looked at for faces; `located` is 0 until its location could be read.
 * `tries` counts attempts that never finished (a file that brings the app down): three and it is left alone.
 */
class IndexDb(context: Context) : SQLiteOpenHelper(context, "index.db", null, 5) {

    override fun onConfigure(db: SQLiteDatabase) { db.enableWriteAheadLogging() } // the screen reads while the indexer writes

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE photos(id INTEGER PRIMARY KEY, size INTEGER, changed INTEGER, video INTEGER, taken INTEGER, trashed INTEGER," +
                " info INTEGER DEFAULT 0, lat REAL, lon REAL, color INTEGER, print INTEGER, located INTEGER DEFAULT 0," +
                " faces INTEGER DEFAULT -1, tries INTEGER DEFAULT 0)",
        )
        db.execSQL("CREATE TABLE faces(photo INTEGER, x REAL, y REAL, w REAL, h REAL, score REAL, px INTEGER, look BLOB)")
        db.execSQL("CREATE INDEX faces_photo ON faces(photo)")
        people(db)
        corrections(db)
        db.execSQL(OUTDATED)
    }

    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) {
        if (from < 2) people(db) // what was read from the files stays
        if (from < 3) corrections(db)
        if (from < 4) db.execSQL(OUTDATED)
        if (from < 5) db.execSQL("INSERT INTO outdated VALUES(1)") // a new grouping rule (D-74): group once more
    }

    /** What the owner put right by hand: faces moved (`away` from whom, `person` to whom, 0 = nobody) and chosen covers. */
    private fun corrections(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE moves(photo INTEGER, x REAL, person INTEGER, away INTEGER)")
        db.execSQL("ALTER TABLE people ADD COLUMN cover_photo INTEGER")
        db.execSQL("ALTER TABLE people ADD COLUMN cover_x REAL")
    }

    /** What grouping adds (see [PeopleStore]). */
    private fun people(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE faces ADD COLUMN person INTEGER DEFAULT -1")
        db.execSQL("CREATE INDEX faces_person ON faces(person)")
        db.execSQL("CREATE TABLE people(id INTEGER PRIMARY KEY, name TEXT, relation TEXT)")
        db.execSQL("CREATE TABLE questions(a INTEGER, b INTEGER, photo1 INTEGER, x1 REAL, photo2 INTEGER, x2 REAL, size INTEGER)")
        db.execSQL("CREATE TABLE answers(photo1 INTEGER, x1 REAL, photo2 INTEGER, x2 REAL, answer INTEGER)")
    }

    /** Make the rows match [files]: new ones are added, gone ones removed, edited ones start again. */
    fun sync(files: List<MediaFile>) = write { db ->
        val known = HashMap<Long, LongArray>() // id -> size, changed, trashed
        db.rawQuery("SELECT id, size, changed, trashed FROM photos", null).use { c ->
            while (c.moveToNext()) known[c.getLong(0)] = longArrayOf(c.getLong(1), c.getLong(2), c.getLong(3))
        }
        for (f in files) {
            val old = known.remove(f.id)
            val trashed = if (f.trashed) 1L else 0L
            if (old != null && old[0] == f.size && old[1] == f.changed) {
                if (old[2] != trashed) db.execSQL("UPDATE photos SET trashed = $trashed WHERE id = ${f.id}")
                continue
            }
            if (old != null) remove(db, f.id)
            db.insert("photos", null, ContentValues().apply {
                put("id", f.id); put("size", f.size); put("changed", f.changed)
                put("video", if (f.video) 1 else 0); put("taken", f.taken); put("trashed", trashed)
            })
        }
        known.keys.forEach { remove(db, it) }
    }

    private fun remove(db: SQLiteDatabase, id: Long) {
        db.delete("faces", "photo = $id", null)
        db.delete("photos", "id = $id", null)
    }

    private fun needs(faces: Boolean, location: Boolean) =
        "(info = 0" + (if (faces) " OR faces < 0" else "") + (if (location) " OR located = 0" else "") + ")"

    /** The newest file with work left, or null. */
    fun next(faces: Boolean, location: Boolean): Pending? = readableDatabase.rawQuery(
        "SELECT id, video, info, faces, located FROM photos WHERE trashed = 0 AND tries < $TRIES AND ${needs(faces, location)}" +
            " ORDER BY taken DESC LIMIT 1", null,
    ).use { c ->
        if (!c.moveToFirst()) null
        else Pending(c.getLong(0), c.getInt(1) == 1, c.getInt(2) == 0, faces && c.getInt(3) < 0, location && c.getInt(4) == 0)
    }

    fun attempt(id: Long) = writableDatabase.execSQL("UPDATE photos SET tries = tries + 1 WHERE id = $id")

    /** Null parts were not looked at this time. */
    fun save(id: Long, info: Info?, place: Place?, faces: List<Face>?) = write { db ->
        val v = ContentValues().apply { put("tries", 0) }
        info?.let { v.put("info", 1); v.put("color", it.color); v.put("print", it.print) }
        place?.let { v.put("located", 1); v.put("lat", it.lat); v.put("lon", it.lon) }
        if (faces != null) {
            v.put("faces", faces.size)
            db.delete("faces", "photo = $id", null)
            for (f in faces) db.insert("faces", null, ContentValues().apply {
                put("photo", id); put("x", f.x); put("y", f.y); put("w", f.w); put("h", f.h)
                put("score", f.score); put("px", f.widthPx)
                put("look", ByteBuffer.allocate(f.look.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { asFloatBuffer().put(f.look) }.array())
            })
        }
        db.update("photos", v, "id = $id", null)
    }

    fun counts(faces: Boolean, location: Boolean): IndexCounts = readableDatabase.rawQuery(
        "SELECT COUNT(*), SUM(tries >= $TRIES OR NOT ${needs(faces, location)}), SUM(MAX(faces, 0)), SUM(faces > 0)" +
            " FROM photos WHERE trashed = 0", null,
    ).use { c ->
        c.moveToFirst()
        IndexCounts(c.getInt(0), c.getInt(1), c.getInt(2), c.getInt(3))
    }

    /** The average colour of every file that has one, for tiles that have no picture yet. */
    fun colors(each: (id: Long, color: Int) -> Unit) = readableDatabase.rawQuery("SELECT id, color FROM photos WHERE info = 1", null).use { c ->
        while (c.moveToNext()) if (!c.isNull(1)) each(c.getLong(0), c.getInt(1))
    }

    private fun write(work: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            work(db)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** [color] is the average colour; [print] a 64-bit picture fingerprint, close for pictures that look alike. */
    class Info(val color: Int?, val print: Long?)

    /** Both null when the file has no location. */
    class Place(val lat: Double?, val lon: Double?)

    private companion object {
        const val TRIES = 3
        const val OUTDATED = "CREATE TABLE outdated(yes INTEGER)" // a row: group everybody again
    }
}

package dev.sabahat.photos.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import dev.sabahat.photos.domain.FaceGrouping
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Where a face is: the photo and the box as parts of the picture. */
class FaceRef(val photo: Long, val x: Float, val y: Float, val w: Float, val h: Float)

/** [name] is empty while unnamed; [ids] newest first; [cover] is the face that stands for them. */
class Person(val id: Int, var name: String, var relation: String?, val ids: LongArray, val cover: FaceRef?, val count: Int = ids.size) {
    /** All the names they go by. */
    val names get() = namesIn(name)

    companion object {
        fun namesIn(text: String) = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
}

/** Something only the owner knows. */
sealed interface Question

/** Are [a] and [b] one person? */
class PersonQuestion(val id: Long, val a: Int, val b: Int) : Question

/** Are these [faces], which belong to nobody, [person]? The most alike first. */
class FaceQuestion(val person: Int, val faces: List<PeopleStore.Seen>) : Question

/**
 * The people in the index. `faces.person` is -1 for a face not grouped yet, 0 for one that fits nobody. A person
 * keeps their number, name and relation when everything is grouped again. An answer is stored by the two faces it was
 * given about, so it holds after any regrouping.
 */
class PeopleStore(private val db: IndexDb) {
    enum class Answer { SAME, DIFFERENT, UNSURE }

    /** Group what is new. A few new faces join the people there are; many mean starting over. Blocking. */
    fun update() {
        val fresh = count("SELECT COUNT(*) FROM faces WHERE person < 0")
        // While photos are read again by a new face finder, everybody stays as they are; grouping waits for the last one.
        val rereading = count("SELECT COUNT(*) FROM photos WHERE trashed = 0 AND tries < ${IndexDb.TRIES} AND faces >= 0 AND finder < ${IndexDb.FINDER}") > 0
        val outdated = !rereading && count("SELECT COUNT(*) FROM outdated") > 0 // grouped by an older rule
        if (fresh == 0 && !outdated) return
        val started = System.currentTimeMillis()
        val grouped = count("SELECT COUNT(*) FROM faces WHERE person > 0")
        if (outdated || grouped == 0 || fresh >= REGROUP_FROM && !rereading) {
            if ((1..TRIES).none { regroup() }) { startOver(); return } // the owner is busy with people: next time
        }
        assign()
        if (outdated) write { it.execSQL("DELETE FROM outdated") }
        Log.i("Indexer", "grouped $fresh new faces in ${System.currentTimeMillis() - started} ms")
    }

    /** Group everything once more, at the next [update]. Names, corrections and answers hold. */
    fun startOver() = write { it.execSQL("INSERT INTO outdated VALUES(1)") }

    private class Row(val row: Long, val photo: Long, val x: Float, val person: Int)

    /** How often the owner has said something about faces. */
    @Volatile private var said = 0

    /** False when the owner said something meanwhile: that would be lost, so nothing is written. */
    private fun regroup(): Boolean {
        val before = said
        var done = false
        val rows = ArrayList<Row>()
        val faces = ArrayList<FaceGrouping.Face>()
        val at = HashMap<Pair<Long, Float>, Int>()
        db.readableDatabase.rawQuery("SELECT rowid, photo, x, person, score, px, look FROM faces ORDER BY rowid", null).use { c ->
            while (c.moveToNext()) {
                at[c.getLong(1) to c.getFloat(2)] = rows.size
                rows += Row(c.getLong(0), c.getLong(1), c.getFloat(2), c.getInt(3))
                faces += FaceGrouping.Face(look(c.getBlob(6)), c.getFloat(4), c.getInt(5))
            }
        }
        val same = ArrayList<Pair<Int, Int>>()
        val different = ArrayList<Pair<Int, Int>>()
        val unsure = ArrayList<Pair<Int, Int>>()
        db.readableDatabase.rawQuery("SELECT photo1, x1, photo2, x2, answer FROM answers", null).use { c ->
            while (c.moveToNext()) {
                val a = at[c.getLong(0) to c.getFloat(1)] ?: continue
                val b = at[c.getLong(2) to c.getFloat(3)] ?: continue
                when (Answer.entries[c.getInt(4)]) { Answer.SAME -> same; Answer.DIFFERENT -> different; Answer.UNSURE -> unsure } += a to b
            }
        }
        // Faces moved by hand stay out of the grouping and are put where the owner said.
        val moved = HashMap<Int, Pair<Int, Int>>() // face -> to, away from
        val where = HashMap<Pair<Long, Float>, Int>()
        rows.forEachIndexed { i, r -> where[r.photo to r.x] = i }
        db.readableDatabase.rawQuery("SELECT photo, x, person, away FROM moves", null).use { c ->
            while (c.moveToNext()) where[c.getLong(0) to c.getFloat(1)]?.let { moved[it] = c.getInt(2) to c.getInt(3) }
        }
        val free = faces.indices.filter { it !in moved }
        val inFree = HashMap<Int, Int>()
        free.forEachIndexed { i, f -> inFree[f] = i }
        fun pairs(from: List<Pair<Int, Int>>) = from.mapNotNull { (a, b) -> val x = inFree[a]; val y = inFree[b]; if (x == null || y == null) null else x to y }
        val found = FaceGrouping.group(free.map { faces[it] }, pairs(same), pairs(different))
        val result = FaceGrouping.Result(
            found.groups.map { g -> IntArray(g.size) { free[g[it]] } },
            IntArray(found.typical.size) { free[found.typical[it]] },
            found.questions,
        )

        val person = IntArray(result.groups.size)
        val taken = HashSet<Int>()
        // People with a name go first: each takes the group that has most of their faces, however many others are in it.
        val named = HashSet<Int>()
        db.readableDatabase.rawQuery("SELECT id FROM people WHERE name <> ''", null).use { c -> while (c.moveToNext()) named += c.getInt(0) }
        val claims = result.groups.flatMapIndexed { g, members ->
            members.map { rows[it].person }.filter { it in named }.groupingBy { it }.eachCount().map { (id, n) -> Triple(id, g, n) }
        }.groupBy { it.first }.map { (_, all) -> all.maxBy { it.third } }
        for ((id, g, _) in claims.sortedByDescending { it.third }) if (person[g] == 0) { person[g] = id; taken += id }
        val without = named - taken // two names in one group, or a group that fell apart: they keep the faces they have

        // The others take over the number of the person most of their faces were, largest groups first.
        var last = lastNumber()
        for (g in result.groups.indices.sortedByDescending { result.groups[it].size }) {
            if (person[g] != 0) continue
            val before = result.groups[g].map { rows[it].person }.filter { it > 0 && it !in taken && it !in without }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            person[g] = before ?: ++last
            taken += person[g]
        }

        val of = IntArray(rows.size)
        result.groups.forEachIndexed { g, members -> members.forEach { of[it] = person[g] } }
        rows.forEachIndexed { i, r -> if (r.person in without) of[i] = r.person }
        moved.forEach { (face, move) -> of[face] = move.first }

        // Moved faces are examples too: whoever fits nobody so far may fit a person the owner has taught.
        val taught = moved.values.map { it.first }.filter { it > 0 }.distinct()
        if (taught.isNotEmpty()) {
            val apart = HashSet<Pair<Int, Int>>() // face, person it is not
            for ((a, b) in different) { apart += a to of[b]; apart += b to of[a] }
            val centres = taught.map { id -> FaceGrouping.centre(rows.indices.filter { of[it] == id }.map { faces[it].look }) }
            for (f in rows.indices) {
                if (of[f] != 0 || faces[f].score < FaceGrouping.ASSIGN_SCORE) continue
                val to = FaceGrouping.nearest(faces[f].look, centres)?.let { taught[it] } ?: continue
                if (to != moved[f]?.second && f to to !in apart) of[f] = to
            }
        }

        // A face chosen as somebody's picture stays theirs, however weak the detector found it.
        db.readableDatabase.rawQuery("SELECT id, cover_photo, cover_x FROM people WHERE cover_photo IS NOT NULL", null).use { c ->
            while (c.moveToNext()) {
                val face = at[c.getLong(1) to c.getFloat(2)] ?: continue
                if (of[face] == 0 && c.getInt(0) in person) of[face] = c.getInt(0)
            }
        }

        write { d ->
            if (said != before) return@write
            done = true
            d.execSQL("UPDATE faces SET person = 0")
            rows.indices.filter { of[it] > 0 }.groupBy { of[it] }.forEach { (id, members) ->
                members.chunked(500).forEach { part ->
                    d.execSQL("UPDATE faces SET person = $id WHERE rowid IN (${part.joinToString(",") { rows[it].row.toString() }})")
                }
            }
            d.execSQL("DELETE FROM questions")
            val skipped = unsure.map { (a, b) -> a to b }
            val groupOf = HashMap<Int, Int>()
            result.groups.forEachIndexed { g, members -> members.forEach { groupOf[it] = g } }
            val asked = skipped.mapNotNull { (a, b) -> val x = groupOf[a]; val y = groupOf[b]; if (x == null || y == null) null else setOf(x, y) }.toHashSet()
            for (q in result.questions) {
                if (setOf(q.a, q.b) in asked) continue
                val a = rows[result.typical[q.a]]
                val b = rows[result.typical[q.b]]
                d.insert("questions", null, ContentValues().apply {
                    put("a", person[q.a]); put("b", person[q.b])
                    put("photo1", a.photo); put("x1", a.x); put("photo2", b.photo); put("x2", b.x)
                    put("size", minOf(result.groups[q.a].size, result.groups[q.b].size))
                })
            }
        }
        return done
    }

    /** The middle of each person's faces. */
    private fun centres() = sums().mapValues { FaceGrouping.unit(it.value) }

    private fun sums(): HashMap<Int, FloatArray> {
        val sums = HashMap<Int, FloatArray>()
        db.readableDatabase.rawQuery("SELECT person, look FROM faces WHERE person > 0", null).use { c ->
            while (c.moveToNext()) {
                val look = look(c.getBlob(1))
                FaceGrouping.add(sums.getOrPut(c.getInt(0)) { FloatArray(look.size) }, look)
            }
        }
        return sums
    }

    /**
     * Groups that have become as alike as [FaceGrouping.MERGE_SIM] turn into one person, the most alike first. Only a
     * group without a name, and without a face the owner put there, goes into another; never one the owner told apart.
     * Returns the middles that are left.
     */
    private fun joinGroups(): Map<Int, FloatArray> {
        val before = said
        val sums = sums()
        val middles = HashMap(sums.mapValues { FaceGrouping.unit(it.value) })
        val own = HashSet<Int>() // stays whoever it is
        val apart = HashSet<Pair<Int, Int>>()
        db.readableDatabase.rawQuery("SELECT id FROM people WHERE name <> '' UNION SELECT person FROM moves", null).use { c -> while (c.moveToNext()) own += c.getInt(0) }
        db.readableDatabase.rawQuery(
            "SELECT f.person, g.person FROM answers a JOIN faces f ON f.photo = a.photo1 AND abs(f.x - a.x1) < 0.00001" +
                " JOIN faces g ON g.photo = a.photo2 AND abs(g.x - a.x2) < 0.00001 WHERE a.answer <> ${Answer.SAME.ordinal} UNION SELECT person, away FROM moves", null,
        ).use { c -> while (c.moveToNext()) { apart += c.getInt(0) to c.getInt(1); apart += c.getInt(1) to c.getInt(0) } }
        val joins = ArrayList<Pair<Int, Int>>() // stays, goes
        while (true) {
            var best = FaceGrouping.MERGE_SIM
            var pair: Pair<Int, Int>? = null
            val ids = middles.keys.sorted()
            for (i in ids.indices) for (j in i + 1 until ids.size) {
                val a = ids[i]
                val b = ids[j]
                if (a in own && b in own || a to b in apart) continue
                val s = FaceGrouping.likeness(middles.getValue(a), middles.getValue(b))
                if (s >= best) { best = s; pair = if (b in own) b to a else a to b }
            }
            val (stays, goes) = pair ?: break
            joins += stays to goes
            FaceGrouping.add(sums.getValue(stays), sums.getValue(goes))
            middles[stays] = FaceGrouping.unit(sums.getValue(stays))
            middles.remove(goes)
            for ((x, y) in apart.filter { it.first == goes }) { apart += stays to y; apart += y to stays }
        }
        if (joins.isEmpty()) return middles
        var done = false
        write { d -> if (said == before) { done = true; joins.forEach { (stays, goes) -> join(d, stays, goes) } } }
        if (!done) return centres() // the owner said something meanwhile: next time
        Log.i("Indexer", "joined ${joins.size} groups")
        return middles
    }

    /** Whom a face was said not to be: face -> people. With [unsure] also where the owner did not know. */
    private fun refused(unsure: Boolean): Map<Long, Set<Int>> {
        val found = HashMap<Long, MutableSet<Int>>()
        val least = if (unsure) "a.answer <> ${Answer.SAME.ordinal}" else "a.answer = ${Answer.DIFFERENT.ordinal}"
        db.readableDatabase.rawQuery(
            "SELECT f.rowid, g.person FROM answers a JOIN faces f ON f.photo = a.photo1 AND abs(f.x - a.x1) < 0.00001" +
                " JOIN faces g ON g.photo = a.photo2 AND abs(g.x - a.x2) < 0.00001 WHERE f.person <= 0 AND $least" +
                " UNION SELECT f.rowid, m.away FROM moves m JOIN faces f ON f.photo = m.photo AND abs(f.x - m.x) < 0.00001 WHERE f.person <= 0", null,
        ).use { c -> while (c.moveToNext()) found.getOrPut(c.getLong(0)) { HashSet() } += c.getInt(1) }
        return found
    }

    /**
     * Groups that turned out to be one person are joined, and faces of nobody join a person they clearly belong to: new ones, and older ones, because a person's middle moves
     * when they get more faces. One the owner took away from somebody waits for the owner. Blocking.
     */
    fun assign() {
        val centres = joinGroups()
        val ids = centres.keys.toList()
        val middles = ids.map(centres::getValue)
        val refused = refused(unsure = false)
        val join = ArrayList<Triple<Long, Int, Int>>() // face, before, after
        db.readableDatabase.rawQuery(
            "SELECT rowid, person, score, look FROM faces f WHERE person <= 0" +
                " AND NOT EXISTS(SELECT 1 FROM moves m WHERE m.photo = f.photo AND abs(m.x - f.x) < 0.00001 AND f.person = 0)", null,
        ).use { c ->
            while (c.moveToNext()) {
                val near = if (c.getFloat(2) < FaceGrouping.ASSIGN_SCORE) null else FaceGrouping.nearest(look(c.getBlob(3)), middles)?.let { ids[it] }
                val to = near?.takeIf { refused[c.getLong(0)]?.contains(it) != true } ?: NOBODY
                if (to != c.getInt(1)) join += Triple(c.getLong(0), c.getInt(1), to)
            }
        }
        // The owner may have moved one meanwhile.
        write { d -> join.forEach { (row, before, person) -> d.execSQL("UPDATE faces SET person = $person WHERE rowid = $row AND person = $before") } }
    }

    private var asked: Pair<String, List<FaceQuestion>>? = null

    /** The next few questions, both kinds in turn. Quick while nothing has changed. */
    @Synchronized
    fun round(): List<Question> {
        val now = db.readableDatabase.rawQuery(
            "SELECT (SELECT COUNT(*) || ' ' || SUM(person) || ' ' || MAX(rowid) FROM faces) || ' ' || (SELECT COUNT(*) FROM answers) || ' ' || (SELECT COUNT(*) FROM moves)" +
                " || ' ' || (SELECT COUNT(*) FROM people WHERE name <> '') || ' ' || (SELECT COUNT(*) FROM photos WHERE trashed = 0)", null,
        ).use { c -> if (c.moveToFirst()) c.getString(0) ?: "" else "" }
        val faces = asked?.takeIf { it.first == now }?.second ?: faceQuestions().also { asked = now to it }
        val here = people().mapTo(HashSet()) { it.id }
        val people = questions().filter { it.a in here && it.b in here }
        return (0 until maxOf(faces.size, people.size)).flatMap { listOfNotNull(faces.getOrNull(it), people.getOrNull(it)) }.take(ROUND)
    }

    /**
     * Faces of nobody that are like somebody with a name, but not enough to join: one question per person, the one with
     * the most faces first. Not asked when that person is already in the photo. Blocking, up to a second.
     */
    private fun faceQuestions(): List<FaceQuestion> {
        val centres = centres()
        val ids = centres.keys.toList()
        val named = HashSet<Int>()
        db.readableDatabase.rawQuery("SELECT id FROM people WHERE name <> ''", null).use { c -> while (c.moveToNext()) named += c.getInt(0) }
        if (ids.none { it in named }) return emptyList()
        val there = HashSet<Pair<Long, Int>>()
        db.readableDatabase.rawQuery("SELECT photo, person FROM faces WHERE person > 0", null).use { c -> while (c.moveToNext()) there += c.getLong(0) to c.getInt(1) }
        val refused = refused(unsure = true)
        val found = HashMap<Int, MutableList<Pair<Seen, Float>>>()
        for (s in faces("person = 0 AND score >= ${FaceGrouping.ASSIGN_SCORE} AND photo IN (SELECT id FROM photos WHERE trashed = 0)")) {
            var best = FaceGrouping.ASK_SIM
            var person = 0
            for (id in ids) FaceGrouping.likeness(s.look, centres.getValue(id)).let { if (it >= best) { best = it; person = id } }
            if (person !in named || s.face.photo to person in there || refused[s.row]?.contains(person) == true) continue
            found.getOrPut(person) { ArrayList() } += s to best
        }
        return found.map { (person, faces) -> FaceQuestion(person, faces.sortedByDescending { it.second }.take(ASK_AT_ONCE).map { it.first }) }
            .sortedByDescending { it.faces.size }
    }

    /** [yes] are the person asked about; the others are not, or the owner does not know ([rest]). Remembered for every later grouping. */
    fun answer(q: FaceQuestion, yes: Collection<Seen>, rest: Answer) {
        val others = q.faces.filter { it !in yes }
        write { d ->
            said++
            // An answer is about two faces; the best one that was not put there by hand stands for the person.
            if (others.isNotEmpty()) d.rawQuery(
                "SELECT photo, x FROM faces f WHERE person = ${q.person} ORDER BY EXISTS(SELECT 1 FROM moves m WHERE m.photo = f.photo AND abs(m.x - f.x) < 0.00001), px * score DESC LIMIT 1", null,
            ).use { c ->
                if (c.moveToFirst()) for (s in others) d.insert("answers", null, ContentValues().apply {
                    put("photo1", s.face.photo); put("x1", s.face.x); put("photo2", c.getLong(0)); put("x2", c.getFloat(1)); put("answer", rest.ordinal)
                })
            }
        }
        if (yes.isNotEmpty()) move(NOBODY, yes.toList(), q.person)
    }

    /** Every face that belongs to nobody, newest photo first. */
    fun unknown(): List<Seen> = faces("person = 0 AND photo IN (SELECT id FROM photos WHERE trashed = 0) ORDER BY (SELECT taken FROM photos WHERE id = photo) DESC, photo DESC, px DESC", looks = false)

    fun unknownCount() = count("SELECT COUNT(*) FROM faces WHERE person = 0 AND photo IN (SELECT id FROM photos WHERE trashed = 0)")

    /** A face in one photo. [person] is 0 or less when it belongs to nobody; [name] is empty while unnamed; [row] is its place in the index. */
    class InPhoto(val row: Long, val person: Int, val name: String, val face: FaceRef)

    /** Everybody in [photo]: named people, then unnamed ones, then every face that belongs to nobody. */
    fun inPhoto(photo: Long): List<InPhoto> = db.readableDatabase.rawQuery(
        "SELECT f.rowid, f.person, p.name, f.x, f.y, f.w, f.h FROM faces f LEFT JOIN people p ON p.id = f.person" +
            " WHERE f.photo = $photo ORDER BY f.px DESC", null,
    ).use { c ->
        val found = ArrayList<InPhoto>()
        while (c.moveToNext()) {
            val person = c.getInt(1)
            if (person > 0 && found.any { it.person == person }) continue
            found += InPhoto(c.getLong(0), person, c.getString(2) ?: "", FaceRef(photo, c.getFloat(3), c.getFloat(4), c.getFloat(5), c.getFloat(6)))
        }
        found.sortedBy { if (it.person <= 0) 2 else if (it.name.isEmpty()) 1 else 0 }
    }

    /** Everybody with a photo that is not in the trash, most photographed first. */
    fun people(): List<Person> {
        class Found {
            var name = ""
            var relation: String? = null
            val ids = LinkedHashSet<Long>()
            var cover: FaceRef? = null
            var best = 0f
        }
        val found = HashMap<Int, Found>()
        db.readableDatabase.rawQuery(
            "SELECT f.person, p.name, p.relation, f.photo, f.x, f.y, f.w, f.h," +
                " CASE WHEN f.photo = p.cover_photo AND abs(f.x - p.cover_x) < 0.00001 THEN 1e9 ELSE f.px * f.score END FROM faces f" +
                " JOIN photos ph ON ph.id = f.photo LEFT JOIN people p ON p.id = f.person" +
                " WHERE f.person > 0 AND ph.trashed = 0 ORDER BY ph.taken DESC, ph.id DESC", null,
        ).use { c ->
            while (c.moveToNext()) {
                val one = found.getOrPut(c.getInt(0)) { Found().apply { name = c.getString(1) ?: ""; relation = c.getString(2) } }
                one.ids += c.getLong(3)
                if (c.getFloat(8) > one.best) {
                    one.best = c.getFloat(8)
                    one.cover = FaceRef(c.getLong(3), c.getFloat(4), c.getFloat(5), c.getFloat(6), c.getFloat(7))
                }
            }
        }
        return found.map { (id, f) -> Person(id, f.name, f.relation, f.ids.toLongArray(), f.cover) }
            .sortedWith(compareByDescending<Person> { it.count }.thenBy { it.id })
    }

    /**
     * How many people are in each photo of [person], named or not. A face less than a third as high as the biggest one
     * there is somebody in the background and is not counted.
     */
    fun facesPerPhoto(person: Int): Map<Long, Int> = db.readableDatabase.rawQuery(
        "SELECT f.photo, COUNT(*) FROM faces f JOIN (SELECT photo, MAX(h) AS top FROM faces" +
            " WHERE photo IN (SELECT photo FROM faces WHERE person = $person) GROUP BY photo) b ON b.photo = f.photo" +
            " WHERE f.person = $person OR f.h * 3 >= b.top GROUP BY f.photo", null,
    ).use { c -> HashMap<Long, Int>().apply { while (c.moveToNext()) put(c.getLong(0), c.getInt(1)) } }

    /** Where [person] is in each of their photos. */
    fun faceOf(person: Int): Map<Long, FaceRef> = db.readableDatabase.rawQuery("SELECT photo, x, y, w, h FROM faces WHERE person = $person ORDER BY px", null).use { c ->
        HashMap<Long, FaceRef>().apply { while (c.moveToNext()) put(c.getLong(0), FaceRef(c.getLong(0), c.getFloat(1), c.getFloat(2), c.getFloat(3), c.getFloat(4))) }
    }

    fun name(person: Int, name: String, relation: String?) = write { d ->
        row(d, person)
        d.update("people", ContentValues().apply { put("name", name); put("relation", relation) }, "id = $person", null)
    }

    /** The face of [person] in [photo] stands for them from now on. */
    fun cover(person: Int, photo: Long) = write { d ->
        row(d, person)
        d.execSQL("UPDATE people SET cover_photo = $photo, cover_x = (SELECT x FROM faces WHERE person = $person AND photo = $photo ORDER BY px DESC LIMIT 1) WHERE id = $person")
    }

    private fun row(d: SQLiteDatabase, person: Int) = d.execSQL("INSERT OR IGNORE INTO people(id, name) VALUES($person, '')")

    private fun lastNumber() = count("SELECT MAX(IFNULL((SELECT MAX(id) FROM people), 0), IFNULL((SELECT MAX(person) FROM faces), 0))")

    /** A face with its row in the index. [look] is empty in long lists, where nobody compares. */
    class Seen(val row: Long, val face: FaceRef, val look: FloatArray)

    private fun faces(where: String, looks: Boolean = true): List<Seen> = db.readableDatabase.rawQuery("SELECT rowid, photo, x, y, w, h${if (looks) ", look" else ""} FROM faces WHERE $where", null).use { c ->
        ArrayList<Seen>().apply {
            while (c.moveToNext()) add(Seen(c.getLong(0), FaceRef(c.getLong(1), c.getFloat(2), c.getFloat(3), c.getFloat(4), c.getFloat(5)), if (looks) look(c.getBlob(6)) else NO_LOOK))
        }
    }

    /** One face, by its place in the index. */
    fun face(row: Long) = faces("rowid = $row")

    /** The faces of [person] in these photos. */
    fun facesIn(person: Int, photos: Collection<Long>) = faces("person = $person AND photo IN (${photos.joinToString(",")})")

    /**
     * Take [moving] from [from] and give it to [to] ([NEW_PERSON], or [NOBODY]). The owner's word is kept for every
     * later grouping. Returns the number they went to.
     */
    fun move(from: Int, moving: List<Seen>, to: Int): Int {
        val target = if (to == NEW_PERSON) lastNumber() + 1 else to
        write { d ->
            said++
            if (target > 0) row(d, target)
            for (s in moving) {
                d.execSQL("UPDATE faces SET person = $target WHERE rowid = ${s.row}")
                d.delete("moves", "photo = ${s.face.photo} AND abs(x - ${s.face.x}) < 0.00001", null)
                d.insert("moves", null, ContentValues().apply { put("photo", s.face.photo); put("x", s.face.x); put("person", target); put("away", from) })
            }
            d.execSQL("DELETE FROM questions WHERE (a = $from OR b = $from) AND NOT EXISTS (SELECT 1 FROM faces WHERE person = $from)")
        }
        return target
    }

    /** Faces still with [from] that are more like the ones just moved away than like the rest. */
    fun lookAlikes(from: Int, moved: List<Seen>): List<Seen> {
        val left = faces("person = $from")
        if (left.isEmpty() || moved.isEmpty()) return emptyList()
        val gone = FaceGrouping.centre(moved.map { it.look })
        val rest = FaceGrouping.centre(left.map { it.look })
        return left.map { it to FaceGrouping.likeness(it.look, gone) }.filter { (s, near) -> near >= LOOK_ALIKE && near > FaceGrouping.likeness(s.look, rest) + 0.02f }
            .sortedByDescending { it.second }.take(LOOK_ALIKES).map { it.first }
    }

    /** The ones that matter most first: about somebody with a name, then both groups large. */
    fun questions(): List<PersonQuestion> = db.readableDatabase.rawQuery("SELECT rowid, a, b FROM questions ORDER BY EXISTS(SELECT 1 FROM people WHERE id IN (a, b) AND name <> '') DESC, size DESC, rowid", null).use { c ->
        ArrayList<PersonQuestion>().apply { while (c.moveToNext()) add(PersonQuestion(c.getLong(0), c.getInt(1), c.getInt(2))) }
    }

    /** Remember the answer and act on it at once; grouping again is not needed for that. */
    fun answer(q: PersonQuestion, answer: Answer) = write { d ->
        said++
        d.execSQL("INSERT INTO answers SELECT photo1, x1, photo2, x2, ${answer.ordinal} FROM questions WHERE rowid = ${q.id}")
        d.execSQL("DELETE FROM questions WHERE rowid = ${q.id}")
        if (answer != Answer.SAME) return@write
        // The one with a name stays; without names, the first.
        val named = d.rawQuery("SELECT id FROM people WHERE id IN (${q.a}, ${q.b}) ORDER BY id = ${q.a} DESC", null)
            .use { if (it.moveToFirst()) it.getInt(0) else q.a }
        val other = if (named == q.a) q.b else q.a
        join(d, named, other)
    }

    /** Everything of [other] is [named]'s from now on. */
    private fun join(d: SQLiteDatabase, named: Int, other: Int) {
        d.execSQL("UPDATE faces SET person = $named WHERE person = $other")
        d.execSQL("UPDATE moves SET person = $named WHERE person = $other")
        d.execSQL("UPDATE moves SET away = $named WHERE away = $other")
        d.execSQL("DELETE FROM people WHERE id = $other")
        d.execSQL("UPDATE questions SET a = $named WHERE a = $other")
        d.execSQL("UPDATE questions SET b = $named WHERE b = $other")
        d.execSQL("DELETE FROM questions WHERE a = b")
        d.execSQL("DELETE FROM questions WHERE rowid NOT IN (SELECT MIN(rowid) FROM questions GROUP BY MIN(a, b), MAX(a, b))")
    }

    private fun count(sql: String) = db.readableDatabase.rawQuery(sql, null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    private fun write(work: (SQLiteDatabase) -> Unit) {
        val d = db.writableDatabase
        d.beginTransaction()
        try {
            work(d)
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
    }

    private fun look(bytes: ByteArray) = FloatArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }

    companion object {
        const val NOBODY = 0
        const val NEW_PERSON = -1
        private const val REGROUP_FROM = 200
        private const val LOOK_ALIKE = 0.45f
        private const val LOOK_ALIKES = 30
        private const val ASK_AT_ONCE = 9
        private const val ROUND = 5
        private const val TRIES = 3
        private val NO_LOOK = FloatArray(0)
    }
}

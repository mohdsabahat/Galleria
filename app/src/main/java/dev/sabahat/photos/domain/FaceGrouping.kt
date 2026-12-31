package dev.sabahat.photos.domain

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * Which faces are the same person: the Kotlin port of tools/faces/cluster_faces.py (D-19). Plain code, no Android.
 *
 * 1. Only clear, large faces start a group: average-linkage clustering, cut at cosine distance [CORE_DIST].
 * 2. Groups of at least [MIN_CLUSTER] whose centres are very alike are joined; fairly alike ones become a question.
 * 3. The other faces, also clear ones that found no group, join one only when they clearly belong to it.
 *
 * Answers hold: faces in [same] end up together, faces in [different] never do. A [look] has length 1.
 */
object FaceGrouping {
    class Face(val look: FloatArray, val score: Float, val widthPx: Int)

    /** Groups [a] and [b] (indexes into [Result.groups]) may be one person. */
    class Question(val a: Int, val b: Int, val similarity: Float)

    /** [groups] are face indexes; [typical] is the face closest to each group's centre. */
    class Result(val groups: List<IntArray>, val typical: IntArray, val questions: List<Question>)

    private const val CORE_SCORE = 0.85f
    private const val CORE_PX = 60
    private const val CORE_DIST = 0.60f
    private const val MAX_CORE = 10_000 // 100 MB of distances; an app may have 256 MB. The largest faces go first
    const val MERGE_SIM = 0.60f
    const val ASK_SIM = 0.45f
    private const val ASSIGN_SIM = 0.55f
    private const val ASSIGN_MARGIN = 0.05f
    const val ASSIGN_SCORE = 0.6f // below this the detector is often wrong: hands, cloth (D-74)
    const val MIN_CLUSTER = 3

    private const val STEPS = 10_000
    private const val NEVER = Short.MAX_VALUE

    private class Group(val faces: MutableList<Int>, val sum: FloatArray) {
        var centre = unit(sum)
    }

    fun group(faces: List<Face>, same: List<Pair<Int, Int>> = emptyList(), different: List<Pair<Int, Int>> = emptyList()): Result {
        val core = faces.indices.filter { faces[it].score >= CORE_SCORE && faces[it].widthPx >= CORE_PX }
            .let { all -> if (all.size <= MAX_CORE) all else all.sortedByDescending { faces[it].widthPx }.take(MAX_CORE).sorted() }.toIntArray()
        val cluster = linkage(faces, core, different) // position in core -> cluster number

        val at = HashMap<Int, Int>() // face -> position in core
        core.forEachIndexed { i, f -> at[f] = i }
        for ((a, b) in same) {
            val x = cluster[at[a] ?: continue]
            val y = cluster[at[b] ?: continue]
            if (x != y) for (i in cluster.indices) if (cluster[i] == y) cluster[i] = x
        }

        val length = if (faces.isEmpty()) 0 else faces[0].look.size
        val groups = core.indices.groupBy { cluster[it] }.values.filter { it.size >= MIN_CLUSTER }.map { positions ->
            val sum = FloatArray(length)
            positions.forEach { add(sum, faces[core[it]].look) }
            Group(positions.mapTo(ArrayList()) { core[it] }, sum)
        }.toMutableList()

        fun blocked(a: Group, b: Group): Boolean {
            if (different.isEmpty()) return false
            val x = a.faces.toHashSet()
            val y = b.faces.toHashSet()
            return different.any { (p, q) -> p in x && q in y || q in x && p in y }
        }

        // Join the most alike pair until none is alike enough.
        val alike = Array(groups.size) { i -> FloatArray(groups.size) { j -> if (j > i) dot(groups[i].centre, groups[j].centre) else -1f } }
        val gone = BooleanArray(groups.size)
        val refused = HashSet<Long>()
        while (true) {
            var best = MERGE_SIM
            var bi = -1
            var bj = -1
            for (i in groups.indices) if (!gone[i]) for (j in i + 1 until groups.size) {
                if (!gone[j] && alike[i][j] >= best && i * 100_000L + j !in refused) { best = alike[i][j]; bi = i; bj = j }
            }
            if (bi < 0) break
            if (blocked(groups[bi], groups[bj])) { refused += bi * 100_000L + bj; continue }
            val into = groups[bi]
            into.faces += groups[bj].faces
            add(into.sum, groups[bj].sum)
            into.centre = unit(into.sum)
            gone[bj] = true
            for (k in groups.indices) if (k != bi && !gone[k]) {
                alike[minOf(bi, k)][maxOf(bi, k)] = dot(into.centre, groups[k].centre)
                refused -= minOf(bi, k) * 100_000L + maxOf(bi, k)
            }
        }

        val kept = groups.filterIndexed { i, _ -> !gone[i] }
        val questions = ArrayList<Question>()
        for (i in kept.indices) for (j in i + 1 until kept.size) {
            val s = dot(kept[i].centre, kept[j].centre)
            if (s >= ASK_SIM && s < MERGE_SIM && !blocked(kept[i], kept[j])) questions += Question(i, j, s)
        }

        val typical = IntArray(kept.size) { g -> kept[g].faces.maxByOrNull { dot(faces[it].look, kept[g].centre) }!! }
        val centres = kept.map { it.centre }
        val groupOf = IntArray(faces.size) { -1 }
        kept.forEachIndexed { g, group -> group.faces.forEach { groupOf[it] = g } }
        val apart = HashMap<Int, MutableSet<Int>>() // face -> groups it is not one of
        for ((a, b) in different) {
            if (groupOf[a] < 0 && groupOf[b] >= 0) apart.getOrPut(a) { HashSet() } += groupOf[b]
            if (groupOf[b] < 0 && groupOf[a] >= 0) apart.getOrPut(b) { HashSet() } += groupOf[a]
        }
        for (f in faces.indices) {
            if (groupOf[f] >= 0 || faces[f].score < ASSIGN_SCORE) continue
            nearest(faces[f].look, centres)?.let { if (apart[f]?.contains(it) != true) kept[it].faces += f }
        }
        return Result(kept.map { it.faces.toIntArray() }, typical, questions.sortedByDescending { it.similarity })
    }

    /** The centre [look] clearly belongs to, or null. */
    fun nearest(look: FloatArray, centres: List<FloatArray>): Int? {
        var best = -1f
        var second = -1f
        var at = -1
        for (i in centres.indices) {
            val s = dot(look, centres[i])
            if (s > best) { second = best; best = s; at = i } else if (s > second) second = s
        }
        return at.takeIf { it >= 0 && best >= ASSIGN_SIM && best - second >= ASSIGN_MARGIN }
    }

    /** The centre of a group of looks: their mean, at length 1. */
    fun centre(looks: List<FloatArray>): FloatArray {
        val sum = FloatArray(looks[0].size)
        looks.forEach { add(sum, it) }
        return unit(sum)
    }

    /** How alike two looks are: 1 is the same. */
    fun likeness(a: FloatArray, b: FloatArray) = dot(a, b)

    /**
     * Average-linkage clustering by nearest-neighbour chains, cut at [CORE_DIST]. The distances of all pairs are kept
     * as whole steps of 1/[STEPS] in two bytes each (6,000 faces are 36 MB). A pair that may not be joined is infinitely far apart, and
     * averaging keeps it so for every cluster that holds it.
     */
    private fun linkage(faces: List<Face>, core: IntArray, different: List<Pair<Int, Int>>): IntArray {
        val n = core.size
        if (n < 2) return IntArray(n)
        val pairs = n.toLong() * (n - 1) / 2
        val d = ByteBuffer.allocateDirect((pairs * 2).toInt()).order(ByteOrder.nativeOrder()).asShortBuffer()
        fun index(i: Int, j: Int): Int {
            val a = if (i < j) i else j
            val b = if (i < j) j else i
            return (a.toLong() * (2 * n - a - 1) / 2).toInt() + (b - a - 1)
        }
        val workers = 2
        (0 until workers).map { w ->
            thread(priority = Thread.MIN_PRIORITY) {
                var i = w
                while (i < n - 1) {
                    val a = faces[core[i]].look
                    val from = index(i, i + 1)
                    for (j in i + 1 until n) d.put(from + j - i - 1, ((1f - dot(a, faces[core[j]].look)) * STEPS).roundToInt().toShort())
                    i += workers
                }
            }
        }.forEach { it.join() }

        val at = HashMap<Int, Int>()
        core.forEachIndexed { i, f -> at[f] = i }
        for ((a, b) in different) {
            val i = at[a] ?: continue
            val j = at[b] ?: continue
            if (i != j) d.put(index(i, j), NEVER)
        }
        return chain(d, n, ::index)
    }

    private fun chain(d: ShortBuffer, n: Int, index: (Int, Int) -> Int): IntArray {
        val active = BooleanArray(n) { true }
        val size = IntArray(n) { 1 }
        val joinedTo = IntArray(n) { it }
        val chain = IntArray(n + 1)
        var length = 0
        var left = n
        var first = 0
        while (left > 1) {
            if (length == 0) {
                while (!active[first]) first++
                chain[length++] = first
            }
            val a = chain[length - 1]
            val before = if (length > 1) chain[length - 2] else -1
            var b = before
            var nearest = if (before >= 0) d.get(index(a, before)) else NEVER
            for (x in 0 until n) if (active[x] && x != a) {
                val distance = d.get(index(a, x))
                if (distance < nearest) { nearest = distance; b = x }
            }
            if (b < 0 || nearest > CORE_DIST * STEPS) { // nothing can come closer later: this cluster is finished
                active[a] = false
                left--
                length--
            } else if (b == before) {
                for (x in 0 until n) if (active[x] && x != a && x != b) {
                    val to = index(a, x)
                    val p = d.get(to)
                    val q = d.get(index(b, x))
                    d.put(to, if (p == NEVER || q == NEVER) NEVER else ((size[a].toFloat() * p + size[b].toFloat() * q) / (size[a] + size[b])).roundToInt().toShort())
                }
                size[a] += size[b]
                active[b] = false
                joinedTo[b] = a
                left--
                length -= 2
            } else chain[length++] = b
        }
        return IntArray(n) { var x = it; while (joinedTo[x] != x) x = joinedTo[x]; x }
    }

    fun add(to: FloatArray, v: FloatArray) { for (i in to.indices) to[i] += v[i] }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    /** [v] at length 1. */
    fun unit(v: FloatArray): FloatArray {
        val length = kotlin.math.sqrt(dot(v, v)).coerceAtLeast(1e-12f)
        return FloatArray(v.size) { v[it] / length }
    }
}

package dev.sabahat.photos.domain

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * What a search text means, and which photos have all of it. Plain code, no Android.
 *
 * The text is read word by word, longest known phrase first: a person (by any of their names), a relation, a date, a
 * kind of file, a place. A word only started counts too. Every term must match; a word nothing is known about matches nothing.
 * "not Sam" leaves out the photos that match the next term; "not Sam or Alex" leaves out both.
 */
class Search(
    people: List<Someone>,
    relations: List<String>,
    private val screenshots: Set<Long>,
    private val videos: Set<Long>,
    private val favourites: Set<Long>,
    private val today: LocalDate,
    places: Map<String, Set<Long>> = emptyMap(),
) {
    /** [names] are all the names one person goes by. */
    class Someone(val names: List<String>, val relation: String?, val ids: LongArray)

    class Photo(val id: Long, val day: LocalDate)

    enum class Kind { PERSON, DATE, TYPE, PLACE, UNKNOWN }

    /** [label] is what the chip shows; searching for the labels again gives the same terms. */
    class Term(val label: String, val kind: Kind, val excluded: Boolean = false, val matches: (Photo) -> Boolean)

    private val names = HashMap<String, Term>()
    private val known = HashMap<String, Term>() // relations, dates, kinds of file
    private val places = HashMap<String, Term>() // without accents: "Orleans" finds Orléans
    private var longest = 4 // words in one term

    init {
        val byName = LinkedHashMap<String, Pair<String, HashSet<Long>>>()
        people.forEach { p ->
            p.names.forEach { n -> byName.getOrPut(n.lowercase()) { n to HashSet() }.second.addAll(p.ids.asList()) }
        }
        byName.forEach { (key, value) -> names[key] = person(value.first, value.second) }

        fun related(label: String, which: Set<String>) =
            person(label, people.filter { it.relation in which }.flatMapTo(HashSet()) { it.ids.asList() })
        relations.forEach { r ->
            val term = related(r, setOf(r))
            known[r.lowercase()] = term
            known[r.lowercase() + "s"] = term
        }
        known["family"] = related("Family", FAMILY)

        fun type(label: String, ids: Set<Long>, vararg words: String) {
            val term = Term(label, Kind.TYPE) { it.id in ids }
            words.forEach { known[it] = term }
        }
        type("Screenshots", screenshots, "screenshots", "screenshot")
        type("Videos", videos, "videos", "video")
        type("Favourites", favourites, "favourites", "favourite", "favorites", "favorite")

        fun date(label: String, matches: (LocalDate) -> Boolean) {
            known[label.lowercase()] = Term(label, Kind.DATE) { matches(it.day) }
        }
        val monday = today.with(DayOfWeek.MONDAY)
        val lastMonth = today.minusMonths(1)
        date("Today") { it == today }
        date("Yesterday") { it == today.minusDays(1) }
        date("This week") { it >= monday }
        date("This month") { it.year == today.year && it.month == today.month }
        date("Last month") { it.year == lastMonth.year && it.month == lastMonth.month }
        date("This year") { it.year == today.year }
        date("Last year") { it.year == today.year - 1 }
        places.entries.groupBy { plain(words(it.key).joinToString(" ")) }.forEach { (key, same) ->
            if (key.isEmpty()) return@forEach
            val ids = same.flatMapTo(HashSet()) { it.value }
            this.places[key] = Term(same[0].key, Kind.PLACE) { it.id in ids }
            longest = maxOf(longest, key.count { it == ' ' } + 1)
        }
        Month.entries.forEach { m -> date(m.getDisplayName(TextStyle.FULL, Locale.ENGLISH)) { it.month == m } }
    }

    private fun words(text: String) = text.split(SEPARATORS).filter { it.isNotEmpty() }

    private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()

    private fun person(label: String, ids: Set<Long>) = Term(label, Kind.PERSON) { it.id in ids }

    fun read(text: String): List<Term> {
        val words = words(text)
        val found = ArrayList<Term>()
        var i = 0
        var not = false      // the next term is left out
        var lastNot = false  // the last one was: "or" carries on
        while (i < words.size) {
            when (words[i].lowercase()) {
                in NOT -> { not = true; i++; continue }
                "or", "nor" -> if (lastNot) { not = true; i++; continue }
            }
            var take = minOf(longest, words.size - i)
            var term: Term? = null
            while (take > 0) {
                val phrase = words.subList(i, i + take).joinToString(" ").lowercase()
                term = names[phrase] ?: known[phrase] ?: places[plain(phrase)]
                if (term != null) break
                take--
            }
            if (term == null) {
                take = 1
                val word = words[i].lowercase()
                if (word in FILLER) { i++; continue }
                term = year(word) ?: started(word) ?: Term(words[i], Kind.UNKNOWN) { false }
            }
            // A name that is not known must not be ignored: the owner would think that person was left out.
            if (not && term.kind != Kind.UNKNOWN) term = without(term)
            lastNot = not
            not = false
            val label = term.label
            if (found.none { it.label == label }) found += term
            i += take
        }
        return found
    }

    private fun without(t: Term) = Term("$NOT_LABEL ${t.label}", t.kind, excluded = true) { !t.matches(it) }

    private fun year(word: String): Term? {
        val year = word.takeIf { YEAR.matches(it) }?.toInt() ?: return null
        return Term(word, Kind.DATE) { it.day.year == year }
    }

    /** A name, a month, a kind of file or a place, typed only in part. */
    private fun started(word: String): Term? {
        if (word.length < 2) return null
        names.entries.filter { (name, _) -> name.startsWith(word) || name.split(' ').any { it.startsWith(word) } }
            .minByOrNull { it.key }?.let { return it.value }
        if (word.length < 3) return null
        known.entries.filter { it.key.startsWith(word) }.minByOrNull { it.key }?.let { return it.value }
        val start = plain(word)
        return places.entries.filter { (name, _) -> name.startsWith(start) || name.split(' ').any { it.startsWith(start) } }.minByOrNull { it.key }?.value
    }

    /** The photos that have everything in [terms], in the order of [photos]. */
    fun find(terms: List<Term>, photos: List<Photo>): LongArray {
        if (terms.isEmpty()) return LongArray(0)
        val found = ArrayList<Long>()
        for (p in photos) if (terms.all { it.matches(p) }) found += p.id
        return found.toLongArray()
    }

    companion object {
        /** What a term to leave out starts with. */
        const val NOT_LABEL = "not"
        private val NOT = setOf(NOT_LABEL, "without", "except", "excluding")
        private val SEPARATORS = Regex("[\\s,&+]+")
        private val ACCENTS = Regex("\\p{Mn}+")
        private val YEAR = Regex("(19|20)\\d\\d")
        private val FILLER = setOf("and", "but", "with", "in", "at", "near", "of", "the", "my", "photos", "pics", "from")
        private val FAMILY = setOf("Partner", "Child", "Father", "Mother", "Sister", "Brother", "Cousin", "Relative")
    }
}

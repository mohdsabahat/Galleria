package dev.sabahat.photos.data

import android.content.Context

/** The photos taken in one town, oldest first. */
class Place(val town: PlaceNames.Town, val ids: LongArray) {
    val name get() = town.name
}

/**
 * Where the photos are from. [list] is null while the names are not downloaded; [located] photos have a position.
 * [named] is for searching: the photos of every town, part of a town, region and country.
 */
class Places(val located: Int, val list: List<Place>?, val named: Map<String, Set<Long>> = emptyMap()) {
    companion object {
        /** Blocking. Most photographed first. */
        fun load(context: Context): Places {
            val spots = Indexer.places.located()
            val names = PlaceNames.open(context) ?: return Places(spots.size, null)
            // Photos taken in one spot are many: look each spot (about 100 m) up once.
            val known = HashMap<Long, PlaceNames.Town?>()
            val towns = LinkedHashMap<String, Pair<PlaceNames.Town, ArrayList<Long>>>()
            val named = HashMap<String, HashSet<Long>>()
            for (s in spots) {
                val town = known.getOrPut(Math.round(s.lat * 1000) * 1_000_000 + Math.round(s.lon * 1000)) { names.find(s.lat, s.lon) } ?: continue
                towns.getOrPut("${town.name}|${town.around}") { town to ArrayList() }.second += s.id
                for (n in listOf(town.name, town.area, town.region, town.country)) if (!n.isNullOrEmpty()) named.getOrPut(n) { HashSet() } += s.id
            }
            return Places(spots.size, towns.values.map { (town, ids) -> Place(town, ids.toLongArray()) }.sortedByDescending { it.ids.size }, named)
        }

        private fun town(context: Context, photo: Long): PlaceNames.Town? {
            val at = Indexer.places.position(photo) ?: return null
            return PlaceNames.open(context)?.find(at.lat, at.lon)
        }

        /** "Baga, Goa, India" for one photo; null without a position or a name. Blocking. */
        fun of(context: Context, photo: Long): String? =
            town(context, photo)?.let { listOfNotNull(it.area, it.name, it.around.ifEmpty { null }).joinToString(", ") }

        /** The same without region and country, for a heading. Blocking. */
        fun short(context: Context, photo: Long): String? =
            town(context, photo)?.let { listOfNotNull(it.area, it.name).joinToString(", ") }
    }
}

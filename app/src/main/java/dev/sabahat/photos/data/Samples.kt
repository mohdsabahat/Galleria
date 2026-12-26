package dev.sabahat.photos.data

import kotlin.random.Random

/**
 * Placeholder people and places for screens whose real data comes later (M3 places, M4 people, M5 search).
 * Photos are picked from the library at random, so they do NOT show the person or place they are filed under.
 * Every screen using this says "Sample data".
 */
class Samples(private val photos: Photos) {
    class Person(var name: String, var relation: String?, val count: Int, val ids: LongArray)
    class Place(val name: String, val count: Int, val lat: Double, val lon: Double, val ids: LongArray)

    private val random = Random(7)

    /** Up to [n] random photos, oldest first. */
    private fun pick(n: Int): LongArray =
        IntArray(minOf(n, photos.size)) { random.nextInt(photos.size) }.distinct().sorted().map { photos.ids[it] }.toLongArray()

    val people: List<Person> = listOf(
        420 to "Me", 247 to "Partner", 180 to "Sister", 122 to "Friend", 96 to "Father", 74 to null, 61 to "Friend",
        40 to null, 33 to "Cousin", 21 to null, 14 to "Colleague", 9 to null, 6 to null, 4 to null,
    ).plus(List(26) { (30 - it) to null }).sortedByDescending { it.first }.mapIndexed { i, (count, relation) -> Person("Person ${i + 1}", relation, count, pick(count)) }

    val places: List<Place> = listOf(
        Triple("New Delhi", 1242, 28.61 to 77.21), Triple("Goa", 812, 15.49 to 73.83), Triple("Agra", 476, 27.18 to 78.01),
        Triple("Mumbai", 210, 19.08 to 72.88), Triple("Jaipur", 164, 26.91 to 75.79), Triple("Bengaluru", 120, 12.97 to 77.59),
        Triple("Srinagar", 88, 34.08 to 74.80), Triple("Kolkata", 52, 22.57 to 88.36), Triple("Hyderabad", 31, 17.39 to 78.49),
    ).map { (name, count, at) -> Place(name, count, at.first, at.second, pick(count)) }
}

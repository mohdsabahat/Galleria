package dev.sabahat.photos.data

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The names of 238,000 towns (GeoNames, CC BY 4.0), to turn a photo's position into a name on this phone. One file,
 * downloaded once when the owner asks (D-80); its layout is described in tools/places/make_places.py. It is mapped,
 * not read into memory.
 */
class PlaceNames private constructor(private val b: ByteBuffer) {
    /** [name] is the town, [area] the part of it or the village right there when that says more. */
    class Town(val name: String, val area: String?, val region: String, val country: String, val lat: Double, val lon: Double) {
        /** "Goa, India" */
        val around get() = listOf(region, country).filter { it.isNotEmpty() && it != name }.distinct().joinToString(", ")
    }

    private val regions: Array<Pair<String, String>>
    private val cells: Int
    private val nameStarts: Int
    private val lats: Int
    private val lons: Int
    private val regionOf: Int
    private val sizes: Int
    private val kinds: Int
    private val lengths: Int
    private val names: Int

    init {
        require(text(0, 4) == "GPLC" && b.get(4).toInt() == 1)
        var at = 7
        regions = Array(u16(5)) {
            val length = u8(at + 2)
            (text(at, 2) to text(at + 3, length)).also { at += 3 + length }
        }
        val n = b.getInt(at)
        cells = at + 4
        nameStarts = cells + 4 * CELLS
        lats = nameStarts + 4 * CELLS
        lons = lats + 2 * n
        regionOf = lons + 2 * n
        sizes = regionOf + 2 * n
        kinds = sizes + n
        lengths = kinds + n
        names = lengths + n
    }

    private fun u8(at: Int) = b.get(at).toInt() and 0xFF
    private fun u16(at: Int) = b.getShort(at).toInt() and 0xFFFF
    private fun text(at: Int, length: Int) = String(ByteArray(length) { b.get(at + it) })

    /** One town seen while looking: where its name is, how far, how many people. */
    private class Seen(val town: Int, val nameAt: Int, val lat: Double, val lon: Double, val km: Double, val people: Double, val reach: Double)

    /**
     * The town a position belongs to; null far from any. A town reaches further the more people it has. Where several
     * reach, the one whose middle is nearest for its size wins, but a village inside a city does not.
     */
    fun find(lat: Double, lon: Double): Town? {
        val row = (lat + 90).toInt().coerceIn(0, 179)
        val column = (lon + 180).toInt().coerceIn(0, 359)
        val perLon = KM_PER_DEGREE * cos(lat * PI / 180)
        var nearest: Seen? = null
        val reaching = ArrayList<Seen>()
        for (r in maxOf(0, row - 1)..minOf(179, row + 1)) for (c in column - 1..column + 1) {
            val col = (c + 360) % 360
            val cell = r * 360 + col
            var nameAt = names + b.getInt(nameStarts + 4 * cell)
            for (t in b.getInt(cells + 4 * cell) until b.getInt(cells + 4 * cell + 4)) {
                val y = r - 90 + u16(lats + 2 * t) / 1000.0
                val x = col - 180 + u16(lons + 2 * t) / 1000.0
                val km = hypot((y - lat) * KM_PER_DEGREE, ((x - lon + 540) % 360 - 180) * perLon)
                val near = nearest
                val people = u8(sizes + t).let { if (it == 0) 0.0 else 1.1.pow(it) }
                val reach = minOf(MAX_REACH_KM, 0.25 * sqrt(people / 1000))
                val covers = km <= reach && u8(kinds + t) == 0
                if (covers || near == null || km < near.km) {
                    val seen = Seen(t, nameAt, y, x, km, people, reach)
                    if (covers) reaching += seen
                    if (near == null || km < near.km) nearest = seen
                }
                nameAt += u8(lengths + t)
            }
        }
        val near = nearest?.takeIf { it.km <= FAR_KM } ?: return null
        val largest = reaching.maxByOrNull { it.people }
        val town = if (largest == null) near else {
            val within = name(largest) + " " // "Paris 18 Buttes-Montmartre" is Paris
            reaching.filter { it.people >= largest.people * VILLAGE && !name(it).startsWith(within) }.minByOrNull { it.km / it.reach } ?: largest
        }
        val (country, region) = regions[u16(regionOf + 2 * town.town)]
        return Town(name(town), name(near).takeIf { it != name(town) && near.km <= AREA_KM }, region, Locale("", country).displayCountry, town.lat, town.lon)
    }

    private fun name(s: Seen) = text(s.nameAt, u8(lengths + s.town))

    companion object {
        private const val CELLS = 180 * 360 + 1
        private const val KM_PER_DEGREE = 111.2
        private const val MAX_REACH_KM = 40.0
        private const val FAR_KM = 50.0
        private const val AREA_KM = 3.0
        private const val VILLAGE = 0.02

        private const val SOURCE = "https://raw.githubusercontent.com/mohdsabahat/Galleria/ee76b14121d18c64a53fb5619fd95f3fb8bae551/places-1.gz"
        private const val SHA256 = "c69725c32f5ef9f612c26f2f40186bbeca460c61b34d0496d72ae006982f0d70"
        private const val BYTES = 5109638L // unpacked
        private const val TIMEOUT_MS = 20_000

        private fun file(context: Context) = File(context.filesDir, "places-1.bin")
        fun installed(context: Context) = file(context).length() == BYTES
        fun delete(context: Context) { opened = null; file(context).delete() }

        private var opened: PlaceNames? = null

        /** Null while the file is not there. */
        @Synchronized
        fun open(context: Context): PlaceNames? = opened ?: if (!installed(context)) null else try {
            FileInputStream(file(context)).channel.use { PlaceNames(it.map(FileChannel.MapMode.READ_ONLY, 0, it.size())) }.also { opened = it }
        } catch (_: Exception) { null }

        /** True when the names are in place afterwards. Blocking. */
        fun download(context: Context): Boolean = installed(context) || try {
            val packed = (URL(SOURCE).openConnection() as HttpURLConnection).run {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                inputStream.use { it.readBytes() }
            }
            val sha = MessageDigest.getInstance("SHA-256").digest(packed).joinToString("") { "%02x".format(it) }
            val part = File(context.filesDir, "places.part")
            sha == SHA256 && try {
                part.outputStream().use { to -> GZIPInputStream(packed.inputStream()).use { it.copyTo(to) } }
                part.renameTo(file(context))
            } finally { part.delete() }
        } catch (_: Exception) { false }
    }
}

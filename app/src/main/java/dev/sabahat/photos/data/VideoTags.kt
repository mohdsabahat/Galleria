package dev.sabahat.photos.data

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * The hidden details of MP4 and MOV files. Android's own reader knows only one of the three places a location can be
 * in, and would call the other files safe: "©xyz" (Android phones), "loci" (3GP and MP4 tools), "keys" (iPhone).
 */
internal object VideoTags {
    private class Box(val type: String, val at: Int, val body: Int, val end: Int)

    /** Tag name to text, for example "©xyz" or "com.apple.quicktime.model". Empty for other kinds of video. */
    fun read(file: FileChannel): Map<String, String> {
        val (_, b) = index(file) ?: return emptyMap()
        val found = LinkedHashMap<String, String>()
        boxes(b, 8, b.size).forEach { box ->
            collect(b, box, found)
            if (box.type == "trak") boxes(b, box.body, box.end).forEach { collect(b, it, found) }
        }
        return found
    }

    fun location(tags: Map<String, String>) =
        tags.entries.firstOrNull { it.key == "©xyz" || it.key == "loci" || it.key.contains("location.ISO6709") }?.value

    /** Blanks every tag and date in a file this app wrote itself. Sizes stay the same, so nothing has to move. */
    fun scrub(file: File) = RandomAccessFile(file, "rw").use { f ->
        val (at, b) = index(f.channel) ?: error("no index")
        fun walk(from: Int, to: Int) {
            boxes(b, from, to).forEach { box ->
                when (box.type) {
                    "udta", "meta" -> { "free".forEachIndexed { i, c -> b[box.at + 4 + i] = c.code.toByte() }; b.fill(0, box.body, box.end) }
                    "mvhd", "tkhd", "mdhd" -> b.fill(0, box.body + 4, box.body + 4 + if (b[box.body].toInt() == 1) 16 else 8)
                    "trak", "mdia" -> walk(box.body, box.end)
                }
            }
        }
        walk(8, b.size)
        f.seek(at)
        f.write(b)
    }

    /** Where the "moov" box starts, and the box itself. */
    private fun index(file: FileChannel): Pair<Long, ByteArray>? {
        var at = 0L
        val head = ByteBuffer.allocate(16)
        while (at + 8 <= file.size()) {
            head.clear()
            file.read(head, at)
            var size = head.getInt(0).toLong() and 0xFFFFFFFFL
            if (size == 1L) size = head.getLong(8) else if (size == 0L) size = file.size() - at
            if (size < 8) return null
            if (name(head.array(), 4) == "moov") {
                require(size < 64 shl 20 && at + size <= file.size()) { "damaged" }
                val all = ByteBuffer.allocate(size.toInt())
                while (all.hasRemaining() && file.read(all, at + all.position()) > 0) Unit
                return at to all.array()
            }
            at += size
        }
        return null
    }

    private fun collect(b: ByteArray, box: Box, found: MutableMap<String, String>) {
        when (box.type) {
            "udta" -> boxes(b, box.body, box.end).forEach {
                when {
                    it.type == "meta" -> collect(b, it, found)
                    it.type == "loci" -> found["loci"] = place(b, it)
                    it.type[0] == '©' -> found[it.type] = text(b, it, 4) // two bytes of length, two of language
                }
            }
            "meta" -> {
                val start = if (name(b, box.body + 4) == "hdlr") box.body else box.body + 4 // QuickTime has no version field
                val parts = boxes(b, start, box.end)
                val keys = parts.firstOrNull { it.type == "keys" }?.let { k -> boxes(b, k.body + 8, k.end).map { String(b, it.body, it.end - it.body) } }
                parts.firstOrNull { it.type == "ilst" }?.let { list ->
                    boxes(b, list.body, list.end).forEach { item ->
                        val data = boxes(b, item.body, item.end).firstOrNull { it.type == "data" } ?: return@forEach
                        found[keys?.getOrNull(ByteBuffer.wrap(b).getInt(item.at + 4) - 1) ?: item.type] = text(b, data, 8)
                    }
                }
            }
        }
    }

    private fun boxes(b: ByteArray, from: Int, to: Int): List<Box> {
        val list = ArrayList<Box>()
        var at = from
        while (at + 8 <= to) {
            val size = ByteBuffer.wrap(b).getInt(at)
            if (size < 8 || size > to - at) break
            list += Box(name(b, at + 4), at, at + 8, at + size)
            at += size
        }
        return list
    }

    private fun name(b: ByteArray, at: Int) = if (at + 4 <= b.size) String(b, at, 4, Charsets.ISO_8859_1) else ""

    private fun text(b: ByteArray, box: Box, skip: Int) =
        if (box.body + skip >= box.end) "" else String(b, box.body + skip, minOf(box.end - box.body - skip, 500)).filter { it >= ' ' }

    private fun place(b: ByteArray, box: Box): String {
        var i = box.body + 6
        if (b[i] == 0xFE.toByte() || b[i] == 0xFF.toByte()) { while (b[i].toInt() != 0 || b[i + 1].toInt() != 0) i += 2; i++ } else while (b[i].toInt() != 0) i++
        val at = ByteBuffer.wrap(b)
        return "%.5f, %.5f".format(at.getInt(i + 6) / 65536.0, at.getInt(i + 2) / 65536.0)
    }
}

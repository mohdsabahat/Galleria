package dev.sabahat.photos.data

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Asks GitHub for the newest release. Only when the owner taps the button or has switched on suggestions; nothing about the phone or photos is sent. */
object UpdateCheck {
    private const val LATEST = "https://api.github.com/repos/mohdsabahat/Galleria/releases/latest"

    class Release(val version: String, val download: String)

    /** The newest release, or null when it could not be asked. Blocking. */
    fun latest(): Release? = try {
        val connection = URL(LATEST).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "update-check")
        try {
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }
            Release(
                json.getString("tag_name").removePrefix("v").substringBefore('-'),
                apk?.getString("browser_download_url") ?: json.getString("html_url"),
            )
        } finally { connection.disconnect() }
    } catch (_: Exception) { null }

    /** Whether [mine] is a major version or at least three minor ones before [latest]. */
    fun farBehind(mine: String, latest: String): Boolean {
        val (major, minor) = numbers(mine)
        val (newMajor, newMinor) = numbers(latest)
        return newMajor > major || newMajor == major && newMinor - minor >= 3
    }

    private fun numbers(version: String) = version.split('.').map { it.toIntOrNull() ?: 0 }.let { it.getOrElse(0) { 0 } to it.getOrElse(1) { 0 } }

    /** Whether version [a] (x.y.z) comes after [b]. */
    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }
        val x = parts(a)
        val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }
}

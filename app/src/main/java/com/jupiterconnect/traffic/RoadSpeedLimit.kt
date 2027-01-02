package com.jupiterconnect.traffic

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Speed limit of the road the rider is on, from OpenStreetMap's free Overpass
 * API. The over-speed alert's Auto mode uses it: the manual limit is only the
 * fallback when the road has no maxspeed tag (common on small Indian roads).
 *
 * Keyless and cached per ~110 m cell, so riding along one road costs one
 * request. A failed request is not cached: the next fix retries.
 */
object RoadSpeedLimit {

    private const val ENDPOINT = "https://overpass-api.de/api/interpreter"

    /** Drivable ways only: a footpath at 10 km/h must not set the alert. */
    private val DRIVABLE = setOf(
        "motorway", "trunk", "primary", "secondary", "tertiary", "unclassified",
        "residential", "living_street", "service", "motorway_link", "trunk_link",
        "primary_link", "secondary_link", "tertiary_link",
    )

    /** OSM maxspeed tag -> km/h. Null for "none", "walk" or junk. */
    fun parseMaxspeed(raw: String?): Int? {
        val text = raw?.trim()?.lowercase(Locale.US).orEmpty()
        if (text.isEmpty()) return null
        val number = Regex("\\d+(?:\\.\\d+)?").find(text)?.value?.toDoubleOrNull()
            ?: return null
        val kmh = if (text.contains("mph")) number * 1.609344 else number
        return kmh.roundToInt().takeIf { it in 10..150 }
    }

    /**
     * One limit from all ways at the fix: the most common tag wins and a tie
     * goes to the higher limit, so a service lane beside a main road cannot
     * lower the alert.
     */
    fun pickLimit(values: List<Int>): Int? = values.groupingBy { it }.eachCount()
        .entries
        .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }
            .thenByDescending { it.key })
        .firstOrNull()?.key

    private data class Cached(val limit: Int?, val atMs: Long)

    private const val TTL_MS = 10 * 60_000L
    private const val MAX_ENTRIES = 64
    private val cache = object : LinkedHashMap<String, Cached>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) =
            size > MAX_ENTRIES
    }

    /** ~110 m cell: one lookup is reused while riding along the same road. */
    fun cellKey(lat: Double, lng: Double): String =
        String.format(Locale.US, "%.3f,%.3f", lat, lng)

    @Synchronized
    private fun cached(key: String, nowMs: Long): Cached? =
        cache[key]?.takeIf { nowMs - it.atMs < TTL_MS }

    @Synchronized
    private fun store(key: String, limit: Int?, nowMs: Long) {
        cache[key] = Cached(limit, nowMs)
    }

    /** Blocking network call: run it on a background dispatcher. */
    fun limitNear(lat: Double, lng: Double, nowMs: Long = System.currentTimeMillis()): Int? {
        val key = cellKey(lat, lng)
        cached(key, nowMs)?.let { return it.limit }
        val query = "[out:json][timeout:8];way(around:25," +
            String.format(Locale.US, "%.6f,%.6f", lat, lng) +
            ")[\"highway\"][\"maxspeed\"];out tags;"
        val body = post(query) ?: return null
        val elements = runCatching { JSONObject(body).optJSONArray("elements") }
            .getOrNull() ?: return null
        val values = buildList {
            for (i in 0 until elements.length()) {
                val tags = elements.optJSONObject(i)?.optJSONObject("tags") ?: continue
                if (tags.optString("highway") !in DRIVABLE) continue
                parseMaxspeed(tags.optString("maxspeed"))?.let { add(it) }
            }
        }
        val limit = pickLimit(values)
        store(key, limit, nowMs)
        return limit
    }

    private fun post(query: String): String? = runCatching {
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 10000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("User-Agent", "JupiterConnect/1.4")
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        val body = "data=" + URLEncoder.encode(query, "UTF-8")
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        conn.disconnect()
        text
    }.getOrNull()
}

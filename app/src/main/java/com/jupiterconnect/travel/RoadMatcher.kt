package com.jupiterconnect.travel

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Snaps sparse Timeline/GPS polylines to real OpenStreetMap road geometry.
 *
 * Google Timeline exports are point samples, not road paths. Drawing straight
 * lines between those samples produced diagonal strokes across blocks. OSRM's
 * keyless route API returns the actual road centre-line between the samples.
 * The original track id/time/distance are retained; only the rendered path is
 * replaced. A failed request leaves the original polyline intact for retry.
 */
object RoadMatcher {
    private const val ENDPOINT = "https://router.project-osrm.org/route/v1/driving/"
    private const val CHUNK_POINTS = 12
    private const val MIN_POINT_SEPARATION_M = 0.75

    data class MatchedPath(
        val points: List<Pair<Double, Double>>,
        val roadDistanceM: Double,
    )

    fun match(original: List<Pair<Double, Double>>): MatchedPath? {
        if (original.size < 2) return null
        val out = ArrayList<Pair<Double, Double>>(original.size * 12)
        var roadDistance = 0.0
        var start = 0
        while (start < original.size - 1) {
            val end = minOf(start + CHUNK_POINTS, original.size)
            val chunk = original.subList(start, end)
            val routed = routeChunk(chunk)
                ?: routeChunk(listOf(chunk.first(), chunk.last()))
                ?: return null
            if (routed.points.size < 2) return null
            if (out.isEmpty()) {
                out.addAll(routed.points)
            } else {
                out.addAll(routed.points.drop(1))
            }
            roadDistance += routed.roadDistanceM
            if (end >= original.size) break
            // Reuse the boundary point so adjacent chunks connect exactly.
            start = end - 1
        }
        val cleaned = dedupe(out)
        if (cleaned.size < 2) return null
        return MatchedPath(cleaned, roadDistance)
    }

    private fun dedupe(points: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>(points.size)
        for (p in points) {
            val last = out.lastOrNull()
            if (last == null || TrackGeometry.haversineM(last.first, last.second, p.first, p.second)
                >= MIN_POINT_SEPARATION_M
            ) {
                out.add(p)
            }
        }
        return out
    }

    private fun routeChunk(chunk: List<Pair<Double, Double>>): MatchedPath? {
        if (chunk.size < 2) return null
        val coordinates = chunk.joinToString(";") { (lat, lng) ->
            "${format(lng)},${format(lat)}"
        }
        val query = "?overview=full&geometries=geojson&continue_straight=true&annotations=false"
        val conn = (URL(ENDPOINT + coordinates + query).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "JupiterConnect/1.5 (road coverage)")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                .orEmpty()
            if (code !in 200..299 || body.isBlank()) return null
            parseRoute(body)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseRoute(body: String): MatchedPath? {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (json.optString("code") != "Ok") return null
        val route = json.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val coords = route.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return null
        val points = ArrayList<Pair<Double, Double>>(coords.length())
        for (i in 0 until coords.length()) {
            val pair = coords.optJSONArray(i) ?: continue
            val lng = pair.optDouble(0, Double.NaN)
            val lat = pair.optDouble(1, Double.NaN)
            if (lat in -90.0..90.0 && lng in -180.0..180.0) points += lat to lng
        }
        if (points.size < 2) return null
        return MatchedPath(points, route.optDouble("distance", 0.0).coerceAtLeast(0.0))
    }

    private fun format(value: Double): String =
        String.format(java.util.Locale.US, "%.6f", value)
}

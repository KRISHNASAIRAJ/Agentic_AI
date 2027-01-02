package com.jupiterconnect.travel

import kotlin.math.roundToInt

/** Google's encoded-polyline algorithm at 1e5 precision (~1.1 m). Pure JVM. */
object PolylineCodec {
    private const val FACTOR = 100_000L

    fun encode(points: List<Pair<Double, Double>>): String {
        if (points.isEmpty()) return ""
        val sb = StringBuilder(points.size * 5)
        var lastLat = 0L
        var lastLng = 0L
        for ((lat, lng) in points) {
            val eLat = (lat * FACTOR).roundToInt().toLong()
            val eLng = (lng * FACTOR).roundToInt().toLong()
            appendDelta(sb, eLat - lastLat)
            appendDelta(sb, eLng - lastLng)
            lastLat = eLat
            lastLng = eLng
        }
        return sb.toString()
    }

    fun decode(encoded: String): List<Pair<Double, Double>> {
        if (encoded.isEmpty()) return emptyList()
        val out = ArrayList<Pair<Double, Double>>()
        var idx = 0
        var lat = 0L
        var lng = 0L
        while (idx < encoded.length) {
            val dLat = readDelta(encoded, idx)
            idx = dLat.second
            if (idx >= encoded.length) break
            val dLng = readDelta(encoded, idx)
            idx = dLng.second
            lat += dLat.first
            lng += dLng.first
            out += lat / FACTOR.toDouble() to lng / FACTOR.toDouble()
        }
        return out
    }

    private fun appendDelta(sb: StringBuilder, delta: Long) {
        var v = if (delta < 0) (delta shl 1).inv() else (delta shl 1)
        while (v >= 0x20L) {
            sb.append(((0x20L or (v and 0x1fL)) + 63L).toInt().toChar())
            v = v ushr 5
        }
        sb.append((v + 63L).toInt().toChar())
    }

    private fun readDelta(s: String, start: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var idx = start
        while (idx < s.length) {
            val b = s[idx++].code - 63
            if (b < 0) break
            result = result or ((b and 0x1f).toLong() shl shift)
            shift += 5
            if (b < 0x20) break
        }
        val delta = if ((result and 1L) != 0L) (result ushr 1).inv() else (result ushr 1)
        return delta to idx
    }
}

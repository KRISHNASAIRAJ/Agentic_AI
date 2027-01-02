package com.jupiterconnect.travel

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Pure geometry helpers shared by the Timeline importer, live recorder and map. */
object TrackGeometry {
    private const val EARTH_R = 6_371_000.0
    private val DEGREE_COORD = Regex(
        """^\s*(-?\d+(?:\.\d+)?)\s*°?\s*,\s*(-?\d+(?:\.\d+)?)\s*°?\s*$"""
    )

    /** Parses Google Timeline's `"17.3850°, 78.4867°"` and plain `"17.38, 78.48"`. */
    fun parseLatLng(text: String): Pair<Double, Double>? {
        val m = DEGREE_COORD.matchEntire(text) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lng = m.groupValues[2].toDoubleOrNull() ?: return null
        return if (lat in -90.0..90.0 && lng in -180.0..180.0) lat to lng else null
    }

    fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2).let { it * it }
        return 2 * EARTH_R * atan2(sqrt(a), sqrt(1.0 - a.coerceAtMost(1.0)))
    }

    fun distanceM(points: List<TrackPoint>): Double {
        var total = 0.0
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            total += haversineM(a.lat, a.lng, b.lat, b.lng)
        }
        return total
    }

    fun bounds(points: List<TrackPoint>): Bounds? {
        if (points.isEmpty()) return null
        var minLat = 90.0
        var minLng = 180.0
        var maxLat = -90.0
        var maxLng = -180.0
        for (p in points) {
            minLat = min(minLat, p.lat)
            minLng = min(minLng, p.lng)
            maxLat = max(maxLat, p.lat)
            maxLng = max(maxLng, p.lng)
        }
        return Bounds(minLat, minLng, maxLat, maxLng)
    }

    /**
     * Iterative Douglas-Peucker in local metres. Avoids recursion depth on long
     * live rides, and caps work by never solving a subrange smaller than 2.
     */
    fun simplify(points: List<TrackPoint>, toleranceM: Double): List<TrackPoint> {
        if (points.size <= 2) return points
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.size - 1] = true
        val stack = ArrayDeque<IntArray>()
        stack.addLast(intArrayOf(0, points.size - 1))
        val baseLat = points[points.size / 2].lat
        val mLat = 111_320.0
        val mLng = 111_320.0 * cos(Math.toRadians(baseLat)).coerceAtLeast(0.01)
        while (stack.isNotEmpty()) {
            val (start, end) = stack.removeLast().let { it[0] to it[1] }
            if (end - start <= 1) continue
            val a = points[start]
            val b = points[end]
            val ax = a.lng * mLng
            val ay = a.lat * mLat
            val bx = b.lng * mLng
            val by = b.lat * mLat
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            var farthest = start + 1
            var maxDistSq = -1.0
            for (i in start + 1 until end) {
                val px = points[i].lng * mLng - ax
                val py = points[i].lat * mLat - ay
                val distSq = if (lenSq <= 1e-9) {
                    px * px + py * py
                } else {
                    val t = ((px * dx + py * dy) / lenSq).coerceIn(0.0, 1.0)
                    val ex = px - t * dx
                    val ey = py - t * dy
                    ex * ex + ey * ey
                }
                if (distSq > maxDistSq) {
                    maxDistSq = distSq
                    farthest = i
                }
            }
            if (maxDistSq > toleranceM * toleranceM) {
                keep[farthest] = true
                stack.addLast(intArrayOf(start, farthest))
                stack.addLast(intArrayOf(farthest, end))
            }
        }
        return points.filterIndexed { i, _ -> keep[i] }
    }

    /**
     * Split a chronologically ordered point list on long time gaps or jumps too
     * fast to be one continuous journey. Returns only segments with >= 2 points.
     */
    fun splitSegments(
        points: List<TrackPoint>,
        maxGapMs: Long = 120 * 60_000L,
        maxSpeedMps: Double = 45.0,
    ): List<List<TrackPoint>> {
        if (points.size < 2) return emptyList()
        val sorted = points.sortedBy { it.timeMs }
        val out = ArrayList<List<TrackPoint>>()
        var current = ArrayList<TrackPoint>()
        current.add(sorted.first())
        for (i in 1 until sorted.size) {
            val prev = current.last()
            val next = sorted[i]
            val dt = (next.timeMs - prev.timeMs) / 1000.0
            val dist = haversineM(prev.lat, prev.lng, next.lat, next.lng)
            val tooFar = dt > 0 && dist / dt > maxSpeedMps && dist > 200.0
            val longGap = next.timeMs - prev.timeMs > maxGapMs
            if (tooFar || longGap || next.timeMs <= prev.timeMs) {
                if (current.size >= 2) out += current.toList()
                current = ArrayList()
            }
            current.add(next)
        }
        if (current.size >= 2) out += current
        return out
    }

    /** Drops duplicate, stationary and out-of-range fixes; used by the live recorder. */
    fun cleanLiveFix(
        prev: TrackPoint?,
        candidate: TrackPoint,
        nowMs: Long,
        maxAccuracyM: Float = 45f,
        minMoveM: Double = 4.0,
    ): Boolean {
        if (candidate.lat !in -90.0..90.0 || candidate.lng !in -180.0..180.0) return false
        if (candidate.accuracyM > 0f && candidate.accuracyM > maxAccuracyM) return false
        if (candidate.timeMs > nowMs + 60_000L || nowMs - candidate.timeMs > 15_000L) return false
        if (prev == null) return true
        if (candidate.timeMs <= prev.timeMs) return false
        val moved = haversineM(prev.lat, prev.lng, candidate.lat, candidate.lng)
        if (moved < minMoveM) return false
        val dt = (candidate.timeMs - prev.timeMs) / 1000.0
        if (dt > 0 && moved / dt > 45.0 && moved > 120.0) return false
        return true
    }

    fun intensityBucket(visits: Int): Int = when {
        visits <= 1 -> 0
        visits == 2 -> 1
        visits <= 4 -> 2
        else -> 3
    }

    /** Stable short content hash for idempotent imports. */
    fun sha256Short(text: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(16)
    }

    fun parseIsoMs(value: String): Long = runCatching {
        value.trim().let {
            when {
                it.isEmpty() -> 0L
                it.toLongOrNull() != null -> it.toLong()
                else -> java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli()
            }
        }
    }.getOrDefault(0L)

    /** 23 May cutoff given as an instant in Asia/Kolkata. */
    fun cutoffFor(dateText: String = "2026-05-23"): Long {
        val ist = java.time.ZoneId.of("Asia/Kolkata")
        return java.time.LocalDate.parse(dateText).atStartOfDay(ist).toInstant().toEpochMilli()
    }

    fun istDay(ms: Long): String {
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
            .withZone(java.time.ZoneId.of("Asia/Kolkata"))
        return java.time.Instant.ofEpochMilli(ms).atZone(fmt.zone).format(fmt)
    }
}

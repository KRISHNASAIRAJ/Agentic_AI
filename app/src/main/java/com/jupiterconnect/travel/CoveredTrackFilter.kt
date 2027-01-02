package com.jupiterconnect.travel

import kotlin.math.cos

/**
 * Product filter for the Find → Covered map.
 *
 * Coverage is local-only: the fixed 23 May 2026 cutoff, only road journeys the
 * rider asked to count (car, motorcycle/bicycle and metro), and geometry inside
 * a 30 km square around the current fix. Hyderabad is the fallback centre when
 * location is unavailable. Bus, train, walking and generic/unknown movement
 * are deliberately excluded.
 */
object CoveredTrackFilter {
    const val HYDERABAD_LAT = 17.3850
    const val HYDERABAD_LNG = 78.4867

    /** Half-width of the local coverage square, in metres. */
    const val REGION_HALF_SIDE_M = 30_000.0

    /** Street-level camera used when opening Covered. */
    const val CAMERA_ZOOM = 19.0

    private const val METRES_PER_DEGREE = 111_320.0

    private val CAR_MODES = setOf(
        "IN_PASSENGER_VEHICLE",
        "IN_CAR",
        "CAR",
        "DRIVING",
        "DRIVE",
        "IN_TAXI",
        "TAXI",
        "IN_FOUR_WHEELER_VEHICLE",
        "FOUR_WHEELER",
    )

    private val BIKE_MODES = setOf(
        "MOTORCYCLING",
        "MOTORCYCLE",
        "ON_MOTORCYCLE",
        "IN_TWO_WHEELER_VEHICLE",
        "TWO_WHEELER",
        "TWO_WHEELER_VEHICLE",
        "SCOOTER",
        "ON_BICYCLE",
        "BICYCLING",
        "CYCLING",
        "BIKING",
    )

    private val METRO_MODES = setOf(
        "IN_SUBWAY",
        "SUBWAY",
        "METRO",
        "IN_METRO",
        "METRO_RAIL",
        "RAPID_TRANSIT",
        "IN_RAPID_TRANSIT",
    )

    fun cutoffMs(): Long = TrackGeometry.cutoffFor("2026-05-23")

    fun isAllowedMode(mode: String?): Boolean {
        val normalized = mode?.trim()?.uppercase().orEmpty()
        return normalized in CAR_MODES ||
            normalized in BIKE_MODES ||
            normalized in METRO_MODES
    }

    fun isAfterCutoff(track: TravelTrack, cutoffMs: Long = cutoffMs()): Boolean =
        track.endedAt >= cutoffMs || track.startedAt >= cutoffMs

    /**
     * Cheap mode/time/bounds check followed by an exact decoded-point test.
     * Used by the background road-matching queue so excluded journeys do not
     * consume OSRM requests.
     */
    fun isRoadMatchCandidate(
        track: TravelTrack,
        centerLat: Double = HYDERABAD_LAT,
        centerLng: Double = HYDERABAD_LNG,
        cutoffMs: Long = cutoffMs(),
    ): Boolean {
        if (!isAllowedMode(track.mode) || !isAfterCutoff(track, cutoffMs)) return false
        if (!boundsIntersectRegion(track, centerLat, centerLng)) return false
        return PolylineCodec.decode(track.path).any { (lat, lng) ->
            withinRegion(lat, lng, centerLat, centerLng)
        }
    }

    /**
     * Selects and clips tracks for display. A long journey leaving the region
     * is cut at the 30 km boundary instead of drawing a line to another city.
     * The source count still counts the original journey once; [CoveredSelection.tracks]
     * contains the clipped polyline chunks for rendering and local distance.
     */
    fun select(
        tracks: List<TravelTrack>,
        centerLat: Double = HYDERABAD_LAT,
        centerLng: Double = HYDERABAD_LNG,
        cutoffMs: Long = cutoffMs(),
    ): CoveredSelection {
        val display = ArrayList<TravelTrack>()
        var sourceCount = 0
        var distanceM = 0.0
        var pendingRoadMatch = 0

        for (track in tracks) {
            if (!isAllowedMode(track.mode) || !isAfterCutoff(track, cutoffMs)) continue
            if (!boundsIntersectRegion(track, centerLat, centerLng)) continue
            val points = PolylineCodec.decode(track.path)
            if (points.none { (lat, lng) -> withinRegion(lat, lng, centerLat, centerLng) }) continue
            // Imported Timeline samples are sparse straight chords. Never draw
            // them across blocks before OSRM replaces them with road geometry.
            if (track.source == "timeline" && !track.roadMatched) {
                pendingRoadMatch++
                continue
            }

            var renderedAny = false
            for (chunk in clipPathToRegion(points, centerLat, centerLng)) {
                val rendered = toDisplayTrack(track, chunk) ?: continue
                display += rendered
                distanceM += rendered.distanceM
                renderedAny = true
            }
            if (renderedAny) sourceCount++
        }

        return CoveredSelection(
            tracks = display,
            sourceCount = sourceCount,
            totalDistanceM = distanceM,
            pendingRoadMatch = pendingRoadMatch,
            centerLat = centerLat,
            centerLng = centerLng,
        )
    }

    /** Approximate distance of a track's bounding-box centre, for queue priority. */
    fun centerDistanceM(
        track: TravelTrack,
        centerLat: Double,
        centerLng: Double,
    ): Double = TrackGeometry.haversineM(
        centerLat, centerLng,
        (track.minLat + track.maxLat) * 0.5,
        (track.minLng + track.maxLng) * 0.5,
    )

    internal fun withinRegion(
        lat: Double,
        lng: Double,
        centerLat: Double,
        centerLng: Double,
    ): Boolean {
        val (minLat, maxLat, minLng, maxLng) = regionBounds(centerLat, centerLng)
        return lat in minLat..maxLat && lng in minLng..maxLng
    }

    internal fun regionBounds(
        centerLat: Double,
        centerLng: Double,
    ): RegionBounds {
        val latDelta = REGION_HALF_SIDE_M / METRES_PER_DEGREE
        val lngDelta = REGION_HALF_SIDE_M /
            (METRES_PER_DEGREE * cos(Math.toRadians(centerLat)).coerceAtLeast(0.01))
        return RegionBounds(
            minLat = centerLat - latDelta,
            maxLat = centerLat + latDelta,
            minLng = centerLng - lngDelta,
            maxLng = centerLng + lngDelta,
        )
    }

    private fun boundsIntersectRegion(
        track: TravelTrack,
        centerLat: Double,
        centerLng: Double,
    ): Boolean {
        val b = regionBounds(centerLat, centerLng)
        return track.maxLat >= b.minLat && track.minLat <= b.maxLat &&
            track.maxLng >= b.minLng && track.minLng <= b.maxLng
    }

    /**
     * Clips a polyline to the local square with Liang–Barsky segment clipping.
     * Consecutive inside segments remain in one chunk; an outside interval
     * starts a new chunk so no straight line bridges a gap outside the area.
     */
    internal fun clipPathToRegion(
        points: List<Pair<Double, Double>>,
        centerLat: Double,
        centerLng: Double,
    ): List<List<Pair<Double, Double>>> {
        if (points.size < 2) return emptyList()
        val mLat = METRES_PER_DEGREE
        val mLng = METRES_PER_DEGREE * cos(Math.toRadians(centerLat)).coerceAtLeast(0.01)
        fun x(lng: Double) = (lng - centerLng) * mLng
        fun y(lat: Double) = (lat - centerLat) * mLat
        val minX = -REGION_HALF_SIDE_M
        val maxX = REGION_HALF_SIDE_M
        val minY = -REGION_HALF_SIDE_M
        val maxY = REGION_HALF_SIDE_M

        val chunks = ArrayList<List<Pair<Double, Double>>>()
        var current = ArrayList<Pair<Double, Double>>()

        fun finishChunk() {
            if (current.size >= 2) chunks += current
            current = ArrayList()
        }

        for (i in 0 until points.size - 1) {
            val a = points[i]
            val c = points[i + 1]
            val ax = x(a.second)
            val ay = y(a.first)
            val dx = x(c.second) - ax
            val dy = y(c.first) - ay

            var t0 = 0.0
            var t1 = 1.0
            var intersects = true
            val p = doubleArrayOf(-dx, dx, -dy, dy)
            val q = doubleArrayOf(ax - minX, maxX - ax, ay - minY, maxY - ay)
            for (k in 0..3) {
                if (kotlin.math.abs(p[k]) < 1e-12) {
                    if (q[k] < 0.0) {
                        intersects = false
                        break
                    }
                } else {
                    val r = q[k] / p[k]
                    if (p[k] < 0.0) {
                        if (r > t1) {
                            intersects = false
                            break
                        }
                        if (r > t0) t0 = r
                    } else {
                        if (r < t0) {
                            intersects = false
                            break
                        }
                        if (r < t1) t1 = r
                    }
                }
            }

            if (!intersects || t0 > t1) {
                finishChunk()
                continue
            }

            t0 = t0.coerceIn(0.0, 1.0)
            t1 = t1.coerceIn(0.0, 1.0)
            val start = interpolate(a, c, t0)
            val end = interpolate(a, c, t1)

            if (current.isEmpty()) {
                current += start
            } else if (TrackGeometry.haversineM(
                    current.last().first, current.last().second, start.first, start.second,
                ) >= 0.75
            ) {
                current += start
            }
            current += end

            if (t1 < 1.0 - 1e-9) finishChunk()
        }
        finishChunk()
        return chunks
    }

    private fun interpolate(
        a: Pair<Double, Double>,
        b: Pair<Double, Double>,
        t: Double,
    ): Pair<Double, Double> =
        (a.first + (b.first - a.first) * t) to
            (a.second + (b.second - a.second) * t)

    private fun toDisplayTrack(
        source: TravelTrack,
        points: List<Pair<Double, Double>>,
    ): TravelTrack? {
        val geoPoints = points.map { TrackPoint(it.first, it.second) }
        val simplified = TrackGeometry.simplify(geoPoints, toleranceM = 5.0)
        if (simplified.size < 2) return null
        val bounds = TrackGeometry.bounds(simplified) ?: return null
        return source.copy(
            // Chunks share the source id so intensity counts one journey once.
            path = PolylineCodec.encode(simplified.map { it.lat to it.lng }),
            pointCount = simplified.size,
            distanceM = TrackGeometry.distanceM(simplified),
            minLat = bounds.minLat,
            minLng = bounds.minLng,
            maxLat = bounds.maxLat,
            maxLng = bounds.maxLng,
        )
    }

    data class RegionBounds(
        val minLat: Double,
        val maxLat: Double,
        val minLng: Double,
        val maxLng: Double,
    )
}

data class CoveredSelection(
    val tracks: List<TravelTrack>,
    val sourceCount: Int,
    val totalDistanceM: Double,
    val pendingRoadMatch: Int,
    val centerLat: Double,
    val centerLng: Double,
)

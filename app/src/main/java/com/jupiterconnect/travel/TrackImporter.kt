package com.jupiterconnect.travel

/**
 * Turns raw Timeline segments into cleaned, simplified, idempotent track rows.
 * Stable client ids are content hashes, so importing the same export twice (or
 * a later export containing the same days) never duplicates roads.
 */
object TrackImporter {

    fun buildTimelineTracks(
        drafts: List<TrackDraft>,
        cutoffMs: Long,
        importHash: String = "",
    ): List<TravelTrack> {
        val out = ArrayList<TravelTrack>()
        for (draft in drafts) {
            val filtered = draft.points
                .filter { it.timeMs >= cutoffMs && it.lat in -90.0..90.0 && it.lng in -180.0..180.0 }
                .distinctBy { "${it.timeMs}:${it.lat.round4()}:${it.lng.round4()}" }
            for (segment in TrackGeometry.splitSegments(filtered)) {
                val simplified = TrackGeometry.simplify(segment, toleranceM = 8.0)
                if (simplified.size < 2) continue
                val distance = TrackGeometry.distanceM(segment)
                if (distance < 5.0) continue
                val bounds = TrackGeometry.bounds(segment) ?: continue
                val id = "tl_${TrackGeometry.sha256Short(fingerprint(segment))}"
                out += TravelTrack(
                    clientId = id,
                    source = "timeline",
                    mode = draft.mode,
                    startedAt = segment.first().timeMs,
                    endedAt = segment.last().timeMs,
                    distanceM = distance,
                    pointCount = simplified.size,
                    path = PolylineCodec.encode(simplified.map { it.lat to it.lng }),
                    minLat = bounds.minLat,
                    minLng = bounds.minLng,
                    maxLat = bounds.maxLat,
                    maxLng = bounds.maxLng,
                    importHash = importHash,
                    pendingUpload = true,
                )
            }
        }
        return out.distinctBy { it.clientId }
    }

    /** Builds or updates one live ride segment under a stable [clientId]. */
    fun buildLiveTrack(
        clientId: String,
        points: List<TrackPoint>,
        mode: String = "MOTORCYCLING",
        toleranceM: Double = 4.0,
    ): TravelTrack? {
        if (points.size < 2) return null
        val simplified = TrackGeometry.simplify(points, toleranceM)
        if (simplified.size < 2) return null
        val distance = TrackGeometry.distanceM(points)
        if (distance < 5.0) return null
        val bounds = TrackGeometry.bounds(points) ?: return null
        return TravelTrack(
            clientId = clientId,
            source = "live",
            mode = mode,
            startedAt = points.first().timeMs,
            endedAt = points.last().timeMs,
            distanceM = distance,
            pointCount = simplified.size,
            path = PolylineCodec.encode(simplified.map { it.lat to it.lng }),
            minLat = bounds.minLat,
            minLng = bounds.minLng,
            maxLat = bounds.maxLat,
            maxLng = bounds.maxLng,
            pendingUpload = true,
        )
    }

    private fun fingerprint(points: List<TrackPoint>): String {
        val sb = StringBuilder(points.size * 24)
        for (p in points) {
            sb.append(p.timeMs).append(':')
                .append(p.lat.round5()).append(':')
                .append(p.lng.round5()).append(';')
        }
        return sb.toString()
    }

    private fun Double.round4() = (this * 10_000.0).toLong()
    private fun Double.round5() = (this * 100_000.0).toLong()
}

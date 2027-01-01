package com.jupiterconnect.travel

/** One point on a recorded or imported road/area trace. */
data class TrackPoint(
    val lat: Double,
    val lng: Double,
    val timeMs: Long = 0L,
    val accuracyM: Float = 0f,
)

/** A continuous polyline segment ready for local storage and cloud backup. */
data class TravelTrack(
    val clientId: String,
    val source: String,
    val mode: String,
    val startedAt: Long,
    val endedAt: Long,
    val distanceM: Double,
    val pointCount: Int,
    /** Encoded polyline (1e5 precision). */
    val path: String,
    val minLat: Double,
    val minLng: Double,
    val maxLat: Double,
    val maxLng: Double,
    val importHash: String = "",
    val pendingUpload: Boolean = false,
    /** False until the stored polyline has been snapped to OSM road geometry. */
    val roadMatched: Boolean = false,
) {
    val bounds: Bounds get() = Bounds(minLat, minLng, maxLat, maxLng)
}

data class Bounds(
    val minLat: Double, val minLng: Double, val maxLat: Double, val maxLng: Double,
) {
    fun intersects(o: Bounds): Boolean =
        maxLat >= o.minLat && minLat <= o.maxLat &&
            maxLng >= o.minLng && minLng <= o.maxLng

    fun padded(degrees: Double): Bounds = Bounds(
        (minLat - degrees).coerceAtLeast(-90.0),
        (minLng - degrees).coerceAtLeast(-180.0),
        (maxLat + degrees).coerceAtMost(90.0),
        (maxLng + degrees).coerceAtMost(180.0),
    )
}

/** Summary of one Google Timeline file import, backed up alongside its tracks. */
data class TimelineImportSummary(
    val fileHash: String,
    val format: String,
    val rawStoragePath: String = "",
    val rawBytes: Int = 0,
    val rawGzipBytes: Int = 0,
    val trackCount: Int = 0,
    val pointCount: Int = 0,
    val firstDay: String = "",
    val lastDay: String = "",
    val importedAt: Long = System.currentTimeMillis(),
    val pendingUpload: Boolean = false,
)

/** Parser output before geometry cleaning and per-segment splitting. */
data class TrackDraft(
    val points: List<TrackPoint>,
    val mode: String = "unknown",
    val startedAt: Long = 0L,
    val endedAt: Long = 0L,
)

data class TimelineParseResult(
    val drafts: List<TrackDraft>,
    val format: String,
    val pointCount: Int,
)

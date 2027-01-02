package com.jupiterconnect.travel

/**
 * Live ride trace filter and segmenter. Pure so the acceptance rules can be
 * unit-tested without Android GPS or SQLite.
 */
class TraceAccumulator(
    private val rideKey: String,
    private val maxAccuracyM: Float = 45f,
    private val minMoveM: Double = 4.0,
    private val maxGapMs: Long = 120_000L,
) {
    private val points = ArrayList<TrackPoint>()
    private var part = 0

    val pointCount: Int get() = points.size

    /**
     * Returns any finalized segments plus the updated active ride segment
     * (null until at least two good points have been accepted).
     */
    fun accept(fix: TrackPoint, nowMs: Long): List<TravelTrack> {
        val last = points.lastOrNull()
        if (!TrackGeometry.cleanLiveFix(last, fix, nowMs, maxAccuracyM, minMoveM)) {
            return emptyList()
        }
        val out = ArrayList<TravelTrack>()
        if (last != null && fix.timeMs - last.timeMs > maxGapMs &&
            TrackGeometry.haversineM(last.lat, last.lng, fix.lat, fix.lng) > 80.0
        ) {
            buildCurrent()?.let { out += it }
            points.clear()
            part += 1
        }
        points.add(fix)
        buildCurrent()?.let { out += it }
        return out
    }

    /** Flush the active segment at ride end, keeping any partial trace. */
    fun finish(): List<TravelTrack> = buildCurrent()?.let { listOf(it) } ?: emptyList()

    fun reset() {
        points.clear()
        part = 0
    }

    private fun buildCurrent(): TravelTrack? =
        TrackImporter.buildLiveTrack("live_${rideKey}_${part}", points)
}

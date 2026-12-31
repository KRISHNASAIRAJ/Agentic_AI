package com.jupiterconnect.nav

import kotlin.math.ceil

/**
 * Dead-reckons the final metres to a maneuver between Google notification
 * updates.
 *
 * Google often publishes thresholded distances (`50 m`, then arrival). The
 * cluster can display arbitrary integer metres, so speed × elapsed time fills
 * the gap. A fresh Google value re-anchors the estimate, but repeated identical
 * threshold posts must not jump the estimate back up to 50.
 */
class ManeuverDistanceTracker {
    private var maneuverKey: String = ""
    private var lastRawDistanceM: Int? = null
    private var estimatedM: Double = 0.0
    private var hasEstimate = false
    private var lastTickAtMs = 0L
    private var stale = false

    val isStale: Boolean get() = stale

    /**
     * Accept a notification observation. [rawDistanceM] null means the post
     * carried no usable distance. [maneuverKey] changes for a new turn,
     * roundabout exit or U-turn and immediately resets the old estimate.
     */
    fun onObservation(
        rawDistanceM: Int?,
        maneuverKey: String,
        nowMs: Long,
    ): Int {
        if (maneuverKey != this.maneuverKey) {
            this.maneuverKey = maneuverKey
            lastRawDistanceM = rawDistanceM
            stale = false
            hasEstimate = rawDistanceM != null && rawDistanceM >= 0
            estimatedM = rawDistanceM?.coerceAtLeast(0)?.toDouble() ?: 0.0
            lastTickAtMs = nowMs
            return currentMeters()
        }

        if (rawDistanceM != null && rawDistanceM >= 0) {
            // A changed value is a fresh Google correction. The same value is
            // usually a repeated threshold notification and must not re-anchor.
            if (lastRawDistanceM == null || rawDistanceM != lastRawDistanceM) {
                estimatedM = rawDistanceM.toDouble()
                hasEstimate = true
                stale = false
            }
            lastRawDistanceM = rawDistanceM
        }
        if (lastTickAtMs == 0L) lastTickAtMs = nowMs
        return currentMeters()
    }

    /** Advance using cluster/GPS speed in km/h. */
    fun advance(speedKmh: Int, nowMs: Long): Int {
        if (!hasEstimate || stale) {
            lastTickAtMs = nowMs
            return currentMeters()
        }
        val dtMs = (nowMs - lastTickAtMs).coerceIn(0L, 5_000L)
        lastTickAtMs = nowMs
        if (dtMs > 0L && speedKmh > 0) {
            // km/h -> m/ms: 1 km/h = 1000 m / 3,600,000 ms = 1/3600 m/ms.
            val metresPerMs = speedKmh.coerceAtLeast(0) / 3_600.0
            estimatedM = (estimatedM - metresPerMs * dtMs).coerceAtLeast(0.0)
            if (estimatedM <= 0.0) hasEstimate = false
        }
        return currentMeters()
    }

    /** U-turn/immediate route change: drop the stale final-distance value. */
    fun markStale() {
        stale = true
        estimatedM = 0.0
        hasEstimate = false
    }

    fun reset() {
        maneuverKey = ""
        lastRawDistanceM = null
        estimatedM = 0.0
        hasEstimate = false
        lastTickAtMs = 0L
        stale = false
    }

    private fun currentMeters(): Int =
        if (stale || !hasEstimate) 0 else ceil(estimatedM).toInt().coerceAtLeast(0)
}

/** Smallest signed angular difference from [aDeg] to [bDeg], in [-180, 180]. */
fun bearingDeltaDeg(aDeg: Float, bDeg: Float): Float {
    var d = (bDeg - aDeg) % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return d
}

/** True for a heading reversal (U-turn), allowing normal GPS noise. */
fun isHeadingReversal(aDeg: Float, bDeg: Float, thresholdDeg: Float = 150f): Boolean =
    kotlin.math.abs(bearingDeltaDeg(aDeg, bDeg)) >= thresholdDeg

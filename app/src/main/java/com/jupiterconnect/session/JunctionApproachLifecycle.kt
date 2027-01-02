package com.jupiterconnect.session

/**
 * Ride-scoped approach/passed state for signal junctions.
 *
 * The old service map recreated a junction after 60 s without a sighting, which
 * let a junction the rider had already passed reappear at ~500 m. Passed state
 * now survives brief GPS gaps and is cleared only by a real close re-approach
 * (U-turn) or a new ride.
 */
class JunctionApproachLifecycle {
    data class State(
        var closestM: Double,
        var lastM: Double,
        var lastMoveAtMs: Long,
        var lastSeenAtMs: Long,
        var passed: Boolean = false,
    )

    private val states = HashMap<String, State>()
    private var rideId: Long = 0L

    fun resetForRide(activeRideId: Long) {
        if (activeRideId != rideId) {
            rideId = activeRideId
            states.clear()
        }
    }

    fun reset() {
        states.clear()
        rideId = 0L
    }

    fun eligible(
        junctionId: String,
        distanceM: Double,
        nowMs: Long,
        parkedAfterMs: Long = 180_000L,
        parkedDistanceM: Double = 200.0,
    ): Boolean = synchronized(states) {
        val s = states[junctionId]
        if (s == null) {
            states[junctionId] = State(distanceM, distanceM, nowMs, nowMs)
            return@synchronized true
        }
        s.lastSeenAtMs = nowMs
        if (kotlin.math.abs(distanceM - s.lastM) > 15.0) {
            s.lastM = distanceM
            s.lastMoveAtMs = nowMs
        }
        if (distanceM < s.closestM) s.closestM = distanceM

        if (!s.passed) {
            // Clearly receding from the closest point: the junction is behind.
            if (distanceM > s.closestM + 40.0) s.passed = true
        } else if (distanceM < 100.0) {
            // A real U-turn / re-approach brings the rider close again.
            s.passed = false
            s.closestM = distanceM
        }

        val parked = nowMs - s.lastMoveAtMs > parkedAfterMs && distanceM > parkedDistanceM
        !s.passed && !parked
    }
}

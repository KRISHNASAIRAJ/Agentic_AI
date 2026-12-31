package com.jupiterconnect.session

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Text plan for the cluster's countdown card when navigation is OFF.
 *
 * This dash renders the 0x53 message-card header, while a bare 0x4C row alone
 * never rendered (rider-verified). So the junction name is NOT put in the
 * header: the header carries the live phase + seconds, and the body carries
 * the direction/colour cycle. Each changed line is blank-released before its
 * new text, at most once per second - the same latch-release rule that makes
 * the navigation row's seconds count down reliably.
 */
object SignalCardPlan {
    const val RELEASE_MS = 120L
    const val MIN_WRITE_GAP_MS = 1_000L
    private const val WIDTH = 17

    /** Header (0x53): predicted phase + seconds; never a junction name. */
    fun header(phase: Phase, secondsLeft: Int): String = when (phase) {
        Phase.RED -> "RED ${secondsLeft}s"
        Phase.GREEN -> "GREEN ${secondsLeft}s"
        Phase.AMBER -> "AMBER ${secondsLeft}s"
    }.take(WIDTH)

    /**
     * Body (0x4C): compass direction + colour for every arm of the junction.
     * R = red, G = green, O = orange/amber, - = no arm / dark ("black"),
     * ? = arm with no learned timing yet. Never includes the junction name.
     */
    fun directionLine(
        models: Map<Side, PhaseModel>,
        nowMs: Long,
        missingSide: Side? = null,
    ): String = Side.values().joinToString(" ") { side ->
        val colour = if (side == missingSide) "-" else
            when (predictForSide(models, side, nowMs)?.phase) {
                Phase.GREEN -> "G"
                Phase.AMBER -> "O"
                Phase.RED -> "R"
                null -> "?"
            }
        "${side.compass}:$colour"
    }.take(WIDTH)
}

/**
 * Pick the junction the rider is actually approaching when two signals sit
 * close together on the same road (TNGOS / IRDAI Junction are ~170 m apart).
 * Plain nearest-first distance lets a model on the farther junction win when
 * the nearer junction has no model for the current compass quadrant, so the
 * countdown shows the wrong signal. Projecting onto the heading selects the
 * next junction AHEAD in the rider's lane, with mild stickiness so GPS jitter
 * cannot flip between two adjacent signals mid-approach.
 */
object SignalJunctionSelector {
    private const val MAX_LATERAL_M = 120.0
    private const val MIN_FORWARD_M = -15.0
    private const val STICKY_M = 40.0

    fun select(
        lat: Double,
        lng: Double,
        bearingDeg: Float,
        junctions: List<Junction>,
        eligible: (Junction, Double) -> Boolean,
        currentJunctionId: String = "",
    ): Junction? {
        val rad = Math.toRadians(bearingDeg.toDouble())
        val sin = sin(rad)
        val cos = cos(rad)
        val mLat = 111_320.0
        val mLng = mLat * cos(Math.toRadians(lat))
        val ahead = junctions.mapNotNull { j ->
            val dx = (j.lng - lng) * mLng
            val dy = (j.lat - lat) * mLat
            val forward = dx * sin + dy * cos
            val lateral = abs(dx * cos - dy * sin)
            val d = hypot(dx, dy)
            if (!eligible(j, d)) return@mapNotNull null
            if (forward < MIN_FORWARD_M || lateral > MAX_LATERAL_M) return@mapNotNull null
            j to forward
        }
        if (ahead.isEmpty()) return null
        return ahead.minByOrNull { (j, forward) ->
            forward - if (j.id == currentJunctionId) STICKY_M else 0.0
        }?.first
    }
}

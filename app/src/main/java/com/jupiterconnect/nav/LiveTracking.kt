package com.jupiterconnect.nav

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Live-tracking state for the in-app tracking card (the Android equivalent of
 * a Live Activity / Dynamic Island card): where the rider is in the trip,
 * how long is left, when they arrive, and how far along the dotted progress
 * line they are. Everything shown comes from the live [NavInstruction] —
 * ETA minutes, kilometres left and the current street — never invented.
 */
enum class LiveTrackPhase(val label: String) {
    ON_THE_WAY("On the way"),
    ALMOST_THERE("Almost there"),
    NEARBY("Nearby"),
}

/** Dotted progress segments under the ETA, as in the reference design. */
const val LIVE_TRACK_DOTS = 24

/** At or under this many metres left the rider is "almost there". */
const val LIVE_TRACK_ALMOST_THERE_M = 300

/** At or under this many metres left the trip counts as nearby (pill state). */
const val LIVE_TRACK_NEARBY_M = 60

data class LiveTrackState(
    val phase: LiveTrackPhase,
    val etaMinutes: Int,
    /** Total metres left to the destination; -1 when Maps has not said. */
    val remainingMeters: Int,
    /** 0..1 trip progress, or -1 when no trip total is known yet. */
    val progress: Float,
    val filledDots: Int,
    /** Clock time of arrival ("9:55", IST), or "" when ETA is unknown. */
    val arrivalLabel: String,
    /** Street/destination the header names, never blank. */
    val heading: String,
)

fun liveTrackPhase(remainingMeters: Int): LiveTrackPhase = when {
    remainingMeters < 0 -> LiveTrackPhase.ON_THE_WAY
    remainingMeters <= LIVE_TRACK_NEARBY_M -> LiveTrackPhase.NEARBY
    remainingMeters <= LIVE_TRACK_ALMOST_THERE_M -> LiveTrackPhase.ALMOST_THERE
    else -> LiveTrackPhase.ON_THE_WAY
}

/**
 * Trip progress from the largest km-left seen this trip ([initialMeters])
 * down to the current [remainingMeters]. -1 while either side is unknown, so
 * the UI can show an empty dotted line instead of a made-up percentage.
 */
fun liveTrackProgress(initialMeters: Int, remainingMeters: Int): Float {
    if (initialMeters <= 0 || remainingMeters < 0) return -1f
    return (1f - remainingMeters.toFloat() / initialMeters.toFloat()).coerceIn(0f, 1f)
}

/** Arrival clock in IST ("9:55"), or "" when no ETA is known. */
fun liveTrackArrivalLabel(etaMinutes: Int, nowMs: Long): String {
    if (etaMinutes <= 0) return ""
    val fmt = SimpleDateFormat("H:mm", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }
    return fmt.format(Date(nowMs + etaMinutes * 60_000L))
}

fun liveTrackState(
    instruction: NavInstruction,
    initialRemainingMeters: Int,
    nowMs: Long,
): LiveTrackState {
    val progress = liveTrackProgress(initialRemainingMeters, instruction.remainingMeters)
    return LiveTrackState(
        phase = liveTrackPhase(instruction.remainingMeters),
        etaMinutes = instruction.etaMinutes,
        remainingMeters = instruction.remainingMeters,
        progress = progress,
        filledDots = if (progress < 0f) 0 else (progress * LIVE_TRACK_DOTS).toInt()
            .coerceIn(0, LIVE_TRACK_DOTS),
        arrivalLabel = liveTrackArrivalLabel(instruction.etaMinutes, nowMs),
        heading = instruction.street.ifBlank { instruction.title }
            .ifBlank { "Destination" }.trim(),
    )
}

/** Great-circle distance between two fixes, in metres. */
fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val dz = Math.toRadians(lat2 - lat1)
    val dl = Math.toRadians(lng2 - lng1)
    val a = sin(dz / 2) * sin(dz / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dl / 2) * sin(dl / 2)
    return 2 * 6_371_000.0 * atan2(sqrt(a), sqrt(1 - a))
}

/**
 * Whether a new fix belongs on the ridden-trail minimap: the first point
 * always does, later points only once the rider has moved far enough that
 * the line visibly grows (GPS jitter at a standstill must not scribble).
 */
fun isTrailWorthyPoint(
    lastLat: Double?, lastLng: Double?,
    lat: Double, lng: Double,
    minMoveMeters: Double = 15.0,
): Boolean {
    if (lastLat == null || lastLng == null) return true
    return haversineMeters(lastLat, lastLng, lat, lng) >= minMoveMeters
}

package com.jupiterconnect.session

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Signal colour as the rider sees it on their approach. */
enum class SignalColor { GREEN, AMBER, RED }

/** Where a sample came from. Manual samples are exact phase edges. */
enum class SampleSource { AUTO_STOP, MANUAL_TAP, MANUAL_ENTRY }

/** Turn taken at the junction, classified from the GPS path afterwards. */
enum class Movement { LEFT, STRAIGHT, RIGHT, UNKNOWN }

/**
 * One approach to a junction, as an arrow: the direction of travel when
 * entering. Up/right/down/left keep it readable without a compass.
 */
enum class Side(val arrow: String) {
    NORTH("\u2191"), EAST("\u2192"), SOUTH("\u2193"), WEST("\u2190");

    companion object {
        fun of(headingDeg: Float): Side {
            val norm = ((headingDeg % 360f) + 360f) % 360f
            return values()[((norm + 45f) / 90f).toInt() % 4]
        }
    }
}

/** One phone GPS fix, reduced to what signal learning needs. */
data class SignalFix(
    val lat: Double,
    val lng: Double,
    val speedMps: Float,
    val bearingDeg: Float,
    val atMs: Long,
)

/** A complete stop: where, how long, and the heading when entering. */
data class StopEvent(
    val lat: Double,
    val lng: Double,
    val side: Side,
    val startMs: Long,
    val endMs: Long,
) {
    val waitMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

/**
 * Turns a stream of fixes into stop events. Hysteresis (stop at 1.5 m/s,
 * moving at 3 m/s) keeps a slow crawl or noisy fixes from splitting one stop
 * into several. The stop position is the first stopped fix - the stop line -
 * and the side is the heading the rider arrived with.
 */
class StopTracker(
    private val stopSpeedMps: Float = 1.5f,
    private val moveSpeedMps: Float = 3.0f,
    private val minStopMs: Long = 5_000L,
    /** A stop longer than this is a park, not a signal - discarded. */
    private val maxStopMs: Long = 240_000L,
) {
    private var stopped = false
    private var stopStartMs = 0L
    private var stopLat = 0.0
    private var stopLng = 0.0
    private var lastBearing = 0f
    // A stop only counts if the bike was riding before it: a scooter
    // switched on at home is a "stop" too, and would seed a phantom junction.
    private var hasMoved = false
    private var stopAfterMove = false

    /** Returns a [StopEvent] when a stop ends (the rider moves again). */
    fun feed(fix: SignalFix): StopEvent? {
        if (fix.speedMps > stopSpeedMps) lastBearing = fix.bearingDeg
        if (fix.speedMps >= moveSpeedMps) hasMoved = true
        if (!stopped) {
            if (fix.speedMps <= stopSpeedMps) {
                stopped = true
                stopAfterMove = hasMoved
                stopStartMs = fix.atMs
                stopLat = fix.lat
                stopLng = fix.lng
            }
            return null
        }
        if (fix.speedMps < moveSpeedMps) return null
        stopped = false
        if (!stopAfterMove) return null
        val wait = fix.atMs - stopStartMs
        if (wait < minStopMs || wait > maxStopMs) return null
        return StopEvent(stopLat, stopLng, Side.of(lastBearing), stopStartMs, fix.atMs)
    }

    /** Drop an unfinished stop (link lost, app killed). */
    fun reset() {
        stopped = false
        hasMoved = false
    }
}

/** Great-circle distance in metres. */
fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(dLng / 2) * sin(dLng / 2)
    return 2 * r * atan2(sqrt(a), sqrt(1 - a))
}

/**
 * One converted observation on one approach. The estimator never sees raw
 * colours - only anchors it can place on the cycle.
 */
data class TimingSample(
    val atMs: Long,
    val kind: Kind,
    /** For RED_WAIT: how long the rider stood still until moving. */
    val waitMs: Long = 0L,
    /** For RED_DURATION / GREEN_DURATION: the entered seconds. */
    val durationMs: Long = 0L,
) {
    enum class Kind {
        /** Green turned on at [atMs] (manual tap). */
        GREEN_START,

        /** Red seen at [atMs], rider moved after [waitMs] (auto). */
        RED_WAIT,

        /** Amber seen at [atMs] (manual). */
        AMBER_START,

        /** Rider entered "it stays red for [durationMs]" at [atMs]. */
        RED_DURATION,

        /** Rider entered "it stays green for [durationMs]" at [atMs]. */
        GREEN_DURATION,
    }
}

/** What the light is doing right now, with seconds left in it. */
data class PhasePrediction(val phase: Phase, val secondsLeft: Int)

enum class Phase { GREEN, AMBER, RED }

/** A learned fixed-ish cycle for one approach. */
data class PhaseModel(
    val cycleSec: Int,
    val greenSec: Int,
    val amberSec: Int,
    val redSec: Int,
    /** Seconds from the cycle origin to green start. */
    val greenStartSec: Int,
    val confidence: Float,
    val samples: Int,
) {
    fun predict(atMs: Long): PhasePrediction {
        val cycleMs = cycleSec * 1000L
        val phaseMs = floorMod(atMs - greenStartSec * 1000L, cycleMs)
        return when {
            phaseMs < greenSec * 1000L ->
                PhasePrediction(Phase.GREEN, ((greenSec * 1000L - phaseMs) / 1000L).toInt())
            phaseMs < (greenSec + amberSec) * 1000L ->
                PhasePrediction(Phase.AMBER,
                    (((greenSec + amberSec) * 1000L - phaseMs) / 1000L).toInt())
            else ->
                PhasePrediction(Phase.RED, ((cycleMs - phaseMs) / 1000L).toInt())
        }
    }
}

private fun floorMod(a: Long, m: Long): Long = ((a % m) + m) % m

/**
 * Estimates the cycle of one approach from green-start anchors.
 *
 * The anchors repeat every cycle, so the true period shows up as the
 * smallest period at which their phases cluster tightly (circular
 * concentration close to 1). Wait samples only give an upper bound on red,
 * so red is estimated from their maximum and green from amber spans or
 * from the cycle remainder.
 */
object PhaseEstimator {
    /** Amber is fixed enough in practice; entered durations refine it. */
    const val AMBER_SEC = 3
    private const val MIN_CYCLE = 20
    private const val MAX_CYCLE = 240
    private const val MIN_ANCHORS = 3
    private const val MIN_CONCENTRATION = 0.5f

    fun estimate(samples: List<TimingSample>): PhaseModel? {
        val greenStarts = samples.mapNotNull { greenAnchorMs(it) }
        // Too few green anchors for the rotation fit: fall back to a single
        // completely recorded GREEN -> AMBER -> RED pass, when there is one.
        // With 3+ anchors a scattered fit still means "adaptive signal" and
        // stays hidden - the fallback must not paper over that.
        if (greenStarts.size < MIN_ANCHORS) return estimateFromCycle(samples)
        val (cycle, concentration) = bestCycle(greenStarts)
        if (concentration < MIN_CONCENTRATION) return null
        val offset = circularMeanSec(greenStarts, cycle)

        val amberSpans = amberSpansSec(samples, greenStarts, cycle)
        val amber = AMBER_SEC
        val waits = samples.filter { it.kind == TimingSample.Kind.RED_WAIT }.map { it.waitMs / 1000.0 }
        // Waits are uniform on [0, red], so the max is a low estimate; scale
        // it up by the expected max of n uniforms ((n+1)/n).
        val redFromWaits = if (waits.size >= 3) {
            waits.max() * (waits.size + 1) / waits.size
        } else null

        val green = when {
            amberSpans.isNotEmpty() -> amberSpans.sorted()[amberSpans.size / 2].toInt()
            redFromWaits != null ->
                (cycle - redFromWaits.toInt() - amber).coerceAtLeast(5)
            else -> (cycle / 2).coerceAtLeast(5)
        }.coerceIn(5, cycle - amber - 3)

        val red = (cycle - green - amber).coerceAtLeast(3)
        val confidence = (concentration * minOf(1f, greenStarts.size / 12f))
            .coerceIn(0f, 1f)
        return PhaseModel(
            cycleSec = cycle,
            greenSec = green,
            amberSec = amber,
            redSec = red,
            greenStartSec = offset,
            confidence = confidence,
            samples = samples.size,
        )
    }

    /** Seconds from a green anchor to the amber that ends it. */
    private fun amberSpansSec(
        samples: List<TimingSample>,
        greenStarts: List<Long>,
        cycle: Int,
    ): List<Long> = samples.filter { it.kind == TimingSample.Kind.AMBER_START }.mapNotNull { amber ->
        val prev = greenStarts.filter { it <= amber.atMs }.maxOrNull() ?: return@mapNotNull null
        val span = (amber.atMs - prev) / 1000L
        if (span in 5..(cycle - 1).toLong()) span else null
    }

    private fun greenAnchorMs(s: TimingSample): Long? = when (s.kind) {
        TimingSample.Kind.GREEN_START -> s.atMs
        TimingSample.Kind.RED_WAIT -> s.atMs + s.waitMs
        TimingSample.Kind.RED_DURATION -> s.atMs + s.durationMs
        TimingSample.Kind.AMBER_START, TimingSample.Kind.GREEN_DURATION -> null
    }

    /** Best-fitting cycle; snaps to the round values controllers actually use. */
    private fun bestCycle(anchors: List<Long>): Pair<Int, Float> {
        var bestC = 0
        var bestR = 0f
        for (c in MIN_CYCLE..MAX_CYCLE) {
            val r = concentration(anchors, c)
            if (r > bestR) {
                bestR = r
                bestC = c
            }
        }
        if (bestC == 0) return 0 to 0f
        // With a short span the peak can sit a couple of seconds off. Real
        // controllers run round cycles, so snap when close - otherwise the
        // countdown would drift a little every cycle.
        val snapped = Math.round(bestC / 5f) * 5
        val c = if (Math.abs(snapped - bestC) <= 2 && snapped in MIN_CYCLE..MAX_CYCLE) snapped else bestC
        return c to concentration(anchors, c)
    }

    /** Circular concentration of the anchors' phases at cycle [c], 0..1. */
    private fun concentration(anchors: List<Long>, c: Int): Float {
        var sumCos = 0.0
        var sumSin = 0.0
        for (a in anchors) {
            val phase = (a / 1000.0) % c
            val theta = 2 * Math.PI * phase / c
            sumCos += cos(theta)
            sumSin += sin(theta)
        }
        return (hypot(sumCos, sumSin) / anchors.size).toFloat()
    }

    private fun circularMeanSec(anchors: List<Long>, cycle: Int): Int {
        var sumCos = 0.0
        var sumSin = 0.0
        for (a in anchors) {
            val phase = (a / 1000.0) % cycle
            val theta = 2 * Math.PI * phase / cycle
            sumCos += cos(theta)
            sumSin += sin(theta)
        }
        val mean = atan2(sumSin, sumCos) / (2 * Math.PI) * cycle
        return ((mean % cycle + cycle) % cycle).toInt()
    }

    /** One completely recorded GREEN -> AMBER -> RED rotation. */
    private data class CycleTriple(
        val greenStartMs: Long,
        val greenSec: Int,
        val amberSec: Int,
        val redSec: Int,
    )

    /**
     * Learn the cycle from one recorded rotation instead of many green
     * anchors: the rider tapped GREEN at onset, then AMBER, then RED, then
     * GREEN again, which saves a GREEN_DURATION + AMBER_START + RED_DURATION
     * chain whose timestamps must line up. The newest complete chain wins;
     * confidence stays low until anchor fits take over. Null without a chain.
     */
    private fun estimateFromCycle(samples: List<TimingSample>): PhaseModel? {
        val greens = samples.filter { it.kind == TimingSample.Kind.GREEN_DURATION }
            .sortedBy { it.atMs }
        val ambers = samples.filter { it.kind == TimingSample.Kind.AMBER_START }
        val reds = samples.filter { it.kind == TimingSample.Kind.RED_DURATION }
        val triples = mutableListOf<CycleTriple>()
        for (g in greens) {
            // The amber tap ends the green segment, so it lands on its end.
            val a = ambers.firstOrNull {
                abs(it.atMs - (g.atMs + g.durationMs)) <= 3_000L
            } ?: continue
            val r = reds.firstOrNull {
                it.atMs - a.atMs in 2_000L..10_000L
            } ?: continue
            val greenSec = ((a.atMs - g.atMs) / 1000L).toInt()
            val amberSec = ((r.atMs - a.atMs) / 1000L).toInt()
            val redSec = (r.durationMs / 1000L).toInt()
            val cycleSec = greenSec + amberSec + redSec
            if (greenSec !in 5..150 || amberSec !in 2..10 ||
                redSec !in 5..180 || cycleSec !in MIN_CYCLE..MAX_CYCLE
            ) continue
            triples += CycleTriple(g.atMs, greenSec, amberSec, redSec)
        }
        val t = triples.lastOrNull() ?: return null
        val cycleSec = t.greenSec + t.amberSec + t.redSec
        return PhaseModel(
            cycleSec = cycleSec,
            greenSec = t.greenSec,
            amberSec = t.amberSec,
            redSec = t.redSec,
            greenStartSec = ((t.greenStartMs / 1000L) % cycleSec).toInt(),
            confidence = if (triples.size >= 2) 0.55f else 0.4f,
            samples = samples.size,
        )
    }
}

/**
 * Clusters observed stops that are not near a known junction. A cluster is
 * promoted to a real junction once it has enough stops spread over time, so
 * queue creep within one ride cannot create a phantom signal: stops minutes
 * apart count as one visit.
 */
data class JunctionCandidate(
    val lat: Double,
    val lng: Double,
    val stops: Int,
    val firstMs: Long,
    val lastMs: Long,
) {
    fun promote(): Boolean = stops >= 3 && lastMs - firstMs >= 2 * 3_600_000L
}

object JunctionClusterer {
    const val MATCH_RADIUS_M = 80.0
    /** Stops closer together than this are the same visit (queue creep). */
    const val VISIT_GAP_MS = 120_000L

    /** Merge one stop into the candidate list; returns the new list. */
    fun add(candidates: List<JunctionCandidate>, stop: StopEvent): List<JunctionCandidate> {
        val i = candidates.indexOfFirst {
            distanceM(it.lat, it.lng, stop.lat, stop.lng) <= MATCH_RADIUS_M
        }
        if (i < 0) {
            return candidates + JunctionCandidate(
                stop.lat, stop.lng, 1, stop.startMs, stop.startMs)
        }
        val c = candidates[i]
        if (stop.startMs - c.lastMs < VISIT_GAP_MS) {
            // The same wait seen twice (a creep forward): keep one stop.
            return candidates.toMutableList().also {
                it[i] = c.copy(lastMs = maxOf(c.lastMs, stop.startMs))
            }
        }
        val n = c.stops + 1
        val merged = c.copy(
            lat = (c.lat * c.stops + stop.lat) / n,
            lng = (c.lng * c.stops + stop.lng) / n,
            stops = n,
            firstMs = minOf(c.firstMs, stop.startMs),
            lastMs = maxOf(c.lastMs, stop.startMs),
        )
        return candidates.toMutableList().also { it[i] = merged }
    }
}

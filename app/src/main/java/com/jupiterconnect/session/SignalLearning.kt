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
enum class SampleSource { AUTO_STOP, MANUAL_TAP, MANUAL_ENTRY, SEEDED }

/** Turn taken at the junction, classified from the GPS path afterwards. */
enum class Movement { LEFT, STRAIGHT, RIGHT, UNKNOWN }

/**
 * One approach to a junction, as an arrow: the direction of travel when
 * entering. Up/right/down/left keep it readable without a compass.
 */
enum class Side(val arrow: String, val compass: String) {
    NORTH("\u2191", "N"),
    EAST("\u2192", "E"),
    SOUTH("\u2193", "S"),
    WEST("\u2190", "W");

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
        if (fix.speedMps < moveSpeedMps) {
            return null
        }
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
 * The learned rotation of one junction: sides sorted by where their green
 * onset falls inside the cycle (earliest first), using the median cycle as
 * the common frame. This is "which way the cycle is going" - the sequence
 * the greens fire in, clockwise or anticlockwise around the junction.
 * Sides without a model keep the fixed compass order after the modelled
 * ones, so the full list is always a permutation of [Side.values]. The
 * onsets themselves come from the rider's green taps (recorded green
 * segment starts), so the order is learned from those taps, never fixed
 * by hand.
 */
internal fun cycleOrder(models: Map<Side, PhaseModel>): List<Side> {
    if (models.isEmpty()) return Side.values().toList()
    val commonCycle = models.values.map { it.cycleSec }.sorted()[models.size / 2]
    val modelled = models.keys.sortedWith { a, b ->
        val pa = floorMod(models.getValue(a).greenStartSec.toLong(), commonCycle.toLong())
        val pb = floorMod(models.getValue(b).greenStartSec.toLong(), commonCycle.toLong())
        if (pa != pb) pa.compareTo(pb) else a.ordinal.compareTo(b.ordinal)
    }
    return modelled + Side.values().filter { it !in models }
}

/**
 * The modelled side whose green turns on next after [atMs] (smallest wait
 * to its next onset), or null when fewer than two sides are modelled.
 */
internal fun nextSideInCycle(models: Map<Side, PhaseModel>, atMs: Long): Side? {
    if (models.size < 2) return null
    return models.minByOrNull { (_, m) ->
        val cycleMs = m.cycleSec * 1000L
        val phaseMs = floorMod(atMs - m.greenStartSec * 1000L, cycleMs)
        (cycleMs - phaseMs) / 1000L
    }?.key
}

/**
 * One coherent junction out of per-side fits. Each side is fitted alone,
 * so sibling cycles/offsets can disagree enough that two green windows
 * overlap - impossible at a sequential (one-green-at-a-time) junction.
 *
 * When every approach of the junction is modelled and the fitted cycles
 * broadly agree, the models are rebuilt on the median cycle with greens
 * tiled end to end in cycle order: a side's green runs from its onset
 * until the next side's onset minus amber, and its red fills the rest of
 * the cycle. Onsets (tapped green starts) are kept; durations follow
 * from the gaps, which is how the controller itself sequences them.
 * Partial or wildly disagreeing fits are returned unchanged -
 * [predictForSide] still arbitrates those so two greens never show.
 */
internal fun reconciledModels(
    models: Map<Side, PhaseModel>,
    allSides: List<Side>,
): Map<Side, PhaseModel> {
    if (models.size < 2 || models.keys != allSides.toSet()) return models
    val cycles = models.values.map { it.cycleSec }.sorted()
    val commonCycle = cycles[cycles.size / 2]
    if (models.values.any { abs(it.cycleSec - commonCycle) > 20 }) return models
    val order = cycleOrder(models).filter { it in models }
    val phase = order.associateWith {
        floorMod(models.getValue(it).greenStartSec.toLong(), commonCycle.toLong())
    }
    val gaps = order.mapIndexed { i, s ->
        val next = order[(i + 1) % order.size]
        floorMod(phase.getValue(next) - phase.getValue(s), commonCycle.toLong())
    }
    // A near-zero gap means paired greens (opposite sides starting
    // together) or broken onsets, not a sequence to tile: leave those
    // models to predictForSide, which treats co-starting greens as one.
    if (order.indices.any { i ->
            gaps[i] - models.getValue(order[i]).amberSec < 5L
        }) return models
    return order.mapIndexed { i, s ->
        val m = models.getValue(s)
        val gap = gaps[i].toInt()
        s to m.copy(
            cycleSec = commonCycle,
            greenSec = gap - m.amberSec,
            redSec = commonCycle - gap,
            greenStartSec = phase.getValue(s).toInt(),
        )
    }.toMap()
}

/**
 * The phase to show for [side] at [atMs] when every modelled side is
 * considered together. At a sequential junction only one side can be
 * green (or amber) at a time, so when another side owns the green the
 * most recently started green wins: every other modelled side reads RED
 * until its own next green, and the winner's green is capped where the
 * next side's green begins (amber first). Sides whose greens start
 * together (within 2 s) are co-winners and keep their own predictions.
 * Null when [side] itself has no model.
 */
internal fun predictForSide(
    models: Map<Side, PhaseModel>,
    side: Side,
    atMs: Long,
): PhasePrediction? {
    val own = models[side] ?: return null
    if (models.size < 2) return own.predict(atMs)

    fun lastOnsetMs(m: PhaseModel): Long {
        val cycleMs = m.cycleSec * 1000L
        return atMs - floorMod(atMs - m.greenStartSec * 1000L, cycleMs)
    }
    fun nextOnsetMs(m: PhaseModel): Long = lastOnsetMs(m) + m.cycleSec * 1000L

    val active = models.entries.filter { (_, m) ->
        val p = m.predict(atMs).phase
        p == Phase.GREEN || p == Phase.AMBER
    }
    if (active.isEmpty()) return own.predict(atMs)
    val latestOnset = active.maxOf { lastOnsetMs(it.value) }
    val winners = active.filter { lastOnsetMs(it.value) >= latestOnset - 2_000L }
        .map { it.key }.toSet()
    if (side !in winners) {
        val waitSec = ((nextOnsetMs(own) - atMs) / 1000L).toInt().coerceAtLeast(1)
        return PhasePrediction(Phase.RED, waitSec)
    }
    val ownPred = own.predict(atMs)
    if (ownPred.phase != Phase.GREEN) return ownPred
    // Cap the winner's green where the next non-winner side turns green:
    // amber runs for amberSec before that onset.
    val nextOnset = models.entries.filter { it.key !in winners }
        .minOfOrNull { nextOnsetMs(it.value) } ?: return ownPred
    val greenEndMs = lastOnsetMs(own) + own.greenSec * 1000L
    val cappedEndMs = minOf(greenEndMs, nextOnset - own.amberSec * 1000L)
    if (cappedEndMs > atMs) {
        return PhasePrediction(Phase.GREEN,
            ((cappedEndMs - atMs) / 1000L).toInt().coerceAtLeast(1))
    }
    // Inside the change-over before the next green: amber until it fires.
    val amberSec = ((nextOnset - atMs) / 1000L).toInt().coerceAtLeast(1)
    return PhasePrediction(Phase.AMBER, amberSec)
}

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
    /** Fallback amber when the rider has not recorded an amber-to-red span. */
    const val AMBER_SEC = 3
    private const val MAX_AMBER_SEC = 15
    private const val MIN_CYCLE = 20
    private const val MAX_CYCLE = 240
    private const val MIN_ANCHORS = 3
    private const val MIN_CONCENTRATION = 0.5f

    fun estimate(samples: List<TimingSample>): PhaseModel? {
        // Segments longer than any possible cycle are not segments at all
        // (a count left running across cycles by green-only tapping, or an
        // unfinished count saved on stop by older builds): drop them so
        // their ends cannot pose as phase edges or drag the medians.
        val samples = samples.filter { it.durationMs <= MAX_CYCLE * 1000L }
        // Tapped anchors (green taps, red segments) are exact phase edges;
        // auto RED_WAIT ends are only green when the rider really waited the
        // whole red out - queue creep turns them into noise. Prefer taps.
        val manualAnchors = samples.mapNotNull { manualAnchorMs(it) }
        val allAnchors = samples.mapNotNull { greenAnchorMs(it) }
        // Recorded segment lengths bound the cycle from below: a 28 s green
        // segment plus a 112 s red segment cannot live in a 70 s cycle, no
        // matter how neatly the anchors alias onto the shorter period.
        val greenDurSec = samples.filter {
            it.kind == TimingSample.Kind.GREEN_DURATION && it.durationMs > 0
        }.map { (it.durationMs / 1000L).toInt() }
        val redDurSec = samples.filter {
            it.kind == TimingSample.Kind.RED_DURATION && it.durationMs > 0
        }.map { (it.durationMs / 1000L).toInt() }
        // Green segments closed by an amber tap end before amber (add it);
        // segments closed by a red tap already include amber (do not
        // double-count it). Amber samples present => the former style.
        val segCycleSec = if (greenDurSec.isNotEmpty() && redDurSec.isNotEmpty()) {
            val amberGap = if (samples.any { it.kind == TimingSample.Kind.AMBER_START }) {
                amberDurationsSec(samples)
            } else 0
            medianSec(greenDurSec) + amberGap + medianSec(redDurSec)
        } else null

        // Two manual anchors are enough when recorded segment lengths pin
        // the cycle (timings are fed manually now): the search stays near
        // the segment cycle, so the pair cannot alias onto a short period.
        // Bare anchor pairs without segments still need MIN_ANCHORS - with
        // nothing else known, any divisor of their gap would also fit.
        val manualFit = manualAnchors.size >= MIN_ANCHORS ||
            (manualAnchors.size >= 2 && segCycleSec != null)
        val fitAnchors = if (manualFit) manualAnchors else allAnchors
        val minFitAnchors = if (manualFit && manualAnchors.size < MIN_ANCHORS) 2
        else MIN_ANCHORS

        if (fitAnchors.size >= minFitAnchors) {
            val (cycle, concentration) = bestCycle(fitAnchors, segCycleSec)
            // A fit whose cycle contradicts the recorded segment lengths
            // (one truncated segment can drag it far off) is not trusted.
            val consistent = segCycleSec == null || abs(cycle - segCycleSec) <= 20
            // Fits leaning on auto move-off anchors (creep-prone) need
            // stronger agreement: searching 100+ candidate cycles can
            // overfit scattered points past the plain threshold.
            val minR = if (manualFit) MIN_CONCENTRATION else 0.65f
            if (concentration >= minR && consistent) {
                // Offset from recorded green-segment starts when available:
                // they are true onsets, and a circular median shrugs off a
                // stray anchor (e.g. a truncated segment end) that would
                // pull the circular mean seconds away from the real onset.
                val segStarts = samples.filter {
                    it.kind == TimingSample.Kind.GREEN_DURATION
                }.map { it.atMs }
                val offset = if (segStarts.size >= 2) {
                    circularMedianSec(segStarts, cycle)
                } else {
                    circularMeanSec(fitAnchors, cycle)
                }
                val greenOnsets = allAnchors + segStarts
                val amberSpans = amberSpansSec(samples, greenOnsets, cycle)
                // Learn the amber/clearance span from recorded taps instead of
                // assuming 3 s: at junctions with a long orange + all-red
                // change-over, a fixed 3 s keeps the cycle right but pushes
                // every approach's green/red countdown seconds out of sync.
                val amber = amberDurationsSec(samples)
                val waits = samples.filter { it.kind == TimingSample.Kind.RED_WAIT }
                    .map { it.waitMs / 1000.0 }
                // Waits are uniform on [0, red], so the max is a low estimate;
                // scale it up by the expected max of n uniforms ((n+1)/n).
                val redFromWaits = if (waits.size >= 3) {
                    waits.max() * (waits.size + 1) / waits.size
                } else null

                val green = when {
                    amberSpans.isNotEmpty() ->
                        amberSpans.sorted()[amberSpans.size / 2].toInt()
                    // No amber taps: green segments end at the red tap, so
                    // they include amber - subtract it back out.
                    greenDurSec.isNotEmpty() -> medianSec(greenDurSec) - AMBER_SEC
                    redFromWaits != null ->
                        (cycle - redFromWaits.toInt() - amber).coerceAtLeast(5)
                    else -> (cycle / 2).coerceAtLeast(5)
                }.coerceIn(5, cycle - amber - 3)

                val red = (cycle - green - amber).coerceAtLeast(3)
                // Confidence scales with all phase evidence, even when the
                // fit itself ran on the cleaner manual subset.
                val confidence = (concentration * minOf(1f, allAnchors.size / 12f))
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
        }
        // No trustworthy rotation fit (too few anchors, scattered phases, or
        // a cycle at odds with the recorded segments): one clean recorded
        // pass is the remaining signal. Genuinely adaptive signals with no
        // clean pass still return null from there and stay hidden.
        return estimateFromCycle(samples)
    }

    /**
     * Median seconds from an amber tap to the red tap that ends it, or the
     * fallback when no such pair was recorded.
     */
    internal fun amberDurationsSec(samples: List<TimingSample>): Int {
        val reds = samples.filter { it.kind == TimingSample.Kind.RED_DURATION }
        val spans = samples.filter { it.kind == TimingSample.Kind.AMBER_START }
            .mapNotNull { amber ->
                reds.firstOrNull { it.atMs - amber.atMs in 1_000L..(MAX_AMBER_SEC * 1000L) }
                    ?.let { ((it.atMs - amber.atMs) / 1000L).toInt() }
            }
        return if (spans.isEmpty()) AMBER_SEC else spans.sorted()[spans.size / 2]
            .coerceIn(2, MAX_AMBER_SEC)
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

    /** Anchors from rider taps only (exact phase edges), never auto waits. */
    private fun manualAnchorMs(s: TimingSample): Long? = when (s.kind) {
        TimingSample.Kind.GREEN_START -> s.atMs
        TimingSample.Kind.RED_DURATION -> s.atMs + s.durationMs
        else -> null
    }

    /** Upper median of recorded segment lengths, in whole seconds. */
    private fun medianSec(values: List<Int>): Int = values.sorted()[values.size / 2]

    /**
     * Best-fitting cycle; snaps to the round values controllers actually use.
     * [segCycleSec] (green median + amber + red median) keeps the search off
     * short alias periods the segment lengths already rule out.
     */
    private fun bestCycle(anchors: List<Long>, segCycleSec: Int?): Pair<Int, Float> {
        val lo = segCycleSec?.minus(10)?.coerceAtLeast(MIN_CYCLE) ?: MIN_CYCLE
        // Segment lengths are direct measurements: the true cycle must sit
        // within tap error of green+amber+red medians. Searching the whole
        // range lets one stray anchor (e.g. a truncated segment end) drag
        // the fit onto a wrong period with higher accidental concentration.
        val hi = segCycleSec?.plus(10)?.coerceAtMost(MAX_CYCLE) ?: MAX_CYCLE
        var bestC = 0
        var bestR = 0f
        for (c in lo..hi) {
            val r = concentration(anchors, c)
            if (r > bestR) {
                bestR = r
                bestC = c
            }
        }
        if (bestC == 0) return 0 to 0f
        // Prefer the segment-implied cycle when its fit is nearly as good
        // as the argmax: direct duration measurements beat concentration
        // search, which one stray anchor can tilt onto a neighbouring
        // period whose fit is only accidentally a little tighter.
        if (segCycleSec != null && segCycleSec in lo..hi) {
            val segR = concentration(anchors, segCycleSec)
            if (segR >= bestR - 0.1f) {
                bestC = segCycleSec
                bestR = segR
            }
        }
        // With a short span the peak can sit a couple of seconds off. Real
        // controllers run round cycles, so snap when close - otherwise the
        // countdown would drift a little every cycle.
        val snapped = Math.round(bestC / 5f) * 5
        val c = if (Math.abs(snapped - bestC) <= 2 && snapped in lo..hi) snapped else bestC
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

    /**
     * Phase (in seconds) minimizing total circular distance to the anchor
     * phases: the circular median. Unlike the mean, one stray anchor far
     * from the onset cluster cannot drag the result onto itself.
     */
    private fun circularMedianSec(anchors: List<Long>, cycle: Int): Int {
        val phases = anchors.map { (it / 1000.0) % cycle }
        var bestPhase = phases.first()
        var bestCost = Double.MAX_VALUE
        for (cand in phases) {
            var cost = 0.0
            for (p in phases) {
                val diff = Math.abs(cand - p) % cycle
                cost += minOf(diff, cycle - diff)
            }
            if (cost < bestCost) {
                bestCost = cost
                bestPhase = cand
            }
        }
        return bestPhase.toInt()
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
     * confidence stays low until anchor fits take over. Falls back to
     * RED-direct passes (GREEN then RED taps, validated by the next green
     * tap) when no amber tap was recorded. Null without a chain.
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
                it.atMs - a.atMs in 2_000L..(MAX_AMBER_SEC * 1000L)
            } ?: continue
            val greenSec = ((a.atMs - g.atMs) / 1000L).toInt()
            val amberSec = ((r.atMs - a.atMs) / 1000L).toInt()
            val redSec = (r.durationMs / 1000L).toInt()
            val cycleSec = greenSec + amberSec + redSec
            if (greenSec !in 5..150 || amberSec !in 2..MAX_AMBER_SEC ||
                redSec !in 5..180 || cycleSec !in MIN_CYCLE..MAX_CYCLE
            ) continue
            triples += CycleTriple(g.atMs, greenSec, amberSec, redSec)
        }
        triples.lastOrNull()?.let { t ->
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
        // RED-direct passes: rider tapped GREEN then RED (no amber tap, so
        // the green segment includes amber). The next green tap must land on
        // the red segment's end, or the pass was cut short - discard it.
        val onsets = samples.filter {
            it.kind == TimingSample.Kind.GREEN_START ||
                it.kind == TimingSample.Kind.GREEN_DURATION
        }.map { it.atMs }
        val pairs = mutableListOf<CycleTriple>()
        for (g in greens) {
            val r = reds.firstOrNull {
                abs(it.atMs - (g.atMs + g.durationMs)) <= 3_000L
            } ?: continue
            val redEndMs = r.atMs + r.durationMs
            if (onsets.none { abs(it - redEndMs) <= 3_000L }) continue
            val greenSec = (g.durationMs / 1000L).toInt() - AMBER_SEC
            val redSec = (r.durationMs / 1000L).toInt()
            val cycleSec = greenSec + AMBER_SEC + redSec
            if (greenSec !in 5..150 || redSec !in 5..180 ||
                cycleSec !in MIN_CYCLE..MAX_CYCLE
            ) continue
            pairs += CycleTriple(g.atMs, greenSec, AMBER_SEC, redSec)
        }
        pairs.lastOrNull()?.let { p ->
            val pairCycleSec = p.greenSec + p.amberSec + p.redSec
            return PhaseModel(
                cycleSec = pairCycleSec,
                greenSec = p.greenSec,
                amberSec = p.amberSec,
                redSec = p.redSec,
                greenStartSec = ((p.greenStartMs / 1000L) % pairCycleSec).toInt(),
                confidence = if (pairs.size >= 2) 0.55f else 0.4f,
                samples = samples.size,
            )
        }
        // Unvalidated pass: exactly two tapped samples (GREEN then RED
        // segments chained end-to-end) and no next-green tap to validate
        // against. Timings are fed manually now, so one clean chained pass
        // is enough to learn and display the approach - at low confidence -
        // instead of hiding it until a second recording happens.
        val lastGreen = greens.lastOrNull { g ->
            reds.any { abs(it.atMs - (g.atMs + g.durationMs)) <= 3_000L }
        } ?: return null
        val loneRed = reds.first {
            abs(it.atMs - (lastGreen.atMs + lastGreen.durationMs)) <= 3_000L
        }
        val loneGreenSec = (lastGreen.durationMs / 1000L).toInt() - AMBER_SEC
        val loneRedSec = (loneRed.durationMs / 1000L).toInt()
        val loneCycleSec = loneGreenSec + AMBER_SEC + loneRedSec
        if (loneGreenSec !in 5..150 || loneRedSec !in 5..180 ||
            loneCycleSec !in MIN_CYCLE..MAX_CYCLE
        ) return null
        return PhaseModel(
            cycleSec = loneCycleSec,
            greenSec = loneGreenSec,
            amberSec = AMBER_SEC,
            redSec = loneRedSec,
            greenStartSec = ((lastGreen.atMs / 1000L) % loneCycleSec).toInt(),
            confidence = 0.35f,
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

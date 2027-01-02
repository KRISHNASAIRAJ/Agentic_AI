package com.jupiterconnect.session

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lightweight, explainable analytics built from data the app already stores.
 *
 * With roughly six months of fills/rides these are TRENDS AND RANGES, not
 * predictions. No regressions, no precise forecasts: every figure is bounded
 * and every estimate needs a minimum sample count before it is used.
 */
object RideAnalytics {

    private const val ETA_MIN_FACTOR = 0.8
    private const val ETA_MAX_FACTOR = 1.5
    private const val FALLBACK_KMPL = 45.0
    private const val ECO_SAVED_FUEL_SHARE = 0.10

    /**
     * Ratio of real ride time to the ETA Maps published at ride start.
     * The median is used (one traffic-jam outlier cannot skew it), and the
     * result is clamped so a weird ride never moves arrival times wildly.
     */
    fun etaFactor(rides: List<Ride>): Double {
        val ratios = rides.mapNotNull { ride ->
            if (ride.mapsEtaMinutes > 0 && ride.durationMin > 0)
                ride.durationMin.toDouble() / ride.mapsEtaMinutes
            else null
        }.sorted()
        if (ratios.isEmpty()) return 1.0
        val median = ratios[ratios.size / 2]
        return median.coerceIn(ETA_MIN_FACTOR, ETA_MAX_FACTOR)
    }

    fun adjustedEta(mapsEtaMinutes: Int, factor: Double): Int =
        if (mapsEtaMinutes <= 0) -1
        else max(1, (mapsEtaMinutes * factor).roundToInt())

    /**
     * Personal correction from real navigation sessions. Each sample pairs the
     * ETA Maps published at route start with the minutes it actually took, so
     * a route that begins mid-ride still counts. Falls back to whole-ride data
     * from older builds until enough sessions have been recorded.
     */
    fun personalEtaFactor(
        sessions: List<Pair<Int, Int>>,
        rides: List<Ride>,
    ): Double {
        if (sessions.isNotEmpty()) {
            val ratios = sessions.map { (eta, actual) -> actual.toDouble() / eta }.sorted()
            return ratios[ratios.size / 2].coerceIn(ETA_MIN_FACTOR, ETA_MAX_FACTOR)
        }
        return etaFactor(rides)
    }

    /**
     * Samples actually driving the factor: navigation sessions once they
     * reach the minimum, otherwise the ride-based fallback count. The ETA
     * card shows this so its "n of 5" cannot sit at 0 while rides (which are
     * cloud-backed with their Maps ETA) are already calibrating the factor.
     */
    fun etaCalibrationCount(sessions: List<Pair<Int, Int>>, rides: List<Ride>): Int =
        if (sessions.isNotEmpty()) sessions.size
        else rides.count { it.mapsEtaMinutes > 0 && it.durationMin > 0 }

    /**
     * One finished navigation session as (Maps ETA, actual minutes). Spans
     * under 2 minutes are route previews/cancels and spans over 12 hours are
     * a stale persisted session, so both yield no sample.
     */
    fun navSessionSample(etaMinutes: Int, startMs: Long, nowMs: Long): Pair<Int, Int>? {
        if (etaMinutes <= 0 || startMs <= 0L || nowMs <= startMs) return null
        val actualMin = ((nowMs - startMs) / 60_000L).toInt()
        if (actualMin < 2 || actualMin > 12 * 60) return null
        return etaMinutes to actualMin
    }

    data class MileageTrend(
        val ewma: Double,
        val mean: Double,
        val sd: Double,
        val latest: Double,
        val low: Double,
        val high: Double,
        /** True only when the newest fill is >2 SD below the historical band. */
        val drop: Boolean,
        val samples: Int,
    )

    /** Exponentially weighted km/L plus a wide band from all real fills. */
    fun mileageTrend(fills: List<FuelFill>): MileageTrend? {
        val values = fills.map { it.mileageKmpl }.filter { it > 0 }
        if (values.size < 8) return null
        var ewma = values.first()
        for (v in values.drop(1)) ewma = 0.25 * v + 0.75 * ewma // alpha = 0.25
        val mean = values.average()
        val sd = sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
        val latest = values.last()
        return MileageTrend(
            ewma = ewma, mean = mean, sd = sd, latest = latest,
            low = max(0.0, mean - 2 * sd), high = mean + 2 * sd,
            drop = latest < mean - 2 * sd && sd > 0,
            samples = values.size,
        )
    }

    data class EcoScore(
        val score: Int,
        val hardLaunches: Int,
        val heavyThrottleShare: Double,
        val idleShare: Double,
        val highRpm: Boolean,
        val samples: Int,
    )

    /** 0-100 style score: fewer hard launches, heavy throttle, high RPM and idle. */
    fun ecoScore(ride: Ride): EcoScore {
        val speeds = ride.speedSamples
        val throttles = ride.throttleSamples
        val n = minOf(speeds.size, throttles.size)
        var hard = 0
        var heavy = 0
        for (i in 0 until n) {
            if (throttles[i] > 70) heavy++
            val previous = if (i > 0) speeds[i - 1] else 0
            if (throttles[i] > 70 && speeds[i] < 20 && previous < 12) hard++
        }
        val heavyShare = if (n > 0) heavy.toDouble() / n else 0.0
        val durationMs = (ride.durationMin * 60_000L).coerceAtLeast(1L)
        val idleShare = (ride.engineOnIdleMs.toDouble() / durationMs).coerceIn(0.0, 1.0)
        val highRpm = ride.maxRpm >= 5500
        val penalty = maxOf(0.0, heavyShare * 30 + idleShare * 25 +
            minOf(20.0, hard * 2.0) + if (highRpm) 12.0 else 0.0)
        return EcoScore(
            score = (100 - penalty).roundToInt().coerceIn(0, 100),
            hardLaunches = hard, heavyThrottleShare = heavyShare,
            idleShare = idleShare, highRpm = highRpm, samples = n,
        )
    }

    /**
     * Aggregate Eco score across stored rides. The per-ride score resets by
     * design, but the stats card should not lose idle/hard-launch history as
     * soon as a new ride starts.
     */
    fun ecoScore(rides: List<Ride>): EcoScore? {
        if (rides.isEmpty()) return null
        var hard = 0
        var heavy = 0
        var samples = 0
        var idleMs = 0L
        var durationMs = 0L
        var highRpm = false
        for (ride in rides) {
            val n = minOf(ride.speedSamples.size, ride.throttleSamples.size)
            samples += n
            for (i in 0 until n) {
                if (ride.throttleSamples[i] > 70) heavy++
                val previous = if (i > 0) ride.speedSamples[i - 1] else 0
                if (ride.throttleSamples[i] > 70 &&
                    ride.speedSamples[i] < 20 && previous < 12
                ) {
                    hard++
                }
            }
            idleMs += ride.engineOnIdleMs
            durationMs += (ride.endedAt - ride.startedAt)
                .coerceAtLeast(ride.durationMin * 60_000L)
            if (ride.maxRpm >= 5500) highRpm = true
        }
        val heavyShare = if (samples > 0) heavy.toDouble() / samples else 0.0
        val idleShare = if (durationMs > 0) {
            (idleMs.toDouble() / durationMs).coerceIn(0.0, 1.0)
        } else 0.0
        val penalty = maxOf(0.0, heavyShare * 30 + idleShare * 25 +
            minOf(20.0, hard * 2.0) + if (highRpm) 12.0 else 0.0)
        return EcoScore(
            score = (100 - penalty).roundToInt().coerceIn(0, 100),
            hardLaunches = hard,
            heavyThrottleShare = heavyShare,
            idleShare = idleShare,
            highRpm = highRpm,
            samples = samples,
        )
    }

    data class HealthTrend(
        val batteryNowV: Double,
        val batteryBaselineV: Double,
        /** Baseline minus now; positive means the start sag is deepening. */
        val batteryDropV: Double,
        val batterySamples: Int,
        val beltNow: Double,
        val beltBaseline: Double,
        /** (now - baseline) / baseline * 100; positive means more slip. */
        val beltDriftPct: Double,
        val beltSamples: Int,
        val zeroNow: Int,
        val zeroBaseline: Int,
        val zeroSamples: Int,
        val tempNowC: Int,
        val tempBaselineC: Int,
        /** Now minus baseline; positive means running hotter than usual. */
        val tempRiseC: Int,
        val tempSamples: Int,
    )

    private fun medianOf(values: List<Double>): Double =
        if (values.isEmpty()) 0.0 else values.sorted()[values.size / 2]

    /**
     * Scooter-health trends from per-ride captures (see the Ride fields):
     * battery start sag, belt-slip ratio at cruise, and the cluster 0-60
     * raw timer. Each metric compares the median of the last 5 readings
     * with the median of everything earlier; a metric needs 8+ readings
     * (5 recent + 3 baseline) before it is reported. Medians keep one bad
     * cold morning or one hard launch from skewing the verdict.
     */
    fun healthTrend(rides: List<Ride>): HealthTrend? {
        val ordered = rides.sortedBy { it.startedAt }

        fun split(values: List<Double>): Pair<Double, Double>? {
            if (values.size < 8) return null
            val baseline = medianOf(values.dropLast(5))
            val now = medianOf(values.takeLast(5))
            return now to baseline
        }

        val battery = split(ordered.mapNotNull {
            it.startBatteryMinV.takeIf { v -> v in 8.0..16.0 }
        })
        val belt = split(ordered.mapNotNull {
            it.cruiseRpmPerKmh.takeIf { v -> v in 20.0..300.0 }
        })
        val zero = split(ordered.mapNotNull {
            it.zeroToSixtyRaw.takeIf { v -> v > 0 }?.toDouble()
        })
        val temp = split(ordered.mapNotNull {
            it.maxEngineTempC.takeIf { v -> v > 0 }?.toDouble()
        })
        if (battery == null && belt == null && zero == null && temp == null) return null
        return HealthTrend(
            batteryNowV = battery?.first ?: 0.0,
            batteryBaselineV = battery?.second ?: 0.0,
            batteryDropV = (battery?.second ?: 0.0) - (battery?.first ?: 0.0),
            batterySamples = if (battery == null) 0 else ordered.count { it.startBatteryMinV > 0 },
            beltNow = belt?.first ?: 0.0,
            beltBaseline = belt?.second ?: 0.0,
            beltDriftPct = if (belt != null && belt.second > 0) {
                (belt.first - belt.second) / belt.second * 100.0
            } else 0.0,
            beltSamples = if (belt == null) 0 else ordered.count { it.cruiseRpmPerKmh > 0 },
            zeroNow = zero?.first?.roundToInt() ?: 0,
            zeroBaseline = zero?.second?.roundToInt() ?: 0,
            zeroSamples = if (zero == null) 0 else ordered.count { it.zeroToSixtyRaw > 0 },
            tempNowC = temp?.first?.roundToInt() ?: 0,
            tempBaselineC = temp?.second?.roundToInt() ?: 0,
            tempRiseC = (temp?.first?.roundToInt() ?: 0) - (temp?.second?.roundToInt() ?: 0),
            tempSamples = if (temp == null) 0 else ordered.count { it.maxEngineTempC > 0 },
        )
    }

    /**
     * Petrol believed to remain for a fuel-bar count, from the owner's
     * manual (6+ bars ≈ 5 L, 3 bars ≈ 3.2 L, last bar blinks at ≈ 1.2 L).
     */
    fun estimatedLitres(fuelBars: Int): Double = when (fuelBars.coerceIn(0, 6)) {
        0 -> 0.0
        1 -> 1.2
        2 -> 2.1
        3 -> 3.2
        4 -> 3.9
        5 -> 4.5
        else -> 5.0
    }

    /**
     * Conservative range estimate: the worst of the rider's last few trip
     * mileages (cluster-reported, so this agrees with the dash) times the
     * fuel believed remaining. Falls back to the cluster average economy.
     * 0 when no usable economy figure exists.
     */
    fun trustedRangeKm(
        fuelBars: Int,
        recentMileages: List<Int>,
        clusterAvgKmpl: Int,
    ): Int {
        val kmpl = recentMileages.filter { it > 0 }.take(5).minOrNull()
            ?: clusterAvgKmpl.takeIf { it > 0 }
            ?: return 0
        return (kmpl * estimatedLitres(fuelBars)).roundToInt()
    }

    /** Jupiter 125 tank capacity (litres), as shown on the Fuel card. */
    const val TANK_CAPACITY_LITRES = 5.1

    /**
     * Recent fuel economy from the last few fills (newest 5 with a usable
     * mileage figure), weighted by each fill's litres: total km over total
     * litres. 0 when no fill carries a mileage.
     */
    fun recentFillAvgKmpl(fills: List<FuelFill>): Double {
        val recent = fills
            .filter { it.mileageKmpl > 0 && it.liters > 0 && it.distanceKm > 0 }
            .sortedWith(compareBy<FuelFill> { it.dateIst }.thenBy { it.no })
            .takeLast(5)
        val litres = recent.sumOf { it.liters }
        if (recent.isEmpty() || litres <= 0.0) return 0.0
        return recent.sumOf { it.distanceKm } / litres
    }

    /** Full-tank range estimate: recent average economy over a full tank. */
    fun fullTankRangeKm(avgKmpl: Double): Int =
        if (avgKmpl > 0) (avgKmpl * TANK_CAPACITY_LITRES).roundToInt() else 0

    /**
     * Range to display. The cluster shows 0/`--` both when the fuel is low
     * and right after a fill, so the app counts down from the last base
     * range (cluster-shown or full-tank estimate) by the kilometres ridden
     * since that base was anchored to the odometer: last shown 84, ride 7 km,
     * app shows 77. A live cluster value always wins and re-anchors the base.
     */
    fun effectiveRangeKm(
        clusterDteKm: Int,
        baseKm: Int,
        anchorOdometerKm: Double,
        currentOdometerKm: Double,
    ): Int {
        if (clusterDteKm > 0) return clusterDteKm
        if (baseKm <= 0) return 0
        if (anchorOdometerKm <= 0.0 || currentOdometerKm <= anchorOdometerKm) return baseKm
        return (baseKm - (currentOdometerKm - anchorOdometerKm))
            .roundToInt().coerceAtLeast(0)
    }

    /** Assumed idle burn for a 125 cc scooter (litres/hour at idle). */
    const val IDLE_LITRES_PER_HOUR = 0.4

    /** Budget petrol price (₹/L) used when no real fill price is available. */
    const val DEFAULT_FUEL_PRICE_RUPEES = 105.0

    /** Idle fuel burned over the selected analytics window. */
    data class IdleFuel(
        /** Hours the engine idled while stationary (ISS-off time excluded). */
        val hours: Double,
        val litres: Double,
        val rupees: Int,
    )

    /** Fuel burned while this ride's engine was idling (ISS time excluded). */
    fun idleFuelLitres(ride: Ride): Double =
        ride.engineOnIdleMs / 3_600_000.0 * IDLE_LITRES_PER_HOUR

    fun idleFuelCostRupees(
        ride: Ride,
        fuelPricePerLitre: Double = DEFAULT_FUEL_PRICE_RUPEES,
    ): Int = (idleFuelLitres(ride) * fuelPricePerLitre).roundToInt()

    /**
     * Fuel saved by Eco mode on one ride. Eco distance is estimated from the
     * share of ride time spent in Eco because the cluster stores Eco time but
     * not Eco distance; the saving rate matches [EcoSaverStore]'s 10% model.
     */
    fun ecoSavedFuelLitres(ride: Ride): Double {
        val durationMs = (ride.endedAt - ride.startedAt)
            .coerceAtLeast(ride.durationMin * 60_000L)
        if (ride.ecoModeMs <= 0L || durationMs <= 0L || ride.distanceKm <= 0.0) return 0.0
        val ecoTimeShare = (ride.ecoModeMs.toDouble() / durationMs).coerceIn(0.0, 1.0)
        val ecoDistanceKm = ride.distanceKm * ecoTimeShare
        val kmpl = ride.tripMileageKmpl.takeIf { it > 0 }?.toDouble() ?: FALLBACK_KMPL
        return ecoDistanceKm / kmpl * ECO_SAVED_FUEL_SHARE
    }

    fun ecoSavedFuelCostRupees(
        ride: Ride,
        fuelPricePerLitre: Double = DEFAULT_FUEL_PRICE_RUPEES,
    ): Int = (ecoSavedFuelLitres(ride) * fuelPricePerLitre).roundToInt()

    /**
     * Estimated fuel burned idling (engine on, stationary - ISS-off time
     * burns nothing and is excluded). [baselineMs] resets the aggregate to a
     * chosen instant; zero includes every stored ride.
     */
    fun idleFuel(
        rides: List<Ride>,
        @Suppress("UNUSED_PARAMETER") nowMs: Long = 0L,
        baselineMs: Long = 0L,
        fuelPricePerLitre: Double = DEFAULT_FUEL_PRICE_RUPEES,
    ): IdleFuel {
        val window = if (baselineMs > 0L) rides.filter { it.startedAt >= baselineMs } else rides
        val litres = window.sumOf { idleFuelLitres(it) }
        val hours = window.sumOf { it.engineOnIdleMs } / 3_600_000.0
        return IdleFuel(hours, litres, (litres * fuelPricePerLitre).roundToInt())
    }

    /** Aggregate idle-fuel cost for the selected analytics window. */
    fun idleFuelCostRupees(
        rides: List<Ride>,
        nowMs: Long = 0L,
        baselineMs: Long = 0L,
        fuelPricePerLitre: Double = DEFAULT_FUEL_PRICE_RUPEES,
    ): Int = idleFuel(rides, nowMs, baselineMs, fuelPricePerLitre).rupees

    data class IssStats(
        /** ISS stops the cluster counted over the window (issCount deltas). */
        val stops: Int,
        /** Average engine-off seconds per stop; 0 when no usable pair. */
        val avgStopSeconds: Int,
    )

    /**
     * Idle-stop picture from real cluster counters. [baselineMs] matches the
     * idle-fuel reset point; zero includes all stored rides. Null when the
     * cluster never reported a stop count, so older rides simply hide it.
     */
    fun issStats(
        rides: List<Ride>,
        @Suppress("UNUSED_PARAMETER") nowMs: Long = 0L,
        baselineMs: Long = 0L,
    ): IssStats? {
        val window = if (baselineMs > 0L) rides.filter { it.startedAt >= baselineMs } else rides
        val stops = window.sumOf { it.issStops }
        if (stops <= 0) return null
        val issSeconds = window.sumOf { it.issMs } / 1000L
        return IssStats(
            stops = stops,
            avgStopSeconds = UnusedMetrics.issStopSeconds(issSeconds, stops),
        )
    }

    data class ServiceAdvice(
        val odometerIntervalKm: Int,
        val suggestedKm: Int,
        val severe: Boolean,
        val reasons: List<String>,
    )

    /**
     * Severe use (short trips, cold-ish starts, long idle) advances the service
     * reminder. This is a heuristic nudge, never a mileage prediction.
     */
    fun serviceAdvice(rides: List<Ride>, currentOdometerKm: Double): ServiceAdvice {
        val shortTrips = rides.count { it.distanceKm in 0.31..3.0 }
        val longIdle = rides.count { it.idleMin >= 10 }
        val coldish = rides.count { it.rideKind == "Morning ride" && it.distanceKm > 0.3 }
        val reasons = buildList {
            if (shortTrips >= 6) add("$shortTrips short trips under 3 km")
            if (longIdle >= 4) add("$longIdle rides with 10+ min idling")
            if (coldish >= 8) add("$coldish morning rides likely from cold")
        }
        val reduction = (0.04 * shortTrips + 0.05 * longIdle + 0.02 * coldish)
            .coerceAtMost(0.4)
        val interval = 5_000
        return ServiceAdvice(
            odometerIntervalKm = interval,
            suggestedKm = (interval * (1 - reduction)).roundToInt(),
            severe = reasons.isNotEmpty(),
            reasons = reasons,
        )
    }
}

/**
 * One-dimensional Kalman fusion of cluster speed with phone GPS speed.
 * Produces a smoother speed and a slowly learned cluster-vs-GPS offset (the
 * speedometer error). GPS readings are optional: with none, the cluster value
 * passes through smoothly.
 */
class SpeedFusion(
    private val processNoise: Double = 0.25,
    private val clusterVariance: Double = 1.0,
) {
    private var estimate = 0.0
    private var variance = 4.0
    private var biasSum = 0.0
    private var biasCount = 0
    private var samples = 0

    data class Fused(val kmh: Int, val errorKmh: Double, val samples: Int)

    fun reset() {
        estimate = 0.0
        variance = 4.0
        biasSum = 0.0
        biasCount = 0
        samples = 0
    }

    fun update(clusterKmh: Double, gpsKmh: Double?, gpsAccuracyM: Double? = null): Fused {
        // Predict.
        variance += processNoise
        // GPS is trusted in proportion to its reported accuracy.
        if (gpsKmh != null && gpsKmh >= 0) {
            val r = max(2.0, (gpsAccuracyM ?: 5.0)) * max(2.0, (gpsAccuracyM ?: 5.0))
            val k = variance / (variance + r)
            estimate += k * (gpsKmh - estimate)
            variance *= (1 - k)
            if (clusterKmh >= 3 && gpsKmh >= 3) {
                biasSum += clusterKmh - gpsKmh
                biasCount++
            }
        }
        // Cluster reading: cheap, frequent, but may be biased (speedometer error).
        val kc = variance / (variance + clusterVariance)
        estimate += kc * (clusterKmh - estimate)
        variance *= (1 - kc)
        samples++
        return Fused(
            kmh = estimate.coerceAtLeast(0.0).roundToInt(),
            errorKmh = if (biasCount >= 10) biasSum / biasCount else 0.0,
            samples = samples,
        )
    }
}

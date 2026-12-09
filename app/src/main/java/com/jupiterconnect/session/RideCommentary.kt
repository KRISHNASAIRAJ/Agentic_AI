package com.jupiterconnect.session

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.min

/**
 * Deterministic "coach" commentary built ONLY from numbers the app already
 * records: ride counters/samples, the rider's own history, and fuel fills.
 * No network, no inference beyond arithmetic — every sentence carries its
 * evidence, comparisons are against the rider's own recent baseline, and
 * thin data suppresses the comment entirely. (A later AI phrasing layer may
 * reword these findings, but must never invent events or numbers.)
 *
 * Wording rule: no RPM in the UI — engine strain is described in plain words.
 */
object RideCommentaryEngine {

    data class RideCommentary(
        val headline: String,
        /** One-line summary for ride-list cards. */
        val snippet: String,
        val bullets: List<String>,
        /** Single next-ride focus, or null when nothing needs fixing. */
        val focusTip: String?,
        /** Estimated petrol used and its cost, when mileage and price are credible. */
        val costLine: String? = null,
        val ecoScore: Int,
        val smoothScore: Int?,
    )

    data class FillCommentary(
        val headline: String,
        val lines: List<String>,
        val pricePerLitreRupees: Double,
        val costPerKmRupees: Double,
    )

    private data class Finding(
        val severity: Double,
        val bullet: String,
        val tip: String?,
        val positive: Boolean = false,
    )

    private val IST: ZoneId = ZoneId.of("Asia/Kolkata")

    // ------------------------------------------------------------ rides

    /**
     * @param historyDesc rides newest-first (RideStore order); baselines come
     *  from rides older than [ride].
     * @param fuelPricePerLitreRupees latest fill price, for the idle-fuel ₹
     *  estimate; null hides the money figure.
     */
    fun forRide(
        ride: Ride,
        historyDesc: List<Ride>,
        overspeedLimitKmh: Int,
        fuelPricePerLitreRupees: Double? = null,
    ): RideCommentary? {
        if (ride.distanceKm < 2.0 || ride.durationMin < 3) return null
        val counters = hasCounters(ride)
        if (ride.speedSamples.size < 5 && !counters) return null

        val eco = RideAnalytics.ecoScore(ride)
        val findings = mutableListOf<Finding>()

        val previous = historyDesc.filter { it.startedAt < ride.startedAt }
        val baselineHeavy = previous.take(10)
            .filter { it.speedSamples.size >= 8 }
            .map { RideAnalytics.ecoScore(it).heavyThrottleShare }
            .takeIf { it.size >= 3 }?.let { median(it) }
        val baselineMileage = previous.filter {
            it.distanceKm >= 3.0 && it.tripMileageKmpl > 0
        }.take(15).map { it.tripMileageKmpl.toDouble() }
            .takeIf { it.size >= 3 }?.let { median(it) }

        // Petrol used and its rupee cost: the ride's own mileage first, then
        // the rider's recent median. Only shown with credible values.
        val price = fuelPricePerLitreRupees
        val rideKmpl = ride.tripMileageKmpl.takeIf { it in 15..90 }?.toDouble()
            ?: baselineMileage?.takeIf { it in 15.0..90.0 }
        val costLine = if (price != null && price in 50.0..200.0 && rideKmpl != null &&
            ride.distanceKm > 0.3
        ) {
            val litres = ride.distanceKm / rideKmpl
            "~%.2f L \u00b7 ~\u20b9%.0f this ride (%.0f km/L \u00b7 \u20b9%.1f/L)".format(
                litres, litres * price, rideKmpl, price)
        } else null

        // Overspeed vs the rider's own limit (live counter, else estimate).
        val (overMin, overMax) = overspeedOf(ride, overspeedLimitKmh)
        if (overMin >= 0.5 && overspeedLimitKmh in 40..80) {
            val sev = overMin / 3.0 + (overMax - overspeedLimitKmh).coerceAtLeast(0) / 25.0
            findings += Finding(
                severity = sev,
                bullet = "Above your $overspeedLimitKmh km/h limit for ${fmtMin(overMin)} min" +
                    if (overMax > 0) " (top $overMax km/h)" else "",
                tip = "Ease off earlier and hold it under $overspeedLimitKmh km/h — " +
                    "the extra speed costs more fuel than the time it buys.",
            )
        }

        // Heavy throttle vs personal baseline (or absolute when no history).
        val heavy = eco.heavyThrottleShare
        if (baselineHeavy != null && baselineHeavy > 0 &&
            heavy >= 0.18 && heavy >= baselineHeavy * 1.4) {
            findings += Finding(
                severity = (heavy - baselineHeavy) * 6.0,
                bullet = "Heavy throttle ${pct(heavy)} of the ride — " +
                    "your usual is ${pct(baselineHeavy)}",
                tip = "Roll the throttle on progressively instead of pinning it; " +
                    "same pace through the mid-range, visibly better mileage.",
            )
        } else if (baselineHeavy == null && heavy >= 0.35) {
            findings += Finding(
                severity = (heavy - 0.2) * 5.0,
                bullet = "Heavy throttle ${pct(heavy)} of the ride",
                tip = "Feed the throttle in progressively — full throttle at low " +
                    "speed is where fuel goes fastest.",
            )
        }

        // Hard launches (same definition as the eco score).
        if (eco.hardLaunches >= 2) {
            findings += Finding(
                severity = eco.hardLaunches * 0.5,
                bullet = if (eco.hardLaunches == 2) "2 hard launches off signals"
                    else "${eco.hardLaunches} hard launches off signals",
                tip = "Feed the throttle gently for the first 100 m after each " +
                    "signal — same pace, less fuel.",
            )
        } else if (eco.hardLaunches == 1) {
            findings += Finding(
                severity = 0.4,
                bullet = "1 hard launch off a signal",
                tip = null,
            )
        }

        // Harsh braking / acceleration.
        val harshBrakes = harshBrakesOf(ride, counters)
        if (harshBrakes >= 2) {
            findings += Finding(
                severity = harshBrakes * 0.4,
                bullet = "$harshBrakes harsh braking events",
                tip = "Brake earlier and lighter to keep your momentum — " +
                    "smoother braking saves fuel and brake pads.",
            )
        }
        val harshAccel = harshAccelOf(ride, counters)
        if (harshAccel >= 3 && overMin < 0.5) {
            findings += Finding(
                severity = harshAccel * 0.3,
                bullet = "$harshAccel surges of sharp acceleration",
                tip = "Squeeze the throttle on instead of snapping it open.",
            )
        }

        // Idling waste: engine-on time at zero speed only. ISS time is engine
        // off, so it must not be blamed on the rider (money with a real price).
        val durationMs = (ride.durationMin * 60_000L).coerceAtLeast(1L)
        val engineOnIdleMs = (ride.idleMs - ride.issMs).coerceAtLeast(0L)
        val idleShare = engineOnIdleMs.toDouble() / durationMs
        val idleMin = engineOnIdleMs / 60_000L
        if (idleShare >= 0.25 && idleMin >= 3) {
            val money = fuelPricePerLitreRupees?.let { price ->
                // ~0.4 ml/s while idling on a small scooter engine.
                val litres = idleMin * 60.0 * 0.0004
                if (litres * price >= 2.0) " \u2014 about \u20b9%.0f of fuel".format(litres * price) else ""
            } ?: ""
            findings += Finding(
                severity = idleShare * 2.0,
                bullet = "Idled $idleMin min (${pct(idleShare)} of the ride)$money",
                tip = "Let idle-stop cut the engine at long waits, or switch off " +
                    "when you'll be stopped over a minute.",
            )
        }

        // Idle-stop credit from the cluster's own ISS counter: the engine was
        // off at signals, so that fuel was not burnt at all.
        if (ride.issMs >= 10_000L) {
            val litres = ride.issMs / 1000.0 * 0.0004
            val money = fuelPricePerLitreRupees?.let { " \u00b7 \u20b9%.0f".format(litres * it) } ?: ""
            findings += Finding(
                severity = 0.3,
                positive = true,
                bullet = "Idle-stop saved ~%.2f L%s \u2014 engine off %d min at signals"
                    .format(litres, money, (ride.issMs / 60_000L).coerceAtLeast(1)),
                tip = null,
            )
        }

        // Strong throttle while cold (below the 57°C warm-up target).
        if (ride.coldHeavyThrottleMs >= 20_000L) {
            findings += Finding(
                severity = ride.coldHeavyThrottleMs / 60_000.0,
                bullet = "Strong throttle for ${ride.coldHeavyThrottleMs / 1000}s while " +
                    "the engine was still below 57°C",
                tip = "Keep the first minute gentle until warm-up completes — " +
                    "less wear and less unburnt fuel.",
            )
        }

        // Eco/Power mode: personal proven benefit when history allows.
        val modeMsTotal = ride.ecoModeMs + ride.powerModeMs
        if (counters && modeMsTotal > 0 && ride.distanceKm >= 5.0) {
            val ecoShare = ride.ecoModeMs.toDouble() / modeMsTotal
            val proven = ecoModeBenefit(historyDesc)
            if (ecoShare < 0.25 && proven != null) {
                findings += Finding(
                    severity = 0.9,
                    bullet = "Your Eco-mode rides average %.0f km/L vs %.0f in Power mode; " +
                        "this ride was mostly Power".format(proven.first, proven.second),
                    tip = "Try Eco for cruising stretches — on your own logged rides " +
                        "it returns better mileage.",
                )
            } else if (ecoShare < 0.25) {
                findings += Finding(
                    severity = 0.5,
                    bullet = "Power mode covered ${pct(1.0 - ecoShare)} of this ride",
                    tip = "Try Eco for cruising stretches; Power is for overtakes.",
                )
            }
        }

        // Speed-band context when overspeed was not the story.
        val band70Pct = if (ride.bandMs.sum() > 0)
            ride.bandMs[3].toDouble() / ride.bandMs.sum() else 0.0
        if (overMin < 0.5 && band70Pct >= 0.25 && ride.topSpeedKmh >= 70) {
            findings += Finding(
                severity = 0.6,
                bullet = "Spent ${pct(band70Pct)} of the ride above 70 km/h",
                tip = "High-speed cruising is where this scooter drinks fastest — " +
                    "60–65 km/h covers ground nearly as fast for less fuel.",
            )
        }

        // Mileage vs personal baseline.
        if (ride.tripMileageKmpl > 0 && baselineMileage != null && baselineMileage > 0) {
            val diff = (ride.tripMileageKmpl - baselineMileage) / baselineMileage
            if (diff >= 0.08) {
                findings += Finding(
                    severity = 0.5, positive = true,
                    bullet = "Mileage ${ride.tripMileageKmpl} km/L — ${pct(diff)} " +
                        "better than your usual %.0f".format(baselineMileage),
                    tip = null,
                )
            } else if (diff <= -0.10 && ride.distanceKm >= 5.0) {
                findings += Finding(
                    severity = 0.8,
                    bullet = "Mileage ${ride.tripMileageKmpl} km/L — ${pct(abs(diff))} " +
                        "below your usual %.0f".format(baselineMileage),
                    tip = "If the next fill confirms the drop, check tyre pressure " +
                        "and the air filter.",
                )
            }
        }

        val negatives = findings.filter { !it.positive }.sortedByDescending { it.severity }
        val positives = findings.filter { it.positive }
        val bullets = (negatives.take(3) + positives).take(3).map { it.bullet }
        val worst = negatives.firstOrNull()?.severity ?: 0.0
        val headline = when {
            eco.score >= 85 && worst < 1.2 -> "Excellent ride"
            eco.score >= 70 && worst < 1.5 -> "Steady ride"
            eco.score >= 50 -> "Mixed ride"
            else -> "Thirsty ride"
        }
        val smooth = smoothScore(ride, eco.hardLaunches, harshBrakes, harshAccel)
        val top = negatives.firstOrNull()
        val snippet = top?.bullet ?: positives.firstOrNull()?.bullet
            ?: ("Eco ${eco.score}" + if (smooth != null) " · Smooth $smooth" else "")
        return RideCommentary(
            headline = headline,
            snippet = snippet,
            bullets = bullets,
            focusTip = top?.takeIf { it.severity >= 0.7 }?.tip,
            costLine = costLine,
            ecoScore = eco.score,
            smoothScore = smooth,
        )
    }

    // ------------------------------------------------------------ fills

    /**
     * Commentary for one fill, kept deliberately plain: a one-line verdict
     * vs the rider's own average, plus at most ONE extra line - the most
     * useful reason (hard riding, pump, price, dash-vs-fills) - so the card
     * reads as one clear message instead of a list of percentages.
     */
    fun forFill(
        fill: FuelFill,
        fills: List<FuelFill>,
        rides: List<Ride>,
        overspeedLimitKmh: Int = 60,
    ): FillCommentary? {
        if (fill.liters <= 0.0 || fill.distanceKm <= 0.0) return null
        val chrono = fills.sortedWith(compareBy<FuelFill> { it.dateIst }.thenBy { it.no })
        val idx = chrono.indexOfFirst { it.no == fill.no && it.dateIst == fill.dateIst }
            .takeIf { it >= 0 } ?: return null
        val prior = chrono.subList(0, idx)
        val price = (fill.amountPaise / 100.0) / fill.liters
        val costPerKm = (fill.amountPaise / 100.0) / fill.distanceKm
        val lines = mutableListOf<String>()
        // Plain verdict vs the rider's own history (trend needs 8+ valid
        // fills before it); afterwards exactly one explanation line wins.
        val trend = RideAnalytics.mileageTrend(prior)
        val mileage = fill.mileageKmpl
        // Without a fill-to-fill mileage there is nothing to coach on.
        if (mileage <= 0.0) return null
        var headline = "Latest fill"
        var lowMileage = false
        if (trend != null) {
            when {
                mileage > trend.high -> {
                    headline = "Good mileage"
                    lines += "%.1f km/L this fill — better than your usual %.1f km/L average."
                        .format(mileage, trend.mean)
                }
                mileage < trend.low -> {
                    headline = "Low mileage"
                    lowMileage = true
                    lines += "%.1f km/L this fill — lower than your usual %.1f km/L average."
                        .format(mileage, trend.mean)
                }
                else -> {
                    headline = "Normal mileage"
                    lines += "%.1f km/L this fill — close to your usual %.1f km/L average."
                        .format(mileage, trend.mean)
                }
            }
        } else {
            val prevMileage = prior.lastOrNull { it.mileageKmpl > 0 }?.mileageKmpl
            if (prevMileage != null && prevMileage > 0) {
                val diffPct = (mileage - prevMileage) / prevMileage * 100.0
                headline = when {
                    diffPct <= -5.0 -> "Low mileage"
                    diffPct >= 5.0 -> "Good mileage"
                    else -> "Normal mileage"
                }
                lowMileage = diffPct <= -5.0
                lines += "%.1f km/L this fill — previous fill was %.1f km/L."
                    .format(mileage, prevMileage)
            } else {
                lines += "%.1f km/L from this fill.".format(mileage)
            }
        }
        var ridingReason: String? = null
        var ridingGeneric: String? = null
        var clusterNote: String? = null

        // Attribution: rides between the previous fill date and this one.
        if (idx > 0) {
            val prevDate = parseDate(chrono[idx - 1].dateIst)
            val thisDate = parseDate(fill.dateIst)
            if (prevDate != null && thisDate != null) {
                val window = rides.filter { r ->
                    val d = Instant.ofEpochMilli(r.startedAt).atZone(IST).toLocalDate()
                    d.isAfter(prevDate) && !d.isAfter(thisDate)
                }
                val windowKm = window.sumOf { it.distanceKm }
                if (window.size >= 2 && windowKm >= 10.0) {
                    val heavy = weightedHeavyShare(window)
                    val before = rides.filter {
                        !Instant.ofEpochMilli(it.startedAt).atZone(IST).toLocalDate()
                            .isAfter(prevDate)
                    }.sortedByDescending { it.startedAt }.take(10)
                    val baselineHeavy = before.takeIf { it.size >= 3 }
                        ?.let { weightedHeavyShare(it) }
                    if (lowMileage && baselineHeavy != null && baselineHeavy > 0 &&
                        heavy >= 0.18 && heavy >= baselineHeavy * 1.3) {
                        ridingReason = "You used the throttle harder than usual since " +
                            "the last fill — that lowers mileage."
                    } else if (heavy >= 0.28) {
                        ridingGeneric = "Mostly hard riding since the last fill — " +
                            "gentle pickup usually improves mileage."
                    }
                    // Hard launches / overspeed stay on the Rides cards -
                    // repeating them here only buried the fill message.
                    // Cluster-vs-fills cross-check over the same tank, only
                    // when the gap is big enough to matter, in plain words.
                    val withMileage = window.filter { it.tripMileageKmpl > 0 }
                    val calibKm = withMileage.sumOf { it.distanceKm }
                    if (calibKm >= 10.0) {
                        val clusterAvg = withMileage.sumOf {
                            it.tripMileageKmpl * it.distanceKm } / calibKm
                        val diffPct = (clusterAvg - mileage) / mileage * 100.0
                        if (abs(diffPct) >= 5.0) {
                            clusterNote = "Your scooter showed %.1f km/L, fills measure " +
                                "%.1f km/L — trust the fill number."
                                .format(clusterAvg, mileage)
                        }
                    }
                }
            }
        }

        // Price vs usual (median of the last 10 prior fills at any station).
        var priceNote: String? = null
        val priorPrices = prior.takeLast(10)
            .filter { it.liters > 0 }
            .map { (it.amountPaise / 100.0) / it.liters }
        if (priorPrices.size >= 3) {
            val usual = median(priorPrices)
            val diff = price - usual
            if (usual > 0 && abs(diff) / usual >= 0.02) {
                val extra = abs(diff) * fill.liters
                priceNote = if (diff > 0)
                    "Price ₹%.2f/L is ₹%.2f more than your usual ₹%.2f — about ₹%.0f extra."
                        .format(price, diff, usual, extra)
                else
                    "Price ₹%.2f/L is ₹%.2f less than your usual ₹%.2f — saves about ₹%.0f."
                        .format(price, -diff, usual, extra)
            }
        }

        // Station pattern (only with enough fills at that station to judge).
        var stationWarning: String? = null
        var stationPraise: String? = null
        val station = fill.station.trim()
        if (station.isNotBlank()) {
            val atStation = chrono.filter {
                it.station.trim().equals(station, ignoreCase = true) && it.mileageKmpl > 0
            }
            val priorValid = prior.filter { it.mileageKmpl > 0 }
            if (atStation.size >= 3 && priorValid.isNotEmpty()) {
                val stationAvg = atStation.map { it.mileageKmpl }.average()
                val overallAvg = priorValid.map { it.mileageKmpl }.average()
                if (overallAvg > 0 && stationAvg < overallAvg * 0.92) {
                    stationWarning = "Fills at $station usually give lower mileage " +
                        "(%.0f km/L vs %.0f overall) — try a different pump."
                        .format(stationAvg, overallAvg)
                } else if (overallAvg > 0 && stationAvg > overallAvg * 1.08) {
                    stationPraise = "Fills at $station give good mileage in your records " +
                        "(%.0f km/L) — keep using it.".format(stationAvg)
                }
            }
        }

        // Exactly ONE extra line: the most useful explanation or note.
        // (Hard riding explains a low tank; a pump warning beats price;
        // price beats the dash cross-check; praise/generic tips last.)
        val extra = when {
            lowMileage && ridingReason != null -> ridingReason
            stationWarning != null -> stationWarning
            priceNote != null -> priceNote
            clusterNote != null -> clusterNote
            stationPraise != null -> stationPraise
            else -> ridingGeneric
        }
        if (extra != null) lines += extra
        return FillCommentary(headline, lines, price, costPerKm)
    }

    // ------------------------------------------------------------ helpers

    private fun hasCounters(r: Ride): Boolean =
        (r.ecoModeMs + r.powerModeMs) > 0 || r.overspeedMs > 0 || r.coldHeavyThrottleMs > 0

    /** (minutes above limit, max km/h above it). Counter first, samples fallback. */
    private fun overspeedOf(r: Ride, limitKmh: Int): Pair<Double, Int> {
        if (limitKmh !in 40..80) return 0.0 to 0
        if (r.overspeedMs > 0) return (r.overspeedMs / 60_000.0) to r.overspeedMaxKmh
        val speeds = r.speedSamples
        if (speeds.isEmpty()) return 0.0 to 0
        val above = speeds.count { it > limitKmh }
        if (above == 0) return 0.0 to 0
        val avgIntervalSec = (r.durationMin * 60.0) / speeds.size
        return (above * avgIntervalSec / 60.0) to (speeds.maxOrNull() ?: 0)
    }

    private fun harshBrakesOf(r: Ride, counters: Boolean): Int =
        if (counters) r.harshBrakeCount else sampleDeltas(r) { d -> d <= -15 }

    private fun harshAccelOf(r: Ride, counters: Boolean): Int =
        if (counters) r.harshAccelCount else sampleDeltas(r) { d -> d >= 15 }

    private fun sampleDeltas(r: Ride, match: (Int) -> Boolean): Int {
        val s = r.speedSamples
        var n = 0
        for (i in 1 until s.size) if (match(s[i] - s[i - 1])) n++
        return n
    }

    private fun jerkEvents(r: Ride): Int {
        val t = r.throttleSamples
        var n = 0
        for (i in 1 until t.size) if (abs(t[i] - t[i - 1]) >= 50) n++
        return n
    }

    private fun smoothScore(r: Ride, launches: Int, harshBrakes: Int, harshAccel: Int): Int? {
        if (r.speedSamples.size < 5 && !hasCounters(r)) return null
        val penalty = min(30.0, harshBrakes * 6.0) + min(20.0, harshAccel * 5.0) +
            min(15.0, jerkEvents(r) * 2.0) + min(15.0, launches * 3.0)
        return (100.0 - penalty).toInt().coerceIn(0, 100)
    }

    /** Eco-mode mileage advantage from the rider's own logged rides, if proven. */
    private fun ecoModeBenefit(historyDesc: List<Ride>): Pair<Double, Double>? {
        val usable = historyDesc.filter {
            hasCounters(it) && it.tripMileageKmpl > 0 && it.distanceKm >= 3.0 &&
                (it.ecoModeMs + it.powerModeMs) > 0
        }
        val ecoRides = usable.filter { it.ecoModeMs.toDouble() / (it.ecoModeMs + it.powerModeMs) >= 0.5 }
        val powerRides = usable.filter { it.ecoModeMs.toDouble() / (it.ecoModeMs + it.powerModeMs) < 0.25 }
        if (ecoRides.size < 2 || powerRides.size < 2) return null
        val ecoAvg = ecoRides.map { it.tripMileageKmpl }.average()
        val powerAvg = powerRides.map { it.tripMileageKmpl }.average()
        return if (powerAvg > 0 && ecoAvg > powerAvg * 1.05) ecoAvg to powerAvg else null
    }

    private fun weightedHeavyShare(rides: List<Ride>): Double {
        var weighted = 0.0
        var samples = 0
        rides.forEach { r ->
            val eco = RideAnalytics.ecoScore(r)
            weighted += eco.heavyThrottleShare * eco.samples
            samples += eco.samples
        }
        return if (samples > 0) weighted / samples else 0.0
    }

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
    }

    private fun parseDate(dateIst: String): LocalDate? =
        runCatching { LocalDate.parse(dateIst.take(10)) }.getOrNull()

    private fun pct(frac: Double): String {
        val signed = if (frac < 0) "-" else ""
        return "$signed%.0f%%".format(abs(frac) * 100.0)
    }

    private fun fmtMin(min: Double): String =
        if (min >= 10.0) "%.0f".format(min) else "%.1f".format(min)
}

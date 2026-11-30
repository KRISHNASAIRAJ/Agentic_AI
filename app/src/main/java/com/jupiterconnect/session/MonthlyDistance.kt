package com.jupiterconnect.session

import java.util.Calendar
import java.util.TimeZone

/** IST calendar key for an epoch millisecond: YEAR * 100 + MONTH (0-based). */
internal fun monthKeyFor(timeMs: Long): Int {
    val c = Calendar.getInstance(IST)
    c.timeInMillis = timeMs
    return c.get(Calendar.YEAR) * 100 + c.get(Calendar.MONTH)
}

/** The last [count] month keys, oldest first, in IST. */
internal fun lastMonthKeys(count: Int, nowMs: Long): List<Int> {
    val c = Calendar.getInstance(IST)
    c.timeInMillis = nowMs
    c.set(Calendar.DAY_OF_MONTH, 1)
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return buildList {
        repeat(count) {
            add(c.get(Calendar.YEAR) * 100 + c.get(Calendar.MONTH))
            c.add(Calendar.MONTH, -1)
        }
        reverse()
    }
}

/**
 * Distance ridden since the last fuel fill, taken from the live odometer. The
 * imported fuel log stops at its last fill date; the cluster keeps reporting
 * odometer every day we connect, so this is the missing tail for the current
 * month. Never negative (an odo reset or stale reading must not shrink a bar).
 */
internal fun odometerKmSinceLastFill(
    lastFillOdometerKm: Double?,
    currentOdometerKm: Double,
): Double = if (lastFillOdometerKm != null && currentOdometerKm > lastFillOdometerKm)
    currentOdometerKm - lastFillOdometerKm else 0.0

/**
 * Monthly kilometres for the history bars. Odometer deltas between cloud fuel
 * fills drive every month, so a bar always agrees with the odometer. Where a
 * month has no usable fill odometer it falls back to the imported fuel total,
 * and the current month additionally adds the live odometer tail since the last
 * fill. Connected rides are a floor, never the primary source.
 *
 * @return month key (YEAR*100+MONTH) to kilometres, for all six keys.
 */
internal fun monthlyDistanceKm(
    rides: List<Ride>,
    fuelMonths: List<FuelMonth>,
    fills: List<FuelFill>,
    lastFillOdometerKm: Double?,
    currentOdometerKm: Double,
    nowMs: Long,
): Map<Int, Double> {
    val keys = lastMonthKeys(6, nowMs)
    val currentKey = monthKeyFor(nowMs)
    val fuelByKey = fuelMonths.associateBy { it.key }
    val rideByKey = rides.groupingBy { monthKeyFor(it.startedAt) }
        .fold(0.0) { sum, ride -> sum + ride.distanceKm }
    // Odometer deltas between fills are the source of truth for every bar,
    // not just an audit after the fact. This keeps history in step with the
    // cloud odometer and removes the bar-vs-odo mismatches.
    val odoByKey = odoKmByMonth(fills, currentOdometerKm, nowMs)

    return keys.associateWith { key ->
        val fromOdo = odoByKey[key]?.takeIf { it > 0 }
        val fromFuel = fuelByKey[key]?.km
        val fromRides = rideByKey[key] ?: 0.0
        when {
            fromOdo != null -> maxOf(fromOdo, fromRides)
            key == currentKey -> maxOf(
                (fromFuel ?: 0.0) + odometerKmSinceLastFill(
                    lastFillOdometerKm, currentOdometerKm),
                fromRides,
            )
            else -> fromFuel ?: fromRides
        }
    }
}

/**
 * Kilometres implied purely by odometer readings: every fill's delta from the
 * previous fill, assigned to that fill's IST month, plus the live tail since
 * the newest fill in the current month. Used to audit the history bars - if a
 * bar disagrees with this, the cause is a missing fill or a stale odometer.
 * These deltas now also drive the history bars, keeping them in step with the
 * cloud odometer instead of only auditing afterwards.
 */
internal fun odoKmByMonth(
    fills: List<FuelFill>,
    currentOdometerKm: Double,
    nowMs: Long,
): Map<Int, Double> {
    val ordered = fills.sortedBy { it.dateIst }
    val result = mutableMapOf<Int, Double>()
    for (i in 1 until ordered.size) {
        val delta = ordered[i].odometerKm - ordered[i - 1].odometerKm
        if (delta <= 0) continue
        val key = fuelMonthKey(ordered[i].dateIst) ?: continue
        result[key] = (result[key] ?: 0.0) + delta
    }
    ordered.lastOrNull()?.let { last ->
        // A fill with no odometer (0/null in the cloud) must not make the
        // current bar equal to the whole lifetime odometer reading.
        if (last.odometerKm > 0 && currentOdometerKm > last.odometerKm) {
            val key = monthKeyFor(nowMs)
            result[key] = (result[key] ?: 0.0) + (currentOdometerKm - last.odometerKm)
        }
    }
    return result
}

private val IST: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

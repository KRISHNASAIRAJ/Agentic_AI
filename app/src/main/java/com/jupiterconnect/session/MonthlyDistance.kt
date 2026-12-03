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
 * Monthly kilometres for the history bars.
 *
 * The app was built recently, so old months have no odometer readings of their
 * own - the only distance record for them is the imported fuel fills. Those
 * months use the fills' kilometres. Months recorded by this app use the
 * odometer instead: every saved ride's distance is the odometer span seen while
 * connected, and the current month also gets the live odometer tail since the
 * last finalised ride.
 *
 * Fuel-fill ODOMETER READINGS are deliberately never used to derive a bar:
 * imported fills carry stale/0 values that do not match the live odometer,
 * which is what made the old bar-vs-odo check disagree with total kilometres.
 *
 * @return month key (YEAR*100+MONTH) to kilometres, for all six keys.
 */
internal fun monthlyDistanceKm(
    rides: List<Ride>,
    fuelMonths: List<FuelMonth>,
    currentOdometerKm: Double,
    nowMs: Long,
    lastRideOdoKm: Double = 0.0,
): Map<Int, Double> {
    val keys = lastMonthKeys(6, nowMs)
    val currentKey = monthKeyFor(nowMs)
    val fuelByKey = fuelMonths.associateBy { it.key }
    val rideByKey = rides.groupingBy { monthKeyFor(it.startedAt) }
        .fold(0.0) { sum, ride -> sum + ride.distanceKm }
    // Straight from the live odometer, not from a fuel fill. With no recorded
    // ride there is no trustworthy baseline, so no tail is guessed.
    val odoTailKm = if (lastRideOdoKm > 0 && currentOdometerKm > lastRideOdoKm)
        currentOdometerKm - lastRideOdoKm else 0.0

    return keys.associateWith { key ->
        val fromFuel = fuelByKey[key]?.km?.takeIf { it > 0 }
        val fromRides = rideByKey[key]?.takeIf { it > 0 }
        val base = if (key == currentKey) {
            maxOf(fromFuel ?: 0.0, fromRides ?: 0.0)
        } else {
            fromFuel ?: fromRides ?: 0.0
        }
        base + if (key == currentKey) odoTailKm else 0.0
    }
}

private val IST: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

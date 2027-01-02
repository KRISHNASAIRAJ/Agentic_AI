package com.jupiterconnect.session

import java.util.Calendar
import java.util.TimeZone

/** IST calendar key for an epoch millisecond: YEAR * 100 + MONTH (0-based). */
internal fun monthKeyFor(timeMs: Long): Int {
    val c = Calendar.getInstance(IST)
    c.timeInMillis = timeMs
    return c.get(Calendar.YEAR) * 100 + c.get(Calendar.MONTH)
}

/** Absolute month index (year * 12 + 0-based month) for span arithmetic. */
internal fun monthIndex(key: Int): Int = key / 100 * 12 + key % 100

/** Inclusive number of months from [fromKey] to [toKey], clamped to 1..60. */
internal fun monthCountInclusive(fromKey: Int, toKey: Int): Int =
    (monthIndex(toKey) - monthIndex(fromKey) + 1).coerceIn(1, 60)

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
 * @return month key (YEAR*100+MONTH) to kilometres, for the last
 * [monthCount] keys (6 for the Rides bars card; the full-history screen
 * passes the whole span from the earliest record).
 */
internal fun monthlyDistanceKm(
    rides: List<Ride>,
    fuelMonths: List<FuelMonth>,
    currentOdometerKm: Double,
    nowMs: Long,
    monthCount: Int = 6,
    lastRideOdoKm: Double = 0.0,
    monthOdoBaseKey: Int = -1,
    monthOdoBaseKm: Double = 0.0,
): Map<Int, Double> {
    val keys = lastMonthKeys(monthCount.coerceAtLeast(1), nowMs)
    val currentKey = monthKeyFor(nowMs)
    val fuelByKey = fuelMonths.associateBy { it.key }
    val rideByKey = rides.groupingBy { monthKeyFor(it.startedAt) }
        .fold(0.0) { sum, ride -> sum + ride.distanceKm }
    // Straight from the live odometer, not from a fuel fill. With no recorded
    // ride there is no trustworthy baseline, so no tail is guessed.
    val odoTailKm = if (lastRideOdoKm > 0 && currentOdometerKm > lastRideOdoKm)
        currentOdometerKm - lastRideOdoKm else 0.0
    // Whole-month odometer span from the first live reading of the month.
    // It already contains every recorded ride and the tail, so it replaces
    // them rather than adding on top - this is what credits kilometres ridden
    // while the app was not recording a ride.
    val monthOdoSpanKm = if (monthOdoBaseKey == currentKey && monthOdoBaseKm > 0 &&
        currentOdometerKm > monthOdoBaseKm
    ) currentOdometerKm - monthOdoBaseKm else 0.0

    return keys.associateWith { key ->
        val fromFuel = fuelByKey[key]?.km?.takeIf { it > 0 }
        val fromRides = rideByKey[key]?.takeIf { it > 0 }
        val base = if (key == currentKey) {
            maxOf(fromFuel ?: 0.0, fromRides ?: 0.0)
        } else {
            fromFuel ?: fromRides ?: 0.0
        }
        if (key != currentKey) base
        else if (monthOdoSpanKm > 0) maxOf(base, monthOdoSpanKm)
        else base + odoTailKm
    }
}

private val IST: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

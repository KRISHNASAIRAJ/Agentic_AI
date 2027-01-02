package com.jupiterconnect.session

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Distance ridden per weekday of the current week (Monday first), for the
 * Home "THIS WEEK" card. [dailyKm] always has 7 entries; [todayIndex] is
 * 0 = Monday .. 6 = Sunday in the device time zone.
 */
data class WeeklyStats(
    val dailyKm: List<Float>,
    val totalKm: Float,
    val todayIndex: Int = -1,
    /** Rides inside this week; shown on the weekly stats screen. */
    val rideCount: Int = 0,
    /** Total riding time (minutes) inside this week. */
    val rideMinutes: Long = 0L,
)

/**
 * Group rides by local date for the week containing [nowMs] (Monday start,
 * [zone] — the device zone in the app). Rides outside Mon 00:00 .. Sun 24:00
 * local are excluded. Pure so the week grouping can be unit tested.
 */
fun computeWeeklyStats(
    rides: List<Ride>,
    nowMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): WeeklyStats {
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val monday = today.with(DayOfWeek.MONDAY)
    val daily = MutableList(7) { 0f }
    var rideCount = 0
    var rideMinutes = 0L
    rides.forEach { ride ->
        val date = Instant.ofEpochMilli(ride.startedAt).atZone(zone).toLocalDate()
        val index = ChronoUnit.DAYS.between(monday, date).toInt()
        if (index in 0..6) {
            daily[index] += ride.distanceKm.toFloat()
            rideCount++
            rideMinutes += ride.durationMin
        }
    }
    return WeeklyStats(
        dailyKm = daily,
        totalKm = daily.sum().coerceAtLeast(0f),
        todayIndex = today.dayOfWeek.value - 1,
        rideCount = rideCount,
        rideMinutes = rideMinutes,
    )
}

/**
 * Headline total for the week card: one decimal only under 10 km, whole
 * number otherwise, and a plain "0" for an empty week.
 */
fun formatWeeklyTotalKm(totalKm: Float): String = when {
    totalKm <= 0f -> "0"
    totalKm < 10f -> "%.1f".format(totalKm)
    else -> "%.0f".format(totalKm)
}

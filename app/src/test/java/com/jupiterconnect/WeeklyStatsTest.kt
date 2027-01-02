package com.jupiterconnect

import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.computeWeeklyStats
import com.jupiterconnect.session.formatWeeklyTotalKm
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Week grouping for the Home THIS WEEK card: Monday-start week in the device
 * zone, empty weeks, and the boundary instants around the week.
 */
class WeeklyStatsTest {

    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")

    private fun rideOn(date: LocalDate, hour: Int, km: Double): Ride {
        val start = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        return Ride(
            startedAt = start,
            endedAt = start + 30 * 60_000L,
            distanceKm = km,
            avgSpeedKmh = 30.0,
            topSpeedKmh = 50,
            durationMin = 30,
        )
    }

    private fun ms(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    // 2026-12-07 is a Monday; 2026-12-05 (the day the screenshots were taken)
    // is a Saturday in the same week.
    private val monday: LocalDate = LocalDate.of(2026, 12, 7)
    private val saturday: LocalDate = LocalDate.of(2026, 12, 5)
    private val previousSunday: LocalDate = LocalDate.of(2026, 11, 29)
    private val nextMonday: LocalDate = LocalDate.of(2026, 12, 14)

    @Test
    fun groups_by_weekday_with_monday_first() {
        val stats = computeWeeklyStats(
            rides = listOf(
                rideOn(monday, 8, 8.4),
                rideOn(monday.plusDays(1), 9, 16.2),
                rideOn(monday.plusDays(1), 18, 3.0),
                rideOn(monday.plusDays(4), 7, 21.5),
            ),
            nowMs = ms(monday.plusDays(4), 20),
            zone = zone,
        )
        assertEquals(listOf(8.4f, 19.2f, 0f, 0f, 21.5f, 0f, 0f), stats.dailyKm)
        assertEquals(49.1f, stats.totalKm, 0.01f)
        assertEquals(4, stats.todayIndex) // Friday
        assertEquals(4, stats.rideCount)
        assertEquals(120L, stats.rideMinutes)
    }

    @Test
    fun empty_week_is_all_zeros() {
        val stats = computeWeeklyStats(emptyList(), ms(saturday, 12), zone)
        assertEquals(List(7) { 0f }, stats.dailyKm)
        assertEquals(0f, stats.totalKm, 0.001f)
        assertEquals(5, stats.todayIndex) // Saturday
        assertEquals(0, stats.rideCount)
        assertEquals(0L, stats.rideMinutes)
        assertEquals("0", formatWeeklyTotalKm(stats.totalKm))
    }

    @Test
    fun week_boundary_excludes_adjacent_weeks() {
        // Sunday 23:59 of last week and Monday 00:00 of next week are out;
        // Monday 00:00 and Sunday 23:59 of this week are in.
        val stats = computeWeeklyStats(
            rides = listOf(
                rideOn(previousSunday, 23, 99.0),
                rideOn(monday, 0, 1.0),
                rideOn(monday.plusDays(6), 23, 2.0),
                rideOn(nextMonday, 0, 88.0),
            ),
            nowMs = ms(monday.plusDays(2), 12),
            zone = zone,
        )
        assertEquals(1f, stats.dailyKm[0], 0.001f)
        assertEquals(2f, stats.dailyKm[6], 0.001f)
        assertEquals(3f, stats.totalKm, 0.001f)
        // Only the two in-week rides count toward the weekly screen totals.
        assertEquals(2, stats.rideCount)
        assertEquals(60L, stats.rideMinutes)
    }

    @Test
    fun saturday_belongs_to_week_that_started_previous_monday() {
        // Viewed on Saturday 2026-12-05, the week started Monday 2026-11-30.
        val weekMonday = LocalDate.of(2026, 11, 30)
        val stats = computeWeeklyStats(
            rides = listOf(
                rideOn(weekMonday, 8, 5.0),
                rideOn(saturday, 10, 7.0),
                rideOn(previousSunday, 10, 50.0), // 2026-11-29: last week
            ),
            nowMs = ms(saturday, 12),
            zone = zone,
        )
        assertEquals(5f, stats.dailyKm[0], 0.001f)
        assertEquals(7f, stats.dailyKm[5], 0.001f)
        assertEquals(12f, stats.totalKm, 0.001f)
    }

    @Test
    fun total_formatting_decimal_only_under_10km() {
        assertEquals("0", formatWeeklyTotalKm(0f))
        assertEquals("7.2", formatWeeklyTotalKm(7.2f))
        assertEquals("9.9", formatWeeklyTotalKm(9.94f))
        assertEquals("10", formatWeeklyTotalKm(10.4f))
        assertEquals("42", formatWeeklyTotalKm(42.0f))
        assertEquals("1234", formatWeeklyTotalKm(1234.0f))
    }
}

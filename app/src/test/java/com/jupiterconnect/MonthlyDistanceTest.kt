package com.jupiterconnect

import com.jupiterconnect.session.FuelMonth
import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.aggregateFuelMonths
import com.jupiterconnect.session.lastMonthKeys
import com.jupiterconnect.session.monthCountInclusive
import com.jupiterconnect.session.monthKeyFor
import com.jupiterconnect.session.monthlyDistanceKm
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class MonthlyDistanceTest {

    private val ist = TimeZone.getTimeZone("Asia/Kolkata")

    private fun istTime(year: Int, month: Int, day: Int, hour: Int = 9): Long {
        val c = Calendar.getInstance(ist)
        c.clear()
        c.set(year, month, day, hour, 0, 0)
        return c.timeInMillis
    }

    private fun ride(ms: Long, km: Double) = Ride(ms, ms + 600_000L, km, 30.0, 50, 10)

    // Keys are YEAR * 100 + Calendar.MONTH (0-based): Nov 2026 = 202610.
    @Test
    fun month_keys_are_ist_and_oldest_first() {
        val now = istTime(2026, Calendar.NOVEMBER, 23)
        assertEquals(202610, monthKeyFor(now))
        val keys = lastMonthKeys(6, now)
        assertEquals(6, keys.size)
        assertEquals(202605, keys.first()) // June 2026
        assertEquals(202610, keys.last())  // November 2026
    }

    @Test
    fun ist_day_boundary_stays_in_november() {
        // 1 Dec 01:00 IST is still 30 Nov in UTC.
        assertEquals(202611, monthKeyFor(istTime(2026, Calendar.DECEMBER, 1, 1)))
    }

    @Test
    fun old_months_use_fuel_fills_not_ride_totals() {
        val now = istTime(2026, Calendar.NOVEMBER, 23)
        val fuel = listOf(FuelMonth(202609, 674.0, 0.0, 0L, 5)) // October
        val rides = listOf(ride(istTime(2026, Calendar.SEPTEMBER, 5), 900.0))
        val km = monthlyDistanceKm(rides, fuel, 5600.0, now)
        assertEquals(674.0, km[202609]!!, 0.001)
    }

    @Test
    fun old_month_without_fuel_uses_stored_rides() {
        val now = istTime(2026, Calendar.NOVEMBER, 23)
        val rides = listOf(
            ride(istTime(2026, Calendar.SEPTEMBER, 5), 11.0),
            ride(istTime(2026, Calendar.SEPTEMBER, 15), 22.0),
        )
        val km = monthlyDistanceKm(rides, emptyList(), 0.0, now)
        assertEquals(33.0, km[202608]!!, 0.001)
    }

    @Test
    fun current_month_adds_live_odometer_tail_to_fuel_data() {
        val now = istTime(2026, Calendar.NOVEMBER, 23)
        val fuel = listOf(FuelMonth(202610, 918.0, 0.0, 0L, 6)) // November
        val rides = listOf(ride(istTime(2026, Calendar.NOVEMBER, 20), 5.3))
        // The ride ended at 5564 km; the cluster now reads 5600 km. The 36 km
        // tail is added directly from the odometer, not from a fuel reading.
        val km = monthlyDistanceKm(rides, fuel, 5600.0, now, lastRideOdoKm = 5564.0)
        assertEquals(954.0, km[202610]!!, 0.001)
    }

    @Test
    fun current_month_does_not_double_count_a_finalised_ride() {
        val now = istTime(2026, Calendar.NOVEMBER, 23)
        val rides = listOf(ride(istTime(2026, Calendar.NOVEMBER, 20), 120.0))
        // The ride ended at the current odometer: no tail is left to add.
        val km = monthlyDistanceKm(rides, emptyList(), 5600.0, now, lastRideOdoKm = 5600.0)
        assertEquals(120.0, km[202610]!!, 0.001)
        // A later connected reading advances the bar by exactly that delta.
        val km2 = monthlyDistanceKm(rides, emptyList(), 5700.0, now, lastRideOdoKm = 5600.0)
        assertEquals(220.0, km2[202610]!!, 0.001)
    }

    @Test
    fun fuel_fill_odometer_readings_never_drive_bars() {
        val now = istTime(2026, Calendar.NOVEMBER, 23)
        // These fills carry odo 5200 / 5400 / 5564, which do not add up to the
        // kilometres actually recorded. Only their distance_km values count.
        val fuel = listOf(
            FuelMonth(202609, 200.0, 0.0, 0L, 5), // October
            FuelMonth(202610, 164.0, 0.0, 0L, 6), // November
        )
        val rides = listOf(ride(istTime(2026, Calendar.OCTOBER, 15), 10.0))
        val km = monthlyDistanceKm(rides, fuel, 5600.0, now, lastRideOdoKm = 5564.0)
        assertEquals(200.0, km[202609]!!, 0.001)
        assertEquals(200.0, km[202610]!!, 0.001) // 164 fuel + 36 live odo tail
    }

    @Test
    fun unrecorded_kilometres_fill_the_current_month_from_its_odometer_anchor() {
        val now = istTime(2026, Calendar.NOVEMBER, 23)
        val rides = listOf(ride(istTime(2026, Calendar.NOVEMBER, 20), 40.0))
        // The month started at 5500 km and the cluster now reads 5600. One
        // 40 km ride was recorded; the other 60 km were ridden without the
        // app recording anything.
        val km = monthlyDistanceKm(
            rides, emptyList(), 5600.0, now,
            lastRideOdoKm = 5540.0,
            monthOdoBaseKey = 202610,
            monthOdoBaseKm = 5500.0,
        )
        assertEquals(100.0, km[202610]!!, 0.001)
    }

    @Test
    fun stale_month_anchor_is_ignored() {
        val now = istTime(2026, Calendar.NOVEMBER, 23)
        // The anchor belongs to October: November falls back to the ride tail.
        val km = monthlyDistanceKm(
            emptyList(), emptyList(), 5600.0, now,
            lastRideOdoKm = 5564.0,
            monthOdoBaseKey = 202609,
            monthOdoBaseKm = 4000.0,
        )
        assertEquals(36.0, km[202610]!!, 0.001)
    }

    @Test
    fun month_anchor_never_hides_recorded_rides() {
        val now = istTime(2026, Calendar.NOVEMBER, 23)
        val rides = listOf(ride(istTime(2026, Calendar.NOVEMBER, 2), 300.0))
        // The anchor was set late (mid-month), so its span is smaller than the
        // rides already recorded - the larger total wins.
        val km = monthlyDistanceKm(
            rides, emptyList(), 5600.0, now,
            monthOdoBaseKey = 202610,
            monthOdoBaseKm = 5550.0,
        )
        assertEquals(300.0, km[202610]!!, 0.001)
    }

    @Test
    fun full_history_span_reaches_beyond_six_months() {
        // Jan 2026 (202600) to Nov 2026 (202610) inclusive is 11 months.
        assertEquals(11, monthCountInclusive(202600, 202610))
        assertEquals(1, monthCountInclusive(202610, 202610))
        // Clamped so a corrupt earliest key cannot build an endless list.
        assertEquals(60, monthCountInclusive(200000, 202610))

        val now = istTime(2026, Calendar.NOVEMBER, 23)
        val rides = listOf(ride(istTime(2026, Calendar.JANUARY, 10), 42.0))
        val km = monthlyDistanceKm(rides, emptyList(), 0.0, now, monthCount = 11)
        assertEquals(11, km.size)
        assertEquals(42.0, km[202600]!!, 0.001)
        // The default six-month window still excludes January.
        val six = monthlyDistanceKm(rides, emptyList(), 0.0, now)
        assertEquals(6, six.size)
        assertEquals(null, six[202600])
    }

    @Test
    fun no_fills_uses_stored_rides_everywhere() {
        val now = istTime(2026, Calendar.NOVEMBER, 23)
        val rides = listOf(ride(istTime(2026, Calendar.NOVEMBER, 20), 7.5))
        val km = monthlyDistanceKm(rides, emptyList(), 0.0, now)
        assertEquals(7.5, km[202610]!!, 0.001)
        assertEquals(0.0, km[202605]!!, 0.001)
    }
}

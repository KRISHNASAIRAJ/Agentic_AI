package com.jupiterconnect

import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.RideAnalytics
import com.jupiterconnect.traffic.TrafficClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class RideAnalyticsMetricsTest {

    private fun ride(startedAt: Long, idleMs: Long = 0L): Ride = Ride(
        startedAt = startedAt,
        endedAt = startedAt + 1_800_000L,
        distanceKm = 12.0,
        avgSpeedKmh = 40.0,
        topSpeedKmh = 55,
        durationMin = 30,
        idleMs = idleMs,
    )

    @Test
    fun estimated_litres_matches_manual_points() {
        assertEquals(0.0, RideAnalytics.estimatedLitres(0), 0.001)
        assertEquals(1.2, RideAnalytics.estimatedLitres(1), 0.001)
        assertEquals(3.2, RideAnalytics.estimatedLitres(3), 0.001)
        assertEquals(5.0, RideAnalytics.estimatedLitres(9), 0.001)
    }

    @Test
    fun trusted_range_uses_worst_recent_mileage() {
        // Worst of the last mileages (42) x 2 bars (2.1 L) = 88 km.
        assertEquals(88, RideAnalytics.trustedRangeKm(2, listOf(45, 42, 50), 40))
        // No ride history: cluster average fallback (40 x 1.2 L = 48).
        assertEquals(48, RideAnalytics.trustedRangeKm(1, emptyList(), 40))
        // Nothing usable: 0, never a fabricated range.
        assertEquals(0, RideAnalytics.trustedRangeKm(1, listOf(0, -3), 0))
    }

    @Test
    fun idle_fuel_cost_counts_last_30_days_only() {
        val now = 1_700_000_000_000L
        val dayMs = 24L * 60 * 60 * 1000
        val rides = listOf(
            // 30 min idling yesterday: 0.5 h x 0.4 L/h x Rs105 = Rs21.
            ride(now - dayMs, idleMs = 30L * 60 * 1000),
            // 2 h idling 31 days ago: outside the window, excluded.
            ride(now - 31 * dayMs, idleMs = 2L * 60 * 60 * 1000),
        )
        assertEquals(21, RideAnalytics.idleFuelCostRupees(rides, now))
        assertEquals(0, RideAnalytics.idleFuelCostRupees(emptyList(), now))
    }

    @Test
    fun bill_due_line_matches_meridian_rules() {
        val today = LocalDate.of(2026, 12, 15)
        // Due today, not paid this month.
        assertEquals(
            "BILL DUE ELECTRICITY",
            TrafficClient.billDueLine(
                listOf(Triple("Electricity", "2026-12-15", "2026-11")), today),
        )
        // Due tomorrow also counts.
        assertEquals(
            "BILL DUE RENT",
            TrafficClient.billDueLine(
                listOf(Triple("Rent", "2026-12-16", "")), today),
        )
        // Overdue last month, still unpaid.
        assertEquals(
            "BILL DUE BROADBAND",
            TrafficClient.billDueLine(
                listOf(Triple("Broadband", "2026-11-28", "2026-10")), today),
        )
        // Paid this month: no line.
        assertNull(
            TrafficClient.billDueLine(
                listOf(Triple("Electricity", "2026-12-15", "2026-12")), today),
        )
        // Due next week: no line yet.
        assertNull(
            TrafficClient.billDueLine(
                listOf(Triple("Electricity", "2026-12-22", "2026-11")), today),
        )
        // Malformed date is skipped, not crashed on.
        assertNull(
            TrafficClient.billDueLine(
                listOf(Triple("Electricity", "not-a-date", "")), today),
        )
    }
}

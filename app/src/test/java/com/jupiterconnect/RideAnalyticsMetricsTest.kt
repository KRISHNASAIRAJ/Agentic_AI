package com.jupiterconnect

import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.RideAnalytics
import com.jupiterconnect.traffic.TrafficClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class RideAnalyticsMetricsTest {

    private fun ride(startedAt: Long, idleMs: Long = 0L,
        issMs: Long = 0L): Ride = Ride(
        startedAt = startedAt,
        endedAt = startedAt + 1_800_000L,
        distanceKm = 12.0,
        avgSpeedKmh = 40.0,
        topSpeedKmh = 55,
        durationMin = 30,
        idleMs = idleMs,
        issMs = issMs,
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
    fun idle_fuel_cost_respects_reset_baseline() {
        val now = 1_700_000_000_000L
        val dayMs = 24L * 60 * 60 * 1000
        val rides = listOf(
            // 30 min idling yesterday: 0.5 h x 0.4 L/h x Rs105 = Rs21.
            ride(now - dayMs, idleMs = 30L * 60 * 1000),
            // 2 h idling before the reset baseline: excluded.
            ride(now - 31 * dayMs, idleMs = 2L * 60 * 60 * 1000),
        )
        val baseline = now - 30L * dayMs
        assertEquals(21, RideAnalytics.idleFuelCostRupees(rides, now, baseline))
        assertEquals(0, RideAnalytics.idleFuelCostRupees(emptyList(), now, baseline))
        // Without a baseline every stored ride contributes.
        assertEquals(105, RideAnalytics.idleFuelCostRupees(rides, now))
    }

    @Test
    fun per_ride_idle_and_eco_fuel_estimates_are_visible() {
        val r = ride(
            startedAt = 1_700_000_000_000L,
            idleMs = 10L * 60 * 1000,
        ).copy(
            ecoModeMs = 15L * 60 * 1000,
            tripMileageKmpl = 50,
        )
        // 10 idle minutes = 1/6 h * 0.4 L/h = 0.0667 L -> Rs7.
        assertEquals(7, RideAnalytics.idleFuelCostRupees(r, 105.0))
        // 30 min ride, 15 min Eco, 12 km => 6 Eco km / 50 km/L * 10% = 0.012 L.
        assertEquals(0.012, RideAnalytics.ecoSavedFuelLitres(r), 0.0001)
        assertEquals(1, RideAnalytics.ecoSavedFuelCostRupees(r, 105.0))
    }

    @Test
    fun idle_fuel_excludes_auto_start_stop_engine_off_time() {
        val now = 1_700_000_000_000L
        val dayMs = 24L * 60 * 60 * 1000
        // 30 min stationary, of which 24 min was engine-off via EcoSaver
        // auto start-stop: only 6 min of actual engine idling is charged.
        val r = ride(now - dayMs, idleMs = 30L * 60 * 1000,
            issMs = 24L * 60 * 1000)
        assertEquals(6L * 60 * 1000, r.engineOnIdleMs)
        val fuel = RideAnalytics.idleFuel(listOf(r), now)
        assertEquals(6.0, fuel.hours * 60, 0.001)
        assertEquals(0.1 * 0.4, fuel.litres, 0.001)
        assertEquals(4, fuel.rupees)
        // Eco score uses engine-on idle share too, not engine-off stops.
        // 6 min idle of a 30 min ride = 20%.
        val eco = RideAnalytics.ecoScore(r)
        assertEquals(0.2, eco.idleShare, 0.001)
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

package com.jupiterconnect

import com.jupiterconnect.session.FuelFill
import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.RideCommentaryEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RideCommentaryTest {

    private fun at(iso: String): Long = Instant.parse(iso).toEpochMilli()

    private fun ride(
        startedAtIso: String,
        distanceKm: Double = 12.0,
        durationMin: Long = 30,
        speeds: List<Int>,
        throttles: List<Int>,
        tripMileageKmpl: Int = 0,
        overspeedMs: Long = 0L,
        overspeedMaxKmh: Int = 0,
        ecoModeMs: Long = 0L,
        powerModeMs: Long = 0L,
    ): Ride = Ride(
        startedAt = at(startedAtIso),
        endedAt = at(startedAtIso) + durationMin * 60_000L,
        distanceKm = distanceKm,
        avgSpeedKmh = distanceKm / (durationMin / 60.0),
        topSpeedKmh = speeds.maxOrNull() ?: 0,
        durationMin = durationMin,
        speedSamples = speeds,
        throttleSamples = throttles,
        tripMileageKmpl = tripMileageKmpl,
        overspeedMs = overspeedMs,
        overspeedMaxKmh = overspeedMaxKmh,
        ecoModeMs = ecoModeMs,
        powerModeMs = powerModeMs,
    )

    private fun cleanRide(iso: String, tripMileage: Int = 0) = ride(
        iso,
        speeds = List(20) { 45 },
        throttles = List(20) { 30 },
        tripMileageKmpl = tripMileage,
    )

    @Test
    fun short_ride_is_not_commented_on() {
        val tiny = ride(
            "2026-01-10T09:00:00+05:30",
            distanceKm = 1.2,
            durationMin = 4,
            speeds = List(10) { 30 },
            throttles = List(10) { 80 },
        )
        assertNull(RideCommentaryEngine.forRide(tiny, emptyList(), 60))
    }

    @Test
    fun overspeed_counter_drives_bullet_and_tip() {
        val r = ride(
            "2026-01-10T09:00:00+05:30",
            distanceKm = 25.0,
            speeds = List(20) { 52 },
            throttles = List(20) { 40 },
            overspeedMs = 180_000L,
            overspeedMaxKmh = 72,
            ecoModeMs = 600_000L,
            powerModeMs = 600_000L,
        )
        val coach = RideCommentaryEngine.forRide(r, emptyList(), 60)
        assertNotNull(coach)
        assertTrue(coach!!.bullets.any { it.contains("Above your 60 km/h limit for 3.0 min") })
        assertTrue(coach.focusTip!!.contains("under 60"))
    }

    @Test
    fun legacy_ride_overspeed_is_estimated_from_samples() {
        val speeds = List(30) { 68 }
        val r = ride(
            "2026-01-10T09:00:00+05:30",
            distanceKm = 20.0,
            durationMin = 20,
            speeds = speeds,
            throttles = List(30) { 45 },
        )
        val coach = RideCommentaryEngine.forRide(r, emptyList(), 60)
        assertNotNull(coach)
        assertTrue(coach!!.bullets.any { it.contains("Above your 60 km/h limit") })
    }

    @Test
    fun hard_launches_are_flagged() {
        val r = ride(
            "2026-01-10T09:00:00+05:30",
            distanceKm = 8.0,
            durationMin = 15,
            speeds = listOf(0, 10, 25, 40, 50, 20, 8, 18, 35, 50),
            throttles = listOf(90, 95, 40, 30, 30, 20, 90, 85, 40, 30),
        )
        val coach = RideCommentaryEngine.forRide(r, emptyList(), 60)
        assertNotNull(coach)
        assertTrue(coach!!.bullets.any { it.contains("hard launches") })
        assertNotNull(coach.focusTip)
    }

    @Test
    fun clean_ride_has_no_focus_and_positive_mileage_vs_baseline() {
        val history = listOf(
            cleanRide("2026-01-03T09:00:00+05:30", tripMileage = 45),
            cleanRide("2026-01-05T09:00:00+05:30", tripMileage = 40),
            cleanRide("2026-01-07T09:00:00+05:30", tripMileage = 50),
        )
        val current = cleanRide("2026-01-10T09:00:00+05:30", tripMileage = 55)
        val coach = RideCommentaryEngine.forRide(
            current, listOf(current) + history, 60)
        assertNotNull(coach)
        assertEquals("Excellent ride", coach!!.headline)
        assertNull(coach.focusTip)
        assertTrue(coach.bullets.any { it.contains("better than your usual") })
    }

    @Test
    fun eco_mode_proven_benefit_from_own_history() {
        fun modeRide(iso: String, ecoMs: Long, powerMs: Long, mileage: Int) = ride(
            iso,
            speeds = List(20) { 45 },
            throttles = List(20) { 35 },
            tripMileageKmpl = mileage,
            ecoModeMs = ecoMs,
            powerModeMs = powerMs,
        )
        val history = listOf(
            modeRide("2026-01-02T09:00:00+05:30", 900_000, 100_000, 55),
            modeRide("2026-01-04T09:00:00+05:30", 800_000, 200_000, 53),
            modeRide("2026-01-06T09:00:00+05:30", 100_000, 900_000, 44),
            modeRide("2026-01-08T09:00:00+05:30", 200_000, 800_000, 46),
        )
        val current = modeRide("2026-01-10T09:00:00+05:30", 100_000, 900_000, 0)
        val coach = RideCommentaryEngine.forRide(current, listOf(current) + history, 60)
        assertNotNull(coach)
        assertTrue(coach!!.bullets.any { it.contains("Eco-mode rides average") })
    }

    // ------------------------------------------------------------ fills

    private fun fill(
        no: Int,
        date: String,
        mileage: Double,
        pricePerLitre: Double = 101.0,
        liters: Double = 5.0,
        station: String = "IndianOil",
    ) = FuelFill(
        no = no,
        dateIst = date,
        odometerKm = no * 220.0,
        distanceKm = mileage * liters,
        liters = liters,
        amountPaise = (pricePerLitre * liters * 100).toLong(),
        mileageKmpl = mileage,
        station = station,
    )

    private fun priorFills(count: Int = 8): List<FuelFill> =
        (1..count).map { i ->
            fill(i, "2026-01-%02d".format(i), if (i % 2 == 0) 50.0 else 46.0)
        }

    @Test
    fun fill_inside_band_with_price_rise_is_called_out() {
        val fills = priorFills() + fill(9, "2026-01-12", 49.0, pricePerLitre = 104.0)
        val coach = RideCommentaryEngine.forFill(fills.last(), fills, emptyList(), 60)
        assertNotNull(coach)
        assertEquals("Normal tank", coach!!.headline)
        assertTrue(coach.lines.any { it.contains("inside your normal") })
        assertTrue(coach.lines.any { it.contains("above your usual") })
    }

    @Test
    fun fill_drop_is_attributed_to_heavy_throttle_between_fills() {
        val fills = priorFills() + fill(9, "2026-02-01", 40.0)
        fun heavyRide(iso: String) = ride(
            iso,
            distanceKm = 15.0,
            speeds = List(20) { 52 },
            throttles = List(20) { 90 },
        )
        fun lightRide(iso: String) = ride(
            iso,
            distanceKm = 15.0,
            speeds = List(20) { 45 },
            // 2 of 10 samples heavy -> 20% heavy-throttle baseline.
            throttles = List(20) { i -> if (i % 10 < 2) 80 else 30 },
        )
        val rides = listOf(
            // Baseline rides: on/before the previous fill date (2026-01-08).
            lightRide("2026-01-02T09:00:00+05:30"),
            lightRide("2026-01-04T09:00:00+05:30"),
            lightRide("2026-01-06T09:00:00+05:30"),
            // Window rides: after 2026-01-08, on/before the latest fill.
            heavyRide("2026-01-22T09:00:00+05:30"),
            heavyRide("2026-01-25T09:00:00+05:30"),
            heavyRide("2026-01-28T09:00:00+05:30"),
        )
        val coach = RideCommentaryEngine.forFill(fills.last(), fills, rides, 60)
        assertNotNull(coach)
        assertEquals("Below-band tank", coach!!.headline)
        assertTrue(
            "expected attribution line, got ${coach.lines}",
            coach.lines.any { it.contains("likely why this tank fell short") })
    }

    @Test
    fun repeated_low_mileage_at_one_station_is_flagged() {
        val fills = (1..8).map { i ->
            if (i <= 5) fill(i, "2026-01-%02d".format(i), 50.0, station = "IndianOil")
            else fill(i, "2026-01-%02d".format(i), 40.0, station = "HP")
        } + fill(9, "2026-01-12", 41.0, station = "HP")
        val coach = RideCommentaryEngine.forFill(fills.last(), fills, emptyList(), 60)
        assertNotNull(coach)
        assertTrue(
            "expected station line, got ${coach!!.lines}",
            coach.lines.any { it.contains("fuel quality") })
    }

    // ------------------------------------------------------------ weekly

    @Test
    fun weekly_insight_reports_heavy_throttle_improvement() {
        fun weekRide(iso: String, heavy: Boolean) = ride(
            iso,
            speeds = List(20) { 45 },
            throttles = List(20) { i ->
                val heavySample = if (heavy) i % 2 == 0 else i % 10 == 0
                if (heavySample) 90 else 30
            },
        )
        // Now: Wed 2026-01-14. This week Mon 12th; last week Mon 5th.
        val rides = listOf(
            weekRide("2026-01-13T09:00:00+05:30", heavy = false),
            weekRide("2026-01-12T09:00:00+05:30", heavy = false),
            weekRide("2026-01-08T09:00:00+05:30", heavy = true),
            weekRide("2026-01-06T09:00:00+05:30", heavy = true),
        )
        val insight = RideCommentaryEngine.weeklyInsight(
            rides, at("2026-01-14T12:00:00+05:30"))
        assertNotNull(insight)
        assertTrue(insight!!.contains("down") && insight.contains("last week"))
    }
}

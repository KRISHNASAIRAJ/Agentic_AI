package com.jupiterconnect

import com.jupiterconnect.protocol.Telemetry
import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.RideAnalytics
import com.jupiterconnect.session.UnusedMetrics
import com.jupiterconnect.session.UnusedMetricsAccumulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnusedMetricsTest {

    private fun telemetry(
        avgSpeedKmh: Int = 0,
        backlightMode: Int = 0,
        vehicleState: Int = 0,
        softwareVersion: Int = 0,
        vehicleModel: Int = 0,
        isgBlinkCode: Int = 0,
        connectorStatus: Int = 0,
        clusterTheme: Int = 0,
        fuelInjectionTime: Int = 0,
        manifoldPressure: Int = 0,
        barometricPressureRaw: Int = 0,
        barometricPressure: Int = 0,
        engineRunTime: Int = 0,
        distanceTravelledKm: Int = 0,
        fuelInjectionVolume: Int = 0,
        otaStatus: Int = 0,
        issCount: Int = 0,
    ): Telemetry = Telemetry(
        averageSpeedKmh = avgSpeedKmh,
        backlightMode = backlightMode,
        vehicleState = vehicleState,
        softwareVersion = softwareVersion,
        vehicleModel = vehicleModel,
        isgBlinkCode = isgBlinkCode,
        connectorStatus = connectorStatus,
        clusterTheme = clusterTheme,
        fuelInjectionTime = fuelInjectionTime,
        manifoldPressure = manifoldPressure,
        barometricPressureRaw = barometricPressureRaw,
        barometricPressure = barometricPressure,
        engineRunTime = engineRunTime,
        distanceTravelledKm = distanceTravelledKm,
        fuelInjectionVolume = fuelInjectionVolume,
        otaStatus = otaStatus,
        issCount = issCount,
    )

    @Test
    fun counters_track_first_last_and_delta() {
        val acc = UnusedMetricsAccumulator()
        acc.observe(telemetry(fuelInjectionVolume = 1200, engineRunTime = 0,
            distanceTravelledKm = 100, issCount = 412))
        acc.observe(telemetry(fuelInjectionVolume = 1350, engineRunTime = 1800,
            distanceTravelledKm = 112, issCount = 419))
        val s = acc.snapshot()
        assertEquals(150, s.injVolDelta)
        assertEquals(1800, s.engineRunDelta)
        assertEquals(12, s.distTravDelta)
        assertEquals(7, s.issStops)
        assertEquals(412, s.issCountFirst)
        assertEquals(419, s.issCountLast)
    }

    @Test
    fun counter_reset_clamps_delta_to_zero() {
        val acc = UnusedMetricsAccumulator()
        acc.observe(telemetry(fuelInjectionVolume = 65000, issCount = 500))
        // u16 wrap / cluster reset mid-ride: last < first must not go negative.
        acc.observe(telemetry(fuelInjectionVolume = 10, issCount = 2))
        val s = acc.snapshot()
        assertEquals(0, s.injVolDelta)
        assertEquals(0, s.issStops)
        assertEquals(0, UnusedMetrics.counterDelta(900, 5))
        assertEquals(11, UnusedMetrics.counterDelta(900, 911))
    }

    @Test
    fun lifetime_iss_counter_ignores_leading_zero() {
        val acc = UnusedMetricsAccumulator()
        // First merged snapshots after connect: 0x19 not received yet.
        acc.observe(telemetry(issCount = 0))
        acc.observe(telemetry(issCount = 0))
        acc.observe(telemetry(issCount = 419))
        acc.observe(telemetry(issCount = 423))
        val s = acc.snapshot()
        assertEquals(419, s.issCountFirst)
        assertEquals(423, s.issCountLast)
        assertEquals(4, s.issStops)
    }

    @Test
    fun avg_speed_keeps_last_non_zero() {
        val acc = UnusedMetricsAccumulator()
        acc.observe(telemetry(avgSpeedKmh = 32))
        acc.observe(telemetry(avgSpeedKmh = 0))
        assertEquals(32, acc.snapshot().avgSpeedKmh)
        acc.observe(telemetry(avgSpeedKmh = 35))
        assertEquals(35, acc.snapshot().avgSpeedKmh)
    }

    @Test
    fun instant_fields_track_min_max_and_last() {
        val acc = UnusedMetricsAccumulator()
        acc.observe(telemetry(
            backlightMode = 2, fuelInjectionTime = 40, manifoldPressure = 40,
            barometricPressure = 1010, isgBlinkCode = 0, otaStatus = 0,
            clusterTheme = 1, softwareVersion = 7, vehicleModel = 163,
            vehicleState = 1, connectorStatus = 3,
        ))
        // Merged snapshot semantics: decodeFrame copies fields forward, so the
        // 0x11 identity bytes are still present on later frames.
        acc.observe(telemetry(
            backlightMode = 5, fuelInjectionTime = 240, manifoldPressure = 98,
            barometricPressure = 1013, isgBlinkCode = 4, otaStatus = 2,
            clusterTheme = 2, softwareVersion = 7, vehicleModel = 163,
            vehicleState = 1, connectorStatus = 3,
        ))
        val s = acc.snapshot()
        assertEquals(2, s.backlightFirst)
        assertEquals(5, s.backlightLast)
        assertEquals(40, s.injTimeMin)
        assertEquals(240, s.injTimeMax)
        assertEquals(40, s.manifoldMin)
        assertEquals(98, s.manifoldMax)
        assertEquals(1010, s.baroMin)
        assertEquals(1013, s.baroMax)
        assertEquals(4, s.isgBlinkMax)
        assertEquals(2, s.otaMax)
        assertEquals(7, s.softwareVersion)
        assertEquals(163, s.vehicleModel)
        assertEquals(2, s.clusterTheme)
        assertEquals(1, s.vehicleState)
        assertEquals(3, s.connectorStatus)
    }

    @Test
    fun reset_clears_all_probes() {
        val acc = UnusedMetricsAccumulator()
        acc.observe(telemetry(avgSpeedKmh = 32, issCount = 419, fuelInjectionVolume = 1350))
        acc.reset()
        val s = acc.snapshot()
        assertEquals(0, s.avgSpeedKmh)
        assertEquals(0, s.issStops)
        assertEquals(0, s.injVolDelta)
        assertEquals(0, s.injVolLast)
    }

    @Test
    fun log_line_carries_every_field() {
        val acc = UnusedMetricsAccumulator()
        acc.observe(telemetry(
            avgSpeedKmh = 32, backlightMode = 2, vehicleState = 1,
            softwareVersion = 7, vehicleModel = 163, connectorStatus = 3,
            clusterTheme = 1, fuelInjectionTime = 240, manifoldPressure = 98,
            barometricPressureRaw = 95, barometricPressure = 1013,
            engineRunTime = 1800, distanceTravelledKm = 112,
            fuelInjectionVolume = 1350, issCount = 419,
        ))
        val line = acc.logLine()
        assertTrue(line.startsWith("METRICS "))
        for (fragment in listOf(
            "avgSpd=32", "backlight=2..2", "vehState=1", "sw=7", "model=163",
            "isg=0", "conn=3", "theme=1", "injT=240..240", "injV=1350..1350(d0)",
            "engRun=1800..1800(d0)", "distTrav=112..112(d0)", "manifold=98..98",
            "baroRaw=95..95", "baro=1013..1013", "ota=0", "issCnt=419..419(stops0)",
        )) {
            assertTrue("missing $fragment in: $line", line.contains(fragment))
        }
    }

    @Test
    fun iss_stop_seconds_needs_both_sides() {
        assertEquals(25, UnusedMetrics.issStopSeconds(250, 10))
        assertEquals(0, UnusedMetrics.issStopSeconds(250, 0))
        assertEquals(0, UnusedMetrics.issStopSeconds(0, 10))
    }

    private fun ride(startedAt: Long, issStops: Int, issMs: Long): Ride = Ride(
        startedAt = startedAt,
        endedAt = startedAt + 1_800_000L,
        distanceKm = 12.0,
        avgSpeedKmh = 40.0,
        topSpeedKmh = 55,
        durationMin = 30,
        issStops = issStops,
        issMs = issMs,
    )

    @Test
    fun iss_stats_window_and_average() {
        val now = 1_800_000_000_000L
        val rides = listOf(
            ride(now - 10L * 86_400_000, issStops = 20, issMs = 500_000L),
            ride(now - 40L * 86_400_000, issStops = 99, issMs = 9_900_000L),
        )
        val stats = RideAnalytics.issStats(
            rides,
            now,
            baselineMs = now - 30L * 86_400_000,
        )!!
        // Only the post-reset ride counts: 20 stops sharing 500 s = 25 s each.
        assertEquals(20, stats.stops)
        assertEquals(25, stats.avgStopSeconds)
    }

    @Test
    fun iss_stats_null_without_stop_counts() {
        val now = 1_800_000_000_000L
        val rides = listOf(ride(now, issStops = 0, issMs = 500_000L))
        assertTrue(RideAnalytics.issStats(rides, now) == null)
    }
}

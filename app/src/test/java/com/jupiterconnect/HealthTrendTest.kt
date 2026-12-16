package com.jupiterconnect

import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.RideAnalytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthTrendTest {

    private fun ride(
        index: Int,
        batteryMinV: Double = 0.0,
        cruiseRpmPerKmh: Double = 0.0,
        zeroToSixtyRaw: Int = 0,
        maxTempC: Int = 0,
    ): Ride = Ride(
        startedAt = 1_700_000_000_000L + index * 86_400_000L,
        endedAt = 1_700_000_000_000L + index * 86_400_000L + 1_800_000L,
        distanceKm = 12.0,
        avgSpeedKmh = 40.0,
        topSpeedKmh = 55,
        durationMin = 30,
        startBatteryMinV = batteryMinV,
        cruiseRpmPerKmh = cruiseRpmPerKmh,
        zeroToSixtyRaw = zeroToSixtyRaw,
        maxEngineTempC = maxTempC,
    )

    @Test
    fun insufficient_rides_return_null() {
        val rides = (0 until 7).map { ride(it, batteryMinV = 12.6, cruiseRpmPerKmh = 80.0) }
        assertNull(RideAnalytics.healthTrend(rides))
    }

    @Test
    fun battery_sag_drop_is_detected() {
        // 5 baseline rides at 12.6 V, then 5 recent rides sagging to 12.0 V.
        val rides = (0 until 5).map { ride(it, batteryMinV = 12.6) } +
            (5 until 10).map { ride(it, batteryMinV = 12.0) }
        val trend = RideAnalytics.healthTrend(rides)!!
        assertEquals(12.0, trend.batteryNowV, 0.001)
        assertEquals(12.6, trend.batteryBaselineV, 0.001)
        assertEquals(0.6, trend.batteryDropV, 0.001)
        assertEquals(10, trend.batterySamples)
    }

    @Test
    fun belt_drift_is_detected() {
        val rides = (0 until 5).map { ride(it, cruiseRpmPerKmh = 80.0) } +
            (5 until 10).map { ride(it, cruiseRpmPerKmh = 84.0) }
        val trend = RideAnalytics.healthTrend(rides)!!
        assertEquals(84.0, trend.beltNow, 0.001)
        assertEquals(80.0, trend.beltBaseline, 0.001)
        assertEquals(5.0, trend.beltDriftPct, 0.001)
        assertEquals(10, trend.beltSamples)
    }

    @Test
    fun zero_to_sixty_trend_is_reported_without_a_verdict_claim() {
        val rides = (0 until 5).map { ride(it, zeroToSixtyRaw = 40) } +
            (5 until 10).map { ride(it, zeroToSixtyRaw = 44) }
        val trend = RideAnalytics.healthTrend(rides)!!
        assertEquals(44, trend.zeroNow)
        assertEquals(40, trend.zeroBaseline)
        assertEquals(10, trend.zeroSamples)
    }

    @Test
    fun out_of_range_and_missing_readings_are_ignored() {
        // Baseline garbage values must not produce a metric on their own.
        val rides = (0 until 10).map { ride(it, batteryMinV = 99.0, cruiseRpmPerKmh = 0.0) }
        assertNull(RideAnalytics.healthTrend(rides))
    }

    @Test
    fun engine_temp_peak_rise_is_detected() {
        val rides = (0 until 5).map { ride(it, maxTempC = 88) } +
            (5 until 10).map { ride(it, maxTempC = 99) }
        val trend = RideAnalytics.healthTrend(rides)!!
        assertEquals(99, trend.tempNowC)
        assertEquals(88, trend.tempBaselineC)
        assertEquals(11, trend.tempRiseC)
        assertEquals(10, trend.tempSamples)
    }

    @Test
    fun steady_health_reports_no_drift() {
        val rides = (0 until 10).map {
            ride(it, batteryMinV = 12.6, cruiseRpmPerKmh = 80.0, zeroToSixtyRaw = 40)
        }
        val trend = RideAnalytics.healthTrend(rides)!!
        assertEquals(0.0, trend.batteryDropV, 0.001)
        assertEquals(0.0, trend.beltDriftPct, 0.001)
        assertTrue(trend.batterySamples == 10 && trend.beltSamples == 10)
    }
}

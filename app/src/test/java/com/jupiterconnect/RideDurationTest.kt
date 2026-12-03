package com.jupiterconnect

import com.jupiterconnect.session.RideDurationFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

class RideDurationTest {

    @Test
    fun end_minus_start_is_authoritative() {
        assertEquals("24 min", RideDurationFormatter.format(1_000L, 1_000L + 24 * 60_000L))
        assertEquals("1h 05m", RideDurationFormatter.format(1_000L, 1_000L + 65 * 60_000L))
        assertEquals("2h 00m", RideDurationFormatter.format(0L, 2 * 60 * 60_000L))
    }

    @Test
    fun sub_minute_and_missing_values() {
        assertEquals("<1 min", RideDurationFormatter.format(0L, 59_000L))
        assertEquals("--", RideDurationFormatter.format(0L, 0L))
        assertEquals("--", RideDurationFormatter.format(null, 10_000L))
        // End before start is not a ride duration.
        assertEquals("--", RideDurationFormatter.format(20_000L, 10_000L))
    }

    @Test
    fun falls_back_to_recorded_duration_when_end_is_missing() {
        assertEquals("18 min", RideDurationFormatter.format(1_000L, null, 18 * 60_000L))
        assertEquals("<1 min", RideDurationFormatter.format(null, null, 30_000L))
        assertEquals("--", RideDurationFormatter.format(null, null, null))
    }
}

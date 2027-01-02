package com.jupiterconnect

import com.jupiterconnect.session.SpeedAlertPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedAlertPolicyTest {
    @Test
    fun fires_once_on_crossing_and_stays_quiet_below_limit() {
        val first = SpeedAlertPolicy.evaluate(false, 51, 50, 100_000L, 0L)
        assertTrue(first.fire)
        assertTrue(first.active)
        assertEquals(100_000L, first.lastAlertMs)

        val nextFrame = SpeedAlertPolicy.evaluate(true, 56, 50, 101_000L, 100_000L)
        assertFalse(nextFrame.fire)
        assertTrue(nextFrame.active)

        val below = SpeedAlertPolicy.evaluate(true, 49, 50, 102_000L, 100_000L)
        assertFalse(below.fire)
        assertFalse(below.active)
    }

    @Test
    fun repeats_every_20_seconds_only_while_still_above_limit() {
        val first = SpeedAlertPolicy.evaluate(false, 52, 50, 100_000L, 0L)
        assertEquals(100_000L, first.lastAlertMs)

        val at19s = SpeedAlertPolicy.evaluate(true, 55, 50, 119_000L, 100_000L)
        assertFalse(at19s.fire)

        val at20s = SpeedAlertPolicy.evaluate(true, 55, 50, 120_000L, 100_000L)
        assertTrue(at20s.fire)
        assertEquals(120_000L, at20s.lastAlertMs)

        val at39s = SpeedAlertPolicy.evaluate(true, 55, 50, 139_000L, 120_000L)
        assertFalse(at39s.fire)

        val at40s = SpeedAlertPolicy.evaluate(true, 55, 50, 140_000L, 120_000L)
        assertTrue(at40s.fire)
    }

    @Test
    fun re_arms_below_limit_and_does_not_repeat_while_below() {
        val active = SpeedAlertPolicy.evaluate(true, 50, 50, 115_000L, 100_000L)
        assertFalse(active.fire)
        assertTrue(active.active)

        val below = SpeedAlertPolicy.evaluate(true, 49, 50, 130_000L, 100_000L)
        assertFalse(below.fire)
        assertFalse(below.active)

        val stillBelow = SpeedAlertPolicy.evaluate(false, 49, 50, 150_000L, 100_000L)
        assertFalse(stillBelow.fire)
        assertFalse(stillBelow.active)

        val crossAgain = SpeedAlertPolicy.evaluate(false, 51, 50, 151_000L, 100_000L)
        assertTrue(crossAgain.fire)
        assertEquals(151_000L, crossAgain.lastAlertMs)
    }
}

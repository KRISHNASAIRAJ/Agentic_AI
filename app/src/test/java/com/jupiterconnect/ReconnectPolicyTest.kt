package com.jupiterconnect

import com.jupiterconnect.transport.ReconnectPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectPolicyTest {

    @Test
    fun first_attempts_are_direct_then_auto() {
        assertEquals(ReconnectPolicy.Mode.DIRECT, ReconnectPolicy.modeForAttempt(0))
        assertEquals(ReconnectPolicy.Mode.DIRECT, ReconnectPolicy.modeForAttempt(1))
        assertEquals(ReconnectPolicy.Mode.AUTO, ReconnectPolicy.modeForAttempt(2))
        assertEquals(ReconnectPolicy.Mode.AUTO, ReconnectPolicy.modeForAttempt(99))
    }

    @Test
    fun direct_delays_are_short_and_auto_has_no_delay() {
        assertEquals(2_000L, ReconnectPolicy.directDelayMs(0))
        assertEquals(5_000L, ReconnectPolicy.directDelayMs(1))
        assertNull(ReconnectPolicy.directDelayMs(2))
        assertNull(ReconnectPolicy.directDelayMs(99))
    }

    @Test
    fun tx_path_is_dead_only_after_limit_straight_failures() {
        assertFalse(ReconnectPolicy.txDead(0))
        assertFalse(ReconnectPolicy.txDead(ReconnectPolicy.TX_FAILURE_LIMIT - 1))
        assertTrue(ReconnectPolicy.txDead(ReconnectPolicy.TX_FAILURE_LIMIT))
        assertTrue(ReconnectPolicy.txDead(ReconnectPolicy.TX_FAILURE_LIMIT + 5))
    }
}

package com.jupiterconnect.session

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JunctionApproachLifecycleTest {
    @Test
    fun passedJunctionStaysHiddenUntilCloseReapproachOrNewRide() {
        val life = JunctionApproachLifecycle()
        life.resetForRide(100L)
        assertTrue(life.eligible("J", 100.0, 0L))
        // Receding beyond closest + 40 m marks it passed.
        assertFalse(life.eligible("J", 150.0, 1_000L))
        // A 60 s gap must not reset passed state.
        assertFalse(life.eligible("J", 500.0, 62_000L))
        // A real U-turn brings the rider back inside 100 m.
        assertTrue(life.eligible("J", 90.0, 70_000L))
    }

    @Test
    fun newRideClearsPassedState() {
        val life = JunctionApproachLifecycle()
        life.resetForRide(1L)
        life.eligible("J", 100.0, 0L)
        life.eligible("J", 180.0, 1_000L)
        assertFalse(life.eligible("J", 500.0, 2_000L))
        life.resetForRide(2L)
        assertTrue(life.eligible("J", 500.0, 3_000L))
    }
}

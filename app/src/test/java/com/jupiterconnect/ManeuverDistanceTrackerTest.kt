package com.jupiterconnect.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManeuverDistanceTrackerTest {
    @Test
    fun deadReckonsFinalMetresAndDoesNotReanchorOnRepeatedThreshold() {
        val tracker = ManeuverDistanceTracker()
        assertEquals(50, tracker.onObservation(50, "turn", 0))
        // 30 km/h = 8.33 m/s; 1.2 s covers ~10 m.
        assertEquals(40, tracker.advance(30, 1_200))
        val beforeRepeat = tracker.advance(30, 2_400)
        assertTrue(beforeRepeat < 40)
        // Google repeats the same thresholded 50 m notification.
        tracker.onObservation(50, "turn", 2_400)
        assertEquals(beforeRepeat, tracker.advance(30, 2_400))
    }

    @Test
    fun changedGoogleValueReanchors() {
        val tracker = ManeuverDistanceTracker()
        tracker.onObservation(50, "turn", 0)
        tracker.advance(30, 2_000)
        assertEquals(20, tracker.onObservation(20, "turn", 2_000))
    }

    @Test
    fun newManeuverAndStaleResetImmediately() {
        val tracker = ManeuverDistanceTracker()
        tracker.onObservation(50, "left", 0)
        tracker.advance(30, 1_000)
        assertEquals(50, tracker.onObservation(50, "uturn", 1_000))
        tracker.markStale()
        assertEquals(0, tracker.advance(30, 2_000))
    }

    @Test
    fun reversalDetectionUsesBearingDelta() {
        assertTrue(isHeadingReversal(10f, 175f))
        assertTrue(isHeadingReversal(350f, 170f))
        assertEquals(-20f, bearingDeltaDeg(10f, 350f), 0.01f)
    }
}

package com.jupiterconnect

import com.jupiterconnect.nav.LIVE_TRACK_DOTS
import com.jupiterconnect.nav.LiveTrackPhase
import com.jupiterconnect.nav.NavInstruction
import com.jupiterconnect.nav.haversineMeters
import com.jupiterconnect.nav.isTrailWorthyPoint
import com.jupiterconnect.nav.liveTrackArrivalLabel
import com.jupiterconnect.nav.liveTrackPhase
import com.jupiterconnect.nav.liveTrackProgress
import com.jupiterconnect.nav.liveTrackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTrackingTest {

    private fun instruction(
        etaMinutes: Int = 14,
        remainingMeters: Int = 2_200,
        street: String = "Gopanpally - Wipro Road",
        title: String = "Turn left",
    ) = NavInstruction(
        title = title, street = street, distanceMeters = 350,
        etaMinutes = etaMinutes, remainingMeters = remainingMeters,
        provider = "com.google.android.apps.maps",
    )

    @Test
    fun phase_follows_distance_left() {
        assertEquals(LiveTrackPhase.ON_THE_WAY, liveTrackPhase(2_200))
        assertEquals(LiveTrackPhase.ON_THE_WAY, liveTrackPhase(301))
        assertEquals(LiveTrackPhase.ALMOST_THERE, liveTrackPhase(300))
        assertEquals(LiveTrackPhase.ALMOST_THERE, liveTrackPhase(200))
        assertEquals(LiveTrackPhase.NEARBY, liveTrackPhase(60))
        assertEquals(LiveTrackPhase.NEARBY, liveTrackPhase(0))
        // No trip total published yet: still on the way, never "nearby".
        assertEquals(LiveTrackPhase.ON_THE_WAY, liveTrackPhase(-1))
    }

    @Test
    fun progress_comes_from_the_largest_km_left_seen() {
        assertEquals(0f, liveTrackProgress(2_200, 2_200), 0.001f)
        assertEquals(0.5f, liveTrackProgress(2_200, 1_100), 0.001f)
        assertEquals(1f, liveTrackProgress(2_200, 0), 0.001f)
        // A reroute that lengthens the trip never runs backwards.
        assertEquals(0f, liveTrackProgress(2_200, 3_000), 0.001f)
        // Unknown totals stay unknown (-1), never a fabricated fraction.
        assertEquals(-1f, liveTrackProgress(-1, 1_100), 0.001f)
        assertEquals(-1f, liveTrackProgress(2_200, -1), 0.001f)
        assertEquals(-1f, liveTrackProgress(0, 0), 0.001f)
    }

    @Test
    fun state_fills_dots_and_names_the_street() {
        val mid = liveTrackState(instruction(remainingMeters = 1_100), 2_200, 0L)
        assertEquals(LiveTrackPhase.ON_THE_WAY, mid.phase)
        assertEquals(0.5f, mid.progress, 0.001f)
        assertEquals(LIVE_TRACK_DOTS / 2, mid.filledDots)
        assertEquals("Gopanpally - Wipro Road", mid.heading)

        val near = liveTrackState(instruction(remainingMeters = 200), 2_200, 0L)
        assertEquals(LiveTrackPhase.ALMOST_THERE, near.phase)
        assertEquals("Almost there", near.phase.label)
    }

    @Test
    fun heading_falls_back_to_title_then_destination() {
        val byTitle = liveTrackState(
            instruction(street = "", title = "Turn right"), 2_200, 0L)
        assertEquals("Turn right", byTitle.heading)
        val blank = liveTrackState(
            instruction(street = " ", title = ""), 2_200, 0L)
        assertEquals("Destination", blank.heading)
    }

    @Test
    fun arrival_label_is_ist_clock_plus_eta() {
        // 2026-12-10 09:41 IST = 04:11 UTC.
        val now = java.time.Instant.parse("2026-12-10T04:11:00Z").toEpochMilli()
        assertEquals("9:55", liveTrackArrivalLabel(14, now))
        assertEquals("", liveTrackArrivalLabel(0, now))
        assertEquals("", liveTrackArrivalLabel(-1, now))
    }

    @Test
    fun unknown_eta_and_remaining_stay_unknown() {
        val s = liveTrackState(
            instruction(etaMinutes = 0, remainingMeters = -1), -1, 0L)
        assertEquals(-1f, s.progress, 0.001f)
        assertEquals(0, s.filledDots)
        assertEquals("", s.arrivalLabel)
        assertEquals(LiveTrackPhase.ON_THE_WAY, s.phase)
    }

    @Test
    fun trail_points_need_real_movement() {
        // First point always lands; standing still must not append jitter.
        assertTrue(isTrailWorthyPoint(null, null, 17.4140, 78.3330))
        assertFalse(isTrailWorthyPoint(17.4140, 78.3330, 17.4140, 78.3330))
        // ~11 m away: still jitter. ~111 m away: a real new trail point.
        assertFalse(isTrailWorthyPoint(17.4140, 78.3330, 17.4141, 78.3330))
        assertTrue(isTrailWorthyPoint(17.4140, 78.3330, 17.4150, 78.3330))
    }

    @Test
    fun haversine_matches_known_ground_distance() {
        // 0.001 deg of latitude is ~111 m anywhere.
        val d = haversineMeters(17.4140, 78.3330, 17.4150, 78.3330)
        assertTrue("expected ~111 m, got $d", d in 105.0..117.0)
        assertEquals(0.0, haversineMeters(17.4140, 78.3330, 17.4140, 78.3330), 0.001)
    }
}

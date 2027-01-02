package com.jupiterconnect

import com.jupiterconnect.travel.CoveredTrackFilter
import com.jupiterconnect.travel.PolylineCodec
import com.jupiterconnect.travel.TrackGeometry
import com.jupiterconnect.travel.TrackPoint
import com.jupiterconnect.travel.TravelTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoveredTrackFilterTest {
    private val centerLat = CoveredTrackFilter.HYDERABAD_LAT
    private val centerLng = CoveredTrackFilter.HYDERABAD_LNG
    private val cutoff = CoveredTrackFilter.cutoffMs()

    private fun track(
        id: String,
        mode: String,
        points: List<Pair<Double, Double>>,
        startedAt: Long = cutoff + 86_400_000L,
    ): TravelTrack {
        val geo = points.map { TrackPoint(it.first, it.second) }
        val bounds = TrackGeometry.bounds(geo)!!
        return TravelTrack(
            clientId = id,
            source = "timeline",
            mode = mode,
            startedAt = startedAt,
            endedAt = startedAt + 600_000L,
            distanceM = TrackGeometry.distanceM(geo),
            pointCount = geo.size,
            path = PolylineCodec.encode(points),
            minLat = bounds.minLat,
            minLng = bounds.minLng,
            maxLat = bounds.maxLat,
            maxLng = bounds.maxLng,
            roadMatched = true,
        )
    }

    @Test
    fun only_car_bike_and_metro_modes_are_allowed() {
        assertTrue(CoveredTrackFilter.isAllowedMode("MOTORCYCLING"))
        assertTrue(CoveredTrackFilter.isAllowedMode("IN_PASSENGER_VEHICLE"))
        assertTrue(CoveredTrackFilter.isAllowedMode("IN_SUBWAY"))
        assertTrue(CoveredTrackFilter.isAllowedMode("CYCLING"))
        assertFalse(CoveredTrackFilter.isAllowedMode("IN_BUS"))
        assertFalse(CoveredTrackFilter.isAllowedMode("IN_TRAIN"))
        assertFalse(CoveredTrackFilter.isAllowedMode("IN_RAIL_VEHICLE"))
        assertFalse(CoveredTrackFilter.isAllowedMode("WALKING"))
        assertFalse(CoveredTrackFilter.isAllowedMode("IN_VEHICLE"))
        assertFalse(CoveredTrackFilter.isAllowedMode("IN_ROAD_VEHICLE"))
        assertFalse(CoveredTrackFilter.isAllowedMode("UNKNOWN"))
    }

    @Test
    fun excludes_bus_train_walking_old_and_far_tracks() {
        val local = listOf(centerLat to centerLng, centerLat + 0.01 to centerLng + 0.01)
        val far = listOf(centerLat + 0.60 to centerLng, centerLat + 0.61 to centerLng)
        val tracks = listOf(
            track("car", "IN_PASSENGER_VEHICLE", local),
            track("bike", "MOTORCYCLING", local),
            track("metro", "IN_SUBWAY", local),
            track("bus", "IN_BUS", local),
            track("train", "IN_TRAIN", local),
            track("walk", "WALKING", local),
            track("out-of-town", "MOTORCYCLING", far),
            track("old", "IN_PASSENGER_VEHICLE", local,
                startedAt = cutoff - 86_400_000L),
        )

        val selection = CoveredTrackFilter.select(tracks, centerLat, centerLng, cutoff)
        assertEquals(3, selection.sourceCount)
        assertEquals(3, selection.tracks.size)
    }

    @Test
    fun clips_journeys_leaving_the_30km_region() {
        val points = listOf(
            centerLat to centerLng,
            centerLat + 0.20 to centerLng,
            centerLat + 0.60 to centerLng,
        )
        val selection = CoveredTrackFilter.select(
            listOf(track("long", "MOTORCYCLING", points)),
            centerLat, centerLng, cutoff,
        )
        assertEquals(1, selection.sourceCount)
        assertTrue(selection.tracks.isNotEmpty())
        val b = CoveredTrackFilter.regionBounds(centerLat, centerLng)
        for (t in selection.tracks) {
            assertTrue(t.maxLat <= b.maxLat + 0.0002)
            assertTrue(t.minLat >= b.minLat - 0.0002)
            assertTrue(t.maxLng <= b.maxLng + 0.0002)
            assertTrue(t.minLng >= b.minLng - 0.0002)
        }
    }

    @Test
    fun unmatched_timeline_chords_are_not_drawn_before_road_snapping() {
        val local = listOf(centerLat to centerLng, centerLat + 0.01 to centerLng + 0.01)
        val unmatched = track("pending", "MOTORCYCLING", local)
            .copy(roadMatched = false)
        val selection = CoveredTrackFilter.select(
            listOf(unmatched), centerLat, centerLng, cutoff)
        assertEquals(0, selection.tracks.size)
        assertEquals(0, selection.sourceCount)
        assertEquals(1, selection.pendingRoadMatch)
    }
}

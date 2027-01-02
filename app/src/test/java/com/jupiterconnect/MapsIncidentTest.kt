package com.jupiterconnect

import com.jupiterconnect.nav.NavParsing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapsIncidentTest {

    @Test
    fun extracts_speed_limit_breaker_and_congestion() {
        val lines = NavParsing.incidentLines(
            "Speed limit 50 km/h", "Speed breaker ahead", "Heavy congestion on NH44")
        assertTrue("SPEED LIMIT 50" in lines)
        assertTrue("SPEED BREAKER" in lines)
        assertTrue("HEAVY CONGESTION" in lines)
        lines.forEach { assertTrue(it.length <= 17) }
    }

    @Test
    fun extracts_road_incidents() {
        assertTrue("ACCIDENT AHEAD" in NavParsing.incidentLines("Accident reported ahead"))
        assertTrue("ROAD CLOSED" in NavParsing.incidentLines("Road closed near junction"))
        assertTrue("ROAD WORK" in NavParsing.incidentLines("Road work in progress"))
    }

    @Test
    fun normal_navigation_text_produces_no_incident_lines() {
        assertEquals(emptyList<String>(), NavParsing.incidentLines(
            "Turn left onto MG Road", "550 m", "6 hr 21 min · 307 km · 4:34 AM ETA"))
    }
}

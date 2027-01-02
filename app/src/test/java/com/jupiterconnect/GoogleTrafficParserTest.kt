package com.jupiterconnect.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleTrafficParserTest {
    @Test
    fun parsesDelayLengthAndHeavyTraffic() {
        val lines = GoogleTrafficParser.lines(
            "Heavy traffic: 8 min delay on Road No 36; 1.2 km of slow traffic",
        )
        assertTrue(lines.any { it == "+8 MIN" })
        assertTrue(lines.any { it == "TRAFFIC 1.2KM" })
        assertTrue(lines.any { it == "HEAVY TRAFFIC" })
    }

    @Test
    fun parsesMetreLength() {
        val lines = GoogleTrafficParser.lines("800 m of slow traffic ahead")
        assertEquals(listOf("SLOW TRAFFIC", "TRAFFIC 800M"), lines)
    }

    @Test
    fun ignoresNormalEtaLineWithoutTrafficContext() {
        val lines = GoogleTrafficParser.lines("6 hr 21 min · 307 km · Arrive 5:49 pm")
        assertTrue(lines.isEmpty())
    }
}

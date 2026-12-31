package com.jupiterconnect.traffic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CricketSelectionTest {
    private fun match(
        team1: String,
        team2: String,
        label: String,
        runs1: Int = 100,
        overs1: Int = 15,
    ) = TrafficClient.Cricket(
        team1 = team1,
        team2 = team2,
        runs1 = runs1,
        wickets1 = 2,
        overs1 = overs1,
        runs2 = 0,
        wickets2 = 0,
        overs2 = 0,
        state = 0,
        match = label,
    )

    @Test
    fun preservesFullCountryNameLabel() {
        val c = match("IND", "RSA", "India vs South Africa, 2nd T20I")
        assertEquals("India vs South Africa, 2nd T20I", CricketSelection.displayLabel(c))
    }

    @Test
    fun seniorInternationalWinsOverAWomenAndU19() {
        val senior = match("IND", "RSA", "India vs South Africa, 2nd T20I", runs1 = 180, overs1 = 18)
        val women = match("INDW", "ENGW", "India Women vs England Women", runs1 = 120, overs1 = 16)
        val indiaA = match("INDA", "ENGA", "India A vs England A", runs1 = 90, overs1 = 12)
        val u19 = match("IND19", "AUS19", "India U19 vs Australia U19", runs1 = 70, overs1 = 10)

        val picked = CricketSelection.pick(listOf(women, indiaA, u19, senior))
        assertEquals(senior.match, picked?.match)
        assertTrue(CricketSelection.isSeniorIndia(senior.match))
        assertTrue(!CricketSelection.isSeniorIndia(women.match))
        assertTrue(!CricketSelection.isSeniorIndia(u19.match))
    }
}

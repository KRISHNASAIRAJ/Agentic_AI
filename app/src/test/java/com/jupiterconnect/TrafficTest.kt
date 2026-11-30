package com.jupiterconnect

import com.jupiterconnect.protocol.buildScreenSwitch
import com.jupiterconnect.traffic.Cities
import com.jupiterconnect.traffic.TrafficClient
import com.jupiterconnect.traffic.TrafficScreen
import com.jupiterconnect.traffic.buildCricketFrame
import com.jupiterconnect.traffic.buildMarketFrame
import com.jupiterconnect.traffic.buildNewsFrame
import com.jupiterconnect.traffic.buildWeatherFrameWithCode
import com.jupiterconnect.traffic.teamByte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficTest {

    private fun u(b: ByteArray, i: Int) = b[i].toInt() and 0xFF

    @Test
    fun screen_switch_frame_matches_apk_traffic_sequence() {
        // createTrafficSequenceCustomFrame: 5B 4C 00 <id> 00*15 FF
        val f = buildScreenSwitch(TrafficScreen.WEATHER)
        assertEquals(20, f.size)
        assertEquals(0x5B, u(f, 0)); assertEquals(0x4C, u(f, 1))
        assertEquals(0x00, u(f, 2)); assertEquals(0x78, u(f, 3))
        assertEquals(0xFF, u(f, 19))
        assertEquals(121, u(buildScreenSwitch(TrafficScreen.CRICKET), 3))
        assertEquals(128, u(buildScreenSwitch(TrafficScreen.MARKET), 3))
    }

    @Test
    fun weather_frame_layout() {
        val f = buildWeatherFrameWithCode(95, 31, "THUNDER", 42, 60)
        assertEquals(20, f.size)
        assertEquals(0x5B, u(f, 0)); assertEquals(0x5D, u(f, 1))
        assertEquals(3, u(f, 2))            // icon: thunderstorm
        assertEquals(0, u(f, 3)); assertEquals(42, u(f, 4)) // AQI big-endian u16
        assertEquals(60, u(f, 5))           // rain probability
        assertEquals(0xFF, u(f, 19))
        assertEquals("31 C THUNDER", String(f, 6, 13, Charsets.US_ASCII).trim())
    }

    @Test
    fun cricket_frame_layout() {
        val f = buildCricketFrame("IND", "AUS", 185, 4, 20, 142, 6, 18)
        assertEquals(20, f.size)
        assertEquals(0x5B, u(f, 0)); assertEquals(0x81, u(f, 1))
        assertEquals(1, u(f, 3))  // IND
        assertEquals(2, u(f, 4))  // AUS
        assertEquals(0, u(f, 7)); assertEquals(185, u(f, 8)) // runs big-endian
        assertEquals(4, u(f, 9))
        assertEquals(0, u(f, 11)); assertEquals(142, u(f, 12))
        assertEquals(6, u(f, 13))
        assertEquals(0xFF, u(f, 19))
    }

    @Test
    fun market_frame_uses_football_scoreboard() {
        val f = buildMarketFrame(0.42, -0.31)
        assertEquals(20, f.size)
        assertEquals(0x5B, u(f, 0)); assertEquals(0x91, u(f, 1))
        assertEquals(4, u(f, 2))   // +0.42% x10
        assertEquals(-3, f[3].toInt()) // -0.31% x10 (signed byte)
        assertEquals("NIFTY", String(f, 8, 5, Charsets.US_ASCII))
        assertEquals("SENSE", String(f, 13, 5, Charsets.US_ASCII))
        assertEquals(0xFF, u(f, 19))
    }

    @Test
    fun only_hyderabad_is_kept_as_fallback_city() {
        assertEquals(1, Cities.list.size)
        assertEquals("Hyderabad", Cities.list[0].name)
        assertEquals(17.3850, Cities.HYDERABAD.lat, 0.0001)
        assertEquals(78.4867, Cities.HYDERABAD.lon, 0.0001)
        assertEquals(Cities.HYDERABAD, Cities.byName("Nowhere"))
        assertEquals(Cities.HYDERABAD, Cities.byName(null))
    }

    @Test
    fun cricket_header_finds_every_live_india_side() {
        // Senior tour, women's A series, a domestic game and a scheduled match.
        val header = """
            {"sports":[{"leagues":[
              {"id":"24469","events":[{"id":"1539443","name":"New Zealand v India","status":"in"}]},
              {"id":"24901","events":[{"id":"1564396","name":"India A Women v England A Women","status":"in"}]},
              {"id":"8661","events":[{"id":"1","name":"Rajasthan v Punjab","status":"in"}]},
              {"id":"123","events":[{"id":"2","name":"India v Australia","status":"pre"}]}
            ]}]}
        """.trimIndent()
        assertEquals(
            listOf("24469" to "1539443", "24901" to "1564396"),
            TrafficClient.cricketCandidates(header),
        )
    }

    @Test
    fun cricket_scoreboard_reads_the_current_innings() {
        val board = """
            {"events":[{"id":"1539443","competitions":[{"competitors":[
              {"team":{"displayName":"New Zealand","abbreviation":"NZ"},"linescores":[
                {"runs":356,"wickets":10,"overs":116.3,"isCurrent":0},
                {"runs":307,"wickets":5,"overs":75.0,"isCurrent":1}]},
              {"team":{"displayName":"India","abbreviation":"IND"},"linescores":[
                {"runs":246,"wickets":10,"overs":86.1,"isCurrent":0},
                {"runs":103,"wickets":1,"overs":45.1,"isCurrent":1}]}
            ]}]}]}
        """.trimIndent()
        val c = TrafficClient.cricketFromScoreboard(board, "1539443")!!
        assertEquals("NZ", c.team1)
        assertEquals("IND", c.team2)
        assertEquals(307, c.runs1)
        assertEquals(5, c.wickets1)
        assertEquals(75, c.overs1)
        assertEquals(103, c.runs2)
        assertEquals(1, c.wickets2)
        assertEquals(45, c.overs2)
        assertTrue(c.live)
        assertNull(TrafficClient.cricketFromScoreboard(board, "other"))
    }

    @Test
    fun india_a_and_women_map_to_the_india_team_byte() {
        assertEquals(1, teamByte("IN-AW"))
        assertEquals(1, teamByte("India A Women"))
        assertEquals(1, teamByte("IN-U19"))
    }

    @Test
    fun news_frame_is_78_bytes_with_75_byte_headline() {
        val f = buildNewsFrame("RBI keeps repo rate unchanged")
        assertEquals(78, f.size)
        assertEquals(0x5B, u(f, 0)); assertEquals(0x96, u(f, 1))
        assertEquals(0xFF, u(f, 77))
        assertEquals("RBI keeps repo rate unchanged",
            String(f, 2, 29, Charsets.US_ASCII).trim())
    }
}

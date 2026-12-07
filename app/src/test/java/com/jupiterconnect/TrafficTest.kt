package com.jupiterconnect

import com.jupiterconnect.protocol.buildScreenSwitch
import com.jupiterconnect.traffic.Cities
import com.jupiterconnect.traffic.LocationEvidence
import com.jupiterconnect.traffic.WeatherLocationPicker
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
        val f = buildWeatherFrameWithCode(95, "THUNDER", 42, 60)
        assertEquals(20, f.size)
        assertEquals(0x5B, u(f, 0)); assertEquals(0x5D, u(f, 1))
        assertEquals(3, u(f, 2))            // icon: thunderstorm
        assertEquals(0, u(f, 3)); assertEquals(42, u(f, 4)) // AQI big-endian u16
        assertEquals(60, u(f, 5))           // rain probability
        assertEquals(0xFF, u(f, 19))
        assertEquals("THUNDER", String(f, 6, 13, Charsets.US_ASCII).trim())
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

    private fun ev(lat: Double, lon: Double, t: Long, acc: Float, src: String) =
        LocationEvidence(lat, lon, t, acc, src)

    private val parkedEv = LocationEvidence(17.3850, 78.4867, 0L, 0f, "parked")
    private val fallbackEv = LocationEvidence(17.3850, 78.4867, 0L, 0f, "city")

    @Test
    fun weather_location_newest_fix_wins_over_frozen_live_stream() {
        // Live stream froze at ride start (t=0); Maps' passive cache kept
        // moving (t=10min). Weather must follow the newest fix, not the
        // still-"fresh-enough" live one.
        val picked = WeatherLocationPicker.pick(
            listOf(
                ev(17.40, 78.50, 0L, 20f, "live"),
                ev(17.55, 78.65, 600_000L, 60f, "passive"),
            ),
            parkedEv, fallbackEv,
        )
        assertEquals("passive", picked.source)
        assertEquals(17.55, picked.lat, 0.0001)
    }

    @Test
    fun weather_location_blurry_now_beats_sharp_14_minutes_ago() {
        val picked = WeatherLocationPicker.pick(
            listOf(
                ev(17.40, 78.50, 0L, 15f, "gps"),
                ev(17.55, 78.65, 840_000L, 400f, "network"),
            ),
            parkedEv, fallbackEv,
        )
        assertEquals("network", picked.source)
    }

    @Test
    fun weather_location_stale_fix_still_beats_parked_spot() {
        val picked = WeatherLocationPicker.pick(
            listOf(ev(17.45, 78.55, 100_000L, 25f, "live")),
            parkedEv, fallbackEv,
        )
        assertEquals("live", picked.source)
    }

    @Test
    fun weather_location_accuracy_only_breaks_near_ties() {
        // Two fixes 5 s apart: the sharper one wins even though it is older.
        val picked = WeatherLocationPicker.pick(
            listOf(
                ev(17.40, 78.50, 605_000L, 300f, "network"),
                ev(17.41, 78.51, 600_000L, 30f, "gps"),
            ),
            parkedEv, fallbackEv,
        )
        assertEquals("gps", picked.source)
    }

    @Test
    fun weather_location_no_timed_fix_falls_back_to_parked_then_city() {
        assertEquals(
            "parked",
            WeatherLocationPicker.pick(
                listOf(ev(0.0, 0.0, 0L, 0f, "live")), parkedEv, fallbackEv,
            ).source,
        )
        assertEquals(
            "city",
            WeatherLocationPicker.pick(emptyList(), null, fallbackEv).source,
        )
    }

    @Test
    fun weather_location_absurd_accuracy_only_used_as_last_resort() {
        val picked = WeatherLocationPicker.pick(
            listOf(
                ev(17.40, 78.50, 600_000L, 5000f, "network"),
                ev(17.41, 78.51, 590_000L, 40f, "gps"),
            ),
            parkedEv, fallbackEv,
        )
        assertEquals("gps", picked.source)
        // But a lone absurd-accuracy fix still beats the generic fallback.
        val lone = WeatherLocationPicker.pick(
            listOf(ev(17.40, 78.50, 600_000L, 5000f, "network")),
            parkedEv, fallbackEv,
        )
        assertEquals("network", lone.source)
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

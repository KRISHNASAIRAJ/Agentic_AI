package com.jupiterconnect

import com.jupiterconnect.nav.NavInstruction
import com.jupiterconnect.nav.NavParsing
import com.jupiterconnect.nav.RoundaboutAlternator
import com.jupiterconnect.profile.ClusterImageTransfer
import com.jupiterconnect.session.ColdStartTracker
import com.jupiterconnect.session.FuelFill
import com.jupiterconnect.session.RideAnalytics
import com.jupiterconnect.session.RideStore
import com.jupiterconnect.session.SpeedFusion
import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.WarmupPhase
import com.jupiterconnect.traffic.ClusterPlace
import com.jupiterconnect.protocol.buildCallerFrame
import com.jupiterconnect.protocol.buildCallerPackets
import com.jupiterconnect.protocol.buildMessageFrame
import com.jupiterconnect.protocol.buildMessageRow
import com.jupiterconnect.protocol.buildKeepalive
import com.jupiterconnect.protocol.buildLocationFrame
import com.jupiterconnect.protocol.buildNavControl
import com.jupiterconnect.protocol.buildNavText
import com.jupiterconnect.protocol.buildSocialCounts
import com.jupiterconnect.protocol.decodeFrame
import com.jupiterconnect.protocol.sanitize
import com.jupiterconnect.protocol.Telemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test
    fun caller_frames_use_sub_ids_and_do_not_touch_navigation_row() {
        val packets = buildCallerPackets("9876543210", "91", "Mom")
        assertEquals(3, packets.size)
        // Stock order: national number (1), country code (3), contact name (2).
        assertEquals(listOf(1, 3, 2), packets.map { it[2].toInt() and 0xFF })
        packets.forEach {
            assertEquals(21, it.size)
            assertEquals(0x5B, it[0].toInt() and 0xFF)
            assertEquals(0x43, it[1].toInt() and 0xFF)
            assertEquals(0xFF, it[20].toInt() and 0xFF)
        }
        assertEquals("9876543210", String(packets[0], 3, 10, Charsets.US_ASCII))
        assertEquals("Mom", String(packets[2], 3, 3, Charsets.US_ASCII))

        // VoIP callers have no phone number: the name fills both slots.
        val voip = buildCallerPackets("Mom", contactName = "Mom")
        assertEquals(2, voip.size)
        assertEquals(listOf(1, 2), voip.map { it[2].toInt() and 0xFF })
    }

    @Test
    fun message_row_uses_the_jupiter_text_channel() {
        val row = buildMessageRow("Mom: Hello")
        val sms = buildMessageFrame("Mom: Hello")
        val nav = buildNavText("Turn left")
        assertEquals(0x4C, row[1].toInt() and 0xFF)
        assertEquals(0x53, sms[1].toInt() and 0xFF)
        assertEquals(0x4F, nav[1].toInt() and 0xFF)
        assertEquals(0xFF, row[19].toInt() and 0xFF)
        assertEquals(0x63, buildMessageRow("Mom: Hello", row2 = true)[1].toInt() and 0xFF)
    }

    @Test
    fun place_row_never_sends_coordinates_to_the_cluster() {
        val bad = buildLocationFrame("Near 17.43159, 78.48670")
        assertEquals(0x5C, bad[1].toInt() and 0xFF)
        // Coordinate-like input is dropped so the dash cannot render
        // "Near 17 43159 78"; an empty row clears any stale text.
        assertTrue((2..18).all { bad[it] == 0.toByte() })

        val good = buildLocationFrame("Hyderabad")
        assertEquals("Hyderabad", String(good, 2, 9, Charsets.US_ASCII))

        // Maps plus codes must never reach the dash either.
        val code = buildLocationFrame("Q8CJP8+X6")
        assertTrue((2..18).all { code[it] == 0.toByte() })
        assertTrue(com.jupiterconnect.protocol.isPlusCodeText("Q8CJP8+X6"))
        assertTrue(com.jupiterconnect.protocol.isPlusCodeText("Q8CJP8"))
        assertTrue(!com.jupiterconnect.protocol.isPlusCodeText("Gachibowli"))
        assertTrue(!com.jupiterconnect.protocol.isPlusCodeText("Srinagar"))
    }

    @Test
    fun place_label_prefers_a_readable_place_and_falls_back_to_the_city() {
        assertEquals("Gachibowli", ClusterPlace.label(" Gachibowli ", "Hyderabad"))
        assertEquals("Hyderabad", ClusterPlace.label(null, "Hyderabad"))
        // A geocoder returning raw coordinates is treated as no place at all.
        assertEquals("Hyderabad", ClusterPlace.label("17.43159, 78.48670", "Hyderabad"))
        // A geocoder feature name that is a Maps plus code falls back too.
        assertEquals("Hyderabad", ClusterPlace.label("Q8CJP8+X6", "Hyderabad"))
        // Digit-heavy names (plot/house numbers) must fall back here too:
        // buildLocationFrame blanks them, so accepting one left the
        // weather place row empty ("sometimes no location name").
        assertEquals("Hyderabad", ClusterPlace.label("Plot 1234 Enclave", "Hyderabad"))
        assertEquals("", ClusterPlace.label(null, null))
    }

    @Test
    fun keepalive_carries_the_missed_call_counter() {
        val b = buildKeepalive(missedCalls = 7)
        assertEquals(7, b[10].toInt() and 0xFF)
        assertEquals(0, buildKeepalive()[10].toInt() and 0xFF)
        // TVS Connect caps the call-log-derived value at 99.
        assertEquals(99, buildKeepalive(missedCalls = 200)[10].toInt() and 0xFF)
    }

    @Test
    fun keepalive_stores_the_overspeed_limit_on_the_cluster() {
        // TVS Connect writes the saved threshold in byte 3, so the dash keeps
        // the alert with the phone disconnected. 0 = no alert stored.
        assertEquals(0, buildKeepalive()[3].toInt() and 0xFF)
        assertEquals(61, buildKeepalive(overspeedLimitKm = 61)[3].toInt() and 0xFF)
        assertEquals(80, buildKeepalive(overspeedLimitKm = 200)[3].toInt() and 0xFF)
    }

    @Test
    fun jupiter_caller_uses_single_20_byte_frame() {
        // TVS Connect 8.14.3 writeJupiterCallerInformationToCluster: one 20-byte
        // 5B 43 frame, text at byte 2, no sub-id. The 1/3/2 sequence is legacy.
        val f = buildCallerFrame("Mom")
        assertEquals(20, f.size)
        assertEquals(0x5B, f[0].toInt() and 0xFF)
        assertEquals(0x43, f[1].toInt() and 0xFF)
        assertEquals("Mom", String(f, 2, 3, Charsets.US_ASCII))
        assertEquals(0xFF, f[19].toInt() and 0xFF)
    }

    @Test
    fun social_counts_use_apk_bit_widths() {
        // 0x5B 0x9C: WhatsApp low 5 bits (<=31), Facebook low 4 bits (<=15),
        // Instagram raw. Confirmed from the decompiled Play Store APK.
        val b = buildSocialCounts(200, 200, 200)
        assertEquals(20, b.size)
        assertEquals(0x5B, b[0].toInt() and 0xFF)
        assertEquals(0x9C, b[1].toInt() and 0xFF)
        assertEquals(31, b[2].toInt() and 0xFF)
        assertEquals(15, b[3].toInt() and 0xFF)
        assertEquals(200, b[4].toInt() and 0xFF)
        assertEquals(0xFF, b[19].toInt() and 0xFF)
    }

    @Test
    fun social_frame_byte10_carries_carbon() {
        // U566 layout: byte 10 is the latched carbon figure for the dash's
        // Carbon Emission card (device-verified: byte 100 shows "100g").
        assertEquals(0, buildSocialCounts(1, 2, 3)[10].toInt() and 0xFF)
        assertEquals(25, buildSocialCounts(1, 2, 3, carbonByte = 25)[10].toInt() and 0xFF)
        assertEquals(255, buildSocialCounts(1, 2, 3, carbonByte = 999)[10].toInt() and 0xFF)
    }

    @Test
    fun keepalive_carries_ambient_temperature() {
        // The cluster's own temperature readout reads byte 4 as temp + 40.
        assertEquals(64, buildKeepalive(ambientTempC = 24)[4].toInt() and 0xFF)
        assertEquals(40, buildKeepalive()[4].toInt() and 0xFF) // unknown -> 0 C
        assertEquals(70, buildKeepalive(ambientTempC = 30)[4].toInt() and 0xFF)
    }

    @Test
    fun keepalive_has_no_checksum_and_12_hour_clock() {
        val b = buildKeepalive()
        assertEquals(20, b.size)
        assertEquals(0x5B, b[0].toInt() and 0xFF)
        assertEquals(0x4A, b[1].toInt() and 0xFF)
        // Byte 18 is ZERO, not a checksum — the mobile-data frame has none.
        assertEquals(0, b[18].toInt() and 0xFF)
        assertEquals(0xFF, b[19].toInt() and 0xFF)
        // 12-hour clock, 1..12; AM/PM flag in byte 9.
        val hour = b[6].toInt() and 0xFF
        assertTrue("hour must be 1..12", hour in 1..12)
        assertTrue("AM/PM must be 0 or 1", (b[9].toInt() and 0xFF) in 0..1)
    }

    @Test
    fun navigation_frames_have_expected_shape() {
        val control = buildNavControl(550, 12, 8400, NavInstruction.RIGHT)
        assertEquals(20, control.size)
        assertEquals(0x5A, control[0].toInt() and 0xFF)
        assertEquals(0x4E, control[1].toInt() and 0xFF)
        assertEquals(550, (control[2].toInt() and 0xFF) shl 8 or (control[3].toInt() and 0xFF))
        assertEquals(NavInstruction.RIGHT, control[9].toInt() and 0xFF)
        assertEquals(0xFF, control[19].toInt() and 0xFF)

        val text = buildNavText("Turn right onto NH44")
        assertEquals(20, text.size)
        assertEquals(0x5B, text[0].toInt() and 0xFF)
        assertEquals(0x4F, text[1].toInt() and 0xFF)
        assertEquals(0xFF, text[19].toInt() and 0xFF)
    }

    @Test
    fun navigation_eta_is_hour_and_minute_bytes() {
        // Below an hour the split bytes match the old big-endian minutes.
        val underHour = buildNavControl(550, 12, 8400, NavInstruction.RIGHT)
        assertEquals(0, underHour[4].toInt() and 0xFF)
        assertEquals(12, underHour[5].toInt() and 0xFF)
        // 378 minutes must reach the cluster as 6h 18m, not raw "378".
        val long = buildNavControl(550, 378, 8400, NavInstruction.RIGHT)
        assertEquals(6, long[4].toInt() and 0xFF)
        assertEquals(18, long[5].toInt() and 0xFF)
        val exactHour = buildNavControl(550, 60, 8400, NavInstruction.RIGHT)
        assertEquals(1, exactHour[4].toInt() and 0xFF)
        assertEquals(0, exactHour[5].toInt() and 0xFF)
    }

    @Test
    fun eta_display_formats_hours_and_minutes() {
        assertEquals("45 min", NavParsing.formatEtaMinutes(45))
        assertEquals("1h", NavParsing.formatEtaMinutes(60))
        assertEquals("1h 1m", NavParsing.formatEtaMinutes(61))
        assertEquals("6h 18m", NavParsing.formatEtaMinutes(378))
        assertEquals("45 minutes", NavParsing.formatEtaSpoken(45))
        assertEquals("1 minute", NavParsing.formatEtaSpoken(1))
        assertEquals("1 hour", NavParsing.formatEtaSpoken(60))
        assertEquals("1 hour 1 minute", NavParsing.formatEtaSpoken(61))
        assertEquals("6 hours 18 minutes", NavParsing.formatEtaSpoken(378))
        assertEquals("4 hours 30 minutes", NavParsing.formatEtaSpoken(270))
    }

    @Test
    fun cluster_text_is_ascii_and_capped_at_17() {
        // Punctuation becomes a space, never a stray "X" in the message.
        val cleaned = sanitize("NH-44 தென்")
        assertFalse(cleaned.contains('X'))
        assertTrue(cleaned.startsWith("NH 44"))
        assertEquals(17, sanitize("ABCDEFGHIJKLMNOPQRSTUVWXYZ").length)
    }

    @Test
    fun telemetry_decodes_big_endian_offsets() {
        val speed = "5A 10 2A 00 D6 C8 04 00 00 00 12 40 20 00 00 3B F0 0D FA 00 FF"
            .split(" ").map { it.toInt(16).toByte() }.toByteArray()
        val decoded = decodeFrame(speed, Telemetry())!!
        assertEquals(42, decoded.speedKmh)
        assertEquals(5498.4, decoded.odometerKm, 0.01)
        // Fuel level nibble 4 -> 3 displayed segments (TVS mapping).
        assertEquals(3, decoded.fuelBars)
        assertEquals(3578, decoded.rpm) // 0x0DFA
        assertEquals(1534.4, decoded.tripMeterKm, 0.01) // 0x003BF0 / 10
        assertEquals(true, decoded.ignitionOn) // 0x80 = vehicle OFF, not on

        val engine = "5A 18 00 00 00 00 5F 4B 4B 00 00 7E 00 00 00 00 00 00 00 FF"
            .split(" ").map { it.toInt(16).toByte() }.toByteArray()
        val withTemp = decodeFrame(engine, decoded)!!
        assertEquals(12.6, withTemp.batteryVoltage, 0.01)
        assertTrue(withTemp.intakeTempC > 0)
        assertEquals(95, withTemp.barometricPressureRaw) // 0x5F
    }

    @Test
    fun simulator_golden_vectors_decode_identically() {
        // These exact frames are generated by simulator/tvs_protocol.py.
        // If a decode offset changes, both this test and the simulator must be
        // updated together, so the Windows tool stays a trustworthy oracle.
        fun frame(hex: String) = hex.split(" ").map { it.toInt(16).toByte() }.toByteArray()

        val speed = decodeFrame(
            frame("5A 10 2A 00 D6 C8 04 0C 01 44 12 20 40 37 00 3B F0 0D FA FF"),
            Telemetry())!!
        assertEquals(42, speed.speedKmh)
        assertEquals(5498.4, speed.odometerKm, 0.01)
        assertEquals(3, speed.fuelBars) // fuel level 4 -> 3 segments
        assertEquals(3578, speed.rpm)
        assertEquals(12, speed.averageSpeedKmh)
        assertEquals(true, speed.powerMode)
        assertEquals(2, speed.backlightMode) // high nibble of byte 11
        assertEquals(68, speed.clusterTopSpeedKmh)
        assertEquals(1534.4, speed.tripMeterKm, 0.01)
        assertEquals(true, speed.ignitionOn) // simulator encodes ignition on as 0x40

        val engine = decodeFrame(
            frame("5A 18 1E 00 00 00 5E 4B 74 00 00 7E 00 00 00 00 00 00 00 FF"),
            speed)!!
        assertEquals(35, engine.intakeTempC)
        assertEquals(76, engine.engineTempC)
        assertEquals(12.6, engine.batteryVoltage, 0.01)
        assertEquals(30, engine.engineLoad)
        assertEquals(94, engine.barometricPressureRaw)

        val economy = decodeFrame(
            frame("5A 19 00 00 00 00 00 00 3C 30 00 00 00 00 00 00 00 00 00 FF"),
            engine)!!
        assertEquals(60, economy.averageFuelEconomy)
        assertEquals(48, economy.instantEconomy)

        val service = decodeFrame(
            frame("5A 11 00 00 01 00 00 07 00 A3 04 00 00 00 00 00 01 00 00 FF"),
            economy)!!
        assertEquals(true, service.serviceDue)
        assertEquals(7, service.softwareVersion)
        assertEquals(163, service.vehicleModel)
        assertEquals(1, service.clusterTheme)
        assertEquals(true, service.milOn)
    }

    @Test
    fun parses_maps_notifications() {
        val google = NavParsing.parse("550 m", "Turn right onto NH 44", "", "")
        assertEquals(550, google.distanceMeters)
        assertEquals(NavInstruction.RIGHT, google.pictogram)

        val km = NavParsing.parse("1.2 km", "Turn left", "", "")
        assertEquals(1200, km.distanceMeters)
        assertEquals(NavInstruction.LEFT, km.pictogram)

        val tvs = NavParsing.parse("Turn left", "2.32 km • 3 min • 11:40 AM ETA", "", "")
        assertEquals(3, tvs.etaMinutes)
        assertEquals(NavInstruction.LEFT, tvs.pictogram)

        // Google Maps 2026: distance is prefixed to the title with a dot.
        val modern = NavParsing.parse(
            "120 m · Turn right after Sri Devi Medical", "", "", "Arrive 5:58 pm")
        assertEquals(120, modern.distanceMeters)
        assertEquals(NavInstruction.RIGHT, modern.pictogram)
        assertTrue("maneuver must not start with the distance",
            !modern.maneuver.trimStart().startsWith("120"))

        // Mappls / MapmyIndia: maneuver in the title, distance + ETA in TEXT.
        val mappls = NavParsing.parse("Turn left", "2.32 km • 3 min • 11:40 AM ETA", "", "")
        assertEquals(2320, mappls.distanceMeters)
        assertEquals(3, mappls.etaMinutes)
        assertEquals(NavInstruction.LEFT, mappls.pictogram)

        val mapplsHead = NavParsing.parse("Head towards MG Road", "1.5 km • 4 min", "", "")
        assertEquals(1500, mapplsHead.distanceMeters)
        assertEquals(4, mapplsHead.etaMinutes)
        assertEquals(NavInstruction.STRAIGHT, mapplsHead.pictogram)

        // Distance prefix must be stripped so the cluster never shows "15 m X ...".
        val prefixed = NavParsing.parse("15 m · Turn left", "", "", "")
        assertEquals("Turn left", prefixed.maneuver)

        // Mappls trip total: "15.5 km • 27 min • 11:11 pm ETA" -> 15500 m.
        assertEquals(15500, NavParsing.findTripDistance("5 m", "15.5 km • 27 min • 11:11 pm ETA"))

        // The exact Mappls notification from the frame log: no maneuver word,
        // distance in title, trip total + ETA in text. All three must parse.
        val mapplsReal = NavParsing.parse("5 m", "15.5 km • 27 min • 11:11 pm ETA", "", "")
        assertEquals(5, mapplsReal.distanceMeters)
        assertEquals(27, mapplsReal.etaMinutes)
        // This metrics-only post has no maneuver word, so parsed fresh it would
        // render a straight arrow and a "5 m" text row. The listener reuses the
        // last real turn instead - that is what stops the cluster blinking.
        assertEquals("5 m", mapplsReal.maneuver)
        assertEquals(NavInstruction.STRAIGHT, mapplsReal.pictogram)
    }

    @Test
    fun roundabout_instruction_leads_with_the_exit_number() {
        // Google's wording, exit in the title: the first 17-byte window must
        // already say which exit to take, with the road name after it.
        val title = "At the roundabout, take the 2nd exit onto MG Road"
        assertEquals(2, NavParsing.roundaboutExit(title))
        val second = NavParsing.parse(title, "", "", "")
        assertEquals(NavInstruction.ROUNDABOUT, second.pictogram)
        assertEquals("EXIT 2 - MG Road", second.maneuver)

        // First and third exits get their own roundabout arrows instead of
        // the straight one every roundabout used to show.
        val first = NavParsing.parse("At the roundabout, take the 1st exit onto A St", "", "", "")
        assertEquals(com.jupiterconnect.nav.Pictograms.ROUNDABOUT_SLIGHT_LEFT, first.pictogram)
        val third = NavParsing.parse("At the roundabout, take the 3rd exit onto B St", "", "", "")
        assertEquals(com.jupiterconnect.nav.Pictograms.ROUNDABOUT_RIGHT, third.pictogram)

        // Exit only in the text field, road name beside it.
        val inText = NavParsing.parse("Roundabout", "Take the 2nd exit onto Ring Rd", "", "")
        assertEquals("EXIT 2 - Ring Rd", inText.maneuver)

        // Ordinal words, no road name anywhere.
        assertEquals(2, NavParsing.roundaboutExit("Take the second exit"))
        val word = NavParsing.parse("Take the second exit", "", "", "")
        assertEquals(2, NavParsing.roundaboutExit("Take the second exit"))
        assertEquals("EXIT 2", word.maneuver)

        // A highway exit is not a roundabout - leave the instruction alone.
        assertEquals(-1, NavParsing.roundaboutExit("Take exit 2 towards Airport"))
        // A roundabout without an exit number keeps its usual line and icon.
        val plain = NavParsing.parse("At the roundabout", "", "", "")
        assertEquals(NavInstruction.ROUNDABOUT, plain.pictogram)
        assertEquals("At the roundabout", plain.maneuver)
    }

    @Test
    fun roundabout_exit_line_always_shows_the_exit_number() {
        val alt = RoundaboutAlternator()
        val exit = "EXIT 2 - MG Road"
        // Swaps between the exit line and "AT ROUNDABOUT 2" every 2.5 s, but
        // BOTH phases carry the exit number so it is never hidden.
        assertEquals(exit, alt.shownLine(exit, 0L))
        assertEquals(exit, alt.shownLine(exit, 1_500L))
        assertEquals("AT ROUNDABOUT 2", alt.shownLine(exit, 2_600L))
        assertEquals("AT ROUNDABOUT 2", alt.shownLine(exit, 4_000L))
        assertEquals(exit, alt.shownLine(exit, 5_200L))
        assertEquals("Turn left onto Ring Rd", alt.shownLine("Turn left onto Ring Rd", 5_500L))
        assertEquals("EXIT 3", alt.shownLine("EXIT 3", 10_000L))
        assertEquals("AT ROUNDABOUT 3", alt.shownLine("EXIT 3", 12_600L))
        assertTrue(RoundaboutAlternator.isExitLine("EXIT 12"))
        assertTrue(!RoundaboutAlternator.isExitLine("EXIT"))
        assertTrue(!RoundaboutAlternator.isExitLine("Take exit 2"))
    }

    @Test
    fun roundabout_exit_split_across_notification_fields_is_found() {
        // Maps sometimes puts "Roundabout" in the title and "Take exit 2"
        // in the text/bigText field.
        assertEquals(2, NavParsing.roundaboutExit("Roundabout", "Take exit 2", "", ""))
        val parsed = NavParsing.parse("Roundabout", "Take exit 2 onto Ring Rd", "", "")
        assertEquals("EXIT 2 - Ring Rd", parsed.maneuver)
        // Highway exits still do not count as roundabouts.
        assertEquals(-1, NavParsing.roundaboutExit("Merge", "Take exit 2 towards Airport", "", ""))
    }

    @Test
    fun photo_transfer_completes_after_the_last_chunk() {
        // 400 bytes -> 173 + 173 + 54 = 3 wire chunks.
        val bytes = ByteArray(400) { (it % 251).toByte() }
        assertTrue(ClusterImageTransfer.loadBytes(bytes))
        assertEquals(3, ClusterImageTransfer.frameCount)

        fun request(frame: Int) = ByteArray(7).apply {
            this[0] = 0x5A
            this[1] = 0x54
            this[2] = 4 // rider profile picNo
            this[5] = (frame ushr 8).toByte()
            this[6] = frame.toByte()
        }

        // Ordinary chunks are served alone.
        val first = ClusterImageTransfer.onRequest(request(0))
        assertEquals(1, first.size)
        assertEquals(0x55, first[0][1].toInt() and 0xFF)

        // The last chunk is followed by the state=3 completion frame - the
        // cluster never shows the image without it.
        val last = ClusterImageTransfer.onRequest(request(2))
        assertEquals(2, last.size)
        val done = last.last()
        assertEquals(0x53, done[1].toInt() and 0xFF)
        assertEquals(3, done[7].toInt())
        assertEquals(3, ((done[5].toInt() and 0xFF) shl 8) or (done[6].toInt() and 0xFF))

        // A repeated / past-the-end request still commits the transfer.
        assertEquals(1, ClusterImageTransfer.onRequest(request(9)).size)
        // Requests for another picture are ignored.
        assertTrue(ClusterImageTransfer.onRequest(request(0).apply { this[2] = 5 }).isEmpty())
    }

    @Test
    fun google_maps_remaining_distance_from_metrics_line() {
        // Measured Google Maps shape: subText = duration · remaining · ETA clock.
        // (subText, bigText, text order - the title's turn distance is never passed.)
        assertEquals(307_000, NavParsing.findGoogleRemaining(
            "6 hr 21 min · 307 km · 4:34 AM ETA", "", "Example Road"))
        // Clock-only context still counts with a km figure beside it.
        assertEquals(12_400, NavParsing.findGoogleRemaining(
            "12.4 km · Arrive 5:58 pm", "", ""))
        // Near destination the metrics move into TEXT, distance in metres.
        assertEquals(450, NavParsing.findGoogleRemaining(
            "Arrive 5:49 pm", "", "Drive 1 min (450 m) to Perambra"))
        // Explicit phrases, miles, bare trip km in sub/big text.
        assertEquals(3_200, NavParsing.findGoogleRemaining("3.2 km remaining"))
        assertEquals(8_000, NavParsing.findGoogleRemaining("home is 8 km away"))
        assertEquals(4_023, NavParsing.findGoogleRemaining("2.5 mi · 10 min · 6:10 PM ETA"))
        assertEquals(15_500, NavParsing.findGoogleRemaining("15.5 km"))
        // Turn shapes alone are never remaining.
        assertEquals(-1, NavParsing.findGoogleRemaining(
            "Turn right onto NH 44", "", "Example Road"))
        assertEquals(-1, NavParsing.findGoogleRemaining(
            "120 m · Turn right after Sri Devi Medical"))
        // Clock only, no distance anywhere.
        assertEquals(-1, NavParsing.findGoogleRemaining("Arrive 5:58 pm", "", ""))
        // Trip line split across separate custom-view TextViews (the
        // RemoteViews harvest): each piece alone carries no metrics line,
        // the bare km figure among them is the remaining distance.
        assertEquals(2_300, NavParsing.findGoogleRemaining("17 min", "2.3 km", "7:31 pm"))
        assertEquals(2_300, NavParsing.findGoogleRemaining(
            "60 m", "Head towards Goldcrest", "2.3 km", "17 min", "7:31 pm"))
        // ...but a bare metres turn distance among clock texts is not.
        assertEquals(-1, NavParsing.findGoogleRemaining("60 m", "7:31 pm"))
    }

    @Test
    fun google_progress_style_remaining_from_progress_extras() {
        // Measured on device (Maps 26.48, Android 16 Live Update):
        // progressMax=1545 progressing 0 -> 56 on a reroute to 1892.
        assertEquals(1545, NavParsing.progressRemainingMeters(
            "android.app.Notification\$ProgressStyle", 0, 1545, 350))
        assertEquals(1836, NavParsing.progressRemainingMeters(
            "androidx.core.app.NotificationCompat\$ProgressStyle", 56, 1892, -1))
        assertEquals(345, NavParsing.progressRemainingMeters(
            "ProgressStyle", 1200, 1545, 200))
        // Final leg: remaining equals the turn distance - still valid.
        assertEquals(350, NavParsing.progressRemainingMeters(
            "ProgressStyle", 1195, 1545, 350))
        // Percent-style bars can never cover a real turn distance.
        assertEquals(-1, NavParsing.progressRemainingMeters(
            "ProgressStyle", 40, 100, 350))
        // Non-progress templates and broken values never qualify.
        assertEquals(-1, NavParsing.progressRemainingMeters(
            "android.app.Notification\$BigTextStyle", 0, 1545, 350))
        assertEquals(-1, NavParsing.progressRemainingMeters(
            "ProgressStyle", 2000, 1545, 350))
        assertEquals(-1, NavParsing.progressRemainingMeters(
            "ProgressStyle", -1, 1545, 350))
        assertEquals(-1, NavParsing.progressRemainingMeters(
            "ProgressStyle", 0, 0, -1))
    }

    @Test
    fun remaining_anchor_decreases_with_odometer() {
        // Found value wins outright.
        assertEquals(10_000, NavParsing.effectiveRemaining(
            foundMeters = 10_000, anchorMeters = -1, anchorOdoKm = -1.0,
            odoKm = 42.0, lastMeters = -1, lastAtMs = 0L, nowMs = 1_000L))
        // No fresh value: 3 km ridden since the anchor -> 3 km less left.
        assertEquals(7_000, NavParsing.effectiveRemaining(
            foundMeters = -1, anchorMeters = 10_000, anchorOdoKm = 42.0,
            odoKm = 45.0, lastMeters = 10_000, lastAtMs = 0L, nowMs = 1_000L))
        // Anchor captured at odometer 0 (navigation started before linking) works.
        assertEquals(9_000, NavParsing.effectiveRemaining(
            foundMeters = -1, anchorMeters = 10_000, anchorOdoKm = 0.0,
            odoKm = 1.0, lastMeters = -1, lastAtMs = 0L, nowMs = 1_000L))
        // Never below zero, even if the rider overshoots the anchor.
        assertEquals(0, NavParsing.effectiveRemaining(
            foundMeters = -1, anchorMeters = 1_000, anchorOdoKm = 0.0,
            odoKm = 5.0, lastMeters = -1, lastAtMs = 0L, nowMs = 1_000L))
        // No anchor: last value held inside the window, expired after it.
        assertEquals(8_000, NavParsing.effectiveRemaining(
            foundMeters = -1, anchorMeters = -1, anchorOdoKm = -1.0,
            odoKm = 0.0, lastMeters = 8_000, lastAtMs = 1_000L, nowMs = 30_000L))
        assertEquals(-1, NavParsing.effectiveRemaining(
            foundMeters = -1, anchorMeters = -1, anchorOdoKm = -1.0,
            odoKm = 0.0, lastMeters = 8_000, lastAtMs = 1_000L, nowMs = 62_001L))
    }

    @Test
    fun remaining_rejects_turn_distance_leak() {
        // A source that only repeats the next-turn distance (title/chip/leg
        // progress) must not replace the trip total while the anchored total
        // says much more is left - that was the km-left field flip-flopping.
        assertEquals(9_000, NavParsing.effectiveRemaining(
            foundMeters = 550, anchorMeters = 10_000, anchorOdoKm = 42.0,
            odoKm = 43.0, lastMeters = 9_500, lastAtMs = 0L, nowMs = 1_000L,
            turnMeters = 550))
        // The real trip total still wins outright.
        assertEquals(8_800, NavParsing.effectiveRemaining(
            foundMeters = 8_800, anchorMeters = 10_000, anchorOdoKm = 42.0,
            odoKm = 43.0, lastMeters = 9_000, lastAtMs = 0L, nowMs = 1_000L,
            turnMeters = 550))
        // Near the destination the turn figure is rejected too - the known
        // total (anchored, still decreasing with riding) keeps the field.
        assertEquals(300, NavParsing.effectiveRemaining(
            foundMeters = 350, anchorMeters = 500, anchorOdoKm = 42.0,
            odoKm = 42.2, lastMeters = 350, lastAtMs = 0L, nowMs = 1_000L,
            turnMeters = 350))
        // No anchor yet: nothing can contradict the value.
        assertEquals(550, NavParsing.effectiveRemaining(
            foundMeters = 550, anchorMeters = -1, anchorOdoKm = -1.0,
            odoKm = 0.0, lastMeters = -1, lastAtMs = 0L, nowMs = 1_000L,
            turnMeters = 550))
        // Without a turn distance the old behaviour is unchanged.
        assertEquals(550, NavParsing.effectiveRemaining(
            foundMeters = 550, anchorMeters = 10_000, anchorOdoKm = 42.0,
            odoKm = 43.0, lastMeters = 9_500, lastAtMs = 0L, nowMs = 1_000L))
        // Anchored total decreases with riding and never goes below zero.
        assertEquals(10_000, NavParsing.anchoredRemaining(10_000, 42.0, 42.0))
        assertEquals(7_500, NavParsing.anchoredRemaining(10_000, 42.0, 44.5))
        assertEquals(0, NavParsing.anchoredRemaining(1_000, 42.0, 45.0))
        assertEquals(-1, NavParsing.anchoredRemaining(-1, -1.0, 45.0))
        // Turn-leak test: strict whenever a total is known - a value at or
        // below the turn distance, or repeating it, is never the trip total.
        assertEquals(true, NavParsing.looksLikeTurnDistance(550, 550, 9_000))
        assertEquals(true, NavParsing.looksLikeTurnDistance(550, 550, 900))
        assertEquals(true, NavParsing.looksLikeTurnDistance(300, 550, 9_000))
        assertEquals(false, NavParsing.looksLikeTurnDistance(2_800, 550, 9_000))
        assertEquals(false, NavParsing.looksLikeTurnDistance(550, -1, 9_000))
        // Nothing anchored yet: accept rather than blank the field.
        assertEquals(false, NavParsing.looksLikeTurnDistance(550, 550, -1))
    }

    @Test
    fun ride_distance_falls_back_to_speed_integral_when_odometer_is_stuck() {
        // Real bug: a 12 km journey was saved as 0.1 km because the cluster's
        // odometer frame barely advanced during the ride.
        assertEquals(12.0, com.jupiterconnect.session.chooseRideDistance(0.1, 12.0), 0.01)
        assertEquals(8.0, com.jupiterconnect.session.chooseRideDistance(0.0, 8.0), 0.01)
        // A complete odometer span wins over a shortened speed trace.
        assertEquals(12.0, com.jupiterconnect.session.chooseRideDistance(12.0, 0.8), 0.01)
        // When the odometer agrees, keep its more precise value.
        assertEquals(12.1, com.jupiterconnect.session.chooseRideDistance(12.1, 12.0), 0.01)
        assertEquals(12.0, com.jupiterconnect.session.chooseRideDistance(12.0, 11.0), 0.01)
        // No speed data at all: keep the odometer reading.
        assertEquals(5.0, com.jupiterconnect.session.chooseRideDistance(5.0, 0.0), 0.01)
    }

    @Test
    fun ride_report_band_math() {
        val ride = Ride(
            startedAt = 0L, endedAt = 600_000L, distanceKm = 5.1,
            avgSpeedKmh = 30.0, topSpeedKmh = 50, durationMin = 10L,
            bandMs = longArrayOf(1_000L, 2_000L, 3_000L, 4_000L),
            idleMs = 500L,
        )
        assertEquals(10, ride.bandPct(0))
        assertEquals(40, ride.bandPct(3))
    }

    @Test
    fun iss_lifetime_counter_becomes_the_carbon_floor() {
        // App stored 120s from stops it observed; the cluster now reports a
        // lifetime total of 1000s that includes earlier ownership history.
        val result = com.jupiterconnect.session.foldIssDuration(120L, -1L, 1000L)
        assertEquals(1000L, result.seconds)
        assertEquals(1000L, result.lastObserved)
    }

    @Test
    fun iss_deltas_keep_counting_after_the_lifetime_floor_is_adopted() {
        val first = com.jupiterconnect.session.foldIssDuration(0L, -1L, 1000L)
        val second = com.jupiterconnect.session.foldIssDuration(
            first.seconds, first.lastObserved, 1010L)
        assertEquals(1010L, second.seconds)
        assertEquals(1010L, second.lastObserved)
    }

    @Test
    fun iss_per_ride_reset_cannot_lower_the_lifetime_total() {
        // Cluster resets to a small per-ride value then climbs; the floor keeps
        // the lifetime total and app-tracked deltas resume from the new baseline.
        val floored = com.jupiterconnect.session.foldIssDuration(0L, -1L, 1000L)
        val afterReset = com.jupiterconnect.session.foldIssDuration(
            floored.seconds, floored.lastObserved, 5L)
        assertEquals(1000L, afterReset.seconds)
        val climbing = com.jupiterconnect.session.foldIssDuration(
            afterReset.seconds, afterReset.lastObserved, 25L)
        assertEquals(1020L, climbing.seconds)
    }

    @Test
    fun iss_zero_reading_is_ignored() {
        val result = com.jupiterconnect.session.foldIssDuration(500L, 400L, 0L)
        assertEquals(500L, result.seconds)
        assertEquals(400L, result.lastObserved)
    }

    @Test
    fun call_shows_contact_name_or_plain_number() {
        // The 0x43 card adds the "Incoming call" label itself, so only the
        // name/number goes on the wire.
        assertEquals("Mom", com.jupiterconnect.nav.PhoneEventFormat.call("Mom"))
        assertEquals("919876543210",
            com.jupiterconnect.nav.PhoneEventFormat.call("+91 98765 43210"))
    }

    @Test
    fun redacted_notification_body_is_detected() {
        assertTrue(com.jupiterconnect.nav.PhoneEventFormat.isRedactedBody(
            "Sensitive notification content hidden"))
        assertTrue(com.jupiterconnect.nav.PhoneEventFormat.isRedactedBody(
            "Sensitive content hidden"))
        assertFalse(com.jupiterconnect.nav.PhoneEventFormat.isRedactedBody("On my way"))
        assertFalse(com.jupiterconnect.nav.PhoneEventFormat.isRedactedBody(""))
    }

    @Test
    fun long_directions_scroll_across_the_cluster_row() {
        val line = "Towards Jubilee Hills Check Post"
        val first = com.jupiterconnect.nav.NavScroll.window(line, 0)
        val second = com.jupiterconnect.nav.NavScroll.window(line, 2)
        assertEquals(17, first.length)
        assertEquals(17, second.length)
        assertFalse(first == second)
        assertTrue(first.startsWith("Towards"))
        // Every window must be a real slice of the instruction plus its gap.
        assertTrue((first + second).contains("Jubilee"))
        assertEquals("Turn left", com.jupiterconnect.nav.NavScroll.window("Turn left", 12))
    }

    @Test
    fun newly_catalogued_codes_decode_from_raw_frames() {
        val speedo = ByteArray(20)
        speedo[0] = 0x5A
        speedo[1] = 0x10
        speedo[12] = 0x44 // voice action 4 plus an unrelated high flag
        assertEquals(4, decodeFrame(speedo, Telemetry())!!.switchAction)

        val address = ByteArray(20)
        address[0] = 0x5B
        address[1] = 0x42
        for (i in 7..12) address[i] = i.toByte()
        assertEquals("0708090A0B0C", decodeFrame(address, Telemetry())!!.clusterBleAddress)

        val music = ByteArray(20)
        music[0] = 0x5A
        music[1] = 0x6B
        music[2] = 0x03
        assertEquals(3, decodeFrame(music, Telemetry())!!.mediaKey)
    }

    @Test
    fun frame_catalogue_tracks_both_directions_per_code() {
        com.jupiterconnect.debug.FrameCatalog.reset()
        val f = ByteArray(20)
        f[0] = 0x5A
        f[1] = 0x10
        com.jupiterconnect.debug.FrameCatalog.observe(f, rx = true)
        com.jupiterconnect.debug.FrameCatalog.observe(f, rx = true)
        com.jupiterconnect.debug.FrameCatalog.observe(f, rx = false)
        val seen = com.jupiterconnect.debug.FrameCatalog.byId(0x10)!!
        assertEquals(2L, seen.rx)
        assertEquals(1L, seen.tx)
        assertEquals("speedometer", seen.label)
        assertTrue(seen.hex.startsWith("5A 10"))
        com.jupiterconnect.debug.FrameCatalog.reset()
    }

    @Test
    fun long_messages_are_paged_into_cluster_sized_frames() {
        val text = com.jupiterconnect.nav.PhoneEventFormat.message(
            "Mom", "On my way I am stuck in traffic near the flyover call you later")
        assertTrue(text.length > 17)
        val pages = com.jupiterconnect.nav.PhoneEventFormat.pages(text)
        assertTrue(pages.size > 1)
        assertTrue(pages.all { it.length <= 17 })
        assertEquals(text, pages.joinToString(""))
    }

    @Test
    fun message_shows_sender_and_text_within_seventeen_chars() {
        assertEquals("Mom On my way",
            com.jupiterconnect.nav.PhoneEventFormat.message("Mom", "On my way"))
        val long = com.jupiterconnect.nav.PhoneEventFormat.message(
            "Rahul", "Download the attachment please")
        // The full text is kept; the transport pages it into 17-byte frames.
        assertEquals("Rahul Download the attachment please", long)
        assertTrue(long.startsWith("Rahul "))
    }

    @Test
    fun whatsapp_app_label_is_not_shown_as_sender() {
        // The app name is not a sender: prefixing it wastes the 17-char
        // row. WhatsApp differentiation lives in the 0x9C social counters.
        assertEquals("Hello there",
            com.jupiterconnect.nav.PhoneEventFormat.message("WhatsApp", "Hello there"))
        assertEquals("Hello there",
            com.jupiterconnect.nav.PhoneEventFormat.message("", "Hello there"))
        assertEquals("Mom Hello there",
            com.jupiterconnect.nav.PhoneEventFormat.message("Mom", "Hello there"))
    }

    @Test
    fun fuel_log_months_sum_odometer_distance() {
        val fills = listOf(
            com.jupiterconnect.session.FuelFill(1, "2026-05-25", 260.0, 0.0, 2.81, 33037, 0.0, "BPCL"),
            com.jupiterconnect.session.FuelFill(2, "2026-05-31", 418.0, 158.0, 4.08, 47969, 38.73, "BPCL"),
            com.jupiterconnect.session.FuelFill(3, "2026-06-03", 586.0, 168.0, 3.32, 38386, 50.6, "HPCL"),
        )
        val months = com.jupiterconnect.session.aggregateFuelMonths(fills)
        assertEquals(2, months.size)
        // Keys use Calendar.MONTH, so May = 4 and June = 5.
        assertEquals(202604, months[0].key)
        assertEquals(158.0, months[0].km, 0.01)
        assertEquals(6.89, months[0].liters, 0.01)
        assertEquals(202605, months[1].key)
        assertEquals(168.0, months[1].km, 0.01)
        assertEquals(202605, com.jupiterconnect.session.fuelMonthKey("2026-06-30"))
    }

    @Test
    fun cold_start_tracker_moves_through_phases() {
        var now = 1_000_000L
        val tracker = ColdStartTracker { now }
        val base = com.jupiterconnect.protocol.Telemetry(
            rpm = 1200, speedKmh = 0, intakeTempC = 25, engineTempC = 26,
        )
        val start = tracker.update(base)
        assertTrue(start.cold)
        assertEquals(WarmupPhase.STARTING, start.phase)

        now += 31_000L
        assertEquals(WarmupPhase.WARMING, tracker.update(base.copy(engineTempC = 32)).phase)

        now += 70_000L
        // First frame at/above target only opens the confirm window: one
        // hot frame (glitch/stale merged reading) must not latch 100%.
        val confirming = tracker.update(base.copy(engineTempC = 60))
        assertNotEquals(WarmupPhase.READY, confirming.phase)
        assertEquals(99, confirming.progress)

        now += 16_000L
        val ready = tracker.update(base.copy(engineTempC = 60))
        assertEquals(WarmupPhase.READY, ready.phase)
        assertEquals(57, ready.targetC) // fixed warm-up target
    }

    @Test
    fun no_engine_data_never_claims_ready_with_zero_temps() {
        val tracker = ColdStartTracker { 1_000_000L }
        val zeros = Telemetry(rpm = 1200, speedKmh = 0, intakeTempC = 0, engineTempC = 0)
        val state = tracker.update(zeros)
        assertFalse(state.hasEngineData)
        assertEquals("No engine data", state.message)
        assertEquals(0, state.targetC)

        val off = tracker.update(zeros.copy(rpm = 0))
        assertFalse(off.hasEngineData)
        assertEquals("Engine off", off.message)
    }

    @Test
    fun ride_kind_uses_the_ride_start_hour() {
        // The app labels rides in IST, so build the fixture in IST too. On a
        // UTC CI runner, a default-timezone fixture shifted the hour by +5:30.
        fun at(hour: Int, minute: Int): Long = java.util.Calendar.getInstance(
            java.util.TimeZone.getTimeZone("Asia/Kolkata")).apply {
            set(2026, java.util.Calendar.NOVEMBER, 18, hour, minute, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        fun ride(startedAt: Long) = Ride(
            startedAt = startedAt, endedAt = startedAt + 1_800_000L,
            distanceKm = 4.1, avgSpeedKmh = 24.0, topSpeedKmh = 58, durationMin = 30,
        )
        assertEquals("Morning ride", ride(at(8, 52)).rideKind)
        assertEquals("Evening ride", ride(at(16, 49)).rideKind)
        assertEquals("Night ride", ride(at(23, 15)).rideKind)
        assertEquals("Short ride", ride(at(16, 49)).copy(distanceKm = 0.1).rideKind)
    }

    @Test
    fun hot_engine_already_at_target_is_ready() {
        val tracker = ColdStartTracker { 1_000_000L }
        // Fixed target 57. An engine already at/above the target is
        // genuinely hot, so it can skip straight to READY.
        val hot = com.jupiterconnect.protocol.Telemetry(
            rpm = 1200, speedKmh = 0, intakeTempC = 25, engineTempC = 62,
        )
        val state = tracker.update(hot)
        assertEquals(WarmupPhase.READY, state.phase)
        assertEquals(57, state.targetC)
        assertEquals(62, state.engineTempC)
    }

    @Test
    fun warm_looking_start_is_not_ready_until_target_reached() {
        var now = 1_000_000L
        val tracker = ColdStartTracker { now }
        // Reproduces the reported bug: start 35°C, ambient 22°C (target 57°C).
        // The old "warm start" shortcut showed READY at 38°C and sent
        // "READY TO GO" to the cluster before the engine was up to temperature.
        val base = com.jupiterconnect.protocol.Telemetry(
            rpm = 1200, speedKmh = 0, intakeTempC = 22, engineTempC = 35,
        )
        val start = tracker.update(base)
        assertNotEquals(WarmupPhase.READY, start.phase)

        now += 31_000L
        val warming = tracker.update(base.copy(engineTempC = 38))
        assertNotEquals(WarmupPhase.READY, warming.phase)
        assertTrue(warming.engineTempC < warming.targetC)

        now += 90_000L
        // At target for the first frame: still confirming, not yet READY.
        assertNotEquals(WarmupPhase.READY, tracker.update(base.copy(engineTempC = 57)).phase)
        now += 16_000L
        val ready = tracker.update(base.copy(engineTempC = 57))
        assertEquals(WarmupPhase.READY, ready.phase)
        assertEquals(57, ready.targetC)
    }

    @Test
    fun restart_mid_warmup_does_not_show_100_percent_below_target() {
        // Rider installs an update (service restarts) while warming: the
        // new tracker seeds lastRunMs only minutes old. It used to keep its
        // initial READY phase, never start a session, and show 100% with
        // target 0 at a cold 41°C.
        var now = 1_000_000L
        val tracker = ColdStartTracker { now }
        tracker.setLastRunMs(now - 120_000L)
        val state = tracker.update(
            com.jupiterconnect.protocol.Telemetry(
                rpm = 1200, speedKmh = 0, intakeTempC = 25, engineTempC = 41,
            ))
        assertNotEquals(WarmupPhase.READY, state.phase)
        assertEquals(57, state.targetC)
        assertEquals(41, state.startTemp)
        assertEquals(0, state.progress)
        assertTrue(state.engineTempC < state.targetC)
    }

    @Test
    fun stale_hot_first_frame_does_not_latch_ready_on_a_cold_engine() {
        // Just after connect, merged telemetry still carries yesterday's hot
        // engineTemp until the first real ENGINE frame lands. That used to
        // latch a session READY (and complete today); when the true cold
        // reading arrived the card stayed at 100% below target.
        var now = 1_000_000L
        val tracker = ColdStartTracker { now }
        val base = com.jupiterconnect.protocol.Telemetry(
            rpm = 1200, speedKmh = 0, intakeTempC = 24, engineTempC = 75,
        )
        assertEquals(WarmupPhase.READY, tracker.update(base).phase) // stale hot

        now += 2_000L
        val live = tracker.update(base.copy(engineTempC = 27))
        assertNotEquals(WarmupPhase.READY, live.phase)
        assertEquals(27, live.startTemp) // re-anchored at the true cold temp
        assertEquals(0, live.progress)
        assertTrue(live.completedDay.isBlank())

        now += 60_000L
        val warming = tracker.update(base.copy(engineTempC = 42))
        assertNotEquals(WarmupPhase.READY, warming.phase)
        assertEquals(50, warming.progress) // (42-27)*100/(57-27)
    }

    @Test
    fun cooled_after_ready_drops_below_100_and_recovers_at_target() {
        var now = 1_000_000L
        val tracker = ColdStartTracker { now }
        val base = com.jupiterconnect.protocol.Telemetry(
            rpm = 1200, speedKmh = 0, intakeTempC = 22, engineTempC = 26,
        )
        tracker.update(base)
        now += 120_000L
        tracker.update(base.copy(engineTempC = 57)) // opens confirm window
        now += 16_000L
        assertEquals(WarmupPhase.READY, tracker.update(base.copy(engineTempC = 57)).phase)

        // Same session, temperature falls back below target: READY must
        // un-latch and progress must reflect the original 26->57 anchor.
        now += 30_000L
        val cooled = tracker.update(base.copy(engineTempC = 50))
        assertNotEquals(WarmupPhase.READY, cooled.phase)
        assertEquals(77, cooled.progress) // (50-26)*100/(57-26)

        now += 60_000L
        tracker.update(base.copy(engineTempC = 57))
        now += 16_000L
        assertEquals(WarmupPhase.READY, tracker.update(base.copy(engineTempC = 57)).phase)
    }

    @Test
    fun single_spiked_hot_frame_does_not_latch_ready() {
        var now = 1_000_000L
        val tracker = ColdStartTracker { now }
        val base = com.jupiterconnect.protocol.Telemetry(
            rpm = 1200, speedKmh = 0, intakeTempC = 22, engineTempC = 26,
        )
        tracker.update(base)
        now += 60_000L
        tracker.update(base.copy(engineTempC = 40))
        now += 1_000L
        val spike = tracker.update(base.copy(engineTempC = 85))
        assertNotEquals(WarmupPhase.READY, spike.phase)
        now += 1_000L
        val after = tracker.update(base.copy(engineTempC = 41))
        assertNotEquals(WarmupPhase.READY, after.phase)
        assertTrue(after.progress < 100)
    }

    @Test
    fun completed_cold_start_is_not_repeated_same_day() {
        var now = 1_000_000L
        val first = ColdStartTracker { now }
        val base = com.jupiterconnect.protocol.Telemetry(
            rpm = 1200, speedKmh = 0, intakeTempC = 22, engineTempC = 35,
        )
        first.update(base)
        now += 120_000L
        first.update(base.copy(engineTempC = 57)) // opens confirm window
        now += 16_000L
        val done = first.update(base.copy(engineTempC = 57))
        assertEquals(WarmupPhase.READY, done.phase)
        assertTrue(done.completedDay.isNotBlank())

        // Simulated restart later the same day (update/reinstall) while the
        // engine is still hot: the restored completion day suppresses a
        // fresh sequence. But if the engine has cooled below target again,
        // the card must NOT claim 100% READY (rider-reported at 40°C).
        val restarted = ColdStartTracker { now }
        restarted.setCompletedDay(done.completedDay)
        now += 3_600_000L
        val later = restarted.update(base.copy(engineTempC = 62))
        assertEquals(WarmupPhase.READY, later.phase)
        assertEquals(done.completedDay, later.completedDay)

        val cooled = ColdStartTracker { now }
        cooled.setCompletedDay(done.completedDay)
        val fresh = cooled.update(base.copy(engineTempC = 40))
        assertEquals(WarmupPhase.STARTING, fresh.phase)
        assertEquals(0, fresh.progress)
        assertEquals(40, fresh.startTemp)
    }

    @Test
    fun persisted_completion_day_suppresses_restart_without_seeding() {
        // After an update the tracker may never get setCompletedDay() at
        // startup (seeded before the cloud restore lands, or the restore
        // only reached RideStore). The live persisted-day provider must
        // still suppress a same-day restart.
        var now = 1_000_000L
        val first = ColdStartTracker { now }
        val base = com.jupiterconnect.protocol.Telemetry(
            rpm = 1200, speedKmh = 0, intakeTempC = 22, engineTempC = 35,
        )
        first.update(base)
        now += 120_000L
        first.update(base.copy(engineTempC = 57)) // opens confirm window
        now += 16_000L
        val doneDay = first.update(base.copy(engineTempC = 57)).completedDay
        assertTrue(doneDay.isNotBlank())

        var persistedDay = doneDay
        val restarted = ColdStartTracker(
            completedDayProvider = { persistedDay },
            nowMs = { now },
        )
        // Deliberately NO setCompletedDay() call on the restarted tracker.
        now += 3_600_000L
        val later = restarted.update(base.copy(engineTempC = 62))
        assertEquals(WarmupPhase.READY, later.phase)
        assertEquals(doneDay, later.completedDay)
        // Cooled below target again: fresh warm-up, not instant READY.
        val cooled = ColdStartTracker(
            completedDayProvider = { persistedDay },
            nowMs = { now },
        )
        val fresh = cooled.update(base.copy(engineTempC = 40))
        assertEquals(WarmupPhase.STARTING, fresh.phase)
        assertEquals(0, fresh.progress)
        persistedDay = ""
    }

    @Test
    fun personal_eta_uses_median_from_first_valid_ride() {
        fun ride(minutes: Long) = Ride(
            startedAt = 1_000L, endedAt = 1_000L + minutes * 60_000L,
            distanceKm = 5.0, avgSpeedKmh = 20.0, topSpeedKmh = 50,
            durationMin = minutes, mapsEtaMinutes = 10,
        )
        val rides = listOf(12L, 12L, 12L, 12L, 12L, 40L).map { ride(it) }
        assertEquals(1.2, RideAnalytics.etaFactor(rides), 0.001)
        assertEquals(12, RideAnalytics.adjustedEta(10, 1.2))
        assertEquals(1.2, RideAnalytics.etaFactor(rides.take(3)), 0.001)
        assertEquals(1.0, RideAnalytics.etaFactor(emptyList()), 0.001)
    }

    @Test
    fun mileage_trend_flags_a_drop_below_the_band() {
        fun fill(no: Int, kmpl: Double) = FuelFill(
            no, "2026-06-01", 1000.0 + no, 50.0, 5.0, 10_000L, kmpl, "",
        )
        val normal = (1..12).map { fill(it, 50.0 + (it % 3).toDouble()) }
        val trend = RideAnalytics.mileageTrend(normal)!!
        assertFalse(trend.drop)
        assertTrue(trend.high > trend.low)
        assertTrue(RideAnalytics.mileageTrend(normal + fill(13, 30.0))!!.drop)
    }

    @Test
    fun eco_score_penalises_hard_launches() {
        val clean = Ride(
            startedAt = 0L, endedAt = 1_800_000L, distanceKm = 10.0,
            avgSpeedKmh = 30.0, topSpeedKmh = 50, durationMin = 30,
            speedSamples = List(30) { 30 }, throttleSamples = List(30) { 30 },
        )
        val harsh = clean.copy(
            speedSamples = List(30) { 15 }, throttleSamples = List(30) { 85 })
        assertTrue(RideAnalytics.ecoScore(harsh).score < RideAnalytics.ecoScore(clean).score)
        assertEquals(1, RideAnalytics.ecoScore(harsh).hardLaunches)
    }

    @Test
    fun speed_fusion_learns_the_speedometer_bias() {
        val fusion = SpeedFusion()
        repeat(30) { fusion.update(60.0, 55.0, 3.0) }
        val out = fusion.update(60.0, 55.0, 3.0)
        assertTrue(out.errorKmh > 4.0 && out.errorKmh < 6.0)
        assertTrue(out.kmh in 54..60)
        val gpsless = SpeedFusion().update(40.0, null, null)
        assertTrue(gpsless.kmh in 1..40)
    }

    @Test
    fun severe_use_moves_the_service_reminder_earlier() {
        val calm = RideAnalytics.serviceAdvice(emptyList(), 3_000.0)
        assertEquals(5_000, calm.suggestedKm)
        val severe = (1..10).map {
            Ride(
                startedAt = it * 1_000L, endedAt = it * 1_000L + 900_000L,
                distanceKm = 1.0, avgSpeedKmh = 12.0, topSpeedKmh = 35,
                durationMin = 15, idleMs = 10 * 60_000L,
            )
        }
        val advice = RideAnalytics.serviceAdvice(severe, 3_000.0)
        assertTrue(advice.severe)
        assertTrue(advice.suggestedKm < 5_000)
    }

    @Test
    fun personal_eta_uses_navigation_sessions_and_stays_bounded() {
        // The first valid route starts personalisation immediately.
        assertEquals(1.2, RideAnalytics.personalEtaFactor(listOf(25 to 30), emptyList()), 0.001)
        // Five real routes where Maps is consistently 20% optimistic.
        val sessions = List(5) { 25 to 30 }
        assertEquals(1.2, RideAnalytics.personalEtaFactor(sessions, emptyList()), 0.001)
        // A single freak jam must not move the median.
        val withOutlier = sessions + (10 to 120)
        assertEquals(1.2, RideAnalytics.personalEtaFactor(withOutlier, emptyList()), 0.001)
        // Consistently way-off ratios are clamped so arrival times stay sane.
        val extreme = List(5) { 10 to 30 }
        assertEquals(1.5, RideAnalytics.personalEtaFactor(extreme, emptyList()), 0.001)
        // Too few sessions falls back to the old whole-ride estimate.
        val rides = List(5) {
            Ride(startedAt = it * 1000L, endedAt = it * 1000L + 1_800_000L,
                distanceKm = 10.0, avgSpeedKmh = 30.0, topSpeedKmh = 50,
                durationMin = 30, mapsEtaMinutes = 30)
        }
        assertEquals(1.0, RideAnalytics.personalEtaFactor(emptyList(), rides), 0.001)
    }

    @Test
    fun eta_calibration_count_matches_the_factor_source() {
        fun ride(eta: Int, minutes: Long) = Ride(
            startedAt = 0L, endedAt = minutes * 60_000L, distanceKm = 5.0,
            avgSpeedKmh = 20.0, topSpeedKmh = 50, durationMin = minutes,
            mapsEtaMinutes = eta,
        )
        // No sessions yet: the card must count the cloud-backed ride samples,
        // not sit at "0 of 5" while rides are already calibrating.
        val rides = listOf(ride(10, 12), ride(20, 25), ride(-1, 30), ride(15, 0))
        assertEquals(2, RideAnalytics.etaCalibrationCount(emptyList(), rides))
        // Once sessions reach the minimum they are the count (and the source).
        val sessions = List(6) { 25 to 30 }
        assertEquals(6, RideAnalytics.etaCalibrationCount(sessions, rides))
    }

    @Test
    fun nav_session_sample_rejects_previews_and_stale_sessions() {
        val start = 1_000_000L
        assertEquals(25 to 30, RideAnalytics.navSessionSample(25, start, start + 30 * 60_000L))
        // Route preview cancelled after a minute: not a sample.
        assertEquals(null, RideAnalytics.navSessionSample(25, start, start + 60_000L))
        // Session persisted across days (stale mirror): not a sample.
        assertEquals(null, RideAnalytics.navSessionSample(25, start, start + 26 * 3_600_000L))
        assertEquals(null, RideAnalytics.navSessionSample(0, start, start + 30 * 60_000L))
        assertEquals(null, RideAnalytics.navSessionSample(25, 0L, start + 30 * 60_000L))
    }

    @Test
    fun effective_range_counts_down_from_last_shown_when_cluster_blanks() {
        // Cluster live value always wins.
        assertEquals(91, RideAnalytics.effectiveRangeKm(91, 84, 1000.0, 1005.0))
        // Cluster `--` (0): last shown 84 minus 7 km ridden = 77.
        assertEquals(77, RideAnalytics.effectiveRangeKm(0, 84, 1000.0, 1007.0))
        // No kilometres ridden yet: the base itself.
        assertEquals(84, RideAnalytics.effectiveRangeKm(0, 84, 1000.0, 1000.0))
        // Overshot the base: clamps at 0, never negative.
        assertEquals(0, RideAnalytics.effectiveRangeKm(0, 12, 1000.0, 1030.0))
        // No base anchored yet: nothing to show.
        assertEquals(0, RideAnalytics.effectiveRangeKm(0, 0, 1000.0, 1007.0))
        // Odometer behind the anchor (adopted/reset oddities): keep the base.
        assertEquals(84, RideAnalytics.effectiveRangeKm(0, 84, 1000.0, 990.0))
    }

    @Test
    fun full_tank_range_uses_recent_fill_averages() {
        fun fill(no: Int, date: String, km: Double, litres: Double) = FuelFill(
            no, date, 0.0, km, litres, 10_000L,
            if (litres > 0) km / litres else 0.0, "")
        val fills = listOf(
            fill(1, "2026-09-01", 240.0, 5.0),   // 48 km/L, outside last 5 usable? included below
            fill(2, "2026-10-01", 250.0, 5.0),   // 50
            fill(3, "2026-11-01", 0.0, 0.0),     // unusable, skipped
            fill(4, "2026-11-15", 270.0, 5.0),   // 54
            fill(5, "2026-12-01", 260.0, 5.0),   // 52
        )
        // Weighted over the usable fills: (240+250+270+260) / 20 L = 51 km/L.
        assertEquals(51.0, RideAnalytics.recentFillAvgKmpl(fills), 0.001)
        // Full 5.1 L tank at that average.
        assertEquals(260, RideAnalytics.fullTankRangeKm(51.0))
        assertEquals(0, RideAnalytics.fullTankRangeKm(0.0))
        assertEquals(0.0, RideAnalytics.recentFillAvgKmpl(emptyList()), 0.001)
    }

    @Test
    fun nav_eta_samples_string_round_trips_for_cloud_backup() {
        val samples = listOf(25 to 30, 10 to 12, 40 to 38)
        assertEquals(
            samples,
            RideStore.parseNavEtaSamples(RideStore.serializeNavEtaSamples(samples)))
        assertTrue(RideStore.parseNavEtaSamples("").isEmpty())
        // Junk segments (old corrupt writes) are dropped, valid ones survive.
        assertEquals(
            listOf(25 to 30),
            RideStore.parseNavEtaSamples("junk,25:30,0:5,7:0,9"))
    }

    @Test
    fun speed_fusion_keeps_cluster_speed_when_gps_is_absent() {
        val fusion = com.jupiterconnect.session.SpeedFusion()
        repeat(30) { fusion.update(42.0, null) }
        val fused = fusion.update(42.0, null)
        assertEquals(42, fused.kmh)
        assertEquals(0.0, fused.errorKmh, 0.001)
        assertEquals(-1, RideAnalytics.adjustedEta(-1, 1.2))
        assertEquals(30, RideAnalytics.adjustedEta(25, 1.2))
    }

    @Test
    fun phone_frame_debug_decodes_start_phone_payload() {
        val b = ByteArray(19)
        b[0] = 0x5B
        b[1] = 0x53
        "Mom Hi".toByteArray(Charsets.US_ASCII).copyInto(b, 2)
        val hex = b.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
        assertEquals("Mom Hi",
            com.jupiterconnect.debug.PhoneFrameDebug.decode(hex, 0x53))
        // Wrong ID and short frames must not produce a false reading.
        assertEquals("", com.jupiterconnect.debug.PhoneFrameDebug.decode(hex, 0x43))
        assertEquals("", com.jupiterconnect.debug.PhoneFrameDebug.decode("5B 53 41", 0x53))
    }
}

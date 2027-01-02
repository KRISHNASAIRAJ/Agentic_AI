package com.jupiterconnect

import com.jupiterconnect.nav.Pictograms
import com.jupiterconnect.protocol.ClusterControlFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClusterControlFramesTest {

    private fun u(b: ByteArray, i: Int) = b[i].toInt() and 0xFF

    @Test
    fun vehicle_control_uses_jupiter_illumination_bytes() {
        val f = ClusterControlFrames.buildVehicleControlFrame(
            illumination = 2, tsl = 0, jupiterTheme = true)
        assertEquals(20, f.size)
        assertEquals(0x5A, u(f, 0)); assertEquals(0xF1, u(f, 1))
        assertEquals(0x70, u(f, 2)) // Jupiter U566 theme level 2
        assertEquals(7, u(f, 3)); assertEquals(0, u(f, 5))
        assertEquals(1, u(f, 13)); assertEquals(0xFF, u(f, 19))
        assertEquals(0x60, ClusterControlFrames.illuminationByte(1, true))
        assertEquals(0xA0, ClusterControlFrames.illuminationByte(5, true))
        assertEquals(3, ClusterControlFrames.illuminationByte(3, false))
    }

    @Test
    fun u546_brightness_new_protocol_mapping() {
        val f = ClusterControlFrames.buildU546BrightnessFrame(3, true)
        assertEquals(0x5A, u(f, 0)); assertEquals(0xF1, u(f, 1))
        assertEquals(0x40, u(f, 2))
        assertEquals(2, u(f, 5)); assertEquals(1, u(f, 14))
        assertEquals(6, u(ClusterControlFrames.buildU546BrightnessFrame(3, false), 2))
    }

    @Test
    fun smartxonnect_raw_brightness_uses_full_vehicle_data_layout() {
        val f = ClusterControlFrames.buildSmartXonnectBrightnessFrame(3)
        assertEquals(20, f.size)
        assertEquals(0x5A, u(f, 0)); assertEquals(0xF1, u(f, 1))
        assertEquals(3, u(f, 2))
        assertEquals(0, u(f, 3)); assertEquals(0, u(f, 5))
        assertEquals(1, u(f, 14)); assertEquals(0xFF, u(f, 19))

        val max = ClusterControlFrames.buildSmartXonnectBrightnessFrame(9)
        assertEquals(5, u(max, 2))
    }

    @Test
    fun regen_and_ride_mode_frames() {
        val regen = ClusterControlFrames.buildRegenFrame(2)
        assertEquals(0xF2, u(regen, 1)); assertEquals(2, u(regen, 5))
        // Four real modes: Auto is the default and sends no frame; M6/M7/M10
        // carry their code only in byte 3. The rest is the sendVehicleMode
        // layout that was live when M7 and M10 were confirmed working.
        val m6 = ClusterControlFrames.buildRideModeFrame(6, 2, 0)
        assertEquals(0x5A, u(m6, 0)); assertEquals(0xF1, u(m6, 1))
        assertEquals(2, u(m6, 2)); assertEquals(6, u(m6, 3))
        assertEquals(2, u(m6, 5)); assertEquals(1, u(m6, 12))
        assertEquals(0xFF, u(m6, 19))
        assertEquals(7, u(ClusterControlFrames.buildRideModeFrame(7, 2, 0), 3))
        assertEquals(10, u(ClusterControlFrames.buildRideModeFrame(10, 2, 0), 3))
    }

    @Test
    fun trip_reset_puts_ff_in_byte_three() {
        // New-protocol IDs (DashboardFragment.onTripClick): A=11, B=27 select;
        // reset A=2, B=3 in byte 12 with byte 3 = FF. Legacy 0/1 IDs were
        // ignored by the rider's dash (device-verified 2026-12-07).
        val selectA = ClusterControlFrames.buildTripFrame(0, false)
        assertEquals(0xF1, u(selectA, 1)); assertEquals(11, u(selectA, 3))
        assertEquals(2, u(selectA, 5)); assertEquals(0, u(selectA, 12))
        val selectB = ClusterControlFrames.buildTripFrame(1, false)
        assertEquals(27, u(selectB, 3)); assertEquals(0, u(selectB, 12))
        val resetA = ClusterControlFrames.buildTripFrame(0, true)
        assertEquals(0xFF, u(resetA, 3)); assertEquals(2, u(resetA, 12))
        val resetB = ClusterControlFrames.buildTripFrame(1, true)
        assertEquals(0xFF, u(resetB, 3)); assertEquals(3, u(resetB, 12))
    }

    @Test
    fun calibration_frames_match_apk_byte_layout() {
        val req = ClusterControlFrames.buildCalibrationRequest()
        assertEquals(0x5B, u(req, 0)); assertEquals(0x73, u(req, 1)); assertEquals(8, u(req, 2))

        val update = ClusterControlFrames.buildCalibrationUpdate(1000, 18, 8)
        assertEquals(0x5B, u(update, 0)); assertEquals(0x73, u(update, 1))
        assertEquals(8, u(update, 2)); assertEquals(18, u(update, 3))
        assertEquals(2, u(update, 4))            // minimal byte count of 1000
        assertEquals(0xE8, u(update, 7))          // reversed 4-byte timer
        assertEquals(0x03, u(update, 8))
        assertEquals(0xF9, u(update, 9))          // 256 - 263 % 256
    }

    @Test
    fun follow_me_headlamp_timer_frame() {
        val f = ClusterControlFrames.buildFollowMeHeadlampFrame(5)
        assertEquals(10, u(f, 2)); assertEquals(18, u(f, 3)); assertEquals(2, u(f, 4))
        assertEquals(0, u(f, 7)); assertEquals(5, u(f, 8))
        assertEquals(0x3D, u(f, 9))
    }

    @Test
    fun road_name_frame() {
        val f = ClusterControlFrames.buildRoadNameFrame("Main St")
        assertEquals(0x5A, u(f, 0)); assertEquals(0x49, u(f, 1))
        assertEquals("Main St", String(f, 2, 7, Charsets.US_ASCII))
        assertEquals(0, u(f, 9)); assertEquals(0xFF, u(f, 19))
        assertTrue(u(ClusterControlFrames.buildRoadNameFrame("X", true), 2 + 1) == 1)
    }

    @Test
    fun high_speed_alert_frame_matches_apk_layout() {
        val f = ClusterControlFrames.buildHighSpeedAlertFrame()
        assertEquals(20, f.size)
        assertEquals(0x5B, u(f, 0)); assertEquals(0x4C, u(f, 1))
        assertEquals("HIGH SPEED ALERT", String(f, 2, 16, Charsets.US_ASCII))
        assertEquals(0, u(f, 18))   // single zero pad
        assertEquals(0xFF, u(f, 19)) // postfix
        // Custom text is sanitised and capped to the 16-byte payload.
        val custom = ClusterControlFrames.buildHighSpeedAlertFrame("ABC\nDEF")
        assertEquals("ABC DEF", String(custom, 2, 7, Charsets.US_ASCII))
        val long = ClusterControlFrames.buildHighSpeedAlertFrame("12345678901234567890")
        assertEquals("1234567890123456", String(long, 2, 16, Charsets.US_ASCII))
        assertEquals(0xFF, u(long, 19))
    }

    @Test
    fun social_split_uses_apk_bit_packing() {
        val f = ClusterControlFrames.buildSocialCountsV2(2, 5, 3, 4, 7)
        assertEquals(0x5B, u(f, 0)); assertEquals(0x9C, u(f, 1))
        assertEquals(0x45, u(f, 2)) // 2 chats (3 bits) + 5 msgs (5 bits)
        assertEquals(0x34, u(f, 3)) // 3 chats (4 bits) + 4 msgs (4 bits)
        assertEquals(7, u(f, 4))
        val clamped = ClusterControlFrames.buildSocialCountsV2(9, 99, 99, 99, 300)
        assertEquals(0xFF, u(clamped, 2)) // 7 chats + 31 msgs
        assertEquals(0xFF, u(clamped, 3)) // 15 + 15
        assertEquals(44, u(clamped, 4))   // 300 truncated to a byte
        // Byte 10 (U566 layout) carries the latched carbon figure.
        assertEquals(0, u(f, 10))
        assertEquals(42, u(ClusterControlFrames.buildSocialCountsV2(0, 0, 0, 0, 0, carbonByte = 42), 10))
        assertEquals(255, u(ClusterControlFrames.buildSocialCountsV2(0, 0, 0, 0, 0, carbonByte = 999), 10))
    }

    @Test
    fun setup_handshake_frames() {
        val user = ClusterControlFrames.buildUserIdFrame(1)
        assertEquals(0x5B, u(user, 0)); assertEquals(0x22, u(user, 1)); assertEquals(1, u(user, 18))
        val vin = ClusterControlFrames.buildVinFrame()
        assertEquals(0x5A, u(vin, 0)); assertEquals(0x7D, u(vin, 1)); assertEquals(0x4D, u(vin, 2))
        val dob = ClusterControlFrames.buildDobFrame(1, 1, 1900)
        assertEquals(0x80, u(dob, 1)); assertEquals(0x07, u(dob, 4)); assertEquals(0x6C, u(dob, 5))
        val apache = ClusterControlFrames.buildApacheDobFrame(1, 1)
        assertEquals(0x7E, u(apache, 1)); assertEquals(2, u(apache, 4))
    }

    @Test
    fun apk_pictogram_tables_are_transcribed_verbatim() {
        assertEquals(19, Pictograms.fromU725(41))
        assertEquals(7, Pictograms.fromU725(42))
        assertEquals(17, Pictograms.fromU725(43))
        assertEquals(10, Pictograms.fromU725(3)) // case 3/14 keeps default 10
        assertEquals(74, Pictograms.fromMmiV2(42))
        assertEquals(73, Pictograms.fromMmiV2(44))
        assertEquals(57, Pictograms.fromManeuverId(7))
    }
}

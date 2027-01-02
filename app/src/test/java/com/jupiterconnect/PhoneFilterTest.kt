package com.jupiterconnect

import com.jupiterconnect.nav.LocationShareFilter
import com.jupiterconnect.voice.VoiceCommandMatching
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneFilterTest {

    @Test
    fun whatsapp_location_shares_are_suppressed() {
        assertTrue(LocationShareFilter.isLocationShare("Location", "Ramesh"))
        assertTrue(LocationShareFilter.isLocationShare("Live location", "Ramesh"))
        assertTrue(LocationShareFilter.isLocationShare("📍 Location", "Ramesh"))
        assertTrue(LocationShareFilter.isLocationShare("https://maps.app.goo.gl/abc123", "Ramesh"))
        assertTrue(LocationShareFilter.isLocationShare("", "Ramesh shared a location"))
    }

    @Test
    fun ordinary_messages_mentioning_a_place_are_kept() {
        assertFalse(LocationShareFilter.isLocationShare("I will reach in 5 min", "Ramesh"))
        assertFalse(LocationShareFilter.isLocationShare("My location is near the metro", "Ramesh"))
        assertFalse(LocationShareFilter.isLocationShare("Send me the location please", "Ramesh"))
    }

    @Test
    fun system_dnd_and_auto_sms_announcements_are_not_commands() {
        assertFalse(VoiceCommandMatching.isDndCommand("Automatically Do Not Disturb is enabled"))
        assertFalse(VoiceCommandMatching.isDndCommand("Do not disturb turned on automatically"))
        assertFalse(VoiceCommandMatching.isAutoSmsCommand("Automatic SMS reply is disabled"))
        assertFalse(VoiceCommandMatching.isAutoSmsCommand("Auto SMS reply is enabled"))
    }

    @Test
    fun explicit_rider_voice_commands_still_work() {
        assertTrue(VoiceCommandMatching.isDndCommand("turn on do not disturb"))
        assertTrue(VoiceCommandMatching.isDndCommand("enable dnd"))
        assertTrue(VoiceCommandMatching.isDndCommand("do not disturb off"))
        assertTrue(VoiceCommandMatching.isAutoSmsCommand("enable auto sms reply"))
        assertTrue(VoiceCommandMatching.isAutoSmsCommand("turn off auto reply"))
    }
}

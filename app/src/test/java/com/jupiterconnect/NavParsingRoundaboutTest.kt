package com.jupiterconnect

import com.jupiterconnect.nav.NavParsing
import com.jupiterconnect.nav.NavScroll
import com.jupiterconnect.nav.RoundaboutAlternator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Roundabout exit and wording swap must work in Maps' mixed/lower/upper case. */
class NavParsingRoundaboutTest {

    @Test
    fun lowercase_roundabout_instruction_extracts_exit() {
        val parsed = NavParsing.parse(
            title = "at the roundabout, take the 2nd exit onto mg road",
            text = "", bigText = "", subText = "",
        )
        assertTrue(parsed.maneuver.startsWith("EXIT 2"))
        assertEquals(com.jupiterconnect.nav.Pictograms.ROUNDABOUT, parsed.pictogram)
    }

    @Test
    fun all_caps_and_title_case_instructions_extract_exit() {
        val upper = NavParsing.parse(
            title = "AT THE ROUNDABOUT, TAKE THE THIRD EXIT ONTO NH44",
            text = "", bigText = "", subText = "",
        )
        assertTrue(upper.maneuver.startsWith("EXIT 3"))
        val mixed = NavParsing.parse(
            title = "At the roundabout, take exit 4",
            text = "", bigText = "", subText = "",
        )
        assertTrue(mixed.maneuver.startsWith("EXIT 4"))
    }

    @Test
    fun exit_number_in_a_separate_notification_field_still_counts() {
        val parsed = NavParsing.parse(
            title = "at the roundabout",
            text = "take the second exit",
            bigText = "", subText = "",
        )
        assertTrue(parsed.maneuver.startsWith("EXIT 2"))
    }

    @Test
    fun alternator_swaps_between_exit_and_roundabout_word_every_2_5s() {
        val alt = RoundaboutAlternator()
        val line = "EXIT 2 - MG Road"
        assertEquals(line, alt.shownLine(line, 0L))
        assertEquals(line, alt.shownLine(line, 2_000L))
        // On the word phase the exit number is still on screen.
        val word = alt.shownLine(line, 2_600L)
        assertEquals("AT ROUNDABOUT 2", word)
        assertTrue(word.length <= NavScroll.WIDTH)
        assertEquals(line, alt.shownLine(line, 5_200L))
    }

    @Test
    fun exit_detection_is_case_insensitive() {
        assertTrue(RoundaboutAlternator.isExitLine("exit 2 - mg road"))
        assertTrue(RoundaboutAlternator.isExitLine("EXIT 2 - MG Road"))
    }
}

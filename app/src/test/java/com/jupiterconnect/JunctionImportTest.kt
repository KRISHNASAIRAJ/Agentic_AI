package com.jupiterconnect

import com.jupiterconnect.session.parseJunctionLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JunctionImportTest {

    @Test
    fun export_format_keeps_the_name() {
        val parsed = parseJunctionLine("Wipro Circle, 17.425600, 78.340500")
        assertEquals("Wipro Circle", parsed!!.first)
        assertEquals(17.4256, parsed.second, 0.000001)
        assertEquals(78.3405, parsed.third, 0.000001)
    }

    @Test
    fun bare_google_maps_pair_gets_a_coordinate_name() {
        val parsed = parseJunctionLine("17.4268, 78.3357")
        assertEquals("Signal 17.4268, 78.3357", parsed!!.first)
        assertEquals(17.4268, parsed.second, 0.000001)
        assertEquals(78.3357, parsed.third, 0.000001)
    }

    @Test
    fun maps_link_uses_the_place_pin_not_the_viewport() {
        val link = "https://www.google.com/maps/@17.4000,78.3000,15z/" +
            "data=!4m5!3m4!1s0x0:0x0!8m2!3d17.4268!4d78.3357"
        val parsed = parseJunctionLine(link)!!
        assertEquals(17.4268, parsed.second, 0.000001)
        assertEquals(78.3357, parsed.third, 0.000001)
    }

    @Test
    fun maps_share_link_with_q_parameter_is_read() {
        val parsed = parseJunctionLine("https://maps.google.com/?q=17.4268,78.3357")!!
        assertEquals(17.4268, parsed.second, 0.000001)
        assertEquals(78.3357, parsed.third, 0.000001)
    }

    @Test
    fun out_of_range_or_garbage_lines_are_rejected() {
        assertNull(parseJunctionLine("200.0, 78.3357"))
        assertNull(parseJunctionLine("no coordinates here"))
        assertNull(parseJunctionLine("0.0, 0.0"))
        assertNull(parseJunctionLine(""))
    }
}

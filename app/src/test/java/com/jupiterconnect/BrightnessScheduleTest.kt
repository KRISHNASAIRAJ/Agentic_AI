package com.jupiterconnect

import com.jupiterconnect.session.BrightnessSchedule
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class BrightnessScheduleTest {
    private val ist = TimeZone.getTimeZone("Asia/Kolkata")

    private fun at(hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(ist).apply {
            clear()
            set(2027, Calendar.JANUARY, 1, hour, minute, 0)
        }.timeInMillis

    @Test
    fun day_is_maximum_from_6am_to_6pm() {
        assertEquals(BrightnessSchedule.NIGHT_LEVEL, BrightnessSchedule.levelAt(at(5, 59)))
        assertEquals(BrightnessSchedule.DAY_LEVEL, BrightnessSchedule.levelAt(at(6, 0)))
        assertEquals(BrightnessSchedule.DAY_LEVEL, BrightnessSchedule.levelAt(at(12, 30)))
        assertEquals(BrightnessSchedule.DAY_LEVEL, BrightnessSchedule.levelAt(at(17, 59)))
    }

    @Test
    fun night_is_three_of_five_after_6pm_and_before_6am() {
        assertEquals(BrightnessSchedule.NIGHT_LEVEL, BrightnessSchedule.levelAt(at(18, 0)))
        assertEquals(BrightnessSchedule.NIGHT_LEVEL, BrightnessSchedule.levelAt(at(23, 59)))
        assertEquals(BrightnessSchedule.NIGHT_LEVEL, BrightnessSchedule.levelAt(at(0, 1)))
        assertEquals("day", BrightnessSchedule.period(at(8, 0)))
        assertEquals("night", BrightnessSchedule.period(at(20, 0)))
    }
}

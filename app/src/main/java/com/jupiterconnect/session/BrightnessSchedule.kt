package com.jupiterconnect.session

import java.util.Calendar
import java.util.TimeZone

/**
 * Automatic cluster backlight schedule.
 *
 * Day is 06:00-18:00 IST at maximum level 5; night uses level 3. The cluster
 * accepts five slider levels in this app, so "3/5" is represented directly.
 */
object BrightnessSchedule {
    const val DAY_START_HOUR = 6
    const val NIGHT_START_HOUR = 18
    const val DAY_LEVEL = 5
    const val NIGHT_LEVEL = 3

    private val IST: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    fun isDay(atMs: Long = System.currentTimeMillis()): Boolean {
        val hour = calendar(atMs).get(Calendar.HOUR_OF_DAY)
        return hour >= DAY_START_HOUR && hour < NIGHT_START_HOUR
    }

    fun levelAt(atMs: Long = System.currentTimeMillis()): Int =
        if (isDay(atMs)) DAY_LEVEL else NIGHT_LEVEL

    fun period(atMs: Long = System.currentTimeMillis()): String =
        if (isDay(atMs)) "day" else "night"

    private fun calendar(atMs: Long): Calendar =
        Calendar.getInstance(IST).apply { timeInMillis = atMs }
}

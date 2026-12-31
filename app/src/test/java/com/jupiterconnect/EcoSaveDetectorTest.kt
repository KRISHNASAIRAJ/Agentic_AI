package com.jupiterconnect

import com.jupiterconnect.protocol.Telemetry
import com.jupiterconnect.session.EcoSaveDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TVS Jupiter 125 manual (§7 intelliGO): the TFT's "Fuel Saver Mode 7 s"
 * countdown runs while the engine is still ON (burns idle fuel); only the ISS
 * stop after it burns none.
 */
class EcoSaveDetectorTest {

    private fun movingFrame(): Telemetry = Telemetry(
        ignitionOn = true, speedKmh = 30, engineTempC = 82, rpm = 4500,
    )

    private fun idleFrame(rpm: Int = 1500): Telemetry = Telemetry(
        ignitionOn = true, speedKmh = 0, engineTempC = 82, rpm = rpm,
    )

    @Test
    fun seven_second_countdown_is_engine_on_idle_fuel() {
        val tracker = EcoSaveDetector.Tracker()
        var now = 0L
        // Arm: warmed engine and speed > 5 km/h.
        tracker.onFrame(movingFrame(), 1_000L, now)
        now += 1_000L

        var engineOnMs = 0L
        var countdownMs = 0L
        repeat(7) {
            now += 1_000L
            val s = tracker.onFrame(idleFrame(), 1_000L, now)
            assertEquals(EcoSaveDetector.Phase.COUNTDOWN, s.phase)
            engineOnMs += s.engineOnIdleMs
            countdownMs += s.countdownMs
            assertEquals(0L, s.engineOffMs)
            assertFalse(s.stopStarted)
        }
        assertEquals(7_000L, engineOnMs)
        assertEquals(7_000L, countdownMs)
    }

    @Test
    fun low_rpm_before_countdown_ends_does_not_count_as_iss_stop() {
        val tracker = EcoSaveDetector.Tracker()
        var now = 0L
        tracker.onFrame(movingFrame(), 1_000L, now)
        now += 1_000L
        // A single low-RPM blip at 2 s is not an intelliGO stop; the manual's
        // countdown still has 5 s to run and the engine is burning fuel.
        val early = tracker.onFrame(idleFrame(rpm = 0), 1_000L, now + 1_000L)
        assertEquals(EcoSaveDetector.Phase.COUNTDOWN, early.phase)
        assertEquals(1_000L, early.engineOnIdleMs)
        assertFalse(early.stopStarted)
    }

    @Test
    fun engine_off_after_countdown_excludes_idle_fuel_until_restart() {
        val tracker = EcoSaveDetector.Tracker()
        var now = 0L
        tracker.onFrame(movingFrame(), 1_000L, now)
        now += 1_000L
        repeat(7) {
            now += 1_000L
            tracker.onFrame(idleFrame(), 1_000L, now)
        }
        // Countdown ends and RPM drops: intelliGO stops the engine.
        now += 1_000L
        val stop = tracker.onFrame(idleFrame(rpm = 0), 1_000L, now)
        assertEquals(EcoSaveDetector.Phase.ISS_STOPPED, stop.phase)
        assertTrue(stop.stopStarted)
        assertEquals(0L, stop.engineOnIdleMs)

        now += 1_000L
        val stopped = tracker.onFrame(idleFrame(rpm = 0), 1_000L, now)
        assertEquals(EcoSaveDetector.Phase.ISS_STOPPED, stopped.phase)
        assertEquals(1_000L, stopped.engineOffMs)
        assertFalse(stopped.stopStarted)

        // Brake + throttle blip restarts the engine: idle fuel resumes.
        now += 1_000L
        val restarted = tracker.onFrame(idleFrame(), 1_000L, now)
        assertEquals(EcoSaveDetector.Phase.IDLE_ENGINE_ON, restarted.phase)
        assertEquals(1_000L, restarted.engineOnIdleMs)
    }

    @Test
    fun cold_engine_never_arms_intelligo_so_all_idle_burns_fuel() {
        val tracker = EcoSaveDetector.Tracker()
        val cold = Telemetry(ignitionOn = true, speedKmh = 30, engineTempC = 40, rpm = 3000)
        tracker.onFrame(cold, 1_000L, 0L)
        val s = tracker.onFrame(idleFrame(), 1_000L, 1_000L)
        assertEquals(EcoSaveDetector.Phase.IDLE_ENGINE_ON, s.phase)
        assertEquals(0L, s.countdownMs)
        assertEquals(1_000L, s.engineOnIdleMs)
    }

    @Test
    fun moving_resets_idle_and_ignition_off_resets_arm_state() {
        val tracker = EcoSaveDetector.Tracker()
        tracker.onFrame(movingFrame(), 1_000L, 0L)
        tracker.onFrame(idleFrame(), 1_000L, 1_000L)
        assertEquals(
            EcoSaveDetector.Phase.CRUISING,
            tracker.onFrame(movingFrame(), 1_000L, 2_000L).phase)
        tracker.onFrame(Telemetry(ignitionOn = false), 1_000L, 3_000L)
        assertEquals(
            EcoSaveDetector.Phase.IDLE_ENGINE_ON,
            tracker.onFrame(idleFrame(), 1_000L, 4_000L).phase)
    }
}

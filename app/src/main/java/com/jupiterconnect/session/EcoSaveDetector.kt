package com.jupiterconnect.session

import com.jupiterconnect.protocol.Telemetry

/**
 * TVS Jupiter 125 "TVS intelliGO" / EcoSave fuel-saver mode, from the owner's
 * manual (Rev 3, 2026-01-06, §7 "TVS intelliGO indicator" and "Prolonged idling"):
 *
 *  - intelliGO arms only when its switch is on, the engine is warmed up and the
 *    vehicle has been above 5 km/h.
 *  - When the scooter stops, the 'A' lamp glows for 5 s, then blinks while the
 *    TFT shows a "Fuel Saver Mode 7 s" countdown. The engine is STILL RUNNING
 *    during that countdown, so all of it burns idle fuel.
 *  - When the countdown ends the engine stops (ISS). It restarts on brake +
 *    throttle blip within 5 min; otherwise intelliGO deactivates.
 *  - With intelliGO off, the power-mode lamp blinks after ~20 s of idling to
 *    warn that fuel is being wasted - that idle time also burns fuel.
 *
 * This tracker separates the engine-on countdown/warning phases from the
 * engine-off ISS stop so idle fuel is charged only while the engine runs.
 * Pure and clock-injected for deterministic unit tests.
 */
object EcoSaveDetector {
    const val COUNTDOWN_MS = 7_000L
    const val LAMP_GLOW_MS = 5_000L
    const val POWER_BLINK_IDLE_MS = 20_000L
    const val WARM_ENGINE_C = 57
    const val ARM_SPEED_KMH = 5
    const val ENGINE_OFF_RPM = 500
    /** Tolerance around the 7 s countdown for the first low-RPM frame. */
    const val COUNTDOWN_TOLERANCE_MS = 1_500L

    enum class Phase { CRUISING, IDLE_ENGINE_ON, COUNTDOWN, ISS_STOPPED }

    data class Sample(
        val phase: Phase,
        val engineOnIdleMs: Long = 0L,
        val engineOffMs: Long = 0L,
        val countdownMs: Long = 0L,
        val stopStarted: Boolean = false,
    )

    class Tracker {
        private var armed = false
        private var idleStartMs = 0L
        private var stopped = false

        fun reset() {
            armed = false
            idleStartMs = 0L
            stopped = false
        }

        /**
         * Observe one primary (0x10) frame while the ignition is on.
         * [dtMs] is the elapsed time since the previous primary frame.
         */
        fun onFrame(t: Telemetry, dtMs: Long, nowMs: Long): Sample {
            if (!t.ignitionOn) {
                reset()
                return Sample(Phase.CRUISING)
            }
            if (t.speedKmh > ARM_SPEED_KMH) {
                // Both manual arming conditions must be met while riding:
                // warmed engine and speed above 5 km/h. Stationary frames
                // never arm intelliGO on their own.
                if (t.engineTempC >= WARM_ENGINE_C) armed = true
                idleStartMs = 0L
                stopped = false
                return Sample(Phase.CRUISING)
            }
            if (t.speedKmh > 1) return Sample(Phase.CRUISING)

            if (idleStartMs == 0L) idleStartMs = nowMs
            val idleElapsed = (nowMs - idleStartMs).coerceAtLeast(0L)
            val engineStoppedByRpm = t.rpm in 0 until ENGINE_OFF_RPM

            if (stopped) {
                if (!engineStoppedByRpm) {
                    // Brake + throttle blip restarted the engine: new idle
                    // interval begins, and the ISS stop is closed.
                    idleStartMs = nowMs
                    stopped = false
                    return Sample(Phase.IDLE_ENGINE_ON, engineOnIdleMs = dtMs)
                }
                return Sample(Phase.ISS_STOPPED, engineOffMs = dtMs)
            }

            // The countdown burns fuel: the engine only cuts at its end.
            if (armed && idleElapsed >= COUNTDOWN_MS - COUNTDOWN_TOLERANCE_MS &&
                engineStoppedByRpm
            ) {
                stopped = true
                return Sample(Phase.ISS_STOPPED, stopStarted = true)
            }
            val countdown = armed && idleElapsed < COUNTDOWN_MS
            return Sample(
                phase = if (countdown) Phase.COUNTDOWN else Phase.IDLE_ENGINE_ON,
                engineOnIdleMs = dtMs,
                countdownMs = if (countdown) dtMs else 0L,
            )
        }
    }
}

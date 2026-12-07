package com.jupiterconnect.session

import com.jupiterconnect.protocol.Telemetry
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Cold-start warm-up phases shown on the Home tab. */
enum class WarmupPhase { STARTING, WARMING, READY }

data class WarmupState(
    val phase: WarmupPhase = WarmupPhase.READY,
    val cold: Boolean = false,
    val progress: Int = 100,
    val targetC: Int = 0,
    val startTemp: Int = 0,
    val ambientC: Int = 0,
    /** Live engine temperature, so callers can double-check a READY claim. */
    val engineTempC: Int = 0,
    val slopeCPerMin: Double = 0.0,
    val message: String = "Engine off",
    /** False while the cluster sends no temperature data (all readings 0). */
    val hasEngineData: Boolean = false,
    /** IST day (yyyy-MM-dd) the warm-up last completed; "" if never today. */
    val completedDay: String = "",
)

/**
 * Tracks warm-up to a target engine temperature. READY is only reached once
 * the engine actually gets up to temperature — a merely warm-looking start
 * must never claim "ready" (and fire the daily "READY TO GO" dash notice)
 * while the engine is still below the target.
 */
class ColdStartTracker(
    /**
     * Live source of the persisted completion day (local prefs / cloud
     * restore). Consulted on every frame, not only at seeding: after an
     * update the tracker can be created - and frames start arriving -
     * before the cloud restore lands, and a stale in-memory "" must not
     * restart today's sequence when prefs/cloud already say "done today".
     * First parameter so existing trailing-lambda constructions still bind
     * to [nowMs].
     */
    private val completedDayProvider: () -> String = { "" },
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private var phase = WarmupPhase.READY
    private var cold = false
    private var runStartMs = 0L
    private var lastRunMs = 0L
    private var startTemp = 0
    private var ambient = 0
    private var target = 0
    private var lastSampleMs = 0L
    private var lastSlope = 0.0
    private val samples = ArrayDeque<Pair<Long, Int>>()

    /** Loaded from / saved to prefs so a missed shutdown does not reset a session. */
    fun setLastRunMs(value: Long) { lastRunMs = value }
    fun getLastRunMs(): Long = lastRunMs

    private var completedDay = ""
    /**
     * Day whose completion was invalidated this session because the engine
     * cooled below target again (rider-reported: card showed 100% READY at
     * 40°C with a 57°C target). The persisted day must not be re-applied
     * within this session once invalidated.
     */
    private var invalidatedDay = ""

    /** Restored from local prefs / cloud app-state at startup. */
    fun setCompletedDay(value: String) { completedDay = value }

    private fun todayIst(now: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.format(java.util.Date(now))

    fun update(t: Telemetry): WarmupState {
        val now = nowMs()
        val engineOn = t.rpm >= RUN_RPM || t.speedKmh >= 1
        // The cluster reports every temperature as 0 until it has sent a real
        // engine frame. Starting a session from those zeros produced
        // "Warm start, ready · target 0°C start 0°C ambient 0°C", which is
        // misleading. Wait for real readings before claiming a phase.
        if (t.engineTempC <= 0 || t.intakeTempC <= 0) {
            return WarmupState(
                message = if (engineOn) "No engine data" else "Engine off",
                hasEngineData = false,
            )
        }
        if (!engineOn) return snapshot(t, engineOn = false)

        // Completed earlier today (restored from prefs/cloud after an update
        // or restart): never re-run the cold-start sequence the same day.
        // Re-check the persisted day live (see completedDayProvider) so a
        // tracker seeded too early still picks up today's completion.
        val today = todayIst(now)
        if (completedDay != today && invalidatedDay != today) {
            val persistedDay = completedDayProvider()
            if (persistedDay.isNotBlank()) completedDay = persistedDay
        }
        if (completedDay == today && today.isNotBlank()) {
            if (t.engineTempC >= TARGET_C) {
                // Still hot: today's completion stands (update/restart safe).
                phase = WarmupPhase.READY
                cold = false
                target = TARGET_C
                ambient = t.intakeTempC
                startTemp = t.engineTempC
                lastRunMs = now
                return snapshot(t, engineOn = true)
            }
            // Engine has cooled below target again since completion: the
            // card must not claim 100% READY. Invalidate today for this
            // session and fall through to a fresh warm-up from the current
            // temperature.
            invalidatedDay = today
            completedDay = ""
        }

        val gap = if (lastRunMs == 0L) null else now - lastRunMs
        if (gap == null || gap > SESSION_GAP_MS) startSession(t, now, gap)
        lastRunMs = now

        if (phase != WarmupPhase.READY) advance(t, now)
        return snapshot(t, engineOn = true)
    }

    private fun startSession(t: Telemetry, now: Long, gapMs: Long?) {
        ambient = t.intakeTempC
        startTemp = t.engineTempC
        runStartMs = now
        samples.clear()
        lastSampleMs = 0L
        lastSlope = 0.0
        // Kept for the "COLD / WARM" label only; it no longer decides readiness.
        cold = (startTemp - ambient) <= COLD_DELTA_C &&
            (gapMs == null || gapMs >= MIN_COLD_GAP_MS)
        // The cluster's warm-up target is a fixed 57°C (not ambient-relative).
        target = TARGET_C
        // Only a genuinely hot engine (already at or above the target) is ready
        // at once. Anything below the target must warm up first — the old
        // "warm start -> instant READY" shortcut showed ready at 38°C with a
        // 57°C target and sent "READY TO GO" to the cluster prematurely.
        phase = if (startTemp >= target) WarmupPhase.READY else WarmupPhase.STARTING
        if (phase == WarmupPhase.READY) {
            completedDay = todayIst(now)
            invalidatedDay = ""
        }
    }

    private fun advance(t: Telemetry, now: Long) {
        val elapsed = now - runStartMs
        if (now - lastSampleMs >= SAMPLE_MS) {
            samples.addLast(now to t.engineTempC)
            lastSampleMs = now
            while (samples.isNotEmpty() && now - samples.first().first > SLOPE_WINDOW_MS) {
                samples.removeFirst()
            }
        }
        lastSlope = slopeCPerMin()
        phase = if (elapsed < STARTING_MS) WarmupPhase.STARTING else WarmupPhase.WARMING
        // The only route to READY (besides an already-hot engine at start) is
        // the engine actually reaching the target temperature. No plateau or
        // timeout shortcut may claim "ready" before that happens.
        if (t.engineTempC >= target) {
            phase = WarmupPhase.READY
            val today = todayIst(now)
            if (completedDay != today) completedDay = today
            invalidatedDay = ""
        }
    }

    private fun slopeCPerMin(): Double {
        if (samples.size < 4) return Double.MAX_VALUE // not enough data yet
        val (t0, c0) = samples.first()
        val (t1, c1) = samples.last()
        val mins = (t1 - t0) / 60_000.0
        return if (mins <= 0) Double.MAX_VALUE else (c1 - c0) / mins
    }

    private fun snapshot(t: Telemetry, engineOn: Boolean): WarmupState {
        val span = (target - startTemp).coerceAtLeast(1)
        val progress = when {
            phase == WarmupPhase.READY -> 100
            else -> ((t.engineTempC - startTemp) * 100 / span).coerceIn(0, 99)
        }
        val gentleBreach = engineOn && phase != WarmupPhase.READY &&
            (t.rpm > HARD_RPM || t.speedKmh > GENTLE_KMH)
        val msg = when {
            !engineOn -> "Engine off"
            gentleBreach -> "Ease off, still warming"
            phase == WarmupPhase.STARTING -> "Let it idle"
            phase == WarmupPhase.WARMING -> "Ride gently, $progress% warm"
            else -> "Ready to go"
        }
        return WarmupState(
            phase = phase, cold = cold, progress = progress, targetC = target,
            startTemp = startTemp, ambientC = ambient, engineTempC = t.engineTempC,
            slopeCPerMin = if (lastSlope == Double.MAX_VALUE) 0.0 else lastSlope,
            message = msg,
            hasEngineData = true,
            completedDay = completedDay,
        )
    }

    private companion object {
        const val RUN_RPM = 500
        const val SESSION_GAP_MS = 10 * 60_000L
        const val MIN_COLD_GAP_MS = 3 * 60 * 60_000L
        const val COLD_DELTA_C = 12
        /** Fixed warm-up target temperature for this engine. */
        const val TARGET_C = 57
        // Air-cooled 124.8 cc ETFi: idle briefly, then ride gently until hot.
        const val STARTING_MS = 30_000L
        const val SAMPLE_MS = 15_000L
        const val SLOPE_WINDOW_MS = 2 * 60_000L
        const val HARD_RPM = 6000
        const val GENTLE_KMH = 40
    }
}

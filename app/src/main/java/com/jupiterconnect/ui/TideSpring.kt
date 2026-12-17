package com.jupiterconnect.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.min

/**
 * Damped spring that drives the tide water level toward a target, with the
 * slosh amplitude and wave phase that the UI Moments "Tide Progress" control
 * derives from the spring's velocity. Kept as plain maths plus snapshot state
 * so it is unit-testable and only invalidates the draw phase while it runs.
 *
 * Design adapted from the "Tide Progress" control by UI Moments
 * (https://guanmo-ai.github.io/ui-moments/), MIT License,
 * Copyright (c) 2026 guanmo-ai.
 */
internal class TideSpring(initial: Float = 0f) {
    var level by mutableFloatStateOf(initial.coerceIn(0f, 1f))
        private set
    var velocity by mutableFloatStateOf(0f)
        private set
    var slosh by mutableFloatStateOf(FLAT_SLOSH)
        private set
    var phase by mutableFloatStateOf(0f)
        private set

    /** Jump straight to the target (reduced motion, or once the spring settles). */
    fun snapTo(target: Float) {
        level = target.coerceIn(0f, 1f)
        velocity = 0f
        slosh = FLAT_SLOSH
    }

    /** Advance the spring by one frame. [dtSeconds] is clamped like the source. */
    fun step(target: Float, dtSeconds: Float) {
        val goal = target.coerceIn(0f, 1f)
        val dt = dtSeconds.coerceIn(0.001f, 0.034f)
        val acceleration = STIFFNESS * (goal - level) - DAMPING * velocity
        velocity += acceleration * dt
        level = (level + velocity * dt).coerceIn(0f, 1f)
        slosh += (FLAT_SLOSH + min(MAX_SLOSH, abs(velocity) * SLOSH_PER_SPEED) - slosh) *
            min(1f, dt * SLOSH_EASE)
        phase += dt * (PHASE_BASE + abs(velocity) * PHASE_PER_SPEED)
    }

    /** True when the level is close enough to stop the frame loop. */
    fun settledAt(target: Float): Boolean =
        abs(target.coerceIn(0f, 1f) - level) < SETTLE_LEVEL && abs(velocity) < SETTLE_SPEED

    private companion object {
        const val STIFFNESS = 46f
        const val DAMPING = 10.5f
        const val FLAT_SLOSH = 0.016f
        const val MAX_SLOSH = 0.09f
        const val SLOSH_PER_SPEED = 0.22f
        const val SLOSH_EASE = 3.2f
        const val PHASE_BASE = 2.2f
        const val PHASE_PER_SPEED = 6f
        const val SETTLE_LEVEL = 0.0004f
        const val SETTLE_SPEED = 0.002f
    }
}

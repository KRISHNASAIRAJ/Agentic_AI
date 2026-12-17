package com.jupiterconnect

import com.jupiterconnect.ui.TideSpring
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TideSpringTest {

    @Test
    fun stepsTowardTargetAndSettles() {
        val spring = TideSpring(0f)
        val target = 5f / 6f
        var frames = 0
        while (!spring.settledAt(target) && frames < 600) {
            spring.step(target, 1f / 60f)
            frames++
        }
        assertTrue("spring settles within 10 s", frames < 600)
        assertEquals(target, spring.level, 0.001f)
    }

    @Test
    fun snapJumpsImmediately() {
        val spring = TideSpring(0.2f)
        spring.snapTo(0.9f)
        assertEquals(0.9f, spring.level, 0f)
        assertEquals(0f, spring.velocity, 0f)
    }

    @Test
    fun clampsTargetAndFrameDelta() {
        val spring = TideSpring(0.5f)
        spring.step(2f, 5f)
        assertTrue(spring.level in 0f..1f)
        spring.step(-1f, 0.016f)
        assertTrue(spring.level in 0f..1f)
    }

    @Test
    fun surfaceMotionFollowsVelocity() {
        val spring = TideSpring(0f)
        spring.step(1f, 1f / 60f)
        assertTrue(spring.phase > 0f)
        assertTrue(spring.slosh >= 0.016f)
    }
}

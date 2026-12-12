package com.jupiterconnect

import com.jupiterconnect.session.PhaseEstimator
import com.jupiterconnect.session.Side
import com.jupiterconnect.session.SideRecording
import com.jupiterconnect.session.SignalColor
import com.jupiterconnect.session.TimingSample
import com.jupiterconnect.session.recorderTap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Recorder-pattern regressions: replay tap patterns a rider standing at
 * the junction would make through the real recorderTap, convert the
 * emitted segments exactly like SignalSample.toTiming, and run the
 * estimator. Cycle 120 s: A green 27 + amber 3, B at +30, C at +60, D at +90.
 */
class RecorderSimTest {

    private class Sim {
        var recs: Map<Side, SideRecording> = emptyMap()
        val bySide = mutableMapOf<Side, MutableList<TimingSample>>()

        private fun emit(side: Side, rec: SideRecording, endMs: Long) {
            val dur = endMs - rec.startMs
            if (dur < 1_000L) return
            val t = when (rec.color) {
                SignalColor.GREEN ->
                    TimingSample(rec.startMs, TimingSample.Kind.GREEN_DURATION, durationMs = dur)
                SignalColor.AMBER ->
                    TimingSample(rec.startMs, TimingSample.Kind.AMBER_START)
                SignalColor.RED ->
                    TimingSample(rec.startMs, TimingSample.Kind.RED_DURATION, durationMs = dur)
            }
            bySide.getOrPut(side) { mutableListOf() }.add(t)
        }

        fun tap(side: Side, color: SignalColor, atSec: Long) {
            val r = recorderTap(recs, side, color, atSec * 1000L)
            r.closed.forEach { emit(it.side, it.recording, it.endMs) }
            recs = r.recordings
        }

        fun stopAll(atSec: Long) {
            // Mirrors the UI: unfinished counts are discarded on stop, only
            // segments closed by taps were ever emitted.
            recs = emptyMap()
        }

        fun report(label: String) {
            for (side in Side.values()) {
                val samples = bySide[side].orEmpty()
                val m = PhaseEstimator.estimate(samples)
                println(
                    "$label $side samples=${samples.size} -> " +
                        (m?.let {
                            "cycle=${it.cycleSec} green=${it.greenSec} " +
                                "amber=${it.amberSec} red=${it.redSec} " +
                                "start=${it.greenStartSec} conf=${"%.2f".format(it.confidence)}"
                        } ?: "NULL")
                )
            }
        }
    }

    @Test
    fun guided_or_one_chip_all_colours_three_cycles() {
        val sim = Sim()
        for (k in 0..2) {
            val b = k * 120L
            sim.tap(Side.NORTH, SignalColor.GREEN, b)
            sim.tap(Side.NORTH, SignalColor.AMBER, b + 27)
            sim.tap(Side.NORTH, SignalColor.RED, b + 30)
            sim.tap(Side.NORTH, SignalColor.GREEN, b + 120)
        }
        sim.stopAll(365)
        sim.report("guidedA")
        val m = PhaseEstimator.estimate(sim.bySide[Side.NORTH].orEmpty())
        assertNotNull(m)
        assertEquals(120, m!!.cycleSec)
        assertEquals(27, m.greenSec)
        assertEquals(90, m.redSec)
        assertEquals(0, m.greenStartSec)
    }

    @Test
    fun green_only_taps_switching_sides_three_cycles() {
        val sim = Sim()
        val order = listOf(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST)
        for (k in 0 until 12) {
            sim.tap(order[k % 4], SignalColor.GREEN, (k * 30L))
        }
        sim.stopAll(360)
        sim.report("greenSwitch")
        for ((i, side) in order.withIndex()) {
            val m = PhaseEstimator.estimate(sim.bySide[side].orEmpty())
            assertNotNull("side $side", m)
            assertEquals("side $side cycle", 120, m!!.cycleSec)
            assertEquals("side $side green", 27, m.greenSec)
            assertEquals("side $side red", 90, m.redSec)
            assertEquals("side $side start", (i * 30) % 120, m.greenStartSec)
        }
    }

    @Test
    fun all_colours_switching_sides_three_cycles() {
        val sim = Sim()
        val order = listOf(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST)
        for (c in 0..2) {
            val b = c * 120L
            order.forEachIndexed { i, side ->
                val t = b + i * 30L
                sim.tap(side, SignalColor.GREEN, t)
                sim.tap(side, SignalColor.AMBER, t + 27)
                sim.tap(side, SignalColor.RED, t + 30)
            }
        }
        sim.stopAll(365)
        sim.report("allSwitch")
        for ((i, side) in order.withIndex()) {
            val m = PhaseEstimator.estimate(sim.bySide[side].orEmpty())
            assertNotNull("side $side", m)
            assertEquals("side $side cycle", 120, m!!.cycleSec)
            assertEquals("side $side green", 27, m.greenSec)
            assertEquals("side $side red", 90, m.redSec)
            assertEquals("side $side start", (i * 30) % 120, m.greenStartSec)
        }
    }

    @Test
    fun green_only_taps_one_chip_three_cycles() {
        val sim = Sim()
        sim.tap(Side.NORTH, SignalColor.GREEN, 0)
        sim.tap(Side.NORTH, SignalColor.GREEN, 120)
        sim.tap(Side.NORTH, SignalColor.GREEN, 240)
        sim.stopAll(360)
        sim.report("greenOneChip")
        // Green-only taps on one chip carry no green/red split information
        // (repeat taps are no-ops, the count runs across cycles and is
        // discarded on stop) - the guided recorder is the supported path
        // for learning a side this way; this documents the limitation.
        assertNull(PhaseEstimator.estimate(sim.bySide[Side.NORTH].orEmpty()))
    }
}

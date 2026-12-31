package com.jupiterconnect

import com.jupiterconnect.session.Junction
import com.jupiterconnect.session.Phase
import com.jupiterconnect.session.PhaseModel
import com.jupiterconnect.session.Side
import com.jupiterconnect.session.SignalCardPlan
import com.jupiterconnect.session.SignalJunctionSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalCardPlanTest {

    private fun phaseModel(greenStartSec: Int, cycleSec: Int = 120) =
        PhaseModel(cycleSec, 27, 3, cycleSec - 30, greenStartSec, 0.8f, 10)

    @Test
    fun header_matches_nav_countdown_text_without_a_junction_name() {
        // Byte-for-byte the same strings writeSignalRow() uses with Maps on.
        assertEquals("RED 12s", SignalCardPlan.header(Phase.RED, 12))
        assertEquals("GREEN 25s", SignalCardPlan.header(Phase.GREEN, 25))
        assertEquals("AMBER 3s", SignalCardPlan.header(Phase.AMBER, 3))
        assertTrue(SignalCardPlan.header(Phase.GREEN, 120).length <= 17)
    }

    @Test
    fun direction_line_shows_colour_per_arm_and_dark_for_missing_arm() {
        val models = mapOf(
            Side.NORTH to phaseModel(0), Side.EAST to phaseModel(30),
            Side.SOUTH to phaseModel(60), Side.WEST to phaseModel(90),
        )
        // t=10 s: NORTH green (E:G), EAST/S/WEST red; no colour is a dark '-'
        // when the arm does not exist (a 3-way junction).
        val line = SignalCardPlan.directionLine(models, 10_000L)
        assertEquals("N:G E:R S:R W:R", line)
        // TNGOS has no north arm: show dark/off ('-') for that lamp.
        assertEquals("N:- E:R S:R W:R",
            SignalCardPlan.directionLine(models, 10_000L, missingSide = Side.NORTH))
        assertTrue(line.length <= 17)
        assertTrue(!line.contains("TNGOS") && !line.contains("IRDAI"))
    }

    @Test
    fun selector_picks_the_nearer_junction_ahead_on_the_same_road() {
        // TNGOS (17.426957, 78.334019) and IRDAI (17.426817, 78.335719)
        // are ~170 m apart east-west. Riding east towards IRDAI from just
        // west of TNGOS: TNGOS is ahead first, then IRDAI after passing it.
        val tngos = Junction("17.4270,78.3340", "TNGOS",
            17.426957, 78.334019, seeded = true, createdAtMs = 0L,
            missingSide = Side.NORTH)
        val irdai = Junction("17.4268,78.3357", "IRDAI Junction",
            17.426817, 78.335719, seeded = true, createdAtMs = 0L,
            missingSide = Side.SOUTH)
        val list = listOf(tngos, irdai)
        val eligible = { _: Junction, _: Double -> true }
        // 80 m west of TNGOS heading east: TNGOS is the next signal.
        assertEquals("17.4270,78.3340",
            SignalJunctionSelector.select(17.426957, 78.333075, 90f, list, eligible)?.id)
        // 60 m past TNGOS (TNGOS now behind): IRDAI is the next signal,
        // never skipped in favour of an unmodelled junction's neighbour.
        assertEquals("17.4268,78.3357",
            SignalJunctionSelector.select(17.426957, 78.334723, 90f, list, eligible)?.id)
        // Riding west from between them: TNGOS is ahead again.
        assertEquals("17.4270,78.3340",
            SignalJunctionSelector.select(17.426817, 78.335119, 270f, list, eligible)?.id)
    }

    @Test
    fun selector_ignores_junctions_off_heading_and_keeps_current_on_jitter() {
        val ahead = Junction("j1", "Ahead", 17.4270, 78.3340,
            seeded = true, createdAtMs = 0L)
        val side = Junction("j2", "Side street", 17.4270, 78.3345,
            seeded = true, createdAtMs = 0L)
        val eligible = { _: Junction, _: Double -> true }
        assertEquals("j1", SignalJunctionSelector.select(
            17.4270, 78.3320, 90f, listOf(ahead, side), eligible)?.id)
        // With two close candidates, stickiness prevents a flip on noise.
        val near1 = Junction("n1", "N1", 17.4270, 78.3340,
            seeded = true, createdAtMs = 0L)
        val near2 = Junction("n2", "N2", 17.4270, 78.3341,
            seeded = true, createdAtMs = 0L)
        assertEquals("n1", SignalJunctionSelector.select(
            17.4270, 78.3330, 90f, listOf(near1, near2), eligible,
            currentJunctionId = "n1")?.id)
    }
}

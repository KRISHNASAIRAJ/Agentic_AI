package com.jupiterconnect.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalMovementPolicyTest {
    @Test
    fun classifiesFreeLeftConservatively() {
        assertEquals(
            SignalTurnKind.FREE_LEFT,
            SignalMovementPolicy.classify("Free left onto Road 36"),
        )
        assertEquals(
            SignalTurnKind.FREE_LEFT,
            SignalMovementPolicy.classify("Take the left slip lane"),
        )
        // Ordinary keep-left is not treated as a free-left phase.
        assertEquals(
            SignalTurnKind.SLIGHT_LEFT,
            SignalMovementPolicy.classify("Keep left at the fork"),
        )
    }

    @Test
    fun classifiesTurnsAndUTurn() {
        assertEquals(SignalTurnKind.RIGHT, SignalMovementPolicy.classify("Turn right onto MG Road"))
        assertEquals(SignalTurnKind.LEFT, SignalMovementPolicy.classify("Turn left"))
        assertEquals(SignalTurnKind.U_TURN, SignalMovementPolicy.classify("Make a U-turn"))
    }

    @Test
    fun freeLeftHeaderNeverShowsNormalLeftCountdown() {
        val header = SignalMovementPolicy.header(SignalTurnKind.FREE_LEFT, "RED", 34)
        assertTrue(header.startsWith("S "))
        assertTrue(header.contains("34s"))
        assertEquals("FREE LEFT", SignalMovementPolicy.header(SignalTurnKind.FREE_LEFT, null, 0))
    }
}

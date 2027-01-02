package com.jupiterconnect.nav

/** Intended movement through an approaching junction, from Maps maneuver data. */
enum class SignalTurnKind {
    STRAIGHT,
    LEFT,
    RIGHT,
    SLIGHT_LEFT,
    SLIGHT_RIGHT,
    U_TURN,
    ROUNDABOUT,
    FREE_LEFT,
    UNKNOWN,
}

/**
 * Pure movement classification/display policy for signal countdowns.
 *
 * Free-left/slip-lane moves must never show a normal left-red countdown. They
 * use the straight-through phase when a model exists, otherwise a static
 * `FREE LEFT` line.
 */
object SignalMovementPolicy {
    fun classify(title: String?, pictogram: Int? = null): SignalTurnKind {
        val text = title.orEmpty().lowercase()
        if (text.isBlank() && pictogram == null) return SignalTurnKind.UNKNOWN

        if (text.contains("free left") ||
            text.contains("left slip") ||
            (text.contains("slip lane") && text.contains("left"))
        ) {
            return SignalTurnKind.FREE_LEFT
        }
        if (text.contains("u-turn") || text.contains("uturn") ||
            pictogram == Pictograms.U_TURN
        ) {
            return SignalTurnKind.U_TURN
        }
        if (text.contains("roundabout") || pictogram == Pictograms.ROUNDABOUT) {
            return SignalTurnKind.ROUNDABOUT
        }
        if (text.contains("slight left") || text.contains("keep left") ||
            text.contains("left fork")
        ) {
            // "keep left" can be a slip/free-left instruction, but without an
            // explicit free/slip phrase we only classify it as slight-left.
            return SignalTurnKind.SLIGHT_LEFT
        }
        if (text.contains("slight right") || text.contains("keep right") ||
            text.contains("right fork")
        ) {
            return SignalTurnKind.SLIGHT_RIGHT
        }
        if (text.contains("turn left") || text.contains(" left")) {
            return SignalTurnKind.LEFT
        }
        if (text.contains("turn right") || text.contains(" right")) {
            return SignalTurnKind.RIGHT
        }
        if (text.contains("straight") || text.contains("continue") ||
            pictogram == Pictograms.CONTINUE_STRAIGHT
        ) {
            return SignalTurnKind.STRAIGHT
        }
        return SignalTurnKind.UNKNOWN
    }

    fun header(kind: SignalTurnKind, phaseName: String?, secondsLeft: Int): String {
        val phase = phaseName?.uppercase().orEmpty()
        return when (kind) {
            SignalTurnKind.FREE_LEFT ->
                if (phase.isNotBlank()) "S $phase ${secondsLeft}s".take(17)
                else "FREE LEFT"
            SignalTurnKind.LEFT, SignalTurnKind.SLIGHT_LEFT ->
                if (phase.isNotBlank()) "L $phase ${secondsLeft}s".take(17)
                else "LEFT"
            SignalTurnKind.RIGHT, SignalTurnKind.SLIGHT_RIGHT ->
                if (phase.isNotBlank()) "R $phase ${secondsLeft}s".take(17)
                else "RIGHT"
            else -> if (phase.isNotBlank()) "$phase ${secondsLeft}s".take(17) else ""
        }
    }
}

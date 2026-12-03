package com.jupiterconnect.session

/**
 * Total travel time for a ride, independent of the clock time it started.
 *
 * The ride record's end - start is authoritative (the same duration the Rides
 * screen uses). When `endedAt` is missing, the stored duration/sample total is
 * used instead. Nothing is shown when neither is usable.
 */
object RideDurationFormatter {
    fun format(startMs: Long?, endMs: Long?, fallbackDurationMs: Long? = null): String {
        val elapsedMs = when {
            startMs != null && endMs != null && endMs >= startMs -> endMs - startMs
            fallbackDurationMs != null && fallbackDurationMs > 0L -> fallbackDurationMs
            else -> return "--"
        }
        if (elapsedMs <= 0L) return "--"
        val minutes = elapsedMs / 60_000L
        return when {
            minutes < 1L -> "<1 min"
            minutes < 60L -> "$minutes min"
            else -> "%dh %02dm".format(minutes / 60L, minutes % 60L)
        }
    }
}

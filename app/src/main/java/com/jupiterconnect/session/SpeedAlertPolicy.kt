package com.jupiterconnect.session

/**
 * Pure timing policy for the cluster high-speed alert.
 *
 * One 3-4 s alert fires on crossing. While the rider keeps riding at or above
 * the limit, the same short alert repeats every 20 s. Dropping clearly below
 * the limit re-arms so the next crossing alerts immediately.
 */
object SpeedAlertPolicy {
    /** Re-arm as soon as speed is below the limit; 2 s debounce stops flicker. */
    const val HYSTERESIS_KMH = 0
    const val REPEAT_MS = 20_000L
    const val CROSSING_DEBOUNCE_MS = 2_000L

    data class Decision(
        val fire: Boolean,
        val active: Boolean,
        val lastAlertMs: Long,
    )

    fun evaluate(
        active: Boolean,
        speedKmh: Int,
        limitKmh: Int,
        nowMs: Long,
        lastAlertMs: Long,
    ): Decision {
        if (limitKmh <= 0) return Decision(false, false, lastAlertMs)
        if (active) {
            if (speedKmh < limitKmh - HYSTERESIS_KMH) {
                return Decision(false, false, lastAlertMs)
            }
            if (speedKmh >= limitKmh && nowMs - lastAlertMs >= REPEAT_MS) {
                return Decision(true, true, nowMs)
            }
            return Decision(false, true, lastAlertMs)
        }
        if (speedKmh <= 0 || speedKmh < limitKmh ||
            nowMs - lastAlertMs < CROSSING_DEBOUNCE_MS
        ) {
            return Decision(false, false, lastAlertMs)
        }
        return Decision(true, true, nowMs)
    }
}

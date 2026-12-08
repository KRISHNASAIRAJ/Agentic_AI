package com.jupiterconnect.transport

/**
 * How a dropped cluster link is recovered.
 *
 * A direct connect (`autoConnect = false`) is fast when the cluster is
 * advertising right now, but Android gives it a single ~30 s timeout and
 * then fails; after that the app must wait, wake the CPU and redial, and a
 * screen-off Doze freeze can pause that loop entirely.
 *
 * An auto connect (`autoConnect = true`) hands the search to the Bluetooth
 * controller: it scans in the background (screen off included), has no
 * timeout, and reconnects the moment the cluster reappears - no wake lock,
 * no app-side timer to freeze. It is slower for the very first link-up and
 * needs the device bonded or cached, which the service already ensures.
 *
 * So recovery is hybrid: two quick direct attempts cover the common
 * transient fade (reconnect in seconds), then one pending auto connect
 * waits indefinitely for the bike to return. Pure logic - no Android
 * types - so the decision is unit-testable.
 */
object ReconnectPolicy {

    enum class Mode { DIRECT, AUTO }

    /** Direct attempts before handing the search to the controller. */
    const val DIRECT_ATTEMPTS = 2

    /** Delays before direct attempt 1 and 2 (indexed by attempt, 0-based). */
    val DIRECT_DELAYS_MS = longArrayOf(2_000L, 5_000L)

    /** Recycle a pending auto connect after this long with no link-up. */
    const val AUTO_RECYCLE_MS = 600_000L

    /** Consecutive failed keepalive writes that mean the TX path is dead. */
    const val TX_FAILURE_LIMIT = 8

    fun modeForAttempt(attempt: Int): Mode =
        if (attempt < DIRECT_ATTEMPTS) Mode.DIRECT else Mode.AUTO

    /** Delay before a direct retry, or null when the attempt should use AUTO. */
    fun directDelayMs(attempt: Int): Long? {
        if (modeForAttempt(attempt) != Mode.DIRECT) return null
        return DIRECT_DELAYS_MS.getOrElse(attempt.coerceAtLeast(0)) { DIRECT_DELAYS_MS.last() }
    }

    /** True once this many keepalive writes in a row were rejected by the stack. */
    fun txDead(consecutiveFailures: Int): Boolean =
        consecutiveFailures >= TX_FAILURE_LIMIT
}

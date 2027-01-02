package com.jupiterconnect.session

/**
 * Cluster-reported trip mileage (km/L), decoded from the 0x19 ECONOMY frame's
 * average-fuel-economy byte (TVS Connect / TVSRide dex-verified layout, and
 * the Jupiter 125 TFT manual's "Avg. Fuel Economy" / "Trip mileage" readout).
 *
 * The byte is valid only in a plausible 125 cc scooter range; the cluster
 * briefly reports 0 at ignition-off and while warming up. Within one ride the
 * last plausible value wins, so a momentary zero or a noisy frame never wipes
 * the dash's mileage. No manual fuel/distance estimate is substituted: if the
 * cluster never reported a value, the ride stores 0 and the UI hides it.
 */
object ClusterMileage {
    const val MIN_KMPL = 10
    const val MAX_KMPL = 120

    fun valid(kmpl: Int): Boolean = kmpl in MIN_KMPL..MAX_KMPL

    /** Fold one raw 0x19 economy byte into the current ride's captured mileage. */
    fun capture(currentKmpl: Int, rawKmpl: Int, rideActive: Boolean): Int =
        if (rideActive && valid(rawKmpl)) rawKmpl else currentKmpl

    /** Value stored on a saved ride: cluster reading only, never a manual guess. */
    fun forRide(capturedKmpl: Int): Int = if (valid(capturedKmpl)) capturedKmpl else 0
}

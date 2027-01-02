package com.jupiterconnect.traffic

/**
 * Place label for the cluster's weather row.
 *
 * The dash renders punctuation as spaces, so raw coordinates used to appear as
 * "Near 17 43159 78". This resolves a readable place first and, when Android
 * reverse geocoding is unavailable, falls back to the same city used for the
 * weather fetch. It never returns latitude/longitude, and an empty result is
 * only used when no place is known at all (the dash clears the row for it).
 */
object ClusterPlace {
    fun label(reversedName: String?, fallbackCity: String?): String {
        // The digit guard must match buildLocationFrame's: a name it would
        // blank (coordinates, plot-number strings) must fall back to the
        // city here, or the weather place row goes out empty.
        reversedName?.trim()
            ?.takeIf { it.isNotBlank() && it.any(Char::isLetter) &&
                !com.jupiterconnect.protocol.isPlusCodeText(it) &&
                !com.jupiterconnect.protocol.isCoordinateLikeText(it) }?.let { return it }
        fallbackCity?.trim()?.takeIf { it.isNotBlank() && it.any(Char::isLetter) }?.let { return it }
        return ""
    }
}

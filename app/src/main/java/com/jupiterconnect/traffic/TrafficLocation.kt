package com.jupiterconnect.traffic

/** A city with fixed coordinates, used as the weather fallback. */
data class WeatherCity(val name: String, val lat: Double, val lon: Double)

/**
 * Only Hyderabad is kept as a fixed fallback location. Live weather prefers the
 * scooter's last-parked coordinates; this is used only when none are available.
 */
object Cities {
    val HYDERABAD = WeatherCity("Hyderabad", 17.3850, 78.4867)

    val list: List<WeatherCity> = listOf(HYDERABAD)

    fun byName(name: String?): WeatherCity = HYDERABAD
}

/**
 * One piece of location evidence considered for a weather fetch.
 * [fixTimeMs] is the fix's own timestamp (Location.time); 0 means the source
 * has no fix time (parked spot, fallback city). [accuracyM] 0 = unknown.
 */
data class LocationEvidence(
    val lat: Double,
    val lon: Double,
    val fixTimeMs: Long,
    val accuracyM: Float,
    val source: String,
    /** Heading/speed carried by the fix itself; -1 when the source omits them. */
    val bearingDeg: Float = -1f,
    val speedMps: Float = -1f,
)

/**
 * Chooses where the weather should be fetched for.
 *
 * The rider moves, so the NEWEST real fix wins regardless of which source
 * produced it: a live stream frozen at ride start (screen-off delivery
 * stopped) must not shadow a fresher passive/network fix other apps took,
 * and a sharp fix from 14 minutes ago must not beat a blurry fix from now.
 * Accuracy only breaks ties between fixes taken within 15 seconds of each
 * other, and only absurd (>1 km) accuracies are distrusted entirely.
 * With no timed fix at all, the parked spot is used, then the fallback city.
 * A stale timed fix still beats the parked spot: it was taken later, so it
 * is closer to where the rider actually is.
 */
object WeatherLocationPicker {
    const val MAX_ACCURACY_M = 1000f
    private const val TIE_WINDOW_MS = 15_000L

    fun pick(
        candidates: List<LocationEvidence>,
        parked: LocationEvidence?,
        fallback: LocationEvidence,
    ): LocationEvidence {
        val timed = candidates.filter {
            it.fixTimeMs > 0L && (it.lat != 0.0 || it.lon != 0.0)
        }
        val pool = timed.filter { it.accuracyM <= 0f || it.accuracyM <= MAX_ACCURACY_M }
            .ifEmpty { timed }
        if (pool.isNotEmpty()) {
            val newest = pool.maxOf { it.fixTimeMs }
            val tied = pool.filter { newest - it.fixTimeMs <= TIE_WINDOW_MS }
            return tied.minByOrNull {
                if (it.accuracyM > 0f) it.accuracyM else Float.MAX_VALUE
            } ?: tied.first()
        }
        return parked ?: fallback
    }
}

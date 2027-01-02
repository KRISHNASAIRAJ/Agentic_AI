package com.jupiterconnect.session

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EcoSnapshot(
    val seconds: Long = 0L,
    val km: Double = 0.0,
    val litresSaved: Double = 0.0,
)

/**
 * Eco Saver Fuel Mode log.
 *
 * TVS Connect tallies `ecoModeTotalTime` / `ecoModeTotalDistance` in its cloud
 * account (BluetoothConstants.ECONOMY_MODE) but never writes them to the dash,
 * so there is no BLE value to read back. We therefore log the mode locally from
 * the cluster's own Eco/Power telemetry and back it up with the other metrics.
 * The fuel figure is an estimate: 10% of the fuel used while in Eco mode.
 */
object EcoSaverStore {
    private const val PREF = "jupiter_eco_saver"
    private const val KEY_SECONDS = "eco_seconds"
    private const val KEY_KM = "eco_km"
    private const val KEY_LITRES = "eco_litres"
    private const val IDLE_FUEL_SHARE = 0.10

    private var prefs: SharedPreferences? = null
    private val _snapshot = MutableStateFlow(EcoSnapshot())
    val snapshotFlow: StateFlow<EcoSnapshot> = _snapshot.asStateFlow()

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext
                .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            _snapshot.value = snapshot()
        }
    }

    fun snapshot(): EcoSnapshot {
        val p = prefs ?: return EcoSnapshot()
        return EcoSnapshot(
            seconds = p.getLong(KEY_SECONDS, 0L),
            km = runCatching { p.getString(KEY_KM, "0")?.toDoubleOrNull() ?: 0.0 }
                .getOrDefault(0.0),
            litresSaved = runCatching { p.getString(KEY_LITRES, "0")?.toDoubleOrNull() ?: 0.0 }
                .getOrDefault(0.0),
        )
    }

    /**
     * Add one telemetry interval spent in Eco mode. [economyKmpl] is the
     * cluster's live average fuel economy, used only for the fuel estimate.
     */
    fun record(seconds: Double, distanceKm: Double, economyKmpl: Double) {
        if (seconds <= 0.0 || distanceKm <= 0.0) return
        val p = prefs ?: return
        val s = snapshot()
        val litres = if (economyKmpl > 0) (distanceKm / economyKmpl) * IDLE_FUEL_SHARE else 0.0
        p.edit()
            .putLong(KEY_SECONDS, s.seconds + seconds.toLong())
            .putString(KEY_KM, (s.km + distanceKm).toString())
            .putString(KEY_LITRES, (s.litresSaved + litres).toString())
            .apply()
        _snapshot.value = snapshot()
    }

    /** Cloud restore uses max/newest-valid so a stale phone cannot erase totals. */
    fun adoptCloudSnapshot(seconds: Long, km: Double, litres: Double) {
        val current = snapshot()
        val merged = EcoSnapshot(
            seconds = maxOf(current.seconds, seconds.coerceAtLeast(0L)),
            km = maxOf(current.km, km.coerceAtLeast(0.0)),
            litresSaved = maxOf(current.litresSaved, litres.coerceAtLeast(0.0)),
        )
        prefs?.edit()
            ?.putLong(KEY_SECONDS, merged.seconds)
            ?.putString(KEY_KM, merged.km.toString())
            ?.putString(KEY_LITRES, merged.litresSaved.toString())
            ?.apply()
        _snapshot.value = merged
    }

    fun reset() {
        prefs?.edit()
            ?.putLong(KEY_SECONDS, 0L)
            ?.putString(KEY_KM, "0")
            ?.putString(KEY_LITRES, "0")
            ?.apply()
        _snapshot.value = EcoSnapshot()
    }
}

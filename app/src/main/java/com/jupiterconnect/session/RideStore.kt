package com.jupiterconnect.session

import android.content.Context
import android.content.SharedPreferences
import com.jupiterconnect.debug.CarbonLog
import com.jupiterconnect.debug.FrameLog
import com.jupiterconnect.protocol.Telemetry
import com.jupiterconnect.widget.WidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Speed bands used by the ride report: 0-30, 30-50, 50-70, 70+ km/h. */
val SPEED_BAND_LABELS = arrayOf("0-30", "30-50", "50-70", "70+")

/** A completed ride: connect → disconnect. */
data class Ride(
    val startedAt: Long,
    val endedAt: Long,
    val distanceKm: Double,
    val avgSpeedKmh: Double,
    val topSpeedKmh: Int,
    val durationMin: Long,
    /** Milliseconds spent in each speed band (0-30, 30-50, 50-70, 70+). */
    val bandMs: LongArray = LongArray(4),
    /** Milliseconds at (near) zero speed. */
    val idleMs: Long = 0L,
    val maxRpm: Int = 0,
    /** Speed (km/h) and throttle (%) sampled every 2 s during this ride. */
    val speedSamples: List<Int> = emptyList(),
    val throttleSamples: List<Int> = emptyList(),
    /** Maps' ETA at ride start, kept for the personal arrival-time correction. */
    val mapsEtaMinutes: Int = -1,
    /**
     * This ride's mileage (km/L) exactly as the cluster displayed it: the
     * latest 0x19 trip-average value seen during the ride (see
     * [com.jupiterconnect.protocol.Telemetry.tripMileageKmpl]). Trip Info
     * must match the dash, so the cluster figure wins; the integrated
     * instant-economy estimate is only a fallback for rides where the
     * cluster never reported a non-zero average. UI hides the figure at 0
     * rather than showing a misleading value.
     */
    val tripMileageKmpl: Int = 0,
    /**
     * Coach counters accumulated live in RideStore.onFrame (local-only, like
     * tripMileageKmpl; 0 on cloud-restored/legacy rides, where the commentary
     * engine derives equivalents from the speed/throttle samples instead).
     */
    /** Ms spent above the rider's overspeed limit at ride time. */
    val overspeedMs: Long = 0L,
    /** Highest speed above that limit, km/h (0 when never above). */
    val overspeedMaxKmh: Int = 0,
    /** Sharp decelerations with throttle (nearly) closed. */
    val harshBrakeCount: Int = 0,
    /** Sharp accelerations under strong throttle from low speed. */
    val harshAccelCount: Int = 0,
    /** Ms ridden in Eco mode / Power mode (cluster powerMode byte). */
    val ecoModeMs: Long = 0L,
    val powerModeMs: Long = 0L,
    /** Ms of strong throttle while the engine was still below 57°C. */
    val coldHeavyThrottleMs: Long = 0L,
    /** Ms the engine was off at signals via idle-stop (ISS) during this ride. */
    val issMs: Long = 0L,
    /**
     * Lowest battery voltage seen in this ride's first 20 s (crank/load sag).
     * Trended across rides by RideAnalytics.healthTrend: a falling sag
     * minimum is the early sign of a weakening battery. 0 = never seen.
     */
    val startBatteryMinV: Double = 0.0,
    /**
     * Median RPM per km/h at steady cruise (35–75 km/h, part throttle).
     * A rising ratio at the same road speed means the CVT belt/rollers are
     * slipping or worn. 0 = no steady-cruise samples this ride.
     */
    val cruiseRpmPerKmh: Double = 0.0,
    /** Latest cluster 0–60 raw value seen this ride. Trended only; the raw
     *  unit is uncalibrated, so no good/bad claim is made from it. */
    val zeroToSixtyRaw: Int = 0,
    /** Highest engine temperature seen this ride (°C). A rising peak trend
     *  points at cooling/airflow/oil issues before they become overheats. */
    val maxEngineTempC: Int = 0,
    /**
     * Previously-unused cluster fields captured per ride (fields 26+; older
     * rows parse as 0, UI hides them). The `METRICS` frame-log line carries
     * the full first/last/min/max set for calibration; only the unit-safe
     * subset is persisted here: ISS stops (issCount delta), the cluster's
     * trip average speed, and the raw `0x18` counter deltas / maxima whose
     * scale is calibrated from that log before any figure is derived.
     */
    val issStops: Int = 0,
    /** Latest non-zero cluster trip average speed this ride (0x10 byte 7). */
    val clusterAvgSpeedKmh: Int = 0,
    /** fuelInjectionVolume counter delta this ride (raw unit, uncalibrated). */
    val injVolDelta: Int = 0,
    /** engineRunTime counter delta this ride (raw unit, uncalibrated). */
    val engineRunDelta: Int = 0,
    /** distanceTravelledKm delta this ride (raw unit, uncalibrated). */
    val distTravDelta: Int = 0,
    /** Highest fuelInjectionTime seen this ride (raw unit, uncalibrated). */
    val injTimeMax: Int = 0,
    /** Highest ISG blink code seen this ride (0 = never reported). */
    val isgBlinkMax: Int = 0,
    /** Highest OTA status seen this ride (0 = never reported). */
    val otaMax: Int = 0,
    /** Ride origin/destination, captured from GPS and reverse-geocoded. */
    val fromLat: Double = 0.0,
    val fromLng: Double = 0.0,
    val fromPlace: String = "",
    val toLat: Double = 0.0,
    val toLng: Double = 0.0,
    val toPlace: String = "",
) {
    val dateLabel: String
        get() {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = startedAt }
            return "%02d %s · %02d:%02d".format(
                c.get(java.util.Calendar.DAY_OF_MONTH),
                java.text.DateFormatSymbols().shortMonths[c.get(java.util.Calendar.MONTH)],
                c.get(java.util.Calendar.HOUR_OF_DAY),
                c.get(java.util.Calendar.MINUTE),
            )
        }

    val idleMin: Long get() = idleMs / 60_000L

    /**
     * Stationary time with the engine actually RUNNING: EcoSaver / auto
     * start-stop (7 s idle) cuts the engine, and that time burns no fuel.
     * [idleMs] is all stationary time, [issMs] is the engine-off part.
     */
    val engineOnIdleMs: Long get() = (idleMs - issMs).coerceAtLeast(0L)
    val engineOnIdleMin: Long get() = engineOnIdleMs / 60_000L

    /** Time-of-day label taken from the ride's actual start, not the clock now. */
    val rideKind: String
        get() {
            val cal = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("Asia/Kolkata"))
            cal.timeInMillis = startedAt
            val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
            return when {
                distanceKm <= 0.3 -> "Short ride"
                hour < 12 -> "Morning ride"
                hour < 16 -> "Afternoon ride"
                hour < 22 -> "Evening ride"
                else -> "Night ride"
            }
        }

    fun bandPct(index: Int): Int {
        val total = bandMs.sum()
        return if (total <= 0) 0 else (bandMs[index] * 100 / total).toInt()
    }
}

/** Where the scooter was last parked, captured when Bluetooth disconnects. */
data class ParkedLocation(
    val lat: Double,
    val lng: Double,
    val atMs: Long,
    /** True when saved from a cached fix rather than a fresh GPS reading. */
    val approximate: Boolean = false,
    /** Horizontal accuracy of the GPS fix in metres (0 when unknown). */
    val accuracyM: Float = 0f,
) {
    val coordinates: String get() = "%.5f, %.5f".format(lat, lng)
    val timeLabel: String
        get() {
            // Always IST, independent of the phone's locale/timezone.
            val fmt = java.text.SimpleDateFormat("dd MMM · HH:mm", java.util.Locale.ENGLISH)
            fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
            return fmt.format(java.util.Date(atMs))
        }
}

/** Last values seen from the cluster, kept for display while disconnected. */
data class LastReading(
    val odometerKm: Double = 0.0,
    val fuelBars: Int = 0,
    val distanceToEmptyKm: Int = 0,
    val averageFuelEconomy: Int = 0,
    val batteryVoltage: Double = 0.0,
    val engineTempC: Int = 0,
    val hasData: Boolean = false,
)

/** Result of folding one cluster ISS-duration reading into the carbon total. */
internal data class IssTotals(val seconds: Long, val lastObserved: Long)

/**
 * The cluster's ECONOMY frame carries `issDuration`, a lifetime cumulative
 * idle-seconds counter. Adopting it as a floor makes carbon saved genuine
 * "from day one" rather than only counting stops seen after install. The
 * per-reading deltas stay as a fallback for clusters that reset the counter
 * each ride, and the total never decreases, so such a reset cannot corrupt a
 * lifetime total.
 */
internal fun foldIssDuration(
    storedSeconds: Long,
    lastObserved: Long,
    observed: Long,
): IssTotals {
    if (observed <= 0) return IssTotals(storedSeconds, lastObserved)
    var seconds = storedSeconds
    if (lastObserved >= 0 && observed > lastObserved) {
        seconds += observed - lastObserved
    }
    // The cluster's lifetime counter includes stops the app never observed;
    // take it as a floor. max() also guards a per-ride reset from lowering it.
    if (observed > seconds) seconds = observed
    return IssTotals(seconds, observed)
}

/**
 * Choose the distance saved for a ride. The cluster's odometer is authoritative
 * when it agrees with the speed trace; a stale/coarse odometer that reports far
 * less distance than the speeds imply must not erase the journey. Kept pure so
 * the decision can be unit tested without BLE or SharedPreferences.
 */
internal fun chooseRideDistance(odoDeltaKm: Double, integratedKm: Double): Double {
    val speedDistance = integratedKm.coerceAtLeast(0.0)
    if (odoDeltaKm <= 0.0) return speedDistance
    // A complete odometer span is authoritative. In particular, do not replace
    // it with a shorter speed integral when BLE samples are sparse or frames
    // arrive late; that produced cloud rides of only 0.1/0.8/2 km. Speed
    // integration remains the fallback for a stuck/coarse odometer.
    if (speedDistance <= 0.05 || odoDeltaKm >= speedDistance * 0.6) return odoDeltaKm
    return speedDistance
}

/**
 * Persists the last cluster reading and records one ride per connect/disconnect
 * cycle. Plain SharedPreferences (no JSON library): a compact delimited format
 * keeps this dependency-free and readable.
 */
object RideStore {
    private const val PREFS = "jupiter_ride_store"
    /** A reconnect within this window continues the same ride after a BLE drop. */
    private const val RESUME_GRACE_MS = 5 * 60_000L
    /** Matches the cloud pull limit so no backed-up ride is hidden locally. */
    private const val MAX_RIDES = 200
    /** Keep every useful ETA calibration sample up to a compact CSV cap. */
    private const val MAX_ETA_SAMPLES = 200
    private const val KEY_LAST_ODO = "last_odo"
    /** Odometer at the end of the last finalised ride: baseline for the current bar. */
    private const val KEY_LAST_RIDE_ODO = "last_ride_odo"
    /** IST month key + first live odometer seen in it (unrecorded km still count). */
    private const val KEY_ODO_MONTH = "odo_month"
    private const val KEY_ODO_MONTH_BASE = "odo_month_base"
    private const val KEY_LAST_FUEL = "last_fuel"
    private const val KEY_LAST_DTE = "last_dte"
    /** Range countdown base: last cluster-shown (or full-tank estimated) range. */
    private const val KEY_DTE_BASE = "dte_base_km"
    /** Odometer at which [KEY_DTE_BASE] was anchored; display counts down from there. */
    private const val KEY_DTE_ANCHOR_ODO = "dte_anchor_odo"
    private const val KEY_LAST_ECON = "last_econ"
    private const val KEY_LAST_SEEN = "last_seen_ms"
    private const val KEY_LAST_BATTERY = "last_battery"
    private const val KEY_LAST_TEMP = "last_temp"
    private const val KEY_LAST_HAS = "last_has"
    private const val KEY_RIDES = "rides"
    private const val KEY_SYNCED = "synced_rides"
    private const val KEY_WARMUP_LAST = "warmup_last_run"
    private const val KEY_WARMUP_COMPLETED_DAY = "warmup_completed_day"
    private const val KEY_SAMPLES = "rs_"
    private const val KEY_CARBON_SECONDS = "carbon_iss_seconds"
    private const val KEY_PARK_LAT = "park_lat"
    private const val KEY_PARK_LNG = "park_lng"
    private const val KEY_PARK_MS = "park_ms"
    private const val KEY_PARK_APPROX = "park_approx"
    private const val KEY_PARK_ACCURACY = "park_accuracy_m"
    private const val KEY_LIVE_SPEEDS = "live_speeds"
    private const val KEY_LIVE_THROTTLES = "live_throttles"
    private const val KEY_ALL_TIME_TOP = "all_time_top"
    /** Navigation sessions: "eta:actual,..." for the personal ETA factor. */
    private const val KEY_NAV_ETA_SAMPLES = "nav_eta_samples"
    /** Wall-clock of the last nav-ETA sample write; cloud restore is newer-wins. */
    private const val KEY_NAV_ETA_UPDATED_AT = "nav_eta_samples_updated_at"
    /** In-flight navigation session, mirrored to prefs so an app update or
     *  listener rebind mid-route cannot lose the sample (start ms + Maps ETA). */
    private const val KEY_NAV_SESSION_START = "nav_session_start_ms"
    private const val KEY_NAV_SESSION_ETA = "nav_session_eta_min"
    /** Analytics reset point: idle/ISS totals accumulate from this instant. */
    private const val KEY_ANALYTICS_BASELINE = "analytics_baseline_ms"
    /** Per-trip-meter cluster values: distance (km, float) + average economy. */
    private const val KEY_TRIP_A_KM = "trip_a_km"
    private const val KEY_TRIP_A_EC = "trip_a_ec"
    private const val KEY_TRIP_A_HAS = "trip_a_has"
    private const val KEY_TRIP_B_KM = "trip_b_km"
    private const val KEY_TRIP_B_EC = "trip_b_ec"
    private const val KEY_TRIP_B_HAS = "trip_b_has"

    private var prefs: SharedPreferences? = null
    private var appContext: Context? = null
    private val syncedIds = mutableSetOf<Long>()

    private val _lastReading = MutableStateFlow(LastReading())
    val lastReading: StateFlow<LastReading> = _lastReading.asStateFlow()

    /** When the cluster was last connected; drives "last seen" on Home. */
    private val _lastSeenMs = MutableStateFlow(0L)
    val lastSeenMs: StateFlow<Long> = _lastSeenMs.asStateFlow()

    /**
     * Odometer at the end of the last finalised ride. The current month's bar
     * takes its live odometer tail from this value, never from fuel-fill odo.
     */
    val lastRideOdoKm: Double
        get() = prefs?.getFloat(KEY_LAST_RIDE_ODO, 0f)?.toDouble() ?: 0.0

    private fun rememberRideEndOdo(km: Double?) {
        if (km == null || km <= 0.0) return
        prefs?.edit()?.putFloat(KEY_LAST_RIDE_ODO, km.toFloat())?.apply()
    }

    /**
     * First live odometer seen in the current IST month, or 0 when unknown.
     * The month bar spans from here, so kilometres ridden while the app was
     * not recording a ride still count.
     */
    val monthOdoBaseKm: Double
        get() = prefs?.getFloat(KEY_ODO_MONTH_BASE, 0f)?.toDouble() ?: 0.0

    /** IST month key (YEAR*100+MONTH) that [monthOdoBaseKm] belongs to. */
    val monthOdoBaseKey: Int
        get() = prefs?.getInt(KEY_ODO_MONTH, -1) ?: -1

    /** Anchor the month's odometer span on its first live reading. */
    private fun noteMonthOdo(km: Double, nowMs: Long) {
        if (km <= 0.0) return
        val p = prefs ?: return
        val key = monthKeyFor(nowMs)
        if (p.getInt(KEY_ODO_MONTH, -1) == key) return
        p.edit()
            .putInt(KEY_ODO_MONTH, key)
            .putFloat(KEY_ODO_MONTH_BASE, km.toFloat())
            .apply()
    }

    private val _rides = MutableStateFlow<List<Ride>>(emptyList())
    val rides: StateFlow<List<Ride>> = _rides.asStateFlow()

    /** Current-week distance per weekday for the Home THIS WEEK card. */
    private val _weeklyStats = MutableStateFlow(
        WeeklyStats(List(7) { 0f }, 0f, -1))
    val weeklyStats: StateFlow<WeeklyStats> = _weeklyStats.asStateFlow()

    /** Recompute the week view; called whenever the saved-ride list changes. */
    private fun refreshWeeklyStats() {
        _weeklyStats.value = computeWeeklyStats(
            _rides.value, System.currentTimeMillis())
    }

    /** Visible result of the last attempt to pull rides from `jc_rides`. */
    private val _restoreStatus = MutableStateFlow("")
    val restoreStatus: StateFlow<String> = _restoreStatus.asStateFlow()
    fun setRestoreStatus(value: String) { _restoreStatus.value = value }

    /** Visible result of the last attempt to push rides to `jc_rides`. */
    private val _backupStatus = MutableStateFlow("")
    val backupStatus: StateFlow<String> = _backupStatus.asStateFlow()
    fun setBackupStatus(value: String) { _backupStatus.value = value }

    private val _parkedLocation = MutableStateFlow<ParkedLocation?>(null)
    val parkedLocation: StateFlow<ParkedLocation?> = _parkedLocation.asStateFlow()

    // Live ride state. Peak speed is a flow so the UI can show the true top
    // speed (not the current speed, which drops when the accelerator is eased).
    private val _liveTopSpeed = MutableStateFlow(0)
    val liveTopSpeed: StateFlow<Int> = _liveTopSpeed.asStateFlow()

    /** Best speed ever recorded; only ever rises, survives restarts. */
    private val _allTimeTopSpeed = MutableStateFlow(0)
    val allTimeTopSpeed: StateFlow<Int> = _allTimeTopSpeed.asStateFlow()

    // Trip distance derived from the odometer (which the cluster broadcasts
    // correctly). The cluster's "trip meter" byte is not a trip counter - it
    // does not change when the trip is reset - so we compute it ourselves.
    private val _liveTripKm = MutableStateFlow(0.0)
    val liveTripKm: StateFlow<Double> = _liveTripKm.asStateFlow()

    /** Graph samples for the ride in progress; cleared when a new ride starts. */
    private val _liveSpeeds = MutableStateFlow<List<Int>>(emptyList())
    val liveSpeeds: StateFlow<List<Int>> = _liveSpeeds.asStateFlow()
    private val _liveThrottles = MutableStateFlow<List<Int>>(emptyList())
    val liveThrottles: StateFlow<List<Int>> = _liveThrottles.asStateFlow()

    /** Last bar blinking on the cluster (~1.2 L left). */
    private val _lowFuel = MutableStateFlow(false)
    val lowFuel: StateFlow<Boolean> = _lowFuel.asStateFlow()
    /** Distance ridden since low fuel was first detected (Trip F equivalent). */
    private val _tripFKm = MutableStateFlow(0.0)
    val tripFKm: StateFlow<Double> = _tripFKm.asStateFlow()

    /** Cumulative seconds the engine was stopped by ISS; drives CO2 saved. */
    private val _issSavedSeconds = MutableStateFlow(0L)
    val issSavedSeconds: StateFlow<Long> = _issSavedSeconds.asStateFlow()

    /**
     * Cluster Trip A / Trip B meter values (distance km, average economy
     * km/L, has-ever-been-captured), read from the dash itself: the trip
     * distance rides in 0x10 and the selected trip's economy in 0x19, so
     * after a Show command (or live while that trip stays selected on the
     * dash) these mirror what the cluster displays. Reset clears to zeros.
     */
    private val _tripA = MutableStateFlow(Triple(0.0, 0, false))
    val tripA: StateFlow<Triple<Double, Int, Boolean>> = _tripA.asStateFlow()
    private val _tripB = MutableStateFlow(Triple(0.0, 0, false))
    val tripB: StateFlow<Triple<Double, Int, Boolean>> = _tripB.asStateFlow()

    /** Record one cluster reading for trip [trip] (0 = A, 1 = B). */
    fun captureTrip(trip: Int, km: Double, economy: Int) {
        val flow = if (trip == 0) _tripA else _tripB
        val prev = flow.value
        val safeKm = km.coerceAtLeast(0.0)
        // Economy 0 usually means "0x19 not arrived yet", not a real zero -
        // keep the previous figure. But distance falling to exactly 0 after
        // being above 0 is a trip reset on the dash: zero the economy too.
        val ec = when {
            economy > 0 -> economy
            safeKm == 0.0 && prev.first > 0.0 -> 0
            else -> prev.second
        }
        val next = Triple(safeKm, ec, true)
        if (next == prev) return
        flow.value = next
        val (keyKm, keyEc, keyHas) = if (trip == 0) {
            Triple(KEY_TRIP_A_KM, KEY_TRIP_A_EC, KEY_TRIP_A_HAS)
        } else {
            Triple(KEY_TRIP_B_KM, KEY_TRIP_B_EC, KEY_TRIP_B_HAS)
        }
        prefs?.edit()
            ?.putFloat(keyKm, safeKm.toFloat())
            ?.putInt(keyEc, ec)
            ?.putBoolean(keyHas, true)
            ?.apply()
    }

    /** Zero a trip meter after a reset command (values rebuild live from the dash). */
    fun clearTrip(trip: Int) {
        val flow = if (trip == 0) _tripA else _tripB
        flow.value = Triple(0.0, 0, true)
        val (keyKm, keyEc, keyHas) = if (trip == 0) {
            Triple(KEY_TRIP_A_KM, KEY_TRIP_A_EC, KEY_TRIP_A_HAS)
        } else {
            Triple(KEY_TRIP_B_KM, KEY_TRIP_B_EC, KEY_TRIP_B_HAS)
        }
        prefs?.edit()
            ?.putFloat(keyKm, 0f)
            ?.putInt(keyEc, 0)
            ?.putBoolean(keyHas, true)
            ?.apply()
    }

    /**
     * Estimated lifetime CO2 saved, shown in the app and sent to the dash.
     *
     * The dash's Carbon Emission card latches the byte-10 value of the `0x9C`
     * social frame (U566 layout; TVS Connect's `carbonEmission()` sends its
     * cumulative figure the same way, device-verified 2026-12-07). TVS Connect
     * formats its own phone-UI figure with a x0.8 factor and stores it per
     * ride. The formula below is our independent estimate, not a recovered
     * TVS formula.
     *
     * The cluster does not broadcast this figure, so we derive it from data we
     * do have, in order of trust:
     *  1. its own lifetime ISS idle-seconds counter (most accurate),
     *  2. lifetime distance + average fuel economy: assume ~10% of all fuel
     *     would otherwise be burned idling at signals (the ISS stop counter
     *     on this cluster is not reliable, so it is deliberately not used).
     * All paths are estimates and are labelled as such in the app.
     */
    val carbonSavedKg: Double
        get() {
            val seconds = _issSavedSeconds.value
            if (seconds > 0) return seconds * IDLE_LITRES_PER_SECOND * CO2_KG_PER_LITRE
            // The live odometer is only set while the bike is linked. Fall back
            // to the cloud odometer and the fuel-log mileage so the card still
            // has a value on a phone that has not connected today.
            val live = _lastReading.value
            val km = if (live.odometerKm > 0) live.odometerKm
                else CloudGarageStore.odometerKm.value
            val economy = if (live.averageFuelEconomy > 0) live.averageFuelEconomy.toDouble()
                else FuelLogStore.averageMileage
            if (km > 0 && economy > 0) {
                return (km / economy) * IDLE_FUEL_SHARE * CO2_KG_PER_LITRE
            }
            if (km > 0) {
                return (km / KM_PER_ISS_STOP) * AVG_ISS_STOP_SECONDS *
                    IDLE_LITRES_PER_SECOND * CO2_KG_PER_LITRE
            }
            return 0.0
        }

    /** Where [carbonSavedKg] came from, so diagnostics can label the estimate. */
    val carbonEstimateSource: String
        get() = when {
            _issSavedSeconds.value > 0 -> "From the cluster's ISS idle-time counter"
            (_lastReading.value.odometerKm > 0 || CloudGarageStore.odometerKm.value > 0) &&
                (_lastReading.value.averageFuelEconomy > 0 || FuelLogStore.averageMileage > 0) ->
                "Estimated from distance and fuel economy"
            _lastReading.value.odometerKm > 0 || CloudGarageStore.odometerKm.value > 0 ->
                "Estimated from lifetime distance"
            else -> "Waiting for ride data"
        }

    /**
     * Real navigation sessions for the personal ETA: Maps' predicted minutes
     * paired with the minutes it actually took. Kept separate from rides so a
     * route that starts mid-ride still counts.
     */
    fun parseNavEtaSamples(raw: String): List<Pair<Int, Int>> =
        raw.split(',')
            .mapNotNull { part ->
                val bits = part.split(':')
                if (bits.size == 2) {
                    val eta = bits[0].toIntOrNull()
                    val actual = bits[1].toIntOrNull()
                    if (eta != null && actual != null && eta > 0 && actual > 0) eta to actual else null
                } else null
            }

    fun serializeNavEtaSamples(samples: List<Pair<Int, Int>>): String =
        samples.joinToString(",") { "${it.first}:${it.second}" }

    fun navEtaSamples(): List<Pair<Int, Int>> =
        parseNavEtaSamples(prefs?.getString(KEY_NAV_ETA_SAMPLES, "").orEmpty())

    /** When the samples were last written locally; 0 = never (fresh install). */
    val navEtaSamplesUpdatedAtMs: Long
        get() = prefs?.getLong(KEY_NAV_ETA_UPDATED_AT, 0L) ?: 0L

    /** Idle/ISS analytics reset point. Zero means include all stored rides. */
    val analyticsBaselineMs: Long
        get() = prefs?.getLong(KEY_ANALYTICS_BASELINE, 0L) ?: 0L

    fun adoptAnalyticsBaselineFromCloud(cloudBaselineMs: Long) {
        if (cloudBaselineMs <= 0L) return
        val current = analyticsBaselineMs
        // The baseline is the start of the current accumulation window. A
        // restored older baseline preserves totals across reinstall; a newer
        // one is a deliberate reset from another device.
        if (current == 0L || cloudBaselineMs != current) {
            prefs?.edit()?.putLong(KEY_ANALYTICS_BASELINE, cloudBaselineMs)?.apply()
        }
    }

    /** Store one completed navigation session, retaining a long history. */
    fun addNavEtaSample(etaMinutes: Int, actualMinutes: Int) {
        if (etaMinutes <= 0 || actualMinutes <= 0) return
        val updated = (navEtaSamples() + (etaMinutes to actualMinutes))
            .takeLast(MAX_ETA_SAMPLES)
        prefs?.edit()
            ?.putString(KEY_NAV_ETA_SAMPLES, serializeNavEtaSamples(updated))
            ?.putLong(KEY_NAV_ETA_UPDATED_AT, System.currentTimeMillis())
            ?.apply()
    }

    /**
     * Adopt the cloud copy of the samples when it is newer than the local
     * list. The samples used to live only in local prefs, so every
     * reinstall/update-with-clear reset Personal ETA to 0 of 5 and the next
     * app-state upload overwrote the cloud copy with the empty list.
     */
    fun adoptNavEtaSamplesFromCloud(serialized: String, updatedAtMs: Long): Boolean {
        val cloud = parseNavEtaSamples(serialized)
        if (cloud.isEmpty() || updatedAtMs <= navEtaSamplesUpdatedAtMs) return false
        prefs?.edit()
            ?.putString(KEY_NAV_ETA_SAMPLES, serializeNavEtaSamples(cloud.takeLast(MAX_ETA_SAMPLES)))
            ?.putLong(KEY_NAV_ETA_UPDATED_AT, updatedAtMs)
            ?.apply()
        return true
    }

    /** Mirror a starting navigation session to prefs (survives rebinds). */
    fun beginNavEtaSession(startMs: Long, etaMinutes: Int) {
        if (startMs <= 0L || etaMinutes <= 0) return
        prefs?.edit()
            ?.putLong(KEY_NAV_SESSION_START, startMs)
            ?.putInt(KEY_NAV_SESSION_ETA, etaMinutes)
            ?.apply()
    }

    /** The persisted in-flight session as (startMs, Maps ETA), or null. */
    fun pendingNavEtaSession(): Pair<Long, Int>? {
        val start = prefs?.getLong(KEY_NAV_SESSION_START, 0L) ?: 0L
        val eta = prefs?.getInt(KEY_NAV_SESSION_ETA, 0) ?: 0
        return if (start > 0L && eta > 0) start to eta else null
    }

    /**
     * Close the persisted session: record its sample when the route span is
     * believable (2 min to 12 h) and always clear the mirror. Returns true
     * when a sample was stored.
     */
    fun finishNavEtaSession(nowMs: Long): Boolean {
        val (start, eta) = pendingNavEtaSession() ?: return false
        prefs?.edit()
            ?.putLong(KEY_NAV_SESSION_START, 0L)
            ?.putInt(KEY_NAV_SESSION_ETA, 0)
            ?.apply()
        val sample = RideAnalytics.navSessionSample(eta, start, nowMs) ?: return false
        addNavEtaSample(sample.first, sample.second)
        return true
    }

    /**
     * First Maps ETA seen while a ride is live. Navigation usually starts
     * after the BLE link (pendingMapsEtaMinutes is only read at connect), so
     * without this those rides carried no ETA sample at all.
     */
    fun captureMapsEtaForActiveRide(etaMinutes: Int) {
        if (active && rideMapsEtaMinutes <= 0 && etaMinutes > 0) {
            rideMapsEtaMinutes = etaMinutes
        }
    }

    // Idle burn ~0.5 L/h for a 125cc, petrol CO2 ~2.31 kg/L.
    private const val IDLE_LITRES_PER_SECOND = 0.5 / 3600.0
    private const val CO2_KG_PER_LITRE = 2.31
    /** Fallback ISS assumptions when the cluster reports no lifetime counter. */
    private const val AVG_ISS_STOP_SECONDS = 25.0
    private const val KM_PER_ISS_STOP = 3.0
    /** Share of fuel that would be burnt idling at signals without ISS. */
    private const val IDLE_FUEL_SHARE = 0.10

    private var rideStartMs = 0L
    private var rideStartOdo: Double? = null
    private var rideLastOdo: Double? = null
    private var rideFromLat = 0.0
    private var rideFromLng = 0.0
    private var rideFromPlace = ""
    private var rideToLat = 0.0
    private var rideToLng = 0.0
    private var rideToPlace = ""
    private var active = false
    /**
     * When the BLE link dropped. A reconnect inside [RESUME_GRACE_MS] resumes
     * the same ride (same start time, odometer span and graph) instead of
     * splitting one journey into several half-rides.
     */
    private var lastDisconnectedMs = 0L
    /** Maps' ETA from the latest connect; written by the transport service. */
    var pendingMapsEtaMinutes: Int = -1
    /** ETA captured at ride start so a disconnect/reconnect checkpoint keeps it. */
    private var rideMapsEtaMinutes: Int = -1

    // Ride report accumulators. Only the primary 0x10 frame advances the clock
    // so time is not counted once per frame type.
    private val bandMs = LongArray(4)
    private var idleMs = 0L
    private var lastPrimaryAtMs = 0L
    private var maxRpm = 0
    /** Latest cluster trip mileage (km/L) seen this ride; saved onto the Ride. */
    private var rideTripMileageKmpl = 0
    /** Logged once per ride when the cluster never reported a usable mileage. */
    private var loggedMissingMileageStart = 0L
    /** Health-trend accumulators (see the Ride fields of the same names). */
    private var rideStartBatteryMinV = 0.0
    private val rideCruiseRatios = mutableListOf<Double>()
    private var rideZeroToSixtyRaw = 0
    private var rideMaxEngineTempC = 0
    /** Previously-unused fields probe (see UnusedMetrics); reset per ride. */
    private val rideUnusedMetrics = UnusedMetricsAccumulator()
    // Coach counters (see Ride fields). Harsh events need a previous primary
    // speed and a cooldown so one manoeuvre is counted once, not per frame.
    private var rideOverspeedMs = 0L
    private var rideOverspeedMaxKmh = 0
    private var rideHarshBrakeCount = 0
    private var rideHarshAccelCount = 0
    private var rideEcoModeMs = 0L
    private var ridePowerModeMs = 0L
    private var rideColdHeavyMs = 0L
    /** Engine-off time from stationary low-RPM frames and the ISS counter. */
    private var rideIssMs = 0L
    private var rideIssRpmMs = 0L
    private var rideIssCounterMs = 0L
    /** Manual's intelliGO / EcoSave state machine (7 s countdown + ISS stop). */
    private val ecoSave = EcoSaveDetector.Tracker()
    private var rideEcoCountdownMs = 0L
    private var rideEcoSaveStops = 0
    private var lastEventSpeedKmh = -1
    private var lastEventAtMs = 0L
    private var lastHarshBrakeAtMs = 0L
    private var lastHarshAccelAtMs = 0L
    private val rideSpeeds = mutableListOf<Int>()
    private val rideThrottles = mutableListOf<Int>()
    private var lastSampleAtMs = 0L
    private var lastRidePersistMs = 0L
    /**
     * Distance integrated from instantaneous speed. The cluster's odometer
     * frame updates too coarsely to measure a single ride reliably (a 12 km
     * journey was recorded as 0.1 km), so this is the fallback whenever the
     * odometer delta disagrees with what the speed trace implies.
     */
    private var integratedKm = 0.0
    private var lastSpeedAtMs = 0L
    private var lowFuelStartOdo: Double? = null
    private var lastIssDuration = -1L
    /** Range countdown base + odometer anchor (see RideAnalytics.effectiveRangeKm). */
    private var dteBaseKm: Int = 0
    private var dteAnchorOdoKm: Double = 0.0

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        appContext = context.applicationContext
        // The Find tab owns parking data now; adopt any spot saved by an older
        // build on first run and keep both stores in step thereafter.
        ParkingRepository.init(context.applicationContext)
        // Cached cloud fuel fills power the Rides monthly history offline.
        FuelLogStore.init(context.applicationContext)
        val p = prefs ?: return
        if (p.getLong(KEY_ANALYTICS_BASELINE, 0L) == 0L) {
            p.edit().putLong(KEY_ANALYTICS_BASELINE, System.currentTimeMillis()).apply()
        }
        val storedOdo = p.getFloat(KEY_LAST_ODO, 0f).toDouble()
        val storedDte = p.getInt(KEY_LAST_DTE, 0)
        dteBaseKm = p.getInt(KEY_DTE_BASE, 0)
        dteAnchorOdoKm = p.getFloat(KEY_DTE_ANCHOR_ODO, 0f).toDouble()
        if (dteBaseKm <= 0 && storedDte > 0) {
            // Pre-countdown installs: the stored range was anchored at the
            // stored odometer, so the countdown continues seamlessly.
            dteBaseKm = storedDte
            dteAnchorOdoKm = storedOdo
        }
        _lastReading.value = LastReading(
            odometerKm = storedOdo,
            fuelBars = p.getInt(KEY_LAST_FUEL, 0),
            distanceToEmptyKm = RideAnalytics.effectiveRangeKm(
                0, dteBaseKm, dteAnchorOdoKm, storedOdo),
            averageFuelEconomy = p.getInt(KEY_LAST_ECON, 0),
            batteryVoltage = java.lang.Double.longBitsToDouble(p.getLong(KEY_LAST_BATTERY, 0L)),
            engineTempC = p.getInt(KEY_LAST_TEMP, 0),
            hasData = p.getBoolean(KEY_LAST_HAS, false),
        )
        _lastSeenMs.value = p.getLong(KEY_LAST_SEEN, 0L)
        // After an update/reinstall the local last reading may be empty while
        // the cloud cache already holds the real odometer: seed from it so
        // Home never shows 0 km until the cluster reconnects.
        adoptCloudOdometer(CloudGarageStore.odometerKm.value)
        _issSavedSeconds.value = p.getLong(KEY_CARBON_SECONDS, 0L)
        _tripA.value = Triple(
            p.getFloat(KEY_TRIP_A_KM, 0f).toDouble(),
            p.getInt(KEY_TRIP_A_EC, 0),
            p.getBoolean(KEY_TRIP_A_HAS, false),
        )
        _tripB.value = Triple(
            p.getFloat(KEY_TRIP_B_KM, 0f).toDouble(),
            p.getInt(KEY_TRIP_B_EC, 0),
            p.getBoolean(KEY_TRIP_B_HAS, false),
        )
        CarbonLog.init(context.applicationContext)
        CarbonLog.record(carbonSavedKg, carbonEstimateSource, force = true)
        val storedTop = p.getInt(KEY_ALL_TIME_TOP, 0)
        // Keep the last ride's graph visible after a disconnect or a restart.
        // It is only cleared in onConnected(), when the next ride starts.
        _liveSpeeds.value = p.getString(KEY_LIVE_SPEEDS, "").orEmpty().parseSamples()
        _liveThrottles.value = p.getString(KEY_LIVE_THROTTLES, "").orEmpty().parseSamples()
        _rides.value = parseRides(p.getString(KEY_RIDES, "").orEmpty()).map { r ->
            val raw = p.getString(KEY_SAMPLES + r.startedAt, "").orEmpty()
            val parts = raw.split("|")
            if (parts.size == 2) r.copy(
                speedSamples = parts[0].parseSamples(),
                throttleSamples = parts[1].parseSamples(),
            ) else r
        }
        refreshWeeklyStats()
        // Saved rides are authoritative for "Best": a cleared/older preference
        // must not show 58 when a saved ride records 67 km/h. Seed the all-time
        // best from the rides and persist it once.
        val bestFromRides = _rides.value.maxOfOrNull { it.topSpeedKmh } ?: 0
        _allTimeTopSpeed.value = maxOf(storedTop, bestFromRides)
        if (bestFromRides > storedTop) {
            p.edit().putInt(KEY_ALL_TIME_TOP, bestFromRides).apply()
        }
        syncedIds.clear()
        p.getString(KEY_SYNCED, "").orEmpty()
            .split(',')
            .mapNotNull { it.toLongOrNull() }
            .forEach { syncedIds += it }
        val parkMs = p.getLong(KEY_PARK_MS, 0L)
        if (parkMs > 0) {
            _parkedLocation.value = ParkedLocation(
                lat = java.lang.Double.longBitsToDouble(p.getLong(KEY_PARK_LAT, 0L)),
                lng = java.lang.Double.longBitsToDouble(p.getLong(KEY_PARK_LNG, 0L)),
                atMs = parkMs,
                approximate = p.getBoolean(KEY_PARK_APPROX, false),
                accuracyM = p.getFloat(KEY_PARK_ACCURACY, 0f),
            )
        }
    }

    /** Re-anchor the range countdown base to a fresh value at [odoKm]. */
    private fun anchorRangeBase(baseKm: Int, odoKm: Double) {
        if (baseKm <= 0 || odoKm <= 0.0) return
        dteBaseKm = baseKm
        dteAnchorOdoKm = odoKm
    }

    /**
     * Full-tank range from recent fuel averages: last few fills' weighted
     * km/L over a full 5.1 L tank, falling back to the all-fills average and
     * then the cluster's own average economy. 0 when nothing is known.
     */
    private fun fullTankRangeEstimateKm(prev: LastReading): Int {
        val fromFills = RideAnalytics.recentFillAvgKmpl(FuelLogStore.fills.value)
        val avg = when {
            fromFills > 0 -> fromFills
            FuelLogStore.averageMileage > 0 -> FuelLogStore.averageMileage
            prev.averageFuelEconomy > 0 -> prev.averageFuelEconomy.toDouble()
            else -> 0.0
        }
        return RideAnalytics.fullTankRangeKm(avg)
    }

    /**
     * Adopt a cloud odometer reading when it is ahead of the local last
     * reading. Odometers only grow, so a higher cloud value is always safe
     * to take (fresh install, cleared data, second phone).
     */
    fun adoptCloudOdometer(km: Double) {
        if (km <= 0.0 || km <= _lastReading.value.odometerKm) return
        _lastReading.value = _lastReading.value.copy(odometerKm = km, hasData = true)
        prefs?.edit()
            ?.putFloat(KEY_LAST_ODO, km.toFloat())
            ?.putBoolean(KEY_LAST_HAS, true)
            ?.apply()
    }

    /**
     * Snapshot the last connected telemetry at disconnect and persist it
     * synchronously (commit), so Range and Avg Economy still show on Home
     * while disconnected — even if the process is killed right afterwards.
     * Zero fields in [t] never erase a known value (the ignition-off frame
     * carries economy 0 by design, and early frames carry no 0x19 yet).
     */
    fun rememberLastConnected(t: Telemetry) {
        if (t.frameCount <= 0L) return
        val p = prefs ?: return
        val prev = _lastReading.value
        val readingOdo = if (t.odometerKm > 0) t.odometerKm else prev.odometerKm
        if (t.distanceToEmptyKm > 0) anchorRangeBase(t.distanceToEmptyKm, readingOdo)
        val reading = prev.copy(
            odometerKm = readingOdo,
            fuelBars = t.fuelBars,
            distanceToEmptyKm = RideAnalytics.effectiveRangeKm(
                0, dteBaseKm, dteAnchorOdoKm, readingOdo),
            averageFuelEconomy = if (t.averageFuelEconomy > 0) t.averageFuelEconomy
                else prev.averageFuelEconomy,
            batteryVoltage = if (t.batteryVoltage > 0) t.batteryVoltage
                else prev.batteryVoltage,
            engineTempC = if (t.engineTempC != 0) t.engineTempC else prev.engineTempC,
            hasData = true,
        )
        _lastReading.value = reading
        val now = System.currentTimeMillis()
        _lastSeenMs.value = now
        p.edit()
            .putFloat(KEY_LAST_ODO, reading.odometerKm.toFloat())
            .putInt(KEY_LAST_FUEL, reading.fuelBars)
            .putInt(KEY_LAST_DTE, reading.distanceToEmptyKm)
            .putInt(KEY_DTE_BASE, dteBaseKm)
            .putFloat(KEY_DTE_ANCHOR_ODO, dteAnchorOdoKm.toFloat())
            .putInt(KEY_LAST_ECON, reading.averageFuelEconomy)
            .putLong(KEY_LAST_BATTERY, java.lang.Double.doubleToRawLongBits(reading.batteryVoltage))
            .putInt(KEY_LAST_TEMP, reading.engineTempC)
            .putBoolean(KEY_LAST_HAS, true)
            .putLong(KEY_LAST_SEEN, now)
            .commit()
    }

    /**
     * Fill missing local Range/Avg-Economy from the cloud app-state (uploaded
     * as range_km/economy_kmpl). Unlike the odometer these are not monotonic,
     * so a value already known locally always wins — the cloud copy only
     * rescues an update/reinstall that wiped the local last reading.
     */
    fun adoptCloudLastValues(distanceToEmptyKm: Int, averageFuelEconomy: Int, fuelBars: Int = 0) {
        val prev = _lastReading.value
        val reading = prev.copy(
            distanceToEmptyKm = if (prev.distanceToEmptyKm > 0) prev.distanceToEmptyKm
                else distanceToEmptyKm.coerceAtLeast(0),
            averageFuelEconomy = if (prev.averageFuelEconomy > 0) prev.averageFuelEconomy
                else averageFuelEconomy.coerceAtLeast(0),
            // Fuel level is backed up while connected so an update/reinstall
            // still shows the last known bars on Home until the next link.
            fuelBars = if (prev.fuelBars > 0) prev.fuelBars else fuelBars.coerceIn(0, 6),
            hasData = prev.hasData || distanceToEmptyKm > 0 || averageFuelEconomy > 0 ||
                fuelBars > 0,
        )
        if (reading == prev) return
        // Anchor an adopted cloud range at the current odometer so its
        // countdown continues from here instead of resetting every update.
        if (prev.distanceToEmptyKm <= 0 && distanceToEmptyKm > 0) {
            anchorRangeBase(distanceToEmptyKm.coerceAtLeast(0), prev.odometerKm)
        }
        _lastReading.value = reading
        prefs?.edit()
            ?.putInt(KEY_LAST_DTE, reading.distanceToEmptyKm)
            ?.putInt(KEY_DTE_BASE, dteBaseKm)
            ?.putFloat(KEY_DTE_ANCHOR_ODO, dteAnchorOdoKm.toFloat())
            ?.putInt(KEY_LAST_ECON, reading.averageFuelEconomy)
            ?.putInt(KEY_LAST_FUEL, reading.fuelBars)
            ?.putBoolean(KEY_LAST_HAS, reading.hasData)
            ?.apply()
    }

    /**
     * Restore the last battery/temperature/last-seen values from the cloud.
     * These are telemetry snapshots rather than monotonic counters, so an
     * existing local value always wins; the cloud only rescues a reinstall.
     * Updating the StateFlow is essential: prefs alone are not re-read after
     * asynchronous cloud restore.
     */
    fun adoptCloudLastReadings(
        batteryVoltage: Double,
        engineTempC: Int,
        lastSeenMs: Long,
    ) {
        val prev = _lastReading.value
        val battery = prev.batteryVoltage.takeIf { it > 0.0 }
            ?: batteryVoltage.takeIf { it in 3.0..20.0 }
            ?: 0.0
        val temp = prev.engineTempC.takeIf { it != 0 }
            ?: engineTempC.takeIf { it in 10..150 }
            ?: 0
        val reading = prev.copy(
            batteryVoltage = battery,
            engineTempC = temp,
            hasData = prev.hasData || battery > 0.0 || temp != 0,
        )
        val seen = maxOf(_lastSeenMs.value, lastSeenMs.coerceAtLeast(0L))
        if (reading != prev) {
            _lastReading.value = reading
            prefs?.edit()
                ?.putLong(KEY_LAST_BATTERY, java.lang.Double.doubleToRawLongBits(battery))
                ?.putInt(KEY_LAST_TEMP, temp)
                ?.putBoolean(KEY_LAST_HAS, reading.hasData)
                ?.apply()
        }
        if (seen > _lastSeenMs.value) {
            _lastSeenMs.value = seen
            prefs?.edit()?.putLong(KEY_LAST_SEEN, seen)?.apply()
        }
    }

    /** Called on GATT connected. */
    fun onConnected() {
        if (active) {
            // Duplicate connect callback without an intervening disconnect.
            return
        }
        val now = System.currentTimeMillis()
        // A brief BLE drop must not split one journey into two rides. If the
        // link comes back within the grace window, resume the checkpoint we
        // kept on disconnect: same startedAt, odo span, ISS/fuel counters and
        // graph samples. The persisted snapshot is keyed by startedAt, so the
        // next checkpoint simply replaces it with the completed ride.
        if (lastDisconnectedMs > 0L && now - lastDisconnectedMs <= RESUME_GRACE_MS &&
            rideStartOdo != null && rideStartMs > 0L
        ) {
            active = true
            lastDisconnectedMs = 0L
            // Do not charge the outage to a speed band, and sample immediately
            // on the first frame after reconnect.
            lastPrimaryAtMs = 0L
            lastSampleAtMs = 0L
            lastSpeedAtMs = 0L // do not charge the BLE outage as distance
            return
        }
        // Genuine new ride: full reset.
        lastDisconnectedMs = 0L
        rideMapsEtaMinutes = pendingMapsEtaMinutes
        rideStartMs = System.currentTimeMillis()
        rideStartOdo = null
        rideLastOdo = null
        rideFromLat = 0.0
        rideFromLng = 0.0
        rideFromPlace = ""
        rideToLat = 0.0
        rideToLng = 0.0
        rideToPlace = ""
        _liveTopSpeed.value = 0
        _liveTripKm.value = 0.0
        rideSpeeds.clear()
        rideThrottles.clear()
        lastSampleAtMs = 0L
        lastRidePersistMs = 0L
        // Never reset on a resumed ride: only a genuine new journey reaches
        // this branch (the resume path returns above).
        integratedKm = 0.0
        lastSpeedAtMs = 0L
        _liveSpeeds.value = emptyList()
        _liveThrottles.value = emptyList()
        lowFuelStartOdo = null
        _lowFuel.value = false
        _tripFKm.value = 0.0
        bandMs.fill(0)
        idleMs = 0L
        lastPrimaryAtMs = 0L
        maxRpm = 0
        rideTripMileageKmpl = 0
        loggedMissingMileageStart = 0L
        rideStartBatteryMinV = 0.0
        rideCruiseRatios.clear()
        rideZeroToSixtyRaw = 0
        rideMaxEngineTempC = 0
        rideUnusedMetrics.reset()
        rideOverspeedMs = 0L
        rideOverspeedMaxKmh = 0
        rideHarshBrakeCount = 0
        rideHarshAccelCount = 0
        rideEcoModeMs = 0L
        ridePowerModeMs = 0L
        rideColdHeavyMs = 0L
        rideIssMs = 0L
        rideIssRpmMs = 0L
        rideIssCounterMs = 0L
        ecoSave.reset()
        rideEcoCountdownMs = 0L
        rideEcoSaveStops = 0
        lastEventSpeedKmh = -1
        lastEventAtMs = 0L
        lastHarshBrakeAtMs = 0L
        lastHarshAccelAtMs = 0L
        active = true
    }

    /**
     * Called for every decoded telemetry frame while connected. [primary] is
     * true only for the 0x10 speedometer frame - the only frame that advances
     * the ride clock, so multiple frame types cannot double-count time.
     */
    fun onFrame(t: Telemetry, primary: Boolean = true, overspeedLimitKmh: Int = 0) {
        val p = prefs ?: return
        if (t.odometerKm > 0) {
            // First reading of a new IST month anchors that month's bar, so a
            // later ride that was never recorded still shows as kilometres.
            noteMonthOdo(t.odometerKm, System.currentTimeMillis())
            val prevReading = _lastReading.value
            // Range base management. The cluster DTE reads 0 both near-empty
            // and right after a fill, so: a live cluster value re-anchors the
            // base; bars rising to full (6) while DTE reads 0 re-anchor to
            // the recent-average full-tank estimate; otherwise the displayed
            // range counts down from the base by kilometres ridden since.
            if (t.distanceToEmptyKm > 0) {
                anchorRangeBase(t.distanceToEmptyKm, t.odometerKm)
            } else if (t.fuelBars >= 6 &&
                (prevReading.fuelBars < 6 || dteBaseKm <= 0)) {
                val estimate = fullTankRangeEstimateKm(prevReading)
                if (estimate > 0) anchorRangeBase(estimate, t.odometerKm)
            }
            val reading = prevReading.copy(
                odometerKm = t.odometerKm,
                fuelBars = t.fuelBars,
                distanceToEmptyKm = RideAnalytics.effectiveRangeKm(
                    t.distanceToEmptyKm, dteBaseKm, dteAnchorOdoKm, t.odometerKm),
                averageFuelEconomy = if (t.averageFuelEconomy > 0) t.averageFuelEconomy
                    else prevReading.averageFuelEconomy,
                batteryVoltage = if (t.batteryVoltage > 0) t.batteryVoltage
                    else prevReading.batteryVoltage,
                engineTempC = if (t.engineTempC != 0) t.engineTempC
                    else prevReading.engineTempC,
                hasData = true,
            )
            _lastReading.value = reading
            p.edit()
                .putFloat(KEY_LAST_ODO, reading.odometerKm.toFloat())
                .putInt(KEY_LAST_FUEL, reading.fuelBars)
                .putInt(KEY_LAST_DTE, reading.distanceToEmptyKm)
                .putInt(KEY_DTE_BASE, dteBaseKm)
                .putFloat(KEY_DTE_ANCHOR_ODO, dteAnchorOdoKm.toFloat())
                .putInt(KEY_LAST_ECON, reading.averageFuelEconomy)
                .putLong(KEY_LAST_BATTERY, java.lang.Double.doubleToRawLongBits(reading.batteryVoltage))
                .putInt(KEY_LAST_TEMP, reading.engineTempC)
                .putBoolean(KEY_LAST_HAS, true)
                .apply()
        }
        // Peak speed never decreases when the accelerator is eased.
        if (t.speedKmh > _liveTopSpeed.value) _liveTopSpeed.value = t.speedKmh
        // All-time best only rises; persist it so it is always shown.
        if (t.speedKmh > _allTimeTopSpeed.value) {
            _allTimeTopSpeed.value = t.speedKmh
            p.edit().putInt(KEY_ALL_TIME_TOP, t.speedKmh).apply()
        }
        if (t.rpm > maxRpm) maxRpm = t.rpm
        // Trip mileage comes from the cluster's 0x19 average-economy byte. Do
        // not gate it on the live telemetry's connected/ignition flags - a
        // transient flag glitch during a ride must never stop the cluster
        // value from being captured. Flight active + a plausible km/L range
        // keep the last riding value even across an ignition-off frame.
        rideTripMileageKmpl = ClusterMileage.capture(
            rideTripMileageKmpl, t.averageFuelEconomy, active)
        // Health trend: lowest battery voltage in the ride's first 20 s
        // (starting/crank sag) and the latest cluster 0-60 raw value.
        if (active && t.batteryVoltage > 0 &&
            System.currentTimeMillis() - rideStartMs < 20_000L
        ) {
            if (rideStartBatteryMinV <= 0.0 || t.batteryVoltage < rideStartBatteryMinV) {
                rideStartBatteryMinV = t.batteryVoltage
            }
        }
        if (t.zeroToSixtyRaw > 0) rideZeroToSixtyRaw = t.zeroToSixtyRaw
        // Previously-unused fields: passive probe only (see UnusedMetrics).
        // Telemetry is a merged snapshot, so observing on any frame type is
        // correct; gated on `active` so the resume grace keeps one ride total.
        if (active) rideUnusedMetrics.observe(t)
        if (active && t.engineTempC > rideMaxEngineTempC) {
            rideMaxEngineTempC = t.engineTempC
        }
        // ISS duration is a lifetime cumulative counter on the cluster. Adopt
        // it as a floor (true "from day one" carbon) while keeping app-tracked
        // deltas as a fallback for clusters that reset it per ride.
        if (t.issDuration > 0) {
            val observed = t.issDuration.toLong()
            // Per-ride ISS time: the counter is cumulative, so the frame
            // delta is engine-off time. A counter reset (observed < last)
            // gives no trustworthy delta and is skipped.
            if (active && lastIssDuration >= 0 && observed >= lastIssDuration) {
                val deltaSeconds = observed - lastIssDuration
                // The 0x19 counter is in SECONDS (not ms); take the larger of
                // the counter and the low-RPM observation so they never sum
                // twice for the same engine-off stop.
                if (deltaSeconds <= 120) {
                    rideIssCounterMs += deltaSeconds * 1_000L
                    rideIssMs = maxOf(rideIssRpmMs, rideIssCounterMs)
                }
            }
            val totals = foldIssDuration(
                _issSavedSeconds.value, lastIssDuration, t.issDuration.toLong())
            if (totals.seconds != _issSavedSeconds.value) {
                _issSavedSeconds.value = totals.seconds
                prefs?.edit()?.putLong(KEY_CARBON_SECONDS, totals.seconds)?.apply()
            }
            lastIssDuration = totals.lastObserved
        }
        // Carbon changed with the odometer/economy or the lifetime ISS counter.
        // CarbonLog throttles unchanged values, so this is cheap per frame.
        CarbonLog.record(carbonSavedKg, carbonEstimateSource)
        // Owner's manual: 6 bars above ~5 L, 3 bars at ~3.2 L, and the last
        // bar blinks at ~1.2 L with a "Low fuel" message and Trip F counting.
        if (t.fuelBars in 0..1) {
            if (lowFuelStartOdo == null && t.odometerKm > 0) lowFuelStartOdo = t.odometerKm
            _lowFuel.value = true
        } else if (t.fuelBars >= 2) {
            _lowFuel.value = false
            lowFuelStartOdo = null
            _tripFKm.value = 0.0
        }
        val lowStart = lowFuelStartOdo
        if (lowStart != null && t.odometerKm > lowStart) {
            _tripFKm.value = t.odometerKm - lowStart
        }
        if (active) {
            // Checkpoint the ride every 15 s so a link drop or process kill
            // cannot lose it before the disconnect callback finalises it.
            val nowCheckpoint = System.currentTimeMillis()
            val odoMoved = rideStartOdo != null && (rideLastOdo ?: 0.0) > rideStartOdo!!
            if (nowCheckpoint - lastRidePersistMs >= 15_000L && (odoMoved || integratedKm > 0.05)) {
                lastRidePersistMs = nowCheckpoint
                persistRideSnapshot()
            }
            if (primary) {
                // Only 0x10 frames carry a fresh odometer. Other frame types
                // reuse the cached value and must never become ride boundaries.
                if (t.odometerKm > 0) {
                    if (rideStartOdo == null) rideStartOdo = t.odometerKm
                    rideLastOdo = t.odometerKm
                    val start = rideStartOdo
                    if (start != null) {
                        _liveTripKm.value = (rideLastOdo!! - start).coerceAtLeast(0.0)
                    }
                }
                val now = System.currentTimeMillis()
                // Integrate speed x elapsed time. Cap a single gap so a BLE
                // stall cannot invent distance, and read speed from the frame
                // (not a stale GPS fix). This is what rescues rides when the
                // cluster's odometer barely moves during a journey.
                var frameDistanceKm = 0.0
                if (lastSpeedAtMs > 0L) {
                    val dtMs = (now - lastSpeedAtMs).coerceIn(0L, 5_000L)
                    if (t.speedKmh > 0) {
                        frameDistanceKm = t.speedKmh * (dtMs / 3_600_000.0)
                        integratedKm += frameDistanceKm
                    }
                }
                // Health trend: RPM per km/h at steady cruise. A rising
                // ratio over months means the CVT belt/rollers slip more.
                if (t.speedKmh in 35..75 && t.throttlePosition in 25..75 && t.rpm > 0) {
                    rideCruiseRatios += t.rpm.toDouble() / t.speedKmh
                }
                lastSpeedAtMs = now
                // Adaptive sampling: 2 s while cruising, but 0.5 s while the
                // speed is changing quickly so launches and braking show up
                // in the eco score and the Speed/Throttle graphs.
                val previousSpeed = rideSpeeds.lastOrNull() ?: t.speedKmh
                val changingFast = kotlin.math.abs(t.speedKmh - previousSpeed) >= 5
                val sampleInterval = if (changingFast) 500L else 2_000L
                if (now - lastSampleAtMs >= sampleInterval) {
                    rideSpeeds += t.speedKmh
                    rideThrottles += t.throttlePosition
                    lastSampleAtMs = now
                    _liveSpeeds.value = rideSpeeds.toList()
                    _liveThrottles.value = rideThrottles.toList()
                    p.edit()
                        .putString(KEY_LIVE_SPEEDS, rideSpeeds.joinToString("_"))
                        .putString(KEY_LIVE_THROTTLES, rideThrottles.joinToString("_"))
                        .apply()
                }
                if (lastPrimaryAtMs > 0 && t.ignitionOn) {
                    val dt = (now - lastPrimaryAtMs).coerceIn(0L, 2_000L)
                    val idx = when {
                        t.speedKmh < 30 -> 0
                        t.speedKmh < 50 -> 1
                        t.speedKmh < 70 -> 2
                        else -> 3
                    }
                    bandMs[idx] += dt
                    val ecoSample = ecoSave.onFrame(t, dt, now)
                    if (t.speedKmh <= 1) {
                        idleMs += dt
                        rideEcoCountdownMs += ecoSample.countdownMs
                        if (ecoSample.stopStarted) {
                            rideEcoSaveStops++
                            FrameLog.note(
                                "ECO SAVE intelliGO stop #$rideEcoSaveStops " +
                                    "after ${idleMs / 1000}s idle")
                        }
                        // Only the engine-off ISS phase burns no fuel. The
                        // manual's 7 s "Fuel Saver Mode" countdown and the
                        // 20 s power-mode idle warning are engine-on idle.
                        if (ecoSample.phase == EcoSaveDetector.Phase.ISS_STOPPED &&
                            ecoSample.engineOffMs > 0L
                        ) {
                            rideIssRpmMs += ecoSample.engineOffMs
                            rideIssMs = maxOf(rideIssRpmMs, rideIssCounterMs)
                        }
                    }
                }
                // Coach counters: overspeed vs the rider's own limit, Eco/Power
                // split, strong throttle while cold, and harsh brake/accel
                // events from primary-frame speed deltas (3s cooldown each so
                // one manoeuvre counts once). All feed RideCommentaryEngine.
                if (lastPrimaryAtMs > 0) {
                    val coachDt = (now - lastPrimaryAtMs).coerceIn(0L, 2_000L)
                    if (overspeedLimitKmh in 40..80 && t.speedKmh > overspeedLimitKmh) {
                        rideOverspeedMs += coachDt
                        if (t.speedKmh > rideOverspeedMaxKmh) {
                            rideOverspeedMaxKmh = t.speedKmh
                        }
                    }
                    if (t.ignitionOn) {
                        if (t.powerMode) ridePowerModeMs += coachDt
                        else rideEcoModeMs += coachDt
                    }
                    if (t.engineTempC in 1 until 57 && t.throttlePosition >= 60) {
                        rideColdHeavyMs += coachDt
                    }
                    if (lastEventSpeedKmh >= 0 && lastEventAtMs > 0) {
                        val evtDtMs = now - lastEventAtMs
                        if (evtDtMs in 100L..2_500L) {
                            val delta = t.speedKmh - lastEventSpeedKmh
                            val rate = delta * 1000.0 / evtDtMs
                            if (delta <= -12 && rate <= -10.0 &&
                                t.throttlePosition <= 40 &&
                                now - lastHarshBrakeAtMs >= 3_000L) {
                                rideHarshBrakeCount++
                                lastHarshBrakeAtMs = now
                            }
                            if (delta >= 12 && rate >= 10.0 &&
                                t.throttlePosition >= 50 &&
                                now - lastHarshAccelAtMs >= 3_000L) {
                                rideHarshAccelCount++
                                lastHarshAccelAtMs = now
                            }
                        }
                    }
                }
                lastEventSpeedKmh = t.speedKmh
                lastEventAtMs = now
                lastPrimaryAtMs = now
            }
        }
    }

    /** Called on GATT disconnected (guarded so it only finalises once). */
    fun onDisconnected() {
        if (!active) return
        val finishedStart = rideStartMs
        active = false
        // A mid-ride checkpoint may already have been uploaded. Clear that flag
        // before the final snapshot, otherwise the full ride is never sent.
        clearSyncedFor(finishedStart)
        // Remember when the link dropped so a reconnect inside the grace window
        // resumes this ride. We deliberately keep the ride counters and samples
        // in memory instead of throwing them away here.
        lastDisconnectedMs = System.currentTimeMillis()
        lastSpeedAtMs = 0L
        // Freeze the graph on screen after the link drops. Only the next
        // connect/ride start clears it. Persist the last samples as well so a
        // process restart still shows the most recent ride.
        _liveSpeeds.value = rideSpeeds.toList()
        _liveThrottles.value = rideThrottles.toList()
        prefs?.edit()
            ?.putString(KEY_LIVE_SPEEDS, rideSpeeds.joinToString("_"))
            ?.putString(KEY_LIVE_THROTTLES, rideThrottles.joinToString("_"))
            ?.apply()
        // Checkpoint now: if the phone is killed during the outage, the saved
        // ride is still complete up to the last frame we received.
        persistRideSnapshot()
        // One calibration line per disconnect for the previously-unused
        // fields (see UnusedMetrics). A resumed ride logs again with its
        // cumulative totals when it finally ends.
        FrameLog.note(rideUnusedMetrics.logLine())
        FrameLog.note(
            "ECO SAVE ride=${rideStartMs} countdown=${rideEcoCountdownMs / 1000}s " +
                "stops=$rideEcoSaveStops rpmOff=${rideIssRpmMs / 1000}s " +
                "counterOff=${rideIssCounterMs / 1000}s " +
                "engineOnIdle=${(idleMs - rideIssMs).coerceAtLeast(0L) / 1000}s " +
                "clusterMileage=$rideTripMileageKmpl")
        pendingMapsEtaMinutes = -1
        // The ride is now saved locally: refresh the Last ride widget.
        appContext?.let { WidgetUpdater.refresh(it) }
    }

    /**
     * An explicit Disconnect means the rider is finished - the next connect
     * must start a fresh ride rather than resume the old one.
     */
    fun discardResumableRide() {
        lastDisconnectedMs = 0L
        rideStartOdo = null
        rideLastOdo = null
        rideTripMileageKmpl = 0
        loggedMissingMileageStart = 0L
        rideStartBatteryMinV = 0.0
        rideCruiseRatios.clear()
        rideZeroToSixtyRaw = 0
        rideMaxEngineTempC = 0
        rideUnusedMetrics.reset()
        rideOverspeedMs = 0L
        rideOverspeedMaxKmh = 0
        rideHarshBrakeCount = 0
        rideHarshAccelCount = 0
        rideEcoModeMs = 0L
        ridePowerModeMs = 0L
        rideColdHeavyMs = 0L
        rideIssMs = 0L
        rideIssRpmMs = 0L
        rideIssCounterMs = 0L
        ecoSave.reset()
        rideEcoCountdownMs = 0L
        rideEcoSaveStops = 0
        lastEventSpeedKmh = -1
        lastEventAtMs = 0L
        active = false
    }

    /**
     * Write the in-progress ride into the saved list, replacing the previous
     * snapshot of the same ride. Called on disconnect and periodically during
     * the ride so a BLE drop or process kill can never lose the ride.
     */
    private fun persistRideSnapshot() {
        val start = rideStartOdo
        val end = rideLastOdo
        rememberRideEndOdo(end)
        val odoDelta = if (start != null && end != null && end > start) end - start else 0.0
        // Prefer the odometer when it agrees with the speed trace; fall back to
        // integrated speed when the odometer is stuck or far too coarse. This
        // is the fix for rides being saved as 0.1 km instead of 12 km.
        val distance = chooseRideDistance(odoDelta, integratedKm)
        if (distance <= 0.0) return
        val durationMs = (System.currentTimeMillis() - rideStartMs).coerceAtLeast(1000)
        val durationMin = durationMs / 60_000L
        val avg = distance / (durationMs / 3_600_000.0)
        val unusedMetrics = rideUnusedMetrics.snapshot()
        val ride = Ride(
            startedAt = rideStartMs,
            endedAt = System.currentTimeMillis(),
            distanceKm = distance,
            avgSpeedKmh = avg,
            topSpeedKmh = _liveTopSpeed.value,
            durationMin = durationMin,
            bandMs = bandMs.copyOf(),
            idleMs = idleMs,
            maxRpm = maxRpm,
            speedSamples = rideSpeeds.toList(),
            throttleSamples = rideThrottles.toList(),
            mapsEtaMinutes = rideMapsEtaMinutes,
            // Trip mileage exactly as the cluster reported it on 0x19. Never
            // substitute a hand-calculated fuel/distance figure: 0 means the
            // cluster gave no usable value this ride, and the UI hides it.
            tripMileageKmpl = ClusterMileage.forRide(rideTripMileageKmpl),
            overspeedMs = rideOverspeedMs,
            overspeedMaxKmh = rideOverspeedMaxKmh,
            harshBrakeCount = rideHarshBrakeCount,
            harshAccelCount = rideHarshAccelCount,
            ecoModeMs = rideEcoModeMs,
            powerModeMs = ridePowerModeMs,
            coldHeavyThrottleMs = rideColdHeavyMs,
            issMs = rideIssMs,
            startBatteryMinV = rideStartBatteryMinV,
            cruiseRpmPerKmh = if (rideCruiseRatios.isEmpty()) 0.0
                else rideCruiseRatios.sorted()[rideCruiseRatios.size / 2],
            zeroToSixtyRaw = rideZeroToSixtyRaw,
            maxEngineTempC = rideMaxEngineTempC,
            issStops = unusedMetrics.issStops,
            clusterAvgSpeedKmh = unusedMetrics.avgSpeedKmh,
            injVolDelta = unusedMetrics.injVolDelta,
            engineRunDelta = unusedMetrics.engineRunDelta,
            distTravDelta = unusedMetrics.distTravDelta,
            injTimeMax = unusedMetrics.injTimeMax,
            isgBlinkMax = unusedMetrics.isgBlinkMax,
            otaMax = unusedMetrics.otaMax,
            fromLat = rideFromLat,
            fromLng = rideFromLng,
            fromPlace = rideFromPlace,
            toLat = rideToLat,
            toLng = rideToLng,
            toPlace = rideToPlace,
        )
        if (ride.tripMileageKmpl == 0 && loggedMissingMileageStart != ride.startedAt) {
            loggedMissingMileageStart = ride.startedAt
            FrameLog.note("RIDE tripMileage=0 (no usable 0x19 economy this ride)")
        }
        // A ride finalised from saved/imported data can carry a higher top than
        // this session saw live; keep the all-time best in step with the Rides tab.
        if (ride.topSpeedKmh > _allTimeTopSpeed.value) {
            _allTimeTopSpeed.value = ride.topSpeedKmh
            prefs?.edit()?.putInt(KEY_ALL_TIME_TOP, ride.topSpeedKmh)?.apply()
        }
        val updated = listOf(ride) + _rides.value.filter { it.startedAt != ride.startedAt }
        _rides.value = updated
        refreshWeeklyStats()
        // commit(), not apply(): installing an update or a system kill right
        // after a ride must not discard a queued write. This is a rare, tiny
        // write, so the synchronous durability is worth it.
        prefs?.edit()
            ?.putString(KEY_RIDES, serialiseRides(updated))
            ?.putString(
                KEY_SAMPLES + ride.startedAt,
                ride.speedSamples.joinToString("_") + "|" + ride.throttleSamples.joinToString("_"),
            )
            ?.commit()
    }

    /** Last engine-run timestamp, persisted so warm-up survives restarts. */
    var warmupLastRunMs: Long
        get() = prefs?.getLong(KEY_WARMUP_LAST, 0L) ?: 0L
        set(value) { prefs?.edit()?.putLong(KEY_WARMUP_LAST, value)?.apply() }

    /**
     * IST day (yyyy-MM-dd) the cold-start warm-up last completed. Persisted
     * locally and synced in app-state so an update/restart later the same
     * day does not restart the cold-start sequence; also drives the
     * once-per-day behavior in ColdStartTracker.
     */
    var warmupCompletedDay: String
        get() = prefs?.getString(KEY_WARMUP_COMPLETED_DAY, "").orEmpty()
        // commit(), not apply(): this is written once per day, usually right
        // before an update/kill - an async apply() could still be lost then,
        // which restarted the cold-start sequence after the update.
        set(value) { prefs?.edit()?.putString(KEY_WARMUP_COMPLETED_DAY, value)?.commit() }

    /**
     * Merge rides pulled from `jc_rides` after a reinstall or preference wipe.
     * Local rides win on a clash (they may contain newer live samples), and all
     * restored rows are marked synced so they are not uploaded a second time.
     */
    /** Returns the number of cloud rows newly added to the local list. */
    fun restoreFromCloud(cloud: List<Ride>): Int {
        val localBefore = _rides.value
        val cloudStarts = cloud.mapTo(HashSet()) { it.startedAt }
        // A locally "synced" flag is not proof the cloud row still exists. Old
        // app versions could mark a partial checkpoint synced; recover by
        // re-uploading the full local ride when the cloud row is absent.
        localBefore.forEach { local ->
            if (local.startedAt !in cloudStarts) syncedIds -= local.startedAt
        }

        val byStart = LinkedHashMap<Long, Ride>()
        localBefore.forEach { byStart[it.startedAt] = it }
        // Only rows actually taken from the cloud are synced. A local ride that
        // wins a key clash may hold newer samples and still needs an upsert.
        val cloudTaken = HashSet<Long>()
        cloud.forEach { r ->
            val local = byStart[r.startedAt]
            if (local == null) {
                byStart[r.startedAt] = r
                cloudTaken += r.startedAt
            } else if (local.startedAt in syncedIds &&
                r.distanceKm + 0.01 < local.distanceKm) {
                // Older no-conflict upserts could leave a tiny cloud fragment
                // beside a complete local ride. Local wins; queue a full upsert.
                syncedIds -= local.startedAt
            }
        }
        val merged = byStart.values.sortedByDescending { it.startedAt }.take(MAX_RIDES)
        _rides.value = merged
        refreshWeeklyStats()
        val editor = prefs?.edit()
        editor?.putString(KEY_RIDES, serialiseRides(merged))
        merged.forEach { r ->
            editor?.putString(
                KEY_SAMPLES + r.startedAt,
                r.speedSamples.joinToString("_") + "|" + r.throttleSamples.joinToString("_"),
            )
        }
        cloudTaken.forEach { syncedIds += it }
        editor?.putString(KEY_SYNCED, syncedIds.joinToString(","))
        // A historic ride outside the 50 shown can still hold the all-time best.
        val best = maxOf(
            merged.maxOfOrNull { it.topSpeedKmh } ?: 0,
            cloud.maxOfOrNull { it.topSpeedKmh } ?: 0,
        )
        if (best > _allTimeTopSpeed.value) {
            _allTimeTopSpeed.value = best
            editor?.putInt(KEY_ALL_TIME_TOP, best)
        }
        editor?.apply()
        return cloudTaken.size
    }

    /** Rides not yet confirmed by Supabase, newest first. */
    fun unsyncedRides(): List<Ride> = _rides.value.filter { it.startedAt !in syncedIds }

    /** startedAt of the ride in progress, or 0 when no ride is active. */
    fun activeRideStartMs(): Long = if (active) rideStartMs else 0L

    /** True until the active ride has a captured origin coordinate/name. */
    fun needsStartPlace(): Boolean =
        active && rideFromLat == 0.0 && rideFromLng == 0.0 && rideFromPlace.isBlank()

    /**
     * Attach asynchronously geocoded from/to coordinates and names to the
     * active ride and/or its already-checkpointed history row. Coordinates are
     * accepted even when reverse geocoding fails; blank names never erase a
     * name that arrived earlier.
     */
    fun updateRidePlaces(
        startedAt: Long,
        fromLat: Double = 0.0,
        fromLng: Double = 0.0,
        fromPlace: String? = null,
        toLat: Double = 0.0,
        toLng: Double = 0.0,
        toPlace: String? = null,
    ) {
        if (startedAt <= 0L) return
        val hasFromCoord = fromLat != 0.0 && fromLng != 0.0
        val hasToCoord = toLat != 0.0 && toLng != 0.0
        if (active && rideStartMs == startedAt) {
            if (hasFromCoord) {
                rideFromLat = fromLat
                rideFromLng = fromLng
            }
            if (!fromPlace.isNullOrBlank()) rideFromPlace = fromPlace.take(120)
            if (hasToCoord) {
                rideToLat = toLat
                rideToLng = toLng
            }
            if (!toPlace.isNullOrBlank()) rideToPlace = toPlace.take(120)
        }
        val index = _rides.value.indexOfFirst { it.startedAt == startedAt }
        if (index < 0) return
        val old = _rides.value[index]
        val updated = old.copy(
            fromLat = if (hasFromCoord) fromLat else old.fromLat,
            fromLng = if (hasFromCoord) fromLng else old.fromLng,
            fromPlace = fromPlace?.takeIf { it.isNotBlank() }?.take(120) ?: old.fromPlace,
            toLat = if (hasToCoord) toLat else old.toLat,
            toLng = if (hasToCoord) toLng else old.toLng,
            toPlace = toPlace?.takeIf { it.isNotBlank() }?.take(120) ?: old.toPlace,
        )
        if (updated == old) return
        val list = _rides.value.toMutableList().also { it[index] = updated }
        _rides.value = list
        syncedIds.remove(startedAt)
        prefs?.edit()
            ?.putString(KEY_RIDES, serialiseRides(list))
            ?.putString(KEY_SYNCED, syncedIds.joinToString(","))
            ?.apply()
    }

    /**
     * One-line eco summary for the dash at ignition-off: eco score (0-100)
     * from the live accumulators, plus the cluster's trip mileage. Null
     * for short/unscored rides so driveway hops don't spam the dash.
     */
    fun ecoFlashText(): String? {
        if (!active) return null
        val startOdo = rideStartOdo ?: return null
        val odoDelta = ((rideLastOdo ?: startOdo) - startOdo).coerceAtLeast(0.0)
        val distance = chooseRideDistance(odoDelta, integratedKm)
        if (distance < 1.0) return null
        val durationMs = (System.currentTimeMillis() - rideStartMs).coerceAtLeast(60_000L)
        val pseudo = Ride(
            startedAt = rideStartMs,
            endedAt = System.currentTimeMillis(),
            distanceKm = distance,
            avgSpeedKmh = distance / (durationMs / 3_600_000.0),
            topSpeedKmh = _liveTopSpeed.value,
            durationMin = durationMs / 60_000L,
            idleMs = idleMs,
            maxRpm = maxRpm,
            speedSamples = rideSpeeds.toList(),
            throttleSamples = rideThrottles.toList(),
            tripMileageKmpl = rideTripMileageKmpl,
        )
        val eco = RideAnalytics.ecoScore(pseudo)
        if (eco.samples < 10) return null
        return if (rideTripMileageKmpl > 0) "${eco.score} · $rideTripMileageKmpl KM/L"
        else "${eco.score}"
    }

    /** Mark a ride as successfully uploaded so it is not retried forever. */
    fun markSynced(id: Long) {
        if (!syncedIds.add(id)) return
        prefs?.edit()?.putString(KEY_SYNCED, syncedIds.joinToString(","))?.apply()
    }

    /**
     * A 15-second checkpoint can be uploaded mid-ride. Forget that sync flag
     * when the ride ends so the complete journey replaces the partial cloud
     * row; the (user, client_id) key makes the upsert overwrite it safely.
     */
    fun clearSyncedFor(id: Long) {
        if (!syncedIds.remove(id)) return
        prefs?.edit()?.putString(KEY_SYNCED, syncedIds.joinToString(","))?.apply()
    }

    /** Called when Bluetooth disconnects: remember where the scooter is parked. */
    fun saveParkedLocation(
        lat: Double,
        lng: Double,
        atMs: Long = System.currentTimeMillis(),
        approximate: Boolean = false,
        accuracyM: Float = 0f,
    ) {
        val location = ParkedLocation(lat, lng, atMs, approximate, accuracyM)
        _parkedLocation.value = location
        // commit(), not apply(): a disconnect is often followed immediately by
        // the system freezing/killing the app. apply() only queues the write and
        // the spot was lost on the next cold start. This is a tiny, rare write.
        prefs?.edit()
            ?.putLong(KEY_PARK_LAT, java.lang.Double.doubleToRawLongBits(lat))
            ?.putLong(KEY_PARK_LNG, java.lang.Double.doubleToRawLongBits(lng))
            ?.putLong(KEY_PARK_MS, atMs)
            ?.putBoolean(KEY_PARK_APPROX, approximate)
            ?.putFloat(KEY_PARK_ACCURACY, accuracyM)
            ?.commit()
    }

    private fun String.parseSamples(): List<Int> =
        if (isBlank()) emptyList() else split("_").mapNotNull { it.toIntOrNull() }

    private fun serialiseRides(list: List<Ride>): String = list.take(MAX_RIDES).joinToString(";") { r ->
        listOf(
            r.startedAt, r.endedAt,
            (r.distanceKm * 100).toLong(), (r.avgSpeedKmh * 10).toLong(),
            r.topSpeedKmh.toLong(), r.durationMin,
            r.bandMs[0], r.bandMs[1], r.bandMs[2], r.bandMs[3],
            r.idleMs, r.maxRpm.toLong(), r.mapsEtaMinutes.toLong(),
            r.tripMileageKmpl.toLong(),
            // Coach counters (fields 14..20 in the 21-field format).
            r.overspeedMs, r.overspeedMaxKmh.toLong(), r.harshBrakeCount.toLong(),
            r.harshAccelCount.toLong(), r.ecoModeMs, r.powerModeMs,
            r.coldHeavyThrottleMs, r.issMs,
            // Health-trend fields (22..24); older rows parse as 0.
            (r.startBatteryMinV * 100).toLong(), (r.cruiseRpmPerKmh * 10).toLong(),
            r.zeroToSixtyRaw.toLong(), r.maxEngineTempC.toLong(),
            // Previously-unused probe fields (26..33); older rows parse as 0.
            r.issStops.toLong(), r.clusterAvgSpeedKmh.toLong(),
            r.injVolDelta.toLong(), r.engineRunDelta.toLong(),
            r.distTravDelta.toLong(), r.injTimeMax.toLong(),
            r.isgBlinkMax.toLong(), r.otaMax.toLong(),
            // From/to place fields (34..39). Names are encoded because the
            // row format itself is comma/semicolon delimited.
            (r.fromLat * 1_000_000.0).toLong(),
            (r.fromLng * 1_000_000.0).toLong(),
            encodePlaceField(r.fromPlace),
            (r.toLat * 1_000_000.0).toLong(),
            (r.toLng * 1_000_000.0).toLong(),
            encodePlaceField(r.toPlace),
        ).joinToString(",")
    }

    private fun encodePlaceField(value: String): String =
        runCatching { java.net.URLEncoder.encode(value, "UTF-8") }
            .getOrDefault(value)
            .replace(",", "%2C")
            .replace(";", "%3B")

    private fun decodePlaceField(value: String?): String =
        if (value.isNullOrBlank()) ""
        else runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun parseRides(raw: String): List<Ride> {
        if (raw.isBlank()) return emptyList()
        return raw.split(";").mapNotNull { part ->
            val f = part.split(",")
            runCatching {
                when {
                    // 21-field format: 14-field base + coach counters at 14..20.
                    // Must precede the legacy >=16 branch, whose indices differ.
                    f.size >= 21 -> Ride(
                        startedAt = f[0].toLong(),
                        endedAt = f[1].toLong(),
                        distanceKm = f[2].toLong() / 100.0,
                        avgSpeedKmh = f[3].toLong() / 10.0,
                        topSpeedKmh = f[4].toInt(),
                        durationMin = f[5].toLong(),
                        bandMs = longArrayOf(
                            f[6].toLong(), f[7].toLong(), f[8].toLong(), f[9].toLong()),
                        idleMs = f[10].toLong(),
                        maxRpm = f[11].toInt(),
                        mapsEtaMinutes = f[12].toInt(),
                        tripMileageKmpl = f[13].toInt(),
                        overspeedMs = f[14].toLong(),
                        overspeedMaxKmh = f[15].toInt(),
                        harshBrakeCount = f[16].toInt(),
                        harshAccelCount = f[17].toInt(),
                        ecoModeMs = f[18].toLong(),
                        powerModeMs = f[19].toLong(),
                        coldHeavyThrottleMs = f[20].toLong(),
                        // Added later: old 21-field rows simply have no ISS.
                        issMs = f.getOrNull(21)?.toLongOrNull() ?: 0L,
                        // Health-trend fields (22..24), absent on older rows.
                        startBatteryMinV = (f.getOrNull(22)?.toLongOrNull() ?: 0L) / 100.0,
                        cruiseRpmPerKmh = (f.getOrNull(23)?.toLongOrNull() ?: 0L) / 10.0,
                        zeroToSixtyRaw = f.getOrNull(24)?.toIntOrNull() ?: 0,
                        maxEngineTempC = f.getOrNull(25)?.toIntOrNull() ?: 0,
                        // Previously-unused probe fields (26..33), absent on
                        // older rows.
                        issStops = f.getOrNull(26)?.toIntOrNull() ?: 0,
                        clusterAvgSpeedKmh = f.getOrNull(27)?.toIntOrNull() ?: 0,
                        injVolDelta = f.getOrNull(28)?.toIntOrNull() ?: 0,
                        engineRunDelta = f.getOrNull(29)?.toIntOrNull() ?: 0,
                        distTravDelta = f.getOrNull(30)?.toIntOrNull() ?: 0,
                        injTimeMax = f.getOrNull(31)?.toIntOrNull() ?: 0,
                        isgBlinkMax = f.getOrNull(32)?.toIntOrNull() ?: 0,
                        otaMax = f.getOrNull(33)?.toIntOrNull() ?: 0,
                        fromLat = (f.getOrNull(34)?.toLongOrNull() ?: 0L) / 1_000_000.0,
                        fromLng = (f.getOrNull(35)?.toLongOrNull() ?: 0L) / 1_000_000.0,
                        fromPlace = decodePlaceField(f.getOrNull(36)),
                        toLat = (f.getOrNull(37)?.toLongOrNull() ?: 0L) / 1_000_000.0,
                        toLng = (f.getOrNull(38)?.toLongOrNull() ?: 0L) / 1_000_000.0,
                        toPlace = decodePlaceField(f.getOrNull(39)),
                    )
                    // Legacy 16-field format: 11=ISS, 12/13=fuel bars, 14=maxRpm, 15=ETA.
                    f.size >= 16 -> Ride(
                        startedAt = f[0].toLong(),
                        endedAt = f[1].toLong(),
                        distanceKm = f[2].toLong() / 100.0,
                        avgSpeedKmh = f[3].toLong() / 10.0,
                        topSpeedKmh = f[4].toInt(),
                        durationMin = f[5].toLong(),
                        bandMs = longArrayOf(
                            f[6].toLong(), f[7].toLong(), f[8].toLong(), f[9].toLong(),
                        ),
                        idleMs = f[10].toLong(),
                        maxRpm = f[14].toInt(),
                        mapsEtaMinutes = f[15].toInt(),
                    )
                    f.size == 15 -> Ride(
                        startedAt = f[0].toLong(),
                        endedAt = f[1].toLong(),
                        distanceKm = f[2].toLong() / 100.0,
                        avgSpeedKmh = f[3].toLong() / 10.0,
                        topSpeedKmh = f[4].toInt(),
                        durationMin = f[5].toLong(),
                        bandMs = longArrayOf(
                            f[6].toLong(), f[7].toLong(), f[8].toLong(), f[9].toLong()),
                        idleMs = f[10].toLong(),
                        maxRpm = f[14].toInt(),
                    )
                    // 14-field format: 11=maxRpm, 12=mapsEtaMinutes, 13=tripMileageKmpl.
                    f.size >= 14 -> Ride(
                        startedAt = f[0].toLong(),
                        endedAt = f[1].toLong(),
                        distanceKm = f[2].toLong() / 100.0,
                        avgSpeedKmh = f[3].toLong() / 10.0,
                        topSpeedKmh = f[4].toInt(),
                        durationMin = f[5].toLong(),
                        bandMs = longArrayOf(
                            f[6].toLong(), f[7].toLong(), f[8].toLong(), f[9].toLong()),
                        idleMs = f[10].toLong(),
                        maxRpm = f[11].toInt(),
                        mapsEtaMinutes = f[12].toInt(),
                        tripMileageKmpl = f[13].toInt(),
                    )
                    // Previous 13-field format: 11=maxRpm, 12=mapsEtaMinutes.
                    f.size >= 13 -> Ride(
                        startedAt = f[0].toLong(),
                        endedAt = f[1].toLong(),
                        distanceKm = f[2].toLong() / 100.0,
                        avgSpeedKmh = f[3].toLong() / 10.0,
                        topSpeedKmh = f[4].toInt(),
                        durationMin = f[5].toLong(),
                        bandMs = longArrayOf(
                            f[6].toLong(), f[7].toLong(), f[8].toLong(), f[9].toLong()),
                        idleMs = f[10].toLong(),
                        maxRpm = f[11].toInt(),
                        mapsEtaMinutes = f[12].toInt(),
                    )
                    f.size == 6 -> Ride(
                        startedAt = f[0].toLong(),
                        endedAt = f[1].toLong(),
                        distanceKm = f[2].toLong() / 100.0,
                        avgSpeedKmh = f[3].toLong() / 10.0,
                        topSpeedKmh = f[4].toInt(),
                        durationMin = f[5].toLong(),
                    )
                    else -> return@mapNotNull null
                }
            }.getOrNull()
        }
    }
}

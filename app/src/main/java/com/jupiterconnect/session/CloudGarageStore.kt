package com.jupiterconnect.session

import android.content.Context
import android.content.SharedPreferences
import com.jupiterconnect.R
import com.jupiterconnect.sync.SupabaseClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The one vehicle both apps agree on; Meridian seeds the same name. */
const val JUPITER_VEHICLE = "Jupiter 125"

/** A service record pulled from Meridian's maintenance_logs (amount in paise). */
data class ServiceRecord(
    val dateIst: String,
    val serviceType: String,
    val odometerKm: Int?,
    val amountPaise: Long,
    val notes: String,
)

/** An open/reported service issue pulled from vehicle_service_issues. */
data class ServiceIssue(
    val title: String,
    val notes: String,
    val severity: String,
    val status: String,
    val odometerKm: Int?,
    val atLabel: String,
    /** Server row id; blank only for rows cached before ids were pulled. */
    val id: String = "",
)

/** General service is due 3000 km after the last one; reminders start at 2700. */
const val SERVICE_INTERVAL_KM = 3000
const val SERVICE_REMINDER_FROM_KM = 2700
const val SERVICE_REMINDER_STEP_KM = 50

/** Result of the general-service interval calculation (all values nullable). */
data class NextService(val lastKm: Int?, val dueKm: Int?, val kmLeft: Int?)

/** Odometer milestones at which a service reminder should fire. */
fun serviceReminderMilestones(lastKm: Int?): List<Int> {
    if (lastKm == null) return emptyList()
    return (SERVICE_REMINDER_FROM_KM..SERVICE_INTERVAL_KM step SERVICE_REMINDER_STEP_KM)
        .map { lastKm + it }
}

/** One cloud fuel row, reduced to primitives so mapping is pure and testable. */
internal data class FillRow(
    val date: String,
    val odometerKm: Double,
    val liters: Double,
    val amountPaise: Long,
    val station: String,
)

private val GENERAL_SERVICE_TYPES = setOf(
    "General Service", "General service", "general service", "general",
)

/**
 * Map cloud fuel rows into [FuelFill]s. Distance and mileage come from
 * consecutive readings in odometer order (not date order); the returned list
 * keeps the cloud's date-ascending order. Non-positive deltas clamp to zero so
 * a null/zero odometer or a repeated reading cannot produce negative distance.
 */
internal fun mapFillRows(rows: List<FillRow>): List<FuelFill> {
    val distance = DoubleArray(rows.size)
    val mileage = DoubleArray(rows.size)
    val byOdometer = rows.indices.sortedBy { rows[it].odometerKm }
    for (i in 1 until byOdometer.size) {
        val curr = byOdometer[i]
        val prev = byOdometer[i - 1]
        val delta = rows[curr].odometerKm - rows[prev].odometerKm
        if (delta > 0) {
            distance[curr] = delta
            val liters = rows[curr].liters
            if (liters > 0) mileage[curr] = delta / liters
        }
    }
    return rows.mapIndexed { index, row ->
        FuelFill(
            no = index + 1,
            dateIst = row.date.take(10),
            odometerKm = row.odometerKm,
            distanceKm = distance[index],
            liters = row.liters,
            amountPaise = row.amountPaise,
            mileageKmpl = mileage[index],
            station = row.station,
        )
    }
}

/**
 * Next general service from real cloud records. Only general-service rows
 * count (specialist work does not reset the 3000 km interval); the most recent
 * by IST date wins.
 */
internal fun nextServiceFromRecords(
    records: List<ServiceRecord>,
    currentKm: Double,
    intervalKm: Int = SERVICE_INTERVAL_KM,
): NextService {
    val last = records
        .filter { it.serviceType.trim() in GENERAL_SERVICE_TYPES }
        .maxByOrNull { it.dateIst }
    val lastKm = last?.odometerKm
    val dueKm = lastKm?.let { it + intervalKm }
    val kmLeft = dueKm?.let { (it - currentKm).toInt() }
    return NextService(lastKm = lastKm, dueKm = dueKm, kmLeft = kmLeft)
}

/** Total lifetime service spend in paise. */
internal fun totalServicePaise(records: List<ServiceRecord>): Long =
    records.sumOf { it.amountPaise }

/**
 * Read-only mirror of Meridian's garage tables. Supabase is the source of
 * truth: [pull] overwrites the local cache on every reconnect, while [init]
 * restores the last successful pull for offline viewing. Nothing here writes
 * fuel or service rows back to the cloud.
 */
object CloudGarageStore {
    private const val PREFS = "jupiter_cloud_garage"
    private const val KEY_FILLS = "fills"
    private const val KEY_MAINTENANCE = "maintenance"
    private const val KEY_ISSUES = "issues"
    private const val KEY_ODO = "odometer_km"
    private const val KEY_LABEL = "sync_label"

    private const val FILLS_QUERY =
        "select=id,date,odometer,liters,amount,price_per_liter,station,note&order=date.asc"
    private const val MAINTENANCE_QUERY =
        "select=id,date,service_type,odometer,amount,notes&order=date.desc"
    private const val ISSUES_QUERY =
        "select=id,title,notes,severity,status,odometer_km,created_at,fixed_at&order=created_at.desc"
    private val odoQuery =
        "select=vehicle,current_km,recorded_at,source&vehicle=eq." +
            JUPITER_VEHICLE.replace(" ", "%20")

    private var prefs: SharedPreferences? = null

    /** Fuel is owned by FuelLogStore, which the Rides screens already collect. */
    val fills: StateFlow<List<FuelFill>> get() = FuelLogStore.fills

    private val _maintenance = MutableStateFlow<List<ServiceRecord>>(emptyList())
    val maintenance: StateFlow<List<ServiceRecord>> = _maintenance.asStateFlow()

    private val _issues = MutableStateFlow<List<ServiceIssue>>(emptyList())
    val issues: StateFlow<List<ServiceIssue>> = _issues.asStateFlow()

    private val _odometerKm = MutableStateFlow(0.0)
    val odometerKm: StateFlow<Double> = _odometerKm.asStateFlow()

    private val _lastSyncLabel = MutableStateFlow("Not synced yet")
    val lastSyncLabel: StateFlow<String> = _lastSyncLabel.asStateFlow()

    /** Called when the phone loses connectivity: cached data stays visible. */
    fun markOffline() {
        _lastSyncLabel.value = "Offline - showing cached data"
    }

    /**
     * Adopt an odometer value that the cloud RPC has just accepted. Keeping the
     * cache in step means the UI and the next app-state backup show the reading
     * that is actually stored on the backend, not a stale local copy.
     */
    fun adoptOdometer(km: Double) {
        if (km <= _odometerKm.value) return
        _odometerKm.value = km
        prefs?.edit()?.putFloat(KEY_ODO, km.toFloat())?.apply()
    }

    /** Restore the last good pull so the UI has data before a network round-trip. */
    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val p = prefs ?: return
        runCatching {
            val cachedFills = p.getString(KEY_FILLS, null)
            if (!cachedFills.isNullOrBlank()) {
                FuelLogStore.setFills(mapFillRows(fillRows(JSONArray(cachedFills))))
            } else if (!SupabaseClient.isSignedIn()) {
                // Display-only fallback so past-month bars are not blank before
                // the first cloud pull. Never uploaded; a successful pull
                // overwrites this with the real Meridian data.
                FuelLogStore.setFills(bundledFills(context))
            }
            p.getString(KEY_MAINTENANCE, null)?.let { _maintenance.value = serviceRecords(JSONArray(it)) }
            p.getString(KEY_ISSUES, null)?.let { _issues.value = serviceIssues(JSONArray(it)) }
            if (p.contains(KEY_ODO)) _odometerKm.value = p.getFloat(KEY_ODO, 0f).toDouble()
            p.getString(KEY_LABEL, null)?.let { _lastSyncLabel.value = it }
        }
    }

    /** Pull all four garage tables. Never throws; failure is a short label. */
    suspend fun pull(token: String) {
        val failed = mutableListOf<String>()
        var detail = ""
        // Capture each failure's reason immediately: lastError is cleared by a
        // later successful pull, which used to leave the label without detail.
        suspend fun fetch(table: String, query: String, name: String): JSONArray? {
            val rows = SupabaseClient.getTable(table, query, token)
            if (rows == null) {
                failed += name
                if (detail.isBlank()) detail = SupabaseClient.lastError.orEmpty()
            }
            return rows
        }
        try {
            val fillJson = fetch("fuel_fills", FILLS_QUERY, "fuel")
            val maintJson = fetch("maintenance_logs", MAINTENANCE_QUERY, "service")
            val issueJson = fetch("vehicle_service_issues", ISSUES_QUERY, "issues")
            val odoJson = fetch("vehicle_odometer", odoQuery, "odometer")

            // A failed fetch must never wipe the last good offline cache: keep
            // the existing value for that table and persist only real results.
            val fills = if (fillJson != null) mapFillRows(fillRows(fillJson))
            else FuelLogStore.fills.value
            FuelLogStore.setFills(fills)
            val records = if (maintJson != null) serviceRecords(maintJson).also {
                _maintenance.value = it
            } else _maintenance.value
            val issues = if (issueJson != null) serviceIssues(issueJson).also {
                _issues.value = it
            } else _issues.value
            // A missing vehicle row must not wipe a good cached reading to 0.
            odoJson?.optJSONObject(0)?.let { row ->
                _odometerKm.value = row.optDouble("current_km", _odometerKm.value)
            }
            // The cloud odometer is the floor for the local last reading, so
            // Home shows the real value after an update/reinstall too.
            RideStore.adoptCloudOdometer(_odometerKm.value)

            val suffix = detail.let { if (it.isBlank()) "" else " ($it)" }
            val label = if (failed.isEmpty()) "Synced ${timeLabel()}"
            else "Sync failed: ${failed.joinToString(", ")}$suffix"
            _lastSyncLabel.value = label
            persist(fills, records, issues, _odometerKm.value, label)
        } catch (e: CancellationException) {
            // A newer Sync tap cancels this pull; it is not a failed pull.
            throw e
        } catch (e: Exception) {
            _lastSyncLabel.value = "Sync error: ${e.message?.take(48) ?: "unknown"}"
        }
    }

    /** Write a new service issue to the cloud, then refresh the whole cache. */
    suspend fun addIssue(
        token: String,
        title: String,
        notes: String,
        severity: String,
        odometerKm: Int,
    ): String? {
        val error = SupabaseClient.insertServiceIssue(
            token, title, notes, severity, odometerKm)
        if (error != null) {
            _lastSyncLabel.value = "Issue not saved: ${error.take(60)}"
            return error
        }
        pull(token)
        return null
    }

    /**
     * Mark an issue resolved: delete its cloud row and remove it locally, so
     * it disappears from both lists at once. If the table's delete policy
     * silently matches nothing (verified by re-reading the row), the issue is
     * patched to resolved instead and the pull filter keeps it hidden.
     * Returns null on success, else a short error (the issue stays listed).
     */
    suspend fun resolveIssue(token: String, issue: ServiceIssue): String? {
        var target = issue
        if (target.id.isBlank()) {
            // Rows cached before server ids were pulled: refresh first so the
            // row can be addressed, then re-find this exact issue.
            pull(token)
            target = _issues.value.firstOrNull {
                it.title == issue.title && it.atLabel == issue.atLabel
            } ?: issue
        }
        if (target.id.isBlank()) {
            _lastSyncLabel.value = "Could not resolve: issue not on server yet"
            return "Issue not on server yet - sync and retry"
        }
        var failure: String? = null
        val deleteError = SupabaseClient.deleteServiceIssue(token, target.id)
        if (deleteError == null) {
            val rows = SupabaseClient.getTable(
                "vehicle_service_issues", "select=id&id=eq.${target.id}", token)
            if (rows != null && rows.length() == 0) {
                removeIssueLocally(target)
                return null
            }
            failure = "Issue still on server after delete"
        } else {
            failure = deleteError
        }
        val patchError = SupabaseClient.resolveServiceIssue(token, target.id)
        if (patchError == null) {
            removeIssueLocally(target)
            return null
        }
        _lastSyncLabel.value = "Issue not resolved: ${patchError.take(60)}"
        return patchError.ifBlank { failure }
    }

    /** Drop one issue from the in-memory list and the offline cache. */
    private fun removeIssueLocally(issue: ServiceIssue) {
        val remaining = _issues.value.filterNot { cached ->
            if (issue.id.isNotBlank()) cached.id == issue.id
            else cached.title == issue.title && cached.atLabel == issue.atLabel
        }
        _issues.value = remaining
        prefs?.edit()?.putString(KEY_ISSUES, writeIssues(remaining))?.apply()
    }

    private fun persist(
        fills: List<FuelFill>,
        records: List<ServiceRecord>,
        issues: List<ServiceIssue>,
        km: Double,
        label: String,
    ) {
        val p = prefs ?: return
        p.edit()
            .putString(KEY_FILLS, writeFills(fills))
            .putString(KEY_MAINTENANCE, writeRecords(records))
            .putString(KEY_ISSUES, writeIssues(issues))
            .putFloat(KEY_ODO, km.toFloat())
            .putString(KEY_LABEL, label)
            .apply()
    }

    private fun timeLabel(): String {
        val fmt = SimpleDateFormat("HH:mm", Locale.ENGLISH)
        fmt.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        return fmt.format(Date())
    }

    /** Old bundled Meridian export, used only for offline display before sync. */
    private fun bundledFills(context: Context): List<FuelFill> = runCatching {
        val raw = context.resources.openRawResource(R.raw.fuel_logs)
            .bufferedReader().use { it.readText() }
        val array = JSONObject(raw).getJSONArray("fuel_logs")
        val rows = buildList {
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                add(FillRow(
                    date = o.optString("date_ist"),
                    odometerKm = o.optDouble("odometer_km", 0.0),
                    liters = o.optDouble("liters", 0.0),
                    amountPaise = o.optLong("amount_paise", 0L),
                    station = if (o.isNull("station")) "" else o.optString("station"),
                ))
            }
        }
        mapFillRows(rows)
    }.getOrDefault(emptyList())

    private fun fillRows(array: JSONArray): List<FillRow> = buildList {
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            add(FillRow(
                date = o.optString("date"),
                odometerKm = o.optDouble("odometer", 0.0),
                liters = o.optDouble("liters", 0.0),
                amountPaise = o.optLong("amount", 0L),
                station = o.optString("station"),
            ))
        }
    }

    private fun writeFills(fills: List<FuelFill>): String {
        val array = JSONArray()
        fills.forEach { f ->
            array.put(JSONObject().apply {
                put("date", f.dateIst)
                put("odometer", f.odometerKm)
                put("liters", f.liters)
                put("amount", f.amountPaise)
                put("station", f.station)
            })
        }
        return array.toString()
    }

    private fun serviceRecords(array: JSONArray): List<ServiceRecord> = buildList {
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            add(ServiceRecord(
                dateIst = o.optString("date").take(10),
                serviceType = o.optString("service_type"),
                odometerKm = if (o.isNull("odometer")) null
                    else o.optDouble("odometer", 0.0).toInt(),
                amountPaise = o.optLong("amount", 0L),
                notes = o.optString("notes"),
            ))
        }
    }

    private fun writeRecords(records: List<ServiceRecord>): String {
        val array = JSONArray()
        records.forEach { r ->
            array.put(JSONObject().apply {
                put("date", r.dateIst)
                put("service_type", r.serviceType)
                put("odometer", r.odometerKm ?: JSONObject.NULL)
                put("amount", r.amountPaise)
                put("notes", r.notes)
            })
        }
        return array.toString()
    }

    private fun serviceIssues(array: JSONArray): List<ServiceIssue> = buildList {
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            // Resolved rows (patched fallback, or resolved in Meridian) are
            // done: never listed again on either surface.
            val status = o.optString("status")
            val fixedAt = if (o.isNull("fixed_at")) "" else o.optString("fixed_at")
            if (status.equals("resolved", true) || status.equals("closed", true) ||
                (fixedAt.isNotBlank() && fixedAt != "null")
            ) continue
            add(ServiceIssue(
                title = o.optString("title"),
                notes = o.optString("notes"),
                severity = o.optString("severity"),
                status = status,
                odometerKm = if (o.isNull("odometer_km")) null
                    else o.optDouble("odometer_km", 0.0).toInt(),
                atLabel = o.optString("created_at").take(10),
                id = if (o.isNull("id")) "" else o.optString("id"),
            ))
        }
    }

    private fun writeIssues(issues: List<ServiceIssue>): String {
        val array = JSONArray()
        issues.forEach { i ->
            array.put(JSONObject().apply {
                put("id", i.id)
                put("title", i.title)
                put("notes", i.notes)
                put("severity", i.severity)
                put("status", i.status)
                put("odometer_km", i.odometerKm ?: JSONObject.NULL)
                put("created_at", i.atLabel)
            })
        }
        return array.toString()
    }
}

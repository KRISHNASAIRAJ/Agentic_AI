package com.jupiterconnect.session

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One engine cold-start warm-up, retained for cloud restore after reinstall. */
data class ColdStartEvent(
    val atMs: Long,
    val startTempC: Int,
    val ambientC: Int,
    val targetC: Int,
    val completedAtMs: Long = 0L,
)

/**
 * Persistent cold-start history. [ColdStartTracker] is deliberately in-memory
 * and frame-driven; this store makes the fact that a cold start happened
 * survive app updates, uninstall/reinstall and a new phone via app-state sync.
 */
object ColdStartStore {
    private const val PREFS = "jupiter_cold_start"
    private const val KEY_EVENTS = "events_json"
    private const val KEY_TOTAL = "total_count"
    private const val MAX_EVENTS = 100
    private const val DUPLICATE_WINDOW_MS = 2 * 60_000L

    private var prefs: SharedPreferences? = null
    private val _events = MutableStateFlow<List<ColdStartEvent>>(emptyList())
    val events: StateFlow<List<ColdStartEvent>> = _events.asStateFlow()

    val totalCount: Int
        get() = prefs?.getInt(KEY_TOTAL, _events.value.size) ?: _events.value.size

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _events.value = parse(prefs?.getString(KEY_EVENTS, "").orEmpty())
    }

    fun recordStart(
        startTempC: Int,
        ambientC: Int,
        targetC: Int,
        atMs: Long = System.currentTimeMillis(),
    ): ColdStartEvent? {
        val p = prefs ?: return null
        val current = _events.value
        val latest = current.lastOrNull()
        // The tracker can re-anchor after a stale/hot frame downgrade. Do not
        // count that as a second physical cold start.
        if (latest != null && atMs - latest.atMs in 0..DUPLICATE_WINDOW_MS &&
            kotlin.math.abs(latest.startTempC - startTempC) <= 2
        ) {
            return latest
        }
        val event = ColdStartEvent(atMs, startTempC, ambientC, targetC)
        val next = (current + event).takeLast(MAX_EVENTS)
        persist(p, next, (p.getInt(KEY_TOTAL, current.size) + 1).coerceAtLeast(next.size))
        return event
    }

    fun markLatestReady(completedAtMs: Long = System.currentTimeMillis()) {
        val p = prefs ?: return
        val current = _events.value
        val latest = current.lastOrNull() ?: return
        if (latest.completedAtMs > 0L) return
        val updated = latest.copy(completedAtMs = completedAtMs)
        val next = current.toMutableList().also { it[it.lastIndex] = updated }
        persist(p, next, p.getInt(KEY_TOTAL, next.size).coerceAtLeast(next.size))
    }

    fun exportJson(): JSONArray {
        val arr = JSONArray()
        for (e in _events.value) {
            arr.put(JSONObject().apply {
                put("at_ms", e.atMs)
                put("start_temp_c", e.startTempC)
                put("ambient_c", e.ambientC)
                put("target_c", e.targetC)
                put("completed_at_ms", e.completedAtMs)
            })
        }
        return arr
    }

    /** Union by timestamp; cloud and local histories can both contain events. */
    fun adoptCloud(cloud: JSONArray?, cloudTotal: Int) {
        val p = prefs ?: return
        if (cloud == null || cloud.length() == 0) {
            if (cloudTotal > totalCount) {
                p.edit().putInt(KEY_TOTAL, cloudTotal).apply()
            }
            return
        }
        val byTime = LinkedHashMap<Long, ColdStartEvent>()
        for (e in _events.value) byTime[e.atMs] = e
        for (i in 0 until cloud.length()) {
            val o = cloud.optJSONObject(i) ?: continue
            val at = o.optLong("at_ms", 0L)
            if (at <= 0L) continue
            val restored = ColdStartEvent(
                atMs = at,
                startTempC = o.optInt("start_temp_c", 0),
                ambientC = o.optInt("ambient_c", 0),
                targetC = o.optInt("target_c", 57),
                completedAtMs = o.optLong("completed_at_ms", 0L),
            )
            val old = byTime[at]
            byTime[at] = if (old == null || restored.completedAtMs > old.completedAtMs) {
                restored
            } else old
        }
        val merged = byTime.values.sortedBy { it.atMs }.takeLast(MAX_EVENTS)
        val total = maxOf(totalCount, cloudTotal, merged.size)
        persist(p, merged, total)
    }

    private fun persist(p: SharedPreferences, events: List<ColdStartEvent>, total: Int) {
        _events.value = events
        val arr = JSONArray()
        for (e in events) {
            arr.put(JSONObject().apply {
                put("at_ms", e.atMs)
                put("start_temp_c", e.startTempC)
                put("ambient_c", e.ambientC)
                put("target_c", e.targetC)
                put("completed_at_ms", e.completedAtMs)
            })
        }
        p.edit()
            .putString(KEY_EVENTS, arr.toString())
            .putInt(KEY_TOTAL, total)
            .apply()
    }

    private fun parse(raw: String): List<ColdStartEvent> = runCatching {
        if (raw.isBlank()) return emptyList()
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val at = o.optLong("at_ms", 0L)
                if (at <= 0L) continue
                add(ColdStartEvent(
                    atMs = at,
                    startTempC = o.optInt("start_temp_c", 0),
                    ambientC = o.optInt("ambient_c", 0),
                    targetC = o.optInt("target_c", 57),
                    completedAtMs = o.optLong("completed_at_ms", 0L),
                ))
            }
        }.sortedBy { it.atMs }
    }.getOrDefault(emptyList())
}

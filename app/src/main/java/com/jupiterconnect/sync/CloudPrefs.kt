package com.jupiterconnect.sync

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Versioned, allowlisted SharedPreferences bundle for [jc_app_state].
 *
 * Auth tokens are deliberately excluded: [SupabaseClient] owns that file and
 * its secrets must never be copied into another cloud document. Ride rows,
 * signal documents, garage rows and photos have their own dedicated sync paths;
 * this bundle carries only small scalar settings/counters that otherwise
 * exist only in SharedPreferences.
 */
object CloudPrefs {
    const val BUNDLE_KEY = "prefs_bundle"
    private const val VERSION = 1

    private val FILE_KEYS: Map<String, Set<String>> = mapOf(
        "jupiter_prefs" to emptySet(), // empty set means every key in this file
        "jupiter_eco_saver" to emptySet(),
        "jupiter_warmup_notice" to emptySet(),
        "ride_screen" to emptySet(),
        "jupiter_device" to setOf("address", "phone_mirroring"),
        "jupiter_parking" to setOf("note", "reminder_at_ms", "parking_updated_at_ms"),
        "jupiter_ride_store" to setOf(
            "last_odo", "last_ride_odo", "odo_month", "odo_month_base",
            "last_fuel", "last_dte", "dte_base_km", "dte_anchor_odo", "last_econ",
            "last_seen_ms", "last_battery", "last_temp", "last_has",
            "warmup_last_run", "warmup_completed_day", "carbon_iss_seconds",
            "park_lat", "park_lng", "park_ms", "park_approx", "park_accuracy_m",
            "all_time_top", "nav_eta_samples", "nav_eta_samples_updated_at",
            "trip_a_km", "trip_a_ec", "trip_a_has",
            "trip_b_km", "trip_b_ec", "trip_b_has",
        ),
    )

    fun export(context: Context): JSONObject {
        val files = JSONObject()
        FILE_KEYS.forEach { (name, allow) ->
            val prefs = runCatching {
                context.getSharedPreferences(name, Context.MODE_PRIVATE)
            }.getOrNull() ?: return@forEach
            val out = JSONObject()
            prefs.all.forEach { (key, value) ->
                if (!shouldInclude(name, key, allow, value)) return@forEach
                val wrapped = JSONObject()
                when (value) {
                    is String -> wrapped.put("t", "s").put("v", value)
                    is Boolean -> wrapped.put("t", "b").put("v", value)
                    is Int -> wrapped.put("t", "i").put("v", value)
                    is Long -> wrapped.put("t", "l").put("v", value)
                    is Float -> wrapped.put("t", "f").put("v", value.toDouble())
                    is Double -> wrapped.put("t", "d").put("v", value)
                    else -> return@forEach
                }
                out.put(key, wrapped)
            }
            if (out.length() > 0) files.put(name, out)
        }
        return JSONObject().put("version", VERSION).put("files", files)
    }

    /** Writes a cloud bundle into local prefs. Returns number of keys written. */
    fun restore(context: Context, bundle: JSONObject?): Int {
        val files = bundle?.optJSONObject("files") ?: return 0
        var written = 0
        FILE_KEYS.keys.forEach { name ->
            val fileJson = files.optJSONObject(name) ?: return@forEach
            val allow = FILE_KEYS[name].orEmpty()
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            var changed = false
            fileJson.keys().forEach { key ->
                if (allow.isNotEmpty() && key !in allow) return@forEach
                val wrapped = fileJson.optJSONObject(key) ?: return@forEach
                val type = wrapped.optString("t")
                if (!wrapped.has("v")) return@forEach
                when (type) {
                    "s" -> editor.putString(key, wrapped.optString("v"))
                    "b" -> editor.putBoolean(key, wrapped.optBoolean("v"))
                    "i" -> editor.putInt(key, wrapped.optInt("v"))
                    "l" -> editor.putLong(key, wrapped.optLong("v"))
                    "f" -> editor.putFloat(key, wrapped.optDouble("v").toFloat())
                    "d" -> editor.putFloat(key, wrapped.optDouble("v").toFloat())
                    else -> return@forEach
                }
                changed = true
                written++
            }
            if (changed) editor.commit()
        }
        return written
    }

    private fun shouldInclude(
        fileName: String,
        key: String,
        allow: Set<String>,
        value: Any?,
    ): Boolean {
        if (key.isBlank()) return false
        if (fileName == "jupiter_ride_store" && key.startsWith("rs_")) return false
        if (key in DENY_KEYS) return false
        if (allow.isEmpty()) {
            // The ride store has a few large/transient keys even when its scalar
            // allowlist is broad; the explicit deny list protects those.
            return true
        }
        return key in allow
    }

    private val DENY_KEYS = setOf(
        // Auth/secrets and sync cursors.
        "access_token", "refresh_token", "user_id", "email",
        "synced_rides", "rides",
        // Current graph/route buffers.
        "live_speeds", "live_throttles",
        "nav_session_start_ms", "nav_session_eta_min",
        // Device-local connection and prompt state.
        "user_disconnected", "battery_whitelist_prompted",
        // Non-portable image/cache references.
        "photo_uri",
    )
}

package com.jupiterconnect.sync

import android.content.Context
import com.jupiterconnect.BuildConfig
import com.jupiterconnect.session.Ride
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Minimal Supabase REST + Auth client for Jupiter Connect. Uses the same
 * project and the same Supabase Auth users as Meridian. Only the publishable
 * anon key is used - Row Level Security, never a service key, protects data.
 * The key comes from BuildConfig (gitignored local.properties locally, the
 * SUPABASE_ANON_KEY CI secret in GitHub) so no credential-shaped literal
 * lives in source - see docs/APPDOCTOR.md.
 * Plain HttpURLConnection/organization json keeps this dependency-free.
 */
object SupabaseClient {
    private const val URL_BASE = "https://rkmouoglorsnijmemmcd.supabase.co"
    private val ANON_KEY = BuildConfig.SUPABASE_ANON_KEY

    private const val PREFS = "jupiter_supabase"
    private const val KEY_TOKEN = "access_token"
    private const val KEY_REFRESH = "refresh_token"
    private const val KEY_USER = "user_id"
    private const val KEY_EMAIL = "email"

    private var appContext: Context? = null

    /** Last REST failure, surfaced in the Rides header so sync errors are diagnosable. */
    @Volatile var lastError: String? = null
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun isSignedIn(): Boolean = !currentToken().isNullOrBlank()
    fun currentToken(): String? = prefs()?.getString(KEY_TOKEN, null)
    fun currentEmail(): String? = prefs()?.getString(KEY_EMAIL, null)

    private fun prefs() = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Supabase access tokens expire after about an hour. Sign-in saved a refresh
     * token but nothing ever used it, so every REST call started failing with
     * 401 hours later. Blocking is safe here - all callers use Dispatchers.IO.
     */
    private fun refreshTokenBlocking(): String? {
        val refresh = prefs()?.getString(KEY_REFRESH, null) ?: return null
        val body = JSONObject().put("refresh_token", refresh)
        val response = request(
            "$URL_BASE/auth/v1/token?grant_type=refresh_token", "POST", body,
            authenticated = false,
        ) ?: return null
        if (response.has("error")) return null
        val token = response.optString("access_token")
        if (token.isBlank()) return null
        prefs()?.edit()
            ?.putString(KEY_TOKEN, token)
            ?.putString(KEY_REFRESH, response.optString("refresh_token").ifBlank { refresh })
            ?.putString(KEY_USER, response.optJSONObject("user")?.optString("id")
                ?: prefs()?.getString(KEY_USER, null))
            ?.apply()
        return token
    }

    /** Returns null on success, or a short error message. */
    suspend fun signIn(email: String, password: String): String? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
        }
        val response = request(
            "$URL_BASE/auth/v1/token?grant_type=password", "POST", body,
            authenticated = false,
        ) ?: return@withContext "Network error"
        val token = response.optString("access_token")
        if (token.isBlank()) {
            return@withContext response.optString("msg").ifBlank { "Sign in failed" }
        }
        prefs()?.edit()
            ?.putString(KEY_TOKEN, token)
            ?.putString(KEY_REFRESH, response.optString("refresh_token"))
            ?.putString(KEY_USER, response.optJSONObject("user")?.optString("id"))
            ?.putString(KEY_EMAIL, email.trim())
            ?.apply()
        null
    }

    suspend fun signUp(email: String, password: String): String? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
        }
        val response = request(
            "$URL_BASE/auth/v1/signup", "POST", body, authenticated = false,
        ) ?: return@withContext "Network error"
        if (response.has("error")) {
            return@withContext response.optString("msg").ifBlank { "Sign up failed" }
        }
        val token = response.optString("access_token")
        if (token.isNotBlank()) {
            prefs()?.edit()
                ?.putString(KEY_TOKEN, token)
                ?.putString(KEY_REFRESH, response.optString("refresh_token"))
                ?.putString(KEY_USER, response.optJSONObject("user")?.optString("id"))
                ?.putString(KEY_EMAIL, email.trim())
                ?.apply()
        }
        null
    }

    fun signOut() {
        prefs()?.edit()?.clear()?.apply()
    }

    /** Upload one ride; the (user, client_id) unique key makes retries safe. */
    suspend fun uploadRide(ride: Ride, token: String): String? = withContext(Dispatchers.IO) {
        val bands = JSONArray()
        ride.bandMs.forEach { bands.put(it) }
        val speeds = JSONArray()
        ride.speedSamples.forEach { speeds.put(it) }
        val throttles = JSONArray()
        ride.throttleSamples.forEach { throttles.put(it) }
        val body = JSONObject().apply {
            put("user_id", prefs()?.getString(KEY_USER, null))
            put("client_id", ride.startedAt.toString())
            put("started_at", java.time.Instant.ofEpochMilli(ride.startedAt).toString())
            put("ended_at", java.time.Instant.ofEpochMilli(ride.endedAt).toString())
            put("distance_km", ride.distanceKm)
            put("avg_speed_kmh", ride.avgSpeedKmh)
            put("top_speed_kmh", ride.topSpeedKmh)
            put("duration_min", ride.durationMin)
            put("band_ms", bands)
            put("idle_ms", ride.idleMs)
            put("max_rpm", ride.maxRpm)
            put("speed_samples", speeds)
            put("throttle_samples", throttles)
            put("maps_eta_min", ride.mapsEtaMinutes)
        }
        val response = request(
            // merge-duplicates alone updates only the primary key (`id`). This
            // row has no id, so retries would insert a second partial/full row.
            // Always upsert onto the stable ride identity and replace every
            // field with the latest complete local snapshot.
            "$URL_BASE/rest/v1/jc_rides?on_conflict=user_id,client_id", "POST", body,
            authenticated = true, token = token,
            prefer = "return=minimal,resolution=merge-duplicates",
        )
        // request() reports transport failures and HTTP errors as an "error"
        // object. Treating those as success would mark the ride synced and
        // permanently drop it from the retry queue.
        if (response == null || response.has("error")) {
            lastError?.let { "Ride upload failed: $it" } ?: "Ride upload failed"
        } else null
    }

    /** Add one issue to report at the next service (Meridian's garage table). */
    suspend fun insertServiceIssue(
        token: String,
        title: String,
        notes: String,
        severity: String,
        odometerKm: Int,
    ): String? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("user_id", prefs()?.getString(KEY_USER, null))
            put("vehicle", "Jupiter 125")
            put("title", title.trim().take(80))
            put("notes", notes.trim().take(500))
            put("severity", severity)
            put("status", "open")
            put("odometer_km", if (odometerKm > 0) odometerKm else JSONObject.NULL)
        }
        val response = request(
            "$URL_BASE/rest/v1/vehicle_service_issues", "POST", body,
            authenticated = true, token = token, prefer = "return=minimal",
        )
        if (response == null || response.has("error"))
            lastError ?: "Could not save issue" else null
    }

    /** Delete one issue row by server id. Null on success, else a short error. */
    suspend fun deleteServiceIssue(token: String, id: String): String? =
        withContext(Dispatchers.IO) {
            if (id.isBlank()) return@withContext "Issue has no server id yet"
            val response = request(
                "$URL_BASE/rest/v1/vehicle_service_issues?id=eq.$id", "DELETE",
                authenticated = true, token = token, prefer = "return=minimal",
            )
            if (response == null || response.has("error"))
                lastError ?: "Could not resolve issue" else null
        }

    /**
     * Fallback when the delete policy silently matches no row: mark the issue
     * resolved (status + fixed_at). The garage pull filters resolved rows out,
     * so the issue still disappears everywhere.
     */
    suspend fun resolveServiceIssue(token: String, id: String): String? =
        withContext(Dispatchers.IO) {
            if (id.isBlank()) return@withContext "Issue has no server id yet"
            val body = JSONObject().apply {
                put("status", "resolved")
                put("fixed_at", java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC)
                    .format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            }
            val response = request(
                "$URL_BASE/rest/v1/vehicle_service_issues?id=eq.$id", "PATCH", body,
                authenticated = true, token = token, prefer = "return=minimal",
            )
            if (response == null || response.has("error"))
                lastError ?: "Could not resolve issue" else null
        }

    /**
     * Pull this user's ride history back from `jc_rides`. Rides are uploaded on
     * the bike, but a phone reset/reinstall would otherwise lose every trip —
     * the cloud is the source of truth, so restore before the next upload pass.
     * Returns null only on a transport/HTTP failure, so callers can retry.
     */
    suspend fun downloadRides(token: String): List<Ride>? = withContext(Dispatchers.IO) {
        val rows = getTable(
            "jc_rides", "select=*&order=started_at.desc&limit=200", token,
        ) ?: return@withContext null
        (0 until rows.length()).mapNotNull { i ->
            val o = rows.optJSONObject(i) ?: return@mapNotNull null
            runCatching {
                // PostgREST emits "+00:00" offsets; older Android java.time
                // builds reject those in Instant.parse, so use OffsetDateTime.
                val started = java.time.OffsetDateTime.parse(o.optString("started_at"))
                    .toInstant().toEpochMilli()
                val ended = java.time.OffsetDateTime.parse(o.optString("ended_at"))
                    .toInstant().toEpochMilli()
                fun intArray(key: String): List<Int> {
                    val a = o.optJSONArray(key) ?: return emptyList()
                    return (0 until a.length()).mapNotNull { j -> a.opt(j)?.toString()?.toIntOrNull() }
                }
                val bands = o.optJSONArray("band_ms")
                Ride(
                    // client_id is the original epoch millis used to dedupe.
                    startedAt = o.optString("client_id").toLongOrNull() ?: started,
                    endedAt = ended,
                    distanceKm = o.optDouble("distance_km", 0.0),
                    avgSpeedKmh = o.optDouble("avg_speed_kmh", 0.0),
                    topSpeedKmh = o.optInt("top_speed_kmh", 0),
                    durationMin = o.optLong("duration_min", 0L),
                    bandMs = longArrayOf(
                        bands?.optLong(0) ?: 0L, bands?.optLong(1) ?: 0L,
                        bands?.optLong(2) ?: 0L, bands?.optLong(3) ?: 0L,
                    ),
                    idleMs = o.optLong("idle_ms", 0L),
                    maxRpm = o.optInt("max_rpm", 0),
                    speedSamples = intArray("speed_samples"),
                    throttleSamples = intArray("throttle_samples"),
                    mapsEtaMinutes = if (o.has("maps_eta_min")) o.optInt("maps_eta_min") else -1,
                    // No cloud column yet: reads 0 (UI hides it) until one is
                    // added; safe to read now so a future column just works.
                    tripMileageKmpl = o.optInt("trip_mileage_kmpl", 0),
                    startBatteryMinV = o.optDouble("start_battery_min_v", 0.0),
                    cruiseRpmPerKmh = o.optDouble("cruise_rpm_per_kmh", 0.0),
                    zeroToSixtyRaw = o.optInt("zero_to_sixty_raw", 0),
                    maxEngineTempC = o.optInt("max_engine_temp_c", 0),
                    // No cloud columns yet (same pattern as above): read 0
                    // until they exist; a future column just works.
                    issStops = o.optInt("iss_stops", 0),
                    clusterAvgSpeedKmh = o.optInt("cluster_avg_speed_kmh", 0),
                    injVolDelta = o.optInt("inj_vol_delta", 0),
                    engineRunDelta = o.optInt("engine_run_delta", 0),
                    distTravDelta = o.optInt("dist_trav_delta", 0),
                    injTimeMax = o.optInt("inj_time_max", 0),
                    isgBlinkMax = o.optInt("isg_blink_max", 0),
                    otaMax = o.optInt("ota_max", 0),
                )
            }.getOrNull()
        }
    }

    /** Read a table through PostgREST. RLS scopes rows to the signed-in user. */
    suspend fun getTable(
        table: String,
        query: String,
        token: String,
        retried: Boolean = false,
        transportRetried: Boolean = false,
    ): JSONArray? = withContext(Dispatchers.IO) {
            val conn = URL("$URL_BASE/rest/v1/$table?$query").openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("apikey", ANON_KEY)
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Accept", "application/json")
            try {
                val code = conn.responseCode
                if (code == 401 && !retried) {
                    val fresh = refreshTokenBlocking()
                    if (fresh != null) {
                        return@withContext getTable(table, query, fresh, retried = true)
                    }
                }
                if (code !in 200..299) {
                    val msg = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    lastError = "HTTP $code ${msg.take(90)}"
                    return@withContext null
                }
                lastError = null
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                if (text.isBlank()) return@withContext JSONArray()
                runCatching { JSONArray(text) }.getOrElse {
                    lastError = "parse: ${it.message?.take(90)}"
                    null
                }
            } catch (e: Exception) {
                lastError = e.message?.take(90) ?: "network error"
                // A phone can report a network with INTERNET capability while
                // DNS is not answering yet. Retry once instead of leaving a
                // permanent "Restore failed" on the status line.
                if (!transportRetried && e is java.net.UnknownHostException) {
                    delay(1500L)
                    return@withContext getTable(
                        table, query, token, retried, transportRetried = true)
                }
                null
            } finally {
                conn.disconnect()
            }
        }

    /**
     * Report a live cluster odometer reading through the RPC. The cloud keeps
     * the monotonic greatest value and ignores manual reports shortly after a
     * cluster report, so retries are harmless.
     */
    suspend fun reportOdometer(
        vehicle: String,
        km: Int,
        source: String,
        token: String,
    ): String? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("p_vehicle", vehicle)
            put("p_km", km)
            put("p_source", source)
            put("p_device_id", JSONObject.NULL)
        }
        val response = runCatching {
            request(
                "$URL_BASE/rest/v1/rpc/jc_report_odometer", "POST", body,
                authenticated = true, token = token,
            )
        }.getOrNull()
        if (response == null || response.has("error")) {
            response?.optString("msg").takeUnless { it.isNullOrBlank() }
                ?: "Odometer report failed"
        } else null
    }

    /** Upsert the one JSON document holding settings and cumulative counters. */
    suspend fun uploadAppState(details: JSONObject, token: String): String? =
        withContext(Dispatchers.IO) {
            // The table has a `details` JSONB column. Posting the fields as
            // top-level columns made every insert fail ("column does not
            // exist"), so nothing was ever synced back.
            val body = JSONObject()
            // user_id is `text not null default auth.uid()::text`. Only set it
            // when we actually know it; an empty string would fail RLS
            // (user_id = auth.uid()::text). Otherwise let PostgREST default.
            val uid = prefs()?.getString(KEY_USER, null)?.takeIf { it.isNotBlank() }
            if (uid != null) body.put("user_id", uid)
            body.put("details", details)
            body.put("updated_at", java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC)
                .format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            // Explicit conflict target so merge-duplicates upserts onto the
            // PRIMARY KEY(user_id) instead of inserting duplicates.
            val response = request(
                "$URL_BASE/rest/v1/jc_app_state?on_conflict=user_id", "POST", body,
                authenticated = true, token = token,
                prefer = "return=minimal,resolution=merge-duplicates",
            )
            if (response == null || response.has("error")) {
                lastError?.let { "App state upload failed: $it" } ?: "App state upload failed"
            } else null
        }

    /**
     * Read this user's single app-state document (settings + counters).
     * Null means the download FAILED (offline, token expired, table missing).
     * When the query works but the rider has no row yet, an empty document is
     * returned so the first-ever backup can still upload - returning null
     * there used to hold every upload forever and nothing ever reached the
     * cloud.
     */
    suspend fun downloadAppState(token: String): JSONObject? = withContext(Dispatchers.IO) {
        val rows = getTable("jc_app_state", "select=*&limit=1", token)
            ?: return@withContext null
        val row = rows.optJSONObject(0) ?: return@withContext JSONObject()
        // Unwrap `details`; tolerate flat rows written before this fix.
        row.optJSONObject("details") ?: row
    }

    /** Back up the 80x80 rider profile JPEG (base64) for reinstall / new phone. */
    suspend fun uploadRiderPhoto(base64: String, token: String): String? =
        withContext(Dispatchers.IO) {
            val body = JSONObject().apply {
                val uid = prefs()?.getString(KEY_USER, null)?.takeIf { it.isNotBlank() }
                if (uid != null) put("user_id", uid)
                put("data_base64", base64)
                put("updated_at", java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC)
                    .format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            }
            val response = request(
                "$URL_BASE/rest/v1/jc_rider_photo?on_conflict=user_id", "POST", body,
                authenticated = true, token = token,
                prefer = "return=minimal,resolution=merge-duplicates",
            )
            if (response == null || response.has("error")) {
                lastError?.let { "Rider photo upload failed: $it" }
                    ?: "Rider photo upload failed"
            } else null
        }

    /** Restore the rider profile JPEG (base64), or null when absent/failed. */
    suspend fun downloadRiderPhoto(token: String): String? = withContext(Dispatchers.IO) {
        val rows = getTable("jc_rider_photo", "select=data_base64&limit=1", token)
            ?: return@withContext null
        rows.optJSONObject(0)?.optString("data_base64", "")?.takeIf { it.isNotBlank() }
    }

    /**
     * Upsert the signal document (junctions + learned samples). Same shape as
     * [uploadAppState]; needs the `jc_signal_data` table (migration 0003).
     */
    suspend fun uploadSignalData(details: JSONObject, token: String): String? =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
            val uid = prefs()?.getString(KEY_USER, null)?.takeIf { it.isNotBlank() }
            if (uid != null) body.put("user_id", uid)
            body.put("details", details)
            body.put("updated_at", java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC)
                .format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            val response = request(
                "$URL_BASE/rest/v1/jc_signal_data?on_conflict=user_id", "POST", body,
                authenticated = true, token = token,
                prefer = "return=minimal,resolution=merge-duplicates",
            )
            if (response == null || response.has("error")) {
                lastError?.let { "Signal upload failed: $it" } ?: "Signal upload failed"
            } else null
        }

    /**
     * Read the signal document back. Null means the download FAILED (offline,
     * token expired, table missing) - callers must then hold any upload, or
     * they would overwrite a cloud copy they never saw. When the query works
     * but the rider has no row yet, an empty document is returned so the
     * first-ever backup can still upload.
     */
    suspend fun downloadSignalData(token: String): JSONObject? = withContext(Dispatchers.IO) {
        val rows = getTable("jc_signal_data", "select=*&limit=1", token)
            ?: return@withContext null
        val row = rows.optJSONObject(0) ?: return@withContext JSONObject()
        row.optJSONObject("details") ?: row
    }

    /** PostgREST accepts a JSON array for a batched upsert. */
    private fun requestArray(urlString: String, array: JSONArray, token: String): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(urlString).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("apikey", ANON_KEY)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Prefer", "return=minimal,resolution=merge-duplicates")
            conn.doOutput = true
            conn.outputStream.use { it.write(array.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                lastError = "HTTP $code ${text.take(90)}"
                return JSONObject().put("error", code).put("msg", text.take(160))
            }
            lastError = null
            if (text.isBlank()) JSONObject()
            else runCatching { JSONObject(text) }.getOrDefault(JSONObject())
        } catch (e: Exception) {
            lastError = "Offline: ${e.message?.take(60) ?: "no connection"}"
            JSONObject().put("error", -1).put("msg", lastError)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun request(
        urlString: String,
        method: String,
        body: JSONObject? = null,
        authenticated: Boolean,
        token: String? = null,
        prefer: String? = null,
        retried: Boolean = false,
    ): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(urlString).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("apikey", ANON_KEY)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            if (authenticated && !token.isNullOrBlank()) {
                conn.setRequestProperty("Authorization", "Bearer $token")
            }
            if (prefer != null) conn.setRequestProperty("Prefer", prefer)
            if (body != null) {
                conn.doOutput = true
                val out: OutputStream = conn.outputStream
                out.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 401 && authenticated && !retried) {
                val fresh = refreshTokenBlocking()
                if (fresh != null) {
                    return request(urlString, method, body, authenticated, fresh, prefer, true)
                }
            }
            if (code !in 200..299) {
                lastError = "HTTP $code ${text.take(90)}"
                return JSONObject().put("error", code).put("msg", text.take(160))
            }
            lastError = null
            if (text.isBlank()) JSONObject()
            else runCatching { JSONArray(text).optJSONObject(0) ?: JSONObject(text) }
                .getOrDefault(JSONObject(text))
        } catch (e: Exception) {
            // Offline / timeout / DNS failures must never escape into a caller.
            // Callers see an ordinary error object and keep their cached data.
            lastError = "Offline: ${e.message?.take(60) ?: "no connection"}"
            JSONObject().put("error", -1).put("msg", lastError)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}

package com.jupiterconnect.travel

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.net.Uri
import android.os.HandlerThread
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.jupiterconnect.debug.FrameLog
import com.jupiterconnect.session.RideStore
import com.jupiterconnect.sync.SupabaseClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPOutputStream

enum class BackupStatus { IDLE, SYNCING, BACKED_UP, PENDING, OFFLINE }

data class ImportResult(
    val summary: TimelineImportSummary? = null,
    val addedTracks: Int = 0,
    val error: String? = null,
)

/** Coordinates Timeline import, live GPS recording and cloud backup/restore. */
object TravelSync {
    private var appContext: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val recordMutex = Mutex()

    private val _backupStatus = MutableStateFlow(BackupStatus.IDLE)
    val backupStatus: StateFlow<BackupStatus> = _backupStatus.asStateFlow()

    private val _importStatus = MutableStateFlow<String?>(null)
    val importStatus: StateFlow<String?> = _importStatus.asStateFlow()

    private var fused: FusedLocationProviderClient? = null
    private var locationCallback: LocationCallback? = null
    private var locationThread: HandlerThread? = null
    private var accumulator: TraceAccumulator? = null
    private var activeRideKey = ""
    private var lastCheckpointMs = 0L
    @Volatile private var roadMatchRunning = false

    @Volatile private var latestFix: Location? = null

    fun latestLocation(): Location? = latestFix

    /** Adopt a fresh foreground fix for local-only road-match prioritisation. */
    fun adoptExternalLocation(location: Location) {
        val previous = latestFix
        if (previous == null || location.time >= previous.time) latestFix = location
    }

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        TravelStore.init(context)
        fused = LocationServices.getFusedLocationProviderClient(context)
        scheduleRoadMatching()
    }

    @SuppressLint("MissingPermission")
    fun startRecording() {
        val ctx = appContext ?: return
        if (locationCallback != null) return
        init(ctx)
        val thread = HandlerThread("JupiterTravelGps").also { it.start() }
        locationThread = thread
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val fix = result.lastLocation ?: return
                latestFix = fix
                val rideKey = RideStore.activeRideStartMs().toString()
                if (rideKey == "0") return
                scope.launch { onFix(fix, rideKey) }
            }
        }
        locationCallback = cb
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateDistanceMeters(3f)
            .setWaitForAccurateLocation(false)
            .build()
        runCatching {
            fused?.requestLocationUpdates(req, cb, thread.looper)
        }.onFailure { FrameLog.note("TRAVEL GPS start failed: ${it.message}") }
    }

    fun stopRecording() {
        locationCallback?.let { cb -> runCatching { fused?.removeLocationUpdates(cb) } }
        locationCallback = null
        locationThread?.quitSafely()
        locationThread = null
        scope.launch { finishRide() }
    }

    @SuppressLint("MissingPermission")
    private suspend fun onFix(fix: Location, rideKey: String) = recordMutex.withLock {
        val now = System.currentTimeMillis()
        if (rideKey != activeRideKey) {
            accumulator?.finish()?.let { TravelStore.insertTracks(it) }
            accumulator = TraceAccumulator(rideKey)
            activeRideKey = rideKey
            lastCheckpointMs = 0L
        }
        val acc = accumulator ?: return@withLock
        val tracks = acc.accept(
            TrackPoint(fix.latitude, fix.longitude, fix.time, fix.accuracy), now,
        )
        if (tracks.isNotEmpty()) {
            TravelStore.insertTracks(tracks)
            if (now - lastCheckpointMs >= 60_000L) {
                lastCheckpointMs = now
                syncNow()
            }
        }
    }

    private suspend fun finishRide() = recordMutex.withLock {
        accumulator?.finish()?.let { TravelStore.insertTracks(it) }
        accumulator = null
        activeRideKey = ""
        syncNow()
    }

    /** Parse and store a Google Timeline JSON file, then back it up to cloud. */
    suspend fun importTimeline(uri: Uri, displayName: String): ImportResult =
        withContext(Dispatchers.IO) {
            val ctx = appContext ?: return@withContext ImportResult(error = "Not initialised")
            _importStatus.value = "Reading"
            try {
                val rawFile = ctx.contentResolver.openInputStream(uri)
                    ?: return@withContext ImportResult(error = "Could not read file")
                val (gzBytes, rawBytes, fileHash) = gzipAndHash(rawFile)
                if (rawBytes == 0) return@withContext ImportResult(error = "Empty file")
                val localGz = File(ctx.filesDir, "travel_raw")
                runCatching { localGz.mkdirs() }
                val localPath = File(localGz, "$fileHash.json.gz")
                runCatching { localPath.writeBytes(gzBytes) }

                val existing = TravelStore.imports.value.firstOrNull { it.fileHash == fileHash }
                if (existing != null) {
                    _importStatus.value = null
                    syncNow()
                    return@withContext ImportResult(existing, 0)
                }

                // Product cutoff is fixed: all roads roamed from 23 May 2026 IST.
                val cutoff = TrackGeometry.cutoffFor("2026-05-23")
                val parsed = ctx.contentResolver.openInputStream(uri)?.use { input ->
                    TimelineParser().parse(input.bufferedReader(Charsets.UTF_8), cutoff)
                } ?: return@withContext ImportResult(error = "Could not read file")
                _importStatus.value = "Loading ${parsed.pointCount} points"
                val tracks = TrackImporter.buildTimelineTracks(parsed.drafts, cutoff, fileHash)
                if (tracks.isEmpty()) {
                    _importStatus.value = null
                    return@withContext ImportResult(error = "No routes after 23 May")
                }
                TravelStore.insertTracks(tracks)
                val days = tracks.map { TrackGeometry.istDay(it.startedAt) }.sorted()
                val summary = TimelineImportSummary(
                    fileHash = fileHash,
                    format = parsed.format,
                    rawBytes = rawBytes,
                    rawGzipBytes = gzBytes.size,
                    trackCount = tracks.size,
                    pointCount = tracks.sumOf { it.pointCount },
                    firstDay = days.first(),
                    lastDay = days.last(),
                    pendingUpload = true,
                )
                TravelStore.insertImport(summary)
                _importStatus.value = "Backing up"
                syncNow()
                _importStatus.value = null
                ImportResult(summary, tracks.size)
            } catch (e: Exception) {
                _importStatus.value = null
                FrameLog.note("TRAVEL import failed: ${e.message}")
                ImportResult(error = e.message?.take(100) ?: "Import failed")
            }
        }

    /** Push local pending rows, then pull and merge the cloud copy. */
    suspend fun syncNow() = withContext(Dispatchers.IO) {
        val token = SupabaseClient.currentToken()
        if (token.isNullOrBlank()) {
            _backupStatus.value = BackupStatus.OFFLINE
            return@withContext
        }
        if (!syncMutex.tryLock()) return@withContext
        try {
            _backupStatus.value = BackupStatus.SYNCING
            for (im in TravelStore.pendingImports()) {
                val ctx = appContext
                var path = im.rawStoragePath
                if (path.isBlank() && ctx != null && im.rawBytes > 0) {
                    val gz = File(File(ctx.filesDir, "travel_raw"), "${im.fileHash}.json.gz")
                    if (gz.exists()) {
                        path = SupabaseClient.uploadRawTimeline(
                            "timeline_${im.firstDay}", gz.readBytes(), token,
                        ) ?: break
                    }
                }
                val row = importJson(im.copy(rawStoragePath = path))
                val err = SupabaseClient.uploadTimelineImports(JSONArray().put(row), token)
                if (err != null) break
                TravelStore.markImportSynced(im.fileHash)
            }
            for (batch in TravelStore.pendingTracks().chunked(100)) {
                val arr = JSONArray()
                for (t in batch) arr.put(trackJson(t))
                val err = SupabaseClient.uploadTravelTracks(arr, token)
                if (err != null) break
                TravelStore.markTracksSynced(batch.map { it.clientId })
            }
            val cloudImports = SupabaseClient.downloadTimelineImports(token)
            if (cloudImports != null) {
                for (i in 0 until cloudImports.length()) {
                    val parsedImport = cloudImports.optJSONObject(i)?.let(::parseImport) ?: continue
                    TravelStore.mergeCloudImport(parsedImport)
                    restoreRawArchiveIfMissing(parsedImport, token)
                }
            }
            val cloudTracks = SupabaseClient.downloadTravelTracks(token)
            if (cloudTracks != null) {
                for (i in 0 until cloudTracks.length()) {
                    cloudTracks.optJSONObject(i)?.let { TravelStore.mergeCloudTrack(parseTrack(it)) }
                }
            }
            _backupStatus.value = when {
                TravelStore.pendingCount > 0 -> BackupStatus.PENDING
                cloudImports == null || cloudTracks == null -> BackupStatus.OFFLINE
                else -> BackupStatus.BACKED_UP
            }
        } finally {
            syncMutex.unlock()
        }
        scheduleRoadMatching()
    }

    /**
     * Background road-snapping queue. Timeline points are sparse, so imported
     * polylines are initially straight connections; this replaces them with
     * OSRM road geometry and marks the rows pending cloud re-upload.
     */
    fun scheduleRoadMatching() {
        if (roadMatchRunning) return
        roadMatchRunning = true
        scope.launch {
            val failedIds = mutableSetOf<String>()
            try {
                // TravelStore reloads on a background thread. Give a large
                // existing database a moment to appear before declaring the
                // queue empty; cloud sync also re-schedules this after pull.
                var waitMs = 0L
                while (TravelStore.tracks.value.isEmpty() && waitMs < 10_000L) {
                    delay(500L)
                    waitMs += 500L
                }
                var processed = 0
                val matchCenter = latestFix?.let { it.latitude to it.longitude }
                    ?: (CoveredTrackFilter.HYDERABAD_LAT to CoveredTrackFilter.HYDERABAD_LNG)
                while (processed < 5_000) {
                    val batch = TravelStore.tracks.value
                        .asSequence()
                        .filter { !it.roadMatched && it.clientId !in failedIds }
                        .filter {
                            CoveredTrackFilter.isRoadMatchCandidate(
                                it, matchCenter.first, matchCenter.second)
                        }
                        .map { it to CoveredTrackFilter.centerDistanceM(
                            it, matchCenter.first, matchCenter.second) }
                        .sortedBy { it.second }
                        .take(6)
                        .map { it.first }
                        .toList()
                    if (batch.isEmpty()) break
                    var changed = false
                    for (track in batch) {
                        val source = PolylineCodec.decode(track.path)
                        val matched = withContext(Dispatchers.IO) { RoadMatcher.match(source) }
                        if (matched == null) {
                            failedIds += track.clientId
                            continue
                        }
                        val roadPoints = TrackGeometry.simplify(
                            matched.points.map { TrackPoint(it.first, it.second) },
                            toleranceM = 5.0,
                        )
                        if (roadPoints.size < 2) {
                            failedIds += track.clientId
                            continue
                        }
                        val bounds = TrackGeometry.bounds(roadPoints) ?: continue
                        val roadDistance = matched.roadDistanceM.takeIf { it > 1.0 }
                            ?: track.distanceM
                        val updated = track.copy(
                            path = PolylineCodec.encode(
                                roadPoints.map { it.lat to it.lng }),
                            pointCount = roadPoints.size,
                            distanceM = roadDistance,
                            minLat = bounds.minLat,
                            minLng = bounds.minLng,
                            maxLat = bounds.maxLat,
                            maxLng = bounds.maxLng,
                            roadMatched = true,
                            pendingUpload = true,
                        )
                        TravelStore.updateRoadGeometry(updated)
                        changed = true
                        processed++
                        delay(220L)
                    }
                    if (changed) syncNow()
                    // If every item in this batch failed, do not spin through
                    // the entire backlog against a blocked endpoint.
                    if (!changed && batch.all { it.clientId in failedIds }) break
                }
            } catch (e: Exception) {
                FrameLog.note("ROAD MATCH stopped: ${e.message}")
            } finally {
                roadMatchRunning = false
            }
        }
    }

    /** Called on login / app foreground so a reinstall restores its cloud copy. */
    fun syncInBackground() {
        if (SupabaseClient.isSignedIn()) scope.launch { syncNow() }
    }

    private suspend fun restoreRawArchiveIfMissing(
        summary: TimelineImportSummary,
        token: String,
    ) {
        val ctx = appContext ?: return
        val path = summary.rawStoragePath.takeIf { it.isNotBlank() } ?: return
        val dir = File(ctx.filesDir, "travel_raw").apply { mkdirs() }
        val target = File(dir, "${summary.fileHash}.json.gz")
        if (target.exists() && target.length() > 0L) return
        val bytes = SupabaseClient.downloadRawTimeline(path, token) ?: return
        if (bytes.isNotEmpty()) target.writeBytes(bytes)
    }

    private fun gzipAndHash(input: InputStream): Triple<ByteArray, Int, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        val out = ByteArrayOutputStream()
        val gz = GZIPOutputStream(out)
        var total = 0
        try {
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
                gz.write(buf, 0, n)
                total += n
            }
        } finally {
            gz.close()
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }.take(24)
        return Triple(out.toByteArray(), total, hash)
    }

    internal fun trackJson(t: TravelTrack): JSONObject = JSONObject().apply {
        put("client_id", t.clientId)
        put("source", t.source)
        put("mode", t.mode)
        put("started_at", iso(t.startedAt))
        put("ended_at", iso(t.endedAt))
        put("distance_m", t.distanceM)
        put("point_count", t.pointCount)
        put("path", t.path)
        put("min_lat", t.minLat)
        put("min_lng", t.minLng)
        put("max_lat", t.maxLat)
        put("max_lng", t.maxLng)
        put("import_hash", t.importHash)
        put("road_matched", t.roadMatched)
        put("updated_at", iso(System.currentTimeMillis()))
    }

    internal fun importJson(s: TimelineImportSummary): JSONObject = JSONObject().apply {
        put("file_hash", s.fileHash)
        put("source_format", s.format)
        put("raw_storage_path", s.rawStoragePath)
        put("raw_bytes", s.rawBytes)
        put("raw_gzip_bytes", s.rawGzipBytes)
        put("track_count", s.trackCount)
        put("point_count", s.pointCount)
        if (s.firstDay.isNotBlank()) put("first_day", s.firstDay)
        if (s.lastDay.isNotBlank()) put("last_day", s.lastDay)
        put("imported_at", iso(s.importedAt))
    }

    internal fun parseTrack(o: JSONObject): TravelTrack = TravelTrack(
        clientId = o.optString("client_id"),
        source = o.optString("source", "timeline"),
        mode = o.optString("mode", "unknown"),
        startedAt = TrackGeometry.parseIsoMs(o.optString("started_at")),
        endedAt = TrackGeometry.parseIsoMs(o.optString("ended_at")),
        distanceM = o.optDouble("distance_m", 0.0),
        pointCount = o.optInt("point_count", 0),
        path = o.optString("path"),
        minLat = o.optDouble("min_lat"),
        minLng = o.optDouble("min_lng"),
        maxLat = o.optDouble("max_lat"),
        maxLng = o.optDouble("max_lng"),
        importHash = o.optString("import_hash", ""),
        pendingUpload = false,
        roadMatched = o.optBoolean("road_matched", false),
    )

    internal fun parseImport(o: JSONObject): TimelineImportSummary = TimelineImportSummary(
        fileHash = o.optString("file_hash"),
        format = o.optString("source_format", "unknown"),
        rawStoragePath = o.optString("raw_storage_path", ""),
        rawBytes = o.optInt("raw_bytes", 0),
        rawGzipBytes = o.optInt("raw_gzip_bytes", 0),
        trackCount = o.optInt("track_count", 0),
        pointCount = o.optInt("point_count", 0),
        firstDay = o.optString("first_day", ""),
        lastDay = o.optString("last_day", ""),
        importedAt = TrackGeometry.parseIsoMs(o.optString("imported_at")),
        pendingUpload = false,
    )

    private fun iso(ms: Long): String =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
            java.time.OffsetDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneOffset.UTC))
}

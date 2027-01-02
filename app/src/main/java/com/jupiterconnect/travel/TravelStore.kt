package com.jupiterconnect.travel

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Local SQLite source of truth for imported and live travel geometry. */
object TravelStore {
    private const val DB_NAME = "jupiter_travel.db"
    private const val DB_VERSION = 2

    private var helper: TravelDb? = null
    private val _tracks = MutableStateFlow<List<TravelTrack>>(emptyList())
    val tracks: StateFlow<List<TravelTrack>> = _tracks.asStateFlow()

    private val _imports = MutableStateFlow<List<TimelineImportSummary>>(emptyList())
    val imports: StateFlow<List<TimelineImportSummary>> = _imports.asStateFlow()

    val pendingCount: Int get() = _tracks.value.count { it.pendingUpload } +
        _imports.value.count { it.pendingUpload }

    fun init(context: Context) {
        if (helper != null) return
        val db = TravelDb(context.applicationContext)
        helper = db
        // Opening/querying SQLite must not block Activity startup.
        Thread({ runCatching { reload() } }, "JupiterTravelDb").start()
    }

    fun reload() {
        val db = helper?.readableDatabase ?: return
        val rows = ArrayList<TravelTrack>()
        db.query("tracks", null, null, null, null, null, "started_ms ASC").use { c ->
            val iClient = c.getColumnIndexOrThrow("client_id")
            val iSource = c.getColumnIndexOrThrow("source")
            val iMode = c.getColumnIndexOrThrow("mode")
            val iStart = c.getColumnIndexOrThrow("started_ms")
            val iEnd = c.getColumnIndexOrThrow("ended_ms")
            val iDist = c.getColumnIndexOrThrow("distance_m")
            val iCount = c.getColumnIndexOrThrow("point_count")
            val iPath = c.getColumnIndexOrThrow("path")
            val iMinLat = c.getColumnIndexOrThrow("min_lat")
            val iMinLng = c.getColumnIndexOrThrow("min_lng")
            val iMaxLat = c.getColumnIndexOrThrow("max_lat")
            val iMaxLng = c.getColumnIndexOrThrow("max_lng")
            val iHash = c.getColumnIndexOrThrow("import_hash")
            val iPending = c.getColumnIndexOrThrow("pending")
            val iRoadMatched = c.getColumnIndex("road_matched")
            while (c.moveToNext()) {
                rows += TravelTrack(
                    clientId = c.getString(iClient),
                    source = c.getString(iSource),
                    mode = c.getString(iMode),
                    startedAt = c.getLong(iStart),
                    endedAt = c.getLong(iEnd),
                    distanceM = c.getDouble(iDist),
                    pointCount = c.getInt(iCount),
                    path = c.getString(iPath),
                    minLat = c.getDouble(iMinLat),
                    minLng = c.getDouble(iMinLng),
                    maxLat = c.getDouble(iMaxLat),
                    maxLng = c.getDouble(iMaxLng),
                    importHash = c.getString(iHash).orEmpty(),
                    pendingUpload = c.getInt(iPending) != 0,
                    roadMatched = iRoadMatched >= 0 && c.getInt(iRoadMatched) != 0,
                )
            }
        }
        _tracks.value = rows

        val imports = ArrayList<TimelineImportSummary>()
        db.query("imports", null, null, null, null, null, "imported_at DESC").use { c ->
            val iHash = c.getColumnIndexOrThrow("file_hash")
            val iFormat = c.getColumnIndexOrThrow("format")
            val iPath = c.getColumnIndexOrThrow("raw_storage_path")
            val iRaw = c.getColumnIndexOrThrow("raw_bytes")
            val iGzip = c.getColumnIndexOrThrow("raw_gzip_bytes")
            val iTracks = c.getColumnIndexOrThrow("track_count")
            val iPoints = c.getColumnIndexOrThrow("point_count")
            val iFirst = c.getColumnIndexOrThrow("first_day")
            val iLast = c.getColumnIndexOrThrow("last_day")
            val iAt = c.getColumnIndexOrThrow("imported_at")
            val iPending = c.getColumnIndexOrThrow("pending")
            while (c.moveToNext()) {
                imports += TimelineImportSummary(
                    fileHash = c.getString(iHash),
                    format = c.getString(iFormat),
                    rawStoragePath = c.getString(iPath).orEmpty(),
                    rawBytes = c.getInt(iRaw),
                    rawGzipBytes = c.getInt(iGzip),
                    trackCount = c.getInt(iTracks),
                    pointCount = c.getInt(iPoints),
                    firstDay = c.getString(iFirst).orEmpty(),
                    lastDay = c.getString(iLast).orEmpty(),
                    importedAt = c.getLong(iAt),
                    pendingUpload = c.getInt(iPending) != 0,
                )
            }
        }
        _imports.value = imports
    }

    fun insertTracks(newTracks: List<TravelTrack>) {
        if (newTracks.isEmpty()) return
        val db = helper?.writableDatabase ?: return
        db.beginTransaction()
        try {
            for (t in newTracks) db.insertWithOnConflict("tracks", null, values(t),
                SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        reload()
    }

    /** Merges a cloud row without clobbering a newer local unsynced edit. */
    fun mergeCloudTrack(t: TravelTrack) {
        val db = helper?.writableDatabase ?: return
        val existing = _tracks.value.firstOrNull { it.clientId == t.clientId }
        if (existing?.pendingUpload == true) return
        // Older cloud rows do not carry the local-only match flag. If the path
        // is already the snapped geometry, keep the local flag to avoid a
        // needless rematch loop.
        val merged = t.copy(
            pendingUpload = false,
            roadMatched = t.roadMatched ||
                (existing?.roadMatched == true && existing.path == t.path),
        )
        db.insertWithOnConflict("tracks", null, values(merged),
            SQLiteDatabase.CONFLICT_REPLACE)
        _tracks.value = (_tracks.value.filterNot { it.clientId == t.clientId } + merged)
            .sortedBy { it.startedAt }
    }

    fun pendingTracks(limit: Int = 200): List<TravelTrack> =
        _tracks.value.filter { it.pendingUpload }.take(limit)

    fun markTracksSynced(clientIds: Collection<String>) {
        if (clientIds.isEmpty()) return
        val db = helper?.writableDatabase ?: return
        db.beginTransaction()
        try {
            val stmt = db.compileStatement("update tracks set pending=0 where client_id=?")
            for (id in clientIds) {
                stmt.bindString(1, id)
                stmt.executeUpdateDelete()
            }
            stmt.close()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        val synced = clientIds.toSet()
        _tracks.value = _tracks.value.map {
            if (it.clientId in synced) it.copy(pendingUpload = false) else it
        }
    }

    /** Replace a straight/sparse polyline with its road-snapped geometry. */
    fun updateRoadGeometry(track: TravelTrack) {
        val db = helper?.writableDatabase ?: return
        val cv = ContentValues().apply {
            put("path", track.path)
            put("point_count", track.pointCount)
            put("min_lat", track.minLat)
            put("min_lng", track.minLng)
            put("max_lat", track.maxLat)
            put("max_lng", track.maxLng)
            put("road_matched", if (track.roadMatched) 1 else 0)
            put("pending", if (track.pendingUpload) 1 else 0)
            put("updated_ms", System.currentTimeMillis())
        }
        db.update("tracks", cv, "client_id=?", arrayOf(track.clientId))
        _tracks.value = _tracks.value.map {
            if (it.clientId == track.clientId) track else it
        }.sortedBy { it.startedAt }
    }

    fun insertImport(summary: TimelineImportSummary) {
        val db = helper?.writableDatabase ?: return
        db.insertWithOnConflict("imports", null, values(summary),
            SQLiteDatabase.CONFLICT_REPLACE)
        reload()
    }

    fun mergeCloudImport(s: TimelineImportSummary) {
        val db = helper?.writableDatabase ?: return
        val existing = _imports.value.firstOrNull { it.fileHash == s.fileHash }
        if (existing?.pendingUpload == true) return
        db.insertWithOnConflict("imports", null, values(s.copy(pendingUpload = false)),
            SQLiteDatabase.CONFLICT_REPLACE)
        _imports.value = (_imports.value.filterNot { it.fileHash == s.fileHash } +
            s.copy(pendingUpload = false)).sortedByDescending { it.importedAt }
    }

    fun pendingImports(limit: Int = 20): List<TimelineImportSummary> =
        _imports.value.filter { it.pendingUpload }.take(limit)

    fun markImportSynced(fileHash: String) {
        val db = helper?.writableDatabase ?: return
        val cv = ContentValues().apply { put("pending", 0) }
        db.update("imports", cv, "file_hash=?", arrayOf(fileHash))
        _imports.value = _imports.value.map {
            if (it.fileHash == fileHash) it.copy(pendingUpload = false) else it
        }
    }

    fun tracksIn(bounds: Bounds): List<TravelTrack> =
        _tracks.value.filter { it.bounds.intersects(bounds) }

    fun clearAll() {
        val db = helper?.writableDatabase
        if (db != null) {
            db.beginTransaction()
            try {
                db.execSQL("delete from tracks")
                db.execSQL("delete from imports")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        _tracks.value = emptyList()
        _imports.value = emptyList()
    }

    private fun values(t: TravelTrack) = ContentValues().apply {
        put("client_id", t.clientId)
        put("source", t.source)
        put("mode", t.mode)
        put("started_ms", t.startedAt)
        put("ended_ms", t.endedAt)
        put("distance_m", t.distanceM)
        put("point_count", t.pointCount)
        put("path", t.path)
        put("min_lat", t.minLat)
        put("min_lng", t.minLng)
        put("max_lat", t.maxLat)
        put("max_lng", t.maxLng)
        put("import_hash", t.importHash)
        put("road_matched", if (t.roadMatched) 1 else 0)
        put("updated_ms", System.currentTimeMillis())
        put("pending", if (t.pendingUpload) 1 else 0)
    }

    private fun values(s: TimelineImportSummary) = ContentValues().apply {
        put("file_hash", s.fileHash)
        put("format", s.format)
        put("raw_storage_path", s.rawStoragePath)
        put("raw_bytes", s.rawBytes)
        put("raw_gzip_bytes", s.rawGzipBytes)
        put("track_count", s.trackCount)
        put("point_count", s.pointCount)
        put("first_day", s.firstDay)
        put("last_day", s.lastDay)
        put("imported_at", s.importedAt)
        put("pending", if (s.pendingUpload) 1 else 0)
    }

    private class TravelDb(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onConfigure(db: SQLiteDatabase) {
            db.setForeignKeyConstraintsEnabled(true)
            runCatching { db.enableWriteAheadLogging() }
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""
                create table if not exists tracks (
                  client_id text primary key,
                  source text not null,
                  mode text not null,
                  started_ms integer not null,
                  ended_ms integer not null,
                  distance_m real not null,
                  point_count integer not null,
                  path text not null,
                  min_lat real not null,
                  min_lng real not null,
                  max_lat real not null,
                  max_lng real not null,
                  import_hash text not null default '',
                  road_matched integer not null default 0,
                  updated_ms integer not null,
                  pending integer not null default 1
                )
            """.trimIndent())
            db.execSQL("create index if not exists tracks_start on tracks(started_ms)")
            db.execSQL("create index if not exists tracks_bbox on tracks(min_lat,max_lat,min_lng,max_lng)")
            db.execSQL("""
                create table if not exists imports (
                  file_hash text primary key,
                  format text not null,
                  raw_storage_path text not null default '',
                  raw_bytes integer not null default 0,
                  raw_gzip_bytes integer not null default 0,
                  track_count integer not null default 0,
                  point_count integer not null default 0,
                  first_day text not null default '',
                  last_day text not null default '',
                  imported_at integer not null,
                  pending integer not null default 1
                )
            """.trimIndent())
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL(
                    "alter table tracks add column road_matched integer not null default 0")
            }
        }
    }
}

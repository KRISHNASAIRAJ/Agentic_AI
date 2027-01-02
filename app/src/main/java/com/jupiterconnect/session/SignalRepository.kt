package com.jupiterconnect.session

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import com.jupiterconnect.transport.ClusterRepository

/** One signalised junction the rider crosses. */
data class Junction(
    val id: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val seeded: Boolean = false,
    val createdAtMs: Long,
    /**
     * Approach direction of travel that does not exist here (3-way junction):
     * no samples or model are ever recorded for it. Null for 4-way junctions.
     */
    val missingSide: Side? = null,
) {
    val coordinates: String get() = "%.5f, %.5f".format(Locale.US, lat, lng)

    /** Approaches a rider can actually arrive on at this junction. */
    val sides: List<Side> get() = Side.values().filter { it != missingSide }
}

/** One colour observation on one approach, auto or entered by the rider. */
data class SignalSample(
    val junctionId: String,
    val side: Side,
    val color: SignalColor,
    val atMs: Long,
    val source: SampleSource,
    val movement: Movement = Movement.UNKNOWN,
    /** AUTO_STOP red: how long the rider stood still until moving. */
    val waitMs: Long = 0L,
    /** MANUAL_ENTRY: how long the tapped colour lasts. */
    val durationMs: Long = 0L,
) {
    fun toTiming(): TimingSample? = when {
        source == SampleSource.AUTO_STOP && color == SignalColor.RED ->
            TimingSample(atMs, TimingSample.Kind.RED_WAIT, waitMs = waitMs)
        color == SignalColor.GREEN && durationMs > 0 ->
            TimingSample(atMs, TimingSample.Kind.GREEN_DURATION, durationMs = durationMs)
        color == SignalColor.GREEN -> TimingSample(atMs, TimingSample.Kind.GREEN_START)
        color == SignalColor.AMBER -> TimingSample(atMs, TimingSample.Kind.AMBER_START)
        color == SignalColor.RED && durationMs > 0 ->
            TimingSample(atMs, TimingSample.Kind.RED_DURATION, durationMs = durationMs)
        else -> null
    }
}

/**
 * Local store for junctions and signal samples, in the same SharedPreferences
 * style as the rest of the app. Junctions are discovered from movement
 * (repeated stops) or seeded from coordinates the rider pasted; samples come
 * from stops and manual entries. Nothing leaves the phone.
 */
object SignalRepository {
    private const val PREFS = "jupiter_signals"
    private const val KEY_JUNCTIONS = "junctions"
    private const val KEY_SAMPLES = "samples"
    private const val KEY_CANDIDATES = "candidates"
    private const val KEY_SEEDED = "seeded_v1"
    private const val KEY_RESEED = "reseed_v2"
    private const val KEY_DELETED = "deleted_junction"
    private const val KEY_DELETED_SAMPLES = "deleted_samples"
    private const val KEY_SEEDED_SAMPLES = "seeded_samples_v2"
    private const val KEY_WIPRO_SEED = "wipro_seeded_v1"
    private const val KEY_IRDAI_SEED = "irdai_seeded_v1"
    private const val KEY_AUTO_LEARNING = "auto_learning"
    private const val KEY_CLEARED_KEYS = "cleared_sample_keys_v1"

    /** Junction match radius for a stop, in metres. */
    const val MATCH_RADIUS_M = 80.0
    private const val MAX_SAMPLES = 1500
    private const val MAX_CANDIDATES = 200
    /** Real samples needed before a time-bucket/day-type pool stands alone. */
    private const val MIN_BUCKET_SAMPLES = 10

    private var prefs: SharedPreferences? = null
    private val _junctions = MutableStateFlow<List<Junction>>(emptyList())
    val junctions: StateFlow<List<Junction>> = _junctions.asStateFlow()
    private val _samples = MutableStateFlow<List<SignalSample>>(emptyList())
    val samples: StateFlow<List<SignalSample>> = _samples.asStateFlow()
    private val _candidates = MutableStateFlow<List<JunctionCandidate>>(emptyList())
    val candidates: StateFlow<List<JunctionCandidate>> = _candidates.asStateFlow()
    private val _lastDeleted = MutableStateFlow<Junction?>(null)
    val lastDeleted: StateFlow<Junction?> = _lastDeleted.asStateFlow()
    private val modelCache = HashMap<String, PhaseModel?>()
    /**
     * Keys of samples the rider explicitly cleared (or deleted), kept as
     * tombstones so the cloud backup drops them too and a later cloud
     * restore can never resurrect them. Guarded by synchronizing on the set.
     */
    private val clearedSampleKeys = mutableSetOf<String>()

    /** Bumped on every junction/sample change: the cloud upload skips unchanged data. */
    @Volatile var version = 0L
        private set

    /**
     * True while the rider is manually recording in the recorder UI.
     * Automatic stop learning is paused then, so auto samples never mix
     * into a hand-tapped recording pass.
     */
    @Volatile var manualRecordingActive: Boolean = false

    /**
     * Automatic stop-based learning. Off by default from now on: only the
     * rider's manual recordings teach new timings (existing samples and
     * models are untouched and keep displaying as before).
     */
    val autoLearning = MutableStateFlow(false)

    fun setAutoLearning(on: Boolean) {
        autoLearning.value = on
        prefs?.edit()?.putBoolean(KEY_AUTO_LEARNING, on)?.apply()
    }

    /** Ask the service to back the signal store up to the cloud promptly. */
    private fun requestCloudBackup() {
        runCatching { ClusterRepository.requestSignalBackup() }
    }

    private fun clearedKeysSnapshot(): Set<String> =
        synchronized(clearedSampleKeys) { clearedSampleKeys.toSet() }

    private fun persistClearedKeys() {
        val text = clearedKeysSnapshot().joinToString(";")
        prefs?.edit()?.putString(KEY_CLEARED_KEYS, text)?.apply()
    }

    /** Tombstone one real (non-seeded) sample so cloud restores skip it. */
    private fun tombstone(sample: SignalSample): Boolean {
        if (sample.source == SampleSource.SEEDED) return false
        return synchronized(clearedSampleKeys) { clearedSampleKeys.add(signalSampleKey(sample)) }
    }

    /** The two junctions the rider sent coordinates for; imported once. */
    private data class JunctionSeed(
        val name: String,
        val lat: Double,
        val lng: Double,
        val missingSide: Side? = null,
    )

    private val seeds = listOf(
        JunctionSeed("GT Reddy Circle", 17.414029, 78.333048),
        // 3-way junction: arms run west, east and north - no south arm, so
        // nobody ever approaches heading north (Side.NORTH).
        JunctionSeed("TNGOS", 17.426957, 78.334019, missingSide = Side.NORTH),
        // ISB Road x Gopanpally-Wipro Road junction centre (user records
        // it on foot; no seeded timings - learned from manual recordings).
        JunctionSeed("Wipro Circle", 17.425600, 78.340500),
        // On Gopanpally-Wipro Road between TNGOS and Wipro Circle;
        // 3-way junction: arms run west, east and south - no north arm,
        // so nobody ever approaches heading south (Side.SOUTH).
        JunctionSeed("IRDAI Junction", 17.426817, 78.335719, missingSide = Side.SOUTH),
    )

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val p = prefs ?: return
        _junctions.value = parseJunctions(p.getString(KEY_JUNCTIONS, "").orEmpty())
        _samples.value = parseSamples(p.getString(KEY_SAMPLES, "").orEmpty())
        _candidates.value = parseCandidates(p.getString(KEY_CANDIDATES, "").orEmpty())
        _lastDeleted.value = parseJunctions(p.getString(KEY_DELETED, "").orEmpty()).firstOrNull()
        synchronized(clearedSampleKeys) {
            clearedSampleKeys.addAll(
                p.getString(KEY_CLEARED_KEYS, "").orEmpty().split(';').filter { it.isNotBlank() })
        }
        autoLearning.value = p.getBoolean(KEY_AUTO_LEARNING, false)
        if (!p.getBoolean(KEY_SEEDED, false)) {
            seeds.forEach { addJunction(it.name, it.lat, it.lng, seeded = true,
                missingSide = it.missingSide) }
            p.edit().putBoolean(KEY_SEEDED, true).apply()
        } else if (!p.getBoolean(KEY_RESEED, false)) {
            // A seeded junction was deleted by mistake on an earlier build
            // (which also dropped its samples): put the seeds back once.
            seeds.forEach { addJunction(it.name, it.lat, it.lng, seeded = true,
                missingSide = it.missingSide) }
            p.edit().putBoolean(KEY_RESEED, true).apply()
        }
        // TNGOS was seeded before 3-way support: mark its missing northbound
        // approach and drop any bogus heading-north samples (exit-queue noise
        // matched to the junction - there is no south arm to approach from).
        val tngosId = junctionId(17.426957, 78.334019)
        if (_junctions.value.any { it.id == tngosId && it.missingSide == null }) {
            _junctions.value = _junctions.value.map {
                if (it.id == tngosId) it.copy(missingSide = Side.NORTH) else it
            }
            _samples.value = _samples.value.filterNot {
                it.junctionId == tngosId && it.side == Side.NORTH
            }
            persistJunctions()
            persistSamples()
        }
        // Wipro Circle added later (rider records it on foot): seed it once
        // on existing installs too, without resurrecting it after a delete.
        if (!p.getBoolean(KEY_WIPRO_SEED, false)) {
            addJunction("Wipro Circle", 17.425600, 78.340500, seeded = true)
            p.edit().putBoolean(KEY_WIPRO_SEED, true).apply()
        }
        // IRDAI Junction added later (rider records it manually too): seed
        // it once on existing installs, without resurrecting after a delete.
        if (!p.getBoolean(KEY_IRDAI_SEED, false)) {
            addJunction("IRDAI Junction", 17.426817, 78.335719, seeded = true,
                missingSide = Side.SOUTH)
            p.edit().putBoolean(KEY_IRDAI_SEED, true).apply()
        }
        // IRDAI was seeded before its 3-way shape was mapped: arms run
        // west/east/south (no north arm), so mark the missing southbound
        // approach and drop any bogus heading-south samples matched to it.
        val irdaiId = junctionId(17.426817, 78.335719)
        if (_junctions.value.any { it.id == irdaiId && it.missingSide == null }) {
            _junctions.value = _junctions.value.map {
                if (it.id == irdaiId) it.copy(missingSide = Side.SOUTH) else it
            }
            _samples.value = _samples.value.filterNot {
                it.junctionId == irdaiId && it.side == Side.SOUTH
            }
            persistJunctions()
            persistSamples()
        }
        if (!p.getBoolean(KEY_SEEDED_SAMPLES, false)) {
            seedGtReddyTimings()
            p.edit().putBoolean(KEY_SEEDED_SAMPLES, true).commit()
        }
    }

    @Synchronized
    fun addJunction(name: String, lat: Double, lng: Double, seeded: Boolean = false,
        missingSide: Side? = null): Junction {
        val id = junctionId(lat, lng)
        _junctions.value.firstOrNull { it.id == id }?.let { return it }
        val junction = Junction(id, name, lat, lng, seeded, System.currentTimeMillis(),
            missingSide = missingSide)
        _junctions.value = _junctions.value + junction
        _candidates.value = _candidates.value.filter {
            distanceM(it.lat, it.lng, lat, lng) > MATCH_RADIUS_M
        }
        persistJunctions(commit = true)
        persistCandidates()
        return junction
    }

    @Synchronized
    fun rename(id: String, name: String) {
        _junctions.value = _junctions.value.map { if (it.id == id) it.copy(name = name) else it }
        persistJunctions()
    }

    /**
     * Delete a junction but keep it (with its samples) as the one undo slot,
     * so a mistaken delete is recoverable from the junction list.
     */
    @Synchronized
    fun remove(id: String) {
        val junction = _junctions.value.firstOrNull { it.id == id } ?: return
        val lost = _samples.value.filter { it.junctionId == id }
        _junctions.value = _junctions.value.filterNot { it.id == id }
        _samples.value = _samples.value.filterNot { it.junctionId == id }
        modelCache.clear()
        _lastDeleted.value = junction
        prefs?.edit()
            ?.putString(KEY_DELETED, encodeJunctions(listOf(junction)))
            ?.putString(KEY_DELETED_SAMPLES, encodeSamples(lost))
            ?.commit()
        persistJunctions(commit = true)
        persistSamples(commit = true)
    }

    /** Bring back the last deleted junction and its samples. */
    @Synchronized
    fun restoreLastDeleted(): Boolean {
        val junction = _lastDeleted.value ?: return false
        if (_junctions.value.none { it.id == junction.id }) {
            _junctions.value = _junctions.value + junction
            _samples.value = _samples.value +
                parseSamples(prefs?.getString(KEY_DELETED_SAMPLES, "").orEmpty())
        }
        _lastDeleted.value = null
        modelCache.clear()
        prefs?.edit()?.remove(KEY_DELETED)?.remove(KEY_DELETED_SAMPLES)?.apply()
        persistJunctions(commit = true)
        persistSamples(commit = true)
        return true
    }

    /**
     * Drop every learned sample of a junction but keep the junction. The
     * removed real samples are tombstoned first, so the next cloud backup
     * deletes them there too and a cloud restore can never bring them back.
     */
    @Synchronized
    fun clearSamples(id: String) {
        var tombstoned = false
        _samples.value.filter { it.junctionId == id }
            .forEach { if (tombstone(it)) tombstoned = true }
        _samples.value = _samples.value.filterNot { it.junctionId == id }
        modelCache.clear()
        if (tombstoned) persistClearedKeys()
        persistSamples(commit = true)
        requestCloudBackup()
    }

    /**
     * Delete one sample (e.g. a queue-creep stop that is not a real red).
     * Only the first exactly-matching row goes, so duplicates stay intact.
     * The caller keeps the row to offer undo via [addSample].
     */
    @Synchronized
    fun removeSample(sample: SignalSample): Boolean {
        val next = removeFirstSample(_samples.value, sample)
        if (next.size == _samples.value.size) return false
        _samples.value = next
        modelCache.clear()
        // Deletion is synced too (undo via addSample lifts the tombstone).
        if (tombstone(sample)) persistClearedKeys()
        persistSamples(commit = true)
        requestCloudBackup()
        return true
    }

    /**
     * GT Reddy Circle timings as dictated by the rider (2026-12-10), seeded
     * once as SEEDED samples aligned to that day's recorded green onsets:
     * small roads 27 s green / 110 s red, main roads 37 s green / 100 s red
     * (including towards Gachibowli), amber 3 s (140 s cycle). Predictions
     * run on these until the rider's own tapped anchors take over (see
     * modelFor); every seeded row stays individually deletable like any
     * other sample.
     */
    private fun seedGtReddyTimings() {
        val junctionId = GT_REDDY_JUNCTION_ID
        if (_junctions.value.none { it.id == junctionId }) return
        val now = System.currentTimeMillis()
        val specs = listOf(
            // side, greenSec, redSec, observed green onset (epoch ms, IST)
            SeedSpec(Side.EAST, 27, 110, 1796896644000L),
            SeedSpec(Side.WEST, 27, 110, 1796896575000L),
            SeedSpec(Side.SOUTH, 37, 100, 1796896533000L),
            SeedSpec(Side.NORTH, 37, 100, 1796896606000L), // towards Gachibowli
        )
        val seeded = specs.flatMap {
            seededSamplesFor(junctionId, it.side, it.greenSec, it.redSec, it.refOnsetMs, now)
        }
        // Re-seeding (v2+) replaces stale seeded rows instead of adding to them.
        val kept = _samples.value.filterNot {
            it.junctionId == junctionId && it.source == SampleSource.SEEDED
        }
        _samples.value = (kept + seeded).takeLast(MAX_SAMPLES)
        modelCache.clear()
        persistSamples(commit = true)
    }

    private data class SeedSpec(
        val side: Side,
        val greenSec: Int,
        val redSec: Int,
        val refOnsetMs: Long,
    )

    @Synchronized
    fun addSample(sample: SignalSample) {
        val junction = _junctions.value.firstOrNull { it.id == sample.junctionId } ?: return
        // Approaches that do not exist (3-way junction) never record.
        if (sample.side == junction.missingSide) return
        val list = (_samples.value + sample)
        _samples.value = if (list.size > MAX_SAMPLES) list.takeLast(MAX_SAMPLES) else list
        persistSamples()
        // Undoing a delete re-adds the exact sample: lift its tombstone.
        val lifted = synchronized(clearedSampleKeys) {
            clearedSampleKeys.remove(signalSampleKey(sample))
        }
        if (lifted) persistClearedKeys()
        // Every newly found sample (tapped segment, auto stop) is backed
        // up to the cloud promptly, not at the next five-minute sync.
        requestCloudBackup()
    }

    /** Rider entered a colour and how long it lasts. */
    fun addManualEntry(junctionId: String, side: Side, color: SignalColor, durationSec: Int) {
        addSample(SignalSample(junctionId, side, color, System.currentTimeMillis(),
            SampleSource.MANUAL_ENTRY, durationMs = durationSec * 1000L))
    }

    /** One segment timed with the recorder: colour, when it started, how long it ran. */
    fun addRecordedSegment(
        junctionId: String,
        side: Side,
        color: SignalColor,
        startMs: Long,
        durationMs: Long,
    ) {
        if (durationMs < 1_000L) return
        addSample(SignalSample(junctionId, side, color, startMs, SampleSource.MANUAL_ENTRY,
            durationMs = durationMs))
    }

    /**
     * Feed one completed stop. Matches a known junction and records the red
     * wait; otherwise clusters it and promotes the cluster to a junction once
     * it is clearly a repeated signal.
     */
    @Synchronized
    fun recordStop(stop: StopEvent, movement: Movement = Movement.UNKNOWN) {
        if (manualRecordingActive || !autoLearning.value) return
        val nearest = nearest(stop.lat, stop.lng, MATCH_RADIUS_M)
        if (nearest != null) {
            // Queue creep splits one red into several short stops (stop, roll
            // 10 m, stop again). If the previous auto sample at the same
            // junction and side ended less than a minute ago, this is the same
            // red - extend it instead of counting a second, shorter one.
            val last = _samples.value.lastOrNull()
            if (last != null && last.junctionId == nearest.id && last.side == stop.side &&
                last.source == SampleSource.AUTO_STOP && last.color == SignalColor.RED &&
                stop.startMs - (last.atMs + last.waitMs) in 0L..60_000L
            ) {
                _samples.value = _samples.value.dropLast(1) +
                    last.copy(
                        waitMs = last.waitMs + stop.waitMs,
                        movement = if (movement != Movement.UNKNOWN) movement else last.movement,
                    )
                persistSamples()
                requestCloudBackup()
                return
            }
            addSample(SignalSample(
                junctionId = nearest.id,
                side = stop.side,
                color = SignalColor.RED,
                atMs = stop.startMs,
                source = SampleSource.AUTO_STOP,
                movement = movement,
                waitMs = stop.waitMs,
            ))
            return
        }
        _candidates.value = JunctionClusterer.add(_candidates.value, stop)
            .takeLast(MAX_CANDIDATES)
        val ready = _candidates.value.firstOrNull { it.promote() }
        if (ready != null) {
            addJunction(defaultName(ready.lat, ready.lng), ready.lat, ready.lng)
            _candidates.value = _candidates.value.filterNot { it === ready }
        }
        persistCandidates()
    }

    fun nearest(lat: Double, lng: Double, maxM: Double = Double.MAX_VALUE): Junction? =
        _junctions.value.minByOrNull { distanceM(lat, lng, it.lat, it.lng) }
            ?.takeIf { distanceM(lat, lng, it.lat, it.lng) <= maxM }

    /** Every junction within [maxM] of a point, nearest first. */
    fun junctionsWithin(lat: Double, lng: Double, maxM: Double): List<Junction> =
        _junctions.value
            .filter { distanceM(lat, lng, it.lat, it.lng) <= maxM }
            .sortedBy { distanceM(lat, lng, it.lat, it.lng) }

    fun samplesFor(junctionId: String): List<SignalSample> =
        _samples.value.filter { it.junctionId == junctionId }

    /**
     * Learned amber/clearance span for a junction's recorder, in milliseconds.
     * Uses the rider's recorded amber-to-red spans across all approaches so
     * inferred change-overs match the real controller.
     */
    fun learnedChangeoverMs(junctionId: String): Long {
        val timing = samplesFor(junctionId).mapNotNull { it.toTiming() }
        return PhaseEstimator.amberDurationsSec(timing) * 1000L
    }

    /**
     * The learned model for one approach, using the current time-of-day
     * bucket when it has enough samples, else the whole day. Within a
     * bucket, weekday and weekend samples are kept apart once the matching
     * day-type has enough real samples of its own (some junctions - Wipro
     * Circle, the rider suspects - run different weekend timings; the
     * split is learned from recordings, never assumed). Null when the
     * data is too thin or too scattered to be trusted.
     */
    fun modelFor(
        junctionId: String,
        side: Side,
        atMs: Long,
        movement: Movement = Movement.UNKNOWN,
    ): PhaseModel? {
        val junction = _junctions.value.firstOrNull { it.id == junctionId }
        if (junction != null && side == junction.missingSide) return null
        val sideSamples = samplesFor(junctionId).filter { it.side == side }
        // Movement-specific timing is used only once enough tagged samples
        // exist; otherwise the established compass-side pool remains the
        // fallback so sparse data never hides a usable countdown.
        val movementSamples = if (movement == Movement.UNKNOWN) emptyList()
            else sideSamples.filter { it.movement == movement }
        val all = if (movementSamples.size >= 3) movementSamples else sideSamples
        // Dictated seed timings only stand in until the rider's own tapped
        // samples take over (2 manual samples on this side - one recorded
        // green segment plus its red segment is a full pass): after that
        // the seeds must not drag the fit if the controller ever re-times.
        val real = all.filter { it.source != SampleSource.SEEDED }
        val realManual = real.count {
            val t = it.toTiming()
            t?.kind == TimingSample.Kind.GREEN_START ||
                t?.kind == TimingSample.Kind.GREEN_DURATION ||
                t?.kind == TimingSample.Kind.RED_DURATION
        }
        val pool = if (realManual >= 2) real else all
        if (pool.isEmpty()) return null
        val bucket = timeBucket(atMs)
        val weekend = weekendAt(atMs)
        val bucketed = pool.filter { timeBucket(it.atMs) == bucket }
        val dayBucketed = bucketed.filter { weekendAt(it.atMs) == weekend }
        // Seeded rows are dictated stand-ins, not evidence for this time of
        // day: a fresh re-seed must not trigger a bucket-only fit on its own.
        val realInDayBucket = dayBucketed.count { it.source != SampleSource.SEEDED }
        val realInBucket = bucketed.count { it.source != SampleSource.SEEDED }
        val useDayBucket = realInDayBucket >= MIN_BUCKET_SAMPLES
        val useBucket = !useDayBucket && realInBucket >= MIN_BUCKET_SAMPLES
        val chosen = when {
            useDayBucket -> dayBucketed
            useBucket -> bucketed
            else -> pool
        }
        val poolKey = when {
            useDayBucket -> "day$bucket-${if (weekend) "we" else "wd"}"
            useBucket -> "bucket$bucket"
            else -> "-1"
        }
        val key = "$junctionId|$side|$movement|${all.size >= 3 && movementSamples.size >= 3}|$poolKey|${chosen.size}"
        // When the rider's own recordings replaced the seeds (pool = real)
        // but do not fit yet - a green-only pass, say - fall back to the
        // seeded pool rather than showing nothing at all: dictated timings
        // stand in until real samples actually learn, not merely exist.
        val seedFallback = if (pool === all) null else when {
            useDayBucket -> all.filter {
                timeBucket(it.atMs) == bucket && weekendAt(it.atMs) == weekend }
            useBucket -> all.filter { timeBucket(it.atMs) == bucket }
            else -> all
        }
        return synchronized(modelCache) {
            if (modelCache.containsKey(key)) modelCache[key]
            else estimateWithSeedFallback(
                chosen.mapNotNull { it.toTiming() },
                seedFallback?.mapNotNull { it.toTiming() })
                .also { modelCache[key] = it }
        }
    }

    /**
     * Every approach's model for one junction, reconciled into a single
     * coherent cycle ([reconciledModels]) so sibling greens can never
     * overlap in what the UI/cluster show. Pair with [predictForSide]
     * for the phase of one side.
     */
    fun modelsFor(
        junctionId: String,
        atMs: Long,
        movement: Movement = Movement.UNKNOWN,
    ): Map<Side, PhaseModel> {
        val junction = _junctions.value.firstOrNull { it.id == junctionId }
            ?: return emptyMap()
        val raw = junction.sides.mapNotNull { s ->
            modelFor(junctionId, s, atMs, movement)?.let { s to it }
        }.toMap()
        return reconciledModels(raw, junction.sides)
    }

    /** 6-hour buckets: night / morning / afternoon / evening. */
    private fun timeBucket(atMs: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = atMs }
        return c.get(Calendar.HOUR_OF_DAY) / 6
    }

    /** True when [atMs] falls on a local Saturday/Sunday (weekend plan). */
    private fun weekendAt(atMs: Long): Boolean {
        val c = Calendar.getInstance().apply { timeInMillis = atMs }
        return isWeekendDay(c.get(Calendar.DAY_OF_WEEK))
    }

    fun exportJunctions(): String = _junctions.value.joinToString("\n") {
        "${it.name}, ${"%.6f".format(Locale.US, it.lat)}, ${"%.6f".format(Locale.US, it.lng)}"
    }

    /**
     * Import junction lines; returns how many were added. Each line may be
     *  - "name, lat, lng" (the export format),
     *  - a Google Maps coordinate pair ("17.4268, 78.3357"), or
     *  - a pasted Google Maps link (@lat,lng, !3d..!4d.. or ?q=lat,lng).
     */
    @Synchronized
    fun importJunctions(text: String): Int {
        var added = 0
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { line ->
                val parsed = parseJunctionLine(line) ?: return@forEach
                val before = _junctions.value.size
                addJunction(parsed.first, parsed.second, parsed.third)
                if (_junctions.value.size > before) added++
            }
        return added
    }

    private fun defaultName(lat: Double, lng: Double): String =
        "Signal ${"%.4f".format(Locale.US, lat)}, ${"%.4f".format(Locale.US, lng)}"

    // ------------------------------------------------------------------ cloud

    /** Whole signal database as one JSON document for the cloud backup. */
    fun exportDocument(): JSONObject = JSONObject().apply {
        val junctionArray = JSONArray()
        _junctions.value.forEach {
            junctionArray.put(JSONObject()
                .put("id", it.id).put("name", it.name)
                .put("lat", it.lat).put("lng", it.lng)
                .put("seeded", it.seeded).put("created", it.createdAtMs)
                .put("missingSide", it.missingSide?.name ?: ""))
        }
        put("junctions", junctionArray)
        val sampleArray = JSONArray()
        _samples.value.forEach {
            // Seeded rows are regenerated locally on every install; syncing
            // them would resurrect stale seeds after a re-seed.
            if (it.source == SampleSource.SEEDED) return@forEach
            sampleArray.put(JSONObject()
                .put("j", it.junctionId).put("s", it.side.name)
                .put("c", it.color.name).put("at", it.atMs)
                .put("src", it.source.name).put("mv", it.movement.name)
                .put("w", it.waitMs).put("d", it.durationMs))
        }
        put("samples", sampleArray)
        // Tombstones of explicitly cleared/deleted samples: restores must
        // skip these keys so cleared samples stay cleared in the cloud too.
        val clearedArray = JSONArray()
        clearedKeysSnapshot().forEach { clearedArray.put(it) }
        put("clearedSamples", clearedArray)
        put("autoLearning", autoLearning.value)
        val candidateArray = JSONArray()
        _candidates.value.forEach { c ->
            candidateArray.put(listOf(
                c.lat.toString(), c.lng.toString(), c.stops.toString(),
                c.firstMs.toString(), c.lastMs.toString(),
            ).joinToString("|"))
        }
        put("candidates", candidateArray)
    }

    /**
     * Merge a cloud document into the local store: union of samples, except
     * keys the rider explicitly cleared ([clearSamples]) - those tombstones
     * travel in the document and stay deleted everywhere, so a stale cloud
     * copy can never resurrect cleared samples or wipe newer local learning.
     * Returns new rows added.
     */
    @Synchronized
    fun mergeDocument(o: JSONObject): Int {
        var added = 0
        // Cleared-sample tombstones from the cloud join the local set, then
        // every tombstoned sample is dropped locally - including any a
        // restore-before-upload race pulled in after the rider cleared.
        val incomingCleared = mutableSetOf<String>()
        o.optJSONArray("clearedSamples")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i).takeIf { it.isNotBlank() }?.let { incomingCleared.add(it) }
            }
        }
        val clearedChanged = synchronized(clearedSampleKeys) {
            clearedSampleKeys.addAll(incomingCleared)
        }
        val cleared = clearedKeysSnapshot()
        val keptSamples = withoutClearedSamples(_samples.value, cleared)
        var droppedCleared = 0
        if (keptSamples.size != _samples.value.size) {
            droppedCleared = _samples.value.size - keptSamples.size
            _samples.value = keptSamples
            modelCache.clear()
        }
        val known = _junctions.value.map { it.id }.toMutableSet()
        val junctionArray = o.optJSONArray("junctions") ?: JSONArray()
        val newJunctions = mutableListOf<Junction>()
        for (i in 0 until junctionArray.length()) {
            val r = junctionArray.optJSONObject(i) ?: continue
            val id = r.optString("id")
            if (id.isBlank() || !known.add(id)) continue
            newJunctions += Junction(id, r.optString("name"), r.optDouble("lat"),
                r.optDouble("lng"), r.optBoolean("seeded"), r.optLong("created"),
                missingSide = r.optString("missingSide").takeIf { it.isNotBlank() }
                    ?.let { runCatching { Side.valueOf(it) }.getOrNull() })
        }
        if (newJunctions.isNotEmpty()) {
            _junctions.value = _junctions.value + newJunctions
            added += newJunctions.size
        }
        val seen = _samples.value.map { signalSampleKey(it) }.toHashSet()
        val sampleArray = o.optJSONArray("samples") ?: JSONArray()
        val newSamples = mutableListOf<SignalSample>()
        for (i in 0 until sampleArray.length()) {
            val r = sampleArray.optJSONObject(i) ?: continue
            val junctionId = r.optString("j")
            if (_junctions.value.none { it.id == junctionId }) continue
            val s = SignalSample(
                junctionId = junctionId,
                side = runCatching { Side.valueOf(r.optString("s")) }.getOrDefault(Side.NORTH),
                color = runCatching { SignalColor.valueOf(r.optString("c")) }
                    .getOrDefault(SignalColor.RED),
                atMs = r.optLong("at"),
                source = runCatching { SampleSource.valueOf(r.optString("src")) }
                    .getOrDefault(SampleSource.AUTO_STOP),
                movement = runCatching { Movement.valueOf(r.optString("mv")) }
                    .getOrDefault(Movement.UNKNOWN),
                waitMs = r.optLong("w"),
                durationMs = r.optLong("d"),
            )
            // Seeded rows from an older cloud backup must not come back:
            // seedGtReddyTimings regenerates the current set locally.
            if (s.source == SampleSource.SEEDED) continue
            // Explicitly cleared samples stay cleared, in every restore.
            val key = signalSampleKey(s)
            if (key in cleared) continue
            if (seen.add(key)) newSamples += s
        }
        if (newSamples.isNotEmpty()) {
            _samples.value = (_samples.value + newSamples).takeLast(MAX_SAMPLES)
            added += newSamples.size
        }
        val incomingCandidates = o.optJSONArray("candidates")?.let { arr ->
            parseCandidates((0 until arr.length()).joinToString(";") { arr.optString(it) })
        }.orEmpty()
        if (incomingCandidates.isNotEmpty()) {
            val mergedCandidates = _candidates.value.toMutableList()
            for (incoming in incomingCandidates) {
                val index = mergedCandidates.indexOfFirst {
                    distanceM(it.lat, it.lng, incoming.lat, incoming.lng) <=
                        JunctionClusterer.MATCH_RADIUS_M
                }
                if (index < 0) mergedCandidates += incoming
                else {
                    val current = mergedCandidates[index]
                    mergedCandidates[index] = current.copy(
                        stops = maxOf(current.stops, incoming.stops),
                        firstMs = minOf(current.firstMs, incoming.firstMs),
                        lastMs = maxOf(current.lastMs, incoming.lastMs),
                    )
                }
            }
            val trimmed = mergedCandidates.takeLast(MAX_CANDIDATES)
            if (trimmed != _candidates.value) {
                _candidates.value = trimmed
                persistCandidates()
            }
        }
        if (o.has("autoLearning")) setAutoLearning(o.optBoolean("autoLearning", false))
        if (clearedChanged) persistClearedKeys()
        if (added > 0 || droppedCleared > 0) {
            persistJunctions()
            persistSamples()
        }
        return added
    }

    private fun junctionId(lat: Double, lng: Double): String =
        "%.4f,%.4f".format(Locale.US, lat, lng)

    // ------------------------------------------------------------ persistence

    private fun encodeJunctions(list: List<Junction>): String = list.joinToString(";") {
        listOf(it.id, it.name, it.lat.toString(), it.lng.toString(),
            if (it.seeded) "1" else "0", it.createdAtMs.toString(),
            it.missingSide?.name ?: "").joinToString("|")
    }

    private fun encodeSamples(list: List<SignalSample>): String = list.joinToString(";") {
        listOf(it.junctionId, it.side.name, it.color.name, it.atMs.toString(),
            it.source.name, it.movement.name, it.waitMs.toString(),
            it.durationMs.toString()).joinToString("|")
    }

    private fun persistJunctions(commit: Boolean = false) {
        val editor = prefs?.edit()?.putString(KEY_JUNCTIONS, encodeJunctions(_junctions.value))
        if (commit) editor?.commit() else editor?.apply()
        version++
    }

    private fun persistSamples(commit: Boolean = false) {
        val editor = prefs?.edit()?.putString(KEY_SAMPLES, encodeSamples(_samples.value))
        if (commit) editor?.commit() else editor?.apply()
        version++
    }

    private fun persistCandidates() {
        val text = _candidates.value.joinToString(";") {
            listOf(it.lat.toString(), it.lng.toString(), it.stops.toString(),
                it.firstMs.toString(), it.lastMs.toString()).joinToString("|")
        }
        prefs?.edit()?.putString(KEY_CANDIDATES, text)?.apply()
    }

    private fun parseJunctions(text: String): List<Junction> =
        text.split(';').mapNotNull { row ->
            val p = row.split('|')
            if (p.size < 6) return@mapNotNull null
            val lat = p[2].toDoubleOrNull() ?: return@mapNotNull null
            val lng = p[3].toDoubleOrNull() ?: return@mapNotNull null
            // Older builds stored an extra flag at index 6 with missingSide
            // at 7; current rows carry missingSide at 6. Both parse (a "0"/"1"
            // at 6 is not a Side name, so it simply yields no missing side).
            val missingRaw = if (p.size >= 8) p.getOrNull(7) else p.getOrNull(6)
            Junction(p[0], p[1], lat, lng, p[4] == "1", p[5].toLongOrNull() ?: 0L,
                missingSide = missingRaw?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { Side.valueOf(it) }.getOrNull() })
        }

    private fun parseSamples(text: String): List<SignalSample> =
        text.split(';').mapNotNull { row ->
            val p = row.split('|')
            if (p.size < 8) return@mapNotNull null
            SignalSample(
                junctionId = p[0],
                side = runCatching { Side.valueOf(p[1]) }.getOrDefault(Side.NORTH),
                color = runCatching { SignalColor.valueOf(p[2]) }.getOrDefault(SignalColor.RED),
                atMs = p[3].toLongOrNull() ?: return@mapNotNull null,
                source = runCatching { SampleSource.valueOf(p[4]) }
                    .getOrDefault(SampleSource.AUTO_STOP),
                movement = runCatching { Movement.valueOf(p[5]) }
                    .getOrDefault(Movement.UNKNOWN),
                waitMs = p[6].toLongOrNull() ?: 0L,
                durationMs = p[7].toLongOrNull() ?: 0L,
            )
        }

    private fun parseCandidates(text: String): List<JunctionCandidate> =
        text.split(';').mapNotNull { row ->
            val p = row.split('|')
            if (p.size < 5) return@mapNotNull null
            val lat = p[0].toDoubleOrNull() ?: return@mapNotNull null
            val lng = p[1].toDoubleOrNull() ?: return@mapNotNull null
            JunctionCandidate(lat, lng, p[2].toIntOrNull() ?: 1,
                p[3].toLongOrNull() ?: 0L, p[4].toLongOrNull() ?: 0L)
        }
}

/** Stable identity of one sample row across local/cloud copies. */
internal fun signalSampleKey(s: SignalSample): String =
    "${s.junctionId}|${s.atMs}|${s.side}|${s.color}|${s.source}"

/** [samples] minus every row the rider explicitly cleared (tombstoned). */
internal fun withoutClearedSamples(
    samples: List<SignalSample>,
    clearedKeys: Set<String>,
): List<SignalSample> =
    if (clearedKeys.isEmpty()) samples
    else samples.filterNot { signalSampleKey(it) in clearedKeys }

/** Weekend day-type for a [Calendar] DAY_OF_WEEK value (Sat/Sun plan). */
internal fun isWeekendDay(dayOfWeek: Int): Boolean =
    dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY

/** [list] without the first row equal to [sample]; unchanged when absent. */
internal fun removeFirstSample(
    list: List<SignalSample>,
    sample: SignalSample,
): List<SignalSample> {
    val i = list.indexOf(sample)
    if (i < 0) return list
    return list.toMutableList().also { it.removeAt(i) }
}

/**
 * One junction import line -> (name, lat, lng), or null when the line has no
 * valid coordinate pair. Accepts the export format "name, lat, lng", the
 * Google Maps copy format "17.4268, 78.3357", and a pasted Google Maps link.
 * In a link the place pin (!3d..!4d..) wins over the map centre (@..), which
 * is only the viewport and can point somewhere else.
 */
internal fun parseJunctionLine(line: String): Triple<String, Double, Double>? {
    val text = line.trim()
    if (text.isEmpty()) return null
    val num = "(-?\\d{1,3}\\.\\d+)"
    fun validPair(lat: Double, lng: Double) =
        lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)
    fun find(regex: Regex): Pair<Double, Double>? {
        val m = regex.find(text) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lng = m.groupValues[2].toDoubleOrNull() ?: return null
        return if (validPair(lat, lng)) lat to lng else null
    }
    val coords = find(Regex("!3d$num!4d$num"))
        ?: find(Regex("@$num,$num"))
        ?: find(Regex("[?&](?:q|query|ll|center|destination)=$num,$num"))
        ?: find(Regex("$num\\s*,\\s*$num"))
        ?: return null
    val parts = text.split(',').map { it.trim() }
    val named = parts.size >= 3 && !text.contains("http", ignoreCase = true) &&
        parts[0].toDoubleOrNull() == null
    val name = if (named) parts[0]
    else "Signal %.4f, %.4f".format(Locale.US, coords.first, coords.second)
    return Triple(name, coords.first, coords.second)
}

/** Junction id of GT Reddy Circle (see [seedGtReddyTimings]). */
internal const val GT_REDDY_JUNCTION_ID = "17.4140,78.3330"

/** Junction id of TNGOS (3-way: no northbound approach). */
internal const val TNGOS_JUNCTION_ID = "17.4270,78.3340"

/** Junction id of Wipro Circle (ISB Road x Gopanpally-Wipro Road). */
internal const val WIPRO_JUNCTION_ID = "17.4256,78.3405"

/** Junction id of IRDAI Junction (Gopanpally-Wipro Road, east of TNGOS). */
internal const val IRDAI_JUNCTION_ID = "17.4268,78.3357"

/**
 * Place a rider on [side] is heading towards (or coming from, for the
 * TNGOS westbound approach), for display instead of compass words.
 *
 * GT Reddy Circle: ISB Road NE is towards Gachibowli, ISB Road SW towards
 * Kokapet, the cross road east runs to Medicover Hospital, and west along
 * Prism Road.
 *
 * TNGOS (arms west/east/north): heading west the rider came from Wipro
 * Circle and continues towards Tellapur on Wipro Circle Road (the road
 * west past TNGOS); heading east, back towards Wipro Circle. The north
 * arm is My Home Vihanga Road, so heading south the rider comes FROM
 * My Home Vihanga Road (TNGOS Colony is the locality, not a road there).
 *
 * Wipro Circle: ISB Road follows the GT Reddy axis (NE towards
 * Gachibowli, SW towards Kokapet); west is Wipro Circle Road towards
 * Tellapur, and the east arm runs onto Paayilis Road.
 *
 * IRDAI Junction (arms west/east/south): west towards Tellapur (via
 * TNGOS), east towards Wipro Circle; heading north the rider comes
 * FROM the south arm (Road No 2 / Nanakramguda side). There is no
 * north arm, so no southbound approach exists.
 * Null for every other junction / unlabelled side.
 */
internal fun towardsPlaceLabel(junctionId: String, side: Side): String? =
    when (junctionId) {
        GT_REDDY_JUNCTION_ID -> when (side) {
            Side.NORTH -> "Towards Gachibowli"
            Side.SOUTH -> "Towards Kokapet"
            Side.EAST -> "Towards Medicover Hospital"
            Side.WEST -> "Towards Prism Road"
        }
        TNGOS_JUNCTION_ID -> when (side) {
            Side.WEST -> "Towards Tellapur"
            Side.EAST -> "Towards Wipro Circle"
            Side.SOUTH -> "From My Home Vihanga Road"
            else -> null
        }
        WIPRO_JUNCTION_ID -> when (side) {
            Side.NORTH -> "Towards Gachibowli"
            Side.SOUTH -> "Towards Kokapet"
            Side.EAST -> "Towards Paayilis Road"
            Side.WEST -> "Towards Tellapur"
        }
        IRDAI_JUNCTION_ID -> when (side) {
            Side.WEST -> "Towards Tellapur"
            Side.EAST -> "Towards Wipro Circle"
            Side.NORTH -> "From Nanakramguda"
            else -> null
        }
        else -> null
    }

/**
 * Short destination name for [side] at [junctionId] (see
 * [towardsPlaceLabel]), for tight spots like side chips: just the place,
 * no "Towards"/"From ... towards" framing. Null where no place is known.
 */
internal fun shortPlaceLabel(junctionId: String, side: Side): String? =
    when (junctionId) {
        GT_REDDY_JUNCTION_ID -> when (side) {
            Side.NORTH -> "Gachibowli"
            Side.SOUTH -> "Kokapet"
            Side.EAST -> "Medicover Hosp."
            Side.WEST -> "Prism Road"
        }
        TNGOS_JUNCTION_ID -> when (side) {
            Side.WEST -> "Tellapur"
            Side.EAST -> "Wipro Circle"
            Side.SOUTH -> "My Home Vihanga Rd"
            else -> null
        }
        WIPRO_JUNCTION_ID -> when (side) {
            Side.NORTH -> "Gachibowli"
            Side.SOUTH -> "Kokapet"
            Side.EAST -> "Paayilis Road"
            Side.WEST -> "Tellapur"
        }
        IRDAI_JUNCTION_ID -> when (side) {
            Side.WEST -> "Tellapur"
            Side.EAST -> "Wipro Circle"
            Side.NORTH -> "Nanakramguda"
            else -> null
        }
        else -> null
    }

/** One running recorder count: [color] showing on an approach since [startMs]. */
data class SideRecording(val color: SignalColor, val startMs: Long)

/** A running count closed by a tap at [endMs]. */
data class ClosedRecording(val side: Side, val recording: SideRecording, val endMs: Long)

/** Recorder state after one tap, plus every segment the tap closed. */
data class RecorderTapResult(
    val recordings: Map<Side, SideRecording>,
    val closed: List<ClosedRecording>,
)

/**
 * Apply one recorder tap on [side] at [atMs]. A tap repeating the colour
 * already showing on that side changes nothing. Otherwise that side's
 * previous segment closes.
 *
 * A GREEN tap also settles every other approach, so recording one side
 * captures the timings of the rest: the 3 s before a green is the previous
 * side's amber (orange) changing over, so a side that was showing green has
 * its green segment closed 3 s before the tap, an amber segment is closed
 * over those 3 s, and its red starts at the tap. A side already showing
 * amber closes it at the tap and turns red; a side already red keeps
 * counting; a side not yet recorded starts red at the tap. [missingSide]
 * (3-way junction) is never touched.
 */
internal fun recorderTap(
    recordings: Map<Side, SideRecording>,
    side: Side,
    color: SignalColor,
    atMs: Long,
    missingSide: Side? = null,
    changeoverMs: Long = AMBER_BEFORE_GREEN_MS,
): RecorderTapResult {
    val prev = recordings[side]
    if (prev?.color == color) return RecorderTapResult(recordings, emptyList())
    val closed = mutableListOf<ClosedRecording>()
    prev?.let { closed += ClosedRecording(side, it, atMs) }
    val next = recordings.toMutableMap()
    if (color == SignalColor.GREEN) {
        for (other in Side.values()) {
            if (other == side || other == missingSide) continue
            val rec = recordings[other]
            when {
                rec == null -> next[other] = SideRecording(SignalColor.RED, atMs)
                rec.color == SignalColor.GREEN -> {
                    val amberStart = maxOf(rec.startMs, atMs - changeoverMs)
                    closed += ClosedRecording(other, rec, amberStart)
                    if (atMs - amberStart >= 1_000L) {
                        closed += ClosedRecording(
                            other, SideRecording(SignalColor.AMBER, amberStart), atMs)
                    }
                    next[other] = SideRecording(SignalColor.RED, atMs)
                }
                rec.color == SignalColor.AMBER -> {
                    closed += ClosedRecording(other, rec, atMs)
                    next[other] = SideRecording(SignalColor.RED, atMs)
                }
                else -> Unit // already red: keep counting
            }
        }
    }
    next[side] = SideRecording(color, atMs)
    return RecorderTapResult(next, closed)
}

/**
 * Estimate from the rider's own timings, falling back to the seeded pool
 * only when the real recordings do not fit yet. A working real fit always
 * wins, so re-timed controllers are learned from recordings, not dragged
 * by the dictated stand-ins.
 */
internal fun estimateWithSeedFallback(
    primary: List<TimingSample>,
    fallback: List<TimingSample>?,
): PhaseModel? =
    PhaseEstimator.estimate(primary)
        ?: fallback?.let { PhaseEstimator.estimate(it) }

/** Amber (orange) change-over before a green: 1 s orange + 2 s shifting to red. */
internal const val AMBER_BEFORE_GREEN_MS = 3_000L

/**
 * Dictated seed samples for one approach: the last four GREEN/RED segment
 * pairs at or before [nowMs], chained on the observed phase [refOnsetMs].
 * Green segments carry green+amber (3 s) like free-form tap recordings.
 */
internal fun seededSamplesFor(
    junctionId: String,
    side: Side,
    greenSec: Int,
    redSec: Int,
    refOnsetMs: Long,
    nowMs: Long,
): List<SignalSample> {
    val cycleMs = (greenSec + 3 + redSec) * 1000L
    val greenSegMs = (greenSec + 3) * 1000L
    val lastK = Math.floorDiv(nowMs - refOnsetMs, cycleMs)
    val out = mutableListOf<SignalSample>()
    for (k in lastK - 3..lastK) {
        val onset = refOnsetMs + k * cycleMs
        out += SignalSample(junctionId, side, SignalColor.GREEN, onset,
            SampleSource.SEEDED, durationMs = greenSegMs)
        out += SignalSample(junctionId, side, SignalColor.RED, onset + greenSegMs,
            SampleSource.SEEDED, durationMs = redSec * 1000L)
    }
    return out
}

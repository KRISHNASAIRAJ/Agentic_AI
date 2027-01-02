package com.jupiterconnect.travel

import android.util.JsonReader
import android.util.JsonToken
import java.io.Reader

/**
 * Streaming reader for Google Maps Timeline exports.
 *
 * Handles the current Android on-device `Timeline.json` (`semanticSegments`),
 * legacy Google Takeout `timelineObjects`, and the iOS bare-array layout.
 * `rawSignals` / `userLocationProfile` are deliberately skipped: the former is
 * huge and only covers recent weeks, while the road geometry lives in
 * `semanticSegments[].timelinePath`. Stopping once `semanticSegments` is read
 * also lets an interrupted export still import its complete segment data.
 */
class TimelineParser {

    private data class ActivityRange(val startMs: Long, val endMs: Long, val mode: String)

    fun parse(reader: Reader, cutoffMs: Long): TimelineParseResult {
        val json = JsonReader(reader)
        val drafts = ArrayList<TrackDraft>()
        val activities = ArrayList<ActivityRange>()
        var format = "unknown"
        var segmentsRead = false

        try {
            when (json.peek()) {
                JsonToken.BEGIN_ARRAY -> {
                    format = "ios_timeline"
                    segmentsRead = true
                    readSegmentArray(json, cutoffMs, drafts, activities)
                }
                JsonToken.BEGIN_OBJECT -> {
                    json.beginObject()
                    while (json.hasNext()) {
                        when (json.nextName()) {
                            "semanticSegments" -> {
                                format = "android_timeline"
                                segmentsRead = true
                                readSegmentArray(json, cutoffMs, drafts, activities)
                            }
                            "timelineObjects" -> {
                                format = "legacy_timeline"
                                segmentsRead = true
                                readLegacyArray(json, cutoffMs, drafts)
                            }
                            "rawSignals", "locations", "userLocationProfile" -> {
                                if (segmentsRead && format == "android_timeline") {
                                    return TimelineParseResult(drafts, format,
                                        drafts.sumOf { it.points.size })
                                }
                                runCatching { json.skipValue() }
                            }
                            else -> runCatching { json.skipValue() }
                        }
                    }
                    json.endObject()
                }
                else -> Unit
            }
        } catch (_: Exception) {
            // A truncated tail (rawSignals cut off by a failed export) does not
            // invalidate already-parsed semanticSegments.
            if (!segmentsRead) throw IllegalArgumentException("Unreadable Timeline JSON")
        }
        return TimelineParseResult(
            drafts = modeLabel(drafts, activities),
            format = format,
            pointCount = drafts.sumOf { it.points.size },
        )
    }

    private fun readSegmentArray(
        json: JsonReader,
        cutoffMs: Long,
        out: MutableList<TrackDraft>,
        activities: MutableList<ActivityRange>,
    ) {
        json.beginArray()
        while (json.hasNext()) {
            if (json.peek() != JsonToken.BEGIN_OBJECT) {
                json.skipValue()
                continue
            }
            var startMs = 0L
            var endMs = 0L
            var mode = "unknown"
            val points = ArrayList<TrackPoint>()
            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "startTime" -> startMs = TrackGeometry.parseIsoMs(json.nextString())
                    "endTime" -> endMs = TrackGeometry.parseIsoMs(json.nextString())
                    "timelinePath" -> readTimelinePath(json, startMs, cutoffMs, points)
                    "activity" -> mode = readActivity(json)
                    else -> runCatching { json.skipValue() }
                }
            }
            json.endObject()
            val filtered = points.filter { it.timeMs >= cutoffMs }
            if (filtered.size >= 2) {
                out += TrackDraft(
                    points = filtered,
                    mode = mode,
                    startedAt = filtered.first().timeMs,
                    endedAt = filtered.last().timeMs,
                )
            }
            if (startMs > 0L && endMs > startMs && mode != "unknown") {
                activities += ActivityRange(startMs, endMs, mode)
            }
        }
        json.endArray()
    }

    /** Current Android export: `"point": "17.3850°, 78.4867°", "time": "..."`. */
    private fun readTimelinePath(
        json: JsonReader,
        segmentStartMs: Long,
        cutoffMs: Long,
        out: MutableList<TrackPoint>,
    ) {
        if (json.peek() != JsonToken.BEGIN_ARRAY) {
            json.skipValue()
            return
        }
        json.beginArray()
        while (json.hasNext()) {
            if (json.peek() != JsonToken.BEGIN_OBJECT) {
                json.skipValue()
                continue
            }
            var latLng: Pair<Double, Double>? = null
            var timeMs = 0L
            var offsetMinutes: Double? = null
            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "point" -> if (json.peek() == JsonToken.STRING) {
                        latLng = TrackGeometry.parseLatLng(json.nextString())
                    } else json.skipValue()
                    "time" -> if (json.peek() == JsonToken.STRING) {
                        timeMs = TrackGeometry.parseIsoMs(json.nextString())
                    } else json.skipValue()
                    "durationMinutesOffsetFromStartTime" ->
                        if (json.peek() == JsonToken.NUMBER) offsetMinutes = json.nextDouble()
                        else json.skipValue()
                    else -> json.skipValue()
                }
            }
            json.endObject()
            val coord = latLng ?: continue
            val at = when {
                timeMs > 0L -> timeMs
                offsetMinutes != null && segmentStartMs > 0L ->
                    segmentStartMs + (offsetMinutes!! * 60_000L).toLong()
                else -> continue
            }
            if (at >= cutoffMs) out += TrackPoint(coord.first, coord.second, at)
        }
        json.endArray()
    }

    private fun readActivity(json: JsonReader): String {
        if (json.peek() != JsonToken.BEGIN_OBJECT) {
            json.skipValue()
            return "unknown"
        }
        var mode = "unknown"
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "topCandidate" -> mode = readTopCandidate(json)
                else -> runCatching { json.skipValue() }
            }
        }
        json.endObject()
        return mode
    }

    private fun readTopCandidate(json: JsonReader): String {
        if (json.peek() != JsonToken.BEGIN_OBJECT) {
            json.skipValue()
            return "unknown"
        }
        var mode = "unknown"
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "type" -> if (json.peek() == JsonToken.STRING) mode = json.nextString()
                else json.skipValue()
                else -> runCatching { json.skipValue() }
            }
        }
        json.endObject()
        return mode
    }

    /** Legacy Takeout `timelineObjects[].activitySegment` with E7 coordinates. */
    private fun readLegacyArray(
        json: JsonReader,
        cutoffMs: Long,
        out: MutableList<TrackDraft>,
    ) {
        json.beginArray()
        while (json.hasNext()) {
            if (json.peek() != JsonToken.BEGIN_OBJECT) {
                json.skipValue()
                continue
            }
            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "activitySegment" -> readLegacyActivity(json, cutoffMs, out)
                    else -> runCatching { json.skipValue() }
                }
            }
            json.endObject()
        }
        json.endArray()
    }

    private fun readLegacyActivity(
        json: JsonReader,
        cutoffMs: Long,
        out: MutableList<TrackDraft>,
    ) {
        if (json.peek() != JsonToken.BEGIN_OBJECT) {
            json.skipValue()
            return
        }
        var startMs = 0L
        var endMs = 0L
        var mode = "unknown"
        val points = ArrayList<TrackPoint>()
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "activityType" -> if (json.peek() == JsonToken.STRING) mode = json.nextString()
                else json.skipValue()
                "duration" -> {
                    if (json.peek() == JsonToken.BEGIN_OBJECT) {
                        json.beginObject()
                        while (json.hasNext()) {
                            when (json.nextName()) {
                                "startTimestamp" ->
                                    startMs = TrackGeometry.parseIsoMs(json.nextString())
                                "endTimestamp" ->
                                    endMs = TrackGeometry.parseIsoMs(json.nextString())
                                else -> json.skipValue()
                            }
                        }
                        json.endObject()
                    } else json.skipValue()
                }
                "simplifiedRawPath" -> readLegacyPoints(json, startMs, endMs, cutoffMs, points)
                "waypointPath" -> readLegacyWaypoints(json, startMs, endMs, cutoffMs, points)
                else -> runCatching { json.skipValue() }
            }
        }
        json.endObject()
        val filtered = points.filter { it.timeMs >= cutoffMs }
        if (filtered.size >= 2) {
            out += TrackDraft(filtered, mode, filtered.first().timeMs, filtered.last().timeMs)
        }
    }

    private fun readLegacyPoints(
        json: JsonReader,
        startMs: Long,
        endMs: Long,
        cutoffMs: Long,
        out: MutableList<TrackPoint>,
    ) {
        if (json.peek() != JsonToken.BEGIN_OBJECT) {
            json.skipValue()
            return
        }
        var raw = emptyList<TrackPoint>()
        json.beginObject()
        while (json.hasNext()) {
            if (json.nextName() == "points") raw = readE7Points(json)
            else json.skipValue()
        }
        json.endObject()
        out += interpolateTimes(raw, startMs, endMs, cutoffMs)
    }

    private fun readLegacyWaypoints(
        json: JsonReader,
        startMs: Long,
        endMs: Long,
        cutoffMs: Long,
        out: MutableList<TrackPoint>,
    ) {
        if (json.peek() != JsonToken.BEGIN_OBJECT) {
            json.skipValue()
            return
        }
        var raw = emptyList<TrackPoint>()
        json.beginObject()
        while (json.hasNext()) {
            if (json.nextName() == "waypoints") raw = readE7Points(json)
            else json.skipValue()
        }
        json.endObject()
        out += interpolateTimes(raw, startMs, endMs, cutoffMs)
    }

    /** Reads both `{latE7,lngE7,timestamp}` and `{latitudeE7,longitudeE7,timestampMs}`. */
    private fun readE7Points(json: JsonReader): List<TrackPoint> {
        if (json.peek() != JsonToken.BEGIN_ARRAY) {
            json.skipValue()
            return emptyList()
        }
        val out = ArrayList<TrackPoint>()
        json.beginArray()
        while (json.hasNext()) {
            if (json.peek() != JsonToken.BEGIN_OBJECT) {
                json.skipValue()
                continue
            }
            var latE7 = 0L
            var lngE7 = 0L
            var timeMs = 0L
            var accuracy = 0f
            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "latE7", "latitudeE7" -> latE7 = readLong(json)
                    "lngE7", "longitudeE7" -> lngE7 = readLong(json)
                    "timestamp" -> if (json.peek() == JsonToken.STRING) {
                        timeMs = TrackGeometry.parseIsoMs(json.nextString())
                    } else json.skipValue()
                    "timestampMs" -> timeMs = readLong(json)
                    "accuracyMeters", "accuracy" -> accuracy = readDouble(json).toFloat()
                    else -> json.skipValue()
                }
            }
            json.endObject()
            if (latE7 != 0L || lngE7 != 0L) {
                out += TrackPoint(latE7 / 1e7, lngE7 / 1e7, timeMs, accuracy)
            }
        }
        json.endArray()
        return out
    }

    private fun readLong(json: JsonReader): Long =
        if (json.peek() == JsonToken.NUMBER) json.nextLong()
        else 0L.also { json.skipValue() }

    private fun readDouble(json: JsonReader): Double =
        if (json.peek() == JsonToken.NUMBER) json.nextDouble()
        else 0.0.also { json.skipValue() }

    private fun interpolateTimes(
        raw: List<TrackPoint>, startMs: Long, endMs: Long, cutoffMs: Long,
    ): List<TrackPoint> {
        if (raw.isEmpty()) return emptyList()
        val known = raw.any { it.timeMs > 0L }
        if (known || startMs <= 0L || endMs <= startMs) return raw.filter { it.timeMs >= cutoffMs }
        val step = (endMs - startMs) / (raw.size - 1).coerceAtLeast(1)
        return raw.mapIndexed { i, p -> p.copy(timeMs = startMs + i * step) }
            .filter { it.timeMs >= cutoffMs }
    }

    /** Tags path-only segments using the activity whose interval contains them. */
    private fun modeLabel(
        drafts: List<TrackDraft>,
        activities: List<ActivityRange>,
    ): List<TrackDraft> {
        if (activities.isEmpty()) return drafts
        return drafts.map { d ->
            if (d.mode != "unknown") d
            else {
                val mid = (d.startedAt + d.endedAt) / 2
                val hit = activities.firstOrNull { mid in it.startMs..it.endMs }
                if (hit != null) d.copy(mode = hit.mode) else d
            }
        }
    }
}

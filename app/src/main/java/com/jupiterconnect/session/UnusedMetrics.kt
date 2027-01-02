package com.jupiterconnect.session

import com.jupiterconnect.protocol.Telemetry

/**
 * Passive per-ride capture of the cluster fields that were decoded but never
 * used by the app (the `0x10` average-speed/backlight bytes, most of `0x11`
 * service, most of `0x18` engine and `0x19` ota/issCount).
 *
 * Purpose is calibration through the frame log: every disconnect writes one
 * `METRICS ...` line (see [UnusedMetricsAccumulator.logLine]) with first /
 * last / min / max of each field for that ride. Fields that turn out to carry
 * real, recognisable values on the rider's bike then get a UI use gated on
 * those values; fields that stay at zero are simply dead on this cluster and
 * cost one log line. Nothing here sends anything to the dash.
 *
 * Unit-safe uses already wired from the persisted deltas: ISS stops (count
 * delta paired with the existing per-ride ISS duration) and the cluster's
 * trip average speed. The `0x18` deltas (injection volume / engine run /
 * distance travelled) and injection-time max are persisted raw so their
 * scale can be calibrated against a fuel fill / known ride once the log
 * shows they move; no litres/km figure is derived from them yet.
 */
object UnusedMetrics {

    /** Delta of a cumulative counter; 0 when the counter reset mid-ride. */
    fun counterDelta(first: Int, last: Int): Int =
        if (last >= first) last - first else 0

    /**
     * Average ISS stop length in seconds from a ride's ISS duration delta
     * (seconds) and ISS stop count. 0 when either side is missing — a stop
     * count without a duration (or vice versa) says nothing about length.
     */
    fun issStopSeconds(issDurationSec: Long, issStops: Int): Int =
        if (issStops > 0 && issDurationSec > 0) {
            (issDurationSec / issStops).toInt()
        } else {
            0
        }
}

/** First/last/min/max of one raw integer field over a ride. */
class MetricProbe {
    var seen: Boolean = false
        private set
    var first: Int = 0
        private set
    var last: Int = 0
        private set
    var min: Int = 0
        private set
    var max: Int = 0
        private set

    fun observe(value: Int) {
        if (!seen) {
            seen = true
            first = value
            min = value
            max = value
        }
        last = value
        if (value < min) min = value
        if (value > max) max = value
    }

    /**
     * Lifetime cumulative counter (issCount): the merged snapshot still holds
     * 0 until the first ECONOMY frame arrives, so a leading zero must not
     * become the baseline - that would turn the whole lifetime count into
     * one ride's delta. Zeros are skipped until a real reading is seen.
     */
    fun observeCounter(value: Int) {
        if (value == 0 && !seen) return
        observe(value)
    }

    fun reset() {
        seen = false
        first = 0
        last = 0
        min = 0
        max = 0
    }

    val delta: Int get() = if (seen) UnusedMetrics.counterDelta(first, last) else 0
}

/** Immutable end-of-ride snapshot of the previously unused fields. */
data class UnusedMetricSummary(
    /** Latest non-zero cluster trip average speed (0x10 byte 7). */
    val avgSpeedKmh: Int = 0,
    val backlightFirst: Int = 0,
    val backlightLast: Int = 0,
    val vehicleState: Int = 0,
    val softwareVersion: Int = 0,
    val vehicleModel: Int = 0,
    val isgBlinkMax: Int = 0,
    val connectorStatus: Int = 0,
    val clusterTheme: Int = 0,
    val injTimeMin: Int = 0,
    val injTimeMax: Int = 0,
    val manifoldMin: Int = 0,
    val manifoldMax: Int = 0,
    val baroRawMin: Int = 0,
    val baroRawMax: Int = 0,
    val baroMin: Int = 0,
    val baroMax: Int = 0,
    val engineRunFirst: Int = 0,
    val engineRunLast: Int = 0,
    val engineRunDelta: Int = 0,
    val distTravFirst: Int = 0,
    val distTravLast: Int = 0,
    val distTravDelta: Int = 0,
    val injVolFirst: Int = 0,
    val injVolLast: Int = 0,
    val injVolDelta: Int = 0,
    val otaMax: Int = 0,
    val issCountFirst: Int = 0,
    val issCountLast: Int = 0,
    /** ISS stops this ride: issCount counter delta (0 on counter reset). */
    val issStops: Int = 0,
)

/**
 * Accumulates the unused fields from merged telemetry snapshots during one
 * ride (or one connect). Cheap integer probes only; safe to call per frame.
 */
class UnusedMetricsAccumulator {
    val backlight = MetricProbe()
    val vehicleState = MetricProbe()
    val softwareVersion = MetricProbe()
    val vehicleModel = MetricProbe()
    val isgBlink = MetricProbe()
    val connector = MetricProbe()
    val clusterTheme = MetricProbe()
    val injTime = MetricProbe()
    val manifold = MetricProbe()
    val baroRaw = MetricProbe()
    val baro = MetricProbe()
    val engineRun = MetricProbe()
    val distTrav = MetricProbe()
    val injVol = MetricProbe()
    val ota = MetricProbe()
    val issCount = MetricProbe()

    /** Latest non-zero average speed; 0 frames never overwrite a real value. */
    var avgSpeedKmh: Int = 0
        private set

    fun reset() {
        listOf(
            backlight, vehicleState, softwareVersion, vehicleModel, isgBlink,
            connector, clusterTheme, injTime, manifold, baroRaw, baro,
            engineRun, distTrav, injVol, ota, issCount,
        ).forEach { it.reset() }
        avgSpeedKmh = 0
    }

    fun observe(t: Telemetry) {
        if (t.averageSpeedKmh > 0) avgSpeedKmh = t.averageSpeedKmh
        backlight.observe(t.backlightMode)
        vehicleState.observe(t.vehicleState)
        softwareVersion.observe(t.softwareVersion)
        vehicleModel.observe(t.vehicleModel)
        isgBlink.observe(t.isgBlinkCode)
        connector.observe(t.connectorStatus)
        clusterTheme.observe(t.clusterTheme)
        injTime.observe(t.fuelInjectionTime)
        manifold.observe(t.manifoldPressure)
        baroRaw.observe(t.barometricPressureRaw)
        baro.observe(t.barometricPressure)
        engineRun.observe(t.engineRunTime)
        distTrav.observe(t.distanceTravelledKm)
        injVol.observe(t.fuelInjectionVolume)
        ota.observe(t.otaStatus)
        // Lifetime counter: skip the pre-first-0x19 zero (see observeCounter).
        issCount.observeCounter(t.issCount)
    }

    fun snapshot(): UnusedMetricSummary = UnusedMetricSummary(
        avgSpeedKmh = avgSpeedKmh,
        backlightFirst = backlight.first,
        backlightLast = backlight.last,
        vehicleState = vehicleState.last,
        softwareVersion = softwareVersion.last,
        vehicleModel = vehicleModel.last,
        isgBlinkMax = isgBlink.max,
        connectorStatus = connector.last,
        clusterTheme = clusterTheme.last,
        injTimeMin = injTime.min,
        injTimeMax = injTime.max,
        manifoldMin = manifold.min,
        manifoldMax = manifold.max,
        baroRawMin = baroRaw.min,
        baroRawMax = baroRaw.max,
        baroMin = baro.min,
        baroMax = baro.max,
        engineRunFirst = engineRun.first,
        engineRunLast = engineRun.last,
        engineRunDelta = engineRun.delta,
        distTravFirst = distTrav.first,
        distTravLast = distTrav.last,
        distTravDelta = distTrav.delta,
        injVolFirst = injVol.first,
        injVolLast = injVol.last,
        injVolDelta = injVol.delta,
        otaMax = ota.max,
        issCountFirst = issCount.first,
        issCountLast = issCount.last,
        issStops = issCount.delta,
    )

    /**
     * One-line summary for the frame log (`FrameLog.note`), written at
     * disconnect. Sharing the log (More → Settings → Frame log) is how the
     * raw units get calibrated against a known ride/fill.
     */
    fun logLine(): String {
        val s = snapshot()
        return "METRICS avgSpd=${s.avgSpeedKmh} " +
            "backlight=${s.backlightFirst}..${s.backlightLast} " +
            "vehState=${s.vehicleState} sw=${s.softwareVersion} model=${s.vehicleModel} " +
            "isg=${s.isgBlinkMax} conn=${s.connectorStatus} theme=${s.clusterTheme} " +
            "injT=${s.injTimeMin}..${s.injTimeMax} " +
            "injV=${s.injVolFirst}..${s.injVolLast}(d${s.injVolDelta}) " +
            "engRun=${s.engineRunFirst}..${s.engineRunLast}(d${s.engineRunDelta}) " +
            "distTrav=${s.distTravFirst}..${s.distTravLast}(d${s.distTravDelta}) " +
            "manifold=${s.manifoldMin}..${s.manifoldMax} " +
            "baroRaw=${s.baroRawMin}..${s.baroRawMax} baro=${s.baroMin}..${s.baroMax} " +
            "ota=${s.otaMax} issCnt=${s.issCountFirst}..${s.issCountLast}(stops${s.issStops})"
    }
}

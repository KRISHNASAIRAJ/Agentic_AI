package com.jupiterconnect

import com.jupiterconnect.session.Junction
import com.jupiterconnect.session.JunctionClusterer
import com.jupiterconnect.session.Phase
import com.jupiterconnect.session.PhaseEstimator
import com.jupiterconnect.session.SampleSource
import com.jupiterconnect.session.Side
import com.jupiterconnect.session.SideRecording
import com.jupiterconnect.session.SignalColor
import com.jupiterconnect.session.SignalFix
import com.jupiterconnect.session.SignalRepository
import com.jupiterconnect.session.SignalSample
import com.jupiterconnect.session.StopEvent
import com.jupiterconnect.session.StopTracker
import com.jupiterconnect.session.TimingSample
import com.jupiterconnect.session.distanceM
import com.jupiterconnect.session.PhaseModel
import com.jupiterconnect.session.cycleOrder
import com.jupiterconnect.session.nextSideInCycle
import com.jupiterconnect.session.predictForSide
import com.jupiterconnect.session.reconciledModels
import com.jupiterconnect.session.removeFirstSample
import com.jupiterconnect.session.shortPlaceLabel
import com.jupiterconnect.session.towardsPlaceLabel
import com.jupiterconnect.session.recorderTap
import com.jupiterconnect.session.seededSamplesFor
import com.jupiterconnect.session.estimateWithSeedFallback
import com.jupiterconnect.session.signalSampleKey
import com.jupiterconnect.session.withoutClearedSamples
import com.jupiterconnect.session.isWeekendDay
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalLearningTest {

    private fun fix(speed: Float, bearing: Float, atMs: Long) =
        SignalFix(17.4140, 78.3330, speed, bearing, atMs)

    @Test
    fun stop_tracker_emits_one_stop_with_wait_and_side() {
        val tracker = StopTracker()
        assertNull(tracker.feed(fix(8f, 90f, 0L)))
        assertNull(tracker.feed(fix(0.5f, 0f, 1_000L)))
        assertNull(tracker.feed(fix(0.3f, 0f, 11_000L)))
        val stop = tracker.feed(fix(6f, 90f, 12_000L))
        assertNotNull(stop)
        assertEquals(11_000L, stop!!.waitMs)
        assertEquals(Side.EAST, stop.side)
    }

    @Test
    fun stop_tracker_ignores_short_stops() {
        val tracker = StopTracker()
        tracker.feed(fix(8f, 0f, 0L))
        tracker.feed(fix(0f, 0f, 1_000L))
        assertNull(tracker.feed(fix(6f, 0f, 3_000L)))
    }

    @Test
    fun stop_tracker_needs_movement_before_a_stop() {
        // Ignition on at home: stopped first, then rides off - not a signal.
        val tracker = StopTracker()
        tracker.feed(fix(0f, 0f, 0L))
        assertNull(tracker.feed(fix(6f, 0f, 30_000L)))
        // A real stop after riding does count.
        tracker.feed(fix(0f, 0f, 40_000L))
        val stop = tracker.feed(fix(6f, 0f, 70_000L))
        assertNotNull(stop)
    }

    @Test
    fun stop_tracker_discards_a_park() {
        val tracker = StopTracker()
        tracker.feed(fix(8f, 0f, 0L))
        tracker.feed(fix(0f, 0f, 10_000L))
        // Ignition stayed on for an hour, then moved: not a signal wait.
        assertNull(tracker.feed(fix(6f, 0f, 3_610_000L)))
    }

    @Test
    fun side_arrows_follow_heading() {
        assertEquals(Side.NORTH, Side.of(0f))
        assertEquals(Side.EAST, Side.of(90f))
        assertEquals(Side.SOUTH, Side.of(180f))
        assertEquals(Side.WEST, Side.of(270f))
        assertEquals(Side.NORTH, Side.of(359f))
        assertEquals(Side.NORTH, Side.of(-10f))
    }

    @Test
    fun distance_is_in_metres() {
        val d = distanceM(17.4140, 78.3330, 17.4240, 78.3330)
        assertTrue("expected ~1.1 km, got $d", d in 1_050.0..1_170.0)
    }

    /** GT Reddy-like cycle: 25 s green, 3 s amber, 32 s red, offset 10 s. */
    private fun syntheticSamples(): List<TimingSample> {
        val offset = 10_000L
        val cycle = 60_000L
        val jitter = longArrayOf(0, 1_000, -2_000, 2_000, -1_000, 1_000)
        val starts = jitter.indices.map { offset + it * cycle + jitter[it] }
        return starts.map { TimingSample(it, TimingSample.Kind.GREEN_START) } +
            starts.map { TimingSample(it + 25_000L, TimingSample.Kind.AMBER_START) } +
            // 12 s into red, waited the remaining 20 s until the next green.
            starts.map { TimingSample(it + 40_000L, TimingSample.Kind.RED_WAIT, waitMs = 20_000L) }
    }

    @Test
    fun estimator_recovers_cycle_green_and_offset() {
        val model = PhaseEstimator.estimate(syntheticSamples())
        assertNotNull(model)
        assertEquals(60, model!!.cycleSec)
        assertEquals(25, model.greenSec)
        assertEquals(3, model.amberSec)
        assertEquals(32, model.redSec)
        assertEquals(10, model.greenStartSec)
        assertTrue(model.confidence > 0.5f)
    }

    @Test
    fun prediction_counts_down_green_amber_red() {
        val model = PhaseEstimator.estimate(syntheticSamples())!!
        val green = model.predict(15_000L) // 5 s into green
        assertEquals(Phase.GREEN, green.phase)
        assertEquals(20, green.secondsLeft)
        val amber = model.predict(36_000L) // 1 s into amber
        assertEquals(Phase.AMBER, amber.phase)
        assertEquals(2, amber.secondsLeft)
        val red = model.predict(50_000L) // 10 s into red
        assertEquals(Phase.RED, red.phase)
        assertEquals(20, red.secondsLeft)
    }

    @Test
    fun estimator_needs_enough_anchors() {
        val few = listOf(
            TimingSample(0L, TimingSample.Kind.GREEN_START),
            TimingSample(60_000L, TimingSample.Kind.GREEN_START),
        )
        assertNull(PhaseEstimator.estimate(few))
    }

    @Test
    fun cluster_needs_repeats_across_time_before_promoting() {
        fun stop(at: Long) = StopEvent(17.4140, 78.3330, Side.NORTH, at, at + 30_000L)
        var list = JunctionClusterer.add(emptyList(), stop(0L))
        assertEquals(1, list.size)
        assertTrue(!list[0].promote())
        // A creep 60 s later is the same visit - still one stop.
        list = JunctionClusterer.add(list, stop(60_000L))
        assertEquals(1, list[0].stops)
        assertTrue(!list[0].promote())
        list = JunctionClusterer.add(list, stop(2 * 3_600_000L))
        assertEquals(2, list[0].stops)
        assertTrue(!list[0].promote())
        list = JunctionClusterer.add(list, stop(5 * 3_600_000L))
        assertEquals(3, list[0].stops)
        assertTrue(list[0].promote())
    }

    @Test
    fun cluster_separates_distant_stops() {
        fun stop(lat: Double, at: Long) = StopEvent(lat, 78.3330, Side.NORTH, at, at + 30_000L)
        var list = JunctionClusterer.add(emptyList(), stop(17.4140, 0L))
        list = JunctionClusterer.add(list, stop(17.5000, 60_000L))
        assertEquals(2, list.size)
    }

    @Test
    fun estimator_learns_cycle_from_one_recorded_rotation() {
        // One GREEN -> AMBER -> RED pass: 25 s green, 3 s amber, 32 s red.
        val onePass = listOf(
            TimingSample(10_000L, TimingSample.Kind.GREEN_DURATION, durationMs = 25_000L),
            TimingSample(35_000L, TimingSample.Kind.AMBER_START),
            TimingSample(38_000L, TimingSample.Kind.RED_DURATION, durationMs = 32_000L),
        )
        val model = PhaseEstimator.estimate(onePass)
        assertNotNull(model)
        assertEquals(60, model!!.cycleSec)
        assertEquals(25, model.greenSec)
        assertEquals(3, model.amberSec)
        assertEquals(32, model.redSec)
        assertEquals(10, model.greenStartSec)
        assertTrue(model.confidence < 0.5f)
        val soon = model.predict(15_000L)
        assertEquals(Phase.GREEN, soon.phase)
        assertEquals(20, soon.secondsLeft)
    }

    @Test
    fun estimator_rejects_a_broken_rotation_chain() {
        // Amber tap lands long after the green segment ended: not one pass.
        val broken = listOf(
            TimingSample(10_000L, TimingSample.Kind.GREEN_DURATION, durationMs = 25_000L),
            TimingSample(50_000L, TimingSample.Kind.AMBER_START),
            TimingSample(53_000L, TimingSample.Kind.RED_DURATION, durationMs = 32_000L),
        )
        assertNull(PhaseEstimator.estimate(broken))
    }

    @Test
    fun remove_first_sample_drops_only_the_matched_row() {
        val bad = SignalSample("j1", Side.EAST, SignalColor.RED, 1_000L,
            SampleSource.AUTO_STOP, waitMs = 11_000L)
        val good = bad.copy(atMs = 61_000L, waitMs = 55_000L)
        assertEquals(listOf(good), removeFirstSample(listOf(bad, good), bad))
    }

    @Test
    fun remove_first_sample_keeps_duplicates_and_absent_rows() {
        val dup = SignalSample("j1", Side.NORTH, SignalColor.GREEN, 5_000L,
            SampleSource.MANUAL_TAP)
        assertEquals(1, removeFirstSample(listOf(dup, dup), dup).size)
        val absent = dup.copy(atMs = 9_000L)
        assertEquals(listOf(dup), removeFirstSample(listOf(dup), absent))
    }

    @Test
    fun gt_reddy_approaches_are_named_by_destination() {
        // ISB Road axis (NORTH/SOUTH headings) is the main road; the cross
        // road (EAST/WEST headings) is the small one.
        assertEquals("Towards Gachibowli",
            towardsPlaceLabel("17.4140,78.3330", Side.NORTH))
        assertEquals("Towards Kokapet",
            towardsPlaceLabel("17.4140,78.3330", Side.SOUTH))
        assertEquals("Towards Medicover Hospital",
            towardsPlaceLabel("17.4140,78.3330", Side.EAST))
        assertEquals("Towards Prism Road",
            towardsPlaceLabel("17.4140,78.3330", Side.WEST))
        // Every other junction keeps the generic compass wording.
        assertNull(towardsPlaceLabel("17.4270,78.3340", Side.NORTH))
    }

    @Test
    fun tngos_approaches_named_by_destination() {
        // Arms west/east/north. Heading west the rider continues from
        // Wipro Circle towards Tellapur on Wipro Circle Road; heading
        // east, back towards Wipro Circle. The north arm is My Home
        // Vihanga Road (TNGOS Colony is the locality, not a road), so
        // heading south the rider comes FROM My Home Vihanga Road.
        assertEquals("Towards Tellapur",
            towardsPlaceLabel("17.4270,78.3340", Side.WEST))
        assertEquals("Towards Wipro Circle",
            towardsPlaceLabel("17.4270,78.3340", Side.EAST))
        assertEquals("From My Home Vihanga Road",
            towardsPlaceLabel("17.4270,78.3340", Side.SOUTH))
        // No northbound approach exists (there is no south arm).
        assertNull(towardsPlaceLabel("17.4270,78.3340", Side.NORTH))
        assertEquals("Tellapur", shortPlaceLabel("17.4270,78.3340", Side.WEST))
        assertEquals("My Home Vihanga Rd", shortPlaceLabel("17.4270,78.3340", Side.SOUTH))
    }

    @Test
    fun wipro_and_irdai_approaches_named_by_destination() {
        // Wipro Circle: ISB Road axis follows the GT Reddy dictation;
        // west is Wipro Circle Road towards Tellapur, east Paayilis Road.
        assertEquals("Towards Gachibowli",
            towardsPlaceLabel("17.4256,78.3405", Side.NORTH))
        assertEquals("Towards Kokapet",
            towardsPlaceLabel("17.4256,78.3405", Side.SOUTH))
        assertEquals("Towards Tellapur",
            towardsPlaceLabel("17.4256,78.3405", Side.WEST))
        assertEquals("Towards Paayilis Road",
            towardsPlaceLabel("17.4256,78.3405", Side.EAST))
        // IRDAI Junction: arms west/east/south. West towards Tellapur
        // (via TNGOS), east towards Wipro Circle; heading north the
        // rider comes FROM the south arm (Road No 2 / Nanakramguda).
        // There is no north arm, hence no southbound approach.
        assertEquals("Towards Tellapur",
            towardsPlaceLabel("17.4268,78.3357", Side.WEST))
        assertEquals("Towards Wipro Circle",
            towardsPlaceLabel("17.4268,78.3357", Side.EAST))
        assertEquals("From Nanakramguda",
            towardsPlaceLabel("17.4268,78.3357", Side.NORTH))
        assertNull(towardsPlaceLabel("17.4268,78.3357", Side.SOUTH))
        assertEquals("Wipro Circle", shortPlaceLabel("17.4268,78.3357", Side.EAST))
        assertEquals("Tellapur", shortPlaceLabel("17.4256,78.3405", Side.WEST))
        assertEquals("Nanakramguda", shortPlaceLabel("17.4268,78.3357", Side.NORTH))
    }

    private fun phaseModel(greenStartSec: Int, cycleSec: Int = 120) =
        PhaseModel(cycleSec, 27, 3, cycleSec - 30, greenStartSec, 0.8f, 10)

    @Test
    fun cycle_order_follows_the_green_onset_sequence() {
        // Greens fire NORTH -> EAST -> SOUTH -> WEST (clockwise).
        val clockwise = mapOf(
            Side.NORTH to phaseModel(0), Side.EAST to phaseModel(30),
            Side.SOUTH to phaseModel(60), Side.WEST to phaseModel(90),
        )
        assertEquals(
            listOf(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST),
            cycleOrder(clockwise))
        // Same junction wired the other way around the compass.
        val anticlockwise = mapOf(
            Side.NORTH to phaseModel(0), Side.WEST to phaseModel(30),
            Side.SOUTH to phaseModel(60), Side.EAST to phaseModel(90),
        )
        assertEquals(
            listOf(Side.NORTH, Side.WEST, Side.SOUTH, Side.EAST),
            cycleOrder(anticlockwise))
    }

    @Test
    fun cycle_order_puts_unmodelled_sides_last() {
        val partial = mapOf(
            Side.EAST to phaseModel(30), Side.NORTH to phaseModel(0))
        assertEquals(
            listOf(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST),
            cycleOrder(partial))
        assertEquals(Side.values().toList(), cycleOrder(emptyMap()))
    }

    @Test
    fun tngos_cycle_order_is_learned_from_green_onsets() {
        // No hand-fixed rotation: the order follows the green onsets the
        // rider tapped. Taps showing Wipro Circle (eastbound) at 0 s,
        // Vihanga (southbound) at 40 s, Tellapur (westbound) at 80 s learn
        // EAST -> SOUTH -> WEST; the reverse tap sequence learns the
        // reverse order, proving nothing is fixed in code.
        val wiproVihangaTellapur = mapOf(
            Side.EAST to phaseModel(0), Side.SOUTH to phaseModel(40),
            Side.WEST to phaseModel(80))
        assertEquals(
            listOf(Side.EAST, Side.SOUTH, Side.WEST),
            cycleOrder(wiproVihangaTellapur).filter { it != Side.NORTH })
        val reversedTaps = mapOf(
            Side.WEST to phaseModel(0), Side.SOUTH to phaseModel(40),
            Side.EAST to phaseModel(80))
        assertEquals(
            listOf(Side.WEST, Side.SOUTH, Side.EAST),
            cycleOrder(reversedTaps).filter { it != Side.NORTH })
    }

    @Test
    fun weekend_day_type_is_saturday_and_sunday_only() {
        // Weekend-plan pools (e.g. Wipro Circle) split Sat/Sun from Mon-Fri.
        assertTrue(isWeekendDay(Calendar.SATURDAY))
        assertTrue(isWeekendDay(Calendar.SUNDAY))
        assertFalse(isWeekendDay(Calendar.MONDAY))
        assertFalse(isWeekendDay(Calendar.TUESDAY))
        assertFalse(isWeekendDay(Calendar.WEDNESDAY))
        assertFalse(isWeekendDay(Calendar.THURSDAY))
        assertFalse(isWeekendDay(Calendar.FRIDAY))
    }

    @Test
    fun cleared_sample_keys_drop_exactly_those_rows() {
        // Cloud-clear tombstones: a restore keeps every sample except the
        // explicitly cleared keys, and an empty tombstone set changes none.
        val keep = SignalSample(
            "17.4256,78.3405", Side.EAST, SignalColor.GREEN, 1_000L,
            SampleSource.MANUAL_ENTRY, durationMs = 30_000L)
        val clearedRow = SignalSample(
            "17.4256,78.3405", Side.WEST, SignalColor.RED, 2_000L,
            SampleSource.MANUAL_ENTRY, durationMs = 90_000L)
        val otherJunction = SignalSample(
            "17.4270,78.3340", Side.SOUTH, SignalColor.RED, 3_000L,
            SampleSource.AUTO_STOP, waitMs = 45_000L)
        val all = listOf(keep, clearedRow, otherJunction)
        assertEquals(
            listOf(keep, otherJunction),
            withoutClearedSamples(all, setOf(signalSampleKey(clearedRow))))
        assertEquals(all, withoutClearedSamples(all, emptySet()))
    }

    @Test
    fun next_side_in_cycle_is_the_soonest_next_green() {
        val models = mapOf(
            Side.NORTH to phaseModel(0), Side.EAST to phaseModel(30),
            Side.SOUTH to phaseModel(60), Side.WEST to phaseModel(90),
        )
        // t=100 s: NORTH onsets again in 20 s, EAST 50 s, SOUTH 80 s, WEST 110 s.
        assertEquals(Side.NORTH, nextSideInCycle(models, 100_000L))
        // t=10 s: EAST onsets again in 20 s (others later).
        assertEquals(Side.EAST, nextSideInCycle(models, 10_000L))
        assertNull(nextSideInCycle(mapOf(Side.NORTH to phaseModel(0)), 0L))
    }

    @Test
    fun auto_learning_is_off_and_blocks_auto_stops_by_default() {
        // Manual-only learning from now on: no auto stop may create samples
        // or junction candidates while the toggle is OFF (the default).
        assertFalse(SignalRepository.autoLearning.value)
        SignalRepository.recordStop(
            StopEvent(17.4256, 78.3405, Side.NORTH, 0L, 30_000L))
        assertTrue(SignalRepository.candidates.value.isEmpty())
        assertTrue(SignalRepository.samples.value.isEmpty())
    }

    @Test
    fun three_way_junction_has_no_missing_approach() {
        // TNGOS: arms run west/east/north - heading north into it is impossible.
        val tngos = Junction("17.4270,78.3340", "TNGOS", 17.426957, 78.334019,
            seeded = true, createdAtMs = 0L, missingSide = Side.NORTH)
        assertEquals(listOf(Side.EAST, Side.SOUTH, Side.WEST), tngos.sides)
        val fourWay = tngos.copy(missingSide = null)
        assertEquals(Side.values().toList(), fourWay.sides)
    }

    @Test
    fun irdai_junction_has_no_southbound_approach() {
        // IRDAI: arms run west/east/south - heading south into it is
        // impossible (there is no north arm).
        val irdai = Junction("17.4268,78.3357", "IRDAI Junction", 17.426817, 78.335719,
            seeded = true, createdAtMs = 0L, missingSide = Side.SOUTH)
        assertEquals(listOf(Side.NORTH, Side.EAST, Side.WEST), irdai.sides)
    }

    @Test
    fun predict_for_side_never_shows_two_greens() {
        // Raw per-side fits overlap: NORTH green 0-27 s, EAST green 20-47 s.
        val models = mapOf(
            Side.NORTH to phaseModel(0), Side.EAST to phaseModel(20))
        // t=25 s: both raw fits say GREEN; the later onset (EAST) owns it,
        // NORTH reads RED until its next green at 120 s.
        assertEquals(Phase.GREEN, predictForSide(models, Side.EAST, 25_000L)?.phase)
        assertEquals(22, predictForSide(models, Side.EAST, 25_000L)?.secondsLeft)
        assertEquals(Phase.RED, predictForSide(models, Side.NORTH, 25_000L)?.phase)
        assertEquals(95, predictForSide(models, Side.NORTH, 25_000L)?.secondsLeft)
        // t=10 s: only NORTH is green, capped where EAST turns green
        // (amber 3 s before the 20 s onset).
        assertEquals(Phase.GREEN, predictForSide(models, Side.NORTH, 10_000L)?.phase)
        assertEquals(7, predictForSide(models, Side.NORTH, 10_000L)?.secondsLeft)
        // t=18 s: inside that change-over NORTH shows AMBER.
        assertEquals(Phase.AMBER, predictForSide(models, Side.NORTH, 18_000L)?.phase)
        assertEquals(2, predictForSide(models, Side.NORTH, 18_000L)?.secondsLeft)
        // A side with no model stays unknown.
        assertNull(predictForSide(models, Side.WEST, 10_000L))
    }

    @Test
    fun predict_for_side_keeps_co_starting_greens() {
        // Paired approaches starting together are one shared green.
        val models = mapOf(
            Side.NORTH to phaseModel(0), Side.SOUTH to phaseModel(0))
        assertEquals(Phase.GREEN, predictForSide(models, Side.NORTH, 10_000L)?.phase)
        assertEquals(Phase.GREEN, predictForSide(models, Side.SOUTH, 10_000L)?.phase)
    }

    @Test
    fun reconciled_models_tile_the_cycle_without_overlap() {
        // EAST's fitted onset (20 s) crowds NORTH's green window.
        val raw = mapOf(
            Side.NORTH to phaseModel(0), Side.EAST to phaseModel(20),
            Side.SOUTH to phaseModel(60), Side.WEST to phaseModel(90))
        val tiled = reconciledModels(raw, Side.values().toList())
        // Greens run onset-to-onset minus amber; reds fill the cycle.
        assertEquals(17, tiled.getValue(Side.NORTH).greenSec)
        assertEquals(37, tiled.getValue(Side.EAST).greenSec)
        assertEquals(27, tiled.getValue(Side.SOUTH).greenSec)
        assertEquals(27, tiled.getValue(Side.WEST).greenSec)
        tiled.values.forEach { m ->
            assertEquals(120, m.cycleSec)
            assertEquals(120, m.greenSec + m.amberSec + m.redSec)
        }
        // Sweeping the whole cycle, never two sides green or amber at once.
        for (t in 0L until 120_000L step 1_000L) {
            val live = tiled.keys.count { s ->
                val p = predictForSide(tiled, s, t)
                p?.phase == Phase.GREEN || p?.phase == Phase.AMBER
            }
            assertTrue("t=$t live=$live", live <= 1)
        }
    }

    @Test
    fun reconciled_models_leave_partial_and_paired_fits_untouched() {
        // Only 2 of 4 approaches modelled: nothing to tile against.
        val partial = mapOf(
            Side.NORTH to phaseModel(0), Side.EAST to phaseModel(20))
        assertEquals(partial, reconciledModels(partial, Side.values().toList()))
        // Opposite sides sharing an onset (paired green): not a sequence.
        val paired = mapOf(
            Side.NORTH to phaseModel(0), Side.SOUTH to phaseModel(0),
            Side.EAST to phaseModel(60), Side.WEST to phaseModel(60))
        assertEquals(paired, reconciledModels(paired, Side.values().toList()))
    }

    @Test
    fun green_tap_keeps_a_red_side_counting_and_starts_the_rest_red() {
        // EAST is already red: it keeps counting (it IS red). Sides with no
        // recording yet (SOUTH, WEST) start red automatically at the tap,
        // so capturing NORTH also captures their timings from here on.
        val recs = mapOf(Side.EAST to SideRecording(SignalColor.RED, 10_000L))
        val tap = recorderTap(recs, Side.NORTH, SignalColor.GREEN, 40_000L)
        assertTrue(tap.closed.isEmpty())
        assertEquals(SideRecording(SignalColor.RED, 10_000L), tap.recordings[Side.EAST])
        assertEquals(SideRecording(SignalColor.GREEN, 40_000L), tap.recordings[Side.NORTH])
        assertEquals(SideRecording(SignalColor.RED, 40_000L), tap.recordings[Side.SOUTH])
        assertEquals(SideRecording(SignalColor.RED, 40_000L), tap.recordings[Side.WEST])
    }

    @Test
    fun green_tap_turns_a_green_side_amber_then_red() {
        // The 3 s before a green is the previous side's amber change-over:
        // EAST's green closes at tap-3 s, its amber closes at the tap, and
        // its red starts at the tap.
        val recs = mapOf(Side.EAST to SideRecording(SignalColor.GREEN, 10_000L))
        val tap = recorderTap(recs, Side.NORTH, SignalColor.GREEN, 40_000L)
        assertEquals(2, tap.closed.size)
        assertEquals(Side.EAST, tap.closed[0].side)
        assertEquals(SignalColor.GREEN, tap.closed[0].recording.color)
        assertEquals(37_000L, tap.closed[0].endMs)
        assertEquals(Side.EAST, tap.closed[1].side)
        assertEquals(SignalColor.AMBER, tap.closed[1].recording.color)
        assertEquals(37_000L, tap.closed[1].recording.startMs)
        assertEquals(40_000L, tap.closed[1].endMs)
        assertEquals(SideRecording(SignalColor.RED, 40_000L), tap.recordings[Side.EAST])
        assertEquals(SideRecording(SignalColor.GREEN, 40_000L), tap.recordings[Side.NORTH])
    }

    @Test
    fun green_tap_uses_learned_changeover_when_available() {
        // A junction whose recorded amber + clearance is 10 s closes the
        // previous green 10 s before the new green instead of 3 s.
        val recs = mapOf(Side.EAST to SideRecording(SignalColor.GREEN, 10_000L))
        val tap = recorderTap(recs, Side.NORTH, SignalColor.GREEN, 40_000L,
            changeoverMs = 10_000L)
        assertEquals(30_000L, tap.closed[0].endMs)
        assertEquals(SignalColor.AMBER, tap.closed[1].recording.color)
        assertEquals(30_000L, tap.closed[1].recording.startMs)
        assertEquals(40_000L, tap.closed[1].endMs)
    }

    @Test
    fun green_tap_turns_an_amber_side_red() {
        val recs = mapOf(Side.EAST to SideRecording(SignalColor.AMBER, 37_000L))
        val tap = recorderTap(recs, Side.NORTH, SignalColor.GREEN, 40_000L)
        assertEquals(1, tap.closed.size)
        assertEquals(SignalColor.AMBER, tap.closed[0].recording.color)
        assertEquals(40_000L, tap.closed[0].endMs)
        assertEquals(SideRecording(SignalColor.RED, 40_000L), tap.recordings[Side.EAST])
    }

    @Test
    fun green_tap_never_touches_the_missing_side() {
        // 3-way junction: the missing approach must not auto-start red.
        val tap = recorderTap(emptyMap(), Side.NORTH, SignalColor.GREEN, 40_000L,
            missingSide = Side.SOUTH)
        assertEquals(SideRecording(SignalColor.GREEN, 40_000L), tap.recordings[Side.NORTH])
        assertEquals(SideRecording(SignalColor.RED, 40_000L), tap.recordings[Side.EAST])
        assertEquals(SideRecording(SignalColor.RED, 40_000L), tap.recordings[Side.WEST])
        assertTrue(Side.SOUTH !in tap.recordings)
    }

    @Test
    fun non_green_tap_on_other_side_keeps_the_existing_recording() {
        val recs = mapOf(Side.EAST to SideRecording(SignalColor.RED, 10_000L))
        val tap = recorderTap(recs, Side.NORTH, SignalColor.RED, 40_000L)
        assertTrue(tap.closed.isEmpty())
        assertEquals(SideRecording(SignalColor.RED, 10_000L), tap.recordings[Side.EAST])
        assertEquals(SideRecording(SignalColor.RED, 40_000L), tap.recordings[Side.NORTH])
    }

    @Test
    fun repeating_the_showing_colour_changes_nothing() {
        val recs = mapOf(
            Side.EAST to SideRecording(SignalColor.GREEN, 10_000L),
            Side.WEST to SideRecording(SignalColor.RED, 12_000L),
        )
        val tap = recorderTap(recs, Side.EAST, SignalColor.GREEN, 40_000L)
        assertEquals(recs, tap.recordings)
        assertTrue(tap.closed.isEmpty())
    }

    /** One 140 s pass: 28 s green segment (amber inside), 112 s red segment. */
    private fun segPass(atSec: Long): List<TimingSample> = listOf(
        TimingSample(atSec * 1000L, TimingSample.Kind.GREEN_DURATION, durationMs = 28_000L),
        TimingSample((atSec + 28L) * 1000L, TimingSample.Kind.RED_DURATION,
            durationMs = 112_000L),
    )

    @Test
    fun segment_lengths_block_the_half_cycle_alias() {
        // Anchors repeat every 140 s and alias neatly onto 70 s too; the
        // recorded 28 s + 112 s segments rule the shorter period out, and
        // the green estimate comes from the segments (28 - 3 amber), not
        // from splitting the cycle in half.
        val model = PhaseEstimator.estimate(segPass(0L) + segPass(140L) + segPass(280L))
        assertNotNull(model)
        assertEquals(140, model!!.cycleSec)
        assertEquals(25, model.greenSec)
        assertEquals(3, model.amberSec)
        assertEquals(112, model.redSec)
        assertEquals(0, model.greenStartSec)
    }

    @Test
    fun manual_tap_anchors_win_over_auto_waits() {
        // Same passes plus queue-creep stops whose move-off moments are not
        // green onsets. The fit must follow the taps, offset untouched.
        val creep = listOf(
            TimingSample(10_000L, TimingSample.Kind.RED_WAIT, waitMs = 5_000L),
            TimingSample(95_000L, TimingSample.Kind.RED_WAIT, waitMs = 5_000L),
        )
        val model = PhaseEstimator.estimate(segPass(0L) + segPass(140L) + segPass(280L) + creep)
        assertNotNull(model)
        assertEquals(140, model!!.cycleSec)
        assertEquals(0, model.greenStartSec)
    }

    @Test
    fun red_direct_pass_learns_cycle_without_amber_taps() {
        // One GREEN -> RED pass (amber skipped), with the next green tap
        // landing exactly on the red segment's end to validate the pass.
        val samples = segPass(0L) +
            TimingSample(140_000L, TimingSample.Kind.GREEN_DURATION, durationMs = 20_000L)
        val model = PhaseEstimator.estimate(samples)
        assertNotNull(model)
        assertEquals(140, model!!.cycleSec)
        assertEquals(25, model.greenSec)
        assertEquals(112, model.redSec)
        assertEquals(0, model.greenStartSec)
        assertTrue(model.confidence < 0.5f)
    }

    @Test
    fun two_tapped_segments_learn_a_cycle_without_a_next_green() {
        // Manual feeding only now: one recorded pass is exactly two samples
        // (GREEN segment then RED segment, chained) with no following green
        // tap to validate against. Two samples are enough to display.
        val model = PhaseEstimator.estimate(segPass(0L))
        assertNotNull(model)
        assertEquals(140, model!!.cycleSec)
        assertEquals(25, model.greenSec)
        assertEquals(3, model.amberSec)
        assertEquals(112, model.redSec)
        assertEquals(0, model.greenStartSec)
        assertTrue(model.confidence < 0.5f)
    }

    @Test
    fun two_manual_anchors_with_segments_fit_a_cycle() {
        // Two recorded passes: two manual anchors (the red-segment ends)
        // plus segment lengths pinning the cycle - no third anchor needed.
        val model = PhaseEstimator.estimate(segPass(0L) + segPass(140L))
        assertNotNull(model)
        assertEquals(140, model!!.cycleSec)
        assertEquals(25, model.greenSec)
        assertEquals(112, model.redSec)
        assertEquals(0, model.greenStartSec)
    }

    @Test
    fun stray_truncated_anchor_cannot_drag_cycle_off_the_segments() {
        // Three clean passes plus one truncated red segment whose end is a
        // stop time, not a green onset (older builds saved unfinished
        // counts on Stop all). The segment medians pin the cycle at 140 s;
        // the stray anchor must not drag the fit onto another period.
        val stray = TimingSample(400_000L, TimingSample.Kind.RED_DURATION,
            durationMs = 60_000L)
        val giant = TimingSample(500_000L, TimingSample.Kind.GREEN_DURATION,
            durationMs = 360_000L)
        val model = PhaseEstimator.estimate(
            segPass(0L) + segPass(140L) + segPass(280L) + stray + giant)
        assertNotNull(model)
        assertEquals(140, model!!.cycleSec)
        assertEquals(25, model.greenSec)
        assertEquals(112, model.redSec)
        assertEquals(0, model.greenStartSec)
    }

    @Test
    fun scattered_auto_waits_fall_back_to_the_recorded_pass() {
        // Creep stops scatter every auto anchor so no rotation fit is
        // trustworthy, but one clean tapped pass still carries the cycle.
        val creep = listOf(
            TimingSample(0L, TimingSample.Kind.RED_WAIT, waitMs = 30_000L),
            TimingSample(40_000L, TimingSample.Kind.RED_WAIT, waitMs = 20_000L),
            TimingSample(90_000L, TimingSample.Kind.RED_WAIT, waitMs = 10_000L),
            TimingSample(150_000L, TimingSample.Kind.RED_WAIT, waitMs = 25_000L),
        )
        val pass = listOf(
            TimingSample(200_000L, TimingSample.Kind.GREEN_DURATION, durationMs = 23_000L),
            TimingSample(223_000L, TimingSample.Kind.RED_DURATION, durationMs = 110_000L),
            TimingSample(333_000L, TimingSample.Kind.GREEN_DURATION, durationMs = 5_000L),
        )
        val model = PhaseEstimator.estimate(creep + pass)
        assertNotNull(model)
        assertEquals(133, model!!.cycleSec)
        assertEquals(20, model.greenSec)
        assertEquals(110, model.redSec)
    }

    @Test
    fun seeded_samples_reproduce_the_dictated_cycle() {
        // GT Reddy small-road spec (27 s green / 110 s red, 140 s cycle)
        // anchored to a real observed green onset.
        val ref = 1796896644000L
        val seeds = seededSamplesFor("17.4140,78.3330", Side.EAST, 27, 110, ref, ref + 500_000L)
        assertEquals(8, seeds.size)
        assertTrue(seeds.all { it.source == SampleSource.SEEDED })
        val onsets = seeds.filter { it.color == SignalColor.GREEN }.map { it.atMs }
        assertTrue(onsets.all { it <= ref + 500_000L })
        assertTrue(onsets.all { (it - ref) % 140_000L == 0L })
        val model = PhaseEstimator.estimate(seeds.mapNotNull { it.toTiming() })
        assertNotNull(model)
        assertEquals(140, model!!.cycleSec)
        assertEquals(27, model.greenSec)
        assertEquals(3, model.amberSec)
        assertEquals(110, model.redSec)
        assertEquals(((ref / 1000L) % 140L).toInt(), model.greenStartSec)
    }

    @Test
    fun bad_real_recordings_fall_back_to_dictated_seeds() {
        // The rider's own tapped pass exists (so the seeds were dropped
        // from the primary pool) but does not fit yet - bare green starts
        // with no segments. The dictated timings must still produce a
        // model instead of leaving the approach blank on the cluster.
        val ref = 1796896644000L
        val unlearnable = listOf(
            TimingSample(ref, TimingSample.Kind.GREEN_START),
            TimingSample(ref + 140_000L, TimingSample.Kind.GREEN_START))
        assertNull(PhaseEstimator.estimate(unlearnable))
        val seeds = seededSamplesFor("17.4140,78.3330", Side.EAST, 27, 110, ref, ref + 500_000L)
            .mapNotNull { it.toTiming() }
        val model = estimateWithSeedFallback(unlearnable, seeds)
        assertNotNull(model)
        assertEquals(140, model!!.cycleSec)
        assertEquals(27, model.greenSec)
    }

    @Test
    fun working_real_recordings_win_over_seeds() {
        // A fitting real pass always beats the dictated stand-ins, so a
        // re-timed controller is learned from recordings.
        val ref = 1796896644000L
        val real = seededSamplesFor("17.4140,78.3330", Side.SOUTH, 37, 100, ref, ref + 500_000L)
            .map { it.copy(source = SampleSource.MANUAL_TAP) }
            .mapNotNull { it.toTiming() }
        val seeds = seededSamplesFor("17.4140,78.3330", Side.EAST, 27, 110, ref, ref + 500_000L)
            .mapNotNull { it.toTiming() }
        val model = estimateWithSeedFallback(real, seeds)
        assertNotNull(model)
        assertEquals(140, model!!.cycleSec)
        assertEquals(37, model.greenSec)
    }

    @Test
    fun one_pass_learns_long_amber_instead_of_fixed_three_seconds() {
        // 25 s green + 10 s amber/clearance + 65 s red = 100 s cycle.
        val samples = listOf(
            TimingSample(10_000L, TimingSample.Kind.GREEN_DURATION, durationMs = 25_000L),
            TimingSample(35_000L, TimingSample.Kind.AMBER_START),
            TimingSample(45_000L, TimingSample.Kind.RED_DURATION, durationMs = 65_000L),
        )
        val model = PhaseEstimator.estimate(samples)
        assertNotNull(model)
        assertEquals(100, model!!.cycleSec)
        assertEquals(25, model.greenSec)
        assertEquals(10, model.amberSec)
        assertEquals(65, model.redSec)
        // 30 s into the cycle: the real light is amber with 5 s to red,
        // not still green as a hardcoded 3 s amber would predict.
        assertEquals(Phase.AMBER, model.predict(40_000L).phase)
        assertEquals(5, model.predict(40_000L).secondsLeft)
    }

    @Test
    fun multi_pass_fit_learns_long_amber_and_keeps_cycle_aligned() {
        val cycle = 100_000L
        val samples = (0 until 3).flatMap { k ->
            val t = 1_000_000L + k * cycle
            listOf(
                TimingSample(t, TimingSample.Kind.GREEN_DURATION, durationMs = 25_000L),
                TimingSample(t + 25_000L, TimingSample.Kind.AMBER_START),
                TimingSample(t + 35_000L, TimingSample.Kind.RED_DURATION, durationMs = 65_000L),
            )
        }
        val model = PhaseEstimator.estimate(samples)
        assertNotNull(model)
        assertEquals(100, model!!.cycleSec)
        assertEquals(25, model.greenSec)
        assertEquals(10, model.amberSec)
        assertEquals(65, model.redSec)
        assertEquals(Phase.AMBER, model.predict(1_030_000L).phase)
        assertEquals(5, model.predict(1_030_000L).secondsLeft)
        assertEquals(Phase.GREEN, model.predict(1_100_000L).phase)
        assertEquals(25, model.predict(1_100_000L).secondsLeft)
    }
}

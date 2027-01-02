package com.jupiterconnect.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.jupiterconnect.session.Junction
import com.jupiterconnect.session.JunctionCandidate
import com.jupiterconnect.session.Phase
import com.jupiterconnect.session.PhaseModel
import com.jupiterconnect.session.PhasePrediction
import com.jupiterconnect.session.SampleSource
import com.jupiterconnect.session.Side
import com.jupiterconnect.session.SideRecording
import com.jupiterconnect.session.SignalColor
import com.jupiterconnect.session.AMBER_BEFORE_GREEN_MS
import com.jupiterconnect.session.SignalRepository
import com.jupiterconnect.session.SignalSample
import com.jupiterconnect.session.recorderTap
import com.jupiterconnect.session.towardsPlaceLabel
import com.jupiterconnect.session.cycleOrder
import com.jupiterconnect.session.shortPlaceLabel
import com.jupiterconnect.ui.theme.JupiterColors
import com.jupiterconnect.ui.theme.JupiterMetrics
import kotlinx.coroutines.delay
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Everything the SIGNALS card needs, computed once per tick by the caller. */
data class SignalsUi(
    val junction: Junction? = null,
    val distanceM: Float? = null,
    val side: Side? = null,
    val model: PhaseModel? = null,
    val prediction: PhasePrediction? = null,
    val samples: Int = 0,
    val junctionCount: Int = 0,
    val sideCounts: List<Int> = listOf(0, 0, 0, 0),
    val near: Boolean = false,
)

// Traffic-light semantics are the one colour exception to the red-only
// palette: the countdown has to read as a light or it is confusing.
private val SignalGreen = Color(0xFF33C26B)
private val SignalAmber = Color(0xFFFFB020)

private fun phaseColor(phase: Phase): Color = when (phase) {
    Phase.GREEN -> SignalGreen
    Phase.AMBER -> SignalAmber
    Phase.RED -> JupiterColors.Red
}

private fun phaseCaption(phase: Phase): String = when (phase) {
    Phase.RED -> "GREEN IN"
    Phase.GREEN, Phase.AMBER -> "RED IN"
}

@Composable
internal fun SignalsCard(
    ui: SignalsUi,
    onOpen: () -> Unit,
    onList: () -> Unit,
) {
    RedCard(bar = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("SIGNALS")
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(34.dp).clip(CircleShape).background(JupiterColors.RedTint),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Traffic, "Signals",
                    modifier = Modifier.size(17.dp), tint = JupiterColors.Accent)
            }
        }
        Spacer(Modifier.height(10.dp))
        val junction = ui.junction
        if (junction == null) {
            Text("No signals yet", fontSize = 18.sp, fontWeight = FontWeight.Medium,
                color = JupiterColors.OnSurface)
            Spacer(Modifier.height(6.dp))
            Text("Junctions are learned automatically from your rides - just ride with the app.",
                fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Text("${ui.junctionCount} saved", fontSize = 12.sp, color = JupiterColors.Accent)
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Junctions", onList, Modifier.fillMaxWidth())
            return@RedCard
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(junction.name, fontSize = 18.sp, fontWeight = FontWeight.Medium,
                color = JupiterColors.OnSurface, maxLines = 1,
                modifier = Modifier.weight(1f).clickable { onOpen() })
            ui.distanceM?.let {
                Text(if (it < 1000f) "${it.toInt()} m" else "%.1f km".format(Locale.US, it / 1000f),
                    fontSize = 12.sp, color = JupiterColors.Accent)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ui.side?.arrow ?: "\u2022", fontSize = 16.sp, color = JupiterColors.Accent)
            Spacer(Modifier.width(6.dp))
            Text(
                ui.side?.let { towardsPlaceLabel(junction.id, it) } ?: "your approach",
                fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        val model = ui.model
        val prediction = ui.prediction
        when {
            ui.near && model != null && prediction != null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SignalRing(prediction, model, 104)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(phaseCaption(prediction.phase), fontSize = 11.sp,
                            color = JupiterColors.OnSurfaceVariant, letterSpacing = 1.sp)
                        Text("${prediction.secondsLeft} s", fontSize = 30.sp,
                            fontWeight = FontWeight.SemiBold, color = JupiterColors.OnSurface)
                        Text("${model.cycleSec} s cycle",
                            fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    }
                }
            }
            model == null -> {
                Text("Learning\u2026 ${ui.samples} samples", fontSize = 13.sp,
                    color = JupiterColors.OnSurfaceVariant)
            }
        }
        if (model != null) {
            Spacer(Modifier.height(14.dp))
            SignalTimingRow(model)
            Spacer(Modifier.height(8.dp))
            val confidence = (model.confidence * 100).toInt()
            Text(
                "${if (confidence < 50) "Low confidence \u00b7 " else ""}$confidence% \u00b7 ${model.samples} samples",
                fontSize = 12.sp,
                color = JupiterColors.OnSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(JupiterColors.Outline))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Details", onOpen, Modifier.weight(1f))
            SecondaryButton("Junctions", onList, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SignalTimingRow(model: PhaseModel) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SignalTiming(
            "Green", "${model.greenSec}s", SignalGreen, Modifier.weight(1f))
        SignalTiming(
            "Amber", "${model.amberSec}s", SignalAmber, Modifier.weight(1f))
        SignalTiming(
            "Red", "~${model.redSec}s", JupiterColors.Red, Modifier.weight(1f))
    }
}

@Composable
private fun SignalTiming(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(JupiterColors.High.copy(alpha = 0.58f))
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
        )
    }
}

/** 270-degree countdown ring in the phase colour, like the fuel ring. */
@Composable
internal fun SignalRing(prediction: PhasePrediction, model: PhaseModel, sizeDp: Int = 120) {
    val total = when (prediction.phase) {
        Phase.GREEN -> model.greenSec
        Phase.AMBER -> model.amberSec
        Phase.RED -> model.redSec
    }.coerceAtLeast(1)
    val fraction = (prediction.secondsLeft.toFloat() / total).coerceIn(0f, 1f)
    val color = phaseColor(prediction.phase)
    Box(Modifier.size(sizeDp.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(sizeDp.dp)) {
            val stroke = 7.dp.toPx()
            val top = Offset(stroke / 2, stroke / 2)
            val arc = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(JupiterColors.High, 135f, 270f, false, top, arc,
                style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(color, 135f, 270f * fraction, false, top, arc,
                style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${prediction.secondsLeft}", fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                color = JupiterColors.OnSurface)
            Text("sec", fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
        }
    }
}

@Composable
private fun SideChips(counts: List<Int>, selected: Side?, missingSide: Side?,
    order: List<Side>, junctionId: String, onSelect: (Side) -> Unit) {
    val shown = Side.values().filter { it != missingSide }
    if (shown.isEmpty()) return
    // Chips stay in fixed compass slots. The learned cycle order is shown as a
    // small rank inside each chip instead of sliding the chips over each
    // other: the old offset animation pushed narrow chips out of the row and
    // made their two-line place labels clip.
    val rank = order.filter { it in shown }.withIndex()
        .associate { (index, side) -> side to index + 1 }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { side ->
            val selectedNow = side == selected
            Column(
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(JupiterMetrics.Chip))
                    .background(if (selectedNow) JupiterColors.ActiveTab else JupiterColors.High)
                    .border(1.dp,
                        if (selectedNow) JupiterColors.Accent else JupiterColors.Outline,
                        RoundedCornerShape(JupiterMetrics.Chip))
                    .clickable { onSelect(side) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(side.arrow, fontSize = 16.sp,
                        color = if (selectedNow) JupiterColors.Accent else JupiterColors.OnSurface)
                    val r = rank[side]
                    if (r != null) {
                        Spacer(Modifier.width(3.dp))
                        Text("$r", fontSize = 9.sp,
                            color = if (selectedNow) JupiterColors.Accent
                            else JupiterColors.OnSurfaceVariant)
                    }
                }
                // Two reserved label lines keep every chip the same height,
                // so the counts share one baseline even when a place name
                // wraps ("Medicover Hosp."), and the ellipsis stops it from
                // drawing over the next chip.
                Text(shortPlaceLabel(junctionId, side) ?: side.compass,
                    fontSize = 10.sp,
                    minLines = 2, maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                    color = if (selectedNow) JupiterColors.Accent
                    else JupiterColors.OnSurfaceVariant)
                Text("${counts.getOrElse(side.ordinal) { 0 }}", fontSize = 11.sp,
                    color = JupiterColors.OnSurfaceVariant)
            }
        }
    }
}

/** Details view for one junction: live countdown, sides, timings, entries. */
@Composable
internal fun SignalDetailsContent(
    junction: Junction,
    samples: List<SignalSample>,
    side: Side,
    onSide: (Side) -> Unit,
    model: PhaseModel?,
    prediction: PhasePrediction?,
    sideModels: Map<Side, PhaseModel>,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onRecorded: (Side, RecordedSegment) -> Unit,
    autoLearningOn: Boolean,
    onAutoLearning: (Boolean) -> Unit,
    onClearSamples: () -> Unit,
    onDeleteSample: (SignalSample) -> Unit,
    onUndoSampleDelete: (SignalSample) -> Unit,
) {
    var showRename by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf(junction.name) }
    val clipboard = LocalClipboardManager.current
    val counts = Side.values().map { s -> samples.count { it.side == s } }
    // A 3-way junction has no approach for missingSide: never show, diagram
    // or record it, even if the caller opened details on that side.
    val shownSide = if (side == junction.missingSide) junction.sides.first() else side
    var deletedSample by remember(junction.id) { mutableStateOf<SignalSample?>(null) }
    var showAllSamples by remember(junction.id) { mutableStateOf(false) }
    var showClearConfirm by remember(junction.id) { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("\u2190 Back", fontSize = 14.sp, color = JupiterColors.Accent,
            modifier = Modifier.clickable { onBack() })
        Spacer(Modifier.weight(1f))
    }
    Spacer(Modifier.height(10.dp))
    RedCard(bar = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(junction.name, fontSize = 18.sp, fontWeight = FontWeight.Medium,
                    color = JupiterColors.OnSurface)
                Text(junction.coordinates, fontSize = 12.sp,
                    color = JupiterColors.OnSurfaceVariant)
                Text("${samples.size} samples" +
                    (model?.let { " \u00b7 ${it.cycleSec} s cycle" } ?: ""),
                    fontSize = 12.sp, color = JupiterColors.Accent)
            }
            TextButton(onClick = { showRename = true }) { Text("Rename") }
        }
        if (showRename) {
            OutlinedTextField(value = renameText, onValueChange = { renameText = it },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Row {
                TextButton(onClick = {
                    showRename = false
                    if (renameText.isNotBlank()) onRename(renameText.trim())
                }) { Text("Save") }
                TextButton(onClick = { showRename = false }) { Text("Cancel") }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    if (model != null && prediction != null) {
        RedCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SignalRing(prediction, model, 120)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(phaseCaption(prediction.phase), fontSize = 11.sp,
                        color = JupiterColors.OnSurfaceVariant, letterSpacing = 1.sp)
                    Text("${prediction.secondsLeft} s", fontSize = 32.sp,
                        fontWeight = FontWeight.SemiBold, color = JupiterColors.OnSurface)
                    Text("Green ${model.greenSec} s \u00b7 Amber ${model.amberSec} s \u00b7 Red ${model.redSec} s",
                        fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    Text("${(model.confidence * 100).toInt()}% confident",
                        fontSize = 12.sp, color = JupiterColors.Accent)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
    RedCard {
        Label("SIDES OF THE JUNCTION")
        Spacer(Modifier.height(8.dp))
        val order = cycleOrder(sideModels)
        SideChips(counts, shownSide, junction.missingSide, order, junction.id, onSide)
        Spacer(Modifier.height(8.dp))
        JunctionMap(junction, shownSide)
        Spacer(Modifier.height(6.dp))
        junction.missingSide?.let { ms ->
            val from = when (ms) {
                Side.NORTH -> "south"
                Side.SOUTH -> "north"
                Side.EAST -> "west"
                Side.WEST -> "east"
            }
            Spacer(Modifier.height(2.dp))
            Text("3-way junction - there is no approach from the $from.",
                fontSize = 11.sp, color = JupiterColors.Accent)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Auto learning", fontSize = 13.sp, color = JupiterColors.OnSurface)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { onAutoLearning(!autoLearningOn) }) {
                Text(if (autoLearningOn) "ON" else "OFF",
                    color = if (autoLearningOn) JupiterColors.Accent
                    else JupiterColors.OnSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    RedCard {
        SignalRecorder(shownSide, onRecorded, junction.missingSide,
            SignalRepository.learnedChangeoverMs(junction.id))
    }
    Spacer(Modifier.height(10.dp))
    RedCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("RECENT SAMPLES")
            Spacer(Modifier.weight(1f))
            if (samples.isNotEmpty()) {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(exportSamples(samples)))
                }) { Text("Copy all") }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (samples.isEmpty()) {
            Text("Nothing yet. Auto samples need the cluster connected while you " +
                "stop here; or record with the buttons above.",
                fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
        }
        val fmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
        if (samples.isNotEmpty()) {
            Text("Delete removes just that one entry.",
                fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
            Spacer(Modifier.height(4.dp))
        }
        val shown = (if (showAllSamples) samples else samples.takeLast(8)).reversed()
        shown.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(phaseColorOf(s.color)))
                Spacer(Modifier.width(8.dp))
                Text(s.side.arrow, fontSize = 14.sp, color = JupiterColors.OnSurface)
                Spacer(Modifier.width(8.dp))
                Text(fmt.format(Date(s.atMs)), fontSize = 12.sp,
                    color = JupiterColors.OnSurfaceVariant, modifier = Modifier.weight(1f))
                if (s.waitMs > 0) {
                    Text("waited ${s.waitMs / 1000} s", fontSize = 12.sp,
                        color = JupiterColors.OnSurfaceVariant)
                } else if (s.durationMs > 0) {
                    Text("${s.durationMs / 1000} s", fontSize = 12.sp,
                        color = JupiterColors.OnSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
                Text(when (s.source) {
                    SampleSource.AUTO_STOP -> "auto"
                    SampleSource.SEEDED -> "seeded"
                    else -> "manual"
                },
                    fontSize = 11.sp, color = JupiterColors.Accent)
                TextButton(
                    onClick = {
                        deletedSample = s
                        onDeleteSample(s)
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) { Text("Delete", fontSize = 12.sp, color = JupiterColors.Red) }
            }
        }
        if (samples.size > 8) {
            TextButton(onClick = { showAllSamples = !showAllSamples }) {
                Text(if (showAllSamples) "Show less"
                    else "Show all ${samples.size} samples",
                    fontSize = 12.sp, color = JupiterColors.Accent)
            }
        }
        deletedSample?.let { gone ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sample deleted", fontSize = 12.sp,
                    color = JupiterColors.OnSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    deletedSample = null
                    onUndoSampleDelete(gone)
                }) { Text("Undo", fontSize = 12.sp, color = JupiterColors.Accent) }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("Clear samples", { showClearConfirm = true }, Modifier.weight(1f))
        SecondaryButton("Delete junction", onDelete, Modifier.weight(1f))
    }
    Spacer(Modifier.height(10.dp))
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear all samples?") },
            text = {
                Text(
                    "${samples.size} recorded samples for ${junction.name} will be " +
                        "deleted on this phone and in the cloud. This cannot be undone.",
                    fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant)
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    onClearSamples()
                }) { Text("Clear samples", color = JupiterColors.Red) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

private fun phaseColorOf(color: SignalColor): Color = when (color) {
    SignalColor.GREEN -> SignalGreen
    SignalColor.AMBER -> SignalAmber
    SignalColor.RED -> JupiterColors.Red
}

private fun signalName(color: SignalColor): String = when (color) {
    SignalColor.GREEN -> "Green"
    SignalColor.AMBER -> "Amber"
    SignalColor.RED -> "Red"
}

/** One sample per line: time, side, colour, source, wait s, duration s. */
private fun exportSamples(samples: List<SignalSample>): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    return samples.joinToString("\n") { s ->
        listOf(
            fmt.format(Date(s.atMs)), s.side.name, s.color.name, s.source.name,
            s.waitMs / 1000L, s.durationMs / 1000L,
        ).joinToString(",")
    }
}

/** One timed colour segment from the recorder. */
data class RecordedSegment(val color: SignalColor, val startMs: Long, val durationMs: Long)

/**
 * Cycle recorder. Tapping GREEN on any side starts that side green and
 * turns every other side red automatically: a side that was green closes
 * 3 s before the tap with an amber (orange) change-over segment, a side
 * already red keeps counting, and sides not yet recorded start red at the
 * tap - so capturing one side also captures the timings of the rest.
 * Tapping RED/AMBER only affects that side. Tap the colour showing now;
 * tapping another colour on the same side closes its previous segment.
 *
 * "Record one full cycle" guides a single GREEN -> AMBER -> RED -> GREEN
 * rotation on the selected side; those chained segments alone are enough
 * for the estimator to learn that side's cycle without waiting for 3+
 * green anchors on separate passes.
 */
@Composable
private fun SignalRecorder(side: Side, onRecorded: (Side, RecordedSegment) -> Unit,
    missingSide: Side? = null, changeoverMs: Long = AMBER_BEFORE_GREEN_MS) {
    var recs by remember { mutableStateOf<Map<Side, SideRecording>>(emptyMap()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var cycleStep by remember { mutableStateOf<Int?>(null) }
    var cycleSide by remember { mutableStateOf<Side?>(null) }
    var cycleGreenMs by remember { mutableLongStateOf(0L) }
    var cycleAmberMs by remember { mutableLongStateOf(0L) }
    var cycleRedMs by remember { mutableLongStateOf(0L) }
    var cycleResult by remember { mutableStateOf<String?>(null) }
    val recording = recs.isNotEmpty()
    // While manual recording runs (any side counting, or a guided cycle in
    // progress), automatic stop learning pauses so auto samples never mix
    // into this hand-tapped pass. Cleared when the recorder leaves the tree.
    val manualActive = recording || cycleStep != null
    LaunchedEffect(manualActive) {
        SignalRepository.manualRecordingActive = manualActive
    }
    DisposableEffect(Unit) {
        onDispose { SignalRepository.manualRecordingActive = false }
    }
    LaunchedEffect(recording) {
        while (recording) {
            now = System.currentTimeMillis()
            delay(250L)
        }
    }

    fun emit(s: Side, rec: SideRecording, endMs: Long) {
        val segment = RecordedSegment(rec.color, rec.startMs, endMs - rec.startMs)
        if (segment.durationMs >= 1_000L) onRecorded(s, segment)
    }

    fun tap(color: SignalColor) {
        val t = System.currentTimeMillis()
        val step = cycleStep
        if (step != null && side != cycleSide) {
            // A guided pass belongs to the side it started on. GREEN tapped
            // on another direction abandons it (and below stops that side's
            // existing count); other colours there do not disturb it.
            if (color != SignalColor.GREEN) return
            cycleStep = null
            cycleSide = null
        } else if (step != null) {
            val expected = listOf(
                SignalColor.GREEN, SignalColor.AMBER, SignalColor.RED, SignalColor.GREEN,
            )[step]
            if (color != expected) return
            when (step) {
                0 -> cycleGreenMs = t
                1 -> cycleAmberMs = t
                2 -> cycleRedMs = t
                3 -> {
                    val green = (cycleAmberMs - cycleGreenMs) / 1000L
                    val amber = (cycleRedMs - cycleAmberMs) / 1000L
                    val red = (t - cycleRedMs) / 1000L
                    cycleResult = if (green in 5L..150L && amber in 2L..10L &&
                        red in 5L..180L && green + amber + red in 20L..240L
                    ) {
                        "Cycle ${green + amber + red} s \u00b7 Green $green \u00b7 " +
                            "Amber $amber \u00b7 Red $red - learning from it"
                    } else {
                        "That pass did not form one clean cycle - try again"
                    }
                    cycleStep = null
                    cycleSide = null
                }
            }
            if (step < 3) cycleStep = step + 1
        }
        // recorderTap closes this side's previous segment; for GREEN it also
        // turns every other side red (3 s before the tap is the previous
        // green side's amber change-over), saved via emit.
        val result = recorderTap(recs, side, color, t, missingSide, changeoverMs)
        result.closed.forEach { emit(it.side, it.recording, it.endMs) }
        recs = result.recordings
    }

    fun stopAll() {
        cycleStep = null
        cycleSide = null
        // Unfinished counts are discarded, not saved: a segment cut short by
        // stopping mid-phase has neither a true duration nor a true end
        // edge, and saving it poisons the estimator's anchors and medians.
        // Segments already closed by taps are saved and stay saved.
        recs = emptyMap()
    }

    val active = recs[side]
    val stepNow = cycleStep
    val cyclePrompts = listOf(
        "Tap GREEN when it turns green to start the cycle.",
        "Now tap AMBER when green ends.",
        "Now tap RED when amber ends.",
        "Tap GREEN when it comes back green to finish the cycle.",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("RECORD CYCLE")
        Spacer(Modifier.weight(1f))
        active?.let {
            Text("${side.arrow} ${(now - it.startMs) / 1000}s", fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold, color = JupiterColors.OnSurface)
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        when {
            stepNow != null -> cyclePrompts[stepNow]
            !recording -> "Tap the colour showing now. Green turns every other side red automatically."
            else -> "Tap when the light changes. Green elsewhere turns the rest red (3 s before is amber)."
        },
        fontSize = 12.sp,
        color = if (stepNow != null) JupiterColors.Accent
        else JupiterColors.OnSurfaceVariant,
    )
    if (stepNow == null) {
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Record one full cycle", {
            cycleResult = null
            cycleSide = side
            cycleStep = 0
            // Start the guided pass clean: drop any unfinished free-form
            // counts (closed segments are already saved) so no stale
            // giant green segment is closed by the guided taps.
            recs = emptyMap()
        }, Modifier.fillMaxWidth())
    }
    if (stepNow != null) {
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Cancel cycle", {
            cycleStep = null
            cycleSide = null
        }, Modifier.fillMaxWidth())
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(SignalColor.RED, SignalColor.AMBER, SignalColor.GREEN).forEach { color ->
            val isActive = active?.color == color
            Box(Modifier.weight(1f).height(52.dp)
                .clip(RoundedCornerShape(JupiterMetrics.Chip))
                .background(phaseColorOf(color).copy(alpha = if (isActive) 1f else 0.35f))
                .border(if (isActive) 2.dp else 1.dp,
                    if (isActive) Color.White else JupiterColors.Outline,
                    RoundedCornerShape(JupiterMetrics.Chip))
                .clickable { tap(color) },
                contentAlignment = Alignment.Center) {
                Text(signalName(color), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    color = if (isActive) Color.White else JupiterColors.OnSurface)
            }
        }
    }
    cycleResult?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, fontSize = 12.sp, color = JupiterColors.Accent)
    }
    if (recording) {
        Spacer(Modifier.height(8.dp))
        recs.forEach { (s, rec) ->
            Text("${s.arrow} ${signalName(rec.color)} - ${(now - rec.startMs) / 1000}s",
                fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Stop all", ::stopAll, Modifier.fillMaxWidth())
    }
}

/**
 * Real map of the junction (dark-tinted OSM tiles, centred on the junction)
 * with the selected approach drawn over the actual roads: an accent arrow
 * along the arm the rider comes from, pointing at the junction dot. The
 * schematic below is only the preview fallback (no tiles/GPS in previews).
 */
@Composable
private fun JunctionMap(junction: Junction, side: Side) {
    if (LocalInspectionMode.current) {
        ApproachDiagram(junction, side)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(170.dp)
                .clip(RoundedCornerShape(JupiterMetrics.Chip))
                .background(JupiterColors.Low)
                .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Chip)),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    configureOsmdroid(ctx)
                    MapView(ctx).apply {
                        setTileSource(mapTileSource())
                        setMultiTouchControls(false)
                        isClickable = false
                        controller.setZoom(17.0)
                    }
                },
                update = { map ->
                    map.controller.setCenter(GeoPoint(junction.lat, junction.lng))
                },
            )
            // Same dark tint as the parked-spot map.
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
            Canvas(Modifier.fillMaxSize()) {
                val cx = size.width / 2
                val cy = size.height / 2
                val dir = when (side) {
                    Side.NORTH -> Offset(0f, -1f)
                    Side.EAST -> Offset(1f, 0f)
                    Side.SOUTH -> Offset(0f, 1f)
                    Side.WEST -> Offset(-1f, 0f)
                }
                val perp = Offset(-dir.y, dir.x)
                val stub = minOf(cx, cy) - 8.dp.toPx()
                val start = Offset(cx - dir.x * stub, cy - dir.y * stub)
                val tip = Offset(cx - dir.x * 12.dp.toPx(), cy - dir.y * 12.dp.toPx())
                val back = Offset(tip.x - dir.x * 11.dp.toPx(), tip.y - dir.y * 11.dp.toPx())
                val w = 3.5.dp.toPx()
                drawCircle(JupiterColors.Accent, 6.dp.toPx(), Offset(cx, cy))
                drawLine(JupiterColors.Accent, start, tip, w, StrokeCap.Round)
                drawLine(JupiterColors.Accent, tip,
                    Offset(back.x + perp.x * 7.dp.toPx(), back.y + perp.y * 7.dp.toPx()),
                    w, StrokeCap.Round)
                drawLine(JupiterColors.Accent, tip,
                    Offset(back.x - perp.x * 7.dp.toPx(), back.y - perp.y * 7.dp.toPx()),
                    w, StrokeCap.Round)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            towardsPlaceLabel(junction.id, side)
                ?: "You approach ${side.name.lowercase()}bound",
            fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

/**
 * Schematic of the junction (preview fallback): the selected approach enters
 * from the side the rider comes from, with the arrow pointing at the centre.
 */
@Composable
private fun ApproachDiagram(junction: Junction, side: Side) {
    Column(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val cx = size.width / 2
            val cy = size.height / 2
            val road = 14.dp.toPx()
            drawRect(JupiterColors.High, Offset(cx - road / 2, 0f), Size(road, size.height))
            drawRect(JupiterColors.High, Offset(0f, cy - road / 2), Size(size.width, road))
            drawCircle(JupiterColors.Accent, 4.dp.toPx(), Offset(cx, cy))
            val dir = when (side) {
                Side.NORTH -> Offset(0f, -1f)
                Side.EAST -> Offset(1f, 0f)
                Side.SOUTH -> Offset(0f, 1f)
                Side.WEST -> Offset(-1f, 0f)
            }
            val perp = Offset(-dir.y, dir.x)
            val stub = minOf(cx, cy) - 6.dp.toPx()
            val start = Offset(cx - dir.x * stub, cy - dir.y * stub)
            val tip = Offset(cx - dir.x * 10.dp.toPx(), cy - dir.y * 10.dp.toPx())
            val back = Offset(tip.x - dir.x * 11.dp.toPx(), tip.y - dir.y * 11.dp.toPx())
            val w = 3.5.dp.toPx()
            drawLine(JupiterColors.Accent, start, tip, w, StrokeCap.Round)
            drawLine(JupiterColors.Accent, tip,
                Offset(back.x + perp.x * 7.dp.toPx(), back.y + perp.y * 7.dp.toPx()),
                w, StrokeCap.Round)
            drawLine(JupiterColors.Accent, tip,
                Offset(back.x - perp.x * 7.dp.toPx(), back.y - perp.y * 7.dp.toPx()),
                w, StrokeCap.Round)
        }
        Text(
            towardsPlaceLabel(junction.id, side)
                ?: "You approach ${side.name.lowercase()}bound",
            fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

/** All junctions: auto-discovered and seeded, with import/export. */
@Composable
internal fun SignalListContent(
    junctions: List<Junction>,
    sampleCounts: Map<String, Int>,
    candidates: List<JunctionCandidate>,
    lastDeleted: Junction?,
    onRestore: () -> Unit,
    onOpen: (Junction) -> Unit,
    onBack: () -> Unit,
    onImport: (String) -> Int,
) {
    val clipboard = LocalClipboardManager.current
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importResult by remember { mutableStateOf<String?>(null) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("\u2190 Back", fontSize = 14.sp, color = JupiterColors.Accent,
            modifier = Modifier.clickable { onBack() })
        Spacer(Modifier.weight(1f))
    }
    Spacer(Modifier.height(10.dp))
    RedCard(bar = true) {
        Label("JUNCTIONS")
        Spacer(Modifier.height(8.dp))
        if (junctions.isEmpty()) {
            Text("Nothing yet", fontSize = 18.sp, fontWeight = FontWeight.Medium,
                color = JupiterColors.OnSurface)
            Text("Ride past a signal a few times and it appears here by itself.",
                fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant)
        }
        junctions.forEachIndexed { i, j ->
            if (i > 0) {
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(JupiterColors.Outline))
                Spacer(Modifier.height(8.dp))
            }
            Row(Modifier.fillMaxWidth().heightIn(min = JupiterMetrics.MinTouch)
                .clickable { onOpen(j) },
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(j.name, fontSize = 15.sp, color = JupiterColors.OnSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${j.coordinates} · ${sampleCounts[j.id] ?: 0} samples",
                        fontSize = 11.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = JupiterColors.OnSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
                Text("\u203A", fontSize = 18.sp, color = JupiterColors.OnSurfaceVariant)
            }
        }
        if (candidates.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(JupiterColors.Outline))
            Spacer(Modifier.height(8.dp))
            Label("LEARNING")
            Spacer(Modifier.height(4.dp))
            candidates.sortedByDescending { it.lastMs }.take(6).forEach { c ->
                Text("%.4f, %.4f \u00b7 %d stop%s".format(Locale.US, c.lat, c.lng, c.stops,
                    if (c.stops == 1) "" else "s"),
                    fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant,
                    modifier = Modifier.padding(vertical = 2.dp))
            }
            Text("A spot becomes a junction after 3 visits.",
                fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
        }
    }
    lastDeleted?.let {
        Spacer(Modifier.height(10.dp))
        RedCard {
            Text("Deleted: ${it.name}", fontSize = 13.sp, color = JupiterColors.OnSurface)
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Restore", onRestore, Modifier.fillMaxWidth())
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("Import", { showImport = true }, Modifier.weight(1f))
        SecondaryButton("Export", {
            clipboard.setText(AnnotatedString(SignalRepository.exportJunctions()))
        }, Modifier.weight(1f))
    }
    importResult?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, fontSize = 12.sp, color = JupiterColors.Accent)
    }
    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("Add or import junctions") },
            text = {
                Column {
                    Text("Paste Google Maps coordinates, a Maps link, or name, lat, lng - one per line.",
                        fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = importText, onValueChange = { importText = it },
                        modifier = Modifier.fillMaxWidth(), minLines = 4,
                        placeholder = { Text("17.4268, 78.3357", fontSize = 12.sp) })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val added = onImport(importText)
                    importResult = "Added $added junction${if (added == 1) "" else "s"}"
                    importText = ""
                    showImport = false
                }) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showImport = false }) { Text("Cancel") }
            },
        )
    }
}

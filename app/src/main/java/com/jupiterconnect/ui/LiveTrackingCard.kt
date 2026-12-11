package com.jupiterconnect.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.jupiterconnect.nav.LIVE_TRACK_DOTS
import com.jupiterconnect.nav.NavInstruction
import com.jupiterconnect.nav.NavParsing
import com.jupiterconnect.nav.isTrailWorthyPoint
import com.jupiterconnect.nav.liveTrackState
import com.jupiterconnect.ui.theme.JupiterColors
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline

private val LiveCardBg = Color(0xFF0B0B0D)

/**
 * Live-tracking card shown only while a Maps/Mappls navigation instruction
 * is active on the Ride tab: black card with big ETA, arrival clock, dotted
 * progress and a dark minimap centred on the rider. The only motion is the
 * map itself — the glowing line is the trail ridden this trip, growing
 * behind the rider as GPS fixes arrive. Everything shown is derived from
 * the live [NavInstruction] and device GPS; no route ahead is invented.
 */
@Composable
fun LiveTrackingCard(instruction: NavInstruction, modifier: Modifier = Modifier) {
    val inspection = LocalInspectionMode.current
    val location = rememberCurrentLocation()
    val trail = remember { mutableStateListOf<Pair<Double, Double>>() }
    var initialRemaining by remember { mutableIntStateOf(-1) }

    LaunchedEffect(instruction.remainingMeters) {
        if (instruction.remainingMeters > initialRemaining) {
            initialRemaining = instruction.remainingMeters
        }
    }
    LaunchedEffect(location) {
        val loc = location ?: return@LaunchedEffect
        val last = trail.lastOrNull()
        if (isTrailWorthyPoint(last?.first, last?.second, loc.latitude, loc.longitude)) {
            trail.add(loc.latitude to loc.longitude)
            if (trail.size > 300) trail.removeAt(0)
        }
    }

    val state = liveTrackState(instruction, initialRemaining, System.currentTimeMillis())

    Column(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(LiveCardBg)
            .border(0.5.dp, JupiterColors.Outline, RoundedCornerShape(28.dp))
            .padding(16.dp),
    ) {
        // Header: who/where, big ETA, arrival clock.
        Row(
            Modifier.fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    contentDescription = "Live tracking: ${state.heading}, " +
                        "${state.phase.label}" +
                        if (state.etaMinutes > 0)
                            ", ${NavParsing.formatEtaMinutes(state.etaMinutes)} left"
                        else ""
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(JupiterColors.RedTint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.DirectionsBike, "Riding",
                    Modifier.size(21.dp), JupiterColors.Accent)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${state.heading} \u00b7 ${state.phase.label}",
                    fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    val eta = if (state.etaMinutes > 0)
                        NavParsing.formatEtaMinutes(state.etaMinutes) else "-- min"
                    Text(
                        eta.substringBefore(" "),
                        fontSize = 36.sp, lineHeight = 38.sp,
                        fontWeight = FontWeight.Bold, color = JupiterColors.OnSurface,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        eta.substringAfter(" ", "min"),
                        fontSize = 16.sp, color = JupiterColors.OnSurfaceVariant,
                        modifier = Modifier.padding(bottom = 5.dp),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Arrives", fontSize = 11.sp,
                    color = JupiterColors.OnSurfaceVariant)
                Text(
                    state.arrivalLabel.ifBlank { "--:--" },
                    fontSize = 17.sp, fontWeight = FontWeight.Medium,
                    color = JupiterColors.OnSurface,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        // Dotted trip progress (static fill from the live km-left values).
        Row(
            Modifier.fillMaxWidth()
                .semantics {
                    contentDescription = if (state.progress >= 0f)
                        "Trip progress ${(state.progress * 100).toInt()} percent"
                    else "Trip progress unknown"
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(LIVE_TRACK_DOTS) { i ->
                Box(
                    Modifier.size(5.dp).clip(CircleShape).background(
                        if (i < state.filledDots) JupiterColors.Accent
                        else JupiterColors.High),
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        // Dark minimap centred on the rider, glowing ridden trail.
        Box(
            Modifier.fillMaxWidth().height(150.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(JupiterColors.Low)
                .border(0.5.dp, JupiterColors.Outline, RoundedCornerShape(18.dp)),
        ) {
            when {
                inspection -> PreviewTrailMap()
                location == null -> WaitingForGpsMap()
                else -> LiveTrailMap(
                    trail = trail,
                    lat = location.latitude,
                    lng = location.longitude,
                )
            }
            if (state.remainingMeters >= 0) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(10.dp)
                        .clip(RoundedCornerShape(50.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        "\u2022 ${formatNavDistance(state.remainingMeters)}",
                        fontSize = 11.sp, color = JupiterColors.OnSurface,
                        maxLines = 1,
                    )
                }
            }
            Box(
                Modifier.align(Alignment.BottomEnd).padding(10.dp)
                    .size(30.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MyLocation, "Your position",
                    Modifier.size(16.dp), JupiterColors.OnSurface)
            }
        }

        Spacer(Modifier.height(12.dp))
        // Next-turn footer (the instruction the RouteCard used to carry).
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Navigation, "Next turn",
                Modifier.size(17.dp), JupiterColors.Accent)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    instruction.displayLine, fontSize = 14.sp,
                    fontWeight = FontWeight.Medium, color = JupiterColors.OnSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val sub = when {
                    instruction.distanceMeters >= 0 ->
                        "Turn in ${formatNavDistance(instruction.distanceMeters)}"
                    instruction.street.isNotBlank() &&
                        instruction.street != state.heading -> instruction.street
                    else -> ""
                }
                if (sub.isNotBlank()) {
                    Text(sub, fontSize = 12.sp,
                        color = JupiterColors.OnSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

/** Dark OSM minimap centred on the rider with the glowing ridden trail. */
@Composable
private fun LiveTrailMap(
    trail: List<Pair<Double, Double>>,
    lat: Double,
    lng: Double,
) {
    val trailLine = remember {
        Polyline().apply {
            outlinePaint.color = 0xFFEB0028.toInt()
            outlinePaint.strokeWidth = 9f
            outlinePaint.strokeCap = Paint.Cap.ROUND
            outlinePaint.alpha = 235
        }
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                configureOsmdroid(ctx)
                MapView(ctx).apply {
                    setTileSource(mapTileSource())
                    setMultiTouchControls(false)
                    isClickable = false
                    controller.setZoom(15.5)
                }
            },
            update = { map ->
                if (!map.overlays.contains(trailLine)) map.overlays.add(0, trailLine)
                trailLine.points.clear()
                trailLine.points.addAll(trail.map { GeoPoint(it.first, it.second) })
                map.controller.setCenter(GeoPoint(lat, lng))
                map.invalidate()
            },
        )
        // Same dark tint as the parked-spot map so the trail reads on black.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        // Rider head dot: the map is centred on the rider, so centre is exact.
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(JupiterColors.Red.copy(alpha = 0.55f), Color.Transparent)),
                radius = 46f, center = c,
            )
            drawCircle(Color.White, radius = 9f, center = c)
            drawCircle(JupiterColors.Red, radius = 5f, center = c)
        }
    }
}

/** No GPS fix yet: radar rings and a static dot instead of a fake map. */
@Composable
private fun WaitingForGpsMap() {
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            for (i in 1..3) {
                drawCircle(
                    JupiterColors.Outline,
                    radius = size.minDimension * (0.13f * i),
                    center = c, style = Stroke(1.dp.toPx()),
                )
            }
            drawCircle(JupiterColors.Accent, radius = 6f, center = c)
        }
        Box(
            Modifier.align(Alignment.BottomStart).padding(10.dp)
                .clip(RoundedCornerShape(50.dp))
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 9.dp, vertical = 4.dp),
        ) {
            Text("Waiting for GPS\u2026", fontSize = 11.sp,
                color = JupiterColors.OnSurfaceVariant, maxLines = 1)
        }
    }
}

/** Preview-only static trail sketch (the real map needs device GPS/tiles). */
@Composable
private fun PreviewTrailMap() {
    Box(Modifier.fillMaxSize().background(Color(0xFF101317))) {
        Canvas(Modifier.fillMaxSize()) {
            val path = Path().apply {
                moveTo(size.width * 0.08f, size.height * 0.82f)
                cubicTo(
                    size.width * 0.35f, size.height * 0.82f,
                    size.width * 0.42f, size.height * 0.35f,
                    size.width * 0.62f, size.height * 0.42f,
                )
                cubicTo(
                    size.width * 0.78f, size.height * 0.48f,
                    size.width * 0.85f, size.height * 0.35f,
                    size.width * 0.95f, size.height * 0.30f,
                )
            }
            drawPath(path, JupiterColors.Accent,
                style = Stroke(7.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(Color.White, radius = 10f,
                center = Offset(size.width * 0.62f, size.height * 0.42f))
            drawCircle(JupiterColors.Red, radius = 5f,
                center = Offset(size.width * 0.62f, size.height * 0.42f))
        }
    }
}

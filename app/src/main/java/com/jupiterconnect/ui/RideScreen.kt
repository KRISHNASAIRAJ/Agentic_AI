package com.jupiterconnect.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jupiterconnect.nav.NavInstruction
import com.jupiterconnect.nav.NavParsing
import com.jupiterconnect.protocol.Telemetry
import com.jupiterconnect.session.CloudGarageStore
import com.jupiterconnect.session.LastReading
import com.jupiterconnect.session.RideStore

private val RideBg = Color(0xFF121216)
private val RideBorder = Color(0xFF2A2A30)
private val RideGrey = Color(0xFF8A8A8A)
private val RideRed = Color(0xFFEB0028)
private val RideRedTint = Color(0xFF2A1015)
private val RideChipBg = Color(0xFF1C1C22)

/** Gauge full-scale; the cluster speedo tops out well below this. */
const val GAUGE_MAX_KMH = 100

@Composable
fun RideScreenV2(
    telemetry: Telemetry,
    lastReading: LastReading,
    instruction: NavInstruction?,
    activeTab: Int?,
    onTab: (Int) -> Unit,
    onSettings: () -> Unit,
) {
    JupiterShell("Ride", "CURRENT TRIP", activeTab, onTab, onSettings) {
        Spacer(Modifier.height(4.dp))
        RideScreenBody(telemetry, lastReading, instruction)
    }
}

@Composable
private fun RideScreenBody(
    telemetry: Telemetry,
    lastReading: LastReading,
    instruction: NavInstruction?,
) {
    val live = telemetry.connected && telemetry.ignitionOn

    val fuelBars = if (telemetry.connected) telemetry.fuelBars else lastReading.fuelBars
    val rangeKm = if (telemetry.connected && telemetry.distanceToEmptyKm > 0)
        telemetry.distanceToEmptyKm else lastReading.distanceToEmptyKm
    val econ = if (telemetry.connected && telemetry.averageFuelEconomy > 0)
        telemetry.averageFuelEconomy else lastReading.averageFuelEconomy
    val tempC = if (telemetry.connected && telemetry.engineTempC != 0)
        telemetry.engineTempC else lastReading.engineTempC
    // Existing warning rule: engine running far hotter than the intake air.
    val tempWarning = telemetry.connected && telemetry.engineTempC > 0 &&
        telemetry.intakeTempC > 0 && (telemetry.engineTempC - telemetry.intakeTempC) >= 40

    val cloudOdo by CloudGarageStore.odometerKm.collectAsState()
    val odoKm = maxOf(telemetry.odometerKm, lastReading.odometerKm, cloudOdo)
    val tripKm by RideStore.liveTripKm.collectAsState()
    val topSpeed by RideStore.liveTopSpeed.collectAsState()
    val lowFuel by RideStore.lowFuel.collectAsState()
    val tripFKm by RideStore.tripFKm.collectAsState()

    // Low-fuel pulse runs only while the warning is actually showing.
    val pulseTransition = rememberInfiniteTransition(label = "lowFuelPulse")
    val fuelPulse by pulseTransition.animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "fuelPulse",
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RideChip(
                text = if (telemetry.connected) "Connected" else "Disconnected",
                dotColor = if (telemetry.connected) RideRed else RideGrey,
                tinted = telemetry.connected,
                textColor = if (telemetry.connected) Color.White else RideGrey,
            )
            Spacer(Modifier.width(8.dp))
            RideChip(
                text = if (telemetry.powerMode) "POWER" else "ECO",
                dotColor = null, tinted = true, textColor = RideRed,
            )
            Spacer(Modifier.width(8.dp))
            RideChip(
                text = if (live) "Ignition ON" else "Ignition OFF",
                dotColor = null, tinted = live,
                textColor = if (live) RideRed else RideGrey,
            )
        }

        RideEnter(0) { RouteCard(instruction) }
        RideEnter(1) {
            SpeedGauge(
                speedKmh = telemetry.speedKmh,
                live = live,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        RideEnter(2) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        icon = Icons.Rounded.LocalGasStation, label = "FUEL",
                        value = "$fuelBars", unit = "/ 6",
                        warning = false, live = telemetry.connected,
                        modifier = Modifier.weight(1f),
                    ) {
                        FuelSegments(
                            bars = fuelBars,
                            lowFuel = telemetry.connected && fuelBars <= 1,
                            pulse = fuelPulse,
                        )
                    }
                    MetricTile(
                        icon = Icons.Rounded.Route, label = "RANGE",
                        value = if (rangeKm > 0) "$rangeKm" else "--",
                        unit = if (rangeKm > 0) "km" else null,
                        warning = false, live = telemetry.connected,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        icon = Icons.Rounded.Speed, label = "ECONOMY",
                        value = if (econ > 0) "$econ" else "--",
                        unit = if (econ > 0) "km/L" else null,
                        warning = false, live = telemetry.connected,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        icon = Icons.Rounded.DeviceThermostat, label = "ENGINE TEMP",
                        value = if (tempC != 0) "$tempC" else "--",
                        unit = if (tempC != 0) "°C" else null,
                        warning = tempWarning, live = telemetry.connected,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (lowFuel) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.LocalGasStation, "Reserve",
                            Modifier.size(16.dp), RideRed,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Reserve · Trip F %.1f km".format(tripFKm),
                            fontSize = 13.sp, fontWeight = FontWeight.Medium, color = RideRed,
                        )
                    }
                }
            }
        }
        RideEnter(3) {
            TripStrip(
                odometerKm = odoKm, tripKm = tripKm, topSpeedKmh = topSpeed,
            )
        }
        RideEnter(4) {
            LoadBars(
                throttle = telemetry.throttlePosition,
                engineLoad = telemetry.engineLoad,
                live = live,
            )
        }
        RideEnter(5) {
            DiagnosticsSection(telemetry)
        }
    }
}

/** Cards fade and slide up on first display, 50ms apart. */
@Composable
private fun RideEnter(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val offsetY = remember { androidx.compose.animation.core.Animatable(24f) }
    val animAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        offsetY.animateTo(0f, tween(300, delayMillis = index * 50, easing = FastOutSlowInEasing))
        animAlpha.animateTo(1f, tween(300, delayMillis = index * 50, easing = FastOutSlowInEasing))
    }
    Box(
        modifier.graphicsLayer {
            translationY = offsetY.value
            alpha = animAlpha.value
        },
    ) { content() }
}

@Composable
private fun RideCard(
    modifier: Modifier = Modifier,
    padding: androidx.compose.ui.unit.Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(RideBg)
            .border(0.5.dp, RideBorder, RoundedCornerShape(22.dp))
            .padding(padding),
        content = content,
    )
}

@Composable
private fun RideChip(
    text: String,
    dotColor: Color?,
    tinted: Boolean,
    textColor: Color,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50.dp))
            .background(if (tinted) RideRedTint else RideChipBg)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dotColor != null) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontSize = 12.sp, color = textColor, maxLines = 1)
    }
}

private const val GOOGLE_MAPS_PKG = "com.google.android.apps.maps"
private const val MAPPLS_PKG = "com.mmi.maps"

/** Launch [pkg]'s launcher intent, falling back to its Play Store page. */
private fun openNavigationApp(context: Context, pkg: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(pkg)
        ?: android.content.Intent(
            android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse("https://play.google.com/store/apps/details?id=$pkg"),
        )
    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@Composable
private fun RouteCard(instruction: NavInstruction?) {
    val context = LocalContext.current
    val mapsInstalled = remember {
        context.packageManager.getLaunchIntentForPackage(GOOGLE_MAPS_PKG) != null
    }
    val mapplsInstalled = remember {
        context.packageManager.getLaunchIntentForPackage(MAPPLS_PKG) != null
    }
    // Keyed on presence only: the instruction object changes as distance
    // counts down, and that must not re-run the crossfade every frame.
    androidx.compose.animation.Crossfade(
        targetState = instruction != null,
        animationSpec = tween(250),
        label = "routeCard",
    ) { hasRoute ->
        val current = instruction
        if (!hasRoute || current == null) {
            RideCard(Modifier.fillMaxWidth(), padding = 12.dp) {
            Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(RideChipBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Route, "No active route",
                                Modifier.size(20.dp), RideGrey)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("No active route", fontSize = 15.sp,
                                fontWeight = FontWeight.Medium, color = Color.White)
                            Text("Start navigation to see turns on your cluster",
                                fontSize = 12.sp, color = RideGrey)
                        }
                    }
                    if (mapsInstalled || mapplsInstalled) {
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (mapsInstalled) {
                                NavAppButton(
                                    label = "Google Maps",
                                    icon = Icons.Rounded.Map,
                                    filled = true,
                                    modifier = Modifier.weight(1f),
                                    onClick = { openNavigationApp(context, GOOGLE_MAPS_PKG) },
                                )
                            }
                            if (mapplsInstalled) {
                                NavAppButton(
                                    label = "Mappls",
                                    icon = Icons.Rounded.LocationOn,
                                    filled = false,
                                    modifier = Modifier.weight(1f),
                                    onClick = { openNavigationApp(context, MAPPLS_PKG) },
                                )
                            }
                        }
                    }
                }
            }
            } else if (current.provider == GOOGLE_MAPS_PKG ||
                current.provider == MAPPLS_PKG) {
                // Maps only: the live-tracking card (its map is the animation).
                LiveTrackingCard(current, Modifier.fillMaxWidth())
            } else {
            RideCard(Modifier.fillMaxWidth(), padding = 12.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(RideRedTint),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Navigation, "Next turn",
                        Modifier.size(20.dp), RideRed)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(current.displayLine, fontSize = 15.sp,
                        fontWeight = FontWeight.Medium, color = Color.White,
                        maxLines = 1)
                    val sub = when {
                        current.distanceMeters >= 0 ->
                            "in ${formatNavDistance(current.distanceMeters)}"
                        current.street.isNotBlank() -> current.street
                        else -> ""
                    }
                    if (sub.isNotBlank()) {
                        Text(sub, fontSize = 12.sp, color = RideGrey, maxLines = 1)
                    }
                }
                // Never pass the turn distance off as "left": when Maps has
                // not published a trip total yet, unknown stays "--".
                val remaining = when {
                    current.remainingMeters >= 0 ->
                        formatNavDistance(current.remainingMeters)
                    else -> "--"
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(remaining, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        color = Color.White, maxLines = 1)
                    Text("left", fontSize = 11.sp, color = RideGrey)
                }
                Spacer(Modifier.width(14.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        if (current.etaMinutes > 0)
                            NavParsing.formatEtaMinutes(current.etaMinutes) else "--",
                        fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White,
                        maxLines = 1,
                    )
                    Text("ETA", fontSize = 11.sp, color = RideGrey)
                }
            }
            }
        }
    }
}

/** 48dp pill that launches a navigation app (filled red, or red outline). */
@Composable
private fun NavAppButton(
    label: String,
    icon: ImageVector,
    filled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val fg = if (filled) Color.White else RideRed
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50.dp))
            .background(if (filled) RideRed else Color.Transparent)
            .then(if (!filled) Modifier.border(1.dp, RideRed, RoundedCornerShape(50.dp)) else Modifier)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Open $label" },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, "Open $label", Modifier.size(18.dp), fg)
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1)
    }
}

internal fun formatNavDistance(meters: Int): String =
    if (meters >= 1000) "%.1f km".format(meters / 1000.0) else "$meters m"

/** 270° speed gauge (max [GAUGE_MAX_KMH]). RPM is collected but not shown. */
@Composable
fun SpeedGauge(speedKmh: Int, live: Boolean, modifier: Modifier = Modifier) {
    val target = if (live) (speedKmh / GAUGE_MAX_KMH.toFloat()).coerceIn(0f, 1f) else 0f
    val fraction by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(300, easing = FastOutSlowInEasing),
        label = "speedGauge",
    )
    RideCard(modifier) {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .size(196.dp)
                .semantics {
                    contentDescription =
                        if (live) "Speed $speedKmh kilometres per hour" else "Speed unavailable"
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 12.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                val topLeft = Offset(inset, inset)
                drawArc(RideBorder, 135f, 270f, false, topLeft, arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round))
                if (fraction > 0f) {
                    drawArc(if (live) RideRed else RideGrey, 135f, 270f * fraction, false,
                        topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (live) "$speedKmh" else "0",
                    style = TextStyle(
                        fontSize = 46.sp, fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (live) Color.White else RideGrey,
                    maxLines = 1, softWrap = false,
                )
                Text("km/h", fontSize = 13.sp, color = RideGrey)
            }
        }
    }
}

/** One 2x2 grid tile: small icon + caps label, tabular value, optional below-content. */
@Composable
fun MetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    unit: String?,
    warning: Boolean,
    live: Boolean,
    modifier: Modifier = Modifier,
    below: (@Composable () -> Unit)? = null,
) {
    val missing = value == "--"
    val iconTint = when {
        warning && live -> RideRed
        live -> RideRed
        else -> RideGrey
    }
    val valueColor = when {
        missing -> RideGrey
        warning && live -> RideRed
        else -> Color.White
    }
    RideCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, "$label icon", Modifier.size(18.dp), iconTint)
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 11.sp, letterSpacing = 1.sp, color = RideGrey,
                maxLines = 1)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = TextStyle(
                    fontSize = 24.sp, fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = valueColor, maxLines = 1, softWrap = false,
            )
            if (unit != null) {
                Spacer(Modifier.width(4.dp))
                Text(unit, fontSize = 12.sp, color = RideGrey,
                    modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        if (below != null) {
            Spacer(Modifier.height(8.dp))
            below()
        }
    }
}

@Composable
private fun FuelSegments(bars: Int, lowFuel: Boolean, pulse: Float) {
    Row(
        Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Fuel $bars of 6 bars" },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        repeat(6) { i ->
            val filled = i < bars.coerceIn(0, 6)
            Box(
                Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        when {
                            !filled -> RideBorder
                            lowFuel -> RideRed.copy(alpha = pulse)
                            else -> RideRed
                        }
                    ),
            )
        }
    }
}

/** Odometer / app-trip / top-speed strip with thin dividers. */
@Composable
fun TripStrip(odometerKm: Double, tripKm: Double, topSpeedKmh: Int, modifier: Modifier = Modifier) {
    RideCard(modifier) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TripColumn(
                "ODOMETER",
                if (odometerKm >= 1000) "%.0f".format(odometerKm) else "%.1f".format(odometerKm),
                "km", Modifier.weight(1f),
            )
            Box(Modifier.width(1.dp).height(36.dp).background(RideBorder))
            TripColumn("TRIP", "%.1f".format(tripKm), "km", Modifier.weight(1f))
            Box(Modifier.width(1.dp).height(36.dp).background(RideBorder))
            TripColumn("TOP", "$topSpeedKmh", "km/h", Modifier.weight(1f))
        }
    }
}

@Composable
private fun TripColumn(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 11.sp, letterSpacing = 1.sp, color = RideGrey, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = TextStyle(
                    fontSize = if (value.length > 5) 17.sp else 20.sp,
                    fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum",
                ),
                color = Color.White, maxLines = 1, softWrap = false,
            )
            Spacer(Modifier.width(3.dp))
            Text(unit, fontSize = 11.sp, color = RideGrey,
                modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

/** Throttle and engine-load labelled progress bars. */
@Composable
fun LoadBars(throttle: Int, engineLoad: Int, live: Boolean, modifier: Modifier = Modifier) {
    RideCard(modifier) {
        LoadRow("Throttle", throttle, live)
        Spacer(Modifier.height(14.dp))
        LoadRow("Engine load", engineLoad, live)
    }
}

@Composable
private fun LoadRow(label: String, percent: Int, live: Boolean) {
    val fraction = if (live) (percent / 100f).coerceIn(0f, 1f) else 0f
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label.uppercase(), fontSize = 11.sp, letterSpacing = 1.sp, color = RideGrey)
        Spacer(Modifier.weight(1f))
        Text(
            if (live) "$percent%" else "--",
            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum"),
            color = if (live) Color.White else RideGrey,
        )
    }
    Spacer(Modifier.height(6.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(RideBorder)
            .semantics {
                contentDescription =
                    if (live) "$label $percent percent" else "$label unavailable"
            },
    ) {
        if (fraction > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (live) RideRed else RideGrey),
            )
        }
    }
}

/**
 * Collapsible diagnostics (collapsed by default, state persisted).
 * Rows are the remainder of the old stats table not covered by the
 * gauge, tiles, trip strip and load bars above.
 */
@Composable
fun DiagnosticsSection(telemetry: Telemetry, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val prefs = remember {
        context.getSharedPreferences("ride_screen", Context.MODE_PRIVATE)
    }
    var expanded by remember { mutableStateOf(prefs.getBoolean("diagnostics_expanded", false)) }
    // Service-due truth comes from the rider's own service records (last
    // general service + interval), not the dash lamp byte: the dealer does
    // not always reset the lamp, so the raw byte kept saying YES after a
    // completed service. The lamp is still reported when it disagrees.
    val cloudMaint by CloudGarageStore.maintenance.collectAsState()
    val cloudOdoSvc by CloudGarageStore.odometerKm.collectAsState()
    val svcNext = remember(cloudMaint, cloudOdoSvc, telemetry.odometerKm) {
        com.jupiterconnect.session.nextServiceFromRecords(
            cloudMaint, maxOf(cloudOdoSvc, telemetry.odometerKm))
    }
    val svcLabel = if (svcNext.lastKm != null) {
        val due = (svcNext.kmLeft ?: 1) <= 0
        if (due) "YES" else if (telemetry.serviceDue) "NO (dash lamp on)" else "NO"
    } else if (telemetry.serviceDue) "YES" else "NO"
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "diagnosticsChevron",
    )
    val rows = listOf(
        "Intake temp" to "${telemetry.intakeTempC} °C",
        "Mode" to if (telemetry.powerMode) "POWER" else "ECO",
        "ISS / start" to when {
            telemetry.issMode and 0x80 != 0 -> "START (no clutch)"
            telemetry.issMode and 0x7F == 0 -> "IDLE"
            else -> "ISS ${telemetry.issMode and 0x7F}"
        },
        "Switch action" to when (telemetry.switchAction) {
            0 -> "none"
            1 -> "answer call"
            2 -> "reject call"
            3 -> "reject + SMS"
            4 -> "voice button"
            else -> "0x%02X".format(telemetry.switchAction)
        },
        "Cluster addr" to telemetry.clusterBleAddress.ifEmpty { "--" },
        "Media key" to if (telemetry.mediaKey != 0)
            "0x%02X".format(telemetry.mediaKey) else "--",
        "Service due" to svcLabel,
    )
    RideCard(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable {
                    expanded = !expanded
                    prefs.edit().putBoolean("diagnostics_expanded", expanded).apply()
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                .semantics {
                    contentDescription =
                        if (expanded) "Hide diagnostics" else "Show diagnostics"
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(RideChipBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MonitorHeart, "Diagnostics",
                    Modifier.size(17.dp), RideGrey)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Diagnostics", fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    color = Color.White, maxLines = 1)
                Text("Intake temp, ISS, switch, service due", fontSize = 12.sp,
                    color = RideGrey, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Icon(
                Icons.Rounded.ExpandMore,
                if (expanded) "Hide diagnostics" else "Show diagnostics",
                Modifier.size(20.dp).graphicsLayer { rotationZ = chevronRotation },
                RideGrey,
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column {
                Spacer(Modifier.height(10.dp))
                rows.forEachIndexed { i, (label, value) ->
                    if (i > 0) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(RideBorder))
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, Modifier.weight(1f), fontSize = 12.sp, color = RideGrey)
                        Text(value, fontSize = 12.sp, color = Color.White, maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun previewTelemetry(fuelBars: Int, engineTempC: Int, connected: Boolean): Telemetry =
    Telemetry(
        connected = connected,
        ignitionOn = connected,
        speedKmh = 42, rpm = 4200, fuelBars = fuelBars,
        distanceToEmptyKm = 128, averageFuelEconomy = 54,
        engineTempC = engineTempC, intakeTempC = 30,
        odometerKm = 6211.0, throttlePosition = 45, engineLoad = 52,
    )

private fun previewLastReading() = LastReading(
    odometerKm = 6211.0, fuelBars = 4, distanceToEmptyKm = 128,
    averageFuelEconomy = 54, batteryVoltage = 12.6, engineTempC = 78, hasData = true,
)

@Preview(name = "Ride — riding", showBackground = true, widthDp = 400, heightDp = 1200)
@Composable
private fun RidePreviewRiding() {
    Box(Modifier.background(Color.Black)) {
        RideScreenBody(
            telemetry = previewTelemetry(fuelBars = 4, engineTempC = 78, connected = true),
            lastReading = previewLastReading(),
            instruction = NavInstruction(
                title = "Turn right", street = "MG Road", distanceMeters = 300,
                etaMinutes = 12, remainingMeters = 4500,
                provider = GOOGLE_MAPS_PKG,
            ),
        )
    }
}

@Preview(name = "Ride — ignition off, last known", showBackground = true, widthDp = 400, heightDp = 1200)
@Composable
private fun RidePreviewIgnitionOff() {
    Box(Modifier.background(Color.Black)) {
        RideScreenBody(
            telemetry = previewTelemetry(fuelBars = 0, engineTempC = 0, connected = false),
            lastReading = previewLastReading(),
            instruction = null,
        )
    }
}

@Preview(name = "Ride — low fuel", showBackground = true, widthDp = 400, heightDp = 1200)
@Composable
private fun RidePreviewLowFuel() {
    Box(Modifier.background(Color.Black)) {
        RideScreenBody(
            telemetry = previewTelemetry(fuelBars = 1, engineTempC = 74, connected = true),
            lastReading = previewLastReading(),
            instruction = null,
        )
    }
}

@Preview(name = "Ride — high engine temp", showBackground = true, widthDp = 400, heightDp = 1200)
@Composable
private fun RidePreviewHighTemp() {
    Box(Modifier.background(Color.Black)) {
        RideScreenBody(
            telemetry = previewTelemetry(fuelBars = 4, engineTempC = 98, connected = true),
            lastReading = previewLastReading(),
            instruction = null,
        )
    }
}

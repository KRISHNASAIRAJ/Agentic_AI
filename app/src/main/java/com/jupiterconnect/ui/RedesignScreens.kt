package com.jupiterconnect.ui

import com.jupiterconnect.BuildConfig
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jupiterconnect.R
import com.jupiterconnect.debug.FeatureVerification
import com.jupiterconnect.debug.FeatureVerification.Status
import com.jupiterconnect.nav.NavInstruction
import com.jupiterconnect.protocol.ClusterControlFrames
import com.jupiterconnect.protocol.ScannedDevice
import com.jupiterconnect.protocol.Telemetry
import com.jupiterconnect.session.CloudGarageStore
import com.jupiterconnect.session.FuelLogStore
import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.RideAnalytics
import com.jupiterconnect.session.nextServiceFromRecords
import com.jupiterconnect.session.RideStore
import com.jupiterconnect.session.ServiceIssue
import com.jupiterconnect.sync.SupabaseClient
import com.jupiterconnect.session.WarmupPhase
import com.jupiterconnect.session.lastMonthKeys
import com.jupiterconnect.session.monthlyDistanceKm
import com.jupiterconnect.traffic.Cities
import com.jupiterconnect.transport.ClusterRepository
import com.jupiterconnect.ui.theme.JupiterColors
import com.jupiterconnect.ui.theme.JupiterMetrics
import com.jupiterconnect.ui.theme.NumberStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar

private val TAB_LABELS = listOf("Home", "Ride", "Rides", "Find", "More")
private val TAB_ICONS = listOf(
    Icons.Rounded.Home, Icons.Rounded.Navigation, Icons.Rounded.History,
    Icons.Rounded.Place, Icons.Rounded.Settings,
)

/** Shared shell: 48px settings circle, centred title, 58px red BT circle, pill nav. */
@Composable
fun JupiterShell(
    title: String,
    kicker: String,
    activeTab: Int?,
    onTab: (Int) -> Unit,
    onSettings: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // Keep the header out of the status/notification bar.
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = JupiterMetrics.Screen,
                    vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Equal 48dp gutters keep the title centred on every screen.
                Spacer(Modifier.size(48.dp))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label(kicker)
                    Spacer(Modifier.height(2.dp))
                    Text(title, fontSize = 28.sp, fontWeight = FontWeight.SemiBold,
                        color = JupiterColors.OnSurface, textAlign = TextAlign.Center,
                        maxLines = 1)
                }
                Spacer(Modifier.size(48.dp))
            }
            Column(Modifier.padding(horizontal = JupiterMetrics.Screen), content = content)
            Spacer(Modifier.height(108.dp))
        }
        Row(
            Modifier.align(Alignment.BottomCenter)
                .padding(horizontal = JupiterMetrics.Screen, vertical = 12.dp)
                .fillMaxWidth().height(62.dp)
                .clip(RoundedCornerShape(22.dp)).background(JupiterColors.NavPill)
                .border(1.dp, JupiterColors.Outline, RoundedCornerShape(22.dp)),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TAB_LABELS.forEachIndexed { i, label ->
                val selected = activeTab == i
                Column(
                    Modifier.weight(1f).fillMaxHeight().padding(vertical = 5.dp)
                        .clip(RoundedCornerShape(JupiterMetrics.Button))
                        .background(if (selected) JupiterColors.ActiveTab else Color.Transparent)
                        .clickable { onTab(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(TAB_ICONS[i], label,
                        modifier = Modifier.size(20.dp),
                        tint = if (selected) JupiterColors.Accent else JupiterColors.OnSurfaceVariant)
                    Spacer(Modifier.height(3.dp))
                    Text(label, fontSize = 11.sp,
                        color = if (selected) JupiterColors.Accent else JupiterColors.OnSurfaceVariant)
                }
            }
        }
    }
}

/** One section-label style: 11sp, tracked once, never shouty. */
@Composable
internal fun Label(text: String) = Text(
    text.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
    color = JupiterColors.OnSurfaceVariant, letterSpacing = 1.sp,
    maxLines = 1,
)

/** Compact label for the three-across telemetry tiles. */
@Composable
private fun TileLabel(text: String) = Text(
    text.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
    color = JupiterColors.OnSurfaceVariant, letterSpacing = 0.4.sp,
    maxLines = 1, softWrap = false,
)

/** The only card in the app. A hairline edge gives depth without a shadow. */
@Composable
internal fun RedCard(bar: Boolean = false, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(JupiterMetrics.Card))
            .background(JupiterColors.Low)
            .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Card)),
    ) {
        if (bar) Box(
            Modifier.width(3.dp).fillMaxHeight().background(JupiterColors.Red),
        )
        Column(Modifier.padding(JupiterMetrics.Inset).weight(1f), content = content)
    }
}

@Composable
internal fun IconCircle(icon: ImageVector, label: String) = Box(
    Modifier.size(40.dp).clip(CircleShape).background(JupiterColors.RedTint),
    contentAlignment = Alignment.Center,
) { Icon(icon, label, modifier = Modifier.size(20.dp), tint = JupiterColors.Accent) }

/** Compact stat row: fixed-width figures cannot collide with their label. */
@Composable
private fun IconStatRow(icon: ImageVector, label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(JupiterColors.RedTint),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, modifier = Modifier.size(16.dp), tint = JupiterColors.Accent)
        }
        Spacer(Modifier.width(10.dp))
        Text(label, Modifier.weight(1f), fontSize = 11.sp,
            color = JupiterColors.OnSurfaceVariant, maxLines = 1, softWrap = false)
        Text(value, style = NumberStyle, fontSize = 14.sp,
            color = JupiterColors.Accent, maxLines = 1, softWrap = false)
    }
}

/** Every switch in the app: one look, 48dp touch target. */
@Composable
private fun JSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = JupiterColors.Red,
            uncheckedThumbColor = JupiterColors.OnSurfaceVariant,
            uncheckedTrackColor = JupiterColors.High,
        ),
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 12.sp,
            color = JupiterColors.OnSurfaceVariant)
        Text(value, fontSize = 12.sp, color = JupiterColors.OnSurface)
    }
}

/** Cold-start warm-up with an animated-feeling red ring and phase badge. */
@Composable
private fun ColdStartCardV2() {
    val state by ClusterRepository.warmup.collectAsState()
    val engineOff = state.message == "Engine off"
    val noData = !state.hasEngineData
    val ready = state.phase == WarmupPhase.READY && !noData && !engineOff
    val glow = if (ready) JupiterColors.Red else JupiterColors.Accent
    val phaseIcon = when {
        engineOff -> Icons.Rounded.AccessTime
        noData -> Icons.Rounded.Speed
        state.phase == WarmupPhase.READY -> Icons.Rounded.CheckCircle
        state.phase == WarmupPhase.STARTING -> Icons.Rounded.AccessTime
        else -> Icons.Rounded.Speed
    }
    val phaseSymbol = when {
        engineOff -> "ENGINE OFF"
        noData -> "NO DATA"
        state.phase == WarmupPhase.STARTING -> "IDLE 30s"
        state.phase == WarmupPhase.WARMING -> "RIDE GENTLY"
        else -> "READY"
    }
    RedCard(bar = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(92.dp)) {
                    drawCircle(
                        brush = androidx.compose.ui.graphics.Brush.radialGradient(
                            listOf(glow.copy(alpha = 0.35f), Color.Transparent)),
                        radius = size.minDimension * 0.5f,
                    )
                    val stroke = 7.dp.toPx()
                    val inset = stroke / 2 + 3.dp.toPx()
                    val arc = Size(size.width - inset * 2, size.height - inset * 2)
                    val top = Offset(inset, inset)
                    drawArc(JupiterColors.High, -90f, 360f, false, top, arc,
                        style = Stroke(stroke, cap = StrokeCap.Round))
                    drawArc(glow, -90f, 360f * state.progress / 100f, false, top, arc,
                        style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Text("${state.progress}%", fontSize = 20.sp, fontWeight = FontWeight.Medium,
                    color = JupiterColors.OnSurface)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(phaseIcon, phaseSymbol,
                        modifier = Modifier.size(18.dp), tint = JupiterColors.Accent)
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(JupiterColors.RedTint)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(phaseSymbol, fontSize = 11.sp,
                            color = JupiterColors.Accent, letterSpacing = 1.sp,
                            maxLines = 1, softWrap = false)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    when {
                        engineOff -> "Engine off"
                        noData -> "No engine data"
                        else -> state.message
                    },
                    fontSize = 15.sp, color = JupiterColors.OnSurface,
                    maxLines = 2,
                )
                Spacer(Modifier.height(4.dp))
                // Never print 0°C placeholders. With the engine off or before
                // the cluster sends temperature bytes, only show the spec and
                // the fact that no engine data is available.
                Text(
                    if (engineOff || noData) "Air Cooled · No Engine Data"
                    else "target ${state.targetC}°C · start ${state.startTemp}°C · " +
                        "ambient ${state.ambientC}°C",
                    fontSize = 10.sp, color = JupiterColors.OnSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }
}

/**
 * One fixed-width stat line. Both columns are weighted and single-line, so a
 * long live value can never paint over its neighbour (the old free-width rows
 * did exactly that in the STATS card).
 */
@Composable
private fun StatLine(label: String, value: String, accent: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(0.42f), fontSize = 11.sp, softWrap = false,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = JupiterColors.OnSurfaceVariant)
        Text(value, Modifier.weight(0.58f), fontSize = 11.sp, softWrap = false,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End, fontWeight = FontWeight.Medium,
            color = if (accent) JupiterColors.Accent else JupiterColors.OnSurface)
    }
}

@Composable
private fun VehicleDetailsRows(
    telemetry: Telemetry,
    lastReading: com.jupiterconnect.session.LastReading,
) {
    StatLine("Speed", "${telemetry.speedKmh} km/h")
    StatLine("RPM", "${telemetry.rpm}")
    val cloudOdo by CloudGarageStore.odometerKm.collectAsState()
    StatLine("Odometer", "%.1f km".format(
        maxOf(telemetry.odometerKm, lastReading.odometerKm, cloudOdo)))
    StatLine("Trip (app)", "%.2f km".format(RideStore.liveTripKm.collectAsState().value))
    // Cluster trip meter (0x10) with its mileage (0x19 average economy):
    // 0 whenever disconnected or ignition is off, never a stale last-ride value.
    StatLine("Trip meter", "%.1f km".format(telemetry.tripMeterKm))
    StatLine("Trip mileage", "${telemetry.tripMileageKmpl} km/L")
    val lowFuel by RideStore.lowFuel.collectAsState()
    if (lowFuel) {
        StatLine("Trip F", "%.2f km".format(RideStore.tripFKm.collectAsState().value))
    }
    StatLine("Top speed", "${RideStore.liveTopSpeed.collectAsState().value} km/h")
    StatLine("Fuel", "${if (telemetry.connected) telemetry.fuelBars else lastReading.fuelBars} / 6 bars")
    StatLine("Intake temp", "${telemetry.intakeTempC} °C")
    StatLine("Engine load", "${telemetry.engineLoad} %")
    StatLine("Throttle", "${telemetry.throttlePosition} %")
    StatLine("Mode", if (telemetry.powerMode) "POWER" else "ECO")
    StatLine("Ignition", if (telemetry.ignitionOn) "ON" else "OFF")
    StatLine("ISS / start", when {
        telemetry.issMode and 0x80 != 0 -> "START (no clutch)"
        telemetry.issMode and 0x7F == 0 -> "IDLE"
        else -> "ISS ${telemetry.issMode and 0x7F}"
    })
    StatLine("Switch action", when (telemetry.switchAction) {
        0 -> "none"
        1 -> "answer call"
        2 -> "reject call"
        3 -> "reject + SMS"
        4 -> "voice button"
        else -> "0x%02X".format(telemetry.switchAction)
    })
    StatLine("Cluster addr", telemetry.clusterBleAddress.ifEmpty { "--" })
    StatLine("Media key", if (telemetry.mediaKey != 0) "0x%02X".format(telemetry.mediaKey) else "--")
    StatLine("Service due", if (telemetry.serviceDue) "YES" else "NO")
}

/** The one readout style: tabular figures, unit pinned to the baseline. */
@Composable
private fun BigValue(value: String, unit: String, size: Int = 40) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, style = NumberStyle, fontSize = size.sp, fontWeight = FontWeight.Medium,
            color = JupiterColors.OnSurface, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(4.dp))
        Text(unit, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant,
            modifier = Modifier.padding(bottom = 5.dp), maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = Button(
    onClick = onClick, modifier = modifier.height(48.dp),
    shape = RoundedCornerShape(JupiterMetrics.Button),
    colors = ButtonDefaults.buttonColors(
        containerColor = JupiterColors.Red, contentColor = Color.White),
) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }

@Composable
internal fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = OutlinedButton(
    onClick = onClick, modifier = modifier.height(48.dp),
    shape = RoundedCornerShape(JupiterMetrics.Button),
    border = BorderStroke(1.dp, JupiterColors.Accent.copy(alpha = 0.55f)),
    colors = ButtonDefaults.outlinedButtonColors(contentColor = JupiterColors.Accent),
) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium) }

// ------------------------------------------------------------------- HOME

@Composable
fun HomeScreenV2(
    telemetry: Telemetry,
    lastReading: com.jupiterconnect.session.LastReading,
    onFindCluster: () -> Unit,
    onOpenLiveGraph: () -> Unit,
    activeTab: Int?,
    onTab: (Int) -> Unit,
    onSettings: () -> Unit,
) {
    val kicker = run {
        val c = Calendar.getInstance()
        val days = arrayOf("SUNDAY", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY")
        val months = arrayOf("JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE",
            "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER")
        "${days[c.get(Calendar.DAY_OF_WEEK) - 1]}, ${c.get(Calendar.DAY_OF_MONTH)} ${months[c.get(Calendar.MONTH)]}"
    }
    val fills by com.jupiterconnect.session.FuelLogStore.fills.collectAsState()
    JupiterShell("Jupiter 125", kicker, activeTab, onTab, onSettings) {
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // FUEL - tall left card
            Box(Modifier.weight(170f).height(332.dp)
                .clip(RoundedCornerShape(JupiterMetrics.Card)).background(JupiterColors.Low)
                .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Card))) {
                Column(Modifier.padding(18.dp).fillMaxSize()) {
                    Label("FUEL")
                    val fuel = if (telemetry.connected) telemetry.fuelBars else lastReading.fuelBars
                    val pct = (fuel.coerceIn(0, 6) * 100 / 6)
                    val ringColor = JupiterColors.Red
                    Box(Modifier.size(120.dp).align(Alignment.CenterHorizontally),
                        contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(120.dp)) {
                            val stroke = 9.dp.toPx()
                            val inset = stroke / 2 + 3.dp.toPx()
                            val arc = Size(size.width - inset * 2, size.height - inset * 2)
                            val top = Offset(inset, inset)
                            drawArc(JupiterColors.High, 135f, 270f, false, top, arc,
                                style = Stroke(stroke, cap = StrokeCap.Round))
                            drawArc(ringColor, 135f, 270f * pct / 100f, false, top, arc,
                                style = Stroke(stroke, cap = StrokeCap.Round))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$pct%", fontSize = 26.sp, fontWeight = FontWeight.Medium,
                                color = JupiterColors.OnSurface)
                            Spacer(Modifier.height(4.dp))
                            Text("Capacity 5.1 L", fontSize = 11.sp,
                                color = JupiterColors.OnSurfaceVariant)
                        }
                    }
                    // Driving-mode toggle, icon only. Bright while BLE scanning
                    // is active, dim when the bike is free for other devices.
                    val driving by ClusterRepository.drivingMode.collectAsState()
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.size(44.dp)
                            .align(Alignment.CenterHorizontally)
                            .clip(CircleShape)
                            .background(if (driving) JupiterColors.RedTint else JupiterColors.High)
                            .border(1.dp,
                                if (driving) JupiterColors.Accent.copy(alpha = 0.5f)
                                else JupiterColors.Outline, CircleShape)
                            .clickable { ClusterRepository.setDrivingMode(!driving) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.TwoWheeler,
                            contentDescription = if (driving) "Driving mode on - tap to turn off"
                                else "Driving mode off - tap to turn on",
                            modifier = Modifier.size(22.dp),
                            tint = if (driving) JupiterColors.Red else JupiterColors.OnSurfaceVariant,
                        )
                    }
                    val lowFuel by RideStore.lowFuel.collectAsState()
                    if (lowFuel) {
                        Spacer(Modifier.height(8.dp))
                        val blink by rememberInfiniteTransition().animateFloat(
                            initialValue = 1f, targetValue = 0.25f,
                            animationSpec = infiniteRepeatable(
                                tween(500), RepeatMode.Reverse,
                            ),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(8.dp).clip(CircleShape)
                                    .background(JupiterColors.Error.copy(alpha = blink)),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("LOW FUEL · ~1.2 L", fontSize = 11.sp,
                                color = JupiterColors.Error)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    val engineTempV = if (telemetry.engineTempC != 0) "${telemetry.engineTempC}°" else "--"
                    val batteryV = if (telemetry.batteryVoltage > 0)
                        "%.1f V".format(telemetry.batteryVoltage) else "--"
                    val rpmV = if (telemetry.rpm > 0) "${telemetry.rpm}" else "--"
                    Column(Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconStatRow(Icons.Rounded.DeviceThermostat, "TEMP", engineTempV)
                        IconStatRow(Icons.Rounded.BatteryChargingFull, "BATT", batteryV)
                        IconStatRow(Icons.Rounded.Speed, "RPM", rpmV)
                    }
                }
            }
            // Right column
            Column(Modifier.weight(178f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .height(161.dp)
                        .clip(RoundedCornerShape(JupiterMetrics.Card))
                        .background(JupiterColors.Low)
                        .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Card))
                        .clickable { onOpenLiveGraph() },
                ) {
                    Column(Modifier.padding(18.dp).fillMaxSize()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("LIVE SPEED")
                            Spacer(Modifier.weight(1f))
                            // Small graph marker: tap the whole card to open
                            // the full-screen chart.
                            Box(
                                Modifier.size(22.dp).clip(CircleShape)
                                    .background(JupiterColors.RedTint),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Speed, "Open graph",
                                    modifier = Modifier.size(13.dp),
                                    tint = JupiterColors.Accent)
                            }
                        }
                        val speed = if (telemetry.connected && telemetry.speedKmh > 0)
                            "${telemetry.speedKmh}" else "--"
                        BigValue(speed, "km/h", 36)
                        Spacer(Modifier.weight(1f))
                        // Decorative graph artwork only — NOT the saved ride's
                        // exact plot. Real Speed/Throttle charts live in the
                        // full-screen LiveGraphScreen and in the Rides cards.
                        Image(
                            painterResource(R.drawable.ic_speed_graph),
                            contentDescription = "Speed graph",
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                            contentScale = ContentScale.FillBounds,
                        )
                    }
                }
                Box(Modifier.height(161.dp).clip(RoundedCornerShape(JupiterMetrics.Card))
                    .background(JupiterColors.Low)
                    .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Card))) {
                    Column(Modifier.padding(18.dp).fillMaxSize()) {
                        Label("ODOMETER")
                        val cloudOdo by CloudGarageStore.odometerKm.collectAsState()
                        val odo = maxOf(telemetry.odometerKm, lastReading.odometerKm, cloudOdo)
                        BigValue("%.1f".format(odo), "km", 30)
                        // All-time best only rises and is always shown; the
                        // current ride's peak is shown underneath it.
                        val bestTop = RideStore.allTimeTopSpeed.collectAsState().value
                            .coerceAtLeast(telemetry.clusterTopSpeedKmh)
                        val rideTop = RideStore.liveTopSpeed.collectAsState().value
                        Text("Best $bestTop km/h", fontSize = 13.sp,
                            fontWeight = FontWeight.Medium, color = JupiterColors.Accent)
                        Text(
                            if (telemetry.tripMileageKmpl > 0)
                                "This ride $rideTop km/h · ${telemetry.tripMileageKmpl} km/L"
                            else "This ride $rideTop km/h", fontSize = 11.sp,
                            color = JupiterColors.OnSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        RedCard(bar = true) {
            Label("CLUSTER LINK")
            Spacer(Modifier.height(8.dp))
            Text(if (telemetry.connected) "Connected" else "Disconnected",
                fontSize = 18.sp, color = JupiterColors.OnSurface)
            if (telemetry.connected && telemetry.address.isNotBlank()) {
                Text(telemetry.address, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
            }
            val err = telemetry.error
            if (!err.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(err, fontSize = 13.sp, color = JupiterColors.Error)
            }
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Find my cluster", onFindCluster, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(10.dp))
        // One vitals card with hairline dividers instead of four near-identical
        // cards — the figures are the content, not the containers.
        RedCard {
            val volt = if (telemetry.batteryVoltage > 0) telemetry.batteryVoltage
                else lastReading.batteryVoltage
            // The cluster's distance-to-empty uses the bike's real fuel level
            // and economy, so the app matches the dash. Fall back to the last
            // known reading; never fabricate a tank-size estimate.
            val dte = if (telemetry.connected && telemetry.distanceToEmptyKm > 0)
                telemetry.distanceToEmptyKm
            else if (lastReading.distanceToEmptyKm > 0) lastReading.distanceToEmptyKm
            else 0
            val econ = if (telemetry.averageFuelEconomy > 0) telemetry.averageFuelEconomy
                else lastReading.averageFuelEconomy
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label("ENGINE TEMP")
                    Spacer(Modifier.height(6.dp))
                    BigValue(if (telemetry.engineTempC != 0) "${telemetry.engineTempC}" else "--",
                        "°C", 34)
                }
                Box(Modifier.width(1.dp).height(56.dp).background(JupiterColors.Outline))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Label("BATTERY")
                    Spacer(Modifier.height(6.dp))
                    BigValue(if (volt > 0) "%.1f".format(volt) else "--", "V", 34)
                }
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(JupiterColors.Outline))
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label("RANGE")
                    Spacer(Modifier.height(6.dp))
                    BigValue(if (dte > 0) "$dte" else "--", "km", 34)
                }
                Box(Modifier.width(1.dp).height(56.dp).background(JupiterColors.Outline))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Label("AVG ECONOMY")
                    Spacer(Modifier.height(6.dp))
                    BigValue(if (econ > 0) "$econ" else "--", "km/L", 34)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        ColdStartCardV2()
        Spacer(Modifier.height(10.dp))
    }
}

/** Full-screen speed/throttle charts, opened by tapping the LIVE SPEED card. */
@Composable
fun LiveGraphScreen(
    telemetry: Telemetry,
    onBack: () -> Unit,
) {
    val liveSpeeds by RideStore.liveSpeeds.collectAsState()
    val liveThrottles by RideStore.liveThrottles.collectAsState()
    val rides by RideStore.rides.collectAsState()
    val recent = rides.firstOrNull()
    val speeds = if (liveSpeeds.isNotEmpty()) liveSpeeds
        else if (!telemetry.connected) recent?.speedSamples.orEmpty() else emptyList()
    val throttles = if (liveThrottles.isNotEmpty()) liveThrottles
        else if (!telemetry.connected) recent?.throttleSamples.orEmpty() else emptyList()
    val rideTop by RideStore.liveTopSpeed.collectAsState()
    val allTimeTop by RideStore.allTimeTopSpeed.collectAsState()

    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back",
                        tint = JupiterColors.OnSurface)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label("SPEED & THROTTLE")
                    Text("Live graph", fontSize = 26.sp, fontWeight = FontWeight.Medium,
                        color = JupiterColors.OnSurface)
                }
                Spacer(Modifier.size(48.dp))
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                RedCard(bar = true) {
                    Label("CURRENT SPEED")
                    Spacer(Modifier.height(8.dp))
                    BigValue(
                        if (telemetry.connected && telemetry.speedKmh > 0) "${telemetry.speedKmh}"
                        else "--", "km/h", 44)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (telemetry.tripMileageKmpl > 0)
                            "Ride top $rideTop km/h · All-time best $allTimeTop km/h" +
                                " · Trip mileage ${telemetry.tripMileageKmpl} km/L"
                        else "Ride top $rideTop km/h · All-time best $allTimeTop km/h",
                        fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                }
                Spacer(Modifier.height(10.dp))
                LineGraphCard("SPEED · KM/H", speeds, 120, JupiterColors.Red, 190)
                Spacer(Modifier.height(10.dp))
                LineGraphCard("THROTTLE · %", throttles, 100, JupiterColors.Accent, 150)
                Spacer(Modifier.height(110.dp))
            }
        }
    }
}

@Composable
private fun LineGraphCard(
    title: String,
    samples: List<Int>,
    ceiling: Int,
    color: Color,
    height: Int,
) {
    RedCard(bar = true) {
        Label(title)
        Spacer(Modifier.height(10.dp))
        Canvas(Modifier.fillMaxWidth().height(height.dp)) {
            for (i in 1..3) {
                val y = size.height * i / 4f
                drawLine(JupiterColors.High.copy(alpha = 0.4f),
                    Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            if (samples.size > 1) {
                val max = (samples.maxOrNull() ?: 1).coerceAtLeast(1).coerceAtMost(ceiling).toFloat()
                val step = size.width / (samples.size - 1)
                for (i in 0 until samples.size - 1) {
                    val y0 = size.height - samples[i].coerceAtMost(ceiling) / max * size.height
                    val y1 = size.height - samples[i + 1].coerceAtMost(ceiling) / max * size.height
                    drawLine(color, Offset(i * step, y0), Offset((i + 1) * step, y1),
                        strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                }
            } else {
                // A quiet baseline instead of an empty card when no ride yet.
                drawLine(color.copy(alpha = 0.35f),
                    Offset(0f, size.height * 0.85f), Offset(size.width, size.height * 0.85f),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("${samples.size} samples · latest ${samples.lastOrNull() ?: 0}",
            fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
    }
}

// ------------------------------------------------------------------- RIDE

@Composable
fun RideScreenV2(
    telemetry: Telemetry,
    lastReading: com.jupiterconnect.session.LastReading,
    instruction: NavInstruction?,
    activeTab: Int?,
    onTab: (Int) -> Unit,
    onSettings: () -> Unit,
) {
    JupiterShell("Ride", "CURRENT TRIP", activeTab, onTab, onSettings) {
        Spacer(Modifier.height(4.dp))
        RedCard(bar = true) {
            Label(if (instruction == null) "NO ACTIVE ROUTE" else "NAVIGATION")
            Spacer(Modifier.height(8.dp))
            Text(if (instruction == null)
                "Start navigation in Google Maps or Mappls"
                else instruction.displayLine,
                fontSize = 15.sp, color = JupiterColors.OnSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column {
                    Label("DISTANCE")
                    BigValue(if (instruction != null && instruction.distanceMeters >= 0)
                        "${instruction.distanceMeters}" else "--", "m", 30)
                }
                Column {
                    Label("EST. TIME")
                    BigValue(if (instruction != null && instruction.etaMinutes > 0)
                        "${instruction.etaMinutes}" else "--", "min", 30)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val tiles = listOf(
            "SPEED" to "${telemetry.speedKmh} km/h",
            "RPM" to "${telemetry.rpm}",
            "RANGE" to "${telemetry.distanceToEmptyKm} km",
            "FUEL" to "${telemetry.fuelBars}/6",
            "TRIP MILEAGE" to "${telemetry.tripMileageKmpl} km/L",
            "ENG TEMP" to "${telemetry.engineTempC} °C",
        )
        // One card, hairline dividers — six figures read as one instrument
        // panel instead of six competing containers.
        RedCard {
            tiles.chunked(3).forEachIndexed { rowIndex, row ->
                if (rowIndex > 0) {
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(JupiterColors.Outline))
                    Spacer(Modifier.height(14.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    row.forEachIndexed { colIndex, (label, value) ->
                        if (colIndex > 0) {
                            Box(Modifier.width(1.dp).height(40.dp).background(JupiterColors.Outline))
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            TileLabel(label)
                            Spacer(Modifier.height(6.dp))
                            Text(value, style = NumberStyle, fontSize = 17.sp,
                                maxLines = 1, softWrap = false,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                color = JupiterColors.OnSurface)
                        }
                        if (colIndex < row.lastIndex) Spacer(Modifier.width(10.dp))
                    }
                }
            }
        }
        // Traffic/cluster-info screens moved to future development (PLAN.md).
        Spacer(Modifier.height(18.dp))
        Label("STATS")
        Spacer(Modifier.height(10.dp))
        RedCard { VehicleDetailsRows(telemetry, lastReading) }
        // Navigation mirroring is a setting, not trip data: it lives in More
        // with the other toggles so this tab stays about the current ride.
    }
}

// ------------------------------------------------------------------ RIDES

@Composable
fun RidesScreenV2(
    rides: List<Ride>,
    activeTab: Int?,
    onTab: (Int) -> Unit,
    onSettings: () -> Unit,
    onViewAll: () -> Unit,
    initialExpandedRideId: Long? = null,
) {
    val total = rides.sumOf { it.distanceKm }
    val top = rides.maxOfOrNull { it.topSpeedKmh } ?: 0
    val fills by FuelLogStore.fills.collectAsState()
    val fuelMonths = remember(fills) { FuelLogStore.monthly() }
    val lastOdo by RideStore.lastReading.collectAsState()
    var expandedId by remember { mutableStateOf(initialExpandedRideId) }
    // A widget tap sets the target after first composition, so react to it.
    LaunchedEffect(initialExpandedRideId) {
        if (initialExpandedRideId != null) expandedId = initialExpandedRideId
    }
    var selectedBar by remember { mutableStateOf<Int?>(null) }
    // Cloud status lives in More, below Log out; the Rides header stays a
    // plain section title so the metrics read as the content of the tab.
    JupiterShell("Rides", "YOUR RIDES", activeTab, onTab, onSettings) {
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RedCard(modifier = Modifier.weight(1f)) {
                Label("RECORDED")
                BigValue("%.1f".format(total), "km", 32)
                Text("${rides.size} rides", fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant)
            }
            RedCard(modifier = Modifier.weight(1f)) {
                Label("TOP")
                BigValue("$top", "km/h", 32)
                Text("Best recorded", fontSize = 13.sp,
                    color = JupiterColors.OnSurfaceVariant)
            }
        }
        Spacer(Modifier.height(10.dp))
        // Compact estimate with no explanation copy; uses cloud odo when the
        // bike has not been linked today.
        RedCard {
            Text("CARBON ESTIMATE  ${"%.1f".format(RideStore.carbonSavedKg)} kg",
                fontSize = 13.sp, fontWeight = FontWeight.Medium,
                color = JupiterColors.OnSurface)
        }
        // Eco Saver is logged from the cluster's own Eco/Power telemetry and
        // backed up with the other metrics; there is no BLE frame to decode.
        val ecoSaver by com.jupiterconnect.session.EcoSaverStore.snapshotFlow.collectAsState()
        if (ecoSaver.seconds > 0L || ecoSaver.km > 0.0) {
            Spacer(Modifier.height(10.dp))
            RedCard {
                Label("ECO SAVER FUEL MODE")
                Spacer(Modifier.height(6.dp))
                Text(
                    "${ecoSaver.seconds / 3600}h ${(ecoSaver.seconds % 3600) / 60}m  ·  " +
                        "%.1f km  ·  %.1f L saved".format(ecoSaver.km, ecoSaver.litresSaved),
                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    color = JupiterColors.OnSurface,
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        if (rides.isEmpty()) {
            RedCard { Text("No rides saved yet.", color = JupiterColors.OnSurfaceVariant, fontSize = 13.sp) }
        }
        Spacer(Modifier.height(18.dp))
        Label("HISTORY · LAST 6 MONTHS")
        Spacer(Modifier.height(10.dp))
        val months = remember(rides, fuelMonths, lastOdo.odometerKm, RideStore.lastRideOdoKm) {
            val fmt = java.text.DateFormatSymbols().shortMonths
            val now = System.currentTimeMillis()
            val kmByKey = monthlyDistanceKm(
                rides = rides,
                fuelMonths = fuelMonths,
                currentOdometerKm = lastOdo.odometerKm,
                nowMs = now,
                lastRideOdoKm = RideStore.lastRideOdoKm,
            )
            // Old months use fuel-fill kilometres; months with stored rides use
            // their odometer spans, plus the live odo tail for the current one.
            lastMonthKeys(6, now).map { key ->
                Triple(fmt[key % 100], kmByKey[key] ?: 0.0, key)
            }
        }
        RedCard {
            val maxKm = months.maxOf { it.second }.coerceAtLeast(0.1)
            // Three fixed-height zones per month: value, bar, label. Because
            // every column is the same height, all bars share one baseline and
            // every month keeps its label — including the tall Jul/Aug bars,
            // which used to push their labels out of the fixed-height row.
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom) {
                months.forEachIndexed { i, (label, km) ->
                    val isSelected = selectedBar == i
                    val barHeight = (maxOf(2.0, km / maxKm * 80.0)).dp
                    // A fixed column width is essential: fillMaxWidth inside
                    // an unbounded Row column made every month take the full
                    // card width, so only the first bar was visible.
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(40.dp).clickable {
                            selectedBar = if (isSelected) null else i
                        }) {
                        Box(Modifier.fillMaxWidth().height(18.dp),
                            contentAlignment = Alignment.BottomCenter) {
                            if (isSelected) Text("%.0f km".format(km), fontSize = 10.sp,
                                color = JupiterColors.Accent, maxLines = 1, softWrap = false)
                        }
                        // Bottom-centred inside a full-height slot: the bar
                        // grows upward from a common baseline.
                        Box(Modifier.width(18.dp).height(80.dp),
                            contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.fillMaxWidth().height(barHeight)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (isSelected) JupiterColors.Accent
                                    else if (km > 0) JupiterColors.Red else JupiterColors.High))
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth().height(14.dp),
                            contentAlignment = Alignment.TopCenter) {
                            Text(label, fontSize = 9.sp,
                                color = if (isSelected) JupiterColors.Accent
                                else JupiterColors.OnSurfaceVariant,
                                maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        // The Rides tab shows only the two newest rides; "View all" opens a
        // dedicated screen with the rest.
        rides.take(2).forEach { r ->
            Spacer(Modifier.height(10.dp))
            val expanded = expandedId == r.startedAt
            RedCard(modifier = Modifier.clickable {
                expandedId = if (expanded) null else r.startedAt
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconCircle(Icons.Rounded.TwoWheeler, "Ride")
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.dateLabel, fontSize = 15.sp, color = JupiterColors.OnSurface)
                        Text(r.rideKind,
                            fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    }
                    Text("%.1f km".format(r.distanceKm), fontSize = 18.sp,
                        fontWeight = FontWeight.Medium, color = JupiterColors.Accent)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("AVG %.0f".format(r.avgSpeedKmh), fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    Text("TOP ${r.topSpeedKmh}", fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    Text("MIN ${r.durationMin}", fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    if (r.tripMileageKmpl > 0) {
                        Text("MILEAGE ${r.tripMileageKmpl} km/L", fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    }
                }
                if (expanded) {
                    Spacer(Modifier.height(12.dp))
                    Text("Idle ${r.idleMin} min · Max ${r.topSpeedKmh} km/h",
                        fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    val samples = r.speedSamples
                    val thr = r.throttleSamples
                    if (samples.size > 1) {
                        Label("SPEED")
                        Canvas(Modifier.fillMaxWidth().height(56.dp)) {
                            val max = (samples.maxOrNull() ?: 1).coerceAtLeast(1)
                            val step = size.width / (samples.size - 1)
                            for (i in 0 until samples.size - 1) {
                                drawLine(JupiterColors.Red,
                                    Offset(i * step, size.height - samples[i].toFloat() / max * size.height),
                                    Offset((i + 1) * step, size.height - samples[i + 1].toFloat() / max * size.height),
                                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                            }
                        }
                        if (thr.size > 1) {
                            Spacer(Modifier.height(8.dp))
                            Label("THROTTLE")
                            Canvas(Modifier.fillMaxWidth().height(56.dp)) {
                                val step = size.width / (thr.size - 1)
                                for (i in 0 until thr.size - 1) {
                                    drawLine(JupiterColors.Accent,
                                        Offset(i * step, size.height - thr[i].toFloat() / 100f * size.height),
                                        Offset((i + 1) * step, size.height - thr[i + 1].toFloat() / 100f * size.height),
                                        strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                                }
                            }
                        }
                    } else {
                        Text("No graph data recorded for this ride", fontSize = 12.sp,
                            color = JupiterColors.OnSurfaceVariant)
                    }
                }
            }
        }
        if (rides.size > 2) {
            Spacer(Modifier.height(10.dp))
            SecondaryButton("View all ${rides.size} rides", onViewAll, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(18.dp))
        AnalyticsCards(rides, fills)
    }
}

/** One expandable ride card, shared by the Rides tab and the All rides screen. */
@Composable
private fun RideCard(r: Ride, expanded: Boolean, onToggle: () -> Unit) {
    RedCard(modifier = Modifier.clickable { onToggle() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconCircle(Icons.Rounded.TwoWheeler, "Ride")
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(r.dateLabel, fontSize = 15.sp, color = JupiterColors.OnSurface)
                Text(r.rideKind, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
            }
            Text("%.1f km".format(r.distanceKm), fontSize = 18.sp,
                fontWeight = FontWeight.Medium, color = JupiterColors.Accent)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("AVG %.0f".format(r.avgSpeedKmh), fontSize = 12.sp,
                color = JupiterColors.OnSurfaceVariant)
            Text("TOP ${r.topSpeedKmh}", fontSize = 12.sp,
                color = JupiterColors.OnSurfaceVariant)
            Text("MIN ${r.durationMin}", fontSize = 12.sp,
                color = JupiterColors.OnSurfaceVariant)
            if (r.tripMileageKmpl > 0) {
                Text("MILEAGE ${r.tripMileageKmpl} km/L", fontSize = 12.sp,
                    color = JupiterColors.OnSurfaceVariant)
            }
        }
        if (expanded) {
            Spacer(Modifier.height(12.dp))
            val eco = RideAnalytics.ecoScore(r)
            Text("Idle ${r.idleMin} min · Eco ${eco.score}/100",
                fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            val samples = r.speedSamples
            val thr = r.throttleSamples
            if (samples.size > 1) {
                Label("SPEED")
                Canvas(Modifier.fillMaxWidth().height(56.dp)) {
                    val max = (samples.maxOrNull() ?: 1).coerceAtLeast(1)
                    val step = size.width / (samples.size - 1)
                    for (i in 0 until samples.size - 1) {
                        drawLine(JupiterColors.Red,
                            Offset(i * step, size.height - samples[i].toFloat() / max * size.height),
                            Offset((i + 1) * step, size.height - samples[i + 1].toFloat() / max * size.height),
                            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    }
                }
                if (thr.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Label("THROTTLE")
                    Canvas(Modifier.fillMaxWidth().height(56.dp)) {
                        val step = size.width / (thr.size - 1).coerceAtLeast(1)
                        for (i in 0 until thr.size - 1) {
                            drawLine(JupiterColors.Accent,
                                Offset(i * step, size.height - thr[i].toFloat() / 100f * size.height),
                                Offset((i + 1) * step, size.height - thr[i + 1].toFloat() / 100f * size.height),
                                strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                }
            } else {
                Text("No graph data recorded for this ride", fontSize = 12.sp,
                    color = JupiterColors.OnSurfaceVariant)
            }
        }
    }
}

/** All the personal analytics live together here, with trend-only caveats. */
@Composable
private fun AnalyticsCards(rides: List<Ride>, fills: List<com.jupiterconnect.session.FuelFill>) {
    val etaSessions = RideStore.navEtaSamples().size
    val factor = RideAnalytics.personalEtaFactor(RideStore.navEtaSamples(), rides)
    val etaRides = rides.count { it.mapsEtaMinutes > 0 }
    val trend = remember(fills) { RideAnalytics.mileageTrend(fills) }
    val latest = rides.firstOrNull()
    val eco = remember(rides) { latest?.let { RideAnalytics.ecoScore(it) } }
    val lastReading by RideStore.lastReading.collectAsState()
    val advice = remember(rides, lastReading.odometerKm) {
        RideAnalytics.serviceAdvice(rides, lastReading.odometerKm)
    }
    val cloudMaintenance by CloudGarageStore.maintenance.collectAsState()
    val cloudOdometer by CloudGarageStore.odometerKm.collectAsState()
    val nextService = remember(cloudMaintenance, cloudOdometer) {
        nextServiceFromRecords(cloudMaintenance, cloudOdometer)
    }
    val anomalies by ClusterRepository.anomalyNotes.collectAsState()

    Label("PERSONAL ETA")
    Spacer(Modifier.height(8.dp))
    RedCard {
        BigValue("%.2f".format(factor), "× Maps", 26)
        Text(if (etaSessions >= 5)
                "From $etaSessions completed navigation sessions · applied to cluster arrival"
             else "From $etaSessions sessions · $etaRides older rides · need 5 sessions",
            fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
    }
    Spacer(Modifier.height(10.dp))
    Label("MILEAGE TREND")
    Spacer(Modifier.height(8.dp))
    RedCard {
        if (trend == null) {
            Text("Need 8+ filled km/L readings for a trend",
                fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
        } else {
            BigValue("%.1f".format(trend.ewma), "km/L", 26)
            Text("Band %.1f–%.1f km/L · ${trend.samples} real fills (~6 months)".format(
                trend.low, trend.high), fontSize = 11.sp,
                color = JupiterColors.OnSurfaceVariant)
            if (trend.drop) {
                Spacer(Modifier.height(6.dp))
                Text("Latest fill dropped below the band — check tyre pressure or air filter",
                    fontSize = 11.sp, color = JupiterColors.Error)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Label("ECO SCORE")
    Spacer(Modifier.height(8.dp))
    RedCard {
        BigValue(if (eco != null) "${eco!!.score}" else "--", "/100", 26)
        if (eco != null) {
            Text("Hard launches ${eco!!.hardLaunches} · heavy throttle %.0f%% · idle %.0f%%".format(
                eco!!.heavyThrottleShare * 100, eco!!.idleShare * 100),
                fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
        }
        Text("Latest ride", fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
    }
    Spacer(Modifier.height(10.dp))
    Label("SERVICE TIMING")
    Spacer(Modifier.height(8.dp))
    RedCard {
        val kmLeft = nextService.kmLeft ?: advice.suggestedKm
        BigValue("$kmLeft", "km left", 26)
    }
    Spacer(Modifier.height(10.dp))
    Label("CHECKS")
    Spacer(Modifier.height(8.dp))
    RedCard {
        if (anomalies.isBlank()) {
            Text("No battery or temperature flags", fontSize = 12.sp,
                color = JupiterColors.OnSurfaceVariant)
        } else {
            Text(anomalies, fontSize = 12.sp, color = JupiterColors.Error)
        }
    }
}

/** Full list of saved rides, opened by the Rides tab's "View all" button. */
@Composable
fun AllRidesScreen(rides: List<Ride>, onBack: () -> Unit) {
    var expandedId by remember { mutableStateOf<Long?>(null) }
    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = JupiterMetrics.Screen,
                    vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back",
                        tint = JupiterColors.OnSurface)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label("SAVED ON THIS PHONE")
                    Text("All rides", fontSize = 28.sp, fontWeight = FontWeight.SemiBold,
                        color = JupiterColors.OnSurface)
                }
                Spacer(Modifier.size(48.dp))
            }
            Column(Modifier.padding(horizontal = JupiterMetrics.Screen)) {
                Text("${rides.size} rides · ${"%.1f".format(rides.sumOf { it.distanceKm })} km",
                    fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                rides.forEach { r ->
                    Spacer(Modifier.height(10.dp))
                    RideCard(r, expandedId == r.startedAt) {
                        expandedId = if (expandedId == r.startedAt) null else r.startedAt
                    }
                }
                Spacer(Modifier.height(110.dp))
            }
        }
    }
}

// ------------------------------------------------------------------- FIND

// Find lives in FindScreen.kt: the BLE "Find my cluster" card is gone because
// the dash is unreachable with the ignition off.
// ---------------------------------------------------------------- DEVICES

// ------------------------------------------------------------------- MORE

@Composable
private fun DevicesContent(
    devices: List<ScannedDevice>,
    rememberedAddress: String?,
    bluetoothOn: Boolean,
    bleReady: Boolean,
    onEnableBluetooth: () -> Unit,
    onScan: () -> Unit,
    onConnect: (String) -> Unit,
    onForget: () -> Unit,
    onShowAllDevices: () -> Unit,
) {
    var connectResult by remember { mutableStateOf("") }
    val driving by ClusterRepository.drivingMode.collectAsState()
    val link by ClusterRepository.telemetry.collectAsState()
    // A phone with Bluetooth off has no nearby devices: stale results from a
    // previous scan must not linger in the list.
    val visibleDevices = if (bluetoothOn) devices else emptyList()
    fun connect(address: String?, name: String = "the bike") {
        connectResult = when {
            !bleReady -> "Grant Bluetooth permissions first (More → Settings)"
            !bluetoothOn -> "Turn on Bluetooth first"
            !driving -> "Turn on Driving mode (bike icon on Home) first"
            address == null -> "No device remembered"
            else -> {
                onConnect(address)
                "Connecting to $name..."
            }
        }
    }
    RedCard(bar = true) {
        Label("LAST CONNECTED")
        Spacer(Modifier.height(8.dp))
        Text(rememberedAddress ?: "No device remembered", fontSize = 18.sp,
            fontWeight = FontWeight.Medium, color = JupiterColors.OnSurface)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Reconnect", {
                // Prefer the discovered cluster (TVSHD...) over a stale
                // remembered TVSBT audio device.
                val cluster = devices.firstOrNull { it.isCluster }
                connect(cluster?.address ?: rememberedAddress,
                    cluster?.name ?: "the bike")
            }, Modifier.weight(1f))
            SecondaryButton("Forget", onForget, Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(18.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Label("NEARBY")
        Text("${visibleDevices.size} FOUND", fontSize = 11.sp, color = JupiterColors.Accent,
            letterSpacing = 2.sp)
    }
    Spacer(Modifier.height(10.dp))
    RedCard {
        if (visibleDevices.isEmpty()) {
            Text(if (bluetoothOn) "No devices found. Tap Scan."
                 else "Bluetooth is off - turn it on to see nearby devices",
                fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant)
        }
        visibleDevices.take(3).forEachIndexed { i, d ->
            if (i > 0) Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(JupiterColors.High)
                    .clickable { connect(d.address, d.name) }
                    .padding(10.dp),
            ) {
                IconCircle(
                    if (d.name.contains("JBL", true)) Icons.Rounded.Headphones
                    else if (d.isCluster) Icons.Rounded.TwoWheeler
                    else Icons.Rounded.Bluetooth,
                    "Device",
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.name, fontSize = 14.sp, color = JupiterColors.OnSurface)
                    Text(d.address, fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
                }
                Text("${d.rssi} dBm", fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
            }
        }
        // Only three nearby results belong in More; the rest live on their own
        // screen so this tab stays short.
        if (visibleDevices.size > 3) {
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Show more (${visibleDevices.size - 3})", onShowAllDevices,
                Modifier.fillMaxWidth())
        }
        if (connectResult.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(connectResult, fontSize = 11.sp, color = JupiterColors.Accent)
        }
        val err = link.error
        if (!err.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text("Link: $err", fontSize = 11.sp, color = JupiterColors.Error)
        }
    }
    Spacer(Modifier.height(10.dp))
    // Reflect the real adapter state, refreshed whenever the user taps Scan or
    // Find my cluster. When it is off, tapping the row offers to turn it on.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = if (bluetoothOn) Modifier else Modifier.clickable { onEnableBluetooth() },
    ) {
        IconCircle(Icons.Rounded.Bluetooth, "Bluetooth status")
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (bluetoothOn) "Bluetooth is on" else "Bluetooth is off",
                fontSize = 14.sp, color = JupiterColors.OnSurface)
            if (!bluetoothOn) Text("Tap to turn it on", fontSize = 11.sp,
                color = JupiterColors.Error)
        }
        Icon(
            if (bluetoothOn) Icons.Rounded.Check else Icons.Rounded.ChevronRight,
            "Bluetooth status",
            modifier = Modifier.size(20.dp),
            tint = if (bluetoothOn) JupiterColors.Accent else JupiterColors.Error,
        )
    }
    Spacer(Modifier.height(10.dp))
    PrimaryButton("Scan for devices", onScan, Modifier.fillMaxWidth())
}

/** Full nearby list reached from "Show more" in More. */
@Composable
fun AllDevicesScreen(
    devices: List<ScannedDevice>,
    onConnect: (String) -> Unit,
    onBack: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = JupiterMetrics.Screen,
                    vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back",
                        tint = JupiterColors.OnSurface)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label("NEARBY DEVICES")
                    Text("${devices.size} found", fontSize = 28.sp,
                        fontWeight = FontWeight.SemiBold, color = JupiterColors.OnSurface)
                }
                Spacer(Modifier.size(48.dp))
            }
            Column(Modifier.padding(horizontal = JupiterMetrics.Screen)) {
                RedCard {
                    if (devices.isEmpty()) {
                        Text("No devices found. Go back and tap Scan.", fontSize = 13.sp,
                            color = JupiterColors.OnSurfaceVariant)
                    }
                    devices.forEachIndexed { i, d ->
                        if (i > 0) Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(JupiterColors.High)
                                .clickable { onConnect(d.address) }
                                .padding(10.dp),
                        ) {
                            IconCircle(
                                if (d.name.contains("JBL", true)) Icons.Rounded.Headphones
                                else if (d.isCluster) Icons.Rounded.TwoWheeler
                                else Icons.Rounded.Bluetooth,
                                "Device",
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(d.name, fontSize = 14.sp, color = JupiterColors.OnSurface)
                                Text(d.address, fontSize = 11.sp,
                                    color = JupiterColors.OnSurfaceVariant)
                            }
                            Text("${d.rssi} dBm", fontSize = 11.sp,
                                color = JupiterColors.OnSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.height(48.dp))
        }
    }
}

/** Daily-use controls: rider greeting and overspeed alert. */
@Composable
private fun DailyControlsContent(
    onPickPhoto: () -> Unit,
) {
    RedCard(bar = true) {
        Label("RIDER GREETING")
        Spacer(Modifier.height(8.dp))
        val name by ClusterRepository.riderName.collectAsState()
        val showName by ClusterRepository.riderNameEnabled.collectAsState()
        val photoReady by ClusterRepository.riderPhotoReady.collectAsState()
        val photoVersion by ClusterRepository.riderPhotoVersion.collectAsState()
        val riderPhotoContext = LocalContext.current
        val riderPhoto = remember(photoVersion, photoReady) {
            val file = File(riderPhotoContext.filesDir, "rider_profile.jpg")
            if (photoReady && file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() else null
        }
        OutlinedTextField(
            value = name,
            onValueChange = { ClusterRepository.setRiderName(it) },
            label = { Text("Name shown on the dash") },
            singleLine = true,
            shape = RoundedCornerShape(JupiterMetrics.Button),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        SecondaryButton(
            if (photoReady) "Change rider photo" else "Add rider photo",
            onPickPhoto, Modifier.fillMaxWidth())
        riderPhoto?.let { photo ->
            Spacer(Modifier.height(8.dp))
            Image(
                bitmap = photo,
                contentDescription = "Rider photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(80.dp).clip(CircleShape),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Send greeting on connect", Modifier.weight(1f), fontSize = 13.sp,
                color = JupiterColors.OnSurface)
            JSwitch(
                checked = showName,
                onCheckedChange = { ClusterRepository.setRiderNameEnabled(it) },
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    RedCard {
        Label("OVERSPEED ALERT")
        Spacer(Modifier.height(8.dp))
        val alert by ClusterRepository.highSpeedAlert.collectAsState()
        val limit by ClusterRepository.highSpeedAlertSpeed.collectAsState()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Enable Speed Alerts", Modifier.weight(1f), fontSize = 13.sp,
                color = JupiterColors.OnSurface)
            JSwitch(
                checked = alert,
                onCheckedChange = { ClusterRepository.setHighSpeedAlert(it) },
            )
        }
        Spacer(Modifier.height(10.dp))
        Text("Alert set at $limit km/h", fontSize = 13.sp, color = JupiterColors.OnSurface)
        Slider(
            value = limit.toFloat(),
            onValueChange = { ClusterRepository.setHighSpeedAlertSpeed(kotlin.math.round(it).toInt()) },
            valueRange = 40f..80f,
            steps = 40, // every km/h from 40 to 80
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("40", fontSize = 10.sp, color = JupiterColors.OnSurfaceVariant)
            Text("60", fontSize = 10.sp, color = JupiterColors.OnSurfaceVariant)
            Text("80", fontSize = 10.sp, color = JupiterColors.OnSurfaceVariant)
        }
    }
}

/** Static device/cloud information, after the cluster controls. */
@Composable
private fun SettingsCard(email: String?, notificationAccess: Boolean) {
    RedCard {
        Label("CLUSTER")
        Spacer(Modifier.height(10.dp))
        listOf("Model" to "Jupiter 125", "Protocol" to "SmartXonnect BLE",
            "Link" to if (notificationAccess) "Ready" else "Needs access").forEach { (k, v) ->
            Row(Modifier.padding(vertical = 4.dp)) {
                Text(k, Modifier.weight(1f), fontSize = 13.sp,
                    color = JupiterColors.OnSurfaceVariant)
                Text(v, fontSize = 13.sp,
                    color = if (k == "Link") JupiterColors.Accent else JupiterColors.OnSurface)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    RedCard(bar = true) {
        Label("CLOUD SYNC")
        Spacer(Modifier.height(8.dp))
        Text(email ?: "Not signed in", fontSize = 15.sp, color = JupiterColors.OnSurface)
    }
}

/** Permissions stay above the Log out button at the very bottom. */
@Composable
private fun PermissionsCard(
    notificationAccess: Boolean,
    bleReady: Boolean,
    contactsGranted: Boolean,
    callLogGranted: Boolean,
    onNotificationAccess: () -> Unit,
) {
    RedCard {
        Label("PERMISSIONS")
        Spacer(Modifier.height(12.dp))
        listOf(
            Triple(Icons.Rounded.Bluetooth, "Bluetooth connect and scan", bleReady),
            Triple(Icons.Rounded.LocationOn, "Location", true),
            Triple(Icons.Rounded.Notifications, "Notifications", true),
            Triple(Icons.Rounded.NotificationsActive, "Notification access", notificationAccess),
            Triple(Icons.Rounded.Person, "Contacts (caller names)", contactsGranted),
            Triple(Icons.Rounded.Call, "Call log (missed calls)", callLogGranted),
        ).forEach { (icon, name, ok) ->
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconCircle(icon, name)
                Spacer(Modifier.width(12.dp))
                Text(name, Modifier.weight(1f), fontSize = 14.sp,
                    color = JupiterColors.OnSurface)
                if (ok) Icon(Icons.Rounded.Check, "Granted",
                    modifier = Modifier.size(20.dp), tint = JupiterColors.Accent)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Notification access", fontSize = 13.sp, color = JupiterColors.Accent,
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(JupiterMetrics.Chip))
                .clickable { onNotificationAccess() }
                .padding(vertical = 12.dp))
    }
}

/** One shared add form, used by the More card and the full-screen list. */
@Composable
private fun IssueForm() {
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var severity by remember { mutableStateOf("medium") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = title,
        onValueChange = { title = it },
        label = { Text("Issue for next service") },
        singleLine = true,
        shape = RoundedCornerShape(JupiterMetrics.Button),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("low", "medium", "high").forEach { level ->
            ChoiceChip(level.uppercase(), severity == level,
                { severity = level }, Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = notes,
        onValueChange = { notes = it },
        label = { Text("Details (optional)") },
        maxLines = 2,
        shape = RoundedCornerShape(JupiterMetrics.Button),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(10.dp))
    PrimaryButton("Add issue", {
        if (busy || title.isBlank()) return@PrimaryButton
        busy = true
        scope.launch {
            val token = SupabaseClient.currentToken()
            if (token == null) {
                message = "Sign in first"
            } else {
                val live = RideStore.lastReading.value.odometerKm
                val odo = if (live > 0) live else CloudGarageStore.odometerKm.value
                val error = CloudGarageStore.addIssue(
                    token, title, notes, severity, odo.toInt())
                if (error == null) {
                    title = ""
                    notes = ""
                    message = "Saved for the next service"
                } else {
                    message = "Could not save: ${error.take(60)}"
                }
            }
            busy = false
        }
    }, Modifier.fillMaxWidth())
    if (message.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        Text(message, fontSize = 12.sp, color = JupiterColors.Accent)
    }
}

@Composable
private fun IssueRow(issue: ServiceIssue, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        verticalAlignment = Alignment.Top,
    ) {
        IconCircle(Icons.Rounded.Info, "Service issue")
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(issue.title, fontSize = 14.sp, color = JupiterColors.OnSurface)
            if (issue.notes.isNotBlank()) {
                Text(issue.notes, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
            }
            Text("${issue.severity} · ${issue.status} · ${issue.atLabel}",
                fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
        }
        Icon(Icons.Rounded.ChevronRight, "Issue options",
            modifier = Modifier.size(20.dp), tint = JupiterColors.OnSurfaceVariant)
    }
}

/**
 * Tap popup for one issue. "Mark resolved" deletes the issue (cloud row +
 * local list) via [CloudGarageStore.resolveIssue]; failures keep the popup
 * open with the reason so a tap can never silently lose track of an issue.
 */
@Composable
private fun IssueOptionsDialog(issue: ServiceIssue, onDismiss: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = JupiterColors.High,
        title = {
            Text(issue.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                color = JupiterColors.OnSurface)
        },
        text = {
            Column {
                if (issue.notes.isNotBlank()) {
                    Text(issue.notes, fontSize = 14.sp, color = JupiterColors.OnSurface)
                    Spacer(Modifier.height(8.dp))
                }
                val meta = buildString {
                    append("${issue.severity} · ${issue.status}")
                    if (issue.atLabel.isNotBlank()) append(" · ${issue.atLabel}")
                    issue.odometerKm?.let { append(" · $it km") }
                }
                Text(meta, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, fontSize = 12.sp, color = JupiterColors.Accent)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    error = ""
                    scope.launch {
                        val token = SupabaseClient.currentToken()
                        if (token == null) {
                            error = "Sign in first"
                        } else {
                            val failure = CloudGarageStore.resolveIssue(token, issue)
                            if (failure == null) {
                                onDismiss()
                                return@launch
                            }
                            error = "Could not resolve: ${failure.take(80)}"
                        }
                        busy = false
                    }
                },
            ) {
                Text(if (busy) "Resolving…" else "Mark resolved",
                    color = JupiterColors.Accent, fontSize = 14.sp)
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("Close", color = JupiterColors.OnSurfaceVariant, fontSize = 14.sp)
            }
        },
    )
}

/** Quick-add in More: at most two rows, with a Show more for the rest. */
@Composable
private fun ServiceIssuesCard(onShowAll: () -> Unit) {
    val issues by CloudGarageStore.issues.collectAsState()
    var selected by remember { mutableStateOf<ServiceIssue?>(null) }
    RedCard {
        Label("SERVICE ISSUES TO REPORT")
        Spacer(Modifier.height(12.dp))
        IssueForm()
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(JupiterColors.Outline))
        Spacer(Modifier.height(14.dp))
        if (issues.isEmpty()) {
            Text("No issues reported yet.", fontSize = 13.sp,
                color = JupiterColors.OnSurfaceVariant)
        } else {
            issues.take(2).forEachIndexed { i, issue ->
                if (i > 0) Spacer(Modifier.height(12.dp))
                IssueRow(issue) { selected = issue }
            }
            if (issues.size > 2) {
                Spacer(Modifier.height(12.dp))
                SecondaryButton("Show more (${issues.size - 2} more)", onShowAll,
                    Modifier.fillMaxWidth())
            }
        }
    }
    selected?.let { issue ->
        IssueOptionsDialog(issue, onDismiss = { selected = null })
    }
}

/** Full-screen list reached from Show more; adding here writes to the cloud. */
@Composable
fun AllServiceIssuesScreen(onBack: () -> Unit) {
    val issues by CloudGarageStore.issues.collectAsState()
    var selected by remember { mutableStateOf<ServiceIssue?>(null) }
    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = JupiterMetrics.Screen,
                    vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back",
                        tint = JupiterColors.OnSurface)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label("NEXT SERVICE")
                    Text("Service issues", fontSize = 28.sp,
                        fontWeight = FontWeight.SemiBold, color = JupiterColors.OnSurface)
                }
                Spacer(Modifier.size(48.dp))
            }
            Column(Modifier.padding(horizontal = JupiterMetrics.Screen)) {
                RedCard { IssueForm() }
                Spacer(Modifier.height(10.dp))
                if (issues.isEmpty()) {
                    RedCard {
                        Text("Nothing to report yet.", fontSize = 13.sp,
                            color = JupiterColors.OnSurfaceVariant)
                    }
                } else {
                    issues.forEach { issue ->
                        RedCard { IssueRow(issue) { selected = issue } }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
            Spacer(Modifier.height(48.dp))
        }
    }
    selected?.let { issue ->
        IssueOptionsDialog(issue, onDismiss = { selected = null })
    }
}

/**
 * Compact single-line option button. The previous bracket-in-label approach
 * ("[2]") wrapped inside the narrow button and looked broken; selection is
 * shown with border/background colour instead.
 */
@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(40.dp).background(
            if (selected) JupiterColors.Accent.copy(alpha = 0.12f) else Color.Transparent,
            RoundedCornerShape(JupiterMetrics.Chip),
        ),
        shape = RoundedCornerShape(JupiterMetrics.Chip),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) JupiterColors.Accent
                    else JupiterColors.OnSurfaceVariant.copy(alpha = 0.35f),
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (selected) JupiterColors.Accent else JupiterColors.OnSurface,
        ),
    ) {
        Text(label, fontSize = 10.sp, maxLines = 1, softWrap = false)
    }
}

/** Five slanted segments like TVS Connect's speedometer brightness control. */
@Composable
private fun BrightnessSegments(level: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.WbSunny, "Dim", Modifier.size(16.dp),
            tint = JupiterColors.OnSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (1..5).forEach { step ->
                Box(Modifier.weight(1f).height(15.dp)
                    .clickable {
                        ClusterRepository.setIllumination(step)
                        // Write only when the rider changes the slider. The
                        // cluster keeps the value, so reopening the app or
                        // reconnecting never re-applies or flickers it.
                        ClusterRepository.applyClusterSettings(writeRideMode = false)
                    }
                    .drawBehind {
                        val w = size.width
                        val h = size.height
                        val slant = h * 0.35f
                        val bar = Path().apply {
                            moveTo(slant, 0f)
                            lineTo(w, 0f)
                            lineTo(w - slant, h)
                            lineTo(0f, h)
                            close()
                        }
                        drawPath(bar, if (step <= level) JupiterColors.Red else JupiterColors.High)
                    })
            }
        }
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Rounded.WbSunny, "Bright", Modifier.size(20.dp),
            tint = JupiterColors.OnSurface)
    }
}

/**
 * Cluster-side controls recovered from TVS Connect 8.14.3: brightness and the
 * four ride modes the bike actually has (Auto/M6/M7/M10).
 * A chip tap applies immediately and is persisted, so reconnecting does not
 * keep re-writing frames or flipping the dash screen.
 */
@Composable
private fun ClusterControlsCard() {
    val illumination by ClusterRepository.illumination.collectAsState()
    val mode by ClusterRepository.rideMode.collectAsState()
    val status by ClusterRepository.settingsStatus.collectAsState()
    var roadName by remember { mutableStateOf("") }

    RedCard {
        Label("CLUSTER SETTINGS")
        Spacer(Modifier.height(8.dp))

        Text("Speedometer brightness", fontSize = 12.sp,
            color = JupiterColors.OnSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        BrightnessSegments(illumination)
        Spacer(Modifier.height(8.dp))
        Text("Ride mode", fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // Real bike modes: Auto, M6, M7 and M10. M7/M10 were confirmed
            // working on this cluster before the chips were briefly changed.
            listOf("Auto" to 0, "M6" to 6, "M7" to 7, "M10" to 10).forEach { (name, code) ->
                ChoiceChip(name, mode == code,
                    {
                        ClusterRepository.setRideMode(code)
                        ClusterRepository.applyClusterSettings()
                    }, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(status, fontSize = 10.sp, color = JupiterColors.OnSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SecondaryButton("Trip A", { ClusterRepository.sendTrip(0, false) }, Modifier.weight(1f))
            SecondaryButton("Trip B", { ClusterRepository.sendTrip(1, false) }, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SecondaryButton("Reset A", { ClusterRepository.sendTrip(0, true) }, Modifier.weight(1f))
            SecondaryButton("Reset B", { ClusterRepository.sendTrip(1, true) }, Modifier.weight(1f))
        }
    }

}

@Composable
private fun NotificationToggle(
    label: String,
    checked: Boolean,
    hint: String? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val labelAlpha = if (enabled) 1f else 0.38f
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.sp, color = JupiterColors.OnSurface,
                modifier = Modifier.alpha(labelAlpha))
            if (hint != null) Text(hint, fontSize = 10.sp,
                color = JupiterColors.OnSurfaceVariant,
                modifier = Modifier.alpha(labelAlpha))
        }
        JSwitch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
    Spacer(Modifier.height(6.dp))
}

/** Mirrors TVS Connect's Cluster Notifications screen (no Facebook option). */
@Composable
private fun ClusterNotificationsCard(
    phoneMirroring: Boolean,
    onPhoneMirroring: (Boolean) -> Unit,
    mirroring: Boolean,
    onMirroring: (Boolean) -> Unit,
) {
    val dnd by ClusterRepository.clusterDnd.collectAsState()
    val whatsapp by ClusterRepository.whatsappNotifications.collectAsState()
    val instagram by ClusterRepository.instagramNotifications.collectAsState()
    val weather by ClusterRepository.weatherNotifications.collectAsState()
    val sports by ClusterRepository.sportsNotifications.collectAsState()
    val trafficEnabled by ClusterRepository.trafficEnabled.collectAsState()
    RedCard {
        Label("CLUSTER NOTIFICATIONS")
        Spacer(Modifier.height(8.dp))
        // DND is the card's master switch: while it is on, every other toggle
        // here is inactive (dimmed and unchangeable, stored values kept), and
        // turning DND off makes them active again with those values intact.
        val othersEnabled = !dnd
        // Call/message, navigation and traffic all surface on the cluster's
        // notification cards, so their toggles live together here.
        NotificationToggle("Call & Message on Cluster", phoneMirroring,
            enabled = othersEnabled, onChange = onPhoneMirroring)
        NotificationToggle("Navigation Mirroring", mirroring,
            enabled = othersEnabled, onChange = onMirroring)
        NotificationToggle("Traffic Screens", trafficEnabled,
            enabled = othersEnabled,
            onChange = { ClusterRepository.setTrafficEnabled(it) })
        Spacer(Modifier.height(6.dp))
        NotificationToggle("Do Not Disturb (DND)", dnd,
            "Hide cluster notification cards") { ClusterRepository.setClusterDnd(it) }
        Spacer(Modifier.height(6.dp))
        Label("SOCIAL MEDIA NOTIFICATIONS")
        Spacer(Modifier.height(6.dp))
        // WhatsApp display is unchanged from the existing build; this toggle is
        // stored for the cluster settings surface only. Facebook is not offered.
        NotificationToggle("WhatsApp", whatsapp, enabled = othersEnabled) {
            ClusterRepository.setWhatsappNotifications(it)
        }
        NotificationToggle("Instagram", instagram, enabled = othersEnabled) {
            ClusterRepository.setInstagramNotifications(it)
        }
        Spacer(Modifier.height(6.dp))
        Label("NOTIFICATIONS")
        Spacer(Modifier.height(6.dp))
        NotificationToggle("Weather", weather, enabled = othersEnabled) {
            ClusterRepository.setWeatherNotifications(it)
        }
        NotificationToggle("Sports", sports, enabled = othersEnabled) {
            ClusterRepository.setSportsNotifications(it)
        }
    }
}

/** Devices at the top, all settings below, in one scrollable "More" tab. */
@Composable
fun MoreScreenV2(
    devices: List<ScannedDevice>,
    rememberedAddress: String?,
    bluetoothOn: Boolean,
    onEnableBluetooth: () -> Unit,
    onScan: () -> Unit,
    onConnect: (String) -> Unit,
    onForget: () -> Unit,
    notificationAccess: Boolean,
    bleReady: Boolean,
    contactsGranted: Boolean,
    callLogGranted: Boolean,
    phoneMirroring: Boolean,
    onPhoneMirroring: (Boolean) -> Unit,
    mirroring: Boolean,
    onMirroring: (Boolean) -> Unit,
    email: String?,
    onNotificationAccess: () -> Unit,
    onSignOut: () -> Unit,
    onPickPhoto: () -> Unit,
    onShowAllIssues: () -> Unit,
    onShowAllDevices: () -> Unit,
    onSync: () -> Unit,
    onTab: (Int) -> Unit,
) {
    JupiterShell("More", "DEVICES & SETTINGS", 4, onTab, {}) {
        Spacer(Modifier.height(4.dp))
        // Requested order: Last connected, Nearby, rider greeting, high-speed
        // alert, cluster notification cards, cluster settings, Settings,
        // Permissions, then Log out.
        DevicesContent(devices, rememberedAddress, bluetoothOn, bleReady, onEnableBluetooth,
            onScan, onConnect, onForget, onShowAllDevices)
        Spacer(Modifier.height(22.dp))
        Label("SETTINGS")
        Spacer(Modifier.height(10.dp))
        DailyControlsContent(onPickPhoto)
        Spacer(Modifier.height(18.dp))
        ClusterNotificationsCard(phoneMirroring, onPhoneMirroring,
            mirroring, onMirroring)
        Spacer(Modifier.height(18.dp))
        ClusterControlsCard()
        Spacer(Modifier.height(18.dp))
        ServiceIssuesCard(onShowAllIssues)
        Spacer(Modifier.height(18.dp))
        SettingsCard(email, notificationAccess)
        Spacer(Modifier.height(18.dp))
        PermissionsCard(notificationAccess, bleReady, contactsGranted,
            callLogGranted, onNotificationAccess)
        if (email != null) {
            Spacer(Modifier.height(18.dp))
            SecondaryButton("Log out", onSignOut, Modifier.fillMaxWidth())
        }
        // Cloud sync status moved here from the Rides header: it belongs with
        // the account controls, not above the ride metrics.
        val syncLabel by CloudGarageStore.lastSyncLabel.collectAsState()
        val appSync by ClusterRepository.syncStatus.collectAsState()
        val autoSync by ClusterRepository.autoSyncEnabled.collectAsState()
        val restoreStatus by RideStore.restoreStatus.collectAsState()
        Spacer(Modifier.height(18.dp))
        Label("CLOUD SYNC")
        Spacer(Modifier.height(10.dp))
        RedCard {
            Text(if (autoSync) "Auto sync: ON" else "Auto sync: OFF",
                fontSize = 13.sp, color = JupiterColors.OnSurface)
            Spacer(Modifier.height(4.dp))
            Text("Syncs automatically and whenever the app is opened.",
                fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SecondaryButton("Sync now", onSync, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                SecondaryButton(if (autoSync) "Disable auto" else "Enable auto",
                    { ClusterRepository.setAutoSync(!autoSync) }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            // Sync status is shown by default (not hidden when blank).
            Text(appSync, fontSize = 12.sp, color = JupiterColors.Accent,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(syncLabel, fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            if (restoreStatus.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(restoreStatus, fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.height(12.dp))
        // Visible build marker: makes it obvious which APK is actually running.
        Spacer(Modifier.height(6.dp))
        Text("Jupiter Connect v${BuildConfig.VERSION_NAME} · GPS park build",
            fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}

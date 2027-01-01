package com.jupiterconnect.ui

import com.jupiterconnect.BuildConfig
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.ScrollState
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
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import com.jupiterconnect.session.RideCommentaryEngine
import com.jupiterconnect.session.UnusedMetrics
import com.jupiterconnect.session.nextServiceFromRecords
import com.jupiterconnect.session.RideStore
import com.jupiterconnect.session.ServiceIssue
import com.jupiterconnect.sync.SupabaseClient
import com.jupiterconnect.session.WarmupPhase
import com.jupiterconnect.session.lastMonthKeys
import com.jupiterconnect.session.monthCountInclusive
import com.jupiterconnect.session.monthKeyFor
import com.jupiterconnect.session.monthlyDistanceKm
import com.jupiterconnect.traffic.Cities
import com.jupiterconnect.transport.ClusterRepository
import com.jupiterconnect.ui.theme.JupiterColors
import com.jupiterconnect.ui.theme.JupiterMetrics
import com.jupiterconnect.ui.theme.NumberStyle
import kotlin.math.roundToInt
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
    scrollable: Boolean = true,
    topBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        Column(
            Modifier.fillMaxSize().then(
                if (scrollable) Modifier.verticalScroll(rememberPersistentScrollState())
                else Modifier,
            ),
        ) {
            // Keep the header out of the status/notification bar.
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            if (topBar != null) {
                topBar()
            } else {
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
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.size(48.dp))
                }
            }
            Column(
                Modifier.padding(horizontal = JupiterMetrics.Screen)
                    .then(if (scrollable) Modifier else Modifier.weight(1f)),
                content = content,
            )
            if (scrollable) Spacer(Modifier.height(120.dp))
        }
        Row(
            Modifier.align(Alignment.BottomCenter)
                .padding(horizontal = JupiterMetrics.Screen, vertical = 12.dp)
                .windowInsetsPadding(WindowInsets.navigationBars)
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
                        .semantics(mergeDescendants = true) {
                            this.selected = selected
                            role = Role.Tab
                        }
                        .pressClickable { onTab(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(TAB_ICONS[i], null,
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

/**
 * Scroll state that survives tab and screen switches: rememberSaveable inside
 * a SaveableStateHolder restores the offset when the screen returns.
 */
@Composable
internal fun rememberPersistentScrollState(): ScrollState =
    rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }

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
    text.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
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

/** Same 40dp badge as [IconCircle], with the shared scooter vector asset. */
@Composable
internal fun ScooterBadge(label: String) = Box(
    Modifier.size(40.dp).clip(CircleShape).background(JupiterColors.RedTint),
    contentAlignment = Alignment.Center,
) {
    Icon(painterResource(R.drawable.ic_scooter), label,
        modifier = Modifier.size(20.dp), tint = JupiterColors.Accent)
}

/**
 * Compact stat row for half-width cards: 28dp red-tint badge, then the
 * label and value grouped inline ("Temp 78 °C") so nothing can collide
 * with the card edge at large font scales.
 */
@Composable
private fun IconStatRow(icon: ImageVector, label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(JupiterColors.RedTint),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, modifier = Modifier.size(16.dp), tint = JupiterColors.Accent)
        }
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 12.sp,
            color = JupiterColors.OnSurfaceVariant, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(6.dp))
        Text(value, Modifier.wrapContentWidth(), style = NumberStyle,
            fontSize = 13.sp, fontWeight = FontWeight.Medium,
            color = JupiterColors.OnSurface, maxLines = 1, softWrap = false)
    }
}

/** Last-known vitals stat: red-tint badge with label over the value. */
@Composable
private fun VitalsStat(
    icon: ImageVector,
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(JupiterColors.RedTint),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, modifier = Modifier.size(17.dp), tint = JupiterColors.Accent)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = NumberStyle, fontSize = 20.sp,
                    fontWeight = FontWeight.Medium, color = JupiterColors.OnSurface,
                    maxLines = 1, softWrap = false)
                Spacer(Modifier.width(3.dp))
                Text(unit, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

/** Every switch in the app: one look, 48dp touch target. */
@Composable
internal fun JSwitch(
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

/**
 * Cold-start warm-up in the "charging widget" language: the scooter sits on
 * its pad with a warm pulsing glow, a pill counts up toward the 57°C target
 * ("42% · 38°C"), and the round chevron expands the temperature details.
 * At 100% the pill fills completely and turns into the READY TO GO bar.
 * Honours the system animator scale (reduce-motion shows a still card).
 */
@Composable
private fun ColdStartCardV2() {
    val state by ClusterRepository.warmup.collectAsState()
    val coldStartEvents by com.jupiterconnect.session.ColdStartStore.events.collectAsState()
    val context = LocalContext.current
    val reduceMotion = remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
            ) == 0f
        }.getOrDefault(false)
    }
    val engineOff = state.message == "Engine off"
    val noData = !state.hasEngineData
    // Belt and braces (same guard as the service's dash notice): never show
    // READY TO GO while the live temperature is below the target.
    val ready = state.phase == WarmupPhase.READY && !noData && !engineOff &&
        state.targetC > 0 && state.engineTempC >= state.targetC
    var expanded by remember { mutableStateOf(false) }

    val targetProgress = if (engineOff || noData) 0f
        else state.progress.coerceIn(0, 100) / 100f
    // Short, honest tween: the cluster reports whole degrees, so progress
    // arrives in ~3% steps. 650 ms smooths each step. (The old code stretched
    // the tween over a predicted "time until the next degree", which made the
    // bar crawl at 1% while the engine was already 6°C warmer than start.)
    val progressAnim = remember { Animatable(targetProgress) }
    LaunchedEffect(targetProgress) {
        // Idle-stop cuts the engine at signals: hold the bar there instead of
        // emptying a warm engine's progress on every red light. Same when the
        // cluster has no temperature data.
        if (engineOff || noData) return@LaunchedEffect
        if (reduceMotion || targetProgress <= progressAnim.value) {
            progressAnim.snapTo(targetProgress)
        } else {
            progressAnim.animateTo(
                targetProgress,
                tween(650, easing = FastOutSlowInEasing),
            )
        }
    }
    val progress = progressAnim.value
    val chevronTurn by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(if (reduceMotion) 1 else 300),
        label = "warmupChevron",
    )

    // Idle life: the scooter gently bobs on its pad and the glow breathes.
    // Static when the rider has disabled animations system-wide.
    val idle = rememberInfiniteTransition(label = "scooterIdle")
    val bob by idle.animateFloat(
        initialValue = -1.5f, targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            tween(900), RepeatMode.Reverse),
        label = "scooterBob",
    )
    val glowPulse by idle.animateFloat(
        initialValue = 0.28f, targetValue = 0.5f,
        animationSpec = infiniteRepeatable(
            tween(1400), RepeatMode.Reverse),
        label = "scooterGlow",
    )
    val bobDp = if (reduceMotion) 0f else bob
    val glowAlpha = when {
        reduceMotion -> if (ready) 0.4f else 0.2f
        engineOff || noData -> 0.12f
        else -> glowPulse
    }

    val statusLine = when {
        engineOff -> "Engine off"
        noData -> "No engine data"
        ready -> "Ready to go"
        state.phase == WarmupPhase.STARTING -> "Idling — let it warm up"
        else -> "Riding gently — warming up"
    }
    val pctText = if (engineOff || noData) "—"
        else "${(progress * 100f).roundToInt()}%"
    val tempText = if (engineOff || noData) "" else " · ${state.engineTempC}°C"

    RedCard(bar = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Scooter on its pad, warm glow behind it.
            Box(
                Modifier.size(width = 76.dp, height = 66.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(64.dp).clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    JupiterColors.Red.copy(alpha = glowAlpha),
                                    Color.Transparent,
                                )
                            )
                        )
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        painter = painterResource(R.drawable.ic_scooter),
                        contentDescription = "Scooter",
                        tint = if (engineOff || noData) JupiterColors.OnSurfaceVariant
                            else JupiterColors.Red,
                        modifier = Modifier.size(52.dp).offset(y = bobDp.dp),
                    )
                    Box(
                        Modifier.width(52.dp).height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(JupiterColors.OnSurfaceVariant.copy(alpha = 0.45f))
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pctText, fontSize = 20.sp, fontWeight = FontWeight.Medium,
                        color = JupiterColors.OnSurface, maxLines = 1,
                    )
                    if (tempText.isNotEmpty()) {
                        Text(
                            tempText, fontSize = 13.sp,
                            color = JupiterColors.OnSurfaceVariant, maxLines = 1,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    // 48dp touch target around the 28dp visual circle.
                    Box(
                        Modifier.size(JupiterMetrics.MinTouch)
                            .clickable { expanded = !expanded },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape)
                                .background(JupiterColors.RedTint),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = if (expanded) "Collapse" else "Details",
                                tint = JupiterColors.Accent,
                                modifier = Modifier.size(18.dp).rotate(chevronTurn),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                // Progress pill in its track; at READY it becomes the bar.
                // Min-height (not fixed) so the label can grow with larger
                // system text sizes instead of clipping.
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // Drawn directly instead of a nested fillMaxWidth Box, so
                    // the fill fraction is exact at any width - including the
                    // few percent of the first warm-up degree.
                    Canvas(Modifier.matchParentSize()) {
                        val radius = CornerRadius(size.height / 2f)
                        drawRoundRect(color = JupiterColors.High, cornerRadius = radius)
                        val filled = size.width * progress.coerceIn(0f, 1f)
                        if (filled > 0f) {
                            drawRoundRect(
                                color = JupiterColors.Red,
                                size = Size(filled, size.height),
                                cornerRadius = radius,
                            )
                        }
                    }
                    if (ready) {
                        Text(
                            "READY TO GO", fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White, letterSpacing = 1.sp,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    statusLine, fontSize = 12.sp,
                    color = JupiterColors.OnSurfaceVariant, maxLines = 1,
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column {
                Spacer(Modifier.height(12.dp))
                Text(
                    when {
                        engineOff -> "Engine off"
                        noData -> "No engine data"
                        else -> state.message
                    },
                    fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    color = JupiterColors.OnSurface,
                    maxLines = 2,
                )
                Spacer(Modifier.height(6.dp))
                // Never print 0°C placeholders before the cluster sends data.
                StatLine(
                    "Engine temp",
                    if (engineOff || noData) "--" else "${state.engineTempC}°C",
                )
                StatLine(
                    "Target",
                    if (state.targetC > 0) "${state.targetC}°C" else "57°C",
                )
                StatLine(
                    "Start temp",
                    if (engineOff || noData) "--" else "${state.startTemp}°C",
                )
                StatLine(
                    "Ambient",
                    if (engineOff || noData) "--" else "${state.ambientC}°C",
                )
                StatLine(
                    "Cold starts",
                    (com.jupiterconnect.session.ColdStartStore.totalCount
                        .takeIf { it > 0 } ?: coldStartEvents.size).toString(),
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

/** The one readout style: tabular figures, unit pinned to the baseline. */
@Composable
private fun BigValue(value: String, unit: String, size: Int = 40) {
    // Long values (e.g. a 4-5 digit odometer at 30sp) shrink so the unit is
    // never pushed off the card edge and clipped ("6211.0 km" -> "kn").
    val fittedSize = when {
        value.length >= 8 -> (size * 0.66f).toInt()
        value.length == 7 -> (size * 0.74f).toInt()
        value.length == 6 -> (size * 0.82f).toInt()
        value.length == 5 -> (size * 0.92f).toInt()
        else -> size
    }.coerceAtLeast(14)
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, style = NumberStyle, fontSize = fittedSize.sp, fontWeight = FontWeight.Medium,
            color = JupiterColors.OnSurface, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(4.dp))
        Text(unit, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant,
            modifier = Modifier.padding(bottom = 5.dp), maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) = Button(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.heightIn(min = JupiterMetrics.MinTouch),
    shape = RoundedCornerShape(JupiterMetrics.Button),
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    colors = ButtonDefaults.buttonColors(
        containerColor = JupiterColors.Red, contentColor = Color.White),
) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }

@Composable
internal fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) = OutlinedButton(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.heightIn(min = JupiterMetrics.MinTouch),
    shape = RoundedCornerShape(JupiterMetrics.Button),
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    border = BorderStroke(1.dp, JupiterColors.Accent.copy(alpha = 0.55f)),
    colors = ButtonDefaults.outlinedButtonColors(contentColor = JupiterColors.Accent),
) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1) }

// ------------------------------------------------------------------- HOME

@Composable
fun HomeScreenV2(
    telemetry: Telemetry,
    lastReading: com.jupiterconnect.session.LastReading,
    onFindCluster: () -> Unit,
    onOpenLiveGraph: () -> Unit,
    onOpenWeeklyStats: () -> Unit,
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
            // FUEL - tall left card (auto height, 332dp = two right cards + gap)
            Box(Modifier.weight(170f).heightIn(min = 374.dp)
                .clip(RoundedCornerShape(JupiterMetrics.Card)).background(JupiterColors.Low)
                .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Card))) {
                Column(Modifier.padding(18.dp).fillMaxSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label("FUEL")
                        Spacer(Modifier.weight(1f))
                        Box(Modifier.size(34.dp).clip(CircleShape)
                            .background(JupiterColors.RedTint),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.LocalGasStation, "Fuel",
                                modifier = Modifier.size(17.dp), tint = JupiterColors.Accent)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    val fuel = (if (telemetry.connected) telemetry.fuelBars
                        else lastReading.fuelBars).coerceIn(0, 6)
                    // Disconnected: the last known fuel shows grey, instead of
                    // a fresh-looking red empty tank.
                    val fuelColor = if (telemetry.connected) JupiterColors.Red
                        else JupiterColors.OnSurfaceVariant
                    val lastSeenMs by RideStore.lastSeenMs.collectAsState()
                    val lastSeenLabel = remember(lastSeenMs) {
                        if (lastSeenMs > 0) {
                            java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).apply {
                                timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
                            }.format(java.util.Date(lastSeenMs))
                        } else null
                    }
                    TideProgress(
                        level = fuel / 6f,
                        modifier = Modifier.size(120.dp).align(Alignment.CenterHorizontally),
                        label = "$fuel/6",
                        accent = fuelColor,
                        contentDescription = "Fuel level",
                    )
                    // Driving-mode toggle, icon only: tap the scooter to switch
                    // BLE driving mode. Red while connected, grey when not.
                    val driving by ClusterRepository.drivingMode.collectAsState()
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier.size(44.dp)
                            .align(Alignment.CenterHorizontally)
                            .clip(CircleShape)
                            .background(Color(0xFF1C1C22))
                            .border(1.dp,
                                if (driving) JupiterColors.Accent.copy(alpha = 0.55f)
                                else JupiterColors.Outline, CircleShape)
                            .clickable { ClusterRepository.setDrivingMode(!driving) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_scooter),
                            contentDescription = if (driving) "Driving mode on - tap to turn off"
                                else "Driving mode off - tap to turn on",
                            modifier = Modifier.size(24.dp),
                            tint = if (driving) JupiterColors.Accent
                                else JupiterColors.OnSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (!telemetry.connected && lastSeenLabel != null)
                            "seen $lastSeenLabel · 5.1 L" else "Capacity 5.1 L",
                        Modifier.align(Alignment.CenterHorizontally),
                        fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(14.dp))
                    val engineTemp = telemetry.engineTempC.takeIf { it != 0 }
                        ?: lastReading.engineTempC
                    val battery = telemetry.batteryVoltage.takeIf { it > 0.0 }
                        ?: lastReading.batteryVoltage
                    val engineTempV = if (engineTemp != 0) "$engineTemp°" else "--"
                    val batteryV = if (battery > 0.0) "%.1f V".format(battery) else "--"
                    Column(Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconStatRow(Icons.Rounded.DeviceThermostat, "TEMP", engineTempV)
                        IconStatRow(Icons.Rounded.BatteryChargingFull, "BATT", batteryV)
                    }
                }
            }
            // Right column
            Column(Modifier.weight(178f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // THIS WEEK replaces the old LIVE SPEED card (same 161dp slot);
                // the full live graph now lives on the Ride screen.
                val weeklyStats by RideStore.weeklyStats.collectAsState()
                ThisWeekCard(
                    stats = weeklyStats,
                    modifier = Modifier.heightIn(min = 182.dp),
                    onClick = onOpenWeeklyStats,
                )
                Box(Modifier.heightIn(min = 182.dp).clip(RoundedCornerShape(JupiterMetrics.Card))
                    .background(JupiterColors.Low)
                    .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Card))) {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("ODOMETER", Modifier.weight(1f), fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
                                color = JupiterColors.OnSurfaceVariant, maxLines = 1)
                            Box(Modifier.size(34.dp).clip(CircleShape)
                                .background(JupiterColors.RedTint),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Speed, "Odometer",
                                    modifier = Modifier.size(17.dp), tint = JupiterColors.Accent)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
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
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        RedCard(bar = true) {
            val linkLastSeenMs by RideStore.lastSeenMs.collectAsState()
            val linkSeenText = remember(linkLastSeenMs) {
                if (linkLastSeenMs <= 0) null else {
                    val tz = java.util.TimeZone.getTimeZone("Asia/Kolkata")
                    val dayFmt = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                        .apply { timeZone = tz }
                    val whenDate = java.util.Date(linkLastSeenMs)
                    val time = java.text.SimpleDateFormat("h:mm", java.util.Locale.US)
                        .apply { timeZone = tz }.format(whenDate)
                    if (dayFmt.format(whenDate) == dayFmt.format(java.util.Date()))
                        "Last seen today · $time"
                    else "Last seen ${java.text.SimpleDateFormat("d MMM", java.util.Locale.US)
                        .apply { timeZone = tz }.format(whenDate)} · $time"
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF1C1C22)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (telemetry.connected) Icons.Rounded.Bluetooth
                        else Icons.Rounded.BluetoothDisabled,
                        "Cluster link",
                        modifier = Modifier.size(22.dp),
                        tint = if (telemetry.connected) JupiterColors.Accent
                            else JupiterColors.OnSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("CLUSTER LINK", fontSize = 11.sp, letterSpacing = 1.sp,
                        color = JupiterColors.OnSurfaceVariant, maxLines = 1)
                    Text(if (telemetry.connected) "Connected" else "Disconnected",
                        fontSize = 20.sp, fontWeight = FontWeight.Medium,
                        color = JupiterColors.OnSurface, maxLines = 1)
                    Text(
                        if (telemetry.connected) telemetry.address.ifBlank { "Cluster linked" }
                        else linkSeenText ?: "Waiting for cluster",
                        fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val err = telemetry.error
            if (!err.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(err, fontSize = 13.sp, color = JupiterColors.Error)
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth().heightIn(min = JupiterMetrics.MinTouch).clip(RoundedCornerShape(50.dp))
                    .background(JupiterColors.Accent)
                    .clickable { onFindCluster() },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Refresh, "Reconnect",
                        modifier = Modifier.size(18.dp), tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(if (telemetry.connected) "Find my cluster" else "Reconnect",
                        fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        // Vitals card: Range and Avg Economy only (Temp/Batt live on the
        // Fuel card; RPM is not shown anywhere). Both fall back to the last
        // connected reading, headed by when that was seen.
        RedCard {
            // The cluster's distance-to-empty uses the bike's real fuel level
            // and economy, so the app matches the dash. When the cluster
            // reads 0 (near-empty or just filled), lastReading carries the
            // countdown from the last shown range by kilometres ridden since
            // (RideStore.effectiveRangeKm), with a full-tank estimate from
            // recent fill averages right after a fill.
            val dte = if (telemetry.connected && telemetry.distanceToEmptyKm > 0)
                telemetry.distanceToEmptyKm
            else if (lastReading.distanceToEmptyKm > 0) lastReading.distanceToEmptyKm
            else 0
            val econ = if (telemetry.averageFuelEconomy > 0) telemetry.averageFuelEconomy
                else lastReading.averageFuelEconomy
            val vitalsLastSeenMs by RideStore.lastSeenMs.collectAsState()
            if (!telemetry.connected && vitalsLastSeenMs > 0) {
                val seenLabel = remember(vitalsLastSeenMs) {
                    java.text.SimpleDateFormat("h:mm", java.util.Locale.US).apply {
                        timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
                    }.format(java.util.Date(vitalsLastSeenMs))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("LAST KNOWN", Modifier.weight(1f), fontSize = 11.sp,
                        letterSpacing = 1.sp, color = JupiterColors.OnSurfaceVariant,
                        maxLines = 1)
                    Box(
                        Modifier.clip(RoundedCornerShape(50.dp))
                            .background(Color(0xFF1C1C22))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(seenLabel, fontSize = 11.sp,
                            color = JupiterColors.OnSurfaceVariant, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                VitalsStat(Icons.Rounded.Route, "Range",
                    if (dte > 0) "$dte" else "--", "km", Modifier.weight(1f))
                VitalsStat(Icons.Rounded.Eco, "Avg economy",
                    if (econ > 0) "$econ" else "--", "km/L", Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(10.dp))
        EnterFade(index = 3, modifier = Modifier.fillMaxWidth()) {
            ColdStartCardV2()
        }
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
        Column(Modifier.fillMaxSize().verticalScroll(rememberPersistentScrollState())) {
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
    // Draw-on reveal (once, on entry — new live samples just extend the line).
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        reveal.animateTo(1f, tween(1000, easing = FastOutSlowInEasing))
    }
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
                val points = samples.mapIndexed { i, v ->
                    Offset(i * step,
                        size.height - v.coerceAtMost(ceiling) / max * size.height)
                }
                drawRevealLine(points, color, 3.dp.toPx(), reveal.value)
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

// The Ride screen lives in RideScreen.kt (RideScreenV2, SpeedGauge,
// MetricTile, TripStrip, LoadBars, DiagnosticsSection).

// ------------------------------------------------------------------ RIDES

@Composable
fun RidesScreenV2(
    rides: List<Ride>,
    activeTab: Int?,
    onTab: (Int) -> Unit,
    onSettings: () -> Unit,
    onViewAll: () -> Unit,
    onOpenHistory: () -> Unit = {},
    initialExpandedRideId: Long? = null,
) {
    val total = rides.sumOf { it.distanceKm }
    val top = rides.maxOfOrNull { it.topSpeedKmh } ?: 0
    val fills by FuelLogStore.fills.collectAsState()
    val fuelMonths = remember(fills) { FuelLogStore.monthly() }
    val lastOdo by RideStore.lastReading.collectAsState()
    val coachOn by ClusterRepository.coachComments.collectAsState()
    val overLimit by ClusterRepository.highSpeedAlertSpeed.collectAsState()
    val latestFuelPrice = remember(fills) {
        fills.filter { it.liters > 0 }
            .maxWithOrNull(compareBy<com.jupiterconnect.session.FuelFill> { it.dateIst }.thenBy { it.no })
            ?.let { (it.amountPaise / 100.0) / it.liters }
    }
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
                val ecoPrice = latestFuelPrice ?: RideAnalytics.DEFAULT_FUEL_PRICE_RUPEES
                Text(
                    "${ecoSaver.seconds / 3600}h ${(ecoSaver.seconds % 3600) / 60}m  ·  " +
                        "%.1f km  ·  %.1f L saved  ·  ₹%d".format(
                            ecoSaver.km,
                            ecoSaver.litresSaved,
                            (ecoSaver.litresSaved * ecoPrice).roundToInt(),
                        ),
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Label("HISTORY · LAST 6 MONTHS") }
            IconButton(onClick = onOpenHistory, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.History, "All history",
                    tint = JupiterColors.OnSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        val months = remember(rides, fuelMonths, lastOdo.odometerKm, RideStore.lastRideOdoKm,
            RideStore.monthOdoBaseKey, RideStore.monthOdoBaseKm) {
            val fmt = java.text.DateFormatSymbols().shortMonths
            val now = System.currentTimeMillis()
            val kmByKey = monthlyDistanceKm(
                rides = rides,
                fuelMonths = fuelMonths,
                currentOdometerKm = lastOdo.odometerKm,
                nowMs = now,
                lastRideOdoKm = RideStore.lastRideOdoKm,
                monthOdoBaseKey = RideStore.monthOdoBaseKey,
                monthOdoBaseKm = RideStore.monthOdoBaseKm,
            )
            // Old months use fuel-fill kilometres; months with stored rides use
            // their odometer spans, plus the live odo tail for the current one.
            lastMonthKeys(6, now).map { key ->
                Triple(fmt[key % 100], kmByKey[key] ?: 0.0, key)
            }
        }
        val barGrow = remember { Animatable(0f) }
        LaunchedEffect(months) {
            barGrow.snapTo(0f)
            barGrow.animateTo(1f, tween(750, easing = FastOutSlowInEasing))
        }
        RedCard {
            val maxKm = months.maxOf { it.second }.coerceAtLeast(0.1)
            // Three fixed-height zones per month: value, bar, label. Because
            // every column is the same height, all bars share one baseline and
            // every month keeps its label — including the tall Jul/Aug bars,
            // which used to push their labels out of the fixed-height row.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                months.forEachIndexed { i, (label, km) ->
                    val isSelected = selectedBar == i
                    val barHeight = (maxOf(2.0, km / maxKm * 80.0)).dp * barGrow.value
                    // Equal weighted columns: a fixed 40dp column overflowed
                    // its slot once a selected value was wider than the
                    // column, so the month labels collided with the next
                    // month's text.
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f).clickable {
                            selectedBar = if (isSelected) null else i
                        }) {
                        Box(Modifier.fillMaxWidth().height(18.dp),
                            contentAlignment = Alignment.BottomCenter) {
                            if (isSelected) Text("%.0f".format(km), fontSize = 11.sp,
                                color = JupiterColors.Accent, maxLines = 1,
                                softWrap = false,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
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
                        Box(Modifier.fillMaxWidth().height(16.dp),
                            contentAlignment = Alignment.TopCenter) {
                            Text(label, fontSize = 11.sp,
                                color = if (isSelected) JupiterColors.Accent
                                else JupiterColors.OnSurfaceVariant,
                                maxLines = 1, softWrap = false,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        // The Rides tab shows only the two newest rides; "View all" opens a
        // dedicated screen with the rest.
        rides.take(2).forEachIndexed { coachIndex, r ->
            Spacer(Modifier.height(10.dp))
            EnterFade(index = coachIndex + 2, modifier = Modifier.fillMaxWidth()) {
            val expanded = expandedId == r.startedAt
            RedCard(modifier = Modifier
                .animateContentSize(tween(260, easing = FastOutSlowInEasing))
                .clickable {
                expandedId = if (expanded) null else r.startedAt
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScooterBadge("Ride")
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("AVG %.0f".format(r.avgSpeedKmh), fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    Text("TOP ${r.topSpeedKmh}", fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    DurationMetric(r.durationMin)
                    if (r.tripMileageKmpl > 0) {
                        Text("MILEAGE ${r.tripMileageKmpl} km/L", fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    }
                }
                val coach = if (coachOn) {
                    RideCommentaryEngine.forRide(r, rides, overLimit, latestFuelPrice)
                } else null
                // Exactly one of the teaser / expanded block is composed at a
                // time (the card height animates instead): showing both
                // during an expand/collapse printed them on the same line.
                if (expanded) {
                    Spacer(Modifier.height(12.dp))
                    Text("Idle ${r.engineOnIdleMin} min · Max ${r.topSpeedKmh} km/h",
                        fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    RideFuelImpact(
                        r,
                        latestFuelPrice ?: RideAnalytics.DEFAULT_FUEL_PRICE_RUPEES,
                    )
                    if (r.clusterAvgSpeedKmh > 0) {
                        Spacer(Modifier.height(4.dp))
                        Text("Cluster avg ${r.clusterAvgSpeedKmh} km/h",
                            fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    }
                    if (r.issStops > 0) {
                        Spacer(Modifier.height(4.dp))
                        val avgStop = UnusedMetrics.issStopSeconds(r.issMs / 1000L, r.issStops)
                        Text(
                            if (avgStop > 0) "ISS stops ${r.issStops} · avg ${avgStop}s"
                            else "ISS stops ${r.issStops}",
                            fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                    }
                    if (coach != null) {
                        Spacer(Modifier.height(12.dp))
                        RideCoachBlock(coach)
                    }
                    // Per-ride speed/throttle sparklines removed by request -
                    // they cluttered every card. The numbers above remain.
                } else if (coach != null) {
                    Spacer(Modifier.height(8.dp))
                    // Collapsed teaser: exactly one line, trimmed with an
                    // ellipsis. The full coach text is in RideCoachBlock.
                    Text("COACH · ${coach.snippet}", fontSize = 12.sp,
                        color = JupiterColors.Accent, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            }
        }
        if (rides.size > 2) {
            Spacer(Modifier.height(10.dp))
            SecondaryButton("View all ${rides.size} rides", onViewAll, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(18.dp))
        StatsSection(rides, fills)
    }
}

/**
 * Expanded coach commentary for one ride: a score header, the headline and
 * cost estimate, evidence bullets, and the single focus tip in its own box.
 */
@Composable
private fun RideCoachBlock(coach: RideCommentaryEngine.RideCommentary) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("COACH")
        Spacer(Modifier.weight(1f))
        CoachChip("Eco ${coach.ecoScore}")
        if (coach.smoothScore != null) {
            Spacer(Modifier.width(6.dp))
            CoachChip("Smooth ${coach.smoothScore}")
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(coach.headline, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        color = JupiterColors.OnSurface)
    coach.costLine?.let {
        Spacer(Modifier.height(2.dp))
        Text(it, fontSize = 12.sp, color = JupiterColors.Accent)
    }
    if (coach.bullets.isNotEmpty()) Spacer(Modifier.height(8.dp))
    coach.bullets.forEach { bullet ->
        Row(Modifier.padding(vertical = 2.dp)) {
            Text("\u2022", fontSize = 12.sp, color = JupiterColors.Accent)
            Spacer(Modifier.width(6.dp))
            Text(bullet, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
        }
    }
    coach.focusTip?.let { tip ->
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(JupiterMetrics.Chip))
                .background(JupiterColors.RedTint).padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text("FOCUS", fontSize = 11.sp, color = JupiterColors.Accent, letterSpacing = 1.sp)
            Spacer(Modifier.height(2.dp))
            Text(tip, fontSize = 12.sp, color = JupiterColors.OnSurface)
        }
    }
}

/** Small pill for a coach score ("Eco 82"). */
@Composable
private fun CoachChip(text: String) {
    Text(text, fontSize = 11.sp, color = JupiterColors.Accent,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(JupiterColors.RedTint)
            .padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable
private fun DurationMetric(minutes: Long) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Rounded.AccessTime,
            contentDescription = "Duration",
            modifier = Modifier.size(13.dp),
            tint = JupiterColors.OnSurfaceVariant,
        )
        Spacer(Modifier.width(3.dp))
        Text(
            "$minutes",
            fontSize = 12.sp,
            color = JupiterColors.OnSurfaceVariant,
            maxLines = 1,
        )
    }
}

private fun formatFuelVolume(litres: Double): String =
    if (litres >= 1.0) "%.2f L".format(litres)
    else "${(litres * 1000).roundToInt()} mL"

private fun formatFuelCost(rupees: Int): String =
    if (rupees <= 0) "<₹1" else "₹$rupees"

@Composable
private fun RideFuelImpact(r: Ride, fuelPrice: Double) {
    val idleLitres = RideAnalytics.idleFuelLitres(r)
    val idleCost = RideAnalytics.idleFuelCostRupees(r, fuelPrice)
    val ecoLitres = RideAnalytics.ecoSavedFuelLitres(r)
    val ecoCost = RideAnalytics.ecoSavedFuelCostRupees(r, fuelPrice)
    if (idleLitres < 0.005 && ecoLitres < 0.005) return
    Spacer(Modifier.height(4.dp))
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (idleLitres >= 0.005) {
            Text(
                "Idle fuel ${formatFuelVolume(idleLitres)} · ${formatFuelCost(idleCost)}",
                fontSize = 12.sp,
                color = JupiterColors.OnSurfaceVariant,
                maxLines = 1,
            )
        }
        if (ecoLitres >= 0.005) {
            Text(
                "Eco saved ${formatFuelVolume(ecoLitres)} · ${formatFuelCost(ecoCost)}",
                fontSize = 12.sp,
                color = JupiterColors.Accent,
                maxLines = 1,
            )
        }
    }
}

/** One expandable ride card, shared by the Rides tab and the All rides screen. */
@Composable
private fun RideCard(
    r: Ride,
    expanded: Boolean,
    historyDesc: List<Ride> = emptyList(),
    overspeedLimitKmh: Int = 60,
    coachOn: Boolean = true,
    fuelPricePerLitreRupees: Double? = null,
    onToggle: () -> Unit,
) {
    val coach = remember(r, historyDesc, overspeedLimitKmh, coachOn, fuelPricePerLitreRupees) {
        if (coachOn) RideCommentaryEngine.forRide(
            r, historyDesc, overspeedLimitKmh, fuelPricePerLitreRupees) else null
    }
    RedCard(modifier = Modifier
        .animateContentSize(tween(260, easing = FastOutSlowInEasing))
        .pressClickable { onToggle() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScooterBadge("Ride")
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(r.dateLabel, fontSize = 15.sp, color = JupiterColors.OnSurface)
                Text(r.rideKind, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
            }
            Text("%.1f km".format(r.distanceKm), fontSize = 18.sp,
                fontWeight = FontWeight.Medium, color = JupiterColors.Accent)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("AVG %.0f".format(r.avgSpeedKmh), fontSize = 12.sp,
                color = JupiterColors.OnSurfaceVariant)
            Text("TOP ${r.topSpeedKmh}", fontSize = 12.sp,
                color = JupiterColors.OnSurfaceVariant)
            DurationMetric(r.durationMin)
            if (r.tripMileageKmpl > 0) {
                Text("MILEAGE ${r.tripMileageKmpl} km/L", fontSize = 12.sp,
                    color = JupiterColors.OnSurfaceVariant)
            }
        }
        // Exactly one of teaser / expanded block is composed (see Rides tab
        // card): both at once during a transition overlapped on one line.
        if (expanded) {
            Spacer(Modifier.height(12.dp))
            val eco = RideAnalytics.ecoScore(r)
            Text("Idle ${r.engineOnIdleMin} min · Eco ${eco.score}/100",
                fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
            RideFuelImpact(
                r,
                fuelPricePerLitreRupees ?: RideAnalytics.DEFAULT_FUEL_PRICE_RUPEES,
            )
            if (r.clusterAvgSpeedKmh > 0) {
                Spacer(Modifier.height(4.dp))
                Text("Cluster avg ${r.clusterAvgSpeedKmh} km/h",
                    fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
            }
            if (r.issStops > 0) {
                Spacer(Modifier.height(4.dp))
                val avgStop = UnusedMetrics.issStopSeconds(r.issMs / 1000L, r.issStops)
                Text(
                    if (avgStop > 0) "ISS stops ${r.issStops} · avg ${avgStop}s"
                    else "ISS stops ${r.issStops}",
                    fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
            }
            if (coach != null) {
                Spacer(Modifier.height(12.dp))
                RideCoachBlock(coach)
            }
            // Per-ride speed/throttle sparklines removed by request -
            // they cluttered every card. The numbers above remain.
        } else if (coach != null) {
            Spacer(Modifier.height(8.dp))
            // Collapsed teaser: exactly one line, trimmed with an ellipsis.
            // The full coach text is in the expanded RideCoachBlock below.
            Text("COACH · ${coach.snippet}", fontSize = 12.sp,
                color = JupiterColors.Accent, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/** Full list of saved rides, opened by the Rides tab's "View all" button. */
@Composable
fun AllRidesScreen(rides: List<Ride>, onBack: () -> Unit) {
    var expandedId by remember { mutableStateOf<Long?>(null) }
    val coachOn by ClusterRepository.coachComments.collectAsState()
    val overLimit by ClusterRepository.highSpeedAlertSpeed.collectAsState()
    val fills by FuelLogStore.fills.collectAsState()
    val latestFuelPrice = remember(fills) {
        fills.filter { it.liters > 0 }
            .maxWithOrNull(compareBy<com.jupiterconnect.session.FuelFill> { it.dateIst }.thenBy { it.no })
            ?.let { (it.amountPaise / 100.0) / it.liters }
    }
    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberPersistentScrollState())) {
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
                rides.forEachIndexed { rideIndex, r ->
                    Spacer(Modifier.height(10.dp))
                    EnterFade(index = minOf(rideIndex, 8), modifier = Modifier.fillMaxWidth()) {
                    RideCard(
                        r, expandedId == r.startedAt,
                        historyDesc = rides,
                        overspeedLimitKmh = overLimit,
                        coachOn = coachOn,
                        fuelPricePerLitreRupees = latestFuelPrice,
                    ) {
                        expandedId = if (expandedId == r.startedAt) null else r.startedAt
                    }
                    }
                }
                Spacer(Modifier.height(110.dp))
            }
        }
    }
}

/**
 * Full month-by-month history, opened from the history-bars card icon on
 * the Rides tab (which shows only the last 6 months). Every month from the
 * earliest ride/fill to now, newest first; a month with rides expands to
 * its ride cards.
 */
@Composable
fun RideHistoryScreen(rides: List<Ride>, onBack: () -> Unit) {
    var expandedId by remember { mutableStateOf<Long?>(null) }
    var expandedMonth by remember { mutableStateOf<Int?>(null) }
    val coachOn by ClusterRepository.coachComments.collectAsState()
    val overLimit by ClusterRepository.highSpeedAlertSpeed.collectAsState()
    val fills by FuelLogStore.fills.collectAsState()
    val latestFuelPrice = remember(fills) {
        fills.filter { it.liters > 0 }
            .maxWithOrNull(compareBy<com.jupiterconnect.session.FuelFill> { it.dateIst }.thenBy { it.no })
            ?.let { (it.amountPaise / 100.0) / it.liters }
    }
    val lastOdo by RideStore.lastReading.collectAsState()
    val nowMs = remember { System.currentTimeMillis() }
    val fuelMonths = remember(fills) { FuelLogStore.monthly() }
    val monthKeys = remember(rides, fuelMonths, nowMs) {
        val current = monthKeyFor(nowMs)
        val earliest = listOfNotNull(
            rides.minByOrNull { it.startedAt }?.let { monthKeyFor(it.startedAt) },
            fuelMonths.minByOrNull { it.key }?.key,
        ).minOrNull()
        val count = if (earliest != null) monthCountInclusive(earliest, current) else 6
        lastMonthKeys(count, nowMs).reversed()
    }
    val kmByKey = remember(rides, fuelMonths, monthKeys, lastOdo.odometerKm,
        RideStore.lastRideOdoKm, RideStore.monthOdoBaseKey, RideStore.monthOdoBaseKm) {
        monthlyDistanceKm(
            rides = rides,
            fuelMonths = fuelMonths,
            currentOdometerKm = lastOdo.odometerKm,
            nowMs = nowMs,
            monthCount = monthKeys.size,
            lastRideOdoKm = RideStore.lastRideOdoKm,
            monthOdoBaseKey = RideStore.monthOdoBaseKey,
            monthOdoBaseKm = RideStore.monthOdoBaseKm,
        )
    }
    val ridesByKey = remember(rides) { rides.groupBy { monthKeyFor(it.startedAt) } }
    val fillsByKey = remember(fuelMonths) { fuelMonths.associateBy { it.key } }
    val shortMonths = remember { java.text.DateFormatSymbols().shortMonths }
    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        // Fresh scroll state (not persistent): a restored offset pushed the
        // Weekly Stats header under the status bar on reopen.
        Column(Modifier.fillMaxSize().verticalScroll(remember { ScrollState(0) })) {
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
                    Label("ALL MONTHS")
                    Text("Ride history", fontSize = 28.sp, fontWeight = FontWeight.SemiBold,
                        color = JupiterColors.OnSurface)
                }
                Spacer(Modifier.size(48.dp))
            }
            Column(Modifier.padding(horizontal = JupiterMetrics.Screen)) {
                Text("${rides.size} rides · ${"%.1f".format(rides.sumOf { it.distanceKm })} km",
                    fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                if (rides.isEmpty() && fuelMonths.isEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    RedCard {
                        Text("No rides saved yet.", color = JupiterColors.OnSurfaceVariant,
                            fontSize = 13.sp)
                    }
                }
                monthKeys.forEachIndexed { monthIndex, key ->
                    val monthRides = (ridesByKey[key] ?: emptyList())
                        .sortedByDescending { it.startedAt }
                    val expanded = expandedMonth == key
                    Spacer(Modifier.height(10.dp))
                    EnterFade(index = minOf(monthIndex, 8), modifier = Modifier.fillMaxWidth()) {
                        RedCard(modifier = if (monthRides.isEmpty()) Modifier else Modifier.clickable {
                            expandedMonth = if (expanded) null else key
                        }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${shortMonths[key % 100]} ${key / 100}",
                                        fontSize = 15.sp, color = JupiterColors.OnSurface)
                                    val sub = when {
                                        monthRides.isNotEmpty() ->
                                            "${monthRides.size} ${if (monthRides.size == 1) "ride" else "rides"}"
                                        fillsByKey[key] != null ->
                                            "${fillsByKey[key]?.fills} fills"
                                        else -> ""
                                    }
                                    if (sub.isNotEmpty()) {
                                        Text(sub, fontSize = 12.sp,
                                            color = JupiterColors.OnSurfaceVariant)
                                    }
                                }
                                Text("%.0f km".format(kmByKey[key] ?: 0.0),
                                    fontSize = 18.sp, fontWeight = FontWeight.Medium,
                                    color = JupiterColors.Accent)
                            }
                            if (expanded) {
                                monthRides.forEach { r ->
                                    Spacer(Modifier.height(10.dp))
                                    RideCard(
                                        r, expandedId == r.startedAt,
                                        historyDesc = rides,
                                        overspeedLimitKmh = overLimit,
                                        coachOn = coachOn,
                                        fuelPricePerLitreRupees = latestFuelPrice,
                                    ) {
                                        expandedId =
                                            if (expandedId == r.startedAt) null else r.startedAt
                                    }
                                }
                            }
                        }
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


/** Full nearby list reached from "Show more" in More. */
@Composable
fun AllDevicesScreen(
    devices: List<ScannedDevice>,
    onConnect: (String) -> Unit,
    onBack: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberPersistentScrollState())) {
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
                            if (d.isCluster && !d.name.contains("JBL", true)) {
                                ScooterBadge("Device")
                            } else {
                                IconCircle(
                                    if (d.name.contains("JBL", true)) Icons.Rounded.Headphones
                                    else Icons.Rounded.Bluetooth,
                                    "Device",
                                )
                            }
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


/** Static device/cloud information, after the cluster controls. */

/** Permissions stay above the Log out button at the very bottom. */

/** One shared add form, used by the More card and the full-screen list. */
@Composable
internal fun IssueForm() {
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
internal fun IssueRow(issue: ServiceIssue, onClick: () -> Unit) {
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
internal fun IssueOptionsDialog(issue: ServiceIssue, onDismiss: () -> Unit) {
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

/** Full-screen list reached from Show more; adding here writes to the cloud. */
@Composable
fun AllServiceIssuesScreen(onBack: () -> Unit) {
    val issues by CloudGarageStore.issues.collectAsState()
    var selected by remember { mutableStateOf<ServiceIssue?>(null) }
    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberPersistentScrollState())) {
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
        Text(label, fontSize = 11.sp, maxLines = 1, softWrap = false)
    }
}

/** Five slanted segments like TVS Connect's speedometer brightness control. */
@Composable
internal fun BrightnessSegments(level: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.WbSunny, "Dim", Modifier.size(16.dp),
            tint = JupiterColors.OnSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (1..5).forEach { step ->
                // 48dp touch height; the slanted bar itself stays 12dp.
                Box(Modifier.weight(1f).height(JupiterMetrics.MinTouch)
                    .semantics {
                        contentDescription = "Brightness level $step of 5"
                        selected = step == level
                    }
                    .clickable {
                        ClusterRepository.setIllumination(step)
                        // Write only when the rider changes the slider. The
                        // cluster keeps the value, so reopening the app or
                        // reconnecting never re-applies or flickers it.
                        ClusterRepository.applyClusterSettings(writeRideMode = false)
                    }) {
                  Box(Modifier.fillMaxWidth().height(12.dp)
                    .align(Alignment.Center)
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


/** Mirrors TVS Connect's Cluster Notifications screen (no Facebook option). */

/** Devices at the top, all settings below, in one scrollable "More" tab. */

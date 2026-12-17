package com.jupiterconnect.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jupiterconnect.BuildConfig
import com.jupiterconnect.R
import com.jupiterconnect.ui.theme.JupiterColors
import com.jupiterconnect.protocol.ScannedDevice
import com.jupiterconnect.session.CloudGarageStore
import com.jupiterconnect.session.RideStore
import com.jupiterconnect.session.ServiceIssue
import com.jupiterconnect.transport.ClusterRepository

private val MoreBg = Color(0xFF121216)
private val MoreBorder = Color(0xFF2A2A30)
private val MoreGrey = Color(0xFF8A8A8A)
private val MoreRed = Color(0xFFEB0028)
private val MoreRedTint = Color(0xFF2A1015)
private val MoreChipBg = Color(0xFF1C1C22)

private enum class MoreRoute {
    Main, ClusterDisplay, Notifications, Overspeed, Greeting,
    ServiceIssues, Permissions, CloudSync, Manual,
}

/**
 * More tab: a short grouped menu (profile, cluster, quick toggles, settings
 * rows, log out, version) with slide-in sub-screens. Every control keeps the
 * state and logic it had in the old single-scroll layout; the existing cards
 * moved wholesale into the sub-screens.
 */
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
    locationGranted: Boolean,
    notificationsGranted: Boolean,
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
    onRequestPermissions: () -> Unit = {},
    onDrivingModeNeeded: () -> Unit = {},
) {
    var route by remember { mutableStateOf(MoreRoute.Main) }
    BackHandler(enabled = route != MoreRoute.Main) { route = MoreRoute.Main }
    JupiterShell("More", "DEVICES & SETTINGS", 4, onTab, {}) {
        Spacer(Modifier.height(4.dp))
        AnimatedContent(
            targetState = route,
            transitionSpec = {
                val dir = if (targetState == MoreRoute.Main) -1 else 1
                (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { dir * it / 3 } +
                    fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { -dir * it / 3 } +
                        fadeOut(tween(220)))
            },
            label = "moreNav",
        ) { current ->
            when (current) {
                MoreRoute.Main -> MoreMain(
                    devices = devices,
                    rememberedAddress = rememberedAddress,
                    bluetoothOn = bluetoothOn,
                    bleReady = bleReady,
                    onEnableBluetooth = onEnableBluetooth,
                    onScan = onScan,
                    onConnect = onConnect,
                    onForget = onForget,
                    notificationAccess = notificationAccess,
                    locationGranted = locationGranted,
                    notificationsGranted = notificationsGranted,
                    contactsGranted = contactsGranted,
                    callLogGranted = callLogGranted,
                    phoneMirroring = phoneMirroring,
                    onPhoneMirroring = onPhoneMirroring,
                    mirroring = mirroring,
                    onMirroring = onMirroring,
                    email = email,
                    onSignOut = onSignOut,
                    onRoute = { route = it },
                    onDrivingModeNeeded = onDrivingModeNeeded,
                )
                MoreRoute.ClusterDisplay -> MoreSubScreen(
                    "CLUSTER DISPLAY", "Display", { route = MoreRoute.Main }) {
                    DisplaySubScreen()
                }
                MoreRoute.Notifications -> MoreSubScreen(
                    "NOTIFICATIONS", "Notifications", { route = MoreRoute.Main }) {
                    NotificationsSubScreen(phoneMirroring, onPhoneMirroring, mirroring, onMirroring)
                }
                MoreRoute.Overspeed -> MoreSubScreen(
                    "OVERSPEED ALERT", "Speed alert", { route = MoreRoute.Main }) {
                    SpeedAlertSubScreen()
                }
                MoreRoute.Greeting -> MoreSubScreen(
                    "RIDER GREETING", "Rider greeting", { route = MoreRoute.Main }) {
                    GreetingSubScreen(onPickPhoto)
                }
                MoreRoute.ServiceIssues -> MoreSubScreen(
                    "SERVICE ISSUES", "Service issues", { route = MoreRoute.Main }) {
                    ServiceIssuesSubScreen()
                }
                MoreRoute.Permissions -> MoreSubScreen(
                    "PERMISSIONS", "Permissions", { route = MoreRoute.Main }) {
                    PermissionsSubScreen(
                        notificationAccess, bleReady, locationGranted, notificationsGranted,
                        contactsGranted, callLogGranted,
                        onNotificationAccess, onRequestPermissions, onEnableBluetooth,
                    )
                }
                MoreRoute.CloudSync -> MoreSubScreen(
                    "CLOUD SYNC", "Cloud sync", { route = MoreRoute.Main }) {
                    CloudSyncSubScreen(onSync, email)
                }
                MoreRoute.Manual -> MoreSubScreen(
                    "USER MANUAL", "Manual", { route = MoreRoute.Main }) {
                    ManualScreen()
                }
            }
        }
    }
}

@Composable
private fun MoreSubScreen(
    kicker: String,
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 48dp touch target around the 36dp visual circle.
            Box(
                Modifier
                    .size(48.dp)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MoreBg)
                        .border(0.5.dp, MoreBorder, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back",
                        Modifier.size(18.dp), JupiterColors.OnSurface)
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(kicker, fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey,
                    maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.Medium,
                    color = Color.White, maxLines = 1)
            }
            Spacer(Modifier.size(48.dp))
        }
        content()
    }
}

/**
 * Shared switch for the More screens: compact 44x26 pill, red when on,
 * dark grey when off, white thumb sliding between the edges.
 */
@Composable
private fun MoreSwitch(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val thumbX by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (checked) 21f else 3f,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "moreSwitch",
    )
    // 48dp tall touch area; the visible track stays 44x26, centred in it.
    Box(
        Modifier
            .width(52.dp)
            .height(48.dp)
            .clickable(role = Role.Switch, enabled = enabled) { onChange(!checked) }
            .semantics {
                role = Role.Switch
                stateDescription = if (checked) "On" else "Off"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(44.dp)
                .height(26.dp)
                .clip(RoundedCornerShape(50.dp))
                .background(if (checked) MoreRed else MoreBorder)
                .alpha(if (enabled) 1f else 0.38f),
        ) {
            Box(
                Modifier
                    .offset { IntOffset(thumbX.dp.roundToPx(), 0) }
                    .size(20.dp)
                    .align(Alignment.CenterStart)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}

/** Ask the system battery-optimization exemption (OxygenOS kills screen-off BLE without it). */
private fun requestIgnoreBatteryOptimizations(context: Context) {
    val intent = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}"),
    )
    val launched = runCatching { context.startActivity(intent) }.isSuccess
    if (!launched) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}

/** 48dp pill button: filled red, or red outline with red text. */
@Composable
private fun MorePillButton(
    label: String,
    icon: ImageVector?,
    filled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val fg = if (filled) Color.White else MoreRed
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50.dp))
            .background(if (filled) MoreRed else Color.Transparent)
            .then(if (!filled) Modifier.border(1.dp, MoreRed, RoundedCornerShape(50.dp)) else Modifier)
            .pressClickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, "Open $label", Modifier.size(18.dp), fg)
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1)
    }
}

/** Segmented chip: selected gets the red-tint fill with a 1dp red border. */
@Composable
private fun SegmentChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50.dp))
            .background(if (selected) MoreRedTint else MoreChipBg)
            .border(1.dp, if (selected) MoreRed else MoreBorder, RoundedCornerShape(50.dp))
            .pressClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            color = if (selected) MoreRed else Color.White, maxLines = 1)
    }
}

/** Settings row with a trailing switch (badged icon, title, grey subtitle). */
@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    SettingsSwitchRowImpl(
        rememberVectorPainter(icon), title, subtitle, checked, enabled, onChange)
}

/** Painter overload, for drawable glyphs like the shared scooty vector. */
@Composable
private fun SettingsSwitchRow(
    icon: Painter,
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    SettingsSwitchRowImpl(icon, title, subtitle, checked, enabled, onChange)
}

@Composable
private fun SettingsSwitchRowImpl(
    icon: Painter,
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape)
                .background(if (enabled) MoreRedTint else MoreChipBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, "$title icon", Modifier.size(17.dp),
                if (enabled) MoreRed else MoreGrey.copy(alpha = 0.38f))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).alpha(if (enabled) 1f else 0.38f)) {
            Text(title, fontSize = 14.sp, color = Color.White, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, fontSize = 12.sp, color = MoreGrey, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        MoreSwitch(checked, onChange, enabled)
    }
}

@Composable
private fun MoreCard(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(MoreBg)
            .border(0.5.dp, MoreBorder, RoundedCornerShape(22.dp))
            .padding(padding),
        content = content,
    )
}

@Composable
private fun MoreMain(
    devices: List<ScannedDevice>,
    rememberedAddress: String?,
    bluetoothOn: Boolean,
    bleReady: Boolean,
    onEnableBluetooth: () -> Unit,
    onScan: () -> Unit,
    onConnect: (String) -> Unit,
    onForget: () -> Unit,
    notificationAccess: Boolean,
    locationGranted: Boolean,
    notificationsGranted: Boolean,
    contactsGranted: Boolean,
    callLogGranted: Boolean,
    phoneMirroring: Boolean,
    onPhoneMirroring: (Boolean) -> Unit,
    mirroring: Boolean,
    onMirroring: (Boolean) -> Unit,
    email: String?,
    onSignOut: () -> Unit,
    onRoute: (MoreRoute) -> Unit,
    onDrivingModeNeeded: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ProfileCard(email, onRoute)
        ClusterCard(
            devices, rememberedAddress, bluetoothOn, bleReady,
            onEnableBluetooth, onScan, onConnect, onForget,
            onDrivingModeNeeded,
        )
        ClusterMetricsCard()
        QuickToggles(phoneMirroring, onPhoneMirroring, mirroring, onMirroring)
        SettingsListCard(
            bleReady, locationGranted, notificationsGranted,
            notificationAccess, contactsGranted, callLogGranted, onRoute,
        )
        if (email != null) {
            LogoutButton(onSignOut)
        }
        Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            Modifier.fillMaxWidth().padding(top = 2.dp),
            fontSize = 11.sp, color = MoreGrey, textAlign = TextAlign.Center,
            maxLines = 1)
    }
}

@Composable
private fun ProfileCard(email: String?, onRoute: (MoreRoute) -> Unit) {
    val riderName by ClusterRepository.riderName.collectAsState()
    val syncLabel by CloudGarageStore.lastSyncLabel.collectAsState()
    val initial = riderName.trim().firstOrNull()?.uppercase() ?: "R"
    MoreCard(Modifier.fillMaxWidth().clickable { onRoute(MoreRoute.Greeting) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(MoreRedTint),
                contentAlignment = Alignment.Center,
            ) {
                Text(initial, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = MoreRed)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(riderName.ifBlank { "Rider" }, fontSize = 15.sp,
                    fontWeight = FontWeight.Medium, color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(email ?: "Not signed in", fontSize = 12.sp, color = MoreGrey,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50.dp))
                    .background(MoreChipBg)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.CloudDone, "Cloud sync",
                    Modifier.size(14.dp), MoreGrey)
                Spacer(Modifier.width(4.dp))
                Text(syncLabel, Modifier.widthIn(max = 110.dp), fontSize = 11.sp,
                    color = MoreGrey, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClusterCard(
    devices: List<ScannedDevice>,
    rememberedAddress: String?,
    bluetoothOn: Boolean,
    bleReady: Boolean,
    onEnableBluetooth: () -> Unit,
    onScan: () -> Unit,
    onConnect: (String) -> Unit,
    onForget: () -> Unit,
    onDrivingModeNeeded: () -> Unit = {},
) {
    var connectResult by remember { mutableStateOf("") }
    var showSheet by remember { mutableStateOf(false) }
    val driving by ClusterRepository.drivingMode.collectAsState()
    val link by ClusterRepository.telemetry.collectAsState()
    val scanning by ClusterRepository.scanning.collectAsState()
    // Once the link is up the sheet has done its job; back also dismisses it.
    LaunchedEffect(link.connected) {
        if (link.connected) {
            showSheet = false
            // Clear the tapped "Connecting to..." result or it sticks on
            // the card forever after a successful link-up.
            connectResult = ""
        }
    }
    androidx.activity.compose.BackHandler(enabled = showSheet) { showSheet = false }
    val visibleDevices = if (bluetoothOn) devices else emptyList()
    fun connect(address: String?, name: String = "the bike"): Boolean {
        connectResult = when {
            !bleReady -> "Grant Bluetooth permissions first (More → Settings)"
            !bluetoothOn -> "Turn on Bluetooth first"
            !driving -> {
                // No grey fine print: a short popup explains, then hands
                // over to Home where the driving-mode bike icon lives.
                showSheet = false
                onDrivingModeNeeded()
                ""
            }
            address == null -> "No device remembered"
            else -> {
                onConnect(address)
                "Connecting to $name..."
            }
        }
        return connectResult.startsWith("Connecting")
    }
    val deviceTitle = devices.firstOrNull { it.address == rememberedAddress }?.name
        ?: rememberedAddress ?: "No device remembered"

    MoreCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(CircleShape)
                    .background(if (bluetoothOn) MoreRedTint else MoreChipBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (bluetoothOn) Icons.Rounded.Bluetooth else Icons.Rounded.BluetoothDisabled,
                    "Bluetooth", Modifier.size(17.dp),
                    if (bluetoothOn) MoreRed else MoreGrey,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("CLUSTER", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
                Text(deviceTitle, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Jupiter 125 · SmartXonnect BLE", fontSize = 12.sp, color = MoreGrey,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!bluetoothOn) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MoreChipBg)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Bluetooth, "Bluetooth off", Modifier.size(16.dp), MoreRed)
                Spacer(Modifier.width(8.dp))
                Text("Bluetooth is off", Modifier.weight(1f), fontSize = 13.sp, color = Color.White)
                Text("Turn on", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MoreRed,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50.dp))
                        .clickable { onEnableBluetooth() }
                        .padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MorePillButton("Reconnect", Icons.Rounded.Refresh, filled = true,
                modifier = Modifier.weight(1f)) {
                // Prefer the discovered cluster (TVSHD...) over a stale
                // remembered TVSBT audio device.
                val cluster = devices.firstOrNull { it.isCluster }
                connect(cluster?.address ?: rememberedAddress,
                    cluster?.name ?: "the bike")
            }
            MorePillButton("Scan", Icons.Rounded.Radar, filled = false,
                modifier = Modifier.weight(1f)) {
                onScan()
                showSheet = true
            }
        }
        if (connectResult.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(connectResult, fontSize = 11.sp, color = MoreGrey)
        }
        if (rememberedAddress != null) {
            TextButton(onForget, Modifier.fillMaxWidth()) {
                Text("Forget device", fontSize = 13.sp, color = MoreRed)
            }
        }
    }

    if (showSheet) {
        // Centered popup (not a bottom sheet): the device list floats in the
        // middle of the screen over the dim scrim. Same close behaviours:
        // system back, scrim tap, connecting, or link-up (LaunchedEffect above).
        Dialog(
            onDismissRequest = { showSheet = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                Modifier.fillMaxSize().padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp)
                    .heightIn(max = 560.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MoreBg)
                    .border(1.dp, MoreBorder, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberPersistentScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Nearby devices", Modifier.weight(1f), fontSize = 17.sp,
                        fontWeight = FontWeight.Medium, color = Color.White)
                    if (scanning) {
                        CircularProgressIndicator(
                            Modifier.size(16.dp), color = MoreRed, strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Scanning…", fontSize = 12.sp, color = MoreGrey)
                    } else {
                        Text("${visibleDevices.size} found", fontSize = 12.sp, color = MoreGrey)
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (connectResult.isNotBlank()) {
                    Text(connectResult, fontSize = 11.sp, color = MoreGrey)
                    Spacer(Modifier.height(8.dp))
                }
                if (visibleDevices.isEmpty()) {
                    Text(
                        when {
                            scanning -> "Looking for nearby devices…"
                            bluetoothOn ->
                                "No devices found. Make sure the scooter ignition is on."
                            else -> "Bluetooth is off - turn it on to scan."
                        },
                        fontSize = 13.sp, color = MoreGrey,
                    )
                    if (!scanning && bluetoothOn) {
                        Spacer(Modifier.height(10.dp))
                        MorePillButton("Scan again", Icons.Rounded.Radar, filled = false,
                            modifier = Modifier.fillMaxWidth()) { onScan() }
                    }
                }
                visibleDevices.forEach { d ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MoreChipBg)
                            .clickable {
                                if (connect(d.address, d.name)) showSheet = false
                            }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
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
                            Text(d.name, fontSize = 14.sp, color = Color.White,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(d.address, fontSize = 12.sp, color = MoreGrey, maxLines = 1)
                        }
                        Text("${d.rssi} dBm", fontSize = 12.sp, color = MoreGrey)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(24.dp))
            }
            }
        }
    }
}

/**
 * Probe metrics in their own card on the More screen. "--" until the dash
 * (live rows) or the last recorded ride reports a value; the Δ rows are raw
 * counter deltas with no derived unit yet.
 */
@Composable
private fun ClusterMetricsCard() {
    val telemetry by ClusterRepository.telemetry.collectAsState()
    val rides by RideStore.rides.collectAsState()
    val last = rides.firstOrNull()
    val serviceSeen = telemetry.softwareVersion > 0 || telemetry.vehicleModel > 0 ||
        telemetry.backlightMode > 0
    fun shown(value: Int, suffix: String = "") = if (value > 0) "$value$suffix" else "--"
    MoreCard(Modifier.fillMaxWidth()) {
        Text("CLUSTER METRICS", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
        Spacer(Modifier.height(10.dp))
        Text("LIVE", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricRow("Cluster avg", shown(telemetry.averageSpeedKmh, " km/h"))
            MetricRow("ISS count", shown(telemetry.issCount))
            MetricRow("Software", shown(telemetry.softwareVersion))
            MetricRow("Model", shown(telemetry.vehicleModel))
            MetricRow("Theme", if (serviceSeen && telemetry.clusterTheme in 0..3)
                "${telemetry.clusterTheme + 1} of 4" else "--")
            MetricRow("Dash brightness", shown(telemetry.backlightMode))
        }
        Spacer(Modifier.height(12.dp))
        Text("LAST RIDE", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricRow("ISS stops", shown(last?.issStops ?: 0))
            MetricRow("Cluster avg", shown(last?.clusterAvgSpeedKmh ?: 0, " km/h"))
            MetricRow("Inj. volume Δ", shown(last?.injVolDelta ?: 0))
            MetricRow("Engine run Δ", shown(last?.engineRunDelta ?: 0))
            MetricRow("Distance Δ", shown(last?.distTravDelta ?: 0))
            MetricRow("Inj. time max", shown(last?.injTimeMax ?: 0))
            MetricRow("ISG blink max", shown(last?.isgBlinkMax ?: 0))
            MetricRow("OTA max", shown(last?.otaMax ?: 0))
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 13.sp, color = MoreGrey)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color.White)
    }
}

@Composable
private fun QuickToggles(
    phoneMirroring: Boolean,
    onPhoneMirroring: (Boolean) -> Unit,
    mirroring: Boolean,
    onMirroring: (Boolean) -> Unit,
) {
    val dnd by ClusterRepository.clusterDnd.collectAsState()
    val trafficEnabled by ClusterRepository.trafficEnabled.collectAsState()
    val othersEnabled = !dnd
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            QuickToggleTile(
                Icons.Rounded.Call, "Calls and messages", phoneMirroring, othersEnabled,
                onPhoneMirroring, Modifier.weight(1f).fillMaxHeight(),
            )
            QuickToggleTile(
                Icons.Rounded.Navigation, "Navigation mirroring", mirroring, othersEnabled,
                onMirroring, Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Row(
            Modifier.height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            QuickToggleTile(
                Icons.Rounded.Traffic, "Traffic screens", trafficEnabled, othersEnabled,
                { ClusterRepository.setTrafficEnabled(it) }, Modifier.weight(1f).fillMaxHeight(),
            )
            QuickToggleTile(
                Icons.Rounded.NightsStay, "Do not disturb", dnd, true,
                { ClusterRepository.setClusterDnd(it) }, Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun QuickToggleTile(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    MoreCard(modifier, padding = 12.dp) {
        Column(Modifier.fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (enabled) MoreRedTint else MoreChipBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, "$label icon", Modifier.size(17.dp),
                        if (enabled) MoreRed else MoreGrey.copy(alpha = 0.38f))
                }
                Spacer(Modifier.weight(1f))
                MoreSwitch(checked, onChange, enabled)
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(10.dp))
            Text(label, Modifier.alpha(if (enabled) 1f else 0.38f),
                fontSize = 13.sp, color = Color.White, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SettingsListCard(
    bleReady: Boolean,
    locationGranted: Boolean,
    notificationsGranted: Boolean,
    notificationAccess: Boolean,
    contactsGranted: Boolean,
    callLogGranted: Boolean,
    onRoute: (MoreRoute) -> Unit,
) {
    val illumination by ClusterRepository.illumination.collectAsState()
    val rideMode by ClusterRepository.rideMode.collectAsState()
    val phoneMirroring by ClusterRepository.phoneMirroring.collectAsState()
    val whatsapp by ClusterRepository.whatsappNotifications.collectAsState()
    val instagram by ClusterRepository.instagramNotifications.collectAsState()
    val weather by ClusterRepository.weatherNotifications.collectAsState()
    val sports by ClusterRepository.sportsNotifications.collectAsState()
    val overspeedOn by ClusterRepository.highSpeedAlert.collectAsState()
    val overspeedLimit by ClusterRepository.highSpeedAlertSpeed.collectAsState()
    val riderName by ClusterRepository.riderName.collectAsState()
    val riderNameOn by ClusterRepository.riderNameEnabled.collectAsState()
    val issues by CloudGarageStore.issues.collectAsState()
    val autoSync by ClusterRepository.autoSyncEnabled.collectAsState()
    val syncLabel by CloudGarageStore.lastSyncLabel.collectAsState()
    val rideCount by RideStore.rides.collectAsState()

    val modeLabel = when (rideMode) {
        6 -> "M6"; 10 -> "M10"; else -> "M7"
    }
    val enabledApps = buildList {
        if (phoneMirroring) add("Calls & messages")
        if (whatsapp) add("WhatsApp")
        if (instagram) add("Instagram")
        if (weather) add("Weather")
        if (sports) add("Sports")
    }
    val granted = listOf(
        bleReady, locationGranted, notificationsGranted,
        notificationAccess, contactsGranted, callLogGranted,
    ).count { it }
    val cloudSubtitle = listOf(
        if (autoSync) "Auto on" else "Auto off",
        "${rideCount.size} rides",
        syncLabel.takeIf { it.isNotBlank() },
    ).filterNotNull().joinToString(" · ")

    MoreCard(Modifier.fillMaxWidth(), padding = 0.dp) {
        SettingsRow(
            Icons.Rounded.BrightnessHigh, "Cluster display",
            "Brightness $illumination · Mode $modeLabel · Trips", null,
        ) { onRoute(MoreRoute.ClusterDisplay) }
        SettingsDivider()
        SettingsRow(
            Icons.Rounded.Notifications, "Notifications",
            enabledApps.joinToString(", ").ifBlank { "None on" }, null,
        ) { onRoute(MoreRoute.Notifications) }
        SettingsDivider()
        SettingsRow(
            Icons.Rounded.Speed, "Overspeed alert",
            if (overspeedOn) "On · $overspeedLimit km/h" else "Off", null,
        ) { onRoute(MoreRoute.Overspeed) }
        SettingsDivider()
        SettingsRow(
            Icons.Rounded.SentimentSatisfied, "Rider greeting",
            "${riderName.ifBlank { "Rider" }} · ${if (riderNameOn) "On connect" else "Off"}", null,
        ) { onRoute(MoreRoute.Greeting) }
        SettingsDivider()
        SettingsRow(
            Icons.Rounded.Build, "Service issues",
            issues.firstOrNull()?.title ?: "No open issues",
            if (issues.isNotEmpty()) "${issues.size} open" else null,
        ) { onRoute(MoreRoute.ServiceIssues) }
        SettingsDivider()
        SettingsRow(
            Icons.Rounded.Shield, "Permissions",
            "$granted of 6 granted",
            if (granted < 6) "${6 - granted} to fix" else null,
        ) { onRoute(MoreRoute.Permissions) }
        SettingsDivider()
        SettingsRow(
            Icons.Rounded.CloudSync, "Cloud sync", cloudSubtitle, null,
        ) { onRoute(MoreRoute.CloudSync) }
        SettingsDivider()
        SettingsRow(
            Icons.Rounded.MenuBook, "User manual",
            "Setup, every feature, troubleshooting and the technology", null,
        ) { onRoute(MoreRoute.Manual) }
    }
}

@Composable
private fun SettingsDivider() {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(MoreBorder),
    )
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badge: String?,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(MoreRedTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, "$title icon", Modifier.size(17.dp), MoreRed)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = Color.White, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 12.sp, color = MoreGrey, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (badge != null) {
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50.dp)).background(MoreRedTint)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(badge, fontSize = 11.sp, color = MoreRed, maxLines = 1)
            }
            Spacer(Modifier.width(4.dp))
        }
        Icon(Icons.Rounded.ChevronRight, "Open $title", Modifier.size(20.dp), MoreGrey)
    }
}

@Composable
private fun LogoutButton(onSignOut: () -> Unit) {
    var showDialog by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50.dp))
            .border(1.dp, MoreRed, RoundedCornerShape(50.dp))
            .clickable { showDialog = true },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Logout, "Log out", Modifier.size(18.dp), MoreRed)
            Spacer(Modifier.width(8.dp))
            Text("Log out", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MoreRed)
        }
    }
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = JupiterColors.High,
            title = { Text("Log out?", color = JupiterColors.OnSurface) },
            text = {
                Text("You'll need to sign in again to use Jupiter Connect.",
                    color = JupiterColors.OnSurfaceVariant)
            },
            confirmButton = {
                TextButton(onClick = {
                    showDialog = false
                    onSignOut()
                }) { Text("Log out", color = MoreRed) }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Cancel", color = MoreGrey)
                }
            },
        )
    }
}

@Composable
private fun DisplaySubScreen() {
    val illumination by ClusterRepository.illumination.collectAsState()
    val mode by ClusterRepository.rideMode.collectAsState()
    val status by ClusterRepository.settingsStatus.collectAsState()
    val tripA by RideStore.tripA.collectAsState()
    val tripB by RideStore.tripB.collectAsState()
    val telemetry by ClusterRepository.telemetry.collectAsState()
    // Raw cluster-reported values, shown only when the dash actually reports
    // them (0 = never seen on this bike). Backlight is the raw high-nibble
    // value, not the 1-5 slider above — its scale is calibrated from the
    // per-ride METRICS frame-log line.
    val clusterInfo = buildList {
        if (telemetry.softwareVersion > 0 || telemetry.vehicleModel > 0 ||
            telemetry.backlightMode > 0
        ) {
            if (telemetry.clusterTheme in 0..3) {
                add("Theme" to "${telemetry.clusterTheme + 1} of 4")
            }
            if (telemetry.softwareVersion > 0) {
                add("Software" to "${telemetry.softwareVersion}")
            }
            if (telemetry.vehicleModel > 0) {
                add("Model" to "${telemetry.vehicleModel}")
            }
            if (telemetry.backlightMode > 0) {
                add("Dash brightness" to "${telemetry.backlightMode}")
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MoreCard(Modifier.fillMaxWidth()) {
            Text("BRIGHTNESS", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
            Spacer(Modifier.height(10.dp))
            BrightnessSegments(illumination)
            Spacer(Modifier.height(8.dp))
            Text("Level $illumination of 5", Modifier.fillMaxWidth(), fontSize = 12.sp,
                color = MoreGrey, textAlign = TextAlign.End)
        }
        MoreCard(Modifier.fillMaxWidth()) {
            Text("RIDE MODE", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // No Auto mode (removed): M6/M7/M10 only. A legacy stored
                // Auto (0) displays as M7, the official default mode.
                val shownMode = if (mode == 0) 7 else mode
                listOf("M6" to 6, "M7" to 7, "M10" to 10).forEach { (name, code) ->
                    SegmentChip(name, shownMode == code, Modifier.weight(1f)) {
                        ClusterRepository.setRideMode(code)
                        ClusterRepository.applyClusterSettings()
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Info, "Status", Modifier.size(14.dp), MoreGrey)
                Spacer(Modifier.width(6.dp))
                Text(status, fontSize = 12.sp, color = MoreGrey, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        MoreCard(Modifier.fillMaxWidth()) {
            Text("TRIP METERS", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TripTile("Trip A", Modifier.weight(1f), tripA,
                    onShow = { ClusterRepository.sendTrip(0, false) },
                    onReset = { ClusterRepository.sendTrip(0, true) })
                TripTile("Trip B", Modifier.weight(1f), tripB,
                    onShow = { ClusterRepository.sendTrip(1, false) },
                    onReset = { ClusterRepository.sendTrip(1, true) })
            }
        }
        if (clusterInfo.isNotEmpty()) {
            MoreCard(Modifier.fillMaxWidth()) {
                Text("CLUSTER", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    clusterInfo.forEach { (label, value) ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, Modifier.weight(1f), fontSize = 13.sp, color = MoreGrey)
                            Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TripTile(
    title: String,
    modifier: Modifier = Modifier,
    values: Triple<Double, Int, Boolean> = Triple(0.0, 0, false),
    onShow: () -> Unit,
    onReset: () -> Unit,
) {
    val (km, economy, hasData) = values
    val valueLine = when {
        !hasData -> "No data yet - tap Show while connected"
        economy > 0 -> "%.1f km · %d km/L".format(km, economy)
        else -> "%.1f km".format(km)
    }
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MoreChipBg)
            .padding(10.dp),
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
        Spacer(Modifier.height(4.dp))
        Text(valueLine, fontSize = 11.sp, color = MoreGrey, maxLines = 2)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MorePillButton("Show", null, filled = true, modifier = Modifier.weight(1f)) { onShow() }
            MorePillButton("Reset", null, filled = false, modifier = Modifier.weight(1f)) { onReset() }
        }
    }
}

@Composable
private fun NotificationsSubScreen(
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
    val socialCounts by ClusterRepository.socialCounts.collectAsState()
    val trafficEnabled by ClusterRepository.trafficEnabled.collectAsState()
    val coachOn by ClusterRepository.coachComments.collectAsState()
    val othersEnabled = !dnd
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("CLUSTER", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
        MoreCard(Modifier.fillMaxWidth()) {
            SettingsSwitchRow(Icons.Rounded.Call, "Calls and messages", null,
                phoneMirroring, othersEnabled, onPhoneMirroring)
            SettingsDivider()
            SettingsSwitchRow(Icons.Rounded.Navigation, "Navigation mirroring", null,
                mirroring, othersEnabled, onMirroring)
            SettingsDivider()
            SettingsSwitchRow(Icons.Rounded.Traffic, "Traffic screens", null,
                trafficEnabled, othersEnabled) { ClusterRepository.setTrafficEnabled(it) }
            SettingsDivider()
            SettingsSwitchRow(Icons.Rounded.NightsStay, "Do not disturb",
                "Hide cluster notification cards", dnd) {
                ClusterRepository.setClusterDnd(it)
            }
        }
        Text("SOCIAL", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
        MoreCard(Modifier.fillMaxWidth()) {
            SettingsSwitchRow(Icons.Rounded.ChatBubble, "WhatsApp", null,
                whatsapp, othersEnabled) { ClusterRepository.setWhatsappNotifications(it) }
            SettingsDivider()
            SettingsSwitchRow(Icons.Rounded.CameraAlt, "Instagram", null,
                instagram, othersEnabled) { ClusterRepository.setInstagramNotifications(it) }
            SettingsDivider()
            Row(
                Modifier.fillMaxWidth()
                    .clickable { ClusterRepository.clearSocialCounts() }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(MoreRedTint),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Refresh, "Clear counters icon",
                        Modifier.size(17.dp), MoreRed)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Clear counters", fontSize = 14.sp, color = Color.White, maxLines = 1)
                    Text(
                        "WhatsApp ${socialCounts.first} · Instagram ${socialCounts.third}",
                        fontSize = 12.sp, color = MoreGrey, maxLines = 1,
                    )
                }
                Text("Clear", fontSize = 13.sp, color = MoreRed, maxLines = 1)
            }
        }
        Text("OTHERS", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
        MoreCard(Modifier.fillMaxWidth()) {
            SettingsSwitchRow(Icons.Rounded.WbSunny, "Weather", null,
                weather, othersEnabled) { ClusterRepository.setWeatherNotifications(it) }
            SettingsDivider()
            SettingsSwitchRow(Icons.Rounded.EmojiEvents, "Sports", null,
                sports, othersEnabled) { ClusterRepository.setSportsNotifications(it) }
            SettingsDivider()
            SettingsSwitchRow(painterResource(R.drawable.ic_scooter), "Ride coach comments",
                "Tips on ride cards and the latest fuel fill",
                coachOn, othersEnabled) { ClusterRepository.setCoachComments(it) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedAlertSubScreen() {
    val alert by ClusterRepository.highSpeedAlert.collectAsState()
    val limit by ClusterRepository.highSpeedAlertSpeed.collectAsState()
    val link by ClusterRepository.telemetry.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MoreCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("ALERT AT", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$limit", fontSize = 48.sp, fontWeight = FontWeight.Medium,
                        color = Color.White, maxLines = 1, softWrap = false,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"))
                    Spacer(Modifier.width(4.dp))
                    Text("km/h", fontSize = 14.sp, color = MoreGrey,
                        modifier = Modifier.padding(bottom = 8.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text("Shown on the cluster dash only", fontSize = 12.sp, color = MoreGrey)
            }
            Spacer(Modifier.height(14.dp))
            Slider(
                value = limit.toFloat(),
                onValueChange = {
                    ClusterRepository.setHighSpeedAlertSpeed(kotlin.math.round(it).toInt())
                },
                valueRange = 40f..80f,
                steps = 39, // every km/h from 40 to 80
                thumb = {
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(Color.White)
                            .border(3.dp, MoreRed, CircleShape),
                    )
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = MoreRed,
                    inactiveTrackColor = MoreBorder,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("40", fontSize = 11.sp, color = MoreGrey)
                Text("60", fontSize = 11.sp, color = MoreGrey)
                Text("80", fontSize = 11.sp, color = MoreGrey)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(40, 50, 60, 70, 80).forEach { v ->
                    SegmentChip("$v", limit == v, Modifier.weight(1f)) {
                        ClusterRepository.setHighSpeedAlertSpeed(v)
                    }
                }
            }
        }
        MoreCard(Modifier.fillMaxWidth(), padding = 0.dp) {
            Box(Modifier.padding(horizontal = 14.dp)) {
                SettingsSwitchRow(Icons.Rounded.Speed, "Enable speed alerts", null, alert) {
                    ClusterRepository.setHighSpeedAlert(it)
                }
            }
        }
        if (!link.connected) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MoreChipBg)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Info, null, Modifier.size(16.dp), MoreGrey)
                Spacer(Modifier.width(8.dp))
                Text("Applies when the cluster connects", fontSize = 12.sp, color = MoreGrey)
            }
        }
    }
}

@Composable
private fun GreetingSubScreen(onPickPhoto: () -> Unit) {
    val name by ClusterRepository.riderName.collectAsState()
    val showName by ClusterRepository.riderNameEnabled.collectAsState()
    val photoReady by ClusterRepository.riderPhotoReady.collectAsState()
    val photoVersion by ClusterRepository.riderPhotoVersion.collectAsState()
    val context = LocalContext.current
    val photo = remember(photoVersion, photoReady) {
        val file = java.io.File(context.filesDir, "rider_profile.jpg")
        if (photoReady && file.exists()) {
            android.graphics.BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
        } else null
    }
    val initial = name.trim().firstOrNull()?.uppercase() ?: "R"
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MoreCard(Modifier.fillMaxWidth()) {
            Box(
                Modifier.size(88.dp).align(Alignment.CenterHorizontally)
                    .clip(CircleShape).background(MoreRedTint),
                contentAlignment = Alignment.Center,
            ) {
                if (photo != null) {
                    Image(photo, "Rider photo", Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop)
                } else {
                    Text(initial, fontSize = 32.sp, fontWeight = FontWeight.Medium, color = MoreRed)
                }
            }
            Spacer(Modifier.height(12.dp))
            MorePillButton(
                if (photoReady) "Change rider photo" else "Add rider photo",
                Icons.Rounded.PhotoCamera, filled = false,
                modifier = Modifier.fillMaxWidth(),
            ) { onPickPhoto() }
        }
        MoreCard(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = name,
                onValueChange = { ClusterRepository.setRiderName(it) },
                label = { Text("Name shown on the cluster") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            SettingsSwitchRow(Icons.Rounded.Person, "Send greeting on connect", null, showName) {
                ClusterRepository.setRiderNameEnabled(it)
            }
        }
        MoreCard(Modifier.fillMaxWidth()) {
            Text("PREVIEW", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
                    .border(0.5.dp, MoreBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(MoreRedTint),
                    contentAlignment = Alignment.Center,
                ) {
                    if (photo != null) {
                        Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        Text(initial, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = MoreRed)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Hello,", fontSize = 12.sp, color = MoreGrey)
                    Text(name.ifBlank { "Rider" }, fontSize = 16.sp,
                        fontWeight = FontWeight.Medium, color = Color.White,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("This is how the greeting appears on the dash.", fontSize = 11.sp, color = MoreGrey)
        }
    }
}

@Composable
private fun ServiceIssuesSubScreen() {
    val issues by CloudGarageStore.issues.collectAsState()
    var selected by remember { mutableStateOf<ServiceIssue?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier.clip(RoundedCornerShape(50.dp))
                    .background(if (issues.isEmpty()) MoreChipBg else MoreRedTint)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    if (issues.isEmpty()) "All clear" else "${issues.size} open",
                    fontSize = 11.sp,
                    color = if (issues.isEmpty()) MoreGrey else MoreRed,
                    maxLines = 1,
                )
            }
        }
        if (issues.isEmpty()) {
            MoreCard(Modifier.fillMaxWidth()) {
                Text("No issues reported yet.", fontSize = 13.sp, color = MoreGrey)
            }
        } else {
            issues.forEach { issue ->
                MoreCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Row(
                        Modifier.fillMaxWidth().clickable { selected = issue },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(MoreRedTint),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Warning, "Service issue",
                                Modifier.size(17.dp), MoreRed)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(issue.title, fontSize = 14.sp, color = Color.White,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${issue.status} · ${issue.atLabel}", fontSize = 12.sp,
                                color = MoreGrey, maxLines = 1)
                        }
                        Box(
                            Modifier.clip(RoundedCornerShape(50.dp)).background(MoreChipBg)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(issue.severity.uppercase(), fontSize = 11.sp, color = MoreGrey,
                                maxLines = 1)
                        }
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.ChevronRight, "Issue options",
                            Modifier.size(20.dp), MoreGrey)
                    }
                }
            }
        }
        MoreCard(Modifier.fillMaxWidth()) {
            Text("ADD ISSUE", fontSize = 11.sp, letterSpacing = 1.sp, color = MoreGrey)
            Spacer(Modifier.height(10.dp))
            IssueForm()
        }
    }
    selected?.let { issue ->
        IssueOptionsDialog(issue, onDismiss = { selected = null })
    }
}

@Composable
private fun PermissionsSubScreen(
    notificationAccess: Boolean,
    bleReady: Boolean,
    locationGranted: Boolean,
    notificationsGranted: Boolean,
    contactsGranted: Boolean,
    callLogGranted: Boolean,
    onNotificationAccess: () -> Unit,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
) {
    data class PermItem(
        val icon: ImageVector, val title: String, val reason: String,
        val ok: Boolean, val fix: () -> Unit,
    )
    val items = listOf(
        PermItem(Icons.Rounded.Bluetooth, "Bluetooth connect and scan",
            if (bleReady) "Ready to find and talk to the cluster" else "Needed to talk to the cluster",
            bleReady, onEnableBluetooth),
        PermItem(Icons.Rounded.LocationOn, "Location",
            if (locationGranted) "GPS for parking spot and weather"
            else "Needed for the parked spot and weather",
            locationGranted, onRequestPermissions),
        PermItem(Icons.Rounded.Notifications, "Notifications",
            if (notificationsGranted) "Show cluster alerts on the phone"
            else "Needed for call and message alerts",
            notificationsGranted, onRequestPermissions),
        PermItem(Icons.Rounded.NotificationsActive, "Notification access",
            if (notificationAccess) "Can read Maps and message notifications"
            else "Needed for navigation and call alerts",
            notificationAccess, onNotificationAccess),
        PermItem(Icons.Rounded.Person, "Contacts (caller names)",
            if (contactsGranted) "Caller names shown on the cluster" else "Show who's calling by name",
            contactsGranted, onRequestPermissions),
        PermItem(Icons.Rounded.Call, "Call log (missed calls)",
            if (callLogGranted) "Missed-call count on the cluster" else "Show missed calls on the dash",
            callLogGranted, onRequestPermissions),
    )
    val granted = items.count { it.ok }
    val batteryContext = LocalContext.current
    val batteryLifecycle = LocalLifecycleOwner.current
    fun readIgnoringBattery(): Boolean =
        (batteryContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.isIgnoringBatteryOptimizations(batteryContext.packageName) == true
    // Android's own app-standby kill switch. The OxygenOS switches are
    // separate and cannot be read from an app.
    fun readBgRestricted(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            (batteryContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
                ?.isBackgroundRestricted == true
        } else false
    var ignoringBattery by remember { mutableStateOf(readIgnoringBattery()) }
    var bgRestricted by remember { mutableStateOf(readBgRestricted()) }
    // Both toggles are changed in system Settings while the app is paused, so
    // re-read on every resume. Cached at first compose, the card kept showing
    // Fix even after the rider had already granted the exemption.
    DisposableEffect(batteryLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ignoringBattery = readIgnoringBattery()
                bgRestricted = readBgRestricted()
            }
        }
        batteryLifecycle.lifecycle.addObserver(observer)
        onDispose { batteryLifecycle.lifecycle.removeObserver(observer) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MoreCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(64.dp).semantics {
                        contentDescription = "$granted of 6 permissions granted"
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 6.dp.toPx()
                        val inset = stroke / 2
                        val arc = Size(size.width - inset * 2, size.height - inset * 2)
                        val topLeft = Offset(inset, inset)
                        drawArc(MoreBorder, 0f, 360f, false, topLeft, arc,
                            style = Stroke(stroke, cap = StrokeCap.Round))
                        if (granted > 0) {
                            drawArc(MoreRed, -90f, 360f * granted / 6f, false, topLeft, arc,
                                style = Stroke(stroke, cap = StrokeCap.Round))
                        }
                    }
                    Text("$granted/6", fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        color = Color.White, maxLines = 1)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (granted == 6) "All granted" else "${6 - granted} needs attention",
                        fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White,
                        maxLines = 1,
                    )
                    Text("Permissions let Jupiter Connect reach the cluster, read calls and mirror navigation.",
                        fontSize = 12.sp, color = MoreGrey)
                }
            }
        }
        MoreCard(Modifier.fillMaxWidth()) {
            items.forEachIndexed { index, item ->
                if (index > 0) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(MoreBorder))
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(MoreRedTint),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(item.icon, "${item.title} icon", Modifier.size(17.dp), MoreRed)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, fontSize = 14.sp, color = Color.White, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(item.reason, fontSize = 12.sp, color = MoreGrey, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    if (item.ok) {
                        Icon(Icons.Rounded.Check, "Granted", Modifier.size(20.dp), MoreRed)
                    } else {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50.dp))
                                .border(1.dp, MoreRed, RoundedCornerShape(50.dp))
                                .clickable { item.fix() }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Fix", fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                color = MoreRed, maxLines = 1)
                        }
                    }
                }
            }
        }
        if (!ignoringBattery) {
            MoreCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(MoreRedTint),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Warning, "Battery optimization",
                            Modifier.size(17.dp), MoreRed)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Battery optimization on", fontSize = 14.sp, color = Color.White,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Tap Fix for Android's exemption - OxygenOS switches are below",
                            fontSize = 12.sp, color = MoreGrey, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .border(1.dp, MoreRed, RoundedCornerShape(50.dp))
                            .clickable { requestIgnoreBatteryOptimizations(batteryContext) }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Fix", fontSize = 12.sp, fontWeight = FontWeight.Medium,
                            color = MoreRed, maxLines = 1)
                    }
                }
            }
        }
        if (bgRestricted) {
            MoreCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(MoreRedTint),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Warning, "Background restricted",
                            Modifier.size(17.dp), MoreRed)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("App is background-restricted", fontSize = 14.sp,
                            color = Color.White, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text("Android can freeze the cluster link with the screen off",
                            fontSize = 12.sp, color = MoreGrey, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .border(1.dp, MoreRed, RoundedCornerShape(50.dp))
                            .clickable {
                                runCatching {
                                    batteryContext.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                            .setData(Uri.parse("package:${batteryContext.packageName}")))
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Fix", fontSize = 12.sp, fontWeight = FontWeight.Medium,
                            color = MoreRed, maxLines = 1)
                    }
                }
            }
        }
        if (!ignoringBattery || bgRestricted) {
            // Steps no app can toggle for itself on OxygenOS. OS updates are
            // known to silently revert them, so re-check after every update.
            MoreCard(Modifier.fillMaxWidth()) {
                Column {
                    Text("OnePlus / OxygenOS checklist", fontSize = 14.sp, color = Color.White,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "1. Battery > App battery management > Jupiter Connect: " +
                            "Allow background activity on, Auto-launch on.\n" +
                            "2. Turn off \"Pause app activity if unused\" for the app.\n" +
                            "3. Lock Jupiter Connect in the recent-apps list.\n" +
                            "4. Recheck all three after an OxygenOS update - " +
                            "updates silently revert them.",
                        fontSize = 12.sp, color = MoreGrey)
                }
            }
        }
    }
}

@Composable
private fun CloudSyncSubScreen(
    onSync: () -> Unit,
    email: String?,
    forceErrorForPreview: Boolean = false,
) {
    val syncLabel by CloudGarageStore.lastSyncLabel.collectAsState()
    val appSync by ClusterRepository.syncStatus.collectAsState()
    val autoSync by ClusterRepository.autoSyncEnabled.collectAsState()
    val restoreStatus by RideStore.restoreStatus.collectAsState()
    val rideCount by RideStore.rides.collectAsState()
    var showDetails by remember { mutableStateOf(false) }
    val hasError = forceErrorForPreview ||
        syncLabel.startsWith("Sync error") ||
        appSync.contains("error", ignoreCase = true) ||
        appSync.contains("fail", ignoreCase = true) ||
        restoreStatus.contains("error", ignoreCase = true) ||
        restoreStatus.contains("fail", ignoreCase = true)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MoreCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(MoreRedTint),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.CloudDone, "Cloud sync", Modifier.size(17.dp), MoreRed)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (hasError) "Sync failed" else "Up to date",
                        fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White,
                        maxLines = 1)
                    Text("${rideCount.size} rides · $syncLabel", fontSize = 12.sp,
                        color = MoreGrey, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(12.dp))
            MorePillButton("Sync now", null, filled = true,
                modifier = Modifier.fillMaxWidth()) { onSync() }
        }
        MoreCard(Modifier.fillMaxWidth(), padding = 0.dp) {
            Box(Modifier.padding(horizontal = 14.dp)) {
                SettingsSwitchRow(Icons.Rounded.CloudSync, "Auto sync",
                    email ?: "Not signed in", autoSync) {
                    ClusterRepository.setAutoSync(it)
                }
            }
        }
        if (hasError) {
            var expanded by remember { mutableStateOf(false) }
            val details = listOf(appSync, syncLabel, restoreStatus)
                .filter { it.isNotBlank() }.distinct()
                .ifEmpty { listOf("Unknown sync error") }
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(MoreRedTint)
                    .border(1.dp, MoreRed, RoundedCornerShape(22.dp))
                    .padding(14.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Warning, "Sync failed", Modifier.size(20.dp), MoreRed)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Sync failed", fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                color = Color.White)
                            Text("Check your connection and try Sync now again.",
                                fontSize = 12.sp, color = MoreGrey)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.heightIn(min = 48.dp)
                            .clickable { expanded = !expanded },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Details", fontSize = 13.sp, color = MoreRed)
                        Icon(
                            Icons.Rounded.ExpandMore,
                            if (expanded) "Hide details" else "Show details",
                            Modifier.size(18.dp).graphicsLayer { rotationZ = if (expanded) 180f else 0f },
                            MoreRed,
                        )
                    }
                    AnimatedVisibility(
                        visible = expanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column {
                            Spacer(Modifier.height(6.dp))
                            details.forEach { line ->
                                Text(line, fontSize = 11.sp, color = MoreGrey,
                                    modifier = Modifier.padding(vertical = 2.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}


@Preview(name = "More — Bluetooth off, no device", showBackground = true, widthDp = 400, heightDp = 1100)
@Composable
private fun MorePreviewBluetoothOff() {
    Box(Modifier.background(Color.Black)) {
        MoreScreenV2(
            devices = emptyList(), rememberedAddress = null, bluetoothOn = false,
            onEnableBluetooth = {}, onScan = {}, onConnect = {}, onForget = {},
            notificationAccess = false, bleReady = false, locationGranted = false,
            notificationsGranted = false, contactsGranted = false,
            callLogGranted = false, phoneMirroring = true, onPhoneMirroring = {},
            mirroring = true, onMirroring = {}, email = "rider@example.com",
            onNotificationAccess = {}, onSignOut = {}, onPickPhoto = {},
            onShowAllIssues = {}, onShowAllDevices = {}, onSync = {}, onTab = {},
        )
    }
}

@Preview(name = "More — device remembered and connected", showBackground = true, widthDp = 400, heightDp = 1100)
@Composable
private fun MorePreviewConnected() {
    Box(Modifier.background(Color.Black)) {
        MoreScreenV2(
            devices = listOf(
                ScannedDevice("AA:BB:CC:DD:EE:FF", "TVSHD-4821", -52, true),
                ScannedDevice("11:22:33:44:55:66", "JBL Go", -70, false),
            ),
            rememberedAddress = "AA:BB:CC:DD:EE:FF", bluetoothOn = true,
            onEnableBluetooth = {}, onScan = {}, onConnect = {}, onForget = {},
            notificationAccess = true, bleReady = true, locationGranted = true,
            notificationsGranted = true, contactsGranted = true,
            callLogGranted = true, phoneMirroring = true, onPhoneMirroring = {},
            mirroring = true, onMirroring = {}, email = "rider@example.com",
            onNotificationAccess = {}, onSignOut = {}, onPickPhoto = {},
            onShowAllIssues = {}, onShowAllDevices = {}, onSync = {}, onTab = {},
        )
    }
}

@Preview(name = "More — permissions missing", showBackground = true, widthDp = 400, heightDp = 1100)
@Composable
private fun MorePreviewPermissionsMissing() {
    Box(Modifier.background(Color.Black)) {
        MoreScreenV2(
            devices = emptyList(), rememberedAddress = "AA:BB:CC:DD:EE:FF",
            bluetoothOn = true,
            onEnableBluetooth = {}, onScan = {}, onConnect = {}, onForget = {},
            notificationAccess = false, bleReady = false, locationGranted = false,
            notificationsGranted = false, contactsGranted = false,
            callLogGranted = false, phoneMirroring = false, onPhoneMirroring = {},
            mirroring = false, onMirroring = {}, email = null,
            onNotificationAccess = {}, onSignOut = {}, onPickPhoto = {},
            onShowAllIssues = {}, onShowAllDevices = {}, onSync = {}, onTab = {},
        )
    }
}


@Preview(name = "More inner — Display", showBackground = true, widthDp = 400, heightDp = 760)
@Composable
private fun MorePreviewDisplay() {
    Box(Modifier.background(Color.Black).padding(10.dp)) { DisplaySubScreen() }
}

@Preview(name = "More inner — Notifications", showBackground = true, widthDp = 400, heightDp = 760)
@Composable
private fun MorePreviewNotifications() {
    Box(Modifier.background(Color.Black).padding(10.dp)) {
        NotificationsSubScreen(true, {}, true, {})
    }
}

@Preview(name = "More inner — Speed alert", showBackground = true, widthDp = 400, heightDp = 760)
@Composable
private fun MorePreviewSpeedAlert() {
    Box(Modifier.background(Color.Black).padding(10.dp)) { SpeedAlertSubScreen() }
}

@Preview(name = "More inner — Rider greeting", showBackground = true, widthDp = 400, heightDp = 900)
@Composable
private fun MorePreviewGreeting() {
    Box(Modifier.background(Color.Black).padding(10.dp)) { GreetingSubScreen {} }
}

@Preview(name = "More inner — Service issues", showBackground = true, widthDp = 400, heightDp = 900)
@Composable
private fun MorePreviewServiceIssues() {
    Box(Modifier.background(Color.Black).padding(10.dp)) { ServiceIssuesSubScreen() }
}

@Preview(name = "More inner — Permissions", showBackground = true, widthDp = 400, heightDp = 760)
@Composable
private fun MorePreviewPermissions() {
    Box(Modifier.background(Color.Black).padding(10.dp)) {
        PermissionsSubScreen(false, true, true, false, false, true, {}, {}, {})
    }
}

@Preview(name = "More inner — Permissions granted", showBackground = true, widthDp = 400, heightDp = 760)
@Composable
private fun MorePreviewPermissionsGranted() {
    Box(Modifier.background(Color.Black).padding(10.dp)) {
        PermissionsSubScreen(true, true, true, true, true, true, {}, {}, {})
    }
}

@Preview(name = "More inner — Cloud sync", showBackground = true, widthDp = 400, heightDp = 500)
@Composable
private fun MorePreviewCloudSync() {
    Box(Modifier.background(Color.Black).padding(10.dp)) {
        CloudSyncSubScreen({}, "rider@example.com")
    }
}

@Preview(name = "More inner — Cloud sync error", showBackground = true, widthDp = 400, heightDp = 650)
@Composable
private fun MorePreviewCloudError() {
    Box(Modifier.background(Color.Black).padding(10.dp)) {
        CloudSyncSubScreen({}, "rider@example.com", forceErrorForPreview = true)
    }
}

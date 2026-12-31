package com.jupiterconnect

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jupiterconnect.session.DeviceMemory
import com.jupiterconnect.session.RideStore
import com.jupiterconnect.transport.ClusterRepository
import com.jupiterconnect.transport.ClusterService
import com.jupiterconnect.ui.FindScreenV2
import com.jupiterconnect.ui.MoreScreenV2
import com.jupiterconnect.ui.HomeScreenV2
import com.jupiterconnect.ui.AllRidesScreen
import com.jupiterconnect.ui.RideHistoryScreen
import com.jupiterconnect.ui.AllServiceIssuesScreen
import com.jupiterconnect.ui.LiveGraphScreen
import com.jupiterconnect.ui.WeeklyStatsScreen
import com.jupiterconnect.ui.PermissionStatus
import com.jupiterconnect.ui.RideScreenV2
import com.jupiterconnect.ui.RidesScreenV2
import com.jupiterconnect.ui.rememberReducedMotion

import com.jupiterconnect.ui.PremiumDevicesScreen
import com.jupiterconnect.ui.PremiumFindScreen
import com.jupiterconnect.ui.PremiumHomeScreen
import com.jupiterconnect.ui.PremiumNavigateScreen
import com.jupiterconnect.profile.ClusterImageTransfer
import com.jupiterconnect.ui.PremiumRidesScreen
import com.jupiterconnect.ui.PremiumSettingsScreen
import com.jupiterconnect.ui.theme.JupiterColors
import com.jupiterconnect.ui.theme.JupiterConnectTheme
import com.jupiterconnect.widget.EXTRA_WIDGET_OPEN_DETAIL
import com.jupiterconnect.widget.EXTRA_WIDGET_RIDE_ID
import com.jupiterconnect.widget.EXTRA_WIDGET_TARGET
import com.jupiterconnect.widget.TARGET_RIDES

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Capture any startup crash to Downloads/JupiterConnect and a status-bar
        // notification - installs are by APK tap, so there is no ADB logcat.
        com.jupiterconnect.debug.CrashLog.install(this)
        // Initialise local and cloud state before the first composition so a
        // signed-in rider never briefly sees "OFFLINE" or an empty Rides tab.
        RideStore.init(this)
        com.jupiterconnect.session.SignalRepository.init(this)
        com.jupiterconnect.sync.SupabaseClient.init(this)
        com.jupiterconnect.session.CloudGarageStore.init(this)
        com.jupiterconnect.travel.TravelSync.init(this)
        com.jupiterconnect.travel.TravelSync.syncInBackground()
        ClusterRepository.initPrefs(this)
        setContent { JupiterConnectTheme { JupiterApp() } }
    }
}

private data class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun JupiterApp() {
    val context = LocalContext.current
    ClusterRepository.initPrefs(context)
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && ClusterImageTransfer.prepare(context, uri)) {
            ClusterRepository.setRiderPhotoReady(true)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val telemetry by ClusterRepository.telemetry.collectAsState()
    val devices by ClusterRepository.devices.collectAsState()
    val scanning by ClusterRepository.scanning.collectAsState()
    val navInstruction by ClusterRepository.navInstruction.collectAsState()
    val lastReading by RideStore.lastReading.collectAsState()
    val rides by RideStore.rides.collectAsState()
    var mirroring by remember { mutableStateOf(ClusterRepository.mirroring.value) }
    var phoneMirroring by remember { mutableStateOf(loadPhoneMirroring(context)) }
    val drivingMode by ClusterRepository.drivingMode.collectAsState()
    // Each tab keeps its scroll position (rememberSaveable) while another tab
    // is shown; without the holder the offset resets on every switch.
    val tabStates = rememberSaveableStateHolder()

    // OEM battery optimisation freezes BLE reconnects once the screen is off.
    // Ask once when driving mode is enabled; the partial wake lock handles the
    // ordinary Doze case, but the OEM whitelist is needed on some phones.
    LaunchedEffect(drivingMode) {
        if (!drivingMode || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return@LaunchedEffect
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@LaunchedEffect
        if (pm.isIgnoringBatteryOptimizations(context.packageName)) return@LaunchedEffect
        val prefs = context.getSharedPreferences("jupiter_device", Context.MODE_PRIVATE)
        if (prefs.getBoolean("battery_whitelist_prompted", false)) return@LaunchedEffect
        prefs.edit().putBoolean("battery_whitelist_prompted", true).apply()
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            )
        }
    }

    // Notification-listener access is a Settings toggle, not a runtime
    // permission. Read the real value and refresh it whenever the app resumes
    // from the Settings screen, rather than faking it with local state.
    var notificationAccess by remember {
        mutableStateOf(hasNotificationAccess(context))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationAccess = hasNotificationAccess(context)
                com.jupiterconnect.travel.TravelSync.syncInBackground()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissions = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        // Location is needed for last-parked capture on every Android version.
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        // Contact names for callers/message senders on the cluster; denial just
        // falls back to showing the raw number. Mic is needed so the bike's
        // voice button can listen from the service while the app is closed.
        add(Manifest.permission.READ_CONTACTS)
        // Unread missed calls on the dash come from the call log; denial just
        // makes byte 10 report zero, like the stock app without the permission.
        add(Manifest.permission.READ_CALL_LOG)
        add(Manifest.permission.RECORD_AUDIO)
    }.toTypedArray()

    fun isGranted(p: String) =
        ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    fun currentStatus(): PermissionStatus {
        val bluetooth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            isGranted(Manifest.permission.BLUETOOTH_SCAN) &&
                isGranted(Manifest.permission.BLUETOOTH_CONNECT)
        } else isGranted(Manifest.permission.ACCESS_FINE_LOCATION)
        return PermissionStatus(
            bluetooth = bluetooth,
            location = isGranted(Manifest.permission.ACCESS_FINE_LOCATION) ||
                isGranted(Manifest.permission.ACCESS_COARSE_LOCATION),
            notifications = if (Build.VERSION.SDK_INT >= 33)
                isGranted(Manifest.permission.POST_NOTIFICATIONS) else true,
            contacts = isGranted(Manifest.permission.READ_CONTACTS),
            callLog = isGranted(Manifest.permission.READ_CALL_LOG),
        )
    }

    /** Permission is not enough - the adapter must also be powered on. */
    @SuppressLint("MissingPermission")
    fun isBluetoothOn(): Boolean {
        val adapter =
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        return adapter?.isEnabled == true
    }

    // Remember the last connected cluster so reconnecting is one tap (or auto).
    val devicePrefs = remember {
        context.getSharedPreferences("jupiter_device", android.content.Context.MODE_PRIVATE)
    }
    var rememberedAddress by remember {
        mutableStateOf(devicePrefs.getString("address", null)
            ?: DeviceMemory.read(context)?.address)
    }
    fun connectToDevice(address: String) {
        devicePrefs.edit().putString("address", address).apply()
        DeviceMemory.save(context, address,
            devices.firstOrNull { it.address.equals(address, true) }?.name
                ?: DeviceMemory.read(context)?.name)
        rememberedAddress = address
        // Send the action with the Intent; onStartCommand performs the connect
        // after onCreate has initialised the service. No main-thread race.
        ClusterRepository.startService(context, ClusterService.ACTION_CONNECT, address)
    }
    fun connectAndRemember(address: String) = connectToDevice(address)
    fun forgetDevice() {
        devicePrefs.edit().remove("address").apply()
        DeviceMemory.clear(context)
        rememberedAddress = null
        ClusterRepository.startService(context, ClusterService.ACTION_FORGET)
    }

    var permStatus by remember { mutableStateOf(currentStatus()) }
    var bluetoothOn by remember { mutableStateOf(isBluetoothOn()) }

    // ACTION_REQUEST_ENABLE shows the system "Turn on Bluetooth?" dialog. Some
    // phones block it by policy, so keep a plain message as the fallback.
    var resumeScanAfterEnable by remember { mutableStateOf(false) }
    val enableBluetoothLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        bluetoothOn = isBluetoothOn()
        if (bluetoothOn && resumeScanAfterEnable) {
            resumeScanAfterEnable = false
            ClusterRepository.startService(context, ClusterService.ACTION_SCAN)
        }
    }

    fun requestEnableBluetooth(thenScan: Boolean = false, purpose: String = "use Bluetooth") {
        bluetoothOn = isBluetoothOn()
        if (bluetoothOn) return
        Toast.makeText(context, "Bluetooth is off - turn it on to $purpose", Toast.LENGTH_LONG).show()
        resumeScanAfterEnable = thenScan
        val launched = runCatching {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            true
        }.getOrDefault(false)
        if (!launched) Toast.makeText(context,
            "Enable Bluetooth from Quick Settings, then try again", Toast.LENGTH_LONG).show()
    }

    /** Returns false (and prompts) when the adapter exists but is powered off. */
    fun bluetoothReady(purpose: String, thenScan: Boolean = false): Boolean {
        bluetoothOn = isBluetoothOn()
        if (bluetoothOn) return true
        requestEnableBluetooth(thenScan = thenScan, purpose = purpose)
        return false
    }

    fun startServiceIfReady() {
        permStatus = currentStatus()
        bluetoothOn = isBluetoothOn()
        if (permStatus.bleReady) {
            // Never clear the user's disconnect flag or try BLE while riding
            // mode is off — the service gates all BLE work on that toggle.
            if (ClusterRepository.drivingMode.value) {
                rememberedAddress?.let { addr ->
                    connectToDevice(addr)
                } ?: ClusterRepository.startService(context)
            } else {
                ClusterRepository.startService(context)
            }
        }
    }

    // A Scan tap that had to ask for permissions first resumes scanning as
    // soon as the grant lands, instead of leaving an empty device sheet.
    var resumeScanAfterPermission by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        startServiceIfReady()
        if (resumeScanAfterPermission) {
            resumeScanAfterPermission = false
            if (permStatus.bleReady &&
                bluetoothReady("scan for your cluster", thenScan = true)
            ) {
                com.jupiterconnect.transport.ClusterService.forceNextScan = true
                ClusterRepository.startService(
                    context, com.jupiterconnect.transport.ClusterService.ACTION_SCAN)
            }
        }
    }

    // Scan must work from any screen: it re-checks permissions AND the real
    // adapter state, starts the BLE service if it is not running yet, and only
    // then asks it to scan. Without this, tapping Scan while the service is
    // null or Bluetooth is off silently does nothing.
    fun scanForDevices() {
        // A manual Scan in More must list devices immediately; Driving mode
        // only gates automatic background scanning.
        com.jupiterconnect.transport.ClusterService.forceNextScan = true
        permStatus = currentStatus()
        if (!permStatus.bleReady) {
            resumeScanAfterPermission = true
            launcher.launch(permissions)
            return
        }
        if (!bluetoothReady("scan for your cluster", thenScan = true)) return
        // Send SCAN as an Intent action. onStartCommand runs after onCreate,
        // so the service reference is guaranteed ready when it calls startScan.
        ClusterRepository.startService(context, ClusterService.ACTION_SCAN)
    }

    // Ask on first launch AND refresh the displayed state every time the app
    // resumes (the user may have changed permissions in system Settings).
    LaunchedEffect(Unit) {
        permStatus = currentStatus()
        if (!permStatus.bleReady || !permStatus.notifications) {
            launcher.launch(permissions)
        } else {
            startServiceIfReady()
        }
        // Cloud sync whenever the app is opened (auto sync default ON).
        ClusterRepository.requestSyncNow()
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ClusterRepository.uiResumed = true
                startServiceIfReady()
                // Sync whenever the app comes back to the foreground.
                ClusterRepository.requestSyncNow()
            }
            if (event == Lifecycle.Event.ON_PAUSE) ClusterRepository.uiResumed = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var selected by remember { mutableIntStateOf(0) }
    // Back walks the tab history instead of always landing on Home:
    // Ride -> Find -> junction details -> back goes details -> Find, and
    // only then back to Ride.
    val tabHistory = remember { mutableStateListOf<Int>() }
    val selectTab = { i: Int ->
        if (i != selected) {
            tabHistory.add(selected)
            selected = i
        }
    }
    // The LIVE SPEED card opens a dedicated full-screen chart instead of
    // expanding inside the card.
    var showLiveGraph by remember { mutableStateOf(false) }
    // The Home THIS WEEK card opens the dedicated weekly stats screen.
    var showWeeklyStats by remember { mutableStateOf(false) }
    var showAllRides by remember { mutableStateOf(false) }
    // The Rides HISTORY bars card icon opens the full month-by-month history.
    var showRideHistory by remember { mutableStateOf(false) }
    // Widget tap: open Rides (and expand the latest ride when one exists).
    var expandRideId by remember { mutableLongStateOf(-1L) }
    var showAllIssues by remember { mutableStateOf(false) }
    var showAllDevices by remember { mutableStateOf(false) }
    var showLoginDialog by remember { mutableStateOf(false) }
    // Bluetooth connect tapped with driving mode off: a 2-second popup,
    // then control transfers to Home (tab 0) where the rider turns
    // driving mode on with the bike icon on the Fuel card.
    var showDrivingPopup by remember { mutableStateOf(false) }
    LaunchedEffect(showDrivingPopup) {
        if (showDrivingPopup) {
            delay(2_000L)
            showDrivingPopup = false
            showAllDevices = false
            tabHistory.clear()
            selected = 0
        }
    }
    var cloudEmail by remember {
        mutableStateOf(com.jupiterconnect.sync.SupabaseClient.currentEmail())
    }

    // "Find my cluster" opens the devices list. Check the adapter first so an
    // off phone is told why scanning would not work, but still show the list -
    // its Bluetooth row can then be tapped to turn it on.
    fun findCluster(tab: Int) {
        bluetoothReady("find your cluster")
        if (tab != selected) {
            tabHistory.add(selected)
            selected = tab
        }
    }

    // A widget tap lands on MainActivity with an explicit target. Apply it
    // once, then clear the flag so a later resume does not jump tabs again.
    val widgetActivity = LocalContext.current as? Activity
    LaunchedEffect(Unit) {
        val intent = widgetActivity?.intent ?: return@LaunchedEffect
        if (intent.getStringExtra(EXTRA_WIDGET_TARGET) == TARGET_RIDES) {
            selected = 2
            val rideId = intent.getLongExtra(EXTRA_WIDGET_RIDE_ID, -1L)
            if (intent.getBooleanExtra(EXTRA_WIDGET_OPEN_DETAIL, false) && rideId > 0L) {
                expandRideId = rideId
            }
            intent.removeExtra(EXTRA_WIDGET_TARGET)
        }
    }

    // The system back button used to fall straight through to finishing the
    // activity, so the app closed from anywhere. Walk back through the full-
    // screen overlays first, then return to Home from any other tab. From Home
    // itself leave the default behaviour intact so Back still exits the app.
    BackHandler(enabled = showLiveGraph || showWeeklyStats || showAllRides || showRideHistory ||
        showAllIssues || showAllDevices || selected != 0) {
        when {
            showLiveGraph -> showLiveGraph = false
            showWeeklyStats -> showWeeklyStats = false
            showAllRides -> showAllRides = false
            showRideHistory -> showRideHistory = false
            showAllIssues -> showAllIssues = false
            showAllDevices -> showAllDevices = false
            selected != 0 -> selected = tabHistory.removeLastOrNull() ?: 0
        }
    }

    val reducedMotion = rememberReducedMotion()
    Box(Modifier.fillMaxSize()) {
        // Screen transitions: overlays rise over the tabs; tab switches
        // crossfade (the nav pill lives inside each screen's shell, so a
        // slide would show two pills sliding past each other).
        val overlayKey = when {
            showLiveGraph -> "graph"
            showWeeklyStats -> "weekly"
            showAllRides -> "rides"
            showRideHistory -> "ridehistory"
            showAllIssues -> "issues"
            showAllDevices -> "devices"
            else -> "tabs"
        }
        AnimatedContent(
            targetState = overlayKey,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                } else {
                    (fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                        slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it / 8 }) togetherWith
                        (fadeOut(tween(220, easing = FastOutSlowInEasing)) +
                            slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it / 8 })
                }
            },
            label = "overlaySwitch",
        ) { overlay ->
            when (overlay) {
                "graph" -> LiveGraphScreen(
                    telemetry = telemetry,
                    onBack = { showLiveGraph = false },
                )
                "weekly" -> WeeklyStatsScreen(
                    rides = rides,
                    onBack = { showWeeklyStats = false },
                )
                "rides" -> AllRidesScreen(rides = rides, onBack = { showAllRides = false })
                "ridehistory" -> RideHistoryScreen(rides = rides, onBack = { showRideHistory = false })
                "issues" -> AllServiceIssuesScreen(onBack = { showAllIssues = false })
                "devices" -> com.jupiterconnect.ui.AllDevicesScreen(
                    devices = devices,
                    onConnect = { address ->
                        if (drivingMode) connectAndRemember(address)
                        else showDrivingPopup = true
                    },
                    onBack = { showAllDevices = false },
                )
                else -> AnimatedContent(
                    targetState = selected,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                        } else {
                            // Directional: the new tab enters from the side it
                            // lives on, so a switch reads as movement, not a
                            // blink. Kept short (240-280 ms) to stay snappy.
                            val dir = if (targetState > initialState) 1 else -1
                            (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                                slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) {
                                    dir * it / 8
                                }) togetherWith
                                (fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                                    slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) {
                                        -dir * it / 10
                                    })
                        }
                    },
                    label = "tabSwitch",
                ) { tab ->
        tabStates.SaveableStateProvider(tab) {
        when (tab) {
            0 -> HomeScreenV2(
                telemetry = telemetry,
                lastReading = lastReading,
                onFindCluster = { findCluster(3) },
                onOpenLiveGraph = { showLiveGraph = true },
                onOpenWeeklyStats = { showWeeklyStats = true },
                activeTab = 0,
                onTab = selectTab,
                onSettings = { selectTab(4) },
            )
            1 -> RideScreenV2(
                telemetry = telemetry,
                lastReading = lastReading,
                instruction = navInstruction,
                activeTab = 1,
                onTab = selectTab,
                onSettings = { selectTab(4) },
            )
            2 -> RidesScreenV2(
                rides = rides,
                activeTab = 2,
                onTab = selectTab,
                onSettings = { selectTab(4) },
                onViewAll = { showAllRides = true },
                onOpenHistory = { showRideHistory = true },
                initialExpandedRideId = expandRideId.takeIf { it > 0L },
            )
            3 -> FindScreenV2(
                activeTab = 3,
                onTab = selectTab,
                onSettings = { selectTab(4) },
                onRequestLocationPermission = { launcher.launch(permissions) },
            )
            4 -> MoreScreenV2(
                devices = devices,
                rememberedAddress = rememberedAddress,
                bluetoothOn = bluetoothOn,
                onEnableBluetooth = { requestEnableBluetooth() },
                onScan = { scanForDevices() },
                onConnect = { address -> connectAndRemember(address) },
                onForget = { forgetDevice() },
                notificationAccess = notificationAccess,
                bleReady = permStatus.bluetooth,
                locationGranted = permStatus.location,
                notificationsGranted = permStatus.notifications,
                contactsGranted = permStatus.contacts,
                callLogGranted = permStatus.callLog,
                phoneMirroring = phoneMirroring,
                onPhoneMirroring = { enabled ->
                    phoneMirroring = enabled
                    ClusterRepository.phoneMirroring.value = enabled
                    devicePrefs.edit().putBoolean("phone_mirroring", enabled).apply()
                    if (enabled) launcher.launch(permissions)
                },
                mirroring = mirroring,
                onMirroring = { enabled ->
                    mirroring = enabled
                    ClusterRepository.mirroring.value = enabled
                },
                email = cloudEmail,
                onNotificationAccess = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                onSignOut = {
                    com.jupiterconnect.sync.SupabaseClient.signOut()
                    cloudEmail = null
                    showLoginDialog = true
                },
                onPickPhoto = { pickPhoto.launch("image/*") },
                onShowAllIssues = { showAllIssues = true },
                onShowAllDevices = { showAllDevices = true },
                onSync = { ClusterRepository.requestSyncNow() },
                onTab = selectTab,
                onRequestPermissions = { launcher.launch(permissions) },
                onDrivingModeNeeded = { showDrivingPopup = true },
            )
                    }
            }
                }
            }
        }
    }
    // Sign-out brings back the same simple sign-in screen used at startup.
    AnimatedVisibility(
        visible = showLoginDialog,
        enter = if (reducedMotion) fadeIn(tween(150))
            else fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                scaleIn(tween(280, easing = FastOutSlowInEasing), initialScale = 0.96f),
        exit = if (reducedMotion) fadeOut(tween(120))
            else fadeOut(tween(180)) + scaleOut(tween(200), targetScale = 0.98f),
    ) {
        com.jupiterconnect.ui.LoginScreen(
            onSuccess = {
                cloudEmail = com.jupiterconnect.sync.SupabaseClient.currentEmail()
                showLoginDialog = false
                // Signed in: pull everything and push local state right away.
                ClusterRepository.requestGarageSync()
                ClusterRepository.requestSyncNow()
            },
        )
    }
    // Driving-mode popup: shown for 2 seconds, then the effect above
    // transfers control to the Home tab.
    if (showDrivingPopup) DrivingModePopup()
}

/**
 * Short non-dismissible popup when Bluetooth connect is tapped with
 * driving mode off. It explains and counts down; the caller navigates
 * to Home after ~2 s, where the bike icon on the Fuel card turns
 * driving mode on.
 */
@Composable
private fun DrivingModePopup() {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = JupiterColors.SurfaceBright),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(R.drawable.ic_scooter), "Driving mode",
                    Modifier.size(34.dp), JupiterColors.Accent)
                Spacer(Modifier.height(10.dp))
                Text("Turn on Driving mode",
                    color = JupiterColors.OnSurface,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Bluetooth needs Driving mode. Taking you to Home - " +
                        "tap the bike icon on the Fuel card to turn it on.",
                    color = JupiterColors.OnSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    Modifier.fillMaxWidth(),
                    color = JupiterColors.Accent,
                    trackColor = JupiterColors.Outline)
            }
        }
    }
}

/** Persisted across restarts and mirrored into the notification listener. */
private fun loadPhoneMirroring(context: android.content.Context): Boolean {
    val enabled = context.getSharedPreferences("jupiter_device", android.content.Context.MODE_PRIVATE)
        .getBoolean("phone_mirroring", true)
    ClusterRepository.phoneMirroring.value = enabled
    return enabled
}

private fun hasNotificationAccess(context: android.content.Context): Boolean =
    runCatching {
        Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            ?.contains(context.packageName) == true
    }.getOrDefault(false)

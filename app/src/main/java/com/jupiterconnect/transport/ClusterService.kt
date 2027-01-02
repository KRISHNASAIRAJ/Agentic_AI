package com.jupiterconnect.transport

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.annotation.SuppressLint
import android.os.BatteryManager
import android.telephony.TelephonyManager
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.Build
import android.provider.CallLog
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.jupiterconnect.R
import com.jupiterconnect.debug.FeatureVerification
import com.jupiterconnect.debug.FeatureVerification.Status
import com.jupiterconnect.debug.FrameCatalog
import com.jupiterconnect.debug.FrameLog
import com.jupiterconnect.protocol.ClusterControlFrames
import com.jupiterconnect.protocol.Gatt
import com.jupiterconnect.protocol.InboundId
import com.jupiterconnect.protocol.OutboundId
import com.jupiterconnect.protocol.ScannedDevice
import com.jupiterconnect.protocol.Telemetry
import com.jupiterconnect.session.CloudGarageStore
import com.jupiterconnect.session.ColdStartStore
import com.jupiterconnect.session.EcoSaverStore
import com.jupiterconnect.session.ColdStartTracker
import com.jupiterconnect.session.DeviceMemory
import com.jupiterconnect.session.FuelLogStore
import com.jupiterconnect.session.JUPITER_VEHICLE
import com.jupiterconnect.session.RideAnalytics
import com.jupiterconnect.session.SERVICE_INTERVAL_KM
import com.jupiterconnect.session.SERVICE_REMINDER_FROM_KM
import com.jupiterconnect.session.SERVICE_REMINDER_STEP_KM
import com.jupiterconnect.session.ParkingRepository
import com.jupiterconnect.session.nextServiceFromRecords
import com.jupiterconnect.session.serviceReminderMilestones
import com.jupiterconnect.session.monthlyDistanceKm
import com.jupiterconnect.session.WarmupPhase
import com.jupiterconnect.session.WarmupState
import com.jupiterconnect.session.SignalCardPlan
import com.jupiterconnect.session.SignalFix
import com.jupiterconnect.session.SignalJunctionSelector
import com.jupiterconnect.session.SignalRepository
import com.jupiterconnect.session.SignalSnapshot
import com.jupiterconnect.session.StopTracker
import com.jupiterconnect.session.Side
import com.jupiterconnect.session.predictForSide
import com.jupiterconnect.session.distanceM
import com.jupiterconnect.session.Junction
import com.jupiterconnect.session.Movement
import com.jupiterconnect.sync.SupabaseClient
import com.jupiterconnect.sync.shouldReportOdo
import com.jupiterconnect.widget.WidgetUpdater
import com.jupiterconnect.nav.NavInstruction
import com.jupiterconnect.profile.ClusterImageTransfer
import com.jupiterconnect.protocol.buildKeepalive
import com.jupiterconnect.protocol.buildLocationFrame
import com.jupiterconnect.protocol.isCoordinateLikeText
import com.jupiterconnect.protocol.isPlusCodeText
import com.jupiterconnect.protocol.buildNavControl
import com.jupiterconnect.protocol.buildScreenSwitch
import com.jupiterconnect.protocol.buildSocialCounts
import com.jupiterconnect.protocol.buildNavText
import com.jupiterconnect.protocol.buildCallerFrame
import com.jupiterconnect.protocol.buildCallerPackets
import com.jupiterconnect.protocol.buildMessageFrame
import com.jupiterconnect.protocol.buildMessageRow
import com.jupiterconnect.protocol.decodeFrame
import com.jupiterconnect.session.RideStore
import com.jupiterconnect.traffic.Cities
import com.jupiterconnect.traffic.LocationEvidence
import com.jupiterconnect.traffic.RoadSpeedLimit
import com.jupiterconnect.traffic.WeatherLocationPicker
import com.jupiterconnect.traffic.ClusterPlace
import com.jupiterconnect.traffic.TrafficClient
import com.jupiterconnect.traffic.TrafficScreen
import com.jupiterconnect.traffic.buildCricketFrame
import com.jupiterconnect.traffic.buildMarketFrame
import com.jupiterconnect.traffic.buildNewsFrame
import com.jupiterconnect.traffic.buildWeatherFrameWithCode
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import org.json.JSONObject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** Shared state between the foreground service and Compose UI. */
object ClusterRepository {
    private const val PREFS = "jupiter_prefs"
    private const val KEY_RIDER_NAME = "rider_name"
    private const val KEY_RIDER_NAME_ON = "rider_name_on"
    private const val KEY_WEATHER_CITY = "weather_city"
    private const val KEY_TRAFFIC_ENABLED = "traffic_enabled"
    private const val KEY_CLUSTER_DND = "cluster_dnd"
    private const val KEY_WHATSAPP_NOTIFICATIONS = "cluster_whatsapp"
    private const val KEY_INSTAGRAM_NOTIFICATIONS = "cluster_instagram"
    private const val KEY_WEATHER_NOTIFICATIONS = "cluster_weather"
    private const val KEY_SPORTS_NOTIFICATIONS = "cluster_sports"
    private const val KEY_ILLUMINATION = "cluster_illumination"
    private const val KEY_BRIGHTNESS = "voice_brightness"
    private const val KEY_BRIGHTNESS_AUTO = "brightness_auto"
    private const val KEY_BRIGHTNESS_DIRTY = "brightness_dirty"
    private const val KEY_TSL = "cluster_tsl"
    private const val KEY_REGEN = "cluster_regen"
    private const val KEY_RIDE_MODE = "cluster_ride_mode"
    private const val KEY_SPEED_ALERT = "high_speed_alert"
    private const val KEY_SPEED_ALERT_LIMIT = "high_speed_alert_limit"
    private const val KEY_SPEED_ALERT_AUTO = "high_speed_alert_auto"
    /** Last local change time (ms) for overspeed settings - cloud LWW guard. */
    private const val KEY_SPEED_ALERT_AT = "high_speed_alert_at"
    private const val KEY_DRIVING_MODE = "driving_mode"
    private const val KEY_AUTO_SYNC = "auto_sync"
    private const val KEY_COACH_COMMENTS = "coach_comments"
    private var prefs: SharedPreferences? = null
    private var appContext: Context? = null

    /** One-time init from the app or the service; reads persisted settings. */
    fun initPrefs(context: Context) {
        if (prefs != null) return
        appContext = context.applicationContext
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        EcoSaverStore.init(context)
        reloadSettings()
        FeatureVerification.init(context)
        ClusterImageTransfer.restore(context)
        riderPhotoReady.value = ClusterImageTransfer.hasImage
    }

    /** Re-reads settings after a cloud prefs-bundle restore. */
    fun reloadSettings() {
        val p = prefs ?: return
        drivingMode.value = p.getBoolean(KEY_DRIVING_MODE, false)
        autoSyncEnabled.value = p.getBoolean(KEY_AUTO_SYNC, true)
        trafficEnabled.value = p.getBoolean(KEY_TRAFFIC_ENABLED, true)
        clusterDnd.value = p.getBoolean(KEY_CLUSTER_DND, false)
        whatsappNotifications.value = p.getBoolean(KEY_WHATSAPP_NOTIFICATIONS, true)
        instagramNotifications.value = p.getBoolean(KEY_INSTAGRAM_NOTIFICATIONS, true)
        weatherNotifications.value = p.getBoolean(KEY_WEATHER_NOTIFICATIONS, true)
        sportsNotifications.value = p.getBoolean(KEY_SPORTS_NOTIFICATIONS, true)
        coachComments.value = p.getBoolean(KEY_COACH_COMMENTS, true)
        riderName.value = p.getString(KEY_RIDER_NAME, "Rider") ?: "Rider"
        riderNameEnabled.value = p.getBoolean(KEY_RIDER_NAME_ON, true)
        weatherCity.value = p.getString(KEY_WEATHER_CITY, Cities.HYDERABAD.name)
            ?: Cities.HYDERABAD.name
        val savedIllumination = p.getInt(KEY_ILLUMINATION, 0).takeIf { it in 1..5 }
        val savedVoiceBrightness = p.getInt(KEY_BRIGHTNESS, 0).takeIf { it in 1..5 }
        val savedBrightness = savedIllumination ?: savedVoiceBrightness ?: 3
        val applied = AppliedSettings(
            illumination = savedBrightness,
            tsl = p.getInt(KEY_TSL, 0),
            regen = p.getInt(KEY_REGEN, 0),
            rideMode = p.getInt(KEY_RIDE_MODE, 0),
        )
        appliedSettings.value = applied
        illumination.value = applied.illumination
        brightness.value = applied.illumination
        brightnessAuto.value = p.getBoolean(KEY_BRIGHTNESS_AUTO, false)
        tslSetting.value = applied.tsl
        regenSetting.value = applied.regen
        rideMode.value = applied.rideMode
        highSpeedAlert.value = p.getBoolean(KEY_SPEED_ALERT, false)
        highSpeedAlertSpeed.value = p.getInt(KEY_SPEED_ALERT_LIMIT, 60).coerceIn(40, 80)
        highSpeedAlertAuto.value = p.getBoolean(KEY_SPEED_ALERT_AUTO, true)
    }

    val riderName = MutableStateFlow("Rider")
    val riderNameEnabled = MutableStateFlow(true)
    val weatherCity = MutableStateFlow(Cities.HYDERABAD.name)

    /** Cloud sync ON by default. */
    val autoSyncEnabled = MutableStateFlow(true)
    /** Human-readable last sync result, shown in More. */
    val syncStatus = MutableStateFlow("Cloud sync ready")

    fun setSyncStatus(msg: String) { syncStatus.value = msg }

    fun setAutoSync(enabled: Boolean) {
        autoSyncEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_AUTO_SYNC, enabled)?.apply()
        // Turning it on syncs immediately; turning it off stops the loop.
        if (enabled) requestSyncNow() else service?.cancelRideSync()
    }

    /** Manual Sync button + sync-on-open: run one pass now. */
    fun requestSyncNow() = service?.requestSyncNow()

    /** New signal sample(s) found: back them up to the cloud promptly. */
    fun requestSignalBackup() = service?.scheduleSignalBackup()
    /**
     * One weather reading for the whole app. The dash's ambient byte and the
     * weather screen text both read this object, so they can never disagree.
     */
    val weather = MutableStateFlow<TrafficClient.Weather?>(null)
    val riderPhotoReady = MutableStateFlow(false)
    /** Bumped whenever the saved rider photo changes so previews reload it. */
    val riderPhotoVersion = MutableStateFlow(0)

    fun setRiderPhotoReady(ready: Boolean) {
        riderPhotoReady.value = ready
        if (ready) riderPhotoVersion.value += 1
        // A newly prepared photo is announced immediately; no manual button.
        sendRiderGreeting()
        if (ready) service?.backupRiderPhoto()
    }

    fun setRiderName(value: String) {
        riderName.value = value.take(17)
        prefs?.edit()?.putString(KEY_RIDER_NAME, riderName.value)?.apply()
        // Greeting edits go to the dash as they are typed - no manual send.
        sendRiderGreeting()
    }

    fun setRiderNameEnabled(value: Boolean) {
        riderNameEnabled.value = value
        prefs?.edit()?.putBoolean(KEY_RIDER_NAME_ON, value)?.apply()
        sendRiderGreeting()
    }

    fun setWeatherCity(name: String) {
        weatherCity.value = name
        prefs?.edit()?.putString(KEY_WEATHER_CITY, name)?.apply()
    }

    val telemetry = MutableStateFlow(Telemetry())
    val devices = MutableStateFlow<List<ScannedDevice>>(emptyList())
    val scanning = MutableStateFlow(false)
    val navInstruction = MutableStateFlow<NavInstruction?>(null)
    // Diagnostic snapshot of the last Maps notification and how it was parsed.
    val navDebug = MutableStateFlow("")
    // Last ISS/voice byte seen from the cluster, for trigger debugging.
    val voiceDebug = MutableStateFlow("No 0x11 service frame seen yet")
    // Cold-start warm-up state, updated from telemetry frames.
    val warmup = MutableStateFlow(WarmupState())
    // Rider preferences driven by voice commands.
    val brightness = MutableStateFlow(3)
    /** Day/night schedule owns brightness while true; the slider stays manual otherwise. */
    val brightnessAuto = MutableStateFlow(false)
    val autoSms = MutableStateFlow(false)
    val dnd = MutableStateFlow(false)
    val highSpeedAlert = MutableStateFlow(false)
    val highSpeedAlertSpeed = MutableStateFlow(60)
    /** Follow the road's OSM maxspeed instead of the fixed slider limit. */
    val highSpeedAlertAuto = MutableStateFlow(true)
    /** Limit of the road under the rider, 0 while unknown (kept in memory). */
    val roadSpeedLimitKmh = MutableStateFlow(0)

    /**
     * Persist the speed-alert switch. Detection and the short alert burst are
     * owned by the app so the timing is exact and never fights navigation.
     */
    fun setHighSpeedAlert(enabled: Boolean) {
        highSpeedAlert.value = enabled
        prefs?.edit()?.putBoolean(KEY_SPEED_ALERT, enabled)
            ?.putLong(KEY_SPEED_ALERT_AT, System.currentTimeMillis())?.apply()
        if (!enabled) service?.clearSpeedAlert()
        service?.scheduleAppStateBackup()
    }

    /** Persist the threshold (40-80 km/h) used by the app-side alert. */
    fun setHighSpeedAlertSpeed(limit: Int) {
        // The Jupiter 125 will not sustain more than 80 km/h, so higher limits
        // are meaningless. The slider moves one km/h at a time.
        val v = limit.coerceIn(40, 80)
        highSpeedAlertSpeed.value = v
        prefs?.edit()?.putInt(KEY_SPEED_ALERT_LIMIT, v)
            ?.putLong(KEY_SPEED_ALERT_AT, System.currentTimeMillis())?.apply()
        service?.refreshClusterSettings()
        // Re-evaluate in case the new limit is below the current speed.
        service?.rearmSpeedAlert()
        service?.scheduleAppStateBackup()
    }

    /** Fire one alert now, for the "Test" button in Settings. */
    fun testSpeedAlert() = service?.testSpeedAlert()

    /** Follow the road's own limit, or fall back to the slider limit. */
    fun setHighSpeedAlertAuto(enabled: Boolean) {
        highSpeedAlertAuto.value = enabled
        prefs?.edit()?.putBoolean(KEY_SPEED_ALERT_AUTO, enabled)
            ?.putLong(KEY_SPEED_ALERT_AT, System.currentTimeMillis())?.apply()
        service?.refreshClusterSettings()
        service?.rearmSpeedAlert()
        service?.scheduleAppStateBackup()
    }

    /** When overspeed settings were last changed on THIS device (0 = never). */
    fun speedAlertLocalAt(): Long = prefs?.getLong(KEY_SPEED_ALERT_AT, 0L) ?: 0L

    /**
     * Off by default: BLE scanning, connecting and the foreground notification
     * only happen while the rider explicitly turns on driving mode. Bluetooth
     * can stay on for AirPods and other devices without this app draining the
     * battery.
     */
    val drivingMode = MutableStateFlow(false)

    /** Keep the flow and the persisted flag in sync, even before service start. */
    fun persistDrivingMode(enabled: Boolean) {
        drivingMode.value = enabled
        (prefs ?: appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
            ?.edit()?.putBoolean(KEY_DRIVING_MODE, enabled)?.apply()
    }

    fun setDrivingMode(enabled: Boolean) {
        if (drivingMode.value == enabled) return
        persistDrivingMode(enabled)
        val ctx = appContext ?: return
        val i = Intent(ctx, ClusterService::class.java)
            .setAction(ClusterService.ACTION_DRIVING_MODE)
            .putExtra(ClusterService.EXTRA_DRIVING_ENABLED, enabled)
        runCatching {
            if (enabled) {
                i.putExtra(ClusterService.EXTRA_FOREGROUND, true)
                ContextCompat.startForegroundService(ctx, i)
            } else {
                ctx.startService(i)
            }
        }
    }

    /** Start the service the right way for the current driving-mode state. */
    fun startService(context: Context, action: String? = null, address: String? = null) {
        val i = Intent(context, ClusterService::class.java)
        if (action != null) i.action = action
        if (address != null) i.putExtra(ClusterService.EXTRA_ADDRESS, address)
        if (drivingMode.value) {
            i.putExtra(ClusterService.EXTRA_FOREGROUND, true)
            ContextCompat.startForegroundService(context, i)
        } else {
            runCatching { context.startService(i) }
        }
    }

    val socialCounts = MutableStateFlow(Triple(0, 0, 0))
    // Genuine APK packs WhatsApp/Facebook as chats + messages (5).
    data class SocialSplit(
        val waChats: Int = 0, val waMsgs: Int = 0,
        val fbChats: Int = 0, val fbMsgs: Int = 0, val instagram: Int = 0,
    )
    val socialSplit = MutableStateFlow(SocialSplit())

    /** Last raw service-reminder byte from the 0x11 frame. */
    val serviceReminderCode = MutableStateFlow(0)

    /** Draft values shown in the More screen. Tapping a chip only changes these. */
    val illumination = MutableStateFlow(2)
    val tslSetting = MutableStateFlow(0)
    val regenSetting = MutableStateFlow(0)
    val rideMode = MutableStateFlow(0)

    /** Values actually sent on the last Apply, re-sent once per ignition. */
    data class AppliedSettings(
        val illumination: Int = 2,
        val tsl: Int = 0,
        val regen: Int = 0,
        val rideMode: Int = 0,
    )
    val appliedSettings = MutableStateFlow(AppliedSettings())
    val selectedTrip = MutableStateFlow(0)
    val settingsStatus = MutableStateFlow("Nothing applied yet")
    /** Brightness-only delivery state, kept separate from ride-mode status. */
    val brightnessStatus = MutableStateFlow("")
    /** Feedback for the Find-tab Refresh location button. */
    val parkedStatus = MutableStateFlow("")
    val handshakeStatus = MutableStateFlow("Setup data not sent yet")

    fun addSocialSplit(pkg: String) {
        val s = socialSplit.value
        socialSplit.value = when {
            pkg.startsWith("com.whatsapp") -> s.copy(waMsgs = s.waMsgs + 1)
            pkg.startsWith("com.facebook") || pkg == "com.facebook.orca" ->
                s.copy(fbMsgs = s.fbMsgs + 1)
            pkg.startsWith("com.instagram") -> s.copy(instagram = s.instagram + 1)
            else -> return
        }
    }

    fun clearSocialSplit() { socialSplit.value = SocialSplit() }

    /**
     * Chip taps only change the local draft. No BLE write, no persistence:
     * the cluster keeps showing the last applied values until Apply is pressed.
     */
    fun setIllumination(level: Int) { illumination.value = level.coerceIn(1, 5) }
    fun setTsl(code: Int) { tslSetting.value = code }
    fun setRegen(level: Int) { regenSetting.value = level.coerceIn(0, 3) }
    fun setRideMode(code: Int) { rideMode.value = code }

    fun discardSettingsChanges() {
        val a = appliedSettings.value
        illumination.value = a.illumination
        tslSetting.value = a.tsl
        regenSetting.value = a.regen
        rideMode.value = a.rideMode
        settingsStatus.value = "Unapplied changes discarded"
    }

    /** Called only after Apply has written the frames to the cluster. */
    fun markSettingsApplied() {
        val draft = AppliedSettings(
            illumination.value, tslSetting.value, regenSetting.value, rideMode.value)
        appliedSettings.value = draft
        prefs?.edit()
            ?.putInt(KEY_ILLUMINATION, draft.illumination)
            ?.putInt(KEY_BRIGHTNESS, draft.illumination)
            ?.putBoolean(KEY_BRIGHTNESS_DIRTY, false)
            ?.putInt(KEY_TSL, draft.tsl)
            ?.putInt(KEY_REGEN, draft.regen)
            ?.putInt(KEY_RIDE_MODE, draft.rideMode)
            ?.apply()
        service?.scheduleAppStateBackup()
    }

    /**
     * Adopt display settings restored from the account (app update /
     * reinstall). Drafts, applied state and prefs move together so the UI,
     * the next Apply and the cloud copy can never disagree. Returns true
     * when anything actually changed (caller re-sends it to the cluster).
     */
    fun restoreDisplaySettings(
        illuminationLevel: Int,
        tslCode: Int,
        regenLevel: Int,
        rideModeCode: Int,
    ): Boolean {
        val next = AppliedSettings(
            illuminationLevel.coerceIn(1, 5), tslCode,
            regenLevel.coerceIn(0, 3), rideModeCode)
        val changed = next != appliedSettings.value
        illumination.value = next.illumination
        brightness.value = next.illumination
        tslSetting.value = next.tsl
        regenSetting.value = next.regen
        rideMode.value = next.rideMode
        appliedSettings.value = next
        prefs?.edit()
            ?.putInt(KEY_ILLUMINATION, next.illumination)
            ?.putInt(KEY_BRIGHTNESS, next.illumination)
            ?.putInt(KEY_TSL, next.tsl)
            ?.putInt(KEY_REGEN, next.regen)
            ?.putInt(KEY_RIDE_MODE, next.rideMode)
            ?.apply()
        return changed
    }

    /** Manual slider/voice change. Automation is turned off because the rider took control. */
    fun setBrightnessLevel(level: Int, disableAutomation: Boolean = true) {
        val next = level.coerceIn(1, 5)
        if (disableAutomation && brightnessAuto.value) {
            brightnessAuto.value = false
            prefs?.edit()?.putBoolean(KEY_BRIGHTNESS_AUTO, false)?.apply()
        }
        persistBrightness(next, dirty = true)
        brightnessStatus.value = "Sending"
        service?.applyBrightnessLevel(next, automated = false)
        service?.scheduleAppStateBackup()
    }

    fun adjustBrightness(delta: Int) {
        setBrightnessLevel(illumination.value + delta)
    }

    fun setBrightnessAuto(enabled: Boolean) {
        if (brightnessAuto.value == enabled && !enabled) return
        brightnessAuto.value = enabled
        prefs?.edit()?.putBoolean(KEY_BRIGHTNESS_AUTO, enabled)?.apply()
        if (enabled) {
            val target = com.jupiterconnect.session.BrightnessSchedule.levelAt()
            persistBrightness(target, dirty = true)
            brightnessStatus.value = "Auto · sending"
            service?.applyBrightnessLevel(target, automated = true)
        } else {
            brightnessStatus.value = "Manual"
        }
        service?.scheduleAppStateBackup()
    }

    /** Cloud restore updates the switch without immediately writing to the cluster. */
    fun restoreBrightnessAuto(enabled: Boolean) {
        brightnessAuto.value = enabled
        prefs?.edit()?.putBoolean(KEY_BRIGHTNESS_AUTO, enabled)?.apply()
    }

    fun isBrightnessDirty(): Boolean =
        prefs?.getBoolean(KEY_BRIGHTNESS_DIRTY, false) ?: false

    fun setBrightnessDirty(dirty: Boolean) {
        prefs?.edit()?.putBoolean(KEY_BRIGHTNESS_DIRTY, dirty)?.apply()
    }

    /** Called by the service's lightweight schedule loop and after reconnect. */
    fun syncAutomationBrightness(force: Boolean = false) {
        if (!brightnessAuto.value) return
        val target = com.jupiterconnect.session.BrightnessSchedule.levelAt()
        val targetChanged = illumination.value != target || brightness.value != target
        val dirty = isBrightnessDirty()
        if (!force && !targetChanged && !dirty) return
        if (targetChanged) {
            persistBrightness(target, dirty = true)
            service?.scheduleAppStateBackup()
        }
        // Dirty retries are BLE-only; do not trigger a cloud upload every 15 s.
        service?.applyBrightnessLevel(target, automated = true)
    }

    private fun persistBrightness(level: Int, dirty: Boolean) {
        val next = level.coerceIn(1, 5)
        illumination.value = next
        brightness.value = next
        prefs?.edit()
            ?.putInt(KEY_ILLUMINATION, next)
            ?.putInt(KEY_BRIGHTNESS, next)
            ?.putBoolean(KEY_BRIGHTNESS_DIRTY, dirty)
            ?.apply()
    }
    // Recent live speeds for the speedometer graph (oldest first).
    val speedHistory = MutableStateFlow<List<Int>>(emptyList())
    // Live checks (battery trend, engine temp vs ambient).
    val anomalyNotes = MutableStateFlow("")
    val mirroring = MutableStateFlow(true)

    private const val SPEED_HISTORY_SIZE = 48
    fun recordSpeed(speedKmh: Int) {
        val current = speedHistory.value
        val next = if (current.lastOrNull() == speedKmh) current else (current + speedKmh).takeLast(SPEED_HISTORY_SIZE)
        speedHistory.value = next
    }

    // Timestamped speeds for the parking gate. The cluster stops updating once
    // the ignition is off, so keep the last known speed for a long time: a bike
    // parked for ten minutes has no fresh samples at all, which previously
    // made the auto-save silently do nothing.
    private val parkingSpeeds = mutableListOf<Pair<Long, Int>>()

    @Synchronized
    fun recordParkingSpeed(speedKmh: Int, atMs: Long = System.currentTimeMillis()) {
        parkingSpeeds.add(atMs to speedKmh)
        while (parkingSpeeds.size > 240 ||
            (parkingSpeeds.firstOrNull()?.first ?: atMs) < atMs - 15 * 60_000L
        ) {
            if (parkingSpeeds.isEmpty()) break
            parkingSpeeds.removeAt(0)
        }
    }

    /**
     * True when the last known speed is under 3 km/h, so a high-speed link drop
     * never pins the scooter to the road. Fresh samples must also agree; a
     * stale low-speed sample is trusted because the cluster goes quiet as soon
     * as the ignition is off, often minutes before the BLE link drops.
     */
    @Synchronized
    fun wasStationaryBeforeDisconnect(nowMs: Long = System.currentTimeMillis()): Boolean {
        val latest = parkingSpeeds.maxByOrNull { it.first } ?: return false
        if (latest.second >= 3) return false
        val fresh = parkingSpeeds.filter { it.first >= nowMs - 8_000L }
        if (fresh.size >= 3 && fresh.takeLast(3).any { it.second >= 3 }) return false
        return true
    }
    var service: ClusterService? = null
    /** True while the app UI is on screen; decides screen vs service voice input. */
    @Volatile var uiResumed = false

    fun scan() = service?.startScan()
    fun connect(address: String) = service?.connectTo(address)
    fun disconnect() = service?.disconnectNow()
    /** Manually re-capture the parking spot (Find tab). */
    fun refreshParkedLocation() = service?.refreshParkedLocation()
    /** Push a user-initiated parking/settings change to the cloud immediately. */
    fun requestAppStateBackup() = service?.scheduleAppStateBackup()
    /** Caller/message mirroring is independent of turn-by-turn mirroring. */
    val phoneMirroring = MutableStateFlow(true)
    /**
     * Debug flag for A/B testing against the dash: send the legacy 21-byte
     * 1/3/2 caller sequence instead of Jupiter's single 20-byte 0x43 frame.
     * Off by default — the single frame is what TVS Connect 8.14.3 uses for
     * Jupiter. No Bluetooth connection behaviour is affected by this flag.
     */
    val legacyCallerPackets = MutableStateFlow(false)

    /**
     * Traffic screens (weather / cricket / market / news) with free APIs.
     * On by default and remembered across app/process restarts - the rider
     * should not have to switch them back on after every engine start.
     */
    val trafficEnabled = MutableStateFlow(true)
    val trafficStatus = MutableStateFlow("Off")

    /**
     * Cluster notification preferences, mirroring TVS Connect's Cluster
     * Notifications screen. WhatsApp display is deliberately left untouched:
     * these toggles only gate the cluster's own traffic screens and the DND
     * behaviour. Facebook is intentionally not offered.
     */
    val clusterDnd = MutableStateFlow(false)
    val whatsappNotifications = MutableStateFlow(true)
    val instagramNotifications = MutableStateFlow(true)
    val weatherNotifications = MutableStateFlow(true)
    val sportsNotifications = MutableStateFlow(true)
    /** AI coach comments on ride cards and the latest fuel fill (local templates). */
    val coachComments = MutableStateFlow(true)

    fun setClusterDnd(enabled: Boolean) {
        clusterDnd.value = enabled
        prefs?.edit()?.putBoolean(KEY_CLUSTER_DND, enabled)?.apply()
    }

    fun setWhatsappNotifications(enabled: Boolean) {
        whatsappNotifications.value = enabled
        prefs?.edit()?.putBoolean(KEY_WHATSAPP_NOTIFICATIONS, enabled)?.apply()
    }

    fun setInstagramNotifications(enabled: Boolean) {
        instagramNotifications.value = enabled
        prefs?.edit()?.putBoolean(KEY_INSTAGRAM_NOTIFICATIONS, enabled)?.apply()
    }

    fun setWeatherNotifications(enabled: Boolean) {
        weatherNotifications.value = enabled
        prefs?.edit()?.putBoolean(KEY_WEATHER_NOTIFICATIONS, enabled)?.apply()
    }

    fun setSportsNotifications(enabled: Boolean) {
        sportsNotifications.value = enabled
        prefs?.edit()?.putBoolean(KEY_SPORTS_NOTIFICATIONS, enabled)?.apply()
    }

    fun setCoachComments(enabled: Boolean) {
        coachComments.value = enabled
        prefs?.edit()?.putBoolean(KEY_COACH_COMMENTS, enabled)?.apply()
    }

    /** Persist the rider's last choice so it survives a killed service. */
    fun setTrafficEnabled(enabled: Boolean) {
        trafficEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_TRAFFIC_ENABLED, enabled)?.apply()
        trafficStatus.value = if (enabled) "On" else "Off"
    }
    val trafficScreen = MutableStateFlow(-1)
    /** Ambient temperature for the cluster's own readout (byte 4 of 0x4A). */
    val ambientTempC = MutableStateFlow<Int?>(null)

    /** Show a short reply on the cluster, overriding the nav text briefly. */
    fun showText(text: String, holdMs: Long = 10_000L) {
        replyText = text
        replyUntilMs = System.currentTimeMillis() + holdMs
        service?.sendTextRow(text)
    }

    /**
     * Incoming calls and messages use their own full-screen cluster cards
     * (DID 0x43 / 0x53). They never touch the navigation row, so a WhatsApp
     * message cannot replace the current direction on the dash.
     */
    fun showPhoneEvent(
        isCall: Boolean,
        text: String,
        holdMs: Long = 5_000L,
        sourcePackage: String? = null,
        untilDismissed: Boolean = false,
        senderName: String = "",
    ) {
        // Do NOT bump the 0x9C unread counters here: the dash then pops a
        // second "N NEW MESSAGES" banner right after the message card. The
        // dedicated 0x4C/0x53 card already announces every new message from
        // the same or a different sender, so it stays untouched.
        service?.sendPhoneEvent(isCall, text, holdMs, untilDismissed, senderName)
    }

    /** End the caller card when the incoming-call notification goes away. */
    fun clearPhoneEvent() = service?.clearPhoneEvent()

    /** Pull garage data immediately after sign-in instead of waiting for the loop. */
    fun requestGarageSync() = service?.requestGarageSync()

    /**
     * TVS Connect increments a per-app unread counter for each notification.
     * The wire field widths are applied in buildSocialCounts (WA <=31, FB <=15).
     */
    fun onSocialNotification(sourcePackage: String?) {
        val pkg = sourcePackage.orEmpty()
        val (wa, fb, ig) = socialCounts.value
        val next = when {
            pkg.startsWith("com.whatsapp") -> Triple(wa + 1, fb, ig)
            pkg.startsWith("com.facebook.katana") || pkg == "com.facebook.orca" ->
                Triple(wa, fb + 1, ig)
            pkg.startsWith("com.instagram") -> Triple(wa, fb, ig + 1)
            else -> return
        }
        service?.sendSocialCounts(next.first, next.second, next.third)
        addSocialSplit(pkg)
        service?.sendSocialSplit(socialSplit.value)
    }

    /** Clear all social unread counters (the APK's clearRecords() equivalent). */
    fun clearSocialCounts() {
        socialCounts.value = Triple(0, 0, 0)
        clearSocialSplit()
        service?.sendSocialCounts(0, 0, 0)
        service?.sendSocialSplit(SocialSplit())
    }

    @Volatile private var replyText: String? = null
    @Volatile private var replyUntilMs = 0L

    /** Reply text to show in the nav row while the override is active. */
    fun currentReplyText(): String? =
        if (System.currentTimeMillis() < replyUntilMs) replyText else null

    // UI delegates. All are explicit user actions; none run automatically on
    // connect, so the Bluetooth link setup is unchanged.
    fun applyClusterSettings(writeRideMode: Boolean = true) =
        service?.applyClusterSettings(writeRideMode)
    fun sendTrip(trip: Int, reset: Boolean) = service?.sendTrip(trip, reset)
    fun sendCalibrationRequest() = service?.sendCalibrationRequest()
    fun sendFollowMeTimer(minutes: Int) = service?.sendFollowMeTimer(minutes)
    fun sendRiderGreeting() = service?.sendRiderGreeting()
    fun sendRoadName(name: String) = service?.sendRoadName(name)
}

/** All BLE entry points are guarded by [hasBluetoothPermission] at runtime. */
@SuppressLint("MissingPermission")
class ClusterService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // applicationContext is null in a field initializer (before attachBaseContext),
    // so create the bridge in onCreate once the Service has a real Context.
    private lateinit var voiceBridge: VoiceAssistantBridge
    private val coldStartTracker = ColdStartTracker(
        completedDayProvider = { RideStore.warmupCompletedDay },
        onColdStart = { startTemp, ambient, target, atMs ->
            ColdStartStore.recordStart(startTemp, ambient, target, atMs)
        },
    )
    /** Set at 100% warm-up; cleared only after the dash actually shows it. */
    @Volatile private var warmupReadyPending = false
    private val writeLock = Mutex()
    /** Serialises ride uploads from the sync loop and from a ride ending. */
    private val rideUploadLock = Mutex()
    private val main = Handler(Looper.getMainLooper())
    // Last ignition state seen on a real 0x10 frame; other frame types reuse
    // the merged snapshot.
    @Volatile private var lastIgnitionOn = false
    private var lastEcoFrameAtMs = 0L
    private var lastLoggedEconomy = -1
    private var wasEcoMode = false
    // True once this link has written the saved settings. A reconnect then
    // leaves the dash alone instead of re-writing the same frames and changing
    // the screen every time the bike links.
    @Volatile private var settingsSentThisSession = false
    // The foreground notification is only meaningful while Bluetooth is on.
    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateForegroundForBluetooth()
            val state = intent?.takeIf {
                it.action == BluetoothAdapter.ACTION_STATE_CHANGED
            }?.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
            if (state == BluetoothAdapter.STATE_OFF) {
                // Stale scan rows would keep showing "Nearby" with Bluetooth
                // powered off, and a tap could not connect to any of them.
                scanCallback?.let { cb ->
                    runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
                }
                scanCallback = null
                ClusterRepository.devices.value = emptyList()
                FrameLog.note("BLUETOOTH OFF - nearby list cleared")
                return
            }
            // Bluetooth was toggled back on - redial the remembered cluster so
            // the user never has to reopen the app to get the link back.
            if (state == BluetoothAdapter.STATE_ON &&
                ClusterRepository.drivingMode.value &&
                !manualDisconnect && !lastAddress.isNullOrBlank() && gatt == null
            ) {
                FrameLog.note("BLUETOOTH ON - redial $lastAddress")
                connectTo(lastAddress!!)
            }
        }
    }
    private var bluetoothReceiverRegistered = false

    @Volatile private var gatt: BluetoothGatt? = null
    // Guards parking capture: a fresh spot is saved once per connect/disconnect
    // cycle, never from repeated disconnect callbacks or background location.
    @Volatile private var connectionEstablished = false
    // Invalidates an in-flight parking fix if the bike reconnects before it lands.
    @Volatile private var parkingEpoch = 0
    @Volatile private var writeChar: BluetoothGattCharacteristic? = null
    @Volatile private var discoveryStarted = false
    // Consecutive discovery failures on the current attempt (retry once,
    // then tear down and redial instead of sitting in a zombie link).
    private var discoveryFailures = 0
    private var cccdRetryDone = false
    @Volatile private var lastWriteAtMs = 0L
    /**
     * ATT MTU the link settled on. Frames longer than mtu-3 (photo chunks,
     * 179 bytes) cannot be written as no-response writes; they use a long
     * write instead. Default 23 = one 20-byte frame until negotiated.
     */
    @Volatile private var negotiatedMtu = 23
    @Volatile private var lastAddress: String? = null
    private var keepaliveJob: Job? = null
    private var navJob: Job? = null
    @Volatile private var lastNavControlAtMs = 0L
    private var trafficJob: Job? = null
    private var mediaKeyJob: Job? = null
    private var phoneEventJob: Job? = null
    private var warmupNoticeJob: Job? = null
    private var speedAlertJob: Job? = null
    private var syncJob: Job? = null
    /** Signal learning cloud sync: pull once per session, push only on change. */
    private var signalRestored = false
    private var lastSignalUploadVersion = -1L
    /** Debounced prompt signal backup (new taps/stops/clears), see below. */
    private var signalBackupJob: Job? = null
    private val signalUploadLock = Mutex()
    /** True once the account app-state has been pulled this process. */
    @Volatile private var accountStateRestored = false
    /** The generic prefs bundle is applied once, before explicit LWW fields. */
    @Volatile private var prefsBundleRestored = false
    /** Repeated Sync taps inside this window reuse the pass already starting. */
    private var lastManualSyncMs = 0L
    /** Single-flight odometer backup so a burst of frames cannot queue uploads. */
    private var odoBackupJob: Job? = null
    /** Cloud sync is skipped while offline; cached data stays on screen. */
    @Volatile private var online = true
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    // Throttle for live odometer reports: re-send after 1 km or 30 s.
    private var lastReportedOdoKm = 0
    private var lastOdoReportAtMs = 0L
    private var lastSeenOdoKm = 0.0
    // Last 50 km milestone already notified, tied to the last general service
    // odometer so a new service re-arms the reminders from 2700 km again.
    private var lastServiceReminderKm = -1
    private var lastServiceReminderBaseKm = -1
    private var reconnectJob: Job? = null
    private var connectWatchdog: Job? = null
    // A GATT connect attempted while bonding is still in progress fails with
    // 147 on some phones - the classic "connects only sometimes" symptom.
    private var bondWaitJob: Job? = null
    private var bondWaiter: BroadcastReceiver? = null
    private var reconnectAttempts = 0
    private var writeFailures = 0
    // True while [gatt] is a pending autoConnect: the controller is scanning
    // for the cluster and will deliver STATE_CONNECTED when it reappears.
    // No app-side watchdog or wake lock applies in this state (see
    // ReconnectPolicy) - only the long recycle watchdog below.
    @Volatile private var autoPending = false
    private var autoWatchdog: Job? = null
    /** Last RSSI read on the live link (dBm); 0 = never read this session. */
    @Volatile private var lastRssiDbm = 0
    /** Set by an explicit disconnect so the auto-retry never fights the user. */
    @Volatile private var manualDisconnect = false
    private var disconnectedAtMs = 0L
    // Link diagnostics for the frame log: how long the link stayed up and when
    // the last cluster frame arrived, so a future drop can be explained.
    private var connectedAtMs = 0L
    private var lastFrameAtMs = 0L
    /**
     * Unread missed calls for the 0x4A keepalive (byte 10). TVS Connect reads
     * CallLog.Calls with type=MISSED and is_read=0, requires READ_CALL_LOG and
     * caps the value at 99. Reading it fresh each keepalive means a call the
     * user has since opened no longer shows as missed on the dash.
     */
    @SuppressLint("MissingPermission")
    private fun currentMissedCalls(): Int {
        // Never touch the call-log provider without a live link. This keeps the
        // Bluetooth-off path byte-for-byte identical to the previous build.
        if (gatt == null) return 0
        if (ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.READ_CALL_LOG
            ) != PackageManager.PERMISSION_GRANTED
        ) return 0
        // The keepalive runs every 2 s; a provider query that often only
        // churns the loop thread. The missed count changes on human time
        // scales, so a 30 s cache is plenty fresh for the dash byte.
        val now = System.currentTimeMillis()
        if (now - missedCallsCacheAtMs < 30_000L) return missedCallsCache
        val value = runCatching {
            contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls._ID),
                "${CallLog.Calls.TYPE}=? AND ${CallLog.Calls.IS_READ}=?",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString(), "0"),
                null,
            )?.use { it.count.coerceAtMost(99) } ?: 0
        }.getOrDefault(0)
        missedCallsCache = value
        missedCallsCacheAtMs = now
        return value
    }

    @Volatile private var missedCallsCache = 0
    @Volatile private var missedCallsCacheAtMs = 0L
    // Remembered bike survives a service/process restart (OEM battery optimisers
    // love to kill background BLE services). Shares MainActivity's prefs so the
    // UI and the service always agree on the last linked cluster.
    private val linkPrefs by lazy { getSharedPreferences("jupiter_device", MODE_PRIVATE) }
    private var speedAlertActive = false
    private var lastSpeedAlertMs = 0L
    // The dash latches the first text it gets on a row and ignores identical
    // rewrites, so after another card (call, message, speed alert) wrote the
    // navigation row the bridge must blank it once before the nav text again.
    @Volatile private var navRowDirty = true
    // True only during the short over-speed alert burst that owns the dash.
    @Volatile private var speedAlertBurst = false
    /** Last ~110 m cell looked up for the road limit (empty = none yet). */
    @Volatile private var roadLimitKey = ""
    private var lastRoadLimitKmh = 0
    private var lastRoadLimitAtMs = 0L
    private var lastRoadLimitAttemptMs = 0L
    private var failedRoadLimitKey = ""
    private var lastNotificationKey = ""
    /** True only after a successful startForeground(), so we never stop one we never started. */
    @Volatile private var foregroundActive = false
    /** FGS types currently applied (0 = not foreground). Tracked so the
     *  location type can be ADDED later: a service promoted before the
     *  location permission was granted keeps foregroundActive=true forever,
     *  and without the location type Android stops delivering GPS fixes
     *  with the screen off - which froze weather at the ride-start point. */
    @Volatile private var foregroundTypes = 0
    @Volatile private var gpsSpeedMps = -1f
    @Volatile private var gpsAccuracyM = -1f
    // Latest fix while the bike is connected. Weather follows the rider rather
    // than the parked spot, so a long ride still shows the right city.
    @Volatile private var liveLatLng: Pair<Double, Double>? = null
    @Volatile private var liveFixAtMs = 0L
    /** Fix time (Location.time) of [liveLatLng]; receipt time alone cannot
     *  tell a fresh fix from a stale cache being replayed minutes later. */
    @Volatile private var liveFixTimeMs = 0L
    private var gpsListener: LocationListener? = null
    // Signal learning rides the same GPS stream: a completed stop near a
    // junction is one red wait, and repeated stops elsewhere become a new
    // junction. Never counts while parked because stops are capped.
    private val signalStopTracker = StopTracker()
    @Volatile private var lastBearingDeg = 0f
    private var lastSignalFix: SignalFix? = null
    // Countdown row in the navigation bridge.
    private var lastSignalText = ""
    private var lastSignalWriteAt = 0L
    private var signalWasShown = false
    // Countdown card with no navigation: the message-card pair (0x53
    // junction name + 0x4C countdown) - the channel that demonstrably
    // renders text on this dash over any screen, unlike bare 0x4C/0x63
    // rows on a selected screen. A dedicated job repeats the pair every
    // 500 ms (see startSignalCardJob): slower repeats let the dash card
    // expire between ticks and reopen - the visible flash.
    private var signalCardJob: Job? = null
    @Volatile private var signalCardShown = false
    private var signalCardJunctionId = ""
    // Ride-scoped passed/re-approach lifecycle for signal junctions. Unlike
    // the old 60-second map TTL, a passed junction stays hidden until a real
    // close U-turn/re-approach or a new ride.
    private val signalApproachLifecycle =
        com.jupiterconnect.session.JunctionApproachLifecycle()
    // Last fresh-fix hunt for the signal countdown, and the last logged
    // signal-state reason (logged once per state change, not per loop).
    @Volatile private var lastSignalHuntAtMs = 0L
    private var lastSignalLogKey = ""
    // Rider-photo transfer bookkeeping: the init is re-sent after an update
    // (the cluster can drop the stored photo) but never while one is running.
    @Volatile private var photoInitAtMs = 0L
    @Volatile private var lastPhotoRequestMs = 0L
    // BLE callbacks are delivered on the main looper. Keep GPS callbacks on a
    // separate thread so a burst of fixes cannot delay them.
    private var gpsThread: HandlerThread? = null
    private val batteryHistory = ArrayDeque<Double>()
    // Fault-card edge/timer state (see checkFaultCards).
    private var prevMilOn = false
    private var prevFuelSensorFault = false
    private var prevIsgBlinkCode = 0
    private var prevOtaStatus = 0
    // Last ignition state seen on a real 0x10 frame. Other frame types reuse
    // the merged snapshot, so their ignition bit can be stale right after
    // connect - that stale `false` used to end the previous ride and flash
    // TRIP ECO on the dash the moment the ignition was switched on.
    private var lastPrimaryIgnitionOn = false
    /**
     * A brief ignition-off (<= 10 s) while the rider fixes something is part
     * of the same journey, not a new ride. Finalisation is deferred by this
     * grace window and cancelled if ignition comes back in time.
     */
    private val RIDE_END_GRACE_MS = 10_000L
    private var pendingRideEndJob: Job? = null
    private var ignitionOffSinceMs = 0L
    private var chargingSinceMs = 0L
    private var chargingCardShown = false
    private var indicatorSinceMs = 0L
    private var indicatorCardShown = false
    private var lastAnomalyKey = ""
    @SuppressLint("MissingPermission") private var scanCallback: ScanCallback? = null

    private val adapter: BluetoothAdapter?
        get() = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    override fun onCreate() {
        super.onCreate()
        // The service can be the first thing to run after boot, so install the
        // crash capture here too (it is a no-op if the app already did).
        com.jupiterconnect.debug.CrashLog.install(this)
        voiceBridge = VoiceAssistantBridge(this)
        ClusterRepository.initPrefs(applicationContext)
        FrameLog.init(applicationContext)
        RideStore.init(applicationContext)
        ColdStartStore.init(applicationContext)
        SupabaseClient.init(applicationContext)
        com.jupiterconnect.travel.TravelSync.init(applicationContext)
        coldStartTracker.setLastRunMs(RideStore.warmupLastRunMs)
        coldStartTracker.setCompletedDay(RideStore.warmupCompletedDay)
        createChannel()
        ClusterRepository.service = this
        restoreRiderPhotoFromCloud()
        // Restore the last linked bike so a killed service can redial it on
        // restart instead of sitting idle with no address to connect to.
        lastAddress = linkPrefs.getString(KEY_LINK_ADDRESS, null)
            ?: DeviceMemory.read(applicationContext)?.address
        manualDisconnect = linkPrefs.getBoolean(KEY_USER_DISCONNECTED, false)
        runCatching<Unit> {
            registerReceiver(bluetoothStateReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
            bluetoothReceiverRegistered = true
        }
        registerNetworkCallback()
        logLinkEnvironment()
        // Foreground promotion happens in onStartCommand, only when this start
        // was requested as a foreground service (driving mode on). Calling
        // stopForeground here when we were started with a plain startService()
        // used to kill the app as soon as Bluetooth was off.
        // Keep rides, fuel logs and app state synced even with no bike linked.
        startRideSync()
        startBrightnessAutomationLoop()
    }

    /**
     * One line per service start describing the conditions that silently
     * kill BLE on this phone: battery optimisation, background restriction
     * (both can reset after an OS/app update on OxygenOS), bond state and
     * driving mode. Read alongside the LINK DOWN line of any mystery drop.
     */
    private fun logLinkEnvironment() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            val ignoringBattery = pm?.isIgnoringBatteryOptimizations(packageName) == true
            val bgRestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                (getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
                    ?.isBackgroundRestricted == true
            } else false
            val bonded = lastAddress?.let { addr ->
                runCatching {
                    adapter?.getRemoteDevice(addr)?.bondState == BluetoothDevice.BOND_BONDED
                }.getOrDefault(false)
            } == true
            FrameLog.note(
                "LINK ENV batteryOptIgnored=$ignoringBattery bgRestricted=$bgRestricted " +
                    "bonded=$bonded driving=${ClusterRepository.drivingMode.value} " +
                    "btOn=${adapter?.isEnabled == true}")
        }
    }

    /** Foreground only while driving mode is on AND Bluetooth is powered. */
    private fun updateForegroundForBluetooth() {
        val wanted = ClusterRepository.drivingMode.value && adapter?.isEnabled == true
        if (wanted) {
            if (!foregroundActive) startForegroundSafe(baseForegroundTypes())
            else ensureLocationForegroundType()
            updateNotification()
        } else if (foregroundActive) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foregroundActive = false
            foregroundTypes = 0
            lastNotificationKey = ""
        }
    }

    /**
     * TVS Connect falls back from a typed foreground service to connectedDevice
     * only when an OEM rejects the requested type. We do the same so the link
     * survives devices that enforce foreground-service types strictly.
     */
    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Types for the always-on driving foreground service. Android 14+ only
     * delivers location to a background foreground service that declares the
     * location type — without it the live GPS stream behind the parked spot,
     * weather and GPS speed silently stops with the screen off. Requesting
     * the type without the grant throws, so it is added only when held.
     */
    private fun baseForegroundTypes(): Int {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (hasLocationPermission()) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        return types
    }

    private fun startForegroundSafe(types: Int) {
        try {
            ServiceCompat.startForeground(this, 1, buildNotification(), types)
            foregroundActive = true
            foregroundTypes = types
        } catch (e: SecurityException) {
            FrameLog.note("FOREGROUND typed start denied - retrying connectedDevice")
            runCatching {
                ServiceCompat.startForeground(
                    this, 1, buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            }.onSuccess {
                    foregroundActive = true
                    foregroundTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                }
                .onFailure { FrameLog.note("FOREGROUND fallback failed: ${it.message}") }
        } catch (e: Exception) {
            FrameLog.note("FOREGROUND start failed: ${e.message}")
        }
    }

    /**
     * Add the location FGS type if the running foreground service lacks it.
     * Permission may have been granted after the service was promoted
     * (first-run request, or a Settings toggle): without this upgrade,
     * Android 14+ withholds background/screen-off location delivery and
     * the live fix freezes where the ride started, pinning weather and
     * the place row there. Re-calling startForeground adds the type.
     * Cheap no-op once applied, so callers may invoke it on any cadence.
     */
    @Volatile private var lastLocationTypeAttemptMs = 0L

    private fun ensureLocationForegroundType() {
        if (!foregroundActive || foregroundTypes == 0) return
        if (foregroundTypes and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0) return
        if (!hasLocationPermission()) return
        // Called every keepalive tick (~2 s): if the typed start keeps
        // falling back (OEM rejecting the type), don't churn startForeground
        // constantly - retry at most once a minute.
        val now = System.currentTimeMillis()
        if (now - lastLocationTypeAttemptMs < 60_000L) return
        lastLocationTypeAttemptMs = now
        FrameLog.note("FOREGROUND adding location type (types=$foregroundTypes)")
        val wanted = foregroundTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        startForegroundSafe(wanted)
    }

    /** Partial wake lock while linked, matching TVS Connect's BleClusterSync. */
    private var wakeLock: PowerManager.WakeLock? = null

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            wakeLock = (getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JupiterConnect::BleClusterSync")
                ?.apply { setReferenceCounted(false) }
        }
        // Held indefinitely while linked/driving (released on disconnect,
        // reconnect-abort and destroy): a timed lock that lapses while the
        // screen is off lets Doze freeze the keepalive loop mid-ride, which
        // is the "disconnects when the screen is closed" failure.
        runCatching { wakeLock?.acquire() }
    }

    /** Ask the system to rebind our notification listener if the OEM unbound it. */
    private fun rebindNotificationListener() {
        runCatching {
            android.service.notification.NotificationListenerService.requestRebind(
                android.content.ComponentName(
                    this, com.jupiterconnect.nav.MapsNotificationListener::class.java))
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    /**
     * Separate ref-counted lock for the post-disconnect parking-fix hunt. The
     * BLE lock above is released the moment the link drops, which let Doze
     * starve the fresh-fix wait; this one lives from hunt start to finish.
     */
    private var parkingWakeLock: PowerManager.WakeLock? = null

    private fun acquireParkingWakeLock() {
        if (parkingWakeLock == null) {
            parkingWakeLock = (getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JupiterConnect::ParkedFix")
                ?.apply { setReferenceCounted(true) }
        }
        runCatching { parkingWakeLock?.acquire(60_000L) }
    }

    private fun releaseParkingWakeLock() {
        runCatching { if (parkingWakeLock?.isHeld == true) parkingWakeLock?.release() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService() REQUIRES a prompt startForeground() call even
        // if Bluetooth is off or permissions are missing — otherwise Android
        // kills the app for an FGS start violation. Do this before any guard.
        if (intent?.getBooleanExtra(EXTRA_FOREGROUND, false) == true ||
            ClusterRepository.drivingMode.value
        ) {
            if (!foregroundActive) {
                startForegroundSafe(baseForegroundTypes())
            }
        }
        // OxygenOS sometimes unbinds the notification listener after an app
        // update or process kill, which silently stops BOTH call mirroring
        // and navigation mirroring. Ask the system to rebind ours (a no-op
        // when it is already bound or the user never granted access).
        rebindNotificationListener()
        if (!hasBluetoothPermission()) return START_STICKY
        // Always handle the requested action HERE, in onStartCommand, which is
        // guaranteed to run after onCreate has set ClusterRepository.service.
        // Launching the service and then posting scan()/connect() to the main
        // thread raced with onCreate and silently dropped the action when the
        // service reference was still null ΓÇö "Bluetooth not connecting".
        when (intent?.action) {
            ACTION_DRIVING_MODE ->
                onDrivingModeChanged(intent.getBooleanExtra(EXTRA_DRIVING_ENABLED, false))
            ACTION_CONNECT -> intent.getStringExtra(EXTRA_ADDRESS)?.let { connectTo(it) }
                ?: startScan()
            ACTION_SCAN -> startScan()
            ACTION_FORGET -> forgetLinkedBike()
            else -> {
                // Null intent = the system restarted a stuck service. Redial the
                // remembered cluster; a persisted user disconnect is respected.
                if (!manualDisconnect && !lastAddress.isNullOrBlank()) {
                    FrameLog.note("SERVICE RESTART - redial $lastAddress")
                    connectTo(lastAddress!!)
                } else {
                    startScan()
                }
            }
        }
        updateForegroundForBluetooth()
        return START_STICKY
    }

    /** Enter or leave the only state in which this app touches BLE. */
    private fun onDrivingModeChanged(enabled: Boolean) {
        FrameLog.note("DRIVING MODE ${if (enabled) "ON" else "OFF"}")
        // The service is authoritative: onCreate resets the flow from prefs, so
        // an ACTION_DRIVING_MODE intent must re-apply it or every BLE gate skips.
        ClusterRepository.persistDrivingMode(enabled)
        if (!enabled) {
            // Park the scooter and stop every BLE loop before hiding the link.
            if (connectionEstablished || gatt != null || ClusterRepository.scanning.value) {
                disconnectNow()
            }
            scanCallback?.let { cb ->
                runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
                scanCallback = null
            }
            ClusterRepository.scanning.value = false
            reconnectJob?.cancel()
            reconnectJob = null
            ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(error = null)
        } else {
            // Turning riding mode back on is an explicit request to link again.
            // Clear the disconnect flag even if Bluetooth is still off, so the
            // adapter-on receiver will redial the remembered bike later.
            manualDisconnect = false
            linkPrefs.edit().putBoolean(KEY_USER_DISCONNECTED, false).apply()
            if (adapter?.isEnabled == true) {
                if (!lastAddress.isNullOrBlank()) connectTo(lastAddress!!) else startScan()
            }
        }
        updateForegroundForBluetooth()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun hasBluetoothPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, android.Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }

    fun startScan() {
        // An explicit Scan tap from More must work even with Driving mode off;
        // the background/auto paths still obey the toggle.
        val forced = forceNextScan
        forceNextScan = false
        if (!ClusterRepository.drivingMode.value && !forced) {
            FrameLog.note("SCAN skipped: driving mode off")
            return
        }
        if (!hasBluetoothPermission()) {
            ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
                error = "Bluetooth permission not granted - grant it in Settings")
            Log.w(TAG, "scan refused: no bluetooth permission")
            return
        }
        val adapter = adapter
        if (adapter == null || !adapter.isEnabled) {
            ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
                error = "Bluetooth is off - turn it on and scan again")
            Log.w(TAG, "scan refused: bluetooth off")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
                error = "BLE scanner unavailable on this device")
            return
        }
        // Stop any previous scan so repeated taps never stack callbacks.
        scanCallback?.let { old -> runCatching { scanner.stopScan(old) } }
        // Nearby shows only live advertisements found by this scan. Saved/
        // bonded devices are not mixed in; the remembered bike is shown
        // separately under LAST CONNECTED.
        ClusterRepository.devices.value = emptyList()
        ClusterRepository.scanning.value = true
        Log.i(TAG, "scan started")

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                record(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { record(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                ClusterRepository.scanning.value = false
                val msg = when (errorCode) {
                    SCAN_FAILED_ALREADY_STARTED -> "A scan is already running"
                    SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "App could not register for scanning"
                    SCAN_FAILED_FEATURE_UNSUPPORTED -> "This phone does not support BLE scanning"
                    SCAN_FAILED_INTERNAL_ERROR -> "Bluetooth stack error - try again"
                    else -> "Scan failed (code $errorCode)"
                }
                ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(error = msg)
                Log.w(TAG, "scan failed: $errorCode - $msg")
            }
        }
        scanCallback = callback
        try {
            scanner.startScan(callback)
        } catch (e: SecurityException) {
            ClusterRepository.scanning.value = false
            ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(error = e.message)
            Log.w(TAG, "startScan threw: ${e.message}")
            return
        }
        // Time-box the scan: it is the most battery-hungry thing the app does.
        main.postDelayed({
            if (ClusterRepository.scanning.value) {
                runCatching { scanner.stopScan(callback) }
                ClusterRepository.scanning.value = false
                Log.i(TAG, "scan timed out")
            }
        }, SCAN_TIMEOUT_MS)
    }

    private fun record(result: ScanResult) {
        val device = result.device ?: return
        val address = device.address ?: return
        // Advertised name first: `device.name` is frequently null until bonded.
        val advertised = runCatching { result.scanRecord?.deviceName }.getOrNull()
        val name = advertised ?: device.name ?: "Unknown ${address.takeLast(5)}"
        val byName = CLUSTER_NAME_RE.containsMatchIn(name)
        val byUuid = runCatching {
            result.scanRecord?.serviceUuids?.any {
                it.uuid?.toString()?.equals(Gatt.SERVICE, ignoreCase = true) == true
            } == true
        }.getOrDefault(false)
        val isCluster = byName || byUuid

        // The Jupiter cluster advertises as TVS BT / TVSBT (the name TVS Connect
        // shows). Show only those devices in Nearby - headphones, watches and
        // other phones are noise and must not be offered as the scooter.
        if (!isCluster) return
        val entry = ScannedDevice(address, name, result.rssi, isCluster)
        val current = ClusterRepository.devices.value.toMutableList()
        val idx = current.indexOfFirst { it.address == address }
        if (idx < 0) current.add(entry)
        else if (result.rssi > current[idx].rssi) current[idx] = entry
        ClusterRepository.devices.value = current.sortedWith(
            compareByDescending<ScannedDevice> { it.isCluster }
                .thenByDescending { it.rssi })
        Log.d(TAG, "seen: $name [$address] rssi=${result.rssi} cluster=$isCluster")
    }

    /** User/service initiated connect: clear any retry backoff first. */
    fun connectTo(address: String) {
        if (!hasBluetoothPermission()) return
        // A stale remembered address must not win over a cluster we have
        // actually discovered in this scan.
        val discovered = ClusterRepository.devices.value.firstOrNull { it.isCluster }
        val target = discovered?.address ?: address
        if (target != address) FrameLog.note("CONNECT corrected $address -> $target (cluster)")
        lastAddress = target
        manualDisconnect = false
        linkPrefs.edit()
            .putString(KEY_LINK_ADDRESS, target)
            .putBoolean(KEY_USER_DISCONNECTED, false)
            .apply()
        reconnectJob?.cancel()
        reconnectJob = null
        cancelAutoWatchdog()
        reconnectAttempts = 0
        // A pending auto connect (or any unestablished attempt) must be torn
        // down first: attemptConnect would otherwise bail on gatt != null
        // and the rider's tap would do nothing while the controller waits.
        if (gatt != null && !connectionEstablished) {
            val pending = gatt
            gatt = null
            autoPending = false
            writeChar = null
            closeGattSafely(pending, disconnectFirst = true)
            FrameLog.note("CONNECT tap - dropped pending attempt for a direct try")
        }
        attemptConnect(target)
    }

    /** Forget must also stop the live service, or it just redials and re-remembers. */
    private fun forgetLinkedBike() {
        FrameLog.note("FORGET - clearing the remembered bike")
        reconnectJob?.cancel()
        reconnectJob = null
        disconnectNow()
        lastAddress = null
        writeChar = null
        linkPrefs.edit()
            .remove(KEY_LINK_ADDRESS)
            .putBoolean(KEY_USER_DISCONNECTED, true)
            .apply()
    }

    /**
     * Low-level connect used by user taps (direct) and the retry loop.
     * [auto] requests a pending autoConnect: the controller scans for the
     * cluster with no timeout and connects when it reappears.
     */
    private fun attemptConnect(address: String, auto: Boolean = false) {
        // The bike icon is the only permission to touch BLE. Auto or manual
        // connects are both refused while it is off.
        if (!ClusterRepository.drivingMode.value) {
            FrameLog.note("CONNECT skipped: driving mode off")
            return
        }
        if (!hasBluetoothPermission()) return
        if (bondWaitJob?.isActive == true) {
            FrameLog.note("CONNECT ignored: waiting for pairing")
            return
        }
        scanCallback?.let { cb -> runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) } }
        ClusterRepository.scanning.value = false
        if (gatt != null) {
            Log.w(TAG, "connect ignored: gatt already active")
            return
        }
        val device: BluetoothDevice = try {
            adapter?.getRemoteDevice(address) ?: return
        } catch (e: IllegalArgumentException) {
            ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
                error = e.message)
            return
        }
        // Some clusters refuse GATT until bonded, but a connect issued while
        // pairing is still running fails with 147. Finish pairing first.
        if (device.bondState != BluetoothDevice.BOND_BONDED) {
            if (device.bondState == BluetoothDevice.BOND_NONE) {
                runCatching { device.createBond() }
                Log.i(TAG, "createBond requested for $address")
            }
            connectWhenBonded(device, address)
            return
        }
        doConnect(device, address, auto)
    }

    private fun doConnect(device: BluetoothDevice, address: String, auto: Boolean = false) {
        if (gatt != null) return
        FrameLog.note("CONNECT GATT $address mode=${if (auto) "auto" else "direct"}")
        Log.i(TAG, "connectGatt -> $address")
        // On redial attempts, clear the framework's cached GATT table first:
        // after repeated drops the stack can wedge on a stale cache and
        // every connectGatt fails with status 133 (GATT_ERROR) until the
        // cache is flushed. Reflection-only, best-effort, retries only.
        if (reconnectAttempts > 0) {
            runCatching {
                device.javaClass.getMethod("refresh").invoke(device)
            }.onFailure { FrameLog.note("GATT cache refresh skipped: ${it.message}") }
        }
        val newGatt = try {
            device.connectGatt(this, auto, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) {
            // A throw here (permission revoked mid-flight, stack busy)
            // previously escaped into the reconnect coroutine and silently
            // ended all retrying.
            FrameLog.note("CONNECT GATT threw for $address: ${e.message} - retrying")
            if (auto) scheduleAutoRetry(address) else scheduleReconnect()
            return
        }
        if (newGatt == null) {
            // Stack busy: connectGatt refused outright. The connect watchdog
            // would bail on gatt==null without scheduling anything, leaving
            // the link dead until the user intervened. Retry via backoff.
            FrameLog.note("CONNECT GATT returned null for $address - retrying")
            if (auto) scheduleAutoRetry(address) else scheduleReconnect()
            return
        }
        gatt = newGatt
        autoPending = auto
        // A pending auto connect has no app-side deadline: the controller
        // keeps scanning (screen off included) until the cluster appears.
        // Only a long recycle watchdog guards a wedged stack. A direct
        // attempt keeps the 35 s stall watchdog.
        if (auto) armAutoWatchdog() else armConnectWatchdog()
    }

    private fun cancelAutoWatchdog() {
        autoWatchdog?.cancel()
        autoWatchdog = null
    }

    /**
     * An auto connect that could not even be started (stack busy, permission
     * revoked mid-flight) must not re-enter scheduleReconnect synchronously -
     * that would spin connectGatt in a hot loop. Wait, then re-pend.
     */
    private fun scheduleAutoRetry(address: String) {
        if (manualDisconnect || reconnectJob?.isActive == true) return
        FrameLog.note("AUTO RETRY in ${AUTO_RETRY_DELAY_MS / 1000}s")
        reconnectJob = scope.launch {
            delay(AUTO_RETRY_DELAY_MS)
            reconnectJob = null
            if (manualDisconnect || !ClusterRepository.drivingMode.value || gatt != null) {
                return@launch
            }
            if (adapter?.isEnabled != true) return@launch
            attemptConnect(address, auto = true)
        }
    }

    /**
     * A pending auto connect that never links up in ~10 minutes is recycled
     * (close + fresh pending auto connect) so a wedged GATT client cannot
     * sit deaf forever. It deliberately does NOT fall back to direct
     * attempts - the controller scan is the whole point of this state.
     */
    private fun armAutoWatchdog() {
        cancelAutoWatchdog()
        autoWatchdog = scope.launch {
            delay(ReconnectPolicy.AUTO_RECYCLE_MS)
            if (!autoPending || connectionEstablished || gatt == null) return@launch
            val address = lastAddress
            FrameLog.note("AUTO CONNECT recycle after ${ReconnectPolicy.AUTO_RECYCLE_MS / 1000}s - re-pending")
            val stale = gatt
            gatt = null
            autoPending = false
            writeChar = null
            closeGattSafely(stale, disconnectFirst = true)
            if (address != null && !manualDisconnect &&
                ClusterRepository.drivingMode.value) {
                attemptConnect(address, auto = true)
            }
        }
    }

    /** Wait for the pairing broadcast, with a hard timeout so we never stall. */
    private fun connectWhenBonded(device: BluetoothDevice, address: String) {
        finishBondWait()
        ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
            error = "Pairing with cluster...")
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val extra: BluetoothDevice? =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent?.getParcelableExtra(
                            BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent?.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                if (extra?.address != address) return
                when (intent?.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)) {
                    BluetoothDevice.BOND_BONDED, BluetoothDevice.BOND_NONE -> {
                        val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
                        FrameLog.note("PAIR state=$state for $address - connecting")
                        finishBondWait()
                        doConnect(device, address)
                    }
                }
            }
        }
        bondWaiter = receiver
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(receiver, filter)
            }
        }
        bondWaitJob = scope.launch {
            delay(15_000L)
            if (bondWaiter === receiver) {
                FrameLog.note("PAIR wait timed out - connecting anyway")
                finishBondWait()
                doConnect(device, address)
            }
        }
    }

    private fun finishBondWait() {
        bondWaitJob?.cancel()
        bondWaitJob = null
        bondWaiter?.let { runCatching { unregisterReceiver(it) } }
        bondWaiter = null
    }

    /**
     * A direct connect (autoConnect = false) gets exactly one attempt. Some
     * phones never deliver a STATE_CONNECTED *or* a STATE_DISCONNECTED callback
     * when the cluster is momentarily unreachable, leaving [gatt] non-null so
     * every later retry bails out on the `gatt != null` guard. This watchdog is
     * armed only while a connect is pending - it can never tear down a live
     * link, unlike the old "no frames for 25s" force-reconnect that was reverted.
     */
    private fun armConnectWatchdog() {
        connectWatchdog?.cancel()
        connectWatchdog = scope.launch {
            delay(CONNECT_WATCHDOG_MS)
            if (connectionEstablished || gatt == null) return@launch
            recoverStalledConnect()
        }
    }

    /**
     * A bare close() on Android can leave a half-open GATT client behind; the
     * next connectGatt then fails with 147 "sometimes, but not always". Always
     * ask the stack to disconnect first, and close only after it has settled.
     * The DISCONNECTED callback still closes its own Gatt immediately - that is
     * the one place where Android has already finished the teardown.
     */
    private fun closeGattSafely(g: BluetoothGatt?, disconnectFirst: Boolean) {
        if (g == null) return
        if (disconnectFirst) runCatching { g.disconnect() }
        main.postDelayed({ runCatching { g.close() } }, if (disconnectFirst) 750L else 0L)
    }

    /** Clear a connect that never came up and hand control back to the backoff loop. */
    private fun recoverStalledConnect() {
        FrameLog.note("CONNECT STALLED ${CONNECT_WATCHDOG_MS / 1000}s - dropping and retrying")
        val g = gatt
        gatt = null
        writeChar = null
        discoveryStarted = false
        discoveryFailures = 0
        connectionEstablished = false
        closeGattSafely(g, disconnectFirst = true)
        connectWatchdog?.cancel()
        connectWatchdog = null
        cancelAutoWatchdog()
        autoPending = false
        keepaliveJob?.cancel()
        keepaliveJob = null
        weatherRefreshJob?.cancel()
        weatherRefreshJob = null
        navJob?.cancel()
        navJob = null
        trafficJob?.cancel()
        trafficJob = null
        mediaKeyJob?.cancel()
        mediaKeyJob = null
        releaseWakeLock()
        ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
            connected = false, error = "Link stalled - reconnecting")
        updateNotification()
        scheduleReconnect()
    }

    /**
     * Recover a lost link. A failed attempt (status 147) and a real drop
     * (status 8) both land here, but a manual disconnect or Bluetooth-off
     * never does - no endless retry loop.
     *
     * Hybrid strategy (see [ReconnectPolicy]): the first two retries are
     * quick direct connects (they cover the common transient fade in
     * seconds); after that a single pending autoConnect is handed to the
     * Bluetooth controller, which scans with the screen off and reconnects
     * the instant the cluster reappears - no wake lock, no coroutine timer
     * for Doze to freeze, no 30 s timeout burning radio while parked.
     */
    private fun scheduleReconnect() {
        val address = lastAddress ?: return
        if (!ClusterRepository.drivingMode.value) return
        if (manualDisconnect || reconnectJob?.isActive == true) return
        // Already waiting on the controller: a second pending attempt (or a
        // timer racing it) would only fight the live one.
        if (autoPending && gatt != null && !connectionEstablished) return
        val adapter = adapter
        if (adapter == null || !adapter.isEnabled) {
            ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
                error = "Bluetooth is off - turn it on to reconnect")
            return
        }
        // A connect attempt that never reported back leaves gatt non-null and
        // the `gatt != null` guard below would skip every retry forever. Close
        // that stale object, but only when no live link was ever established.
        if (gatt != null && !connectionEstablished) {
            val stale = gatt
            gatt = null
            autoPending = false
            writeChar = null
            closeGattSafely(stale, disconnectFirst = true)
            FrameLog.note("Dropped stale unconnected GATT before redial")
        }
        connectWatchdog?.cancel()
        connectWatchdog = null
        cancelAutoWatchdog()
        val attempt = reconnectAttempts
        reconnectAttempts++
        val delayMs = ReconnectPolicy.directDelayMs(attempt)
        if (delayMs == null) {
            // AUTO: hand the search to the controller. Release the wake lock
            // (the controller scan runs screen-off without it) and keep the
            // foreground service + notification alive so the process - and
            // its GATT client registration - stay put while waiting.
            releaseWakeLock()
            FrameLog.note("RECONNECT mode=auto attempt=$reconnectAttempts (waiting for cluster)")
            ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
                error = "Waiting for cluster - out of range or bike off")
            updateNotification()
            attemptConnect(address, auto = true)
            return
        }
        // DIRECT retries: keep the CPU awake across the short delay. Without
        // this, a screen-off Doze freeze pauses the coroutine delay and the
        // bike is only redialled after the user opens the app again.
        acquireWakeLock()
        FrameLog.note("RECONNECT mode=direct in ${delayMs / 1000}s (attempt $reconnectAttempts)")
        reconnectJob = scope.launch {
            delay(delayMs)
            reconnectJob = null
            if (manualDisconnect || !ClusterRepository.drivingMode.value || gatt != null) {
                releaseWakeLock()
                return@launch
            }
            if (adapter?.isEnabled != true) {
                releaseWakeLock()
                return@launch
            }
            attemptConnect(address)
        }
    }

    /** Honest wording: status 147 is a failed attempt, not a lost connection. */
    private fun describeLinkError(status: Int, wasEstablished: Boolean): String? = when {
        status == 0 -> "Disconnected - searching"
        !wasEstablished && status == GATT_CONNECTION_TIMEOUT ->
            "Out of range - searching for cluster"
        status == GATT_CONN_TIMEOUT -> "Link lost - reconnecting"
        status == GATT_CONN_TERMINATE_PEER_USER -> "Cluster switched off - searching"
        status == 133 -> "Bluetooth stack busy (133) - reconnecting"
        else -> "Link lost (status $status) - reconnecting"
    }

    /**
     * The limit the alert actually uses: the road's own maxspeed when Auto
     * mode knows it, otherwise the rider's slider. The dash frame only carries
     * 0..80, so a faster road clamps to 80; slower residential limits stay
     * honest.
     */
    private fun effectiveSpeedLimit(): Int {
        val manual = ClusterRepository.highSpeedAlertSpeed.value
        if (!ClusterRepository.highSpeedAlertAuto.value) return manual
        // Google Maps' own speed-limit extra/text is the best source when the
        // rider is navigating. OSM maxspeed remains the no-navigation source.
        val google = ClusterRepository.navInstruction.value?.speedLimitKmh
            ?.takeIf { it in 20..80 }
        val road = ClusterRepository.roadSpeedLimitKmh.value.takeIf { it in 20..80 }
        return google ?: road ?: manual
    }

    /**
     * Look up the road limit once per ~110 m cell while Auto mode is on. The
     * network call runs off the frame path; a missing OSM tag keeps the
     * manual limit and a failed request is retried on a later fix.
     */
    private fun refreshRoadLimit(lat: Double, lng: Double) {
        if (!ClusterRepository.highSpeedAlertAuto.value) return
        val key = RoadSpeedLimit.cellKey(lat, lng)
        if (key == roadLimitKey) return
        val now = System.currentTimeMillis()
        // A failed Overpass lookup must be retried on a later fix, throttled
        // to 15 s so a dead endpoint cannot flood the network.
        if (key == failedRoadLimitKey && now - lastRoadLimitAttemptMs < 15_000L) return
        lastRoadLimitAttemptMs = now
        roadLimitKey = key
        failedRoadLimitKey = ""
        scope.launch {
            val limit = withContext(Dispatchers.IO) { RoadSpeedLimit.limitNear(lat, lng) }
            if (roadLimitKey != key) return@launch
            val effective = if (limit != null) {
                lastRoadLimitKmh = limit
                lastRoadLimitAtMs = System.currentTimeMillis()
                limit
            } else {
                // Hold the last known road limit briefly across a transient
                // lookup failure instead of silently falling back to manual.
                failedRoadLimitKey = key
                if (lastRoadLimitKmh > 0 &&
                    System.currentTimeMillis() - lastRoadLimitAtMs < 5 * 60_000L
                ) lastRoadLimitKmh else 0
            }
            ClusterRepository.roadSpeedLimitKmh.value = effective
            FrameLog.note("ROAD LIMIT ${effective} (raw=${limit ?: "unknown"}) at $key")
            rearmSpeedAlert()
            refreshClusterSettings()
        }
    }

    /**
     * Over-speed detection: one 3-4 s cluster burst when the rider crosses the
     * limit, then silence until 20 s have passed while still at or above it.
     * Below the limit the state re-arms (with a 2 s flicker debounce) so a
     * later crossing alerts once. The keepalive never stores the limit on the
     * dash, so no second cluster-native alert can toggle against navigation.
     */
    private fun checkSpeedAlert(t: Telemetry) {
        if (!t.connected || !ClusterRepository.highSpeedAlert.value) {
            if (speedAlertActive) clearSpeedAlert()
            return
        }
        val limit = effectiveSpeedLimit()
        val decision = com.jupiterconnect.session.SpeedAlertPolicy.evaluate(
            active = speedAlertActive,
            speedKmh = t.speedKmh,
            limitKmh = limit,
            nowMs = System.currentTimeMillis(),
            lastAlertMs = lastSpeedAlertMs,
        )
        speedAlertActive = decision.active
        lastSpeedAlertMs = decision.lastAlertMs
        if (decision.fire) fireSpeedAlert(t.speedKmh, limit)
    }

    /** Optional haptic feedback; a missing permission must never crash BLE work. */
    private fun buzz(durationMs: Int) {
        runCatching {
            val vibrator = getSystemService(android.os.Vibrator::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(
                    durationMs.toLong(), android.os.VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs.toLong())
            }
        }.onFailure { FrameLog.note("VIBRATE skipped: ${it.message?.take(60) ?: "error"}") }
    }

    /**
     * Fire the genuine TVS Connect over-speed alert: `5B 4C` "HIGH SPEED ALERT".
     * The app owns the 3-4 s burst and its 20 s repeat so navigation resumes
     * cleanly between alerts. No 0x4C/0x53 message card is written here.
     */
    private fun fireSpeedAlert(speed: Int, limit: Int) {
        speedAlertJob?.cancel()
        val frame = ClusterControlFrames.buildHighSpeedAlertFrame()
        speedAlertJob = scope.launch {
            // The dash renders the alert card only while the navigation bridge
            // is not re-asserting the nav screen, so the alert owns the dash for
            // a short burst and the bridge resumes immediately afterwards.
            speedAlertBurst = true
            navRowDirty = true
            val me = coroutineContext[Job]
            try {
                // Leave nav-assist/bottom ETA mode before the full-screen alert.
                // The bridge suppresses 0x4E/0x4F while speedAlertBurst is set,
                // then re-asserts the current maneuver after cleanup.
                write(buildNavOffFrame())
                repeat(5) {
                    write(frame)
                    delay(700L)
                }
            } finally {
                speedAlertBurst = false
                if (speedAlertJob === me) speedAlertJob = null
                // Release the latched alert row so navigation renders again.
                // Runs even when the burst is cancelled (limit changed/off).
                withContext(NonCancellable) { write(buildNavText("")) }
            }
        }
        FrameLog.note("SPEED ALERT $speed >= $limit -> cluster HIGH SPEED ALERT frame")
        FeatureVerification.log("Speed alert", Status.APPLIED,
            "$speed >= $limit km/h", "5B 4C HIGH SPEED ALERT")
    }

    /** Clear the active alert state and the phone notification. */
    fun clearSpeedAlert() {
        speedAlertActive = false
        lastSpeedAlertMs = 0L
        speedAlertJob?.cancel()
        speedAlertJob = null
        // The row may still hold the alert text - let the bridge release it.
        navRowDirty = true
        runCatching {
            getSystemService(NotificationManager::class.java)?.cancel(NOTIF_SPEED_ALERT)
        }
    }

    /** Re-evaluate immediately after the rider changes the threshold. */
    fun rearmSpeedAlert() {
        speedAlertActive = false
        checkSpeedAlert(ClusterRepository.telemetry.value)
    }

    /** Settings "Test" button: fire the alert without waiting for a crossing. */
    fun testSpeedAlert() {
        val limit = effectiveSpeedLimit()
        speedAlertActive = true
        lastSpeedAlertMs = System.currentTimeMillis()
        fireSpeedAlert(limit + 1, limit)
    }

    /**
     * Adopt [location] as the live fix when it is usable AND not older than
     * the fix already held. The monotonic guard matters: providers replay
     * cached fixes on registration, and without it a minutes-old cache
     * landing after a fresh GPS fix rewound the rider to the ride start
     * (weather then showed the starting neighbourhood all journey).
     * A small future-skew allowance covers GPS-vs-wall-clock differences.
     * Returns true when adopted.
     */
    private fun adoptLiveFix(location: Location): Boolean {
        if (location.time <= 0L || location.time < liveFixTimeMs) return false
        val age = System.currentTimeMillis() - location.time
        if (age !in -60_000L..300_000L) return false
        // 1 km cap matches WeatherLocationPicker: urban-canyon fixes at
        // 500-1000 m accuracy are still far better than ride-start stale.
        if (location.accuracy > 1000f) return false
        val prev = liveLatLng
        liveLatLng = location.latitude to location.longitude
        liveFixAtMs = System.currentTimeMillis()
        liveFixTimeMs = location.time
        if (location.hasAccuracy()) gpsAccuracyM = location.accuracy
        refreshRoadLimit(location.latitude, location.longitude)
        updateBearing(prev, location.latitude, location.longitude,
            if (location.hasBearing()) location.bearing else -1f,
            if (location.hasSpeed()) location.speed else -1f)
        return true
    }

    /**
     * Heading for signal side selection. A provider bearing at walking
     * pace or below is noise, so the movement vector between fixes wins
     * there; at riding speed the provider bearing is the fresher truth.
     */
    private fun updateBearing(
        prev: Pair<Double, Double>?, lat: Double, lng: Double,
        providerBearingDeg: Float, speedMps: Float,
    ) {
        val movedBearing = if (prev != null &&
            distanceM(prev.first, prev.second, lat, lng) > 15.0
        ) movementBearingDeg(prev.first, prev.second, lat, lng) else -1.0
        when {
            providerBearingDeg >= 0f && speedMps >= 1.5f ->
                lastBearingDeg = providerBearingDeg
            movedBearing >= 0.0 -> lastBearingDeg = movedBearing.toFloat()
            providerBearingDeg >= 0f && lastBearingDeg == 0f ->
                lastBearingDeg = providerBearingDeg
        }
    }

    private fun movementBearingDeg(lat1: Double, lng1: Double,
        lat2: Double, lng2: Double): Double {
        val dLng = Math.toRadians(lng2 - lng1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val y = kotlin.math.sin(dLng) * kotlin.math.cos(rLat2)
        val x = kotlin.math.cos(rLat1) * kotlin.math.sin(rLat2) -
            kotlin.math.sin(rLat1) * kotlin.math.cos(rLat2) * kotlin.math.cos(dLng)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }

    /** GPS speed for the Kalman fusion with the cluster speedometer. */
    @SuppressLint("MissingPermission")
    private fun startGpsSpeed() {
        if (gpsListener != null) return
        val allowed =
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        SignalRepository.init(this)
        val manager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                gpsSpeedMps = if (location.hasSpeed()) location.speed else -1f
                if (location.hasAccuracy()) gpsAccuracyM = location.accuracy
                adoptLiveFix(location)
                learnSignalStop(location)
            }
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        gpsListener = listener
        val thread = HandlerThread("JupiterGps").also { it.start() }
        gpsThread = thread
        listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        ).forEach { p ->
            runCatching<Unit> {
                manager.requestLocationUpdates(p, 2_000L, 0f, listener, thread.looper)
            }.onFailure { FrameLog.note("GPS updates unavailable for $p: ${it.message}") }
        }
        // Seed from provider caches so weather/place have a point immediately,
        // before the stream's first live fix lands.
        refreshLiveLocationNow()
    }

    private fun stopGpsSpeed() {
        val manager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        gpsListener?.let { runCatching { manager.removeUpdates(it) } }
        gpsListener = null
        gpsThread?.let { runCatching { it.quitSafely() } }
        gpsThread = null
        gpsSpeedMps = -1f
        gpsAccuracyM = -1f
        signalStopTracker.reset()
        lastSignalFix = null
    }

    /**
     * Feed one GPS fix to signal learning. Speed falls back to the distance
     * between fixes when the provider omits it; bearing keeps the last known
     * value while stopped. Stop events are persisted by the repository.
     */
    private fun learnSignalStop(location: Location) {
        val at = if (location.time > 0) location.time else System.currentTimeMillis()
        val prev = lastSignalFix
        val speed = when {
            location.hasSpeed() -> location.speed
            prev != null && at > prev.atMs ->
                (com.jupiterconnect.session.distanceM(
                    prev.lat, prev.lng, location.latitude, location.longitude) /
                    ((at - prev.atMs) / 1000.0)).toFloat()
            else -> return
        }
        // Provider bearing only counts at riding speed; below that the
        // movement bearing from adoptLiveFix is the trustworthy heading.
        if (location.hasBearing() && speed >= 1.5f) lastBearingDeg = location.bearing
        val fix = SignalFix(location.latitude, location.longitude, speed,
            lastBearingDeg, at)
        lastSignalFix = fix
        if (SignalRepository.manualRecordingActive || !SignalRepository.autoLearning.value) {
            // Manual recording in progress (or auto learning off): keep
            // resetting the tracker so no stop spanning it is emitted either.
            signalStopTracker.reset()
            return
        }
        signalStopTracker.feed(fix)?.let { stop ->
            val navTurn = com.jupiterconnect.nav.SignalMovementPolicy.classify(
                ClusterRepository.navInstruction.value?.title,
                ClusterRepository.navInstruction.value?.pictogram,
            )
            val movement = when (navTurn) {
                com.jupiterconnect.nav.SignalTurnKind.LEFT,
                com.jupiterconnect.nav.SignalTurnKind.SLIGHT_LEFT -> Movement.LEFT
                com.jupiterconnect.nav.SignalTurnKind.RIGHT,
                com.jupiterconnect.nav.SignalTurnKind.SLIGHT_RIGHT -> Movement.RIGHT
                com.jupiterconnect.nav.SignalTurnKind.STRAIGHT,
                com.jupiterconnect.nav.SignalTurnKind.FREE_LEFT -> Movement.STRAIGHT
                else -> Movement.UNKNOWN
            }
            SignalRepository.recordStop(stop, movement)
            FrameLog.note("SIGNAL stop ${stop.waitMs / 1000}s ${stop.side} $movement at " +
                "%.4f,%.4f".format(stop.lat, stop.lng))
        }
    }

    /** Live battery/temperature checks. Trends, not diagnoses. */
    private fun checkAnomalies(t: Telemetry) {
        if (t.rpm < RUNNING_RPM && t.speedKmh < 1) return
        if (t.batteryVoltage > 0) {
            batteryHistory.addLast(t.batteryVoltage)
            while (batteryHistory.size > 30) batteryHistory.removeFirst()
        }
        val notes = mutableListOf<String>()
        val v = t.batteryVoltage
        // Revving but still sagging: the charging system is not keeping up.
        if (v > 0 && v < 12.9 && t.rpm >= 2500) {
            notes += "Charging low: %.1f V while running".format(v)
        } else if (v > 0 && v < 12.2) {
            notes += "Battery low: %.1f V".format(v)
        }
        if (batteryHistory.size >= 10 && v > 0) {
            val avg = batteryHistory.average()
            if (v < avg - 0.4) notes += "Battery dropping: %.1f V vs %.1f V trend".format(v, avg)
        }
        if (t.engineTempC > 0 && t.intakeTempC > 0 && t.speedKmh > 10) {
            val delta = t.engineTempC - t.intakeTempC
            if (delta >= 40) notes += "Engine hot vs ambient: ╬ö$delta┬░C"
        }
        val key = notes.joinToString("|")
        if (key != lastAnomalyKey) {
            lastAnomalyKey = key
            ClusterRepository.anomalyNotes.value = notes.joinToString("\n")
        }
    }

    /** Fan out one decoded frame to rides, voice, speed graph and warm-up. */
    private fun onTelemetryFrame(t: Telemetry, primary: Boolean, raw: ByteArray) {
        val ignitionTurnedOn = t.ignitionOn && !lastIgnitionOn
        if (ignitionTurnedOn) {
            // Ignition came back within the 10 s grace window: keep the same
            // ride instead of splitting it into two.
            if (pendingRideEndJob?.isActive == true) {
                pendingRideEndJob?.cancel()
                pendingRideEndJob = null
                FrameLog.note(
                    "RIDE ignition back after ${System.currentTimeMillis() - ignitionOffSinceMs} ms " +
                        "- continuing same ride")
                ignitionOffSinceMs = 0L
            }
            // A greeting written at GATT connect is often ignored because the
            // dash is still asleep. Resend it when the ignition wakes up.
            FrameLog.note("IGNITION ON - resending rider greeting")
            scope.launch { writeRiderGreeting() }
            refreshParkedLocationOnIgnitionOn()
            // Saved brightness/ride-mode are NOT re-written here. The
            // vehicle-control frame carries the illumination nibble, and
            // writing it on every link/ignition reset the dash theme the
            // rider picked. The cluster keeps its own theme and brightness;
            // only an explicit slider/chip change in the app writes them.
            // Ignition-off can end a ride without ending BLE. Start a fresh
            // journey instead of leaving RideStore inactive for the next ride.
            if (RideStore.activeRideStartMs() == 0L) RideStore.onConnected()
            com.jupiterconnect.travel.TravelSync.startRecording()
            captureRideStartPlaceIfNeeded()
        }
        lastIgnitionOn = t.ignitionOn
        // Eco Saver Fuel Mode log: the cluster reports Eco/Power in telemetry,
        // so accumulate time and distance spent in Eco rather than inventing a
        // BLE frame. Each interval is charged only when the engine is running.
        val ecoNow = t.ignitionOn && !t.powerMode
        val nowMs = System.currentTimeMillis()
        if (ecoNow && lastEcoFrameAtMs > 0L) {
            val seconds = (nowMs - lastEcoFrameAtMs).coerceIn(0L, 5_000L) / 1000.0
            val distanceKm = t.speedKmh.toDouble() * seconds / 3600.0
            EcoSaverStore.record(seconds, distanceKm, t.averageFuelEconomy.toDouble())
        }
        if (ecoNow != wasEcoMode) {
            FrameLog.note(
                "ECO SAVER mode ${if (ecoNow) "entered" else "left"} " +
                    "at ${t.odometerKm} km")
            wasEcoMode = ecoNow
        }
        lastEcoFrameAtMs = if (t.ignitionOn) nowMs else 0L
        // Per-trip cluster values: trip distance (0x10) + selected trip's
        // average economy (0x19) belong to whichever trip the dash is
        // currently showing - the one last selected from the app.
        if (t.connected && t.ignitionOn) {
            RideStore.captureTrip(
                ClusterRepository.selectedTrip.value,
                t.tripMeterKm, t.averageFuelEconomy)
        }
        if ((raw[1].toInt() and 0xFF) == InboundId.ECONOMY &&
            t.averageFuelEconomy != lastLoggedEconomy
        ) {
            lastLoggedEconomy = t.averageFuelEconomy
            FrameLog.note(
                "ECONOMY 0x19 avg=${raw[8].toInt() and 0xFF} " +
                    "kept=${t.averageFuelEconomy} inst=${t.instantEconomy} " +
                    "tripMileage=${t.tripMileageKmpl}")
        }
        if ((raw[1].toInt() and 0xFF) == 0x10) {
            voiceBridge.onSwitchAction(raw[12].toInt() and 0x3F)
        }
        if ((raw[1].toInt() and 0xFF) == InboundId.SERVICE) {
            val previous = ClusterRepository.serviceReminderCode.value
            ClusterRepository.serviceReminderCode.value = t.serviceReminderCode
            if (t.serviceReminderCode != previous) {
                FeatureVerification.log(
                    "Service reminder RX", Status.WORKING,
                    if (t.serviceReminderCode == 0) "cleared by cluster"
                    else "cluster reports code ${t.serviceReminderCode}")
            }
        }
        checkSpeedAlert(t)
        // Speed fusion was removed: the cluster's own speed is authoritative,
        // and the GPS-derived estimate never updated reliably on the bike.
        RideStore.onFrame(t, primary, effectiveSpeedLimit())
        // Back up a new odometer reading as soon as it arrives instead of
        // waiting for the next five-minute sync pass (or an app open).
        if (t.odometerKm > 0 && t.odometerKm != lastSeenOdoKm) {
            lastSeenOdoKm = t.odometerKm
            scheduleOdometerBackup()
        }
        // Only a 0x10 frame carries a fresh ignition bit, and only a real
        // on -> off edge ends the ride. Right after connect the merged
        // snapshot can still say "off" for one frame; that used to finalise
        // the resumed ride and show its TRIP ECO card at ignition-on.
        val ignitionOffEdge = primary && lastPrimaryIgnitionOn && !t.ignitionOn
        if (primary && t.ignitionOn) lastPrimaryIgnitionOn = true
        // Capture the eco flash before the ride is finalised/discarded
        // below clears the live accumulators it is computed from.
        val ecoFlash = if (ignitionOffEdge && RideStore.activeRideStartMs() != 0L) {
            RideStore.ecoFlashText()
        } else null
        if (ignitionOffEdge && RideStore.activeRideStartMs() != 0L) {
            // Short (< = 10 s) ignition-off blips are one ride. Defer the
            // final snapshot so an ignition-on inside the grace window cancels
            // it; a longer outage finalises the journey without waiting for a
            // separate BLE disconnect.
            ignitionOffSinceMs = nowMs
            pendingRideEndJob?.cancel()
            pendingRideEndJob = scope.launch {
                delay(RIDE_END_GRACE_MS)
                finalizeRideOnIgnitionOff(ecoFlash)
                pendingRideEndJob = null
            }
        }
        voiceBridge.onFrame(t)
        ClusterRepository.recordSpeed(t.speedKmh)
        ClusterRepository.recordParkingSpeed(t.speedKmh)
        checkAnomalies(t)
        checkFaultCards(t)
        val state = coldStartTracker.update(t)
        ClusterRepository.warmup.value = state
        RideStore.warmupLastRunMs = coldStartTracker.getLastRunMs()
        if (state.cold && state.phase == WarmupPhase.READY && state.hasEngineData) {
            ColdStartStore.markLatestReady()
        }
        // First completion today: persist locally and push app-state to the
        // cloud right away, so an app update/restart today cannot restart
        // the cold-start sequence (the tracker also suppresses it in-memory).
        if (state.completedDay.isNotBlank() &&
            state.completedDay != RideStore.warmupCompletedDay
        ) {
            RideStore.warmupCompletedDay = state.completedDay
            FrameLog.note("WARMUP completed ${state.completedDay} - backing up to cloud")
            scheduleAppStateBackup()
        } else if (state.completedDay.isBlank() && state.hasEngineData &&
            state.message != "Engine off" &&
            RideStore.warmupCompletedDay == istDay()
        ) {
            // The tracker invalidated today's completion (engine cooled
            // below target again, or an earlier READY came from a stale/
            // spiked hot frame). Clear the persisted day too, or the next
            // restart re-reads it and the false 100% comes back.
            RideStore.warmupCompletedDay = ""
            FrameLog.note("WARMUP completion invalidated - cleared persisted day")
        }
        // Fire as soon as the Home card shows a completed warm-up. Waiting for
        // a STARTING->READY edge lost the notice when the app connected after
        // the warm-up had already finished, or when a call owned the row at
        // that exact moment. notifyWarmupReady() is self-guarding (once per IST
        // day) and keeps retrying until the dash is actually free.
        // Zero-temperature frames have hasEngineData=false and are ignored, so
        // they cannot burn the daily guard.
        // Double-guarded: the phase itself now only turns READY at the target,
        // but check the live temperature too so a "READY TO GO" dash notice can
        // never be sent while the engine is still below temperature.
        if (state.phase == WarmupPhase.READY && state.hasEngineData &&
            state.targetC > 0 && state.engineTempC >= state.targetC &&
            state.message != "Engine off"
        ) {
            notifyWarmupReady()
        }
    }

    /**
     * Finalise a ride after ignition has stayed off for [RIDE_END_GRACE_MS].
     * Remember Range/Avg Economy from the last riding moment first: the
     * ignition-off frame itself carries economy 0.
     */
    private fun captureRideStartPlaceIfNeeded() {
        val rideStart = RideStore.activeRideStartMs()
        if (rideStart != 0L && RideStore.needsStartPlace()) {
            com.jupiterconnect.travel.RidePlaceRecorder.captureStart(applicationContext, rideStart)
        }
    }

    private suspend fun finalizeRideOnIgnitionOff(ecoFlash: String?) {
        val rideStart = RideStore.activeRideStartMs()
        if (rideStart == 0L) return
        FrameLog.note("RIDE ignition off > ${RIDE_END_GRACE_MS / 1000}s - ending ride")
        val t = ClusterRepository.telemetry.value
        RideStore.rememberLastConnected(t.copy(frameCount = maxOf(t.frameCount, 1L)))
        RideStore.onDisconnected()
        RideStore.discardResumableRide()
        com.jupiterconnect.travel.TravelSync.stopRecording()
        scope.launch { uploadPendingRides() }
        com.jupiterconnect.travel.RidePlaceRecorder.captureEndAsync(applicationContext, rideStart) {
            scope.launch { uploadPendingRides() }
        }
        if (ecoFlash != null && phoneEventJob?.isActive != true &&
            signalCardJob?.isActive != true && !speedAlertBurst
        ) {
            sendPhoneEvent(
                isCall = false, text = ecoFlash, holdMs = 6_000L,
                senderName = "TRIP ECO",
            )
        }
        scheduleOdometerBackup()
        ignitionOffSinceMs = 0L
    }

    /** True while the Home card shows a finished, engine-on warm-up. */
    private fun warmupReadyNow(): Boolean {
        val s = ClusterRepository.warmup.value
        return s.phase == WarmupPhase.READY && s.hasEngineData &&
            s.targetC > 0 && s.engineTempC >= s.targetC && s.message != "Engine off"
    }

    private fun warmupNoticePrefs() =
        getSharedPreferences("jupiter_warmup_notice", MODE_PRIVATE)

    private fun istDay(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        return fmt.format(java.util.Date())
    }

    /**
     * One notice per IST calendar day. Mark it pending as soon as the warm-up
     * card reaches 100%; a busy text row or a momentary BLE drop must not lose
     * it forever. [scheduleWarmupNotice] retries until the dash is free.
     */
    private fun notifyWarmupReady() {
        if (warmupNoticePrefs().getString("last_day", null) == istDay()) return
        // Stay pending until the dash shows it. Log/schedule once per job:
        // while the notice job is active this is called on every frame.
        // If a temperature dip stopped the job before it wrote, re-arm here.
        val alreadyArmed = warmupReadyPending && warmupNoticeJob?.isActive == true
        warmupReadyPending = true
        if (alreadyArmed) return
        val s = ClusterRepository.warmup.value
        FrameLog.note(
            "WARMUP ready target=${s.targetC}C start=${s.startTemp}C " +
                "ambient=${s.ambientC}C slope=${String.format("%.2f", s.slopeCPerMin)}",
        )
        scheduleWarmupNotice()
    }

    private fun scheduleWarmupNotice() {
        if (warmupNoticeJob?.isActive == true) return
        warmupNoticeJob = scope.launch {
            try {
                // Give up after six hours rather than spin forever if the rider
                // never starts the engine again. A disconnect cancels this job
                // but keeps the notice pending, so reconnecting resumes it.
                val deadline = System.currentTimeMillis() + 6 * 60 * 60_000L
                while (isActive && warmupReadyPending && System.currentTimeMillis() < deadline &&
                    warmupNoticePrefs().getString("last_day", null) != istDay() &&
                    warmupReadyNow()
                ) {
                    // A call holds the row until its notification is removed and
                    // a message holds it for 12 s - neither may be overwritten.
                    if (!connectionEstablished || phoneEventJob?.isActive == true ||
                        signalCardShown ||
                        warmupNoticeJob?.isActive != true || speedAlertJob?.isActive == true
                    ) {
                        delay(2_000L)
                        continue
                    }
                    val until = System.currentTimeMillis() + 10_000L
                    var written = false
                    try {
                        // Same pattern the message/signal cards use: open the
                        // 0x53 card ONCE (the genuine TVS message ID), then
                        // repeat only the 0x4C body. Repeating 0x53 re-opens
                        // the card and flickers its icon cell every tick. The
                        // 0x4F direction row is untouched.
                        repeat(3) {
                            write(buildMessageFrame("READY TO GO"))
                            delay(120L)
                        }
                        while (isActive && System.currentTimeMillis() < until &&
                            connectionEstablished && phoneEventJob?.isActive != true &&
                            !signalCardShown && warmupReadyNow()
                        ) {
                            write(buildMessageRow("READY TO GO"))
                            if (!written) {
                                written = true
                                // Burn the daily guard only after a frame reached
                                // the bike. A call arriving first leaves it free.
                                warmupNoticePrefs().edit().putString("last_day", istDay()).apply()
                                buzz(120)
                            }
                            delay(500L)
                        }
                    } finally {
                        // A disconnect cancels this job. Clear the text row even
                        // then, or "READY TO GO" stays on the dash forever - but
                        // never blank a newer call/message card.
                        withContext(NonCancellable) {
                            if (connectionEstablished && phoneEventJob?.isActive != true &&
                                !signalCardShown) {
                                // Blank only the 0x4C body (twice, message-card
                                // style): an empty 0x53 frame reopens a blank
                                // envelope card on the dash.
                                runCatching {
                                    write(buildMessageRow(""))
                                    delay(150L)
                                    write(buildMessageRow(""))
                                }
                            }
                        }
                    }
                    warmupReadyPending = false
                    return@launch
                }
            } finally {
                warmupNoticeJob = null
            }
        }
    }

    /**
     * Capture the parking spot the instant the link drops. The best fix already
     * held is stored immediately (so a drop always leaves a spot), then a live
     * fix is hunted for up to 30 s and replaces it only if better. The saved
     * time is the disconnect time, not the GPS fix time, so "Saved" stays
     * accurate. [connectionEstablished] keeps the spot frozen until the next
     * real connect/disconnect cycle.
     *
     * Candidates are the live fix this service records every 2 s while linked
     * (snapshotted by callers BEFORE stopGpsSpeed clears its accuracy) plus
     * each provider's last-known fix. The previous picker took simply the
     * newest last-known by timestamp with no age/accuracy sanity, so a stale
     * cache from another place was saved as "parked here now" and the spot
     * appeared to never update.
     */
    @SuppressLint("MissingPermission")
    private fun saveParkedLocation(
        force: Boolean = false,
        preserveAtMs: Long = 0L,
        reportStatus: Boolean = false,
        consumeCycle: Boolean = true,
    ) {
        if (!force && !connectionEstablished) return
        // A manual Find-tab refresh must not clear the active BLE cycle; doing
        // so used to make the next real disconnect skip parking/ride teardown.
        if (consumeCycle) connectionEstablished = false
        val epoch = ++parkingEpoch
        fun report(msg: String) {
            FrameLog.note("PARKED $msg")
            if (reportStatus) ClusterRepository.parkedStatus.value = msg
        }
        if (!hasLocationPermission()) {
            report("no location permission")
            return
        }
        val manager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val now = System.currentTimeMillis()
        // Refresh keeps the original parking time: only the coordinates may be
        // corrected, never the moment the scooter was parked.
        val savedAt = if (preserveAtMs > 0) preserveAtMs else now

        data class Cand(val lat: Double, val lng: Double, val acc: Float,
                        val time: Long, val live: Boolean)
        // PASSIVE_PROVIDER aggregates fixes other apps (Maps, etc.) already took
        // and is often far fresher than GPS/NETWORK's own last-known values.
        val knownProviders = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )
        val cands = mutableListOf<Cand>()
        val liveFix = liveLatLng
        if (liveFix != null && liveFixTimeMs > 0L) {
            cands += Cand(liveFix.first, liveFix.second,
                if (gpsAccuracyM > 0f) gpsAccuracyM else 0f, liveFixTimeMs, live = true)
        }
        for (p in knownProviders) {
            val l = runCatching { manager.getLastKnownLocation(p) }.getOrNull() ?: continue
            cands += Cand(l.latitude, l.longitude, l.accuracy, l.time, live = false)
        }
        val usable = cands.filter {
            (it.lat != 0.0 || it.lng != 0.0) && (it.acc <= 0f || it.acc <= 500f)
        }
        // Prefer fixes taken in the last 15 minutes; among those the newest
        // wins, with accuracy breaking ties within 15 s (all are the same
        // stopped scooter, so a sharper fix beats a marginally newer blurry one).
        val freshPool = usable.filter { now - it.time in 0L..(15 * 60_000L) }
        val pool = if (freshPool.isNotEmpty()) freshPool else usable
        val chosen: Cand? = if (pool.isEmpty()) null else {
            val newest = pool.maxOf { it.time }
            pool.filter { newest - it.time <= 15_000L }
                .minByOrNull { if (it.acc > 0f) it.acc else Float.MAX_VALUE }
                ?: pool.maxByOrNull { it.time }
        }
        fun storeCand(c: Cand, fresh: Boolean) {
            ParkingRepository.save(c.lat, c.lng, c.acc, savedAt,
                approximate = !fresh || c.acc > 50f)
            // Back the spot up to the cloud NOW, not at the next 5-minute
            // pass: parking is often followed by the app being frozen or
            // killed, and the spot must survive an update/reinstall too.
            scheduleAppStateBackup()
            report("${if (fresh) "fresh fix" else "cached fix"} " +
                "${"%.5f,%.5f".format(c.lat, c.lng)} acc=${c.acc.toInt()}m" +
                if (c.live) " (recorded while linked)" else "")
        }
        // Never wait for a fresh fix before the Find tab has a spot.
        if (chosen != null) {
            val fresh = pool === freshPool && now - chosen.time < 60_000L
            storeCand(chosen, fresh)
        }
        if (force) {
            // On disconnect, actively ask the fused provider for the CURRENT
            // location (Maps' own fix, works screen-off). A fresher or sharper
            // fix replaces the cached spot while keeping the original park time.
            scope.launch {
                val fused = runCatching { fusedCurrentLocation() }.getOrNull() ?: return@launch
                if (fused.time < savedAt - 10_000L) return@launch
                val prev = RideStore.parkedLocation.value
                val better = prev == null || fused.time > savedAt ||
                    (fused.hasAccuracy() && fused.accuracy > 0f &&
                        (prev.accuracyM <= 0f || fused.accuracy < prev.accuracyM) &&
                        distanceM(prev.lat, prev.lng, fused.latitude, fused.longitude) <= 100.0)
                if (!better) return@launch
                ParkingRepository.save(
                    fused.latitude, fused.longitude,
                    if (fused.hasAccuracy()) fused.accuracy else 0f,
                    if (prev != null && prev.atMs > 0L &&
                        distanceM(prev.lat, prev.lng, fused.latitude, fused.longitude) <= 100.0
                    ) prev.atMs else savedAt,
                    approximate = !fused.hasAccuracy() || fused.accuracy > 50f,
                )
                scheduleAppStateBackup()
                report("fused current fix ${"%.5f,%.5f".format(fused.latitude, fused.longitude)} " +
                    "acc=${if (fused.hasAccuracy()) fused.accuracy.toInt() else 0}m")
            }
        }

        val activeProviders = knownProviders.filter {
            runCatching { manager.isProviderEnabled(it) }.getOrDefault(false)
        }
        if (activeProviders.isEmpty()) {
            if (chosen == null) report("no location fix available")
            else report("no location provider enabled - kept cached fix")
            return
        }

        // Hunt for a better live fix. A cold GPS fix with the screen off can
        // take far longer than the old 5 s, so the window is 30 s and a
        // dedicated wake lock keeps Doze from starving it. The best fix seen
        // (by accuracy) wins — the first delivered fix used to overwrite a
        // good fallback even when it was a kilometre-wide network fix.
        acquireParkingWakeLock()
        var finished = false
        var bestSeen: Location? = null
        lateinit var timeout: Runnable
        lateinit var listenerRef: LocationListener
        fun stopUpdates() {
            activeProviders.forEach { p -> runCatching { manager.removeUpdates(listenerRef) } }
        }
        fun finish() {
            if (finished) return
            finished = true
            main.removeCallbacks(timeout)
            stopUpdates()
            releaseParkingWakeLock()
            val b = bestSeen ?: return
            val beats = chosen == null || b.time > chosen.time ||
                (b.accuracy > 0f && (chosen.acc <= 0f || b.accuracy < chosen.acc))
            if (epoch == parkingEpoch && beats) {
                storeCand(
                    Cand(b.latitude, b.longitude, b.accuracy, b.time, live = false),
                    fresh = System.currentTimeMillis() - b.time < 60_000L)
            }
        }
        listenerRef = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (finished) return
                if (epoch != parkingEpoch) { finish(); return }
                // LocationManager can replay a cached fix immediately. Never
                // let a replay at or before the stored fix replace it.
                if (chosen != null && location.time <= chosen.time) return
                val cur = bestSeen
                val accOf = { l: Location ->
                    if (l.hasAccuracy() && l.accuracy > 0f) l.accuracy else Float.MAX_VALUE
                }
                val better = cur == null || accOf(location) < accOf(cur) ||
                    (accOf(location) == accOf(cur) && location.time > cur.time)
                if (better) bestSeen = location
                // Sharp enough: stop the hunt now instead of burning battery.
                if (location.hasAccuracy() && location.accuracy <= 25f &&
                    System.currentTimeMillis() - location.time < 60_000L
                ) finish()
            }
            override fun onStatusChanged(provider: String?, status: Int,
                                         extras: android.os.Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        timeout = Runnable {
            val hadCandidate = chosen != null || bestSeen != null
            finish()
            // Nothing stored and nothing better arrived: say so. When a
            // fallback was stored it simply stays.
            if (!hadCandidate && epoch == parkingEpoch) {
                report("no location fix available")
            }
        }
        // requestLocationUpdates is more reliable than requestSingleUpdate on
        // OEM stacks that silently drop one-shot requests.
        activeProviders.forEach { p ->
            runCatching<Unit> {
                manager.requestLocationUpdates(p, 1_000L, 0f, listenerRef, Looper.getMainLooper())
            }.onFailure { FrameLog.note("PARKED fix request denied for $p: ${it.message}") }
        }
        main.postDelayed(timeout, 30_000L)
    }

    private data class ParkFix(
        val lat: Double, val lng: Double, val acc: Float, val timeMs: Long,
    )

    /**
     * Re-check the parked spot when the ignition comes on. The disconnect-time
     * picker can only use provider caches, which on this OEM are sometimes
     * stale or point to another place; at ignition-on the phone is right next
     * to the scooter, so a fresh fused/GPS fix corrects the saved spot before
     * the rider leaves and later tries to find the bike.
     */
    @SuppressLint("MissingPermission")
    private fun refreshParkedLocationOnIgnitionOn() {
        if (!hasLocationPermission()) return
        scope.launch {
            val fused = fusedCurrentLocation()
            if (fused == null || fused.time < System.currentTimeMillis() - 120_000L) {
                huntFreshLocation(8_000L)
            }
            val now = System.currentTimeMillis()
            val candidates = mutableListOf<ParkFix>()
            if (fused != null && now - fused.time <= 120_000L) {
                candidates += ParkFix(fused.latitude, fused.longitude,
                    if (fused.hasAccuracy()) fused.accuracy else 0f, fused.time)
            }
            val live = liveLatLng
            if (live != null && liveFixTimeMs > 0L && now - liveFixTimeMs <= 120_000L) {
                candidates += ParkFix(live.first, live.second, gpsAccuracyM, liveFixTimeMs)
            }
            val fix = candidates.maxByOrNull { it.timeMs } ?: run {
                FrameLog.note("PARKED ignition-on: no fresh fix")
                return@launch
            }
            val prev = RideStore.parkedLocation.value
            val movedM = if (prev != null)
                distanceM(prev.lat, prev.lng, fix.lat, fix.lng) else Double.MAX_VALUE
            val sameSpot = movedM <= 100.0
            val atMs = if (sameSpot && prev != null && prev.atMs > 0L) prev.atMs else now
            ParkingRepository.save(fix.lat, fix.lng, fix.acc, atMs,
                approximate = fix.acc > 50f || now - fix.timeMs > 60_000L)
            scheduleAppStateBackup()
            FrameLog.note("PARKED ignition-on ${if (sameSpot) "corrected" else "new spot"} " +
                "${"%.5f,%.5f".format(fix.lat, fix.lng)} acc=${fix.acc.toInt()}m " +
                "moved=${movedM.toInt()}m")
        }
    }

    /** Find-tab button: re-capture the coordinates, keeping the parking time. */
    fun refreshParkedLocation() {
        val allowed =
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!allowed) {
            val msg = "Location permission needed to save the parking spot"
            ClusterRepository.parkedStatus.value = msg
            ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(error = msg)
            return
        }
        ClusterRepository.parkedStatus.value = "Getting a fresh fix..."
        val originalAt = RideStore.parkedLocation.value?.atMs ?: 0L
        saveParkedLocation(
            force = true,
            preserveAtMs = originalAt,
            reportStatus = true,
            consumeCycle = false,
        )
        ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(error = null)
    }

    /** Write a short text reply to the cluster's navigation text row (0x5B 0x4F). */
    fun sendTextRow(text: String) {
        scope.launch {
            // The cluster can drop a single write; repeat briefly so the reply
            // actually lands instead of only appearing inside the app.
            repeat(3) {
                write(buildNavText(text))
                delay(250L)
            }
        }
    }

    /**
     * Mirror a call or message to the cluster without touching the navigation
     * row. Jupiter's own branch in TVS Connect 8.14.3 sends a single 20-byte
     * 0x43 frame; the legacy 1/3/2 sequence is available via a debug flag.
     * Messages open the 0x53 card once with a header, then page the body on
     * the Jupiter 0x4C text row only (repeated 0x53 frames flicker the card's
     * icon cell - see the message branch below).
     */
    fun sendPhoneEvent(
        isCall: Boolean,
        text: String,
        holdMs: Long,
        untilDismissed: Boolean = false,
        senderName: String = "",
    ) {
        // DND hides cluster notification cards (its toggle promise): calls and
        // messages are neither sent to the dash nor queued behind the job.
        if (ClusterRepository.clusterDnd.value) {
            FrameLog.note("PHONE EVENT suppressed by DND: '$text'")
            return
        }
        // The dash latches this card's rows; the nav bridge must blank-release
        // the navigation row once the card is gone.
        navRowDirty = true
        // The warm-up notice yields to the active phone card via phoneEventJob
        // instead of being cancelled, so it resumes automatically afterwards.
        phoneEventJob?.cancel()
        phoneEventJob = scope.launch {
            val me = coroutineContext[Job]
            try {
                if (isCall) {
                    // Missed calls are read from the call log into 0x4A byte 10,
                    // not derived from caller cards. Keep the log entry for debugging.
                    FrameLog.note("CALL trigger '$text' - missedCalls=${currentMissedCalls()}")
                }
                val pages = if (isCall) listOf(text)
                    else com.jupiterconnect.nav.PhoneEventFormat.pages(text)
                val started = System.currentTimeMillis()
                // Keep every 17-byte page on screen long enough; no message content
                // is dropped just because a notification is long.
                val messageHoldMs = maxOf(holdMs, pages.size * 1_200L)
                // A call card waits for its notification to go away, but never
                // forever: WhatsApp keeps an ongoing-call notification alive for
                // the whole call, which used to hide navigation until it ended.
                val until = started + when {
                    isCall && untilDismissed -> CALL_CARD_MAX_MS
                    isCall -> holdMs
                    else -> messageHoldMs
                }
                if (isCall) {
                    // TVS Connect's Jupiter branch writes one 20-byte frame. The
                    // legacy 21-byte sub-ID sequence is kept behind a debug flag
                    // for A/B testing against the dash.
                    val packets = if (ClusterRepository.legacyCallerPackets.value) {
                        buildCallerPackets(text, contactName = text)
                    } else listOf(buildCallerFrame(text))
                    // An incoming call stays on the dash until its notification is
                    // removed (answered, rejected or missed), capped above.
                    // Do NOT mirror this onto 0x4F: the genuine 0x43 caller card
                    // owns the bottom caller area and the nav bridge owns the
                    // maneuver/roundabout text row.
                    while (isActive && System.currentTimeMillis() < until) {
                        packets.forEach { write(it) }
                        delay(500L)
                    }
                } else {
                    // Full message text rides 0x53 (the line this dash actually
                    // renders as a message card) AND 0x4C together. Sending only
                    // the sender header on 0x53 and paging the body on 0x4C
                    // showed just the sender name. Never send an empty 0x53:
                    // a blank name frame makes the cluster show its smiley
                    // glyph instead of the text-message icon; only 0x4C is
                    // blank-released between pages.
                    val header = com.jupiterconnect.nav.PhoneEventFormat
                        .message("", senderName).ifBlank { pages.firstOrNull().orEmpty() }
                    if (header.isNotBlank()) {
                        repeat(3) {
                            write(buildMessageFrame(header.take(17)))
                            delay(120L)
                        }
                    }
                    var lastPage = ""
                    while (isActive && System.currentTimeMillis() < until) {
                        val elapsed = System.currentTimeMillis() - started
                        val slot = (elapsed * pages.size / messageHoldMs).toInt().coerceIn(0, pages.lastIndex)
                        val page = pages[slot]
                        if (page != lastPage) {
                            write(buildMessageRow(""))
                            delay(120L)
                            write(buildMessageFrame(page))
                            write(buildMessageRow(page))
                            lastPage = page
                        } else {
                            // Keep the card alive without re-rendering its icon.
                            write(buildMessageRow(page))
                        }
                        delay(500L)
                    }
                }
                if (!isActive) return@launch
                if (isCall) {
                    navRowDirty = true
                    finishCallCard()
                } else {
                    // Clear ONLY the 0x4C row (twice, nav blank-release style).
                    // An empty 0x53 frame reopens a blank envelope card that
                    // then sits on the dash with nothing displayed in it.
                    write(buildMessageRow(""))
                    delay(150L)
                    write(buildMessageRow(""))
                }
            } finally {
                if (phoneEventJob === me) phoneEventJob = null
            }
        }
    }

    private fun navActiveNow(): Boolean = ClusterRepository.mirroring.value &&
        ClusterRepository.navInstruction.value != null

    /** Clear the caller card and keep the cluster's missed-call count current. */
    private suspend fun finishCallCard() {
        write(buildCallerFrame(""))
        repeat(3) { writeKeepalive(); delay(100L) }
    }

    private fun isOnlineNow(): Boolean = runCatching {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return@runCatching true
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    /**
     * The app is offline-first: BLE, rides and cached garage data keep working
     * with no connection. Network work is simply paused until the link returns.
     */
    private fun registerNetworkCallback() {
        online = isOnlineNow()
        val cm = runCatching { getSystemService(ConnectivityManager::class.java) }
            .getOrNull() ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (online) return
                online = true
                FrameLog.note("NETWORK ON - resuming cloud sync")
                requestGarageSync()
                startRideSync()
            }

            override fun onLost(network: Network) {
                online = isOnlineNow()
                if (!online) {
                    FrameLog.note("NETWORK OFF - using cached data")
                    CloudGarageStore.markOffline()
                }
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        }
    }

    /** One-off garage pull, used by the Sign in button so data appears at once. */
    fun requestGarageSync() {
        scope.launch {
            val token = SupabaseClient.currentToken() ?: return@launch
            CloudGarageStore.pull(token)
            restoreAccountStateFromCloud(token)
        }
    }

    /**
     * Adopt account state (greeting, daily cold-start, settings) from
     * `jc_app_state`. Returns true once the cloud document was read (even an
     * empty one), false when the download failed - callers retry then, and
     * event-driven uploads stay held so local defaults never overwrite the
     * cloud copy.
     */
    private suspend fun restoreAccountStateFromCloud(token: String): Boolean {
        val state = SupabaseClient.downloadAppState(token) ?: return false
        if (!prefsBundleRestored) {
            prefsBundleRestored = true
            val bundle = state.optJSONObject(com.jupiterconnect.sync.CloudPrefs.BUNDLE_KEY)
            if (bundle != null) {
                val keys = com.jupiterconnect.sync.CloudPrefs.restore(applicationContext, bundle)
                if (keys > 0) {
                    ClusterRepository.reloadSettings()
                    FrameLog.note("PREFS bundle restored: $keys keys")
                }
            }
        }
        val cloudName = state.optString("rider_name", "").trim()
        if (cloudName.isNotEmpty() && ClusterRepository.riderName.value.trim() == "Rider") {
            ClusterRepository.setRiderName(cloudName)
        }
        if (state.has("rider_name_on")) {
            ClusterRepository.setRiderNameEnabled(state.optBoolean("rider_name_on", true))
        }
        // READY TO GO is once per IST day. The marker used to live only in local
        // prefs, so every APK update made the day look new again. Restore both
        // the marker and the warm-up baseline before the next telemetry frame.
        if (state.has("warmup_last_run_ms")) {
            val ms = state.optLong("warmup_last_run_ms", 0L)
            // Never move the baseline backwards: adopting a stale cloud copy
            // would make today look cold again right after an update.
            if (ms > RideStore.warmupLastRunMs) {
                RideStore.warmupLastRunMs = ms
                coldStartTracker.setLastRunMs(ms)
            }
        }
        // Cold-start completion day travels too: after a reinstall/update on
        // the same day the tracker must not restart the sequence. Dates are
        // yyyy-MM-dd, so the newer one is simply the greater string.
        val completedDay = state.optString("warmup_completed_day", "")
        if (completedDay.isNotBlank() && completedDay > RideStore.warmupCompletedDay) {
            RideStore.warmupCompletedDay = completedDay
            coldStartTracker.setCompletedDay(completedDay)
        }
        ColdStartStore.adoptCloud(
            state.optJSONArray("cold_start_events"),
            state.optInt("cold_start_count", 0),
        )
        val day = state.optString("warmup_notice_day", "")
        if (day.isNotBlank()) {
            warmupNoticePrefs().edit().putString("last_day", day).apply()
        }
        // Parked spot: uploaded with every state sync but previously never
        // read back, so an update/reinstall silently lost it - and the next
        // upload then erased it from the cloud too. Newer parked wins.
        val parkedAt = state.optLong("parked_at_ms", 0L)
        if (parkedAt > 0L && state.has("parked_lat") && state.has("parked_lng")) {
            val localAt = RideStore.parkedLocation.value?.atMs ?: 0L
            if (parkedAt > localAt) {
                ParkingRepository.save(
                    lat = state.optDouble("parked_lat", 0.0),
                    lng = state.optDouble("parked_lng", 0.0),
                    accuracyM = state.optDouble("parked_accuracy_m", 0.0).toFloat(),
                    atMs = parkedAt,
                    approximate = state.optBoolean("parked_approximate", false),
                )
                FrameLog.note("PARKED restored from cloud")
            }
        }
        val cloudParkingExtrasAt = state.optLong("parking_extras_updated_at", 0L)
        val localParkingExtrasAt = ParkingRepository.spot.value?.extrasUpdatedAtMs ?: 0L
        val cloudParkingNote = state.optString("parking_note", "")
        val cloudParkingReminder = state.optLong("parking_reminder_at_ms", 0L)
        val hasParkingExtras = cloudParkingExtrasAt > 0L ||
            cloudParkingNote.isNotBlank() || cloudParkingReminder > 0L
        if (hasParkingExtras && cloudParkingExtrasAt >= localParkingExtrasAt) {
            ParkingRepository.updateExtras(
                note = cloudParkingNote,
                reminderAtMs = cloudParkingReminder,
            )
        }
        com.jupiterconnect.sync.ParkingPhotoBackup.restore(
            applicationContext, token, state.optString("parking_photo_path", ""))
        // Display settings are restored for the UI. Manual brightness is not
        // replayed to the cluster on every sync; automation or an unsent change
        // owns the next BLE write.
        val currentDisplay = ClusterRepository.appliedSettings.value
        val cloudIllumination = when {
            state.has("illumination") ->
                state.optInt("illumination", currentDisplay.illumination)
            state.has("brightness") ->
                state.optInt("brightness", currentDisplay.illumination)
            else -> null
        }
        if (cloudIllumination != null) {
            // Restore the saved values for the UI only. Re-asserting manual
            // brightness on every cloud pull reset the dash theme; automation
            // and an explicit dirty change are the only paths that send now.
            ClusterRepository.restoreDisplaySettings(
                cloudIllumination,
                state.optInt("tsl", currentDisplay.tsl),
                state.optInt("regen", currentDisplay.regen),
                state.optInt("ride_mode", currentDisplay.rideMode),
            )
        }
        if (state.has("brightness_auto")) {
            val autoBrightness = state.optBoolean("brightness_auto", false)
            ClusterRepository.restoreBrightnessAuto(autoBrightness)
            if (autoBrightness) ClusterRepository.syncAutomationBrightness(force = true)
        }
        // Overspeed settings are last-writer-wins by timestamp: a stale
        // cloud copy (e.g. the pre-fix default false, or a backup that
        // never landed) must not overwrite a newer local toggle on every
        // sync pass - that loop kept turning the alert back OFF.
        val cloudSpeedAt = state.optLong("high_speed_alert_at", 0L)
        val localSpeedAt = ClusterRepository.speedAlertLocalAt()
        if (localSpeedAt == 0L || cloudSpeedAt >= localSpeedAt) {
            if (state.has("high_speed_limit")) {
                ClusterRepository.setHighSpeedAlertSpeed(
                    state.optInt("high_speed_limit", 60))
            }
            if (state.has("high_speed_alert")) {
                ClusterRepository.setHighSpeedAlert(
                    state.optBoolean("high_speed_alert", false))
            }
            if (state.has("high_speed_auto")) {
                ClusterRepository.setHighSpeedAlertAuto(
                    state.optBoolean("high_speed_auto", true))
            }
        } else {
            FrameLog.note(
                "OVERSPEED cloud stale (cloudAt=$cloudSpeedAt localAt=$localSpeedAt) - keeping local")
        }
        // Odometer round-trip: app-state carries it (uploaded every sync), so
        // restore it here — Home showed 0 km after an update until the bike
        // reconnected, because nothing ever read these fields back.
        val stateOdo = maxOf(
            state.optDouble("odometer_km", 0.0),
            state.optDouble("cloud_odometer_km", 0.0),
        )
        if (stateOdo > 0.0) {
            CloudGarageStore.adoptOdometer(stateOdo)
            RideStore.adoptCloudOdometer(stateOdo)
        }
        // Range/Avg Economy ride along in app-state (range_km/economy_kmpl):
        // adopt them only where the local last reading is missing, so Home
        // shows the last connected figures after an update/reinstall too.
        RideStore.adoptCloudLastValues(
            distanceToEmptyKm = state.optInt("range_km", 0),
            averageFuelEconomy = state.optInt("economy_kmpl", 0),
            fuelBars = state.optInt("fuel_bars", 0),
        )
        RideStore.adoptCloudLastReadings(
            batteryVoltage = state.optDouble("battery_voltage", 0.0),
            engineTempC = state.optInt("engine_temp_c", 0),
            lastSeenMs = state.optLong("last_seen_ms", 0L),
        )
        // Personal ETA samples: uploaded with every app-state sync. Restore
        // here (newer cloud wins) or an update/reinstall silently resets the
        // calibration to 0 of 5 and the next upload erases the cloud copy.
        if (state.has("nav_eta_samples")) {
            val adopted = RideStore.adoptNavEtaSamplesFromCloud(
                state.optString("nav_eta_samples", ""),
                state.optLong("nav_eta_samples_updated_at", 0L))
            if (adopted) {
                FrameLog.note(
                    "ETA samples restored from cloud (${RideStore.navEtaSamples().size})")
            }
        }
        RideStore.adoptAnalyticsBaselineFromCloud(
            state.optLong("analytics_baseline_ms", 0L))
        if (state.has("eco_saver_seconds") || state.has("eco_saver_km")) {
            EcoSaverStore.adoptCloudSnapshot(
                seconds = state.optLong("eco_saver_seconds", 0L),
                km = state.optDouble("eco_saver_km", 0.0),
                litres = state.optDouble("eco_saver_litres", 0.0),
            )
        }
        // Only release event-driven uploads after every guarded restore step
        // has succeeded; a mid-restore exception leaves the gate closed.
        accountStateRestored = true
        return true
    }

    /** Cloud pull result: total rows in `jc_rides`, and rows newly restored. */
    private data class RidePull(val cloudCount: Int, val added: Int)

    /**
     * Pull `jc_rides` and merge into the local list. Returns null only on a
     * transport failure so the caller can retry quickly instead of waiting out
     * the five-minute full-sync interval.
     */
    private suspend fun restoreRidesFromCloud(token: String): RidePull? {
        val cloud = SupabaseClient.downloadRides(token) ?: return null
        return RidePull(cloud.size, RideStore.restoreFromCloud(cloud))
    }

    /** Merge the cloud signal document into the local store; null if unavailable. */
    private suspend fun restoreSignalsFromCloud(token: String): Int? {
        val doc = SupabaseClient.downloadSignalData(token) ?: return null
        return SignalRepository.mergeDocument(doc)
    }

    /**
     * Back up learned signal samples to the cloud promptly: every newly
     * found sample (recorder taps, guided passes, auto stops) and every
     * sample clear lands here instead of waiting for the five-minute
     * full-sync pass. Debounced - a burst of taps collapses into one upload
     * a couple of seconds after the last change. When this session has not
     * pulled the cloud document yet, restore first, so a prompt backup can
     * never overwrite cloud samples with a not-yet-restored local doc.
     */
    fun scheduleSignalBackup() {
        signalBackupJob?.cancel()
        signalBackupJob = scope.launch {
            delay(2_000L)
            backupSignalsToCloud()
        }
    }

    private suspend fun backupSignalsToCloud() = withContext(NonCancellable) {
        signalUploadLock.withLock {
            // Keep a recoverable on-disk copy before any cloud decision -
            // also while signed out, where no upload happens at all. The
            // snapshots in Downloads survive an app uninstall.
            SignalSnapshot.save(applicationContext, SignalRepository.exportDocument())
            val token = SupabaseClient.currentToken()
            if (token.isNullOrBlank()) {
                FrameLog.note("SIGNAL BACKUP skipped - sign in")
                return@withLock
            }
            if (!signalRestored) {
                val restored = restoreSignalsFromCloud(token)
                if (restored == null) {
                    // Cloud doc not pulled yet (offline/table missing): hold
                    // the backup so local data can never overwrite samples
                    // that have not been restored in this session.
                    FrameLog.note("SIGNAL BACKUP held - cloud restore first")
                    return@withLock
                }
                signalRestored = true
                FrameLog.note("SIGNAL BACKUP restore first: $restored new rows")
            }
            val versionAtUpload = SignalRepository.version
            if (versionAtUpload == lastSignalUploadVersion) return@withLock
            val doc = SignalRepository.exportDocument()
            SignalSnapshot.save(applicationContext, doc)
            val error = SupabaseClient.uploadSignalData(doc, token)
            if (error == null) {
                lastSignalUploadVersion = versionAtUpload
                FrameLog.note("SIGNAL BACKUP sent")
            } else {
                FrameLog.note("SIGNAL BACKUP failed: $error")
            }
        }
    }

    /**
     * Push every unsynced ride to `jc_rides`. Called both from the slow sync
     * loop and the instant a ride ends, so an APK update or a process kill
     * shortly after a ride cannot leave it only on the phone. The lock keeps
     * the two callers from uploading the same ride twice.
     */
    private suspend fun uploadPendingRides(): String? = withContext(NonCancellable) {
        rideUploadLock.withLock {
            val token = SupabaseClient.currentToken()
            if (token.isNullOrBlank()) {
                RideStore.setBackupStatus("Ride backup paused - sign in")
                return@withLock "sign in"
            }
            // Never upload the ride in progress: its 15-second checkpoint would be
            // marked synced, and the complete ride at ignition-off would then be
            // skipped, leaving 0.1–2 km fragments on the cloud.
            val activeStart = RideStore.activeRideStartMs()
            val pending = RideStore.unsyncedRides().filter { it.startedAt != activeStart }
            if (pending.isEmpty()) {
                RideStore.setBackupStatus("Rides backed up to cloud")
                return@withLock null
            }
            var failed = 0
            var error: String? = null
            pending.take(20).forEach { ride ->
                val result = SupabaseClient.uploadRide(ride, token)
                if (result == null) RideStore.markSynced(ride.startedAt)
                else { failed++; error = result }
            }
            RideStore.setBackupStatus(
                if (failed == 0) "Rides backed up to cloud"
                else "Ride backup pending - ${error ?: "retrying"}"
            )
            if (failed == 0) null else (error ?: "retrying")
        }
    }

    /** The call notification disappeared: stop re-sending 0x43 and clear the card. */
    fun clearPhoneEvent() {
        val job = phoneEventJob
        phoneEventJob = null
        scope.launch {
            // Wait for the card loop to actually stop first: its last 0x43 frame
            // could otherwise land after the clear and leave the call screen
            // latched, hiding navigation until the next call.
            job?.cancelAndJoin()
            write(buildCallerFrame(""))
            finishCallCard()
        }
    }

    /** Debounce/coalesce rapid brightness taps and schedule retries while linking. */
    @Volatile private var brightnessApplyJob: Job? = null

    fun applyBrightnessLevel(level: Int, automated: Boolean = false) {
        val target = level.coerceIn(1, 5)
        brightnessApplyJob?.cancel()
        brightnessApplyJob = scope.launch {
            if (!waitForBrightnessWriteReady(8_000L)) {
                ClusterRepository.brightnessStatus.value = "Connect cluster"
                FrameLog.note(
                    "BRIGHTNESS pending level=$target automated=$automated - link not ready")
                return@launch
            }
            // A short quiet period merges fast segment taps into one BLE burst.
            delay(180L)
            val before = ClusterRepository.telemetry.value.backlightMode
            val primarySent = writeBrightnessVehicleControl(target)
            // Give the 0x10 telemetry frame time to echo the new backlight nibble.
            delay(900L)
            val reported = ClusterRepository.telemetry.value.backlightMode
            val confirmed = brightnessFeedbackConfirmed(reported, target, before)
            var fallbackSent = false
            if (!confirmed) {
                fallbackSent = writeBrightnessRawVehicleData(target)
                delay(250L)
            }
            val sent = primarySent || fallbackSent
            if (sent) {
                ClusterRepository.markSettingsApplied()
                ClusterRepository.setBrightnessDirty(false)
                ClusterRepository.brightnessStatus.value =
                    if (automated) "Auto · level $target" else "Level $target sent"
                FrameLog.note(
                    "BRIGHTNESS applied level=$target automated=$automated " +
                        "before=$before reported=$reported confirmed=$confirmed " +
                        "primary=$primarySent fallback=$fallbackSent")
            } else {
                ClusterRepository.brightnessStatus.value = "Not sent · retry"
                FrameLog.note(
                    "BRIGHTNESS TX failed level=$target automated=$automated - remains pending")
            }
        }
    }

    private suspend fun waitForBrightnessWriteReady(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (connectionEstablished && gatt != null && writeChar != null) return true
            delay(200L)
        }
        return connectionEstablished && gatt != null && writeChar != null
    }

    private suspend fun writeBrightnessVehicleControl(level: Int): Boolean {
        val frame = ClusterControlFrames.buildVehicleControlFrame(
            illumination = level, tsl = 0)
        val first = write(frame)
        delay(120L)
        val second = write(frame)
        return first || second
    }

    private suspend fun writeBrightnessRawVehicleData(level: Int): Boolean {
        val frame = ClusterControlFrames.buildSmartXonnectBrightnessFrame(level)
        val first = write(frame)
        delay(120L)
        val second = write(frame)
        FrameLog.note("BRIGHTNESS raw SmartXonnect fallback level=$level")
        return first || second
    }

    private fun brightnessFeedbackConfirmed(
        reported: Int,
        level: Int,
        before: Int,
    ): Boolean {
        if (reported <= 0) return false
        // U566 vehicle-control bytes are 0x60..0xA0, whose high nibble is 6..10.
        val u566Nibble = 5 + level.coerceIn(1, 5)
        // Raw SmartXonnect vehicle data uses 2..5 directly.
        val rawLevel = level
        // U546 brightness-specific bytes map levels 1..4 to 0x20..0x50.
        val u546Nibble = when (level) {
            1 -> 2
            2 -> 3
            3 -> 4
            else -> 5
        }
        return reported == u566Nibble || reported == rawLevel || reported == u546Nibble ||
            (before > 0 && reported != before)
    }

    private fun startBrightnessAutomationLoop() {
        // The repository owns the schedule decision; this loop only wakes it so
        // an app left open across 6 AM/PM changes the dash without a restart.
        scope.launch {
            while (isActive) {
                delay(15_000L)
                runCatching { ClusterRepository.syncAutomationBrightness() }
            }
        }
    }

    private fun scheduleBrightnessOnConnect() {
        scope.launch {
            // Let service discovery, CCCD and the first telemetry frames settle.
            delay(2_500L)
            if (ClusterRepository.brightnessAuto.value) {
                ClusterRepository.syncAutomationBrightness(force = true)
            } else if (ClusterRepository.isBrightnessDirty()) {
                applyBrightnessLevel(ClusterRepository.illumination.value, automated = false)
            }
        }
    }

    /**
     * Manual/voice screen switch: select frame PLUS its data frame, in the
     * same order the traffic bridge uses. Sending the select alone (the old
     * behaviour) left the dash on a blank placeholder screen.
     */
    fun showScreen(id: Int) {
        scope.launch {
            if (id != TrafficScreen.DEFAULT && ClusterRepository.mirroring.value &&
                ClusterRepository.navInstruction.value != null
            ) {
                FrameLog.note("SCREEN SWITCH blocked by active navigation id=$id")
                return@launch
            }
            // Resolve the weather place before switching, for the same
            // reason as the automatic weather show: geocoding latency must
            // not leave the dash sitting on an empty weather screen.
            val weatherPlace = if (id == TrafficScreen.WEATHER &&
                ClusterRepository.weather.value != null
            ) clusterPlaceLabel() else null
            ClusterRepository.trafficScreen.value = id
            write(buildScreenSwitch(id))
            delay(300L)
            var sent = false
            when (id) {
                TrafficScreen.WEATHER -> {
                    val w = ClusterRepository.weather.value
                    if (w != null) {
                        val place = weatherPlace
                            ?: ClusterPlace.label(
                                null, Cities.byName(ClusterRepository.weatherCity.value).name)
                        write(buildLocationFrame(place))
                        write(buildWeatherFrameWithCode(w.code, w.desc, w.aqi, w.rainPct))
                        sent = true
                    }
                }
                TrafficScreen.CRICKET -> {
                    val c = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { TrafficClient.cricket() }.getOrNull()
                    }
                    if (c != null && (c.runs1 > 0 || c.runs2 > 0)) {
                        write(buildCricketFrame(
                            c.team1, c.team2, c.runs1, c.wickets1, c.overs1,
                            c.runs2, c.wickets2, c.overs2, c.state))
                        val head = com.jupiterconnect.traffic.CricketSelection.displayLabel(c)
                        write(buildNavText(
                            com.jupiterconnect.nav.TextPager.pages(head).firstOrNull()
                                ?: "${c.team1} VS ${c.team2}",
                            0x4C))
                        delay(1500L)
                        val scoreLine = buildString {
                            append(c.team1).append(' ').append(c.runs1).append('/').append(c.wickets1)
                            append(' ').append(c.team2).append(' ').append(c.runs2).append('/').append(c.wickets2)
                        }.take(17)
                        write(buildNavText(scoreLine, 0x63))
                        sent = true
                    }
                }
                TrafficScreen.MARKET -> {
                    val m = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { TrafficClient.market() }.getOrNull()
                    }
                    if (m != null) {
                        write(buildMarketFrame(m.niftyPct, m.sensexPct))
                        write(buildNavText(
                            "N %d %+.1f".format(m.nifty.toInt(), m.niftyPct), 0x63))
                        delay(250L)
                        write(buildNavText(
                            "S %d %+.1f".format(m.sensex.toInt(), m.sensexPct), 0x63))
                        sent = true
                    }
                }
                else -> {
                    val n = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { TrafficClient.news() }.getOrNull()
                    }
                    if (n != null) {
                        write(buildNewsFrame(n.headline))
                        sent = true
                    }
                }
            }
            FrameLog.note("SCREEN SWITCH manual id=$id dataSent=$sent")
        }
    }

    /** Return the dash to its normal screen after a traffic card finishes. */
    private suspend fun restoreDefaultScreen() {
        // A route or a phone card owns the dash right now; leaving it alone is
        // more important than clearing a traffic screen.
        if ((ClusterRepository.mirroring.value &&
                ClusterRepository.navInstruction.value != null) ||
            phoneEventJob?.isActive == true || warmupNoticeJob?.isActive == true ||
            signalCardShown
        ) return
        ClusterRepository.trafficScreen.value = TrafficScreen.DEFAULT
        write(buildScreenSwitch(TrafficScreen.DEFAULT))
    }

    fun sendPlace(name: String) {
        scope.launch { write(buildLocationFrame(name)) }
    }

    fun sendSocialCounts(wa: Int, fb: Int, ig: Int) {
        ClusterRepository.socialCounts.value = Triple(wa, fb, ig)
        scope.launch {
            val b = carbonClusterByte()
            write(buildSocialCounts(wa, fb, ig, b))
            if (b > 0) lastCarbonSentByte = b
        }
    }

    /** 5B 9C with the APK's real chats+messages bit packing. */
    fun sendSocialSplit(s: ClusterRepository.SocialSplit) {
        scope.launch {
            val b = carbonClusterByte()
            write(ClusterControlFrames.buildSocialCountsV2(
                s.waChats, s.waMsgs, s.fbChats, s.fbMsgs, s.instagram, b))
            if (b > 0) lastCarbonSentByte = b
        }
    }

    /**
     * Carbon byte for 0x9C byte 10 (U566 layout). TVS Connect sends its
     * cumulative CO2 figure here on connect and the dash latches it for the
     * Carbon Saving card; every 0x9C frame must carry it so social updates
     * never blank the card back to 0g.
     *
     * Device-verified 2026-12-07 on the rider's Jupiter 125: a probe value
     * of 100 in byte 10 displayed as "100g" on the Carbon Emission card,
     * survived a Bluetooth disconnect (latched like the over-speed limit),
     * and two identical frames still showed 100 (the dash sets, not adds).
     * The dash renders the byte raw with a "g" suffix, so the only scale
     * that fits a lifetime total in one byte - and matches the figure the
     * app shows - is whole kilograms: our estimate rounded, capped 255.
     * Rider decision (2026-12-08): send the kg number as-is and read the
     * dash's "25g" as 25 kg. Do NOT convert to grams (25000 was capped at
     * the dash's "999g" in probes). The value is sent automatically at
     * connect only - there is no tap-to-show action in the app.
     * A zero estimate (no ride/cloud data yet) never overwrites the last
     * real value sent.
     */
    @Volatile private var lastCarbonByte = 0
    /** Last carbon byte actually written to the dash (mid-ride change detection). */
    @Volatile private var lastCarbonSentByte = 0

    private fun carbonClusterByte(): Int {
        val kg = RideStore.carbonSavedKg
        val b = (kg + 0.5).toInt().coerceIn(0, 255)
        if (b > 0) lastCarbonByte = b
        return lastCarbonByte
    }

    /** Send the carbon figure to the dash shortly after connect (TVS Connect does the same on dashboard open). */
    private fun scheduleCarbonSend() {
        scope.launch {
            delay(4_000L)
            val byte = carbonClusterByte()
            if (byte == 0) {
                FrameLog.note("CARBON skip: no estimate yet (kg=${RideStore.carbonSavedKg})")
                return@launch
            }
            val (wa, fb, ig) = ClusterRepository.socialCounts.value
            // Single send only: repeated 0x9C frames pop the dash's social
            // bar each time (rider-reported). One frame latches the value.
            write(buildSocialCounts(wa, fb, ig, byte))
            lastCarbonSentByte = byte
            // No text-row carbon display: 0x4C alone does not render, and
            // the 0x4C+0x53 pair renders as an SMS envelope card, which the
            // rider explicitly does not want. The Carbon card (dash menu
            // page, cannot be forced) shows the latched byte when viewed.
            FrameLog.note(
                "CARBON -> cluster byte10=$byte (kg=${"%.1f".format(RideStore.carbonSavedKg)})")
        }
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString(" ") { "%02X".format(it) }

    /** Cluster-reported value that can confirm a trip command took effect. */
    private fun clusterTripValue(): Int? {
        val t = ClusterRepository.telemetry.value
        return if (t.frameCount == 0L) null else t.tripMeterKm.toInt()
    }

    private fun nowLabel(): String {
        val c = java.util.Calendar.getInstance()
        return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY),
            c.get(java.util.Calendar.MINUTE))
    }

    /**
     * Writes a setting and records whether the cluster reported a matching
     * change. Features with no telemetry counterpart are marked NO_FEEDBACK so
     * we can later tell "not supported" from "not verifiable".
     */
    private fun verifySetting(
        feature: String,
        frame: ByteArray,
        observable: (() -> Int?)? = null,
    ) {
        scope.launch {
            val before = observable?.invoke()
            write(frame)
            FrameLog.note("$feature sent: ${hex(frame)}")
            if (observable == null || before == null) {
                FeatureVerification.unverifiable(
                    feature, "cluster has no reported value for this setting", hex(frame))
            } else {
                delay(1500L)
                val after = observable()
                when {
                    after == null -> FeatureVerification.log(
                        feature, Status.NO_CHANGE, "cluster stopped reporting", hex(frame))
                    after != before -> FeatureVerification.log(
                        feature, Status.WORKING, "cluster value $before -> $after", hex(frame))
                    else -> FeatureVerification.log(
                        feature, Status.NO_CHANGE, "cluster value stayed $before", hex(frame))
                }
            }
            ClusterRepository.settingsStatus.value = "$feature sent at ${nowLabel()}"
        }
    }

    /** Debounce handle: rapid brightness taps must collapse into one send. */
    @Volatile private var applySettingsJob: Job? = null

    /**
     * Send the current brightness/ride-mode draft and persist it. Rapid
     * slider taps are debounced (600 ms quiet) and the frame sent twice:
     * bursts of 5A F1 made the dash pop its "navigation assist off" card
     * and the brightness itself came out inconsistent.
     */
    fun applyClusterSettings(writeRideMode: Boolean = true) {
        applySettingsJob?.cancel()
        applySettingsJob = scope.launch {
            delay(600L)
            val r = ClusterRepository
            val draft = ClusterRepository.AppliedSettings(
                illumination = r.illumination.value,
                tsl = 0,   // this Jupiter has no app-side turn-signal control
                regen = 0, // and no app-side regen control
                rideMode = r.rideMode.value,
            )
            // TVS Connect configures the write characteristic as
            // WRITE_NO_RESPONSE for every frame. An acknowledged write made the
            // cluster drop the whole control frame, so no chip ever worked.
            repeat(2) {
                write(ClusterControlFrames.buildVehicleControlFrame(
                    illumination = draft.illumination, tsl = 0))
                delay(120L)
            }
            if (writeRideMode) {
                // Four real modes: Auto is the default (no mode frame), the
                // other three use codes 6/7/10. Send only the chosen code -
                // probing alternates would flicker the dash. The layout below
                // is the one that worked on the bike before the chips changed.
                val code = draft.rideMode
                val label = when (code) { 6 -> "M6"; 7 -> "M7"; 10 -> "M10"; else -> "Auto" }
                if (code != 0) {
                    val frame = ClusterControlFrames.buildRideModeFrame(
                        code, draft.illumination, 0)
                    repeat(2) { write(frame); delay(150L) }
                    FeatureVerification.log(
                        "Ride mode $label", Status.APPLIED, "code $code", hex(frame))
                } else {
                    FeatureVerification.log("Ride mode Auto", Status.APPLIED, "default")
                }
                r.settingsStatus.value = "Mode $label"
            } else {
                r.settingsStatus.value = "Brightness ${draft.illumination}"
            }
            r.markSettingsApplied()
            settingsSentThisSession = true
            FrameLog.note("SETTINGS APPLIED $draft")
        }
    }

    fun sendTrip(trip: Int, reset: Boolean) {
        val name = "Trip ${if (trip == 0) "A" else "B"} ${if (reset) "reset" else "select"}"
        val frame = ClusterControlFrames.buildTripFrame(trip, reset)
        if (reset) RideStore.clearTrip(trip)
        scope.launch {
            val before = clusterTripValue()
            // The dash drops control writes sent only once; repeat like the
            // stock app. TVS uses WRITE_NO_RESPONSE for every frame.
            repeat(3) {
                write(frame)
                delay(200L)
            }
            delay(1200L)
            // Snapshot this trip's own distance + average economy from the
            // dash (0x10 trip meter + 0x19 economy for the selected trip).
            val now = ClusterRepository.telemetry.value
            RideStore.captureTrip(trip, now.tripMeterKm, now.averageFuelEconomy)
            val after = clusterTripValue()
            FeatureVerification.log(
                name,
                if (after != before) Status.WORKING else Status.NO_CHANGE,
                "tripMeter $before -> $after", hex(frame))
            // No status line here: "Trip A sent at ..." used to overwrite the
            // settings text and visually collide with the Trip/Reset buttons.
        }
        ClusterRepository.selectedTrip.value = trip
    }

    fun sendCalibrationRequest() {
        val frame = ClusterControlFrames.buildCalibrationRequest()
        scope.launch {
            write(frame)
            FeatureVerification.unverifiable(
                "Calibration request", "cluster does not report calibration state", hex(frame))
            ClusterRepository.settingsStatus.value = "Calibration request sent at ${nowLabel()}"
        }
    }

    fun sendFollowMeTimer(minutes: Int) {
        val frame = ClusterControlFrames.buildFollowMeHeadlampFrame(minutes)
        scope.launch {
            write(frame)
            FeatureVerification.unverifiable(
                "Follow-me $minutes min", "cluster does not report this timer", hex(frame))
            ClusterRepository.settingsStatus.value = "Follow-me timer $minutes min sent at ${nowLabel()}"
        }
    }

    fun sendRoadName(name: String, arrived: Boolean = false) {
        val frame = ClusterControlFrames.buildRoadNameFrame(name, arrived)
        scope.launch {
            write(frame)
            FeatureVerification.unverifiable("Road name", "cluster does not echo text rows", hex(frame))
        }
    }

    /**
     * Push the current rider greeting to the dash immediately. Called on every
     * name/toggle/photo change, so no manual "send setup data" step is needed.
     */
    fun sendRiderGreeting() {
        scope.launch { writeRiderGreeting() }
    }

    private suspend fun writeRiderGreeting() {
        // A disabled or empty greeting clears the dash row instead of leaving
        // a stale name on the cluster. 0x52 is DATA_ID_NAME (decoded as decimal
        // 82 in TVS Connect) - the genuine rider-name greeting frame.
        val name = if (ClusterRepository.riderNameEnabled.value)
            ClusterRepository.riderName.value.trim() else ""
        val frame = buildNavText(name, OutboundId.RIDER_NAME)
        // A single no-response write is often dropped while the link settles,
        // which is why the greeting looked like it was never sent.
        repeat(3) { write(frame); delay(180L) }
        FrameLog.note("GREETING name='$name' id=0x52 ${hex(frame)}")
        FeatureVerification.unverifiable("Rider greeting", "name='$name' on 0x52", hex(frame))
        // The cluster keeps the committed photo across links, so only a new
        // pick in the app (a new content key) starts a transfer. Re-announcing
        // on every connect/ignition kept restarting it from frame 0.
        // Announce once per new link even if a previous link already committed
        // the photo: this cluster sometimes drops the stored image on reconnect.
        val freshLink = lastPhotoRequestMs < connectedAtMs
        if (ClusterImageTransfer.hasImage && (photoPending() || freshLink)) {
            FrameLog.note("PHOTO init ${ClusterImageTransfer.frameCount} frames")
            photoInitAtMs = System.currentTimeMillis()
            write(ClusterImageTransfer.initFrame())
        }
    }

    /**
     * Back up the rider's 80x80 JPEG to Supabase so a reinstall or new phone
     * restores the exact photo the dash already knows.
     */
    fun backupRiderPhoto() {
        val token = SupabaseClient.currentToken() ?: return
        val bytes = runCatching { File(filesDir, "rider_profile.jpg").readBytes() }.getOrNull()
            ?: return
        if (bytes.isEmpty()) return
        val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        scope.launch {
            val err = SupabaseClient.uploadRiderPhoto(b64, token)
            if (err != null) FrameLog.note("PHOTO cloud backup failed: $err")
            else FrameLog.note("PHOTO cloud backup ok ${bytes.size} bytes")
        }
    }

    /** Restore a cloud-backed rider photo and announce it to the cluster. */
    fun restoreRiderPhotoFromCloud() {
        val token = SupabaseClient.currentToken() ?: return
        scope.launch {
            val b64 = SupabaseClient.downloadRiderPhoto(token) ?: return@launch
            val bytes = runCatching {
                android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            }.getOrNull() ?: return@launch
            if (bytes.isEmpty()) return@launch
            val local = runCatching { File(filesDir, "rider_profile.jpg").readBytes() }.getOrNull()
            if (local != null && local.contentEquals(bytes)) return@launch
            runCatching { File(filesDir, "rider_profile.jpg").writeBytes(bytes) }
            if (ClusterImageTransfer.loadBytes(bytes)) {
                FrameLog.note("PHOTO restored from cloud ${bytes.size} bytes")
                ClusterRepository.setRiderPhotoReady(true)
            }
        }
    }

    private val photoPrefs by lazy { getSharedPreferences("jupiter_photo", MODE_PRIVATE) }

    /**
     * True while the cached photo has not been committed on the cluster.
     * Re-announced once after an app update (the cluster can drop it), but
     * never while a transfer is already running - a second init restarts it
     * from frame 0, which is exactly what the frame log showed.
     */
    private fun photoPending(): Boolean {
        val sent = photoPrefs.getString(KEY_PHOTO_SENT, null)
        if (sent == null) return true
        val sentVersion = photoPrefs.getInt(KEY_PHOTO_SENT_VERSION, 0)
        val upToDate = sent == ClusterImageTransfer.contentKey &&
            sentVersion == com.jupiterconnect.BuildConfig.VERSION_CODE
        if (upToDate) return false
        // A transfer announced or requested moments ago is in progress.
        val now = System.currentTimeMillis()
        return now - maxOf(photoInitAtMs, lastPhotoRequestMs) >= 20_000L
    }

    @Volatile private var photoMismatchLogged = false

    /**
     * Answer a cluster 0x5A 54 photo-chunk request. The chunk and the final
     * completion frame are written in order on one coroutine, so a completion
     * can never overtake its last chunk.
     */
    private fun servePhotoRequest(raw: ByteArray) {
        lastPhotoRequestMs = System.currentTimeMillis()
        val replies = ClusterImageTransfer.onRequest(raw)
        if (replies.isEmpty()) {
            // A request for another picNo (or an empty transfer) is dropped -
            // one log line so a rider log shows WHY the photo stalls.
            if (!photoMismatchLogged) {
                photoMismatchLogged = true
                FrameLog.note(
                    "PHOTO request ignored pic=${raw[2].toInt() and 0xFF} " +
                        "(have ${ClusterImageTransfer.frameCount})")
            }
            return
        }
        scope.launch {
            var ok = true
            replies.forEach { if (!write(it)) ok = false }
            // The cluster stores the photo itself once the state=3 frame is
            // accepted - remember the image so it is not re-sent on connect.
            if (ok && replies.size > 1) {
                photoPrefs.edit()
                    .putString(KEY_PHOTO_SENT, ClusterImageTransfer.contentKey)
                    .putInt(KEY_PHOTO_SENT_VERSION, com.jupiterconnect.BuildConfig.VERSION_CODE)
                    .apply()
                FrameLog.note("PHOTO complete ${ClusterImageTransfer.frameCount} frames")
            }
        }
    }

    /** Manual trigger so the voice flow can be tested without the bike. */
    fun simulateVoiceTrigger() {
        voiceBridge.simulate()
    }

    /** Add the microphone FGS type only while actually listening (Android 14+). */
    fun useMicrophoneForeground() = setForegroundTypes(
        baseForegroundTypes() or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)

    fun releaseMicrophoneForeground() = setForegroundTypes(baseForegroundTypes())

    private fun setForegroundTypes(types: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED) return
        runCatching {
            ServiceCompat.startForeground(this, 1, buildNotification(), types)
        }.onSuccess {
            foregroundActive = true
            foregroundTypes = types
        }.onFailure {
            FrameLog.note("VOICE foreground type update failed: ${it.message}")
            startForegroundSafe(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        }
    }

    fun disconnectNow(fromDestroy: Boolean = false) {
        // Stop the retry loop first: an explicit disconnect must stay off.
        manualDisconnect = true
        settingsSentThisSession = false
        // A system teardown (onDestroy) is not a user action - keep the remembered
        // bike so the restarted service can redial it. An explicit Disconnect is
        // persisted so the restart never fights the user's choice.
        pendingRideEndJob?.cancel()
        pendingRideEndJob = null
        if (!fromDestroy) linkPrefs.edit().putBoolean(KEY_USER_DISCONNECTED, true).apply()
        connectWatchdog?.cancel()
        connectWatchdog = null
        cancelAutoWatchdog()
        autoPending = false
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectAttempts = 0
        finishBondWait() // a pending pairing must not reconnect after Disconnect
        // Only a connected bike has a parking spot to save (onDestroy also
        // calls this, with no link at all). Always save automatically; no
        // confirmation is requested. A cached fix is saved immediately and a
        // fresh fix replaces it when the location provider returns one.
        if (connectionEstablished) {
            saveParkedLocation(force = true, reportStatus = true)
        }
        stopGpsSpeed()
        // Remember Range/Avg Economy and back the odometer up right now, not
        // at the next sync pass, so Home keeps the last connected figures.
        RideStore.rememberLastConnected(ClusterRepository.telemetry.value)
        scheduleOdometerBackup()
        // A manual disconnect after a ride must still finalise that ride.
        val endedRideStart = RideStore.activeRideStartMs()
        RideStore.onDisconnected()
        com.jupiterconnect.travel.TravelSync.stopRecording()
        // Back it up immediately: waiting for the slow loop used to lose the
        // ride when the APK was updated or the process was killed right after.
        scope.launch { uploadPendingRides() }
        com.jupiterconnect.travel.RidePlaceRecorder.captureEndAsync(
            applicationContext, endedRideStart,
        ) {
            scope.launch { uploadPendingRides() }
        }
        // An explicit Disconnect is the end of the journey - do not let a later
        // reconnect silently merge it back into a new ride.
        if (!fromDestroy) RideStore.discardResumableRide()
        keepaliveJob?.cancel()
        keepaliveJob = null
        weatherRefreshJob?.cancel()
        weatherRefreshJob = null
        navJob?.cancel()
        navJob = null
        trafficJob?.cancel()
        trafficJob = null
        mediaKeyJob?.cancel()
        mediaKeyJob = null
        releaseWakeLock()
        val g = gatt
        if (g != null) {
            writeChar = null
            gatt = null
            closeGattSafely(g, disconnectFirst = true)
        }
        scope.launch { writeLock.withLock { } }
        ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
            connected = false, error = null)
    }

    private fun startDiscovery(g: BluetoothGatt) {
        if (g !== gatt || discoveryStarted) return
        discoveryStarted = true
        if (!g.discoverServices()) {
            discoveryStarted = false
            onDiscoveryFailure(g)
            return
        }
        // If neither MTU nor discovery ever calls back, this fires instead of
        // leaving a connected-but-useless zombie link (keepalive never starts,
        // so the stale-frame watchdog cannot rescue it).
        main.postDelayed({
            if (g === gatt && writeChar == null) onDiscoveryFailure(g)
        }, 12_000L)
    }

    /**
     * Discovery failed (error status, missing characteristic, or stall):
     * retry once after a breath, then tear the attempt down and redial.
     * Without this the link sat "connected" forever with no keepalive.
     */
    private fun onDiscoveryFailure(g: BluetoothGatt) {
        if (g !== gatt) return
        if (discoveryFailures < 1) {
            discoveryFailures++
            discoveryStarted = false
            FrameLog.note("DISCOVERY failed - retrying once")
            main.postDelayed({ startDiscovery(g) }, 1_000L)
        } else {
            FrameLog.note("DISCOVERY failed twice - redialing")
            discoveryFailures = 0
            recoverStalledConnect()
        }
    }

    /** Enable notifications on [cccd]; API-gated descriptor write. */
    @SuppressLint("MissingPermission")
    private fun writeCccd(g: BluetoothGatt, cccd: BluetoothGattDescriptor) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } else {
            @Suppress("DEPRECATION")
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }
    }

    @SuppressLint("MissingPermission")
    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            // Stale-attempt guard: callbacks from a superseded BluetoothGatt
            // must never touch the current link. A late DISCONNECTED from
            // attempt N otherwise cancels attempt N+1's keepalive/nav jobs,
            // releases its wake lock and finalises its ongoing ride - the
            // classic "disconnects mid-ride right after a reconnect" bug.
            if (g !== gatt) {
                FrameLog.note("STALE GATT callback state=$newState status=$status - closing")
                closeGattSafely(
                    g, disconnectFirst = newState == BluetoothProfile.STATE_CONNECTED)
                return
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    Log.i(TAG, "GATT connected, status=$status - requesting MTU")
                    val wasAuto = autoPending
                    autoPending = false
                    cancelAutoWatchdog()
                    lastRssiDbm = 0
                    FrameLog.note(
                        "LINK UP status=$status mode=${if (wasAuto) "auto" else "direct"} " +
                            "addr=${g.device.address}")
                    // Mirror the connected bike to a durable app-private file as
                    // well as SharedPreferences, with its human-readable name.
                    DeviceMemory.save(applicationContext, g.device.address, g.device.name)
                    connectWatchdog?.cancel()
                    connectWatchdog = null
                    connectedAtMs = System.currentTimeMillis()
                    lastFrameAtMs = 0L
                    discoveryFailures = 0
                    cccdRetryDone = false
                    FrameCatalog.reset()
                    FrameLog.startSession(g.device.address)
                    reconnectJob?.cancel()
                    reconnectJob = null
                    reconnectAttempts = 0
                    finishBondWait()
                    manualDisconnect = false
                    // No requestConnectionPriority(HIGH): it triggers a
                    // parameter update that drops the link on this cluster.
                    // The 9e5e945 behaviour (default params) was stable.
                    voiceBridge.reset()
                    connectionEstablished = true
                    parkingEpoch++
                    batteryHistory.clear()
                    lastAnomalyKey = ""
                    ClusterRepository.anomalyNotes.value = ""
                    startGpsSpeed()
                    RideStore.pendingMapsEtaMinutes =
                        ClusterRepository.navInstruction.value?.etaMinutes?.takeIf { it > 0 } ?: -1
                    RideStore.onConnected()
                    com.jupiterconnect.travel.TravelSync.startRecording()
                    captureRideStartPlaceIfNeeded()
                    gatt = g
                    ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
                        connected = true, address = g.device.address, error = null)
                    updateNotification()
                    if (!g.requestMtu(Gatt.REQUESTED_MTU)) startDiscovery(g)
                    main.postDelayed({ startDiscovery(g) }, 2500L)
                    disconnectedAtMs = 0L
                    // A notice that was pending across a BLE drop resumes here.
                    if (warmupReadyPending) scheduleWarmupNotice()
                    scheduleCarbonSend()
                    startRideSync()
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    pendingRideEndJob?.cancel()
                    pendingRideEndJob = null
                    Log.w(TAG, "GATT disconnected, status=$status")
                    settingsSentThisSession = false
                    FrameLog.endSession()
                    connectWatchdog?.cancel()
                    connectWatchdog = null
                    val wasEstablished = connectionEstablished
                    val nowMs = System.currentTimeMillis()
                    val uptimeS = if (connectedAtMs > 0) (nowMs - connectedAtMs) / 1000L else 0L
                    val lastFrameAgeS = if (lastFrameAtMs > 0) (nowMs - lastFrameAtMs) / 1000L else -1L
                    FrameLog.note(
                        "LINK DOWN status=$status established=$wasEstablished " +
                            "uptime=${uptimeS}s lastFrameAge=${lastFrameAgeS}s " +
                            "rssi=${if (lastRssiDbm != 0) "$lastRssiDbm" else "?"}dBm " +
                            "mode=${if (autoPending) "auto-pending" else "direct"}")
                    autoPending = false
                    cancelAutoWatchdog()
                    connectedAtMs = 0L
                    connectionEstablished = false
                    if (wasEstablished) {
                        // Only a real connect -> disconnect cycle closes a ride.
                        // Status 147 means the connection never happened. A real
                        // disconnect always saves the parking spot automatically.
                        // Save BEFORE stopGpsSpeed: the parking picker snapshots
                        // the live fix and its accuracy, which stopGpsSpeed clears.
                        saveParkedLocation(force = true, reportStatus = true)
                        stopGpsSpeed()
                        // Remember Range/Avg Economy and back the odometer up
                        // the moment the link drops, before the telemetry
                        // snapshot is marked disconnected.
                        RideStore.rememberLastConnected(ClusterRepository.telemetry.value)
                        scheduleOdometerBackup()
                        RideStore.onDisconnected()
                        // Upload the ride the moment the link drops. Without
                        // this only the manual Disconnect path backed up rides,
                        // so an ordinary end-of-ride drop could be lost if the
                        // process was killed before the 5-minute loop ran.
                        scope.launch { uploadPendingRides() }
                        // No telemetry means no engine data - make that explicit.
                        ClusterRepository.warmup.value = WarmupState(message = "Engine off")
                        // Keep syncing for two minutes after the link drops.
                        disconnectedAtMs = System.currentTimeMillis()
                    }
                    // Keep the foreground service (and its notification) alive
                    // for the whole time Bluetooth is on. Cancelling the FGS
                    // notification used to drop the service into Doze, where the
                    // reconnect delay() timers froze until the user reopened the
                    // app - exactly the "never reconnects while riding" symptom.
                    startRideSync()
                    ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
                        connected = false,
                        error = if (manualDisconnect) null
                            else describeLinkError(status, wasEstablished),
                    )
                    updateNotification()
                    writeChar = null
                    negotiatedMtu = 23
                    discoveryStarted = false
                    keepaliveJob?.cancel()
                    keepaliveJob = null
                    weatherRefreshJob?.cancel()
                    weatherRefreshJob = null
                    navJob?.cancel()
                    navJob = null
                    trafficJob?.cancel()
                    trafficJob = null
                    mediaKeyJob?.cancel()
                    mediaKeyJob = null
                    releaseWakeLock()
                    phoneEventJob?.cancel()
                    phoneEventJob = null
                    warmupNoticeJob?.cancel()
                    warmupNoticeJob = null
                    speedAlertJob?.cancel()
                    speedAlertJob = null
                    if (g === gatt) gatt = null
                    // Android has already finished the disconnect here, so a
                    // direct close is safe (no extra disconnect round-trip).
                    closeGattSafely(g, disconnectFirst = false)
                    if (!manualDisconnect) scheduleReconnect()
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (g !== gatt) return
            Log.i(TAG, "MTU=$mtu status=$status")
            negotiatedMtu = mtu
            FrameLog.note("MTU=$mtu status=$status")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                FrameLog.note("MTU status=$status mtu=$mtu - discovering anyway")
            }
            startDiscovery(g)
        }

        @Deprecated("Still delivered on all API levels; kept for the RSSI trend log")
        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (g !== gatt || status != BluetoothGatt.GATT_SUCCESS) return
            lastRssiDbm = rssi
            FrameLog.note("RSSI $rssi dBm")
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            // A stale GATT can deliver this after a new link is up; its
            // characteristic must never be paired with the new gatt in write().
            if (g !== gatt) return
            Log.i(TAG, "services discovered, status=$status, count=${g.services?.size ?: 0}")
            g.services?.forEach { s ->
                Log.d(TAG, "  service ${s.uuid} chars=${s.characteristics.size}")
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                FrameLog.note("DISCOVERY status=$status - retrying")
                onDiscoveryFailure(g)
                return
            }
            val service = g.getService(UUID.fromString(Gatt.SERVICE))
                ?: g.services?.firstOrNull {
                    it.getCharacteristic(UUID.fromString(Gatt.WRITE)) != null &&
                        it.getCharacteristic(UUID.fromString(Gatt.READ)) != null
                }
            // Duplicate discovery callback for a link already up: bridges and
            // the CCCD write are running; repeating them only invites
            // GATT_BUSY errors on strict stacks.
            if (writeChar != null) return
            val ch = service?.getCharacteristic(UUID.fromString(Gatt.WRITE))
            if (ch == null) {
                ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(
                    error = "No SmartXonnect service on cluster")
                Log.w(TAG, "write characteristic ${Gatt.WRITE} not found")
                onDiscoveryFailure(g)
                return
            }
            discoveryFailures = 0
            Log.i(TAG, "write characteristic found - starting keepalive")
            writeChar = ch
            val notify = service.getCharacteristic(UUID.fromString(Gatt.READ))
            if (notify != null) {
                val enabled = g.setCharacteristicNotification(notify, true)
                if (!enabled) FrameLog.note("CCCD enable returned false - descriptor write may fail")
                val cccd = notify.getDescriptor(UUID.fromString(Gatt.CCCD))
                if (cccd != null) {
                    cccdRetryDone = false
                    writeCccd(g, cccd)
                }
            }
            rebindNotificationListener()
            startKeepalive()
            navRowDirty = true
            lastNavControlAtMs = 0L
            startNavigationBridge()
            startTrafficBridge()
            startMediaKeyBridge()
            sendInitialClusterData()
            scheduleBrightnessOnConnect()
        }

        /**
         * CCCD write result: a failed enable means notifications never flow
         * (the stale-frame watchdog would flap the link every ~30 s). Retry
         * the descriptor write once; the watchdog remains the backstop.
         */
        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (g !== gatt) return
            if (descriptor.uuid != UUID.fromString(Gatt.CCCD)) return
            if (status == BluetoothGatt.GATT_SUCCESS) return
            FrameLog.note("CCCD write status=$status")
            if (!cccdRetryDone) {
                cccdRetryDone = true
                val notify = descriptor.characteristic
                if (notify != null) {
                    g.setCharacteristicNotification(notify, true)
                    writeCccd(g, descriptor)
                }
            }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (g !== gatt) return
            FrameLog.record("RX", value)
            FrameCatalog.observe(value, rx = true)
            lastFrameAtMs = System.currentTimeMillis()
            if (value.size > 6 && (value[1].toInt() and 0xFF) == 0x54) {
                servePhotoRequest(value)
            }
            decodeFrame(value, ClusterRepository.telemetry.value)?.let {
                ClusterRepository.telemetry.value = it
                onTelemetryFrame(it, primary = (value[1].toInt() and 0xFF) == 0x10, raw = value)
            }
        }

        @Deprecated("API 33+ overload used above")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (g !== gatt) return
            @Suppress("DEPRECATION")
            val v = characteristic.value ?: return
            FrameLog.record("RX", v)
            FrameCatalog.observe(v, rx = true)
            lastFrameAtMs = System.currentTimeMillis()
            if (v.size > 6 && (v[1].toInt() and 0xFF) == 0x54) {
                servePhotoRequest(v)
            }
            decodeFrame(v, ClusterRepository.telemetry.value)?.let {
                ClusterRepository.telemetry.value = it
                onTelemetryFrame(it, primary = (v[1].toInt() and 0xFF) == 0x10, raw = v)
            }
        }
    }

    /** Phone battery percentage, or -1 when unavailable. */
    private fun phoneBatteryPct(): Int {
        val i = runCatching {
            registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return -1
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level >= 0 && scale > 0) level * 100 / scale else -1
    }

    /** Cellular signal as 0..4 bars, or -1 when unavailable. */
    @SuppressLint("MissingPermission")
    private fun phoneSignalBars(): Int {
        val allowed =
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!allowed) return 4 // phone has service; avoid sending an empty bar
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 4
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return 4
        val dbm = runCatching {
            tm.allCellInfo?.mapNotNull { it.cellSignalStrength?.dbm }?.filter { it > -120 }?.maxOrNull()
        }.getOrNull() ?: return 4
        return when {
            dbm >= -80 -> 4
            dbm >= -95 -> 3
            dbm >= -105 -> 2
            dbm >= -115 -> 1
            else -> 0
        }
    }

    /**
     * Ambient temperature for the cluster's own readout. Live weather from the
     * free API is best; otherwise the cold-start intake reading (ambient while
     * the engine is off) is a good local proxy. 0 means "unknown" on the wire.
     */
    private fun clusterAmbientTempC(): Int {
        ClusterRepository.ambientTempC.value?.let { if (it in -40..60) return it }
        val w = ClusterRepository.warmup.value
        if (w.hasEngineData && w.ambientC > 0) return w.ambientC
        val t = ClusterRepository.telemetry.value
        if (!t.ignitionOn && t.intakeTempC > 0) return t.intakeTempC
        return 0
    }

    private var lastAmbientFetchMs = 0L
    /** Weather refresh runs off the keepalive loop (see startKeepalive). */
    private var weatherRefreshJob: kotlinx.coroutines.Job? = null

    /**
     * One keepalive with the current phone values. Byte 3 stays zero so the
     * cluster never runs its own continuous alert alongside the app's timed
     * 3-4 s burst.
     */
    private suspend fun writeKeepalive(): Boolean = write(buildKeepalive(
            batteryPct = phoneBatteryPct(),
            signalBars = phoneSignalBars(),
            missedCalls = currentMissedCalls(),
            ambientTempC = clusterAmbientTempC(),
        ))

    /** Push a changed speed-alert setting to the dash without waiting 2 s. */
    fun refreshClusterSettings() {
        scope.launch { writeKeepalive() }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun readRssiQuietly() {
        runCatching { gatt?.readRemoteRssi() }
    }

    private fun startKeepalive() {
        if (keepaliveJob?.isActive == true) return
        keepaliveJob = scope.launch {
            var rebindTicks = 0
            var keepaliveErrors = 0
            var consecutiveTxFailures = 0
            while (isActive) {
              try {
                // Periodic listener rebind: OxygenOS silently unbinds the
                // notification listener after updates/kills, which stops
                // calls, messages AND navigation with no visible error.
                if (++rebindTicks % 30 == 0) rebindNotificationListener()
                // Upgrade the FGS to the location type if permission arrived
                // after promotion (no-op once applied).
                ensureLocationForegroundType()
                // Silent link death (link frozen by the OEM while the screen
                // was off, cluster powered down without a GATT callback):
                // no frames for 30s while "connected" means force a redial
                // instead of showing a stale Connected state forever.
                val staleNow = System.currentTimeMillis()
                // Silence watchdog: 30 s without a frame, or 45 s connected
                // without EVER receiving one (discovery done, keepalive
                // writing into the void - previously no rescue existed for
                // that zombie because the check required lastFrameAtMs > 0).
                val silentMs = when {
                    lastFrameAtMs > 0L -> staleNow - lastFrameAtMs
                    connectedAtMs > 0L -> staleNow - connectedAtMs
                    else -> 0L
                }
                val silentLimit = if (lastFrameAtMs > 0L) 30_000L else 45_000L
                if (connectionEstablished && silentMs > silentLimit) {
                    FrameLog.note(
                        "FRAME STALE ${silentMs / 1000}s (everReceived=${lastFrameAtMs > 0L}) - forcing reconnect")
                    recoverStalledConnect()
                    break
                }
                // Ambient temperature for the dash is fetched independently of
                // the traffic-screen toggle, so the readout still works when
                // those screens are off. Failures keep the previous value.
                // IMPORTANT: the refresh runs in its OWN coroutine, never
                // inline here. The location hunt can suspend up to 10 s and
                // the network fetch seconds more; pausing keepalive writes
                // that long every 5 minutes can exceed the cluster's BLE
                // supervision timeout and reads as a mid-ride disconnect.
                val now = System.currentTimeMillis()
                val shouldHaveNavBridge = ClusterRepository.mirroring.value &&
                    ClusterRepository.navInstruction.value != null && connectionEstablished
                if (shouldHaveNavBridge && (
                        navJob?.isActive != true ||
                            (lastNavControlAtMs > 0L && now - lastNavControlAtMs > 8_000L)
                        )
                ) {
                    FrameLog.note("NAV WATCHDOG restart bridge (job=${navJob?.isActive}, age=${now - lastNavControlAtMs}ms)")
                    navJob?.cancel()
                    navJob = null
                    navRowDirty = true
                    lastNavControlAtMs = now
                    startNavigationBridge()
                }
                if (now - lastAmbientFetchMs > 300_000L &&
                    weatherRefreshJob?.isActive != true
                ) {
                    lastAmbientFetchMs = now
                    weatherRefreshJob = scope.launch { refreshWeatherNow() }
                }
                acquireWakeLock()
                // NOTE: no mid-ride carbon re-sends here. Every 0x9C frame
                // pops the dash's social/missed-call bar, and the kg figure
                // (derived from the live economy byte) flips back and forth
                // while riding - re-sending on each flip made the social bar
                // pop continuously (rider-reported). The dash latches the
                // connect-time value; official TVS Connect likewise sends
                // carbon only on connect / voice ask, never cyclically.
                // Real phone values stop the cluster flipping between
                // "full signal / full battery" and "no signal / low battery"
                // every time our keepalive arrived with zeros.
                if (writeKeepalive()) {
                    consecutiveTxFailures = 0
                } else {
                    consecutiveTxFailures++
                }
                // Half-dead link: RX frames may still arrive while every TX
                // write is rejected (no-response writes fail silently).
                // ~16 s of straight TX failures means the dash is hearing
                // nothing - force the same clean redial as a stale RX link.
                if (ReconnectPolicy.txDead(consecutiveTxFailures)) {
                    FrameLog.note(
                        "TX DEAD x$consecutiveTxFailures - forcing reconnect")
                    recoverStalledConnect()
                    break
                }
                // Signal strength once a minute: a fading RSSI trend in
                // FrameLog is the difference between "walked away" and a
                // mystery drop, and it lands in the LINK DOWN line too.
                if (rebindTicks % 30 == 0) {
                    readRssiQuietly()
                }
                delay(2000)
              } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
              } catch (e: Exception) {
                // An unguarded escape here used to kill this job silently:
                // no keepalive, no stale watchdog, and the cluster dropped
                // the link mid-ride on its own timeout with nothing to
                // restart it. Log (throttled) and keep the loop alive.
                keepaliveErrors++
                if (keepaliveErrors == 1 || keepaliveErrors % 25 == 0) {
                    FrameLog.note("KEEPALIVE error #$keepaliveErrors: ${e.message}")
                }
              }
            }
        }
    }

    /**
     * Back up the latest odometer reading to the cloud. The RPC keeps the
     * monotonic greatest value, so a retry is harmless. After a restart the
     * throttle is seeded from the cloud value, so opening the app does not
     * re-post a reading the backend already has.
     */
    private suspend fun backupOdometerToCloud(token: String) {
        val live = ClusterRepository.telemetry.value.odometerKm
            .takeIf { it > 0 } ?: RideStore.lastReading.value.odometerKm
        val cloud = CloudGarageStore.odometerKm.value
        val reading = maxOf(live, cloud)
        if (reading <= 0.0) return
        val km = kotlin.math.round(reading).toInt()
        if (lastReportedOdoKm <= 0 && cloud > 0.0) {
            lastReportedOdoKm = kotlin.math.round(cloud).toInt()
        }
        val now = System.currentTimeMillis()
        if (!shouldReportOdo(km, lastReportedOdoKm, now, lastOdoReportAtMs)) return
        if (SupabaseClient.reportOdometer(
                JUPITER_VEHICLE, km, "cluster", token) == null
        ) {
            lastReportedOdoKm = km
            lastOdoReportAtMs = now
            // Show and back up the value the backend actually accepted.
            CloudGarageStore.adoptOdometer(km.toDouble())
        }
    }

    /** Push the current app-state JSON now (e.g. cold-start completion). */
    fun scheduleAppStateBackup() {
        scope.launch {
            val token = SupabaseClient.currentToken()
            if (!token.isNullOrBlank()) {
                // A fresh process must not push local defaults (cold-start
                // markers, greeting, settings) over the cloud copy before it
                // has restored it - that made every update look cold again.
                // The sync loop restores first, then uploads.
                if (!accountStateRestored) {
                    FrameLog.note("APP STATE BACKUP held - cloud restore first")
                    return@launch
                }
                com.jupiterconnect.sync.ParkingPhotoBackup.sync(applicationContext, token)
                val json = buildAppStateJsonSafe()
                if (json == null) {
                    FrameLog.note("APP STATE BACKUP skipped - JSON build failed")
                } else {
                    val err = SupabaseClient.uploadAppState(json, token)
                    FrameLog.note(
                        if (err == null) "APP STATE BACKUP sent"
                        else "APP STATE BACKUP failed: $err")
                }
            } else {
                FrameLog.note("APP STATE BACKUP skipped - no token")
            }
        }
    }

    /** Fire-and-forget odometer backup; at most one request in flight. */
    private fun scheduleOdometerBackup() {
        if (odoBackupJob?.isActive == true) return
        odoBackupJob = scope.launch {
            val token = SupabaseClient.currentToken()
            if (!token.isNullOrBlank()) backupOdometerToCloud(token)
            odoBackupJob = null
        }
    }

    /**
     * Sync with the cloud: push rides (including graphs) and the one JSON
     * document of settings/counters, pull live garage data from Meridian, and
     * report the cluster odometer. Runs at a slow cadence while parked so
     * sign-in without a bike still syncs.
     */
    private fun startRideSync(force: Boolean = false) {
        if (syncJob?.isActive == true) return
        if (!force && !ClusterRepository.autoSyncEnabled.value) return
        syncJob = scope.launch {
            var riderNameRestored = false
            var syncFailed = false
            while (isActive) {
                // Offline-first: skip every network call while there is no link,
                // keeping local ride/fuel data and the last good cache on screen.
                // NET_CAPABILITY_INTERNET is enough: some networks never set
                // VALIDATED, which used to pause sync forever even though REST
                // worked. Request failures are already caught below.
                if (!online || !isOnlineNow()) {
                    online = false
                    CloudGarageStore.markOffline()
                    delay(10_000L)
                    continue
                }
                runCatching {
                    val token = SupabaseClient.currentToken()
                    if (!token.isNullOrBlank()) {
                        syncFailed = false
                        // Pull on every pass, not just the first one: rides
                        // added to the cloud on another device must appear here
                        // too. Local rides win on a clash, and only rows taken
                        // from the cloud are marked synced, so this is safe to
                        // repeat. The status always reports the cloud count so
                        // a success with zero new rows also clears a past error.
                        val pull = restoreRidesFromCloud(token)
                        if (pull == null) {
                            syncFailed = true
                            RideStore.setRestoreStatus(
                                "Restore failed: ${SupabaseClient.lastError ?: "unknown"}")
                        } else {
                            val pending = RideStore.unsyncedRides().size
                            RideStore.setRestoreStatus(
                                "Cloud: ${pull.cloudCount} rides · " +
                                    (if (pull.added > 0) "restored ${pull.added}" else "up to date") +
                                    " · $pending pending")
                        }
                        // A failed upload stays queued for the next pass.
                        if (uploadPendingRides() != null) syncFailed = true
                        // Fuel, service records and odometer are read-only here.
                        CloudGarageStore.pull(token)
                        if (!riderNameRestored) {
                            // Only mark done when the download actually
                            // succeeded: one transient failure used to stop
                            // every later restore (and hold every upload) for
                            // the rest of the process.
                            riderNameRestored = restoreAccountStateFromCloud(token)
                        }
                        checkServiceReminder()
                        backupOdometerToCloud(token)
                        com.jupiterconnect.sync.ParkingPhotoBackup.sync(applicationContext, token)
                        // App-state (settings + counters + cold-start + parked
                        // + fuel/odo). Never upload before the cloud document
                        // has been read, and never replace it with an empty
                        // object if JSON construction failed.
                        var appStateError: String? =
                            if (accountStateRestored) null else "restore pending"
                        if (!accountStateRestored) {
                            FrameLog.note("APP STATE SYNC held - restore did not succeed")
                        } else {
                            val appStateJson = buildAppStateJsonSafe()
                            if (appStateJson == null) {
                                appStateError = "JSON build failed"
                                syncFailed = true
                                FrameLog.note("APP STATE SYNC failed - JSON build")
                            } else {
                                appStateError = SupabaseClient.uploadAppState(appStateJson, token)
                                if (appStateError != null) {
                                    syncFailed = true
                                    FrameLog.note("APP STATE SYNC failed: $appStateError")
                                }
                            }
                        }
                        // Signals: restore once per session, upload only when the
                        // local store changed. A missing table (migration 0003 not
                        // applied) just logs - it never fails the whole sync.
                        if (!signalRestored) {
                            val restored = restoreSignalsFromCloud(token)
                            if (restored == null) {
                                // Cloud copy not pulled (offline/token/table):
                                // uploading now would overwrite it with a
                                // local document that may be missing rows.
                                FrameLog.note("SIGNAL SYNC restore failed - upload held")
                            } else {
                                signalRestored = true
                                FrameLog.note("SIGNAL SYNC restore $restored new rows")
                            }
                        }
                        if (signalRestored &&
                            SignalRepository.version != lastSignalUploadVersion) {
                            val signalDoc = SignalRepository.exportDocument()
                            SignalSnapshot.save(applicationContext, signalDoc)
                            val signalError = SupabaseClient.uploadSignalData(
                                signalDoc, token)
                            if (signalError == null) {
                                lastSignalUploadVersion = SignalRepository.version
                            } else {
                                FrameLog.note("SIGNAL SYNC upload failed: $signalError")
                            }
                        }
                        val syncOk = appStateError == null && !syncFailed
                        ClusterRepository.setSyncStatus(
                            if (syncOk) {
                                "Cloud sync OK · " + java.text.SimpleDateFormat(
                                    "HH:mm", java.util.Locale.US)
                                    .apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata") }
                                    .format(java.util.Date()) + " IST"
                            } else {
                                "Cloud sync issue: ${appStateError ?: SupabaseClient.lastError ?: "retrying"}"
                            })
                        // A successful sync may have restored newer rides; push
                        // them to the widget once, with no polling.
                        if (syncOk) WidgetUpdater.refresh(this@ClusterService)
                    } else {
                        ClusterRepository.setSyncStatus(
                            if (SupabaseClient.isSignedIn()) "Cloud sync: retrying…"
                            else "Cloud sync: sign in to sync")
                    }
                }.onFailure {
                    // Tapping Sync again cancels the previous pass on purpose.
                    // That cancellation is not a cloud failure: showing
                    // "StandaloneCoroutine was cancelled" made the status look
                    // broken even though the new pass succeeded.
                    if (it is CancellationException) return@onFailure
                    syncFailed = true
                    FrameLog.note("SYNC skipped: ${it.message?.take(80) ?: "error"}")
                    ClusterRepository.setSyncStatus(
                        "Cloud sync error: ${it.message?.take(80) ?: "unknown"}")
                }
                // Full backup every five minutes. A ride waiting to upload, or
                // a pass that failed (e.g. DNS was not answering yet), retries
                // in 30 s so a transient network failure cannot hide the cloud
                // ride history until the next five-minute cycle.
                val pendingRides = RideStore.unsyncedRides().size
                // Fast retry on failure/pending; otherwise the full backup
                // cadence. Auto sync OFF cancels this loop; manual Sync still
                // runs a single forced pass.
                if (!ClusterRepository.autoSyncEnabled.value) break
                delay(if (pendingRides > 0 || syncFailed) 30_000L else 300_000L)
            }
            syncJob = null
        }
    }

    /** Manual Sync / sync-on-open: cancel any current loop and run one pass now. */
    fun requestSyncNow() {
        val now = System.currentTimeMillis()
        if (now - lastManualSyncMs < 3_000L) return
        lastManualSyncMs = now
        scope.launch {
            // Wait for the current pass to unwind so its `syncJob = null` can't
            // clear the job we're about to start.
            runCatching { syncJob?.cancelAndJoin() }
            syncJob = null
            startRideSync(force = true)
        }
    }

    fun cancelRideSync() {
        syncJob?.cancel()
        syncJob = null
        ClusterRepository.setSyncStatus("Auto sync off · tap Sync to sync once")
    }

    /** Never let a bad number abort app-state sync; org.json throws on NaN. */
    private fun buildAppStateJsonSafe(): JSONObject? =
        runCatching { sanitizeNonFinite(buildAppStateJson()) }.getOrNull()

    private fun sanitizeNonFinite(o: JSONObject): JSONObject {
        val keys = o.keys().asSequence().toList()
        for (k in keys) {
            when (val v = o.opt(k)) {
                is Double -> if (v.isNaN() || v.isInfinite()) o.put(k, JSONObject.NULL)
                is Float -> if (v.isNaN() || v.isInfinite()) o.put(k, JSONObject.NULL)
                is JSONObject -> sanitizeNonFinite(v)
            }
        }
        return o
    }

    /** Settings, cumulative counters and last-known readings sent as JSONB. */
    private fun buildAppStateJson(): JSONObject {
        val o = JSONObject()
        o.put("carbon_seconds", RideStore.issSavedSeconds.value)
        o.put("all_time_top_kmh", RideStore.allTimeTopSpeed.value)
        val last = RideStore.lastReading.value
        o.put("odometer_km", last.odometerKm)
        o.put("fuel_bars", last.fuelBars)
        o.put("range_km", last.distanceToEmptyKm)
        o.put("economy_kmpl", last.averageFuelEconomy)
        o.put("battery_voltage", last.batteryVoltage)
        o.put("engine_temp_c", last.engineTempC)
        o.put("last_seen_ms", RideStore.lastSeenMs.value)
        RideStore.parkedLocation.value?.let { p ->
            o.put("parked_lat", p.lat)
            o.put("parked_lng", p.lng)
            o.put("parked_at_ms", p.atMs)
            o.put("parked_accuracy_m", p.accuracyM.toDouble())
            o.put("parked_approximate", p.approximate)
        }
        ParkingRepository.spot.value?.let { p ->
            o.put("parking_note", p.note)
            o.put("parking_reminder_at_ms", p.reminderAtMs)
            o.put("parking_extras_updated_at", p.extrasUpdatedAtMs)
        }
        o.put("parking_photo_path",
            com.jupiterconnect.sync.ParkingPhotoBackup.cachedCloudPath(applicationContext))
        o.put("navigation_mirroring", ClusterRepository.mirroring.value)
        o.put("phone_mirroring", ClusterRepository.phoneMirroring.value)
        // Greeting travels with the account so an app update never loses it.
        o.put("rider_name", ClusterRepository.riderName.value.trim())
        o.put("rider_name_on", ClusterRepository.riderNameEnabled.value)
        // Daily cold-start state travels with the account so an update cannot
        // make the scooter look cold again and re-show READY TO GO.
        o.put("warmup_last_run_ms", RideStore.warmupLastRunMs)
        o.put("warmup_completed_day", RideStore.warmupCompletedDay)
        o.put("cold_start_count", ColdStartStore.totalCount)
        o.put("cold_start_events", ColdStartStore.exportJson())
        warmupNoticePrefs().getString("last_day", null)?.let {
            o.put("warmup_notice_day", it)
        }
        o.put("high_speed_alert", ClusterRepository.highSpeedAlert.value)
        o.put("high_speed_limit", ClusterRepository.highSpeedAlertSpeed.value)
        o.put("high_speed_alert_at", ClusterRepository.speedAlertLocalAt())
        o.put("high_speed_auto", ClusterRepository.highSpeedAlertAuto.value)
        // Display brightness/settings + voice brightness travel with the
        // account too: an update must never reset them to defaults (and
        // then upload those defaults over the cloud copy).
        o.put("brightness", ClusterRepository.brightness.value)
        o.put("brightness_auto", ClusterRepository.brightnessAuto.value)
        val appliedNow = ClusterRepository.appliedSettings.value
        o.put("illumination", appliedNow.illumination)
        o.put("tsl", appliedNow.tsl)
        o.put("regen", appliedNow.regen)
        o.put("ride_mode", appliedNow.rideMode)
        // Personal analytics travel with the account so a reinstall keeps the
        // same numbers. They are recomputed locally too, but the cloud copy
        // makes the values auditable and available before rides are restored.
        o.put("personal_eta_factor", RideAnalytics.personalEtaFactor(
            RideStore.navEtaSamples(), RideStore.rides.value))
        // The raw samples travel too: only the derived factor was uploaded
        // before, so a reinstall reset Personal ETA to 0 of 5 for good.
        o.put("nav_eta_samples",
            RideStore.serializeNavEtaSamples(RideStore.navEtaSamples()))
        o.put("nav_eta_samples_updated_at", RideStore.navEtaSamplesUpdatedAtMs)
        o.put("analytics_baseline_ms", RideStore.analyticsBaselineMs)
        RideAnalytics.mileageTrend(FuelLogStore.fills.value)?.let { t ->
            o.put("mileage_ewma", t.ewma)
            o.put("mileage_mean", t.mean)
            o.put("mileage_sd", t.sd)
            o.put("mileage_latest", t.latest)
            o.put("mileage_low", t.low)
            o.put("mileage_high", t.high)
            o.put("mileage_drop", t.drop)
            o.put("mileage_samples", t.samples)
        }
        RideStore.rides.value.firstOrNull()?.let { ride ->
            val eco = RideAnalytics.ecoScore(ride)
            o.put("eco_score", eco.score)
            o.put("eco_hard_launches", eco.hardLaunches)
            o.put("eco_heavy_throttle", eco.heavyThrottleShare)
            o.put("eco_idle_share", eco.idleShare)
            o.put("eco_high_rpm", eco.highRpm)
            o.put("eco_samples", eco.samples)
            val ecoSaver = EcoSaverStore.snapshot()
            o.put("eco_saver_seconds", ecoSaver.seconds)
            o.put("eco_saver_km", ecoSaver.km)
            o.put("eco_saver_litres", ecoSaver.litresSaved)
        }
        // Monthly bars, odometer and fuel metrics travel with the account too,
        // so a reinstall shows the same numbers before the raw rows are pulled.
        val liveKm = if (last.odometerKm > 0) last.odometerKm
            else CloudGarageStore.odometerKm.value
        val monthly = monthlyDistanceKm(
            rides = RideStore.rides.value,
            fuelMonths = FuelLogStore.monthly(),
            currentOdometerKm = liveKm,
            nowMs = System.currentTimeMillis(),
            lastRideOdoKm = RideStore.lastRideOdoKm,
            monthOdoBaseKey = RideStore.monthOdoBaseKey,
            monthOdoBaseKm = RideStore.monthOdoBaseKm,
        )
        val monthlyJson = JSONObject()
        monthly.forEach { (key, km) -> monthlyJson.put(key.toString(), km) }
        o.put("monthly_km", monthlyJson)
        o.put("cloud_odometer_km", CloudGarageStore.odometerKm.value)
        val fills = FuelLogStore.fills.value
        val lifetimeKm = fills.sumOf { it.distanceKm }
        val liters = fills.sumOf { it.liters }
        o.put("lifetime_km", lifetimeKm)
        o.put("lifetime_liters", liters)
        o.put("lifetime_mileage_kmpl",
            if (liters > 0) lifetimeKm / liters else 0.0)
        o.put("carbon_estimate_kg", RideStore.carbonSavedKg)
        EcoSaverStore.snapshot().let { eco ->
            o.put("eco_saver_seconds", eco.seconds)
            o.put("eco_saver_km", eco.km)
            o.put("eco_saver_litres", eco.litresSaved)
        }
        o.put("service_interval_km", SERVICE_INTERVAL_KM)
        o.put("service_reminder_from_km", SERVICE_REMINDER_FROM_KM)
        o.put("service_reminder_step_km", SERVICE_REMINDER_STEP_KM)
        o.put(com.jupiterconnect.sync.CloudPrefs.BUNDLE_KEY,
            com.jupiterconnect.sync.CloudPrefs.export(applicationContext))
        return o
    }

    /**
     * navigation bridge: one instruction in, two cluster frames out.
     * The control frame is a liveness signal, so it is re-sent every 1.5 s
     * for as long as a route is active. The text row alternates nothing -
     * the cluster renders distance itself from the control frame - except
     * roundabout exits, whose text toggles EXIT line <-> ROUNDABOUT.
     */
    private fun startNavigationBridge() {
        if (navJob?.isActive == true) return
        navJob = scope.launch {
            var lastReply: String? = null
            var lastIncidentShown: String? = null
            val roundaboutAlt = com.jupiterconnect.nav.RoundaboutAlternator()
            val distanceTracker = com.jupiterconnect.nav.ManeuverDistanceTracker()
            var pagerSource = ""
            var pagerPages = emptyList<String>()
            var pageIndex = 0
            var pageStartedAt = 0L
            var lastControlAt = 0L
            var lastControlKey = ""
            var lastTickAt = System.currentTimeMillis()
            while (isActive) {
              try {
                val loopNow = System.currentTimeMillis()
                lastTickAt = loopNow
                // Personal correction from real rides; neutral until 5 rides
                // carry a Maps ETA, and always bounded.
                val etaFactor = RideAnalytics.personalEtaFactor(
                    RideStore.navEtaSamples(), RideStore.rides.value)
                // A voice reply owns the cluster text row even when no route is
                // active, so answers appear on the bike and not only on the phone.
                val reply = ClusterRepository.currentReplyText()
                // The over-speed alert burst owns the text area while it runs:
                // writing the nav text then would replace the alert before it
                // is read. The control frame below still keeps the map alive.
                val alertActive = speedAlertBurst
                // A call/message card owns the text area while it shows. Keep
                // the control frame flowing, skip the text row, and mark the row
                // dirty so it is blank-released before the nav text returns.
                val phoneActive = phoneEventJob?.isActive == true
                // While approaching a learned signal the countdown owns the
                // text row - it is the one thing the rider needs at a glance.
                val signal = if (!alertActive && reply == null && !phoneActive)
                    signalLineText(System.currentTimeMillis()) else null
                if (signal == null && signalWasShown) {
                    // Release the latched countdown so the next text is not
                    // ignored as an identical rewrite.
                    write(buildNavText(""))
                    signalWasShown = false
                    lastSignalText = ""
                    navRowDirty = true
                }
                // No-navigation signal card: release it once the junction
                // is passed - but never blank over a live phone card or the
                // speed-alert burst, which own the rows right now.
                if (signal == null && !phoneActive && !alertActive) {
                    stopSignalCard()
                }
                if (reply != null && !alertActive && !phoneActive) write(buildNavText(reply))
                // The reply owned the row; release it once it expires so the
                // nav text is not ignored as an identical rewrite.
                if (lastReply != null && reply == null) navRowDirty = true
                lastReply = reply
                val navStep = if (ClusterRepository.mirroring.value)
                    ClusterRepository.navInstruction.value else null
                if (navStep != null) {
                    // Real navigation owns the countdown row now; a card
                    // opened moments earlier without nav must not linger.
                    if (!phoneActive && !alertActive) stopSignalCard()
                    navStep.let { step ->
                        // Navigation often starts after the BLE link, when
                        // the ride's Maps ETA was already frozen at -1: capture
                        // the first ETA seen live so the ride still counts
                        // toward the personal-ETA calibration.
                        RideStore.captureMapsEtaForActiveRide(step.etaMinutes)
                        val nowMs = System.currentTimeMillis()
                        val maneuverKey = "${step.pictogram}|${step.title}|${step.street}"
                        val rawDistance = step.distanceMeters.takeIf { it >= 0 }
                        distanceTracker.onObservation(rawDistance, maneuverKey, nowMs)
                        val speedKmh = ClusterRepository.telemetry.value.speedKmh
                        val distance = distanceTracker.advance(speedKmh, nowMs)
                        val remaining = step.remainingMeters.coerceAtLeast(0)
                        val eta = if (step.etaMinutes > 0)
                            RideAnalytics.adjustedEta(step.etaMinutes, etaFactor)
                        else step.etaMinutes
                        val line = step.displayLine
                        // Roundabout exits always show the exit number; the
                        // alternator retained its API but no longer hides the
                        // exit behind the bare ROUNDABOUT word.
                        val shownLine = roundaboutAlt.shownLine(line, nowMs)
                        if (shownLine != pagerSource) {
                            pagerSource = shownLine
                            pagerPages = com.jupiterconnect.nav.TextPager.pages(shownLine)
                            pageIndex = 0
                            pageStartedAt = nowMs
                        }
                        val pagedLine = com.jupiterconnect.nav.TextPager.pageAt(
                            pagerPages, nowMs - pageStartedAt) ?: shownLine.take(17)
                        // Google-published incidents get one 4 s slot per 16 s.
                        // Signal countdown still outranks them (handled below).
                        val incidentSlot = nowMs / 4_000L
                        val incidents = step.incidents
                        val incident = if (incidents.isNotEmpty() && incidentSlot % 4L == 0L) {
                            incidents[(incidentSlot / 4L).toInt().mod(incidents.size)]
                        } else null
                        if (incident != lastIncidentShown) navRowDirty = true
                        lastIncidentShown = incident
                        val controlDue = navRowDirty ||
                            maneuverKey != lastControlKey ||
                            nowMs - lastControlAt >= 900L
                        // During the overspeed burst the alert owns both the
                        // text row and nav-assist bar; fireSpeedAlert() has
                        // already sent nav-off. Calls keep 0x4E alive but do
                        // not write 0x4F (the genuine 0x43 caller card owns
                        // the bottom area).
                        if (!alertActive && controlDue) {
                            write(buildNavControl(
                                distance,
                                eta,
                                remaining,
                                step.pictogram,
                                lines = if (pagerPages.size > 1) 2 else 1,
                            ))
                            lastControlAt = nowMs
                            lastNavControlAtMs = nowMs
                            lastControlKey = maneuverKey
                        }
                        when {
                            alertActive -> navRowDirty = true
                            reply != null -> Unit
                            signal != null -> writeSignalRow(signal.text, signal.secondsLeft)
                            phoneActive -> navRowDirty = true
                            else -> {
                                val textToSend = incident ?: pagedLine
                                if (navRowDirty) {
                                    write(buildNavText(""))
                                    delay(80L)
                                    navRowDirty = false
                                }
                                write(buildNavText(textToSend))
                            }
                        }
                    }
                } else {
                    // Route ended or mirroring off: the next roundabout
                    // starts its alternation from the exit line again.
                    roundaboutAlt.reset()
                    distanceTracker.reset()
                    pagerSource = ""
                    pagerPages = emptyList()
                    pageIndex = 0
                    lastControlKey = ""
                    if (signal != null) {
                        // No route owns the dash: a dummy navigation shows
                        // the same phase seconds in the same place as Maps on.
                        startSignalCardJob(signal)
                    }
                }
                delay(500L)
              } catch (ce: kotlinx.coroutines.CancellationException) {
                  throw ce
              } catch (e: Exception) {
                  FrameLog.note("NAV bridge error: ${e.message?.take(80)}")
                  delay(500L)
              }
            }
        }
    }

    /** One cluster countdown: header text, direction cycle and its junction. */
    private data class SignalDisplay(
        val text: String,
        val secondsLeft: Int,
        val junctionId: String,
        val junctionName: String,
        val directions: String,
    )

    private fun logSignalState(key: String, msg: String) {
        if (key == lastSignalLogKey) return
        lastSignalLogKey = key
        FrameLog.note(msg)
    }

    /**
     * When the held fix is too stale to trust a 500 m entry, hunt a fresh
     * one (fused first - it delivers screen-off under the location FGS
     * type where the plain stream goes silent). Throttled: the countdown
     * loops every ~1.5 s and must not hunt continuously.
     */
    private fun maybeHuntSignalFix(nowMs: Long) {
        val fixAgeMs = if (liveFixTimeMs > 0L) nowMs - liveFixTimeMs
            else nowMs - liveFixAtMs
        if (fixAgeMs < 15_000L) return
        if (nowMs - lastSignalHuntAtMs < 20_000L) return
        lastSignalHuntAtMs = nowMs
        scope.launch { runCatching { huntFreshLocation(8_000L) } }
    }

    /**
     * Compact countdown for the next learned signal, or null when none is
     * near or the model is not confident. Runs on the nav bridge's loop.
     *
     * The freshest fix wins: provider caches (passive = Maps' own fixes
     * while navigating) are adopted first, because our 2 s stream can be
     * throttled to silence screen-off, which used to hide the whole
     * approach. Every refusal is logged once per state change so the
     * frame log shows exactly why a ride displayed nothing.
     */
    private fun signalLineText(nowMs: Long): SignalDisplay? {
        refreshLiveLocationNow()
        val fix = liveLatLng
        if (fix == null) {
            logSignalState("nofix", "SIGNAL cluster: no live fix")
            return null
        }
        val within = SignalRepository.junctionsWithin(fix.first, fix.second, 500.0)
        // TNGOS and IRDAI sit ~170 m apart on the same road. Project onto
        // the travel heading so the NEXT signal ahead wins, never a farther
        // junction that merely happens to have a model for this compass side.
        val chosen = SignalJunctionSelector.select(
            fix.first, fix.second, lastBearingDeg, within,
            eligible = { j, d -> signalApproachEligible(j.id, d, nowMs) },
            currentJunctionId = signalCardJunctionId,
        )
        if (chosen == null) {
            val held = within.firstOrNull()
            if (held == null) {
                logSignalState("far", "SIGNAL cluster: no junction within 500m")
                maybeHuntSignalFix(nowMs)
            } else {
                logSignalState("held:${held.id}",
                    "SIGNAL cluster: ${held.name} held (passed, parked or off heading)")
            }
            return null
        }
        val fixAgeMs = if (liveFixTimeMs > 0L) nowMs - liveFixTimeMs
            else nowMs - liveFixAtMs
        if (fixAgeMs > 90_000L) {
            logSignalState("stale:${chosen.id}",
                "SIGNAL cluster: stale fix ${fixAgeMs / 1000}s at ${chosen.name}")
            maybeHuntSignalFix(nowMs)
            return null
        }
        val side = Side.of(lastBearingDeg)
        val navManeuver = ClusterRepository.navInstruction.value
        val turnKind = com.jupiterconnect.nav.SignalMovementPolicy.classify(
            navManeuver?.title, navManeuver?.pictogram)
        val movement = when (turnKind) {
            com.jupiterconnect.nav.SignalTurnKind.LEFT,
            com.jupiterconnect.nav.SignalTurnKind.SLIGHT_LEFT -> Movement.LEFT
            com.jupiterconnect.nav.SignalTurnKind.RIGHT,
            com.jupiterconnect.nav.SignalTurnKind.SLIGHT_RIGHT -> Movement.RIGHT
            com.jupiterconnect.nav.SignalTurnKind.STRAIGHT,
            com.jupiterconnect.nav.SignalTurnKind.FREE_LEFT -> Movement.STRAIGHT
            else -> Movement.UNKNOWN
        }
        // Junction-arbitrated prediction: never GREEN here while a sibling
        // approach at the SAME junction owns the green.
        val models = SignalRepository.modelsFor(chosen.id, nowMs, movement)
        val p = predictForSide(models, side, nowMs)
        if (turnKind == com.jupiterconnect.nav.SignalTurnKind.FREE_LEFT) {
            val header = com.jupiterconnect.nav.SignalMovementPolicy.header(
                turnKind, p?.phase?.name, p?.secondsLeft ?: 0)
            logSignalState("freeleft:${chosen.id}:$side",
                "SIGNAL cluster: free-left ${chosen.name} model=${p != null}")
            return SignalDisplay(
                header,
                p?.secondsLeft ?: 0, chosen.id, chosen.name,
                SignalCardPlan.directionLine(models, nowMs, chosen.missingSide),
            )
        }
        if (p != null) {
            val header = com.jupiterconnect.nav.SignalMovementPolicy.header(
                turnKind, p.phase.name, p.secondsLeft)
                .ifBlank { SignalCardPlan.header(p.phase, p.secondsLeft) }
            logSignalState("show:${chosen.id}:$side:$turnKind",
                "SIGNAL cluster: showing ${chosen.name} $side $turnKind ${p.phase} ${p.secondsLeft}s")
            return SignalDisplay(
                header,
                p.secondsLeft, chosen.id, chosen.name,
                SignalCardPlan.directionLine(models, nowMs, chosen.missingSide),
            )
        }
        logSignalState("nomodel:${chosen.id}:$side:$turnKind",
            "SIGNAL cluster: no model ${chosen.name} side=$side " +
                "bearing=${lastBearingDeg.toInt()} modelled=${models.keys}")
        return null
    }

    /**
     * True while the rider is still approaching junction [id]. The countdown
     * must not linger once the junction was passed (the distance grew past
     * the closest point seen) or while idling far from it (parked inside the
     * radius for minutes). State resets after a minute without a sighting so
     * every visit starts a fresh approach; a red light keeps the card because
     * it is close (under 200 m) even when standing still.
     */
    private fun signalApproachEligible(id: String, d: Double, nowMs: Long): Boolean {
        signalApproachLifecycle.resetForRide(RideStore.activeRideStartMs())
        return signalApproachLifecycle.eligible(id, d, nowMs)
    }

    /**
     * Write the countdown row. The seconds count down continuously on the
     * cluster (never a static value): at most one write per second, with the
     * blank before the text releasing the row - the dash latches the first
     * text of a pair.
     */
    private suspend fun writeSignalRow(text: String, secondsLeft: Int) {
        val now = System.currentTimeMillis()
        if (text == lastSignalText) return
        if (now - lastSignalWriteAt < 1_000L) return
        write(buildNavText(""))
        delay(120L)
        write(buildNavText(text.take(com.jupiterconnect.nav.NavScroll.WIDTH)))
        lastSignalText = text
        lastSignalWriteAt = now
        signalWasShown = true
    }

    /**
     * No-navigation signal countdown via a DUMMY navigation: while no route is
     * active and the rider approaches a learned junction, send the same 0x4E
     * control/0x4F text frames real navigation uses so the seconds appear in
     * the exact place they do with Maps on. [writeSignalRow] is unchanged and
     * shared by both paths, so the timing is byte-identical.
     *
     * A real route always wins: starting Maps navigation cancels this job at
     * once, and this job refuses to run while a route is active, so it can
     * never disturb signal timing during navigation.
     */
    private fun startSignalCardJob(first: SignalDisplay) {
        if (signalCardJob?.isActive == true) return
        if (navActiveNow()) return
        signalCardShown = true
        signalCardJunctionId = first.junctionId
        FrameLog.note("SIGNAL DUMMY NAV open ${first.junctionId} ${first.text}")
        signalCardJob = scope.launch {
            val me = coroutineContext[Job]
            var repeatMs = 1_500L
            var exitReason = "approach ended"
            try {
                while (isActive) {
                    if (navActiveNow()) {
                        exitReason = "real navigation took over"
                        break
                    }
                    if (phoneEventJob?.isActive == true) {
                        exitReason = "phone card"
                        break
                    }
                    if (speedAlertBurst) {
                        exitReason = "speed alert"
                        break
                    }
                    val fresh = signalLineText(System.currentTimeMillis())
                    if (fresh == null) {
                        exitReason = "no prediction"
                        break
                    }
                    if (fresh.junctionId != signalCardJunctionId) {
                        signalCardJunctionId = fresh.junctionId
                        FrameLog.note("SIGNAL DUMMY NAV junction ${fresh.junctionId}")
                    }
                    // Same 0x4E control frame as real navigation (straight
                    // arrow, zero distance) keeps the dash in nav-assist mode.
                    val ok = write(buildNavControl(
                        0, 0, 0, com.jupiterconnect.nav.Pictograms.CONTINUE_STRAIGHT))
                    writeSignalRow(fresh.text, fresh.secondsLeft)
                    repeatMs = if (ok) 1_500L else (repeatMs * 2).coerceAtMost(3_000L)
                    delay(repeatMs)
                }
            } finally {
                FrameLog.note("SIGNAL DUMMY NAV exit $exitReason")
                withContext(NonCancellable) {
                    if (phoneEventJob?.isActive != true && !speedAlertBurst &&
                        !navActiveNow()
                    ) {
                        runCatching {
                            write(buildNavText(""))
                            delay(120L)
                            write(buildNavOffFrame())
                        }
                    } else {
                        navRowDirty = true
                    }
                }
                signalCardShown = false
                signalCardJunctionId = ""
                if (signalCardJob === me) signalCardJob = null
            }
        }
    }

    /** 0x4E with the navigating flag cleared: leave dummy-navigation mode. */
    private fun buildNavOffFrame(): ByteArray = ByteArray(20).apply {
        this[0] = 0x5A
        this[1] = OutboundId.NAVIGATION_CONTROL.toByte()
        this[11] = 0
        this[19] = 0xFF.toByte()
    }

    /** End the dummy-navigation signal job; its cleanup releases the nav row. */
    private fun stopSignalCard() {
        signalCardJob?.cancel()
        signalCardJob = null
    }

    /** Cluster media buttons (0x6B byte 2) drive Android's media session. */
    private fun startMediaKeyBridge() {
        if (mediaKeyJob?.isActive == true) return
        mediaKeyJob = scope.launch {
            var last = 0
            ClusterRepository.telemetry.collect { t ->
                val key = t.mediaKey
                if (key == 0) {
                    last = 0
                } else if (key != last) {
                    last = key
                    dispatchMediaKey(key)
                }
            }
        }
    }

    private fun dispatchMediaKey(key: Int) {
        val code = when (key) {
            0 -> KeyEvent.KEYCODE_MEDIA_PLAY
            1 -> KeyEvent.KEYCODE_MEDIA_PAUSE
            2 -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            3 -> KeyEvent.KEYCODE_MEDIA_NEXT
            4 -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            5 -> KeyEvent.KEYCODE_VOLUME_UP
            6 -> KeyEvent.KEYCODE_VOLUME_DOWN
            else -> return
        }
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    /**
     * All timed-fix evidence currently available: the live stream's latest
     * fix plus each provider's last-known (passive included - Maps and other
     * apps refresh it while navigating, which rescues weather when our own
     * stream is throttled screen-off).
     */
    @SuppressLint("MissingPermission")
    private fun locationCandidates(): List<LocationEvidence> {
        val out = mutableListOf<LocationEvidence>()
        liveLatLng?.let { live ->
            if (liveFixTimeMs > 0L) {
                out += LocationEvidence(
                    live.first, live.second, liveFixTimeMs, gpsAccuracyM, "live")
            }
        }
        if (hasLocationPermission()) {
            val manager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (manager != null) {
                val providers = listOf(
                    LocationManager.GPS_PROVIDER to "gps",
                    LocationManager.NETWORK_PROVIDER to "network",
                    LocationManager.PASSIVE_PROVIDER to "passive",
                )
                for ((provider, source) in providers) {
                    val l = runCatching { manager.getLastKnownLocation(provider) }
                        .getOrNull() ?: continue
                    if (l.time > 0L) {
                        out += LocationEvidence(
                            l.latitude, l.longitude, l.time, l.accuracy, source,
                            bearingDeg = if (l.hasBearing()) l.bearing else -1f,
                            speedMps = if (l.hasSpeed()) l.speed else -1f)
                    }
                }
            }
        }
        return out
    }

    /** Adopt the newest provider-cached fix if it is newer than the live one. */
    private fun refreshLiveLocationNow() {
        val freshest = locationCandidates()
            .filter { it.source != "live" }
            .maxByOrNull { it.fixTimeMs }
            ?: return
        // Never let a provider cache older than the live stream rewind the
        // rider to the ride's starting point (the old code adopted it anyway
        // and stamped it "just received", pinning weather to one place).
        if (freshest.fixTimeMs <= liveFixTimeMs) return
        val prev = liveLatLng
        liveLatLng = freshest.lat to freshest.lon
        liveFixTimeMs = freshest.fixTimeMs
        liveFixAtMs = System.currentTimeMillis()
        gpsAccuracyM = freshest.accuracyM
        updateBearing(prev, freshest.lat, freshest.lon,
            freshest.bearingDeg, freshest.speedMps)
    }

    /**
     * One 5-minute weather refresh: hunt for a newer fix, resolve the
     * rider's current spot, fetch. Runs in its own coroutine so the hunt's
     * up-to-10 s wait and the network fetch never pause keepalive writes
     * (a >10 s keepalive gap can trip the cluster's BLE supervision
     * timeout and presents as a mid-ride disconnect).
     */
    private suspend fun refreshWeatherNow() {
        try {
            // Screen-off delivery can silently stop mid-ride (OEM
            // throttling, missing FGS location type), which used to pin
            // weather to the ride-start point because caches froze too.
            huntFreshLocation()
            val spot = resolveWeatherSpot()
            val now = System.currentTimeMillis()
            val ageMin = if (spot.fixTimeMs > 0L)
                (now - spot.fixTimeMs) / 60_000L else -1L
            FrameLog.note(
                "WEATHER src=${spot.source} fixAgeMin=$ageMin " +
                    "lat=${"%.4f".format(spot.lat)} lon=${"%.4f".format(spot.lon)} " +
                    "acc=${spot.accuracyM.toInt()}m")
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { TrafficClient.weather(spot.lat, spot.lon) }.getOrNull()
            }?.let {
                // A single fetch feeds both the right-side ambient
                // readout and the full "20 C OVERCAST" weather screen.
                ClusterRepository.weather.value = it
                ClusterRepository.ambientTempC.value = it.tempC
                FrameLog.note("WEATHER fetched ${it.tempC}C ${it.desc}")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            FrameLog.note("WEATHER refresh failed: ${e.message}")
        }
    }

    /** One-shot fused fix (the provider Maps itself uses); null when unavailable. */
    @SuppressLint("MissingPermission")
    private suspend fun fusedCurrentLocation(): Location? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (!hasLocationPermission()) return null
        val client = com.google.android.gms.location.LocationServices
            .getFusedLocationProviderClient(this)
        return withTimeoutOrNull(12_000L) {
            suspendCancellableCoroutine { cont ->
                val task = runCatching {
                    client.getCurrentLocation(
                        com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, null)
                }.getOrNull()
                if (task == null) {
                    if (cont.isActive) cont.resume(null)
                    return@suspendCancellableCoroutine
                }
                task.addOnSuccessListener { loc ->
                    if (cont.isActive) cont.resume(loc)
                }
                task.addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    /**
     * Actively hunt for a fix NEWER than the one already held (up to ~10 s):
     * the provider caches and even a registered stream can go silent
     * screen-off on aggressive OEMs, in which case only a fresh request
     * (with the FGS location type held) produces a current point. Exits as
     * soon as a newer fix lands; on timeout the newest evidence gathered
     * by [WeatherLocationPicker] still applies.
     */
    @SuppressLint("MissingPermission")
    private suspend fun huntFreshLocation(timeoutMs: Long = 10_000L) {
        if (!hasLocationPermission()) return
        val manager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val huntStartFixMs = liveFixTimeMs
        // Fused first: on many OEMs the plain LocationManager stream and
        // provider caches freeze screen-off (weather pinned to the ride's
        // starting point), while the fused provider still delivers under
        // the location foreground-service type.
        val fused = fusedCurrentLocation()
        if (fused != null && fused.time > huntStartFixMs) {
            val prev = liveLatLng
            liveLatLng = fused.latitude to fused.longitude
            liveFixTimeMs = fused.time
            liveFixAtMs = System.currentTimeMillis()
            if (fused.hasAccuracy()) gpsAccuracyM = fused.accuracy
            updateBearing(prev, fused.latitude, fused.longitude,
                if (fused.hasBearing()) fused.bearing else -1f,
                if (fused.hasSpeed()) fused.speed else -1f)
            FrameLog.note(
                "WEATHER hunt fused acc=${fused.accuracy.toInt()}m " +
                    "ageMin=${(System.currentTimeMillis() - fused.time) / 60_000L}")
            return
        }
        val looper = gpsThread?.looper ?: Looper.getMainLooper()
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Unit> { cont ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (adoptLiveFix(location) && location.time > huntStartFixMs &&
                            cont.isActive
                        ) {
                            runCatching { manager.removeUpdates(this) }
                            cont.resume(Unit)
                        }
                    }
                    override fun onStatusChanged(
                        provider: String?, status: Int, extras: android.os.Bundle?,
                    ) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }
                cont.invokeOnCancellation {
                    runCatching { manager.removeUpdates(listener) }
                }
                listOf(
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER,
                ).forEach { p ->
                    runCatching<Unit> {
                        manager.requestLocationUpdates(p, 1_000L, 0f, listener, looper)
                    }.onFailure {
                        FrameLog.note("WEATHER hunt request denied for $p: ${it.message}")
                    }
                }
            }
        }
        // Also fold in anything the caches now hold (e.g. a passive fix
        // other apps refreshed during the hunt window).
        refreshLiveLocationNow()
    }

    /**
     * Weather/place follow the rider: the newest timed fix from any source
     * (live stream, provider caches) wins via [WeatherLocationPicker];
     * parked spot and the fallback city are only last resorts.
     */
    private fun resolveWeatherSpot(): LocationEvidence {
        val parked = RideStore.parkedLocation.value?.let {
            LocationEvidence(it.lat, it.lng, 0L, 0f, "parked")
        }
        val city = Cities.byName(ClusterRepository.weatherCity.value)
        val fallback = LocationEvidence(city.lat, city.lon, 0L, 0f, "city")
        return WeatherLocationPicker.pick(locationCandidates(), parked, fallback)
    }

    private fun resolveWeatherLocation(): Pair<Double, Double> =
        resolveWeatherSpot().let { it.lat to it.lon }

    /** Rider greeting and last-known place, sent once when the link comes up. */
    private fun sendInitialClusterData() {
        scope.launch {
            // Let the dash finish its post-connect setup before text goes out;
            // the ignition path below resends it when the cluster wakes up.
            delay(1200L)
            // Greeting + photo announcement, kept identical to live edits.
            writeRiderGreeting()
            // Refresh the place row with a readable name, never coordinates.
            write(buildLocationFrame(clusterPlaceLabel()))
        }
    }

    @Volatile private var lastGoodPlace: String? = null
    @Volatile private var lastGoodPlaceLat = 0.0
    @Volatile private var lastGoodPlaceLng = 0.0

    /**
     * Resolve a readable locality/street name without ever exposing
     * coordinates or plus codes. Android Geocoder first; when it returns
     * nothing (intermittent on this OEM) or only a code, OpenStreetMap
     * reverse geocoding supplies the proper name. The hardcoded fallback
     * city is used only when every source fails - never as the default
     * answer for every place.
     */
    // Bounded: the Android geocoder can hang for many seconds on this OEM
    // and the OSM fallback allows ~18 s of socket timeouts; together they
    // once ate the whole 10 s weather hold, so the place row never showed.
    // Past the bound the caller falls back to the nearby cached place or
    // the fallback city - a name always goes out, never a blank row.
    private suspend fun reverseGeocodePlace(lat: Double, lng: Double): String? =
        withTimeoutOrNull(6_000L) { reverseGeocodePlaceBounded(lat, lng) }

    private suspend fun reverseGeocodePlaceBounded(lat: Double, lng: Double): String? {
        val android = withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) {
                FrameLog.note("PLACE geocoder absent")
                return@withContext null
            }
            val result = runCatching {
                @Suppress("DEPRECATION")
                Geocoder(applicationContext, Locale.getDefault())
                    .getFromLocation(lat, lng, 1)
                    ?.firstOrNull()
                    ?.let { address ->
                        val lineTokens = address.getAddressLine(0)
                            ?.split(',')?.map { it.trim() }.orEmpty()
                        (listOfNotNull(
                            address.thoroughfare,
                            address.featureName,
                            address.locality,
                            address.subLocality,
                            address.adminArea,
                        ) + lineTokens).map { it.trim() }
                            .firstOrNull {
                                it.isNotBlank() && it.any(Char::isLetter) &&
                                    !isPlusCodeText(it) && !isCoordinateLikeText(it)
                            }
                    }
            }
            result.exceptionOrNull()?.let {
                FrameLog.note("PLACE geocoder failed: ${it.message?.take(60) ?: "error"}")
            }
            result.getOrNull()
        }
        if (android != null) return android
        val osm = withContext(Dispatchers.IO) {
            runCatching { TrafficClient.reversePlace(lat, lng) }.getOrNull()
        }
        FrameLog.note("PLACE android null -> OSM: ${osm ?: "null"}")
        return osm
    }

    /**
     * Readable place for the cluster's weather row. Uses the same location as
     * the weather fetch (fresh live fix, then parked spot, then fallback city)
     * so the dash shows a place rather than raw latitude/longitude. Rewritten
     * on every weather show so stale coordinate text cannot survive. The
     * fallback city appears only when no proper name can be resolved at all
     * (or a recently resolved nearby name is still valid).
     */
    private suspend fun clusterPlaceLabel(): String {
        val (lat, lng) = resolveWeatherLocation()
        val fallback = Cities.byName(ClusterRepository.weatherCity.value).name
        val name = reverseGeocodePlace(lat, lng)
        if (name != null) {
            val labelled = ClusterPlace.label(name, fallback)
            // Cache only names the dash will actually render; a rejected
            // (coordinate-like) name must not poison the nearby fallback.
            if (labelled == name) {
                lastGoodPlace = name
                lastGoodPlaceLat = lat
                lastGoodPlaceLng = lng
            }
            return labelled
        }
        val nearby = lastGoodPlace?.takeIf {
            kotlin.math.abs(lat - lastGoodPlaceLat) < 0.02 &&
                kotlin.math.abs(lng - lastGoodPlaceLng) < 0.02
        }
        return ClusterPlace.label(nearby, fallback)
    }

    /**
     * Edge-triggered fault/reminder cards on the message pair: check-engine
     * (MIL), fuel-sensor and ISG faults on their rising edge, sustained
     * charging-low while revving, and an indicator left on at riding speed.
     * Never steals the dash from a phone card, the signal card or the
     * overspeed burst; DND is honoured inside sendPhoneEvent.
     */
    private fun checkFaultCards(t: Telemetry) {
        val now = System.currentTimeMillis()
        val clearToSend = phoneEventJob?.isActive != true &&
            signalCardJob?.isActive != true && !speedAlertBurst
        if (t.milOn && !prevMilOn && clearToSend) {
            val text = if (t.milBlinkCode > 0) {
                "CHECK ENGINE CODE ${t.milBlinkCode}"
            } else {
                "CHECK ENGINE"
            }
            sendPhoneEvent(
                isCall = false, text = text, holdMs = 8_000L, senderName = "FAULT",
            )
        }
        prevMilOn = t.milOn
        if (t.fuelSensorFault && !prevFuelSensorFault && clearToSend) {
            sendPhoneEvent(
                isCall = false, text = "FUEL SENSOR FAULT", holdMs = 8_000L,
                senderName = "FAULT",
            )
        }
        prevFuelSensorFault = t.fuelSensorFault
        // ISG blink code: value-gated twin of the MIL card. A bike that never
        // reports a non-zero code sees no behaviour change at all.
        if (t.isgBlinkCode > 0 && prevIsgBlinkCode == 0 && clearToSend) {
            sendPhoneEvent(
                isCall = false, text = "ISG FAULT CODE ${t.isgBlinkCode}",
                holdMs = 8_000L, senderName = "FAULT",
            )
        }
        prevIsgBlinkCode = t.isgBlinkCode
        // OTA status is log-only for now: the per-ride METRICS line records
        // its max; an edge here just timestamps the change in the frame log.
        if (t.otaStatus != prevOtaStatus) {
            FrameLog.note("OTA status ${prevOtaStatus} -> ${t.otaStatus}")
            prevOtaStatus = t.otaStatus
        }

        val chargingLow = t.ignitionOn && t.rpm >= 2500 &&
            t.batteryVoltage > 0.0 && t.batteryVoltage < 12.9
        if (chargingLow) {
            if (chargingSinceMs == 0L) chargingSinceMs = now
            if (!chargingCardShown && now - chargingSinceMs >= 30_000L && clearToSend) {
                sendPhoneEvent(
                    isCall = false,
                    text = "CHARGING LOW %.1fV".format(t.batteryVoltage),
                    holdMs = 8_000L, senderName = "FAULT",
                )
                chargingCardShown = true
            }
        } else {
            chargingSinceMs = 0L
            chargingCardShown = false
        }

        if (t.turnIndicator != 0 && t.speedKmh > 25) {
            if (indicatorSinceMs == 0L) indicatorSinceMs = now
            if (!indicatorCardShown && now - indicatorSinceMs >= 45_000L && clearToSend) {
                sendPhoneEvent(
                    isCall = false, text = "INDICATOR STILL ON", holdMs = 6_000L,
                    senderName = "REMINDER",
                )
                indicatorCardShown = true
            }
        } else {
            indicatorSinceMs = 0L
            indicatorCardShown = false
        }
    }

    /** Service countdown line for the DEFAULT-screen rotation, if due soon. */
    private fun serviceTickerLine(): String? {
        val t = ClusterRepository.telemetry.value
        if (t.serviceDue) return "SERVICE DUE NOW"
        val odo = if (t.odometerKm > 0) t.odometerKm
        else CloudGarageStore.odometerKm.value
        if (odo <= 0) return null
        val kmLeft = nextServiceFromRecords(
            CloudGarageStore.maintenance.value, odo).kmLeft ?: return null
        return when {
            kmLeft < 0 -> "SERVICE OVERDUE"
            kmLeft < 500 -> "SERVICE IN $kmLeft KM"
            else -> null
        }
    }

    /** Conservative range line when the tank is nearly empty. */
    private fun fuelTickerLine(): String? {
        val t = ClusterRepository.telemetry.value
        if (!t.connected) return null
        // Reserve (the dash's Trip F): distance travelled since the last
        // bar started blinking outranks any range estimate.
        if (RideStore.lowFuel.value) {
            val f = RideStore.tripFKm.value
            return if (f > 0) "TRIP F %.1f KM".format(f) else "RESERVE · TRIP F"
        }
        if (t.fuelBars !in 1..2) return null
        val recent = RideStore.rides.value
            .filter { it.tripMileageKmpl > 0 }
            .take(5)
            .map { it.tripMileageKmpl }
        val range = RideAnalytics.trustedRangeKm(
            t.fuelBars, recent, t.averageFuelEconomy)
        return if (range > 0) "FUEL ~$range KM LEFT" else null
    }

    /** Meridian bill due today/tomorrow (or overdue unpaid) as a dash line. */
    private suspend fun fetchBillDueLine(): String? {
        val token = SupabaseClient.currentToken() ?: return null
        val rows = SupabaseClient.getTable(
            "fixed_expenses",
            "select=name,due_date,last_paid_month&order=due_date.asc&limit=20",
            token,
        ) ?: return null
        val parsed = (0 until rows.length()).mapNotNull { i ->
            val o = rows.optJSONObject(i) ?: return@mapNotNull null
            Triple(
                o.optString("name"),
                o.optString("due_date"),
                o.optString("last_paid_month"),
            )
        }
        val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"))
        return TrafficClient.billDueLine(parsed, today)
    }

    /**
     * Traffic screens need BOTH a screen-select frame (5B 4C 00 <id> ...) and the
     * matching data frame. Weather (5 min) and cricket (6 min) own their own
     * beats; only market and headlines rotate. Navigation owns the dash while
     * a route is active, and a call/message or warm-up notice owns the text row.
     */
    private fun startTrafficBridge() {
        if (trafficJob?.isActive == true) return
        trafficJob = scope.launch {
            var cricket: TrafficClient.Cricket? = null
            var market: TrafficClient.Market? = null
            var news: TrafficClient.News? = null
            var lastFetch = 0L
            var index = 0
            var billLine: String? = null
            var infoTextIndex = 0
            // A due screen waits for a free row instead of losing its slot.
            var lastWeatherShownAt = 0L
            var lastCricketShownAt = 0L
            val weatherCooldownMs = 5 * 60_000L
            val weatherHoldMs = 10_000L
            val cricketCooldownMs = 3 * 60_000L
            val cricketHoldMs = 12_000L
            while (isActive) {
                // Signal countdown outranks the rotating screens while
                // approaching: the nav bridge owns the display in both
                // cases (nav row with navigation, message card without),
                // so this bridge simply holds off rotating screens - a
                // screen-select here would pull the dash away from the
                // countdown card.
                val navOwnsDash = ClusterRepository.mirroring.value &&
                    ClusterRepository.navInstruction.value != null
                if (navOwnsDash) {
                    // A 5B 4C screen-select shares the nav-assist DID on this
                    // dash: switching to weather/cricket/market while a route
                    // is active makes it show "navigation assist is off" and
                    // hides the next turn. Hold all traffic screens until the
                    // route ends; the map and its overspeed overlay stay up.
                    delay(1_500L)
                    continue
                }
                val signal = if (!navOwnsDash &&
                    phoneEventJob?.isActive != true
                ) signalLineText(System.currentTimeMillis()) else null
                if (signal != null) {
                    delay(1_000L)
                    continue
                }
                if (!ClusterRepository.trafficEnabled.value) {
                    ClusterRepository.trafficStatus.value = "Off"
                    delay(1000L)
                    continue
                }
                // Weather must not be suppressed just because navigation is on.
                // Navigation uses its own 0x4F row; weather uses 0x4C/0x5C.
                val now = System.currentTimeMillis()
                if (now - lastFetch > 300_000L) {
                    ClusterRepository.trafficStatus.value = "Fetching free data"
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        market = runCatching { TrafficClient.market() }.getOrNull()
                        news = runCatching { TrafficClient.news() }.getOrNull()
                        billLine = runCatching { fetchBillDueLine() }.getOrNull()
                    }
                    lastFetch = now
                    ClusterRepository.trafficStatus.value = when {
                        ClusterRepository.weather.value != null || market != null || news != null ->
                            "Live"
                        else -> "No data - check connection"
                    }
                }
                // Weather comes from the single reading fetched by the
                // keepalive, so the dash's ambient number and this text agree.
                val w = ClusterRepository.weather.value
                val notificationsOff = ClusterRepository.clusterDnd.value
                if (!notificationsOff && ClusterRepository.weatherNotifications.value &&
                    w != null && now - lastWeatherShownAt >= weatherCooldownMs
                ) {
                    // Resolve the place BEFORE switching screens and before
                    // stamping the show time: reverse geocoding can take
                    // seconds on this OEM, and stamping first let it eat
                    // the whole 10 s hold - the dash switched back before
                    // the location row was ever readable. The previous
                    // screen simply stays up during resolution.
                    val place = clusterPlaceLabel()
                    lastWeatherShownAt = System.currentTimeMillis()
                    ClusterRepository.trafficScreen.value = TrafficScreen.WEATHER
                    write(buildScreenSwitch(TrafficScreen.WEATHER))
                    delay(300L)
                    // Overwrite the place row every time the weather screen is
                    // shown. Earlier the row was written only at connect, so a
                    // failed reverse geocode left old "Near <lat> <lng>" text
                    // on the dash indefinitely.
                    write(buildLocationFrame(place))
                    write(buildWeatherFrameWithCode(w.code, w.desc, w.aqi, w.rainPct))
                    FrameLog.note("WEATHER SHOW place=${place.ifBlank { "<blank>" }}")
                    val holdUntil = lastWeatherShownAt + weatherHoldMs
                    while (isActive && System.currentTimeMillis() < holdUntil &&
                        !(ClusterRepository.mirroring.value &&
                            ClusterRepository.navInstruction.value != null) &&
                        phoneEventJob?.isActive != true &&
                        warmupNoticeJob?.isActive != true &&
                        !signalCardShown
                    ) {
                        delay(500L)
                    }
                    // Hand the dash back. Without this the weather screen stayed
                    // up forever after its 10-second hold.
                    restoreDefaultScreen()
                    continue
                }
                // Cricket has its own three-minute beat and a fresh fetch, so a
                // live India match (senior, A, women's or U19) is up to date.
                // With no live match the screen is left untouched.
                if (!notificationsOff && ClusterRepository.sportsNotifications.value &&
                    now - lastCricketShownAt >= cricketCooldownMs
                ) {
                    cricket = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { TrafficClient.cricket() }.getOrNull()
                    }
                    val c = cricket
                    if (c != null && (c.runs1 > 0 || c.runs2 > 0)) {
                        lastCricketShownAt = System.currentTimeMillis()
                        ClusterRepository.trafficScreen.value = TrafficScreen.CRICKET
                        write(buildScreenSwitch(TrafficScreen.CRICKET))
                        delay(300L)
                        write(buildCricketFrame(
                            c.team1, c.team2, c.runs1, c.wickets1, c.overs1,
                            c.runs2, c.wickets2, c.overs2, c.state,
                        ))
                        // The score frame only carries numeric team IDs, so the
                        // dash cannot print "IND VS SA" by itself. Row 1 shows
                        // ESPN's match label (teams + series) when it names the
                        // teams, else "T1 VS T2"; row 2 carries the live score.
                        val matchLine =
                            com.jupiterconnect.traffic.CricketSelection.displayLabel(c)
                        val labelPages = com.jupiterconnect.nav.TextPager.pages(matchLine)
                        var labelPageIndex = 0
                        var lastLabelPageAt = System.currentTimeMillis()
                        write(buildNavText(labelPages.firstOrNull() ?: matchLine.take(17), 0x4C))
                        delay(1200L)
                        val fullScore = "${c.team1} ${c.runs1}/${c.wickets1} " +
                            "${c.team2} ${c.runs2}/${c.wickets2}"
                        val scoreLine = if (fullScore.length <= 17) fullScore
                            else "${c.runs1}/${c.wickets1} VS ${c.runs2}/${c.wickets2}"
                        write(buildNavText("", 0x63))
                        delay(120L)
                        write(buildNavText(scoreLine.take(17), 0x63))
                        val holdUntil = lastCricketShownAt + cricketHoldMs
                        while (isActive && System.currentTimeMillis() < holdUntil &&
                            !(ClusterRepository.mirroring.value &&
                                ClusterRepository.navInstruction.value != null) &&
                            phoneEventJob?.isActive != true &&
                            warmupNoticeJob?.isActive != true &&
                            !speedAlertBurst
                        ) {
                            val nowLabel = System.currentTimeMillis()
                            if (labelPages.size > 1 && nowLabel - lastLabelPageAt >= 2_500L) {
                                labelPageIndex = (labelPageIndex + 1) % labelPages.size
                                write(buildNavText(labelPages[labelPageIndex], 0x4C))
                                lastLabelPageAt = nowLabel
                            }
                            delay(500L)
                        }
                        val navTookOver = ClusterRepository.mirroring.value &&
                            ClusterRepository.navInstruction.value != null
                        if (!navTookOver &&
                            phoneEventJob?.isActive != true && warmupNoticeJob?.isActive != true &&
                            !signalCardShown
                        ) {
                            write(buildNavText("", 0x4C))
                            write(buildNavText("", 0x63))
                            restoreDefaultScreen()
                        } else {
                            // Nav/call/alert owns the screen now. Force the traffic
                            // screen off once and re-arm the nav row; the guarded
                            // restoreDefaultScreen() would no-op with nav active.
                            write(buildNavText("", 0x4C))
                            write(buildNavText("", 0x63))
                            write(buildScreenSwitch(TrafficScreen.DEFAULT))
                            ClusterRepository.trafficScreen.value = TrafficScreen.DEFAULT
                            navRowDirty = true
                        }
                        continue
                    } else {
                        // No live score or fetch failed: retry in one minute
                        // rather than locking out cricket for the full beat.
                        lastCricketShownAt =
                            System.currentTimeMillis() - cricketCooldownMs + 60_000L
                    }
                }
                // Only cycle screens that actually have data: selecting an
                // empty screen made the dash show placeholder rows.
                val screens = buildList<Int> {
                    if (!notificationsOff && ClusterRepository.sportsNotifications.value &&
                        market != null
                    ) add(TrafficScreen.MARKET)
                    if (!notificationsOff && (news != null || billLine != null ||
                            serviceTickerLine() != null || fuelTickerLine() != null ||
                            (w?.aqi ?: 0) > 150)
                    ) add(TrafficScreen.DEFAULT)
                }
                if (screens.isEmpty()) {
                    restoreDefaultScreen()
                    delay(2000L)
                    continue
                }
                val id = screens[index % screens.size]
                ClusterRepository.trafficScreen.value = id
                write(buildScreenSwitch(id))
                delay(300L)
                when (id) {
                    TrafficScreen.MARKET -> market?.let {
                        write(buildMarketFrame(it.niftyPct, it.sensexPct))
                        // Full values on text row 2 so the numbers are readable.
                        write(buildNavText(
                            "N %d %+.1f".format(it.nifty.toInt(), it.niftyPct), 0x63))
                        delay(250L)
                        write(buildNavText(
                            "S %d %+.1f".format(it.sensex.toInt(), it.sensexPct), 0x63))
                    }
                    TrafficScreen.DEFAULT -> {
                        // Priority lines first, news last: service countdown,
                        // bill due, trusted fuel range, poor-AQI warning.
                        val texts = buildList {
                            serviceTickerLine()?.let { add(it) }
                            fuelTickerLine()?.let { add(it) }
                            billLine?.let { add(it) }
                            w?.takeIf { it.aqi > 150 }?.let { add("AQI ${it.aqi} POOR AIR") }
                            news?.headline?.let { add(it) }
                        }
                        if (texts.isNotEmpty()) {
                            write(buildNewsFrame(texts[infoTextIndex % texts.size]))
                            infoTextIndex++
                        }
                    }
                }
                index++
                delay(8000L)
                restoreDefaultScreen()
            }
        }
    }

    /**
     * Write one frame. Returns false only when a live link rejected the
     * write twice in a row; with no link up it returns true (nothing to
     * escalate - the reconnect loop owns that case). The keepalive loop
     * counts consecutive falses: a link that still delivers RX frames but
     * rejects every TX write is half-dead, and only this signal sees it.
     */
    private suspend fun write(bytes: ByteArray): Boolean = writeLock.withLock {
        val g = gatt
        val ch = writeChar
        if (g == null || ch == null) return@withLock true
        // Pacing: bursts (call frames every 500 ms, traffic screens, photo
        // chunks) can overflow the stack's write queue, whose rejections were
        // previously dropped silently. Keep >=25 ms between ATT writes.
        val since = System.currentTimeMillis() - lastWriteAtMs
        if (lastWriteAtMs > 0L && since < 25L) delay(25L - since)
        FrameLog.record("TX", bytes)
        FrameCatalog.observe(bytes, rx = false)
        val isPhotoChunk = bytes.size > 2 &&
            (bytes[0].toInt() and 0xFF) == 0x5A && (bytes[1].toInt() and 0xFF) == 0x55
        // Stock write type for every frame: no response, as TVS Connect does.
        // A frame longer than one ATT packet (photo chunks are 179 bytes) has
        // no no-response path - the stack refuses it - so it uses a
        // with-response long write, which the stack fragments properly.
        val writeType =
            if (isPhotoChunk || bytes.size > negotiatedMtu - 3) {
                // The cluster only asks for the next photo chunk after the
                // previous one is acknowledged, so chunks always need the
                // with-response write even at a large MTU.
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            }
        fun attempt(): Boolean = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(ch, bytes, writeType) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                ch.value = bytes
                @Suppress("DEPRECATION")
                ch.writeType = writeType
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            }
        } catch (e: SecurityException) {
            ClusterRepository.telemetry.value = ClusterRepository.telemetry.value.copy(error = e.message)
            false
        } catch (e: Exception) {
            FrameLog.note("TX exception: ${e.message}")
            false
        }
        lastWriteAtMs = System.currentTimeMillis()
        if (attempt()) return@withLock true
        // One paced retry: transient stack back-pressure is common when
        // keepalive/nav/call writes collide.
        delay(60L)
        lastWriteAtMs = System.currentTimeMillis()
        if (attempt()) return@withLock true
        writeFailures++
        if (writeFailures % 5 == 0) {
            FrameLog.note("TX failures=$writeFailures")
        }
        false
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            "cluster", "Cluster link", NotificationManager.IMPORTANCE_LOW)
        manager.createNotificationChannel(channel)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val alert = NotificationChannel(
                CHANNEL_SPEED_ALERT, "High speed alert", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Fires once when the configured speed limit is crossed"
                enableVibration(true)
            }
            manager.createNotificationChannel(alert)
            val service = NotificationChannel(
                CHANNEL_SERVICE_REMINDER, "General service reminder",
                NotificationManager.IMPORTANCE_DEFAULT)
            manager.createNotificationChannel(service)
        }
    }

    /**
     * Remind every 50 km from 2700 km since the last general service until the
     * 3000 km due point. The milestone is tied to the service odometer, so a
     * new service in the cloud re-arms the whole sequence automatically.
     */
    private fun checkServiceReminder() {
        val next = nextServiceFromRecords(
            CloudGarageStore.maintenance.value,
            RideStore.lastReading.value.odometerKm,
        )
        val base = next.lastKm ?: return
        val currentKm = RideStore.lastReading.value.odometerKm
        if (base != lastServiceReminderBaseKm) {
            lastServiceReminderBaseKm = base
            lastServiceReminderKm = -1
        }
        val reached = serviceReminderMilestones(base)
            .filter { currentKm >= it }.maxOrNull() ?: return
        if (reached <= lastServiceReminderKm) return
        lastServiceReminderKm = reached
        val kmLeft = (next.dueKm ?: (base + SERVICE_INTERVAL_KM)) - currentKm.toInt()
        val title = if (kmLeft <= 0) "General service due now"
            else "General service in $kmLeft km"
        val pending = android.app.PendingIntent.getActivity(
            this, 0, Intent(this, com.jupiterconnect.MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, CHANNEL_SERVICE_REMINDER)
            .setSmallIcon(R.drawable.ic_stat_link)
            .setContentTitle(title)
            .setContentText("${currentKm.toInt()} km since odometer $base · every " +
                "$SERVICE_REMINDER_STEP_KM km from $SERVICE_REMINDER_FROM_KM km")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIF_SERVICE_REMINDER, notification)
        }
    }

    /** One-shot status-bar alert; mirrors the Raider/U577 variant in TVS Connect. */
    private fun postSpeedAlertNotification(speed: Int, limit: Int) {
        // MainActivity requests POST_NOTIFICATIONS on API 33+. If the rider
        // denied it, notify() simply does nothing - the cluster alert and the
        // vibration still fire, so this is safe to call unconditionally.
        val pending = android.app.PendingIntent.getActivity(
            this, 0,
            Intent(this, com.jupiterconnect.MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_SPEED_ALERT)
            .setSmallIcon(R.drawable.ic_stat_link)
            .setContentTitle("High speed alert")
            .setContentText("$speed km/h - limit $limit km/h")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(NOTIF_SPEED_ALERT, notification)
        }
    }

    private fun buildNotification(): Notification {
        val pending = android.app.PendingIntent.getActivity(
            this, 0,
            Intent(this, com.jupiterconnect.MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val t = ClusterRepository.telemetry.value
        val err = t.error
        val (title, text) = if (t.connected) {
            "Jupiter Connect" to if (t.address.isNotBlank())
                "Connected ┬╖ ${t.address}" else "Connected to cluster"
        } else {
            "Jupiter Connect" to if (!err.isNullOrBlank()) err
            else "Disconnected ┬╖ waiting for cluster"
        }
        return NotificationCompat.Builder(this, "cluster")
            .setSmallIcon(R.drawable.ic_stat_link)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pending)
            // Non-dismissible while the service runs (Bluetooth on): a swiped-
            // away FGS notification lets the system kill the service and freeze
            // the reconnect timers in Doze.
            .setOngoing(true)
            .build()
    }

    /** Re-post the notification so its title/text follow the link state. */
    private fun updateNotification() {
        // No notification while not driving, even if Bluetooth is on for AirPods.
        if (!ClusterRepository.drivingMode.value || adapter?.isEnabled != true) return
        val t = ClusterRepository.telemetry.value
        val key = "${t.connected}|${t.address}|${t.error}"
        // Only post when the state actually changes - never spam the shade.
        if (key == lastNotificationKey) return
        lastNotificationKey = key
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(1, buildNotification())
        }
    }

    override fun onDestroy() {
        if (bluetoothReceiverRegistered) {
            runCatching { unregisterReceiver(bluetoothStateReceiver) }
            bluetoothReceiverRegistered = false
        }
        phoneEventJob?.cancel()
        phoneEventJob = null
        warmupNoticeJob?.cancel()
        warmupNoticeJob = null
        speedAlertJob?.cancel()
        speedAlertJob = null
        networkCallback?.let { cb ->
            runCatching {
                getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
            }
            networkCallback = null
        }
        releaseWakeLock()
        disconnectNow(fromDestroy = true)
        voiceBridge.destroy()
        ClusterRepository.service = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_SCAN = "com.jupiterconnect.action.SCAN"
        const val ACTION_CONNECT = "com.jupiterconnect.action.CONNECT"
        const val ACTION_DRIVING_MODE = "com.jupiterconnect.action.DRIVING_MODE"
        const val ACTION_FORGET = "com.jupiterconnect.action.FORGET"
        const val EXTRA_ADDRESS = "com.jupiterconnect.extra.ADDRESS"
        const val EXTRA_DRIVING_ENABLED = "com.jupiterconnect.extra.DRIVING_ENABLED"
        const val EXTRA_FOREGROUND = "com.jupiterconnect.extra.FOREGROUND"
        /** Set by the More-screen Scan button so one manual scan ignores the
         * driving-mode gate without changing the background policy. */
        @Volatile var forceNextScan = false

        private const val TAG = "JupiterBle"
        private const val CHANNEL_SPEED_ALERT = "speed_alert"
        private const val NOTIF_SPEED_ALERT = 2
        private const val CHANNEL_SERVICE_REMINDER = "service_reminder"
        private const val NOTIF_SERVICE_REMINDER = 3
        /** Alert burst timing lives in SpeedAlertPolicy so it can be unit tested. */
        // How long a caller card may own the dash waiting for its notification
        // to go away. Ringing calls end far sooner; this only bounds cards that
        // a VOIP app keeps alive for the whole call.
        private const val CALL_CARD_MAX_MS = 90_000L
        private const val SCAN_TIMEOUT_MS = 20_000L
        private const val RUNNING_RPM = 500
        // HCI supervision timeout: an established link really dropped.
        private const val GATT_CONN_TIMEOUT = 8
        // Android 15+: a direct connect attempt timed out (never connected).
        private const val GATT_CONNECTION_TIMEOUT = 147
        private const val GATT_CONN_TERMINATE_PEER_USER = 19
        /** A direct connect with no callback for this long is stuck, not slow. */
        private const val CONNECT_WATCHDOG_MS = 35_000L
        /** Pause before re-pending an auto connect that failed to start. */
        private const val AUTO_RETRY_DELAY_MS = 10_000L
        private const val KEY_LINK_ADDRESS = "address"
        private const val KEY_USER_DISCONNECTED = "user_disconnected"
        /** Content key of the rider photo already committed on the cluster. */
        private const val KEY_PHOTO_SENT = "photo_sent_key"
        /** App version that committed the photo; a new build re-announces once. */
        private const val KEY_PHOTO_SENT_VERSION = "photo_sent_version"
        /** TVS Connect lists the Jupiter cluster as `TVS BT...` / `TVSBT...`.
         * `TVSHD...` is kept too because older firmware advertised that name. */
        private val CLUSTER_NAME_RE = Regex("""\bTVS\s*(BT|HD)""", RegexOption.IGNORE_CASE)
        private const val SCAN_FAILED_ALREADY_STARTED = 1
        private const val SCAN_FAILED_APPLICATION_REGISTRATION_FAILED = 2
        private const val SCAN_FAILED_INTERNAL_ERROR = 3
        private const val SCAN_FAILED_FEATURE_UNSUPPORTED = 4
    }
}

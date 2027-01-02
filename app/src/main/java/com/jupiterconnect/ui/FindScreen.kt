package com.jupiterconnect.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.jupiterconnect.travel.BackupStatus
import com.jupiterconnect.travel.CoveredTrackFilter
import com.jupiterconnect.travel.CoveredSelection
import com.jupiterconnect.travel.TravelStore
import com.jupiterconnect.travel.TravelSync
import com.jupiterconnect.session.ParkingRepository
import com.jupiterconnect.session.ParkingSpot
import com.jupiterconnect.session.Side
import com.jupiterconnect.session.SignalJunctionSelector
import com.jupiterconnect.session.SignalRepository
import com.jupiterconnect.session.predictForSide
import com.jupiterconnect.session.distanceM
import com.jupiterconnect.transport.ClusterRepository
import com.jupiterconnect.ui.theme.JupiterColors
import com.jupiterconnect.ui.theme.JupiterConnectTheme
import com.jupiterconnect.ui.theme.JupiterMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import java.io.File
import java.util.Locale

private fun hasLocation(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

private fun formatAgo(atMs: Long): String {
    val minutes = ((System.currentTimeMillis() - atMs) / 60_000L).coerceAtLeast(0L)
    return when {
        minutes < 1L -> "just now"
        minutes < 60L -> "$minutes min ago"
        else -> "${minutes / 60}h ${minutes % 60}m ago"
    }
}

private fun walkingMinutes(metres: Float?): String {
    if (metres == null) return "-- min walk"
    val minutes = kotlin.math.ceil(metres / 1.3f / 60f).toInt().coerceAtLeast(1)
    return "$minutes min walk"
}

private data class FindDistance(val value: String, val unit: String)

private fun distanceParts(metres: Float?): FindDistance = when {
    metres == null -> FindDistance("--", "")
    metres < 1000f -> FindDistance(metres.toInt().toString(), "m")
    else -> FindDistance("%.1f".format(Locale.US, metres / 1000f), "km")
}

private fun bearingTo(from: Location, to: ParkingSpot): Float {
    val result = FloatArray(2)
    Location.distanceBetween(from.latitude, from.longitude, to.lat, to.lng, result)
    return result[1]
}

@Composable
@SuppressLint("MissingPermission")
internal fun rememberCurrentLocation(): Location? {
    val context = LocalContext.current
    var location by remember { mutableStateOf<Location?>(null) }
    DisposableEffect(Unit) {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (hasLocation(context) && manager != null) {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
            var cached: Location? = null
            providers.forEach { p ->
                runCatching { manager.getLastKnownLocation(p) }.getOrNull()?.let { fix ->
                    if (cached == null || fix.time > cached!!.time) cached = fix
                }
            }
            location = cached
            val listener = object : LocationListener {
                override fun onLocationChanged(loc: Location) { location = loc }
                @Deprecated("Deprecated on newer Android")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            providers.forEach { p ->
                runCatching<Unit> {
                    manager.requestLocationUpdates(p, 2_000L, 0f, listener, Looper.getMainLooper())
                }
            }
            onDispose { runCatching { manager.removeUpdates(listener) } }
        } else {
            onDispose { }
        }
    }
    return location
}

@Composable
private fun rememberDeviceHeading(): Float {
    val context = LocalContext.current
    var heading by remember { mutableStateOf(0f) }
    DisposableEffect(Unit) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accelerometer = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val magnetometer = manager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        var accel: FloatArray? = null
        var magnetic: FloatArray? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) accel = event.values.clone()
                if (event.sensor.type == Sensor.TYPE_MAGNETIC_FIELD) magnetic = event.values.clone()
                val a = accel
                val m = magnetic
                if (a != null && m != null) {
                    val rotation = FloatArray(9)
                    val inclination = FloatArray(9)
                    if (SensorManager.getRotationMatrix(rotation, inclination, a, m)) {
                        val angles = FloatArray(3)
                        SensorManager.getOrientation(rotation, angles)
                        heading = (Math.toDegrees(angles[0].toDouble()).toFloat() + 360f) % 360f
                    }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (manager != null && accelerometer != null && magnetometer != null) {
            manager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
            manager.registerListener(listener, magnetometer, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose { manager?.unregisterListener(listener) }
    }
    return heading
}

@Composable
internal fun reverseAddress(lat: Double, lng: Double): String? {
    val context = LocalContext.current
    var address by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lat, lng) {
        address = withContext(Dispatchers.IO) {
            runCatching {
                @Suppress("DEPRECATION")
                val lines = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lng, 1)
                lines?.firstOrNull()?.let { place ->
                    // Geocoder feature names are sometimes a Maps plus code
                    // ("Q8CJP8+X6") - never show that; fall through to locality.
                    place.thoroughfare?.takeIf {
                        it.isNotBlank() && !com.jupiterconnect.protocol.isPlusCodeText(it)
                    } ?: place.featureName?.takeIf {
                        it.isNotBlank() && !com.jupiterconnect.protocol.isPlusCodeText(it)
                    } ?: place.locality?.takeIf {
                        !com.jupiterconnect.protocol.isPlusCodeText(it)
                    } ?: com.jupiterconnect.traffic.TrafficClient.reversePlace(lat, lng)
                }
            }.getOrNull()
        }
    }
    return address
}

/** OpenStreetMap tiles need no API key. A dark tint is applied over the map
 * so it matches the black/red palette (CartoDB now watermarks keyless use). */
internal fun mapTileSource() = object : OnlineTileSourceBase(
    "OpenStreetMap", 0, 19, 256, ".png",
    arrayOf("https://tile.openstreetmap.org/"),
) {
    override fun getTileURLString(pMapTileIndex: Long): String =
        baseUrl + MapTileIndex.getZoom(pMapTileIndex) + "/" +
            MapTileIndex.getX(pMapTileIndex) + "/" +
            MapTileIndex.getY(pMapTileIndex) + mImageFilenameEnding
}

/** Shared osmdroid setup (keyless OSM tiles, app-private cache). */
internal fun configureOsmdroid(ctx: Context) {
    Configuration.getInstance().userAgentValue = "JupiterConnect/1.1 (parked-spot map)"
    val base = File(ctx.cacheDir, "osmdroid")
    Configuration.getInstance().osmdroidBasePath = base
    // New directory: old CartoDB tiles are watermarked and must
    // never be served again for these coordinates.
    Configuration.getInstance().osmdroidTileCache = File(base, "tiles-osm-v2")
    Configuration.getInstance().load(
        ctx, ctx.getSharedPreferences("jupiter_osmdroid", Context.MODE_PRIVATE))
}

@Composable
private fun ParkingMapCard(
    spot: ParkingSpot?,
    loading: Boolean,
    savedAtMs: Long,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    val glow by rememberInfiniteTransition().animateFloat(
        initialValue = 0.18f, targetValue = 0.48f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
    )
    val drop = remember { Animatable(1f) }
    LaunchedEffect(savedAtMs) {
        if (savedAtMs > 0L) {
            drop.snapTo(0f)
            drop.animateTo(1f, tween(700))
            onSaved()
        }
    }
    Box(
        Modifier.fillMaxWidth().height(250.dp)
            .clip(RoundedCornerShape(JupiterMetrics.Card))
            .background(JupiterColors.Low)
            .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Card)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> ShimmerMap()
            spot == null -> RadarEmpty()
            inspection -> StaticPreviewMap()
            else -> AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    configureOsmdroid(ctx)
                    MapView(ctx).apply {
                        setTileSource(mapTileSource())
                        setMultiTouchControls(false)
                        isClickable = false
                        controller.setZoom(16.0)
                    }
                },
                update = { map ->
                    map.controller.setCenter(GeoPoint(spot.lat, spot.lng))
                },
            )
        }
        // Dark tint over the standard OSM tiles so the map matches the app's
        // black/red palette. The pin is drawn after this, so it stays vivid.
        if (spot != null && !loading && !inspection) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)))
        }
        if (spot != null && !loading) {
            PinOverlay(glow = glow, drop = drop.value)
        }
    }
}

@Composable
private fun PinOverlay(glow: Float, drop: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val centre = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
        val t = drop.coerceIn(0f, 1f)
        val lift = (1f - t) * 46f
        val bounce = if (t < 1f) kotlin.math.sin(t * Math.PI).toFloat() * 0.18f else 0f
        val scale = 1f + bounce
        drawCircle(
            brush = Brush.radialGradient(
                listOf(JupiterColors.Red.copy(alpha = glow), Color.Transparent)),
            radius = 72f * scale,
            center = centre,
        )
        drawCircle(
            JupiterColors.Red,
            radius = 26f * scale,
            center = androidx.compose.ui.geometry.Offset(centre.x, centre.y - lift),
        )
        drawCircle(
            Color.White,
            radius = 5f * scale,
            center = androidx.compose.ui.geometry.Offset(centre.x, centre.y - lift),
        )
    }
}

@Composable
private fun RadarEmpty() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2)
            drawCircle(
                brush = Brush.radialGradient(listOf(
                    JupiterColors.Red.copy(alpha = 0.16f), Color.Transparent)),
                radius = size.minDimension * 0.48f,
                center = c,
            )
            for (i in 1..3) {
                drawCircle(JupiterColors.Outline,
                    radius = size.minDimension * (0.13f * i),
                    center = c, style = Stroke(1.dp.toPx()))
            }
            drawLine(JupiterColors.Outline,
                androidx.compose.ui.geometry.Offset(0f, c.y),
                androidx.compose.ui.geometry.Offset(size.width, c.y), 1.dp.toPx())
            drawLine(JupiterColors.Outline,
                androidx.compose.ui.geometry.Offset(c.x, 0f),
                androidx.compose.ui.geometry.Offset(c.x, size.height), 1.dp.toPx())
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(JupiterColors.Red),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.LocationOn, "Parked location",
                    modifier = Modifier.size(32.dp), tint = Color.White)
            }
            Spacer(Modifier.height(18.dp))
            Text("Park your scooter to save its spot", fontSize = 13.sp,
                color = JupiterColors.OnSurface, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp))
        }
    }
}

@Composable
private fun ShimmerMap() {
    val alpha by rememberInfiniteTransition().animateFloat(
        initialValue = 0.20f, targetValue = 0.70f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
    )
    Box(Modifier.fillMaxSize().background(JupiterColors.High),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                JupiterColors.Accent.copy(alpha = alpha * 0.12f),
                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height * 0.28f),
                size = androidx.compose.ui.geometry.Size(size.width, size.height * 0.44f),
            )
        }
        Text("Locating scooter...", fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant)
    }
}

@Composable
private fun StaticPreviewMap() {
    Canvas(Modifier.fillMaxSize().background(JupiterColors.Low)) {
        val stroke = 2.dp.toPx()
        for (i in 1..4) {
            val y = size.height * i / 5f
            drawLine(JupiterColors.Outline,
                androidx.compose.ui.geometry.Offset(0f, y),
                androidx.compose.ui.geometry.Offset(size.width, y), stroke)
        }
        for (i in 1..3) {
            val x = size.width * i / 4f
            drawLine(JupiterColors.Outline,
                androidx.compose.ui.geometry.Offset(x, 0f),
                androidx.compose.ui.geometry.Offset(x, size.height), stroke)
        }
    }
}

@Composable
private fun FindCompass(bearing: Float, heading: Float, available: Boolean) {
    val rotation = bearing - heading
    Box(
        Modifier.size(72.dp)
            .clip(CircleShape)
            .background(JupiterColors.RedTint.copy(alpha = 0.28f))
            .border(2.dp, JupiterColors.Red, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Navigation,
            if (available) "Direction to scooter" else "Compass unavailable",
            modifier = Modifier.size(36.dp)
                .graphicsLayer { rotationZ = if (available) rotation else 0f },
            tint = if (available) JupiterColors.Red else JupiterColors.OnSurfaceVariant,
        )
    }
}

@Composable
private fun ParkingInfoCard(
    spot: ParkingSpot?,
    address: String?,
    loading: Boolean,
    distanceM: Float?,
    bearing: Float,
    heading: Float,
    compassAvailable: Boolean,
    locationGranted: Boolean,
    onNavigate: () -> Unit,
    onShare: () -> Unit,
    onSaveCurrent: () -> Unit,
) {
    val distance = distanceParts(distanceM)
    RedCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (spot != null) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            distance.value,
                            fontSize = 40.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            color = JupiterColors.OnSurface,
                            maxLines = 1,
                        )
                        if (distance.unit.isNotBlank()) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                distance.unit,
                                fontSize = 18.sp,
                                color = JupiterColors.OnSurfaceVariant,
                                modifier = Modifier.padding(bottom = 7.dp),
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        walkingMinutes(distanceM),
                        fontSize = 14.sp,
                        color = JupiterColors.OnSurface,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        when {
                            address != null -> address
                            loading -> "Finding address…"
                            else -> "Location saved"
                        },
                        fontSize = 14.sp,
                        color = JupiterColors.OnSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Parked ${formatAgo(spot.atMs)}",
                        fontSize = 13.sp,
                        color = JupiterColors.OnSurfaceVariant,
                        maxLines = 1,
                    )
                    if (spot.approximate) {
                        Text(
                            "Approximate fix" +
                                if (spot.accuracyM > 0) " · ±${spot.accuracyM.toInt()} m" else "",
                            fontSize = 11.sp,
                            color = JupiterColors.OnSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                } else {
                    Text(
                        "No spot saved",
                        fontSize = 28.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = JupiterColors.OnSurface,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Save your scooter location for walking directions.",
                        fontSize = 14.sp,
                        color = JupiterColors.OnSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            FindCompass(bearing, heading, compassAvailable)
        }
        if (!locationGranted) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Location permission needed",
                fontSize = 12.sp,
                color = JupiterColors.Error,
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (spot != null) {
                PrimaryButton(
                    "Walk to scooter",
                    onNavigate,
                    Modifier.weight(1.15f),
                )
                SecondaryButton(
                    "Update spot",
                    onSaveCurrent,
                    Modifier.weight(1f),
                )
            } else {
                PrimaryButton(
                    "Save current spot",
                    onSaveCurrent,
                    Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = spot != null, onClick = onShare)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.Share,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (spot != null) JupiterColors.Accent else JupiterColors.OnSurfaceVariant,
            )
            Spacer(Modifier.width(7.dp))
            Text(
                "Share location",
                fontSize = 13.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                color = if (spot != null) JupiterColors.Accent else JupiterColors.OnSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun FindView(
    spot: ParkingSpot?,
    address: String?,
    loading: Boolean,
    distanceM: Float?,
    bearing: Float,
    heading: Float,
    compassAvailable: Boolean,
    locationGranted: Boolean,
    activeTab: Int?,
    savedAtMs: Long,
    onSaved: () -> Unit,
    onNavigate: () -> Unit,
    onShare: () -> Unit,
    onSaveCurrent: () -> Unit,
    signals: SignalsUi,
    onOpenSignals: () -> Unit,
    onOpenSignalList: () -> Unit,
    onTab: (Int) -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val travelTracks by TravelStore.tracks.collectAsState()
    val backupStatus by TravelSync.backupStatus.collectAsState()
    val importStatus by TravelSync.importStatus.collectAsState()
    val currentLocation = rememberCurrentLocation()
    var coveredCenter by remember {
        mutableStateOf(CoveredTrackFilter.HYDERABAD_LAT to CoveredTrackFilter.HYDERABAD_LNG)
    }
    var coveredCenterLocked by remember { mutableStateOf(false) }
    var coveredSelection by remember { mutableStateOf<CoveredSelection?>(null) }
    var mapModeName by rememberSaveable { mutableStateOf(FindMapMode.PARKED.name) }
    var intensity by rememberSaveable { mutableStateOf(false) }
    var fitToken by remember { mutableStateOf(0) }
    val mapMode = remember(mapModeName) {
        runCatching { FindMapMode.valueOf(mapModeName) }.getOrDefault(FindMapMode.PARKED)
    }

    LaunchedEffect(currentLocation) {
        val fix = currentLocation ?: return@LaunchedEffect
        TravelSync.adoptExternalLocation(fix)
        if (!coveredCenterLocked) {
            coveredCenter = fix.latitude to fix.longitude
            coveredCenterLocked = true
        }
    }

    LaunchedEffect(travelTracks, coveredCenter) {
        val center = coveredCenter
        coveredSelection = withContext(Dispatchers.Default) {
            CoveredTrackFilter.select(travelTracks, center.first, center.second)
        }
    }
    val timelinePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val name = queryDisplayName(context, uri)
                val result = TravelSync.importTimeline(uri, name)
                if (result.error == null) fitToken++
            }
        }
    }
    val totalCoveredKm = (coveredSelection?.totalDistanceM ?: 0.0) / 1000.0
    val coveredRouteCount = coveredSelection?.sourceCount ?: 0

    JupiterShell(
        title = "Find",
        kicker = "",
        activeTab = activeTab,
        onTab = onTab,
        onSettings = onSettings,
        scrollable = false,
        topBar = {
            FindHeader(mapMode) { mapModeName = it.name }
        },
    ) {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberPersistentScrollState()),
        ) {
            FindMapCard(
                mode = mapMode,
                intensity = intensity,
                onIntensityChange = { intensity = it },
                spot = spot,
                tracks = coveredSelection?.tracks.orEmpty(),
                centerLat = coveredCenter.first,
                centerLng = coveredCenter.second,
                loadingCovered = coveredSelection?.let {
                    it.tracks.isEmpty() && it.pendingRoadMatch > 0
                } ?: true,
                fitToken = fitToken,
            )
            Spacer(Modifier.height(12.dp))
            if (mapMode == FindMapMode.PARKED) {
                ParkingInfoCard(spot, address, loading, distanceM, bearing, heading,
                    compassAvailable, locationGranted, onNavigate, onShare, onSaveCurrent)
            } else {
                CoveredMapCard(
                    trackCount = coveredRouteCount,
                    totalKm = totalCoveredKm,
                    pendingRoadMatch = coveredSelection?.pendingRoadMatch ?: 0,
                    backup = backupStatus,
                    importStatus = importStatus,
                    onImport = {
                        timelinePicker.launch(arrayOf(
                            "application/json",
                            "text/plain",
                            "application/octet-stream",
                            "*/*",
                        ))
                    },
                    onSync = { scope.launch { TravelSync.syncNow() } },
                )
            }
            Spacer(Modifier.height(12.dp))
            SignalsCard(signals, onOpenSignals, onOpenSignalList)
            // Clear the floating bottom tab bar.
            Spacer(Modifier.height(112.dp))
        }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String {
    return runCatching {
        context.contentResolver.query(
            uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null, null, null,
        )?.use { c ->
            if (c.moveToFirst()) c.getString(0).orEmpty() else ""
        }.orEmpty()
    }.getOrDefault("").ifBlank { "timeline.json" }
}

/** Which part of the Signals section the Find tab is showing. */
private enum class SignalsView { CARD, DETAILS, LIST }

/** Find tab: a phone-GPS parked-location helper. The BLE cluster cannot be
 * found once the ignition is off, so there is no "Find my cluster" control. */
@Composable
fun FindScreenV2(
    activeTab: Int?,
    onTab: (Int) -> Unit,
    onSettings: () -> Unit,
    onRequestLocationPermission: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val spot by ParkingRepository.spot.collectAsState()
    val current = rememberCurrentLocation()
    val heading = rememberDeviceHeading()
    val address = if (spot != null) reverseAddress(spot!!.lat, spot!!.lng) else null
    val loading = spot != null && address == null
    val bearing = remember(current, spot) {
        if (current != null && spot != null) bearingTo(current!!, spot!!) else 0f
    }
    val distanceM = remember(current, spot) {
        if (current != null && spot != null) {
            val result = FloatArray(1)
            Location.distanceBetween(current!!.latitude, current!!.longitude,
                spot!!.lat, spot!!.lng, result)
            result[0]
        } else null
    }
    fun tick() = haptic.performHapticFeedback(HapticFeedbackType.LongPress)

    val junctions by SignalRepository.junctions.collectAsState()
    val allSamples by SignalRepository.samples.collectAsState()
    val candidates by SignalRepository.candidates.collectAsState()
    val lastDeleted by SignalRepository.lastDeleted.collectAsState()
    val autoLearningOn by SignalRepository.autoLearning.collectAsState()
    var signalsView by remember { mutableStateOf(SignalsView.CARD) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var detailSide by remember { mutableStateOf(Side.NORTH) }
    // Details can be opened from the card or from the junction list; back
    // (system button and the in-app Back alike) returns to whichever one
    // opened it. List/List-inner screens step back one level at a time
    // instead of jumping straight Home.
    var detailsReturnView by remember { mutableStateOf(SignalsView.CARD) }
    fun signalsGoBack() {
        signalsView = when (signalsView) {
            SignalsView.DETAILS -> detailsReturnView
            SignalsView.LIST -> SignalsView.CARD
            SignalsView.CARD -> SignalsView.CARD
        }
    }
    BackHandler(enabled = activeTab == 3 && signalsView != SignalsView.CARD) {
        signalsGoBack()
    }
    // Keeps each Signals sub-view's scroll while another one is shown.
    val signalStates = rememberSaveableStateHolder()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    // Next junction ahead along the travel heading, so close junctions
    // (TNGOS / IRDAI ~170 m apart) do not disagree with the cluster card.
    // Falls back to plain nearest when no heading is available.
    val nearest = remember(current, junctions, heading, nowMs / 30_000L) {
        val loc = current
        val bearing = if (loc != null && loc.hasBearing()) loc.bearing else heading
        val ahead = if (loc != null && bearing >= 0f) {
            SignalJunctionSelector.select(
                loc.latitude, loc.longitude, bearing,
                SignalRepository.junctionsWithin(loc.latitude, loc.longitude, 2_000.0),
                eligible = { _, _ -> true },
            )
        } else null
        ahead ?: if (loc != null) SignalRepository.nearest(loc.latitude, loc.longitude, 2_000.0)
        else junctions.firstOrNull()
    }
    val nearestDistanceM = remember(current, nearest) {
        val loc = current
        val junction = nearest
        if (loc != null && junction != null) {
            distanceM(loc.latitude, loc.longitude, junction.lat, junction.lng).toFloat()
        } else null
    }
    val liveSide = remember(current, heading) {
        val fix = current
        if (fix != null && fix.hasBearing()) Side.of(fix.bearing) else Side.of(heading)
    }
    // All sides reconciled together: the card's countdown must never
    // show this approach green while a sibling approach is green too.
    val cardModels = remember(nearest, nowMs / 30_000L, allSamples.size) {
        nearest?.let { SignalRepository.modelsFor(it.id, nowMs) } ?: emptyMap()
    }
    val model = cardModels[liveSide]
    val sampleCounts = remember(junctions, allSamples) {
        allSamples.groupingBy { it.junctionId }.eachCount()
    }
    val signalsUi = SignalsUi(
        junction = nearest,
        distanceM = nearestDistanceM,
        side = liveSide,
        model = model,
        prediction = predictForSide(cardModels, liveSide, nowMs),
        samples = nearest?.let { sampleCounts[it.id] ?: 0 } ?: 0,
        junctionCount = junctions.size,
        sideCounts = Side.values().map { side ->
            allSamples.count { it.junctionId == nearest?.id && it.side == side }
        },
        near = (nearestDistanceM ?: Float.MAX_VALUE) < 250f,
    )

    AnimatedContent(
        targetState = signalsView,
        transitionSpec = {
            // Deeper views (details/list) come in from the right; going back
            // to the card comes in from the left.
            val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
            (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { dir * it / 5 }) togetherWith
                (fadeOut(tween(160)) +
                    slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { -dir * it / 8 })
        },
        label = "signalsView",
    ) { view ->
    signalStates.SaveableStateProvider(view.name + (selectedId ?: "")) {
        when (view) {
        SignalsView.CARD -> FindView(
            spot = spot,
            address = address,
            loading = loading,
            distanceM = distanceM,
            bearing = bearing,
            heading = heading,
            compassAvailable = current != null,
            locationGranted = hasLocation(context),
            activeTab = activeTab,
            savedAtMs = spot?.atMs ?: 0L,
            onSaved = {},
            onNavigate = {
                tick()
                val dest = spot?.let { "${it.lat},${it.lng}" } ?: return@FindView
                val uri = Uri.parse(
                    "https://www.google.com/maps/dir/?api=1&destination=$dest&travelmode=walking")
                val maps = Intent(Intent.ACTION_VIEW, uri)
                    .setPackage("com.google.android.apps.maps")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { context.startActivity(maps) }.isFailure) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("google.navigation:q=$dest&mode=w"))
                            .setPackage("com.google.android.apps.maps")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            },
            onShare = {
                tick()
                val link = spot?.let { "https://www.google.com/maps/search/?api=1&query=${it.lat},${it.lng}" }
                    ?: return@FindView
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Scooter parked here: $link")
                }
                runCatching {
                    context.startActivity(Intent.createChooser(send, "Share location"))
                }
            },
            onSaveCurrent = {
                tick()
                if (!hasLocation(context)) {
                    onRequestLocationPermission()
                } else {
                    val fix = current
                    if (fix != null) {
                        ParkingRepository.save(fix.latitude, fix.longitude, fix.accuracy,
                            System.currentTimeMillis(), approximate = fix.accuracy > 50f)
                        ClusterRepository.requestAppStateBackup()
                    } else {
                        ClusterRepository.refreshParkedLocation()
                    }
                }
            },
            signals = signalsUi,
            onOpenSignals = {
                selectedId = nearest?.id
                detailSide = nearest?.let { j ->
                    if (liveSide == j.missingSide) j.sides.first() else liveSide
                } ?: liveSide
                detailsReturnView = SignalsView.CARD
                signalsView = SignalsView.DETAILS
            },
            onOpenSignalList = { signalsView = SignalsView.LIST },
            onTab = onTab,
            onSettings = onSettings,
        )

        SignalsView.LIST -> JupiterShell("Signals", "ALL JUNCTIONS", activeTab, onTab, onSettings) {
            SignalListContent(
                junctions = junctions,
                sampleCounts = sampleCounts,
                candidates = candidates,
                lastDeleted = lastDeleted,
                onRestore = { SignalRepository.restoreLastDeleted() },
                onOpen = {
                    selectedId = it.id
                    detailSide = if (liveSide == it.missingSide) it.sides.first() else liveSide
                    detailsReturnView = SignalsView.LIST
                    signalsView = SignalsView.DETAILS
                },
                onBack = { signalsGoBack() },
                onImport = { SignalRepository.importJunctions(it) },
            )
        }

        SignalsView.DETAILS -> {
            val junction = junctions.firstOrNull { it.id == selectedId }
            if (junction == null) {
                JupiterShell("Signals", "JUNCTION", activeTab, onTab, onSettings) {
                    Text("This junction no longer exists.", fontSize = 14.sp,
                        color = JupiterColors.OnSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton("Back", { signalsGoBack() })
                }
            } else {
                val junctionSamples = allSamples.filter { it.junctionId == junction.id }
                // Every side's model, reconciled into one cycle: they carry
                // the learned cycle order, and arbitrating among them keeps
                // two sides from ever showing green at the same moment.
                val sideModels = remember(junction.id, nowMs / 30_000L,
                    junctionSamples.size) {
                    SignalRepository.modelsFor(junction.id, nowMs)
                }
                val detailModel = sideModels[detailSide]
                JupiterShell("Signals", "JUNCTION", activeTab, onTab, onSettings) {
                    SignalDetailsContent(
                        junction = junction,
                        samples = junctionSamples,
                        side = detailSide,
                        onSide = { detailSide = it },
                        model = detailModel,
                        prediction = predictForSide(sideModels, detailSide, nowMs),
                        sideModels = sideModels,
                        onBack = { signalsGoBack() },
                        onRename = { SignalRepository.rename(junction.id, it) },
                        onDelete = {
                            SignalRepository.remove(junction.id)
                            signalsView = SignalsView.LIST
                        },
                        onRecorded = { side, s ->
                            SignalRepository.addRecordedSegment(junction.id, side,
                                s.color, s.startMs, s.durationMs)
                        },
                        autoLearningOn = autoLearningOn,
                        onAutoLearning = { SignalRepository.setAutoLearning(it) },
                        onClearSamples = {
                            SignalRepository.clearSamples(junction.id)
                        },
                        onDeleteSample = {
                            SignalRepository.removeSample(it)
                        },
                        onUndoSampleDelete = {
                            SignalRepository.addSample(it)
                        },
                    )
                }
            }
        }
        }
        }
    }
}

@Preview(showBackground = true, name = "No location saved")
@Composable
private fun PreviewFindEmpty() {
    JupiterConnectTheme {
        FindView(
            spot = null, address = null, loading = false, distanceM = null,
            bearing = 0f, heading = 0f, compassAvailable = false,
            locationGranted = true, activeTab = 3, savedAtMs = 0L,
            onSaved = {}, onNavigate = {}, onShare = {}, onSaveCurrent = {},
            signals = SignalsUi(), onOpenSignals = {}, onOpenSignalList = {},
            onTab = {}, onSettings = {},
        )
    }
}

@Preview(showBackground = true, name = "Saved location")
@Composable
private fun PreviewFindSaved() {
    JupiterConnectTheme {
        FindView(
            spot = ParkingSpot(17.3850, 78.4867, 12f,
                System.currentTimeMillis() - 2 * 3_600_000L - 15 * 60_000L,
                note = "Level 2, near the lift"),
            address = "Rajiv Gandhi International Airport Road",
            loading = false, distanceM = 840f, bearing = 62f, heading = 10f,
            compassAvailable = true, locationGranted = true,
            activeTab = 3, savedAtMs = System.currentTimeMillis(),
            onSaved = {}, onNavigate = {}, onShare = {}, onSaveCurrent = {},
            signals = SignalsUi(), onOpenSignals = {}, onOpenSignalList = {},
            onTab = {}, onSettings = {},
        )
    }
}

@Preview(showBackground = true, name = "Loading")
@Composable
private fun PreviewFindLoading() {
    JupiterConnectTheme {
        FindView(
            spot = ParkingSpot(17.3850, 78.4867, 12f, System.currentTimeMillis() - 900_000L),
            address = null, loading = true, distanceM = null,
            bearing = 0f, heading = 0f, compassAvailable = false,
            locationGranted = true, activeTab = 3, savedAtMs = 0L,
            onSaved = {}, onNavigate = {}, onShare = {}, onSaveCurrent = {},
            signals = SignalsUi(), onOpenSignals = {}, onOpenSignalList = {},
            onTab = {}, onSettings = {},
        )
    }
}

package com.jupiterconnect.ui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.net.Uri
import android.view.MotionEvent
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jupiterconnect.session.ParkingSpot
import com.jupiterconnect.travel.BackupStatus
import com.jupiterconnect.travel.CoveredTrackFilter
import com.jupiterconnect.travel.TravelTrack
import com.jupiterconnect.ui.theme.JupiterColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import java.text.NumberFormat
import java.util.Locale

enum class FindMapMode { PARKED, COVERED }

@Composable
internal fun FindHeader(mode: FindMapMode, onMode: (FindMapMode) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Find",
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            color = JupiterColors.OnSurface,
        )
        Spacer(Modifier.weight(1f))
        FindModeToggle(mode, onMode)
    }
}

@Composable
internal fun FindModeToggle(mode: FindMapMode, onMode: (FindMapMode) -> Unit) {
    Row(
        Modifier.height(42.dp)
            .clip(RoundedCornerShape(21.dp))
            .background(JupiterColors.Low)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FindModeChip("Parked", mode == FindMapMode.PARKED) {
            onMode(FindMapMode.PARKED)
        }
        FindModeChip("Covered", mode == FindMapMode.COVERED) {
            onMode(FindMapMode.COVERED)
        }
    }
}

@Composable
private fun FindModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) JupiterColors.Red else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) androidx.compose.ui.graphics.Color.White
            else JupiterColors.OnSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
internal fun FindMapCard(
    mode: FindMapMode,
    intensity: Boolean,
    onIntensityChange: (Boolean) -> Unit,
    spot: ParkingSpot?,
    tracks: List<TravelTrack>,
    centerLat: Double,
    centerLng: Double,
    loadingCovered: Boolean,
    fitToken: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    var map by remember { mutableStateOf<MapView?>(null) }
    val travelOverlay = remember { TravelOverlay(context) }
    val locationOverlay = remember { CurrentLocationOverlay(context) }
    val pinOverlay = remember { ParkedPinOverlay(spot) }
    val coveredCenter = remember(centerLat, centerLng) { GeoPoint(centerLat, centerLng) }

    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> map?.onResume()
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> map?.onPause()
                else -> Unit
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose {
            lifecycle.lifecycle.removeObserver(observer)
            map?.onPause()
        }
    }

    LaunchedEffect(tracks, intensity) {
        travelOverlay.setIntensity(intensity)
        withContext(Dispatchers.Default) { travelOverlay.buildSegments(tracks) }
        map?.postInvalidate()
    }

    LaunchedEffect(map, mode, fitToken, spot?.atMs, centerLat, centerLng) {
        val m = map ?: return@LaunchedEffect
        when (mode) {
            FindMapMode.PARKED -> {
                val s = spot
                if (s != null) {
                    m.post {
                        runCatching {
                            m.controller.setZoom(16.0)
                            m.controller.animateTo(GeoPoint(s.lat, s.lng))
                        }
                    }
                }
            }
            FindMapMode.COVERED -> {
                // Covered opens as a close current-location map. The 30 km
                // data filter supplies the roads; the camera must not fit the
                // whole region and zoom out to city/state scale.
                m.post {
                    runCatching {
                        m.controller.setZoom(CoveredTrackFilter.CAMERA_ZOOM)
                        m.controller.animateTo(coveredCenter)
                    }
                }
            }
        }
    }

    Box(
        modifier.fillMaxWidth().height(300.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(JupiterColors.Low)
            .border(1.dp, JupiterColors.Outline, RoundedCornerShape(24.dp)),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                configureOsmdroid(ctx)
                MapView(ctx).apply {
                    setTileSource(mapTileSource())
                    setMultiTouchControls(true)
                    setBuiltInZoomControls(false)
                    setHorizontalMapRepetitionEnabled(false)
                    setVerticalMapRepetitionEnabled(false)
                    isTilesScaledToDpi = true
                    controller.setZoom(13.0)
                    val initial = spot
                    if (initial != null) controller.setCenter(GeoPoint(initial.lat, initial.lng))
                    else controller.setCenter(GeoPoint(17.3850, 78.4867))
                    // The map now lives inside the scrolling Find page. Claim
                    // the gesture on DOWN so vertical panning moves the map
                    // instead of scrolling the card list underneath it.
                    setOnTouchListener { view, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN ->
                                view.parent?.requestDisallowInterceptTouchEvent(true)
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                                view.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        false
                    }
                    overlays.add(travelOverlay)
                    overlays.add(locationOverlay)
                    overlays.add(pinOverlay)
                    map = this
                }
            },
            update = { m ->
                pinOverlay.setSpot(spot)
                pinOverlay.setEnabled(mode == FindMapMode.PARKED)
                travelOverlay.setEnabled(mode == FindMapMode.COVERED)
                locationOverlay.setLocation(centerLat, centerLng)
                locationOverlay.setEnabled(mode == FindMapMode.COVERED)
                m.invalidate()
            },
        )

        if (mode == FindMapMode.COVERED) {
            Row(
                Modifier.align(Alignment.TopStart).padding(10.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.88f))
                    .padding(3.dp),
            ) {
                MapMiniChip("Normal", !intensity) { onIntensityChange(false) }
                MapMiniChip("Intensity", intensity) { onIntensityChange(true) }
            }
            if (!loadingCovered && tracks.isEmpty()) {
                Text(
                    "No car, bike or metro roads in this area",
                    fontSize = 12.sp,
                    color = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.align(Alignment.Center)
                        .clip(RoundedCornerShape(12.dp))
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.8f))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    maxLines = 1,
                )
            }
        }

        Text(
            "© OpenStreetMap",
            fontSize = 9.sp,
            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.82f),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 5.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.42f))
                .clickable {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://www.openstreetmap.org/copyright"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                .padding(horizontal = 5.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun MapMiniChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(30.dp).clip(RoundedCornerShape(9.dp))
            .background(if (selected) JupiterColors.Red else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            color = if (selected) androidx.compose.ui.graphics.Color.White
            else JupiterColors.OnSurfaceVariant,
        )
    }
}

@Composable
internal fun CoveredMapCard(
    trackCount: Int,
    totalKm: Double,
    pendingRoadMatch: Int,
    backup: BackupStatus,
    importStatus: String?,
    onImport: () -> Unit,
    onSync: () -> Unit,
) {
    val numberFormat = rememberNumberFormat()
    val distance = remember(totalKm) {
        numberFormat.apply {
            maximumFractionDigits = if (totalKm < 100.0) 1 else 0
            minimumFractionDigits = 0
        }.format(totalKm)
    }
    val routes = remember(trackCount) {
        NumberFormat.getIntegerInstance(Locale.US).format(trackCount)
    }
    val statusText = when (backup) {
        BackupStatus.SYNCING -> "Backing up…"
        BackupStatus.BACKED_UP -> "Cloud backup complete"
        BackupStatus.PENDING -> "Waiting for cloud backup"
        BackupStatus.OFFLINE -> "Offline · saved on this phone"
        BackupStatus.IDLE -> "Saved on this phone"
    }
    val statusColor = when (backup) {
        BackupStatus.SYNCING, BackupStatus.PENDING -> JupiterColors.Red
        BackupStatus.BACKED_UP -> JupiterColors.OnSurface
        BackupStatus.OFFLINE, BackupStatus.IDLE -> JupiterColors.OnSurfaceVariant
    }

    RedCard {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                distance,
                fontSize = 38.sp,
                fontWeight = FontWeight.Bold,
                color = JupiterColors.OnSurface,
                maxLines = 1,
            )
            Spacer(Modifier.width(5.dp))
            Text(
                "km",
                fontSize = 16.sp,
                color = JupiterColors.OnSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text("$routes routes", fontSize = 14.sp, color = JupiterColors.OnSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Text("Since 23 May 2026", fontSize = 14.sp, color = JupiterColors.OnSurfaceVariant)
        Text(
            "Car, bike and metro only · 30 km area",
            fontSize = 12.sp,
            color = JupiterColors.OnSurfaceVariant,
        )
        if (pendingRoadMatch > 0) {
            Spacer(Modifier.height(3.dp))
            Text(
                "Snapping roads · $pendingRoadMatch left",
                fontSize = 12.sp,
                color = JupiterColors.Accent,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(statusColor),
            )
            Spacer(Modifier.width(7.dp))
            Text(statusText, fontSize = 13.sp, color = statusColor, maxLines = 1)
        }
        if (!importStatus.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(importStatus, fontSize = 12.sp, color = JupiterColors.Accent)
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(
                "Import Timeline",
                onImport,
                Modifier.weight(1f),
            )
            SecondaryButton(
                if (backup == BackupStatus.SYNCING) "Backing up…" else "Back up now",
                onSync,
                Modifier.weight(1f),
                enabled = backup != BackupStatus.SYNCING,
            )
        }
    }
}

@Composable
private fun rememberNumberFormat(): NumberFormat = remember {
    NumberFormat.getNumberInstance(Locale.US)
}

/** Current-location dot drawn above covered roads, never intercepting touches. */
private class CurrentLocationOverlay(context: Context) : Overlay() {
    private val density = context.resources.displayMetrics.density
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EB0028")
        style = Paint.Style.FILL
    }
    private val point = Point()
    private var lat = CoveredTrackFilter.HYDERABAD_LAT
    private var lng = CoveredTrackFilter.HYDERABAD_LNG

    fun setLocation(newLat: Double, newLng: Double) {
        lat = newLat
        lng = newLng
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val projection: Projection = mapView.projection
        projection.toPixels(GeoPoint(lat, lng), point)
        val x = point.x.toFloat()
        val y = point.y.toFloat()
        canvas.drawCircle(x, y, 10f * density, halo)
        canvas.drawCircle(x, y, 6f * density, dot)
    }
}

package com.jupiterconnect.ui

import android.content.Intent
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
import com.jupiterconnect.travel.TravelTrack
import com.jupiterconnect.ui.theme.JupiterColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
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
    fitToken: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    var map by remember { mutableStateOf<MapView?>(null) }
    val travelOverlay = remember { TravelOverlay(context) }
    val pinOverlay = remember { ParkedPinOverlay(spot) }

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

    LaunchedEffect(mode, fitToken, spot?.atMs, tracks.isNotEmpty()) {
        val m = map ?: return@LaunchedEffect
        when (mode) {
            FindMapMode.PARKED -> {
                val s = spot
                if (s != null) {
                    m.controller.setZoom(16.0)
                    m.controller.animateTo(GeoPoint(s.lat, s.lng))
                }
            }
            FindMapMode.COVERED -> if (tracks.isNotEmpty()) fitTracks(m, tracks)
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
                    overlays.add(pinOverlay)
                    map = this
                }
            },
            update = { m ->
                pinOverlay.setSpot(spot)
                pinOverlay.setEnabled(mode == FindMapMode.PARKED)
                travelOverlay.setEnabled(mode == FindMapMode.COVERED)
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

private suspend fun fitTracks(map: MapView, tracks: List<TravelTrack>) {
    if (tracks.isEmpty()) return
    val box = withContext(Dispatchers.Default) {
        var n = -90.0
        var s = 90.0
        var e = -180.0
        var w = 180.0
        for (t in tracks) {
            n = maxOf(n, t.maxLat)
            s = minOf(s, t.minLat)
            e = maxOf(e, t.maxLng)
            w = minOf(w, t.minLng)
        }
        if (n <= s || e <= w) null else BoundingBox(n, e, s, w)
    } ?: return
    map.post { runCatching { map.zoomToBoundingBox(box, true, 90) } }
}

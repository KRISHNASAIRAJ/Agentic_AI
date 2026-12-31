package com.jupiterconnect.ui

import android.content.Intent
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.net.Uri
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
import com.jupiterconnect.ui.theme.JupiterMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView

enum class FindMapMode { PARKED, COVERED }

@Composable
internal fun FindModeToggle(mode: FindMapMode, onMode: (FindMapMode) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(46.dp)
            .clip(RoundedCornerShape(JupiterMetrics.Button))
            .background(JupiterColors.Low)
            .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Button))
            .padding(4.dp),
    ) {
        FindModeChip("Parked", mode == FindMapMode.PARKED, Modifier.weight(1f)) {
            onMode(FindMapMode.PARKED)
        }
        FindModeChip("Covered", mode == FindMapMode.COVERED, Modifier.weight(1f)) {
            onMode(FindMapMode.COVERED)
        }
    }
}

@Composable
private fun FindModeChip(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(11.dp))
            .background(if (selected) JupiterColors.Red else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) androidx.compose.ui.graphics.Color.White
            else JupiterColors.OnSurfaceVariant,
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
            .clip(RoundedCornerShape(JupiterMetrics.Card))
            .background(JupiterColors.Low)
            .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Card)),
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
                    controller.setZoom(13.0)
                    val initial = spot
                    if (initial != null) controller.setCenter(GeoPoint(initial.lat, initial.lng))
                    else controller.setCenter(GeoPoint(17.3850, 78.4867))
                    overlayManager.tilesOverlay.setColorFilter(
                        ColorMatrixColorFilter(darkMapMatrix()))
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
                Modifier.align(Alignment.TopEnd).padding(10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(JupiterColors.NavPill.copy(alpha = 0.92f))
                    .border(1.dp, JupiterColors.Outline, RoundedCornerShape(12.dp))
                    .padding(3.dp),
            ) {
                MapMiniChip("Normal", !intensity) { onIntensityChange(false) }
                MapMiniChip("Intensity", intensity) { onIntensityChange(true) }
            }
        }

        Text(
            "© OpenStreetMap",
            fontSize = 9.sp,
            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.72f),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 5.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f))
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
    firstDay: String,
    backup: BackupStatus,
    importStatus: String?,
    onImport: () -> Unit,
    onSync: () -> Unit,
) {
    RedCard(bar = true) {
        Label("COVERED ROADS")
        Spacer(Modifier.height(4.dp))
        Text(
            if (trackCount == 0) "No roads recorded yet"
            else "$trackCount routes · ${"%.0f".format(totalKm)} km",
            fontSize = 18.sp, fontWeight = FontWeight.Medium, color = JupiterColors.OnSurface,
        )
        if (firstDay.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text("Since $firstDay", fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            when (backup) {
                BackupStatus.SYNCING -> "Backing up…"
                BackupStatus.BACKED_UP -> "Cloud backup complete"
                BackupStatus.PENDING -> "Waiting for cloud backup"
                BackupStatus.OFFLINE -> "Offline · saved on this phone"
                BackupStatus.IDLE -> "Saved on this phone"
            },
            fontSize = 12.sp,
            color = if (backup == BackupStatus.BACKED_UP) JupiterColors.OnSurface
            else JupiterColors.OnSurfaceVariant,
        )
        if (!importStatus.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(importStatus, fontSize = 12.sp, color = JupiterColors.Accent)
        }
        Spacer(Modifier.height(12.dp))
        PrimaryButton("Import Timeline", onImport, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Back up now", onSync, Modifier.fillMaxWidth())
    }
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

private fun darkMapMatrix(): ColorMatrix = ColorMatrix(floatArrayOf(
    0.30f, 0.34f, 0.12f, 0f, 0f,
    0.30f, 0.34f, 0.12f, 0f, 0f,
    0.30f, 0.34f, 0.12f, 0f, 0f,
    0f, 0f, 0f, 1f, 0f,
))

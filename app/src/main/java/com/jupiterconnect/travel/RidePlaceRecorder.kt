package com.jupiterconnect.travel

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.jupiterconnect.protocol.isPlusCodeText
import com.jupiterconnect.session.RideStore
import com.jupiterconnect.traffic.TrafficClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Captures each ride's from/to coordinates and best-effort place names.
 * Coordinates are the important cloud field; geocoding failures never block
 * ride finalisation or upload.
 */
object RidePlaceRecorder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun captureStart(context: Context, rideStartedAt: Long) {
        if (rideStartedAt <= 0L) return
        val app = context.applicationContext
        scope.launch {
            val location = currentLocation(app) ?: return@launch
            RideStore.updateRidePlaces(
                rideStartedAt,
                fromLat = location.latitude,
                fromLng = location.longitude,
            )
            val name = geocode(app, location.latitude, location.longitude)
            RideStore.updateRidePlaces(rideStartedAt, fromPlace = name)
        }
    }

    fun captureEndAsync(
        context: Context,
        rideStartedAt: Long,
        onComplete: (() -> Unit)? = null,
    ) {
        if (rideStartedAt <= 0L) {
            onComplete?.invoke()
            return
        }
        scope.launch {
            try {
                captureEnd(context, rideStartedAt)
            } finally {
                onComplete?.invoke()
            }
        }
    }

    suspend fun captureEnd(context: Context, rideStartedAt: Long) {
        if (rideStartedAt <= 0L) return
        val app = context.applicationContext
        val location = currentLocation(app) ?: return
        RideStore.updateRidePlaces(
            rideStartedAt,
            toLat = location.latitude,
            toLng = location.longitude,
        )
        val name = geocode(app, location.latitude, location.longitude)
        RideStore.updateRidePlaces(rideStartedAt, toPlace = name)
    }

    private fun currentLocation(context: Context): Location? {
        val fine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return TravelSync.latestLocation()
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return TravelSync.latestLocation()
        val providers = buildList {
            if (fine) {
                add(LocationManager.GPS_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
            }
            if (coarse) add(LocationManager.NETWORK_PROVIDER)
        }.filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        val cached = providers.mapNotNull { p ->
            runCatching { manager.getLastKnownLocation(p) }.getOrNull()
        }.maxByOrNull { it.time }
        val travel = TravelSync.latestLocation()
        return listOfNotNull(cached, travel).maxByOrNull { it.time }
    }

    private suspend fun geocode(context: Context, lat: Double, lng: Double): String? =
        withContext(Dispatchers.IO) {
            val androidName = runCatching {
                @Suppress("DEPRECATION")
                val addresses = android.location.Geocoder(context, Locale.getDefault())
                    .getFromLocation(lat, lng, 1)
                val a = addresses?.firstOrNull()
                a?.thoroughfare?.takeIf { it.isUsablePlace() }
                    ?: a?.featureName?.takeIf { it.isUsablePlace() }
                    ?: a?.locality?.takeIf { it.isUsablePlace() }
                    ?: a?.subLocality?.takeIf { it.isUsablePlace() }
            }.getOrNull()
            androidName ?: TrafficClient.reversePlace(lat, lng)?.takeIf { it.isUsablePlace() }
        }

    private fun String?.isUsablePlace(): Boolean =
        !this.isNullOrBlank() && !isPlusCodeText(this.trim())
}

package com.jupiterconnect.session

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One parked scooter spot. Coordinates, accuracy and time come from the phone's
 * GPS; note, photo and reminder are rider extras kept alongside them.
 */
data class ParkingSpot(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float = 0f,
    val atMs: Long,
    val approximate: Boolean = false,
    val note: String = "",
    val photoUri: String = "",
    val reminderAtMs: Long = 0L,
    val extrasUpdatedAtMs: Long = 0L,
) {
    val coordinates: String get() = "%.5f, %.5f".format(lat, lng)
}

/**
 * Local source of truth for the Find tab. SharedPreferences is used to match
 * the rest of the app and to keep the spot across APK updates. RideStore is
 * kept in step because the weather fallback and cloud app-state read it too.
 */
object ParkingRepository {
    private const val PREFS = "jupiter_parking"
    private const val KEY_LAT = "lat"
    private const val KEY_LNG = "lng"
    private const val KEY_ACCURACY = "accuracy_m"
    private const val KEY_AT = "at_ms"
    private const val KEY_APPROX = "approximate"
    private const val KEY_NOTE = "note"
    private const val KEY_PHOTO = "photo_uri"
    private const val KEY_REMINDER = "reminder_at_ms"
    private const val KEY_EXTRAS_UPDATED = "extras_updated_at_ms"

    private var prefs: SharedPreferences? = null
    private val _spot = MutableStateFlow<ParkingSpot?>(null)
    val spot: StateFlow<ParkingSpot?> = _spot.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val p = prefs ?: return
        if (p.contains(KEY_AT)) {
            _spot.value = ParkingSpot(
                lat = java.lang.Double.longBitsToDouble(p.getLong(KEY_LAT, 0L)),
                lng = java.lang.Double.longBitsToDouble(p.getLong(KEY_LNG, 0L)),
                accuracyM = p.getFloat(KEY_ACCURACY, 0f),
                atMs = p.getLong(KEY_AT, 0L),
                approximate = p.getBoolean(KEY_APPROX, false),
                note = p.getString(KEY_NOTE, "").orEmpty(),
                photoUri = p.getString(KEY_PHOTO, "").orEmpty(),
                reminderAtMs = p.getLong(KEY_REMINDER, 0L),
                extrasUpdatedAtMs = p.getLong(KEY_EXTRAS_UPDATED, 0L),
            )
        } else {
            // First run after the update: adopt the spot the BLE service saved
            // so the history is not emptied by the new screen.
            RideStore.parkedLocation.value?.let { old ->
                save(old.lat, old.lng, old.accuracyM, old.atMs, old.approximate)
            }
        }
    }

    /** Store a new parking event, keeping the rider's note/photo/reminder. */
    fun save(
        lat: Double,
        lng: Double,
        accuracyM: Float = 0f,
        atMs: Long = System.currentTimeMillis(),
        approximate: Boolean = false,
    ) {
        val previous = _spot.value
        val spot = ParkingSpot(
            lat, lng, accuracyM, atMs, approximate,
            note = previous?.note.orEmpty(),
            photoUri = previous?.photoUri.orEmpty(),
            reminderAtMs = previous?.reminderAtMs ?: 0L,
            extrasUpdatedAtMs = previous?.extrasUpdatedAtMs ?: 0L,
        )
        _spot.value = spot
        RideStore.saveParkedLocation(lat, lng, atMs, approximate, accuracyM)
        persist(spot)
    }

    /** Update note/photo/reminder without touching the saved coordinates. */
    fun updateExtras(
        note: String? = null,
        photoUri: String? = null,
        reminderAtMs: Long? = null,
    ) {
        val current = _spot.value ?: return
        val updated = current.copy(
            note = note ?: current.note,
            photoUri = photoUri ?: current.photoUri,
            reminderAtMs = reminderAtMs ?: current.reminderAtMs,
            extrasUpdatedAtMs = System.currentTimeMillis(),
        )
        _spot.value = updated
        persist(updated)
    }

    fun clear() {
        _spot.value = null
        prefs?.edit()?.clear()?.apply()
    }

    private fun persist(spot: ParkingSpot) {
        val p = prefs ?: return
        p.edit()
            .putLong(KEY_LAT, java.lang.Double.doubleToRawLongBits(spot.lat))
            .putLong(KEY_LNG, java.lang.Double.doubleToRawLongBits(spot.lng))
            .putFloat(KEY_ACCURACY, spot.accuracyM)
            .putLong(KEY_AT, spot.atMs)
            .putBoolean(KEY_APPROX, spot.approximate)
            .putString(KEY_NOTE, spot.note)
            .putString(KEY_PHOTO, spot.photoUri)
            .putLong(KEY_REMINDER, spot.reminderAtMs)
            .putLong(KEY_EXTRAS_UPDATED, spot.extrasUpdatedAtMs)
            .commit() // a parking save is often followed by the app being killed
    }
}

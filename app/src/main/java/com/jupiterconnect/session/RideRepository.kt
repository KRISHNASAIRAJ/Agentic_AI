package com.jupiterconnect.session

import android.content.Context

/**
 * Read-side repository for the home-screen widget.
 *
 * Jupiter Connect has no Room database: the Rides tab and the widget both read
 * the same local ride store (SharedPreferences-backed `RideStore`), so this is
 * the authoritative "local ride database" for this app.
 */
object RideRepository {
    fun getLatestRide(context: Context): Ride? {
        RideStore.init(context.applicationContext)
        return RideStore.rides.value.maxByOrNull { it.startedAt }
    }
}

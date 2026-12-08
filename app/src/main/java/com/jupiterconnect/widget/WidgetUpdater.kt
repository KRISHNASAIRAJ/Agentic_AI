package com.jupiterconnect.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.jupiterconnect.MainActivity
import com.jupiterconnect.R
import com.jupiterconnect.session.RideDurationFormatter
import com.jupiterconnect.session.RideRepository

/**
 * Pushes fresh ride data to every placed widget. Called only when a ride is
 * saved and after a successful cloud sync - no polling, no BLE, no GPS.
 *
 * Classic RemoteViews on purpose: the previous Glance widget repeatedly
 * failed to load on real launchers ("An error occurred while loading
 * widget") across two layout fixes, while a plain RemoteViews layout has
 * no session/rasterization step that can fail that way.
 */
object WidgetUpdater {

    fun refresh(context: Context) {
        val app = context.applicationContext
        runCatching {
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(
                ComponentName(app, LastRideWidgetReceiver::class.java))
            ids.forEach { updateOne(app, it) }
        }
    }

    fun updateOne(context: Context, widgetId: Int) {
        runCatching {
            val ride = RideRepository.getLatestRide(context)
            val distance = if (ride != null) "%.1f".format(ride.distanceKm) else "--"
            val stats = if (ride != null) {
                "Avg %d · Top %d".format(ride.avgSpeedKmh.toInt(), ride.topSpeedKmh)
            } else {
                "No rides yet"
            }
            // Bottom line is the ride's total travel time, not its start date/time.
            val duration = if (ride != null) {
                RideDurationFormatter.format(
                    startMs = ride.startedAt,
                    endMs = ride.endedAt.takeIf { it > 0L },
                    fallbackDurationMs = ride.durationMin * 60_000L,
                )
            } else "--"

            val intent = Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_WIDGET_TARGET, TARGET_RIDES)
                if (ride != null) {
                    putExtra(EXTRA_WIDGET_RIDE_ID, ride.startedAt)
                    putExtra(EXTRA_WIDGET_OPEN_DETAIL, true)
                }
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context, widgetId, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val views = RemoteViews(context.packageName, R.layout.widget_last_ride)
            views.setTextViewText(R.id.widget_distance, distance)
            views.setTextViewText(R.id.widget_stats, stats)
            views.setTextViewText(R.id.widget_duration, duration)
            views.setOnClickPendingIntent(R.id.widget_root, pending)

            AppWidgetManager.getInstance(context).updateAppWidget(widgetId, views)
        }
    }
}

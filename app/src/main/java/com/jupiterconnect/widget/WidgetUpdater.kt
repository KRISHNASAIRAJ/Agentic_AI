package com.jupiterconnect.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Pushes fresh ride data to every placed widget. Called only when a ride is
 * saved and after a successful cloud sync - no polling, no BLE, no GPS.
 */
object WidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun refresh(context: Context) {
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val widget = LastRideWidget()
                GlanceAppWidgetManager(app).getGlanceIds(LastRideWidget::class.java)
                    .forEach { id -> widget.update(app, id) }
            }
        }
    }
}

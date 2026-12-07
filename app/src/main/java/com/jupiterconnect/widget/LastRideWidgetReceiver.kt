package com.jupiterconnect.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

/**
 * System entry point for the Last ride widget. Classic [AppWidgetProvider]
 * (RemoteViews) - see [WidgetUpdater] for why Glance was dropped.
 */
class LastRideWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { WidgetUpdater.updateOne(context, it) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        WidgetUpdater.updateOne(context, appWidgetId)
    }
}

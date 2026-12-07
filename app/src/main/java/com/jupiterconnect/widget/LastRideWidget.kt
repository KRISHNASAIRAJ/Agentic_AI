package com.jupiterconnect.widget

/**
 * "Last ride" home-screen widget identity + tap intent extras.
 *
 * The widget itself is a classic RemoteViews widget now (see
 * [LastRideWidgetReceiver] / [WidgetUpdater]): the earlier Glance
 * implementation repeatedly failed to load on real launchers with
 * "An error occurred while loading widget" despite two layout fixes.
 */
internal const val EXTRA_WIDGET_TARGET = "widget_target"
internal const val EXTRA_WIDGET_RIDE_ID = "widget_ride_id"
internal const val EXTRA_WIDGET_OPEN_DETAIL = "widget_open_detail"
internal const val TARGET_RIDES = "rides"

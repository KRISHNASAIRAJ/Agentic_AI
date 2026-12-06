package com.jupiterconnect.widget

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.AndroidResourceImageProvider
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.background
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.jupiterconnect.MainActivity
import com.jupiterconnect.R
import com.jupiterconnect.session.RideDurationFormatter
import com.jupiterconnect.session.RideRepository

/**
 * 2x2 dark "Last ride" widget, always dark regardless of system theme.
 *
 * Card: #121216 fill, #2A2A30 0.5dp border, 24dp corners (layered Glance
 * boxes with cornerRadius — never a shape-drawable ImageProvider background,
 * see the note at the card Box). Layout, top to bottom with space
 * between: red motorbike + "LAST RIDE" label, distance + unit over the
 * Avg/Top line, and the ride's total travel time at the bottom.
 */
class LastRideWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { LastRideContent() }
    }
}

// Glance 1.1 marks its own color factory @RestrictedApi even though app
// widgets are their intended consumer; the fixed dark palette here needs
// exact hex values, so suppression is scoped to this file only.
@SuppressLint("RestrictedApi")
private fun widgetColor(hex: Long) = ColorProvider(hex.toInt())

@SuppressLint("RestrictedApi")
@Composable
private fun LastRideContent() {
    val context = LocalContext.current
    // A data-layer failure must degrade to the empty state, never propagate
    // into Glance's "error occurred while loading widget" placeholder.
    val ride = runCatching { RideRepository.getLatestRide(context) }.getOrNull()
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

    val grey = widgetColor(0xFF8A8A8A)
    val white = widgetColor(0xFFFFFFFF)
    // Deliberately the plain original structure (fixed spacers, top-aligned
    // column): the rebuild's LocalSize/centered-column experiments coincided
    // with launcher "error occurred while loading widget" failures, so every
    // exotic layout input is kept out of the widget session.
    // Layered boxes (border color outside, card color inside) with Glance's
    // own cornerRadius — the pattern from the original working widget. Do
    // NOT go back to background(ImageProvider(shapeDrawable)): Glance
    // rasterizes background images to bitmaps for RemoteViews and a <shape>
    // drawable has no intrinsic size, which fails the whole widget load
    // ("An error occurred while loading widget" on the launcher).
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(widgetColor(0xFF2A2A30))
            .cornerRadius(24.dp)
            .padding(0.5.dp)
            .clickable(actionStartActivity(intent)),
    ) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(widgetColor(0xFF121216))
                .cornerRadius(24.dp)
                .padding(12.dp),
        ) {
            Column(GlanceModifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    provider = AndroidResourceImageProvider(R.drawable.ic_scooter),
                    contentDescription = "Last ride",
                    modifier = GlanceModifier.size(20.dp),
                )
                Spacer(GlanceModifier.width(8.dp))
                // Glance 1.1 TextStyle has no letterSpacing; manual spacing
                // reproduces the tracked-out label in the design.
                Text(
                    "L A S T   R I D E",
                    style = TextStyle(fontSize = 11.sp, color = grey),
                )
            }
            Spacer(GlanceModifier.height(14.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    distance,
                    style = TextStyle(
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Medium,
                        color = white,
                    ),
                )
                Spacer(GlanceModifier.width(4.dp))
                Text(
                    "km",
                    style = TextStyle(fontSize = 13.sp, color = grey),
                )
            }
            Text(stats, style = TextStyle(fontSize = 12.sp, color = white))
            }
            // Total ride time pinned to the card bottom (second Box layer,
            // no size measurement needed).
            Box(
                GlanceModifier.fillMaxSize(),
                contentAlignment = Alignment.BottomStart,
            ) {
                Text(duration, style = TextStyle(fontSize = 11.sp, color = grey))
            }
        }
    }
}

internal const val EXTRA_WIDGET_TARGET = "widget_target"
internal const val EXTRA_WIDGET_RIDE_ID = "widget_ride_id"
internal const val EXTRA_WIDGET_OPEN_DETAIL = "widget_open_detail"
internal const val TARGET_RIDES = "rides"

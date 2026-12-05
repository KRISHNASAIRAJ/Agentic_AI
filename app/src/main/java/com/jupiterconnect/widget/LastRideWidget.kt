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
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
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

/** 2x2 dark "Last ride" widget. Always dark; follows no system theme. */
class LastRideWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { LastRideContent() }
    }
}

// Glance 1.1 marks its own color/resource-image factories @RestrictedApi even
// though app widgets are their intended consumer; the fixed dark palette here
// needs exact hex values, so suppression is scoped to this file only.
@SuppressLint("RestrictedApi")
private fun widgetColor(hex: Long) = ColorProvider(hex.toInt())

@SuppressLint("RestrictedApi")
@Composable
private fun LastRideContent() {
    val context = LocalContext.current
    val ride = RideRepository.getLatestRide(context)
    val distance = if (ride != null) "%.1f".format(ride.distanceKm) else "--"
    val stats = if (ride != null) {
        if (ride.tripMileageKmpl > 0) {
            "Avg %d · Top %d · %d km/L".format(
                ride.avgSpeedKmh.toInt(), ride.topSpeedKmh, ride.tripMileageKmpl)
        } else {
            "Avg %d · Top %d".format(ride.avgSpeedKmh.toInt(), ride.topSpeedKmh)
        }
    } else {
        "No rides yet"
    }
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

    // Outer layer is the 0.5 dp #2A2A30 border, inner layer the #121216 card.
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(widgetColor(0xFF2A2A30))
            .cornerRadius(24.dp)
            .padding(0.5.dp)
            .clickable(actionStartActivity(intent))
    ) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(widgetColor(0xFF121216))
                .cornerRadius(24.dp)
                .padding(12.dp)
        ) {
            Column(GlanceModifier.fillMaxSize()) {
                Row {
                    Image(
                        provider = AndroidResourceImageProvider(R.drawable.ic_widget_motorbike),
                        contentDescription = "Last ride",
                        modifier = GlanceModifier.size(16.dp),
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    Text(
                        "LAST RIDE",
                        style = TextStyle(fontSize = 11.sp, color = widgetColor(0xFF8A8A8A)),
                    )
                }
                Spacer(GlanceModifier.height(10.dp))
                Row {
                    Text(
                        distance,
                        style = TextStyle(
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Medium,
                            color = widgetColor(0xFFFFFFFF),
                        ),
                    )
                    Spacer(GlanceModifier.width(4.dp))
                    Text(
                        "km",
                        style = TextStyle(fontSize = 13.sp, color = widgetColor(0xFF8A8A8A)),
                    )
                }
                Text(stats, style = TextStyle(fontSize = 12.sp, color = widgetColor(0xFFFFFFFF)))
                Spacer(GlanceModifier.height(8.dp))
                Row {
                    Image(
                        provider = AndroidResourceImageProvider(R.drawable.ic_widget_clock),
                        contentDescription = "Travel time",
                        modifier = GlanceModifier.size(14.dp),
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    Text(
                        duration,
                        style = TextStyle(fontSize = 12.sp, color = widgetColor(0xFFFFFFFF)),
                    )
                }
            }
        }
    }
}

internal const val EXTRA_WIDGET_TARGET = "widget_target"
internal const val EXTRA_WIDGET_RIDE_ID = "widget_ride_id"
internal const val EXTRA_WIDGET_OPEN_DETAIL = "widget_open_detail"
internal const val TARGET_RIDES = "rides"

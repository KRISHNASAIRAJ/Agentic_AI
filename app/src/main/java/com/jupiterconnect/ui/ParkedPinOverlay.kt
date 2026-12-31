package com.jupiterconnect.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import com.jupiterconnect.session.ParkingSpot
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/** Parked-scooter pin drawn in map coordinates so it tracks pan and zoom. */
internal class ParkedPinOverlay(private var spot: ParkingSpot?) : Overlay() {
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#55EB0028")
        style = Paint.Style.FILL
    }
    private val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EB0028")
        style = Paint.Style.FILL
    }
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val point = Point()

    fun setSpot(value: ParkingSpot?) {
        spot = value
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val s = spot ?: return
        mapView.projection.toPixels(GeoPoint(s.lat, s.lng), point)
        val cx = point.x.toFloat()
        val cy = point.y.toFloat()
        val density = mapView.context.resources.displayMetrics.density
        canvas.drawCircle(cx, cy, 26f * density, glowPaint)
        canvas.drawCircle(cx, cy, 13f * density, redPaint)
        canvas.drawCircle(cx, cy, 4.5f * density, whitePaint)
    }
}

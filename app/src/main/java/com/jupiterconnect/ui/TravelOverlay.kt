package com.jupiterconnect.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import com.jupiterconnect.travel.PolylineCodec
import com.jupiterconnect.travel.TrackGeometry
import com.jupiterconnect.travel.TravelTrack
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private data class RenderSegment(
    val aLat: Double, val aLng: Double,
    val bLat: Double, val bLng: Double,
    val bucket: Int,
)

/**
 * Draws all covered roads as a single batched red overlay. Normal mode paints
 * one uniform red; Intensity mode shades repeated roads deeper red using a
 * ~25 m spatial grid of distinct-track visits. Never handles touches, so
 * osmdroid finger pan/zoom stays unobstructed.
 */
internal class TravelOverlay(context: Context) : Overlay() {
    private val density = context.resources.displayMetrics.density
    private var intensity = false

    @Volatile private var segments: List<RenderSegment> = emptyList()

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TRACK_RED
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val intensityPaints = listOf(
        paint(alpha = 70, widthDp = 2.4f),
        paint(alpha = 135, widthDp = 3.0f),
        paint(alpha = 195, widthDp = 3.8f),
        paint(alpha = 255, widthDp = 4.8f),
    )

    private val gpA = GeoPoint(0.0, 0.0)
    private val gpB = GeoPoint(0.0, 0.0)

    private fun paint(alpha: Int, widthDp: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TRACK_RED
        this.alpha = alpha
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = widthDp * density
    }

    fun setIntensity(enabled: Boolean) {
        intensity = enabled
    }

    /** Call off the main thread: decodes polylines and builds the intensity grid. */
    fun buildSegments(tracks: List<TravelTrack>) {
        val grid = if (intensity) ConcurrentHashMap<Long, MutableSet<String>>() else null
        val out = ArrayList<RenderSegment>(tracks.size * 8)
        for (track in tracks) {
            val points = PolylineCodec.decode(track.path)
            if (points.size < 2) continue
            val trackVisits = ArrayList<Long>(points.size)
            for (i in 1 until points.size) {
                val a = points[i - 1]
                val b = points[i]
                val key = if (grid != null) {
                    val midLat = (a.first + b.first) * 0.5
                    val midLng = (a.second + b.second) * 0.5
                    cellKey(midLat, midLng).also { k ->
                        trackVisits.add(k)
                        grid.getOrPut(k) {
                            java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
                        }.add(track.clientId)
                    }
                } else 0L
                out += RenderSegment(a.first, a.second, b.first, b.second, 0)
            }
            if (grid != null) {
                val visitsByCell = trackVisits.distinct().associateWith { key ->
                    grid[key]?.size ?: 1
                }
                var idx = out.size - (points.size - 1)
                for (i in 1 until points.size) {
                    val a = points[i - 1]
                    val b = points[i]
                    val midLat = (a.first + b.first) * 0.5
                    val midLng = (a.second + b.second) * 0.5
                    val visits = visitsByCell[cellKey(midLat, midLng)] ?: 1
                    out[idx] = out[idx].copy(bucket = TrackGeometry.intensityBucket(visits))
                    idx++
                }
            }
        }
        segments = out
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val data = segments
        if (data.isEmpty()) return
        val box = mapView.boundingBox
        val padLat = (box.latNorth - box.latSouth) * 0.15 + 0.005
        val padLng = (box.lonEast - box.lonWest) * 0.15 + 0.005
        val north = box.latNorth + padLat
        val south = box.latSouth - padLat
        val east = box.lonEast + padLng
        val west = box.lonWest - padLng
        val projection: Projection = mapView.projection
        val pt = Point()
        val w = canvas.width
        val h = canvas.height

        if (!intensity) {
            basePaint.strokeWidth =
                (2.8f + (mapView.zoomLevel - 12).coerceIn(0, 6) * 0.32f) * density
            val path = Path()
            var moved = false
            var lastX = Float.NaN
            var lastY = Float.NaN
            for (s in data) {
                if (!visible(s, north, south, east, west)) continue
                gpA.setCoords(s.aLat, s.aLng)
                gpB.setCoords(s.bLat, s.bLng)
                projection.toPixels(gpA, pt)
                val ax = pt.x.toFloat()
                val ay = pt.y.toFloat()
                projection.toPixels(gpB, pt)
                val bx = pt.x.toFloat()
                val by = pt.y.toFloat()
                if (outside(ax, ay, bx, by, w, h)) continue
                if (!moved || abs(ax - lastX) > 2f || abs(ay - lastY) > 2f) path.moveTo(ax, ay)
                path.lineTo(bx, by)
                lastX = bx
                lastY = by
                moved = true
            }
            if (moved) canvas.drawPath(path, basePaint)
        } else {
            val paths = arrayOf(Path(), Path(), Path(), Path())
            var lastX = Float.NaN
            var lastY = Float.NaN
            var any = false
            for (s in data) {
                if (!visible(s, north, south, east, west)) continue
                gpA.setCoords(s.aLat, s.aLng)
                gpB.setCoords(s.bLat, s.bLng)
                projection.toPixels(gpA, pt)
                val ax = pt.x.toFloat()
                val ay = pt.y.toFloat()
                projection.toPixels(gpB, pt)
                val bx = pt.x.toFloat()
                val by = pt.y.toFloat()
                if (outside(ax, ay, bx, by, w, h)) continue
                val path = paths[s.bucket.coerceIn(0, 3)]
                if (lastX.isNaN() || abs(ax - lastX) > 2f || abs(ay - lastY) > 2f) {
                    path.moveTo(ax, ay)
                }
                path.lineTo(bx, by)
                lastX = bx
                lastY = by
                any = true
            }
            if (any) for (b in 0..3) canvas.drawPath(paths[b], intensityPaints[b])
        }
    }

    private fun visible(
        s: RenderSegment, north: Double, south: Double, east: Double, west: Double,
    ): Boolean = max(s.aLat, s.bLat) >= south && min(s.aLat, s.bLat) <= north &&
        max(s.aLng, s.bLng) >= west && min(s.aLng, s.bLng) <= east

    private fun outside(ax: Float, ay: Float, bx: Float, by: Float, w: Int, h: Int): Boolean {
        val m = 120f
        return (ax < -m && bx < -m) || (ax > w + m && bx > w + m) ||
            (ay < -m && by < -m) || (ay > h + m && by > h + m)
    }

    /** ~25 m cell at Hyderabad latitude. */
    private fun cellKey(lat: Double, lng: Double): Long {
        val la = (lat * 4000.0).toLong()
        val ln = (lng * 4000.0).toLong()
        return (la shl 32) xor (ln and 0xffffffffL)
    }

    companion object {
        private val TRACK_RED = Color.parseColor("#EB0028")
    }
}

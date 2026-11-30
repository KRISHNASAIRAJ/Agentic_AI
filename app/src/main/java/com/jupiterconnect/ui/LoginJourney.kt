package com.jupiterconnect.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.cos
import kotlin.math.sin

private val Ink = Color(0xFFFFFFFF)
private val Brand = Color(0xFFE60028)
private val ScreenBlack = Color(0xFF050506)
private val DashGrey = Color(0xFF161619)
private val Tick = Color(0xFF6A6A6E)
private val Pass = Color(0xFF2E7D32)

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/**
 * Sign-in reveal: the scooter rides in along the road, the camera pushes in on
 * its cluster, and after a good login the green tick lands on that cluster.
 * [progress] runs 0..1 once. All geometry is derived from the canvas size, so
 * the final frame always fits instead of clipping or riding off-screen.
 */
@Composable
fun LoginJourney(
    progress: Float,
    success: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val p = progress.coerceIn(0f, 1f)
        val drive = FastOutSlowInEasing.transform((p / 0.55f).coerceIn(0f, 1f))
        val zoom = FastOutSlowInEasing.transform(((p - 0.5f) / 0.5f).coerceIn(0f, 1f))
        val roadY = h * 0.86f

        // Road dashes slide under the wheels, then fade as the camera closes in.
        val roadAlpha = 1f - 0.65f * zoom
        drawLine(
            Ink.copy(alpha = 0.38f * roadAlpha),
            Offset(0f, roadY), Offset(w, roadY), strokeWidth = 2f,
        )
        val step = 34f
        var x = -step - ((p * 240f) % step)
        while (x < w) {
            drawLine(
                Ink.copy(alpha = 0.20f * roadAlpha),
                Offset(x, roadY + 4f), Offset(x + 16f, roadY + 4f), strokeWidth = 2f,
            )
            x += step
        }

        // Scooter rides in from the left and settles in the middle. It fades
        // out as the camera pushes toward the dash.
        val s = minOf(w / 400f, h / 190f)
        val scooterX = mix(-96f, w / 2f, drive)
        translate(scooterX, roadY) {
            drawScooter(
                s, s, p * 900f,
                speedAlpha = (1f - drive) * (1f - zoom),
                alpha = (1f - 0.92f * zoom).coerceAtLeast(0f),
            )
        }

        // The dash grows from the small readout on the scooter into a centred
        // panel that always fits inside the canvas.
        val targetW = minOf(w * 0.60f, 200f)
        val targetH = minOf(h * 0.70f, 104f)
        val startScale = s.coerceAtLeast(0.45f)
        val boxW = mix(62f * startScale, targetW, zoom)
        val boxH = mix(38f * startScale, targetH, zoom)
        val cx = mix(scooterX, w / 2f, zoom)
        val cy = mix(roadY - 52f, h * 0.42f, zoom)
        drawCluster(cx, cy, boxW, boxH, success)
    }
}

private fun DrawScope.drawCluster(
    cx: Float,
    cy: Float,
    boxW: Float,
    boxH: Float,
    success: Boolean,
) {
    val corner = CornerRadius(minOf(boxW, boxH) * 0.12f)
    val topLeft = Offset(cx - boxW / 2f, cy - boxH / 2f)
    drawRoundRect(DashGrey, topLeft, Size(boxW, boxH), corner)
    drawRoundRect(Brand, topLeft, Size(boxW, boxH), corner, style = Stroke(2f))

    val pad = minOf(boxW, boxH) * 0.10f
    val screen = Size(boxW - pad * 2f, boxH - pad * 2f)
    val origin = Offset(cx - screen.width / 2f, cy - screen.height / 2f)
    drawRoundRect(ScreenBlack, origin, screen, CornerRadius(pad * 0.8f))

    // Small speed dial on the left so it reads as a cluster, not a box.
    val dialX = origin.x + screen.width * 0.30f
    val r = screen.height * 0.30f
    drawCircle(Tick.copy(alpha = 0.85f), radius = r, center = Offset(dialX, cy),
        style = Stroke(width = 1.6f))
    for (i in 0..5) {
        val a = (i * 45f + 90f) * Math.PI.toFloat() / 180f
        drawLine(
            Tick,
            Offset(dialX + r * 0.72f * cos(a), cy + r * 0.72f * sin(a)),
            Offset(dialX + r * cos(a), cy + r * sin(a)),
            strokeWidth = 1.4f,
        )
    }
    drawLine(Tick.copy(alpha = 0.7f),
        Offset(origin.x + screen.width * 0.58f, cy - screen.height * 0.10f),
        Offset(origin.x + screen.width * 0.86f, cy - screen.height * 0.10f),
        strokeWidth = 2f)
    drawLine(Tick.copy(alpha = 0.4f),
        Offset(origin.x + screen.width * 0.58f, cy + screen.height * 0.10f),
        Offset(origin.x + screen.width * 0.80f, cy + screen.height * 0.10f),
        strokeWidth = 2f)

    if (success) {
        val cr = screen.height * 0.24f
        val tickX = origin.x + screen.width * 0.72f
        drawCircle(Pass, radius = cr, center = Offset(tickX, cy))
        val check = Path().apply {
            moveTo(tickX - cr * 0.46f, cy)
            lineTo(tickX - cr * 0.08f, cy + cr * 0.40f)
            lineTo(tickX + cr * 0.50f, cy - cr * 0.38f)
        }
        drawPath(check, Color.White, style = Stroke(width = 2.6f))
    }
}

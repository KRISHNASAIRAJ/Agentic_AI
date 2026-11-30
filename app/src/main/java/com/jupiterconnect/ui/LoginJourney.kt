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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate

private val Ink = Color(0xFFFFFFFF)
private val Brand = Color(0xFFE60028)
private val ScreenBlack = Color(0xFF050506)
private val DashGrey = Color(0xFF161619)
private val Tick = Color(0xFF6A6A6E)
private val Pass = Color(0xFF2E7D32)

/**
 * Sign-in reveal: the scooter rides along a road, then the camera closes in on
 * the cluster. [progress] runs 0..1 once; [success] draws the green tick on the
 * cluster screen after a successful login. No state lives here, so it is safe
 * to recompose at any frame.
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
        val roadY = h * 0.74f
        val p = progress.coerceIn(0f, 1f)

        // Road with dashes moving under the wheels.
        drawLine(Ink.copy(alpha = 0.45f), Offset(0f, roadY), Offset(w, roadY), strokeWidth = 2f)
        val offset = (p * 320f) % 40f
        var x = -40f - offset
        while (x < w) {
            drawLine(
                Ink.copy(alpha = 0.22f),
                Offset(x, roadY + 5f), Offset(x + 18f, roadY + 5f),
                strokeWidth = 2f,
            )
            x += 40f
        }

        // First 62% of the animation is the ride; the rest is the camera move.
        val drive = FastOutSlowInEasing.transform((p / 0.62f).coerceIn(0f, 1f))
        val zoom = FastOutSlowInEasing.transform(((p - 0.55f) / 0.45f).coerceIn(0f, 1f))
        val scooterX = -90f + (w + 130f) * drive
        val scale = 0.58f + 0.62f * zoom
        val cx = w / 2f
        val cy = h * 0.33f - 24f * zoom
        val boxW = 150f * scale
        val boxH = 92f * scale
        val corner = CornerRadius(14f * scale)

        // Cluster shell, then the dark instrument screen.
        drawRoundRect(
            color = DashGrey,
            topLeft = Offset(cx - boxW / 2f, cy - boxH / 2f),
            size = Size(boxW, boxH),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = Brand,
            topLeft = Offset(cx - boxW / 2f, cy - boxH / 2f),
            size = Size(boxW, boxH),
            cornerRadius = corner,
            style = Stroke(width = 2f),
        )
        val pad = 9f * scale
        val screen = Size(boxW - pad * 2f, boxH - pad * 2f)
        val screenOrigin = Offset(cx - screen.width / 2f, cy - screen.height / 2f)
        drawRoundRect(
            color = ScreenBlack,
            topLeft = screenOrigin,
            size = screen,
            cornerRadius = CornerRadius(8f * scale),
        )
        // A small speed dial so it reads as a cluster, not a generic rectangle.
        val r = 20f * scale
        drawCircle(
            Tick.copy(alpha = 0.85f),
            radius = r,
            center = Offset(cx - screen.width * 0.22f, cy),
            style = Stroke(width = 1.6f * scale),
        )
        for (i in 0..5) {
            val a = (i * 45f + 90f) * Math.PI.toFloat() / 180f
            val inner = r * 0.78f
            drawLine(
                Tick,
                Offset(cx - screen.width * 0.22f + inner * kotlin.math.cos(a),
                    cy + inner * kotlin.math.sin(a)),
                Offset(cx - screen.width * 0.22f + r * kotlin.math.cos(a),
                    cy + r * kotlin.math.sin(a)),
                strokeWidth = 1.4f * scale,
            )
        }
        drawLine(Tick.copy(alpha = 0.7f),
            Offset(cx + screen.width * 0.08f, cy - 6f * scale),
            Offset(cx + screen.width * 0.34f, cy - 6f * scale),
            strokeWidth = 2f * scale)
        drawLine(Tick.copy(alpha = 0.4f),
            Offset(cx + screen.width * 0.08f, cy + 6f * scale),
            Offset(cx + screen.width * 0.26f, cy + 6f * scale),
            strokeWidth = 2f * scale)

        // The scooter shrinks slightly as the "camera" pushes toward the dash.
        val s = (w / 340f).coerceAtMost(h / 190f) * (1f - 0.32f * zoom)
        translate(scooterX, roadY) {
            drawScooter(
                s, s, p * 900f,
                speedAlpha = 1f - drive,
                alpha = 1f - 0.45f * zoom,
            )
        }

        if (success) {
            val cr = 16f * scale
            drawCircle(Pass, radius = cr, center = Offset(cx + screen.width * 0.22f, cy))
            val check = Path().apply {
                moveTo(cx + screen.width * 0.22f - cr * 0.45f, cy)
                lineTo(cx + screen.width * 0.22f - cr * 0.08f, cy + cr * 0.38f)
                lineTo(cx + screen.width * 0.22f + cr * 0.5f, cy - cr * 0.36f)
            }
            drawPath(check, Color.White, style = Stroke(width = 2.6f * scale))
        }
    }
}

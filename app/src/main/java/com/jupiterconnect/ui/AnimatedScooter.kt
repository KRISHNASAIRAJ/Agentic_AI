package com.jupiterconnect.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jupiterconnect.ui.theme.JupiterColors
import com.jupiterconnect.ui.theme.JupiterMetrics
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Animated scooter hero (the truck drive-in/orbit concept, for our scooty):
 * the Canvas scooter from the splash drives in from the left with spinning
 * spoke wheels and a scrolling road, then keeps rolling - wheel speed and
 * road dashes follow the live cluster speed, and the speed readout counts
 * smoothly. Tapping the hero spins the scooter through a full orbit flip.
 * All motion derives from frame time, so only the draw phase invalidates;
 * system animator scale still governs the tweened parts.
 */
@Composable
fun AnimatedScooterHero(speedKmh: Int, modifier: Modifier = Modifier) {
    val inspection = LocalInspectionMode.current
    val driveIn = remember { Animatable(if (inspection) 1f else 0f) }
    var wheelDeg by remember { mutableFloatStateOf(0f) }
    var roadUnits by remember { mutableFloatStateOf(0f) }
    val speedNow by rememberUpdatedState(speedKmh)
    val orbit = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        driveIn.animateTo(1f, tween(1500, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(Unit) {
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            val dt = ((now - last).coerceIn(0L, 100L)) / 1000f
            last = now
            val kmh = if (driveIn.value < 1f) 34f
            else speedNow.toFloat().coerceIn(0f, 120f)
            wheelDeg = (wheelDeg + kmh * 14f * dt) % 3600f
            roadUnits = (roadUnits + kmh * 26f * dt) % 4400f
        }
    }

    val speedAnim by animateFloatAsState(
        targetValue = speedKmh.toFloat(),
        animationSpec = tween(400, easing = FastOutSlowInEasing),
        label = "heroSpeed",
    )

    Box(
        modifier.fillMaxWidth().height(132.dp)
            .clip(RoundedCornerShape(JupiterMetrics.Card))
            .background(JupiterColors.Low)
            .border(1.dp, JupiterColors.Outline, RoundedCornerShape(JupiterMetrics.Card))
            .clickable {
                scope.launch {
                    orbit.snapTo(0f)
                    orbit.animateTo(360f, tween(900, easing = FastOutSlowInEasing))
                }
            }
            .semantics {
                contentDescription =
                    "Scooter animation. Tap to spin. " +
                        if (speedKmh > 0) "Riding at $speedKmh kilometres per hour."
                        else "Speed zero."
            },
    ) {
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                rotationY = orbit.value
                cameraDistance = 14f * density
            },
        ) {
            val scale = minOf(size.width / 200f, size.height / 74f)
            val roadY = size.height * 0.80f
            val centreX = size.width / 2f
            val startX = -size.width * 0.42f
            val scooterX = startX + (centreX - startX) * driveIn.value
            val kmh = if (driveIn.value < 1f) 34f
            else speedNow.toFloat().coerceIn(0f, 120f)
            val speedFactor = (kmh / 40f).coerceIn(0f, 1f)
            val bob = (sin(Math.toRadians(wheelDeg.toDouble()) * 2.0) *
                1.1 * scale * speedFactor).toFloat()

            // Road line + dashes scrolling past at the current speed.
            drawLine(
                JupiterColors.Outline,
                Offset(0f, roadY), Offset(size.width, roadY),
                strokeWidth = 2f * scale,
            )
            if (speedFactor > 0f) {
                val dashLen = 26f * scale
                val cycle = 44f * scale
                var x = -(roadUnits * scale % cycle)
                while (x < size.width) {
                    drawLine(
                        JupiterColors.OnSurfaceVariant.copy(alpha = 0.55f * speedFactor),
                        Offset(x, roadY + 7f * scale),
                        Offset(x + dashLen, roadY + 7f * scale),
                        strokeWidth = 2.4f * scale,
                    )
                    x += cycle
                }
            }

            translate(scooterX, roadY + bob) {
                drawScooter(scale, scale, wheelDeg, speedFactor, 1f)
            }
        }

        Column(
            Modifier.align(Alignment.TopEnd).padding(14.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Label("SPEED")
            Row(verticalAlignment = Alignment.Bottom) {
                androidx.compose.material3.Text(
                    "${speedAnim.roundToInt()}",
                    fontSize = 26.sp, lineHeight = 28.sp,
                    fontWeight = FontWeight.Medium, color = JupiterColors.OnSurface,
                )
                Spacer(Modifier.width(4.dp))
                androidx.compose.material3.Text(
                    "km/h", fontSize = 11.sp,
                    color = JupiterColors.OnSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
        androidx.compose.material3.Text(
            if (speedKmh > 0) "RIDING" else "JUPITER 125",
            fontSize = 10.sp, letterSpacing = 2.sp,
            color = JupiterColors.OnSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
        )
    }
}

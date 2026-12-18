package com.jupiterconnect.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jupiterconnect.ui.theme.JupiterColors
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Circular tide gauge: a damped spring fills the water toward [level] while
 * the surface sloshes and tilts with the spring's velocity. The centred label
 * is drawn twice, so its contrast flips exactly where the waterline crosses
 * it. Respects the system animator scale and pauses with the frame clock when
 * the app is not drawing.
 *
 * Design adapted from the "Tide Progress" control by UI Moments
 * (https://guanmo-ai.github.io/ui-moments/), MIT License,
 * Copyright (c) 2026 guanmo-ai.
 */
@Composable
fun TideProgress(
    level: Float,
    modifier: Modifier = Modifier,
    label: String = "${(level.coerceIn(0f, 1f) * 100).roundToInt()}%",
    accent: Color = JupiterColors.Accent,
    track: Color = JupiterColors.High,
    ink: Color = JupiterColors.OnSurface,
    onAccent: Color = Color.White,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val target = if (level.isNaN()) 0f else level.coerceIn(0f, 1f)
    val spring = remember { TideSpring(target) }
    val reduced = rememberReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    LaunchedEffect(target, reduced) {
        if (reduced) {
            spring.snapTo(target)
            return@LaunchedEffect
        }
        var last = withFrameNanos { it }
        // Keep the surface rippling while the gauge is on screen, like the
        // source control: the frame clock pauses by itself off screen.
        while (true) {
            withFrameNanos { now ->
                spring.step(target, (now - last) / 1_000_000_000f)
                last = now
            }
        }
    }

    val interactive = if (onClick != null) {
        Modifier
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .focusable(interactionSource = interaction)
    } else {
        Modifier
    }

    Box(
        modifier
            .progressSemantics(target)
            .semantics {
                if (contentDescription != null) this.contentDescription = contentDescription
            }
            .then(interactive),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val radius = size.minDimension / 2f
            drawCircle(color = track, radius = radius)
            drawCircle(
                color = JupiterColors.Outline,
                radius = radius - 0.5.dp.toPx(),
                style = Stroke(1.dp.toPx()),
            )
            val amplitude = if (spring.level > 0.002f && spring.level < 0.998f) spring.slosh else 0f
            val tilt = (spring.velocity * 0.5f).coerceIn(-0.25f, 0.25f)
            val circle = Path().apply { addOval(Rect(Offset.Zero, size)) }
            clipPath(circle) {
                drawPath(
                    tideSurface(size.width, size.height, spring.level,
                        amplitude * 0.8f, -tilt * 0.6f, spring.phase, 1.6f),
                    color = accent.copy(alpha = 0.24f),
                )
                drawPath(
                    tideSurface(size.width, size.height, spring.level,
                        amplitude, tilt, spring.phase, 0f),
                    color = accent,
                )
            }
            if (focused) {
                drawCircle(
                    color = accent,
                    radius = radius - 2.dp.toPx(),
                    style = Stroke(2.dp.toPx()),
                )
            }
        }
        Text(
            text = label,
            color = ink,
            fontSize = 26.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
        Box(
            Modifier
                .matchParentSize()
                .drawWithContent {
                    val amplitude =
                        if (spring.level > 0.002f && spring.level < 0.998f) spring.slosh else 0f
                    val tilt = (spring.velocity * 0.5f).coerceIn(-0.25f, 0.25f)
                    clipPath(tideSurface(size.width, size.height, spring.level,
                        amplitude, tilt, spring.phase, 0f)) {
                        this@drawWithContent.drawContent()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = onAccent,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * One water surface across the gauge: a sine wave plus a tilt proportional to
 * the spring velocity, closed along the bottom so it can be drawn or used as a
 * clip for the contrast label.
 */
private fun DrawScope.tideSurface(
    width: Float,
    height: Float,
    level: Float,
    amplitude: Float,
    tilt: Float,
    phase: Float,
    offset: Float,
): Path {
    val base = height * (1f - level)
    val step = (width / 120f).coerceAtLeast(2f)
    val path = Path()
    path.moveTo(0f, height)
    var x = 0f
    while (x <= width) {
        val t = x / width
        val y = base +
            sin(t * PI.toFloat() * 2.2f + phase + offset) * amplitude * height +
            (t - 0.5f) * tilt * height
        path.lineTo(x, y)
        x += step
    }
    path.lineTo(width, height)
    path.close()
    return path
}

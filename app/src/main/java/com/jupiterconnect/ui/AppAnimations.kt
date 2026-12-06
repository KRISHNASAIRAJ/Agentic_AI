package com.jupiterconnect.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * Staggered fade + rise entry for a card/section. [index] delays the start
 * (70 ms steps) so consecutive sections cascade in. The wrapper Box carries
 * the caller's modifier (weights/fillMaxWidth on the Box, content inside).
 */
@Composable
fun EnterFade(
    index: Int = 0,
    modifier: Modifier = Modifier,
    durationMs: Int = 380,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            1f,
            tween(durationMs, delayMillis = index * 70, easing = FastOutSlowInEasing),
        )
    }
    Box(
        modifier.graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * 24f * density
        }
    ) {
        content()
    }
}

/**
 * Draws [points] as a polyline revealed up to [reveal] (0..1 of the total
 * length in segments), with a soft dot riding the drawing head. The final
 * partial segment is interpolated so the head moves smoothly.
 */
internal fun DrawScope.drawRevealLine(
    points: List<Offset>,
    color: Color,
    strokeWidthPx: Float,
    reveal: Float,
) {
    if (points.size < 2) return
    val segments = points.size - 1
    val upto = (segments * reveal).coerceIn(0f, segments.toFloat())
    val fullSegments = upto.toInt().coerceAtMost(segments)
    for (i in 0 until fullSegments) {
        drawLine(color, points[i], points[i + 1], strokeWidthPx, StrokeCap.Round)
    }
    val frac = upto - fullSegments
    var head = points[fullSegments.coerceAtMost(segments)]
    if (frac > 0f && fullSegments < segments) {
        val a = points[fullSegments]
        val b = points[fullSegments + 1]
        head = Offset(a.x + (b.x - a.x) * frac, a.y + (b.y - a.y) * frac)
        drawLine(color, a, head, strokeWidthPx, StrokeCap.Round)
    }
    if (reveal > 0f) {
        drawCircle(color, radius = strokeWidthPx * 1.35f, center = head)
    }
}

/**
 * Mini line chart that draws itself when [play] turns true (e.g. a ride card
 * expands) and replays on re-expand. [maxValue] defaults to the data max.
 */
@Composable
fun Sparkline(
    values: List<Int>,
    color: Color,
    modifier: Modifier = Modifier,
    maxValue: Float? = null,
    play: Boolean = true,
    strokeDp: Float = 2f,
    durationMs: Int = 850,
) {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(play, values) {
        if (play) {
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing))
        }
    }
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val max = (maxValue ?: values.max().toFloat()).coerceAtLeast(1f)
        val step = size.width / (values.size - 1)
        val points = values.mapIndexed { i, v ->
            val clamped = v.toFloat().coerceIn(0f, max)
            Offset(i * step, size.height - clamped / max * size.height)
        }
        drawRevealLine(points, color, strokeDp.dp.toPx(), reveal.value)
    }
}

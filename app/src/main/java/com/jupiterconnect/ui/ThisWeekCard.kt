package com.jupiterconnect.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jupiterconnect.session.WeeklyStats
import com.jupiterconnect.session.formatWeeklyTotalKm

private val WeekBg = Color(0xFF121216)
private val WeekBorder = Color(0xFF2A2A30)
private val WeekGrey = Color(0xFF8A8A8A)
private val WeekRed = Color(0xFFEB0028)
private val WeekRedCircle = Color(0xFF2A1015)
private val WeekDayLabels = listOf("M", "T", "W", "T", "F", "S", "S")
private val WeekDayNames = listOf(
    "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

/**
 * Home "THIS WEEK" card: total distance this week (Monday-start) over a
 * 7-bar mini chart. Lives where the LIVE SPEED card used to be; the full
 * live graph is on the Ride screen. Tap opens the Rides screen.
 */
@Composable
fun ThisWeekCard(
    stats: WeeklyStats,
    modifier: Modifier = Modifier,
    insight: String? = null,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(WeekBg)
            .border(0.5.dp, WeekBorder, RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .padding(14.dp)
            .semantics {
                contentDescription =
                    "This week ${formatWeeklyTotalKm(stats.totalKm)} kilometres. Open rides"
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "THIS WEEK",
                fontSize = 11.sp,
                letterSpacing = 1.sp,
                color = WeekGrey,
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(WeekRedCircle),
                contentAlignment = Alignment.Center,
            ) {
                // Small red bar-chart glyph, same visual style as the old
                // speed marker in this card slot.
                Canvas(Modifier.size(16.dp)) {
                    val barW = size.width / 5f
                    val heights = listOf(0.45f, 0.8f, 0.6f)
                    heights.forEachIndexed { i, frac ->
                        val h = size.height * frac
                        drawRoundRect(
                            color = WeekRed,
                            topLeft = Offset(i * barW * 1.5f, size.height - h),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                formatWeeklyTotalKm(stats.totalKm),
                fontSize = 32.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.width(4.dp))
            Text("km", fontSize = 13.sp, color = WeekGrey,
                modifier = Modifier.padding(bottom = 5.dp))
        }
        // Fixed gap, not weight: the card lives in a scroll column at auto
        // height (min-height from the caller), where weight spacers crash.
        Spacer(Modifier.height(12.dp))
        WeekBars(stats)
        if (!insight.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                insight,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = WeekRed,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun WeekBars(stats: WeeklyStats) {
    val maxKm = stats.dailyKm.maxOrNull() ?: 0f
    val chartHeight = 48.dp
    Column {
        // Bars get their own fixed-height row; labels sit in a separate row
        // below, so tall bars can never overlap or displace the day letters.
        Row(
            Modifier.fillMaxWidth().height(chartHeight),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            stats.dailyKm.forEachIndexed { index, km ->
                val isFuture = stats.todayIndex >= 0 && index > stats.todayIndex
                val isToday = index == stats.todayIndex
                val hasRide = km > 0f && !isFuture
                // Bars grow from 0 on first appearance, staggered per day.
                val grow = remember { Animatable(0f) }
                LaunchedEffect(index) {
                    grow.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = 400,
                            delayMillis = index * 40,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                }
                val barHeight = if (hasRide && maxKm > 0f) {
                    (chartHeight.value * (km / maxKm)).coerceAtLeast(4f).dp * grow.value
                } else {
                    2.dp
                }
                Box(
                    Modifier
                        .width(12.dp)
                        .height(barHeight)
                        .clip(
                            if (hasRide) RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)
                            else RoundedCornerShape(1.dp)
                        )
                        .background(
                            when {
                                !hasRide -> WeekBorder
                                isToday -> WeekRed
                                else -> WeekRed.copy(alpha = 0.8f)
                            }
                        )
                        .semantics {
                            contentDescription =
                                "${WeekDayNames[index]} ${"%.1f".format(km)} kilometres"
                        },
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            WeekDayLabels.forEach { label ->
                Text(
                    label,
                    Modifier.width(12.dp),
                    fontSize = 11.sp,
                    color = WeekGrey,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

@Preview(name = "This week — normal", showBackground = true, widthDp = 200, heightDp = 185)
@Composable
private fun ThisWeekCardPreviewNormal() {
    ThisWeekCard(
        stats = WeeklyStats(
            dailyKm = listOf(8.4f, 16.2f, 3.1f, 21.7f, 11.3f, 0.4f, 0f),
            totalKm = 61.1f,
            todayIndex = 5,
        ),
        modifier = Modifier.size(width = 190.dp, height = 175.dp),
        onClick = {},
    )
}

@Preview(name = "This week — empty", showBackground = true, widthDp = 200, heightDp = 185)
@Composable
private fun ThisWeekCardPreviewEmpty() {
    ThisWeekCard(
        stats = WeeklyStats(List(7) { 0f }, 0f, todayIndex = 2),
        modifier = Modifier.size(width = 190.dp, height = 175.dp),
        onClick = {},
    )
}

@Preview(name = "This week — one long ride", showBackground = true, widthDp = 200, heightDp = 185)
@Composable
private fun ThisWeekCardPreviewLongRide() {
    ThisWeekCard(
        stats = WeeklyStats(
            dailyKm = listOf(0f, 2.5f, 248.0f, 0f, 0f, 0f, 0f),
            totalKm = 250.5f,
            todayIndex = 4,
        ),
        modifier = Modifier.size(width = 190.dp, height = 175.dp),
        onClick = {},
    )
}

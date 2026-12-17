package com.jupiterconnect.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.WeeklyStats
import com.jupiterconnect.session.computeWeeklyStats
import com.jupiterconnect.session.formatWeeklyTotalKm
import com.jupiterconnect.ui.theme.JupiterColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val WeekDetailDayShort = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val WeekDetailDayFull = listOf(
    "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

/**
 * Full-screen stats for this week only (Monday-start), opened by tapping
 * the Home THIS WEEK card. Tall per-day bars with values, totals, ride
 * count and riding time. The compare toggle lives only inside this screen:
 * it pairs each day with last week's bar and shows the week-on-week delta.
 */
@Composable
fun WeeklyStatsScreen(
    rides: List<Ride>,
    onBack: () -> Unit,
) {
    val nowMs = remember(rides) { System.currentTimeMillis() }
    val thisWeek = remember(rides, nowMs) { computeWeeklyStats(rides, nowMs) }
    val lastWeek = remember(rides, nowMs) {
        computeWeeklyStats(rides, nowMs - 7L * 24L * 3_600_000L)
    }
    var compare by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(JupiterColors.Surface)) {
        // Plain (non-persistent) scroll state: restoring a previous offset
        // pushed the header under the status bar on reopen ("This week"
        // overlapping the carrier icons, kicker scrolled off entirely).
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back",
                        tint = JupiterColors.OnSurface)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label("WEEKLY STATS")
                    Text("This week", fontSize = 26.sp, fontWeight = FontWeight.Medium,
                        color = JupiterColors.OnSurface)
                }
                Spacer(Modifier.size(48.dp))
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                RedCard(bar = true) {
                    Label("THIS WEEK · ${weekRangeLabel(thisWeek, nowMs)}")
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            formatWeeklyTotalKm(thisWeek.totalKm),
                            fontSize = 40.sp, fontWeight = FontWeight.Medium,
                            color = JupiterColors.OnSurface, maxLines = 1,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("km", fontSize = 14.sp, color = JupiterColors.OnSurfaceVariant,
                            modifier = Modifier.padding(bottom = 7.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${thisWeek.rideCount} ${if (thisWeek.rideCount == 1) "ride" else "rides"}" +
                            " · ${formatRideMinutes(thisWeek.rideMinutes)} riding" +
                            bestDayText(thisWeek),
                        fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant)
                    if (compare) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Last week: ${formatWeeklyTotalKm(lastWeek.totalKm)} km" +
                                " · ${lastWeek.rideCount} rides" +
                                " · ${formatRideMinutes(lastWeek.rideMinutes)} riding",
                            fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(10.dp))
                RedCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Compare with last week", fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = JupiterColors.OnSurface, maxLines = 1)
                            Text("Grey bars are last week, day by day",
                                fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
                        }
                        TextButton(onClick = { compare = !compare }) {
                            Text(if (compare) "ON" else "OFF",
                                color = if (compare) JupiterColors.Accent
                                else JupiterColors.OnSurfaceVariant)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                RedCard {
                    Label(if (compare) "THIS WEEK VS LAST WEEK" else "KM PER DAY")
                    Spacer(Modifier.height(14.dp))
                    WeekDetailBars(
                        thisWeek = thisWeek,
                        lastWeek = if (compare) lastWeek else null,
                    )
                    Spacer(Modifier.height(12.dp))
                    if (compare) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LegendDot(JupiterColors.Accent)
                            Spacer(Modifier.width(6.dp))
                            Text("This week", fontSize = 12.sp,
                                color = JupiterColors.OnSurfaceVariant)
                            Spacer(Modifier.width(16.dp))
                            LegendDot(JupiterColors.OnSurfaceVariant.copy(alpha = 0.55f))
                            Spacer(Modifier.width(6.dp))
                            Text("Last week", fontSize = 12.sp,
                                color = JupiterColors.OnSurfaceVariant)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            weekDeltaText(thisWeek.totalKm, lastWeek.totalKm),
                            fontSize = 13.sp,
                            color = JupiterColors.Accent,
                            fontWeight = FontWeight.Medium)
                    } else if (thisWeek.totalKm <= 0f) {
                        Text("No rides this week yet.", fontSize = 12.sp,
                            color = JupiterColors.OnSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(110.dp))
            }
        }
    }
}

@Composable
private fun LegendDot(color: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier.size(10.dp).clip(CircleShape).background(color))
}

@Composable
private fun WeekDetailBars(thisWeek: WeeklyStats, lastWeek: WeeklyStats?) {
    val comparing = lastWeek != null
    val maxKm = maxOf(
        thisWeek.dailyKm.maxOrNull() ?: 0f,
        lastWeek?.dailyKm?.maxOrNull() ?: 0f,
    )
    val chartHeight = 170.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        thisWeek.dailyKm.forEachIndexed { index, km ->
            WeekDetailDayColumn(
                modifier = Modifier.weight(1f),
                thisKm = km,
                lastKm = lastWeek?.dailyKm?.getOrElse(index) { 0f },
                comparing = comparing,
                isToday = index == thisWeek.todayIndex,
                isFuture = thisWeek.todayIndex >= 0 && index > thisWeek.todayIndex,
                maxKm = maxKm,
                chartHeight = chartHeight.value,
                dayIndex = index,
            )
        }
    }
}

@Composable
private fun WeekDetailDayColumn(
    modifier: Modifier,
    thisKm: Float,
    lastKm: Float?,
    comparing: Boolean,
    isToday: Boolean,
    isFuture: Boolean,
    maxKm: Float,
    chartHeight: Float,
    dayIndex: Int,
) {
    val grow = remember(dayIndex, comparing) { Animatable(0f) }
    LaunchedEffect(dayIndex, comparing) {
        grow.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 450,
                delayMillis = dayIndex * 40,
                easing = FastOutSlowInEasing,
            ),
        )
    }
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Fixed-height value area (two lines when comparing) so every bar
        // shares the same baseline row below it. Each value gets its own
        // 16dp slot and a 4dp gap separates the zone from the bars: the old
        // bottom-aligned stack put the grey value exactly at the tallest
        // bar's top edge, so the bar painted over the text.
        Column(
            Modifier.height(if (comparing) 32.dp else 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().height(16.dp),
                contentAlignment = Alignment.BottomCenter) {
                if (!isFuture && thisKm > 0f) {
                    Text("%.1f".format(thisKm), fontSize = 11.sp, maxLines = 1,
                        color = if (isToday) JupiterColors.Accent else JupiterColors.OnSurface,
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
            if (comparing) {
                Box(Modifier.fillMaxWidth().height(16.dp),
                    contentAlignment = Alignment.BottomCenter) {
                    if ((lastKm ?: 0f) > 0f) {
                        Text("%.1f".format(lastKm), fontSize = 11.sp, maxLines = 1,
                            color = JupiterColors.OnSurfaceVariant)
                    }
                }
            }
        }
        if (comparing) Spacer(Modifier.height(4.dp))
        Row(
            Modifier.height(chartHeight.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.Bottom,
        ) {
            DetailBar(
                km = if (isFuture) 0f else thisKm,
                maxKm = maxKm,
                chartHeight = chartHeight,
                grow = grow.value,
                width = if (comparing) 13.dp else 22.dp,
                color = when {
                    isFuture || thisKm <= 0f -> JupiterColors.Outline
                    isToday -> JupiterColors.Accent
                    else -> JupiterColors.Accent.copy(alpha = 0.8f)
                },
                description = "${WeekDetailDayFull[dayIndex]} this week " +
                    "%.1f kilometres".format(thisKm),
            )
            if (comparing) {
                Spacer(Modifier.width(4.dp))
                DetailBar(
                    km = lastKm ?: 0f,
                    maxKm = maxKm,
                    chartHeight = chartHeight,
                    grow = grow.value,
                    width = 13.dp,
                    color = if ((lastKm ?: 0f) > 0f)
                        JupiterColors.OnSurfaceVariant.copy(alpha = 0.55f)
                    else JupiterColors.Outline,
                    description = "${WeekDetailDayFull[dayIndex]} last week " +
                        "%.1f kilometres".format(lastKm ?: 0f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            WeekDetailDayShort[dayIndex],
            fontSize = 11.sp,
            color = if (isToday) JupiterColors.Accent else JupiterColors.OnSurfaceVariant,
            fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun DetailBar(
    km: Float,
    maxKm: Float,
    chartHeight: Float,
    grow: Float,
    width: androidx.compose.ui.unit.Dp,
    color: androidx.compose.ui.graphics.Color,
    description: String,
) {
    val barHeight = if (km > 0f && maxKm > 0f) {
        (chartHeight * (km / maxKm)).coerceAtLeast(5f).dp * grow
    } else {
        3.dp
    }
    Box(
        Modifier
            .width(width)
            .height(barHeight)
            .clip(
                if (km > 0f) RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                else RoundedCornerShape(1.5.dp))
            .background(color)
            .semantics { contentDescription = description },
    )
}

private fun bestDayText(stats: WeeklyStats): String {
    if (stats.totalKm <= 0f) return ""
    val bestIndex = stats.dailyKm.indices.maxByOrNull { stats.dailyKm[it] } ?: return ""
    val bestKm = stats.dailyKm.getOrElse(bestIndex) { 0f }
    if (bestKm <= 0f) return ""
    // Non-breaking space before "km" so the unit never orphans onto its own
    // wrapped line (screenshot showed "64.5" ending a line, "km" alone next).
    return " · Best: ${WeekDetailDayFull[bestIndex]} %.1f\u00A0km".format(bestKm)
}

private fun weekDeltaText(thisKm: Float, lastKm: Float): String {
    val delta = thisKm - lastKm
    if (abs(delta) < 0.05f) return "Same distance as last week"
    val sign = if (delta > 0f) "+" else "-"
    return "$sign${formatWeeklyTotalKm(abs(delta))} km vs last week"
}

private fun formatRideMinutes(minutes: Long): String = when {
    minutes <= 0L -> "0 min"
    minutes < 60L -> "$minutes min"
    else -> {
        val hours = minutes / 60L
        val rest = minutes % 60L
        if (rest == 0L) "$hours h" else "$hours h $rest min"
    }
}

private fun weekRangeLabel(stats: WeeklyStats, nowMs: Long): String {
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val monday = today.minusDays(stats.todayIndex.coerceAtLeast(0).toLong())
    val sunday = monday.plusDays(6)
    val fmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    return "${monday.format(fmt)} – ${sunday.format(fmt)}"
}

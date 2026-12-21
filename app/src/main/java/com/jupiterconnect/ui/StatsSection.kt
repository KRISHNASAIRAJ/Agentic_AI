package com.jupiterconnect.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jupiterconnect.session.FuelFill
import com.jupiterconnect.session.Ride
import com.jupiterconnect.session.RideAnalytics
import com.jupiterconnect.session.RideCommentaryEngine
import com.jupiterconnect.session.RideStore
import com.jupiterconnect.session.SERVICE_INTERVAL_KM
import com.jupiterconnect.session.nextServiceFromRecords
import com.jupiterconnect.transport.ClusterRepository
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private val StatBg = Color(0xFF121216)
private val StatBorder = Color(0xFF2A2A30)
private val StatGrey = Color(0xFF8A8A8A)
private val StatRed = Color(0xFFEB0028)
private val StatBadgeBg = Color(0xFF2A1015)
private val StatChipBg = Color(0xFF1C1C22)
private val StatDarkRedBand = Color(0xFF3D0A14)
private val StatAmber = Color(0xFFF2A600)

/**
 * Personal analytics on the Rides screen: mileage trend, eco score,
 * service + checks, personal ETA. UI only — every figure comes from the
 * same calculations the old text cards used.
 */
@Composable
fun StatsSection(rides: List<Ride>, fills: List<FuelFill>) {
    val navSamples = RideStore.navEtaSamples()
    val etaSessions = RideAnalytics.etaCalibrationCount(navSamples, rides)
    val factor = RideAnalytics.personalEtaFactor(navSamples, rides)
    val trend = remember(fills) { RideAnalytics.mileageTrend(fills) }
    val mileageMonths = remember(fills) {
        val dates = fills.mapNotNull { f ->
            runCatching { LocalDate.parse(f.dateIst.take(10)) }.getOrNull()
        }
        if (dates.isEmpty()) null
        else (ChronoUnit.MONTHS.between(dates.min(), dates.max()) + 1)
            .toInt().coerceIn(1, 24)
    }
    val latest = rides.firstOrNull()
    val eco = remember(rides) { latest?.let { RideAnalytics.ecoScore(it) } }
    val health = remember(rides) { RideAnalytics.healthTrend(rides) }
    val idleFuel = remember(rides) {
        RideAnalytics.idleFuel(rides, System.currentTimeMillis())
    }
    val issStats = remember(rides) {
        RideAnalytics.issStats(rides, System.currentTimeMillis())
    }
    val lastReading by RideStore.lastReading.collectAsState()
    val advice = remember(rides, lastReading.odometerKm) {
        RideAnalytics.serviceAdvice(rides, lastReading.odometerKm)
    }
    val cloudMaintenance by com.jupiterconnect.session.CloudGarageStore.maintenance.collectAsState()
    val cloudOdometer by com.jupiterconnect.session.CloudGarageStore.odometerKm.collectAsState()
    val nextService = remember(cloudMaintenance, cloudOdometer) {
        nextServiceFromRecords(cloudMaintenance, cloudOdometer)
    }
    val anomalies by ClusterRepository.anomalyNotes.collectAsState()
    val flags = anomalies.lines().filter { it.isNotBlank() }
    val coachOn by ClusterRepository.coachComments.collectAsState()
    val overLimit by ClusterRepository.highSpeedAlertSpeed.collectAsState()
    val fillCoach = remember(fills, rides, coachOn, overLimit) {
        if (!coachOn) null else fills
            .maxWithOrNull(compareBy<FuelFill> { it.dateIst }.thenBy { it.no })
            ?.let { RideCommentaryEngine.forFill(it, fills, rides, overLimit) }
    }

    val kmLeft = nextService.kmLeft ?: advice.suggestedKm
    val serviceInterval = when {
        nextService.lastKm != null && nextService.dueKm != null &&
            nextService.dueKm > nextService.lastKm ->
            nextService.dueKm - nextService.lastKm
        nextService.kmLeft != null -> SERVICE_INTERVAL_KM
        else -> advice.odometerIntervalKm
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StatEnter(0) {
            MileageCard(trend = trend, months = mileageMonths)
        }
        if (fillCoach != null) {
            StatEnter(1) {
                FillCoachCard(coach = fillCoach)
            }
        }
        StatEnter(2) {
            EcoScoreCard(eco = eco, issStats = issStats)
        }
        StatEnter(3) {
            IdleFuelCard(idleFuel = idleFuel)
        }
        StatEnter(3) {
            HealthCard(health = health)
        }
        Row(
            Modifier.height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatEnter(4, Modifier.weight(1f).fillMaxHeight()) {
                ServiceCard(kmLeft = kmLeft, intervalKm = serviceInterval,
                    modifier = Modifier.fillMaxSize())
            }
            StatEnter(5, Modifier.weight(1f).fillMaxHeight()) {
                ChecksCard(flags = flags, modifier = Modifier.fillMaxSize())
            }
        }
        StatEnter(6) {
            EtaCard(factor = factor, sessions = etaSessions)
        }
    }
}

/** Cards fade and slide up on first display, 60ms apart in section order. */
@Composable
private fun StatEnter(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val offsetY = remember { Animatable(24f) }
    val animAlpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        offsetY.animateTo(0f, tween(300, delayMillis = index * 60, easing = FastOutSlowInEasing))
        animAlpha.animateTo(1f, tween(300, delayMillis = index * 60, easing = FastOutSlowInEasing))
    }
    Box(
        modifier.graphicsLayer {
            translationY = offsetY.value
            alpha = animAlpha.value
        },
    ) { content() }
}

@Composable
private fun StatCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(StatBg)
            .border(0.5.dp, StatBorder, RoundedCornerShape(22.dp))
            .padding(16.dp),
        content = content,
    )
}

/** 32dp circle badge carrying an 18dp icon; red-on-dark-red by default. */
@Composable
fun StatBadge(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    badgeColor: Color = StatBadgeBg,
    tint: Color = StatRed,
) {
    Box(
        modifier.size(32.dp).clip(CircleShape).background(badgeColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, Modifier.size(18.dp), tint)
    }
}

@Composable
private fun StatHeader(
    icon: ImageVector,
    label: String,
    badgeColor: Color = StatBadgeBg,
    tint: Color = StatRed,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatBadge(icon, "$label icon", badgeColor = badgeColor, tint = tint)
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 11.sp, letterSpacing = 1.sp, color = StatGrey)
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            trailing()
        }
    }
}

/**
 * Track with a dark-red band and a red dot (white 2dp border) at
 * (value - min) / (max - min); min/max labels under the ends.
 */
@Composable
fun RangeBar(
    value: Double?,
    min: Double?,
    max: Double?,
    modifier: Modifier = Modifier,
) {
    val fraction = if (value != null && min != null && max != null && max > min) {
        ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f)
    } else null
    // The dot glides to its position instead of jumping when fills change.
    val animatedFraction by animateFloatAsState(
        targetValue = fraction ?: 0f,
        animationSpec = tween(750, easing = FastOutSlowInEasing),
        label = "rangeDot",
    )
    Column(modifier) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(12.dp)
                .semantics {
                    contentDescription = if (value != null && min != null && max != null) {
                        "Mileage ${"%.1f".format(value)} km/L, range " +
                            "${"%.1f".format(min)} to ${"%.1f".format(max)}"
                    } else "Mileage range unavailable"
                },
        ) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (fraction == null) StatBorder else StatDarkRedBand),
            )
            if (fraction != null) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = (maxWidth - 12.dp) * animatedFraction)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(StatRed)
                        .border(2.dp, Color.White, CircleShape),
                )
            }
        }
        if (min != null && max != null) {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("%.1f".format(min), fontSize = 11.sp, color = StatGrey)
                Text("%.1f".format(max), fontSize = 11.sp, color = StatGrey)
            }
        }
    }
}

@Composable
fun MileageCard(
    trend: RideAnalytics.MileageTrend?,
    months: Int?,
    modifier: Modifier = Modifier,
) {
    StatCard(modifier) {
        StatHeader(Icons.Rounded.LocalGasStation, "MILEAGE TREND")
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                if (trend != null) "%.1f".format(trend.ewma) else "--",
                fontSize = 40.sp, fontWeight = FontWeight.Medium,
                color = if (trend != null) Color.White else StatGrey,
                maxLines = 1, softWrap = false,
            )
            Spacer(Modifier.width(4.dp))
            Text("km/L", fontSize = 13.sp, color = StatGrey,
                modifier = Modifier.padding(bottom = 5.dp))
        }
        Spacer(Modifier.height(12.dp))
        RangeBar(
            value = trend?.ewma, min = trend?.low, max = trend?.high,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        if (trend == null) {
            Text("Need 8+ filled km/L readings for a trend",
                fontSize = 12.sp, color = StatGrey)
        } else {
            val caption = if (months != null) {
                val monthText = if (months == 1) "about 1 month" else "about $months months"
                "${trend.samples} real fills · $monthText"
            } else {
                "${trend.samples} real fills"
            }
            Text(caption, fontSize = 12.sp, color = StatGrey)
            if (trend.drop) {
                Spacer(Modifier.height(6.dp))
                Text("Latest fill dropped below the band — check tyre pressure or air filter",
                    fontSize = 11.sp, color = StatRed)
            }
        }
    }
}

/**
 * Latest-fill coach verdict: mileage vs the rider's own band, what the
 * rides since the previous fill explain, and price vs usual. Hidden when
 * there is no usable fill data (engine returns null).
 */
@Composable
fun FillCoachCard(
    coach: RideCommentaryEngine.FillCommentary,
    modifier: Modifier = Modifier,
) {
    StatCard(modifier) {
        StatHeader(Icons.Rounded.LocalGasStation, "FILL COACH")
        Spacer(Modifier.height(10.dp))
        Text(coach.headline, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            color = Color.White)
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            coach.lines.forEach { line ->
                Row {
                    Text("•", color = StatRed, fontSize = 13.sp, lineHeight = 17.sp)
                    Spacer(Modifier.width(6.dp))
                    Text(line, fontSize = 13.sp, lineHeight = 17.sp, color = StatGrey,
                        modifier = Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Price ₹%.2f per litre · Running cost ₹%.2f per km"
                .format(coach.pricePerLitreRupees, coach.costPerKmRupees),
            fontSize = 11.sp, color = StatGrey,
        )
    }
}

@Composable
fun EcoScoreCard(
    eco: RideAnalytics.EcoScore?,
    modifier: Modifier = Modifier,
    issStats: RideAnalytics.IssStats? = null,
) {
    StatCard(modifier) {
        StatHeader(Icons.Rounded.Eco, "ECO SCORE") {
            Text("Latest ride", fontSize = 11.sp, color = StatGrey)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            EcoRing(score = eco?.score)
            Spacer(Modifier.width(16.dp))
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EcoChip(Icons.Rounded.Bolt, "Hard launches",
                    eco?.hardLaunches?.toString() ?: "--")
                EcoChip(Icons.Rounded.Speed, "Heavy throttle",
                    eco?.let { "%.0f%%".format(it.heavyThrottleShare * 100) } ?: "--")
                EcoChip(Icons.Rounded.AccessTime, "Idle time",
                    eco?.let { "%.0f%%".format(it.idleShare * 100) } ?: "--")
            }
        }
        if (issStats != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                if (issStats.avgStopSeconds > 0) {
                    "ISS stops, last 30 days ${issStats.stops} · avg ${issStats.avgStopSeconds}s"
                } else {
                    "ISS stops, last 30 days ${issStats.stops}"
                },
                fontSize = 11.sp,
                color = StatGrey,
            )
        }
    }
}

/**
 * The idle-fuel estimate as its own card, so the rupee figure is not a
 * mystery line under the eco score: hours idling, litres burned and the
 * assumed price are all visible.
 */
@Composable
fun IdleFuelCard(
    idleFuel: RideAnalytics.IdleFuel,
    modifier: Modifier = Modifier,
) {
    StatCard(modifier) {
        StatHeader(Icons.Rounded.LocalGasStation, "IDLE FUEL") {
            Text("Last 30 days", fontSize = 11.sp, color = StatGrey)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("≈ ₹${idleFuel.rupees}", fontSize = 28.sp, fontWeight = FontWeight.Medium,
                color = if (idleFuel.rupees >= 200) StatAmber else StatRed,
                maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
            Text("wasted standing still", fontSize = 12.sp, color = StatGrey,
                modifier = Modifier.padding(bottom = 3.dp), maxLines = 1)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "%.0f min idling · %.1f L · ₹105/L".format(
                idleFuel.hours * 60, idleFuel.litres),
            fontSize = 12.sp, color = StatGrey,
        )
    }
}

/**
 * Scooter-health trends from per-ride captures: battery start sag (falling
 * minimum = weakening battery), belt-slip ratio at cruise (rising =
 * belt/rollers wearing), and the cluster 0-60 raw timer (trend only —
 * the raw unit is uncalibrated, so no verdict is drawn from it).
 */
@Composable
fun HealthCard(health: RideAnalytics.HealthTrend?, modifier: Modifier = Modifier) {
    StatCard(modifier) {
        StatHeader(Icons.Rounded.Build, "SCOOTER HEALTH")
        Spacer(Modifier.height(12.dp))
        if (health == null) {
            Text(
                "Health trends build up over rides — battery, belt and launch " +
                    "readings are captured automatically",
                fontSize = 12.sp, color = StatGrey,
            )
        } else {
            if (health.batterySamples > 0) {
                HealthRow(
                    "Battery start",
                    "%.1f V".format(health.batteryNowV),
                    "was %.1f V".format(health.batteryBaselineV),
                )
                if (health.batteryDropV >= 0.3) {
                    HealthVerdict(
                        "Start voltage sagging — get the battery checked",
                        if (health.batteryDropV >= 0.5) StatRed else StatAmber,
                    )
                }
            }
            if (health.beltSamples > 0) {
                Spacer(Modifier.height(10.dp))
                HealthRow(
                    "Belt (rpm/km/h)",
                    "%.0f".format(health.beltNow),
                    "was %.0f · %+.0f%%".format(health.beltBaseline, health.beltDriftPct),
                )
                if (health.beltDriftPct >= 3.0) {
                    HealthVerdict(
                        "Ratio rising — belt/rollers wearing, plan service",
                        if (health.beltDriftPct >= 6.0) StatRed else StatAmber,
                    )
                }
            }
            if (health.tempSamples > 0) {
                Spacer(Modifier.height(10.dp))
                HealthRow(
                    "Engine temp peak",
                    "${health.tempNowC}°C",
                    "was ${health.tempBaselineC}°C",
                )
                if (health.tempRiseC >= 8) {
                    HealthVerdict(
                        "Running hotter than usual — check oil/airflow",
                        if (health.tempRiseC >= 12) StatRed else StatAmber,
                    )
                }
            }
            if (health.zeroSamples > 0) {
                Spacer(Modifier.height(10.dp))
                HealthRow(
                    "0-60 (cluster raw)",
                    "${health.zeroNow}",
                    "was ${health.zeroBaseline}",
                )
            }
        }
    }
}

@Composable
private fun HealthRow(label: String, value: String, caption: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 12.sp, color = StatGrey)
            Text(caption, fontSize = 11.sp, color = StatGrey)
        }
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White)
    }
}

@Composable
private fun HealthVerdict(text: String, color: Color) {
    Spacer(Modifier.height(4.dp))
    Text(text, fontSize = 11.sp, color = color)
}

@Composable
private fun EcoRing(score: Int?) {
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        sweep.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
    }
    Box(
        Modifier
            .size(104.dp)
            .semantics {
                contentDescription =
                    if (score != null) "Eco score $score of 100" else "Eco score unavailable"
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            drawArc(StatBorder, 0f, 360f, false, topLeft, arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round))
            if (score != null && score > 0) {
                drawArc(StatRed, -90f, 360f * (score / 100f) * sweep.value, false,
                    topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        Text(
            score?.toString() ?: "--",
            fontSize = 30.sp, fontWeight = FontWeight.Medium,
            color = if (score != null) Color.White else StatGrey,
        )
    }
}

@Composable
private fun EcoChip(icon: ImageVector, label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StatChipBg)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, "$label icon", Modifier.size(18.dp), StatRed)
        Spacer(Modifier.width(10.dp))
        Text(label, Modifier.weight(1f), fontSize = 13.sp, color = StatGrey,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White,
            maxLines = 1, softWrap = false)
    }
}

@Composable
fun ServiceCard(kmLeft: Int?, intervalKm: Int, modifier: Modifier = Modifier) {
    val accent = when {
        kmLeft == null -> StatGrey
        kmLeft < 200 -> StatRed
        kmLeft < 500 -> StatAmber
        else -> Color.White
    }
    // The bar itself stays red in the normal range (only the number is white).
    val barAccent = when {
        kmLeft == null -> StatGrey
        kmLeft < 500 -> accent
        else -> StatRed
    }
    val fraction = if (kmLeft != null && intervalKm > 0) {
        (kmLeft.toFloat() / intervalKm).coerceIn(0f, 1f)
    } else 0f
    StatCard(modifier) {
        StatHeader(Icons.Rounded.Build, "SERVICE")
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                kmLeft?.toString() ?: "--",
                fontSize = 32.sp, fontWeight = FontWeight.Medium, color = accent,
                maxLines = 1, softWrap = false,
            )
            Spacer(Modifier.width(4.dp))
            Text("km left", fontSize = 12.sp, color = StatGrey,
                modifier = Modifier.padding(bottom = 4.dp))
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(StatBorder)
                .semantics {
                    contentDescription = if (kmLeft != null) {
                        "$kmLeft kilometres to service"
                    } else "Service interval unavailable"
                },
        ) {
            if (fraction > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(barAccent),
                )
            }
        }
    }
}

@Composable
fun ChecksCard(flags: List<String>, modifier: Modifier = Modifier) {
    StatCard(modifier) {
        if (flags.isEmpty()) {
            StatHeader(
                Icons.Rounded.Shield, "CHECKS",
                badgeColor = StatChipBg, tint = Color.White,
            )
            Spacer(Modifier.height(12.dp))
            Text("All clear", fontSize = 24.sp, fontWeight = FontWeight.Medium,
                color = Color.White, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Text("No battery or temp flags", fontSize = 12.sp, color = StatGrey)
        } else {
            StatHeader(Icons.Rounded.Warning, "CHECKS")
            Spacer(Modifier.height(12.dp))
            Text(
                "${flags.size}",
                fontSize = 28.sp, fontWeight = FontWeight.Medium, color = StatRed,
                modifier = Modifier.semantics {
                    contentDescription = "${flags.size} checks flagged: ${flags.first()}"
                },
            )
            Spacer(Modifier.height(4.dp))
            Text(flags.first(), fontSize = 12.sp, color = Color.White,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun EtaCard(factor: Double, sessions: Int, modifier: Modifier = Modifier) {
    StatCard(modifier) {
        StatHeader(Icons.Rounded.Route, "PERSONAL ETA")
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "%.2fx".format(factor),
                    fontSize = 36.sp, fontWeight = FontWeight.Medium, color = Color.White,
                    maxLines = 1, softWrap = false,
                )
                Spacer(Modifier.width(4.dp))
                Text("Maps", fontSize = 13.sp, color = StatGrey,
                    modifier = Modifier.padding(bottom = 4.dp))
            }
            Spacer(Modifier.weight(1f))
            if (sessions >= 5) {
                Text("Personalised from $sessions", fontSize = 12.sp, color = StatGrey)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(5) { i ->
                        Box(
                            Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .border(2.dp, StatRed, CircleShape)
                                .background(if (i < sessions) StatRed else Color.Transparent)
                                .semantics {
                                    contentDescription =
                                        if (i < sessions) "Session ${i + 1} recorded"
                                        else "Session ${i + 1} pending"
                                },
                        )
                    }
                }
            }
        }
        if (sessions < 5) {
            Spacer(Modifier.height(10.dp))
            Text("Calibrating · $sessions of 5", fontSize = 12.sp, color = StatGrey)
        }
    }
}

@Preview(name = "Stats — normal", showBackground = true, widthDp = 400, heightDp = 760)
@Composable
private fun StatsPreviewNormal() {
    Box(Modifier.background(Color.Black).padding(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MileageCard(
                trend = RideAnalytics.MileageTrend(
                    ewma = 54.8, mean = 53.0, sd = 4.9, latest = 55.1,
                    low = 43.3, high = 62.8, drop = false, samples = 38,
                ),
                months = 6,
            )
            EcoScoreCard(
                eco = RideAnalytics.EcoScore(
                    score = 95, hardLaunches = 0, heavyThrottleShare = 0.03,
                    idleShare = 0.16, highRpm = false, samples = 120,
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ServiceCard(kmLeft = 2119, intervalKm = 3000, modifier = Modifier.weight(1f))
                ChecksCard(flags = emptyList(), modifier = Modifier.weight(1f))
            }
            EtaCard(factor = 1.0, sessions = 0)
        }
    }
}

@Preview(name = "Stats — no data", showBackground = true, widthDp = 400, heightDp = 760)
@Composable
private fun StatsPreviewNoData() {
    Box(Modifier.background(Color.Black).padding(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MileageCard(trend = null, months = null)
            EcoScoreCard(eco = null)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ServiceCard(kmLeft = null, intervalKm = 3000, modifier = Modifier.weight(1f))
                ChecksCard(flags = emptyList(), modifier = Modifier.weight(1f))
            }
            EtaCard(factor = 1.0, sessions = 0)
        }
    }
}

@Preview(name = "Stats — service under 200 km", showBackground = true, widthDp = 400, heightDp = 300)
@Composable
private fun StatsPreviewServiceSoon() {
    Box(Modifier.background(Color.Black).padding(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ServiceCard(kmLeft = 140, intervalKm = 3000, modifier = Modifier.weight(1f))
            ChecksCard(flags = emptyList(), modifier = Modifier.weight(1f))
        }
    }
}

@Preview(name = "Stats — check flag", showBackground = true, widthDp = 400, heightDp = 300)
@Composable
private fun StatsPreviewFlag() {
    Box(Modifier.background(Color.Black).padding(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ServiceCard(kmLeft = 2119, intervalKm = 3000, modifier = Modifier.weight(1f))
            ChecksCard(
                flags = listOf("Battery voltage low (11.8 V)", "Engine temp high"),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

package com.jupiterconnect.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * One radius and spacing scale for the whole app. Every card uses [Card],
 * every button [Button], every chip [Chip] — no one-off shapes.
 * Spacing steps and radii follow the 4/8/12/16/20/24/32 scale and the
 * 10/14/22 radii (skill suggestion); [MinTouch] is Apple's 44pt hit target
 * translated to Android's 48dp minimum interactive size.
 */
object JupiterMetrics {
    val Card = 22.dp
    val Button = 14.dp
    val Chip = 10.dp
    val Screen = 16.dp
    val Gap = 12.dp
    val Inset = 16.dp
    /** Minimum touch target on every tappable control. */
    val MinTouch = 48.dp
}

/**
 * Jupiter Connect palette: black / dark-neutral surfaces and a single red
 * accent system. No green, amber, blue, purple or light backgrounds.
 */
object JupiterColors {
    // One red everywhere: OxygenOS/OnePlus red #EB0028. Every accent, brand,
    // warning and error uses this exact value — no salmon/crimson variants.
    val Accent = Color(0xFFEB0028)       // icons, links, active tab
    val AccentSoft = Color(0xFFEB0028)
    val AccentDim = Color(0xFFEB0028)
    val Red = Color(0xFFEB0028)          // primary red - matches the splash brand frame
    val Amber = Color(0xFFEB0028)        // warnings use red, never amber
    val RedTint = Color(0xFF2A1015)      // icon circles
    val ActiveTab = Color(0xFF2A0A10)
    val NavPill = Color(0xFF101012)

    val Surface = Color(0xFF000000)
    val SurfaceDim = Color(0xFF000000)
    val SurfaceBright = Color(0xFF232327)
    val Lowest = Color(0xFF000000)
    val Low = Color(0xFF141416)          // cards
    val Container = Color(0xFF141416)
    val High = Color(0xFF232327)         // raised / secondary
    val Highest = Color(0xFF232327)
    val Outline = Color(0xFF232327)
    val OutlineVariant = Color(0xFF232327)
    val Hairline = Color(0xFF232327)

    val OnSurface = Color(0xFFF2F2F4)
    val OnSurfaceVariant = Color(0xFF9A9AA2)

    val Primary = Red
    val OnPrimary = Color(0xFFFFFFFF)
    val PrimaryContainer = RedTint
    val OnPrimaryContainer = Accent
    val Secondary = Accent
    val Tertiary = Red
    val OnTertiary = Color(0xFFFFFFFF)
    val Error = Color(0xFFEB0028)
    val Warning = Accent
}

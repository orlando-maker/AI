package com.orlandonell.tailtrack.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The user-selectable accent colors from Customize. Safety orange is free; the rest are Pro. */
enum class Accent(val id: String, val displayName: String, val color: Color, val deep: Color) {
    SafetyOrange("safetyOrange", "Safety Orange", Color(0xFFF05421), Color(0xFFC73D14)),
    AvgasBlue("avgasBlue", "100LL Blue", Color(0xFF2178DB), Color(0xFF1457AD)),
    ThresholdGreen("thresholdGreen", "Threshold Green", Color(0xFF1F8F5C), Color(0xFF146B42)),
    SunsetGold("sunsetGold", "Sunset Gold", Color(0xFFD18F0F), Color(0xFFA36B05)),
    NavLightRed("navLightRed", "Nav Light Red", Color(0xFFD62938), Color(0xFFA81A29)),
    TwilightPurple("twilightPurple", "Twilight Purple", Color(0xFF734DD9), Color(0xFF5433AD));

    val requiresPro: Boolean get() = this != SafetyOrange

    companion object {
        fun fromId(id: String?): Accent = entries.firstOrNull { it.id == id } ?: SafetyOrange
    }
}

enum class AppIconChoice(val id: String, val displayName: String, val aliasSuffix: String) {
    Paper("paper", "Paper", "Paper"), Ink("ink", "Ink", "Ink"), Sunset("sunset", "Sunset", "Sunset"), Night("night", "Night", "Night");

    val requiresPro: Boolean get() = this != Paper

    companion object {
        fun fromId(id: String?): AppIconChoice = entries.firstOrNull { it.id == id } ?: Paper
    }
}

/** The TailTrack print-shop palette: cream paper, ink navy and the brand red-orange. */
@Immutable
class TailColors(
    val paper: Color,
    val card: Color,
    val ink: Color,
    val accent: Color,
    val accentDeep: Color,
    val isDark: Boolean,
) {
    val hairline: Color get() = ink.copy(alpha = 0.07f)
    val secondary: Color get() = ink.copy(alpha = 0.62f)
    val tertiary: Color get() = ink.copy(alpha = 0.38f)
}

val LocalTailColors = staticCompositionLocalOf {
    TailColors(Color(0xFFEFEADC), Color(0xFFFAF6EC), Color(0xFF14161F), Accent.SafetyOrange.color, Accent.SafetyOrange.deep, false)
}

object Palette {
    val ProGold = Color(0xFFF2BF40)
    val Ok = Color(0xFF1F8F5C)
    val Warn = Color(0xFFD18F0F)
    val Danger = Color(0xFFD62938)

    val Sky = Brush.linearGradient(listOf(Color(0xFF080D24), Color(0xFF122152), Color(0xFF1F408A)))
    val SunsetGradient = Brush.linearGradient(listOf(Color(0xFF1A4D3D), Color(0xFF0D7357)))
    val Tarmac = Brush.linearGradient(listOf(Color(0xFF262933), Color(0xFF404557)))
    val ProSky = Brush.linearGradient(listOf(Color(0xFF080D29), Color(0xFF1A1F61), Color(0xFF3D2E85)))

    /** Altitude band colors for tracks, low to high. */
    val AltitudeBands = listOf(Color(0xFF34C759), Color(0xFF30B0C7), Color(0xFF007AFF), Color(0xFF5856D6), Color(0xFFAF52DE))
}

object TailTheme {
    val colors: TailColors
        @Composable get() = LocalTailColors.current
}

private val Mono = FontFamily.Monospace

@Composable
fun TailTrackTheme(accent: Accent = Accent.SafetyOrange, darkOverride: Boolean? = null, content: @Composable () -> Unit) {
    val dark = darkOverride ?: isSystemInDarkTheme()
    val colors = if (dark) TailColors(Color(0xFF0E1017), Color(0xFF1B1E28), Color(0xFFF2EEE3), accent.color, accent.deep, true)
    else TailColors(Color(0xFFEFEADC), Color(0xFFFAF6EC), Color(0xFF14161F), accent.color, accent.deep, false)

    val scheme = if (dark) darkColorScheme(
        primary = colors.accent, onPrimary = Color.White, background = colors.paper, onBackground = colors.ink,
        surface = colors.card, onSurface = colors.ink, surfaceVariant = colors.card, onSurfaceVariant = colors.secondary,
        outline = colors.tertiary, secondary = colors.accentDeep, error = Palette.Danger,
    ) else lightColorScheme(
        primary = colors.accent, onPrimary = Color.White, background = colors.paper, onBackground = colors.ink,
        surface = colors.card, onSurface = colors.ink, surfaceVariant = colors.card, onSurfaceVariant = colors.secondary,
        outline = colors.tertiary, secondary = colors.accentDeep, error = Palette.Danger,
    )

    val typography = Typography(
        headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.5).sp),
        headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp),
        titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp),
        titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
        bodyLarge = TextStyle(fontSize = 16.sp),
        bodyMedium = TextStyle(fontSize = 14.sp),
        labelSmall = TextStyle(fontFamily = Mono, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, letterSpacing = 0.6.sp),
        labelMedium = TextStyle(fontFamily = Mono, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 0.4.sp),
    )

    CompositionLocalProvider(LocalTailColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}

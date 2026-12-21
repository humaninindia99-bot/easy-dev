package com.easydev.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Clean, calm, Claude-like premium surface: warm near-black / warm paper,
 * generous soft radii, quiet borders, ONE acid-lime accent reserved for
 * the primary action and live status. Every M3 color role is pinned so no
 * default purple (or purple-tinted container) can leak in. Dark and light
 * are both first-class.
 */
private val DarkScheme = darkColorScheme(
    primary = AccentLime,
    onPrimary = OnAccentLime,
    primaryContainer = Color(0xFF3A4A12),
    onPrimaryContainer = Color(0xFFDFF79A),
    inversePrimary = AccentLimeDeep,
    secondary = Color(0xFFCFC4A8),
    onSecondary = Color(0xFF2A2415),
    secondaryContainer = Color(0xFF3A3324),
    onSecondaryContainer = Color(0xFFEDE4CC),
    tertiary = Color(0xFF9DB38A),
    onTertiary = Color(0xFF1E2A18),
    tertiaryContainer = Color(0xFF2E3A26),
    onTertiaryContainer = Color(0xFFD6E4C4),
    background = BgDark,
    onBackground = TextDark,
    surface = PanelDark,
    onSurface = TextDark,
    surfaceVariant = Panel2Dark,
    onSurfaceVariant = MutedDark,
    surfaceTint = AccentLime,
    inverseSurface = BgLight,
    inverseOnSurface = TextLight,
    error = DarkStatus.err,
    onError = Color(0xFF2B0E08),
    errorContainer = Color(0xFF4A211A),
    onErrorContainer = Color(0xFFF2C4B8),
    outline = BorderDark,
    outlineVariant = BorderVariantDark,
    scrim = Color.Black,
    surfaceBright = Panel2Dark,
    surfaceDim = InsetDark,
    surfaceContainerLowest = InsetDark,
    surfaceContainerLow = PanelDark,
    surfaceContainer = Panel2Dark,
    surfaceContainerHigh = Panel2Dark,
    surfaceContainerHighest = Panel2Dark,
)

private val LightScheme = lightColorScheme(
    // Deep lime for text/fills on paper; the bright lime is reserved for
    // filled chips/dots with near-black text (see AccentLime).
    primary = AccentLimeDeep,
    onPrimary = Color(0xFFF7FBEA),
    primaryContainer = Color(0xFFDFF79A),
    onPrimaryContainer = Color(0xFF2A3806),
    inversePrimary = AccentLime,
    secondary = Color(0xFF6B5F45),
    onSecondary = Color(0xFFFBF8F1),
    secondaryContainer = Color(0xFFEAE2D0),
    onSecondaryContainer = Color(0xFF3A3324),
    tertiary = Color(0xFF4E6340),
    onTertiary = Color(0xFFF2F7EC),
    tertiaryContainer = Color(0xFFD6E4C4),
    onTertiaryContainer = Color(0xFF24331C),
    background = BgLight,
    onBackground = TextLight,
    surface = PanelLight,
    onSurface = TextLight,
    surfaceVariant = Panel2Light,
    onSurfaceVariant = MutedLight,
    surfaceTint = AccentLimeDeep,
    inverseSurface = Panel2Dark,
    inverseOnSurface = TextDark,
    error = Color(0xFFB23A2C),
    onError = Color(0xFFFFF4F0),
    errorContainer = Color(0xFFF6D9D2),
    onErrorContainer = Color(0xFF571F16),
    outline = BorderLight,
    outlineVariant = BorderVariantLight,
    scrim = Color.Black,
    surfaceBright = PanelLight,
    surfaceDim = Color(0xFFE2D8C2),
    surfaceContainerLowest = InsetLight,
    surfaceContainerLow = Color(0xFFF8F3E8),
    surfaceContainer = Color(0xFFF1EADA),
    surfaceContainerHigh = Color(0xFFEAE2D0),
    surfaceContainerHighest = Color(0xFFE2D8C2),
)

/** Soft premium radii: cards and sheets breathe, chips stay compact. */
private val InstrumentShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun EasyDevTheme(themeSetting: String, fontScale: Float, content: @Composable () -> Unit) {
    val dark = when (themeSetting) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    CompositionLocalProvider(
        LocalStatusColors provides if (dark) DarkStatus else LightStatus,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = easyDevTypography(fontScale),
            shapes = InstrumentShapes,
            content = content,
        )
    }
}

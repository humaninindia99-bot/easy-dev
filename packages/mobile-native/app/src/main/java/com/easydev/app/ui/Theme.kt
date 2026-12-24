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
 * Black-and-white theme (spec section 6, same tokens as the web UI).
 * The primary action is filled with the text color; red is only for
 * errors. Every M3 color role is pinned to a gray so no default purple
 * (or any hue) can leak in. Corners are 6dp everywhere.
 */
private val DarkScheme = darkColorScheme(
    primary = TextDark,
    onPrimary = BgDark,
    primaryContainer = Panel2Dark,
    onPrimaryContainer = TextDark,
    inversePrimary = AccentMonoDeep,
    secondary = MutedDark,
    onSecondary = BgDark,
    secondaryContainer = Panel2Dark,
    onSecondaryContainer = TextDark,
    tertiary = FaintDark,
    onTertiary = BgDark,
    tertiaryContainer = PanelDark,
    onTertiaryContainer = MutedDark,
    background = BgDark,
    onBackground = TextDark,
    surface = PanelDark,
    onSurface = TextDark,
    surfaceVariant = Panel2Dark,
    onSurfaceVariant = MutedDark,
    surfaceTint = TextDark,
    inverseSurface = BgLight,
    inverseOnSurface = TextLight,
    error = DarkStatus.err,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF3A1719),
    onErrorContainer = Color(0xFFF2C4C6),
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
    primary = TextLight,
    onPrimary = BgLight,
    primaryContainer = Panel2Light,
    onPrimaryContainer = TextLight,
    inversePrimary = TextDark,
    secondary = MutedLight,
    onSecondary = BgLight,
    secondaryContainer = Panel2Light,
    onSecondaryContainer = TextLight,
    tertiary = FaintLight,
    onTertiary = BgLight,
    tertiaryContainer = PanelLight,
    onTertiaryContainer = MutedLight,
    background = BgLight,
    onBackground = TextLight,
    surface = PanelLight,
    onSurface = TextLight,
    surfaceVariant = Panel2Light,
    onSurfaceVariant = MutedLight,
    surfaceTint = TextLight,
    inverseSurface = PanelDark,
    inverseOnSurface = TextDark,
    error = LightStatus.err,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF6D9DA),
    onErrorContainer = Color(0xFF5C1417),
    outline = BorderLight,
    outlineVariant = BorderVariantLight,
    scrim = Color.Black,
    surfaceBright = BgLight,
    surfaceDim = Panel2Light,
    surfaceContainerLowest = BgLight,
    surfaceContainerLow = PanelLight,
    surfaceContainer = Panel2Light,
    surfaceContainerHigh = Panel2Light,
    surfaceContainerHighest = Panel2Light,
)

/** Spec section 6: 6px corners. */
private val MonoShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(6.dp),
    extraLarge = RoundedCornerShape(6.dp),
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
            shapes = MonoShapes,
            content = content,
        )
    }
}

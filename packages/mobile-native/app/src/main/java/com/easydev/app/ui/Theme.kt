package com.easydev.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

val AccentGreen = Color(0xFF3FB950)
val BgDark = Color(0xFF0D1117)
val PanelDark = Color(0xFF161B22)
val Panel2Dark = Color(0xFF1C2129)
val BorderDark = Color(0xFF30363D)
val TextDark = Color(0xFFE6EDF3)
val MutedDark = Color(0xFF8B949E)
val CodeBg = Color(0xFF0A0E14)
val Amber = Color(0xFFD29922)
val RedAccent = Color(0xFFF85149)
val BlueAccent = Color(0xFF58A6FF)

private val DarkScheme = darkColorScheme(
    primary = AccentGreen,
    onPrimary = Color(0xFF04160A),
    secondary = BlueAccent,
    background = BgDark,
    onBackground = TextDark,
    surface = PanelDark,
    onSurface = TextDark,
    surfaceVariant = Panel2Dark,
    onSurfaceVariant = MutedDark,
    outline = BorderDark,
    error = RedAccent,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF1A7F37),
    onPrimary = Color.White,
    secondary = Color(0xFF0969DA),
    background = Color(0xFFF6F8FA),
    onBackground = Color(0xFF1F2328),
    surface = Color.White,
    onSurface = Color(0xFF1F2328),
    surfaceVariant = Color(0xFFEAEEF2),
    onSurfaceVariant = Color(0xFF59636E),
    outline = Color(0xFFD1D9E0),
    error = Color(0xFFD1242F),
)

@Composable
fun EasyDevTheme(themeSetting: String, fontScale: Float, content: @Composable () -> Unit) {
    val dark = when (themeSetting) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    val base = Typography()
    fun scaled(style: TextStyle): TextStyle =
        style.copy(fontSize = (style.fontSize.value * fontScale).sp)
    val typography = Typography(
        displayLarge = scaled(base.displayLarge),
        headlineMedium = scaled(base.headlineMedium),
        titleLarge = scaled(base.titleLarge),
        titleMedium = scaled(base.titleMedium),
        bodyLarge = scaled(base.bodyLarge),
        bodyMedium = scaled(base.bodyMedium),
        bodySmall = scaled(base.bodySmall),
        labelLarge = scaled(base.labelLarge),
        labelMedium = scaled(base.labelMedium),
        labelSmall = scaled(base.labelSmall),
    )
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = typography,
        content = content,
    )
}

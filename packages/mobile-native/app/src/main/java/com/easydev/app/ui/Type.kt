package com.easydev.app.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.easydev.app.R

/**
 * Vazirmatn (bundled in res/font, OFL — see assets/Vazirmatn-OFL.txt) is the
 * UI face for both Persian and Latin. JetBrains Mono (below) carries code,
 * model ids and instrument readouts; stats use tabular figures so numbers
 * don't jitter.
 */
val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
    Font(R.font.vazirmatn_bold, FontWeight.ExtraBold),
)

/** JetBrains Mono (bundled in res/font, OFL — assets/licenses/JetBrainsMono-OFL.txt):
 *  code, terminal, model ids, the wordmark and instrument readouts. */
val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
    Font(R.font.jetbrains_mono_bold, FontWeight.ExtraBold),
    Font(R.font.jetbrains_mono_italic, FontWeight.Normal, FontStyle.Italic),
)

/** Dense-but-breathable scale; [fontScale] is the user's setting. */
fun easyDevTypography(fontScale: Float): Typography {
    fun style(
        size: Float,
        lineHeight: Float,
        weight: FontWeight = FontWeight.Normal,
        letterSpacing: Float = 0f,
    ) = TextStyle(
        fontFamily = Vazirmatn,
        fontWeight = weight,
        fontSize = (size * fontScale).sp,
        lineHeight = (lineHeight * fontScale).sp,
        letterSpacing = letterSpacing.sp,
    )
    return Typography(
        displayLarge = style(34f, 40f, FontWeight.ExtraBold),
        headlineMedium = style(24f, 30f, FontWeight.Bold),
        titleLarge = style(20f, 26f, FontWeight.Bold),
        titleMedium = style(16f, 22f, FontWeight.Bold),
        titleSmall = style(14f, 19f, FontWeight.Bold),
        bodyLarge = style(16f, 24f),
        bodyMedium = style(14f, 21f),
        bodySmall = style(12.5f, 18f),
        labelLarge = style(13f, 17f, FontWeight.Medium),
        labelMedium = style(11.5f, 15f, FontWeight.Medium, letterSpacing = 0.3f),
        labelSmall = style(10.5f, 14f, FontWeight.Medium, letterSpacing = 0.5f),
    )
}

/** Instrument readout: JetBrains Mono + tabular figures (cost, tokens, latency). */
fun statStyle(sizeSp: Float = 11.5f, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = JetBrainsMono,
    fontWeight = weight,
    fontSize = sizeSp.sp,
    lineHeight = (sizeSp * 1.45f).sp,
    fontFeatureSettings = "tnum",
)

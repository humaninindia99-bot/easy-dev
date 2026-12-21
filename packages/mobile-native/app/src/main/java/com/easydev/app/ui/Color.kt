package com.easydev.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Easy Dev design tokens — "developer's instrument panel".
 * Values mirror design-tokens.json / DESIGN.md at the repo root exactly;
 * change them there first, then here. One accent (acid lime) on warm
 * near-black / warm paper; status colors are muted and theme-aware.
 */

// ---- signature accent -------------------------------------------------------
val AccentLime = Color(0xFFC8F542)
val OnAccentLime = Color(0xFF1B2104)
val AccentLimeDeep = Color(0xFF4E6B00) // accent-text on paper

// ---- dark -------------------------------------------------------------------
val BgDark = Color(0xFF141210)
val PanelDark = Color(0xFF1C1915) // surface
val Panel2Dark = Color(0xFF24201A) // surface-2
val InsetDark = Color(0xFF0F0D0B)
val BorderDark = Color(0xFF4C4536) // border-strong
val BorderVariantDark = Color(0xFF332E25) // border
val TextDark = Color(0xFFEDE8DC)
val MutedDark = Color(0xFFACA28F)
val FaintDark = Color(0xFF8A8069)

// ---- light (paper) ----------------------------------------------------------
val BgLight = Color(0xFFF4EFE3)
val PanelLight = Color(0xFFFCF9F1)
val Panel2Light = Color(0xFFEFE9DA)
val InsetLight = Color(0xFFECE5D4)
val BorderLight = Color(0xFFB7AB8E)
val BorderVariantLight = Color(0xFFDCD2BB)
val TextLight = Color(0xFF221E15)
val MutedLight = Color(0xFF655C49)
val FaintLight = Color(0xFF6E6350)

// ---- code / terminal readout (dark inset in both themes) --------------------
val CodeBg = InsetDark
val CodeText = TextDark
val CodeMuted = FaintDark

// ---- muted status set (per theme, from design-tokens.json) ------------------
data class StatusColors(
    val ok: Color,
    val warn: Color,
    val err: Color,
    val info: Color,
)

val DarkStatus = StatusColors(
    ok = Color(0xFF93BC6E),
    warn = Color(0xFFD9A441),
    err = Color(0xFFDE7A68),
    info = Color(0xFF8FA9B8),
)
val LightStatus = StatusColors(
    ok = Color(0xFF4E7A34),
    warn = Color(0xFF96690F),
    err = Color(0xFFB2442F),
    info = Color(0xFF47697E),
)

/** Provided by EasyDevTheme; defaults to dark so previews still render. */
val LocalStatusColors = staticCompositionLocalOf { DarkStatus }

// ---- legacy aliases ---------------------------------------------------------
val AccentGreen = AccentLime
val Amber = DarkStatus.warn
val RedAccent = DarkStatus.err
val BlueAccent = DarkStatus.info

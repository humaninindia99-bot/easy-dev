package com.easydev.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Easy Dev design tokens — black and white only (spec section 6, same
 * values as the web UI). No accent color: the primary action is filled
 * with the text color, red is reserved for errors, and status is shown
 * by gray tone + label, never by hue. No gradients, no glow, no emoji
 * icons (glyphs are drawn in Glyphs.kt).
 *
 * Light: bg #FCFCFB, text #16181D, muted #666B73, border #E2E4E7,
 *        surface #F2F3F4.
 * Dark:  bg #101217, text #E9EAEE, muted #9A9FA9, border #282C35,
 *        surface #191C23.
 */

// ---- monochrome "accent" (a mid gray readable on both themes) --------------
/** Filled chips/markers that must read on light and dark alike. */
val AccentMono = Color(0xFF8A8F98)
val OnAccentMono = Color(0xFF101217)
/** Accent-as-text on the light theme (the dark theme uses [TextDark]). */
val AccentMonoDeep = Color(0xFF16181D)

// ---- dark -------------------------------------------------------------------
val BgDark = Color(0xFF101217)
val PanelDark = Color(0xFF191C23) // surface
val Panel2Dark = Color(0xFF1F232D) // surface-2
val InsetDark = Color(0xFF0B0D11)
val BorderDark = Color(0xFF3A3F4A) // border-strong
val BorderVariantDark = Color(0xFF282C35) // border
val TextDark = Color(0xFFE9EAEE)
val MutedDark = Color(0xFF9A9FA9)
val FaintDark = Color(0xFF767C88)

// ---- light ------------------------------------------------------------------
val BgLight = Color(0xFFFCFCFB)
val PanelLight = Color(0xFFF2F3F4) // surface
val Panel2Light = Color(0xFFE9EAEC) // surface-2
val InsetLight = Color(0xFFF2F3F4)
val BorderLight = Color(0xFFC9CCD1) // border-strong
val BorderVariantLight = Color(0xFFE2E4E7) // border
val TextLight = Color(0xFF16181D)
val MutedLight = Color(0xFF666B73)
val FaintLight = Color(0xFF8A8F98)

// ---- code / terminal readout (dark inset in both themes) --------------------
val CodeBg = Color(0xFF101217)
val CodeText = Color(0xFFE9EAEE)
val CodeMuted = Color(0xFF9A9FA9)

// ---- status set (grayscale; red only for errors) ----------------------------
data class StatusColors(
    val ok: Color,
    val warn: Color,
    val err: Color,
    val info: Color,
)

val DarkStatus = StatusColors(
    ok = Color(0xFFE9EAEE),
    warn = Color(0xFFC9CCD1),
    err = Color(0xFFE5484D),
    info = Color(0xFF9A9FA9),
)
val LightStatus = StatusColors(
    ok = Color(0xFF16181D),
    warn = Color(0xFF3A3F4A),
    err = Color(0xFFC62F35),
    info = Color(0xFF666B73),
)

/** Provided by EasyDevTheme; defaults to dark so previews still render. */
val LocalStatusColors = staticCompositionLocalOf { DarkStatus }

// ---- legacy aliases (kept so older call sites keep compiling) ---------------
val Amber = DarkStatus.warn
val RedAccent = DarkStatus.err
val BlueAccent = DarkStatus.info

package com.easydev.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Domain glyphs the small material-icons-core set doesn't carry (mic, attach,
 * folder, terminal, git, plug, …). Drawn on the same 24dp grid with round
 * caps so they read as one instrument set next to the Material icons — and
 * never as emoji. Decorative by default (the labelled control speaks for
 * TalkBack); pass [description] when the glyph stands alone.
 */
enum class Glyph {
    MIC, ATTACH, IMAGE, FOLDER, TERMINAL, GIT, CHAT, PLUG, VOLUME, COPY,
    ROBOT, KEY, CHECKLIST, CODE, STOP, FILE, BOLT, CLOUD, SPEAKER_OFF, HOME,
    SPARKLE, WRENCH, PUZZLE, SERVER, SHARE, DOWNLOAD,
    PLAY, PAUSE, COMPASS, SEARCH, PEN, MAIL, HASH, USERS, LAYERS, SHIELD, CPU,
    MENU, PLUS,
}

/**
 * Team avatar icons are stored as short keys (the legacy `emoji` field) and
 * rendered as line glyphs — never as emoji. Values saved by older versions
 * (actual emoji) map to the closest glyph; anything unknown falls back to
 * the bot glyph so no emoji can reach the UI.
 */
val TEAM_ICON_KEYS = listOf(
    "bot", "compass", "code", "search", "pen", "mail",
    "chat", "git", "terminal", "shield", "zap", "puzzle",
)

fun teamIconGlyph(value: String): Glyph = when (value.trim().lowercase()) {
    "bot", "robot" -> Glyph.ROBOT
    "compass" -> Glyph.COMPASS
    "code" -> Glyph.CODE
    "search" -> Glyph.SEARCH
    "pen", "pencil", "writer" -> Glyph.PEN
    "mail", "email" -> Glyph.MAIL
    "chat", "msg", "message" -> Glyph.CHAT
    "git", "github" -> Glyph.GIT
    "file", "doc" -> Glyph.FILE
    "layers" -> Glyph.LAYERS
    "plug", "mcp" -> Glyph.PLUG
    "puzzle" -> Glyph.PUZZLE
    "terminal" -> Glyph.TERMINAL
    "cpu", "engine" -> Glyph.CPU
    "shield" -> Glyph.SHIELD
    "zap", "bolt" -> Glyph.BOLT
    "users", "team" -> Glyph.USERS
    "hash", "channel", "#" -> Glyph.HASH
    "wrench", "tool" -> Glyph.WRENCH
    "key" -> Glyph.KEY
    "sparkle" -> Glyph.SPARKLE
    "home" -> Glyph.HOME
    "cloud" -> Glyph.CLOUD
    "mic" -> Glyph.MIC
    "image" -> Glyph.IMAGE
    "folder" -> Glyph.FOLDER
    "checklist" -> Glyph.CHECKLIST
    "share" -> Glyph.SHARE
    "download" -> Glyph.DOWNLOAD
    // Legacy emoji values written before the icon picker existed.
    "\uD83E\uDD16" -> Glyph.ROBOT
    "\uD83E\uDDED" -> Glyph.COMPASS
    "\uD83D\uDCBB" -> Glyph.CODE
    "\uD83D\uDD0E", "\uD83D\uDD0D" -> Glyph.SEARCH
    "\u270D\uFE0F", "\u270D" -> Glyph.PEN
    "\uD83D\uDCE7", "\u2709\uFE0F", "\u2709" -> Glyph.MAIL
    "\uD83D\uDCAC" -> Glyph.CHAT
    "\uD83D\uDC19" -> Glyph.GIT
    "\uD83D\uDCDD" -> Glyph.FILE
    "\uD83D\uDCD0" -> Glyph.LAYERS
    "\uD83E\uDDE9" -> Glyph.PUZZLE
    "\uD83D\uDD0C" -> Glyph.PLUG
    "\uD83D\uDEE0\uFE0F", "\uD83D\uDEE0" -> Glyph.WRENCH
    "\u26A1" -> Glyph.BOLT
    "\uD83D\uDEE1\uFE0F", "\uD83D\uDEE1" -> Glyph.SHIELD
    else -> Glyph.ROBOT
}

/** Normalize a stored avatar value to a known icon key for the picker. */
fun teamIconKey(value: String): String {
    val v = value.trim().lowercase()
    return if (v in TEAM_ICON_KEYS) v else when (teamIconGlyph(value)) {
        Glyph.COMPASS -> "compass"
        Glyph.CODE -> "code"
        Glyph.SEARCH -> "search"
        Glyph.PEN -> "pen"
        Glyph.MAIL -> "mail"
        Glyph.CHAT -> "chat"
        Glyph.GIT -> "git"
        Glyph.TERMINAL -> "terminal"
        Glyph.SHIELD -> "shield"
        Glyph.BOLT -> "zap"
        Glyph.PUZZLE -> "puzzle"
        else -> "bot"
    }
}

@Composable
fun GlyphIcon(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    tint: Color = LocalContentColor.current,
    description: String? = null,
) {
    val semantics = if (description != null) {
        Modifier.semantics { contentDescription = description }
    } else {
        Modifier.clearAndSetSemantics { }
    }
    Canvas(modifier = modifier.then(semantics).size(size)) {
        val u = this.size.width / 24f
        val stroke = Stroke(width = 1.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, p(x1, y1), p(x2, y2), strokeWidth = stroke.width, cap = StrokeCap.Round)
        fun rect(x: Float, y: Float, w: Float, h: Float, radius: Float = 0f) =
            drawRoundRect(
                tint, topLeft = p(x, y), size = Size(w * u, h * u),
                cornerRadius = CornerRadius(radius * u, radius * u), style = stroke,
            )
        fun fillRect(x: Float, y: Float, w: Float, h: Float) =
            drawRect(tint, topLeft = p(x, y), size = Size(w * u, h * u))
        fun circle(cx: Float, cy: Float, r: Float, filled: Boolean = false) =
            if (filled) drawCircle(tint, r * u, p(cx, cy))
            else drawCircle(tint, r * u, p(cx, cy), style = stroke)
        fun path(close: Boolean = false, block: Path.() -> Unit) {
            val path = Path().apply {
                block()
                if (close) close()
            }
            drawPath(path, tint, style = stroke)
        }
        fun Path.m(x: Float, y: Float) = moveTo(x * u, y * u)
        fun Path.l(x: Float, y: Float) = lineTo(x * u, y * u)
        fun fillPath(block: Path.() -> Unit) {
            val path = Path().apply { block(); close() }
            drawPath(path, tint)
        }

        when (glyph) {
            Glyph.MIC -> {
                rect(9f, 3f, 6f, 11f, radius = 3f)
                path { m(5.5f, 11f); l(5.5f, 13f); quadraticBezierTo(12f * u, 19.5f * u, 18.5f * u, 13f * u); l(18.5f, 11f) }
                line(12f, 18f, 12f, 21f)
                line(8.5f, 21f, 15.5f, 21f)
            }
            Glyph.ATTACH -> path {
                m(19f, 12.5f); l(11f, 20.5f)
                quadraticBezierTo(8f * u, 23f * u, 5.5f * u, 20.5f * u)
                quadraticBezierTo(3f * u, 18f * u, 5.5f * u, 15.5f * u)
                l(14.5f, 6.5f)
                quadraticBezierTo(16.5f * u, 4.5f * u, 18.5f * u, 6.5f * u)
                quadraticBezierTo(20.5f * u, 8.5f * u, 18.5f * u, 10.5f * u)
                l(10f, 19f)
            }
            Glyph.IMAGE -> {
                rect(3.5f, 5f, 17f, 14f, radius = 1.5f)
                circle(8.5f, 9.5f, 1.6f, filled = true)
                path { m(4f, 17f); l(10f, 12f); l(13.5f, 15f); l(16f, 13f); l(20f, 17f) }
            }
            Glyph.FOLDER -> path(close = true) {
                m(3f, 6f); l(9.5f, 6f); l(11.5f, 8.5f); l(21f, 8.5f); l(21f, 18.5f); l(3f, 18.5f)
            }
            Glyph.TERMINAL -> {
                rect(3f, 4.5f, 18f, 15f, radius = 1.5f)
                path { m(7f, 9f); l(10.5f, 12f); l(7f, 15f) }
                line(13f, 15.5f, 17.5f, 15.5f)
            }
            Glyph.GIT -> {
                circle(6.5f, 5.5f, 2.3f)
                circle(6.5f, 18.5f, 2.3f)
                circle(17.5f, 8.5f, 2.3f)
                line(6.5f, 7.8f, 6.5f, 16.2f)
                path { m(17.5f, 10.8f); l(17.5f, 14f); quadraticBezierTo(17.5f * u, 17f * u, 14f * u, 17.5f * u); l(9f, 18f) }
            }
            Glyph.CHAT -> path(close = true) {
                m(4f, 5f); l(20f, 5f); l(20f, 16f); l(10f, 16f); l(5.5f, 20f); l(5.5f, 16f); l(4f, 16f)
            }
            Glyph.PLUG -> {
                line(8f, 3f, 8f, 8f)
                line(16f, 3f, 16f, 8f)
                path(close = true) { m(5.5f, 8f); l(18.5f, 8f); l(18.5f, 12f); l(15f, 15.5f); l(9f, 15.5f); l(5.5f, 12f) }
                line(12f, 15.5f, 12f, 21f)
            }
            Glyph.VOLUME -> {
                path(close = true) { m(4f, 9.5f); l(8f, 9.5f); l(13f, 5.5f); l(13f, 18.5f); l(8f, 14.5f); l(4f, 14.5f) }
                path { m(16f, 9f); quadraticBezierTo(19f * u, 12f * u, 16f * u, 15f * u) }
                path { m(18.5f, 6.5f); quadraticBezierTo(23f * u, 12f * u, 18.5f * u, 17.5f * u) }
            }
            Glyph.SPEAKER_OFF -> {
                path(close = true) { m(4f, 9.5f); l(8f, 9.5f); l(13f, 5.5f); l(13f, 18.5f); l(8f, 14.5f); l(4f, 14.5f) }
                line(16.5f, 9.5f, 21f, 14.5f)
                line(21f, 9.5f, 16.5f, 14.5f)
            }
            Glyph.COPY -> {
                rect(9f, 9f, 11f, 11f, radius = 1.5f)
                path { m(5f, 15f); l(4f, 15f); l(4f, 4f); l(15f, 4f); l(15f, 5f) }
            }
            Glyph.ROBOT -> {
                line(12f, 3f, 12f, 6f)
                circle(12f, 3f, 1.2f, filled = true)
                rect(4.5f, 6f, 15f, 12f, radius = 2f)
                circle(9f, 11.5f, 1.3f, filled = true)
                circle(15f, 11.5f, 1.3f, filled = true)
                line(9f, 15f, 15f, 15f)
            }
            Glyph.KEY -> {
                circle(8f, 15f, 4.5f)
                line(11.2f, 11.8f, 20f, 3f)
                line(16.5f, 6.5f, 19.5f, 9.5f)
                line(13.5f, 9.5f, 16f, 12f)
            }
            Glyph.CHECKLIST -> {
                path { m(3.5f, 6f); l(5.5f, 8f); l(9f, 4.5f) }
                line(12f, 6.5f, 20.5f, 6.5f)
                path { m(3.5f, 13f); l(5.5f, 15f); l(9f, 11.5f) }
                line(12f, 13.5f, 20.5f, 13.5f)
                line(12f, 19.5f, 20.5f, 19.5f)
                circle(5.5f, 19.5f, 1.2f, filled = true)
            }
            Glyph.CODE -> {
                path { m(8.5f, 7f); l(4f, 12f); l(8.5f, 17f) }
                path { m(15.5f, 7f); l(20f, 12f); l(15.5f, 17f) }
                line(13.5f, 5f, 10.5f, 19f)
            }
            Glyph.STOP -> fillRect(6.5f, 6.5f, 11f, 11f)
            Glyph.FILE -> {
                path(close = true) { m(6f, 3.5f); l(14f, 3.5f); l(18.5f, 8f); l(18.5f, 20.5f); l(6f, 20.5f) }
                path { m(14f, 3.5f); l(14f, 8.5f); l(18.5f, 8.5f) }
            }
            Glyph.BOLT -> path(close = true) {
                m(13f, 2.5f); l(5f, 13.5f); l(10.5f, 13.5f); l(9.5f, 21.5f); l(18.5f, 10f); l(12.5f, 10f)
            }
            Glyph.HOME -> {
                path { m(4f, 11f); l(12f, 4f); l(20f, 11f) }
                path { m(6.5f, 9.5f); l(6.5f, 20f); l(17.5f, 20f); l(17.5f, 9.5f) }
                rect(10f, 14.5f, 4f, 5.5f)
            }
            Glyph.SPARKLE -> {
                path(close = true) {
                    m(11f, 3f); l(13f, 9f); l(19f, 11f); l(13f, 13f)
                    l(11f, 19f); l(9f, 13f); l(3f, 11f); l(9f, 9f)
                }
                path(close = true) {
                    m(18.5f, 15.5f); l(19.5f, 18f); l(22f, 19f); l(19.5f, 20f)
                    l(18.5f, 22.5f); l(17.5f, 20f); l(15f, 19f); l(17.5f, 18f)
                }
            }
            Glyph.WRENCH -> path {
                m(14.5f, 6.5f)
                quadraticBezierTo(14.5f * u, 3.5f * u, 18f * u, 3.5f * u)
                l(15.8f, 6.2f); l(18.5f, 8.5f); l(21f, 6.5f)
                quadraticBezierTo(21f * u, 10f * u, 17.8f * u, 10.5f * u)
                l(8.5f, 19.8f)
                quadraticBezierTo(6.8f * u, 21.5f * u, 5f * u, 19.8f * u)
                quadraticBezierTo(3.3f * u, 18f * u, 5f * u, 16.3f * u)
                l(13.8f, 7.5f)
            }
            Glyph.PUZZLE -> path {
                m(9f, 4f); l(9f, 7f)
                quadraticBezierTo(6.5f * u, 7f * u, 6.5f * u, 9.5f * u)
                quadraticBezierTo(6.5f * u, 12f * u, 9f * u, 12f * u)
                l(9f, 20f); l(20f, 20f); l(20f, 12f); l(15f, 12f)
                quadraticBezierTo(15f * u, 9.5f * u, 17.5f * u, 9.5f * u)
                quadraticBezierTo(20f * u, 9.5f * u, 20f * u, 7f * u)
                l(15f, 7f)
                quadraticBezierTo(15f * u, 4.5f * u, 12.5f * u, 4.5f * u)
                quadraticBezierTo(10f * u, 4.5f * u, 9.8f * u, 4f * u)
            }
            Glyph.SERVER -> {
                rect(4f, 4f, 16f, 7f, radius = 1.5f)
                rect(4f, 13f, 16f, 7f, radius = 1.5f)
                circle(7.5f, 7.5f, 1.1f, filled = true)
                circle(7.5f, 16.5f, 1.1f, filled = true)
                line(11f, 7.5f, 17f, 7.5f)
                line(11f, 16.5f, 17f, 16.5f)
            }
            Glyph.SHARE -> {
                path { m(12f, 15f); l(12f, 4f) }
                path { m(7.5f, 7.5f); l(12f, 3.5f); l(16.5f, 7.5f) }
                path { m(5f, 12f); l(5f, 20f); l(19f, 20f); l(19f, 12f) }
            }
            Glyph.DOWNLOAD -> {
                path { m(12f, 4f); l(12f, 15f) }
                path { m(7.5f, 11f); l(12f, 15.5f); l(16.5f, 11f) }
                path { m(5f, 19.5f); l(19f, 19.5f) }
            }
            Glyph.CLOUD -> path {
                m(7f, 18.5f)
                quadraticBezierTo(3.5f * u, 18.5f * u, 3.5f * u, 15f * u)
                quadraticBezierTo(3.5f * u, 11.8f * u, 6.8f * u, 11.3f * u)
                quadraticBezierTo(8f * u, 7.5f * u, 12f * u, 7.5f * u)
                quadraticBezierTo(16.5f * u, 7.5f * u, 17.3f * u, 11.5f * u)
                quadraticBezierTo(20.5f * u, 12f * u, 20.5f * u, 15f * u)
                quadraticBezierTo(20.5f * u, 18.5f * u, 17f * u, 18.5f * u)
                l(7f, 18.5f)
            }
            Glyph.PLAY -> fillPath { m(8f, 5f); l(19f, 12f); l(8f, 19f) }
            Glyph.PAUSE -> {
                fillRect(6.5f, 5f, 3.5f, 14f)
                fillRect(14f, 5f, 3.5f, 14f)
            }
            Glyph.COMPASS -> {
                circle(12f, 12f, 9f)
                path(close = true) { m(15.5f, 8.5f); l(13.5f, 13.5f); l(8.5f, 15.5f); l(10.5f, 10.5f) }
                circle(12f, 12f, 0.9f, filled = true)
            }
            Glyph.SEARCH -> {
                circle(11f, 11f, 6.5f)
                line(15.8f, 15.8f, 20.5f, 20.5f)
            }
            Glyph.PEN -> {
                path(close = true) { m(17f, 3.5f); l(20.5f, 7f); l(8f, 19.5f); l(3.5f, 20.5f); l(4.5f, 16f) }
                line(14.5f, 6f, 18f, 9.5f)
            }
            Glyph.MAIL -> {
                rect(3f, 5.5f, 18f, 13f, radius = 2f)
                path { m(3.5f, 7f); l(12f, 13f); l(20.5f, 7f) }
            }
            Glyph.HASH -> {
                line(9.5f, 3.5f, 7.5f, 20.5f)
                line(16.5f, 3.5f, 14.5f, 20.5f)
                line(4f, 8.5f, 20.5f, 8.5f)
                line(3.5f, 15.5f, 20f, 15.5f)
            }
            Glyph.USERS -> {
                circle(9f, 8f, 3.5f)
                path { m(3f, 20f); quadraticBezierTo(3f * u, 14.5f * u, 9f * u, 14.5f * u); quadraticBezierTo(15f * u, 14.5f * u, 15f * u, 20f * u) }
                path { m(15.5f, 5.2f); quadraticBezierTo(18.5f * u, 7f * u, 15.5f * u, 11f * u) }
                path { m(17.5f, 15f); quadraticBezierTo(20.5f * u, 16f * u, 21f * u, 20f * u) }
            }
            Glyph.LAYERS -> {
                path(close = true) { m(12f, 3.5f); l(21f, 8.5f); l(12f, 13.5f); l(3f, 8.5f) }
                path { m(3.5f, 13f); l(12f, 17.5f); l(20.5f, 13f) }
                path { m(3.5f, 17f); l(12f, 21.5f); l(20.5f, 17f) }
            }
            Glyph.SHIELD -> {
                path(close = true) {
                    m(12f, 3f); l(19.5f, 5.5f); l(19.5f, 11.5f)
                    quadraticBezierTo(19.5f * u, 18f * u, 12f * u, 21f * u)
                    quadraticBezierTo(4.5f * u, 18f * u, 4.5f * u, 11.5f * u)
                    l(4.5f, 5.5f)
                }
                path { m(9f, 11.5f); l(11.2f, 13.8f); l(15.2f, 9.5f) }
            }
            Glyph.MENU -> {
                line(4f, 6.5f, 20f, 6.5f)
                line(4f, 12f, 20f, 12f)
                line(4f, 17.5f, 20f, 17.5f)
            }
            Glyph.PLUS -> {
                line(12f, 5f, 12f, 19f)
                line(5f, 12f, 19f, 12f)
            }
            Glyph.CPU -> {
                rect(6f, 6f, 12f, 12f, radius = 2f)
                rect(9.5f, 9.5f, 5f, 5f, radius = 1f)
                line(9f, 3f, 9f, 6f); line(15f, 3f, 15f, 6f)
                line(9f, 18f, 9f, 21f); line(15f, 18f, 15f, 21f)
                line(3f, 9f, 6f, 9f); line(3f, 15f, 6f, 15f)
                line(18f, 9f, 21f, 9f); line(18f, 15f, 21f, 15f)
            }
        }
    }
}

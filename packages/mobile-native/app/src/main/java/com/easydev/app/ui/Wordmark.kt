package com.easydev.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * The "easydev_" wordmark — ALWAYS left-to-right, even inside the Persian
 * RTL layout. The old version was three separate Text("easy")/Text("dev")/
 * Text("_") in a Row, so the RTL layout direction laid them out right to
 * left and the logo read "_deveasy". This is a single annotated string
 * rendered under a forced LTR layout direction + LTR text direction, so
 * the glyph order can never flip.
 */
@Composable
fun EasyDevWordmark(
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 40.sp,
    color: Color = MaterialTheme.colorScheme.onSurface,
    accentColor: Color = MaterialTheme.colorScheme.primary,
) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = color)) { append("easy") }
        withStyle(SpanStyle(color = accentColor)) { append("dev") }
        withStyle(SpanStyle(color = AccentLime)) { append("_") }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            text = text,
            modifier = modifier.semantics { contentDescription = "easydev" },
            style = TextStyle(
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.ExtraBold,
                fontSize = fontSize,
                letterSpacing = (-0.5).sp,
                textDirection = TextDirection.Ltr,
            ),
            maxLines = 1,
        )
    }
}

/**
 * Wraps [content] in a forced LTR layout direction — for Latin-script
 * readouts (URLs, model ids, file paths, code) inside RTL screens, where
 * the surrounding Row/Column would otherwise mirror them.
 */
@Composable
fun LtrIsolate(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        content()
    }
}

/** Unicode LTR isolate (U+2066 … U+2069) for Latin runs inside RTL text. */
fun String.ltrIsolate(): String = "\u2066$this\u2069"

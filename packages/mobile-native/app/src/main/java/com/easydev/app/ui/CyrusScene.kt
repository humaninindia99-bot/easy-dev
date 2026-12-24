package com.easydev.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Tomb of Cyrus scene for the empty chat only (spec sections 7/9) —
 * the native counterpart of the web canvas: stepped stone platform,
 * columned chamber with a pitched roof, ground line and passing birds,
 * drawn as monochrome line work in the theme's gray tones.
 *
 * The animation lives inside this composable, so it runs only while the
 * empty chat is on screen; once a message exists (or a panel covers the
 * chat) the scene leaves composition and the loop stops with it.
 */
@Composable
fun CyrusScene(modifier: Modifier = Modifier) {
    val line = MaterialTheme.colorScheme.onSurfaceVariant
    val faint = MaterialTheme.colorScheme.outlineVariant
    val transition = rememberInfiniteTransition(label = "cyrusBirds")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 24000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "cyrusDrift",
    )
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(132.dp)
            .semantics { contentDescription = "Tomb of Cyrus" },
    ) {
        val w = size.width
        val h = size.height
        val groundY = h * 0.92f
        val cx = w / 2f
        val stroke = 1.6f

        // Ground line.
        drawLine(faint, Offset(w * 0.04f, groundY), Offset(w * 0.96f, groundY), stroke)

        // Stepped platform: six receding steps, widest at the ground.
        val steps = 6
        val stepH = h * 0.055f
        val baseHalf = w * 0.30f
        for (i in 0 until steps) {
            val half = baseHalf * (1f - i * 0.09f)
            val y = groundY - (i + 1) * stepH
            drawRect(
                color = line,
                topLeft = Offset(cx - half, y),
                size = Size(half * 2f, stepH),
                style = Stroke(stroke),
            )
        }
        val platformTop = groundY - steps * stepH

        // Chamber: walls, four columns, pitched roof.
        val chamberHalf = w * 0.13f
        val chamberH = h * 0.30f
        val chamberTop = platformTop - chamberH
        drawRect(
            color = line,
            topLeft = Offset(cx - chamberHalf, chamberTop),
            size = Size(chamberHalf * 2f, chamberH),
            style = Stroke(stroke),
        )
        // Door.
        drawRect(
            color = line,
            topLeft = Offset(cx - w * 0.022f, platformTop - chamberH * 0.62f),
            size = Size(w * 0.044f, chamberH * 0.62f),
            style = Stroke(stroke),
        )
        // Columns.
        for (fx in listOf(-0.085f, -0.045f, 0.045f, 0.085f)) {
            val x = cx + w * fx
            drawLine(line, Offset(x, chamberTop), Offset(x, platformTop), stroke)
        }
        // Pitched roof.
        val roof = Path().apply {
            moveTo(cx - chamberHalf - w * 0.03f, chamberTop)
            lineTo(cx, chamberTop - h * 0.16f)
            lineTo(cx + chamberHalf + w * 0.03f, chamberTop)
            close()
        }
        drawPath(roof, line, style = Stroke(stroke))

        // Passing birds: small chevrons drifting across, wrapping around.
        for (i in 0 until 3) {
            val phase = (drift + i * 0.37f) % 1f
            val bx = w * (0.05f + phase * 0.9f)
            val by = h * (0.10f + i * 0.07f) +
                kotlin.math.sin((phase * 6.283f + i).toDouble()).toFloat() * h * 0.012f
            val s = w * 0.016f
            val bird = Path().apply {
                moveTo(bx - s, by)
                quadraticBezierTo(bx - s * 0.4f, by - s * 0.7f, bx, by)
                quadraticBezierTo(bx + s * 0.4f, by - s * 0.7f, bx + s, by)
            }
            drawPath(bird, line, style = Stroke(stroke))
        }
    }
}

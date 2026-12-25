package ru.mesh.expressive.ui.components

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Material 3 Expressive 1.5 — анимированный волнистый индикатор прогресса (WavyProgressIndicator).
 * Активный участок рисуется живой бегущей синусоидой, оставшийся — ровной линией.
 */
@Composable
fun ExpressiveWavyProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    strokeWidth: Dp = 4.dp,
    amplitude: Dp = 3.dp,
    wavelength: Dp = 24.dp,
    animate: Boolean = true
) {
    val clamped = progress.coerceIn(0f, 1f)
    val phase = if (animate && clamped > 0.01f && clamped < 0.999f) {
        val transition = rememberInfiniteTransition(label = "wavy_progress")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "wavy_phase"
        )
        value
    } else {
        0f
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(amplitude * 2 + strokeWidth + 2.dp)
    ) {
        val midY = size.height / 2f
        val strokePx = strokeWidth.toPx()
        val ampPx = amplitude.toPx()
        val wavePx = wavelength.toPx().coerceAtLeast(8f)
        val splitX = size.width * clamped

        // Оставшийся трек
        if (splitX < size.width - strokePx) {
            drawLine(
                color = trackColor,
                start = Offset((splitX + strokePx).coerceAtMost(size.width), midY),
                end = Offset(size.width, midY),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }

        // Активная волна
        if (splitX > 2f) {
            val path = Path()
            val step = 3f
            var x = 0f
            var first = true
            while (x <= splitX) {
                val edgeFade = ((splitX - x) / (wavePx * 0.4f)).coerceIn(0f, 1f)
                val y = midY + sin((x / wavePx) * 2.0 * PI - phase).toFloat() * ampPx * edgeFade
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                x += step
            }
            path.lineTo(splitX, midY)
            drawPath(
                path = path,
                color = activeColor,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
    }
}

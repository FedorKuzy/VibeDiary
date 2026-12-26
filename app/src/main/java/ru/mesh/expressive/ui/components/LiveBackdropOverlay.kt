package ru.mesh.expressive.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import ru.mesh.expressive.data.local.LiveBackdropStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Живые анимированные фоны VibeДневника (v5.9.0):
 * Аврора-волны, Звёздное небо, Мягкое боке, Кибер-сетка и Неон-дождь.
 * Лёгкий GPU-Canvas без аллокаций на кадр.
 */
@Composable
fun LiveBackdropOverlay(
    style: LiveBackdropStyle,
    modifier: Modifier = Modifier
) {
    if (style == LiveBackdropStyle.NONE) return

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val transition = rememberInfiniteTransition(label = "live_backdrop")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "live_backdrop_phase"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val rad = phase * 2.0 * PI

        when (style) {
            LiveBackdropStyle.AURORA_WAVES -> {
                for (band in 0..2) {
                    val path = Path()
                    val baseY = h * (0.18f + band * 0.22f)
                    val amp = h * (0.045f + band * 0.012f)
                    path.moveTo(0f, baseY)
                    var x = 0f
                    while (x <= w) {
                        val y = baseY + sin((x / w) * 2.0 * PI + rad + band * 1.4).toFloat() * amp
                        path.lineTo(x, y)
                        x += 24f
                    }
                    val color = when (band) {
                        0 -> primary.copy(alpha = 0.16f)
                        1 -> secondary.copy(alpha = 0.13f)
                        else -> tertiary.copy(alpha = 0.11f)
                    }
                    drawPath(path = path, color = color, style = Stroke(width = 42f - band * 8f))
                }
            }

            LiveBackdropStyle.STARFIELD -> {
                for (i in 0 until 42) {
                    val sx = ((i * 73 + 19) % 100) / 100f * w
                    val sy = (((i * 41 + 7) % 100) / 100f + phase * (0.08f + (i % 3) * 0.04f)) % 1f * h
                    val twinkle = (0.35f + 0.65f * ((sin(rad * 2.0 + i * 0.9).toFloat() + 1f) * 0.5f))
                    val r = 1.6f + (i % 3) * 1.1f
                    drawCircle(
                        color = primary.copy(alpha = 0.35f * twinkle),
                        radius = r * 2.2f,
                        center = Offset(sx, sy)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.55f * twinkle),
                        radius = r,
                        center = Offset(sx, sy)
                    )
                }
            }

            LiveBackdropStyle.SOFT_BOKEH -> {
                for (i in 0 until 9) {
                    val cx = w * (((i * 37 + 13) % 100) / 100f) + cos(rad + i).toFloat() * 32f
                    val cy = h * (((i * 29 + 11) % 100) / 100f) + sin(rad + i * 1.3).toFloat() * 38f
                    val radius = (70f + (i % 4) * 38f)
                    val c = when (i % 3) {
                        0 -> primary
                        1 -> secondary
                        else -> tertiary
                    }
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(c.copy(alpha = 0.14f), Color.Transparent),
                            center = Offset(cx, cy),
                            radius = radius
                        ),
                        radius = radius,
                        center = Offset(cx, cy)
                    )
                }
            }

            LiveBackdropStyle.CYBER_GRID -> {
                val horizon = h * 0.42f
                val stepY = 44f
                val scroll = (phase * stepY) % stepY
                var y = horizon + scroll
                while (y < h) {
                    val alpha = ((y - horizon) / (h - horizon)).coerceIn(0f, 1f) * 0.16f
                    drawLine(
                        color = primary.copy(alpha = alpha),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.4f
                    )
                    y += stepY
                }
                val vanishX = w * 0.5f
                for (i in -6..6) {
                    val bottomX = vanishX + i * (w * 0.16f)
                    drawLine(
                        color = secondary.copy(alpha = 0.12f),
                        start = Offset(vanishX, horizon),
                        end = Offset(bottomX, h),
                        strokeWidth = 1.2f
                    )
                }
            }

            LiveBackdropStyle.NEON_RAIN -> {
                for (i in 0 until 24) {
                    val x = ((i * 53 + 11) % 100) / 100f * w
                    val speed = 1f + (i % 3) * 0.45f
                    val y = ((phase * speed + (i * 0.17f)) % 1.2f) * h - h * 0.1f
                    val len = 36f + (i % 4) * 18f
                    drawLine(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, primary.copy(alpha = 0.24f)),
                            startY = y - len,
                            endY = y
                        ),
                        start = Offset(x, y - len),
                        end = Offset(x, y),
                        strokeWidth = 2.4f
                    )
                }
            }

            LiveBackdropStyle.NONE -> Unit
        }
    }
}

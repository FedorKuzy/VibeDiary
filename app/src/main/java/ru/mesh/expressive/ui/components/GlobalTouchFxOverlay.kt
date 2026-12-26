package ru.mesh.expressive.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import ru.mesh.expressive.data.local.EdgeGlowStyle
import ru.mesh.expressive.data.local.TapEffectStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class ActiveTapBurst(
    val x: Float,
    val y: Float,
    val startMs: Long,
    val seed: Int
)

private data class TrailDot(
    val x: Float,
    val y: Float,
    val timeMs: Long
)

/**
 * Глобальный неблокирующий слой интерактивных эффектов касания (v5.10.0):
 * - Перехватывает касания на проходе [PointerEventPass.Initial] НЕ потребляя события (клики и скролл работают на 100%).
 * - Рисует 8 эффектов под пальцем при каждом тапе по любой кнопке или экрану.
 * - Рисует световой шлейф кометы за пальцем (Finger Trail).
 * - Рисует живую OLED-рамку по периметру экрана (Edge Glow).
 */
@Composable
fun GlobalTouchFxWrapper(
    tapEffect: TapEffectStyle,
    fingerTrailEnabled: Boolean,
    edgeGlow: EdgeGlowStyle,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val bursts = remember { mutableStateListOf<ActiveTapBurst>() }
    val trail = remember { mutableStateListOf<TrailDot>() }
    var frameClockMs by remember { mutableLongStateOf(0L) }

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val anyPointerFx = tapEffect != TapEffectStyle.NONE || fingerTrailEnabled

    // Анимационный тикер работает ТОЛЬКО пока на экране есть живые вспышки или шлейф (0% CPU в покое!)
    val hasActiveFx = bursts.isNotEmpty() || trail.isNotEmpty()
    LaunchedEffect(hasActiveFx) {
        while (bursts.isNotEmpty() || trail.isNotEmpty()) {
            withFrameNanos {
                val now = System.currentTimeMillis()
                frameClockMs = now
                bursts.removeAll { now - it.startMs > 560L }
                trail.removeAll { now - it.timeMs > 320L }
            }
        }
    }

    val edgePhase = if (edgeGlow != EdgeGlowStyle.NONE) {
        val inf = rememberInfiniteTransition(label = "edge_glow")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "edge_glow_phase"
        ).value
    } else 0f

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (anyPointerFx) {
                    Modifier.pointerInput(tapEffect, fingerTrailEnabled) {
                        awaitPointerEventScope {
                            var seedCounter = 1
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val now = System.currentTimeMillis()
                                event.changes.forEach { change ->
                                    if (tapEffect != TapEffectStyle.NONE && change.changedToDownIgnoreConsumed()) {
                                        if (bursts.size >= 12) bursts.removeAt(0)
                                        bursts.add(
                                            ActiveTapBurst(
                                                x = change.position.x,
                                                y = change.position.y,
                                                startMs = now,
                                                seed = seedCounter++
                                            )
                                        )
                                        frameClockMs = now
                                    }
                                    if (fingerTrailEnabled && change.pressed) {
                                        val last = trail.lastOrNull()
                                        val dx = if (last != null) change.position.x - last.x else 999f
                                        val dy = if (last != null) change.position.y - last.y else 999f
                                        if (dx * dx + dy * dy > 36f) {
                                            if (trail.size >= 26) trail.removeAt(0)
                                            trail.add(TrailDot(change.position.x, change.position.y, now))
                                            frameClockMs = now
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        content()

        // Поверх всего контента — неблокирующий Canvas для эффектов касания, шлейфа и Edge Glow
        if (hasActiveFx || edgeGlow != EdgeGlowStyle.NONE) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val now = if (frameClockMs > 0L) frameClockMs else System.currentTimeMillis()

                // 1. OLED Edge Glow по периметру экрана
                if (edgeGlow != EdgeGlowStyle.NONE) {
                    val strokeW = 6f
                    val breath = 0.45f + 0.55f * ((sin(edgePhase * 2.0 * PI).toFloat() + 1f) * 0.5f)
                    when (edgeGlow) {
                        EdgeGlowStyle.NEON_BREATH -> {
                            drawRoundRect(
                                color = primary.copy(alpha = 0.42f * breath),
                                topLeft = Offset(strokeW / 2f, strokeW / 2f),
                                size = Size(size.width - strokeW, size.height - strokeW),
                                cornerRadius = CornerRadius(48f, 48f),
                                style = Stroke(width = strokeW)
                            )
                        }
                        EdgeGlowStyle.RAINBOW_FLOW -> {
                            val shift = edgePhase * size.height
                            drawRoundRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color(0x99A855F7),
                                        Color(0x9938BDF8),
                                        Color(0x9934D399),
                                        Color(0x99F472B6),
                                        Color(0x99A855F7)
                                    ),
                                    start = Offset(0f, shift - size.height * 0.5f),
                                    end = Offset(size.width, shift + size.height * 0.5f)
                                ),
                                topLeft = Offset(strokeW / 2f, strokeW / 2f),
                                size = Size(size.width - strokeW, size.height - strokeW),
                                cornerRadius = CornerRadius(48f, 48f),
                                style = Stroke(width = strokeW + 1f)
                            )
                        }
                        EdgeGlowStyle.CYBER_CORNERS -> {
                            val len = 64f
                            val pad = 12f
                            val c = primary.copy(alpha = 0.72f * breath)
                            // Top-left
                            drawLine(c, Offset(pad, pad), Offset(pad + len, pad), strokeWidth = 5f, cap = StrokeCap.Round)
                            drawLine(c, Offset(pad, pad), Offset(pad, pad + len), strokeWidth = 5f, cap = StrokeCap.Round)
                            // Top-right
                            drawLine(c, Offset(size.width - pad, pad), Offset(size.width - pad - len, pad), strokeWidth = 5f, cap = StrokeCap.Round)
                            drawLine(c, Offset(size.width - pad, pad), Offset(size.width - pad, pad + len), strokeWidth = 5f, cap = StrokeCap.Round)
                            // Bottom-left
                            drawLine(c, Offset(pad, size.height - pad), Offset(pad + len, size.height - pad), strokeWidth = 5f, cap = StrokeCap.Round)
                            drawLine(c, Offset(pad, size.height - pad), Offset(pad, size.height - pad - len), strokeWidth = 5f, cap = StrokeCap.Round)
                            // Bottom-right
                            drawLine(c, Offset(size.width - pad, size.height - pad), Offset(size.width - pad - len, size.height - pad), strokeWidth = 5f, cap = StrokeCap.Round)
                            drawLine(c, Offset(size.width - pad, size.height - pad), Offset(size.width - pad, size.height - pad - len), strokeWidth = 5f, cap = StrokeCap.Round)
                        }
                        EdgeGlowStyle.NONE -> Unit
                    }
                }

                // 2. Световой шлейф за пальцем (Finger Comet Trail)
                if (trail.size >= 2) {
                    for (i in 1 until trail.size) {
                        val a = trail[i - 1]
                        val b = trail[i]
                        val age = ((now - b.timeMs).toFloat() / 320f).coerceIn(0f, 1f)
                        val alpha = (1f - age) * 0.65f
                        drawLine(
                            color = primary.copy(alpha = alpha),
                            start = Offset(a.x, a.y),
                            end = Offset(b.x, b.y),
                            strokeWidth = (1f - age) * 14f + 2f,
                            cap = StrokeCap.Round
                        )
                    }
                }

                // 3. Эффекты нажатия под пальцем (8 стилей)
                bursts.forEach { b ->
                    val t = ((now - b.startMs).toFloat() / 520f).coerceIn(0f, 1f)
                    val ease = 1f - (1f - t) * (1f - t)
                    val alpha = (1f - t).coerceIn(0f, 1f)
                    val center = Offset(b.x, b.y)

                    when (tapEffect) {
                        TapEffectStyle.NEON_RIPPLE -> {
                            drawCircle(
                                color = primary.copy(alpha = 0.65f * alpha),
                                radius = 16f + ease * 96f,
                                center = center,
                                style = Stroke(width = 5f * alpha + 1f)
                            )
                            drawCircle(
                                color = secondary.copy(alpha = 0.45f * alpha),
                                radius = 8f + ease * 58f,
                                center = center,
                                style = Stroke(width = 3f * alpha + 1f)
                            )
                        }

                        TapEffectStyle.SPARK_BURST -> {
                            val count = 10
                            for (i in 0 until count) {
                                val angle = (i * 2.0 * PI / count) + (b.seed % 7) * 0.25
                                val dist = 12f + ease * (76f + (i % 3) * 18f)
                                val px = b.x + cos(angle).toFloat() * dist
                                val py = b.y + sin(angle).toFloat() * dist
                                val c = when (i % 3) {
                                    0 -> primary
                                    1 -> Color(0xFFFDE047)
                                    else -> secondary
                                }
                                drawCircle(
                                    color = c.copy(alpha = alpha),
                                    radius = (1f - t) * 7f + 2f,
                                    center = Offset(px, py)
                                )
                            }
                        }

                        TapEffectStyle.CONFETTI_POP -> {
                            val palette = listOf(Color(0xFFFF5252), Color(0xFFFFD740), Color(0xFF69F0AE), Color(0xFF40C4FF), Color(0xFFE040FB))
                            for (i in 0 until 12) {
                                val angle = (i * 2.0 * PI / 12) + b.seed * 0.3
                                val dist = 10f + ease * (88f + (i % 4) * 14f)
                                val px = b.x + cos(angle).toFloat() * dist
                                val py = b.y + sin(angle).toFloat() * dist + t * t * 42f
                                drawRect(
                                    color = palette[i % palette.size].copy(alpha = alpha),
                                    topLeft = Offset(px - 5f, py - 3f),
                                    size = Size(10f, 6f)
                                )
                            }
                        }

                        TapEffectStyle.CYBER_PIXELS -> {
                            for (i in 0 until 8) {
                                val angle = i * (PI / 4.0)
                                val dist = 14f + ease * 72f
                                val px = b.x + cos(angle).toFloat() * dist
                                val py = b.y + sin(angle).toFloat() * dist
                                val sz = (1f - t) * 12f + 4f
                                drawRect(
                                    color = (if (i % 2 == 0) Color(0xFF00F5FF) else Color(0xFFFF2E93)).copy(alpha = alpha),
                                    topLeft = Offset(px - sz / 2f, py - sz / 2f),
                                    size = Size(sz, sz)
                                )
                            }
                        }

                        TapEffectStyle.LIQUID_DROP -> {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color.Transparent, primary.copy(alpha = 0.35f * alpha), Color.Transparent),
                                    center = center,
                                    radius = (24f + ease * 110f).coerceAtLeast(1f)
                                ),
                                radius = 24f + ease * 110f,
                                center = center
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.55f * alpha),
                                radius = 10f + ease * 78f,
                                center = center,
                                style = Stroke(width = 3f * alpha + 0.8f)
                            )
                        }

                        TapEffectStyle.HEARTS_POP -> {
                            for (i in 0 until 6) {
                                val dx = ((i - 2.5f) * 24f) * ease
                                val dy = -(24f + ease * (72f + (i % 3) * 18f))
                                val r = (1f - t) * 9f + 4f
                                drawCircle(
                                    color = (if (i % 2 == 0) Color(0xFFFF4D8D) else tertiary).copy(alpha = alpha),
                                    radius = r,
                                    center = Offset(b.x + dx, b.y + dy)
                                )
                            }
                        }

                        TapEffectStyle.LIGHTNING_ARC -> {
                            for (i in 0 until 5) {
                                val angle = (i * 2.0 * PI / 5) + b.seed * 0.6
                                val midDist = 26f + ease * 34f
                                val endDist = 48f + ease * 58f
                                val midX = b.x + cos(angle + 0.25).toFloat() * midDist
                                val midY = b.y + sin(angle + 0.25).toFloat() * midDist
                                val endX = b.x + cos(angle - 0.1).toFloat() * endDist
                                val endY = b.y + sin(angle - 0.1).toFloat() * endDist
                                val path = Path().apply {
                                    moveTo(b.x, b.y)
                                    lineTo(midX, midY)
                                    lineTo(endX, endY)
                                }
                                drawPath(
                                    path = path,
                                    color = Color(0xFF38BDF8).copy(alpha = alpha),
                                    style = Stroke(width = 4f * alpha + 1f, cap = StrokeCap.Round)
                                )
                            }
                        }

                        TapEffectStyle.NONE -> Unit
                    }
                }
            }
        }
    }
}

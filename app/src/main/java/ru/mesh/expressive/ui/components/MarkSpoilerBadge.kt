package ru.mesh.expressive.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.local.MarkSpoilerAnimation
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Обёртка для спойлер-режима оценки (#1).
 * Поддерживает 5 разных анимаций раскрытия по нажатию:
 * - SCRATCH: мягкое стирание туманного слоя справа налево
 * - FLIP_3D: пружинный 3D-переворот карточки по оси Y
 * - CONFETTI: пружинный поп + вспышка искр для 4/5
 * - FROST: оттаивание ледяной поверхности с масштабом
 * - SLOT_ROLL: барабан цифр (2..5) с остановкой на реальной оценке
 */
@Composable
fun MarkSpoilerWrapper(
    hidden: Boolean,
    animation: MarkSpoilerAnimation,
    markValue: Int,
    badgeSize: Dp = 42.dp,
    onReveal: () -> Unit,
    content: @Composable () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var isAnimatingReveal by remember { mutableStateOf(false) }
    var locallyRevealed by remember(hidden) { mutableStateOf(!hidden) }
    val progress = remember { Animatable(if (hidden) 0f else 1f) }
    var slotDigit by remember { mutableIntStateOf(5) }

    LaunchedEffect(hidden) {
        if (!hidden && !isAnimatingReveal) {
            locallyRevealed = true
            progress.snapTo(1f)
        } else if (hidden && !isAnimatingReveal) {
            locallyRevealed = false
            progress.snapTo(0f)
        }
    }

    val shape = RoundedCornerShape(14.dp)
    if (locallyRevealed && !isAnimatingReveal) {
        content()
        return
    }

    val triggerReveal: () -> Unit = {
        if (!isAnimatingReveal) {
            isAnimatingReveal = true
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                when (animation) {
                    MarkSpoilerAnimation.FLIP_3D -> {
                        progress.animateTo(1f, animationSpec = spring(dampingRatio = 0.65f, stiffness = 320f))
                    }
                    MarkSpoilerAnimation.CONFETTI -> {
                        progress.animateTo(1f, animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing))
                    }
                    MarkSpoilerAnimation.SCRATCH -> {
                        progress.animateTo(1f, animationSpec = tween(durationMillis = 480, easing = LinearEasing))
                    }
                    MarkSpoilerAnimation.FROST -> {
                        progress.animateTo(1f, animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing))
                    }
                    MarkSpoilerAnimation.SLOT_ROLL -> {
                        val spins = listOf(2, 5, 3, 4, 2, 5, 4, 3, markValue.coerceIn(2, 5))
                        spins.forEachIndexed { idx, d ->
                            slotDigit = d
                            progress.snapTo((idx + 1).toFloat() / spins.size)
                            delay(42L + idx * 14L)
                        }
                    }
                }
                if (markValue == 5) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                locallyRevealed = true
                isAnimatingReveal = false
                onReveal()
            }
        }
    }

    val p = progress.value
    Box(
        modifier = Modifier
            .size(badgeSize)
            .clip(shape)
            .clickable(onClick = triggerReveal),
        contentAlignment = Alignment.Center
    ) {
        when (animation) {
            MarkSpoilerAnimation.FLIP_3D -> {
                val angle = p * 180f
                Box(
                    modifier = Modifier.graphicsLayer {
                        rotationY = if (angle <= 90f) angle else angle - 180f
                        cameraDistance = 12f * density
                    },
                    contentAlignment = Alignment.Center
                ) {
                    if (angle <= 90f) {
                        SpoilerCoverCard(symbol = "?", subtitleColor = MaterialTheme.colorScheme.primary)
                    } else {
                        content()
                    }
                }
            }

            MarkSpoilerAnimation.SCRATCH -> {
                content()
                if (p < 0.99f) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val coverWidth = size.width * (1f - p)
                        if (coverWidth > 0.5f) {
                            drawRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(Color(0xFF8E9AAF), Color(0xFF5D6A80), Color(0xFF7B889E))
                                ),
                                size = size.copy(width = coverWidth)
                            )
                        }
                    }
                    if (p < 0.35f) {
                        Text(
                            text = "?",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            modifier = Modifier.alpha((1f - p / 0.35f).coerceIn(0f, 1f))
                        )
                    }
                }
            }

            MarkSpoilerAnimation.FROST -> {
                Box(
                    modifier = Modifier.graphicsLayer {
                        val sc = 0.86f + 0.14f * p
                        scaleX = sc
                        scaleY = sc
                    }
                ) {
                    content()
                }
                if (p < 0.99f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha((1f - p).coerceIn(0f, 1f))
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        Color(0xFFD8EEFF).copy(alpha = 0.95f),
                                        Color(0xFF7FA9C9).copy(alpha = 0.92f)
                                    )
                                ),
                                shape = shape
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.7f), shape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("❄", fontSize = 15.sp)
                    }
                }
            }

            MarkSpoilerAnimation.CONFETTI -> {
                Box(
                    modifier = Modifier.graphicsLayer {
                        val pop = if (p < 0.5f) 0.7f + 0.45f * (p / 0.5f) else 1.15f - 0.15f * ((p - 0.5f) / 0.5f)
                        scaleX = if (isAnimatingReveal) pop else 1f
                        scaleY = if (isAnimatingReveal) pop else 1f
                    }
                ) {
                    if (isAnimatingReveal && p > 0.18f) {
                        content()
                    } else {
                        SpoilerCoverCard(symbol = "✦", subtitleColor = MaterialTheme.colorScheme.tertiary)
                    }
                }
                if (isAnimatingReveal && p > 0.12f) {
                    val palette = if (markValue >= 4) {
                        listOf(Color(0xFFFFD54F), Color(0xFF69F0AE), Color(0xFF40C4FF), Color(0xFFFF80AB))
                    } else {
                        listOf(Color(0xFFB0BEC5), Color(0xFF90CAF9))
                    }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val burst = ((p - 0.12f) / 0.88f).coerceIn(0f, 1f)
                        val count = if (markValue == 5) 12 else 7
                        for (i in 0 until count) {
                            val angle = (2.0 * PI * i / count) + 0.25
                            val r = size.minDimension * 0.58f * burst
                            val pt = Offset(cx + (cos(angle) * r).toFloat(), cy + (sin(angle) * r).toFloat())
                            drawCircle(
                                color = palette[i % palette.size].copy(alpha = (1f - burst).coerceIn(0f, 1f)),
                                radius = (3.5.dp.toPx() * (1f - burst * 0.55f)).coerceAtLeast(1f),
                                center = pt
                            )
                        }
                    }
                }
            }

            MarkSpoilerAnimation.SLOT_ROLL -> {
                if (!isAnimatingReveal) {
                    SpoilerCoverCard(symbol = "?", subtitleColor = MaterialTheme.colorScheme.secondary)
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primaryContainer, shape)
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), shape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = slotDigit.toString(),
                            fontWeight = FontWeight.Black,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpoilerCoverCard(
    symbol: String,
    subtitleColor: Color
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        subtitleColor.copy(alpha = 0.28f),
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                ),
                shape = shape
            )
            .border(1.dp, subtitleColor.copy(alpha = 0.5f), shape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = subtitleColor
        )
    }
}

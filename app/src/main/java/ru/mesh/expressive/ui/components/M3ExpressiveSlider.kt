package ru.mesh.expressive.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Material Design 3 Expressive Slider (https://m3.material.io/components/sliders/specs):
 * - Утолщённый сегментированный трек (24dp) с внешним скруглением pill и внутренним 2dp
 * - Разрыв (gap) 6dp с обеих сторон от вертикального ползунка (handle)
 * - Вертикальный handle 4dp (сжимается до 2dp при перетаскивании) с пружинной физикой
 * - Stop indicator 4dp на правом конце неактивного трека
 * - Всплывающий Value Indicator при перетаскивании
 */
@Composable
fun M3ExpressiveSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    valueLabel: (Float) -> String = { it.roundToInt().toString() },
    trackHeight: Dp = 24.dp,
    handleHeight: Dp = 38.dp
) {
    val haptics = rememberExpressiveHaptics()
    val motion = rememberExpressiveMotion()
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }

    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)
    val currentRange by rememberUpdatedState(valueRange)
    val currentSteps by rememberUpdatedState(steps)

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    // Плавная пружина ползунка при тапах и дискретных шагах, мгновенный отклик при непрерывном свайпе
    val animatedFraction = remember { Animatable(fraction) }
    LaunchedEffect(fraction, isDragging, steps, motion.springEnabled) {
        if (isDragging && steps <= 0) {
            animatedFraction.snapTo(fraction)
        } else if (abs(animatedFraction.value - fraction) > 0.0005f) {
            animatedFraction.animateTo(
                targetValue = fraction,
                animationSpec = motion.spatialFast()
            )
        } else {
            animatedFraction.snapTo(fraction)
        }
    }
    val visualFraction = animatedFraction.value.coerceIn(0f, 1f)

    val handleWidth by animateDpAsState(
        targetValue = if (isDragging) 2.dp else 4.dp,
        animationSpec = motion.spatialFast(),
        label = "slider_handle_width"
    )
    val handleHeightScale by animateFloatAsState(
        targetValue = if (isDragging) 1.06f else 1f,
        animationSpec = motion.spatialFast(),
        label = "slider_handle_height_scale"
    )

    val activeColor = MaterialTheme.colorScheme.primary
    val activeTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.65f)
    val inactiveColor = MaterialTheme.colorScheme.secondaryContainer
    val stopDotColor = MaterialTheme.colorScheme.primary
    val indicatorBg = MaterialTheme.colorScheme.inverseSurface
    val indicatorFg = MaterialTheme.colorScheme.inverseOnSurface
    val activePath = remember { Path() }
    val inactivePath = remember { Path() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(handleHeight + 4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val edgePadPx = with(density) { 8.dp.toPx() }
        val usableWidthPx = (widthPx - edgePadPx * 2f).coerceAtLeast(1f)
        val thumbCenterX = edgePadPx + visualFraction * usableWidthPx

        var wasAtEdge by remember { mutableStateOf(false) }
        var lastStepIndex by remember { mutableStateOf(-1) }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(handleHeight + 4.dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startX = down.position.x
                        val startY = down.position.y
                        val slop = viewConfiguration.touchSlop
                        var dragStarted = false

                        fun updateFromX(x: Float, isTap: Boolean = false) {
                            val rawF = ((x - edgePadPx) / usableWidthPx).coerceIn(0f, 1f)
                            val f = if (currentSteps > 0) {
                                val stepCount = currentSteps + 1
                                val idx = (rawF * stepCount).roundToInt()
                                if (isTap || (lastStepIndex != -1 && idx != lastStepIndex)) {
                                    haptics.sliderTick()
                                }
                                lastStepIndex = idx
                                idx / stepCount.toFloat()
                            } else {
                                rawF
                            }
                            val newVal = currentRange.start + f * (currentRange.endInclusive - currentRange.start)
                            val atEdge = f <= 0.001f || f >= 0.999f
                            if (currentSteps <= 0) {
                                if (isTap) {
                                    if (atEdge) haptics.tap() else haptics.sliderTick()
                                } else if (atEdge && !wasAtEdge) {
                                    haptics.tap()
                                }
                            }
                            wasAtEdge = atEdge
                            currentOnValueChange(newVal)
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (!dragStarted && !change.isConsumed) {
                                    wasAtEdge = false
                                    lastStepIndex = -1
                                    updateFromX(change.position.x, isTap = true)
                                    currentOnFinished?.invoke()
                                }
                                break
                            }
                            if (!dragStarted) {
                                if (change.isConsumed) break
                                val dx = kotlin.math.abs(change.position.x - startX)
                                val dy = kotlin.math.abs(change.position.y - startY)
                                if (dy > slop && dy > dx) {
                                    break
                                }
                                if (dx > slop) {
                                    dragStarted = true
                                    isDragging = true
                                    wasAtEdge = false
                                    lastStepIndex = -1
                                    haptics.gestureStart()
                                    change.consume()
                                    updateFromX(change.position.x)
                                }
                            } else {
                                change.consume()
                                updateFromX(change.position.x)
                            }
                        }

                        if (dragStarted) {
                            isDragging = false
                            currentOnFinished?.invoke()
                        }
                    }
                }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(handleHeight + 4.dp)
            ) {
                val trackH = trackHeight.toPx()
                val trackTop = (size.height - trackH) / 2f
                val trackBottom = trackTop + trackH
                val outerR = trackH / 2f
                val innerR = 2.dp.toPx()
                val gap = 6.dp.toPx()
                val hW = handleWidth.toPx()
                val hH = (handleHeight.toPx() * handleHeightScale).coerceAtMost(size.height)
                val hTop = (size.height - hH) / 2f

                val activeRight = (thumbCenterX - hW / 2f - gap).coerceAtLeast(0f)
                val inactiveLeft = (thumbCenterX + hW / 2f + gap).coerceAtMost(size.width)

                // Активный (левый) сегмент трека: внешнее скругление pill, внутреннее 2dp
                if (activeRight > innerR * 2f) {
                    val leftR = outerR.coerceAtMost(activeRight / 2f)
                    activePath.reset()
                    activePath.addRoundRect(
                        RoundRect(
                            rect = Rect(0f, trackTop, activeRight, trackBottom),
                            topLeft = CornerRadius(leftR, leftR),
                            bottomLeft = CornerRadius(leftR, leftR),
                            topRight = CornerRadius(innerR, innerR),
                            bottomRight = CornerRadius(innerR, innerR)
                        )
                    )
                    drawPath(activePath, color = activeColor)
                }

                // Неактивный (правый) сегмент трека: внутреннее скругление 2dp, внешнее pill
                val inactiveW = size.width - inactiveLeft
                if (inactiveW > innerR * 2f) {
                    val rightR = outerR.coerceAtMost(inactiveW / 2f)
                    inactivePath.reset()
                    inactivePath.addRoundRect(
                        RoundRect(
                            rect = Rect(inactiveLeft, trackTop, size.width, trackBottom),
                            topLeft = CornerRadius(innerR, innerR),
                            bottomLeft = CornerRadius(innerR, innerR),
                            topRight = CornerRadius(rightR, rightR),
                            bottomRight = CornerRadius(rightR, rightR)
                        )
                    )
                    drawPath(inactivePath, color = inactiveColor)
                }

                // Дискретные точки шагов или Stop indicator на правом конце неактивного трека
                val dotRadius = 2.dp.toPx()
                val dotClearance = 4.dp.toPx()
                if (steps > 0) {
                    val stepCount = steps + 1
                    for (i in 0..stepCount) {
                        val tickX = edgePadPx + (i / stepCount.toFloat()) * usableWidthPx
                        when {
                            tickX < activeRight - dotClearance && tickX > dotClearance -> {
                                drawCircle(
                                    color = activeTickColor,
                                    radius = dotRadius,
                                    center = Offset(tickX, size.height / 2f)
                                )
                            }
                            tickX > inactiveLeft + dotClearance && tickX < size.width - dotClearance -> {
                                drawCircle(
                                    color = stopDotColor,
                                    radius = dotRadius,
                                    center = Offset(tickX, size.height / 2f)
                                )
                            }
                        }
                    }
                } else if (visualFraction < 0.94f && inactiveW > 14.dp.toPx()) {
                    drawCircle(
                        color = stopDotColor,
                        radius = dotRadius,
                        center = Offset(size.width - 8.dp.toPx(), size.height / 2f)
                    )
                }

                // Вертикальный ползунок (handle)
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(thumbCenterX - hW / 2f, hTop),
                    size = Size(hW, hH),
                    cornerRadius = CornerRadius(hW / 2f, hW / 2f)
                )
            }

            // Всплывающий Value Indicator при перетаскивании
            AnimatedVisibility(
                visible = isDragging,
                enter = fadeIn(motion.effectsFast()) +
                    scaleIn(
                        initialScale = 0.6f,
                        transformOrigin = TransformOrigin(0.5f, 1f),
                        animationSpec = motion.spatialFast()
                    ),
                exit = fadeOut(motion.effectsFast()) +
                    scaleOut(
                        targetScale = 0.6f,
                        transformOrigin = TransformOrigin(0.5f, 1f),
                        animationSpec = motion.effectsFast()
                    ),
                modifier = Modifier.offset {
                    val badgeHalfPx = 20.dp.roundToPx()
                    val clampedX = (thumbCenterX.roundToInt() - badgeHalfPx)
                        .coerceIn(0, (widthPx.roundToInt() - badgeHalfPx * 2).coerceAtLeast(0))
                    IntOffset(x = clampedX, y = -34.dp.roundToPx())
                }
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(min = 40.dp)
                        .clip(CircleShape)
                        .background(indicatorBg)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = valueLabel(value),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = indicatorFg,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

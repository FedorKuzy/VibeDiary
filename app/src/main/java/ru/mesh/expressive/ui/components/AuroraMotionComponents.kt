package ru.mesh.expressive.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pure JVM helper computing staggered Aurora cascade delay in milliseconds.
 * Returns 0 ms immediately when spring physics are disabled.
 */
fun computeAuroraCascadeDelayMs(
    index: Int,
    maxStaggerIndex: Int = 8,
    springEnabled: Boolean = true,
): Long {
    if (!springEnabled) return 0L
    val clampedMax = maxStaggerIndex.coerceAtLeast(0)
    val clampedIndex = index.coerceIn(0, clampedMax)
    return clampedIndex * 35L
}

/**
 * Pure JVM helper parsing a formatted score string (e.g. "4.85", "4,72", "+0.18")
 * into a comparable numeric value for directional odometer roll detection.
 */
internal fun parseOdometerNumericValue(text: String): Double? {
    val normalized = text
        .trim()
        .replace(',', '.')
        .replace('−', '-')
        .filter { it.isDigit() || it == '.' || it == '-' }
    return normalized.toDoubleOrNull()
}

private class OdometerValueTracker(var lastNumeric: Double? = null)

/**
 * Aurora Odometer digit-rolling text component.
 *
 * Splits [text] into individual characters and animates each changing digit vertically
 * using [AnimatedContent] + [ExpressiveMotion.spatialFast] with tabular numerals (`tnum`).
 * Rolls upward when the numeric value increases and downward when it decreases.
 */
@Composable
fun OdometerNumberText(
    text: String,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    val motion = rememberExpressiveMotion()
    val tabularStyle = remember(style) {
        style.copy(fontFeatureSettings = "tnum")
    }
    val currentNumeric = remember(text) { parseOdometerNumericValue(text) }
    val tracker = remember { OdometerValueTracker(lastNumeric = currentNumeric) }

    val previousNumeric = tracker.lastNumeric
    val isIncreasingByValue: Boolean? = when {
        currentNumeric != null && previousNumeric != null && currentNumeric > previousNumeric -> true
        currentNumeric != null && previousNumeric != null && currentNumeric < previousNumeric -> false
        else -> null
    }

    SideEffect {
        tracker.lastNumeric = currentNumeric
    }

    if (text.isEmpty() || text.none { it.isDigit() }) {
        AnimatedContent(
            targetState = text,
            transitionSpec = {
                fadeIn(animationSpec = motion.effectsFast()) togetherWith
                    fadeOut(animationSpec = motion.effectsFast())
            },
            label = "odometerNonNumeric",
            modifier = modifier,
        ) { value ->
            Text(
                text = value,
                style = tabularStyle,
                color = color,
                maxLines = 1,
                softWrap = false,
            )
        }
        return
    }

    Row(
        modifier = modifier.clipToBounds(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        text.forEachIndexed { index, char ->
            key(index) {
                if (char.isDigit()) {
                    AnimatedContent(
                        targetState = char,
                        transitionSpec = {
                            val rollUp = isIncreasingByValue ?: (targetState >= initialState)
                            val direction = if (rollUp) 1 else -1
                            val enter = slideInVertically(
                                animationSpec = motion.spatialFast(),
                                initialOffsetY = { fullHeight -> direction * fullHeight },
                            ) + fadeIn(animationSpec = motion.effectsFast())
                            val exit = slideOutVertically(
                                animationSpec = motion.spatialFast(),
                                targetOffsetY = { fullHeight -> -direction * fullHeight },
                            ) + fadeOut(animationSpec = motion.effectsFast())
                            (enter togetherWith exit) using SizeTransform(clip = true)
                        },
                        label = "odometerDigit_$index",
                    ) { digitChar ->
                        Text(
                            text = digitChar.toString(),
                            style = tabularStyle,
                            color = color,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                } else {
                    Text(
                        text = char.toString(),
                        style = tabularStyle,
                        color = color,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * Aurora staggered cascade entrance modifier (`35ms * index`, capped at [maxStaggerIndex]).
 *
 * Smoothly slides upward from `18.dp` to `0.dp` and fades in from `0f` to `1f`
 * using Material 3 Expressive springs. Respects [LocalSpringPhysicsEnabled]:
 * when disabled, skips stagger delay and shows content immediately without bounce.
 */
@Composable
fun Modifier.auroraCascade(
    index: Int,
    maxStaggerIndex: Int = 8,
): Modifier {
    val springEnabled = LocalSpringPhysicsEnabled.current
    val motion = rememberExpressiveMotion()
    val density = LocalDensity.current
    val initialOffsetPx = remember(density) { with(density) { 18.dp.toPx() } }

    var hasAnimated by remember { mutableStateOf(!springEnabled) }
    val offsetY = remember {
        Animatable(if (springEnabled) initialOffsetPx else 0f)
    }
    val alpha = remember {
        Animatable(if (springEnabled) 0f else 1f)
    }

    LaunchedEffect(springEnabled) {
        if (!springEnabled) {
            hasAnimated = true
            offsetY.snapTo(0f)
            alpha.snapTo(1f)
            return@LaunchedEffect
        }
        if (hasAnimated) {
            offsetY.snapTo(0f)
            alpha.snapTo(1f)
            return@LaunchedEffect
        }
        val staggerDelayMs = if (index <= maxStaggerIndex) {
            computeAuroraCascadeDelayMs(
                index = index,
                maxStaggerIndex = maxStaggerIndex,
                springEnabled = true,
            )
        } else {
            0L
        }
        if (staggerDelayMs > 0L) {
            delay(staggerDelayMs)
        }
        hasAnimated = true
        launch {
            offsetY.animateTo(
                targetValue = 0f,
                animationSpec = motion.spatialDefault(),
            )
        }
        launch {
            alpha.animateTo(
                targetValue = 1f,
                animationSpec = motion.effectsDefault(),
            )
        }
    }

    return this.graphicsLayer {
        translationY = offsetY.value
        this.alpha = alpha.value
    }
}

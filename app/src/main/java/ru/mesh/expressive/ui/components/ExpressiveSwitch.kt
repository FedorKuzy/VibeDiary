package ru.mesh.expressive.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch

/**
 * Material Design 3 Expressive Switch:
 * - Track: 52x32dp, Thumb: 24x24dp (with Check / Close icon)
 * - Упругое растяжение/сжатие бегунка (stretch/squish) на базе [ExpressiveMotion.spatialFast]
 * - Физический тактильный отклик `TOGGLE_ON` / `TOGGLE_OFF` через [ExpressiveHaptics.toggle]
 */
@Composable
fun ExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val haptics = rememberExpressiveHaptics()
    val motion = rememberExpressiveMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (enabled && isPressed) 0.95f else 1f,
        animationSpec = motion.spatialFast(),
        label = "switchPressScale"
    )

    // Упругий stretch/squish бегунка при переключении и удержании
    val thumbStretchX = remember { Animatable(1f) }
    val thumbStretchY = remember { Animatable(1f) }
    var prevChecked by remember { mutableStateOf(checked) }

    LaunchedEffect(checked, motion.springEnabled) {
        if (prevChecked != checked) {
            prevChecked = checked
            if (motion.springEnabled) {
                launch {
                    thumbStretchX.snapTo(1.18f)
                    thumbStretchX.animateTo(1f, animationSpec = motion.spatialFast())
                }
                launch {
                    thumbStretchY.snapTo(0.86f)
                    thumbStretchY.animateTo(1f, animationSpec = motion.spatialFast())
                }
            } else {
                thumbStretchX.snapTo(1f)
                thumbStretchY.snapTo(1f)
            }
        }
    }

    val pressThumbScaleX by animateFloatAsState(
        targetValue = if (enabled && isPressed) 1.12f else 1f,
        animationSpec = motion.spatialFast(),
        label = "switchThumbPressX"
    )
    val pressThumbScaleY by animateFloatAsState(
        targetValue = if (enabled && isPressed) 0.92f else 1f,
        animationSpec = motion.spatialFast(),
        label = "switchThumbPressY"
    )

    Switch(
        checked = checked,
        onCheckedChange = if (onCheckedChange != null) {
            { next ->
                haptics.toggle(next)
                onCheckedChange(next)
            }
        } else null,
        modifier = modifier.graphicsLayer {
            scaleX = pressScale
            scaleY = pressScale
        },
        enabled = enabled,
        interactionSource = interactionSource,
        thumbContent = {
            AnimatedContent(
                targetState = checked,
                transitionSpec = {
                    (fadeIn(animationSpec = motion.effectsFast()) +
                        scaleIn(initialScale = 0.55f, animationSpec = motion.spatialFast())) togetherWith
                        (fadeOut(animationSpec = motion.effectsFast()) +
                            scaleOut(targetScale = 0.55f, animationSpec = motion.effectsFast()))
                },
                label = "switchThumbIcon"
            ) { isChecked ->
                Icon(
                    imageVector = if (isChecked) Icons.Rounded.Check else Icons.Rounded.Close,
                    contentDescription = null,
                    modifier = Modifier
                        .size(SwitchDefaults.IconSize)
                        .graphicsLayer {
                            scaleX = thumbStretchX.value * pressThumbScaleX
                            scaleY = thumbStretchY.value * pressThumbScaleY
                        }
                )
            }
        }
    )
}

package ru.mesh.expressive.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Единая система пружинного движения Material 3 Expressive:
 * - **Spatial** (пространственные пружины с лёгким упругим перелётом для геометрии, масштаба и смещения)
 * - **Effects** (критически демпфированные пружины, damping = 1.0f, без отскока — для цвета, прозрачности и теней)
 *
 * При выключенной настройке [LocalSpringPhysicsEnabled] плавно переключается на без-отскоковые кривые.
 */
object ExpressiveMotion {

    const val SPATIAL_FAST_DAMPING = 0.72f
    const val SPATIAL_FAST_STIFFNESS = 750f

    const val SPATIAL_DEFAULT_DAMPING = 0.78f
    const val SPATIAL_DEFAULT_STIFFNESS = 420f

    const val SPATIAL_SLOW_DAMPING = 0.82f
    const val SPATIAL_SLOW_STIFFNESS = 240f

    const val EFFECTS_FAST_DAMPING = 1.0f
    const val EFFECTS_FAST_STIFFNESS = 1200f

    const val EFFECTS_DEFAULT_DAMPING = 1.0f
    const val EFFECTS_DEFAULT_STIFFNESS = 600f

    /**
     * Быстрая пространственная пружина (чипы, иконки, press-морфинг, пилюли дока, ползунки).
     */
    fun <T> spatialFast(
        springEnabled: Boolean = true,
        visibilityThreshold: T? = null
    ): FiniteAnimationSpec<T> = if (springEnabled) {
        val p = ru.mesh.expressive.data.local.UiMotionStyleStore.currentPersonality()
        spring(
            dampingRatio = p.fastDamping,
            stiffness = p.fastStiffness,
            visibilityThreshold = visibilityThreshold
        )
    } else {
        tween(durationMillis = 120, easing = FastOutSlowInEasing)
    }

    /**
     * Базовая пространственная пружина (карточки, шиты, переключения вкладок, раскрытия).
     */
    fun <T> spatialDefault(
        springEnabled: Boolean = true,
        visibilityThreshold: T? = null
    ): FiniteAnimationSpec<T> = if (springEnabled) {
        val p = ru.mesh.expressive.data.local.UiMotionStyleStore.currentPersonality()
        spring(
            dampingRatio = p.defaultDamping,
            stiffness = p.defaultStiffness,
            visibilityThreshold = visibilityThreshold
        )
    } else {
        tween(durationMillis = 180, easing = FastOutSlowInEasing)
    }

    /**
     * Плавная пространственная пружина (крупные переходы экранов, hero-появления).
     */
    fun <T> spatialSlow(
        springEnabled: Boolean = true,
        visibilityThreshold: T? = null
    ): FiniteAnimationSpec<T> = if (springEnabled) {
        val p = ru.mesh.expressive.data.local.UiMotionStyleStore.currentPersonality()
        spring(
            dampingRatio = p.slowDamping,
            stiffness = p.slowStiffness,
            visibilityThreshold = visibilityThreshold
        )
    } else {
        tween(durationMillis = 240, easing = FastOutSlowInEasing)
    }

    /**
     * Быстрая пружина эффектов без отскока (альфа, резкие смены цвета и elevation).
     */
    fun <T> effectsFast(
        springEnabled: Boolean = true,
        visibilityThreshold: T? = null
    ): FiniteAnimationSpec<T> = if (springEnabled) {
        spring(
            dampingRatio = EFFECTS_FAST_DAMPING,
            stiffness = EFFECTS_FAST_STIFFNESS,
            visibilityThreshold = visibilityThreshold
        )
    } else {
        tween(durationMillis = 90, easing = FastOutSlowInEasing)
    }

    /**
     * Стандартная пружина эффектов без отскока (переходы фона и цвета контента).
     */
    fun <T> effectsDefault(
        springEnabled: Boolean = true,
        visibilityThreshold: T? = null
    ): FiniteAnimationSpec<T> = if (springEnabled) {
        spring(
            dampingRatio = EFFECTS_DEFAULT_DAMPING,
            stiffness = EFFECTS_DEFAULT_STIFFNESS,
            visibilityThreshold = visibilityThreshold
        )
    } else {
        tween(durationMillis = 150, easing = FastOutSlowInEasing)
    }
}

/**
 * Контекстный доступ к пружинам [ExpressiveMotion], автоматически учитывающий [LocalSpringPhysicsEnabled].
 * Удобен для использования как в `@Composable`, так и внутри `transitionSpec`, `LaunchedEffect` и `pointerInput`.
 */
@Immutable
class ExpressiveMotionController(val springEnabled: Boolean) {
    fun <T> spatialFast(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        ExpressiveMotion.spatialFast(springEnabled = springEnabled, visibilityThreshold = visibilityThreshold)

    fun <T> spatialDefault(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        ExpressiveMotion.spatialDefault(springEnabled = springEnabled, visibilityThreshold = visibilityThreshold)

    fun <T> spatialSlow(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        ExpressiveMotion.spatialSlow(springEnabled = springEnabled, visibilityThreshold = visibilityThreshold)

    fun <T> effectsFast(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        ExpressiveMotion.effectsFast(springEnabled = springEnabled, visibilityThreshold = visibilityThreshold)

    fun <T> effectsDefault(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        ExpressiveMotion.effectsDefault(springEnabled = springEnabled, visibilityThreshold = visibilityThreshold)
}

/**
 * Запоминает [ExpressiveMotionController] с учётом текущего значения [LocalSpringPhysicsEnabled].
 */
@Composable
fun rememberExpressiveMotion(): ExpressiveMotionController {
    val springEnabled = LocalSpringPhysicsEnabled.current
    return remember(springEnabled) { ExpressiveMotionController(springEnabled) }
}

/**
 * Универсальный модификатор тактильного пружинного нажатия Material 3 Expressive.
 *
 * - Плавно сжимает элемент до [pressedScale] (по умолчанию `0.96f`) через `ExpressiveMotion.spatialFast()`.
 * - При передаче [interactionSource] не перехватывает жесты (идеально совместим со скроллом и `clickable`).
 * - Опционально подаёт тактильный клик [ExpressiveHaptics] на нажатие и/или отпускание.
 */
fun Modifier.expressivePressMotion(
    interactionSource: InteractionSource? = null,
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    hapticOnPress: Boolean = false,
    hapticOnRelease: Boolean = false
): Modifier = composed {
    val motion = rememberExpressiveMotion()
    val haptics = rememberExpressiveHaptics()
    var isPressed by remember { mutableStateOf(false) }

    if (interactionSource != null) {
        LaunchedEffect(interactionSource, enabled, hapticOnPress, hapticOnRelease) {
            if (!enabled) {
                isPressed = false
                return@LaunchedEffect
            }
            val activePresses = mutableListOf<PressInteraction.Press>()
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        activePresses.add(interaction)
                        if (activePresses.size == 1) {
                            isPressed = true
                            if (hapticOnPress) haptics.tap()
                        }
                    }
                    is PressInteraction.Release -> {
                        activePresses.remove(interaction.press)
                        if (activePresses.isEmpty()) {
                            isPressed = false
                            if (hapticOnRelease) haptics.tap()
                        }
                    }
                    is PressInteraction.Cancel -> {
                        activePresses.remove(interaction.press)
                        if (activePresses.isEmpty()) {
                            isPressed = false
                        }
                    }
                }
            }
        }
    }

    val targetScale = if (enabled && isPressed) pressedScale.coerceIn(0.88f, 1f) else 1f
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = motion.spatialFast(),
        label = "expressivePressScale"
    )

    val pointerModifier = if (interactionSource == null && enabled) {
        Modifier.pointerInput(hapticOnPress, hapticOnRelease) {
            while (true) {
                awaitPointerEventScope {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    if (hapticOnPress) haptics.tap()
                    val up = waitForUpOrCancellation()
                    isPressed = false
                    if (up != null && hapticOnRelease) haptics.tap()
                }
            }
        }
    } else {
        Modifier
    }

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(pointerModifier)
}

package ru.mesh.expressive.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView

/**
 * Единый тактильный словарь Material 3 Expressive для VibeДневника.
 *
 * Использует нативные константы Android [HapticFeedbackConstants] (API 30+ / 34+),
 * которые напрямую задействуют линейный X-axis вибромотор (Samsung S25 Ultra и др. флагманы),
 * с аккуратными откатами для Android 8–13 (API 26–33) и строгим учётом [LocalHapticFeedbackEnabled].
 */
object ExpressiveHaptics {

    /**
     * Чёткий микро-клик для кнопок, чипов, плашек оценок и карточек.
     */
    fun tap(view: View, enabled: Boolean = true) {
        perform(view, enabled, HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /**
     * Лёгкий сегментный щелчок при переключении вкладок дока и сегментных переключателей.
     */
    fun tabSwitch(view: View, enabled: Boolean = true) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        perform(view, enabled, constant)
    }

    /**
     * Различимый физический щелчок тумблера при включении и выключении.
     */
    fun toggle(view: View, checked: Boolean, enabled: Boolean = true) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (checked) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            if (checked) HapticFeedbackConstants.CONTEXT_CLICK else HapticFeedbackConstants.CLOCK_TICK
        }
        perform(view, enabled, constant)
    }

    /**
     * Сверхлёгкий частый тик для делений слайдера и быстрого скраббинга.
     */
    fun sliderTick(view: View, enabled: Boolean = true) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        perform(view, enabled, constant)
    }

    /**
     * Насыщенный импульс подтверждения для завершённых действий, сохранений и отметок.
     */
    fun confirm(view: View, enabled: Boolean = true) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        perform(view, enabled, constant)
    }

    /**
     * Чёткий двойной отклик отказа при ошибке или заблокированном действии.
     */
    fun reject(view: View, enabled: Boolean = true) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        perform(view, enabled, constant)
    }

    /**
     * Отклик долгого нажатия (контекстные меню, капельки-подсказки).
     */
    fun longPress(view: View, enabled: Boolean = true) {
        perform(view, enabled, HapticFeedbackConstants.LONG_PRESS)
    }

    /**
     * Мягкий импульс начала жеста (перетаскивание дока, скраббинг).
     */
    fun gestureStart(view: View, enabled: Boolean = true) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.GESTURE_START
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        perform(view, enabled, constant)
    }

    /**
     * Уникальный тактильный отклик под каждую оценку (v5.8.0):
     * 5 = радостный CONFIRM, 4 = чёткий SEGMENT_TICK, 3 = CONTEXT_CLICK, 2 = тяжёлый REJECT.
     */
    fun gradeImpact(view: View, grade: Int, enabled: Boolean = true) {
        when {
            grade >= 5 -> confirm(view, enabled)
            grade == 4 -> tabSwitch(view, enabled)
            grade == 3 -> tap(view, enabled)
            grade in 1..2 -> reject(view, enabled)
            else -> tap(view, enabled)
        }
    }

    private fun perform(view: View, enabled: Boolean, feedbackConstant: Int) {
        if (!enabled || view.isInEditMode) return
        runCatching {
            view.performHapticFeedback(feedbackConstant)
        }
    }
}

/**
 * Контроллер тактильной отдачи, привязанный к текущему [View] и настройке [LocalHapticFeedbackEnabled].
 * Безопасен для вызова из `pointerInput`, `LaunchedEffect` и колбэков клика — всегда читает актуальное состояние.
 */
@Stable
class ExpressiveHapticsController(
    private val view: View,
    private val enabledState: State<Boolean>
) {
    val isEnabled: Boolean
        get() = enabledState.value

    fun tap() = ExpressiveHaptics.tap(view, enabledState.value)

    fun tabSwitch() = ExpressiveHaptics.tabSwitch(view, enabledState.value)

    fun toggle(checked: Boolean) = ExpressiveHaptics.toggle(view, checked, enabledState.value)

    fun sliderTick() = ExpressiveHaptics.sliderTick(view, enabledState.value)

    fun confirm() = ExpressiveHaptics.confirm(view, enabledState.value)

    fun reject() = ExpressiveHaptics.reject(view, enabledState.value)

    fun longPress() = ExpressiveHaptics.longPress(view, enabledState.value)

    fun gestureStart() = ExpressiveHaptics.gestureStart(view, enabledState.value)
}

/**
 * Создаёт и запоминает [ExpressiveHapticsController], автоматически уважающий [LocalHapticFeedbackEnabled].
 */
@Composable
fun rememberExpressiveHaptics(): ExpressiveHapticsController {
    val view = LocalView.current
    val enabledState = rememberUpdatedState(LocalHapticFeedbackEnabled.current)
    return remember(view) {
        ExpressiveHapticsController(view = view, enabledState = enabledState)
    }
}

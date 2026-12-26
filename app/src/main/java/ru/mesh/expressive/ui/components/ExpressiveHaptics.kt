package ru.mesh.expressive.ui.components

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView

/**
 * Единый тактильный словарь Material 3 Expressive для VibeДневника (v5.10.0).
 *
 * Использует прямой [VibratorManager] / [VibrationEffect] (Android 8–17, с [VibrationAttributes.USAGE_TOUCH])
 * для чёткого физического отклика на флагманских линейных X-axis вибромоторах (Samsung Galaxy S25 Ultra и др.),
 * даже если в системных настройках отключены «Тактильные ощущения касания», с фоллбэком на [View.performHapticFeedback].
 */
object ExpressiveHaptics {

    fun tap(view: View, enabled: Boolean = true) {
        if (!vibrateOneShot(view.context, enabled, durationMs = 12L, amplitude = 145)) {
            performViewFallback(view, enabled, HapticFeedbackConstants.CONTEXT_CLICK)
        }
    }

    fun tabSwitch(view: View, enabled: Boolean = true) {
        if (!vibrateOneShot(view.context, enabled, durationMs = 10L, amplitude = 120)) {
            val c = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                HapticFeedbackConstants.SEGMENT_TICK
            } else {
                HapticFeedbackConstants.CLOCK_TICK
            }
            performViewFallback(view, enabled, c)
        }
    }

    fun toggle(view: View, checked: Boolean, enabled: Boolean = true) {
        val ok = if (checked) {
            vibrateWaveform(view.context, enabled, longArrayOf(0L, 12L, 34L, 16L), intArrayOf(0, 130, 0, 210))
        } else {
            vibrateOneShot(view.context, enabled, durationMs = 12L, amplitude = 105)
        }
        if (!ok) {
            val c = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                if (checked) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
            } else {
                HapticFeedbackConstants.CONTEXT_CLICK
            }
            performViewFallback(view, enabled, c)
        }
    }

    fun sliderTick(view: View, enabled: Boolean = true) {
        if (!vibrateOneShot(view.context, enabled, durationMs = 7L, amplitude = 85)) {
            val c = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
            } else {
                HapticFeedbackConstants.CLOCK_TICK
            }
            performViewFallback(view, enabled, c)
        }
    }

    fun confirm(view: View, enabled: Boolean = true) {
        if (!vibrateWaveform(view.context, enabled, longArrayOf(0L, 16L, 46L, 26L), intArrayOf(0, 175, 0, 255))) {
            val c = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.CONTEXT_CLICK
            }
            performViewFallback(view, enabled, c)
        }
    }

    fun reject(view: View, enabled: Boolean = true) {
        if (!vibrateWaveform(view.context, enabled, longArrayOf(0L, 38L, 48L, 54L), intArrayOf(0, 230, 0, 255))) {
            val c = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.REJECT
            } else {
                HapticFeedbackConstants.LONG_PRESS
            }
            performViewFallback(view, enabled, c)
        }
    }

    fun longPress(view: View, enabled: Boolean = true) {
        if (!vibrateOneShot(view.context, enabled, durationMs = 26L, amplitude = 200)) {
            performViewFallback(view, enabled, HapticFeedbackConstants.LONG_PRESS)
        }
    }

    fun gestureStart(view: View, enabled: Boolean = true) {
        if (!vibrateOneShot(view.context, enabled, durationMs = 10L, amplitude = 110)) {
            val c = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.GESTURE_START
            } else {
                HapticFeedbackConstants.CLOCK_TICK
            }
            performViewFallback(view, enabled, c)
        }
    }

    /**
     * Уникальный тактильный отклик под каждую оценку (v5.10.0):
     * 5 = праздничный тройной импульс, 4 = чёткий щелчок, 3 = спокойный тап, 2 = тяжёлый двойной стук.
     */
    fun gradeImpact(view: View, grade: Int, enabled: Boolean = true) {
        val ctx = view.context
        val ok = when {
            grade >= 5 -> vibrateWaveform(ctx, enabled, longArrayOf(0L, 14L, 40L, 18L, 40L, 30L), intArrayOf(0, 155, 0, 215, 0, 255))
            grade == 4 -> vibrateOneShot(ctx, enabled, durationMs = 18L, amplitude = 185)
            grade == 3 -> vibrateOneShot(ctx, enabled, durationMs = 24L, amplitude = 115)
            grade in 1..2 -> vibrateWaveform(ctx, enabled, longArrayOf(0L, 42L, 52L, 58L), intArrayOf(0, 235, 0, 255))
            else -> vibrateOneShot(ctx, enabled, durationMs = 12L, amplitude = 140)
        }
        if (!ok) {
            when {
                grade >= 5 -> performViewFallback(view, enabled, HapticFeedbackConstants.CONTEXT_CLICK)
                grade in 1..2 -> performViewFallback(view, enabled, HapticFeedbackConstants.LONG_PRESS)
                else -> performViewFallback(view, enabled, HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }

    private fun resolveVibrator(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private fun vibrateOneShot(context: Context, enabled: Boolean, durationMs: Long, amplitude: Int): Boolean {
        if (!enabled) return true
        val vib = resolveVibrator(context) ?: return false
        if (!vib.hasVibrator()) return false
        return runCatching {
            val amp = if (vib.hasAmplitudeControl()) amplitude.coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE
            val effect = VibrationEffect.createOneShot(durationMs.coerceAtLeast(1L), amp)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_TOUCH)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                vib.vibrate(effect)
            }
            true
        }.getOrDefault(false)
    }

    private fun vibrateWaveform(context: Context, enabled: Boolean, timings: LongArray, amplitudes: IntArray): Boolean {
        if (!enabled) return true
        val vib = resolveVibrator(context) ?: return false
        if (!vib.hasVibrator()) return false
        return runCatching {
            val effect = if (vib.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(timings, amplitudes, -1)
            } else {
                VibrationEffect.createWaveform(timings, -1)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_TOUCH)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                vib.vibrate(effect)
            }
            true
        }.getOrDefault(false)
    }

    private fun performViewFallback(view: View, enabled: Boolean, feedbackConstant: Int) {
        if (!enabled || view.isInEditMode) return
        runCatching {
            @Suppress("DEPRECATION")
            view.performHapticFeedback(
                feedbackConstant,
                HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING or HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
            )
        }
    }
}

@Stable
class ExpressiveHapticsController(
    private val view: View,
    private val enabledState: State<Boolean>
) {
    val isEnabled: Boolean get() = enabledState.value

    fun tap() = ExpressiveHaptics.tap(view, isEnabled)
    fun tabSwitch() = ExpressiveHaptics.tabSwitch(view, isEnabled)
    fun toggle(checked: Boolean) = ExpressiveHaptics.toggle(view, checked, isEnabled)
    fun sliderTick() = ExpressiveHaptics.sliderTick(view, isEnabled)
    fun confirm() = ExpressiveHaptics.confirm(view, isEnabled)
    fun reject() = ExpressiveHaptics.reject(view, isEnabled)
    fun longPress() = ExpressiveHaptics.longPress(view, isEnabled)
    fun gestureStart() = ExpressiveHaptics.gestureStart(view, isEnabled)
    fun gradeImpact(grade: Int) = ExpressiveHaptics.gradeImpact(view, grade, isEnabled)
}

@Composable
fun rememberExpressiveHaptics(): ExpressiveHapticsController {
    val view = LocalView.current
    val enabledState = rememberUpdatedState(LocalHapticFeedbackEnabled.current)
    return remember(view) {
        ExpressiveHapticsController(view, enabledState)
    }
}

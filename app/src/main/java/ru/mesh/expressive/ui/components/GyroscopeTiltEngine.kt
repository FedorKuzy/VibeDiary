package ru.mesh.expressive.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs

@Immutable
data class GyroTiltState(
    val pitchNorm: Float = 0f, // -1f..+1f (наклон вверх/вниз)
    val rollNorm: Float = 0f   // -1f..+1f (наклон влево/вправо)
)

/**
 * Чистая JVM-математика гироскоп-параллакса и 3D-блика.
 */
object GyroTiltMath {
    fun lowPass(previous: Float, target: Float, alpha: Float = 0.14f): Float {
        val a = alpha.coerceIn(0.02f, 0.8f)
        return previous + a * (target - previous)
    }

    fun normalizeTiltDegrees(degrees: Float, maxRangeDeg: Float = 32f): Float {
        if (maxRangeDeg <= 0.1f) return 0f
        return (degrees / maxRangeDeg).coerceIn(-1f, 1f)
    }

    fun computeRotationDegrees(norm: Float, intensity: Float, maxDeg: Float = 8.5f): Float {
        return (norm.coerceIn(-1f, 1f) * maxDeg * intensity.coerceIn(0f, 1.5f))
            .coerceIn(-14f, 14f)
    }

    fun computeSheenProgress(rollNorm: Float, pitchNorm: Float): Float {
        return (0.5f + rollNorm * 0.42f + pitchNorm * 0.22f).coerceIn(0f, 1f)
    }
}

/**
 * Подписка на реальный датчик ориентации/гироскопа Android (TYPE_GAME_ROTATION_VECTOR -> fallback ACCELEROMETER).
 * Автоматически отписывается при уходе с экрана, нулевое потребление в фоне.
 */
@Composable
fun rememberGyroscopeTilt(enabled: Boolean = true): State<GyroTiltState> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(GyroTiltState()) }

    DisposableEffect(context, enabled) {
        if (!enabled) {
            state.value = GyroTiltState()
            return@DisposableEffect onDispose {}
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (sm == null || sensor == null) {
            return@DisposableEffect onDispose {}
        }

        val rotMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var basePitchDeg: Float? = null
        var smoothPitch = 0f
        var smoothRoll = 0f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val (rawPitchDeg, rawRollDeg) = if (
                    event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR ||
                    event.sensor.type == Sensor.TYPE_ROTATION_VECTOR
                ) {
                    SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                    SensorManager.getOrientation(rotMatrix, orientation)
                    val p = Math.toDegrees(orientation[1].toDouble()).toFloat()
                    val r = Math.toDegrees(orientation[2].toDouble()).toFloat()
                    p to r
                } else {
                    // Fallback: accelerometer gravity tilt
                    val ax = event.values.getOrElse(0) { 0f }
                    val ay = event.values.getOrElse(1) { 0f }
                    (ay * 4.5f) to (-ax * 4.5f)
                }

                if (basePitchDeg == null) {
                    basePitchDeg = rawPitchDeg
                }
                val relPitch = rawPitchDeg - (basePitchDeg ?: 0f)
                val targetPitch = GyroTiltMath.normalizeTiltDegrees(relPitch)
                val targetRoll = GyroTiltMath.normalizeTiltDegrees(rawRollDeg)

                smoothPitch = GyroTiltMath.lowPass(smoothPitch, targetPitch)
                smoothRoll = GyroTiltMath.lowPass(smoothRoll, targetRoll)

                val cur = state.value
                if (abs(cur.pitchNorm - smoothPitch) > 0.008f || abs(cur.rollNorm - smoothRoll) > 0.008f) {
                    state.value = GyroTiltState(pitchNorm = smoothPitch, rollNorm = smoothRoll)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        runCatching {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose {
            runCatching { sm.unregisterListener(listener) }
        }
    }
    return state
}

/**
 * 3D-наклон карточки в реальном времени по гироскопу + опциональный голографический блик.
 */
fun Modifier.gyroParallax3D(
    tilt: GyroTiltState,
    enabled: Boolean = true,
    intensity: Float = 0.75f,
    withHoloSheen: Boolean = true
): Modifier = composed {
    if (!enabled) return@composed this
    val rotX = GyroTiltMath.computeRotationDegrees(tilt.pitchNorm, intensity, maxDeg = 7.5f)
    val rotY = GyroTiltMath.computeRotationDegrees(tilt.rollNorm, intensity, maxDeg = 7.5f)
    val sheenP = GyroTiltMath.computeSheenProgress(tilt.rollNorm, tilt.pitchNorm)

    this
        .graphicsLayer {
            rotationX = rotX
            rotationY = rotY
            cameraDistance = 14f * density
        }
        .then(
            if (withHoloSheen) {
                Modifier.drawWithContent {
                    drawContent()
                    val cx = size.width * sheenP
                    val cy = size.height * (1f - sheenP)
                    val span = (size.width + size.height) * 0.45f
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0x28A78BFA),
                                Color(0x38FFFFFF),
                                Color(0x2838BDF8),
                                Color.Transparent
                            ),
                            start = Offset(cx - span, cy - span * 0.5f),
                            end = Offset(cx + span, cy + span * 0.5f)
                        ),
                        blendMode = BlendMode.Plus
                    )
                }
            } else {
                Modifier
            }
        )
}

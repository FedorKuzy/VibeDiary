package ru.mesh.expressive.feature.schoolmap

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Точка калибровки барометра («я сейчас на таком-то этаже при таком-то давлении»).
 */
data class BarometerCalibration(
    @SerializedName("refPressureHpa")
    val refPressureHpa: Float,
    @SerializedName("refFloor")
    val refFloor: Int,
    @SerializedName("calibratedAtMs")
    val calibratedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Живое состояние барометрического датчика этажа.
 */
data class BarometerState(
    val hasBarometer: Boolean = false,
    val isListening: Boolean = false,
    val rawHpa: Float? = null,
    val smoothedHpa: Float? = null,
    val estimatedFloor: Int? = null,
    val altitudeDeltaMeters: Float = 0f,
    val calibration: BarometerCalibration? = null,
)

/**
 * Чистая барометрическая формула разницы высот (в метрах):
 * Δh = 44330.0 * (1.0 - (currentHpa / refHpa)^(1 / 5.255)).
 * При подъёме вверх давление падает (currentHpa < refHpa) -> Δh > 0.
 */
fun computeBarometricAltitudeDeltaMeters(
    currentHpa: Float,
    refHpa: Float,
): Float {
    if (!currentHpa.isFinite() || !refHpa.isFinite() || currentHpa <= 0f || refHpa <= 0f) {
        return 0f
    }
    val ratio = currentHpa.toDouble() / refHpa.toDouble()
    val deltaH = 44330.0 * (1.0 - ratio.pow(1.0 / 5.255))
    return if (deltaH.isFinite()) deltaH.toFloat() else 0f
}

/**
 * Чистая JVM-тестируемая формула оценки текущего этажа по атмосферному давлению.
 */
fun estimateFloorFromPressure(
    currentHpa: Float,
    refHpa: Float,
    refFloor: Int,
    floorHeightMeters: Float,
    availableFloors: List<Int>,
): Int {
    val safeFloors = availableFloors.distinct().sorted()
    fun clampToAvailable(candidate: Int): Int {
        if (safeFloors.isEmpty()) return candidate
        return safeFloors.minByOrNull { abs(it - candidate) } ?: candidate
    }

    if (!currentHpa.isFinite() || !refHpa.isFinite() || currentHpa <= 0f || refHpa <= 0f) {
        return clampToAvailable(refFloor)
    }
    val safeFloorHeight = floorHeightMeters.takeIf { it.isFinite() && it > 0.5f } ?: 3.5f
    val deltaH = computeBarometricAltitudeDeltaMeters(currentHpa = currentHpa, refHpa = refHpa)
    val deltaFloors = (deltaH / safeFloorHeight).roundToInt()
    return clampToAvailable(refFloor + deltaFloors)
}

/**
 * Проверяет наличие аппаратного датчика барометра (`Sensor.TYPE_PRESSURE`) на устройстве.
 */
fun hasBarometer(context: Context?): Boolean {
    if (context == null) return false
    return runCatching {
        val sm = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        sm?.getDefaultSensor(Sensor.TYPE_PRESSURE) != null
    }.getOrDefault(false)
}

/**
 * Обёртка над Android [SensorManager] (`Sensor.TYPE_PRESSURE`) с EMA-сглаживанием.
 * Если барометра нет на телефоне, тихо переходит в режим без датчика без исключений.
 */
class SchoolBarometerFloorDetector(
    context: Context,
    initialCalibration: BarometerCalibration? = null,
    private val emaAlpha: Float = 0.22f,
) : SensorEventListener {

    private val appContext = context.applicationContext
    private val sensorManager: SensorManager? = runCatching {
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }.getOrNull()
    private val pressureSensor: Sensor? = runCatching {
        sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE)
    }.getOrNull()

    @Volatile
    private var floorHeightMeters: Float = 3.5f

    @Volatile
    private var availableFloors: List<Int> = listOf(1, 2, 3)

    private var smoothedPressure: Float? = null
    private var activeCalibration: BarometerCalibration? = initialCalibration

    private val _state = MutableStateFlow(
        BarometerState(
            hasBarometer = pressureSensor != null,
            isListening = false,
            calibration = initialCalibration,
        )
    )
    val state: StateFlow<BarometerState> = _state.asStateFlow()

    fun start(
        floorHeightMeters: Float,
        availableFloors: List<Int>,
    ) {
        this.floorHeightMeters = floorHeightMeters.coerceIn(2.0f, 8.0f)
        this.availableFloors = availableFloors.ifEmpty { listOf(1) }

        val sm = sensorManager
        val sensor = pressureSensor
        if (sm == null || sensor == null) {
            _state.value = _state.value.copy(
                hasBarometer = false,
                isListening = false,
            )
            return
        }

        val registered = runCatching {
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        }.getOrDefault(false)

        _state.value = _state.value.copy(
            hasBarometer = true,
            isListening = registered,
        )
        recomputeState()
    }

    fun updateMapParams(
        floorHeightMeters: Float,
        availableFloors: List<Int>,
    ) {
        this.floorHeightMeters = floorHeightMeters.coerceIn(2.0f, 8.0f)
        this.availableFloors = availableFloors.ifEmpty { listOf(1) }
        recomputeState()
    }

    fun stop() {
        runCatching {
            sensorManager?.unregisterListener(this)
        }
        _state.value = _state.value.copy(isListening = false)
    }

    /**
     * Калибрует барометр по текущему сглаженному давлению и выбранному пользователем этажу.
     */
    fun calibrateCurrentFloor(floor: Int): BarometerCalibration? {
        val current = smoothedPressure ?: _state.value.rawHpa ?: return null
        if (!current.isFinite() || current <= 0f) return null
        val cal = BarometerCalibration(
            refPressureHpa = current,
            refFloor = floor,
            calibratedAtMs = System.currentTimeMillis(),
        )
        activeCalibration = cal
        recomputeState()
        return cal
    }

    fun applyCalibration(calibration: BarometerCalibration?) {
        activeCalibration = calibration
        recomputeState()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor?.type != Sensor.TYPE_PRESSURE) return
        val raw = event.values?.firstOrNull() ?: return
        if (!raw.isFinite() || raw < 300f || raw > 1200f) return

        val prev = smoothedPressure
        val next = if (prev == null) {
            raw
        } else {
            val alpha = emaAlpha.coerceIn(0.05f, 0.8f)
            prev + alpha * (raw - prev)
        }
        smoothedPressure = next

        val cal = activeCalibration
        val deltaH = if (cal != null) {
            computeBarometricAltitudeDeltaMeters(currentHpa = next, refHpa = cal.refPressureHpa)
        } else {
            0f
        }
        val estimated = if (cal != null) {
            estimateFloorFromPressure(
                currentHpa = next,
                refHpa = cal.refPressureHpa,
                refFloor = cal.refFloor,
                floorHeightMeters = floorHeightMeters,
                availableFloors = availableFloors,
            )
        } else {
            null
        }

        _state.value = _state.value.copy(
            hasBarometer = true,
            isListening = true,
            rawHpa = raw,
            smoothedHpa = next,
            estimatedFloor = estimated,
            altitudeDeltaMeters = deltaH,
            calibration = cal,
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Не требуется дополнительная обработка
    }

    private fun recomputeState() {
        val current = smoothedPressure ?: _state.value.rawHpa
        val cal = activeCalibration
        val deltaH = if (current != null && cal != null) {
            computeBarometricAltitudeDeltaMeters(currentHpa = current, refHpa = cal.refPressureHpa)
        } else {
            0f
        }
        val estimated = if (current != null && cal != null) {
            estimateFloorFromPressure(
                currentHpa = current,
                refHpa = cal.refPressureHpa,
                refFloor = cal.refFloor,
                floorHeightMeters = floorHeightMeters,
                availableFloors = availableFloors,
            )
        } else {
            null
        }
        _state.value = _state.value.copy(
            smoothedHpa = current,
            estimatedFloor = estimated,
            altitudeDeltaMeters = deltaH,
            calibration = cal,
        )
    }
}

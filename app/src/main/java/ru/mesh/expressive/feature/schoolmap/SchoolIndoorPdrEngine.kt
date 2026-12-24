package ru.mesh.expressive.feature.schoolmap

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// ═══════════════════════════════════════════════════════════════════════════════
//  Модели состояния, возможностей датчиков и конфигурации Indoor PDR
// ═══════════════════════════════════════════════════════════════════════════════

/**
 * Доступный режим внутренней навигации на основе реальных датчиков телефона.
 */
enum class PdrNavigationMode(val shortLabel: String) {
    /** Полный Pedestrian Dead Reckoning: шаги + гироскоп/вектор вращения (+ барометр при наличии). */
    FULL_PDR("Полный PDR"),
    /** Шагомер есть, но гироскопа/вектора вращения нет — продвижение по выбранному курсу. */
    STEPS_ONLY("Только шаги"),
    /** Нет датчиков движения, но есть барометр — автоопределение этажа + ручной выбор старта. */
    BAROMETER_ONLY("Только барометр"),
    /** Датчики отсутствуют — честный ручной режим выбора стартового кабинета. */
    MANUAL_ONLY("Ручной режим"),
}

enum class StepSource(val displayName: String) {
    HARDWARE_STEP_DETECTOR("Аппаратный шагомер"),
    LINEAR_ACCELERATION_PEAK("Линейный акселерометр"),
    ACCELEROMETER_PEAK("Акселерометр (пики)"),
    MANUAL_SIMULATED("Ручной режим"),
}

enum class HeadingSource(val displayName: String) {
    GAME_ROTATION_VECTOR("Игровой гировектор"),
    ROTATION_VECTOR("Вектор вращения"),
    GYROSCOPE_INTEGRATION("Гироскоп (ось Z)"),
    MANUAL("Ручной курс"),
}

enum class TurnType(val displayName: String, val shortBadge: String) {
    LEFT_90("Поворот налево (~90°)", "↰ Налево 90°"),
    RIGHT_90("Поворот направо (~90°)", "↱ Направо 90°"),
    U_TURN_180("Разворот (~180°)", "↺ Разворот 180°"),
}

enum class CorridorJunctionKind {
    INTERSECTION,
    CORNER,
    STAIR_NODE,
    DEAD_END,
}

/**
 * Сведения о доступных датчиках устройства для честного fallback-режима.
 */
data class SensorCapabilities(
    val hasStepDetector: Boolean,
    val hasAccelerometer: Boolean,
    val hasGyroOrRotation: Boolean,
    val hasBarometer: Boolean,
    val hasLinearAcceleration: Boolean = false,
    val hasRotationVector: Boolean = false,
    val hasGpsPermission: Boolean = false,
) {
    val canDetectSteps: Boolean
        get() = hasStepDetector || hasAccelerometer || hasLinearAcceleration

    val mode: PdrNavigationMode
        get() = when {
            canDetectSteps && hasGyroOrRotation -> PdrNavigationMode.FULL_PDR
            canDetectSteps -> PdrNavigationMode.STEPS_ONLY
            hasBarometer -> PdrNavigationMode.BAROMETER_ONLY
            else -> PdrNavigationMode.MANUAL_ONLY
        }

    val summaryLabel: String
        get() = when (mode) {
            PdrNavigationMode.FULL_PDR ->
                if (hasBarometer) "Полный PDR (шаги + гироскоп + барометр)"
                else "PDR (шаги + гироскоп, этаж вручную)"
            PdrNavigationMode.STEPS_ONLY ->
                if (hasBarometer) "Шагомер + барометр (без гироскопа)"
                else "Только шагомер (ручное направление)"
            PdrNavigationMode.BAROMETER_ONLY ->
                "Только барометр (авто-этаж, старт вручную)"
            PdrNavigationMode.MANUAL_ONLY ->
                "Датчики недоступны — ручной выбор стартового кабинета"
        }
}

/**
 * Зафиксированное событие поворота (налево ~90°, направо ~90°, разворот ~180°).
 */
data class TurnEvent(
    val type: TurnType,
    val deltaYawDeg: Float,
    val headingBeforeDeg: Float,
    val headingAfterDeg: Float,
    val timestampMs: Long,
    val snappedJunction: MapPoint2D? = null,
    val driftResetUnits: Float = 0f,
)

/**
 * Узел коридорного графа (перекрёсток, угол поворота, лестница или тупик).
 */
data class CorridorJunction(
    val point: MapPoint2D,
    val kind: CorridorJunctionKind,
    val branchAnglesDeg: List<Float> = emptyList(),
)

/**
 * Результат проекции точки на один отрезок коридора.
 */
data class SegmentProjection(
    val projected: MapPoint2D,
    val t: Float,
    val distance: Float,
    val segmentIndex: Int = -1,
    val segmentHeadingDeg: Float = 0f,
)

/**
 * Результат Corridor Map-Matching (привязки сырой позиции PDR к проходимым коридорам).
 */
data class CorridorMatchResult(
    val matchedPoint: MapPoint2D,
    val distanceFromRaw: Float,
    val matchedSegmentIndex: Int,
    val segmentHeadingDeg: Float?,
    val usedOutlineFallback: Boolean = false,
)

/**
 * Опциональный GPS-якорь карты школы (используется ТОЛЬКО при открытой карте и точном сигнале < 15 м;
 * внутри здания при точности > 20 м полностью игнорируется в пользу PDR).
 */
data class SchoolGpsAnchorConfig(
    val anchorLat: Double,
    val anchorLon: Double,
    val anchorMapPoint: MapPoint2D = MapPoint2D(50f, 50f),
    val anchorFloor: Int = 1,
    val mapNorthBearingDeg: Float = 0f,
    val maxApplyAccuracyMeters: Float = 15f,
    val rejectAccuracyMeters: Float = 20f,
)

data class GpsAnchorUpdateResult(
    val applied: Boolean,
    val reason: String,
    val correctedPoint: MapPoint2D? = null,
    val accuracyMeters: Float = Float.NaN,
)

/**
 * Настройки физического движка Pedestrian Dead Reckoning.
 */
data class PdrConfig(
    val strideLengthMeters: Float = 0.68f,
    val mapWidthMeters: Float = 60f,
    val headingSmoothingAlpha: Float = 0.28f,
    val stepRefractoryMs: Long = 320L,
    val turnWindowMs: Long = 2_400L,
    val turnSnapRadiusUnits: Float = 8.0f,
    val gpsAnchor: SchoolGpsAnchorConfig? = null,
) {
    val safeStrideLengthMeters: Float
        get() = strideLengthMeters.takeIf { it.isFinite() }?.coerceIn(0.35f, 1.35f) ?: 0.68f

    val safeMapWidthMeters: Float
        get() = mapWidthMeters.takeIf { it.isFinite() }?.coerceIn(10f, 500f) ?: 60f

    val unitsPerMeter: Float
        get() = 100f / safeMapWidthMeters

    val stepLengthUnits: Float
        get() = safeStrideLengthMeters * unitsPerMeter
}

/**
 * Иммутабельный снимок живой позиции пользователя для UI-слоя.
 */
data class IndoorPdrState(
    val isTracking: Boolean = false,
    val capabilities: SensorCapabilities = SensorCapabilities(
        hasStepDetector = false,
        hasAccelerometer = false,
        hasGyroOrRotation = false,
        hasBarometer = false,
    ),
    val floor: Int = 1,
    val position: MapPoint2D = MapPoint2D(50f, 50f),
    val rawDeadReckoningPosition: MapPoint2D = MapPoint2D(50f, 50f),
    val headingDeg: Float = 0f,
    val rawSensorHeadingDeg: Float = 0f,
    val northOffsetDeg: Float = 0f,
    val stepCount: Int = 0,
    val distanceMeters: Float = 0f,
    val estimatedDriftUnits: Float = 0f,
    val lastTurn: TurnEvent? = null,
    val lastSnappedStair: SchoolStair? = null,
    val lastGpsAccuracyMeters: Float? = null,
    val activeStepSource: StepSource = StepSource.MANUAL_SIMULATED,
    val activeHeadingSource: HeadingSource = HeadingSource.MANUAL,
    val startRoomId: String? = null,
    val isCalibrated: Boolean = false,
    val statusText: String = "",
    val trail: List<MapPoint2D> = emptyList(),
)

// ═══════════════════════════════════════════════════════════════════════════════
//  Чистая JVM-математика углов, шагов, проекций на коридоры и GPS-якоря
// ═══════════════════════════════════════════════════════════════════════════════

/**
 * Приводит угол в градусах к полуинтервалу `[0, 360)`.
 */
fun normalizeDegrees(deg: Float): Float {
    if (!deg.isFinite()) return 0f
    val mod = ((deg % 360f) + 360f) % 360f
    return if (mod >= 360f || mod < 0f) 0f else mod
}

/**
 * Вычисляет кратчайшую знаковую угловую разницу `(toDeg - fromDeg)` в диапазоне `(-180, +180]`.
 * Положительное значение — поворот по часовой стрелке (направо), отрицательное — против часовой (налево).
 * Корректно работает через границу `350° → 80°` (`+90°`) и `10° → 280°` (`-90°`).
 */
fun shortestAngleDeltaDeg(fromDeg: Float, toDeg: Float): Float {
    if (!fromDeg.isFinite() || !toDeg.isFinite()) return 0f
    val wrapped = (((toDeg - fromDeg + 540f) % 360f) + 360f) % 360f - 180f
    return if (wrapped <= -180f) 180f else wrapped
}

/**
 * Круговое EMA-сглаживание азимута `0..360°` без скачка через границу `360° → 0°`.
 */
fun smoothHeadingCircularDeg(
    previousDeg: Float,
    newDeg: Float,
    alpha: Float = 0.28f,
): Float {
    val safePrev = normalizeDegrees(previousDeg)
    val safeNew = normalizeDegrees(newDeg)
    val a = alpha.takeIf { it.isFinite() }?.coerceIn(0.01f, 1.0f) ?: 0.28f
    val delta = shortestAngleDeltaDeg(safePrev, safeNew)
    return normalizeDegrees(safePrev + a * delta)
}

/**
 * Расстояние между двумя точками карты в единицах `0..100`.
 */
fun distance2D(a: MapPoint2D, b: MapPoint2D): Float = hypot(a.x - b.x, a.y - b.y)

/**
 * Продвигает точку [origin] на [steps] шагов под азимутом карты [headingDeg]
 * (`0°` = вверх / `-y`, `90°` = вправо / `+x`, `180°` = вниз / `+y`, `270°` = влево / `-x`).
 */
fun advancePointBySteps(
    origin: MapPoint2D,
    steps: Int,
    headingDeg: Float,
    strideLengthMeters: Float = 0.68f,
    mapWidthMeters: Float = 60f,
): MapPoint2D {
    if (steps == 0) return origin
    val safeStride = strideLengthMeters.takeIf { it.isFinite() }?.coerceIn(0.35f, 1.35f) ?: 0.68f
    val safeWidth = mapWidthMeters.takeIf { it.isFinite() }?.coerceIn(10f, 500f) ?: 60f
    val distUnits = steps * safeStride * (100f / safeWidth)
    val rad = Math.toRadians(normalizeDegrees(headingDeg).toDouble())
    val dx = (sin(rad) * distUnits).toFloat()
    val dy = (-cos(rad) * distUnits).toFloat()
    return MapPoint2D(origin.x + dx, origin.y + dy)
}

/**
 * Азимут на карте (`0..360°`, где `0°` — вверх `-y`, `90°` — вправо `+x`) от точки [from] к точке [to].
 */
fun headingBetweenPointsDeg(from: MapPoint2D, to: MapPoint2D): Float? {
    val dx = to.x - from.x
    val dy = to.y - from.y
    if (hypot(dx, dy) < 1e-4f) return null
    val rad = atan2(dx.toDouble(), (-dy).toDouble())
    return normalizeDegrees(Math.toDegrees(rad).toFloat())
}

/**
 * Минимальный угол (`0..90°`) между направлением движения [headingDeg] и осью двунаправленного отрезка [axisHeadingDeg].
 */
fun axisAlignmentErrorDeg(headingDeg: Float, axisHeadingDeg: Float): Float {
    val dForward = abs(shortestAngleDeltaDeg(headingDeg, axisHeadingDeg))
    val dBackward = abs(shortestAngleDeltaDeg(headingDeg, normalizeDegrees(axisHeadingDeg + 180f)))
    return min(dForward, dBackward)
}

/**
 * Проецирует точку [point] на отрезок `[segStart, segEnd]` в координатах карты `0..100`.
 */
fun projectPointToSegment(
    point: MapPoint2D,
    segStart: MapPoint2D,
    segEnd: MapPoint2D,
    segmentIndex: Int = -1,
): SegmentProjection {
    val dx = segEnd.x - segStart.x
    val dy = segEnd.y - segStart.y
    val lenSq = dx * dx + dy * dy
    if (lenSq <= 1e-8f) {
        return SegmentProjection(
            projected = segStart,
            t = 0f,
            distance = distance2D(point, segStart),
            segmentIndex = segmentIndex,
            segmentHeadingDeg = 0f,
        )
    }
    val t = (((point.x - segStart.x) * dx + (point.y - segStart.y) * dy) / lenSq).coerceIn(0f, 1f)
    val px = segStart.x + t * dx
    val py = segStart.y + t * dy
    val proj = MapPoint2D(px, py)
    val segHeading = headingBetweenPointsDeg(segStart, segEnd) ?: 0f
    return SegmentProjection(
        projected = proj,
        t = t,
        distance = distance2D(point, proj),
        segmentIndex = segmentIndex,
        segmentHeadingDeg = segHeading,
    )
}

/**
 * Corridor Map-Matching: проецирует рассчитанную точку [rawPoint] на ближайший проходимый
 * сегмент коридора текущего этажа [floorPlan], чтобы синяя точка никогда не улетала сквозь стены.
 *
 * При равной близости к двум коридорам на перекрёстке (разница <= 0.45 ед.) выбирает ветку,
 * лучше сонаправленную с текущим курсом [headingDeg].
 * Если список коридоров пуст, удерживает точку внутри многоугольника этажа `outline`.
 */
fun mapMatchToCorridors(
    rawPoint: MapPoint2D,
    floorPlan: SchoolFloorPlan,
    headingDeg: Float? = null,
): CorridorMatchResult {
    val validCorridors = floorPlan.corridors.withIndex().filter { (_, seg) ->
        distance2D(seg.first, seg.second) > 0.05f
    }

    if (validCorridors.isNotEmpty()) {
        val projections = validCorridors.map { (idx, seg) ->
            projectPointToSegment(
                point = rawPoint,
                segStart = seg.first,
                segEnd = seg.second,
                segmentIndex = idx,
            )
        }
        val minDist = projections.minOf { it.distance }
        val nearBest = projections.filter { it.distance <= minDist + 0.45f }

        val chosen = if (headingDeg != null && nearBest.size > 1) {
            nearBest.minWith(
                compareBy<SegmentProjection> { axisAlignmentErrorDeg(headingDeg, it.segmentHeadingDeg) }
                    .thenBy { it.distance }
            )
        } else {
            projections.minBy { it.distance }
        }

        return CorridorMatchResult(
            matchedPoint = chosen.projected,
            distanceFromRaw = chosen.distance,
            matchedSegmentIndex = chosen.segmentIndex,
            segmentHeadingDeg = chosen.segmentHeadingDeg,
            usedOutlineFallback = false,
        )
    }

    // Фоллбек, если на плане этажа не заданы коридоры: удерживаем внутри контура этажа outline.
    val outline = floorPlan.outline
    if (outline.size >= 3) {
        if (isPointInPolygon(rawPoint, outline)) {
            return CorridorMatchResult(
                matchedPoint = rawPoint,
                distanceFromRaw = 0f,
                matchedSegmentIndex = -1,
                segmentHeadingDeg = null,
                usedOutlineFallback = true,
            )
        }
        var bestEdgeProj: SegmentProjection? = null
        for (i in outline.indices) {
            val a = outline[i]
            val b = outline[(i + 1) % outline.size]
            val proj = projectPointToSegment(rawPoint, a, b, segmentIndex = i)
            if (bestEdgeProj == null || proj.distance < bestEdgeProj.distance) {
                bestEdgeProj = proj
            }
        }
        if (bestEdgeProj != null) {
            return CorridorMatchResult(
                matchedPoint = bestEdgeProj.projected,
                distanceFromRaw = bestEdgeProj.distance,
                matchedSegmentIndex = -1,
                segmentHeadingDeg = bestEdgeProj.segmentHeadingDeg,
                usedOutlineFallback = true,
            )
        }
    }

    val clamped = MapPoint2D(rawPoint.x.coerceIn(0f, 100f), rawPoint.y.coerceIn(0f, 100f))
    return CorridorMatchResult(
        matchedPoint = clamped,
        distanceFromRaw = distance2D(rawPoint, clamped),
        matchedSegmentIndex = -1,
        segmentHeadingDeg = null,
        usedOutlineFallback = true,
    )
}

/**
 * Извлекает все перекрёстки, углы поворота (X/T/L-узлы), лестничные узлы и тупики
 * коридоров этажа [floorPlan] для привязки при детекции поворота (обнуление дрейфа).
 */
fun extractCorridorJunctions(
    floorPlan: SchoolFloorPlan,
    floorStairs: List<SchoolStair> = emptyList(),
): List<CorridorJunction> {
    val segments = floorPlan.corridors.filter { (a, b) -> distance2D(a, b) > 0.1f }
    val rawCandidates = mutableListOf<CorridorJunction>()

    // 1. Попарные пересечения, L-углы и T-примыкания непараллельных коридоров
    for (i in segments.indices) {
        val (a1, a2) = segments[i]
        val dirAx = a2.x - a1.x
        val dirAy = a2.y - a1.y
        val lenA = hypot(dirAx, dirAy)
        val angleA = headingBetweenPointsDeg(a1, a2) ?: 0f

        for (j in i + 1 until segments.size) {
            val (b1, b2) = segments[j]
            val dirBx = b2.x - b1.x
            val dirBy = b2.y - b1.y
            val lenB = hypot(dirBx, dirBy)
            val angleB = headingBetweenPointsDeg(b1, b2) ?: 0f

            val sinAngle = abs(dirAx * dirBy - dirAy * dirBx) / (lenA * lenB).coerceAtLeast(1e-6f)
            // Пропускаем почти параллельные коридоры (угол < ~22°)
            if (sinAngle < 0.38f) continue

            val exact = findSegmentIntersectionPoint(a1, a2, b1, b2)
            if (exact != null) {
                val (pt, tA, tB) = exact
                val isCorner = (tA <= 0.08f || tA >= 0.92f) && (tB <= 0.08f || tB >= 0.92f)
                rawCandidates.add(
                    CorridorJunction(
                        point = pt,
                        kind = if (isCorner) CorridorJunctionKind.CORNER else CorridorJunctionKind.INTERSECTION,
                        branchAnglesDeg = listOf(angleA, angleB),
                    )
                )
                continue
            }

            // Проверка T-примыкания / почти касающегося угла в допуске 2.5 ед.
            val nearTol = 2.5f
            val endChecks = listOf(
                projectPointToSegment(b1, a1, a2) to true,
                projectPointToSegment(b2, a1, a2) to true,
                projectPointToSegment(a1, b1, b2) to false,
                projectPointToSegment(a2, b1, b2) to false,
            )
            val bestTouch = endChecks.minByOrNull { it.first.distance }
            if (bestTouch != null && bestTouch.first.distance <= nearTol) {
                val proj = bestTouch.first
                val isCorner = proj.t <= 0.08f || proj.t >= 0.92f
                rawCandidates.add(
                    CorridorJunction(
                        point = proj.projected,
                        kind = if (isCorner) CorridorJunctionKind.CORNER else CorridorJunctionKind.INTERSECTION,
                        branchAnglesDeg = listOf(angleA, angleB),
                    )
                )
            }
        }
    }

    // 2. Лестницы на этом этаже рядом с коридорами также служат ориентирами поворота
    for (stair in floorStairs) {
        val pos = stair.position
        val nearCorridor = segments.isEmpty() || segments.any { (a, b) ->
            projectPointToSegment(pos, a, b).distance <= 6.0f
        }
        if (nearCorridor) {
            rawCandidates.add(
                CorridorJunction(
                    point = pos,
                    kind = CorridorJunctionKind.STAIR_NODE,
                )
            )
        }
    }

    // 3. Дедупликация близких перекрёстков (в пределах 2.2 ед.), с приоритетом INTERSECTION > CORNER > STAIR_NODE
    val merged = mutableListOf<CorridorJunction>()
    for (candidate in rawCandidates) {
        val existingIdx = merged.indexOfFirst { distance2D(it.point, candidate.point) <= 2.2f }
        if (existingIdx >= 0) {
            val existing = merged[existingIdx]
            val preferredKind = when {
                existing.kind == CorridorJunctionKind.INTERSECTION || candidate.kind == CorridorJunctionKind.INTERSECTION ->
                    CorridorJunctionKind.INTERSECTION
                existing.kind == CorridorJunctionKind.CORNER || candidate.kind == CorridorJunctionKind.CORNER ->
                    CorridorJunctionKind.CORNER
                else -> existing.kind
            }
            merged[existingIdx] = existing.copy(
                kind = preferredKind,
                branchAnglesDeg = (existing.branchAnglesDeg + candidate.branchAnglesDeg).distinct(),
            )
        } else {
            merged.add(candidate)
        }
    }

    // 4. Тупики коридоров (концы отрезков, не являющиеся перекрёстками) — полезны для разворота 180°
    for ((a, b) in segments) {
        for (endPt in listOf(a, b)) {
            val nearExisting = merged.any { distance2D(it.point, endPt) <= 2.5f }
            if (!nearExisting) {
                merged.add(
                    CorridorJunction(
                        point = endPt,
                        kind = CorridorJunctionKind.DEAD_END,
                        branchAnglesDeg = listOfNotNull(headingBetweenPointsDeg(a, b)),
                    )
                )
            }
        }
    }

    return merged
}

/**
 * Ищет ближайший перекрёсток/угол коридора в радиусе [maxRadiusUnits] (по умолчанию `8.0` ед.)
 * при детекции поворота [turnType].
 */
fun findNearestTurnSnapJunction(
    position: MapPoint2D,
    floorPlan: SchoolFloorPlan,
    floorStairs: List<SchoolStair> = emptyList(),
    turnType: TurnType,
    maxRadiusUnits: Float = 8.0f,
): CorridorJunction? {
    val all = extractCorridorJunctions(floorPlan, floorStairs)
    val eligible = when (turnType) {
        TurnType.LEFT_90, TurnType.RIGHT_90 ->
            all.filter { it.kind != CorridorJunctionKind.DEAD_END }
        TurnType.U_TURN_180 -> all
    }
    return eligible
        .map { it to distance2D(position, it.point) }
        .filter { (_, dist) -> dist <= maxRadiusUnits }
        .minByOrNull { (_, dist) -> dist }
        ?.first
}

/**
 * Находит ближайшую лестницу, соединяющую [fromFloor] и [toFloor] (или выходящую на [toFloor] как фоллбек).
 */
fun findNearestConnectingStair(
    map: SchoolMapConfig,
    currentPosition: MapPoint2D,
    fromFloor: Int,
    toFloor: Int,
): SchoolStair? {
    val direct = map.stairs.filter { fromFloor in it.connectsFloors && toFloor in it.connectsFloors }
    val candidates = direct.ifEmpty { map.stairs.filter { toFloor in it.connectsFloors } }
    return candidates.minByOrNull { distance2D(currentPosition, it.position) }
}

/**
 * Вычисляет естественный азимут выхода из кабинета [room] в ближайший коридор (или в сторону [preferredTarget]),
 * чтобы автоматически привязать ориентацию карты (`northOffsetDeg`) без лишних настроек.
 */
fun computeRoomCorridorExitHeadingDeg(
    room: SchoolRoom,
    floorPlan: SchoolFloorPlan,
    preferredTarget: MapPoint2D? = null,
): Float {
    val roomCenter = room.center
    val corridorMatch = mapMatchToCorridors(roomCenter, floorPlan, headingDeg = null)

    if (preferredTarget != null && distance2D(corridorMatch.matchedPoint, preferredTarget) > 0.5f) {
        headingBetweenPointsDeg(corridorMatch.matchedPoint, preferredTarget)?.let { return it }
    }

    if (corridorMatch.matchedSegmentIndex in floorPlan.corridors.indices) {
        val (segA, segB) = floorPlan.corridors[corridorMatch.matchedSegmentIndex]
        // Направляем вдоль коридора в сторону более длинного участка от двери кабинета
        val distToA = distance2D(corridorMatch.matchedPoint, segA)
        val distToB = distance2D(corridorMatch.matchedPoint, segB)
        val fartherEnd = if (distToB >= distToA) segB else segA
        headingBetweenPointsDeg(corridorMatch.matchedPoint, fartherEnd)?.let { return it }
    }

    return headingBetweenPointsDeg(roomCenter, corridorMatch.matchedPoint) ?: 0f
}

/**
 * Проецирует географические координаты `(lat, lon)` в локальные координаты карты `0..100`
 * относительно GPS-якоря [anchor] и масштаба [mapWidthMeters].
 */
fun gpsToMapPoint(
    lat: Double,
    lon: Double,
    anchor: SchoolGpsAnchorConfig,
    mapWidthMeters: Float = 60f,
): MapPoint2D {
    val safeWidth = mapWidthMeters.takeIf { it.isFinite() }?.coerceIn(10f, 500f) ?: 60f
    val unitsPerMeter = 100f / safeWidth
    val northMeters = (lat - anchor.anchorLat) * 111_132.92
    val eastMeters = (lon - anchor.anchorLon) * 111_319.49 * cos(Math.toRadians(anchor.anchorLat))

    val rad = Math.toRadians(normalizeDegrees(anchor.mapNorthBearingDeg).toDouble())
    val mapRightMeters = eastMeters * cos(rad) - northMeters * sin(rad)
    val mapUpMeters = eastMeters * sin(rad) + northMeters * cos(rad)

    val x = anchor.anchorMapPoint.x + (mapRightMeters * unitsPerMeter).toFloat()
    val y = anchor.anchorMapPoint.y - (mapUpMeters * unitsPerMeter).toFloat()
    return MapPoint2D(x, y)
}

/**
 * Извлекает азимут (`0..360°`, по часовой стрелке) из 3x3 матрицы вращения Android [rotationMatrix]
 * без gimbal lock при любом наклоне телефона (от горизонтального до вертикального).
 */
fun extractGimbalSafeHeadingFromRotationMatrix(rotationMatrix: FloatArray): Float? {
    if (rotationMatrix.size < 9) return null
    // Ось +Y экрана в мировой системе (East, North, Up)
    val yEast = rotationMatrix[1]
    val yNorth = rotationMatrix[4]
    val yHorizLen = hypot(yEast, yNorth)

    // Ось -Z (направление тыльной камеры вперёд при вертикальном хвате)
    val zEast = -rotationMatrix[2]
    val zNorth = -rotationMatrix[5]
    val zHorizLen = hypot(zEast, zNorth)

    val east: Float
    val north: Float
    if (yHorizLen >= zHorizLen) {
        if (yHorizLen < 1e-4f) return null
        east = yEast
        north = yNorth
    } else {
        if (zHorizLen < 1e-4f) return null
        east = zEast
        north = zNorth
    }

    val rad = atan2(east.toDouble(), north.toDouble())
    return normalizeDegrees(Math.toDegrees(rad).toFloat())
}

private fun findSegmentIntersectionPoint(
    p1: MapPoint2D,
    p2: MapPoint2D,
    p3: MapPoint2D,
    p4: MapPoint2D,
): Triple<MapPoint2D, Float, Float>? {
    val rx = p2.x - p1.x
    val ry = p2.y - p1.y
    val sx = p4.x - p3.x
    val sy = p4.y - p3.y
    val denom = rx * sy - ry * sx
    if (abs(denom) < 1e-5f) return null

    val qpx = p3.x - p1.x
    val qpy = p3.y - p1.y
    val t = (qpx * sy - qpy * sx) / denom
    val u = (qpx * ry - qpy * rx) / denom
    if (t in -0.02f..1.02f && u in -0.02f..1.02f) {
        val tc = t.coerceIn(0f, 1f)
        val uc = u.coerceIn(0f, 1f)
        return Triple(MapPoint2D(p1.x + tc * rx, p1.y + tc * ry), tc, uc)
    }
    return null
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Шаг 1: Чистый JVM-детектор шагов по акселерометру (LPF + дин. порог + 320 мс)
// ═══════════════════════════════════════════════════════════════════════════════

/**
 * Программный детектор шагов на случай отсутствия аппаратного `Sensor.TYPE_STEP_DETECTOR`.
 *
 * Алгоритм:
 * 1. Для сырого акселерометра выделяет гравитацию (ФНЧ) и проецирует динамическое ускорение на вертикаль
 *    (что исключает двойной подсчёт на полуволнах синусоиды).
 * 2. Пропускает сигнал через 2-каскадный фильтр низких частот (`fc ≈ 3.5 Гц`),
 *    подавляя высокочастотную тряску в руке (~8–15 Гц) почти на порядок.
 * 3. Использует адаптивный динамический порог + проверку глубины провала (гистерезис)
 *    + жёсткий рефрактерный период `320 мс`.
 */
class AccelerometerStepDetector(
    private val minStepIntervalMs: Long = 320L,
    private val lowPassTauSec: Float = 0.045f,
    private val gravityTauSec: Float = 0.50f,
    private val minPeakThresholdMps2: Float = 1.15f,
    private val maxPeakThresholdMps2: Float = 3.20f,
) {
    private var hasGravity = false
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f

    private var hasFilterInit = false
    private var lpf1 = 0f
    private var lpf2 = 0f

    private var baseline = 0f
    private var peakEnvelope = 0f

    private var prevPrev = 0f
    private var prev = 0f
    private var prevTimestampMs = -1L
    private var lastTimestampMs = -1L
    private var lastStepTimestampMs = -1L
    private var sampleCount = 0

    private var armed = true
    private var lastValleyValue = 0f

    fun reset() {
        hasGravity = false
        gx = 0f
        gy = 0f
        gz = 0f
        hasFilterInit = false
        lpf1 = 0f
        lpf2 = 0f
        baseline = 0f
        peakEnvelope = 0f
        prevPrev = 0f
        prev = 0f
        prevTimestampMs = -1L
        lastTimestampMs = -1L
        lastStepTimestampMs = -1L
        sampleCount = 0
        armed = true
        lastValleyValue = 0f
    }

    /**
     * Обрабатывает очередной отсчёт акселерометра (`м/с²`) и возвращает `true`, если зафиксирован шаг.
     */
    fun onSample(
        ax: Float,
        ay: Float,
        az: Float,
        timestampMs: Long,
        isLinearAcceleration: Boolean = false,
    ): Boolean {
        if (!ax.isFinite() || !ay.isFinite() || !az.isFinite()) return false
        if (lastTimestampMs >= 0L && timestampMs <= lastTimestampMs) return false

        val dtSec = if (lastTimestampMs < 0L) {
            0.02f
        } else {
            ((timestampMs - lastTimestampMs) / 1000f).coerceIn(0.004f, 0.25f)
        }

        val dynamicSignal: Float = if (!isLinearAcceleration) {
            if (!hasGravity) {
                gx = ax
                gy = ay
                gz = az
                hasGravity = true
            } else {
                val gAlpha = dtSec / (gravityTauSec + dtSec)
                gx += gAlpha * (ax - gx)
                gy += gAlpha * (ay - gy)
                gz += gAlpha * (az - gz)
            }
            val lx = ax - gx
            val ly = ay - gy
            val lz = az - gz
            val gNorm = sqrt(gx * gx + gy * gy + gz * gz)
            if (gNorm > 2.0f) {
                (lx * gx + ly * gy + lz * gz) / gNorm
            } else {
                sqrt(lx * lx + ly * ly + lz * lz)
            }
        } else {
            sqrt(ax * ax + ay * ay + az * az)
        }

        if (!hasFilterInit) {
            lpf1 = dynamicSignal
            lpf2 = dynamicSignal
            baseline = dynamicSignal
            peakEnvelope = dynamicSignal
            lastValleyValue = dynamicSignal
            prevPrev = dynamicSignal
            prev = dynamicSignal
            prevTimestampMs = timestampMs
            lastTimestampMs = timestampMs
            sampleCount = 1
            hasFilterInit = true
            return false
        }

        // 2-каскадный ФНЧ подавляет тряску > 6 Гц, сохраняя шаг 1.3–2.5 Гц
        val lpfAlpha = dtSec / (lowPassTauSec + dtSec)
        lpf1 += lpfAlpha * (dynamicSignal - lpf1)
        lpf2 += lpfAlpha * (lpf1 - lpf2)

        val baseAlpha = dtSec / (1.4f + dtSec)
        baseline += baseAlpha * (lpf2 - baseline)

        if (lpf2 > peakEnvelope) {
            val riseAlpha = dtSec / (0.15f + dtSec)
            peakEnvelope += riseAlpha * (lpf2 - peakEnvelope)
        } else {
            val decayAlpha = dtSec / (2.0f + dtSec)
            peakEnvelope += decayAlpha * (baseline - peakEnvelope)
        }

        val dynamicThreshold = (baseline + 0.55f * (peakEnvelope - baseline))
            .coerceIn(minPeakThresholdMps2, maxPeakThresholdMps2)
        val valleyResetThreshold = baseline + 0.25f * (dynamicThreshold - baseline)

        if (lpf2 < lastValleyValue) {
            lastValleyValue = lpf2
        }
        if (lpf2 <= valleyResetThreshold) {
            armed = true
        }

        var stepDetected = false
        if (sampleCount >= 2) {
            val isLocalMax = prev > prevPrev && prev >= lpf2
            val prominence = prev - lastValleyValue
            val refractoryOk = lastStepTimestampMs < 0L || (prevTimestampMs - lastStepTimestampMs) >= minStepIntervalMs

            if (isLocalMax && armed && refractoryOk &&
                prev >= dynamicThreshold &&
                prominence >= minPeakThresholdMps2 * 0.80f
            ) {
                stepDetected = true
                armed = false
                lastStepTimestampMs = prevTimestampMs
                lastValleyValue = prev
            }
        }

        prevPrev = prev
        prev = lpf2
        prevTimestampMs = timestampMs
        lastTimestampMs = timestampMs
        sampleCount++
        return stepDetected
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Шаг 2: Чистый JVM-детектор поворотов (скользящее окно Δyaw за 1.5–2.5 сек)
// ═══════════════════════════════════════════════════════════════════════════════

/**
 * Распознаёт повороты **«Налево (~90°)»**, **«Направо (~90°)»** и **«Разворот (~180°)»**
 * по скользящему окну развёрнутого угла рыскания `Δyaw` за последние `1.5–2.5 сек`.
 *
 * Корректно обрабатывает переходы через `350° → 80°`, `10° → 280°`,
 * а также плавное продолжение поворота `90° → 180°` в пределах одного манёвра.
 */
class TurnDetector(
    private val windowMs: Long = 2_400L,
    private val turn90ThresholdDeg: Float = 65f,
    private val turn180ThresholdDeg: Float = 145f,
    private val cooldownMs: Long = 1_200L,
) {
    private data class YawSample(
        val timestampMs: Long,
        val headingDeg: Float,
        val unwrappedYawDeg: Double,
    )

    private val samples = ArrayDeque<YawSample>()
    private var lastHeadingDeg: Float? = null
    private var unwrappedYawDeg: Double = 0.0

    // Анкер текущего 90°-манёвра для апгрейда до 180° разворота, если пользователь продолжает крутиться
    private var maneuverStart: YawSample? = null
    private var pending90Sign: Int = 0
    private var pending90FiredAtMs: Long = Long.MIN_VALUE
    private var lastCompletedTurnAtMs: Long = Long.MIN_VALUE

    fun reset() {
        samples.clear()
        lastHeadingDeg = null
        unwrappedYawDeg = 0.0
        maneuverStart = null
        pending90Sign = 0
        pending90FiredAtMs = Long.MIN_VALUE
        lastCompletedTurnAtMs = Long.MIN_VALUE
    }

    /**
     * Подаёт очередной азимут [headingDeg] (`0..360°`) в момент [timestampMs].
     * Возвращает [TurnEvent], если завершён поворот на ~90° или разворот на ~180°.
     */
    fun onHeading(headingDeg: Float, timestampMs: Long): TurnEvent? {
        if (!headingDeg.isFinite()) return null
        val norm = normalizeDegrees(headingDeg)
        if (samples.isNotEmpty() && timestampMs < samples.last().timestampMs) return null

        val prev = lastHeadingDeg
        if (prev != null) {
            val step = shortestAngleDeltaDeg(prev, norm)
            unwrappedYawDeg += step.toDouble()
        }
        lastHeadingDeg = norm

        val current = YawSample(timestampMs, norm, unwrappedYawDeg)
        samples.addLast(current)

        while (samples.size > 1 && timestampMs - samples.first().timestampMs > windowMs) {
            samples.removeFirst()
        }

        // 1. Если недавно зафиксирован поворот 90°, проверяем продолжение до разворота 180°
        val activeStart = maneuverStart
        if (activeStart != null) {
            val totalFromStart = (current.unwrappedYawDeg - activeStart.unwrappedYawDeg).toFloat()
            val withinWindow = (timestampMs - activeStart.timestampMs) <= windowMs
            if (withinWindow &&
                abs(totalFromStart) >= turn180ThresholdDeg &&
                (totalFromStart * pending90Sign) > 0f
            ) {
                maneuverStart = null
                pending90Sign = 0
                pending90FiredAtMs = Long.MIN_VALUE
                lastCompletedTurnAtMs = timestampMs
                samples.clear()
                samples.addLast(current)
                return TurnEvent(
                    type = TurnType.U_TURN_180,
                    deltaYawDeg = totalFromStart,
                    headingBeforeDeg = activeStart.headingDeg,
                    headingAfterDeg = current.headingDeg,
                    timestampMs = timestampMs,
                )
            }

            if (!withinWindow || (timestampMs - pending90FiredAtMs) >= cooldownMs) {
                // Манёвр 90° завершён — отрезаем хвост до момента его фиксации, чтобы не сработал повторно
                val cutoff = pending90FiredAtMs
                maneuverStart = null
                pending90Sign = 0
                pending90FiredAtMs = Long.MIN_VALUE
                while (samples.size > 1 && samples.first().timestampMs < cutoff) {
                    samples.removeFirst()
                }
            } else {
                return null
            }
        }

        // 2. Пост-кулдаун после завершённого разворота 180°
        if (lastCompletedTurnAtMs != Long.MIN_VALUE && (timestampMs - lastCompletedTurnAtMs) < cooldownMs) {
            while (samples.size > 1 && samples.first().timestampMs < lastCompletedTurnAtMs) {
                samples.removeFirst()
            }
            return null
        }

        if (samples.size < 2) return null

        val oldest = samples.first()
        val netDelta = (current.unwrappedYawDeg - oldest.unwrappedYawDeg).toFloat()

        // 3. Прямой разворот 180° (быстрый разворот за 1..2 отсчёта)
        if (abs(netDelta) >= turn180ThresholdDeg) {
            lastCompletedTurnAtMs = timestampMs
            samples.clear()
            samples.addLast(current)
            return TurnEvent(
                type = TurnType.U_TURN_180,
                deltaYawDeg = netDelta,
                headingBeforeDeg = oldest.headingDeg,
                headingAfterDeg = current.headingDeg,
                timestampMs = timestampMs,
            )
        }

        // 4. Поворот налево / направо (~90°)
        if (abs(netDelta) >= turn90ThresholdDeg) {
            val type = if (netDelta > 0f) TurnType.RIGHT_90 else TurnType.LEFT_90
            maneuverStart = oldest
            pending90Sign = if (netDelta > 0f) 1 else -1
            pending90FiredAtMs = timestampMs
            return TurnEvent(
                type = type,
                deltaYawDeg = netDelta,
                headingBeforeDeg = oldest.headingDeg,
                headingAfterDeg = current.headingDeg,
                timestampMs = timestampMs,
            )
        }

        return null
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Основной pure-JVM движок Sensor Fusion + PDR + Corridor Map-Matching
// ═══════════════════════════════════════════════════════════════════════════════

/**
 * Чистый JVM-тестируемый движок внутренней навигации по школе:
 * - Pedestrian Dead Reckoning (шаги + азимут + масштаб карты)
 * - Круговое сглаживание курса + калибровка ориентации карты (`northOffsetDeg`)
 * - Детекция поворотов 90°/180° с подтягиванием к перекрёстку в радиусе 8 ед. (обнуление дрейфа)
 * - Corridor Map-Matching (синяя точка не выходит сквозь стены)
 * - Автопривязка к ближайшей соединяющей лестнице при смене этажа по барометру
 * - Опциональная мягкая GPS-коррекция у входа при точности < 15 м (полный игнор при > 20 м)
 */
class SchoolIndoorPdrEngine(
    initialMap: SchoolMapConfig,
    initialConfig: PdrConfig = PdrConfig(),
    initialCapabilities: SensorCapabilities = SensorCapabilities(
        hasStepDetector = true,
        hasAccelerometer = true,
        hasGyroOrRotation = true,
        hasBarometer = true,
    ),
) {
    private var mapConfig: SchoolMapConfig = initialMap
    private var config: PdrConfig = initialConfig

    val stepDetector = AccelerometerStepDetector(minStepIntervalMs = initialConfig.stepRefractoryMs)
    val turnDetector = TurnDetector(windowMs = initialConfig.turnWindowMs)

    private var hasReceivedHeading = false
    private var smoothedRawHeadingDeg = 0f

    private val _state: MutableStateFlow<IndoorPdrState>
    val state: StateFlow<IndoorPdrState>

    init {
        val initialFloor = initialMap.availableFloors().firstOrNull() ?: 1
        val initialPos = initialMap.floorByNumber(initialFloor)?.corridors?.firstOrNull()?.first
            ?: initialMap.floorByNumber(initialFloor)?.rooms?.firstOrNull()?.center
            ?: MapPoint2D(50f, 50f)

        _state = MutableStateFlow(
            IndoorPdrState(
                isTracking = false,
                capabilities = initialCapabilities,
                floor = initialFloor,
                position = initialPos,
                rawDeadReckoningPosition = initialPos,
                headingDeg = 0f,
                rawSensorHeadingDeg = 0f,
                northOffsetDeg = 0f,
                statusText = initialCapabilities.summaryLabel,
                trail = listOf(initialPos),
            )
        )
        state = _state.asStateFlow()
    }

    fun currentConfig(): PdrConfig = config

    fun currentMap(): SchoolMapConfig = mapConfig

    fun updateMapConfig(newMap: SchoolMapConfig) {
        mapConfig = newMap
        val cur = _state.value
        val validFloor = if (newMap.floorByNumber(cur.floor) != null) {
            cur.floor
        } else {
            newMap.availableFloors().firstOrNull() ?: 1
        }
        val floorPlan = newMap.floorByNumber(validFloor)
        val matched = if (floorPlan != null) {
            mapMatchToCorridors(cur.position, floorPlan, cur.headingDeg).matchedPoint
        } else {
            cur.position
        }
        _state.value = cur.copy(
            floor = validFloor,
            position = matched,
            rawDeadReckoningPosition = matched,
        )
    }

    fun updateConfig(newConfig: PdrConfig) {
        config = newConfig
    }

    fun updateCapabilities(capabilities: SensorCapabilities) {
        val cur = _state.value
        _state.value = cur.copy(
            capabilities = capabilities,
            statusText = capabilities.summaryLabel,
        )
    }

    fun setTracking(active: Boolean) {
        val cur = _state.value
        if (active == cur.isTracking) return
        if (!active) {
            stepDetector.reset()
        }
        _state.value = cur.copy(
            isTracking = active,
            statusText = if (active) cur.capabilities.summaryLabel else "Живая навигация на паузе",
        )
    }

    /**
     * Явно задаёт текущую позицию и этаж (и при необходимости сбрасывает счётчик шагов и дрейф).
     */
    fun resetPosition(
        position: MapPoint2D,
        floor: Int = _state.value.floor,
        headingDeg: Float? = null,
        resetStats: Boolean = false,
        snapToCorridor: Boolean = false,
    ) {
        val floorPlan = mapConfig.floorByNumber(floor)
        val finalPos = if (snapToCorridor && floorPlan != null) {
            mapMatchToCorridors(position, floorPlan, headingDeg).matchedPoint
        } else {
            position
        }
        val cur = _state.value
        val nextHeading = headingDeg?.let(::normalizeDegrees) ?: cur.headingDeg
        val nextNorthOffset = if (headingDeg != null) {
            normalizeDegrees(nextHeading - cur.rawSensorHeadingDeg)
        } else {
            cur.northOffsetDeg
        }
        turnDetector.reset()
        stepDetector.reset()

        _state.value = cur.copy(
            floor = floor,
            position = finalPos,
            rawDeadReckoningPosition = finalPos,
            headingDeg = nextHeading,
            northOffsetDeg = nextNorthOffset,
            stepCount = if (resetStats) 0 else cur.stepCount,
            distanceMeters = if (resetStats) 0f else cur.distanceMeters,
            estimatedDriftUnits = 0f,
            lastTurn = if (resetStats) null else cur.lastTurn,
            lastSnappedStair = if (resetStats) null else cur.lastSnappedStair,
            trail = listOf(finalPos),
        )
    }

    /**
     * Устанавливает стартовый кабинет и автоматически калибрует ориентацию карты (`northOffsetDeg`)
     * по направлению выхода в коридор (или к первой точке активного маршрута [preferredNextPoint]).
     */
    fun setStartAtRoom(
        room: SchoolRoom,
        preferredNextPoint: MapPoint2D? = null,
        snapToCorridor: Boolean = true,
        resetStats: Boolean = true,
    ) {
        val floorPlan = mapConfig.floorByNumber(room.floor)
        val startPoint = if (snapToCorridor && floorPlan != null) {
            mapMatchToCorridors(room.center, floorPlan, headingDeg = null).matchedPoint
        } else {
            room.center
        }
        val exitHeading = if (floorPlan != null) {
            computeRoomCorridorExitHeadingDeg(
                room = room,
                floorPlan = floorPlan,
                preferredTarget = preferredNextPoint,
            )
        } else {
            _state.value.headingDeg
        }

        val cur = _state.value
        val newOffset = normalizeDegrees(exitHeading - cur.rawSensorHeadingDeg)
        turnDetector.reset()
        stepDetector.reset()

        _state.value = cur.copy(
            floor = room.floor,
            position = startPoint,
            rawDeadReckoningPosition = startPoint,
            headingDeg = exitHeading,
            northOffsetDeg = newOffset,
            stepCount = if (resetStats) 0 else cur.stepCount,
            distanceMeters = if (resetStats) 0f else cur.distanceMeters,
            estimatedDriftUnits = 0f,
            lastTurn = if (resetStats) null else cur.lastTurn,
            lastSnappedStair = if (resetStats) null else cur.lastSnappedStair,
            startRoomId = room.id,
            isCalibrated = true,
            statusText = "Старт: ${room.displayTitle} · курс ${exitHeading.toInt()}°",
            trail = listOf(startPoint),
        )
    }

    /**
     * Ручная калибровка ориентации карты: задаёт, какому азимуту на карте [desiredMapHeadingDeg]
     * соответствует текущее положение телефона.
     */
    fun calibrateHeadingToMapDirection(desiredMapHeadingDeg: Float) {
        val desired = normalizeDegrees(desiredMapHeadingDeg)
        val cur = _state.value
        val offset = normalizeDegrees(desired - cur.rawSensorHeadingDeg)
        turnDetector.reset()
        _state.value = cur.copy(
            headingDeg = desired,
            northOffsetDeg = offset,
            isCalibrated = true,
        )
    }

    /**
     * Прямая установка поправки севера карты `northOffsetDeg` (например, ползунком в UI).
     */
    fun setNorthOffsetDeg(offsetDeg: Float) {
        val normOffset = normalizeDegrees(offsetDeg)
        val cur = _state.value
        val newHeading = normalizeDegrees(cur.rawSensorHeadingDeg + normOffset)
        _state.value = cur.copy(
            northOffsetDeg = normOffset,
            headingDeg = newHeading,
            isCalibrated = true,
        )
    }

    /**
     * Подаёт новый отсчёт азимута от гироскопа / вектора вращения.
     * Выполняет круговое EMA-сглаживание, запускает [TurnDetector], и при детекции поворота
     * мягко привязывает позицию к ближайшему перекрёстку коридоров в радиусе 8 единиц,
     * полностью обнуляя накопленный дрейф акселерометра.
     */
    fun onHeadingSample(
        rawSensorHeadingDeg: Float,
        timestampMs: Long,
        source: HeadingSource = HeadingSource.GAME_ROTATION_VECTOR,
        applySmoothing: Boolean = true,
    ): TurnEvent? {
        if (!rawSensorHeadingDeg.isFinite()) return null
        val normRaw = normalizeDegrees(rawSensorHeadingDeg)
        smoothedRawHeadingDeg = if (!hasReceivedHeading || !applySmoothing) {
            hasReceivedHeading = true
            normRaw
        } else {
            smoothHeadingCircularDeg(
                previousDeg = smoothedRawHeadingDeg,
                newDeg = normRaw,
                alpha = config.headingSmoothingAlpha,
            )
        }

        val cur = _state.value
        val mapHeading = normalizeDegrees(smoothedRawHeadingDeg + cur.northOffsetDeg)
        val rawTurn = turnDetector.onHeading(mapHeading, timestampMs)

        if (rawTurn == null) {
            _state.value = cur.copy(
                rawSensorHeadingDeg = smoothedRawHeadingDeg,
                headingDeg = mapHeading,
                activeHeadingSource = source,
            )
            return null
        }

        // Детектирован поворот -> ищем ближайший перекрёсток коридоров в радиусе turnSnapRadiusUnits (8 ед.)
        val floorPlan = mapConfig.floorByNumber(cur.floor)
        val floorStairs = mapConfig.stairsOnFloor(cur.floor)
        val junction = if (floorPlan != null) {
            findNearestTurnSnapJunction(
                position = cur.position,
                floorPlan = floorPlan,
                floorStairs = floorStairs,
                turnType = rawTurn.type,
                maxRadiusUnits = config.turnSnapRadiusUnits,
            )
        } else {
            null
        }

        return if (junction != null) {
            val driftReset = distance2D(cur.position, junction.point)
            val snappedEvent = rawTurn.copy(
                snappedJunction = junction.point,
                driftResetUnits = driftReset,
            )
            val nextTrail = appendTrailPoint(cur.trail, junction.point)
            _state.value = cur.copy(
                position = junction.point,
                rawDeadReckoningPosition = junction.point,
                rawSensorHeadingDeg = smoothedRawHeadingDeg,
                headingDeg = mapHeading,
                estimatedDriftUnits = 0f,
                lastTurn = snappedEvent,
                activeHeadingSource = source,
                statusText = "${rawTurn.type.shortBadge} · дрейф обнулён на перекрёстке",
                trail = nextTrail,
            )
            snappedEvent
        } else {
            _state.value = cur.copy(
                rawSensorHeadingDeg = smoothedRawHeadingDeg,
                headingDeg = mapHeading,
                lastTurn = rawTurn,
                activeHeadingSource = source,
                statusText = rawTurn.type.shortBadge,
            )
            rawTurn
        }
    }

    /**
     * Подаёт сырой отсчёт акселерометра во встроенный детектор шагов.
     * Если зафиксирован шаг — автоматически продвигает позицию и делает Corridor Map-Matching.
     */
    fun onAccelerometerSample(
        ax: Float,
        ay: Float,
        az: Float,
        timestampMs: Long,
        isLinearAcceleration: Boolean = false,
    ): Boolean {
        val detected = stepDetector.onSample(
            ax = ax,
            ay = ay,
            az = az,
            timestampMs = timestampMs,
            isLinearAcceleration = isLinearAcceleration,
        )
        if (detected) {
            val source = if (isLinearAcceleration) {
                StepSource.LINEAR_ACCELERATION_PEAK
            } else {
                StepSource.ACCELEROMETER_PEAK
            }
            onStepDetected(timestampMs = timestampMs, count = 1, source = source)
        }
        return detected
    }

    /**
     * Регистрирует [count] шагов (от аппаратного `TYPE_STEP_DETECTOR` или программного детектора),
     * продвигает позицию по текущему курсу и проецирует её на ближайший сегмент коридора.
     */
    fun onStepDetected(
        timestampMs: Long,
        count: Int = 1,
        source: StepSource = StepSource.HARDWARE_STEP_DETECTOR,
    ): MapPoint2D {
        if (count <= 0) return _state.value.position
        val cur = _state.value
        val steppedRaw = advancePointBySteps(
            origin = cur.rawDeadReckoningPosition,
            steps = count,
            headingDeg = cur.headingDeg,
            strideLengthMeters = config.safeStrideLengthMeters,
            mapWidthMeters = config.safeMapWidthMeters,
        )

        val floorPlan = mapConfig.floorByNumber(cur.floor)
        val matched = if (floorPlan != null) {
            mapMatchToCorridors(
                rawPoint = steppedRaw,
                floorPlan = floorPlan,
                headingDeg = cur.headingDeg,
            ).matchedPoint
        } else {
            MapPoint2D(steppedRaw.x.coerceIn(0f, 100f), steppedRaw.y.coerceIn(0f, 100f))
        }

        // Частично подтягиваем внутренний DR-вектор к оси коридора, чтобы не копить
        // перпендикулярное смещение в стену, но сохраняем продольную инерцию шагов.
        val blendedRaw = MapPoint2D(
            x = steppedRaw.x + (matched.x - steppedRaw.x) * 0.65f,
            y = steppedRaw.y + (matched.y - steppedRaw.y) * 0.65f,
        )

        val addedMeters = count * config.safeStrideLengthMeters
        val addedDrift = count * config.stepLengthUnits * 0.08f
        val nextTrail = appendTrailPoint(cur.trail, matched)

        _state.value = cur.copy(
            position = matched,
            rawDeadReckoningPosition = blendedRaw,
            stepCount = cur.stepCount + count,
            distanceMeters = cur.distanceMeters + addedMeters,
            estimatedDriftUnits = (cur.estimatedDriftUnits + addedDrift).coerceAtMost(12f),
            activeStepSource = source,
            trail = nextTrail,
        )
        return matched
    }

    /**
     * Реакция на смену этажа по барометру:
     * автоматически находит ближайшую лестницу, соединяющую старый и новый этаж,
     * привязывает синюю точку к ней и обнуляет накопленный дрейф.
     */
    fun onBarometerFloorChanged(newFloor: Int): SchoolStair? {
        val cur = _state.value
        if (newFloor == cur.floor) return null
        val targetFloorPlan = mapConfig.floorByNumber(newFloor) ?: return null

        val stair = findNearestConnectingStair(
            map = mapConfig,
            currentPosition = cur.position,
            fromFloor = cur.floor,
            toFloor = newFloor,
        )

        val nextPos = if (stair != null) {
            stair.position
        } else {
            mapMatchToCorridors(cur.position, targetFloorPlan, cur.headingDeg).matchedPoint
        }

        _state.value = cur.copy(
            floor = newFloor,
            position = nextPos,
            rawDeadReckoningPosition = nextPos,
            estimatedDriftUnits = 0f,
            lastSnappedStair = stair,
            statusText = if (stair != null) {
                "Переход на $newFloor эт. · ${stair.label}"
            } else {
                "Переход на $newFloor эт."
            },
            trail = listOf(nextPos),
        )
        return stair
    }

    /**
     * Удобный мост от сырого давления барометра (гПа) + калибровки к [onBarometerFloorChanged].
     */
    fun onBarometerPressure(
        currentHpa: Float,
        calibration: BarometerCalibration,
    ): Int? {
        val available = mapConfig.availableFloors()
        if (available.isEmpty()) return null
        val estimated = estimateFloorFromPressure(
            currentHpa = currentHpa,
            refHpa = calibration.refPressureHpa,
            refFloor = calibration.refFloor,
            floorHeightMeters = mapConfig.floorHeightMeters,
            availableFloors = available,
        )
        if (estimated != _state.value.floor) {
            onBarometerFloorChanged(estimated)
        }
        return estimated
    }

    /**
     * Опциональная коррекция по GPS-якорю (ТОЛЬКО при открытой карте и хорошей точности `< 15 м`).
     * Внутри здания при плохой точности (`> 20 м` или нет сигнала) полностью игнорируется в пользу PDR!
     */
    fun onGpsFix(
        lat: Double,
        lon: Double,
        accuracyMeters: Float,
        isInitialFix: Boolean = false,
    ): GpsAnchorUpdateResult {
        val anchor = config.gpsAnchor ?: return GpsAnchorUpdateResult(
            applied = false,
            reason = "GPS-якорь не задан на карте",
            accuracyMeters = accuracyMeters,
        )
        if (!lat.isFinite() || !lon.isFinite() || !accuracyMeters.isFinite() || accuracyMeters <= 0f) {
            return GpsAnchorUpdateResult(
                applied = false,
                reason = "Некорректные данные GPS",
                accuracyMeters = accuracyMeters,
            )
        }
        if (accuracyMeters > anchor.rejectAccuracyMeters) {
            return GpsAnchorUpdateResult(
                applied = false,
                reason = String.format(
                    Locale.US,
                    "Точность GPS %.0f м > %.0f м — используется только PDR",
                    accuracyMeters,
                    anchor.rejectAccuracyMeters,
                ),
                accuracyMeters = accuracyMeters,
            )
        }
        if (accuracyMeters >= anchor.maxApplyAccuracyMeters) {
            return GpsAnchorUpdateResult(
                applied = false,
                reason = String.format(
                    Locale.US,
                    "Точность GPS %.1f м (нужно < %.0f м)",
                    accuracyMeters,
                    anchor.maxApplyAccuracyMeters,
                ),
                accuracyMeters = accuracyMeters,
            )
        }

        val gpsPoint = gpsToMapPoint(
            lat = lat,
            lon = lon,
            anchor = anchor,
            mapWidthMeters = config.safeMapWidthMeters,
        )
        if (gpsPoint.x < -10f || gpsPoint.x > 110f || gpsPoint.y < -10f || gpsPoint.y > 110f) {
            return GpsAnchorUpdateResult(
                applied = false,
                reason = "GPS вне территории школы",
                accuracyMeters = accuracyMeters,
            )
        }

        val cur = _state.value
        val targetFloor = if (isInitialFix && cur.stepCount == 0 && mapConfig.floorByNumber(anchor.anchorFloor) != null) {
            anchor.anchorFloor
        } else {
            cur.floor
        }
        val blendWeight = if (isInitialFix && cur.stepCount == 0) {
            0.70f
        } else {
            (1f - accuracyMeters / anchor.maxApplyAccuracyMeters).coerceIn(0.15f, 0.45f)
        }

        val blended = MapPoint2D(
            x = cur.position.x + (gpsPoint.x - cur.position.x) * blendWeight,
            y = cur.position.y + (gpsPoint.y - cur.position.y) * blendWeight,
        )
        val floorPlan = mapConfig.floorByNumber(targetFloor)
        val matched = if (floorPlan != null) {
            mapMatchToCorridors(blended, floorPlan, cur.headingDeg).matchedPoint
        } else {
            MapPoint2D(blended.x.coerceIn(0f, 100f), blended.y.coerceIn(0f, 100f))
        }

        _state.value = cur.copy(
            floor = targetFloor,
            position = matched,
            rawDeadReckoningPosition = matched,
            estimatedDriftUnits = (cur.estimatedDriftUnits * (1f - blendWeight)).coerceAtLeast(0f),
            lastGpsAccuracyMeters = accuracyMeters,
            statusText = String.format(Locale.US, "GPS-якорь (±%.0f м) + PDR", accuracyMeters),
            trail = appendTrailPoint(cur.trail, matched),
        )

        return GpsAnchorUpdateResult(
            applied = true,
            reason = "Позиция мягко скорректирована по GPS",
            correctedPoint = matched,
            accuracyMeters = accuracyMeters,
        )
    }

    private fun appendTrailPoint(trail: List<MapPoint2D>, pt: MapPoint2D): List<MapPoint2D> {
        val last = trail.lastOrNull()
        if (last != null && distance2D(last, pt) < 0.25f) return trail
        val next = trail + pt
        return if (next.size > MAX_TRAIL_POINTS) next.takeLast(MAX_TRAIL_POINTS) else next
    }

    companion object {
        private const val MAX_TRAIL_POINTS = 80
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Android SensorManager (+ опциональный foreground GPS) контроллер
// ═══════════════════════════════════════════════════════════════════════════════

/**
 * Проверяет доступность датчиков движения, ориентации и барометра на Android-устройстве.
 */
fun detectSensorCapabilities(context: Context?): SensorCapabilities {
    if (context == null) {
        return SensorCapabilities(
            hasStepDetector = false,
            hasAccelerometer = false,
            hasGyroOrRotation = false,
            hasBarometer = false,
        )
    }
    return runCatching {
        val appCtx = context.applicationContext
        val sm = appCtx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasStepSensor = sm?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null
        val canUseHardwareStep = hasStepSensor && (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(
                    appCtx,
                    Manifest.permission.ACTIVITY_RECOGNITION,
                ) == PackageManager.PERMISSION_GRANTED
            )
        val hasAccel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        val hasLinAccel = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null
        val hasGameRot = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null
        val hasRot = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
        val hasGyro = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val hasBaro = sm?.getDefaultSensor(Sensor.TYPE_PRESSURE) != null
        val hasFineGps = ContextCompat.checkSelfPermission(
            appCtx,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

        SensorCapabilities(
            hasStepDetector = canUseHardwareStep,
            hasAccelerometer = hasAccel,
            hasGyroOrRotation = hasGameRot || hasRot || hasGyro,
            hasBarometer = hasBaro,
            hasLinearAcceleration = hasLinAccel,
            hasRotationVector = hasGameRot || hasRot,
            hasGpsPermission = hasFineGps,
        )
    }.getOrElse {
        SensorCapabilities(
            hasStepDetector = false,
            hasAccelerometer = false,
            hasGyroOrRotation = false,
            hasBarometer = false,
        )
    }
}

/**
 * Android-контроллер, связывающий [SensorManager] (+ опционально foreground-only [LocationManager]
 * при открытой карте и наличии разрешения) с чистым математическим движком [SchoolIndoorPdrEngine].
 */
class SchoolIndoorPdrController(
    context: Context,
    initialMap: SchoolMapConfig,
    initialConfig: PdrConfig = PdrConfig(),
) : SensorEventListener {

    private val appContext: Context = context.applicationContext
    private val sensorManager: SensorManager? = runCatching {
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }.getOrNull()
    private val locationManager: LocationManager? = runCatching {
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }.getOrNull()

    private val capabilities: SensorCapabilities = detectSensorCapabilities(appContext)
    val engine: SchoolIndoorPdrEngine = SchoolIndoorPdrEngine(
        initialMap = initialMap,
        initialConfig = initialConfig,
        initialCapabilities = capabilities,
    )
    val state: StateFlow<IndoorPdrState> = engine.state

    private val lock = Any()
    private val rotationMatrix = FloatArray(9)

    private var activeStepSensorType: Int? = null
    private var activeHeadingSensorType: Int? = null
    private var lastGyroTimestampNs: Long = -1L
    private var integratedGyroYawDeg: Float = 0f
    private var gpsListenerRegistered: Boolean = false
    private var receivedFirstGpsFix: Boolean = false

    private val gpsLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            synchronized(lock) {
                if (!engine.state.value.isTracking) return
                val isFirst = !receivedFirstGpsFix
                val result = engine.onGpsFix(
                    lat = location.latitude,
                    lon = location.longitude,
                    accuracyMeters = location.accuracy,
                    isInitialFix = isFirst,
                )
                if (result.applied) {
                    receivedFirstGpsFix = true
                }
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    fun updateMapConfig(mapConfig: SchoolMapConfig) {
        synchronized(lock) {
            engine.updateMapConfig(mapConfig)
        }
    }

    fun updateConfig(config: PdrConfig) {
        synchronized(lock) {
            engine.updateConfig(config)
        }
    }

    fun setStartAtRoom(
        room: SchoolRoom,
        preferredNextPoint: MapPoint2D? = null,
        snapToCorridor: Boolean = true,
        resetStats: Boolean = true,
    ) {
        synchronized(lock) {
            engine.setStartAtRoom(
                room = room,
                preferredNextPoint = preferredNextPoint,
                snapToCorridor = snapToCorridor,
                resetStats = resetStats,
            )
        }
    }

    fun calibrateHeadingToMapDirection(desiredMapHeadingDeg: Float) {
        synchronized(lock) {
            engine.calibrateHeadingToMapDirection(desiredMapHeadingDeg)
        }
    }

    fun setNorthOffsetDeg(offsetDeg: Float) {
        synchronized(lock) {
            engine.setNorthOffsetDeg(offsetDeg)
        }
    }

    /**
     * Получает смену этажа от существующего [SchoolBarometerFloorDetector] без дублирования подписки.
     */
    fun onExternalBarometerFloor(estimatedFloor: Int) {
        synchronized(lock) {
            if (!engine.state.value.isTracking) return
            engine.onBarometerFloorChanged(estimatedFloor)
        }
    }

    /**
     * Запускает живую внутреннюю навигацию (только пока открыт экран карты).
     */
    fun start() {
        synchronized(lock) {
            val refreshedCaps = detectSensorCapabilities(appContext)
            engine.updateCapabilities(refreshedCaps)
            stopInternal(updateTrackingState = false)

            val sm = sensorManager
            if (sm != null) {
                registerStepSensor(sm, refreshedCaps)
                registerHeadingSensor(sm)
            }
            registerOptionalForegroundGps(refreshedCaps)
            engine.setTracking(true)
        }
    }

    /**
     * Немедленно останавливает все датчики и опциональный foreground GPS.
     */
    fun stop() {
        synchronized(lock) {
            stopInternal(updateTrackingState = true)
        }
    }

    private fun stopInternal(updateTrackingState: Boolean) {
        runCatching {
            sensorManager?.unregisterListener(this)
        }
        if (gpsListenerRegistered) {
            runCatching {
                locationManager?.removeUpdates(gpsLocationListener)
            }
            gpsListenerRegistered = false
        }
        activeStepSensorType = null
        activeHeadingSensorType = null
        lastGyroTimestampNs = -1L
        receivedFirstGpsFix = false
        if (updateTrackingState) {
            engine.setTracking(false)
        }
    }

    private fun registerStepSensor(sm: SensorManager, caps: SensorCapabilities) {
        // 1. Приоритет: аппаратный Sensor.TYPE_STEP_DETECTOR (если доступно разрешение на API 29+)
        if (caps.hasStepDetector) {
            val stepSensor = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            if (stepSensor != null) {
                val ok = runCatching {
                    sm.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_GAME)
                }.getOrDefault(false)
                if (ok) {
                    activeStepSensorType = Sensor.TYPE_STEP_DETECTOR
                    return
                }
            }
        }

        // 2. Фоллбек №1: сырой акселерометр (с выделением вертикали по гравитации — самый стабильный против двойного счёта)
        val accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accelSensor != null) {
            val ok = runCatching {
                sm.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_GAME)
            }.getOrDefault(false)
            if (ok) {
                activeStepSensorType = Sensor.TYPE_ACCELEROMETER
                return
            }
        }

        // 3. Фоллбек №2: линейный акселерометр
        val linearSensor = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        if (linearSensor != null) {
            val ok = runCatching {
                sm.registerListener(this, linearSensor, SensorManager.SENSOR_DELAY_GAME)
            }.getOrDefault(false)
            if (ok) {
                activeStepSensorType = Sensor.TYPE_LINEAR_ACCELERATION
            }
        }
    }

    private fun registerHeadingSensor(sm: SensorManager) {
        // 1. Приоритет: TYPE_GAME_ROTATION_VECTOR (не подвержен магнитным наводкам арматуры в здании!)
        val gameRot = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        if (gameRot != null) {
            val ok = runCatching {
                sm.registerListener(this, gameRot, SensorManager.SENSOR_DELAY_GAME)
            }.getOrDefault(false)
            if (ok) {
                activeHeadingSensorType = Sensor.TYPE_GAME_ROTATION_VECTOR
                return
            }
        }

        // 2. Фоллбек №1: TYPE_ROTATION_VECTOR
        val rotVec = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (rotVec != null) {
            val ok = runCatching {
                sm.registerListener(this, rotVec, SensorManager.SENSOR_DELAY_GAME)
            }.getOrDefault(false)
            if (ok) {
                activeHeadingSensorType = Sensor.TYPE_ROTATION_VECTOR
                return
            }
        }

        // 3. Фоллбек №2: интегрирование TYPE_GYROSCOPE по оси Z
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (gyro != null) {
            val ok = runCatching {
                sm.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME)
            }.getOrDefault(false)
            if (ok) {
                activeHeadingSensorType = Sensor.TYPE_GYROSCOPE
                lastGyroTimestampNs = -1L
                integratedGyroYawDeg = engine.state.value.rawSensorHeadingDeg
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerOptionalForegroundGps(caps: SensorCapabilities) {
        // Строго БЕЗ фонового GPS: слушаем только при наличии якоря на карте И выданного разрешения
        if (engine.currentConfig().gpsAnchor == null || !caps.hasGpsPermission) return
        val lm = locationManager ?: return
        runCatching {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    2_000L,
                    1.0f,
                    gpsLocationListener,
                    Looper.getMainLooper(),
                )
                gpsListenerRegistered = true
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        val sensorType = event.sensor?.type ?: return
        val values = event.values ?: return
        val timestampMs = if (event.timestamp > 0L) {
            event.timestamp / 1_000_000L
        } else {
            System.currentTimeMillis()
        }

        synchronized(lock) {
            if (!engine.state.value.isTracking) return

            when (sensorType) {
                Sensor.TYPE_STEP_DETECTOR -> {
                    if (activeStepSensorType == Sensor.TYPE_STEP_DETECTOR) {
                        val steps = values.firstOrNull()?.toInt()?.coerceAtLeast(1) ?: 1
                        engine.onStepDetected(
                            timestampMs = timestampMs,
                            count = steps,
                            source = StepSource.HARDWARE_STEP_DETECTOR,
                        )
                    }
                }

                Sensor.TYPE_ACCELEROMETER -> {
                    if (activeStepSensorType == Sensor.TYPE_ACCELEROMETER && values.size >= 3) {
                        engine.onAccelerometerSample(
                            ax = values[0],
                            ay = values[1],
                            az = values[2],
                            timestampMs = timestampMs,
                            isLinearAcceleration = false,
                        )
                    }
                }

                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    if (activeStepSensorType == Sensor.TYPE_LINEAR_ACCELERATION && values.size >= 3) {
                        engine.onAccelerometerSample(
                            ax = values[0],
                            ay = values[1],
                            az = values[2],
                            timestampMs = timestampMs,
                            isLinearAcceleration = true,
                        )
                    }
                }

                Sensor.TYPE_GAME_ROTATION_VECTOR,
                Sensor.TYPE_ROTATION_VECTOR,
                -> {
                    if (activeHeadingSensorType == sensorType && values.size >= 3) {
                        runCatching {
                            SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
                        }
                        val heading = extractGimbalSafeHeadingFromRotationMatrix(rotationMatrix) ?: return
                        val source = if (sensorType == Sensor.TYPE_GAME_ROTATION_VECTOR) {
                            HeadingSource.GAME_ROTATION_VECTOR
                        } else {
                            HeadingSource.ROTATION_VECTOR
                        }
                        engine.onHeadingSample(
                            rawSensorHeadingDeg = heading,
                            timestampMs = timestampMs,
                            source = source,
                            applySmoothing = true,
                        )
                    }
                }

                Sensor.TYPE_GYROSCOPE -> {
                    if (activeHeadingSensorType == Sensor.TYPE_GYROSCOPE && values.size >= 3) {
                        val gyroZ = values[2]
                        if (lastGyroTimestampNs > 0L && gyroZ.isFinite()) {
                            val dtSec = (event.timestamp - lastGyroTimestampNs) / 1_000_000_000.0
                            if (dtSec in 0.001..0.25 && abs(gyroZ) > 0.015f) {
                                // Правая СК Android: поворот направо (по часовой) => gyroZ < 0
                                val deltaDeg = -Math.toDegrees(gyroZ.toDouble() * dtSec).toFloat()
                                integratedGyroYawDeg = normalizeDegrees(integratedGyroYawDeg + deltaDeg)
                                engine.onHeadingSample(
                                    rawSensorHeadingDeg = integratedGyroYawDeg,
                                    timestampMs = timestampMs,
                                    source = HeadingSource.GYROSCOPE_INTEGRATION,
                                    applySmoothing = true,
                                )
                            }
                        }
                        lastGyroTimestampNs = event.timestamp
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

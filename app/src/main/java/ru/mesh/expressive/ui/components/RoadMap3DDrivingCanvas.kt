package ru.mesh.expressive.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.ui.theme.LocalIsDarkTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Выбор стилизованного транспорта для 3D-дороги расписания дня.
 */
enum class RoadVehicleStyle(val id: String, val title: String, val emoji: String) {
    SPORTS_CAR("car", "Спорткар", "🏎️"),
    CYBER_TRUCK("cyber", "Кибер-авто", "🚙"),
    SPACESHIP("ship", "Космолёт", "🚀"),
    UFO("ufo", "НЛО", "🛸");

    companion object {
        fun fromId(id: String?): RoadVehicleStyle =
            values().firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SPORTS_CAR
    }
}

/**
 * Чистая JVM-математика для 3D-перспективы дороги и прогресса учебного дня.
 */
object RoadMap3DMath {

    private const val PERSPECTIVE_K = 2.4f

    /**
     * Разбирает строку времени вида "08:30", "8:30" или "08:30:00" в минуты с полуночи.
     */
    fun parseTimeToMinutes(time: String): Int? {
        val cleaned = time.trim()
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split(":")
        if (parts.size < 2) return null
        val hour = parts[0].trim().toIntOrNull() ?: return null
        val minute = parts[1].trim().toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    /**
     * Вычисляет прогресс дня по урокам в диапазоне 0f..1f.
     * - 0f до начала первого урока (или если список пуст)
     * - 1f после окончания последнего урока
     * - Линейная интерполяция между началом первого и окончанием последнего урока
     */
    fun computeDayRoadProgress(lessons: List<LessonScheduleItem>, nowMinutes: Int): Float {
        if (lessons.isEmpty()) return 0f

        val activeLessons = lessons.filterNot { it.isCanceled }.ifEmpty { lessons }
        val intervals = activeLessons.mapNotNull { lesson ->
            val start = parseTimeToMinutes(lesson.startTime) ?: return@mapNotNull null
            val rawEnd = parseTimeToMinutes(lesson.endTime)
            val end = if (rawEnd != null && rawEnd > start) rawEnd else start + 45
            start to end
        }

        if (intervals.isEmpty()) {
            val ongoingIdx = activeLessons.indexOfFirst { it.isOngoing }
            return if (ongoingIdx >= 0) {
                ((ongoingIdx + 0.5f) / activeLessons.size.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
        }

        val firstStart = intervals.minOf { it.first }
        val lastEnd = intervals.maxOf { it.second }
        if (nowMinutes <= firstStart) return 0f
        if (nowMinutes >= lastEnd) return 1f
        if (lastEnd <= firstStart) return 1f

        return ((nowMinutes - firstStart).toFloat() / (lastEnd - firstStart).toFloat())
            .coerceIn(0f, 1f)
    }

    /**
     * Нелинейный коэффициент перспективного сокращения (1/depth) на отрезке [0f, 1f]:
     * 0f = горизонт (далеко), 1f = передний план (рядом с камерой).
     */
    fun perspectiveFactor(zNorm: Float): Float {
        val t = zNorm.coerceIn(0f, 1f)
        return t / (1f + PERSPECTIVE_K * (1f - t))
    }

    /**
     * Проецирует нормализованную глубину [zNorm] (0f — горизонт, 1f — низ экрана)
     * в экранную координату Y между [horizonY] и [bottomY].
     */
    fun projectPerspectiveY(zNorm: Float, horizonY: Float, bottomY: Float): Float {
        val p = perspectiveFactor(zNorm)
        return horizonY + (bottomY - horizonY) * p
    }

    /**
     * Проецирует половину ширины дороги на глубине [zNorm] между [topHalfW] на горизонте
     * и [bottomHalfW] на переднем плане, сохраняя прямые перспективные границы трассы.
     */
    fun projectRoadHalfWidth(zNorm: Float, topHalfW: Float, bottomHalfW: Float): Float {
        val p = perspectiveFactor(zNorm)
        return topHalfW + (bottomHalfW - topHalfW) * p
    }

    /**
     * Положение чекпоинта урока на дороге (первый урок ближе к старту внизу, последний — у горизонта).
     */
    fun computeCheckpointZ(index: Int, totalCount: Int): Float {
        if (totalCount <= 1) return 0.54f
        val frac = (index.toFloat() / (totalCount - 1).toFloat()).coerceIn(0f, 1f)
        return (0.80f - frac * 0.56f).coerceIn(0.18f, 0.86f)
    }

    /**
     * Положение транспорта на 3D-дороге в зависимости от прогресса дня [dayProgress].
     */
    fun computeVehicleZ(dayProgress: Float): Float {
        val p = dayProgress.coerceIn(0f, 1f)
        return 0.86f - p * 0.52f
    }
}

private enum class CheckpointPhase {
    DONE,
    ACTIVE,
    UPCOMING,
    CANCELED
}

private fun resolveCheckpointPhase(
    lesson: LessonScheduleItem,
    nowMinutes: Int
): CheckpointPhase {
    if (lesson.isCanceled) return CheckpointPhase.CANCELED
    if (lesson.isOngoing) return CheckpointPhase.ACTIVE
    val start = RoadMap3DMath.parseTimeToMinutes(lesson.startTime)
    val end = RoadMap3DMath.parseTimeToMinutes(lesson.endTime)
    if (start != null) {
        val effectiveEnd = if (end != null && end > start) end else start + 45
        return when {
            nowMinutes >= effectiveEnd -> CheckpointPhase.DONE
            nowMinutes in start until effectiveEnd -> CheckpointPhase.ACTIVE
            else -> CheckpointPhase.UPCOMING
        }
    }
    return CheckpointPhase.UPCOMING
}

/**
 * Интерактивная 3D-дорога дня с эффектом перспективы, сиянием Авроры,
 * реакцией на гироскоп, стилизованным транспортом, турбо-ускорением по нажатию
 * и чекпоинтами каждого урока.
 */
@Composable
fun RoadMap3DDrivingCanvas(
    lessons: List<LessonScheduleItem>,
    nowMinutes: Int,
    vehicle: RoadVehicleStyle,
    onSelectVehicle: (RoadVehicleStyle) -> Unit,
    onLessonClick: (LessonScheduleItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val haptics = rememberExpressiveHaptics()
    val motion = rememberExpressiveMotion()
    val scope = rememberCoroutineScope()
    val gyroTilt by rememberGyroscopeTilt(enabled = true)

    val dayProgress = remember(lessons, nowMinutes) {
        RoadMap3DMath.computeDayRoadProgress(lessons, nowMinutes)
    }
    val smoothProgress by animateFloatAsState(
        targetValue = dayProgress,
        animationSpec = motion.spatialDefault(),
        label = "roadDayProgress"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "road3dInfinite")
    val baseRoadScroll by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "roadScroll"
    )
    val auroraPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "auroraPhase"
    )
    val suspensionPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 720, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "suspensionPhase"
    )

    val turboBoost = remember { Animatable(0f) }
    val turboExtraScroll = remember { Animatable(0f) }
    val effectiveScroll = (baseRoadScroll + turboExtraScroll.value) % 1f
    val turboValue = turboBoost.value

    val triggerTurbo: () -> Unit = {
        haptics.confirm()
        scope.launch {
            turboBoost.snapTo(1f)
            turboBoost.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 950, easing = FastOutSlowInEasing)
            )
        }
        scope.launch {
            val current = turboExtraScroll.value
            turboExtraScroll.animateTo(
                targetValue = current + 2.6f,
                animationSpec = tween(durationMillis = 950, easing = FastOutSlowInEasing)
            )
        }
    }

    val activeLesson = remember(lessons, nowMinutes) {
        lessons.firstOrNull { resolveCheckpointPhase(it, nowMinutes) == CheckpointPhase.ACTIVE }
            ?: lessons.firstOrNull { resolveCheckpointPhase(it, nowMinutes) == CheckpointPhase.UPCOMING }
    }

    val statusText = remember(lessons, activeLesson, dayProgress, nowMinutes) {
        when {
            lessons.isEmpty() -> "Свободная трасса • уроков нет"
            activeLesson != null && resolveCheckpointPhase(activeLesson, nowMinutes) == CheckpointPhase.ACTIVE ->
                "Сейчас: ${activeLesson.subject}"
            activeLesson != null ->
                "Далее: ${activeLesson.subject}"
            dayProgress >= 0.99f ->
                "Финиш дня достигнут!"
            else ->
                "Маршрут готов к старту"
        }
    }

    val containerBg = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val containerBorder = if (isDark) {
        Color(0xFF38BDF8).copy(alpha = 0.30f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = containerBg,
        border = BorderStroke(1.dp, containerBorder),
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 3D-окно трассы с горизонтом Авроры и интерактивным транспортом
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(276.dp)
                    .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                    .clipToBounds()
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { triggerTurbo() })
                    }
            ) {
                val density = LocalDensity.current
                val maxWpx = with(density) { maxWidth.toPx() }
                val maxHpx = with(density) { maxHeight.toPx() }
                val horizonY = maxHpx * (0.37f + gyroTilt.pitchNorm * 0.045f)
                val vanishX = maxWpx * (0.5f + gyroTilt.rollNorm * 0.095f)
                val topHalfW = maxWpx * 0.052f
                val bottomHalfW = maxWpx * 0.44f
                val bottomY = maxHpx

                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (size.width <= 1f || size.height <= 1f) return@Canvas

                    drawAuroraSkyAndSunset(
                        horizonY = horizonY,
                        vanishX = vanishX,
                        auroraPhase = auroraPhase,
                        gyroRoll = gyroTilt.rollNorm,
                        turbo = turboValue
                    )

                    drawPerspectiveTerrainAndHighway(
                        horizonY = horizonY,
                        bottomY = bottomY,
                        vanishX = vanishX,
                        topHalfW = topHalfW,
                        bottomHalfW = bottomHalfW,
                        scrollPhase = effectiveScroll,
                        turbo = turboValue
                    )

                    // Светящиеся чекпоинт-пилоны уроков вдоль трассы
                    lessons.forEachIndexed { idx, lesson ->
                        val z = RoadMap3DMath.computeCheckpointZ(idx, lessons.size)
                        val phase = resolveCheckpointPhase(lesson, nowMinutes)
                        val side = if (idx % 2 == 0) -1f else 1f
                        drawRoadCheckpointBeacon(
                            zNorm = z,
                            side = side,
                            phase = phase,
                            horizonY = horizonY,
                            bottomY = bottomY,
                            vanishX = vanishX,
                            topHalfW = topHalfW,
                            bottomHalfW = bottomHalfW,
                            pulsePhase = auroraPhase + idx * 0.7f
                        )
                    }

                    // Транспорт на 3D-трассе в точке progress + фары + турбо-эффект
                    val vehicleZ = RoadMap3DMath.computeVehicleZ(smoothProgress)
                    val vehicleY = RoadMap3DMath.projectPerspectiveY(vehicleZ, horizonY, bottomY)
                    val vehicleRoadHalfW = RoadMap3DMath.projectRoadHalfWidth(vehicleZ, topHalfW, bottomHalfW)
                    val laneDrift = gyroTilt.rollNorm * vehicleRoadHalfW * 0.24f
                    val vehicleX = vanishX + (size.width * 0.5f - vanishX) * RoadMap3DMath.perspectiveFactor(vehicleZ) + laneDrift
                    val scale = 0.42f + 0.68f * RoadMap3DMath.perspectiveFactor(vehicleZ)
                    val bounceAmplitude = if (vehicle == RoadVehicleStyle.UFO || vehicle == RoadVehicleStyle.SPACESHIP) {
                        5.5f * scale
                    } else {
                        (2.2f + turboValue * 2.0f) * scale
                    }
                    val bounceY = sin(suspensionPhase) * bounceAmplitude

                    drawHeadlightsCone(
                        vehicleX = vehicleX,
                        vehicleY = vehicleY + bounceY,
                        horizonY = horizonY,
                        vanishX = vanishX,
                        scale = scale,
                        vehicle = vehicle,
                        turbo = turboValue
                    )

                    drawStylizedVehicle(
                        vehicle = vehicle,
                        cx = vehicleX,
                        cy = vehicleY + bounceY,
                        scale = scale,
                        pulsePhase = suspensionPhase,
                        turbo = turboValue
                    )

                    if (turboValue > 0.03f) {
                        drawTurboWarpLines(
                            vanishX = vanishX,
                            horizonY = horizonY,
                            turbo = turboValue,
                            scrollPhase = effectiveScroll
                        )
                    }
                }

                // Интерактивные светящиеся пилюли-чекпоинты уроков прямо вдоль 3D-трассы
                val roadOverlayIndices = remember(lessons, nowMinutes) {
                    selectOverlayCheckpointIndices(lessons, nowMinutes, maxVisible = 4)
                }
                if (maxWpx > 1f && maxHpx > 1f) {
                    val pillWidthPx = with(density) { 126.dp.toPx() }
                    val pillHeightPx = with(density) { 28.dp.toPx() }
                    val edgeMarginPx = with(density) { 8.dp.toPx() }
                    val minYPx = with(density) { 46.dp.toPx() }
                    val maxYPx = (maxHpx - pillHeightPx - with(density) { 32.dp.toPx() }).coerceAtLeast(minYPx)

                    roadOverlayIndices.forEach { idx ->
                        val lesson = lessons[idx]
                        val z = RoadMap3DMath.computeCheckpointZ(idx, lessons.size)
                        val yPx = RoadMap3DMath.projectPerspectiveY(z, horizonY, bottomY)
                        val roadHalfW = RoadMap3DMath.projectRoadHalfWidth(z, topHalfW, bottomHalfW)
                        val roadCenterX = vanishX + (maxWpx * 0.5f - vanishX) * RoadMap3DMath.perspectiveFactor(z)
                        val isLeft = idx % 2 == 0
                        val phase = resolveCheckpointPhase(lesson, nowMinutes)

                        val rawX = if (isLeft) {
                            roadCenterX - roadHalfW - pillWidthPx * 0.72f
                        } else {
                            roadCenterX + roadHalfW - pillWidthPx * 0.28f
                        }
                        val clampedX = rawX.coerceIn(
                            edgeMarginPx,
                            (maxWpx - pillWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                        )
                        val clampedY = (yPx - pillHeightPx * 0.55f).coerceIn(minYPx, maxYPx)

                        RoadCheckpointFloatingPill(
                            lesson = lesson,
                            phase = phase,
                            onClick = {
                                haptics.tap()
                                onLessonClick(lesson)
                            },
                            modifier = Modifier.offset {
                                IntOffset(clampedX.roundToInt(), clampedY.roundToInt())
                            }
                        )
                    }
                }

                // Верхний HUD внутри 3D-окна
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xAA0B1026),
                        border = BorderStroke(1.dp, Color(0x5538BDF8))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Route,
                                contentDescription = null,
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Трасса дня • ${(smoothProgress * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = triggerTurbo),
                        shape = RoundedCornerShape(50),
                        color = if (turboValue > 0.12f) Color(0xDDFF2E63) else Color(0xAA161233),
                        border = BorderStroke(
                            1.dp,
                            if (turboValue > 0.12f) Color(0xFFFDE047) else Color(0x66C084FC)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = "Турбо",
                                tint = if (turboValue > 0.12f) Color(0xFFFDE047) else Color(0xFFE879F9),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (turboValue > 0.12f) "ТУРБО!" else "Тап = турбо",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Нижняя строка статуса внутри вьюпорта
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp, start = 12.dp, end = 12.dp),
                    shape = RoundedCornerShape(50),
                    color = Color(0x99090D1F),
                    border = BorderStroke(0.8.dp, Color(0x44FFFFFF))
                ) {
                    Text(
                        text = "${vehicle.emoji} $statusText",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFE2E8F0),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Компактная полоса чекпоинтов уроков и переключатель транспорта под 3D-окном
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (lessons.isEmpty()) {
                    Text(
                        text = "На сегодня уроков нет — можно устроить свободный заезд!",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        lessons.forEach { lesson ->
                            val phase = resolveCheckpointPhase(lesson, nowMinutes)
                            val interactionSource = remember { MutableInteractionSource() }
                            val accent = when (phase) {
                                CheckpointPhase.DONE -> Color(0xFF10B981)
                                CheckpointPhase.ACTIVE -> Color(0xFF38BDF8)
                                CheckpointPhase.UPCOMING -> MaterialTheme.colorScheme.primary
                                CheckpointPhase.CANCELED -> MaterialTheme.colorScheme.error
                            }
                            val pillBg = when (phase) {
                                CheckpointPhase.ACTIVE -> accent.copy(alpha = if (isDark) 0.24f else 0.16f)
                                CheckpointPhase.DONE -> accent.copy(alpha = if (isDark) 0.16f else 0.10f)
                                CheckpointPhase.CANCELED -> accent.copy(alpha = 0.10f)
                                CheckpointPhase.UPCOMING -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)
                            }

                            Surface(
                                modifier = Modifier
                                    .expressivePressMotion(
                                        interactionSource = interactionSource,
                                        pressedScale = 0.94f,
                                        hapticOnRelease = true
                                    )
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(
                                        interactionSource = interactionSource,
                                        indication = null
                                    ) {
                                        onLessonClick(lesson)
                                    },
                                shape = RoundedCornerShape(14.dp),
                                color = pillBg,
                                border = BorderStroke(
                                    width = if (phase == CheckpointPhase.ACTIVE) 1.5.dp else 1.dp,
                                    color = if (phase == CheckpointPhase.ACTIVE) {
                                        accent
                                    } else {
                                        accent.copy(alpha = 0.35f)
                                    }
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (phase == CheckpointPhase.DONE) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(accent)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "${lesson.lessonNumber}. ${lesson.subject}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (phase == CheckpointPhase.ACTIVE) FontWeight.Bold else FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 148.dp)
                                        )
                                        if (lesson.startTime.isNotBlank()) {
                                            Text(
                                                text = if (lesson.room.isNotBlank()) {
                                                    "${lesson.startTime} • ${lesson.room}"
                                                } else {
                                                    lesson.startTime
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Переключатель транспорта
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoadVehicleStyle.values().forEach { style ->
                        val selected = style == vehicle
                        val bgColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
                            },
                            animationSpec = motion.effectsFast(),
                            label = "vehicleBg_${style.id}"
                        )
                        val borderColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            },
                            animationSpec = motion.effectsFast(),
                            label = "vehicleBorder_${style.id}"
                        )
                        val interactionSource = remember { MutableInteractionSource() }

                        Surface(
                            modifier = Modifier
                                .expressivePressMotion(
                                    interactionSource = interactionSource,
                                    pressedScale = 0.94f
                                )
                                .clip(RoundedCornerShape(50))
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null
                                ) {
                                    haptics.tabSwitch()
                                    onSelectVehicle(style)
                                },
                            shape = RoundedCornerShape(50),
                            color = bgColor,
                            border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(text = style.emoji, fontSize = 13.sp)
                                Text(
                                    text = style.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoadCheckpointFloatingPill(
    lesson: LessonScheduleItem,
    phase: CheckpointPhase,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glowColor = when (phase) {
        CheckpointPhase.DONE -> Color(0xFF34D399)
        CheckpointPhase.ACTIVE -> Color(0xFF38BDF8)
        CheckpointPhase.UPCOMING -> Color(0xFFC084FC)
        CheckpointPhase.CANCELED -> Color(0xFFFB7185)
    }
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        modifier = modifier
            .widthIn(max = 134.dp)
            .expressivePressMotion(
                interactionSource = interactionSource,
                pressedScale = 0.93f
            )
            .clip(RoundedCornerShape(50))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(50),
        color = Color(0xCC0D1229),
        border = BorderStroke(
            width = if (phase == CheckpointPhase.ACTIVE) 1.4.dp else 0.9.dp,
            color = glowColor.copy(alpha = if (phase == CheckpointPhase.ACTIVE) 0.95f else 0.65f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(glowColor)
            )
            Text(
                text = "${lesson.lessonNumber}. ${lesson.subject}",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = if (phase == CheckpointPhase.ACTIVE) FontWeight.Bold else FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun selectOverlayCheckpointIndices(
    lessons: List<LessonScheduleItem>,
    nowMinutes: Int,
    maxVisible: Int
): List<Int> {
    if (lessons.size <= maxVisible) return lessons.indices.toList()
    val focusIdx = lessons.indexOfFirst { resolveCheckpointPhase(it, nowMinutes) == CheckpointPhase.ACTIVE }
        .takeIf { it >= 0 }
        ?: lessons.indexOfFirst { resolveCheckpointPhase(it, nowMinutes) == CheckpointPhase.UPCOMING }
            .takeIf { it >= 0 }
        ?: lessons.lastIndex

    val picked = linkedSetOf<Int>()
    picked.add(focusIdx)
    val step = ((lessons.size - 1).toFloat() / (maxVisible - 1).toFloat()).coerceAtLeast(1f)
    var slot = 0
    while (picked.size < maxVisible && slot < lessons.size * 2) {
        val candidate = (slot * step).roundToInt().coerceIn(0, lessons.lastIndex)
        if (picked.none { abs(it - candidate) == 0 }) {
            picked.add(candidate)
        }
        slot++
    }
    var fill = 0
    while (picked.size < maxVisible && fill < lessons.size) {
        picked.add(fill)
        fill++
    }
    return picked.sorted()
}

private fun DrawScope.drawAuroraSkyAndSunset(
    horizonY: Float,
    vanishX: Float,
    auroraPhase: Float,
    gyroRoll: Float,
    turbo: Float
) {
    // Ночное небо + фиолетово-закатный горизонт
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF060818),
                Color(0xFF14113A),
                Color(0xFF3B1A6B),
                Color(0xFFB83280),
                Color(0xFFF97316)
            ),
            startY = 0f,
            endY = horizonY + 12f
        ),
        topLeft = Offset.Zero,
        size = Size(size.width, horizonY + 12f)
    )

    // Мерцающее звёздное поле с гироскоп-параллаксом
    val starShiftX = gyroRoll * size.width * 0.045f
    for (i in 0 until 34) {
        val fx = ((i * 73 + 19) % 100) / 100f
        val fy = ((i * 41 + 11) % 72) / 100f
        val x = ((fx * size.width + starShiftX) % size.width + size.width) % size.width
        val y = fy * horizonY
        val twinkle = 0.35f + 0.65f * ((sin(auroraPhase * 1.4f + i * 0.9f) + 1f) * 0.5f)
        val radius = if (i % 5 == 0) 2.2f else 1.25f
        drawCircle(
            color = Color(0xFFE0F2FE).copy(alpha = twinkle * 0.85f),
            radius = radius,
            center = Offset(x, y)
        )
    }

    // Сияние Авроры: две плавные светящиеся ленты
    val aurora1 = Path().apply {
        moveTo(0f, horizonY * 0.34f)
        val steps = 16
        for (s in 0..steps) {
            val u = s / steps.toFloat()
            val x = u * size.width
            val y = horizonY * (0.28f + 0.14f * sin(u * 4.2f + auroraPhase) + 0.05f * cos(u * 7f - auroraPhase))
            lineTo(x, y)
        }
        lineTo(size.width, horizonY * 0.65f)
        lineTo(0f, horizonY * 0.65f)
        close()
    }
    drawPath(
        path = aurora1,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0x5522D3EE),
                Color(0x3334D399),
                Color.Transparent
            ),
            startY = horizonY * 0.12f,
            endY = horizonY * 0.72f
        )
    )

    val aurora2 = Path().apply {
        moveTo(0f, horizonY * 0.22f)
        val steps = 16
        for (s in 0..steps) {
            val u = s / steps.toFloat()
            val x = u * size.width
            val y = horizonY * (0.20f + 0.11f * cos(u * 3.6f - auroraPhase * 0.8f))
            lineTo(x, y)
        }
        lineTo(size.width, horizonY * 0.54f)
        lineTo(0f, horizonY * 0.54f)
        close()
    }
    drawPath(
        path = aurora2,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0x44A855F7),
                Color(0x28EC4899),
                Color.Transparent
            ),
            startY = horizonY * 0.06f,
            endY = horizonY * 0.58f
        )
    )

    // Неоновое солнце на горизонте
    val sunRadius = (size.minDimension * 0.135f) * (1f + turbo * 0.08f)
    val sunCenter = Offset(vanishX, horizonY - sunRadius * 0.25f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0x88FDE047),
                Color(0x44F472B6),
                Color.Transparent
            ),
            center = sunCenter,
            radius = sunRadius * 2.4f
        ),
        radius = sunRadius * 2.4f,
        center = sunCenter
    )
    drawCircle(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFFFEF08A), Color(0xFFFB7185), Color(0xFFC026D3)),
            startY = sunCenter.y - sunRadius,
            endY = sunCenter.y + sunRadius
        ),
        radius = sunRadius,
        center = sunCenter
    )
    // Синтвейв-полосы на диске солнца
    for (band in 1..4) {
        val by = sunCenter.y + sunRadius * (0.12f * band)
        if (by < horizonY) {
            drawLine(
                color = Color(0xAA4C1D95),
                start = Offset(sunCenter.x - sunRadius, by),
                end = Offset(sunCenter.x + sunRadius, by),
                strokeWidth = 1.6f + band * 0.45f
            )
        }
    }

    // Силуэты гор вдоль горизонта с параллаксом
    val mountainShift = gyroRoll * size.width * 0.06f
    val mountainPath = Path().apply {
        moveTo(-40f, horizonY + 2f)
        val peaks = listOf(
            0.00f to 0.10f,
            0.12f to 0.28f,
            0.23f to 0.14f,
            0.35f to 0.34f,
            0.46f to 0.10f,
            0.55f to 0.08f,
            0.66f to 0.30f,
            0.79f to 0.16f,
            0.90f to 0.32f,
            1.04f to 0.12f
        )
        peaks.forEach { (px, ph) ->
            lineTo(px * size.width + mountainShift, horizonY - ph * horizonY * 0.52f)
        }
        lineTo(size.width + 40f, horizonY + 2f)
        close()
    }
    drawPath(
        path = mountainPath,
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF1F1240), Color(0xFF0E0B24)),
            startY = horizonY * 0.65f,
            endY = horizonY + 4f
        )
    )
    drawPath(
        path = mountainPath,
        color = Color(0x66F472B6),
        style = Stroke(width = 1.4f, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawPerspectiveTerrainAndHighway(
    horizonY: Float,
    bottomY: Float,
    vanishX: Float,
    topHalfW: Float,
    bottomHalfW: Float,
    scrollPhase: Float,
    turbo: Float
) {
    // Кибер-равнина под горизонтом
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1A1038),
                Color(0xFF0D0B22),
                Color(0xFF070816)
            ),
            startY = horizonY,
            endY = bottomY
        ),
        topLeft = Offset(0f, horizonY),
        size = Size(size.width, bottomY - horizonY)
    )

    // Светящаяся линия горизонта
    drawLine(
        brush = Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                Color(0xCCF472B6),
                Color(0xFF38BDF8),
                Color(0xCCF472B6),
                Color.Transparent
            )
        ),
        start = Offset(0f, horizonY),
        end = Offset(size.width, horizonY),
        strokeWidth = 2.6f
    )

    // Горизонтальная перспективная сетка синтвейв-равнины
    val gridRows = 9
    for (i in 0 until gridRows) {
        val z = ((i.toFloat() + scrollPhase) / gridRows.toFloat()).coerceIn(0.01f, 1f)
        val y = RoadMap3DMath.projectPerspectiveY(z, horizonY, bottomY)
        val alpha = (0.08f + 0.22f * z) * (1f + turbo * 0.35f)
        drawLine(
            color = Color(0xFF8B5CF6).copy(alpha = alpha.coerceAtMost(0.45f)),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 1f + z * 0.7f
        )
    }

    // Продольные лучи сетки за пределами трассы
    val gridSpokes = listOf(-2.6f, -1.85f, -1.35f, 1.35f, 1.85f, 2.6f)
    gridSpokes.forEach { mult ->
        val topX = vanishX + topHalfW * mult
        val botX = size.width * 0.5f + bottomHalfW * mult
        drawLine(
            color = Color(0xFF6366F1).copy(alpha = 0.24f),
            start = Offset(topX, horizonY),
            end = Offset(botX, bottomY),
            strokeWidth = 1.1f
        )
    }

    // Полотно 3D-дороги
    val topLeftX = vanishX - topHalfW
    val topRightX = vanishX + topHalfW
    val botLeftX = size.width * 0.5f - bottomHalfW
    val botRightX = size.width * 0.5f + bottomHalfW

    val roadPath = Path().apply {
        moveTo(topLeftX, horizonY)
        lineTo(topRightX, horizonY)
        lineTo(botRightX, bottomY)
        lineTo(botLeftX, bottomY)
        close()
    }
    drawPath(
        path = roadPath,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF271B4D),
                Color(0xFF15162E),
                Color(0xFF0C0E20)
            ),
            startY = horizonY,
            endY = bottomY
        )
    )

    // Отражение закатного сияния на влажном асфальте
    val reflectionPath = Path().apply {
        moveTo(vanishX - topHalfW * 0.55f, horizonY)
        lineTo(vanishX + topHalfW * 0.55f, horizonY)
        lineTo(size.width * 0.5f + bottomHalfW * 0.35f, bottomY)
        lineTo(size.width * 0.5f - bottomHalfW * 0.35f, bottomY)
        close()
    }
    drawPath(
        path = reflectionPath,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0x44F472B6),
                Color(0x1C38BDF8),
                Color.Transparent
            ),
            startY = horizonY,
            endY = bottomY
        )
    )

    // Бегущие перспективные полосы разметки в центре
    val stripeCount = 10
    for (i in 0 until stripeCount) {
        val z0 = (i.toFloat() + scrollPhase) / stripeCount.toFloat()
        val z1 = (z0 + 0.048f).coerceAtMost(1f)
        if (z0 in 0.02f..0.98f) {
            val y0 = RoadMap3DMath.projectPerspectiveY(z0, horizonY, bottomY)
            val y1 = RoadMap3DMath.projectPerspectiveY(z1, horizonY, bottomY)
            val p0 = RoadMap3DMath.perspectiveFactor(z0)
            val p1 = RoadMap3DMath.perspectiveFactor(z1)
            val cx0 = vanishX + (size.width * 0.5f - vanishX) * p0
            val cx1 = vanishX + (size.width * 0.5f - vanishX) * p1
            val w0 = RoadMap3DMath.projectRoadHalfWidth(z0, topHalfW, bottomHalfW) * 0.045f
            val w1 = RoadMap3DMath.projectRoadHalfWidth(z1, topHalfW, bottomHalfW) * 0.045f

            val dashPath = Path().apply {
                moveTo(cx0 - w0, y0)
                lineTo(cx0 + w0, y0)
                lineTo(cx1 + w1, y1)
                lineTo(cx1 - w1, y1)
                close()
            }
            val stripeColor = if (turbo > 0.15f) {
                Color(0xFFFDE047).copy(alpha = (0.45f + z0 * 0.55f).coerceAtMost(1f))
            } else {
                Color(0xFF7DD3FC).copy(alpha = (0.35f + z0 * 0.65f).coerceAtMost(1f))
            }
            drawPath(path = dashPath, color = stripeColor)
        }
    }

    // Внутренние тонкие линии полос
    for (laneSign in listOf(-0.46f, 0.46f)) {
        drawLine(
            color = Color(0x33A5B4FC),
            start = Offset(vanishX + topHalfW * laneSign, horizonY),
            end = Offset(size.width * 0.5f + bottomHalfW * laneSign, bottomY),
            strokeWidth = 1.2f
        )
    }

    // Неоновые боковые рельсы (свечение + яркое ядро)
    val leftRailGlow = Color(0xFF22D3EE)
    val rightRailGlow = Color(0xFFE879F9)

    drawLine(
        color = leftRailGlow.copy(alpha = 0.28f + turbo * 0.22f),
        start = Offset(topLeftX, horizonY),
        end = Offset(botLeftX, bottomY),
        strokeWidth = 11f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = leftRailGlow,
        start = Offset(topLeftX, horizonY),
        end = Offset(botLeftX, bottomY),
        strokeWidth = 3f,
        cap = StrokeCap.Round
    )

    drawLine(
        color = rightRailGlow.copy(alpha = 0.28f + turbo * 0.22f),
        start = Offset(topRightX, horizonY),
        end = Offset(botRightX, bottomY),
        strokeWidth = 11f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = rightRailGlow,
        start = Offset(topRightX, horizonY),
        end = Offset(botRightX, bottomY),
        strokeWidth = 3f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawRoadCheckpointBeacon(
    zNorm: Float,
    side: Float,
    phase: CheckpointPhase,
    horizonY: Float,
    bottomY: Float,
    vanishX: Float,
    topHalfW: Float,
    bottomHalfW: Float,
    pulsePhase: Float
) {
    val y = RoadMap3DMath.projectPerspectiveY(zNorm, horizonY, bottomY)
    val halfW = RoadMap3DMath.projectRoadHalfWidth(zNorm, topHalfW, bottomHalfW)
    val p = RoadMap3DMath.perspectiveFactor(zNorm)
    val cx = vanishX + (size.width * 0.5f - vanishX) * p
    val beaconColor = when (phase) {
        CheckpointPhase.DONE -> Color(0xFF34D399)
        CheckpointPhase.ACTIVE -> Color(0xFF38BDF8)
        CheckpointPhase.UPCOMING -> Color(0xFFC084FC)
        CheckpointPhase.CANCELED -> Color(0xFFFB7185)
    }
    val pulse = 0.72f + 0.28f * sin(pulsePhase)

    // Светящаяся энергетическая полоса чекпоинта поперёк дороги
    drawLine(
        color = beaconColor.copy(alpha = if (phase == CheckpointPhase.ACTIVE) 0.75f * pulse else 0.30f),
        start = Offset(cx - halfW * 0.94f, y),
        end = Offset(cx + halfW * 0.94f, y),
        strokeWidth = (if (phase == CheckpointPhase.ACTIVE) 3.4f else 1.8f) * (0.5f + p * 0.8f),
        cap = StrokeCap.Round
    )

    // Неоновый столбик-маяк на обочине
    val postX = cx + side * (halfW * 1.08f)
    val postHeight = (16f + 22f * p)
    drawLine(
        color = beaconColor.copy(alpha = 0.85f),
        start = Offset(postX, y),
        end = Offset(postX, y - postHeight),
        strokeWidth = 2.2f + p * 1.4f,
        cap = StrokeCap.Round
    )
    drawCircle(
        color = beaconColor.copy(alpha = 0.32f * pulse),
        radius = (7f + 7f * p),
        center = Offset(postX, y - postHeight)
    )
    drawCircle(
        color = Color.White,
        radius = (2.4f + 2.2f * p),
        center = Offset(postX, y - postHeight)
    )
}

private fun DrawScope.drawHeadlightsCone(
    vehicleX: Float,
    vehicleY: Float,
    horizonY: Float,
    vanishX: Float,
    scale: Float,
    vehicle: RoadVehicleStyle,
    turbo: Float
) {
    val beamColor = when (vehicle) {
        RoadVehicleStyle.SPORTS_CAR -> Color(0xFF38BDF8)
        RoadVehicleStyle.CYBER_TRUCK -> Color(0xFFE0F2FE)
        RoadVehicleStyle.SPACESHIP -> Color(0xFFC084FC)
        RoadVehicleStyle.UFO -> Color(0xFF34D399)
    }
    val coneLength = (vehicleY - horizonY) * (0.48f + turbo * 0.22f)
    val tipY = (vehicleY - coneLength).coerceAtLeast(horizonY + 4f)
    val tipX = vehicleX + (vanishX - vehicleX) * 0.42f
    val baseSpan = 20f * scale
    val farSpan = (54f + turbo * 20f) * scale

    val conePath = Path().apply {
        moveTo(vehicleX - baseSpan, vehicleY - 4f * scale)
        lineTo(vehicleX + baseSpan, vehicleY - 4f * scale)
        lineTo(tipX + farSpan, tipY)
        lineTo(tipX - farSpan, tipY)
        close()
    }
    drawPath(
        path = conePath,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                beamColor.copy(alpha = 0.14f + turbo * 0.12f),
                beamColor.copy(alpha = 0.34f + turbo * 0.16f)
            ),
            startY = tipY,
            endY = vehicleY
        )
    )
}

private fun DrawScope.drawStylizedVehicle(
    vehicle: RoadVehicleStyle,
    cx: Float,
    cy: Float,
    scale: Float,
    pulsePhase: Float,
    turbo: Float
) {
    val s = scale.coerceIn(0.35f, 1.25f)
    val thrusterFlicker = 0.8f + 0.25f * sin(pulsePhase * 2.5f)

    // Неоновая подсветка днища на дороге
    val underglowColor = when (vehicle) {
        RoadVehicleStyle.SPORTS_CAR -> Color(0xFF22D3EE)
        RoadVehicleStyle.CYBER_TRUCK -> Color(0xFF38BDF8)
        RoadVehicleStyle.SPACESHIP -> Color(0xFFA855F7)
        RoadVehicleStyle.UFO -> Color(0xFF34D399)
    }
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(
                underglowColor.copy(alpha = 0.55f + turbo * 0.25f),
                Color.Transparent
            ),
            center = Offset(cx, cy + 12f * s),
            radius = 52f * s
        ),
        topLeft = Offset(cx - 52f * s, cy - 2f * s),
        size = Size(104f * s, 28f * s)
    )

    when (vehicle) {
        RoadVehicleStyle.SPORTS_CAR -> {
            // Задние шины
            drawRoundRect(
                color = Color(0xFF090B14),
                topLeft = Offset(cx - 38f * s, cy - 2f * s),
                size = Size(14f * s, 16f * s),
                cornerRadius = CornerRadius(4f * s, 4f * s)
            )
            drawRoundRect(
                color = Color(0xFF090B14),
                topLeft = Offset(cx + 24f * s, cy - 2f * s),
                size = Size(14f * s, 16f * s),
                cornerRadius = CornerRadius(4f * s, 4f * s)
            )
            // Аэродинамический кузов суперкара
            val body = Path().apply {
                moveTo(cx - 40f * s, cy + 6f * s)
                lineTo(cx - 36f * s, cy - 12f * s)
                lineTo(cx - 22f * s, cy - 24f * s)
                lineTo(cx + 22f * s, cy - 24f * s)
                lineTo(cx + 36f * s, cy - 12f * s)
                lineTo(cx + 40f * s, cy + 6f * s)
                close()
            }
            drawPath(
                path = body,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFB7185), Color(0xFFE11D48), Color(0xFF881337)),
                    startY = cy - 24f * s,
                    endY = cy + 8f * s
                )
            )
            drawPath(
                path = body,
                color = Color(0x99FDA4AF),
                style = Stroke(width = 1.6f * s, join = StrokeJoin.Round)
            )
            // Заднее стекло-кабина
            val cabin = Path().apply {
                moveTo(cx - 20f * s, cy - 14f * s)
                lineTo(cx - 14f * s, cy - 22f * s)
                lineTo(cx + 14f * s, cy - 22f * s)
                lineTo(cx + 20f * s, cy - 14f * s)
                close()
            }
            drawPath(path = cabin, color = Color(0xFF1E1B4B))
            // Спойлер
            drawLine(
                color = Color(0xFFE2E8F0),
                start = Offset(cx - 36f * s, cy - 14f * s),
                end = Offset(cx + 36f * s, cy - 14f * s),
                strokeWidth = 2.6f * s,
                cap = StrokeCap.Round
            )
            // Сплошная неоновая полоса стоп-сигналов
            drawLine(
                color = Color(0xFFFF2E63),
                start = Offset(cx - 32f * s, cy - 4f * s),
                end = Offset(cx + 32f * s, cy - 4f * s),
                strokeWidth = 4.2f * s,
                cap = StrokeCap.Round
            )
            // Выхлоп / турбо-пламя
            val flameLen = (8f + turbo * 26f) * s * thrusterFlicker
            for (ex in listOf(-14f, 14f)) {
                drawCircle(
                    color = if (turbo > 0.1f) Color(0xFFFDE047) else Color(0xFF38BDF8),
                    radius = (3.4f + turbo * 3.5f) * s,
                    center = Offset(cx + ex * s, cy + 7f * s)
                )
                if (turbo > 0.05f) {
                    val flame = Path().apply {
                        moveTo(cx + (ex - 4.5f) * s, cy + 7f * s)
                        lineTo(cx + (ex + 4.5f) * s, cy + 7f * s)
                        lineTo(cx + ex * s, cy + 7f * s + flameLen)
                        close()
                    }
                    drawPath(path = flame, color = Color(0xFFF97316).copy(alpha = 0.85f))
                }
            }
        }

        RoadVehicleStyle.CYBER_TRUCK -> {
            // Массивные колёса
            drawRoundRect(
                color = Color(0xFF0A0D14),
                topLeft = Offset(cx - 38f * s, cy - 1f * s),
                size = Size(13f * s, 18f * s),
                cornerRadius = CornerRadius(3f * s, 3f * s)
            )
            drawRoundRect(
                color = Color(0xFF0A0D14),
                topLeft = Offset(cx + 25f * s, cy - 1f * s),
                size = Size(13f * s, 18f * s),
                cornerRadius = CornerRadius(3f * s, 3f * s)
            )
            // Угловатый стальной кузов кибер-авто
            val hull = Path().apply {
                moveTo(cx - 38f * s, cy + 7f * s)
                lineTo(cx - 35f * s, cy - 14f * s)
                lineTo(cx - 22f * s, cy - 30f * s)
                lineTo(cx + 22f * s, cy - 30f * s)
                lineTo(cx + 35f * s, cy - 14f * s)
                lineTo(cx + 38f * s, cy + 7f * s)
                close()
            }
            drawPath(
                path = hull,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFE2E8F0), Color(0xFF94A3B8), Color(0xFF475569)),
                    start = Offset(cx - 36f * s, cy - 30f * s),
                    end = Offset(cx + 36f * s, cy + 8f * s)
                )
            )
            drawPath(
                path = hull,
                color = Color(0xCCFFFFFF),
                style = Stroke(width = 1.6f * s, join = StrokeJoin.Miter)
            )
            // Задний моноблок-фонарь
            drawLine(
                color = Color(0xFFEF4444),
                start = Offset(cx - 33f * s, cy - 11f * s),
                end = Offset(cx + 33f * s, cy - 11f * s),
                strokeWidth = 4.6f * s,
                cap = StrokeCap.Butt
            )
            // Турбо-вспышка под бампером
            if (turbo > 0.05f) {
                drawOval(
                    color = Color(0xFF38BDF8).copy(alpha = 0.75f * turbo),
                    topLeft = Offset(cx - 24f * s, cy + 6f * s),
                    size = Size(48f * s, (12f + 16f * turbo) * s)
                )
            }
        }

        RoadVehicleStyle.SPACESHIP -> {
            // Стреловидные крылья космолёта
            val wings = Path().apply {
                moveTo(cx, cy - 32f * s)
                lineTo(cx - 48f * s, cy + 4f * s)
                lineTo(cx - 18f * s, cy + 2f * s)
                lineTo(cx, cy + 10f * s)
                lineTo(cx + 18f * s, cy + 2f * s)
                lineTo(cx + 48f * s, cy + 4f * s)
                close()
            }
            drawPath(
                path = wings,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFF8FAFC), Color(0xFF818CF8), Color(0xFF4338CA)),
                    startY = cy - 32f * s,
                    endY = cy + 10f * s
                )
            )
            drawPath(
                path = wings,
                color = Color(0xFF38BDF8),
                style = Stroke(width = 1.8f * s, join = StrokeJoin.Round)
            )
            // Кабина пилота
            drawOval(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF67E8F9), Color(0xFF1E3A8A)),
                    startY = cy - 22f * s,
                    endY = cy - 6f * s
                ),
                topLeft = Offset(cx - 10f * s, cy - 22f * s),
                size = Size(20f * s, 16f * s)
            )
            // Двойные плазменные сопла
            val jetLen = (14f + turbo * 30f) * s * thrusterFlicker
            for (tx in listOf(-14f, 14f)) {
                val jet = Path().apply {
                    moveTo(cx + (tx - 5.5f) * s, cy + 5f * s)
                    lineTo(cx + (tx + 5.5f) * s, cy + 5f * s)
                    lineTo(cx + tx * s, cy + 5f * s + jetLen)
                    close()
                }
                drawPath(
                    path = jet,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFFFFFFF), Color(0xFF38BDF8), Color(0x00A855F7)),
                        startY = cy + 5f * s,
                        endY = cy + 5f * s + jetLen
                    )
                )
            }
        }

        RoadVehicleStyle.UFO -> {
            // Изумрудный луч левитации под тарелкой
            val beam = Path().apply {
                moveTo(cx - 16f * s, cy + 2f * s)
                lineTo(cx + 16f * s, cy + 2f * s)
                lineTo(cx + 30f * s, cy + 20f * s)
                lineTo(cx - 30f * s, cy + 20f * s)
                close()
            }
            drawPath(
                path = beam,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0x7734D399), Color.Transparent),
                    startY = cy + 2f * s,
                    endY = cy + 20f * s
                )
            )
            // Диск НЛО
            drawOval(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFE2E8F0), Color(0xFF64748B), Color(0xFF334155)),
                    startY = cy - 14f * s,
                    endY = cy + 8f * s
                ),
                topLeft = Offset(cx - 44f * s, cy - 12f * s),
                size = Size(88f * s, 20f * s)
            )
            drawOval(
                color = Color(0xFF34D399).copy(alpha = 0.85f),
                topLeft = Offset(cx - 44f * s, cy - 12f * s),
                size = Size(88f * s, 20f * s),
                style = Stroke(width = 1.6f * s)
            )
            // Светящийся купол
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFA7F3D0), Color(0xFF10B981), Color(0xFF065F46)),
                    center = Offset(cx - 4f * s, cy - 16f * s),
                    radius = 22f * s
                ),
                topLeft = Offset(cx - 20f * s, cy - 26f * s),
                size = Size(40f * s, 20f * s)
            )
            // Бегущие огни по периметру
            val rimColors = listOf(Color(0xFFFDE047), Color(0xFF38BDF8), Color(0xFFF472B6), Color(0xFF34D399))
            for (k in 0 until 5) {
                val frac = (k / 4f) * 2f - 1f
                val lx = cx + frac * 32f * s
                val ly = cy - 2f * s + abs(frac) * 2.5f * s
                val color = rimColors[(k + (pulsePhase * 2f).toInt()).coerceAtLeast(0) % rimColors.size]
                drawCircle(
                    color = color,
                    radius = (2.8f + turbo * 1.4f) * s,
                    center = Offset(lx, ly)
                )
            }
        }
    }
}

private fun DrawScope.drawTurboWarpLines(
    vanishX: Float,
    horizonY: Float,
    turbo: Float,
    scrollPhase: Float
) {
    val rayCount = 14
    for (i in 0 until rayCount) {
        val angle = (i.toFloat() / rayCount.toFloat()) * (2.0 * PI).toFloat() + scrollPhase * 0.4f
        val startR = size.minDimension * 0.22f
        val endR = size.maxDimension * (0.55f + turbo * 0.35f)
        val sx = vanishX + cos(angle) * startR
        val sy = horizonY + sin(angle) * startR
        val ex = vanishX + cos(angle) * endR
        val ey = horizonY + sin(angle) * endR
        drawLine(
            color = Color(0xFFFDE047).copy(alpha = (0.45f * turbo).coerceIn(0f, 0.6f)),
            start = Offset(sx, sy),
            end = Offset(ex, ey),
            strokeWidth = 2.2f * turbo,
            cap = StrokeCap.Round
        )
    }
}

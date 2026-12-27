package ru.mesh.expressive.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.ui.theme.LocalIsDarkTheme

/**
 * Тип расположения карточки в 2D-коллаже TikTok / Pinterest Bento.
 */
enum class BentoCardSpan {
    WIDE,
    SQUARE_LEFT,
    SQUARE_RIGHT
}

/**
 * Детерминированная геометрия и декоративная тема отдельной карточки коллажа.
 */
data class BentoCardLayoutSpec(
    val index: Int,
    val span: BentoCardSpan,
    val rotationDegrees: Float,
    val accentIndex: Int,
    val stickerIndex: Int
)

/**
 * Чистая JVM-математика раскладки TikTok / Pinterest Bento-коллажа:
 * детерминированные углы наклона (-3.2°..+3.2°) и сбалансированный паттерн ширины карточек
 * без дрожания при рекомпозиции.
 */
object BentoCardGeometry {

    const val MIN_ROTATION_DEG = -3.2f
    const val MAX_ROTATION_DEG = 3.2f

    /**
     * Стабильный 32-битный FNV-1a хеш от индекса и названия предмета.
     */
    fun stableHash(index: Int, subject: String): Int {
        var h = 2166136261L
        val normalized = subject.trim().lowercase()
        for (ch in normalized) {
            h = (h xor ch.code.toLong()) * 16777619L
        }
        h = (h xor (index.toLong() + 31L)) * 16777619L
        return (h xor (h ushr 16)).toInt()
    }

    /**
     * Детерминированный псевдослучайный поворот карточки в диапазоне -3.2f..+3.2f градусов.
     */
    fun computeRotationDegrees(index: Int, subject: String): Float {
        val h = stableHash(index, subject)
        val unsigned = h.toLong() and 0x7FFFFFFFL
        val norm = (unsigned % 10000L).toFloat() / 9999f
        val magnitude = 0.75f + norm * 2.45f // 0.75..3.20°
        val baseSign = if (index % 2 == 0) -1f else 1f
        val flip = if (((h ushr 4) and 1) == 0) 1f else -1f
        return (magnitude * baseSign * flip).coerceIn(MIN_ROTATION_DEG, MAX_ROTATION_DEG)
    }

    /**
     * Определяет тип карточки (WIDE / SQUARE_LEFT / SQUARE_RIGHT) по индексу и хешу предмета.
     */
    fun computeSpan(index: Int, subject: String, totalCount: Int = 6): BentoCardSpan {
        if (totalCount <= 1 || index < 0) return BentoCardSpan.WIDE
        val mod = index % 3
        val h = stableHash(index, subject) and 0x7FFFFFFF
        return when {
            index == totalCount - 1 && mod == 1 -> BentoCardSpan.WIDE
            mod == 0 && (index == 0 || h % 4 != 3) -> BentoCardSpan.WIDE
            mod == 1 -> BentoCardSpan.SQUARE_LEFT
            mod == 2 -> BentoCardSpan.SQUARE_RIGHT
            else -> if (index % 2 == 0) BentoCardSpan.SQUARE_LEFT else BentoCardSpan.SQUARE_RIGHT
        }
    }

    /**
     * Строит целостный список раскладки для всего дня так, чтобы каждая SQUARE_LEFT
     * всегда шла в паре со SQUARE_RIGHT без «осиротевших» полуширинных карточек.
     */
    fun assignSpans(lessons: List<LessonScheduleItem>): List<BentoCardSpan> {
        if (lessons.isEmpty()) return emptyList()
        val result = MutableList(lessons.size) { BentoCardSpan.WIDE }
        var i = 0
        while (i < lessons.size) {
            val remaining = lessons.size - i
            if (remaining == 1) {
                result[i] = BentoCardSpan.WIDE
                break
            }
            val item = lessons[i]
            val h = stableHash(i, item.subject) and 0x7FFFFFFF
            val preferWide = when {
                item.isOngoing -> true
                item.isControlWork -> true
                i == 0 && remaining >= 3 -> true
                remaining == 2 -> false
                else -> (h % 3 == 0)
            }
            if (preferWide) {
                result[i] = BentoCardSpan.WIDE
                i += 1
            } else {
                result[i] = BentoCardSpan.SQUARE_LEFT
                result[i + 1] = BentoCardSpan.SQUARE_RIGHT
                i += 2
            }
        }
        return result
    }

    /**
     * Полный набор параметров коллажа для списка уроков.
     */
    fun buildLayoutSpecs(lessons: List<LessonScheduleItem>): List<BentoCardLayoutSpec> {
        val spans = assignSpans(lessons)
        return lessons.mapIndexed { idx, lesson ->
            val h = stableHash(idx, lesson.subject) and 0x7FFFFFFF
            BentoCardLayoutSpec(
                index = idx,
                span = spans[idx],
                rotationDegrees = computeRotationDegrees(idx, lesson.subject),
                accentIndex = h % 6,
                stickerIndex = (h / 7) % 8
            )
        }
    }
}

private data class BentoAestheticPalette(
    val cardBgLight: Color,
    val cardBgDark: Color,
    val innerTintLight: Color,
    val innerTintDark: Color,
    val accent: Color,
    val stickerBgLight: Color,
    val stickerBgDark: Color,
    val tapeColor: Color
)

private val BENTO_PALETTES = listOf(
    // Лавандовый неон
    BentoAestheticPalette(
        cardBgLight = Color(0xFFFAF6FF),
        cardBgDark = Color(0xFF1B172A),
        innerTintLight = Color(0xFFF0E6FF),
        innerTintDark = Color(0xFF281F44),
        accent = Color(0xFF9333EA),
        stickerBgLight = Color(0xFFE9D5FF),
        stickerBgDark = Color(0xFF4C1D95),
        tapeColor = Color(0x99C084FC)
    ),
    // Кибер-мята
    BentoAestheticPalette(
        cardBgLight = Color(0xFFF3FDF9),
        cardBgDark = Color(0xFF122320),
        innerTintLight = Color(0xFFDCFCE7),
        innerTintDark = Color(0xFF183630),
        accent = Color(0xFF059669),
        stickerBgLight = Color(0xFFA7F3D0),
        stickerBgDark = Color(0xFF065F46),
        tapeColor = Color(0x9934D399)
    ),
    // Персиковый закат
    BentoAestheticPalette(
        cardBgLight = Color(0xFFFFF8F2),
        cardBgDark = Color(0xFF271A16),
        innerTintLight = Color(0xFFFFEDD5),
        innerTintDark = Color(0xFF3E261E),
        accent = Color(0xFFEA580C),
        stickerBgLight = Color(0xFFFED7AA),
        stickerBgDark = Color(0xFF7C2D12),
        tapeColor = Color(0x99FB923C)
    ),
    // Небесный электрик
    BentoAestheticPalette(
        cardBgLight = Color(0xFFF2FAFF),
        cardBgDark = Color(0xFF13202E),
        innerTintLight = Color(0xFFE0F2FE),
        innerTintDark = Color(0xFF1B334B),
        accent = Color(0xFF0284C7),
        stickerBgLight = Color(0xFFBAE6FD),
        stickerBgDark = Color(0xFF075985),
        tapeColor = Color(0x9938BDF8)
    ),
    // Сакура-розовый
    BentoAestheticPalette(
        cardBgLight = Color(0xFFFFF5FA),
        cardBgDark = Color(0xFF271523),
        innerTintLight = Color(0xFFFCE7F3),
        innerTintDark = Color(0xFF3F1D37),
        accent = Color(0xFFDB2777),
        stickerBgLight = Color(0xFFFBCFE8),
        stickerBgDark = Color(0xFF831843),
        tapeColor = Color(0x99F472B6)
    ),
    // Лимонное сияние
    BentoAestheticPalette(
        cardBgLight = Color(0xFFFFFDF0),
        cardBgDark = Color(0xFF242014),
        innerTintLight = Color(0xFFFEF9C3),
        innerTintDark = Color(0xFF39321C),
        accent = Color(0xFFCA8A04),
        stickerBgLight = Color(0xFFFEF08A),
        stickerBgDark = Color(0xFF713F12),
        tapeColor = Color(0x99FACC15)
    )
)

private val AESTHETIC_STICKER_SYMBOLS = listOf("✦", "★", "✿", "⚡", "🪐", "💫", "🎧", "🎨")

private fun formatRoomLabel(rawRoom: String): String {
    val trimmed = rawRoom.trim()
    if (trimmed.isEmpty()) return ""
    val lower = trimmed.lowercase()
    return if (
        lower.startsWith("каб") ||
        lower.startsWith("ауд") ||
        lower.startsWith("зал") ||
        lower.startsWith("к.")
    ) {
        trimmed
    } else {
        "каб. $trimmed"
    }
}

private fun formatLessonTimeRange(lesson: LessonScheduleItem): String {
    val start = lesson.startTime.trim()
    val end = lesson.endTime.trim()
    return when {
        start.isNotBlank() && end.isNotBlank() -> "$start–$end"
        start.isNotBlank() -> start
        end.isNotBlank() -> end
        else -> "Урок №${lesson.lessonNumber}"
    }
}

private fun extractLessonMarkLabel(lesson: LessonScheduleItem): String? {
    val firstMark = lesson.marks.firstOrNull()
    if (firstMark != null) {
        return formatMarkBadgeText(
            rawValue = firstMark.rawValue,
            numericValue = firstMark.value,
            isPoint = firstMark.isPoint,
            isExpired = firstMark.isPointExpired,
            effectiveValue = firstMark.effectiveValue
        )
    }
    if (lesson.mark != null || !lesson.rawMark.isNullOrBlank() || lesson.isPoint) {
        return formatMarkBadgeText(
            rawValue = lesson.rawMark,
            numericValue = lesson.mark,
            isPoint = lesson.isPoint,
            isExpired = lesson.isPointExpired,
            effectiveValue = lesson.mark ?: 0
        )
    }
    return null
}

/**
 * Эстетичная 2D-раскладка расписания в стиле TikTok / Pinterest Bento & Polaroid Collage.
 * Карточки имеют мягкий детерминированный наклон, декоративные пастельно-неоновые стикеры,
 * бейдж времени, чип кабинета, полное ФИО преподавателя и пружинный отклик на нажатие.
 */
@Composable
fun TikTokBentoScheduleView(
    lessons: List<LessonScheduleItem>,
    onLessonClick: (LessonScheduleItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current

    if (lessons.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .rotate(-1.4f),
                shape = RoundedCornerShape(24.dp),
                color = if (isDark) Color(0xFF1D1A2B) else Color(0xFFFAF6FF),
                border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                shadowElevation = 4.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(text = "✨", fontSize = 26.sp)
                    Text(
                        text = "Свободный день",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Уроков на этот день нет — отдыхай и лови вдохновение",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    val specs = remember(lessons) { BentoCardGeometry.buildLayoutSpecs(lessons) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        var idx = 0
        while (idx < specs.size) {
            val spec = specs[idx]
            val lesson = lessons[idx]
            if (spec.span == BentoCardSpan.SQUARE_LEFT && idx + 1 < specs.size && specs[idx + 1].span == BentoCardSpan.SQUARE_RIGHT) {
                val rightSpec = specs[idx + 1]
                val rightLesson = lessons[idx + 1]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    PolaroidBentoLessonCard(
                        lesson = lesson,
                        spec = spec,
                        isWide = false,
                        isDark = isDark,
                        onClick = { onLessonClick(lesson) },
                        modifier = Modifier
                            .weight(1f)
                            .auroraCascade(index = idx)
                    )
                    PolaroidBentoLessonCard(
                        lesson = rightLesson,
                        spec = rightSpec,
                        isWide = false,
                        isDark = isDark,
                        onClick = { onLessonClick(rightLesson) },
                        modifier = Modifier
                            .weight(1f)
                            .padding(top = 8.dp)
                            .auroraCascade(index = idx + 1)
                    )
                }
                idx += 2
            } else {
                PolaroidBentoLessonCard(
                    lesson = lesson,
                    spec = spec,
                    isWide = true,
                    isDark = isDark,
                    onClick = { onLessonClick(lesson) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .auroraCascade(index = idx)
                )
                idx += 1
            }
        }
    }
}

@Composable
private fun PolaroidBentoLessonCard(
    lesson: LessonScheduleItem,
    spec: BentoCardLayoutSpec,
    isWide: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = BENTO_PALETTES[spec.accentIndex % BENTO_PALETTES.size]
    val motion = rememberExpressiveMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val animatedRotation by animateFloatAsState(
        targetValue = if (isPressed) 0f else spec.rotationDegrees,
        animationSpec = motion.spatialFast(),
        label = "bentoTilt_${spec.index}"
    )

    val cardBg = if (isDark) palette.cardBgDark else palette.cardBgLight
    val innerBg = if (isDark) palette.innerTintDark else palette.innerTintLight
    val stickerBg = if (isDark) palette.stickerBgDark else palette.stickerBgLight
    val accentColor = if (isDark) {
        palette.accent.copy(alpha = 0.95f)
    } else {
        palette.accent
    }
    val cardBorderColor = when {
        lesson.isOngoing -> Color(0xFF38BDF8)
        lesson.isCanceled -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        isDark -> palette.accent.copy(alpha = 0.40f)
        else -> palette.accent.copy(alpha = 0.24f)
    }

    val stickerSymbol = AESTHETIC_STICKER_SYMBOLS[spec.stickerIndex % AESTHETIC_STICKER_SYMBOLS.size]
    val mergedCount = lesson.mergedLessons?.size ?: 1
    val cornerStickerText = when {
        lesson.isCanceled -> "✕ Отменён"
        lesson.isOngoing -> "⚡ Сейчас"
        lesson.isControlWork -> "🔥 К/Р"
        lesson.isMergedPair -> "⛓ Пара ×$mergedCount"
        lesson.isReplaced -> "↻ Замена"
        else -> "$stickerSymbol №${lesson.lessonNumber}"
    }

    val timeLabel = remember(lesson.startTime, lesson.endTime, lesson.lessonNumber) {
        formatLessonTimeRange(lesson)
    }
    val roomLabel = remember(lesson.room) {
        formatRoomLabel(lesson.room)
    }
    val markLabel = remember(lesson.marks, lesson.mark, lesson.rawMark, lesson.isPoint) {
        extractLessonMarkLabel(lesson)
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                rotationZ = animatedRotation
            }
            .expressivePressMotion(
                interactionSource = interactionSource,
                pressedScale = 0.95f,
                hapticOnRelease = true
            )
            .alpha(if (lesson.isCanceled) 0.68f else 1f)
    ) {
        // Основная Polaroid / Bento рамка
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (isWide) 8.dp else 6.dp)
                .clip(RoundedCornerShape(22.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                ),
            shape = RoundedCornerShape(22.dp),
            color = cardBg,
            border = BorderStroke(
                width = if (lesson.isOngoing) 2.dp else 1.15.dp,
                color = cardBorderColor
            ),
            shadowElevation = if (isDark) 4.dp else 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                // Внутренняя пастельно-неоновая «карточка снимка» Polaroid
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    innerBg,
                                    innerBg.copy(alpha = 0.72f),
                                    accentColor.copy(alpha = if (isDark) 0.16f else 0.10f)
                                )
                            )
                        )
                        .padding(12.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        // Бейдж времени и отметка
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (isDark) Color(0x990F172A) else Color(0xDDFFFFFF),
                                border = BorderStroke(0.8.dp, accentColor.copy(alpha = 0.35f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = timeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }

                            if (!markLabel.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = accentColor,
                                    shadowElevation = 2.dp
                                ) {
                                    Text(
                                        text = markLabel,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        // Название предмета
                        Text(
                            text = lesson.subject.ifBlank { "Урок №${lesson.lessonNumber}" },
                            style = if (isWide) {
                                MaterialTheme.typography.titleMedium
                            } else {
                                MaterialTheme.typography.titleSmall
                            },
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textDecoration = if (lesson.isCanceled) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = if (isWide) 2 else 3,
                            overflow = TextOverflow.Ellipsis
                        )

                        // Чип кабинета + необязательный чип ДЗ/темы (FlowRow, чтобы «ДЗ» никогда не переносилось на 2 строки)
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (roomLabel.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = accentColor.copy(alpha = if (isDark) 0.24f else 0.14f),
                                    border = BorderStroke(0.8.dp, accentColor.copy(alpha = 0.32f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.LocationOn,
                                            contentDescription = null,
                                            tint = if (isDark) Color.White else accentColor,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = roomLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isDark) Color.White else accentColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            if (!lesson.homework.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isDark) Color(0x33FFFFFF) else Color(0xBBFFFFFF)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MenuBook,
                                            contentDescription = null,
                                            tint = accentColor,
                                            modifier = Modifier.size(11.dp)
                                        )
                                        Text(
                                            text = "ДЗ",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        // На широких карточках показываем стикер-заметку темы или ДЗ
                        val noteSnippet = lesson.topic?.takeIf { it.isNotBlank() }
                            ?: lesson.homework?.takeIf { it.isNotBlank() }
                        if (isWide && !noteSnippet.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isDark) Color(0x440B1020) else Color(0xCCFFFFFF),
                                border = BorderStroke(0.7.dp, accentColor.copy(alpha = 0.22f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = noteSnippet,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Нижняя Polaroid-подпись с полным именем преподавателя
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(stickerBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = if (isDark) Color.White else accentColor,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = lesson.teacherName.trim().ifBlank { "Преподаватель не указан" },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Полупрозрачная декоративная лента washi-tape по центру сверху для широких Polaroid-карточек
        if (isWide) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .width(56.dp)
                    .height(14.dp)
                    .rotate(if (spec.index % 2 == 0) -2.8f else 2.6f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.tapeColor)
            )
        }

        // Эстетичный угловой пастельно-неоновый стикер
        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-8).dp, y = 0.dp)
                .rotate(if (spec.index % 2 == 0) 4.5f else -4.2f),
            shape = RoundedCornerShape(50),
            color = if (lesson.isOngoing) Color(0xFF0EA5E9) else stickerBg,
            border = BorderStroke(
                width = 1.dp,
                color = if (lesson.isOngoing) Color(0xFFBAE6FD) else accentColor.copy(alpha = 0.55f)
            ),
            shadowElevation = 3.dp
        ) {
            Text(
                text = cornerStickerText,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = when {
                    lesson.isOngoing -> Color.White
                    isDark -> Color.White
                    else -> accentColor
                },
                maxLines = 1
            )
        }
    }
}

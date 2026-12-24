package ru.mesh.expressive.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.SubjectCustomizationState
import ru.mesh.expressive.data.local.SubjectCustomizationStore
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.util.ProfileNameFormatter
import ru.mesh.expressive.util.ScheduleExportHelper
import ru.mesh.expressive.util.ScheduleSmartHelper
import ru.mesh.expressive.util.StudyNoteScope
import ru.mesh.expressive.util.StudyNotesStore
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.math.ceil

enum class OnDeskLessonPhase {
    ONGOING,
    UPCOMING_TODAY,
    TOMORROW_FIRST
}

enum class VolunteerVerdict {
    PUSH_TO_FIVE,
    GUARD_FOUR,
    HOLD_FIVE,
    RECOVERY_NEEDED,
    NO_DATA
}

data class OnDeskResolvedLesson(
    val lesson: LessonScheduleItem,
    val phase: OnDeskLessonPhase,
    val nextLesson: LessonScheduleItem?,
    val remainingSeconds: Int,
    val totalSeconds: Int,
    val progress: Float
)

data class OnDeskTacticalAdvice(
    val subjectName: String,
    val average: Double,
    val projectedGrade: Int,
    val distanceToFive: Double,
    val distanceAboveFour: Double,
    val fivesNeededForFive: Int,
    val riskOfDropBelowFour: Boolean,
    val verdict: VolunteerVerdict,
    val headlineRu: String,
    val detailRu: String
)

/**
 * Pure JVM-testable логика «Экрана на парте» (VibeДневник v5.3.0):
 * - Выбор активного / ближайшего / завтрашнего 1-го урока с точным обратным отсчётом
 * - Тактический совет «Отвечать сегодня?» на базе среднего балла активного периода и порогов округления
 */
object OnDeskFocusHelper {

    private const val EPS = 1e-6

    fun resolveFocusLesson(
        todayLessons: List<LessonScheduleItem>,
        tomorrowLessons: List<LessonScheduleItem>,
        nowTime: LocalTime = LocalTime.now()
    ): OnDeskResolvedLesson? {
        data class Timed(
            val lesson: LessonScheduleItem,
            val startSec: Int,
            val endSec: Int
        )

        val todaySorted = todayLessons
            .asSequence()
            .filterNot { it.isCanceled }
            .mapNotNull { lesson ->
                val s = ScheduleSmartHelper.parseLocalTime(lesson.startTime) ?: return@mapNotNull null
                val e = ScheduleSmartHelper.parseLocalTime(lesson.endTime) ?: return@mapNotNull null
                val sSec = s.toSecondOfDay()
                val eSec = e.toSecondOfDay()
                if (eSec <= sSec) return@mapNotNull null
                Timed(lesson, sSec, eSec)
            }
            .sortedWith(compareBy<Timed> { it.startSec }.thenBy { it.lesson.lessonNumber })
            .toList()

        val nowSec = nowTime.toSecondOfDay()

        // 1. Текущий идущий урок
        val ongoingIdx = todaySorted.indexOfFirst { nowSec in it.startSec until it.endSec }
        if (ongoingIdx >= 0) {
            val cur = todaySorted[ongoingIdx]
            val total = (cur.endSec - cur.startSec).coerceAtLeast(60)
            val rem = (cur.endSec - nowSec).coerceAtLeast(1)
            val progress = ((nowSec - cur.startSec).toFloat() / total.toFloat()).coerceIn(0f, 1f)
            return OnDeskResolvedLesson(
                lesson = cur.lesson,
                phase = OnDeskLessonPhase.ONGOING,
                nextLesson = todaySorted.getOrNull(ongoingIdx + 1)?.lesson,
                remainingSeconds = rem,
                totalSeconds = total,
                progress = progress
            )
        }

        // 2. Следующий урок сегодня
        val upcomingIdx = todaySorted.indexOfFirst { it.startSec > nowSec }
        if (upcomingIdx >= 0) {
            val next = todaySorted[upcomingIdx]
            val prevEnd = todaySorted.getOrNull(upcomingIdx - 1)?.endSec
            val rem = (next.startSec - nowSec).coerceAtLeast(1)
            val total = if (prevEnd != null && next.startSec > prevEnd) {
                (next.startSec - prevEnd).coerceAtLeast(60)
            } else {
                rem.coerceAtLeast(60)
            }
            val progress = if (prevEnd != null && next.startSec > prevEnd) {
                ((nowSec - prevEnd).toFloat() / total.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            return OnDeskResolvedLesson(
                lesson = next.lesson,
                phase = OnDeskLessonPhase.UPCOMING_TODAY,
                nextLesson = todaySorted.getOrNull(upcomingIdx + 1)?.lesson,
                remainingSeconds = rem,
                totalSeconds = total,
                progress = progress
            )
        }

        // 3. Завтрашний первый урок
        val tomorrowSorted = tomorrowLessons
            .filterNot { it.isCanceled }
            .sortedWith(compareBy<LessonScheduleItem> {
                if (it.lessonNumber > 0) it.lessonNumber else Int.MAX_VALUE
            }.thenBy { it.startTime })

        val firstTomorrow = tomorrowSorted.firstOrNull() ?: return null
        return OnDeskResolvedLesson(
            lesson = firstTomorrow,
            phase = OnDeskLessonPhase.TOMORROW_FIRST,
            nextLesson = tomorrowSorted.getOrNull(1),
            remainingSeconds = 0,
            totalSeconds = 1,
            progress = 0f
        )
    }

    /**
     * Форматирует таймер звонка для табло на парте.
     */
    fun formatCountdownLabel(resolved: OnDeskResolvedLesson): String = when (resolved.phase) {
        OnDeskLessonPhase.ONGOING ->
            "До звонка ${ScheduleSmartHelper.formatDurationMmSs(resolved.remainingSeconds)}"
        OnDeskLessonPhase.UPCOMING_TODAY -> {
            val mins = ((resolved.remainingSeconds + 59) / 60).coerceAtLeast(1)
            if (resolved.remainingSeconds < 600) {
                "Через ${ScheduleSmartHelper.formatDurationMmSs(resolved.remainingSeconds)}"
            } else {
                "Через ${ScheduleSmartHelper.formatMinutesShort(mins)}"
            }
        }
        OnDeskLessonPhase.TOMORROW_FIRST -> {
            val start = resolved.lesson.startTime.trim().take(5)
            if (start.isNotBlank()) "Завтра в $start" else "Завтра • 1-й урок"
        }
    }

    /**
     * Pure JVM-testable тактический совет «Отвечать сегодня?» для конкретного предмета.
     */
    fun buildTacticalAdvice(
        subjectSummary: SubjectSummary?,
        roundingLimits: RoundingLimits,
        showWeightedGpa: Boolean,
        studyPeriodMode: String,
        todayIso: String = LocalDate.now().toString()
    ): OnDeskTacticalAdvice {
        val subjName = subjectSummary?.subject.orEmpty()
        if (subjectSummary == null) {
            return OnDeskTacticalAdvice(
                subjectName = subjName,
                average = 0.0,
                projectedGrade = 0,
                distanceToFive = 0.0,
                distanceAboveFour = 0.0,
                fivesNeededForFive = 0,
                riskOfDropBelowFour = false,
                verdict = VolunteerVerdict.NO_DATA,
                headlineRu = "Оценок за период пока нет",
                detailRu = "Первая пятёрка сразу задаст отличный темп по предмету."
            )
        }

        val activeAvg = subjectSummary.getCurrentPeriodAverage(
            showWeighted = showWeightedGpa,
            todayIso = todayIso,
            periodMode = studyPeriodMode
        )

        if (activeAvg <= 0.0) {
            return OnDeskTacticalAdvice(
                subjectName = subjName,
                average = 0.0,
                projectedGrade = 0,
                distanceToFive = 0.0,
                distanceAboveFour = 0.0,
                fivesNeededForFive = 0,
                riskOfDropBelowFour = false,
                verdict = VolunteerVerdict.NO_DATA,
                headlineRu = "Оценок за активный период пока нет",
                detailRu = "Хороший момент ответить первым и начать с пятёрки."
            )
        }

        val activeMarks = extractActivePeriodMarks(subjectSummary, studyPeriodMode, todayIso)
        val (weightedSum, totalWeight) = if (activeMarks.isNotEmpty()) {
            var sum = 0.0
            var w = 0.0
            for (m in activeMarks) {
                val mw = if (showWeightedGpa) m.weight.coerceAtLeast(0.1) else 1.0
                sum += m.effectiveValue * mw
                w += mw
            }
            sum to w
        } else {
            activeAvg to 1.0
        }

        val avg = if (totalWeight > 0.0) weightedSum / totalWeight else activeAvg
        val grade = roundingLimits.resolveFinalMark(avg)
        val distToFive = (roundingLimits.five - avg).coerceAtLeast(0.0)
        val distAboveFour = avg - roundingLimits.four

        // Сколько обычных «5» (вес 1) нужно, чтобы дотянуть до порога пятёрки
        val fivesNeeded = if (avg >= roundingLimits.five - EPS) {
            0
        } else {
            val denom = 5.0 - roundingLimits.five
            if (denom <= EPS) {
                0
            } else {
                val rawNeeded = (roundingLimits.five * totalWeight - weightedSum) / denom
                ceil(rawNeeded - EPS).toInt().coerceAtLeast(1)
            }
        }

        // Риск провалиться ниже 4 при получении одной «3» (вес 1)
        val avgIfThree = (weightedSum + 3.0) / (totalWeight + 1.0)
        val riskBelowFour = grade >= 4 && avgIfThree < roundingLimits.four - EPS

        val avgStr = String.format(Locale.US, "%.2f", avg)
        val dist5Str = String.format(Locale.US, "%.2f", distToFive)

        return when {
            grade >= 5 -> {
                val avgIfFour = (weightedSum + 4.0) / (totalWeight + 1.0)
                val safeMargin = avg - roundingLimits.five
                val detail = if (avgIfFour < roundingLimits.five - EPS) {
                    "Пятёрка на границе (+${String.format(Locale.US, "%.2f", safeMargin)} к порогу ${String.format(Locale.US, "%.2f", roundingLimits.five)}). Выходи, только если уверен на 5."
                } else {
                    "Отличный запас на «5» (средний $avgStr). Можно спокойно отвечать и укреплять рейтинг."
                }
                OnDeskTacticalAdvice(
                    subjectName = subjName,
                    average = avg,
                    projectedGrade = grade,
                    distanceToFive = 0.0,
                    distanceAboveFour = distAboveFour,
                    fivesNeededForFive = 0,
                    riskOfDropBelowFour = riskBelowFour,
                    verdict = VolunteerVerdict.HOLD_FIVE,
                    headlineRu = "Твёрдая «5» ($avgStr) — отвечай по желанию",
                    detailRu = detail
                )
            }

            grade == 4 && fivesNeeded in 1..2 -> {
                val detail = buildString {
                    append("До «5» не хватает +$dist5Str — хватит ${fivesNeeded}×«5»!")
                    if (riskBelowFour) {
                        append(" Внимание: одна «3» опустит ниже «4».")
                    }
                }
                OnDeskTacticalAdvice(
                    subjectName = subjName,
                    average = avg,
                    projectedGrade = grade,
                    distanceToFive = distToFive,
                    distanceAboveFour = distAboveFour,
                    fivesNeededForFive = fivesNeeded,
                    riskOfDropBelowFour = riskBelowFour,
                    verdict = VolunteerVerdict.PUSH_TO_FIVE,
                    headlineRu = "Стоит ответить сегодня! Рывок на «5»",
                    detailRu = detail
                )
            }

            grade == 4 && riskBelowFour -> {
                OnDeskTacticalAdvice(
                    subjectName = subjName,
                    average = avg,
                    projectedGrade = grade,
                    distanceToFive = distToFive,
                    distanceAboveFour = distAboveFour,
                    fivesNeededForFive = fivesNeeded,
                    riskOfDropBelowFour = true,
                    verdict = VolunteerVerdict.GUARD_FOUR,
                    headlineRu = "Осторожно: «4» на грани ($avgStr)",
                    detailRu = "Одна «3» уронит балл до ${String.format(Locale.US, "%.2f", avgIfThree)}. Лучше поднять руку с готовым ответом на «5»."
                )
            }

            grade == 4 -> {
                OnDeskTacticalAdvice(
                    subjectName = subjName,
                    average = avg,
                    projectedGrade = grade,
                    distanceToFive = distToFive,
                    distanceAboveFour = distAboveFour,
                    fivesNeededForFive = fivesNeeded,
                    riskOfDropBelowFour = false,
                    verdict = VolunteerVerdict.PUSH_TO_FIVE,
                    headlineRu = "Уверенная «4» ($avgStr) — можно тянуть на «5»",
                    detailRu = "До порога «5» (${String.format(Locale.US, "%.2f", roundingLimits.five)}) осталось +$dist5Str (≈ ${fivesNeeded}×«5»)."
                )
            }

            else -> {
                val distToFour = (roundingLimits.four - avg).coerceAtLeast(0.0)
                OnDeskTacticalAdvice(
                    subjectName = subjName,
                    average = avg,
                    projectedGrade = grade,
                    distanceToFive = distToFive,
                    distanceAboveFour = distAboveFour,
                    fivesNeededForFive = fivesNeeded,
                    riskOfDropBelowFour = true,
                    verdict = VolunteerVerdict.RECOVERY_NEEDED,
                    headlineRu = "Нужно подтянуть балл ($avgStr)",
                    detailRu = "До уверенной «4» не хватает +${String.format(Locale.US, "%.2f", distToFour)}. Сегодня отличный шанс закрыть разрыв."
                )
            }
        }
    }

    private fun extractActivePeriodMarks(
        subjectSummary: SubjectSummary,
        studyPeriodMode: String,
        todayIso: String
    ): List<ru.mesh.expressive.data.model.MarkItem> {
        val candidatePeriods = SubjectSummary.filterPeriodsForStudyMode(subjectSummary.periods, studyPeriodMode)
        val activePeriod = candidatePeriods.firstOrNull { p ->
            p.startDate.isNotBlank() && p.endDate.isNotBlank() && todayIso in p.startDate..p.endDate
        } ?: candidatePeriods.lastOrNull { it.marks.isNotEmpty() || it.average > 0.0 }

        val periodMarks = if (activePeriod != null) {
            activePeriod.marks.ifEmpty {
                if (activePeriod.startDate.isNotBlank() && activePeriod.endDate.isNotBlank()) {
                    subjectSummary.marks.filter { m ->
                        val d = m.date.substringBefore("T").trim()
                        d.isNotBlank() && d in activePeriod.startDate..activePeriod.endDate
                    }
                } else {
                    emptyList()
                }
            }
        } else {
            subjectSummary.marks
        }
        return periodMarks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
    }
}

/**
 * M3 Expressive «Экран на парте» (v5.3.0):
 * - Живой 1-секундный таймер звонка и прогресс-бар
 * - Предмет + Имя Отчество учителя + кабинет
 * - Тактическая карточка «Отвечать сегодня?» + 1 тап в калькулятор оценок
 * - Личная заметка к уроку, ДЗ, вложения и стрелка в следующий кабинет
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnDeskFocusSheet(
    todayLessons: List<LessonScheduleItem>,
    tomorrowLessons: List<LessonScheduleItem>,
    homeworkList: List<HomeworkItem>,
    subjectSummaries: List<SubjectSummary>,
    roundingLimits: RoundingLimits,
    showWeightedGpa: Boolean,
    studyPeriodMode: String,
    subjectCustomization: SubjectCustomizationState,
    sessionManager: SessionManager?,
    onOpenCalculator: (SubjectSummary) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberExpressiveHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val todayIso = remember { LocalDate.now().toString() }
    val tomorrowIso = remember { LocalDate.now().plusDays(1).toString() }

    var nowTime by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowTime = LocalTime.now()
            delay(1000L)
        }
    }

    val resolved = remember(todayLessons, tomorrowLessons, nowTime) {
        OnDeskFocusHelper.resolveFocusLesson(
            todayLessons = todayLessons,
            tomorrowLessons = tomorrowLessons,
            nowTime = nowTime
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Шапка
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "На парте",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    if (resolved != null) {
                        val phaseText = when (resolved.phase) {
                            OnDeskLessonPhase.ONGOING -> "Идёт урок"
                            OnDeskLessonPhase.UPCOMING_TODAY -> "Следующий урок"
                            OnDeskLessonPhase.TOMORROW_FIRST -> "Первый урок завтра"
                        }
                        Text(
                            text = phaseText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            if (resolved == null) {
                Card(
                    shape = ExpressiveCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Уроков на сегодня и завтра нет",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Отличное время отдохнуть или закрыть хвосты по ДЗ.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                return@ModalBottomSheet
            }

            val lesson = resolved.lesson
            val displaySubject = SubjectCustomizationStore.formatDisplayName(lesson.subject, subjectCustomization)
                .ifBlank { "Урок" }
            val teacherNamePatronymic = remember(lesson.teacherName) {
                ProfileNameFormatter.formatTeacherNamePatronymic(lesson.teacherName)
            }
            val cleanRoom = lesson.room.trim()
                .removePrefix("каб.")
                .removePrefix("каб ")
                .trim()

            val matchedSubject = remember(lesson, subjectSummaries) {
                subjectSummaries.firstOrNull { s ->
                    (lesson.subjectId > 0L && s.subjectId == lesson.subjectId) ||
                        SubjectCustomizationStore.normalizeKey(s.subject) ==
                        SubjectCustomizationStore.normalizeKey(lesson.subject)
                }
            }

            val tacticalAdvice = remember(matchedSubject, roundingLimits, showWeightedGpa, studyPeriodMode, todayIso) {
                OnDeskFocusHelper.buildTacticalAdvice(
                    subjectSummary = matchedSubject,
                    roundingLimits = roundingLimits,
                    showWeightedGpa = showWeightedGpa,
                    studyPeriodMode = studyPeriodMode,
                    todayIso = todayIso
                )
            }

            // Главная карточка урока + таймер звонка
            Card(
                shape = ExpressiveCardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SubjectExpressiveIconBadge(
                            subjectName = lesson.subject,
                            state = subjectCustomization,
                            size = 46.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displaySubject,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (teacherNamePatronymic.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Person,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = teacherNamePatronymic,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (cleanRoom.isNotBlank()) {
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MeetingRoom,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "каб. $cleanRoom",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    // Табло обратного отсчёта + прогресс-бар
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = OnDeskFocusHelper.formatCountdownLabel(resolved),
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.primary
                            )
                            val timeSlot = listOf(lesson.startTime.take(5), lesson.endTime.take(5))
                                .filter { it.isNotBlank() }
                                .joinToString("–")
                            if (timeSlot.isNotBlank()) {
                                Text(
                                    text = timeSlot,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (resolved.phase != OnDeskLessonPhase.TOMORROW_FIRST) {
                            LinearProgressIndicator(
                                progress = { resolved.progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(PillShape),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        }
                    }
                }
            }

            // Тактическая карточка «Отвечать сегодня?»
            val (adviceBg, adviceFg) = when (tacticalAdvice.verdict) {
                VolunteerVerdict.PUSH_TO_FIVE ->
                    MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                VolunteerVerdict.HOLD_FIVE ->
                    MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                VolunteerVerdict.GUARD_FOUR ->
                    MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                VolunteerVerdict.RECOVERY_NEEDED ->
                    MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                VolunteerVerdict.NO_DATA ->
                    MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurface
            }

            Card(
                shape = ExpressiveCardShape,
                colors = CardDefaults.cardColors(containerColor = adviceBg),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Psychology,
                                contentDescription = null,
                                tint = adviceFg,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Отвечать сегодня?",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = adviceFg
                            )
                        }
                        if (tacticalAdvice.average > 0.0) {
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                            ) {
                                Text(
                                    text = "Ср. ${String.format(Locale.US, "%.2f", tacticalAdvice.average)}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = tacticalAdvice.headlineRu,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = adviceFg
                    )
                    Text(
                        text = tacticalAdvice.detailRu,
                        style = MaterialTheme.typography.bodySmall,
                        color = adviceFg.copy(alpha = 0.88f)
                    )
                    if (matchedSubject != null) {
                        Button(
                            onClick = {
                                haptics.tap()
                                onDismiss()
                                onOpenCalculator(matchedSubject)
                            },
                            shape = PillShape,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Calculate,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Открыть калькулятор оценок")
                        }
                    }
                }
            }

            // Заметка к уроку + ДЗ и файлы
            val fallbackDate = if (resolved.phase == OnDeskLessonPhase.TOMORROW_FIRST) tomorrowIso else todayIso
            val lessonNoteKey = remember(lesson, fallbackDate) {
                ScheduleExportHelper.buildLessonNoteKey(lesson, fallbackDate)
            }
            val lessonNoteText = remember(lessonNoteKey, sessionManager, lesson) {
                val fromSession = sessionManager?.getLessonNote(lessonNoteKey)?.first.orEmpty().trim()
                val studyId = StudyNotesStore.lessonIdentifier(lesson.id, fallbackDate, lesson.subject, lesson.lessonNumber)
                val fromStudy = StudyNotesStore.getNote(null, StudyNoteScope.LESSON, studyId).trim()
                listOf(fromSession, fromStudy).filter { it.isNotBlank() }.distinct().joinToString("\n")
            }

            val relatedHomeworks = remember(lesson, homeworkList, fallbackDate) {
                homeworkList.filter { hw ->
                    val subjOk = SubjectCustomizationStore.normalizeKey(hw.subject) ==
                        SubjectCustomizationStore.normalizeKey(lesson.subject)
                    if (!subjOk) return@filter false
                    val hwDate = listOf(hw.targetDate, hw.rawTargetDate, hw.dueDate, hw.date)
                        .map { it.trim().take(10) }
                        .firstOrNull { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
                    hwDate == null || hwDate == fallbackDate
                }
            }

            val hwText = remember(lesson, relatedHomeworks) {
                listOfNotNull(
                    lesson.homework?.trim()?.takeIf { it.isNotBlank() },
                    *relatedHomeworks.mapNotNull { it.description.trim().takeIf { d -> d.isNotBlank() } }.toTypedArray()
                ).distinct().joinToString("\n")
            }
            val filesCount = lesson.fileMaterials.size +
                relatedHomeworks.sumOf { it.attachments.size + it.teacherFiles.size }

            if (lessonNoteText.isNotBlank()) {
                Card(
                    shape = ExpressiveCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EditNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Ваша заметка к уроку",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = lessonNoteText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (hwText.isNotBlank() || filesCount > 0) {
                Card(
                    shape = ExpressiveCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Домашнее задание",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            if (filesCount > 0) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AttachFile,
                                            contentDescription = null,
                                            modifier = Modifier.size(12.dp),
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Text(
                                            text = "$filesCount ф.",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                        if (hwText.isNotBlank()) {
                            Text(
                                text = hwText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Нижняя строка: следующий урок и кабинет
            resolved.nextLesson?.let { next ->
                val nextName = SubjectCustomizationStore.formatDisplayName(next.subject, subjectCustomization)
                    .ifBlank { next.subject }
                val nextRoom = next.room.trim()
                    .removePrefix("каб.")
                    .removePrefix("каб ")
                    .trim()
                val nextText = buildString {
                    append("Дальше: $nextName")
                    if (nextRoom.isNotBlank()) append(" • каб. $nextRoom")
                }
                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = nextText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

package ru.mesh.expressive.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.model.AttendanceSummary
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.StudyPeriodOption
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshot
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveSheetCardShape
import ru.mesh.expressive.ui.theme.LocalIsDarkTheme
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.theme.ScoreBlueContainerDark
import ru.mesh.expressive.ui.theme.ScoreBlueContainerLight
import ru.mesh.expressive.ui.theme.ScoreBlueDark
import ru.mesh.expressive.ui.theme.ScoreBlueLight
import ru.mesh.expressive.ui.theme.ScoreGreenContainerDark
import ru.mesh.expressive.ui.theme.ScoreGreenContainerLight
import ru.mesh.expressive.ui.theme.ScoreGreenDark
import ru.mesh.expressive.ui.theme.ScoreGreenLight
import ru.mesh.expressive.ui.theme.ScoreOrangeContainerDark
import ru.mesh.expressive.ui.theme.ScoreOrangeContainerLight
import ru.mesh.expressive.ui.theme.ScoreOrangeDark
import ru.mesh.expressive.ui.theme.ScoreOrangeLight
import ru.mesh.expressive.ui.theme.ScoreRedContainerDark
import ru.mesh.expressive.ui.theme.ScoreRedContainerLight
import ru.mesh.expressive.ui.theme.ScoreRedDark
import ru.mesh.expressive.ui.theme.ScoreRedLight
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class TeacherStrictness(val labelRu: String) {
    LOYAL("Лояльный"),
    BALANCED("Сбалансированный"),
    STRICT("Строгий"),
}

data class TeacherProfileStats(
    val subject: String,
    val teacherName: String,
    val marksCount: Int,
    val averageMark: Double,
    val avgGradingLagDays: Double?,
    val lagSamplesCount: Int,
    val weight1Pct: Int,
    val weight2Pct: Int,
    val weight3PlusPct: Int,
    val topHighWeightWeekday: String?,
    val highWeightCount: Int,
    val strictness: TeacherStrictness,
)

data class SkipDayRisk(
    val dayOfWeek: DayOfWeek,
    val dayNameRu: String,
    val shortDayRu: String,
    val avgWeightPerDay: Double,
    val totalWeight: Double,
    val highWeightMarksCount: Int,
    val activeDaysCount: Int,
    val topSubjects: List<String>,
)

data class MissedHighWeightWork(
    val dateIso: String,
    val dateFormatted: String,
    val subjectKey: String,
    val subjectName: String,
    val affectedClassmates: Int,
    val totalClassmates: Int,
    val affectedFraction: Double,
    val summaryText: String,
)

enum class ClosureStatus {
    ATTESTED,
    PROTECTED,
    REACHABLE,
    AT_RISK,
    NO_DATA,
}

data class JournalClosureVerdict(
    val subject: String,
    val currentAverage: Double,
    val projectedFinalMark: Int,
    val remainingLessons: Int,
    val activePointsCount: Int,
    val urgentPointsCount: Int,
    val status: ClosureStatus,
    val verdictText: String,
)

/**
 * Чистый JVM-тестируемый движок аналитики:
 * 1) Профиль учителя (лаг проверки, распределение весов, день контрольных, строгость).
 * 2) Калькулятор пропуска (самый безопасный/опасный день недели + когортный детектор
 *    вероятно пропущенных контрольных работ по снимкам рейтинга одноклассников).
 * 3) Вердикт закрытия периода (точные оставшиеся уроки до endDate + точки + нужные оценки).
 */
object TeacherAndSkipAnalyticsEngine {

    private val SCHOOL_WEEKDAYS = listOf(
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
    )

    private val ATTESTATION_TOKENS = setOf(
        "АЗ", "А/З", "АТТ", "АТТ.", "АТТЕСТОВАН", "АТТЕСТОВАНА",
        "ЗАЧ", "ЗАЧ.", "ЗАЧЕТ", "ЗАЧЁТ", "З", "ОСВ", "ОСВ."
    )

    fun dayOfWeekNameRu(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "Понедельник"
        DayOfWeek.TUESDAY -> "Вторник"
        DayOfWeek.WEDNESDAY -> "Среда"
        DayOfWeek.THURSDAY -> "Четверг"
        DayOfWeek.FRIDAY -> "Пятница"
        DayOfWeek.SATURDAY -> "Суббота"
        DayOfWeek.SUNDAY -> "Воскресенье"
    }

    fun dayOfWeekShortRu(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "Пн"
        DayOfWeek.TUESDAY -> "Вт"
        DayOfWeek.WEDNESDAY -> "Ср"
        DayOfWeek.THURSDAY -> "Чт"
        DayOfWeek.FRIDAY -> "Пт"
        DayOfWeek.SATURDAY -> "Сб"
        DayOfWeek.SUNDAY -> "Вс"
    }

    fun parseIsoLocalDate(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        val clean = raw.trim().substringBefore('T').substringBefore(' ')
        if (clean.length != 10) return null
        return runCatching { LocalDate.parse(clean) }.getOrNull()
    }

    private fun formatShortRuDate(iso: String): String {
        val d = parseIsoLocalDate(iso) ?: return iso
        return String.format(Locale.US, "%02d.%02d", d.dayOfMonth, d.monthValue)
    }

    private fun resolveMarksForMode(
        subject: SubjectSummary,
        studyPeriodMode: String,
        todayIso: String,
    ): List<MarkItem> {
        if (subject.periods.isNotEmpty() && !studyPeriodMode.equals("AUTO", ignoreCase = true)) {
            val modePeriods = SubjectSummary.filterPeriodsForStudyMode(subject.periods, studyPeriodMode)
            if (modePeriods.isNotEmpty()) {
                val active = modePeriods.firstOrNull { p ->
                    p.startDate.isNotBlank() && p.endDate.isNotBlank() && todayIso in p.startDate..p.endDate
                } ?: modePeriods.lastOrNull { it.marks.isNotEmpty() }
                if (active != null) {
                    if (active.marks.isNotEmpty()) return active.marks
                    if (active.startDate.isNotBlank() && active.endDate.isNotBlank()) {
                        val byDate = subject.marks.filter { m ->
                            val d = m.date.substringBefore('T').trim()
                            d.isNotBlank() && d in active.startDate..active.endDate
                        }
                        if (byDate.isNotEmpty()) return byDate
                    }
                }
            }
        }
        return subject.marks
    }

    fun computeTeacherProfiles(
        subjects: List<SubjectSummary>,
        studyPeriodMode: String = "AUTO",
        showWeighted: Boolean = true,
        todayIso: String = LocalDate.now().toString(),
    ): List<TeacherProfileStats> {
        return subjects.mapNotNull { subj ->
            val rawMarks = resolveMarksForMode(subj, studyPeriodMode, todayIso)
            val validMarks = rawMarks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
            if (validMarks.isEmpty()) return@mapNotNull null

            val avg = SubjectSummary.computeMarksAverage(
                marksList = validMarks,
                showWeighted = showWeighted,
                fallback = subj.averageMark,
            )

            // Лаг проверки (createdAt - date), ограничен 0..30 дн.
            val lags = validMarks.mapNotNull { mark ->
                val lessonDate = parseIsoLocalDate(mark.date) ?: return@mapNotNull null
                val createdDate = parseIsoLocalDate(mark.createdAt) ?: return@mapNotNull null
                ChronoUnit.DAYS.between(lessonDate, createdDate).coerceIn(0L, 30L).toDouble()
            }
            val avgLag = if (lags.isNotEmpty()) lags.average() else null

            // Распределение весов (×1 / ×2 / ×3+)
            val total = validMarks.size
            val c1 = validMarks.count { it.weight < 1.5 }
            val c2 = validMarks.count { it.weight >= 1.5 && it.weight < 2.5 }
            val c3 = total - c1 - c2
            val p1 = ((c1 * 100.0) / total).roundToInt()
            val p2 = ((c2 * 100.0) / total).roundToInt()
            val p3 = (100 - p1 - p2).coerceAtLeast(0)

            // Самый частый день недели для работ с весом >= 2
            val highWeightMarks = validMarks.filter { it.weight >= 2.0 }
            val topHighDay = highWeightMarks
                .mapNotNull { parseIsoLocalDate(it.date)?.dayOfWeek }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedWith(compareByDescending<Map.Entry<DayOfWeek, Int>> { it.value }.thenBy { it.key.value })
                .firstOrNull()
                ?.key
                ?.let(::dayOfWeekNameRu)

            val strictness = when {
                avg >= 4.45 -> TeacherStrictness.LOYAL
                avg <= 3.75 -> TeacherStrictness.STRICT
                else -> TeacherStrictness.BALANCED
            }

            TeacherProfileStats(
                subject = subj.subject.ifBlank { "Предмет" },
                teacherName = subj.teacher.trim().ifBlank { "Учитель предмета" },
                marksCount = total,
                averageMark = avg,
                avgGradingLagDays = avgLag,
                lagSamplesCount = lags.size,
                weight1Pct = p1,
                weight2Pct = p2,
                weight3PlusPct = p3,
                topHighWeightWeekday = topHighDay,
                highWeightCount = highWeightMarks.size,
                strictness = strictness,
            )
        }.sortedWith(
            compareByDescending<TeacherProfileStats> { it.marksCount }
                .thenBy { it.subject.lowercase(Locale.ROOT) }
        )
    }

    /**
     * Ранжирует учебные дни Пн–Пт от самого безопасного (наименьший средний вес оценок)
     * к самому опасному (наибольший средний вес оценок).
     */
    fun computeSkipDayRisks(
        subjects: List<SubjectSummary>,
    ): List<SkipDayRisk> {
        val datedMarks = subjects.flatMap { subj ->
            subj.marks.mapNotNull { mark ->
                if (mark.isPoint && !mark.isPointExpired) return@mapNotNull null
                if (mark.effectiveValue !in 2..5) return@mapNotNull null
                val date = parseIsoLocalDate(mark.date) ?: return@mapNotNull null
                if (date.dayOfWeek !in SCHOOL_WEEKDAYS) return@mapNotNull null
                Triple(date, mark, subj.subject.ifBlank { mark.subject })
            }
        }
        if (datedMarks.isEmpty()) return emptyList()

        val minDate = datedMarks.minOf { it.first }
        val maxDate = datedMarks.maxOf { it.first }

        // Считаем сколько раз каждый день недели встречался в наблюдаемом диапазоне
        val occurrencesByDay = mutableMapOf<DayOfWeek, Int>()
        var cursor = minDate
        var guard = 0
        while (!cursor.isAfter(maxDate) && guard < 400) {
            if (cursor.dayOfWeek in SCHOOL_WEEKDAYS) {
                occurrencesByDay[cursor.dayOfWeek] = (occurrencesByDay[cursor.dayOfWeek] ?: 0) + 1
            }
            cursor = cursor.plusDays(1)
            guard++
        }

        return SCHOOL_WEEKDAYS.map { dow ->
            val items = datedMarks.filter { it.first.dayOfWeek == dow }
            val totalWeight = items.sumOf { it.second.weight.coerceAtLeast(1.0) }
            val activeDays = items.map { it.first }.distinct().size
            val denom = (occurrencesByDay[dow] ?: 0).coerceAtLeast(1)
            val avgWeight = totalWeight / denom
            val highWeightCount = items.count { it.second.weight >= 2.0 }
            val topSubjects = items
                .groupBy { it.third }
                .entries
                .sortedByDescending { (_, list) -> list.sumOf { it.second.weight.coerceAtLeast(1.0) } }
                .take(2)
                .map { it.key }
                .filter { it.isNotBlank() }

            SkipDayRisk(
                dayOfWeek = dow,
                dayNameRu = dayOfWeekNameRu(dow),
                shortDayRu = dayOfWeekShortRu(dow),
                avgWeightPerDay = avgWeight,
                totalWeight = totalWeight,
                highWeightMarksCount = highWeightCount,
                activeDaysCount = activeDays,
                topSubjects = topSubjects,
            )
        }.sortedWith(
            compareBy<SkipDayRisk> { it.avgWeightPerDay }
                .thenBy { it.highWeightMarksCount }
                .thenBy { it.dayOfWeek.value }
        )
    }

    /**
     * Кросс-проверка прошлых дней отсутствия по снимкам [ClassmateRatingDeltaStore]:
     * если в день пропуска у >= 50% одноклассников изменился балл по предмету X,
     * помечаем вероятно пропущенную контрольную/проверочную работу.
     */
    fun detectMissedHighWeightWorks(
        attendance: AttendanceSummary,
        snapshots: List<ClassmateRatingSnapshot>,
        subjectNamesById: Map<String, String> = emptyMap(),
        userSubjects: List<SubjectSummary> = emptyList(),
        minAffectedFraction: Double = 0.50,
    ): List<MissedHighWeightWork> {
        val absentDates = attendance.days
            .filter { !it.isFuture && (it.missedLessons.isNotEmpty() || it.hasIllness || it.plannedAbsence != null) }
            .mapNotNull { day ->
                val iso = day.rawDate.substringBefore('T').trim()
                if (parseIsoLocalDate(iso) != null) iso else null
            }
            .toSet()

        if (absentDates.isEmpty() || snapshots.isEmpty()) return emptyList()

        val userHighWeightByDateAndSubject = userSubjects.flatMap { subj ->
            subj.marks.mapNotNull { m ->
                if (m.weight < 2.0) return@mapNotNull null
                val iso = m.date.substringBefore('T').trim()
                if (iso.isBlank()) return@mapNotNull null
                val key = subj.subjectId.takeIf { it > 0L }?.toString() ?: subj.subject.lowercase(Locale.ROOT)
                iso to key
            }
        }.toSet()

        val periodPriority = mapOf(
            RatingDeltaPeriod.YEAR to 0,
            RatingDeltaPeriod.SEMESTER to 1,
            RatingDeltaPeriod.MONTH to 2,
        )

        val subjectSnapshots = snapshots
            .filter {
                it.subjectKey.isNotBlank() &&
                    !it.subjectKey.equals(ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, ignoreCase = true)
            }
            .groupBy { it.period to it.subjectKey }
            .entries
            .sortedBy { periodPriority[it.key.first] ?: 9 }

        val detected = LinkedHashMap<Pair<String, String>, MissedHighWeightWork>()

        for ((_, seriesRaw) in subjectSnapshots) {
            val series = seriesRaw
                .filter { parseIsoLocalDate(it.dateIso) != null }
                .sortedBy { it.dateIso }
            if (series.size < 2) continue

            val subjectKey = series.first().subjectKey
            val subjectName = subjectNamesById[subjectKey]
                ?: userSubjects.firstOrNull { it.subjectId.toString() == subjectKey }?.subject
                ?: subjectKey

            for (i in 1 until series.size) {
                val prev = series[i - 1]
                val curr = series[i]
                val matchedAbsentDate = findMatchingAbsentDate(
                    prevDateIso = prev.dateIso,
                    currDateIso = curr.dateIso,
                    absentDates = absentDates,
                ) ?: continue

                if ((matchedAbsentDate to subjectKey) in userHighWeightByDateAndSubject) continue
                if ((matchedAbsentDate to subjectName.lowercase(Locale.ROOT)) in userHighWeightByDateAndSubject) continue
                if ((matchedAbsentDate to subjectKey) in detected) continue

                val prevMap = prev.entries
                    .filter { !it.isCurrentUser && it.averageMark > 0.0 }
                    .associateBy { ClassmateRatingDeltaStore.studentKey(it) }
                val currEntries = curr.entries.filter { !it.isCurrentUser && it.averageMark > 0.0 }

                var totalCompared = 0
                var changedCount = 0
                for (entry in currEntries) {
                    val key = ClassmateRatingDeltaStore.studentKey(entry)
                    val prevEntry = prevMap[key] ?: continue
                    totalCompared++
                    if (abs(entry.averageMark - prevEntry.averageMark) >= ClassmateRatingDeltaStore.DELTA_EPS) {
                        changedCount++
                    }
                }
                if (totalCompared < 2) continue
                val fraction = changedCount.toDouble() / totalCompared.toDouble()
                if (fraction >= minAffectedFraction) {
                    val formattedDate = formatShortRuDate(matchedAbsentDate)
                    detected[matchedAbsentDate to subjectKey] = MissedHighWeightWork(
                        dateIso = matchedAbsentDate,
                        dateFormatted = formattedDate,
                        subjectKey = subjectKey,
                        subjectName = subjectName,
                        affectedClassmates = changedCount,
                        totalClassmates = totalCompared,
                        affectedFraction = fraction,
                        summaryText = "Вероятно пропущена работа по «$subjectName» за $formattedDate",
                    )
                }
            }
        }

        return detected.values.sortedByDescending { it.dateIso }
    }

    private fun findMatchingAbsentDate(
        prevDateIso: String,
        currDateIso: String,
        absentDates: Set<String>,
    ): String? {
        if (currDateIso in absentDates) return currDateIso
        val prevD = parseIsoLocalDate(prevDateIso) ?: return null
        val currD = parseIsoLocalDate(currDateIso) ?: return null
        val gap = ChronoUnit.DAYS.between(prevD, currD)
        if (gap !in 1L..3L) return null
        var d = currD
        while (d.isAfter(prevD)) {
            val iso = d.toString()
            if (iso in absentDates) return iso
            d = d.minusDays(1)
        }
        return null
    }

    /**
     * Считает оставшиеся уроки по каждому предмету до `periodEndDateIso`
     * (по частоте дней недели из `weekSchedule`, исключая выходные) + проверяет точки и итоговый прогноз.
     */
    fun computeJournalClosureVerdicts(
        subjects: List<SubjectSummary>,
        weekSchedule: Map<String, List<LessonScheduleItem>>,
        periodEndDateIso: String,
        todayIso: String = LocalDate.now().toString(),
        roundingLimits: RoundingLimits = RoundingLimits(),
        showWeighted: Boolean = true,
    ): List<JournalClosureVerdict> {
        val today = parseIsoLocalDate(todayIso) ?: LocalDate.now()
        val endDate = parseIsoLocalDate(periodEndDateIso)

        // Строим карту: normalizedSubject -> Map<DayOfWeek, avgLessonsPerDay>
        val scheduleBySubjectAndDay = buildSubjectWeekdayFrequency(weekSchedule)

        // Считаем сколько каждого дня недели (Пн–Пт) осталось в (today, endDate]
        val remainingWeekdays = mutableMapOf<DayOfWeek, Int>()
        if (endDate != null && endDate.isAfter(today)) {
            var cursor = today.plusDays(1)
            var guard = 0
            while (!cursor.isAfter(endDate) && guard < 250) {
                if (cursor.dayOfWeek in SCHOOL_WEEKDAYS) {
                    remainingWeekdays[cursor.dayOfWeek] = (remainingWeekdays[cursor.dayOfWeek] ?: 0) + 1
                }
                cursor = cursor.plusDays(1)
                guard++
            }
        }

        return subjects.map { subj ->
            val subjectKey = subj.subject.trim().lowercase(Locale.ROOT)
            val freqMap = scheduleBySubjectAndDay[subjectKey].orEmpty()
            val remainingLessons = if (endDate != null && endDate.isAfter(today)) {
                val exactSum = remainingWeekdays.entries.sumOf { (dow, occ) ->
                    (freqMap[dow] ?: 0.0) * occ
                }
                exactSum.roundToInt()
            } else {
                0
            }

            val validMarks = subj.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
            val avg = SubjectSummary.computeMarksAverage(
                marksList = validMarks,
                showWeighted = showWeighted,
                fallback = subj.averageMark,
            )
            val projectedMark = roundingLimits.resolveFinalMark(avg)

            val activePoints = subj.marks.filter { m ->
                val hasPoint = m.isPoint || !m.pointDate.isNullOrBlank() || m.rawValue.endsWith(".") || m.rawValue == "."
                hasPoint && !m.isPointExpired
            }
            val urgentPoints = activePoints.count { m ->
                val pDate = parseIsoLocalDate(m.pointDate ?: m.date)
                if (pDate != null) {
                    val daysLeft = ChronoUnit.DAYS.between(today, pDate)
                    daysLeft in 0L..3L
                } else {
                    false
                }
            }

            val isAttested = isSubjectAttested(subj)
            if (isAttested) {
                val markSuffix = subj.finalMark?.takeIf { it.isNotBlank() }?.let { " («$it»)" } ?: ""
                return@map JournalClosureVerdict(
                    subject = subj.subject,
                    currentAverage = avg,
                    projectedFinalMark = subj.finalMark?.toIntOrNull() ?: projectedMark,
                    remainingLessons = remainingLessons,
                    activePointsCount = activePoints.size,
                    urgentPointsCount = urgentPoints,
                    status = ClosureStatus.ATTESTED,
                    verdictText = "Аттестация выставлена$markSuffix",
                )
            }

            if (avg <= 0.0 || validMarks.isEmpty()) {
                val remText = if (remainingLessons > 0) "Осталось ~$remainingLessons ур. • нет оценок" else "Нет выставленных оценок"
                return@map JournalClosureVerdict(
                    subject = subj.subject,
                    currentAverage = 0.0,
                    projectedFinalMark = 0,
                    remainingLessons = remainingLessons,
                    activePointsCount = activePoints.size,
                    urgentPointsCount = urgentPoints,
                    status = ClosureStatus.NO_DATA,
                    verdictText = remText,
                )
            }

            val totalWeight = if (showWeighted) validMarks.sumOf { it.weight.coerceAtLeast(1.0) } else validMarks.size.toDouble()
            val weightedSum = if (showWeighted) validMarks.sumOf { it.effectiveValue * it.weight.coerceAtLeast(1.0) } else validMarks.sumOf { it.effectiveValue }.toDouble()

            val pointsSuffix = if (activePoints.isNotEmpty()) " • точек: ${activePoints.size}" else ""
            val remPrefix = if (remainingLessons > 0) "Осталось ~$remainingLessons ур." else "Период завершается"

            // Если уже «5»
            if (projectedMark >= 5) {
                val margin = avg - roundingLimits.five
                val isProtected = activePoints.isEmpty() && (margin >= 0.15 || remainingLessons == 0)
                val status = if (isProtected) ClosureStatus.PROTECTED else ClosureStatus.REACHABLE
                val text = if (isProtected) {
                    "Итоговая «5» защищена"
                } else {
                    "$remPrefix • держим «5»$pointsSuffix"
                }
                return@map JournalClosureVerdict(
                    subject = subj.subject,
                    currentAverage = avg,
                    projectedFinalMark = 5,
                    remainingLessons = remainingLessons,
                    activePointsCount = activePoints.size,
                    urgentPointsCount = urgentPoints,
                    status = status,
                    verdictText = text,
                )
            }

            // Пытаемся дотянуть до следующей оценки (5 если сейчас 4, 4 если сейчас 3, 3 если сейчас 2)
            val nextGrade = (projectedMark + 1).coerceAtMost(5)
            val nextThreshold = roundingLimits.thresholdFor(nextGrade)
            val neededFives = computeNeededFives(
                weightedSum = weightedSum,
                totalWeight = totalWeight,
                targetThreshold = nextThreshold,
            )

            val neededWord = if (neededFives == 1) "нужна" else "нужно"
            val status = when {
                activePoints.isNotEmpty() || projectedMark <= 2 -> ClosureStatus.AT_RISK
                neededFives in 1..2 && (remainingLessons == 0 || neededFives <= remainingLessons) -> ClosureStatus.REACHABLE
                avg - roundingLimits.thresholdFor(projectedMark) >= 0.18 -> ClosureStatus.PROTECTED
                else -> ClosureStatus.AT_RISK
            }

            val verdict = when {
                neededFives in 1..4 ->
                    "$remPrefix • до «$nextGrade» $neededWord ${neededFives}×5$pointsSuffix"
                activePoints.isEmpty() && (avg - roundingLimits.thresholdFor(projectedMark) >= 0.18) ->
                    "Итоговая «$projectedMark» защищена"
                else ->
                    "$remPrefix • итог «$projectedMark»$pointsSuffix"
            }

            JournalClosureVerdict(
                subject = subj.subject,
                currentAverage = avg,
                projectedFinalMark = projectedMark,
                remainingLessons = remainingLessons,
                activePointsCount = activePoints.size,
                urgentPointsCount = urgentPoints,
                status = status,
                verdictText = verdict,
            )
        }.sortedWith(
            compareBy<JournalClosureVerdict> { statusSortOrder(it.status) }
                .thenByDescending { it.activePointsCount }
                .thenBy { it.subject.lowercase(Locale.ROOT) }
        )
    }

    private fun statusSortOrder(status: ClosureStatus): Int = when (status) {
        ClosureStatus.AT_RISK -> 0
        ClosureStatus.REACHABLE -> 1
        ClosureStatus.PROTECTED -> 2
        ClosureStatus.NO_DATA -> 3
        ClosureStatus.ATTESTED -> 4
    }

    private fun computeNeededFives(
        weightedSum: Double,
        totalWeight: Double,
        targetThreshold: Double,
    ): Int {
        if (totalWeight <= 0.0) return 0
        if (weightedSum / totalWeight >= targetThreshold - 1e-9) return 0
        val denom = 5.0 - targetThreshold
        if (denom <= 1e-6) return 99
        val exact = (targetThreshold * totalWeight - weightedSum) / denom
        return ceil(exact - 1e-9).toInt().coerceAtLeast(1)
    }

    private fun isSubjectAttested(subject: SubjectSummary): Boolean {
        if (!subject.finalMark.isNullOrBlank()) return true
        if (subject.marks.isEmpty()) return false
        val tokens = subject.marks
            .map { it.rawValue.trim().uppercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        return tokens.all { it in ATTESTATION_TOKENS }
    }

    private fun buildSubjectWeekdayFrequency(
        weekSchedule: Map<String, List<LessonScheduleItem>>,
    ): Map<String, Map<DayOfWeek, Double>> {
        if (weekSchedule.isEmpty()) return emptyMap()
        val datesPerWeekday = mutableMapOf<DayOfWeek, MutableSet<LocalDate>>()
        val countsPerSubjectAndDay = mutableMapOf<String, MutableMap<DayOfWeek, Int>>()

        weekSchedule.forEach { (dateStr, lessons) ->
            val date = parseIsoLocalDate(dateStr) ?: return@forEach
            val dow = date.dayOfWeek
            if (dow !in SCHOOL_WEEKDAYS) return@forEach
            datesPerWeekday.getOrPut(dow) { mutableSetOf() }.add(date)

            lessons.filter { !it.isCanceled && !it.isExtraActivity }.forEach { lesson ->
                val key = lesson.subject.trim().lowercase(Locale.ROOT)
                if (key.isBlank()) return@forEach
                val subjMap = countsPerSubjectAndDay.getOrPut(key) { mutableMapOf() }
                subjMap[dow] = (subjMap[dow] ?: 0) + 1
            }
        }

        return countsPerSubjectAndDay.mapValues { (_, dayMap) ->
            dayMap.mapValues { (dow, totalCount) ->
                val daySamples = (datesPerWeekday[dow]?.size ?: 1).coerceAtLeast(1)
                totalCount.toDouble() / daySamples.toDouble()
            }
        }
    }
}

private enum class TeacherSkipTab(val titleRu: String) {
    TEACHERS("Учителя"),
    SKIPS("Пропуски"),
    CLOSURE("Закрытие"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeacherAndSkipAnalyticsSheet(
    subjectSummaries: List<SubjectSummary>,
    attendance: AttendanceSummary,
    weekSchedule: Map<String, List<LessonScheduleItem>>,
    selectedPeriod: StudyPeriodOption,
    studyPeriodMode: String,
    roundingLimits: RoundingLimits,
    showWeightedGpa: Boolean,
    todayDateIso: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberExpressiveHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember { mutableStateOf(TeacherSkipTab.TEACHERS) }

    val teacherStats = remember(subjectSummaries, studyPeriodMode, showWeightedGpa, todayDateIso) {
        TeacherAndSkipAnalyticsEngine.computeTeacherProfiles(
            subjects = subjectSummaries,
            studyPeriodMode = studyPeriodMode,
            showWeighted = showWeightedGpa,
            todayIso = todayDateIso,
        )
    }

    val skipDayRisks = remember(subjectSummaries) {
        TeacherAndSkipAnalyticsEngine.computeSkipDayRisks(subjectSummaries)
    }

    val missedWorks = remember(attendance, subjectSummaries, context) {
        val snapshots = runCatching { ClassmateRatingDeltaStore.listAllSnapshots(context) }.getOrDefault(emptyList())
        val namesMap = subjectSummaries
            .filter { it.subjectId > 0L }
            .associate { it.subjectId.toString() to it.subject }
        TeacherAndSkipAnalyticsEngine.detectMissedHighWeightWorks(
            attendance = attendance,
            snapshots = snapshots,
            subjectNamesById = namesMap,
            userSubjects = subjectSummaries,
        )
    }

    val closureVerdicts = remember(subjectSummaries, weekSchedule, selectedPeriod, todayDateIso, roundingLimits, showWeightedGpa) {
        TeacherAndSkipAnalyticsEngine.computeJournalClosureVerdicts(
            subjects = subjectSummaries,
            weekSchedule = weekSchedule,
            periodEndDateIso = selectedPeriod.endDate,
            todayIso = todayDateIso,
            roundingLimits = roundingLimits,
            showWeighted = showWeightedGpa,
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Заголовок
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Box(
                        modifier = Modifier.size(38.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Insights,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Учителя и пропуски",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = selectedPeriod.title.ifBlank { "Текущий период" },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 3 вкладки
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                ExpressiveChipSegmentedToggle(
                    items = TeacherSkipTab.entries,
                    selectedItem = activeTab,
                    onItemSelected = {
                        haptics.tabSwitch()
                        activeTab = it
                    },
                    label = { it.titleRu },
                    icon = { tab ->
                        when (tab) {
                            TeacherSkipTab.TEACHERS -> Icons.Rounded.PersonSearch
                            TeacherSkipTab.SKIPS -> Icons.Rounded.EventBusy
                            TeacherSkipTab.CLOSURE -> Icons.Rounded.CalendarMonth
                        }
                    },
                )
            }

            when (activeTab) {
                TeacherSkipTab.TEACHERS -> TeacherProfilesTabContent(teacherStats)
                TeacherSkipTab.SKIPS -> SkipCalculatorTabContent(skipDayRisks, missedWorks)
                TeacherSkipTab.CLOSURE -> JournalClosureTabContent(closureVerdicts, selectedPeriod)
            }
        }
    }
}

@Composable
private fun TeacherProfilesTabContent(stats: List<TeacherProfileStats>) {
    val isDark = LocalIsDarkTheme.current
    if (stats.isEmpty()) {
        ExpressiveEmptyState(
            title = "Пока нет данных по учителям",
            subtitle = "Появится аналитика, как только в выбранном периоде будут выставлены оценки",
            icon = Icons.Rounded.PersonSearch,
        )
        return
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        items(stats, key = { "teacher_${it.subject}" }) { item ->
            val (badgeBg, badgeFg) = when (item.strictness) {
                TeacherStrictness.LOYAL ->
                    if (isDark) ScoreGreenContainerDark to ScoreGreenDark else ScoreGreenContainerLight to ScoreGreenLight
                TeacherStrictness.BALANCED ->
                    if (isDark) ScoreBlueContainerDark to ScoreBlueDark else ScoreBlueContainerLight to ScoreBlueLight
                TeacherStrictness.STRICT ->
                    if (isDark) ScoreRedContainerDark to ScoreRedDark else ScoreRedContainerLight to ScoreRedLight
            }

            Surface(
                shape = ExpressiveSheetCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = item.subject,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.teacherName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Surface(shape = PillShape, color = badgeBg) {
                            Text(
                                text = "${item.strictness.labelRu} • ${String.format(Locale.US, "%.2f", item.averageMark)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }

                    // Полоса распределения весов ×1 / ×2 / ×3+
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(PillShape),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (item.weight1Pct > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(item.weight1Pct.toFloat())
                                    .height(7.dp)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                        if (item.weight2Pct > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(item.weight2Pct.toFloat())
                                    .height(7.dp)
                                    .background(MaterialTheme.colorScheme.tertiary)
                            )
                        }
                        if (item.weight3PlusPct > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(item.weight3PlusPct.toFloat())
                                    .height(7.dp)
                                    .background(MaterialTheme.colorScheme.error)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Веса: ×1 ${item.weight1Pct}% · ×2 ${item.weight2Pct}% · ×3+ ${item.weight3PlusPct}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${item.marksCount} оц.",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val lagText = item.avgGradingLagDays?.let {
                            "Проверка: ~${String.format(Locale.US, "%.1f", it)} дн."
                        } ?: "Проверка: нет дат"
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = lagText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        item.topHighWeightWeekday?.let { dayName ->
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Text(
                                    text = "КР чаще: $dayName",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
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
private fun SkipCalculatorTabContent(
    risks: List<SkipDayRisk>,
    missedWorks: List<MissedHighWeightWork>,
) {
    val isDark = LocalIsDarkTheme.current
    if (risks.isEmpty() && missedWorks.isEmpty()) {
        ExpressiveEmptyState(
            title = "Недостаточно данных для расчёта",
            subtitle = "Нужны оценки с датами, чтобы определить самый безопасный день недели",
            icon = Icons.Rounded.EventBusy,
        )
        return
    }

    val safest = risks.firstOrNull()
    val riskiest = risks.lastOrNull()
    val maxWeight = risks.maxOfOrNull { it.avgWeightPerDay }?.coerceAtLeast(0.1) ?: 1.0

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        if (safest != null && riskiest != null) {
            item(key = "skip_summary_banner") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val safeBg = if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight
                    val safeFg = if (isDark) ScoreGreenDark else ScoreGreenLight
                    val riskBg = if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
                    val riskFg = if (isDark) ScoreRedDark else ScoreRedLight

                    Surface(
                        shape = ExpressiveSheetCardShape,
                        color = safeBg,
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "Самый безопасный",
                                style = MaterialTheme.typography.labelSmall,
                                color = safeFg,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = safest.dayNameRu,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = safeFg,
                            )
                            Text(
                                text = "~${String.format(Locale.US, "%.1f", safest.avgWeightPerDay)} вес./день",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = safeFg.copy(alpha = 0.85f),
                            )
                        }
                    }

                    Surface(
                        shape = ExpressiveSheetCardShape,
                        color = riskBg,
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "Опасный день",
                                style = MaterialTheme.typography.labelSmall,
                                color = riskFg,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = riskiest.dayNameRu,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = riskFg,
                            )
                            Text(
                                text = "~${String.format(Locale.US, "%.1f", riskiest.avgWeightPerDay)} вес./день",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = riskFg.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            }
        }

        items(risks, key = { "skip_day_${it.dayOfWeek.name}" }) { day ->
            val progress = (day.avgWeightPerDay / maxWeight).toFloat().coerceIn(0.05f, 1f)
            val barColor = when {
                day == safest -> if (isDark) ScoreGreenDark else ScoreGreenLight
                day == riskiest -> if (isDark) ScoreRedDark else ScoreRedLight
                else -> MaterialTheme.colorScheme.primary
            }

            Surface(
                shape = ExpressiveSheetCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = day.dayNameRu,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "~${String.format(Locale.US, "%.1f", day.avgWeightPerDay)} вес./день • КР: ${day.highWeightMarksCount}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(PillShape),
                        color = barColor,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    )
                    if (day.topSubjects.isNotEmpty()) {
                        Text(
                            text = "Чаще ставят: ${day.topSubjects.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (missedWorks.isNotEmpty()) {
            item(key = "missed_works_header") {
                Text(
                    text = "Вероятно пропущенные работы (по рейтингу класса)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            items(missedWorks, key = { "missed_${it.dateIso}_${it.subjectKey}" }) { work ->
                val warnBg = if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                val warnFg = if (isDark) ScoreOrangeDark else ScoreOrangeLight
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = warnBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = warnFg,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = work.summaryText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = warnFg,
                            )
                            val pct = (work.affectedFraction * 100).roundToInt()
                            Text(
                                text = "Сдвиг у ${work.affectedClassmates} из ${work.totalClassmates} одноклассников ($pct%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = warnFg.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JournalClosureTabContent(
    verdicts: List<JournalClosureVerdict>,
    selectedPeriod: StudyPeriodOption,
) {
    val isDark = LocalIsDarkTheme.current
    if (verdicts.isEmpty()) {
        ExpressiveEmptyState(
            title = "Нет предметов для расчёта",
            subtitle = "Выберите учебный период с выставленными оценками",
            icon = Icons.Rounded.CalendarMonth,
        )
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        if (selectedPeriod.endDate.isNotBlank()) {
            item(key = "closure_period_hint") {
                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Расчёт до окончания периода (${selectedPeriod.endDate}) по текущему расписанию",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }

        items(verdicts, key = { "closure_${it.subject}" }) { item ->
            val (pillBg, pillFg, icon) = when (item.status) {
                ClosureStatus.ATTESTED -> Triple(
                    if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight,
                    if (isDark) ScoreBlueDark else ScoreBlueLight,
                    Icons.Rounded.CheckCircle,
                )
                ClosureStatus.PROTECTED -> Triple(
                    if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight,
                    if (isDark) ScoreGreenDark else ScoreGreenLight,
                    Icons.Rounded.Shield,
                )
                ClosureStatus.REACHABLE -> Triple(
                    if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight,
                    if (isDark) ScoreOrangeDark else ScoreOrangeLight,
                    Icons.Rounded.Insights,
                )
                ClosureStatus.AT_RISK -> Triple(
                    if (isDark) ScoreRedContainerDark else ScoreRedContainerLight,
                    if (isDark) ScoreRedDark else ScoreRedLight,
                    Icons.Rounded.WarningAmber,
                )
                ClosureStatus.NO_DATA -> Triple(
                    MaterialTheme.colorScheme.surfaceContainerLow,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    Icons.Rounded.Schedule,
                )
            }

            Surface(
                shape = ExpressiveSheetCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(shape = PillShape, color = pillBg) {
                        Box(
                            modifier = Modifier.size(34.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = pillFg,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.subject,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = item.verdictText,
                            style = MaterialTheme.typography.labelMedium,
                            color = pillFg,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (item.currentAverage > 0.0) {
                        Text(
                            text = String.format(Locale.US, "%.2f", item.currentAverage),
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

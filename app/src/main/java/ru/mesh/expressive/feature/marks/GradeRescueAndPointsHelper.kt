package ru.mesh.expressive.feature.marks

import ru.mesh.expressive.data.model.AttendanceSummary
import ru.mesh.expressive.data.model.AttendanceType
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Элемент плана спасения оценки по одному предмету (#1).
 */
data class GradeRescueItem(
    val subject: String,
    val subjectId: Long = 0L,
    val currentAvg: Double,
    val targetGpa: Double,
    val gap: Double,
    val recommendedGrade: Int,
    val minMarksWeight1: Int,
    val minMarksWeight2: Int,
    val minFivesWeight1: Int,
    val minFivesWeight2: Int,
    val minFoursWeight1: Int?,
    val projectedAvgWeight1: Double,
    val currentTotalWeight: Double,
)

/**
 * Активная (неистёкшая) оценка с точкой и обратным отсчётом до фиксации (#3).
 */
data class HotPointMarkItem(
    val markId: String,
    val subject: String,
    val subjectId: Long = 0L,
    val displayMark: String,
    val numericValue: Int,
    val weight: Double,
    val topic: String,
    val comment: String?,
    val pointDateIso: String,
    val pointDateDisplay: String,
    val daysLeft: Int,
    val isUrgent: Boolean,
    val mark: MarkItem,
)

/**
 * Статистика пропусков по конкретному предмету и флаг превышения порога риска (#10).
 */
data class SubjectAbsenceStat(
    val subject: String,
    val totalLessons: Int,
    val missedLessons: Int,
    val unexcusedMissed: Int,
    val excusedMissed: Int,
    val absencePercent: Double,
    val isWarning: Boolean,
    val isEstimatedTotal: Boolean = false,
)

/**
 * Pure JVM-testable вычисления для:
 * - #1 «План спасения оценок» ([computeGradeRescuePlan])
 * - #3 «Горящие точки (долги)» ([collectHotPointMarks])
 * - #10 «Риск пропусков по предметам» ([computeSubjectAbsenceStats])
 * - #2 генерация контекстных промптов для разбора с ИИ ([buildGradeRescueAiPrompt], [buildLowMarkAiPrompt])
 */
object GradeRescueAndPointsHelper {

    private const val EPS = 1e-9
    private const val MAX_SIMULATED_MARKS = 500
    private val RU_DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale("ru"))
    private val ISO_REGEX = Regex("""^(\d{4})-(\d{2})-(\d{2})""")
    private val RU_DOT_REGEX = Regex("""^(\d{1,2})\.(\d{1,2})\.(\d{4})""")
    private val SLASH_REGEX = Regex("""^(\d{1,2})/(\d{1,2})/(\d{4})""")

    /**
     * #1: Для каждого предмета со средним баллом `< targetGpa` (и `> 0.0`) вычисляет
     * минимальное число пятёрок (вес 1 и вес 2) или четвёрок (если `targetGpa <= 3.75`),
     * необходимое для достижения `>= targetGpa`.
     * Сортировка: от самых простых (`minMarksWeight1`, затем минимальный разрыв `targetGpa - currentAvg`).
     */
    fun computeGradeRescuePlan(
        subjects: List<SubjectSummary>,
        targetGpa: Double,
        showWeighted: Boolean = true,
    ): List<GradeRescueItem> {
        if (targetGpa <= 2.0 || targetGpa >= 5.0 - EPS) return emptyList()

        val useFours = targetGpa <= 3.75 + EPS
        val recommendedGrade = if (useFours) 4 else 5

        return subjects.mapNotNull { subj ->
            val stats = resolveSubjectScoreStats(subj, showWeighted) ?: return@mapNotNull null
            val (weightedSum, totalWeight, currentAvg) = stats
            if (currentAvg <= 0.0 || currentAvg >= targetGpa - EPS) return@mapNotNull null

            val minFivesW1 = computeNeededCount(weightedSum, totalWeight, 5, 1.0, targetGpa)
                ?: return@mapNotNull null
            val minFivesW2 = computeNeededCount(weightedSum, totalWeight, 5, 2.0, targetGpa)
                ?: return@mapNotNull null

            val minFoursW1 = if (useFours) {
                computeNeededCount(weightedSum, totalWeight, 4, 1.0, targetGpa)
            } else {
                null
            }
            val minFoursW2 = if (useFours) {
                computeNeededCount(weightedSum, totalWeight, 4, 2.0, targetGpa)
            } else {
                null
            }

            val minMarksW1 = if (useFours && minFoursW1 != null) minFoursW1 else minFivesW1
            val minMarksW2 = if (useFours && minFoursW2 != null) minFoursW2 else minFivesW2
            val effectiveRecGrade = if (useFours && minFoursW1 != null) recommendedGrade else 5
            val projected = (weightedSum + minMarksW1 * effectiveRecGrade.toDouble()) /
                (totalWeight + minMarksW1.toDouble())

            GradeRescueItem(
                subject = subj.subject.trim().ifBlank { "Предмет" },
                subjectId = subj.subjectId,
                currentAvg = currentAvg,
                targetGpa = targetGpa,
                gap = (targetGpa - currentAvg).coerceAtLeast(0.0),
                recommendedGrade = effectiveRecGrade,
                minMarksWeight1 = minMarksW1,
                minMarksWeight2 = minMarksW2,
                minFivesWeight1 = minFivesW1,
                minFivesWeight2 = minFivesW2,
                minFoursWeight1 = minFoursW1,
                projectedAvgWeight1 = projected,
                currentTotalWeight = totalWeight,
            )
        }.sortedWith(
            compareBy<GradeRescueItem> { it.minMarksWeight1 }
                .thenBy { it.gap }
                .thenBy { it.subject }
        )
    }

    /**
     * #3: Сканирует все активные (неистёкшие) оценки с точкой, парсит `pointDate`
     * (`yyyy-MM-dd` или `dd.MM.yyyy`), вычисляет `daysLeft` относительно [todayEpochDay],
     * помечает `isUrgent = daysLeft in 0..urgentWithinDays` и сортирует по ближайшему дедлайну.
     */
    fun collectHotPointMarks(
        subjects: List<SubjectSummary>,
        todayEpochDay: Long = LocalDate.now().toEpochDay(),
        urgentWithinDays: Int = 2,
    ): List<HotPointMarkItem> {
        val safeUrgentDays = urgentWithinDays.coerceAtLeast(0)
        val seenKeys = hashSetOf<String>()
        val results = mutableListOf<HotPointMarkItem>()

        for (subj in subjects) {
            val allMarks = if (subj.marks.isNotEmpty()) {
                subj.marks
            } else {
                subj.periods.flatMap { it.marks }
            }

            for (mark in allMarks) {
                val hasPoint = mark.isPoint ||
                    !mark.pointDate.isNullOrBlank() ||
                    mark.rawValue.trim().endsWith(".") ||
                    mark.rawValue.trim() == "."
                if (!hasPoint) continue

                val subjectName = mark.subject.trim().ifBlank { subj.subject.trim() }.ifBlank { "Предмет" }
                val subjectId = if (mark.subjectId > 0L) mark.subjectId else subj.subjectId

                val dedupKey = if (mark.id.isNotBlank()) {
                    "id:${mark.id}"
                } else {
                    "k:${subjectName.lowercase(Locale("ru"))}|${mark.date}|${mark.pointDate.orEmpty()}|${mark.rawValue}|${mark.value}"
                }
                if (!seenKeys.add(dedupKey)) continue

                val explicitPointEpoch = parseFlexibleEpochDay(mark.pointDate)
                val fallbackDateEpoch = if (explicitPointEpoch == null) {
                    parseFlexibleEpochDay(mark.date)?.plus(14L)
                } else {
                    null
                }
                val deadlineEpoch = explicitPointEpoch ?: fallbackDateEpoch

                val daysLeft = if (deadlineEpoch != null) {
                    val diff = (deadlineEpoch - todayEpochDay).toInt()
                    if (diff < 0) continue // Уже истекла относительно todayEpochDay
                    diff
                } else {
                    if (mark.isPointExpired) continue
                    Int.MAX_VALUE
                }

                val deadlineDate = deadlineEpoch?.let { LocalDate.ofEpochDay(it) }
                val isoDate = deadlineDate?.toString() ?: mark.pointDate.orEmpty().trim()
                val displayDate = deadlineDate?.format(RU_DATE_FORMAT) ?: mark.pointDate.orEmpty().trim()

                val rawTrim = mark.rawValue.trim()
                val rawNum = rawTrim.removeSuffix(".").removeSuffix("*").toIntOrNull()
                val displayMark = when {
                    rawTrim == "." -> "."
                    rawTrim.endsWith(".") && (rawNum == null || rawNum == mark.value || mark.value !in 2..5) -> rawTrim
                    mark.value in 2..5 -> "${mark.value}."
                    rawTrim.isNotBlank() -> if (rawTrim.endsWith(".")) rawTrim else "$rawTrim."
                    else -> "."
                }
                val numericValue = when {
                    mark.value in 2..5 -> mark.value
                    rawNum != null && rawNum in 2..5 -> rawNum
                    else -> 2
                }

                results.add(
                    HotPointMarkItem(
                        markId = mark.id.ifBlank { dedupKey },
                        subject = subjectName,
                        subjectId = subjectId,
                        displayMark = displayMark,
                        numericValue = numericValue,
                        weight = mark.weight.coerceAtLeast(1.0),
                        topic = mark.topic.trim(),
                        comment = mark.comment?.trim()?.takeIf { it.isNotBlank() },
                        pointDateIso = isoDate,
                        pointDateDisplay = displayDate,
                        daysLeft = daysLeft,
                        isUrgent = daysLeft in 0..safeUrgentDays,
                        mark = if (mark.subject.isBlank()) mark.copy(subject = subjectName, subjectId = subjectId) else mark,
                    )
                )
            }
        }

        return results.sortedWith(
            compareBy<HotPointMarkItem> { it.daysLeft }
                .thenByDescending { it.weight }
                .thenBy { it.subject }
        )
    }

    /**
     * #10: Считает пропуски и процент пропусков по каждому предмету на основе расписания [lessons]
     * и/или сводки посещаемости [attendance], без двойного учёта пропусков в одну и ту же дату.
     * Возвращает предметы с хотя бы одним пропуском, отсортированные по уровню риска.
     */
    fun computeSubjectAbsenceStats(
        lessons: List<LessonScheduleItem>,
        attendance: AttendanceSummary?,
        warningPercent: Int = 20,
    ): List<SubjectAbsenceStat> {
        val safeWarning = warningPercent.coerceIn(1, 100)
        val regularLessons = lessons.filter {
            !it.isCanceled && !it.isExtraActivity && it.subject.isNotBlank()
        }

        val displayNames = linkedMapOf<String, String>()
        val scheduledTotalBySubj = linkedMapOf<String, Int>()
        val lessonDatedDates = linkedSetOf<String>()

        // (subjKey -> (dateKey -> Pair(unexcused, excused)))
        val lessonAbsencesBySubjDate = linkedMapOf<String, MutableMap<String, Pair<Int, Int>>>()
        val lessonUndatedAbsences = linkedMapOf<String, Pair<Int, Int>>()

        for (lesson in regularLessons) {
            val cleanName = lesson.subject.trim()
            val key = normalizeSubjectKey(cleanName)
            displayNames.putIfAbsent(key, cleanName)
            scheduledTotalBySubj[key] = (scheduledTotalBySubj[key] ?: 0) + 1

            val dateKey = normalizeIsoDateKey(lesson.date)
            if (dateKey.isNotBlank()) lessonDatedDates.add(dateKey)

            val isUnexcused = lesson.attendanceStatus == AttendanceType.ABSENT_UNEXCUSED
            val isExcused = lesson.attendanceStatus == AttendanceType.ABSENT_EXCUSED ||
                lesson.attendanceStatus == AttendanceType.ABSENT_ILLNESS
            if (!isUnexcused && !isExcused) continue

            if (dateKey.isNotBlank()) {
                val byDate = lessonAbsencesBySubjDate.getOrPut(key) { linkedMapOf() }
                val prev = byDate[dateKey] ?: (0 to 0)
                byDate[dateKey] = (prev.first + if (isUnexcused) 1 else 0) to
                    (prev.second + if (isExcused) 1 else 0)
            } else {
                val prev = lessonUndatedAbsences[key] ?: (0 to 0)
                lessonUndatedAbsences[key] = (prev.first + if (isUnexcused) 1 else 0) to
                    (prev.second + if (isExcused) 1 else 0)
            }
        }

        val attAbsencesBySubjDate = linkedMapOf<String, MutableMap<String, Pair<Int, Int>>>()
        val attUndatedAbsences = linkedMapOf<String, Pair<Int, Int>>()
        val pastAttendanceDays = attendance?.days?.filter { !it.isFuture }.orEmpty()
        val attDatedDates = linkedSetOf<String>()

        for (day in pastAttendanceDays) {
            val dateKey = normalizeIsoDateKey(day.rawDate)
            if (dateKey.isNotBlank()) attDatedDates.add(dateKey)

            for (missed in day.missedLessons) {
                if (missed.isPlanned) continue
                val cleanName = missed.subjectName.trim()
                if (cleanName.isBlank()) continue
                val key = normalizeSubjectKey(cleanName)
                displayNames.putIfAbsent(key, cleanName)

                val isExcused = missed.isExcused
                val isUnexcused = !isExcused
                if (dateKey.isNotBlank()) {
                    val byDate = attAbsencesBySubjDate.getOrPut(key) { linkedMapOf() }
                    val prev = byDate[dateKey] ?: (0 to 0)
                    byDate[dateKey] = (prev.first + if (isUnexcused) 1 else 0) to
                        (prev.second + if (isExcused) 1 else 0)
                } else {
                    val prev = attUndatedAbsences[key] ?: (0 to 0)
                    attUndatedAbsences[key] = (prev.first + if (isUnexcused) 1 else 0) to
                        (prev.second + if (isExcused) 1 else 0)
                }
            }
        }

        val allKeys = (displayNames.keys + scheduledTotalBySubj.keys +
            lessonAbsencesBySubjDate.keys + attAbsencesBySubjDate.keys +
            lessonUndatedAbsences.keys + attUndatedAbsences.keys).distinct()
        if (allKeys.isEmpty()) return emptyList()

        val hasAttendanceBeyondSchedule = attDatedDates.any { it !in lessonDatedDates } ||
            (regularLessons.isEmpty() && pastAttendanceDays.isNotEmpty())
        val visitDaysCount = attendance?.visits.orEmpty()
            .map { normalizeIsoDateKey(it.rawDate).ifBlank { it.date.trim() } }
            .filter { it.isNotBlank() }
            .distinct()
            .size
        val coveredSchoolDays = maxOf(pastAttendanceDays.size, lessonDatedDates.size, visitDaysCount)
        val overallSchoolLessons = when {
            (attendance?.totalLessons ?: 0) > 0 -> attendance!!.totalLessons
            coveredSchoolDays > 0 -> coveredSchoolDays * 6
            else -> regularLessons.size
        }
        val subjectBucketEstimate = maxOf(allKeys.size, 8)

        val stats = mutableListOf<SubjectAbsenceStat>()
        for (key in allKeys) {
            val subjectName = displayNames[key] ?: continue

            val lessonByDate = lessonAbsencesBySubjDate[key].orEmpty()
            val attByDate = attAbsencesBySubjDate[key].orEmpty()
            val allDates = (lessonByDate.keys + attByDate.keys).distinct()

            var unexcused = 0
            var excused = 0

            for (d in allDates) {
                val (lU, lE) = lessonByDate[d] ?: (0 to 0)
                val (aU, aE) = attByDate[d] ?: (0 to 0)
                val dayTotal = maxOf(lU + lE, aU + aE)
                val dayU = maxOf(lU, aU).coerceAtMost(dayTotal)
                val dayE = (dayTotal - dayU).coerceAtLeast(0)
                unexcused += dayU
                excused += dayE
            }

            val (luU, luE) = lessonUndatedAbsences[key] ?: (0 to 0)
            val (auU, auE) = attUndatedAbsences[key] ?: (0 to 0)
            unexcused += luU + auU
            excused += luE + auE

            val missedTotal = unexcused + excused
            if (missedTotal <= 0) continue

            val scheduledTotal = scheduledTotalBySubj[key] ?: 0
            val (totalLessons, isEstimated) = when {
                scheduledTotal >= missedTotal && scheduledTotal > 0 && !hasAttendanceBeyondSchedule -> {
                    scheduledTotal to false
                }
                scheduledTotal > 0 && regularLessons.isNotEmpty() && overallSchoolLessons > regularLessons.size -> {
                    val share = scheduledTotal.toDouble() / regularLessons.size.toDouble()
                    val est = (overallSchoolLessons * share).roundToInt()
                        .coerceAtLeast(maxOf(scheduledTotal, missedTotal))
                    est to true
                }
                scheduledTotal > 0 -> {
                    maxOf(scheduledTotal, missedTotal) to (missedTotal > scheduledTotal)
                }
                overallSchoolLessons > 0 -> {
                    val estPerSubject = (overallSchoolLessons.toDouble() / subjectBucketEstimate.toDouble())
                        .roundToInt()
                        .coerceAtLeast(missedTotal)
                    estPerSubject to true
                }
                else -> missedTotal to true
            }

            val pct = if (totalLessons > 0) {
                (missedTotal.toDouble() * 100.0 / totalLessons.toDouble()).coerceIn(0.0, 100.0)
            } else {
                100.0
            }

            stats.add(
                SubjectAbsenceStat(
                    subject = subjectName,
                    totalLessons = totalLessons,
                    missedLessons = missedTotal,
                    unexcusedMissed = unexcused,
                    excusedMissed = excused,
                    absencePercent = pct,
                    isWarning = pct >= safeWarning.toDouble() - 1e-6,
                    isEstimatedTotal = isEstimated,
                )
            )
        }

        return stats.sortedWith(
            compareByDescending<SubjectAbsenceStat> { it.isWarning }
                .thenByDescending { it.absencePercent }
                .thenByDescending { it.missedLessons }
                .thenBy { it.subject }
        )
    }

    /**
     * Парсит дату форматов `yyyy-MM-dd` (включая ISO с временем), `dd.MM.yyyy`, `d.M.yyyy`, `dd/MM/yyyy` в epochDay.
     */
    fun parseFlexibleEpochDay(raw: String?): Long? {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return null

        ISO_REGEX.find(clean)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val d = m.groupValues[3].toIntOrNull() ?: return@let
            return runCatching { LocalDate.of(y, mo, d).toEpochDay() }.getOrNull()
        }

        RU_DOT_REGEX.find(clean)?.let { m ->
            val d = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val y = m.groupValues[3].toIntOrNull() ?: return@let
            return runCatching { LocalDate.of(y, mo, d).toEpochDay() }.getOrNull()
        }

        SLASH_REGEX.find(clean)?.let { m ->
            val d = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val y = m.groupValues[3].toIntOrNull() ?: return@let
            return runCatching { LocalDate.of(y, mo, d).toEpochDay() }.getOrNull()
        }

        return null
    }

    fun formatDaysLeftRu(daysLeft: Int): String = when {
        daysLeft == Int.MAX_VALUE -> "Срок не указан"
        daysLeft <= 0 -> "Сегодня!"
        daysLeft == 1 -> "Завтра"
        daysLeft % 10 in 2..4 && daysLeft % 100 !in 12..14 -> "Через $daysLeft дня"
        daysLeft % 10 == 1 && daysLeft % 100 != 11 -> "Через $daysLeft день"
        else -> "Через $daysLeft дней"
    }

    fun buildGradeRescueAiPrompt(
        items: List<GradeRescueItem>,
        targetGpa: Double,
    ): String = buildString {
        val targetStr = String.format(Locale.US, "%.2f", targetGpa)
        appendLine("Составь для меня конкретный, реалистичный план спасения оценок до цели $targetStr на ближайшие 2 недели.")
        if (items.isNotEmpty()) {
            appendLine("Приоритетные предметы (от самых быстрых к исправлению):")
            items.take(5).forEachIndexed { idx, item ->
                val curStr = String.format(Locale.US, "%.2f", item.currentAvg)
                val grade = item.recommendedGrade
                appendLine(
                    "${idx + 1}. ${item.subject}: сейчас $curStr, нужно +${item.minMarksWeight1}×«$grade» (вес 1) " +
                        "или +${item.minMarksWeight2}×«$grade» (вес 2)."
                )
            }
        }
        append("Подскажи по каждому предмету, на какие типы работ (устный ответ, тест, контрольная с весом ×2, доп. задание) лучше сделать ставку и как распределить подготовку по дням.")
    }

    fun buildLowMarkAiPrompt(
        subject: String,
        markValue: Int,
        rawValue: String = markValue.toString(),
        topic: String = "",
        comment: String? = null,
        controlForm: String? = null,
    ): String = buildString {
        val gradeLabel = rawValue.trim().ifBlank { markValue.toString() }
        appendLine("Я получил оценку «$gradeLabel» по предмету «$subject». Помоги разобраться и исправить её!")
        if (!controlForm.isNullOrBlank()) {
            appendLine("Форма контроля: ${controlForm.trim()}")
        }
        if (topic.isNotBlank()) {
            appendLine("Тема / работа: ${topic.trim()}")
        }
        if (!comment.isNullOrBlank()) {
            appendLine("Комментарий учителя: ${comment.trim()}")
        }
        append("Объясни ключевую теорию по этой теме простыми словами, разбери типичные ошибки и дай 3 коротких тренировочных вопроса для самопроверки.")
    }

    private fun resolveSubjectScoreStats(
        subj: SubjectSummary,
        showWeighted: Boolean,
    ): Triple<Double, Double, Double>? {
        val directValid = subj.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
        val marksToUse = directValid.ifEmpty {
            val activePeriod = subj.periods.lastOrNull { p ->
                p.marks.any { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
            }
            activePeriod?.marks?.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }.orEmpty()
        }

        if (marksToUse.isNotEmpty()) {
            val totalWeight = marksToUse.sumOf { if (showWeighted) it.weight.coerceAtLeast(1.0) else 1.0 }
            val weightedSum = marksToUse.sumOf {
                it.effectiveValue.toDouble() * (if (showWeighted) it.weight.coerceAtLeast(1.0) else 1.0)
            }
            if (totalWeight <= 0.0) return null
            return Triple(weightedSum, totalWeight, weightedSum / totalWeight)
        }

        val avg = subj.getCurrentPeriodAverage(showWeighted)
        if (avg <= 0.0) return null
        val fallbackWeight = subj.periods.lastOrNull { it.count > 0 }?.count?.toDouble()?.coerceAtLeast(1.0) ?: 1.0
        return Triple(avg * fallbackWeight, fallbackWeight, avg)
    }

    private fun computeNeededCount(
        weightedSum: Double,
        totalWeight: Double,
        grade: Int,
        markWeight: Double,
        targetGpa: Double,
    ): Int? {
        if (grade.toDouble() <= targetGpa + EPS || markWeight <= 0.0) return null
        val numerator = targetGpa * totalWeight - weightedSum
        if (numerator <= EPS) return 0
        val denominator = markWeight * (grade.toDouble() - targetGpa)
        var count = ceil((numerator / denominator) - EPS).toInt().coerceAtLeast(1)
        while ((weightedSum + count * markWeight * grade.toDouble()) /
            (totalWeight + count * markWeight) < targetGpa - EPS && count < MAX_SIMULATED_MARKS
        ) {
            count++
        }
        return count
    }

    private fun normalizeSubjectKey(name: String): String =
        name.trim().lowercase(Locale("ru")).replace('ё', 'е')

    private fun normalizeIsoDateKey(raw: String?): String {
        val epoch = parseFlexibleEpochDay(raw) ?: return ""
        return LocalDate.ofEpochDay(epoch).toString()
    }
}

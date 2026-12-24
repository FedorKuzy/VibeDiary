package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.min

enum class DebtFilterMode(val title: String) {
    ALL_PRIORITY("Все приоритетные"),
    BURNING_POINTS("Горящие точки"),
    IMPROVABLE("Можно подтянуть")
}

data class SubjectRecoveryPlan(
    val subject: SubjectSummary,
    val subjectName: String,
    val activePointsCount: Int,
    val expiredPointsCount: Int,
    val urgentPointsCount: Int,
    val minPointDaysLeft: Int?,
    val lowMarksCount: Int,
    val currentAverage: Double,
    val predictedGrade: Int,
    val nextGradeTarget: Int?,
    val nextThreshold: Double?,
    val gapToNextGrade: Double?,
    val isBorderline: Boolean,
    val isBelowTargetFive: Boolean,
    val fivesWeight1Needed: Int?,
    val fivesWeight2Needed: Int?,
    val priorityScore: Int,
    val urgencyPillText: String?,
    val recoveryActionText: String?,
    val nextLessonHint: String?,
    val urgentPointMark: MarkItem? = null,
    val isFinalized: Boolean = false
) {
    val totalPointsCount: Int
        get() = activePointsCount + expiredPointsCount

    val hasAnyPoint: Boolean
        get() = totalPointsCount > 0

    val isPriorityItem: Boolean
        get() = priorityScore > 0

    val canBeImproved: Boolean
        get() = !isFinalized &&
            nextThreshold != null &&
            currentAverage > 0.0 &&
            (isBorderline ||
                (fivesWeight1Needed != null && fivesWeight1Needed <= 4) ||
                (fivesWeight2Needed != null && fivesWeight2Needed <= 2) ||
                lowMarksCount > 0 ||
                isBelowTargetFive)
}

data class DebtMasterSummary(
    val plans: List<SubjectRecoveryPlan>,
    val activePointsTotal: Int,
    val expiredPointsTotal: Int,
    val urgentPointsTotal: Int,
    val lowMarksTotal: Int,
    val borderlineCount: Int,
    val priorityCount: Int
)

data class DailyGpaPoint(
    val dateIso: String,
    val label: String,
    val cumulativeGpa: Double,
    val marksOnDay: List<Int>,
    val subjectsCount: Int
)

object DebtMasterHelper {

    private val isoDateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val ruShortDayFormatter = DateTimeFormatter.ofPattern("E, d MMM", Locale("ru"))

    fun isPointMark(mark: MarkItem): Boolean {
        val raw = mark.rawValue.trim()
        return mark.isPoint || !mark.pointDate.isNullOrBlank() || raw.endsWith(".") || raw == "."
    }

    fun pointDeadlineIso(mark: MarkItem): String? {
        if (!isPointMark(mark)) return null
        val pDate = mark.pointDate?.substringBefore("T")?.substringBefore(" ")?.trim()
        if (!pDate.isNullOrBlank() && isoDateRegex.matches(pDate)) {
            return pDate
        }
        val mDate = mark.date.substringBefore("T").substringBefore(" ").trim()
        if (mDate.isNotBlank() && isoDateRegex.matches(mDate)) {
            return runCatching { LocalDate.parse(mDate).plusDays(14).toString() }.getOrNull()
        }
        return null
    }

    fun isPointExpiredAt(mark: MarkItem, todayIso: String): Boolean {
        if (!isPointMark(mark)) return false
        val deadline = pointDeadlineIso(mark)
        if (deadline != null && isoDateRegex.matches(todayIso)) {
            return deadline < todayIso
        }
        return mark.isPointExpired
    }

    fun effectiveMarkValueAt(mark: MarkItem, todayIso: String): Int {
        if (isPointMark(mark)) {
            return if (isPointExpiredAt(mark, todayIso)) {
                if (mark.value in 2..5) mark.value else 2
            } else {
                if (mark.value in 2..5) mark.value else 0
            }
        }
        return mark.value
    }

    fun computeNeededFives(
        sum: Double,
        totalWeight: Double,
        markWeight: Double,
        threshold: Double
    ): Int? {
        if (totalWeight <= 0.0 || markWeight <= 0.0) return null
        val currentAvg = sum / totalWeight
        if (currentAvg >= threshold - 1e-9) return 0
        if (threshold >= 5.0 - 1e-9) return null
        val denom = markWeight * (5.0 - threshold)
        if (denom <= 1e-9) return null
        val raw = (threshold * totalWeight - sum) / denom
        val count = ceil(raw - 1e-9).toInt().coerceAtLeast(1)
        if (count > 30) return null
        val resulting = (sum + 5.0 * markWeight * count) / (totalWeight + markWeight * count)
        return if (resulting >= threshold - 1e-9) count else (count + 1).takeIf { it <= 30 }
    }

    fun analyzeSubjects(
        summaries: List<SubjectSummary>,
        roundingLimits: RoundingLimits = RoundingLimits(),
        showWeightedGpa: Boolean = true,
        weekSchedule: Map<String, List<LessonScheduleItem>> = emptyMap()
    ): DebtMasterSummary = analyzeSubjects(
        summaries = summaries,
        roundingLimits = roundingLimits,
        showWeightedGpa = showWeightedGpa,
        weekSchedule = weekSchedule,
        todayIso = LocalDate.now().toString(),
        nowTime = LocalTime.now()
    )

    fun analyzeSubjects(
        summaries: List<SubjectSummary>,
        roundingLimits: RoundingLimits,
        showWeightedGpa: Boolean,
        weekSchedule: Map<String, List<LessonScheduleItem>>,
        todayIso: String,
        nowTime: LocalTime = LocalTime.of(0, 0)
    ): DebtMasterSummary {
        val todayDate = runCatching { LocalDate.parse(todayIso) }.getOrNull() ?: LocalDate.now()

        val plans = summaries.map { subj ->
            analyzeSingleSubject(
                subject = subj,
                roundingLimits = roundingLimits,
                showWeightedGpa = showWeightedGpa,
                weekSchedule = weekSchedule,
                todayIso = todayIso,
                todayDate = todayDate,
                nowTime = nowTime
            )
        }.sortedWith(
            compareByDescending<SubjectRecoveryPlan> { it.priorityScore }
                .thenBy { it.gapToNextGrade ?: Double.MAX_VALUE }
                .thenBy { it.subjectName }
        )

        return DebtMasterSummary(
            plans = plans,
            activePointsTotal = plans.sumOf { it.activePointsCount },
            expiredPointsTotal = plans.sumOf { it.expiredPointsCount },
            urgentPointsTotal = plans.sumOf { it.urgentPointsCount },
            lowMarksTotal = plans.sumOf { it.lowMarksCount },
            borderlineCount = plans.count { it.isBorderline },
            priorityCount = plans.count { it.isPriorityItem }
        )
    }

    fun filterPlans(
        plans: List<SubjectRecoveryPlan>,
        mode: DebtFilterMode
    ): List<SubjectRecoveryPlan> = when (mode) {
        DebtFilterMode.ALL_PRIORITY -> plans.filter { it.isPriorityItem }
        DebtFilterMode.BURNING_POINTS -> plans
            .filter { it.hasAnyPoint }
            .sortedWith(
                compareByDescending<SubjectRecoveryPlan> { it.expiredPointsCount }
                    .thenBy { it.minPointDaysLeft ?: Int.MAX_VALUE }
                    .thenByDescending { it.priorityScore }
                    .thenBy { it.subjectName }
            )
        DebtFilterMode.IMPROVABLE -> plans
            .filter { it.canBeImproved }
            .sortedWith(
                compareByDescending<SubjectRecoveryPlan> { it.isBorderline }
                    .thenBy { it.gapToNextGrade ?: Double.MAX_VALUE }
                    .thenBy { it.fivesWeight1Needed ?: Int.MAX_VALUE }
                    .thenByDescending { it.priorityScore }
                    .thenBy { it.subjectName }
            )
    }

    private fun analyzeSingleSubject(
        subject: SubjectSummary,
        roundingLimits: RoundingLimits,
        showWeightedGpa: Boolean,
        weekSchedule: Map<String, List<LessonScheduleItem>>,
        todayIso: String,
        todayDate: LocalDate,
        nowTime: LocalTime
    ): SubjectRecoveryPlan {
        val pointMarks = subject.marks.filter { isPointMark(it) }
        val expiredPoints = mutableListOf<MarkItem>()
        val activePoints = mutableListOf<Pair<MarkItem, Int?>>()

        pointMarks.forEach { mark ->
            if (isPointExpiredAt(mark, todayIso)) {
                expiredPoints.add(mark)
            } else {
                val deadline = pointDeadlineIso(mark)
                val daysLeft = deadline?.let { dStr ->
                    runCatching { ChronoUnit.DAYS.between(todayDate, LocalDate.parse(dStr)).toInt() }.getOrNull()
                }
                activePoints.add(mark to daysLeft)
            }
        }

        val activePointsCount = activePoints.size
        val expiredPointsCount = expiredPoints.size
        val urgentPointsCount = activePoints.count { (_, days) -> days != null && days in 0..3 }
        val minPointDaysLeft = activePoints.mapNotNull { it.second }.minOrNull()

        val urgentPointMark = expiredPoints.firstOrNull()
            ?: activePoints.sortedBy { it.second ?: Int.MAX_VALUE }.firstOrNull()?.first

        val lowMarksCount = subject.marks.count { mark ->
            effectiveMarkValueAt(mark, todayIso) in 2..3
        }

        val validMarks = subject.marks.filter { mark ->
            (!isPointMark(mark) || isPointExpiredAt(mark, todayIso)) &&
                effectiveMarkValueAt(mark, todayIso) in 2..5
        }

        val sum: Double
        val totalWeight: Double
        val currentAverage: Double

        if (validMarks.isNotEmpty()) {
            if (showWeightedGpa) {
                sum = validMarks.sumOf { effectiveMarkValueAt(it, todayIso) * (it.weight.takeIf { w -> w > 0.0 } ?: 1.0) }
                totalWeight = validMarks.sumOf { it.weight.takeIf { w -> w > 0.0 } ?: 1.0 }
                currentAverage = if (totalWeight > 0.0) sum / totalWeight else subject.averageMark
            } else {
                sum = validMarks.sumOf { effectiveMarkValueAt(it, todayIso).toDouble() }
                totalWeight = validMarks.size.toDouble()
                currentAverage = sum / totalWeight
            }
        } else if (subject.averageMark > 0.0) {
            sum = subject.averageMark
            totalWeight = 1.0
            currentAverage = subject.averageMark
        } else {
            sum = 0.0
            totalWeight = 0.0
            currentAverage = 0.0
        }

        val isFinalized = !subject.finalMark.isNullOrBlank()
        val finalInt = subject.finalMark?.trim()?.toIntOrNull()?.takeIf { it in 2..5 }
        val predictedGrade = finalInt ?: roundingLimits.resolveFinalMark(currentAverage)

        val nextGradeTarget = if (!isFinalized && currentAverage > 0.0 && predictedGrade in 2..4) {
            predictedGrade + 1
        } else null

        val nextThreshold = nextGradeTarget?.let { roundingLimits.thresholdFor(it) }
        val gapToNextGrade = nextThreshold?.let { (it - currentAverage).coerceAtLeast(0.0) }
        val isBorderline = !isFinalized && gapToNextGrade != null && gapToNextGrade > 0.0 && gapToNextGrade <= 0.15
        val isBelowTargetFive = !isFinalized && currentAverage > 0.0 && currentAverage < roundingLimits.five

        val fivesWeight1Needed = if (nextThreshold != null && totalWeight > 0.0) {
            computeNeededFives(sum, totalWeight, 1.0, nextThreshold)
        } else null

        val fivesWeight2Needed = if (showWeightedGpa && nextThreshold != null && totalWeight > 0.0) {
            computeNeededFives(sum, totalWeight, 2.0, nextThreshold)
        } else null

        var priorityScore = 0
        if (expiredPointsCount > 0) {
            priorityScore += 1000 + min(expiredPointsCount, 5) * 30
        }
        if (urgentPointsCount > 0) {
            val days = (minPointDaysLeft ?: 3).coerceIn(0, 3)
            priorityScore += 800 + (3 - days) * 30 + min(urgentPointsCount, 5) * 10
        }
        if (isBorderline) {
            val proximityBonus = ((0.15 - (gapToNextGrade ?: 0.15)) * 200.0).toInt().coerceIn(0, 40)
            priorityScore += 500 + proximityBonus + if (predictedGrade <= 3) 30 else 0
        }
        if (activePointsCount > 0 && urgentPointsCount == 0) {
            priorityScore += 350 + min(activePointsCount, 5) * 15
        }
        if (!isFinalized && lowMarksCount > 0) {
            priorityScore += 150 + min(lowMarksCount, 5) * 15 + when (predictedGrade) {
                2 -> 80
                3 -> 40
                else -> 0
            }
        }
        if (isBelowTargetFive) {
            val quickWinBonus = if (predictedGrade == 4 && fivesWeight1Needed != null && fivesWeight1Needed <= 3) 25 else 0
            priorityScore += 50 + quickWinBonus
        }

        val urgencyPillText = buildUrgencyPillText(
            expiredPointsCount = expiredPointsCount,
            activePointsCount = activePointsCount,
            minPointDaysLeft = minPointDaysLeft,
            isBorderline = isBorderline,
            lowMarksCount = lowMarksCount,
            predictedGrade = predictedGrade,
            gapToNextGrade = gapToNextGrade
        )

        val recoveryActionText = buildRecoveryActionText(
            nextGradeTarget = nextGradeTarget,
            fivesWeight1Needed = fivesWeight1Needed,
            fivesWeight2Needed = fivesWeight2Needed,
            isFinalized = isFinalized
        )

        val nextLessonHint = findNextLessonHint(
            subject = subject,
            weekSchedule = weekSchedule,
            todayDate = todayDate,
            nowTime = nowTime
        )

        return SubjectRecoveryPlan(
            subject = subject,
            subjectName = subject.subject,
            activePointsCount = activePointsCount,
            expiredPointsCount = expiredPointsCount,
            urgentPointsCount = urgentPointsCount,
            minPointDaysLeft = minPointDaysLeft,
            lowMarksCount = lowMarksCount,
            currentAverage = currentAverage,
            predictedGrade = predictedGrade,
            nextGradeTarget = nextGradeTarget,
            nextThreshold = nextThreshold,
            gapToNextGrade = gapToNextGrade,
            isBorderline = isBorderline,
            isBelowTargetFive = isBelowTargetFive,
            fivesWeight1Needed = fivesWeight1Needed,
            fivesWeight2Needed = fivesWeight2Needed,
            priorityScore = priorityScore,
            urgencyPillText = urgencyPillText,
            recoveryActionText = recoveryActionText,
            nextLessonHint = nextLessonHint,
            urgentPointMark = urgentPointMark,
            isFinalized = isFinalized
        )
    }

    private fun buildUrgencyPillText(
        expiredPointsCount: Int,
        activePointsCount: Int,
        minPointDaysLeft: Int?,
        isBorderline: Boolean,
        lowMarksCount: Int,
        predictedGrade: Int,
        gapToNextGrade: Double?
    ): String? {
        if (expiredPointsCount > 0 && activePointsCount > 0) {
            return "Просрочена точка ($expiredPointsCount) · активных: $activePointsCount"
        }
        if (expiredPointsCount > 0) {
            return if (expiredPointsCount == 1) "Точка истекла" else "Истекло точек: $expiredPointsCount"
        }
        if (activePointsCount > 0) {
            return when {
                minPointDaysLeft == 0 -> "Точка истекает сегодня"
                minPointDaysLeft == 1 -> "Точка истекает завтра"
                minPointDaysLeft != null && minPointDaysLeft in 2..14 -> "Точка истекает через $minPointDaysLeft дн."
                else -> if (activePointsCount == 1) "Есть активная точка" else "Активных точек: $activePointsCount"
            }
        }
        if (isBorderline && gapToNextGrade != null) {
            return String.format(Locale.US, "На грани (+%.2f)", gapToNextGrade)
        }
        if (lowMarksCount > 0 && predictedGrade in 2..3) {
            return "Риск итога «$predictedGrade»"
        }
        if (lowMarksCount > 0) {
            return "Двоек/троек: $lowMarksCount"
        }
        return null
    }

    private fun buildRecoveryActionText(
        nextGradeTarget: Int?,
        fivesWeight1Needed: Int?,
        fivesWeight2Needed: Int?,
        isFinalized: Boolean
    ): String? {
        if (isFinalized || nextGradeTarget == null || fivesWeight1Needed == null) return null
        val w1Str = "+${formatFivesCount(fivesWeight1Needed)} «5»"
        val w2Part = if (fivesWeight2Needed != null && fivesWeight2Needed < fivesWeight1Needed) {
            " или ${formatFivesCount(fivesWeight2Needed)} «5» с весом 2"
        } else {
            ""
        }
        return "$w1Str$w2Part → выйдет $nextGradeTarget"
    }

    private fun formatFivesCount(count: Int): String = when (count) {
        1 -> "одна"
        2 -> "две"
        3 -> "три"
        4 -> "четыре"
        else -> "$count"
    }

    fun findNextLessonHint(
        subject: SubjectSummary,
        weekSchedule: Map<String, List<LessonScheduleItem>>,
        todayDate: LocalDate = LocalDate.now(),
        nowTime: LocalTime = LocalTime.now()
    ): String? {
        if (weekSchedule.isEmpty()) return null
        val targetName = normalizeSubjectName(subject.subject)

        val candidates = mutableListOf<Triple<LocalDate, LessonScheduleItem, LocalTime?>>()

        weekSchedule.forEach { (dateKey, lessons) ->
            val keyDateStr = dateKey.substringBefore("T").substringBefore(" ").trim()
            lessons.forEach { lesson ->
                if (lesson.isCanceled) return@forEach
                val matchesById = subject.subjectId > 0L && lesson.subjectId > 0L && subject.subjectId == lesson.subjectId
                val matchesByName = targetName.isNotEmpty() && normalizeSubjectName(lesson.subject) == targetName
                if (!matchesById && !matchesByName) return@forEach

                val lessonDateStr = lesson.date.substringBefore("T").substringBefore(" ").trim()
                    .takeIf { isoDateRegex.matches(it) }
                    ?: keyDateStr.takeIf { isoDateRegex.matches(it) }
                    ?: return@forEach

                val lessonDate = runCatching { LocalDate.parse(lessonDateStr) }.getOrNull() ?: return@forEach
                if (lessonDate.isBefore(todayDate)) return@forEach

                val startLocal = parseTimeSafe(lesson.startTime)
                val endLocal = parseTimeSafe(lesson.endTime)
                if (lessonDate.isEqual(todayDate)) {
                    val boundary = endLocal ?: startLocal
                    if (boundary != null && !boundary.isAfter(nowTime)) {
                        return@forEach
                    }
                }

                candidates.add(Triple(lessonDate, lesson, startLocal))
            }
        }

        val next = candidates.minWithOrNull(
            compareBy<Triple<LocalDate, LessonScheduleItem, LocalTime?>> { it.first }
                .thenBy { it.second.lessonNumber }
                .thenBy { it.third ?: LocalTime.MAX }
        ) ?: return null

        val (lessonDate, lesson, _) = next
        val daysDiff = ChronoUnit.DAYS.between(todayDate, lessonDate).toInt()
        val dayLabel = when (daysDiff) {
            0 -> "Сегодня"
            1 -> "Завтра"
            2 -> "Послезавтра"
            else -> lessonDate.format(ruShortDayFormatter)
                .replace(".", "")
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale("ru")) else it.toString() }
        }

        val slotLabel = when {
            lesson.lessonNumber > 0 -> "${lesson.lessonNumber} урок"
            lesson.startTime.isNotBlank() -> lesson.startTime.trim().take(5)
            else -> null
        }

        val cleanRoom = lesson.room.trim()
        val roomLabel = if (cleanRoom.isNotBlank()) {
            if (cleanRoom.lowercase().startsWith("каб")) cleanRoom else "каб. $cleanRoom"
        } else null

        return listOfNotNull(dayLabel, slotLabel, roomLabel).joinToString(" · ")
    }

    private fun normalizeSubjectName(name: String): String =
        name.trim()
            .lowercase()
            .replace('ё', 'е')
            .replace(Regex("\\s+"), " ")

    private fun parseTimeSafe(raw: String?): LocalTime? {
        val clean = raw?.trim()?.take(5).orEmpty()
        if (clean.length < 4 || !clean.contains(":")) return null
        val parts = clean.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return LocalTime.of(h, m)
    }

    fun computeDailyGpaTrajectory(
        summaries: List<SubjectSummary>,
        showWeightedGpa: Boolean
    ): List<DailyGpaPoint> = computeDailyGpaTrajectory(
        summaries = summaries,
        showWeightedGpa = showWeightedGpa,
        todayIso = LocalDate.now().toString()
    )

    fun computeDailyGpaTrajectory(
        summaries: List<SubjectSummary>,
        showWeightedGpa: Boolean,
        todayIso: String
    ): List<DailyGpaPoint> {
        if (summaries.isEmpty()) return emptyList()

        data class DatedMark(val subjectIndex: Int, val dateIso: String, val effectiveValue: Int, val weight: Double)

        val marksByDate = sortedMapOf<String, MutableList<DatedMark>>()

        summaries.forEachIndexed { subjIndex, subj ->
            subj.marks.forEach { mark ->
                val isValid = (!isPointMark(mark) || isPointExpiredAt(mark, todayIso))
                if (!isValid) return@forEach
                val eff = effectiveMarkValueAt(mark, todayIso)
                if (eff !in 2..5) return@forEach
                val dateIso = mark.date.substringBefore("T").substringBefore(" ").trim()
                if (!isoDateRegex.matches(dateIso)) return@forEach
                val w = if (showWeightedGpa) mark.weight.takeIf { it > 0.0 } ?: 1.0 else 1.0
                marksByDate.getOrPut(dateIso) { mutableListOf() }.add(
                    DatedMark(
                        subjectIndex = subjIndex,
                        dateIso = dateIso,
                        effectiveValue = eff,
                        weight = w
                    )
                )
            }
        }

        if (marksByDate.isEmpty()) return emptyList()

        val subjectSums = DoubleArray(summaries.size)
        val subjectWeights = DoubleArray(summaries.size)
        val result = mutableListOf<DailyGpaPoint>()

        marksByDate.forEach { (dateIso, dayMarks) ->
            val marksOnDay = mutableListOf<Int>()
            dayMarks.forEach { item ->
                subjectSums[item.subjectIndex] += item.effectiveValue * item.weight
                subjectWeights[item.subjectIndex] += item.weight
                marksOnDay.add(item.effectiveValue)
            }

            var activeSubjects = 0
            var avgSum = 0.0
            for (i in summaries.indices) {
                if (subjectWeights[i] > 0.0) {
                    activeSubjects++
                    avgSum += subjectSums[i] / subjectWeights[i]
                }
            }

            if (activeSubjects > 0) {
                val label = "${dateIso.substring(8, 10)}.${dateIso.substring(5, 7)}"
                result.add(
                    DailyGpaPoint(
                        dateIso = dateIso,
                        label = label,
                        cumulativeGpa = avgSum / activeSubjects,
                        marksOnDay = marksOnDay,
                        subjectsCount = activeSubjects
                    )
                )
            }
        }

        return result
    }
}

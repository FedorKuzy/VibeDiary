package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.ceil

data class RemainingLessonsGoalHint(
    val remainingLessons: Int,
    val targetGrade: Int,
    val targetThreshold: Double,
    val neededFives: Int?,
    val summaryText: String,
)

data class GradeSafetyReport(
    val currentAvg: Double,
    val currentGradeInt: Int,
    val safeThreshold: Double,
    val warningText: String,
    val dangerGrade: Int?,
    val dangerResultAvg: Double?,
    val controlWeight2Scenarios: List<Pair<Int, Double>>
)

/**
 * Умный «Удержитель оценки»:
 * вычисляет ближайшую плохую оценку (вес 1), которая уронит средний балл ниже
 * порога текущей итоговой оценки, а также моделирует контрольную с весом ×2.
 */
object GradeKeeperHelper {

    private const val EPS = 1e-9

    fun computeGradeSafety(
        subject: SubjectSummary,
        showWeighted: Boolean,
        thresholdFive: Double = 4.5,
        thresholdFour: Double = 3.5,
        thresholdThree: Double = 2.5
    ): GradeSafetyReport? {
        val validMarks = subject.marks.filter {
            (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5
        }

        val (weightedSum, totalWeight) = if (validMarks.isNotEmpty()) {
            var sum = 0.0
            var weight = 0.0
            for (mark in validMarks) {
                val w = if (showWeighted) mark.weight.coerceAtLeast(0.1) else 1.0
                sum += mark.effectiveValue * w
                weight += w
            }
            sum to weight
        } else if (subject.averageMark > 0.0) {
            subject.averageMark to 1.0
        } else {
            return null
        }

        if (totalWeight <= 0.0 || !weightedSum.isFinite()) return null

        val currentAvg = weightedSum / totalWeight
        val currentGradeInt = when {
            currentAvg >= thresholdFive - EPS -> 5
            currentAvg >= thresholdFour - EPS -> 4
            currentAvg >= thresholdThree - EPS -> 3
            else -> 2
        }

        val safeThreshold = when (currentGradeInt) {
            5 -> thresholdFive
            4 -> thresholdFour
            3 -> thresholdThree
            else -> 0.0
        }

        val singleMarkWeight = 1.0
        var dangerGrade: Int? = null
        var dangerResultAvg: Double? = null

        if (currentGradeInt >= 3) {
            val badCandidates = listOf(4, 3, 2).filter { it < currentGradeInt }
            for (candidate in badCandidates) {
                val resultingAvg = (weightedSum + candidate * singleMarkWeight) / (totalWeight + singleMarkWeight)
                if (resultingAvg < safeThreshold - EPS) {
                    dangerGrade = candidate
                    dangerResultAvg = resultingAvg
                    break
                }
            }
        }

        val controlWeight = if (showWeighted) 2.0 else 1.0
        val controlWeight2Scenarios = listOf(5, 4, 3, 2).map { grade ->
            val scenarioAvg = (weightedSum + grade * controlWeight) / (totalWeight + controlWeight)
            grade to scenarioAvg
        }

        val warningText = when {
            currentGradeInt <= 2 -> {
                "Текущий балл ${formatAvg(currentAvg)} ниже порога «3» (${formatAvg(thresholdThree)})"
            }
            dangerGrade != null && dangerResultAvg != null -> {
                "Одна «$dangerGrade» уронит «$currentGradeInt» до ${formatAvg(dangerResultAvg)} (порог ${formatAvg(safeThreshold)})"
            }
            else -> {
                val avgAfterTwo = (weightedSum + 2.0 * singleMarkWeight) / (totalWeight + singleMarkWeight)
                "Надёжный запас: даже одна «2» сохранит «$currentGradeInt» (${formatAvg(avgAfterTwo)} ≥ ${formatAvg(safeThreshold)})"
            }
        }

        return GradeSafetyReport(
            currentAvg = currentAvg,
            currentGradeInt = currentGradeInt,
            safeThreshold = safeThreshold,
            warningText = warningText,
            dangerGrade = dangerGrade,
            dangerResultAvg = dangerResultAvg,
            controlWeight2Scenarios = controlWeight2Scenarios
        )
    }

    fun formatControlScenariosLine(
        scenarios: List<Pair<Int, Double>>,
        showWeighted: Boolean = true
    ): String {
        if (scenarios.isEmpty()) return ""
        val prefix = if (showWeighted) "Контрольная ×2: " else "Контрольная: "
        return prefix + scenarios.joinToString(" · ") { (grade, avg) ->
            "$grade → ${formatAvg(avg)}"
        }
    }

    fun estimateRemainingLessonsInPeriod(
        subjectName: String,
        weekSchedule: Map<String, List<LessonScheduleItem>>,
        todayIso: String,
        periodEndIso: String,
    ): Int {
        val cleanSubject = subjectName.trim()
        if (cleanSubject.isBlank() || periodEndIso.isBlank() || weekSchedule.isEmpty()) return 0
        val today = runCatching { LocalDate.parse(todayIso.substringBefore("T").trim()) }.getOrNull() ?: return 0
        val periodEnd = runCatching { LocalDate.parse(periodEndIso.substringBefore("T").trim()) }.getOrNull() ?: return 0
        if (periodEnd.isBefore(today)) return 0

        val lessonsPerDayOfWeek = mutableMapOf<DayOfWeek, Int>()
        for ((dateKey, lessons) in weekSchedule) {
            val dayDate = runCatching { LocalDate.parse(dateKey.substringBefore("T").trim()) }.getOrNull() ?: continue
            val countForDay = lessons.count { lesson ->
                val lSubj = lesson.subject.trim()
                lSubj.equals(cleanSubject, ignoreCase = true) ||
                    lSubj.contains(cleanSubject, ignoreCase = true) ||
                    cleanSubject.contains(lSubj, ignoreCase = true)
            }
            if (countForDay > 0) {
                lessonsPerDayOfWeek[dayDate.dayOfWeek] = maxOf(
                    lessonsPerDayOfWeek[dayDate.dayOfWeek] ?: 0,
                    countForDay
                )
            }
        }
        if (lessonsPerDayOfWeek.isEmpty()) return 0

        var cursor = today
        var total = 0
        var guardDays = 0
        while (!cursor.isAfter(periodEnd) && guardDays < 150) {
            total += lessonsPerDayOfWeek[cursor.dayOfWeek] ?: 0
            cursor = cursor.plusDays(1)
            guardDays++
        }
        return total
    }

    fun computeRemainingLessonsGoalHint(
        subject: SubjectSummary,
        showWeighted: Boolean,
        weekSchedule: Map<String, List<LessonScheduleItem>>,
        todayIso: String,
        periodEndIso: String,
        thresholdFive: Double = 4.5,
        thresholdFour: Double = 3.5,
        thresholdThree: Double = 2.5,
    ): RemainingLessonsGoalHint? {
        val remainingLessons = estimateRemainingLessonsInPeriod(
            subjectName = subject.subject,
            weekSchedule = weekSchedule,
            todayIso = todayIso,
            periodEndIso = periodEndIso,
        )
        if (remainingLessons <= 0) return null

        val validMarks = subject.marks.filter {
            (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5
        }
        val (weightedSum, totalWeight) = if (validMarks.isNotEmpty()) {
            var sum = 0.0
            var weight = 0.0
            for (mark in validMarks) {
                val w = if (showWeighted) mark.weight.coerceAtLeast(0.1) else 1.0
                sum += mark.effectiveValue * w
                weight += w
            }
            sum to weight
        } else if (subject.averageMark > 0.0) {
            subject.averageMark to 1.0
        } else {
            return null
        }
        if (totalWeight <= 0.0 || !weightedSum.isFinite()) return null

        val currentAvg = weightedSum / totalWeight
        val currentGradeInt = when {
            currentAvg >= thresholdFive - EPS -> 5
            currentAvg >= thresholdFour - EPS -> 4
            currentAvg >= thresholdThree - EPS -> 3
            else -> 2
        }

        if (currentGradeInt >= 5) {
            var safeFours = 0
            while (safeFours < remainingLessons) {
                val nextAvg = (weightedSum + 4.0 * (safeFours + 1)) / (totalWeight + (safeFours + 1))
                if (nextAvg >= thresholdFive - EPS) {
                    safeFours++
                } else {
                    break
                }
            }
            val text = if (safeFours > 0) {
                "До конца периода ~$remainingLessons ур. · «5» держится (до $safeFours×«4»)"
            } else {
                "До конца периода ~$remainingLessons ур. · для «5» лучше без «4»"
            }
            return RemainingLessonsGoalHint(
                remainingLessons = remainingLessons,
                targetGrade = 5,
                targetThreshold = thresholdFive,
                neededFives = 0,
                summaryText = text,
            )
        }

        val targetGrade = (currentGradeInt + 1).coerceAtMost(5)
        val targetThreshold = when (targetGrade) {
            5 -> thresholdFive
            4 -> thresholdFour
            else -> thresholdThree
        }
        val denom = 5.0 - targetThreshold
        if (denom <= EPS) return null
        var needed = ceil(((targetThreshold * totalWeight) - weightedSum) / denom).toInt().coerceAtLeast(1)
        while ((weightedSum + 5.0 * needed) / (totalWeight + needed) < targetThreshold - EPS && needed < 99) {
            needed++
        }
        val summaryText = if (needed <= remainingLessons) {
            "До конца периода ~$remainingLessons ур. · до «$targetGrade» хватит $needed×«5»"
        } else {
            "До конца периода ~$remainingLessons ур. · до «$targetGrade» нужно $needed×«5» (нужны работы ×2)"
        }
        return RemainingLessonsGoalHint(
            remainingLessons = remainingLessons,
            targetGrade = targetGrade,
            targetThreshold = targetThreshold,
            neededFives = needed,
            summaryText = summaryText,
        )
    }

    private fun formatAvg(value: Double): String = String.format(Locale.US, "%.2f", value)
}

fun computeGradeSafety(
    subject: SubjectSummary,
    showWeighted: Boolean,
    thresholdFive: Double = 4.5,
    thresholdFour: Double = 3.5,
    thresholdThree: Double = 2.5
): GradeSafetyReport? = GradeKeeperHelper.computeGradeSafety(
    subject = subject,
    showWeighted = showWeighted,
    thresholdFive = thresholdFive,
    thresholdFour = thresholdFour,
    thresholdThree = thresholdThree
)

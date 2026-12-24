package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

data class GradeGoalPlanItem(
    val subject: String,
    val currentAverage: Double,
    val targetGrade: Int,
    val threshold: Double,
    val neededCount: Int,
    val projectedAverage: Double,
    val totalWeight: Double
)

data class StudyBadge(
    val id: String,
    val title: String,
    val description: String,
    val unlocked: Boolean
)

data class StudyStreakSummary(
    val daysWithoutTwos: Int,
    val pendingCdzDebtCount: Int,
    val activePointsCount: Int,
    val excellentSubjectsCount: Int,
    val totalGradedSubjectsCount: Int,
    val badges: List<StudyBadge>
)

/**
 * Pure JVM-testable helper for:
 * 1) «План на 5 / 4» grade goal simulator (sorted easiest-first by neededCount)
 * 2) «Стрик без двоек и долгов» streak counter + unlocked mini-badges
 */
object GradeGoalAndStreakHelper {

    private const val EPS = 1e-9

    fun buildGradeGoalPlan(
        subjects: List<SubjectSummary>,
        targetGrade: Int = 5,
        threshold: Double = 4.5,
        showWeighted: Boolean = true
    ): List<GradeGoalPlanItem> {
        if (targetGrade.toDouble() <= threshold + EPS) return emptyList()

        return subjects.mapNotNull { subj ->
            val validMarks = subj.marks.filter { it.effectiveValue in 2..5 }
            val (weightedSum, totalWeight, currentAvg) = if (validMarks.isNotEmpty()) {
                val wSum = validMarks.sumOf { if (showWeighted) it.weight.coerceAtLeast(1.0) else 1.0 }
                val vSum = validMarks.sumOf {
                    it.effectiveValue.toDouble() * (if (showWeighted) it.weight.coerceAtLeast(1.0) else 1.0)
                }
                Triple(vSum, wSum, if (wSum > 0.0) vSum / wSum else 0.0)
            } else if (subj.averageMark > 0.0) {
                Triple(subj.averageMark, 1.0, subj.averageMark)
            } else {
                return@mapNotNull null
            }

            if (currentAvg <= 0.0 || currentAvg >= threshold - EPS) return@mapNotNull null

            val numerator = threshold * totalWeight - weightedSum
            val denominator = targetGrade.toDouble() - threshold
            var needed = ceil((numerator / denominator) - EPS).toInt().coerceAtLeast(1)
            while ((weightedSum + needed * targetGrade) / (totalWeight + needed) < threshold - EPS && needed < 200) {
                needed++
            }
            val projected = (weightedSum + needed * targetGrade) / (totalWeight + needed)

            GradeGoalPlanItem(
                subject = subj.subject.ifBlank { "Предмет" },
                currentAverage = currentAvg,
                targetGrade = targetGrade,
                threshold = threshold,
                neededCount = needed,
                projectedAverage = projected,
                totalWeight = totalWeight
            )
        }.sortedWith(
            compareBy<GradeGoalPlanItem> { it.neededCount }
                .thenByDescending { it.currentAverage }
                .thenBy { it.subject }
        )
    }

    fun computeStudyStreak(
        subjects: List<SubjectSummary>,
        homeworks: List<HomeworkItem>,
        todayIso: String
    ): StudyStreakSummary {
        val today = parseIsoDate(todayIso) ?: LocalDate.now()

        val allMarks = subjects.flatMap { it.marks }
        val datedValidMarks = allMarks.mapNotNull { mark ->
            val d = parseIsoDate(mark.date) ?: return@mapNotNull null
            if (d.isAfter(today)) return@mapNotNull null
            val v = mark.effectiveValue
            if (v in 2..5) d to v else null
        }

        val lastTwoDate = datedValidMarks
            .filter { it.second == 2 }
            .maxOfOrNull { it.first }

        val earliestMarkDate = datedValidMarks.minOfOrNull { it.first }

        val daysWithoutTwos = when {
            lastTwoDate != null -> ChronoUnit.DAYS.between(lastTwoDate, today).toInt().coerceAtLeast(0)
            earliestMarkDate != null -> (ChronoUnit.DAYS.between(earliestMarkDate, today).toInt().coerceAtLeast(0)) + 1
            else -> 0
        }

        val pendingCdzDebtCount = homeworks.count { hw ->
            !hw.isDone && isCdzHomework(hw)
        }

        val activePointsCount = allMarks
            .filter { mark -> isActivePointMark(mark, today) }
            .distinctBy { if (it.id.isNotBlank()) it.id else "${it.subject}_${it.date}_${it.rawValue}" }
            .size

        val gradedAverages = subjects
            .map { it.getEffectiveAverage(showWeighted = true) }
            .filter { it > 0.0 }
        val excellentSubjectsCount = gradedAverages.count { it >= 4.5 - EPS }
        val totalGradedSubjectsCount = gradedAverages.size

        val badges = listOf(
            StudyBadge(
                id = "no_twos",
                title = "Без двоек",
                description = if (daysWithoutTwos >= 7) {
                    "$daysWithoutTwos дн. подряд без «2»"
                } else {
                    "Нужно 7 дн. подряд (сейчас $daysWithoutTwos)"
                },
                unlocked = daysWithoutTwos >= 7
            ),
            StudyBadge(
                id = "clean_cdz",
                title = "Чистые ЦДЗ",
                description = if (pendingCdzDebtCount == 0) {
                    "Все ЦДЗ выполнены"
                } else {
                    "Осталось ЦДЗ: $pendingCdzDebtCount"
                },
                unlocked = pendingCdzDebtCount == 0
            ),
            StudyBadge(
                id = "excellent",
                title = "Отличник",
                description = if (totalGradedSubjectsCount > 0) {
                    "$excellentSubjectsCount из $totalGradedSubjectsCount предметов ≥ 4.5"
                } else {
                    "Нет оценок в периоде"
                },
                unlocked = totalGradedSubjectsCount > 0 && excellentSubjectsCount == totalGradedSubjectsCount
            ),
            StudyBadge(
                id = "no_points",
                title = "Без точек",
                description = if (activePointsCount == 0) {
                    "Нет долгов по точкам"
                } else {
                    "Активных точек: $activePointsCount"
                },
                unlocked = activePointsCount == 0
            )
        )

        return StudyStreakSummary(
            daysWithoutTwos = daysWithoutTwos,
            pendingCdzDebtCount = pendingCdzDebtCount,
            activePointsCount = activePointsCount,
            excellentSubjectsCount = excellentSubjectsCount,
            totalGradedSubjectsCount = totalGradedSubjectsCount,
            badges = badges
        )
    }

    private fun isCdzHomework(hw: HomeworkItem): Boolean {
        return hw.hasDigitalTest ||
            !hw.digitalTestUrl.isNullOrBlank() ||
            hw.testMaterials.any { !it.isDone }
    }

    private fun isActivePointMark(mark: MarkItem, today: LocalDate): Boolean {
        val hasPoint = mark.isPoint ||
            !mark.pointDate.isNullOrBlank() ||
            mark.rawValue.endsWith(".") ||
            mark.rawValue == "."
        if (!hasPoint) return false
        val pDate = parseIsoDate(mark.pointDate.orEmpty())
        if (pDate != null) {
            return !pDate.isBefore(today)
        }
        val mDate = parseIsoDate(mark.date)
        if (mDate != null) {
            return !mDate.plusDays(14).isBefore(today)
        }
        return true
    }

    private fun parseIsoDate(raw: String): LocalDate? {
        val clean = raw.substringBefore("T").trim()
        if (clean.length < 10) return null
        return runCatching { LocalDate.parse(clean.take(10)) }.getOrNull()
    }
}

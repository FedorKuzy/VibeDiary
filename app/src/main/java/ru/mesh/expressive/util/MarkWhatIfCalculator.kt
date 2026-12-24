package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.util.Locale

/**
 * Pure JVM-testable What-If GPA calculator for new-mark notifications
 * ("Что будет, если получу 2/3/4/5").
 */
object MarkWhatIfCalculator {

    private val CANDIDATE_MARKS = listOf(5, 4, 3, 2)

    /**
     * Projects the new subject average if the student receives [candidateMark]
     * with weight [candidateWeight] on top of [currentWeightedSum] / [currentTotalWeight].
     */
    fun calculateNextMarkProjection(
        currentWeightedSum: Double,
        currentTotalWeight: Double,
        candidateMark: Int,
        candidateWeight: Int = 1
    ): Double {
        val safeWeight = currentTotalWeight.coerceAtLeast(0.0)
        val safeSum = if (safeWeight > 0.0) currentWeightedSum else 0.0
        val safeCandidateWeight = candidateWeight.coerceAtLeast(1).toDouble()
        val newTotalWeight = safeWeight + safeCandidateWeight
        if (newTotalWeight <= 0.0) return 0.0
        return (safeSum + candidateMark.toDouble() * safeCandidateWeight) / newTotalWeight
    }

    /**
     * Formats the compact What-If GPA projection line for expanded mark notifications:
     * e.g. `"Если след. оценка: 5→4.62 · 4→4.50 · 3→4.38 · 2→4.25"`.
     * Returns an empty string when there is no valid current weight/sum.
     */
    fun formatWhatIfGpaNotificationLine(
        currentWeightedSum: Double,
        currentTotalWeight: Double
    ): String {
        if (currentTotalWeight <= 0.0 || currentWeightedSum <= 0.0) return ""
        val projections = CANDIDATE_MARKS.joinToString(" · ") { candidate ->
            val projected = calculateNextMarkProjection(
                currentWeightedSum = currentWeightedSum,
                currentTotalWeight = currentTotalWeight,
                candidateMark = candidate,
                candidateWeight = 1
            )
            "$candidate→${String.format(Locale.US, "%.2f", projected)}"
        }
        return "Если след. оценка: $projections"
    }

    /**
     * Computes `(weightedSum, totalWeight)` from a list of [MarkItem]s, matching
     * [SubjectSummary.computeMarksAverage] rules (excluding non-expired points).
     */
    fun computeWeightedSumAndTotalWeight(
        marks: List<MarkItem>,
        showWeighted: Boolean,
        fallbackAverage: Double = 0.0
    ): Pair<Double, Double> {
        val validMarks = marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
        if (validMarks.isEmpty()) {
            return if (fallbackAverage > 0.0) fallbackAverage to 1.0 else 0.0 to 0.0
        }
        var sum = 0.0
        var totalWeight = 0.0
        for (mark in validMarks) {
            val w = if (showWeighted) mark.weight.coerceAtLeast(0.1) else 1.0
            sum += mark.effectiveValue * w
            totalWeight += w
        }
        return sum to totalWeight
    }

    /**
     * Convenience wrapper that formats the What-If GPA line directly for a [SubjectSummary],
     * matching [SubjectSummary.getCurrentPeriodAverage] active-period selection when available.
     */
    fun formatWhatIfForSubject(
        subject: SubjectSummary,
        showWeighted: Boolean,
        todayIso: String = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
    ): String {
        val activePeriod = subject.periods.firstOrNull { p ->
            p.startDate.isNotBlank() && p.endDate.isNotBlank() && todayIso in p.startDate..p.endDate
        } ?: subject.periods.lastOrNull { it.marks.isNotEmpty() || it.average > 0.0 }

        val periodMarks = if (activePeriod != null) {
            activePeriod.marks.ifEmpty {
                if (activePeriod.startDate.isNotBlank() && activePeriod.endDate.isNotBlank()) {
                    subject.marks.filter { m ->
                        val d = m.date.substringBefore("T").trim()
                        d.isNotBlank() && d in activePeriod.startDate..activePeriod.endDate
                    }
                } else emptyList()
            }
        } else emptyList()

        val (sum, totalWeight) = when {
            periodMarks.isNotEmpty() -> {
                val periodFallback = if (showWeighted && activePeriod != null && activePeriod.average > 0.0) activePeriod.average else 0.0
                computeWeightedSumAndTotalWeight(
                    marks = periodMarks,
                    showWeighted = showWeighted,
                    fallbackAverage = periodFallback
                )
            }
            activePeriod != null && showWeighted && activePeriod.average > 0.0 -> {
                activePeriod.average to 1.0
            }
            else -> {
                computeWeightedSumAndTotalWeight(
                    marks = subject.marks,
                    showWeighted = showWeighted,
                    fallbackAverage = subject.averageMark
                )
            }
        }
        return formatWhatIfGpaNotificationLine(sum, totalWeight)
    }
}

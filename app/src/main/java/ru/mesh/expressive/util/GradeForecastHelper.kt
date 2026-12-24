package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import kotlin.math.floor
import kotlin.math.roundToInt

data class GradeForecastEntry(
    val subject: String,
    val averageMark: Double,
    val predictedGrade: Int,
    val isFinalized: Boolean,
    val deltaToNextGrade: Double?,
    val fivesToNextGrade: Int?
) {
    val isBorderline: Boolean
        get() = !isFinalized && deltaToNextGrade != null && deltaToNextGrade <= 0.15
}

data class GradeForecastSummary(
    val count5: Int,
    val count4: Int,
    val count3: Int,
    val count2: Int,
    val borderlineCount: Int,
    val entries: List<GradeForecastEntry>
) {
    val totalSubjects: Int get() = entries.size
}

object GradeForecastHelper {

    fun computeThresholdsFromTarget(targetScore: Double): RoundingLimits {
        val clamped = targetScore.coerceIn(2.05, 5.0)
        val rawFrac = clamped - floor(clamped)
        val frac = when {
            clamped >= 4.995 -> 0.99
            rawFrac < 0.05 -> 0.50
            else -> (rawFrac * 100.0).roundToInt() / 100.0
        }
        return RoundingLimits(
            three = ((2.0 + frac) * 100.0).roundToInt() / 100.0,
            four = ((3.0 + frac) * 100.0).roundToInt() / 100.0,
            five = ((4.0 + frac) * 100.0).roundToInt() / 100.0,
            isFromServer = false,
            isManualOverride = true
        )
    }

    fun nextGradeThreshold(
        currentPredicted: Int,
        limits: RoundingLimits = RoundingLimits()
    ): Double? = when (currentPredicted) {
        4 -> limits.five
        3 -> limits.four
        2 -> limits.three
        else -> null
    }

    fun predictedGradeForAverage(
        avg: Double,
        limits: RoundingLimits = RoundingLimits()
    ): Int = limits.resolveFinalMark(avg).takeIf { it in 2..5 } ?: 2

    fun computeForecastSummary(
        summaries: List<SubjectSummary>,
        showWeightedGpa: Boolean,
        limits: RoundingLimits = RoundingLimits()
    ): GradeForecastSummary {
        val entries = summaries.mapNotNull { subj ->
            val validMarks = subj.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
            val effAvg = if (validMarks.isNotEmpty()) {
                if (showWeightedGpa) {
                    val wTotal = validMarks.sumOf { it.weight }
                    if (wTotal > 0.0) validMarks.sumOf { it.effectiveValue * it.weight } / wTotal else subj.averageMark
                } else {
                    validMarks.map { it.effectiveValue }.average()
                }
            } else {
                subj.averageMark
            }

            val finalInt = subj.finalMark?.trim()?.toIntOrNull()?.takeIf { it in 2..5 }
            if (finalInt == null && effAvg <= 0.0) return@mapNotNull null

            val predicted = finalInt ?: predictedGradeForAverage(effAvg, limits)
            val threshold = if (finalInt == null) nextGradeThreshold(predicted, limits) else null
            val delta = threshold?.let { (it - effAvg).coerceAtLeast(0.0) }

            val fivesNeeded = if (threshold != null && effAvg < threshold) {
                if (validMarks.isNotEmpty()) {
                    val sum = if (showWeightedGpa) validMarks.sumOf { it.effectiveValue * it.weight } else validMarks.sumOf { it.effectiveValue.toDouble() }
                    val weight = if (showWeightedGpa) validMarks.sumOf { it.weight } else validMarks.size.toDouble()
                    var k = 1
                    while (k <= 15 && (sum + 5.0 * k) / (weight + k) < threshold) {
                        k++
                    }
                    if (k <= 15) k else null
                } else {
                    null
                }
            } else {
                null
            }

            GradeForecastEntry(
                subject = subj.subject,
                averageMark = effAvg,
                predictedGrade = predicted,
                isFinalized = finalInt != null,
                deltaToNextGrade = delta,
                fivesToNextGrade = fivesNeeded
            )
        }.sortedWith(
            compareByDescending<GradeForecastEntry> { it.isBorderline }
                .thenByDescending { it.predictedGrade }
                .thenBy { it.subject }
        )

        return GradeForecastSummary(
            count5 = entries.count { it.predictedGrade == 5 },
            count4 = entries.count { it.predictedGrade == 4 },
            count3 = entries.count { it.predictedGrade == 3 },
            count2 = entries.count { it.predictedGrade == 2 },
            borderlineCount = entries.count { it.isBorderline },
            entries = entries
        )
    }
}

package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import java.util.Locale
import kotlin.math.floor

data class SafeMarginResult(
    val subject: String,
    val currentAverage: Double,
    val currentGrade: Int,
    val threshold: Double,
    val simulatedWeight: Double,
    val isWeightedMode: Boolean,
    val maxCountOfThrees: Int,
    val maxCountOfTwos: Int,
    val resultingAvgIfOneTwo: Double,
    val resultingGradeIfOneTwo: Int,
    val resultingAvgIfOneThree: Double,
    val resultingGradeIfOneThree: Int,
    val threesUnlimited: Boolean,
    val hasEnoughData: Boolean
) {
    val isOnEdge: Boolean
        get() = currentGrade >= 3 && maxCountOfTwos == 0 && (maxCountOfThrees == 0 && !threesUnlimited)
}

/**
 * Pure downward cushion calculator answering:
 * «Сколько "3" или "2" предмет выдержит без падения оценки?»
 */
object SafeMarginHelper {

    private const val EPS = 1e-9

    fun calculate(
        subject: SubjectSummary,
        limits: RoundingLimits,
        showWeightedGpa: Boolean,
        markWeight: Double = 1.0
    ): SafeMarginResult {
        val effectiveWeight = if (showWeightedGpa) markWeight.coerceAtLeast(0.1) else 1.0
        val validMarks = subject.marks.filter {
            (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5
        }

        val (weightedSum, totalWeight) = if (validMarks.isNotEmpty()) {
            var sum = 0.0
            var weight = 0.0
            for (mark in validMarks) {
                val w = if (showWeightedGpa) mark.weight.coerceAtLeast(0.1) else 1.0
                sum += mark.effectiveValue * w
                weight += w
            }
            sum to weight
        } else if (subject.averageMark > 0.0) {
            subject.averageMark to 1.0
        } else {
            return SafeMarginResult(
                subject = subject.subject,
                currentAverage = 0.0,
                currentGrade = 0,
                threshold = 0.0,
                simulatedWeight = effectiveWeight,
                isWeightedMode = showWeightedGpa,
                maxCountOfThrees = 0,
                maxCountOfTwos = 0,
                resultingAvgIfOneTwo = 0.0,
                resultingGradeIfOneTwo = 0,
                resultingAvgIfOneThree = 0.0,
                resultingGradeIfOneThree = 0,
                threesUnlimited = false,
                hasEnoughData = false
            )
        }

        val currentAvg = if (totalWeight > 0.0) weightedSum / totalWeight else 0.0
        val currentGrade = limits.resolveFinalMark(currentAvg)
        val threshold = limits.thresholdFor(currentGrade)

        val avgIfOneTwo = (weightedSum + 2.0 * effectiveWeight) / (totalWeight + effectiveWeight)
        val gradeIfOneTwo = limits.resolveFinalMark(avgIfOneTwo)
        val avgIfOneThree = (weightedSum + 3.0 * effectiveWeight) / (totalWeight + effectiveWeight)
        val gradeIfOneThree = limits.resolveFinalMark(avgIfOneThree)

        if (currentGrade < 3 || totalWeight <= 0.0) {
            return SafeMarginResult(
                subject = subject.subject,
                currentAverage = currentAvg,
                currentGrade = currentGrade,
                threshold = threshold,
                simulatedWeight = effectiveWeight,
                isWeightedMode = showWeightedGpa,
                maxCountOfThrees = 0,
                maxCountOfTwos = 0,
                resultingAvgIfOneTwo = avgIfOneTwo,
                resultingGradeIfOneTwo = gradeIfOneTwo,
                resultingAvgIfOneThree = avgIfOneThree,
                resultingGradeIfOneThree = gradeIfOneThree,
                threesUnlimited = false,
                hasEnoughData = true
            )
        }

        val threesUnlimited = 3.0 >= threshold - EPS
        val maxThrees = if (threesUnlimited) {
            Int.MAX_VALUE
        } else {
            computeMaxCount(
                weightedSum = weightedSum,
                totalWeight = totalWeight,
                markValue = 3,
                markWeight = effectiveWeight,
                threshold = threshold,
                targetGrade = currentGrade,
                limits = limits
            )
        }

        val maxTwos = computeMaxCount(
            weightedSum = weightedSum,
            totalWeight = totalWeight,
            markValue = 2,
            markWeight = effectiveWeight,
            threshold = threshold,
            targetGrade = currentGrade,
            limits = limits
        )

        return SafeMarginResult(
            subject = subject.subject,
            currentAverage = currentAvg,
            currentGrade = currentGrade,
            threshold = threshold,
            simulatedWeight = effectiveWeight,
            isWeightedMode = showWeightedGpa,
            maxCountOfThrees = maxThrees,
            maxCountOfTwos = maxTwos,
            resultingAvgIfOneTwo = avgIfOneTwo,
            resultingGradeIfOneTwo = gradeIfOneTwo,
            resultingAvgIfOneThree = avgIfOneThree,
            resultingGradeIfOneThree = gradeIfOneThree,
            threesUnlimited = threesUnlimited,
            hasEnoughData = true
        )
    }

    private fun computeMaxCount(
        weightedSum: Double,
        totalWeight: Double,
        markValue: Int,
        markWeight: Double,
        threshold: Double,
        targetGrade: Int,
        limits: RoundingLimits
    ): Int {
        val buffer = weightedSum - threshold * totalWeight
        val denom = markWeight * (threshold - markValue)
        if (buffer < -EPS || denom <= EPS) return 0

        var count = floor((buffer + EPS) / denom).toInt().coerceAtLeast(0)
        // Guard against floating-point edge discrepancies near exact threshold boundaries
        while (count > 0) {
            val avg = (weightedSum + count * markWeight * markValue) / (totalWeight + count * markWeight)
            if (limits.resolveFinalMark(avg + EPS) >= targetGrade) break
            count--
        }
        return count
    }

    fun formatHeadline(result: SafeMarginResult, isAntiStressMode: Boolean): String {
        if (!result.hasEnoughData) {
            return "Пока недостаточно оценок для расчёта запаса"
        }
        if (result.currentGrade <= 2) {
            return if (isAntiStressMode) {
                "Средний балл ${formatAvg(result.currentAverage)} — сейчас важнее любые положительные оценки"
            } else {
                "Текущая оценка «2» (${formatAvg(result.currentAverage)}) — запас ниже отсутствует"
            }
        }

        val avg2Str = formatAvg(result.resultingAvgIfOneTwo)
        val avg3Str = formatAvg(result.resultingAvgIfOneThree)

        if (isAntiStressMode) {
            return when {
                result.threesUnlimited && result.maxCountOfTwos > 0 ->
                    "Хороший запас: выдержит до ${result.maxCountOfTwos}×«2» ($avg2Str), а «3» не меняют итог"
                result.maxCountOfThrees > 0 && result.maxCountOfTwos > 0 ->
                    "Запас прочности: ${result.maxCountOfThrees}×«3» ($avg3Str) или ${result.maxCountOfTwos}×«2» ($avg2Str)"
                result.maxCountOfThrees > 0 ->
                    "Есть запас: выдержит ${result.maxCountOfThrees}×«3» (балл $avg3Str)"
                result.threesUnlimited ->
                    "Оценка «3» сохранит ориентир «${result.currentGrade}» ($avg3Str)"
                else ->
                    "Близко к порогу ${formatAvg(result.threshold)}: одна «3» даст $avg3Str (ориентир «${result.resultingGradeIfOneThree}»)"
            }
        }

        return when {
            result.threesUnlimited && result.maxCountOfTwos > 0 ->
                "Запас: выдержит ${result.maxCountOfTwos}×«2» ($avg2Str); «3» не снижают «${result.currentGrade}»"
            result.maxCountOfThrees > 0 && result.maxCountOfTwos > 0 ->
                "Запас: выдержит ${result.maxCountOfThrees}×«3» ($avg3Str) или ${result.maxCountOfTwos}×«2» ($avg2Str)"
            result.maxCountOfThrees > 0 ->
                "Запас: выдержит ${result.maxCountOfThrees}×«3» ($avg3Str), «2» уронит до $avg2Str → «${result.resultingGradeIfOneTwo}»"
            result.threesUnlimited ->
                "Одна «2» снизит до $avg2Str → «${result.resultingGradeIfOneTwo}»; «3» безопасны"
            else ->
                "На грани: одна «3» снизит до $avg3Str → выйдет «${result.resultingGradeIfOneThree}»"
        }
    }

    fun formatAvg(value: Double): String = String.format(Locale.US, "%.2f", value)
}

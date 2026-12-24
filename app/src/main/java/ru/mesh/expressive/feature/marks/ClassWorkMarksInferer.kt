package ru.mesh.expressive.feature.marks

import ru.mesh.expressive.data.model.AcademicClassRankItem
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

enum class InferenceConfidence {
    EXACT,
    HIGH,
    LIKELY,
    UNCHANGED_APPROX,
    UNKNOWN
}

enum class ClassWorkInferenceStatus {
    READY,
    AWAITING_OVERNIGHT_UPDATE,
    INSUFFICIENT_DATA
}

data class InferredClassmateWorkMark(
    val personId: String,
    val displayName: String,
    val isCurrentUser: Boolean,
    val avgBefore: Double,
    val avgAfter: Double,
    val delta: Double,
    val inferredMark: Int?,
    val confidence: InferenceConfidence,
    val note: String
)

data class ClassWorkInferenceResult(
    val status: ClassWorkInferenceStatus,
    val statusMessage: String,
    val dateBefore: String,
    val dateAfter: String,
    val workWeight: Int,
    val entries: List<InferredClassmateWorkMark>,
    val histogram: Map<Int, Int>
)

/**
 * Pure JVM-testable mathematical inference engine for classmates' marks on a specific work.
 *
 * MЭШ `rank/class` updates ONLY ONCE OVERNIGHT:
 * a mark posted on date `D` shows up in `rank/class` on `D + 1` (or `D + 2` over a weekend).
 * By comparing `avgBefore` and `avgAfter` for each classmate with the work weight `w` and
 * reconciling candidates against the official `classHistogram` counts, we infer each classmate's
 * most likely mark for that work.
 */
object ClassWorkMarksInferer {

    const val OVERNIGHT_WAIT_MESSAGE =
        "Рейтинг МЭШ обновляется ночью — расчёт оценок класса появится завтра утром!"

    private const val DELTA_EPS = 0.005
    private const val ROUND2_TOLERANCE = 0.006
    private const val MIN_N_PREV = 1
    private const val MAX_N_PREV = 45
    private const val DEFAULT_CLASS_N_PREV = 8

    private data class MarkCandidate(
        val mark: Int,
        val bestNPrev: Int,
        val minContinuousResidual: Double,
        val isExactPriorSum: Boolean,
        val matchingNPrevCount: Int
    )

    private data class StudentDeltaPair(
        val key: String,
        val personId: String,
        val displayName: String,
        val isCurrentUser: Boolean,
        val avgBefore: Double,
        val avgAfter: Double,
        val delta: Double
    )

    fun inferClassMarksForWork(
        workDate: String,
        todayIso: String,
        workWeight: Int,
        classHistogram: Map<Int, Int>,
        ranksBefore: List<AcademicClassRankItem>,
        ranksAfter: List<AcademicClassRankItem>,
        dateBefore: String,
        dateAfter: String,
        myMark: Int? = null
    ): ClassWorkInferenceResult {
        val effectiveWeight = workWeight.coerceAtLeast(1)
        val normalizedHistogram = classHistogram
            .filter { (mark, count) -> mark in 2..5 && count > 0 }
        val cleanWorkDate = workDate.substringBefore("T").trim().take(10)
        val cleanToday = todayIso.substringBefore("T").trim().take(10)
        val cleanDateBefore = dateBefore.substringBefore("T").trim().take(10)
        val cleanDateAfter = dateAfter.substringBefore("T").trim().take(10)

        if (ranksBefore.isEmpty() || ranksAfter.isEmpty()) {
            return ClassWorkInferenceResult(
                status = ClassWorkInferenceStatus.INSUFFICIENT_DATA,
                statusMessage = "Недостаточно данных рейтинга класса для расчёта",
                dateBefore = cleanDateBefore,
                dateAfter = cleanDateAfter,
                workWeight = effectiveWeight,
                entries = emptyList(),
                histogram = normalizedHistogram
            )
        }

        val pairs = matchStudentPairs(ranksBefore, ranksAfter)
        if (pairs.isEmpty()) {
            return ClassWorkInferenceResult(
                status = ClassWorkInferenceStatus.INSUFFICIENT_DATA,
                statusMessage = "Не удалось сопоставить список класса между $cleanDateBefore и $cleanDateAfter",
                dateBefore = cleanDateBefore,
                dateAfter = cleanDateAfter,
                workWeight = effectiveWeight,
                entries = emptyList(),
                histogram = normalizedHistogram
            )
        }

        val changedCount = pairs.count { p ->
            (p.avgBefore > 0.0 && abs(p.avgAfter - p.avgBefore) >= DELTA_EPS) ||
                (p.avgBefore <= 0.0 && p.avgAfter in 1.99..5.01)
        }

        val awaitingOvernight = changedCount == 0 && (
            (cleanWorkDate.isNotBlank() && cleanToday.isNotBlank() && cleanWorkDate >= cleanToday) ||
                (cleanDateAfter.isNotBlank() && cleanToday.isNotBlank() && cleanDateAfter > cleanToday)
            )
        if (awaitingOvernight) {
            return ClassWorkInferenceResult(
                status = ClassWorkInferenceStatus.AWAITING_OVERNIGHT_UPDATE,
                statusMessage = OVERNIGHT_WAIT_MESSAGE,
                dateBefore = cleanDateBefore,
                dateAfter = cleanDateAfter,
                workWeight = effectiveWeight,
                entries = emptyList(),
                histogram = normalizedHistogram
            )
        }

        val remainingHistogram = normalizedHistogram.toMutableMap()
        val resolved = LinkedHashMap<String, InferredClassmateWorkMark>()
        val exactNPrevs = mutableListOf<Int>()

        // Pass 1: Current user's known mark (always EXACT)
        for (pair in pairs) {
            if (pair.isCurrentUser && myMark != null && myMark in 2..5) {
                decrementHistogram(remainingHistogram, myMark)
                if (pair.avgBefore > 0.0 && abs(pair.delta) >= DELTA_EPS) {
                    findBestCandidateForMark(pair.avgBefore, pair.avgAfter, effectiveWeight, myMark)?.let {
                        exactNPrevs.add(it.bestNPrev)
                    }
                }
                resolved[pair.key] = InferredClassmateWorkMark(
                    personId = pair.personId,
                    displayName = pair.displayName,
                    isCurrentUser = true,
                    avgBefore = pair.avgBefore,
                    avgAfter = pair.avgAfter,
                    delta = pair.delta,
                    inferredMark = myMark,
                    confidence = InferenceConfidence.EXACT,
                    note = "Ваша оценка за работу"
                )
            }
        }

        // Collect mathematical candidates for all remaining students with avg movement
        val candidatesByKey = LinkedHashMap<String, List<MarkCandidate>>()
        val unchangedPairs = mutableListOf<StudentDeltaPair>()

        for (pair in pairs) {
            if (pair.key in resolved) continue

            // First ever mark in this subject
            if (pair.avgBefore <= 0.0 && pair.avgAfter in 1.99..5.01) {
                val nearest = round(pair.avgAfter).toInt()
                if (nearest in 2..5 && abs(pair.avgAfter - nearest) <= 0.01) {
                    decrementHistogram(remainingHistogram, nearest)
                    resolved[pair.key] = InferredClassmateWorkMark(
                        personId = pair.personId,
                        displayName = pair.displayName,
                        isCurrentUser = pair.isCurrentUser,
                        avgBefore = pair.avgBefore,
                        avgAfter = pair.avgAfter,
                        delta = pair.delta,
                        inferredMark = nearest,
                        confidence = InferenceConfidence.EXACT,
                        note = "Первая оценка по предмету"
                    )
                    continue
                }
            }

            if (pair.avgBefore > 0.0 && abs(pair.delta) >= DELTA_EPS) {
                val mathCandidates = findMatchingMarks(pair.avgBefore, pair.avgAfter, effectiveWeight)
                if (mathCandidates.size == 1) {
                    val only = mathCandidates.first()
                    exactNPrevs.add(only.bestNPrev)
                    decrementHistogram(remainingHistogram, only.mark)
                    resolved[pair.key] = InferredClassmateWorkMark(
                        personId = pair.personId,
                        displayName = pair.displayName,
                        isCurrentUser = pair.isCurrentUser,
                        avgBefore = pair.avgBefore,
                        avgAfter = pair.avgAfter,
                        delta = pair.delta,
                        inferredMark = only.mark,
                        confidence = InferenceConfidence.EXACT,
                        note = "Единственное решение (до работы ≈${only.bestNPrev} вес.)"
                    )
                } else {
                    candidatesByKey[pair.key] = mathCandidates
                }
            } else {
                unchangedPairs.add(pair)
            }
        }

        // Estimate class median prior weight from exact matches for tie-breaking ambiguous classmates
        val classMedianNPrev = if (exactNPrevs.isNotEmpty()) {
            val sortedN = exactNPrevs.sorted()
            sortedN[sortedN.size / 2]
        } else {
            DEFAULT_CLASS_N_PREV
        }

        // Pass 2: Students where histogram restricts multiple mathematical candidates down to 1
        val ambiguousPairs = pairs.filter { it.key in candidatesByKey }
            .sortedWith(
                compareBy<StudentDeltaPair> { candidatesByKey[it.key]?.size ?: Int.MAX_VALUE }
                    .thenByDescending { abs(it.delta) }
            )

        val stillAmbiguous = mutableListOf<StudentDeltaPair>()
        for (pair in ambiguousPairs) {
            val allCands = candidatesByKey[pair.key].orEmpty()
            if (allCands.isEmpty()) {
                // No solution within nPrev 1..45: check if ONLY ONE mark in 2..5 matches the direction of delta
                val directional = (2..5).filter { m ->
                    (pair.delta > 0 && m > pair.avgBefore) || (pair.delta < 0 && m < pair.avgBefore)
                }
                if (directional.size == 1) {
                    val forcedMark = directional.first()
                    val inHist = normalizedHistogram.isEmpty() || remainingHistogram.getOrDefault(forcedMark, 0) > 0
                    if (inHist) decrementHistogram(remainingHistogram, forcedMark)
                    resolved[pair.key] = InferredClassmateWorkMark(
                        personId = pair.personId,
                        displayName = pair.displayName,
                        isCurrentUser = pair.isCurrentUser,
                        avgBefore = pair.avgBefore,
                        avgAfter = pair.avgAfter,
                        delta = pair.delta,
                        inferredMark = forcedMark,
                        confidence = if (inHist) InferenceConfidence.HIGH else InferenceConfidence.LIKELY,
                        note = if (pair.delta > 0) "Единственная оценка выше среднего" else "Единственная оценка ниже среднего"
                    )
                } else {
                    resolved[pair.key] = InferredClassmateWorkMark(
                        personId = pair.personId,
                        displayName = pair.displayName,
                        isCurrentUser = pair.isCurrentUser,
                        avgBefore = pair.avgBefore,
                        avgAfter = pair.avgAfter,
                        delta = pair.delta,
                        inferredMark = null,
                        confidence = InferenceConfidence.UNKNOWN,
                        note = "Несколько оценок за день или большой объём оценок"
                    )
                }
                continue
            }

            if (normalizedHistogram.isNotEmpty()) {
                val histMatched = allCands.filter { normalizedHistogram.getOrDefault(it.mark, 0) > 0 }
                if (histMatched.size == 1) {
                    val picked = histMatched.first()
                    decrementHistogram(remainingHistogram, picked.mark)
                    resolved[pair.key] = InferredClassmateWorkMark(
                        personId = pair.personId,
                        displayName = pair.displayName,
                        isCurrentUser = pair.isCurrentUser,
                        avgBefore = pair.avgBefore,
                        avgAfter = pair.avgAfter,
                        delta = pair.delta,
                        inferredMark = picked.mark,
                        confidence = InferenceConfidence.HIGH,
                        note = "Подтверждено гистограммой класса"
                    )
                    continue
                }
            }
            stillAmbiguous.add(pair)
        }

        // Pass 3: Reconcile remaining ambiguous students against remaining histogram slots + residual + plausible nPrev
        for (pair in stillAmbiguous) {
            val allCands = candidatesByKey[pair.key].orEmpty()
            val availableInRemHist = if (normalizedHistogram.isNotEmpty()) {
                allCands.filter { remainingHistogram.getOrDefault(it.mark, 0) > 0 }
            } else {
                emptyList()
            }

            val pool = if (availableInRemHist.isNotEmpty()) availableInRemHist else allCands
            val ranked = pool.sortedWith(
                compareBy<MarkCandidate> { if (it.isExactPriorSum) 0 else 1 }
                    .thenBy { round4(it.minContinuousResidual) }
                    .thenBy { abs(it.bestNPrev - classMedianNPrev) }
                    .thenBy { it.bestNPrev }
            )
            val best = ranked.first()
            val forcedByRemainingHist = normalizedHistogram.isNotEmpty() && availableInRemHist.size == 1
            if (availableInRemHist.isNotEmpty()) {
                decrementHistogram(remainingHistogram, best.mark)
            }
            val confidence = if (forcedByRemainingHist) InferenceConfidence.HIGH else InferenceConfidence.LIKELY
            val otherMarks = allCands.filter { it.mark != best.mark }.map { it.mark }.sortedDescending()
            val note = when {
                forcedByRemainingHist -> "Уточнено по остатку гистограммы класса"
                otherMarks.isNotEmpty() -> "Возможны также: ${otherMarks.joinToString("/")}"
                else -> "Наиболее вероятная по сдвигу среднего"
            }

            resolved[pair.key] = InferredClassmateWorkMark(
                personId = pair.personId,
                displayName = pair.displayName,
                isCurrentUser = pair.isCurrentUser,
                avgBefore = pair.avgBefore,
                avgAfter = pair.avgAfter,
                delta = pair.delta,
                inferredMark = best.mark,
                confidence = confidence,
                note = note
            )
        }

        // Pass 4: Unchanged classmates (abs(delta) < 0.005)
        // Prioritize classmates whose avgBefore is closest to the integer mark (getting that mark causes ~0 delta)
        val sortedUnchanged = unchangedPairs.sortedBy { p ->
            if (p.avgBefore > 0.0) abs(p.avgBefore - round(p.avgBefore)) else Double.MAX_VALUE
        }
        for (pair in sortedUnchanged) {
            val approxMark = if (pair.avgBefore > 0.0) round(pair.avgBefore).toInt() else -1
            if (approxMark in 2..5 && remainingHistogram.getOrDefault(approxMark, 0) > 0) {
                decrementHistogram(remainingHistogram, approxMark)
                resolved[pair.key] = InferredClassmateWorkMark(
                    personId = pair.personId,
                    displayName = pair.displayName,
                    isCurrentUser = pair.isCurrentUser,
                    avgBefore = pair.avgBefore,
                    avgAfter = pair.avgAfter,
                    delta = pair.delta,
                    inferredMark = approxMark,
                    confidence = InferenceConfidence.UNCHANGED_APPROX,
                    note = "Средний не сдвинулся (≈$approxMark)"
                )
            } else {
                resolved[pair.key] = InferredClassmateWorkMark(
                    personId = pair.personId,
                    displayName = pair.displayName,
                    isCurrentUser = pair.isCurrentUser,
                    avgBefore = pair.avgBefore,
                    avgAfter = pair.avgAfter,
                    delta = pair.delta,
                    inferredMark = null,
                    confidence = InferenceConfidence.UNKNOWN,
                    note = "Без изменений / не сдавал"
                )
            }
        }

        val sortedEntries = resolved.values.sortedWith(
            compareBy<InferredClassmateWorkMark> { if (it.isCurrentUser) 0 else 1 }
                .thenBy { confidenceSortTier(it.confidence) }
                .thenByDescending { it.inferredMark ?: Int.MIN_VALUE }
                .thenByDescending { it.delta }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
        )

        val inferredCount = sortedEntries.count { it.inferredMark != null }
        val statusMsg = if (changedCount == 0 && inferredCount == 0) {
            "Средние баллы класса не изменились между $cleanDateBefore и $cleanDateAfter"
        } else {
            "Рассчитано оценок: $inferredCount из ${sortedEntries.size} ($cleanDateBefore → $cleanDateAfter)"
        }

        return ClassWorkInferenceResult(
            status = ClassWorkInferenceStatus.READY,
            statusMessage = statusMsg,
            dateBefore = cleanDateBefore,
            dateAfter = cleanDateAfter,
            workWeight = effectiveWeight,
            entries = sortedEntries,
            histogram = normalizedHistogram
        )
    }

    private fun confidenceSortTier(confidence: InferenceConfidence): Int = when (confidence) {
        InferenceConfidence.EXACT, InferenceConfidence.HIGH -> 0
        InferenceConfidence.LIKELY -> 1
        InferenceConfidence.UNCHANGED_APPROX -> 2
        InferenceConfidence.UNKNOWN -> 3
    }

    private fun findMatchingMarks(
        avgBefore: Double,
        avgAfter: Double,
        workWeight: Int
    ): List<MarkCandidate> {
        val result = mutableListOf<MarkCandidate>()
        for (m in 2..5) {
            findBestCandidateForMark(avgBefore, avgAfter, workWeight, m)?.let { result.add(it) }
        }
        return result
    }

    private fun findBestCandidateForMark(
        avgBefore: Double,
        avgAfter: Double,
        workWeight: Int,
        mark: Int
    ): MarkCandidate? {
        val delta = avgAfter - avgBefore
        if (delta > 0.0 && mark <= avgBefore) return null
        if (delta < 0.0 && mark >= avgBefore) return null

        var bestNPrev = -1
        var bestResidual = Double.MAX_VALUE
        var bestExactPrior = false
        var matchCount = 0

        for (nPrev in MIN_N_PREV..MAX_N_PREV) {
            val denom = (nPrev + workWeight).toDouble()
            val directRaw = (avgBefore * nPrev + mark * workWeight) / denom
            val directRounded = round2(directRaw)
            val directMatches = abs(directRounded - avgAfter) <= ROUND2_TOLERANCE

            val sPrev = round(avgBefore * nPrev).toInt()
            val isExactPrior = abs(round2(sPrev.toDouble() / nPrev) - avgBefore) <= ROUND2_TOLERANCE
            val exactSumRaw = (sPrev + mark * workWeight).toDouble() / denom
            val exactSumMatches = isExactPrior && abs(round2(exactSumRaw) - avgAfter) <= ROUND2_TOLERANCE

            if (!directMatches && !exactSumMatches) continue

            matchCount++
            val contRes = if (exactSumMatches) {
                minOf(abs(directRaw - avgAfter), abs(exactSumRaw - avgAfter))
            } else {
                abs(directRaw - avgAfter)
            }

            val isBetter = when {
                bestNPrev < 0 -> true
                isExactPrior && !bestExactPrior && contRes <= bestResidual + 0.004 -> true
                !isExactPrior && bestExactPrior && bestResidual <= contRes + 0.004 -> false
                contRes + 0.0005 < bestResidual -> true
                abs(contRes - bestResidual) <= 0.0005 -> abs(nPrev - DEFAULT_CLASS_N_PREV) < abs(bestNPrev - DEFAULT_CLASS_N_PREV)
                else -> false
            }

            if (isBetter) {
                bestNPrev = nPrev
                bestResidual = contRes
                bestExactPrior = isExactPrior
            }
        }

        if (bestNPrev < 0) return null
        return MarkCandidate(
            mark = mark,
            bestNPrev = bestNPrev,
            minContinuousResidual = bestResidual,
            isExactPriorSum = bestExactPrior,
            matchingNPrevCount = matchCount
        )
    }

    private fun matchStudentPairs(
        ranksBefore: List<AcademicClassRankItem>,
        ranksAfter: List<AcademicClassRankItem>
    ): List<StudentDeltaPair> {
        fun keyOf(item: AcademicClassRankItem): String = when {
            item.personId.isNotBlank() -> "pid:${item.personId.trim().lowercase(Locale.ROOT)}"
            item.profileId > 0L -> "prof:${item.profileId}"
            else -> "name:${item.displayName.trim().lowercase(Locale.ROOT)}"
        }

        val beforeByKey = LinkedHashMap<String, AcademicClassRankItem>()
        for (item in ranksBefore) {
            beforeByKey[keyOf(item)] = item
        }
        val afterByKey = LinkedHashMap<String, AcademicClassRankItem>()
        for (item in ranksAfter) {
            afterByKey[keyOf(item)] = item
        }

        val allKeys = LinkedHashSet<String>().apply {
            addAll(afterByKey.keys)
            addAll(beforeByKey.keys)
        }

        return allKeys.mapNotNull { key ->
            val before = beforeByKey[key]
            val after = afterByKey[key]
            if (before == null && after == null) return@mapNotNull null

            val avgBefore = before?.averageMark ?: 0.0
            val avgAfter = after?.averageMark ?: before?.averageMark ?: 0.0
            val isMe = (after?.isCurrentUser == true) || (before?.isCurrentUser == true)
            val personId = after?.personId?.ifBlank { before?.personId.orEmpty() }
                ?: before?.personId.orEmpty()
            val displayName = pickBestDisplayName(after?.displayName, before?.displayName)

            StudentDeltaPair(
                key = key,
                personId = personId,
                displayName = displayName,
                isCurrentUser = isMe,
                avgBefore = avgBefore,
                avgAfter = avgAfter,
                delta = round2(avgAfter - avgBefore)
            )
        }
    }

    private fun pickBestDisplayName(primary: String?, secondary: String?): String {
        val p = primary?.trim().orEmpty()
        val s = secondary?.trim().orEmpty()
        val pGeneric = p.isBlank() || p.startsWith("Ученик ") || p == "Одноклассник"
        val sGeneric = s.isBlank() || s.startsWith("Ученик ") || s == "Одноклассник"
        return when {
            !pGeneric -> p
            !sGeneric -> s
            p.isNotBlank() -> p
            s.isNotBlank() -> s
            else -> "Одноклассник"
        }
    }

    private fun decrementHistogram(map: MutableMap<Int, Int>, mark: Int) {
        val current = map[mark] ?: return
        if (current <= 1) {
            map.remove(mark)
        } else {
            map[mark] = current - 1
        }
    }

    internal fun round2(value: Double): Double = round(value * 100.0) / 100.0

    private fun round4(value: Double): Double = round(value * 10000.0) / 10000.0
}

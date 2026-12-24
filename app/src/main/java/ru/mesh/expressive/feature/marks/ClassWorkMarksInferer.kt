package ru.mesh.expressive.feature.marks

import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt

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

/**
 * Дополнительное суточное окно для растянутого выставления оценок учителем
 * (например, часть класса получила оценку на D→D+1, остальные на D+1→D+2 или D+2→D+3).
 */
data class StaggeredTransitionWindow(
    val dateBefore: String,
    val dateAfter: String,
    val ranksBefore: List<AcademicClassRankItem>,
    val ranksAfter: List<AcademicClassRankItem>
)

data class InferredClassmateWorkMark(
    val personId: String,
    val displayName: String,
    val isCurrentUser: Boolean,
    val avgBefore: Double,
    val avgAfter: Double,
    val delta: Double,
    val inferredMark: Int?,
    val confidence: InferenceConfidence,
    val note: String,
    val evidenceTables: List<String> = emptyList(),
    val isMultiMarkDay: Boolean = false,
    val transitionDateBefore: String? = null,
    val transitionDateAfter: String? = null
)

data class ClassWorkInferenceResult(
    val status: ClassWorkInferenceStatus,
    val statusMessage: String,
    val dateBefore: String,
    val dateAfter: String,
    val workWeight: Int,
    val entries: List<InferredClassmateWorkMark>,
    val histogram: Map<Int, Int>,
    val evidenceTables: List<String> = emptyList(),
    val hasStaggeredGrading: Boolean = false
)

/**
 * Pure JVM-testable exact multi-table & global-histogram mathematical inference engine
 * for classmates' marks on a specific work.
 *
 * Architecture (4 stages):
 * 1. Multi-Day Exact Rational Lattice `(S_prev, W_prev)` Prior per student via
 *    [ClassmateRatingDeltaStore.estimateClassPriorStatesOnDate] across all continuous daily snapshots.
 * 2. 4-Table Simultaneous Log-Likelihood Matrix `Cost(student i, outcome o)` combining:
 *    - Exact integer lattice on Subject YEAR `(200*mu - 1)*W <= 200*S < (200*mu + 1)*W`
 *    - Subject MONTH (`averageMark30`) when available
 *    - Simultaneous cross-check on Overall MONTH, Overall SEMESTER, and Overall YEAR
 *      (accounting for whether any other stored subject changed on the same day!)
 *    - Multi-mark same-day (`m*w + m2*w2`) & edit/dot-correction (`m*w + edit`) decomposition
 *    - Rank-Order Tie-Breaking probes & tied rank swaps
 *    - Zero-delta neutral vs absent distinction
 * 3. Exact Global Histogram Assignment Solver (Min-Cost Flow via Successive Shortest Augmenting
 *    Path on integer micro-costs) enforcing HARD capacity constraints `assigned[m] <= histogram[m]`,
 *    plus Leave-One-Out 2nd-best global margin analysis for principled confidence calibration.
 * 4. Support for staggered multi-day grading windows (`D->D+1`, `D+1->D+2`, `D+2->D+3`).
 */
object ClassWorkMarksInferer {

    const val OVERNIGHT_WAIT_MESSAGE =
        "Рейтинг МЭШ обновляется ночью — расчёт оценок класса появится завтра утром!"

    private const val DELTA_EPS = 0.005
    private const val COST_SCALE = 10_000.0
    private const val INF_COST_DOUBLE = 1.0e6
    private const val INF_COST_LONG = 1_000_000_000_000L

    // Calibrated log-likelihood (nat) costs
    private const val COST_MULTI_MARK_BASE = 4.30
    private const val COST_MULTI_MARK_USER_KNOWN_BASE = 0.75
    private const val COST_EDIT_BASE = 4.60
    private const val COST_DELETE_ADD_BASE = 4.80
    private const val COST_FALLBACK_BASE = 7.80
    private const val COST_NONE_CHANGED_BASE = 5.20
    private const val COST_NONE_CHANGED_USER_EXTRA_WORK = 2.40
    private const val COST_NONE_CHANGED_OTHER_WEIGHT_CONFIRMED = 2.80
    private const val COST_NONE_UNCHANGED_FLAT = 2.80
    private const val COST_NONE_UNCHANGED_OVERALL_MOVED = 5.20
    private const val COST_NEUTRAL_FLAT_BASE = 1.90
    private const val COST_HISTORY_CONTRADICTION_PENALTY = 5.50
    private const val COST_PINNED_HISTORY_CONTRADICTION_PENALTY = 7.00

    // Confidence margins (in nats)
    private const val EXACT_MARGIN_THRESHOLD = 4.0
    private const val HIGH_MARGIN_THRESHOLD = 1.2
    private const val UNIQUE_SINGLE_GAP_THRESHOLD = 3.5

    // Bucket indices in flow network
    private const val BUCKET_5 = 0
    private const val BUCKET_4 = 1
    private const val BUCKET_3 = 2
    private const val BUCKET_2 = 3
    private const val BUCKET_NONE = 4
    private const val BUCKET_COUNT = 5

    private fun bucketForMark(mark: Int): Int = when (mark) {
        5 -> BUCKET_5
        4 -> BUCKET_4
        3 -> BUCKET_3
        2 -> BUCKET_2
        else -> BUCKET_NONE
    }

    private fun markForBucket(bucket: Int): Int? = when (bucket) {
        BUCKET_5 -> 5
        BUCKET_4 -> 4
        BUCKET_3 -> 3
        BUCKET_2 -> 2
        else -> null
    }

    private enum class HypothesisKind {
        SINGLE,
        FIRST_MARK,
        MULTI_MARK,
        EDIT_OR_EXTRA,
        NEUTRAL_CONFIRMED,
        NEUTRAL_FLAT,
        FALLBACK,
        NONE_ABSENT,
        NONE_OTHER_WORK
    }

    private data class OutcomeCell(
        val mark: Int?, // null for NONE
        val cost: Double,
        val kind: HypothesisKind,
        val bestWPrev: Int = 0,
        val extraSummary: String? = null,
        val evidenceTables: List<String> = emptyList(),
        val overallContradicted: Boolean = false,
        val overallConfirmed: Boolean = false,
        val rankProbeTightened: Boolean = false,
        val pureSingleCost: Double = INF_COST_DOUBLE
    )

    private data class StudentWorkContext(
        val key: String,
        val storeKey: String,
        val personId: String,
        val profileId: Long,
        val displayName: String,
        val isCurrentUser: Boolean,
        val avgBefore: Double,
        val avgAfter: Double,
        val delta: Double,
        val avgBefore30: Double,
        val avgAfter30: Double,
        val transitionDateBefore: String,
        val transitionDateAfter: String,
        val lagDays: Int,
        val ranksBeforeForTransition: List<AcademicClassRankItem>,
        val ranksAfterForTransition: List<AcademicClassRankItem>
    )

    private data class OverallPairObs(
        val period: RatingDeltaPeriod,
        val beforeAvg: Double,
        val afterAvg: Double,
        val delta: Double,
        val changed: Boolean
    )

    private data class UserSubjectCalibration(
        val weightBefore: Int,
        val sumBefore: Int,
        val exactAvgBefore: Double?,
        val exactAvgAfter: Double?,
        val extraSameDayWeights: List<Int>
    )

    private data class OverallCheckResult(
        val costDelta: Double,
        val confirmedTables: List<String>,
        val contradicted: Boolean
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
        myMark: Int? = null,
        subjectId: Long = 0L,
        allSnapshots: List<ClassmateRatingSnapshot> = emptyList(),
        subjectSummaries: List<SubjectSummary> = emptyList(),
        overallRanksBefore: List<AcademicClassRankItem> = emptyList(),
        overallRanksAfter: List<AcademicClassRankItem> = emptyList(),
        staggeredWindows: List<StaggeredTransitionWindow> = emptyList()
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

        val targetSubjectKey = resolveTargetSubjectKey(subjectId, allSnapshots)
        val unifiedSnapshots = buildUnifiedSnapshots(
            baseSnapshots = allSnapshots,
            targetSubjectKey = targetSubjectKey,
            dateBefore = cleanDateBefore,
            dateAfter = cleanDateAfter,
            ranksBefore = ranksBefore,
            ranksAfter = ranksAfter,
            overallRanksBefore = overallRanksBefore,
            overallRanksAfter = overallRanksAfter,
            staggeredWindows = staggeredWindows
        )

        val calibration = calibrateEnvironment(
            unifiedSnapshots = unifiedSnapshots,
            subjectSummaries = subjectSummaries,
            referenceDateIso = cleanDateAfter.ifBlank { cleanToday }
        )
        val roundingMode = calibration.roundingMode
        val userCalendar = ClassmateRatingDeltaStore.buildUserWorkWeightCalendar(
            subjectSummaries = subjectSummaries,
            todayIso = cleanDateBefore.ifBlank { cleanToday }
        )

        val contexts = buildStudentWorkContexts(
            ranksBefore = ranksBefore,
            ranksAfter = ranksAfter,
            primaryDateBefore = cleanDateBefore,
            primaryDateAfter = cleanDateAfter,
            staggeredWindows = staggeredWindows,
            roundingMode = roundingMode
        )

        if (contexts.isEmpty()) {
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

        val changedCount = contexts.count { c ->
            (c.avgBefore > 0.0 && abs(c.avgAfter - c.avgBefore) >= DELTA_EPS) ||
                (c.avgBefore <= 0.0 && c.avgAfter in 1.99..5.01)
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

        val hasStaggeredUsed = contexts.any { it.lagDays > 0 }

        // User's own exact prior (S_user, W_user), exact unrounded averages, and same-day extra work detector
        val userContext = contexts.firstOrNull { it.isCurrentUser }
        val userCal = analyzeUserSubjectMarks(
            subjectSummaries = subjectSummaries,
            subjectId = subjectId,
            targetSubjectKey = targetSubjectKey,
            workDate = cleanWorkDate,
            dateBefore = userContext?.transitionDateBefore ?: cleanDateBefore,
            dateAfter = userContext?.transitionDateAfter ?: cleanDateAfter,
            workWeight = effectiveWeight,
            myMark = myMark,
            userAvgBefore = userContext?.avgBefore ?: 0.0,
            userAvgAfter = userContext?.avgAfter ?: 0.0,
            roundingMode = roundingMode
        )

        // Pre-index unified snapshots by (period, subjectKey) for O(log N) lookups
        val snapshotsByTable = unifiedSnapshots
            .groupBy { it.period to ClassmateRatingDeltaStore.normalizeSubjectKey(it.subjectKey) }
            .mapValues { (_, list) -> list.sortedBy { it.dateIso } }
        val otherSubjectKeys = snapshotsByTable.keys
            .map { it.second }
            .filter { it != ClassmateRatingDeltaStore.SUBJECT_KEY_ALL && it != targetSubjectKey }
            .distinct()

        // Compute Rank-Order Tie-Breaking probes & tied rank swaps for each student on their transition
        val rankProbesBefore = HashMap<String, RankProbeInterval>()
        val rankProbesAfter = HashMap<String, RankProbeInterval>()
        val tiedRankSwaps = HashMap<String, Pair<Int, Boolean>>()
        for (ctx in contexts) {
            if (!ctx.isCurrentUser) {
                val uExactB = if (ctx.lagDays == 0) userCal.exactAvgBefore else null
                val uExactA = if (ctx.lagDays == 0) userCal.exactAvgAfter else null
                if (uExactB != null) {
                    ClassmateRatingDeltaStore.computeRankProbeIntervalFromRanks(
                        targetStudentKey = ctx.storeKey,
                        currentRankOrder = ctx.ranksBeforeForTransition,
                        userExactAvg = uExactB,
                        roundingMode = roundingMode,
                        targetProfileId = ctx.profileId,
                        targetDisplayName = ctx.displayName
                    )?.let { rankProbesBefore[ctx.key] = it }
                }
                if (uExactA != null) {
                    ClassmateRatingDeltaStore.computeRankProbeIntervalFromRanks(
                        targetStudentKey = ctx.storeKey,
                        currentRankOrder = ctx.ranksAfterForTransition,
                        userExactAvg = uExactA,
                        roundingMode = roundingMode,
                        targetProfileId = ctx.profileId,
                        targetDisplayName = ctx.displayName
                    )?.let { rankProbesAfter[ctx.key] = it }
                }
                val beforeEntries = toSnapshotEntries(ctx.ranksBeforeForTransition, roundingMode)
                val afterEntries = toSnapshotEntries(ctx.ranksAfterForTransition, roundingMode)
                val swap = ClassmateRatingDeltaStore.detectTiedRankSwap(
                    targetStudentKey = ctx.storeKey,
                    beforeEntries = beforeEntries,
                    afterEntries = afterEntries,
                    userExactBefore = uExactB,
                    userExactAfter = uExactA,
                    targetProfileId = ctx.profileId,
                    targetDisplayName = ctx.displayName
                )
                if (swap.first != 0) tiedRankSwaps[ctx.key] = swap
            }
        }

        // ==================== STAGE 1: Multi-Day Exact Rational Lattice (S_prev, W_prev) Prior ====================
        val priorByKey = HashMap<String, StudentPriorStateDistribution>(contexts.size * 2)
        val contextsByBeforeDate = contexts.groupBy { it.transitionDateBefore }
        for ((dBefore, group) in contextsByBeforeDate) {
            val entriesForBatch = group.map { c ->
                ClassmateRatingSnapshotEntry(
                    personId = c.personId,
                    displayName = c.displayName,
                    averageMark = c.avgBefore,
                    rankPlace = 0,
                    isCurrentUser = c.isCurrentUser,
                    profileId = c.profileId
                )
            }
            val probesForBatch = HashMap<String, RankProbeInterval>()
            for (c in group) {
                rankProbesBefore[c.key]?.let { probesForBatch[c.storeKey] = it }
            }
            val batch = ClassmateRatingDeltaStore.estimateClassPriorStatesOnDate(
                allSnapshots = unifiedSnapshots,
                subjectKey = targetSubjectKey,
                dateBefore = dBefore,
                students = entriesForBatch,
                userSubjectWeightBefore = userCal.weightBefore,
                roundingMode = roundingMode,
                rankProbesBefore = probesForBatch
            )
            for (c in group) {
                batch[c.storeKey]?.let { priorByKey[c.key] = it }
            }
        }

        // Pin current user's known mark FIRST and reserve 1 slot in remainingHistogram
        val remainingHistogram = normalizedHistogram.toMutableMap()
        val pinnedUserEntries = LinkedHashMap<String, InferredClassmateWorkMark>()
        for (ctx in contexts) {
            if (ctx.isCurrentUser && myMark != null && myMark in 2..5) {
                decrementHistogram(remainingHistogram, myMark)
                pinnedUserEntries[ctx.key] = InferredClassmateWorkMark(
                    personId = ctx.personId,
                    displayName = ctx.displayName,
                    isCurrentUser = true,
                    avgBefore = ctx.avgBefore,
                    avgAfter = ctx.avgAfter,
                    delta = ctx.delta,
                    inferredMark = myMark,
                    confidence = InferenceConfidence.EXACT,
                    note = "Ваша оценка за работу",
                    evidenceTables = listOf(ClassmateRatingDeltaStore.EVIDENCE_USER_JOURNAL),
                    isMultiMarkDay = userCal.extraSameDayWeights.isNotEmpty(),
                    transitionDateBefore = ctx.transitionDateBefore,
                    transitionDateAfter = ctx.transitionDateAfter
                )
            }
        }

        val activeStudents = contexts.filter { it.key !in pinnedUserEntries }

        // ==================== STAGE 2: 4-Table Simultaneous Cost Matrix Cost(i, o) ====================
        val costMatrix = Array(activeStudents.size) { Array(BUCKET_COUNT) { OutcomeCell(null, INF_COST_DOUBLE, HypothesisKind.NONE_ABSENT) } }
        val singleFeasibleByStudent = Array(activeStudents.size) { HashMap<Int, Double>() }

        for (i in activeStudents.indices) {
            val ctx = activeStudents[i]
            val prior = priorByKey[ctx.key]
            val probeB = rankProbesBefore[ctx.key]
            val probeA = rankProbesAfter[ctx.key]
            val swap = tiedRankSwaps[ctx.key] ?: (0 to false)

            val overallObs = collectOverallObsForStudent(
                snapshotsByTable = snapshotsByTable,
                dateBefore = ctx.transitionDateBefore,
                dateAfter = ctx.transitionDateAfter,
                storeKey = ctx.storeKey,
                profileId = ctx.profileId,
                displayName = ctx.displayName,
                roundingMode = roundingMode
            )
            val otherSubjectsChangedCount = countOtherSubjectsChanged(
                snapshotsByTable = snapshotsByTable,
                otherSubjectKeys = otherSubjectKeys,
                dateBefore = ctx.transitionDateBefore,
                dateAfter = ctx.transitionDateAfter,
                storeKey = ctx.storeKey,
                profileId = ctx.profileId,
                displayName = ctx.displayName,
                roundingMode = roundingMode
            )
            val isIsolatedChange = otherSubjectsChangedCount == 0

            val (cells, pureSingles) = evaluateStudentOutcomes(
                ctx = ctx,
                workWeight = effectiveWeight,
                prior = prior,
                overallObs = overallObs,
                isIsolatedChange = isIsolatedChange,
                calibration = calibration,
                userCalendar = userCalendar,
                userExtraSameDayWeights = userCal.extraSameDayWeights,
                probeBefore = probeB,
                probeAfter = probeA,
                tiedSwapDirection = swap.first,
                hasHistogram = normalizedHistogram.isNotEmpty(),
                roundingMode = roundingMode
            )
            costMatrix[i] = cells
            singleFeasibleByStudent[i] = pureSingles
        }

        // ==================== STAGE 3: Exact Global Min-Cost Flow + Leave-One-Out Margins ====================
        val capacities = IntArray(BUCKET_COUNT) { b ->
            val m = markForBucket(b)
            when {
                m == null -> activeStudents.size
                normalizedHistogram.isEmpty() -> activeStudents.size
                else -> remainingHistogram.getOrDefault(m, 0).coerceAtLeast(0)
            }
        }

        val scaledCosts = Array(activeStudents.size) { i ->
            LongArray(BUCKET_COUNT) { b -> toScaledCost(costMatrix[i][b].cost) }
        }

        val baseSolution = solveMinCostAssignment(
            studentCount = activeStudents.size,
            bucketCapacities = capacities,
            costs = scaledCosts
        )

        val resolved = LinkedHashMap<String, InferredClassmateWorkMark>(contexts.size * 2)
        resolved.putAll(pinnedUserEntries)
        val globalEvidenceSet = LinkedHashSet<String>()
        globalEvidenceSet.add(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT)
        if (normalizedHistogram.isNotEmpty()) globalEvidenceSet.add("Гистограмма")
        if (userCal.weightBefore > 0 || userCal.extraSameDayWeights.isNotEmpty()) {
            globalEvidenceSet.add(ClassmateRatingDeltaStore.EVIDENCE_USER_JOURNAL)
        }

        for (i in activeStudents.indices) {
            val ctx = activeStudents[i]
            val assignedBucket = baseSolution.assignedBucket[i]
            val cell = costMatrix[i][assignedBucket]
            val assignedMark = markForBucket(assignedBucket)

            // Leave-One-Out 2nd-best global assignment margin
            var margin = Double.POSITIVE_INFINITY
            var altMark: Int? = null
            if (assignedMark != null && activeStudents.isNotEmpty()) {
                val altSolution = solveMinCostAssignment(
                    studentCount = activeStudents.size,
                    bucketCapacities = capacities,
                    costs = scaledCosts,
                    forbiddenStudent = i,
                    forbiddenBucket = assignedBucket
                )
                if (altSolution.feasible) {
                    val diffLong = (altSolution.totalCost - baseSolution.totalCost).coerceAtLeast(0L)
                    margin = diffLong.toDouble() / COST_SCALE
                    altMark = markForBucket(altSolution.assignedBucket[i])
                }
            }

            val isChanged = (ctx.avgBefore > 0.0 && abs(ctx.delta) >= DELTA_EPS) ||
                (ctx.avgBefore <= 0.0 && ctx.avgAfter in 1.99..5.01)

            val pureSingles = singleFeasibleByStudent[i]
            val isSingleUniqueByMathOrTables = if (assignedMark != null &&
                (cell.kind == HypothesisKind.SINGLE || cell.kind == HypothesisKind.FIRST_MARK)
            ) {
                val mySingleCost = pureSingles[assignedMark] ?: cell.pureSingleCost
                val otherSingleCosts = pureSingles.filterKeys { it != assignedMark }.values
                otherSingleCosts.isEmpty() || otherSingleCosts.all { it - mySingleCost >= UNIQUE_SINGLE_GAP_THRESHOLD }
            } else {
                false
            }

            val confidence = classifyConfidence(
                assignedMark = assignedMark,
                cell = cell,
                isChanged = isChanged,
                margin = margin,
                isSingleUniqueByMathOrTables = isSingleUniqueByMathOrTables
            )

            val evidence = LinkedHashSet<String>()
            evidence.addAll(cell.evidenceTables)
            if (normalizedHistogram.isNotEmpty() && assignedMark != null &&
                (confidence == InferenceConfidence.EXACT || confidence == InferenceConfidence.HIGH ||
                    confidence == InferenceConfidence.UNCHANGED_APPROX)
            ) {
                evidence.add("Гистограмма")
            }
            if (priorByKey[ctx.key]?.usedHistory == true && assignedMark != null) {
                evidence.add("История")
            }
            globalEvidenceSet.addAll(evidence)

            val note = buildStudentNote(
                ctx = ctx,
                assignedMark = assignedMark,
                cell = cell,
                confidence = confidence,
                altMark = altMark,
                margin = margin,
                hasHistogram = normalizedHistogram.isNotEmpty(),
                prior = priorByKey[ctx.key],
                evidence = evidence.toList()
            )

            resolved[ctx.key] = InferredClassmateWorkMark(
                personId = ctx.personId,
                displayName = ctx.displayName,
                isCurrentUser = ctx.isCurrentUser,
                avgBefore = ctx.avgBefore,
                avgAfter = ctx.avgAfter,
                delta = ctx.delta,
                inferredMark = assignedMark,
                confidence = confidence,
                note = note,
                evidenceTables = evidence.toList(),
                isMultiMarkDay = cell.kind == HypothesisKind.MULTI_MARK ||
                    cell.kind == HypothesisKind.EDIT_OR_EXTRA ||
                    cell.kind == HypothesisKind.NONE_OTHER_WORK,
                transitionDateBefore = ctx.transitionDateBefore,
                transitionDateAfter = ctx.transitionDateAfter
            )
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
            val histTotal = normalizedHistogram.values.sum()
            if (histTotal > 0) {
                "Рассчитано оценок: $inferredCount из $histTotal по гистограмме ($cleanDateBefore → $cleanDateAfter)"
            } else {
                "Рассчитано оценок: $inferredCount из ${sortedEntries.size} ($cleanDateBefore → $cleanDateAfter)"
            }
        }

        return ClassWorkInferenceResult(
            status = ClassWorkInferenceStatus.READY,
            statusMessage = statusMsg,
            dateBefore = cleanDateBefore,
            dateAfter = cleanDateAfter,
            workWeight = effectiveWeight,
            entries = sortedEntries,
            histogram = normalizedHistogram,
            evidenceTables = globalEvidenceSet.toList(),
            hasStaggeredGrading = hasStaggeredUsed
        )
    }

    // ==================== Stage 2: Per-Student 4-Table Simultaneous Likelihood ====================

    private fun evaluateStudentOutcomes(
        ctx: StudentWorkContext,
        workWeight: Int,
        prior: StudentPriorStateDistribution?,
        overallObs: Map<RatingDeltaPeriod, OverallPairObs>,
        isIsolatedChange: Boolean,
        calibration: OverallFormulaCalibration,
        userCalendar: UserWorkWeightCalendar,
        userExtraSameDayWeights: List<Int>,
        probeBefore: RankProbeInterval?,
        probeAfter: RankProbeInterval?,
        tiedSwapDirection: Int,
        hasHistogram: Boolean,
        roundingMode: AverageRoundingMode
    ): Pair<Array<OutcomeCell>, HashMap<Int, Double>> {
        val cells = Array(BUCKET_COUNT) { b ->
            OutcomeCell(mark = markForBucket(b), cost = INF_COST_DOUBLE, kind = HypothesisKind.NONE_ABSENT)
        }
        val pureSingleCosts = HashMap<Int, Double>()

        val lagPenalty = ctx.lagDays * 0.25
        val isFirstEverMark = ctx.avgBefore <= 0.0 && ctx.avgAfter in 1.99..5.01
        val isChanged = isFirstEverMark || (ctx.avgBefore > 0.0 && abs(ctx.delta) >= DELTA_EPS)
        val afterScaled = ClassmateRatingDeltaStore.scaled100(ctx.avgAfter, roundingMode)
        val hasTightProbeB = probeBefore?.tightenedByUser == true
        val hasTightProbeA = probeAfter?.tightenedByUser == true
        val hasUserExtraWork = userExtraSameDayWeights.isNotEmpty()

        // Relative prior states: subtract minNegLogPrior so no entropy offset biases against NONE/H2
        val priorStates = prior?.states.orEmpty()
        val minNegLog = priorStates.minOfOrNull { it.negLogPrior } ?: 0.0
        val priorHistoryUsed = prior?.usedHistory == true
        val priorPinnedW = prior?.exactPinnedWeight

        // Fallback lattice pairs when prior has no history or as penalized outside-prior backup
        val fallbackPairs: List<Pair<Int, Int>> by lazy {
            if (ctx.avgBefore > 0.0) {
                ClassmateRatingDeltaStore.findRationalLatticePairs(ctx.avgBefore, 1..60, roundingMode)
            } else {
                emptyList()
            }
        }
        val modalW = prior?.modalWeight?.takeIf { it > 0 } ?: 8

        // ---------- CASE A: First ever mark in this subject (avgBefore <= 0, avgAfter > 0) ----------
        if (isFirstEverMark) {
            for (m in 5 downTo 2) {
                val b = bucketForMark(m)
                val singleMatches = ClassmateRatingDeltaStore.matchesLatticeExact(m * workWeight, workWeight, afterScaled, roundingMode)
                if (singleMatches) {
                    val ovRes = evaluateOverallTables(
                        deltaS = m * workWeight,
                        deltaW = workWeight,
                        workOnlyDeltaS = m * workWeight,
                        isEdit = false,
                        subjectDelta = null,
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode
                    )
                    val ev = buildList {
                        add(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT)
                        addAll(ovRes.confirmedTables)
                    }.distinct()
                    val totalCost = 0.02 + lagPenalty + ovRes.costDelta
                    pureSingleCosts[m] = totalCost
                    cells[b] = OutcomeCell(
                        mark = m,
                        cost = totalCost,
                        kind = HypothesisKind.FIRST_MARK,
                        bestWPrev = 0,
                        evidenceTables = ev,
                        overallContradicted = ovRes.contradicted,
                        overallConfirmed = ovRes.confirmedTables.isNotEmpty(),
                        pureSingleCost = totalCost
                    )
                } else {
                    // First day with 2 marks: (m*w + m2*w2) / (w + w2) == avgAfter
                    val multiBase = if (hasUserExtraWork) COST_MULTI_MARK_USER_KNOWN_BASE else COST_MULTI_MARK_BASE
                    var bestMulti: OutcomeCell? = null
                    for (m2 in 5 downTo 2) {
                        for (w2 in 1..3) {
                            val dS = m * workWeight + m2 * w2
                            val dW = workWeight + w2
                            if (!ClassmateRatingDeltaStore.matchesLatticeExact(dS, dW, afterScaled, roundingMode)) continue
                            val ovRes = evaluateOverallTables(
                                deltaS = dS,
                                deltaW = dW,
                                workOnlyDeltaS = m * workWeight,
                                isEdit = false,
                                subjectDelta = null,
                                overallObs = overallObs,
                                isIsolatedChange = isIsolatedChange,
                                calibration = calibration,
                                userCalendar = userCalendar,
                                roundingMode = roundingMode
                            )
                            val w2Pen = if (w2 in userExtraSameDayWeights) 0.0 else (w2 - 1) * 0.35
                            val c = multiBase + w2Pen + lagPenalty + ovRes.costDelta
                            if (bestMulti == null || c < bestMulti.cost) {
                                bestMulti = OutcomeCell(
                                    mark = m,
                                    cost = c,
                                    kind = HypothesisKind.MULTI_MARK,
                                    bestWPrev = 0,
                                    extraSummary = "+$m2 (×$w2)",
                                    evidenceTables = (listOf(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT) + ovRes.confirmedTables).distinct(),
                                    overallContradicted = ovRes.contradicted,
                                    overallConfirmed = ovRes.confirmedTables.isNotEmpty()
                                )
                            }
                        }
                    }
                    if (bestMulti != null) cells[b] = bestMulti
                }
            }
            cells[BUCKET_NONE] = OutcomeCell(
                mark = null,
                cost = (if (hasUserExtraWork) COST_NONE_CHANGED_USER_EXTRA_WORK else COST_NONE_CHANGED_BASE) + lagPenalty,
                kind = HypothesisKind.NONE_OTHER_WORK
            )
            return cells to pureSingleCosts
        }

        // ---------- CASE B: Unchanged average (|delta| < DELTA_EPS) ----------
        if (!isChanged) {
            val anyIsolatedOverallChanged = isIsolatedChange && overallObs.values.any { it.changed }
            val neutralSignalStrong = anyIsolatedOverallChanged || tiedSwapDirection != 0

            for (m in 5 downTo 2) {
                val b = bucketForMark(m)
                if (ctx.avgBefore <= 0.0) continue

                // Check exact neutral lattice match (S_prev + m*w) / (W_prev + w) rounds to avgBefore
                var bestSubjCost = INF_COST_DOUBLE
                var bestW = modalW
                var bestProbeTight = false

                fun evalNeutralState(sPrev: Int, wPrev: Int, relPrior: Double) {
                    val sAfter = sPrev + m * workWeight
                    val wAfter = wPrev + workWeight
                    if (!ClassmateRatingDeltaStore.matchesLatticeExact(sAfter, wAfter, afterScaled, roundingMode)) return
                    val exactB = sPrev.toDouble() / wPrev.toDouble()
                    val exactA = sAfter.toDouble() / wAfter.toDouble()
                    if (tiedSwapDirection > 0 && exactA <= exactB + 1e-9) return
                    if (tiedSwapDirection < 0 && exactA >= exactB - 1e-9) return
                    var pen = relPrior + 12.0 * abs(exactA - ctx.avgAfter)
                    var tight = false
                    if (hasTightProbeB) {
                        if (probeBefore!!.contains(exactB)) tight = true else pen += 3.5
                    }
                    if (hasTightProbeA) {
                        if (probeAfter!!.contains(exactA)) tight = true else pen += 3.5
                    }
                    if (pen < bestSubjCost) {
                        bestSubjCost = pen
                        bestW = wPrev
                        bestProbeTight = tight
                    }
                }

                for (st in priorStates) {
                    evalNeutralState(st.sum, st.weight, (st.negLogPrior - minNegLog).coerceAtLeast(0.0))
                }
                if (bestSubjCost >= INF_COST_DOUBLE / 2) {
                    val outsidePen = if (priorHistoryUsed) 4.0 else 0.35
                    for ((w, s) in fallbackPairs) {
                        evalNeutralState(s, w, outsidePen + 0.04 * abs(w - modalW))
                    }
                }

                val distToInt = abs(ctx.avgBefore - m.toDouble())
                if (neutralSignalStrong && bestSubjCost < INF_COST_DOUBLE / 2) {
                    val ovRes = evaluateOverallTables(
                        deltaS = m * workWeight,
                        deltaW = workWeight,
                        workOnlyDeltaS = m * workWeight,
                        isEdit = false,
                        subjectDelta = 0.0,
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode
                    )
                    val subjMonthRes = evaluateSubjectMonth(
                        ctx = ctx,
                        deltaS = m * workWeight,
                        deltaW = workWeight,
                        roundingMode = roundingMode
                    )
                    val ev = buildList {
                        add(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT_NEUTRAL)
                        addAll(ovRes.confirmedTables)
                        if (subjMonthRes.second) add("Предмет (Мес)")
                        if (tiedSwapDirection != 0 || bestProbeTight) add(ClassmateRatingDeltaStore.EVIDENCE_RANK_ORDER)
                    }.distinct()
                    val swapBonus = if (tiedSwapDirection != 0) -0.90 else 0.0
                    val cost = 0.45 + bestSubjCost + ovRes.costDelta + subjMonthRes.first + swapBonus + lagPenalty
                    cells[b] = OutcomeCell(
                        mark = m,
                        cost = cost,
                        kind = HypothesisKind.NEUTRAL_CONFIRMED,
                        bestWPrev = bestW,
                        evidenceTables = ev,
                        overallContradicted = ovRes.contradicted,
                        overallConfirmed = ovRes.confirmedTables.isNotEmpty() || tiedSwapDirection != 0,
                        rankProbeTightened = bestProbeTight || tiedSwapDirection != 0
                    )
                } else if (hasHistogram && distToInt <= 0.15 && (bestSubjCost < INF_COST_DOUBLE / 2 || distToInt <= 0.06)) {
                    // Pure flat day with histogram slot available: only plausible when avgBefore is close to m
                    val ovRes = if (overallObs.isNotEmpty() && isIsolatedChange) {
                        evaluateOverallTables(
                            deltaS = m * workWeight,
                            deltaW = workWeight,
                            workOnlyDeltaS = m * workWeight,
                            isEdit = false,
                            subjectDelta = 0.0,
                            overallObs = overallObs,
                            isIsolatedChange = true,
                            calibration = calibration,
                            userCalendar = userCalendar,
                            roundingMode = roundingMode
                        )
                    } else {
                        OverallCheckResult(0.0, emptyList(), false)
                    }
                    val cost = COST_NEUTRAL_FLAT_BASE + 8.5 * distToInt +
                        (if (ovRes.contradicted) 2.5 else ovRes.costDelta.coerceAtLeast(0.0) * 0.4)
                    cells[b] = OutcomeCell(
                        mark = m,
                        cost = cost,
                        kind = HypothesisKind.NEUTRAL_FLAT,
                        bestWPrev = bestW,
                        evidenceTables = listOf(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT_NEUTRAL),
                        overallContradicted = ovRes.contradicted
                    )
                }
            }

            cells[BUCKET_NONE] = OutcomeCell(
                mark = null,
                cost = if (neutralSignalStrong) COST_NONE_UNCHANGED_OVERALL_MOVED else COST_NONE_UNCHANGED_FLAT,
                kind = HypothesisKind.NONE_ABSENT
            )
            return cells to pureSingleCosts
        }

        // ---------- CASE C: Changed average (avgBefore > 0 && |delta| >= DELTA_EPS) ----------
        val multiBase = if (hasUserExtraWork) COST_MULTI_MARK_USER_KNOWN_BASE else COST_MULTI_MARK_BASE

        for (m in 5 downTo 2) {
            val b = bucketForMark(m)
            var bestCell: OutcomeCell? = null

            // --- Hypothesis H1: Single-Mark Pure Explanation (m * w) ---
            val directionOk = (ctx.delta > 0.0 && m > ctx.avgBefore + 1e-6) ||
                (ctx.delta < 0.0 && m < ctx.avgBefore - 1e-6)

            if (directionOk) {
                var bestSingleSubjCost = INF_COST_DOUBLE
                var bestSingleW = modalW
                var bestSingleProbeTight = false
                var matchedInPrior = false

                fun evalSingleState(sPrev: Int, wPrev: Int, relPrior: Double) {
                    val sAfter = sPrev + m * workWeight
                    val wAfter = wPrev + workWeight
                    if (!ClassmateRatingDeltaStore.matchesLatticeExact(sAfter, wAfter, afterScaled, roundingMode)) return
                    val exactB = sPrev.toDouble() / wPrev.toDouble()
                    val exactA = sAfter.toDouble() / wAfter.toDouble()
                    var pen = relPrior + 12.0 * abs(exactA - ctx.avgAfter)
                    var tight = false
                    if (hasTightProbeB) {
                        if (probeBefore!!.contains(exactB)) tight = true else pen += 3.80
                    }
                    if (hasTightProbeA) {
                        if (probeAfter!!.contains(exactA)) tight = true else pen += 3.80
                    }
                    if (pen < bestSingleSubjCost) {
                        bestSingleSubjCost = pen
                        bestSingleW = wPrev
                        bestSingleProbeTight = tight
                    }
                }

                for (st in priorStates) {
                    val before = bestSingleSubjCost
                    evalSingleState(st.sum, st.weight, (st.negLogPrior - minNegLog).coerceAtLeast(0.0))
                    if (bestSingleSubjCost < before) matchedInPrior = true
                }

                if (!matchedInPrior) {
                    val outsidePenalty = when {
                        priorPinnedW != null -> COST_PINNED_HISTORY_CONTRADICTION_PENALTY
                        priorHistoryUsed -> COST_HISTORY_CONTRADICTION_PENALTY
                        else -> 0.08
                    }
                    for ((w, s) in fallbackPairs) {
                        val relDist = 0.045 * abs(w - modalW).toDouble()
                        evalSingleState(s, w, outsidePenalty + relDist)
                    }
                }

                // Wide continuous fallback if W_prev > 60 (e.g. end of school year with many marks)
                if (bestSingleSubjCost >= INF_COST_DOUBLE / 2) {
                    val approxW = ((m - ctx.avgAfter) * workWeight / ctx.delta)
                    if (approxW.isFinite() && approxW in 1.0..180.0) {
                        val wCenter = approxW.roundToInt().coerceIn(1, 180)
                        for (w in (wCenter - 3).coerceAtLeast(1)..(wCenter + 3).coerceAtMost(180)) {
                            val sEst = round(ctx.avgBefore * w).toInt().coerceIn(2 * w, 5 * w)
                            if (ClassmateRatingDeltaStore.matchesLatticeExact(sEst, w, ClassmateRatingDeltaStore.scaled100(ctx.avgBefore, roundingMode), roundingMode) &&
                                ClassmateRatingDeltaStore.matchesLatticeExact(sEst + m * workWeight, w + workWeight, afterScaled, roundingMode)
                            ) {
                                val pen = (if (priorHistoryUsed) COST_HISTORY_CONTRADICTION_PENALTY else 1.40) +
                                    0.03 * abs(w - modalW)
                                if (pen < bestSingleSubjCost) {
                                    bestSingleSubjCost = pen
                                    bestSingleW = w
                                }
                            }
                        }
                    }
                }

                if (bestSingleSubjCost < INF_COST_DOUBLE / 2) {
                    val ovRes = evaluateOverallTables(
                        deltaS = m * workWeight,
                        deltaW = workWeight,
                        workOnlyDeltaS = m * workWeight,
                        isEdit = false,
                        subjectDelta = ctx.delta,
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode
                    )
                    val subjMonthRes = evaluateSubjectMonth(
                        ctx = ctx,
                        deltaS = m * workWeight,
                        deltaW = workWeight,
                        roundingMode = roundingMode
                    )
                    val totalSingleCost = bestSingleSubjCost + ovRes.costDelta + subjMonthRes.first + lagPenalty
                    pureSingleCosts[m] = totalSingleCost
                    val ev = buildList {
                        add(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT)
                        if (subjMonthRes.second) add("Предмет (Мес)")
                        addAll(ovRes.confirmedTables)
                        if (bestSingleProbeTight) add(ClassmateRatingDeltaStore.EVIDENCE_RANK_ORDER)
                    }.distinct()
                    bestCell = OutcomeCell(
                        mark = m,
                        cost = totalSingleCost,
                        kind = HypothesisKind.SINGLE,
                        bestWPrev = bestSingleW,
                        evidenceTables = ev,
                        overallContradicted = ovRes.contradicted,
                        overallConfirmed = ovRes.confirmedTables.isNotEmpty() || subjMonthRes.second,
                        rankProbeTightened = bestSingleProbeTight,
                        pureSingleCost = totalSingleCost
                    )
                }
            }

            // --- Hypothesis H2a: Composite Same-Day Extra Mark (m * w + m2 * w2) ---
            val candidatePriorStates: List<Triple<Int, Int, Double>> = if (priorStates.isNotEmpty()) {
                priorStates.take(24).map { Triple(it.sum, it.weight, (it.negLogPrior - minNegLog).coerceAtLeast(0.0)) }
            } else {
                fallbackPairs.map { (w, s) -> Triple(s, w, 0.04 * abs(w - modalW)) }
            }

            for (m2 in 5 downTo 2) {
                for (w2 in 1..3) {
                    val dS = m * workWeight + m2 * w2
                    val dW = workWeight + w2
                    val combAvg = dS.toDouble() / dW.toDouble()
                    if (ctx.delta > 0.0 && combAvg <= ctx.avgBefore + 1e-6) continue
                    if (ctx.delta < 0.0 && combAvg >= ctx.avgBefore - 1e-6) continue

                    var bestSubj = INF_COST_DOUBLE
                    var bestW = modalW
                    for ((sPrev, wPrev, relPrior) in candidatePriorStates) {
                        val sAfter = sPrev + dS
                        val wAfter = wPrev + dW
                        if (!ClassmateRatingDeltaStore.matchesLatticeExact(sAfter, wAfter, afterScaled, roundingMode)) continue
                        val exactA = sAfter.toDouble() / wAfter.toDouble()
                        var pen = relPrior + 12.0 * abs(exactA - ctx.avgAfter)
                        if (hasTightProbeB && !probeBefore!!.contains(sPrev.toDouble() / wPrev.toDouble())) pen += 3.5
                        if (hasTightProbeA && !probeAfter!!.contains(exactA)) pen += 3.5
                        if (pen < bestSubj) {
                            bestSubj = pen
                            bestW = wPrev
                        }
                    }
                    if (bestSubj >= INF_COST_DOUBLE / 2) continue

                    val ovRes = evaluateOverallTables(
                        deltaS = dS,
                        deltaW = dW,
                        workOnlyDeltaS = m * workWeight,
                        isEdit = false,
                        subjectDelta = ctx.delta,
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode
                    )
                    val subjMonthRes = evaluateSubjectMonth(
                        ctx = ctx,
                        deltaS = dS,
                        deltaW = dW,
                        roundingMode = roundingMode
                    )
                    val w2Pen = if (w2 in userExtraSameDayWeights) 0.0 else (w2 - 1) * 0.35
                    val totalCost = multiBase + w2Pen + bestSubj + ovRes.costDelta + subjMonthRes.first + lagPenalty
                    if (bestCell == null || totalCost < bestCell.cost) {
                        val ev = buildList {
                            add(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT)
                            if (subjMonthRes.second) add("Предмет (Мес)")
                            addAll(ovRes.confirmedTables)
                            if (hasUserExtraWork) add(ClassmateRatingDeltaStore.EVIDENCE_USER_JOURNAL)
                        }.distinct()
                        bestCell = OutcomeCell(
                            mark = m,
                            cost = totalCost,
                            kind = HypothesisKind.MULTI_MARK,
                            bestWPrev = bestW,
                            extraSummary = "+$m2 (×$w2)",
                            evidenceTables = ev,
                            overallContradicted = ovRes.contradicted,
                            overallConfirmed = ovRes.confirmedTables.isNotEmpty() || subjMonthRes.second,
                            pureSingleCost = pureSingleCosts[m] ?: INF_COST_DOUBLE
                        )
                    }
                }
            }

            // --- Hypothesis H2b: Work Mark + Same-Day Edit / Dot Correction (m * w + deltaEdit, dW = w) ---
            for (deltaEdit in -6..6) {
                if (deltaEdit == 0) continue
                val dS = m * workWeight + deltaEdit
                val dW = workWeight
                var bestSubj = INF_COST_DOUBLE
                var bestW = modalW
                for ((sPrev, wPrev, relPrior) in candidatePriorStates) {
                    val sAfter = sPrev + dS
                    val wAfter = wPrev + dW
                    if (!ClassmateRatingDeltaStore.matchesLatticeExact(sAfter, wAfter, afterScaled, roundingMode)) continue
                    val exactA = sAfter.toDouble() / wAfter.toDouble()
                    val pen = relPrior + 12.0 * abs(exactA - ctx.avgAfter)
                    if (pen < bestSubj) {
                        bestSubj = pen
                        bestW = wPrev
                    }
                }
                if (bestSubj >= INF_COST_DOUBLE / 2) continue

                val ovRes = evaluateOverallTables(
                    deltaS = dS,
                    deltaW = dW,
                    workOnlyDeltaS = m * workWeight,
                    isEdit = true,
                    subjectDelta = ctx.delta,
                    overallObs = overallObs,
                    isIsolatedChange = isIsolatedChange,
                    calibration = calibration,
                    userCalendar = userCalendar,
                    roundingMode = roundingMode
                )
                val totalCost = COST_EDIT_BASE + 0.25 * abs(deltaEdit) + bestSubj + ovRes.costDelta + lagPenalty
                if (bestCell == null || totalCost < bestCell.cost) {
                    val ev = buildList {
                        add(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT)
                        addAll(ovRes.confirmedTables)
                    }.distinct()
                    bestCell = OutcomeCell(
                        mark = m,
                        cost = totalCost,
                        kind = HypothesisKind.EDIT_OR_EXTRA,
                        bestWPrev = bestW,
                        extraSummary = "правка",
                        evidenceTables = ev,
                        overallContradicted = ovRes.contradicted,
                        overallConfirmed = ovRes.confirmedTables.isNotEmpty(),
                        pureSingleCost = pureSingleCosts[m] ?: INF_COST_DOUBLE
                    )
                }
            }

            // --- Hypothesis H2c: Work Mark + Deletion of Expired Dot / Old Mark (m*w - mDel*wDel) ---
            for (mDel in 2..3) {
                for (wDel in 1..2) {
                    val dS = m * workWeight - mDel * wDel
                    val dW = workWeight - wDel
                    var bestSubj = INF_COST_DOUBLE
                    var bestW = modalW
                    for ((sPrev, wPrev, relPrior) in candidatePriorStates) {
                        val wAfter = wPrev + dW
                        if (wAfter <= 0) continue
                        val sAfter = sPrev + dS
                        if (!ClassmateRatingDeltaStore.matchesLatticeExact(sAfter, wAfter, afterScaled, roundingMode)) continue
                        val exactA = sAfter.toDouble() / wAfter.toDouble()
                        val pen = relPrior + 12.0 * abs(exactA - ctx.avgAfter)
                        if (pen < bestSubj) {
                            bestSubj = pen
                            bestW = wPrev
                        }
                    }
                    if (bestSubj >= INF_COST_DOUBLE / 2) continue
                    val ovRes = evaluateOverallTables(
                        deltaS = dS,
                        deltaW = dW,
                        workOnlyDeltaS = m * workWeight,
                        isEdit = true,
                        subjectDelta = ctx.delta,
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode
                    )
                    val totalCost = COST_DELETE_ADD_BASE + bestSubj + ovRes.costDelta + lagPenalty
                    if (bestCell == null || totalCost < bestCell.cost) {
                        bestCell = OutcomeCell(
                            mark = m,
                            cost = totalCost,
                            kind = HypothesisKind.EDIT_OR_EXTRA,
                            bestWPrev = bestW,
                            extraSummary = "закрыта точка",
                            evidenceTables = (listOf(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT) + ovRes.confirmedTables).distinct(),
                            overallContradicted = ovRes.contradicted,
                            overallConfirmed = ovRes.confirmedTables.isNotEmpty(),
                            pureSingleCost = pureSingleCosts[m] ?: INF_COST_DOUBLE
                        )
                    }
                }
            }

            // --- Hypothesis H2d: High-cost unmodeled fallback (3+ marks on same day) ---
            if (bestCell == null) {
                val expectedMark = if (ctx.delta > 0.0) {
                    ceil(ctx.avgAfter).toInt().coerceIn(2, 5)
                } else {
                    floor(ctx.avgAfter).toInt().coerceIn(2, 5)
                }
                val fallbackCost = COST_FALLBACK_BASE + 0.45 * abs(m - expectedMark) + lagPenalty
                bestCell = OutcomeCell(
                    mark = m,
                    cost = fallbackCost,
                    kind = HypothesisKind.FALLBACK,
                    bestWPrev = modalW,
                    evidenceTables = listOf(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT),
                    pureSingleCost = INF_COST_DOUBLE
                )
            }

            cells[b] = bestCell
        }

        // --- Outcome NONE for a changed student (they got a mark on a DIFFERENT work in same subject) ---
        var noneCost = if (hasUserExtraWork) COST_NONE_CHANGED_USER_EXTRA_WORK else COST_NONE_CHANGED_BASE
        if (!hasUserExtraWork && overallObs[RatingDeltaPeriod.MONTH]?.changed == true && isIsolatedChange) {
            // Check if a single mark of a DIFFERENT weight w' != workWeight matches BOTH Subject YEAR and Overall MONTH!
            var altWeightConfirmed = false
            outer@ for (wAlt in 1..3) {
                if (wAlt == workWeight) continue
                for (mAlt in 5 downTo 2) {
                    if (ctx.delta > 0.0 && mAlt <= ctx.avgBefore) continue
                    if (ctx.delta < 0.0 && mAlt >= ctx.avgBefore) continue
                    val matchesSubj = priorStates.any { st ->
                        ClassmateRatingDeltaStore.matchesLatticeExact(
                            st.sum + mAlt * wAlt, st.weight + wAlt, afterScaled, roundingMode
                        )
                    } || fallbackPairs.any { (w, s) ->
                        ClassmateRatingDeltaStore.matchesLatticeExact(
                            s + mAlt * wAlt, w + wAlt, afterScaled, roundingMode
                        )
                    }
                    if (!matchesSubj) continue
                    val ovCheck = evaluateOverallTables(
                        deltaS = mAlt * wAlt,
                        deltaW = wAlt,
                        workOnlyDeltaS = mAlt * wAlt,
                        isEdit = false,
                        subjectDelta = ctx.delta,
                        overallObs = overallObs,
                        isIsolatedChange = true,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode
                    )
                    if (ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in ovCheck.confirmedTables && !ovCheck.contradicted) {
                        altWeightConfirmed = true
                        break@outer
                    }
                }
            }
            if (altWeightConfirmed) {
                noneCost = COST_NONE_CHANGED_OTHER_WEIGHT_CONFIRMED
            }
        }
        cells[BUCKET_NONE] = OutcomeCell(
            mark = null,
            cost = noneCost + lagPenalty,
            kind = HypothesisKind.NONE_OTHER_WORK
        )

        return cells to pureSingleCosts
    }

    // ==================== Overall (MONTH / SEMESTER / YEAR) & Subject MONTH Cross-Check ====================

    private fun evaluateOverallTables(
        deltaS: Int,
        deltaW: Int,
        workOnlyDeltaS: Int,
        isEdit: Boolean,
        subjectDelta: Double?,
        overallObs: Map<RatingDeltaPeriod, OverallPairObs>,
        isIsolatedChange: Boolean,
        calibration: OverallFormulaCalibration,
        userCalendar: UserWorkWeightCalendar,
        roundingMode: AverageRoundingMode
    ): OverallCheckResult {
        if (overallObs.isEmpty()) return OverallCheckResult(0.0, emptyList(), false)

        var totalCostDelta = 0.0
        val confirmed = ArrayList<String>(3)
        var anyContradicted = false

        for (period in listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.YEAR)) {
            val obs = overallObs[period] ?: continue
            // For edits (e.g. fixing an old >30d dot/mark while adding today's work), Overall MONTH
            // might only see the new work (workOnlyDeltaS, deltaW) if the edited mark is outside the 30d window!
            val primaryEval = evaluateSingleOverallTable(
                deltaS = deltaS,
                deltaW = deltaW,
                obs = obs,
                subjectDelta = subjectDelta,
                isIsolatedChange = isIsolatedChange,
                calibration = calibration,
                userCalendar = userCalendar,
                roundingMode = roundingMode
            )
            val chosen = if (isEdit && period == RatingDeltaPeriod.MONTH && workOnlyDeltaS != deltaS && deltaW > 0) {
                val oldEditEval = evaluateSingleOverallTable(
                    deltaS = workOnlyDeltaS,
                    deltaW = deltaW,
                    obs = obs,
                    subjectDelta = subjectDelta,
                    isIsolatedChange = isIsolatedChange,
                    calibration = calibration,
                    userCalendar = userCalendar,
                    roundingMode = roundingMode
                )
                if (oldEditEval.costDelta + 0.15 < primaryEval.costDelta) {
                    oldEditEval.copy(costDelta = oldEditEval.costDelta + 0.15)
                } else {
                    primaryEval
                }
            } else {
                primaryEval
            }

            totalCostDelta += chosen.costDelta
            if (chosen.confirmedTables.isNotEmpty()) confirmed.addAll(chosen.confirmedTables)
            if (chosen.contradicted) anyContradicted = true
        }

        return OverallCheckResult(
            costDelta = totalCostDelta,
            confirmedTables = confirmed.distinct(),
            contradicted = anyContradicted
        )
    }

    private fun evaluateSingleOverallTable(
        deltaS: Int,
        deltaW: Int,
        obs: OverallPairObs,
        subjectDelta: Double?,
        isIsolatedChange: Boolean,
        calibration: OverallFormulaCalibration,
        userCalendar: UserWorkWeightCalendar,
        roundingMode: AverageRoundingMode
    ): OverallCheckResult {
        val imp = when (obs.period) {
            RatingDeltaPeriod.MONTH -> 2.20
            RatingDeltaPeriod.SEMESTER -> 1.40
            RatingDeltaPeriod.YEAR -> 0.85
        }
        val evName = when (obs.period) {
            RatingDeltaPeriod.MONTH -> ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH
            RatingDeltaPeriod.SEMESTER -> ClassmateRatingDeltaStore.EVIDENCE_OVERALL_SEMESTER
            RatingDeltaPeriod.YEAR -> ClassmateRatingDeltaStore.EVIDENCE_OVERALL_YEAR
        }

        // Direction contradiction check when change is isolated to target subject
        if (isIsolatedChange && obs.changed) {
            val netPull = deltaS.toDouble() - obs.beforeAvg * deltaW.toDouble()
            val scale = deltaW.coerceAtLeast(1).toDouble()
            if (obs.delta > 0.0 && netPull < -0.15 * scale) {
                return OverallCheckResult(costDelta = 4.60 * imp, confirmedTables = emptyList(), contradicted = true)
            }
            if (obs.delta < 0.0 && netPull > 0.15 * scale) {
                return OverallCheckResult(costDelta = 4.60 * imp, confirmedTables = emptyList(), contradicted = true)
            }
        }

        val periodFormula = calibration.formulaByPeriod[obs.period] ?: calibration.formula
        val activeSubjs = calibration.activeSubjectsCount.takeIf { it > 0 } ?: 12

        // AVG_OF_SUBJECT_AVGS / AVG_OF_ROUNDED_SUBJECT_AVGS formula check (non-MONTH)
        if (isIsolatedChange &&
            obs.period != RatingDeltaPeriod.MONTH &&
            subjectDelta != null &&
            (periodFormula == OverallAggregationFormula.AVG_OF_SUBJECT_AVGS ||
                periodFormula == OverallAggregationFormula.AVG_OF_ROUNDED_SUBJECT_AVGS)
        ) {
            val expectedDelta = subjectDelta / activeSubjs.toDouble()
            val diff = abs(obs.delta - expectedDelta)
            return when {
                diff <= 0.025 -> OverallCheckResult(
                    costDelta = if (obs.changed) -0.75 * imp else 0.0,
                    confirmedTables = if (obs.changed) listOf(evName) else emptyList(),
                    contradicted = false
                )
                obs.changed && subjectDelta * obs.delta < 0.0 -> OverallCheckResult(
                    costDelta = 4.20 * imp,
                    confirmedTables = emptyList(),
                    contradicted = true
                )
                else -> OverallCheckResult(
                    costDelta = diff * 18.0,
                    confirmedTables = emptyList(),
                    contradicted = false
                )
            }
        }

        // Exact rational lattice check for WEIGHTED_ALL_MARKS:
        // round2((S_ov + deltaS) / (W_ov + deltaW), roundingMode) == obs.afterAvg
        val calWeight = userCalendar.overallWeightSum(obs.period)
        val centerN = calWeight.takeIf { it > 0 } ?: when (obs.period) {
            RatingDeltaPeriod.MONTH -> 10
            RatingDeltaPeriod.SEMESTER -> 28
            RatingDeltaPeriod.YEAR -> 65
        }
        val (minN, maxN) = when (obs.period) {
            RatingDeltaPeriod.MONTH -> 1 to maxOf((centerN * 2.5).toInt(), 45).coerceAtMost(70)
            RatingDeltaPeriod.SEMESTER -> 3 to maxOf((centerN * 2.1).toInt(), 75).coerceAtMost(140)
            RatingDeltaPeriod.YEAR -> 6 to maxOf((centerN * 2.1).toInt(), 140).coerceAtMost(260)
        }

        val beforeScaled = ClassmateRatingDeltaStore.scaled100(obs.beforeAvg, roundingMode)
        val afterScaled = ClassmateRatingDeltaStore.scaled100(obs.afterAvg, roundingMode)

        var bestMetric = Double.POSITIVE_INFINITY
        var matchedExact = false
        var minResid = Double.POSITIVE_INFINITY

        for (w in minN..maxN) {
            val wAfter = w + deltaW
            if (wAfter <= 0) continue
            val sMin = maxOf(2 * w, floor((obs.beforeAvg - 0.006) * w).toInt())
            val sMax = minOf(5 * w, ceil((obs.beforeAvg + 0.006) * w).toInt())
            var anyLatticeBefore = false
            for (s in sMin..sMax) {
                if (!ClassmateRatingDeltaStore.matchesLatticeExact(s, w, beforeScaled, roundingMode)) continue
                anyLatticeBefore = true
                val sAfter = s + deltaS
                val rawAfter = sAfter.toDouble() / wAfter.toDouble()
                val resid = abs(rawAfter - obs.afterAvg)
                if (resid < minResid) minResid = resid
                if (ClassmateRatingDeltaStore.matchesLatticeExact(sAfter, wAfter, afterScaled, roundingMode)) {
                    val relDist = abs(w - centerN).toDouble() / centerN.toDouble().coerceAtLeast(4.0)
                    if (relDist < bestMetric) {
                        bestMetric = relDist
                        matchedExact = true
                    }
                }
            }
            if (!anyLatticeBefore) {
                val rawAfter = (obs.beforeAvg * w + deltaS) / wAfter.toDouble()
                val resid = abs(rawAfter - obs.afterAvg)
                if (resid < minResid) minResid = resid
            }
        }

        if (matchedExact) {
            if (!isIsolatedChange) {
                val bonus = if (obs.changed && bestMetric <= 0.9) -0.25 * imp else 0.0
                return OverallCheckResult(
                    costDelta = bonus,
                    confirmedTables = if (obs.changed && bestMetric <= 0.9) listOf(evName) else emptyList(),
                    contradicted = false
                )
            }
            return if (obs.changed) {
                val bonus = -1.25 * imp + bestMetric.coerceAtMost(1.6) * 0.45 * imp
                OverallCheckResult(
                    costDelta = bonus,
                    confirmedTables = if (bestMetric <= 1.35) listOf(evName) else emptyList(),
                    contradicted = false
                )
            } else {
                OverallCheckResult(
                    costDelta = bestMetric.coerceAtMost(1.5) * 0.18 * imp,
                    confirmedTables = emptyList(),
                    contradicted = false
                )
            }
        }

        if (!isIsolatedChange) {
            // Another subject also changed on this day — never penalize for Overall mismatch
            return OverallCheckResult(costDelta = 0.0, confirmedTables = emptyList(), contradicted = false)
        }

        return if (minResid <= 0.015) {
            OverallCheckResult(
                costDelta = 1.20 * imp + minResid * 35.0,
                confirmedTables = emptyList(),
                contradicted = false
            )
        } else {
            OverallCheckResult(
                costDelta = 4.55 * imp + minResid.coerceAtMost(0.25) * 40.0,
                confirmedTables = emptyList(),
                contradicted = true
            )
        }
    }

    private fun evaluateSubjectMonth(
        ctx: StudentWorkContext,
        deltaS: Int,
        deltaW: Int,
        roundingMode: AverageRoundingMode
    ): Pair<Double, Boolean> {
        if (ctx.avgBefore30 < 1.95 || ctx.avgAfter30 < 1.95 || deltaW <= 0) return 0.0 to false
        val d30 = round2(ctx.avgAfter30 - ctx.avgBefore30, roundingMode)
        if (abs(d30) < DELTA_EPS) return 0.0 to false

        val beforeScaled = ClassmateRatingDeltaStore.scaled100(ctx.avgBefore30, roundingMode)
        val afterScaled = ClassmateRatingDeltaStore.scaled100(ctx.avgAfter30, roundingMode)

        for (w in 1..30) {
            val sMin = maxOf(2 * w, floor((ctx.avgBefore30 - 0.006) * w).toInt())
            val sMax = minOf(5 * w, ceil((ctx.avgBefore30 + 0.006) * w).toInt())
            for (s in sMin..sMax) {
                if (!ClassmateRatingDeltaStore.matchesLatticeExact(s, w, beforeScaled, roundingMode)) continue
                if (ClassmateRatingDeltaStore.matchesLatticeExact(s + deltaS, w + deltaW, afterScaled, roundingMode)) {
                    return -1.60 to true
                }
            }
        }

        val netPull = deltaS.toDouble() - ctx.avgBefore30 * deltaW.toDouble()
        val contradictsDir = (d30 > 0.0 && netPull < -0.15 * deltaW) || (d30 < 0.0 && netPull > 0.15 * deltaW)
        return if (contradictsDir) 2.20 to false else 0.0 to false
    }

    // ==================== Stage 3: Exact Global Min-Cost Max-Flow Solver (SPFA) ====================

    private class FlowEdge(
        val to: Int,
        val rev: Int,
        var cap: Int,
        val cost: Long
    )

    private data class AssignmentSolution(
        val feasible: Boolean,
        val totalCost: Long,
        val assignedBucket: IntArray
    )

    private fun solveMinCostAssignment(
        studentCount: Int,
        bucketCapacities: IntArray,
        costs: Array<LongArray>,
        forbiddenStudent: Int = -1,
        forbiddenBucket: Int = -1
    ): AssignmentSolution {
        if (studentCount == 0) {
            return AssignmentSolution(true, 0L, IntArray(0))
        }
        val src = 0
        val bucketOffset = 1 + studentCount
        val snk = bucketOffset + BUCKET_COUNT
        val nodeCount = snk + 1

        val graph = Array(nodeCount) { ArrayList<FlowEdge>(6) }
        fun addEdge(u: Int, v: Int, cap: Int, cost: Long): FlowEdge {
            val fwd = FlowEdge(to = v, rev = graph[v].size, cap = cap, cost = cost)
            val bwd = FlowEdge(to = u, rev = graph[u].size, cap = 0, cost = -cost)
            graph[u].add(fwd)
            graph[v].add(bwd)
            return fwd
        }

        // Source -> Students
        for (i in 0 until studentCount) {
            addEdge(src, 1 + i, 1, 0L)
        }

        // Students -> Buckets (keep direct reference to read flow after solving)
        val studentEdges = Array(studentCount) { arrayOfNulls<FlowEdge>(BUCKET_COUNT) }
        for (i in 0 until studentCount) {
            val u = 1 + i
            for (b in 0 until BUCKET_COUNT) {
                if (i == forbiddenStudent && b == forbiddenBucket) continue
                if (bucketCapacities[b] <= 0) continue
                val c = costs[i][b]
                if (c >= INF_COST_LONG / 2) continue
                studentEdges[i][b] = addEdge(u, bucketOffset + b, 1, c)
            }
        }

        // Buckets -> Sink (HARD capacity constraints!)
        for (b in 0 until BUCKET_COUNT) {
            if (bucketCapacities[b] > 0) {
                addEdge(bucketOffset + b, snk, bucketCapacities[b], 0L)
            }
        }

        // Successive Shortest Augmenting Path via SPFA (circular queue, zero allocation per push)
        val dist = LongArray(nodeCount)
        val parentNode = IntArray(nodeCount)
        val parentEdge = IntArray(nodeCount)
        val inQueue = BooleanArray(nodeCount)
        val queue = IntArray(nodeCount * 4 + 16)
        val qMask = queue.size

        var totalFlow = 0
        var totalCost = 0L

        while (totalFlow < studentCount) {
            dist.fill(INF_COST_LONG)
            parentNode.fill(-1)
            parentEdge.fill(-1)
            inQueue.fill(false)

            var qHead = 0
            var qTail = 0
            dist[src] = 0L
            queue[qTail] = src
            qTail = (qTail + 1) % qMask
            inQueue[src] = true

            while (qHead != qTail) {
                val u = queue[qHead]
                qHead = (qHead + 1) % qMask
                inQueue[u] = false
                val du = dist[u]
                val edges = graph[u]
                for (ei in 0 until edges.size) {
                    val e = edges[ei]
                    if (e.cap <= 0) continue
                    val nd = du + e.cost
                    if (nd < dist[e.to]) {
                        dist[e.to] = nd
                        parentNode[e.to] = u
                        parentEdge[e.to] = ei
                        if (!inQueue[e.to]) {
                            queue[qTail] = e.to
                            qTail = (qTail + 1) % qMask
                            inQueue[e.to] = true
                        }
                    }
                }
            }

            if (dist[snk] >= INF_COST_LONG / 2) break

            // Augment 1 unit along shortest path
            var cur = snk
            while (cur != src) {
                val prev = parentNode[cur]
                val ei = parentEdge[cur]
                val fwd = graph[prev][ei]
                fwd.cap -= 1
                graph[cur][fwd.rev].cap += 1
                cur = prev
            }
            totalFlow += 1
            totalCost += dist[snk]
        }

        val assigned = IntArray(studentCount) { BUCKET_NONE }
        for (i in 0 until studentCount) {
            for (b in 0 until BUCKET_COUNT) {
                val e = studentEdges[i][b]
                if (e != null && e.cap == 0) {
                    assigned[i] = b
                    break
                }
            }
        }

        return AssignmentSolution(
            feasible = totalFlow == studentCount,
            totalCost = totalCost,
            assignedBucket = assigned
        )
    }

    private fun toScaledCost(cost: Double): Long {
        if (!cost.isFinite() || cost >= INF_COST_DOUBLE / 2) return INF_COST_LONG
        return round(cost * COST_SCALE).toLong()
    }

    // ==================== Confidence Classification & Russian Notes ====================

    private fun classifyConfidence(
        assignedMark: Int?,
        cell: OutcomeCell,
        isChanged: Boolean,
        margin: Double,
        isSingleUniqueByMathOrTables: Boolean
    ): InferenceConfidence {
        if (assignedMark == null) return InferenceConfidence.UNKNOWN

        if (!isChanged) {
            if (cell.kind == HypothesisKind.NEUTRAL_CONFIRMED && !cell.overallContradicted) {
                return if (margin >= HIGH_MARGIN_THRESHOLD) InferenceConfidence.HIGH else InferenceConfidence.LIKELY
            }
            return InferenceConfidence.UNCHANGED_APPROX
        }

        if (cell.kind == HypothesisKind.FALLBACK || cell.overallContradicted) {
            return InferenceConfidence.LIKELY
        }

        if (cell.kind == HypothesisKind.MULTI_MARK || cell.kind == HypothesisKind.EDIT_OR_EXTRA) {
            return if (margin >= 2.0 && cell.overallConfirmed) InferenceConfidence.HIGH else InferenceConfidence.LIKELY
        }

        // SINGLE or FIRST_MARK without Overall contradiction
        return when {
            margin >= EXACT_MARGIN_THRESHOLD && isSingleUniqueByMathOrTables -> InferenceConfidence.EXACT
            margin >= HIGH_MARGIN_THRESHOLD -> InferenceConfidence.HIGH
            else -> InferenceConfidence.LIKELY
        }
    }

    private fun buildStudentNote(
        ctx: StudentWorkContext,
        assignedMark: Int?,
        cell: OutcomeCell,
        confidence: InferenceConfidence,
        altMark: Int?,
        margin: Double,
        hasHistogram: Boolean,
        prior: StudentPriorStateDistribution?,
        evidence: List<String>
    ): String {
        val lagSuffix = if (ctx.lagDays > 0 && ctx.transitionDateAfter.isNotBlank()) {
            " · выставлено ${ctx.transitionDateAfter}"
        } else {
            ""
        }

        if (assignedMark == null) {
            return when (cell.kind) {
                HypothesisKind.NONE_OTHER_WORK -> "Другая работа или правка за день$lagSuffix"
                else -> "Без изменений / не сдавал"
            }
        }

        val evCompact = buildCompactEvidenceLabel(evidence)

        val baseNote = when (cell.kind) {
            HypothesisKind.FIRST_MARK -> "Первая оценка по предмету"
            HypothesisKind.MULTI_MARK -> {
                val extra = cell.extraSummary?.let { " ($it)" } ?: ""
                "Несколько оценок за день$extra"
            }
            HypothesisKind.EDIT_OR_EXTRA -> {
                val extra = cell.extraSummary ?: "правка"
                "Несколько оценок за день ($extra)"
            }
            HypothesisKind.NEUTRAL_CONFIRMED -> {
                if (evCompact.isNotBlank()) "Нейтральная $assignedMark ($evCompact)"
                else "Нейтральная оценка $assignedMark"
            }
            HypothesisKind.NEUTRAL_FLAT -> "Средний не сдвинулся (≈$assignedMark)"
            HypothesisKind.FALLBACK -> "Несколько оценок за день — приближённо"
            HypothesisKind.SINGLE -> when (confidence) {
                InferenceConfidence.EXACT -> {
                    when {
                        evCompact.isNotBlank() -> evCompact
                        prior?.exactPinnedWeight != null -> "Точно по истории (до работы ${prior.exactPinnedWeight} вес.)"
                        else -> "Единственное решение (до работы ≈${cell.bestWPrev} вес.)"
                    }
                }
                InferenceConfidence.HIGH -> {
                    when {
                        evCompact.isNotBlank() -> evCompact
                        hasHistogram -> "Подтверждено гистограммой класса"
                        else -> "Наиболее вероятная по сдвигу среднего"
                    }
                }
                InferenceConfidence.LIKELY -> {
                    if (altMark != null && altMark != assignedMark && margin < HIGH_MARGIN_THRESHOLD) {
                        val pair = listOf(assignedMark, altMark).sorted()
                        "Возможна ${pair[0]}/${pair[1]}" + if (evCompact.isNotBlank()) " · $evCompact" else ""
                    } else if (altMark == null && margin < HIGH_MARGIN_THRESHOLD) {
                        "Конкуренция по гистограмме / несколько оценок за день"
                    } else if (evCompact.isNotBlank()) {
                        evCompact
                    } else {
                        "Наиболее вероятная по сдвигу среднего"
                    }
                }
                else -> evCompact
            }
            else -> ""
        }
        return (baseNote + lagSuffix).trim()
    }

    private fun buildCompactEvidenceLabel(evidence: List<String>): String {
        val parts = ArrayList<String>(4)
        if (ClassmateRatingDeltaStore.EVIDENCE_SUBJECT in evidence) parts.add("Предмет")
        if ("Предмет (Мес)" in evidence) parts.add("Предмет (Мес)")
        if (ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in evidence) parts.add("Месяц")
        if (ClassmateRatingDeltaStore.EVIDENCE_OVERALL_SEMESTER in evidence) parts.add("Полугодие")
        if (ClassmateRatingDeltaStore.EVIDENCE_OVERALL_YEAR in evidence) parts.add("Общий год")
        if ("История" in evidence) parts.add("История")
        if (ClassmateRatingDeltaStore.EVIDENCE_RANK_ORDER in evidence) parts.add("Порядок")
        if ("Гистограмма" in evidence) parts.add("Гистограмма")
        return parts.distinct().take(3).joinToString(" + ")
    }

    // ==================== Environment Preparation & Data Extraction Helpers ====================

    private fun resolveTargetSubjectKey(
        subjectId: Long,
        allSnapshots: List<ClassmateRatingSnapshot>
    ): String {
        if (subjectId > 0L) return ClassmateRatingDeltaStore.subjectKeyFor(subjectId)
        val distinctSubjects = allSnapshots
            .map { ClassmateRatingDeltaStore.normalizeSubjectKey(it.subjectKey) }
            .filter { it != ClassmateRatingDeltaStore.SUBJECT_KEY_ALL }
            .distinct()
        return if (distinctSubjects.size == 1) distinctSubjects.first() else "SUBJ_TARGET"
    }

    private fun buildUnifiedSnapshots(
        baseSnapshots: List<ClassmateRatingSnapshot>,
        targetSubjectKey: String,
        dateBefore: String,
        dateAfter: String,
        ranksBefore: List<AcademicClassRankItem>,
        ranksAfter: List<AcademicClassRankItem>,
        overallRanksBefore: List<AcademicClassRankItem>,
        overallRanksAfter: List<AcademicClassRankItem>,
        staggeredWindows: List<StaggeredTransitionWindow>
    ): List<ClassmateRatingSnapshot> {
        val byKey = LinkedHashMap<Triple<String, RatingDeltaPeriod, String>, ClassmateRatingSnapshot>(baseSnapshots.size + 12)
        for (snap in baseSnapshots) {
            val normKey = ClassmateRatingDeltaStore.normalizeSubjectKey(snap.subjectKey)
            val cleanD = snap.dateIso.substringBefore("T").trim().take(10)
            if (cleanD.length == 10 && snap.entries.isNotEmpty()) {
                byKey[Triple(cleanD, snap.period, normKey)] = snap.copy(dateIso = cleanD, subjectKey = normKey)
            }
        }

        fun mergeRanks(dateIso: String, subjectKey: String, ranks: List<AcademicClassRankItem>) {
            val cleanD = dateIso.substringBefore("T").trim().take(10)
            if (cleanD.length != 10 || ranks.isEmpty()) return
            ClassmateRatingDeltaStore.buildSnapshotFromRanks(
                period = RatingDeltaPeriod.YEAR,
                subjectKey = subjectKey,
                ranks = ranks,
                dateIso = cleanD
            )?.let { snap ->
                val k = Triple(cleanD, RatingDeltaPeriod.YEAR, subjectKey)
                val existing = byKey[k]
                if (existing == null || snap.entries.size >= existing.entries.size) {
                    byKey[k] = snap
                }
            }
            val monthRanks = ranks.filter { it.averageMark30 > 0.0 }
            if (monthRanks.isNotEmpty()) {
                ClassmateRatingDeltaStore.buildSnapshotFromRanks(
                    period = RatingDeltaPeriod.MONTH,
                    subjectKey = subjectKey,
                    ranks = monthRanks,
                    dateIso = cleanD
                )?.let { snap ->
                    val k = Triple(cleanD, RatingDeltaPeriod.MONTH, subjectKey)
                    val existing = byKey[k]
                    if (existing == null || snap.entries.size >= existing.entries.size) {
                        byKey[k] = snap
                    }
                }
            }
        }

        mergeRanks(dateBefore, targetSubjectKey, ranksBefore)
        mergeRanks(dateAfter, targetSubjectKey, ranksAfter)
        mergeRanks(dateBefore, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, overallRanksBefore)
        mergeRanks(dateAfter, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, overallRanksAfter)
        for (w in staggeredWindows) {
            mergeRanks(w.dateBefore, targetSubjectKey, w.ranksBefore)
            mergeRanks(w.dateAfter, targetSubjectKey, w.ranksAfter)
        }

        return byKey.values.toList()
    }

    private fun calibrateEnvironment(
        unifiedSnapshots: List<ClassmateRatingSnapshot>,
        subjectSummaries: List<SubjectSummary>,
        referenceDateIso: String
    ): OverallFormulaCalibration {
        if (subjectSummaries.isEmpty()) {
            return OverallFormulaCalibration(
                formula = OverallAggregationFormula.WEIGHTED_ALL_MARKS,
                roundingMode = AverageRoundingMode.HALF_UP
            )
        }
        val userOverallByPeriod = LinkedHashMap<RatingDeltaPeriod, Double>()
        for (p in RatingDeltaPeriod.entries) {
            val latest = unifiedSnapshots
                .filter { it.period == p && it.subjectKey == ClassmateRatingDeltaStore.SUBJECT_KEY_ALL }
                .maxByOrNull { it.dateIso }
            val me = latest?.entries?.firstOrNull { it.isCurrentUser }
            if (me != null && me.averageMark in 1.95..5.05) {
                userOverallByPeriod[p] = me.averageMark
            }
        }
        val userSubjReported = LinkedHashMap<String, Double>()
        unifiedSnapshots
            .filter { it.period == RatingDeltaPeriod.YEAR && it.subjectKey != ClassmateRatingDeltaStore.SUBJECT_KEY_ALL }
            .groupBy { it.subjectKey }
            .forEach { (sKey, snaps) ->
                val me = snaps.maxByOrNull { it.dateIso }?.entries?.firstOrNull { it.isCurrentUser }
                if (me != null && me.averageMark in 1.95..5.05) {
                    userSubjReported[sKey] = me.averageMark
                }
            }
        return ClassmateRatingDeltaStore.calibrateOverallFormula(
            subjectSummaries = subjectSummaries,
            userOverallAvgByPeriod = userOverallByPeriod,
            todayIso = referenceDateIso.ifBlank { ClassmateRatingDeltaStore.todayIso() },
            userSubjectReportedAvgByKey = userSubjReported
        )
    }

    private fun analyzeUserSubjectMarks(
        subjectSummaries: List<SubjectSummary>,
        subjectId: Long,
        targetSubjectKey: String,
        workDate: String,
        dateBefore: String,
        dateAfter: String,
        workWeight: Int,
        myMark: Int?,
        userAvgBefore: Double,
        userAvgAfter: Double,
        roundingMode: AverageRoundingMode
    ): UserSubjectCalibration {
        if (subjectSummaries.isEmpty()) {
            return UserSubjectCalibration(0, 0, null, null, emptyList())
        }
        val subj = subjectSummaries.firstOrNull { s ->
            (subjectId > 0L && s.subjectId == subjectId) ||
                (s.subjectId > 0L && ClassmateRatingDeltaStore.subjectKeyFor(s.subjectId) == targetSubjectKey)
        } ?: return UserSubjectCalibration(0, 0, null, null, emptyList())

        val validMarks = subj.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
        if (validMarks.isEmpty()) {
            return UserSubjectCalibration(0, 0, null, null, emptyList())
        }

        fun markEffectiveDate(m: ru.mesh.expressive.data.model.MarkItem): String {
            val d = m.date.substringBefore("T").trim().take(10)
            if (d.length == 10) return d
            return m.createdAt.orEmpty().substringBefore("T").trim().take(10)
        }

        val targetDates = setOf(workDate, dateBefore).filter { it.length == 10 }.toSet()
        val sameDayMarks = validMarks.filter { m ->
            val d = markEffectiveDate(m)
            val created = m.createdAt.orEmpty().substringBefore("T").trim().take(10)
            d in targetDates || created in targetDates
        }

        // Extra marks on the same day (excluding one matching the target work)
        val extraSameDayWeights = mutableListOf<Int>()
        var skippedTargetWork = false
        for (m in sameDayMarks) {
            val mw = m.weight.roundToInt().coerceIn(1, 5)
            if (!skippedTargetWork && myMark != null && m.effectiveValue == myMark && mw == workWeight) {
                skippedTargetWork = true
                continue
            }
            extraSameDayWeights.add(mw)
        }

        // Determine exact (S_before, W_before) matching userAvgBefore
        val strictlyBefore = validMarks.filter { m ->
            val d = markEffectiveDate(m)
            d.isBlank() || (dateBefore.length == 10 && d < dateBefore)
        }
        val upToBeforeExcludingWork = validMarks.filter { m ->
            val d = markEffectiveDate(m)
            d.isBlank() || (dateBefore.length == 10 && d <= dateBefore)
        }.toMutableList().also { list ->
            if (myMark != null) {
                val idx = list.indexOfFirst { m ->
                    val d = markEffectiveDate(m)
                    val c = m.createdAt.orEmpty().substringBefore("T").trim().take(10)
                    (d in targetDates || c in targetDates) &&
                        m.effectiveValue == myMark &&
                        m.weight.roundToInt().coerceIn(1, 5) == workWeight
                }
                if (idx >= 0) list.removeAt(idx)
            }
        }

        fun sumAndWeight(list: List<ru.mesh.expressive.data.model.MarkItem>): Pair<Int, Int> {
            var s = 0
            var w = 0
            for (m in list) {
                val mw = m.weight.roundToInt().coerceIn(1, 5)
                s += m.effectiveValue * mw
                w += mw
            }
            return s to w
        }

        val candidatesBefore = listOf(strictlyBefore, upToBeforeExcludingWork)
            .filter { it.isNotEmpty() }
            .map { sumAndWeight(it) }

        val targetBeforeScaled = if (userAvgBefore in 1.95..5.05) {
            ClassmateRatingDeltaStore.scaled100(userAvgBefore, roundingMode)
        } else {
            -1
        }
        val bestBefore = candidatesBefore.firstOrNull { (s, w) ->
            targetBeforeScaled > 0 && ClassmateRatingDeltaStore.matchesLatticeExact(s, w, targetBeforeScaled, roundingMode)
        } ?: candidatesBefore.firstOrNull()

        val (sBefore, wBefore) = bestBefore ?: (0 to 0)
        val exactBefore = if (wBefore > 0 && targetBeforeScaled > 0 &&
            ClassmateRatingDeltaStore.matchesLatticeExact(sBefore, wBefore, targetBeforeScaled, roundingMode)
        ) {
            sBefore.toDouble() / wBefore.toDouble()
        } else {
            null
        }

        // Exact user average after work for Rank-Order Tie-Breaking on dateAfter
        val targetAfterScaled = if (userAvgAfter in 1.95..5.05) {
            ClassmateRatingDeltaStore.scaled100(userAvgAfter, roundingMode)
        } else {
            -1
        }
        val upToAfter = validMarks.filter { m ->
            val d = markEffectiveDate(m)
            d.isBlank() || (dateAfter.length == 10 && d <= dateAfter)
        }
        val candidatesAfter = buildList {
            if (wBefore > 0 && myMark != null && myMark in 2..5) {
                add((sBefore + myMark * workWeight) to (wBefore + workWeight))
            }
            if (upToAfter.isNotEmpty()) add(sumAndWeight(upToAfter))
        }
        val exactAfter = candidatesAfter.firstOrNull { (s, w) ->
            w > 0 && targetAfterScaled > 0 && ClassmateRatingDeltaStore.matchesLatticeExact(s, w, targetAfterScaled, roundingMode)
        }?.let { (s, w) -> s.toDouble() / w.toDouble() }

        return UserSubjectCalibration(
            weightBefore = wBefore,
            sumBefore = sBefore,
            exactAvgBefore = exactBefore,
            exactAvgAfter = exactAfter,
            extraSameDayWeights = extraSameDayWeights.sortedDescending()
        )
    }

    private fun buildStudentWorkContexts(
        ranksBefore: List<AcademicClassRankItem>,
        ranksAfter: List<AcademicClassRankItem>,
        primaryDateBefore: String,
        primaryDateAfter: String,
        staggeredWindows: List<StaggeredTransitionWindow>,
        roundingMode: AverageRoundingMode
    ): List<StudentWorkContext> {
        fun keyOf(item: AcademicClassRankItem): String = when {
            item.personId.isNotBlank() -> "pid:${item.personId.trim().lowercase(Locale.ROOT)}"
            item.profileId > 0L -> "prof:${item.profileId}"
            else -> "name:${item.displayName.trim().lowercase(Locale.ROOT)}"
        }

        val beforeByKey = LinkedHashMap<String, AcademicClassRankItem>()
        for (item in ranksBefore) beforeByKey[keyOf(item)] = item
        val afterByKey = LinkedHashMap<String, AcademicClassRankItem>()
        for (item in ranksAfter) afterByKey[keyOf(item)] = item

        val allKeys = LinkedHashSet<String>().apply {
            addAll(afterByKey.keys)
            addAll(beforeByKey.keys)
        }

        // Pre-index staggered windows by student key
        val staggeredMaps = staggeredWindows.map { w ->
            val bMap = w.ranksBefore.associateBy { keyOf(it) }
            val aMap = w.ranksAfter.associateBy { keyOf(it) }
            Triple(w, bMap, aMap)
        }

        return allKeys.mapNotNull { key ->
            val before = beforeByKey[key]
            val after = afterByKey[key]
            if (before == null && after == null) return@mapNotNull null

            val avgB0 = before?.averageMark?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0
            val avgA0 = after?.averageMark?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: avgB0
            val delta0 = round2(avgA0 - avgB0, roundingMode)
            val avgB30_0 = before?.averageMark30?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0
            val avgA30_0 = after?.averageMark30?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0

            val isMe = (after?.isCurrentUser == true) || (before?.isCurrentUser == true)
            val personId = after?.personId?.ifBlank { before?.personId.orEmpty() } ?: before?.personId.orEmpty()
            val profileId = after?.profileId?.takeIf { it > 0L } ?: before?.profileId ?: 0L
            val displayName = pickBestDisplayName(after?.displayName, before?.displayName)
            val storeKey = ClassmateRatingDeltaStore.studentKey(personId, profileId, displayName)

            val primaryChanged = (avgB0 > 0.0 && abs(delta0) >= DELTA_EPS) ||
                (avgB0 <= 0.0 && avgA0 in 1.99..5.01)

            // If primary transition was unchanged, inspect staggered multi-day grading windows!
            if (!primaryChanged && staggeredMaps.isNotEmpty()) {
                for ((win, wbMap, waMap) in staggeredMaps) {
                    val wb = wbMap[key]
                    val wa = waMap[key]
                    if (wb == null && wa == null) continue
                    val wAvgB = wb?.averageMark?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0
                    val wAvgA = wa?.averageMark?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: wAvgB
                    val wDelta = round2(wAvgA - wAvgB, roundingMode)
                    val wChanged = (wAvgB > 0.0 && abs(wDelta) >= DELTA_EPS) ||
                        (wAvgB <= 0.0 && wAvgA in 1.99..5.01)
                    if (wChanged) {
                        val lag = if (primaryDateAfter.length == 10 && win.dateAfter.length == 10) {
                            ClassmateRatingDeltaStore.daysBetweenIso(primaryDateAfter, win.dateAfter).coerceAtLeast(1)
                        } else {
                            1
                        }
                        return@mapNotNull StudentWorkContext(
                            key = key,
                            storeKey = storeKey,
                            personId = personId,
                            profileId = profileId,
                            displayName = displayName,
                            isCurrentUser = isMe,
                            avgBefore = wAvgB,
                            avgAfter = wAvgA,
                            delta = wDelta,
                            avgBefore30 = wb?.averageMark30?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0,
                            avgAfter30 = wa?.averageMark30?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0,
                            transitionDateBefore = win.dateBefore.substringBefore("T").trim().take(10),
                            transitionDateAfter = win.dateAfter.substringBefore("T").trim().take(10),
                            lagDays = lag,
                            ranksBeforeForTransition = win.ranksBefore,
                            ranksAfterForTransition = win.ranksAfter
                        )
                    }
                }
            }

            StudentWorkContext(
                key = key,
                storeKey = storeKey,
                personId = personId,
                profileId = profileId,
                displayName = displayName,
                isCurrentUser = isMe,
                avgBefore = avgB0,
                avgAfter = avgA0,
                delta = delta0,
                avgBefore30 = avgB30_0,
                avgAfter30 = avgA30_0,
                transitionDateBefore = primaryDateBefore,
                transitionDateAfter = primaryDateAfter,
                lagDays = 0,
                ranksBeforeForTransition = ranksBefore,
                ranksAfterForTransition = ranksAfter
            )
        }
    }

    private fun collectOverallObsForStudent(
        snapshotsByTable: Map<Pair<RatingDeltaPeriod, String>, List<ClassmateRatingSnapshot>>,
        dateBefore: String,
        dateAfter: String,
        storeKey: String,
        profileId: Long,
        displayName: String,
        roundingMode: AverageRoundingMode
    ): Map<RatingDeltaPeriod, OverallPairObs> {
        val out = LinkedHashMap<RatingDeltaPeriod, OverallPairObs>(3)
        for (p in listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.YEAR)) {
            val series = snapshotsByTable[p to ClassmateRatingDeltaStore.SUBJECT_KEY_ALL] ?: continue
            val pair = findStudentSnapshotPair(
                ordered = series,
                dateBefore = dateBefore,
                dateAfter = dateAfter,
                storeKey = storeKey,
                profileId = profileId,
                displayName = displayName,
                roundingMode = roundingMode
            ) ?: continue
            out[p] = OverallPairObs(
                period = p,
                beforeAvg = pair.first,
                afterAvg = pair.second,
                delta = round2(pair.second - pair.first, roundingMode),
                changed = abs(pair.second - pair.first) >= DELTA_EPS
            )
        }
        return out
    }

    private fun countOtherSubjectsChanged(
        snapshotsByTable: Map<Pair<RatingDeltaPeriod, String>, List<ClassmateRatingSnapshot>>,
        otherSubjectKeys: List<String>,
        dateBefore: String,
        dateAfter: String,
        storeKey: String,
        profileId: Long,
        displayName: String,
        roundingMode: AverageRoundingMode
    ): Int {
        var changedCount = 0
        for (sKey in otherSubjectKeys) {
            val series = snapshotsByTable[RatingDeltaPeriod.YEAR to sKey]
                ?: snapshotsByTable[RatingDeltaPeriod.SEMESTER to sKey]
                ?: continue
            val pair = findStudentSnapshotPair(
                ordered = series,
                dateBefore = dateBefore,
                dateAfter = dateAfter,
                storeKey = storeKey,
                profileId = profileId,
                displayName = displayName,
                roundingMode = roundingMode
            ) ?: continue
            if (abs(pair.second - pair.first) >= DELTA_EPS) {
                changedCount++
            }
        }
        return changedCount
    }

    private fun findStudentSnapshotPair(
        ordered: List<ClassmateRatingSnapshot>,
        dateBefore: String,
        dateAfter: String,
        storeKey: String,
        profileId: Long,
        displayName: String,
        roundingMode: AverageRoundingMode
    ): Pair<Double, Double>? {
        if (ordered.size < 2 || dateBefore.length != 10 || dateAfter.length != 10) return null
        val afterSnap = ordered.firstOrNull { it.dateIso == dateAfter } ?: return null
        val beforeSnap = ordered.firstOrNull { it.dateIso == dateBefore }
            ?: ordered.lastOrNull {
                it.dateIso < dateAfter && ClassmateRatingDeltaStore.daysBetweenIso(it.dateIso, dateBefore) <= 2 &&
                    it.dateIso <= dateBefore
            }
            ?: return null

        val eBefore = matchEntry(beforeSnap.entries, storeKey, profileId, displayName) ?: return null
        val eAfter = matchEntry(afterSnap.entries, storeKey, profileId, displayName) ?: return null
        if (!eBefore.averageMark.isFinite() || eBefore.averageMark < 1.95) return null
        if (!eAfter.averageMark.isFinite() || eAfter.averageMark < 1.95) return null
        return round2(eBefore.averageMark, roundingMode) to round2(eAfter.averageMark, roundingMode)
    }

    private fun matchEntry(
        entries: List<ClassmateRatingSnapshotEntry>,
        storeKey: String,
        profileId: Long,
        displayName: String
    ): ClassmateRatingSnapshotEntry? {
        return entries.firstOrNull { ClassmateRatingDeltaStore.studentKey(it) == storeKey }
            ?: entries.firstOrNull { ClassmateRatingDeltaStore.studentKey(it).equals(storeKey, ignoreCase = true) }
            ?: if (profileId > 0L) entries.firstOrNull { it.profileId == profileId } else null
            ?: if (displayName.isNotBlank()) entries.firstOrNull { it.displayName.equals(displayName.trim(), ignoreCase = true) } else null
    }

    private fun toSnapshotEntries(
        ranks: List<AcademicClassRankItem>,
        roundingMode: AverageRoundingMode
    ): List<ClassmateRatingSnapshotEntry> = ranks.map { item ->
        ClassmateRatingSnapshotEntry(
            personId = item.personId.trim(),
            displayName = item.displayName.trim(),
            averageMark = if (item.averageMark.isFinite() && item.averageMark > 0.0) {
                round2(item.averageMark, roundingMode)
            } else {
                0.0
            },
            rankPlace = item.rankPlace.coerceAtLeast(0),
            isCurrentUser = item.isCurrentUser,
            profileId = item.profileId
        )
    }

    private fun confidenceSortTier(confidence: InferenceConfidence): Int = when (confidence) {
        InferenceConfidence.EXACT, InferenceConfidence.HIGH -> 0
        InferenceConfidence.LIKELY -> 1
        InferenceConfidence.UNCHANGED_APPROX -> 2
        InferenceConfidence.UNKNOWN -> 3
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

    internal fun round2(value: Double): Double = ClassmateRatingDeltaStore.round2(value)

    private fun round2(value: Double, mode: AverageRoundingMode): Double =
        ClassmateRatingDeltaStore.round2(value, mode)
}

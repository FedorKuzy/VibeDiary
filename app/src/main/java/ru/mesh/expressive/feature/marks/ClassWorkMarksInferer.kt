package ru.mesh.expressive.feature.marks

import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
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
    private const val MAX_SUBJECT_WEIGHT = 180
    private const val MAX_SUBJECT_MONTH_WEIGHT = 75
    private const val BOUNDARY_TIE_PENALTY = 0.08

    // Calibrated log-likelihood (nat) costs
    private const val COST_MULTI_MARK_BASE = 4.30
    private const val COST_MULTI_MARK_USER_KNOWN_BASE = 0.75
    private const val COST_EDIT_BASE = 4.60
    private const val COST_DELETE_ADD_BASE = 4.80
    private const val COST_FALLBACK_BASE = 9.20
    private const val COST_NONE_CHANGED_BASE = 5.40
    private const val COST_NONE_CHANGED_USER_EXTRA_WORK = 2.40
    private const val COST_NONE_CHANGED_USER_EXTRA_CONFIRMED = 1.85
    private const val COST_NONE_CHANGED_USER_EXTRA_UNEXPLAINED = 4.55
    private const val COST_NONE_CHANGED_OTHER_WEIGHT_CONFIRMED = 2.80
    private const val COST_NONE_UNCHANGED_FLAT = 2.80
    private const val COST_NONE_UNCHANGED_OVERALL_MOVED = 5.20
    private const val COST_NEUTRAL_FLAT_BASE = 1.90
    private const val COST_HISTORY_CONTRADICTION_PENALTY = 5.50
    private const val COST_PINNED_HISTORY_CONTRADICTION_PENALTY = 7.00

    // Multi-table reconciliation caps
    private const val UNOBSERVED_OTHER_SUBJECT_OVERALL_CAP = 4.65
    private const val USER_GRADED_OTHER_SUBJECT_OVERALL_CAP = 2.60
    private const val ROLLING_MONTH_EXPIRATION_CAP = 0.90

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
        val changed: Boolean,
        val exactBeforeDateMatched: Boolean = true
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

    private data class RoundingCalibrationDecision(
        val mode: AverageRoundingMode,
        val isConfirmed: Boolean
    )

    private data class YearStatePair(
        val sum: Int,
        val weight: Int
    )

    private data class OtherSubjectsActivity(
        val changedCount: Int,
        val observedCount: Int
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
        val initialUnifiedSnapshots = buildUnifiedSnapshots(
            baseSnapshots = allSnapshots,
            targetSubjectKey = targetSubjectKey,
            dateBefore = cleanDateBefore,
            dateAfter = cleanDateAfter,
            ranksBefore = ranksBefore,
            ranksAfter = ranksAfter,
            overallRanksBefore = overallRanksBefore,
            overallRanksAfter = overallRanksAfter,
            staggeredWindows = staggeredWindows,
            roundingMode = null
        )

        val referenceDateForCalibration = cleanDateAfter.ifBlank { cleanToday }
        val calibration = calibrateEnvironment(
            unifiedSnapshots = initialUnifiedSnapshots,
            subjectSummaries = subjectSummaries,
            referenceDateIso = referenceDateForCalibration
        )
        val roundingDecision = resolveRoundingCalibration(
            baseCalibration = calibration,
            unifiedSnapshots = initialUnifiedSnapshots,
            subjectSummaries = subjectSummaries,
            targetSubjectKey = targetSubjectKey,
            workDate = cleanWorkDate,
            dateBefore = cleanDateBefore,
            dateAfter = cleanDateAfter,
            workWeight = effectiveWeight,
            myMark = myMark,
            ranksBefore = ranksBefore,
            ranksAfter = ranksAfter
        )
        val roundingMode = roundingDecision.mode
        val allowOppositeBoundary = !roundingDecision.isConfirmed

        val unifiedSnapshots = buildUnifiedSnapshots(
            baseSnapshots = allSnapshots,
            targetSubjectKey = targetSubjectKey,
            dateBefore = cleanDateBefore,
            dateAfter = cleanDateAfter,
            ranksBefore = ranksBefore,
            ranksAfter = ranksAfter,
            overallRanksBefore = overallRanksBefore,
            overallRanksAfter = overallRanksAfter,
            staggeredWindows = staggeredWindows,
            roundingMode = roundingMode
        )

        val scopedPriorSummaries = scopeSubjectSummariesBeforeWork(
            subjectSummaries = subjectSummaries,
            dateBefore = cleanDateBefore,
            workDate = cleanWorkDate,
            targetSubjectKey = targetSubjectKey,
            subjectId = subjectId,
            workWeight = effectiveWeight,
            myMark = myMark
        )
        val userCalendar = ClassmateRatingDeltaStore.buildUserWorkWeightCalendar(
            subjectSummaries = scopedPriorSummaries,
            todayIso = cleanDateBefore.ifBlank { cleanToday }
        )

        // Pre-index unified snapshots by (period, subjectKey) for O(log N) lookups
        val snapshotsByTable = unifiedSnapshots
            .groupBy { it.period to ClassmateRatingDeltaStore.normalizeSubjectKey(it.subjectKey) }
            .mapValues { (_, list) -> list.sortedBy { it.dateIso } }
        val otherSubjectKeys = snapshotsByTable.keys
            .map { it.second }
            .filter { it != ClassmateRatingDeltaStore.SUBJECT_KEY_ALL && it != targetSubjectKey }
            .distinct()

        val contexts = buildStudentWorkContexts(
            ranksBefore = ranksBefore,
            ranksAfter = ranksAfter,
            primaryDateBefore = cleanDateBefore,
            primaryDateAfter = cleanDateAfter,
            staggeredWindows = staggeredWindows,
            subjectMonthSeries = snapshotsByTable[RatingDeltaPeriod.MONTH to targetSubjectKey].orEmpty(),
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
        val anyAuxiliaryMoved = contexts.any { c ->
            (c.avgBefore30 >= 1.95 && c.avgAfter30 >= 1.95 && abs(c.avgAfter30 - c.avgBefore30) >= DELTA_EPS) ||
                collectOverallObsForStudent(
                    snapshotsByTable = snapshotsByTable,
                    dateBefore = c.transitionDateBefore,
                    dateAfter = c.transitionDateAfter,
                    storeKey = c.storeKey,
                    profileId = c.profileId,
                    displayName = c.displayName,
                    roundingMode = roundingMode
                ).values.any { it.changed }
        }

        val awaitingOvernight = changedCount == 0 && !anyAuxiliaryMoved && (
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
        val userTransitionBefore = userContext?.transitionDateBefore ?: cleanDateBefore
        val userTransitionAfter = userContext?.transitionDateAfter ?: cleanDateAfter
        val userCal = analyzeUserSubjectMarks(
            subjectSummaries = subjectSummaries,
            subjectId = subjectId,
            targetSubjectKey = targetSubjectKey,
            workDate = cleanWorkDate,
            dateBefore = userTransitionBefore,
            dateAfter = userTransitionAfter,
            workWeight = effectiveWeight,
            myMark = myMark,
            userAvgBefore = userContext?.avgBefore ?: 0.0,
            userAvgAfter = userContext?.avgAfter ?: 0.0,
            roundingMode = roundingMode,
            allowOppositeBoundary = allowOppositeBoundary
        )

        val userOtherSubjectsGradedSameDay = countUserOtherSubjectsGradedOnDates(
            subjectSummaries = subjectSummaries,
            subjectId = subjectId,
            targetSubjectKey = targetSubjectKey,
            workDate = cleanWorkDate,
            dateBefore = cleanDateBefore,
            dateAfter = cleanDateAfter
        )

        // Compute Rank-Order Tie-Breaking probes & tied rank swaps for each student on their transition
        val rankProbesBefore = HashMap<String, RankProbeInterval>()
        val rankProbesAfter = HashMap<String, RankProbeInterval>()
        val tiedRankSwaps = HashMap<String, Pair<Int, Boolean>>()
        for (ctx in contexts) {
            if (!ctx.isCurrentUser) {
                val uExactB = if (ctx.transitionDateBefore == userTransitionBefore) userCal.exactAvgBefore else null
                val uExactA = if (ctx.transitionDateAfter == userTransitionAfter) userCal.exactAvgAfter else null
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
                val found = batch[c.storeKey]
                    ?: batch.entries.firstOrNull { it.key.equals(c.storeKey, ignoreCase = true) }?.value
                if (found != null) {
                    priorByKey[c.key] = found
                }
            }
        }

        val cohortAnchorW = estimateCohortAnchorWeight(
            contexts = contexts,
            workWeight = effectiveWeight,
            userWeightBefore = userCal.weightBefore,
            priorByKey = priorByKey,
            roundingMode = roundingMode,
            allowOppositeBoundary = allowOppositeBoundary
        )

        augmentClassPriorsForExtendedRangeAndBoundaries(
            contexts = contexts,
            priorByKey = priorByKey,
            subjectSnapshots = snapshotsByTable[RatingDeltaPeriod.YEAR to targetSubjectKey].orEmpty(),
            overallSnapshotsByPeriod = mapOf(
                RatingDeltaPeriod.MONTH to snapshotsByTable[RatingDeltaPeriod.MONTH to ClassmateRatingDeltaStore.SUBJECT_KEY_ALL].orEmpty(),
                RatingDeltaPeriod.SEMESTER to snapshotsByTable[RatingDeltaPeriod.SEMESTER to ClassmateRatingDeltaStore.SUBJECT_KEY_ALL].orEmpty(),
                RatingDeltaPeriod.YEAR to snapshotsByTable[RatingDeltaPeriod.YEAR to ClassmateRatingDeltaStore.SUBJECT_KEY_ALL].orEmpty()
            ),
            anchorWeight = cohortAnchorW,
            isUserAnchored = userCal.weightBefore > 0,
            rankProbesBefore = rankProbesBefore,
            roundingMode = roundingMode,
            allowOppositeBoundary = allowOppositeBoundary
        )

        // Pin current user's known mark FIRST and reserve 1 slot in remainingHistogram
        // Strictly preserve hard capacity invariant assigned[m] <= histogram[m] for every m in 2..5!
        val remainingHistogram = normalizedHistogram.toMutableMap()
        val pinnedUserEntries = LinkedHashMap<String, InferredClassmateWorkMark>()
        var userPinned = false
        for (ctx in contexts) {
            if (!userPinned && ctx.isCurrentUser && myMark != null && myMark in 2..5) {
                val canPinUnderHistogram = normalizedHistogram.isEmpty() ||
                    (remainingHistogram[myMark] ?: 0) > 0
                if (!canPinUnderHistogram) continue
                userPinned = true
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
            val otherActivity = inspectOtherSubjectsActivity(
                snapshotsByTable = snapshotsByTable,
                otherSubjectKeys = otherSubjectKeys,
                dateBefore = ctx.transitionDateBefore,
                dateAfter = ctx.transitionDateAfter,
                storeKey = ctx.storeKey,
                profileId = ctx.profileId,
                displayName = ctx.displayName,
                roundingMode = roundingMode
            )
            val isIsolatedChange = otherActivity.changedCount == 0

            val (cells, pureSingles) = evaluateStudentOutcomes(
                ctx = ctx,
                workWeight = effectiveWeight,
                prior = prior,
                overallObs = overallObs,
                isIsolatedChange = isIsolatedChange,
                observedOtherSubjectsCount = otherActivity.observedCount,
                userOtherSubjectsGradedSameDay = if (ctx.lagDays == 0) userOtherSubjectsGradedSameDay else 0,
                cohortAnchorW = cohortAnchorW,
                isUserAnchored = userCal.weightBefore > 0,
                calibration = calibration,
                userCalendar = userCalendar,
                userExtraSameDayWeights = userCal.extraSameDayWeights,
                probeBefore = probeB,
                probeAfter = probeA,
                tiedSwapDirection = swap.first,
                hasHistogram = normalizedHistogram.isNotEmpty(),
                roundingMode = roundingMode,
                allowOppositeBoundary = allowOppositeBoundary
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
                val otherSingleCosts = pureSingles
                    .filterKeys { mAlt ->
                        mAlt != assignedMark &&
                            (normalizedHistogram.isEmpty() || normalizedHistogram.getOrDefault(mAlt, 0) > 0)
                    }
                    .values
                otherSingleCosts.isEmpty() ||
                    otherSingleCosts.all { it - mySingleCost >= UNIQUE_SINGLE_GAP_THRESHOLD } ||
                    (normalizedHistogram.isNotEmpty() && margin >= EXACT_MARGIN_THRESHOLD + 0.5)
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
        observedOtherSubjectsCount: Int,
        userOtherSubjectsGradedSameDay: Int,
        cohortAnchorW: Int,
        isUserAnchored: Boolean,
        calibration: OverallFormulaCalibration,
        userCalendar: UserWorkWeightCalendar,
        userExtraSameDayWeights: List<Int>,
        probeBefore: RankProbeInterval?,
        probeAfter: RankProbeInterval?,
        tiedSwapDirection: Int,
        hasHistogram: Boolean,
        roundingMode: AverageRoundingMode,
        allowOppositeBoundary: Boolean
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

        val priorModalW = prior?.modalWeight ?: 0
        val effectiveAnchorW = when {
            priorPinnedW != null && priorPinnedW > 0 -> priorPinnedW
            cohortAnchorW > 0 -> cohortAnchorW
            priorModalW > 0 -> priorModalW
            else -> 0
        }
        val modalW = effectiveAnchorW.takeIf { it > 0 } ?: 8

        // Extended fallback lattice pairs across 1..MAX_SUBJECT_WEIGHT (180) including exact ±0.005 ties when unconfirmed
        val fallbackPairs: List<Triple<Int, Int, Double>> by lazy {
            if (ctx.avgBefore > 0.0) {
                findLatticePairsWithBoundary(
                    targetAvg = ctx.avgBefore,
                    range = 1..MAX_SUBJECT_WEIGHT,
                    roundingMode = roundingMode,
                    allowOppositeBoundary = allowOppositeBoundary
                )
            } else {
                emptyList()
            }
        }

        // ---------- CASE A: First ever mark in this subject (avgBefore <= 0, avgAfter > 0) ----------
        if (isFirstEverMark) {
            for (m in 5 downTo 2) {
                val b = bucketForMark(m)
                val singleBndPen = matchesLatticeWithBoundary(
                    sum = m * workWeight,
                    weight = workWeight,
                    targetScaled100 = afterScaled,
                    mode = roundingMode,
                    allowOppositeBoundary = allowOppositeBoundary
                )
                if (singleBndPen != null) {
                    val ovRes = evaluateOverallTables(
                        deltaS = m * workWeight,
                        deltaW = workWeight,
                        workOnlyDeltaS = m * workWeight,
                        workOnlyDeltaW = workWeight,
                        isEdit = false,
                        subjectDelta = null,
                        subjectMinWPrev = 0,
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        observedOtherSubjectsCount = observedOtherSubjectsCount,
                        userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    val ev = buildList {
                        add(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT)
                        addAll(ovRes.confirmedTables)
                    }.distinct()
                    val totalCost = 0.02 + singleBndPen + lagPenalty + ovRes.costDelta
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
                    // First day with 2 marks: (m*w + m2*w2) / (w + w2) == avgAfter (supports high-weight w2 in 1..5)
                    val multiBase = if (hasUserExtraWork) COST_MULTI_MARK_USER_KNOWN_BASE else COST_MULTI_MARK_BASE
                    var bestMulti: OutcomeCell? = null
                    for (m2 in 5 downTo 2) {
                        for (w2 in 1..5) {
                            val dS = m * workWeight + m2 * w2
                            val dW = workWeight + w2
                            val bndPen = matchesLatticeWithBoundary(
                                sum = dS,
                                weight = dW,
                                targetScaled100 = afterScaled,
                                mode = roundingMode,
                                allowOppositeBoundary = allowOppositeBoundary
                            ) ?: continue
                            val ovRes = evaluateOverallTables(
                                deltaS = dS,
                                deltaW = dW,
                                workOnlyDeltaS = m * workWeight,
                        workOnlyDeltaW = workWeight,
                                isEdit = false,
                                subjectDelta = null,
                                subjectMinWPrev = 0,
                                overallObs = overallObs,
                                isIsolatedChange = isIsolatedChange,
                                observedOtherSubjectsCount = observedOtherSubjectsCount,
                                userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                                calibration = calibration,
                                userCalendar = userCalendar,
                                roundingMode = roundingMode,
                                allowOppositeBoundary = allowOppositeBoundary
                            )
                            val w2Pen = extraMarkWeightPenalty(w2, userExtraSameDayWeights)
                            val c = multiBase + w2Pen + bndPen + lagPenalty + ovRes.costDelta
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
            val subjectMonthChanged = ctx.avgBefore30 >= 1.95 && ctx.avgAfter30 >= 1.95 &&
                abs(ctx.avgAfter30 - ctx.avgBefore30) >= DELTA_EPS
            val neutralSignalStrong = anyIsolatedOverallChanged || subjectMonthChanged || tiedSwapDirection != 0

            for (m in 5 downTo 2) {
                val b = bucketForMark(m)
                if (ctx.avgBefore <= 0.0) continue

                // Check exact neutral lattice match (S_prev + m*w) / (W_prev + w) rounds to avgBefore
                var bestSubjCost = INF_COST_DOUBLE
                var bestW = modalW
                var bestProbeTight = false
                val matchedNeutralStates = ArrayList<YearStatePair>(16)

                fun evalNeutralState(sPrev: Int, wPrev: Int, relPrior: Double) {
                    val sAfter = sPrev + m * workWeight
                    val wAfter = wPrev + workWeight
                    val bndPen = matchesLatticeWithBoundary(
                        sum = sAfter,
                        weight = wAfter,
                        targetScaled100 = afterScaled,
                        mode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    ) ?: return
                    val exactB = sPrev.toDouble() / wPrev.toDouble()
                    val exactA = sAfter.toDouble() / wAfter.toDouble()
                    if (tiedSwapDirection > 0 && exactA <= exactB + 1e-9) return
                    if (tiedSwapDirection < 0 && exactA >= exactB - 1e-9) return
                    if (matchedNeutralStates.size < 24) {
                        matchedNeutralStates.add(YearStatePair(sPrev, wPrev))
                    }
                    var pen = relPrior + bndPen + 12.0 * abs(exactA - ctx.avgAfter)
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
                    for ((w, s, bPen) in fallbackPairs) {
                        val wPrior = computeBoundedWeightPrior(w, effectiveAnchorW, isUserAnchored)
                        evalNeutralState(s, w, outsidePen + bPen + wPrior)
                    }
                }

                val distToInt = abs(ctx.avgBefore - m.toDouble())
                // Physical neutral window scales with (W + w) / w: for W >= 25 (e.g. W=40, w=1), distToInt up to ~0.41 can stay flat!
                val effectiveMaxNeutralDist = maxOf(
                    0.15,
                    0.0105 * (bestW + workWeight).toDouble() / workWeight.toDouble()
                )
                if (neutralSignalStrong && bestSubjCost < INF_COST_DOUBLE / 2) {
                    val minMatchedW = matchedNeutralStates.minOfOrNull { it.weight } ?: bestW
                    val ovRes = evaluateOverallTables(
                        deltaS = m * workWeight,
                        deltaW = workWeight,
                        workOnlyDeltaS = m * workWeight,
                        workOnlyDeltaW = workWeight,
                        isEdit = false,
                        subjectDelta = 0.0,
                        subjectMinWPrev = minMatchedW,
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        observedOtherSubjectsCount = observedOtherSubjectsCount,
                        userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    val subjMonthRes = evaluateSubjectMonth(
                        ctx = ctx,
                        deltaS = m * workWeight,
                        deltaW = workWeight,
                        workOnlyDeltaS = m * workWeight,
                        workOnlyDeltaW = workWeight,
                        isEdit = false,
                        matchedYearStates = matchedNeutralStates,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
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
                        overallConfirmed = ovRes.confirmedTables.isNotEmpty() || subjMonthRes.second || tiedSwapDirection != 0,
                        rankProbeTightened = bestProbeTight || tiedSwapDirection != 0
                    )
                } else if (hasHistogram && distToInt <= effectiveMaxNeutralDist &&
                    (bestSubjCost < INF_COST_DOUBLE / 2 || distToInt <= 0.06)
                ) {
                    val minMatchedW = matchedNeutralStates.minOfOrNull { it.weight } ?: bestW
                    val ovRes = if (overallObs.isNotEmpty() && isIsolatedChange) {
                        evaluateOverallTables(
                            deltaS = m * workWeight,
                            deltaW = workWeight,
                            workOnlyDeltaS = m * workWeight,
                        workOnlyDeltaW = workWeight,
                            isEdit = false,
                            subjectDelta = 0.0,
                            subjectMinWPrev = minMatchedW,
                            overallObs = overallObs,
                            isIsolatedChange = true,
                            observedOtherSubjectsCount = observedOtherSubjectsCount,
                            userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                            calibration = calibration,
                            userCalendar = userCalendar,
                            roundingMode = roundingMode,
                            allowOppositeBoundary = allowOppositeBoundary
                        )
                    } else {
                        OverallCheckResult(0.0, emptyList(), false)
                    }
                    val subjCostTerm = if (bestSubjCost < INF_COST_DOUBLE / 2) 0.55 * bestSubjCost else 0.60
                    val normalizedPull = (distToInt / effectiveMaxNeutralDist.coerceAtLeast(0.10)).coerceIn(0.0, 1.5)
                    val cost = COST_NEUTRAL_FLAT_BASE + subjCostTerm + 0.55 * normalizedPull +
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
        val outsidePriorPenalty = when {
            priorPinnedW != null -> COST_PINNED_HISTORY_CONTRADICTION_PENALTY
            priorHistoryUsed -> COST_HISTORY_CONTRADICTION_PENALTY
            else -> 0.08
        }

        // Full untruncated prior states + penalized outside-prior fallback across 1..MAX_SUBJECT_WEIGHT
        val primaryCandidateStates: List<Triple<Int, Int, Double>> = priorStates.map {
            Triple(it.sum, it.weight, (it.negLogPrior - minNegLog).coerceAtLeast(0.0))
        }
        val secondaryFallbackStates: List<Triple<Int, Int, Double>> by lazy {
            val seen = HashSet<Long>(primaryCandidateStates.size * 2)
            for ((s, w, _) in primaryCandidateStates) {
                seen.add((w.toLong() shl 20) or (s.toLong() and 0xFFFFFL))
            }
            fallbackPairs.mapNotNull { (w, s, bPen) ->
                val k = (w.toLong() shl 20) or (s.toLong() and 0xFFFFFL)
                if (k in seen) null
                else Triple(s, w, outsidePriorPenalty + bPen + computeBoundedWeightPrior(w, effectiveAnchorW, isUserAnchored))
            }
        }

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
                val matchedSingleStates = ArrayList<YearStatePair>(16)

                fun evalSingleState(sPrev: Int, wPrev: Int, relPrior: Double) {
                    val sAfter = sPrev + m * workWeight
                    val wAfter = wPrev + workWeight
                    val bndPen = matchesLatticeWithBoundary(
                        sum = sAfter,
                        weight = wAfter,
                        targetScaled100 = afterScaled,
                        mode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    ) ?: return
                    if (matchedSingleStates.size < 24) {
                        matchedSingleStates.add(YearStatePair(sPrev, wPrev))
                    }
                    val exactB = sPrev.toDouble() / wPrev.toDouble()
                    val exactA = sAfter.toDouble() / wAfter.toDouble()
                    var pen = relPrior + bndPen + 12.0 * abs(exactA - ctx.avgAfter)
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

                for ((sPrev, wPrev, relPrior) in primaryCandidateStates) {
                    val before = bestSingleSubjCost
                    evalSingleState(sPrev, wPrev, relPrior)
                    if (bestSingleSubjCost < before) matchedInPrior = true
                }

                if (!matchedInPrior) {
                    for ((sPrev, wPrev, penPrior) in secondaryFallbackStates) {
                        evalSingleState(sPrev, wPrev, penPrior)
                    }
                }

                if (bestSingleSubjCost < INF_COST_DOUBLE / 2) {
                    val minMatchedW = matchedSingleStates.minOfOrNull { it.weight } ?: bestSingleW
                    val ovRes = evaluateOverallTables(
                        deltaS = m * workWeight,
                        deltaW = workWeight,
                        workOnlyDeltaS = m * workWeight,
                        workOnlyDeltaW = workWeight,
                        isEdit = false,
                        subjectDelta = ctx.delta,
                        subjectMinWPrev = minMatchedW,
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        observedOtherSubjectsCount = observedOtherSubjectsCount,
                        userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    val subjMonthRes = evaluateSubjectMonth(
                        ctx = ctx,
                        deltaS = m * workWeight,
                        deltaW = workWeight,
                        workOnlyDeltaS = m * workWeight,
                        workOnlyDeltaW = workWeight,
                        isEdit = false,
                        matchedYearStates = matchedSingleStates,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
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

            // Helper to evaluate a composite delta (dS, dW) across primary states + fallback states
            fun evalCompositeSubjectStates(
                dS: Int,
                dW: Int,
                probePenalty: Double,
                outStates: MutableList<YearStatePair>
            ): Pair<Double, Int> {
                var bestSubj = INF_COST_DOUBLE
                var bestW = modalW

                fun scanList(states: List<Triple<Int, Int, Double>>) {
                    for ((sPrev, wPrev, relPrior) in states) {
                        val wAfter = wPrev + dW
                        if (wAfter <= 0) continue
                        val sAfter = sPrev + dS
                        val bndPen = matchesLatticeWithBoundary(
                            sum = sAfter,
                            weight = wAfter,
                            targetScaled100 = afterScaled,
                            mode = roundingMode,
                            allowOppositeBoundary = allowOppositeBoundary
                        ) ?: continue
                        if (outStates.size < 20) outStates.add(YearStatePair(sPrev, wPrev))
                        val exactA = sAfter.toDouble() / wAfter.toDouble()
                        var pen = relPrior + bndPen + 12.0 * abs(exactA - ctx.avgAfter)
                        if (hasTightProbeB && !probeBefore!!.contains(sPrev.toDouble() / wPrev.toDouble())) {
                            pen += probePenalty
                        }
                        if (hasTightProbeA && !probeAfter!!.contains(exactA)) {
                            pen += probePenalty
                        }
                        if (pen < bestSubj) {
                            bestSubj = pen
                            bestW = wPrev
                        }
                    }
                }

                if (primaryCandidateStates.isNotEmpty()) {
                    scanList(primaryCandidateStates)
                }
                if (bestSubj >= INF_COST_DOUBLE / 2 && secondaryFallbackStates.isNotEmpty()) {
                    scanList(secondaryFallbackStates)
                }
                return bestSubj to bestW
            }

            // --- Hypothesis H2a: Composite Same-Day Extra Mark (m * w + m2 * w2), supports w2 in 1..5 ---
            for (m2 in 5 downTo 2) {
                for (w2 in 1..5) {
                    val dS = m * workWeight + m2 * w2
                    val dW = workWeight + w2
                    val combAvg = dS.toDouble() / dW.toDouble()
                    if (ctx.delta > 0.0 && combAvg <= ctx.avgBefore + 1e-6) continue
                    if (ctx.delta < 0.0 && combAvg >= ctx.avgBefore - 1e-6) continue

                    val matchedStates = ArrayList<YearStatePair>(12)
                    val (bestSubj, bestW) = evalCompositeSubjectStates(dS, dW, 3.5, matchedStates)
                    if (bestSubj >= INF_COST_DOUBLE / 2) continue

                    val minMatchedW = matchedStates.minOfOrNull { it.weight } ?: bestW
                    val ovRes = evaluateOverallTables(
                        deltaS = dS,
                        deltaW = dW,
                        workOnlyDeltaS = m * workWeight,
                        workOnlyDeltaW = workWeight,
                        isEdit = false,
                        subjectDelta = ctx.delta,
                        subjectMinWPrev = minMatchedW,
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        observedOtherSubjectsCount = observedOtherSubjectsCount,
                        userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    val subjMonthRes = evaluateSubjectMonth(
                        ctx = ctx,
                        deltaS = dS,
                        deltaW = dW,
                        workOnlyDeltaS = dS,
                        workOnlyDeltaW = dW,
                        isEdit = false,
                        matchedYearStates = matchedStates,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    val w2Pen = extraMarkWeightPenalty(w2, userExtraSameDayWeights)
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
            // Supports deltaEdit in -12..12 to cover edits/retakes on high-weight (x3, x4) marks
            for (deltaEdit in -12..12) {
                if (deltaEdit == 0) continue
                val dS = m * workWeight + deltaEdit
                val dW = workWeight
                val matchedStates = ArrayList<YearStatePair>(12)
                val (bestSubj, bestW) = evalCompositeSubjectStates(dS, dW, 3.80, matchedStates)
                if (bestSubj >= INF_COST_DOUBLE / 2) continue

                val minMatchedW = matchedStates.minOfOrNull { it.weight } ?: bestW
                val ovRes = evaluateOverallTables(
                    deltaS = dS,
                    deltaW = dW,
                    workOnlyDeltaS = m * workWeight,
                    workOnlyDeltaW = workWeight,
                    isEdit = true,
                    subjectDelta = ctx.delta,
                    subjectMinWPrev = minMatchedW,
                    overallObs = overallObs,
                    isIsolatedChange = isIsolatedChange,
                    observedOtherSubjectsCount = observedOtherSubjectsCount,
                    userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                    calibration = calibration,
                    userCalendar = userCalendar,
                    roundingMode = roundingMode,
                    allowOppositeBoundary = allowOppositeBoundary
                )
                val subjMonthRes = evaluateSubjectMonth(
                    ctx = ctx,
                    deltaS = dS,
                    deltaW = dW,
                    workOnlyDeltaS = m * workWeight,
                    workOnlyDeltaW = workWeight,
                    isEdit = true,
                    matchedYearStates = matchedStates,
                    roundingMode = roundingMode,
                    allowOppositeBoundary = allowOppositeBoundary
                )
                val totalCost = COST_EDIT_BASE + 0.25 * abs(deltaEdit) + bestSubj + ovRes.costDelta + subjMonthRes.first + lagPenalty
                if (bestCell == null || totalCost < bestCell.cost) {
                    val ev = buildList {
                        add(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT)
                        if (subjMonthRes.second) add("Предмет (Мес)")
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
                        overallConfirmed = ovRes.confirmedTables.isNotEmpty() || subjMonthRes.second,
                        pureSingleCost = pureSingleCosts[m] ?: INF_COST_DOUBLE
                    )
                }
            }

            // --- Hypothesis H2c: Work Mark + Deletion of Expired Dot / Old Mark (m*w - mDel*wDel) ---
            // Supports wDel in 1..5 for expired dots on weighted control works
            for (mDel in 2..5) {
                for (wDel in 1..5) {
                    val dS = m * workWeight - mDel * wDel
                    val dW = workWeight - wDel
                    val matchedStates = ArrayList<YearStatePair>(12)
                    val (bestSubj, bestW) = evalCompositeSubjectStates(dS, dW, 3.80, matchedStates)
                    if (bestSubj >= INF_COST_DOUBLE / 2) continue

                    val minMatchedW = matchedStates.minOfOrNull { it.weight } ?: bestW
                    val ovRes = evaluateOverallTables(
                        deltaS = dS,
                        deltaW = dW,
                        workOnlyDeltaS = m * workWeight,
                        workOnlyDeltaW = workWeight,
                        isEdit = true,
                        subjectDelta = ctx.delta,
                        subjectMinWPrev = minMatchedW,
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        observedOtherSubjectsCount = observedOtherSubjectsCount,
                        userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    val subjMonthRes = evaluateSubjectMonth(
                        ctx = ctx,
                        deltaS = dS,
                        deltaW = dW,
                        workOnlyDeltaS = m * workWeight,
                        workOnlyDeltaW = workWeight,
                        isEdit = true,
                        matchedYearStates = matchedStates,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    val delPen = (wDel - 1) * 0.16 + (if (mDel >= 4) 0.35 else 0.0)
                    val totalCost = COST_DELETE_ADD_BASE + delPen + bestSubj + ovRes.costDelta + subjMonthRes.first + lagPenalty
                    if (bestCell == null || totalCost < bestCell.cost) {
                        val ev = buildList {
                            add(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT)
                            if (subjMonthRes.second) add("Предмет (Мес)")
                            addAll(ovRes.confirmedTables)
                        }.distinct()
                        bestCell = OutcomeCell(
                            mark = m,
                            cost = totalCost,
                            kind = HypothesisKind.EDIT_OR_EXTRA,
                            bestWPrev = bestW,
                            extraSummary = if (mDel <= 3) "закрыта точка" else "удалена оценка",
                            evidenceTables = ev,
                            overallContradicted = ovRes.contradicted,
                            overallConfirmed = ovRes.confirmedTables.isNotEmpty() || subjMonthRes.second,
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
                val ovFallback = evaluateOverallTables(
                    deltaS = m * workWeight,
                    deltaW = workWeight,
                    workOnlyDeltaS = m * workWeight,
                    workOnlyDeltaW = workWeight,
                    isEdit = false,
                    subjectDelta = ctx.delta,
                    subjectMinWPrev = modalW,
                    overallObs = overallObs,
                    isIsolatedChange = isIsolatedChange,
                    observedOtherSubjectsCount = observedOtherSubjectsCount,
                    userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                    calibration = calibration,
                    userCalendar = userCalendar,
                    roundingMode = roundingMode,
                    allowOppositeBoundary = allowOppositeBoundary
                )
                val fallbackCost = COST_FALLBACK_BASE + 0.45 * abs(m - expectedMark) +
                    ovFallback.costDelta.coerceAtLeast(0.0) + lagPenalty
                bestCell = OutcomeCell(
                    mark = m,
                    cost = fallbackCost,
                    kind = HypothesisKind.FALLBACK,
                    bestWPrev = modalW,
                    evidenceTables = listOf(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT),
                    overallContradicted = ovFallback.contradicted,
                    pureSingleCost = INF_COST_DOUBLE
                )
            }

            cells[b] = bestCell
        }

        // --- Outcome NONE for a changed student (they got a mark on a DIFFERENT work in same subject) ---
        var noneCost = COST_NONE_CHANGED_BASE
        if (hasUserExtraWork) {
            // Check if the student's shift is explainable purely by the user's extra same-day work(s) without workWeight
            var extraWorkAloneMatches = false
            var extraWorkConfirmedByTables = false
            val distinctExtraWeights = userExtraSameDayWeights.distinct()
            for (wExtra in distinctExtraWeights) {
                for (mExtra in 5 downTo 2) {
                    if (ctx.delta > 0.0 && mExtra <= ctx.avgBefore + 1e-6) continue
                    if (ctx.delta < 0.0 && mExtra >= ctx.avgBefore - 1e-6) continue
                    val matchedExtraStates = ArrayList<YearStatePair>(8)
                    for ((sPrev, wPrev, relPrior) in primaryCandidateStates) {
                        if (relPrior > 3.2) continue
                        val bnd = matchesLatticeWithBoundary(
                            sum = sPrev + mExtra * wExtra,
                            weight = wPrev + wExtra,
                            targetScaled100 = afterScaled,
                            mode = roundingMode,
                            allowOppositeBoundary = allowOppositeBoundary
                        )
                        if (bnd != null) {
                            matchedExtraStates.add(YearStatePair(sPrev, wPrev))
                            if (matchedExtraStates.size >= 8) break
                        }
                    }
                    if (matchedExtraStates.isEmpty()) continue
                    extraWorkAloneMatches = true
                    val ovCheck = evaluateOverallTables(
                        deltaS = mExtra * wExtra,
                        deltaW = wExtra,
                        workOnlyDeltaS = mExtra * wExtra,
                        workOnlyDeltaW = wExtra,
                        isEdit = false,
                        subjectDelta = ctx.delta,
                        subjectMinWPrev = matchedExtraStates.minOf { it.weight },
                        overallObs = overallObs,
                        isIsolatedChange = isIsolatedChange,
                        observedOtherSubjectsCount = observedOtherSubjectsCount,
                        userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    val smCheck = evaluateSubjectMonth(
                        ctx = ctx,
                        deltaS = mExtra * wExtra,
                        deltaW = wExtra,
                        workOnlyDeltaS = mExtra * wExtra,
                        workOnlyDeltaW = wExtra,
                        isEdit = false,
                        matchedYearStates = matchedExtraStates,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    if ((ovCheck.confirmedTables.isNotEmpty() || smCheck.second) && !ovCheck.contradicted) {
                        extraWorkConfirmedByTables = true
                    }
                }
            }
            noneCost = when {
                extraWorkConfirmedByTables -> COST_NONE_CHANGED_USER_EXTRA_CONFIRMED
                extraWorkAloneMatches -> COST_NONE_CHANGED_USER_EXTRA_WORK
                else -> COST_NONE_CHANGED_USER_EXTRA_UNEXPLAINED
            }
        } else if (isIsolatedChange &&
            (overallObs[RatingDeltaPeriod.MONTH]?.changed == true ||
                (ctx.avgBefore30 >= 1.95 && ctx.avgAfter30 >= 1.95 && abs(ctx.avgAfter30 - ctx.avgBefore30) >= DELTA_EPS))
        ) {
            // Check if a single mark of a DIFFERENT weight w' != workWeight matches Subject YEAR + Overall/Subject MONTH!
            var altWeightConfirmed = false
            outer@ for (wAlt in 1..5) {
                if (wAlt == workWeight) continue
                for (mAlt in 5 downTo 2) {
                    if (ctx.delta > 0.0 && mAlt <= ctx.avgBefore) continue
                    if (ctx.delta < 0.0 && mAlt >= ctx.avgBefore) continue
                    val matchedAltStates = ArrayList<YearStatePair>(8)
                    for ((sPrev, wPrev, relPrior) in primaryCandidateStates) {
                        if (relPrior > 3.5) continue
                        if (matchesLatticeWithBoundary(
                                sPrev + mAlt * wAlt, wPrev + wAlt, afterScaled, roundingMode, allowOppositeBoundary
                            ) != null
                        ) {
                            matchedAltStates.add(YearStatePair(sPrev, wPrev))
                            if (matchedAltStates.size >= 8) break
                        }
                    }
                    if (matchedAltStates.isEmpty()) {
                        for ((w, s, _) in fallbackPairs) {
                            if (matchesLatticeWithBoundary(
                                    s + mAlt * wAlt, w + wAlt, afterScaled, roundingMode, allowOppositeBoundary
                                ) != null
                            ) {
                                matchedAltStates.add(YearStatePair(s, w))
                                if (matchedAltStates.size >= 8) break
                            }
                        }
                    }
                    if (matchedAltStates.isEmpty()) continue
                    val ovCheck = evaluateOverallTables(
                        deltaS = mAlt * wAlt,
                        deltaW = wAlt,
                        workOnlyDeltaS = mAlt * wAlt,
                        workOnlyDeltaW = wAlt,
                        isEdit = false,
                        subjectDelta = ctx.delta,
                        subjectMinWPrev = matchedAltStates.minOf { it.weight },
                        overallObs = overallObs,
                        isIsolatedChange = true,
                        observedOtherSubjectsCount = observedOtherSubjectsCount,
                        userOtherSubjectsGradedSameDay = userOtherSubjectsGradedSameDay,
                        calibration = calibration,
                        userCalendar = userCalendar,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    val smCheck = evaluateSubjectMonth(
                        ctx = ctx,
                        deltaS = mAlt * wAlt,
                        deltaW = wAlt,
                        workOnlyDeltaS = mAlt * wAlt,
                        workOnlyDeltaW = wAlt,
                        isEdit = false,
                        matchedYearStates = matchedAltStates,
                        roundingMode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    if ((ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in ovCheck.confirmedTables || smCheck.second) &&
                        !ovCheck.contradicted
                    ) {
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

    private fun extraMarkWeightPenalty(w2: Int, userExtraSameDayWeights: List<Int>): Double {
        if (w2 in userExtraSameDayWeights) return 0.0
        val base = (w2 - 1) * 0.35
        return if (w2 >= 4) base + 0.55 else base
    }

    // ==================== Overall (MONTH / SEMESTER / YEAR) & Subject MONTH Cross-Check ====================

    private fun evaluateOverallTables(
        deltaS: Int,
        deltaW: Int,
        workOnlyDeltaS: Int,
        workOnlyDeltaW: Int,
        isEdit: Boolean,
        subjectDelta: Double?,
        subjectMinWPrev: Int,
        overallObs: Map<RatingDeltaPeriod, OverallPairObs>,
        isIsolatedChange: Boolean,
        observedOtherSubjectsCount: Int,
        userOtherSubjectsGradedSameDay: Int,
        calibration: OverallFormulaCalibration,
        userCalendar: UserWorkWeightCalendar,
        roundingMode: AverageRoundingMode,
        allowOppositeBoundary: Boolean
    ): OverallCheckResult {
        if (overallObs.isEmpty()) return OverallCheckResult(0.0, emptyList(), false)

        val chosenByPeriod = LinkedHashMap<RatingDeltaPeriod, OverallCheckResult>(3)

        for (period in listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.YEAR)) {
            val obs = overallObs[period] ?: continue
            // For edits/deletions of old (>30d) marks/dots while adding today's work, Overall MONTH
            // only sees today's new work (workOnlyDeltaS, workOnlyDeltaW) when the edited/deleted mark is outside the 30d window!
            val primaryEval = evaluateSingleOverallTable(
                deltaS = deltaS,
                deltaW = deltaW,
                obs = obs,
                subjectDelta = subjectDelta,
                subjectMinWPrev = subjectMinWPrev,
                isIsolatedChange = isIsolatedChange,
                calibration = calibration,
                userCalendar = userCalendar,
                roundingMode = roundingMode,
                allowOppositeBoundary = allowOppositeBoundary
            )
            var chosen = if (isEdit && period == RatingDeltaPeriod.MONTH &&
                (workOnlyDeltaS != deltaS || workOnlyDeltaW != deltaW) && workOnlyDeltaW > 0
            ) {
                val oldEditEval = evaluateSingleOverallTable(
                    deltaS = workOnlyDeltaS,
                    deltaW = workOnlyDeltaW,
                    obs = obs,
                    subjectDelta = subjectDelta,
                    subjectMinWPrev = subjectMinWPrev,
                    isIsolatedChange = isIsolatedChange,
                    calibration = calibration,
                    userCalendar = userCalendar,
                    roundingMode = roundingMode,
                    allowOppositeBoundary = allowOppositeBoundary
                )
                if (oldEditEval.costDelta + 0.15 < primaryEval.costDelta) {
                    oldEditEval.copy(costDelta = oldEditEval.costDelta + 0.15)
                } else {
                    primaryEval
                }
            } else {
                primaryEval
            }

            // Soften positive mismatch penalty if beforeSnap was 1-2 days prior to dateBefore
            if (!obs.exactBeforeDateMatched && chosen.costDelta > 0.0) {
                chosen = chosen.copy(costDelta = chosen.costDelta * 0.55, contradicted = false)
            }
            chosenByPeriod[period] = chosen
        }

        // Rolling 30-day window expiration reconciliation:
        // If Overall YEAR or SEMESTER (which never suffer 30-day expiration) confirms (deltaS, deltaW),
        // then an Overall MONTH disagreement is explained by an old mark rolling out of the 30-day window!
        val monthRes = chosenByPeriod[RatingDeltaPeriod.MONTH]
        val semRes = chosenByPeriod[RatingDeltaPeriod.SEMESTER]
        val yearRes = chosenByPeriod[RatingDeltaPeriod.YEAR]
        val nonRollingConfirmed = ((semRes != null && semRes.confirmedTables.isNotEmpty() && !semRes.contradicted) ||
            (yearRes != null && yearRes.confirmedTables.isNotEmpty() && !yearRes.contradicted)) &&
            (semRes?.contradicted != true) && (yearRes?.contradicted != true)
        if (monthRes != null && monthRes.costDelta > 0.0 && nonRollingConfirmed) {
            chosenByPeriod[RatingDeltaPeriod.MONTH] = monthRes.copy(
                costDelta = minOf(monthRes.costDelta, ROLLING_MONTH_EXPIRATION_CAP),
                contradicted = false
            )
        }

        var totalCostDelta = 0.0
        val confirmed = ArrayList<String>(3)
        var anyContradicted = false
        for (res in chosenByPeriod.values) {
            totalCostDelta += res.costDelta
            if (res.confirmedTables.isNotEmpty()) confirmed.addAll(res.confirmedTables)
            if (res.contradicted) anyContradicted = true
        }

        // Bayesian unobserved-other-subject mixture cap:
        // When not all ~12-16 subjects have snapshots on (dateBefore, dateAfter), a single unobserved mark
        // in another subject shifts MONTH, SEMESTER, and YEAR simultaneously (correlated event, not 3 independent ones!).
        if (isIsolatedChange && totalCostDelta > 0.0) {
            val activeSubjs = maxOf(calibration.activeSubjectsCount, 8)
            val fullOtherCoverageThreshold = maxOf(6, activeSubjs - 2)
            if (userOtherSubjectsGradedSameDay > 0 && observedOtherSubjectsCount < activeSubjs - 1) {
                totalCostDelta = minOf(totalCostDelta, USER_GRADED_OTHER_SUBJECT_OVERALL_CAP)
                anyContradicted = false
            } else if (observedOtherSubjectsCount < fullOtherCoverageThreshold) {
                totalCostDelta = minOf(totalCostDelta, UNOBSERVED_OTHER_SUBJECT_OVERALL_CAP)
            }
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
        subjectMinWPrev: Int,
        isIsolatedChange: Boolean,
        calibration: OverallFormulaCalibration,
        userCalendar: UserWorkWeightCalendar,
        roundingMode: AverageRoundingMode,
        allowOppositeBoundary: Boolean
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
            val scale = abs(deltaW).coerceAtLeast(1).toDouble()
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
        val baseCenterN = calWeight.takeIf { it > 0 } ?: when (obs.period) {
            RatingDeltaPeriod.MONTH -> 10
            RatingDeltaPeriod.SEMESTER -> 28
            RatingDeltaPeriod.YEAR -> 65
        }
        val centerN = when (obs.period) {
            RatingDeltaPeriod.YEAR -> maxOf(baseCenterN, (subjectMinWPrev * 3).coerceAtMost(360))
            RatingDeltaPeriod.SEMESTER -> maxOf(baseCenterN, subjectMinWPrev)
            RatingDeltaPeriod.MONTH -> baseCenterN
        }
        val (minN, maxN) = when (obs.period) {
            RatingDeltaPeriod.MONTH -> 1 to maxOf((centerN * 2.6).toInt(), 60).coerceAtMost(140)
            RatingDeltaPeriod.SEMESTER -> 2 to maxOf((centerN * 2.3).toInt(), 110).coerceAtMost(280)
            RatingDeltaPeriod.YEAR -> maxOf(4, subjectMinWPrev) to maxOf((centerN * 2.3).toInt(), 200).coerceAtMost(550)
        }

        val beforeScaled = ClassmateRatingDeltaStore.scaled100(obs.beforeAvg, roundingMode)
        val afterScaled = ClassmateRatingDeltaStore.scaled100(obs.afterAvg, roundingMode)

        var bestMetric = Double.POSITIVE_INFINITY
        var bestBndPen = 0.0
        var matchedExact = false
        var minResid = Double.POSITIVE_INFINITY

        for (w in minN..maxN) {
            val wAfter = w + deltaW
            if (wAfter <= 0) continue
            val sMin = maxOf(2 * w, floor((obs.beforeAvg - 0.006) * w).toInt())
            val sMax = minOf(5 * w, ceil((obs.beforeAvg + 0.006) * w).toInt())
            var anyLatticeBefore = false
            for (s in sMin..sMax) {
                val bPen = matchesLatticeWithBoundary(
                    sum = s,
                    weight = w,
                    targetScaled100 = beforeScaled,
                    mode = roundingMode,
                    allowOppositeBoundary = allowOppositeBoundary
                ) ?: continue
                anyLatticeBefore = true
                val sAfter = s + deltaS
                val rawAfter = sAfter.toDouble() / wAfter.toDouble()
                val resid = abs(rawAfter - obs.afterAvg)
                if (resid < minResid) minResid = resid
                val aPen = matchesLatticeWithBoundary(
                    sum = sAfter,
                    weight = wAfter,
                    targetScaled100 = afterScaled,
                    mode = roundingMode,
                    allowOppositeBoundary = allowOppositeBoundary
                )
                if (aPen != null) {
                    val relDist = abs(w - centerN).toDouble() / centerN.toDouble().coerceAtLeast(4.0) +
                        0.5 * (bPen + aPen)
                    if (relDist < bestMetric) {
                        bestMetric = relDist
                        bestBndPen = bPen + aPen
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
                val bonus = if (obs.changed && bestMetric <= 0.9) -0.25 * imp + bestBndPen else 0.0
                return OverallCheckResult(
                    costDelta = bonus,
                    confirmedTables = if (obs.changed && bestMetric <= 0.9) listOf(evName) else emptyList(),
                    contradicted = false
                )
            }
            return if (obs.changed) {
                val bonus = -1.25 * imp + bestMetric.coerceAtMost(1.6) * 0.45 * imp + bestBndPen
                OverallCheckResult(
                    costDelta = bonus,
                    confirmedTables = if (bestMetric <= 1.35) listOf(evName) else emptyList(),
                    contradicted = false
                )
            } else {
                OverallCheckResult(
                    costDelta = bestMetric.coerceAtMost(1.5) * 0.18 * imp + bestBndPen,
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
        workOnlyDeltaS: Int,
        workOnlyDeltaW: Int,
        isEdit: Boolean,
        matchedYearStates: List<YearStatePair>,
        roundingMode: AverageRoundingMode,
        allowOppositeBoundary: Boolean
    ): Pair<Double, Boolean> {
        if (ctx.avgBefore30 < 1.95 || ctx.avgAfter30 < 1.95) return 0.0 to false
        val d30 = round2(ctx.avgAfter30 - ctx.avgBefore30, roundingMode)
        val isChanged30 = abs(d30) >= DELTA_EPS

        val beforeScaled = ClassmateRatingDeltaStore.scaled100(ctx.avgBefore30, roundingMode)
        val afterScaled = ClassmateRatingDeltaStore.scaled100(ctx.avgAfter30, roundingMode)

        val maxYearW = if (matchedYearStates.isNotEmpty()) {
            matchedYearStates.maxOf { it.weight }
        } else {
            MAX_SUBJECT_MONTH_WEIGHT
        }
        val maxW30 = minOf(maxYearW, MAX_SUBJECT_MONTH_WEIGHT).coerceAtLeast(1)

        fun findCoupledMonthMatch(effDeltaS: Int, effDeltaW: Int): Double? {
            var bestPen: Double? = null
            for (w in 1..maxW30) {
                val wAfter = w + effDeltaW
                if (wAfter <= 0) continue
                val sMin = maxOf(2 * w, floor((ctx.avgBefore30 - 0.006) * w).toInt())
                val sMax = minOf(5 * w, ceil((ctx.avgBefore30 + 0.006) * w).toInt())
                for (s in sMin..sMax) {
                    val bPen = matchesLatticeWithBoundary(
                        sum = s,
                        weight = w,
                        targetScaled100 = beforeScaled,
                        mode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    ) ?: continue
                    // Exact Year-vs-Month algebraic coupling: W_old = W_year - W_month >= 0 and S_old in [2*W_old..5*W_old]
                    if (matchedYearStates.isNotEmpty()) {
                        val compatibleWithYear = matchedYearStates.any { (sY, wY) ->
                            val wOld = wY - w
                            val sOld = sY - s
                            wOld >= 0 && sOld >= 2 * wOld && sOld <= 5 * wOld
                        }
                        if (!compatibleWithYear) continue
                    }
                    val aPen = matchesLatticeWithBoundary(
                        sum = s + effDeltaS,
                        weight = wAfter,
                        targetScaled100 = afterScaled,
                        mode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    ) ?: continue
                    val totalPen = bPen + aPen
                    if (bestPen == null || totalPen < bestPen!!) {
                        bestPen = totalPen
                        if (totalPen <= 1e-9) return 0.0
                    }
                }
            }
            return bestPen
        }

        var matchPen = findCoupledMonthMatch(deltaS, deltaW)
        if (isEdit && (workOnlyDeltaS != deltaS || workOnlyDeltaW != deltaW) && workOnlyDeltaW > 0) {
            val oldEditPen = findCoupledMonthMatch(workOnlyDeltaS, workOnlyDeltaW)?.let { it + 0.15 }
            if (oldEditPen != null && (matchPen == null || oldEditPen < matchPen!!)) {
                matchPen = oldEditPen
            }
        }

        if (isChanged30) {
            if (matchPen != null) {
                return (-1.65 + matchPen!!) to true
            }
            val scale = abs(deltaW).coerceAtLeast(1).toDouble()
            val netPull = deltaS.toDouble() - ctx.avgBefore30 * deltaW.toDouble()
            val contradictsDir = (d30 > 0.0 && netPull < -0.15 * scale) || (d30 < 0.0 && netPull > 0.15 * scale)
            val hasOldMarksForRollOff = matchedYearStates.isEmpty() || matchedYearStates.any { it.weight > 1 }
            return when {
                contradictsDir -> (if (hasOldMarksForRollOff) 2.10 else 2.80) to false
                else -> 0.65 to false
            }
        } else {
            // Flat 30-day Subject MONTH (|d30| < DELTA_EPS)
            if (matchPen != null) {
                val isExtremePin = ctx.avgBefore30 >= 4.95 || ctx.avgBefore30 <= 2.05
                val bonus = if (isExtremePin) -0.65 else -0.10
                return (bonus + matchPen!!) to isExtremePin
            }
            val impossibleExtreme = (ctx.avgBefore30 >= 4.99 && deltaW > 0 && deltaS < 5 * deltaW) ||
                (ctx.avgBefore30 <= 2.01 && deltaW > 0 && deltaS > 2 * deltaW)
            return (if (impossibleExtreme) 2.40 else 0.65) to false
        }
    }

    // ==================== Exact Lattice Boundary & Bounded Weight Prior Helpers ====================

    private fun oppositeRoundingMode(mode: AverageRoundingMode): AverageRoundingMode = when (mode) {
        AverageRoundingMode.HALF_UP -> AverageRoundingMode.HALF_EVEN
        AverageRoundingMode.HALF_EVEN -> AverageRoundingMode.HALF_UP
    }

    /**
     * Checks exact integer rational lattice membership for `targetScaled100 / 100.0`:
     * - Returns `0.0` when `(sum, weight)` strictly matches `mode`.
     * - When `allowOppositeBoundary == true` (rounding mode not strictly disambiguated), accepts
     *   exact `.xx5` half-cent midpoints `200*S == (2*A ± 1)*W` valid under the opposite mode
     *   (`HALF_EVEN` vs `HALF_UP`) with `BOUNDARY_TIE_PENALTY` (`0.08` nats).
     * - Returns `null` otherwise.
     */
    private fun matchesLatticeWithBoundary(
        sum: Int,
        weight: Int,
        targetScaled100: Int,
        mode: AverageRoundingMode,
        allowOppositeBoundary: Boolean
    ): Double? {
        if (ClassmateRatingDeltaStore.matchesLatticeExact(sum, weight, targetScaled100, mode)) {
            return 0.0
        }
        if (allowOppositeBoundary &&
            ClassmateRatingDeltaStore.matchesLatticeExact(sum, weight, targetScaled100, oppositeRoundingMode(mode))
        ) {
            return BOUNDARY_TIE_PENALTY
        }
        return null
    }

    private fun findLatticePairsWithBoundary(
        targetAvg: Double,
        range: IntRange,
        roundingMode: AverageRoundingMode,
        allowOppositeBoundary: Boolean
    ): List<Triple<Int, Int, Double>> {
        if (!targetAvg.isFinite() || targetAvg < 1.95 || targetAvg > 5.05) return emptyList()
        val roundedTarget = round2(targetAvg, roundingMode)
        if (roundedTarget < 2.0 || roundedTarget > 5.0) return emptyList()
        val targetScaled = ClassmateRatingDeltaStore.scaled100(roundedTarget, roundingMode)
        val minN = range.first.coerceAtLeast(1)
        val maxN = range.last.coerceAtLeast(minN)
        val out = ArrayList<Triple<Int, Int, Double>>((maxN - minN + 1) * 2)
        for (n in minN..maxN) {
            val sMin = maxOf(2 * n, floor((roundedTarget - 0.006) * n).toInt())
            val sMax = minOf(5 * n, ceil((roundedTarget + 0.006) * n).toInt())
            for (s in sMin..sMax) {
                val bPen = matchesLatticeWithBoundary(
                    sum = s,
                    weight = n,
                    targetScaled100 = targetScaled,
                    mode = roundingMode,
                    allowOppositeBoundary = allowOppositeBoundary
                ) ?: continue
                out.add(Triple(n, s, bPen))
            }
        }
        return out
    }

    private fun computeBoundedWeightPrior(
        weight: Int,
        anchorW: Int,
        isUserAnchored: Boolean
    ): Double {
        if (anchorW > 0) {
            val strength = if (isUserAnchored) 0.55 else 0.36
            val sigma = maxOf(2.5, anchorW * 0.28)
            val z = abs(weight - anchorW).toDouble() / sigma
            val raw = if (z <= 1.8) {
                strength * 0.5 * z * z
            } else {
                strength * (1.62 + 1.15 * ln(1.0 + (z - 1.8)))
            }
            return raw.coerceAtMost(2.20)
        }
        return (0.38 * ln(1.0 + abs(weight - 8).toDouble() / 6.0)).coerceAtMost(1.35)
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
        staggeredWindows: List<StaggeredTransitionWindow>,
        roundingMode: AverageRoundingMode?
    ): List<ClassmateRatingSnapshot> {
        val byKey = LinkedHashMap<Triple<String, RatingDeltaPeriod, String>, ClassmateRatingSnapshot>(baseSnapshots.size + 12)
        for (snap in baseSnapshots) {
            val normKey = ClassmateRatingDeltaStore.normalizeSubjectKey(snap.subjectKey)
            val cleanD = snap.dateIso.substringBefore("T").trim().take(10)
            if (cleanD.length == 10 && snap.entries.isNotEmpty()) {
                val normEntries = if (roundingMode != null) {
                    snap.entries.map { e ->
                        if (e.averageMark.isFinite() && e.averageMark > 0.0) {
                            e.copy(averageMark = round2(e.averageMark, roundingMode))
                        } else {
                            e
                        }
                    }
                } else {
                    snap.entries
                }
                byKey[Triple(cleanD, snap.period, normKey)] = snap.copy(
                    dateIso = cleanD,
                    subjectKey = normKey,
                    entries = normEntries
                )
            }
        }

        fun buildModeAwareSnapshot(
            period: RatingDeltaPeriod,
            subjectKey: String,
            ranks: List<AcademicClassRankItem>,
            cleanD: String
        ): ClassmateRatingSnapshot? {
            val normSubj = ClassmateRatingDeltaStore.normalizeSubjectKey(subjectKey)
            val entries = ranks.mapNotNull { item ->
                val rawAvg = if (period == RatingDeltaPeriod.MONTH && item.averageMark30 > 0.0) {
                    item.averageMark30
                } else {
                    item.averageMark
                }
                val place = if (period == RatingDeltaPeriod.MONTH && item.rankPlace30 > 0) {
                    item.rankPlace30
                } else {
                    item.rankPlace
                }
                if (!rawAvg.isFinite() || rawAvg <= 0.0) return@mapNotNull null
                val finalAvg = if (roundingMode != null) round2(rawAvg, roundingMode) else rawAvg
                ClassmateRatingSnapshotEntry(
                    personId = item.personId.trim(),
                    displayName = item.displayName.trim(),
                    averageMark = finalAvg,
                    rankPlace = place.coerceAtLeast(0),
                    isCurrentUser = item.isCurrentUser,
                    profileId = item.profileId
                )
            }
            if (entries.isEmpty()) return null
            return ClassmateRatingSnapshot(
                dateIso = cleanD,
                period = period,
                subjectKey = normSubj,
                entries = entries
            )
        }

        fun mergeRanks(dateIso: String, subjectKey: String, ranks: List<AcademicClassRankItem>) {
            val cleanD = dateIso.substringBefore("T").trim().take(10)
            if (cleanD.length != 10 || ranks.isEmpty()) return
            val normSubj = ClassmateRatingDeltaStore.normalizeSubjectKey(subjectKey)
            buildModeAwareSnapshot(
                period = RatingDeltaPeriod.YEAR,
                subjectKey = normSubj,
                ranks = ranks,
                cleanD = cleanD
            )?.let { snap ->
                val k = Triple(cleanD, RatingDeltaPeriod.YEAR, normSubj)
                val existing = byKey[k]
                if (existing == null || snap.entries.size >= existing.entries.size) {
                    byKey[k] = snap
                }
            }
            val monthRanks = ranks.filter { it.averageMark30 > 0.0 }
            if (monthRanks.isNotEmpty()) {
                buildModeAwareSnapshot(
                    period = RatingDeltaPeriod.MONTH,
                    subjectKey = normSubj,
                    ranks = monthRanks,
                    cleanD = cleanD
                )?.let { snap ->
                    val k = Triple(cleanD, RatingDeltaPeriod.MONTH, normSubj)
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

    private fun markEffectiveDate(m: MarkItem): String {
        val d = m.date.substringBefore("T").trim().take(10)
        if (d.length == 10) return d
        return m.createdAt.orEmpty().substringBefore("T").trim().take(10)
    }

    private fun markCreatedDate(m: MarkItem): String =
        m.createdAt.orEmpty().substringBefore("T").trim().take(10)

    private fun scopeSubjectSummariesUpToDate(
        subjectSummaries: List<SubjectSummary>,
        cutoffDateIso: String
    ): List<SubjectSummary> {
        if (subjectSummaries.isEmpty() || cutoffDateIso.length != 10) return subjectSummaries
        return subjectSummaries.map { subj ->
            val filteredMarks = subj.marks.filter { m ->
                val eff = markEffectiveDate(m)
                val cre = markCreatedDate(m)
                (eff.isBlank() || eff <= cutoffDateIso) &&
                    (cre.length != 10 || cre <= cutoffDateIso)
            }
            val filteredPeriods = subj.periods.map { p ->
                if (p.marks.isEmpty()) p
                else p.copy(
                    marks = p.marks.filter { m ->
                        val eff = markEffectiveDate(m)
                        val cre = markCreatedDate(m)
                        (eff.isBlank() || eff <= cutoffDateIso) &&
                            (cre.length != 10 || cre <= cutoffDateIso)
                    }
                )
            }
            subj.copy(marks = filteredMarks, periods = filteredPeriods)
        }
    }

    private fun scopeSubjectSummariesBeforeWork(
        subjectSummaries: List<SubjectSummary>,
        dateBefore: String,
        workDate: String,
        targetSubjectKey: String,
        subjectId: Long,
        workWeight: Int,
        myMark: Int?
    ): List<SubjectSummary> {
        if (subjectSummaries.isEmpty() || dateBefore.length != 10) return subjectSummaries
        val targetDates = setOf(workDate, dateBefore).filter { it.length == 10 }.toSet()
        return subjectSummaries.map { subj ->
            val isTarget = (subjectId > 0L && subj.subjectId == subjectId) ||
                (subj.subjectId > 0L && ClassmateRatingDeltaStore.subjectKeyFor(subj.subjectId) == targetSubjectKey)
            var skippedWork = false
            fun keepBefore(m: MarkItem): Boolean {
                val eff = markEffectiveDate(m)
                val cre = markCreatedDate(m)
                if (cre.length == 10 && cre >= dateBefore) return false
                if (eff.length == 10 && eff > dateBefore) return false
                if (eff == dateBefore) return false
                if (isTarget && !skippedWork && eff in targetDates) {
                    val mw = m.weight.roundToInt().coerceIn(1, maxOf(5, workWeight))
                    if (mw == workWeight && (myMark == null || m.effectiveValue == myMark)) {
                        skippedWork = true
                        return false
                    }
                }
                return true
            }
            val filteredMarks = subj.marks.filter { keepBefore(it) }
            var skippedPeriodWork = false
            val filteredPeriods = subj.periods.map { p ->
                if (p.marks.isEmpty()) p
                else p.copy(
                    marks = p.marks.filter { m ->
                        val eff = markEffectiveDate(m)
                        val cre = markCreatedDate(m)
                        if (cre.length == 10 && cre >= dateBefore) false
                        else if (eff.length == 10 && eff >= dateBefore) false
                        else if (isTarget && !skippedPeriodWork && eff in targetDates &&
                            m.weight.roundToInt().coerceIn(1, maxOf(5, workWeight)) == workWeight &&
                            (myMark == null || m.effectiveValue == myMark)
                        ) {
                            skippedPeriodWork = true
                            false
                        } else {
                            true
                        }
                    }
                )
            }
            subj.copy(marks = filteredMarks, periods = filteredPeriods)
        }
    }

    private fun countUserOtherSubjectsGradedOnDates(
        subjectSummaries: List<SubjectSummary>,
        subjectId: Long,
        targetSubjectKey: String,
        workDate: String,
        dateBefore: String,
        dateAfter: String
    ): Int {
        if (subjectSummaries.isEmpty()) return 0
        val targetDates = setOf(workDate, dateBefore).filter { it.length == 10 }.toSet()
        if (targetDates.isEmpty()) return 0
        var count = 0
        for (subj in subjectSummaries) {
            val isTarget = (subjectId > 0L && subj.subjectId == subjectId) ||
                (subj.subjectId > 0L && ClassmateRatingDeltaStore.subjectKeyFor(subj.subjectId) == targetSubjectKey)
            if (isTarget) continue
            val hasSameDay = subj.marks.any { m ->
                (!m.isPoint || m.isPointExpired) && m.effectiveValue in 2..5 && (
                    markEffectiveDate(m) in targetDates ||
                        markCreatedDate(m) in targetDates ||
                        (dateBefore.length == 10 && dateAfter.length == 10 &&
                            markCreatedDate(m).let { it.length == 10 && it in dateBefore..dateAfter })
                    )
            }
            if (hasSameDay) count++
        }
        return count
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
        val scopedSnaps = if (referenceDateIso.length == 10) {
            unifiedSnapshots.filter { it.dateIso <= referenceDateIso }.ifEmpty { unifiedSnapshots }
        } else {
            unifiedSnapshots
        }
        var chosenCalibDate = referenceDateIso
        val userOverallByPeriod = LinkedHashMap<RatingDeltaPeriod, Double>()
        for (p in RatingDeltaPeriod.entries) {
            val latest = scopedSnaps
                .filter { it.period == p && it.subjectKey == ClassmateRatingDeltaStore.SUBJECT_KEY_ALL }
                .maxByOrNull { it.dateIso }
            val me = latest?.entries?.firstOrNull { it.isCurrentUser }
            if (me != null && me.averageMark in 1.95..5.05) {
                userOverallByPeriod[p] = me.averageMark
                if (latest.dateIso.length == 10) chosenCalibDate = latest.dateIso
            }
        }
        val userSubjReported = LinkedHashMap<String, Double>()
        scopedSnaps
            .filter { it.period == RatingDeltaPeriod.YEAR && it.subjectKey != ClassmateRatingDeltaStore.SUBJECT_KEY_ALL }
            .groupBy { it.subjectKey }
            .forEach { (sKey, snaps) ->
                val latest = snaps.maxByOrNull { it.dateIso }
                val me = latest?.entries?.firstOrNull { it.isCurrentUser }
                if (me != null && me.averageMark in 1.95..5.05) {
                    userSubjReported[sKey] = me.averageMark
                    if (userOverallByPeriod.isEmpty() && latest.dateIso.length == 10) {
                        chosenCalibDate = latest.dateIso
                    }
                }
            }
        val effectiveCalibDate = chosenCalibDate.ifBlank { ClassmateRatingDeltaStore.todayIso() }
        val scopedSummaries = scopeSubjectSummariesUpToDate(subjectSummaries, effectiveCalibDate)
        return ClassmateRatingDeltaStore.calibrateOverallFormula(
            subjectSummaries = scopedSummaries,
            userOverallAvgByPeriod = userOverallByPeriod,
            todayIso = effectiveCalibDate,
            userSubjectReportedAvgByKey = userSubjReported
        )
    }

    private fun resolveRoundingCalibration(
        baseCalibration: OverallFormulaCalibration,
        unifiedSnapshots: List<ClassmateRatingSnapshot>,
        subjectSummaries: List<SubjectSummary>,
        targetSubjectKey: String,
        workDate: String,
        dateBefore: String,
        dateAfter: String,
        workWeight: Int,
        myMark: Int?,
        ranksBefore: List<AcademicClassRankItem>,
        ranksAfter: List<AcademicClassRankItem>
    ): RoundingCalibrationDecision {
        // 1) Check if the user's own exact marks strictly distinguish HALF_UP vs HALF_EVEN
        if (subjectSummaries.isNotEmpty()) {
            fun evalUserJournalErrorForMode(mode: AverageRoundingMode): Pair<Double, Int> {
                var err = 0.0
                var count = 0
                // Check at dateAfter
                if (dateAfter.length == 10) {
                    val afterSummaries = scopeSubjectSummariesUpToDate(subjectSummaries, dateAfter)
                    for (subj in afterSummaries) {
                        val valid = subj.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
                        if (valid.isEmpty() || valid.any { abs(it.weight - round(it.weight)) >= 1e-6 }) continue
                        val sKey = if (subj.subjectId > 0L) ClassmateRatingDeltaStore.subjectKeyFor(subj.subjectId) else ""
                        val snapEntry = unifiedSnapshots
                            .firstOrNull { it.period == RatingDeltaPeriod.YEAR && it.subjectKey == sKey && it.dateIso == dateAfter }
                            ?.entries?.firstOrNull { it.isCurrentUser }
                        val observed = snapEntry?.averageMark?.takeIf { it in 1.95..5.05 } ?: continue
                        val s = valid.sumOf { it.effectiveValue * it.weight.roundToInt().coerceAtLeast(1) }
                        val w = valid.sumOf { it.weight.roundToInt().coerceAtLeast(1) }
                        if (w <= 0) continue
                        val pred = ClassmateRatingDeltaStore.round2Fraction(s, w, mode)
                        err += abs(pred - round2(observed, mode))
                        count++
                    }
                }
                // Check at dateBefore (prior to work)
                if (dateBefore.length == 10) {
                    val beforeSummaries = scopeSubjectSummariesBeforeWork(
                        subjectSummaries = subjectSummaries,
                        dateBefore = dateBefore,
                        workDate = workDate,
                        targetSubjectKey = targetSubjectKey,
                        subjectId = 0L,
                        workWeight = workWeight,
                        myMark = myMark
                    )
                    for (subj in beforeSummaries) {
                        val valid = subj.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
                        if (valid.isEmpty() || valid.any { abs(it.weight - round(it.weight)) >= 1e-6 }) continue
                        val sKey = if (subj.subjectId > 0L) ClassmateRatingDeltaStore.subjectKeyFor(subj.subjectId) else ""
                        val snapEntry = unifiedSnapshots
                            .firstOrNull { it.period == RatingDeltaPeriod.YEAR && it.subjectKey == sKey && it.dateIso == dateBefore }
                            ?.entries?.firstOrNull { it.isCurrentUser }
                        val observed = snapEntry?.averageMark?.takeIf { it in 1.95..5.05 } ?: continue
                        val s = valid.sumOf { it.effectiveValue * it.weight.roundToInt().coerceAtLeast(1) }
                        val w = valid.sumOf { it.weight.roundToInt().coerceAtLeast(1) }
                        if (w <= 0) continue
                        val pred = ClassmateRatingDeltaStore.round2Fraction(s, w, mode)
                        err += abs(pred - round2(observed, mode))
                        count++
                    }
                }
                return err to count
            }

            val (errUp, cntUp) = evalUserJournalErrorForMode(AverageRoundingMode.HALF_UP)
            val (errEven, cntEven) = evalUserJournalErrorForMode(AverageRoundingMode.HALF_EVEN)
            if (cntUp > 0 && cntEven > 0 && abs(errUp - errEven) > 1e-6) {
                val winner = if (errEven < errUp) AverageRoundingMode.HALF_EVEN else AverageRoundingMode.HALF_UP
                return RoundingCalibrationDecision(mode = winner, isConfirmed = true)
            }
        }

        // 2) Inspect class transitions on target subject for exclusive .xx5 (8 | W) single-mark fits
        var halfUpExclusive = 0
        var halfEvenExclusive = 0

        fun testTransitionModes(avgB: Double, avgA: Double, candidateWeights: IntRange) {
            if (!avgB.isFinite() || !avgA.isFinite() || avgB < 1.95 || avgA < 1.95) return
            val rBUp = round2(avgB, AverageRoundingMode.HALF_UP)
            val rAUp = round2(avgA, AverageRoundingMode.HALF_UP)
            val rBEven = round2(avgB, AverageRoundingMode.HALF_EVEN)
            val rAEven = round2(avgA, AverageRoundingMode.HALF_EVEN)
            if (abs(rAUp - rBUp) < DELTA_EPS && abs(rAEven - rBEven) < DELTA_EPS) return

            fun hasExactSingleAtSmallOrMidW(mode: AverageRoundingMode, bVal: Double, aVal: Double): Boolean {
                val bScaled = ClassmateRatingDeltaStore.scaled100(bVal, mode)
                val aScaled = ClassmateRatingDeltaStore.scaled100(aVal, mode)
                val d = aVal - bVal
                if (abs(d) < DELTA_EPS) return false
                for (wPrev in 1..48) {
                    val sMin = maxOf(2 * wPrev, floor((bVal - 0.006) * wPrev).toInt())
                    val sMax = minOf(5 * wPrev, ceil((bVal + 0.006) * wPrev).toInt())
                    for (sPrev in sMin..sMax) {
                        if (!ClassmateRatingDeltaStore.matchesLatticeExact(sPrev, wPrev, bScaled, mode)) continue
                        for (dw in candidateWeights) {
                            for (m in 2..5) {
                                if (d > 0.0 && m <= bVal + 1e-6) continue
                                if (d < 0.0 && m >= bVal - 1e-6) continue
                                if (ClassmateRatingDeltaStore.matchesLatticeExact(sPrev + m * dw, wPrev + dw, aScaled, mode)) {
                                    return true
                                }
                            }
                        }
                    }
                }
                return false
            }

            val fitsUp = hasExactSingleAtSmallOrMidW(AverageRoundingMode.HALF_UP, rBUp, rAUp)
            val fitsEven = hasExactSingleAtSmallOrMidW(AverageRoundingMode.HALF_EVEN, rBEven, rAEven)
            if (fitsUp && !fitsEven) halfUpExclusive++
            if (fitsEven && !fitsUp) halfEvenExclusive++
        }

        // Current work transitions (known exact workWeight)
        val afterMap = ranksAfter.associateBy {
            when {
                it.personId.isNotBlank() -> "pid:${it.personId.trim().lowercase(Locale.ROOT)}"
                it.profileId > 0L -> "prof:${it.profileId}"
                else -> "name:${it.displayName.trim().lowercase(Locale.ROOT)}"
            }
        }
        for (bItem in ranksBefore) {
            val k = when {
                bItem.personId.isNotBlank() -> "pid:${bItem.personId.trim().lowercase(Locale.ROOT)}"
                bItem.profileId > 0L -> "prof:${bItem.profileId}"
                else -> "name:${bItem.displayName.trim().lowercase(Locale.ROOT)}"
            }
            val aItem = afterMap[k] ?: continue
            testTransitionModes(bItem.averageMark, aItem.averageMark, workWeight..workWeight)
        }

        // Continuous historical transitions in targetSubjectKey
        val subjHistory = unifiedSnapshots
            .filter {
                it.period == RatingDeltaPeriod.YEAR &&
                    ClassmateRatingDeltaStore.normalizeSubjectKey(it.subjectKey) == targetSubjectKey &&
                    (dateBefore.length != 10 || it.dateIso <= dateBefore)
            }
            .sortedBy { it.dateIso }
        for (idx in 1 until subjHistory.size) {
            val prevSnap = subjHistory[idx - 1]
            val currSnap = subjHistory[idx]
            if (ClassmateRatingDeltaStore.daysBetweenIso(prevSnap.dateIso, currSnap.dateIso) >
                ClassmateRatingDeltaStore.MAX_CONTINUOUS_GAP_DAYS
            ) continue
            for (ePrev in prevSnap.entries) {
                val sKey = ClassmateRatingDeltaStore.studentKey(ePrev)
                val eCurr = matchEntry(currSnap.entries, sKey, ePrev.profileId, ePrev.displayName) ?: continue
                testTransitionModes(ePrev.averageMark, eCurr.averageMark, 1..5)
            }
        }

        return when {
            halfEvenExclusive > halfUpExclusive -> RoundingCalibrationDecision(
                mode = AverageRoundingMode.HALF_EVEN,
                isConfirmed = halfEvenExclusive >= 2 && halfUpExclusive == 0
            )
            halfUpExclusive > halfEvenExclusive -> RoundingCalibrationDecision(
                mode = AverageRoundingMode.HALF_UP,
                isConfirmed = halfUpExclusive >= 2 && halfEvenExclusive == 0
            )
            else -> RoundingCalibrationDecision(
                mode = baseCalibration.roundingMode,
                isConfirmed = false
            )
        }
    }

    /**
     * Estimates the class cohort's prior subject weight `W_prev` when `userWeightBefore == 0`:
     * 1) Uses `userWeightBefore` directly when available.
     * 2) Uses median `exactPinnedWeight` across classmates with multi-day history pins.
     * 3) Otherwise infers the cohort weight cluster across `1..MAX_SUBJECT_WEIGHT (180)` from unambiguous
     *    single-mark transitions on the current work (`ranksBefore -> ranksAfter` with `workWeight`),
     *    accurately locking onto both early-year (`W <= 3`) and late-year (`W >= 25`) classes!
     */
    private fun estimateCohortAnchorWeight(
        contexts: List<StudentWorkContext>,
        workWeight: Int,
        userWeightBefore: Int,
        priorByKey: Map<String, StudentPriorStateDistribution>,
        roundingMode: AverageRoundingMode,
        allowOppositeBoundary: Boolean
    ): Int {
        if (userWeightBefore > 0) return userWeightBefore

        val pinnedFromHistory = priorByKey.values
            .filter { it.usedHistory && (it.exactPinnedWeight ?: 0) > 0 }
            .mapNotNull { it.exactPinnedWeight }
            .sorted()
        if (pinnedFromHistory.isNotEmpty()) {
            return pinnedFromHistory[pinnedFromHistory.size / 2]
        }

        val weightDensity = DoubleArray(MAX_SUBJECT_WEIGHT + 1)
        var totalEvidence = 0.0

        for (ctx in contexts) {
            if (ctx.avgBefore < 1.95 || ctx.avgAfter < 1.95 || abs(ctx.delta) < DELTA_EPS) continue
            val beforePairs = findLatticePairsWithBoundary(
                targetAvg = ctx.avgBefore,
                range = 1..MAX_SUBJECT_WEIGHT,
                roundingMode = roundingMode,
                allowOppositeBoundary = allowOppositeBoundary
            )
            if (beforePairs.isEmpty()) continue
            val afterScaled = ClassmateRatingDeltaStore.scaled100(ctx.avgAfter, roundingMode)

            val weightsByMark = LinkedHashMap<Int, MutableSet<Int>>(4)
            for (m in 2..5) {
                if (ctx.delta > 0.0 && m <= ctx.avgBefore + 1e-6) continue
                if (ctx.delta < 0.0 && m >= ctx.avgBefore - 1e-6) continue
                val matchedW = LinkedHashSet<Int>()
                for ((w, s, _) in beforePairs) {
                    val bnd = matchesLatticeWithBoundary(
                        sum = s + m * workWeight,
                        weight = w + workWeight,
                        targetScaled100 = afterScaled,
                        mode = roundingMode,
                        allowOppositeBoundary = allowOppositeBoundary
                    )
                    if (bnd != null) matchedW.add(w)
                }
                if (matchedW.isNotEmpty()) {
                    weightsByMark[m] = matchedW
                }
            }

            if (weightsByMark.size == 1) {
                val uniqueSet = weightsByMark.values.first()
                val ev = 3.0
                val perW = ev / uniqueSet.size.toDouble()
                for (w in uniqueSet) weightDensity[w] += perW
                totalEvidence += ev
            } else if (weightsByMark.size >= 2) {
                val unionW = LinkedHashSet<Int>()
                for (s in weightsByMark.values) unionW.addAll(s)
                val minW = unionW.minOrNull() ?: 0
                val maxW = unionW.maxOrNull() ?: 0
                // Only count multi-mark-ambiguous transitions when ALL candidate marks agree W is very small (<=4) or large (>=20)
                if (maxW in 1..4 || minW >= 20) {
                    val ev = 1.1
                    val perW = ev / unionW.size.toDouble()
                    for (w in unionW) weightDensity[w] += perW
                    totalEvidence += ev
                }
            }
        }

        if (totalEvidence < 2.5) return 0

        var bestCenter = 0
        var bestWindowMass = 0.0
        for (center in 1..MAX_SUBJECT_WEIGHT) {
            val radius = maxOf(1, (center * 0.22).roundToInt())
            val lo = (center - radius).coerceAtLeast(1)
            val hi = (center + radius).coerceAtMost(MAX_SUBJECT_WEIGHT)
            var mass = 0.0
            for (w in lo..hi) mass += weightDensity[w]
            if (mass > bestWindowMass + 1e-9) {
                bestWindowMass = mass
                bestCenter = center
            }
        }
        return if (bestWindowMass >= 1.8) bestCenter else 0
    }

    private data class ExtendedTwoMarkSpec(
        val dS: Int,
        val dW: Int,
        val extraPenalty: Double
    )

    private val extendedTwoMarkSpecs: List<ExtendedTwoMarkSpec> by lazy {
        val best = LinkedHashMap<Pair<Int, Int>, Double>()
        for (m1 in 5 downTo 2) {
            for (w1 in 1..5) {
                for (m2 in m1 downTo 2) {
                    for (w2 in 1..5) {
                        if (m2 == m1 && w2 > w1) continue
                        val dS = m1 * w1 + m2 * w2
                        val dW = w1 + w2
                        val highPen = (if (w1 >= 4) 0.35 else 0.0) + (if (w2 >= 4) 0.35 else 0.0)
                        val pen = (dW - 2) * 0.12 + highPen
                        val key = dS to dW
                        val prev = best[key]
                        if (prev == null || pen < prev) best[key] = pen
                    }
                }
            }
        }
        best.entries.map { (k, pen) -> ExtendedTwoMarkSpec(k.first, k.second, pen) }
    }

    /**
     * Augments Stage 1 prior distributions across the class to eliminate truncation at `W > 48..60`,
     * reconstruct multi-day trajectories up to `W = 180` (including `w = 4, 5` works and `HALF_EVEN`
     * `.xx5` half-cent boundaries), and apply cohort-calibrated bounded weight priors for `W <= 3` and `W >= 25`.
     */
    private fun augmentClassPriorsForExtendedRangeAndBoundaries(
        contexts: List<StudentWorkContext>,
        priorByKey: MutableMap<String, StudentPriorStateDistribution>,
        subjectSnapshots: List<ClassmateRatingSnapshot>,
        overallSnapshotsByPeriod: Map<RatingDeltaPeriod, List<ClassmateRatingSnapshot>>,
        anchorWeight: Int,
        isUserAnchored: Boolean,
        rankProbesBefore: Map<String, RankProbeInterval>,
        roundingMode: AverageRoundingMode,
        allowOppositeBoundary: Boolean
    ) {
        val maxGapDays = ClassmateRatingDeltaStore.MAX_CONTINUOUS_GAP_DAYS

        for (ctx in contexts) {
            if (ctx.avgBefore < 1.95) continue
            val basePrior = priorByKey[ctx.key]
            val probe = rankProbesBefore[ctx.key]

            // Extract continuous segment up to ctx.transitionDateBefore
            val rawPoints = ArrayList<DatedRatingPoint>(subjectSnapshots.size + 1)
            var sawZeroBeforePositive = false
            var lastZeroDate = ""
            for (snap in subjectSnapshots) {
                if (ctx.transitionDateBefore.length == 10 && snap.dateIso > ctx.transitionDateBefore) continue
                val e = matchEntry(snap.entries, ctx.storeKey, ctx.profileId, ctx.displayName) ?: continue
                if (!e.averageMark.isFinite()) continue
                if (e.averageMark in 1.95..5.05) {
                    rawPoints.add(DatedRatingPoint(snap.dateIso, round2(e.averageMark, roundingMode), e.rankPlace))
                } else if (e.averageMark >= 0.0 && e.averageMark < 1.95 && rawPoints.isEmpty()) {
                    sawZeroBeforePositive = true
                    lastZeroDate = snap.dateIso
                }
            }
            val lastPt = rawPoints.lastOrNull()
            if (lastPt == null || (ctx.transitionDateBefore.length == 10 && lastPt.dateIso < ctx.transitionDateBefore)) {
                rawPoints.add(DatedRatingPoint(ctx.transitionDateBefore, ctx.avgBefore, 0))
            } else if (ctx.transitionDateBefore.length == 10 && lastPt.dateIso == ctx.transitionDateBefore &&
                abs(lastPt.averageMark - ctx.avgBefore) >= 1e-6
            ) {
                rawPoints[rawPoints.lastIndex] = lastPt.copy(averageMark = ctx.avgBefore)
            }

            // Split continuous segment by maxGapDays (5 days)
            val segments = ArrayList<List<DatedRatingPoint>>()
            var curSeg = ArrayList<DatedRatingPoint>()
            for (pt in rawPoints) {
                if (curSeg.isEmpty()) {
                    curSeg.add(pt)
                } else {
                    val prev = curSeg.last()
                    val gap = if (prev.dateIso.length == 10 && pt.dateIso.length == 10) {
                        ClassmateRatingDeltaStore.daysBetweenIso(prev.dateIso, pt.dateIso)
                    } else {
                        1
                    }
                    if (gap > maxGapDays) {
                        segments.add(curSeg)
                        curSeg = ArrayList()
                    }
                    curSeg.add(pt)
                }
            }
            if (curSeg.isNotEmpty()) segments.add(curSeg)
            val activeSeg = segments.lastOrNull().orEmpty()

            // Case 1: Single-day prior (no multi-day transitions) -> build full untruncated 1..180 prior
            if (activeSeg.size <= 1 && (basePrior == null || !basePrior.usedHistory)) {
                val pairs = findLatticePairsWithBoundary(
                    targetAvg = ctx.avgBefore,
                    range = 1..MAX_SUBJECT_WEIGHT,
                    roundingMode = roundingMode,
                    allowOppositeBoundary = allowOppositeBoundary
                )
                if (pairs.isEmpty()) continue
                val hasTightProbe = probe?.tightenedByUser == true
                val scored = pairs.map { (w, s, bPen) ->
                    val exactAvg = s.toDouble() / w.toDouble()
                    val residPen = 15.0 * abs(exactAvg - ctx.avgBefore)
                    val probePen = if (hasTightProbe && !probe!!.contains(exactAvg)) 3.80 else 0.0
                    val wPrior = computeBoundedWeightPrior(w, anchorWeight, isUserAnchored)
                    Triple(s, w, bPen + wPrior + residPen + probePen)
                }
                val minE = scored.minOf { it.third }
                val kept = scored
                    .filter { it.third - minE <= 8.5 }
                    .sortedBy { it.third }
                    .take(160)
                var sumExp = 0.0
                val weightsExp = DoubleArray(kept.size) { i ->
                    val v = exp(-(kept[i].third - minE).coerceAtMost(40.0))
                    sumExp += v
                    v
                }
                val safeZ = sumExp.coerceAtLeast(1e-12)
                val states = kept.indices.map { i ->
                    val p = (weightsExp[i] / safeZ).coerceIn(1e-9, 1.0)
                    PriorRationalState(
                        sum = kept[i].first,
                        weight = kept[i].second,
                        probability = p,
                        negLogPrior = (-ln(p)).coerceAtLeast(0.0),
                        pathPenalty = 0.0
                    )
                }
                val modal = anchorWeight.takeIf { it > 0 } ?: states.first().weight
                priorByKey[ctx.key] = StudentPriorStateDistribution(
                    studentKey = ctx.storeKey,
                    dateBefore = ctx.transitionDateBefore,
                    avgBefore = ctx.avgBefore,
                    states = states,
                    historyDaysUsed = activeSeg.size,
                    transitionsUsed = 0,
                    exactPinnedWeight = null,
                    modalWeight = modal,
                    minWeight = states.minOf { it.weight },
                    maxWeight = states.maxOf { it.weight },
                    usedHistory = false
                )
                continue
            }

            // Case 2: Multi-day history exists -> run extended 1..180 tracker when high-W, HALF_EVEN, or unconfirmed boundary
            val needsExtendedHistory = basePrior == null ||
                basePrior.states.isEmpty() ||
                allowOppositeBoundary ||
                roundingMode == AverageRoundingMode.HALF_EVEN ||
                anchorWeight >= 25 ||
                basePrior.maxWeight >= 48
            if (!needsExtendedHistory || activeSeg.isEmpty()) continue

            val extended = runExtendedHistoryPrior(
                ctx = ctx,
                activeSeg = activeSeg,
                startsFromZero = sawZeroBeforePositive && segments.size == 1 &&
                    (lastZeroDate.length != 10 || activeSeg.first().dateIso.length != 10 ||
                        ClassmateRatingDeltaStore.daysBetweenIso(lastZeroDate, activeSeg.first().dateIso) <= maxGapDays),
                overallSnapshotsByPeriod = overallSnapshotsByPeriod,
                anchorWeight = anchorWeight,
                isUserAnchored = isUserAnchored,
                probeBefore = probe,
                roundingMode = roundingMode,
                allowOppositeBoundary = allowOppositeBoundary
            ) ?: continue

            if (basePrior == null || basePrior.states.isEmpty()) {
                priorByKey[ctx.key] = extended
            } else {
                val baseMinPath = basePrior.states.minOfOrNull { it.pathPenalty } ?: INF_COST_DOUBLE
                val extMinPath = extended.states.minOfOrNull { it.pathPenalty } ?: INF_COST_DOUBLE
                val extHasHighWBetter = extended.states.any { it.weight > 60 && it.pathPenalty <= extMinPath + 0.25 } &&
                    extMinPath + 0.25 < baseMinPath
                val extBreaksBoundaryBetter = extMinPath + 0.45 < baseMinPath
                val supplementTruncatedTail = basePrior.exactPinnedWeight == null &&
                    extended.states.any { it.weight > 48 }
                if (extHasHighWBetter || extBreaksBoundaryBetter || supplementTruncatedTail) {
                    priorByKey[ctx.key] = extended
                }
            }
        }
    }

    private fun runExtendedHistoryPrior(
        ctx: StudentWorkContext,
        activeSeg: List<DatedRatingPoint>,
        startsFromZero: Boolean,
        overallSnapshotsByPeriod: Map<RatingDeltaPeriod, List<ClassmateRatingSnapshot>>,
        anchorWeight: Int,
        isUserAnchored: Boolean,
        probeBefore: RankProbeInterval?,
        roundingMode: AverageRoundingMode,
        allowOppositeBoundary: Boolean
    ): StudentPriorStateDistribution? {
        if (activeSeg.isEmpty()) return null
        val maxW = MAX_SUBJECT_WEIGHT
        val maxGapDays = ClassmateRatingDeltaStore.MAX_CONTINUOUS_GAP_DAYS

        val overallChangedDates = HashSet<String>()
        if (activeSeg.size >= 2) {
            val segStart = activeSeg.first().dateIso
            val segEnd = activeSeg.last().dateIso
            for (ovSnaps in overallSnapshotsByPeriod.values) {
                var prevAvg: Double? = null
                var prevDate = ""
                for (snap in ovSnaps) {
                    if (snap.dateIso < segStart || snap.dateIso > segEnd) continue
                    val e = matchEntry(snap.entries, ctx.storeKey, ctx.profileId, ctx.displayName) ?: continue
                    if (!e.averageMark.isFinite() || e.averageMark < 1.95) continue
                    val cur = round2(e.averageMark, roundingMode)
                    if (prevAvg != null && ClassmateRatingDeltaStore.daysBetweenIso(prevDate, snap.dateIso) <= maxGapDays &&
                        abs(cur - prevAvg) >= DELTA_EPS
                    ) {
                        overallChangedDates.add(snap.dateIso)
                    }
                    prevAvg = cur
                    prevDate = snap.dateIso
                }
            }
        }

        fun packState(s: Int, w: Int): Long = (w.toLong() shl 20) or (s.toLong() and 0xFFFFFL)
        fun unpackW(key: Long): Int = (key ushr 20).toInt()
        fun unpackS(key: Long): Int = (key and 0xFFFFFL).toInt()
        fun offerState(map: HashMap<Long, Double>, s: Int, w: Int, cost: Double) {
            val k = packState(s, w)
            val prev = map[k]
            if (prev == null || cost < prev) map[k] = cost
        }
        fun pruneDp(map: HashMap<Long, Double>, limit: Int): HashMap<Long, Double> {
            if (map.size <= limit) return map
            val sorted = map.entries.sortedBy { it.value }.take(limit)
            val out = HashMap<Long, Double>(sorted.size * 2)
            for ((k, v) in sorted) out[k] = v
            return out
        }

        val initAvg = activeSeg.first().averageMark
        val initScaled = ClassmateRatingDeltaStore.scaled100(initAvg, roundingMode)
        var dp = HashMap<Long, Double>()

        if (startsFromZero) {
            for (m in 2..5) {
                for (w in 1..5) {
                    val bPen = matchesLatticeWithBoundary(m * w, w, initScaled, roundingMode, allowOppositeBoundary)
                        ?: continue
                    val wPen = if (w <= 3) (w - 1) * 0.10 else 0.35 + (w - 3) * 0.18
                    offerState(dp, m * w, w, wPen + bPen)
                }
            }
            for (spec in extendedTwoMarkSpecs) {
                if (spec.dW <= maxW) {
                    val bPen = matchesLatticeWithBoundary(spec.dS, spec.dW, initScaled, roundingMode, allowOppositeBoundary)
                        ?: continue
                    offerState(dp, spec.dS, spec.dW, 1.35 + spec.extraPenalty + bPen)
                }
            }
        }
        if (dp.isEmpty()) {
            for ((w, s, bPen) in findLatticePairsWithBoundary(initAvg, 1..maxW, roundingMode, allowOppositeBoundary)) {
                offerState(dp, s, w, bPen)
            }
        }

        var transitionsUsed = 0
        val maxBeam = 480

        for (t in 1 until activeSeg.size) {
            val prevPt = activeSeg[t - 1]
            val currPt = activeSeg[t]
            val prevScaled = ClassmateRatingDeltaStore.scaled100(prevPt.averageMark, roundingMode)
            val currScaled = ClassmateRatingDeltaStore.scaled100(currPt.averageMark, roundingMode)
            val gapDays = if (prevPt.dateIso.length == 10 && currPt.dateIso.length == 10) {
                ClassmateRatingDeltaStore.daysBetweenIso(prevPt.dateIso, currPt.dateIso).coerceAtLeast(1)
            } else {
                1
            }
            val ovChanged = currPt.dateIso in overallChangedDates

            if (currScaled == prevScaled) {
                if (ovChanged) {
                    val nextDp = HashMap<Long, Double>(dp.size * 2)
                    for ((k, pen) in dp) {
                        val s = unpackS(k)
                        val w = unpackW(k)
                        offerState(nextDp, s, w, pen + 0.22)
                        for (m in 2..5) {
                            for (dw in 1..5) {
                                val w2 = w + dw
                                if (w2 > maxW) continue
                                val bPen = matchesLatticeWithBoundary(
                                    s + m * dw, w2, currScaled, roundingMode, allowOppositeBoundary
                                ) ?: continue
                                offerState(nextDp, s + m * dw, w2, pen + 0.42 + (dw - 1) * 0.14 + bPen)
                            }
                        }
                    }
                    dp = pruneDp(nextDp, maxBeam)
                }
                continue
            }

            transitionsUsed++
            val nextDp = HashMap<Long, Double>(dp.size * 3)
            val twoMarkBase = if (gapDays >= 2) 1.30 else 2.20

            for ((k, pen) in dp) {
                val s = unpackS(k)
                val w = unpackW(k)

                for (m in 2..5) {
                    for (dw in 1..5) {
                        val w2 = w + dw
                        if (w2 > maxW) continue
                        val bPen = matchesLatticeWithBoundary(
                            s + m * dw, w2, currScaled, roundingMode, allowOppositeBoundary
                        ) ?: continue
                        val stepPen = when (dw) {
                            1 -> 0.00
                            2 -> 0.65
                            3 -> 1.30
                            4 -> 2.15
                            else -> 2.85
                        }
                        offerState(nextDp, s + m * dw, w2, pen + stepPen + bPen)
                    }
                }

                for (spec in extendedTwoMarkSpecs) {
                    val w2 = w + spec.dW
                    if (w2 > maxW) continue
                    val bPen = matchesLatticeWithBoundary(
                        s + spec.dS, w2, currScaled, roundingMode, allowOppositeBoundary
                    ) ?: continue
                    offerState(nextDp, s + spec.dS, w2, pen + twoMarkBase + spec.extraPenalty + bPen)
                }
            }

            if (nextDp.isEmpty()) {
                for ((k, pen) in dp) {
                    val s = unpackS(k)
                    val w = unpackW(k)
                    for (dS in -12..12) {
                        if (dS == 0) continue
                        val bPen = matchesLatticeWithBoundary(
                            s + dS, w, currScaled, roundingMode, allowOppositeBoundary
                        ) ?: continue
                        offerState(nextDp, s + dS, w, pen + 2.80 + abs(dS) * 0.12 + bPen)
                    }
                    for (mDel in 2..5) {
                        for (wDel in 1..5) {
                            val w2 = w - wDel
                            if (w2 < 1) continue
                            val bPen = matchesLatticeWithBoundary(
                                s - mDel * wDel, w2, currScaled, roundingMode, allowOppositeBoundary
                            ) ?: continue
                            offerState(nextDp, s - mDel * wDel, w2, pen + 3.00 + bPen)
                        }
                    }
                }
            }

            if (nextDp.isEmpty()) {
                for ((w, s, bPen) in findLatticePairsWithBoundary(currPt.averageMark, 1..maxW, roundingMode, allowOppositeBoundary)) {
                    offerState(nextDp, s, w, 4.0 + bPen)
                }
            }

            dp = pruneDp(nextDp, maxBeam)
        }

        val finalAvg = round2(activeSeg.last().averageMark, roundingMode)
        val finalScaled = ClassmateRatingDeltaStore.scaled100(finalAvg, roundingMode)
        if (dp.isEmpty()) return null

        class ScoredExtState(val s: Int, val w: Int, val energy: Double, val pathPen: Double)
        val scored = ArrayList<ScoredExtState>(dp.size)
        val hasTightProbe = probeBefore?.tightenedByUser == true
        for ((k, pathPen) in dp) {
            val s = unpackS(k)
            val w = unpackW(k)
            val bPen = matchesLatticeWithBoundary(s, w, finalScaled, roundingMode, allowOppositeBoundary) ?: continue
            val exactAvg = s.toDouble() / w.toDouble()
            val residPen = 15.0 * abs(exactAvg - finalAvg)
            val probePen = if (hasTightProbe && !probeBefore!!.contains(exactAvg)) 3.80 else 0.0
            val wPrior = computeBoundedWeightPrior(w, anchorWeight, isUserAnchored)
            scored.add(ScoredExtState(s, w, pathPen + bPen + wPrior + residPen + probePen, pathPen))
        }
        if (scored.isEmpty()) return null

        val minE = scored.minOf { it.energy }
        var sumExp = 0.0
        val unnorm = DoubleArray(scored.size) { idx ->
            val v = exp(-(scored[idx].energy - minE).coerceAtMost(40.0))
            sumExp += v
            v
        }
        val safeZ = sumExp.coerceAtLeast(1e-12)
        val kept = scored.indices
            .map { idx -> scored[idx] to (unnorm[idx] / safeZ) }
            .filter { it.second >= 5e-5 || (it.first.energy - minE) <= 6.5 }
            .sortedByDescending { it.second }
            .take(120)
        if (kept.isEmpty()) return null

        val keptSum = kept.sumOf { it.second }.coerceAtLeast(1e-12)
        val priorStates = kept.map { (st, rawP) ->
            val p = (rawP / keptSum).coerceIn(1e-9, 1.0)
            PriorRationalState(
                sum = st.s,
                weight = st.w,
                probability = p,
                negLogPrior = (-ln(p)).coerceAtLeast(0.0),
                pathPenalty = st.pathPen
            )
        }

        val massByW = LinkedHashMap<Int, Double>()
        for (st in priorStates) {
            massByW[st.weight] = (massByW[st.weight] ?: 0.0) + st.probability
        }
        val bestWEntry = massByW.maxByOrNull { it.value }
        val modalW = bestWEntry?.key ?: priorStates.first().weight
        val significantWeights = priorStates.filter { it.probability >= 0.05 }.map { it.weight }.distinct()
        val pinnedW = if ((bestWEntry?.value ?: 0.0) >= 0.82 || significantWeights.size == 1) {
            modalW
        } else {
            null
        }

        return StudentPriorStateDistribution(
            studentKey = ctx.storeKey,
            dateBefore = ctx.transitionDateBefore,
            avgBefore = finalAvg,
            states = priorStates,
            historyDaysUsed = activeSeg.size,
            transitionsUsed = transitionsUsed,
            exactPinnedWeight = pinnedW,
            modalWeight = modalW,
            minWeight = priorStates.minOf { it.weight },
            maxWeight = priorStates.maxOf { it.weight },
            usedHistory = transitionsUsed > 0 || startsFromZero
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
        roundingMode: AverageRoundingMode,
        allowOppositeBoundary: Boolean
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

        val maxMarkW = maxOf(5, workWeight)
        val targetDates = setOf(workDate, dateBefore).filter { it.length == 10 }.toSet()
        val sameDayMarks = validMarks.filter { m ->
            val d = markEffectiveDate(m)
            val created = markCreatedDate(m)
            d in targetDates || created in targetDates
        }

        fun sumAndWeight(list: List<MarkItem>): Pair<Int, Int> {
            var s = 0
            var w = 0
            for (m in list) {
                val mw = m.weight.roundToInt().coerceIn(1, maxMarkW)
                s += m.effectiveValue * mw
                w += mw
            }
            return s to w
        }

        val targetBeforeScaled = if (userAvgBefore in 1.95..5.05) {
            ClassmateRatingDeltaStore.scaled100(userAvgBefore, roundingMode)
        } else {
            -1
        }
        val targetAfterScaled = if (userAvgAfter in 1.95..5.05) {
            ClassmateRatingDeltaStore.scaled100(userAvgAfter, roundingMode)
        } else {
            -1
        }

        fun matchesUserScaled(s: Int, w: Int, targetScaled: Int): Boolean {
            if (w <= 0 || targetScaled <= 0) return false
            return matchesLatticeWithBoundary(s, w, targetScaled, roundingMode, allowOppositeBoundary) != null
        }

        // Identify the specific MarkItem corresponding to the target work (even when myMark == null or workDate < dateBefore!)
        val targetWorkIndexInSameDay: Int = run {
            if (myMark != null) {
                sameDayMarks.indexOfFirst { m ->
                    m.effectiveValue == myMark && m.weight.roundToInt().coerceIn(1, maxMarkW) == workWeight
                }
            } else {
                val matchingWeightIndices = sameDayMarks.indices.filter { idx ->
                    sameDayMarks[idx].weight.roundToInt().coerceIn(1, maxMarkW) == workWeight
                }
                if (matchingWeightIndices.size <= 1) {
                    matchingWeightIndices.firstOrNull() ?: -1
                } else {
                    // Pick the candidate whose mark value best explains userAvgBefore -> userAvgAfter
                    matchingWeightIndices.firstOrNull { idx ->
                        val v = sameDayMarks[idx].effectiveValue
                        (userAvgAfter > userAvgBefore + DELTA_EPS && v > userAvgBefore) ||
                            (userAvgAfter < userAvgBefore - DELTA_EPS && v < userAvgBefore) ||
                            (abs(userAvgAfter - userAvgBefore) < DELTA_EPS && abs(v - userAvgBefore) <= 0.5)
                    } ?: matchingWeightIndices.first()
                }
            }
        }
        val identifiedTargetMark: MarkItem? = sameDayMarks.getOrNull(targetWorkIndexInSameDay)

        // Extra marks on the same day (excluding the single identified target work mark!)
        val extraSameDayWeights = mutableListOf<Int>()
        sameDayMarks.forEachIndexed { idx, m ->
            if (idx == targetWorkIndexInSameDay) return@forEachIndexed
            extraSameDayWeights.add(m.weight.roundToInt().coerceIn(1, maxMarkW))
        }

        // Candidate 1: strictly before dateBefore AND excluding marks created on/after dateBefore AND excluding target work
        val strictlyBeforeExcludingDelayedWork = validMarks.filter { m ->
            if (identifiedTargetMark != null && m === identifiedTargetMark) return@filter false
            val d = markEffectiveDate(m)
            val c = markCreatedDate(m)
            if (c.length == 10 && dateBefore.length == 10 && c >= dateBefore) return@filter false
            d.isBlank() || (dateBefore.length == 10 && d < dateBefore)
        }

        // Candidate 2: up to dateBefore excluding all marks on targetDates / created >= dateBefore, or excluding only target work
        val upToBeforeExcludingTargetWork = validMarks.filter { m ->
            if (identifiedTargetMark != null && m === identifiedTargetMark) return@filter false
            val d = markEffectiveDate(m)
            val c = markCreatedDate(m)
            if (c.length == 10 && dateAfter.length == 10 && c > dateBefore) return@filter false
            d.isBlank() || (dateBefore.length == 10 && d <= dateBefore)
        }

        // Candidate 3: raw strictlyBefore by lesson date only (for legacy synthetic marks without createdAt where lessonDate < dateBefore)
        val rawLessonStrictlyBefore = validMarks.filter { m ->
            if (identifiedTargetMark != null && m === identifiedTargetMark) return@filter false
            val d = markEffectiveDate(m)
            d.isBlank() || (dateBefore.length == 10 && d < dateBefore)
        }

        val candidatesBefore = listOf(
            strictlyBeforeExcludingDelayedWork,
            upToBeforeExcludingTargetWork,
            rawLessonStrictlyBefore
        )
            .filter { it.isNotEmpty() }
            .map { sumAndWeight(it) }
            .distinct()

        val bestBefore = candidatesBefore.firstOrNull { (s, w) ->
            matchesUserScaled(s, w, targetBeforeScaled)
        } ?: candidatesBefore.firstOrNull()

        val (sBefore, wBefore) = bestBefore ?: (0 to 0)
        val exactBefore = if (matchesUserScaled(sBefore, wBefore, targetBeforeScaled)) {
            sBefore.toDouble() / wBefore.toDouble()
        } else {
            null
        }

        // Exact user average after work for Rank-Order Tie-Breaking on dateAfter
        val upToAfter = validMarks.filter { m ->
            val d = markEffectiveDate(m)
            val c = markCreatedDate(m)
            (d.isBlank() || (dateAfter.length == 10 && d <= dateAfter)) &&
                (c.length != 10 || dateAfter.length != 10 || c <= dateAfter)
        }
        val effectiveMyMark = myMark?.takeIf { it in 2..5 } ?: identifiedTargetMark?.effectiveValue?.takeIf { it in 2..5 }
        val candidatesAfter = buildList {
            if (wBefore > 0 && effectiveMyMark != null) {
                add((sBefore + effectiveMyMark * workWeight) to (wBefore + workWeight))
            }
            if (upToAfter.isNotEmpty()) add(sumAndWeight(upToAfter))
        }.distinct()
        val exactAfter = candidatesAfter.firstOrNull { (s, w) ->
            matchesUserScaled(s, w, targetAfterScaled)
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
        subjectMonthSeries: List<ClassmateRatingSnapshot>,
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

        fun resolveMonth30Pair(
            directB30: Double,
            directA30: Double,
            dBefore: String,
            dAfter: String,
            storeKey: String,
            profileId: Long,
            displayName: String
        ): Pair<Double, Double> {
            if (directB30 > 0.0 && directA30 > 0.0) return directB30 to directA30
            if (subjectMonthSeries.size >= 2) {
                val snapPair = findStudentSnapshotPairWithExactFlag(
                    ordered = subjectMonthSeries,
                    dateBefore = dBefore,
                    dateAfter = dAfter,
                    storeKey = storeKey,
                    profileId = profileId,
                    displayName = displayName,
                    roundingMode = roundingMode
                )
                if (snapPair != null) {
                    val b30 = if (directB30 > 0.0) directB30 else snapPair.first
                    val a30 = if (directA30 > 0.0) directA30 else snapPair.second
                    return b30 to a30
                }
            }
            return directB30 to directA30
        }

        return allKeys.mapNotNull { key ->
            val before = beforeByKey[key]
            val after = afterByKey[key]
            if (before == null && after == null) return@mapNotNull null

            val avgB0 = before?.averageMark?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0
            val avgA0 = after?.averageMark?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: avgB0
            val delta0 = round2(avgA0 - avgB0, roundingMode)
            val rawB30_0 = before?.averageMark30?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0
            val rawA30_0 = after?.averageMark30?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0

            val isMe = (after?.isCurrentUser == true) || (before?.isCurrentUser == true)
            val personId = after?.personId?.ifBlank { before?.personId.orEmpty() } ?: before?.personId.orEmpty()
            val profileId = after?.profileId?.takeIf { it > 0L } ?: before?.profileId ?: 0L
            val displayName = pickBestDisplayName(after?.displayName, before?.displayName)
            val storeKey = ClassmateRatingDeltaStore.studentKey(personId, profileId, displayName)

            val (avgB30_0, avgA30_0) = resolveMonth30Pair(
                directB30 = rawB30_0,
                directA30 = rawA30_0,
                dBefore = primaryDateBefore,
                dAfter = primaryDateAfter,
                storeKey = storeKey,
                profileId = profileId,
                displayName = displayName
            )

            val primaryChanged = (avgB0 > 0.0 && abs(delta0) >= DELTA_EPS) ||
                (avgB0 <= 0.0 && avgA0 in 1.99..5.01)

            // If primary transition was unchanged, inspect staggered multi-day grading windows!
            if (!primaryChanged && staggeredMaps.isNotEmpty()) {
                var runningKnownAvg = avgA0.takeIf { it > 0.0 } ?: avgB0
                for ((win, wbMap, waMap) in staggeredMaps) {
                    val wb = wbMap[key]
                    val wa = waMap[key]
                    if (wb == null && wa == null) continue
                    val wAvgB = wb?.averageMark?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) }
                        ?: runningKnownAvg
                    val wAvgA = wa?.averageMark?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) }
                        ?: wAvgB
                    if (wAvgA > 0.0) runningKnownAvg = wAvgA
                    val wDelta = round2(wAvgA - wAvgB, roundingMode)
                    val wChanged = (wAvgB > 0.0 && abs(wDelta) >= DELTA_EPS) ||
                        (wAvgB <= 0.0 && wAvgA in 1.99..5.01)
                    if (wChanged) {
                        val cleanWinB = win.dateBefore.substringBefore("T").trim().take(10)
                        val cleanWinA = win.dateAfter.substringBefore("T").trim().take(10)
                        val lag = if (primaryDateAfter.length == 10 && cleanWinA.length == 10) {
                            ClassmateRatingDeltaStore.daysBetweenIso(primaryDateAfter, cleanWinA).coerceAtLeast(1)
                        } else {
                            1
                        }
                        val directWinB30 = wb?.averageMark30?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0
                        val directWinA30 = wa?.averageMark30?.takeIf { it.isFinite() && it > 0.0 }?.let { round2(it, roundingMode) } ?: 0.0
                        val (winB30, winA30) = resolveMonth30Pair(
                            directB30 = directWinB30,
                            directA30 = directWinA30,
                            dBefore = cleanWinB,
                            dAfter = cleanWinA,
                            storeKey = storeKey,
                            profileId = profileId,
                            displayName = displayName
                        )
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
                            avgBefore30 = winB30,
                            avgAfter30 = winA30,
                            transitionDateBefore = cleanWinB,
                            transitionDateAfter = cleanWinA,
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
            val pair = findStudentSnapshotPairWithExactFlag(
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
                changed = abs(pair.second - pair.first) >= DELTA_EPS,
                exactBeforeDateMatched = pair.third
            )
        }
        return out
    }

    private fun inspectOtherSubjectsActivity(
        snapshotsByTable: Map<Pair<RatingDeltaPeriod, String>, List<ClassmateRatingSnapshot>>,
        otherSubjectKeys: List<String>,
        dateBefore: String,
        dateAfter: String,
        storeKey: String,
        profileId: Long,
        displayName: String,
        roundingMode: AverageRoundingMode
    ): OtherSubjectsActivity {
        var changedCount = 0
        var observedCount = 0
        for (sKey in otherSubjectKeys) {
            val candidates = listOfNotNull(
                snapshotsByTable[RatingDeltaPeriod.YEAR to sKey],
                snapshotsByTable[RatingDeltaPeriod.SEMESTER to sKey],
                snapshotsByTable[RatingDeltaPeriod.MONTH to sKey]
            )
            var subjObserved = false
            var subjChanged = false
            for (series in candidates) {
                val pair = findStudentSnapshotPairWithExactFlag(
                    ordered = series,
                    dateBefore = dateBefore,
                    dateAfter = dateAfter,
                    storeKey = storeKey,
                    profileId = profileId,
                    displayName = displayName,
                    roundingMode = roundingMode
                ) ?: continue
                subjObserved = true
                if (abs(pair.second - pair.first) >= DELTA_EPS) {
                    subjChanged = true
                    break
                }
            }
            if (subjObserved) observedCount++
            if (subjChanged) changedCount++
        }
        return OtherSubjectsActivity(changedCount = changedCount, observedCount = observedCount)
    }

    private fun findStudentSnapshotPairWithExactFlag(
        ordered: List<ClassmateRatingSnapshot>,
        dateBefore: String,
        dateAfter: String,
        storeKey: String,
        profileId: Long,
        displayName: String,
        roundingMode: AverageRoundingMode
    ): Triple<Double, Double, Boolean>? {
        if (ordered.size < 2 || dateBefore.length != 10 || dateAfter.length != 10) return null
        val afterSnap = ordered.firstOrNull { it.dateIso == dateAfter } ?: return null
        val exactBeforeSnap = ordered.firstOrNull { it.dateIso == dateBefore }
        val beforeSnap = exactBeforeSnap
            ?: ordered.lastOrNull {
                it.dateIso < dateAfter && ClassmateRatingDeltaStore.daysBetweenIso(it.dateIso, dateBefore) <= 2 &&
                    it.dateIso <= dateBefore
            }
            ?: return null

        val eBefore = matchEntry(beforeSnap.entries, storeKey, profileId, displayName) ?: return null
        val eAfter = matchEntry(afterSnap.entries, storeKey, profileId, displayName) ?: return null
        if (!eBefore.averageMark.isFinite() || eBefore.averageMark < 1.95) return null
        if (!eAfter.averageMark.isFinite() || eAfter.averageMark < 1.95) return null
        return Triple(
            round2(eBefore.averageMark, roundingMode),
            round2(eAfter.averageMark, roundingMode),
            exactBeforeSnap != null
        )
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

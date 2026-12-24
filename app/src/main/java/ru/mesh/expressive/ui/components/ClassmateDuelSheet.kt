package ru.mesh.expressive.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.data.model.PrivacyMaskCategory
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveSheetCardShape
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.theme.ScoreBlue
import ru.mesh.expressive.ui.theme.ScoreBlueContainer
import ru.mesh.expressive.ui.theme.ScoreGreen
import ru.mesh.expressive.ui.theme.ScoreGreenContainer
import ru.mesh.expressive.ui.theme.ScoreOrange
import ru.mesh.expressive.ui.theme.ScoreOrangeContainer
import ru.mesh.expressive.ui.theme.ScoreRed
import ru.mesh.expressive.ui.theme.ScoreRedContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class DuelComparisonStatus(val label: String) {
    USER_AHEAD("Вы впереди"),
    OPPONENT_AHEAD("Соперник впереди"),
    TIE("Равенство")
}

data class SubjectDuelRow(
    val subjectId: Long,
    val subjectName: String,
    val userAvg: Double,
    val opponentAvg: Double,
    val diff: Double,
    val status: DuelComparisonStatus,
    val userWeightedSum: Double = 0.0,
    val userTotalWeight: Double = 0.0
)

data class DuelMarkStep(
    val subjectId: Long,
    val subjectName: String,
    val markValue: Int = 5,
    val weight: Int = 1,
    val beforeSubjectAvg: Double,
    val afterSubjectAvg: Double,
    val overallDelta: Double
) {
    val badgeText: String
        get() = "$markValue×$weight"
}

data class DuelOvertakeSuggestion(
    val title: String,
    val steps: List<DuelMarkStep>,
    val totalMarksCount: Int,
    val totalWeight: Int,
    val projectedOverallAvg: Double,
    val targetOverallAvg: Double,
    val reachesTarget: Boolean
)

data class ClassmateDuelReport(
    val userOverallRank: Int,
    val userOverallAvg: Double,
    val opponentName: String,
    val opponentOverallRank: Int,
    val opponentOverallAvg: Double,
    val avgGap: Double,
    val rankGap: Int,
    val overallStatus: DuelComparisonStatus,
    val subjectRows: List<SubjectDuelRow>,
    val userWinsCount: Int,
    val opponentWinsCount: Int,
    val tiesCount: Int,
    val overtakeSuggestions: List<DuelOvertakeSuggestion>,
    val isAlreadyAhead: Boolean,
    val activeSubjectsCount: Int
)

/**
 * Pure JVM-testable engine for «Дуэль: Я vs Одноклассник».
 * Computes subject-by-subject comparison and the exact cheapest 1–3 concrete 5×1 / 5×2 marks
 * needed across the user's active subjects to strictly overtake the opponent (+0.01 margin).
 */
object ClassmateDuelEngine {

    const val OVERTAKE_MARGIN: Double = 0.01
    private const val TIE_EPS: Double = 0.005
    private const val MAX_PLAN_MARKS: Int = 3

    internal data class UserSubjectStats(
        val subjectId: Long,
        val subjectName: String,
        val avg: Double,
        val weightedSum: Double,
        val totalWeight: Double
    )

    fun latestSubjectAvgsFromHistories(
        histories: Map<String, List<Double>>
    ): Map<Long, Double> {
        val result = LinkedHashMap<Long, Double>()
        for ((subjectKey, avgs) in histories) {
            val subjectId = ClassmateRatingDeltaStore.subjectIdFromKey(subjectKey) ?: continue
            val latest = avgs.lastOrNull { it.isFinite() && it > 0.0 } ?: continue
            if (subjectId > 0L) {
                result[subjectId] = latest
            }
        }
        return result
    }

    internal fun extractUserSubjectStats(
        subject: SubjectSummary,
        studyPeriodMode: String,
        showWeightedGpa: Boolean,
        todayIso: String
    ): UserSubjectStats? {
        val candidatePeriods = SubjectSummary.filterPeriodsForStudyMode(subject.periods, studyPeriodMode)
        val activePeriod = candidatePeriods.firstOrNull { p ->
            p.startDate.isNotBlank() && p.endDate.isNotBlank() && todayIso in p.startDate..p.endDate
        } ?: candidatePeriods.lastOrNull { it.marks.isNotEmpty() || it.average > 0.0 }

        val periodMarks = when {
            activePeriod != null && activePeriod.marks.isNotEmpty() -> activePeriod.marks
            activePeriod != null && activePeriod.startDate.isNotBlank() && activePeriod.endDate.isNotBlank() -> {
                subject.marks.filter { m ->
                    val d = m.date.substringBefore("T").trim()
                    d.isNotBlank() && d in activePeriod.startDate..activePeriod.endDate
                }
            }
            candidatePeriods.isNotEmpty() -> emptyList()
            else -> subject.marks
        }

        val validMarks = periodMarks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
        val sum: Double
        val weight: Double
        val avg: Double

        if (validMarks.isNotEmpty()) {
            if (showWeightedGpa) {
                weight = validMarks.sumOf { m -> m.weight.takeIf { it.isFinite() && it > 0.0 } ?: 1.0 }
                sum = validMarks.sumOf { m ->
                    val w = m.weight.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
                    m.effectiveValue * w
                }
            } else {
                weight = validMarks.size.toDouble()
                sum = validMarks.sumOf { it.effectiveValue.toDouble() }
            }
            avg = if (weight > 0.0) sum / weight else 0.0
        } else {
            val fallbackAvg = subject.getCurrentPeriodAverage(
                showWeighted = showWeightedGpa,
                todayIso = todayIso,
                periodMode = studyPeriodMode
            )
            if (!fallbackAvg.isFinite() || fallbackAvg <= 0.0) return null
            avg = fallbackAvg
            sum = 0.0
            weight = 0.0
        }

        if (!avg.isFinite() || avg <= 0.0) return null
        return UserSubjectStats(
            subjectId = subject.subjectId,
            subjectName = subject.subject.trim().ifBlank { "Предмет" },
            avg = avg,
            weightedSum = sum,
            totalWeight = weight
        )
    }

    fun computeDuel(
        userSummaries: List<SubjectSummary>,
        studyPeriodMode: String = "AUTO",
        showWeightedGpa: Boolean = true,
        userOverallRank: Int,
        userOverallAvg: Double,
        opponentName: String,
        opponentOverallRank: Int,
        opponentOverallAvg: Double,
        opponentSubjectAvgs: Map<Long, Double>,
        todayIso: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    ): ClassmateDuelReport {
        val userStats = userSummaries.mapNotNull { subj ->
            extractUserSubjectStats(
                subject = subj,
                studyPeriodMode = studyPeriodMode,
                showWeightedGpa = showWeightedGpa,
                todayIso = todayIso
            )
        }

        val effectiveUserOverall = userOverallAvg.takeIf { it.isFinite() && it > 0.0 }
            ?: userStats.map { it.avg }.takeIf { it.isNotEmpty() }?.average()
            ?: 0.0
        val effectiveOpponentOverall = opponentOverallAvg.takeIf { it.isFinite() && it > 0.0 } ?: 0.0

        val avgGap = effectiveOpponentOverall - effectiveUserOverall
        val rankGap = if (userOverallRank > 0 && opponentOverallRank > 0) {
            userOverallRank - opponentOverallRank
        } else {
            0
        }

        val overallStatus = when {
            avgGap < -TIE_EPS -> DuelComparisonStatus.USER_AHEAD
            avgGap > TIE_EPS -> DuelComparisonStatus.OPPONENT_AHEAD
            rankGap < 0 -> DuelComparisonStatus.USER_AHEAD
            rankGap > 0 -> DuelComparisonStatus.OPPONENT_AHEAD
            else -> DuelComparisonStatus.TIE
        }

        val subjectRows = userStats.mapNotNull { stat ->
            val oppAvg = opponentSubjectAvgs[stat.subjectId]?.takeIf { it.isFinite() && it > 0.0 }
                ?: return@mapNotNull null
            val diff = stat.avg - oppAvg
            val status = when {
                diff > TIE_EPS -> DuelComparisonStatus.USER_AHEAD
                diff < -TIE_EPS -> DuelComparisonStatus.OPPONENT_AHEAD
                else -> DuelComparisonStatus.TIE
            }
            SubjectDuelRow(
                subjectId = stat.subjectId,
                subjectName = stat.subjectName,
                userAvg = stat.avg,
                opponentAvg = oppAvg,
                diff = diff,
                status = status,
                userWeightedSum = stat.weightedSum,
                userTotalWeight = stat.totalWeight
            )
        }.sortedWith(
            compareBy<SubjectDuelRow> { it.diff }
                .thenBy { it.subjectName }
        )

        val userWins = subjectRows.count { it.status == DuelComparisonStatus.USER_AHEAD }
        val oppWins = subjectRows.count { it.status == DuelComparisonStatus.OPPONENT_AHEAD }
        val ties = subjectRows.count { it.status == DuelComparisonStatus.TIE }

        val isAlreadyAhead = effectiveUserOverall > 0.0 &&
            effectiveOpponentOverall > 0.0 &&
            (effectiveUserOverall >= effectiveOpponentOverall + OVERTAKE_MARGIN - 1e-9 ||
                overallStatus == DuelComparisonStatus.USER_AHEAD)

        val overtakeSuggestions = if (!isAlreadyAhead && effectiveUserOverall > 0.0 && effectiveOpponentOverall > 0.0) {
            computeOvertakeSuggestions(
                userStats = userStats,
                userOverallAvg = effectiveUserOverall,
                opponentOverallAvg = effectiveOpponentOverall
            )
        } else {
            emptyList()
        }

        return ClassmateDuelReport(
            userOverallRank = userOverallRank,
            userOverallAvg = effectiveUserOverall,
            opponentName = opponentName.trim().ifBlank { "Одноклассник" },
            opponentOverallRank = opponentOverallRank,
            opponentOverallAvg = effectiveOpponentOverall,
            avgGap = avgGap,
            rankGap = rankGap,
            overallStatus = overallStatus,
            subjectRows = subjectRows,
            userWinsCount = userWins,
            opponentWinsCount = oppWins,
            tiesCount = ties,
            overtakeSuggestions = overtakeSuggestions,
            isAlreadyAhead = isAlreadyAhead,
            activeSubjectsCount = userStats.size
        )
    }

    private data class CandidatePlan(
        val steps: List<DuelMarkStep>,
        val totalMarksCount: Int,
        val totalWeight: Int,
        val projectedOverallAvg: Double,
        val reachesTarget: Boolean
    )

    private fun computeOvertakeSuggestions(
        userStats: List<UserSubjectStats>,
        userOverallAvg: Double,
        opponentOverallAvg: Double
    ): List<DuelOvertakeSuggestion> {
        val activeCount = userStats.size.coerceAtLeast(1)
        val actionable = userStats
            .filter { it.totalWeight > 0.0 && it.avg < 4.995 }
            .sortedByDescending { gainForMarks(it, addedMarks = 1, weight = 1, activeCount = activeCount) }
            .take(10)

        if (actionable.isEmpty()) return emptyList()

        val targetOverallAvg = (opponentOverallAvg + OVERTAKE_MARGIN).coerceAtMost(5.0)
        val neededDelta = (targetOverallAvg - userOverallAvg).coerceAtLeast(0.0)
        if (neededDelta <= 1e-9) return emptyList()

        val allPassingPlans = mutableListOf<CandidatePlan>()
        var bestFallbackPlan: CandidatePlan? = null

        fun evaluateSequence(choices: List<Pair<Int, Int>>) {
            val runningSum = DoubleArray(actionable.size) { actionable[it].weightedSum }
            val runningWeight = DoubleArray(actionable.size) { actionable[it].totalWeight }
            val steps = ArrayList<DuelMarkStep>(choices.size)
            var totalOverallDelta = 0.0
            var totalWeight = 0

            for ((subjIdx, markWeight) in choices) {
                val stat = actionable[subjIdx]
                val beforeAvg = runningSum[subjIdx] / runningWeight[subjIdx]
                val nextSum = runningSum[subjIdx] + 5.0 * markWeight
                val nextWeight = runningWeight[subjIdx] + markWeight
                val afterAvg = nextSum / nextWeight
                val stepOverallDelta = (afterAvg - beforeAvg) / activeCount.toDouble()
                runningSum[subjIdx] = nextSum
                runningWeight[subjIdx] = nextWeight
                totalOverallDelta += stepOverallDelta
                totalWeight += markWeight
                steps.add(
                    DuelMarkStep(
                        subjectId = stat.subjectId,
                        subjectName = stat.subjectName,
                        markValue = 5,
                        weight = markWeight,
                        beforeSubjectAvg = beforeAvg,
                        afterSubjectAvg = afterAvg,
                        overallDelta = stepOverallDelta
                    )
                )
            }

            val projected = (userOverallAvg + totalOverallDelta).coerceAtMost(5.0)
            val reaches = projected + 1e-9 >= targetOverallAvg
            val candidate = CandidatePlan(
                steps = steps,
                totalMarksCount = choices.size,
                totalWeight = totalWeight,
                projectedOverallAvg = projected,
                reachesTarget = reaches
            )

            if (reaches) {
                allPassingPlans.add(candidate)
            } else {
                val currentBest = bestFallbackPlan
                if (currentBest == null ||
                    candidate.projectedOverallAvg > currentBest.projectedOverallAvg + 1e-9 ||
                    (abs(candidate.projectedOverallAvg - currentBest.projectedOverallAvg) <= 1e-9 &&
                        candidate.totalWeight < currentBest.totalWeight)
                ) {
                    bestFallbackPlan = candidate
                }
            }
        }

        // Enumerate non-decreasing (subjectIndex, weight) multisets of length 1..3
        val options = ArrayList<Pair<Int, Int>>(actionable.size * 2)
        for (i in actionable.indices) {
            options.add(i to 1)
            options.add(i to 2)
        }

        val current = ArrayList<Pair<Int, Int>>(MAX_PLAN_MARKS)
        fun dfs(startIdx: Int, depth: Int) {
            if (depth in 1..MAX_PLAN_MARKS) {
                evaluateSequence(current)
            }
            if (depth == MAX_PLAN_MARKS) return
            for (idx in startIdx until options.size) {
                current.add(options[idx])
                dfs(idx, depth + 1)
                current.removeAt(current.lastIndex)
            }
        }
        dfs(0, 0)

        if (allPassingPlans.isEmpty()) {
            val fb = bestFallbackPlan ?: return emptyList()
            return listOf(
                DuelOvertakeSuggestion(
                    title = "Максимальный рывок (3 оценки)",
                    steps = fb.steps,
                    totalMarksCount = fb.totalMarksCount,
                    totalWeight = fb.totalWeight,
                    projectedOverallAvg = fb.projectedOverallAvg,
                    targetOverallAvg = targetOverallAvg,
                    reachesTarget = false
                )
            )
        }

        val comparator = compareBy<CandidatePlan>(
            { it.totalMarksCount },
            { it.totalWeight },
            { -it.projectedOverallAvg }
        )
        val sorted = allPassingPlans.sortedWith(comparator)
        val results = mutableListOf<DuelOvertakeSuggestion>()
        val usedSignatures = HashSet<String>()

        fun signature(plan: CandidatePlan): String =
            plan.steps
                .map { "${it.subjectId}:${it.weight}" }
                .sorted()
                .joinToString("|")

        // 1. Cheapest overall plan
        val best = sorted.first()
        usedSignatures.add(signature(best))
        results.add(
            DuelOvertakeSuggestion(
                title = "Самый быстрый обгон",
                steps = best.steps,
                totalMarksCount = best.totalMarksCount,
                totalWeight = best.totalWeight,
                projectedOverallAvg = best.projectedOverallAvg,
                targetOverallAvg = targetOverallAvg,
                reachesTarget = true
            )
        )

        // 2. If cheapest uses ×2, offer a pure ×1 (regular marks only) plan if one exists
        if (best.steps.any { it.weight > 1 }) {
            val onlyWeightOne = sorted.firstOrNull { plan ->
                plan.steps.all { it.weight == 1 } && signature(plan) !in usedSignatures
            }
            if (onlyWeightOne != null) {
                usedSignatures.add(signature(onlyWeightOne))
                results.add(
                    DuelOvertakeSuggestion(
                        title = "Только обычные «5» (×1)",
                        steps = onlyWeightOne.steps,
                        totalMarksCount = onlyWeightOne.totalMarksCount,
                        totalWeight = onlyWeightOne.totalWeight,
                        projectedOverallAvg = onlyWeightOne.projectedOverallAvg,
                        targetOverallAvg = targetOverallAvg,
                        reachesTarget = true
                    )
                )
            }
        }

        // 3. Alternative plan with a different lead subject (for flexibility)
        if (results.size < 3) {
            val leadSubjects = results.mapNotNull { it.steps.firstOrNull()?.subjectId }.toSet()
            val alternative = sorted.firstOrNull { plan ->
                val sig = signature(plan)
                sig !in usedSignatures &&
                    plan.steps.firstOrNull()?.subjectId !in leadSubjects &&
                    plan.totalMarksCount <= (best.totalMarksCount + 1).coerceAtMost(MAX_PLAN_MARKS)
            } ?: sorted.firstOrNull { plan ->
                signature(plan) !in usedSignatures &&
                    plan.totalMarksCount <= (best.totalMarksCount + 1).coerceAtMost(MAX_PLAN_MARKS)
            }
            if (alternative != null) {
                usedSignatures.add(signature(alternative))
                results.add(
                    DuelOvertakeSuggestion(
                        title = "Альтернативный вариант",
                        steps = alternative.steps,
                        totalMarksCount = alternative.totalMarksCount,
                        totalWeight = alternative.totalWeight,
                        projectedOverallAvg = alternative.projectedOverallAvg,
                        targetOverallAvg = targetOverallAvg,
                        reachesTarget = true
                    )
                )
            }
        }

        return results
    }

    private fun gainForMarks(
        stat: UserSubjectStats,
        addedMarks: Int,
        weight: Int,
        activeCount: Int
    ): Double {
        if (stat.totalWeight <= 0.0 || activeCount <= 0) return 0.0
        val newAvg = (stat.weightedSum + 5.0 * weight * addedMarks) / (stat.totalWeight + weight * addedMarks)
        return (newAvg - stat.avg) / activeCount.toDouble()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ClassmateDuelSheet(
    report: ClassmateDuelReport,
    myDisplayName: String,
    isAntiStressMode: Boolean,
    isScanningAllSubjects: Boolean = false,
    onScanAllSubjects: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val haptics = rememberExpressiveHaptics()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        windowInsets = WindowInsets(0, 0, 0, 0),
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                width = 32.dp,
                height = 4.dp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.CompareArrows,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Дуэль: Я vs Одноклассник",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Сравнение по предметам и точный план обгона",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // VS Header Banner
            DuelVsHeaderBanner(
                report = report,
                myDisplayName = myDisplayName,
                isAntiStressMode = isAntiStressMode
            )

            // Overtake Plan Section
            DuelOvertakeSection(
                report = report
            )

            // Subject-by-Subject Duel Section
            DuelSubjectsSection(
                report = report,
                isAntiStressMode = isAntiStressMode,
                isScanningAllSubjects = isScanningAllSubjects,
                onScanAllSubjects = onScanAllSubjects?.let { callback ->
                    {
                        haptics.tap()
                        callback()
                    }
                }
            )
        }
    }
}

@Composable
private fun DuelVsHeaderBanner(
    report: ClassmateDuelReport,
    myDisplayName: String,
    isAntiStressMode: Boolean
) {
    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DuelScoreCard(
                    label = myDisplayName.ifBlank { "Вы" },
                    rank = report.userOverallRank,
                    avg = report.userOverallAvg,
                    isMe = true,
                    isHighlighted = report.overallStatus == DuelComparisonStatus.USER_AHEAD,
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "VS",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                DuelScoreCard(
                    label = report.opponentName,
                    rank = report.opponentOverallRank,
                    avg = report.opponentOverallAvg,
                    isMe = false,
                    isHighlighted = report.overallStatus == DuelComparisonStatus.OPPONENT_AHEAD,
                    modifier = Modifier.weight(1f)
                )
            }

            // Gap pill
            val absAvgGap = abs(report.avgGap)
            val gapText = when (report.overallStatus) {
                DuelComparisonStatus.USER_AHEAD -> buildString {
                    append("Вы впереди на +${String.format(Locale.US, "%.2f", absAvgGap)}")
                    if (report.rankGap < 0) {
                        append(" (${formatPlacesRu(abs(report.rankGap))})")
                    }
                }
                DuelComparisonStatus.OPPONENT_AHEAD -> buildString {
                    append("До обгона: +${String.format(Locale.US, "%.2f", absAvgGap + ClassmateDuelEngine.OVERTAKE_MARGIN)}")
                    if (report.rankGap > 0) {
                        append(" • ${formatPlacesRu(report.rankGap)}")
                    }
                }
                DuelComparisonStatus.TIE -> "Равный средний балл • +0.01 выведет вперёд"
            }

            val (pillBg, pillFg) = when (report.overallStatus) {
                DuelComparisonStatus.USER_AHEAD -> ScoreGreenContainer to ScoreGreen
                DuelComparisonStatus.OPPONENT_AHEAD -> {
                    if (isAntiStressMode) {
                        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        ScoreOrangeContainer to ScoreOrange
                    }
                }
                DuelComparisonStatus.TIE -> ScoreBlueContainer to ScoreBlue
            }

            Surface(
                shape = PillShape,
                color = pillBg
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (report.overallStatus == DuelComparisonStatus.USER_AHEAD) {
                            Icons.Rounded.EmojiEvents
                        } else {
                            Icons.AutoMirrored.Rounded.TrendingUp
                        },
                        contentDescription = null,
                        tint = pillFg,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = gapText,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.Bold,
                        color = pillFg
                    )
                }
            }
        }
    }
}

@Composable
private fun DuelScoreCard(
    label: String,
    rank: Int,
    avg: Double,
    isMe: Boolean,
    isHighlighted: Boolean,
    modifier: Modifier = Modifier
) {
    val bgColor = when {
        isMe -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        isHighlighted -> ScoreOrangeContainer.copy(alpha = 0.42f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val borderColor = when {
        isMe -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        isHighlighted -> ScoreOrange.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (isMe) "$label (Вы)" else label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (isMe) {
                    Modifier.privacyCategoryBlur(
                        category = PrivacyMaskCategory.NAME,
                        shape = RoundedCornerShape(6.dp),
                        blurRadius = 8.dp
                    )
                } else {
                    Modifier
                }
            )
            Text(
                text = if (avg > 0.0) String.format(Locale.US, "%.2f", avg) else "—",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFeatureSettings = "tnum"
                ),
                fontWeight = FontWeight.Bold,
                color = if (isMe) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = if (isMe) {
                    Modifier.privacyCategoryBlur(
                        category = PrivacyMaskCategory.MARKS,
                        shape = RoundedCornerShape(8.dp),
                        blurRadius = 8.dp
                    )
                } else {
                    Modifier
                }
            )
            Text(
                text = if (rank > 0) "#$rank место" else "Без места",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFeatureSettings = "tnum"
                ),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DuelOvertakeSection(
    report: ClassmateDuelReport
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Как обогнать",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (report.isAlreadyAhead) {
            Surface(
                shape = ExpressiveSheetCardShape,
                color = ScoreGreenContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = ScoreGreen,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Вы уже опережаете соперника!",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = ScoreGreen
                        )
                        val lead = (report.userOverallAvg - report.opponentOverallAvg).coerceAtLeast(0.0)
                        Text(
                            text = if (lead >= 0.005) {
                                "Запас по среднему баллу: +${String.format(Locale.US, "%.2f", lead)}. Удерживайте темп!"
                            } else {
                                "Вы выше в рейтинге класса. Ещё одна «5» закрепит отрыв."
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = ScoreGreen.copy(alpha = 0.88f)
                        )
                    }
                }
            }
        } else if (report.overtakeSuggestions.isEmpty()) {
            Surface(
                shape = ExpressiveSheetCardShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Недостаточно текущих оценок в журнале для расчёта точного плана обгона. Обновите оценки или выберите актуальный учебный период.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            report.overtakeSuggestions.forEachIndexed { idx, plan ->
                val isPrimaryPlan = idx == 0
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = if (isPrimaryPlan) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.56f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    border = BorderStroke(
                        width = 0.75.dp,
                        color = if (isPrimaryPlan) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = plan.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                shape = PillShape,
                                color = if (plan.reachesTarget) ScoreGreenContainer else ScoreBlueContainer,
                                modifier = Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.MARKS,
                                    shape = PillShape,
                                    blurRadius = 8.dp
                                )
                            ) {
                                Text(
                                    text = "${String.format(Locale.US, "%.2f", report.userOverallAvg)} → ${String.format(Locale.US, "%.2f", plan.projectedOverallAvg)}",
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = if (plan.reachesTarget) ScoreGreen else ScoreBlue
                                )
                            }
                        }

                        // Group identical (subjectId, weight) steps for clean readable chips
                        val groupedSteps = remember(plan.steps) {
                            plan.steps.groupBy { "${it.subjectId}_${it.weight}" }.values.toList()
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            groupedSteps.forEach { group ->
                                val first = group.first()
                                val last = group.last()
                                val countPrefix = if (group.size > 1) "${group.size}× " else ""
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                    border = BorderStroke(
                                        0.75.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Surface(
                                            shape = PillShape,
                                            color = ScoreGreenContainer
                                        ) {
                                            Text(
                                                text = "$countPrefix${first.badgeText}",
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                fontWeight = FontWeight.Bold,
                                                color = ScoreGreen
                                            )
                                        }
                                        Text(
                                            text = "${first.subjectName} (${String.format(Locale.US, "%.2f", first.beforeSubjectAvg)}→${String.format(Locale.US, "%.2f", last.afterSubjectAvg)})",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (!plan.reachesTarget) {
                            val remaining = (plan.targetOverallAvg - plan.projectedOverallAvg).coerceAtLeast(0.0)
                            Text(
                                text = "Первые ${plan.totalMarksCount} шага сократят разрыв; до цели (${String.format(Locale.US, "%.2f", plan.targetOverallAvg)}) останется +${String.format(Locale.US, "%.2f", remaining)}.",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DuelSubjectsSection(
    report: ClassmateDuelReport,
    isAntiStressMode: Boolean,
    isScanningAllSubjects: Boolean,
    onScanAllSubjects: (() -> Unit)?
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Сравнение по предметам",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (report.subjectRows.isNotEmpty()) {
                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "${report.userWinsCount} : ${report.opponentWinsCount}" +
                            if (report.tiesCount > 0) " (=${report.tiesCount})" else "",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (report.subjectRows.isEmpty()) {
            Surface(
                shape = ExpressiveSheetCardShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "По этому однокласснику ещё нет сохранённых рейтингов по отдельным предметам. Нажмите «Проверить все предметы», чтобы подтянуть предметные баллы.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (onScanAllSubjects != null) {
                        FilledTonalButton(
                            onClick = onScanAllSubjects,
                            enabled = !isScanningAllSubjects,
                            shape = PillShape,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isScanningAllSubjects) "Сканирование предметов…" else "Проверить все предметы",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else {
            report.subjectRows.forEach { row ->
                SubjectDuelRowCard(
                    row = row,
                    isAntiStressMode = isAntiStressMode
                )
            }
        }
    }
}

@Composable
private fun SubjectDuelRowCard(
    row: SubjectDuelRow,
    isAntiStressMode: Boolean
) {
    val (statusBg, statusFg) = when (row.status) {
        DuelComparisonStatus.USER_AHEAD -> ScoreGreenContainer to ScoreGreen
        DuelComparisonStatus.OPPONENT_AHEAD -> {
            if (isAntiStressMode) {
                MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                ScoreRedContainer to ScoreRed
            }
        }
        DuelComparisonStatus.TIE -> ScoreBlueContainer to ScoreBlue
    }
    val diffLabel = when {
        row.diff > 0.005 -> "+${String.format(Locale.US, "%.2f", row.diff)}"
        row.diff < -0.005 -> String.format(Locale.US, "%.2f", row.diff)
        else -> "0.00"
    }

    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = row.subjectName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = PillShape,
                    color = statusBg
                ) {
                    Text(
                        text = "${row.status.label} • $diffLabel",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.Bold,
                        color = statusFg
                    )
                }
            }

            DuelProgressBarLine(
                label = "Вы",
                value = row.userAvg,
                barColor = MaterialTheme.colorScheme.primary,
                blurValue = true
            )
            DuelProgressBarLine(
                label = "Соперник",
                value = row.opponentAvg,
                barColor = if (row.status == DuelComparisonStatus.OPPONENT_AHEAD && !isAntiStressMode) {
                    ScoreOrange
                } else {
                    MaterialTheme.colorScheme.secondary
                },
                blurValue = false
            )
        }
    }
}

@Composable
private fun DuelProgressBarLine(
    label: String,
    value: Double,
    barColor: Color,
    blurValue: Boolean
) {
    val fraction = ((value - 2.0) / 3.0).toFloat().coerceIn(0.05f, 1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(PillShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(8.dp)
                    .clip(PillShape)
                    .background(barColor)
            )
        }
        Text(
            text = String.format(Locale.US, "%.2f", value),
            style = MaterialTheme.typography.labelMedium.copy(
                fontFeatureSettings = "tnum",
                fontSize = 12.sp
            ),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .width(38.dp)
                .then(
                    if (blurValue) {
                        Modifier.privacyCategoryBlur(
                            category = PrivacyMaskCategory.MARKS,
                            shape = RoundedCornerShape(4.dp),
                            blurRadius = 6.dp
                        )
                    } else {
                        Modifier
                    }
                )
        )
    }
}

private fun formatPlacesRu(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "мест"
        mod10 == 1 -> "место"
        mod10 in 2..4 -> "места"
        else -> "мест"
    }
    return "$count $word"
}

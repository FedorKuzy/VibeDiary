@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package ru.mesh.expressive.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveSheetCardShape
import ru.mesh.expressive.ui.theme.LocalIsDarkTheme
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.theme.ScoreBlueContainerDark
import ru.mesh.expressive.ui.theme.ScoreBlueContainerLight
import ru.mesh.expressive.ui.theme.ScoreBlueDark
import ru.mesh.expressive.ui.theme.ScoreBlueLight
import ru.mesh.expressive.ui.theme.ScoreGreenContainerDark
import ru.mesh.expressive.ui.theme.ScoreGreenContainerLight
import ru.mesh.expressive.ui.theme.ScoreGreenDark
import ru.mesh.expressive.ui.theme.ScoreGreenLight
import ru.mesh.expressive.ui.theme.ScoreOrangeContainerDark
import ru.mesh.expressive.ui.theme.ScoreOrangeContainerLight
import ru.mesh.expressive.ui.theme.ScoreOrangeDark
import ru.mesh.expressive.ui.theme.ScoreOrangeLight
import ru.mesh.expressive.ui.theme.ScoreRedContainerDark
import ru.mesh.expressive.ui.theme.ScoreRedContainerLight
import ru.mesh.expressive.ui.theme.ScoreRedDark
import ru.mesh.expressive.ui.theme.ScoreRedLight
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Оценка в симуляторе «А что если?» (реальная из дневника или добавленная гипотетическая).
 */
data class WhatIfMark(
    val id: String,
    val originalValue: Int,
    val originalWeight: Int,
    val value: Int = originalValue,
    val weight: Int = originalWeight,
    val isReal: Boolean = true,
    val isExcluded: Boolean = false,
    val label: String = ""
) {
    val isEdited: Boolean
        get() = isReal && !isExcluded && (value != originalValue || weight != originalWeight)

    val isModified: Boolean
        get() = !isReal || isExcluded || isEdited
}

/**
 * Симуляция позиции в рейтинге класса по предмету.
 */
data class WhatIfRankSimulation(
    val currentRank: Int,
    val simulatedRank: Int,
    val totalStudents: Int
) {
    /** Положительное значение означает рост в рейтинге (например, #7 -> #4 => +3). */
    val rankDelta: Int
        get() = currentRank - simulatedRank
}

/**
 * Рассчитанный результат симуляции «А что если?».
 */
data class MarksWhatIfResult(
    val currentAverage: Double,
    val simulatedAverage: Double,
    val delta: Double,
    val currentFinalGrade: Int,
    val simulatedFinalGrade: Int,
    val realMarksCount: Int,
    val addedCount: Int,
    val editedCount: Int,
    val excludedCount: Int,
    val hasChanges: Boolean,
    val rankSimulation: WhatIfRankSimulation?
)

/**
 * Неизменяемое состояние калькулятора оценок «А что если?».
 */
data class MarksWhatIfState(
    val subjectId: Long = 0L,
    val subjectName: String = "",
    val marks: List<WhatIfMark> = emptyList(),
    val selectedNewWeight: Int = 1,
    val showWeighted: Boolean = true,
    val roundingLimits: RoundingLimits = MarksWhatIfCalculator.DEFAULT_ROUNDING_LIMITS,
    val classmateAverages: List<Double> = emptyList(),
    val nextVirtualSeq: Int = 1
) {
    val result: MarksWhatIfResult
        get() = MarksWhatIfCalculator.compute(this)
}

/**
 * Чистый движок расчёта для калькулятора оценок «А что если?» с весами.
 */
object MarksWhatIfCalculator {

    private const val EPS = 1e-9

    val DEFAULT_ROUNDING_LIMITS = RoundingLimits(
        two = 0.0,
        three = 2.50,
        four = 3.50,
        five = 4.50
    )

    val SUPPORTED_GRADES = listOf(5, 4, 3, 2)
    val SUPPORTED_WEIGHTS = listOf(1, 2, 3, 4, 5)

    fun createState(
        subject: SubjectSummary?,
        showWeighted: Boolean = true,
        roundingLimits: RoundingLimits = DEFAULT_ROUNDING_LIMITS,
        classmateAverages: List<Double> = emptyList()
    ): MarksWhatIfState {
        if (subject == null) {
            return MarksWhatIfState(
                subjectId = 0L,
                subjectName = "Свободный расчёт",
                marks = emptyList(),
                selectedNewWeight = 1,
                showWeighted = showWeighted,
                roundingLimits = roundingLimits,
                classmateAverages = emptyList()
            )
        }
        val validMarks = subject.marks.filter {
            (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5
        }
        val realItems = validMarks.mapIndexed { idx, mark ->
            val v = mark.effectiveValue.coerceIn(2, 5)
            val w = mark.weight.roundToInt().coerceIn(1, 5)
            val stableId = if (mark.id.isNotBlank()) "real_${mark.id}_$idx" else "real_${subject.subjectId}_$idx"
            val label = mark.controlFormName?.takeIf { it.isNotBlank() }
                ?: mark.topic.takeIf { it.isNotBlank() }
                ?: ""
            WhatIfMark(
                id = stableId,
                originalValue = v,
                originalWeight = w,
                value = v,
                weight = w,
                isReal = true,
                isExcluded = false,
                label = label
            )
        }
        return MarksWhatIfState(
            subjectId = subject.subjectId,
            subjectName = subject.subject,
            marks = realItems,
            selectedNewWeight = 1,
            showWeighted = showWeighted,
            roundingLimits = roundingLimits,
            classmateAverages = classmateAverages.filter { it.isFinite() && it > 0.0 }
        )
    }

    fun createFromRawMarks(
        marks: List<Pair<Int, Int>>,
        subjectName: String = "",
        subjectId: Long = 0L,
        showWeighted: Boolean = true,
        roundingLimits: RoundingLimits = DEFAULT_ROUNDING_LIMITS,
        classmateAverages: List<Double> = emptyList()
    ): MarksWhatIfState {
        val items = marks.mapIndexed { idx, (rawValue, rawWeight) ->
            val v = rawValue.coerceIn(2, 5)
            val w = rawWeight.coerceIn(1, 5)
            WhatIfMark(
                id = "real_$idx",
                originalValue = v,
                originalWeight = w,
                value = v,
                weight = w,
                isReal = true,
                isExcluded = false
            )
        }
        return MarksWhatIfState(
            subjectId = subjectId,
            subjectName = subjectName,
            marks = items,
            selectedNewWeight = 1,
            showWeighted = showWeighted,
            roundingLimits = roundingLimits,
            classmateAverages = classmateAverages.filter { it.isFinite() && it > 0.0 }
        )
    }

    fun selectNewWeight(state: MarksWhatIfState, weight: Int): MarksWhatIfState =
        state.copy(selectedNewWeight = weight.coerceIn(1, 5))

    fun addHypotheticalMark(
        state: MarksWhatIfState,
        value: Int,
        weight: Int = state.selectedNewWeight
    ): MarksWhatIfState {
        val v = value.coerceIn(2, 5)
        val w = weight.coerceIn(1, 5)
        val seq = state.nextVirtualSeq
        val added = WhatIfMark(
            id = "sim_$seq",
            originalValue = v,
            originalWeight = w,
            value = v,
            weight = w,
            isReal = false,
            isExcluded = false,
            label = "Добавлена вручную"
        )
        return state.copy(
            marks = state.marks + added,
            nextVirtualSeq = seq + 1
        )
    }

    fun removeHypotheticalMark(state: MarksWhatIfState, markId: String): MarksWhatIfState {
        return state.copy(
            marks = state.marks.filterNot { it.id == markId && !it.isReal }
        )
    }

    fun editMark(
        state: MarksWhatIfState,
        markId: String,
        newValue: Int,
        newWeight: Int
    ): MarksWhatIfState {
        val v = newValue.coerceIn(2, 5)
        val w = newWeight.coerceIn(1, 5)
        return state.copy(
            marks = state.marks.map { item ->
                if (item.id == markId) {
                    item.copy(value = v, weight = w, isExcluded = false)
                } else {
                    item
                }
            }
        )
    }

    fun toggleExcludeMark(state: MarksWhatIfState, markId: String): MarksWhatIfState {
        val target = state.marks.firstOrNull { it.id == markId } ?: return state
        if (!target.isReal) {
            return removeHypotheticalMark(state, markId)
        }
        return state.copy(
            marks = state.marks.map { item ->
                if (item.id == markId) {
                    item.copy(isExcluded = !item.isExcluded)
                } else {
                    item
                }
            }
        )
    }

    fun restoreMark(state: MarksWhatIfState, markId: String): MarksWhatIfState {
        return state.copy(
            marks = state.marks.map { item ->
                if (item.id == markId && item.isReal) {
                    item.copy(
                        value = item.originalValue,
                        weight = item.originalWeight,
                        isExcluded = false
                    )
                } else {
                    item
                }
            }
        )
    }

    fun reset(state: MarksWhatIfState): MarksWhatIfState {
        val restored = state.marks
            .filter { it.isReal }
            .map {
                it.copy(
                    value = it.originalValue,
                    weight = it.originalWeight,
                    isExcluded = false
                )
            }
        return state.copy(marks = restored)
    }

    fun computeWeightedAverage(
        pairs: List<Pair<Int, Int>>,
        showWeighted: Boolean = true
    ): Double {
        if (pairs.isEmpty()) return 0.0
        return if (showWeighted) {
            var sum = 0.0
            var totalWeight = 0.0
            for ((value, weight) in pairs) {
                val w = weight.coerceAtLeast(1).toDouble()
                sum += value * w
                totalWeight += w
            }
            if (totalWeight > 0.0) sum / totalWeight else 0.0
        } else {
            pairs.map { it.first }.average()
        }
    }

    fun round2(value: Double): Double {
        if (!value.isFinite() || value <= 0.0) return 0.0
        return round(value * 100.0) / 100.0
    }

    fun round2Signed(value: Double): Double {
        if (!value.isFinite()) return 0.0
        val rounded = round(value * 100.0) / 100.0
        return if (abs(rounded) < 1e-9) 0.0 else rounded
    }

    fun resolveFinalGrade(
        average: Double,
        roundingLimits: RoundingLimits = DEFAULT_ROUNDING_LIMITS
    ): Int {
        if (!average.isFinite() || average <= 0.0) return 0
        val rounded = round2(average)
        return when {
            rounded >= roundingLimits.five - EPS -> 5
            rounded >= roundingLimits.four - EPS -> 4
            rounded >= roundingLimits.three - EPS -> 3
            else -> 2
        }
    }

    fun simulateRank(
        myAverage: Double,
        classmateAverages: List<Double>
    ): Int {
        val myRounded = round2(myAverage)
        val strictlyAbove = classmateAverages.count { avg ->
            avg.isFinite() && avg > 0.0 && round2(avg) > myRounded + EPS
        }
        return strictlyAbove + 1
    }

    fun compute(state: MarksWhatIfState): MarksWhatIfResult {
        val realMarks = state.marks.filter { it.isReal }
        val activeMarks = state.marks.filter { !it.isExcluded }

        val rawCurrentAvg = computeWeightedAverage(
            pairs = realMarks.map { it.originalValue to it.originalWeight },
            showWeighted = state.showWeighted
        )
        val rawSimulatedAvg = computeWeightedAverage(
            pairs = activeMarks.map { it.value to it.weight },
            showWeighted = state.showWeighted
        )

        val currentAvg = round2(rawCurrentAvg)
        val simulatedAvg = round2(rawSimulatedAvg)
        val delta = round2Signed(simulatedAvg - currentAvg)

        val currentFinal = resolveFinalGrade(currentAvg, state.roundingLimits)
        val simulatedFinal = resolveFinalGrade(simulatedAvg, state.roundingLimits)

        val addedCount = state.marks.count { !it.isReal }
        val editedCount = state.marks.count { it.isEdited }
        val excludedCount = state.marks.count { it.isReal && it.isExcluded }
        val hasChanges = addedCount > 0 || editedCount > 0 || excludedCount > 0

        val validClassmates = state.classmateAverages.filter { it.isFinite() && it > 0.0 }
        val rankSim = if (validClassmates.isNotEmpty() && currentAvg > 0.0 && simulatedAvg > 0.0) {
            WhatIfRankSimulation(
                currentRank = simulateRank(currentAvg, validClassmates),
                simulatedRank = simulateRank(simulatedAvg, validClassmates),
                totalStudents = validClassmates.size + 1
            )
        } else {
            null
        }

        return MarksWhatIfResult(
            currentAverage = currentAvg,
            simulatedAverage = simulatedAvg,
            delta = delta,
            currentFinalGrade = currentFinal,
            simulatedFinalGrade = simulatedFinal,
            realMarksCount = realMarks.size,
            addedCount = addedCount,
            editedCount = editedCount,
            excludedCount = excludedCount,
            hasChanges = hasChanges,
            rankSimulation = rankSim
        )
    }

    /**
     * Безопасное (read-only) получение средних баллов одноклассников по предмету:
     * 1) сначала из уже загруженного рейтинга в памяти (`liveClassRanks`);
     * 2) иначе из последнего сохранённого YEAR-снимка `ClassmateRatingDeltaStore`.
     * Никогда не бросает исключений.
     */
    fun resolveClassmateAverages(
        context: Context,
        subjectId: Long,
        liveClassRanks: List<AcademicClassRankItem> = emptyList()
    ): List<Double> {
        val fromLive = liveClassRanks
            .filter { !it.isCurrentUser && it.averageMark.isFinite() && it.averageMark > 0.0 }
            .map { it.averageMark }
        if (fromLive.isNotEmpty()) return fromLive

        if (subjectId <= 0L) return emptyList()
        return runCatching {
            val key = ClassmateRatingDeltaStore.subjectKeyFor(subjectId)
            val latestSnap = ClassmateRatingDeltaStore
                .listSnapshots(context, RatingDeltaPeriod.YEAR, key)
                .lastOrNull()
            latestSnap?.entries
                ?.filter { !it.isCurrentUser && it.averageMark.isFinite() && it.averageMark > 0.0 }
                ?.map { it.averageMark }
                .orEmpty()
        }.getOrDefault(emptyList())
    }
}

@Composable
fun MarksWhatIfCalculatorSheet(
    subjects: List<SubjectSummary>,
    initialSubject: SubjectSummary? = null,
    showWeightedGpa: Boolean = true,
    roundingLimits: RoundingLimits = MarksWhatIfCalculator.DEFAULT_ROUNDING_LIMITS,
    subjectClassStatsMap: Map<Long, List<AcademicClassRankItem>> = emptyMap(),
    isAntiStress: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isDark = LocalIsDarkTheme.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun buildStateFor(subject: SubjectSummary?): MarksWhatIfState {
        val classmates = if (subject != null) {
            MarksWhatIfCalculator.resolveClassmateAverages(
                context = context,
                subjectId = subject.subjectId,
                liveClassRanks = subjectClassStatsMap[subject.subjectId].orEmpty()
            )
        } else {
            emptyList()
        }
        return MarksWhatIfCalculator.createState(
            subject = subject,
            showWeighted = showWeightedGpa,
            roundingLimits = roundingLimits,
            classmateAverages = classmates
        )
    }

    var selectedSubjectKey by remember(initialSubject) {
        mutableStateOf(
            if (initialSubject != null) "${initialSubject.subjectId}_${initialSubject.subject}" else "FREE"
        )
    }
    var calcState by remember(initialSubject, showWeightedGpa, roundingLimits) {
        mutableStateOf(buildStateFor(initialSubject))
    }
    var selectedMarkId by remember { mutableStateOf<String?>(null) }

    val result = calcState.result
    val selectedMark = calcState.marks.firstOrNull { it.id == selectedMarkId }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        windowInsets = WindowInsets(0, 0, 0, 0),
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Заголовок
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Calculate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Калькулятор оценок",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Симулятор «А что если?» ${if (showWeightedGpa) "с весами" else "(арифм.)"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (result.hasChanges) {
                        TextButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                calcState = MarksWhatIfCalculator.reset(calcState)
                                selectedMarkId = null
                            },
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Сбросить", maxLines = 1)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Закрыть",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Переключатель предметов (или свободный расчёт)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item(key = "subj_FREE") {
                    FilterChip(
                        selected = selectedSubjectKey == "FREE",
                        onClick = {
                            selectedSubjectKey = "FREE"
                            calcState = buildStateFor(null)
                            selectedMarkId = null
                        },
                        label = { Text("Свободный") },
                        shape = PillShape
                    )
                }
                items(
                    items = subjects,
                    key = { "subj_${it.subjectId}_${it.subject}" }
                ) { subj ->
                    val key = "${subj.subjectId}_${subj.subject}"
                    FilterChip(
                        selected = selectedSubjectKey == key,
                        onClick = {
                            selectedSubjectKey = key
                            calcState = buildStateFor(subj)
                            selectedMarkId = null
                        },
                        label = {
                            Text(
                                text = subj.subject,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        shape = PillShape
                    )
                }
            }

            // Карточка сравнения: Сейчас -> Будет + Дельта + Место в классе
            WhatIfComparisonCard(
                result = result,
                roundingLimits = roundingLimits,
                isAntiStress = isAntiStress,
                isDark = isDark
            )

            // Панель добавления гипотетической оценки с весом
            Surface(
                shape = ExpressiveSheetCardShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Добавить гипотетическую оценку",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (showWeightedGpa) {
                            Text(
                                text = "Вес ×${calcState.selectedNewWeight}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (showWeightedGpa) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MarksWhatIfCalculator.SUPPORTED_WEIGHTS.forEach { w ->
                                val isSelected = calcState.selectedNewWeight == w
                                Surface(
                                    onClick = {
                                        calcState = MarksWhatIfCalculator.selectNewWeight(calcState, w)
                                    },
                                    shape = PillShape,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
                                    },
                                    border = if (isSelected) {
                                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                    } else null,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "×$w",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MarksWhatIfCalculator.SUPPORTED_GRADES.forEach { grade ->
                            val (bg, fg) = whatIfGradeColors(grade, isAntiStress, isDark)
                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    calcState = MarksWhatIfCalculator.addHypotheticalMark(
                                        state = calcState,
                                        value = grade,
                                        weight = if (showWeightedGpa) calcState.selectedNewWeight else 1
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = bg,
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = fg,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = grade.toString(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = fg
                                    )
                                    if (showWeightedGpa && calcState.selectedNewWeight > 1) {
                                        Text(
                                            text = "×${calcState.selectedNewWeight}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = fg.copy(alpha = 0.85f),
                                            modifier = Modifier.padding(start = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Интерактивная сетка оценок (5 в ряд)
            Surface(
                shape = ExpressiveSheetCardShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (calcState.marks.isEmpty()) {
                                "Оценки в расчёте"
                            } else {
                                "Оценки (${calcState.marks.size})"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (calcState.marks.isNotEmpty()) {
                            Text(
                                text = "Нажмите для правки",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (calcState.marks.isEmpty()) {
                        Text(
                            text = "Добавьте оценки кнопками выше или выберите предмет сверху, чтобы смоделировать итог.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            calcState.marks.chunked(5).forEach { rowMarks ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    rowMarks.forEach { mark ->
                                        Box(
                                            modifier = Modifier.weight(1f),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            WhatIfMarkTile(
                                                mark = mark,
                                                isSelected = selectedMarkId == mark.id,
                                                showWeighted = showWeightedGpa,
                                                isAntiStress = isAntiStress,
                                                isDark = isDark,
                                                onClick = {
                                                    selectedMarkId = if (selectedMarkId == mark.id) null else mark.id
                                                }
                                            )
                                        }
                                    }
                                    repeat(5 - rowMarks.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        // Инлайн-редактор выбранной оценки (исправление / вес / вычёркивание)
                        AnimatedVisibility(
                            visible = selectedMark != null,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            selectedMark?.let { mark ->
                                WhatIfMarkEditorCard(
                                    mark = mark,
                                    showWeighted = showWeightedGpa,
                                    isAntiStress = isAntiStress,
                                    isDark = isDark,
                                    onChangeValue = { newVal ->
                                        calcState = MarksWhatIfCalculator.editMark(
                                            state = calcState,
                                            markId = mark.id,
                                            newValue = newVal,
                                            newWeight = mark.weight
                                        )
                                    },
                                    onChangeWeight = { newW ->
                                        calcState = MarksWhatIfCalculator.editMark(
                                            state = calcState,
                                            markId = mark.id,
                                            newValue = mark.value,
                                            newWeight = newW
                                        )
                                    },
                                    onToggleExclude = {
                                        calcState = MarksWhatIfCalculator.toggleExcludeMark(calcState, mark.id)
                                        if (!mark.isReal) selectedMarkId = null
                                    },
                                    onRestoreOriginal = {
                                        calcState = MarksWhatIfCalculator.restoreMark(calcState, mark.id)
                                    },
                                    onClose = { selectedMarkId = null }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WhatIfComparisonCard(
    result: MarksWhatIfResult,
    roundingLimits: RoundingLimits,
    isAntiStress: Boolean,
    isDark: Boolean
) {
    val deltaColor = when {
        isAntiStress -> MaterialTheme.colorScheme.onSecondaryContainer
        result.delta > 0.0 -> if (isDark) ScoreGreenDark else ScoreGreenLight
        result.delta < 0.0 -> if (isDark) ScoreRedDark else ScoreRedLight
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val deltaBg = when {
        isAntiStress -> MaterialTheme.colorScheme.secondaryContainer
        result.delta > 0.0 -> if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight
        result.delta < 0.0 -> if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val deltaText = when {
        result.delta > 0.0 -> String.format(Locale.US, "+%.2f", result.delta)
        result.delta < 0.0 -> String.format(Locale.US, "%.2f", result.delta)
        else -> "0.00"
    }

    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Сейчас
                Column(
                    horizontalAlignment = Alignment.Start,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Сейчас",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (result.currentAverage > 0.0) {
                            String.format(Locale.US, "%.2f", result.currentAverage)
                        } else "—",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (result.currentFinalGrade > 0) {
                        val (bg, fg) = whatIfGradeColors(result.currentFinalGrade, isAntiStress, isDark)
                        Surface(shape = PillShape, color = bg) {
                            Text(
                                text = "Итог: ${result.currentFinalGrade}",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = fg
                            )
                        }
                    }
                }

                // Стрелка и дельта
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Surface(shape = PillShape, color = deltaBg) {
                        Text(
                            text = deltaText,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = deltaColor
                        )
                    }
                }

                // Будет
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Будет",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    val simAvgColor = if (result.simulatedFinalGrade > 0 && !isAntiStress) {
                        whatIfGradeColors(result.simulatedFinalGrade, false, isDark).second
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    Text(
                        text = if (result.simulatedAverage > 0.0) {
                            String.format(Locale.US, "%.2f", result.simulatedAverage)
                        } else "—",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = simAvgColor
                    )
                    if (result.simulatedFinalGrade > 0) {
                        val (bg, fg) = whatIfGradeColors(result.simulatedFinalGrade, isAntiStress, isDark)
                        val changed = result.currentFinalGrade > 0 && result.simulatedFinalGrade != result.currentFinalGrade
                        Surface(
                            shape = PillShape,
                            color = bg,
                            border = if (changed) BorderStroke(1.dp, fg) else null
                        ) {
                            Text(
                                text = "Итог: ${result.simulatedFinalGrade}",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = fg
                            )
                        }
                    }
                }
            }

            // Симулированное место в рейтинге класса (если доступны кэшированные данные)
            result.rankSimulation?.let { rank ->
                val rankUp = rank.rankDelta > 0
                val rankDown = rank.rankDelta < 0
                val rankBg = when {
                    isAntiStress -> MaterialTheme.colorScheme.secondaryContainer
                    rankUp -> if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight
                    rankDown -> if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
                    else -> MaterialTheme.colorScheme.surfaceContainerLow
                }
                val rankFg = when {
                    isAntiStress -> MaterialTheme.colorScheme.onSecondaryContainer
                    rankUp -> if (isDark) ScoreGreenDark else ScoreGreenLight
                    rankDown -> if (isDark) ScoreRedDark else ScoreRedLight
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(
                    shape = PillShape,
                    color = rankBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EmojiEvents,
                            contentDescription = null,
                            tint = rankFg,
                            modifier = Modifier.size(15.dp)
                        )
                        val rankChangeSuffix = when {
                            rankUp -> " (↑ +${rank.rankDelta})"
                            rankDown -> " (↓ ${rank.rankDelta})"
                            else -> ""
                        }
                        Text(
                            text = "Место в классе: #${rank.currentRank} → #${rank.simulatedRank} из ${rank.totalStudents}$rankChangeSuffix",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = rankFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Сводка по порогам и изменениям
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Пороги: «5» ≥ ${String.format(Locale.US, "%.2f", roundingLimits.five)} · «4» ≥ ${String.format(Locale.US, "%.2f", roundingLimits.four)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (result.hasChanges) {
                    val parts = buildList {
                        if (result.addedCount > 0) add("+${result.addedCount}")
                        if (result.editedCount > 0) add("изм. ${result.editedCount}")
                        if (result.excludedCount > 0) add("убр. ${result.excludedCount}")
                    }
                    Text(
                        text = parts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun WhatIfMarkTile(
    mark: WhatIfMark,
    isSelected: Boolean,
    showWeighted: Boolean,
    isAntiStress: Boolean,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val (bg, fg) = whatIfGradeColors(mark.value, isAntiStress, isDark)
    val borderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        !mark.isReal -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
        mark.isEdited -> MaterialTheme.colorScheme.tertiary
        else -> Color.Transparent
    }
    val borderWidth = if (isSelected) 2.dp else if (!mark.isReal || mark.isEdited) 1.5.dp else 0.dp

    Box(contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            color = bg,
            border = if (borderWidth > 0.dp) BorderStroke(borderWidth, borderColor) else null,
            modifier = Modifier
                .size(46.dp)
                .alpha(if (mark.isExcluded) 0.42f else 1f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = mark.value.toString(),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                    textDecoration = if (mark.isExcluded) TextDecoration.LineThrough else TextDecoration.None
                )
                if (showWeighted && mark.weight > 1) {
                    Text(
                        text = "×${mark.weight}",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = fg.copy(alpha = 0.85f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 3.dp, bottom = 1.dp)
                    )
                }
            }
        }

        // Индикатор гипотетической или исправленной оценки
        if (!mark.isReal) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp)
                    .size(16.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        } else if (mark.isEdited) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp)
                    .size(16.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiary,
                        modifier = Modifier.size(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WhatIfMarkEditorCard(
    mark: WhatIfMark,
    showWeighted: Boolean,
    isAntiStress: Boolean,
    isDark: Boolean,
    onChangeValue: (Int) -> Unit,
    onChangeWeight: (Int) -> Unit,
    onToggleExclude: () -> Unit,
    onRestoreOriginal: () -> Unit,
    onClose: () -> Unit
) {
    Column(modifier = Modifier.padding(top = 6.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val title = if (mark.isReal) {
                            "Исправить реальную оценку (было ${mark.originalValue}×${mark.originalWeight})"
                        } else {
                            "Гипотетическая оценка"
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (mark.label.isNotBlank()) {
                            Text(
                                text = mark.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    TextButton(
                        onClick = onClose,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Готово")
                    }
                }

                // Выбор нового значения (5 / 4 / 3 / 2)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MarksWhatIfCalculator.SUPPORTED_GRADES.forEach { g ->
                        val isSelected = !mark.isExcluded && mark.value == g
                        val (bg, fg) = whatIfGradeColors(g, isAntiStress, isDark)
                        Surface(
                            onClick = { onChangeValue(g) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) bg else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                            border = if (isSelected) BorderStroke(1.5.dp, fg) else null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = g.toString(),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) fg else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Выбор веса (×1..×5)
                if (showWeighted) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MarksWhatIfCalculator.SUPPORTED_WEIGHTS.forEach { w ->
                            val isSelected = !mark.isExcluded && mark.weight == w
                            Surface(
                                onClick = { onChangeWeight(w) },
                                shape = PillShape,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "×$w",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Действия: Вычеркнуть / Восстановить / Удалить
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = onToggleExclude,
                        shape = PillShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 34.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                !mark.isReal -> Icons.Rounded.DeleteOutline
                                mark.isExcluded -> Icons.Rounded.Restore
                                else -> Icons.Rounded.VisibilityOff
                            },
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = when {
                                !mark.isReal -> "Удалить"
                                mark.isExcluded -> "Вернуть в расчёт"
                                else -> "Вычеркнуть"
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    if (mark.isReal && (mark.isEdited || mark.isExcluded)) {
                        TextButton(
                            onClick = onRestoreOriginal,
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Как было (${mark.originalValue}×${mark.originalWeight})",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun whatIfGradeColors(
    grade: Int,
    isAntiStress: Boolean,
    isDark: Boolean
): Pair<Color, Color> {
    if (isAntiStress) {
        return MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    return when (grade) {
        5 -> (if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight) to (if (isDark) ScoreGreenDark else ScoreGreenLight)
        4 -> (if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight) to (if (isDark) ScoreBlueDark else ScoreBlueLight)
        3 -> (if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight) to (if (isDark) ScoreOrangeDark else ScoreOrangeLight)
        else -> (if (isDark) ScoreRedContainerDark else ScoreRedContainerLight) to (if (isDark) ScoreRedDark else ScoreRedLight)
    }
}

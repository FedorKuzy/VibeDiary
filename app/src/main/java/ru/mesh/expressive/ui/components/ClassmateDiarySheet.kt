package ru.mesh.expressive.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.mesh.expressive.data.model.PrivacyMaskCategory
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ClassmateSubjectDiaryEntry
import ru.mesh.expressive.feature.marks.DatedRatingPoint
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import ru.mesh.expressive.feature.marks.ReconstructedDiaryMark
import ru.mesh.expressive.feature.marks.ReconstructedMarkEvent
import ru.mesh.expressive.feature.marks.TrajectoryEventKind
import ru.mesh.expressive.feature.marks.TrajectoryStepConfidence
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
import ru.mesh.expressive.ui.theme.StarGold
import java.util.Locale

private enum class ClassmateDiarySortMode(val label: String) {
    ALPHABETICAL("По алфавиту"),
    BY_AVERAGE("По баллу")
}

private data class ClassmateDiaryLoadState(
    val isLoading: Boolean = true,
    val entries: List<ClassmateSubjectDiaryEntry> = emptyList(),
    val overallHistory: List<DatedRatingPoint> = emptyList(),
    val historyDaysLoaded: Int = 0,
    val effectivePeriod: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
    val errorMessage: String? = null
)

/**
 * Полноэкранный лист «Дневник одноклассника»:
 * показывает восстановленные оценки по всем отслеживаемым предметам,
 * средний балл, место в классе, уверенность алгоритма и хронологию событий по дням.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ClassmateDiarySheet(
    personId: String,
    profileId: Long,
    displayName: String,
    isCurrentUser: Boolean,
    overallRank: Int,
    overallAvg: Double,
    period: RatingDeltaPeriod,
    subjectNamesById: Map<Long, String>,
    storeVersion: Int = 0,
    isBackfillRunning: Boolean = false,
    backfillProgress: Pair<Int, Int>? = null,
    backfillDoneCount: Int = 0,
    onRequestScanAllSubjects: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current
    var sortMode by remember { mutableStateOf(ClassmateDiarySortMode.ALPHABETICAL) }
    var retryNonce by remember { mutableStateOf(0) }
    var loadState by remember { mutableStateOf(ClassmateDiaryLoadState(isLoading = true, effectivePeriod = period)) }
    val expandedSubjects = remember { mutableStateMapOf<Long, Boolean>() }

    LaunchedEffect(personId, profileId, displayName, period, subjectNamesById, storeVersion, backfillDoneCount, retryNonce) {
        if (loadState.entries.isEmpty() || loadState.errorMessage != null) {
            loadState = loadState.copy(isLoading = true, errorMessage = null)
        }
        val computed = runCatching {
            withContext(Dispatchers.Default) {
                val sKey = ClassmateRatingDeltaStore.studentKey(personId, profileId, displayName)
                fun loadForPeriod(targetPeriod: RatingDeltaPeriod): ClassmateDiaryLoadState {
                    val overallHistory = ClassmateRatingDeltaStore.getStudentDatedHistory(
                        context = context,
                        period = targetPeriod,
                        subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                        studentKey = sKey,
                        profileId = profileId,
                        displayName = displayName
                    )
                    val entries = ClassmateRatingDeltaStore.buildClassmateDiary(
                        context = context,
                        personId = personId,
                        subjectNamesById = subjectNamesById,
                        overallHistory = overallHistory,
                        period = targetPeriod,
                        profileId = profileId,
                        displayName = displayName
                    )
                    val storedDates = ClassmateRatingDeltaStore.getStoredDates(
                        context = context,
                        period = targetPeriod,
                        subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL
                    )
                    val maxSubjectDays = entries.maxOfOrNull { it.daysTracked } ?: 0
                    val historyDays = maxOf(overallHistory.size, storedDates.size, maxSubjectDays)
                    return ClassmateDiaryLoadState(
                        isLoading = false,
                        entries = entries,
                        overallHistory = overallHistory,
                        historyDaysLoaded = historyDays,
                        effectivePeriod = targetPeriod,
                        errorMessage = null
                    )
                }

                var result = loadForPeriod(period)
                if (result.entries.isEmpty() && period != RatingDeltaPeriod.YEAR) {
                    val yearFallback = loadForPeriod(RatingDeltaPeriod.YEAR)
                    if (yearFallback.entries.isNotEmpty() || yearFallback.historyDaysLoaded > result.historyDaysLoaded) {
                        result = yearFallback
                    }
                }
                if (result.entries.isEmpty() && result.effectivePeriod != RatingDeltaPeriod.MONTH) {
                    val monthFallback = loadForPeriod(RatingDeltaPeriod.MONTH)
                    if (monthFallback.entries.isNotEmpty()) {
                        result = monthFallback
                    }
                }
                android.util.Log.d(
                    "ClassmateDiary",
                    "Loaded diary for $displayName pid=$personId requestedPeriod=$period effectivePeriod=${result.effectivePeriod} entries=${result.entries.size} days=${result.historyDaysLoaded}"
                )
                result
            }
        }.getOrElse { err ->
            if (err is kotlinx.coroutines.CancellationException) throw err
            android.util.Log.e("ClassmateDiary", "Failed to build diary", err)
            ClassmateDiaryLoadState(
                isLoading = false,
                entries = emptyList(),
                overallHistory = emptyList(),
                historyDaysLoaded = 0,
                effectivePeriod = period,
                errorMessage = err.message?.takeIf { it.isNotBlank() } ?: "Не удалось восстановить дневник"
            )
        }
        loadState = computed
    }

    val sortedEntries = remember(loadState.entries, sortMode) {
        when (sortMode) {
            ClassmateDiarySortMode.ALPHABETICAL -> loadState.entries.sortedBy {
                it.subjectName.lowercase(Locale.getDefault())
            }
            ClassmateDiarySortMode.BY_AVERAGE -> loadState.entries.sortedWith(
                compareByDescending<ClassmateSubjectDiaryEntry> { it.currentAvg }
                    .thenBy { it.subjectName.lowercase(Locale.getDefault()) }
            )
        }
    }

    val totalReconstructedMarks = remember(loadState.entries) {
        loadState.entries.sumOf { entry ->
            if (entry.marks.isNotEmpty()) {
                entry.marks.size
            } else {
                entry.estimatedTotalWeight ?: 0
            }
        }
    }

    val effectiveOverallAvg = remember(overallAvg, loadState.overallHistory, loadState.entries) {
        when {
            overallAvg.isFinite() && overallAvg > 0.0 -> overallAvg
            loadState.overallHistory.isNotEmpty() -> loadState.overallHistory.last().averageMark
            loadState.entries.isNotEmpty() -> loadState.entries.map { it.currentAvg }.average()
            else -> 0.0
        }
    }

    val effectiveOverallRank = remember(overallRank, loadState.overallHistory) {
        when {
            overallRank > 0 -> overallRank
            else -> loadState.overallHistory.lastOrNull()?.rankPlace?.takeIf { it > 0 } ?: 0
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 12.dp),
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
                            imageVector = Icons.Rounded.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Дневник одноклассника",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitleParts = buildList {
                        add(displayName.ifBlank { "Одноклассник" })
                        if (effectiveOverallRank > 0) add("#$effectiveOverallRank")
                        if (effectiveOverallAvg > 0.0) {
                            add(String.format(Locale.US, "%.2f", effectiveOverallAvg))
                        }
                        if (!loadState.isLoading) {
                            add("${loadState.entries.size} предм.")
                        }
                    }
                    Text(
                        text = subtitleParts.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (isCurrentUser) {
                            Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.NAME,
                                shape = RoundedCornerShape(6.dp),
                                blurRadius = 8.dp
                            )
                        } else {
                            Modifier
                        }
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (loadState.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(36.dp),
                            strokeWidth = 3.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Восстанавливаем дневник…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 4.dp,
                        bottom = 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Summary Header Card
                    item(key = "summary_header") {
                        DiarySummaryHeaderCard(
                            displayName = displayName,
                            isCurrentUser = isCurrentUser,
                            overallAvg = effectiveOverallAvg,
                            overallRank = effectiveOverallRank,
                            subjectsCount = loadState.entries.size,
                            totalReconstructedMarks = totalReconstructedMarks,
                            historyDaysLoaded = loadState.historyDaysLoaded,
                            period = loadState.effectivePeriod,
                            isBackfillRunning = isBackfillRunning,
                            backfillProgress = backfillProgress,
                            isDark = isDark
                        )
                    }

                    // Sort Toggle
                    if (sortedEntries.size > 1) {
                        item(key = "sort_toggle") {
                            M3ConnectedButtonGroup(
                                items = listOf(
                                    ClassmateDiarySortMode.ALPHABETICAL,
                                    ClassmateDiarySortMode.BY_AVERAGE
                                ),
                                selectedItem = sortMode,
                                onItemSelected = { sortMode = it },
                                label = { it.label },
                                scrollable = false,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    if (loadState.errorMessage != null) {
                        item(key = "error_diary") {
                            Surface(
                                shape = ExpressiveSheetCardShape,
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "Ошибка восстановления дневника",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = loadState.errorMessage.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    FilledTonalButton(
                                        onClick = { retryNonce += 1 },
                                        shape = PillShape,
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.error,
                                            contentColor = MaterialTheme.colorScheme.onError
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Повторить",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    } else if (sortedEntries.isEmpty()) {
                        item(key = "empty_diary") {
                            EmptyDiaryPlaceholderCard(
                                period = loadState.effectivePeriod,
                                isBackfillRunning = isBackfillRunning,
                                backfillProgress = backfillProgress,
                                onRequestScanAllSubjects = onRequestScanAllSubjects
                            )
                        }
                    } else {
                        items(
                            items = sortedEntries,
                            key = { "diary_subj_${it.subjectId}" }
                        ) { entry ->
                            val isExpanded = expandedSubjects[entry.subjectId] == true
                            ClassmateSubjectDiaryCard(
                                entry = entry,
                                isCurrentUser = isCurrentUser,
                                isExpanded = isExpanded,
                                isDark = isDark,
                                onToggleExpand = {
                                    expandedSubjects[entry.subjectId] = !isExpanded
                                }
                            )
                        }
                    }

                    // Disclaimer
                    item(key = "diary_disclaimer") {
                        Text(
                            text = ClassmateRatingDeltaStore.GENERAL_DISCLAIMER,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiarySummaryHeaderCard(
    displayName: String,
    isCurrentUser: Boolean,
    overallAvg: Double,
    overallRank: Int,
    subjectsCount: Int,
    totalReconstructedMarks: Int,
    historyDaysLoaded: Int,
    period: RatingDeltaPeriod,
    isBackfillRunning: Boolean,
    backfillProgress: Pair<Int, Int>?,
    isDark: Boolean
) {
    val (avgBg, avgFg) = averageColors(overallAvg, isDark)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = ExpressiveSheetCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                        color = when (overallRank) {
                            1 -> StarGold
                            2 -> Color(0xFFC0C0C0)
                            3 -> Color(0xFFCD7F32)
                            else -> MaterialTheme.colorScheme.primaryContainer
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = if (overallRank > 0) "#$overallRank" else "—",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (overallRank in 1..3) Color.White else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayName.ifBlank { "Одноклассник" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (isCurrentUser) {
                                Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.NAME,
                                    shape = RoundedCornerShape(6.dp),
                                    blurRadius = 9.dp
                                )
                            } else {
                                Modifier
                            }
                        )
                        Text(
                            text = "Период: ${period.title} • Предметов: $subjectsCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = PillShape,
                    color = avgBg,
                    modifier = if (isCurrentUser) {
                        Modifier.privacyCategoryBlur(
                            category = PrivacyMaskCategory.MARKS,
                            shape = PillShape,
                            blurRadius = 8.dp
                        )
                    } else {
                        Modifier
                    }
                ) {
                    Text(
                        text = if (overallAvg > 0.0) {
                            String.format(Locale.US, "%.2f", overallAvg)
                        } else {
                            "—"
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = avgFg
                    )
                }
            }

            // Metrics chips
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
                ) {
                    Text(
                        text = "Восстановлено оценок: $totalReconstructedMarks",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }

                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "История: ${formatDaysCount(historyDaysLoaded)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Backfill / accuracy hint
            if (isBackfillRunning) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val progressText = if (backfillProgress != null && backfillProgress.second > 0) {
                            "Загружаем снимки предметов (${backfillProgress.first}/${backfillProgress.second}) — точность обновится автоматически"
                        } else {
                            "Догружаем историю рейтинга — точность обновится автоматически"
                        }
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (backfillProgress != null && backfillProgress.second > 0) {
                        LinearProgressIndicator(
                            progress = {
                                (backfillProgress.first.toFloat() / backfillProgress.second.toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(PillShape),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            } else if (historyDaysLoaded < 10) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Чем больше дней истории загружено за учебный год, тем точнее восстанавливаются оценки и их веса.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDiaryPlaceholderCard(
    period: RatingDeltaPeriod,
    isBackfillRunning: Boolean,
    backfillProgress: Pair<Int, Int>?,
    onRequestScanAllSubjects: (() -> Unit)?
) {
    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Rounded.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = "Нет данных по предметам",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "В локальной базе пока нет снимков рейтинга по предметам за период «${period.title}». Запустите проверку предметов, чтобы восстановить оценки одноклассника.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (onRequestScanAllSubjects != null) {
                FilledTonalButton(
                    onClick = onRequestScanAllSubjects,
                    enabled = !isBackfillRunning,
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    if (isBackfillRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isBackfillRunning && backfillProgress != null) {
                            "Проверка предметов (${backfillProgress.first}/${backfillProgress.second})…"
                        } else {
                            "Проверить все предметы"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClassmateSubjectDiaryCard(
    entry: ClassmateSubjectDiaryEntry,
    isCurrentUser: Boolean,
    isExpanded: Boolean,
    isDark: Boolean,
    onToggleExpand: () -> Unit
) {
    val (avgBg, avgFg) = averageColors(entry.currentAvg, isDark)
    val subjectConfidence = resolveSubjectConfidence(entry)
    val (confLabel, confBg, confFg) = confidencePillSpec(subjectConfidence, isDark)
    val hasTimeline = entry.events.isNotEmpty()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ExpressiveSheetCardShape)
            .clickable { onToggleExpand() },
        shape = ExpressiveSheetCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: subject title + pills + average + expand chevron
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = ClassmateRatingDeltaStore.sanitizeSubjectDisplayName(
                            entry.subjectName,
                            fallback = "Профильный предмет"
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        entry.currentRank?.takeIf { it > 0 }?.let { rank ->
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest
                            ) {
                                Text(
                                    text = "#$rank в классе",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Surface(
                            shape = PillShape,
                            color = confBg
                        ) {
                            Text(
                                text = confLabel,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = confFg
                            )
                        }

                        entry.estimatedTotalWeight?.takeIf { it > 0 }?.let { totalW ->
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = "W=$totalW",
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = PillShape,
                        color = avgBg,
                        modifier = if (isCurrentUser) {
                            Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.MARKS,
                                shape = PillShape,
                                blurRadius = 8.dp
                            )
                        } else {
                            Modifier
                        }
                    ) {
                        Text(
                            text = if (entry.currentAvg > 0.0) {
                                String.format(Locale.US, "%.2f", entry.currentAvg)
                            } else {
                                "—"
                            },
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = avgFg
                        )
                    }
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (isExpanded) "Свернуть" else "Развернуть",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Compact 5-per-row grid of reconstructed marks
            if (entry.marks.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isCurrentUser) {
                                Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.MARKS,
                                    shape = RoundedCornerShape(10.dp),
                                    blurRadius = 9.dp
                                )
                            } else {
                                Modifier
                            }
                        ),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    entry.marks.chunked(5).forEach { rowMarks ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowMarks.forEach { diaryMark ->
                                ReconstructedMarkChip(
                                    diaryMark = diaryMark,
                                    isDark = isDark,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat((5 - rowMarks.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else if (entry.composition != null) {
                // Fallback when only 1 snapshot exists: show estimated mark counts
                val comp = entry.composition
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isCurrentUser) {
                                Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.MARKS,
                                    shape = RoundedCornerShape(8.dp),
                                    blurRadius = 8.dp
                                )
                            } else {
                                Modifier
                            }
                        ),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        5 to comp.count5,
                        4 to comp.count4,
                        3 to comp.count3,
                        2 to comp.count2
                    ).filter { it.second > 0 }.forEach { (grade, count) ->
                        val (bg, fg) = gradeColors(grade, isDark)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = bg
                        ) {
                            Text(
                                text = "$grade ×$count",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = fg
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Недостаточно снимков для пошагового восстановления оценок (дней: ${entry.daysTracked})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Expandable day-by-day timeline
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Хронология по дням",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Дней в базе: ${entry.daysTracked}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (!hasTimeline) {
                        Text(
                            text = "Пока зафиксирован только текущий средний балл. По мере накопления ежедневных снимков здесь появится история выставления и изменения оценок.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isCurrentUser) {
                                        Modifier.privacyCategoryBlur(
                                            category = PrivacyMaskCategory.MARKS,
                                            shape = RoundedCornerShape(10.dp),
                                            blurRadius = 8.dp
                                        )
                                    } else {
                                        Modifier
                                    }
                                ),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            entry.events.asReversed().forEach { event ->
                                TimelineEventRow(
                                    event = event,
                                    isDark = isDark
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
private fun ReconstructedMarkChip(
    diaryMark: ReconstructedDiaryMark,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = gradeColors(diaryMark.mark, isDark)
    val shortDate = formatShortIsoDate(diaryMark.dateIso)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = bg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = diaryMark.mark.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = fg,
                    maxLines = 1,
                    softWrap = false
                )
                if (diaryMark.weight > 1) {
                    Text(
                        text = "×${diaryMark.weight}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = fg.copy(alpha = 0.85f),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 1.dp, bottom = 1.dp)
                    )
                }
            }
            if (shortDate.isNotBlank()) {
                Text(
                    text = shortDate,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                    color = fg.copy(alpha = 0.72f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimelineEventRow(
    event: ReconstructedMarkEvent,
    isDark: Boolean
) {
    val (kindLabel, kindBg, kindFg) = eventKindSpec(event.kind, isDark)
    val dateText = formatDisplayIsoDate(event.dateIso)
    val avgTransition = when {
        event.kind == TrajectoryEventKind.PERIOD_RESET -> {
            "→ ${String.format(Locale.US, "%.2f", event.afterAvg)}"
        }
        event.beforeAvg > 0.0 -> {
            "${String.format(Locale.US, "%.2f", event.beforeAvg)} → ${String.format(Locale.US, "%.2f", event.afterAvg)}"
        }
        else -> {
            "0.00 → ${String.format(Locale.US, "%.2f", event.afterAvg)}"
        }
    }
    val marksSummary = formatEventMarksSummary(event)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (dateText.isNotBlank()) {
                        Text(
                            text = dateText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Surface(
                        shape = PillShape,
                        color = kindBg
                    ) {
                        Text(
                            text = kindLabel,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = kindFg
                        )
                    }
                    if (event.overallConfirmed) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = "Подтверждено общим рейтингом",
                            tint = if (isDark) ScoreGreenDark else ScoreGreenLight,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Text(
                    text = marksSummary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Балл: $avgTransition",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val (stepConfLabel, _, stepConfFg) = confidencePillSpec(event.confidence, isDark)
                Text(
                    text = "W=${event.cumulativeWeight} • $stepConfLabel",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = stepConfFg
                )
            }
        }
    }
}

private fun resolveSubjectConfidence(entry: ClassmateSubjectDiaryEntry): TrajectoryStepConfidence {
    return when {
        entry.isExactTrajectory ||
            entry.confidence == ClassmateRatingDeltaStore.CONFIDENCE_EXACT ||
            entry.confidenceScore >= 0.85 -> TrajectoryStepConfidence.HIGH
        entry.confidence == ClassmateRatingDeltaStore.CONFIDENCE_HIGH ||
            entry.confidenceScore >= 0.65 -> TrajectoryStepConfidence.MEDIUM
        else -> TrajectoryStepConfidence.LOW
    }
}

@Composable
private fun confidencePillSpec(
    confidence: TrajectoryStepConfidence,
    isDark: Boolean
): Triple<String, Color, Color> = when (confidence) {
    TrajectoryStepConfidence.HIGH -> Triple(
        "Точно",
        if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight,
        if (isDark) ScoreGreenDark else ScoreGreenLight
    )
    TrajectoryStepConfidence.MEDIUM -> Triple(
        "~Точно",
        if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight,
        if (isDark) ScoreBlueDark else ScoreBlueLight
    )
    TrajectoryStepConfidence.LOW -> Triple(
        "Оценка",
        if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight,
        if (isDark) ScoreOrangeDark else ScoreOrangeLight
    )
}

@Composable
private fun eventKindSpec(
    kind: TrajectoryEventKind,
    isDark: Boolean
): Triple<String, Color, Color> = when (kind) {
    TrajectoryEventKind.ADDED -> Triple(
        "Поставлена",
        if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight,
        if (isDark) ScoreGreenDark else ScoreGreenLight
    )
    TrajectoryEventKind.EDITED -> Triple(
        "Исправлена",
        if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight,
        if (isDark) ScoreBlueDark else ScoreBlueLight
    )
    TrajectoryEventKind.DELETED -> Triple(
        "Удалена",
        if (isDark) ScoreRedContainerDark else ScoreRedContainerLight,
        if (isDark) ScoreRedDark else ScoreRedLight
    )
    TrajectoryEventKind.NEUTRAL_INFERRED -> Triple(
        "Нейтральная оценка",
        if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight,
        if (isDark) ScoreOrangeDark else ScoreOrangeLight
    )
    TrajectoryEventKind.PERIOD_RESET -> Triple(
        "Новый период",
        MaterialTheme.colorScheme.tertiaryContainer,
        MaterialTheme.colorScheme.onTertiaryContainer
    )
}

@Composable
private fun averageColors(avg: Double, isDark: Boolean): Pair<Color, Color> = when {
    !avg.isFinite() || avg <= 0.0 -> {
        MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    avg >= 4.5 -> {
        (if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight) to
            (if (isDark) ScoreGreenDark else ScoreGreenLight)
    }
    avg >= 3.5 -> {
        (if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight) to
            (if (isDark) ScoreBlueDark else ScoreBlueLight)
    }
    avg >= 2.5 -> {
        (if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight) to
            (if (isDark) ScoreOrangeDark else ScoreOrangeLight)
    }
    else -> {
        (if (isDark) ScoreRedContainerDark else ScoreRedContainerLight) to
            (if (isDark) ScoreRedDark else ScoreRedLight)
    }
}

@Composable
private fun gradeColors(grade: Int, isDark: Boolean): Pair<Color, Color> = when (grade) {
    5 -> (if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight) to
        (if (isDark) ScoreGreenDark else ScoreGreenLight)
    4 -> (if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight) to
        (if (isDark) ScoreBlueDark else ScoreBlueLight)
    3 -> (if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight) to
        (if (isDark) ScoreOrangeDark else ScoreOrangeLight)
    else -> (if (isDark) ScoreRedContainerDark else ScoreRedContainerLight) to
        (if (isDark) ScoreRedDark else ScoreRedLight)
}

private fun formatEventMarksSummary(event: ReconstructedMarkEvent): String {
    fun fmtPart(mark: Int, weight: Int): String = if (weight > 1) "$mark×$weight" else "$mark"
    return when (event.kind) {
        TrajectoryEventKind.ADDED,
        TrajectoryEventKind.NEUTRAL_INFERRED,
        TrajectoryEventKind.PERIOD_RESET -> {
            event.marks.joinToString(", ") { "+${fmtPart(it.mark, it.weight)}" }.ifBlank { "—" }
        }
        TrajectoryEventKind.EDITED -> {
            val prev = event.previousMark?.let { fmtPart(it.mark, it.weight) } ?: "?"
            val next = event.marks.firstOrNull()?.let { fmtPart(it.mark, it.weight) } ?: "?"
            "$prev → $next"
        }
        TrajectoryEventKind.DELETED -> {
            val prev = event.previousMark?.let { fmtPart(it.mark, it.weight) } ?: "?"
            "−$prev"
        }
    }
}

private fun formatShortIsoDate(iso: String): String {
    val clean = iso.substringBefore("T").trim()
    val parts = clean.split("-")
    return if (parts.size == 3) "${parts[2]}.${parts[1]}" else ""
}

private fun formatDisplayIsoDate(iso: String): String {
    val clean = iso.substringBefore("T").trim()
    val parts = clean.split("-")
    return if (parts.size == 3) "${parts[2]}.${parts[1]}.${parts[0]}" else clean
}

private fun formatDaysCount(days: Int): String {
    val mod100 = days % 100
    val mod10 = days % 10
    val word = when {
        mod100 in 11..14 -> "дней"
        mod10 == 1 -> "день"
        mod10 in 2..4 -> "дня"
        else -> "дней"
    }
    return "$days $word"
}

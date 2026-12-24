package ru.mesh.expressive.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ru.mesh.expressive.data.repository.CdzResultUrl
import ru.mesh.expressive.service.CdzBackgroundSolveService
import ru.mesh.expressive.service.CdzRestAutoFinishService
import ru.mesh.expressive.service.CdzSolvedStatsStore
import ru.mesh.expressive.ui.theme.PillShape
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Компактная плашка текущей фоновой задачи ЦДЗ под верхней панелью.
 * В простое полностью скрыта; накопленная история открывается отдельно по запросу.
 */
@Composable
fun CdzTopStatsPill(
    onOpenStatsSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val liveStatus by CdzBackgroundSolveService.liveSolveStatus.collectAsState()
    val failedItems by CdzBackgroundSolveService.lastFailedItems.collectAsState()
    val remainingSec by CdzRestAutoFinishService.remainingSeconds.collectAsState()
    val activeTestTitle by CdzRestAutoFinishService.activeTestTitle.collectAsState()
    val activePageUrl by CdzRestAutoFinishService.activePageUrl.collectAsState()
    val isTimerFinishing by CdzRestAutoFinishService.isFinishing.collectAsState()
    val isTimerActive = remainingSec != null || isTimerFinishing

    var wasRunning by remember { mutableStateOf(liveStatus.isRunning) }
    var recentBatchSummary by remember { mutableStateOf<String?>(null) }
    var dismissedError by remember { mutableStateOf(false) }

    LaunchedEffect(failedItems) {
        if (failedItems.isNotEmpty()) {
            dismissedError = false
        }
    }

    LaunchedEffect(liveStatus.isRunning) {
        if (liveStatus.isRunning) {
            wasRunning = true
            recentBatchSummary = null
        } else if (wasRunning) {
            wasRunning = false
            if (failedItems.isEmpty()) {
                val summary = when {
                    liveStatus.recentResults.isNotEmpty() -> {
                        val okResults = liveStatus.recentResults.filter { it.error == null }
                        if (okResults.isEmpty()) {
                            null
                        } else {
                            val pcts = okResults.mapNotNull { r ->
                                if (r.gotScore != null && r.maxScore != null && r.maxScore > 0) {
                                    ((r.gotScore.toDouble() / r.maxScore) * 100.0).roundToInt()
                                } else {
                                    null
                                }
                            }
                            val avg = pcts.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
                            buildString {
                                append("Пачка ЦДЗ готова: ${okResults.size}")
                                if (avg != null) {
                                    append(" · $avg%")
                                }
                            }
                        }
                    }
                    liveStatus.doneCount > 0 -> {
                        val total = liveStatus.totalCount.coerceAtLeast(liveStatus.doneCount)
                        "Сборка ЦДЗ готова: ${liveStatus.doneCount}/$total"
                    }
                    else -> null
                }
                if (summary != null) {
                    recentBatchSummary = summary
                    delay(7_500L)
                    recentBatchSummary = null
                }
            }
        }
    }

    val hasFailedIdle = !liveStatus.isRunning && !isTimerActive && failedItems.isNotEmpty() && !dismissedError
    val hasBatchSummary = !liveStatus.isRunning && !isTimerActive && !hasFailedIdle && recentBatchSummary != null
    val shouldShow = liveStatus.isRunning || isTimerActive || hasFailedIdle || hasBatchSummary

    AnimatedVisibility(
        visible = shouldShow,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            shape = PillShape,
            color = when {
                isTimerActive -> MaterialTheme.colorScheme.tertiaryContainer
                liveStatus.isRunning -> MaterialTheme.colorScheme.primaryContainer
                hasFailedIdle -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f)
                else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.88f)
            },
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(PillShape)
                .clickable { onOpenStatsSheet() },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isTimerActive) {
                    if (isTimerFinishing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    val timerTitle = activeTestTitle.ifBlank {
                        if (activePageUrl.isNotBlank()) "ЦДЗ" else "ЦДЗ"
                    }
                    Text(
                        text = timerTitle,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.tertiary,
                    ) {
                        Text(
                            text = if (isTimerFinishing) {
                                "Сдаю по таймеру…"
                            } else {
                                formatTimerCountdown(remainingSec ?: 0L)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                } else if (liveStatus.isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val progressPrefix = if (liveStatus.totalCount > 0) {
                        val currentStep = (liveStatus.doneCount + 1).coerceAtMost(liveStatus.totalCount)
                        "ЦДЗ: $currentStep/${liveStatus.totalCount}"
                    } else {
                        "ЦДЗ"
                    }
                    val detail = listOf(
                        liveStatus.currentTitle.takeIf { it.isNotBlank() && !it.startsWith("ЦДЗ ") },
                        liveStatus.currentAction.takeIf { it.isNotBlank() },
                    ).filterNotNull().joinToString(" · ")
                    Text(
                        text = if (detail.isNotBlank()) "$progressPrefix · $detail" else "$progressPrefix · решаю…",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else if (hasFailedIdle) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Ошибка в пачке ЦДЗ (${failedItems.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .clip(PillShape)
                            .clickable {
                                val itemsToRetry = failedItems.toList()
                                CdzBackgroundSolveService.clearLastFailedItems()
                                if (itemsToRetry.isNotEmpty()) {
                                    CdzBackgroundSolveService.startExportCollagesForItems(
                                        context = context,
                                        items = itemsToRetry,
                                    )
                                }
                            },
                    ) {
                        Text(
                            text = "Повторить",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onError,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    IconButton(
                        onClick = { dismissedError = true },
                        modifier = Modifier.size(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Скрыть",
                            tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.75f),
                            modifier = Modifier.size(15.dp),
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = recentBatchSummary.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { recentBatchSummary = null },
                        modifier = Modifier.size(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Скрыть",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Подробная шторка статистики решённых в фоне ЦДЗ (сводка + хронологический список).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CdzSolvedStatsBottomSheet(
    onOpenResult: (url: String, title: String) -> Unit,
    onDismiss: () -> Unit,
    onOpenCdz: ((url: String, title: String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val liveStatus by CdzBackgroundSolveService.liveSolveStatus.collectAsState()
    val records by CdzSolvedStatsStore.recordsFlow.collectAsState()
    val failedItems by CdzBackgroundSolveService.lastFailedItems.collectAsState()
    val failedSummary by CdzBackgroundSolveService.lastFailedSummary.collectAsState()
    val remainingSec by CdzRestAutoFinishService.remainingSeconds.collectAsState()
    val activeTestTitle by CdzRestAutoFinishService.activeTestTitle.collectAsState()
    val activePageUrl by CdzRestAutoFinishService.activePageUrl.collectAsState()
    val isTimerFinishing by CdzRestAutoFinishService.isFinishing.collectAsState()
    val isTimerActive = remainingSec != null || isTimerFinishing

    LaunchedEffect(Unit) {
        CdzSolvedStatsStore.loadAll(context)
    }

    val nowMs = remember(records) { System.currentTimeMillis() }
    val todayCount = remember(records, nowMs) {
        val dayAgo = nowMs - 24L * 60L * 60L * 1000L
        records.count { it.timestampMs >= dayAgo }
    }
    val weekCount = remember(records, nowMs) {
        val weekAgo = nowMs - 7L * 24L * 60L * 60L * 1000L
        records.count { it.timestampMs >= weekAgo }
    }
    val avgPct = remember(records) {
        val pcts = records.mapNotNull { it.percentage }
        if (pcts.isEmpty()) null else pcts.average().roundToInt()
    }
    val totalGot = remember(records) { records.sumOf { it.gotScore ?: 0 } }
    val totalMax = remember(records) { records.sumOf { it.maxScore ?: 0 } }
    val dateFormatter = remember { SimpleDateFormat("dd.MM · HH:mm", Locale.getDefault()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        windowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Статистика решённых ЦДЗ",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (records.isNotEmpty()) {
                    TextButton(
                        onClick = { CdzSolvedStatsStore.clearAll(context) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Очистить", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (isTimerActive) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (isTimerFinishing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Timer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Активный таймер сдачи ЦДЗ",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                                )
                                Text(
                                    text = activeTestTitle.ifBlank { "ЦДЗ" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.tertiary,
                            ) {
                                Text(
                                    text = if (isTimerFinishing) {
                                        "Сдаю…"
                                    } else {
                                        formatTimerCountdown(remainingSec ?: 0L)
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (activePageUrl.isNotBlank()) {
                                FilledTonalButton(
                                    onClick = {
                                        val label = activeTestTitle.ifBlank { "ЦДЗ" }
                                        onDismiss()
                                        if (onOpenCdz != null) {
                                            onOpenCdz(activePageUrl, label)
                                        } else {
                                            onOpenResult(activePageUrl, label)
                                        }
                                    },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Открыть ЦДЗ",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { CdzRestAutoFinishService.cancel(context) },
                                shape = PillShape,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Отменить",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            if (liveStatus.isRunning) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = liveStatus.currentTitle.ifBlank { "Фоновое решение ЦДЗ" },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = liveStatus.currentAction.ifBlank { "Выполняется…" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                )
                            }
                            FilledTonalButton(
                                onClick = { CdzBackgroundSolveService.stop(context) },
                                shape = PillShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Стоп", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (liveStatus.totalCount > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (liveStatus.doneCount.toFloat() / liveStatus.totalCount.coerceAtLeast(1).toFloat())
                                        .coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            if (!liveStatus.isRunning && failedItems.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.90f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Ошибок в последней пачке: ${failedItems.size}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { CdzBackgroundSolveService.clearLastFailedItems() },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Скрыть",
                                    tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.75f),
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                        val reasonLines = remember(failedItems, failedSummary) {
                            if (failedSummary.isNotEmpty()) {
                                failedSummary.take(3)
                            } else {
                                failedItems.take(3).map { it.title.ifBlank { "ЦДЗ" } }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            reasonLines.forEach { line ->
                                Text(
                                    text = "• $line",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val totalReasons = failedSummary.size.takeIf { it > 0 } ?: failedItems.size
                            if (totalReasons > reasonLines.size) {
                                Text(
                                    text = "и ещё ${totalReasons - reasonLines.size}…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.75f),
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                val itemsToRetry = failedItems.toList()
                                CdzBackgroundSolveService.clearLastFailedItems()
                                if (itemsToRetry.isNotEmpty()) {
                                    CdzBackgroundSolveService.startExportCollagesForItems(
                                        context = context,
                                        items = itemsToRetry,
                                    )
                                }
                            },
                            shape = PillShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Собрать коллажи для упавших",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            // 4 сводные карточки
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CdzStatMiniCard(
                    label = "Всего решено",
                    value = "${records.size}",
                    modifier = Modifier.weight(1f),
                )
                CdzStatMiniCard(
                    label = "24ч / 7 дн.",
                    value = "$todayCount / $weekCount",
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CdzStatMiniCard(
                    label = "Средняя точность",
                    value = if (avgPct != null) "$avgPct%" else "—",
                    modifier = Modifier.weight(1f),
                )
                CdzStatMiniCard(
                    label = "Сумма баллов",
                    value = if (totalMax > 0) "$totalGot из $totalMax" else "—",
                    modifier = Modifier.weight(1f),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            if (records.isEmpty()) {
                Text(
                    text = "Пока нет записей о фоновых решениях ЦДЗ. Запустите «Магическое решение ЦДЗ (в фоне)» или «Коллажи + JSON (в фоне)».",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(records, key = { it.id }) { rec ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = rec.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        val scoreText = when {
                                            rec.gotScore != null && rec.maxScore != null && rec.maxScore > 0 -> {
                                                val p = rec.percentage ?: ((rec.gotScore.toDouble() / rec.maxScore) * 100.0).roundToInt()
                                                "${rec.gotScore} из ${rec.maxScore} · $p%"
                                            }
                                            else -> "Сдано"
                                        }
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                        ) {
                                            Text(
                                                text = scoreText,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                        ) {
                                            Text(
                                                text = if (rec.isGiftOrTournament) "Подарки / Турнир" else "ДЗ",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                        Text(
                                            text = dateFormatter.format(Date(rec.timestampMs)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(vertical = 2.dp),
                                        )
                                    }
                                }
                                val validResultUrl = rec.resultUrl?.takeIf { CdzResultUrl.isResultUrl(it) }
                                if (validResultUrl != null) {
                                    IconButton(
                                        onClick = { onOpenResult(validResultUrl, rec.title) },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.OpenInNew,
                                            contentDescription = "Открыть результат",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun CdzStatMiniCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun formatTimerCountdown(totalSec: Long): String {
    val safe = totalSec.coerceAtLeast(0L)
    val h = safe / 3600L
    val m = (safe % 3600L) / 60L
    val s = safe % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

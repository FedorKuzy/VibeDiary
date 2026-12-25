package ru.mesh.expressive.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import ru.mesh.expressive.data.local.StudyTrackerHelper
import ru.mesh.expressive.data.local.StudyTrackerStore
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.PillShape
import java.time.LocalDate

/**
 * Трекер учёбы в стиле Yeolpumta (YPT):
 * - Таймер / Помодоро с привязкой к предмету и волнистым прогрессом M3 Expressive
 * - 12-недельная GitHub-тепловая карта интенсивности учёбы + стрик
 * - D-Day счётчики до ЕГЭ / ОГЭ / контрольных / каникул
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyTrackerSheet(
    subjects: List<String>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(context) { StudyTrackerStore.ensureLoaded(context) }
    val trackerState by StudyTrackerStore.state.collectAsState()

    val subjectOptions = remember(subjects) {
        (listOf("Самоподготовка", "ЕГЭ / ОГЭ") + subjects.filter { it.isNotBlank() }).distinct().take(18)
    }
    var selectedSubject by remember(subjectOptions) { mutableStateOf(subjectOptions.first()) }
    var targetMinutes by remember { mutableIntStateOf(25) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var isRunning by remember { mutableStateOf(false) }

    var showAddDDay by remember { mutableStateOf(false) }
    var dDayTitle by remember { mutableStateOf("") }
    var dDayDate by remember { mutableStateOf(LocalDate.now().plusDays(14).toString()) }
    var dDayEmoji by remember { mutableStateOf("🎯") }

    LaunchedEffect(isRunning) {
        while (isRunning) {
            delay(1000L)
            elapsedSec += 1
        }
    }

    val minutesByDate = remember(trackerState.logs) { StudyTrackerHelper.minutesByDate(trackerState.logs) }
    val todayMin = minutesByDate[LocalDate.now().toString()] ?: 0
    val totalMin = remember(trackerState.logs) { trackerState.logs.sumOf { it.minutes } }
    val streakDays = remember(minutesByDate) { StudyTrackerHelper.computeCurrentStreakDays(minutesByDate) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ExpressiveBottomSheetShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Заголовок
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Timer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Трекер учёбы и D-Day",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Сегодня: $todayMin мин • Всего: ${totalMin / 60} ч ${totalMin % 60} мин",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (streakDays > 0) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocalFireDepartment,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "$streakDays дн.",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            // 1. Таймер / Помодоро по предмету
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        subjectOptions.forEach { subj ->
                            FilterChip(
                                selected = selectedSubject == subj,
                                onClick = { selectedSubject = subj },
                                label = { Text(subj, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }

                    val mins = elapsedSec / 60
                    val secs = elapsedSec % 60
                    val targetSec = (targetMinutes * 60).coerceAtLeast(60)
                    val progress = (elapsedSec.toFloat() / targetSec.toFloat()).coerceIn(0f, 1f)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = String.format(java.util.Locale.US, "%02d:%02d", mins, secs),
                            style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(15, 25, 45, 60).forEach { preset ->
                                FilterChip(
                                    selected = targetMinutes == preset,
                                    onClick = { targetMinutes = preset },
                                    label = { Text("${preset}м") }
                                )
                            }
                        }
                    }

                    ExpressiveWavyProgressBar(
                        progress = progress,
                        animate = isRunning
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { isRunning = !isRunning },
                            modifier = Modifier.weight(1f),
                            shape = PillShape
                        ) {
                            Icon(
                                imageVector = if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isRunning) "Пауза" else "Старт")
                        }
                        FilledTonalButton(
                            onClick = {
                                val loggedMin = ((elapsedSec + 30) / 60).coerceAtLeast(1)
                                StudyTrackerStore.logStudyMinutes(context, selectedSubject, loggedMin)
                                isRunning = false
                                elapsedSec = 0
                            },
                            enabled = elapsedSec >= 10,
                            shape = PillShape
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Сохранить")
                        }
                        OutlinedButton(
                            onClick = {
                                StudyTrackerStore.logStudyMinutes(context, selectedSubject, targetMinutes)
                            },
                            shape = PillShape
                        ) {
                            Text("+${targetMinutes}м")
                        }
                    }
                }
            }

            // 2. 12-недельная тепловая карта (GitHub-style)
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Тепловая карта учёбы (12 недель)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    val today = remember { LocalDate.now() }
                    val weeksCount = 12
                    val startDate = remember(today) { today.minusDays((weeksCount * 7 - 1).toLong()) }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (w in 0 until weeksCount) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (d in 0 until 7) {
                                    val cellDate = startDate.plusDays((w * 7 + d).toLong())
                                    val cellMin = minutesByDate[cellDate.toString()] ?: 0
                                    val level = StudyTrackerHelper.heatmapLevel(cellMin)
                                    val cellColor = when (level) {
                                        0 -> MaterialTheme.colorScheme.surfaceContainerHighest
                                        1 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                        2 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.52f)
                                        3 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(cellColor)
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Меньше",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(0f, 0.28f, 0.52f, 0.78f, 1f).forEach { a ->
                                val c = if (a == 0f) MaterialTheme.colorScheme.surfaceContainerHighest
                                else MaterialTheme.colorScheme.primary.copy(alpha = a)
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(c)
                                )
                            }
                        }
                        Text(
                            text = "Больше",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 3. D-Day счётчики
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EventAvailable,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "D-Day счётчики",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                FilledTonalButton(
                    onClick = { showAddDDay = true },
                    shape = PillShape
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Добавить")
                }
            }

            if (trackerState.dDays.isEmpty()) {
                Text(
                    text = "Добавь дату экзамена (ЕГЭ/ОГЭ), важной контрольной или каникул — счётчик покажет точный остаток дней.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                trackerState.dDays.forEach { ev ->
                    val diff = StudyTrackerHelper.daysUntil(ev.targetDateIso)
                    val badgeText = when {
                        diff == null -> ev.targetDateIso
                        diff > 0 -> "D-$diff"
                        diff == 0L -> "СЕГОДНЯ"
                        else -> "D+${-diff}"
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(ev.emoji, style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ev.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = ev.targetDateIso,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = PillShape,
                                color = if (diff != null && diff in 0..7) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                }
                            ) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (diff != null && diff in 0..7) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            IconButton(onClick = { StudyTrackerStore.removeDDay(context, ev.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Удалить",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDDay) {
        AlertDialog(
            onDismissRequest = { showAddDDay = false },
            title = { Text("Новый D-Day счётчик") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = dDayTitle,
                        onValueChange = { dDayTitle = it },
                        label = { Text("Событие (например, ЕГЭ Математика)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = dDayDate,
                        onValueChange = { dDayDate = it },
                        label = { Text("Дата (ГГГГ-ММ-ДД)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("🎯", "🔥", "📚", "🏆", "✈️").forEach { em ->
                            FilterChip(
                                selected = dDayEmoji == em,
                                onClick = { dDayEmoji = em },
                                label = { Text(em) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        StudyTrackerStore.addDDay(context, dDayTitle, dDayDate, dDayEmoji)
                        dDayTitle = ""
                        showAddDDay = false
                    },
                    enabled = dDayTitle.isNotBlank()
                ) {
                    Text("Добавить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDDay = false }) { Text("Отмена") }
            }
        )
    }
}

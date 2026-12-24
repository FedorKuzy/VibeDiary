package ru.mesh.expressive.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.local.CdzAnswersBankStore
import ru.mesh.expressive.data.local.CdzBankEntry
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveSheetCardShape
import ru.mesh.expressive.ui.theme.LocalIsDarkTheme
import ru.mesh.expressive.ui.theme.PillShape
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CdzAnswersBankSheet(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberExpressiveHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val allEntries by CdzAnswersBankStore.entries.collectAsState()

    var query by remember { mutableStateOf("") }
    var selectedSubject by remember { mutableStateOf<String?>(null) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        CdzAnswersBankStore.ensureLoaded(context)
    }

    val subjects = remember(allEntries) {
        CdzAnswersBankStore.availableSubjects(allEntries)
    }
    val activeSubject = selectedSubject?.takeIf { sel ->
        subjects.any { it.equals(sel, ignoreCase = true) }
    }
    val filteredEntries = remember(allEntries, query, activeSubject) {
        CdzAnswersBankStore.search(
            entries = allEntries,
            query = query,
            subjectFilter = activeSubject,
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Заголовок + счётчик + очистка
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MenuBook,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Банк ответов ЦДЗ",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (allEntries.isEmpty()) {
                                "Офлайн-шпаргалка из решённых тестов"
                            } else {
                                "Сохранено вопросов: ${allEntries.size} (до ${CdzAnswersBankStore.MAX_ENTRIES})"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (allEntries.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            haptics.tap()
                            showClearConfirm = true
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Очистить банк ответов",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Поиск
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = PillShape,
                placeholder = {
                    Text(
                        text = "Поиск по вопросу, ответу или теме...",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                trailingIcon = {
                    if (query.isNotBlank()) {
                        IconButton(onClick = {
                            haptics.tap()
                            query = ""
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Очистить поиск",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
            )

            // Фильтр по предметам
            if (subjects.size >= 2) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    item(key = "bank_subj_all") {
                        FilterChip(
                            selected = activeSubject == null,
                            onClick = {
                                haptics.tabSwitch()
                                selectedSubject = null
                            },
                            label = { Text("Все (${allEntries.size})") },
                            shape = PillShape,
                        )
                    }
                    items(subjects, key = { "bank_subj_$it" }) { subj ->
                        val count = remember(allEntries, subj) {
                            allEntries.count { it.subject.equals(subj, ignoreCase = true) }
                        }
                        val isSelected = activeSubject.equals(subj, ignoreCase = true)
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                haptics.tabSwitch()
                                selectedSubject = if (isSelected) null else subj
                            },
                            label = { Text("$subj • $count") },
                            shape = PillShape,
                        )
                    }
                }
            }

            // Список карточек
            if (allEntries.isEmpty()) {
                ExpressiveEmptyState(
                    title = "Банк ответов пока пуст",
                    subtitle = "После завершения любого ЦДЗ вопросы и сохранённые ответы автоматически появятся здесь для быстрого поиска перед контрольной",
                    icon = Icons.Rounded.MenuBook,
                )
            } else if (filteredEntries.isEmpty()) {
                ExpressiveEmptyState(
                    title = "Ничего не найдено",
                    subtitle = "Попробуйте изменить запрос или снять фильтр по предмету",
                    icon = Icons.Rounded.Search,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(filteredEntries, key = { it.id }) { entry ->
                        CdzBankEntryCard(
                            entry = entry,
                            expanded = expandedId == entry.id,
                            onToggleExpand = {
                                haptics.tap()
                                expandedId = if (expandedId == entry.id) null else entry.id
                            },
                            onCopy = {
                                haptics.tap()
                                copyToClipboard(context, entry)
                            },
                            onDelete = {
                                haptics.tap()
                                CdzAnswersBankStore.deleteEntry(context, entry.id)
                            },
                        )
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("Очистить банк ответов?") },
            text = {
                Text("Все сохранённые вопросы и ответы (${allEntries.size}) будут удалены с устройства.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.confirm()
                        CdzAnswersBankStore.clearAll(context)
                        showClearConfirm = false
                    }
                ) {
                    Text("Очистить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Отмена")
                }
            },
        )
    }
}

@Composable
private fun CdzBankEntryCard(
    entry: CdzBankEntry,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val isDark = LocalIsDarkTheme.current
    val dateStr = remember(entry.savedAtMs) {
        if (entry.savedAtMs > 0L) {
            SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(entry.savedAtMs))
        } else {
            ""
        }
    }

    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = 0.75.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                )
            )
            .clickable(onClick = onToggleExpand),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = entry.subject,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    entry.scorePercent?.let { pct ->
                        val (bg, fg) = when {
                            pct >= 80 -> if (isDark) ScoreGreenContainerDark to ScoreGreenDark else ScoreGreenContainerLight to ScoreGreenLight
                            pct >= 50 -> if (isDark) ScoreOrangeContainerDark to ScoreOrangeDark else ScoreOrangeContainerLight to ScoreOrangeLight
                            else -> if (isDark) ScoreRedContainerDark to ScoreRedDark else ScoreRedContainerLight to ScoreRedLight
                        }
                        Surface(shape = PillShape, color = bg) {
                            Text(
                                text = "$pct%",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = fg,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Свернуть" else "Развернуть",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            Text(
                text = entry.questionText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Ответ",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = entry.answerText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (expanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = entry.testTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (dateStr.isNotBlank()) {
                            Text(
                                text = "Сохранено $dateStr",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = onCopy,
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Скопировать",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        IconButton(onClick = onDelete) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Удалить запись",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, entry: CdzBankEntry) {
    val payload = buildString {
        append(entry.questionText)
        append("\nОтвет: ")
        append(entry.answerText)
    }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("Ответ ЦДЗ", payload))
    Toast.makeText(context, "Ответ скопирован", Toast.LENGTH_SHORT).show()
}

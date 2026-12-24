package ru.mesh.expressive.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeBackupManager
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.PillShape
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class VibeBackupSheetMode(val labelRu: String) {
    FULL_BACKUP("Бэкап .vibe"),
    RATING_MERGE("Слияние рейтингов")
}

/**
 * M3 Expressive шит «Сейф-бэкап .vibe и слияние архивов рейтинга» (v5.3.0).
 *
 * 2 режима:
 * 1) Полный бэкап `.vibe` (сохранить в файл / поделиться / скопировать / восстановить)
 * 2) Слияние архива рейтингов с одноклассником (анонимизированный экспорт + бесконфликтный импорт)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VibeBackupSheet(
    sessionManager: SessionManager,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptics = rememberExpressiveHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedMode by remember { mutableStateOf(VibeBackupSheetMode.FULL_BACKUP) }
    var statsRefreshKey by remember { mutableIntStateOf(0) }
    var statusBannerText by remember { mutableStateOf<String?>(null) }

    val localStats = remember(statsRefreshKey) {
        VibeBackupManager.readLocalArchiveStats(context)
    }

    val fullExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = VibeBackupManager.exportFullBackupJson(context, sessionManager)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Не удалось открыть файл для записи")
            }.onSuccess {
                haptics.confirm()
                statusBannerText = "Сейф-бэкап .vibe сохранён без токенов и паролей"
                Toast.makeText(context, "Сейф-бэкап .vibe сохранён", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                haptics.reject()
                Toast.makeText(context, "Ошибка сохранения: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val fullImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    ?: error("Не удалось прочитать файл")
                VibeBackupManager.importFullBackupJson(context, json, sessionManager).getOrThrow()
            }.onSuccess { summary ->
                haptics.confirm()
                statsRefreshKey++
                val addedDays = summary.ratingMerge?.addedUniqueDatesCount ?: 0
                val parts = buildList {
                    if (addedDays > 0) add("рейтинг +$addedDays дн.")
                    if (summary.restoredManualAnchorsCount > 0) add("якоря: ${summary.restoredManualAnchorsCount}")
                    if (summary.restoredLessonNotesCount + summary.restoredStudyNotesCount > 0) {
                        add("заметки: ${summary.restoredLessonNotesCount + summary.restoredStudyNotesCount}")
                    }
                    if (summary.restoredSchoolMap) add("карта школы")
                    if (summary.restoredThemePreset) add("тема")
                }
                val summaryLine = if (parts.isNotEmpty()) {
                    "Восстановлено: ${parts.joinToString(", ")}"
                } else {
                    "Бэкап .vibe успешно применён"
                }
                statusBannerText = summaryLine
                Toast.makeText(context, summaryLine, Toast.LENGTH_LONG).show()
            }.onFailure { err ->
                haptics.reject()
                Toast.makeText(context, "Ошибка восстановления: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val ratingExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = VibeBackupManager.exportRatingArchiveOnlyJson(context)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Не удалось открыть файл для записи")
            }.onSuccess {
                haptics.confirm()
                statusBannerText = "Анонимный архив рейтингов (${localStats.uniqueDatesCount} дн.) сохранён"
                Toast.makeText(context, "Архив рейтингов сохранён", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                haptics.reject()
                Toast.makeText(context, "Ошибка экспорта: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val ratingMergeImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    ?: error("Не удалось прочитать файл")
                VibeBackupManager.importAndMergeRatingArchiveJson(context, json).getOrThrow()
            }.onSuccess { merge ->
                haptics.confirm()
                statsRefreshKey++
                val toastText = if (merge.addedUniqueDatesCount > 0) {
                    "Добавлено новых дней: +${merge.addedUniqueDatesCount}"
                } else if (merge.addedSnapshotsCount > 0 || merge.upgradedSnapshotsCount > 0) {
                    "Обновлено снимков: +${merge.addedSnapshotsCount + merge.upgradedSnapshotsCount}"
                } else {
                    "Новых дней не найдено — архив уже актуален"
                }
                statusBannerText = "$toastText (всего дней в архиве: ${merge.totalUniqueDatesAfter})"
                Toast.makeText(context, toastText, Toast.LENGTH_LONG).show()
            }.onFailure { err ->
                haptics.reject()
                Toast.makeText(context, "Ошибка слияния: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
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
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SaveAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(9.dp)
                                .size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Сейф-бэкап .vibe",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Резервная копия и слияние рейтингов",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            // Переключатель 2 режимов
            Surface(
                shape = PillShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VibeBackupSheetMode.entries.forEach { mode ->
                        val active = mode == selectedMode
                        Surface(
                            shape = PillShape,
                            color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .clip(PillShape)
                                .clickable {
                                    if (!active) {
                                        haptics.tabSwitch()
                                        selectedMode = mode
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 9.dp, horizontal = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (mode == VibeBackupSheetMode.FULL_BACKUP) {
                                        Icons.Rounded.SaveAlt
                                    } else {
                                        Icons.Rounded.MergeType
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = if (active) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = mode.labelRu,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Плашка гарантии безопасности
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Токены входа, cookies и пароли никогда не попадают в экспорт.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            // Статус последней операции
            statusBannerText?.let { banner ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }

            if (selectedMode == VibeBackupSheetMode.FULL_BACKUP) {
                Card(
                    shape = ExpressiveCardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Полный сейф-бэкап .vibe",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Включает: снимки рейтинга (${localStats.uniqueDatesCount} дн.), ручные якоря (${localStats.manualAnchorsCount}), кастомизацию предметов, заметки к урокам и ДЗ, карту школы и код темы.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Button(
                            onClick = {
                                val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                fullExportLauncher.launch("vibe_safe_backup_$stamp.vibe")
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Сохранить в файл .vibe")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        val json = VibeBackupManager.exportFullBackupJson(context, sessionManager)
                                        shareJsonText(context, json, "Поделиться бэкапом .vibe")
                                    }.onSuccess {
                                        haptics.confirm()
                                    }.onFailure { err ->
                                        haptics.reject()
                                        Toast.makeText(context, "Ошибка: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = PillShape
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Поделиться", maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        val json = VibeBackupManager.exportFullBackupJson(context, sessionManager)
                                        copyJsonToClipboard(context, "Сейф-бэкап .vibe", json)
                                    }.onSuccess {
                                        haptics.confirm()
                                        statusBannerText = "JSON бэкапа .vibe скопирован в буфер"
                                        Toast.makeText(context, "JSON бэкапа скопирован", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        haptics.reject()
                                        Toast.makeText(context, "Ошибка: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = PillShape
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Копировать", maxLines = 1)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                fullImportLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Восстановить из файла .vibe")
                        }
                    }
                }
            } else {
                Card(
                    shape = ExpressiveCardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Слияние архива рейтингов",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Обменяйтесь архивом снимков с одноклассником, чтобы собрать до 300 дней истории без единого пробела. Ваши дни никогда не перезаписываются.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Сейчас в вашем архиве",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "${localStats.uniqueDatesCount} дн. • ${localStats.totalSnapshotsCount} снимков",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = "Без личных заметок",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                ratingMergeImportLauncher.launch(arrayOf("application/json", "*/*"))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape
                        ) {
                            Icon(Icons.Rounded.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Импортировать и объединить")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                    ratingExportLauncher.launch("vibe_rating_archive_$stamp.json")
                                },
                                modifier = Modifier.weight(1f),
                                shape = PillShape
                            ) {
                                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Экспорт файла", maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        val json = VibeBackupManager.exportRatingArchiveOnlyJson(context)
                                        shareJsonText(context, json, "Поделиться архивом рейтингов")
                                    }.onSuccess {
                                        haptics.confirm()
                                    }.onFailure { err ->
                                        haptics.reject()
                                        Toast.makeText(context, "Ошибка: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = PillShape
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Отправить", maxLines = 1)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

private fun copyJsonToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun shareJsonText(context: Context, text: String, chooserTitle: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, chooserTitle))
}

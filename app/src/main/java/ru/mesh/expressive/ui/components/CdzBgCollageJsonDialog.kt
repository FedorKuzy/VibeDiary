package ru.mesh.expressive.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.feature.cdz.CdzHumanTimingConfirmDialog
import ru.mesh.expressive.feature.cdz.CdzHumanTimingHelper
import ru.mesh.expressive.feature.cdz.CdzTimingConfirmEntry
import ru.mesh.expressive.service.CdzBackgroundSolveService
import ru.mesh.expressive.ui.theme.PillShape
import kotlin.math.roundToInt

private const val MAX_JSON_FILE_BYTES = 2 * 1024 * 1024 // 2 MB

private fun resolveUriDisplayName(context: Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)?.trim()
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "answers.json"
}

/**
 * Переиспользуемый Material 3 диалог фонового режима «Коллажи + JSON (в фоне)»
 * для экранов ДЗ, Подарков и Турниров: сбор 2×2 коллажей + промпт и сдача JSON из буфера или файла.
 */
@Composable
fun CdzBgCollageJsonDialog(
    title: String = "Коллажи + JSON (в фоне)",
    itemsCount: Int,
    isGiftsPack: Boolean,
    isPreparingItems: Boolean = false,
    itemTitles: List<String> = emptyList(),
    onStartExportCollages: () -> Unit,
    onSubmitAnswers: (rawAnswersText: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isBgRunning by CdzBackgroundSolveService.isRunning.collectAsState()
    val bgStatusText by CdzBackgroundSolveService.statusText.collectAsState()
    val lastExportedPrompt by CdzBackgroundSolveService.lastExportedPrompt.collectAsState()
    val lastExportSummary by CdzBackgroundSolveService.lastExportSummary.collectAsState()
    val savedHumanMode by CdzBackgroundSolveService.batchHumanTimingEnabled.collectAsState()
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()
    val studentClassName = remember(context) {
        runCatching { SessionManager(context).cachedProfile?.className.orEmpty().trim() }.getOrDefault("")
    }
    val studentGrade = remember(studentClassName) {
        CdzHumanTimingHelper.extractGradeNumber(studentClassName)
    }

    LaunchedEffect(Unit) {
        CdzBackgroundSolveService.restoreLastExportState(context)
    }

    var answersDraft by rememberSaveable { mutableStateOf("") }
    var loadedFileName by rememberSaveable { mutableStateOf<String?>(null) }
    var isReadingFile by remember { mutableStateOf(false) }
    var humanModeEnabled by rememberSaveable(isGiftsPack) { mutableStateOf(!isGiftsPack && savedHumanMode) }
    var userManuallyToggledMode by remember { mutableStateOf(false) }
    var pendingConfirmEntries by remember { mutableStateOf<List<CdzTimingConfirmEntry>?>(null) }

    val effectiveItemsCount = itemsCount.coerceAtLeast(1)
    val detectedAiBatchSeconds = remember(answersDraft, effectiveItemsCount) {
        if (answersDraft.isBlank()) emptyMap()
        else CdzHumanTimingHelper.parseBatchHumanSeconds(answersDraft, effectiveItemsCount)
    }

    LaunchedEffect(savedHumanMode, isGiftsPack) {
        if (!isGiftsPack && !userManuallyToggledMode && detectedAiBatchSeconds.isEmpty()) {
            humanModeEnabled = savedHumanMode
        }
    }

    LaunchedEffect(detectedAiBatchSeconds, isGiftsPack) {
        if (!isGiftsPack && detectedAiBatchSeconds.isNotEmpty() && !userManuallyToggledMode) {
            humanModeEnabled = true
            CdzBackgroundSolveService.setBatchHumanTimingMode(context, true)
        }
    }

    val openJsonFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        isReadingFile = true
        scope.launch {
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = resolveUriDisplayName(context, uri)
                    val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_JSON_FILE_BYTES) {
                                error("Файл слишком большой (максимум 2 МБ)")
                            }
                            out.write(buffer, 0, read)
                        }
                        out.toByteArray()
                    } ?: error("Не удалось открыть выбранный файл")
                    val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
                    if (text.isBlank()) error("Выбранный файл пуст")
                    fileName to text
                }
            }
            isReadingFile = false
            readResult
                .onSuccess { (fileName, text) ->
                    answersDraft = text
                    loadedFileName = fileName
                    userManuallyToggledMode = false
                    Toast.makeText(
                        context,
                        "Загружен файл «$fileName» — можно сдавать ответы",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                .onFailure { err ->
                    Toast.makeText(
                        context,
                        err.message ?: "Ошибка чтения файла",
                        Toast.LENGTH_LONG,
                    ).show()
                }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.AutoAwesomeMotion,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(28.dp),
            )
        },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (itemsCount > 0) {
                    Text(
                        text = "Тестов в пакете: $itemsCount · 100% в фоне через статус-бар",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 540.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isPreparingItems || isBgRunning) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = when {
                                    isPreparingItems -> "Подготовка ссылок заданий..."
                                    bgStatusText.isNotBlank() -> bgStatusText
                                    else -> "Фоновый сервис активен..."
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                // Шаг 1: Сбор коллажей 2x2 + промпт в фоне
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Шаг 1 · Собрать коллажи и промпт",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Скачает все фото в 2×2 коллажи (Галерея) и скопирует единый промпт для внешнего ИИ без открытия экранов ЦДЗ.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = onStartExportCollages,
                            enabled = !isPreparingItems,
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            if (isPreparingItems) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Собрать коллажи и промпт (в фоне)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (!lastExportedPrompt.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = lastExportSummary ?: "Промпт готов (${lastExportedPrompt?.length ?: 0} симв.)",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FilledTonalButton(
                                            onClick = {
                                                val text = lastExportedPrompt ?: return@FilledTonalButton
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                cm?.setPrimaryClip(ClipData.newPlainText("ЦДЗ промпт", text))
                                                Toast.makeText(context, "Готовый промпт скопирован", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.weight(1f),
                                            shape = PillShape,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ContentCopy,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Скопировать",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val text = lastExportedPrompt ?: return@OutlinedButton
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                cm?.setPrimaryClip(ClipData.newPlainText("ЦДЗ промпт", text))
                                                val aiLabel = advSettings.preferredExternalAi.label
                                                val aiUrl = advSettings.resolveExternalAiUrl()
                                                Toast.makeText(
                                                    context,
                                                    "Промпт скопирован — вставьте в $aiLabel",
                                                    Toast.LENGTH_LONG,
                                                ).show()
                                                runCatching {
                                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(aiUrl)).apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                    context.startActivity(intent)
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            shape = PillShape,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.OpenInBrowser,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = advSettings.preferredExternalAi.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // Шаг 2: Загрузка JSON из буфера / файла и сдача в фоне
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Шаг 2 · JSON из буфера или файла",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (isGiftsPack) {
                                "Вставьте JSON-ответ или загрузите .json/.txt файл. Подарки и турниры всегда сдаются на 100% без задержки."
                            } else {
                                "Вставьте JSON-ответ или загрузите .json/.txt файл. Применяются ваши настройки точности и таймера ЦДЗ."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clipText = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                    if (!clipText.isNullOrBlank()) {
                                        answersDraft = clipText
                                        loadedFileName = null
                                        userManuallyToggledMode = false
                                        Toast.makeText(context, "JSON вставлен из буфера", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Буфер обмена пуст", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = PillShape,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Из буфера",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        openJsonFileLauncher.launch(
                                            arrayOf("application/json", "text/plain", "*/*"),
                                        )
                                    }.onFailure {
                                        Toast.makeText(context, "Не удалось открыть выбор файла", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                enabled = !isReadingFile,
                                modifier = Modifier.weight(1f),
                                shape = PillShape,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            ) {
                                if (isReadingFile) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (isReadingFile) "Читаю…" else "Из файла",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        if (!loadedFileName.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "Файл: $loadedFileName (${answersDraft.length} симв.)",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = {
                                            loadedFileName = null
                                            answersDraft = ""
                                        },
                                        modifier = Modifier.size(22.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Очистить",
                                            modifier = Modifier.size(14.dp),
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = answersDraft,
                            onValueChange = {
                                answersDraft = it
                                if (it.isBlank()) loadedFileName = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 7,
                            shape = RoundedCornerShape(14.dp),
                            label = { Text("Ответ от ИИ (JSON или 1) a)") },
                            placeholder = {
                                Text(
                                    text = "{\"human_minutes\": 6, \"answers\": [{\"task\": 1, \"answer\": \"a\"}]}\nили\n### Тест 1\n1) a",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                        )

                        if (!isGiftsPack) {
                            if (detectedAiBatchSeconds.isNotEmpty()) {
                                val totalAiMin = detectedAiBatchSeconds.values.sumOf {
                                    (it / 60.0).roundToInt().coerceAtLeast(1)
                                }
                                val gradeShort = CdzHumanTimingHelper.shortGradeBadgeLabel(studentClassName)
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Timer,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = buildString {
                                                append("ИИ-время")
                                                if (gradeShort != null) append(" ($gradeShort)")
                                                append(": ${detectedAiBatchSeconds.size} из $effectiveItemsCount ЦДЗ (~$totalAiMin мин)")
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = humanModeEnabled,
                                    onClick = {
                                        userManuallyToggledMode = true
                                        humanModeEnabled = true
                                        CdzBackgroundSolveService.setBatchHumanTimingMode(context, true)
                                    },
                                    shape = PillShape,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "Как человек",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                FilterChip(
                                    selected = !humanModeEnabled,
                                    onClick = {
                                        userManuallyToggledMode = true
                                        humanModeEnabled = false
                                        CdzBackgroundSolveService.setBatchHumanTimingMode(context, false)
                                    },
                                    shape = PillShape,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Bolt,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "Сдать сейчас",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        Button(
                            onClick = {
                                val text = answersDraft.trim()
                                if (text.isBlank()) return@Button
                                if (isGiftsPack || !humanModeEnabled) {
                                    CdzBackgroundSolveService.setPendingSubmitTimingOverrides(
                                        humanModeEnabled = false,
                                        customMinutesByIndex = emptyMap(),
                                    )
                                    onSubmitAnswers(text)
                                } else {
                                    val exportedItems = CdzBackgroundSolveService.getLastExportedItems(context)
                                        .takeIf { it.size == effectiveItemsCount }
                                        .orEmpty()
                                    val sections = CdzBackgroundSolveService.splitPrefilledAnswersByTest(text, effectiveItemsCount)
                                    val fallbackDefaultSec = CdzHumanTimingHelper.estimateFallbackSeconds(
                                        taskCount = 6,
                                        gradeNumber = studentGrade,
                                    )
                                    val entries = (0 until effectiveItemsCount).map { idx ->
                                        val titleForIdx = itemTitles.getOrNull(idx)?.takeIf { it.isNotBlank() }
                                            ?: exportedItems.getOrNull(idx)?.title?.takeIf { it.isNotBlank() }
                                            ?: "Тест #${idx + 1}"
                                        val aiSec = detectedAiBatchSeconds[idx]
                                            ?: CdzHumanTimingHelper.parseSingleHumanSeconds(sections.getOrElse(idx) { "" })
                                        val isExplicit = aiSec != null
                                        val baseSec = aiSec ?: fallbackDefaultSec
                                        val baseMin = (baseSec / 60.0).roundToInt().coerceIn(
                                            CdzHumanTimingHelper.MIN_HUMAN_MINUTES,
                                            CdzHumanTimingHelper.MAX_HUMAN_MINUTES,
                                        )
                                        CdzTimingConfirmEntry(
                                            index = idx,
                                            title = titleForIdx,
                                            aiMinutes = baseMin,
                                            isAiExplicit = isExplicit,
                                            selectedMinutes = baseMin,
                                        )
                                    }
                                    pendingConfirmEntries = entries
                                }
                            },
                            enabled = answersDraft.isNotBlank() && !isPreparingItems && !isReadingFile,
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Send,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (!isGiftsPack && humanModeEnabled) {
                                    "Настроить время и сдать"
                                } else {
                                    "Сдать ответы в фоне"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )

    pendingConfirmEntries?.let { confirmEntries ->
        CdzHumanTimingConfirmDialog(
            entries = confirmEntries,
            studentClassName = studentClassName,
            isBatchMode = confirmEntries.size > 1,
            onConfirm = { selectedMinutesByIndex ->
                pendingConfirmEntries = null
                val text = answersDraft.trim()
                if (text.isNotBlank()) {
                    val anyTimed = selectedMinutesByIndex.values.any { it > 0 }
                    CdzBackgroundSolveService.setPendingSubmitTimingOverrides(
                        humanModeEnabled = anyTimed,
                        customMinutesByIndex = selectedMinutesByIndex,
                    )
                    onSubmitAnswers(text)
                }
            },
            onDismiss = { pendingConfirmEntries = null },
        )
    }
}

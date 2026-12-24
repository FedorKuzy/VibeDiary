package ru.mesh.expressive.feature.cdz

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import ru.mesh.expressive.ui.components.Button
import androidx.compose.material3.Checkbox
import ru.mesh.expressive.ui.components.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import ru.mesh.expressive.ui.components.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.mesh.expressive.ui.components.AiModelCatalogSheet
import ru.mesh.expressive.ui.components.M3CircularWavyLoader
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.theme.expressiveSheetSegmentShape

/**
 * Единая шторка ИИ-помощника ЦДЗ, встраиваемая прямо в полноэкранное окно [CdzSolveOverlay].
 *
 * Не использует вложенное окно ModalBottomSheet, поэтому фон шторки ровно доходит до самого
 * нижнего края экрана за системным навбаром без пустой полосы под листом.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun CdzAiAssistantSheet(
    visible: Boolean,
    taskCount: Int,
    unsolvedCount: Int = taskCount,
    onlyUnsolved: Boolean = false,
    onOnlyUnsolvedChange: (Boolean) -> Unit = {},
    imageCount: Int,
    preparedImagesCount: Int,
    preparingImages: Boolean,
    promptMode: CdzPromptMode = CdzPromptMode.SCRIPT,
    onPromptModeChange: (CdzPromptMode) -> Unit = {},
    exportFeedback: String?,
    onExport: (CdzPromptMode, CdzImageDestination) -> Unit,
    scriptText: String,
    onScriptTextChange: (String) -> Unit,
    onPasteScript: () -> Unit,
    onPickJsonFile: (() -> Unit)? = null,
    onClearScript: () -> Unit,
    applyingScript: Boolean,
    previewItems: List<CdzAiPreviewItem> = emptyList(),
    onTogglePreviewItem: (Long) -> Unit = {},
    delayedPerTaskSec: Int = 60,
    onDelayedPerTaskSecChange: (Int) -> Unit = {},
    delayedSendStatus: String? = null,
    aiTimingBadgeText: String? = null,
    onApplyScript: () -> Unit,
    onApplyScriptDelayed: () -> Unit = {},
    onOpenInBrowser: (() -> Unit)? = null,
    report: CdzAiBatchSaveReport?,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)

    val scope = rememberCoroutineScope()
    val dragOffsetY = remember { Animatable(0f) }
    val dismissThresholdPx = with(LocalDensity.current) { 96.dp.toPx() }

    LaunchedEffect(visible) {
        if (visible) {
            dragOffsetY.snapTo(0f)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = CdzMotion.effectsFastFloat()),
            exit = fadeOut(animationSpec = CdzMotion.effectsFastFloat()),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.52f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                animationSpec = CdzMotion.spatialDefaultIntOffset(),
                initialOffsetY = { it },
            ) + fadeIn(animationSpec = CdzMotion.effectsFastFloat()),
            exit = slideOutVertically(
                animationSpec = CdzMotion.spatialDefaultIntOffset(),
                targetOffsetY = { it },
            ) + fadeOut(animationSpec = CdzMotion.effectsFastFloat()),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 12.dp)
                    .graphicsLayer {
                        translationY = dragOffsetY.value.coerceAtLeast(0f)
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                shape = ExpressiveBottomSheetShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f),
                tonalElevation = 6.dp,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Зона захвата (Drag handle + свайп вниз)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        if (dragOffsetY.value > dismissThresholdPx) {
                                            onDismiss()
                                        } else {
                                            scope.launch {
                                                dragOffsetY.animateTo(
                                                    0f,
                                                    animationSpec = CdzMotion.spatialDefaultFloat(),
                                                )
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch {
                                            dragOffsetY.animateTo(
                                                0f,
                                                animationSpec = CdzMotion.spatialDefaultFloat(),
                                            )
                                        }
                                    },
                                    onVerticalDrag = { _, dragAmount ->
                                        scope.launch {
                                            val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                            dragOffsetY.snapTo(next)
                                        }
                                    },
                                )
                            }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 32.dp, height = 4.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
                        )
                    }

                    CdzAiAssistantSheetContent(
                        taskCount = taskCount,
                        unsolvedCount = unsolvedCount,
                        onlyUnsolved = onlyUnsolved,
                        onOnlyUnsolvedChange = onOnlyUnsolvedChange,
                        imageCount = imageCount,
                        preparedImagesCount = preparedImagesCount,
                        preparingImages = preparingImages,
                        promptMode = promptMode,
                        onPromptModeChange = onPromptModeChange,
                        exportFeedback = exportFeedback,
                        onExport = onExport,
                        scriptText = scriptText,
                        onScriptTextChange = onScriptTextChange,
                        onPasteScript = onPasteScript,
                        onPickJsonFile = onPickJsonFile,
                        onClearScript = onClearScript,
                        applyingScript = applyingScript,
                        previewItems = previewItems,
                        onTogglePreviewItem = onTogglePreviewItem,
                        aiTimingBadgeText = aiTimingBadgeText,
                        onApplyScript = onApplyScript,
                        onOpenInBrowser = onOpenInBrowser,
                        report = report,
                    )
                }
            }
        }
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun CdzAiAssistantSheetContent(
    taskCount: Int,
    unsolvedCount: Int = taskCount,
    onlyUnsolved: Boolean = false,
    onOnlyUnsolvedChange: (Boolean) -> Unit = {},
    imageCount: Int,
    preparedImagesCount: Int,
    preparingImages: Boolean,
    promptMode: CdzPromptMode = CdzPromptMode.SCRIPT,
    onPromptModeChange: (CdzPromptMode) -> Unit = {},
    exportFeedback: String?,
    onExport: (CdzPromptMode, CdzImageDestination) -> Unit,
    scriptText: String,
    onScriptTextChange: (String) -> Unit,
    onPasteScript: () -> Unit,
    onPickJsonFile: (() -> Unit)? = null,
    onClearScript: () -> Unit,
    applyingScript: Boolean,
    previewItems: List<CdzAiPreviewItem> = emptyList(),
    onTogglePreviewItem: (Long) -> Unit = {},
    aiTimingBadgeText: String? = null,
    onApplyScript: () -> Unit,
    onOpenInBrowser: (() -> Unit)? = null,
    report: CdzAiBatchSaveReport?,
    modifier: Modifier = Modifier,
) {
    val hasImages = imageCount > 0
    var showModelCatalog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Шапка шторки
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 1f),
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.SmartToy,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Коллажи и JSON-ответы",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val hasPartialProgress = unsolvedCount in 1 until taskCount
                val effectiveCount = if (hasPartialProgress && onlyUnsolved) unsolvedCount else taskCount
                Text(
                    text = if (hasImages) {
                        "Заданий: $effectiveCount • Изображений: $imageCount"
                    } else {
                        "Заданий: $effectiveCount • Без изображений"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val hasPartialProgress = unsolvedCount in 1 until taskCount
        if (hasPartialProgress) {
            FilterChip(
                selected = onlyUnsolved,
                onClick = { onOnlyUnsolvedChange(!onlyUnsolved) },
                shape = PillShape,
                label = {
                    Text(
                        text = "Только нерешённые ($unsolvedCount из $taskCount)",
                        style = MaterialTheme.typography.labelLarge,
                    )
                },
                leadingIcon = if (onlyUnsolved) {
                    {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize),
                        )
                    }
                } else {
                    null
                },
            )
        }

        // Верхняя секция: экспорт скрипт-промпта (ветвление при наличии фото)
        if (!hasImages) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AiSheetSegmentItem(
                    index = 0,
                    count = 1,
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Скопировать скрипт-промпт для ИИ",
                    subtitle = "Только компактный JSON-скрипт без лишнего текста для автозаполнения ниже",
                    highlighted = true,
                    enabled = !preparingImages,
                    onClick = { onExport(CdzPromptMode.SCRIPT, CdzImageDestination.TEXT_ONLY) },
                )
            }
        } else {
            if (preparingImages) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        M3CircularWavyLoader(size = 20.dp)
                        Text(
                            text = "Подготовка изображений ($imageCount шт.)...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val imagesReady = !preparingImages && preparedImagesCount > 0
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AiSheetSegmentItem(
                    index = 0,
                    count = 4,
                    icon = Icons.Rounded.ViewModule,
                    title = "Коллажи 2×2 в галерею + скрипт-промпт",
                    subtitle = if (imagesReady) {
                        "Упакует $preparedImagesCount фото в пронумерованные 2×2 коллажи (Pictures/MeshExpressive)"
                    } else if (preparingImages) {
                        "Ожидание загрузки изображений..."
                    } else {
                        "Фото не удалось скачать — используйте только скрипт-промпт"
                    },
                    highlighted = true,
                    enabled = imagesReady,
                    onClick = { onExport(CdzPromptMode.SCRIPT, CdzImageDestination.COLLAGE_2X2_GALLERY) },
                )
                AiSheetSegmentItem(
                    index = 1,
                    count = 4,
                    icon = Icons.Rounded.PhotoLibrary,
                    title = "Оригиналы в галерею + скрипт-промпт",
                    subtitle = "Сохранит все фото ($preparedImagesCount шт.) по отдельности",
                    highlighted = false,
                    enabled = imagesReady,
                    onClick = { onExport(CdzPromptMode.SCRIPT, CdzImageDestination.GALLERY_AND_TEXT) },
                )
                AiSheetSegmentItem(
                    index = 2,
                    count = 4,
                    icon = Icons.Rounded.ContentCopy,
                    title = "В историю буфера (Gboard)",
                    subtitle = "Фото по очереди в буфер обмена, затем скрипт-промпт",
                    highlighted = false,
                    enabled = imagesReady,
                    onClick = { onExport(CdzPromptMode.SCRIPT, CdzImageDestination.CLIPBOARD_HISTORY) },
                )
                AiSheetSegmentItem(
                    index = 3,
                    count = 4,
                    icon = Icons.Rounded.Description,
                    title = "Только скрипт-промпт",
                    subtitle = "Без сохранения картинок, со ссылками на фото внутри промпта",
                    highlighted = false,
                    enabled = true,
                    onClick = { onExport(CdzPromptMode.SCRIPT, CdzImageDestination.TEXT_ONLY) },
                )
            }
        }

        AnimatedVisibility(visible = !exportFeedback.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 1f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = exportFeedback.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }

        // Справочник OpenRouter-моделей (только каталог, без отправки запросов)
        Surface(
            onClick = { showModelCatalog = true },
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Каталог ИИ-моделей",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = "OpenRouter Free, DeepSeek, Qwen, Gemini — выбор и копирование ID",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Открыть каталог ИИ-моделей",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )

        // Нижняя секция: вставка и запуск JSON-скрипта
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Автозаполнение по скрипту",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Отметит и сохранит ответы на сервере без завершения ЦДЗ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (scriptText.isNotBlank()) {
                TextButton(
                    onClick = onClearScript,
                    enabled = !applyingScript,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Очистить")
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onPasteScript,
                enabled = !applyingScript,
                shape = PillShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentPaste,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Вставить",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onPickJsonFile != null) {
                FilledTonalButton(
                    onClick = onPickJsonFile,
                    enabled = !applyingScript,
                    shape = PillShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Файл",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Предпросмотр распознанных ответов из JSON (подтверждение пользователем)
        if (previewItems.isNotEmpty()) {
            val selectedCount = previewItems.count { it.selected && it.answerJson != null }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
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
                        Text(
                            text = "Предпросмотр ответов ($selectedCount из ${previewItems.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Проверьте перед применением",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    previewItems.forEach { item ->
                        val badgeBg = when (item.confidence) {
                            CdzAiConfidence.HIGH -> MaterialTheme.colorScheme.primaryContainer
                            CdzAiConfidence.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer
                            CdzAiConfidence.LOW -> MaterialTheme.colorScheme.errorContainer
                        }
                        val badgeFg = when (item.confidence) {
                            CdzAiConfidence.HIGH -> MaterialTheme.colorScheme.onPrimaryContainer
                            CdzAiConfidence.MEDIUM -> MaterialTheme.colorScheme.onTertiaryContainer
                            CdzAiConfidence.LOW -> MaterialTheme.colorScheme.onErrorContainer
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 1f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = item.answerJson != null && !applyingScript) {
                                    onTogglePreviewItem(item.taskId)
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Checkbox(
                                    checked = item.selected && item.answerJson != null,
                                    enabled = item.answerJson != null && !applyingScript,
                                    onCheckedChange = { onTogglePreviewItem(item.taskId) },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "№${item.taskNumber} (${item.taskTypeLabel})",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Surface(shape = PillShape, color = badgeBg) {
                                            Text(
                                                text = item.confidence.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = badgeFg,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = item.displayAnswer,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (item.answerJson != null) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        OutlinedTextField(
            value = scriptText,
            onValueChange = onScriptTextChange,
            enabled = !applyingScript,
            minLines = 4,
            maxLines = 8,
            shape = RoundedCornerShape(16.dp),
            textStyle = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
            ),
            placeholder = {
                Text(
                    text = "{\"answers\": [{\"task\": 1, \"answer\": \"...\"}]}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 1f),
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 1f),
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        val canApply = (previewItems.any { it.selected && it.answerJson != null } || scriptText.isNotBlank()) &&
            !applyingScript
        val applyCount = previewItems.count { it.selected && it.answerJson != null }

        AnimatedVisibility(visible = !aiTimingBadgeText.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 1f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = aiTimingBadgeText.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }

        Button(
            onClick = onApplyScript,
            enabled = canApply,
            shape = PillShape,
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
        ) {
            if (applyingScript) {
                M3CircularWavyLoader(
                    size = 20.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(10.dp))
                Text("Отправка ответов...")
            } else {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (applyCount > 0) "Применить ответы ($applyCount)" else "Применить ответы",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (onOpenInBrowser != null) {
            TextButton(
                onClick = onOpenInBrowser,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInBrowser,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Открыть в WebView (запасной режим)")
            }
        }

        AnimatedVisibility(visible = report != null) {
            report?.let { res ->
                AiScriptReportCard(report = res)
            }
        }
    }

    if (showModelCatalog) {
        AiModelCatalogSheet(
            onDismiss = { showModelCatalog = false },
        )
    }
}

@Composable
private fun AiSheetSegmentItem(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    subtitle: String,
    highlighted: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val bgColor = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f)
        highlighted -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 1f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val subColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(expressiveSheetSegmentShape(index, count))
            .clickable(enabled = enabled, onClick = onClick),
        shape = expressiveSheetSegmentShape(index, count),
        color = bgColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (highlighted && enabled) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 1f)
                },
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (highlighted && enabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            contentColor
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = subColor,
            )
        }
    }
}

@Composable
private fun AiScriptReportCard(report: CdzAiBatchSaveReport) {
    val isFatal = report.fatalError != null || report.totalAttempted == 0
    val hasWarnings = report.warnings.isNotEmpty() || report.savedCount < report.totalAttempted
    val containerColor = when {
        isFatal -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 1f)
        hasWarnings -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 1f)
        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 1f)
    }
    val contentColor = when {
        isFatal -> MaterialTheme.colorScheme.onErrorContainer
        hasWarnings -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val icon = when {
        isFatal -> Icons.Rounded.ErrorOutline
        hasWarnings -> Icons.Rounded.WarningAmber
        else -> Icons.Rounded.CheckCircle
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = report.fatalError
                        ?: if (report.totalAttempted == 0) {
                            "Не найдено ответов для сохранения"
                        } else {
                            "Сохранено ${report.savedCount} из ${report.totalAttempted}"
                        },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                )
            }
            if (report.fatalError == null) {
                Text(
                    text = if (report.totalAttempted == 0) {
                        "Проверьте формат JSON или скрипта ответов и попробуйте снова."
                    } else {
                        "Ответы отмечены в заданиях и отправлены на сервер. Само ЦДЗ не завершено."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.88f),
                )
            }
            if (report.warnings.isNotEmpty()) {
                val visible = report.warnings.take(6)
                visible.forEach { warn ->
                    Text(
                        text = "• $warn",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                }
                if (report.warnings.size > visible.size) {
                    Text(
                        text = "И ещё замечаний: ${report.warnings.size - visible.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.85f),
                    )
                }
            }
        }
    }
}

/**
 * Элемент подтверждения времени «как человек» для одного ЦДЗ перед запуском.
 */
data class CdzTimingConfirmEntry(
    val index: Int,
    val title: String,
    val taskCountHint: Int? = null,
    val aiMinutes: Int,
    val isAiExplicit: Boolean,
    val selectedMinutes: Int = aiMinutes,
)

/**
 * Компактный M3 Expressive диалог подтверждения времени перед сдачей (для 1 ЦДЗ и для пакета ЦДЗ).
 * Позволяет отредактировать минуты каждого ЦДЗ (-1/+1, ввод числа, пресеты «Сразу» / 3м / 5м / 10м).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CdzHumanTimingConfirmDialog(
    entries: List<CdzTimingConfirmEntry>,
    studentClassName: String? = null,
    isBatchMode: Boolean = entries.size > 1,
    onConfirm: (selectedMinutesByIndex: Map<Int, Int>) -> Unit,
    onDismiss: () -> Unit,
) {
    var minutesByIndex by remember(entries) {
        mutableStateOf(
            entries.associate {
                it.index to it.selectedMinutes.coerceIn(0, CdzHumanTimingHelper.MAX_HUMAN_MINUTES)
            },
        )
    }
    var rawTextByIndex by remember(entries) {
        mutableStateOf(
            entries.associate {
                it.index to it.selectedMinutes.coerceIn(0, CdzHumanTimingHelper.MAX_HUMAN_MINUTES).toString()
            },
        )
    }

    fun updateMinutes(idx: Int, value: Int) {
        val clamped = value.coerceIn(0, CdzHumanTimingHelper.MAX_HUMAN_MINUTES)
        minutesByIndex = minutesByIndex + (idx to clamped)
        rawTextByIndex = rawTextByIndex + (idx to clamped.toString())
    }

    val totalSelectedMinutes = entries.sumOf { minutesByIndex[it.index] ?: it.selectedMinutes }
    val allImmediate = totalSelectedMinutes <= 0
    val gradeBadge = CdzHumanTimingHelper.shortGradeBadgeLabel(studentClassName)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = "Подтверждение времени перед сдачей",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val subtitle = buildString {
                    if (gradeBadge != null) {
                        append("Учёт класса: $gradeBadge")
                    } else {
                        append("Режим «как человек»")
                    }
                    if (isBatchMode) {
                        if (allImmediate) {
                            append(" • Все тесты сразу")
                        } else {
                            append(" • Очередь: ~$totalSelectedMinutes мин")
                        }
                    } else if (allImmediate) {
                        append(" • Без таймера (сразу)")
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (isBatchMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = !allImmediate,
                            onClick = {
                                val nextMap = entries.associate {
                                    it.index to it.aiMinutes.coerceIn(1, CdzHumanTimingHelper.MAX_HUMAN_MINUTES)
                                }
                                minutesByIndex = nextMap
                                rawTextByIndex = nextMap.mapValues { it.value.toString() }
                            },
                            shape = PillShape,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                            label = { Text("Как человек", style = MaterialTheme.typography.labelMedium) },
                        )
                        FilterChip(
                            selected = allImmediate,
                            onClick = {
                                val zeroMap = entries.associate { it.index to 0 }
                                minutesByIndex = zeroMap
                                rawTextByIndex = zeroMap.mapValues { "0" }
                            },
                            shape = PillShape,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                            label = { Text("Сразу все", style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }

                entries.forEach { entry ->
                    val currentMin = minutesByIndex[entry.index] ?: entry.selectedMinutes
                    val currentText = rawTextByIndex[entry.index] ?: currentMin.toString()
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (isBatchMode) "${entry.index + 1}. ${entry.title}" else entry.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = PillShape,
                                    color = if (entry.isAiExplicit) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    },
                                ) {
                                    Text(
                                        text = if (entry.isAiExplicit) {
                                            "ИИ: ~${entry.aiMinutes}м"
                                        } else {
                                            "авто: ~${entry.aiMinutes}м"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (entry.isAiExplicit) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    IconButton(
                                        onClick = { updateMinutes(entry.index, currentMin - 1) },
                                        enabled = currentMin > 0,
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Remove,
                                            contentDescription = "Минус 1 минута",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = currentText,
                                    onValueChange = { txt ->
                                        val digits = txt.filter(Char::isDigit).take(2)
                                        val parsed = digits.toIntOrNull()
                                        if (parsed != null) {
                                            val clamped = parsed.coerceIn(0, CdzHumanTimingHelper.MAX_HUMAN_MINUTES)
                                            minutesByIndex = minutesByIndex + (entry.index to clamped)
                                            rawTextByIndex = rawTextByIndex + (
                                                entry.index to if (parsed > CdzHumanTimingHelper.MAX_HUMAN_MINUTES) {
                                                    clamped.toString()
                                                } else {
                                                    digits
                                                }
                                            )
                                        } else {
                                            rawTextByIndex = rawTextByIndex + (entry.index to digits)
                                            if (digits.isEmpty()) {
                                                minutesByIndex = minutesByIndex + (entry.index to 0)
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    suffix = {
                                        Text(
                                            text = if (currentMin == 0) "сразу" else "мин",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    },
                                    textStyle = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    IconButton(
                                        onClick = { updateMinutes(entry.index, currentMin + 1) },
                                        enabled = currentMin < CdzHumanTimingHelper.MAX_HUMAN_MINUTES,
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = "Плюс 1 минута",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                val presets = buildList {
                                    add(0 to "Сразу")
                                    add(3 to "3м")
                                    add(5 to "5м")
                                    add(10 to "10м")
                                    if (entry.aiMinutes !in setOf(0, 3, 5, 10)) {
                                        add(entry.aiMinutes to "ИИ ${entry.aiMinutes}м")
                                    }
                                }
                                presets.forEach { (presetMin, label) ->
                                    FilterChip(
                                        selected = currentMin == presetMin,
                                        onClick = { updateMinutes(entry.index, presetMin) },
                                        shape = PillShape,
                                        label = {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(minutesByIndex) },
                shape = PillShape,
            ) {
                Text(
                    text = if (allImmediate) "Подтвердить (сразу)" else "Подтвердить и запустить",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        },
    )
}

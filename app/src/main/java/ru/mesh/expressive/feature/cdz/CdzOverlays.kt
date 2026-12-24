package ru.mesh.expressive.feature.cdz

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.repository.CdzAttemptInfoView
import ru.mesh.expressive.data.repository.CdzResultTaskView
import ru.mesh.expressive.ui.components.LocalBlurredWallpaper
import ru.mesh.expressive.ui.components.WallpaperBackground
import ru.mesh.expressive.ui.components.rememberBlurredWallpaperState
import ru.mesh.expressive.ui.theme.LocalIsDarkTheme
import ru.mesh.expressive.ui.theme.PillShape

data class CdzSolveLaunch(
    val url: String,
    val title: String = "ЦДЗ",
    val nonce: Long = System.nanoTime(),
    val prefillAnswersText: String? = null,
    val autoApplyAndFinish: Boolean = false,
    val magicAutoMode: Boolean = false,
    val onAutoCompleted: (() -> Unit)? = null,
    val refreshLaunchUrl: (suspend () -> String?)? = null,
    val materialUuid: String? = null,
    val homeworkEntryId: Long? = null,
)

data class CdzResultUiState(
    val visible: Boolean = false,
    val loading: Boolean = false,
    val title: String = "Результат ЦДЗ",
    val url: String? = null,
    val info: CdzAttemptInfoView? = null,
    val tasks: List<CdzResultTaskView> = emptyList(),
    val error: String? = null,
)

/**
 * Полноэкранный нативный решатель ЦДЗ в отдельном окне [Dialog].
 *
 * Изолирован от основного окна приложения, поддерживает пользовательские обои
 * с заблюренным хедером и переключение на WebView-фоллбек.
 */
@Composable
fun CdzNativeSolveDialog(
    launch: CdzSolveLaunch,
    sessionManager: SessionManager,
    wallpaperPath: String? = null,
    wallpaperDim: Float = 0.35f,
    wallpaperBlur: Float = 0f,
    onClose: () -> Unit,
    onOpenResult: (String) -> Unit,
    onOpenInWebView: ((url: String, title: String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val application = (context.applicationContext as? Application) ?: return
    val isDarkTheme = LocalIsDarkTheme.current
    val hasWallpaper = !wallpaperPath.isNullOrBlank()

    val solveViewModel: CdzSolveViewModel = viewModel(
        key = "cdz-solve-${launch.nonce}",
        factory = CdzSolveViewModel.Factory(
            app = application,
            sessionManager = sessionManager,
            url = launch.url,
            refreshLaunchUrl = launch.refreshLaunchUrl,
            materialUuid = launch.materialUuid,
            homeworkEntryId = launch.homeworkEntryId,
        ),
    )

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        if (!view.isInEditMode) {
            SideEffect {
                val window = (view.parent as? DialogWindowProvider)?.window
                if (window != null) {
                    window.setDimAmount(0f)
                    @Suppress("DEPRECATION")
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !isDarkTheme
                        isAppearanceLightNavigationBars = !isDarkTheme
                    }
                }
            }
        }

        var dialogBoxSize by remember { mutableStateOf(IntSize.Zero) }
        val blurredWallpaperState = rememberBlurredWallpaperState(
            wallpaperPath = wallpaperPath,
            dimAlpha = wallpaperDim,
            blurRadius = wallpaperBlur,
            isDarkTheme = isDarkTheme,
            targetWidthPx = dialogBoxSize.width,
            targetHeightPx = dialogBoxSize.height,
        )

        CompositionLocalProvider(LocalBlurredWallpaper provides blurredWallpaperState) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (hasWallpaper) {
                            Color.Transparent
                        } else {
                            MaterialTheme.colorScheme.background.copy(alpha = 1f)
                        }
                    )
                    .onSizeChanged { dialogBoxSize = it },
            ) {
                if (hasWallpaper) {
                    WallpaperBackground(
                        wallpaperPath = wallpaperPath,
                        dimAlpha = wallpaperDim,
                        blurRadius = wallpaperBlur,
                        isDarkTheme = isDarkTheme,
                    )
                }
                CdzNativeScreen(
                    viewModel = solveViewModel,
                    title = launch.title,
                    pageUrl = launch.url,
                    hasWallpaper = hasWallpaper,
                    prefillAnswersText = launch.prefillAnswersText,
                    autoApplyAndFinish = launch.autoApplyAndFinish,
                    magicAutoMode = launch.magicAutoMode,
                    onAutoCompleted = launch.onAutoCompleted,
                    onClose = onClose,
                    onOpenResult = onOpenResult,
                    onOpenInBrowser = onOpenInWebView?.let { openWeb ->
                        {
                            onClose()
                            openWeb(launch.url, launch.title)
                        }
                    },
                    onOpenExternalBrowser = {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(launch.url)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    },
                )
            }
        }
    }
}

/**
 * Компактная панель настройки целевой точности (min%–max%), минутного таймера (мин/зад.)
 * и пользовательских шаблонов для магической автосдачи ЦДЗ и квестов за звёзды.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CdzMagicSettingsPanel(
    settings: CdzMagicAutoSettings,
    onSettingsChange: (CdzMagicAutoSettings) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Настройки магии (точность и время)",
) {
    val context = LocalContext.current
    val normalized = settings.normalized()
    val currentMinutes = normalized.minutesPerTask
    val accuracyPresets = remember {
        listOf(
            "100%" to (100 to 100),
            "95–100%" to (95 to 100),
            "85–95%" to (85 to 95),
            "75–90%" to (75 to 90),
        )
    }
    val minutePresets = remember { CdzAccuracyErrorInjector.MINUTE_PRESETS }
    var templates by remember { mutableStateOf(CdzTemplateStore.loadAll(context)) }
    var customMinInput by remember(currentMinutes) { mutableStateOf(currentMinutes.toString()) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var templateNameDraft by remember { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${normalized.accuracyRangeLabel()} · ${currentMinutes} мин",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            // Шаблоны (встроенные + пользовательские)
            Text(
                text = "Шаблоны ЦДЗ:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                templates.forEach { tpl ->
                    val isSelected = normalized.minAccuracyPct == tpl.minAccuracyPct &&
                        normalized.maxAccuracyPct == tpl.maxAccuracyPct &&
                        currentMinutes == tpl.minutesPerTask
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSettingsChange(tpl.toMagicSettings()) },
                        label = { Text(tpl.name, style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = if (!tpl.isBuiltIn) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Удалить шаблон",
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable {
                                            templates = CdzTemplateStore.deleteUserTemplate(context, tpl.id)
                                        },
                                )
                            }
                        } else {
                            null
                        },
                        shape = PillShape,
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = {
                        templateNameDraft = ""
                        showSaveTemplateDialog = true
                    },
                    label = { Text("+ Шаблон", style = MaterialTheme.typography.labelSmall) },
                    shape = PillShape,
                )
            }

            Text(
                text = "Целевая точность:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                accuracyPresets.forEach { (label, range) ->
                    val selected = normalized.minAccuracyPct == range.first && normalized.maxAccuracyPct == range.second
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onSettingsChange(
                                normalized.copy(
                                    minAccuracyPct = range.first,
                                    maxAccuracyPct = range.second,
                                )
                            )
                        },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        shape = PillShape,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "Мин",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            val nextMin = (normalized.minAccuracyPct - 5).coerceIn(50, normalized.maxAccuracyPct)
                            onSettingsChange(normalized.copy(minAccuracyPct = nextMin))
                        },
                        enabled = normalized.minAccuracyPct > 50,
                        shape = PillShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                    ) { Text("−", style = MaterialTheme.typography.labelMedium) }
                    Text(
                        text = "${normalized.minAccuracyPct}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedButton(
                        onClick = {
                            val nextMin = (normalized.minAccuracyPct + 5).coerceIn(50, 100)
                            val nextMax = maxOf(normalized.maxAccuracyPct, nextMin)
                            onSettingsChange(normalized.copy(minAccuracyPct = nextMin, maxAccuracyPct = nextMax))
                        },
                        enabled = normalized.minAccuracyPct < 100,
                        shape = PillShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                    ) { Text("+", style = MaterialTheme.typography.labelMedium) }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "Макс",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            val nextMax = (normalized.maxAccuracyPct - 5).coerceIn(50, 100)
                            val nextMin = minOf(normalized.minAccuracyPct, nextMax)
                            onSettingsChange(normalized.copy(minAccuracyPct = nextMin, maxAccuracyPct = nextMax))
                        },
                        enabled = normalized.maxAccuracyPct > 50,
                        shape = PillShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                    ) { Text("−", style = MaterialTheme.typography.labelMedium) }
                    Text(
                        text = "${normalized.maxAccuracyPct}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedButton(
                        onClick = {
                            val nextMax = (normalized.maxAccuracyPct + 5).coerceIn(normalized.minAccuracyPct, 100)
                            onSettingsChange(normalized.copy(maxAccuracyPct = nextMax))
                        },
                        enabled = normalized.maxAccuracyPct < 100,
                        shape = PillShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                    ) { Text("+", style = MaterialTheme.typography.labelMedium) }
                }
            }

            Text(
                text = "Таймер (мин/задание):",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                minutePresets.forEach { min ->
                    FilterChip(
                        selected = currentMinutes == min,
                        onClick = {
                            customMinInput = min.toString()
                            onSettingsChange(normalized.withMinutesPerTask(min))
                        },
                        label = { Text("$min мин", style = MaterialTheme.typography.labelSmall) },
                        shape = PillShape,
                    )
                }
            }
            OutlinedTextField(
                value = customMinInput,
                onValueChange = { raw ->
                    val digits = raw.filter(Char::isDigit).take(2)
                    customMinInput = digits
                    digits.toIntOrNull()?.let { mins ->
                        onSettingsChange(normalized.withMinutesPerTask(mins))
                    }
                },
                label = { Text("Свои минуты (на 1 задание, 0–60)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showSaveTemplateDialog) {
        AlertDialog(
            onDismissRequest = { showSaveTemplateDialog = false },
            title = { Text("Сохранить шаблон ЦДЗ", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Параметры: ${normalized.accuracyRangeLabel()} · ${currentMinutes} мин/зад.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = templateNameDraft,
                        onValueChange = { templateNameDraft = it.take(48) },
                        label = { Text("Название шаблона") },
                        placeholder = { Text("Например: Спокойно на 5") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val tpl = CdzTemplateStore.createTemplateFromSettings(
                            name = templateNameDraft,
                            settings = normalized,
                        )
                        templates = CdzTemplateStore.saveUserTemplate(context, tpl)
                        showSaveTemplateDialog = false
                    },
                    enabled = templateNameDraft.isNotBlank(),
                    shape = PillShape,
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveTemplateDialog = false }) {
                    Text("Отмена")
                }
            },
        )
    }
}

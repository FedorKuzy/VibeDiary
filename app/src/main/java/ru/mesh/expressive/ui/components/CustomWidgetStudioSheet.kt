package ru.mesh.expressive.ui.components

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Grade
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.data.local.CustomWidgetConfig
import ru.mesh.expressive.data.local.CustomWidgetStyle
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.LocalIsDarkTheme
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.widget.CustomDashboardWidgetProvider
import ru.mesh.expressive.widget.CustomWidgetSnapshot
import kotlin.math.roundToInt

private data class WidgetAccentSwatch(
    val hex: String,
    val name: String,
    val color: Color,
)

private val WIDGET_ACCENT_SWATCHES = listOf(
    WidgetAccentSwatch("#6750A4", "Индиго", Color(0xFF6750A4)),
    WidgetAccentSwatch("#1E88E5", "Небо", Color(0xFF1E88E5)),
    WidgetAccentSwatch("#00897B", "Изумруд", Color(0xFF00897B)),
    WidgetAccentSwatch("#43A047", "Лайм", Color(0xFF43A047)),
    WidgetAccentSwatch("#FB8C00", "Янтарь", Color(0xFFFB8C00)),
    WidgetAccentSwatch("#E53935", "Коралл", Color(0xFFE53935)),
    WidgetAccentSwatch("#D81B60", "Малина", Color(0xFFD81B60)),
    WidgetAccentSwatch("#00ACC1", "Циан", Color(0xFF00ACC1)),
)

private val CORNER_RADIUS_OPTIONS = listOf(
    12 to "12 dp",
    22 to "22 dp",
    28 to "28 dp",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CustomWidgetStudioSheet(
    onDismiss: () -> Unit,
    initialSnapshot: CustomWidgetSnapshot? = null,
    onConfigChanged: ((CustomWidgetConfig) -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) {
        VibeAdvancedSettingsStore.load(context)
    }

    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()
    val config = advSettings.customWidget
    var titleDraft by remember(config.title) { mutableStateOf(config.title) }
    var pinnedCount by remember { mutableIntStateOf(CustomDashboardWidgetProvider.pinnedCount(context)) }

    val previewSnapshot = remember(initialSnapshot) {
        val loaded = initialSnapshot ?: runCatching {
            CustomDashboardWidgetProvider.loadEffectiveSnapshot(context)
        }.getOrDefault(CustomWidgetSnapshot())
        CustomWidgetSnapshot(
            nextLessonTitle = loaded.nextLessonTitle.ifBlank { "Физика · 09:25" },
            nextLessonSubtitle = loaded.nextLessonSubtitle.ifBlank { "каб. 212" },
            nextLessonBadge = loaded.nextLessonBadge.ifBlank { "через 8 мин" },
            gpaText = loaded.gpaText.takeIf { it.isNotBlank() && it != "—" } ?: "4.78",
            hotPointsText = loaded.hotPointsText.ifBlank { "Точек: 0" },
            hotPointsCount = loaded.hotPointsCount,
            homeworkSummary = loaded.homeworkSummary.ifBlank { "ДЗ: 3 · ЦДЗ: 1" },
            homeworkSubtitle = loaded.homeworkSubtitle.ifBlank { "На завтра" },
            todayMealSummary = loaded.todayMealSummary.ifBlank { "Омлет, куриный суп, плов" },
            holidaysTitle = loaded.holidaysTitle.ifBlank { "Зимние каникулы" },
            holidaysBadge = loaded.holidaysBadge.ifBlank { "26 дн." },
            updatedAt = loaded.updatedAt.ifBlank { "09:20" },
        )
    }

    fun applyConfig(transform: (CustomWidgetConfig) -> CustomWidgetConfig) {
        val saved = VibeAdvancedSettingsStore.update(context) { current ->
            current.copy(customWidget = transform(current.customWidget).normalized())
        }
        CustomDashboardWidgetProvider.requestUpdateAll(context)
        onConfigChanged?.invoke(saved.customWidget)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        windowInsets = WindowInsets(0, 0, 0, 0),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            // Sheet Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Widgets,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Конструктор виджета",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (pinnedCount > 0) {
                            "На рабочем столе: $pinnedCount · правки применяются сразу"
                        } else {
                            "Живое превью · размер от 2×2 до 5×4"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val defaults = CustomWidgetConfig()
                        titleDraft = defaults.title
                        applyConfig { defaults }
                        Toast.makeText(context, "Стиль виджета сброшен", Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = "Сбросить по умолчанию",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть",
                    )
                }
            }

            // Scrollable studio body
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 1. Live Wallpaper + Widget Preview Card
                WidgetStudioLivePreview(
                    config = config.copy(title = titleDraft.trim().ifBlank { "Мой день" }),
                    snapshot = previewSnapshot,
                )

                // 2. Title + Style + Opacity + Corners + Accent Swatches
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Внешний вид",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )

                        OutlinedTextField(
                            value = titleDraft,
                            onValueChange = { raw ->
                                val trimmed = raw.take(28)
                                titleDraft = trimmed
                                applyConfig { it.copy(title = trimmed) }
                            },
                            label = { Text("Заголовок виджета") },
                            placeholder = { Text("Мой день") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        // Style selector
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Стиль карточки",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            M3ConnectedButtonGroup(
                                items = CustomWidgetStyle.entries,
                                selectedItem = config.style,
                                onItemSelected = { style ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    applyConfig { it.copy(style = style) }
                                },
                                label = { it.label },
                                showCheckmark = false,
                                scrollable = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        // Opacity slider (35% - 100%)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Непрозрачность фона",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "${config.opacityPercent}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            M3ExpressiveSlider(
                                value = config.opacityPercent.toFloat().coerceIn(35f, 100f),
                                onValueChange = { raw ->
                                    val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(35, 100)
                                    if (snapped != config.opacityPercent) {
                                        applyConfig { it.copy(opacityPercent = snapped) }
                                    }
                                },
                                valueRange = 35f..100f,
                                steps = 12,
                                valueLabel = { "${it.roundToInt()}%" },
                            )
                        }

                        // Corner radius selector (12 / 22 / 28 dp)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Скругление углов",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            val selectedRadius = remember(config.cornerRadiusDp) {
                                CORNER_RADIUS_OPTIONS.minByOrNull {
                                    kotlin.math.abs(it.first - config.cornerRadiusDp)
                                } ?: CORNER_RADIUS_OPTIONS[1]
                            }
                            M3ConnectedButtonGroup(
                                items = CORNER_RADIUS_OPTIONS,
                                selectedItem = selectedRadius,
                                onItemSelected = { pair ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    applyConfig { it.copy(cornerRadiusDp = pair.first) }
                                },
                                label = { it.second },
                                showCheckmark = true,
                                scrollable = false,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        // 8 Vibrant Accent Swatches
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Акцентный цвет",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                val activeSwatchName = WIDGET_ACCENT_SWATCHES
                                    .firstOrNull { it.hex.equals(config.accentHex, ignoreCase = true) }
                                    ?.name ?: config.accentHex
                                Text(
                                    text = activeSwatchName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                WIDGET_ACCENT_SWATCHES.forEach { swatch ->
                                    val selected = config.accentHex.equals(swatch.hex, ignoreCase = true)
                                    val borderWidth by animateDpAsState(
                                        targetValue = if (selected) 3.dp else 1.dp,
                                        animationSpec = spring(dampingRatio = 0.85f, stiffness = 900f),
                                        label = "swatch_border",
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(swatch.color)
                                            .border(
                                                width = borderWidth,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onSurface
                                                } else {
                                                    Color.White.copy(alpha = 0.28f)
                                                },
                                                shape = CircleShape,
                                            )
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                applyConfig { it.copy(accentHex = swatch.hex) }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = swatch.name,
                                                tint = if (swatch.color.luminance() > 0.55f) {
                                                    Color(0xFF111318)
                                                } else {
                                                    Color.White
                                                },
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                        // Compact mode toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    applyConfig { it.copy(compactMode = !it.compactMode) }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Compress,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Компактный режим",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Уменьшает шрифт и отступы для небольших виджетов 2×2",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            ExpressiveSwitch(
                                checked = config.compactMode,
                                onCheckedChange = { checked ->
                                    applyConfig { it.copy(compactMode = checked) }
                                },
                            )
                        }
                    }
                }

                // 3. Module Checkboxes
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Модули виджета",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )

                        WidgetModuleCheckboxRow(
                            icon = Icons.Rounded.Schedule,
                            title = "Следующий урок",
                            subtitle = "Предмет, кабинет и таймер до звонка",
                            checked = config.showNextLesson,
                            onCheckedChange = { checked -> applyConfig { it.copy(showNextLesson = checked) } },
                        )
                        WidgetModuleCheckboxRow(
                            icon = Icons.Rounded.Grade,
                            title = "Средний балл и точки",
                            subtitle = "Текущий GPA и счётчик незакрытых точек",
                            checked = config.showGpaAndHotPoints,
                            onCheckedChange = { checked -> applyConfig { it.copy(showGpaAndHotPoints = checked) } },
                        )
                        WidgetModuleCheckboxRow(
                            icon = Icons.Rounded.Assignment,
                            title = "ДЗ и ЦДЗ",
                            subtitle = "Количество невыполненных заданий и тестов",
                            checked = config.showHomeworkAndCdz,
                            onCheckedChange = { checked -> applyConfig { it.copy(showHomeworkAndCdz = checked) } },
                        )
                        WidgetModuleCheckboxRow(
                            icon = Icons.Rounded.Restaurant,
                            title = "Питание сегодня",
                            subtitle = "Краткое меню столовой или баланс карты",
                            checked = config.showTodayMeal,
                            onCheckedChange = { checked -> applyConfig { it.copy(showTodayMeal = checked) } },
                        )
                        WidgetModuleCheckboxRow(
                            icon = Icons.Rounded.BeachAccess,
                            title = "До каникул",
                            subtitle = "Обратный отсчёт дней до ближайших каникул",
                            checked = config.showHolidaysCountdown,
                            onCheckedChange = { checked -> applyConfig { it.copy(showHolidaysCountdown = checked) } },
                        )
                        WidgetModuleCheckboxRow(
                            icon = Icons.Rounded.QrCode2,
                            title = "Кнопка QR",
                            subtitle = "Быстрый запуск пропуска «Москвёнок» в 1 тап",
                            checked = config.showQrQuickButton,
                            onCheckedChange = { checked -> applyConfig { it.copy(showQrQuickButton = checked) } },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
            }

            // Sticky Bottom CTA Bar
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        requestPinCustomDashboardWidget(context)
                        pinnedCount = CustomDashboardWidgetProvider.pinnedCount(context)
                    },
                    shape = PillShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddToHomeScreen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Добавить на рабочий стол",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (pinnedCount > 0) {
                    FilledTonalButton(
                        onClick = {
                            CustomDashboardWidgetProvider.requestUpdateAll(context)
                            Toast.makeText(context, "Кастомный виджет обновлён", Toast.LENGTH_SHORT).show()
                        },
                        shape = PillShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 13.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Обновить виджет",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetModuleCheckboxRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(11.dp),
            color = if (checked) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHighest
            },
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (checked) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun WidgetStudioLivePreview(
    config: CustomWidgetConfig,
    snapshot: CustomWidgetSnapshot,
) {
    val isDark = LocalIsDarkTheme.current
    val accentInt = remember(config.accentHex) {
        CustomDashboardWidgetProvider.parseAccentColor(config.accentHex)
    }
    val accentColor by animateColorAsState(
        targetValue = Color(accentInt),
        label = "widget_preview_accent",
    )
    val onAccent = if (accentColor.luminance() > 0.55f) Color(0xFF111318) else Color.White
    val alpha = (config.opacityPercent.coerceIn(35, 100) / 100f)
    val cornerDp by animateDpAsState(
        targetValue = config.cornerRadiusDp.coerceIn(8, 32).dp,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 700f),
        label = "widget_preview_corner",
    )
    val compact = config.compactMode
    val cardPad = if (compact) 8.dp else 10.dp
    val rootPad = if (compact) 10.dp else 13.dp

    val textPrimary: Color
    val textSecondary: Color
    val innerCardColor: Color
    val pillBg: Color
    val pillText: Color
    val borderBrush: Brush
    val bgBrush: Brush

    when (config.style) {
        CustomWidgetStyle.AMOLED -> {
            textPrimary = Color(0xFFF5F6FA)
            textSecondary = Color(0xFFAEB4C2)
            innerCardColor = Color(0xFF1A1D24).copy(alpha = 0.86f)
            pillBg = accentColor.copy(alpha = 0.24f)
            pillText = Color(0xFFFFFFFF)
            bgBrush = Brush.linearGradient(
                listOf(Color.Black.copy(alpha = alpha), Color(0xFF07080B).copy(alpha = alpha)),
            )
            borderBrush = Brush.linearGradient(
                listOf(accentColor.copy(alpha = 0.65f), accentColor.copy(alpha = 0.35f)),
            )
        }

        CustomWidgetStyle.GRADIENT -> {
            val darkStart = Color(
                red = accentColor.red * 0.42f,
                green = accentColor.green * 0.42f,
                blue = accentColor.blue * 0.48f,
                alpha = alpha,
            )
            val midColor = accentColor.copy(alpha = alpha)
            val endColor = Color(
                red = (accentColor.red + 0.12f).coerceAtMost(1f),
                green = (accentColor.green + 0.10f).coerceAtMost(1f),
                blue = (accentColor.blue + 0.14f).coerceAtMost(1f),
                alpha = alpha,
            )
            val darkText = midColor.luminance() > 0.58f
            textPrimary = if (darkText) Color(0xFF111318) else Color.White
            textSecondary = if (darkText) Color(0xFF383E4C) else Color(0xFFDCE3F2)
            innerCardColor = if (darkText) Color.White.copy(alpha = 0.38f) else Color.Black.copy(alpha = 0.24f)
            pillBg = if (darkText) Color.Black.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.20f)
            pillText = textPrimary
            bgBrush = Brush.linearGradient(listOf(darkStart, midColor, endColor))
            borderBrush = Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.12f)),
            )
        }

        CustomWidgetStyle.DYNAMIC -> {
            val dynSurface = MaterialTheme.colorScheme.surfaceContainerHighest
            textPrimary = MaterialTheme.colorScheme.onSurface
            textSecondary = MaterialTheme.colorScheme.onSurfaceVariant
            innerCardColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f)
            pillBg = accentColor.copy(alpha = if (isDark) 0.28f else 0.16f)
            pillText = if (isDark) Color.White else accentColor
            bgBrush = Brush.linearGradient(
                listOf(
                    dynSurface.copy(alpha = alpha),
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha),
                ),
            )
            borderBrush = Brush.linearGradient(
                listOf(accentColor.copy(alpha = 0.42f), MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            )
        }

        CustomWidgetStyle.GLASS -> {
            val base = if (isDark) Color(0xFF141824) else Color(0xFFF4F6FB)
            textPrimary = if (isDark) Color(0xFFF6F7FB) else Color(0xFF141720)
            textSecondary = if (isDark) Color(0xFFC7CDDB) else Color(0xFF474E5E)
            innerCardColor = if (isDark) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.55f)
            pillBg = accentColor.copy(alpha = if (isDark) 0.28f else 0.16f)
            pillText = if (isDark) Color.White else accentColor
            bgBrush = Brush.linearGradient(
                listOf(
                    base.copy(alpha = alpha),
                    Color(
                        red = (base.red * 0.85f + accentColor.red * 0.15f),
                        green = (base.green * 0.85f + accentColor.green * 0.15f),
                        blue = (base.blue * 0.85f + accentColor.blue * 0.15f),
                        alpha = alpha,
                    ),
                ),
            )
            borderBrush = Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = if (isDark) 0.42f else 0.78f),
                    accentColor.copy(alpha = 0.36f),
                ),
            )
        }
    }

    // Simulated home-screen wallpaper container so transparency changes are immediately visible
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF1B2440),
                        Color(0xFF3E2D6D),
                        Color(0xFF19586E),
                    ),
                ),
            )
            .padding(14.dp),
    ) {
        // Subtle wallpaper orb decorations behind the widget
        Box(
            modifier = Modifier
                .size(110.dp)
                .align(Alignment.TopEnd)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.35f)),
        )
        Box(
            modifier = Modifier
                .size(84.dp)
                .align(Alignment.BottomStart)
                .clip(CircleShape)
                .background(Color(0xFF4DD0E1).copy(alpha = 0.28f)),
        )

        // Actual live widget preview surface
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(cornerDp))
                .background(bgBrush)
                .border(BorderStroke(1.2.dp, borderBrush), RoundedCornerShape(cornerDp))
                .padding(rootPad),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(if (compact) 14.dp else 16.dp)
                            .clip(PillShape)
                            .background(accentColor),
                    )
                    Text(
                        text = config.title.ifBlank { "Мой день" },
                        color = textPrimary,
                        fontSize = if (compact) 12.5.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = snapshot.updatedAt,
                        color = textSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = textSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                    AnimatedVisibility(visible = config.showQrQuickButton) {
                        Surface(
                            shape = PillShape,
                            color = accentColor,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCode2,
                                    contentDescription = null,
                                    tint = onAccent,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "QR",
                                    color = onAccent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // Module 1: Next Lesson
                AnimatedVisibility(
                    visible = config.showNextLesson,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = innerCardColor,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = cardPad, vertical = if (compact) 6.dp else 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = snapshot.nextLessonTitle,
                                    color = textPrimary,
                                    fontSize = if (compact) 11.5.sp else 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(shape = PillShape, color = pillBg) {
                                    Text(
                                        text = snapshot.nextLessonBadge,
                                        color = pillText,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                text = snapshot.nextLessonSubtitle,
                                color = textSecondary,
                                fontSize = if (compact) 10.sp else 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Modules 2 & 3: GPA & Homework
                AnimatedVisibility(
                    visible = config.showGpaAndHotPoints || config.showHomeworkAndCdz,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (config.showGpaAndHotPoints) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = innerCardColor,
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = cardPad, vertical = if (compact) 6.dp else 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text("Балл и точки", color = textSecondary, fontSize = 10.sp, maxLines = 1)
                                    Text(
                                        text = snapshot.gpaText,
                                        color = textPrimary,
                                        fontSize = if (compact) 13.sp else 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = snapshot.hotPointsText,
                                        color = if (snapshot.hotPointsCount > 0) Color(0xFFFF8A80) else textSecondary,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (config.showHomeworkAndCdz) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = innerCardColor,
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = cardPad, vertical = if (compact) 6.dp else 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text("ДЗ и ЦДЗ", color = textSecondary, fontSize = 10.sp, maxLines = 1)
                                    Text(
                                        text = snapshot.homeworkSummary,
                                        color = textPrimary,
                                        fontSize = if (compact) 11.5.sp else 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = snapshot.homeworkSubtitle,
                                        color = textSecondary,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                // Module 4: Today Meal
                AnimatedVisibility(
                    visible = config.showTodayMeal,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = innerCardColor,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = cardPad, vertical = if (compact) 5.dp else 7.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text("Питание сегодня", color = textSecondary, fontSize = 10.sp, maxLines = 1)
                            Text(
                                text = snapshot.todayMealSummary,
                                color = textPrimary,
                                fontSize = if (compact) 10.5.sp else 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Module 5: Holidays Countdown
                AnimatedVisibility(
                    visible = config.showHolidaysCountdown,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = innerCardColor,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = cardPad, vertical = if (compact) 5.dp else 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = snapshot.holidaysTitle,
                                color = textPrimary,
                                fontSize = if (compact) 10.5.sp else 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Surface(shape = PillShape, color = pillBg) {
                                Text(
                                    text = snapshot.holidaysBadge,
                                    color = pillText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }

                val hasAny = config.showNextLesson ||
                    config.showGpaAndHotPoints ||
                    config.showHomeworkAndCdz ||
                    config.showTodayMeal ||
                    config.showHolidaysCountdown
                if (!hasAny) {
                    Text(
                        text = "Выберите хотя бы один модуль ниже",
                        color = textSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}

fun requestPinCustomDashboardWidget(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    val provider = ComponentName(context, CustomDashboardWidgetProvider::class.java)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.isRequestPinAppWidgetSupported) {
        val callbackIntent = Intent(context, CustomDashboardWidgetProvider::class.java).apply {
            action = CustomDashboardWidgetProvider.ACTION_REFRESH_CUSTOM_WIDGET
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val successCallback = PendingIntent.getBroadcast(
            context,
            provider.hashCode(),
            callbackIntent,
            flags,
        )
        val ok = runCatching {
            manager.requestPinAppWidget(provider, null, successCallback)
        }.getOrDefault(false)
        if (!ok) {
            Toast.makeText(
                context,
                "Добавьте «VibeДневник — Кастомный виджет» через меню лаунчера",
                Toast.LENGTH_LONG,
            ).show()
        }
    } else {
        Toast.makeText(
            context,
            "Лаунчер не поддерживает быстрое закрепление — добавьте виджет с рабочего стола",
            Toast.LENGTH_LONG,
        ).show()
    }
}

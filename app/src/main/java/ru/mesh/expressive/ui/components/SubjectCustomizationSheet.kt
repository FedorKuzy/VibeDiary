package ru.mesh.expressive.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.BubbleChart
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.DesignServices
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Forest
import androidx.compose.material.icons.outlined.Functions
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Opacity
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Architecture
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Biotech
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.SatelliteAlt
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SportsBasketball
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.data.local.SubjectCustomizationState
import ru.mesh.expressive.data.local.SubjectCustomizationStore
import ru.mesh.expressive.data.local.SubjectIconCatalog
import ru.mesh.expressive.data.local.SubjectIconCategory
import ru.mesh.expressive.data.local.SubjectIconOption
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.PillShape
import java.util.Locale

/**
 * Преобразует ID из [SubjectIconCatalog] в векторную иконку Material 3
 * (минималистичные Outlined и выразительные Rounded).
 */
fun resolveSubjectIconVector(iconId: String): ImageVector = when (iconId) {
    // Математика
    "math_calculate" -> Icons.Rounded.Calculate
    "math_functions" -> Icons.Outlined.Functions
    "math_architecture" -> Icons.Rounded.Architecture
    "math_timeline" -> Icons.Outlined.Timeline
    "math_category" -> Icons.Outlined.Category
    // Физика и астрономия
    "phys_bolt" -> Icons.Rounded.Bolt
    "phys_science" -> Icons.Outlined.Science
    "phys_hub" -> Icons.Outlined.Hub
    "phys_satellite" -> Icons.Rounded.SatelliteAlt
    "phys_speed" -> Icons.Outlined.Speed
    // Химия
    "chem_science" -> Icons.Rounded.Science
    "chem_biotech" -> Icons.Rounded.Biotech
    "chem_bubbles" -> Icons.Outlined.BubbleChart
    "chem_opacity" -> Icons.Outlined.Opacity
    "chem_fire" -> Icons.Rounded.LocalFireDepartment
    // Биология и экология
    "bio_eco" -> Icons.Rounded.Eco
    "bio_spa" -> Icons.Outlined.Spa
    "bio_biotech" -> Icons.Rounded.Biotech
    "bio_forest" -> Icons.Outlined.Forest
    "bio_favorite" -> Icons.Rounded.Favorite
    // Информатика и ИКТ
    "info_code" -> Icons.Outlined.Code
    "info_terminal" -> Icons.Rounded.Terminal
    "info_memory" -> Icons.Outlined.Memory
    "info_laptop" -> Icons.Rounded.LaptopMac
    "info_data" -> Icons.Outlined.DataObject
    // Русский и литература
    "lit_menubook" -> Icons.AutoMirrored.Rounded.MenuBook
    "lit_stories" -> Icons.Outlined.AutoStories
    "lit_editnote" -> Icons.Outlined.EditNote
    "lit_quill" -> Icons.Rounded.HistoryEdu
    "lit_translate" -> Icons.Outlined.Translate
    // Иностранные языки
    "lang_translate" -> Icons.Rounded.Translate
    "lang_language" -> Icons.Outlined.Language
    "lang_forum" -> Icons.Rounded.Forum
    "lang_public" -> Icons.Outlined.Public
    "lang_voice" -> Icons.Rounded.RecordVoiceOver
    // История и общество
    "hist_balance" -> Icons.Rounded.AccountBalance
    "hist_gavel" -> Icons.Rounded.Gavel
    "hist_public" -> Icons.Outlined.Public
    "hist_groups" -> Icons.Outlined.Groups
    "hist_trending" -> Icons.AutoMirrored.Outlined.TrendingUp
    // География
    "geo_public" -> Icons.Rounded.Public
    "geo_explore" -> Icons.Outlined.Explore
    "geo_terrain" -> Icons.Rounded.Terrain
    "geo_map" -> Icons.Outlined.Map
    "geo_travel" -> Icons.Rounded.TravelExplore
    // Физкультура и ОБЗР
    "sport_fitness" -> Icons.Rounded.FitnessCenter
    "sport_basketball" -> Icons.Rounded.SportsBasketball
    "sport_run" -> Icons.AutoMirrored.Outlined.DirectionsRun
    "sport_shield" -> Icons.Outlined.Shield
    "sport_safety" -> Icons.Rounded.HealthAndSafety
    // Творчество и труд
    "art_palette" -> Icons.Rounded.Palette
    "art_brush" -> Icons.Outlined.Brush
    "art_music" -> Icons.Rounded.MusicNote
    "art_design" -> Icons.Outlined.DesignServices
    "art_construction" -> Icons.Rounded.Construction
    // По умолчанию
    "def_school" -> Icons.Rounded.School
    "def_awesome" -> Icons.Outlined.AutoAwesome
    "def_bookmark" -> Icons.Outlined.Bookmark
    "def_star" -> Icons.Rounded.Star
    "def_lightbulb" -> Icons.Outlined.Lightbulb
    else -> Icons.Rounded.School
}

@Composable
private fun subjectCategoryToneColors(category: SubjectIconCategory): Pair<Color, Color> = when (category.toneIndex) {
    1 -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    2 -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
}

/**
 * Переиспользуемый M3 Expressive бейдж векторной иконки (или выбранного эмодзи) предмета.
 * Автоматически подбирает иконку по названию предмета и гармонирует с активной темой / AMOLED / Liquid Glass.
 */
@Composable
fun SubjectExpressiveIconBadge(
    subjectName: String,
    state: SubjectCustomizationState,
    size: Dp = 32.dp,
    modifier: Modifier = Modifier
) {
    val key = SubjectCustomizationStore.normalizeKey(subjectName)
    val customIconId = state.customIconIds[key]
    val customEmoji = state.customEmojis[key]?.trim().orEmpty()
    val resolvedIcon = remember(subjectName, customIconId) {
        SubjectIconCatalog.resolveIconForSubject(subjectName, state)
    }
    val (containerColor, contentColor) = subjectCategoryToneColors(resolvedIcon.category)
    val badgeShape = RoundedCornerShape((size.value * 0.34f).coerceIn(8f, 14f).dp)

    Surface(
        shape = badgeShape,
        color = containerColor.copy(alpha = 0.86f),
        border = BorderStroke(0.75.dp, contentColor.copy(alpha = 0.16f)),
        modifier = modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (customEmoji.isNotEmpty() && customIconId.isNullOrBlank()) {
                Text(
                    text = customEmoji,
                    fontSize = (size.value * 0.50f).coerceIn(13f, 22f).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            } else {
                Icon(
                    imageVector = resolveSubjectIconVector(resolvedIcon.id),
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size((size.value * 0.56f).coerceIn(14f, 24f).dp)
                )
            }
        }
    }
}

/**
 * Компактная пилюля-напоминание о скрытых предметах с восстановлением в 1 нажатие.
 */
@Composable
fun HiddenSubjectsBannerPill(
    hiddenCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (hiddenCount <= 0) return
    val word = when {
        hiddenCount % 100 in 11..14 -> "предметов"
        hiddenCount % 10 == 1 -> "предмет"
        hiddenCount % 10 in 2..4 -> "предмета"
        else -> "предметов"
    }
    Surface(
        onClick = onClick,
        shape = PillShape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.VisibilityOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "Скрыто: $hiddenCount $word · Вернуть",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * M3 Expressive ModalBottomSheet для локального управления предметами:
 * 5 векторных иконок на каждый предмет (минималистичные и тематические), эмодзи,
 * короткое название и локальное скрытие/восстановление.
 */
@Composable
fun SubjectCustomizationSheet(
    allSubjectNames: List<String>,
    onDismiss: () -> Unit
) {
    SubjectCustomizationSheet(
        subjectSummaries = emptyList(),
        weekSchedule = emptyMap(),
        extraSubjects = allSubjectNames,
        onDismiss = onDismiss
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SubjectCustomizationSheet(
    subjectSummaries: List<SubjectSummary> = emptyList(),
    weekSchedule: Map<String, List<LessonScheduleItem>> = emptyMap(),
    extraSubjects: List<String> = emptyList(),
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val state by SubjectCustomizationStore.state.collectAsState()

    LaunchedEffect(context) {
        SubjectCustomizationStore.ensureLoaded(context)
    }

    val allSubjects = remember(subjectSummaries, weekSchedule, extraSubjects, state) {
        val byKey = linkedMapOf<String, String>()
        fun addCandidate(raw: String?) {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return
            val key = SubjectCustomizationStore.normalizeKey(trimmed)
            if (key.isNotEmpty() && key !in byKey) {
                byKey[key] = trimmed
            }
        }
        subjectSummaries.forEach { addCandidate(it.subject) }
        weekSchedule.values.forEach { dayLessons ->
            dayLessons.forEach { addCandidate(it.subject) }
        }
        extraSubjects.forEach { addCandidate(it) }
        val ruLocale = Locale.forLanguageTag("ru")
        (state.hiddenSubjects + state.customNames.keys + state.customEmojis.keys + state.customIconIds.keys).forEach { key ->
            if (key !in byKey) {
                val pretty = key.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(ruLocale) else ch.toString()
                }
                byKey[key] = pretty
            }
        }
        byKey.entries
            .sortedWith(
                compareBy<Map.Entry<String, String>> { it.key in state.hiddenSubjects }
                    .thenBy { it.value.lowercase(ruLocale) }
            )
            .map { it.key to it.value }
    }

    val hiddenCount = state.hiddenSubjects.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        windowInsets = WindowInsets(0, 0, 0, 0),
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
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
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Предметы: названия, иконки и скрытие",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "5 иконок на предмет, эмодзи и скрытие — локально",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            if (hiddenCount > 0) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Скрыто предметов: $hiddenCount",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                SubjectCustomizationStore.restoreAllHidden(context)
                            },
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestoreFromTrash,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Вернуть все",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (allSubjects.isEmpty()) {
                ExpressiveEmptyState(
                    title = "Предметов пока нет",
                    subtitle = "После загрузки расписания или оценок предметы появятся здесь",
                    icon = Icons.Rounded.AutoAwesome
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 540.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 8.dp)
                ) {
                    items(
                        items = allSubjects,
                        key = { it.first }
                    ) { (key, originalName) ->
                        SubjectCustomizationItemCard(
                            subjectKey = key,
                            originalName = originalName,
                            state = state,
                            onSelectIcon = { iconId ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                SubjectCustomizationStore.setCustomIconId(context, originalName, iconId)
                            },
                            onSelectEmoji = { emoji ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val currentEmoji = state.customEmojis[key]
                                val nextEmoji = if (currentEmoji == emoji) "" else emoji
                                SubjectCustomizationStore.setCustomEmoji(context, originalName, nextEmoji)
                            },
                            onNameChange = { nextName ->
                                SubjectCustomizationStore.setCustomName(context, originalName, nextName)
                            },
                            onToggleHidden = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                SubjectCustomizationStore.toggleHidden(context, originalName)
                            },
                            onReset = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                SubjectCustomizationStore.resetSubject(context, originalName)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SubjectCustomizationItemCard(
    subjectKey: String,
    originalName: String,
    state: SubjectCustomizationState,
    onSelectIcon: (String) -> Unit,
    onSelectEmoji: (String) -> Unit,
    onNameChange: (String) -> Unit,
    onToggleHidden: () -> Unit,
    onReset: () -> Unit
) {
    val isHidden = subjectKey in state.hiddenSubjects
    val selectedEmoji = state.customEmojis[subjectKey].orEmpty()
    val savedIconId = state.customIconIds[subjectKey]
    val savedCustomName = state.customNames[subjectKey].orEmpty()
    var nameDraft by remember(subjectKey) { mutableStateOf(savedCustomName) }
    LaunchedEffect(subjectKey, savedCustomName) {
        val draftTrimmed = nameDraft.trim()
        val matchesStored = draftTrimmed == savedCustomName ||
            (savedCustomName.isEmpty() && draftTrimmed == originalName.trim())
        if (!matchesStored) {
            nameDraft = savedCustomName
        }
    }
    var showEmojiTab by remember(subjectKey) {
        mutableStateOf(selectedEmoji.isNotEmpty() && savedIconId.isNullOrBlank())
    }
    var showAllIconsPalette by remember(subjectKey) { mutableStateOf(false) }

    val curatedIcons = remember(originalName) {
        SubjectIconCatalog.curatedIconsForSubject(originalName)
    }
    val activeIcon = remember(originalName, state) {
        SubjectIconCatalog.resolveIconForSubject(originalName, state)
    }
    val previewTitle = SubjectCustomizationStore.formatNameWithoutEmoji(originalName, state)
    val isCustomized = selectedEmoji.isNotEmpty() || !savedIconId.isNullOrBlank() || savedCustomName.isNotEmpty() || isHidden

    Surface(
        shape = ExpressiveCardShape,
        color = if (isHidden) {
            MaterialTheme.colorScheme.surfaceContainerLowest
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            width = 0.75.dp,
            color = if (isHidden) {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isHidden) 0.78f else 1f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Заголовок предмета с живым M3 Expressive бейджем + кнопки «Скрыть / Вернуть» и «Сброс»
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
                    SubjectExpressiveIconBadge(
                        subjectName = originalName,
                        state = state,
                        size = 38.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = previewTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = buildString {
                            if (previewTitle != originalName) append(originalName)
                            if (isHidden) {
                                if (isNotEmpty()) append(" · ")
                                append("Скрыт локально")
                            } else if (isEmpty()) {
                                append(activeIcon.category.titleRu)
                            }
                        }
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isHidden) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isCustomized) {
                        IconButton(
                            onClick = {
                                nameDraft = ""
                                showEmojiTab = false
                                showAllIconsPalette = false
                                onReset()
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = "Сбросить предмет",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Surface(
                        onClick = onToggleHidden,
                        shape = PillShape,
                        color = if (isHidden) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (isHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                tint = if (isHidden) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isHidden) "Вернуть" else "Скрыть",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isHidden) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }

            // Переключатель «5 иконок / Эмодзи / Все иконки»
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = { showEmojiTab = false },
                    shape = PillShape,
                    color = if (!showEmojiTab) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ) {
                    Text(
                        text = "Иконки (5)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (!showEmojiTab) FontWeight.Bold else FontWeight.Medium,
                        color = if (!showEmojiTab) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                Surface(
                    onClick = {
                        showEmojiTab = true
                        showAllIconsPalette = false
                    },
                    shape = PillShape,
                    color = if (showEmojiTab) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ) {
                    Text(
                        text = "Эмодзи",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (showEmojiTab) FontWeight.Bold else FontWeight.Medium,
                        color = if (showEmojiTab) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                if (!showEmojiTab) {
                    Spacer(modifier = Modifier.weight(1f))
                    Surface(
                        onClick = { showAllIconsPalette = !showAllIconsPalette },
                        shape = PillShape,
                        color = if (showAllIconsPalette) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    ) {
                        Text(
                            text = if (showAllIconsPalette) "Свернуть палитру" else "Вся палитра",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (showAllIconsPalette) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            if (!showEmojiTab) {
                // 5 подобранных векторных иконок для этого предмета
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    curatedIcons.forEach { option ->
                        val isSelected = selectedEmoji.isEmpty() && activeIcon.id == option.id
                        SubjectIconPickerTile(
                            option = option,
                            isSelected = isSelected,
                            onClick = { onSelectIcon(option.id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                AnimatedVisibility(visible = showAllIconsPalette) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SubjectIconCatalog.allIcons
                            .filter { opt -> curatedIcons.none { it.id == opt.id } }
                            .forEach { option ->
                                val isSelected = selectedEmoji.isEmpty() && activeIcon.id == option.id
                                val (toneBg, toneFg) = subjectCategoryToneColors(option.category)
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) toneBg else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        width = if (isSelected) 1.5.dp else 0.75.dp,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
                                        }
                                    ),
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSelectIcon(option.id) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = resolveSubjectIconVector(option.id),
                                            contentDescription = option.labelRu,
                                            tint = if (isSelected) toneFg else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                            }
                    }
                }
            } else {
                // Строка быстрого выбора эмодзи
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selectedEmoji.isNotEmpty()) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable { onSelectEmoji("") }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Убрать эмодзи",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }

                    SubjectCustomizationStore.QUICK_EMOJIS.forEach { emoji ->
                        val isSelected = selectedEmoji == emoji
                        Surface(
                            shape = CircleShape,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = if (isSelected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))
                            },
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable { onSelectEmoji(emoji) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = emoji,
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }
                }
            }

            // Поле короткого названия
            OutlinedTextField(
                value = nameDraft,
                onValueChange = { updated ->
                    nameDraft = updated
                    onNameChange(updated)
                },
                label = { Text("Короткое название") },
                placeholder = { Text(originalName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = {
                    if (nameDraft.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                nameDraft = ""
                                onNameChange("")
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Очистить название",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SubjectIconPickerTile(
    option: SubjectIconOption,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (toneBg, toneFg) = subjectCategoryToneColors(option.category)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) toneBg else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 0.75.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
            }
        ),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 7.dp, horizontal = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = resolveSubjectIconVector(option.id),
                contentDescription = option.labelRu,
                tint = if (isSelected) toneFg else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = option.labelRu,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) toneFg else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

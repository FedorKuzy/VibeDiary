package ru.mesh.expressive.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ru.mesh.expressive.ui.theme.ExpressiveBadgeShape
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.PillShape

/**
 * Категория фильтрации в каталоге ИИ-моделей (чистый справочник, без сетевых запросов).
 */
enum class AiModelCategory(val label: String, val tagFilter: String? = null) {
    ALL("Все"),
    FREE("Бесплатно", "Бесплатно"),
    MATH("Математика", "Математика"),
    FAST("Быстрая", "Быстрая"),
    SMART("Умная", "Умная"),
    FAVORITES("Избранное"),
}

/**
 * Карточка модели в локальном каталоге OpenRouter (только метаданные и ссылки).
 */
@Immutable
data class AiCatalogModel(
    val id: String,
    val displayName: String,
    val provider: String,
    val contextBadge: String,
    val summary: String,
    val tags: List<String>,
    val isFree: Boolean = false,
)

/**
 * Чистый оффлайн-каталог популярных моделей OpenRouter (OpenRouter Free / DeepSeek /
 * Qwen / Llama / Gemini / Claude / GPT). Не выполняет сетевых запросов и не хранит ключи API.
 */
object AiModelCatalog {

    const val PREFS_NAME = "vibe_ai_model_catalog_v1"
    const val KEY_FAVORITES = "favorite_model_ids"

    val models: List<AiCatalogModel> = listOf(
        AiCatalogModel(
            id = "openrouter/free",
            displayName = "OpenRouter Free Router",
            provider = "OpenRouter",
            contextBadge = "128K",
            summary = "Автовыбор доступной бесплатной модели OpenRouter — удобно для повседневных задач и конспектов.",
            tags = listOf("Бесплатно", "Быстрая"),
            isFree = true,
        ),
        AiCatalogModel(
            id = "deepseek/deepseek-r1:free",
            displayName = "DeepSeek R1",
            provider = "DeepSeek",
            contextBadge = "128K",
            summary = "Глубокое пошаговое рассуждение: отлично разбирает алгебру, физику, геометрию и олимпиадные задачи.",
            tags = listOf("Бесплатно", "Математика", "Умная"),
            isFree = true,
        ),
        AiCatalogModel(
            id = "deepseek/deepseek-chat-v3-0324:free",
            displayName = "DeepSeek V3 0324",
            provider = "DeepSeek",
            contextBadge = "128K",
            summary = "Сбалансированная флагманская бесплатная модель для сочинений, объяснения тем и структурированных ответов.",
            tags = listOf("Бесплатно", "Умная", "Быстрая"),
            isFree = true,
        ),
        AiCatalogModel(
            id = "qwen/qwen3-235b-a22b:free",
            displayName = "Qwen 3 235B A22B",
            provider = "Qwen",
            contextBadge = "128K",
            summary = "Мощная MoE-модель с сильным русским языком, логикой, математикой и информатикой.",
            tags = listOf("Бесплатно", "Математика", "Умная"),
            isFree = true,
        ),
        AiCatalogModel(
            id = "meta-llama/llama-4-maverick:free",
            displayName = "Llama 4 Maverick",
            provider = "Meta",
            contextBadge = "1M",
            summary = "Огромный контекст до 1M токенов и высокая скорость — легко переваривает длинные параграфы и конспекты.",
            tags = listOf("Бесплатно", "Быстрая"),
            isFree = true,
        ),
        AiCatalogModel(
            id = "google/gemini-2.5-flash",
            displayName = "Gemini 2.5 Flash",
            provider = "Google",
            contextBadge = "1M",
            summary = "Сверхбыстрая мультимодальная модель с контекстом 1M: хороша для разборов фото заданий и быстрых проверок.",
            tags = listOf("Быстрая", "Математика"),
            isFree = false,
        ),
        AiCatalogModel(
            id = "google/gemini-2.5-pro",
            displayName = "Gemini 2.5 Pro",
            provider = "Google",
            contextBadge = "1M",
            summary = "Топовая модель рассуждений Google с контекстом 1M для сложных контрольных, проектов и анализа больших текстов.",
            tags = listOf("Умная", "Математика"),
            isFree = false,
        ),
        AiCatalogModel(
            id = "anthropic/claude-sonnet-4",
            displayName = "Claude Sonnet 4",
            provider = "Anthropic",
            contextBadge = "200K",
            summary = "Эталонная ясность объяснений, чистый русский язык, сильное программирование и аккуратный разбор ошибок.",
            tags = listOf("Умная"),
            isFree = false,
        ),
        AiCatalogModel(
            id = "openai/gpt-4.1",
            displayName = "GPT-4.1",
            provider = "OpenAI",
            contextBadge = "1M",
            summary = "Точное следование инструкциям и формату JSON, большой контекст 1M и стабильные объяснения по всем предметам.",
            tags = listOf("Умная", "Быстрая"),
            isFree = false,
        ),
    )

    /**
     * Pure JVM-testable search and category filter helper.
     * Favorites are automatically sorted to the top while preserving catalog order within each group.
     */
    fun filterModels(
        query: String = "",
        category: AiModelCategory = AiModelCategory.ALL,
        favoriteIds: Set<String> = emptySet(),
    ): List<AiCatalogModel> {
        val needle = query.trim().lowercase()
        val filtered = models.filter { model ->
            val matchesCategory = when (category) {
                AiModelCategory.ALL -> true
                AiModelCategory.FAVORITES -> model.id in favoriteIds
                AiModelCategory.FREE -> model.isFree || model.tags.any { it.equals("Бесплатно", ignoreCase = true) }
                else -> {
                    val tag = category.tagFilter
                    tag == null || model.tags.any { it.equals(tag, ignoreCase = true) }
                }
            }
            if (!matchesCategory) return@filter false
            if (needle.isEmpty()) return@filter true
            model.id.lowercase().contains(needle) ||
                model.displayName.lowercase().contains(needle) ||
                model.provider.lowercase().contains(needle) ||
                model.summary.lowercase().contains(needle) ||
                model.contextBadge.lowercase().contains(needle) ||
                model.tags.any { it.lowercase().contains(needle) }
        }
        return if (favoriteIds.isEmpty()) {
            filtered
        } else {
            filtered.sortedByDescending { it.id in favoriteIds }
        }
    }

    /**
     * Builds the public OpenRouter model card URL (`https://openrouter.ai/<id>`).
     */
    fun openRouterUrl(modelId: String): String =
        "https://openrouter.ai/${modelId.trim().removePrefix("/")}"

    fun loadFavorites(context: Context): Set<String> = runCatching {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_FAVORITES, emptySet())
            ?.toSet()
            .orEmpty()
    }.getOrDefault(emptySet())

    fun saveFavorites(context: Context, favorites: Set<String>) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putStringSet(KEY_FAVORITES, favorites.toSet())
                .apply()
        }
    }
}

/**
 * M3 Expressive нижняя шторка «Библиотека ИИ-моделей» (OpenRouter).
 *
 * Строго оффлайн-каталог: без встроенного чата, без ввода API-ключей и без сетевых запросов.
 * Позволяет искать, фильтровать, сохранять избранные модели, копировать ID в 1 касание
 * и открывать карточку модели на openrouter.ai в браузере.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiModelCatalogSheet(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptics = rememberExpressiveHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(AiModelCategory.ALL) }
    var favoriteIds by remember { mutableStateOf(AiModelCatalog.loadFavorites(context)) }
    var copiedFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback != null) {
            delay(2200L)
            copiedFeedback = null
        }
    }

    val visibleModels = remember(query, selectedCategory, favoriteIds) {
        AiModelCatalog.filterModels(
            query = query,
            category = selectedCategory,
            favoriteIds = favoriteIds,
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Заголовок каталога
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Библиотека ИИ-моделей",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Справочник OpenRouter • только каталог, без отправки запросов",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ExpressiveIconButton(
                    tooltipText = "Закрыть",
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Поиск по каталогу
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                shape = PillShape,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        ExpressiveIconButton(
                            tooltipText = "Очистить поиск",
                            onClick = { query = "" },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Очистить",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                } else {
                    null
                },
                placeholder = {
                    Text(
                        text = "Поиск: DeepSeek, Qwen, Gemini, 1M...",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            // Категории фильтрации
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(AiModelCategory.entries, key = { it.name }) { category ->
                    val selected = selectedCategory == category
                    val countSuffix = if (category == AiModelCategory.FAVORITES && favoriteIds.isNotEmpty()) {
                        " (${favoriteIds.size})"
                    } else {
                        ""
                    }
                    FilterChip(
                        selected = selected,
                        onClick = {
                            haptics.tabSwitch()
                            selectedCategory = category
                        },
                        shape = PillShape,
                        leadingIcon = if (category == AiModelCategory.FAVORITES) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                                )
                            }
                        } else {
                            null
                        },
                        label = {
                            Text(
                                text = "${category.label}$countSuffix",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            )
                        },
                    )
                }
            }

            // Подтверждение копирования ID
            AnimatedVisibility(
                visible = copiedFeedback != null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Surface(
                    shape = ExpressiveBadgeShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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
                            text = copiedFeedback.orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Список моделей
            if (visibleModels.isEmpty()) {
                Surface(
                    shape = ExpressiveCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (selectedCategory == AiModelCategory.FAVORITES) {
                                "В избранном пока пусто"
                            } else {
                                "Модели не найдены"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (selectedCategory == AiModelCategory.FAVORITES) {
                                "Нажмите на звёздочку у любой модели, чтобы закрепить её сверху."
                            } else {
                                "Попробуйте другой запрос или сбросьте фильтр категории."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    itemsIndexed(
                        items = visibleModels,
                        key = { _, model -> model.id },
                    ) { index, model ->
                        val isFavorite = model.id in favoriteIds
                        AiCatalogModelCard(
                            model = model,
                            isFavorite = isFavorite,
                            modifier = Modifier.auroraCascade(index = index, maxStaggerIndex = 6),
                            onToggleFavorite = {
                                haptics.toggle(!isFavorite)
                                val updated = if (isFavorite) {
                                    favoriteIds - model.id
                                } else {
                                    favoriteIds + model.id
                                }
                                favoriteIds = updated
                                AiModelCatalog.saveFavorites(context, updated)
                            },
                            onCopyId = {
                                haptics.confirm()
                                clipboard.setText(AnnotatedString(model.id))
                                copiedFeedback = "ID скопирован: ${model.id}"
                            },
                            onOpenOnOpenRouter = {
                                haptics.tap()
                                val url = AiModelCatalog.openRouterUrl(model.id)
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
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
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiCatalogModelCard(
    model: AiCatalogModel,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onCopyId: () -> Unit,
    onOpenOnOpenRouter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardGradient = if (model.isFree) {
        Brush.verticalGradient(
            colors = listOf(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.14f),
            ),
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        )
    }

    Surface(
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = if (isFavorite) 1.dp else 0.75.dp,
            color = if (isFavorite) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
            },
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(cardGradient)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = model.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                text = model.contextBadge,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Text(
                        text = model.id,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = if (isFavorite) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleFavorite),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = if (isFavorite) "Убрать из избранного" else "В избранное",
                            tint = if (isFavorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            Text(
                text = model.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                ) {
                    Text(
                        text = model.provider,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                model.tags.forEach { tag ->
                    val isFreeTag = tag.equals("Бесплатно", ignoreCase = true)
                    Surface(
                        shape = PillShape,
                        color = if (isFreeTag) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                        },
                    ) {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isFreeTag) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onCopyId,
                    shape = PillShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Скопировать ID модели",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Surface(
                    onClick = onOpenOnOpenRouter,
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInNew,
                            contentDescription = "Открыть на OpenRouter",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "OpenRouter",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

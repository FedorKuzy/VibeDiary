package ru.mesh.expressive.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.study.FlashcardDeck
import ru.mesh.expressive.data.study.FlashcardItem
import ru.mesh.expressive.data.study.FlashcardsStore
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.theme.ScoreGreen

/**
 * Material 3 ModalBottomSheet для офлайн флеш-карточек:
 * - Переключатель сохранённых офлайн-колод (`filesDir/vibe_flashcards.json`)
 * - Копирование готового промпта карточек для внешнего ИИ + импорт JSON-ответа из буфера
 * - Интерактивные 3D-карточки (Вопрос <-> Ответ), «Знаю ✓» / «Повторить ↺», прогресс и сброс.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlashcardsSheet(
    onDismiss: () -> Unit,
    initialSubject: String = "",
    initialTopic: String = "",
    openCreateTabByDefault: Boolean = initialSubject.isNotBlank() || initialTopic.isNotBlank(),
    @Suppress("UNUSED_PARAMETER") sessionManager: SessionManager? = null,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { FlashcardsStore.forContext(context) }
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()

    var decks by remember { mutableStateOf(store.loadDecks()) }
    var isCreateMode by remember(initialSubject, initialTopic, openCreateTabByDefault) {
        mutableStateOf(openCreateTabByDefault || decks.isEmpty())
    }
    var selectedDeckId by remember {
        mutableStateOf(if (isCreateMode) null else decks.firstOrNull()?.id)
    }

    var subjectInput by remember(initialSubject) { mutableStateOf(initialSubject.trim()) }
    var topicInput by remember(initialTopic) { mutableStateOf(initialTopic.trim()) }
    var importedJsonDraft by remember { mutableStateOf("") }
    var generationError by remember { mutableStateOf<String?>(null) }

    var currentCardIndex by remember(selectedDeckId) { mutableIntStateOf(0) }
    var isFlipped by remember(selectedDeckId, currentCardIndex) { mutableStateOf(false) }
    var pendingDeleteDeck by remember { mutableStateOf<FlashcardDeck?>(null) }

    val activeDeck = remember(decks, selectedDeckId, isCreateMode) {
        if (isCreateMode) null else decks.firstOrNull { it.id == selectedDeckId } ?: decks.firstOrNull()
    }

    LaunchedEffect(activeDeck?.id, activeDeck?.cards?.size) {
        val count = activeDeck?.cards?.size ?: 0
        if (count > 0 && currentCardIndex >= count) {
            currentCardIndex = 0
        }
    }

    fun buildCombinedExternalPrompt(): String? {
        val subj = subjectInput.trim()
        val top = topicInput.trim()
        if (subj.isBlank() && top.isBlank()) {
            generationError = "Укажите предмет или тему для промпта карточек."
            return null
        }
        val (sysPrompt, userPrompt) = FlashcardsStore.buildGenerationPrompts(
            subject = subj,
            topic = top,
            targetCount = 9,
        )
        return "$sysPrompt\n\n$userPrompt"
    }

    fun importCardsFromRawText(rawText: String) {
        val clean = rawText.trim()
        if (clean.isBlank()) {
            generationError = "Вставьте JSON или список карточек из ответа внешнего ИИ."
            return
        }
        val parsedCards = FlashcardsStore.parseFlashcardsFromAiResponse(clean)
        if (parsedCards.isEmpty()) {
            generationError = "Не удалось распознать карточки. Скопируйте JSON-массив из ответа внешнего ИИ и попробуйте снова."
            return
        }
        generationError = null
        val subj = subjectInput.trim().ifBlank { "Учёба" }
        val top = topicInput.trim().ifBlank { subj }.take(140)
        scope.launch {
            val savedDeck = withContext(Dispatchers.IO) {
                store.saveDeck(
                    FlashcardDeck(
                        subject = subj,
                        topic = top,
                        cards = parsedCards,
                    ),
                )
            }
            val refreshed = withContext(Dispatchers.IO) { store.loadDecks() }
            decks = refreshed
            selectedDeckId = savedDeck.id
            isCreateMode = false
            importedJsonDraft = ""
            currentCardIndex = 0
            isFlipped = false
            Toast.makeText(
                context,
                "Сохранено офлайн: ${savedDeck.totalCount} карт.",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        windowInsets = WindowInsets(0, 0, 0, 0),
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                width = 32.dp,
                height = 4.dp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Style,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Флеш-карточки",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (decks.isEmpty()) {
                                "Сохраняются на устройстве и работают офлайн"
                            } else {
                                "Офлайн-колод: ${decks.size}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            // Deck switcher: «Создать по теме» + saved offline decks
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                item(key = "create_deck_chip") {
                    FilterChip(
                        selected = isCreateMode,
                        onClick = {
                            isCreateMode = true
                            generationError = null
                        },
                        label = {
                            Text(
                                text = "Создать по теме",
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }

                items(decks, key = { it.id }) { deck ->
                    val isSelected = !isCreateMode && activeDeck?.id == deck.id
                    val chipTitle = deck.subject.ifBlank { deck.topic }.take(20)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            isCreateMode = false
                            selectedDeckId = deck.id
                            currentCardIndex = 0
                            isFlipped = false
                        },
                        label = {
                            Text(
                                text = "$chipTitle (${deck.knownCount}/${deck.totalCount})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }

            if (isCreateMode || activeDeck == null) {
                // Creation Panel
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ExpressiveCardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Новая колода",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = "Офлайн + Внешний ИИ",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Text(
                            text = "1) Скопируйте промпт и отправьте во внешний ИИ · 2) Вставьте JSON-ответ, чтобы сохранить колоду офлайн.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        OutlinedTextField(
                            value = subjectInput,
                            onValueChange = {
                                subjectInput = it
                                generationError = null
                            },
                            label = { Text("Предмет") },
                            placeholder = { Text("Например: Физика, История, Биология") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = topicInput,
                            onValueChange = {
                                topicInput = it
                                generationError = null
                            },
                            label = { Text("Тема или текст задания") },
                            placeholder = { Text("Например: Закон сохранения импульса, §14") },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Button(
                            onClick = {
                                val prompt = buildCombinedExternalPrompt() ?: return@Button
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Промпт карточек", prompt))
                                Toast.makeText(
                                    context,
                                    "Промпт карточек скопирован — вставьте во внешний ИИ",
                                    Toast.LENGTH_LONG,
                                ).show()
                            },
                            enabled = subjectInput.isNotBlank() || topicInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Скопировать промпт карточек для внешнего ИИ",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                val prompt = buildCombinedExternalPrompt() ?: return@FilledTonalButton
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Промпт карточек", prompt))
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
                            enabled = subjectInput.isNotBlank() || topicInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Открыть ${advSettings.preferredExternalAi.label}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        OutlinedTextField(
                            value = importedJsonDraft,
                            onValueChange = {
                                importedJsonDraft = it
                                generationError = null
                            },
                            label = { Text("Ответ от ИИ (JSON карточек)") },
                            placeholder = { Text("[{\"q\": \"Вопрос\", \"a\": \"Ответ\"}]") },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        AnimatedVisibility(visible = !generationError.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = generationError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                val textToParse = if (importedJsonDraft.isNotBlank()) {
                                    importedJsonDraft
                                } else {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clip = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                    importedJsonDraft = clip
                                    clip
                                }
                                importCardsFromRawText(textToParse)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (importedJsonDraft.isNotBlank()) {
                                    "Сохранить колоду офлайн"
                                } else {
                                    "Вставить JSON карточек из буфера"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
                // Study Mode for selected offline deck
                val deck = activeDeck
                val cards = deck.cards
                val safeIndex = currentCardIndex.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
                val currentCard = cards.getOrNull(safeIndex)
                val progressFraction = if (deck.totalCount > 0) {
                    deck.knownCount.toFloat() / deck.totalCount.toFloat()
                } else {
                    0f
                }
                val animatedProgress by animateFloatAsState(
                    targetValue = progressFraction,
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f),
                    label = "flashcardDeckProgress",
                )

                // Deck title + Progress bar + Reset & Delete actions
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = deck.subject.ifBlank { "Колода" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (deck.topic.isNotBlank() && !deck.topic.equals(deck.subject, ignoreCase = true)) {
                                Text(
                                    text = deck.topic,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (deck.knownCount > 0) {
                                IconButton(
                                    onClick = {
                                        val reset = store.resetDeckProgress(deck.id)
                                        if (reset != null) {
                                            decks = store.loadDecks()
                                            currentCardIndex = 0
                                            isFlipped = false
                                        }
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Сбросить прогресс",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { pendingDeleteDeck = deck },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Удалить колоду",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Знаю ${deck.knownCount} из ${deck.totalCount}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (deck.knownCount == deck.totalCount && deck.totalCount > 0) {
                                ScoreGreen
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                        Text(
                            text = if (cards.isNotEmpty()) "Карточка ${safeIndex + 1} / ${cards.size}" else "0 / 0",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(PillShape),
                        color = if (deck.knownCount == deck.totalCount && deck.totalCount > 0) {
                            ScoreGreen
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }

                // Completed deck banner
                if (deck.totalCount > 0 && deck.knownCount == deck.totalCount) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ScoreGreen.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, ScoreGreen.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = ScoreGreen,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = "Все карточки изучены!",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            TextButton(
                                onClick = {
                                    store.resetDeckProgress(deck.id)
                                    decks = store.loadDecks()
                                    currentCardIndex = 0
                                    isFlipped = false
                                },
                            ) {
                                Text("Заново")
                            }
                        }
                    }
                }

                // Interactive 3D Flip Card
                if (currentCard != null) {
                    FlashcardFlipCard(
                        card = currentCard,
                        isFlipped = isFlipped,
                        onToggleFlip = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            isFlipped = !isFlipped
                        },
                    )

                    val markCardAndAdvance: (Boolean) -> Unit = { known ->
                        haptic.performHapticFeedback(
                            if (known) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove,
                        )
                        val updatedDeck = store.updateCardKnown(
                            deckId = deck.id,
                            cardId = currentCard.id,
                            known = known,
                        )
                        decks = store.loadDecks()
                        val nextCards = updatedDeck?.cards ?: cards
                        if (nextCards.size > 1) {
                            // Prefer the next unknown card; otherwise advance circularly
                            val nextUnknownAfter = ((safeIndex + 1) until nextCards.size)
                                .firstOrNull { !nextCards[it].known }
                            val nextUnknownBefore = (0 until safeIndex)
                                .firstOrNull { !nextCards[it].known }
                            currentCardIndex = nextUnknownAfter
                                ?: nextUnknownBefore
                                ?: ((safeIndex + 1) % nextCards.size)
                        }
                        isFlipped = false
                    }

                    // «Повторить ↺» and «Знаю ✓» buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { markCardAndAdvance(false) },
                            modifier = Modifier.weight(1f),
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Повторить ↺",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Button(
                            onClick = { markCardAndAdvance(true) },
                            modifier = Modifier.weight(1f),
                            shape = PillShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Знаю ✓",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Prev / Next card controls
                    if (cards.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    currentCardIndex = if (safeIndex == 0) cards.lastIndex else safeIndex - 1
                                    isFlipped = false
                                },
                                shape = PillShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronLeft,
                                    contentDescription = "Предыдущая",
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Назад",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }

                            Text(
                                text = "Нажмите на карточку, чтобы перевернуть",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp),
                            )

                            FilledTonalButton(
                                onClick = {
                                    currentCardIndex = (safeIndex + 1) % cards.size
                                    isFlipped = false
                                },
                                shape = PillShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = "Далее",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = "Следующая",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteDeck?.let { deckToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteDeck = null },
            title = {
                Text(
                    text = "Удалить колоду?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = "Колода «${deckToDelete.displayTitle}» (${deckToDelete.totalCount} карт.) будет удалена с устройства.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        store.deleteDeck(deckToDelete.id)
                        val remaining = store.loadDecks()
                        decks = remaining
                        pendingDeleteDeck = null
                        if (remaining.isEmpty()) {
                            selectedDeckId = null
                            isCreateMode = true
                        } else {
                            selectedDeckId = remaining.first().id
                            currentCardIndex = 0
                            isFlipped = false
                        }
                        Toast.makeText(context, "Колода удалена", Toast.LENGTH_SHORT).show()
                    },
                    shape = PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Удалить")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteDeck = null },
                    shape = PillShape,
                ) {
                    Text("Отмена")
                }
            },
            shape = ExpressiveCardShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        )
    }
}

@Composable
private fun FlashcardFlipCard(
    card: FlashcardItem,
    isFlipped: Boolean,
    onToggleFlip: () -> Unit,
) {
    val density = LocalDensity.current.density
    val rotation by animateFloatAsState(
        targetValue = if (isFlipped) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 320f),
        label = "flashcardFlipRotation",
    )
    val showBack = rotation > 90f

    val containerColor = if (showBack) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (showBack) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val borderColor = when {
        card.known -> ScoreGreen.copy(alpha = 0.55f)
        showBack -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(236.dp)
            .graphicsLayer {
                rotationY = rotation
                cameraDistance = 14f * density
            }
            .clip(ExpressiveCardShape)
            .clickable(onClick = onToggleFlip),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.5.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(236.dp)
                .graphicsLayer {
                    if (showBack) rotationY = 180f
                }
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = PillShape,
                    color = if (showBack) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                ) {
                    Text(
                        text = if (showBack) "ОТВЕТ" else "ВОПРОС",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (showBack) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    )
                }

                if (card.known) {
                    Surface(
                        shape = PillShape,
                        color = ScoreGreen.copy(alpha = 0.18f),
                    ) {
                        Text(
                            text = "Знаю ✓",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = ScoreGreen,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 12.dp)
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (showBack) card.back else card.front,
                    style = if (showBack) {
                        MaterialTheme.typography.bodyLarge
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    fontWeight = if (showBack) FontWeight.Medium else FontWeight.SemiBold,
                    color = contentColor,
                    textAlign = TextAlign.Center,
                )
            }

            Text(
                text = if (showBack) "Нажмите, чтобы вернуться к вопросу" else "Нажмите, чтобы открыть ответ",
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.65f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

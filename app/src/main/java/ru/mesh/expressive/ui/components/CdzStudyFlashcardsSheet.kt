package ru.mesh.expressive.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.LocalIsDarkTheme
import ru.mesh.expressive.ui.theme.PillShape

enum class FlashcardMarkStatus {
    UNSEEN,
    KNOWN,
    REPEAT
}

data class StudyFlashcard(
    val id: Int,
    val front: String,
    val back: String,
    val example: String = "",
    val status: FlashcardMarkStatus = FlashcardMarkStatus.UNSEEN
)

private const val FLASHCARDS_SYSTEM_PROMPT =
    "Ты — опытный школьный репетитор. Составляй точные, краткие и понятные флеш-карточки для быстрого повторения темы на русском языке. " +
        "Возвращай ТОЛЬКО валидный JSON-массив из 6-8 объектов вида " +
        "[{\"front\":\"Вопрос или термин\",\"back\":\"Чёткое правило или ответ\",\"example\":\"Короткий пример или формула\"}]. " +
        "Никакого текста до или после JSON."

private val DEFAULT_SUBJECT_CHIPS = listOf(
    "Алгебра",
    "Геометрия",
    "Физика",
    "Химия",
    "Биология",
    "Русский язык",
    "История",
    "Обществознание",
    "Английский язык",
    "Информатика"
)

private fun buildFlashcardsPrompt(subject: String, topicOrHomework: String): String = buildString {
    appendLine("Создай ровно 7 учебных флеш-карточек (от 6 до 8) для школьника по следующим данным.")
    if (subject.isNotBlank()) {
        appendLine("Предмет: ${subject.trim()}")
    }
    appendLine("Тема / домашнее задание:")
    appendLine(topicOrHomework.trim().take(3500))
    appendLine()
    appendLine("Требования к каждой карточке:")
    appendLine("- front: конкретный вопрос, определение или термин (коротко, до 120 символов)")
    appendLine("- back: понятный ответ, правило, формула или ключевой факт (1-3 коротких предложения)")
    appendLine("- example: короткий наглядный пример, задача или подсказка для запоминания")
    appendLine("- Верни ТОЛЬКО JSON-массив объектов [{\"front\": ..., \"back\": ..., \"example\": ...}].")
}

internal fun parseFlashcardsFromAiResponse(raw: String): List<StudyFlashcard> {
    val cleaned = raw.trim()
        .replace(Regex("""^```(?:json|text)?\s*""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*```$"""), "")
        .trim()
    if (cleaned.isBlank()) return emptyList()

    // 1. Try JSON array (either directly or wrapped in an object like {"cards": [...]})
    val jsonArray: JSONArray? = runCatching {
        when {
            cleaned.startsWith("[") -> JSONArray(cleaned)
            cleaned.startsWith("{") -> {
                val obj = JSONObject(cleaned)
                obj.optJSONArray("cards")
                    ?: obj.optJSONArray("flashcards")
                    ?: obj.optJSONArray("items")
            }
            else -> {
                val start = cleaned.indexOf('[')
                val end = cleaned.lastIndexOf(']')
                if (start >= 0 && end > start) {
                    JSONArray(cleaned.substring(start, end + 1))
                } else null
            }
        }
    }.getOrNull()

    if (jsonArray != null) {
        val parsed = mutableListOf<StudyFlashcard>()
        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.optJSONObject(i) ?: continue
            val front = (obj.optString("front").ifBlank {
                obj.optString("question").ifBlank { obj.optString("term") }
            }).trim()
            val back = (obj.optString("back").ifBlank {
                obj.optString("answer").ifBlank { obj.optString("rule") }
            }).trim()
            val example = (obj.optString("example").ifBlank {
                obj.optString("hint")
            }).trim()
            if (front.isNotBlank() && back.isNotBlank()) {
                parsed += StudyFlashcard(
                    id = parsed.size + 1,
                    front = front,
                    back = back,
                    example = example
                )
            }
        }
        if (parsed.isNotEmpty()) return parsed.take(8)
    }

    // 2. Fallback: numbered text blocks ("1. Вопрос: ... Ответ: ... Пример: ...")
    val blocks = cleaned.split(Regex("""(?m)(?=^\s*\d+[.)]\s+)"""))
        .map { it.trim() }
        .filter { it.isNotBlank() }
    val textCards = mutableListOf<StudyFlashcard>()
    for (block in blocks) {
        val body = block.replaceFirst(Regex("""^\s*\d+[.)]\s+"""), "").trim()
        val lines = body.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.size >= 2) {
            val front = lines[0]
                .replaceFirst(Regex("""^(?:Вопрос|Термин|Front)\s*:\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
            var back = ""
            var example = ""
            for (line in lines.drop(1)) {
                when {
                    line.startsWith("Пример:", ignoreCase = true) || line.startsWith("Example:", ignoreCase = true) -> {
                        example = line.substringAfter(":").trim()
                    }
                    else -> {
                        val cleanedLine = line.replaceFirst(
                            Regex("""^(?:Ответ|Правило|Back)\s*:\s*""", RegexOption.IGNORE_CASE),
                            ""
                        ).trim()
                        back = if (back.isBlank()) cleanedLine else "$back $cleanedLine"
                    }
                }
            }
            if (front.isNotBlank() && back.isNotBlank()) {
                textCards += StudyFlashcard(
                    id = textCards.size + 1,
                    front = front,
                    back = back,
                    example = example
                )
            }
        }
    }
    return textCards.take(8)
}

internal fun formatFlashcardsCheatSheet(
    subject: String,
    topicOrHomework: String,
    cards: List<StudyFlashcard>
): String = buildString {
    val headerSubject = subject.trim().ifBlank { "Учёба" }
    appendLine("Шпаргалка ($headerSubject)")
    if (topicOrHomework.isNotBlank()) {
        appendLine("Тема: ${topicOrHomework.trim().take(180)}")
    }
    appendLine()
    cards.forEachIndexed { idx, card ->
        appendLine("${idx + 1}. ${card.front}")
        appendLine("   Ответ: ${card.back}")
        if (card.example.isNotBlank()) {
            appendLine("   Пример: ${card.example}")
        }
        if (idx < cards.lastIndex) appendLine()
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalLayoutApi::class
)
@Composable
fun CdzStudyFlashcardsSheet(
    subject: String = "",
    topicOrHomework: String = "",
    @Suppress("UNUSED_PARAMETER") sessionManager: SessionManager,
    onDismiss: () -> Unit,
    suggestedSubjects: List<String> = emptyList()
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val isDark = LocalIsDarkTheme.current
    val scope = rememberCoroutineScope()
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()

    var subjectInput by remember(subject) { mutableStateOf(subject) }
    var topicInput by remember(topicOrHomework) { mutableStateOf(topicOrHomework) }
    var isInputExpanded by remember(topicOrHomework) { mutableStateOf(true) }

    var cards by remember { mutableStateOf<List<StudyFlashcard>>(emptyList()) }
    var flippedCardIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showCheatSheetView by remember { mutableStateOf(false) }
    var repeatOnlyFilter by remember { mutableStateOf(false) }

    fun buildExternalFlashcardsPrompt(): String? {
        val cleanTopic = topicInput.trim()
        if (cleanTopic.isBlank() && subjectInput.isBlank()) {
            errorMessage = "Введите тему, параграф или вставьте текст домашнего задания."
            return null
        }
        errorMessage = null
        return "$FLASHCARDS_SYSTEM_PROMPT\n\n${buildFlashcardsPrompt(subjectInput, cleanTopic.ifBlank { subjectInput })}"
    }

    fun importCardsFromClipboard() {
        val clip = clipboardManager.getText()?.text?.trim().orEmpty()
        if (clip.isBlank()) {
            errorMessage = "Буфер обмена пуст. Скопируйте JSON-ответ с карточками от внешнего ИИ."
            return
        }
        val parsed = parseFlashcardsFromAiResponse(clip)
        if (parsed.isEmpty()) {
            errorMessage = "Не удалось распознать карточки в буфере. Скопируйте JSON-массив от внешнего ИИ."
            return
        }
        errorMessage = null
        cards = parsed
        flippedCardIds = emptySet()
        repeatOnlyFilter = false
        isInputExpanded = false
        showCheatSheetView = false
        Toast.makeText(context, "Загружено карточек: ${parsed.size}", Toast.LENGTH_SHORT).show()
    }

    val knownCount = cards.count { it.status == FlashcardMarkStatus.KNOWN }
    val repeatCount = cards.count { it.status == FlashcardMarkStatus.REPEAT }
    val effectiveRepeatOnly = repeatOnlyFilter && repeatCount > 0
    val activeCards = remember(cards, effectiveRepeatOnly) {
        if (effectiveRepeatOnly) {
            cards.filter { it.status == FlashcardMarkStatus.REPEAT }.ifEmpty { cards }
        } else {
            cards
        }
    }

    val pagerState = rememberPagerState(pageCount = { activeCards.size.coerceAtLeast(1) })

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
            // Header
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
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Style,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Флеш-карточки",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        val sub = subjectInput.trim().ifBlank { "Шпаргалка и карточки 6–8 шт. через внешний ИИ" }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            // Topic editor (always open initially when empty, or toggled when cards exist)
            AnimatedVisibility(
                visible = isInputExpanded || cards.isEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val subjectChoices = remember(suggestedSubjects) {
                            (suggestedSubjects.filter { it.isNotBlank() } + DEFAULT_SUBJECT_CHIPS)
                                .distinct()
                                .take(10)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            subjectChoices.forEach { subjChoice ->
                                FilterChip(
                                    selected = subjectInput.equals(subjChoice, ignoreCase = true),
                                    onClick = { subjectInput = subjChoice },
                                    label = { Text(subjChoice, style = MaterialTheme.typography.labelSmall) },
                                    shape = PillShape
                                )
                            }
                        }

                        OutlinedTextField(
                            value = subjectInput,
                            onValueChange = { subjectInput = it },
                            label = { Text("Предмет (необязательно)") },
                            placeholder = { Text("Например: Физика, История, Алгебра") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = topicInput,
                            onValueChange = { topicInput = it },
                            label = { Text("Тема или текст задания") },
                            placeholder = { Text("Например: Законы Ньютона, причастия или вставьте ДЗ") },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = {
                                val prompt = buildExternalFlashcardsPrompt() ?: return@Button
                                clipboardManager.setText(AnnotatedString(prompt))
                                Toast.makeText(
                                    context,
                                    "Промпт карточек скопирован — вставьте во внешний ИИ",
                                    Toast.LENGTH_LONG
                                ).show()
                            },
                            enabled = topicInput.isNotBlank() || subjectInput.isNotBlank(),
                            shape = PillShape,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Скопировать промпт карточек для внешнего ИИ",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val prompt = buildExternalFlashcardsPrompt() ?: return@FilledTonalButton
                                    clipboardManager.setText(AnnotatedString(prompt))
                                    val aiLabel = advSettings.preferredExternalAi.label
                                    val aiUrl = advSettings.resolveExternalAiUrl()
                                    Toast.makeText(
                                        context,
                                        "Промпт скопирован — вставьте в $aiLabel",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(aiUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    }
                                },
                                enabled = topicInput.isNotBlank() || subjectInput.isNotBlank(),
                                shape = PillShape,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(advSettings.preferredExternalAi.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { importCardsFromClipboard() },
                                shape = PillShape,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Вставить JSON", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            errorMessage?.let { err ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        TextButton(
                            onClick = { importCardsFromClipboard() }
                        ) {
                            Text("Из буфера")
                        }
                    }
                }
            }

            if (cards.isNotEmpty()) {
                // Toolbar: Edit topic + Deck/List toggle + Progress counters
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = isInputExpanded,
                        onClick = { isInputExpanded = !isInputExpanded },
                        leadingIcon = {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Тема") },
                        shape = PillShape
                    )
                    FilterChip(
                        selected = !showCheatSheetView,
                        onClick = { showCheatSheetView = false },
                        label = { Text("Колода (${activeCards.size})") },
                        shape = PillShape
                    )
                    FilterChip(
                        selected = showCheatSheetView,
                        onClick = { showCheatSheetView = true },
                        label = { Text("Шпаргалка") },
                        shape = PillShape
                    )
                    if (repeatCount > 0) {
                        FilterChip(
                            selected = effectiveRepeatOnly,
                            onClick = {
                                repeatOnlyFilter = !effectiveRepeatOnly
                                scope.launch { pagerState.scrollToPage(0) }
                            },
                            label = { Text("Повторить: $repeatCount") },
                            shape = PillShape
                        )
                    }
                }

                // Counters strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val knowBg = if (isDark) Color(0xFF1B3B22) else Color(0xFFE8F5E9)
                    val knowFg = if (isDark) Color(0xFF81C784) else Color(0xFF2E7D32)
                    val repBg = if (isDark) Color(0xFF423015) else Color(0xFFFFF8E1)
                    val repFg = if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)

                    Surface(shape = PillShape, color = knowBg) {
                        Text(
                            text = "Знаю: $knownCount",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = knowFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    Surface(shape = PillShape, color = repBg) {
                        Text(
                            text = "Повторить: $repeatCount",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = repFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (knownCount > 0 || repeatCount > 0) {
                        TextButton(
                            onClick = {
                                cards = cards.map { it.copy(status = FlashcardMarkStatus.UNSEEN) }
                                repeatOnlyFilter = false
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Сброс", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                if (showCheatSheetView) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        cards.forEachIndexed { idx, card ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${idx + 1}. ${card.front}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = card.back,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (card.example.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "Пример: ${card.example}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Swipeable 3D Flip Deck
                    HorizontalPager(
                        state = pagerState,
                        pageSpacing = 12.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) { page ->
                        val card = activeCards.getOrNull(page) ?: return@HorizontalPager
                        val isFlipped = card.id in flippedCardIds
                        StudyFlipCard(
                            card = card,
                            cardIndex = page,
                            totalCards = activeCards.size,
                            isFlipped = isFlipped,
                            isDark = isDark,
                            onFlip = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                flippedCardIds = if (isFlipped) {
                                    flippedCardIds - card.id
                                } else {
                                    flippedCardIds + card.id
                                }
                            }
                        )
                    }

                    val currentCard = activeCards.getOrNull(pagerState.currentPage)
                    if (currentCard != null) {
                        fun markAndAdvance(newStatus: FlashcardMarkStatus) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val pageBefore = pagerState.currentPage
                            cards = cards.map {
                                if (it.id == currentCard.id) it.copy(status = newStatus) else it
                            }
                            if (pageBefore < activeCards.lastIndex) {
                                scope.launch { pagerState.animateScrollToPage(pageBefore + 1) }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { markAndAdvance(FlashcardMarkStatus.REPEAT) },
                                shape = PillShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Повторить", fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = { markAndAdvance(FlashcardMarkStatus.KNOWN) },
                                shape = PillShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isDark) Color(0xFF2E7D32) else Color(0xFF2E7D32),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Знаю", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        // Prev / Page / Next controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    if (pagerState.currentPage > 0) {
                                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                    }
                                },
                                enabled = pagerState.currentPage > 0
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Назад")
                            }
                            Text(
                                text = "${pagerState.currentPage + 1} / ${activeCards.size}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = {
                                    if (pagerState.currentPage < activeCards.lastIndex) {
                                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                    }
                                },
                                enabled = pagerState.currentPage < activeCards.lastIndex
                            ) {
                                Text("Далее")
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // Copy & Share cheat-sheet
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val text = formatFlashcardsCheatSheet(subjectInput, topicInput, cards)
                            clipboardManager.setText(AnnotatedString(text))
                            Toast.makeText(context, "Шпаргалка скопирована в буфер", Toast.LENGTH_SHORT).show()
                        },
                        shape = PillShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Скопировать шпаргалку", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            val text = formatFlashcardsCheatSheet(subjectInput, topicInput, cards)
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Шпаргалка: ${subjectInput.ifBlank { "Учёба" }}")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Поделиться шпаргалкой"))
                        },
                        shape = PillShape
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Поделиться", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun StudyFlipCard(
    card: StudyFlashcard,
    cardIndex: Int,
    totalCards: Int,
    isFlipped: Boolean,
    isDark: Boolean,
    onFlip: () -> Unit
) {
    val rotation by animateFloatAsState(
        targetValue = if (isFlipped) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "flashcard_flip"
    )
    val showingBack = rotation > 90f

    val borderColor = when (card.status) {
        FlashcardMarkStatus.KNOWN -> if (isDark) Color(0xFF81C784) else Color(0xFF2E7D32)
        FlashcardMarkStatus.REPEAT -> if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)
        FlashcardMarkStatus.UNSEEN -> if (showingBack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    }

    val containerColor = if (showingBack) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.45f else 0.35f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = containerColor,
        border = BorderStroke(1.5.dp, borderColor.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 230.dp, max = 290.dp)
            .graphicsLayer {
                rotationY = rotation
                cameraDistance = 12f * density
            }
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onFlip)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (showingBack) rotationY = 180f
                }
                .padding(18.dp)
        ) {
            if (!showingBack) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "ВОПРОС / ТЕРМИН · ${cardIndex + 1}/$totalCards",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        if (card.status != FlashcardMarkStatus.UNSEEN) {
                            Text(
                                text = if (card.status == FlashcardMarkStatus.KNOWN) "Знаю" else "Повторить",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = borderColor
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = card.front,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Нажмите на карточку, чтобы перевернуть · свайп ⇄",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = "ОТВЕТ / ПРАВИЛО · ${cardIndex + 1}/$totalCards",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = "Нажмите -> вопрос",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = card.back,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (card.example.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lightbulb,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Пример: ${card.example}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

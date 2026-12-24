package ru.mesh.expressive.data.study

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class FlashcardItem(
    @SerializedName("id")
    val id: String = UUID.randomUUID().toString(),
    @SerializedName("front")
    val front: String = "",
    @SerializedName("back")
    val back: String = "",
    @SerializedName("known")
    val known: Boolean = false,
)

data class FlashcardDeck(
    @SerializedName("id")
    val id: String = UUID.randomUUID().toString(),
    @SerializedName("subject")
    val subject: String = "",
    @SerializedName("topic")
    val topic: String = "",
    @SerializedName("createdAtMs")
    val createdAtMs: Long = System.currentTimeMillis(),
    @SerializedName("cards")
    val cards: List<FlashcardItem> = emptyList(),
) {
    val knownCount: Int
        get() = cards.count { it.known }

    val totalCount: Int
        get() = cards.size

    val displayTitle: String
        get() = when {
            subject.isNotBlank() && topic.isNotBlank() -> "$subject · $topic"
            subject.isNotBlank() -> subject
            topic.isNotBlank() -> topic
            else -> "Карточки"
        }
}

internal data class FlashcardsStorePayload(
    @SerializedName("version")
    val version: Int = 1,
    @SerializedName("decks")
    val decks: List<FlashcardDeck>? = emptyList(),
)

/**
 * Pure JVM-testable parser that converts raw AI output (JSON array or numbered Q/A / Вопрос/Ответ text)
 * into clean [FlashcardItem]s after stripping `<think>...</think>` reasoning blocks.
 */
fun parseFlashcardsFromAiResponse(raw: String): List<FlashcardItem> =
    FlashcardsStore.parseFlashcardsFromAiResponse(raw)

/**
 * Persistent offline JSON storage for AI-generated flashcards (`filesDir/vibe_flashcards.json`).
 * Supports [createForFile] for pure JVM unit tests.
 */
class FlashcardsStore private constructor(
    private val file: File,
) {
    private val lock = Any()
    private val gson = Gson()
    private var cachedDecks: List<FlashcardDeck>? = null

    fun loadDecks(): List<FlashcardDeck> = synchronized(lock) {
        loadLocked()
    }

    fun saveDeck(deck: FlashcardDeck): FlashcardDeck = synchronized(lock) {
        val cleanDeck = sanitizeDeck(deck)
        val current = loadLocked().filterNot { it.id == cleanDeck.id }
        val next = (listOf(cleanDeck) + current).sortedByDescending { it.createdAtMs }
        saveLocked(next)
        cleanDeck
    }

    fun updateCardKnown(
        deckId: String,
        cardId: String,
        known: Boolean,
    ): FlashcardDeck? = synchronized(lock) {
        val current = loadLocked()
        val idx = current.indexOfFirst { it.id == deckId }
        if (idx < 0) return null
        val target = current[idx]
        var changed = false
        val updatedCards = target.cards.map { card ->
            if (card.id == cardId) {
                changed = true
                card.copy(known = known)
            } else {
                card
            }
        }
        if (!changed) return target
        val updatedDeck = target.copy(cards = updatedCards)
        val mutable = current.toMutableList()
        mutable[idx] = updatedDeck
        saveLocked(mutable)
        updatedDeck
    }

    fun resetDeckProgress(deckId: String): FlashcardDeck? = synchronized(lock) {
        val current = loadLocked()
        val idx = current.indexOfFirst { it.id == deckId }
        if (idx < 0) return null
        val updatedDeck = current[idx].copy(
            cards = current[idx].cards.map { it.copy(known = false) },
        )
        val mutable = current.toMutableList()
        mutable[idx] = updatedDeck
        saveLocked(mutable)
        updatedDeck
    }

    fun deleteDeck(deckId: String): Boolean = synchronized(lock) {
        val current = loadLocked()
        val next = current.filterNot { it.id == deckId }
        if (next.size == current.size) return false
        saveLocked(next)
        true
    }

    fun clearAll() = synchronized(lock) {
        saveLocked(emptyList())
    }

    fun clearCache() = synchronized(lock) {
        cachedDecks = null
    }

    private fun loadLocked(): List<FlashcardDeck> {
        cachedDecks?.let { return it }
        if (!file.exists()) {
            cachedDecks = emptyList()
            return emptyList()
        }
        val loaded = runCatching {
            val raw = file.readText(Charsets.UTF_8).trim()
            if (raw.isBlank()) {
                emptyList()
            } else {
                parsePersistedJson(raw)
            }
        }.getOrDefault(emptyList())
        cachedDecks = loaded
        return loaded
    }

    private fun parsePersistedJson(raw: String): List<FlashcardDeck> {
        val trimmed = raw.trim()
        val rawDecks: List<FlashcardDeck> = if (trimmed.startsWith("[")) {
            val arr = runCatching { JsonParser.parseString(trimmed).asJsonArray }.getOrNull()
            arr?.mapNotNull { el ->
                runCatching { gson.fromJson(el, FlashcardDeck::class.java) }.getOrNull()
            }.orEmpty()
        } else {
            val payload = runCatching { gson.fromJson(trimmed, FlashcardsStorePayload::class.java) }.getOrNull()
            payload?.decks.orEmpty()
        }
        return sanitizeDecks(rawDecks)
    }

    private fun saveLocked(decks: List<FlashcardDeck>) {
        val clean = sanitizeDecks(decks).sortedByDescending { it.createdAtMs }
        cachedDecks = clean
        val json = gson.toJson(FlashcardsStorePayload(version = 1, decks = clean))
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile ?: file.absoluteFile.parentFile, "${file.name}.tmp")
            tmp.writeText(json, Charsets.UTF_8)
            runCatching {
                Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            }.onFailure {
                runCatching {
                    Files.move(
                        tmp.toPath(),
                        file.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }.onFailure {
                    file.writeText(json, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        }
    }

    private fun sanitizeDecks(decks: List<FlashcardDeck>): List<FlashcardDeck> {
        val seenIds = linkedSetOf<String>()
        return decks.mapNotNull { rawDeck ->
            val sanitized = sanitizeDeck(rawDeck)
            if (sanitized.cards.isEmpty() || !seenIds.add(sanitized.id)) return@mapNotNull null
            sanitized
        }
    }

    private fun sanitizeDeck(raw: FlashcardDeck): FlashcardDeck {
        val cleanId = (raw.id as String?).orEmpty().trim().ifBlank { UUID.randomUUID().toString() }
        val cleanSubject = (raw.subject as String?).orEmpty().trim().take(80)
        val cleanTopic = (raw.topic as String?).orEmpty().trim().take(160)
        val safeCreated = if (raw.createdAtMs > 0L) raw.createdAtMs else System.currentTimeMillis()
        val seenCards = linkedSetOf<String>()
        val rawCards: List<FlashcardItem> = (raw.cards as List<FlashcardItem>?).orEmpty()
        val cleanCards = rawCards.mapNotNull { item ->
            val front = (item.front as String?).orEmpty().trim()
            val back = (item.back as String?).orEmpty().trim()
            if (front.isBlank() || back.isBlank()) return@mapNotNull null
            val itemId = (item.id as String?).orEmpty().trim().ifBlank { UUID.randomUUID().toString() }
            if (!seenCards.add(itemId)) return@mapNotNull null
            FlashcardItem(
                id = itemId,
                front = front,
                back = back,
                known = item.known,
            )
        }
        return FlashcardDeck(
            id = cleanId,
            subject = cleanSubject,
            topic = cleanTopic,
            createdAtMs = safeCreated,
            cards = cleanCards,
        )
    }

    companion object {
        const val FILE_NAME = "vibe_flashcards.json"
        private const val MAX_PARSED_CARDS = 30

        private val THINK_BLOCK_REGEX = Regex("(?is)<think>.*?</think>")
        private val UNCLOSED_THINK_REGEX = Regex("(?is)<think>.*$")
        private val STOP_TOKEN_REGEX = Regex("""(?:<\|im_end\|>|<\|endoftext\|>|<\|eot_id\|>|<end_of_turn>|<\|end\|>|</s>)""")
        private val CODE_FENCE_REGEX = Regex("(?is)```(?:json)?\\s*(.*?)```")
        private val TRAILING_COMMA_REGEX = Regex(",\\s*([}\\]])")

        private val QUESTION_LINE_REGEX = Regex(
            """^(?:\s*(?:[-*•]+|\d+[.)]|карт(?:очка)?\s*\d*[:.)]?)\s*)*(?:\*{1,2}|_{1,2})?(?:вопрос|question|front|term|термин|q|в)(?:\s*#?\d+)?(?:\*{1,2}|_{1,2})?\s*[:\-–—]\s*(.+)$""",
            setOf(RegexOption.IGNORE_CASE),
        )
        private val ANSWER_LINE_REGEX = Regex(
            """^(?:\s*(?:[-*•]+|\d+[.)])\s*)*(?:\*{1,2}|_{1,2})?(?:ответ|answer|back|definition|определение|a|о)(?:\s*#?\d+)?(?:\*{1,2}|_{1,2})?\s*[:\-–—]\s*(.+)$""",
            setOf(RegexOption.IGNORE_CASE),
        )
        private val INLINE_ANSWER_SPLIT_REGEX = Regex(
            """\s*(?:[\/|;]|—|–|\s-\s)\s*(?:\*{1,2}|_{1,2})?(?:ответ|answer|back|definition|определение|a|о)(?:\s*#?\d+)?(?:\*{1,2}|_{1,2})?\s*[:\-–—]\s*""",
            setOf(RegexOption.IGNORE_CASE),
        )
        private val CARD_SEPARATOR_REGEX = Regex(
            """^\s*(?:---+|\*\*\*+|карт(?:очка)?\s*#?\d*\s*[:.]?)\s*$""",
            setOf(RegexOption.IGNORE_CASE),
        )

        private val FRONT_KEYS = listOf("front", "q", "question", "term", "вопрос", "термин")
        private val BACK_KEYS = listOf("back", "a", "answer", "definition", "ответ", "определение")
        private val ARRAY_CONTAINER_KEYS = listOf("cards", "flashcards", "items", "deck", "карточки")

        private val storesByPath = ConcurrentHashMap<String, FlashcardsStore>()

        fun createForFile(file: File): FlashcardsStore = FlashcardsStore(file)

        fun forContext(context: Context): FlashcardsStore {
            val target = File(context.applicationContext.filesDir, FILE_NAME)
            val key = runCatching { target.canonicalPath }.getOrDefault(target.absolutePath)
            return storesByPath.computeIfAbsent(key) { FlashcardsStore(target) }
        }

        fun loadDecks(context: Context): List<FlashcardDeck> = forContext(context).loadDecks()

        fun saveDeck(context: Context, deck: FlashcardDeck): FlashcardDeck = forContext(context).saveDeck(deck)

        fun updateCardKnown(
            context: Context,
            deckId: String,
            cardId: String,
            known: Boolean,
        ): FlashcardDeck? = forContext(context).updateCardKnown(deckId, cardId, known)

        fun deleteDeck(context: Context, deckId: String): Boolean = forContext(context).deleteDeck(deckId)

        /**
         * Builds concise Russian system and user prompts for generating 8–10 flashcards.
         */
        fun buildGenerationPrompts(
            subject: String,
            topic: String,
            targetCount: Int = 9,
        ): Pair<String, String> {
            val safeCount = targetCount.coerceIn(5, 12)
            val cleanSubject = subject.trim().ifBlank { "Школьный предмет" }
            val cleanTopic = topic.trim().ifBlank { cleanSubject }
            val systemPrompt = buildString {
                append("Ты школьный репетитор, который создаёт учебные карточки для запоминания (flashcards) на русском языке. ")
                append("Отвечай ТОЛЬКО валидным JSON-массивом объектов вида ")
                append("[{\"front\":\"Короткий точный вопрос или термин\",\"back\":\"Краткий понятный ответ, формула или правило\"}]. ")
                append("Без пояснений, без markdown-обёрток, без лишнего текста до или после JSON.")
            }
            val userPrompt = buildString {
                append("Создай ровно $safeCount учебных карточек (8–10 штук) по предмету «$cleanSubject».\n")
                append("Тема / задание: $cleanTopic\n")
                append("Каждая карточка должна проверять важное определение, формулу, дату, правило или типовой вопрос по теме. ")
                append("Верни строго JSON-массив: [{\"front\":\"...\",\"back\":\"...\"}].")
            }
            return systemPrompt to userPrompt
        }

        /**
         * Pure JVM-testable parser supporting:
         * - Stripping `<think>...</think>` blocks (closed and unclosed) and LLM stop tokens first.
         * - JSON arrays with `q`/`a`, `front`/`back`, `question`/`answer` (and Russian `вопрос`/`ответ`),
         *   raw or inside markdown code blocks or wrapped in `{"cards":[...]}`.
         * - Plain-text numbered or unnumbered `Вопрос: ... / Ответ: ...` and `Q: ... / A: ...` lines
         *   (both multi-line and single-line `Вопрос: ... / Ответ: ...` formats).
         */
        fun parseFlashcardsFromAiResponse(raw: String): List<FlashcardItem> {
            if (raw.isBlank()) return emptyList()
            val cleaned = stripReasoningAndTokens(raw)
            if (cleaned.isBlank()) return emptyList()

            val fromJson = parseFromJson(cleaned)
            if (fromJson.isNotEmpty()) {
                return deduplicateAndLimit(fromJson)
            }

            val fromPlainText = parseFromPlainText(cleaned)
            return deduplicateAndLimit(fromPlainText)
        }

        internal fun stripReasoningAndTokens(raw: String): String {
            val noClosed = THINK_BLOCK_REGEX.replace(raw, "")
            val noUnclosed = UNCLOSED_THINK_REGEX.replace(noClosed, "")
            return STOP_TOKEN_REGEX.replace(noUnclosed, "").trim()
        }

        private fun parseFromJson(cleaned: String): List<FlashcardItem> {
            val candidates = linkedSetOf<String>()

            // 1. Inside fenced code blocks first
            CODE_FENCE_REGEX.findAll(cleaned).forEach { match ->
                val inner = match.groupValues.getOrNull(1)?.trim().orEmpty()
                if (inner.isNotBlank()) candidates += inner
            }

            // 2. Full trimmed payload
            candidates += cleaned

            // 3. Slice between first '[' and last ']'
            val firstBracket = cleaned.indexOf('[')
            val lastBracket = cleaned.lastIndexOf(']')
            if (firstBracket >= 0 && lastBracket > firstBracket) {
                candidates += cleaned.substring(firstBracket, lastBracket + 1)
            }

            // 4. Slice between first '{' and last '}'
            val firstBrace = cleaned.indexOf('{')
            val lastBrace = cleaned.lastIndexOf('}')
            if (firstBrace >= 0 && lastBrace > firstBrace) {
                candidates += cleaned.substring(firstBrace, lastBrace + 1)
            }

            for (candidate in candidates) {
                val parsed = tryParseJsonCandidate(candidate)
                if (parsed.isNotEmpty()) return parsed
            }
            return emptyList()
        }

        private fun tryParseJsonCandidate(candidate: String): List<FlashcardItem> {
            val normalized = candidate.trim()
            if (normalized.isEmpty()) return emptyList()

            val attempts = listOf(
                normalized,
                TRAILING_COMMA_REGEX.replace(normalized, "$1"),
            ).distinct()

            for (attempt in attempts) {
                val element = runCatching { JsonParser.parseString(attempt) }.getOrNull() ?: continue
                val extracted = extractCardsFromJsonElement(element)
                if (extracted.isNotEmpty()) return extracted
            }
            return emptyList()
        }

        private fun extractCardsFromJsonElement(element: JsonElement): List<FlashcardItem> {
            if (element.isJsonArray) {
                return extractCardsFromJsonArray(element.asJsonArray)
            }
            if (element.isJsonObject) {
                val obj = element.asJsonObject
                for (containerKey in ARRAY_CONTAINER_KEYS) {
                    val nested = findMemberIgnoreCase(obj, containerKey)
                    if (nested != null && nested.isJsonArray) {
                        val list = extractCardsFromJsonArray(nested.asJsonArray)
                        if (list.isNotEmpty()) return list
                    }
                }
                // Single card object fallback
                extractSingleCardFromObject(obj)?.let { return listOf(it) }
            }
            return emptyList()
        }

        private fun extractCardsFromJsonArray(array: JsonArray): List<FlashcardItem> {
            val result = mutableListOf<FlashcardItem>()
            for (el in array) {
                if (el != null && el.isJsonObject) {
                    extractSingleCardFromObject(el.asJsonObject)?.let { result += it }
                }
            }
            return result
        }

        private fun extractSingleCardFromObject(obj: JsonObject): FlashcardItem? {
            val front = firstNonBlankString(obj, FRONT_KEYS) ?: return null
            val back = firstNonBlankString(obj, BACK_KEYS) ?: return null
            return FlashcardItem(
                id = UUID.randomUUID().toString(),
                front = cleanCardText(front),
                back = cleanCardText(back),
                known = false,
            )
        }

        private fun firstNonBlankString(obj: JsonObject, keys: List<String>): String? {
            for (key in keys) {
                val el = findMemberIgnoreCase(obj, key) ?: continue
                if (el.isJsonPrimitive) {
                    val value = runCatching { el.asString }.getOrNull()?.trim().orEmpty()
                    if (value.isNotBlank()) return value
                }
            }
            return null
        }

        private fun findMemberIgnoreCase(obj: JsonObject, targetKey: String): JsonElement? {
            if (obj.has(targetKey)) return obj.get(targetKey)
            for ((k, v) in obj.entrySet()) {
                if (k.equals(targetKey, ignoreCase = true)) return v
            }
            return null
        }

        private fun parseFromPlainText(cleaned: String): List<FlashcardItem> {
            val cards = mutableListOf<FlashcardItem>()
            var currentFront: String? = null
            var currentBack: StringBuilder? = null

            fun flushCurrent() {
                val f = currentFront?.let(::cleanCardText).orEmpty()
                val b = currentBack?.toString()?.let(::cleanCardText).orEmpty()
                if (f.isNotBlank() && b.isNotBlank()) {
                    cards += FlashcardItem(
                        id = UUID.randomUUID().toString(),
                        front = f,
                        back = b,
                        known = false,
                    )
                }
                currentFront = null
                currentBack = null
            }

            val lines = cleaned.replace("\r\n", "\n").split('\n')
            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty() || CARD_SEPARATOR_REGEX.matches(line)) {
                    if (currentFront != null && currentBack != null) {
                        flushCurrent()
                    }
                    continue
                }

                val qMatch = QUESTION_LINE_REGEX.matchEntire(line)
                if (qMatch != null) {
                    flushCurrent()
                    val qBody = qMatch.groupValues[1].trim()
                    val inlineSplit = INLINE_ANSWER_SPLIT_REGEX.find(qBody)
                    if (inlineSplit != null) {
                        val fPart = qBody.substring(0, inlineSplit.range.first).trim()
                        val bPart = qBody.substring(inlineSplit.range.last + 1).trim()
                        if (fPart.isNotBlank() && bPart.isNotBlank()) {
                            cards += FlashcardItem(
                                id = UUID.randomUUID().toString(),
                                front = cleanCardText(fPart),
                                back = cleanCardText(bPart),
                                known = false,
                            )
                        } else {
                            currentFront = fPart.ifBlank { null }
                            if (bPart.isNotBlank()) {
                                currentBack = StringBuilder(bPart)
                            }
                        }
                    } else {
                        currentFront = qBody
                    }
                    continue
                }

                val aMatch = ANSWER_LINE_REGEX.matchEntire(line)
                if (aMatch != null && currentFront != null) {
                    val aBody = aMatch.groupValues[1].trim()
                    if (currentBack == null) {
                        currentBack = StringBuilder(aBody)
                    } else if (aBody.isNotBlank()) {
                        currentBack?.append('\n')?.append(aBody)
                    }
                    continue
                }

                // Continuation of an active answer or question across lines
                if (currentFront != null) {
                    if (currentBack != null) {
                        currentBack?.append(' ')?.append(line)
                    } else {
                        currentFront = "$currentFront $line"
                    }
                }
            }

            flushCurrent()
            return cards
        }

        private fun cleanCardText(raw: String): String {
            return raw
                .trim()
                .removeSurrounding("**")
                .removeSurrounding("__")
                .trim()
                .replace(Regex("[ \\t]+"), " ")
                .replace(Regex("\\n{3,}"), "\n\n")
                .trim()
        }

        private fun deduplicateAndLimit(items: List<FlashcardItem>): List<FlashcardItem> {
            val seen = linkedSetOf<String>()
            val out = mutableListOf<FlashcardItem>()
            for (item in items) {
                val f = item.front.trim()
                val b = item.back.trim()
                if (f.isBlank() || b.isBlank()) continue
                val key = f.lowercase(Locale.ROOT)
                if (!seen.add(key)) continue
                out += item.copy(front = f, back = b)
                if (out.size >= MAX_PARSED_CARDS) break
            }
            return out
        }
    }
}

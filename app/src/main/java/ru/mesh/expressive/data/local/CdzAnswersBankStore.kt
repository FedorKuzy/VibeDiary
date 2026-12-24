package ru.mesh.expressive.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale

data class CdzBankEntry(
    val id: String,
    val testTitle: String,
    val subject: String,
    val questionText: String,
    val answerText: String,
    val scorePercent: Int? = null,
    val savedAtMs: Long = 0L,
)

data class CdzBankQaInput(
    val questionText: String,
    val answerText: String,
)

/**
 * Офлайн-индекс решённых заданий ЦДЗ (вопросы и сохранённые ответы) с мгновенным
 * полнотекстовым поиском, фильтрацией по предмету и дедупликацией.
 *
 * Хранит до [MAX_ENTRIES] записей в `filesDir/cdz_answers_bank_v1.json`.
 * Полностью null-safe по [Context] для чистых JVM-тестов.
 */
object CdzAnswersBankStore {

    const val FILE_NAME = "cdz_answers_bank_v1.json"
    const val MAX_ENTRIES = 600

    private val gson = Gson()
    private val lock = Any()

    @Volatile
    private var loaded: Boolean = false

    @Volatile
    private var loadedDirPath: String? = null

    private val _entries = MutableStateFlow<List<CdzBankEntry>>(emptyList())
    val entries: StateFlow<List<CdzBankEntry>> = _entries.asStateFlow()

    private data class EnvelopeDto(
        @SerializedName("entries") val entries: List<EntryDto?>? = null,
    )

    private data class EntryDto(
        @SerializedName("id") val id: String? = null,
        @SerializedName("testTitle") val testTitle: String? = null,
        @SerializedName("subject") val subject: String? = null,
        @SerializedName("questionText") val questionText: String? = null,
        @SerializedName("answerText") val answerText: String? = null,
        @SerializedName("scorePercent") val scorePercent: Int? = null,
        @SerializedName("savedAtMs") val savedAtMs: Long? = null,
    )

    fun ensureLoaded(context: Context?) {
        if (context == null) return
        val dirPath = runCatching { context.filesDir?.absolutePath }.getOrNull() ?: return
        synchronized(lock) {
            if (loaded && loadedDirPath == dirPath) return
            val file = File(dirPath, FILE_NAME)
            val parsed = runCatching {
                if (file.exists()) deserialize(file.readText(Charsets.UTF_8)) else emptyList()
            }.getOrDefault(emptyList())
            _entries.value = parsed
            loaded = true
            loadedDirPath = dirPath
        }
    }

    /**
     * Записывает вопросы и ответы завершённого ЦДЗ в банк с дедупликацией
     * по нормализованной паре `(subject, questionText)`.
     * Возвращает количество добавленных/обновлённых записей.
     */
    fun recordSolvedTest(
        context: Context?,
        testTitle: String,
        subject: String = inferSubjectFromTitle(testTitle),
        items: List<CdzBankQaInput>,
        scorePercent: Int? = null,
        savedAtMs: Long = System.currentTimeMillis(),
    ): Int {
        if (items.isEmpty()) return 0
        ensureLoaded(context)

        val cleanTitle = cleanText(testTitle).ifBlank { "ЦДЗ" }
        val cleanSubject = cleanText(subject).ifBlank { inferSubjectFromTitle(cleanTitle) }.ifBlank { "Общее" }
        val clampedScore = scorePercent?.coerceIn(0, 100)

        val incoming = items.mapIndexedNotNull { idx, item ->
            val q = cleanText(item.questionText)
            val a = cleanText(item.answerText)
            if (q.isBlank() || a.isBlank() || a == "— (нет ответа)") return@mapIndexedNotNull null
            val keyHash = dedupKey(cleanSubject, q).hashCode().toUInt().toString(16)
            CdzBankEntry(
                id = "${keyHash}_${savedAtMs}_$idx",
                testTitle = cleanTitle,
                subject = cleanSubject,
                questionText = q.take(1000),
                answerText = a.take(1000),
                scorePercent = clampedScore,
                savedAtMs = savedAtMs,
            )
        }
        if (incoming.isEmpty()) return 0

        synchronized(lock) {
            val merged = mergeAndDeduplicate(
                existing = _entries.value,
                incoming = incoming,
                maxEntries = MAX_ENTRIES,
            )
            _entries.value = merged
            persistLocked(context, merged)
        }
        return incoming.size
    }

    fun deleteEntry(context: Context?, id: String) {
        if (id.isBlank()) return
        ensureLoaded(context)
        synchronized(lock) {
            val updated = _entries.value.filterNot { it.id == id }
            _entries.value = updated
            persistLocked(context, updated)
        }
    }

    fun clearAll(context: Context?) {
        ensureLoaded(context)
        synchronized(lock) {
            _entries.value = emptyList()
            persistLocked(context, emptyList())
        }
    }

    fun resetForTests() {
        synchronized(lock) {
            _entries.value = emptyList()
            loaded = false
            loadedDirPath = null
        }
    }

    fun normalizeKeyPart(raw: String): String =
        raw.trim()
            .lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace(Regex("""\s+"""), " ")

    fun dedupKey(subject: String, questionText: String): String =
        "${normalizeKeyPart(subject)}||${normalizeKeyPart(questionText)}"

    fun mergeAndDeduplicate(
        existing: List<CdzBankEntry>,
        incoming: List<CdzBankEntry>,
        maxEntries: Int = MAX_ENTRIES,
    ): List<CdzBankEntry> {
        val byKey = LinkedHashMap<String, CdzBankEntry>()
        existing.forEach { entry ->
            val key = dedupKey(entry.subject, entry.questionText)
            if (key != "||") {
                byKey[key] = entry
            }
        }
        incoming.forEach { entry ->
            val key = dedupKey(entry.subject, entry.questionText)
            if (key == "||") return@forEach
            val prev = byKey[key]
            byKey[key] = if (prev == null) {
                entry
            } else {
                val resolvedScore = when {
                    entry.scorePercent != null && prev.scorePercent != null ->
                        maxOf(entry.scorePercent, prev.scorePercent)
                    entry.scorePercent != null -> entry.scorePercent
                    else -> prev.scorePercent
                }
                entry.copy(
                    id = prev.id.ifBlank { entry.id },
                    scorePercent = resolvedScore,
                    savedAtMs = maxOf(entry.savedAtMs, prev.savedAtMs),
                )
            }
        }
        return byKey.values
            .sortedByDescending { it.savedAtMs }
            .take(maxEntries.coerceAtLeast(1))
    }

    fun search(
        entries: List<CdzBankEntry>,
        query: String,
        subjectFilter: String? = null,
    ): List<CdzBankEntry> {
        val subjFilter = subjectFilter?.trim()?.takeIf { it.isNotBlank() }
        val filteredBySubject = if (subjFilter != null) {
            entries.filter { it.subject.equals(subjFilter, ignoreCase = true) }
        } else {
            entries
        }
        val tokens = normalizeKeyPart(query)
            .split(' ')
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return filteredBySubject

        return filteredBySubject.filter { entry ->
            val haystack = buildString {
                append(normalizeKeyPart(entry.questionText))
                append(' ')
                append(normalizeKeyPart(entry.answerText))
                append(' ')
                append(normalizeKeyPart(entry.testTitle))
                append(' ')
                append(normalizeKeyPart(entry.subject))
            }
            tokens.all { token -> haystack.contains(token) }
        }
    }

    fun availableSubjects(entries: List<CdzBankEntry>): List<String> =
        entries
            .map { it.subject.trim() }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase(Locale.ROOT) })
            .map { it.key }

    fun inferSubjectFromTitle(testTitle: String): String {
        val clean = cleanText(testTitle)
        if (clean.isBlank() || clean.equals("ЦДЗ", ignoreCase = true)) return "Общее"
        val separators = listOf(" — ", " – ", " - ", ": ")
        for (sep in separators) {
            val idx = clean.indexOf(sep)
            if (idx in 2..40) {
                val candidate = clean.substring(0, idx).trim()
                if (candidate.isNotBlank() && !candidate.equals("ЦДЗ", ignoreCase = true)) {
                    return candidate
                }
            }
        }
        return "Общее"
    }

    fun serialize(entries: List<CdzBankEntry>): String {
        val envelope = EnvelopeDto(
            entries = entries.map { e ->
                EntryDto(
                    id = e.id,
                    testTitle = e.testTitle,
                    subject = e.subject,
                    questionText = e.questionText,
                    answerText = e.answerText,
                    scorePercent = e.scorePercent,
                    savedAtMs = e.savedAtMs,
                )
            }
        )
        return gson.toJson(envelope)
    }

    fun deserialize(raw: String?): List<CdzBankEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val dto = gson.fromJson(raw, EnvelopeDto::class.java) ?: return emptyList()
            dto.entries.orEmpty().mapNotNull { item ->
                val q = item?.questionText?.trim().orEmpty()
                val a = item?.answerText?.trim().orEmpty()
                if (q.isBlank() || a.isBlank()) return@mapNotNull null
                val subject = item?.subject?.trim().orEmpty().ifBlank { "Общее" }
                val title = item?.testTitle?.trim().orEmpty().ifBlank { "ЦДЗ" }
                val id = item?.id?.trim().orEmpty().ifBlank {
                    "${dedupKey(subject, q).hashCode().toUInt().toString(16)}_${item?.savedAtMs ?: 0L}"
                }
                CdzBankEntry(
                    id = id,
                    testTitle = title,
                    subject = subject,
                    questionText = q,
                    answerText = a,
                    scorePercent = item?.scorePercent?.coerceIn(0, 100),
                    savedAtMs = item?.savedAtMs ?: 0L,
                )
            }.sortedByDescending { it.savedAtMs }.take(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }

    private fun cleanText(raw: String): String =
        raw.replace(Regex("""\s+"""), " ").trim()

    private fun persistLocked(context: Context?, entries: List<CdzBankEntry>) {
        if (context == null) return
        runCatching {
            val dir = context.filesDir ?: return
            val target = File(dir, FILE_NAME)
            val tmp = File(dir, "$FILE_NAME.tmp")
            tmp.writeText(serialize(entries), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}

package ru.mesh.expressive.util

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

enum class MarkJournalEventType {
    ADDED,
    REMOVED,
    VALUE_CHANGED,
    WEIGHT_CHANGED,
    POINT_CHANGED
}

data class MarkJournalEvent(
    val id: String,
    val timestampMs: Long,
    val subject: String,
    val type: MarkJournalEventType,
    val summary: String,
    val details: String
)

/**
 * Персистентный журнал изменений оценок («Охотник за тихими правками» / «Куда делись оценки»):
 * фиксирует добавленные (в т.ч. задним числом), удалённые учителем, исправленные оценки,
 * смену веса, смену даты и изменения точек, защищаясь от ложных срабатываний на ненормализованных
 * датах/весах и неполных синхронизациях.
 */
object MarksChangeLogStore {

    private const val PREFS_NAME = "marks_change_log_v1"
    private const val KEY_EVENTS = "events_json"
    private const val SEMANTIC_DEDUP_WINDOW_MS = 5L * 60L * 1000L
    const val RETROACTIVE_THRESHOLD_DAYS = 2L
    const val MAX_EVENTS = 200

    private val gson = Gson()
    private val listType = object : TypeToken<List<MarkJournalEvent>>() {}.type
    private val lock = Any()
    private val isoDatePrefixRegex = Regex("^(\\d{4})-(\\d{2})-(\\d{2})")
    private val ruDatePrefixRegex = Regex("^(\\d{2})\\.(\\d{2})\\.(\\d{4})")

    private val _events = MutableStateFlow<List<MarkJournalEvent>>(emptyList())
    val events: StateFlow<List<MarkJournalEvent>> = _events.asStateFlow()

    @Volatile
    private var loadedFromPrefs = false

    fun load(context: Context?): List<MarkJournalEvent> = synchronized(lock) {
        if (context == null) return _events.value
        val prefs = runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull() ?: return _events.value
        val raw = prefs.getString(KEY_EVENTS, null)
        val parsed = deserialize(raw)
        _events.value = parsed
        loadedFromPrefs = true
        parsed
    }

    fun recordDiff(
        context: Context?,
        oldSubjects: List<SubjectSummary>,
        newSubjects: List<SubjectSummary>,
        nowMs: Long = System.currentTimeMillis()
    ): List<MarkJournalEvent> = synchronized(lock) {
        if (context != null && !loadedFromPrefs) {
            load(context)
        }
        val diff = computeMarksJournalDiff(oldSubjects, newSubjects, nowMs)
        if (diff.isEmpty()) return emptyList()

        val existing = _events.value
        val seenIds = HashSet<String>(existing.size + diff.size)
        val recentSemanticTimestamps = HashMap<String, Long>(existing.size)
        for (ev in existing) {
            val semKey = semanticDedupKey(ev)
            val prevTs = recentSemanticTimestamps[semKey]
            if (prevTs == null || ev.timestampMs > prevTs) {
                recentSemanticTimestamps[semKey] = ev.timestampMs
            }
        }

        val acceptedDiff = ArrayList<MarkJournalEvent>(diff.size)
        val merged = ArrayList<MarkJournalEvent>(minOf(MAX_EVENTS, existing.size + diff.size))
        for (ev in diff) {
            val semKey = semanticDedupKey(ev)
            val prevTs = recentSemanticTimestamps[semKey]
            val isRecentDuplicate = prevTs != null && abs(ev.timestampMs - prevTs) <= SEMANTIC_DEDUP_WINDOW_MS
            if (!isRecentDuplicate && seenIds.add(ev.id)) {
                recentSemanticTimestamps[semKey] = ev.timestampMs
                acceptedDiff.add(ev)
                merged.add(ev)
            }
        }
        if (acceptedDiff.isEmpty()) return emptyList()

        for (ev in existing) {
            if (merged.size >= MAX_EVENTS) break
            if (seenIds.add(ev.id)) {
                merged.add(ev)
            }
        }
        val capped = if (merged.size > MAX_EVENTS) merged.subList(0, MAX_EVENTS) else merged
        _events.value = capped
        persistLocked(context, capped)
        acceptedDiff
    }

    fun clear(context: Context?) = synchronized(lock) {
        _events.value = emptyList()
        if (context != null) {
            runCatching {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(KEY_EVENTS)
                    .apply()
            }
        }
    }

    fun resetForTests() = synchronized(lock) {
        _events.value = emptyList()
        loadedFromPrefs = false
    }

    fun serialize(events: List<MarkJournalEvent>): String {
        return gson.toJson(events.take(MAX_EVENTS))
    }

    fun deserialize(raw: String?): List<MarkJournalEvent> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val parsed: List<MarkJournalEvent>? = gson.fromJson(raw, listType)
            parsed
                .orEmpty()
                .filter { ev ->
                    val id: String? = ev.id
                    val subj: String? = ev.subject
                    val type: MarkJournalEventType? = ev.type
                    val summary: String? = ev.summary
                    !id.isNullOrBlank() && !subj.isNullOrBlank() && type != null && summary != null
                }
                .map { ev ->
                    val details: String? = ev.details
                    if (details == null) ev.copy(details = "") else ev
                }
                .take(MAX_EVENTS)
        }.getOrDefault(emptyList())
    }

    private fun persistLocked(context: Context?, list: List<MarkJournalEvent>) {
        if (context == null) return
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_EVENTS, serialize(list))
                .apply()
        }
    }

    private fun semanticDedupKey(ev: MarkJournalEvent): String {
        val stableTagAndKey = ev.id.substringAfter('_', ev.id)
        return "${ev.subject.trim().lowercase(Locale.ROOT)}|${ev.type.name}|$stableTagAndKey|${ev.summary}"
    }

    internal fun mergeSubjectsByKey(subjects: List<SubjectSummary>): LinkedHashMap<String, SubjectSummary> {
        val merged = LinkedHashMap<String, SubjectSummary>(subjects.size)
        for (subj in subjects) {
            val key = subjectKey(subj)
            val existing = merged[key]
            if (existing == null) {
                merged[key] = subj
            } else {
                val combinedMarks = LinkedHashMap<String, MarkItem>(existing.marks.size + subj.marks.size)
                val name = existing.subject.ifBlank { subj.subject }
                combinedMarks.putAll(buildNormalizedMarksMap(name, existing.marks))
                combinedMarks.putAll(buildNormalizedMarksMap(name, subj.marks))
                merged[key] = existing.copy(
                    marks = combinedMarks.values.toList(),
                    periods = existing.periods.ifEmpty { subj.periods },
                    finalMark = subj.finalMark?.takeIf { it.isNotBlank() } ?: existing.finalMark
                )
            }
        }
        return merged
    }

    fun computeMarksJournalDiff(
        oldSubjects: List<SubjectSummary>,
        newSubjects: List<SubjectSummary>,
        nowMs: Long = System.currentTimeMillis(),
        todayIso: String = epochMsToIsoDate(nowMs)
    ): List<MarkJournalEvent> {
        if (oldSubjects.isEmpty() || newSubjects.isEmpty()) return emptyList()

        val oldByKey = mergeSubjectsByKey(oldSubjects)
        val newByKey = mergeSubjectsByKey(newSubjects)
        val allSubjectKeys = LinkedHashSet<String>().apply {
            addAll(newByKey.keys)
            addAll(oldByKey.keys)
        }

        // Если синхронизация вернула меньше половины предметов при большом журнале — это частичный ответ.
        val isPartialSubjectsSync = oldByKey.size >= 3 && newByKey.size * 2 < oldByKey.size

        val result = mutableListOf<MarkJournalEvent>()

        for (subjKey in allSubjectKeys) {
            val oldSubj = oldByKey[subjKey]
            val newSubj = newByKey[subjKey]
            val subjName = (newSubj?.subject ?: oldSubj?.subject).orEmpty().trim().ifBlank { "Предмет" }

            val oldMarksMap = oldSubj?.marks?.let { buildNormalizedMarksMap(subjName, it) }.orEmpty()
            val newMarksMap = newSubj?.marks?.let { buildNormalizedMarksMap(subjName, it) }.orEmpty()

            // 1. Удалённые оценки: ТОЛЬКО когда для предмета пришёл валидный непустой список оценок
            // и нет признаков усечённой / частичной синхронизации.
            val canDetectDeletions = canDetectSubjectDeletions(
                isPartialSubjectsSync = isPartialSubjectsSync,
                oldSubj = oldSubj,
                newSubj = newSubj,
                oldMarksMap = oldMarksMap,
                newMarksMap = newMarksMap
            )
            if (canDetectDeletions) {
                for ((key, oldMark) in oldMarksMap) {
                    if (key !in newMarksMap) {
                        val oldValStr = formatMarkValue(oldMark)
                        val oldWeightPart = formatWeightBadge(oldMark.weight)
                        result.add(
                            MarkJournalEvent(
                                id = "${nowMs}_${MarkJournalEventType.REMOVED.name}_${subjKey}_$key",
                                timestampMs = nowMs,
                                subject = subjName,
                                type = MarkJournalEventType.REMOVED,
                                summary = "Оценка удалена: $oldValStr$oldWeightPart",
                                details = buildMarkDetails(oldMark)
                            )
                        )
                    }
                }
            }

            if (newSubj == null) continue
            val isBulkNewSubject = oldSubj == null && newMarksMap.size > 3

            // 2. Добавленные и изменённые оценки
            for ((key, newMark) in newMarksMap) {
                val oldMark = oldMarksMap[key]
                val newValStr = formatMarkValue(newMark)
                val newWeightPart = formatWeightBadge(newMark.weight)

                if (oldMark == null) {
                    if (isBulkNewSubject) continue
                    val isPt = isPointMark(newMark)
                    val normDate = normalizeIsoDate(newMark.date)
                    val isRetroactive = isRetroactiveMark(normDate, todayIso)
                    val summary = when {
                        isPt && isRetroactive ->
                            "Поставлена точка ($newValStr) • Выставлена задним числом за ${formatShortRuDate(normDate)}"
                        isPt ->
                            "Поставлена точка ($newValStr)"
                        isRetroactive ->
                            "Выставлена задним числом за ${formatShortRuDate(normDate)}: $newValStr$newWeightPart"
                        else ->
                            "Добавлена оценка $newValStr$newWeightPart"
                    }
                    result.add(
                        MarkJournalEvent(
                            id = "${nowMs}_${MarkJournalEventType.ADDED.name}_${subjKey}_$key",
                            timestampMs = nowMs,
                            subject = subjName,
                            type = MarkJournalEventType.ADDED,
                            summary = summary,
                            details = buildMarkDetails(newMark)
                        )
                    )
                } else {
                    val oldValStr = formatMarkValue(oldMark)
                    val oldBase = baseMarkValue(oldMark)
                    val newBase = baseMarkValue(newMark)
                    val oldIsPt = isPointMark(oldMark)
                    val newIsPt = isPointMark(newMark)
                    val oldPointDate = normalizeIsoDate(oldMark.pointDate)
                    val newPointDate = normalizeIsoDate(newMark.pointDate)

                    val isPointTransitionToGrade = oldIsPt && !newIsPt && (oldBase != newBase || newMark.isPointCorrected)
                    val isPointRemovedSameVal = oldIsPt && !newIsPt && !isPointTransitionToGrade
                    val isPointAdded = !oldIsPt && newIsPt
                    val isPointDeadlineChanged = oldIsPt && newIsPt &&
                        oldPointDate.isNotBlank() && newPointDate.isNotBlank() &&
                        oldPointDate != newPointDate

                    // 2a. Изменение значения оценки (кроме прямой замены точки на оценку — её фиксирует POINT_CHANGED)
                    if (oldBase != newBase && !isPointTransitionToGrade && !isPointAdded) {
                        result.add(
                            MarkJournalEvent(
                                id = "${nowMs}_${MarkJournalEventType.VALUE_CHANGED.name}_${subjKey}_$key",
                                timestampMs = nowMs,
                                subject = subjName,
                                type = MarkJournalEventType.VALUE_CHANGED,
                                summary = "Оценка изменена: $oldValStr → $newValStr",
                                details = buildMarkDetails(newMark)
                            )
                        )
                    }

                    // 2b. Изменение веса оценки (по нормализованному весу до 0.1)
                    val oldNormWeight = normalizeWeight(oldMark.weight)
                    val newNormWeight = normalizeWeight(newMark.weight)
                    if (abs(oldNormWeight - newNormWeight) >= 0.05) {
                        result.add(
                            MarkJournalEvent(
                                id = "${nowMs}_${MarkJournalEventType.WEIGHT_CHANGED.name}_${subjKey}_$key",
                                timestampMs = nowMs,
                                subject = subjName,
                                type = MarkJournalEventType.WEIGHT_CHANGED,
                                summary = "Вес изменён: ×${formatWeight(oldNormWeight)} → ×${formatWeight(newNormWeight)}",
                                details = buildMarkDetails(newMark)
                            )
                        )
                    }

                    // 2c. Изменение даты оценки (по нормализованной дате без ISO-времени T00:00:00)
                    val oldNormDate = normalizeIsoDate(oldMark.date)
                    val newNormDate = normalizeIsoDate(newMark.date)
                    if (oldNormDate.isNotBlank() && newNormDate.isNotBlank() && oldNormDate != newNormDate) {
                        result.add(
                            MarkJournalEvent(
                                id = "${nowMs}_DATE_CHANGED_${subjKey}_$key",
                                timestampMs = nowMs,
                                subject = subjName,
                                type = MarkJournalEventType.VALUE_CHANGED,
                                summary = "Дата изменена: ${formatShortRuDate(oldNormDate)} → ${formatShortRuDate(newNormDate)}",
                                details = buildMarkDetails(newMark)
                            )
                        )
                    }

                    // 2d. Изменение статуса точки (без ложных срабатываний на флип isPointCorrected у обычных оценок!)
                    val ptSummary = when {
                        isPointAdded -> "Поставлена точка ($newValStr)"
                        isPointTransitionToGrade -> "Точка исправлена: $oldValStr → $newValStr"
                        isPointRemovedSameVal -> "Точка снята: $oldValStr → $newValStr"
                        isPointDeadlineChanged ->
                            "Срок точки изменён: ${formatShortRuDate(oldPointDate)} → ${formatShortRuDate(newPointDate)}"
                        else -> null
                    }
                    if (ptSummary != null) {
                        result.add(
                            MarkJournalEvent(
                                id = "${nowMs}_${MarkJournalEventType.POINT_CHANGED.name}_${subjKey}_$key",
                                timestampMs = nowMs,
                                subject = subjName,
                                type = MarkJournalEventType.POINT_CHANGED,
                                summary = ptSummary,
                                details = buildMarkDetails(newMark)
                            )
                        )
                    }
                }
            }
        }

        return result
    }

    internal fun canDetectSubjectDeletions(
        isPartialSubjectsSync: Boolean,
        oldSubj: SubjectSummary?,
        newSubj: SubjectSummary?,
        oldMarksMap: Map<String, MarkItem>,
        newMarksMap: Map<String, MarkItem>
    ): Boolean {
        if (isPartialSubjectsSync) return false
        if (oldSubj == null || newSubj == null) return false
        if (oldMarksMap.isEmpty() || newMarksMap.isEmpty()) return false
        // Защита от частичной синхронизации по короткому окну (например, когда вместо 10 оценок пришло 2)
        val missingCount = oldMarksMap.keys.count { it !in newMarksMap }
        if (oldMarksMap.size >= 6 && newMarksMap.size * 3 <= oldMarksMap.size && missingCount >= 5) {
            return false
        }
        return true
    }

    internal fun subjectKey(summary: SubjectSummary): String {
        val norm = summary.subject.trim().lowercase(Locale.ROOT)
        return if (norm.isNotBlank()) "name:$norm" else "id:${summary.subjectId}"
    }

    internal fun buildNormalizedMarksMap(subjName: String, marks: List<MarkItem>): LinkedHashMap<String, MarkItem> {
        val map = LinkedHashMap<String, MarkItem>(marks.size)
        val fallbackBuckets = LinkedHashMap<String, MutableList<MarkItem>>()
        for (mark in marks) {
            val trimmedId = mark.id.trim()
            if (trimmedId.isNotBlank()) {
                map["id:$trimmedId"] = mark
            } else {
                val baseKey = fallbackMarkBaseKey(subjName, mark)
                fallbackBuckets.getOrPut(baseKey) { mutableListOf() }.add(mark)
            }
        }
        for ((baseKey, bucket) in fallbackBuckets) {
            if (bucket.size == 1) {
                map[baseKey] = bucket.first()
            } else {
                val sorted = bucket.sortedWith(
                    compareBy<MarkItem>({ baseMarkValue(it) }, { normalizeWeight(it.weight) }, { isPointMark(it) })
                )
                sorted.forEachIndexed { idx, mark ->
                    map["$baseKey#$idx"] = mark
                }
            }
        }
        return map
    }

    internal fun markUniqueKey(subjName: String, mark: MarkItem): String {
        val trimmedId = mark.id.trim()
        return if (trimmedId.isNotBlank()) {
            "id:$trimmedId"
        } else {
            fallbackMarkBaseKey(subjName, mark)
        }
    }

    private fun fallbackMarkBaseKey(subjName: String, mark: MarkItem): String {
        val normSubj = subjName.trim().lowercase(Locale.ROOT)
        val normDate = normalizeIsoDate(mark.date)
        val normForm = mark.controlFormName.orEmpty().trim().lowercase(Locale.ROOT)
        val normTopic = mark.topic.trim().lowercase(Locale.ROOT)
        return "k:${normSubj}_${normDate}_${normForm}_$normTopic"
    }

    fun normalizeIsoDate(raw: String?): String {
        val trimmed = raw?.substringBefore("T")?.substringBefore(" ")?.trim().orEmpty()
        if (trimmed.isBlank()) return ""
        val isoMatch = isoDatePrefixRegex.find(trimmed)
        if (isoMatch != null) {
            val y = isoMatch.groupValues[1].toIntOrNull() ?: return ""
            val m = isoMatch.groupValues[2].toIntOrNull() ?: return ""
            val d = isoMatch.groupValues[3].toIntOrNull() ?: return ""
            val valid = runCatching { LocalDate.of(y, m, d) }.getOrNull() ?: return ""
            return valid.toString()
        }
        val ruMatch = ruDatePrefixRegex.find(trimmed)
        if (ruMatch != null) {
            val d = ruMatch.groupValues[1].toIntOrNull() ?: return ""
            val m = ruMatch.groupValues[2].toIntOrNull() ?: return ""
            val y = ruMatch.groupValues[3].toIntOrNull() ?: return ""
            val valid = runCatching { LocalDate.of(y, m, d) }.getOrNull() ?: return ""
            return valid.toString()
        }
        return ""
    }

    fun formatShortRuDate(isoDate: String?): String {
        val norm = normalizeIsoDate(isoDate)
        if (norm.length >= 10 && norm[4] == '-' && norm[7] == '-') {
            val day = norm.substring(8, 10)
            val month = norm.substring(5, 7)
            return "$day.$month"
        }
        return norm.ifBlank { "—" }
    }

    fun normalizeWeight(weight: Double): Double {
        if (!weight.isFinite() || weight <= 0.0) return 1.0
        return round(weight * 10.0) / 10.0
    }

    fun formatWeight(weight: Double): String {
        val norm = normalizeWeight(weight)
        val roundedInt = norm.toInt()
        return if (abs(norm - roundedInt) < 0.001) {
            roundedInt.toString()
        } else {
            String.format(Locale.US, "%.1f", norm)
        }
    }

    internal fun formatWeightBadge(weight: Double): String {
        val norm = normalizeWeight(weight)
        return if (abs(norm - 1.0) >= 0.05) " (×${formatWeight(norm)})" else ""
    }

    fun isPointMark(mark: MarkItem): Boolean {
        val trimmed = mark.rawValue.trim()
        return mark.isPoint || !mark.pointDate.isNullOrBlank() || trimmed.endsWith(".") || trimmed == "."
    }

    fun formatMarkValue(mark: MarkItem): String {
        val raw = mark.rawValue.trim()
        if (raw == ".") return "•"
        if (raw.isNotBlank()) return raw
        if (mark.isPoint) return "•"
        return if (mark.value in 1..5) mark.value.toString() else "?"
    }

    fun baseMarkValue(mark: MarkItem): String {
        val trimmed = mark.rawValue.trim()
        if (trimmed == ".") return ""
        val rawClean = trimmed.removeSuffix(".").removeSuffix("*").trim()
        if (rawClean.isNotBlank()) return rawClean
        if (mark.isPoint && trimmed.isBlank() && mark.value !in 2..5) return ""
        return if (mark.value in 1..5) mark.value.toString() else ""
    }

    fun isRetroactiveMark(
        markDateIso: String?,
        todayIso: String,
        thresholdDays: Long = RETROACTIVE_THRESHOLD_DAYS
    ): Boolean {
        val normMarkDate = normalizeIsoDate(markDateIso)
        val normToday = normalizeIsoDate(todayIso)
        if (normMarkDate.length < 10 || normToday.length < 10) return false
        return try {
            val markDate = LocalDate.parse(normMarkDate.take(10))
            val today = LocalDate.parse(normToday.take(10))
            ChronoUnit.DAYS.between(markDate, today) > thresholdDays
        } catch (_: Exception) {
            false
        }
    }

    internal fun epochMsToIsoDate(nowMs: Long): String {
        return try {
            Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        } catch (_: Exception) {
            LocalDate.now().toString()
        }
    }

    private fun buildMarkDetails(mark: MarkItem): String {
        val parts = mutableListOf<String>()
        val dateStr = normalizeIsoDate(mark.date)
        if (dateStr.isNotBlank()) parts.add(dateStr)
        mark.controlFormName?.trim()?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        val topicClean = mark.topic.trim()
        if (topicClean.isNotBlank() && parts.none { it.equals(topicClean, ignoreCase = true) }) {
            parts.add(topicClean)
        }
        val normW = normalizeWeight(mark.weight)
        if (normW > 1.001) parts.add("вес ×${formatWeight(normW)}")
        val normPointDate = normalizeIsoDate(mark.pointDate)
        if (normPointDate.isNotBlank()) {
            parts.add("до $normPointDate")
        }
        return parts.joinToString(" • ")
    }
}

fun computeMarksJournalDiff(
    oldSubjects: List<SubjectSummary>,
    newSubjects: List<SubjectSummary>,
    nowMs: Long = System.currentTimeMillis()
): List<MarkJournalEvent> = MarksChangeLogStore.computeMarksJournalDiff(
    oldSubjects = oldSubjects,
    newSubjects = newSubjects,
    nowMs = nowMs
)

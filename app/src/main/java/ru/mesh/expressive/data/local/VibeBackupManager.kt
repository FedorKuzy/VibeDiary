package ru.mesh.expressive.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshot
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshotEntry
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import ru.mesh.expressive.feature.schoolmap.SchoolMapStore
import ru.mesh.expressive.feature.schoolmap.parseSchoolMapJson
import ru.mesh.expressive.feature.schoolmap.serializeSchoolMapJson
import ru.mesh.expressive.util.StudyNotesStore
import ru.mesh.expressive.util.SubjectTeacherNotesStore
import ru.mesh.expressive.util.ThemePresetShareCodec
import java.io.File
import java.util.Locale

data class VibeLessonNoteItem(
    @SerializedName("text")
    val text: String = "",
    @SerializedName("photoUri")
    val photoUri: String = ""
)

/**
 * Безопасный контейнер полного бэкапа `.vibe` (v5.3.0).
 * Строго НЕ содержит токенов авторизации, cookie, паролей и приватных учётных данных.
 */
data class VibeSafeBackupPayload(
    @SerializedName("format")
    val format: String = FORMAT_FULL_BACKUP,
    @SerializedName("schemaVersion")
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    @SerializedName("exportedAtMs")
    val exportedAtMs: Long = System.currentTimeMillis(),
    @SerializedName("ratingHistoryJson")
    val ratingHistoryJson: String? = null,
    @SerializedName("manualAnchorsJson")
    val manualAnchorsJson: String? = null,
    @SerializedName("subjectCustomization")
    val subjectCustomization: SubjectCustomizationState? = null,
    @SerializedName("lessonNotes")
    val lessonNotes: Map<String, VibeLessonNoteItem> = emptyMap(),
    @SerializedName("studyNotes")
    val studyNotes: Map<String, String> = emptyMap(),
    @SerializedName("subjectTeacherNotes")
    val subjectTeacherNotes: Map<String, String> = emptyMap(),
    @SerializedName("schoolMapJson")
    val schoolMapJson: String? = null,
    @SerializedName("themePresetCode")
    val themePresetCode: String? = null,
    @SerializedName("advancedSettings")
    val advancedSettings: VibeAdvancedSettings? = null
) {
    companion object {
        const val FORMAT_FULL_BACKUP = "VIBE_SAFE_BACKUP"
        const val CURRENT_SCHEMA_VERSION = 2
    }
}

/**
 * Анонимизированный контейнер ТОЛЬКО снимков рейтинга для обмена с одноклассником.
 * Не содержит заметок, настроек, карты школы, тем и флага `isCurrentUser`.
 */
data class VibeRatingArchiveSharePayload(
    @SerializedName("format")
    val format: String = FORMAT_RATING_SHARE,
    @SerializedName("schemaVersion")
    val schemaVersion: Int = 1,
    @SerializedName("exportedAtMs")
    val exportedAtMs: Long = System.currentTimeMillis(),
    @SerializedName("ratingHistoryJson")
    val ratingHistoryJson: String = ""
) {
    companion object {
        const val FORMAT_RATING_SHARE = "VIBE_RATING_ARCHIVE_SHARE"
    }
}

data class RatingArchiveMergeResult(
    val mergedJson: String,
    val addedUniqueDatesCount: Int,
    val addedSnapshotsCount: Int,
    val upgradedSnapshotsCount: Int,
    val totalSnapshotsBefore: Int,
    val totalSnapshotsAfter: Int,
    val totalUniqueDatesBefore: Int,
    val totalUniqueDatesAfter: Int
)

data class VibeSafeRestoreSummary(
    val ratingMerge: RatingArchiveMergeResult?,
    val restoredManualAnchorsCount: Int,
    val restoredCustomSubjectsCount: Int,
    val restoredLessonNotesCount: Int,
    val restoredStudyNotesCount: Int,
    val restoredSchoolMap: Boolean,
    val restoredThemePreset: Boolean
)

data class LocalArchiveStats(
    val uniqueDatesCount: Int,
    val totalSnapshotsCount: Int,
    val manualAnchorsCount: Int
)

/**
 * «Сейф-бэкап `.vibe` + Слияние архивов рейтинга» (VibeДневник v5.3.0).
 *
 * Гарантия безопасности:
 * - НИКОГДА не читает и не экспортирует токены авторизации, cookies, пароли или ключи входа.
 * - Поддерживает бесконфликтное слияние архивов рейтинга по ключу `(period, subjectKey, dateIso)`
 *   с приоритетом более полных непустых списков записей.
 */
object VibeBackupManager {

    private const val KEY_MANUAL_ANCHORS_JSON = "manual_anchors_v1"

    private val prettyGson: Gson = GsonBuilder().setPrettyPrinting().create()
    private val compactGson: Gson = Gson()

    private val FORBIDDEN_SECRET_TOKENS: List<String> = listOf(
        "\"auth_token\"",
        "\"authToken\"",
        "\"access_token\"",
        "\"accessToken\"",
        "\"refresh_token\"",
        "\"refreshToken\"",
        "\"mos_token\"",
        "\"mosToken\"",
        "\"cookie\"",
        "\"cookies\"",
        "\"set-cookie\"",
        "\"password\"",
        "\"secret\"",
        "\"session_cookie\"",
        "\"aupd_token\""
    )

    /**
     * Pure JVM-testable проверка отсутствия чувствительных ключей авторизации/куки в JSON.
     */
    fun containsSensitiveCredentials(json: String): Boolean {
        val low = json.lowercase(Locale.ROOT)
        return FORBIDDEN_SECRET_TOKENS.any { token -> low.contains(token.lowercase(Locale.ROOT)) }
    }

    /**
     * Pure JVM-testable сериализация полного `.vibe`-бэкапа.
     */
    fun serializeFullBackup(payload: VibeSafeBackupPayload): String =
        prettyGson.toJson(payload)

    /**
     * Pure JVM-testable парсинг и валидация полного `.vibe`-бэкапа.
     */
    fun parseFullBackup(rawJson: String): Result<VibeSafeBackupPayload> {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("Файл бэкапа пуст"))
        }
        return runCatching {
            val elem = JsonParser.parseString(trimmed)
            if (!elem.isJsonObject) {
                throw IllegalArgumentException("Некорректный JSON-формат файла .vibe")
            }
            val parsed = compactGson.fromJson(elem, VibeSafeBackupPayload::class.java)
                ?: throw IllegalArgumentException("Не удалось разобрать файл .vibe")
            val hasAnyData = !parsed.ratingHistoryJson.isNullOrBlank() ||
                !parsed.manualAnchorsJson.isNullOrBlank() ||
                parsed.subjectCustomization != null ||
                !parsed.lessonNotes.isNullOrEmpty() ||
                !parsed.studyNotes.isNullOrEmpty() ||
                !parsed.subjectTeacherNotes.isNullOrEmpty() ||
                !parsed.schoolMapJson.isNullOrBlank() ||
                !parsed.themePresetCode.isNullOrBlank() ||
                parsed.advancedSettings != null
            if (!hasAnyData) {
                throw IllegalArgumentException("В файле .vibe нет данных VibeДневник")
            }
            parsed
        }
    }

    /**
     * Pure JVM-testable бесконфликтное слияние архивов рейтинга.
     *
     * Снимки объединяются по ключу `(period, subjectKey, dateIso)`:
     * - Уникальные дни из входящего архива добавляются без перезаписи локальных.
     * - При совпадении ключа выбирается непустой / более полный набор записей,
     *   а при равном размере записи дополнительно объединяются по ключу ученика
     *   с сохранением более полных имён и положительных баллов.
     */
    fun mergeRatingHistoryJson(
        localJson: String?,
        incomingJson: String?
    ): RatingArchiveMergeResult {
        val localSnaps = ClassmateRatingDeltaStore.deserializeSnapshots(localJson)
        val incomingSnaps = ClassmateRatingDeltaStore.deserializeSnapshots(incomingJson)

        val localDates = localSnaps.mapNotNull { it.dateIso.takeIf(String::isNotBlank) }.toSet()

        val mergedMap = LinkedHashMap<Triple<RatingDeltaPeriod, String, String>, ClassmateRatingSnapshot>(
            (localSnaps.size + incomingSnaps.size).coerceAtLeast(16)
        )

        for (snap in localSnaps) {
            val key = snapshotMergeKey(snap)
            val existing = mergedMap[key]
            mergedMap[key] = if (existing == null) snap else pickRicherSnapshot(existing, snap).first
        }

        var addedSnapshots = 0
        var upgradedSnapshots = 0

        for (snap in incomingSnaps) {
            if (snap.dateIso.isBlank() || snap.entries.isEmpty()) continue
            val key = snapshotMergeKey(snap)
            val existing = mergedMap[key]
            if (existing == null) {
                mergedMap[key] = snap
                addedSnapshots++
            } else {
                val (winner, wasUpgraded) = pickRicherSnapshot(existing, snap)
                mergedMap[key] = winner
                if (wasUpgraded) upgradedSnapshots++
            }
        }

        val sortedResult = mergedMap.values.sortedWith(
            compareBy<ClassmateRatingSnapshot> { it.dateIso }
                .thenBy { it.period.ordinal }
                .thenBy { it.subjectKey }
        )

        val finalDates = sortedResult.mapNotNull { it.dateIso.takeIf(String::isNotBlank) }.toSet()
        val addedUniqueDates = (finalDates - localDates).size
        val serialized = if (sortedResult.isEmpty()) {
            ""
        } else {
            ClassmateRatingDeltaStore.serializeSnapshots(sortedResult)
        }

        return RatingArchiveMergeResult(
            mergedJson = serialized,
            addedUniqueDatesCount = addedUniqueDates,
            addedSnapshotsCount = addedSnapshots,
            upgradedSnapshotsCount = upgradedSnapshots,
            totalSnapshotsBefore = localSnaps.size,
            totalSnapshotsAfter = sortedResult.size,
            totalUniqueDatesBefore = localDates.size,
            totalUniqueDatesAfter = finalDates.size
        )
    }

    /**
     * Pure JVM-testable анонимизация архива рейтингов перед отправкой однокласснику:
     * сбрасывает флаг `isCurrentUser = false`, чтобы принимающий не получил чужую отметку «Вы».
     */
    fun anonymizeRatingHistoryJson(rawJson: String?): String {
        val snaps = ClassmateRatingDeltaStore.deserializeSnapshots(rawJson)
        if (snaps.isEmpty()) return ""
        val sanitized = snaps.map { snap ->
            snap.copy(
                entries = snap.entries.map { entry ->
                    if (entry.isCurrentUser) entry.copy(isCurrentUser = false) else entry
                }
            )
        }
        return ClassmateRatingDeltaStore.serializeSnapshots(sanitized)
    }

    /**
     * Pure JVM-testable упаковка анонимизированного архива рейтингов для обмена с одноклассником.
     */
    fun serializeRatingArchiveShare(
        ratingHistoryJson: String?,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val cleanHistory = anonymizeRatingHistoryJson(ratingHistoryJson)
        val wrapper = VibeRatingArchiveSharePayload(
            format = VibeRatingArchiveSharePayload.FORMAT_RATING_SHARE,
            schemaVersion = 1,
            exportedAtMs = exportedAtMs,
            ratingHistoryJson = cleanHistory
        )
        return prettyGson.toJson(wrapper)
    }

    /**
     * Pure JVM-testable извлечение JSON архива рейтингов из любого поддерживаемого файла:
     * - `VIBE_RATING_ARCHIVE_SHARE` (обмен с одноклассником)
     * - `VIBE_SAFE_BACKUP` (полный бэкап `.vibe`)
     * - сырой `classmate_rating_history_v1.json` (compact v2 или legacy v1)
     */
    fun extractRatingHistoryJson(rawJson: String): Result<String> {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("Файл архива пуст"))
        }
        return runCatching {
            val elem = JsonParser.parseString(trimmed)
            if (!elem.isJsonObject) {
                throw IllegalArgumentException("Некорректный JSON архива рейтингов")
            }
            val obj = elem.asJsonObject
            val extracted = when {
                obj.has("ratingHistoryJson") && !obj.get("ratingHistoryJson").isJsonNull ->
                    obj.get("ratingHistoryJson").asString
                obj.has("v") && obj.has("s") -> trimmed
                obj.has("snapshots") -> trimmed
                else -> throw IllegalArgumentException("В файле не найдены снимки рейтинга")
            }
            val snaps = ClassmateRatingDeltaStore.deserializeSnapshots(extracted)
            if (snaps.isEmpty()) {
                throw IllegalArgumentException("Архив рейтингов пуст или повреждён")
            }
            extracted
        }
    }

    /**
     * Считывает статистику локального архива рейтингов и якорей на устройстве.
     */
    fun readLocalArchiveStats(context: Context): LocalArchiveStats {
        val appCtx = context.applicationContext
        val rawHistory = readLocalRatingHistoryRaw(appCtx)
        val snaps = ClassmateRatingDeltaStore.deserializeSnapshots(rawHistory)
        val uniqueDates = snaps.mapNotNull { it.dateIso.takeIf(String::isNotBlank) }.toSet().size
        val anchorsCount = ClassmateRatingDeltaStore.getManualAnchors(appCtx).size
        return LocalArchiveStats(
            uniqueDatesCount = uniqueDates,
            totalSnapshotsCount = snaps.size,
            manualAnchorsCount = anchorsCount
        )
    }

    /**
     * Экспортирует полный безопасный `.vibe`-бэкап ВСЕХ локальных данных VibeДневник.
     * Не включает токены авторизации, cookies и пароли.
     */
    fun exportFullBackupJson(
        context: Context,
        sessionManager: SessionManager = SessionManager(context)
    ): String {
        val appCtx = context.applicationContext
        val ratingHistoryRaw = readLocalRatingHistoryRaw(appCtx)
        val manualAnchorsRaw = readLocalManualAnchorsRaw(appCtx)
        val subjectCustomization = SubjectCustomizationStore.load(appCtx)
        val lessonNotes = sessionManager.getAllLessonNotes().mapValues { (_, pair) ->
            VibeLessonNoteItem(text = pair.first, photoUri = pair.second)
        }
        val studyNotes = StudyNotesStore.load(appCtx)
        val subjectTeacherNotes = SubjectTeacherNotesStore.getAllNotes(appCtx)
        val schoolMapJson = SchoolMapStore.load(appCtx)?.let { serializeSchoolMapJson(it) }
        val advSettings = VibeAdvancedSettingsStore.load(appCtx)
        val themePresetCode = ThemePresetShareCodec.encodeThemeCode(advSettings)

        val payload = VibeSafeBackupPayload(
            format = VibeSafeBackupPayload.FORMAT_FULL_BACKUP,
            schemaVersion = VibeSafeBackupPayload.CURRENT_SCHEMA_VERSION,
            exportedAtMs = System.currentTimeMillis(),
            ratingHistoryJson = ratingHistoryRaw?.takeIf { it.isNotBlank() },
            manualAnchorsJson = manualAnchorsRaw?.takeIf { it.isNotBlank() },
            subjectCustomization = subjectCustomization,
            lessonNotes = lessonNotes,
            studyNotes = studyNotes,
            subjectTeacherNotes = subjectTeacherNotes,
            schoolMapJson = schoolMapJson,
            themePresetCode = themePresetCode,
            advancedSettings = advSettings
        )
        return serializeFullBackup(payload)
    }

    /**
     * Восстанавливает полный `.vibe`-бэкап на устройство:
     * - Архив рейтингов объединяется БЕЗ ПОТЕРИ локальных дней (conflict-free merge).
     * - Якоря, кастомизация предметов, заметки, карта школы и тема аккуратно применяются.
     */
    fun importFullBackupJson(
        context: Context,
        rawJson: String,
        sessionManager: SessionManager = SessionManager(context)
    ): Result<VibeSafeRestoreSummary> {
        val appCtx = context.applicationContext
        val parsed = parseFullBackup(rawJson).getOrElse { return Result.failure(it) }

        return runCatching {
            // 1. Бесконфликтное слияние архива рейтингов
            var mergeResult: RatingArchiveMergeResult? = null
            if (!parsed.ratingHistoryJson.isNullOrBlank()) {
                val localRaw = readLocalRatingHistoryRaw(appCtx)
                val merged = mergeRatingHistoryJson(localRaw, parsed.ratingHistoryJson)
                if (merged.mergedJson.isNotBlank()) {
                    writeLocalRatingHistoryRaw(appCtx, merged.mergedJson)
                }
                mergeResult = merged
            }

            // 2. Ручные якоря рейтинга (объединение без затирания существующих)
            var restoredAnchors = 0
            if (!parsed.manualAnchorsJson.isNullOrBlank()) {
                val incomingAnchors = ClassmateRatingDeltaStore.deserializeManualAnchors(parsed.manualAnchorsJson)
                incomingAnchors.forEach { anchor ->
                    ClassmateRatingDeltaStore.saveManualAnchor(appCtx, anchor)
                    restoredAnchors++
                }
            }

            // 3. Кастомизация предметов
            var restoredCustomSubjects = 0
            parsed.subjectCustomization?.let { incoming ->
                val clean = incoming.normalized()
                val current = SubjectCustomizationStore.load(appCtx)
                val mergedCustom = SubjectCustomizationState(
                    customNames = current.customNames + clean.customNames,
                    customEmojis = current.customEmojis + clean.customEmojis,
                    customIconIds = current.customIconIds + clean.customIconIds,
                    hiddenSubjects = current.hiddenSubjects + clean.hiddenSubjects
                )
                SubjectCustomizationStore.save(appCtx, mergedCustom)
                restoredCustomSubjects = clean.customNames.size + clean.customEmojis.size +
                    clean.customIconIds.size + clean.hiddenSubjects.size
            }

            // 4. Заметки к урокам, предметам и шпаргалки
            var restoredLessonNotes = 0
            parsed.lessonNotes.orEmpty().forEach { (key, note) ->
                if (key.isNotBlank() && (note.text.isNotBlank() || note.photoUri.isNotBlank())) {
                    sessionManager.saveLessonNote(key, note.text, note.photoUri)
                    restoredLessonNotes++
                }
            }

            val studyNotesMap = parsed.studyNotes.orEmpty()
            if (studyNotesMap.isNotEmpty()) {
                StudyNotesStore.importAllNotes(appCtx, studyNotesMap, replace = false)
            }
            val teacherNotesMap = parsed.subjectTeacherNotes.orEmpty()
            if (teacherNotesMap.isNotEmpty()) {
                SubjectTeacherNotesStore.importAllNotes(appCtx, teacherNotesMap)
            }

            // 5. Карта школы
            var restoredSchoolMap = false
            if (!parsed.schoolMapJson.isNullOrBlank()) {
                parseSchoolMapJson(parsed.schoolMapJson).getOrNull()?.let { cfg ->
                    SchoolMapStore.save(appCtx, cfg)
                    restoredSchoolMap = true
                }
            }

            // 6. Тема и расширенные настройки
            var restoredTheme = false
            val baseAdv = parsed.advancedSettings?.normalized() ?: VibeAdvancedSettingsStore.load(appCtx)
            val finalAdv = if (!parsed.themePresetCode.isNullOrBlank()) {
                val decoded = ThemePresetShareCodec.decodeThemeCode(parsed.themePresetCode, baseAdv).getOrNull()
                if (decoded != null) {
                    restoredTheme = true
                    decoded
                } else {
                    baseAdv
                }
            } else {
                baseAdv
            }
            if (parsed.advancedSettings != null || restoredTheme) {
                VibeAdvancedSettingsStore.save(appCtx, finalAdv)
            }

            // Перезагрузить кэш ClassmateRatingDeltaStore с диска после слияния
            if (mergeResult != null) {
                ClassmateRatingDeltaStore.resetForTests()
            }

            VibeSafeRestoreSummary(
                ratingMerge = mergeResult,
                restoredManualAnchorsCount = restoredAnchors,
                restoredCustomSubjectsCount = restoredCustomSubjects,
                restoredLessonNotesCount = restoredLessonNotes,
                restoredStudyNotesCount = studyNotesMap.size + teacherNotesMap.size,
                restoredSchoolMap = restoredSchoolMap,
                restoredThemePreset = restoredTheme
            )
        }
    }

    /**
     * Экспортирует ТОЛЬКО анонимизированный архив снимков рейтинга для обмена с одноклассником.
     */
    fun exportRatingArchiveOnlyJson(context: Context): String {
        val raw = readLocalRatingHistoryRaw(context.applicationContext)
        return serializeRatingArchiveShare(raw)
    }

    /**
     * Импортирует архив рейтингов от одноклассника и объединяет с локальным без потери дней.
     */
    fun importAndMergeRatingArchiveJson(
        context: Context,
        rawJson: String
    ): Result<RatingArchiveMergeResult> {
        val appCtx = context.applicationContext
        val incomingHistory = extractRatingHistoryJson(rawJson).getOrElse {
            return Result.failure(it)
        }
        return runCatching {
            val localRaw = readLocalRatingHistoryRaw(appCtx)
            val sanitizedIncoming = anonymizeRatingHistoryJson(incomingHistory)
            val result = mergeRatingHistoryJson(localRaw, sanitizedIncoming)
            if (result.mergedJson.isNotBlank()) {
                writeLocalRatingHistoryRaw(appCtx, result.mergedJson)
                ClassmateRatingDeltaStore.resetForTests()
            }
            result
        }
    }

    private fun snapshotMergeKey(snap: ClassmateRatingSnapshot): Triple<RatingDeltaPeriod, String, String> =
        Triple(snap.period, snap.subjectKey.trim(), snap.dateIso.trim())

    /**
     * Выбирает более богатый снимок для одного `(period, subjectKey, dateIso)` без потери записей.
     * Возвращает пару `(результирующийСнимок, былЛиУлучшенЛокальный)`.
     */
    private fun pickRicherSnapshot(
        local: ClassmateRatingSnapshot,
        incoming: ClassmateRatingSnapshot
    ): Pair<ClassmateRatingSnapshot, Boolean> {
        if (local.entries.isEmpty() && incoming.entries.isNotEmpty()) {
            return incoming to true
        }
        if (incoming.entries.isEmpty()) {
            return local to false
        }
        if (incoming.entries.size > local.entries.size) {
            val combined = mergeEntriesPreservingBest(primary = incoming.entries, secondary = local.entries)
            return incoming.copy(
                entries = combined,
                recordedAtMs = maxOf(local.recordedAtMs, incoming.recordedAtMs)
            ) to true
        }
        if (local.entries.size > incoming.entries.size) {
            val combined = mergeEntriesPreservingBest(primary = local.entries, secondary = incoming.entries)
            val upgraded = combined.size > local.entries.size
            return local.copy(
                entries = combined,
                recordedAtMs = maxOf(local.recordedAtMs, incoming.recordedAtMs)
            ) to upgraded
        }
        // Равный размер: объединяем недостающие записи и сохраняем флаг isCurrentUser из локального снимка
        val combined = mergeEntriesPreservingBest(primary = local.entries, secondary = incoming.entries)
        val upgraded = combined.size > local.entries.size ||
            (incoming.recordedAtMs > local.recordedAtMs && combined != local.entries)
        return local.copy(
            entries = combined,
            recordedAtMs = maxOf(local.recordedAtMs, incoming.recordedAtMs)
        ) to upgraded
    }

    private fun mergeEntriesPreservingBest(
        primary: List<ClassmateRatingSnapshotEntry>,
        secondary: List<ClassmateRatingSnapshotEntry>
    ): List<ClassmateRatingSnapshotEntry> {
        val byKey = LinkedHashMap<String, ClassmateRatingSnapshotEntry>(primary.size + secondary.size)
        for (entry in primary) {
            byKey[ClassmateRatingDeltaStore.studentKey(entry)] = entry
        }
        for (entry in secondary) {
            val k = ClassmateRatingDeltaStore.studentKey(entry)
            val existing = byKey[k]
            if (existing == null) {
                byKey[k] = entry
            } else {
                val mergedName = if (existing.displayName.isBlank() && entry.displayName.isNotBlank()) {
                    entry.displayName
                } else {
                    existing.displayName
                }
                val mergedPersonId = existing.personId.ifBlank { entry.personId }
                val mergedProfileId = if (existing.profileId > 0L) existing.profileId else entry.profileId
                val mergedAvg = if (existing.averageMark > 0.0) existing.averageMark else entry.averageMark
                val mergedRank = if (existing.rankPlace > 0) existing.rankPlace else entry.rankPlace
                byKey[k] = existing.copy(
                    personId = mergedPersonId,
                    displayName = mergedName,
                    averageMark = mergedAvg,
                    rankPlace = mergedRank,
                    isCurrentUser = existing.isCurrentUser || entry.isCurrentUser,
                    profileId = mergedProfileId
                )
            }
        }
        return byKey.values.sortedWith(
            compareBy<ClassmateRatingSnapshotEntry> { if (it.rankPlace > 0) it.rankPlace else Int.MAX_VALUE }
                .thenByDescending { it.averageMark }
        )
    }

    private fun readLocalRatingHistoryRaw(appCtx: Context): String? {
        val file = File(appCtx.filesDir, ClassmateRatingDeltaStore.HISTORY_FILE_NAME)
        if (file.exists() && file.length() > 0L) {
            return runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
        }
        // Fallback на in-memory / legacy через ClassmateRatingDeltaStore
        val snapshots = ClassmateRatingDeltaStore.listAllSnapshots(appCtx)
        return if (snapshots.isEmpty()) null else ClassmateRatingDeltaStore.serializeSnapshots(snapshots)
    }

    private fun writeLocalRatingHistoryRaw(appCtx: Context, payload: String) {
        val dir = appCtx.filesDir
        if (!dir.exists()) dir.mkdirs()
        val target = File(dir, ClassmateRatingDeltaStore.HISTORY_FILE_NAME)
        val tmp = File(dir, "${ClassmateRatingDeltaStore.HISTORY_FILE_NAME}.tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(payload, Charsets.UTF_8)
            runCatching { tmp.delete() }
        }
    }

    private fun readLocalManualAnchorsRaw(appCtx: Context): String? {
        val prefs = appCtx.getSharedPreferences(
            ClassmateRatingDeltaStore.MANUAL_ANCHORS_PREFS_NAME,
            Context.MODE_PRIVATE
        )
        return prefs.getString(KEY_MANUAL_ANCHORS_JSON, null)
    }
}

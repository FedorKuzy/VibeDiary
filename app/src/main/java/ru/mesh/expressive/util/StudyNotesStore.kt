package ru.mesh.expressive.util

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class StudyNoteScope {
    SUBJECT,
    HOMEWORK,
    LESSON,
}

/**
 * Офлайн-хранилище шпаргалок и заметок к предметам, ДЗ и урокам.
 * Персистентно сохраняется в SharedPreferences("vibe_study_notes_v1") через Gson,
 * null-safe для чистых JVM-тестов, публикует изменения через StateFlow<Map<String, String>>.
 * Формат ключей: "SUBJECT:<name>", "HOMEWORK:<id>", "LESSON:<id_or_date_subject>".
 */
object StudyNotesStore {
    const val PREFS_NAME = "vibe_study_notes_v1"
    private const val KEY_NOTES_JSON = "notes_map_json"
    private const val MAX_NOTE_LENGTH = 2000

    private val gson = Gson()
    private val mapType = object : TypeToken<Map<String, String>>() {}.type

    private val _state = MutableStateFlow<Map<String, String>>(emptyMap())
    val state: StateFlow<Map<String, String>> = _state.asStateFlow()

    @Volatile
    private var loadedFromPrefs = false

    fun buildKey(scope: StudyNoteScope, identifier: String): String {
        val cleanId = identifier.trim()
        return "${scope.name}:$cleanId"
    }

    fun lessonIdentifier(
        lessonId: String,
        date: String,
        subject: String,
        lessonNumber: Int = 0,
    ): String {
        val idClean = lessonId.trim()
        if (idClean.isNotBlank()) return idClean
        val dateClean = date.substringBefore("T").trim().ifBlank { "nodate" }
        val subjectClean = subject.trim().ifBlank { "lesson" }
        return if (lessonNumber > 0) "${dateClean}_${subjectClean}_$lessonNumber" else "${dateClean}_$subjectClean"
    }

    fun serialize(notes: Map<String, String>): String = gson.toJson(notes)

    fun parse(rawJson: String?): Map<String, String> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            val parsed: Map<String, String>? = gson.fromJson(rawJson, mapType)
            parsed.orEmpty()
                .mapNotNull { (k, v) ->
                    val cleanKey = k.trim()
                    val cleanVal = v.trim().take(MAX_NOTE_LENGTH)
                    if (cleanKey.isBlank() || cleanVal.isBlank()) null else cleanKey to cleanVal
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    fun load(context: Context?): Map<String, String> {
        if (context == null) return _state.value
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_NOTES_JSON, null)
        }.getOrNull()
        val parsed = parse(raw)
        loadedFromPrefs = true
        _state.value = parsed
        return parsed
    }

    fun ensureLoaded(context: Context?): Map<String, String> =
        if (!loadedFromPrefs && context != null) load(context) else _state.value

    fun getNote(context: Context?, scope: StudyNoteScope, identifier: String): String {
        val idClean = identifier.trim()
        if (idClean.isBlank()) return ""
        val current = ensureLoaded(context)
        return current[buildKey(scope, idClean)].orEmpty()
    }

    fun hasNote(notesMap: Map<String, String>, scope: StudyNoteScope, identifier: String): Boolean {
        val idClean = identifier.trim()
        if (idClean.isBlank()) return false
        return !notesMap[buildKey(scope, idClean)].isNullOrBlank()
    }

    fun getNoteFromMap(notesMap: Map<String, String>, scope: StudyNoteScope, identifier: String): String {
        val idClean = identifier.trim()
        if (idClean.isBlank()) return ""
        return notesMap[buildKey(scope, idClean)].orEmpty()
    }

    fun saveNote(
        context: Context?,
        scope: StudyNoteScope,
        identifier: String,
        text: String,
    ): Map<String, String> {
        val idClean = identifier.trim()
        if (idClean.isBlank()) return _state.value
        val key = buildKey(scope, idClean)
        val cleanText = text.trim().take(MAX_NOTE_LENGTH)
        val next = ensureLoaded(context).toMutableMap()
        if (cleanText.isBlank()) {
            next.remove(key)
        } else {
            next[key] = cleanText
        }
        return persist(context, next)
    }

    fun deleteNote(
        context: Context?,
        scope: StudyNoteScope,
        identifier: String,
    ): Map<String, String> = saveNote(context, scope, identifier, "")

    fun getAllNotes(context: Context?): Map<String, String> = ensureLoaded(context)

    fun importAllNotes(
        context: Context?,
        notes: Map<String, String>,
        replace: Boolean = false,
    ): Map<String, String> {
        val base = if (replace) mutableMapOf() else ensureLoaded(context).toMutableMap()
        notes.forEach { (k, v) ->
            val cleanKey = k.trim()
            val cleanVal = v.trim().take(MAX_NOTE_LENGTH)
            if (cleanKey.isNotBlank() && cleanVal.isNotBlank()) {
                base[cleanKey] = cleanVal
            }
        }
        return persist(context, base)
    }

    fun clearInMemory() {
        loadedFromPrefs = false
        _state.value = emptyMap()
    }

    private fun persist(context: Context?, notes: Map<String, String>): Map<String, String> {
        val immutable = notes.toMap()
        loadedFromPrefs = true
        _state.value = immutable
        if (context != null) {
            val json = serialize(immutable)
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_NOTES_JSON, json)
                    .apply()
            }
        }
        return immutable
    }
}

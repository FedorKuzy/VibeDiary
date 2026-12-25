package ru.mesh.expressive.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

data class StudyLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val dateIso: String,
    val subject: String,
    val minutes: Int
)

data class DDayEvent(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val targetDateIso: String,
    val emoji: String = "🎯"
)

data class StudyTrackerState(
    val logs: List<StudyLogEntry> = emptyList(),
    val dDays: List<DDayEvent> = emptyList()
)

object StudyTrackerHelper {

    fun minutesByDate(logs: List<StudyLogEntry>): Map<String, Int> {
        val map = LinkedHashMap<String, Int>()
        logs.forEach { entry ->
            val key = entry.dateIso.trim().take(10)
            if (key.isNotBlank() && entry.minutes > 0) {
                map[key] = (map[key] ?: 0) + entry.minutes
            }
        }
        return map
    }

    /**
     * Интенсивность клетки GitHub-тепловой карты (0..4):
     * 0 = 0 мин, 1 = 1..20 мин, 2 = 21..45 мин, 3 = 46..90 мин, 4 = 91+ мин.
     */
    fun heatmapLevel(minutes: Int): Int = when {
        minutes <= 0 -> 0
        minutes <= 20 -> 1
        minutes <= 45 -> 2
        minutes <= 90 -> 3
        else -> 4
    }

    fun computeCurrentStreakDays(
        minutesByDate: Map<String, Int>,
        today: LocalDate = LocalDate.now()
    ): Int {
        var streak = 0
        var cursor = today
        if ((minutesByDate[cursor.toString()] ?: 0) <= 0) {
            cursor = cursor.minusDays(1)
        }
        while ((minutesByDate[cursor.toString()] ?: 0) > 0) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    fun daysUntil(targetDateIso: String, today: LocalDate = LocalDate.now()): Long? {
        val target = runCatching { LocalDate.parse(targetDateIso.trim().take(10)) }.getOrNull() ?: return null
        return ChronoUnit.DAYS.between(today, target)
    }
}

object StudyTrackerStore {
    private const val PREFS = "vibe_study_tracker_prefs"
    private const val KEY_LOGS = "study_logs_json"
    private const val KEY_DDAYS = "study_ddays_json"
    private val gson = Gson()

    private val _state = MutableStateFlow(StudyTrackerState())
    val state: StateFlow<StudyTrackerState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val logsJson = prefs.getString(KEY_LOGS, null)
            val dDaysJson = prefs.getString(KEY_DDAYS, null)
            val logs: List<StudyLogEntry> = runCatching {
                if (logsJson.isNullOrBlank()) emptyList()
                else gson.fromJson<List<StudyLogEntry>>(logsJson, object : TypeToken<List<StudyLogEntry>>() {}.type).orEmpty()
            }.getOrDefault(emptyList())
            val dDays: List<DDayEvent> = runCatching {
                if (dDaysJson.isNullOrBlank()) emptyList()
                else gson.fromJson<List<DDayEvent>>(dDaysJson, object : TypeToken<List<DDayEvent>>() {}.type).orEmpty()
            }.getOrDefault(emptyList())
            _state.value = StudyTrackerState(logs = logs, dDays = dDays)
            loaded = true
        }
    }

    private fun persist(context: Context, next: StudyTrackerState) {
        _state.value = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOGS, gson.toJson(next.logs.takeLast(500)))
            .putString(KEY_DDAYS, gson.toJson(next.dDays.take(24)))
            .apply()
    }

    fun logStudyMinutes(context: Context, subject: String, minutes: Int, dateIso: String = LocalDate.now().toString()) {
        ensureLoaded(context)
        if (minutes <= 0) return
        val entry = StudyLogEntry(
            dateIso = dateIso,
            subject = subject.ifBlank { "Самоподготовка" },
            minutes = minutes
        )
        persist(context, _state.value.copy(logs = _state.value.logs + entry))
    }

    fun addDDay(context: Context, title: String, targetDateIso: String, emoji: String = "🎯") {
        ensureLoaded(context)
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return
        val event = DDayEvent(title = cleanTitle, targetDateIso = targetDateIso.trim(), emoji = emoji.ifBlank { "🎯" })
        persist(context, _state.value.copy(dDays = _state.value.dDays + event))
    }

    fun removeDDay(context: Context, id: String) {
        ensureLoaded(context)
        persist(context, _state.value.copy(dDays = _state.value.dDays.filterNot { it.id == id }))
    }
}

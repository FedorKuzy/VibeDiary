package ru.mesh.expressive.data.repository

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlin.math.roundToInt

data class CdzArchiveRecord(
    @SerializedName("id") val id: String,
    @SerializedName("title") val title: String,
    @SerializedName("url") val url: String,
    @SerializedName("challengeCode") val challengeCode: String = "",
    @SerializedName("timestampMs") val timestampMs: Long,
    @SerializedName("tasksCount") val tasksCount: Int,
    @SerializedName("answeredCount") val answeredCount: Int,
    @SerializedName("gotScore") val gotScore: Int? = null,
    @SerializedName("maxScore") val maxScore: Int? = null,
    @SerializedName("percentage") val percentage: Int? = null,
    @SerializedName("tasksSummary") val tasksSummary: String = "",
    @SerializedName("resultUrl") val resultUrl: String? = null
)

data class CdzArchiveStats(
    val totalTests: Int,
    val scoredTests: Int,
    val averagePercentage: Int?,
    val bestStreak100: Int,
    val totalTasksSolved: Int
)

fun CdzArchiveRecord.resolvedPercentage(): Int? {
    percentage?.let { return it.coerceIn(0, 100) }
    val got = gotScore ?: return null
    val max = maxScore ?: return null
    if (got < 0 || max <= 0) return null
    return ((got.toDouble() / max.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
}

fun computeCdzArchiveStats(records: List<CdzArchiveRecord>): CdzArchiveStats {
    val percentages = records.mapNotNull { it.resolvedPercentage() }
    val avgPct = if (percentages.isNotEmpty()) percentages.average().roundToInt() else null

    var currentStreak = 0
    var bestStreak = 0
    records.sortedBy { it.timestampMs }.forEach { record ->
        val pct = record.resolvedPercentage() ?: return@forEach
        if (pct == 100) {
            currentStreak += 1
            if (currentStreak > bestStreak) bestStreak = currentStreak
        } else {
            currentStreak = 0
        }
    }

    val totalSolved = records.sumOf { it.answeredCount.coerceAtLeast(0) }
    return CdzArchiveStats(
        totalTests = records.size,
        scoredTests = percentages.size,
        averagePercentage = avgPct,
        bestStreak100 = bestStreak,
        totalTasksSolved = totalSolved
    )
}

class CdzHistoryStore(context: Context, scopeKey: String = "default") {
    private val appContext = context.applicationContext ?: context
    private val cleanScope = scopeKey.trim().ifBlank { "default" }
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    fun listRecords(): List<CdzArchiveRecord> = synchronized(lock) {
        readInternal().sortedByDescending { it.timestampMs }
    }

    fun recordEntry(entry: CdzArchiveRecord) = synchronized(lock) {
        val current = readInternal().toMutableList()
        val existingIdx = current.indexOfFirst { it.id == entry.id }
        if (existingIdx >= 0) {
            current[existingIdx] = entry
        } else {
            current.add(0, entry)
        }
        val trimmed = current
            .sortedByDescending { it.timestampMs }
            .take(MAX_RECORDS)
        prefs.edit().putString(storageKey(), gson.toJson(trimmed)).apply()
    }

    fun clearAll() = synchronized(lock) {
        prefs.edit().remove(storageKey()).apply()
    }

    private fun storageKey(): String = "records_$cleanScope"

    @Suppress("SENSELESS_COMPARISON")
    private fun readInternal(): List<CdzArchiveRecord> {
        val raw = prefs.getString(storageKey(), null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val type = object : TypeToken<List<CdzArchiveRecord>>() {}.type
            gson.fromJson<List<CdzArchiveRecord>>(raw, type)
                ?.filterNotNull()
                ?.filter { it.id != null && it.title != null && it.url != null }
                ?.map { rec ->
                    if (rec.challengeCode == null || rec.tasksSummary == null) {
                        rec.copy(
                            challengeCode = rec.challengeCode ?: "",
                            tasksSummary = rec.tasksSummary ?: "",
                        )
                    } else {
                        rec
                    }
                }
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS_NAME = "cdz_archive_history"
        private const val MAX_RECORDS = 150
        private val lock = Any()
    }
}

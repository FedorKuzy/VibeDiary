package ru.mesh.expressive.util

import android.content.Context
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class WeeklyRankPoint(
    val weekKey: String,
    val label: String,
    val rank: Int,
    val averageMark: Double,
    val recordedAtMs: Long,
)

object RatingHistoryStore {
    private const val PREFS_NAME = "rating_weekly_history"
    private const val KEY_HISTORY = "weekly_points_v1"
    const val MAX_WEEKS = 16

    @Volatile
    private var inMemoryHistory: List<WeeklyRankPoint> = emptyList()

    fun recordSnapshot(
        context: Context?,
        rank: Int,
        averageMark: Double,
        nowMs: Long = System.currentTimeMillis(),
    ): List<WeeklyRankPoint> {
        val current = listHistory(context)
        if (rank <= 0) return current

        val safeAvg = if (averageMark.isFinite() && averageMark >= 0.0) averageMark else 0.0
        val (weekKey, label) = isoWeekKeyAndLabel(nowMs)
        val point = WeeklyRankPoint(
            weekKey = weekKey,
            label = label,
            rank = rank,
            averageMark = safeAvg,
            recordedAtMs = nowMs,
        )
        val updated = upsertSnapshot(current, point, MAX_WEEKS)
        inMemoryHistory = updated
        val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs?.edit()?.putString(KEY_HISTORY, serializeHistory(updated))?.apply()
        return updated
    }

    fun listHistory(context: Context?): List<WeeklyRankPoint> {
        val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?: return inMemoryHistory
        val raw = prefs.getString(KEY_HISTORY, null)
        val parsed = deserializeHistory(raw)
        inMemoryHistory = parsed
        return parsed
    }

    fun clear(context: Context?) {
        inMemoryHistory = emptyList()
        context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.remove(KEY_HISTORY)
            ?.apply()
    }

    fun resetForTests() {
        inMemoryHistory = emptyList()
    }

    /**
     * Positive delta means the student climbed up in rank (e.g. #8 -> #5 returns +3).
     * Negative delta means the student dropped (e.g. #4 -> #6 returns -2).
     * Returns null when fewer than 2 weekly points exist.
     */
    fun computeRankDelta(history: List<WeeklyRankPoint>): Int? {
        if (history.size < 2) return null
        val sorted = history.sortedBy { it.weekKey }
        val previous = sorted[sorted.lastIndex - 1]
        val latest = sorted.last()
        return previous.rank - latest.rank
    }

    fun upsertSnapshot(
        existing: List<WeeklyRankPoint>,
        point: WeeklyRankPoint,
        maxWeeks: Int = MAX_WEEKS,
    ): List<WeeklyRankPoint> {
        if (point.rank <= 0 || maxWeeks <= 0) return existing.sortedBy { it.weekKey }
        val byWeek = existing.associateBy { it.weekKey }.toMutableMap()
        byWeek[point.weekKey] = point
        val sorted = byWeek.values.sortedBy { it.weekKey }
        return if (sorted.size > maxWeeks) sorted.takeLast(maxWeeks) else sorted
    }

    fun isoWeekKeyAndLabel(
        nowMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Pair<String, String> {
        val cal = Calendar.getInstance(timeZone).apply {
            firstDayOfWeek = Calendar.MONDAY
            minimalDaysInFirstWeek = 4
            timeInMillis = nowMs
        }
        val weekYear = cal.weekYear
        val weekOfYear = cal.get(Calendar.WEEK_OF_YEAR)
        val weekKey = String.format(Locale.US, "%04d-W%02d", weekYear, weekOfYear)

        val mondayCal = (cal.clone() as Calendar).apply {
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        }
        val label = String.format(
            Locale.US,
            "%02d.%02d",
            mondayCal.get(Calendar.DAY_OF_MONTH),
            mondayCal.get(Calendar.MONTH) + 1,
        )
        return weekKey to label
    }

    fun serializeHistory(points: List<WeeklyRankPoint>): String {
        return points
            .sortedBy { it.weekKey }
            .joinToString("\n") { p ->
                val safeWeekKey = p.weekKey.replace("|", "").replace("\n", "")
                val safeLabel = p.label.replace("|", "").replace("\n", "")
                val avgStr = String.format(Locale.US, "%.4f", p.averageMark)
                "$safeWeekKey|$safeLabel|${p.rank}|$avgStr|${p.recordedAtMs}"
            }
    }

    fun deserializeHistory(raw: String?): List<WeeklyRankPoint> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence()
            .mapNotNull { line ->
                val parts = line.split("|")
                if (parts.size < 5) return@mapNotNull null
                val weekKey = parts[0].trim()
                val label = parts[1].trim()
                val rank = parts[2].trim().toIntOrNull() ?: return@mapNotNull null
                val avg = parts[3].trim().toDoubleOrNull() ?: 0.0
                val recordedAt = parts[4].trim().toLongOrNull() ?: 0L
                if (weekKey.isBlank() || rank <= 0) return@mapNotNull null
                WeeklyRankPoint(
                    weekKey = weekKey,
                    label = label.ifBlank { weekKey },
                    rank = rank,
                    averageMark = if (avg.isFinite() && avg >= 0.0) avg else 0.0,
                    recordedAtMs = recordedAt,
                )
            }
            .sortedBy { it.weekKey }
            .toList()
            .takeLast(MAX_WEEKS)
    }
}

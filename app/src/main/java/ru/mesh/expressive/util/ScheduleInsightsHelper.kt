package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem

enum class DayLoadLevel {
    LIGHT,
    MEDIUM,
    HEAVY
}

data class SleepInInsight(
    val title: String,
    val subtitle: String,
    val isMorningBonus: Boolean
)

/**
 * Умные подсказки расписания v5.7.0:
 * 1. «Можно поспать до… / Домой раньше!» при отмене 1-го или последнего урока.
 * 2. «Светофор нагрузки недели» (лёгкий / средний / тяжёлый день).
 */
object ScheduleInsightsHelper {

    fun computeSleepInInsight(allLessonsForDay: List<LessonScheduleItem>): SleepInInsight? {
        if (allLessonsForDay.size < 2) return null
        val sorted = allLessonsForDay.sortedBy { it.startTime }
        val first = sorted.first()
        val last = sorted.last()
        val active = sorted.filterNot { it.isCanceled }
        if (active.isEmpty()) return null

        if (first.isCanceled) {
            val nextActive = active.first()
            val savedMin = diffMinutes(first.startTime, nextActive.startTime)
            val bonusText = if (savedMin > 0) " (+${savedMin} мин сна)" else ""
            return SleepInInsight(
                title = "Можно поспать до ${nextActive.startTime}!",
                subtitle = "1-й урок (${first.subject}) отменён$bonusText",
                isMorningBonus = true
            )
        }
        if (last.isCanceled) {
            val prevActive = active.last()
            val savedMin = diffMinutes(prevActive.endTime, last.endTime)
            val bonusText = if (savedMin > 0) " (на ${savedMin} мин раньше)" else ""
            return SleepInInsight(
                title = "Домой раньше — в ${prevActive.endTime}!",
                subtitle = "Последний урок (${last.subject}) отменён$bonusText",
                isMorningBonus = false
            )
        }
        return null
    }

    fun computeDayLoadLevel(
        lessons: List<LessonScheduleItem>,
        dateIso: String,
        homeworks: List<HomeworkItem>
    ): DayLoadLevel {
        val activeLessons = lessons.count { !it.isCanceled && !it.isExtraActivity }
        val dayHws = homeworks.count { hw ->
            val target = hw.targetDate.ifBlank { hw.dueDate }.substringBefore("T").trim()
            !hw.isDone && target == dateIso
        }
        val hasDigital = homeworks.any { hw ->
            val target = hw.targetDate.ifBlank { hw.dueDate }.substringBefore("T").trim()
            !hw.isDone && target == dateIso && hw.hasDigitalTest
        }
        val score = activeLessons + dayHws * 2 + if (hasDigital) 2 else 0
        return when {
            score >= 12 || activeLessons >= 7 -> DayLoadLevel.HEAVY
            score >= 7 || activeLessons >= 5 -> DayLoadLevel.MEDIUM
            else -> DayLoadLevel.LIGHT
        }
    }

    private fun diffMinutes(startHm: String, endHm: String): Int {
        fun parse(s: String): Int? {
            val p = s.trim().split(":")
            val h = p.getOrNull(0)?.toIntOrNull() ?: return null
            val m = p.getOrNull(1)?.toIntOrNull() ?: return null
            return h * 60 + m
        }
        val s = parse(startHm) ?: return 0
        val e = parse(endHm) ?: return 0
        return (e - s).coerceAtLeast(0)
    }
}

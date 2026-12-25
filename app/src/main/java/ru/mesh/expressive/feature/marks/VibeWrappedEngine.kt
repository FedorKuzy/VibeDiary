package ru.mesh.expressive.feature.marks

import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

enum class CardRarity(val title: String, val badge: String) {
    LEGENDARY("Легендарная", "✦"),
    EPIC("Эпическая", "◆"),
    RARE("Редкая", "●"),
    COMMON("Обычная", "○")
}

data class CollectibleMarkCard(
    val id: String,
    val subject: String,
    val value: Int,
    val weight: Double,
    val dateIso: String,
    val controlForm: String,
    val rarity: CardRarity,
    val xp: Int
)

data class VibeWrappedSubjectStat(
    val subject: String,
    val average: Double,
    val count: Int,
    val fives: Int
)

data class VibeWrappedSummary(
    val periodLabel: String,
    val totalMarks: Int,
    val overallAverage: Double,
    val fivesCount: Int,
    val foursCount: Int,
    val threesCount: Int,
    val twosCount: Int,
    val totalXp: Int,
    val topSubject: VibeWrappedSubjectStat?,
    val mostActiveSubject: VibeWrappedSubjectStat?,
    val bestWeekdayName: String?,
    val bestWeekdayAvg: Double?,
    val longestGoodStreak: Int,
    val comebackCount: Int,
    val rarestCards: List<CollectibleMarkCard>,
    val headlineTag: String,
    val shareTextAnonymized: String
)

object VibeWrappedEngine {

    fun rarityFor(value: Int, weight: Double): CardRarity {
        return when {
            value == 5 && weight >= 2.5 -> CardRarity.LEGENDARY
            value == 5 && weight >= 1.5 -> CardRarity.EPIC
            value == 5 || (value == 4 && weight >= 2.0) -> CardRarity.RARE
            else -> CardRarity.COMMON
        }
    }

    fun xpFor(value: Int, weight: Double): Int {
        val base = when (value) {
            5 -> 30
            4 -> 18
            3 -> 8
            2 -> 2
            else -> 0
        }
        return (base * weight.coerceIn(0.5, 5.0)).roundToInt()
    }

    fun buildSummary(
        subjects: List<SubjectSummary>,
        periodLabel: String = "Учебный период"
    ): VibeWrappedSummary {
        val allMarks = mutableListOf<Pair<String, MarkItem>>()
        val subjectStats = mutableListOf<VibeWrappedSubjectStat>()

        subjects.forEach { subj ->
            val valid = subj.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
            if (valid.isEmpty()) return@forEach
            val wSum = valid.sumOf { it.weight.coerceAtLeast(0.1) }
            val avg = if (wSum > 0.0) valid.sumOf { it.effectiveValue * it.weight.coerceAtLeast(0.1) } / wSum else 0.0
            subjectStats.add(
                VibeWrappedSubjectStat(
                    subject = subj.subject,
                    average = avg,
                    count = valid.size,
                    fives = valid.count { it.effectiveValue == 5 }
                )
            )
            valid.forEach { allMarks.add(subj.subject to it) }
        }

        val totalWeight = allMarks.sumOf { it.second.weight.coerceAtLeast(0.1) }
        val overallAvg = if (totalWeight > 0.0) {
            allMarks.sumOf { it.second.effectiveValue * it.second.weight.coerceAtLeast(0.1) } / totalWeight
        } else {
            0.0
        }

        val fives = allMarks.count { it.second.effectiveValue == 5 }
        val fours = allMarks.count { it.second.effectiveValue == 4 }
        val threes = allMarks.count { it.second.effectiveValue == 3 }
        val twos = allMarks.count { it.second.effectiveValue == 2 }
        val totalXp = allMarks.sumOf { xpFor(it.second.effectiveValue, it.second.weight) }

        val topSubject = subjectStats
            .filter { it.count >= 2 }
            .maxWithOrNull(compareBy<VibeWrappedSubjectStat> { it.average }.thenBy { it.fives })
            ?: subjectStats.maxByOrNull { it.average }

        val mostActiveSubject = subjectStats.maxByOrNull { it.count }

        val byWeekday = mutableMapOf<DayOfWeek, MutableList<Int>>()
        val sortedByDate = allMarks.sortedBy { it.second.date.substringBefore("T").trim() }
        var currentStreak = 0
        var longestGoodStreak = 0
        var comebackCount = 0

        sortedByDate.forEach { (_, m) ->
            val v = m.effectiveValue
            if (v >= 4) {
                currentStreak++
                if (currentStreak > longestGoodStreak) longestGoodStreak = currentStreak
            } else {
                currentStreak = 0
            }
            if (m.isPointCorrected && v >= 4) {
                comebackCount++
            }
            val dateIso = m.date.substringBefore("T").trim().take(10)
            val parsed = runCatching { LocalDate.parse(dateIso) }.getOrNull()
            if (parsed != null) {
                byWeekday.getOrPut(parsed.dayOfWeek) { mutableListOf() }.add(v)
            }
        }

        val bestDay = byWeekday.entries
            .filter { it.value.size >= 2 }
            .maxByOrNull { it.value.average() }
            ?: byWeekday.entries.maxByOrNull { it.value.average() }

        val bestWeekdayName = bestDay?.key?.getDisplayName(TextStyle.FULL, Locale("ru"))
            ?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale("ru")) else it.toString() }
        val bestWeekdayAvg = bestDay?.value?.average()

        val cards = allMarks.map { (subjName, m) ->
            val v = m.effectiveValue
            val w = m.weight.coerceAtLeast(0.5)
            CollectibleMarkCard(
                id = m.id.ifBlank { "${subjName}_${m.date}_${v}_$w" },
                subject = subjName,
                value = v,
                weight = w,
                dateIso = m.date.substringBefore("T").trim().take(10),
                controlForm = m.controlFormName?.takeIf { it.isNotBlank() } ?: "Работа",
                rarity = rarityFor(v, w),
                xp = xpFor(v, w)
            )
        }.sortedWith(
            compareBy<CollectibleMarkCard> { it.rarity.ordinal }
                .thenByDescending { it.xp }
                .thenByDescending { it.dateIso }
        ).take(12)

        val headline = when {
            overallAvg >= 4.75 -> "Режим легенды"
            overallAvg >= 4.35 -> "Уверенный темп"
            longestGoodStreak >= 8 -> "Огненная серия"
            comebackCount >= 3 -> "Мастер камбэков"
            overallAvg >= 3.8 -> "Стабильный рост"
            else -> "Рабочий ритм"
        }

        val shareText = buildString {
            appendLine("✨ Vibe Wrapped • $periodLabel")
            appendLine("Статус: $headline")
            appendLine("Средний балл: ${String.format(Locale.US, "%.2f", overallAvg)} (оценок: ${allMarks.size})")
            appendLine("Пятёрок: $fives · Четвёрок: $fours · Серия «4/5»: $longestGoodStreak")
            topSubject?.let {
                appendLine("Топ-предмет: ${it.subject} (${String.format(Locale.US, "%.2f", it.average)})")
            }
            bestWeekdayName?.let { day ->
                appendLine("Лучший день недели: $day")
            }
            appendLine("XP периода: $totalXp")
            append("Собрано в VibeДневник (без личных данных)")
        }

        return VibeWrappedSummary(
            periodLabel = periodLabel,
            totalMarks = allMarks.size,
            overallAverage = overallAvg,
            fivesCount = fives,
            foursCount = fours,
            threesCount = threes,
            twosCount = twos,
            totalXp = totalXp,
            topSubject = topSubject,
            mostActiveSubject = mostActiveSubject,
            bestWeekdayName = bestWeekdayName,
            bestWeekdayAvg = bestWeekdayAvg,
            longestGoodStreak = longestGoodStreak,
            comebackCount = comebackCount,
            rarestCards = cards,
            headlineTag = headline,
            shareTextAnonymized = shareText
        )
    }
}

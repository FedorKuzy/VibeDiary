package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary

/**
 * Алиас для совместимости с тестами и внешними вызовами.
 */
typealias SubjectMarks = SubjectSummary

enum class TestWorkRiskLevel {
    HIGH,
    MEDIUM,
    LOW,
}

data class TestWorkPrediction(
    val subjectName: String,
    val probabilityPct: Int,
    val riskLevel: TestWorkRiskLevel,
    val reason: String,
)

/**
 * Чистый JVM-тестируемый предиктор ближайших контрольных, проверочных и самостоятельных работ.
 * Анализирует:
 * 1) Историю оценок предмета (типы работ, вес >= 2, давность последней крупной работы, накопленные оценки).
 * 2) Предстоящие домашние задания (упоминания контрольных, проверочных, повторения, подготовки, §).
 */
object TestWorkPredictor {

    private val majorMarkKeywords = listOf(
        "контрольн",
        "проверочн",
        "самостоятельн",
        "тест",
        "диктант",
        "зачёт",
        "зачет",
        "итогов",
        "сочинени",
        "изложени",
        "рубежн",
    )

    private val hwCriticalKeywords = listOf(
        "контрольн",
        "проверочн",
        "диктант",
        "зачёт",
        "зачет",
        "итогов",
    )

    private val hwMediumKeywords = listOf(
        "самостоятельн",
        "тест",
        "подготовк",
        "повторить",
        "повторени",
    )

    private val hwParagraphHints = listOf(
        "§",
        "параграф",
    )

    fun predictUpcomingWorks(
        subjects: List<SubjectSummary>,
        homeworks: List<HomeworkItem>,
        todayIso: String,
    ): List<TestWorkPrediction> {
        val todayDay = parseIsoToEpochDay(todayIso)

        val subjectMap = linkedMapOf<String, SubjectSummary>()
        val displayNames = linkedMapOf<String, String>()

        subjects.forEach { subj ->
            val clean = subj.subject.trim()
            if (clean.isNotBlank()) {
                val key = clean.lowercase()
                subjectMap[key] = subj
                displayNames.putIfAbsent(key, clean)
            }
        }

        val upcomingHomeworksByKey = linkedMapOf<String, MutableList<HomeworkItem>>()
        homeworks.forEach { hw ->
            val clean = hw.subject.trim()
            if (clean.isBlank()) return@forEach
            val hwIso = hw.rawTargetDate.ifBlank { hw.rawDueDate }.substringBefore("T").trim()
            val hwDay = parseIsoToEpochDay(hwIso)
            val isUpcoming = when {
                hw.isDone -> false
                todayDay != null && hwDay != null -> hwDay >= todayDay && hwDay <= todayDay + 14
                else -> !hw.isDone
            }
            if (isUpcoming) {
                val key = clean.lowercase()
                displayNames.putIfAbsent(key, clean)
                upcomingHomeworksByKey.getOrPut(key) { mutableListOf() }.add(hw)
            }
        }

        val predictions = mutableListOf<TestWorkPrediction>()

        for ((key, displayName) in displayNames) {
            val subj = subjectMap[key]
            val upcomingHws = upcomingHomeworksByKey[key].orEmpty()

            var score = 0
            val reasons = mutableListOf<String>()

            // 1. Анализ предстоящих ДЗ
            var hwCriticalMatched = false
            var hwMediumMatched = false
            var hwParagraphMatched = false

            for (hw in upcomingHws) {
                val descLower = hw.description.lowercase()
                if (!hwCriticalMatched && hwCriticalKeywords.any { descLower.contains(it) }) {
                    hwCriticalMatched = true
                    score += 55
                    reasons.add("В ДЗ указана контрольная/проверочная")
                } else if (!hwMediumMatched && hwMediumKeywords.any { descLower.contains(it) }) {
                    hwMediumMatched = true
                    score += 32
                    reasons.add("В ДЗ подготовка или повторение темы")
                }
                if (!hwParagraphMatched && hwParagraphHints.any { descLower.contains(it) }) {
                    hwParagraphMatched = true
                    score += 10
                }
            }

            // 2. Анализ оценок и периодичности крупных работ
            val marks = subj?.marks.orEmpty()
            if (marks.isNotEmpty()) {
                val majorMarks = marks.filter { isMajorWorkMark(it) }
                val majorDays = majorMarks
                    .mapNotNull { parseIsoToEpochDay(it.date.substringBefore("T").trim()) }
                    .distinct()
                    .sorted()

                if (majorDays.isNotEmpty() && todayDay != null) {
                    val lastMajorDay = majorDays.last()
                    val daysSinceLast = (todayDay - lastMajorDay).coerceAtLeast(0)

                    val avgInterval = if (majorDays.size >= 2) {
                        val gaps = majorDays.zipWithNext { a, b -> (b - a).coerceAtLeast(1) }
                        gaps.average().toInt().coerceIn(7, 30)
                    } else {
                        14
                    }

                    when {
                        daysSinceLast >= avgInterval -> {
                            score += 32
                            reasons.add("Прошло $daysSinceLast дн. с последней важной работы")
                        }
                        daysSinceLast >= (avgInterval * 0.75).toInt().coerceAtLeast(10) -> {
                            score += 20
                            reasons.add("Давно не было контрольной ($daysSinceLast дн.)")
                        }
                    }

                    val recentRegularCount = marks.count { m ->
                        val d = parseIsoToEpochDay(m.date.substringBefore("T").trim())
                        d != null && d > lastMajorDay && !isMajorWorkMark(m)
                    }
                    if (recentRegularCount >= 3) {
                        score += 14
                        if (reasons.isEmpty()) {
                            reasons.add("Накоплено $recentRegularCount тек. оценок после прошлой работы")
                        }
                    }
                } else if (majorMarks.isEmpty() && marks.size >= 4) {
                    score += 28
                    reasons.add("Уже ${marks.size} оценок, но ещё не было крупной работы")
                } else if (majorMarks.isNotEmpty() && todayDay == null) {
                    score += 15
                    if (reasons.isEmpty()) {
                        reasons.add("Регулярные проверочные работы по предмету")
                    }
                }
            }

            if (score < 20) continue

            val probabilityPct = score.coerceIn(5, 98)
            val riskLevel = when {
                probabilityPct >= 70 -> TestWorkRiskLevel.HIGH
                probabilityPct >= 45 -> TestWorkRiskLevel.MEDIUM
                else -> TestWorkRiskLevel.LOW
            }

            val finalReason = reasons.take(2).joinToString(" · ").ifBlank {
                "Повторение материала по предмету"
            }

            predictions.add(
                TestWorkPrediction(
                    subjectName = displayName,
                    probabilityPct = probabilityPct,
                    riskLevel = riskLevel,
                    reason = finalReason,
                )
            )
        }

        return predictions.sortedWith(
            compareByDescending<TestWorkPrediction> { it.probabilityPct }
                .thenBy { it.subjectName }
        )
    }

    /**
     * Чистый JVM-тестируемый построитель промпта «Максимальная проверка (все ДЗ + ИИ)».
     * Объединяет все домашние задания на ближайшие 14 дней и историю оценок/весов по каждому предмету.
     */
    fun buildMaxCheckAiPrompt(
        subjects: List<SubjectSummary>,
        homeworks: List<HomeworkItem>,
        todayIso: String,
    ): String {
        val todayDay = parseIsoToEpochDay(todayIso)
        val sb = StringBuilder()
        sb.append("Дата анализа: ").append(todayIso.ifBlank { "не указана" }).append('\n')
        sb.append("Задача: сделай максимально точный прогноз ближайших контрольных, проверочных, самостоятельных работ, диктантов и зачётов на ближайшие 14 дней.\n")
        sb.append("Проанализируй все тексты домашних заданий (включая скрытые намёки вроде повторения параграфов, подготовки, тестов) и историю оценок с весами и формами контроля.\n\n")

        val upcomingHomeworks = homeworks.filter { hw ->
            if (hw.subject.isBlank() && hw.description.isBlank()) return@filter false
            val hwIso = hw.rawTargetDate.ifBlank { hw.rawDueDate }.substringBefore("T").trim()
            val hwDay = parseIsoToEpochDay(hwIso)
            when {
                todayDay != null && hwDay != null -> hwDay in todayDay..(todayDay + 14)
                else -> true
            }
        }.sortedBy { hw ->
            hw.rawTargetDate.ifBlank { hw.rawDueDate }.substringBefore("T").trim()
        }

        sb.append("=== ДОМАШНИЕ ЗАДАНИЯ (ближайшие 14 дней) ===\n")
        if (upcomingHomeworks.isEmpty()) {
            sb.append("Нет записей о ДЗ на ближайшие 14 дней.\n")
        } else {
            upcomingHomeworks.take(40).forEach { hw ->
                val dateLabel = hw.rawTargetDate.ifBlank { hw.rawDueDate }.substringBefore("T").ifBlank { hw.dueDate }
                val cleanDesc = hw.description.trim().replace(Regex("\\s+"), " ").take(260)
                val statusTag = if (hw.isDone) " [выполнено]" else ""
                sb.append("- ")
                if (dateLabel.isNotBlank()) sb.append('[').append(dateLabel).append("] ")
                sb.append(hw.subject.ifBlank { "Предмет" }).append(statusTag)
                if (cleanDesc.isNotBlank()) sb.append(": ").append(cleanDesc)
                sb.append('\n')
            }
        }

        sb.append("\n=== ИСТОРИЯ ОЦЕНОК И ВЕСОВ ПО ПРЕДМЕТАМ ===\n")
        val validSubjects = subjects.filter { it.subject.isNotBlank() }
        if (validSubjects.isEmpty()) {
            sb.append("Нет данных по оценкам.\n")
        } else {
            validSubjects.take(25).forEach { subj ->
                val marks = subj.marks
                val majorCount = marks.count { isMajorWorkMark(it) }
                val avgStr = if (subj.averageMark > 0.0) {
                    String.format(java.util.Locale.US, "%.2f", subj.averageMark)
                } else {
                    "—"
                }
                sb.append("- ").append(subj.subject.trim())
                    .append(" (ср. ").append(avgStr)
                    .append(", всего оценок: ").append(marks.size)
                    .append(", крупных/весовых: ").append(majorCount).append(")")
                if (marks.isNotEmpty()) {
                    val recent = marks
                        .sortedByDescending { it.date.substringBefore("T") }
                        .take(8)
                        .joinToString(", ") { m ->
                            val valueStr = m.rawValue.ifBlank { m.value.toString() }
                            val weightStr = if (m.weight != 1.0) "×${m.weight}" else ""
                            val formStr = m.controlFormName?.trim()?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
                            val dateStr = m.date.substringBefore("T").trim().takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                            "$valueStr$weightStr$formStr$dateStr"
                        }
                    sb.append(": ").append(recent)
                }
                sb.append('\n')
            }
        }

        sb.append("\nФормат ответа (кратко и по делу на русском):\n")
        sb.append("1. Топ предметов с риском контрольной/проверочной (укажи предмет, вероятность %, ориентировочную дату и причину).\n")
        sb.append("2. Что повторить в первую очередь (2–4 конкретных пункта).")
        return sb.toString().trim()
    }

    private fun isMajorWorkMark(mark: MarkItem): Boolean {
        if (mark.isExam || mark.weight >= 2.0) return true
        val combined = buildString {
            if (!mark.controlFormName.isNullOrBlank()) append(mark.controlFormName).append(' ')
            if (mark.topic.isNotBlank()) append(mark.topic).append(' ')
            if (!mark.comment.isNullOrBlank()) append(mark.comment)
        }.lowercase()
        return majorMarkKeywords.any { combined.contains(it) }
    }

    /**
     * Чистое преобразование ISO-даты `yyyy-MM-dd` в порядковый день (Julian Day Number) без Android-зависимостей.
     */
    internal fun parseIsoToEpochDay(isoDate: String): Long? {
        val clean = isoDate.substringBefore("T").trim()
        val parts = clean.split("-")
        if (parts.size != 3) return null
        val y = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val d = parts[2].toLongOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31) return null
        val a = (14 - m) / 12
        val yy = y + 4800 - a
        val mm = m + 12 * a - 3
        return d + (153 * mm + 2) / 5 + 365 * yy + yy / 4 - yy / 100 + yy / 400 - 32045
    }
}

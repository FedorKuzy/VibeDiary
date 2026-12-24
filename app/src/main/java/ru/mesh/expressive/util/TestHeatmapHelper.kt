package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.SubjectSummary

enum class TestLoadLevel {
    CALM,
    MODERATE,
    HEAVY,
}

data class DayTestLoadInfo(
    val dateIso: String,
    val level: TestLoadLevel,
    val score: Int,
    val triggers: List<String>,
)

/**
 * Pure JVM-тестируемая тепловая карта контрольных и проверочных работ на неделю.
 * Анализирует ДЗ (ключевые слова контрольных/тестов/ЦДЗ), прикреплённые ЦДЗ,
 * пометки контрольных на уроках и предметы, где часто бывают работы весом ≥ 2.
 */
object TestHeatmapHelper {

    private val heavyKeywords = listOf(
        "контрольн",
        "проверочн",
        "зачёт",
        "зачет",
        "диктант",
        "сочинен",
        "изложен",
    )

    private val mediumKeywords = listOf(
        "самостоятельн",
        "тест",
        "цдз",
    )

    fun compute(
        weekSchedule: Map<String, List<LessonScheduleItem>>,
        homeworks: List<HomeworkItem>,
        subjectSummaries: List<SubjectSummary>,
    ): List<DayTestLoadInfo> {
        val heavyWeightSubjects = subjectSummaries
            .filter { summary ->
                val marks = summary.marks
                if (marks.isEmpty()) return@filter false
                val heavyCount = marks.count { it.weight >= 2.0 }
                heavyCount >= 2 || (heavyCount >= 1 && heavyCount.toDouble() / marks.size >= 0.35)
            }
            .map { it.subject.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()

        val homeworksByDate = linkedMapOf<String, MutableList<HomeworkItem>>()
        homeworks.forEach { hw ->
            val dateIso = normalizeDateIso(
                hw.rawTargetDate.ifBlank { hw.rawDueDate }.ifBlank { hw.date }
            )
            if (dateIso.isNotBlank()) {
                homeworksByDate.getOrPut(dateIso) { mutableListOf() }.add(hw)
            }
        }

        val sortedDates = weekSchedule.keys
            .map { normalizeDateIso(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()

        return sortedDates.map { dateIso ->
            val lessons = weekSchedule[dateIso]
                ?: weekSchedule.entries.firstOrNull { normalizeDateIso(it.key) == dateIso }?.value
                ?: emptyList()
            val dayHomeworks = homeworksByDate[dateIso].orEmpty()

            var score = 0
            val triggers = linkedSetOf<String>()
            val countedCdzSubjects = mutableSetOf<String>()
            val countedHeavySubjects = mutableSetOf<String>()

            // 1. Анализ ДЗ на этот день
            for (hw in dayHomeworks) {
                val subjectLabel = hw.subject.trim().ifBlank { "Предмет" }
                val subjectKey = subjectLabel.lowercase()
                val textLower = hw.description.lowercase()

                val heavyMatch = heavyKeywords.firstOrNull { textLower.contains(it) }
                val mediumMatch = mediumKeywords.firstOrNull { textLower.contains(it) }

                when {
                    heavyMatch != null -> {
                        score += 4
                        triggers.add("${keywordTitle(heavyMatch)}: $subjectLabel")
                    }
                    mediumMatch != null -> {
                        score += 2
                        triggers.add("${keywordTitle(mediumMatch)}: $subjectLabel")
                    }
                }

                val hasCdz = hw.hasDigitalTest || hw.testMaterials.isNotEmpty()
                if (hasCdz && countedCdzSubjects.add(subjectKey)) {
                    score += 2
                    triggers.add("ЦДЗ: $subjectLabel")
                }
            }

            // 2. Анализ уроков расписания этого дня
            for (lesson in lessons) {
                if (lesson.isCanceled) continue
                val subjectLabel = lesson.subject.trim()
                if (subjectLabel.isBlank()) continue
                val subjectKey = subjectLabel.lowercase()

                val lessonTextLower = buildString {
                    append(lesson.homework.orEmpty())
                    append(' ')
                    append(lesson.topic.orEmpty())
                    append(' ')
                    append(lesson.lessonFormName.orEmpty())
                }.lowercase()

                if (lesson.isControlWork) {
                    score += 4
                    triggers.add("Контрольная: $subjectLabel")
                } else {
                    val heavyMatch = heavyKeywords.firstOrNull { lessonTextLower.contains(it) }
                    val mediumMatch = mediumKeywords.firstOrNull { lessonTextLower.contains(it) }
                    when {
                        heavyMatch != null -> {
                            score += 4
                            triggers.add("${keywordTitle(heavyMatch)}: $subjectLabel")
                        }
                        mediumMatch != null -> {
                            score += 2
                            triggers.add("${keywordTitle(mediumMatch)}: $subjectLabel")
                        }
                    }
                }

                if (lesson.testMaterials.isNotEmpty() && countedCdzSubjects.add(subjectKey)) {
                    score += 2
                    triggers.add("ЦДЗ: $subjectLabel")
                }

                if (subjectKey in heavyWeightSubjects && countedHeavySubjects.add(subjectKey)) {
                    score += 1
                    triggers.add("Часто работы весом ≥2: $subjectLabel")
                }
            }

            val level = when {
                score >= 4 -> TestLoadLevel.HEAVY
                score >= 2 -> TestLoadLevel.MODERATE
                else -> TestLoadLevel.CALM
            }

            DayTestLoadInfo(
                dateIso = dateIso,
                level = level,
                score = score,
                triggers = triggers.toList(),
            )
        }
    }

    private fun normalizeDateIso(raw: String): String =
        raw.substringBefore("T").trim()

    private fun keywordTitle(keyword: String): String = when (keyword) {
        "контрольн" -> "Контрольная"
        "проверочн" -> "Проверочная"
        "самостоятельн" -> "Самостоятельная"
        "тест" -> "Тест"
        "зачёт", "зачет" -> "Зачёт"
        "диктант" -> "Диктант"
        "сочинен" -> "Сочинение"
        "изложен" -> "Изложение"
        "цдз" -> "ЦДЗ"
        else -> "Проверочная"
    }
}

fun computeWeekTestHeatmap(
    weekSchedule: Map<String, List<LessonScheduleItem>>,
    homeworks: List<HomeworkItem>,
    subjectSummaries: List<SubjectSummary>,
): List<DayTestLoadInfo> = TestHeatmapHelper.compute(
    weekSchedule = weekSchedule,
    homeworks = homeworks,
    subjectSummaries = subjectSummaries,
)

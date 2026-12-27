package ru.mesh.expressive.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import ru.mesh.expressive.data.model.LessonScheduleItem
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Экспорт школьного расписания в стандартный формат iCalendar (.ics, RFC 5545)
 * для импорта в Google Календарь / Samsung Calendar / Apple Calendar,
 * плюс чистая функция слияния сдвоенных уроков («пар»).
 */
object IcsCalendarExporter {

    private val ICS_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val ICS_TIME_FMT = DateTimeFormatter.ofPattern("HHmmss")

    fun buildIcsContent(
        weekSchedule: Map<String, List<LessonScheduleItem>>,
        calendarName: String = "VibeДневник — Расписание"
    ): String = buildString {
        appendLine("BEGIN:VCALENDAR")
        appendLine("VERSION:2.0")
        appendLine("PRODID:-//VibeDiary//School Schedule//RU")
        appendLine("CALSCALE:GREGORIAN")
        appendLine("X-WR-CALNAME:${escapeIcs(calendarName)}")

        weekSchedule.entries.sortedBy { it.key }.forEach { (rawDate, lessons) ->
            val date = runCatching { LocalDate.parse(rawDate.trim().take(10)) }.getOrNull() ?: return@forEach
            val dateStamp = date.format(ICS_DATE_FMT)
            lessons.filter { !it.isCanceled && it.subject.isNotBlank() }.forEachIndexed { idx, lesson ->
                val startT = parseHm(lesson.startTime) ?: LocalTime.of(8, 30)
                val endT = parseHm(lesson.endTime) ?: startT.plusMinutes(45)
                val dtStart = "${dateStamp}T${startT.format(ICS_TIME_FMT)}"
                val dtEnd = "${dateStamp}T${endT.format(ICS_TIME_FMT)}"
                val uid = "vibediary-${dateStamp}-${lesson.lessonNumber}-$idx@local"
                val descParts = buildList {
                    if (lesson.teacherName.isNotBlank()) add("Учитель: ${lesson.teacherName}")
                    if (!lesson.topic.isNullOrBlank()) add("Тема: ${lesson.topic}")
                    if (!lesson.homework.isNullOrBlank()) add("ДЗ: ${lesson.homework}")
                    if (lesson.isReplaced) add("Замена урока")
                }
                appendLine("BEGIN:VEVENT")
                appendLine("UID:$uid")
                appendLine("DTSTART:$dtStart")
                appendLine("DTEND:$dtEnd")
                appendLine("SUMMARY:${escapeIcs(lesson.subject)}")
                if (lesson.room.isNotBlank()) {
                    appendLine("LOCATION:${escapeIcs("каб. ${lesson.room}")}")
                }
                if (descParts.isNotEmpty()) {
                    appendLine("DESCRIPTION:${escapeIcs(descParts.joinToString("\n"))}")
                }
                appendLine("END:VEVENT")
            }
        }
        appendLine("END:VCALENDAR")
    }

    fun shareIcsFile(
        context: Context,
        weekSchedule: Map<String, List<LessonScheduleItem>>
    ): Boolean = runCatching {
        val content = buildIcsContent(weekSchedule)
        val outDir = File(context.cacheDir, "shared_ics").apply { mkdirs() }
        val file = File(outDir, "vibediary_schedule.ics")
        file.writeText(content, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/calendar"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Расписание VibeДневник (.ics)")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Экспорт расписания в календарь (.ics)"))
        true
    }.getOrDefault(false)

    /**
     * Объединяет подряд идущие одинаковые уроки (сдвоенные «пары») в одну карточку,
     * если совпадает предмет, совместим кабинет и перерыв между ними ≤ 30 минут.
     * Сохраняет исходные уроки в [LessonScheduleItem.mergedLessons] (isMergedPair = true).
     */
    fun mergeConsecutiveSameLessons(lessons: List<LessonScheduleItem>): List<LessonScheduleItem> {
        if (lessons.size <= 1) return lessons
        val sorted = lessons.sortedBy { it.startTime }
        val result = mutableListOf<LessonScheduleItem>()
        var i = 0
        while (i < sorted.size) {
            var current = sorted[i]
            val group = mutableListOf(current)
            while (i + 1 < sorted.size) {
                val next = sorted[i + 1]
                val sameSubject = !current.isCanceled && !next.isCanceled &&
                    current.subject.trim().equals(next.subject.trim(), ignoreCase = true)
                val normCurRoom = current.room.trim().lowercase().removePrefix("каб.").removePrefix("каб").trim()
                val normNextRoom = next.room.trim().lowercase().removePrefix("каб.").removePrefix("каб").trim()
                val sameRoom = normCurRoom.isEmpty() || normNextRoom.isEmpty() || normCurRoom == normNextRoom
                val curEnd = parseHm(current.endTime)
                val nextStart = parseHm(next.startTime)
                val gapMin = if (curEnd != null && nextStart != null) {
                    (nextStart.toSecondOfDay() - curEnd.toSecondOfDay()) / 60
                } else 999
                if (sameSubject && sameRoom && gapMin in 0..30) {
                    group.add(next)
                    val combinedHw = listOfNotNull(
                        current.homework?.trim()?.takeIf { it.isNotBlank() },
                        next.homework?.trim()?.takeIf { it.isNotBlank() && it != current.homework?.trim() }
                    ).joinToString(" • ").ifBlank { null }
                    val combinedTopic = listOfNotNull(
                        current.topic?.trim()?.takeIf { it.isNotBlank() },
                        next.topic?.trim()?.takeIf { it.isNotBlank() && it != current.topic?.trim() }
                    ).joinToString(" / ").ifBlank { null }
                    val combinedMarks = (current.marks + next.marks).distinctBy { it.id }
                    val combinedTests = (current.testMaterials + next.testMaterials).distinct()
                    val combinedFiles = (current.fileMaterials + next.fileMaterials).distinct()
                    current = current.copy(
                        endTime = next.endTime,
                        endUtcMs = next.endUtcMs ?: current.endUtcMs,
                        room = current.room.ifBlank { next.room },
                        teacherName = current.teacherName.ifBlank { next.teacherName },
                        homework = combinedHw,
                        topic = combinedTopic,
                        marks = combinedMarks,
                        mark = current.mark ?: next.mark,
                        rawMark = current.rawMark ?: next.rawMark,
                        isOngoing = current.isOngoing || next.isOngoing,
                        isControlWork = current.isControlWork || next.isControlWork,
                        isReplaced = current.isReplaced || next.isReplaced,
                        testMaterials = combinedTests,
                        fileMaterials = combinedFiles,
                        materialsCount = maxOf(current.materialsCount, combinedTests.size + combinedFiles.size)
                    )
                    i++
                } else {
                    break
                }
            }
            result.add(
                if (group.size > 1) {
                    current.copy(mergedLessons = group)
                } else {
                    current
                }
            )
            i++
        }
        return result
    }

    private fun parseHm(raw: String): LocalTime? =
        runCatching { LocalTime.parse(raw.trim().take(5)) }.getOrNull()

    private fun escapeIcs(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
}

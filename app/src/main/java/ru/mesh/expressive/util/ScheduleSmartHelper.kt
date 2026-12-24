package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.service.LiveLessonStatus
import java.time.LocalTime
import java.util.Locale

enum class BellPhase {
    IN_LESSON,
    BREAK,
    BEFORE_FIRST
}

data class BellCountdownState(
    val phase: BellPhase,
    val title: String,
    val subtitle: String,
    val subject: String,
    val nextSubject: String?,
    val room: String,
    val lessonNumber: Int,
    val startTime: String,
    val endTime: String,
    val totalSeconds: Int,
    val remainingSeconds: Int,
    val remainingMinutes: Int,
    val progress: Float,
    val isWindowGap: Boolean,
    val liveChipTitle: String,
    val liveChipSubtitle: String
)

data class BackpackChecklistItem(
    val itemKey: String,
    val lessonNumber: Int,
    val subject: String,
    val startTime: String,
    val endTime: String,
    val teacherName: String,
    val room: String,
    val homeworkText: String?,
    val isHomeworkDone: Boolean,
    val attachedFilesCount: Int,
    val hasUncompletedCdz: Boolean,
    val uncompletedCdzCount: Int,
    val noteText: String,
    val hasNotePhoto: Boolean,
    val isControlWork: Boolean,
    val isReplaced: Boolean
)

data class LessonSearchMatch(
    val lesson: LessonScheduleItem,
    val matchedFields: List<String>,
    val noteText: String
)

data class DayWorkloadSummary(
    val totalLessons: Int,
    val controlWorksCount: Int,
    val breaksCount: Int,
    val totalBreakMinutes: Int,
    val windowGapsCount: Int,
    val windowMinutes: Int,
    val marksCount: Int,
    val marksLabels: List<String>,
    val spanMinutes: Int
)

data class WeekWorkloadSummary(
    val schoolDaysCount: Int,
    val totalLessons: Int,
    val controlWorksCount: Int,
    val windowGapsCount: Int,
    val marksCount: Int,
    val heaviestDayDate: String?,
    val heaviestDayLessons: Int
)

/**
 * Pure, unit-testable schedule smart helpers for ScheduleScreen:
 * 1) "До звонка" live bell/break countdown
 * 2) Backpack checklist aggregation & text formatting
 * 3) Multi-field schedule search across week
 * 4) Daily & weekly workload analytics
 */
object ScheduleSmartHelper {

    private const val WINDOW_GAP_THRESHOLD_MIN = 30
    private const val BEFORE_FIRST_MAX_SECONDS = 3 * 3600

    fun parseLocalTime(raw: String?): LocalTime? {
        if (raw.isNullOrBlank()) return null
        val clean = raw.trim().substringBefore(" ").trim()
        val parts = clean.split(":")
        if (parts.size < 2) return null
        val hour = parts[0].trim().toIntOrNull() ?: return null
        val minute = parts[1].trim().take(2).toIntOrNull() ?: return null
        val second = parts.getOrNull(2)?.trim()?.take(2)?.toIntOrNull() ?: 0
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        return LocalTime.of(hour, minute, second)
    }

    fun formatDurationMmSs(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val hours = safe / 3600
        val mins = (safe % 3600) / 60
        val secs = safe % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun formatMinutesShort(minutes: Int): String {
        val safe = minutes.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return when {
            h > 0 && m > 0 -> "$h ч $m мин"
            h > 0 -> "$h ч"
            else -> "$m мин"
        }
    }

    fun isLessonOngoing(
        lesson: LessonScheduleItem,
        nowTime: LocalTime = LocalTime.now()
    ): Boolean {
        if (lesson.isCanceled) return false
        val start = parseLocalTime(lesson.startTime) ?: return false
        val end = parseLocalTime(lesson.endTime) ?: return false
        val nowSec = nowTime.toSecondOfDay()
        return nowSec in start.toSecondOfDay() until end.toSecondOfDay()
    }

    fun computeBellCountdown(
        rawLessons: List<LessonScheduleItem>,
        nowTime: LocalTime = LocalTime.now(),
        showRoom: Boolean = true,
        liveLessonStatus: LiveLessonStatus? = null
    ): BellCountdownState? {
        data class TimedLesson(
            val item: LessonScheduleItem,
            val start: LocalTime,
            val end: LocalTime,
            val startSec: Int,
            val endSec: Int
        )

        val timed = rawLessons
            .asSequence()
            .filter { !it.isCanceled }
            .mapNotNull { lesson ->
                val s = parseLocalTime(lesson.startTime) ?: return@mapNotNull null
                val e = parseLocalTime(lesson.endTime) ?: return@mapNotNull null
                val sSec = s.toSecondOfDay()
                val eSec = e.toSecondOfDay()
                if (eSec <= sSec) return@mapNotNull null
                TimedLesson(lesson, s, e, sSec, eSec)
            }
            .sortedWith(compareBy<TimedLesson> { it.startSec }.thenBy { it.item.lessonNumber })
            .toList()

        if (timed.isEmpty()) {
            if (liveLessonStatus != null) {
                val isBreak = liveLessonStatus.title.startsWith("Перемена", ignoreCase = true)
                val total = liveLessonStatus.totalSeconds.coerceAtLeast(1)
                val rem = liveLessonStatus.remainingSeconds.coerceAtLeast(1)
                val progress = ((total - rem).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                return BellCountdownState(
                    phase = if (isBreak) BellPhase.BREAK else BellPhase.IN_LESSON,
                    title = liveLessonStatus.title,
                    subtitle = liveLessonStatus.subtitle,
                    subject = liveLessonStatus.title,
                    nextSubject = null,
                    room = "",
                    lessonNumber = 0,
                    startTime = "",
                    endTime = "",
                    totalSeconds = total,
                    remainingSeconds = rem,
                    remainingMinutes = ((rem + 59) / 60).coerceAtLeast(1),
                    progress = progress,
                    isWindowGap = false,
                    liveChipTitle = liveLessonStatus.title,
                    liveChipSubtitle = liveLessonStatus.subtitle
                )
            }
            return null
        }

        val nowSec = nowTime.toSecondOfDay()

        // 1. Active ongoing lesson
        val ongoingIndex = timed.indexOfFirst { nowSec in it.startSec until it.endSec }
        if (ongoingIndex >= 0) {
            val current = timed[ongoingIndex]
            val next = timed.getOrNull(ongoingIndex + 1)
            val total = (current.endSec - current.startSec).coerceAtLeast(60)
            val rem = (current.endSec - nowSec).coerceAtLeast(1)
            val remMin = ((rem + 59) / 60).coerceAtLeast(1)
            val progress = ((nowSec - current.startSec).toFloat() / total.toFloat()).coerceIn(0f, 1f)
            val cleanRoom = cleanRoomName(current.item.room)
            val roomSuffix = if (showRoom && cleanRoom.isNotBlank()) " • $cleanRoom" else ""
            val numPrefix = if (current.item.lessonNumber > 0) "${current.item.lessonNumber}. " else ""
            val title = "$numPrefix${current.item.subject.ifBlank { "Урок" }}"
            val subtitle = buildString {
                append("${current.item.startTime}–${current.item.endTime}")
                append(roomSuffix)
                if (next != null) {
                    append(" • далее: ${next.item.subject}")
                }
            }
            return BellCountdownState(
                phase = BellPhase.IN_LESSON,
                title = title,
                subtitle = subtitle,
                subject = current.item.subject,
                nextSubject = next?.item?.subject,
                room = cleanRoom,
                lessonNumber = current.item.lessonNumber,
                startTime = current.item.startTime,
                endTime = current.item.endTime,
                totalSeconds = total,
                remainingSeconds = rem,
                remainingMinutes = remMin,
                progress = progress,
                isWindowGap = false,
                liveChipTitle = title,
                liveChipSubtitle = "До конца урока: $remMin мин$roomSuffix"
            )
        }

        // 2. Break or window gap between consecutive lessons
        var prevEndSec = timed[0].endSec
        for (i in 1 until timed.size) {
            val next = timed[i]
            if (next.startSec > prevEndSec && nowSec in prevEndSec until next.startSec) {
                val total = (next.startSec - prevEndSec).coerceAtLeast(60)
                val rem = (next.startSec - nowSec).coerceAtLeast(1)
                val remMin = ((rem + 59) / 60).coerceAtLeast(1)
                val progress = ((nowSec - prevEndSec).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                val isWindowGap = (total / 60) > WINDOW_GAP_THRESHOLD_MIN
                val cleanRoom = cleanRoomName(next.item.room)
                val roomSuffix = if (showRoom && cleanRoom.isNotBlank()) " • $cleanRoom" else ""
                val phaseLabel = if (isWindowGap) "Окно" else "Перемена"
                val nextNumPrefix = if (next.item.lessonNumber > 0) "${next.item.lessonNumber}. " else ""
                val title = "$phaseLabel • далее: $nextNumPrefix${next.item.subject.ifBlank { "Урок" }}"
                val subtitle = "Начало в ${next.item.startTime}$roomSuffix"
                return BellCountdownState(
                    phase = BellPhase.BREAK,
                    title = title,
                    subtitle = subtitle,
                    subject = next.item.subject,
                    nextSubject = next.item.subject,
                    room = cleanRoom,
                    lessonNumber = next.item.lessonNumber,
                    startTime = next.item.startTime,
                    endTime = next.item.endTime,
                    totalSeconds = total,
                    remainingSeconds = rem,
                    remainingMinutes = remMin,
                    progress = progress,
                    isWindowGap = isWindowGap,
                    liveChipTitle = "$phaseLabel • ${next.item.subject}",
                    liveChipSubtitle = "Через $remMin мин (${next.item.startTime})$roomSuffix"
                )
            }
            if (next.endSec > prevEndSec) {
                prevEndSec = next.endSec
            }
        }

        // 3. Before the first lesson (up to 3 hours before start)
        val first = timed.first()
        if (nowSec < first.startSec) {
            val rem = (first.startSec - nowSec).coerceAtLeast(1)
            if (rem <= BEFORE_FIRST_MAX_SECONDS) {
                val remMin = ((rem + 59) / 60).coerceAtLeast(1)
                val windowSeconds = 3600f
                val progress = (1f - (rem.toFloat() / windowSeconds)).coerceIn(0.05f, 1f)
                val cleanRoom = cleanRoomName(first.item.room)
                val roomSuffix = if (showRoom && cleanRoom.isNotBlank()) " • $cleanRoom" else ""
                val numPrefix = if (first.item.lessonNumber > 0) "${first.item.lessonNumber}-й урок: " else "Первый урок: "
                return BellCountdownState(
                    phase = BellPhase.BEFORE_FIRST,
                    title = "$numPrefix${first.item.subject.ifBlank { "Урок" }}",
                    subtitle = "Начало в ${first.item.startTime}$roomSuffix",
                    subject = first.item.subject,
                    nextSubject = first.item.subject,
                    room = cleanRoom,
                    lessonNumber = first.item.lessonNumber,
                    startTime = first.item.startTime,
                    endTime = first.item.endTime,
                    totalSeconds = rem.coerceAtLeast(60),
                    remainingSeconds = rem,
                    remainingMinutes = remMin,
                    progress = progress,
                    isWindowGap = false,
                    liveChipTitle = "Скоро: ${first.item.subject}",
                    liveChipSubtitle = "Начало в ${first.item.startTime} (через ${formatMinutesShort(remMin)})"
                )
            }
        }

        return null
    }

    fun buildBackpackChecklistKey(lesson: LessonScheduleItem): String {
        val subj = lesson.subject.trim().lowercase(Locale.ROOT)
        val start = lesson.startTime.trim()
        return "${lesson.lessonNumber}|$subj|$start"
    }

    fun matchHomeworkForLesson(
        lesson: LessonScheduleItem,
        dateStr: String,
        homeworkList: List<HomeworkItem>
    ): List<HomeworkItem> {
        if (homeworkList.isEmpty()) return emptyList()
        val cleanDate = normalizeIsoDate(dateStr.ifBlank { lesson.date })
        val lessonIds = buildSet {
            extractNumericLessonId(lesson.id)?.let { add(it) }
            lesson.mergedLessons.orEmpty().forEach { part ->
                extractNumericLessonId(part.id)?.let { add(it) }
            }
        }
        val lessonSubject = lesson.subject.trim()

        return homeworkList.filter { hw ->
            val idMatched = hw.lessonId != null && hw.lessonId > 0L && hw.lessonId in lessonIds
            if (idMatched) return@filter true

            if (lessonSubject.isBlank() || !hw.subject.trim().equals(lessonSubject, ignoreCase = true)) {
                return@filter false
            }
            if (cleanDate.isBlank()) return@filter false

            val hwDates = listOf(hw.rawTargetDate, hw.rawDueDate, hw.targetDate, hw.dueDate)
                .map { normalizeIsoDate(it) }
                .filter { it.isNotBlank() }
            cleanDate in hwDates
        }
    }

    fun buildBackpackChecklist(
        lessons: List<LessonScheduleItem>,
        dateStr: String,
        homeworkList: List<HomeworkItem>,
        noteProvider: (LessonScheduleItem) -> Pair<String, String> = { "" to "" }
    ): List<BackpackChecklistItem> {
        return lessons
            .filter { !it.isCanceled && it.subject.isNotBlank() }
            .map { lesson ->
                val matchedHws = matchHomeworkForLesson(lesson, dateStr, homeworkList)
                val hwDescriptions = buildList {
                    matchedHws.forEach { hw ->
                        val desc = hw.description.trim()
                        if (desc.isNotBlank()) add(desc)
                    }
                    if (isEmpty()) {
                        val fallback = lesson.homework?.trim().orEmpty()
                        if (fallback.isNotBlank()) add(fallback)
                    }
                }.distinctBy { it.lowercase(Locale.ROOT) }

                val homeworkText = hwDescriptions.joinToString("\n").ifBlank { null }
                val isHomeworkDone = matchedHws.isNotEmpty() && matchedHws.all { it.isDone }

                val fileKeys = linkedSetOf<String>()
                lesson.fileMaterials.forEach { mat ->
                    fileKeys.add("f|${mat.title.trim().lowercase(Locale.ROOT)}|${mat.url.orEmpty()}")
                }
                matchedHws.forEach { hw ->
                    hw.teacherFiles.forEach { mat ->
                        fileKeys.add("f|${mat.title.trim().lowercase(Locale.ROOT)}|${mat.url.orEmpty()}")
                    }
                    hw.attachments.forEach { att ->
                        fileKeys.add("a|${att.name.trim().lowercase(Locale.ROOT)}|${att.url}")
                    }
                }
                val studentWorkFiles = lesson.studentWork?.files?.size ?: 0
                val attachedFilesCount = fileKeys.size + studentWorkFiles

                val uncompletedTests = linkedSetOf<String>()
                if (!isHomeworkDone) {
                    lesson.testMaterials.filter { !it.isDone }.forEach { mat ->
                        uncompletedTests.add("t|${mat.title.trim().lowercase(Locale.ROOT)}|${mat.url.orEmpty()}")
                    }
                }
                matchedHws.filter { !it.isDone }.forEach { hw ->
                    val undoneHwTests = hw.testMaterials.filter { !it.isDone }
                    if (undoneHwTests.isNotEmpty()) {
                        undoneHwTests.forEach { mat ->
                            uncompletedTests.add("t|${mat.title.trim().lowercase(Locale.ROOT)}|${mat.url.orEmpty()}")
                        }
                    } else if ((hw.hasDigitalTest || !hw.digitalTestUrl.isNullOrBlank()) && uncompletedTests.isEmpty()) {
                        uncompletedTests.add("hw_cdz|${hw.id.ifBlank { hw.subject }}")
                    }
                }

                val notePair = noteProvider(lesson)
                val cleanTeacher = lesson.teacherName.trim()
                    .takeIf { it.isNotBlank() && !it.equals("Учитель", ignoreCase = true) }
                    .orEmpty()

                BackpackChecklistItem(
                    itemKey = buildBackpackChecklistKey(lesson),
                    lessonNumber = lesson.lessonNumber,
                    subject = lesson.subject.trim(),
                    startTime = lesson.startTime.trim(),
                    endTime = lesson.endTime.trim(),
                    teacherName = cleanTeacher,
                    room = cleanRoomName(lesson.room),
                    homeworkText = homeworkText,
                    isHomeworkDone = isHomeworkDone,
                    attachedFilesCount = attachedFilesCount,
                    hasUncompletedCdz = uncompletedTests.isNotEmpty(),
                    uncompletedCdzCount = uncompletedTests.size,
                    noteText = notePair.first.trim(),
                    hasNotePhoto = notePair.second.isNotBlank(),
                    isControlWork = isControlOrTestWork(lesson),
                    isReplaced = lesson.isReplaced
                )
            }
    }

    fun formatBackpackChecklistAsText(
        dayTitle: String,
        dateStr: String,
        items: List<BackpackChecklistItem>,
        checkedKeys: Set<String>
    ): String = buildString {
        val header = dayTitle.ifBlank { dateStr }
        val checkedCount = items.count { it.itemKey in checkedKeys }
        appendLine("🎒 Портфель: $header ($checkedCount/${items.size})")
        if (items.isEmpty()) {
            appendLine("На этот день уроков нет")
        } else {
            items.forEach { item ->
                val mark = if (item.itemKey in checkedKeys) "[x]" else "[ ]"
                val num = if (item.lessonNumber > 0) "${item.lessonNumber}. " else ""
                val meta = buildList {
                    if (item.startTime.isNotBlank()) add(item.startTime)
                    if (item.room.isNotBlank()) add(item.room)
                    if (item.isControlWork) add("КР/СР")
                    if (item.hasUncompletedCdz) add("ЦДЗ!")
                    if (item.attachedFilesCount > 0) add("файлы: ${item.attachedFilesCount}")
                }.joinToString(", ")
                val metaSuffix = if (meta.isNotBlank()) " ($meta)" else ""
                appendLine("$mark $num${item.subject}$metaSuffix")
                if (!item.homeworkText.isNullOrBlank()) {
                    val doneSuffix = if (item.isHomeworkDone) " [выполнено]" else ""
                    appendLine("   ДЗ: ${item.homeworkText.replace("\n", " ")}$doneSuffix")
                }
                if (item.noteText.isNotBlank()) {
                    appendLine("   Заметка: ${item.noteText.replace("\n", " ")}")
                }
            }
        }
        appendLine()
        append("VibeДневник")
    }.trimEnd()

    fun matchLessonSearch(
        lesson: LessonScheduleItem,
        query: String,
        noteText: String = ""
    ): LessonSearchMatch? {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) {
            return LessonSearchMatch(lesson = lesson, matchedFields = emptyList(), noteText = noteText)
        }

        val teachers = buildList {
            if (lesson.teacherName.isNotBlank()) add(lesson.teacherName)
            lesson.mergedLessons.orEmpty().forEach { if (it.teacherName.isNotBlank()) add(it.teacherName) }
        }
        val topics = buildList {
            if (!lesson.topic.isNullOrBlank()) add(lesson.topic)
            lesson.mergedLessons.orEmpty().forEach { if (!it.topic.isNullOrBlank()) add(it.topic) }
        }
        val rooms = buildList {
            if (lesson.room.isNotBlank()) add(lesson.room)
            lesson.mergedLessons.orEmpty().forEach { if (it.room.isNotBlank()) add(it.room) }
        }

        val matchedFields = buildList {
            if (lesson.subject.lowercase(Locale.ROOT).contains(q)) add("Предмет")
            if (teachers.any { it.lowercase(Locale.ROOT).contains(q) }) add("Учитель")
            if (topics.any { it.lowercase(Locale.ROOT).contains(q) }) add("Тема")
            if (noteText.isNotBlank() && noteText.lowercase(Locale.ROOT).contains(q)) add("Заметка")
            if (rooms.any { it.lowercase(Locale.ROOT).contains(q) }) add("Кабинет")
        }

        return if (matchedFields.isNotEmpty()) {
            LessonSearchMatch(lesson = lesson, matchedFields = matchedFields, noteText = noteText)
        } else {
            null
        }
    }

    fun findMatchingDaysInWeek(
        weekDates: List<String>,
        lessonsByDate: Map<String, List<LessonScheduleItem>>,
        query: String,
        noteTextProvider: (LessonScheduleItem, String) -> String = { _, _ -> "" }
    ): Map<String, Int> {
        if (query.isBlank()) return emptyMap()
        val result = linkedMapOf<String, Int>()
        weekDates.forEach { dateStr ->
            val dayLessons = lessonsByDate[dateStr].orEmpty()
            val count = dayLessons.count { lesson ->
                val note = noteTextProvider(lesson, dateStr)
                matchLessonSearch(lesson, query, note) != null
            }
            if (count > 0) {
                result[dateStr] = count
            }
        }
        return result
    }

    fun isControlOrTestWork(lesson: LessonScheduleItem): Boolean {
        if (lesson.isControlWork) return true
        val form = lesson.lessonFormName.orEmpty().lowercase(Locale.ROOT)
        val markForm = lesson.markControlForm.orEmpty().lowercase(Locale.ROOT)
        val keywords = listOf(
            "контрольн",
            "самостоятельн",
            "проверочн",
            "тест",
            "зачет",
            "зачёт",
            "диктант",
            "срез",
            "экзамен"
        )
        if (keywords.any { form.contains(it) }) return true
        if (listOf("контрольн", "самостоятельн", "проверочн").any { markForm.contains(it) }) return true
        return lesson.mergedLessons.orEmpty().any { part ->
            part.isControlWork || keywords.any { part.lessonFormName.orEmpty().lowercase(Locale.ROOT).contains(it) }
        }
    }

    fun extractLessonMarksLabels(lesson: LessonScheduleItem): List<String> {
        if (lesson.marks.isNotEmpty()) {
            return lesson.marks.map { m ->
                val isPt = m.isPoint || m.rawValue.endsWith(".") || m.rawValue == "."
                when {
                    m.rawValue.isNotBlank() -> m.rawValue
                    isPt -> if (m.value > 0) "${m.value}." else "•"
                    else -> "${m.value}"
                }
            }
        }
        val hasMark = lesson.mark != null || lesson.isPoint || !lesson.rawMark.isNullOrBlank()
        if (!hasMark) return emptyList()
        val isPt = lesson.isPoint || lesson.rawMark?.endsWith(".") == true || lesson.rawMark == "."
        val label = when {
            !lesson.rawMark.isNullOrBlank() -> lesson.rawMark
            isPt -> if (lesson.mark != null) "${lesson.mark}." else "•"
            lesson.mark != null -> "${lesson.mark}"
            else -> "•"
        }
        return listOf(label)
    }

    fun computeDayWorkload(lessons: List<LessonScheduleItem>): DayWorkloadSummary {
        val active = lessons.filter { !it.isCanceled }
        val controlWorks = active.count { isControlOrTestWork(it) }
        val marks = lessons.flatMap { extractLessonMarksLabels(it) }

        val intervals = active.mapNotNull { l ->
            val s = parseLocalTime(l.startTime)?.let { it.hour * 60 + it.minute } ?: return@mapNotNull null
            val e = parseLocalTime(l.endTime)?.let { it.hour * 60 + it.minute } ?: return@mapNotNull null
            if (e > s) s to e else null
        }.sortedBy { it.first }

        var breaksCount = 0
        var totalBreakMinutes = 0
        var windowGapsCount = 0
        var windowMinutes = 0

        if (intervals.isNotEmpty()) {
            var runningMaxEnd = intervals[0].second
            for (i in 1 until intervals.size) {
                val nextStart = intervals[i].first
                val nextEnd = intervals[i].second
                val gap = nextStart - runningMaxEnd
                if (gap > 0) {
                    if (gap > WINDOW_GAP_THRESHOLD_MIN) {
                        windowGapsCount++
                        windowMinutes += gap
                    } else {
                        breaksCount++
                        totalBreakMinutes += gap
                    }
                }
                if (nextEnd > runningMaxEnd) {
                    runningMaxEnd = nextEnd
                }
            }
        }

        val spanMinutes = if (intervals.isNotEmpty()) {
            (intervals.maxOf { it.second } - intervals.minOf { it.first }).coerceAtLeast(0)
        } else 0

        return DayWorkloadSummary(
            totalLessons = active.size,
            controlWorksCount = controlWorks,
            breaksCount = breaksCount,
            totalBreakMinutes = totalBreakMinutes,
            windowGapsCount = windowGapsCount,
            windowMinutes = windowMinutes,
            marksCount = marks.size,
            marksLabels = marks,
            spanMinutes = spanMinutes
        )
    }

    fun computeWeekWorkload(
        weekDates: List<String>,
        lessonsByDate: Map<String, List<LessonScheduleItem>>
    ): WeekWorkloadSummary {
        var schoolDays = 0
        var totalLessons = 0
        var totalControlWorks = 0
        var totalWindows = 0
        var totalMarks = 0
        var heaviestDate: String? = null
        var heaviestLessons = 0

        weekDates.forEach { date ->
            val dayLessons = lessonsByDate[date].orEmpty()
            val summary = computeDayWorkload(dayLessons)
            if (summary.totalLessons > 0) {
                schoolDays++
            }
            totalLessons += summary.totalLessons
            totalControlWorks += summary.controlWorksCount
            totalWindows += summary.windowGapsCount
            totalMarks += summary.marksCount
            if (summary.totalLessons > heaviestLessons) {
                heaviestLessons = summary.totalLessons
                heaviestDate = date
            }
        }

        return WeekWorkloadSummary(
            schoolDaysCount = schoolDays,
            totalLessons = totalLessons,
            controlWorksCount = totalControlWorks,
            windowGapsCount = totalWindows,
            marksCount = totalMarks,
            heaviestDayDate = heaviestDate,
            heaviestDayLessons = heaviestLessons
        )
    }

    private fun extractNumericLessonId(rawId: String): Long? =
        rawId.replace("ev_", "").substringBefore("_").trim().toLongOrNull()

    private fun normalizeIsoDate(raw: String?): String =
        raw?.substringBefore("T")?.substringBefore(" ")?.trim().orEmpty()

    private fun cleanRoomName(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed == "—") "" else trimmed
    }
}

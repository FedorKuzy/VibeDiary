package ru.mesh.expressive.util

import android.content.Context
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.data.model.VacationPeriodInfo
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

enum class CountdownKind {
    VACATION,
    OGE,
    EGE,
    SUMMER
}

data class MilestoneCountdown(
    val kind: CountdownKind,
    val title: String,
    val subtitle: String,
    val targetDateIso: String,
    val daysLeft: Int,
    val isOngoing: Boolean = false,
    val schoolDaysLeft: Int? = null
)

data class StaleSubjectInfo(
    val subject: String,
    val daysSinceLastMark: Int,
    val lastMarkDateIso: String?
)

data class MarkPriceDeltas(
    val currentAverage: Double,
    val delta5: Double,
    val delta4: Double,
    val delta3: Double,
    val delta2: Double
) {
    fun formatDelta(delta: Double): String {
        val rounded = if (abs(delta) < 0.005) 0.0 else delta
        val sign = if (rounded >= 0.0) "+" else ""
        return String.format(Locale.US, "%s%.2f", sign, rounded)
    }

    fun formatCompact(): String =
        "5:${formatDelta(delta5)} · 4:${formatDelta(delta4)} · 3:${formatDelta(delta3)} · 2:${formatDelta(delta2)}"
}

data class SchoolDayProgress(
    val totalLessons: Int,
    val completedLessons: Int,
    val remainingLessons: Int,
    val currentLesson: LessonScheduleItem?,
    val nextLesson: LessonScheduleItem?,
    val fraction: Float,
    val lastLessonEndTime: String?,
    val summaryText: String
)

object StudentToolsHelper {

    private val GRADE_REGEX = Regex("\\b(1[01]|[1-9])\\b")
    private val TIME_HH_MM_REGEX = Regex("(\\d{1,2}):(\\d{2})")

    fun parseIsoDate(raw: String?): LocalDate? {
        val clean = raw?.substringBefore("T")?.trim().orEmpty()
        if (clean.length != 10) return null
        return runCatching { LocalDate.parse(clean) }.getOrNull()
    }

    fun extractGradeNumber(className: String?): Int? {
        val clean = className?.trim().orEmpty()
        if (clean.isBlank()) return null
        val match = GRADE_REGEX.find(clean) ?: Regex("^(\\d{1,2})").find(clean)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..11 }
    }

    fun formatDaysRu(days: Int): String {
        val n = abs(days)
        val mod100 = n % 100
        val mod10 = n % 10
        val word = when {
            mod100 in 11..14 -> "дней"
            mod10 == 1 -> "день"
            mod10 in 2..4 -> "дня"
            else -> "дней"
        }
        return "$days $word"
    }

    /**
     * #8: Калькулятор реальных учебных дней в полуинтервале [today, target):
     * вычитает субботы, воскресенья и все периоды каникул.
     */
    fun countRemainingSchoolDays(
        today: LocalDate,
        target: LocalDate,
        vacations: List<VacationPeriodInfo> = emptyList()
    ): Int {
        if (!target.isAfter(today)) return 0
        val vacationRanges = vacations.mapNotNull { vac ->
            val start = parseIsoDate(vac.startDate) ?: return@mapNotNull null
            val end = parseIsoDate(vac.endDate) ?: return@mapNotNull null
            if (end.isBefore(start)) null else start to end
        }
        var schoolDays = 0
        var cursor = today
        while (cursor.isBefore(target)) {
            val dow = cursor.dayOfWeek
            val isWeekend = dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY
            if (!isWeekend) {
                val inVacation = vacationRanges.any { (start, end) ->
                    !cursor.isBefore(start) && !cursor.isAfter(end)
                }
                if (!inVacation) {
                    schoolDays++
                }
            }
            cursor = cursor.plusDays(1)
        }
        return schoolDays
    }

    /**
     * Alias for [computeUpcomingCountdowns].
     */
    fun buildCountdowns(
        todayIso: String,
        className: String = "",
        vacations: List<VacationPeriodInfo> = emptyList()
    ): List<MilestoneCountdown> = computeUpcomingCountdowns(
        todayIso = todayIso,
        className = className,
        vacations = vacations
    )

    /**
     * #18 + #8: Обратный отсчёт до каникул, ОГЭ/ЕГЭ и лета с реальным числом учебных дней.
     */
    fun computeUpcomingCountdowns(
        todayIso: String,
        className: String = "",
        vacations: List<VacationPeriodInfo> = emptyList()
    ): List<MilestoneCountdown> {
        val today = parseIsoDate(todayIso) ?: return emptyList()
        val result = mutableListOf<MilestoneCountdown>()

        // 1. Ближайшие или текущие каникулы из МЭШ
        val ongoingVac = vacations.firstOrNull { vac ->
            val start = parseIsoDate(vac.startDate)
            val end = parseIsoDate(vac.endDate)
            start != null && end != null && !today.isBefore(start) && !today.isAfter(end)
        }
        if (ongoingVac != null) {
            val end = parseIsoDate(ongoingVac.endDate)!!
            val left = ChronoUnit.DAYS.between(today, end).toInt().coerceAtLeast(0)
            result += MilestoneCountdown(
                kind = CountdownKind.VACATION,
                title = ongoingVac.title.ifBlank { "Каникулы" },
                subtitle = if (left == 0) "Последний день каникул" else "Идут сейчас · ещё ${formatDaysRu(left)}",
                targetDateIso = ongoingVac.endDate.substringBefore("T"),
                daysLeft = left,
                isOngoing = true,
                schoolDaysLeft = 0
            )
        } else {
            val nextVac = vacations
                .mapNotNull { vac ->
                    val start = parseIsoDate(vac.startDate) ?: return@mapNotNull null
                    if (start.isAfter(today)) vac to start else null
                }
                .minByOrNull { it.second }
            if (nextVac != null) {
                val (vac, start) = nextVac
                val days = ChronoUnit.DAYS.between(today, start).toInt()
                val schoolDays = countRemainingSchoolDays(today, start, vacations)
                result += MilestoneCountdown(
                    kind = CountdownKind.VACATION,
                    title = vac.title.ifBlank { "Ближайшие каникулы" },
                    subtitle = "$days дн. · $schoolDays учебн. дн.",
                    targetDateIso = vac.startDate.substringBefore("T"),
                    daysLeft = days,
                    schoolDaysLeft = schoolDays
                )
            }
        }

        // Учебный год: сентябрь..декабрь -> выпуск в мае следующего года; январь..август -> в текущем году
        val examYear = if (today.monthValue >= 9) today.year + 1 else today.year
        val grade = extractGradeNumber(className)

        // 2. ОГЭ (9 класс) или ЕГЭ (11 класс)
        if (grade == 9) {
            val ogeDate = LocalDate.of(examYear, 5, 21)
            val days = ChronoUnit.DAYS.between(today, ogeDate).toInt()
            if (days >= 0) {
                val schoolDays = countRemainingSchoolDays(today, ogeDate, vacations)
                result += MilestoneCountdown(
                    kind = CountdownKind.OGE,
                    title = "До ОГЭ $examYear",
                    subtitle = "$days дн. · $schoolDays учебн. дн. · 21 мая",
                    targetDateIso = ogeDate.toString(),
                    daysLeft = days,
                    schoolDaysLeft = schoolDays
                )
            }
        } else if (grade == 11) {
            val egeDate = LocalDate.of(examYear, 5, 23)
            val days = ChronoUnit.DAYS.between(today, egeDate).toInt()
            if (days >= 0) {
                val schoolDays = countRemainingSchoolDays(today, egeDate, vacations)
                result += MilestoneCountdown(
                    kind = CountdownKind.EGE,
                    title = "До ЕГЭ $examYear",
                    subtitle = "$days дн. · $schoolDays учебн. дн. · 23 мая",
                    targetDateIso = egeDate.toString(),
                    daysLeft = days,
                    schoolDaysLeft = schoolDays
                )
            }
        }

        // 3. Летние каникулы (если нет активных/ближайших каникул или как второй ориентир)
        val summerDate = LocalDate.of(examYear, 6, 1)
        val daysToSummer = ChronoUnit.DAYS.between(today, summerDate).toInt()
        if (daysToSummer > 0 && result.none { it.kind == CountdownKind.VACATION && it.targetDateIso == summerDate.toString() }) {
            val schoolDays = countRemainingSchoolDays(today, summerDate, vacations)
            result += MilestoneCountdown(
                kind = CountdownKind.SUMMER,
                title = "До летних каникул",
                subtitle = "$daysToSummer дн. · $schoolDays учебн. дн.",
                targetDateIso = summerDate.toString(),
                daysLeft = daysToSummer,
                schoolDaysLeft = schoolDays
            )
        }

        return result.sortedWith(compareByDescending<MilestoneCountdown> { it.isOngoing }.thenBy { it.daysLeft })
    }

    /**
     * #2: Сколько дней прошло с последней оценки по предмету (для бейджа "Давно не спрашивали 14+ дн.").
     */
    fun computeDaysSinceLastMark(subject: SubjectSummary, todayIso: String): Int? {
        val today = parseIsoDate(todayIso) ?: return null
        val latestDate = subject.marks
            .mapNotNull { m ->
                parseIsoDate(m.date) ?: parseIsoDate(m.createdAt)
            }
            .maxOrNull() ?: return null
        return ChronoUnit.DAYS.between(latestDate, today).toInt().coerceAtLeast(0)
    }

    fun isSubjectStale14Days(
        subject: SubjectSummary,
        todayIso: String,
        thresholdDays: Int = 14
    ): Boolean {
        val days = computeDaysSinceLastMark(subject, todayIso) ?: return false
        return days >= thresholdDays
    }

    fun findStaleSubjects(
        subjects: List<SubjectSummary>,
        todayIso: String,
        thresholdDays: Int = 14
    ): List<StaleSubjectInfo> {
        val today = parseIsoDate(todayIso) ?: return emptyList()
        return subjects.mapNotNull { subj ->
            val latestDate = subj.marks
                .mapNotNull { m -> parseIsoDate(m.date) ?: parseIsoDate(m.createdAt) }
                .maxOrNull() ?: return@mapNotNull null
            val days = ChronoUnit.DAYS.between(latestDate, today).toInt()
            if (days >= thresholdDays) {
                StaleSubjectInfo(
                    subject = subj.subject,
                    daysSinceLastMark = days,
                    lastMarkDateIso = latestDate.toString()
                )
            } else {
                null
            }
        }.sortedByDescending { it.daysSinceLastMark }
    }

    /**
     * #9: Цена одной оценки — точное изменение среднего балла при получении 5, 4, 3 или 2.
     */
    fun computeMarkPriceDeltas(
        marks: List<MarkItem>,
        showWeighted: Boolean = true,
        newMarkWeight: Double = 1.0
    ): MarkPriceDeltas? {
        val numericMarks = marks.filter { it.effectiveValue in 1..5 }
        if (numericMarks.isEmpty()) return null

        val safeNewWeight = if (showWeighted) newMarkWeight.coerceAtLeast(0.1) else 1.0
        var sumWeighted = 0.0
        var sumWeights = 0.0
        for (m in numericMarks) {
            val w = if (showWeighted) m.weight.coerceAtLeast(0.1) else 1.0
            sumWeighted += m.effectiveValue * w
            sumWeights += w
        }
        if (sumWeights <= 0.0) return null

        val currentAvg = sumWeighted / sumWeights
        fun deltaFor(grade: Int): Double {
            val nextAvg = (sumWeighted + grade * safeNewWeight) / (sumWeights + safeNewWeight)
            return nextAvg - currentAvg
        }

        return MarkPriceDeltas(
            currentAverage = currentAvg,
            delta5 = deltaFor(5),
            delta4 = deltaFor(4),
            delta3 = deltaFor(3),
            delta2 = deltaFor(2)
        )
    }

    /**
     * #4: Прогресс учебного дня (сколько уроков прошло / осталось, текущий урок, до какого часа).
     */
    fun parseMinutesOfDay(timeStr: String?): Int? {
        val m = TIME_HH_MM_REGEX.find(timeStr.orEmpty()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || min !in 0..59) return null
        return h * 60 + min
    }

    fun computeSchoolDayProgress(
        lessons: List<LessonScheduleItem>,
        nowMinutesOfDay: Int
    ): SchoolDayProgress? {
        val active = lessons
            .filterNot { it.isCanceled }
            .mapNotNull { lesson ->
                val start = parseMinutesOfDay(lesson.startTime) ?: return@mapNotNull null
                val end = parseMinutesOfDay(lesson.endTime) ?: (start + 45)
                Triple(lesson, start, end)
            }
            .sortedBy { it.second }

        if (active.isEmpty()) return null

        val total = active.size
        val completed = active.count { nowMinutesOfDay >= it.third }
        val current = active.firstOrNull { nowMinutesOfDay in it.second until it.third }?.first
        val next = active.firstOrNull { nowMinutesOfDay < it.second }?.first
        val remaining = (total - completed).coerceAtLeast(0)
        val lastEndStr = active.last().first.endTime.takeIf { it.isNotBlank() }

        val fraction = when {
            completed >= total -> 1f
            current != null -> {
                val curTriple = active.first { it.first === current }
                val dur = (curTriple.third - curTriple.second).coerceAtLeast(1)
                val curProgress = ((nowMinutesOfDay - curTriple.second).toFloat() / dur).coerceIn(0f, 1f)
                ((completed + curProgress) / total.toFloat()).coerceIn(0f, 1f)
            }
            else -> (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

        val summaryText = when {
            completed >= total -> "Учебный день завершён ($total/$total)"
            current != null -> {
                val curEnd = active.first { it.first === current }.third
                val leftMin = (curEnd - nowMinutesOfDay).coerceAtLeast(1)
                val endSuffix = lastEndStr?.let { " · до $it" }.orEmpty()
                "Сейчас: ${current.subject} (ещё $leftMin мин) · осталось $remaining из $total$endSuffix"
            }
            completed == 0 && next != null -> {
                val nextStart = active.first { it.first === next }.second
                val waitMin = (nextStart - nowMinutesOfDay).coerceAtLeast(1)
                val waitText = if (waitMin >= 60) "${waitMin / 60} ч ${waitMin % 60} мин" else "$waitMin мин"
                val endSuffix = lastEndStr?.let { " · до $it" }.orEmpty()
                "До 1-го урока ($waitText): ${next.subject} · всего $total$endSuffix"
            }
            next != null -> {
                val nextStart = active.first { it.first === next }.second
                val waitMin = (nextStart - nowMinutesOfDay).coerceAtLeast(1)
                val endSuffix = lastEndStr?.let { " · до $it" }.orEmpty()
                "Перемена ($waitMin мин) → ${next.subject} · осталось $remaining из $total$endSuffix"
            }
            else -> "Осталось $remaining из $total уроков"
        }

        return SchoolDayProgress(
            totalLessons = total,
            completedLessons = completed,
            remainingLessons = remaining,
            currentLesson = current,
            nextLesson = next,
            fraction = fraction,
            lastLessonEndTime = lastEndStr,
            summaryText = summaryText
        )
    }

    /**
     * #5: Форматированный текст ДЗ в 1 тап для отправки в Telegram / VK.
     */
    fun formatHomeworkShareText(
        dateLabel: String,
        items: List<HomeworkItem>,
        includeCompleted: Boolean = false
    ): String {
        val filtered = if (includeCompleted) items else items.filterNot { it.isDone }
        if (filtered.isEmpty()) {
            return "📚 ДЗ ($dateLabel): заданий нет!"
        }
        return buildString {
            appendLine("📚 Домашка ($dateLabel):")
            appendLine()
            filtered.forEachIndexed { idx, hw ->
                val status = if (hw.isDone) "✅ " else ""
                val cdzTag = if (hw.hasDigitalTest || hw.testMaterials.isNotEmpty()) " [ЦДЗ]" else ""
                val desc = hw.description.trim().ifBlank { "Без описания" }
                appendLine("${idx + 1}. $status${hw.subject}$cdzTag — $desc")
            }
            appendLine()
            append("Отправлено из VibeДневник")
        }.trim()
    }

    /**
     * #8: Промпт для 3-минутного мини-теста (5 вопросов) в ИИ-чате.
     */
    fun buildMiniQuizPrompt(subject: String, topic: String): String {
        val cleanSubject = subject.trim().ifBlank { "Школьный предмет" }
        val cleanTopic = topic.trim()
        return buildString {
            append("Проведи для меня быстрый интерактивный мини-тест на 3 минуты (ровно 5 коротких вопросов) ")
            append("по предмету «$cleanSubject»")
            if (cleanTopic.isNotBlank()) {
                append(", тема: «$cleanTopic»")
            }
            append(". Задавай по одному вопросу за раз с 4 вариантами ответа (А, Б, В, Г) или кратким ответом, ")
            append("жди мой ответ, сразу коротко объясняй ошибки, а после 5-го вопроса выставь оценку от 2 до 5 и скажи, что повторить. ")
            append("Начни сразу с Вопроса 1!")
        }
    }

    /**
     * #7: Промпт для голосового конспекта урока в ИИ-чате.
     */
    fun buildVoiceLessonSummaryPrompt(
        subject: String,
        lessonTopic: String?,
        transcript: String
    ): String {
        val cleanSubject = subject.trim().ifBlank { "Урок" }
        val cleanTopic = lessonTopic?.trim().orEmpty()
        return buildString {
            append("Сделай аккуратный, структурированный конспект урока по предмету «$cleanSubject»")
            if (cleanTopic.isNotBlank()) {
                append(" (тема: «$cleanTopic»)")
            }
            appendLine(" на основе моей голосовой диктовки:")
            appendLine()
            appendLine("«${transcript.trim()}»")
            appendLine()
            append("Оформи: 1) Главная мысль (2-3 предложения), 2) Ключевые термины/формулы списком, 3) Что точно спросят на контрольной.")
        }
    }
}

/**
 * #6: Хранилище личных заметок к предмету/учителю (null-safe для JVM-тестов).
 */
object SubjectTeacherNotesStore {
    private const val PREFS_NAME = "vibe_subject_teacher_notes"
    private val inMemoryFallback = LinkedHashMap<String, String>()

    fun buildKey(subject: String, teacherName: String = ""): String {
        val subj = subject.trim().lowercase(Locale.ROOT)
        val teacher = teacherName.trim().lowercase(Locale.ROOT)
            .takeIf { it.isNotBlank() && it != "учитель" && it != "учитель предмета" }
            .orEmpty()
        return if (teacher.isNotBlank()) "$subj|$teacher" else subj
    }

    fun getNote(context: Context?, subject: String, teacherName: String = ""): String {
        val exactKey = buildKey(subject, teacherName)
        val subjectOnlyKey = buildKey(subject, "")
        if (context == null) {
            return inMemoryFallback[exactKey]
                ?: inMemoryFallback[subjectOnlyKey]
                ?: ""
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(exactKey, null)
            ?: prefs.getString(subjectOnlyKey, null)
            ?: ""
    }

    fun saveNote(context: Context?, subject: String, teacherName: String = "", note: String) {
        val key = buildKey(subject, teacherName)
        val trimmed = note.trim()
        if (context == null) {
            if (trimmed.isEmpty()) inMemoryFallback.remove(key) else inMemoryFallback[key] = trimmed
            return
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            if (trimmed.isEmpty()) remove(key) else putString(key, trimmed)
        }.apply()
    }

    fun getAllNotes(context: Context?): Map<String, String> {
        if (context == null) return LinkedHashMap(inMemoryFallback)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val result = LinkedHashMap<String, String>()
        prefs.all.forEach { (k, v) ->
            val str = v as? String
            if (!str.isNullOrBlank()) result[k] = str
        }
        return result
    }

    fun importAllNotes(context: Context?, notes: Map<String, String>) {
        if (context == null) {
            inMemoryFallback.clear()
            notes.forEach { (k, v) -> if (v.isNotBlank()) inMemoryFallback[k] = v }
            return
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        notes.forEach { (k, v) ->
            if (v.isNotBlank()) editor.putString(k, v)
        }
        editor.apply()
    }

    fun clearInMemoryForTests() {
        inMemoryFallback.clear()
    }
}

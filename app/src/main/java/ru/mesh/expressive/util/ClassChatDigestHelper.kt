package ru.mesh.expressive.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.mesh.expressive.data.local.SubjectCustomizationState
import ru.mesh.expressive.data.local.SubjectCustomizationStore
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.ui.components.rememberExpressiveHaptics
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.PillShape
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

/**
 * «Сводка на завтра для чата класса» (VibeДневник v5.3.0).
 *
 * Формирует чистое, компактное русскоязычное сообщение для Telegram / VK:
 * - Заголовок с днём недели в винительном падеже и датой
 * - Пронумерованные уроки со временем, кабинетом, заменами (`🔄 Замена`) и отменами (`❌ Отменён`)
 * - ДЗ по каждому предмету + пометка `[ЦДЗ]`
 * - Выделенный блок `⚠️ Контрольная / проверочная`
 */
object ClassChatDigestHelper {

    private val CONTROL_WORK_KEYWORDS = listOf(
        "контрольн",
        "проверочн",
        "самостоятельн",
        "диктант",
        "зачёт",
        "зачет",
        "административн",
        "диагностическ",
        "итоговая работа",
        "к/р",
        "с/р"
    )

    private val MONTHS_GENITIVE = arrayOf(
        "",
        "января",
        "февраля",
        "марта",
        "апреля",
        "мая",
        "июня",
        "июля",
        "августа",
        "сентября",
        "октября",
        "ноября",
        "декабря"
    )

    /**
     * Форматирует ISO-дату (например, `2026-12-26`) в заголовок
     * «пятницу, 26 декабря» (винительный падеж для конструкции «на ...»).
     */
    fun formatAccusativeDateHeader(dateIso: String): String {
        val clean = dateIso.trim().take(10)
        val parsed = runCatching { LocalDate.parse(clean) }.getOrNull() ?: return clean.ifBlank { "завтра" }
        val weekdayAccusative = when (parsed.dayOfWeek) {
            DayOfWeek.MONDAY -> "понедельник"
            DayOfWeek.TUESDAY -> "вторник"
            DayOfWeek.WEDNESDAY -> "среду"
            DayOfWeek.THURSDAY -> "четверг"
            DayOfWeek.FRIDAY -> "пятницу"
            DayOfWeek.SATURDAY -> "субботу"
            DayOfWeek.SUNDAY -> "воскресенье"
        }
        val monthName = MONTHS_GENITIVE.getOrElse(parsed.monthValue) { "" }
        return "$weekdayAccusative, ${parsed.dayOfMonth} $monthName".trim()
    }

    /**
     * Pure JVM-testable генератор сводки на завтра для чата класса.
     */
    fun buildTomorrowChatDigest(
        dateIso: String,
        lessons: List<LessonScheduleItem>,
        homeworks: List<HomeworkItem>,
        subjectCustomState: SubjectCustomizationState = SubjectCustomizationState()
    ): String {
        val targetDate = dateIso.trim().take(10)
        val headerDate = formatAccusativeDateHeader(targetDate)

        val visibleLessons = lessons
            .filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomState) }
            .sortedWith(
                compareBy<LessonScheduleItem> {
                    if (it.lessonNumber > 0) it.lessonNumber else Int.MAX_VALUE
                }.thenBy { it.startTime }
            )

        val matchedHomeworks = homeworks.filter { hw ->
            !SubjectCustomizationStore.isHidden(hw.subject, subjectCustomState) &&
                matchesDateOrUnspecified(hw, targetDate)
        }

        val controlWorkSubjects = LinkedHashSet<String>()
        val usedHomeworkIds = HashSet<String>()

        return buildString {
            appendLine("📅 Расписание и ДЗ на $headerDate")
            appendLine()

            if (visibleLessons.isEmpty()) {
                appendLine("Уроков не запланировано 🎉")
            } else {
                visibleLessons.forEachIndexed { idx, lesson ->
                    val displaySubject = SubjectCustomizationStore.formatDisplayName(lesson.subject, subjectCustomState)
                        .ifBlank { "Урок" }
                    val number = if (lesson.lessonNumber > 0) lesson.lessonNumber else idx + 1
                    val timePart = formatLessonTimeRange(lesson.startTime, lesson.endTime)
                    val roomClean = cleanRoom(lesson.room)

                    val subjectHwList = matchedHomeworks.filter { hw ->
                        subjectsMatch(hw.subject, lesson.subject) ||
                            (hw.subjectId > 0L && lesson.subjectId > 0L && hw.subjectId == lesson.subjectId)
                    }
                    subjectHwList.forEach { hw ->
                        if (hw.id.isNotBlank()) usedHomeworkIds.add(hw.id)
                    }

                    val isControl = detectControlWork(lesson, subjectHwList)
                    if (isControl && !lesson.isCanceled) {
                        controlWorkSubjects.add(displaySubject)
                    }

                    val hasCdz = detectCdz(lesson, subjectHwList)

                    val statusMarkers = buildList {
                        if (lesson.isCanceled) add("❌ Отменён")
                        else if (lesson.isReplaced) add("🔄 Замена")
                        if (isControl && !lesson.isCanceled) add("⚠️ Контрольная / проверочная")
                    }

                    val roomPart = if (roomClean.isNotBlank() && !lesson.isCanceled) " (каб. $roomClean)" else ""
                    val timePrefix = if (timePart.isNotBlank()) "$timePart • " else ""
                    val markersSuffix = if (statusMarkers.isNotEmpty()) " — ${statusMarkers.joinToString(" • ")}" else ""

                    appendLine("$number. $timePrefix$displaySubject$roomPart$markersSuffix")

                    if (!lesson.isCanceled) {
                        val hwTexts = collectConciseHomeworkTexts(lesson, subjectHwList)
                        if (hwTexts.isNotEmpty() || hasCdz) {
                            val cdzPrefix = if (hasCdz) "[ЦДЗ] " else ""
                            val body = if (hwTexts.isNotEmpty()) {
                                hwTexts.joinToString("; ")
                            } else {
                                "Цифровое домашнее задание"
                            }
                            appendLine("   📝 ДЗ: $cdzPrefix$body")
                        }
                    }
                }
            }

            // ДЗ по предметам, которых нет в списке уроков на этот день (на случай доп. заданий)
            val extraHomeworks = matchedHomeworks.filter { hw ->
                (hw.id.isBlank() || hw.id !in usedHomeworkIds) &&
                    visibleLessons.none { subjectsMatch(it.subject, hw.subject) } &&
                    (hw.description.isNotBlank() || hasHomeworkCdz(hw))
            }
            if (extraHomeworks.isNotEmpty()) {
                appendLine()
                appendLine("📚 Дополнительно по ДЗ:")
                extraHomeworks.forEach { hw ->
                    val subjName = SubjectCustomizationStore.formatDisplayName(hw.subject, subjectCustomState)
                        .ifBlank { hw.subject }
                    val cdzPrefix = if (hasHomeworkCdz(hw)) "[ЦДЗ] " else ""
                    val text = normalizeConciseText(hw.description).ifBlank { "Цифровое задание" }
                    if (containsControlKeyword(hw.description)) {
                        controlWorkSubjects.add(subjName)
                    }
                    appendLine("• $subjName: $cdzPrefix$text")
                }
            }

            if (controlWorkSubjects.isNotEmpty()) {
                appendLine()
                appendLine("⚠️ Контрольная / проверочная: ${controlWorkSubjects.joinToString(", ")}")
            }

            appendLine()
            append("— Собрано в VibeДневник")
        }
    }

    fun copyDigestToClipboard(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Сводка на завтра", text))
        Toast.makeText(context, "Сводка скопирована в буфер", Toast.LENGTH_SHORT).show()
    }

    fun shareDigestToChat(context: Context, text: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(sendIntent, "Отправить сводку в чат класса")
        runCatching { context.startActivity(chooser) }
            .onFailure {
                copyDigestToClipboard(context, text)
            }
    }

    private fun matchesDateOrUnspecified(hw: HomeworkItem, targetDateIso: String): Boolean {
        if (targetDateIso.isBlank()) return true
        val candidates = listOf(hw.targetDate, hw.rawTargetDate, hw.dueDate, hw.rawDueDate, hw.date)
            .map { it.trim().take(10) }
            .filter { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
        if (candidates.isEmpty()) return true
        return targetDateIso in candidates
    }

    private fun subjectsMatch(a: String, b: String): Boolean {
        val na = SubjectCustomizationStore.normalizeKey(a)
        val nb = SubjectCustomizationStore.normalizeKey(b)
        return na.isNotEmpty() && na == nb
    }

    private fun detectControlWork(
        lesson: LessonScheduleItem,
        homeworks: List<HomeworkItem>
    ): Boolean {
        if (lesson.isControlWork) return true
        if (containsControlKeyword(lesson.lessonFormName)) return true
        if (containsControlKeyword(lesson.topic)) return true
        if (containsControlKeyword(lesson.homework)) return true
        return homeworks.any { containsControlKeyword(it.description) || containsControlKeyword(it.type) }
    }

    private fun containsControlKeyword(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val low = raw.trim().lowercase(Locale.ROOT)
        return CONTROL_WORK_KEYWORDS.any { low.contains(it) }
    }

    private fun detectCdz(
        lesson: LessonScheduleItem,
        homeworks: List<HomeworkItem>
    ): Boolean {
        if (lesson.testMaterials.isNotEmpty()) return true
        return homeworks.any(::hasHomeworkCdz)
    }

    private fun hasHomeworkCdz(hw: HomeworkItem): Boolean =
        hw.hasDigitalTest ||
            !hw.digitalTestUrl.isNullOrBlank() ||
            hw.testMaterials.isNotEmpty() ||
            !hw.materialRefs.isNullOrEmpty()

    private fun collectConciseHomeworkTexts(
        lesson: LessonScheduleItem,
        homeworks: List<HomeworkItem>
    ): List<String> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<String>()

        fun addCandidate(raw: String?) {
            val clean = normalizeConciseText(raw)
            if (clean.isBlank()) return
            val dedupeKey = clean.lowercase(Locale.ROOT)
            if (seen.add(dedupeKey)) {
                result.add(clean)
            }
        }

        addCandidate(lesson.homework)
        homeworks.forEach { addCandidate(it.description) }
        return result
    }

    private fun normalizeConciseText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val singleLine = raw
            .replace('\r', ' ')
            .replace('\n', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (singleLine.length > 180) singleLine.take(177).trimEnd() + "…" else singleLine
    }

    private fun formatLessonTimeRange(start: String, end: String): String {
        val s = start.trim().take(5)
        val e = end.trim().take(5)
        return when {
            s.isNotBlank() && e.isNotBlank() -> "$s–$e"
            s.isNotBlank() -> s
            else -> ""
        }
    }

    private fun cleanRoom(room: String): String =
        room.trim()
            .removePrefix("каб.")
            .removePrefix("каб ")
            .removePrefix("Каб.")
            .removePrefix("Каб ")
            .trim()
}

/**
 * Диалог предпросмотра и отправки «Сводки на завтра для чата класса» в 1 тап.
 */
@Composable
fun ClassChatDigestDialog(
    dateIso: String,
    lessons: List<LessonScheduleItem>,
    homeworks: List<HomeworkItem>,
    subjectCustomState: SubjectCustomizationState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptics = rememberExpressiveHaptics()

    val digestText = remember(dateIso, lessons, homeworks, subjectCustomState) {
        ClassChatDigestHelper.buildTomorrowChatDigest(
            dateIso = dateIso,
            lessons = lessons,
            homeworks = homeworks,
            subjectCustomState = subjectCustomState
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = ExpressiveCardShape,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Forum,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier
                                    .padding(8.dp)
                                    .size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Сводка для чата класса",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Готово для Telegram и VK",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Закрыть"
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 340.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = digestText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            haptics.confirm()
                            ClassChatDigestHelper.copyDigestToClipboard(context, digestText)
                        },
                        modifier = Modifier.weight(1f),
                        shape = PillShape
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Копировать", maxLines = 1)
                    }
                    Button(
                        onClick = {
                            haptics.confirm()
                            ClassChatDigestHelper.shareDigestToChat(context, digestText)
                        },
                        modifier = Modifier.weight(1f),
                        shape = PillShape
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Поделиться", maxLines = 1)
                    }
                }
            }
        }
    }
}

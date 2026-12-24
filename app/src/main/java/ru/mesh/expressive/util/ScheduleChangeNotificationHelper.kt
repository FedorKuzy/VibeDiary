package ru.mesh.expressive.util

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.ScheduleNotifyDeliveryMode
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.LessonScheduleItem
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ScheduleChangeKind {
    CANCELED,
    REPLACED,
    SUBJECT_REPLACED,
    TEACHER_REPLACED,
    ROOM_CHANGED,
    ADDED
}

enum class ScheduleDeliveryAction {
    DELIVER_NOW,
    QUEUE_FOR_EVENING_DIGEST,
    QUEUE_FOR_MORNING_DIGEST
}

data class ScheduleChangeEvent(
    val kind: ScheduleChangeKind,
    val title: String,
    val body: String,
    val dedupKey: String,
    val subject: String = "",
    val oldSubject: String = "",
    val dateStr: String = "",
    val isTomorrow: Boolean = false
)

/**
 * R8-safe queued schedule change persisted in SharedPreferences("vibe_pending_schedule_changes")
 * for grouped delivery at evening (default 21:00) or morning (default 07:00) digest time.
 */
data class PendingScheduleChange(
    @SerializedName("dedupKey")
    val dedupKey: String = "",
    @SerializedName("kind")
    val kind: String = ScheduleChangeKind.SUBJECT_REPLACED.name,
    @SerializedName("title")
    val title: String = "",
    @SerializedName("body")
    val body: String = "",
    @SerializedName("subject")
    val subject: String = "",
    @SerializedName("oldSubject")
    val oldSubject: String = "",
    @SerializedName("dateStr")
    val dateStr: String = "",
    @SerializedName("isTomorrow")
    val isTomorrow: Boolean = false,
    @SerializedName("slot")
    val slot: String = ScheduleChangeNotificationHelper.DIGEST_SLOT_MORNING,
    @SerializedName("queuedAtMs")
    val queuedAtMs: Long = 0L
) {
    fun resolveKind(): ScheduleChangeKind =
        ScheduleChangeKind.entries.firstOrNull { it.name == kind } ?: ScheduleChangeKind.SUBJECT_REPLACED

    fun toEvent(): ScheduleChangeEvent = ScheduleChangeEvent(
        kind = resolveKind(),
        title = title,
        body = body,
        dedupKey = dedupKey,
        subject = subject,
        oldSubject = oldSubject,
        dateStr = dateStr,
        isTomorrow = isTomorrow
    )
}

data class DigestNotificationContent(
    val title: String,
    val summaryLine: String,
    val lines: List<String>,
    val bigText: String
)

object ScheduleChangeDetector {

    private val ISO_DATE_PREFIX_REGEX = Regex("""^(\d{4}-\d{2}-\d{2})""")
    private val ROOM_PREFIX_REGEX = Regex(
        pattern = """^(?:каб(?:инет)?\.?\s*|ауд(?:итория)?\.?\s*)+""",
        option = RegexOption.IGNORE_CASE
    )
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    fun normalizeDateKey(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return ""
        return ISO_DATE_PREFIX_REGEX.find(trimmed)?.groupValues?.getOrNull(1) ?: trimmed
    }

    /**
     * Strips redundant leading "Каб." / "кабинет" / "Ауд." prefixes and normalizes whitespace
     * so "Каб. 107" never renders as "каб. Каб. 107".
     */
    fun normalizeRoomLabel(raw: String?): String {
        val trimmed = raw?.trim()?.replace(MULTI_SPACE_REGEX, " ").orEmpty()
        if (trimmed.isBlank() || trimmed == "—" || trimmed == "-") return ""
        val stripped = ROOM_PREFIX_REGEX.replace(trimmed, "").trim()
        return stripped.ifBlank { trimmed }
    }

    /**
     * Detects meaningful schedule changes (cancellations, subject replacements, teacher replacements,
     * room transfers, additions) between [oldLessons] and [newLessons].
     * Returns empty list when [oldLessons] is empty or when lessons belong to a different date
     * (preventing midnight date-rollover false-substitution spam).
     */
    fun detectScheduleChanges(
        oldLessons: List<LessonScheduleItem>,
        newLessons: List<LessonScheduleItem>,
        dayLabel: String,
        dateStr: String,
        isTomorrow: Boolean = dayLabel.equals("Завтра", ignoreCase = true)
    ): List<ScheduleChangeEvent> {
        if (oldLessons.isEmpty() || newLessons.isEmpty()) return emptyList()

        val targetDate = normalizeDateKey(dateStr)

        val effectiveOld = if (targetDate.isNotBlank()) {
            val hasMismatchedOldDate = oldLessons.any {
                val d = normalizeDateKey(it.date)
                d.isNotBlank() && d != targetDate
            }
            if (hasMismatchedOldDate) {
                oldLessons.filter { normalizeDateKey(it.date) == targetDate }
            } else {
                oldLessons
            }
        } else {
            oldLessons
        }

        val effectiveNew = if (targetDate.isNotBlank()) {
            val hasMismatchedNewDate = newLessons.any {
                val d = normalizeDateKey(it.date)
                d.isNotBlank() && d != targetDate
            }
            if (hasMismatchedNewDate) {
                newLessons.filter { normalizeDateKey(it.date) == targetDate }
            } else {
                newLessons
            }
        } else {
            newLessons
        }

        if (effectiveOld.isEmpty() || effectiveNew.isEmpty()) return emptyList()

        if (targetDate.isBlank()) {
            val oldDates = effectiveOld.map { normalizeDateKey(it.date) }.filter { it.isNotBlank() }.toSet()
            val newDates = effectiveNew.map { normalizeDateKey(it.date) }.filter { it.isNotBlank() }.toSet()
            if (oldDates.isNotEmpty() && newDates.isNotEmpty() && oldDates.intersect(newDates).isEmpty()) {
                return emptyList()
            }
        }

        val cleanDate = targetDate.ifBlank { dateStr.trim() }

        val oldById = effectiveOld.filter { it.id.isNotBlank() }.associateBy { it.id }
        val oldBySlot = effectiveOld.filter { it.lessonNumber > 0 }
            .groupBy { it.lessonNumber }
            .mapValues { (_, list) -> if (list.size == 1) list.first() else null }

        val events = mutableListOf<ScheduleChangeEvent>()
        val matchedOldIds = mutableSetOf<String>()

        for (newLesson in effectiveNew) {
            val matchedById = if (newLesson.id.isNotBlank()) oldById[newLesson.id] else null
            val matchedBySlot = if (matchedById == null && newLesson.lessonNumber > 0) {
                oldBySlot[newLesson.lessonNumber]
            } else {
                null
            }
            val oldLesson = matchedById ?: matchedBySlot

            val newSubject = newLesson.subject.trim()

            if (oldLesson == null) {
                if (!newLesson.isCanceled && newSubject.isNotBlank()) {
                    val slotStr = if (newLesson.lessonNumber > 0) "№${newLesson.lessonNumber} " else ""
                    val timeStr = if (newLesson.startTime.isNotBlank()) " (${newLesson.startTime})" else ""
                    events += ScheduleChangeEvent(
                        kind = ScheduleChangeKind.ADDED,
                        title = "$dayLabel: добавлен урок",
                        body = "$slotStr$newSubject$timeStr",
                        dedupKey = "sched_add:$cleanDate:${newLesson.lessonNumber}:$newSubject",
                        subject = newSubject,
                        oldSubject = "",
                        dateStr = cleanDate,
                        isTomorrow = isTomorrow
                    )
                }
                continue
            }

            if (oldLesson.id.isNotBlank()) {
                matchedOldIds += oldLesson.id
            }

            val oldSubject = oldLesson.subject.trim()
            val slotLabel = if (newLesson.lessonNumber > 0) "№${newLesson.lessonNumber} " else ""

            if (!oldLesson.isCanceled && newLesson.isCanceled) {
                val subj = newSubject.ifBlank { oldSubject }
                events += ScheduleChangeEvent(
                    kind = ScheduleChangeKind.CANCELED,
                    title = "$dayLabel: отменён урок",
                    body = "$slotLabel$subj",
                    dedupKey = "sched_cancel:$cleanDate:${newLesson.lessonNumber}:$subj",
                    subject = subj,
                    oldSubject = oldSubject,
                    dateStr = cleanDate,
                    isTomorrow = isTomorrow
                )
                continue
            }

            val subjectChanged = oldSubject.isNotBlank() &&
                newSubject.isNotBlank() &&
                !oldSubject.equals(newSubject, ignoreCase = true)

            if (subjectChanged && !newLesson.isCanceled) {
                events += ScheduleChangeEvent(
                    kind = ScheduleChangeKind.SUBJECT_REPLACED,
                    title = "$dayLabel: замена урока",
                    body = "$slotLabel$oldSubject → $newSubject",
                    dedupKey = "sched_repl:$cleanDate:${newLesson.lessonNumber}:$oldSubject->$newSubject",
                    subject = newSubject,
                    oldSubject = oldSubject,
                    dateStr = cleanDate,
                    isTomorrow = isTomorrow
                )
            } else if (!subjectChanged && !oldLesson.isReplaced && newLesson.isReplaced && !newLesson.isCanceled) {
                val teacherSuffix = ProfileNameFormatter.formatTeacherNamePatronymic(newLesson.teacherName)
                    .takeIf { it.isNotBlank() }
                    ?.let { " ($it)" }
                    .orEmpty()
                events += ScheduleChangeEvent(
                    kind = ScheduleChangeKind.TEACHER_REPLACED,
                    title = "$dayLabel: замена учителя",
                    body = "$slotLabel$newSubject — замена учителя$teacherSuffix",
                    dedupKey = "sched_teacher_repl:$cleanDate:${newLesson.lessonNumber}:$newSubject",
                    subject = newSubject,
                    oldSubject = oldSubject,
                    dateStr = cleanDate,
                    isTomorrow = isTomorrow
                )
            }

            val oldRoom = normalizeRoomLabel(oldLesson.room)
            val newRoom = normalizeRoomLabel(newLesson.room)
            if (oldRoom.isNotBlank() && newRoom.isNotBlank() &&
                !oldRoom.equals(newRoom, ignoreCase = true) && !newLesson.isCanceled
            ) {
                val roomPrefix = if (oldRoom.any { it.isDigit() } || newRoom.any { it.isDigit() }) "каб. " else ""
                events += ScheduleChangeEvent(
                    kind = ScheduleChangeKind.ROOM_CHANGED,
                    title = "$dayLabel: изменён кабинет",
                    body = "$newSubject: $roomPrefix$oldRoom → $newRoom",
                    dedupKey = "sched_room:$cleanDate:${newLesson.lessonNumber}:$newSubject:$oldRoom->$newRoom",
                    subject = newSubject,
                    oldSubject = oldSubject,
                    dateStr = cleanDate,
                    isTomorrow = isTomorrow
                )
            }
        }

        return events
    }

    /**
     * Pure JVM-testable filter applying global schedule notification toggles and per-subject ignore rules.
     */
    fun filterEvents(
        events: List<ScheduleChangeEvent>,
        settings: VibeAdvancedSettings
    ): List<ScheduleChangeEvent> {
        if (events.isEmpty()) return emptyList()
        val rules = settings.ignoredReplacementRules

        return events.filter { event ->
            val globallyEnabled = when (event.kind) {
                ScheduleChangeKind.SUBJECT_REPLACED,
                ScheduleChangeKind.REPLACED -> settings.scheduleNotifySubjectReplaced
                ScheduleChangeKind.TEACHER_REPLACED -> settings.scheduleNotifyTeacherReplaced
                ScheduleChangeKind.ROOM_CHANGED -> settings.scheduleNotifyRoomChanged
                ScheduleChangeKind.CANCELED -> settings.scheduleNotifyLessonCanceled
                ScheduleChangeKind.ADDED -> settings.scheduleNotifyLessonAdded
            }
            if (!globallyEnabled) return@filter false

            val matchingRules = rules.filter { rule ->
                rule.matchesSubject(event.subject) || rule.matchesSubject(event.oldSubject)
            }
            if (matchingRules.isEmpty()) return@filter true

            val suppressedByRule = matchingRules.any { rule ->
                when (event.kind) {
                    ScheduleChangeKind.TEACHER_REPLACED -> rule.ignoreTeacherReplace
                    ScheduleChangeKind.ROOM_CHANGED -> rule.ignoreRoomChange
                    ScheduleChangeKind.SUBJECT_REPLACED,
                    ScheduleChangeKind.REPLACED -> rule.ignoreSubjectReplace
                    ScheduleChangeKind.CANCELED -> rule.ignoreCanceled
                    ScheduleChangeKind.ADDED -> rule.ignoreAdded
                }
            }
            !suppressedByRule
        }
    }

    /**
     * Pure JVM-testable check controlling whether any "Замена" / "Замена учителя" badge/chip
     * should be rendered in the UI for a given lesson.
     */
    fun shouldShowReplacementBadgeInUi(
        lesson: LessonScheduleItem,
        settings: VibeAdvancedSettings
    ): Boolean = shouldShowReplacementBadgeInUi(
        subject = lesson.subject,
        isReplaced = lesson.isReplaced,
        isCanceled = lesson.isCanceled,
        settings = settings
    )

    fun shouldShowReplacementBadgeInUi(
        subject: String,
        isReplaced: Boolean,
        isCanceled: Boolean = false,
        settings: VibeAdvancedSettings
    ): Boolean {
        if (!isReplaced || isCanceled) return false
        if (settings.hideTeacherReplacementBadgeGlobally) return false
        val suppressedByRule = settings.ignoredReplacementRules.any { rule ->
            rule.matchesSubject(subject) && (rule.hideAllMentionsInUi || rule.ignoreTeacherReplace)
        }
        return !suppressedByRule
    }
}

/**
 * BroadcastReceiver delivering queued schedule-change digests at evening (default 21:00)
 * or morning (default 07:00), and rescheduling pending digests after reboot/time changes.
 *
 * Manifest registration snippet:
 * ```xml
 * <receiver
 *     android:name=".util.ScheduleChangeDigestReceiver"
 *     android:exported="false">
 *     <intent-filter>
 *         <action android:name="ru.mesh.expressive.action.SCHEDULE_CHANGE_DIGEST" />
 *         <action android:name="android.intent.action.BOOT_COMPLETED" />
 *         <action android:name="android.intent.action.TIME_SET" />
 *         <action android:name="android.intent.action.TIMEZONE_CHANGED" />
 *     </intent-filter>
 * </receiver>
 * ```
 */
class ScheduleChangeDigestReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        runCatching {
            val action = intent?.action
            val isExactAlarmPermChanged = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
            if (action == Intent.ACTION_BOOT_COMPLETED ||
                action == Intent.ACTION_MY_PACKAGE_REPLACED ||
                action == Intent.ACTION_TIME_CHANGED ||
                action == Intent.ACTION_TIMEZONE_CHANGED ||
                isExactAlarmPermChanged
            ) {
                ScheduleChangeNotificationHelper.reschedulePendingDigests(appCtx)
                return
            }

            val slot = intent?.getStringExtra(ScheduleChangeNotificationHelper.EXTRA_DIGEST_SLOT)
                ?: ScheduleChangeNotificationHelper.DIGEST_SLOT_MORNING
            ScheduleChangeNotificationHelper.deliverPendingDigest(appCtx, slot)
        }
    }
}

object ScheduleChangeNotificationHelper {

    private const val TAG = "ScheduleChangeNotif"
    const val CHANNEL_SCHEDULE = "schedule_updates"
    const val PREFS_PENDING_CHANGES = "vibe_pending_schedule_changes"
    const val ACTION_SCHEDULE_DIGEST = "ru.mesh.expressive.action.SCHEDULE_CHANGE_DIGEST"
    const val EXTRA_DIGEST_SLOT = "extra_digest_slot"
    const val DIGEST_SLOT_EVENING = "EVENING"
    const val DIGEST_SLOT_MORNING = "MORNING"

    private const val KEY_PENDING_JSON = "pending_changes_json"
    private const val REQ_CODE_EVENING_DIGEST = 48401
    private const val REQ_CODE_MORNING_DIGEST = 48402
    private const val REQ_CODE_OPEN_SCHEDULE = 403
    private const val NOTIF_ID_EVENING_DIGEST = 48411
    private const val NOTIF_ID_MORNING_DIGEST = 48412

    private val gson = Gson()
    private val pendingLock = Any()
    private val SHORT_RU_DATE_FMT = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_SCHEDULE,
                "Изменения в расписании",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Уведомления об отмене, замене уроков и переносе кабинета"
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }
    }

    /**
     * Pure JVM-testable delivery routing:
     * - Overnight window (`now >= eveningDigest` OR `now < morningDigest`, e.g. 21:00..06:59):
     *   ALWAYS [ScheduleDeliveryAction.QUEUE_FOR_MORNING_DIGEST] so overnight changes never buzz at 00:11.
     * - Daytime (`morningDigest <= now < eveningDigest`):
     *   - If [ScheduleNotifyDeliveryMode.IMMEDIATE]: [ScheduleDeliveryAction.DELIVER_NOW].
     *   - If [ScheduleNotifyDeliveryMode.SCHEDULED_DIGEST]:
     *     - Same-day (`!isTomorrowEvent`) with `scheduleImmediateSameDay == true`: [ScheduleDeliveryAction.DELIVER_NOW].
     *     - Otherwise (tomorrow's changes or same-day immediate disabled): [ScheduleDeliveryAction.QUEUE_FOR_EVENING_DIGEST].
     */
    fun resolveDeliveryAction(
        nowHour: Int,
        nowMinute: Int,
        isTomorrowEvent: Boolean,
        settings: VibeAdvancedSettings
    ): ScheduleDeliveryAction {
        val clean = settings.normalized()
        val nowTotal = nowHour.coerceIn(0, 23) * 60 + nowMinute.coerceIn(0, 59)
        val morningTotal = clean.scheduleMorningDigestHour * 60 + clean.scheduleMorningDigestMinute
        val eveningTotal = clean.scheduleEveningDigestHour * 60 + clean.scheduleEveningDigestMinute

        val isOvernight = nowTotal >= eveningTotal || nowTotal < morningTotal
        if (isOvernight) {
            return ScheduleDeliveryAction.QUEUE_FOR_MORNING_DIGEST
        }

        if (clean.scheduleDeliveryMode == ScheduleNotifyDeliveryMode.IMMEDIATE) {
            return ScheduleDeliveryAction.DELIVER_NOW
        }

        if (!isTomorrowEvent && clean.scheduleImmediateSameDay) {
            return ScheduleDeliveryAction.DELIVER_NOW
        }

        return ScheduleDeliveryAction.QUEUE_FOR_EVENING_DIGEST
    }

    /**
     * Pure JVM-testable computation of the next epoch millisecond for a digest at [hour]:[minute].
     */
    fun computeNextDigestTriggerMs(
        hour: Int,
        minute: Int,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        var targetDate = nowZdt.toLocalDate()
        var candidate = LocalDateTime.of(targetDate, LocalTime.of(safeHour, safeMinute)).atZone(zoneId)
        if (candidate.toInstant().toEpochMilli() <= nowMs + 1_000L) {
            targetDate = targetDate.plusDays(1)
            candidate = LocalDateTime.of(targetDate, LocalTime.of(safeHour, safeMinute)).atZone(zoneId)
        }
        return candidate.toInstant().toEpochMilli()
    }

    /**
     * Pure JVM-testable formatter for grouped digest notifications.
     */
    fun buildDigestNotificationContent(
        items: List<PendingScheduleChange>,
        slot: String,
        todayDateStr: String,
        tomorrowDateStr: String
    ): DigestNotificationContent? {
        val unique = items.distinctBy { it.dedupKey.ifBlank { "${it.dateStr}:${it.kind}:${it.body}" } }
        if (unique.isEmpty()) return null

        val distinctDates = unique.map { ScheduleChangeDetector.normalizeDateKey(it.dateStr) }
            .filter { it.isNotBlank() }
            .distinct()
        val allToday = distinctDates.size == 1 && distinctDates.first() == todayDateStr
        val allTomorrow = distinctDates.size == 1 && distinctDates.first() == tomorrowDateStr
        val includeDayPrefix = distinctDates.size > 1

        val lines = unique.map { item ->
            val normDate = ScheduleChangeDetector.normalizeDateKey(item.dateStr)
            val dayTag = when {
                normDate == todayDateStr -> "Сегодня"
                normDate == tomorrowDateStr -> "Завтра"
                normDate.isNotBlank() -> runCatching {
                    LocalDate.parse(normDate).format(SHORT_RU_DATE_FMT)
                }.getOrDefault(normDate)
                item.isTomorrow -> "Завтра"
                else -> "Сегодня"
            }
            val kindPrefix = when (item.resolveKind()) {
                ScheduleChangeKind.CANCELED -> "Отмена: "
                ScheduleChangeKind.SUBJECT_REPLACED,
                ScheduleChangeKind.REPLACED -> "Замена: "
                ScheduleChangeKind.TEACHER_REPLACED -> ""
                ScheduleChangeKind.ROOM_CHANGED -> "Кабинет: "
                ScheduleChangeKind.ADDED -> "Добавлен: "
            }
            val coreBody = item.body.trim().ifBlank { item.title.trim() }
            if (includeDayPrefix) {
                "$dayTag · $kindPrefix$coreBody"
            } else {
                "$kindPrefix$coreBody"
            }
        }

        val title = if (unique.size == 1) {
            val single = unique.first()
            val normDate = ScheduleChangeDetector.normalizeDateKey(single.dateStr)
            val dayLabel = when {
                normDate == todayDateStr -> "Сегодня"
                normDate == tomorrowDateStr -> "Завтра"
                single.isTomorrow -> "Завтра"
                else -> "Сегодня"
            }
            val suffix = when (single.resolveKind()) {
                ScheduleChangeKind.CANCELED -> "отменён урок"
                ScheduleChangeKind.SUBJECT_REPLACED,
                ScheduleChangeKind.REPLACED -> "замена урока"
                ScheduleChangeKind.TEACHER_REPLACED -> "замена учителя"
                ScheduleChangeKind.ROOM_CHANGED -> "изменён кабинет"
                ScheduleChangeKind.ADDED -> "добавлен урок"
            }
            "$dayLabel: $suffix"
        } else {
            when {
                allToday -> "Изменения на сегодня (${unique.size})"
                allTomorrow -> "Изменения на завтра (${unique.size})"
                slot == DIGEST_SLOT_MORNING -> "Утренняя сводка расписания (${unique.size})"
                else -> "Изменения в расписании (${unique.size})"
            }
        }

        val bigText = if (lines.size == 1) {
            lines.first()
        } else {
            buildString {
                lines.take(8).forEachIndexed { index, line ->
                    if (index > 0) append('\n')
                    append("• ")
                    append(line)
                }
                if (lines.size > 8) {
                    append("\nи ещё ${lines.size - 8}…")
                }
            }
        }

        val summaryLine = if (lines.size == 1) {
            lines.first()
        } else {
            lines.first() + if (lines.size > 1) " и ещё ${lines.size - 1}" else ""
        }

        return DigestNotificationContent(
            title = title,
            summaryLine = summaryLine,
            lines = lines,
            bigText = bigText
        )
    }

    fun processScheduleDiffAndNotify(
        context: Context,
        sessionManager: SessionManager,
        oldToday: List<LessonScheduleItem>,
        newToday: List<LessonScheduleItem>,
        oldTomorrow: List<LessonScheduleItem>,
        newTomorrow: List<LessonScheduleItem>,
        todayDate: String,
        tomorrowDate: String
    ) {
        if (!sessionManager.marksNotifyEnabled || !sessionManager.scheduleNotifyChanges) return

        val appCtx = context.applicationContext
        val advSettings = VibeAdvancedSettingsStore.current(appCtx)

        val candidateEvents = ScheduleChangeDetector.detectScheduleChanges(
            oldLessons = oldToday,
            newLessons = newToday,
            dayLabel = "Сегодня",
            dateStr = todayDate,
            isTomorrow = false
        ) + ScheduleChangeDetector.detectScheduleChanges(
            oldLessons = oldTomorrow,
            newLessons = newTomorrow,
            dayLabel = "Завтра",
            dateStr = tomorrowDate,
            isTomorrow = true
        )

        if (candidateEvents.isEmpty()) return

        val filteredEvents = ScheduleChangeDetector.filterEvents(candidateEvents, advSettings)
        if (filteredEvents.isEmpty()) return

        val unseenEvents = synchronized(pendingLock) {
            val seen = sessionManager.scheduleNotifySeenKeys.toMutableSet()
            val unseen = filteredEvents.filter { ev -> seen.add(ev.dedupKey) }
            if (unseen.isNotEmpty()) {
                sessionManager.scheduleNotifySeenKeys = seen
            }
            unseen
        }

        if (unseenEvents.isEmpty()) return

        val now = LocalTime.now()
        val deliverNow = mutableListOf<ScheduleChangeEvent>()
        val queueEvening = mutableListOf<ScheduleChangeEvent>()
        val queueMorning = mutableListOf<ScheduleChangeEvent>()

        for (ev in unseenEvents) {
            when (resolveDeliveryAction(now.hour, now.minute, ev.isTomorrow, advSettings)) {
                ScheduleDeliveryAction.DELIVER_NOW -> deliverNow += ev
                ScheduleDeliveryAction.QUEUE_FOR_EVENING_DIGEST -> queueEvening += ev
                ScheduleDeliveryAction.QUEUE_FOR_MORNING_DIGEST -> queueMorning += ev
            }
        }

        // If legacy quiet hours (22:00..07:00) overlap with a custom evening hour > 22,
        // move immediate events to the morning digest instead of buzzing at night or dropping them.
        if (deliverNow.isNotEmpty() && sessionManager.marksNotifyQuietHours && (now.hour >= 22 || now.hour < 7)) {
            queueMorning += deliverNow
            deliverNow.clear()
        }

        if (queueEvening.isNotEmpty()) {
            enqueuePendingChanges(appCtx, queueEvening, DIGEST_SLOT_EVENING)
            scheduleDigestAlarm(
                context = appCtx,
                slot = DIGEST_SLOT_EVENING,
                hour = advSettings.scheduleEveningDigestHour,
                minute = advSettings.scheduleEveningDigestMinute
            )
        }

        if (queueMorning.isNotEmpty()) {
            enqueuePendingChanges(appCtx, queueMorning, DIGEST_SLOT_MORNING)
            scheduleDigestAlarm(
                context = appCtx,
                slot = DIGEST_SLOT_MORNING,
                hour = advSettings.scheduleMorningDigestHour,
                minute = advSettings.scheduleMorningDigestMinute
            )
        }

        if (deliverNow.isNotEmpty()) {
            postImmediateNotifications(appCtx, deliverNow)
        }
    }

    /**
     * Called by [ScheduleChangeDigestReceiver] when the evening or morning digest alarm fires.
     * Re-applies the latest user settings & ignore rules, posts one clean grouped summary notification,
     * and clears delivered/stale items from SharedPreferences.
     */
    fun deliverPendingDigest(context: Context, slot: String) {
        val appCtx = context.applicationContext
        val today = LocalDate.now()
        val todayStr = today.toString()
        val tomorrowStr = today.plusDays(1).toString()

        val forThisSlot = synchronized(pendingLock) {
            val allQueued = loadPendingChanges(appCtx)
            if (allQueued.isEmpty()) return

            // Drop stale entries from past days
            val nonStale = allQueued.filter { item ->
                val d = ScheduleChangeDetector.normalizeDateKey(item.dateStr)
                d.isBlank() || d >= todayStr
            }

            // Evening digest delivers EVENING items (preserving any MORNING items if present);
            // Morning digest delivers everything remaining so nothing missed overnight/offline is lost.
            val (selected, remaining) = if (slot == DIGEST_SLOT_EVENING) {
                nonStale.partition { it.slot != DIGEST_SLOT_MORNING }
            } else {
                nonStale to emptyList()
            }

            savePendingChanges(appCtx, remaining)
            selected
        }

        val sessionManager = runCatching { SessionManager(appCtx) }.getOrNull()
        if (sessionManager != null && (!sessionManager.marksNotifyEnabled || !sessionManager.scheduleNotifyChanges)) {
            return
        }

        val advSettings = VibeAdvancedSettingsStore.load(appCtx)
        val allowedDedupKeys = ScheduleChangeDetector.filterEvents(
            events = forThisSlot.map { it.toEvent() },
            settings = advSettings
        ).map { it.dedupKey }.toSet()

        val itemsToNotify = forThisSlot.filter { it.dedupKey in allowedDedupKeys }
        if (itemsToNotify.isEmpty()) return

        if (!MarksNotificationManager.hasNotificationPermission(appCtx)) return

        val content = buildDigestNotificationContent(
            items = itemsToNotify,
            slot = slot,
            todayDateStr = todayStr,
            tomorrowDateStr = tomorrowStr
        ) ?: return

        ensureChannel(appCtx)
        val pi = buildOpenSchedulePendingIntent(appCtx)

        val builder = NotificationCompat.Builder(appCtx, CHANNEL_SCHEDULE)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(content.title)
            .setContentText(content.summaryLine)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)

        if (content.lines.size > 1) {
            builder.setNumber(content.lines.size)
            builder.setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(content.title)
                    .bigText(content.bigText)
            )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(content.bigText))
        }

        val notifId = if (slot == DIGEST_SLOT_EVENING) NOTIF_ID_EVENING_DIGEST else NOTIF_ID_MORNING_DIGEST
        runCatching {
            NotificationManagerCompat.from(appCtx).notify(notifId, builder.build())
        }
    }

    /**
     * Re-arms alarms for any pending changes after reboot, time change, or settings update.
     */
    fun reschedulePendingDigests(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val appCtx = context.applicationContext
        val todayStr = LocalDate.now().toString()
        val nonStale = synchronized(pendingLock) {
            val filtered = loadPendingChanges(appCtx).filter { item ->
                val d = ScheduleChangeDetector.normalizeDateKey(item.dateStr)
                d.isBlank() || d >= todayStr
            }
            savePendingChanges(appCtx, filtered)
            filtered
        }

        if (nonStale.isEmpty()) {
            cancelAllDigestAlarms(appCtx)
            return
        }

        val settings = VibeAdvancedSettingsStore.load(appCtx)
        val hasEvening = nonStale.any { it.slot == DIGEST_SLOT_EVENING }
        val hasMorning = nonStale.any { it.slot != DIGEST_SLOT_EVENING }

        if (hasEvening) {
            scheduleDigestAlarm(
                context = appCtx,
                slot = DIGEST_SLOT_EVENING,
                hour = settings.scheduleEveningDigestHour,
                minute = settings.scheduleEveningDigestMinute,
                nowMs = nowMs
            )
        } else {
            cancelDigestAlarm(appCtx, DIGEST_SLOT_EVENING)
        }

        if (hasMorning) {
            scheduleDigestAlarm(
                context = appCtx,
                slot = DIGEST_SLOT_MORNING,
                hour = settings.scheduleMorningDigestHour,
                minute = settings.scheduleMorningDigestMinute,
                nowMs = nowMs
            )
        } else {
            cancelDigestAlarm(appCtx, DIGEST_SLOT_MORNING)
        }
    }

    fun cancelAllDigestAlarms(context: Context) {
        cancelDigestAlarm(context, DIGEST_SLOT_EVENING)
        cancelDigestAlarm(context, DIGEST_SLOT_MORNING)
    }

    fun cancelDigestAlarm(context: Context, slot: String) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val reqCode = if (slot == DIGEST_SLOT_EVENING) REQ_CODE_EVENING_DIGEST else REQ_CODE_MORNING_DIGEST
        val intent = Intent(appCtx, ScheduleChangeDigestReceiver::class.java).apply {
            action = ACTION_SCHEDULE_DIGEST
            putExtra(EXTRA_DIGEST_SLOT, slot)
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            reqCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    internal fun scheduleDigestAlarm(
        context: Context,
        slot: String,
        hour: Int,
        minute: Int,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerAtMs = computeNextDigestTriggerMs(hour = hour, minute = minute, nowMs = nowMs)
        val reqCode = if (slot == DIGEST_SLOT_EVENING) REQ_CODE_EVENING_DIGEST else REQ_CODE_MORNING_DIGEST
        val intent = Intent(appCtx, ScheduleChangeDigestReceiver::class.java).apply {
            action = ACTION_SCHEDULE_DIGEST
            putExtra(EXTRA_DIGEST_SLOT, slot)
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
        try {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        } catch (se: SecurityException) {
            Log.w(TAG, "Exact schedule digest alarm denied ($slot), falling back: ${se.message}")
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        } catch (err: Throwable) {
            Log.w(TAG, "Exact schedule digest alarm failed ($slot), falling back: ${err.message}")
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        }
    }

    internal fun enqueuePendingChanges(
        context: Context,
        events: List<ScheduleChangeEvent>,
        slot: String,
        nowMs: Long = System.currentTimeMillis()
    ) = synchronized(pendingLock) {
        if (events.isEmpty()) return
        val existing = loadPendingChanges(context).toMutableList()
        val existingKeys = existing.map { it.dedupKey }.toMutableSet()
        for (ev in events) {
            if (existingKeys.add(ev.dedupKey)) {
                existing += PendingScheduleChange(
                    dedupKey = ev.dedupKey,
                    kind = ev.kind.name,
                    title = ev.title,
                    body = ev.body,
                    subject = ev.subject,
                    oldSubject = ev.oldSubject,
                    dateStr = ev.dateStr,
                    isTomorrow = ev.isTomorrow,
                    slot = slot,
                    queuedAtMs = nowMs
                )
            }
        }
        savePendingChanges(context, existing)
    }

    internal fun loadPendingChanges(context: Context?): List<PendingScheduleChange> {
        if (context == null) return emptyList()
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_PENDING_CHANGES, Context.MODE_PRIVATE)
                .getString(KEY_PENDING_JSON, null)
        }.getOrNull() ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<PendingScheduleChange>>() {}.type
            val parsed: List<PendingScheduleChange>? = gson.fromJson(raw, type)
            parsed.orEmpty().filter { it.body.isNotBlank() || it.title.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    internal fun savePendingChanges(context: Context?, changes: List<PendingScheduleChange>) {
        if (context == null) return
        runCatching {
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS_PENDING_CHANGES, Context.MODE_PRIVATE)
            if (changes.isEmpty()) {
                prefs.edit().remove(KEY_PENDING_JSON).apply()
            } else {
                prefs.edit().putString(KEY_PENDING_JSON, gson.toJson(changes)).apply()
            }
        }
    }

    internal fun clearPendingChanges(context: Context?) {
        savePendingChanges(context, emptyList())
    }

    private fun postImmediateNotifications(
        context: Context,
        events: List<ScheduleChangeEvent>
    ) {
        if (events.isEmpty()) return
        if (!MarksNotificationManager.hasNotificationPermission(context)) return

        ensureChannel(context)
        val nm = NotificationManagerCompat.from(context)
        val pi = buildOpenSchedulePendingIntent(context)

        events.take(6).forEach { ev ->
            val notif = NotificationCompat.Builder(context, CHANNEL_SCHEDULE)
                .setSmallIcon(R.drawable.ic_notification_small)
                .setContentTitle(ev.title)
                .setContentText(ev.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(ev.body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            try {
                val id = 6500 + ((ev.dedupKey.hashCode() and 0x7FFFFFFF) % 10000)
                nm.notify(id, notif)
            } catch (_: SecurityException) {
            }
        }
    }

    private fun buildOpenSchedulePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "SCHEDULE")
        }
        return PendingIntent.getActivity(
            context,
            REQ_CODE_OPEN_SCHEDULE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

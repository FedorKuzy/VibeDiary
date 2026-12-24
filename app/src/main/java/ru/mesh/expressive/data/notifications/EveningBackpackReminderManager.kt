package ru.mesh.expressive.data.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.util.MarksNotificationManager
import ru.mesh.expressive.util.TestWorkPredictor
import ru.mesh.expressive.util.TestWorkRiskLevel
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

data class EveningBackpackPayload(
    @SerializedName("lessons")
    val lessons: List<String> = emptyList(),
    @SerializedName("firstLessonTime")
    val firstLessonTime: String = "",
    @SerializedName("unfinishedHomeworkCount")
    val unfinishedHomeworkCount: Int = 0,
    @SerializedName("unfinishedHomeworkSubjects")
    val unfinishedHomeworkSubjects: List<String> = emptyList(),
    @SerializedName("predictedTestsSummary")
    val predictedTestsSummary: String = "",
    @SerializedName("updatedAtMs")
    val updatedAtMs: Long = 0L,
)

/**
 * BroadcastReceiver for the toggleable Evening Backpack Reminder (#9).
 * Manifest registration name: `ru.mesh.expressive.data.notifications.EveningBackpackReminderReceiver`.
 */
class EveningBackpackReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val action = intent?.action

        // Re-schedule after device reboot or clock/timezone change without firing immediately
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            EveningBackpackReminderManager.scheduleFromSettings(appCtx)
            return
        }

        if (action != null && action != EveningBackpackReminderManager.ACTION_EVENING_BACKPACK_REMINDER) {
            return
        }

        val settings = VibeAdvancedSettingsStore.load(appCtx)
        if (!settings.eveningBackpackEnabled) {
            EveningBackpackReminderManager.cancel(appCtx)
            return
        }

        // Schedule next evening occurrence (tomorrow at the configured HH:mm)
        EveningBackpackReminderManager.scheduleNextOccurrence(
            context = appCtx,
            settings = settings,
            nowMs = System.currentTimeMillis() + 60_000L,
        )

        if (!MarksNotificationManager.hasNotificationPermission(appCtx)) return
        EveningBackpackReminderManager.showNotificationNow(appCtx)
    }
}

/**
 * Toggleable daily Evening Backpack Reminder (#9):
 * - Strictly respects `VibeAdvancedSettingsStore.current(context).eveningBackpackEnabled` (default `false`).
 * - Schedules via [AlarmManager] at `eveningBackpackHour:eveningBackpackMinute` (default `20:30`).
 * - Caches a compact offline tomorrow summary payload in `SharedPreferences("vibe_evening_backpack_prefs")`
 *   whenever schedule/HW updates, so notifications work reliably without network.
 */
object EveningBackpackReminderManager {
    const val PREFS_NAME = "vibe_evening_backpack_prefs"
    private const val KEY_PAYLOAD_JSON = "tomorrow_payload_json_v1"

    const val CHANNEL_ID = "evening_backpack_reminder_channel"
    const val ACTION_EVENING_BACKPACK_REMINDER = "ru.mesh.expressive.ACTION_EVENING_BACKPACK_REMINDER"
    const val NOTIFICATION_ID = 49105
    private const val REQUEST_CODE = 49105

    private val gson = Gson()

    fun savePayload(context: Context?, payload: EveningBackpackPayload) {
        if (context == null) return
        val json = serializePayload(payload)
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PAYLOAD_JSON, json)
                .apply()
        }
    }

    fun loadPayload(context: Context?): EveningBackpackPayload {
        if (context == null) return EveningBackpackPayload()
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_PAYLOAD_JSON, null)
        }.getOrNull()
        return parsePayload(raw)
    }

    fun serializePayload(payload: EveningBackpackPayload): String =
        gson.toJson(payload)

    fun parsePayload(rawJson: String?): EveningBackpackPayload {
        if (rawJson.isNullOrBlank()) return EveningBackpackPayload()
        return runCatching {
            val parsed = gson.fromJson(rawJson, EveningBackpackPayload::class.java)
            if (parsed == null) {
                EveningBackpackPayload()
            } else {
                EveningBackpackPayload(
                    lessons = (parsed.lessons as List<String>?).orEmpty()
                        .map { it.trim() }
                        .filter { it.isNotBlank() },
                    firstLessonTime = (parsed.firstLessonTime as String?).orEmpty().trim(),
                    unfinishedHomeworkCount = parsed.unfinishedHomeworkCount.coerceAtLeast(0),
                    unfinishedHomeworkSubjects = (parsed.unfinishedHomeworkSubjects as List<String>?).orEmpty()
                        .map { it.trim() }
                        .filter { it.isNotBlank() },
                    predictedTestsSummary = (parsed.predictedTestsSummary as String?).orEmpty().trim(),
                    updatedAtMs = parsed.updatedAtMs.coerceAtLeast(0L),
                )
            }
        }.getOrDefault(EveningBackpackPayload())
    }

    /**
     * Pure JVM-testable builder of the compact tomorrow backpack summary payload.
     */
    fun buildPayload(
        tomorrowLessons: List<LessonScheduleItem>,
        tomorrowHomework: List<HomeworkItem>,
        predictedTestsSummary: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): EveningBackpackPayload {
        val activeLessons = tomorrowLessons
            .filterNot { it.isCanceled }
            .sortedWith(
                compareBy<LessonScheduleItem> { it.startTime.ifBlank { "99:99" } }
                    .thenBy { it.lessonNumber },
            )
        val distinctLessonNames = activeLessons
            .map { it.subject.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }
        val firstTime = activeLessons.firstOrNull { it.startTime.isNotBlank() }?.startTime?.trim().orEmpty()

        val unfinishedHw = tomorrowHomework.filter { !it.isDone }
        val unfinishedSubjects = unfinishedHw
            .map { it.subject.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }

        return EveningBackpackPayload(
            lessons = distinctLessonNames,
            firstLessonTime = firstTime,
            unfinishedHomeworkCount = unfinishedHw.size,
            unfinishedHomeworkSubjects = unfinishedSubjects,
            predictedTestsSummary = predictedTestsSummary?.trim().orEmpty(),
            updatedAtMs = nowMs,
        )
    }

    /**
     * Pure JVM-testable helper that produces a compact high-probability test warning
     * focused on tomorrow's lessons (or overall high-risk upcoming works).
     */
    fun buildPredictedTestsSummary(
        subjects: List<SubjectSummary>,
        homeworks: List<HomeworkItem>,
        tomorrowLessons: List<LessonScheduleItem>,
        todayIso: String,
    ): String {
        val predictions = TestWorkPredictor.predictUpcomingWorks(
            subjects = subjects,
            homeworks = homeworks,
            todayIso = todayIso,
        )
        if (predictions.isEmpty()) return ""

        val tomorrowSubjectKeys = tomorrowLessons
            .filterNot { it.isCanceled }
            .map { it.subject.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotBlank() }
            .toSet()

        val highOnTomorrow = if (tomorrowSubjectKeys.isNotEmpty()) {
            predictions.filter { pred ->
                pred.riskLevel == TestWorkRiskLevel.HIGH &&
                    pred.subjectName.trim().lowercase(Locale.ROOT) in tomorrowSubjectKeys
            }
        } else {
            emptyList()
        }

        val chosen = highOnTomorrow.ifEmpty {
            predictions.filter { it.riskLevel == TestWorkRiskLevel.HIGH }
        }
        if (chosen.isEmpty()) return ""

        return chosen.take(2).joinToString(", ") { "${it.subjectName} (${it.probabilityPct}%)" }
    }

    /**
     * Pure JVM-testable formatter for notification title & BigText body.
     */
    fun formatNotificationContent(payload: EveningBackpackPayload): Pair<String, String> {
        val title = "Собери рюкзак на завтра"
        val lines = mutableListOf<String>()

        if (payload.lessons.isNotEmpty()) {
            val preview = payload.lessons.take(7).joinToString(", ")
            val suffix = if (payload.lessons.size > 7) " и ещё ${payload.lessons.size - 7}" else ""
            val timePrefix = if (payload.firstLessonTime.isNotBlank()) "к ${payload.firstLessonTime} · " else ""
            lines += "Уроки (${payload.lessons.size}, $timePrefix$preview$suffix)"
        }

        if (payload.unfinishedHomeworkCount > 0) {
            val subjPreview = payload.unfinishedHomeworkSubjects.take(3).joinToString(", ")
            val detail = if (subjPreview.isNotBlank()) " ($subjPreview)" else ""
            lines += "Несделанные ДЗ на завтра: ${payload.unfinishedHomeworkCount}$detail"
        } else if (payload.lessons.isNotEmpty() || payload.updatedAtMs > 0L) {
            lines += "Все ДЗ на завтра выполнены ✓"
        }

        if (payload.predictedTestsSummary.isNotBlank()) {
            lines += "Высокий риск контрольной: ${payload.predictedTestsSummary}"
        }

        val body = lines.joinToString("\n").ifBlank {
            "Проверь расписание, учебники и домашние задания на завтра в VibeДневник."
        }
        return title to body
    }

    /**
     * Pure JVM-testable computation of the next daily alarm timestamp for [hour]:[minute].
     */
    fun computeNextTriggerMs(
        hour: Int,
        minute: Int,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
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
     * Updates the cached tomorrow payload (if any schedule/HW/test data is provided)
     * and schedules or cancels the daily AlarmManager reminder strictly according to
     * `VibeAdvancedSettingsStore.current(context).eveningBackpackEnabled`.
     */
    fun scheduleFromSettings(
        context: Context,
        tomorrowLessons: List<LessonScheduleItem>? = null,
        tomorrowHomework: List<HomeworkItem>? = null,
        predictedTestsSummary: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val appCtx = context.applicationContext
        if (tomorrowLessons != null || tomorrowHomework != null || predictedTestsSummary != null) {
            val existing = loadPayload(appCtx)
            val built = buildPayload(
                tomorrowLessons = tomorrowLessons.orEmpty(),
                tomorrowHomework = tomorrowHomework.orEmpty(),
                predictedTestsSummary = predictedTestsSummary,
                nowMs = nowMs,
            )
            val merged = EveningBackpackPayload(
                lessons = if (tomorrowLessons != null) built.lessons else existing.lessons,
                firstLessonTime = if (tomorrowLessons != null) built.firstLessonTime else existing.firstLessonTime,
                unfinishedHomeworkCount = if (tomorrowHomework != null) built.unfinishedHomeworkCount else existing.unfinishedHomeworkCount,
                unfinishedHomeworkSubjects = if (tomorrowHomework != null) built.unfinishedHomeworkSubjects else existing.unfinishedHomeworkSubjects,
                predictedTestsSummary = if (predictedTestsSummary != null) built.predictedTestsSummary else existing.predictedTestsSummary,
                updatedAtMs = nowMs,
            )
            savePayload(appCtx, merged)
        }

        val settings = VibeAdvancedSettingsStore.current(appCtx)
        cancel(appCtx)
        if (!settings.eveningBackpackEnabled) {
            return
        }

        scheduleNextOccurrence(
            context = appCtx,
            settings = settings,
            nowMs = nowMs,
        )
    }

    internal fun scheduleNextOccurrence(
        context: Context,
        settings: VibeAdvancedSettings,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val appCtx = context.applicationContext
        if (!settings.eveningBackpackEnabled) {
            cancel(appCtx)
            return
        }
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerAtMs = computeNextTriggerMs(
            hour = settings.eveningBackpackHour,
            minute = settings.eveningBackpackMinute,
            nowMs = nowMs,
        )
        val pi = buildBroadcastPendingIntent(
            context = appCtx,
            flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        }
    }

    fun cancel(context: Context) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = buildBroadcastPendingIntent(
            context = appCtx,
            flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pi != null) {
            runCatching { alarmManager.cancel(pi) }
            runCatching { pi.cancel() }
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Вечерний сбор рюкзака",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Ежедневное напоминание собрать рюкзак, проверить ДЗ и возможные контрольные на завтра"
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun showNotificationNow(
        context: Context,
        payload: EveningBackpackPayload = loadPayload(context),
    ) {
        val appCtx = context.applicationContext
        ensureChannel(appCtx)
        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val (title, body) = formatNotificationContent(payload)

        val openIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            appCtx,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()

        runCatching { nm.notify(NOTIFICATION_ID, notification) }
    }

    private fun buildBroadcastPendingIntent(
        context: Context,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(context, EveningBackpackReminderReceiver::class.java).apply {
            action = ACTION_EVENING_BACKPACK_REMINDER
        }
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }
}

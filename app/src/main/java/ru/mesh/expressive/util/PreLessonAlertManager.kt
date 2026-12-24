package ru.mesh.expressive.util

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.gson.annotations.SerializedName
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.receiver.PreLessonAlertReceiver
import java.util.Calendar

data class PreLessonAlertConfig(
    @SerializedName("enabled") val enabled: Boolean = false,
    @SerializedName("minutesBefore") val minutesBefore: Int = 5,
    @SerializedName("includeRoom") val includeRoom: Boolean = false,
    @SerializedName("includeHomework") val includeHomework: Boolean = false,
    @SerializedName("includeLastMarks") val includeLastMarks: Boolean = false
)

object PreLessonAlertManager {
    private const val PREFS_NAME = "vibe_pre_lesson_alert"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_MINUTES_BEFORE = "minutes_before"
    private const val KEY_INCLUDE_ROOM = "include_room"
    private const val KEY_INCLUDE_HOMEWORK = "include_homework"
    private const val KEY_INCLUDE_LAST_MARKS = "include_last_marks"
    private const val KEY_SCHEDULED_IDS = "scheduled_ids"

    const val CHANNEL_ID = "pre_lesson_alert_channel"
    const val ACTION_PRE_LESSON_ALERT = "ru.mesh.expressive.ACTION_PRE_LESSON_ALERT"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_BODY = "extra_body"
    const val EXTRA_NOTIF_ID = "extra_notif_id"

    private const val REQ_CODE_BASE = 41200

    fun load(context: Context): PreLessonAlertConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return PreLessonAlertConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            minutesBefore = prefs.getInt(KEY_MINUTES_BEFORE, 5).coerceIn(1, 30),
            includeRoom = prefs.getBoolean(KEY_INCLUDE_ROOM, false),
            includeHomework = prefs.getBoolean(KEY_INCLUDE_HOMEWORK, false),
            includeLastMarks = prefs.getBoolean(KEY_INCLUDE_LAST_MARKS, false)
        )
    }

    fun save(context: Context, config: PreLessonAlertConfig) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putInt(KEY_MINUTES_BEFORE, config.minutesBefore.coerceIn(1, 30))
            .putBoolean(KEY_INCLUDE_ROOM, config.includeRoom)
            .putBoolean(KEY_INCLUDE_HOMEWORK, config.includeHomework)
            .putBoolean(KEY_INCLUDE_LAST_MARKS, config.includeLastMarks)
            .apply()
        if (!config.enabled) {
            cancelAll(context)
        }
    }

    /**
     * Pure JVM-testable formatter for pre-lesson alert notification title & body.
     * By default (all include* flags = false), returns ONLY:
     * title = "Через 5 мин: <Предмет>", body = ""
     */
    fun formatAlertContent(
        lesson: LessonScheduleItem,
        config: PreLessonAlertConfig,
        lastMarks: List<String> = emptyList()
    ): Pair<String, String> {
        val subject = lesson.subject.trim().ifBlank { "Урок" }
        val mins = config.minutesBefore.coerceIn(1, 30)
        val title = "Через $mins мин: $subject"
        val details = mutableListOf<String>()

        if (config.includeRoom && lesson.room.isNotBlank()) {
            details += "Каб. ${lesson.room.trim()}"
        }
        if (config.includeHomework && !lesson.homework.isNullOrBlank()) {
            val cleanHw = lesson.homework.trim().replace(Regex("\\s+"), " ").take(90)
            details += "ДЗ: $cleanHw"
        }
        if (config.includeLastMarks && lastMarks.isNotEmpty()) {
            details += "Последние оценки: ${lastMarks.take(3).joinToString(", ")}"
        }
        return title to details.joinToString(" · ")
    }

    fun scheduleForToday(
        context: Context,
        lessons: List<LessonScheduleItem>,
        subjectSummaries: List<SubjectSummary> = emptyList()
    ) {
        val config = load(context)
        cancelAll(context)
        if (!config.enabled || lessons.isEmpty()) return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val nowMs = System.currentTimeMillis()
        val scheduledIds = mutableSetOf<String>()

        val marksBySubject = subjectSummaries.associate { subj ->
            subj.subject.trim().lowercase() to subj.marks
                .sortedByDescending { it.createdAt ?: it.date }
                .take(3)
                .map { it.rawValue.ifBlank { it.value.toString() } }
        }

        lessons.filterNot { it.isCanceled }.forEachIndexed { idx, lesson ->
            val startMin = StudentToolsHelper.parseMinutesOfDay(lesson.startTime) ?: return@forEachIndexed
            val triggerMin = startMin - config.minutesBefore.coerceIn(1, 30)
            if (triggerMin < 0) return@forEachIndexed

            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, triggerMin / 60)
                set(Calendar.MINUTE, triggerMin % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val triggerAtMs = cal.timeInMillis
            if (triggerAtMs <= nowMs) return@forEachIndexed

            val reqCode = REQ_CODE_BASE + idx
            val lastMarks = marksBySubject[lesson.subject.trim().lowercase()].orEmpty()
            val (title, body) = formatAlertContent(lesson, config, lastMarks)

            val intent = Intent(context, PreLessonAlertReceiver::class.java).apply {
                action = ACTION_PRE_LESSON_ALERT
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_BODY, body)
                putExtra(EXTRA_NOTIF_ID, reqCode)
            }
            val pi = PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                }
                scheduledIds += reqCode.toString()
            }
        }

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_SCHEDULED_IDS, scheduledIds)
            .apply()
    }

    fun cancelAll(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val ids = prefs.getStringSet(KEY_SCHEDULED_IDS, emptySet()).orEmpty()
        ids.forEach { raw ->
            val reqCode = raw.toIntOrNull() ?: return@forEach
            val intent = Intent(context, PreLessonAlertReceiver::class.java).apply {
                action = ACTION_PRE_LESSON_ALERT
            }
            val pi = PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
        prefs.edit().remove(KEY_SCHEDULED_IDS).apply()
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Напоминание за 5 мин до урока",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Короткое уведомление перед началом следующего урока"
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun showNotification(
        context: Context,
        title: String,
        body: String,
        notificationId: Int
    ) {
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPi)

        if (body.isNotBlank()) {
            builder.setContentText(body)
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }
        runCatching { nm.notify(notificationId, builder.build()) }
    }
}

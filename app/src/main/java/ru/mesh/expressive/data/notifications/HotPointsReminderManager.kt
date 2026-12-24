package ru.mesh.expressive.data.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.GradeRescueAndPointsHelper
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * R8-safe снимок активной оценки с точкой, сохраняемый локально для офлайн-срабатывания [HotPointsReminderReceiver].
 */
data class CachedHotPointSnapshot(
    @SerializedName("markId")
    val markId: String = "",
    @SerializedName("subject")
    val subject: String = "",
    @SerializedName("displayMark")
    val displayMark: String = ".",
    @SerializedName("pointDateIso")
    val pointDateIso: String = "",
    @SerializedName("topic")
    val topic: String = "",
    @SerializedName("weight")
    val weight: Double = 1.0,
)

/**
 * BroadcastReceiver для #3 «Горящие точки (долги)».
 * Интегратору: зарегистрировать в AndroidManifest.xml как:
 * `<receiver android:name=".data.notifications.HotPointsReminderReceiver" android:exported="false" />`
 */
class HotPointsReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val settings = VibeAdvancedSettingsStore.load(appCtx)
        if (!settings.hotPointsReminderEnabled) {
            HotPointsReminderManager.cancel(appCtx)
            return
        }

        val action = intent?.action
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            HotPointsReminderManager.rescheduleFromCache(appCtx)
            return
        }

        val today = LocalDate.now()
        val todayEpoch = today.toEpochDay()
        val todayIso = today.toString()

        val cached = HotPointsReminderManager.loadCachedSnapshots(appCtx)
        val stillActive = cached.filter { snap ->
            val expEpoch = GradeRescueAndPointsHelper.parseFlexibleEpochDay(snap.pointDateIso)
            expEpoch == null || expEpoch >= todayEpoch
        }
        HotPointsReminderManager.saveCachedSnapshots(appCtx, stillActive)

        // Перепланируем на завтра, если ещё остались активные точки
        if (stillActive.isNotEmpty()) {
            HotPointsReminderManager.scheduleAlarmAtHour(
                context = appCtx,
                hour = settings.hotPointsReminderHour,
                nowMs = System.currentTimeMillis() + 60_000L,
            )
        } else {
            HotPointsReminderManager.cancel(appCtx)
            return
        }

        val forceShow = intent?.getBooleanExtra(HotPointsReminderManager.EXTRA_FORCE_SHOW, false) == true
        if (!forceShow && HotPointsReminderManager.getLastNotifiedDate(appCtx) == todayIso) {
            return
        }

        val content = HotPointsReminderManager.buildNotificationContent(
            snapshots = stillActive,
            todayEpochDay = todayEpoch,
            urgentWithinDays = settings.hotPointsDaysBefore,
        ) ?: return

        if (!HotPointsReminderManager.hasNotificationPermission(appCtx)) return
        HotPointsReminderManager.ensureChannel(appCtx)

        val openIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "MARKS")
        }
        val contentPendingIntent = PendingIntent.getActivity(
            appCtx,
            HotPointsReminderManager.NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val (title, body) = content
        val notification = NotificationCompat.Builder(appCtx, HotPointsReminderManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(appCtx).notify(HotPointsReminderManager.NOTIF_ID, notification)
            HotPointsReminderManager.setLastNotifiedDate(appCtx, todayIso)
        }
    }
}

/**
 * Планировщик напоминаний об истекающих оценках с точкой (#3).
 * Использует точный [AlarmManager] и локальный кэш точек в SharedPreferences (~0% батареи в фоне).
 */
object HotPointsReminderManager {

    private const val TAG = "HotPointsReminder"
    const val PREFS_NAME = "vibe_hot_points_reminder_v1"
    const val CHANNEL_ID = "hot_points_reminder"
    const val ACTION_HOT_POINTS_REMINDER = "ru.mesh.expressive.action.HOT_POINTS_REMINDER"
    const val EXTRA_FORCE_SHOW = "extra_force_show"

    private const val KEY_CACHED_POINTS_JSON = "cached_points_json"
    private const val KEY_LAST_NOTIFIED_DATE = "last_notified_date"
    private const val REQ_CODE = 48301
    internal const val NOTIF_ID = 48311

    private val gson = Gson()

    /**
     * Обновляет кэш активных точек по [subjects] и планирует/отменяет напоминание
     * согласно [VibeAdvancedSettingsStore].
     */
    fun schedule(
        context: Context,
        subjects: List<SubjectSummary>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val appCtx = context.applicationContext
        val settings = VibeAdvancedSettingsStore.current(appCtx)
        val todayEpoch = LocalDate.now().toEpochDay()
        val hotPoints = GradeRescueAndPointsHelper.collectHotPointMarks(
            subjects = subjects,
            todayEpochDay = todayEpoch,
            urgentWithinDays = settings.hotPointsDaysBefore,
        )
        val snapshots = hotPoints.map { item ->
            CachedHotPointSnapshot(
                markId = item.markId,
                subject = item.subject,
                displayMark = item.displayMark,
                pointDateIso = item.pointDateIso,
                topic = item.topic,
                weight = item.weight,
            )
        }
        saveCachedSnapshots(appCtx, snapshots)

        cancel(appCtx)
        if (!settings.hotPointsReminderEnabled || snapshots.isEmpty()) return

        scheduleAlarmAtHour(
            context = appCtx,
            hour = settings.hotPointsReminderHour,
            nowMs = nowMs,
        )
    }

    /**
     * Перепланирует или отменяет напоминание по уже сохранённому кэшу точек
     * (например, при изменении переключателя в Настройках).
     */
    fun rescheduleFromCache(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val appCtx = context.applicationContext
        val settings = VibeAdvancedSettingsStore.current(appCtx)
        cancel(appCtx)
        if (!settings.hotPointsReminderEnabled) return
        val cached = loadCachedSnapshots(appCtx)
        if (cached.isEmpty()) return
        scheduleAlarmAtHour(appCtx, settings.hotPointsReminderHour, nowMs)
    }

    fun cancel(context: Context) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(appCtx, HotPointsReminderReceiver::class.java).apply {
            action = ACTION_HOT_POINTS_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            REQ_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    /**
     * Pure JVM-testable расчёт ближайшего срабатывания напоминания в заданный час.
     */
    fun computeNextTriggerMs(
        hour: Int,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val safeHour = hour.coerceIn(8, 22)
        val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        var targetDate = nowZdt.toLocalDate()
        var candidate = LocalDateTime.of(targetDate, LocalTime.of(safeHour, 0)).atZone(zoneId)
        if (candidate.toInstant().toEpochMilli() <= nowMs + 1_000L) {
            targetDate = targetDate.plusDays(1)
            candidate = LocalDateTime.of(targetDate, LocalTime.of(safeHour, 0)).atZone(zoneId)
        }
        return candidate.toInstant().toEpochMilli()
    }

    /**
     * Pure JVM-testable генерация заголовка и текста уведомления по срочным точкам.
     * Возвращает `null`, если срочных точек в пределах `0..urgentWithinDays` нет.
     */
    fun buildNotificationContent(
        snapshots: List<CachedHotPointSnapshot>,
        todayEpochDay: Long,
        urgentWithinDays: Int,
    ): Pair<String, String>? {
        val safeDays = urgentWithinDays.coerceAtLeast(0)
        val urgent = snapshots
            .mapNotNull { snap ->
                val expEpoch = GradeRescueAndPointsHelper.parseFlexibleEpochDay(snap.pointDateIso)
                    ?: return@mapNotNull null
                val daysLeft = (expEpoch - todayEpochDay).toInt()
                if (daysLeft in 0..safeDays) snap to daysLeft else null
            }
            .sortedWith(compareBy<Pair<CachedHotPointSnapshot, Int>> { it.second }.thenBy { it.first.subject })

        if (urgent.isEmpty()) return null

        val title = if (urgent.size == 1) {
            val first = urgent.first().first
            "Горящая точка: ${first.subject} (${first.displayMark})"
        } else {
            "Горящие точки (${urgent.size}): скоро дедлайн"
        }

        val body = buildString {
            urgent.take(5).forEachIndexed { idx, (snap, daysLeft) ->
                if (idx > 0) append('\n')
                val countdown = GradeRescueAndPointsHelper.formatDaysLeftRu(daysLeft)
                append("• ${snap.subject} (${snap.displayMark}) — $countdown")
                if (snap.topic.isNotBlank()) {
                    append(" · ${snap.topic.take(40)}")
                }
            }
            if (urgent.size > 5) {
                append("\nи ещё ${urgent.size - 5}…")
            }
        }

        return title to body
    }

    internal fun scheduleAlarmAtHour(
        context: Context,
        hour: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerAtMs = computeNextTriggerMs(hour = hour, nowMs = nowMs)
        val intent = Intent(appCtx, HotPointsReminderReceiver::class.java).apply {
            action = ACTION_HOT_POINTS_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            REQ_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to schedule hot points reminder: ${e.message}")
        }
    }

    internal fun loadCachedSnapshots(context: Context?): List<CachedHotPointSnapshot> {
        if (context == null) return emptyList()
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_CACHED_POINTS_JSON, null)
        }.getOrNull() ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<CachedHotPointSnapshot>>() {}.type
            val parsed: List<CachedHotPointSnapshot>? = gson.fromJson(raw, type)
            parsed.orEmpty().filter { it.subject.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    internal fun saveCachedSnapshots(context: Context?, snapshots: List<CachedHotPointSnapshot>) {
        if (context == null) return
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CACHED_POINTS_JSON, gson.toJson(snapshots))
                .apply()
        }
    }

    internal fun getLastNotifiedDate(context: Context): String? = runCatching {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_NOTIFIED_DATE, null)
    }.getOrNull()

    internal fun setLastNotifiedDate(context: Context, dateIso: String) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_NOTIFIED_DATE, dateIso)
                .apply()
        }
    }

    internal fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Горящие точки (долги)",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Напоминания об оценках с точкой перед истечением срока исправления"
            }
            nm.createNotificationChannel(channel)
        }
    }

    internal fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }
}

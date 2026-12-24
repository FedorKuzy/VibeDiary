package ru.mesh.expressive.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.util.CdzSourceKind
import ru.mesh.expressive.util.MarksNotificationManager
import ru.mesh.expressive.util.classifyHomeworkCdz
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

const val ACTION_SOLVE_TOMORROW_CDZ = "ru.mesh.vibediary.ACTION_SOLVE_TOMORROW_CDZ"

/**
 * Pure JVM-testable summary of pending native MЭШ CDZ assignments due tomorrow.
 */
data class TomorrowCdzSummary(
    val tomorrowIso: String,
    val pendingMeshCdzCount: Int,
    val subjects: List<String>,
    val homeworkIds: List<String>,
    val excludedExternalCount: Int = 0
) {
    val hasPendingCdz: Boolean
        get() = pendingMeshCdzCount > 0
}

/**
 * Pure JVM-testable helper that counts pending native MЭШ CDZ assignments for [tomorrowIso],
 * excluding completed items and external non-MЭШ resources (`EXTERNAL_NON_MESH`) via [classifyHomeworkCdz].
 */
fun buildTomorrowCdzSummary(
    homeworks: List<HomeworkItem>,
    tomorrowIso: String
): TomorrowCdzSummary {
    val normalizedTarget = extractIsoDate(tomorrowIso)
    if (normalizedTarget.isBlank() || homeworks.isEmpty()) {
        return TomorrowCdzSummary(
            tomorrowIso = normalizedTarget,
            pendingMeshCdzCount = 0,
            subjects = emptyList(),
            homeworkIds = emptyList(),
            excludedExternalCount = 0
        )
    }

    val subjects = linkedSetOf<String>()
    val homeworkIds = mutableListOf<String>()
    var meshCount = 0
    var excludedExternalCount = 0

    for (hw in homeworks) {
        if (!isHomeworkForTargetDate(hw, normalizedTarget)) continue
        val allTestMaterialsDone = hw.testMaterials.isNotEmpty() && hw.testMaterials.all { it.isDone }
        if (hw.isDone || allTestMaterialsDone) continue

        when (classifyHomeworkCdz(hw)) {
            CdzSourceKind.MESH_CDZ -> {
                meshCount++
                hw.subject.trim().takeIf { it.isNotBlank() }?.let { subjects.add(it) }
                hw.id.trim().takeIf { it.isNotBlank() }?.let { homeworkIds.add(it) }
            }
            CdzSourceKind.EXTERNAL_NON_MESH -> {
                excludedExternalCount++
            }
            CdzSourceKind.NONE -> Unit
        }
    }

    return TomorrowCdzSummary(
        tomorrowIso = normalizedTarget,
        pendingMeshCdzCount = meshCount,
        subjects = subjects.toList(),
        homeworkIds = homeworkIds,
        excludedExternalCount = excludedExternalCount
    )
}

/**
 * Pure JVM-testable helper calculating milliseconds until the next daily occurrence of [hourOfDay]:[minute].
 */
fun computeEveningPlannerInitialDelayMs(
    nowMillis: Long,
    hourOfDay: Int = 19,
    minute: Int = 0,
    zoneId: ZoneId = ZoneId.systemDefault()
): Long {
    val safeHour = hourOfDay.coerceIn(0, 23)
    val safeMinute = minute.coerceIn(0, 59)
    val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
    var next = now
        .withHour(safeHour)
        .withMinute(safeMinute)
        .withSecond(0)
        .withNano(0)
    if (!next.isAfter(now)) {
        next = next.plusDays(1)
    }
    return Duration.between(now, next).toMillis().coerceAtLeast(0L)
}

private fun extractIsoDate(raw: String?): String {
    val clean = raw?.substringBefore("T")?.substringBefore(" ")?.trim().orEmpty()
    return if (clean.length >= 10 && clean[4] == '-' && clean[7] == '-') clean.take(10) else ""
}

private fun isHomeworkForTargetDate(hw: HomeworkItem, targetIso: String): Boolean {
    val dueCandidates = listOf(
        extractIsoDate(hw.rawTargetDate),
        extractIsoDate(hw.rawDueDate),
        extractIsoDate(hw.targetDate),
        extractIsoDate(hw.dueDate)
    ).filter { it.isNotBlank() }

    if (dueCandidates.isNotEmpty()) {
        return targetIso in dueCandidates
    }

    val fallbackDate = extractIsoDate(hw.date)
    if (fallbackDate.isNotBlank()) {
        return fallbackDate == targetIso
    }

    return hw.targetDate.equals("Завтра", ignoreCase = true) ||
        hw.dueDate.equals("Завтра", ignoreCase = true)
}

/**
 * WorkManager worker that checks cached homeworks in the evening and notifies the user
 * when there are pending native MЭШ CDZ assignments due tomorrow, allowing 1-click batch solve.
 */
class CdzEveningPlannerWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false)) {
            return Result.success()
        }
        if (!MarksNotificationManager.hasNotificationPermission(applicationContext)) {
            return Result.success()
        }

        val tomorrowIso = LocalDate.now().plusDays(1).toString()
        if (prefs.getString(KEY_LAST_NOTIFIED_TOMORROW_ISO, null) == tomorrowIso) {
            return Result.success()
        }

        val sessionManager = SessionManager(applicationContext)
        val cachedHomeworks = sessionManager.cachedHomeworkList.orEmpty()
        val summary = ru.mesh.expressive.worker.buildTomorrowCdzSummary(
            homeworks = cachedHomeworks,
            tomorrowIso = tomorrowIso
        )

        if (summary.pendingMeshCdzCount <= 0) {
            return Result.success()
        }

        postTomorrowCdzNotification(applicationContext, summary)
        prefs.edit().putString(KEY_LAST_NOTIFIED_TOMORROW_ISO, tomorrowIso).apply()
        return Result.success()
    }

    companion object {
        const val ACTION_SOLVE_TOMORROW_CDZ = ru.mesh.expressive.worker.ACTION_SOLVE_TOMORROW_CDZ
        const val CHANNEL_ID = "cdz_planner_channel"
        const val PREFS_NAME = "cdz_evening_planner"
        const val WORK_NAME = "cdz_evening_planner_work"
        const val NOTIFICATION_ID = 6842

        private const val KEY_ENABLED = "enabled"
        private const val KEY_HOUR_OF_DAY = "hour_of_day"
        private const val KEY_MINUTE = "minute"
        private const val KEY_LAST_NOTIFIED_TOMORROW_ISO = "last_notified_tomorrow_iso"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Вечерний планировщик ЦДЗ",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Напоминания о невыполненных ЦДЗ МЭШ на завтра"
                }
                nm.createNotificationChannel(channel)
            }
        }

        fun schedule(
            context: Context,
            enabled: Boolean,
            hourOfDay: Int = 19,
            minute: Int = 0
        ) {
            val appCtx = context.applicationContext
            val safeHour = hourOfDay.coerceIn(0, 23)
            val safeMinute = minute.coerceIn(0, 59)

            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .putInt(KEY_HOUR_OF_DAY, safeHour)
                .putInt(KEY_MINUTE, safeMinute)
                .apply()

            val workManager = WorkManager.getInstance(appCtx)
            if (!enabled) {
                workManager.cancelUniqueWork(WORK_NAME)
                return
            }

            ensureChannel(appCtx)
            val initialDelayMs = computeEveningPlannerInitialDelayMs(
                nowMillis = System.currentTimeMillis(),
                hourOfDay = safeHour,
                minute = safeMinute
            )

            val request = PeriodicWorkRequestBuilder<CdzEveningPlannerWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
                .addTag(WORK_NAME)
                .build()

            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.REPLACE,
                request
            )
        }

        fun isEnabled(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false)

        fun getScheduledHour(context: Context): Int =
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_HOUR_OF_DAY, 19)

        fun getScheduledMinute(context: Context): Int =
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_MINUTE, 0)

        fun buildTomorrowCdzSummary(
            homeworks: List<HomeworkItem>,
            tomorrowIso: String
        ): TomorrowCdzSummary =
            ru.mesh.expressive.worker.buildTomorrowCdzSummary(homeworks, tomorrowIso)

        internal fun postTomorrowCdzNotification(
            context: Context,
            summary: TomorrowCdzSummary
        ) {
            if (summary.pendingMeshCdzCount <= 0) return
            if (!MarksNotificationManager.hasNotificationPermission(context)) return

            ensureChannel(context)
            val count = summary.pendingMeshCdzCount
            val title = "На завтра $count ЦДЗ"
            val body = "Нажми, чтобы открыть пакетное авторешение за 1 клик"
            val expandedBody = if (summary.subjects.isNotEmpty()) {
                val subjectsPreview = summary.subjects.take(4).joinToString(", ")
                "$body\nПредметы: $subjectsPreview"
            } else {
                body
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_SOLVE_TOMORROW_CDZ
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_tab", "HOMEWORK")
                putExtra("tomorrow_iso", summary.tomorrowIso)
                putExtra("pending_cdz_count", count)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_small)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(expandedBody))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            try {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            } catch (_: SecurityException) {
            }
        }
    }
}

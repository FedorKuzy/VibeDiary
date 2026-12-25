package ru.mesh.expressive.util

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.ClassResultsDTO
import ru.mesh.expressive.data.model.DetailedMarkResponseDTO
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshot
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import ru.mesh.expressive.service.MarksSyncJobService
import ru.mesh.expressive.service.MarksSyncReceiver
import ru.mesh.expressive.worker.MeshPushWatchdogWorker
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

data class SubjectAverageShift(
    val beforeAvg: Double?,
    val afterAvg: Double?,
    val periodTitle: String? = null
) {
    val delta: Double?
        get() = if (beforeAvg != null && afterAvg != null && beforeAvg > 0.0 && afterAvg > 0.0) {
            afterAvg - beforeAvg
        } else null
}

data class ClassRankShift(
    val previousRank: Int,
    val currentRank: Int
) {
    /**
     * Положительная дельта означает рост в рейтинге (например, #6 -> #5 = +1).
     * Отрицательная дельта означает снижение (например, #5 -> #7 = -2).
     */
    val delta: Int
        get() = previousRank - currentRank
}

data class RichNotificationText(
    val title: String,
    val shortBody: String,
    val expandedBody: String
)

enum class MeshFeedEventCategory {
    MARK,
    FINAL_MARK,
    HOMEWORK,
    SCHEDULE,
    ATTENDANCE,
    MOSKVENOK,
    OTHER
}

data class ParsedMeshFeedEvent(
    val eventType: String,
    val category: MeshFeedEventCategory,
    val channel: String,
    val openTab: String,
    val dedupKey: String,
    val title: String,
    val shortBody: String,
    val expandedBody: String = shortBody,
    val highPriority: Boolean = true
)

data class BackgroundReliabilityStatus(
    val ignoringBatteryOptimizations: Boolean,
    val canScheduleExactAlarms: Boolean,
    val hasNotificationPermission: Boolean
)

object MarksNotificationManager {

    private data class PendingMarkNotification(
        val channel: String,
        val dedupKey: String,
        val title: String,
        val shortBody: String,
        val expandedBody: String = shortBody,
        val openTab: String = "MARKS",
        val highPriority: Boolean = (channel == CHANNEL_UPDATES || channel == CHANNEL_MESH_EVENTS),
        val markId: Long? = null,
        val subjectName: String? = null,
        val markDateIso: String? = null
    )

    const val CHANNEL_UPDATES = "marks_updates"
    const val CHANNEL_ALERTS = "marks_alerts"
    const val CHANNEL_MESH_EVENTS = "mesh_events_push"
    const val EXTRA_DEEP_LINK_MARK_ID = "deep_link_mark_id"
    const val EXTRA_DEEP_LINK_SUBJECT = "deep_link_subject"
    const val EXTRA_DEEP_LINK_MARK_DATE = "deep_link_mark_date"
    const val MIN_POLL_INTERVAL_MINUTES = 2
    const val OVERNIGHT_POLL_INTERVAL_MINUTES = 30
    private const val JOB_ID = 4201
    private const val NOTIFICATIONS_SEARCH_BACKOFF_MS = 10L * 60L * 1000L
    private const val MARK_DETAILS_TIMEOUT_MS = 2500L
    private const val MAX_CLASS_RESULTS_FETCHES_PER_SYNC = 3
    private const val MAX_SEEN_IDS = 3000
    private const val MIN_POLL_GAP_MS = 8_000L

    private val gson = Gson()
    private val seenIdsLock = Any()
    private val pollInFlight = AtomicBoolean(false)
    private val classResultsCache = ConcurrentHashMap<Long, ClassResultsDTO>()

    private val sharedBaseHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val markDetailsHttpClient: OkHttpClient by lazy {
        sharedBaseHttpClient.newBuilder()
            .connectTimeout(MARK_DETAILS_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(MARK_DETAILS_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(MARK_DETAILS_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    @Volatile
    private var notificationsSearchBackoffUntilMs: Long = 0L

    @Volatile
    private var lastPollSuccessMs: Long = 0L

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val updatesChannel = NotificationChannel(
                CHANNEL_UPDATES,
                "Оценки",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Мгновенные уведомления о новых, удалённых и исправленных оценках"
                enableVibration(true)
                enableLights(true)
                setShowBadge(true)
            }
            val meshEventsChannel = NotificationChannel(
                CHANNEL_MESH_EVENTS,
                "События МЭШ (пуши)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Быстрые push-уведомления обо всех событиях МЭШ: итоговые, ДЗ, расписание, посещаемость и Москвёнок"
                enableVibration(true)
                enableLights(true)
                setShowBadge(true)
            }
            val alertsChannel = NotificationChannel(
                CHANNEL_ALERTS,
                "Точки и итоги",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Напоминания об истекающих точках, днях рождения и сводках"
            }
            nm.createNotificationChannel(updatesChannel)
            nm.createNotificationChannel(meshEventsChannel)
            nm.createNotificationChannel(alertsChannel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Адаптивный интервал опроса ленты МЭШ:
     * - Активный день (07:30..21:30): быстрый пуш-интервал пользователя (минимум 2 мин).
     * - Ночью (21:30..07:30) или в тихие часы (22:00..08:00): автоматическое замедление до 30 мин
     *   для бережного расхода батареи и защиты от лимитов МЭШ.
     */
    fun resolveEffectivePollIntervalMinutes(
        configuredMin: Int,
        hourOfDay: Int,
        minuteOfHour: Int = 0,
        quietHoursEnabled: Boolean = false
    ): Int {
        val clamped = configuredMin.coerceAtLeast(MIN_POLL_INTERVAL_MINUTES)
        val safeHour = hourOfDay.coerceIn(0, 23)
        val safeMinute = minuteOfHour.coerceIn(0, 59)
        val totalMinutes = safeHour * 60 + safeMinute
        val isActiveDaytime = totalMinutes in (7 * 60 + 30) until (21 * 60 + 30)
        val isQuietHour = quietHoursEnabled && (safeHour >= 22 || safeHour < 8)
        return if (!isActiveDaytime || isQuietHour) {
            maxOf(clamped, OVERNIGHT_POLL_INTERVAL_MINUTES)
        } else {
            clamped
        }
    }

    fun schedulePolling(context: Context, sessionManager: SessionManager) {
        schedulePeriodicSync(context, sessionManager)
    }

    /**
     * Перезаводит только быструю цепочку AlarmManager (вызывается из WorkManager-watchdog,
     * чтобы не перезапускать сам WorkManager).
     */
    fun scheduleExactAlarmOnly(context: Context, sessionManager: SessionManager) {
        val appCtx = context.applicationContext
        val alarmMgr = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val alarmIntent = PendingIntent.getBroadcast(
            appCtx,
            JOB_ID,
            Intent(appCtx, MarksSyncReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (!sessionManager.marksNotifyEnabled) {
            runCatching { alarmMgr.cancel(alarmIntent) }
            return
        }

        val nowCal = Calendar.getInstance()
        val effectiveMin = resolveEffectivePollIntervalMinutes(
            configuredMin = sessionManager.marksNotifyIntervalMin,
            hourOfDay = nowCal.get(Calendar.HOUR_OF_DAY),
            minuteOfHour = nowCal.get(Calendar.MINUTE),
            quietHoursEnabled = sessionManager.marksNotifyQuietHours
        )
        val intervalMs = effectiveMin * 60_000L
        sessionManager.marksNotifyNextAlarmMs = System.currentTimeMillis() + intervalMs

        val triggerAt = SystemClock.elapsedRealtime() + intervalMs
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmMgr.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
        try {
            if (canExact) {
                alarmMgr.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    alarmIntent
                )
            } else {
                alarmMgr.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    alarmIntent
                )
            }
        } catch (_: SecurityException) {
            runCatching {
                alarmMgr.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    alarmIntent
                )
            }
        } catch (_: Throwable) {
            runCatching {
                alarmMgr.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    alarmIntent
                )
            }
        }
    }

    /**
     * Двухслойное планирование фонового мониторинга МЭШ:
     * 1) AlarmManager (`setExactAndAllowWhileIdle`) — быстрый пуш-опрос (2–5 мин днём, 30 мин ночью).
     * 2) WorkManager PeriodicWorkRequest (15 мин, KEEP) — страхующий watchdog, который переживает
     *    Doze / Samsung One UI / свайп из недавних / перезагрузку и восстанавливает цепочку AlarmManager.
     */
    fun schedulePeriodicSync(context: Context, sessionManager: SessionManager) {
        val appCtx = context.applicationContext
        val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
        val alarmMgr = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val alarmIntent = PendingIntent.getBroadcast(
            appCtx,
            JOB_ID,
            Intent(appCtx, MarksSyncReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (!sessionManager.marksNotifyEnabled) {
            runCatching { scheduler?.cancel(JOB_ID) }
            runCatching { alarmMgr?.cancel(alarmIntent) }
            MeshPushWatchdogWorker.cancel(appCtx)
            return
        }

        // Отменяем старый JobScheduler, чтобы не дублировать вызовы рядом с AlarmManager + WorkManager
        runCatching { scheduler?.cancel(JOB_ID) }
        scheduleExactAlarmOnly(appCtx, sessionManager)
        MeshPushWatchdogWorker.schedule(appCtx)
    }

    fun cancelPeriodicSync(context: Context) {
        val appCtx = context.applicationContext
        val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
        runCatching { scheduler?.cancel(JOB_ID) }
        val alarmMgr = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val alarmIntent = PendingIntent.getBroadcast(
            appCtx,
            JOB_ID,
            Intent(appCtx, MarksSyncReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching { alarmMgr?.cancel(alarmIntent) }
        MeshPushWatchdogWorker.cancel(appCtx)
    }

    fun checkBackgroundReliability(context: Context): BackgroundReliabilityStatus {
        val appCtx = context.applicationContext
        val powerManager = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = runCatching {
            powerManager?.isIgnoringBatteryOptimizations(appCtx.packageName) == true
        }.getOrDefault(false)
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val canExactAlarms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager?.canScheduleExactAlarms() == true }.getOrDefault(false)
        } else {
            true
        }
        return BackgroundReliabilityStatus(
            ignoringBatteryOptimizations = ignoringBattery,
            canScheduleExactAlarms = canExactAlarms,
            hasNotificationPermission = hasNotificationPermission(appCtx)
        )
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val pkgUri = Uri.parse("package:${context.packageName}")
        val intents = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
        )
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return
        }
    }

    fun openExactAlarmSettings(context: Context) {
        val pkgUri = Uri.parse("package:${context.packageName}")
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri))
            }
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri))
        }
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return
        }
    }

    // ==================== PURE PERIOD, AVERAGE & FORMATTING HELPERS ====================

    /**
     * Определяет, является ли период сводным/годовым («Год», «Учебный год», «Итог», «Экзамен»),
     * чтобы не смешивать его с учебными периодами («1 полугодие», «2 четверть», «3 триместр»).
     */
    fun isAggregatePeriodTitle(title: String): Boolean {
        val lower = title.trim().lowercase(Locale.ROOT)
        if (lower.isBlank()) return false
        if (lower.contains("полугод") ||
            lower.contains("четверт") ||
            lower.contains("триместр") ||
            lower.contains("модул") ||
            lower.contains("семестр")
        ) {
            return false
        }
        return lower == "год" ||
            lower.contains("учебный год") ||
            lower.contains("весь год") ||
            lower.contains("годов") ||
            lower.contains("итог") ||
            lower.contains("экзамен")
    }

    /**
     * Выбирает активный учебный период (например, «1 полугодие» или «2 триместр»),
     * исключая сводные/годовые периоды и выбирая наиболее узкий период по датам.
     */
    fun resolveActivePeriod(
        periods: List<SubjectPeriodInfo>,
        referenceDateIso: String?,
        todayIso: String,
        targetMarkId: String? = null,
        periodMode: String = "AUTO"
    ): SubjectPeriodInfo? {
        if (periods.isEmpty()) return null
        val modeFiltered = if (SubjectSummary.periodKeywordForMode(periodMode) != null) {
            periods.filter { SubjectSummary.matchesStudyPeriodMode(it.title, periodMode) }
        } else {
            periods
        }
        if (modeFiltered.isEmpty()) return null
        val nonAggregate = modeFiltered.filterNot { isAggregatePeriodTitle(it.title) }
        val candidates = nonAggregate.ifEmpty { modeFiltered }

        val normRefDate = MarksChangeLogStore.normalizeIsoDate(referenceDateIso)
        val normToday = MarksChangeLogStore.normalizeIsoDate(todayIso)

        fun spanDays(p: SubjectPeriodInfo): Long {
            val s = MarksChangeLogStore.normalizeIsoDate(p.startDate)
            val e = MarksChangeLogStore.normalizeIsoDate(p.endDate)
            return try {
                if (s.length >= 10 && e.length >= 10) {
                    ChronoUnit.DAYS.between(LocalDate.parse(s.take(10)), LocalDate.parse(e.take(10)))
                        .coerceAtLeast(0L)
                } else Long.MAX_VALUE
            } catch (_: Exception) {
                Long.MAX_VALUE
            }
        }

        fun containsDate(p: SubjectPeriodInfo, dateIso: String): Boolean {
            if (dateIso.length < 10) return false
            val s = MarksChangeLogStore.normalizeIsoDate(p.startDate)
            val e = MarksChangeLogStore.normalizeIsoDate(p.endDate)
            return s.length >= 10 && e.length >= 10 && dateIso.take(10) in s.take(10)..e.take(10)
        }

        // 1. Период, содержащий дату самой оценки (устойчиво к каникулам и ретро-оценкам)
        if (normRefDate.length >= 10) {
            val byRefDate = candidates.filter { containsDate(it, normRefDate) }
            if (byRefDate.isNotEmpty()) {
                return byRefDate.minByOrNull { spanDays(it) }
            }
        }

        // 2. Период, в списке оценок которого явно лежит целевая оценка по ID
        val cleanTargetId = targetMarkId?.trim().orEmpty()
        if (cleanTargetId.isNotBlank()) {
            val byMarkId = candidates.firstOrNull { p ->
                p.marks.any { it.id.trim() == cleanTargetId }
            }
            if (byMarkId != null) return byMarkId
        }

        // 3. Период, содержащий сегодняшнюю дату
        if (normToday.length >= 10) {
            val byToday = candidates.filter { containsDate(it, normToday) }
            if (byToday.isNotEmpty()) {
                return byToday.minByOrNull { spanDays(it) }
            }
            // 4. Во время каникул — последний уже начавшийся период (например, завершающееся 1 полугодие)
            val startedNotFuture = candidates.filter { p ->
                val s = MarksChangeLogStore.normalizeIsoDate(p.startDate)
                s.length >= 10 && s.take(10) <= normToday.take(10)
            }
            if (startedNotFuture.isNotEmpty()) {
                return startedNotFuture.maxByOrNull { MarksChangeLogStore.normalizeIsoDate(it.startDate) }
            }
        }

        // 5. Fallback: последний период с оценками или последний учебный период
        return candidates.lastOrNull { it.marks.isNotEmpty() } ?: candidates.lastOrNull()
    }

    /**
     * Извлекает оценки строго за активный учебный период (например, 1 полугодие),
     * не подмешивая оценки из других периодов и не копируя устаревшие оценки из referencePeriods.
     */
    fun extractActivePeriodMarks(
        subj: SubjectSummary,
        referencePeriods: List<SubjectPeriodInfo> = emptyList(),
        referenceDateIso: String? = null,
        todayIso: String = LocalDate.now().toString(),
        targetMarkId: String? = null,
        periodMode: String = "AUTO"
    ): Pair<List<MarkItem>, SubjectPeriodInfo?> {
        val hasExplicitMode = SubjectSummary.periodKeywordForMode(periodMode) != null
        val ownPeriods = if (hasExplicitMode) {
            subj.periods.filter { SubjectSummary.matchesStudyPeriodMode(it.title, periodMode) }
        } else {
            subj.periods
        }
        val filteredRefPeriods = if (hasExplicitMode) {
            referencePeriods.filter { SubjectSummary.matchesStudyPeriodMode(it.title, periodMode) }
        } else {
            referencePeriods
        }
        val fromOwn = ownPeriods.isNotEmpty()
        val periods = if (fromOwn) ownPeriods else filteredRefPeriods
        val activePeriod = resolveActivePeriod(
            periods = periods,
            referenceDateIso = referenceDateIso,
            todayIso = todayIso,
            targetMarkId = targetMarkId,
            periodMode = periodMode
        ) ?: return subj.marks to null

        val pStart = MarksChangeLogStore.normalizeIsoDate(activePeriod.startDate)
        val pEnd = MarksChangeLogStore.normalizeIsoDate(activePeriod.endDate)
        val hasDateRange = pStart.length >= 10 && pEnd.length >= 10

        val periodMarksByDate = if (hasDateRange) {
            subj.marks.filter { m ->
                val d = MarksChangeLogStore.normalizeIsoDate(m.date)
                d.length >= 10 && d.take(10) in pStart.take(10)..pEnd.take(10)
            }
        } else {
            emptyList()
        }

        if (!fromOwn) {
            // referencePeriods могут быть из старого снапшота или CorePeriods — берём только их границы дат!
            return (if (hasDateRange) periodMarksByDate else subj.marks) to activePeriod
        }

        val basePeriodMarks = if (hasDateRange) {
            activePeriod.marks.filter { m ->
                val d = MarksChangeLogStore.normalizeIsoDate(m.date)
                d.isBlank() || (d.length >= 10 && d.take(10) in pStart.take(10)..pEnd.take(10))
            }
        } else {
            activePeriod.marks
        }

        val merged = when {
            basePeriodMarks.isNotEmpty() && periodMarksByDate.isNotEmpty() -> {
                // Предпочитаем свежие объекты из subj.marks, дополняя оценками только из activePeriod.marks
                val freshByKey = MarksChangeLogStore.buildNormalizedMarksMap(subj.subject, periodMarksByDate)
                val baseByKey = MarksChangeLogStore.buildNormalizedMarksMap(subj.subject, basePeriodMarks)
                val combined = LinkedHashMap<String, MarkItem>(freshByKey.size + baseByKey.size)
                combined.putAll(baseByKey)
                combined.putAll(freshByKey)
                combined.values.toList()
            }
            basePeriodMarks.isNotEmpty() -> basePeriodMarks
            hasDateRange -> periodMarksByDate
            else -> subj.marks
        }
        return merged to activePeriod
    }

    /**
     * Извлекает числовое значение оценки (2..5) для расчёта среднего балла.
     * Строго исключает неистёкшие точки (`.`, `2.` с будущим pointDate) и нечисловые статусы (`См`, `Н/А`, `Осв`, `З`, `Н`),
     * даже если в модели `MarkItem.value` осталось дефолтное значение `5`.
     */
    fun parseNumericMarkForAverage(
        mark: MarkItem,
        todayIso: String = LocalDate.now().toString()
    ): Int? {
        val raw = mark.rawValue.trim()
        val isPt = MarksChangeLogStore.isPointMark(mark)
        if (isPt) {
            if (!isPointExpiredOnDate(mark, todayIso)) return null
            val parsedFromRaw = raw.removeSuffix(".").removeSuffix("*").trim().toIntOrNull()?.takeIf { it in 2..5 }
            return parsedFromRaw ?: mark.value.takeIf { it in 2..5 } ?: 2
        }
        if (raw.isNotBlank()) {
            val cleaned = raw.removeSuffix("*").trim()
            return cleaned.toIntOrNull()?.takeIf { it in 2..5 }
        }
        return mark.value.takeIf { it in 2..5 }
    }

    private fun isPointExpiredOnDate(mark: MarkItem, todayIso: String): Boolean {
        val normToday = MarksChangeLogStore.normalizeIsoDate(todayIso)
        if (normToday.length < 10) return mark.isPointExpired
        val pDate = MarksChangeLogStore.normalizeIsoDate(mark.pointDate)
        if (pDate.length >= 10) {
            return pDate.take(10) < normToday.take(10)
        }
        val mDate = MarksChangeLogStore.normalizeIsoDate(mark.date)
        if (mDate.length >= 10) {
            return try {
                val exp = LocalDate.parse(mDate.take(10)).plusDays(14)
                val today = LocalDate.parse(normToday.take(10))
                exp.isBefore(today)
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    /**
     * Вычисляет точный средневзвешенный (или обычный) балл по переданному списку оценок периода.
     */
    fun computePeriodAverage(
        marks: List<MarkItem>,
        showWeighted: Boolean,
        todayIso: String = LocalDate.now().toString()
    ): Double? {
        var weightedSum = 0.0
        var totalWeight = 0.0
        var count = 0
        for (mark in marks) {
            val numeric = parseNumericMarkForAverage(mark, todayIso) ?: continue
            val w = if (showWeighted) MarksChangeLogStore.normalizeWeight(mark.weight) else 1.0
            weightedSum += numeric * w
            totalWeight += w
            count++
        }
        if (count == 0 || totalWeight <= 0.0) return null
        return weightedSum / totalWeight
    }

    private fun computeWeightedSumAndTotalWeightClean(
        marks: List<MarkItem>,
        showWeighted: Boolean,
        todayIso: String
    ): Pair<Double, Double> {
        var sum = 0.0
        var totalWeight = 0.0
        for (mark in marks) {
            val numeric = parseNumericMarkForAverage(mark, todayIso) ?: continue
            val w = if (showWeighted) MarksChangeLogStore.normalizeWeight(mark.weight) else 1.0
            sum += numeric * w
            totalWeight += w
        }
        return sum to totalWeight
    }

    fun computeSubjectAverageShiftForNewMark(
        subj: SubjectSummary,
        newMark: MarkItem,
        showWeighted: Boolean,
        todayIso: String = LocalDate.now().toString(),
        referencePeriods: List<SubjectPeriodInfo> = emptyList(),
        excludeNewMarkKeys: Set<String> = emptySet(),
        periodMode: String = "AUTO"
    ): SubjectAverageShift {
        val newMarkKey = MarksChangeLogStore.markUniqueKey(subj.subject, newMark)
        val (scopedMarks, period) = extractActivePeriodMarks(
            subj = subj,
            referencePeriods = referencePeriods,
            referenceDateIso = newMark.date,
            todayIso = todayIso,
            targetMarkId = newMark.id,
            periodMode = periodMode
        )
        val scopedMap = MarksChangeLogStore.buildNormalizedMarksMap(subj.subject, scopedMarks)
        val filteredAfter = LinkedHashMap<String, MarkItem>(scopedMap.size + 1)
        for ((k, m) in scopedMap) {
            if (k !in excludeNewMarkKeys) {
                filteredAfter[k] = m
            }
        }
        if (newMarkKey !in filteredAfter) {
            filteredAfter[newMarkKey] = newMark
        }
        val afterList = filteredAfter.values.toList()
        val beforeList = filteredAfter.filterKeys { it != newMarkKey }.values.toList()

        val beforeAvg = computePeriodAverage(beforeList, showWeighted, todayIso)
        val afterAvg = computePeriodAverage(afterList, showWeighted, todayIso)
        return SubjectAverageShift(
            beforeAvg = beforeAvg,
            afterAvg = afterAvg,
            periodTitle = period?.title?.takeIf { it.isNotBlank() }
        )
    }

    fun computeSubjectAverageShiftForEditedMark(
        subj: SubjectSummary,
        oldMark: MarkItem,
        newMark: MarkItem,
        showWeighted: Boolean,
        todayIso: String = LocalDate.now().toString(),
        referencePeriods: List<SubjectPeriodInfo> = emptyList(),
        periodMode: String = "AUTO"
    ): SubjectAverageShift {
        val key = MarksChangeLogStore.markUniqueKey(subj.subject, newMark)
        val (scopedMarks, period) = extractActivePeriodMarks(
            subj = subj,
            referencePeriods = referencePeriods,
            referenceDateIso = newMark.date,
            todayIso = todayIso,
            targetMarkId = newMark.id,
            periodMode = periodMode
        )
        val scopedMap = MarksChangeLogStore.buildNormalizedMarksMap(subj.subject, scopedMarks)
        scopedMap[key] = newMark
        val afterList = scopedMap.values.toList()

        val beforeMap = LinkedHashMap(scopedMap)
        beforeMap[key] = oldMark
        val beforeList = beforeMap.values.toList()

        return SubjectAverageShift(
            beforeAvg = computePeriodAverage(beforeList, showWeighted, todayIso),
            afterAvg = computePeriodAverage(afterList, showWeighted, todayIso),
            periodTitle = period?.title?.takeIf { it.isNotBlank() }
        )
    }

    fun computeSubjectAverageShiftForDeletedMark(
        subj: SubjectSummary,
        deletedMark: MarkItem,
        showWeighted: Boolean,
        todayIso: String = LocalDate.now().toString(),
        referencePeriods: List<SubjectPeriodInfo> = emptyList(),
        periodMode: String = "AUTO"
    ): SubjectAverageShift {
        val key = MarksChangeLogStore.markUniqueKey(subj.subject, deletedMark)
        val (scopedMarks, period) = extractActivePeriodMarks(
            subj = subj,
            referencePeriods = referencePeriods,
            referenceDateIso = deletedMark.date,
            todayIso = todayIso,
            targetMarkId = deletedMark.id,
            periodMode = periodMode
        )
        val afterMap = MarksChangeLogStore.buildNormalizedMarksMap(subj.subject, scopedMarks)
        afterMap.remove(key)
        val afterList = afterMap.values.toList()

        val beforeMap = LinkedHashMap(afterMap)
        beforeMap[key] = deletedMark
        val beforeList = beforeMap.values.toList()

        return SubjectAverageShift(
            beforeAvg = computePeriodAverage(beforeList, showWeighted, todayIso),
            afterAvg = computePeriodAverage(afterList, showWeighted, todayIso),
            periodTitle = period?.title?.takeIf { it.isNotBlank() }
        )
    }

    fun formatMarkHeadline(
        subject: String,
        markDisplay: String,
        weight: Double,
        controlForm: String? = null,
        showWeight: Boolean = true
    ): String {
        val cleanSubject = subject.trim().ifBlank { "Предмет" }
        val cleanMark = markDisplay.trim().ifBlank { "?" }
        val weightPart = if (showWeight) MarksChangeLogStore.formatWeightBadge(weight) else ""
        val formPart = controlForm?.trim()?.takeIf { it.isNotBlank() }?.let { " — $it" } ?: ""
        return "$cleanSubject: $cleanMark$weightPart$formPart"
    }

    fun formatSubjectAverageShiftLine(shift: SubjectAverageShift?): String? {
        val after = shift?.afterAvg?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val afterStr = String.format(Locale.US, "%.2f", after)
        val before = shift.beforeAvg?.takeIf { it.isFinite() && it > 0.0 }
        return if (before != null && abs(after - before) >= 0.005) {
            val beforeStr = String.format(Locale.US, "%.2f", before)
            val diff = after - before
            val sign = if (diff >= 0.0) "+" else "-"
            val diffStr = String.format(Locale.US, "%.2f", abs(diff))
            "Средний по предмету: $beforeStr → $afterStr ($sign$diffStr)"
        } else {
            "Средний по предмету: $afterStr"
        }
    }

    fun formatClassRankShiftLine(shift: ClassRankShift?): String? {
        if (shift == null || shift.previousRank <= 0 || shift.currentRank <= 0) return null
        if (shift.previousRank == shift.currentRank) return null
        val delta = shift.delta
        val sign = if (delta > 0) "+" else "-"
        return "Рейтинг класса: #${shift.previousRank} → #${shift.currentRank} ($sign${abs(delta)})"
    }

    fun resolveClassRankShiftFromSnapshots(
        snapshots: List<ClassmateRatingSnapshot>,
        currentUserRankOverride: Int? = null,
        currentProfileId: Long = 0L,
        currentPersonId: String = ""
    ): ClassRankShift? {
        val cleanPersonId = currentPersonId.trim()
        val datedRanks = snapshots
            .sortedBy { it.dateIso }
            .mapNotNull { snap ->
                val me = snap.entries.firstOrNull { e ->
                    e.isCurrentUser ||
                        (currentProfileId > 0L && e.profileId == currentProfileId) ||
                        (cleanPersonId.isNotBlank() && e.personId.equals(cleanPersonId, ignoreCase = true))
                }
                val rank = me?.rankPlace?.takeIf { it > 0 } ?: return@mapNotNull null
                snap.dateIso to rank
            }

        val overrideRank = currentUserRankOverride?.takeIf { it > 0 }
        if (overrideRank != null && datedRanks.isNotEmpty()) {
            val latestSnapRank = datedRanks.last().second
            if (latestSnapRank != overrideRank) {
                return ClassRankShift(previousRank = latestSnapRank, currentRank = overrideRank)
            }
        }
        if (datedRanks.size >= 2) {
            val prev = datedRanks[datedRanks.lastIndex - 1].second
            val curr = datedRanks.last().second
            if (prev != curr) {
                return ClassRankShift(previousRank = prev, currentRank = curr)
            }
        }
        return null
    }

    fun formatClassHistogramLine(classResults: ClassResultsDTO?): String? {
        if (classResults == null) return null
        val distributions = classResults.marksDistributions.orEmpty()
        if (distributions.isEmpty()) return null

        val declaredTotal = classResults.totalStudents?.takeIf { it > 0 }
        val countsByMark = LinkedHashMap<String, Int>()
        for (item in distributions) {
            val label = item.markValue?.five?.takeIf { it in 1..5 }?.toString()
                ?: item.markValue?.origin?.trim()?.takeIf { it.isNotBlank() }
                ?: continue
            val pct = item.percentageOfStudents
            val count = item.numberOfStudents?.takeIf { it > 0 }
                ?: (if (declaredTotal != null && pct != null && pct > 0) {
                    ((pct * declaredTotal) / 100.0).roundToInt().takeIf { it > 0 }
                } else null)
                ?: continue
            countsByMark[label] = (countsByMark[label] ?: 0) + count
        }
        if (countsByMark.isEmpty()) return null

        val sorted = countsByMark.entries.sortedWith(
            compareByDescending<Map.Entry<String, Int>> { it.key.toIntOrNull() ?: Int.MIN_VALUE }
                .thenBy { it.key }
        )
        val total = declaredTotal ?: sorted.sumOf { it.value }
        val buckets = sorted.joinToString(" • ") { "${it.key}×${it.value}" }
        return "Класс за работу: $buckets (всего $total)"
    }

    fun buildRichMarkNotificationText(
        headline: String,
        subtitle: String,
        avgShift: SubjectAverageShift? = null,
        rankShift: ClassRankShift? = null,
        classResults: ClassResultsDTO? = null,
        topic: String? = null,
        comment: String? = null,
        whatIfLine: String? = null,
        showDetails: Boolean = true,
        showGpaDelta: Boolean = true
    ): RichNotificationText {
        val lines = mutableListOf<String>()
        if (subtitle.isNotBlank()) {
            lines.add(subtitle.trim())
        }
        if (showDetails) {
            val cleanTopic = topic?.trim().orEmpty()
            if (cleanTopic.isNotBlank() && !headline.contains(cleanTopic, ignoreCase = true)) {
                lines.add(cleanTopic)
            }
        }
        if (showGpaDelta) {
            formatSubjectAverageShiftLine(avgShift)?.let { lines.add(it) }
        }
        formatClassRankShiftLine(rankShift)?.let { lines.add(it) }
        if (showDetails) {
            formatClassHistogramLine(classResults)?.let { lines.add(it) }
            val cleanComment = comment?.trim().orEmpty()
            if (cleanComment.isNotBlank()) {
                val snippet = if (cleanComment.length > 120) cleanComment.take(117).trimEnd() + "..." else cleanComment
                lines.add("Комментарий: $snippet")
            }
        }
        if (showGpaDelta && !whatIfLine.isNullOrBlank()) {
            lines.add(whatIfLine.trim())
        }

        val expandedBody = lines.joinToString("\n").ifBlank { subtitle.ifBlank { headline } }
        val shortBody = when {
            lines.size >= 2 && lines[0].length < 48 && lines[1].startsWith("Средний по предмету:") ->
                "${lines[0]} • ${lines[1]}"
            lines.isNotEmpty() -> lines.first()
            else -> subtitle.ifBlank { headline }
        }
        return RichNotificationText(
            title = headline,
            shortBody = shortBody,
            expandedBody = expandedBody
        )
    }

    // ==================== CACHED RANK & BEST-EFFORT CLASS RESULTS ====================

    private fun resolveCachedClassRankShift(
        context: Context,
        sessionManager: SessionManager
    ): ClassRankShift? = runCatching {
        val currentProfileId = sessionManager.profileId.toLongOrNull() ?: 0L
        val currentPersonId = sessionManager.cachedProfile?.contingentGuid.orEmpty()
        val cachedLiveRank = sessionManager.cachedAcademicClassRanks
            ?.firstOrNull { it.isCurrentUser }
            ?.rankPlace
            ?.takeIf { it > 0 }

        val yearSnaps = ClassmateRatingDeltaStore.listSnapshots(
            context = context,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL
        )
        resolveClassRankShiftFromSnapshots(
            snapshots = yearSnaps,
            currentUserRankOverride = cachedLiveRank,
            currentProfileId = currentProfileId,
            currentPersonId = currentPersonId
        )?.let { return@runCatching it }

        val monthSnaps = ClassmateRatingDeltaStore.listSnapshots(
            context = context,
            period = RatingDeltaPeriod.MONTH,
            subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL
        )
        resolveClassRankShiftFromSnapshots(
            snapshots = monthSnaps,
            currentUserRankOverride = cachedLiveRank,
            currentProfileId = currentProfileId,
            currentPersonId = currentPersonId
        )?.let { return@runCatching it }

        val weekly = RatingHistoryStore.listHistory(context)
        if (weekly.size >= 2) {
            val sorted = weekly.sortedBy { it.weekKey }
            val prev = sorted[sorted.lastIndex - 1].rank
            val curr = sorted.last().rank
            if (prev > 0 && curr > 0 && prev != curr) {
                return@runCatching ClassRankShift(previousRank = prev, currentRank = curr)
            }
        }
        null
    }.getOrNull()

    private fun isMainThread(): Boolean {
        return runCatching { Looper.myLooper() == Looper.getMainLooper() }.getOrDefault(false)
    }

    private fun fetchClassResultsBestEffort(
        sessionManager: SessionManager,
        markId: Long
    ): ClassResultsDTO? {
        if (markId <= 0L) return null
        classResultsCache[markId]?.let { return it }
        if (isMainThread()) return null
        return runCatching {
            val region = sessionManager.getActiveRegion()
            if (region.isGosuslugiProvider) return@runCatching null
            if (ru.mesh.expressive.data.remote.MeshAntiFraudGuard.isRateLimited()) return@runCatching null
            val rawToken = sessionManager.authToken?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val authToken = ru.mesh.expressive.data.local.TokenUtils.normalizeRawToken(rawToken)
            if (authToken.isBlank() || ru.mesh.expressive.data.local.TokenUtils.isJwtExpired(authToken)) {
                return@runCatching null
            }
            val personId = sessionManager.cachedProfile?.contingentGuid?.trim().orEmpty()
            if (personId.isBlank()) return@runCatching null
            val profileId = sessionManager.profileId

            val client = markDetailsHttpClient

            val baseReq = Request.Builder()
                .url("https://school.mos.ru/api/family/mobile/v1/marks/$markId?person_id=$personId")
                .get()
                .addHeader("Authorization", "Bearer $authToken")
                .addHeader("Auth-Token", authToken)
                .addHeader("Profile-Id", profileId)
                .addHeader("X-Mes-Subsystem", region.mesSubsystem)
                .addHeader("client-type", "diary-mobile")
                .build()
            val req = ru.mesh.expressive.data.remote.MeshNetworkClient.applyRegionAndAuthHeaders(
                request = baseReq,
                region = region,
                collegeRoleId = ru.mesh.expressive.data.remote.RegionRegistry.collegeRoleId
            )
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@use null
                val detailed = gson.fromJson(body, DetailedMarkResponseDTO::class.java)
                val cr = detailed?.classResults
                if (cr != null && !cr.marksDistributions.isNullOrEmpty()) {
                    if (classResultsCache.size > 128) classResultsCache.clear()
                    classResultsCache[markId] = cr
                }
                cr
            }
        }.getOrNull()
    }

    private fun buildCoreFallbackPeriods(sessionManager: SessionManager): List<SubjectPeriodInfo> {
        val periodMode = sessionManager.studyPeriodMode
        val hasExplicitMode = SubjectSummary.periodKeywordForMode(periodMode) != null
        return runCatching {
            sessionManager.cachedCorePeriods
                .orEmpty()
                .filter { it.isVacation != true }
                .mapNotNull { cp ->
                    val title = cp.name.orEmpty()
                    if (hasExplicitMode && !SubjectSummary.matchesStudyPeriodMode(title, periodMode)) {
                        return@mapNotNull null
                    }
                    val start = MarksChangeLogStore.normalizeIsoDate(cp.beginDate)
                    val end = MarksChangeLogStore.normalizeIsoDate(cp.endDate)
                    if (start.length < 10 || end.length < 10) return@mapNotNull null
                    SubjectPeriodInfo(
                        title = title,
                        startDate = start,
                        endDate = end
                    )
                }
        }.getOrDefault(emptyList())
    }

    // ==================== DATE & DEDUP HELPERS ====================

    private fun isOlderThanDays(isoDate: String?, days: Long, treatBlankAsOld: Boolean = true): Boolean {
        val raw = MarksChangeLogStore.normalizeIsoDate(isoDate)
        if (raw.length < 10) return treatBlankAsOld
        return try {
            val d = LocalDate.parse(raw.take(10))
            d.isBefore(LocalDate.now().minusDays(days))
        } catch (_: Exception) {
            treatBlankAsOld
        }
    }

    private fun pruneSeenIds(seen: Set<String>): Set<String> {
        if (seen.size <= MAX_SEEN_IDS) return seen
        val list = seen.toList()
        return LinkedHashSet(list.subList(list.size - MAX_SEEN_IDS, list.size))
    }

    private fun canonicalMarkStateKey(
        markKey: String,
        baseVal: String,
        weight: Double,
        normDate: String,
        isPt: Boolean
    ): String {
        val normW = MarksChangeLogStore.formatWeight(weight)
        return "v2:$markKey|$baseVal|$normW|$normDate|$isPt"
    }

    private fun crossPathMarkIdKey(
        markId: Long,
        kind: String,
        baseVal: String,
        weight: Double
    ): String {
        val normW = MarksChangeLogStore.formatWeight(weight)
        return "mid:$markId|$kind|$baseVal|$normW"
    }

    private fun bgSoftDedupKey(
        subject: String,
        baseVal: String,
        weight: Double,
        normDate: String,
        controlForm: String?
    ): String {
        val normSubj = subject.trim().lowercase(Locale.ROOT)
        val normW = MarksChangeLogStore.formatWeight(weight)
        val normForm = controlForm.orEmpty().trim().lowercase(Locale.ROOT)
        return "bg:$normSubj|$baseVal|$normW|$normDate|$normForm"
    }

    internal fun crossPathDeleteKey(markId: Long): String = "del_mid:$markId"

    internal fun crossPathFinalMarkKey(subject: String, finalMark: String): String {
        val normSubj = subject.trim().lowercase(Locale.ROOT)
        val normVal = finalMark.trim().lowercase(Locale.ROOT)
        return "final_x:$normSubj|$normVal"
    }

    private fun stableNotificationId(dedupKey: String): Int {
        return 5000 + ((dedupKey.hashCode() and 0x7FFFFFFF) % 10000)
    }

    // ==================== FULL MESH FEED EVENT PARSER ====================

    private fun extractJsonStringField(obj: JsonObject, vararg keys: String): String? {
        fun findIn(target: JsonObject): String? {
            for (k in keys) {
                val el = target.get(k) ?: continue
                if (el.isJsonNull || !el.isJsonPrimitive) continue
                val prim = el.asJsonPrimitive
                if (prim.isBoolean) continue
                val s = runCatching { prim.asString }.getOrNull()?.trim()
                if (!s.isNullOrBlank()) return s
            }
            return null
        }
        findIn(obj)?.let { return it }
        for (nestedKey in arrayOf("payload", "data", "details", "extra")) {
            val nested = obj.get(nestedKey)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            findIn(nested)?.let { return it }
        }
        return null
    }

    private fun formatSnippet(text: String, maxLen: Int = 180): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        return if (clean.length > maxLen) clean.take(maxLen - 3).trimEnd() + "..." else clean
    }

    private fun extractTimeHm(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("(\\d{2}:\\d{2})").find(raw)
        return match?.groupValues?.getOrNull(1)
    }

    private fun formatRubles(raw: String): String {
        val clean = raw.trim()
        return if (clean.contains("₽") || clean.contains("руб", ignoreCase = true)) clean else "$clean ₽"
    }

    private fun buildParsedEventBodies(lines: List<String>, fallback: String): Pair<String, String> {
        val cleanLines = lines.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanLines.isEmpty()) return fallback to fallback
        val expanded = cleanLines.joinToString("\n")
        val short = when {
            cleanLines.size >= 2 && cleanLines[0].length + cleanLines[1].length <= 96 ->
                "${cleanLines[0]} • ${cleanLines[1]}"
            else -> cleanLines.first()
        }
        return short to expanded
    }

    /**
     * Универсальный чистый (JVM-тестируемый) парсер событий из ленты МЭШ `notifications/search`.
     * Обрабатывает все категории:
     * 1. Итоговые / аттестационные оценки (`final_mark`, `attestation`)
     * 2. Обычные оценки и комментарии (`create_mark`, `update_mark`, `delete_mark`, `*_mark_comment`)
     * 3. Домашние задания и ЦДЗ (`homework`, `home_work`, `cdz`)
     * 4. Расписание, отмены, замены и комментарии к урокам (`lesson`, `schedule`, `replace`)
     * 5. Посещаемость, отсутствия и опоздания (`absence`, `attendance`, `late`)
     * 6. Москвёнок, турникеты и буфет (`turnstile`, `pass`, `entry`, `exit`, `balance`, `food`, `meal`, `moskvenok`)
     * 7. Catch-all монитор любых прочих/будущих событий МЭШ (игнорируя пустой технический шум).
     */
    fun parseMeshFeedEvent(
        obj: JsonObject,
        fallbackEventId: String? = null,
        notifyFinal: Boolean = true,
        notifySchedule: Boolean = true,
        notifyAllMeshEvents: Boolean = true
    ): ParsedMeshFeedEvent? {
        val eventType = extractJsonStringField(obj, "event_type", "type") ?: return null
        val lowerType = eventType.lowercase(Locale.ROOT)
        val dtStr = extractJsonStringField(obj, "datetime", "created_at", "timestamp")
        val subject = extractJsonStringField(obj, "subject_name", "new_subject_name", "subject")
        val dedupKey = fallbackEventId?.takeIf { it.isNotBlank() }
            ?: extractJsonStringField(obj, "id", "event_id")
            ?: "${eventType}_${dtStr.orEmpty()}_${subject.orEmpty()}"

        // 1. Итоговые / аттестационные оценки (проверяем ДО обычных оценок!)
        val isFinalMark = lowerType in setOf("create_final_mark", "update_final_mark", "delete_final_mark") ||
            lowerType.contains("final_mark") ||
            lowerType.contains("attestation") ||
            lowerType.contains("period_mark")
        if (isFinalMark) {
            if (!notifyFinal) return null
            val subjLabel = subject ?: "Предмет"
            val newVal = extractJsonStringField(
                obj,
                "new_mark_value",
                "new_final_mark_value",
                "final_mark_value",
                "mark_value",
                "value"
            )
            val oldVal = extractJsonStringField(obj, "old_mark_value", "old_final_mark_value")
            val period = extractJsonStringField(obj, "period_name", "academic_period_name", "period_title", "period")
            val comment = extractJsonStringField(obj, "comment", "new_mark_comment", "message", "description")

            val title = when {
                lowerType.startsWith("delete") -> "Итоговая оценка удалена • $subjLabel"
                lowerType.startsWith("update") && !oldVal.isNullOrBlank() && !newVal.isNullOrBlank() && oldVal != newVal ->
                    "Итоговая оценка • $subjLabel: $oldVal → $newVal"
                !newVal.isNullOrBlank() -> "Итоговая оценка • $subjLabel: $newVal"
                else -> "Итоговая оценка • $subjLabel"
            }
            val lines = mutableListOf<String>()
            when {
                lowerType.startsWith("delete") -> {
                    val removed = oldVal ?: newVal
                    lines.add(if (!removed.isNullOrBlank()) "Удалена итоговая оценка: $removed" else "Удалена итоговая оценка")
                }
                lowerType.startsWith("update") && !oldVal.isNullOrBlank() && !newVal.isNullOrBlank() && oldVal != newVal ->
                    lines.add("Итоговая оценка изменена: $oldVal → $newVal")
                else ->
                    lines.add("Выставлена итоговая оценка")
            }
            if (!period.isNullOrBlank()) lines.add("Период: $period")
            if (!comment.isNullOrBlank()) lines.add(formatSnippet(comment, 160))

            val (shortBody, expandedBody) = buildParsedEventBodies(lines, title)
            return ParsedMeshFeedEvent(
                eventType = eventType,
                category = MeshFeedEventCategory.FINAL_MARK,
                channel = CHANNEL_MESH_EVENTS,
                openTab = "MARKS",
                dedupKey = dedupKey,
                title = title,
                shortBody = shortBody,
                expandedBody = expandedBody,
                highPriority = true
            )
        }

        // 2. Обычные оценки и комментарии к оценкам (базовый парсер для standalone/unit вызовов)
        if (lowerType in setOf("create_mark", "update_mark", "delete_mark", "create_mark_comment", "update_mark_comment")) {
            val subjLabel = subject ?: "Предмет"
            val newVal = extractJsonStringField(obj, "new_mark_value", "mark_value")
            val oldVal = extractJsonStringField(obj, "old_mark_value")
            val controlForm = extractJsonStringField(obj, "control_form_name")
            val comment = extractJsonStringField(obj, "new_mark_comment", "comment")
            val (title, body) = when (lowerType) {
                "create_mark" -> "$subjLabel: ${newVal ?: "?"}" to (controlForm ?: "Новая оценка")
                "update_mark" -> "$subjLabel: ${oldVal ?: "?"} → ${newVal ?: "?"}" to (controlForm ?: "Оценка изменена")
                "delete_mark" -> "$subjLabel: оценка удалена" to "Удалена оценка: ${oldVal ?: newVal ?: "?"}"
                else -> "$subjLabel: комментарий к оценке" to (comment ?: "Новый комментарий учителя")
            }
            return ParsedMeshFeedEvent(
                eventType = eventType,
                category = MeshFeedEventCategory.MARK,
                channel = CHANNEL_UPDATES,
                openTab = "MARKS",
                dedupKey = dedupKey,
                title = title,
                shortBody = body,
                expandedBody = body,
                highPriority = true
            )
        }

        // 3. Домашние задания и ЦДЗ
        val isHomework = lowerType in setOf(
            "create_homework",
            "update_homework",
            "delete_homework",
            "create_homework_material",
            "update_homework_material"
        ) || lowerType.contains("homework") || lowerType.contains("home_work") || lowerType.contains("cdz")
        if (isHomework) {
            if (!notifyAllMeshEvents) return null
            val prefix = when {
                lowerType.contains("delete") -> "Удалено ДЗ"
                lowerType.contains("material") -> "Материал к ДЗ"
                lowerType.contains("update") -> "Обновлено ДЗ"
                else -> "Новое ДЗ"
            }
            val title = if (!subject.isNullOrBlank()) "$prefix • $subject" else prefix
            val hwText = extractJsonStringField(
                obj,
                "new_hw_description",
                "homework_description",
                "description",
                "new_homework",
                "homework",
                "material_name",
                "title",
                "text",
                "old_hw_description"
            )
            val dueDateRaw = extractJsonStringField(
                obj,
                "new_date_prepared_for",
                "date_prepared_for",
                "due_date",
                "lesson_date",
                "date"
            )
            val dueDateIso = MarksChangeLogStore.normalizeIsoDate(dueDateRaw)
            val dueDateShort = if (dueDateIso.length >= 10) {
                MarksChangeLogStore.formatShortRuDate(dueDateIso)
            } else null

            val lines = mutableListOf<String>()
            if (!hwText.isNullOrBlank()) lines.add(formatSnippet(hwText, 180))
            if (!dueDateShort.isNullOrBlank()) lines.add("Сдать до $dueDateShort")
            val (shortBody, expandedBody) = buildParsedEventBodies(lines, "Проверьте раздел домашних заданий")
            return ParsedMeshFeedEvent(
                eventType = eventType,
                category = MeshFeedEventCategory.HOMEWORK,
                channel = CHANNEL_MESH_EVENTS,
                openTab = "HOMEWORK",
                dedupKey = dedupKey,
                title = title,
                shortBody = shortBody,
                expandedBody = expandedBody,
                highPriority = true
            )
        }

        // 4. Изменения расписания, отмены, замены и комментарии к урокам
        val isSchedule = lowerType in setOf(
            "update_lesson",
            "cancel_lesson",
            "create_lesson",
            "delete_lesson",
            "replace_lesson",
            "create_lesson_comment",
            "update_lesson_comment",
            "delete_lesson_comment"
        ) || lowerType.contains("lesson") || lowerType.contains("schedule") || lowerType.contains("replace")
        if (isSchedule) {
            if (!notifySchedule) return null
            val prefix = when {
                lowerType.contains("comment") -> "Комментарий к уроку"
                lowerType.contains("cancel") || lowerType.startsWith("delete") -> "Отмена урока"
                lowerType.contains("replace") -> "Замена урока"
                lowerType.startsWith("create") -> "Новый урок"
                else -> "Изменение урока"
            }
            val title = if (!subject.isNullOrBlank()) "$prefix • $subject" else prefix
            val oldSubject = extractJsonStringField(obj, "old_subject_name")
            val room = extractJsonStringField(obj, "new_room_number", "room_number", "new_room", "room", "classroom", "cabinet")
            val oldRoom = extractJsonStringField(obj, "old_room_number", "old_room")
            val lessonTime = extractJsonStringField(obj, "new_lesson_time", "lesson_time", "start_time", "time")
            val lessonDateIso = MarksChangeLogStore.normalizeIsoDate(
                extractJsonStringField(obj, "new_lesson_date", "lesson_date", "date")
            )
            val lessonDateShort = if (lessonDateIso.length >= 10) {
                MarksChangeLogStore.formatShortRuDate(lessonDateIso)
            } else null
            val teacherRaw = extractJsonStringField(obj, "new_teacher_name", "teacher_name")
            val teacher = ProfileNameFormatter.formatTeacherNamePatronymic(teacherRaw).ifBlank { teacherRaw.orEmpty() }
            val comment = extractJsonStringField(
                obj,
                "new_lesson_comment",
                "lesson_comment",
                "comment",
                "reason",
                "description",
                "message",
                "text",
                "old_lesson_comment"
            )

            val lines = mutableListOf<String>()
            if (!oldSubject.isNullOrBlank() && !subject.isNullOrBlank() && !oldSubject.equals(subject, ignoreCase = true)) {
                lines.add("Вместо: $oldSubject")
            }
            val whenParts = listOfNotNull(lessonDateShort, lessonTime)
            if (whenParts.isNotEmpty()) {
                lines.add(whenParts.joinToString(", "))
            }
            when {
                !oldRoom.isNullOrBlank() && !room.isNullOrBlank() && oldRoom != room ->
                    lines.add("Каб. $oldRoom → $room")
                !room.isNullOrBlank() ->
                    lines.add("Каб. $room")
            }
            if (!teacher.isNullOrBlank()) lines.add("Учитель: $teacher")
            if (!comment.isNullOrBlank()) lines.add(formatSnippet(comment, 160))

            val (shortBody, expandedBody) = buildParsedEventBodies(lines, "Проверьте обновлённое расписание")
            return ParsedMeshFeedEvent(
                eventType = eventType,
                category = MeshFeedEventCategory.SCHEDULE,
                channel = CHANNEL_MESH_EVENTS,
                openTab = "SCHEDULE",
                dedupKey = dedupKey,
                title = title,
                shortBody = shortBody,
                expandedBody = expandedBody,
                highPriority = true
            )
        }

        // 5. Посещаемость, отсутствия и опоздания
        val isAttendance = lowerType in setOf("create_absence", "update_absence", "delete_absence") ||
            lowerType.contains("absence") ||
            lowerType.contains("attendance") ||
            lowerType.contains("late") ||
            lowerType.contains("truancy")
        if (isAttendance) {
            if (!notifyAllMeshEvents) return null
            val statusRaw = extractJsonStringField(obj, "status", "absence_type", "reason", "absence_reason", "title")
            val lateMinutes = extractJsonStringField(obj, "late_minutes", "minutes")
            val comment = extractJsonStringField(obj, "comment", "message", "description", "text")
            val dateIso = MarksChangeLogStore.normalizeIsoDate(
                extractJsonStringField(obj, "lesson_date", "absence_date", "date", "datetime")
            )
            val dateShort = if (dateIso.length >= 10) MarksChangeLogStore.formatShortRuDate(dateIso) else null

            val isLate = lowerType.contains("late") ||
                statusRaw?.contains("late", ignoreCase = true) == true ||
                statusRaw?.contains("опозд", ignoreCase = true) == true
            val statusRu = when {
                lowerType.startsWith("delete") -> "Отметка об отсутствии снята"
                isLate -> if (!lateMinutes.isNullOrBlank()) "Опоздание ($lateMinutes мин)" else "Опоздание"
                statusRaw.equals("absent", ignoreCase = true) || statusRaw.equals("n", ignoreCase = true) -> "Отсутствовал"
                statusRaw.equals("ill", ignoreCase = true) || statusRaw.equals("sick", ignoreCase = true) -> "Болезнь"
                statusRaw.equals("excused", ignoreCase = true) || statusRaw.equals("respectful", ignoreCase = true) -> "Уважительная причина"
                !statusRaw.isNullOrBlank() -> statusRaw
                else -> "Отсутствовал"
            }

            val title = if (!subject.isNullOrBlank()) {
                "Посещаемость • $subject: $statusRu"
            } else {
                "Посещаемость • $statusRu"
            }
            val lines = mutableListOf<String>()
            if (!dateShort.isNullOrBlank()) lines.add("Дата: $dateShort")
            if (!comment.isNullOrBlank() && !comment.equals(statusRu, ignoreCase = true)) {
                lines.add(formatSnippet(comment, 160))
            }
            val fallbackBody = if (!subject.isNullOrBlank()) "$subject — $statusRu" else statusRu
            val (shortBody, expandedBody) = buildParsedEventBodies(lines, fallbackBody)
            return ParsedMeshFeedEvent(
                eventType = eventType,
                category = MeshFeedEventCategory.ATTENDANCE,
                channel = CHANNEL_MESH_EVENTS,
                openTab = "ATTENDANCE",
                dedupKey = dedupKey,
                title = title,
                shortBody = shortBody,
                expandedBody = expandedBody,
                highPriority = true
            )
        }

        // 6. Москвёнок, турникет, проходы и буфет
        val isMoskvenok = lowerType.contains("turnstile") ||
            (lowerType.contains("pass") && !lowerType.contains("password")) ||
            lowerType.contains("entry") ||
            lowerType.contains("exit") ||
            lowerType.contains("balance") ||
            lowerType.contains("food") ||
            lowerType.contains("meal") ||
            lowerType.contains("moskvenok") ||
            lowerType.contains("buffet") ||
            lowerType.contains("canteen") ||
            lowerType.contains("cafeteria")
        if (isMoskvenok) {
            if (!notifyAllMeshEvents) return null
            val direction = extractJsonStringField(obj, "direction", "action", "event_name", "status")
                ?.lowercase(Locale.ROOT)
            val place = extractJsonStringField(obj, "place", "building_name", "school_name", "address", "location")
            val amount = extractJsonStringField(obj, "amount", "sum", "price", "cost", "spent")
            val balance = extractJsonStringField(obj, "balance", "new_balance", "current_balance")
            val dishOrText = extractJsonStringField(obj, "dish_name", "product_name", "meal_name", "title", "description", "message", "text")
            val timeHm = extractTimeHm(extractJsonStringField(obj, "time", "datetime", "created_at"))

            val isFood = lowerType.contains("food") ||
                lowerType.contains("meal") ||
                lowerType.contains("buffet") ||
                lowerType.contains("canteen") ||
                lowerType.contains("cafeteria") ||
                (!amount.isNullOrBlank() && !lowerType.contains("turnstile") && !lowerType.contains("entry") && !lowerType.contains("exit"))
            val isTopup = lowerType.contains("topup") || lowerType.contains("deposit") || lowerType.contains("refill")
            val isExit = lowerType.contains("exit") ||
                lowerType.contains("_out") ||
                lowerType.endsWith("out") ||
                direction?.contains("out") == true ||
                direction?.contains("exit") == true ||
                direction?.contains("выход") == true
            val isEntry = lowerType.contains("entry") ||
                lowerType.contains("_in") ||
                lowerType.endsWith("in") ||
                lowerType.contains("turnstile") ||
                lowerType.contains("pass") ||
                direction?.contains("in") == true ||
                direction?.contains("entry") == true ||
                direction?.contains("вход") == true

            val (title, openTab, fallbackBody) = when {
                isFood && isTopup -> Triple("Москвёнок: Пополнение баланса", "MEALS", "Баланс карты пополнен")
                isFood -> Triple("Москвёнок: Списание в буфете", "MEALS", "Покупка в школьном буфете")
                lowerType.contains("balance") -> Triple("Москвёнок: Баланс карты", "MEALS", "Обновлён баланс карты Москвёнок")
                isExit -> Triple("Москвёнок: Выход из школы", "MOSKVENOK", "Зафиксирован выход из школы")
                isEntry -> Triple("Москвёнок: Вход в школу", "MOSKVENOK", "Зафиксирован вход в школу")
                else -> Triple("Москвёнок: Событие карты", "MOSKVENOK", "Новое событие карты Москвёнок")
            }

            val lines = mutableListOf<String>()
            if (!dishOrText.isNullOrBlank()) lines.add(formatSnippet(dishOrText, 140))
            if (!amount.isNullOrBlank()) lines.add("Сумма: ${formatRubles(amount)}")
            if (!balance.isNullOrBlank()) lines.add("Баланс: ${formatRubles(balance)}")
            if (!place.isNullOrBlank()) lines.add(place)
            if (!timeHm.isNullOrBlank()) lines.add("Время: $timeHm")

            val (shortBody, expandedBody) = buildParsedEventBodies(lines, fallbackBody)
            return ParsedMeshFeedEvent(
                eventType = eventType,
                category = MeshFeedEventCategory.MOSKVENOK,
                channel = CHANNEL_MESH_EVENTS,
                openTab = openTab,
                dedupKey = dedupKey,
                title = title,
                shortBody = shortBody,
                expandedBody = expandedBody,
                highPriority = true
            )
        }

        // 7. Catch-All монитор: любые другие/новые события МЭШ (сообщения, объявления, олимпиады и т.д.)
        if (!notifyAllMeshEvents) return null
        val titleField = extractJsonStringField(obj, "title", "header", "event_title", "category_name", "name")
        val bodyText = extractJsonStringField(
            obj,
            "message",
            "text",
            "description",
            "body",
            "comment",
            "new_comment",
            "new_message",
            "content"
        )
        // Игнорируем полностью пустой или чисто служебный шум без читаемого текста
        if (titleField.isNullOrBlank() && bodyText.isNullOrBlank()) return null

        val sender = extractJsonStringField(obj, "teacher_name", "sender_name", "author")
        val headerPart = subject ?: titleField ?: "Событие"
        val title = "МЭШ • $headerPart"
        val lines = mutableListOf<String>()
        if (!titleField.isNullOrBlank() && !titleField.equals(headerPart, ignoreCase = true)) {
            lines.add(formatSnippet(titleField, 120))
        }
        if (!bodyText.isNullOrBlank()) {
            lines.add(formatSnippet(bodyText, 200))
        }
        if (!sender.isNullOrBlank()) {
            lines.add("От: $sender")
        }
        val (shortBody, expandedBody) = buildParsedEventBodies(lines, titleField ?: bodyText ?: title)
        return ParsedMeshFeedEvent(
            eventType = eventType,
            category = MeshFeedEventCategory.OTHER,
            channel = CHANNEL_MESH_EVENTS,
            openTab = "DASHBOARD",
            dedupKey = dedupKey,
            title = title,
            shortBody = shortBody,
            expandedBody = expandedBody,
            highPriority = true
        )
    }

    // ==================== BACKGROUND POLLING (notifications/search) ====================

    /**
     * Быстрая проверка официальной ленты уведомлений МЭШ:
     * GET /api/family/mobile/v1/notifications/search?student_id=...
     * (без скачивания всего дневника, с обогащением средним баллом активного периода,
     * сдвигом рейтинга, гистограммой класса за работу и полным мониторингом всех событий МЭШ)
     */
    fun pollNotificationsSearch(
        context: Context,
        sessionManager: SessionManager,
        forceBypassGap: Boolean = false
    ) {
        if (!sessionManager.marksNotifyEnabled) return
        val nowMs = System.currentTimeMillis()
        if (!forceBypassGap && nowMs < notificationsSearchBackoffUntilMs) return
        if (!forceBypassGap && nowMs - lastPollSuccessMs in 0 until MIN_POLL_GAP_MS) return
        if (ru.mesh.expressive.data.remote.MeshAntiFraudGuard.isRateLimited()) {
            sessionManager.marksNotifyLastPollMs = nowMs
            sessionManager.marksNotifyLastPollSummary = "Пауза антифрода МЭШ"
            return
        }
        val token = sessionManager.authToken?.takeIf { it.isNotBlank() } ?: return
        val studentId = sessionManager.studentId.takeIf { it > 0L } ?: return
        val profileId = sessionManager.profileId
        if (!pollInFlight.compareAndSet(false, true)) return

        try {
            val region = sessionManager.getActiveRegion()
            val client = sharedBaseHttpClient

            var currentToken = ru.mesh.expressive.data.local.TokenUtils.normalizeRawToken(token)
            if (currentToken.isBlank()) return
            if (ru.mesh.expressive.data.local.TokenUtils.isJwtExpired(currentToken)) {
                val preRefreshed = kotlinx.coroutines.runBlocking {
                    ru.mesh.expressive.data.remote.OAuthManager
                        .refreshMeshOrCookieSession(sessionManager, client, failedToken = currentToken)
                }.getOrNull()
                if (!preRefreshed.isNullOrBlank()) {
                    currentToken = ru.mesh.expressive.data.local.TokenUtils.normalizeRawToken(preRefreshed)
                }
            }

            fun executeSearch(authToken: String): Pair<Int, String> {
                val baseReq = Request.Builder()
                    .url("https://school.mos.ru/api/family/mobile/v1/notifications/search?student_id=$studentId")
                    .get()
                    .addHeader("Authorization", "Bearer $authToken")
                    .addHeader("Auth-Token", authToken)
                    .addHeader("Profile-Id", profileId)
                    .addHeader("X-Mes-Subsystem", region.mesSubsystem)
                    .addHeader("client-type", "diary-mobile")
                    .build()
                val req = ru.mesh.expressive.data.remote.MeshNetworkClient.applyRegionAndAuthHeaders(
                    request = baseReq,
                    region = region,
                    collegeRoleId = ru.mesh.expressive.data.remote.RegionRegistry.collegeRoleId
                )
                return client.newCall(req).execute().use { resp ->
                    resp.code to resp.body?.string().orEmpty()
                }
            }

            var (code, body) = executeSearch(currentToken)
            if (ru.mesh.expressive.data.remote.MeshAntiFraudGuard.isSuspiciousOrBlocked(code, body)) {
                notificationsSearchBackoffUntilMs = System.currentTimeMillis() +
                    ru.mesh.expressive.data.remote.MeshAntiFraudGuard.HARD_BLOCK_COOLDOWN_MS
                ru.mesh.expressive.data.remote.MeshAntiFraudGuard.recordRateLimit(null)
                sessionManager.marksNotifyLastPollMs = System.currentTimeMillis()
                sessionManager.marksNotifyLastPollSummary = "HTTP $code (ограничение МЭШ)"
                RegionDiagnosticsLog.log(
                    "ANTIFRAUD",
                    "notifications/search HTTP $code suspicious/429 (rgn=${region.rgn}), backoff 60m"
                )
                return
            }
            if ((code == 401 || (code == 403 && ru.mesh.expressive.data.local.TokenUtils.isJwtExpired(currentToken))) &&
                !ru.mesh.expressive.data.remote.MeshAntiFraudGuard.isRateLimited()
            ) {
                val refreshed = kotlinx.coroutines.runBlocking {
                    ru.mesh.expressive.data.remote.OAuthManager.refreshMeshOrCookieSession(
                        sessionManager = sessionManager,
                        okHttpClient = client,
                        failedToken = currentToken,
                        force = false
                    )
                }.getOrNull()
                if (!refreshed.isNullOrBlank()) {
                    currentToken = ru.mesh.expressive.data.local.TokenUtils.normalizeRawToken(refreshed)
                    val retried = executeSearch(currentToken)
                    code = retried.first
                    body = retried.second
                }
            }
            if (code in setOf(502, 503, 504) ||
                (code == 500 && body.contains("BAD_GATEWAY", ignoreCase = true))
            ) {
                notificationsSearchBackoffUntilMs = System.currentTimeMillis() + NOTIFICATIONS_SEARCH_BACKOFF_MS
                sessionManager.marksNotifyLastPollMs = System.currentTimeMillis()
                sessionManager.marksNotifyLastPollSummary = "HTTP $code • резервная проверка оценок"
                RegionDiagnosticsLog.log(
                    "NOTIFICATIONS",
                    "notifications/search HTTP $code (rgn=${region.rgn}), backoff 10m"
                )
                pollMarksShortFallback(context, sessionManager, client, currentToken, profileId, studentId)
                return
            }
            if (code !in 200..299 || body.isBlank()) {
                sessionManager.marksNotifyLastPollMs = System.currentTimeMillis()
                sessionManager.marksNotifyLastPollSummary = "HTTP $code • резервная проверка оценок"
                pollMarksShortFallback(context, sessionManager, client, currentToken, profileId, studentId)
                return
            }
            notificationsSearchBackoffUntilMs = 0L
            lastPollSuccessMs = System.currentTimeMillis()

            val parsed = JsonParser.parseString(body)
            val arr = when {
                parsed.isJsonArray -> parsed.asJsonArray
                parsed.isJsonObject -> {
                    val rootObj = parsed.asJsonObject
                    rootObj.get("payload")?.takeIf { it.isJsonArray }?.asJsonArray
                        ?: rootObj.get("items")?.takeIf { it.isJsonArray }?.asJsonArray
                        ?: return
                }
                else -> return
            }

            val (initialSeen, isInitialBaseline) = synchronized(seenIdsLock) {
                LinkedHashSet(sessionManager.marksNotifySeenIds) to !sessionManager.marksNotifyBaselineInitialized
            }
            val seen = LinkedHashSet(initialSeen)
            val newlyAddedSeen = LinkedHashSet<String>()
            fun markSeen(key: String): Boolean {
                val added = seen.add(key)
                if (added) newlyAddedSeen.add(key)
                return added
            }
            val allowedValues = sessionManager.marksNotifyValues
            val showDetails = sessionManager.marksNotifyShowDetails
            val showGpaDelta = sessionManager.marksNotifyShowGpaDelta
            val showWeighted = sessionManager.showWeightedGpa
            val studyPeriodMode = sessionManager.studyPeriodMode
            val todayKey = LocalDate.now().toString()
            val cachedBySubject = sessionManager.cachedSubjectSummaries
                .orEmpty()
                .associateBy { it.subject.trim().lowercase(Locale.ROOT) }
            val corePeriods = buildCoreFallbackPeriods(sessionManager)
            val cachedRankShift = if (!isInitialBaseline) resolveCachedClassRankShift(context, sessionManager) else null
            val eventsToShow = mutableListOf<PendingMarkNotification>()
            var fetchedClassResultsCount = 0

            for (el in arr) {
                if (!el.isJsonObject) continue
                val obj = el.asJsonObject
                fun strField(key: String): String? =
                    obj.get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.let {
                        runCatching { it.asString }.getOrNull()
                    }?.trim()?.takeIf { it.isNotBlank() }
                fun longField(key: String): Long? =
                    obj.get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.let {
                        runCatching { it.asLong }.getOrNull() ?: runCatching { it.asString }.getOrNull()?.trim()?.toLongOrNull()
                    }
                fun doubleField(key: String): Double? =
                    obj.get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.let {
                        runCatching { it.asDouble }.getOrNull() ?: runCatching { it.asString }.getOrNull()?.trim()?.toDoubleOrNull()
                    }
                fun boolField(key: String): Boolean {
                    val prim = obj.get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asJsonPrimitive ?: return false
                    if (prim.isBoolean) return prim.asBoolean
                    if (prim.isNumber) return runCatching { prim.asInt != 0 }.getOrDefault(false)
                    val s = runCatching { prim.asString }.getOrNull()?.trim().orEmpty()
                    return s.equals("true", ignoreCase = true) || s == "1"
                }

                val eventType = strField("event_type") ?: continue
                val dtStr = strField("datetime") ?: strField("created_at")
                val subject = strField("subject_name") ?: "Предмет"
                val markId = longField("new_mark_id") ?: longField("old_mark_id") ?: longField("mark_id") ?: 0L
                val eventId = strField("id")
                    ?: strField("event_id")
                    ?: "${eventType}_${markId}_${dtStr.orEmpty()}_$subject"
                if (eventId in seen) continue
                markSeen(eventId)

                if (isInitialBaseline) continue
                if (isOlderThanDays(dtStr, 3, treatBlankAsOld = false)) continue

                val controlForm = strField("control_form_name")
                val newValStr = strField("new_mark_value").orEmpty()
                val oldValStr = strField("old_mark_value").orEmpty()
                val newWeight = MarksChangeLogStore.normalizeWeight(doubleField("new_mark_weight") ?: 1.0)
                val oldWeight = doubleField("old_mark_weight")?.let { MarksChangeLogStore.normalizeWeight(it) }
                val markDateIso = MarksChangeLogStore.normalizeIsoDate(
                    strField("new_mark_date") ?: strField("lesson_date") ?: strField("date") ?: dtStr
                )
                val oldDateIso = MarksChangeLogStore.normalizeIsoDate(strField("old_mark_date"))
                val isPt = boolField("new_mark_is_point") || newValStr == "." || newValStr.endsWith(".")
                val oldIsPt = boolField("old_mark_is_point") || oldValStr == "." || oldValStr.endsWith(".")
                val newBase = if (newValStr == ".") "" else newValStr.removeSuffix(".").removeSuffix("*").trim()
                val oldBase = if (oldValStr == ".") "" else oldValStr.removeSuffix(".").removeSuffix("*").trim()
                val numericVal = newBase.toIntOrNull()
                val displayVal = if (newValStr == ".") "•" else newValStr.ifBlank { "?" }
                val oldDisplayVal = if (oldValStr == ".") "•" else oldValStr

                val syntheticNewMark = MarkItem(
                    id = if (markId > 0L) markId.toString() else "",
                    subject = subject,
                    value = numericVal ?: 0,
                    rawValue = newValStr,
                    isPoint = isPt,
                    weight = newWeight,
                    date = markDateIso.ifBlank { todayKey },
                    controlFormName = controlForm
                )

                val cachedSubj = cachedBySubject[subject.trim().lowercase(Locale.ROOT)]

                fun maybeFetchHistogram(): ClassResultsDTO? {
                    if (!showDetails || markId <= 0L || fetchedClassResultsCount >= MAX_CLASS_RESULTS_FETCHES_PER_SYNC) {
                        return null
                    }
                    fetchedClassResultsCount++
                    return fetchClassResultsBestEffort(sessionManager, markId)
                }

                when (eventType) {
                    "create_mark" -> {
                        if (numericVal != null && numericVal in 2..5 && numericVal !in allowedValues) continue
                        val midKey = if (markId > 0L) crossPathMarkIdKey(markId, "create", newBase, newWeight) else null
                        if (midKey != null && midKey in seen) continue
                        if (midKey != null) {
                            markSeen(midKey)
                            markSeen(canonicalMarkStateKey("id:$markId", newBase, newWeight, markDateIso.ifBlank { todayKey }, isPt))
                        } else {
                            markSeen(bgSoftDedupKey(subject, newBase, newWeight, markDateIso.ifBlank { todayKey }, controlForm))
                        }

                        val isRetro = MarksChangeLogStore.isRetroactiveMark(markDateIso, todayKey)
                        val avgShift = if (!isPt && cachedSubj != null) {
                            computeSubjectAverageShiftForNewMark(
                                subj = cachedSubj,
                                newMark = syntheticNewMark,
                                showWeighted = showWeighted,
                                todayIso = todayKey,
                                referencePeriods = corePeriods,
                                periodMode = studyPeriodMode
                            )
                        } else null
                        val whatIfLine = if (!isPt && cachedSubj != null) {
                            val (scoped, _) = extractActivePeriodMarks(
                                subj = cachedSubj,
                                referencePeriods = corePeriods,
                                referenceDateIso = markDateIso,
                                todayIso = todayKey,
                                targetMarkId = syntheticNewMark.id,
                                periodMode = studyPeriodMode
                            )
                            val updatedMarks = if (syntheticNewMark.id.isNotBlank() && scoped.any { it.id.trim() == syntheticNewMark.id }) {
                                scoped
                            } else {
                                scoped + syntheticNewMark
                            }
                            val (wSum, wTot) = computeWeightedSumAndTotalWeightClean(updatedMarks, showWeighted, todayKey)
                            MarkWhatIfCalculator.formatWhatIfGpaNotificationLine(wSum, wTot)
                        } else ""

                        if (isPt && sessionManager.marksNotifyPoint) {
                            val headline = formatMarkHeadline(subject, displayVal, newWeight, controlForm)
                            val subtitle = if (isRetro) {
                                "Поставлена точка • Выставлена задним числом за ${MarksChangeLogStore.formatShortRuDate(markDateIso)}"
                            } else {
                                "Поставлена точка"
                            }
                            val rich = buildRichMarkNotificationText(
                                headline = headline,
                                subtitle = subtitle,
                                showDetails = showDetails,
                                showGpaDelta = false
                            )
                            eventsToShow.add(
                                PendingMarkNotification(
                                    channel = CHANNEL_ALERTS,
                                    dedupKey = midKey ?: eventId,
                                    title = rich.title,
                                    shortBody = rich.shortBody,
                                    expandedBody = rich.expandedBody
                                )
                            )
                        } else if (!isPt && sessionManager.marksNotifyNew) {
                            val classResults = maybeFetchHistogram()
                            val headline = formatMarkHeadline(subject, displayVal, newWeight, controlForm)
                            val subtitle = if (isRetro) {
                                "Выставлена задним числом за ${MarksChangeLogStore.formatShortRuDate(markDateIso)}"
                            } else {
                                "Новая оценка"
                            }
                            val rich = buildRichMarkNotificationText(
                                headline = headline,
                                subtitle = subtitle,
                                avgShift = avgShift,
                                rankShift = cachedRankShift,
                                classResults = classResults,
                                whatIfLine = whatIfLine,
                                showDetails = showDetails,
                                showGpaDelta = showGpaDelta
                            )
                            eventsToShow.add(
                                PendingMarkNotification(
                                    channel = CHANNEL_UPDATES,
                                    dedupKey = midKey ?: eventId,
                                    title = rich.title,
                                    shortBody = rich.shortBody,
                                    expandedBody = rich.expandedBody,
                                    markId = markId.takeIf { it > 0L },
                                    subjectName = subject,
                                    markDateIso = markDateIso.ifBlank { todayKey }
                                )
                            )
                        }
                    }

                    "update_mark" -> {
                        if (!sessionManager.marksNotifyChanged) continue

                        val pointCorrected = oldIsPt && !isPt
                        val pointAdded = !oldIsPt && isPt
                        val valueChanged = oldBase.isNotBlank() && oldBase != newBase && !pointCorrected && !pointAdded
                        val weightChanged = oldWeight != null && abs(oldWeight - newWeight) >= 0.05
                        val dateChanged = oldDateIso.isNotBlank() && markDateIso.isNotBlank() && oldDateIso != markDateIso
                        // Если ничего значимого не изменилось (например, шумное событие) — не шлём «5 → 5»
                        if (!valueChanged && !pointCorrected && !pointAdded && !weightChanged && !dateChanged) continue
                        if ((valueChanged || pointCorrected) && numericVal != null && numericVal in 2..5 && numericVal !in allowedValues) continue

                        val midKey = if (markId > 0L) crossPathMarkIdKey(markId, "update", newBase, newWeight) else null
                        if (midKey != null && midKey in seen) continue
                        if (midKey != null) {
                            markSeen(midKey)
                            markSeen(canonicalMarkStateKey("id:$markId", newBase, newWeight, markDateIso.ifBlank { todayKey }, isPt))
                        } else {
                            markSeen(bgSoftDedupKey(subject, newBase, newWeight, markDateIso.ifBlank { todayKey }, controlForm))
                        }

                        val changeLines = mutableListOf<String>()
                        if (pointCorrected) {
                            changeLines.add("Точка исправлена: ${oldDisplayVal.ifBlank { "•" }} → $displayVal")
                        } else if (pointAdded) {
                            changeLines.add("Поставлена точка ($displayVal)")
                        } else if (valueChanged) {
                            changeLines.add("Оценка изменена: $oldDisplayVal → $displayVal")
                        }
                        if (weightChanged && oldWeight != null) {
                            changeLines.add("Вес изменён: ×${MarksChangeLogStore.formatWeight(oldWeight)} → ×${MarksChangeLogStore.formatWeight(newWeight)}")
                        }
                        if (dateChanged) {
                            changeLines.add("Дата изменена: ${MarksChangeLogStore.formatShortRuDate(oldDateIso)} → ${MarksChangeLogStore.formatShortRuDate(markDateIso)}")
                        }
                        val subtitle = changeLines.joinToString(" • ")

                        val headline = when {
                            pointCorrected -> formatMarkHeadline(subject, "${oldDisplayVal.ifBlank { "•" }} → $displayVal", newWeight, controlForm)
                            pointAdded -> formatMarkHeadline(subject, "точка $displayVal", newWeight, controlForm)
                            valueChanged -> formatMarkHeadline(subject, "$oldDisplayVal → $displayVal", newWeight, controlForm)
                            weightChanged && oldWeight != null -> "$subject: вес ×${MarksChangeLogStore.formatWeight(oldWeight)} → ×${MarksChangeLogStore.formatWeight(newWeight)}"
                            else -> "$subject: дата ${MarksChangeLogStore.formatShortRuDate(oldDateIso)} → ${MarksChangeLogStore.formatShortRuDate(markDateIso)}"
                        }

                        val oldSynthetic = syntheticNewMark.copy(
                            value = oldBase.toIntOrNull() ?: 0,
                            rawValue = oldValStr,
                            isPoint = oldIsPt,
                            weight = oldWeight ?: newWeight,
                            date = oldDateIso.ifBlank { markDateIso.ifBlank { todayKey } }
                        )
                        val avgShift = if (cachedSubj != null) {
                            computeSubjectAverageShiftForEditedMark(
                                subj = cachedSubj,
                                oldMark = oldSynthetic,
                                newMark = syntheticNewMark,
                                showWeighted = showWeighted,
                                todayIso = todayKey,
                                referencePeriods = corePeriods,
                                periodMode = studyPeriodMode
                            )
                        } else null
                        val classResults = if (valueChanged || pointCorrected) maybeFetchHistogram() else null
                        val rich = buildRichMarkNotificationText(
                            headline = headline,
                            subtitle = subtitle,
                            avgShift = avgShift,
                            rankShift = cachedRankShift,
                            classResults = classResults,
                            showDetails = showDetails,
                            showGpaDelta = showGpaDelta
                        )
                        eventsToShow.add(
                            PendingMarkNotification(
                                channel = if (pointAdded) CHANNEL_ALERTS else CHANNEL_UPDATES,
                                dedupKey = midKey ?: eventId,
                                title = rich.title,
                                shortBody = rich.shortBody,
                                expandedBody = rich.expandedBody
                            )
                        )
                    }

                    "delete_mark" -> {
                        if (!sessionManager.marksNotifyChanged) continue
                        val delMidKey = if (markId > 0L) crossPathDeleteKey(markId) else null
                        if (delMidKey != null && delMidKey in seen) continue
                        if (delMidKey != null) markSeen(delMidKey)

                        val deletedDisplay = oldDisplayVal.ifBlank { displayVal }
                        val deletedWeight = oldWeight ?: newWeight
                        val deletedBase = oldBase.ifBlank { newBase }
                        val deletedSynthetic = syntheticNewMark.copy(
                            value = deletedBase.toIntOrNull() ?: 0,
                            rawValue = oldValStr.ifBlank { newValStr },
                            isPoint = oldIsPt || isPt,
                            weight = deletedWeight,
                            date = oldDateIso.ifBlank { markDateIso.ifBlank { todayKey } }
                        )
                        val avgShift = if (cachedSubj != null && markId > 0L) {
                            computeSubjectAverageShiftForDeletedMark(
                                subj = cachedSubj,
                                deletedMark = deletedSynthetic,
                                showWeighted = showWeighted,
                                todayIso = todayKey,
                                referencePeriods = corePeriods,
                                periodMode = studyPeriodMode
                            )
                        } else null
                        val subtitle = "Оценка удалена: $deletedDisplay${MarksChangeLogStore.formatWeightBadge(deletedWeight)}"
                        val rich = buildRichMarkNotificationText(
                            headline = "$subject: оценка удалена",
                            subtitle = subtitle,
                            avgShift = avgShift,
                            rankShift = cachedRankShift,
                            showDetails = showDetails,
                            showGpaDelta = showGpaDelta
                        )
                        eventsToShow.add(
                            PendingMarkNotification(
                                channel = CHANNEL_UPDATES,
                                dedupKey = delMidKey ?: eventId,
                                title = rich.title,
                                shortBody = rich.shortBody,
                                expandedBody = rich.expandedBody
                            )
                        )
                    }

                    "create_mark_comment", "update_mark_comment" -> {
                        if (!sessionManager.marksNotifyChanged) continue
                        val commentText = strField("new_mark_comment") ?: "Новый комментарий учителя"
                        eventsToShow.add(
                            PendingMarkNotification(
                                channel = CHANNEL_UPDATES,
                                dedupKey = eventId,
                                title = "$subject: комментарий к оценке",
                                shortBody = commentText,
                                expandedBody = commentText,
                                openTab = "MARKS",
                                highPriority = true
                            )
                        )
                    }

                    else -> {
                        val parsedEvent = parseMeshFeedEvent(
                            obj = obj,
                            fallbackEventId = eventId,
                            notifyFinal = sessionManager.marksNotifyFinal,
                            notifySchedule = sessionManager.scheduleNotifyChanges,
                            notifyAllMeshEvents = sessionManager.marksNotifyAllMeshEvents
                        )
                        if (parsedEvent != null) {
                            if (parsedEvent.category == MeshFeedEventCategory.FINAL_MARK) {
                                val finalVal = extractJsonStringField(
                                    obj,
                                    "new_mark_value",
                                    "new_final_mark_value",
                                    "final_mark_value",
                                    "mark_value",
                                    "value"
                                ).orEmpty()
                                if (finalVal.isNotBlank()) {
                                    val finalCrossKey = crossPathFinalMarkKey(subject, finalVal)
                                    if (finalCrossKey in seen) continue
                                    markSeen(finalCrossKey)
                                }
                            }
                            eventsToShow.add(
                                PendingMarkNotification(
                                    channel = parsedEvent.channel,
                                    dedupKey = parsedEvent.dedupKey,
                                    title = parsedEvent.title,
                                    shortBody = parsedEvent.shortBody,
                                    expandedBody = parsedEvent.expandedBody,
                                    openTab = parsedEvent.openTab,
                                    highPriority = parsedEvent.highPriority
                                )
                            )
                        }
                    }
                }
            }

            if (!isInitialBaseline && cachedRankShift != null && cachedRankShift.delta != 0) {
                val rankSig = "${cachedRankShift.previousRank}->${cachedRankShift.currentRank}"
                val rankPrefs = context.getSharedPreferences("vibe_rank_notify_prefs", Context.MODE_PRIVATE)
                val lastNotifiedSig = rankPrefs.getString("last_rank_shift_sig", "").orEmpty()
                val rankKey = "rank_shift_${todayKey}_${cachedRankShift.previousRank}_${cachedRankShift.currentRank}"
                if (rankSig != lastNotifiedSig && rankKey !in seen && markSeen(rankKey)) {
                    rankPrefs.edit().putString("last_rank_shift_sig", rankSig).apply()
                    val dirLabel = if (cachedRankShift.delta > 0) {
                        "Вы поднялись в рейтинге класса"
                    } else {
                        "Место в рейтинге класса изменилось"
                    }
                    val sign = if (cachedRankShift.delta > 0) "+${cachedRankShift.delta}" else "${cachedRankShift.delta}"
                    eventsToShow.add(
                        PendingMarkNotification(
                            channel = CHANNEL_ALERTS,
                            dedupKey = rankKey,
                            title = "Рейтинг: #${cachedRankShift.previousRank} → #${cachedRankShift.currentRank} ($sign)",
                            shortBody = dirLabel,
                            expandedBody = "$dirLabel: с #${cachedRankShift.previousRank} на #${cachedRankShift.currentRank} место.",
                            openTab = "RATING",
                            highPriority = false
                        )
                    )
                }
            }

            synchronized(seenIdsLock) {
                val mergedSeen = LinkedHashSet(sessionManager.marksNotifySeenIds)
                mergedSeen.addAll(newlyAddedSeen)
                sessionManager.marksNotifySeenIds = pruneSeenIds(mergedSeen)
                if (isInitialBaseline) {
                    sessionManager.marksNotifyBaselineInitialized = true
                }
            }
            sessionManager.marksNotifyLastPollMs = System.currentTimeMillis()
            if (isInitialBaseline) {
                sessionManager.marksNotifyLastPollSummary = "HTTP 200 • база инициализирована (${arr.size()} событий)"
                return
            }

            val permOk = hasNotificationPermission(context)
            val quietNow = isQuietHoursNow(sessionManager)
            sessionManager.marksNotifyLastPollSummary = when {
                !permOk -> "HTTP 200 • нет разрешения на уведомления"
                quietNow && eventsToShow.isNotEmpty() -> "HTTP 200 • тихие часы (новых: ${eventsToShow.size})"
                eventsToShow.isNotEmpty() -> "HTTP 200 • отправлено пушей: ${eventsToShow.size}"
                else -> "HTTP 200 • новых событий нет (${arr.size()} в ленте)"
            }

            if (eventsToShow.isNotEmpty() && permOk && !quietNow) {
                deliverMarkNotifications(context, eventsToShow.take(8))
            }

            // Если в ленте есть новые события оценок (или по расписанию принудительной проверки),
            // обновляем локальный кэш оценок в фоне, чтобы при открытии дневника они уже были видны.
            if (eventsToShow.any { it.openTab == "MARKS" } || forceBypassGap) {
                runCatching {
                    pollMarksShortFallback(context, sessionManager, client, currentToken, profileId, studentId)
                }
            }

            try {
                val latestToken = ru.mesh.expressive.data.local.TokenUtils
                    .normalizeRawToken(sessionManager.authToken)
                    .ifBlank { ru.mesh.expressive.data.local.TokenUtils.normalizeRawToken(token) }
                pollClassmateBirthdays(context, sessionManager, sharedBaseHttpClient, latestToken, profileId)
            } catch (_: Exception) {}
        } catch (t: Exception) {
            sessionManager.marksNotifyLastPollMs = System.currentTimeMillis()
            sessionManager.marksNotifyLastPollSummary = "Ошибка сети: ${t.javaClass.simpleName}"
        } finally {
            pollInFlight.set(false)
        }
    }

    /**
     * Резервный фоновый опрос `/api/family/mobile/v1/subject_marks/for_student`:
     * срабатывает при ошибке `notifications/search` или при приходе новых оценок,
     * обновляет `cachedSubjectSummaries` и при необходимости запускает `processDiffAndNotify`.
     */
    private fun pollMarksShortFallback(
        context: Context,
        sessionManager: SessionManager,
        client: OkHttpClient,
        authToken: String,
        profileId: String,
        studentId: Long
    ) {
        if (authToken.isBlank() || studentId <= 0L) return
        val region = sessionManager.getActiveRegion()
        if (region.isGosuslugiProvider) return
        runCatching {
            val baseReq = Request.Builder()
                .url("https://school.mos.ru/api/family/mobile/v1/subject_marks/for_student?student_id=$studentId")
                .get()
                .addHeader("Authorization", "Bearer $authToken")
                .addHeader("Auth-Token", authToken)
                .addHeader("Profile-Id", profileId)
                .addHeader("X-Mes-Subsystem", region.mesSubsystem)
                .addHeader("client-type", "diary-mobile")
                .addHeader("Cache-Control", "no-cache")
                .build()
            val req = ru.mesh.expressive.data.remote.MeshNetworkClient.applyRegionAndAuthHeaders(
                request = baseReq,
                region = region,
                collegeRoleId = ru.mesh.expressive.data.remote.RegionRegistry.collegeRoleId
            )
            val body = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()?.takeIf { it.isNotBlank() }
            } ?: return@runCatching

            val root = JsonParser.parseString(body).asJsonObject
            val payload = root.get("payload")?.takeIf { it.isJsonArray }?.asJsonArray ?: return@runCatching
            val oldSummaries = sessionManager.cachedSubjectSummaries.orEmpty()
            val oldMap = oldSummaries.associateBy { it.subject }
            val todayIso = LocalDate.now().toString()
            val updated = mutableListOf<SubjectSummary>()
            for (el in payload) {
                if (!el.isJsonObject) continue
                val subjObj = el.asJsonObject
                val sName = subjObj.get("subject_name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (sName.isBlank()) continue
                val sId = subjObj.get("subject_id")?.takeIf { !it.isJsonNull }?.let { runCatching { it.asLong }.getOrNull() } ?: 0L
                val prev = oldMap[sName]
                val marksArr = subjObj.get("marks")?.takeIf { it.isJsonArray }?.asJsonArray
                val mapped = mutableListOf<MarkItem>()
                marksArr?.forEach { mEl ->
                    if (!mEl.isJsonObject) return@forEach
                    val m = mEl.asJsonObject
                    val rawStr = m.get("value")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                    val pointDate = m.get("point_date")?.takeIf { !it.isJsonNull }?.asString?.trim()
                    val isPt = (m.get("is_point")?.takeIf { !it.isJsonNull }?.let { runCatching { it.asBoolean }.getOrDefault(false) } == true) ||
                        !pointDate.isNullOrBlank() || rawStr.endsWith(".") || rawStr == "."
                    val cleanVal = rawStr.removeSuffix(".").removeSuffix("*").trim().toIntOrNull() ?: 0
                    val isPtCorrected = rawStr.contains("*")
                    mapped.add(
                        MarkItem(
                            id = m.get("id")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                            subject = sName,
                            subjectId = sId,
                            value = cleanVal,
                            rawValue = rawStr,
                            isPoint = isPt,
                            pointDate = pointDate,
                            weight = m.get("weight")?.takeIf { !it.isJsonNull }?.let { runCatching { it.asDouble }.getOrNull() } ?: 1.0,
                            date = m.get("date")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                            topic = m.get("control_form_name")?.takeIf { !it.isJsonNull }?.asString
                                ?: m.get("comment")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                            controlFormName = m.get("control_form_name")?.takeIf { !it.isJsonNull }?.asString,
                            comment = m.get("comment")?.takeIf { !it.isJsonNull }?.asString,
                            createdAt = m.get("date")?.takeIf { !it.isJsonNull }?.asString,
                            isPointCorrected = isPtCorrected,
                            hasCorrection = isPtCorrected
                        )
                    )
                }
                if (mapped.isEmpty() && prev != null) {
                    updated.add(prev)
                    continue
                }
                val prevMarks = prev?.marks.orEmpty()
                val mappedIds = mapped.mapNotNull { it.id.takeIf(String::isNotBlank) }.toHashSet()
                val minMappedDate = mapped.mapNotNull { it.date.substringBefore("T").trim().takeIf(String::isNotBlank) }.minOrNull()
                val preservedOlder = prevMarks.filter { oldM ->
                    val notInMapped = oldM.id.isBlank() || oldM.id !in mappedIds
                    val oldDate = oldM.date.substringBefore("T").trim()
                    notInMapped && (minMappedDate == null || (oldDate.isNotBlank() && oldDate < minMappedDate))
                }
                val finalMarks = (mapped + preservedOlder)
                    .distinctBy { it.id.ifBlank { "${it.date}_${it.rawValue}_${it.topic}" } }
                val valid = finalMarks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
                val totalW = valid.sumOf { it.weight }
                val avg = if (totalW > 0.0) valid.sumOf { it.effectiveValue * it.weight } / totalW else (prev?.averageMark ?: 0.0)
                val updatedPeriods = prev?.periods.orEmpty().map { p ->
                    val s = p.startDate.trim().substringBefore("T").take(10)
                    val e = p.endDate.trim().substringBefore("T").take(10)
                    if (s.length == 10 && e.length == 10 && todayIso >= s && todayIso <= e) {
                        val existing = p.marks.associateBy { it.id.ifBlank { "${it.date}_${it.rawValue}_${it.topic}" } }.toMutableMap()
                        for (fm in finalMarks) {
                            val d = fm.date.trim().substringBefore("T").take(10)
                            if (d.length != 10 || (d >= s && d <= e)) {
                                existing[fm.id.ifBlank { "${fm.date}_${fm.rawValue}_${fm.topic}" }] = fm
                            }
                        }
                        val pm = existing.values.toList()
                        val pv = pm.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
                        val pw = pv.sumOf { it.weight }
                        val pa = if (pw > 0.0) pv.sumOf { it.effectiveValue * it.weight } / pw else p.average
                        p.copy(marks = pm, count = pm.size, average = pa)
                    } else {
                        p
                    }
                }
                updated.add(
                    SubjectSummary(
                        subject = sName,
                        subjectId = if (sId > 0L) sId else (prev?.subjectId ?: 0L),
                        averageMark = avg,
                        marks = finalMarks,
                        periods = updatedPeriods,
                        targetMark = prev?.targetMark ?: 4.60,
                        finalMark = prev?.finalMark
                    )
                )
            }
            if (updated.isNotEmpty()) {
                sessionManager.cachedSubjectSummaries = updated
                processDiffAndNotify(context, sessionManager, oldSummaries, updated)
            }
        }
    }

    private fun pollClassmateBirthdays(
        context: Context,
        sessionManager: SessionManager,
        client: OkHttpClient,
        token: String,
        profileId: String
    ) {
        if (!sessionManager.marksNotifyEnabled || !sessionManager.marksNotifyBirthdays) return
        if (!hasNotificationPermission(context) || isQuietHoursNow(sessionManager)) return
        if (ru.mesh.expressive.data.remote.MeshAntiFraudGuard.isRateLimited()) return
        val region = sessionManager.getActiveRegion()
        if (region.isGosuslugiProvider) return
        val classUid = sessionManager.classUid.takeIf { it.isNotBlank() } ?: return
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (sessionManager.marksNotifyLastBirthdayDate == todayStr) return

        val payload = JsonObject().apply {
            add("filters", JsonObject().apply { addProperty("classUid", classUid) })
            add("sorting", JsonObject().apply {
                addProperty("orderBy", "firstName")
                addProperty("direction", "ASC")
            })
        }
        val reqBody = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val baseReq = Request.Builder()
            .url("https://school.mos.ru/api/gamification/v1/persons/search")
            .post(reqBody)
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Profile-id", profileId)
            .addHeader("X-Mes-Subsystem", region.mesSubsystem)
            .addHeader("client-type", "diary-mobile")
            .build()
        val req = ru.mesh.expressive.data.remote.MeshNetworkClient.applyRegionAndAuthHeaders(
            request = baseReq,
            region = region,
            collegeRoleId = ru.mesh.expressive.data.remote.RegionRegistry.collegeRoleId
        )

        val body = client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful || text.isBlank()) return@use null
            text
        } ?: return

        val parsed = JsonParser.parseString(body)
        if (!parsed.isJsonArray) return

        val myGamifId = sessionManager.cachedGamificationProfile?.gamificationId.orEmpty()
        val birthdayNames = parsed.asJsonArray.mapNotNull { el ->
            if (!el.isJsonObject) return@mapNotNull null
            val obj = el.asJsonObject
            val isBday = obj.get("isBirthdayToday")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
                ?.let { runCatching { it.asBoolean }.getOrDefault(false) } == true
            if (!isBday) return@mapNotNull null
            val gamifId = obj.get("gamificationId")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
                ?.let { runCatching { it.asString }.getOrNull() }.orEmpty()
            if (myGamifId.isNotEmpty() && gamifId == myGamifId) return@mapNotNull null
            val firstName = obj.get("firstName")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
                ?.let { runCatching { it.asString }.getOrNull() }.orEmpty()
            val lastName = obj.get("lastName")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
                ?.let { runCatching { it.asString }.getOrNull() }.orEmpty()
            "$firstName $lastName".trim().takeIf { it.isNotBlank() }
        }

        if (birthdayNames.isNotEmpty()) {
            notifyClassmateBirthdaysIfNeeded(context, sessionManager, birthdayNames)
        }
    }

    fun notifyClassmateBirthdaysIfNeeded(
        context: Context,
        sessionManager: SessionManager,
        birthdayNames: List<String>
    ) {
        if (!sessionManager.marksNotifyEnabled || !sessionManager.marksNotifyBirthdays) return
        if (!hasNotificationPermission(context)) return
        if (isQuietHoursNow(sessionManager)) return
        val names = birthdayNames.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (names.isEmpty()) return

        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (sessionManager.marksNotifyLastBirthdayDate == todayStr) return
        sessionManager.marksNotifyLastBirthdayDate = todayStr

        ensureChannels(context)
        val title = if (names.size == 1) "День рождения сегодня" else "Дни рождения сегодня (${names.size})"
        val body = if (names.size == 1) {
            "Сегодня день рождения у ${names.first()}"
        } else {
            "Сегодня день рождения у: ${names.joinToString(", ")}"
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "CLASSMATES")
        }
        val pi = PendingIntent.getActivity(
            context,
            5900,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(5900, notif)
        } catch (_: SecurityException) {}
    }

    fun notifyMealsAlertIfNeeded(
        context: Context,
        sessionManager: SessionManager,
        balanceRub: Double,
        todaySpentRub: Double
    ) {
        if (!hasNotificationPermission(context)) return
        val lowThreshold = sessionManager.mealsLowBalanceThresholdRub
        val dailyLimit = sessionManager.mealsDailyLimitRub
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val prefs = context.getSharedPreferences("mesh_notify_meals", Context.MODE_PRIVATE)
        val alerts = mutableListOf<Pair<String, String>>()

        if (lowThreshold > 0 && balanceRub < lowThreshold.toDouble()) {
            val key = "low_$todayStr"
            if (!prefs.getBoolean(key, false)) {
                prefs.edit().putBoolean(key, true).apply()
                alerts.add(
                    "Москвёнок: низкий баланс" to
                        "На карте ${String.format(Locale.US, "%.2f", balanceRub)} ₽ (порог: $lowThreshold ₽)"
                )
            }
        }
        if (dailyLimit > 0 && todaySpentRub > dailyLimit.toDouble()) {
            val key = "limit_$todayStr"
            if (!prefs.getBoolean(key, false)) {
                prefs.edit().putBoolean(key, true).apply()
                alerts.add(
                    "Москвёнок: превышен дневной лимит" to
                        "Траты за сегодня: ${String.format(Locale.US, "%.2f", todaySpentRub)} ₽ (лимит: $dailyLimit ₽)"
                )
            }
        }
        if (alerts.isEmpty()) return
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "MEALS")
        }
        val pi = PendingIntent.getActivity(
            context,
            5950,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alerts.forEachIndexed { idx, (title, body) ->
            val notif = NotificationCompat.Builder(context, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_notification_small)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            try {
                NotificationManagerCompat.from(context).notify(5951 + idx, notif)
            } catch (_: SecurityException) {}
        }
    }

    private fun isQuietHoursNow(sessionManager: SessionManager): Boolean {
        if (!sessionManager.marksNotifyQuietHours) return false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return hour >= 22 || hour < 8
    }

    // ==================== FOREGROUND / FULL SYNC DIFF & RICH NOTIFICATIONS ====================

    fun processDiffAndNotify(
        context: Context,
        sessionManager: SessionManager,
        oldSummaries: List<SubjectSummary>,
        newSummaries: List<SubjectSummary>
    ) {
        if (oldSummaries.isEmpty() || newSummaries.isEmpty()) return

        runCatching {
            MarksChangeLogStore.recordDiff(
                context = context,
                oldSubjects = oldSummaries,
                newSubjects = newSummaries
            )
        }

        if (!sessionManager.marksNotifyEnabled) return
        if (!hasNotificationPermission(context)) return
        if (isQuietHoursNow(sessionManager)) return

        ensureChannels(context)

        val oldBySubjKey = MarksChangeLogStore.mergeSubjectsByKey(oldSummaries)
        val newBySubjKey = MarksChangeLogStore.mergeSubjectsByKey(newSummaries)
        val isPartialSubjectsSync = oldBySubjKey.size >= 3 && newBySubjKey.size * 2 < oldBySubjKey.size
        val allowedValues = sessionManager.marksNotifyValues
        val showDetails = sessionManager.marksNotifyShowDetails
        val showGpaDelta = sessionManager.marksNotifyShowGpaDelta
        val showWeighted = sessionManager.showWeightedGpa
        val studyPeriodMode = sessionManager.studyPeriodMode
        val seen = synchronized(seenIdsLock) { LinkedHashSet(sessionManager.marksNotifySeenIds) }
        val newlyAddedSeen = LinkedHashSet<String>()
        val removedSeen = HashSet<String>()
        fun markSeen(key: String): Boolean {
            val added = seen.add(key)
            if (added) newlyAddedSeen.add(key)
            return added
        }
        fun unmarkSeen(key: String) {
            if (seen.remove(key)) {
                newlyAddedSeen.remove(key)
                removedSeen.add(key)
            }
        }
        val todayKey = LocalDate.now().toString()
        val corePeriods = buildCoreFallbackPeriods(sessionManager)
        val cachedRankShift = resolveCachedClassRankShift(context, sessionManager)

        val events = mutableListOf<PendingMarkNotification>()
        var fetchedClassResultsCount = 0

        fun maybeFetchClassResults(mark: MarkItem): ClassResultsDTO? {
            if (!showDetails || fetchedClassResultsCount >= MAX_CLASS_RESULTS_FETCHES_PER_SYNC) return null
            val idLong = mark.id.trim().toLongOrNull() ?: return null
            if (idLong <= 0L) return null
            fetchedClassResultsCount++
            return fetchClassResultsBestEffort(sessionManager, idLong)
        }

        for ((subjKey, newSubj) in newBySubjKey) {
            val oldSubj = oldBySubjKey[subjKey]
            val oldMarksMap = oldSubj?.marks?.let { MarksChangeLogStore.buildNormalizedMarksMap(newSubj.subject, it) }.orEmpty()
            val newMarksMap = MarksChangeLogStore.buildNormalizedMarksMap(newSubj.subject, newSubj.marks)
            val isBulkNewSubject = oldSubj == null && newMarksMap.size > 3
            val refPeriods = newSubj.periods.ifEmpty { oldSubj?.periods.orEmpty() }.ifEmpty { corePeriods }

            // Все новые ключи в этом предмете — для пошагового расчёта среднего при пачке новых оценок
            val newKeysInBatch = newMarksMap.keys.filter { it !in oldMarksMap }
            val remainingNewKeys = LinkedHashSet(newKeysInBatch)

            // 1. Новые и тихо изменённые оценки
            for ((key, mark) in newMarksMap) {
                val oldMark = oldMarksMap[key]
                val isPt = MarksChangeLogStore.isPointMark(mark)
                val baseVal = MarksChangeLogStore.baseMarkValue(mark)
                val displayVal = MarksChangeLogStore.formatMarkValue(mark)
                val normWeight = MarksChangeLogStore.normalizeWeight(mark.weight)
                val normDate = MarksChangeLogStore.normalizeIsoDate(mark.date)
                val markIdLong = mark.id.trim().toLongOrNull() ?: 0L

                val stateKey = canonicalMarkStateKey(key, baseVal, normWeight, normDate, isPt)
                val bgKey = bgSoftDedupKey(newSubj.subject, baseVal, normWeight, normDate.ifBlank { todayKey }, mark.controlFormName)

                if (oldMark == null) {
                    remainingNewKeys.remove(key)
                    val createMidKey = if (markIdLong > 0L) crossPathMarkIdKey(markIdLong, "create", baseVal, normWeight) else null

                    // Кросс-путь дедупликация с pollNotificationsSearch (не роняем две разные оценки за один день!)
                    if (stateKey in seen || (createMidKey != null && createMidKey in seen)) continue
                    if (bgKey in seen) {
                        unmarkSeen(bgKey)
                        markSeen(stateKey)
                        if (createMidKey != null) markSeen(createMidKey)
                        continue
                    }

                    markSeen(stateKey)
                    if (createMidKey != null) markSeen(createMidKey)

                    if (isBulkNewSubject) continue
                    // Если предмет абсолютно новый — игнорируем старые архивные оценки > 3 дней.
                    // Если предмет уже был в журнале — НЕ отбрасываем ретро-оценки (помечаем «Выставлена задним числом»)!
                    val checkDate = normDate.ifBlank { MarksChangeLogStore.normalizeIsoDate(mark.createdAt) }
                    if (oldSubj == null && isOlderThanDays(checkDate, 3, treatBlankAsOld = false)) continue
                    if (isOlderThanDays(checkDate, 60, treatBlankAsOld = false)) continue

                    val numericVal = baseVal.toIntOrNull()
                    if (numericVal != null && numericVal in 2..5 && numericVal !in allowedValues) continue

                    val isRetroactive = MarksChangeLogStore.isRetroactiveMark(normDate, todayKey)
                    val avgShift = if (!isPt || isPointExpiredOnDate(mark, todayKey)) {
                        computeSubjectAverageShiftForNewMark(
                            subj = newSubj,
                            newMark = mark,
                            showWeighted = showWeighted,
                            todayIso = todayKey,
                            referencePeriods = refPeriods,
                            excludeNewMarkKeys = remainingNewKeys,
                            periodMode = studyPeriodMode
                        )
                    } else null

                    val whatIfLine = if (!isPt) {
                        val (scoped, _) = extractActivePeriodMarks(
                            subj = newSubj,
                            referencePeriods = refPeriods,
                            referenceDateIso = normDate,
                            todayIso = todayKey,
                            targetMarkId = mark.id,
                            periodMode = studyPeriodMode
                        )
                        val stepMarks = scoped.filter { MarksChangeLogStore.markUniqueKey(newSubj.subject, it) !in remainingNewKeys }
                        val (wSum, wTot) = computeWeightedSumAndTotalWeightClean(stepMarks, showWeighted, todayKey)
                        MarkWhatIfCalculator.formatWhatIfGpaNotificationLine(wSum, wTot)
                    } else ""

                    if (isPt) {
                        if (sessionManager.marksNotifyPoint) {
                            val deadline = mark.pointDate?.takeIf { it.isNotBlank() }
                                ?.let { " (до ${DateUtils.formatPointDate(it)})" } ?: ""
                            val headline = formatMarkHeadline(newSubj.subject, "$displayVal$deadline", normWeight, mark.controlFormName)
                            val subtitle = if (isRetroactive) {
                                "Поставлена точка • Выставлена задним числом за ${MarksChangeLogStore.formatShortRuDate(normDate)}"
                            } else {
                                "Поставлена точка"
                            }
                            val rich = buildRichMarkNotificationText(
                                headline = headline,
                                subtitle = subtitle,
                                topic = mark.topic,
                                comment = mark.comment,
                                showDetails = showDetails,
                                showGpaDelta = false
                            )
                            events.add(
                                PendingMarkNotification(
                                    channel = CHANNEL_ALERTS,
                                    dedupKey = stateKey,
                                    title = rich.title,
                                    shortBody = rich.shortBody,
                                    expandedBody = rich.expandedBody
                                )
                            )
                        }
                    } else if (sessionManager.marksNotifyNew) {
                        val classResults = maybeFetchClassResults(mark)
                        val headline = formatMarkHeadline(newSubj.subject, displayVal, normWeight, mark.controlFormName)
                        val subtitle = if (isRetroactive) {
                            "Выставлена задним числом за ${MarksChangeLogStore.formatShortRuDate(normDate)}"
                        } else {
                            "Новая оценка"
                        }
                        val rich = buildRichMarkNotificationText(
                            headline = headline,
                            subtitle = subtitle,
                            avgShift = avgShift,
                            rankShift = cachedRankShift,
                            classResults = classResults,
                            topic = mark.topic,
                            comment = mark.comment,
                            whatIfLine = whatIfLine,
                            showDetails = showDetails,
                            showGpaDelta = showGpaDelta
                        )
                        events.add(
                            PendingMarkNotification(
                                channel = CHANNEL_UPDATES,
                                dedupKey = stateKey,
                                title = rich.title,
                                shortBody = rich.shortBody,
                                expandedBody = rich.expandedBody
                            )
                        )
                    }
                } else {
                    // Проверка всех видов тихих правок по нормализованным полям
                    val oldIsPt = MarksChangeLogStore.isPointMark(oldMark)
                    val oldBase = MarksChangeLogStore.baseMarkValue(oldMark)
                    val oldDisplay = MarksChangeLogStore.formatMarkValue(oldMark)
                    val oldNormWeight = MarksChangeLogStore.normalizeWeight(oldMark.weight)
                    val oldNormDate = MarksChangeLogStore.normalizeIsoDate(oldMark.date)
                    val oldPointDate = MarksChangeLogStore.normalizeIsoDate(oldMark.pointDate)
                    val newPointDate = MarksChangeLogStore.normalizeIsoDate(mark.pointDate)

                    val isPointTransitionToGrade = oldIsPt && !isPt && (oldBase != baseVal || mark.isPointCorrected)
                    val isPointRemovedSameVal = oldIsPt && !isPt && !isPointTransitionToGrade
                    val isPointAdded = !oldIsPt && isPt
                    val isPointDeadlineChanged = oldIsPt && isPt &&
                        oldPointDate.isNotBlank() && newPointDate.isNotBlank() &&
                        oldPointDate != newPointDate

                    val valueChanged = oldBase != baseVal && !isPointTransitionToGrade && !isPointAdded
                    val weightChanged = abs(oldNormWeight - normWeight) >= 0.05
                    val dateChanged = oldNormDate.isNotBlank() && normDate.isNotBlank() && oldNormDate != normDate

                    val anySilentEdit = valueChanged || weightChanged || dateChanged ||
                        isPointTransitionToGrade || isPointRemovedSameVal || isPointAdded || isPointDeadlineChanged

                    if (!anySilentEdit || !sessionManager.marksNotifyChanged) continue

                    val updateMidKey = if (markIdLong > 0L) crossPathMarkIdKey(markIdLong, "update", baseVal, normWeight) else null
                    if (stateKey in seen || (updateMidKey != null && updateMidKey in seen)) continue
                    if (bgKey in seen) {
                        unmarkSeen(bgKey)
                        markSeen(stateKey)
                        if (updateMidKey != null) markSeen(updateMidKey)
                        continue
                    }
                    markSeen(stateKey)
                    if (updateMidKey != null) markSeen(updateMidKey)

                    val numericVal = baseVal.toIntOrNull()
                    if (valueChanged && numericVal != null && numericVal in 2..5 && numericVal !in allowedValues) continue

                    val changeDescriptions = mutableListOf<String>()
                    when {
                        isPointAdded -> changeDescriptions.add("Поставлена точка ($displayVal)")
                        isPointTransitionToGrade -> changeDescriptions.add("Точка исправлена: $oldDisplay → $displayVal")
                        isPointRemovedSameVal -> changeDescriptions.add("Точка снята: $oldDisplay → $displayVal")
                        isPointDeadlineChanged -> changeDescriptions.add(
                            "Срок точки изменён: ${MarksChangeLogStore.formatShortRuDate(oldPointDate)} → ${MarksChangeLogStore.formatShortRuDate(newPointDate)}"
                        )
                    }
                    if (valueChanged) {
                        changeDescriptions.add("Оценка изменена: $oldDisplay → $displayVal")
                    }
                    if (weightChanged) {
                        changeDescriptions.add(
                            "Вес изменён: ×${MarksChangeLogStore.formatWeight(oldNormWeight)} → ×${MarksChangeLogStore.formatWeight(normWeight)}"
                        )
                    }
                    if (dateChanged) {
                        changeDescriptions.add(
                            "Дата изменена: ${MarksChangeLogStore.formatShortRuDate(oldNormDate)} → ${MarksChangeLogStore.formatShortRuDate(normDate)}"
                        )
                    }

                    val headline = when {
                        isPointTransitionToGrade -> formatMarkHeadline(newSubj.subject, "$oldDisplay → $displayVal", normWeight, mark.controlFormName)
                        valueChanged -> formatMarkHeadline(newSubj.subject, "$oldDisplay → $displayVal", normWeight, mark.controlFormName)
                        weightChanged -> "${newSubj.subject}: вес ×${MarksChangeLogStore.formatWeight(oldNormWeight)} → ×${MarksChangeLogStore.formatWeight(normWeight)}"
                        dateChanged -> "${newSubj.subject}: дата ${MarksChangeLogStore.formatShortRuDate(oldNormDate)} → ${MarksChangeLogStore.formatShortRuDate(normDate)}"
                        isPointAdded -> formatMarkHeadline(newSubj.subject, "точка $displayVal", normWeight, mark.controlFormName)
                        else -> formatMarkHeadline(newSubj.subject, displayVal, normWeight, mark.controlFormName)
                    }

                    val avgShift = if (valueChanged || weightChanged || isPointTransitionToGrade || isPointRemovedSameVal || isPointAdded) {
                        computeSubjectAverageShiftForEditedMark(
                            subj = newSubj,
                            oldMark = oldMark,
                            newMark = mark,
                            showWeighted = showWeighted,
                            todayIso = todayKey,
                            referencePeriods = refPeriods,
                            periodMode = studyPeriodMode
                        )
                    } else null

                    val whatIfLine = if (!isPt && (valueChanged || weightChanged || isPointTransitionToGrade)) {
                        val (scoped, _) = extractActivePeriodMarks(
                            subj = newSubj,
                            referencePeriods = refPeriods,
                            referenceDateIso = normDate,
                            todayIso = todayKey,
                            targetMarkId = mark.id,
                            periodMode = studyPeriodMode
                        )
                        val (wSum, wTot) = computeWeightedSumAndTotalWeightClean(scoped, showWeighted, todayKey)
                        MarkWhatIfCalculator.formatWhatIfGpaNotificationLine(wSum, wTot)
                    } else ""

                    val classResults = if (valueChanged || isPointTransitionToGrade) maybeFetchClassResults(mark) else null
                    val rich = buildRichMarkNotificationText(
                        headline = headline,
                        subtitle = changeDescriptions.joinToString(" • "),
                        avgShift = avgShift,
                        rankShift = cachedRankShift,
                        classResults = classResults,
                        topic = mark.topic,
                        comment = mark.comment,
                        whatIfLine = whatIfLine,
                        showDetails = showDetails,
                        showGpaDelta = showGpaDelta
                    )
                    events.add(
                        PendingMarkNotification(
                            channel = if (isPointAdded || isPointDeadlineChanged) CHANNEL_ALERTS else CHANNEL_UPDATES,
                            dedupKey = stateKey,
                            title = rich.title,
                            shortBody = rich.shortBody,
                            expandedBody = rich.expandedBody
                        )
                    )
                }
            }

            // 2. Удалённые оценки (ТОЛЬКО при валидном непустом списке оценок предмета, никогда на частичном синке!)
            val canDetectDeletions = MarksChangeLogStore.canDetectSubjectDeletions(
                isPartialSubjectsSync = isPartialSubjectsSync,
                oldSubj = oldSubj,
                newSubj = newSubj,
                oldMarksMap = oldMarksMap,
                newMarksMap = newMarksMap
            )
            if (canDetectDeletions && sessionManager.marksNotifyChanged) {
                for ((key, oldMark) in oldMarksMap) {
                    if (key in newMarksMap) continue
                    val delKey = "del:$subjKey|$key"
                    val oldMarkIdLong = oldMark.id.trim().toLongOrNull() ?: 0L
                    val delMidKey = if (oldMarkIdLong > 0L) crossPathDeleteKey(oldMarkIdLong) else null
                    if (delKey in seen || (delMidKey != null && delMidKey in seen)) continue
                    markSeen(delKey)
                    if (delMidKey != null) markSeen(delMidKey)

                    val oldDisplay = MarksChangeLogStore.formatMarkValue(oldMark)
                    val oldWeightPart = MarksChangeLogStore.formatWeightBadge(oldMark.weight)
                    val avgShift = computeSubjectAverageShiftForDeletedMark(
                        subj = newSubj,
                        deletedMark = oldMark,
                        showWeighted = showWeighted,
                        todayIso = todayKey,
                        referencePeriods = refPeriods,
                        periodMode = studyPeriodMode
                    )
                    val rich = buildRichMarkNotificationText(
                        headline = "${newSubj.subject}: оценка удалена",
                        subtitle = "Оценка удалена: $oldDisplay$oldWeightPart",
                        avgShift = avgShift,
                        rankShift = cachedRankShift,
                        topic = oldMark.topic,
                        showDetails = showDetails,
                        showGpaDelta = showGpaDelta
                    )
                    events.add(
                        PendingMarkNotification(
                            channel = CHANNEL_UPDATES,
                            dedupKey = delMidKey ?: delKey,
                            title = rich.title,
                            shortBody = rich.shortBody,
                            expandedBody = rich.expandedBody
                        )
                    )
                }
            }

            // 3. Итоговая оценка
            if (sessionManager.marksNotifyFinal && !newSubj.finalMark.isNullOrBlank() && newSubj.finalMark != oldSubj?.finalMark) {
                val finalKey = "final:${subjKey}|${newSubj.finalMark.trim()}"
                val finalCrossKey = crossPathFinalMarkKey(newSubj.subject, newSubj.finalMark)
                if (finalKey !in seen && finalCrossKey !in seen) {
                    markSeen(finalKey)
                    markSeen(finalCrossKey)
                    val (scopedMarks, period) = extractActivePeriodMarks(
                        subj = newSubj,
                        referencePeriods = refPeriods,
                        referenceDateIso = todayKey,
                        todayIso = todayKey,
                        periodMode = studyPeriodMode
                    )
                    val periodAvg = computePeriodAverage(scopedMarks, showWeighted, todayKey)
                    val avgShift = SubjectAverageShift(beforeAvg = null, afterAvg = periodAvg, periodTitle = period?.title)
                    val rich = buildRichMarkNotificationText(
                        headline = "${newSubj.subject}: итог ${newSubj.finalMark.trim()}",
                        subtitle = "Выставлена итоговая оценка за период",
                        avgShift = avgShift,
                        showDetails = showDetails,
                        showGpaDelta = showGpaDelta
                    )
                    events.add(
                        PendingMarkNotification(
                            channel = CHANNEL_ALERTS,
                            dedupKey = finalCrossKey,
                            title = rich.title,
                            shortBody = rich.shortBody,
                            expandedBody = rich.expandedBody
                        )
                    )
                }
            }
        }
        synchronized(seenIdsLock) {
            val mergedSeen = LinkedHashSet(sessionManager.marksNotifySeenIds)
            mergedSeen.removeAll(removedSeen)
            mergedSeen.addAll(newlyAddedSeen)
            sessionManager.marksNotifySeenIds = pruneSeenIds(mergedSeen)
        }

        // 4. Напоминание об истекающих точках (раз в день)
        if (sessionManager.marksNotifyPointExpiring) {
            val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            if (sessionManager.marksNotifyLastExpiringDate != todayStr) {
                val cal = Calendar.getInstance()
                cal.add(Calendar.DAY_OF_YEAR, 2)
                val limitStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
                val expiring = newSummaries.flatMap { it.marks }.filter { m ->
                    val isPt = MarksChangeLogStore.isPointMark(m)
                    val pd = MarksChangeLogStore.normalizeIsoDate(m.pointDate)
                    isPt && !isPointExpiredOnDate(m, todayStr) && pd.isNotBlank() && pd >= todayStr && pd <= limitStr
                }
                if (expiring.isNotEmpty()) {
                    sessionManager.marksNotifyLastExpiringDate = todayStr
                    val subjectsList = expiring.map { it.subject }.distinct().take(3).joinToString(", ")
                    val body = "Предметы: $subjectsList. Успейте сдать до дедлайна."
                    events.add(
                        PendingMarkNotification(
                            channel = CHANNEL_ALERTS,
                            dedupKey = "expiring:$todayStr",
                            title = "Скоро истекают точки (${expiring.size})",
                            shortBody = body,
                            expandedBody = body
                        )
                    )
                }
            }
        }

        if (events.isEmpty()) return
        deliverMarkNotifications(context, events.take(8))
    }

    private fun deliverMarkNotifications(
        context: Context,
        events: List<PendingMarkNotification>
    ) {
        if (events.isEmpty()) return
        ensureChannels(context)
        val nm = NotificationManagerCompat.from(context)

        events.forEach { event ->
            val targetTab = event.openTab.ifBlank { "MARKS" }
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_tab", targetTab)
                event.markId?.takeIf { it > 0L }?.let { putExtra(EXTRA_DEEP_LINK_MARK_ID, it) }
                event.subjectName?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_DEEP_LINK_SUBJECT, it) }
                event.markDateIso?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_DEEP_LINK_MARK_DATE, it) }
            }
            val requestCode = ((event.dedupKey.hashCode() and 0x7FFFFFFF) % 4000) + 1000
            val pi = PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val isHeadsUp = event.highPriority || event.channel == CHANNEL_UPDATES || event.channel == CHANNEL_MESH_EVENTS
            val builder = NotificationCompat.Builder(context, event.channel)
                .setSmallIcon(R.drawable.ic_notification_small)
                .setContentTitle(event.title)
                .setContentText(event.shortBody)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(event.title)
                        .bigText(event.expandedBody)
                )
                .setPriority(
                    if (isHeadsUp) NotificationCompat.PRIORITY_HIGH
                    else NotificationCompat.PRIORITY_DEFAULT
                )
                .setCategory(
                    if (isHeadsUp) NotificationCompat.CATEGORY_MESSAGE
                    else NotificationCompat.CATEGORY_STATUS
                )
                .setAutoCancel(true)
                .setContentIntent(pi)
            if (isHeadsUp) {
                builder.setDefaults(NotificationCompat.DEFAULT_ALL)
            }
            try {
                nm.notify(stableNotificationId(event.dedupKey), builder.build())
            } catch (_: SecurityException) {}
        }
    }

    fun notifyAutoClaimedStars(
        context: Context,
        sessionManager: SessionManager,
        claimedItems: Int,
        claimedStars: Int,
        summary: String
    ) {
        if (claimedItems <= 0 && claimedStars <= 0) return
        if (!hasNotificationPermission(context)) return
        if (isQuietHoursNow(sessionManager)) return
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "GIFTS")
        }
        val pi = PendingIntent.getActivity(
            context,
            5970,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (claimedStars > 0) {
            "Авто-сбор звёзд: +$claimedStars ★"
        } else {
            "Авто-сбор звёзд: наград $claimedItems"
        }
        val body = summary.ifBlank { "Награды успешно зачислены на ваш баланс" }
        val notif = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(5970, notif)
        } catch (_: SecurityException) {}
    }

    fun sendTestNotification(context: Context, sessionManager: SessionManager) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val nm = NotificationManagerCompat.from(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "MARKS")
        }
        val pi = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val sampleHistogram = ClassResultsDTO(
            totalStudents = 13,
            marksDistributions = listOf(
                ru.mesh.expressive.data.model.ClassMarksDistributionDTO(
                    numberOfStudents = 3,
                    markValue = ru.mesh.expressive.data.model.DistributionMarkValueDTO(five = 5)
                ),
                ru.mesh.expressive.data.model.ClassMarksDistributionDTO(
                    numberOfStudents = 8,
                    markValue = ru.mesh.expressive.data.model.DistributionMarkValueDTO(five = 4)
                ),
                ru.mesh.expressive.data.model.ClassMarksDistributionDTO(
                    numberOfStudents = 2,
                    markValue = ru.mesh.expressive.data.model.DistributionMarkValueDTO(five = 3)
                )
            )
        )
        val rich = buildRichMarkNotificationText(
            headline = formatMarkHeadline("Геометрия", "5", 2.0, "Контрольная работа"),
            subtitle = "Новая оценка",
            avgShift = SubjectAverageShift(beforeAvg = 4.14, afterAvg = 4.28, periodTitle = "1 полугодие"),
            rankShift = ClassRankShift(previousRank = 6, currentRank = 5),
            classResults = sampleHistogram,
            whatIfLine = MarkWhatIfCalculator.formatWhatIfGpaNotificationLine(38.5, 9.0),
            showDetails = sessionManager.marksNotifyShowDetails,
            showGpaDelta = sessionManager.marksNotifyShowGpaDelta
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(rich.title)
            .setContentText(rich.shortBody)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(rich.title)
                    .bigText(rich.expandedBody)
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            nm.notify(4999, notif)
        } catch (_: SecurityException) {}
    }
}

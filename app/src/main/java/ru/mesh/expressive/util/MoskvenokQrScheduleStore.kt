package ru.mesh.expressive.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.CorePeriodItemDTO
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.PeriodScheduleItemDTO
import ru.mesh.expressive.data.repository.MoskvenokRepository
import ru.mesh.expressive.worker.MoskvenokQrSqueezeWorker
import ru.mesh.expressive.worker.SchoolBunkerSyncWorker
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class LessonQrPreFetchKind {
    BEFORE_FIRST_LESSON,
    BEFORE_LAST_LESSON_END,
    IN_SCHOOL_REFRESH,
}

data class LessonQrPreFetchTrigger(
    val triggerAtMs: Long,
    val kind: LessonQrPreFetchKind,
    val lessonSubject: String,
    val lessonTimeLabel: String,
)

data class MoskvenokQrScheduleConfig(
    val autoRefreshOnAppOpen: Boolean = true,
    val autoOpenEnabled: Boolean = false,
    val entryStartMinutes: Int = 7 * 60 + 30,
    val entryEndMinutes: Int = 9 * 60 + 0,
    val exitWindowEnabled: Boolean = false,
    val exitStartMinutes: Int = 13 * 60 + 30,
    val exitEndMinutes: Int = 16 * 60 + 0,
    val weekdaysOnly: Boolean = true,
)

data class LessonTimeSlot(
    val id: String,
    val subject: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
)

data class SchoolGateDecision(
    val allowed: Boolean,
    val reason: String,
)

/**
 * Pure JVM-testable gate: background Moskvenok QR refresh is allowed ONLY on school days
 * (Mon-Fri), never in summer (Jun-Aug), never during vacations / holidays marked in the
 * periods schedule and only inside the school-time window of the current day.
 */
object MoskvenokQrSchoolGate {
    const val REASON_OK = "ok"
    const val REASON_DISABLED = "disabled"
    const val REASON_WEEKEND = "weekend"
    const val REASON_SUMMER = "summer"
    const val REASON_VACATION = "vacation"
    const val REASON_NO_LESSONS_TODAY = "no_lessons_today"
    const val REASON_OUTSIDE_SCHOOL_HOURS = "outside_school_hours"

    /** Fallback school window when today's schedule is not cached: 07:15 .. 16:00. */
    const val FALLBACK_START_MINUTES = 7 * 60 + 15
    const val FALLBACK_END_MINUTES = 16 * 60

    /** The window never opens earlier than 06:30. */
    const val EARLIEST_START_MINUTES = 6 * 60 + 30
    const val MIN_LEAD_BEFORE_FIRST_LESSON_MIN = 30
    const val GRACE_AFTER_LAST_LESSON_MIN = 15

    fun isSchoolRefreshAllowed(
        nowMs: Long,
        todayLessons: List<LessonScheduleItem>,
        vacations: List<PeriodScheduleItemDTO>,
        settings: VibeAdvancedSettings,
        corePeriods: List<CorePeriodItemDTO> = emptyList(),
        legacyScheduleConfig: MoskvenokQrScheduleConfig? = null,
    ): SchoolGateDecision {
        if (!settings.moskvenokLessonPreFetchEnabled) return deny(REASON_DISABLED)

        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val blocked = blockedDayReason(cal, vacations, corePeriods)
        if (blocked != null) {
            val allowLegacyWeekend = legacyScheduleConfig != null &&
                legacyScheduleConfig.autoOpenEnabled &&
                !legacyScheduleConfig.weekdaysOnly &&
                blocked == REASON_WEEKEND
            if (!allowLegacyWeekend) return deny(blocked)
        }

        val bounds = computeSchoolWindowBoundsMs(
            nowMs = nowMs,
            todayLessons = todayLessons,
            settings = settings,
        )
        if (bounds != null && nowMs in bounds.first..bounds.second) {
            return allow()
        }

        if (legacyScheduleConfig != null &&
            legacyScheduleConfig.autoOpenEnabled &&
            isWithinLegacyPreFetchWindow(cal, legacyScheduleConfig, settings.moskvenokPreFetchMinutesBefore)
        ) {
            return allow()
        }

        if (bounds == null) {
            return deny(REASON_NO_LESSONS_TODAY)
        }
        return deny(REASON_OUTSIDE_SCHOOL_HOURS)
    }

    /**
     * Pure JVM-testable calculation of today's `[windowStartMs, windowEndMs]` school refresh window.
     * Returns `null` ONLY when today's schedule IS known and contains zero eligible main lessons
     * (day off / all lessons canceled / only extra activities while [VibeAdvancedSettings.moskvenokExcludeExtraLessons] is true).
     */
    fun computeSchoolWindowBoundsMs(
        nowMs: Long,
        todayLessons: List<LessonScheduleItem>,
        settings: VibeAdvancedSettings,
    ): Pair<Long, Long>? {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val todayIso = isoOf(cal)
        val lessonsForToday = todayLessons.filter { lesson ->
            val normalized = normalizeIsoDate(lesson.date)
            if (lesson.date.isBlank()) {
                val beginUtc = lesson.beginUtcMs
                beginUtc == null || MoskvenokQrScheduleStore.formatEpochIsoDate(beginUtc) == todayIso
            } else {
                normalized == todayIso
            }
        }
        val excludeExtra = settings.moskvenokExcludeExtraLessons
        val mainLessons = lessonsForToday.filter { lesson ->
            !lesson.isCanceled && (
                !excludeExtra || (
                    !lesson.isExtraActivity &&
                        !lesson.source.equals("CUSTOM_CLUB", ignoreCase = true) &&
                        !lesson.source.equals("EC", ignoreCase = true)
                    )
                )
        }
        // Schedule for today is known but there is not a single main lesson (holiday / day off).
        if (lessonsForToday.isNotEmpty() && mainLessons.isEmpty()) return null

        val slots = mainLessons.mapNotNull { MoskvenokQrScheduleStore.parseLessonTimeSlot(it, todayIso) }
        if (slots.isEmpty()) {
            // Schedule for today is not loaded yet -> conservative fallback school window (07:15..16:00).
            val fallbackStartMs = dayTimeMs(cal, FALLBACK_START_MINUTES / 60, FALLBACK_START_MINUTES % 60)
            val fallbackEndMs = dayTimeMs(cal, FALLBACK_END_MINUTES / 60, FALLBACK_END_MINUTES % 60)
            return fallbackStartMs to fallbackEndMs
        }

        val leadMin = maxOf(settings.moskvenokBeforeFirstLessonMin, MIN_LEAD_BEFORE_FIRST_LESSON_MIN)
        val earliestStartMs = dayTimeMs(cal, EARLIEST_START_MINUTES / 60, EARLIEST_START_MINUTES % 60)
        val windowStartMs = maxOf(slots.minOf { it.startTimeMs } - leadMin * 60_000L, earliestStartMs)
        val windowEndMs = slots.maxOf { it.endTimeMs } + GRACE_AFTER_LAST_LESSON_MIN * 60_000L
        return windowStartMs to windowEndMs
    }

    private fun isWithinLegacyPreFetchWindow(
        cal: Calendar,
        config: MoskvenokQrScheduleConfig,
        preFetchMinutesBefore: Int,
    ): Boolean {
        val currentMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val lead = preFetchMinutesBefore.coerceIn(1, 30) + 15
        val entryStart = (config.entryStartMinutes - lead).coerceAtLeast(EARLIEST_START_MINUTES)
        val entryEnd = (config.entryEndMinutes + GRACE_AFTER_LAST_LESSON_MIN).coerceAtMost(23 * 60 + 59)
        if (currentMinutes in entryStart..entryEnd) return true
        if (config.exitWindowEnabled) {
            val exitStart = (config.exitStartMinutes - lead).coerceAtLeast(EARLIEST_START_MINUTES)
            val exitEnd = (config.exitEndMinutes + GRACE_AFTER_LAST_LESSON_MIN).coerceAtMost(23 * 60 + 59)
            if (currentMinutes in exitStart..exitEnd) return true
        }
        return false
    }

    /**
     * Returns `weekend` / `summer` / `vacation` when the calendar day is NOT a school day,
     * or `null` when it is a regular school day.
     */
    fun blockedDayReason(
        day: Calendar,
        vacations: List<PeriodScheduleItemDTO>,
        corePeriods: List<CorePeriodItemDTO> = emptyList(),
    ): String? {
        val dow = day.get(Calendar.DAY_OF_WEEK)
        if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) return REASON_WEEKEND
        val month = day.get(Calendar.MONTH)
        if (month == Calendar.JUNE || month == Calendar.JULY || month == Calendar.AUGUST) return REASON_SUMMER
        return if (isVacationDay(isoOf(day), vacations, corePeriods)) REASON_VACATION else null
    }

    fun isSchoolDay(
        day: Calendar,
        vacations: List<PeriodScheduleItemDTO>,
        corePeriods: List<CorePeriodItemDTO> = emptyList(),
    ): Boolean = blockedDayReason(day, vacations, corePeriods) == null

    fun isVacationDay(
        dayIso: String,
        vacations: List<PeriodScheduleItemDTO>,
        corePeriods: List<CorePeriodItemDTO> = emptyList(),
    ): Boolean {
        val iso = normalizeIsoDate(dayIso) ?: dayIso.take(10)
        val byDay = vacations.any { item ->
            val isVac = item.type.equals("vacation", ignoreCase = true) ||
                item.type.equals("holiday", ignoreCase = true) ||
                item.title.contains("каникул", ignoreCase = true)
            val itemIso = normalizeIsoDate(item.date) ?: item.date.take(10)
            isVac && itemIso == iso
        }
        if (byDay) return true
        return corePeriods.any { period ->
            val isVac = period.isVacation == true ||
                period.name.orEmpty().contains("каникул", ignoreCase = true)
            val begin = normalizeIsoDate(period.beginDate.orEmpty()) ?: period.beginDate.orEmpty().take(10)
            val end = normalizeIsoDate(period.endDate.orEmpty()) ?: period.endDate.orEmpty().take(10)
            isVac && begin.isNotBlank() && end.isNotBlank() && iso >= begin && iso <= end
        }
    }

    private fun dayTimeMs(day: Calendar, hour: Int, minute: Int): Long =
        (day.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun normalizeIsoDate(raw: String): String? {
        val cleaned = raw.trim().substringBefore("T").substringBefore(" ").trim()
        if (cleaned.isBlank()) return null
        val dash = cleaned.split("-")
        if (dash.size == 3) {
            val y = dash[0].toIntOrNull() ?: return null
            val m = dash[1].toIntOrNull() ?: return null
            val d = dash[2].toIntOrNull() ?: return null
            if (y in 2000..2100 && m in 1..12 && d in 1..31) {
                return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
            }
        }
        val dot = cleaned.split(".")
        if (dot.size == 3) {
            val d = dot[0].toIntOrNull() ?: return null
            val m = dot[1].toIntOrNull() ?: return null
            val y = dot[2].toIntOrNull() ?: return null
            if (y in 2000..2100 && m in 1..12 && d in 1..31) {
                return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
            }
        }
        return null
    }

    private fun allow() = SchoolGateDecision(true, REASON_OK)

    private fun deny(reason: String) = SchoolGateDecision(false, reason)

    internal fun isoOf(cal: Calendar): String = String.format(
        Locale.US,
        "%04d-%02d-%02d",
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH),
    )
}

object MoskvenokQrScheduleStore {
    const val ACTION_OPEN_MOSKVENOK_QR = "ru.mesh.vibediary.ACTION_OPEN_MOSKVENOK_QR"
    const val ACTION_PREFETCH_MOSKVENOK_QR = "ru.mesh.vibediary.ACTION_PREFETCH_MOSKVENOK_QR"

    private const val PREFS_NAME = "moskvenok_qr_schedule"
    private const val KEY_AUTO_REFRESH = "auto_refresh_on_app_open"
    private const val KEY_AUTO_OPEN_ENABLED = "auto_open_enabled"
    private const val KEY_ENTRY_START = "entry_start_minutes"
    private const val KEY_ENTRY_END = "entry_end_minutes"
    private const val KEY_EXIT_ENABLED = "exit_window_enabled"
    private const val KEY_EXIT_START = "exit_start_minutes"
    private const val KEY_EXIT_END = "exit_end_minutes"
    private const val KEY_WEEKDAYS_ONLY = "weekdays_only"

    internal const val EXTRA_WINDOW_KIND = "window_kind"
    internal const val WINDOW_KIND_LESSON_FIRST = "lesson_first"
    internal const val WINDOW_KIND_LESSON_LAST = "lesson_last"
    internal const val WINDOW_KIND_LESSON_IN_SCHOOL = "lesson_in_school"
    internal const val WINDOW_KIND_LESSON_MIDNIGHT = "lesson_midnight"

    private const val REQUEST_CODE_PREFETCH_ENTRY = 7411
    private const val REQUEST_CODE_PREFETCH_EXIT = 7412
    private const val REQUEST_CODE_LESSON_FIRST = 7421
    private const val REQUEST_CODE_LESSON_LAST = 7422
    private const val REQUEST_CODE_LESSON_MIDNIGHT = 7423
    private const val REQUEST_CODE_LESSON_IN_SCHOOL = 7424

    private const val MINUTES_PER_DAY = 24 * 60
    const val MIN_IN_SCHOOL_REFRESH_GAP_MS = 15 * 60_000L
    const val DEFAULT_IN_SCHOOL_REFRESH_GAP_MS = 30 * 60_000L
    const val IMMEDIATE_CATCHUP_COOLDOWN_MS = 5 * 60_000L
    const val FALLBACK_FIRST_LESSON_START_MINUTES = 8 * 60 + 30
    const val FALLBACK_LAST_LESSON_END_MINUTES = 14 * 60 + 15

    @Volatile
    private var inMemoryConfig: MoskvenokQrScheduleConfig = MoskvenokQrScheduleConfig()

    fun load(context: Context?): MoskvenokQrScheduleConfig {
        val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?: return inMemoryConfig
        val defaults = MoskvenokQrScheduleConfig()
        val loaded = MoskvenokQrScheduleConfig(
            autoRefreshOnAppOpen = prefs.getBoolean(KEY_AUTO_REFRESH, defaults.autoRefreshOnAppOpen),
            autoOpenEnabled = prefs.getBoolean(KEY_AUTO_OPEN_ENABLED, defaults.autoOpenEnabled),
            entryStartMinutes = normalizeMinutes(prefs.getInt(KEY_ENTRY_START, defaults.entryStartMinutes)),
            entryEndMinutes = normalizeMinutes(prefs.getInt(KEY_ENTRY_END, defaults.entryEndMinutes)),
            exitWindowEnabled = prefs.getBoolean(KEY_EXIT_ENABLED, defaults.exitWindowEnabled),
            exitStartMinutes = normalizeMinutes(prefs.getInt(KEY_EXIT_START, defaults.exitStartMinutes)),
            exitEndMinutes = normalizeMinutes(prefs.getInt(KEY_EXIT_END, defaults.exitEndMinutes)),
            weekdaysOnly = prefs.getBoolean(KEY_WEEKDAYS_ONLY, defaults.weekdaysOnly),
        )
        inMemoryConfig = loaded
        return loaded
    }

    fun save(context: Context?, config: MoskvenokQrScheduleConfig) {
        val normalized = config.copy(
            entryStartMinutes = normalizeMinutes(config.entryStartMinutes),
            entryEndMinutes = normalizeMinutes(config.entryEndMinutes),
            exitStartMinutes = normalizeMinutes(config.exitStartMinutes),
            exitEndMinutes = normalizeMinutes(config.exitEndMinutes),
        )
        inMemoryConfig = normalized
        val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
        prefs.edit()
            .putBoolean(KEY_AUTO_REFRESH, normalized.autoRefreshOnAppOpen)
            .putBoolean(KEY_AUTO_OPEN_ENABLED, normalized.autoOpenEnabled)
            .putInt(KEY_ENTRY_START, normalized.entryStartMinutes)
            .putInt(KEY_ENTRY_END, normalized.entryEndMinutes)
            .putBoolean(KEY_EXIT_ENABLED, normalized.exitWindowEnabled)
            .putInt(KEY_EXIT_START, normalized.exitStartMinutes)
            .putInt(KEY_EXIT_END, normalized.exitEndMinutes)
            .putBoolean(KEY_WEEKDAYS_ONLY, normalized.weekdaysOnly)
            .apply()
        runCatching { schedulePreFetchAlarms(context) }
        runCatching { scheduleLessonPreFetchAlarms(context) }
    }

    fun shouldAutoOpenNow(
        context: Context?,
        calendar: Calendar = Calendar.getInstance(),
    ): Boolean {
        val config = load(context)
        val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)
        val currentMinutes = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        return isWithinScheduleWindow(config, dayOfWeek, currentMinutes)
    }

    fun isWithinScheduleWindow(
        config: MoskvenokQrScheduleConfig,
        dayOfWeek: Int,
        currentMinutes: Int,
    ): Boolean {
        if (!config.autoOpenEnabled) return false
        if (config.weekdaysOnly && !isWeekday(dayOfWeek)) return false
        val inEntry = isWithinInterval(currentMinutes, config.entryStartMinutes, config.entryEndMinutes)
        val inExit = config.exitWindowEnabled &&
            isWithinInterval(currentMinutes, config.exitStartMinutes, config.exitEndMinutes)
        return inEntry || inExit
    }

    /**
     * Pure JVM-testable calculation of the next AlarmManager trigger timestamp (ms)
     * `minutesBefore` minutes ahead of `windowStartMinutes`.
     */
    fun computeNextPreFetchTriggerMillis(
        config: MoskvenokQrScheduleConfig,
        minutesBefore: Int,
        windowStartMinutes: Int,
        now: Calendar = Calendar.getInstance(),
        vacations: List<PeriodScheduleItemDTO> = emptyList(),
        corePeriods: List<CorePeriodItemDTO> = emptyList(),
    ): Long {
        val leadMinutes = minutesBefore.coerceIn(1, 30)
        val targetMinutes = normalizeMinutes(windowStartMinutes - leadMinutes)
        val candidate = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, targetMinutes / 60)
            set(Calendar.MINUTE, targetMinutes % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (candidate.timeInMillis <= now.timeInMillis) {
            candidate.add(Calendar.DAY_OF_YEAR, 1)
        }
        var guard = 0
        while (guard < 120) {
            val blocked = MoskvenokQrSchoolGate.blockedDayReason(candidate, vacations, corePeriods)
            if (blocked == null) break
            if (!config.weekdaysOnly && blocked == MoskvenokQrSchoolGate.REASON_WEEKEND) break
            candidate.add(Calendar.DAY_OF_YEAR, 1)
            guard++
        }
        return candidate.timeInMillis
    }

    /**
     * Schedules lightweight AlarmManager wakeups `advSettings.moskvenokPreFetchMinutesBefore`
     * minutes before each enabled QR auto-open interval starts so a fresh QR is cached while
     * the student still has strong internet outside school.
     */
    fun schedulePreFetchAlarms(context: Context?) {
        val appCtx = context?.applicationContext ?: return
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val config = load(appCtx)
        val advSettings = VibeAdvancedSettingsStore.load(appCtx)
        val minutesBefore = advSettings.moskvenokPreFetchMinutesBefore.coerceIn(1, 30)

        val entryPi = buildPreFetchPendingIntent(appCtx, REQUEST_CODE_PREFETCH_ENTRY, "entry")
        val exitPi = buildPreFetchPendingIntent(appCtx, REQUEST_CODE_PREFETCH_EXIT, "exit")

        if (!config.autoOpenEnabled) {
            runCatching { alarmManager.cancel(entryPi) }
            runCatching { alarmManager.cancel(exitPi) }
            return
        }

        val sm = SessionManager(appCtx)
        val vacations = runCatching { sm.cachedPeriodsSchedules.orEmpty() }.getOrDefault(emptyList())
        val corePeriods = runCatching { sm.cachedCorePeriods.orEmpty() }.getOrDefault(emptyList())

        val entryTriggerMs = computeNextPreFetchTriggerMillis(
            config = config,
            minutesBefore = minutesBefore,
            windowStartMinutes = config.entryStartMinutes,
            vacations = vacations,
            corePeriods = corePeriods,
        )
        scheduleAlarmSafe(alarmManager, entryTriggerMs, entryPi)

        if (config.exitWindowEnabled) {
            val exitTriggerMs = computeNextPreFetchTriggerMillis(
                config = config,
                minutesBefore = minutesBefore,
                windowStartMinutes = config.exitStartMinutes,
                vacations = vacations,
                corePeriods = corePeriods,
            )
            scheduleAlarmSafe(alarmManager, exitTriggerMs, exitPi)
        } else {
            runCatching { alarmManager.cancel(exitPi) }
        }
    }

    fun cancelPreFetchAlarms(context: Context?) {
        val appCtx = context?.applicationContext ?: return
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { alarmManager.cancel(buildPreFetchPendingIntent(appCtx, REQUEST_CODE_PREFETCH_ENTRY, "entry")) }
        runCatching { alarmManager.cancel(buildPreFetchPendingIntent(appCtx, REQUEST_CODE_PREFETCH_EXIT, "exit")) }
    }

    /**
     * Pure JVM-testable calculation of upcoming lesson-based QR pre-fetch triggers:
     * - 1st main lesson start minus [VibeAdvancedSettings.moskvenokBeforeFirstLessonMin] (if > 0)
     * - Last main lesson end minus [VibeAdvancedSettings.moskvenokBeforeLastLessonEndMin] (if > 0)
     * - Excludes extra activities (`isExtraActivity`, `EC`, `CUSTOM_CLUB`) when
     *   [VibeAdvancedSettings.moskvenokExcludeExtraLessons] is true.
     * - Falls through to [tomorrowLessons] on [tomorrowIso] when today has no remaining future triggers.
     */
    fun computeLessonQrPreFetchTriggers(
        todayLessons: List<LessonScheduleItem>,
        tomorrowLessons: List<LessonScheduleItem>,
        todayIso: String,
        tomorrowIso: String,
        nowMs: Long,
        settings: VibeAdvancedSettings,
        vacations: List<PeriodScheduleItemDTO> = emptyList(),
        corePeriods: List<CorePeriodItemDTO> = emptyList(),
        upcomingLessonsByDate: Map<String, List<LessonScheduleItem>> = emptyMap(),
    ): List<LessonQrPreFetchTrigger> {
        if (!settings.moskvenokLessonPreFetchEnabled) return emptyList()
        val beforeFirstMin = settings.moskvenokBeforeFirstLessonMin.coerceIn(0, 60)
        val beforeLastEndMin = settings.moskvenokBeforeLastLessonEndMin.coerceIn(0, 60)
        if (beforeFirstMin == 0 && beforeLastEndMin == 0) return emptyList()

        // Never schedule anything for weekends, summer or vacations.
        val todayCal = parseIsoToCalendar(todayIso)
            ?: Calendar.getInstance().apply { timeInMillis = nowMs }
        if (MoskvenokQrSchoolGate.isSchoolDay(todayCal, vacations, corePeriods)) {
            val todayTriggers = computeDayLessonPreFetchTriggers(
                lessons = todayLessons,
                dayIso = todayIso,
                nowMs = nowMs,
                beforeFirstMin = beforeFirstMin,
                beforeLastEndMin = beforeLastEndMin,
                excludeExtra = settings.moskvenokExcludeExtraLessons,
            )
            if (todayTriggers.isNotEmpty()) return todayTriggers
        }

        // Roll over to the nearest following school day (Mon-Fri, not summer, not vacation).
        val dayCal = parseIsoToCalendar(tomorrowIso)
            ?: (todayCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        var currentIso = tomorrowIso
        for (offset in 0 until MAX_LOOKAHEAD_DAYS) {
            if (offset > 0) {
                dayCal.add(Calendar.DAY_OF_YEAR, 1)
                currentIso = MoskvenokQrSchoolGate.isoOf(dayCal)
            }
            if (!MoskvenokQrSchoolGate.isSchoolDay(dayCal, vacations, corePeriods)) continue
            val lessons = if (offset == 0) {
                tomorrowLessons
            } else {
                upcomingLessonsByDate[currentIso].orEmpty()
            }
            val triggers = computeDayLessonPreFetchTriggers(
                lessons = lessons,
                dayIso = currentIso,
                nowMs = nowMs,
                beforeFirstMin = beforeFirstMin,
                beforeLastEndMin = beforeLastEndMin,
                excludeExtra = settings.moskvenokExcludeExtraLessons,
            )
            if (triggers.isNotEmpty()) return triggers
        }
        return emptyList()
    }

    private const val MAX_LOOKAHEAD_DAYS = 14

    private fun parseIsoToCalendar(iso: String): Calendar? {
        val parts = iso.trim().take(10).split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31) return null
        return Calendar.getInstance().apply {
            clear()
            set(y, m - 1, d, 12, 0, 0)
        }
    }

    /**
     * Evaluates [MoskvenokQrSchoolGate] against the locally cached schedule / periods / settings.
     * Zero network. Safe to call from a BroadcastReceiver or a Worker.
     */
    fun evaluateSchoolGateNow(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        settings: VibeAdvancedSettings = VibeAdvancedSettingsStore.load(context),
        includeLegacyConfig: Boolean = false,
    ): SchoolGateDecision {
        val sm = SessionManager(context.applicationContext)
        val todayIso = formatEpochIsoDate(nowMs)
        val weekMap = runCatching { sm.cachedWeekSchedule.orEmpty() }.getOrDefault(emptyMap())
        val lessons = resolveLessonsForDay(
            weekMap = weekMap,
            fallbackList = runCatching { sm.cachedScheduleToday.orEmpty() }.getOrDefault(emptyList()),
            dayIso = todayIso,
        )
        val vacations = runCatching { sm.cachedPeriodsSchedules.orEmpty() }.getOrDefault(emptyList())
        val core = runCatching { sm.cachedCorePeriods.orEmpty() }.getOrDefault(emptyList())
        val legacyConfig = if (includeLegacyConfig) load(context) else null
        return MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = nowMs,
            todayLessons = lessons,
            vacations = vacations,
            settings = settings,
            corePeriods = core,
            legacyScheduleConfig = legacyConfig,
        )
    }

    /**
     * Resolves lessons for [dayIso] from [weekMap] (handling both `yyyy-MM-dd` and `dd.MM.yyyy` keys)
     * or falls back to [fallbackList] filtered strictly to [dayIso] so stale yesterday cache is never
     * mistaken for today's schedule.
     */
    fun resolveLessonsForDay(
        weekMap: Map<String, List<LessonScheduleItem>>,
        fallbackList: List<LessonScheduleItem>,
        dayIso: String,
    ): List<LessonScheduleItem> {
        val normalizedTarget = normalizeLessonDateIso(dayIso) ?: dayIso.trim()
        val fromWeek = weekMap[normalizedTarget]?.takeIf { it.isNotEmpty() }
            ?: weekMap.entries.firstOrNull { (k, v) ->
                v.isNotEmpty() && normalizeLessonDateIso(k) == normalizedTarget
            }?.value
        if (!fromWeek.isNullOrEmpty()) return fromWeek
        return fallbackList.filter { lesson ->
            val d = lesson.date.trim()
            if (d.isBlank()) {
                val beginUtc = lesson.beginUtcMs
                beginUtc == null || formatEpochIsoDate(beginUtc) == normalizedTarget
            } else {
                normalizeLessonDateIso(d) == normalizedTarget
            }
        }
    }

    /**
     * Fallback triggers for a valid school day when today's schedule has not been cached yet
     * (e.g. Monday morning after the weekend before the app is opened). Strictly respects
     * Mon-Fri, non-summer, non-vacation rules.
     */
    fun computeFallbackSchoolTriggers(
        todayIso: String,
        nowMs: Long,
        settings: VibeAdvancedSettings,
        vacations: List<PeriodScheduleItemDTO> = emptyList(),
        corePeriods: List<CorePeriodItemDTO> = emptyList(),
    ): List<LessonQrPreFetchTrigger> {
        if (!settings.moskvenokLessonPreFetchEnabled) return emptyList()
        val beforeFirstMin = settings.moskvenokBeforeFirstLessonMin.coerceIn(0, 60)
        val beforeLastEndMin = settings.moskvenokBeforeLastLessonEndMin.coerceIn(0, 60)
        if (beforeFirstMin == 0 && beforeLastEndMin == 0) return emptyList()

        val dayCal = parseIsoToCalendar(todayIso)
            ?: Calendar.getInstance().apply { timeInMillis = nowMs }
        for (offset in 0 until MAX_LOOKAHEAD_DAYS) {
            if (offset > 0) dayCal.add(Calendar.DAY_OF_YEAR, 1)
            if (!MoskvenokQrSchoolGate.isSchoolDay(dayCal, vacations, corePeriods)) continue
            val iso = MoskvenokQrSchoolGate.isoOf(dayCal)
            val list = mutableListOf<LessonQrPreFetchTrigger>()
            if (beforeFirstMin > 0) {
                val targetMin = (FALLBACK_FIRST_LESSON_START_MINUTES - beforeFirstMin)
                    .coerceIn(MoskvenokQrSchoolGate.FALLBACK_START_MINUTES, FALLBACK_FIRST_LESSON_START_MINUTES)
                val triggerMs = parseLocalDateTimeMs(iso, formatMinutesHm(targetMin))
                if (triggerMs != null && triggerMs > nowMs) {
                    list += LessonQrPreFetchTrigger(
                        triggerAtMs = triggerMs,
                        kind = LessonQrPreFetchKind.BEFORE_FIRST_LESSON,
                        lessonSubject = "Школьное окно",
                        lessonTimeLabel = formatMinutesHm(FALLBACK_FIRST_LESSON_START_MINUTES),
                    )
                }
            }
            if (beforeLastEndMin > 0) {
                val targetMin = (FALLBACK_LAST_LESSON_END_MINUTES - beforeLastEndMin)
                    .coerceIn(13 * 60, MoskvenokQrSchoolGate.FALLBACK_END_MINUTES - 15)
                val triggerMs = parseLocalDateTimeMs(iso, formatMinutesHm(targetMin))
                if (triggerMs != null && triggerMs > nowMs) {
                    list += LessonQrPreFetchTrigger(
                        triggerAtMs = triggerMs,
                        kind = LessonQrPreFetchKind.BEFORE_LAST_LESSON_END,
                        lessonSubject = "Школьное окно",
                        lessonTimeLabel = formatMinutesHm(FALLBACK_LAST_LESSON_END_MINUTES),
                    )
                }
            }
            if (list.isNotEmpty()) return list.sortedBy { it.triggerAtMs }
        }
        return emptyList()
    }

    /**
     * Computes the next keep-fresh QR wakeup while the student is actively inside today's
     * school window (Mon-Fri, not summer, not vacation). Returns `null` outside school hours
     * or when the currently cached QR stays valid through the end of the school day.
     */
    fun computeNextInSchoolRefreshTrigger(
        nowMs: Long,
        todayLessons: List<LessonScheduleItem>,
        todayIso: String,
        settings: VibeAdvancedSettings,
        vacations: List<PeriodScheduleItemDTO> = emptyList(),
        corePeriods: List<CorePeriodItemDTO> = emptyList(),
        cachedFetchedAtMs: Long = 0L,
        cachedValidTimeMs: Long = 0L,
    ): LessonQrPreFetchTrigger? {
        if (!settings.moskvenokLessonPreFetchEnabled) return null
        if (settings.moskvenokBeforeFirstLessonMin <= 0 && settings.moskvenokBeforeLastLessonEndMin <= 0) return null
        val gate = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = nowMs,
            todayLessons = todayLessons,
            vacations = vacations,
            settings = settings,
            corePeriods = corePeriods,
        )
        if (!gate.allowed) return null

        val bounds = MoskvenokQrSchoolGate.computeSchoolWindowBoundsMs(
            nowMs = nowMs,
            todayLessons = todayLessons,
            settings = settings,
        ) ?: return null
        val maxTriggerMs = bounds.second - 5 * 60_000L
        if (nowMs >= maxTriggerMs) return null

        val targetMs = if (cachedFetchedAtMs > 0L && cachedValidTimeMs > 0L) {
            val expiresAt = cachedFetchedAtMs + cachedValidTimeMs
            val lead = minOf(cachedValidTimeMs / 4L, 5 * 60_000L).coerceAtLeast(60_000L)
            val idealNext = expiresAt - lead
            if (idealNext > maxTriggerMs) return null
            maxOf(idealNext, nowMs + MIN_IN_SCHOOL_REFRESH_GAP_MS)
        } else {
            nowMs + DEFAULT_IN_SCHOOL_REFRESH_GAP_MS
        }
        if (targetMs <= nowMs || targetMs > maxTriggerMs) return null
        return LessonQrPreFetchTrigger(
            triggerAtMs = targetMs,
            kind = LessonQrPreFetchKind.IN_SCHOOL_REFRESH,
            lessonSubject = "В школе по расписанию",
            lessonTimeLabel = formatEpochHm(targetMs),
        )
    }

    /**
     * Combines lesson triggers (with school-day fallback when schedule is not cached yet)
     * plus the in-school keep-fresh trigger, sorted chronologically.
     * Used by both [scheduleLessonPreFetchAlarms] and the UI status card.
     */
    fun computeEffectiveScheduledTriggers(
        todayLessons: List<LessonScheduleItem>,
        tomorrowLessons: List<LessonScheduleItem>,
        todayIso: String,
        tomorrowIso: String,
        nowMs: Long,
        settings: VibeAdvancedSettings,
        vacations: List<PeriodScheduleItemDTO> = emptyList(),
        corePeriods: List<CorePeriodItemDTO> = emptyList(),
        upcomingLessonsByDate: Map<String, List<LessonScheduleItem>> = emptyMap(),
        cachedFetchedAtMs: Long = 0L,
        cachedValidTimeMs: Long = 0L,
    ): List<LessonQrPreFetchTrigger> {
        if (!settings.moskvenokLessonPreFetchEnabled) return emptyList()

        val lessonTriggers = computeLessonQrPreFetchTriggers(
            todayLessons = todayLessons,
            tomorrowLessons = tomorrowLessons,
            todayIso = todayIso,
            tomorrowIso = tomorrowIso,
            nowMs = nowMs,
            settings = settings,
            vacations = vacations,
            corePeriods = corePeriods,
            upcomingLessonsByDate = upcomingLessonsByDate,
        )

        val normalizedTodayIso = normalizeLessonDateIso(todayIso) ?: todayIso
        val todayKnownHasLessons = todayLessons.any { lesson ->
            val d = lesson.date.trim()
            if (d.isBlank()) {
                val beginUtc = lesson.beginUtcMs
                beginUtc == null || formatEpochIsoDate(beginUtc) == normalizedTodayIso
            } else {
                normalizeLessonDateIso(d) == normalizedTodayIso
            }
        }
        val baseTriggers = if (lessonTriggers.isNotEmpty()) {
            lessonTriggers
        } else if (!todayKnownHasLessons) {
            computeFallbackSchoolTriggers(
                todayIso = todayIso,
                nowMs = nowMs,
                settings = settings,
                vacations = vacations,
                corePeriods = corePeriods,
            )
        } else {
            emptyList()
        }

        val inSchool = computeNextInSchoolRefreshTrigger(
            nowMs = nowMs,
            todayLessons = todayLessons,
            todayIso = todayIso,
            settings = settings,
            vacations = vacations,
            corePeriods = corePeriods,
            cachedFetchedAtMs = cachedFetchedAtMs,
            cachedValidTimeMs = cachedValidTimeMs,
        )

        val combined = mutableListOf<LessonQrPreFetchTrigger>()
        combined.addAll(baseTriggers)
        if (inSchool != null) {
            // Avoid redundant in-school trigger if another lesson trigger is already within 5 min.
            val nearExisting = baseTriggers.any { kotlin.math.abs(it.triggerAtMs - inSchool.triggerAtMs) < 5 * 60_000L }
            if (!nearExisting) {
                combined.add(inSchool)
            }
        }
        return combined.sortedBy { it.triggerAtMs }
    }

    private fun computeDayLessonPreFetchTriggers(
        lessons: List<LessonScheduleItem>,
        dayIso: String,
        nowMs: Long,
        beforeFirstMin: Int,
        beforeLastEndMin: Int,
        excludeExtra: Boolean,
    ): List<LessonQrPreFetchTrigger> {
        if (lessons.isEmpty() || dayIso.isBlank()) return emptyList()

        data class ParsedLesson(
            val subject: String,
            val startMs: Long,
            val endMs: Long,
        )

        val eligible = lessons.filter { lesson ->
            !lesson.isCanceled && (
                !excludeExtra || (
                    !lesson.isExtraActivity &&
                        !lesson.source.equals("CUSTOM_CLUB", ignoreCase = true) &&
                        !lesson.source.equals("EC", ignoreCase = true)
                    )
                )
        }
        if (eligible.isEmpty()) return emptyList()

        val parsed = eligible.mapNotNull { lesson ->
            val slot = parseLessonTimeSlot(lesson, dayIso) ?: return@mapNotNull null
            ParsedLesson(
                subject = slot.subject.trim(),
                startMs = slot.startTimeMs,
                endMs = slot.endTimeMs,
            )
        }
        if (parsed.isEmpty()) return emptyList()

        val triggers = mutableListOf<LessonQrPreFetchTrigger>()
        val firstLesson = parsed.minByOrNull { it.startMs }
        if (firstLesson != null && beforeFirstMin > 0) {
            val triggerAtMs = firstLesson.startMs - beforeFirstMin * 60_000L
            if (triggerAtMs > nowMs) {
                triggers += LessonQrPreFetchTrigger(
                    triggerAtMs = triggerAtMs,
                    kind = LessonQrPreFetchKind.BEFORE_FIRST_LESSON,
                    lessonSubject = firstLesson.subject.ifBlank { "1-й урок" },
                    lessonTimeLabel = formatEpochHm(firstLesson.startMs),
                )
            }
        }

        val lastLesson = parsed.maxByOrNull { it.endMs }
        if (lastLesson != null && beforeLastEndMin > 0) {
            val triggerAtMs = lastLesson.endMs - beforeLastEndMin * 60_000L
            if (triggerAtMs > nowMs) {
                triggers += LessonQrPreFetchTrigger(
                    triggerAtMs = triggerAtMs,
                    kind = LessonQrPreFetchKind.BEFORE_LAST_LESSON_END,
                    lessonSubject = lastLesson.subject.ifBlank { "Последний урок" },
                    lessonTimeLabel = formatEpochHm(lastLesson.endMs),
                )
            }
        }

        return triggers.sortedBy { it.triggerAtMs }
    }

    /**
     * Schedules exact AlarmManager wakeups + a resilient WorkManager delayed backup for
     * lesson-based Moskvenok QR pre-fetch (before 1st main lesson, keep-fresh while in school,
     * before last main lesson end) plus a 00:05 daily refresh.
     * Fires unconditionally on any available internet connection (Wi-Fi / cellular).
     */
    fun scheduleLessonPreFetchAlarms(
        context: Context?,
        todayLessons: List<LessonScheduleItem>? = null,
        tomorrowLessons: List<LessonScheduleItem>? = null,
        nowMs: Long = System.currentTimeMillis(),
        allowImmediateCatchUp: Boolean = false,
    ) {
        val appCtx = context?.applicationContext ?: return
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val advSettings = VibeAdvancedSettingsStore.load(appCtx)

        val firstPi = buildPreFetchPendingIntent(appCtx, REQUEST_CODE_LESSON_FIRST, WINDOW_KIND_LESSON_FIRST)
        val lastPi = buildPreFetchPendingIntent(appCtx, REQUEST_CODE_LESSON_LAST, WINDOW_KIND_LESSON_LAST)
        val inSchoolPi = buildPreFetchPendingIntent(appCtx, REQUEST_CODE_LESSON_IN_SCHOOL, WINDOW_KIND_LESSON_IN_SCHOOL)
        val midnightPi = buildPreFetchPendingIntent(appCtx, REQUEST_CODE_LESSON_MIDNIGHT, WINDOW_KIND_LESSON_MIDNIGHT)

        if (!advSettings.moskvenokLessonPreFetchEnabled) {
            runCatching { alarmManager.cancel(firstPi) }
            runCatching { alarmManager.cancel(lastPi) }
            runCatching { alarmManager.cancel(inSchoolPi) }
            runCatching { alarmManager.cancel(midnightPi) }
            runCatching { MoskvenokQrSqueezeWorker.cancelScheduledTrigger(appCtx) }
            return
        }

        val todayIso = formatEpochIsoDate(nowMs)
        val tomorrowIso = formatEpochIsoDate(
            Calendar.getInstance().apply {
                timeInMillis = nowMs
                add(Calendar.DAY_OF_YEAR, 1)
            }.timeInMillis
        )

        val sm = SessionManager(appCtx)
        val weekMap = runCatching { sm.cachedWeekSchedule.orEmpty() }.getOrDefault(emptyMap())
        val normalizedWeekMap = buildMap<String, List<LessonScheduleItem>> {
            weekMap.forEach { (k, v) ->
                val norm = normalizeLessonDateIso(k) ?: k.trim()
                if (v.isNotEmpty() || !containsKey(norm)) {
                    put(norm, v)
                }
            }
        }
        val resolvedToday = todayLessons?.takeIf { it.isNotEmpty() }
            ?: resolveLessonsForDay(
                weekMap = normalizedWeekMap,
                fallbackList = runCatching { sm.cachedScheduleToday.orEmpty() }.getOrDefault(emptyList()),
                dayIso = todayIso,
            )
        val resolvedTomorrow = tomorrowLessons?.takeIf { it.isNotEmpty() }
            ?: resolveLessonsForDay(
                weekMap = normalizedWeekMap,
                fallbackList = runCatching { sm.cachedScheduleTomorrow.orEmpty() }.getOrDefault(emptyList()),
                dayIso = tomorrowIso,
            )

        val vacations = runCatching { sm.cachedPeriodsSchedules.orEmpty() }.getOrDefault(emptyList())
        val corePeriods = runCatching { sm.cachedCorePeriods.orEmpty() }.getOrDefault(emptyList())
        val cachedSnapshot = runCatching { MoskvenokRepository.peekCachedSnapshot(appCtx) }.getOrNull()

        val triggers = computeEffectiveScheduledTriggers(
            todayLessons = resolvedToday,
            tomorrowLessons = resolvedTomorrow,
            todayIso = todayIso,
            tomorrowIso = tomorrowIso,
            nowMs = nowMs,
            settings = advSettings,
            vacations = vacations,
            corePeriods = corePeriods,
            upcomingLessonsByDate = normalizedWeekMap,
            cachedFetchedAtMs = cachedSnapshot?.fetchedAtMs ?: 0L,
            cachedValidTimeMs = cachedSnapshot?.validTimeMs ?: 0L,
        )

        val firstTrigger = triggers.firstOrNull { it.kind == LessonQrPreFetchKind.BEFORE_FIRST_LESSON }
        if (firstTrigger != null) {
            scheduleAlarmSafe(alarmManager, firstTrigger.triggerAtMs, firstPi)
        } else {
            runCatching { alarmManager.cancel(firstPi) }
        }

        val lastTrigger = triggers.firstOrNull { it.kind == LessonQrPreFetchKind.BEFORE_LAST_LESSON_END }
        if (lastTrigger != null) {
            scheduleAlarmSafe(alarmManager, lastTrigger.triggerAtMs, lastPi)
        } else {
            runCatching { alarmManager.cancel(lastPi) }
        }

        val inSchoolTrigger = triggers.firstOrNull { it.kind == LessonQrPreFetchKind.IN_SCHOOL_REFRESH }
        if (inSchoolTrigger != null) {
            scheduleAlarmSafe(alarmManager, inSchoolTrigger.triggerAtMs, inSchoolPi)
        } else {
            runCatching { alarmManager.cancel(inSchoolPi) }
        }

        val earliest = triggers.firstOrNull()
        if (earliest != null) {
            val windowKind = when (earliest.kind) {
                LessonQrPreFetchKind.BEFORE_FIRST_LESSON -> WINDOW_KIND_LESSON_FIRST
                LessonQrPreFetchKind.BEFORE_LAST_LESSON_END -> WINDOW_KIND_LESSON_LAST
                LessonQrPreFetchKind.IN_SCHOOL_REFRESH -> WINDOW_KIND_LESSON_IN_SCHOOL
            }
            runCatching {
                MoskvenokQrSqueezeWorker.scheduleNextTrigger(
                    context = appCtx,
                    triggerAtMs = earliest.triggerAtMs,
                    nowMs = nowMs,
                    windowKind = windowKind,
                )
            }
        } else {
            runCatching { MoskvenokQrSqueezeWorker.cancelScheduledTrigger(appCtx) }
        }

        val nextMidnightMs = computeNextMidnightRefreshMs(nowMs)
        scheduleAlarmSafe(alarmManager, nextMidnightMs, midnightPi)

        // If the student is already inside today's school window and the cached QR is missing/expired,
        // kick off an immediate background squeeze (throttled to avoid loops).
        if (allowImmediateCatchUp) {
            maybeCatchUpInSchoolNow(
                appCtx = appCtx,
                sm = sm,
                nowMs = nowMs,
                todayLessons = resolvedToday,
                vacations = vacations,
                corePeriods = corePeriods,
                advSettings = advSettings,
                cachedSnapshot = cachedSnapshot,
            )
        }
    }

    private fun maybeCatchUpInSchoolNow(
        appCtx: Context,
        sm: SessionManager,
        nowMs: Long,
        todayLessons: List<LessonScheduleItem>,
        vacations: List<PeriodScheduleItemDTO>,
        corePeriods: List<CorePeriodItemDTO>,
        advSettings: VibeAdvancedSettings,
        cachedSnapshot: ru.mesh.expressive.data.repository.MoskvenokSnapshot?,
    ) {
        if (!sm.getActiveRegion().isMoscowRegion) return
        if (!sm.resolveCookieSessionLogin() && sm.mosIdSession.isNullOrBlank()) return
        val decision = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = nowMs,
            todayLessons = todayLessons,
            vacations = vacations,
            settings = advSettings,
            corePeriods = corePeriods,
        )
        if (!decision.allowed) return
        if (MoskvenokQrSqueezeWorker.isCachedQrFresh(cachedSnapshot, nowMs)) return
        val lastRunMs = MoskvenokQrSqueezeWorker.lastStatus(appCtx)?.lastRunMs ?: 0L
        if (nowMs - lastRunMs in 0 until IMMEDIATE_CATCHUP_COOLDOWN_MS) return
        runCatching {
            MoskvenokQrSqueezeWorker.enqueue(
                context = appCtx,
                windowKind = WINDOW_KIND_LESSON_IN_SCHOOL,
            )
        }
    }

    fun cancelLessonPreFetchAlarms(context: Context?) {
        val appCtx = context?.applicationContext ?: return
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching {
            alarmManager.cancel(buildPreFetchPendingIntent(appCtx, REQUEST_CODE_LESSON_FIRST, WINDOW_KIND_LESSON_FIRST))
        }
        runCatching {
            alarmManager.cancel(buildPreFetchPendingIntent(appCtx, REQUEST_CODE_LESSON_LAST, WINDOW_KIND_LESSON_LAST))
        }
        runCatching {
            alarmManager.cancel(buildPreFetchPendingIntent(appCtx, REQUEST_CODE_LESSON_IN_SCHOOL, WINDOW_KIND_LESSON_IN_SCHOOL))
        }
        runCatching {
            alarmManager.cancel(buildPreFetchPendingIntent(appCtx, REQUEST_CODE_LESSON_MIDNIGHT, WINDOW_KIND_LESSON_MIDNIGHT))
        }
        runCatching { MoskvenokQrSqueezeWorker.cancelScheduledTrigger(appCtx) }
    }

    fun formatEpochHm(epochMs: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMs }
        return String.format(
            Locale.US,
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
        )
    }

    fun formatEpochIsoDate(epochMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMs))
    }

    private val LESSON_TIME_REGEX = Regex("""(\d{1,2})\s*[:.]\s*(\d{2})(?::(\d{2}))?""")

    fun computeNextMidnightRefreshMs(nowMs: Long = System.currentTimeMillis()): Long {
        return Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 5)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun parseLessonTimeSlot(lesson: LessonScheduleItem, todayIso: String): LessonTimeSlot? {
        val normalizedToday = normalizeLessonDateIso(todayIso) ?: todayIso.trim()
        val rawDate = lesson.date.trim()
        val lessonDate = if (rawDate.isBlank()) normalizedToday else (normalizeLessonDateIso(rawDate) ?: rawDate)

        val beginUtc = lesson.beginUtcMs
        val endUtc = lesson.endUtcMs
        if (beginUtc != null && endUtc != null && endUtc > beginUtc) {
            if (rawDate.isNotBlank() && lessonDate != normalizedToday) return null
            if (rawDate.isBlank() && formatEpochIsoDate(beginUtc) != normalizedToday) return null
            return LessonTimeSlot(
                id = lesson.id.ifBlank { "${lesson.lessonNumber}_${lesson.subject}" },
                subject = lesson.subject,
                startTimeMs = beginUtc,
                endTimeMs = endUtc,
            )
        }

        if (lessonDate != normalizedToday) return null

        val startMs = parseLocalDateTimeMs(lessonDate, lesson.startTime) ?: return null
        val endMs = parseLocalDateTimeMs(lessonDate, lesson.endTime) ?: return null
        if (endMs <= startMs) return null

        return LessonTimeSlot(
            id = lesson.id.ifBlank { "${lesson.lessonNumber}_${lesson.subject}" },
            subject = lesson.subject,
            startTimeMs = startMs,
            endTimeMs = endMs,
        )
    }

    fun parseLocalDateTimeMs(dateIso: String, hhMm: String): Long? {
        val normalizedDate = normalizeLessonDateIso(dateIso) ?: return null
        val dateParts = normalizedDate.split("-")
        if (dateParts.size < 3) return null
        val year = dateParts[0].toIntOrNull() ?: return null
        val month = dateParts[1].toIntOrNull() ?: return null
        val day = dateParts[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null

        val rawTime = hhMm.trim().let { raw ->
            if (raw.contains('T')) raw.substringAfter('T') else raw
        }
        val match = LESSON_TIME_REGEX.find(rawTime) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        val second = match.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: 0
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null

        return Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun normalizeLessonDateIso(raw: String): String? {
        val cleaned = raw.trim().substringBefore("T").substringBefore(" ").trim()
        if (cleaned.isBlank()) return null
        val isoParts = cleaned.split("-")
        if (isoParts.size == 3) {
            val y = isoParts[0].toIntOrNull() ?: return null
            val m = isoParts[1].toIntOrNull() ?: return null
            val d = isoParts[2].toIntOrNull() ?: return null
            if (y in 2000..2100 && m in 1..12 && d in 1..31) {
                return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
            }
        }
        val dotParts = cleaned.split(".")
        if (dotParts.size == 3) {
            val d = dotParts[0].toIntOrNull() ?: return null
            val m = dotParts[1].toIntOrNull() ?: return null
            val y = dotParts[2].toIntOrNull() ?: return null
            if (y in 2000..2100 && m in 1..12 && d in 1..31) {
                return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
            }
        }
        return null
    }

    private fun buildPreFetchPendingIntent(
        appCtx: Context,
        requestCode: Int,
        windowKind: String
    ): PendingIntent {
        val intent = Intent(appCtx, MoskvenokQrPreFetchReceiver::class.java).apply {
            action = ACTION_PREFETCH_MOSKVENOK_QR
            putExtra(EXTRA_WINDOW_KIND, windowKind)
        }
        return PendingIntent.getBroadcast(
            appCtx,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleAlarmSafe(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ) {
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
        try {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        } catch (se: SecurityException) {
            Log.w("MoskvenokQrSchedule", "Exact alarm denied, falling back to inexact: ${se.message}")
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        } catch (t: Throwable) {
            Log.w("MoskvenokQrSchedule", "Exact alarm failed, falling back to inexact: ${t.message}")
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        }
    }

    fun formatMinutesHm(minutes: Int): String {
        val normalized = normalizeMinutes(minutes)
        return String.format(Locale.US, "%02d:%02d", normalized / 60, normalized % 60)
    }

    fun resetForTests() {
        inMemoryConfig = MoskvenokQrScheduleConfig()
    }

    private fun isWeekday(dayOfWeek: Int): Boolean {
        return dayOfWeek == Calendar.MONDAY ||
            dayOfWeek == Calendar.TUESDAY ||
            dayOfWeek == Calendar.WEDNESDAY ||
            dayOfWeek == Calendar.THURSDAY ||
            dayOfWeek == Calendar.FRIDAY
    }

    private fun isWithinInterval(currentMinutes: Int, startMinutes: Int, endMinutes: Int): Boolean {
        val current = normalizeMinutes(currentMinutes)
        val start = normalizeMinutes(startMinutes)
        val end = normalizeMinutes(endMinutes)
        return when {
            start == end -> current == start
            start < end -> current in start..end
            else -> current >= start || current <= end
        }
    }

    private fun normalizeMinutes(minutes: Int): Int {
        return ((minutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
    }
}

class MoskvenokQrPreFetchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        runCatching {
            handleReceive(appCtx, intent)
        }.onFailure { err ->
            Log.w("MoskvenokPreFetch", "onReceive failed safely: ${err.message}")
        }
    }

    private fun handleReceive(appCtx: Context, intent: Intent?) {
        val action = intent?.action
        val isExactAlarmPermChanged = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            isExactAlarmPermChanged
        ) {
            MoskvenokQrScheduleStore.schedulePreFetchAlarms(appCtx)
            MoskvenokQrScheduleStore.scheduleLessonPreFetchAlarms(appCtx, allowImmediateCatchUp = true)
            return
        }

        val windowKind = intent?.getStringExtra(MoskvenokQrScheduleStore.EXTRA_WINDOW_KIND)
        if (windowKind == MoskvenokQrScheduleStore.WINDOW_KIND_LESSON_MIDNIGHT) {
            MoskvenokQrScheduleStore.scheduleLessonPreFetchAlarms(appCtx)
            return
        }

        val isLessonTrigger = windowKind == MoskvenokQrScheduleStore.WINDOW_KIND_LESSON_FIRST ||
            windowKind == MoskvenokQrScheduleStore.WINDOW_KIND_LESSON_LAST ||
            windowKind == MoskvenokQrScheduleStore.WINDOW_KIND_LESSON_IN_SCHOOL

        val advSettings = VibeAdvancedSettingsStore.load(appCtx)
        val gateSettings: VibeAdvancedSettings
        if (isLessonTrigger) {
            // Immediately schedule the next lesson trigger (e.g. evening -> tomorrow's 1st lesson)
            MoskvenokQrScheduleStore.scheduleLessonPreFetchAlarms(
                context = appCtx,
                nowMs = System.currentTimeMillis() + 60_000L,
            )
            gateSettings = advSettings
        } else {
            // Legacy interval-based pre-fetch ("entry" / "exit")
            MoskvenokQrScheduleStore.schedulePreFetchAlarms(appCtx)
            val config = MoskvenokQrScheduleStore.load(appCtx)
            if (!config.autoOpenEnabled) return
            // Legacy intervals are independent of the lesson toggle, but still obey the school gate.
            gateSettings = advSettings.copy(moskvenokLessonPreFetchEnabled = true)
        }

        // Zero network / zero battery outside school: weekends, summer, vacations, off-hours.
        val decision = MoskvenokQrScheduleStore.evaluateSchoolGateNow(
            context = appCtx,
            settings = gateSettings,
            includeLegacyConfig = !isLessonTrigger,
        )
        if (!decision.allowed) {
            Log.d("MoskvenokPreFetch", "Skipped Moskvenok QR refresh: ${decision.reason}")
            MoskvenokQrSqueezeWorker.recordDiagnosticStatus(appCtx, "skipped:${decision.reason}")
            return
        }

        MoskvenokQrSqueezeWorker.enqueue(
            context = appCtx,
            legacyInterval = !isLessonTrigger,
            windowKind = windowKind,
        )
        if (windowKind == MoskvenokQrScheduleStore.WINDOW_KIND_LESSON_FIRST) {
            SchoolBunkerSyncWorker.enqueue(appCtx)
        }
    }
}

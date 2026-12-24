package ru.mesh.expressive.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.LessonScheduleItem
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class NextLessonCompactSnapshot(
    val subject: String,
    val roomText: String,
    val countdownText: String,
    val isOngoing: Boolean
)

/**
 * Compact 2×1 home-screen widget displaying the current or next lesson,
 * room number («каб. 305»), and live bell countdown («до конца 14 мин» / «через 8 мин»).
 */
class NextLessonCompactWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_COMPACT_WIDGET) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, NextLessonCompactWidgetProvider::class.java))
                if (ids.isNotEmpty()) {
                    onUpdate(context, mgr, ids)
                }
            }
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val snapshot = runCatching {
            val sessionManager = SessionManager(context.applicationContext)
            computeCompactSnapshot(
                todayLessons = sessionManager.cachedScheduleToday.orEmpty(),
                tomorrowLessons = sessionManager.cachedScheduleTomorrow.orEmpty(),
                weekSchedule = sessionManager.cachedWeekSchedule.orEmpty()
            )
        }.getOrElse {
            NextLessonCompactSnapshot(
                subject = "Ближайший урок",
                roomText = "Откройте приложение",
                countdownText = "—",
                isOngoing = false
            )
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "SCHEDULE")
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN_SCHEDULE,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshIntent = Intent(context, NextLessonCompactWidgetProvider::class.java).apply {
            action = ACTION_REFRESH_COMPACT_WIDGET
        }
        val refreshPendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_REFRESH,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        for (appWidgetId in appWidgetIds) {
            runCatching {
                val views = RemoteViews(context.packageName, R.layout.widget_next_lesson_compact).apply {
                    setOnClickPendingIntent(R.id.widget_compact_root, openPendingIntent)
                    setOnClickPendingIntent(R.id.widget_compact_refresh_btn, refreshPendingIntent)
                    setTextViewText(R.id.widget_compact_subject, snapshot.subject)
                    setTextViewText(R.id.widget_compact_room, snapshot.roomText)
                    setTextViewText(R.id.widget_compact_countdown, snapshot.countdownText)
                }
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }
    }

    companion object {
        const val ACTION_REFRESH_COMPACT_WIDGET = "ru.mesh.expressive.ACTION_REFRESH_NEXT_LESSON_COMPACT_WIDGET"
        private const val REQUEST_CODE_OPEN_SCHEDULE = 411
        private const val REQUEST_CODE_REFRESH = 412

        fun requestUpdate(context: Context?) {
            val ctx = context?.applicationContext ?: return
            runCatching {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, NextLessonCompactWidgetProvider::class.java))
                if (ids.isNotEmpty()) {
                    NextLessonCompactWidgetProvider().onUpdate(ctx, mgr, ids)
                }
            }
        }

        fun computeCompactSnapshot(
            todayLessons: List<LessonScheduleItem>,
            tomorrowLessons: List<LessonScheduleItem> = emptyList(),
            weekSchedule: Map<String, List<LessonScheduleItem>> = emptyMap(),
            nowDate: LocalDate = LocalDate.now(),
            nowTime: LocalTime = LocalTime.now()
        ): NextLessonCompactSnapshot {
            val todayStr = nowDate.toString()
            val freshTodayFallback = todayLessons.filter { lesson ->
                val d = ru.mesh.expressive.util.MarksChangeLogStore.normalizeIsoDate(lesson.date)
                lesson.date.isBlank() || d == todayStr
            }
            val effectiveToday = (weekSchedule[todayStr]?.takeIf { it.isNotEmpty() } ?: freshTodayFallback)
                .filter { !it.isCanceled && it.startTime.isNotBlank() && it.endTime.isNotBlank() }
                .sortedBy { parseLocalTime(it.startTime)?.toSecondOfDay() ?: Int.MAX_VALUE }

            val nowSec = nowTime.toSecondOfDay()

            // 1. Check ongoing lesson right now
            val ongoing = effectiveToday.firstOrNull { lesson ->
                val start = parseLocalTime(lesson.startTime) ?: return@firstOrNull false
                val end = parseLocalTime(lesson.endTime) ?: return@firstOrNull false
                nowSec in start.toSecondOfDay() until end.toSecondOfDay()
            }
            if (ongoing != null) {
                val endSec = parseLocalTime(ongoing.endTime)?.toSecondOfDay() ?: nowSec
                val remMin = ((endSec - nowSec + 59) / 60).coerceAtLeast(1)
                return NextLessonCompactSnapshot(
                    subject = ongoing.subject.ifBlank { "Урок" },
                    roomText = formatRoomAndTeacher(ongoing.room, ongoing.teacherName, fallback = "Сейчас идёт"),
                    countdownText = "до конца ${formatMinutesShort(remMin)}",
                    isOngoing = true
                )
            }

            // 2. Check next upcoming lesson today
            val upcomingToday = effectiveToday.firstOrNull { lesson ->
                val start = parseLocalTime(lesson.startTime) ?: return@firstOrNull false
                start.toSecondOfDay() > nowSec
            }
            if (upcomingToday != null) {
                val startSec = parseLocalTime(upcomingToday.startTime)?.toSecondOfDay() ?: nowSec
                val waitMin = ((startSec - nowSec + 59) / 60).coerceAtLeast(1)
                return NextLessonCompactSnapshot(
                    subject = upcomingToday.subject.ifBlank { "Урок" },
                    roomText = formatRoomAndTeacher(
                        upcomingToday.room,
                        upcomingToday.teacherName,
                        fallback = "В ${formatStartHm(upcomingToday.startTime)}"
                    ),
                    countdownText = "через ${formatMinutesShort(waitMin)}",
                    isOngoing = false
                )
            }

            // 3. Fallback to tomorrow's first non-canceled lesson
            val tomorrowStr = nowDate.plusDays(1).toString()
            val freshTomorrowFallback = tomorrowLessons.filter { lesson ->
                val d = ru.mesh.expressive.util.MarksChangeLogStore.normalizeIsoDate(lesson.date)
                lesson.date.isBlank() || d == tomorrowStr
            }
            val effectiveTomorrow = (weekSchedule[tomorrowStr]?.takeIf { it.isNotEmpty() } ?: freshTomorrowFallback)
                .filter { !it.isCanceled }
                .sortedBy { parseLocalTime(it.startTime)?.toSecondOfDay() ?: Int.MAX_VALUE }
            val tomorrowFirst = effectiveTomorrow.firstOrNull()
            if (tomorrowFirst != null) {
                val startHm = formatStartHm(tomorrowFirst.startTime)
                return NextLessonCompactSnapshot(
                    subject = tomorrowFirst.subject.ifBlank { "Урок" },
                    roomText = formatRoomAndTeacher(tomorrowFirst.room, tomorrowFirst.teacherName, fallback = "Завтра"),
                    countdownText = if (startHm.isNotBlank()) "завтра $startHm" else "завтра",
                    isOngoing = false
                )
            }

            // 4. Fallback to next scheduled day in weekSchedule
            for (offset in 2L..7L) {
                val futureDate = nowDate.plusDays(offset)
                val futureLesson = weekSchedule[futureDate.toString()].orEmpty()
                    .filter { !it.isCanceled }
                    .minByOrNull { parseLocalTime(it.startTime)?.toSecondOfDay() ?: Int.MAX_VALUE }
                if (futureLesson != null) {
                    val dayShort = futureDate.format(DateTimeFormatter.ofPattern("EE", Locale.forLanguageTag("ru")))
                    val startHm = formatStartHm(futureLesson.startTime)
                    return NextLessonCompactSnapshot(
                        subject = futureLesson.subject.ifBlank { "Урок" },
                        roomText = formatRoomAndTeacher(futureLesson.room, futureLesson.teacherName, fallback = dayShort),
                        countdownText = if (startHm.isNotBlank()) "$dayShort $startHm" else dayShort,
                        isOngoing = false
                    )
                }
            }

            return NextLessonCompactSnapshot(
                subject = if (effectiveToday.isEmpty() && effectiveTomorrow.isEmpty() && weekSchedule.isEmpty()) {
                    "Нет расписания"
                } else {
                    "Уроки окончены"
                },
                roomText = "Можно отдыхать",
                countdownText = "свободно",
                isOngoing = false
            )
        }

        private fun parseLocalTime(raw: String): LocalTime? {
            val match = Regex("""^(\d{1,2}):(\d{2})""").find(raw.trim()) ?: return null
            val h = match.groupValues[1].toIntOrNull() ?: return null
            val m = match.groupValues[2].toIntOrNull() ?: return null
            if (h !in 0..23 || m !in 0..59) return null
            return LocalTime.of(h, m)
        }

        private fun formatStartHm(raw: String): String {
            val parsed = parseLocalTime(raw)
            return if (parsed != null) {
                String.format(Locale.US, "%02d:%02d", parsed.hour, parsed.minute)
            } else {
                raw.trim().take(5)
            }
        }

        private fun formatRoomAndTeacher(room: String, teacherName: String?, fallback: String): String {
            val cleanRoom = ru.mesh.expressive.util.ScheduleChangeDetector.normalizeRoomLabel(room)
            val teacherShort = ru.mesh.expressive.util.ProfileNameFormatter.formatTeacherNamePatronymic(teacherName)
            val parts = buildList {
                if (cleanRoom.isNotBlank()) add("каб. $cleanRoom")
                if (teacherShort.isNotBlank()) add(teacherShort)
            }
            return if (parts.isNotEmpty()) parts.joinToString(" · ") else fallback
        }

        private fun formatMinutesShort(totalMinutes: Int): String {
            val safe = totalMinutes.coerceAtLeast(1)
            val hours = safe / 60
            val mins = safe % 60
            return when {
                hours > 0 && mins > 0 -> "$hours ч $mins мин"
                hours > 0 -> "$hours ч"
                else -> "$mins мин"
            }
        }
    }
}

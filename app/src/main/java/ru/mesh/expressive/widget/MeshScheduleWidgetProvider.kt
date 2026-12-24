package ru.mesh.expressive.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class WidgetLessonRow(
    val numberText: String,
    val subject: String,
    val meta: String,
    val timeRange: String
)

data class MeshWidgetSnapshot(
    val dayLabel: String,
    val statsBadge: String,
    val footerHw: String,
    val rows: List<WidgetLessonRow>,
    val emptyMessage: String
)

/**
 * Android 16 Material You home-screen widget displaying today's/next day's lessons,
 * pending homework count, and current GPA.
 */
class MeshScheduleWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGET) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, MeshScheduleWidgetProvider::class.java))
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
            computeWidgetSnapshot(
                todayLessons = sessionManager.cachedScheduleToday.orEmpty(),
                tomorrowLessons = sessionManager.cachedScheduleTomorrow.orEmpty(),
                weekSchedule = sessionManager.cachedWeekSchedule.orEmpty(),
                summaries = sessionManager.cachedSubjectSummaries.orEmpty(),
                homeworks = sessionManager.cachedHomeworkList.orEmpty(),
                showWeightedGpa = sessionManager.showWeightedGpa,
                studyPeriodMode = sessionManager.studyPeriodMode
            )
        }.getOrElse {
            MeshWidgetSnapshot(
                dayLabel = "Сегодня",
                statsBadge = "МЭШ",
                footerHw = "Откройте приложение",
                rows = emptyList(),
                emptyMessage = "Не удалось прочитать кэш расписания"
            )
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "SCHEDULE")
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            401,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openHwIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "HOMEWORK")
        }
        val openHwPendingIntent = PendingIntent.getActivity(
            context,
            403,
            openHwIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshIntent = Intent(context, MeshScheduleWidgetProvider::class.java).apply {
            action = ACTION_REFRESH_WIDGET
        }
        val refreshPendingIntent = PendingIntent.getBroadcast(
            context,
            402,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        for (appWidgetId in appWidgetIds) {
            runCatching {
                val views = RemoteViews(context.packageName, R.layout.widget_mesh_schedule)
                views.setOnClickPendingIntent(R.id.widget_root, openPendingIntent)
                views.setOnClickPendingIntent(R.id.widget_footer_hw, openHwPendingIntent)
                views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPendingIntent)
                views.setTextViewText(R.id.widget_day_badge, snapshot.dayLabel)
                views.setTextViewText(R.id.widget_stats_badge, snapshot.statsBadge)
                views.setTextViewText(R.id.widget_footer_hw, snapshot.footerHw)

                if (snapshot.rows.isEmpty()) {
                    views.setViewVisibility(R.id.widget_empty_text, View.VISIBLE)
                    views.setTextViewText(R.id.widget_empty_text, snapshot.emptyMessage)
                } else {
                    views.setViewVisibility(R.id.widget_empty_text, View.GONE)
                }

                ROW_IDS.forEachIndexed { idx, rowIds ->
                    val item = snapshot.rows.getOrNull(idx)
                    if (item != null) {
                        views.setViewVisibility(rowIds.containerId, View.VISIBLE)
                        views.setTextViewText(rowIds.numId, item.numberText)
                        views.setTextViewText(rowIds.subjectId, item.subject)
                        views.setTextViewText(rowIds.metaId, item.meta)
                        views.setTextViewText(rowIds.timeId, item.timeRange)
                    } else {
                        views.setViewVisibility(rowIds.containerId, View.GONE)
                    }
                }

                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }
    }

    private data class WidgetRowIds(
        val containerId: Int,
        val numId: Int,
        val subjectId: Int,
        val metaId: Int,
        val timeId: Int
    )

    companion object {
        const val ACTION_REFRESH_WIDGET = "ru.mesh.expressive.ACTION_REFRESH_SCHEDULE_WIDGET"

        private val ROW_IDS = listOf(
            WidgetRowIds(R.id.widget_row_1, R.id.widget_row_1_num, R.id.widget_row_1_subject, R.id.widget_row_1_meta, R.id.widget_row_1_time),
            WidgetRowIds(R.id.widget_row_2, R.id.widget_row_2_num, R.id.widget_row_2_subject, R.id.widget_row_2_meta, R.id.widget_row_2_time),
            WidgetRowIds(R.id.widget_row_3, R.id.widget_row_3_num, R.id.widget_row_3_subject, R.id.widget_row_3_meta, R.id.widget_row_3_time),
            WidgetRowIds(R.id.widget_row_4, R.id.widget_row_4_num, R.id.widget_row_4_subject, R.id.widget_row_4_meta, R.id.widget_row_4_time)
        )

        /**
         * Triggers an update for all placed instances of [MeshScheduleWidgetProvider].
         * Safe to call from repositories and background workers.
         */
        fun requestUpdate(context: Context?) {
            val ctx = context?.applicationContext ?: return
            runCatching {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, MeshScheduleWidgetProvider::class.java))
                if (ids.isNotEmpty()) {
                    MeshScheduleWidgetProvider().onUpdate(ctx, mgr, ids)
                }
            }
        }

        internal fun computeWidgetSnapshot(
            todayLessons: List<LessonScheduleItem>,
            tomorrowLessons: List<LessonScheduleItem>,
            weekSchedule: Map<String, List<LessonScheduleItem>>,
            summaries: List<SubjectSummary>,
            homeworks: List<HomeworkItem>,
            showWeightedGpa: Boolean,
            nowDate: LocalDate = LocalDate.now(),
            nowTime: LocalTime = LocalTime.now(),
            studyPeriodMode: String = "AUTO"
        ): MeshWidgetSnapshot {
            val todayStr = nowDate.toString()
            val tomorrowDate = nowDate.plusDays(1)
            val tomorrowStr = tomorrowDate.toString()

            val freshTodayFallback = todayLessons.filter { lesson ->
                val d = ru.mesh.expressive.util.MarksChangeLogStore.normalizeIsoDate(lesson.date)
                lesson.date.isBlank() || d == todayStr
            }
            val freshTomorrowFallback = tomorrowLessons.filter { lesson ->
                val d = ru.mesh.expressive.util.MarksChangeLogStore.normalizeIsoDate(lesson.date)
                lesson.date.isBlank() || d == tomorrowStr
            }
            val effectiveToday = (weekSchedule[todayStr]?.takeIf { it.isNotEmpty() } ?: freshTodayFallback)
                .sortedBy { it.lessonNumber }
            val effectiveTomorrow = (weekSchedule[tomorrowStr]?.takeIf { it.isNotEmpty() } ?: freshTomorrowFallback)
                .sortedBy { it.lessonNumber }

            val currentHm = String.format(Locale.US, "%02d:%02d", nowTime.hour, nowTime.minute)
            val remainingToday = effectiveToday.filter { lesson ->
                val endHm = normalizeHm(lesson.endTime)
                endHm.isBlank() || endHm > currentHm
            }

            var targetLabel = "Сегодня"
            var selectedLessons: List<LessonScheduleItem> = emptyList()

            if (effectiveToday.isNotEmpty() && (remainingToday.isNotEmpty() || effectiveTomorrow.isEmpty())) {
                selectedLessons = if (remainingToday.isNotEmpty()) remainingToday else effectiveToday
                targetLabel = "Сегодня"
            } else if (effectiveTomorrow.isNotEmpty()) {
                selectedLessons = effectiveTomorrow
                targetLabel = "Завтра"
            } else {
                for (offset in 2L..7L) {
                    val futureDate = nowDate.plusDays(offset)
                    val lessons = weekSchedule[futureDate.toString()].orEmpty().sortedBy { it.lessonNumber }
                    if (lessons.isNotEmpty()) {
                        selectedLessons = lessons
                        targetLabel = futureDate.format(DateTimeFormatter.ofPattern("EE, d MMM", Locale.forLanguageTag("ru")))
                        break
                    }
                }
            }

            val rows = selectedLessons.take(4).map { lesson ->
                val timeRange = when {
                    lesson.startTime.isNotBlank() && lesson.endTime.isNotBlank() -> "${lesson.startTime}–${lesson.endTime}"
                    lesson.startTime.isNotBlank() -> lesson.startTime
                    else -> ""
                }
                val metaParts = mutableListOf<String>()
                if (lesson.isCanceled) metaParts.add("Отменён")
                if (lesson.isReplaced) metaParts.add("Замена")
                val cleanRoom = ru.mesh.expressive.util.ScheduleChangeDetector.normalizeRoomLabel(lesson.room)
                if (cleanRoom.isNotBlank()) metaParts.add("каб. $cleanRoom")
                if (!lesson.homework.isNullOrBlank()) metaParts.add("ДЗ")
                val teacherShort = ru.mesh.expressive.util.ProfileNameFormatter.formatTeacherNamePatronymic(lesson.teacherName)
                if (teacherShort.isNotBlank()) metaParts.add(teacherShort)
                val meta = if (metaParts.isNotEmpty()) metaParts.joinToString(" • ") else "Урок"

                WidgetLessonRow(
                    numberText = if (lesson.lessonNumber > 0) "${lesson.lessonNumber}" else "•",
                    subject = lesson.subject.ifBlank { "Урок" },
                    meta = meta,
                    timeRange = timeRange
                )
            }

            val pendingHw = homeworks.filter { !it.isDone }
            val nextHwCount = pendingHw.count {
                val target = it.targetDate.ifBlank { it.dueDate }.substringBefore("T")
                target == tomorrowStr || target == todayStr
            }
            val firstNextHw = pendingHw.firstOrNull {
                val target = it.targetDate.ifBlank { it.dueDate }.substringBefore("T")
                target == tomorrowStr || target == todayStr
            } ?: pendingHw.firstOrNull()
            val footerHw = when {
                pendingHw.isEmpty() -> "ДЗ: всё выполнено ✓"
                firstNextHw != null && nextHwCount > 0 ->
                    "ДЗ ($nextHwCount на ближ.): ${firstNextHw.subject} — ${firstNextHw.description.trim().take(26)}"
                firstNextHw != null ->
                    "ДЗ (${pendingHw.size}): ${firstNextHw.subject} — ${firstNextHw.description.trim().take(26)}"
                else -> "Невыполнено ДЗ: ${pendingHw.size}"
            }

            val activeGpas = summaries
                .map { it.getCurrentPeriodAverage(showWeightedGpa, todayStr, periodMode = studyPeriodMode) }
                .filter { it > 0.0 }
            val overallGpa = if (activeGpas.isNotEmpty()) activeGpas.average() else 0.0
            val statsBadge = if (overallGpa > 0.0) {
                String.format(Locale.US, "%.2f • ДЗ %d", overallGpa, pendingHw.size)
            } else {
                "ДЗ ${pendingHw.size}"
            }

            return MeshWidgetSnapshot(
                dayLabel = targetLabel,
                statsBadge = statsBadge,
                footerHw = footerHw,
                rows = rows,
                emptyMessage = if (effectiveToday.isEmpty() && effectiveTomorrow.isEmpty() && weekSchedule.isEmpty()) {
                    "Откройте приложение для загрузки расписания"
                } else {
                    "На ближайшие дни уроков нет"
                }
            )
        }

        private fun normalizeHm(raw: String): String {
            val trimmed = raw.trim()
            val match = Regex("""^(\d{1,2}):(\d{2})""").find(trimmed) ?: return ""
            val h = match.groupValues[1].toIntOrNull() ?: return ""
            val m = match.groupValues[2].toIntOrNull() ?: return ""
            if (h !in 0..23 || m !in 0..59) return ""
            return String.format(Locale.US, "%02d:%02d", h, m)
        }
    }
}

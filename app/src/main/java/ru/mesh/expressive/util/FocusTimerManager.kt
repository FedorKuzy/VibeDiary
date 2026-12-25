package ru.mesh.expressive.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.model.HomeworkItem
import java.util.Locale

data class FocusTimerState(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val subject: String = "",
    val description: String = "",
    val totalSeconds: Int = 25 * 60,
    val remainingSeconds: Int = 25 * 60
) {
    val progressFraction: Float
        get() = if (totalSeconds <= 0) 0f else ((totalSeconds - remainingSeconds).toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f)
}

data class EveningTaskItem(
    val homework: HomeworkItem,
    val priorityLabel: String,
    val suggestedMinutes: Int,
    val priorityScore: Int
)

object FocusTimerManager {

    private const val CHANNEL_PROGRESS = "focus_timer_live_v3"
    private const val CHANNEL_DONE = "focus_timer_done"
    const val NOTIFICATION_ID_LIVE = 7710
    private const val NOTIFICATION_ID_DONE = 7711

    const val ACTION_TOGGLE_PAUSE = "ru.mesh.expressive.focus.ACTION_TOGGLE_PAUSE"
    const val ACTION_ADD_5_MIN = "ru.mesh.expressive.focus.ACTION_ADD_5_MIN"
    const val ACTION_STOP = "ru.mesh.expressive.focus.ACTION_STOP"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var tickJob: Job? = null

    private val _state = MutableStateFlow(FocusTimerState())
    val state: StateFlow<FocusTimerState> = _state.asStateFlow()

    private val _lastPromotionDiagnostics = MutableStateFlow("")
    val lastPromotionDiagnostics: StateFlow<String> = _lastPromotionDiagnostics.asStateFlow()

    fun buildEveningStudyQueue(
        homeworks: List<HomeworkItem>,
        nextSchoolDateIso: String
    ): List<EveningTaskItem> {
        val pending = homeworks.filter { !it.isDone }
        return pending.map { hw ->
            val targetDate = hw.targetDate.ifBlank { hw.dueDate }.substringBefore("T").trim()
            val isForNextDay = nextSchoolDateIso.isNotBlank() && targetDate == nextSchoolDateIso
            val hasCdz = hw.hasDigitalTest || hw.testMaterials.isNotEmpty()
            val hasFiles = hw.attachments.isNotEmpty() || hw.teacherFiles.isNotEmpty()
            val textLen = hw.description.trim().length

            val score = (if (isForNextDay) 100 else 0) +
                (if (hasCdz) 40 else 0) +
                (if (hasFiles) 15 else 0) +
                (textLen.coerceAtMost(200) / 20)

            val suggestedMins = when {
                hasCdz -> 20
                textLen > 140 || hasFiles -> 25
                else -> 15
            }

            val label = buildList {
                if (isForNextDay) add("На завтра")
                if (hasCdz) add("ЦДЗ")
                else if (textLen > 120) add("Объёмное")
            }.joinToString(" • ").ifBlank { "Активное ДЗ" }

            EveningTaskItem(
                homework = hw,
                priorityLabel = label,
                suggestedMinutes = suggestedMins,
                priorityScore = score
            )
        }.sortedWith(
            compareByDescending<EveningTaskItem> { it.priorityScore }
                .thenBy { it.homework.subject }
        )
    }

    fun formatClock(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    fun start(
        context: Context,
        subject: String,
        description: String,
        minutes: Int
    ) {
        val appCtx = context.applicationContext
        val total = (minutes.coerceIn(1, 180)) * 60
        _state.value = FocusTimerState(
            isActive = true,
            isPaused = false,
            subject = subject.ifBlank { "Учебный фокус" },
            description = description.trim(),
            totalSeconds = total,
            remainingSeconds = total
        )
        postOrUpdateLiveNotification(appCtx, _state.value)
        ru.mesh.expressive.service.LessonLiveService.sync(appCtx)
        restartTicker(appCtx)
    }

    fun togglePause(context: Context) {
        val cur = _state.value
        if (!cur.isActive) return
        val appCtx = context.applicationContext
        val next = cur.copy(isPaused = !cur.isPaused)
        _state.value = next
        postOrUpdateLiveNotification(appCtx, next)
        ru.mesh.expressive.service.LessonLiveService.sync(appCtx)
        if (next.isPaused) {
            tickJob?.cancel()
        } else {
            restartTicker(appCtx)
        }
    }

    fun addMinutes(context: Context, extraMinutes: Int = 5) {
        val cur = _state.value
        if (!cur.isActive) return
        val appCtx = context.applicationContext
        val addSec = extraMinutes * 60
        val next = cur.copy(
            totalSeconds = (cur.totalSeconds + addSec).coerceAtMost(180 * 60),
            remainingSeconds = (cur.remainingSeconds + addSec).coerceAtMost(180 * 60)
        )
        _state.value = next
        postOrUpdateLiveNotification(appCtx, next)
    }

    fun stop(context: Context) {
        tickJob?.cancel()
        tickJob = null
        _state.value = FocusTimerState()
        runCatching {
            val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID_LIVE)
        }
        ru.mesh.expressive.service.LessonLiveService.sync(context.applicationContext)
    }

    private fun restartTicker(appCtx: Context) {
        tickJob?.cancel()
        tickJob = scope.launch {
            var ticks = 0
            while (true) {
                delay(1000L)
                val cur = _state.value
                if (!cur.isActive || cur.isPaused) break
                val nextRem = (cur.remainingSeconds - 1).coerceAtLeast(0)
                if (nextRem <= 0) {
                    val finishedSubject = cur.subject
                    _state.value = FocusTimerState()
                    cancelLiveAndNotifyDone(appCtx, finishedSubject)
                    break
                } else {
                    val updated = cur.copy(remainingSeconds = nextRem)
                    _state.value = updated
                    ticks++
                    if (ticks % 10 == 0 || nextRem <= 5) {
                        postOrUpdateLiveNotification(appCtx, updated)
                    }
                }
            }
        }
    }

    private fun ensureChannels(nm: NotificationManager) {
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PROGRESS,
                "Live-статус в статус-баре",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Активный урок, перемена и таймер фокуса в статус-баре и Now Bar"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DONE,
                "Завершение фокус-сессии",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Сигнал об окончании сессии подготовки ДЗ"
                enableVibration(true)
            }
        )
    }

    fun canPostPromotedLiveUpdates(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return false
        if (!MarksNotificationManager.hasNotificationPermission(context)) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return runCatching { nm.canPostPromotedNotifications() }.getOrDefault(false)
    }

    fun openNotificationOrPromotionSettings(context: Context) {
        val pkg = context.packageName
        val appIntent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val promoIntent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                val usePromo = MarksNotificationManager.hasNotificationPermission(context) &&
                    nm != null &&
                    !runCatching { nm.canPostPromotedNotifications() }.getOrDefault(true)
                context.startActivity(if (usePromo) promoIntent else appIntent)
            }.onFailure {
                runCatching { context.startActivity(appIntent) }
            }
        } else {
            runCatching { context.startActivity(appIntent) }
        }
    }

    fun refreshNotificationIfActive(context: Context) {
        val cur = _state.value
        if (cur.isActive) {
            postOrUpdateLiveNotification(context.applicationContext, cur)
        }
    }

    private fun postOrUpdateLiveNotification(context: Context, state: FocusTimerState) {
        if (!MarksNotificationManager.hasNotificationPermission(context)) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannels(nm)
        val notif = buildFocusLiveNotification(context, state)
        runCatching { nm.notify(NOTIFICATION_ID_LIVE, notif) }
    }

    fun buildFallbackIdleForegroundNotification(context: Context): Notification {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null) ensureChannels(nm)
        return Notification.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle("VibeДневник")
            .setContentText("Синхронизация расписания")
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .build()
    }

    fun buildFocusLiveNotification(context: Context, state: FocusTimerState): Notification {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null) ensureChannels(nm)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "HOMEWORK")
        }
        val openPi = PendingIntent.getActivity(
            context,
            7701,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pausePi = PendingIntent.getBroadcast(
            context,
            7702,
            Intent(context, FocusTimerActionReceiver::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val addPi = PendingIntent.getBroadcast(
            context,
            7703,
            Intent(context, FocusTimerActionReceiver::class.java).setAction(ACTION_ADD_5_MIN),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getBroadcast(
            context,
            7704,
            Intent(context, FocusTimerActionReceiver::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val actions = listOf(
            Notification.Action.Builder(
                null,
                if (state.isPaused) "Продолжить" else "Пауза",
                pausePi
            ).build(),
            Notification.Action.Builder(null, "+5 мин", addPi).build(),
            Notification.Action.Builder(null, "Стоп", stopPi).build()
        )
        val clockText = formatClock(state.remainingSeconds)
        val statusText = if (state.isPaused) "На паузе • $clockText" else state.description.ifBlank { "Фокус на учебном задании" }
        val total = state.totalSeconds.coerceAtLeast(1)
        val elapsed = (total - state.remainingSeconds).coerceIn(0, total)
        val endMs = if (!state.isPaused) System.currentTimeMillis() + state.remainingSeconds * 1000L else null

        return buildBestPromotedNotification(
            context = context,
            nm = nm,
            title = "Фокус: ${state.subject}",
            text = statusText,
            shortCriticalText = clockText,
            total = total,
            progress = elapsed,
            targetEndEpochMs = endMs,
            contentIntent = openPi,
            actions = actions
        )
    }

    fun buildLessonLiveNotification(
        context: Context,
        live: ru.mesh.expressive.service.LiveLessonStatus
    ): Notification {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null) ensureChannels(nm)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "SCHEDULE")
        }
        val openPi = PendingIntent.getActivity(
            context,
            7706,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val elapsed = (live.totalSeconds - live.remainingSeconds).coerceIn(0, live.totalSeconds)
        val openAction = Notification.Action.Builder(null, "Расписание", openPi).build()
        val qrIntent = Intent(context, MainActivity::class.java).apply {
            action = MoskvenokQrScheduleStore.ACTION_OPEN_MOSKVENOK_QR
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val qrPi = PendingIntent.getActivity(
            context,
            7707,
            qrIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val qrAction = Notification.Action.Builder(null, "QR Москвёнок", qrPi).build()
        val marksIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "MARKS")
        }
        val marksPi = PendingIntent.getActivity(
            context,
            7708,
            marksIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val marksAction = Notification.Action.Builder(null, "Оценки", marksPi).build()
        val daySegments = buildTodaySchoolDaySegments(context)
        return buildBestPromotedNotification(
            context = context,
            nm = nm,
            title = live.title,
            text = live.subtitle,
            shortCriticalText = live.shortChip,
            total = live.totalSeconds.coerceAtLeast(1),
            progress = elapsed,
            targetEndEpochMs = live.endEpochMs,
            contentIntent = openPi,
            actions = listOf(openAction, qrAction, marksAction),
            daySegments = daySegments
        )
    }

    data class SchoolDayProgressSegment(
        val lengthMinutes: Int,
        val colorArgb: Int
    )

    data class SchoolDayProgressPlan(
        val segments: List<SchoolDayProgressSegment>,
        val milestonePositions: List<Int>,
        val currentProgressMinutes: Int
    )

    private fun buildTodaySchoolDaySegments(context: Context): SchoolDayProgressPlan? = runCatching {
        val lessons = ru.mesh.expressive.data.local.SessionManager(context.applicationContext)
            .cachedScheduleToday
            .orEmpty()
            .filter { !it.isCanceled && it.startTime.isNotBlank() && it.endTime.isNotBlank() }
            .sortedBy { it.startTime }
        if (lessons.size < 2) return@runCatching null

        fun parseMin(s: String): Int? {
            val parts = s.trim().split(":")
            val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
            val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
            return h * 60 + m
        }

        val firstStart = parseMin(lessons.first().startTime) ?: return@runCatching null
        val now = java.time.LocalTime.now()
        val nowMin = now.hour * 60 + now.minute
        val segments = mutableListOf<SchoolDayProgressSegment>()
        val milestones = mutableListOf<Int>()
        var cursor = firstStart

        lessons.forEach { lesson ->
            val st = parseMin(lesson.startTime) ?: return@forEach
            val en = parseMin(lesson.endTime) ?: return@forEach
            if (en <= st) return@forEach
            if (st > cursor) {
                val breakLen = (st - cursor).coerceAtLeast(1)
                segments.add(SchoolDayProgressSegment(breakLen, 0xFF78909C.toInt()))
                cursor = st
            }
            val dur = (en - st).coerceAtLeast(1)
            val color = when {
                nowMin >= en -> 0xFF2E7D32.toInt()
                nowMin in st until en -> 0xFF4C6FFF.toInt()
                else -> 0xFF546E7A.toInt()
            }
            val segStartOffset = cursor - firstStart
            if (!lesson.homework.isNullOrBlank() || lesson.isReplaced) {
                milestones.add((segStartOffset + dur / 2).coerceAtLeast(1))
            }
            segments.add(SchoolDayProgressSegment(dur, color))
            cursor = en
        }
        val totalMin = segments.sumOf { it.lengthMinutes }.coerceAtLeast(1)
        val curProgress = (nowMin - firstStart).coerceIn(0, totalMin)
        if (segments.isEmpty()) null else SchoolDayProgressPlan(segments, milestones, curProgress)
    }.getOrNull()

    private fun buildBestPromotedNotification(
        context: Context,
        nm: NotificationManager?,
        title: String,
        text: String,
        shortCriticalText: String,
        total: Int,
        progress: Int,
        targetEndEpochMs: Long?,
        contentIntent: PendingIntent,
        actions: List<Notification.Action>,
        daySegments: SchoolDayProgressPlan? = null
    ): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            return buildPromotedNotificationApi36(
                context = context,
                nm = nm,
                title = title,
                text = text,
                shortCriticalText = shortCriticalText,
                total = total,
                progress = progress,
                targetEndEpochMs = targetEndEpochMs,
                contentIntent = contentIntent,
                actions = actions,
                daySegments = daySegments
            )
        }

        val builder = Notification.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(text)
            .setColor(0xFF4C6FFF.toInt())
            .setColorized(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setProgress(total.coerceAtLeast(1), progress.coerceIn(0, total.coerceAtLeast(1)), false)
        actions.forEach { builder.addAction(it) }
        if (targetEndEpochMs != null) {
            builder.setWhen(targetEndEpochMs)
            builder.setShowWhen(true)
            builder.setUsesChronometer(true)
            builder.setChronometerCountDown(true)
        }
        return builder.build()
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun buildPromotedNotificationApi36(
        context: Context,
        nm: NotificationManager?,
        title: String,
        text: String,
        shortCriticalText: String,
        total: Int,
        progress: Int,
        targetEndEpochMs: Long?,
        contentIntent: PendingIntent,
        actions: List<Notification.Action>,
        daySegments: SchoolDayProgressPlan? = null
    ): Notification {
        fun construct(useProgressStyle: Boolean, useChronometer: Boolean): Notification {
            val reqExtras = android.os.Bundle().apply {
                putBoolean("android.requestPromotedOngoing", true)
            }
            val builder = Notification.Builder(context, CHANNEL_PROGRESS)
                .setSmallIcon(R.drawable.ic_notification_small)
                .setContentTitle(title)
                .setContentText(text)
                .setShortCriticalText(shortCriticalText.take(7))
                .setColor(0xFF4C6FFF.toInt())
                .setColorized(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(if (useProgressStyle) Notification.CATEGORY_PROGRESS else Notification.CATEGORY_STOPWATCH)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addExtras(reqExtras)
                .setContentIntent(contentIntent)
            runCatching {
                builder.javaClass.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                    .invoke(builder, true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            actions.forEach { builder.addAction(it) }

            if (useProgressStyle) {
                val style = Notification.ProgressStyle()
                if (daySegments != null && daySegments.segments.isNotEmpty()) {
                    daySegments.segments.forEach { seg ->
                        style.addProgressSegment(
                            Notification.ProgressStyle.Segment(seg.lengthMinutes)
                                .setColor(seg.colorArgb)
                        )
                    }
                    daySegments.milestonePositions.take(8).forEach { pos ->
                        style.addProgressPoint(
                            Notification.ProgressStyle.Point(pos)
                                .setColor(0xFFFF9800.toInt())
                        )
                    }
                    style.setProgress(daySegments.currentProgressMinutes)
                    style.setStyledByProgress(false)
                } else {
                    style.addProgressSegment(Notification.ProgressStyle.Segment(total))
                    style.setProgress(progress)
                    style.setStyledByProgress(true)
                }
                builder.setStyle(style)
            } else {
                builder.setStyle(Notification.BigTextStyle().bigText(text))
            }

            if (useChronometer && targetEndEpochMs != null) {
                builder.setWhen(targetEndEpochMs)
                builder.setShowWhen(true)
                builder.setUsesChronometer(true)
                builder.setChronometerCountDown(true)
            }
            return builder.build()
        }

        val candidates = listOf(
            "progress+chrono" to construct(useProgressStyle = true, useChronometer = true),
            "bigtext+chrono" to construct(useProgressStyle = false, useChronometer = true),
            "progress_only" to construct(useProgressStyle = true, useChronometer = false)
        )
        val chosen = candidates.firstOrNull { it.second.hasPromotableCharacteristics() } ?: candidates[1]
        val notif = chosen.second
        val canPostPromoted = nm?.let { runCatching { it.canPostPromotedNotifications() }.getOrNull() }
        val diag = "strategy=${chosen.first} promotable=${notif.hasPromotableCharacteristics()} flagPromoted=${(notif.flags and Notification.FLAG_PROMOTED_ONGOING) != 0} canPostPromoted=$canPostPromoted"
        _lastPromotionDiagnostics.value = diag
        android.util.Log.d("FocusTimerLive", diag)
        return notif
    }

    private fun cancelLiveAndNotifyDone(context: Context, subject: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(NOTIFICATION_ID_LIVE)
        ru.mesh.expressive.service.LessonLiveService.sync(context.applicationContext)
        if (!MarksNotificationManager.hasNotificationPermission(context)) return
        ensureChannels(nm)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "HOMEWORK")
        }
        val openPi = PendingIntent.getActivity(
            context,
            7705,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val doneNotif = Notification.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle("Фокус завершён!")
            .setContentText("$subject — время сессии вышло, можно отметить ДЗ или отдохнуть.")
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .build()

        runCatching { nm.notify(NOTIFICATION_ID_DONE, doneNotif) }
    }
}

class FocusTimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            FocusTimerManager.ACTION_TOGGLE_PAUSE -> FocusTimerManager.togglePause(context)
            FocusTimerManager.ACTION_ADD_5_MIN -> FocusTimerManager.addMinutes(context, 5)
            FocusTimerManager.ACTION_STOP -> FocusTimerManager.stop(context)
        }
    }
}

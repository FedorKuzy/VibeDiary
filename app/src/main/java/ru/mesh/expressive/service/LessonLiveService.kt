package ru.mesh.expressive.service

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.util.FocusTimerManager
import ru.mesh.expressive.util.ScheduleChangeDetector
import java.time.LocalDate
import java.time.LocalTime

data class LiveLessonStatus(
    val title: String,
    val subtitle: String,
    val shortChip: String,
    val totalSeconds: Int,
    val remainingSeconds: Int,
    val endEpochMs: Long,
    val nextRoom: String = "",
    val nextHasReplacement: Boolean = false
)

/**
 * Foreground service keeping Android 16 / Samsung One UI Live Updates ("Now Bar" / Status Bar Pill)
 * smoothly synchronized for Focus Timer or ongoing School Lesson / Break countdowns.
 */
class LessonLiveService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lessonLoopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP_ALL) {
            stopAndClear()
            return START_NOT_STICKY
        }

        val sessionManager = SessionManager(this)
        val focus = FocusTimerManager.state.value
        val activeLesson = if (!focus.isActive && sessionManager.liveLessonStatusEnabled) {
            computeActiveLessonStatus(sessionManager)
        } else null

        val fgNotif: Notification = when {
            focus.isActive -> FocusTimerManager.buildFocusLiveNotification(this, focus)
            activeLesson != null -> FocusTimerManager.buildLessonLiveNotification(this, activeLesson)
            else -> {
                val fallback = FocusTimerManager.buildFallbackIdleForegroundNotification(this)
                startForegroundCompat(fallback)
                stopAndClear()
                return START_NOT_STICKY
            }
        }

        startForegroundCompat(fgNotif)

        if (!focus.isActive && sessionManager.liveLessonStatusEnabled) {
            startLessonLoop()
        } else {
            lessonLoopJob?.cancel()
        }
        return START_NOT_STICKY
    }

    private fun startLessonLoop() {
        lessonLoopJob?.cancel()
        lessonLoopJob = scope.launch {
            val sessionManager = SessionManager(this@LessonLiveService)
            while (true) {
                if (FocusTimerManager.state.value.isActive) break
                if (!sessionManager.liveLessonStatusEnabled) {
                    stopAndClear()
                    break
                }
                val live = computeActiveLessonStatus(sessionManager)
                if (live == null) {
                    stopAndClear()
                    break
                }
                startForegroundCompat(FocusTimerManager.buildLessonLiveNotification(this@LessonLiveService, live))
                delay(15_000L)
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopAndClear()
    }

    private fun startForegroundCompat(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    FocusTimerManager.NOTIFICATION_ID_LIVE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(FocusTimerManager.NOTIFICATION_ID_LIVE, notification)
            }
        }.onFailure {
            stopAndClear()
        }
    }

    private fun stopAndClear() {
        lessonLoopJob?.cancel()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        lessonLoopJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_SYNC = "ru.mesh.expressive.live.ACTION_SYNC"
        private const val ACTION_STOP_ALL = "ru.mesh.expressive.live.ACTION_STOP_ALL"

        fun sync(context: Context) {
            val appCtx = context.applicationContext
            val sessionManager = SessionManager(appCtx)
            val focusActive = FocusTimerManager.state.value.isActive
            val lessonEnabled = sessionManager.liveLessonStatusEnabled
            if (!focusActive && (!lessonEnabled || computeActiveLessonStatus(sessionManager) == null)) {
                stop(appCtx)
                return
            }
            val intent = Intent(appCtx, LessonLiveService::class.java).apply { action = ACTION_SYNC }
            runCatching { ContextCompat.startForegroundService(appCtx, intent) }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, LessonLiveService::class.java).apply { action = ACTION_STOP_ALL }
            runCatching { appCtx.stopService(intent) }
        }

        internal fun computeActiveLessonStatus(
            sessionManager: SessionManager,
            nowDate: LocalDate = LocalDate.now(),
            nowTime: LocalTime = LocalTime.now()
        ): LiveLessonStatus? {
            val todayStr = nowDate.toString()
            val lessons: List<LessonScheduleItem> =
                sessionManager.cachedWeekSchedule?.get(todayStr)?.takeIf { it.isNotEmpty() }
                    ?: sessionManager.cachedScheduleToday.orEmpty()
            val offsetSec = sessionManager.bellOffsetSeconds
            return computeActiveLessonStatusFromLessons(
                rawLessons = lessons,
                nowTime = nowTime,
                bellOffsetSeconds = offsetSec
            )
        }

        internal fun computeActiveLessonStatusFromLessons(
            rawLessons: List<LessonScheduleItem>,
            nowTime: LocalTime = LocalTime.now(),
            nowEpochMs: Long = System.currentTimeMillis(),
            bellOffsetSeconds: Int = 0,
            todayIso: String = java.time.LocalDate.now().toString()
        ): LiveLessonStatus? {
            val lessons = rawLessons
                .filter { lesson ->
                    val d = lesson.date.substringBefore("T").trim()
                    val dateMatches = d.isBlank() || d == todayIso
                    dateMatches && !lesson.isCanceled && lesson.startTime.isNotBlank() && lesson.endTime.isNotBlank()
                }
                .sortedBy { it.startTime }

            if (lessons.isEmpty()) return null
            val safeOffset = bellOffsetSeconds.coerceIn(-300, 300)
            // Positive offset means school bell rings later than schedule; shift effective schedule forward.
            val nowSec = nowTime.toSecondOfDay() - safeOffset

            val advSettings = VibeAdvancedSettingsStore.current()
            for (index in lessons.indices) {
                val lesson = lessons[index]
                val sTime = parseHm(lesson.startTime) ?: continue
                val eTime = parseHm(lesson.endTime) ?: continue
                val sSec = sTime.toSecondOfDay()
                val eSec = eTime.toSecondOfDay()
                if (nowSec in sSec until eSec) {
                    val total = (eSec - sSec).coerceAtLeast(60)
                    val rem = (eSec - nowSec).coerceAtLeast(1)
                    val remMin = ((rem + 59) / 60).coerceAtLeast(1)
                    val roomSuffix = lesson.room.takeIf { it.isNotBlank() && it != "—" }?.let { " • $it" }.orEmpty()
                    val nextLesson = lessons.getOrNull(index + 1)
                    val nextRoomClean = nextLesson?.room?.trim()?.takeIf { it.isNotBlank() && it != "—" }.orEmpty()
                    val nextReplaced = nextLesson != null &&
                        ScheduleChangeDetector.shouldShowReplacementBadgeInUi(nextLesson, advSettings)
                    val nextRoomPart = when {
                        nextRoomClean.isNotBlank() && nextReplaced -> " • далее каб. $nextRoomClean (Замена!)"
                        nextRoomClean.isNotBlank() -> " • далее каб. $nextRoomClean"
                        nextReplaced -> " • далее Замена!"
                        else -> ""
                    }
                    return LiveLessonStatus(
                        title = "${lesson.lessonNumber}. ${lesson.subject}",
                        subtitle = "До конца: $remMin мин$roomSuffix$nextRoomPart",
                        shortChip = "${remMin}м",
                        totalSeconds = total,
                        remainingSeconds = rem,
                        endEpochMs = nowEpochMs + rem * 1000L,
                        nextRoom = nextRoomClean,
                        nextHasReplacement = nextReplaced
                    )
                }
            }

            // Between lessons (break)
            val nextLesson = lessons.firstOrNull { l ->
                val sTime = parseHm(l.startTime) ?: return@firstOrNull false
                sTime.toSecondOfDay() > nowSec && (sTime.toSecondOfDay() - nowSec) <= 45 * 60
            } ?: return null

            val nextStart = parseHm(nextLesson.startTime) ?: return null
            val rem = (nextStart.toSecondOfDay() - nowSec).coerceAtLeast(1)
            val remMin = ((rem + 59) / 60).coerceAtLeast(1)
            val nextRoomClean = nextLesson.room.trim().takeIf { it.isNotBlank() && it != "—" }.orEmpty()
            val nextReplaced = ScheduleChangeDetector.shouldShowReplacementBadgeInUi(nextLesson, advSettings)
            val roomSuffix = if (nextRoomClean.isNotBlank()) " • каб. $nextRoomClean" else ""
            val replaceSuffix = if (nextReplaced) " • Замена!" else ""
            val offsetHint = if (safeOffset != 0) " (калибр. ${if (safeOffset > 0) "+" else ""}${safeOffset}с)" else ""
            return LiveLessonStatus(
                title = "Перемена • след. ${nextLesson.subject}",
                subtitle = "Через $remMin мин (${nextLesson.startTime})$roomSuffix$replaceSuffix$offsetHint",
                shortChip = "${remMin}м",
                totalSeconds = rem.coerceAtLeast(300),
                remainingSeconds = rem,
                endEpochMs = nowEpochMs + rem * 1000L,
                nextRoom = nextRoomClean,
                nextHasReplacement = nextReplaced
            )
        }

        private fun parseHm(raw: String): LocalTime? {
            val clean = raw.trim().take(5)
            return runCatching { LocalTime.parse(clean) }.getOrNull()
        }
    }
}

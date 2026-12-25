package ru.mesh.expressive.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.repository.CdzSolveClient
import ru.mesh.expressive.util.MarksNotificationManager
import java.util.Locale
import kotlin.math.roundToInt

data class CdzRestFinishResult(
    val challenge: String,
    val attemptId: Long,
    val gotScore: Double?,
    val maxScore: Double?,
    val percentage: Int?,
    val error: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Фоновый REST-сервис автозавершения ЦДЗ (`foregroundServiceType="specialUse"`).
 *
 * Работает без WebView в памяти: отсчитывает таймер (общее время или время на
 * задание × число заданий), при достижении 0 обновляет EOM-токен, вызывает
 * `complete_attempt`, запрашивает `attempt/{id}/result` и показывает уведомление
 * с точным баллом (`got_score / max_score`, `percentage%`).
 */
class CdzRestAutoFinishService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var countdownJob: Job? = null
    private var finishJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var currentPageUrl: String = ""
    private var currentChallenge: String = ""
    private var currentAttemptId: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannels(this)
        when (intent?.action) {
            ACTION_START -> {
                val totalSeconds = intent.getLongExtra(EXTRA_TOTAL_SECONDS, 60L)
                    .coerceIn(1L, MAX_TIMER_SECONDS)
                val pageUrl = intent.getStringExtra(EXTRA_PAGE_URL).orEmpty().trim()
                val challenge = intent.getStringExtra(EXTRA_CHALLENGE).orEmpty().trim()
                val attemptId = intent.getLongExtra(EXTRA_ATTEMPT_ID, 0L)
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().trim()

                if (challenge.isBlank() || pageUrl.isBlank()) {
                    stopAndExit(clearState = true)
                    return START_NOT_STICKY
                }

                currentPageUrl = pageUrl
                currentChallenge = challenge
                currentAttemptId = attemptId

                _activeChallenge.value = challenge
                _activeAttemptId.value = attemptId
                _activeTestTitle.value = title
                _activePageUrl.value = pageUrl
                _isFinishing.value = false
                _remainingSeconds.value = totalSeconds

                enterForeground(buildCountdownNotification(totalSeconds, title))
                acquireWakeLock((totalSeconds + 90L) * 1000L)
                startCountdownLoop()
            }

            ACTION_ADD_SECONDS -> {
                val extra = intent.getLongExtra(EXTRA_EXTRA_SECONDS, 60L)
                val base = _remainingSeconds.value ?: 0L
                val updated = (base + extra).coerceIn(1L, MAX_TIMER_SECONDS)
                _remainingSeconds.value = updated
                _isFinishing.value = false
                enterForeground(buildCountdownNotification(updated, _activeTestTitle.value))
                acquireWakeLock((updated + 90L) * 1000L)
                if (countdownJob?.isActive != true) {
                    startCountdownLoop()
                }
            }

            ACTION_CANCEL -> {
                enterForeground(buildFinishingNotification(_activeTestTitle.value, "Отмена таймера..."))
                stopAndExit(clearState = true)
            }

            else -> {
                val cur = _remainingSeconds.value
                if (cur != null && cur > 0L) {
                    enterForeground(buildCountdownNotification(cur, _activeTestTitle.value))
                } else if (_isFinishing.value) {
                    enterForeground(buildFinishingNotification(_activeTestTitle.value, "Отправка завершения по REST..."))
                } else {
                    stopAndExit(clearState = true)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startCountdownLoop() {
        countdownJob?.cancel()
        finishJob?.cancel()
        countdownJob = serviceScope.launch {
            while (true) {
                val current = _remainingSeconds.value ?: break
                if (current <= 0L) {
                    executeRestAutoFinish()
                    break
                }
                delay(1000L)
                val latest = _remainingSeconds.value ?: break
                val next = (latest - 1L).coerceAtLeast(0L)
                if (next == 0L) {
                    executeRestAutoFinish()
                    break
                } else {
                    _remainingSeconds.value = next
                    updateOngoingNotification(buildCountdownNotification(next, _activeTestTitle.value))
                }
            }
        }
    }

    private fun executeRestAutoFinish() {
        countdownJob?.cancel()
        _remainingSeconds.value = null
        _isFinishing.value = true
        acquireWakeLock(90_000L)
        val label = _activeTestTitle.value.ifBlank { "ЦДЗ #$currentChallenge" }
        enterForeground(buildFinishingNotification(label, "Обновляем сессию и завершаем попытку..."))

        finishJob?.cancel()
        finishJob = serviceScope.launch {
            try {
                val sessionManager = SessionManager(applicationContext)
                val client = CdzSolveClient.create(applicationContext, sessionManager, currentPageUrl)
                client.ensureSession()
                client.refreshSession()
                client.completeAttempt(currentChallenge)

                var gotScore: Double? = null
                var maxScore: Double? = null
                var percentage: Int? = null

                var resolvedAttemptId = currentAttemptId
                if (resolvedAttemptId <= 0L && currentChallenge.isNotBlank()) {
                    resolvedAttemptId = runCatching {
                        client.challengeInfo(currentChallenge)
                            .get("last_attempt_id")
                            ?.takeIf { it.isJsonPrimitive }
                            ?.asString
                            ?.toLongOrNull() ?: 0L
                    }.getOrDefault(0L)
                }

                if (resolvedAttemptId > 0L) {
                    val resultJson = runCatching {
                        JSONObject(client.attemptResult(currentChallenge, resolvedAttemptId).toString())
                    }.getOrNull()
                    val info = resultJson?.optJSONObject("attempt_info")
                    if (info != null) {
                        if (info.has("got_score") && !info.isNull("got_score")) {
                            gotScore = info.optDouble("got_score").takeIf { !it.isNaN() && it >= 0.0 }
                        }
                        if (info.has("max_score") && !info.isNull("max_score")) {
                            maxScore = info.optDouble("max_score").takeIf { !it.isNaN() && it > 0.0 }
                        }
                        if (gotScore != null && maxScore != null && maxScore > 0.0) {
                            percentage = ((gotScore / maxScore) * 100.0).roundToInt().coerceIn(0, 100)
                        }
                    }
                }

                val summary = if (gotScore != null && maxScore != null && percentage != null) {
                    "$label — завершено: ${formatScoreNum(gotScore)} / ${formatScoreNum(maxScore)} ($percentage%)"
                } else if (gotScore != null) {
                    "$label — завершено: ${formatScoreNum(gotScore)} б."
                } else {
                    "$label — попытка успешно завершена (ответы на проверке)"
                }

                val completedAtMs = System.currentTimeMillis()
                val resUrl = if (currentChallenge.isNotBlank() && resolvedAttemptId > 0L) {
                    "${CdzSolveClient.BASE}/exam/challenge/$currentChallenge/attempt/$resolvedAttemptId"
                } else {
                    null
                }
                val statsRecordId = if (currentChallenge.isNotBlank() && resolvedAttemptId > 0L) {
                    "timer_${currentChallenge}_$resolvedAttemptId"
                } else {
                    "timer_${completedAtMs}_${label.hashCode()}"
                }
                CdzSolvedStatsStore.recordSolved(
                    context = applicationContext,
                    record = CdzBackgroundSolveService.CdzSolvedRecord(
                        id = statsRecordId,
                        title = label,
                        gotScore = gotScore?.roundToInt(),
                        maxScore = maxScore?.roundToInt(),
                        percentage = percentage,
                        timestampMs = completedAtMs,
                        isGiftOrTournament = false,
                        resultUrl = resUrl,
                    ),
                )

                _lastFinishEvent.value = CdzRestFinishResult(
                    challenge = currentChallenge,
                    attemptId = resolvedAttemptId,
                    gotScore = gotScore,
                    maxScore = maxScore,
                    percentage = percentage,
                    timestampMs = completedAtMs,
                )
                postCompletionNotification(
                    title = "ЦДЗ завершено",
                    text = summary,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val errMsg = failure.message ?: "ошибка сети"
                _lastFinishEvent.value = CdzRestFinishResult(
                    challenge = currentChallenge,
                    attemptId = currentAttemptId,
                    gotScore = null,
                    maxScore = null,
                    percentage = null,
                    error = errMsg,
                )
                postCompletionNotification(
                    title = "Ошибка автозавершения ЦДЗ",
                    text = "$label — не удалось завершить: $errMsg",
                )
            } finally {
                stopAndExit(clearState = true)
            }
        }
    }

    private fun stopAndExit(clearState: Boolean) {
        countdownJob?.cancel()
        finishJob?.cancel()
        if (clearState) {
            _remainingSeconds.value = null
            _isFinishing.value = false
            _activeChallenge.value = null
            _activeAttemptId.value = 0L
            _activeTestTitle.value = ""
            _activePageUrl.value = ""
        }
        releaseWakeLock()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopAndExit(clearState = true)
    }

    private fun enterForeground(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIF_FOREGROUND_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIF_FOREGROUND_ID, notification)
            }
        }.onFailure {
            stopAndExit(clearState = true)
        }
    }

    private fun updateOngoingNotification(notification: Notification) {
        if (!MarksNotificationManager.hasNotificationPermission(this)) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.notify(NOTIF_FOREGROUND_ID, notification) }
    }

    private fun postCompletionNotification(title: String, text: String) {
        if (!MarksNotificationManager.hasNotificationPermission(this)) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val builder = Notification.Builder(this, CHANNEL_RESULT_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(buildOpenAppPendingIntent())
        runCatching { nm.notify(NOTIF_RESULT_ID, builder.build()) }
    }

    private fun buildCountdownNotification(seconds: Long, testTitle: String): Notification {
        val label = testTitle.ifBlank { "ЦДЗ (REST-фон)" }
        val cancelIntent = Intent(this, CdzRestAutoFinishService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            REQ_CANCEL,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val formattedTime = formatDuration(seconds)
        val shortChip = formattedTime.take(7)
        val endEpochMs = System.currentTimeMillis() + seconds.coerceAtLeast(1L) * 1000L
        val builder = Notification.Builder(this, CHANNEL_TIMER_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle("Таймер ЦДЗ (REST): $formattedTime")
            .setContentText("$label — завершится автоматически в фоне")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setColorized(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setWhen(endEpochMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setContentIntent(buildOpenAppPendingIntent())
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Отмена",
                    cancelPendingIntent
                ).build()
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        applyPromotedLiveUpdate(builder, shortChip)
        return builder.build()
    }

    private fun buildFinishingNotification(testTitle: String, detail: String): Notification {
        val label = testTitle.ifBlank { "ЦДЗ" }
        val builder = Notification.Builder(this, CHANNEL_TIMER_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle("Завершаем $label...")
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setProgress(0, 0, true)
            .setContentIntent(buildOpenAppPendingIntent())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        applyPromotedLiveUpdate(builder, "Сдача ЦДЗ")
        return builder.build()
    }

    private fun applyPromotedLiveUpdate(builder: Notification.Builder, chipText: String) {
        if (Build.VERSION.SDK_INT >= 36) {
            val extras = android.os.Bundle().apply {
                putBoolean("android.requestPromotedOngoing", true)
            }
            builder.addExtras(extras)
            runCatching {
                builder.javaClass.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                    .invoke(builder, true)
            }
            runCatching {
                builder.javaClass.getMethod("setShortCriticalText", String::class.java)
                    .invoke(builder, chipText.take(7))
            }
        }
    }

    private fun buildOpenAppPendingIntent(): PendingIntent {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun acquireWakeLock(timeoutMs: Long) {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val wl = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
        }.also { wakeLock = it }
        runCatching {
            if (wl.isHeld) wl.release()
            wl.acquire(timeoutMs.coerceAtLeast(30_000L))
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
    }

    override fun onDestroy() {
        countdownJob?.cancel()
        finishJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_TIMER_ID = "cdz_rest_auto_finish_timer_v2"
        private const val CHANNEL_RESULT_ID = "cdz_rest_auto_finish_result"
        private const val NOTIF_FOREGROUND_ID = 4201
        private const val NOTIF_RESULT_ID = 4202
        private const val REQ_CANCEL = 4203
        private const val REQ_OPEN_APP = 4204
        private const val MAX_TIMER_SECONDS = 6L * 3600L
        private const val WAKE_LOCK_TAG = "VibeDiary:CdzRestAutoFinishWakeLock"

        private const val ACTION_START = "ru.mesh.expressive.cdz.rest.ACTION_START"
        private const val ACTION_ADD_SECONDS = "ru.mesh.expressive.cdz.rest.ACTION_ADD_SECONDS"
        private const val ACTION_CANCEL = "ru.mesh.expressive.cdz.rest.ACTION_CANCEL"

        private const val EXTRA_TOTAL_SECONDS = "extra_total_seconds"
        private const val EXTRA_EXTRA_SECONDS = "extra_extra_seconds"
        private const val EXTRA_PAGE_URL = "extra_page_url"
        private const val EXTRA_CHALLENGE = "extra_challenge"
        private const val EXTRA_ATTEMPT_ID = "extra_attempt_id"
        private const val EXTRA_TITLE = "extra_title"

        private val _remainingSeconds = MutableStateFlow<Long?>(null)
        val remainingSeconds: StateFlow<Long?> = _remainingSeconds.asStateFlow()

        private val _isFinishing = MutableStateFlow(false)
        val isFinishing: StateFlow<Boolean> = _isFinishing.asStateFlow()

        private val _activeChallenge = MutableStateFlow<String?>(null)
        val activeChallenge: StateFlow<String?> = _activeChallenge.asStateFlow()

        private val _activeAttemptId = MutableStateFlow(0L)
        val activeAttemptId: StateFlow<Long> = _activeAttemptId.asStateFlow()

        private val _activeTestTitle = MutableStateFlow("")
        val activeTestTitle: StateFlow<String> = _activeTestTitle.asStateFlow()

        private val _activePageUrl = MutableStateFlow("")
        val activePageUrl: StateFlow<String> = _activePageUrl.asStateFlow()

        private val _lastFinishEvent = MutableStateFlow<CdzRestFinishResult?>(null)
        val lastFinishEvent: StateFlow<CdzRestFinishResult?> = _lastFinishEvent.asStateFlow()

        fun start(
            context: Context,
            pageUrl: String,
            challenge: String,
            attemptId: Long,
            totalSeconds: Long,
            testTitle: String = "",
        ) {
            val safeTotal = totalSeconds.coerceIn(1L, MAX_TIMER_SECONDS)
            val cleanPageUrl = pageUrl.trim()
            val cleanTitle = testTitle.trim()
            _activeChallenge.value = challenge
            _activeAttemptId.value = attemptId
            _activeTestTitle.value = cleanTitle
            _activePageUrl.value = cleanPageUrl
            _isFinishing.value = false
            _remainingSeconds.value = safeTotal

            val intent = Intent(context, CdzRestAutoFinishService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TOTAL_SECONDS, safeTotal)
                putExtra(EXTRA_PAGE_URL, cleanPageUrl)
                putExtra(EXTRA_CHALLENGE, challenge)
                putExtra(EXTRA_ATTEMPT_ID, attemptId)
                putExtra(EXTRA_TITLE, cleanTitle)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        /**
         * Запускает таймер на основе времени на одно задание:
         * `totalDelaySeconds = perTaskSeconds * taskCount`.
         */
        fun startPerTask(
            context: Context,
            pageUrl: String,
            challenge: String,
            attemptId: Long,
            perTaskSeconds: Int,
            taskCount: Int,
            testTitle: String = "",
        ) {
            val totalSeconds = ru.mesh.expressive.util.cdzPerTaskTotalSeconds(perTaskSeconds, taskCount)
            start(
                context = context,
                pageUrl = pageUrl,
                challenge = challenge,
                attemptId = attemptId,
                totalSeconds = totalSeconds,
                testTitle = testTitle,
            )
        }

        fun addSeconds(context: Context, extraSeconds: Long) {
            if (_remainingSeconds.value == null && !_isFinishing.value) return
            val intent = Intent(context, CdzRestAutoFinishService::class.java).apply {
                action = ACTION_ADD_SECONDS
                putExtra(EXTRA_EXTRA_SECONDS, extraSeconds)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context) {
            if (_remainingSeconds.value == null && !_isFinishing.value) return
            _remainingSeconds.value = null
            _isFinishing.value = false
            _activeChallenge.value = null
            _activeAttemptId.value = 0L
            _activeTestTitle.value = ""
            _activePageUrl.value = ""
            val intent = Intent(context, CdzRestAutoFinishService::class.java).apply {
                action = ACTION_CANCEL
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun consumeLastFinishEvent() {
            _lastFinishEvent.value = null
        }

        private fun formatDuration(totalSec: Long): String {
            val safe = totalSec.coerceAtLeast(0L)
            val h = safe / 3600L
            val m = (safe % 3600L) / 60L
            val s = safe % 60L
            return if (h > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            } else {
                String.format(Locale.US, "%02d:%02d", m, s)
            }
        }

        private fun formatScoreNum(value: Double): String =
            if (value % 1.0 == 0.0) value.toInt().toString()
            else String.format(Locale.US, "%.1f", value)

        private fun ensureChannels(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_TIMER_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_TIMER_ID,
                        "Фоновый REST-таймер ЦДЗ",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Показывает живой REST-таймер автозавершения ЦДЗ в статус-баре"
                        setSound(null, null)
                        enableVibration(false)
                        setShowBadge(false)
                    }
                )
            }
            if (nm.getNotificationChannel(CHANNEL_RESULT_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_RESULT_ID,
                        "Результаты фонового завершения ЦДЗ",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Показывает точный балл и процент после фонового завершения ЦДЗ"
                    }
                )
            }
        }
    }
}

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
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.ui.components.formatTimerDuration
import ru.mesh.expressive.util.MarksNotificationManager

class CdzAutoFinishService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wakeLockLock = Any()
    private var countdownJob: Job? = null
    private var watchdogJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannels(this)
        when (intent?.action) {
            ACTION_START -> {
                val totalSeconds = intent.getIntExtra(EXTRA_TOTAL_SECONDS, 60)
                    .coerceIn(1, MAX_TIMER_SECONDS)
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().trim()
                val isAiHumanTimer = intent.getBooleanExtra(EXTRA_IS_AI_HUMAN_TIMER, false)
                if (title.isNotBlank()) {
                    _activeTestTitle.value = title
                }
                _isAiHumanTimer.value = isAiHumanTimer
                _pendingFinishToken.value = null
                _isFinishingInProgress.value = false
                _remainingSeconds.value = totalSeconds

                if (!enterForeground(buildCountdownNotification(totalSeconds, _activeTestTitle.value))) {
                    return START_NOT_STICKY
                }
                acquireWakeLock((totalSeconds + 60) * 1000L)
                startCountdownLoop()
            }

            ACTION_ADD_SECONDS -> {
                val extra = intent.getIntExtra(EXTRA_EXTRA_SECONDS, 60)
                val base = _remainingSeconds.value ?: 0
                val updated = (base + extra).coerceIn(1, MAX_TIMER_SECONDS)
                _remainingSeconds.value = updated
                _isFinishingInProgress.value = false
                if (!enterForeground(buildCountdownNotification(updated, _activeTestTitle.value))) {
                    return START_NOT_STICKY
                }
                acquireWakeLock((updated + 60) * 1000L)
                if (countdownJob?.isActive != true) {
                    startCountdownLoop()
                }
            }

            ACTION_MARK_COMPLETED -> {
                val hasTriggered = intent.hasExtra(EXTRA_TRIGGERED)
                val triggered = if (hasTriggered) intent.getBooleanExtra(EXTRA_TRIGGERED, false) else null
                completeAndExit(triggered)
            }

            ACTION_CANCEL -> {
                stopAndExit(clearState = true)
            }

            else -> {
                val cur = _remainingSeconds.value
                if (cur != null && cur > 0) {
                    enterForeground(buildCountdownNotification(cur, _activeTestTitle.value))
                } else if (_isFinishingInProgress.value) {
                    enterForeground(buildFinishingNotification(_activeTestTitle.value))
                } else {
                    stopAndExit(clearState = true)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startCountdownLoop() {
        countdownJob?.cancel()
        watchdogJob?.cancel()
        countdownJob = serviceScope.launch {
            while (true) {
                val current = _remainingSeconds.value ?: break
                if (current <= 0) {
                    triggerAutoFinish()
                    break
                }
                delay(1000L)
                val latest = _remainingSeconds.value ?: break
                val next = (latest - 1).coerceAtLeast(0)
                if (next == 0) {
                    triggerAutoFinish()
                    break
                } else {
                    _remainingSeconds.value = next
                    updateOngoingNotification(buildCountdownNotification(next, _activeTestTitle.value))
                }
            }
        }
    }

    private fun triggerAutoFinish() {
        _remainingSeconds.value = null
        _isFinishingInProgress.value = true
        acquireWakeLock(FINISH_WATCHDOG_MS + 10_000L)
        enterForeground(buildFinishingNotification(_activeTestTitle.value))
        _pendingFinishToken.value = System.nanoTime()

        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            delay(FINISH_WATCHDOG_MS)
            if (_isFinishingInProgress.value) {
                completeAndExit(triggered = null)
            }
        }
    }

    private fun completeAndExit(triggered: Boolean?) {
        countdownJob?.cancel()
        watchdogJob?.cancel()
        _remainingSeconds.value = null
        _isFinishingInProgress.value = false
        _pendingFinishToken.value = null

        val testLabel = _activeTestTitle.value.ifBlank { "Тест ЦДЗ" }
        val summaryText = when (triggered) {
            true -> "$testLabel: тест автоматически завершён"
            false -> "$testLabel: время вышло, но кнопка завершения не найдена"
            null -> "$testLabel: таймер автозавершения остановлен"
        }
        postCompletionNotification(summaryText)
        stopAndExit(clearState = false)
    }

    private fun stopAndExit(clearState: Boolean) {
        countdownJob?.cancel()
        watchdogJob?.cancel()
        if (clearState) {
            _remainingSeconds.value = null
            _isFinishingInProgress.value = false
            _pendingFinishToken.value = null
            _isAiHumanTimer.value = false
        }
        releaseWakeLock()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopAndExit(clearState = true)
    }

    private fun enterForeground(notification: Notification): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIF_FOREGROUND_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIF_FOREGROUND_ID, notification)
            }
            true
        }.getOrElse {
            stopAndExit(clearState = true)
            false
        }
    }

    private fun updateOngoingNotification(notification: Notification) {
        if (!MarksNotificationManager.hasNotificationPermission(this)) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.notify(NOTIF_FOREGROUND_ID, notification) }
    }

    private fun postCompletionNotification(text: String) {
        if (!MarksNotificationManager.hasNotificationPermission(this)) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val builder = Notification.Builder(this, CHANNEL_RESULT_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle("Автозавершение ЦДЗ")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(buildOpenAppPendingIntent())
        runCatching { nm.notify(NOTIF_RESULT_ID, builder.build()) }
    }

    private fun buildCountdownNotification(seconds: Int, testTitle: String): Notification {
        val label = if (testTitle.isNotBlank()) testTitle else "Выполнение ЦДЗ"
        val cancelIntent = Intent(this, CdzAutoFinishService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            REQ_CANCEL,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val prefix = if (_isAiHumanTimer.value) "ИИ-таймер ЦДЗ" else "Таймер ЦДЗ"
        val formattedTime = formatTimerDuration(seconds)
        val shortChip = formattedTime.take(7)
        val endEpochMs = System.currentTimeMillis() + seconds.coerceAtLeast(1) * 1000L
        val builder = Notification.Builder(this, CHANNEL_TIMER_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle("$prefix: $formattedTime")
            .setContentText("$label — автозавершение активно в фоне")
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

    private fun buildFinishingNotification(testTitle: String): Notification {
        val label = if (testTitle.isNotBlank()) testTitle else "Тест ЦДЗ"
        val builder = Notification.Builder(this, CHANNEL_TIMER_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle("Завершаем ЦДЗ...")
            .setContentText("$label — нажимаем кнопки завершения")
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
        synchronized(wakeLockLock) {
            val wl = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
            }.also { wakeLock = it }
            runCatching {
                if (wl.isHeld) wl.release()
                wl.acquire(timeoutMs.coerceAtLeast(30_000L))
            }
        }
    }

    private fun releaseWakeLock() {
        synchronized(wakeLockLock) {
            runCatching {
                wakeLock?.let { if (it.isHeld) it.release() }
            }
            wakeLock = null
        }
    }

    override fun onDestroy() {
        countdownJob?.cancel()
        watchdogJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        _remainingSeconds.value = null
        _isFinishingInProgress.value = false
        _pendingFinishToken.value = null
        _isAiHumanTimer.value = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_TIMER_ID = "cdz_auto_finish_timer_v2"
        private const val CHANNEL_RESULT_ID = "cdz_auto_finish_result"
        private const val NOTIF_FOREGROUND_ID = 4101
        private const val NOTIF_RESULT_ID = 4102
        private const val REQ_CANCEL = 4103
        private const val REQ_OPEN_APP = 4104
        private const val MAX_TIMER_SECONDS = 180 * 60
        private const val FINISH_WATCHDOG_MS = 18_000L
        private const val WAKE_LOCK_TAG = "VibeDiary:CdzAutoFinishWakeLock"

        private const val ACTION_START = "ru.mesh.expressive.cdz.ACTION_START"
        private const val ACTION_ADD_SECONDS = "ru.mesh.expressive.cdz.ACTION_ADD_SECONDS"
        private const val ACTION_CANCEL = "ru.mesh.expressive.cdz.ACTION_CANCEL"
        private const val ACTION_MARK_COMPLETED = "ru.mesh.expressive.cdz.ACTION_MARK_COMPLETED"

        private const val EXTRA_TOTAL_SECONDS = "extra_total_seconds"
        private const val EXTRA_EXTRA_SECONDS = "extra_extra_seconds"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_TRIGGERED = "extra_triggered"
        private const val EXTRA_IS_AI_HUMAN_TIMER = "extra_is_ai_human_timer"

        private val _remainingSeconds = MutableStateFlow<Int?>(null)
        val remainingSeconds: StateFlow<Int?> = _remainingSeconds.asStateFlow()

        private val _isFinishingInProgress = MutableStateFlow(false)
        val isFinishingInProgress: StateFlow<Boolean> = _isFinishingInProgress.asStateFlow()

        private val _pendingFinishToken = MutableStateFlow<Long?>(null)
        val pendingFinishToken: StateFlow<Long?> = _pendingFinishToken.asStateFlow()

        private val _activeTestTitle = MutableStateFlow("")
        val activeTestTitle: StateFlow<String> = _activeTestTitle.asStateFlow()

        private val _isAiHumanTimer = MutableStateFlow(false)
        val isAiHumanTimer: StateFlow<Boolean> = _isAiHumanTimer.asStateFlow()

        fun start(context: Context, minutes: Int, testTitle: String = "") {
            startSeconds(
                context = context,
                totalSeconds = minutes.coerceIn(1, 180) * 60,
                testTitle = testTitle,
                isAiHumanTimer = false,
            )
        }

        fun startSeconds(
            context: Context,
            totalSeconds: Int,
            testTitle: String = "",
            isAiHumanTimer: Boolean = false,
        ) {
            val safeSeconds = totalSeconds.coerceIn(1, MAX_TIMER_SECONDS)
            _activeTestTitle.value = testTitle.trim()
            _isAiHumanTimer.value = isAiHumanTimer
            _pendingFinishToken.value = null
            _isFinishingInProgress.value = false
            _remainingSeconds.value = safeSeconds

            val intent = Intent(context, CdzAutoFinishService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TOTAL_SECONDS, safeSeconds)
                putExtra(EXTRA_TITLE, testTitle.trim())
                putExtra(EXTRA_IS_AI_HUMAN_TIMER, isAiHumanTimer)
            }
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }.onFailure {
                _remainingSeconds.value = null
                _isFinishingInProgress.value = false
                _pendingFinishToken.value = null
                _isAiHumanTimer.value = false
            }
        }

        fun addSeconds(context: Context, extraSeconds: Int) {
            if (_remainingSeconds.value == null && !_isFinishingInProgress.value) {
                start(context, (extraSeconds / 60).coerceAtLeast(1), _activeTestTitle.value)
                return
            }
            val intent = Intent(context, CdzAutoFinishService::class.java).apply {
                action = ACTION_ADD_SECONDS
                putExtra(EXTRA_EXTRA_SECONDS, extraSeconds)
            }
            runCatching { ContextCompat.startForegroundService(context.applicationContext, intent) }
        }

        fun consumeFinishToken(token: Long): Boolean {
            return _pendingFinishToken.compareAndSet(token, null)
        }

        fun markCompleted(context: Context, triggered: Boolean) {
            if (_remainingSeconds.value == null && !_isFinishingInProgress.value) return
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, CdzAutoFinishService::class.java).apply {
                action = ACTION_MARK_COMPLETED
                putExtra(EXTRA_TRIGGERED, triggered)
            }
            runCatching { appCtx.startService(intent) }
                .onFailure {
                    _remainingSeconds.value = null
                    _isFinishingInProgress.value = false
                    _pendingFinishToken.value = null
                    runCatching { appCtx.stopService(Intent(appCtx, CdzAutoFinishService::class.java)) }
                }
        }

        fun cancel(context: Context) {
            if (_remainingSeconds.value == null && !_isFinishingInProgress.value && _pendingFinishToken.value == null) {
                return
            }
            _remainingSeconds.value = null
            _isFinishingInProgress.value = false
            _pendingFinishToken.value = null
            _isAiHumanTimer.value = false
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, CdzAutoFinishService::class.java).apply {
                action = ACTION_CANCEL
            }
            runCatching { appCtx.startService(intent) }
                .onFailure {
                    runCatching { appCtx.stopService(Intent(appCtx, CdzAutoFinishService::class.java)) }
                }
        }

        private fun ensureChannels(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_TIMER_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_TIMER_ID,
                        "Таймер автозавершения ЦДЗ",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Показывает живой таймер автозавершения ЦДЗ в статус-баре"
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
                        "Итог автозавершения ЦДЗ",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Уведомления о завершении теста ЦДЗ по таймеру"
                    }
                )
            }
        }
    }
}

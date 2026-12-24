package ru.mesh.expressive.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.CookieJarStore
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.remote.MeshAntiFraudGuard
import ru.mesh.expressive.data.remote.OAuthManager
import ru.mesh.expressive.data.repository.MoskvenokException
import ru.mesh.expressive.data.repository.MoskvenokRepository
import ru.mesh.expressive.data.repository.MoskvenokSnapshot
import ru.mesh.expressive.service.MoskvenokQrTileService
import ru.mesh.expressive.util.MoskvenokQrScheduleStore
import ru.mesh.expressive.widget.MoskvenokQrWidgetProvider
import java.util.concurrent.TimeUnit

/**
 * "Squeeze-through" background refresh of the Moskvenok QR for poor school connectivity.
 *
 * - Enqueued ONLY after [ru.mesh.expressive.util.MoskvenokQrSchoolGate] allowed it (Mon-Fri, not
 *   summer, not vacation, inside school hours) and re-checks the gate again inside [doWork].
 * - No `NetworkType.CONNECTED` constraint: Android often treats the school network as
 *   "not validated" although mos.ru answers, so the worker must start anyway.
 * - Runs a burst of up to [MAX_BURST_ATTEMPTS] short-timeout attempts (~90 s). Between attempts
 *   it waits for either a [ConnectivityManager.NetworkCallback] signal (any network with
 *   `NET_CAPABILITY_INTERNET`, validated or not) or a stepped pause (3/5/8/12/15/20 s).
 */
class MoskvenokQrSqueezeWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val ctx = applicationContext
        ensureChannel(ctx)
        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle("Обновление QR «Москвёнок»")
            .setContentText("Пробиваемся через слабую связь…")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
    }

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val legacyInterval = inputData.getBoolean(KEY_LEGACY_INTERVAL, false)
        val windowKind = inputData.getString(KEY_WINDOW_KIND)
        val now = System.currentTimeMillis()

        // 1. School gate (skipped only for an explicit "check now" test from the UI).
        if (!manual) {
            val decision = checkGate(ctx, now, legacyInterval)
            if (!decision.allowed) {
                recordStatus(ctx, "skipped:${decision.reason}")
                rescheduleNext(ctx, legacyInterval)
                return Result.success()
            }
        }

        val sessionManager = runCatching { SessionManager(ctx) }.getOrNull()
            ?: return Result.success()
        if (!sessionManager.getActiveRegion().isMoscowRegion) {
            recordStatus(ctx, "not_moscow")
            return Result.success()
        }
        val hasMosIdSession = !sessionManager.mosIdSession.isNullOrBlank()
        val hasCookieSession = sessionManager.resolveCookieSessionLogin()
        val collectedCookies = CookieJarStore.collect(ctx, sessionManager)
        val hasRealMosCookies = collectedCookies.keys.any { it !in WEB_ONLY_COOKIE_KEYS }
        if (!hasMosIdSession && !hasCookieSession && !hasRealMosCookies) {
            recordStatus(ctx, "no_session")
            if (!manual) rescheduleNext(ctx, legacyInterval)
            return Result.success()
        }

        val repository = MoskvenokRepository(ctx, sessionManager)

        // 2. Very recent non-expiring QR already cached (e.g. AlarmManager + WorkManager backup overlap).
        if (!manual) {
            val cached = repository.getCachedSnapshot()
            if (isCachedQrFresh(cached, now)) {
                recordStatus(ctx, "fresh_cache")
                rescheduleNext(ctx, legacyInterval)
                return Result.success()
            }
        }

        if (!manual && windowKind == MoskvenokQrScheduleStore.WINDOW_KIND_LESSON_FIRST) {
            runCatching { SchoolBunkerSyncWorker.enqueue(ctx) }
        }

        // 3. Squeeze-through burst.
        val signal = NetworkSignal(ctx)
        signal.start()
        var attemptedSessionRefresh = false
        try {
            val burstStart = System.currentTimeMillis()
            var lastAttemptStart = 0L
            for (attempt in 0 until MAX_BURST_ATTEMPTS) {
                val elapsed = System.currentTimeMillis() - burstStart
                if (elapsed >= MAX_BURST_MS) break

                signal.drain()
                lastAttemptStart = System.currentTimeMillis()
                val perAttemptBudget = (MAX_BURST_MS - elapsed).coerceIn(10_000L, PER_ATTEMPT_TIMEOUT_MS)
                try {
                    val snapshot = withTimeoutOrNull(perAttemptBudget) {
                        repository.loadSqueezeThrough()
                    }
                    if (snapshot != null) {
                        if (!snapshot.enabled) {
                            recordStatus(ctx, "service_disabled")
                            if (!manual) rescheduleNext(ctx, legacyInterval)
                            return Result.success()
                        }
                        if (!snapshot.barcodePayload.isNullOrBlank() && !snapshot.isOfflineFallback) {
                            // loadSqueezeThrough() already persisted the snapshot into the QR cache & StateFlow.
                            recordStatus(ctx, "ok")
                            runCatching { MoskvenokQrWidgetProvider.requestUpdate(ctx) }
                            runCatching { MoskvenokQrTileService.requestTileUpdate(ctx) }
                            if (!manual) rescheduleNext(ctx, legacyInterval)
                            return Result.success()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: MoskvenokException) {
                    if (e.requiresRelogin) {
                        val canRefreshBg = !attemptedSessionRefresh &&
                            !MeshAntiFraudGuard.isRateLimited() &&
                            MeshAntiFraudGuard.canAttemptCookieRefresh()
                        if (canRefreshBg) {
                            attemptedSessionRefresh = true
                            val refreshed = try {
                                withTimeoutOrNull(15_000L) {
                                    OAuthManager.refreshMeshOrCookieSession(
                                        sessionManager = sessionManager,
                                        force = false,
                                    ).getOrNull()
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                null
                            }
                            if (!refreshed.isNullOrBlank()) {
                                sessionManager.mosIdSession = null
                                Log.d(TAG, "Background session refreshed after relogin signal, retrying QR fetch")
                                continue
                            }
                        }
                        recordStatus(ctx, "relogin")
                        if (!manual) rescheduleNext(ctx, legacyInterval)
                        return Result.failure()
                    }
                    Log.w(TAG, "Squeeze attempt ${attempt + 1} failed: ${e.message}")
                } catch (t: Throwable) {
                    Log.w(TAG, "Squeeze attempt ${attempt + 1} network error: ${t.message}")
                }

                if (attempt == MAX_BURST_ATTEMPTS - 1) break
                val pause = PAUSES_MS[attempt.coerceAtMost(PAUSES_MS.lastIndex)]
                if (System.currentTimeMillis() - burstStart + pause >= MAX_BURST_MS + 15_000L) break
                // Wake up instantly when the network blinks, otherwise after the stepped pause.
                signal.await(pause)
                val sinceLast = System.currentTimeMillis() - lastAttemptStart
                if (sinceLast < MIN_GAP_BETWEEN_ATTEMPTS_MS) {
                    delay(MIN_GAP_BETWEEN_ATTEMPTS_MS - sinceLast)
                }
            }
        } finally {
            signal.stop()
        }

        // 4. Burst failed: retry later only while still inside the school window.
        if (!manual && runAttemptCount < MAX_WORK_RETRIES) {
            val stillAllowed = checkGate(ctx, System.currentTimeMillis(), legacyInterval).allowed
            if (stillAllowed) {
                recordStatus(ctx, "retry")
                return Result.retry()
            }
        }
        recordStatus(ctx, "gave_up")
        if (!manual) rescheduleNext(ctx, legacyInterval)
        return Result.success()
    }

    private fun rescheduleNext(ctx: Context, legacyInterval: Boolean) {
        runCatching {
            MoskvenokQrScheduleStore.scheduleLessonPreFetchAlarms(
                context = ctx,
                nowMs = System.currentTimeMillis() + 60_000L,
                allowImmediateCatchUp = false,
            )
        }
        if (legacyInterval) {
            runCatching { MoskvenokQrScheduleStore.schedulePreFetchAlarms(ctx) }
        }
    }

    private fun checkGate(
        ctx: Context,
        nowMs: Long,
        legacyInterval: Boolean,
    ) = if (legacyInterval) {
        val enabled = MoskvenokQrScheduleStore.load(ctx).autoOpenEnabled
        val settings = VibeAdvancedSettingsStore.load(ctx).copy(moskvenokLessonPreFetchEnabled = enabled)
        MoskvenokQrScheduleStore.evaluateSchoolGateNow(ctx, nowMs, settings, includeLegacyConfig = true)
    } else {
        MoskvenokQrScheduleStore.evaluateSchoolGateNow(ctx, nowMs)
    }

    /** Collects "network appeared / changed" signals from ANY internet-capable network. */
    private class NetworkSignal(context: Context) {
        private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        private val channel = Channel<Unit>(Channel.CONFLATED)
        private var registered = false

        private val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                channel.trySend(Unit)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    channel.trySend(Unit)
                }
            }
        }

        fun start() {
            val manager = cm ?: return
            runCatching {
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                manager.registerNetworkCallback(request, callback)
                registered = true
            }
        }

        fun stop() {
            if (registered) {
                registered = false
                runCatching { cm?.unregisterNetworkCallback(callback) }
            }
            runCatching { channel.close() }
        }

        fun drain() {
            while (channel.tryReceive().isSuccess) { /* discard */ }
        }

        /** Returns true if a network signal arrived before [timeoutMs] elapsed. */
        suspend fun await(timeoutMs: Long): Boolean {
            if (!registered) {
                delay(timeoutMs)
                return false
            }
            return withTimeoutOrNull(timeoutMs) { channel.receive() } != null
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "moskvenok_qr_squeeze"
        const val SCHEDULED_TRIGGER_WORK_NAME = "moskvenok_qr_scheduled_trigger"
        const val CHANNEL_ID = "moskvenok_qr_squeeze_channel"
        const val NOTIFICATION_ID = 6851

        private const val TAG = "MoskvenokSqueeze"
        private const val KEY_MANUAL = "manual"
        private const val KEY_LEGACY_INTERVAL = "legacy_interval"
        private const val KEY_WINDOW_KIND = "window_kind"
        private const val STATUS_PREFS = "moskvenok_qr_squeeze_status"
        private const val KEY_LAST_RUN_MS = "last_run_ms"
        private const val KEY_LAST_RESULT = "last_result"

        private val WEB_ONLY_COOKIE_KEYS = setOf("aupd_token", "aupd_current_role", "student_person_id")

        const val MAX_BURST_ATTEMPTS = 6
        const val MAX_WORK_RETRIES = 6
        const val MAX_BURST_MS = 90_000L
        const val PER_ATTEMPT_TIMEOUT_MS = 40_000L
        const val MIN_GAP_BETWEEN_ATTEMPTS_MS = 2_000L
        const val FRESH_CACHE_MS = 2 * 60_000L
        const val MIN_REMAINING_VALIDITY_MS = 3 * 60_000L
        const val RETRY_BACKOFF_SECONDS = 30L

        /** Stepped pauses between attempts: 3s, 5s, 8s, 12s, 15s, 20s. */
        val PAUSES_MS: LongArray = longArrayOf(3_000L, 5_000L, 8_000L, 12_000L, 15_000L, 20_000L)

        data class SqueezeStatus(val lastRunMs: Long, val result: String)

        /**
         * Pure JVM-testable freshness check: only skips a background refresh when a non-fallback QR
         * was fetched very recently ([FRESH_CACHE_MS]) AND is not expired or about to expire.
         */
        fun isCachedQrFresh(cached: MoskvenokSnapshot?, nowMs: Long): Boolean {
            if (cached == null || !cached.enabled || cached.isOfflineFallback) return false
            if (cached.barcodePayload.isNullOrBlank()) return false
            val ageMs = nowMs - cached.fetchedAtMs
            if (ageMs !in 0 until FRESH_CACHE_MS) return false
            if (cached.validTimeMs > 0L) {
                val remainingMs = (cached.fetchedAtMs + cached.validTimeMs) - nowMs
                val minRequiredRemaining = minOf(cached.validTimeMs / 2L, MIN_REMAINING_VALIDITY_MS)
                if (remainingMs < minRequiredRemaining) return false
            }
            return true
        }

        fun lastStatus(context: Context): SqueezeStatus? {
            val prefs = runCatching {
                context.applicationContext.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE)
            }.getOrNull() ?: return null
            val at = prefs.getLong(KEY_LAST_RUN_MS, 0L)
            if (at <= 0L) return null
            return SqueezeStatus(at, prefs.getString(KEY_LAST_RESULT, "").orEmpty())
        }

        fun recordDiagnosticStatus(context: Context, result: String) {
            recordStatus(context, result)
        }

        private fun recordStatus(context: Context, result: String) {
            runCatching {
                context.applicationContext.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_LAST_RUN_MS, System.currentTimeMillis())
                    .putString(KEY_LAST_RESULT, result)
                    .apply()
            }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Фоновое обновление QR «Москвёнок»",
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = "Кратковременно показывается, пока QR обновляется при слабой связи в школе"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }

        /**
         * Enqueues the squeeze-through refresh immediately. Deliberately WITHOUT a
         * `NetworkType.CONNECTED` constraint so it starts even when Android considers the school
         * network unvalidated.
         *
         * @param manual true for an explicit "check now" test from the UI (bypasses the school gate).
         */
        fun enqueue(
            context: Context,
            manual: Boolean = false,
            legacyInterval: Boolean = false,
            windowKind: String? = null,
        ) {
            val data = Data.Builder()
                .putBoolean(KEY_MANUAL, manual)
                .putBoolean(KEY_LEGACY_INTERVAL, legacyInterval)
                .apply { if (!windowKind.isNullOrBlank()) putString(KEY_WINDOW_KIND, windowKind) }
                .build()
            val request = OneTimeWorkRequestBuilder<MoskvenokQrSqueezeWorker>()
                .setInputData(data)
                .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_BACKOFF_SECONDS, TimeUnit.SECONDS)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
            }
        }

        /**
         * Schedules a resilient WorkManager delayed backup for the next upcoming lesson/in-school
         * trigger on a separate unique work name so it never cancels an active immediate burst
         * and still fires even if OEM Doze / AlarmManager drops or defers exact alarms.
         * Deliberately WITHOUT `NetworkType.CONNECTED`.
         */
        fun scheduleNextTrigger(
            context: Context,
            triggerAtMs: Long,
            nowMs: Long = System.currentTimeMillis(),
            windowKind: String,
        ) {
            val delayMs = (triggerAtMs - nowMs).coerceAtLeast(1_000L)
            val data = Data.Builder()
                .putBoolean(KEY_MANUAL, false)
                .putBoolean(KEY_LEGACY_INTERVAL, false)
                .putString(KEY_WINDOW_KIND, windowKind)
                .build()
            val request = OneTimeWorkRequestBuilder<MoskvenokQrSqueezeWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(data)
                .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(SCHEDULED_TRIGGER_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
            }
        }

        fun cancelScheduledTrigger(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .cancelUniqueWork(SCHEDULED_TRIGGER_WORK_NAME)
            }
        }
    }
}

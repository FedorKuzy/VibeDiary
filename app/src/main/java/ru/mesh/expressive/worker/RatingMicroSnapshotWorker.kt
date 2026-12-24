package ru.mesh.expressive.worker

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.TokenUtils
import ru.mesh.expressive.data.remote.MeshAntiFraudGuard
import ru.mesh.expressive.data.remote.OAuthManager
import ru.mesh.expressive.data.repository.MeshRepository
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshotEntry
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Результат проверки политики для следующего микро-снимка рейтинга.
 */
data class MicroSnapshotDecision(
    val shouldScheduleNext: Boolean,
    val nextBurstStep: Int,
    val nextConsecutiveNoChange: Int,
    val delayMinutes: Long,
    val stopReason: String? = null,
)

/**
 * Чистая JVM-тестируемая политика внутридневных микро-снимков рейтинга.
 *
 * Правила:
 * - Только 08:00..21:00, Пн–Сб (никогда ночью, никогда в воскресенье и летом Июнь–Август).
 * - Серия до 3 мягких доп. снимков с интервалом 12 минут (`burstStep = 1..3`).
 * - Досрочная остановка, если 2 проверки подряд средний балл ни у одного одноклассника не изменился.
 * - Уважает cooldown антифрода [MeshAntiFraudGuard].
 */
object RatingMicroSnapshotPolicy {
    const val ALLOWED_START_HOUR = 8
    const val ALLOWED_END_HOUR = 21
    const val MAX_BURST_STEPS = 3
    const val STEP_DELAY_MINUTES = 12L
    const val MAX_CONSECUTIVE_NO_CHANGE = 2
    const val AVERAGE_DELTA_EPS = 0.005

    fun isAllowedWindow(zonedDateTime: ZonedDateTime): Boolean {
        if (zonedDateTime.dayOfWeek == DayOfWeek.SUNDAY) return false
        if (zonedDateTime.monthValue in 6..8) return false
        val minutesOfDay = zonedDateTime.hour * 60 + zonedDateTime.minute
        val minAllowed = ALLOWED_START_HOUR * 60
        val maxAllowed = ALLOWED_END_HOUR * 60
        return minutesOfDay in minAllowed..maxAllowed
    }

    fun isAllowedWindow(
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean = isAllowedWindow(ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zoneId))

    fun canStartBurst(
        now: ZonedDateTime,
        isAntiFraudBlocked: Boolean = false,
    ): Boolean {
        if (isAntiFraudBlocked) return false
        if (!isAllowedWindow(now)) return false
        return isAllowedWindow(now.plusMinutes(STEP_DELAY_MINUTES))
    }

    fun hasAnyAverageChanged(
        previous: List<ClassmateRatingSnapshotEntry>,
        current: List<ClassmateRatingSnapshotEntry>,
        eps: Double = AVERAGE_DELTA_EPS,
    ): Boolean {
        if (previous.isEmpty() || current.isEmpty()) return false
        val prevByKey = HashMap<String, Double>(previous.size)
        for (entry in previous) {
            val key = entry.personId.ifBlank { entry.displayName }.trim()
            if (key.isNotBlank() && entry.averageMark.isFinite() && entry.averageMark > 0.0) {
                prevByKey[key] = entry.averageMark
            }
        }
        if (prevByKey.isEmpty()) return false
        for (entry in current) {
            val key = entry.personId.ifBlank { entry.displayName }.trim()
            if (key.isBlank() || !entry.averageMark.isFinite() || entry.averageMark <= 0.0) continue
            val prevAvg = prevByKey[key] ?: continue
            if (abs(entry.averageMark - prevAvg) >= eps) {
                return true
            }
        }
        return false
    }

    fun nextDecision(
        burstStep: Int,
        consecutiveNoChange: Int,
        changedThisRun: Boolean,
        now: ZonedDateTime,
        isAntiFraudBlocked: Boolean = false,
    ): MicroSnapshotDecision {
        val updatedNoChange = if (changedThisRun) 0 else consecutiveNoChange + 1
        if (isAntiFraudBlocked) {
            return MicroSnapshotDecision(
                shouldScheduleNext = false,
                nextBurstStep = burstStep,
                nextConsecutiveNoChange = updatedNoChange,
                delayMinutes = STEP_DELAY_MINUTES,
                stopReason = "antifraud_cooldown",
            )
        }
        if (updatedNoChange >= MAX_CONSECUTIVE_NO_CHANGE) {
            return MicroSnapshotDecision(
                shouldScheduleNext = false,
                nextBurstStep = burstStep,
                nextConsecutiveNoChange = updatedNoChange,
                delayMinutes = STEP_DELAY_MINUTES,
                stopReason = "no_change_2_checks",
            )
        }
        if (burstStep >= MAX_BURST_STEPS) {
            return MicroSnapshotDecision(
                shouldScheduleNext = false,
                nextBurstStep = burstStep,
                nextConsecutiveNoChange = updatedNoChange,
                delayMinutes = STEP_DELAY_MINUTES,
                stopReason = "burst_completed",
            )
        }
        val nextRunTime = now.plusMinutes(STEP_DELAY_MINUTES)
        if (!isAllowedWindow(nextRunTime)) {
            return MicroSnapshotDecision(
                shouldScheduleNext = false,
                nextBurstStep = burstStep,
                nextConsecutiveNoChange = updatedNoChange,
                delayMinutes = STEP_DELAY_MINUTES,
                stopReason = "outside_allowed_window",
            )
        }
        return MicroSnapshotDecision(
            shouldScheduleNext = true,
            nextBurstStep = burstStep + 1,
            nextConsecutiveNoChange = updatedNoChange,
            delayMinutes = STEP_DELAY_MINUTES,
            stopReason = null,
        )
    }
}

/**
 * Внутридневные мягкие микро-снимки рейтинга (до 3 доп. проверок с шагом 12 минут),
 * когда обнаружено свежее изменение среднего балла в дневное учебное окно (08:00..21:00, Пн–Сб).
 */
class RatingMicroSnapshotWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val burstStep = inputData.getInt(KEY_BURST_STEP, 1)
            .coerceIn(1, RatingMicroSnapshotPolicy.MAX_BURST_STEPS)
        val consecutiveNoChange = inputData.getInt(KEY_CONSECUTIVE_NO_CHANGE, 0).coerceAtLeast(0)
        val subjectId = inputData.getLong(KEY_SUBJECT_ID, 0L)
        val nowMs = System.currentTimeMillis()
        val nowZdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), ZoneId.systemDefault())

        if (!RatingMicroSnapshotPolicy.isAllowedWindow(nowZdt)) {
            Log.d(TAG, "Skipped micro-snapshot step=$burstStep: outside allowed window")
            return Result.success()
        }

        if (isAntiFraudCooldownActive(nowMs)) {
            Log.d(TAG, "Skipped micro-snapshot step=$burstStep: anti-fraud cooldown active")
            return Result.success()
        }

        val sessionManager = runCatching { SessionManager(ctx) }.getOrNull()
            ?: return Result.success()
        if (!sessionManager.isLoggedIn) {
            Log.d(TAG, "Skipped micro-snapshot step=$burstStep: user not logged in")
            return Result.success()
        }
        val region = sessionManager.getActiveRegion()
        if (region.isGosuslugiProvider) {
            Log.d(TAG, "Skipped micro-snapshot step=$burstStep: rating unsupported for gosuslugi region")
            return Result.success()
        }
        val personGuid = sessionManager.cachedProfile?.contingentGuid?.trim().orEmpty()
        val classUnitId = sessionManager.classUnitId.takeIf { it > 0L }
            ?: sessionManager.cachedProfile?.classUnitId
            ?: 0L
        if (personGuid.isBlank() || classUnitId <= 0L) {
            Log.d(TAG, "Skipped micro-snapshot step=$burstStep: missing personId or classUnitId")
            return Result.success()
        }

        val currentRawToken = TokenUtils.normalizeRawToken(sessionManager.authToken)
        if (currentRawToken.isBlank()) {
            Log.d(TAG, "Skipped micro-snapshot step=$burstStep: missing auth token")
            return Result.success()
        }
        if (TokenUtils.isJwtExpired(currentRawToken)) {
            if (isAntiFraudCooldownActive(System.currentTimeMillis())) {
                Log.d(TAG, "Skipped micro-snapshot step=$burstStep: token expired during anti-fraud cooldown")
                return Result.success()
            }
            val refreshed = try {
                OAuthManager.refreshMeshOrCookieSession(
                    sessionManager = sessionManager,
                    failedToken = currentRawToken,
                    force = false,
                ).getOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (refreshed.isNullOrBlank()) {
                Log.d(TAG, "Skipped micro-snapshot step=$burstStep: background token refresh failed")
                return Result.success()
            }
        }

        return try {
            val prevYearEntries = ClassmateRatingDeltaStore
                .listSnapshots(ctx, RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL)
                .lastOrNull()?.entries.orEmpty()
            val prevMonthEntries = ClassmateRatingDeltaStore
                .listSnapshots(ctx, RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL)
                .lastOrNull()?.entries.orEmpty()

            val repository = MeshRepository(sessionManager)
            val ok = repository.refreshClassRatingNow(forceRefresh = true)
            if (!ok) {
                Log.d(TAG, "Micro-snapshot step=$burstStep: overall rating refresh returned false")
                return Result.success()
            }

            val afterYearEntries = ClassmateRatingDeltaStore
                .listSnapshots(ctx, RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL)
                .lastOrNull()?.entries.orEmpty()
            val afterMonthEntries = ClassmateRatingDeltaStore
                .listSnapshots(ctx, RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL)
                .lastOrNull()?.entries.orEmpty()

            var subjectChanged = false
            if (subjectId > 0L && !isAntiFraudCooldownActive(System.currentTimeMillis())) {
                val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(subjectId)
                val prevSubjEntries = ClassmateRatingDeltaStore
                    .listSnapshots(ctx, RatingDeltaPeriod.YEAR, subjKey)
                    .lastOrNull()?.entries.orEmpty()
                val subjectRanks = runCatching {
                    repository.fetchSubjectClassRank(subjectId = subjectId, forceRefresh = true)
                }.getOrDefault(emptyList())
                if (subjectRanks.isNotEmpty()) {
                    val updatedSubjSnaps = ClassmateRatingDeltaStore.recordSnapshot(
                        context = ctx,
                        period = RatingDeltaPeriod.YEAR,
                        subjectKey = subjKey,
                        ranks = subjectRanks,
                    )
                    val afterSubjEntries = updatedSubjSnaps.lastOrNull()?.entries.orEmpty()
                    subjectChanged = RatingMicroSnapshotPolicy.hasAnyAverageChanged(
                        previous = prevSubjEntries,
                        current = afterSubjEntries,
                    )
                }
            }

            val yearChanged = RatingMicroSnapshotPolicy.hasAnyAverageChanged(prevYearEntries, afterYearEntries)
            val monthChanged = RatingMicroSnapshotPolicy.hasAnyAverageChanged(prevMonthEntries, afterMonthEntries)
            val changedThisRun = yearChanged || monthChanged || subjectChanged

            val postNowMs = System.currentTimeMillis()
            val postNowZdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(postNowMs), ZoneId.systemDefault())
            val decision = RatingMicroSnapshotPolicy.nextDecision(
                burstStep = burstStep,
                consecutiveNoChange = consecutiveNoChange,
                changedThisRun = changedThisRun,
                now = postNowZdt,
                isAntiFraudBlocked = isAntiFraudCooldownActive(postNowMs),
            )

            if (decision.shouldScheduleNext) {
                enqueueNextStep(
                    context = ctx,
                    burstStep = decision.nextBurstStep,
                    consecutiveNoChange = decision.nextConsecutiveNoChange,
                    subjectId = subjectId,
                    delayMinutes = decision.delayMinutes,
                )
                Log.d(
                    TAG,
                    "Micro-snapshot step=$burstStep done (changed=$changedThisRun); scheduled step=${decision.nextBurstStep} in ${decision.delayMinutes}m",
                )
            } else {
                Log.d(
                    TAG,
                    "Micro-snapshot step=$burstStep finished burst (changed=$changedThisRun, reason=${decision.stopReason})",
                )
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "Micro-snapshot step=$burstStep failed: ${t.message}")
            Result.success()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "rating_micro_snapshot_burst"

        private const val TAG = "RatingMicroSnapshot"
        private const val KEY_BURST_STEP = "burst_step"
        private const val KEY_CONSECUTIVE_NO_CHANGE = "consecutive_no_change"
        private const val KEY_SUBJECT_ID = "subject_id"

        private fun isAntiFraudCooldownActive(nowMs: Long): Boolean =
            MeshAntiFraudGuard.isRateLimited(nowMs) || !MeshAntiFraudGuard.canAttemptCookieRefresh(nowMs)

        /**
         * Планирует серию до 3 мягких микро-снимков с шагом 12 минут, если текущее время
         * попадает в разрешённое окно (08:00..21:00, Пн–Сб, вне летних каникул) и нет
         * активного anti-fraud cooldown. Использует [ExistingWorkPolicy.KEEP], чтобы не
         * создавать дубликаты и не перегружать сервер.
         */
        fun scheduleBurstIfNeeded(
            context: Context,
            subjectId: Long? = null,
            nowMs: Long = System.currentTimeMillis(),
        ): Boolean {
            val nowZdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), ZoneId.systemDefault())
            if (!RatingMicroSnapshotPolicy.canStartBurst(nowZdt, isAntiFraudBlocked = isAntiFraudCooldownActive(nowMs))) {
                return false
            }
            val request = buildWorkRequest(
                burstStep = 1,
                consecutiveNoChange = 0,
                subjectId = subjectId ?: 0L,
                delayMinutes = RatingMicroSnapshotPolicy.STEP_DELAY_MINUTES,
            )
            return runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
                true
            }.getOrDefault(false)
        }

        private fun enqueueNextStep(
            context: Context,
            burstStep: Int,
            consecutiveNoChange: Int,
            subjectId: Long,
            delayMinutes: Long,
        ) {
            val request = buildWorkRequest(
                burstStep = burstStep,
                consecutiveNoChange = consecutiveNoChange,
                subjectId = subjectId,
                delayMinutes = delayMinutes,
            )
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
            }
        }

        private fun buildWorkRequest(
            burstStep: Int,
            consecutiveNoChange: Int,
            subjectId: Long,
            delayMinutes: Long,
        ) = OneTimeWorkRequestBuilder<RatingMicroSnapshotWorker>()
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                Data.Builder()
                    .putInt(KEY_BURST_STEP, burstStep)
                    .putInt(KEY_CONSECUTIVE_NO_CHANGE, consecutiveNoChange)
                    .putLong(KEY_SUBJECT_ID, subjectId)
                    .build()
            )
            .build()
    }
}

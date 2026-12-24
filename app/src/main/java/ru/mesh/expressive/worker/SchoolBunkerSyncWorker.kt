package ru.mesh.expressive.worker

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.CorePeriodItemDTO
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.PeriodScheduleItemDTO
import ru.mesh.expressive.data.repository.MeshRepository
import ru.mesh.expressive.util.MoskvenokQrScheduleStore
import ru.mesh.expressive.util.MoskvenokQrSchoolGate
import ru.mesh.expressive.util.SchoolGateDecision
import java.util.concurrent.TimeUnit

/**
 * #1 Офлайн-режим «Школьный бункер»: утренняя фоновая синхронизация полного снимка
 * (расписание, ДЗ, оценки, меню, рейтинг + QR «Москвёнка») перед 1-м уроком.
 *
 * Строго соблюдает [MoskvenokQrSchoolGate.isSchoolRefreshAllowed]:
 * Пн–Пт, БЕЗ выходных, лета и каникул, только в школьное окно.
 */
class SchoolBunkerSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val now = System.currentTimeMillis()

        if (!manual) {
            val settings = VibeAdvancedSettingsStore.load(ctx)
            val decision = MoskvenokQrScheduleStore.evaluateSchoolGateNow(
                context = ctx,
                nowMs = now,
                settings = settings,
            )
            if (!decision.allowed) {
                Log.d(TAG, "Skipped school bunker sync: ${decision.reason}")
                return Result.success()
            }
        }

        val sessionManager = SessionManager(ctx)
        if (!sessionManager.isLoggedIn) {
            Log.d(TAG, "Skipped school bunker sync: user not logged in")
            return Result.success()
        }

        return try {
            val repository = MeshRepository(sessionManager)
            val synced = repository.syncSchoolBunkerSnapshot(ctx)
            if (synced) {
                Log.d(TAG, "School bunker snapshot synced successfully")
                Result.success()
            } else if (!manual && runAttemptCount < MAX_WORK_RETRIES) {
                val stillAllowed = MoskvenokQrScheduleStore.evaluateSchoolGateNow(
                    context = ctx,
                    nowMs = System.currentTimeMillis(),
                ).allowed
                if (stillAllowed) Result.retry() else Result.success()
            } else {
                Result.success()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "School bunker sync failed: ${t.message}")
            if (!manual && runAttemptCount < MAX_WORK_RETRIES) {
                val stillAllowed = MoskvenokQrScheduleStore.evaluateSchoolGateNow(
                    context = ctx,
                    nowMs = System.currentTimeMillis(),
                ).allowed
                if (stillAllowed) Result.retry() else Result.success()
            } else {
                Result.success()
            }
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "school_bunker_morning_sync"

        private const val TAG = "SchoolBunkerSync"
        private const val KEY_MANUAL = "manual"
        private const val MAX_WORK_RETRIES = 3
        private const val RETRY_BACKOFF_SECONDS = 60L

        /**
         * Pure JVM-testable wrapper around [MoskvenokQrSchoolGate.isSchoolRefreshAllowed]
         * used to verify that morning bunker sync obeys Mon–Fri / no-summer / no-vacation / school-hours gate.
         */
        fun isSyncAllowed(
            nowMs: Long,
            todayLessons: List<LessonScheduleItem>,
            vacations: List<PeriodScheduleItemDTO>,
            settings: VibeAdvancedSettings,
            corePeriods: List<CorePeriodItemDTO> = emptyList(),
        ): SchoolGateDecision = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = nowMs,
            todayLessons = todayLessons,
            vacations = vacations,
            settings = settings,
            corePeriods = corePeriods,
        )

        fun enqueue(
            context: Context,
            manual: Boolean = false,
        ) {
            val request = OneTimeWorkRequestBuilder<SchoolBunkerSyncWorker>()
                .setInputData(
                    Data.Builder()
                        .putBoolean(KEY_MANUAL, manual)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
            val policy = if (manual) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, policy, request)
        }
    }
}

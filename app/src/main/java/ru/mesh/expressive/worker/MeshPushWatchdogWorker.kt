package ru.mesh.expressive.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.util.MarksNotificationManager
import java.util.concurrent.TimeUnit

/**
 * 15-минутный WorkManager-watchdog для фонового мониторинга МЭШ.
 * Работает в паре с быстрым AlarmManager (2–5 мин днём): если OEM Doze
 * (например, Samsung One UI) сбросит точный будильник, этот worker проснётся,
 * проверит ленту МЭШ и автоматически перезапустит цепочку точных будильников.
 */
class MeshPushWatchdogWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val appCtx = applicationContext
        val sessionManager = SessionManager(appCtx)
        if (!sessionManager.marksNotifyEnabled) {
            MarksNotificationManager.cancelPeriodicSync(appCtx)
            return Result.success()
        }

        runCatching {
            MarksNotificationManager.pollNotificationsSearch(appCtx, sessionManager)
        }
        runCatching {
            MarksNotificationManager.scheduleExactAlarmOnly(appCtx, sessionManager)
        }
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "mesh_push_watchdog_periodic"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<MeshPushWatchdogWorker>(
                15L,
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()
            runCatching {
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }
        }

        fun cancel(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
            }
        }
    }
}

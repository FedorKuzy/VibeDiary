package ru.mesh.expressive.service

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.util.MarksNotificationManager

class MarksSyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val sessionManager = runCatching { SessionManager(appCtx) }.getOrNull() ?: return

        val action = intent?.action
        val isLifecycleRearm = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)

        if (!sessionManager.marksNotifyEnabled) {
            if (isLifecycleRearm) {
                runCatching { MarksNotificationManager.cancelPeriodicSync(appCtx) }
            }
            return
        }

        if (isLifecycleRearm) {
            runCatching {
                MarksNotificationManager.ensureChannels(appCtx)
                MarksNotificationManager.schedulePeriodicSync(appCtx, sessionManager)
            }
        }

        if (sessionManager.authToken.isNullOrBlank() || sessionManager.studentId <= 0L) {
            return
        }

        val pendingResult = goAsync()
        try {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    // BroadcastReceiver goAsync() has a 10s ANR window; cap network poll at 8s.
                    withTimeoutOrNull(BROADCAST_POLL_TIMEOUT_MS) {
                        runCatching {
                            MarksNotificationManager.pollNotificationsSearch(appCtx, sessionManager)
                        }
                    }
                } finally {
                    runCatching {
                        if (isLifecycleRearm) {
                            MarksNotificationManager.schedulePeriodicSync(appCtx, sessionManager)
                        } else {
                            MarksNotificationManager.scheduleExactAlarmOnly(appCtx, sessionManager)
                        }
                    }
                    runCatching { pendingResult.finish() }
                }
            }
        } catch (_: Throwable) {
            runCatching { pendingResult.finish() }
        }
    }

    companion object {
        private const val BROADCAST_POLL_TIMEOUT_MS = 8_000L
    }
}

package ru.mesh.expressive.service

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.util.MarksNotificationManager

class MarksSyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val sessionManager = SessionManager(appCtx)
        if (!sessionManager.marksNotifyEnabled) return

        val action = intent?.action
        val isLifecycleRearm = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)

        if (isLifecycleRearm) {
            runCatching {
                MarksNotificationManager.ensureChannels(appCtx)
                MarksNotificationManager.schedulePeriodicSync(appCtx, sessionManager)
            }
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                runCatching {
                    MarksNotificationManager.pollNotificationsSearch(appCtx, sessionManager)
                }
            } finally {
                runCatching {
                    MarksNotificationManager.schedulePeriodicSync(appCtx, sessionManager)
                }
                pendingResult.finish()
            }
        }
    }
}

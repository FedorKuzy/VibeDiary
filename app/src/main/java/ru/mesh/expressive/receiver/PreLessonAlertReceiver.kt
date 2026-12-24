package ru.mesh.expressive.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ru.mesh.expressive.util.PreLessonAlertManager

/**
 * BroadcastReceiver для напоминаний за 5 минут до урока (AlarmManager, ~0% батареи).
 */
class PreLessonAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != PreLessonAlertManager.ACTION_PRE_LESSON_ALERT) return
        val title = intent.getStringExtra(PreLessonAlertManager.EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: return
        val body = intent.getStringExtra(PreLessonAlertManager.EXTRA_BODY).orEmpty()
        val notifId = intent.getIntExtra(PreLessonAlertManager.EXTRA_NOTIF_ID, 41200)
        PreLessonAlertManager.showNotification(
            context = context,
            title = title,
            body = body,
            notificationId = notifId
        )
    }
}

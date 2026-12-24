package ru.mesh.expressive.receiver

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.util.MealsCycleStore
import ru.mesh.expressive.util.MealsSmartAnalyzer
import java.time.LocalDate

/**
 * BroadcastReceiver для умных уведомлений «Завтрак сегодня» (10:00) и «Обед сегодня» (13:00).
 * Показывает сгруппированные паттерны блюд по умолчанию или полный список, затем перепланирует следующий день.
 */
class MealsNotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val config = MealsSmartAnalyzer.loadNotificationConfig(appCtx)
        if (!config.enabled) return

        val mealType = when (intent?.action) {
            MealsSmartAnalyzer.ACTION_BREAKFAST_ALERT -> MealsSmartAnalyzer.MEAL_TYPE_BREAKFAST
            MealsSmartAnalyzer.ACTION_LUNCH_ALERT -> MealsSmartAnalyzer.MEAL_TYPE_LUNCH
            else -> intent?.getStringExtra(MealsSmartAnalyzer.EXTRA_MEAL_TYPE)
                ?: MealsSmartAnalyzer.MEAL_TYPE_BREAKFAST
        }

        // Перепланируем следующее срабатывание (завтра или в понедельник)
        MealsSmartAnalyzer.schedule(appCtx, config)

        if (!hasNotificationPermission(appCtx)) return
        ensureChannel(appCtx)

        val todayIso = LocalDate.now().toString()
        val history = MealsCycleStore.loadHistory(appCtx)
        val cachedToday = history[todayIso]
        val predicted = if (cachedToday == null || cachedToday.isEmpty) {
            val cycle = MealsCycleStore.detectCyclePeriodDays(appCtx, history)
            MealsCycleStore.predictMenuForDate(history, todayIso, cycle)
        } else {
            null
        }

        val isBreakfast = mealType == MealsSmartAnalyzer.MEAL_TYPE_BREAKFAST
        val dishes = if (isBreakfast) {
            cachedToday?.breakfast?.takeIf { it.isNotEmpty() } ?: predicted?.breakfast.orEmpty()
        } else {
            cachedToday?.lunch?.takeIf { it.isNotEmpty() } ?: predicted?.lunch.orEmpty()
        }

        val title = if (isBreakfast) "Завтрак сегодня" else "Обед сегодня"
        val isPredicted = cachedToday == null || (isBreakfast && cachedToday.breakfast.isEmpty()) || (!isBreakfast && cachedToday.lunch.isEmpty())

        val bodyText = buildNotificationBody(
            dishes = dishes,
            useSmartPatterns = config.useSmartPatterns,
            isPredicted = isPredicted && dishes.isNotEmpty(),
            cycleDays = predicted?.cycleDays ?: MealsCycleStore.DEFAULT_CYCLE_DAYS,
        )

        val openIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            appCtx,
            if (isBreakfast) NOTIF_ID_BREAKFAST else NOTIF_ID_LUNCH,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(bodyText.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(appCtx).notify(
                if (isBreakfast) NOTIF_ID_BREAKFAST else NOTIF_ID_LUNCH,
                notification,
            )
        }
    }

    private fun buildNotificationBody(
        dishes: List<String>,
        useSmartPatterns: Boolean,
        isPredicted: Boolean,
        cycleDays: Int,
    ): String {
        if (dishes.isEmpty()) {
            return "Откройте «Завтрак и обед», чтобы обновить меню на сегодня"
        }
        val prefix = if (isPredicted) "Прогноз ($cycleDays-дн. цикл): " else ""
        return if (useSmartPatterns) {
            val grouped = MealsSmartAnalyzer.groupMealDishes(dishes)
            val formatted = MealsSmartAnalyzer.formatGroupedSummary(grouped, includeBase = true)
            "$prefix$formatted"
        } else {
            "$prefix${dishes.joinToString(", ")}"
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Завтрак и обед",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Умные уведомления о меню завтрака и обеда"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        const val CHANNEL_ID = "meals_smart_alerts"
        private const val NOTIF_ID_BREAKFAST = 48211
        private const val NOTIF_ID_LUNCH = 48212
    }
}

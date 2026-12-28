package ru.mesh.expressive.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.ui.widgets.WidgetUpdateManager
import ru.mesh.expressive.util.MarksNotificationManager
import java.util.concurrent.Executors

/**
 * Шина мгновенной синхронизации: уведомляет открытый UI (ViewModel),
 * что фоновый опрос или перехват пуша официального МЭШ обнаружил новые оценки.
 */
object MarksLiveSyncBus {
    private val _events = MutableSharedFlow<Long>(extraBufferCapacity = 8)
    val events: SharedFlow<Long> = _events.asSharedFlow()

    fun notifyMarksUpdated() {
        _events.tryEmit(System.currentTimeMillis())
    }
}

data class ParsedOfficialMeshPush(
    val title: String,
    val text: String,
    val detectedMark: Int?,
    val isMarkRelated: Boolean
)

/**
 * Системный NotificationListenerService, который мгновенно реагирует на пуш-уведомления
 * официального приложения «Дневник МЭШ» и тут же запускает прямую синхронизацию
 * оценок через API МЭШ (с обходом паузы опроса) + обновляет открытый экран и виджеты.
 */
class MeshPushInterceptorService : NotificationListenerService() {

    private val ioExecutor = Executors.newSingleThreadExecutor()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (!isOfficialMeshPackage(pkg, packageName)) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ).orEmpty().trim()

        val parsed = parseOfficialPushSummary(title, text) ?: return
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastTriggeredMs < 2_500L) return
        lastTriggeredMs = nowMs

        saveLastIntercept(applicationContext, "${parsed.title}: ${parsed.text}".take(140))

        ioExecutor.execute {
            runCatching {
                val sm = SessionManager(applicationContext)
                if (sm.isLoggedIn && sm.authToken != "DEMO_TOKEN") {
                    MarksNotificationManager.pollNotificationsSearch(
                        context = applicationContext,
                        sessionManager = sm,
                        forceBypassGap = true
                    )
                    MarksLiveSyncBus.notifyMarksUpdated()
                    WidgetUpdateManager.triggerAsyncUpdate(applicationContext)
                }
            }
        }
    }

    companion object {
        private const val PREFS = "vibe_mesh_push_interceptor"
        private const val KEY_LAST_SUMMARY = "last_summary"
        private const val KEY_LAST_MS = "last_ms"

        @Volatile
        private var lastTriggeredMs: Long = 0L

        private val KNOWN_OFFICIAL_PACKAGES = setOf(
            "ru.mes.dnevnik",
            "ru.mos.dnevnik",
            "ru.mos.school",
            "ru.mos.dnevnik.mobile",
            "ru.mos.mes",
            "ru.mos.school.mobile",
            "ru.mes.dnevnik.student",
            "ru.mes.dnevnik.parent"
        )

        private val MARK_REGEX = Regex("""(?<!\d)([2-5])(?!\d)""")

        fun isOfficialMeshPackage(pkg: String, selfPkg: String): Boolean {
            val clean = pkg.trim().lowercase()
            if (clean.isEmpty() || clean == selfPkg.lowercase()) return false
            if (clean in KNOWN_OFFICIAL_PACKAGES) return true
            return clean.startsWith("ru.mes.") ||
                clean.startsWith("ru.mos.dnevnik") ||
                clean.startsWith("ru.mos.school") ||
                clean.contains("dnevnik.mes")
        }

        fun parseOfficialPushSummary(title: String, text: String): ParsedOfficialMeshPush? {
            val t = title.trim()
            val body = text.trim()
            if (t.isEmpty() && body.isEmpty()) return null
            val combined = "$t $body".lowercase()
            val isMark = combined.contains("оценк") ||
                combined.contains("балл") ||
                combined.contains("отметк") ||
                combined.contains("итогов") ||
                combined.contains("аттест") ||
                combined.contains("исправ") ||
                combined.contains("точк")
            val isRelevant = isMark ||
                combined.contains("домашн") ||
                combined.contains("дз") ||
                combined.contains("урок") ||
                combined.contains("расписан") ||
                combined.contains("мэш") ||
                combined.contains("дневник")
            if (!isRelevant) return null
            val mark = if (isMark) MARK_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull() else null
            return ParsedOfficialMeshPush(
                title = t.ifEmpty { "МЭШ" },
                text = body,
                detectedMark = mark,
                isMarkRelated = isMark
            )
        }

        fun isListenerEnabled(context: Context): Boolean {
            val cn = ComponentName(context, MeshPushInterceptorService::class.java)
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            return flat.split(':').any { entry ->
                ComponentName.unflattenFromString(entry) == cn
            }
        }

        fun openListenerSettings(context: Context) {
            runCatching {
                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        }

        fun getLastInterceptSummary(context: Context): String? {
            return context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LAST_SUMMARY, null)
                ?.takeIf { it.isNotBlank() }
        }

        private fun saveLastIntercept(context: Context, summary: String) {
            context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_SUMMARY, summary)
                .putLong(KEY_LAST_MS, System.currentTimeMillis())
                .apply()
        }
    }
}

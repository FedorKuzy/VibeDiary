package ru.mesh.expressive.service

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.ui.viewmodel.MainTab
import ru.mesh.expressive.ui.widgets.WidgetExtras
import java.time.LocalDate
import java.time.LocalTime

data class NextLessonTilePresentation(
    val isActive: Boolean,
    val label: String,
    val subtitle: String
)

/**
 * Quick Settings Tile («Следующий урок») showing ongoing lesson or upcoming break
 * from locally cached schedule without network calls or extra permissions.
 */
class NextLessonTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTile()
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(WidgetExtras.EXTRA_TARGET_TAB, MainTab.SCHEDULE.name)
            putExtra("open_tab", MainTab.SCHEDULE.name)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            REQUEST_CODE_OPEN_SCHEDULE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val sessionManager = SessionManager(applicationContext)
        val todayStr = LocalDate.now().toString()
        val lessons = sessionManager.cachedWeekSchedule?.get(todayStr)?.takeIf { it.isNotEmpty() }
            ?: sessionManager.cachedScheduleToday.orEmpty()

        val presentation = computeTilePresentation(lessons)
        tile.state = if (presentation.isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = presentation.label
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = presentation.subtitle
        }
        tile.contentDescription = "${presentation.label}. ${presentation.subtitle}"
        tile.icon = Icon.createWithResource(applicationContext, R.drawable.ic_notification_small)
        tile.updateTile()
    }

    companion object {
        private const val REQUEST_CODE_OPEN_SCHEDULE = 4410

        internal fun computeTilePresentation(
            rawLessons: List<LessonScheduleItem>,
            nowTime: LocalTime = LocalTime.now()
        ): NextLessonTilePresentation {
            val liveStatus = LessonLiveService.computeActiveLessonStatusFromLessons(
                rawLessons = rawLessons,
                nowTime = nowTime
            )
            if (liveStatus != null) {
                val conciseLabel = if (liveStatus.title.startsWith("Перемена • след. ")) {
                    "След.: ${liveStatus.title.removePrefix("Перемена • след. ")}"
                } else {
                    liveStatus.title
                }
                return NextLessonTilePresentation(
                    isActive = true,
                    label = conciseLabel,
                    subtitle = liveStatus.subtitle
                )
            }

            val validLessons = rawLessons
                .filter { !it.isCanceled && it.startTime.isNotBlank() && it.endTime.isNotBlank() }
                .sortedBy { it.startTime }

            if (validLessons.isEmpty()) {
                return NextLessonTilePresentation(
                    isActive = false,
                    label = "Следующий урок",
                    subtitle = "Нет уроков"
                )
            }

            val nowSec = nowTime.toSecondOfDay()
            val upcomingLater = validLessons.firstOrNull { lesson ->
                val start = runCatching { LocalTime.parse(lesson.startTime.trim().take(5)) }.getOrNull()
                start != null && start.toSecondOfDay() > nowSec
            }

            return if (upcomingLater != null) {
                val roomSuffix = upcomingLater.room.takeIf { it.isNotBlank() && it != "—" }
                    ?.let { " • каб. $it" }
                    .orEmpty()
                NextLessonTilePresentation(
                    isActive = false,
                    label = upcomingLater.subject.ifBlank { "Следующий урок" },
                    subtitle = "В ${upcomingLater.startTime.trim().take(5)}$roomSuffix"
                )
            } else {
                NextLessonTilePresentation(
                    isActive = false,
                    label = "Следующий урок",
                    subtitle = "Уроки окончены"
                )
            }
        }
    }
}

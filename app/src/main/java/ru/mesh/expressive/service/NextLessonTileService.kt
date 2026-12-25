package ru.mesh.expressive.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.LessonScheduleItem
import java.time.LocalTime

object NextLessonTileHelper {

    data class TileLessonLabel(
        val title: String,
        val subtitle: String,
        val isActive: Boolean
    )

    fun resolveTileLabel(
        todayLessons: List<LessonScheduleItem>,
        now: LocalTime = LocalTime.now()
    ): TileLessonLabel {
        val active = todayLessons
            .filter { !it.isCanceled && it.subject.isNotBlank() && it.startTime.isNotBlank() }
            .sortedBy { it.startTime }
        if (active.isEmpty()) {
            return TileLessonLabel(title = "Нет уроков", subtitle = "Выходной / пусто", isActive = false)
        }
        val nowMin = now.hour * 60 + now.minute
        fun parseMin(s: String): Int? {
            val parts = s.trim().split(":")
            val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
            val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
            return h * 60 + m
        }

        val currentOrNext = active.firstOrNull { lesson ->
            val endMin = parseMin(lesson.endTime) ?: ((parseMin(lesson.startTime) ?: 0) + 45)
            nowMin < endMin
        } ?: return TileLessonLabel(title = "Уроки окончены", subtitle = "Отдыхай!", isActive = false)

        val stMin = parseMin(currentOrNext.startTime) ?: 0
        val inProgress = nowMin >= stMin
        val roomPart = currentOrNext.room.trim().takeIf { it.isNotBlank() }?.let { "к.$it" }.orEmpty()
        val timePart = if (inProgress) "до ${currentOrNext.endTime}" else "в ${currentOrNext.startTime}"
        val sub = listOf(roomPart, timePart).filter { it.isNotBlank() }.joinToString(" • ")
        return TileLessonLabel(
            title = currentOrNext.subject.trim().take(18),
            subtitle = sub.ifBlank { "Расписание" },
            isActive = true
        )
    }
}

/**
 * Плитка быстрых настроек Android «Следующий урок + кабинет»:
 * свайпнул шторку — и сразу видишь предмет, кабинет и время без открытия приложения.
 */
class NextLessonTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "SCHEDULE")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                7790,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val session = SessionManager(applicationContext)
        val info = NextLessonTileHelper.resolveTileLabel(session.cachedScheduleToday.orEmpty())
        tile.label = info.title
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = info.subtitle
        }
        tile.state = if (info.isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}

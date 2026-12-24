package ru.mesh.expressive.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.time.LocalDate
import java.time.LocalTime

class WidgetSnapshotTest {

    @Test
    fun `computeWidgetSnapshot switches to tomorrow after today's last lesson ends`() {
        val today = LocalDate.of(2026, 12, 1)
        val tomorrow = today.plusDays(1)
        val todayLessons = listOf(
            LessonScheduleItem(lessonNumber = 1, subject = "Математика", startTime = "08:30", endTime = "09:15")
        )
        val tomorrowLessons = listOf(
            LessonScheduleItem(lessonNumber = 1, subject = "Биология", startTime = "08:30", endTime = "09:15", room = "108")
        )
        val summaries = listOf(
            SubjectSummary(
                subject = "Математика",
                marks = listOf(MarkItem(value = 5, rawValue = "5"), MarkItem(value = 4, rawValue = "4"))
            )
        )
        val homeworks = listOf(
            HomeworkItem(subject = "Биология", isDone = false, targetDate = tomorrow.toString()),
            HomeworkItem(subject = "История", isDone = true, targetDate = tomorrow.toString())
        )

        val snap = MeshScheduleWidgetProvider.computeWidgetSnapshot(
            todayLessons = todayLessons,
            tomorrowLessons = tomorrowLessons,
            weekSchedule = emptyMap(),
            summaries = summaries,
            homeworks = homeworks,
            showWeightedGpa = true,
            nowDate = today,
            nowTime = LocalTime.of(16, 0)
        )

        assertEquals("Завтра", snap.dayLabel)
        assertEquals(1, snap.rows.size)
        assertEquals("Биология", snap.rows[0].subject)
        assertTrue(snap.statsBadge.contains("4.50"))
        assertTrue(snap.statsBadge.contains("ДЗ 1"))
    }
}

package ru.mesh.expressive.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary

class ScheduleExportAndForecastTest {

    @Test
    fun `formatScheduleAsText includes canceled replaced homework and branding`() {
        val lessons = listOf(
            LessonScheduleItem(
                lessonNumber = 1,
                subject = "Алгебра",
                startTime = "08:30",
                endTime = "09:15",
                room = "204",
                homework = "№125, №126"
            ),
            LessonScheduleItem(
                lessonNumber = 2,
                subject = "История",
                startTime = "09:25",
                endTime = "10:10",
                isCanceled = true
            ),
            LessonScheduleItem(
                lessonNumber = 3,
                subject = "Физика",
                startTime = "10:25",
                endTime = "11:10",
                isReplaced = true,
                room = "301"
            )
        )

        val formatted = ScheduleExportHelper.formatScheduleAsText("2026-12-01", "Вторник, 1 декабря", lessons)
        assertTrue(formatted.contains("1. 08:30–09:15 Алгебра (каб. 204)"))
        assertTrue(formatted.contains("ДЗ: №125, №126"))
        assertTrue(formatted.contains("История (ОТМЕНЁН)"))
        assertTrue(formatted.contains("Физика (ЗАМЕНА, каб. 301)"))
        assertTrue(formatted.contains("VibeДневник"))
        assertTrue(!formatted.contains("Vibecode by Fedor"))
    }

    @Test
    fun `computeLessonEpochMillis parses date and time`() {
        val start = ScheduleExportHelper.computeLessonEpochMillis("2026-12-01", "08:30")
        val end = ScheduleExportHelper.computeLessonEpochMillis("2026-12-01", "09:15")
        assertNotNull(start)
        assertNotNull(end)
        assertEquals(45L * 60L * 1000L, end!! - start!!)
    }

    @Test
    fun `computeForecastSummary counts predicted grades and borderline gap`() {
        val subjects = listOf(
            SubjectSummary(
                subject = "Математика",
                marks = listOf(
                    MarkItem(value = 5, rawValue = "5"),
                    MarkItem(value = 4, rawValue = "4"),
                    MarkItem(value = 5, rawValue = "5")
                ) // avg 4.67 -> 5
            ),
            SubjectSummary(
                subject = "Физика",
                marks = listOf(
                    MarkItem(value = 5, rawValue = "5"),
                    MarkItem(value = 4, rawValue = "4")
                ) // avg 4.50 -> 4, borderline to 5 (+0.10, needs 1 five -> 14/3=4.67)
            ),
            SubjectSummary(
                subject = "Химия",
                averageMark = 3.50,
                finalMark = "4",
                marks = listOf(MarkItem(value = 3, rawValue = "3"), MarkItem(value = 4, rawValue = "4"))
            )
        )

        val summary = GradeForecastHelper.computeForecastSummary(subjects, showWeightedGpa = true)
        assertEquals(1, summary.count5)
        assertEquals(2, summary.count4)
        assertEquals(0, summary.count3)
        assertEquals(1, summary.borderlineCount)

        val physics = summary.entries.first { it.subject == "Физика" }
        assertTrue(physics.isBorderline)
        assertEquals(1, physics.fivesToNextGrade)
    }
}

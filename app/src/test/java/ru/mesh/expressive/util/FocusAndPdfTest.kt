package ru.mesh.expressive.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.HomeworkItem

class FocusAndPdfTest {

    @Test
    fun `buildEveningStudyQueue prioritizes tomorrow and CDZ items`() {
        val tomorrow = "2026-12-01"
        val items = listOf(
            HomeworkItem(id = "1", subject = "История", isDone = false, targetDate = "2026-12-03", description = "Чтение"),
            HomeworkItem(id = "2", subject = "Физика", isDone = false, targetDate = tomorrow, hasDigitalTest = true, description = "ЦДЗ"),
            HomeworkItem(id = "3", subject = "Литература", isDone = true, targetDate = tomorrow, description = "Сделано"),
            HomeworkItem(id = "4", subject = "Алгебра", isDone = false, targetDate = tomorrow, description = "№123")
        )

        val queue = FocusTimerManager.buildEveningStudyQueue(items, tomorrow)
        assertEquals(3, queue.size)
        assertEquals("Физика", queue[0].homework.subject)
        assertTrue(queue[0].priorityLabel.contains("ЦДЗ"))
        assertEquals("Алгебра", queue[1].homework.subject)
        assertEquals("История", queue[2].homework.subject)
    }

    @Test
    fun `formatClock and computeScaledDimensions handle edge cases cleanly`() {
        assertEquals("25:00", FocusTimerManager.formatClock(1500))
        assertEquals("00:05", FocusTimerManager.formatClock(5))
        assertEquals("00:00", FocusTimerManager.formatClock(-3))

        val (w, h) = PdfHomeworkBuilder.computeScaledDimensions(4000, 3000, 1000)
        assertEquals(1000, w)
        assertEquals(750, h)

        val (w2, h2) = PdfHomeworkBuilder.computeScaledDimensions(800, 600, 1200)
        assertEquals(800, w2)
        assertEquals(600, h2)
    }
}

package ru.mesh.expressive.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.LessonScheduleItem

class ScheduleChangeDetectorTest {

    @Test
    fun `empty old schedule produces no notifications`() {
        val fresh = listOf(
            LessonScheduleItem(id = "1", lessonNumber = 1, subject = "Математика", room = "201", startTime = "08:30")
        )
        val events = ScheduleChangeDetector.detectScheduleChanges(emptyList(), fresh, "Сегодня", "2026-12-01")
        assertTrue(events.isEmpty())
    }

    @Test
    fun `detects canceled replaced room change and added lessons`() {
        val oldLessons = listOf(
            LessonScheduleItem(id = "l1", lessonNumber = 1, subject = "Алгебра", room = "101", startTime = "08:30"),
            LessonScheduleItem(id = "l2", lessonNumber = 2, subject = "Физика", room = "202", startTime = "09:25"),
            LessonScheduleItem(id = "l3", lessonNumber = 3, subject = "История", room = "303", startTime = "10:25")
        )
        val newLessons = listOf(
            LessonScheduleItem(id = "l1", lessonNumber = 1, subject = "Алгебра", room = "101", isCanceled = true),
            LessonScheduleItem(id = "l2_new", lessonNumber = 2, subject = "Химия", room = "202", isReplaced = true),
            LessonScheduleItem(id = "l3", lessonNumber = 3, subject = "История", room = "315"),
            LessonScheduleItem(id = "l4", lessonNumber = 4, subject = "Литература", room = "401", startTime = "11:20")
        )

        val events = ScheduleChangeDetector.detectScheduleChanges(oldLessons, newLessons, "Сегодня", "2026-12-01")
        assertEquals(4, events.size)
        assertEquals(ScheduleChangeKind.CANCELED, events[0].kind)
        assertEquals(ScheduleChangeKind.SUBJECT_REPLACED, events[1].kind)
        assertTrue(events[1].body.contains("Физика → Химия"))
        assertEquals(ScheduleChangeKind.ROOM_CHANGED, events[2].kind)
        assertTrue(events[2].body.contains("303 → 315"))
        assertEquals(ScheduleChangeKind.ADDED, events[3].kind)
        assertTrue(events[3].body.contains("Литература"))
    }
}

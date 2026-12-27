package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.feature.marks.MarkSniperHelper
import ru.mesh.expressive.feature.marks.MarkSniperKind
import ru.mesh.expressive.util.IcsCalendarExporter

class Vibe56FeaturesTest {

    @Test
    fun `mark sniper computes exact fives needed for upgrade`() {
        val marks = listOf(
            MarkItem(id = "1", subject = "Алгебра", value = 4, rawValue = "4", weight = 1.0),
            MarkItem(id = "2", subject = "Алгебра", value = 5, rawValue = "5", weight = 1.0)
        )
        // avg = 4.50, target = 4.60 -> needs 1 five: (9 + 5)/3 = 4.67 >= 4.60
        val badge = MarkSniperHelper.compute(marks, showWeighted = true, limit5 = 4.60)
        assertNotNull(badge)
        assertEquals(MarkSniperKind.UPGRADE_CLOSE, badge!!.kind)
        assertEquals("+1×5 → 5", badge.text)
    }

    @Test
    fun `mark sniper detects risk of drop from one four when barely above limit5`() {
        val marks = listOf(
            MarkItem(id = "1", subject = "Физика", value = 5, rawValue = "5", weight = 2.0),
            MarkItem(id = "2", subject = "Физика", value = 4, rawValue = "4", weight = 1.0)
        )
        // sum = 14, w = 3 -> avg = 4.67; after one 4: 18/4 = 4.50 < 4.60 -> RISK_DROP
        val badge = MarkSniperHelper.compute(marks, showWeighted = true, limit5 = 4.60)
        assertNotNull(badge)
        assertEquals(MarkSniperKind.RISK_DROP, badge!!.kind)
        assertEquals("Риск: −1×4", badge.text)
    }

    @Test
    fun `mark sniper detects safe margin when well above limit5`() {
        val marks = listOf(
            MarkItem(id = "1", subject = "История", value = 5, rawValue = "5", weight = 3.0),
            MarkItem(id = "2", subject = "История", value = 5, rawValue = "5", weight = 2.0)
        )
        // sum = 25, w = 5 -> avg = 5.0; after 3 fours: 37/8 = 4.625 >= 4.60
        val badge = MarkSniperHelper.compute(marks, showWeighted = true, limit5 = 4.60)
        assertNotNull(badge)
        assertEquals(MarkSniperKind.SAFE_MARGIN, badge!!.kind)
        assertEquals("Запас: 3×4", badge.text)
    }

    @Test
    fun `ics exporter builds valid RFC5545 calendar with events`() {
        val schedule = mapOf(
            "2026-12-25" to listOf(
                LessonScheduleItem(
                    lessonNumber = 1,
                    startTime = "08:30",
                    endTime = "09:15",
                    subject = "Алгебра",
                    room = "204",
                    teacherName = "Иванова Мария Петровна",
                    homework = "№12, 14"
                )
            )
        )
        val ics = IcsCalendarExporter.buildIcsContent(schedule)
        assertTrue(ics.contains("BEGIN:VCALENDAR"))
        assertTrue(ics.contains("BEGIN:VEVENT"))
        assertTrue(ics.contains("DTSTART:20261225T083000"))
        assertTrue(ics.contains("DTEND:20261225T091500"))
        assertTrue(ics.contains("SUMMARY:Алгебра"))
        assertTrue(ics.contains("LOCATION:каб. 204"))
        assertTrue(ics.contains("END:VCALENDAR"))
    }

    @Test
    fun `double lesson merger merges consecutive same subject and room`() {
        val lessons = listOf(
            LessonScheduleItem(lessonNumber = 1, startTime = "08:30", endTime = "09:15", subject = "Физика", room = "304", homework = "§12"),
            LessonScheduleItem(lessonNumber = 2, startTime = "09:25", endTime = "10:10", subject = "Физика", room = "304", homework = "Лабораторная"),
            LessonScheduleItem(lessonNumber = 3, startTime = "10:25", endTime = "11:10", subject = "История", room = "108")
        )
        val merged = IcsCalendarExporter.mergeConsecutiveSameLessons(lessons)
        assertEquals(2, merged.size)
        assertEquals("Физика", merged[0].subject)
        assertTrue(merged[0].isMergedPair)
        assertEquals(2, merged[0].mergedLessons?.size)
        assertEquals("08:30", merged[0].startTime)
        assertEquals("10:10", merged[0].endTime)
        assertEquals("§12 • Лабораторная", merged[0].homework)
        assertEquals("История", merged[1].subject)
    }
}

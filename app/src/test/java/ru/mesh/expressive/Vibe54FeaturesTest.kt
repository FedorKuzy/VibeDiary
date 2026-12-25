package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.FriendLessonEntry
import ru.mesh.expressive.data.local.FriendScheduleProfile
import ru.mesh.expressive.data.local.FriendScheduleStore
import ru.mesh.expressive.data.local.MarkSpoilerScope
import ru.mesh.expressive.data.local.MarkSpoilerState
import ru.mesh.expressive.data.local.MarkSpoilerStore
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.CardRarity
import ru.mesh.expressive.feature.marks.VibeWrappedEngine
import java.time.LocalDate

class Vibe54FeaturesTest {

    @Test
    fun `wrapped engine classifies rarity and builds anonymized share text`() {
        assertEquals(CardRarity.LEGENDARY, VibeWrappedEngine.rarityFor(5, 3.0))
        assertEquals(CardRarity.EPIC, VibeWrappedEngine.rarityFor(5, 2.0))
        assertEquals(CardRarity.RARE, VibeWrappedEngine.rarityFor(5, 1.0))
        assertEquals(CardRarity.RARE, VibeWrappedEngine.rarityFor(4, 2.0))
        assertEquals(CardRarity.COMMON, VibeWrappedEngine.rarityFor(3, 1.0))

        val subjects = listOf(
            SubjectSummary(
                subject = "Алгебра",
                marks = listOf(
                    MarkItem(id = "1", subject = "Алгебра", value = 5, rawValue = "5", weight = 3.0, date = "2026-12-21"),
                    MarkItem(id = "2", subject = "Алгебра", value = 5, rawValue = "5", weight = 2.0, date = "2026-12-22"),
                    MarkItem(id = "3", subject = "Алгебра", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-23")
                )
            ),
            SubjectSummary(
                subject = "История",
                marks = listOf(
                    MarkItem(id = "4", subject = "История", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-24")
                )
            )
        )
        val wrapped = VibeWrappedEngine.buildSummary(subjects, "1 полугодие")
        assertEquals(4, wrapped.totalMarks)
        assertEquals(2, wrapped.fivesCount)
        assertEquals(2, wrapped.foursCount)
        assertEquals("Алгебра", wrapped.topSubject?.subject)
        assertEquals(CardRarity.LEGENDARY, wrapped.rarestCards.first().rarity)
        assertTrue(wrapped.shareTextAnonymized.contains("Vibe Wrapped"))
        assertTrue(wrapped.shareTextAnonymized.contains("без личных данных"))
    }

    @Test
    fun `friend schedule share code round trips cleanly`() {
        val original = FriendScheduleProfile(
            id = "f1",
            name = "Алексей",
            lessons = listOf(
                FriendLessonEntry(id = "l1", dayOfWeek = 1, startTime = "08:30", endTime = "09:15", subject = "Математика", room = "201", teacher = "Иванов И.И."),
                FriendLessonEntry(id = "l2", dayOfWeek = 1, startTime = "10:15", endTime = "11:00", subject = "Физика", room = "304")
            )
        )
        val code = FriendScheduleStore.exportShareCode(original)
        assertTrue(code.startsWith("VIBE_SCHED_V1:"))
        val decoded = FriendScheduleStore.importShareCode(code).getOrThrow()
        assertEquals("Алексей", decoded.name)
        assertEquals(2, decoded.lessons.size)
        assertEquals("Математика", decoded.lessons[0].subject)
        assertEquals("304", decoded.lessons[1].room)
    }

    @Test
    fun `friend schedule comparison detects common free windows and matching subjects`() {
        val myLessons = listOf(
            LessonScheduleItem(lessonNumber = 1, startTime = "08:30", endTime = "09:15", subject = "Алгебра"),
            LessonScheduleItem(lessonNumber = 3, startTime = "10:00", endTime = "10:45", subject = "Физика")
        )
        val friend = FriendScheduleProfile(
            name = "Борис",
            lessons = listOf(
                FriendLessonEntry(dayOfWeek = 1, startTime = "08:30", endTime = "09:15", subject = "Английский"),
                FriendLessonEntry(dayOfWeek = 1, startTime = "10:00", endTime = "10:45", subject = "Физика")
            )
        )
        val cmp = FriendScheduleStore.compareDay(1, myLessons, friend, minWindowMinutes = 15)
        assertEquals(1, cmp.sharedFreeWindows.size)
        assertEquals("09:15", cmp.sharedFreeWindows[0].startTime)
        assertEquals("10:00", cmp.sharedFreeWindows[0].endTime)
        assertEquals(45, cmp.sharedFreeWindows[0].durationMinutes)
        assertEquals(listOf("Физика"), cmp.matchingSubjects)
        assertEquals("10:45", cmp.bothFinishAt)
    }

    @Test
    fun `mark spoiler store respects scope and revealed keys`() {
        val today = LocalDate.of(2026, 12, 25)
        val recentMark = MarkItem(id = "100", subject = "Физика", value = 5, rawValue = "5", date = "2026-12-24")
        val oldMark = MarkItem(id = "101", subject = "Физика", value = 4, rawValue = "4", date = "2026-10-10")
        val activePoint = MarkItem(id = "102", subject = "Физика", value = 0, rawValue = ".", isPoint = true, pointDate = "2099-12-31", date = "2026-12-25")

        val newOnly = MarkSpoilerState(enabled = true, scope = MarkSpoilerScope.NEW_ONLY)
        assertTrue(MarkSpoilerStore.shouldHideMark(newOnly, recentMark, today))
        assertFalse(MarkSpoilerStore.shouldHideMark(newOnly, oldMark, today))
        assertFalse(MarkSpoilerStore.shouldHideMark(newOnly, activePoint, today))

        val revealed = newOnly.copy(revealedIds = setOf(MarkSpoilerStore.canonicalKey(recentMark)))
        assertFalse(MarkSpoilerStore.shouldHideMark(revealed, recentMark, today))

        val allMode = MarkSpoilerState(enabled = true, scope = MarkSpoilerScope.ALL)
        assertTrue(MarkSpoilerStore.shouldHideMark(allMode, oldMark, today))
    }

    @Test
    fun `bell offset shifts active lesson countdown accurately`() {
        val lessons = listOf(
            LessonScheduleItem(lessonNumber = 1, startTime = "09:00", endTime = "09:45", subject = "Информатика", room = "405")
        )
        val atExactEnd = java.time.LocalTime.of(9, 45, 0)
        // With 0 offset, lesson already ended
        val normal = ru.mesh.expressive.service.LessonLiveService.computeActiveLessonStatusFromLessons(
            rawLessons = lessons,
            nowTime = atExactEnd,
            bellOffsetSeconds = 0
        )
        // With +120s offset (bell rings 2 min later), lesson still has 2 min left
        val shifted = ru.mesh.expressive.service.LessonLiveService.computeActiveLessonStatusFromLessons(
            rawLessons = lessons,
            nowTime = atExactEnd,
            bellOffsetSeconds = 120
        )
        assertEquals(null, normal)
        assertNotNull(shifted)
        assertEquals(120, shifted!!.remainingSeconds)
    }
}

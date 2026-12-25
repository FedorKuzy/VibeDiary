package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.StudyLogEntry
import ru.mesh.expressive.data.local.StudyTrackerHelper
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.feature.marks.CertificateForecastHelper
import ru.mesh.expressive.feature.marks.ExamImpactSimulator
import ru.mesh.expressive.service.NextLessonTileHelper
import ru.mesh.expressive.util.DayLoadLevel
import ru.mesh.expressive.util.ScheduleInsightsHelper
import java.time.LocalDate
import java.time.LocalTime

class Vibe57FeaturesTest {

    @Test
    fun examImpactSimulator_computesExactWeightedOutcomes() {
        val marks = listOf(
            MarkItem(id = "1", value = 4, weight = 1.0),
            MarkItem(id = "2", value = 5, weight = 1.0)
        )
        val outcomes = ExamImpactSimulator.simulate(marks, weight = 2.0, showWeighted = true)
        assertEquals(4, outcomes.size)
        // Base sum=9, w=2. With 5 (w=2): (9+10)/4 = 4.75 -> grade 5
        val five = outcomes.first { it.hypotheticalMark == 5 }
        assertEquals(4.75, five.newAverage, 0.001)
        assertEquals(5, five.predictedGrade)
        // With 2 (w=2): (9+4)/4 = 3.25 -> grade 3
        val two = outcomes.first { it.hypotheticalMark == 2 }
        assertEquals(3.25, two.newAverage, 0.001)
        assertEquals(3, two.predictedGrade)
    }

    @Test
    fun certificateForecast_detectsGoldAndSilverMedal() {
        val gold = CertificateForecastHelper.compute(listOf(5, 5, 5, 5, 5))
        assertNotNull(gold)
        assertEquals(5.0, gold!!.averageGrade, 0.001)
        assertTrue(gold.medalLabel.contains("Золотая"))

        val silver = CertificateForecastHelper.compute(listOf(5, 5, 5, 4, 4))
        assertNotNull(silver)
        assertTrue(silver!!.medalLabel.contains("Серебряная"))
    }

    @Test
    fun studyTrackerHelper_computesHeatmapLevelsStreakAndDDay() {
        val today = LocalDate.of(2026, 12, 25)
        val logs = listOf(
            StudyLogEntry(dateIso = "2026-12-25", subject = "Алгебра", minutes = 50),
            StudyLogEntry(dateIso = "2026-12-24", subject = "Физика", minutes = 30),
            StudyLogEntry(dateIso = "2026-12-23", subject = "Физика", minutes = 15)
        )
        val byDate = StudyTrackerHelper.minutesByDate(logs)
        assertEquals(3, StudyTrackerHelper.computeCurrentStreakDays(byDate, today))
        assertEquals(0, StudyTrackerHelper.heatmapLevel(0))
        assertEquals(1, StudyTrackerHelper.heatmapLevel(15))
        assertEquals(2, StudyTrackerHelper.heatmapLevel(35))
        assertEquals(3, StudyTrackerHelper.heatmapLevel(60))
        assertEquals(4, StudyTrackerHelper.heatmapLevel(120))
        assertEquals(7L, StudyTrackerHelper.daysUntil("2027-01-01", today))
    }

    @Test
    fun scheduleInsights_detectsSleepInAndEarlyHomeAndDayLoad() {
        val canceledFirst = listOf(
            LessonScheduleItem(lessonNumber = 1, subject = "Алгебра", startTime = "08:30", endTime = "09:15", isCanceled = true),
            LessonScheduleItem(lessonNumber = 2, subject = "Физика", startTime = "09:25", endTime = "10:10", isCanceled = false)
        )
        val morning = ScheduleInsightsHelper.computeSleepInInsight(canceledFirst)
        assertNotNull(morning)
        assertTrue(morning!!.isMorningBonus)
        assertTrue(morning.title.contains("09:25"))

        val canceledLast = listOf(
            LessonScheduleItem(lessonNumber = 1, subject = "Алгебра", startTime = "08:30", endTime = "09:15", isCanceled = false),
            LessonScheduleItem(lessonNumber = 2, subject = "Физика", startTime = "09:25", endTime = "10:10", isCanceled = true)
        )
        val early = ScheduleInsightsHelper.computeSleepInInsight(canceledLast)
        assertNotNull(early)
        assertTrue(!early!!.isMorningBonus)
        assertTrue(early.title.contains("09:15"))

        val heavyDay = (1..7).map {
            LessonScheduleItem(lessonNumber = it, subject = "Урок $it", startTime = "08:30", endTime = "09:15")
        }
        assertEquals(
            DayLoadLevel.HEAVY,
            ScheduleInsightsHelper.computeDayLoadLevel(heavyDay, "2026-12-25", emptyList())
        )
        assertNull(ScheduleInsightsHelper.computeSleepInInsight(heavyDay))
    }

    @Test
    fun nextLessonTileHelper_resolvesActiveAndFinishedDay() {
        val lessons = listOf(
            LessonScheduleItem(lessonNumber = 1, subject = "Математика", startTime = "08:30", endTime = "09:15", room = "204"),
            LessonScheduleItem(lessonNumber = 2, subject = "История", startTime = "09:25", endTime = "10:10", room = "310")
        )
        val active = NextLessonTileHelper.resolveTileLabel(lessons, LocalTime.of(9, 20))
        assertTrue(active.isActive)
        assertEquals("История", active.title)
        assertTrue(active.subtitle.contains("к.310"))

        val done = NextLessonTileHelper.resolveTileLabel(lessons, LocalTime.of(16, 0))
        assertTrue(!done.isActive)
    }
}

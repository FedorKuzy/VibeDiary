package ru.mesh.expressive.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.service.LessonLiveService
import java.time.LocalTime

class MarksAndRatingCalculationTest {

    @Test
    fun `matchesPeriodTitle reconciles Roman numerals and Arabic period labels`() {
        assertTrue(DateUtils.matchesPeriodTitle("I полугодие", "1 полугодие"))
        assertTrue(DateUtils.matchesPeriodTitle("III четверть", "3 четверть"))
        assertTrue(DateUtils.matchesPeriodTitle("IV четверть", "4 четверть"))
        assertTrue(DateUtils.matchesPeriodTitle("2 триместр", "II триместр"))
        assertFalse(DateUtils.matchesPeriodTitle("2 четверть", "3 четверть"))
    }

    @Test
    fun `computeMarksAverage respects weighted toggle and excludes non-expired dots`() {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val tomorrow = java.time.LocalDate.now().plusDays(1).toString()
        val yesterday = java.time.LocalDate.now().minusDays(1).toString()

        val marks = listOf(
            MarkItem(id = "1", value = 5, rawValue = "5", weight = 2.0, date = today),
            MarkItem(id = "2", value = 4, rawValue = "4", weight = 1.0, date = today),
            // Active future dot must NOT lower GPA
            MarkItem(id = "3", value = 2, rawValue = "2.", isPoint = true, pointDate = tomorrow, weight = 1.0, date = today),
            // Expired dot counts as a 2
            MarkItem(id = "4", value = 2, rawValue = "2.", isPoint = true, pointDate = yesterday, weight = 1.0, date = yesterday)
        )

        // Valid marks are: 5 (w=2), 4 (w=1), 2 (w=1) -> weighted = (10+4+2)/4 = 4.0; arithmetic = (5+4+2)/3 = 3.6667
        val weighted = SubjectSummary.computeMarksAverage(marks, showWeighted = true)
        val arithmetic = SubjectSummary.computeMarksAverage(marks, showWeighted = false)
        assertEquals(4.0, weighted, 0.001)
        assertEquals(11.0 / 3.0, arithmetic, 0.001)
    }

    @Test
    fun `getCurrentPeriodAverage picks matching date period and uses selected weighting mode`() {
        val m5 = MarkItem(id = "p1", value = 5, rawValue = "5", weight = 3.0, date = "2026-12-01")
        val m4 = MarkItem(id = "p2", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-01")
        val oldMark = MarkItem(id = "old", value = 3, rawValue = "3", weight = 1.0, date = "2026-09-10")

        val summary = SubjectSummary(
            subject = "Физика",
            averageMark = 9.99,
            marks = listOf(oldMark, m5, m4),
            periods = listOf(
                SubjectPeriodInfo(
                    title = "1 четверть",
                    average = 3.0,
                    startDate = "2026-09-01",
                    endDate = "2026-10-31",
                    marks = listOf(oldMark)
                ),
                SubjectPeriodInfo(
                    title = "2 четверть",
                    average = 4.75,
                    startDate = "2026-11-05",
                    endDate = "2026-12-28",
                    marks = listOf(m5, m4)
                )
            )
        )

        // In weighted mode: (5*3 + 4*1) / 4 = 4.75
        assertEquals(4.75, summary.getCurrentPeriodAverage(showWeighted = true, todayIso = "2026-12-02"), 0.001)
        // In arithmetic mode: must compute (5 + 4)/2 = 4.5, NOT return server weighted 4.75!
        assertEquals(4.5, summary.getCurrentPeriodAverage(showWeighted = false, todayIso = "2026-12-02"), 0.001)
    }

    @Test
    fun `computeActiveLessonStatusFromLessons detects active lesson, break, and idle hours`() {
        val lessons = listOf(
            LessonScheduleItem(
                id = "1",
                subject = "Математика",
                lessonNumber = 1,
                startTime = "08:30",
                endTime = "09:15",
                room = "304"
            ),
            LessonScheduleItem(
                id = "2",
                subject = "Физика",
                lessonNumber = 2,
                startTime = "09:25",
                endTime = "10:10",
                room = "210"
            )
        )

        val duringFirst = LessonLiveService.computeActiveLessonStatusFromLessons(
            rawLessons = lessons,
            nowTime = LocalTime.of(9, 0)
        )
        assertNotNull(duringFirst)
        assertEquals("1. Математика", duringFirst!!.title)
        assertEquals("15м", duringFirst.shortChip)
        assertEquals(900, duringFirst.remainingSeconds)

        val duringBreak = LessonLiveService.computeActiveLessonStatusFromLessons(
            rawLessons = lessons,
            nowTime = LocalTime.of(9, 20)
        )
        assertNotNull(duringBreak)
        assertTrue(duringBreak!!.title.contains("Перемена"))
        assertTrue(duringBreak.title.contains("Физика"))
        assertEquals("5м", duringBreak.shortChip)

        val afterSchool = LessonLiveService.computeActiveLessonStatusFromLessons(
            rawLessons = lessons,
            nowTime = LocalTime.of(18, 0)
        )
        assertNull(afterSchool)
    }

    @Test
    fun `computeThresholdsFromTarget shifts all 3 4 5 grade boundaries by fractional cutoff`() {
        val limits51 = GradeForecastHelper.computeThresholdsFromTarget(4.51)
        assertEquals(2.51, limits51.three, 0.0001)
        assertEquals(3.51, limits51.four, 0.0001)
        assertEquals(4.51, limits51.five, 0.0001)
        assertEquals(5, GradeForecastHelper.predictedGradeForAverage(4.51, limits51))
        assertEquals(4, GradeForecastHelper.predictedGradeForAverage(4.50, limits51))
        assertEquals(3, GradeForecastHelper.predictedGradeForAverage(2.51, limits51))
        assertEquals(2, GradeForecastHelper.predictedGradeForAverage(2.50, limits51))

        val limits75 = GradeForecastHelper.computeThresholdsFromTarget(4.75)
        assertEquals(2.75, limits75.three, 0.0001)
        assertEquals(3.75, limits75.four, 0.0001)
        assertEquals(4.75, limits75.five, 0.0001)
    }

    @Test
    fun `computeForecastSummary respects custom RoundingLimits from target score`() {
        val limits51 = RoundingLimits(three = 2.51, four = 3.51, five = 4.51)
        val marks = listOf(
            MarkItem(id = "1", value = 5, rawValue = "5", weight = 1.0, date = "2026-12-01"),
            MarkItem(id = "2", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-01")
        )
        val subject = SubjectSummary(subject = "Алгебра", averageMark = 4.50, marks = marks)

        // Average is 4.50: below 4.51 -> predicted 4, needs one 5 to reach >= 4.51 (4.67)
        val summary51 = GradeForecastHelper.computeForecastSummary(
            summaries = listOf(subject),
            showWeightedGpa = true,
            limits = limits51
        )
        assertEquals(1, summary51.count4)
        assertEquals(0, summary51.count5)
        val entry51 = summary51.entries.single()
        assertEquals(4.50, entry51.averageMark, 0.001)
        assertEquals(4, entry51.predictedGrade)
        assertEquals(0.01, entry51.deltaToNextGrade!!, 0.001)
        assertEquals(1, entry51.fivesToNextGrade)

        val limits50 = GradeForecastHelper.computeThresholdsFromTarget(4.50)
        val summary50 = GradeForecastHelper.computeForecastSummary(
            summaries = listOf(subject),
            showWeightedGpa = true,
            limits = limits50
        )
        assertEquals(1, summary50.count5)
        val entry50 = summary50.entries.single()
        assertEquals(5, entry50.predictedGrade)
        assertNull(entry50.fivesToNextGrade)
    }
}

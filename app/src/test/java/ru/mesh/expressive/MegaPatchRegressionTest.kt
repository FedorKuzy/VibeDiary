package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.data.repository.CdzArchiveRecord
import ru.mesh.expressive.data.repository.computeCdzArchiveStats
import ru.mesh.expressive.util.BellPhase
import ru.mesh.expressive.util.DebtMasterHelper
import ru.mesh.expressive.util.HomeworkTtsPlayer
import ru.mesh.expressive.util.MarkDeltaNotificationHelper
import ru.mesh.expressive.util.SafeMarginHelper
import ru.mesh.expressive.util.ScheduleSmartHelper
import java.time.LocalTime

class MegaPatchRegressionTest {

    // 1. DebtMasterHelper.analyzeSubjects & computeDailyGpaTrajectory
    @Test
    fun debtMaster_analyzeSubjects_prioritizesBurningPointsAndBorderline() {
        val limits = RoundingLimits(three = 2.60, four = 3.60, five = 4.60)
        val today = "2026-10-15"

        val physics = SubjectSummary(
            subject = "Физика",
            subjectId = 101L,
            averageMark = 4.0,
            marks = listOf(
                MarkItem(
                    id = "m1",
                    subject = "Физика",
                    value = 0,
                    rawValue = ".",
                    weight = 2.0,
                    date = "2026-10-10",
                    isPoint = true,
                    pointDate = "2026-10-17"
                ),
                MarkItem(
                    id = "m2",
                    subject = "Физика",
                    value = 4,
                    rawValue = "4",
                    weight = 1.0,
                    date = "2026-10-12"
                )
            )
        )
        val algebra = SubjectSummary(
            subject = "Алгебра",
            subjectId = 102L,
            averageMark = 4.5,
            marks = listOf(
                MarkItem(id = "a1", subject = "Алгебра", value = 5, rawValue = "5", weight = 1.0, date = "2026-10-10"),
                MarkItem(id = "a2", subject = "Алгебра", value = 4, rawValue = "4", weight = 1.0, date = "2026-10-12")
            )
        )

        val summary = DebtMasterHelper.analyzeSubjects(
            summaries = listOf(algebra, physics),
            roundingLimits = limits,
            showWeightedGpa = true,
            weekSchedule = emptyMap(),
            todayIso = today,
            nowTime = LocalTime.of(9, 0)
        )

        assertEquals(2, summary.plans.size)
        assertEquals(1, summary.activePointsTotal)
        assertEquals(1, summary.urgentPointsTotal)
        assertEquals("Физика", summary.plans.first().subjectName)
        assertEquals(2, summary.plans.first().minPointDaysLeft)

        val algebraPlan = summary.plans.first { it.subjectName == "Алгебра" }
        assertTrue(algebraPlan.isBorderline)
        assertEquals(5, algebraPlan.nextGradeTarget)
        assertEquals(1, algebraPlan.fivesWeight1Needed)
    }

    @Test
    fun debtMaster_computeDailyGpaTrajectory_tracksCumulativeWeightedGpa() {
        val algebra = SubjectSummary(
            subject = "Алгебра",
            marks = listOf(
                MarkItem(id = "1", subject = "Алгебра", value = 4, rawValue = "4", weight = 1.0, date = "2026-10-01"),
                MarkItem(id = "2", subject = "Алгебра", value = 5, rawValue = "5", weight = 2.0, date = "2026-10-03")
            )
        )
        val history = SubjectSummary(
            subject = "История",
            marks = listOf(
                MarkItem(id = "3", subject = "История", value = 5, rawValue = "5", weight = 1.0, date = "2026-10-02")
            )
        )

        val points = DebtMasterHelper.computeDailyGpaTrajectory(
            summaries = listOf(algebra, history),
            showWeightedGpa = true,
            todayIso = "2026-10-10"
        )

        assertEquals(3, points.size)
        assertEquals("01.10", points[0].label)
        assertEquals(4.0, points[0].cumulativeGpa, 0.001)
        assertEquals(1, points[0].subjectsCount)

        assertEquals("02.10", points[1].label)
        assertEquals(4.5, points[1].cumulativeGpa, 0.001)
        assertEquals(2, points[1].subjectsCount)

        // Day 3: Algebra = (4*1 + 5*2)/3 = 14/3 = 4.6667, History = 5.0 -> avg = 4.8333
        assertEquals("03.10", points[2].label)
        assertEquals((14.0 / 3.0 + 5.0) / 2.0, points[2].cumulativeGpa, 0.001)
    }

    // 2. SafeMarginHelper.calculate & formatHeadline
    @Test
    fun safeMargin_calculateAndFormatHeadline_handlesCushionAndOnEdge() {
        val limits = RoundingLimits(three = 2.60, four = 3.60, five = 4.60)
        val strongFive = SubjectSummary(
            subject = "Информатика",
            marks = List(5) { idx ->
                MarkItem(id = "s$idx", subject = "Информатика", value = 5, rawValue = "5", weight = 1.0)
            }
        )

        val result = SafeMarginHelper.calculate(
            subject = strongFive,
            limits = limits,
            showWeightedGpa = true,
            markWeight = 1.0
        )
        assertTrue(result.hasEnoughData)
        assertEquals(5, result.currentGrade)
        // With 5 fives (sum=25, w=5): adding 1 three -> 28/6 = 4.666 >= 4.60; adding 2 threes -> 31/7 = 4.428 < 4.60
        assertEquals(1, result.maxCountOfThrees)
        // Adding 1 two -> 27/6 = 4.50 < 4.60
        assertEquals(0, result.maxCountOfTwos)
        assertFalse(result.isOnEdge)

        val normalHeadline = SafeMarginHelper.formatHeadline(result, isAntiStressMode = false)
        val antiStressHeadline = SafeMarginHelper.formatHeadline(result, isAntiStressMode = true)
        assertTrue(normalHeadline.contains("1×«3»"))
        assertTrue(antiStressHeadline.contains("1×«3»"))

        // Borderline 4.60 (sum=23, w=5 -> 4.60): any 3 drops below 4.60 -> isOnEdge
        val edgeFive = SubjectSummary(
            subject = "Химия",
            marks = listOf(
                MarkItem(id = "e1", value = 5),
                MarkItem(id = "e2", value = 5),
                MarkItem(id = "e3", value = 5),
                MarkItem(id = "e4", value = 4),
                MarkItem(id = "e5", value = 4)
            )
        )
        val edgeRes = SafeMarginHelper.calculate(edgeFive, limits, showWeightedGpa = false)
        assertEquals(5, edgeRes.currentGrade)
        assertTrue(edgeRes.isOnEdge)
        assertTrue(SafeMarginHelper.formatHeadline(edgeRes, false).contains("На грани"))
        assertTrue(SafeMarginHelper.formatHeadline(edgeRes, true).contains("Близко к порогу"))
    }

    // 3. ScheduleSmartHelper.computeBellCountdown, computeDayWorkload, matchLessonSearch
    @Test
    fun scheduleSmart_bellCountdown_dayWorkload_andSearch() {
        val lessons = listOf(
            LessonScheduleItem(
                id = "l1",
                subject = "Алгебра",
                lessonNumber = 1,
                startTime = "08:30",
                endTime = "09:15",
                room = "204",
                teacherName = "Иванова А.П.",
                topic = "Квадратные уравнения",
                isControlWork = true,
                mark = 5,
                rawMark = "5"
            ),
            LessonScheduleItem(
                id = "l2",
                subject = "Физика",
                lessonNumber = 2,
                startTime = "09:25",
                endTime = "10:10",
                room = "305",
                teacherName = "Петров С.В.",
                topic = "Закон Ома"
            ),
            LessonScheduleItem(
                id = "l3",
                subject = "Английский язык",
                lessonNumber = 4,
                startTime = "11:00",
                endTime = "11:45",
                room = "112",
                teacherName = "Смирнова Е.И."
            )
        )

        // In lesson 1
        val inLesson = ScheduleSmartHelper.computeBellCountdown(lessons, LocalTime.of(8, 45))
        assertNotNull(inLesson)
        assertEquals(BellPhase.IN_LESSON, inLesson!!.phase)
        assertEquals("Алгебра", inLesson.subject)
        assertEquals(30 * 60, inLesson.remainingSeconds)

        // Short break (10 min) between lesson 1 and 2
        val shortBreak = ScheduleSmartHelper.computeBellCountdown(lessons, LocalTime.of(9, 20))
        assertNotNull(shortBreak)
        assertEquals(BellPhase.BREAK, shortBreak!!.phase)
        assertFalse(shortBreak.isWindowGap)

        // Window gap (50 min > 30 min) between lesson 2 and 3
        val windowGap = ScheduleSmartHelper.computeBellCountdown(lessons, LocalTime.of(10, 30))
        assertNotNull(windowGap)
        assertEquals(BellPhase.BREAK, windowGap!!.phase)
        assertTrue(windowGap.isWindowGap)

        // Day workload analytics
        val workload = ScheduleSmartHelper.computeDayWorkload(lessons)
        assertEquals(3, workload.totalLessons)
        assertEquals(1, workload.controlWorksCount)
        assertEquals(1, workload.breaksCount)
        assertEquals(10, workload.totalBreakMinutes)
        assertEquals(1, workload.windowGapsCount)
        assertEquals(50, workload.windowMinutes)
        assertEquals(1, workload.marksCount)
        assertEquals(listOf("5"), workload.marksLabels)

        // Multi-field search
        val topicMatch = ScheduleSmartHelper.matchLessonSearch(lessons[0], "квадратн", "")
        assertNotNull(topicMatch)
        assertTrue(topicMatch!!.matchedFields.contains("Тема"))

        val noteMatch = ScheduleSmartHelper.matchLessonSearch(lessons[1], "лабораторная", "Взять тетрадь: лабораторная №3")
        assertNotNull(noteMatch)
        assertTrue(noteMatch!!.matchedFields.contains("Заметка"))

        val noMatch = ScheduleSmartHelper.matchLessonSearch(lessons[2], "биология", "")
        assertNull(noMatch)
    }

    // 4. MarkDeltaNotificationHelper.detectAndFormatMarkDeltas
    @Test
    fun markDelta_detectAndFormat_computesExactSubjectAndOverallDelta() {
        val limits = RoundingLimits(three = 2.60, four = 3.60, five = 4.60)
        val oldMark = MarkItem(
            id = "m_old",
            subject = "Алгебра",
            value = 4,
            rawValue = "4",
            weight = 1.0,
            date = "2026-10-01"
        )
        val newMark = MarkItem(
            id = "m_new",
            subject = "Алгебра",
            value = 5,
            rawValue = "5",
            weight = 2.0,
            date = "2026-10-05",
            comment = "Отличная контрольная!"
        )
        val currentSummaries = listOf(
            SubjectSummary(
                subject = "Алгебра",
                averageMark = (4.0 + 10.0) / 3.0,
                marks = listOf(oldMark, newMark)
            )
        )

        val seen = setOf(MarkDeltaNotificationHelper.stableMarkKey("Алгебра", oldMark))
        val prevAvgs = mapOf("Алгебра" to 4.0)

        val result = MarkDeltaNotificationHelper.detectAndFormatMarkDeltas(
            currentSummaries = currentSummaries,
            seenMarkIds = seen,
            previousSubjectAverages = prevAvgs,
            showWeightedGpa = true,
            limits = limits,
            isAntiStressMode = false,
            isInitialBaseline = false
        )

        assertEquals(1, result.deltas.size)
        val delta = result.deltas.first()
        assertEquals("Алгебра", delta.subject)
        assertEquals(4.0, delta.preSubjectAvg, 0.001)
        assertEquals(14.0 / 3.0, delta.postSubjectAvg, 0.001)
        assertTrue(delta.subjectAvgDelta > 0.66)
        assertTrue(delta.formattedSummary.contains("Алгебра"))
        assertTrue(delta.formattedSummary.contains("5"))
        assertTrue(delta.formattedSummary.contains("×2"))
        assertTrue(delta.notificationBody.contains("Отличная контрольная!"))
    }

    // 5. HomeworkTtsPlayer.stripHtml
    @Test
    fun homeworkTts_stripHtml_cleansTagsEntitiesAndLinks() {
        val raw = "<p>Прочитать&nbsp;<b>§12</b> и решить №45<br/>https://uchebnik.mos.ru/test/123 &amp; проверить ответы</p>"
        val cleaned = HomeworkTtsPlayer.stripHtml(raw)
        assertFalse(cleaned.contains("<"))
        assertFalse(cleaned.contains(">"))
        assertFalse(cleaned.contains("https://"))
        assertTrue(cleaned.contains("Прочитать"))
        assertTrue(cleaned.contains("§12"))
        assertTrue(cleaned.contains("ссылка"))
        assertTrue(cleaned.contains("&"))
        assertEquals("", HomeworkTtsPlayer.stripHtml(null))
        assertEquals("", HomeworkTtsPlayer.stripHtml("   "))
    }

    // 6. computeCdzArchiveStats (from CdzHistoryStore.kt)
    @Test
    fun cdzArchiveStats_computesAverageBestStreak100AndTasksSolved() {
        val records = listOf(
            CdzArchiveRecord(
                id = "r1",
                title = "Тест 1",
                url = "https://uchebnik.mos.ru/1",
                timestampMs = 1000L,
                tasksCount = 5,
                answeredCount = 5,
                gotScore = 5,
                maxScore = 5
            ),
            CdzArchiveRecord(
                id = "r2",
                title = "Тест 2",
                url = "https://uchebnik.mos.ru/2",
                timestampMs = 2000L,
                tasksCount = 4,
                answeredCount = 4,
                percentage = 100
            ),
            CdzArchiveRecord(
                id = "r3",
                title = "Тест 3",
                url = "https://uchebnik.mos.ru/3",
                timestampMs = 3000L,
                tasksCount = 10,
                answeredCount = 8,
                gotScore = 7,
                maxScore = 10
            ),
            CdzArchiveRecord(
                id = "r4",
                title = "Тест 4 (без оценки)",
                url = "https://uchebnik.mos.ru/4",
                timestampMs = 4000L,
                tasksCount = 3,
                answeredCount = 3
            )
        )

        val stats = computeCdzArchiveStats(records)
        assertEquals(4, stats.totalTests)
        assertEquals(3, stats.scoredTests)
        // (100 + 100 + 70) / 3 = 90
        assertEquals(90, stats.averagePercentage)
        assertEquals(2, stats.bestStreak100)
        assertEquals(20, stats.totalTasksSolved)
    }
}

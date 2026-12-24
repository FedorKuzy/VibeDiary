package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.ui.components.ClassmateDuelEngine
import ru.mesh.expressive.ui.components.DuelComparisonStatus
import ru.mesh.expressive.ui.screens.computeArchiveVsTodayDiff
import ru.mesh.expressive.ui.screens.groupArchiveDatesByMonth
import ru.mesh.expressive.ui.screens.nextAvailableDate
import ru.mesh.expressive.ui.screens.prevAvailableDate

class RatingArchiveAndDuelTest {

    // -------------------------------------------------------------------------
    // 1. Archive Date Stepping & Month Grouping
    // -------------------------------------------------------------------------

    @Test
    fun `prevAvailableDate and nextAvailableDate step cleanly across stored dates and live today`() {
        val stored = listOf("2026-09-10", "2026-10-05", "2026-10-20", "2026-11-02")
        val today = "2026-11-02" // latest stored equals today

        // From live (null): prev skips today and lands on 2026-10-20; next is null
        assertEquals("2026-10-20", prevAvailableDate(stored, currentDateIso = null, todayIso = today))
        assertNull(nextAvailableDate(stored, currentDateIso = null, todayIso = today))

        // Stepping backwards from 2026-10-20 -> 2026-10-05 -> 2026-09-10 -> null
        assertEquals("2026-10-05", prevAvailableDate(stored, "2026-10-20", today))
        assertEquals("2026-09-10", prevAvailableDate(stored, "2026-10-05", today))
        assertNull(prevAvailableDate(stored, "2026-09-10", today))

        // Stepping forwards from 2026-09-10 -> 2026-10-05 -> 2026-10-20 -> null (returns to live Today)
        assertEquals("2026-10-05", nextAvailableDate(stored, "2026-09-10", today))
        assertEquals("2026-10-20", nextAvailableDate(stored, "2026-10-05", today))
        assertNull(nextAvailableDate(stored, "2026-10-20", today))
    }

    @Test
    fun `archive date stepping handles arbitrary MESH date not present in stored list`() {
        val stored = listOf("2026-09-15", "2026-10-01", "2026-10-25")
        val today = "2026-11-10"

        // User picked 2026-10-12 via DatePickerDialog
        assertEquals("2026-10-01", prevAvailableDate(stored, "2026-10-12", today))
        assertEquals("2026-10-25", nextAvailableDate(stored, "2026-10-12", today))

        // From live when today > latest stored: prev lands on latest stored (2026-10-25)
        assertEquals("2026-10-25", prevAvailableDate(stored, null, today))
    }

    @Test
    fun `groupArchiveDatesByMonth groups newest first with Russian month headers`() {
        val groups = groupArchiveDatesByMonth(
            listOf("2026-09-05", "2026-11-15", "2026-09-20", "2026-11-02", "2026-11-15")
        )
        assertEquals(2, groups.size)
        assertEquals("2026-11", groups[0].yearMonthKey)
        assertEquals("Ноябрь 2026", groups[0].title)
        assertEquals(listOf("2026-11-15", "2026-11-02"), groups[0].datesDesc)

        assertEquals("2026-09", groups[1].yearMonthKey)
        assertEquals("Сентябрь 2026", groups[1].title)
        assertEquals(listOf("2026-09-20", "2026-09-05"), groups[1].datesDesc)
    }

    // -------------------------------------------------------------------------
    // 2. Archive vs Today Diff
    // -------------------------------------------------------------------------

    @Test
    fun `computeArchiveVsTodayDiff formats rank improvements drops and ties`() {
        val improved = computeArchiveVsTodayDiff(
            archiveItem = AcademicClassRankItem(rankPlace = 5, averageMark = 4.40, personId = "student-a"),
            liveItem = AcademicClassRankItem(rankPlace = 3, averageMark = 4.65, personId = "student-a")
        )
        assertNotNull(improved)
        assertEquals(2, improved!!.rankDiffVsToday)
        assertEquals(0.25, improved.avgDiffVsToday, 1e-6)
        assertEquals("сейчас #3 (+2)", improved.formattedLabel)

        val dropped = computeArchiveVsTodayDiff(
            archiveItem = AcademicClassRankItem(rankPlace = 2, averageMark = 4.80, personId = "student-b"),
            liveItem = AcademicClassRankItem(rankPlace = 4, averageMark = 4.60, personId = "student-b")
        )
        assertNotNull(dropped)
        assertEquals(-2, dropped!!.rankDiffVsToday)
        assertEquals(-0.20, dropped.avgDiffVsToday, 1e-6)
        assertEquals("сейчас #4 (-2)", dropped.formattedLabel)

        val unchanged = computeArchiveVsTodayDiff(
            archiveItem = AcademicClassRankItem(rankPlace = 3, averageMark = 4.70, personId = "student-c"),
            liveItem = AcademicClassRankItem(rankPlace = 3, averageMark = 4.70, personId = "student-c")
        )
        assertNotNull(unchanged)
        assertEquals(0, unchanged!!.rankDiffVsToday)
        assertEquals("сейчас #3", unchanged.formattedLabel)

        assertNull(
            computeArchiveVsTodayDiff(
                archiveItem = AcademicClassRankItem(rankPlace = 3, averageMark = 4.70),
                liveItem = null
            )
        )
    }

    // -------------------------------------------------------------------------
    // 3. ClassmateDuelEngine — Subject Comparison & Period Mode Filtering
    // -------------------------------------------------------------------------

    @Test
    fun `ClassmateDuelEngine filters user summaries by studyPeriodMode and compares subjects accurately`() {
        val algebra = SubjectSummary(
            subject = "Алгебра",
            subjectId = 101L,
            periods = listOf(
                SubjectPeriodInfo(
                    title = "1 четверть",
                    startDate = "2026-09-01",
                    endDate = "2026-10-31",
                    marks = listOf(
                        MarkItem(value = 4, weight = 1.0, date = "2026-09-10"),
                        MarkItem(value = 4, weight = 1.0, date = "2026-09-20")
                    )
                ),
                SubjectPeriodInfo(
                    title = "1 полугодие",
                    startDate = "2026-09-01",
                    endDate = "2026-12-30",
                    marks = listOf(
                        MarkItem(value = 5, weight = 1.0, date = "2026-09-10"),
                        MarkItem(value = 5, weight = 1.0, date = "2026-11-10")
                    )
                )
            )
        )
        val physics = SubjectSummary(
            subject = "Физика",
            subjectId = 102L,
            marks = listOf(
                MarkItem(value = 5, weight = 1.0, date = "2026-09-12"),
                MarkItem(value = 4, weight = 1.0, date = "2026-09-18")
            )
        )
        val history = SubjectSummary(
            subject = "История",
            subjectId = 103L,
            marks = listOf(
                MarkItem(value = 4, weight = 1.0, date = "2026-09-15")
            )
        )

        val opponentHistories = mapOf(
            "subj_101" to listOf(4.20, 4.30),
            "subj_102" to listOf(4.25),
            "subj_103" to listOf(4.00)
        )
        val oppAvgs = ClassmateDuelEngine.latestSubjectAvgsFromHistories(opponentHistories)
        assertEquals(mapOf(101L to 4.30, 102L to 4.25, 103L to 4.00), oppAvgs)

        // Under QUARTERS mode, Algebra active period is 1 четверть (avg 4.00), not 1 полугодие (5.00)
        val quarterReport = ClassmateDuelEngine.computeDuel(
            userSummaries = listOf(algebra, physics, history),
            studyPeriodMode = "QUARTERS",
            showWeightedGpa = true,
            userOverallRank = 4,
            userOverallAvg = 4.17,
            opponentName = "Ученик Б",
            opponentOverallRank = 2,
            opponentOverallAvg = 4.18,
            opponentSubjectAvgs = oppAvgs,
            todayIso = "2026-10-10"
        )

        assertEquals(0.01, quarterReport.avgGap, 1e-6)
        assertEquals(2, quarterReport.rankGap)
        assertEquals(DuelComparisonStatus.OPPONENT_AHEAD, quarterReport.overallStatus)
        assertEquals(1, quarterReport.userWinsCount)
        assertEquals(1, quarterReport.opponentWinsCount)
        assertEquals(1, quarterReport.tiesCount)

        val algebraRow = quarterReport.subjectRows.first { it.subjectId == 101L }
        assertEquals(4.00, algebraRow.userAvg, 1e-6)
        assertEquals(4.30, algebraRow.opponentAvg, 1e-6)
        assertEquals(-0.30, algebraRow.diff, 1e-6)
        assertEquals(DuelComparisonStatus.OPPONENT_AHEAD, algebraRow.status)

        val physicsRow = quarterReport.subjectRows.first { it.subjectId == 102L }
        assertEquals(4.50, physicsRow.userAvg, 1e-6)
        assertEquals(0.25, physicsRow.diff, 1e-6)
        assertEquals(DuelComparisonStatus.USER_AHEAD, physicsRow.status)

        val historyRow = quarterReport.subjectRows.first { it.subjectId == 103L }
        assertEquals(DuelComparisonStatus.TIE, historyRow.status)

        // Under SEMESTERS mode, Algebra uses 1 полугодие (avg 5.00 -> USER_AHEAD!)
        val semesterReport = ClassmateDuelEngine.computeDuel(
            userSummaries = listOf(algebra, physics, history),
            studyPeriodMode = "SEMESTERS",
            showWeightedGpa = true,
            userOverallRank = 2,
            userOverallAvg = 4.50,
            opponentName = "Ученик Б",
            opponentOverallRank = 4,
            opponentOverallAvg = 4.18,
            opponentSubjectAvgs = oppAvgs,
            todayIso = "2026-10-10"
        )
        val semAlgebraRow = semesterReport.subjectRows.first { it.subjectId == 101L }
        assertEquals(5.00, semAlgebraRow.userAvg, 1e-6)
        assertEquals(DuelComparisonStatus.USER_AHEAD, semAlgebraRow.status)
    }

    // -------------------------------------------------------------------------
    // 4. ClassmateDuelEngine — Exact Overtake Marks Calculation
    // -------------------------------------------------------------------------

    @Test
    fun `overtake plan picks cheapest single 5x1 mark when sufficient`() {
        // 2 subjects: Math S=12, W=3 (avg 4.00); Literature S=19, W=4 (avg 4.75)
        // Overall avg = 4.38; opponent = 4.45 -> target = 4.46 (+0.08 needed)
        // Math + 5x1 => 17/4 = 4.25 (+0.25 subj => +0.125 overall -> 4.505 >= 4.46!)
        val math = SubjectSummary(
            subject = "Математика",
            subjectId = 201L,
            marks = listOf(
                MarkItem(value = 4, weight = 1.0, date = "2026-10-01"),
                MarkItem(value = 4, weight = 1.0, date = "2026-10-02"),
                MarkItem(value = 4, weight = 1.0, date = "2026-10-03")
            )
        )
        val lit = SubjectSummary(
            subject = "Литература",
            subjectId = 202L,
            marks = listOf(
                MarkItem(value = 5, weight = 1.0, date = "2026-10-01"),
                MarkItem(value = 5, weight = 1.0, date = "2026-10-02"),
                MarkItem(value = 5, weight = 1.0, date = "2026-10-03"),
                MarkItem(value = 4, weight = 1.0, date = "2026-10-04")
            )
        )

        val report = ClassmateDuelEngine.computeDuel(
            userSummaries = listOf(math, lit),
            userOverallRank = 3,
            userOverallAvg = 4.38,
            opponentName = "Ученик А",
            opponentOverallRank = 2,
            opponentOverallAvg = 4.45,
            opponentSubjectAvgs = mapOf(201L to 4.50, 202L to 4.40),
            todayIso = "2026-10-10"
        )

        assertFalse(report.isAlreadyAhead)
        assertTrue(report.overtakeSuggestions.isNotEmpty())
        val cheapest = report.overtakeSuggestions.first()
        assertTrue(cheapest.reachesTarget)
        assertEquals(1, cheapest.totalMarksCount)
        assertEquals(1, cheapest.totalWeight)
        assertEquals(201L, cheapest.steps.single().subjectId)
        assertEquals(5, cheapest.steps.single().markValue)
        assertEquals(1, cheapest.steps.single().weight)
        assertEquals(4.00, cheapest.steps.single().beforeSubjectAvg, 1e-6)
        assertEquals(4.25, cheapest.steps.single().afterSubjectAvg, 1e-6)
        assertEquals(4.38 + 0.125, cheapest.projectedOverallAvg, 1e-6)
        assertTrue(cheapest.projectedOverallAvg >= 4.46)
    }

    @Test
    fun `overtake plan escalates to 5x2 or multi-mark plan when single 5x1 is not enough`() {
        // 2 subjects:
        // Chem: S=20, W=5 (avg 4.00) -> +5x1 gives 25/6=4.1667 (+0.0833 overall -> 4.333)
        //                            -> +5x2 gives 30/7=4.2857 (+0.1429 overall -> 4.393 >= 4.39!)
        // Bio:  S=22.5, W=5 (avg 4.50)
        // User overall = 4.25, opponent = 4.38 -> target = 4.39 (+0.14 needed)
        val chem = SubjectSummary(
            subject = "Химия",
            subjectId = 301L,
            marks = List(5) { idx -> MarkItem(value = 4, weight = 1.0, date = "2026-10-0${idx + 1}") }
        )
        val bio = SubjectSummary(
            subject = "Биология",
            subjectId = 302L,
            marks = listOf(
                MarkItem(value = 5, weight = 2.0, date = "2026-10-01"),
                MarkItem(value = 4, weight = 2.0, date = "2026-10-02"),
                MarkItem(value = 4, weight = 1.0, date = "2026-10-03")
            )
        )

        val report = ClassmateDuelEngine.computeDuel(
            userSummaries = listOf(chem, bio),
            userOverallRank = 5,
            userOverallAvg = 4.25,
            opponentName = "Ученик В",
            opponentOverallRank = 3,
            opponentOverallAvg = 4.38,
            opponentSubjectAvgs = emptyMap(),
            todayIso = "2026-10-10"
        )

        assertTrue(report.overtakeSuggestions.isNotEmpty())
        val fastest = report.overtakeSuggestions.first()
        assertTrue(fastest.reachesTarget)
        assertEquals(1, fastest.totalMarksCount)
        assertEquals(2, fastest.totalWeight)
        assertEquals(301L, fastest.steps.single().subjectId)
        assertEquals(2, fastest.steps.single().weight)
        assertTrue(fastest.projectedOverallAvg >= 4.39)

        // Should also include a pure 5x1 alternative (2 marks of 5x1)
        val pureWeightOne = report.overtakeSuggestions.firstOrNull { plan ->
            plan.steps.all { it.weight == 1 }
        }
        assertNotNull(pureWeightOne)
        assertTrue(pureWeightOne!!.reachesTarget)
        assertEquals(2, pureWeightOne.totalMarksCount)
        assertTrue(pureWeightOne.projectedOverallAvg >= 4.39)
    }

    @Test
    fun `overtake plan returns empty suggestions when user is already ahead`() {
        val subj = SubjectSummary(
            subject = "Информатика",
            subjectId = 401L,
            marks = listOf(MarkItem(value = 5, weight = 1.0, date = "2026-10-01"))
        )
        val report = ClassmateDuelEngine.computeDuel(
            userSummaries = listOf(subj),
            userOverallRank = 1,
            userOverallAvg = 4.90,
            opponentName = "Ученик Г",
            opponentOverallRank = 4,
            opponentOverallAvg = 4.60,
            opponentSubjectAvgs = mapOf(401L to 4.50),
            todayIso = "2026-10-10"
        )

        assertTrue(report.isAlreadyAhead)
        assertEquals(DuelComparisonStatus.USER_AHEAD, report.overallStatus)
        assertTrue(report.overtakeSuggestions.isEmpty())
    }

    @Test
    fun `overtake plan returns transparent fallback when gap exceeds 3 marks of 5x2`() {
        // Heavy weight subject where 3 x 5x2 still doesn't close a +0.90 gap
        val heavySubj = SubjectSummary(
            subject = "Русский язык",
            subjectId = 501L,
            marks = List(15) { idx ->
                MarkItem(value = 3, weight = 2.0, date = "2026-10-${(idx + 1).toString().padStart(2, '0')}")
            }
        )
        val report = ClassmateDuelEngine.computeDuel(
            userSummaries = listOf(heavySubj),
            userOverallRank = 18,
            userOverallAvg = 3.00,
            opponentName = "Ученик Д",
            opponentOverallRank = 1,
            opponentOverallAvg = 4.95,
            opponentSubjectAvgs = emptyMap(),
            todayIso = "2026-10-20"
        )

        assertFalse(report.isAlreadyAhead)
        assertEquals(1, report.overtakeSuggestions.size)
        val fallback = report.overtakeSuggestions.single()
        assertFalse(fallback.reachesTarget)
        assertEquals(3, fallback.totalMarksCount)
        // S=90, W=30 + 3*(5x2) = +30 sum, +6 weight => 120 / 36 = 3.3333
        assertEquals(120.0 / 36.0, fallback.projectedOverallAvg, 1e-6)
    }
}

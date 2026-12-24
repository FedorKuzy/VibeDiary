package ru.mesh.expressive.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.mesh.expressive.data.model.ClassMarksDistributionDTO
import ru.mesh.expressive.data.model.ClassResultsDTO
import ru.mesh.expressive.data.model.DistributionMarkValueDTO
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshot
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshotEntry
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import java.time.LocalDate
import java.time.ZoneId

class MarksNotificationAndChangeLogTest {

    @Before
    fun setUp() {
        MarksChangeLogStore.resetForTests()
    }

    private fun epochFor(isoDate: String): Long {
        return LocalDate.parse(isoDate)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli() + 12L * 3600L * 1000L
    }

    // ==================== 1. NORMALIZED DIFFING (ZERO FALSE POSITIVES) ====================

    @Test
    fun `normalized diff produces zero false positives for ISO timestamps, weights, whitespace, reordering and pointCorrected flips`() {
        val oldSubjects = listOf(
            SubjectSummary(
                subject = "Геометрия",
                marks = listOf(
                    MarkItem(
                        id = "101",
                        subject = "Геометрия",
                        value = 5,
                        rawValue = "5",
                        weight = 1.0,
                        date = "2026-12-24",
                        controlFormName = "Контрольная работа",
                        isPointCorrected = false
                    ),
                    MarkItem(
                        id = "102",
                        subject = "Геометрия",
                        value = 4,
                        rawValue = "4",
                        weight = 1.5,
                        date = "2026-12-20T00:00:00",
                        isPointCorrected = true
                    ),
                    MarkItem(
                        id = "103",
                        subject = "Геометрия",
                        value = 2,
                        rawValue = "2.",
                        isPoint = true,
                        pointDate = "2026-12-29",
                        weight = 1.0,
                        date = "2026-12-18"
                    ),
                    MarkItem(
                        id = "",
                        subject = "Геометрия",
                        value = 5,
                        rawValue = "5",
                        weight = 1.0,
                        date = "2026-12-15",
                        controlFormName = "Опрос",
                        topic = "Векторы"
                    )
                )
            )
        )

        // Same marks with ISO T00:00:00 suffix, weight 1.0001 / 1.50, whitespace, flipped isPointCorrected, reordered
        val newSubjects = listOf(
            SubjectSummary(
                subject = "  Геометрия ",
                marks = listOf(
                    MarkItem(
                        id = "",
                        subject = "Геометрия",
                        value = 5,
                        rawValue = "5 ",
                        weight = 1.00,
                        date = "2026-12-15T00:00:00",
                        controlFormName = " опрос ",
                        topic = "векторы"
                    ),
                    MarkItem(
                        id = "103",
                        subject = "Геометрия",
                        value = 2,
                        rawValue = "2.",
                        isPoint = true,
                        pointDate = "2026-12-29T00:00:00",
                        weight = 1.004,
                        date = "2026-12-18T10:30:00Z"
                    ),
                    MarkItem(
                        id = "102",
                        subject = "Геометрия",
                        value = 4,
                        rawValue = "",
                        weight = 1.500,
                        date = "2026-12-20",
                        isPointCorrected = false // flipped from true on regular mark -> MUST NOT fire!
                    ),
                    MarkItem(
                        id = " 101 ",
                        subject = "Геометрия",
                        value = 5,
                        rawValue = "5",
                        weight = 1.0001,
                        date = "2026-12-24T00:00:00",
                        controlFormName = "Контрольная работа",
                        isPointCorrected = true // flipped to true on regular mark -> MUST NOT fire!
                    )
                )
            )
        )

        val diff = MarksChangeLogStore.computeMarksJournalDiff(
            oldSubjects = oldSubjects,
            newSubjects = newSubjects,
            nowMs = epochFor("2026-12-24")
        )
        assertTrue("Expected zero false-positive events, got: $diff", diff.isEmpty())
    }

    @Test
    fun `recordDiff deduplicates identical silent edits repeated within semantic dedup window`() {
        val oldSubjects = listOf(
            SubjectSummary(
                subject = "Физика",
                marks = listOf(MarkItem(id = "50", subject = "Физика", value = 3, rawValue = "3", weight = 1.0, date = "2026-12-20"))
            )
        )
        val newSubjects = listOf(
            SubjectSummary(
                subject = "Физика",
                marks = listOf(MarkItem(id = "50", subject = "Физика", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-20"))
            )
        )

        val t0 = epochFor("2026-12-24")
        val first = MarksChangeLogStore.recordDiff(null, oldSubjects, newSubjects, nowMs = t0)
        val second = MarksChangeLogStore.recordDiff(null, oldSubjects, newSubjects, nowMs = t0 + 5_000L)

        assertEquals(1, first.size)
        assertTrue("Duplicate within 5 min window must be ignored", second.isEmpty())
        assertEquals(1, MarksChangeLogStore.events.value.size)
    }

    // ==================== 2. SILENT-EDIT DETECTION («ОХОТНИК ЗА ТИХИМИ ПРАВКАМИ») ====================

    @Test
    fun `detects value change, weight change, date change, point corrected, retroactive mark and genuine deletion`() {
        val today = "2026-12-24"
        val oldSubjects = listOf(
            SubjectSummary(
                subject = "Алгебра",
                marks = listOf(
                    MarkItem(id = "m_val", subject = "Алгебра", value = 3, rawValue = "3", weight = 1.0, date = "2026-12-20"),
                    MarkItem(id = "m_w", subject = "Алгебра", value = 5, rawValue = "5", weight = 1.0, date = "2026-12-21"),
                    MarkItem(id = "m_date", subject = "Алгебра", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-12"),
                    MarkItem(id = "m_pt", subject = "Алгебра", value = 0, rawValue = ".", isPoint = true, pointDate = "2026-12-28", weight = 1.0, date = "2026-12-19"),
                    MarkItem(id = "m_del", subject = "Алгебра", value = 4, rawValue = "4", weight = 2.0, date = "2026-12-18")
                )
            )
        )

        val newSubjects = listOf(
            SubjectSummary(
                subject = "Алгебра",
                marks = listOf(
                    MarkItem(id = "m_val", subject = "Алгебра", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-20"),
                    MarkItem(id = "m_w", subject = "Алгебра", value = 5, rawValue = "5", weight = 2.0, date = "2026-12-21"),
                    MarkItem(id = "m_date", subject = "Алгебра", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-15"),
                    MarkItem(id = "m_pt", subject = "Алгебра", value = 5, rawValue = "5", isPoint = false, isPointCorrected = true, pointDate = null, weight = 1.0, date = "2026-12-19"),
                    MarkItem(id = "m_retro", subject = "Алгебра", value = 3, rawValue = "3", weight = 1.0, date = "2026-12-10")
                )
            )
        )

        val events = MarksChangeLogStore.computeMarksJournalDiff(
            oldSubjects = oldSubjects,
            newSubjects = newSubjects,
            nowMs = epochFor(today),
            todayIso = today
        )

        assertTrue(events.any { it.type == MarkJournalEventType.VALUE_CHANGED && it.summary == "Оценка изменена: 3 → 4" })
        assertTrue(events.any { it.type == MarkJournalEventType.WEIGHT_CHANGED && it.summary == "Вес изменён: ×1 → ×2" })
        assertTrue(events.any { it.summary == "Дата изменена: 12.12 → 15.12" })
        assertTrue(events.any { it.type == MarkJournalEventType.POINT_CHANGED && it.summary == "Точка исправлена: • → 5" })
        assertTrue(events.any { it.type == MarkJournalEventType.ADDED && it.summary.contains("Выставлена задним числом за 10.12") })
        assertTrue(events.any { it.type == MarkJournalEventType.REMOVED && it.summary == "Оценка удалена: 4 (×2)" })
        assertEquals(6, events.size)
    }

    @Test
    fun `ignores deletions during empty subject marks or partial server sync`() {
        val fullOld = listOf(
            SubjectSummary(
                subject = "История",
                marks = listOf(
                    MarkItem(id = "h1", subject = "История", value = 5, rawValue = "5", date = "2026-12-01"),
                    MarkItem(id = "h2", subject = "История", value = 4, rawValue = "4", date = "2026-12-05")
                )
            ),
            SubjectSummary(
                subject = "Химия",
                marks = listOf(MarkItem(id = "c1", subject = "Химия", value = 4, rawValue = "4", date = "2026-12-02"))
            ),
            SubjectSummary(
                subject = "Физика",
                marks = listOf(MarkItem(id = "p1", subject = "Физика", value = 5, rawValue = "5", date = "2026-12-03"))
            ),
            SubjectSummary(
                subject = "Биология",
                marks = listOf(MarkItem(id = "b1", subject = "Биология", value = 5, rawValue = "5", date = "2026-12-04"))
            )
        )

        // Case A: Subject present with empty marks list (failed subject payload)
        val emptyMarksNew = listOf(
            SubjectSummary(subject = "История", marks = emptyList()),
            fullOld[1],
            fullOld[2],
            fullOld[3]
        )
        val eventsEmptySubj = MarksChangeLogStore.computeMarksJournalDiff(fullOld, emptyMarksNew, nowMs = epochFor("2026-12-24"))
        assertTrue("Empty marks list must NOT trigger REMOVED: $eventsEmptySubj", eventsEmptySubj.none { it.type == MarkJournalEventType.REMOVED })

        // Case B: Partial sync returning only 1 of 4 subjects
        val partialSyncNew = listOf(fullOld[0])
        val eventsPartial = MarksChangeLogStore.computeMarksJournalDiff(fullOld, partialSyncNew, nowMs = epochFor("2026-12-24"))
        assertTrue("Partial subjects sync must NOT trigger REMOVED: $eventsPartial", eventsPartial.none { it.type == MarkJournalEventType.REMOVED })
    }

    // ==================== 3. ACTIVE SEMESTER (1 ПОЛУГОДИЕ) WEIGHTED AVERAGE FIX ====================

    @Test
    fun `semester 1 полугодие average shift uses ONLY active period weighted marks and excludes year period, other semester, dots and non-numeric statuses`() {
        val today = "2026-12-24"
        val semester1MarksBefore = listOf(
            MarkItem(id = "s1_1", subject = "Геометрия", value = 4, rawValue = "4", weight = 1.0, date = "2026-09-15"),
            MarkItem(id = "s1_2", subject = "Геометрия", value = 4, rawValue = "4", weight = 1.0, date = "2026-10-02"),
            MarkItem(id = "s1_3", subject = "Геометрия", value = 4, rawValue = "4", weight = 1.0, date = "2026-10-20"),
            MarkItem(id = "s1_4", subject = "Геометрия", value = 5, rawValue = "5", weight = 1.0, date = "2026-11-05"),
            MarkItem(id = "s1_5", subject = "Геометрия", value = 4, rawValue = "4", weight = 1.0, date = "2026-11-18"),
            MarkItem(id = "s1_6", subject = "Геометрия", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-01"),
            MarkItem(id = "s1_7", subject = "Геометрия", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-10"),
            // Un-expired dot mark -> MUST be excluded from average
            MarkItem(id = "s1_dot", subject = "Геометрия", value = 2, rawValue = "2.", isPoint = true, pointDate = "2026-12-30", weight = 2.0, date = "2026-12-20"),
            // Non-numeric statuses (with default MarkItem.value = 5!) -> MUST be excluded from average
            MarkItem(id = "s1_sm", subject = "Геометрия", value = 5, rawValue = "См", weight = 1.0, date = "2026-12-12"),
            MarkItem(id = "s1_na", subject = "Геометрия", value = 5, rawValue = "Н/А", weight = 1.0, date = "2026-12-14")
        )
        // New weighted mark in 1 полугодие: 5 (×2)
        val newMark = MarkItem(
            id = "s1_new",
            subject = "Геометрия",
            value = 5,
            rawValue = "5",
            weight = 2.0,
            date = "2026-12-24",
            controlFormName = "Контрольная работа"
        )
        // Distractor mark from 2 полугодие (must NOT pollute 1 полугодие average!)
        val semester2Mark = MarkItem(
            id = "s2_1",
            subject = "Геометрия",
            value = 2,
            rawValue = "2",
            weight = 3.0,
            date = "2027-02-10"
        )

        val semester1MarksAfter = semester1MarksBefore + newMark
        val allMarks = semester1MarksAfter + semester2Mark

        val subject = SubjectSummary(
            subject = "Геометрия",
            averageMark = 3.55, // deliberately stale all-year average to verify we never fall back to it
            marks = allMarks,
            periods = listOf(
                SubjectPeriodInfo(
                    title = "1 полугодие",
                    average = 4.33,
                    startDate = "2026-09-01",
                    endDate = "2026-12-31",
                    marks = semester1MarksAfter
                ),
                SubjectPeriodInfo(
                    title = "2 полугодие",
                    average = 2.00,
                    startDate = "2027-01-01",
                    endDate = "2027-05-31",
                    marks = listOf(semester2Mark)
                ),
                // Aggregate year period comes LAST (previously broke lastOrNull!)
                SubjectPeriodInfo(
                    title = "Год",
                    average = 3.55,
                    startDate = "2026-09-01",
                    endDate = "2027-05-31",
                    marks = allMarks
                )
            )
        )

        // Verify "1 полугодие" is NOT falsely treated as an aggregate "Год" period!
        assertFalse(MarksNotificationManager.isAggregatePeriodTitle("1 полугодие"))
        assertFalse(MarksNotificationManager.isAggregatePeriodTitle("2 полугодие"))
        assertTrue(MarksNotificationManager.isAggregatePeriodTitle("Год"))
        assertTrue(MarksNotificationManager.isAggregatePeriodTitle("Учебный год"))

        val shiftWeighted = MarksNotificationManager.computeSubjectAverageShiftForNewMark(
            subj = subject,
            newMark = newMark,
            showWeighted = true,
            todayIso = today
        )
        assertEquals("1 полугодие", shiftWeighted.periodTitle)
        // Before: (4*6 + 5) / 7 = 29 / 7 = 4.142857...
        // After: (29 + 5*2) / (7 + 2) = 39 / 9 = 4.333333...
        assertEquals(29.0 / 7.0, shiftWeighted.beforeAvg!!, 0.0001)
        assertEquals(39.0 / 9.0, shiftWeighted.afterAvg!!, 0.0001)
        assertEquals(
            "Средний по предмету: 4.14 → 4.33 (+0.19)",
            MarksNotificationManager.formatSubjectAverageShiftLine(shiftWeighted)
        )

        // Unweighted mode: Before 29/7 = 4.1428, After (29 + 5) / 8 = 34 / 8 = 4.25
        val shiftUnweighted = MarksNotificationManager.computeSubjectAverageShiftForNewMark(
            subj = subject,
            newMark = newMark,
            showWeighted = false,
            todayIso = today
        )
        assertEquals(29.0 / 7.0, shiftUnweighted.beforeAvg!!, 0.0001)
        assertEquals(34.0 / 8.0, shiftUnweighted.afterAvg!!, 0.0001)
        assertEquals(
            "Средний по предмету: 4.14 → 4.25 (+0.11)",
            MarksNotificationManager.formatSubjectAverageShiftLine(shiftUnweighted)
        )
    }

    // ==================== 4. RICH SUPER-NOTIFICATION FORMATTERS ====================

    @Test
    fun `formatClassHistogramLine formats distributions cleanly and returns null when empty`() {
        val dto = ClassResultsDTO(
            totalStudents = 13,
            marksDistributions = listOf(
                ClassMarksDistributionDTO(numberOfStudents = 2, markValue = DistributionMarkValueDTO(five = 3)),
                ClassMarksDistributionDTO(numberOfStudents = 3, markValue = DistributionMarkValueDTO(five = 5)),
                ClassMarksDistributionDTO(numberOfStudents = 8, markValue = DistributionMarkValueDTO(five = 4)),
                ClassMarksDistributionDTO(numberOfStudents = 0, markValue = DistributionMarkValueDTO(five = 2))
            )
        )
        assertEquals(
            "Класс за работу: 5×3 • 4×8 • 3×2 (всего 13)",
            MarksNotificationManager.formatClassHistogramLine(dto)
        )
        assertNull(MarksNotificationManager.formatClassHistogramLine(null))
        assertNull(MarksNotificationManager.formatClassHistogramLine(ClassResultsDTO(totalStudents = 0, marksDistributions = emptyList())))
    }

    @Test
    fun `resolveClassRankShiftFromSnapshots and formatClassRankShiftLine detect rank climb and drop cleanly`() {
        val snapshots = listOf(
            ClassmateRatingSnapshot(
                dateIso = "2026-12-23",
                period = RatingDeltaPeriod.YEAR,
                entries = listOf(
                    ClassmateRatingSnapshotEntry(personId = "p1", displayName = "Иванов", rankPlace = 6, isCurrentUser = true)
                )
            ),
            ClassmateRatingSnapshot(
                dateIso = "2026-12-24",
                period = RatingDeltaPeriod.YEAR,
                entries = listOf(
                    ClassmateRatingSnapshotEntry(personId = "p1", displayName = "Иванов", rankPlace = 5, isCurrentUser = true)
                )
            )
        )
        val climb = MarksNotificationManager.resolveClassRankShiftFromSnapshots(snapshots)
        assertNotNull(climb)
        assertEquals("Рейтинг класса: #6 → #5 (+1)", MarksNotificationManager.formatClassRankShiftLine(climb))

        val drop = ClassRankShift(previousRank = 5, currentRank = 7)
        assertEquals("Рейтинг класса: #5 → #7 (-2)", MarksNotificationManager.formatClassRankShiftLine(drop))

        val unchanged = ClassRankShift(previousRank = 5, currentRank = 5)
        assertNull(MarksNotificationManager.formatClassRankShiftLine(unchanged))
    }

    @Test
    fun `buildRichMarkNotificationText produces complete Russian multi-line notification with avg shift, rank shift and class histogram`() {
        val headline = MarksNotificationManager.formatMarkHeadline(
            subject = "Геометрия",
            markDisplay = "5",
            weight = 2.0,
            controlForm = "Контрольная работа"
        )
        assertEquals("Геометрия: 5 (×2) — Контрольная работа", headline)

        val rich = MarksNotificationManager.buildRichMarkNotificationText(
            headline = headline,
            subtitle = "Новая оценка",
            avgShift = SubjectAverageShift(beforeAvg = 4.14, afterAvg = 4.28, periodTitle = "1 полугодие"),
            rankShift = ClassRankShift(previousRank = 6, currentRank = 5),
            classResults = ClassResultsDTO(
                totalStudents = 13,
                marksDistributions = listOf(
                    ClassMarksDistributionDTO(numberOfStudents = 3, markValue = DistributionMarkValueDTO(five = 5)),
                    ClassMarksDistributionDTO(numberOfStudents = 8, markValue = DistributionMarkValueDTO(five = 4)),
                    ClassMarksDistributionDTO(numberOfStudents = 2, markValue = DistributionMarkValueDTO(five = 3))
                )
            ),
            showDetails = true,
            showGpaDelta = true
        )

        assertEquals("Геометрия: 5 (×2) — Контрольная работа", rich.title)
        assertTrue(rich.expandedBody.contains("Средний по предмету: 4.14 → 4.28 (+0.14)"))
        assertTrue(rich.expandedBody.contains("Рейтинг класса: #6 → #5 (+1)"))
        assertTrue(rich.expandedBody.contains("Класс за работу: 5×3 • 4×8 • 3×2 (всего 13)"))
    }
}

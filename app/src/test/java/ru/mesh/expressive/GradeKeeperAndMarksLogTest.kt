package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.util.GradeKeeperHelper
import ru.mesh.expressive.util.MarkJournalEventType
import ru.mesh.expressive.util.MarksChangeLogStore
import ru.mesh.expressive.util.computeGradeSafety
import ru.mesh.expressive.util.computeMarksJournalDiff

class GradeKeeperAndMarksLogTest {

    @Before
    fun setUp() {
        MarksChangeLogStore.resetForTests()
    }

    // ==================== #2 GradeKeeperHelper ====================

    @Test
    fun `computeGradeSafety returns null when subject has no marks and zero average`() {
        val emptySubject = SubjectSummary(subject = "Физика", averageMark = 0.0, marks = emptyList())
        assertNull(computeGradeSafety(emptySubject, showWeighted = true))
    }

    @Test
    fun `computeGradeSafety detects danger grade 4 on borderline 5`() {
        // 5 and 4 (weight 1 each) => avg 4.50, grade 5, threshold 4.50.
        // Adding a 4 (w=1) => 13/3 = 4.333 < 4.50 => dangerGrade = 4
        val subject = SubjectSummary(
            subject = "Алгебра",
            marks = listOf(
                MarkItem(id = "1", subject = "Алгебра", value = 5, rawValue = "5", weight = 1.0),
                MarkItem(id = "2", subject = "Алгебра", value = 4, rawValue = "4", weight = 1.0)
            )
        )
        val report = computeGradeSafety(
            subject = subject,
            showWeighted = true,
            thresholdFive = 4.5,
            thresholdFour = 3.5,
            thresholdThree = 2.5
        )
        assertNotNull(report)
        report!!
        assertEquals(4.5, report.currentAvg, 1e-6)
        assertEquals(5, report.currentGradeInt)
        assertEquals(4.5, report.safeThreshold, 1e-6)
        assertEquals(4, report.dangerGrade)
        assertNotNull(report.dangerResultAvg)
        assertEquals(13.0 / 3.0, report.dangerResultAvg!!, 1e-6)
        assertTrue(report.warningText.contains("4"))

        // Control work weight 2 scenarios: (9 + grade*2) / (2 + 2)
        assertEquals(4, report.controlWeight2Scenarios.size)
        val map = report.controlWeight2Scenarios.toMap()
        assertEquals(19.0 / 4.0, map[5]!!, 1e-6)
        assertEquals(17.0 / 4.0, map[4]!!, 1e-6)
        assertEquals(15.0 / 4.0, map[3]!!, 1e-6)
        assertEquals(13.0 / 4.0, map[2]!!, 1e-6)
    }

    @Test
    fun `computeGradeSafety detects danger grade 2 when 4 and 3 are safe`() {
        // Five 5s and two 4s => sum = 33, weight = 7, avg = 4.7143
        // +4 => 37/8 = 4.625 >= 4.5 (safe)
        // +3 => 36/8 = 4.500 >= 4.5 (safe)
        // +2 => 35/8 = 4.375 < 4.5 (danger!)
        val marks = List(5) { idx ->
            MarkItem(id = "5_$idx", subject = "Химия", value = 5, rawValue = "5", weight = 1.0)
        } + List(2) { idx ->
            MarkItem(id = "4_$idx", subject = "Химия", value = 4, rawValue = "4", weight = 1.0)
        }
        val subject = SubjectSummary(subject = "Химия", marks = marks)

        val report = GradeKeeperHelper.computeGradeSafety(subject, showWeighted = true)
        assertNotNull(report)
        report!!
        assertEquals(5, report.currentGradeInt)
        assertEquals(2, report.dangerGrade)
        assertEquals(4.375, report.dangerResultAvg!!, 1e-6)
    }

    @Test
    fun `computeGradeSafety reports no danger when safety cushion survives even a 2`() {
        // Ten 5s => sum = 50, weight = 10, +2 => 52/11 = 4.727 >= 4.5
        val marks = List(10) { idx ->
            MarkItem(id = "m_$idx", subject = "История", value = 5, rawValue = "5", weight = 1.0)
        }
        val subject = SubjectSummary(subject = "История", marks = marks)

        val report = computeGradeSafety(subject, showWeighted = true)
        assertNotNull(report)
        report!!
        assertEquals(5, report.currentGradeInt)
        assertNull(report.dangerGrade)
        assertNull(report.dangerResultAvg)
        assertTrue(report.warningText.contains("запас", ignoreCase = true))
    }

    @Test
    fun `computeGradeSafety respects weighted marks and ignores active non-expired points`() {
        // Active point with future date should be ignored
        val subject = SubjectSummary(
            subject = "Геометрия",
            marks = listOf(
                MarkItem(id = "1", subject = "Геометрия", value = 4, rawValue = "4", weight = 2.0),
                MarkItem(id = "2", subject = "Геометрия", value = 3, rawValue = "3", weight = 1.0),
                MarkItem(
                    id = "3",
                    subject = "Геометрия",
                    value = 2,
                    rawValue = "2.",
                    isPoint = true,
                    pointDate = "2099-12-31",
                    weight = 1.0
                )
            )
        )
        // Weighted sum = 4*2 + 3*1 = 11, total weight = 3 => avg = 3.6667 (grade 4, threshold 3.5)
        // +3 => 14/4 = 3.50 >= 3.5 (safe)
        // +2 => 13/4 = 3.25 < 3.5 (danger = 2)
        val report = computeGradeSafety(subject, showWeighted = true)
        assertNotNull(report)
        report!!
        assertEquals(11.0 / 3.0, report.currentAvg, 1e-6)
        assertEquals(4, report.currentGradeInt)
        assertEquals(2, report.dangerGrade)
        assertEquals(3.25, report.dangerResultAvg!!, 1e-6)

        val line = GradeKeeperHelper.formatControlScenariosLine(report.controlWeight2Scenarios, showWeighted = true)
        assertTrue(line.startsWith("Контрольная ×2:"))
        assertTrue(line.contains("5 →"))
        assertTrue(line.contains("2 →"))
    }

    // ==================== #6 MarksChangeLogStore ====================

    @Test
    fun `computeMarksJournalDiff detects ADDED, REMOVED, VALUE_CHANGED, WEIGHT_CHANGED and POINT_CHANGED`() {
        val oldSubjects = listOf(
            SubjectSummary(
                subject = "Русский язык",
                marks = listOf(
                    MarkItem(id = "m_removed", subject = "Русский язык", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-01", topic = "Диктант"),
                    MarkItem(id = "m_val", subject = "Русский язык", value = 3, rawValue = "3", weight = 1.0, date = "2026-12-02", topic = "Сочинение"),
                    MarkItem(id = "m_weight", subject = "Русский язык", value = 5, rawValue = "5", weight = 1.0, date = "2026-12-03", topic = "Контрольная"),
                    MarkItem(id = "m_point", subject = "Русский язык", value = 2, rawValue = "2.", isPoint = true, pointDate = "2026-12-10", weight = 1.0, date = "2026-12-04")
                )
            )
        )

        val newSubjects = listOf(
            SubjectSummary(
                subject = "Русский язык",
                marks = listOf(
                    MarkItem(id = "m_added", subject = "Русский язык", value = 5, rawValue = "5", weight = 2.0, date = "2026-12-05", topic = "Изложение"),
                    MarkItem(id = "m_val", subject = "Русский язык", value = 4, rawValue = "4", weight = 1.0, date = "2026-12-02", topic = "Сочинение"),
                    MarkItem(id = "m_weight", subject = "Русский язык", value = 5, rawValue = "5", weight = 2.0, date = "2026-12-03", topic = "Контрольная"),
                    MarkItem(id = "m_point", subject = "Русский язык", value = 2, rawValue = "2", isPoint = false, pointDate = null, weight = 1.0, date = "2026-12-04")
                )
            )
        )

        val events = computeMarksJournalDiff(oldSubjects, newSubjects, nowMs = 1_700_000_000_000L)
        val byType = events.associateBy { it.type }

        assertEquals(5, events.size)
        assertTrue(byType.containsKey(MarkJournalEventType.ADDED))
        assertTrue(byType.containsKey(MarkJournalEventType.REMOVED))
        assertTrue(byType.containsKey(MarkJournalEventType.VALUE_CHANGED))
        assertTrue(byType.containsKey(MarkJournalEventType.WEIGHT_CHANGED))
        assertTrue(byType.containsKey(MarkJournalEventType.POINT_CHANGED))

        assertTrue(byType[MarkJournalEventType.REMOVED]!!.summary.contains("4"))
        assertTrue(byType[MarkJournalEventType.VALUE_CHANGED]!!.summary.contains("3 → 4"))
        assertTrue(byType[MarkJournalEventType.WEIGHT_CHANGED]!!.summary.contains("×1 → ×2"))
        assertTrue(byType[MarkJournalEventType.POINT_CHANGED]!!.summary.contains("Точка"))
    }

    @Test
    fun `computeMarksJournalDiff returns empty when old or new subjects list is empty`() {
        val sample = listOf(
            SubjectSummary(
                subject = "Информатика",
                marks = listOf(MarkItem(id = "1", subject = "Информатика", value = 5, rawValue = "5"))
            )
        )
        assertTrue(computeMarksJournalDiff(emptyList(), sample, nowMs = 1000L).isEmpty())
        assertTrue(computeMarksJournalDiff(sample, emptyList(), nowMs = 1000L).isEmpty())
    }

    @Test
    fun `MarksChangeLogStore is null-safe on JVM, caps at 200 events, and round-trips JSON`() {
        val base = listOf(
            SubjectSummary(
                subject = "Биология",
                marks = listOf(MarkItem(id = "base_1", subject = "Биология", value = 4, rawValue = "4"))
            )
        )
        val batchMarks = (1..220).map { idx ->
            MarkItem(id = "new_$idx", subject = "Биология", value = 5, rawValue = "5", date = "2026-12-01")
        }
        val updated = listOf(
            SubjectSummary(
                subject = "Биология",
                marks = base.first().marks + batchMarks
            )
        )

        val recorded = MarksChangeLogStore.recordDiff(
            context = null,
            oldSubjects = base,
            newSubjects = updated,
            nowMs = 1_700_000_000_500L
        )
        assertEquals(220, recorded.size)
        assertEquals(MarksChangeLogStore.MAX_EVENTS, MarksChangeLogStore.events.value.size)

        val json = MarksChangeLogStore.serialize(MarksChangeLogStore.events.value)
        val restored = MarksChangeLogStore.deserialize(json)
        assertEquals(MarksChangeLogStore.MAX_EVENTS, restored.size)
        assertEquals(MarksChangeLogStore.events.value.first(), restored.first())

        MarksChangeLogStore.clear(null)
        assertTrue(MarksChangeLogStore.events.value.isEmpty())
    }
}

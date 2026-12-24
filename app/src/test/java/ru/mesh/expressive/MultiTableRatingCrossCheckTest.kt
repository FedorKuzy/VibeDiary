package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshot
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshotEntry
import ru.mesh.expressive.feature.marks.DatedRatingPoint
import ru.mesh.expressive.feature.marks.InferredMarkPart
import ru.mesh.expressive.feature.marks.OverallAggregationFormula
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod

class MultiTableRatingCrossCheckTest {

    @Before
    fun setUp() {
        ClassmateRatingDeltaStore.resetForTests()
    }

    private fun snap(
        dateIso: String,
        period: RatingDeltaPeriod,
        subjectKey: String,
        vararg entries: ClassmateRatingSnapshotEntry
    ) = ClassmateRatingSnapshot(
        dateIso = dateIso,
        period = period,
        subjectKey = subjectKey,
        entries = entries.toList()
    )

    private fun entry(
        personId: String,
        avg: Double,
        rank: Int = 2,
        name: String = "Иванов Иван",
        profileId: Long = 100L,
        isCurrentUser: Boolean = false
    ) = ClassmateRatingSnapshotEntry(
        personId = personId,
        displayName = name,
        averageMark = avg,
        rankPlace = rank,
        isCurrentUser = isCurrentUser,
        profileId = profileId
    )

    private fun mark(
        subjectId: Long,
        subject: String,
        value: Int,
        weight: Double = 1.0,
        date: String
    ) = MarkItem(
        id = "$subjectId-$date-$value-$weight",
        subject = subject,
        subjectId = subjectId,
        value = value,
        rawValue = value.toString(),
        weight = weight,
        date = date
    )

    // ==================== 1. Ambiguous Subject YEAR disambiguated by Overall MONTH + SEMESTER ====================

    @Test
    fun `ambiguous 4_50 to 4_55 in Subject YEAR is uniquely disambiguated to 5x2 by Overall MONTH and SEMESTER`() {
        // В предметной таблице YEAR скачок 4.50 -> 4.55 имеет несколько точных решений:
        // +5(×1) при N=10 (45/10 -> 50/11=4.55), +5(×2) при N=20 (90/20 -> 100/22=4.55), +5(×3) при N=30 (135/30 -> 150/33=4.55).
        // Одновременно Overall MONTH прыгает 4.00 -> 4.20 (32/8 -> 42/10, строго +5×2 при W_month=8!)
        // и Overall SEMESTER прыгает 4.20 -> 4.26 (105/25 -> 115/27, строго +5×2 при W_sem=25!).
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(202L)
        val pid = "pid-ambig-1"

        // Собственный журнал пользователя задаёт ориентир весов: 8 весов за месяц, 25 за полугодие (без оценок на 12.11)
        val userPhysicsMarks = buildList {
            // 8 весов в последние 30 дней (конец октября / начало ноября)
            repeat(8) { idx ->
                add(mark(202L, "Физика", if (idx < 4) 5 else 4, 1.0, "2025-11-0${(idx % 5) + 1}"))
            }
            // Ещё 12 весов в сентябре-октябре -> итого 20 весов по Физике за год
            repeat(12) { idx ->
                add(mark(202L, "Физика", if (idx < 6) 5 else 4, 1.0, "2025-09-${10 + idx}"))
            }
        }
        val userHistoryMarks = buildList {
            // Ещё 5 весов в полугодии (сентябрь) -> итого 25 весов за полугодие
            repeat(5) { idx ->
                add(mark(303L, "История", 4, 1.0, "2025-09-${10 + idx}"))
            }
        }
        val userSummaries = listOf(
            SubjectSummary(subject = "Физика", subjectId = 202L, marks = userPhysicsMarks),
            SubjectSummary(subject = "История", subjectId = 303L, marks = userHistoryMarks)
        )

        val snapshots = listOf(
            // Subject YEAR: 4.50 -> 4.55
            snap("2025-11-11", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.50)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.55)),
            // Overall MONTH: 4.00 (32/8) -> 4.20 (42/10)
            snap("2025-11-11", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.00)),
            snap("2025-11-12", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.20)),
            // Overall SEMESTER: 4.20 (105/25) -> 4.26 (115/27)
            snap("2025-11-11", RatingDeltaPeriod.SEMESTER, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.20)),
            snap("2025-11-12", RatingDeltaPeriod.SEMESTER, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.26))
        )

        val deltas = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = snapshots,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(subjKey to "Физика")
        )

        assertEquals(1, deltas.size)
        val delta = deltas.first()
        assertTrue(delta.inference.isCrossChecked)
        assertTrue(delta.inference.candidates.isNotEmpty())
        val best = delta.inference.candidates.first()
        assertEquals(listOf(InferredMarkPart(5, 2)), best.marks)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT in delta.evidenceTables)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in delta.evidenceTables)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_SEMESTER in delta.evidenceTables)
    }

    @Test
    fun `subject jump 3_50 to 3_56 eliminates +5x1 and pins +4x3 when Overall MONTH moves down`() {
        // Subject YEAR: 3.50 -> 3.56 (при N=24 подходят +5×1 -> 89/25=3.56 и +4×3 -> 96/27=3.56).
        // Overall MONTH падает 4.33 (26/6) -> 4.22 (38/9): +5×1 имеет ПРОТИВОПОЛОЖНЫЙ знак и отбрасывается!
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(205L)
        val pid = "pid-sign-elim"
        val userMarks = (1..24).map { idx ->
            mark(205L, "Химия", if (idx % 2 == 0) 4 else 3, 1.0, if (idx <= 6) "2025-11-0$idx" else "2025-09-${idx}")
        }
        val userSummaries = listOf(SubjectSummary(subject = "Химия", subjectId = 205L, marks = userMarks))

        val snapshots = listOf(
            snap("2025-11-11", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 3.50)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 3.56)),
            snap("2025-11-11", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.33)),
            snap("2025-11-12", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.22))
        )

        val deltas = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = snapshots,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(subjKey to "Химия")
        )

        assertEquals(1, deltas.size)
        val best = deltas.first().inference.candidates.first()
        assertEquals(listOf(InferredMarkPart(4, 3)), best.marks)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in deltas.first().evidenceTables)
        assertTrue(deltas.first().inference.candidates.none { it.marks == listOf(InferredMarkPart(5, 1)) })
    }

    // ==================== 2. Overall delta attributed to exact Subject table ====================

    @Test
    fun `overall rating delta is attributed to exact changed subject and intersected with Overall Y S M`() {
        val algebraKey = ClassmateRatingDeltaStore.subjectKeyFor(101L)
        val physicsKey = ClassmateRatingDeltaStore.subjectKeyFor(202L)
        val historyKey = ClassmateRatingDeltaStore.subjectKeyFor(303L)
        val pid = "pid-attr"

        val userSummaries = listOf(
            SubjectSummary(
                subject = "Физика",
                subjectId = 202L,
                marks = (1..6).map { i -> mark(202L, "Физика", if (i <= 2) 5 else 4, 1.0, "2025-11-0$i") }
            ),
            SubjectSummary(
                subject = "Алгебра",
                subjectId = 101L,
                marks = (1..2).map { i -> mark(101L, "Алгебра", 4, 1.0, "2025-11-0$i") }
            )
        )

        val snapshots = listOf(
            // Overall YEAR: 4.30 -> 4.33 (+0.03)
            snap("2025-11-11", RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.30)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.33)),
            // Overall SEMESTER: 4.20 -> 4.26 (105/25 -> 115/27)
            snap("2025-11-11", RatingDeltaPeriod.SEMESTER, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.20)),
            snap("2025-11-12", RatingDeltaPeriod.SEMESTER, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.26)),
            // Overall MONTH: 4.00 (32/8) -> 4.20 (42/10) -> +5×2!
            snap("2025-11-11", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.00)),
            snap("2025-11-12", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.20)),
            // Algebra YEAR: flat 4.50 -> 4.50
            snap("2025-11-11", RatingDeltaPeriod.YEAR, algebraKey, entry(pid, 4.50)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, algebraKey, entry(pid, 4.50)),
            // Physics YEAR: changed 4.33 (26/6) -> 4.50 (36/8, +5×2!)
            snap("2025-11-11", RatingDeltaPeriod.YEAR, physicsKey, entry(pid, 4.33)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, physicsKey, entry(pid, 4.50)),
            // History YEAR: flat 4.00 -> 4.00
            snap("2025-11-11", RatingDeltaPeriod.YEAR, historyKey, entry(pid, 4.00)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, historyKey, entry(pid, 4.00))
        )

        val names = mapOf(
            algebraKey to "Алгебра",
            physicsKey to "Физика",
            historyKey to "История"
        )

        val overallDeltas = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = snapshots,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
            subjectSummaries = userSummaries,
            subjectNamesById = names
        )

        assertEquals(1, overallDeltas.size)
        val delta = overallDeltas.first()
        assertEquals(listOf("Физика"), delta.attributedSubjects)
        assertEquals(listOf(InferredMarkPart(5, 2)), delta.inference.candidates.first().marks)
        assertEquals("Физика", delta.inference.candidates.first().attributedSubjectName)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT in delta.evidenceTables)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in delta.evidenceTables)

        // Проверяем также 30-дневную хронологию в режиме Общего рейтинга
        val studentKey = ClassmateRatingDeltaStore.studentKey(pid, 100L, "Иванов Иван")
        val timeline = ClassmateRatingDeltaStore.extractMultiTableStudentHistoryTimeline(
            allSnapshots = snapshots,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
            studentKey = studentKey,
            profileId = 100L,
            displayName = "Иванов Иван",
            subjectSummaries = userSummaries,
            subjectNamesById = names
        )
        assertEquals(1, timeline.size)
        assertEquals("Физика", timeline.first().attributedSubjectName)
        assertTrue(timeline.first().inferredMarksSummary.contains("~5 (×2)"))
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT in timeline.first().evidenceTables)
    }

    // ==================== 3. User's own work-weight calendar breaks ×2 vs ×1+×1 ties ====================

    @Test
    fun `user own mark weights on date cleanly break 5x2 vs 5x1 plus 5x1 tie`() {
        // Переход 4.50 (45/10) -> 4.58 (55/12): математически идентичен для +5(×2) и +5(×1) + +5(×1)!
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(101L)
        val pid = "pid-tie"
        val snapshots = listOf(
            snap("2025-11-11", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.50)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.58))
        )

        val prior10Marks = (1..10).map { i ->
            mark(101L, "Алгебра", if (i <= 5) 5 else 4, 1.0, "2025-10-${10 + i}")
        }

        // Вариант А: у пользователя контрольная веса ×2 на 2025-11-11 (ночное обновление рейтинга на 11-12)
        val userWithWeight2 = listOf(
            SubjectSummary(
                subject = "Алгебра",
                subjectId = 101L,
                marks = prior10Marks + mark(101L, "Алгебра", 5, 2.0, "2025-11-11")
            )
        )
        val deltasW2 = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = snapshots,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            subjectSummaries = userWithWeight2,
            subjectNamesById = mapOf(subjKey to "Алгебра")
        )
        assertEquals(1, deltasW2.size)
        assertEquals(listOf(InferredMarkPart(5, 2)), deltasW2.first().inference.candidates.first().marks)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_USER_JOURNAL in deltasW2.first().evidenceTables)

        // Вариант Б: у пользователя две отдельные оценки веса ×1 + ×1 на 2025-11-12
        val userWithTwoW1 = listOf(
            SubjectSummary(
                subject = "Алгебра",
                subjectId = 101L,
                marks = prior10Marks +
                    mark(101L, "Алгебра", 5, 1.0, "2025-11-12") +
                    mark(101L, "Алгебра", 4, 1.0, "2025-11-12")
            )
        )
        val deltasTwoW1 = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = snapshots,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            subjectSummaries = userWithTwoW1,
            subjectNamesById = mapOf(subjKey to "Алгебра")
        )
        assertEquals(1, deltasTwoW1.size)
        assertEquals(
            listOf(InferredMarkPart(5, 1), InferredMarkPart(5, 1)),
            deltasTwoW1.first().inference.candidates.first().marks
        )
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_USER_JOURNAL in deltasTwoW1.first().evidenceTables)
    }

    // ==================== 4. 30-day pre-window gap never corrupts (S, W) or emits bogus marks ====================

    @Test
    fun `30-day gap 30_09 to 31_10 to 11_11 does not corrupt state or emit bogus marks and solves 11_11 to 13_11 accurately`() {
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(202L)
        val pid = "pid-gap"
        val studentKey = ClassmateRatingDeltaStore.studentKey(pid, 100L, "Иванов Иван")

        // Реальный паттерн МЭШ: редкие снимки в конце месяца (30.09, 31.10) + непрерывное ежедневное окно (11.11..13.11)
        // На 11.11 истинное состояние (S=45, W=10 -> 4.50); 12.11: +5(×2) -> (55, 12 -> 4.58); 13.11: +4(×1) -> (59, 13 -> 4.54)
        val snapshots = listOf(
            snap("2025-09-30", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.00)),
            snap("2025-10-31", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.25)),
            snap("2025-11-11", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.50)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.58)),
            snap("2025-11-13", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.54)),
            // Overall MONTH для непрерывного окна (W_month: 8 -> 10 -> 11)
            snap("2025-11-11", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.00)),
            snap("2025-11-12", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.20)),
            snap("2025-11-13", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.18))
        )

        // Журнал пользователя по Физике: 10 весов до 11.11, +×2 на 12.11, +×1 на 13.11 -> итого 13 весов
        val userMarks = (1..10).map { i ->
            mark(202L, "Физика", if (i <= 5) 5 else 4, 1.0, "2025-10-${10 + i}")
        } + mark(202L, "Физика", 5, 2.0, "2025-11-12") + mark(202L, "Физика", 4, 1.0, "2025-11-13")
        val userSummaries = listOf(SubjectSummary(subject = "Физика", subjectId = 202L, marks = userMarks))

        // 1) Проверка сегментации
        val segments = ClassmateRatingDeltaStore.splitContinuousSegments(
            listOf(
                DatedRatingPoint("2025-09-30", 4.00, 3),
                DatedRatingPoint("2025-10-31", 4.25, 2),
                DatedRatingPoint("2025-11-11", 4.50, 2),
                DatedRatingPoint("2025-11-12", 4.58, 1),
                DatedRatingPoint("2025-11-13", 4.54, 1)
            )
        )
        assertEquals(3, segments.size)
        assertEquals(3, segments.last().points.size)
        assertEquals("2025-11-11", segments.last().points.first().dateIso)

        // 2) Хронология НЕ должна выдавать ложные оценки за 30.09->31.10 или 31.10->11.11
        val timeline = ClassmateRatingDeltaStore.extractMultiTableStudentHistoryTimeline(
            allSnapshots = snapshots,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            studentKey = studentKey,
            profileId = 100L,
            displayName = "Иванов Иван",
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(subjKey to "Физика")
        )
        assertEquals(2, timeline.size)
        // Новейшее первым: 12.11 -> 13.11 (+4×1), затем 11.11 -> 12.11 (+5×2)
        assertEquals("2025-11-12", timeline[0].dateBefore)
        assertEquals("2025-11-13", timeline[0].dateAfter)
        assertTrue(timeline[0].inferredMarksSummary.contains("~4 (×1)"))
        assertEquals("2025-11-11", timeline[1].dateBefore)
        assertEquals("2025-11-12", timeline[1].dateAfter)
        assertTrue(timeline[1].inferredMarksSummary.contains("~5 (×2)"))
        assertTrue(timeline.none { it.dateBefore == "2025-09-30" || it.dateBefore == "2025-10-31" })

        // 3) Многотабличное рассекречивание предмета: точные W=13, S=59 без порчи от 30-дневного разрыва
        val deanon = ClassmateRatingDeltaStore.deAnonymizeSubjectMultiTableFromSnapshots(
            allSnapshots = snapshots,
            subjectId = 202L,
            studentKey = studentKey,
            profileId = 100L,
            displayName = "Иванов Иван",
            period = RatingDeltaPeriod.YEAR,
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(subjKey to "Физика")
        )
        assertTrue(deanon.isValid)
        assertEquals(13, deanon.estimatedWeightSum)
        assertEquals(59, deanon.estimatedWeightedSum)
        assertEquals("2025-11-11", deanon.continuousWindowStartDate)
        assertEquals(2, deanon.skippedLargeGapsCount)
        assertTrue(deanon.inferredTransitionSteps.none { it.contains("30.09") || it.contains("31.10") })
        assertTrue(deanon.inferredTransitionSteps.any { it.contains("12.11") && it.contains("+5 (×2)") })
        assertTrue(deanon.inferredTransitionSteps.any { it.contains("13.11") && it.contains("+4 (×1)") })

        // 4) Если есть ТОЛЬКО редкие снимки 30.09 и 31.10 (gap = 31 дн.), дельты не выдумывают однодневную оценку!
        val sparseOnlyDeltas = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = snapshots.take(2),
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            subjectSummaries = userSummaries
        )
        assertTrue(sparseOnlyDeltas.isEmpty())
    }

    // ==================== 5. Class cohort dominant weight disambiguates individual jump ====================

    @Test
    fun `class cohort dominant weight 2 disambiguates individual classmate jump 4_00 to 4_17`() {
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(404L)

        // 7 одноклассников в классе (N≈10) написали контрольную веса ×2 на 2025-11-12:
        // - 6 одноклассников имеют сдвиги, которые при N≈10 однозначно требуют w=2
        // - Целевой ученик "target" имеет сдвиг 4.00 -> 4.17 (который одиночно допускает +5×1 при N=5 и +5×2 при N=10!)
        val day1 = snap(
            "2025-11-11", RatingDeltaPeriod.YEAR, subjKey,
            entry("c1", 4.50, 1, "Алексеев", 1L), // 45/10 -> +5×2 -> 55/12=4.58
            entry("c2", 4.20, 2, "Борисов", 2L),  // 42/10 -> +5×2 -> 52/12=4.33
            entry("c3", 4.40, 3, "Васильев", 3L), // 44/10 -> +3×2 -> 50/12=4.17
            entry("c4", 4.60, 4, "Григорьев", 4L),// 46/10 -> +4×2 -> 54/12=4.50
            entry("c5", 4.30, 5, "Дмитриев", 5L), // 43/10 -> +3×2 -> 49/12=4.08
            entry("c6", 4.10, 6, "Егоров", 6L),   // 41/10 -> +5×2 -> 51/12=4.25
            entry("target", 4.00, 7, "Петров", 7L) // 40/10 -> +5×2 -> 50/12=4.17
        )
        val day2 = snap(
            "2025-11-12", RatingDeltaPeriod.YEAR, subjKey,
            entry("c1", 4.58, 1, "Алексеев", 1L),
            entry("c2", 4.33, 2, "Борисов", 2L),
            entry("c3", 4.17, 3, "Васильев", 3L),
            entry("c4", 4.50, 4, "Григорьев", 4L),
            entry("c5", 4.08, 5, "Дмитриев", 5L),
            entry("c6", 4.25, 6, "Егоров", 6L),
            entry("target", 4.17, 7, "Петров", 7L)
        )

        // Когортный детектор определяет доминирующий вес класса w = 2
        val cohortSignals = ClassmateRatingDeltaStore.inferCohortSignalsForSubject(
            orderedSubjectSnaps = listOf(day1, day2),
            priorWeightEstimate = 10
        )
        val sig = cohortSignals["2025-11-12"]
        assertNotNull(sig)
        assertEquals(2, sig!!.dominantWeight)
        assertTrue(sig.changedFraction >= 0.99)

        // Без календаря пользователя (только ориентир N=10 по журналу в другие даты) когорта класса
        // однозначно выбирает ~5 (×2) для целевого ученика "target"!
        val userSummaries = listOf(
            SubjectSummary(
                subject = "Биология",
                subjectId = 404L,
                marks = (1..10).map { i -> mark(404L, "Биология", 4, 1.0, "2025-10-${10 + i}") }
            )
        )
        val deltas = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = listOf(day1, day2),
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(subjKey to "Биология")
        )
        val targetDelta = deltas.firstOrNull { it.personId == "target" }
        assertNotNull(targetDelta)
        assertEquals(listOf(InferredMarkPart(5, 2)), targetDelta!!.inference.candidates.first().marks)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_CLASS_COHORT in targetDelta.evidenceTables)
    }

    // ==================== 6. Neutral flat-subject mark confirmed by Overall MONTH + Calibration + Formatting ====================

    @Test
    fun `flat subject average confirms neutral 4x1 via Overall MONTH and calibrates Overall formula`() {
        val subjA = ClassmateRatingDeltaStore.subjectKeyFor(101L)
        val subjB = ClassmateRatingDeltaStore.subjectKeyFor(202L)
        val pid = "pid-neutral"

        // Subject A (Алгебра) плоский 4.00 -> 4.00, Subject B (Физика) плоский 4.80 -> 4.80,
        // но Overall MONTH падает 4.50 (36/8) -> 4.44 (40/9) -> строго +4(×1)!
        val userSummaries = listOf(
            SubjectSummary(
                subject = "Алгебра",
                subjectId = 101L,
                marks = listOf(
                    mark(101L, "Алгебра", 4, 2.0, "2025-11-02"),
                    mark(101L, "Алгебра", 4, 2.0, "2025-11-05"),
                    mark(101L, "Алгебра", 4, 1.0, "2025-11-12")
                )
            ),
            SubjectSummary(
                subject = "Физика",
                subjectId = 202L,
                marks = listOf(
                    mark(202L, "Физика", 5, 2.0, "2025-11-03"),
                    mark(202L, "Физика", 5, 1.0, "2025-11-07")
                )
            )
        )

        val snapshots = listOf(
            snap("2025-11-11", RatingDeltaPeriod.YEAR, subjA, entry(pid, 4.00)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, subjA, entry(pid, 4.00)),
            snap("2025-11-11", RatingDeltaPeriod.YEAR, subjB, entry(pid, 4.80)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, subjB, entry(pid, 4.80)),
            snap("2025-11-11", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.50)),
            snap("2025-11-12", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry(pid, 4.44))
        )

        val deltas = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = snapshots,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjA,
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(subjA to "Алгебра", subjB to "Физика")
        )
        assertEquals(1, deltas.size)
        val neutral = deltas.first()
        assertEquals(0.0, neutral.delta, 1e-6)
        assertEquals(listOf(InferredMarkPart(4, 1)), neutral.inference.candidates.first().marks)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_SUBJECT_NEUTRAL in neutral.evidenceTables)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in neutral.evidenceTables)

        // Самокалибровка формулы общего рейтинга МЭШ:
        // Для userSummaries: Алгебра = 4.00 (w=5, s=20), Физика = 5.00 (w=3, s=15)
        // WEIGHTED_ALL_MARKS = 35/8 = 4.38; AVG_OF_SUBJECT_AVGS = (4.00 + 5.00)/2 = 4.50
        val calWeighted = ClassmateRatingDeltaStore.calibrateOverallFormula(
            subjectSummaries = userSummaries,
            userOverallAvgByPeriod = mapOf(RatingDeltaPeriod.YEAR to 4.38),
            todayIso = "2025-11-12"
        )
        assertEquals(OverallAggregationFormula.WEIGHTED_ALL_MARKS, calWeighted.formula)
        assertEquals(2, calWeighted.activeSubjectsCount)

        val calSubjAvg = ClassmateRatingDeltaStore.calibrateOverallFormula(
            subjectSummaries = userSummaries,
            userOverallAvgByPeriod = mapOf(RatingDeltaPeriod.YEAR to 4.50),
            todayIso = "2025-11-12"
        )
        assertEquals(OverallAggregationFormula.AVG_OF_SUBJECT_AVGS, calSubjAvg.formula)

        // Компактное форматирование таблиц для UI (без «Скрытая работа»!)
        val formattedSubj = ClassmateRatingDeltaStore.formatEvidenceTablesSummary(
            listOf(
                ClassmateRatingDeltaStore.EVIDENCE_SUBJECT,
                ClassmateRatingDeltaStore.EVIDENCE_OVERALL_YEAR,
                ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH,
                ClassmateRatingDeltaStore.EVIDENCE_CLASS_COHORT
            )
        )
        assertEquals("Предмет + Общий (Год/Мес) + Класс", formattedSubj)

        val formattedOverall = ClassmateRatingDeltaStore.formatEvidenceTablesSummary(
            listOf(
                ClassmateRatingDeltaStore.EVIDENCE_OVERALL_YEAR,
                ClassmateRatingDeltaStore.EVIDENCE_OVERALL_SEMESTER,
                ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH
            )
        )
        assertEquals("Год + Полугодие + Месяц", formattedOverall)
        assertFalse(formattedSubj.contains("Скрытая", ignoreCase = true))
    }
}

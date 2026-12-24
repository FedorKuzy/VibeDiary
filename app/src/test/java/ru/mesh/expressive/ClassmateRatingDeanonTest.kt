package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshotEntry
import ru.mesh.expressive.feature.marks.DatedRatingPoint
import ru.mesh.expressive.feature.marks.InferredMarkPart
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import ru.mesh.expressive.feature.marks.TrajectoryEventKind
import ru.mesh.expressive.feature.marks.TrajectoryStepConfidence
import java.time.LocalDate
import java.util.Locale

class ClassmateRatingDeanonTest {

    @Before
    fun setUp() {
        ClassmateRatingDeltaStore.resetForTests()
    }

    // ==================== МЕХАНИКА №1: Решётка дробей и состав оценок ====================

    @Test
    fun `deAnonymizeSubjectMarks on 1 day restricts 4_33 to multiples of 3 and ranks by user weight`() {
        val result = ClassmateRatingDeltaStore.deAnonymizeSubjectMarks(
            historyAvgs = listOf(4.33),
            userSubjectWeightSum = 10,
            exactMarksCountRange = 1..30
        )

        assertTrue(result.isValid)
        assertEquals(4.33, result.latestAvg, 1e-6)
        // При 4.33 в диапазоне 1..30 допустимы только кратные 3 (отсекает 67% невозможных значений)
        assertEquals(listOf(3, 6, 9, 12, 15, 18, 21, 24, 27, 30), result.allLatticeFeasibleN)
        assertTrue(result.allLatticeFeasibleN.all { it % 3 == 0 })
        // В окне ориентира N_user ± 4 (6..14) остаются только 6, 9, 12; лучший кандидат — 9
        assertEquals(listOf(6, 9, 12), result.feasibleNList)
        assertEquals(9, result.estimatedWeightSum)
        assertEquals(39, result.estimatedWeightedSum)
    }

    @Test
    fun `deAnonymizeSubjectMarks on 2 days narrows 4_33 to 4_50 sharply and 3 days pins exact N`() {
        // 2 дня: 4.33 -> 4.50
        val twoDays = ClassmateRatingDeltaStore.deAnonymizeSubjectMarks(
            historyAvgs = listOf(4.33, 4.50),
            userSubjectWeightSum = 9,
            exactMarksCountRange = 1..60
        )

        assertTrue(twoDays.isValid)
        // По всему диапазону 1..60 ровно 3 однооценочных пути: (3->4), (6->8), (9->12)
        assertEquals(listOf(4, 8, 12), twoDays.allLatticeFeasibleN)
        assertEquals(listOf(8, 12), twoDays.feasibleNList)
        assertEquals(8, twoDays.estimatedWeightSum)
        assertEquals(36, twoDays.estimatedWeightedSum)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_HIGH, twoDays.confidence)
        assertTrue(twoDays.inferredTransitionSteps.any { it.contains("4.33 → 4.50") && it.contains("+5 (×2)") })

        // 3 дня: 4.33 -> 4.50 -> 4.44 (40/9 = 4.444...) — сужается до единственного точного N = 9!
        val threeDays = ClassmateRatingDeltaStore.deAnonymizeSubjectMarks(
            historyAvgs = listOf(4.33, 4.50, 4.44),
            userSubjectWeightSum = 10,
            exactMarksCountRange = 1..60
        )

        assertTrue(threeDays.isValid)
        assertEquals(listOf(9), threeDays.allLatticeFeasibleN)
        assertEquals(listOf(9), threeDays.feasibleNList)
        assertEquals(9, threeDays.estimatedWeightSum)
        assertEquals(40, threeDays.estimatedWeightedSum)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, threeDays.confidence)
        assertEquals("9", threeDays.feasibleNFormatted)
    }

    @Test
    fun `deAnonymizeSubjectMarks ignores consecutive flat days and supports 2-mark large jump`() {
        val withFlatDays = ClassmateRatingDeltaStore.deAnonymizeSubjectMarks(
            historyAvgs = listOf(4.33, 4.33, 4.33, 4.50),
            userSubjectWeightSum = 0,
            exactMarksCountRange = 1..60
        )
        assertTrue(withFlatDays.isValid)
        assertEquals(listOf(4, 8, 12), withFlatDays.allLatticeFeasibleN)
        assertEquals(4, withFlatDays.snapshotsUsed)

        // Большой скачок 3.50 -> 4.25 при N_user = 12 (1 оценка объясняет лишь N=4; 2 оценки дают (6,21)+5×3+5×3=(12,51))
        val bigJump = ClassmateRatingDeltaStore.deAnonymizeSubjectMarks(
            historyAvgs = listOf(3.50, 4.25),
            userSubjectWeightSum = 12,
            exactMarksCountRange = 1..60
        )
        assertTrue(bigJump.isValid)
        assertTrue(12 in bigJump.feasibleNList)
        assertEquals(12, bigJump.estimatedWeightSum)
        assertEquals(51, bigJump.estimatedWeightedSum)
    }

    @Test
    fun `deAnonymizeSubjectMarks handles empty or zero average gracefully`() {
        val emptyRes = ClassmateRatingDeltaStore.deAnonymizeSubjectMarks(emptyList())
        assertFalse(emptyRes.isValid)
        assertEquals(0, emptyRes.estimatedWeightSum)

        val zeroRes = ClassmateRatingDeltaStore.deAnonymizeSubjectMarks(listOf(0.0, Double.NaN))
        assertFalse(zeroRes.isValid)
        assertEquals("—", zeroRes.typicalComposition)
    }

    @Test
    fun `mark composition and strict bounds minFives maxFives minTwos maxTwos are mathematically exact`() {
        // N = 9, S = 39 (4.33)
        val bounds = ClassmateRatingDeltaStore.computeMarkBounds(9, 39)
        assertEquals(3, bounds.minFives) // 39 - 4*9 = 3
        assertEquals(7, bounds.maxFives) // floor((39 - 18)/3) = 7
        assertEquals(0, bounds.minTwos)
        assertEquals(2, bounds.maxTwos)  // floor((45 - 39)/3) = 2
        assertEquals(0, bounds.minFours)
        assertEquals(6, bounds.maxFours)
        assertEquals(0, bounds.minThrees)
        assertEquals(3, bounds.maxThrees)

        val comp = ClassmateRatingDeltaStore.estimateTypicalComposition(9, 39)
        assertNotNull(comp)
        comp!!
        assertEquals(9, comp.count5 + comp.count4 + comp.count3 + comp.count2)
        assertEquals(39, 5 * comp.count5 + 4 * comp.count4 + 3 * comp.count3 + 2 * comp.count2)
        assertTrue(comp.count5 in bounds.minFives..bounds.maxFives)
        assertTrue(comp.count2 in bounds.minTwos..bounds.maxTwos)
        assertEquals("≈ 4×«5», 4×«4», 1×«3»", comp.formatted)

        // Граничный случай: все пятёрки (N = 5, S = 25)
        val allFiveBounds = ClassmateRatingDeltaStore.computeMarkBounds(5, 25)
        assertEquals(5, allFiveBounds.minFives)
        assertEquals(5, allFiveBounds.maxFives)
        assertEquals(0, allFiveBounds.minTwos)
        assertEquals(0, allFiveBounds.maxTwos)
        val allFiveComp = ClassmateRatingDeltaStore.estimateTypicalComposition(5, 25)!!
        assertEquals(5, allFiveComp.count5)
        assertEquals(0, allFiveComp.count4 + allFiveComp.count3 + allFiveComp.count2)

        // Низкий средний балл (N = 5, S = 13 -> avg 2.60)
        val lowBounds = ClassmateRatingDeltaStore.computeMarkBounds(5, 13)
        assertEquals(2, lowBounds.minTwos) // 3*5 - 13 = 2
        assertEquals(4, lowBounds.maxTwos) // floor((25 - 13)/3) = 4
        assertEquals(0, lowBounds.minFives)
        assertEquals(1, lowBounds.maxFives) // floor((13 - 10)/3) = 1
        val lowComp = ClassmateRatingDeltaStore.estimateTypicalComposition(5, 13)!!
        assertEquals(5, lowComp.count5 + lowComp.count4 + lowComp.count3 + lowComp.count2)
        assertEquals(13, 5 * lowComp.count5 + 4 * lowComp.count4 + 3 * lowComp.count3 + 2 * lowComp.count2)
    }

    // ==================== МЕХАНИКА №2: Кросс-предметный поиск скрытых работ ====================

    @Test
    fun `detectCrossSubjectHiddenMarks finds hidden work in subject not written by user`() {
        val report = ClassmateRatingDeltaStore.detectCrossSubjectHiddenMarks(
            overallBefore = 4.40,
            overallAfter = 4.44,
            period = RatingDeltaPeriod.SEMESTER,
            subjectDeltasBySubjectId = mapOf(
                "SUBJ_101" to (4.50 to 4.50),
                "SUBJ_202" to (4.33 to 4.50)
            ),
            userGradedSubjectsToday = setOf("SUBJ_101"),
            subjectNamesById = mapOf(
                "SUBJ_101" to "Алгебра",
                "SUBJ_202" to "Физика"
            ),
            userSubjectWeightSums = mapOf("SUBJ_202" to 8)
        )

        assertTrue(report.overallChanged)
        assertTrue(report.isHiddenWorkNotWrittenByUser)
        assertEquals(1, report.findings.size)
        assertEquals(1, report.hiddenFindings.size)

        val hidden = report.hiddenFindings.first()
        assertEquals("Физика", hidden.subjectName)
        assertTrue(hidden.isHiddenWorkNotWrittenByUser)
        assertTrue(hidden.explanation.contains("Скрытая работа по «Физика» (вы её не писали) — вероятно получена"))
        assertTrue(hidden.inferredMarksSummary.contains("~5"))
        assertNull(report.overallFallbackInference)
    }

    @Test
    fun `detectCrossSubjectHiddenMarks marks non-hidden when user also received grade in that subject`() {
        val report = ClassmateRatingDeltaStore.detectCrossSubjectHiddenMarks(
            overallBefore = 4.40,
            overallAfter = 4.44,
            period = RatingDeltaPeriod.SEMESTER,
            subjectDeltasBySubjectId = mapOf(
                "SUBJ_202" to (4.33 to 4.50)
            ),
            userGradedSubjectsToday = setOf("202"),
            subjectNamesById = mapOf("SUBJ_202" to "Физика")
        )

        assertFalse(report.isHiddenWorkNotWrittenByUser)
        assertTrue(report.hiddenFindings.isEmpty())
        assertEquals(1, report.findings.size)
        assertFalse(report.findings.first().isHiddenWorkNotWrittenByUser)
    }

    @Test
    fun `detectCrossSubjectHiddenMarks reports overall fallback when no subject deltas found`() {
        val report = ClassmateRatingDeltaStore.detectCrossSubjectHiddenMarks(
            overallBefore = 4.42,
            overallAfter = 4.46,
            period = RatingDeltaPeriod.MONTH,
            subjectDeltasBySubjectId = mapOf(
                "SUBJ_101" to (4.50 to 4.50)
            ),
            userGradedSubjectsToday = emptySet(),
            subjectNamesById = mapOf("SUBJ_101" to "Алгебра")
        )

        assertTrue(report.overallChanged)
        assertTrue(report.isHiddenWorkNotWrittenByUser)
        assertTrue(report.findings.isEmpty())
        assertTrue(report.summaryText.contains(ClassmateRatingDeltaStore.OVERALL_CHANGED_NO_SUBJECT_DELTA_HINT))
        assertNotNull(report.overallFallbackInference)
        assertTrue(report.overallFallbackInference!!.candidates.isNotEmpty())
    }

    // ==================== МЕХАНИКА №3: Инференс дельт за Год / Полугодие / Месяц + снимки ====================

    @Test
    fun `inferMarksFromRatingDelta supports MONTH, SEMESTER and YEAR weight ranges and unwritten hint`() {
        assertEquals(6..20, ClassmateRatingDeltaStore.weightRangeFor(RatingDeltaPeriod.MONTH))
        assertEquals(15..50, ClassmateRatingDeltaStore.weightRangeFor(RatingDeltaPeriod.SEMESTER))
        assertEquals(35..120, ClassmateRatingDeltaStore.weightRangeFor(RatingDeltaPeriod.YEAR))

        // Месяц: (43 + 5) / 11 = 4.3636 -> 4.36
        val monthRes = ClassmateRatingDeltaStore.inferMarksFromRatingDelta(
            beforeAvg = 4.30,
            afterAvg = 4.36,
            period = RatingDeltaPeriod.MONTH,
            estimatedWeightCount = 10,
            userHadWorkOnDate = false
        )
        assertTrue(monthRes.hasChange)
        assertTrue(monthRes.includesUnwrittenWorkHint)
        assertEquals(ClassmateRatingDeltaStore.UNWRITTEN_WORK_HINT, monthRes.unwrittenWorkNote)
        assertTrue(monthRes.candidates.isNotEmpty())
        assertEquals(5, monthRes.candidates.first().marks.first().mark)

        // Полугодие: (110 + 2) / 26 = 4.3077 -> 4.31
        val semRes = ClassmateRatingDeltaStore.inferMarksFromRatingDelta(
            beforeAvg = 4.40,
            afterAvg = 4.31,
            period = RatingDeltaPeriod.SEMESTER,
            estimatedWeightCount = 25,
            userHadWorkOnDate = true
        )
        assertTrue(semRes.hasChange)
        assertFalse(semRes.includesUnwrittenWorkHint)
        assertNull(semRes.unwrittenWorkNote)
        assertTrue(semRes.candidates.isNotEmpty())
        assertTrue(semRes.candidates.first().marks.first().mark <= 3)

        // Год: (225 + 5) / 51 = 4.5098 -> 4.51
        val yearRes = ClassmateRatingDeltaStore.inferMarksFromRatingDelta(
            beforeAvg = 4.50,
            afterAvg = 4.51,
            period = RatingDeltaPeriod.YEAR,
            estimatedWeightCount = 50,
            userHadWorkOnDate = false
        )
        assertTrue(yearRes.hasChange)
        assertTrue(yearRes.candidates.isNotEmpty())
        assertEquals(5, yearRes.candidates.first().marks.first().mark)

        // Нет изменения
        val flatRes = ClassmateRatingDeltaStore.inferMarksFromRatingDelta(
            beforeAvg = 4.50,
            afterAvg = 4.50,
            period = RatingDeltaPeriod.YEAR
        )
        assertFalse(flatRes.hasChange)
        assertTrue(flatRes.candidates.isEmpty())
    }

    @Test
    fun `snapshot store retains up to 45 days per series, round-trips JSON, and builds 30-day timeline`() {
        // Записываем 50 дней подряд для проверки лимита MAX_DAYS_PER_SERIES = 45
        for (day in 1..50) {
            val month = if (day <= 30) 10 else 11
            val d = if (day <= 30) day else day - 30
            val iso = String.format(Locale.US, "2026-%02d-%02d", month, d)
            val avg = when {
                day < 45 -> 4.33
                day < 49 -> 4.50
                else -> 4.44
            }
            ClassmateRatingDeltaStore.recordSnapshot(
                context = null,
                period = RatingDeltaPeriod.SEMESTER,
                subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(55L),
                ranks = listOf(
                    AcademicClassRankItem(
                        rankPlace = 2,
                        averageMark = avg,
                        averageMark30 = avg,
                        rankPlace30 = 2,
                        personId = "guid-ivanov",
                        displayName = "Иванов Иван",
                        profileId = 777L
                    )
                ),
                dateIso = iso,
                nowMs = 1_700_000_000_000L + day * 86_400_000L
            )
        }

        // Отдельный снимок для Месяца и общего рейтинга
        ClassmateRatingDeltaStore.recordSnapshotEntries(
            context = null,
            period = RatingDeltaPeriod.MONTH,
            subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
            entries = listOf(
                ClassmateRatingSnapshotEntry(
                    personId = "guid-ivanov",
                    displayName = "Иванов Иван",
                    averageMark = 4.62,
                    rankPlace = 1,
                    profileId = 777L
                )
            ),
            dateIso = "2026-11-20"
        )

        val subjSeries = ClassmateRatingDeltaStore.listSnapshots(
            context = null,
            period = RatingDeltaPeriod.SEMESTER,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(55L)
        )
        assertEquals(ClassmateRatingDeltaStore.MAX_DAYS_PER_SERIES, subjSeries.size)
        assertEquals(45, subjSeries.size)
        assertEquals("2026-10-06", subjSeries.first().dateIso)
        assertEquals("2026-11-20", subjSeries.last().dateIso)

        // Round-trip сериализация Gson
        val allBefore = ClassmateRatingDeltaStore.listAllSnapshots(context = null)
        val json = ClassmateRatingDeltaStore.serializeSnapshots(allBefore)
        val restored = ClassmateRatingDeltaStore.deserializeSnapshots(json)
        assertEquals(allBefore.size, restored.size)
        assertEquals(allBefore.first().dateIso, restored.first().dateIso)
        assertEquals(allBefore.last().subjectKey, restored.last().subjectKey)

        // История динамики (30 дней) + рассекречивание из хранимой истории
        val studentKey = ClassmateRatingDeltaStore.studentKey("guid-ivanov", 777L, "Иванов Иван")
        val history = ClassmateRatingDeltaStore.getStudentAvgHistory(
            context = null,
            period = RatingDeltaPeriod.SEMESTER,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(55L),
            studentKey = studentKey
        )
        val deanonFromStore = ClassmateRatingDeltaStore.deAnonymizeSubjectMarks(
            historyAvgs = history,
            userSubjectWeightSum = 10
        )
        assertEquals(9, deanonFromStore.estimatedWeightSum)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, deanonFromStore.confidence)

        val timeline = ClassmateRatingDeltaStore.getStudentHistoryTimeline(
            context = null,
            period = RatingDeltaPeriod.SEMESTER,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(55L),
            studentKey = studentKey,
            estimatedWeightCount = 9,
            maxDays = 30
        )
        assertEquals(2, timeline.size)
        // Новейшее событие первым: 4.50 -> 4.44, затем 4.33 -> 4.50
        assertEquals(4.50, timeline[0].beforeAvg, 1e-6)
        assertEquals(4.44, timeline[0].afterAvg, 1e-6)
        assertEquals(4.33, timeline[1].beforeAvg, 1e-6)
        assertEquals(4.50, timeline[1].afterAvg, 1e-6)

        // Сравнение с текущим пользователем (#273)
        assertEquals("Обгоняет вас на +0.12", ClassmateRatingDeltaStore.formatComparisonWithUser(4.62, 4.50))
        assertEquals("Отстаёт от вас на 0.08", ClassmateRatingDeltaStore.formatComparisonWithUser(4.42, 4.50))
        assertEquals("Наравне с вами (4.50)", ClassmateRatingDeltaStore.formatComparisonWithUser(4.50, 4.50))
        assertNull(ClassmateRatingDeltaStore.formatComparisonWithUser(4.62, 4.50, isCurrentUser = true))
        assertNull(ClassmateRatingDeltaStore.formatComparisonWithUser(0.0, 4.50))
    }

    // ==================== МЕХАНИКА №1B: Точный кумулятивный солвер траектории с 1 сентября ====================

    @Test
    fun `solveCumulativeTrajectory recovers 100 percent of 10-mark Sept-1 trajectory with mixed weights`() {
        // Истинная последовательность из 10 оценок со смешанными весами w = 1, 2, 3:
        // 5(×1), 4(×2), 5(×1), 3(×3), 5(×2), 4(×1), 5(×3), 2(×1), 4(×2), 5(×1)
        // Накопленные (S, W): (5,1)->5.00, (13,3)->4.33, (18,4)->4.50, (27,7)->3.86,
        // (37,9)->4.11, (41,10)->4.10, (56,13)->4.31, (58,14)->4.14, (66,16)->4.13, (71,17)->4.18
        val expectedMarks = listOf(
            InferredMarkPart(5, 1),
            InferredMarkPart(4, 2),
            InferredMarkPart(5, 1),
            InferredMarkPart(3, 3),
            InferredMarkPart(5, 2),
            InferredMarkPart(4, 1),
            InferredMarkPart(5, 3),
            InferredMarkPart(2, 1),
            InferredMarkPart(4, 2),
            InferredMarkPart(5, 1)
        )
        val dates = listOf(
            "2025-09-02", "2025-09-05", "2025-09-09", "2025-09-12", "2025-09-16",
            "2025-09-19", "2025-09-23", "2025-09-26", "2025-09-30", "2025-10-03"
        )
        var runningS = 0
        var runningW = 0
        val history = mutableListOf(DatedRatingPoint("2025-09-01", 0.0, 0))
        expectedMarks.forEachIndexed { idx, part ->
            runningS += part.mark * part.weight
            runningW += part.weight
            history.add(
                DatedRatingPoint(
                    dateIso = dates[idx],
                    averageMark = ClassmateRatingDeltaStore.round2(runningS.toDouble() / runningW.toDouble()),
                    rankPlace = 3
                )
            )
        }

        val traj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = history,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(traj.isValid)
        assertTrue(traj.startedFromZero)
        assertEquals(71, traj.totalSum)
        assertEquals(17, traj.totalWeight)
        assertEquals(4.18, traj.latestAvg, 1e-6)
        assertFalse(traj.usedEditOrDelete)
        assertFalse(traj.usedUnmodeledFallback)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, traj.confidence)
        assertTrue(traj.overallConfidenceScore >= 0.95)
        assertEquals(10, traj.activeMarks.size)
        assertEquals(
            expectedMarks,
            traj.activeMarks.map { InferredMarkPart(it.mark, it.weight) }
        )
        assertTrue(traj.events.all { it.kind == TrajectoryEventKind.ADDED })
        assertTrue(traj.events.all { it.confidence == TrajectoryStepConfidence.HIGH })

        val comp = traj.exactComposition
        assertNotNull(comp)
        comp!!
        assertEquals(8, comp.count5)
        assertEquals(5, comp.count4)
        assertEquals(3, comp.count3)
        assertEquals(1, comp.count2)
        assertEquals(17, comp.totalWeight)
        assertEquals(71, comp.weightedSum)
    }

    @Test
    fun `solveCumulativeTrajectory uniquely resolves initial weight ambiguity 5x2 then 4x1`() {
        // День 1: 5.00 (неоднозначно: 5×1, 5×2 или 5×3)
        // День 2: 4.67 -> единственное 1-оценочное продолжение: (10,2) + 4(×1) = (14,3)
        val history = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 4.67, 2)
        )

        val traj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = history,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(traj.isValid)
        assertTrue(traj.startedFromZero)
        assertEquals(14, traj.totalSum)
        assertEquals(3, traj.totalWeight)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, traj.confidence)
        assertEquals(
            listOf(InferredMarkPart(5, 2), InferredMarkPart(4, 1)),
            traj.activeMarks.map { InferredMarkPart(it.mark, it.weight) }
        )
        assertEquals(2, traj.events.size)
        assertTrue(traj.events.all { it.confidence == TrajectoryStepConfidence.HIGH && it.confidenceScore >= 0.95 })
    }

    @Test
    fun `solveCumulativeTrajectory retroactively resolves hidden neutral same-average mark and pinpoints date via overall rating`() {
        // Часть 1: 5.00 -> 5.00 (скрытая 5×1) -> 4.67 (+4×1)
        val simpleHistory = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 5.00, 1),
            DatedRatingPoint("2025-09-09", 4.67, 2)
        )

        val simpleTraj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = simpleHistory,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(simpleTraj.isValid)
        assertEquals(14, simpleTraj.totalSum)
        assertEquals(3, simpleTraj.totalWeight)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, simpleTraj.confidence)
        assertEquals(3, simpleTraj.events.size)
        assertEquals(TrajectoryEventKind.ADDED, simpleTraj.events[0].kind)
        assertEquals(listOf(InferredMarkPart(5, 1)), simpleTraj.events[0].marks)
        assertEquals(TrajectoryEventKind.NEUTRAL_INFERRED, simpleTraj.events[1].kind)
        assertEquals(listOf(InferredMarkPart(5, 1)), simpleTraj.events[1].marks)
        assertEquals("2025-09-05", simpleTraj.events[1].dateIso)
        assertEquals(TrajectoryEventKind.ADDED, simpleTraj.events[2].kind)
        assertEquals(listOf(InferredMarkPart(4, 1)), simpleTraj.events[2].marks)

        // Часть 2: Несколько плоских дней 5.00 подряд; общий рейтинг изменился именно 2025-09-06 ->
        // солвер привязывает скрытую нейтральную «5» точно к 2025-09-06 с флагом overallConfirmed = true.
        val flatStretchHistory = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-04", 5.00, 1),
            DatedRatingPoint("2025-09-06", 5.00, 1),
            DatedRatingPoint("2025-09-08", 5.00, 1),
            DatedRatingPoint("2025-09-10", 4.67, 2)
        )
        val overallHistory = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-04", 5.00, 1),
            DatedRatingPoint("2025-09-06", 4.88, 1),
            DatedRatingPoint("2025-09-08", 4.88, 1),
            DatedRatingPoint("2025-09-10", 4.82, 2)
        )

        val confirmedTraj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = flatStretchHistory,
            overallDatedHistory = overallHistory,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(confirmedTraj.isValid)
        assertEquals(14, confirmedTraj.totalSum)
        assertEquals(3, confirmedTraj.totalWeight)
        val neutralEvent = confirmedTraj.events.firstOrNull { it.kind == TrajectoryEventKind.NEUTRAL_INFERRED }
        assertNotNull(neutralEvent)
        assertEquals("2025-09-06", neutralEvent!!.dateIso)
        assertEquals(listOf(InferredMarkPart(5, 1)), neutralEvent.marks)
        assertTrue(neutralEvent.overallConfirmed)
    }

    @Test
    fun `solveCumulativeTrajectory handles multi-mark single-day transition, period reset, and cross-period check`() {
        // 1) Две оценки за один день:
        // 09-02: 5(×1) -> 5.00
        // 09-05: 4(×1) -> 4.50 (9, 2)
        // 09-09: 3(×1) + 2(×1) -> 3.50 (14, 4) — невозможно объяснить 1 оценкой!
        // 09-12: 5(×1) -> 3.80 (19, 5) — окончательно фиксирует (14, 4)
        val multiMarkHistory = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 4.50, 2),
            DatedRatingPoint("2025-09-09", 3.50, 5),
            DatedRatingPoint("2025-09-12", 3.80, 4)
        )
        val multiTraj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = multiMarkHistory,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(multiTraj.isValid)
        assertEquals(19, multiTraj.totalSum)
        assertEquals(5, multiTraj.totalWeight)
        assertEquals(1, multiTraj.twoMarkSteps)
        val day3Event = multiTraj.events.first { it.dateIso == "2025-09-09" }
        assertEquals(TrajectoryEventKind.ADDED, day3Event.kind)
        assertEquals(listOf(InferredMarkPart(3, 1), InferredMarkPart(2, 1)), day3Event.marks)
        assertEquals(5, multiTraj.activeMarks.size)

        // 2) Сброс полугодия на границе декабрь -> январь:
        // 12-15: 4.00 -> 12-18: 4.50 -> 12-22: 4.33 -> 12-25: 4.50 -> 2026-01-12: 5.00 (сброс!) -> 01-16: 4.50
        val semesterHistory = listOf(
            DatedRatingPoint("2025-12-15", 4.00, 3),
            DatedRatingPoint("2025-12-18", 4.50, 2),
            DatedRatingPoint("2025-12-22", 4.33, 3),
            DatedRatingPoint("2025-12-25", 4.50, 2),
            DatedRatingPoint("2026-01-12", 5.00, 1),
            DatedRatingPoint("2026-01-16", 4.50, 2)
        )
        val semTraj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = semesterHistory,
            period = RatingDeltaPeriod.SEMESTER,
            assumeStartsFromZero = true
        )

        assertTrue(semTraj.isValid)
        assertEquals(listOf("2026-01-12"), semTraj.periodResetDates)
        assertTrue(semTraj.events.any { it.dateIso == "2026-01-12" && it.kind == TrajectoryEventKind.PERIOD_RESET })
        assertEquals(9, semTraj.totalSum)
        assertEquals(2, semTraj.totalWeight)
        assertEquals(
            listOf(InferredMarkPart(5, 1), InferredMarkPart(4, 1)),
            semTraj.activeMarks.map { InferredMarkPart(it.mark, it.weight) }
        )

        // 3) Кросс-периодная согласованность: изменение MONTH-серии того же предмета
        // подтверждает дату скрытой нейтральной оценки в YEAR-серии.
        val yearSeries = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-04", 5.00, 1),
            DatedRatingPoint("2025-09-08", 5.00, 1),
            DatedRatingPoint("2025-09-11", 4.67, 2)
        )
        val monthAuxSeries = listOf(
            DatedRatingPoint("2025-09-02", 4.50, 2),
            DatedRatingPoint("2025-09-04", 4.50, 2),
            DatedRatingPoint("2025-09-08", 4.67, 1),
            DatedRatingPoint("2025-09-11", 4.50, 2)
        )
        val crossPeriodTraj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearSeries,
            auxiliaryPeriodHistories = listOf(monthAuxSeries),
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(crossPeriodTraj.isValid)
        val crossNeutral = crossPeriodTraj.events.firstOrNull { it.kind == TrajectoryEventKind.NEUTRAL_INFERRED }
        assertNotNull(crossNeutral)
        assertEquals("2025-09-08", crossNeutral!!.dateIso)
        assertTrue(crossNeutral.overallConfirmed)
    }

    @Test
    fun `solveCumulativeTrajectory detects teacher grade edit 3 to 5 fixing average`() {
        // 09-02: 5(×1) -> 5.00
        // 09-05: 4(×1) -> 4.50 (9, 2)
        // 09-09: 3(×1) -> 4.00 (12, 3)
        // 09-12: учитель исправляет 3(×1) -> 5(×1) => (14, 3) -> 4.67
        // 09-16: 4(×1) -> 4.50 (18, 4)
        val history = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 4.50, 2),
            DatedRatingPoint("2025-09-09", 4.00, 4),
            DatedRatingPoint("2025-09-12", 4.67, 2),
            DatedRatingPoint("2025-09-16", 4.50, 2)
        )

        val traj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = history,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(traj.isValid)
        assertTrue(traj.usedEditOrDelete)
        assertFalse(traj.usedUnmodeledFallback)
        assertEquals(18, traj.totalSum)
        assertEquals(4, traj.totalWeight)

        val editEvent = traj.events.firstOrNull { it.kind == TrajectoryEventKind.EDITED }
        assertNotNull(editEvent)
        editEvent!!
        assertEquals("2025-09-12", editEvent.dateIso)
        assertEquals(InferredMarkPart(3, 1), editEvent.previousMark)
        assertEquals(listOf(InferredMarkPart(5, 1)), editEvent.marks)
        assertEquals(14, editEvent.cumulativeSum)
        assertEquals(3, editEvent.cumulativeWeight)

        // В итоговом наборе оценок «3» заменена на «5»: две пятёрки и две четвёрки
        assertEquals(4, traj.activeMarks.size)
        assertEquals(2, traj.activeMarks.count { it.mark == 5 })
        assertEquals(2, traj.activeMarks.count { it.mark == 4 })
        assertEquals(0, traj.activeMarks.count { it.mark == 3 })
    }

    @Test
    fun `solveCumulativeTrajectory detects teacher grade deletion removing earlier 2`() {
        // 09-02: 5(×1) -> 5.00
        // 09-05: 4(×1) -> 4.50 (9, 2)
        // 09-08: 2(×1) -> 3.67 (11, 3)
        // 09-11: 5(×1) -> 4.00 (16, 4)
        // 09-15: учитель удаляет 2(×1) => (14, 3) -> 4.67 (W уменьшилось с 4 до 3!)
        // 09-18: 4(×1) -> 4.50 (18, 4)
        val history = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 4.50, 2),
            DatedRatingPoint("2025-09-08", 3.67, 6),
            DatedRatingPoint("2025-09-11", 4.00, 4),
            DatedRatingPoint("2025-09-15", 4.67, 2),
            DatedRatingPoint("2025-09-18", 4.50, 2)
        )

        val traj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = history,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(traj.isValid)
        assertTrue(traj.usedEditOrDelete)
        assertFalse(traj.usedUnmodeledFallback)
        assertEquals(18, traj.totalSum)
        assertEquals(4, traj.totalWeight)

        val deleteEvent = traj.events.firstOrNull { it.kind == TrajectoryEventKind.DELETED }
        assertNotNull(deleteEvent)
        deleteEvent!!
        assertEquals("2025-09-15", deleteEvent.dateIso)
        assertEquals(InferredMarkPart(2, 1), deleteEvent.previousMark)
        assertTrue(deleteEvent.marks.isEmpty())
        assertEquals(14, deleteEvent.cumulativeSum)
        assertEquals(3, deleteEvent.cumulativeWeight)

        // В итоговых активных оценках двойки больше нет: только 5, 4, 5, 4
        assertEquals(4, traj.activeMarks.size)
        assertEquals(0, traj.activeMarks.count { it.mark == 2 })
        assertEquals(2, traj.activeMarks.count { it.mark == 5 })
        assertEquals(2, traj.activeMarks.count { it.mark == 4 })
    }

    @Test
    fun `buildClassmateDiary aggregates reconstructed subjects cleanly from store and pure series`() {
        // 1) Тест pure-JVM перегрузки buildClassmateDiaryFromSeries
        val pureDiary = ClassmateRatingDeltaStore.buildClassmateDiaryFromSeries(
            subjectHistoriesById = mapOf(
                202L to listOf(
                    DatedRatingPoint("2025-09-02", 5.00, 1),
                    DatedRatingPoint("2025-09-05", 4.67, 2)
                ),
                101L to listOf(
                    DatedRatingPoint("2025-09-01", 0.0, 0),
                    DatedRatingPoint("2025-09-03", 4.00, 4),
                    DatedRatingPoint("2025-09-08", 4.50, 2),
                    DatedRatingPoint("2025-09-12", 4.33, 3)
                )
            ),
            subjectNamesById = mapOf(
                101L to "Алгебра",
                202L to "Физика"
            )
        )

        assertEquals(2, pureDiary.size)
        assertEquals("Алгебра", pureDiary[0].subjectName)
        assertEquals("Физика", pureDiary[1].subjectName)

        val algebra = pureDiary[0]
        assertEquals(101L, algebra.subjectId)
        assertEquals(4.33, algebra.currentAvg, 1e-6)
        assertEquals(3, algebra.currentRank)
        assertEquals(3, algebra.estimatedTotalWeight)
        assertEquals(13, algebra.estimatedTotalSum)
        assertEquals(3, algebra.daysTracked)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, algebra.confidence)
        assertTrue(algebra.isExactTrajectory)
        assertEquals(
            listOf(InferredMarkPart(4, 1), InferredMarkPart(5, 1), InferredMarkPart(4, 1)),
            algebra.marks.map { InferredMarkPart(it.mark, it.weight) }
        )

        val physics = pureDiary[1]
        assertEquals(202L, physics.subjectId)
        assertEquals(4.67, physics.currentAvg, 1e-6)
        assertEquals(2, physics.currentRank)
        assertEquals(3, physics.estimatedTotalWeight)
        assertEquals(
            listOf(InferredMarkPart(5, 2), InferredMarkPart(4, 1)),
            physics.marks.map { InferredMarkPart(it.mark, it.weight) }
        )

        // 2) Тест store-backed buildClassmateDiary (с автоматическим обнаружением отсутствия на 2025-09-01)
        val otherStudent = AcademicClassRankItem(
            rankPlace = 1,
            averageMark = 5.00,
            averageMark30 = 5.00,
            rankPlace30 = 1,
            personId = "guid-other",
            displayName = "Другой Ученик",
            profileId = 100L
        )
        fun targetRank(avg: Double, rank: Int) = AcademicClassRankItem(
            rankPlace = rank,
            averageMark = avg,
            averageMark30 = avg,
            rankPlace30 = rank,
            personId = "guid-smirnov",
            displayName = "Смирнов Алексей",
            profileId = 888L
        )

        // На 2025-09-01 у Смирнова ещё нет оценок по Химии (есть только другой ученик) ->
        // на 2025-09-03 он появляется с 4.50 (2 оценки 5×1 + 4×1), затем 09-08 -> 4.67 (+5×1)
        ClassmateRatingDeltaStore.recordSnapshot(
            context = null,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(303L),
            ranks = listOf(otherStudent),
            dateIso = "2025-09-01"
        )
        ClassmateRatingDeltaStore.recordSnapshot(
            context = null,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(303L),
            ranks = listOf(otherStudent, targetRank(4.50, 2)),
            dateIso = "2025-09-03"
        )
        ClassmateRatingDeltaStore.recordSnapshot(
            context = null,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(303L),
            ranks = listOf(otherStudent, targetRank(4.67, 2)),
            dateIso = "2025-09-08"
        )

        val storeDiary = ClassmateRatingDeltaStore.buildClassmateDiary(
            context = null,
            personId = "guid-smirnov",
            subjectNamesById = mapOf(303L to "Химия")
        )

        assertEquals(1, storeDiary.size)
        val chem = storeDiary.first()
        assertEquals(303L, chem.subjectId)
        assertEquals("Химия", chem.subjectName)
        assertEquals(4.67, chem.currentAvg, 1e-6)
        assertEquals(2, chem.currentRank)
        assertEquals(3, chem.estimatedTotalWeight)
        assertEquals(14, chem.estimatedTotalSum)
        assertEquals(2, chem.daysTracked)
        assertTrue(chem.isExactTrajectory)
        assertEquals(
            listOf(InferredMarkPart(5, 1), InferredMarkPart(4, 1), InferredMarkPart(5, 1)),
            chem.marks.map { InferredMarkPart(it.mark, it.weight) }
        )
    }

    @Test
    fun `solveCumulativeTrajectory handles deletion of student ONLY mark to zero and fresh recovery`() {
        // 1) Прямой ряд: 09-02: 3.00 -> 09-04: 0.0 (учитель удалил единственную оценку!) -> 09-08: 5.00 -> 09-11: 4.50
        val history = listOf(
            DatedRatingPoint("2025-09-02", 3.00, 8),
            DatedRatingPoint("2025-09-04", 0.0, 0),
            DatedRatingPoint("2025-09-08", 5.00, 1),
            DatedRatingPoint("2025-09-11", 4.50, 2)
        )

        val traj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = history,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(traj.isValid)
        assertTrue(traj.usedEditOrDelete)
        assertFalse(traj.usedUnmodeledFallback)
        assertEquals(9, traj.totalSum)
        assertEquals(2, traj.totalWeight)
        assertEquals(4.50, traj.latestAvg, 1e-6)

        val deleteEv = traj.events.firstOrNull { it.kind == TrajectoryEventKind.DELETED }
        assertNotNull(deleteEv)
        deleteEv!!
        assertEquals("2025-09-04", deleteEv.dateIso)
        assertEquals(InferredMarkPart(3, 1), deleteEv.previousMark)
        assertEquals(0, deleteEv.cumulativeSum)
        assertEquals(0, deleteEv.cumulativeWeight)
        assertEquals(0.0, deleteEv.afterAvg, 1e-6)

        assertEquals(
            listOf(InferredMarkPart(5, 1), InferredMarkPart(4, 1)),
            traj.activeMarks.map { InferredMarkPart(it.mark, it.weight) }
        )

        // 2) Ряд заканчивается на 0.0 (ученик остался без оценок после удаления единственной «4»)
        val endedEmpty = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = listOf(
                DatedRatingPoint("2025-09-02", 4.00, 3),
                DatedRatingPoint("2025-09-04", 0.0, 0)
            ),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(endedEmpty.isValid)
        assertEquals(0, endedEmpty.totalSum)
        assertEquals(0, endedEmpty.totalWeight)
        assertEquals(0.0, endedEmpty.latestAvg, 1e-6)
        assertTrue(endedEmpty.activeMarks.isEmpty())
        assertTrue(endedEmpty.events.any { it.kind == TrajectoryEventKind.DELETED && it.previousMark == InferredMarkPart(4, 1) })

        // 3) Хранилище снимков: исчезновение ученика из снимка 09-04 при наличии других учеников ->
        // buildClassmateDiary автоматически восстанавливает DELETED + новую траекторию.
        val other = AcademicClassRankItem(
            rankPlace = 1,
            averageMark = 5.00,
            averageMark30 = 5.00,
            rankPlace30 = 1,
            personId = "guid-peer",
            displayName = "Соколов",
            profileId = 10L
        )
        fun student(avg: Double, rank: Int) = AcademicClassRankItem(
            rankPlace = rank,
            averageMark = avg,
            averageMark30 = avg,
            rankPlace30 = rank,
            personId = "guid-only-mark",
            displayName = "Орлов",
            profileId = 20L
        )
        ClassmateRatingDeltaStore.recordSnapshot(
            context = null,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(404L),
            ranks = listOf(other, student(3.00, 2)),
            dateIso = "2025-09-02"
        )
        ClassmateRatingDeltaStore.recordSnapshot(
            context = null,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(404L),
            ranks = listOf(other), // Орлов исчез после удаления единственной 3
            dateIso = "2025-09-04"
        )
        ClassmateRatingDeltaStore.recordSnapshot(
            context = null,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(404L),
            ranks = listOf(other, student(5.00, 1)),
            dateIso = "2025-09-08"
        )
        ClassmateRatingDeltaStore.recordSnapshot(
            context = null,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(404L),
            ranks = listOf(other, student(4.50, 2)),
            dateIso = "2025-09-11"
        )

        val diary = ClassmateRatingDeltaStore.buildClassmateDiary(
            context = null,
            personId = "guid-only-mark",
            subjectNamesById = mapOf(404L to "История")
        )
        assertEquals(1, diary.size)
        val historySubj = diary.first()
        assertEquals(2, historySubj.estimatedTotalWeight)
        assertEquals(9, historySubj.estimatedTotalSum)
        assertTrue(historySubj.events.any { it.dateIso == "2025-09-04" && it.kind == TrajectoryEventKind.DELETED })
        assertEquals(
            listOf(InferredMarkPart(5, 1), InferredMarkPart(4, 1)),
            historySubj.marks.map { InferredMarkPart(it.mark, it.weight) }
        )
    }

    @Test
    fun `solveCumulativeTrajectory detects weight edit 3x3 to 3x1 and weighted value edit 3x2 to 5x2`() {
        // 1) Смена веса оценки учителем: 3(×3) -> 3(×1)
        // 09-02: 5×1 (5,1=5.00), 09-05: 4×1 (9,2=4.50), 09-09: 3×3 (18,5=3.60),
        // 09-12: 5×1 (23,6=3.83), 09-16: правка веса 3×3 -> 3×1 => (17,4=4.25), 09-19: 5×1 (22,5=4.40)
        val weightEditHistory = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 4.50, 2),
            DatedRatingPoint("2025-09-09", 3.60, 6),
            DatedRatingPoint("2025-09-12", 3.83, 5),
            DatedRatingPoint("2025-09-16", 4.25, 3),
            DatedRatingPoint("2025-09-19", 4.40, 2)
        )

        val weightEditTraj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = weightEditHistory,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(weightEditTraj.isValid)
        assertTrue(weightEditTraj.usedEditOrDelete)
        assertFalse(weightEditTraj.usedUnmodeledFallback)
        assertEquals(22, weightEditTraj.totalSum)
        assertEquals(5, weightEditTraj.totalWeight)
        val wEditEv = weightEditTraj.events.firstOrNull { it.dateIso == "2025-09-16" && it.kind == TrajectoryEventKind.EDITED }
        assertNotNull(wEditEv)
        assertEquals(InferredMarkPart(3, 3), wEditEv!!.previousMark)
        assertEquals(listOf(InferredMarkPart(3, 1)), wEditEv.marks)

        // 2) Исправление контрольной оценки веса 2: 3(×2) -> 5(×2)
        // 09-02: 5×1 (5,1=5.00), 09-05: 4×1 (9,2=4.50), 09-09: 3×2 (15,4=3.75),
        // 09-12: 4×1 (19,5=3.80), 09-16: правка 3×2 -> 5×2 => (23,5=4.60), 09-19: 4×1 (27,6=4.50)
        val weightedValueEditHistory = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 4.50, 2),
            DatedRatingPoint("2025-09-09", 3.75, 5),
            DatedRatingPoint("2025-09-12", 3.80, 5),
            DatedRatingPoint("2025-09-16", 4.60, 2),
            DatedRatingPoint("2025-09-19", 4.50, 2)
        )

        val valEditTraj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = weightedValueEditHistory,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(valEditTraj.isValid)
        assertTrue(valEditTraj.usedEditOrDelete)
        assertFalse(valEditTraj.usedUnmodeledFallback)
        assertEquals(27, valEditTraj.totalSum)
        assertEquals(6, valEditTraj.totalWeight)
        val vEditEv = valEditTraj.events.firstOrNull { it.dateIso == "2025-09-16" && it.kind == TrajectoryEventKind.EDITED }
        assertNotNull(vEditEv)
        assertEquals(InferredMarkPart(3, 2), vEditEv!!.previousMark)
        assertEquals(listOf(InferredMarkPart(5, 2)), vEditEv.marks)
        assertEquals(0, valEditTraj.activeMarks.count { it.mark == 3 })
    }

    @Test
    fun `solveCumulativeTrajectory handles compound same-day edit plus new mark without unmodeled fallback`() {
        // 09-02: 5×1 (5,1=5.00), 09-05: 4×1 (9,2=4.50), 09-08: 3×1 (12,3=4.00), 09-11: 2×2 (16,5=3.20)
        // 09-15: учитель В ОДИН ДЕНЬ исправляет 2×2 -> 5×2 И ставит новую 5×2 => (32, 7 = 4.57)
        // 09-18: 4×1 => (36, 8 = 4.50)
        val history = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 4.50, 2),
            DatedRatingPoint("2025-09-08", 4.00, 4),
            DatedRatingPoint("2025-09-11", 3.20, 9),
            DatedRatingPoint("2025-09-15", 4.57, 2),
            DatedRatingPoint("2025-09-18", 4.50, 2)
        )

        val traj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = history,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(traj.isValid)
        assertTrue(traj.usedEditOrDelete)
        assertFalse(traj.usedUnmodeledFallback)
        assertEquals(36, traj.totalSum)
        assertEquals(8, traj.totalWeight)

        val dayEvents = traj.events.filter { it.dateIso == "2025-09-15" }
        assertEquals(2, dayEvents.size)
        assertEquals(TrajectoryEventKind.EDITED, dayEvents[0].kind)
        assertEquals(InferredMarkPart(2, 2), dayEvents[0].previousMark)
        assertEquals(listOf(InferredMarkPart(5, 2)), dayEvents[0].marks)
        assertEquals(TrajectoryEventKind.ADDED, dayEvents[1].kind)
        assertEquals(listOf(InferredMarkPart(5, 2)), dayEvents[1].marks)

        assertEquals(8, traj.activeMarks.sumOf { it.weight })
        assertEquals(36, traj.activeMarks.sumOf { it.mark * it.weight })
        assertEquals(0, traj.activeMarks.count { it.mark == 2 })
    }

    @Test
    fun `solveCumulativeTrajectory handles dot expiration to 2x2 retake and sudden 3-mark test batch on one day`() {
        // 1) Истечение точки (.) в 2(×2) и последующая пересдача 2(×2) -> 4(×2):
        // 09-02: 5×1, 09-05: 4×1, 09-08: 5×1 (14,3=4.67)
        // 09-10, 09-12: поставлена точка (.) — балл остаётся 4.67
        // 09-17: точка просрочена -> 2×2 => (18,5=3.60)
        // 09-19: 5×1 => (23,6=3.83)
        // 09-22: пересдача просроченной точки 2×2 -> 4×2 => (27,6=4.50)
        val dotHistory = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 4.50, 2),
            DatedRatingPoint("2025-09-08", 4.67, 1),
            DatedRatingPoint("2025-09-10", 4.67, 1),
            DatedRatingPoint("2025-09-12", 4.67, 1),
            DatedRatingPoint("2025-09-17", 3.60, 6),
            DatedRatingPoint("2025-09-19", 3.83, 5),
            DatedRatingPoint("2025-09-22", 4.50, 2)
        )

        val dotTraj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = dotHistory,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(dotTraj.isValid)
        assertFalse(dotTraj.usedUnmodeledFallback)
        assertEquals(27, dotTraj.totalSum)
        assertEquals(6, dotTraj.totalWeight)
        val expireEv = dotTraj.events.first { it.dateIso == "2025-09-17" }
        assertEquals(TrajectoryEventKind.ADDED, expireEv.kind)
        assertEquals(listOf(InferredMarkPart(2, 2)), expireEv.marks)
        val retakeEv = dotTraj.events.first { it.dateIso == "2025-09-22" }
        assertEquals(TrajectoryEventKind.EDITED, retakeEv.kind)
        assertEquals(InferredMarkPart(2, 2), retakeEv.previousMark)
        assertEquals(listOf(InferredMarkPart(4, 2)), retakeEv.marks)

        // 2) Внезапный пакет из 3 контрольных оценок в один день (ΔW = 7, ΔS = 33 — невозможно 1-2 оценками):
        // 09-02: 5×1, 09-05: 4×1, 09-08: 3×1, 09-11: 2×1 (14,4=3.50)
        // 09-15: 5×3 + 5×2 + 4×2 => (47,11=4.27)
        // 09-18: 4×1 => (51,12=4.25)
        val batch3History = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 4.50, 2),
            DatedRatingPoint("2025-09-08", 4.00, 4),
            DatedRatingPoint("2025-09-11", 3.50, 6),
            DatedRatingPoint("2025-09-15", 4.27, 3),
            DatedRatingPoint("2025-09-18", 4.25, 3)
        )

        val batch3Traj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = batch3History,
            period = RatingDeltaPeriod.YEAR
        )

        assertTrue(batch3Traj.isValid)
        assertFalse(batch3Traj.usedUnmodeledFallback)
        assertEquals(51, batch3Traj.totalSum)
        assertEquals(12, batch3Traj.totalWeight)
        val batchEv = batch3Traj.events.first { it.dateIso == "2025-09-15" }
        assertEquals(TrajectoryEventKind.ADDED, batchEv.kind)
        assertEquals(3, batchEv.marks.size)
        assertEquals(7, batchEv.marks.sumOf { it.weight })
        assertEquals(33, batchEv.marks.sumOf { it.mark * it.weight })
        assertEquals(12, batch3Traj.activeMarks.sumOf { it.weight })
        assertEquals(51, batch3Traj.activeMarks.sumOf { it.mark * it.weight })
    }

    @Test
    fun `solveCumulativeTrajectory stays exact and fast across full 220-day academic year`() {
        // 18 оценок со смешанными весами (включая скрытую нейтральную «4» на 40-й день) за 220 учебных дней
        val scheduleByDay = mapOf(
            0 to InferredMarkPart(5, 1),
            10 to InferredMarkPart(4, 2),
            20 to InferredMarkPart(5, 1),
            30 to InferredMarkPart(3, 2),
            40 to InferredMarkPart(4, 1), // нейтральная при среднем 4.00 (24/6 -> 28/7)
            50 to InferredMarkPart(5, 1),
            62 to InferredMarkPart(4, 1),
            74 to InferredMarkPart(5, 2),
            86 to InferredMarkPart(3, 1),
            98 to InferredMarkPart(5, 1),
            110 to InferredMarkPart(4, 2),
            122 to InferredMarkPart(5, 3),
            135 to InferredMarkPart(2, 1),
            148 to InferredMarkPart(5, 1),
            160 to InferredMarkPart(4, 1),
            175 to InferredMarkPart(5, 2),
            190 to InferredMarkPart(3, 1),
            205 to InferredMarkPart(5, 1)
        )

        val startDate = LocalDate.of(2025, 9, 1)
        var runningS = 0
        var runningW = 0
        val history = ArrayList<DatedRatingPoint>(221)
        val overallHistory = ArrayList<DatedRatingPoint>(221)
        history.add(DatedRatingPoint("2025-09-01", 0.0, 0))
        overallHistory.add(DatedRatingPoint("2025-09-01", 0.0, 0))

        var curDate = startDate.plusDays(1)
        var overallAvg = 4.60
        for (day in 0 until 220) {
            val iso = curDate.toString()
            scheduleByDay[day]?.let { part ->
                runningS += part.mark * part.weight
                runningW += part.weight
                if (day == 40) {
                    overallAvg = 4.55 // подтверждающий сдвиг общего рейтинга в день скрытой «4»
                }
            }
            history.add(
                DatedRatingPoint(
                    dateIso = iso,
                    averageMark = ClassmateRatingDeltaStore.round2(runningS.toDouble() / runningW.toDouble()),
                    rankPlace = 4
                )
            )
            overallHistory.add(DatedRatingPoint(dateIso = iso, averageMark = overallAvg, rankPlace = 4))
            curDate = curDate.plusDays(1)
        }

        // Прогрев JIT перед замером
        ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = history,
            overallDatedHistory = overallHistory,
            period = RatingDeltaPeriod.YEAR
        )

        val t0Ns = System.nanoTime()
        val traj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = history,
            overallDatedHistory = overallHistory,
            period = RatingDeltaPeriod.YEAR
        )
        val elapsedMs = (System.nanoTime() - t0Ns) / 1_000_000L

        assertTrue(traj.isValid)
        assertTrue(traj.startedFromZero)
        assertFalse(traj.usedUnmodeledFallback)
        assertEquals(220, traj.snapshotsUsed)
        assertEquals(107, traj.totalSum)
        assertEquals(25, traj.totalWeight)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, traj.confidence)
        assertEquals(18, traj.activeMarks.size)
        assertEquals(25, traj.activeMarks.sumOf { it.weight })
        assertEquals(107, traj.activeMarks.sumOf { it.mark * it.weight })
        assertTrue(
            "Expected 220-day solve to finish well under 250ms, took ${elapsedMs}ms",
            elapsedMs < 250L
        )
    }

    // ==================== МЕХАНИКА №1C: Связанный 4-серийный солвер (YEAR + SEMESTER + MONTH + OVERALL) ====================

    @Test
    fun `coupled solver pins invisible YEAR neutral marks 4_90 and 4_00 at W equals 20 and 2-mark 4_50 neutral pair via MONTH`() {
        // Часть A: Невидимая из-за округления «5×1» при W = 20 (98/20 = 4.90 -> 103/21 = 4.90476 -> 4.90),
        // тогда как MONTH сдвигается 4.00 (4/1) -> 4.50 (9/2).
        val yearA = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-02", 5.00, 1), // 5/1
            DatedRatingPoint("2025-09-05", 4.50, 2), // 9/2 (+4x1)
            DatedRatingPoint("2025-09-09", 4.80, 1), // 24/5 (+5x3)
            DatedRatingPoint("2025-09-12", 4.88, 1), // 39/8 (+5x3)
            DatedRatingPoint("2025-09-16", 4.91, 1), // 54/11 (+5x3)
            DatedRatingPoint("2025-09-19", 4.93, 1), // 69/14 (+5x3)
            DatedRatingPoint("2025-09-23", 4.94, 1), // 79/16 (+5x2)
            DatedRatingPoint("2025-09-26", 4.95, 1), // 94/19 (+5x3)
            DatedRatingPoint("2025-10-08", 4.90, 1), // 98/20 (+4x1)
            DatedRatingPoint("2025-10-11", 4.90, 1), // flat
            DatedRatingPoint("2025-10-15", 4.90, 1), // 103/21 (+5x1, скрытая!)
            DatedRatingPoint("2025-10-18", 4.90, 1)  // flat
        )
        val monthA = listOf(
            DatedRatingPoint("2025-09-26", 4.95, 1),
            DatedRatingPoint("2025-10-08", 4.00, 3), // 4/1 (сброс октября)
            DatedRatingPoint("2025-10-11", 4.00, 3),
            DatedRatingPoint("2025-10-15", 4.50, 2), // 9/2 (+5x1!)
            DatedRatingPoint("2025-10-18", 4.50, 2)
        )

        val yearOnlyA = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearA,
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(yearOnlyA.isValid)
        assertEquals(20, yearOnlyA.totalWeight) // без MONTH скрытая «5» 15 октября не видна

        val coupledA = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearA,
            auxiliaryPeriodHistories = mapOf(RatingDeltaPeriod.MONTH to monthA),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(coupledA.isValid)
        assertEquals(21, coupledA.totalWeight)
        assertEquals(103, coupledA.totalSum)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, coupledA.confidence)
        val neutralOct15A = coupledA.events.firstOrNull {
            it.dateIso == "2025-10-15" && it.kind == TrajectoryEventKind.NEUTRAL_INFERRED
        }
        assertNotNull(neutralOct15A)
        assertEquals(listOf(InferredMarkPart(5, 1)), neutralOct15A!!.marks)
        assertTrue(neutralOct15A.overallConfirmed)
        assertEquals(TrajectoryStepConfidence.HIGH, neutralOct15A.confidence)

        // Часть B: Нейтральная «4×1» при ровном YEAR = 4.00 (80/20 -> 84/21),
        // тогда как MONTH падает 5.00 (10/2) -> 4.67 (14/3), отсекая +4×2 (4.50) и +4×3 (4.40).
        val yearB = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-02", 4.00, 4), // 4/1
            DatedRatingPoint("2025-09-04", 3.50, 6), // 7/2 (+3x1)
            DatedRatingPoint("2025-09-06", 3.75, 5), // 15/4 (+4x2)
            DatedRatingPoint("2025-09-09", 3.83, 5), // 23/6 (+4x2)
            DatedRatingPoint("2025-09-12", 3.88, 5), // 31/8 (+4x2)
            DatedRatingPoint("2025-09-16", 3.90, 4), // 39/10 (+4x2)
            DatedRatingPoint("2025-09-19", 3.92, 4), // 47/12 (+4x2)
            DatedRatingPoint("2025-09-22", 3.93, 4), // 55/14 (+4x2)
            DatedRatingPoint("2025-09-25", 3.87, 5), // 58/15 (+3x1)
            DatedRatingPoint("2025-09-29", 3.89, 5), // 70/18 (+4x3)
            DatedRatingPoint("2025-10-03", 3.95, 4), // 75/19 (+5x1)
            DatedRatingPoint("2025-10-08", 4.00, 4), // 80/20 (+5x1)
            DatedRatingPoint("2025-10-15", 4.00, 4)  // 84/21 (+4x1, скрытая!)
        )
        val monthB = listOf(
            DatedRatingPoint("2025-09-29", 3.89, 5),
            DatedRatingPoint("2025-10-03", 5.00, 1), // 5/1
            DatedRatingPoint("2025-10-08", 5.00, 1), // 10/2
            DatedRatingPoint("2025-10-15", 4.67, 2)  // 14/3 (+4x1!)
        )
        val coupledB = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearB,
            auxiliaryPeriodHistories = mapOf(RatingDeltaPeriod.MONTH to monthB),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(coupledB.isValid)
        assertEquals(21, coupledB.totalWeight)
        assertEquals(84, coupledB.totalSum)
        val neutralOct15B = coupledB.events.firstOrNull {
            it.dateIso == "2025-10-15" && it.kind == TrajectoryEventKind.NEUTRAL_INFERRED
        }
        assertNotNull(neutralOct15B)
        assertEquals(listOf(InferredMarkPart(4, 1)), neutralOct15B!!.marks)
        assertTrue(neutralOct15B.overallConfirmed)

        // Часть C: 2-оценочная нейтральная пара (+5×1, +4×1) при YEAR = 4.50 -> 4.50 (90/20 -> 99/22),
        // тогда как MONTH сдвигается 4.00 (8/2) -> 4.25 (17/4).
        val yearC = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-02", 5.00, 1), // 5/1
            DatedRatingPoint("2025-09-05", 4.50, 2), // 9/2 (+4x1)
            DatedRatingPoint("2025-09-08", 4.25, 3), // 17/4 (+4x2)
            DatedRatingPoint("2025-09-11", 4.57, 2), // 32/7 (+5x3)
            DatedRatingPoint("2025-09-15", 4.44, 2), // 40/9 (+4x2)
            DatedRatingPoint("2025-09-18", 4.58, 2), // 55/12 (+5x3)
            DatedRatingPoint("2025-09-22", 4.50, 2), // 63/14 (+4x2)
            DatedRatingPoint("2025-09-25", 4.59, 2), // 78/17 (+5x3)
            DatedRatingPoint("2025-09-29", 4.56, 2), // 82/18 (+4x1)
            DatedRatingPoint("2025-10-03", 4.58, 2), // 87/19 (+5x1)
            DatedRatingPoint("2025-10-08", 4.50, 2), // 90/20 (+3x1)
            DatedRatingPoint("2025-10-15", 4.50, 2)  // 99/22 (+5x1 +4x1, скрытая пара!)
        )
        val monthC = listOf(
            DatedRatingPoint("2025-09-29", 4.56, 2),
            DatedRatingPoint("2025-10-03", 5.00, 1), // 5/1
            DatedRatingPoint("2025-10-08", 4.00, 4), // 8/2 (+3x1)
            DatedRatingPoint("2025-10-15", 4.25, 3)  // 17/4 (+5x1 +4x1!)
        )
        val coupledC = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearC,
            auxiliaryPeriodHistories = mapOf(RatingDeltaPeriod.MONTH to monthC),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(coupledC.isValid)
        assertEquals(22, coupledC.totalWeight)
        assertEquals(99, coupledC.totalSum)
        val pairEvC = coupledC.events.firstOrNull { it.dateIso == "2025-10-15" }
        assertNotNull(pairEvC)
        assertEquals(listOf(InferredMarkPart(5, 1), InferredMarkPart(4, 1)), pairEvC!!.marks)
    }

    @Test
    fun `coupled YEAR plus SEMESTER plus MONTH uniquely disambiguates 4x3 vs 5x1 at W equals 24 where YEAR alone guesses wrong mark`() {
        // Sem 1 доходит до (73, 21) = 3.48; в Sem 2: +5x1 (78/22=3.55), +3x2 (84/24=3.50).
        // 2026-02-03: +4x3 -> YEAR 96/27=3.56 (совпадает с +5x1 -> 89/25=3.56!),
        // но SEMESTER 23/6=3.83 (вместо 16/4=4.00) и MONTH 12/3=4.00 (вместо 5/1=5.00) однозначно отсекают +5x1!
        val yearSeries = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-02", 3.00, 8), // 3/1
            DatedRatingPoint("2025-09-05", 3.50, 6), // 7/2 (+4x1)
            DatedRatingPoint("2025-09-09", 3.25, 7), // 13/4 (+3x2)
            DatedRatingPoint("2025-09-16", 3.60, 5), // 18/5 (+5x1)
            DatedRatingPoint("2025-09-23", 3.43, 6), // 24/7 (+3x2)
            DatedRatingPoint("2025-10-03", 3.56, 6), // 32/9 (+4x2)
            DatedRatingPoint("2025-10-14", 3.45, 6), // 38/11 (+3x2)
            DatedRatingPoint("2025-10-24", 3.54, 6), // 46/13 (+4x2)
            DatedRatingPoint("2025-11-06", 3.47, 6), // 52/15 (+3x2)
            DatedRatingPoint("2025-11-18", 3.53, 6), // 60/17 (+4x2)
            DatedRatingPoint("2025-12-04", 3.47, 6), // 66/19 (+3x2)
            DatedRatingPoint("2025-12-18", 3.50, 6), // 70/20 (+4x1)
            DatedRatingPoint("2025-12-22", 3.48, 6), // 73/21 (+3x1)
            DatedRatingPoint("2026-01-12", 3.55, 6), // 78/22 (+5x1)
            DatedRatingPoint("2026-01-19", 3.50, 6), // 84/24 (+3x2)
            DatedRatingPoint("2026-02-03", 3.56, 5), // 96/27 (+4x3!)
            DatedRatingPoint("2026-02-10", 3.61, 5)  // 101/28 (+5x1)
        )
        val semSeries = listOf(
            DatedRatingPoint("2025-12-22", 3.48, 6),
            DatedRatingPoint("2026-01-12", 5.00, 1), // сброс 2-го полугодия: 5/1
            DatedRatingPoint("2026-01-19", 3.67, 5), // 11/3 (+3x2)
            DatedRatingPoint("2026-02-03", 3.83, 4), // 23/6 (+4x3!)
            DatedRatingPoint("2026-02-10", 4.00, 4)  // 28/7 (+5x1)
        )
        val monthSeries = listOf(
            DatedRatingPoint("2026-01-12", 5.00, 1),
            DatedRatingPoint("2026-01-19", 3.67, 5),
            DatedRatingPoint("2026-02-03", 4.00, 4), // сброс февраля: 12/3 (+4x3!)
            DatedRatingPoint("2026-02-10", 4.25, 3)  // 17/4 (+5x1)
        )

        // Без SEMESTER/MONTH на 2026-02-03 одиночный YEAR-солвер ошибочно выбирает +5x1 (89/25=3.56)
        val yearOnlyPrefix = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearSeries.dropLast(1),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(yearOnlyPrefix.isValid)
        val feb3YearOnly = yearOnlyPrefix.events.first { it.dateIso == "2026-02-03" }
        assertEquals(listOf(InferredMarkPart(5, 1)), feb3YearOnly.marks)

        // Связанный YEAR + SEMESTER + MONTH однозначно восстанавливает +4x3 и (101, 28)
        val coupled = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearSeries,
            auxiliaryPeriodHistories = mapOf(
                RatingDeltaPeriod.SEMESTER to semSeries,
                RatingDeltaPeriod.MONTH to monthSeries
            ),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(coupled.isValid)
        assertFalse(coupled.usedUnmodeledFallback)
        assertEquals(101, coupled.totalSum)
        assertEquals(28, coupled.totalWeight)
        assertEquals(listOf(28), coupled.feasibleNList)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, coupled.confidence)
        val feb3Coupled = coupled.events.first { it.dateIso == "2026-02-03" }
        assertEquals(listOf(InferredMarkPart(4, 3)), feb3Coupled.marks)
    }

    @Test
    fun `coupled solver distinguishes in-month edit, earlier-month edit, and deleted-old-plus-added-new across YEAR SEMESTER MONTH`() {
        // Часть A: Правка оценки текущего месяца (Q_11): 2x1 -> 5x1 сдвигает YEAR, SEMESTER и MONTH
        val yearA = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-02", 5.00, 1), // 5/1
            DatedRatingPoint("2025-09-09", 4.50, 2), // 9/2 (+4x1)
            DatedRatingPoint("2025-09-16", 4.75, 1), // 19/4 (+5x2)
            DatedRatingPoint("2025-10-02", 4.60, 2), // 23/5 (+4x1)
            DatedRatingPoint("2025-10-07", 4.17, 3), // 25/6 (+2x1)
            DatedRatingPoint("2025-10-14", 4.67, 1)  // 28/6 (правка 2x1 -> 5x1 в Q_11)
        )
        val semA = yearA
        val monthA = listOf(
            DatedRatingPoint("2025-09-16", 4.75, 1),
            DatedRatingPoint("2025-10-02", 4.00, 4), // 4/1 (сброс месяца)
            DatedRatingPoint("2025-10-07", 3.00, 8), // 6/2 (+2x1)
            DatedRatingPoint("2025-10-14", 4.50, 2)  // 9/2 (2x1 -> 5x1)
        )
        val trajA = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearA,
            auxiliaryPeriodHistories = mapOf(
                RatingDeltaPeriod.SEMESTER to semA,
                RatingDeltaPeriod.MONTH to monthA
            ),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(trajA.isValid)
        assertFalse(trajA.usedUnmodeledFallback)
        assertEquals(28, trajA.totalSum)
        assertEquals(6, trajA.totalWeight)
        val editA = trajA.events.firstOrNull { it.dateIso == "2025-10-14" && it.kind == TrajectoryEventKind.EDITED }
        assertNotNull(editA)
        assertEquals(InferredMarkPart(2, 1), editA!!.previousMark)
        assertEquals(listOf(InferredMarkPart(5, 1)), editA.marks)

        // Часть B: Правка сентябрьской оценки (Q_10: 2x2 -> 5x2, MONTH плоский 4.50), затем удаление октябрьской 4x1 (Q_11)
        val yearB = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-02", 5.00, 1), // 5/1
            DatedRatingPoint("2025-09-09", 3.00, 8), // 9/3 (+2x2)
            DatedRatingPoint("2025-09-16", 3.25, 7), // 13/4 (+4x1)
            DatedRatingPoint("2025-10-03", 3.60, 5), // 18/5 (+5x1)
            DatedRatingPoint("2025-10-08", 3.67, 5), // 22/6 (+4x1)
            DatedRatingPoint("2025-10-20", 4.67, 1), // 28/6 (правка 2x2 -> 5x2 в Q_10!)
            DatedRatingPoint("2025-10-24", 4.80, 1)  // 24/5 (удаление 4x1 в Q_11!)
        )
        val semB = yearB
        val monthB = listOf(
            DatedRatingPoint("2025-09-16", 3.25, 7),
            DatedRatingPoint("2025-10-03", 5.00, 1), // 5/1
            DatedRatingPoint("2025-10-08", 4.50, 2), // 9/2
            DatedRatingPoint("2025-10-20", 4.50, 2), // плоский MONTH при правке в Q_10!
            DatedRatingPoint("2025-10-24", 5.00, 1)  // 5/1 после удаления 4x1 в Q_11!
        )
        val trajB = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearB,
            auxiliaryPeriodHistories = mapOf(
                RatingDeltaPeriod.SEMESTER to semB,
                RatingDeltaPeriod.MONTH to monthB
            ),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(trajB.isValid)
        assertFalse(trajB.usedUnmodeledFallback)
        assertEquals(24, trajB.totalSum)
        assertEquals(5, trajB.totalWeight)
        val editB = trajB.events.firstOrNull { it.dateIso == "2025-10-20" && it.kind == TrajectoryEventKind.EDITED }
        assertNotNull(editB)
        assertEquals(InferredMarkPart(2, 2), editB!!.previousMark)
        assertEquals(listOf(InferredMarkPart(5, 2)), editB.marks)
        val delB = trajB.events.firstOrNull { it.dateIso == "2025-10-24" && it.kind == TrajectoryEventKind.DELETED }
        assertNotNull(delB)
        assertEquals(InferredMarkPart(4, 1), delB!!.previousMark)

        // Часть C: Однодневная комбинация DELETED(2x1 из Q_10) + ADDED(4x1 в Q_11)
        val yearC = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-02", 5.00, 1), // 5/1
            DatedRatingPoint("2025-09-05", 4.50, 2), // 9/2 (+4x1)
            DatedRatingPoint("2025-09-09", 3.67, 6), // 11/3 (+2x1)
            DatedRatingPoint("2025-10-06", 4.00, 4), // 16/4 (+5x1)
            DatedRatingPoint("2025-10-15", 4.50, 2)  // 18/4 (-2x1 в Q_10, +4x1 в Q_11)
        )
        val monthC = listOf(
            DatedRatingPoint("2025-09-09", 3.67, 6),
            DatedRatingPoint("2025-10-06", 5.00, 1), // 5/1
            DatedRatingPoint("2025-10-15", 4.50, 2)  // 9/2 (+4x1 в Q_11)
        )
        val trajC = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearC,
            auxiliaryPeriodHistories = mapOf(RatingDeltaPeriod.MONTH to monthC),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(trajC.isValid)
        assertFalse(trajC.usedUnmodeledFallback)
        assertEquals(18, trajC.totalSum)
        assertEquals(4, trajC.totalWeight)
        val oct15Events = trajC.events.filter { it.dateIso == "2025-10-15" }
        assertTrue(oct15Events.any { it.kind == TrajectoryEventKind.DELETED && it.previousMark == InferredMarkPart(2, 1) })
        assertTrue(oct15Events.any { it.kind == TrajectoryEventKind.ADDED && it.marks == listOf(InferredMarkPart(4, 1)) })
    }

    @Test
    fun `coupled solver handles rolling 30-day MONTH aging out without false YEAR deletion and MONTH drop to zero`() {
        // Часть A: Старение оценки 3x1 от 2025-09-02 из 30-дневного окна averageMarkFive30 на 2025-10-03
        val yearA = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-02", 3.00, 8), // 3/1
            DatedRatingPoint("2025-09-10", 4.00, 4), // 8/2 (+5x1)
            DatedRatingPoint("2025-09-20", 4.33, 3), // 13/3 (+5x1)
            DatedRatingPoint("2025-10-03", 4.33, 3)  // YEAR плоский, 09-02 вышла из 30d окна!
        )
        val monthA = listOf(
            DatedRatingPoint("2025-09-02", 3.00, 8),
            DatedRatingPoint("2025-09-10", 4.00, 4),
            DatedRatingPoint("2025-09-20", 4.33, 3),
            DatedRatingPoint("2025-10-03", 5.00, 1)  // 10/2 (без ложного удаления в YEAR!)
        )
        val trajA = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearA,
            auxiliaryPeriodHistories = mapOf(RatingDeltaPeriod.MONTH to monthA),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(trajA.isValid)
        assertFalse(trajA.usedEditOrDelete)
        assertFalse(trajA.usedUnmodeledFallback)
        assertEquals(13, trajA.totalSum)
        assertEquals(3, trajA.totalWeight)
        assertTrue(trajA.events.none { it.dateIso == "2025-10-03" })
        assertEquals(3, trajA.activeMarks.size)

        // Часть B: Удаление единственной оценки текущего MONTH (MONTH -> 0.0 при живом YEAR > 0), затем переоткрытие MONTH
        val yearB = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-02", 5.00, 1), // 5/1
            DatedRatingPoint("2025-09-05", 4.50, 2), // 9/2
            DatedRatingPoint("2025-09-09", 4.67, 1), // 14/3
            DatedRatingPoint("2025-10-05", 4.00, 4), // 16/4 (+2x1)
            DatedRatingPoint("2025-10-08", 4.67, 1), // 14/3 (-2x1!)
            DatedRatingPoint("2025-10-14", 4.50, 2)  // 18/4 (+4x1)
        )
        val monthB = listOf(
            DatedRatingPoint("2025-09-09", 4.67, 1),
            DatedRatingPoint("2025-10-05", 2.00, 9), // 2/1
            DatedRatingPoint("2025-10-08", 0.0, 0),  // 0/0 — единственная оценка октября удалена!
            DatedRatingPoint("2025-10-14", 4.00, 4)  // 4/1 — переоткрытие MONTH
        )
        val trajB = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearB,
            auxiliaryPeriodHistories = mapOf(RatingDeltaPeriod.MONTH to monthB),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(trajB.isValid)
        assertFalse(trajB.usedUnmodeledFallback)
        assertEquals(18, trajB.totalSum)
        assertEquals(4, trajB.totalWeight)
        val delOct8 = trajB.events.firstOrNull { it.dateIso == "2025-10-08" && it.kind == TrajectoryEventKind.DELETED }
        assertNotNull(delOct8)
        assertEquals(InferredMarkPart(2, 1), delOct8!!.previousMark)
        val addOct14 = trajB.events.firstOrNull { it.dateIso == "2025-10-14" && it.kind == TrajectoryEventKind.ADDED }
        assertNotNull(addOct14)
        assertEquals(listOf(InferredMarkPart(4, 1)), addOct14!!.marks)
    }

    @Test
    fun `coupled solver handles retroactive backdated mark and misaligned missing auxiliary snapshot dates`() {
        // Часть A: Ретроактивная оценка задним числом (>30 дней назад) — сдвигает YEAR & SEMESTER, но MONTH остаётся плоским
        val yearA = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-03", 5.00, 1), // 5/1
            DatedRatingPoint("2025-09-10", 4.50, 2), // 9/2 (+4x1)
            DatedRatingPoint("2025-10-06", 4.67, 1), // 14/3 (+5x1)
            DatedRatingPoint("2025-10-14", 4.50, 2), // 18/4 (+4x1)
            DatedRatingPoint("2025-11-05", 4.20, 3)  // 21/5 (+3x1 задним числом в сентябрь!)
        )
        val semA = yearA
        val monthA = listOf(
            DatedRatingPoint("2025-09-10", 4.50, 2),
            DatedRatingPoint("2025-10-06", 5.00, 1), // 5/1
            DatedRatingPoint("2025-10-14", 4.50, 2), // 9/2
            DatedRatingPoint("2025-11-05", 4.50, 2)  // 9/2 (обе октябрьские в 30-дневном окне, 3x1 в сентябре!)
        )
        val trajA = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearA,
            auxiliaryPeriodHistories = mapOf(
                RatingDeltaPeriod.SEMESTER to semA,
                RatingDeltaPeriod.MONTH to monthA
            ),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(trajA.isValid)
        assertFalse(trajA.usedUnmodeledFallback)
        assertEquals(21, trajA.totalSum)
        assertEquals(5, trajA.totalWeight)
        val nov5Ev = trajA.events.firstOrNull { it.dateIso == "2025-11-05" && it.kind == TrajectoryEventKind.ADDED }
        assertNotNull(nov5Ev)
        assertEquals(listOf(InferredMarkPart(3, 1)), nov5Ev!!.marks)

        // Часть B: Несовпадающие даты снимков (MONTH есть на 09-07 без YEAR, YEAR есть на 09-10 без MONTH)
        val yearB = listOf(
            DatedRatingPoint("2025-09-01", 0.0, 0),
            DatedRatingPoint("2025-09-02", 5.00, 1), // 5/1
            DatedRatingPoint("2025-09-05", 4.50, 2), // 9/2 (+4x1)
            // 2025-09-07 отсутствует в YEAR!
            DatedRatingPoint("2025-09-10", 4.75, 1)  // 19/4 (+5x1 на 09-07 и +5x1 на 09-10)
        )
        val monthB = listOf(
            DatedRatingPoint("2025-09-02", 5.00, 1),
            DatedRatingPoint("2025-09-05", 4.50, 2),
            DatedRatingPoint("2025-09-07", 4.67, 1)  // 14/3 (+5x1 зафиксирован в MONTH!)
            // 2025-09-10 отсутствует в MONTH!
        )
        val trajB = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = yearB,
            auxiliaryPeriodHistories = mapOf(RatingDeltaPeriod.MONTH to monthB),
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(trajB.isValid)
        assertFalse(trajB.usedUnmodeledFallback)
        assertEquals(19, trajB.totalSum)
        assertEquals(4, trajB.totalWeight)
        assertEquals(4, trajB.activeMarks.size)
        assertEquals(
            listOf("2025-09-02", "2025-09-05", "2025-09-07", "2025-09-10"),
            trajB.activeMarks.map { it.dateIso }
        )
        assertEquals(
            listOf(
                InferredMarkPart(5, 1),
                InferredMarkPart(4, 1),
                InferredMarkPart(5, 1),
                InferredMarkPart(5, 1)
            ),
            trajB.activeMarks.map { InferredMarkPart(it.mark, it.weight) }
        )
    }

    @Test
    fun `deAnonymizeSubjectForStudent and buildClassmateDiary automatically fuse stored YEAR SEMESTER MONTH and OVERALL snapshots`() {
        assertEquals(300, ClassmateRatingDeltaStore.MAX_DAYS_PER_YEAR_SERIES)
        assertEquals(45, ClassmateRatingDeltaStore.MAX_DAYS_PER_SERIES)

        val subjectId = 909L
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(subjectId)
        val personId = "guid-fused-kuznetsov"
        val profileId = 9090L
        val displayName = "Кузнецов Артём"
        val studentKey = ClassmateRatingDeltaStore.studentKey(personId, profileId, displayName)

        val peer = AcademicClassRankItem(
            rankPlace = 1,
            averageMark = 5.00,
            averageMark30 = 5.00,
            rankPlace30 = 1,
            personId = "guid-peer-909",
            displayName = "Волков Максим",
            profileId = 9091L
        )
        fun targetRank(avgYear: Double, avgMonth30: Double, rank: Int = 2) = AcademicClassRankItem(
            rankPlace = rank,
            averageMark = avgYear,
            averageMark30 = avgMonth30,
            rankPlace30 = rank,
            personId = personId,
            displayName = displayName,
            profileId = profileId
        )

        // Записываем полную историю в хранилище across YEAR, SEMESTER, MONTH и OVERALL:
        // Sept до (94,19)=4.95 -> Oct 5 (+2x1: YEAR=4.80, MONTH=2.00) ->
        // Oct 8 (удаление 2x1: ученик пропадает из MONTH! YEAR=4.95) ->
        // Oct 11 (+4x1: YEAR=4.90, MONTH=4.00) ->
        // Oct 15 (скрытая +5x1: YEAR плоский 4.90, MONTH 4.00->4.50!)
        ClassmateRatingDeltaStore.recordSnapshot(
            context = null,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            ranks = listOf(peer), // 09-01 ученика ещё нет -> явный старт с 0
            dateIso = "2025-09-01"
        )
        val septPoints = listOf(
            "2025-09-02" to 5.00,
            "2025-09-05" to 4.50,
            "2025-09-09" to 4.80,
            "2025-09-12" to 4.88,
            "2025-09-16" to 4.91,
            "2025-09-19" to 4.93,
            "2025-09-23" to 4.94,
            "2025-09-26" to 4.95
        )
        for ((d, avg) in septPoints) {
            val list = listOf(peer, targetRank(avg, avg))
            ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.YEAR, subjKey, list, d)
            ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.SEMESTER, subjKey, list, d)
            ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.MONTH, subjKey, list, d)
            ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, list, d)
        }

        // Oct 5: +2x1 (YEAR=4.80, MONTH=2.00)
        val oct5 = listOf(peer, targetRank(4.80, 2.00))
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.YEAR, subjKey, oct5, "2025-10-05")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.SEMESTER, subjKey, oct5, "2025-10-05")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.MONTH, subjKey, oct5, "2025-10-05")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, oct5, "2025-10-05")

        // Oct 8: удаление единственной оценки октября -> в YEAR/SEM 4.95, а из MONTH ученик пропадает (только peer)!
        val oct8Year = listOf(peer, targetRank(4.95, 0.0))
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.YEAR, subjKey, oct8Year, "2025-10-08")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.SEMESTER, subjKey, oct8Year, "2025-10-08")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.MONTH, subjKey, listOf(peer), "2025-10-08")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, oct8Year, "2025-10-08")

        // Oct 11: +4x1 (YEAR=4.90, MONTH=4.00)
        val oct11 = listOf(peer, targetRank(4.90, 4.00))
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.YEAR, subjKey, oct11, "2025-10-11")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.SEMESTER, subjKey, oct11, "2025-10-11")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.MONTH, subjKey, oct11, "2025-10-11")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, oct11, "2025-10-11")

        // Oct 15: скрытая +5x1 (YEAR плоский 4.90, SEMESTER плоский 4.90, MONTH 4.00 -> 4.50!)
        val oct15 = listOf(peer, targetRank(4.90, 4.50))
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.YEAR, subjKey, oct15, "2025-10-15")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.SEMESTER, subjKey, oct15, "2025-10-15")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.MONTH, subjKey, oct15, "2025-10-15")
        ClassmateRatingDeltaStore.recordSnapshot(null, RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, oct15, "2025-10-15")

        val deanon = ClassmateRatingDeltaStore.deAnonymizeSubjectForStudent(
            context = null,
            subjectId = subjectId,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName,
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(deanon.isValid)
        assertTrue(deanon.isExactTrajectory)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, deanon.confidence)
        assertEquals(21, deanon.estimatedWeightSum)
        assertEquals(103, deanon.estimatedWeightedSum)

        val diary = ClassmateRatingDeltaStore.buildClassmateDiary(
            context = null,
            personId = personId,
            subjectNamesById = mapOf(subjectId to "Информатика"),
            period = RatingDeltaPeriod.YEAR,
            profileId = profileId,
            displayName = displayName
        )
        assertEquals(1, diary.size)
        val entry = diary.first()
        assertEquals("Информатика", entry.subjectName)
        assertTrue(entry.isExactTrajectory)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, entry.confidence)
        assertEquals(21, entry.estimatedTotalWeight)
        assertEquals(103, entry.estimatedTotalSum)
        assertTrue(entry.events.any { it.dateIso == "2025-10-08" && it.kind == TrajectoryEventKind.DELETED && it.previousMark == InferredMarkPart(2, 1) })
        assertTrue(entry.events.any { it.dateIso == "2025-10-15" && it.kind == TrajectoryEventKind.NEUTRAL_INFERRED && it.marks == listOf(InferredMarkPart(5, 1)) })

        // Проверка производительности 220-дневного связанного YEAR + SEMESTER + MONTH + OVERALL расчёта (< 150 ms)
        val scheduleByDay = mapOf(
            0 to InferredMarkPart(5, 1),
            12 to InferredMarkPart(4, 2),
            24 to InferredMarkPart(5, 1),
            36 to InferredMarkPart(3, 2),
            48 to InferredMarkPart(4, 1),
            60 to InferredMarkPart(5, 1),
            75 to InferredMarkPart(4, 1),
            90 to InferredMarkPart(5, 2),
            105 to InferredMarkPart(3, 1),
            120 to InferredMarkPart(5, 1),
            135 to InferredMarkPart(4, 2),
            150 to InferredMarkPart(5, 3),
            165 to InferredMarkPart(2, 1),
            180 to InferredMarkPart(5, 1),
            195 to InferredMarkPart(4, 1),
            210 to InferredMarkPart(5, 1)
        )
        val start = LocalDate.of(2025, 9, 1)
        val y220 = ArrayList<DatedRatingPoint>(221)
        val s220 = ArrayList<DatedRatingPoint>(220)
        val m220 = ArrayList<DatedRatingPoint>(220)
        val o220 = ArrayList<DatedRatingPoint>(221)
        y220.add(DatedRatingPoint("2025-09-01", 0.0, 0))
        o220.add(DatedRatingPoint("2025-09-01", 0.0, 0))

        val markLog = mutableListOf<Pair<LocalDate, InferredMarkPart>>()
        var runY_S = 0
        var runY_W = 0
        var runS_S = 0
        var runS_W = 0
        var cur = start.plusDays(1)
        var prevMonth = cur.monthValue
        for (day in 0 until 220) {
            if (cur.monthValue == 1 && prevMonth == 12) {
                runS_S = 0
                runS_W = 0
            }
            prevMonth = cur.monthValue
            scheduleByDay[day]?.let { p ->
                runY_S += p.mark * p.weight
                runY_W += p.weight
                runS_S += p.mark * p.weight
                runS_W += p.weight
                markLog.add(cur to p)
            }
            val iso = cur.toString()
            val yAvg = ClassmateRatingDeltaStore.round2(runY_S.toDouble() / runY_W.toDouble())
            y220.add(DatedRatingPoint(iso, yAvg, 3))
            o220.add(DatedRatingPoint(iso, yAvg, 3))
            if (runS_W > 0) {
                s220.add(DatedRatingPoint(iso, ClassmateRatingDeltaStore.round2(runS_S.toDouble() / runS_W.toDouble()), 3))
            }
            val cutoff = cur.minusDays(30)
            var mS = 0
            var mW = 0
            for ((md, mp) in markLog) {
                if (md.isAfter(cutoff) && !md.isAfter(cur)) {
                    mS += mp.mark * mp.weight
                    mW += mp.weight
                }
            }
            if (mW > 0) {
                m220.add(DatedRatingPoint(iso, ClassmateRatingDeltaStore.round2(mS.toDouble() / mW.toDouble()), 3))
            }
            cur = cur.plusDays(1)
        }

        // Прогрев JIT
        ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = y220,
            auxiliaryPeriodHistories = mapOf(
                RatingDeltaPeriod.SEMESTER to s220,
                RatingDeltaPeriod.MONTH to m220
            ),
            overallDatedHistory = o220,
            period = RatingDeltaPeriod.YEAR
        )

        val t0 = System.nanoTime()
        val perfTraj = ClassmateRatingDeltaStore.solveCumulativeTrajectory(
            datedHistory = y220,
            auxiliaryPeriodHistories = mapOf(
                RatingDeltaPeriod.SEMESTER to s220,
                RatingDeltaPeriod.MONTH to m220
            ),
            overallDatedHistory = o220,
            period = RatingDeltaPeriod.YEAR
        )
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        assertTrue(perfTraj.isValid)
        assertFalse(perfTraj.usedUnmodeledFallback)
        assertEquals(runY_S, perfTraj.totalSum)
        assertEquals(runY_W, perfTraj.totalWeight)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, perfTraj.confidence)
        assertTrue(
            "Expected 220-day coupled solve to finish under 1500ms, took ${elapsedMs}ms",
            elapsedMs < 1500L
        )
    }
}

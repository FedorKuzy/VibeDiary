package ru.mesh.expressive.feature.marks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary

class ClassWorkMarksInfererTest {

    @Before
    fun setUp() {
        ClassmateRatingDeltaStore.resetForTests()
    }

    private fun rank(
        id: String,
        name: String,
        avg: Double,
        place: Int = 0,
        avg30: Double = 0.0,
        isCurrentUser: Boolean = false
    ) = AcademicClassRankItem(
        rankPlace = place,
        averageMark = avg,
        averageMark30 = avg30,
        isCurrentUser = isCurrentUser,
        personId = id,
        displayName = name
    )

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
        id: String,
        name: String,
        avg: Double,
        rankPlace: Int = 0,
        isCurrentUser: Boolean = false
    ) = ClassmateRatingSnapshotEntry(
        personId = id,
        displayName = name,
        averageMark = avg,
        rankPlace = rankPlace,
        isCurrentUser = isCurrentUser
    )

    private fun markItem(
        subjectId: Long,
        subject: String,
        value: Int,
        weight: Double,
        date: String
    ) = MarkItem(
        id = "$subjectId-$date-$value-$weight-${System.nanoTime()}",
        subject = subject,
        subjectId = subjectId,
        value = value,
        rawValue = value.toString(),
        weight = weight,
        date = date
    )

    // ==================== 1. Screenshot 3 Regression (Hard Histogram Capacity, No Extra Tables) ====================

    @Test
    fun `screenshot 3 regression enforces hard histogram capacity of 3 fives even when 5 students jump up`() {
        val histogram = mapOf(5 to 3, 4 to 7, 3 to 3)
        val before = listOf(
            // 5 upward-jumping students from the real-world bug report
            rank("s1", "Ученик 1", 4.00),
            rank("s2", "Ученик 2", 3.50),
            rank("s3", "Ученик 3", 4.00),
            rank("s4", "Ученик 4", 4.25),
            rank("s5", "Ученик 5", 4.60),
            // 5 clear fours (weight x2)
            rank("s6", "Ученик 6", 4.50),
            rank("s7", "Ученик 7", 4.67),
            rank("s8", "Ученик 8", 3.25),
            rank("s9", "Ученик 9", 3.00),
            rank("s10", "Ученик 10", 4.40),
            // 3 clear threes (weight x2)
            rank("s11", "Ученик 11", 4.20),
            rank("s12", "Ученик 12", 4.00),
            rank("s13", "Ученик 13", 3.80),
            // 3 absent/unchanged classmates
            rank("s14", "Ученик 14", 4.35),
            rank("s15", "Ученик 15", 3.62),
            rank("s16", "Ученик 16", 4.78)
        )
        val after = listOf(
            rank("s1", "Ученик 1", 4.29),
            rank("s2", "Ученик 2", 4.00),
            rank("s3", "Ученик 3", 4.25),
            rank("s4", "Ученик 4", 4.50),
            rank("s5", "Ученик 5", 4.71),
            rank("s6", "Ученик 6", 4.38),
            rank("s7", "Ученик 7", 4.50),
            rank("s8", "Ученик 8", 3.50),
            rank("s9", "Ученик 9", 3.33),
            rank("s10", "Ученик 10", 4.29),
            rank("s11", "Ученик 11", 3.86),
            rank("s12", "Ученик 12", 3.67),
            rank("s13", "Ученик 13", 3.57),
            rank("s14", "Ученик 14", 4.35),
            rank("s15", "Ученик 15", 3.62),
            rank("s16", "Ученик 16", 4.78)
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = histogram,
            ranksBefore = before,
            ranksAfter = after,
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            myMark = null
        )

        assertEquals(ClassWorkInferenceStatus.READY, result.status)

        // HARD INVARIANT: assigned count for EVERY mark strictly <= histogram[mark]
        val counts = result.entries.mapNotNull { it.inferredMark }.groupingBy { it }.eachCount()
        assertTrue("Expected <= 3 fives, got ${counts[5]}", (counts[5] ?: 0) <= 3)
        assertTrue("Expected <= 7 fours, got ${counts[4]}", (counts[4] ?: 0) <= 7)
        assertTrue("Expected <= 3 threes, got ${counts[3]}", (counts[3] ?: 0) <= 3)
        assertEquals(0, counts[2] ?: 0)

        // Because all 5 upward-jumping students compete for 3 slots without Overall MONTH/history,
        // NONE of the 5 should falsely be labeled EXACT!
        val byId = result.entries.associateBy { it.personId }
        val fivesAssigned = listOf("s1", "s2", "s3", "s4", "s5").filter { byId[it]?.inferredMark == 5 }
        assertEquals(3, fivesAssigned.size)
        for (id in fivesAssigned) {
            assertEquals(
                "Competing 5-candidate $id must drop to LIKELY without disambiguating tables",
                InferenceConfidence.LIKELY,
                byId[id]?.confidence
            )
        }
    }

    // ==================== 2. Screenshot 3 WITH Overall MONTH + Multi-Day Prior Picks Exact 3 Fives ====================

    @Test
    fun `screenshot 3 with Overall MONTH and multi-day history picks exact 3 true fives and explains remaining 2`() {
        val subjId = 501L
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(subjId)
        val histogram = mapOf(5 to 3, 4 to 7, 3 to 3)

        val before = listOf(
            rank("s1", "Ученик 1", 4.00), // true 5x2 (20/5 -> 30/7)
            rank("s2", "Ученик 2", 3.50), // true 5x2 (14/4 -> 24/6)
            rank("s3", "Ученик 3", 4.00), // true 5x2 (24/6 -> 34/8)
            rank("s4", "Ученик 4", 4.25), // true 4x2 + old dot edit(+2) (17/4 -> 27/6)
            rank("s5", "Ученик 5", 4.60), // true 4x2 + old dot edit(+2) (23/5 -> 33/7)
            rank("s6", "Ученик 6", 4.50),
            rank("s7", "Ученик 7", 4.67),
            rank("s8", "Ученик 8", 3.25),
            rank("s9", "Ученик 9", 3.00),
            rank("s10", "Ученик 10", 4.40),
            rank("s11", "Ученик 11", 4.20),
            rank("s12", "Ученик 12", 4.00),
            rank("s13", "Ученик 13", 3.80)
        )
        val after = listOf(
            rank("s1", "Ученик 1", 4.29),
            rank("s2", "Ученик 2", 4.00),
            rank("s3", "Ученик 3", 4.25),
            rank("s4", "Ученик 4", 4.50),
            rank("s5", "Ученик 5", 4.71),
            rank("s6", "Ученик 6", 4.38),
            rank("s7", "Ученик 7", 4.50),
            rank("s8", "Ученик 8", 3.50),
            rank("s9", "Ученик 9", 3.33),
            rank("s10", "Ученик 10", 4.29),
            rank("s11", "Ученик 11", 3.86),
            rank("s12", "Ученик 12", 3.67),
            rank("s13", "Ученик 13", 3.57)
        )

        val snapshots = listOf(
            // Multi-day continuous history pinning s1 (W=5), s2 (W=4), s3 (W=6)
            snap(
                "2026-12-16", RatingDeltaPeriod.YEAR, subjKey,
                entry("s1", "Ученик 1", 3.33), // 10/3
                entry("s2", "Ученик 2", 3.00), // 6/2
                entry("s3", "Ученик 3", 3.75)  // 15/4
            ),
            snap(
                "2026-12-19", RatingDeltaPeriod.YEAR, subjKey,
                entry("s1", "Ученик 1", 3.75), // 15/4 (+5x1)
                entry("s2", "Ученик 2", 3.33), // 10/3 (+4x1)
                entry("s3", "Ученик 3", 3.80)  // 19/5 (+4x1)
            ),
            snap(
                "2026-12-22", RatingDeltaPeriod.YEAR, subjKey,
                entry("s1", "Ученик 1", 4.00), // 20/5 (+5x1)
                entry("s2", "Ученик 2", 3.50), // 14/4 (+4x1)
                entry("s3", "Ученик 3", 4.00)  // 24/6 (+5x1)
            ),
            // Overall MONTH on 2026-12-24 -> 2026-12-25:
            // s1..s3 rise cleanly by +5x2; s4..s5 DROP on 30-day rolling Overall MONTH (proving 4x2 + old >30d edit!)
            snap(
                "2026-12-24", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entry("s1", "Ученик 1", 4.00), // 32/8 -> 42/10 = 4.20 (+5x2)
                entry("s2", "Ученик 2", 3.80), // 19/5 -> 29/7 = 4.14 (+5x2)
                entry("s3", "Ученик 3", 4.14), // 29/7 -> 39/9 = 4.33 (+5x2)
                entry("s4", "Ученик 4", 4.33), // 26/6 -> 34/8 = 4.25 (+4x2 in 30d window!)
                entry("s5", "Ученик 5", 4.50)  // 27/6 -> 35/8 = 4.38 (+4x2 in 30d window!)
            ),
            snap(
                "2026-12-25", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entry("s1", "Ученик 1", 4.20),
                entry("s2", "Ученик 2", 4.14),
                entry("s3", "Ученик 3", 4.33),
                entry("s4", "Ученик 4", 4.25),
                entry("s5", "Ученик 5", 4.38)
            )
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = histogram,
            ranksBefore = before,
            ranksAfter = after,
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            myMark = null,
            subjectId = subjId,
            allSnapshots = snapshots
        )

        assertEquals(ClassWorkInferenceStatus.READY, result.status)
        val byId = result.entries.associateBy { it.personId }

        // Exact 3 true fives must be s1, s2, s3 with EXACT confidence!
        for (trueFive in listOf("s1", "s2", "s3")) {
            assertEquals("Expected $trueFive to be 5", 5, byId[trueFive]?.inferredMark)
            assertEquals("Expected $trueFive to be EXACT", InferenceConfidence.EXACT, byId[trueFive]?.confidence)
            assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in byId[trueFive]?.evidenceTables.orEmpty())
        }

        // Remaining 2 upward jumpers must be explained as 4 (+ edit/extra mark), NOT 5!
        for (compositeFour in listOf("s4", "s5")) {
            assertEquals("Expected $compositeFour to be 4", 4, byId[compositeFour]?.inferredMark)
            assertTrue("Expected $compositeFour isMultiMarkDay", byId[compositeFour]?.isMultiMarkDay == true)
        }

        // Exact histogram counts {5: 3, 4: 7, 3: 3}
        val counts = result.entries.mapNotNull { it.inferredMark }.groupingBy { it }.eachCount()
        assertEquals(3, counts[5])
        assertEquals(7, counts[4])
        assertEquals(3, counts[3])
    }

    // ==================== 3. Multi-Day (S, W) Pin Eliminates 3x2 vs 2x2 Collision & Ignores 30-Day Gap ====================

    @Test
    fun `15-day continuous history pins W_prev equals 9 and eliminates 2x2 collision on 4_22 to 4_00`() {
        val subjId = 601L
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(subjId)
        val pid = "stu-pin-9"
        val name = "Алексей А."

        // 35-day gap before Dec 10 (5.00 on Nov 05) MUST be discarded by MAX_CONTINUOUS_GAP_DAYS = 5!
        // Continuous Dec 10..24 trajectory: 12/3(4.00) -> 17/4(4.25) -> 20/5(4.00) -> 25/6(4.17) -> 30/7(4.29) -> 38/9(4.22)
        val historySnaps = listOf(
            snap("2026-11-05", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 5.00)),
            snap("2026-12-10", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.00)),
            snap("2026-12-11", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.00)),
            snap("2026-12-12", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.25)),
            snap("2026-12-13", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.25)),
            snap("2026-12-14", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.00)),
            snap("2026-12-15", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.00)),
            snap("2026-12-16", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.17)),
            snap("2026-12-17", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.17)),
            snap("2026-12-18", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.29)),
            snap("2026-12-19", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.29)),
            snap("2026-12-20", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.29)),
            snap("2026-12-21", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.22)),
            snap("2026-12-22", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.22)),
            snap("2026-12-23", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.22)),
            snap("2026-12-24", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.22))
        )

        // Stage 1 direct check
        val prior = ClassmateRatingDeltaStore.estimateStudentPriorStateOnDate(
            allSnapshots = historySnaps,
            subjectKey = subjKey,
            dateBefore = "2026-12-24",
            studentKey = ClassmateRatingDeltaStore.studentKey(pid, 0L, name),
            displayName = name
        )
        assertTrue(prior.usedHistory)
        assertEquals(15, prior.historyDaysUsed) // Nov 05 ignored due to >5-day gap!
        assertEquals(9, prior.exactPinnedWeight)
        assertEquals(38, prior.states.first().sum)
        assertEquals(9, prior.states.first().weight)

        // Stage 2+3 check: on 4.22 -> 4.00 (weight x2), without history both 3x2 (W=9) and 2x2 (W=18) fit.
        // With Stage 1 pinning W=9, 3x2 is uniquely EXACT even though histogram allows both 3 and 2!
        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(3 to 2, 2 to 2),
            ranksBefore = listOf(rank(pid, name, 4.22)),
            ranksAfter = listOf(rank(pid, name, 4.00)),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = historySnaps
        )

        val inferred = result.entries.first()
        assertEquals(3, inferred.inferredMark)
        assertEquals(InferenceConfidence.EXACT, inferred.confidence)
    }

    // ==================== 4. Overall MONTH Cross-Check Disambiguates 4 vs 5 and 2 vs 3 ====================

    @Test
    fun `overall MONTH disambiguates 4 vs 5 and 2 vs 3 and respects other-subject changes`() {
        val subjId = 701L
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(subjId)
        val otherSubjKey = ClassmateRatingDeltaStore.subjectKeyFor(999L)

        // stu45: 3.33 -> 3.50 (w=2) fits BOTH 4x2 (20/6 -> 28/8) AND 5x2 (60/18 -> 70/20).
        //   Overall MONTH drops 4.40 (22/5) -> 4.29 (30/7): proves 4x2!
        // stu23: 4.00 -> 3.67 (w=1) fits BOTH 2x1 (20/5 -> 22/6) AND 3x1 (8/2 -> 11/3).
        //   Overall MONTH drops 3.50 (21/6) -> 3.29 (23/7): proves 2x1!
        val snaps45 = listOf(
            snap("2026-12-24", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("stu45", "Борис Б.", 4.40)),
            snap("2026-12-25", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("stu45", "Борис Б.", 4.29))
        )
        val res45 = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(5 to 2, 4 to 2),
            ranksBefore = listOf(rank("stu45", "Борис Б.", 3.33)),
            ranksAfter = listOf(rank("stu45", "Борис Б.", 3.50)),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = snaps45
        )
        assertEquals(4, res45.entries.first().inferredMark)
        assertEquals(InferenceConfidence.EXACT, res45.entries.first().confidence)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in res45.entries.first().evidenceTables)

        val snaps23 = listOf(
            snap("2026-12-24", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("stu23", "Виктор В.", 3.50)),
            snap("2026-12-25", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("stu23", "Виктор В.", 3.29))
        )
        val res23 = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 1,
            classHistogram = mapOf(3 to 2, 2 to 2),
            ranksBefore = listOf(rank("stu23", "Виктор В.", 4.00)),
            ranksAfter = listOf(rank("stu23", "Виктор В.", 3.67)),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = snaps23
        )
        assertEquals(2, res23.entries.first().inferredMark)
        assertEquals(InferenceConfidence.EXACT, res23.entries.first().confidence)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in res23.entries.first().evidenceTables)

        // Non-isolated day: another subject (SUBJ_999) also dropped sharply -> Overall MONTH drop must NOT penalize a clear 5!
        val snapsNonIsolated = listOf(
            snap("2026-12-24", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("stuIso", "Галина Г.", 4.50)),
            snap("2026-12-25", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("stuIso", "Галина Г.", 4.20)),
            snap("2026-12-24", RatingDeltaPeriod.YEAR, otherSubjKey, entry("stuIso", "Галина Г.", 5.00)),
            snap("2026-12-25", RatingDeltaPeriod.YEAR, otherSubjKey, entry("stuIso", "Галина Г.", 3.50))
        )
        val resNonIsolated = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 1,
            classHistogram = mapOf(5 to 1),
            ranksBefore = listOf(rank("stuIso", "Галина Г.", 4.20)),
            ranksAfter = listOf(rank("stuIso", "Галина Г.", 4.33)),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = snapsNonIsolated
        )
        assertEquals(5, resNonIsolated.entries.first().inferredMark)
        assertEquals(InferenceConfidence.EXACT, resNonIsolated.entries.first().confidence)
    }

    // ==================== 5. Global Min-Cost Flow Margin Test (Tied -> LIKELY, Broken by Overall MONTH -> EXACT) ====================

    @Test
    fun `two students tied for 1 five slot drop to LIKELY and jump to EXACT when Overall MONTH breaks tie`() {
        val subjId = 801L
        val before = listOf(
            rank("p1", "Ученик А", 3.33),
            rank("p2", "Ученик Б", 3.33)
        )
        val after = listOf(
            rank("p1", "Ученик А", 3.50),
            rank("p2", "Ученик Б", 3.50)
        )
        val histogram = mapOf(5 to 1, 4 to 1)

        // Without Overall MONTH: both fit 4x2 (W=6) and 5x2 (W=18) identically -> margin == 0 -> BOTH LIKELY!
        val tiedResult = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = histogram,
            ranksBefore = before,
            ranksAfter = after,
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId
        )
        val tiedCounts = tiedResult.entries.mapNotNull { it.inferredMark }.groupingBy { it }.eachCount()
        assertEquals(1, tiedCounts[5])
        assertEquals(1, tiedCounts[4])
        assertTrue(tiedResult.entries.all { it.confidence == InferenceConfidence.LIKELY })

        // With Overall MONTH: p1 rises 4.00 (24/6) -> 4.25 (34/8) [+5x2]; p2 drops 4.40 (22/5) -> 4.29 (30/7) [+4x2]
        val disambiguatingSnaps = listOf(
            snap(
                "2026-12-24", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entry("p1", "Ученик А", 4.00),
                entry("p2", "Ученик Б", 4.40)
            ),
            snap(
                "2026-12-25", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entry("p1", "Ученик А", 4.25),
                entry("p2", "Ученик Б", 4.29)
            )
        )
        val resolvedResult = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = histogram,
            ranksBefore = before,
            ranksAfter = after,
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = disambiguatingSnaps
        )
        val byId = resolvedResult.entries.associateBy { it.personId }
        assertEquals(5, byId["p1"]?.inferredMark)
        assertEquals(InferenceConfidence.EXACT, byId["p1"]?.confidence)
        assertEquals(4, byId["p2"]?.inferredMark)
        assertEquals(InferenceConfidence.EXACT, byId["p2"]?.confidence)
    }

    // ==================== 6. Rank-Order Tie-Breaking Probe Disambiguates 2 vs 3 at Tied 4.13 ====================

    @Test
    fun `rank order tie-breaking against user exact unrounded average breaks 2 vs 3 ambiguity at 4_13`() {
        val subjId = 805L
        // User has exact after-average 95/23 = 4.13043... (rounds to 4.13): 20x4 + 2x5 before + 5x1 work = 95/23
        val userMarks = buildList {
            repeat(20) { idx ->
                val day = (idx + 1).toString().padStart(2, '0')
                add(markItem(subjId, "Физика", 4, 1.0, "2026-11-$day"))
            }
            add(markItem(subjId, "Физика", 5, 1.0, "2026-12-01"))
            add(markItem(subjId, "Физика", 5, 1.0, "2026-12-05"))
            add(markItem(subjId, "Физика", 5, 1.0, "2026-12-24"))
        }
        val userSummaries = listOf(SubjectSummary(subject = "Физика", subjectId = subjId, marks = userMarks))

        // Classmate drops 4.29 -> 4.13 on w=1:
        //   m = 3 (W=7, S=30): 33/8 = 4.12500 (< 4.13043 -> MUST rank BELOW user!)
        //   m = 2 (W=14, S=60): 62/15 = 4.13333 (> 4.13043 -> MUST rank ABOVE user!)
        val before = listOf(
            rank("c1", "Дмитрий Д.", 4.29, place = 1),
            rank("me", "Вы", 4.09, place = 2, isCurrentUser = true) // 90/22 = 4.0909
        )
        // Case A: c1 ranked ABOVE user at 4.13 -> exact_c1 >= 4.13043 -> eliminates 3 (4.125), pins 2 (4.1333)!
        val afterAbove = listOf(
            rank("c1", "Дмитрий Д.", 4.13, place = 1),
            rank("me", "Вы", 4.13, place = 2, isCurrentUser = true)
        )
        val resAbove = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 1,
            classHistogram = mapOf(5 to 1, 3 to 1, 2 to 1),
            ranksBefore = before,
            ranksAfter = afterAbove,
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            myMark = 5,
            subjectId = subjId,
            subjectSummaries = userSummaries
        )
        assertEquals(2, resAbove.entries.first { it.personId == "c1" }.inferredMark)

        // Case B: c1 ranked BELOW user at 4.13 -> exact_c1 <= 4.13043 -> eliminates 2 (4.1333), pins 3 (4.125)!
        val afterBelow = listOf(
            rank("me", "Вы", 4.13, place = 1, isCurrentUser = true),
            rank("c1", "Дмитрий Д.", 4.13, place = 2)
        )
        val resBelow = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 1,
            classHistogram = mapOf(5 to 1, 3 to 1, 2 to 1),
            ranksBefore = before,
            ranksAfter = afterBelow,
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            myMark = 5,
            subjectId = subjId,
            subjectSummaries = userSummaries
        )
        assertEquals(3, resBelow.entries.first { it.personId == "c1" }.inferredMark)
    }

    // ==================== 7. Zero-Delta Neutral vs Absent Distinction ====================

    @Test
    fun `zero delta neutral mark confirmed by Overall MONTH beats completely flat absent student`() {
        val subjId = 810L
        val before = listOf(
            rank("u1", "Елена Е.", 4.00),
            rank("u2", "Жанна Ж.", 4.00)
        )
        val after = listOf(
            rank("u1", "Елена Е.", 4.00),
            rank("u2", "Жанна Ж.", 4.00)
        )
        val snaps = listOf(
            // u1 Overall MONTH moves 3.50 (21/6) -> 3.63 (29/8, +4x2!); u2 stays flat 3.50 -> 3.50!
            snap(
                "2026-12-24", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entry("u1", "Елена Е.", 3.50),
                entry("u2", "Жанна Ж.", 3.50)
            ),
            snap(
                "2026-12-25", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entry("u1", "Елена Е.", 3.63),
                entry("u2", "Жанна Ж.", 3.50)
            )
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(4 to 1),
            ranksBefore = before,
            ranksAfter = after,
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = snaps
        )
        val byId = result.entries.associateBy { it.personId }
        assertEquals(4, byId["u1"]?.inferredMark)
        assertEquals(InferenceConfidence.HIGH, byId["u1"]?.confidence)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_MONTH in byId["u1"]?.evidenceTables.orEmpty())
        assertNull(byId["u2"]?.inferredMark)
        assertEquals(InferenceConfidence.UNKNOWN, byId["u2"]?.confidence)
    }

    // ==================== 8. Staggered Multi-Day Grading Window ====================

    @Test
    fun `staggered multi-day grading window captures students graded on D+1 to D+2 under unified histogram`() {
        val subjId = 820L
        val day0 = listOf(
            rank("s1", "Ученик 1", 4.00),
            rank("s2", "Ученик 2", 4.50),
            rank("s3", "Ученик 3", 4.00),
            rank("s4", "Ученик 4", 4.67)
        )
        val day1 = listOf(
            rank("s1", "Ученик 1", 4.29), // graded day 1: 5x2
            rank("s2", "Ученик 2", 4.38), // graded day 1: 4x2
            rank("s3", "Ученик 3", 4.00), // not graded yet
            rank("s4", "Ученик 4", 4.67)  // not graded yet
        )
        val day2 = listOf(
            rank("s1", "Ученик 1", 4.29),
            rank("s2", "Ученик 2", 4.38),
            rank("s3", "Ученик 3", 4.25), // graded day 2: 5x2
            rank("s4", "Ученик 4", 4.50)  // graded day 2: 4x2
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-26",
            workWeight = 2,
            classHistogram = mapOf(5 to 2, 4 to 2),
            ranksBefore = day0,
            ranksAfter = day1,
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            staggeredWindows = listOf(
                StaggeredTransitionWindow(
                    dateBefore = "2026-12-25",
                    dateAfter = "2026-12-26",
                    ranksBefore = day1,
                    ranksAfter = day2
                )
            )
        )

        assertTrue(result.hasStaggeredGrading)
        val byId = result.entries.associateBy { it.personId }
        assertEquals(5, byId["s1"]?.inferredMark)
        assertEquals("2026-12-25", byId["s1"]?.transitionDateAfter)
        assertEquals(4, byId["s2"]?.inferredMark)
        assertEquals(5, byId["s3"]?.inferredMark)
        assertEquals("2026-12-26", byId["s3"]?.transitionDateAfter)
        assertTrue(byId["s3"]?.note.orEmpty().contains("2026-12-26"))
        assertEquals(4, byId["s4"]?.inferredMark)
        assertEquals("2026-12-26", byId["s4"]?.transitionDateAfter)
    }

    // ==================== 9. Multi-Work Same-Day Detector via User's Own Journal ====================

    @Test
    fun `user journal with second mark on same day enables clean composite decomposition`() {
        val subjId = 830L
        val userMarks = listOf(
            markItem(subjId, "Алгебра", 4, 1.0, "2026-12-10"),
            markItem(subjId, "Алгебра", 4, 1.0, "2026-12-15"),
            markItem(subjId, "Алгебра", 4, 1.0, "2026-12-18"),
            markItem(subjId, "Алгебра", 4, 1.0, "2026-12-20"),
            markItem(subjId, "Алгебра", 4, 1.0, "2026-12-22"),
            // Target work (4x2) + extra quiz (5x1) on the exact same day 2026-12-24!
            markItem(subjId, "Алгебра", 4, 2.0, "2026-12-24"),
            markItem(subjId, "Алгебра", 5, 1.0, "2026-12-24")
        )
        val summaries = listOf(SubjectSummary(subject = "Алгебра", subjectId = subjId, marks = userMarks))

        // Classmate c1 also got 4x2 (this work) + 5x1 (extra quiz): 20/5 (4.00) -> 33/8 (4.13)
        // Histogram for THIS x2 work has ONLY {4: 2} (zero fives!).
        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(4 to 2),
            ranksBefore = listOf(
                rank("me", "Вы", 4.00, isCurrentUser = true),
                rank("c1", "Иван И.", 4.00)
            ),
            ranksAfter = listOf(
                rank("me", "Вы", 4.13, isCurrentUser = true),
                rank("c1", "Иван И.", 4.13)
            ),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            myMark = 4,
            subjectId = subjId,
            subjectSummaries = summaries
        )

        val c1 = result.entries.first { it.personId == "c1" }
        assertNotNull(c1)
        assertEquals(4, c1.inferredMark)
        assertTrue(c1.isMultiMarkDay)
        assertTrue(c1.note.contains("Несколько оценок за день"))
    }
}

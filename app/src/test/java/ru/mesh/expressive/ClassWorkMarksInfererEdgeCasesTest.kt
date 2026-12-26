package ru.mesh.expressive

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
import ru.mesh.expressive.feature.marks.ClassWorkInferenceStatus
import ru.mesh.expressive.feature.marks.ClassWorkMarksInferer
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshot
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshotEntry
import ru.mesh.expressive.feature.marks.InferenceConfidence
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import ru.mesh.expressive.feature.marks.StaggeredTransitionWindow

class ClassWorkMarksInfererEdgeCasesTest {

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
        date: String,
        createdAt: String? = null
    ) = MarkItem(
        id = "$subjectId-$date-$value-$weight-${createdAt.orEmpty()}",
        subject = subject,
        subjectId = subjectId,
        value = value,
        rawValue = value.toString(),
        weight = weight,
        date = date,
        createdAt = createdAt
    )

    // ==================== 1. HALF_EVEN vs HALF_UP Exact .xx5 Rational Midpoint Boundaries ====================

    @Test
    fun `half-even and half-up exact xx5 rational midpoints 37_8 and 33_8 resolve without false rejections`() {
        val subjId = 101L

        // Subcase A: HALF_EVEN server rounding without user journal:
        //   stu_1: 27/6 (4.50) + 5x2 -> 37/8 = 4.625 -> 4.62 under HALF_EVEN (impossible under HALF_UP)
        //   stu_2: 27/6 (4.50) + 3x2 -> 33/8 = 4.125 -> 4.12 under HALF_EVEN (impossible under HALF_UP)
        //   stu_3: 25/6 (4.17) + 4x2 -> 33/8 = 4.125 -> 4.12 under HALF_EVEN (at W=6 cohort, beats W=41 alias)
        val resEven = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(5 to 1, 4 to 1, 3 to 1),
            ranksBefore = listOf(
                rank("stu_1", "Анна А", 4.50),
                rank("stu_2", "Борис Б", 4.50),
                rank("stu_3", "Виктор В", 4.17)
            ),
            ranksAfter = listOf(
                rank("stu_1", "Анна А", 4.62),
                rank("stu_2", "Борис Б", 4.12),
                rank("stu_3", "Виктор В", 4.12)
            ),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId
        )

        assertEquals(ClassWorkInferenceStatus.READY, resEven.status)
        val byIdEven = resEven.entries.associateBy { it.personId }
        assertEquals(5, byIdEven["stu_1"]?.inferredMark)
        assertEquals(3, byIdEven["stu_2"]?.inferredMark)
        assertEquals(4, byIdEven["stu_3"]?.inferredMark)

        // Subcase B: HALF_UP confirmed by user's own journal (37/8 = 4.625 reported as 4.63):
        val userMarksUp = listOf(
            markItem(subjId, "Алгебра", 5, 1.0, "2026-12-01"),
            markItem(subjId, "Алгебра", 5, 1.0, "2026-12-03"),
            markItem(subjId, "Алгебра", 5, 1.0, "2026-12-05"),
            markItem(subjId, "Алгебра", 4, 1.0, "2026-12-08"),
            markItem(subjId, "Алгебра", 4, 1.0, "2026-12-10"),
            markItem(subjId, "Алгебра", 4, 1.0, "2026-12-12"),
            markItem(subjId, "Алгебра", 5, 2.0, "2026-12-24")
        )
        val resUp = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(5 to 1, 3 to 1),
            ranksBefore = listOf(
                rank("me", "Ученик 0", 4.50, isCurrentUser = true),
                rank("stu_c1", "Ученик 1", 4.50)
            ),
            ranksAfter = listOf(
                rank("me", "Ученик 0", 4.63, isCurrentUser = true),
                rank("stu_c1", "Ученик 1", 4.13) // 27/6 + 3x2 = 33/8 = 4.125 -> 4.13 under HALF_UP
            ),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            myMark = 5,
            subjectId = subjId,
            subjectSummaries = listOf(SubjectSummary(subject = "Алгебра", subjectId = subjId, marks = userMarksUp))
        )

        val byIdUp = resUp.entries.associateBy { it.personId }
        assertEquals(5, byIdUp["me"]?.inferredMark)
        assertEquals(3, byIdUp["stu_c1"]?.inferredMark)
        assertEquals(InferenceConfidence.EXACT, byIdUp["stu_c1"]?.confidence)
    }

    // ==================== 2. Multi-Day (S, W) Trajectory Across HALF_EVEN Boundary ====================

    @Test
    fun `multi-day trajectory crossing half-even 33_8 equals 4_12 boundary pins W_prev equals 9 and resolves 3 vs 2`() {
        val subjId = 102L
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(subjId)
        val pid = "stu_he_hist"
        val name = "Ученик 1"

        // Trajectory: 15/3 (5.00) -> +4x3 = 27/6 (4.50) -> +3x2 = 33/8 (4.125 -> 4.12 HALF_EVEN!) -> +5x1 = 38/9 (4.22)
        // Old snapshot on 2026-11-15 (>5-day gap) must be ignored.
        val snaps = listOf(
            snap("2026-11-15", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 2.50)),
            snap("2026-12-14", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 5.00)),
            snap("2026-12-16", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.50)),
            snap("2026-12-18", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.12)),
            snap("2026-12-21", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.22))
        )

        // On 2026-12-21 -> 2026-12-22 (workWeight = 2): 4.22 -> 4.00
        // Without W=9 pin, both 3x2 (38/9 -> 44/11 = 4.00) and 2x2 (76/18 -> 80/20 = 4.00) fit!
        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-21",
            todayIso = "2026-12-22",
            workWeight = 2,
            classHistogram = mapOf(3 to 2, 2 to 2),
            ranksBefore = listOf(rank(pid, name, 4.22)),
            ranksAfter = listOf(rank(pid, name, 4.00)),
            dateBefore = "2026-12-21",
            dateAfter = "2026-12-22",
            subjectId = subjId,
            allSnapshots = snaps
        )

        val entry = result.entries.first()
        assertEquals(3, entry.inferredMark)
        assertTrue(
            entry.confidence == InferenceConfidence.EXACT ||
                entry.confidence == InferenceConfidence.HIGH
        )
    }

    // ==================== 3. High-W (W = 90 > 60) Multi-Day Trajectory & Heavy Weight x5 Exam ====================

    @Test
    fun `high-weight x5 exam on student with W_prev equals 90 reconstructs multi-day trajectory beyond W 60 cap`() {
        val subjId = 103L
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(subjId)
        val pid = "stu_w90"
        val name = "Ученик 2"

        // 6-day continuous +5x1 chain at W = 85..90 (+0.01 per step, impossible for any W <= 60):
        //   353/85 (4.15) -> 358/86 (4.16) -> 363/87 (4.17) -> 368/88 (4.18) -> 373/89 (4.19) -> 378/90 (4.20)
        val snaps = listOf(
            snap("2026-12-16", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.15)),
            snap("2026-12-17", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.16)),
            snap("2026-12-18", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.17)),
            snap("2026-12-21", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.18)),
            snap("2026-12-22", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.19)),
            snap("2026-12-23", RatingDeltaPeriod.YEAR, subjKey, entry(pid, name, 4.20))
        )

        // On workWeight = 5, 4.20 -> 4.08 collides between:
        //   m = 3 at W = 45 (189/45 + 15/5 = 204/50 = 4.08)
        //   m = 2 at W = 90 (378/90 + 10/5 = 388/95 = 4.0842 -> 4.08)
        // Extended 1..180 history tracker pins W ≈ 90 and selects m = 2!
        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-23",
            todayIso = "2026-12-24",
            workWeight = 5,
            classHistogram = mapOf(3 to 2, 2 to 2),
            ranksBefore = listOf(rank(pid, name, 4.20)),
            ranksAfter = listOf(rank(pid, name, 4.08)),
            dateBefore = "2026-12-23",
            dateAfter = "2026-12-24",
            subjectId = subjId,
            allSnapshots = snaps
        )

        val inferred = result.entries.first()
        assertEquals(2, inferred.inferredMark)
    }

    // ==================== 4. Few Marks (W <= 3) vs Many Marks (W >= 35) Cohort Calibration on High Weights ====================

    @Test
    fun `cohort weight estimator separates W_prev equals 2 from W_prev equals 35 on high-weight x4 and x5 works`() {
        // Subcase A: Early-year class with W_prev = 2 on a weight = 4 control work.
        // Target student goes 4.00 -> 3.33, which fits m = 3 at W = 2 (8/2 -> 20/6) AND m = 2 at W = 8 (32/8 -> 40/12).
        // Unambiguous classmates c1..c3 establish cohort W_prev = 2 -> target must get m = 3!
        val resLowW = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-09-18",
            todayIso = "2026-09-19",
            workWeight = 4,
            classHistogram = mapOf(5 to 2, 3 to 1, 2 to 2),
            ranksBefore = listOf(
                rank("c1", "Ученик 1", 4.50), // 9/2 + 5x4 = 29/6 = 4.83 (uniquely m=5, W=2)
                rank("c2", "Ученик 2", 4.00), // 8/2 + 5x4 = 28/6 = 4.67 (uniquely m=5, W=2)
                rank("c3", "Ученик 3", 3.00), // 6/2 + 2x4 = 14/6 = 2.33 (uniquely m=2, W=2)
                rank("target_low", "Ученик 4", 4.00)
            ),
            ranksAfter = listOf(
                rank("c1", "Ученик 1", 4.83),
                rank("c2", "Ученик 2", 4.67),
                rank("c3", "Ученик 3", 2.33),
                rank("target_low", "Ученик 4", 3.33)
            ),
            dateBefore = "2026-09-18",
            dateAfter = "2026-09-19",
            subjectId = 104L
        )
        val lowMap = resLowW.entries.associateBy { it.personId }
        assertEquals(3, lowMap["target_low"]?.inferredMark)

        // Subcase B: Late-year class with W_prev = 35 on a weight = 5 exam.
        // Target student goes 4.00 -> 3.75, which fits m = 3 at W = 15 (60/15 -> 75/20 = 3.75)
        // AND m = 2 at W = 35 (140/35 -> 150/40 = 3.75).
        // Unambiguous classmates c1..c3 establish cohort W_prev = 35 -> target must get m = 2!
        val resHighW = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-05-15",
            todayIso = "2026-05-16",
            workWeight = 5,
            classHistogram = mapOf(5 to 2, 3 to 2, 2 to 2),
            ranksBefore = listOf(
                rank("c1", "Ученик 1", 4.00), // 140/35 + 5x5 = 165/40 = 4.125 -> 4.13 (uniquely m=5, W=35)
                rank("c2", "Ученик 2", 4.51), // 158/35 + 5x5 = 183/40 = 4.575 -> 4.58 (uniquely m=5, W=35)
                rank("c3", "Ученик 3", 3.00), // 105/35 + 2x5 = 115/40 = 2.875 -> 2.88 (uniquely m=2, W=35)
                rank("target_high", "Ученик 4", 4.00)
            ),
            ranksAfter = listOf(
                rank("c1", "Ученик 1", 4.13),
                rank("c2", "Ученик 2", 4.58),
                rank("c3", "Ученик 3", 2.88),
                rank("target_high", "Ученик 4", 3.75)
            ),
            dateBefore = "2026-05-15",
            dateAfter = "2026-05-16",
            subjectId = 105L
        )
        val highMap = resHighW.entries.associateBy { it.personId }
        assertEquals(2, highMap["target_high"]?.inferredMark)
    }

    // ==================== 5. High-W (W >= 35) Zero-Delta Neutral Mark Confirmed by Subject MONTH ====================

    @Test
    fun `high-W zero-delta 4_32 to 4_32 student with distToInt 0_32 is detected via Subject MONTH and wide neutral window`() {
        val subjId = 106L
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(subjId)

        // u1 has W_year = 37, S_year = 160 (160/37 = 4.3243 -> 4.32). Getting 4x1 yields 164/38 = 4.3158 -> 4.32 (delta = 0.00!),
        // even though |4.32 - 4.00| = 0.32 > 0.15!
        // Meanwhile Subject MONTH snapshot (passed in allSnapshots) drops 4.60 (23/5) -> 4.50 (27/6), proving +4x1!
        // u2 is absent (4.32 -> 4.32 on Subject YEAR, flat 4.60 -> 4.60 on Subject MONTH).
        val snaps = listOf(
            snap(
                "2026-12-24", RatingDeltaPeriod.MONTH, subjKey,
                entry("u1", "Анна А", 4.60),
                entry("u2", "Борис Б", 4.60)
            ),
            snap(
                "2026-12-25", RatingDeltaPeriod.MONTH, subjKey,
                entry("u1", "Анна А", 4.50),
                entry("u2", "Борис Б", 4.60)
            )
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 1,
            classHistogram = mapOf(4 to 1),
            ranksBefore = listOf(
                rank("u1", "Анна А", 4.32),
                rank("u2", "Борис Б", 4.32)
            ),
            ranksAfter = listOf(
                rank("u1", "Анна А", 4.32),
                rank("u2", "Борис Б", 4.32)
            ),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = snaps
        )

        val byId = result.entries.associateBy { it.personId }
        assertEquals(4, byId["u1"]?.inferredMark)
        assertEquals(InferenceConfidence.HIGH, byId["u1"]?.confidence)
        assertTrue("Предмет (Мес)" in byId["u1"]?.evidenceTables.orEmpty())
        assertNull(byId["u2"]?.inferredMark)
    }

    // ==================== 6. Joint (Subject YEAR, Subject MONTH) Algebraic Coupling (W_month <= W_year) ====================

    @Test
    fun `algebraic coupling W_month leq W_year eliminates impossible month alias and disambiguates 5 vs 4`() {
        val subjId = 107L

        // Subject YEAR (workWeight = 2): 3.67 -> 3.80 fits:
        //   m = 4 (x2) ONLY at W_year = 3, S_year = 11 (11/3 -> 19/5 = 3.80)
        //   m = 5 (x2) at W_year = 18, S_year = 66 (66/18 -> 76/20 = 3.80)
        // Subject MONTH (averageMark30): 3.25 -> 3.50 fits:
        //   m = 4 (x2) at W_month = 4, S_month = 13 (13/4 -> 21/6 = 3.50) -> IMPOSSIBLE because W_month(4) > W_year(3)!
        //   m = 5 (x2) at W_month = 12, S_month = 39 (39/12 -> 49/14 = 3.50) -> VALID: W_old = 6, S_old = 27 in [12..30]!
        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(5 to 1, 4 to 1),
            ranksBefore = listOf(rank("stu_coupled", "Ученик 1", avg = 3.67, avg30 = 3.25)),
            ranksAfter = listOf(rank("stu_coupled", "Ученик 1", avg = 3.80, avg30 = 3.50)),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId
        )

        val entry = result.entries.first()
        assertEquals(5, entry.inferredMark)
        assertTrue("Предмет (Мес)" in entry.evidenceTables)
    }

    // ==================== 7. Rolling 30-Day Window Expiration Reconciliation Across Overall Tables ====================

    @Test
    fun `rolling 30-day Overall MONTH drop does not contradict mark 5 when Overall SEMESTER and YEAR confirm it`() {
        val subjId = 108L

        // Student gets +5x2 on Subject YEAR: 4.00 (20/5) -> 4.29 (30/7).
        // Overall SEMESTER confirms +5x2: 4.00 (100/25) -> 4.07 (110/27).
        // Overall YEAR confirms +5x2: 4.10 (205/50) -> 4.13 (215/52).
        // Overall MONTH drops 4.40 -> 4.25 because old fives from 31 days ago rolled out of the 30d window!
        val snaps = listOf(
            snap("2026-12-24", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.40)),
            snap("2026-12-25", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.25)),
            snap("2026-12-24", RatingDeltaPeriod.SEMESTER, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.00)),
            snap("2026-12-25", RatingDeltaPeriod.SEMESTER, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.07)),
            snap("2026-12-24", RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.10)),
            snap("2026-12-25", RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.13))
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(5 to 1),
            ranksBefore = listOf(rank("s1", "Ученик 1", 4.00)),
            ranksAfter = listOf(rank("s1", "Ученик 1", 4.29)),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = snaps
        )

        val entry = result.entries.first()
        assertEquals(5, entry.inferredMark)
        assertEquals(InferenceConfidence.EXACT, entry.confidence)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_SEMESTER in entry.evidenceTables)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_OVERALL_YEAR in entry.evidenceTables)
    }

    // ==================== 8. Unobserved Other-Subject Drop Across All 3 Correlated Overall Tables ====================

    @Test
    fun `unobserved bad mark in another subject dropping all 3 Overall tables does not discard unique target-subject 5`() {
        val subjId = 109L

        // s1 jumps 4.00 -> 4.29 (w=2, uniquely m=5), while an unsnapshotted subject dropped Overall MONTH/SEMESTER/YEAR
        val snaps = listOf(
            snap("2026-12-24", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.30)),
            snap("2026-12-25", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 3.90)),
            snap("2026-12-24", RatingDeltaPeriod.SEMESTER, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.25)),
            snap("2026-12-25", RatingDeltaPeriod.SEMESTER, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.05)),
            snap("2026-12-24", RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.20)),
            snap("2026-12-25", RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL, entry("s1", "Ученик 1", 4.10))
        )

        val resUnannounced = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(5 to 1),
            ranksBefore = listOf(rank("s1", "Ученик 1", 4.00)),
            ranksAfter = listOf(rank("s1", "Ученик 1", 4.29)),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = snaps
        )
        assertEquals(5, resUnannounced.entries.first().inferredMark)
        assertEquals(InferenceConfidence.LIKELY, resUnannounced.entries.first().confidence)

        // When the user's own diary confirms another subject (999L) was also graded that day, confidence rises cleanly!
        val otherSubjectSummaries = listOf(
            SubjectSummary(
                subject = "История",
                subjectId = 999L,
                marks = listOf(markItem(999L, "История", 4, 2.0, "2026-12-24"))
            )
        )
        val resKnownOtherSubj = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(5 to 1),
            ranksBefore = listOf(rank("s1", "Ученик 1", 4.00)),
            ranksAfter = listOf(rank("s1", "Ученик 1", 4.29)),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = snaps,
            subjectSummaries = otherSubjectSummaries
        )
        assertEquals(5, resKnownOtherSubj.entries.first().inferredMark)
        assertTrue(resKnownOtherSubj.entries.first().confidence in setOf(InferenceConfidence.HIGH, InferenceConfidence.EXACT))
    }

    // ==================== 9. Hard Histogram Capacity Invariant Under Adversarial Collisions & myMark Mismatch ====================

    @Test
    fun `hard histogram capacity assigned_m leq histogram_m holds strictly even under overcrowded collisions and mismatched myMark`() {
        val histogram = mapOf(5 to 2, 4 to 2, 3 to 1) // 0 twos in this work's histogram!
        val before = listOf(
            rank("me", "Ученик 0", 4.00, isCurrentUser = true),
            rank("s1", "Ученик 1", 4.00),
            rank("s2", "Ученик 2", 4.20),
            rank("s3", "Ученик 3", 3.80),
            rank("s4", "Ученик 4", 4.25),
            rank("s5", "Ученик 5", 4.50),
            rank("s6", "Ученик 6", 4.67),
            rank("s7", "Ученик 7", 3.25),
            rank("s8", "Ученик 8", 4.40),
            rank("s9", "Ученик 9", 4.20),
            rank("s10", "Ученик 10", 4.00),
            rank("s11", "Ученик 11", 3.80)
        )
        val after = listOf(
            rank("me", "Ученик 0", 3.67, isCurrentUser = true),
            rank("s1", "Ученик 1", 4.29),
            rank("s2", "Ученик 2", 4.43),
            rank("s3", "Ученик 3", 4.14),
            rank("s4", "Ученик 4", 4.50),
            rank("s5", "Ученик 5", 4.38),
            rank("s6", "Ученик 6", 4.50),
            rank("s7", "Ученик 7", 3.50),
            rank("s8", "Ученик 8", 4.29),
            rank("s9", "Ученик 9", 3.86),
            rank("s10", "Ученик 10", 3.67),
            rank("s11", "Ученик 11", 3.57)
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
            myMark = 2 // 2 is NOT in histogram {5:2, 4:2, 3:1} -> must NOT violate histogram[2] == 0!
        )

        val counts = result.entries.mapNotNull { it.inferredMark }.groupingBy { it }.eachCount()
        for (m in 2..5) {
            val assigned = counts[m] ?: 0
            val allowed = histogram[m] ?: 0
            assertTrue("Histogram capacity violated for mark $m: assigned=$assigned > allowed=$allowed", assigned <= allowed)
        }
        assertEquals(0, counts[2] ?: 0)
    }

    // ==================== 10. Multi-Work Same-Day Collision With High-Weight Secondary Exam (w2 = 4) ====================

    @Test
    fun `same-day high-weight w2 equals 4 extra exam decomposes upward-jumping 3x1 plus 5x4 and separates exam-only student`() {
        val subjId = 110L
        val userMarks = listOf(
            markItem(subjId, "Физика", 4, 1.0, "2026-12-05"),
            markItem(subjId, "Физика", 4, 1.0, "2026-12-08"),
            markItem(subjId, "Физика", 4, 1.0, "2026-12-11"),
            markItem(subjId, "Физика", 4, 1.0, "2026-12-15"),
            markItem(subjId, "Физика", 4, 1.0, "2026-12-18"),
            // Target quiz (4x1) + same-day semester exam (5x4)
            markItem(subjId, "Физика", 4, 1.0, "2026-12-24"),
            markItem(subjId, "Физика", 5, 4.0, "2026-12-24")
        )
        val summaries = listOf(SubjectSummary(subject = "Физика", subjectId = subjId, marks = userMarks))

        // c_both: 20/5 (4.00) + 3x1 (quiz) + 5x4 (exam) = 43/10 = 4.30 (jumped UP despite getting 3 on quiz!)
        // c_exam_only: 20/5 (4.00) + 5x4 (exam only, missed quiz) = 40/9 = 4.44, confirmed by Overall MONTH 4.00 (40/10) -> 4.29 (60/14)
        val snaps = listOf(
            snap(
                "2026-12-24", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entry("c_both", "Ученик 1", 4.00),      // 40/10 -> +23/+5 = 63/15 = 4.20
                entry("c_exam_only", "Ученик 2", 4.00)  // 40/10 -> +20/+4 = 60/14 = 4.29
            ),
            snap(
                "2026-12-25", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entry("c_both", "Ученик 1", 4.20),
                entry("c_exam_only", "Ученик 2", 4.29)
            )
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 1,
            classHistogram = mapOf(4 to 1, 3 to 1),
            ranksBefore = listOf(
                rank("me", "Ученик 0", 4.00, isCurrentUser = true),
                rank("c_both", "Ученик 1", 4.00),
                rank("c_exam_only", "Ученик 2", 4.00)
            ),
            ranksAfter = listOf(
                rank("me", "Ученик 0", 4.40, isCurrentUser = true),
                rank("c_both", "Ученик 1", 4.30),
                rank("c_exam_only", "Ученик 2", 4.44)
            ),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            myMark = 4,
            subjectId = subjId,
            allSnapshots = snaps,
            subjectSummaries = summaries
        )

        val byId = result.entries.associateBy { it.personId }
        assertEquals(4, byId["me"]?.inferredMark)
        assertEquals(3, byId["c_both"]?.inferredMark)
        assertTrue(byId["c_both"]?.isMultiMarkDay == true)
        assertTrue(byId["c_both"]?.note.orEmpty().contains("×4"))
        assertNull(byId["c_exam_only"]?.inferredMark)
    }

    // ==================== 11. Delayed Grading (workDate < dateBefore, createdAt == dateBefore) & myMark == null ====================

    @Test
    fun `delayed grading with workDate earlier than dateBefore and myMark null calibrates exact W_before without false extra work`() {
        val subjId = 111L
        // User has 4 prior 4x1 marks (W_before = 4, S_before = 16 -> 4.00), plus an essay from lesson 2026-12-18
        // graded on 2026-12-24 (createdAt = 2026-12-24T17:00:00, value = 4, weight = 3.0).
        val userMarks = listOf(
            markItem(subjId, "Литература", 4, 1.0, "2026-12-01"),
            markItem(subjId, "Литература", 4, 1.0, "2026-12-05"),
            markItem(subjId, "Литература", 4, 1.0, "2026-12-10"),
            markItem(subjId, "Литература", 4, 1.0, "2026-12-14"),
            markItem(subjId, "Литература", 4, 3.0, date = "2026-12-18", createdAt = "2026-12-24T17:00:00")
        )
        val summaries = listOf(SubjectSummary(subject = "Литература", subjectId = subjId, marks = userMarks))

        // Classmate c1 goes 4.00 -> 3.57 on workWeight = 3:
        //   At true W_before = 4 (16/4): m = 3 (x3) -> 25/7 = 3.5714 -> 3.57!
        //   At inflated W_before = 7 (28/7): m = 2 (x3) -> 34/10 = 3.40 (doesn't fit), at W = 11 (44/11): m = 2 -> 50/14 = 3.5714 -> 3.57!
        // With clean W_before = 4 calibration and no false extraSameDayWeights, c1 gets m = 3 as a pure SINGLE (isMultiMarkDay == false)!
        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-18",
            todayIso = "2026-12-25",
            workWeight = 3,
            classHistogram = mapOf(4 to 1, 3 to 1, 2 to 1),
            ranksBefore = listOf(
                rank("me", "Ученик 0", 4.00, isCurrentUser = true),
                rank("c1", "Ученик 1", 4.00)
            ),
            ranksAfter = listOf(
                rank("me", "Ученик 0", 4.00, isCurrentUser = true),
                rank("c1", "Ученик 1", 3.57)
            ),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            myMark = null,
            subjectId = subjId,
            subjectSummaries = summaries
        )

        val c1 = result.entries.first { it.personId == "c1" }
        assertEquals(3, c1.inferredMark)
        assertFalse(c1.isMultiMarkDay)
    }

    // ==================== 12. Historical Work Time-Scoping (Zero Future-Mark Leakage) ====================

    @Test
    fun `historical November work scopes out December marks during calibration and preserves HALF_EVEN and W_before`() {
        val subjId = 112L
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(subjId)

        // Up to 2026-11-11, user had 27/6 (4.50) + 5x2 on 2026-11-10 = 37/8 = 4.625 -> reported 4.62 (HALF_EVEN!).
        // Later in December (2026-12-01..2026-12-20), user accumulated 20 more marks!
        val marks = buildList {
            add(markItem(subjId, "Химия", 5, 1.0, "2026-10-10"))
            add(markItem(subjId, "Химия", 5, 1.0, "2026-10-15"))
            add(markItem(subjId, "Химия", 5, 1.0, "2026-10-20"))
            add(markItem(subjId, "Химия", 4, 1.0, "2026-10-25"))
            add(markItem(subjId, "Химия", 4, 1.0, "2026-11-01"))
            add(markItem(subjId, "Химия", 4, 1.0, "2026-11-05"))
            add(markItem(subjId, "Химия", 5, 2.0, "2026-11-10"))
            repeat(20) { idx ->
                val day = (idx + 1).toString().padStart(2, '0')
                add(markItem(subjId, "Химия", 3, 1.0, "2026-12-$day"))
            }
        }
        val futurePollutedSnapshots = listOf(
            snap("2026-12-22", RatingDeltaPeriod.YEAR, subjKey, entry("me", "Ученик 0", 3.46, isCurrentUser = true))
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-11-10",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(5 to 1, 3 to 1),
            ranksBefore = listOf(
                rank("me", "Ученик 0", 4.50, isCurrentUser = true),
                rank("c_nov", "Ученик 1", 4.50)
            ),
            ranksAfter = listOf(
                rank("me", "Ученик 0", 4.62, isCurrentUser = true),
                rank("c_nov", "Ученик 1", 4.12) // 27/6 + 3x2 = 33/8 = 4.125 -> 4.12 under HALF_EVEN
            ),
            dateBefore = "2026-11-10",
            dateAfter = "2026-11-11",
            myMark = 5,
            subjectId = subjId,
            allSnapshots = futurePollutedSnapshots,
            subjectSummaries = listOf(SubjectSummary(subject = "Химия", subjectId = subjId, marks = marks))
        )

        val cNov = result.entries.first { it.personId == "c_nov" }
        assertEquals(3, cNov.inferredMark)
        assertEquals(InferenceConfidence.EXACT, cNov.confidence)
    }

    // ==================== 13. Staggered Grading Window Missing Intermediate Entry Fallback ====================

    @Test
    fun `staggered grading window preserves Day 0 baseline when student is omitted from intermediate Day 1 snapshot`() {
        val day0 = listOf(
            rank("s1", "Ученик 1", 4.00),
            rank("s_omitted", "Ученик 2", 4.50) // 18/4 = 4.50 on Day 0
        )
        val day1 = listOf(
            rank("s1", "Ученик 1", 4.29) // graded 5x2 on Day 1; s_omitted temporarily missing from Day 1 list!
        )
        val day2 = listOf(
            rank("s1", "Ученик 1", 4.29),
            rank("s_omitted", "Ученик 2", 4.00) // 18/4 + 3x2 = 24/6 = 4.00 on Day 2 (NOT a first-ever 4!)
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-23",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(5 to 1, 3 to 1),
            ranksBefore = day0,
            ranksAfter = day1,
            dateBefore = "2026-12-23",
            dateAfter = "2026-12-24",
            subjectId = 113L,
            staggeredWindows = listOf(
                StaggeredTransitionWindow(
                    dateBefore = "2026-12-24",
                    dateAfter = "2026-12-25",
                    ranksBefore = day1,
                    ranksAfter = day2
                )
            )
        )

        assertTrue(result.hasStaggeredGrading)
        val byId = result.entries.associateBy { it.personId }
        assertEquals(5, byId["s1"]?.inferredMark)
        val omitted = byId["s_omitted"]
        assertNotNull(omitted)
        assertEquals(4.50, omitted!!.avgBefore, 1e-6)
        assertEquals(4.00, omitted.avgAfter, 1e-6)
        assertEquals(3, omitted.inferredMark)
    }

    // ==================== 14. High-Weight Retake Edit (deltaEdit = +9) & Expired Weighted Control-Work Dot Deletion (wDel = 3) ====================

    @Test
    fun `high-weight x3 retake edit and x3 expired dot deletion decompose cleanly with Overall MONTH confirmation`() {
        val subjId = 114L

        // s_retake: 16/5 (3.20) + today's 4x2 (+8, +2) + retake of old >30d 2x3 -> 5x3 (+9, +0) = 33/7 = 4.71
        //   Overall MONTH (30d window only sees today's 4x2): 4.20 (21/5) -> 4.14 (29/7)
        // s_dot_del: 26/8 (3.25) + today's 4x2 (+8, +2) - expired >30d dot 2x3 (-6, -3) = 28/7 = 4.00
        //   Overall MONTH (30d window only sees today's 4x2): 4.50 (27/6) -> 4.38 (35/8)
        val snaps = listOf(
            snap(
                "2026-12-24", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entry("s_retake", "Ученик 1", 4.20),
                entry("s_dot_del", "Ученик 2", 4.50)
            ),
            snap(
                "2026-12-25", RatingDeltaPeriod.MONTH, ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entry("s_retake", "Ученик 1", 4.14),
                entry("s_dot_del", "Ученик 2", 4.38)
            )
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-24",
            todayIso = "2026-12-25",
            workWeight = 2,
            classHistogram = mapOf(4 to 2),
            ranksBefore = listOf(
                rank("s_retake", "Ученик 1", 3.20),
                rank("s_dot_del", "Ученик 2", 3.25)
            ),
            ranksAfter = listOf(
                rank("s_retake", "Ученик 1", 4.71),
                rank("s_dot_del", "Ученик 2", 4.00)
            ),
            dateBefore = "2026-12-24",
            dateAfter = "2026-12-25",
            subjectId = subjId,
            allSnapshots = snaps
        )

        val byId = result.entries.associateBy { it.personId }
        assertEquals(4, byId["s_retake"]?.inferredMark)
        assertTrue(byId["s_retake"]?.isMultiMarkDay == true)
        assertEquals(4, byId["s_dot_del"]?.inferredMark)
        assertTrue(byId["s_dot_del"]?.isMultiMarkDay == true)
    }
}

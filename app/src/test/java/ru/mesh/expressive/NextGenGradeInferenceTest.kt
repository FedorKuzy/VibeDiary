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
import ru.mesh.expressive.feature.marks.AverageRoundingMode
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshot
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshotEntry
import ru.mesh.expressive.feature.marks.CohortDaySignal
import ru.mesh.expressive.feature.marks.InferredMarkPart
import ru.mesh.expressive.feature.marks.ManualMarkAnchor
import ru.mesh.expressive.feature.marks.OverallAggregationFormula
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod

class NextGenGradeInferenceTest {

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

    // ==================== FEATURE 1: Rank-Order Tie-Breaking Probe ====================

    @Test
    fun `rank-order probe tightens rounding interval and eliminates +5x1 when classmate is ranked above user at 4_56`() {
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(202L)
        val userKey = ClassmateRatingDeltaStore.studentKey("me", 1L, "Я")
        val classmateKey = ClassmateRatingDeltaStore.studentKey("ivan", 2L, "Иванов")

        // У пользователя ровно 9 пятёрок и 7 четвёрок => S = 73, W = 16 => exact = 4.562500 (отображается 4.56)
        val userMarks = buildList {
            repeat(9) { i -> add(mark(202L, "Физика", 5, 1.0, "2025-10-${10 + i}")) }
            repeat(7) { i -> add(mark(202L, "Физика", 4, 1.0, "2025-10-${19 + i}")) }
        }
        val userSummaries = listOf(SubjectSummary(subject = "Физика", subjectId = 202L, marks = userMarks))

        // 1) Прямая проверка чистого хелпера computeRankProbeIntervalFromRanks
        val ranksAbove = listOf(
            AcademicClassRankItem(rankPlace = 1, averageMark = 4.56, personId = "ivan", displayName = "Иванов", profileId = 2L, isCurrentUser = false),
            AcademicClassRankItem(rankPlace = 2, averageMark = 4.56, personId = "me", displayName = "Я", profileId = 1L, isCurrentUser = true)
        )
        val probeAbove = ClassmateRatingDeltaStore.computeRankProbeIntervalFromRanks(
            targetStudentKey = classmateKey,
            currentRankOrder = ranksAbove,
            userExactAvg = 73.0 / 16.0
        )
        assertNotNull(probeAbove)
        assertTrue(probeAbove!!.tightenedByUser)
        assertEquals(4.5625, probeAbove.lowExact, 1e-6)
        assertEquals(4.565, probeAbove.highExact, 1e-6)
        assertFalse(probeAbove.contains(41.0 / 9.0))   // 4.5556 < 4.5625 -> отсечено!
        assertFalse(probeAbove.contains(114.0 / 25.0)) // 4.5600 < 4.5625 -> отсечено!
        assertTrue(probeAbove.contains(73.0 / 16.0))   // 4.5625 >= 4.5625 -> проходит!

        // 2) End-to-end: Иванов прыгает 4.50 -> 4.56 и стоит ВЫШЕ пользователя (4.5625).
        // Зонд порядка отсекает +5(×1) (41/9=4.5556) и +5(×3) (114/25=4.5600) и выбирает +5(×2) (73/16=4.5625)!
        val snapsAbove = listOf(
            snap(
                "2025-11-11", RatingDeltaPeriod.YEAR, subjKey,
                entry("me", 4.56, rank = 1, name = "Я", profileId = 1L, isCurrentUser = true),
                entry("ivan", 4.50, rank = 2, name = "Иванов", profileId = 2L)
            ),
            snap(
                "2025-11-12", RatingDeltaPeriod.YEAR, subjKey,
                entry("ivan", 4.56, rank = 1, name = "Иванов", profileId = 2L),
                entry("me", 4.56, rank = 2, name = "Я", profileId = 1L, isCurrentUser = true)
            )
        )
        val deltasAbove = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = snapsAbove,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(subjKey to "Физика"),
            currentRankOrder = ranksAbove
        )
        val ivanAbove = deltasAbove.firstOrNull { it.personId == "ivan" }
        assertNotNull(ivanAbove)
        assertTrue(ivanAbove!!.rankProbeTightened)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_RANK_ORDER in ivanAbove.evidenceTables)
        assertEquals(listOf(InferredMarkPart(5, 2)), ivanAbove.inference.candidates.first().marks)
        assertTrue(ivanAbove.inference.candidates.none { it.marks == listOf(InferredMarkPart(5, 1)) })

        // 3) Обратный случай: Иванов стоит НИЖЕ пользователя с exact = 155/34 = 4.55882 (отображается 4.56).
        //    Зонд отсекает 73/16 = 4.5625 и 114/25 = 4.5600, оставляя только 4.5556 (41/9 при N=9 или 82/18 при N=18)!
        val ranksBelow = listOf(
            AcademicClassRankItem(rankPlace = 1, averageMark = 4.56, personId = "me", displayName = "Я", profileId = 1L, isCurrentUser = true),
            AcademicClassRankItem(rankPlace = 2, averageMark = 4.56, personId = "ivan", displayName = "Иванов", profileId = 2L, isCurrentUser = false)
        )
        val snapsBelow = listOf(
            snap(
                "2025-11-11", RatingDeltaPeriod.YEAR, subjKey,
                entry("me", 4.56, rank = 1, name = "Я", profileId = 1L, isCurrentUser = true),
                entry("ivan", 4.50, rank = 2, name = "Иванов", profileId = 2L)
            ),
            snap(
                "2025-11-12", RatingDeltaPeriod.YEAR, subjKey,
                entry("me", 4.56, rank = 1, name = "Я", profileId = 1L, isCurrentUser = true),
                entry("ivan", 4.56, rank = 2, name = "Иванов", profileId = 2L)
            )
        )
        val deanonBelow = ClassmateRatingDeltaStore.deAnonymizeSubjectMultiTableFromSnapshots(
            allSnapshots = snapsBelow,
            subjectId = 202L,
            studentKey = classmateKey,
            profileId = 2L,
            displayName = "Иванов",
            period = RatingDeltaPeriod.YEAR,
            currentRankOrder = ranksBelow,
            userExactAvgOverride = 155.0 / 34.0
        )
        assertTrue(deanonBelow.isValid)
        assertTrue(deanonBelow.rankProbeTightened)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_RANK_ORDER in deanonBelow.evidenceTables)
        assertFalse(16 in deanonBelow.allLatticeFeasibleN) // 73/16 = 4.5625 > 4.5588 -> отсечено!
        assertFalse(25 in deanonBelow.allLatticeFeasibleN) // 114/25 = 4.5600 > 4.5588 -> отсечено!
        assertTrue(9 in deanonBelow.allLatticeFeasibleN)   // 41/9 = 4.5556 <= 4.5588 -> выживает!

        // 4) Проверка в deAnonymizeSubjectMultiTableFromSnapshots для ranksAbove:
        //    зонд отсекает N=9 (41/9) и N=25 (114/25) и фиксирует N=16 (73/16)!
        val deanonAbove = ClassmateRatingDeltaStore.deAnonymizeSubjectMultiTableFromSnapshots(
            allSnapshots = snapsAbove,
            subjectId = 202L,
            studentKey = classmateKey,
            profileId = 2L,
            displayName = "Иванов",
            period = RatingDeltaPeriod.YEAR,
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(subjKey to "Физика"),
            currentRankOrder = ranksAbove
        )
        assertTrue(deanonAbove.isValid)
        assertTrue(deanonAbove.rankProbeTightened)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_RANK_ORDER in deanonAbove.evidenceTables)
        assertFalse(9 in deanonAbove.allLatticeFeasibleN)
        assertEquals(16, deanonAbove.estimatedWeightSum)
        assertEquals(73, deanonAbove.estimatedWeightedSum)

        // 5) Перестановка позиций (rank swap) при плоском 4.56 -> 4.56 с пользователем подтверждает скрытую нейтральную «5»!
        val beforeSwap = listOf(
            entry("me", 4.56, rank = 1, name = "Я", profileId = 1L, isCurrentUser = true),
            entry("ivan", 4.56, rank = 2, name = "Иванов", profileId = 2L)
        )
        val afterSwap = listOf(
            entry("ivan", 4.56, rank = 1, name = "Иванов", profileId = 2L),
            entry("me", 4.56, rank = 2, name = "Я", profileId = 1L, isCurrentUser = true)
        )
        val (swapDir, swappedWithUser) = ClassmateRatingDeltaStore.detectTiedRankSwap(
            targetStudentKey = classmateKey,
            beforeEntries = beforeSwap,
            afterEntries = afterSwap,
            userExactBefore = 73.0 / 16.0,
            userExactAfter = 73.0 / 16.0
        )
        assertEquals(1, swapDir)
        assertTrue(swappedWithUser)
        assertTrue(userKey.isNotBlank())
    }

    // ==================== FEATURE 2: Auto-Subgroup Graph Discovery (Jaccard Co-Jump Clustering) ====================

    @Test
    fun `discoverSubjectSubgroups splits 2-group English class and isolates user work calendar to own subgroup`() {
        val engKey = ClassmateRatingDeltaStore.subjectKeyFor(501L)
        val groupA = listOf("a1", "a2", "a3", "a4", "a5") // a1 = текущий пользователь (Подгруппа A)
        val groupB = listOf("b1", "b2", "b3", "b4", "b5") // Подгруппа B (другой учитель и расписание!)

        // Состояния (S, W) для генерации реалистичных ежедневных снимков:
        // - Группа A пишет работы 10-02, 10-06, 10-09, 10-13
        // - Группа B пишет работы 10-03, 10-07, 10-10, 10-14 (на 10-14 Группа B пишет контрольную веса ×2!)
        val state = LinkedHashMap<String, Pair<Int, Int>>()
        groupA.forEachIndexed { idx, id -> state[id] = (40 + idx) to 10 }
        groupB.forEachIndexed { idx, id -> state[id] = (41 + idx) to 10 }
        // Целевой ученик b5 в Группе B: к 10-13 имеет (40, 10) = 4.00, а на 10-14 получает +5(×2) -> 50/12 = 4.17!
        state["b5"] = 40 to 10

        fun buildSnap(dateIso: String): ClassmateRatingSnapshot {
            val entries = (groupA + groupB).mapIndexed { idx, id ->
                val (s, w) = state[id]!!
                entry(
                    personId = id,
                    avg = ClassmateRatingDeltaStore.round2(s.toDouble() / w.toDouble()),
                    rank = idx + 1,
                    name = "Ученик $id",
                    profileId = (idx + 1).toLong(),
                    isCurrentUser = (id == "a1")
                )
            }
            return snap(dateIso, RatingDeltaPeriod.YEAR, engKey, *entries.toTypedArray())
        }

        val snaps = mutableListOf<ClassmateRatingSnapshot>()
        snaps.add(buildSnap("2025-10-01"))

        // 10-02: прыгает только Группа A
        groupA.forEach { id -> val (s, w) = state[id]!!; state[id] = (s + 5) to (w + 1) }
        snaps.add(buildSnap("2025-10-02"))

        // 10-03: прыгает только Группа B (кроме b5, чтобы у b5 осталось 4.00 к концу, либо 5 потом 3)
        groupB.forEach { id ->
            val (s, w) = state[id]!!
            val m = if (id == "b5") 5 else 3
            state[id] = (s + m) to (w + 1)
        }
        snaps.add(buildSnap("2025-10-03"))

        // 10-06: прыгает только Группа A
        groupA.forEach { id -> val (s, w) = state[id]!!; state[id] = (s + 3) to (w + 1) }
        snaps.add(buildSnap("2025-10-06"))

        // 10-07: прыгает только Группа B
        groupB.forEach { id ->
            val (s, w) = state[id]!!
            val m = if (id == "b5") 3 else 5
            state[id] = (s + m) to (w + 1)
        }
        snaps.add(buildSnap("2025-10-07"))

        // 10-09: прыгает только Группа A
        groupA.forEach { id -> val (s, w) = state[id]!!; state[id] = (s + 5) to (w + 1) }
        snaps.add(buildSnap("2025-10-09"))

        // 10-10: прыгает только Группа B
        groupB.forEach { id -> val (s, w) = state[id]!!; state[id] = (s + 5) to (w + 1) }
        snaps.add(buildSnap("2025-10-10"))

        // 10-13: прыгает только Группа A (у пользователя a1 обычная оценка ×1!)
        groupA.forEach { id -> val (s, w) = state[id]!!; state[id] = (s + 3) to (w + 1) }
        snaps.add(buildSnap("2025-10-13"))

        // Зафиксируем перед 10-14 для b5 ровно (40, 10) -> 4.00? У b5 сейчас (40+5+3+5, 13) = (53, 13)=4.08.
        // На 10-14 Группа B пишет контрольную веса ×2!
        // b1: (41+3+5+5, 13) = (54,13)=4.15 + 5×2 -> 64/15=4.27
        // b2: (42+3+5+5, 13) = (55,13)=4.23 + 3×2 -> 61/15=4.07
        // b3: (43+3+5+5, 13) = (56,13)=4.31 + 5×2 -> 66/15=4.40
        // b4: (44+3+5+5, 13) = (57,13)=4.38 + 3×2 -> 63/15=4.20
        // b5: (53, 13)=4.08 + 5×2 -> 63/15=4.20 (одиночно также допускает +5×1 при N=7: 28/7 -> 33/8=4.13 нет, 29/7=4.14; или +5×1 при N=6: 25/6=4.17; 4.08->4.20 допускает 49/12+5×1=54/13=4.15; 29/7+5×1=34/8=4.25; 37/9=4.11; 53/13+5×2=63/15=4.20!)
        // Чтобы ещё ярче показать изоляцию календаря пользователя (a1), сделаем у пользователя a1 оценку ×1 на 2025-10-14 (т.е. в календаре пользователя на эту дату стоит вес ×1!).
        groupB.forEachIndexed { idx, id ->
            val (s, w) = state[id]!!
            val m = if (idx % 2 == 0) 5 else 3
            state[id] = (s + m * 2) to (w + 2)
        }
        snaps.add(buildSnap("2025-10-14"))

        // 1) Проверяем чистое разбиение discoverSubjectSubgroups
        val subgroups = ClassmateRatingDeltaStore.discoverSubjectSubgroups(snaps)
        val aGroups = groupA.map { subgroups[ClassmateRatingDeltaStore.studentKey(it, 0L, "")] }.toSet()
        val bGroups = groupB.map { subgroups[ClassmateRatingDeltaStore.studentKey(it, 0L, "")] }.toSet()
        assertEquals(1, aGroups.size)
        assertEquals(1, bGroups.size)
        assertTrue("Group A and Group B must receive distinct subgroup IDs", aGroups.first() != bGroups.first())

        // 2) Проверяем, что календарь пользователя a1 (вес ×1 на 2025-10-14) НЕ мешает ученику b5 из другой подгруппы,
        //    и подгрупповая когорта (w = 2) корректно определяет +5(×2) с тегом "Подгруппа"!
        val userSummaries = listOf(
            SubjectSummary(
                subject = "Английский язык",
                subjectId = 501L,
                marks = (1..13).map { i -> mark(501L, "Английский язык", 4, 1.0, "2025-09-${10 + i}") } +
                    mark(501L, "Английский язык", 5, 1.0, "2025-10-14")
            )
        )
        val deltas = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = snaps,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = engKey,
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(engKey to "Английский язык")
        )
        val b5Delta = deltas.firstOrNull { it.personId == "b5" }
        assertNotNull(b5Delta)
        assertTrue(b5Delta!!.subgroupMatched)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_SUBGROUP in b5Delta.evidenceTables)
        assertFalse(
            "User's work calendar from Group A must NOT be applied to Group B student",
            ClassmateRatingDeltaStore.EVIDENCE_USER_JOURNAL in b5Delta.evidenceTables
        )
        assertEquals(listOf(InferredMarkPart(5, 2)), b5Delta.inference.candidates.first().marks)

        // 3) Единый класс (все 10 учеников прыгают в одни и те же дни) -> все получают subgroupId = 0!
        val unifiedSnaps = listOf("2025-10-01", "2025-10-02", "2025-10-04", "2025-10-06", "2025-10-08").mapIndexed { dayIdx, d ->
            val entries = (groupA + groupB).mapIndexed { sIdx, id ->
                entry(id, 4.00 + dayIdx * 0.08 + (sIdx % 3) * 0.02, rank = sIdx + 1, name = "Ученик $id", profileId = (sIdx + 1).toLong())
            }
            snap(d, RatingDeltaPeriod.YEAR, ClassmateRatingDeltaStore.subjectKeyFor(502L), *entries.toTypedArray())
        }
        val unifiedSubgroups = ClassmateRatingDeltaStore.discoverSubjectSubgroups(unifiedSnaps)
        assertEquals(setOf(0), unifiedSubgroups.values.toSet())
    }

    // ==================== FEATURE 3: Pending Debt Matching (Досдачи контрольных) ====================

    @Test
    fun `detectPendingDebts tracks missed weight-2 test ignoring near-integer averages and boosts make-up jump`() {
        val bioKey = ClassmateRatingDeltaStore.subjectKeyFor(404L)

        // 8 учеников в классе:
        // - c1..c6 пишут контрольную веса ×2 2025-11-10 (6/8 = 75% >= 55%!)
        // - absent_mid (4.33, distToInt = 0.33 > 0.15) болеет -> Δ == 0 -> ОТКРЫТ ДОЛГ (w=2, missedDate=2025-11-10)!
        // - flat_near_int (4.05, distToInt = 0.05 <= 0.15) тоже Δ == 0 -> ДОЛГ НЕ ОТКРЫВАЕТСЯ (мог получить нейтральную «4»)!
        val day0 = snap(
            "2025-11-09", RatingDeltaPeriod.YEAR, bioKey,
            entry("c1", 4.50, 1, "Алексеев", 1L),
            entry("c2", 4.20, 2, "Борисов", 2L),
            entry("c3", 4.40, 3, "Васильев", 3L),
            entry("c4", 4.60, 4, "Григорьев", 4L),
            entry("c5", 4.30, 5, "Дмитриев", 5L),
            entry("c6", 4.10, 6, "Егоров", 6L),
            entry("absent_mid", 4.33, 7, "Болеющий", 7L),   // 26/6 = 4.33
            entry("flat_near_int", 4.05, 8, "ПочтиЧетыре", 8L)
        )
        val dayTest = snap(
            "2025-11-10", RatingDeltaPeriod.YEAR, bioKey,
            entry("c1", 4.58, 1, "Алексеев", 1L), // 45/10 + 5×2 = 55/12 = 4.58
            entry("c2", 4.33, 2, "Борисов", 2L),  // 42/10 + 5×2 = 52/12 = 4.33
            entry("c3", 4.17, 3, "Васильев", 3L), // 44/10 + 3×2 = 50/12 = 4.17
            entry("c4", 4.50, 4, "Григорьев", 4L),// 46/10 + 4×2 = 54/12 = 4.50
            entry("c5", 4.08, 5, "Дмитриев", 5L), // 43/10 + 3×2 = 49/12 = 4.08
            entry("c6", 4.25, 6, "Егоров", 6L),   // 41/10 + 5×2 = 51/12 = 4.25
            entry("absent_mid", 4.33, 7, "Болеющий", 7L),   // Пропустил КР!
            entry("flat_near_int", 4.05, 8, "ПочтиЧетыре", 8L) // Близко к целому 4.00 -> не создаём долг!
        )
        val dayFlat = snap(
            "2025-11-12", RatingDeltaPeriod.YEAR, bioKey,
            *dayTest.entries.toTypedArray()
        )
        // 2025-11-14 (через 4 дня, в окне 1..14 дн.): весь класс плоский, один absent_mid прыгает 4.33 -> 4.50!
        // Одиночно 4.33 -> 4.50 допускает +5(×1) (N=3->4), +5(×2) (N=6->8), +5(×3) (N=9->12).
        val dayMakeUp = snap(
            "2025-11-14", RatingDeltaPeriod.YEAR, bioKey,
            entry("c1", 4.58, 1, "Алексеев", 1L),
            entry("c2", 4.33, 2, "Борисов", 2L),
            entry("c3", 4.17, 3, "Васильев", 3L),
            entry("c4", 4.50, 4, "Григорьев", 4L),
            entry("c5", 4.08, 5, "Дмитриев", 5L),
            entry("c6", 4.25, 6, "Егоров", 6L),
            entry("absent_mid", 4.50, 7, "Болеющий", 7L),   // Досдача КР: 26/6 + 5×2 = 36/8 = 4.50!
            entry("flat_near_int", 4.05, 8, "ПочтиЧетыре", 8L)
        )

        val cohortSignals = mapOf(
            "2025-11-10" to CohortDaySignal(changedFraction = 0.75, dominantWeight = 2)
        )

        // 1) До досдачи: ровно 1 открытый долг для absent_mid и 0 для flat_near_int
        val openDebts = ClassmateRatingDeltaStore.detectPendingDebts(
            snapshots = listOf(day0, dayTest, dayFlat),
            subgroupByStudent = emptyMap(),
            cohortSignals = cohortSignals
        )
        val absentKey = ClassmateRatingDeltaStore.studentKey("absent_mid", 7L, "Болеющий")
        val nearIntKey = ClassmateRatingDeltaStore.studentKey("flat_near_int", 8L, "ПочтиЧетыре")
        assertEquals(1, openDebts.size)
        assertEquals(absentKey, openDebts.first().studentKey)
        assertEquals(2, openDebts.first().weight)
        assertEquals("2025-11-10", openDebts.first().missedDate)
        assertNull(openDebts.first().resolvedDate)
        assertTrue(openDebts.none { it.studentKey == nearIntKey })

        // 2) После одиночного скачка 2025-11-14: долг закрыт на дату досдачи!
        val allSnaps = listOf(day0, dayTest, dayFlat, dayMakeUp)
        val resolvedDebts = ClassmateRatingDeltaStore.detectPendingDebts(
            snapshots = allSnaps,
            subgroupByStudent = emptyMap(),
            cohortSignals = cohortSignals
        )
        assertEquals(1, resolvedDebts.size)
        assertEquals("2025-11-14", resolvedDebts.first().resolvedDate)

        // 3) End-to-end в computeMultiTableClassmateDeltasFromSnapshots: бустит +5(×2) и помечает "Досдача КР"!
        val userSummaries = listOf(
            SubjectSummary(
                subject = "Биология",
                subjectId = 404L,
                marks = (1..10).map { i -> mark(404L, "Биология", 4, 1.0, "2025-10-${10 + i}") }
            )
        )
        val deltas = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = allSnaps,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = bioKey,
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(bioKey to "Биология")
        )
        assertEquals(1, deltas.size)
        val makeUpDelta = deltas.first()
        assertEquals("absent_mid", makeUpDelta.personId)
        assertTrue(makeUpDelta.isDebtMakeUp)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_DEBT_MAKEUP in makeUpDelta.evidenceTables)
        assertEquals(listOf(InferredMarkPart(5, 2)), makeUpDelta.inference.candidates.first().marks)

        // 4) Проверка в deAnonymizeSubjectMultiTableFromSnapshots
        val deanon = ClassmateRatingDeltaStore.deAnonymizeSubjectMultiTableFromSnapshots(
            allSnapshots = allSnaps,
            subjectId = 404L,
            studentKey = absentKey,
            profileId = 7L,
            displayName = "Болеющий",
            period = RatingDeltaPeriod.YEAR,
            subjectSummaries = userSummaries,
            subjectNamesById = mapOf(bioKey to "Биология")
        )
        assertTrue(deanon.isValid)
        assertTrue(deanon.isDebtMakeUp)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_DEBT_MAKEUP in deanon.evidenceTables)
        assertEquals(8, deanon.estimatedWeightSum)
        assertEquals(36, deanon.estimatedWeightedSum)
    }

    // ==================== FEATURE 4: Ground-Truth Fingerprinting (Rounding & Overall Formula) ====================

    @Test
    fun `calibrateOverallFormula fingerprints HALF_UP vs HALF_EVEN and all 3 overall aggregation modes`() {
        // 1) Проверка HALF_UP vs HALF_EVEN на точной дроби 33 / 8 = 4.125:
        //    HALF_UP -> 4.13, HALF_EVEN (банковское округление к чётному) -> 4.12!
        assertEquals(4.13, ClassmateRatingDeltaStore.round2Fraction(33, 8, AverageRoundingMode.HALF_UP), 1e-9)
        assertEquals(4.12, ClassmateRatingDeltaStore.round2Fraction(33, 8, AverageRoundingMode.HALF_EVEN), 1e-9)

        val marks33of8 = listOf(
            mark(101L, "Алгебра", 5, 1.0, "2025-10-01"),
            mark(101L, "Алгебра", 4, 1.0, "2025-10-02"),
            mark(101L, "Алгебра", 4, 1.0, "2025-10-03"),
            mark(101L, "Алгебра", 4, 1.0, "2025-10-04"),
            mark(101L, "Алгебра", 4, 1.0, "2025-10-05"),
            mark(101L, "Алгебра", 4, 1.0, "2025-10-06"),
            mark(101L, "Алгебра", 4, 1.0, "2025-10-07"),
            mark(101L, "Алгебра", 4, 1.0, "2025-10-08")
        ) // sum = 33, weight = 8 -> 4.125
        val calHalfEven = ClassmateRatingDeltaStore.calibrateOverallFormula(
            subjectSummaries = listOf(SubjectSummary(subject = "Алгебра", subjectId = 101L, averageMark = 4.12, marks = marks33of8)),
            userOverallAvgByPeriod = mapOf(RatingDeltaPeriod.YEAR to 4.12),
            todayIso = "2025-11-12"
        )
        assertEquals(AverageRoundingMode.HALF_EVEN, calHalfEven.roundingMode)
        assertEquals(OverallAggregationFormula.WEIGHTED_ALL_MARKS, calHalfEven.formula)
        assertEquals(0.0, calHalfEven.residualError, 1e-6)

        val calHalfUp = ClassmateRatingDeltaStore.calibrateOverallFormula(
            subjectSummaries = listOf(SubjectSummary(subject = "Алгебра", subjectId = 101L, averageMark = 4.13, marks = marks33of8)),
            userOverallAvgByPeriod = mapOf(RatingDeltaPeriod.YEAR to 4.13),
            todayIso = "2025-11-12"
        )
        assertEquals(AverageRoundingMode.HALF_UP, calHalfUp.roundingMode)
        assertEquals(OverallAggregationFormula.WEIGHTED_ALL_MARKS, calHalfUp.formula)
        assertEquals(0.0, calHalfUp.residualError, 1e-6)

        // 2) Проверка всех 3 формул агрегации общего среднего балла:
        //    Предмет 1: 14/3 = 4.6667 (round 4.67)
        //    Предмет 2: 14/3 = 4.6667 (round 4.67)
        //    Предмет 3: 31/7 = 4.4286 (round 4.43)
        //    Предмет 4: 27/7 = 3.8571 (round 3.86)
        //    - WEIGHTED_ALL_MARKS: 86 / 20 = 4.30
        //    - AVG_OF_SUBJECT_AVGS: (4.6667+4.6667+4.4286+3.8571)/4 = 4.40476 -> 4.40
        //    - AVG_OF_ROUNDED_SUBJECT_AVGS: (4.67+4.67+4.43+3.86)/4 = 4.4075 -> 4.41
        fun makeSubj(id: Long, name: String, values: List<Int>): SubjectSummary =
            SubjectSummary(
                subject = name,
                subjectId = id,
                marks = values.mapIndexed { i, v -> mark(id, name, v, 1.0, "2025-10-${10 + i}") }
            )
        val fourSubjects = listOf(
            makeSubj(1L, "Предмет1", listOf(5, 5, 4)),             // 14/3
            makeSubj(2L, "Предмет2", listOf(5, 5, 4)),             // 14/3
            makeSubj(3L, "Предмет3", listOf(5, 5, 5, 4, 4, 4, 4)), // 31/7
            makeSubj(4L, "Предмет4", listOf(4, 4, 4, 4, 4, 4, 3))  // 27/7
        )

        val calW = ClassmateRatingDeltaStore.calibrateOverallFormula(fourSubjects, mapOf(RatingDeltaPeriod.YEAR to 4.30), "2025-11-12")
        assertEquals(OverallAggregationFormula.WEIGHTED_ALL_MARKS, calW.formula)
        assertEquals(0.0, calW.residualError, 1e-6)

        val calUnrounded = ClassmateRatingDeltaStore.calibrateOverallFormula(fourSubjects, mapOf(RatingDeltaPeriod.YEAR to 4.40), "2025-11-12")
        assertEquals(OverallAggregationFormula.AVG_OF_SUBJECT_AVGS, calUnrounded.formula)
        assertEquals(0.0, calUnrounded.residualError, 1e-6)

        val calRounded = ClassmateRatingDeltaStore.calibrateOverallFormula(fourSubjects, mapOf(RatingDeltaPeriod.YEAR to 4.41), "2025-11-12")
        assertEquals(OverallAggregationFormula.AVG_OF_ROUNDED_SUBJECT_AVGS, calRounded.formula)
        assertEquals(0.0, calRounded.residualError, 1e-6)

        // 3) Многотабличный солвер использует откалиброванный HALF_EVEN:
        //    (33, 8) -> 4.12 входит в решётку при HALF_EVEN, но не входит при HALF_UP!
        val latticeEven = ClassmateRatingDeltaStore.findRationalLatticePairs(4.12, 1..10, AverageRoundingMode.HALF_EVEN)
        val latticeUp = ClassmateRatingDeltaStore.findRationalLatticePairs(4.12, 1..10, AverageRoundingMode.HALF_UP)
        assertTrue((8 to 33) in latticeEven)
        assertFalse((8 to 33) in latticeUp)

        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(101L)
        val pid = "pid-half-even"
        val studentKey = ClassmateRatingDeltaStore.studentKey(pid, 99L, "Петров")
        val snapsEven = listOf(
            snap(
                "2025-11-11", RatingDeltaPeriod.YEAR, subjKey,
                entry("me", 4.12, 1, "Я", 1L, isCurrentUser = true),
                entry(pid, 4.12, 2, "Петров", 99L) // (33, 8) -> 4.125 -> 4.12 при HALF_EVEN!
            ),
            snap(
                "2025-11-12", RatingDeltaPeriod.YEAR, subjKey,
                entry("me", 4.12, 1, "Я", 1L, isCurrentUser = true),
                entry(pid, 4.22, 2, "Петров", 99L) // (33, 8) + 5(×1) = (38, 9) -> 4.2222 -> 4.22
            )
        )
        val deanonEven = ClassmateRatingDeltaStore.deAnonymizeSubjectMultiTableFromSnapshots(
            allSnapshots = snapsEven,
            subjectId = 101L,
            studentKey = studentKey,
            profileId = 99L,
            displayName = "Петров",
            period = RatingDeltaPeriod.YEAR,
            subjectSummaries = listOf(SubjectSummary(subject = "Алгебра", subjectId = 101L, averageMark = 4.12, marks = marks33of8))
        )
        assertTrue(deanonEven.isValid)
        assertEquals(9, deanonEven.estimatedWeightSum)
        assertEquals(38, deanonEven.estimatedWeightedSum)
    }

    // ==================== FEATURE 5: Manual Fact Anchor + Forward/Backward Cascade ====================

    @Test
    fun `manual fact anchor persists, hard-pins target day, and cascades (S, W) forward and backward`() {
        val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(202L)
        val pid = "pid-anchor"
        val studentKey = ClassmateRatingDeltaStore.studentKey(pid, 55L, "Сидоров")

        // 1) Проверка CRUD + фильтрации + JSON-сериализации ManualMarkAnchor
        val anchor = ManualMarkAnchor(
            studentKey = studentKey,
            subjectKey = subjKey,
            date = "2025-11-12",
            markValue = 5,
            weight = 2
        )
        ClassmateRatingDeltaStore.saveManualAnchor(null, anchor)
        assertEquals(listOf(anchor), ClassmateRatingDeltaStore.getManualAnchors(null))
        assertEquals(listOf(anchor), ClassmateRatingDeltaStore.getManualAnchors(null, studentKey = studentKey, subjectKey = subjKey))
        assertTrue(ClassmateRatingDeltaStore.getManualAnchors(null, studentKey = "other").isEmpty())

        val json = ClassmateRatingDeltaStore.serializeManualAnchors(listOf(anchor))
        assertEquals(listOf(anchor), ClassmateRatingDeltaStore.deserializeManualAnchors(json))

        // 2) Масштабно-неоднозначная 4-дневная траектория (одинаковые округлённые средние для масштабов ×1, ×2 и ×3!):
        //    - Масштаб ×1: (40,9)=4.44 -> +5×1 -> (45,10)=4.50 -> +5×1 -> (50,11)=4.55 -> +4×1 -> (54,12)=4.50
        //    - Масштаб ×2: (80,18)=4.44 -> +5×2 -> (90,20)=4.50 -> +5×2 -> (100,22)=4.55 -> +4×2 -> (108,24)=4.50
        //    - Масштаб ×3: (120,27)=4.44 -> +5×3 -> (135,30)=4.50 -> +5×3 -> (150,33)=4.55 -> +4×3 -> (162,36)=4.50
        //    Без якоря побеждает масштаб ×1 (+5×1 / +5×1 / +4×1, W=12).
        //    При закреплении ручного якоря на 2025-11-12 = 5(×2):
        //    - 2025-11-12 жёстко фиксируется на +5(×2) (hasManualAnchor == true);
        //    - Forward Cascade на 2025-11-13 фиксирует +4(×2) (отсекая +4×1 и +4×3);
        //    - Backward Cascade на 2025-11-11 фиксирует +5(×2) (отсекая +5×1 на W=9->10);
        //    - deAnonymizeSubjectMultiTable определяет точное (W=24, S=108)!
        val snaps = listOf(
            snap("2025-11-10", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.44, 2, "Сидоров", 55L)),
            snap("2025-11-11", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.50, 2, "Сидоров", 55L)),
            snap("2025-11-12", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.55, 1, "Сидоров", 55L)),
            snap("2025-11-13", RatingDeltaPeriod.YEAR, subjKey, entry(pid, 4.50, 2, "Сидоров", 55L))
        )

        // Сначала проверим БЕЗ якоря: выбирается масштаб ×1 (W=12)
        ClassmateRatingDeltaStore.removeManualAnchor(null, studentKey, subjKey, "2025-11-12")
        assertTrue(ClassmateRatingDeltaStore.getManualAnchors(null).isEmpty())

        val deanonNoAnchor = ClassmateRatingDeltaStore.deAnonymizeSubjectMultiTableFromSnapshots(
            allSnapshots = snaps,
            subjectId = 202L,
            studentKey = studentKey,
            profileId = 55L,
            displayName = "Сидоров",
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(deanonNoAnchor.isValid)
        assertFalse(deanonNoAnchor.hasManualAnchor)
        assertEquals(12, deanonNoAnchor.estimatedWeightSum)

        // Теперь сохраняем ручной якорь на 2025-11-12: 5 (×2)
        ClassmateRatingDeltaStore.saveManualAnchor(null, anchor)

        // А) deAnonymizeSubjectMultiTableFromSnapshots: отсекает W=12 и W=36, оставляет только {22, 24} с каскадом +5(×2) / +5(×2) / +4(×2)!
        val deanonAnchored = ClassmateRatingDeltaStore.deAnonymizeSubjectMultiTableFromSnapshots(
            allSnapshots = snaps,
            subjectId = 202L,
            studentKey = studentKey,
            profileId = 55L,
            displayName = "Сидоров",
            period = RatingDeltaPeriod.YEAR
        )
        assertTrue(deanonAnchored.isValid)
        assertTrue(deanonAnchored.hasManualAnchor)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_MANUAL_ANCHOR in deanonAnchored.evidenceTables)
        assertEquals(listOf(22, 24), deanonAnchored.allLatticeFeasibleN)
        assertEquals(22, deanonAnchored.estimatedWeightSum)
        assertEquals(99, deanonAnchored.estimatedWeightedSum)
        assertTrue(deanonAnchored.inferredTransitionSteps.any { it.contains("11.11") && it.contains("+5 (×2)") })
        assertTrue(deanonAnchored.inferredTransitionSteps.any { it.contains("12.11") && it.contains("+5 (×2)") })
        assertTrue(deanonAnchored.inferredTransitionSteps.any { it.contains("13.11") && it.contains("+4 (×2)") })

        // Б) extractMultiTableStudentHistoryTimeline: 12.11 закреплена якорем, 13.11 (forward) -> ~4 (×2), 11.11 (backward) -> ~5 (×2)!
        val timeline = ClassmateRatingDeltaStore.extractMultiTableStudentHistoryTimeline(
            allSnapshots = snaps,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            studentKey = studentKey,
            profileId = 55L,
            displayName = "Сидоров",
            subjectNamesById = mapOf(subjKey to "Физика")
        )
        assertEquals(3, timeline.size)
        val day13 = timeline.first { it.dateAfter == "2025-11-13" }
        val day12 = timeline.first { it.dateAfter == "2025-11-12" }
        val day11 = timeline.first { it.dateAfter == "2025-11-11" }

        assertTrue(day12.hasManualAnchor)
        assertEquals(anchor, day12.manualAnchor)
        assertEquals("~5 (×2)", day12.inferredMarksSummary)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_MANUAL_ANCHOR in day12.evidenceTables)

        assertFalse(day13.hasManualAnchor)
        assertTrue("Forward cascade must pin 13.11 to ~4 (×2)", day13.inferredMarksSummary.startsWith("~4 (×2)"))
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_MANUAL_ANCHOR in day13.evidenceTables)

        assertFalse(day11.hasManualAnchor)
        assertTrue("Backward cascade must pin 11.11 to ~5 (×2)", day11.inferredMarksSummary.startsWith("~5 (×2)"))
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_MANUAL_ANCHOR in day11.evidenceTables)

        // В) computeMultiTableClassmateDeltasFromSnapshots (последняя пара 12.11 -> 13.11):
        //    каскад от вчерашнего якоря на 12.11 фиксирует сегодняшнюю дельту на ~4 (×2)!
        val deltas = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = snaps,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = subjKey,
            subjectNamesById = mapOf(subjKey to "Физика")
        )
        assertEquals(1, deltas.size)
        assertEquals(listOf(InferredMarkPart(4, 2)), deltas.first().inference.candidates.first().marks)
        assertTrue(ClassmateRatingDeltaStore.EVIDENCE_MANUAL_ANCHOR in deltas.first().evidenceTables)

        // Г) Форматирование новых русских меток доказательств и отсутствие «Скрытая работа»
        val summary = ClassmateRatingDeltaStore.formatEvidenceTablesSummary(
            listOf(
                ClassmateRatingDeltaStore.EVIDENCE_SUBJECT,
                ClassmateRatingDeltaStore.EVIDENCE_RANK_ORDER,
                ClassmateRatingDeltaStore.EVIDENCE_SUBGROUP,
                ClassmateRatingDeltaStore.EVIDENCE_DEBT_MAKEUP,
                ClassmateRatingDeltaStore.EVIDENCE_MANUAL_ANCHOR
            )
        )
        assertEquals("Предмет + Порядок в рейтинге + Подгруппа + Досдача КР + Ручной якорь", summary)
        assertFalse(summary.contains("Скрытая", ignoreCase = true))
    }
}

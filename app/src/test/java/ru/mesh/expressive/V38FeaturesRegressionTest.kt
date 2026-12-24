package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.service.BgCdzResultEntry
import ru.mesh.expressive.service.CdzBackgroundSolveService
import ru.mesh.expressive.util.GradeGoalAndStreakHelper
import ru.mesh.expressive.util.TestWorkPredictor
import ru.mesh.expressive.util.TestWorkRiskLevel
import ru.mesh.expressive.util.ThemeShareCodec
import ru.mesh.expressive.util.ThemeShareConfig

class V38FeaturesRegressionTest {

    // -------------------------------------------------------------------------
    // 2. CdzBackgroundSolveService.formatBatchScoreSummary
    // -------------------------------------------------------------------------

    @Test
    fun cdzBackgroundSolveService_formatBatchScoreSummary_formatsAllStates() {
        assertEquals(
            "Нет обработанных тестов ЦДЗ.",
            CdzBackgroundSolveService.formatBatchScoreSummary(emptyList())
        )

        val summary = CdzBackgroundSolveService.formatBatchScoreSummary(
            listOf(
                BgCdzResultEntry(title = "Алгебра: Квадратные уравнения", gotScore = 9, maxScore = 10),
                BgCdzResultEntry(title = "  ", gotScore = null, maxScore = null),
                BgCdzResultEntry(title = "Физика: Оптика", gotScore = null, maxScore = null, error = "таймаут"),
                BgCdzResultEntry(title = "Квест: Бонус", gotScore = 12, maxScore = 10, isGiftQuest = true),
            )
        )
        val lines = summary.lines()
        assertEquals(4, lines.size)
        assertEquals("• Алгебра: Квадратные уравнения: 9 из 10 (90%)", lines[0])
        assertEquals("• ЦДЗ: сдано", lines[1])
        assertEquals("• Физика: Оптика: ошибка (таймаут)", lines[2])
        assertEquals("• Квест: Бонус: 12 из 10 (100%)", lines[3])
    }

    // -------------------------------------------------------------------------
    // 5. TestWorkPredictor.predictUpcomingWorks
    // -------------------------------------------------------------------------

    @Test
    fun testWorkPredictor_predictUpcomingWorks_ranksHighAndMediumRisks() {
        val today = "2026-04-10"
        val subjects = listOf(
            SubjectSummary(
                subject = "Алгебра",
                marks = listOf(
                    MarkItem(id = "m1", subject = "Алгебра", value = 5, rawValue = "5", weight = 2.0, date = "2026-03-10", controlFormName = "Контрольная работа"),
                    MarkItem(id = "m2", subject = "Алгебра", value = 4, rawValue = "4", weight = 2.0, date = "2026-03-24", controlFormName = "Контрольная работа"),
                    MarkItem(id = "m3", subject = "Алгебра", value = 5, rawValue = "5", weight = 1.0, date = "2026-03-28"),
                    MarkItem(id = "m4", subject = "Алгебра", value = 4, rawValue = "4", weight = 1.0, date = "2026-04-02"),
                    MarkItem(id = "m5", subject = "Алгебра", value = 5, rawValue = "5", weight = 1.0, date = "2026-04-06"),
                )
            ),
            SubjectSummary(
                subject = "История",
                marks = listOf(
                    MarkItem(id = "h1", subject = "История", value = 5, rawValue = "5", weight = 1.0, date = "2026-04-08"),
                )
            ),
        )
        val homeworks = listOf(
            HomeworkItem(
                id = "hw1",
                subject = "Алгебра",
                description = "Подготовиться к контрольной работе по §15",
                rawTargetDate = "2026-04-12",
                isDone = false,
            ),
            HomeworkItem(
                id = "hw2",
                subject = "Физика",
                description = "Повторить параграф 22, самостоятельная работа",
                rawTargetDate = "2026-04-14",
                isDone = false,
            ),
            // Already done homework should be ignored
            HomeworkItem(
                id = "hw3",
                subject = "История",
                description = "Контрольная работа по XX веку",
                rawTargetDate = "2026-04-11",
                isDone = true,
            ),
        )

        val predictions = TestWorkPredictor.predictUpcomingWorks(subjects, homeworks, today)
        assertEquals(2, predictions.size)

        val top = predictions[0]
        assertEquals("Алгебра", top.subjectName)
        assertEquals(TestWorkRiskLevel.HIGH, top.riskLevel)
        assertTrue("Expected >= 70% for Algebra, got ${top.probabilityPct}", top.probabilityPct >= 70)

        val second = predictions[1]
        assertEquals("Физика", second.subjectName)
        assertTrue(second.probabilityPct in 40..69)
        assertTrue(top.probabilityPct >= second.probabilityPct)
    }

    // -------------------------------------------------------------------------
    // 6. GradeGoalAndStreakHelper
    // -------------------------------------------------------------------------

    @Test
    fun gradeGoalAndStreakHelper_buildGradeGoalPlan_andComputeStudyStreak() {
        val todayDate = java.time.LocalDate.now()
        val today = todayDate.toString()
        val dMinus5 = todayDate.minusDays(5).toString()
        val dMinus21 = todayDate.minusDays(21).toString()
        val dMinus9 = todayDate.minusDays(9).toString()
        val dMinus8 = todayDate.minusDays(8).toString()
        val dMinus3 = todayDate.minusDays(3).toString()
        val dMinus2 = todayDate.minusDays(2).toString()
        val dPlus5 = todayDate.plusDays(5).toString()
        val subjects = listOf(
            // Average 4.0 (one 4, weight 1) -> needs 1 five to reach 4.5
            SubjectSummary(
                subject = "Физика",
                marks = listOf(
                    MarkItem(id = "p1", subject = "Физика", value = 4, rawValue = "4", weight = 1.0, date = dMinus5),
                )
            ),
            // Average 3.5 (3 and 4, weight 1 each) -> needs 4 fives to reach (3+4+20)/6 = 4.5
            SubjectSummary(
                subject = "Химия",
                marks = listOf(
                    MarkItem(id = "c1", subject = "Химия", value = 3, rawValue = "3", weight = 1.0, date = dMinus21),
                    MarkItem(id = "c2", subject = "Химия", value = 4, rawValue = "4", weight = 1.0, date = dMinus9),
                )
            ),
            // Already >= 4.5 -> omitted from plan
            SubjectSummary(
                subject = "Информатика",
                marks = listOf(
                    MarkItem(id = "i1", subject = "Информатика", value = 5, rawValue = "5", weight = 1.0, date = dMinus8),
                )
            ),
        )

        val plan = GradeGoalAndStreakHelper.buildGradeGoalPlan(
            subjects = subjects,
            targetGrade = 5,
            threshold = 4.5,
            showWeighted = true,
        )
        assertEquals(2, plan.size)
        // Easiest first
        assertEquals("Физика", plan[0].subject)
        assertEquals(1, plan[0].neededCount)
        assertTrue(plan[0].projectedAverage >= 4.5 - 1e-9)

        assertEquals("Химия", plan[1].subject)
        assertEquals(4, plan[1].neededCount)
        assertTrue(plan[1].projectedAverage >= 4.5 - 1e-9)

        // Invalid threshold >= targetGrade -> empty
        assertTrue(
            GradeGoalAndStreakHelper.buildGradeGoalPlan(subjects, targetGrade = 4, threshold = 4.5).isEmpty()
        )

        // Streak without any 2s: earliest mark is today-21, today is today -> 21 + 1 = 22 days
        val homeworksClean = listOf(
            HomeworkItem(id = "hw1", subject = "Физика", hasDigitalTest = true, isDone = true),
        )
        val cleanStreak = GradeGoalAndStreakHelper.computeStudyStreak(subjects, homeworksClean, today)
        assertEquals(22, cleanStreak.daysWithoutTwos)
        assertEquals(0, cleanStreak.pendingCdzDebtCount)
        assertEquals(0, cleanStreak.activePointsCount)
        assertEquals(1, cleanStreak.excellentSubjectsCount)
        assertEquals(3, cleanStreak.totalGradedSubjectsCount)
        assertTrue(cleanStreak.badges.first { it.id == "no_twos" }.unlocked)
        assertTrue(cleanStreak.badges.first { it.id == "clean_cdz" }.unlocked)
        assertFalse(cleanStreak.badges.first { it.id == "excellent" }.unlocked)
        assertTrue(cleanStreak.badges.first { it.id == "no_points" }.unlocked)

        // Streak with a recent "2" (3 days ago), pending CDZ, and active non-expired point
        val subjectsWithTwo = subjects + SubjectSummary(
            subject = "История",
            marks = listOf(
                MarkItem(id = "two1", subject = "История", value = 2, rawValue = "2", date = dMinus3),
                MarkItem(id = "pt1", subject = "История", value = 0, rawValue = ".", isPoint = true, pointDate = dPlus5, date = dMinus2),
            )
        )
        val homeworksDebt = listOf(
            HomeworkItem(id = "hw2", subject = "История", hasDigitalTest = true, isDone = false),
        )
        val debtStreak = GradeGoalAndStreakHelper.computeStudyStreak(subjectsWithTwo, homeworksDebt, today)
        assertEquals(3, debtStreak.daysWithoutTwos)
        assertEquals(1, debtStreak.pendingCdzDebtCount)
        assertEquals(1, debtStreak.activePointsCount)
        assertFalse(debtStreak.badges.first { it.id == "no_twos" }.unlocked)
        assertFalse(debtStreak.badges.first { it.id == "clean_cdz" }.unlocked)
        assertFalse(debtStreak.badges.first { it.id == "no_points" }.unlocked)
    }

    // -------------------------------------------------------------------------
    // 7. ThemeShareCodec
    // -------------------------------------------------------------------------

    @Test
    fun themeShareCodec_encodeAndDecode_roundtripAndValidation() {
        val original = ThemeShareConfig(
            darkMode = "DARK",
            accentId = "LAVENDER",
            customSeedArgb = 0xFF123456.toInt(),
            translucentCards = true,
            cardOpacity = 0.68f,
            dockOpacity = 0.92f,
        )
        val encoded = ThemeShareCodec.encode(original)
        assertTrue("Encoded string must start with prefix", encoded.startsWith(ThemeShareCodec.PREFIX))

        val decoded = ThemeShareCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(original.darkMode, decoded!!.darkMode)
        assertEquals(original.accentId, decoded.accentId)
        assertEquals(original.customSeedArgb, decoded.customSeedArgb)
        assertEquals(original.translucentCards, decoded.translucentCards)
        assertEquals(original.cardOpacity, decoded.cardOpacity, 0.01f)
        assertEquals(original.dockOpacity, decoded.dockOpacity, 0.01f)

        // Clamping & normalization
        val clamped = ThemeShareCodec.decode(
            ThemeShareCodec.encode(
                ThemeShareConfig(
                    darkMode = "invalid",
                    accentId = "  MINT|BAD  ",
                    cardOpacity = 0.1f,
                    dockOpacity = 1.5f,
                )
            )
        )
        assertNotNull(clamped)
        assertEquals("SYSTEM", clamped!!.darkMode)
        assertEquals("MINTBAD", clamped.accentId)
        assertEquals(0.35f, clamped.cardOpacity, 0.001f)
        assertEquals(1.0f, clamped.dockOpacity, 0.001f)

        // Invalid codes
        assertNull(ThemeShareCodec.decode(""))
        assertNull(ThemeShareCodec.decode("WRONG-PREFIX:abc"))
        assertNull(ThemeShareCodec.decode("${ThemeShareCodec.PREFIX}!!!not-base64!!!"))
    }
}

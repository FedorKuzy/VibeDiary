package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.analytics.ControlFormCategory
import ru.mesh.expressive.feature.analytics.MeshDataIntelligenceEngine
import ru.mesh.expressive.feature.analytics.MomentumDirection
import java.time.DayOfWeek

class MeshDataIntelligenceEngineTest {

    @Test
    fun `normalizeControlForm maps real MESH labels into normalized categories`() {
        assertEquals(
            ControlFormCategory.CONTROL_WORK,
            MeshDataIntelligenceEngine.normalizeControlForm("Контрольная работа")
        )
        assertEquals(
            ControlFormCategory.CONTROL_WORK,
            MeshDataIntelligenceEngine.normalizeControlForm("Диагностическая работа МЦКО")
        )
        assertEquals(
            ControlFormCategory.CONTROL_WORK,
            MeshDataIntelligenceEngine.normalizeControlForm(null, isExam = true)
        )
        assertEquals(
            ControlFormCategory.INDEPENDENT_WORK,
            MeshDataIntelligenceEngine.normalizeControlForm("Самостоятельная работа")
        )
        assertEquals(
            ControlFormCategory.TEST_CDZ,
            MeshDataIntelligenceEngine.normalizeControlForm("Цифровое домашнее задание (ЦДЗ)")
        )
        assertEquals(
            ControlFormCategory.TEST_CDZ,
            MeshDataIntelligenceEngine.normalizeControlForm("Тестирование")
        )
        assertEquals(
            ControlFormCategory.ORAL_ANSWER,
            MeshDataIntelligenceEngine.normalizeControlForm("Устный ответ на уроке")
        )
        assertEquals(
            ControlFormCategory.HOMEWORK,
            MeshDataIntelligenceEngine.normalizeControlForm("Домашнее задание")
        )
        assertEquals(
            ControlFormCategory.PRACTICAL_LAB,
            MeshDataIntelligenceEngine.normalizeControlForm("Лабораторная работа")
        )
        assertEquals(
            ControlFormCategory.PRACTICAL_LAB,
            MeshDataIntelligenceEngine.normalizeControlForm("Практическая работа")
        )
        assertEquals(
            ControlFormCategory.OTHER,
            MeshDataIntelligenceEngine.normalizeControlForm("")
        )
    }

    @Test
    fun `analyzeControlForms computes weighted averages strongest form and growth opportunity`() {
        val subjects = listOf(
            SubjectSummary(
                subject = "Алгебра",
                subjectId = 1L,
                marks = listOf(
                    MarkItem(id = "1", value = 3, rawValue = "3", weight = 2.0, controlFormName = "Контрольная работа"),
                    MarkItem(id = "2", value = 4, rawValue = "4", weight = 2.0, controlFormName = "Проверочная работа"),
                    // Активная точка в будущем — не должна учитываться
                    MarkItem(
                        id = "3",
                        value = 2,
                        rawValue = "2.",
                        isPoint = true,
                        pointDate = "2099-01-01",
                        weight = 2.0,
                        controlFormName = "Контрольная работа"
                    )
                )
            ),
            SubjectSummary(
                subject = "История",
                subjectId = 2L,
                marks = listOf(
                    MarkItem(id = "4", value = 5, rawValue = "5", weight = 1.0, controlFormName = "Устный ответ"),
                    MarkItem(id = "5", value = 5, rawValue = "5", weight = 1.0, controlFormName = "Работа на уроке"),
                    MarkItem(id = "6", value = 4, rawValue = "4", weight = 1.0, controlFormName = "Ответ на уроке"),
                    MarkItem(id = "7", value = 5, rawValue = "5", weight = 1.0, controlFormName = "ЦДЗ"),
                    MarkItem(id = "8", value = 4, rawValue = "4", weight = 1.0, controlFormName = "Тест")
                )
            )
        )

        val report = MeshDataIntelligenceEngine.analyzeControlForms(subjects, showWeighted = true)

        assertEquals(7, report.totalAnalyzedMarks)
        assertEquals(37.0 / 9.0, report.overallWeightedAverage, 0.001)
        assertEquals(3, report.stats.size)

        assertNotNull(report.strongestForm)
        assertEquals(ControlFormCategory.ORAL_ANSWER, report.strongestForm!!.category)
        assertEquals(14.0 / 3.0, report.strongestForm!!.weightedAverage, 0.001)
        assertEquals(3, report.strongestForm!!.count)

        assertNotNull(report.growthOpportunity)
        assertEquals(ControlFormCategory.CONTROL_WORK, report.growthOpportunity!!.category)
        assertEquals(3.50, report.growthOpportunity!!.weightedAverage, 0.001)
        assertEquals(2, report.growthOpportunity!!.count)
        assertEquals(2.0, report.growthOpportunity!!.avgWeight, 0.001)

        assertEquals((14.0 / 3.0) - 3.50, report.gapBetweenStrongestAndWeakest, 0.001)
        assertTrue(report.insightText.contains("Устные"))
        assertTrue(report.insightText.contains("Контрольные"))
    }

    @Test
    fun `analyzeControlForms includes expired point marks and handles empty or single category`() {
        val emptyReport = MeshDataIntelligenceEngine.analyzeControlForms(emptyList())
        assertEquals(0, emptyReport.totalAnalyzedMarks)
        assertNull(emptyReport.strongestForm)
        assertNull(emptyReport.growthOpportunity)

        val singleCat = listOf(
            SubjectSummary(
                subject = "Физика",
                marks = listOf(
                    MarkItem(
                        id = "exp",
                        value = 2,
                        rawValue = "2.",
                        isPoint = true,
                        pointDate = "2020-01-10",
                        weight = 1.0,
                        controlFormName = "Самостоятельная работа"
                    ),
                    MarkItem(
                        id = "ok",
                        value = 4,
                        rawValue = "4",
                        weight = 1.0,
                        controlFormName = "Самостоятельная работа"
                    )
                )
            )
        )
        val report = MeshDataIntelligenceEngine.analyzeControlForms(singleCat)
        assertEquals(2, report.totalAnalyzedMarks)
        assertNotNull(report.strongestForm)
        assertEquals(ControlFormCategory.INDEPENDENT_WORK, report.strongestForm!!.category)
        assertEquals(3.0, report.strongestForm!!.weightedAverage, 0.001)
        assertNull(report.growthOpportunity)
    }

    @Test
    fun `analyzeMomentum detects rising stars falling alerts and stable subjects in chronological order`() {
        val subjects = listOf(
            // Перемешанные даты: ранние (3, 4 -> 3.50), последние 3 (5, 5, 4 -> 4.67) => delta +1.17 -> RISING
            SubjectSummary(
                subject = "Физика",
                subjectId = 10L,
                marks = listOf(
                    MarkItem(value = 5, rawValue = "5", date = "2026-02-18"),
                    MarkItem(value = 3, rawValue = "3", date = "2026-02-01"),
                    MarkItem(value = 4, rawValue = "4", date = "2026-02-25"),
                    MarkItem(value = 5, rawValue = "5", date = "2026-02-12"),
                    MarkItem(value = 4, rawValue = "4", date = "2026-02-05")
                )
            ),
            // Ранние (5, 5 -> 5.00), последние 3 (4, 3, 4 -> 3.67) => delta -1.33 -> FALLING
            SubjectSummary(
                subject = "Химия",
                subjectId = 11L,
                marks = listOf(
                    MarkItem(value = 5, rawValue = "5", date = "2026-02-01"),
                    MarkItem(value = 5, rawValue = "5", date = "2026-02-04"),
                    MarkItem(value = 4, rawValue = "4", date = "2026-02-10"),
                    MarkItem(value = 3, rawValue = "3", date = "2026-02-15"),
                    MarkItem(value = 4, rawValue = "4", date = "2026-02-20")
                )
            ),
            // Стабильный: 4 -> (4, 4, 4) => delta 0.0 -> STABLE
            SubjectSummary(
                subject = "История",
                subjectId = 12L,
                marks = listOf(
                    MarkItem(value = 4, rawValue = "4", date = "2026-02-02"),
                    MarkItem(value = 4, rawValue = "4", date = "2026-02-09"),
                    MarkItem(value = 4, rawValue = "4", date = "2026-02-16"),
                    MarkItem(value = 4, rawValue = "4", date = "2026-02-23")
                )
            ),
            // Меньше 4 валидных оценок (4-я — активная точка) — должен быть исключён
            SubjectSummary(
                subject = "Биология",
                subjectId = 13L,
                marks = listOf(
                    MarkItem(value = 5, rawValue = "5", date = "2026-02-01"),
                    MarkItem(value = 5, rawValue = "5", date = "2026-02-05"),
                    MarkItem(value = 4, rawValue = "4", date = "2026-02-10"),
                    MarkItem(value = 2, rawValue = "2.", isPoint = true, pointDate = "2099-03-01", date = "2026-02-15")
                )
            )
        )

        val report = MeshDataIntelligenceEngine.analyzeMomentum(subjects)

        assertEquals(3, report.allSubjects.size)
        assertEquals(1, report.risingStars.size)
        assertEquals(1, report.fallingAlerts.size)
        assertEquals(1, report.stableSubjects.size)

        val physics = report.risingStars.first()
        assertEquals("Физика", physics.subject)
        assertEquals(MomentumDirection.RISING, physics.direction)
        assertEquals(3.50, physics.earlierAverage, 0.001)
        assertEquals(14.0 / 3.0, physics.recentAverage, 0.001)
        assertEquals((14.0 / 3.0) - 3.50, physics.delta, 0.001)
        assertEquals(listOf(5, 5, 4), physics.recentValues)

        val chemistry = report.fallingAlerts.first()
        assertEquals("Химия", chemistry.subject)
        assertEquals(MomentumDirection.FALLING, chemistry.direction)
        assertEquals(5.00, chemistry.earlierAverage, 0.001)
        assertEquals(11.0 / 3.0, chemistry.recentAverage, 0.001)
        assertEquals((11.0 / 3.0) - 5.00, chemistry.delta, 0.001)

        val history = report.stableSubjects.first()
        assertEquals("История", history.subject)
        assertEquals(0.0, history.delta, 0.001)
    }

    @Test
    fun `analyzeMomentum respects weighted vs unweighted averages`() {
        val subject = SubjectSummary(
            subject = "Геометрия",
            marks = listOf(
                MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-02-01"),
                MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-02-03"),
                MarkItem(value = 5, rawValue = "5", weight = 3.0, date = "2026-02-10"),
                MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-02-12"),
                MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-02-15")
            )
        )

        // Weighted recent: (15 + 4 + 4) / 5 = 4.60, earlier = 4.00 => delta = +0.60
        val weighted = MeshDataIntelligenceEngine.analyzeMomentum(listOf(subject), showWeighted = true)
        assertEquals(0.60, weighted.allSubjects.first().delta, 0.001)

        // Unweighted recent: (5 + 4 + 4) / 3 = 4.333, earlier = 4.00 => delta = +0.333
        val unweighted = MeshDataIntelligenceEngine.analyzeMomentum(listOf(subject), showWeighted = false)
        assertEquals(1.0 / 3.0, unweighted.allSubjects.first().delta, 0.001)
    }

    @Test
    fun `comparePeriodsAndForecastYear computes period deltas next period requirements and certificate forecast`() {
        val subjects = listOf(
            SubjectSummary(
                subject = "Алгебра",
                subjectId = 1L,
                periods = listOf(
                    SubjectPeriodInfo(title = "1 четверть", average = 4.20, fixedValue = "4", count = 8),
                    SubjectPeriodInfo(title = "2 четверть", average = 4.54, fixedValue = "5", count = 9),
                    SubjectPeriodInfo(title = "Годовая", average = 4.50, fixedValue = "5", count = 17)
                )
            ),
            SubjectSummary(
                subject = "Физика",
                subjectId = 2L,
                periods = listOf(
                    SubjectPeriodInfo(title = "1 триместр", average = 4.68, fixedValue = "5", count = 7),
                    SubjectPeriodInfo(title = "2 триместр", average = 4.50, fixedValue = "4", count = 6)
                )
            ),
            SubjectSummary(
                subject = "Литература",
                subjectId = 3L,
                periods = listOf(
                    SubjectPeriodInfo(title = "1 полугодие", average = 3.20, fixedValue = "3", count = 5),
                    SubjectPeriodInfo(title = "2 полугодие", average = 3.40, fixedValue = null, count = 4)
                )
            )
        )

        val report = MeshDataIntelligenceEngine.comparePeriodsAndForecastYear(
            subjects = subjects,
            roundingLimits = RoundingLimits(three = 2.60, four = 3.60, five = 4.60),
            showWeighted = true
        )

        assertEquals(3, report.subjectComparisons.size)
        assertEquals(2, report.improvedCount)
        assertEquals(1, report.declinedCount)

        val algebra = report.subjectComparisons.first { it.subject == "Алгебра" }
        assertEquals(2, algebra.periods.size) // "Годовая" исключена из сравнения периодов
        assertEquals(0.34, algebra.periodDelta, 0.001)
        assertEquals(4, algebra.expectedTotalPeriods)
        assertEquals(2, algebra.remainingPeriods)
        assertFalse(algebra.isYearCompleted)
        assertEquals(5, algebra.requiredNextPeriodGradeFor5)
        assertEquals(3, algebra.requiredNextPeriodGradeFor4)
        assertEquals(5, algebra.projectedYearlyGrade)

        val physics = report.subjectComparisons.first { it.subject == "Физика" }
        assertEquals(-0.18, physics.periodDelta, 0.001)
        assertEquals(3, physics.expectedTotalPeriods)
        assertEquals(1, physics.remainingPeriods)
        assertEquals(5, physics.requiredNextPeriodGradeFor5)
        assertEquals(2, physics.requiredNextPeriodGradeFor4)

        val lit = report.subjectComparisons.first { it.subject == "Литература" }
        assertEquals(0.20, lit.periodDelta, 0.001)
        assertEquals(2, lit.expectedTotalPeriods)
        assertEquals(1, lit.remainingPeriods)
        assertNull(lit.requiredNextPeriodGradeFor5) // (3 + 5)/2 = 4.0 < 4.5
        assertEquals(4, lit.requiredNextPeriodGradeFor4) // (3 + 4)/2 = 3.5 >= 3.5
        assertEquals(3, lit.projectedYearlyGrade)

        assertNotNull(report.biggestGain)
        assertEquals("Алгебра", report.biggestGain!!.subject)
        assertNotNull(report.biggestDrop)
        assertEquals("Физика", report.biggestDrop!!.subject)

        val cert = report.certificateForecast
        assertNotNull(cert)
        assertEquals(2, cert!!.count5)
        assertEquals(0, cert.count4)
        assertEquals(1, cert.count3)
        assertEquals(0, cert.count2)
        assertEquals(13.0 / 3.0, cert.averageGrade, 0.001)
    }

    @Test
    fun `computeRequiredGradeForYearlyTarget covers boundary rounding and completed year`() {
        assertEquals(5, MeshDataIntelligenceEngine.computeRequiredGradeForYearlyTarget(listOf(5, 4), 1, 5))
        assertEquals(4, MeshDataIntelligenceEngine.computeRequiredGradeForYearlyTarget(listOf(5, 5), 1, 5))
        assertEquals(2, MeshDataIntelligenceEngine.computeRequiredGradeForYearlyTarget(listOf(5, 5), 1, 4))
        assertEquals(5, MeshDataIntelligenceEngine.computeRequiredGradeForYearlyTarget(listOf(4, 4), 2, 5))
        assertNull(MeshDataIntelligenceEngine.computeRequiredGradeForYearlyTarget(listOf(3, 4), 2, 5))
        assertEquals(4, MeshDataIntelligenceEngine.computeRequiredGradeForYearlyTarget(listOf(3, 4), 2, 4))
        assertNull(MeshDataIntelligenceEngine.computeRequiredGradeForYearlyTarget(listOf(2, 2), 1, 4))

        val completedSubject = SubjectSummary(
            subject = "География",
            periods = listOf(
                SubjectPeriodInfo(title = "1 полугодие", average = 4.80, fixedValue = "5"),
                SubjectPeriodInfo(title = "2 полугодие", average = 4.90, fixedValue = "5")
            )
        )
        val report = MeshDataIntelligenceEngine.comparePeriodsAndForecastYear(listOf(completedSubject))
        val geo = report.subjectComparisons.first()
        assertTrue(geo.isYearCompleted)
        assertNull(geo.requiredNextPeriodGradeFor5)
        assertNull(geo.requiredNextPeriodGradeFor4)
        assertEquals("Красный аттестат • Золотая медаль", report.certificateForecast!!.medalLabel)
    }

    @Test
    fun `analyzeWeekdayRisk parses ISO dates into Mon-Sat and flags toughest and luckiest days`() {
        // 2026-03-01 = Вс, 2026-03-02 = Пн, 2026-03-04 = Ср, 2026-03-06 = Пт, 2026-03-07 = Сб
        val subjects = listOf(
            SubjectSummary(
                subject = "Математика",
                marks = listOf(
                    MarkItem(value = 3, rawValue = "3", weight = 2.0, date = "2026-03-02"), // ПН
                    MarkItem(value = 3, rawValue = "3", weight = 1.0, date = "2026-03-02T10:15:00"), // ПН -> 3.00
                    MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-03-04"), // СР
                    MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-03-04"), // СР -> 4.00
                    MarkItem(value = 5, rawValue = "5", weight = 1.0, date = "2026-03-06"), // ПТ
                    MarkItem(value = 5, rawValue = "5", weight = 2.0, date = "2026-03-06"), // ПТ -> 5.00
                    MarkItem(value = 2, rawValue = "2", weight = 1.0, date = "2026-03-01"), // ВС — игнорируется
                    MarkItem(value = 5, rawValue = "5", weight = 1.0, date = "invalid-date") // Некорректная дата — игнорируется
                )
            )
        )

        val report = MeshDataIntelligenceEngine.analyzeWeekdayRisk(subjects)

        assertEquals(6, report.days.size)
        assertEquals(listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ", "СБ"), report.days.map { it.shortNameRu })
        assertEquals(3, report.activeDaysCount)
        assertEquals(6, report.totalDatedMarks)

        assertNotNull(report.luckiestDay)
        assertEquals(DayOfWeek.FRIDAY, report.luckiestDay!!.dayOfWeek)
        assertEquals(5.00, report.luckiestDay!!.weightedAverage, 0.001)
        assertTrue(report.luckiestDay!!.isLuckiestDay)

        assertNotNull(report.toughestDay)
        assertEquals(DayOfWeek.MONDAY, report.toughestDay!!.dayOfWeek)
        assertEquals(3.00, report.toughestDay!!.weightedAverage, 0.001)
        assertEquals(1, report.toughestDay!!.highWeightMarksCount)
        assertTrue(report.toughestDay!!.isToughestDay)

        assertEquals(2.00, report.spread, 0.001)
    }

    @Test
    fun `analyzeWeekdayRisk avoids flagging same day as both luckiest and toughest when only one day has data`() {
        val subjects = listOf(
            SubjectSummary(
                subject = "Информатика",
                marks = listOf(
                    MarkItem(value = 5, rawValue = "5", date = "2026-03-05"),
                    MarkItem(value = 4, rawValue = "4", date = "2026-03-05")
                )
            )
        )

        val report = MeshDataIntelligenceEngine.analyzeWeekdayRisk(subjects)
        assertEquals(1, report.activeDaysCount)
        assertNotNull(report.luckiestDay)
        assertEquals(DayOfWeek.THURSDAY, report.luckiestDay!!.dayOfWeek)
        assertNull(report.toughestDay)
        assertEquals(0.0, report.spread, 0.001)
    }

    @Test
    fun `analyzeClassRivals finds exact rival above overtake gap and rival below safety cushion`() {
        val ranks = listOf(
            AcademicClassRankItem(rankPlace = 4, averageMark = 4.45, displayName = "Ученик В", rankStatus = "down"),
            AcademicClassRankItem(rankPlace = 1, averageMark = 4.92, displayName = "Ученик А", rankStatus = "stable"),
            AcademicClassRankItem(
                rankPlace = 3,
                averageMark = 4.62,
                displayName = "Вы",
                rankStatus = "up",
                isCurrentUser = true
            ),
            AcademicClassRankItem(rankPlace = 2, averageMark = 4.70, displayName = "Ученик Б", rankStatus = "stable")
        )

        val report = MeshDataIntelligenceEngine.analyzeClassRivals(ranks)

        assertTrue(report.hasUser)
        assertFalse(report.isLeader)
        assertEquals(4, report.totalStudents)
        assertEquals(3, report.userRankPlace)
        assertEquals(4.62, report.userAverageMark, 0.001)

        assertNotNull(report.rivalAbove)
        assertEquals(2, report.rivalAbove!!.rankPlace)
        assertEquals("Ученик Б", report.rivalAbove!!.displayName)
        assertEquals(0.08, report.gapToOvertake!!, 0.001)
        assertEquals(0.09, report.strictOvertakeDelta!!, 0.001)

        assertNotNull(report.rivalBelow)
        assertEquals(4, report.rivalBelow!!.rankPlace)
        assertEquals("Ученик В", report.rivalBelow!!.displayName)
        assertEquals(0.17, report.safetyCushion!!, 0.001)

        assertEquals(4.6725, report.classAverage, 0.0001)
        assertEquals(0.30, report.gapToLeader, 0.001)
        assertEquals(33.333, report.percentileBetterThan, 0.01)
        assertEquals(4, report.nearbyWindow.size)
    }

    @Test
    fun `analyzeClassRivals handles leader last place 30 day mode and missing user`() {
        val leaderRanks = listOf(
            AcademicClassRankItem(
                rankPlace = 1,
                averageMark = 4.95,
                rankPlace30 = 2,
                averageMark30 = 4.60,
                displayName = "Вы",
                isCurrentUser = true
            ),
            AcademicClassRankItem(
                rankPlace = 2,
                averageMark = 4.80,
                rankPlace30 = 1,
                averageMark30 = 4.85,
                displayName = "Ученик Д"
            )
        )

        val overall = MeshDataIntelligenceEngine.analyzeClassRivals(leaderRanks, useLast30Days = false)
        assertTrue(overall.hasUser)
        assertTrue(overall.isLeader)
        assertTrue(overall.has30DayData)
        assertNull(overall.rivalAbove)
        assertNull(overall.gapToOvertake)
        assertNotNull(overall.rivalBelow)
        assertEquals(0.15, overall.safetyCushion!!, 0.001)
        assertEquals(100.0, overall.percentileBetterThan, 0.001)

        val last30 = MeshDataIntelligenceEngine.analyzeClassRivals(leaderRanks, useLast30Days = true)
        assertFalse(last30.isLeader)
        assertEquals(2, last30.userRankPlace)
        assertNotNull(last30.rivalAbove)
        assertEquals("Ученик Д", last30.rivalAbove!!.displayName)
        assertEquals(0.25, last30.gapToOvertake!!, 0.001)
        assertNull(last30.rivalBelow)

        val noUser = MeshDataIntelligenceEngine.analyzeClassRivals(
            listOf(AcademicClassRankItem(rankPlace = 1, averageMark = 4.80, displayName = "Ученик X"))
        )
        assertFalse(noUser.hasUser)
        assertEquals(0, noUser.totalStudents)
    }

    @Test
    fun `buildFullReport combines all five analytics engines coherently`() {
        val subjects = listOf(
            SubjectSummary(
                subject = "Информатика",
                subjectId = 100L,
                marks = listOf(
                    MarkItem(value = 3, rawValue = "3", weight = 2.0, date = "2026-03-02", controlFormName = "Контрольная работа"),
                    MarkItem(value = 5, rawValue = "5", weight = 1.0, date = "2026-03-04", controlFormName = "Практическая работа"),
                    MarkItem(value = 5, rawValue = "5", weight = 1.0, date = "2026-03-05", controlFormName = "Тест"),
                    MarkItem(value = 5, rawValue = "5", weight = 1.0, date = "2026-03-06", controlFormName = "Практическая работа")
                ),
                periods = listOf(
                    SubjectPeriodInfo(title = "1 четверть", average = 4.10, fixedValue = "4"),
                    SubjectPeriodInfo(title = "2 четверть", average = 4.65, fixedValue = "5")
                )
            )
        )
        val ranks = listOf(
            AcademicClassRankItem(rankPlace = 1, averageMark = 4.80, displayName = "Ученик 1"),
            AcademicClassRankItem(rankPlace = 2, averageMark = 4.65, displayName = "Вы", isCurrentUser = true),
            AcademicClassRankItem(rankPlace = 3, averageMark = 4.40, displayName = "Ученик 2")
        )

        val full = MeshDataIntelligenceEngine.buildFullReport(
            subjects = subjects,
            academicClassRanks = ranks
        )

        assertEquals(4, full.controlForms.totalAnalyzedMarks)
        assertEquals(1, full.momentum.risingStars.size)
        assertEquals(1, full.periodComparison.subjectComparisons.size)
        assertEquals(0.55, full.periodComparison.subjectComparisons.first().periodDelta, 0.001)
        assertEquals(4, full.weekdayRisk.totalDatedMarks)
        assertTrue(full.classRivals.hasUser)
        assertEquals(0.15, full.classRivals.gapToOvertake!!, 0.001)
        assertEquals(0.25, full.classRivals.safetyCushion!!, 0.001)
    }
}

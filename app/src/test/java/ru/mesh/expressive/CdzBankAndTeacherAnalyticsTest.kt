package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.mesh.expressive.data.local.CdzAnswersBankStore
import ru.mesh.expressive.data.local.CdzBankEntry
import ru.mesh.expressive.data.local.CdzBankQaInput
import ru.mesh.expressive.data.model.AttendanceDayRecord
import ru.mesh.expressive.data.model.AttendanceSummary
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.MissedLessonItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshot
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshotEntry
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import ru.mesh.expressive.ui.components.ClosureStatus
import ru.mesh.expressive.ui.components.TeacherAndSkipAnalyticsEngine
import ru.mesh.expressive.ui.components.TeacherStrictness
import java.time.DayOfWeek

class CdzBankAndTeacherAnalyticsTest {

    @Before
    fun setUp() {
        CdzAnswersBankStore.resetForTests()
    }

    // ==================== 1. CdzAnswersBankStore ====================

    @Test
    fun `recordSolvedTest deduplicates by normalized subject and question and respects max cap`() {
        val added1 = CdzAnswersBankStore.recordSolvedTest(
            context = null,
            testTitle = "Физика — Кинематика",
            items = listOf(
                CdzBankQaInput("  Чему равно   ускорение свободного падения? ", "9.8 м/с²"),
                CdzBankQaInput("Единица измерения силы", "Ньютон"),
                CdzBankQaInput("   ", "пустой вопрос"),
            ),
            scorePercent = 80,
            savedAtMs = 1_000L,
        )
        assertEquals(2, added1)
        assertEquals(2, CdzAnswersBankStore.entries.value.size)

        // Дубликат с другим регистром, пробелами и буквой «ё» должен обновить существующую запись
        val added2 = CdzAnswersBankStore.recordSolvedTest(
            context = null,
            testTitle = "Физика — Кинематика (повтор)",
            subject = "физика",
            items = listOf(
                CdzBankQaInput("чему равно ускорение свободного падения?", "9.81 м/с²"),
            ),
            scorePercent = 100,
            savedAtMs = 2_000L,
        )
        assertEquals(1, added2)
        val entries = CdzAnswersBankStore.entries.value
        assertEquals(2, entries.size)
        val updated = entries.first { it.questionText.contains("ускорение", ignoreCase = true) }
        assertEquals("9.81 м/с²", updated.answerText)
        assertEquals(100, updated.scorePercent)

        // Проверка ограничения maxEntries в mergeAndDeduplicate
        val many = (1..15).map { i ->
            CdzBankEntry(
                id = "id_$i",
                testTitle = "Тест $i",
                subject = "Алгебра",
                questionText = "Вопрос $i",
                answerText = "Ответ $i",
                savedAtMs = i.toLong() * 100L,
            )
        }
        val capped = CdzAnswersBankStore.mergeAndDeduplicate(emptyList(), many, maxEntries = 5)
        assertEquals(5, capped.size)
        assertEquals("Вопрос 15", capped.first().questionText)
    }

    @Test
    fun `search filters by multi-token query and subject and JSON round-trip preserves entries`() {
        val sample = listOf(
            CdzBankEntry(
                id = "e1",
                testTitle = "Физика — Законы Ньютона",
                subject = "Физика",
                questionText = "Формула второго закона Ньютона",
                answerText = "F = m * a",
                scorePercent = 95,
                savedAtMs = 5_000L,
            ),
            CdzBankEntry(
                id = "e2",
                testTitle = "История — XIX век",
                subject = "История",
                questionText = "Год отмены крепостного права",
                answerText = "1861",
                scorePercent = 100,
                savedAtMs = 4_000L,
            ),
        )

        val byQuery = CdzAnswersBankStore.search(sample, "ньютона m")
        assertEquals(1, byQuery.size)
        assertEquals("e1", byQuery.first().id)

        val bySubject = CdzAnswersBankStore.search(sample, "", subjectFilter = "История")
        assertEquals(1, bySubject.size)
        assertEquals("e2", bySubject.first().id)

        val byBothEmpty = CdzAnswersBankStore.search(sample, "1861", subjectFilter = "Физика")
        assertTrue(byBothEmpty.isEmpty())

        // JSON round-trip
        val json = CdzAnswersBankStore.serialize(sample)
        val restored = CdzAnswersBankStore.deserialize(json)
        assertEquals(2, restored.size)
        assertEquals("e1", restored[0].id)
        assertEquals("F = m * a", restored[0].answerText)
        assertEquals(95, restored[0].scorePercent)
        assertEquals("1861", restored[1].answerText)
    }

    // ==================== 2. TeacherProfileStats ====================

    @Test
    fun `computeTeacherProfiles calculates grading lag, weight distribution, high-weight weekday, and strictness`() {
        // 2025-12-04 = Четверг, 2025-12-11 = Четверг, 2025-12-08 = Понедельник
        val physics = SubjectSummary(
            subject = "Физика",
            teacher = "Учитель 1",
            marks = listOf(
                MarkItem(id = "1", subject = "Физика", value = 5, rawValue = "5", weight = 2.0, date = "2025-12-04", createdAt = "2025-12-06T12:00:00"), // lag 2, Thu
                MarkItem(id = "2", subject = "Физика", value = 5, rawValue = "5", weight = 3.0, date = "2025-12-11", createdAt = "2025-12-15T10:00:00"), // lag 4, Thu
                MarkItem(id = "3", subject = "Физика", value = 4, rawValue = "4", weight = 1.0, date = "2025-12-08", createdAt = "2026-03-01T10:00:00"), // lag clamped to 30, Mon
            ),
        )
        val chemistry = SubjectSummary(
            subject = "Химия",
            teacher = "Учитель 2",
            marks = listOf(
                MarkItem(id = "4", subject = "Химия", value = 3, rawValue = "3", weight = 1.0, date = "2025-12-08", createdAt = "2025-12-08T14:00:00"),
                MarkItem(id = "5", subject = "Химия", value = 3, rawValue = "3", weight = 2.0, date = "2025-12-09", createdAt = "invalid-date"),
            ),
        )

        val profiles = TeacherAndSkipAnalyticsEngine.computeTeacherProfiles(
            subjects = listOf(physics, chemistry),
            studyPeriodMode = "AUTO",
            showWeighted = true,
            todayIso = "2025-12-16",
        )
        assertEquals(2, profiles.size)

        val physStats = profiles.first { it.subject == "Физика" }
        assertEquals(3, physStats.marksCount)
        assertNotNull(physStats.avgGradingLagDays)
        assertEquals((2.0 + 4.0 + 30.0) / 3.0, physStats.avgGradingLagDays!!, 1e-6)
        assertEquals(33, physStats.weight1Pct)
        assertEquals(33, physStats.weight2Pct)
        assertEquals(34, physStats.weight3PlusPct)
        assertEquals("Четверг", physStats.topHighWeightWeekday)
        assertEquals(TeacherStrictness.LOYAL, physStats.strictness)

        val chemStats = profiles.first { it.subject == "Химия" }
        assertEquals(1, chemStats.lagSamplesCount)
        assertEquals(0.0, chemStats.avgGradingLagDays!!, 1e-6)
        assertEquals(TeacherStrictness.STRICT, chemStats.strictness)
    }

    @Test
    fun `computeTeacherProfiles respects studyPeriodMode when periods are provided`() {
        val quarterMarks = listOf(
            MarkItem(id = "q1", subject = "Алгебра", value = 5, rawValue = "5", weight = 1.0, date = "2025-12-01")
        )
        val semesterMarks = listOf(
            MarkItem(id = "s1", subject = "Алгебра", value = 3, rawValue = "3", weight = 1.0, date = "2025-12-01")
        )
        val subject = SubjectSummary(
            subject = "Алгебра",
            teacher = "Учитель 3",
            marks = semesterMarks,
            periods = listOf(
                SubjectPeriodInfo(title = "2 четверть", startDate = "2025-11-01", endDate = "2025-12-30", marks = quarterMarks),
                SubjectPeriodInfo(title = "1 полугодие", startDate = "2025-09-01", endDate = "2025-12-30", marks = semesterMarks),
            ),
        )

        val stats = TeacherAndSkipAnalyticsEngine.computeTeacherProfiles(
            subjects = listOf(subject),
            studyPeriodMode = "QUARTERS",
            todayIso = "2025-12-10",
        )
        assertEquals(1, stats.size)
        assertEquals(5.0, stats.first().averageMark, 1e-6)
        assertEquals(TeacherStrictness.LOYAL, stats.first().strictness)
    }

    // ==================== 3. SkipDayRisk & MissedHighWeightWork ====================

    @Test
    fun `computeSkipDayRisks ranks weekdays from safest to riskiest`() {
        // Неделя 2025-12-08 (Пн) .. 2025-12-12 (Пт)
        val subject = SubjectSummary(
            subject = "Математика",
            marks = listOf(
                // Понедельник: вес 1
                MarkItem(id = "m1", subject = "Математика", value = 5, weight = 1.0, date = "2025-12-08"),
                // Вторник: нет оценок (0.0) -> самый безопасный
                // Четверг: вес 3 + 2 = 5 -> самый опасный
                MarkItem(id = "m2", subject = "Математика", value = 4, weight = 3.0, date = "2025-12-11"),
                MarkItem(id = "m3", subject = "Математика", value = 5, weight = 2.0, date = "2025-12-11"),
                // Пятница: вес 2
                MarkItem(id = "m4", subject = "Математика", value = 5, weight = 2.0, date = "2025-12-12"),
            ),
        )

        val risks = TeacherAndSkipAnalyticsEngine.computeSkipDayRisks(listOf(subject))
        assertEquals(5, risks.size)
        assertEquals(DayOfWeek.TUESDAY, risks.first().dayOfWeek)
        assertEquals(0.0, risks.first().avgWeightPerDay, 1e-6)
        assertEquals(DayOfWeek.THURSDAY, risks.last().dayOfWeek)
        assertEquals(5.0, risks.last().avgWeightPerDay, 1e-6)
        assertEquals(2, risks.last().highWeightMarksCount)
    }

    @Test
    fun `detectMissedHighWeightWorks flags absent date when at least 50 percent of classmates changed`() {
        val attendance = AttendanceSummary(
            days = listOf(
                AttendanceDayRecord(
                    rawDate = "2025-12-12",
                    isFuture = false,
                    missedLessons = listOf(MissedLessonItem(lessonNumber = 1, subjectName = "Физика")),
                )
            )
        )
        val snapshots = listOf(
            ClassmateRatingSnapshot(
                dateIso = "2025-12-11",
                period = RatingDeltaPeriod.YEAR,
                subjectKey = "101",
                entries = listOf(
                    ClassmateRatingSnapshotEntry(personId = "u1", displayName = "Ученик 1", averageMark = 4.20),
                    ClassmateRatingSnapshotEntry(personId = "u2", displayName = "Ученик 2", averageMark = 4.50),
                    ClassmateRatingSnapshotEntry(personId = "u3", displayName = "Ученик 3", averageMark = 3.80),
                    ClassmateRatingSnapshotEntry(personId = "u4", displayName = "Ученик 4", averageMark = 4.90),
                ),
            ),
            ClassmateRatingSnapshot(
                dateIso = "2025-12-12",
                period = RatingDeltaPeriod.YEAR,
                subjectKey = "101",
                entries = listOf(
                    ClassmateRatingSnapshotEntry(personId = "u1", displayName = "Ученик 1", averageMark = 4.35), // changed
                    ClassmateRatingSnapshotEntry(personId = "u2", displayName = "Ученик 2", averageMark = 4.40), // changed
                    ClassmateRatingSnapshotEntry(personId = "u3", displayName = "Ученик 3", averageMark = 3.95), // changed
                    ClassmateRatingSnapshotEntry(personId = "u4", displayName = "Ученик 4", averageMark = 4.90), // unchanged
                ),
            ),
        )

        val detected = TeacherAndSkipAnalyticsEngine.detectMissedHighWeightWorks(
            attendance = attendance,
            snapshots = snapshots,
            subjectNamesById = mapOf("101" to "Физика"),
        )
        assertEquals(1, detected.size)
        assertEquals("2025-12-12", detected.first().dateIso)
        assertEquals("Физика", detected.first().subjectName)
        assertEquals(3, detected.first().affectedClassmates)
        assertEquals(4, detected.first().totalClassmates)
        assertEquals("Вероятно пропущена работа по «Физика» за 12.12", detected.first().summaryText)
    }

    // ==================== 4. JournalClosureVerdict ====================

    @Test
    fun `computeJournalClosureVerdicts counts remaining lessons excluding weekends and builds Russian verdicts`() {
        // today = 2025-12-08 (Пн), endDate = 2025-12-19 (Пт)
        // Оставшиеся дни (09..19): Вт(9), Ср(10), Чт(11), Пт(12), Пн(15), Вт(16), Ср(17), Чт(18), Пт(19)
        // Если Физика по Вт и Чт -> 2 Вт + 2 Чт = 4 урока
        val schedule = mapOf(
            "2025-12-09" to listOf(LessonScheduleItem(subject = "Физика", date = "2025-12-09")),
            "2025-12-11" to listOf(LessonScheduleItem(subject = "Физика", date = "2025-12-11")),
            "2025-12-08" to listOf(LessonScheduleItem(subject = "История", date = "2025-12-08")),
        )

        val physicsNeedFive = SubjectSummary(
            subject = "Физика",
            marks = listOf(
                MarkItem(id = "1", subject = "Физика", value = 5, rawValue = "5", weight = 1.0),
                MarkItem(id = "2", subject = "Физика", value = 4, rawValue = "4", weight = 1.0),
            ), // avg 4.50, при пороге 4.60 нужна 1×5 -> (9+5)/3 = 4.67 >= 4.60
        )
        val historyProtected = SubjectSummary(
            subject = "История",
            marks = listOf(
                MarkItem(id = "3", subject = "История", value = 5, rawValue = "5", weight = 1.0),
                MarkItem(id = "4", subject = "История", value = 5, rawValue = "5", weight = 1.0),
            ),
        )
        val bioAttested = SubjectSummary(
            subject = "Биология",
            finalMark = "5",
            marks = listOf(MarkItem(id = "5", subject = "Биология", value = 5, rawValue = "5", weight = 1.0)),
        )

        val verdicts = TeacherAndSkipAnalyticsEngine.computeJournalClosureVerdicts(
            subjects = listOf(physicsNeedFive, historyProtected, bioAttested),
            weekSchedule = schedule,
            periodEndDateIso = "2025-12-19",
            todayIso = "2025-12-08",
            roundingLimits = RoundingLimits(five = 4.60, four = 3.60, three = 2.60),
            showWeighted = true,
        )

        val physVerdict = verdicts.first { it.subject == "Физика" }
        assertEquals(4, physVerdict.remainingLessons)
        assertEquals(ClosureStatus.REACHABLE, physVerdict.status)
        assertTrue(physVerdict.verdictText.contains("Осталось ~4 ур."))
        assertTrue(physVerdict.verdictText.contains("до «5» нужна 1×5"))

        val histVerdict = verdicts.first { it.subject == "История" }
        assertEquals(ClosureStatus.PROTECTED, histVerdict.status)
        assertEquals("Итоговая «5» защищена", histVerdict.verdictText)

        val bioVerdict = verdicts.first { it.subject == "Биология" }
        assertEquals(ClosureStatus.ATTESTED, bioVerdict.status)
        assertTrue(bioVerdict.verdictText.startsWith("Аттестация выставлена"))
    }
}

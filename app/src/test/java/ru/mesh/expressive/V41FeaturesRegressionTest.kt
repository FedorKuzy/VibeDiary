package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.CustomWidgetConfig
import ru.mesh.expressive.data.local.CustomWidgetStyle
import ru.mesh.expressive.data.local.ExternalAiTarget
import ru.mesh.expressive.data.local.ScheduleNotifyDeliveryMode
import ru.mesh.expressive.data.local.SubjectReplacementIgnoreRule
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.AttendanceDayRecord
import ru.mesh.expressive.data.model.AttendanceSummary
import ru.mesh.expressive.data.model.AttendanceType
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.MissedLessonItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.data.repository.parseEgeOgeExamsFromRaw
import ru.mesh.expressive.data.study.FlashcardsStore
import ru.mesh.expressive.feature.marks.GradeRescueAndPointsHelper
import ru.mesh.expressive.service.CdzBackgroundSolveService
import ru.mesh.expressive.util.MealsSmartAnalyzer
import ru.mesh.expressive.util.ScheduleChangeDetector
import ru.mesh.expressive.util.ScheduleChangeEvent
import ru.mesh.expressive.util.ScheduleChangeKind
import ru.mesh.expressive.util.ScheduleChangeNotificationHelper
import ru.mesh.expressive.util.ScheduleDeliveryAction
import java.time.LocalDate

class V41FeaturesRegressionTest {

    // 1. Midnight date rollover & room prefix deduplication
    @Test
    fun `midnight date rollover Monday vs Tuesday produces zero false replacements`() {
        val mondayOld = listOf(
            LessonScheduleItem(id = "m1", lessonNumber = 1, subject = "Алгебра", room = "Каб. 107", date = "2026-12-14"),
            LessonScheduleItem(id = "m2", lessonNumber = 2, subject = "Физика", room = "204", date = "2026-12-14"),
            LessonScheduleItem(id = "m3", lessonNumber = 3, subject = "История", room = "301", date = "2026-12-14"),
        )
        val tuesdayNew = listOf(
            LessonScheduleItem(id = "t1", lessonNumber = 1, subject = "Химия", room = "Каб. 210", date = "2026-12-15"),
            LessonScheduleItem(id = "t2", lessonNumber = 2, subject = "Литература", room = "112", date = "2026-12-15"),
            LessonScheduleItem(id = "t3", lessonNumber = 3, subject = "Информатика", room = "405", date = "2026-12-15"),
        )

        val events = ScheduleChangeDetector.detectScheduleChanges(
            oldLessons = mondayOld,
            newLessons = tuesdayNew,
            dayLabel = "Завтра",
            dateStr = "2026-12-15",
            isTomorrow = true,
        )
        assertTrue("Disjoint dates across midnight rollover must produce 0 events", events.isEmpty())
    }

    @Test
    fun `room change normalizes repeated Каб prefix cleanly`() {
        assertEquals("107", ScheduleChangeDetector.normalizeRoomLabel("Каб. 107"))
        assertEquals("107", ScheduleChangeDetector.normalizeRoomLabel("каб. Каб. 107"))
        assertEquals("205", ScheduleChangeDetector.normalizeRoomLabel("Кабинет 205"))

        val oldLessons = listOf(
            LessonScheduleItem(id = "l1", lessonNumber = 1, subject = "Физика", room = "Каб. 107", date = "2026-12-14"),
        )
        val newLessons = listOf(
            LessonScheduleItem(id = "l1", lessonNumber = 1, subject = "Физика", room = "Каб. 205", date = "2026-12-14"),
        )
        val events = ScheduleChangeDetector.detectScheduleChanges(oldLessons, newLessons, "Сегодня", "2026-12-14")
        assertEquals(1, events.size)
        assertEquals(ScheduleChangeKind.ROOM_CHANGED, events[0].kind)
        assertTrue(events[0].body.contains("каб. 107 → 205"))
        assertFalse(events[0].body.contains("каб. Каб."))
    }

    // 2. Replacement kind filtering, per-subject ignore rules, UI badge hiding & 21:00/07:00 digest routing
    @Test
    fun `replacement kind filtering, subject ignore rule for Информатика and UI badge hiding`() {
        val events = listOf(
            ScheduleChangeEvent(
                kind = ScheduleChangeKind.TEACHER_REPLACED,
                title = "Завтра: замена учителя",
                body = "№3 Информатика — замена учителя",
                dedupKey = "k1",
                subject = "Информатика",
                oldSubject = "Информатика",
                dateStr = "2026-12-15",
                isTomorrow = true,
            ),
            ScheduleChangeEvent(
                kind = ScheduleChangeKind.ROOM_CHANGED,
                title = "Завтра: изменён кабинет",
                body = "Информатика: каб. 401 → 402",
                dedupKey = "k2",
                subject = "Информатика",
                oldSubject = "Информатика",
                dateStr = "2026-12-15",
                isTomorrow = true,
            ),
            ScheduleChangeEvent(
                kind = ScheduleChangeKind.SUBJECT_REPLACED,
                title = "Завтра: замена урока",
                body = "№1 Алгебра → Геометрия",
                dedupKey = "k3",
                subject = "Геометрия",
                oldSubject = "Алгебра",
                dateStr = "2026-12-15",
                isTomorrow = true,
            ),
            ScheduleChangeEvent(
                kind = ScheduleChangeKind.ADDED,
                title = "Завтра: добавлен урок",
                body = "№7 ОБЗР",
                dedupKey = "k4",
                subject = "ОБЗР",
                dateStr = "2026-12-15",
                isTomorrow = true,
            ),
        )

        val settings = VibeAdvancedSettings(
            scheduleNotifyLessonAdded = false,
            ignoredReplacementRules = listOf(
                SubjectReplacementIgnoreRule(
                    subject = "Информатика",
                    hideAllMentionsInUi = true,
                    ignoreTeacherReplace = true,
                    ignoreRoomChange = false,
                ),
            ),
        )

        val filtered = ScheduleChangeDetector.filterEvents(events, settings)
        assertEquals(2, filtered.size)
        assertEquals(setOf("k2", "k3"), filtered.map { it.dedupKey }.toSet())

        val infoLesson = LessonScheduleItem(id = "i1", subject = "Информатика", isReplaced = true)
        val mathLesson = LessonScheduleItem(id = "m1", subject = "Алгебра", isReplaced = true)

        assertFalse(ScheduleChangeDetector.shouldShowReplacementBadgeInUi(infoLesson, settings))
        assertTrue(ScheduleChangeDetector.shouldShowReplacementBadgeInUi(mathLesson, settings))

        val globalHide = settings.copy(hideTeacherReplacementBadgeGlobally = true)
        assertFalse(ScheduleChangeDetector.shouldShowReplacementBadgeInUi(mathLesson, globalHide))
    }

    @Test
    fun `resolveDeliveryAction routes overnight to morning digest and daytime tomorrow to evening digest`() {
        val digestSettings = VibeAdvancedSettings(
            scheduleDeliveryMode = ScheduleNotifyDeliveryMode.SCHEDULED_DIGEST,
            scheduleEveningDigestHour = 21,
            scheduleEveningDigestMinute = 0,
            scheduleMorningDigestHour = 7,
            scheduleMorningDigestMinute = 0,
            scheduleImmediateSameDay = true,
        )

        // 00:11 overnight -> NEVER buzz at night, queue for 07:00 morning digest
        assertEquals(
            ScheduleDeliveryAction.QUEUE_FOR_MORNING_DIGEST,
            ScheduleChangeNotificationHelper.resolveDeliveryAction(0, 11, isTomorrowEvent = true, settings = digestSettings),
        )
        assertEquals(
            ScheduleDeliveryAction.QUEUE_FOR_MORNING_DIGEST,
            ScheduleChangeNotificationHelper.resolveDeliveryAction(21, 30, isTomorrowEvent = false, settings = digestSettings),
        )
        // Daytime 14:20 tomorrow event -> queue for 21:00 evening digest
        assertEquals(
            ScheduleDeliveryAction.QUEUE_FOR_EVENING_DIGEST,
            ScheduleChangeNotificationHelper.resolveDeliveryAction(14, 20, isTomorrowEvent = true, settings = digestSettings),
        )
        // Daytime 10:15 today urgent event -> deliver immediately
        assertEquals(
            ScheduleDeliveryAction.DELIVER_NOW,
            ScheduleChangeNotificationHelper.resolveDeliveryAction(10, 15, isTomorrowEvent = false, settings = digestSettings),
        )

        // Immediate mode: daytime delivers now, overnight still queues for 07:00
        val immediateSettings = digestSettings.copy(scheduleDeliveryMode = ScheduleNotifyDeliveryMode.IMMEDIATE)
        assertEquals(
            ScheduleDeliveryAction.DELIVER_NOW,
            ScheduleChangeNotificationHelper.resolveDeliveryAction(15, 0, isTomorrowEvent = true, settings = immediateSettings),
        )
        assertEquals(
            ScheduleDeliveryAction.QUEUE_FOR_MORNING_DIGEST,
            ScheduleChangeNotificationHelper.resolveDeliveryAction(2, 0, isTomorrowEvent = true, settings = immediateSettings),
        )
    }

    // 3. MealsSmartAnalyzer.detectMealCycleLength (14-day & 21-day cycles with universal staples)
    @Test
    fun `detectMealCycleLength identifies 14-day and 21-day cycles ignoring universal staples`() {
        fun buildRepeatingMenu(period: Int, totalDays: Int): Map<String, Set<String>> {
            val baseDate = LocalDate.of(2026, 9, 1)
            val map = linkedMapOf<String, Set<String>>()
            for (dayOffset in 0 until totalDays) {
                val date = baseDate.plusDays(dayOffset.toLong())
                val slot = dayOffset % period
                map[date.toString()] = setOf(
                    "Хлеб пшеничный",
                    "Чай с сахаром",
                    "Вода питьевая",
                    "Суп фирменный №$slot",
                    "Котлета особая №$slot",
                    "Гарнир дня №$slot",
                )
            }
            return map
        }

        val result14 = MealsSmartAnalyzer.detectMealCycleLength(buildRepeatingMenu(period = 14, totalDays = 35))
        assertEquals(14, result14.cycleDays)
        assertTrue("Expected high confidence for exact 14-day cycle, got ${result14.confidencePercent}", result14.confidencePercent >= 90)

        val result21 = MealsSmartAnalyzer.detectMealCycleLength(buildRepeatingMenu(period = 21, totalDays = 45))
        assertEquals(21, result21.cycleDays)
        assertTrue("Expected high confidence for exact 21-day cycle, got ${result21.confidencePercent}", result21.confidencePercent >= 90)
    }

    // 4. GradeRescueAndPointsHelper (#1 Grade Rescue, #3 Hot Points, #10 Subject Absence Stats)
    @Test
    fun `GradeRescueAndPointsHelper computes grade rescue plan, hot points and absence risk accurately`() {
        val today = LocalDate.of(2026, 12, 14)
        val subjects = listOf(
            SubjectSummary(
                subject = "Алгебра",
                subjectId = 1L,
                averageMark = 4.25,
                marks = listOf(
                    MarkItem(id = "m1", value = 4, rawValue = "4", weight = 1.0, subject = "Алгебра"),
                    MarkItem(id = "m2", value = 4, rawValue = "4", weight = 1.0, subject = "Алгебра"),
                    MarkItem(id = "m3", value = 5, rawValue = "5", weight = 1.0, subject = "Алгебра"),
                    MarkItem(id = "m4", value = 4, rawValue = "4", weight = 1.0, subject = "Алгебра"),
                ),
            ),
            SubjectSummary(
                subject = "Физика",
                subjectId = 2L,
                averageMark = 3.5,
                marks = listOf(
                    MarkItem(
                        id = "p1",
                        value = 2,
                        rawValue = "2.",
                        weight = 2.0,
                        subject = "Физика",
                        isPoint = true,
                        pointDate = "2026-12-15",
                        topic = "Законы Ньютона",
                    ),
                    MarkItem(
                        id = "p2",
                        value = 3,
                        rawValue = "3.",
                        weight = 1.0,
                        subject = "Физика",
                        isPoint = true,
                        pointDate = "20.12.2026",
                        topic = "Лабораторная",
                    ),
                    MarkItem(
                        id = "p_expired",
                        value = 2,
                        rawValue = "2.",
                        weight = 1.0,
                        subject = "Физика",
                        isPoint = true,
                        pointDate = "2026-12-10",
                    ),
                ),
            ),
            SubjectSummary(
                subject = "Литература",
                subjectId = 3L,
                averageMark = 4.8,
                marks = listOf(MarkItem(id = "m5", value = 5, rawValue = "5", weight = 1.0, subject = "Литература")),
            ),
        )

        val plan = GradeRescueAndPointsHelper.computeGradeRescuePlan(subjects, targetGpa = 4.5)
        assertEquals(2, plan.size)
        assertEquals("Алгебра", plan[0].subject) // Easier to rescue (needs fewer 5s)
        assertEquals(2, plan[0].minFivesWeight1)
        assertEquals(1, plan[0].minFivesWeight2)

        val hotPoints = GradeRescueAndPointsHelper.collectHotPointMarks(
            subjects = subjects,
            todayEpochDay = today.toEpochDay(),
            urgentWithinDays = 2,
        )
        assertEquals(2, hotPoints.size)
        assertEquals("p1", hotPoints[0].markId)
        assertEquals(1, hotPoints[0].daysLeft)
        assertTrue(hotPoints[0].isUrgent)
        assertEquals("p2", hotPoints[1].markId)
        assertEquals(6, hotPoints[1].daysLeft)
        assertFalse(hotPoints[1].isUrgent)

        val lessons = listOf(
            LessonScheduleItem(id = "a1", subject = "Химия", date = "2026-12-01", attendanceStatus = AttendanceType.PRESENT),
            LessonScheduleItem(id = "a2", subject = "Химия", date = "2026-12-03", attendanceStatus = AttendanceType.PRESENT),
            LessonScheduleItem(id = "a3", subject = "Химия", date = "2026-12-08", attendanceStatus = AttendanceType.ABSENT_UNEXCUSED),
            LessonScheduleItem(id = "a4", subject = "Химия", date = "2026-12-10", attendanceStatus = AttendanceType.PRESENT),
        )
        val attendance = AttendanceSummary(
            days = listOf(
                // Same date 2026-12-08 must NOT double-count Химия
                AttendanceDayRecord(
                    rawDate = "2026-12-08",
                    missedLessons = listOf(MissedLessonItem(subjectName = "Химия", isExcused = false)),
                ),
            ),
        )
        val stats = GradeRescueAndPointsHelper.computeSubjectAbsenceStats(lessons, attendance, warningPercent = 20)
        assertEquals(1, stats.size)
        assertEquals("Химия", stats[0].subject)
        assertEquals(1, stats[0].missedLessons)
        assertEquals(4, stats[0].totalLessons)
        assertEquals(25.0, stats[0].absencePercent, 0.01)
        assertTrue(stats[0].isWarning)
    }

    // 5. FlashcardsStore.parseFlashcardsFromAiResponse (JSON + <think> + plain text)
    @Test
    fun `parseFlashcardsFromAiResponse parses JSON with think blocks and plain text Q-A`() {
        val jsonWithThink = """
            <think>Нужно составить карточки по физике для 9 класса.</think>
            ```json
            [
              {"front": "Второй закон Ньютона", "back": "F = m * a"},
              {"q": "Единица измерения силы", "a": "Ньютон (Н)"}
            ]
            ```
        """.trimIndent()
        val parsedJson = FlashcardsStore.parseFlashcardsFromAiResponse(jsonWithThink)
        assertEquals(2, parsedJson.size)
        assertEquals("Второй закон Ньютона", parsedJson[0].front)
        assertEquals("F = m * a", parsedJson[0].back)
        assertEquals("Единица измерения силы", parsedJson[1].front)
        assertEquals("Ньютон (Н)", parsedJson[1].back)

        val plainText = """
            <think>Проверим даты истории</think>
            1. Вопрос: Когда произошло Крещение Руси?
            Ответ: В 988 году.
            2. Вопрос: Год Куликовской битвы?
            Ответ: 1380 год.
        """.trimIndent()
        val parsedPlain = FlashcardsStore.parseFlashcardsFromAiResponse(plainText)
        assertEquals(2, parsedPlain.size)
        assertTrue(parsedPlain[0].front.contains("Крещение Руси"))
        assertTrue(parsedPlain[0].back.contains("988"))
        assertTrue(parsedPlain[1].back.contains("1380"))
    }

    // 6. VibeAdvancedSettingsStore serialization/normalization
    @Test
    fun `VibeAdvancedSettingsStore serializes, parses and normalizes fields safely`() {
        val rawSettings = VibeAdvancedSettings(
            morningBriefingUntilHour = 99,
            eveningBackpackEnabled = true,
            eveningBackpackHour = 20,
            eveningBackpackMinute = 75,
            preferredExternalAi = ExternalAiTarget.DEEPSEEK,
            customWidget = CustomWidgetConfig(
                title = "  Мой супер-виджет  ",
                style = CustomWidgetStyle.AMOLED,
                opacityPercent = 10, // clamped to 35
                cornerRadiusDp = 50, // clamped to 32
                accentHex = "invalid",
            ),
            ignoredReplacementRules = listOf(
                SubjectReplacementIgnoreRule(subject = "  Информатика  ", hideAllMentionsInUi = true, ignoreTeacherReplace = true),
                SubjectReplacementIgnoreRule(subject = "информатика", hideAllMentionsInUi = false),
                SubjectReplacementIgnoreRule(subject = "   "),
            ),
            scheduleDeliveryMode = ScheduleNotifyDeliveryMode.SCHEDULED_DIGEST,
            scheduleEveningDigestHour = 21,
            scheduleMorningDigestHour = 7,
        )

        val json = VibeAdvancedSettingsStore.serialize(rawSettings)
        val restored = VibeAdvancedSettingsStore.parse(json)

        assertEquals(23, restored.morningBriefingUntilHour)
        assertTrue(restored.eveningBackpackEnabled)
        assertEquals(59, restored.eveningBackpackMinute)
        assertEquals(ExternalAiTarget.DEEPSEEK, restored.preferredExternalAi)
        assertEquals("Мой супер-виджет", restored.customWidget.title)
        assertEquals(CustomWidgetStyle.AMOLED, restored.customWidget.style)
        assertEquals(35, restored.customWidget.opacityPercent)
        assertEquals(32, restored.customWidget.cornerRadiusDp)
        assertEquals("#6750A4", restored.customWidget.accentHex)
        assertEquals(1, restored.ignoredReplacementRules.size)
        assertEquals("Информатика", restored.ignoredReplacementRules[0].subject)
        assertTrue(restored.ignoredReplacementRules[0].hideAllMentionsInUi)
    }

    // 7. CdzBackgroundSolveService.splitPrefilledAnswersByTest ({"tests":[...]} for 1 test & multi-test)
    @Test
    fun `splitPrefilledAnswersByTest unwraps tests container even for single test without breaking numeric answer maps`() {
        val wrappedSingle = """{"tests":[{"test":1,"answers":{"1":"42","2":["a","b"]}}]}"""
        val singleParts = CdzBackgroundSolveService.splitPrefilledAnswersByTest(wrappedSingle, testCount = 1)
        assertEquals(1, singleParts.size)
        assertFalse("Expected outer tests wrapper to be unwrapped", singleParts[0].contains("\"tests\""))
        assertTrue(singleParts[0].contains("\"answers\""))

        val directSingleMap = """{"1":["a","b"],"2":"42"}"""
        val directParts = CdzBackgroundSolveService.splitPrefilledAnswersByTest(directSingleMap, testCount = 1)
        assertEquals(1, directParts.size)
        assertEquals(directSingleMap, directParts[0])
    }

    // 8. MeshRepository.parseEgeOgeExamsFromRaw (trailing tokens / malformed HTML resilience)
    @Test
    fun `parseEgeOgeExamsFromRaw handles trailing tokens, wrapper objects and malformed HTML gracefully`() {
        val trailingGarbage = """[{"examId":101,"examName":"Математика (профиль)"}] extra trailing tokens"""
        val examsFromTrailing = parseEgeOgeExamsFromRaw(trailingGarbage)
        assertEquals(1, examsFromTrailing.size)
        assertEquals(101L, examsFromTrailing[0].examId)
        assertEquals("Математика (профиль)", examsFromTrailing[0].examName)

        val htmlErrorPage = "<!DOCTYPE html><html><body>502 Bad Gateway</body></html>"
        assertTrue(parseEgeOgeExamsFromRaw(htmlErrorPage).isEmpty())

        val concatenated = """{"examId":201,"examName":"Физика"}{"examId":202,"examName":"Информатика"}"""
        val examsConcat = parseEgeOgeExamsFromRaw(concatenated)
        assertEquals(2, examsConcat.size)
        assertEquals(setOf(201L, 202L), examsConcat.map { it.examId }.toSet())
    }

}

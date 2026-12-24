package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.data.model.VacationPeriodInfo
import ru.mesh.expressive.ui.components.OfflineFormulasCatalog
import ru.mesh.expressive.util.CachedDayMenu
import ru.mesh.expressive.util.CountdownKind
import ru.mesh.expressive.util.LessonNoteBackup
import ru.mesh.expressive.util.MealsCycleStore
import ru.mesh.expressive.util.MealsNotificationConfig
import ru.mesh.expressive.util.MealsSmartAnalyzer
import ru.mesh.expressive.util.PreLessonAlertConfig
import ru.mesh.expressive.util.PreLessonAlertManager
import ru.mesh.expressive.util.StudentToolsHelper
import ru.mesh.expressive.util.TestWorkPredictor
import ru.mesh.expressive.util.VibeBackupManager
import ru.mesh.expressive.util.VibeBackupPayload
import ru.mesh.expressive.util.VibeBackupPreferences

class V39FeaturesRegressionTest {

    // -------------------------------------------------------------------------
    // 1. MealsSmartAnalyzer.groupMealDishes
    // -------------------------------------------------------------------------

    @Test
    fun mealsSmartAnalyzer_groupMealDishes_separatesBaseAndMergesMainSideAndSoupExtras() {
        val rawDishes = listOf(
            "Борщ московский",
            "Гренки пшеничные",
            "Котлета куриная",
            "Пюре картофельное",
            "Хлеб ржаной",
            "Чай с сахаром",
            "Масло сливочное",
            "Сыр полутвёрдый",
            "Сырники со сгущёнкой",
            "Каша овсяная с маслом",
            "  чай с сахаром  "
        )

        val grouped = MealsSmartAnalyzer.groupMealDishes(rawDishes)

        // Base items separated and deduplicated
        assertTrue(grouped.baseItems.contains("Хлеб ржаной"))
        assertTrue(grouped.baseItems.contains("Чай с сахаром"))
        assertTrue(grouped.baseItems.contains("Масло сливочное"))
        assertTrue(grouped.baseItems.contains("Сыр полутвёрдый"))
        assertEquals(4, grouped.baseItems.size)

        // Soup + croutons merged, Main + side merged
        assertTrue(
            "Expected soup + croutons merged, got ${grouped.mainCourses}",
            grouped.mainCourses.contains("Борщ московский с гренки пшеничные")
        )
        assertTrue(
            "Expected main + side merged, got ${grouped.mainCourses}",
            grouped.mainCourses.contains("Котлета куриная с пюре картофельное")
        )

        // Non-base items containing "сырник" or "каша с маслом" must remain in mainCourses
        assertTrue(grouped.mainCourses.contains("Сырники со сгущёнкой"))
        assertTrue(grouped.mainCourses.contains("Каша овсяная с маслом"))
        assertEquals(4, grouped.mainCourses.size)

        val summary = MealsSmartAnalyzer.formatGroupedSummary(grouped, includeBase = true)
        assertTrue(summary.contains("Борщ московский с гренки пшеничные"))
        assertTrue(summary.contains("База:"))
    }

    @Test
    fun mealsSmartAnalyzer_groupMealDishes_handlesEmptyInput() {
        val grouped = MealsSmartAnalyzer.groupMealDishes(listOf("", "   "))
        assertTrue(grouped.mainCourses.isEmpty())
        assertTrue(grouped.baseItems.isEmpty())
    }

    // -------------------------------------------------------------------------
    // 2. MealsCycleStore.detectCyclePeriodDays & predictMenuForDate
    // -------------------------------------------------------------------------

    @Test
    fun mealsCycleStore_detectCyclePeriodDays_detects21DayCycleAndDefaultsTo21() {
        // Sparse history defaults to 21
        assertEquals(21, MealsCycleStore.detectCyclePeriodDays(emptyMap()))
        assertEquals(
            21,
            MealsCycleStore.detectCyclePeriodDays(
                mapOf("2026-03-02" to CachedDayMenu(breakfast = listOf("Омлет"), lunch = listOf("Борщ")))
            )
        )

        val day1Menu = CachedDayMenu(
            breakfast = listOf("Каша гречневая", "Чай"),
            lunch = listOf("Суп гороховый", "Котлета рыбная", "Пюре картофельное")
        )
        val day2Menu = CachedDayMenu(
            breakfast = listOf("Сырники", "Какао"),
            lunch = listOf("Борщ", "Гуляш", "Макароны")
        )

        // Exact 21-day repetition: 2026-03-02 -> 2026-03-23, 2026-03-03 -> 2026-03-24
        val history21 = mapOf(
            "2026-03-02" to day1Menu,
            "2026-03-03" to day2Menu,
            "2026-03-23" to day1Menu,
            "2026-03-24" to day2Menu
        )
        assertEquals(21, MealsCycleStore.detectCyclePeriodDays(history21))

        // Exact 14-day repetition: 2026-03-02 -> 2026-03-16, 2026-03-03 -> 2026-03-17
        val history14 = mapOf(
            "2026-03-02" to day1Menu,
            "2026-03-03" to day2Menu,
            "2026-03-16" to day1Menu,
            "2026-03-17" to day2Menu
        )
        assertEquals(14, MealsCycleStore.detectCyclePeriodDays(history14))
    }

    @Test
    fun mealsCycleStore_predictMenuForDate_predicts21DayCycleFromPastAndFuture() {
        val dayMenu = CachedDayMenu(
            breakfast = listOf("Омлет с сыром", "Какао"),
            lunch = listOf("Щи", "Тефтели", "Гречка")
        )
        val history = mapOf("2026-03-02" to dayMenu)

        // Forward prediction (+21 days = 2026-03-23)
        val predicted = MealsCycleStore.predictMenuForDate(
            history = history,
            targetDateIso = "2026-03-23",
            cycleDays = 21
        )
        assertNotNull(predicted)
        assertEquals("2026-03-23", predicted!!.targetDateIso)
        assertEquals("2026-03-02", predicted.sourceDateIso)
        assertEquals(21, predicted.cycleDays)
        assertEquals(dayMenu.breakfast, predicted.breakfast)
        assertEquals(dayMenu.lunch, predicted.lunch)
        assertTrue(predicted.confidence >= 0.9)

        // Second cycle forward (+42 days = 2026-04-13)
        val predicted2 = MealsCycleStore.predictMenuForDate(history, "2026-04-13", 21)
        assertNotNull(predicted2)
        assertEquals("2026-03-02", predicted2!!.sourceDateIso)
        assertTrue(predicted2.confidence < predicted.confidence)

        // Backward lookup (-21 days = 2026-02-09)
        val predictedPast = MealsCycleStore.predictMenuForDate(history, "2026-02-09", 21)
        assertNotNull(predictedPast)
        assertEquals("2026-03-02", predictedPast!!.sourceDateIso)

        // Non-matching date & invalid inputs return null
        assertNull(MealsCycleStore.predictMenuForDate(history, "2026-03-25", 21))
        assertNull(MealsCycleStore.predictMenuForDate(emptyMap(), "2026-03-23", 21))
        assertNull(MealsCycleStore.predictMenuForDate(history, "invalid-date", 21))
    }

    // -------------------------------------------------------------------------
    // 3. VibeBackupManager.serializePayload & parsePayload
    // -------------------------------------------------------------------------

    @Test
    fun vibeBackupManager_serializeAndParsePayload_roundTripsAndValidates() {
        val original = VibeBackupPayload(
            app = VibeBackupPayload.APP_MARKER,
            schemaVersion = VibeBackupPayload.CURRENT_SCHEMA_VERSION,
            exportedAtMs = 1_773_000_000_000L,
            preferences = VibeBackupPreferences(
                themeMode = "DARK",
                isAmoledDark = true,
                gpaTargetScore = 4.75f,
                antiStressMode = true
            ),
            mealsCycleHistory = mapOf(
                "2026-03-02" to CachedDayMenu(
                    breakfast = listOf("Омлет"),
                    lunch = listOf("Борщ", "Котлета")
                )
            ),
            mealsNotifyConfig = MealsNotificationConfig(
                enabled = true,
                breakfastHour = 9,
                breakfastMinute = 30,
                lunchHour = 13,
                lunchMinute = 15
            ),
            preLessonAlertConfig = PreLessonAlertConfig(
                enabled = true,
                minutesBefore = 5,
                includeRoom = true,
                includeHomework = false,
                includeLastMarks = true
            ),
            subjectNotes = mapOf("физика|иванов" to "Любит устные ответы у доски"),
            lessonNotes = mapOf("2026-03-02_1" to LessonNoteBackup(text = "Принести циркуль", photoUri = ""))
        )

        val json = VibeBackupManager.serializePayload(original)
        assertTrue(json.contains("VibeDiaryBackup"))
        assertTrue(json.contains("Принести циркуль"))

        val parsedResult = VibeBackupManager.parsePayload(json)
        assertTrue("Expected parsePayload to succeed", parsedResult.isSuccess)
        val parsed = parsedResult.getOrThrow()

        assertEquals(original.app, parsed.app)
        assertEquals(original.schemaVersion, parsed.schemaVersion)
        assertEquals(original.exportedAtMs, parsed.exportedAtMs)
        assertEquals("DARK", parsed.preferences?.themeMode)
        assertEquals(true, parsed.preferences?.isAmoledDark)
        assertEquals(4.75f, parsed.preferences!!.gpaTargetScore, 0.001f)
        assertEquals(1, parsed.mealsCycleHistory.size)
        assertEquals(true, parsed.mealsNotifyConfig?.enabled)
        assertEquals(true, parsed.preLessonAlertConfig?.includeRoom)
        assertEquals("Любит устные ответы у доски", parsed.subjectNotes["физика|иванов"])
        assertEquals("Принести циркуль", parsed.lessonNotes["2026-03-02_1"]?.text)

        val summary = VibeBackupManager.summarizePayload(parsed)
        assertTrue(summary.hasPreferences)
        assertEquals(1, summary.mealsHistoryDays)
        assertEquals(1, summary.subjectNotesCount)
        assertEquals(1, summary.lessonNotesCount)

        // Invalid inputs fail cleanly
        assertTrue(VibeBackupManager.parsePayload("").isFailure)
        assertTrue(VibeBackupManager.parsePayload("not-json").isFailure)
        assertTrue(VibeBackupManager.parsePayload("""{"schemaVersion":0}""").isFailure)
        assertTrue(VibeBackupManager.parsePayload("""{"schemaVersion":1}""").isFailure)
    }

    // -------------------------------------------------------------------------
    // 4. StudentToolsHelper
    // -------------------------------------------------------------------------

    @Test
    fun studentToolsHelper_computeUpcomingCountdowns_handlesVacationsOgeEgeAndSummer() {
        val vacations = listOf(
            VacationPeriodInfo(
                title = "Весенние каникулы",
                startDate = "2026-04-06",
                endDate = "2026-04-12",
                daysTotal = 7
            )
        )

        // 9th grade before spring vacation
        val grade9 = StudentToolsHelper.computeUpcomingCountdowns(
            todayIso = "2026-04-01",
            className = "9А",
            vacations = vacations
        )
        assertEquals(3, grade9.size)
        assertEquals(CountdownKind.VACATION, grade9[0].kind)
        assertEquals(5, grade9[0].daysLeft)
        assertFalse(grade9[0].isOngoing)
        assertEquals(CountdownKind.OGE, grade9[1].kind)
        assertEquals(50, grade9[1].daysLeft)
        assertEquals(CountdownKind.SUMMER, grade9[2].kind)
        assertEquals(61, grade9[2].daysLeft)

        // 11th grade during ongoing spring vacation
        val grade11Ongoing = StudentToolsHelper.computeUpcomingCountdowns(
            todayIso = "2026-04-08",
            className = "11Б",
            vacations = vacations
        )
        assertEquals(CountdownKind.VACATION, grade11Ongoing[0].kind)
        assertTrue(grade11Ongoing[0].isOngoing)
        assertEquals(4, grade11Ongoing[0].daysLeft)
        assertTrue(grade11Ongoing.any { it.kind == CountdownKind.EGE && it.targetDateIso == "2026-05-23" })
        assertTrue(grade11Ongoing.none { it.kind == CountdownKind.OGE })
    }

    @Test
    fun studentToolsHelper_isSubjectStale14Days_checksThresholdAccurately() {
        val staleSubject = SubjectSummary(
            subject = "История",
            marks = listOf(
                MarkItem(value = 5, date = "2026-03-01"),
                MarkItem(value = 4, date = "2026-03-10")
            )
        )
        val boundarySubject = SubjectSummary(
            subject = "Биология",
            marks = listOf(MarkItem(value = 5, date = "2026-03-16"))
        )
        val freshSubject = SubjectSummary(
            subject = "Алгебра",
            marks = listOf(MarkItem(value = 5, date = "2026-03-25"))
        )
        val emptySubject = SubjectSummary(subject = "ОБЖ", marks = emptyList())

        val today = "2026-03-30"
        assertTrue(StudentToolsHelper.isSubjectStale14Days(staleSubject, today))      // 20 days
        assertTrue(StudentToolsHelper.isSubjectStale14Days(boundarySubject, today))   // exact 14 days
        assertFalse(StudentToolsHelper.isSubjectStale14Days(freshSubject, today))     // 5 days
        assertFalse(StudentToolsHelper.isSubjectStale14Days(emptySubject, today))     // no marks

        val staleList = StudentToolsHelper.findStaleSubjects(
            listOf(freshSubject, boundarySubject, staleSubject, emptySubject),
            today
        )
        assertEquals(2, staleList.size)
        assertEquals("История", staleList[0].subject)
        assertEquals(20, staleList[0].daysSinceLastMark)
        assertEquals("Биология", staleList[1].subject)
        assertEquals(14, staleList[1].daysSinceLastMark)
    }

    @Test
    fun studentToolsHelper_computeMarkPriceDeltas_computesAllFourGrades5432() {
        assertNull(StudentToolsHelper.computeMarkPriceDeltas(emptyList()))

        // Unweighted: marks [5, 4, 3] => avg = 4.0, sum = 12, count = 3
        val marks = listOf(
            MarkItem(value = 5, rawValue = "5", weight = 2.0),
            MarkItem(value = 4, rawValue = "4", weight = 1.0),
            MarkItem(value = 3, rawValue = "3", weight = 1.0)
        )

        val unweighted = StudentToolsHelper.computeMarkPriceDeltas(marks, showWeighted = false)
        assertNotNull(unweighted)
        assertEquals(4.0, unweighted!!.currentAverage, 0.0001)
        assertEquals(0.25, unweighted.delta5, 0.0001)   // (12+5)/4 - 4 = +0.25
        assertEquals(0.0, unweighted.delta4, 0.0001)    // (12+4)/4 - 4 =  0.00
        assertEquals(-0.25, unweighted.delta3, 0.0001)  // (12+3)/4 - 4 = -0.25
        assertEquals(-0.50, unweighted.delta2, 0.0001)  // (12+2)/4 - 4 = -0.50
        assertEquals("5:+0.25 · 4:+0.00 · 3:-0.25 · 2:-0.50", unweighted.formatCompact())

        // Weighted: sumWeighted = 5*2 + 4*1 + 3*1 = 17, sumWeights = 4 => avg = 4.25
        // Adding weight=1.0 -> new denom = 5:
        // 5 -> 22/5 = 4.40 (+0.15)
        // 4 -> 21/5 = 4.20 (-0.05)
        // 3 -> 20/5 = 4.00 (-0.25)
        // 2 -> 19/5 = 3.80 (-0.45)
        val weighted = StudentToolsHelper.computeMarkPriceDeltas(marks, showWeighted = true, newMarkWeight = 1.0)
        assertNotNull(weighted)
        assertEquals(4.25, weighted!!.currentAverage, 0.0001)
        assertEquals(0.15, weighted.delta5, 0.0001)
        assertEquals(-0.05, weighted.delta4, 0.0001)
        assertEquals(-0.25, weighted.delta3, 0.0001)
        assertEquals(-0.45, weighted.delta2, 0.0001)
    }

    @Test
    fun studentToolsHelper_computeSchoolDayProgress_tracksBeforeDuringBreakAndAfter() {
        val lessons = listOf(
            LessonScheduleItem(id = "1", subject = "Алгебра", startTime = "08:30", endTime = "09:15"),
            LessonScheduleItem(id = "2", subject = "Физика", startTime = "09:30", endTime = "10:15"),
            LessonScheduleItem(id = "3", subject = "Отменённый", startTime = "10:30", endTime = "11:15", isCanceled = true)
        )

        // Before 1st lesson (08:00 = 480)
        val before = StudentToolsHelper.computeSchoolDayProgress(lessons, 8 * 60)
        assertNotNull(before)
        assertEquals(2, before!!.totalLessons)
        assertEquals(0, before.completedLessons)
        assertEquals(2, before.remainingLessons)
        assertNull(before.currentLesson)
        assertEquals("Алгебра", before.nextLesson?.subject)
        assertEquals(0f, before.fraction, 0.001f)
        assertTrue(before.summaryText.contains("До 1-го урока"))

        // During 1st lesson (08:45 = 525, 15/45 = 1/3 through 1st of 2 lessons => fraction = 1/6)
        val during = StudentToolsHelper.computeSchoolDayProgress(lessons, 8 * 60 + 45)
        assertNotNull(during)
        assertEquals("Алгебра", during!!.currentLesson?.subject)
        assertEquals("Физика", during.nextLesson?.subject)
        assertEquals(1f / 6f, during.fraction, 0.01f)
        assertTrue(during.summaryText.contains("Сейчас: Алгебра"))

        // During break (09:20 = 560)
        val onBreak = StudentToolsHelper.computeSchoolDayProgress(lessons, 9 * 60 + 20)
        assertNotNull(onBreak)
        assertEquals(1, onBreak!!.completedLessons)
        assertEquals(1, onBreak.remainingLessons)
        assertNull(onBreak.currentLesson)
        assertEquals("Физика", onBreak.nextLesson?.subject)
        assertEquals(0.5f, onBreak.fraction, 0.001f)
        assertTrue(onBreak.summaryText.contains("Перемена"))

        // After all lessons (11:00 = 660)
        val after = StudentToolsHelper.computeSchoolDayProgress(lessons, 11 * 60)
        assertNotNull(after)
        assertEquals(2, after!!.completedLessons)
        assertEquals(0, after.remainingLessons)
        assertEquals(1f, after.fraction, 0.001f)
        assertTrue(after.summaryText.contains("завершён"))

        // Empty list returns null
        assertNull(StudentToolsHelper.computeSchoolDayProgress(emptyList(), 9 * 60))
    }

    @Test
    fun studentToolsHelper_formatHomeworkShareText_filtersCompletedAndTagsCdz() {
        val items = listOf(
            HomeworkItem(subject = "Алгебра", description = "№ 412, 415", isDone = false, hasDigitalTest = false),
            HomeworkItem(subject = "Физика", description = "Тест по оптике", isDone = false, hasDigitalTest = true),
            HomeworkItem(subject = "История", description = "Параграф 12", isDone = true, hasDigitalTest = false)
        )

        val defaultText = StudentToolsHelper.formatHomeworkShareText("15 апреля", items, includeCompleted = false)
        assertTrue(defaultText.contains("📚 Домашка (15 апреля):"))
        assertTrue(defaultText.contains("1. Алгебра — № 412, 415"))
        assertTrue(defaultText.contains("2. Физика [ЦДЗ] — Тест по оптике"))
        assertFalse(defaultText.contains("История"))
        assertTrue(defaultText.contains("Отправлено из VibeДневник"))

        val withCompleted = StudentToolsHelper.formatHomeworkShareText("15 апреля", items, includeCompleted = true)
        assertTrue(withCompleted.contains("3. ✅ История — Параграф 12"))

        val emptyText = StudentToolsHelper.formatHomeworkShareText("16 апреля", emptyList())
        assertEquals("📚 ДЗ (16 апреля): заданий нет!", emptyText)
    }

    // -------------------------------------------------------------------------
    // 5. PreLessonAlertManager.formatAlertContent
    // -------------------------------------------------------------------------

    @Test
    fun preLessonAlertManager_formatAlertContent_defaultBellOnlyVsExtras() {
        val lesson = LessonScheduleItem(
            subject = "Физика",
            room = "304",
            homework = "Параграф 18, задачи 1–3"
        )

        // Default config: 5-min bell only, body MUST be empty
        val defaultConfig = PreLessonAlertConfig(enabled = true)
        val (defaultTitle, defaultBody) = PreLessonAlertManager.formatAlertContent(
            lesson = lesson,
            config = defaultConfig,
            lastMarks = listOf("5", "4", "5")
        )
        assertEquals("Через 5 мин: Физика", defaultTitle)
        assertEquals("", defaultBody)

        // All extras enabled + custom minutesBefore
        val richConfig = PreLessonAlertConfig(
            enabled = true,
            minutesBefore = 10,
            includeRoom = true,
            includeHomework = true,
            includeLastMarks = true
        )
        val (richTitle, richBody) = PreLessonAlertManager.formatAlertContent(
            lesson = lesson,
            config = richConfig,
            lastMarks = listOf("5", "4", "5", "3")
        )
        assertEquals("Через 10 мин: Физика", richTitle)
        assertTrue(richBody.contains("Каб. 304"))
        assertTrue(richBody.contains("ДЗ: Параграф 18, задачи 1–3"))
        assertTrue(richBody.contains("Последние оценки: 5, 4, 5"))
        assertFalse(richBody.contains("3,")) // limited to 3 marks
    }

    // -------------------------------------------------------------------------
    // 6. OfflineFormulasCatalog.search
    // -------------------------------------------------------------------------

    @Test
    fun offlineFormulasCatalog_search_filtersByQueryAndCategory() {
        val all = OfflineFormulasCatalog.search("")
        assertEquals(OfflineFormulasCatalog.entries.size, all.size)
        assertTrue(all.size >= 20)

        val physicsOnly = OfflineFormulasCatalog.search("", category = "Физика")
        assertTrue(physicsOnly.isNotEmpty())
        assertTrue(physicsOnly.all { it.category == "Физика" })

        val pythagoras = OfflineFormulasCatalog.search("Пифагор")
        assertEquals(1, pythagoras.size)
        assertEquals("Геометрия", pythagoras[0].category)

        // Match by expression / note (case-insensitive)
        val byExpression = OfflineFormulasCatalog.search("mc", category = "Физика")
        assertTrue(byExpression.isEmpty()) // Q = cmΔT
        val byThermal = OfflineFormulasCatalog.search("cmΔT", category = "Физика")
        assertEquals(1, byThermal.size)
        assertEquals("Термодинамика и МКТ", byThermal[0].title)

        // Category mismatch filters out result
        assertTrue(OfflineFormulasCatalog.search("Пифагор", category = "Химия").isEmpty())

        // "Все" behaves like null category
        assertEquals(all.size, OfflineFormulasCatalog.search("", category = "Все").size)
    }

    @Test
    fun testWorkPredictor_buildMaxCheckAiPrompt_combines14DayHomeworksAndMarkWeights() {
        val subjects = listOf(
            SubjectSummary(
                subject = "Алгебра",
                averageMark = 4.6,
                marks = listOf(
                    MarkItem(value = 5, rawValue = "5", weight = 2.0, date = "2026-12-01", controlFormName = "Контрольная работа"),
                    MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-12-08", controlFormName = "Работа на уроке"),
                ),
            )
        )
        val homeworks = listOf(
            HomeworkItem(
                subject = "Алгебра",
                description = "Повторить §14-16, подготовка к контрольной работе",
                rawTargetDate = "2026-12-15",
                isDone = false,
            ),
            HomeworkItem(
                subject = "История",
                description = "Старое задание из прошлого месяца",
                rawTargetDate = "2026-11-10",
                isDone = true,
            ),
            HomeworkItem(
                subject = "Физика",
                description = "Очень далёкое задание через месяц",
                rawTargetDate = "2027-01-20",
                isDone = false,
            ),
        )

        val prompt = TestWorkPredictor.buildMaxCheckAiPrompt(
            subjects = subjects,
            homeworks = homeworks,
            todayIso = "2026-12-12",
        )

        assertTrue(prompt.contains("Дата анализа: 2026-12-12"))
        assertTrue(prompt.contains("Повторить §14-16, подготовка к контрольной работе"))
        assertFalse("Past homework outside 14-day window should be excluded", prompt.contains("Старое задание"))
        assertFalse("Far future homework (>14 days) should be excluded", prompt.contains("Очень далёкое задание"))
        assertTrue(prompt.contains("Алгебра"))
        assertTrue(prompt.contains("5×2.0"))
        assertTrue(prompt.contains("Контрольная работа"))
    }
}

package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.feature.marks.ClassWorkInferenceStatus
import ru.mesh.expressive.feature.marks.ClassWorkMarksInferer
import ru.mesh.expressive.feature.marks.InferenceConfidence
import ru.mesh.expressive.service.CdzBackgroundSolveService
import ru.mesh.expressive.ui.components.VoiceDictationHelper
import ru.mesh.expressive.util.LessonQrPreFetchKind
import ru.mesh.expressive.util.MoskvenokQrScheduleConfig
import ru.mesh.expressive.util.MoskvenokQrScheduleStore
import java.util.Calendar

class V43FeaturesRegressionTest {

    // 3. ClassWorkMarksInferer: Overnight pending, exact 5 / 2 recovery & histogram reconciliation
    @Test
    fun `class work marks inferer reports AWAITING_OVERNIGHT_UPDATE when work is today with 0 deltas`() {
        val ranks = listOf(
            AcademicClassRankItem(personId = "p1", displayName = "Иванов Иван", averageMark = 4.20, isCurrentUser = true),
            AcademicClassRankItem(personId = "p2", displayName = "Петрова Анна", averageMark = 4.00),
        )
        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-14",
            todayIso = "2026-12-14",
            workWeight = 1,
            classHistogram = mapOf(5 to 1, 2 to 1),
            ranksBefore = ranks,
            ranksAfter = ranks,
            dateBefore = "2026-12-14",
            dateAfter = "2026-12-15",
            myMark = 5,
        )
        assertEquals(ClassWorkInferenceStatus.AWAITING_OVERNIGHT_UPDATE, result.status)
        assertEquals(ClassWorkMarksInferer.OVERNIGHT_WAIT_MESSAGE, result.statusMessage)
        assertTrue(result.entries.isEmpty())
    }

    @Test
    fun `class work marks inferer recovers exact 5, 2 via delta and reconciles histogram`() {
        // Student A: 4.20 -> 4.33 (weight 1, nPrev = 5 -> (21 + 5)/6 = 4.333 -> 4.33 => ONLY m = 5 possible -> EXACT)
        // Student B: 4.00 -> 3.67 (weight 1, nPrev = 5 -> (20 + 2)/6 = 3.667 -> 3.67; histogram has {5:1, 4:1, 2:1} so 3 is excluded -> HIGH 2)
        // Student C: 4.00 -> 4.00 (unchanged, remaining histogram has one 4 -> UNCHANGED_APPROX 4)
        // Student D: 3.00 -> 2.83 (weight 1, nPrev = 5 -> (15 + 2)/6 = 2.833 -> 2.83 => ONLY m = 2 possible -> EXACT)
        val before = listOf(
            AcademicClassRankItem(personId = "a", displayName = "Алексеев А.", averageMark = 4.20),
            AcademicClassRankItem(personId = "b", displayName = "Борисов Б.", averageMark = 4.00),
            AcademicClassRankItem(personId = "c", displayName = "Волкова В.", averageMark = 4.00),
            AcademicClassRankItem(personId = "d", displayName = "Громов Г.", averageMark = 3.00),
        )
        val after = listOf(
            AcademicClassRankItem(personId = "a", displayName = "Алексеев А.", averageMark = 4.33),
            AcademicClassRankItem(personId = "b", displayName = "Борисов Б.", averageMark = 3.67),
            AcademicClassRankItem(personId = "c", displayName = "Волкова В.", averageMark = 4.00),
            AcademicClassRankItem(personId = "d", displayName = "Громов Г.", averageMark = 2.83),
        )

        val result = ClassWorkMarksInferer.inferClassMarksForWork(
            workDate = "2026-12-10",
            todayIso = "2026-12-14",
            workWeight = 1,
            classHistogram = mapOf(5 to 1, 4 to 1, 2 to 2),
            ranksBefore = before,
            ranksAfter = after,
            dateBefore = "2026-12-10",
            dateAfter = "2026-12-11",
            myMark = null,
        )

        assertEquals(ClassWorkInferenceStatus.READY, result.status)
        val byId = result.entries.associateBy { it.personId }

        assertEquals(5, byId["a"]?.inferredMark)
        assertEquals(InferenceConfidence.EXACT, byId["a"]?.confidence)

        assertEquals(2, byId["b"]?.inferredMark)
        assertTrue(
            byId["b"]?.confidence == InferenceConfidence.EXACT ||
                byId["b"]?.confidence == InferenceConfidence.HIGH
        )

        assertEquals(4, byId["c"]?.inferredMark)
        assertEquals(InferenceConfidence.UNCHANGED_APPROX, byId["c"]?.confidence)

        assertEquals(2, byId["d"]?.inferredMark)
        assertEquals(InferenceConfidence.EXACT, byId["d"]?.confidence)
    }

    // 4. MoskvenokQrScheduleStore pre-fetch trigger calculation
    @Test
    fun `moskvenok pre-fetch alarm fires minutesBefore ahead of window start and respects weekdays`() {
        val config = MoskvenokQrScheduleConfig(
            autoOpenEnabled = true,
            entryStartMinutes = 7 * 60 + 30, // 07:30
            entryEndMinutes = 9 * 60,
            weekdaysOnly = true,
        )

        // Monday 07:00 -> should fire same day at 07:25 (5 min before 07:30)
        val mondayMorning = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 14, 7, 0, 0) // 2026-12-14 is Monday
            set(Calendar.MILLISECOND, 0)
        }
        val triggerMs = MoskvenokQrScheduleStore.computeNextPreFetchTriggerMillis(
            config = config,
            minutesBefore = 5,
            windowStartMinutes = config.entryStartMinutes,
            now = mondayMorning,
        )
        val triggerCal = Calendar.getInstance().apply { timeInMillis = triggerMs }
        assertEquals(2026, triggerCal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, triggerCal.get(Calendar.MONTH))
        assertEquals(14, triggerCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, triggerCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(25, triggerCal.get(Calendar.MINUTE))
        assertEquals(0, triggerCal.get(Calendar.SECOND))

        // Friday 08:00 (after 07:20 trigger for 10 min lead) -> rolls over weekend to Monday 07:20
        val fridayAfterWindow = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 18, 8, 0, 0) // 2026-12-18 is Friday
            set(Calendar.MILLISECOND, 0)
        }
        val nextWeekTriggerMs = MoskvenokQrScheduleStore.computeNextPreFetchTriggerMillis(
            config = config,
            minutesBefore = 10,
            windowStartMinutes = config.entryStartMinutes,
            now = fridayAfterWindow,
        )
        val nextCal = Calendar.getInstance().apply { timeInMillis = nextWeekTriggerMs }
        assertEquals(Calendar.MONDAY, nextCal.get(Calendar.DAY_OF_WEEK))
        assertEquals(21, nextCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, nextCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(20, nextCal.get(Calendar.MINUTE))
    }

    // 6. Advanced settings persistence & BgCdzWorkItem subject routing helper
    @Test
    fun `v43 advanced settings serialize and normalize cleanly`() {
        val defaults = VibeAdvancedSettings()
        assertTrue("moskvenokLessonPreFetchEnabled should be ON by default", defaults.moskvenokLessonPreFetchEnabled)
        assertEquals(15, defaults.moskvenokBeforeFirstLessonMin)
        assertEquals(15, defaults.moskvenokBeforeLastLessonEndMin)
        assertTrue("moskvenokExcludeExtraLessons should be ON by default", defaults.moskvenokExcludeExtraLessons)

        val original = VibeAdvancedSettings(
            autoClaimStarsEnabled = false,
            moskvenokOfflineGraceMode = false,
            moskvenokPreFetchMinutesBefore = 15,
            moskvenokLessonPreFetchEnabled = false,
            moskvenokBeforeFirstLessonMin = 10,
            moskvenokBeforeLastLessonEndMin = 20,
            moskvenokExcludeExtraLessons = false,
        )
        val json = VibeAdvancedSettingsStore.serialize(original)
        val restored = VibeAdvancedSettingsStore.parse(json)
        assertEquals(false, restored.autoClaimStarsEnabled)
        assertEquals(false, restored.moskvenokOfflineGraceMode)
        assertEquals(15, restored.moskvenokPreFetchMinutesBefore)
        assertEquals(false, restored.moskvenokLessonPreFetchEnabled)
        assertEquals(10, restored.moskvenokBeforeFirstLessonMin)
        assertEquals(20, restored.moskvenokBeforeLastLessonEndMin)
        assertEquals(false, restored.moskvenokExcludeExtraLessons)

        val item = CdzBackgroundSolveService.BgCdzWorkItem(
            title = "Литература — Тест по Пушкину",
            url = "https://uchebnik.mos.ru/exam/test/123",
            subject = "Литература",
        )
        assertEquals("Литература", item.resolvedSubjectHint())
    }

    // 10. Lesson-based Moskvenok QR auto-refresh (before 1st lesson + before last main lesson end, ignoring extra clubs)
    @Test
    fun `moskvenok lesson pre-fetch computes first and last main lesson triggers excluding extra activities`() {
        val todayIso = "2026-12-14"
        val tomorrowIso = "2026-12-15"
        val todayLessons = listOf(
            LessonScheduleItem(
                id = "l1",
                subject = "Алгебра",
                date = todayIso,
                startTime = "08:30",
                endTime = "09:15",
            ),
            LessonScheduleItem(
                id = "l2",
                subject = "Физика",
                date = todayIso,
                startTime = "13:30",
                endTime = "14:15",
            ),
            LessonScheduleItem(
                id = "e1",
                subject = "Робототехника (доп)",
                date = todayIso,
                startTime = "14:30",
                endTime = "15:30",
                source = "AE", // isExtraActivity == true
            ),
        )
        val tomorrowLessons = listOf(
            LessonScheduleItem(
                id = "t1",
                subject = "История",
                date = tomorrowIso,
                startTime = "09:00",
                endTime = "09:45",
            ),
        )

        val morningNowMs = MoskvenokQrScheduleStore.parseLocalDateTimeMs(todayIso, "07:30")!!
        val defaultSettings = VibeAdvancedSettings(
            moskvenokLessonPreFetchEnabled = true,
            moskvenokBeforeFirstLessonMin = 15,
            moskvenokBeforeLastLessonEndMin = 15,
            moskvenokExcludeExtraLessons = true,
        )

        // 1. Exclude extra lessons: 08:15 (before 08:30 Algebra) and 14:00 (15 min before 14:15 Physics end)
        val triggersMain = MoskvenokQrScheduleStore.computeLessonQrPreFetchTriggers(
            todayLessons = todayLessons,
            tomorrowLessons = tomorrowLessons,
            todayIso = todayIso,
            tomorrowIso = tomorrowIso,
            nowMs = morningNowMs,
            settings = defaultSettings,
        )
        assertEquals(2, triggersMain.size)
        assertEquals(LessonQrPreFetchKind.BEFORE_FIRST_LESSON, triggersMain[0].kind)
        assertEquals("08:15", MoskvenokQrScheduleStore.formatEpochHm(triggersMain[0].triggerAtMs))
        assertEquals("Алгебра", triggersMain[0].lessonSubject)
        assertEquals(LessonQrPreFetchKind.BEFORE_LAST_LESSON_END, triggersMain[1].kind)
        assertEquals("14:00", MoskvenokQrScheduleStore.formatEpochHm(triggersMain[1].triggerAtMs))
        assertEquals("Физика", triggersMain[1].lessonSubject)

        // 2. Include extra lessons: last trigger shifts to 15:15 (15 min before 15:30 extra activity end)
        val triggersWithExtra = MoskvenokQrScheduleStore.computeLessonQrPreFetchTriggers(
            todayLessons = todayLessons,
            tomorrowLessons = tomorrowLessons,
            todayIso = todayIso,
            tomorrowIso = tomorrowIso,
            nowMs = morningNowMs,
            settings = defaultSettings.copy(moskvenokExcludeExtraLessons = false),
        )
        assertEquals(2, triggersWithExtra.size)
        assertEquals("15:15", MoskvenokQrScheduleStore.formatEpochHm(triggersWithExtra[1].triggerAtMs))
        assertEquals("Робототехника (доп)", triggersWithExtra[1].lessonSubject)

        // 3. Disabled master toggle -> emptyList
        assertTrue(
            MoskvenokQrScheduleStore.computeLessonQrPreFetchTriggers(
                todayLessons = todayLessons,
                tomorrowLessons = tomorrowLessons,
                todayIso = todayIso,
                tomorrowIso = tomorrowIso,
                nowMs = morningNowMs,
                settings = defaultSettings.copy(moskvenokLessonPreFetchEnabled = false),
            ).isEmpty(),
        )

        // 4. beforeFirst = 0, beforeLastEnd = 15 -> only last lesson trigger remains
        val onlyLastTriggers = MoskvenokQrScheduleStore.computeLessonQrPreFetchTriggers(
            todayLessons = todayLessons,
            tomorrowLessons = tomorrowLessons,
            todayIso = todayIso,
            tomorrowIso = tomorrowIso,
            nowMs = morningNowMs,
            settings = defaultSettings.copy(moskvenokBeforeFirstLessonMin = 0),
        )
        assertEquals(1, onlyLastTriggers.size)
        assertEquals(LessonQrPreFetchKind.BEFORE_LAST_LESSON_END, onlyLastTriggers[0].kind)
        assertEquals("14:00", MoskvenokQrScheduleStore.formatEpochHm(onlyLastTriggers[0].triggerAtMs))

        // 5. After today's triggers have passed (e.g. 16:00) -> rolls over to tomorrow's 1st lesson (08:45)
        val eveningNowMs = MoskvenokQrScheduleStore.parseLocalDateTimeMs(todayIso, "16:00")!!
        val tomorrowTriggers = MoskvenokQrScheduleStore.computeLessonQrPreFetchTriggers(
            todayLessons = todayLessons,
            tomorrowLessons = tomorrowLessons,
            todayIso = todayIso,
            tomorrowIso = tomorrowIso,
            nowMs = eveningNowMs,
            settings = defaultSettings,
        )
        assertTrue(tomorrowTriggers.isNotEmpty())
        assertEquals(LessonQrPreFetchKind.BEFORE_FIRST_LESSON, tomorrowTriggers[0].kind)
        assertEquals(tomorrowIso, MoskvenokQrScheduleStore.formatEpochIsoDate(tomorrowTriggers[0].triggerAtMs))
        assertEquals("08:45", MoskvenokQrScheduleStore.formatEpochHm(tomorrowTriggers[0].triggerAtMs))
        assertEquals("История", tomorrowTriggers[0].lessonSubject)
    }

    // 11. Antigravity VoiceDictationHelper (transcript merge, RMS normalization, timer formatting)
    @Test
    fun `voice dictation helper merges transcripts normalizes RMS and formats duration`() {
        assertEquals("Привет мир", VoiceDictationHelper.mergeTranscript("  Привет  ", " мир "))
        assertEquals("Реши задачу, пожалуйста", VoiceDictationHelper.mergeTranscript("Реши задачу", ", пожалуйста"))
        assertEquals("Физика", VoiceDictationHelper.mergeTranscript("", "  Физика  "))
        assertEquals("Физика", VoiceDictationHelper.mergeTranscript("Физика", "   "))

        assertEquals(0f, VoiceDictationHelper.normalizeRmsToLevel(Float.NaN), 0.0001f)
        assertEquals(0f, VoiceDictationHelper.normalizeRmsToLevel(-10f), 0.0001f)
        assertEquals(0.5f, VoiceDictationHelper.normalizeRmsToLevel(4f), 0.0001f)
        assertEquals(1f, VoiceDictationHelper.normalizeRmsToLevel(18f), 0.0001f)

        assertEquals("00:00", VoiceDictationHelper.formatDuration(-5))
        assertEquals("00:04", VoiceDictationHelper.formatDuration(4))
        assertEquals("02:05", VoiceDictationHelper.formatDuration(125))
    }
}

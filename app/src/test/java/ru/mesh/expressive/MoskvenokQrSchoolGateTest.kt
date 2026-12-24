package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.model.CorePeriodItemDTO
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.PeriodScheduleItemDTO
import ru.mesh.expressive.util.LessonQrPreFetchKind
import ru.mesh.expressive.util.MoskvenokQrScheduleConfig
import ru.mesh.expressive.util.MoskvenokQrScheduleStore
import ru.mesh.expressive.util.MoskvenokQrSchoolGate
import java.util.Calendar

class MoskvenokQrSchoolGateTest {

    private fun settings(
        enabled: Boolean = true,
        beforeFirstMin: Int = 15,
        beforeLastEndMin: Int = 15,
        excludeExtra: Boolean = true,
    ) = VibeAdvancedSettings(
        moskvenokLessonPreFetchEnabled = enabled,
        moskvenokBeforeFirstLessonMin = beforeFirstMin,
        moskvenokBeforeLastLessonEndMin = beforeLastEndMin,
        moskvenokExcludeExtraLessons = excludeExtra,
    )

    private fun epoch(isoDate: String, hhMm: String): Long =
        MoskvenokQrScheduleStore.parseLocalDateTimeMs(isoDate, hhMm)!!

    private fun mainLessonsFor(isoDate: String): List<LessonScheduleItem> = listOf(
        LessonScheduleItem(
            id = "l1",
            subject = "Алгебра",
            date = isoDate,
            startTime = "08:30",
            endTime = "09:15",
        ),
        LessonScheduleItem(
            id = "l2",
            subject = "Физика",
            date = isoDate,
            startTime = "13:30",
            endTime = "14:15",
        ),
    )

    @Test
    fun `allows refresh on regular weekday inside school window`() {
        val day = "2026-10-14" // Wednesday
        val lessons = mainLessonsFor(day)

        // Lead = max(15, 30) = 30 min -> window starts at 08:00, ends at 14:30 (14:15 + 15 min)
        val atWindowStart = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "08:00"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = settings(),
        )
        assertTrue(atWindowStart.allowed)
        assertEquals("ok", atWindowStart.reason)

        val midDay = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "10:15"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = settings(),
        )
        assertTrue(midDay.allowed)

        val atWindowEnd = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "14:30"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = settings(),
        )
        assertTrue(atWindowEnd.allowed)
    }

    @Test
    fun `denies refresh on Saturday and Sunday`() {
        val sat = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch("2026-10-17", "10:00"), // Saturday
            todayLessons = mainLessonsFor("2026-10-17"),
            vacations = emptyList(),
            settings = settings(),
        )
        assertFalse(sat.allowed)
        assertEquals("weekend", sat.reason)

        val sun = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch("2026-10-18", "10:00"), // Sunday
            todayLessons = mainLessonsFor("2026-10-18"),
            vacations = emptyList(),
            settings = settings(),
        )
        assertFalse(sun.allowed)
        assertEquals("weekend", sun.reason)
    }

    @Test
    fun `denies refresh in summer months even on weekday at 10-00`() {
        val summerWeekdays = listOf(
            "2026-06-10", // June (Wednesday)
            "2026-07-15", // July (Wednesday)
            "2026-08-19", // August (Wednesday)
        )
        for (day in summerWeekdays) {
            val decision = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
                nowMs = epoch(day, "10:00"),
                todayLessons = mainLessonsFor(day),
                vacations = emptyList(),
                settings = settings(),
            )
            assertFalse("Expected summer denial for $day", decision.allowed)
            assertEquals("summer", decision.reason)
        }
    }

    @Test
    fun `denies refresh during autumn and spring vacations`() {
        // 1. PeriodScheduleItemDTO with type = "vacation" in October
        val octDay = "2026-10-28" // Wednesday
        val octVacations = listOf(
            PeriodScheduleItemDTO(date = octDay, type = "vacation", title = "Осенние каникулы"),
        )
        val octDecision = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(octDay, "10:00"),
            todayLessons = mainLessonsFor(octDay),
            vacations = octVacations,
            settings = settings(),
        )
        assertFalse(octDecision.allowed)
        assertEquals("vacation", octDecision.reason)

        // 2. PeriodScheduleItemDTO matched by title containing "каникул"
        val marDay = "2026-03-25" // Wednesday
        val marVacationsByTitle = listOf(
            PeriodScheduleItemDTO(date = marDay, type = "workday", title = "Весенние каникулы"),
        )
        val marDecision = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(marDay, "10:00"),
            todayLessons = mainLessonsFor(marDay),
            vacations = marVacationsByTitle,
            settings = settings(),
        )
        assertFalse(marDecision.allowed)
        assertEquals("vacation", marDecision.reason)

        // 3. CorePeriodItemDTO(isVacation = true, beginDate..endDate)
        val coreVacations = listOf(
            CorePeriodItemDTO(
                id = 1L,
                name = "Весенние каникулы",
                beginDate = "2026-03-23",
                endDate = "2026-03-29",
                isVacation = true,
            ),
        )
        val coreDecision = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(marDay, "10:00"),
            todayLessons = mainLessonsFor(marDay),
            vacations = emptyList(),
            settings = settings(),
            corePeriods = coreVacations,
        )
        assertFalse(coreDecision.allowed)
        assertEquals("vacation", coreDecision.reason)
    }

    @Test
    fun `denies refresh outside school hours including early morning and evening`() {
        val day = "2026-10-14" // Wednesday
        val lessons = mainLessonsFor(day) // 08:30 .. 14:15 -> window 08:00 .. 14:30

        val earlyMorning = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "05:30"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = settings(),
        )
        assertFalse(earlyMorning.allowed)
        assertEquals("outside_school_hours", earlyMorning.reason)

        val beforeWindow = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "07:59"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = settings(),
        )
        assertFalse(beforeWindow.allowed)
        assertEquals("outside_school_hours", beforeWindow.reason)

        val afterWindow = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "14:31"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = settings(),
        )
        assertFalse(afterWindow.allowed)
        assertEquals("outside_school_hours", afterWindow.reason)

        val evening = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "18:30"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = settings(),
        )
        assertFalse(evening.allowed)
        assertEquals("outside_school_hours", evening.reason)

        // Earliest cap: even if 1st lesson is at 07:00 and lead is 45 min, window cannot open before 06:30
        val earlyLesson = listOf(
            LessonScheduleItem(id = "e0", subject = "Разговоры", date = day, startTime = "07:00", endTime = "07:45"),
        )
        val before0630 = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "06:25"),
            todayLessons = earlyLesson,
            vacations = emptyList(),
            settings = settings(beforeFirstMin = 45),
        )
        assertFalse(before0630.allowed)
        assertEquals("outside_school_hours", before0630.reason)
    }

    @Test
    fun `uses fallback 07-15 to 16-00 window when schedule is not loaded yet`() {
        val day = "2026-10-14" // Wednesday

        val beforeFallback = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "07:14"),
            todayLessons = emptyList(),
            vacations = emptyList(),
            settings = settings(),
        )
        assertFalse(beforeFallback.allowed)
        assertEquals("outside_school_hours", beforeFallback.reason)

        val insideFallback = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "10:00"),
            todayLessons = emptyList(),
            vacations = emptyList(),
            settings = settings(),
        )
        assertTrue(insideFallback.allowed)

        val afterFallback = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "16:01"),
            todayLessons = emptyList(),
            vacations = emptyList(),
            settings = settings(),
        )
        assertFalse(afterFallback.allowed)
        assertEquals("outside_school_hours", afterFallback.reason)
    }

    @Test
    fun `denies refresh when today has zero main lessons`() {
        val day = "2026-10-14" // Wednesday
        val onlyExtras = listOf(
            LessonScheduleItem(
                id = "ex1",
                subject = "Робототехника",
                date = day,
                startTime = "14:30",
                endTime = "15:30",
                source = "AE",
            ),
            LessonScheduleItem(
                id = "ex2",
                subject = "Секция",
                date = day,
                startTime = "15:45",
                endTime = "16:30",
                source = "CUSTOM_CLUB",
            ),
            LessonScheduleItem(
                id = "ex3",
                subject = "Отменённый урок",
                date = day,
                startTime = "09:00",
                endTime = "09:45",
                isCanceled = true,
            ),
        )

        val decision = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "10:00"),
            todayLessons = onlyExtras,
            vacations = emptyList(),
            settings = settings(excludeExtra = true),
        )
        assertFalse(decision.allowed)
        assertEquals("no_lessons_today", decision.reason)
    }

    @Test
    fun `denies refresh when disabled by user`() {
        val day = "2026-10-14"
        val decision = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(day, "10:00"),
            todayLessons = mainLessonsFor(day),
            vacations = emptyList(),
            settings = settings(enabled = false),
        )
        assertFalse(decision.allowed)
        assertEquals("disabled", decision.reason)
    }

    @Test
    fun `computeLessonQrPreFetchTriggers skips weekends summer and vacations`() {
        // 1. Friday evening -> skips Saturday & Sunday, picks Monday from upcomingLessonsByDate
        val friday = "2026-10-16"
        val saturday = "2026-10-17"
        val monday = "2026-10-19"
        val mondayTriggers = MoskvenokQrScheduleStore.computeLessonQrPreFetchTriggers(
            todayLessons = mainLessonsFor(friday),
            tomorrowLessons = mainLessonsFor(saturday), // even if Saturday has entries, must be skipped
            todayIso = friday,
            tomorrowIso = saturday,
            nowMs = epoch(friday, "18:00"),
            settings = settings(),
            upcomingLessonsByDate = mapOf(monday to mainLessonsFor(monday)),
        )
        assertTrue(mondayTriggers.isNotEmpty())
        assertEquals(monday, MoskvenokQrScheduleStore.formatEpochIsoDate(mondayTriggers[0].triggerAtMs))
        assertEquals(LessonQrPreFetchKind.BEFORE_FIRST_LESSON, mondayTriggers[0].kind)
        assertEquals("08:15", MoskvenokQrScheduleStore.formatEpochHm(mondayTriggers[0].triggerAtMs))

        // 2. Summer weekday -> emptyList (never schedules triggers in June/July/August)
        val julyDay = "2026-07-15"
        val julyNext = "2026-07-16"
        val summerTriggers = MoskvenokQrScheduleStore.computeLessonQrPreFetchTriggers(
            todayLessons = mainLessonsFor(julyDay),
            tomorrowLessons = mainLessonsFor(julyNext),
            todayIso = julyDay,
            tomorrowIso = julyNext,
            nowMs = epoch(julyDay, "07:00"),
            settings = settings(),
        )
        assertTrue(summerTriggers.isEmpty())

        // 3. Vacation weekday -> skips vacation day and schedules for the next school day
        val vacDay = "2026-10-28"
        val afterVac = "2026-10-29"
        val vacTriggers = MoskvenokQrScheduleStore.computeLessonQrPreFetchTriggers(
            todayLessons = mainLessonsFor(vacDay),
            tomorrowLessons = mainLessonsFor(afterVac),
            todayIso = vacDay,
            tomorrowIso = afterVac,
            nowMs = epoch(vacDay, "07:00"),
            settings = settings(),
            vacations = listOf(PeriodScheduleItemDTO(date = vacDay, type = "vacation", title = "Каникулы")),
        )
        assertTrue(vacTriggers.isNotEmpty())
        assertEquals(afterVac, MoskvenokQrScheduleStore.formatEpochIsoDate(vacTriggers[0].triggerAtMs))

        // 4. Legacy computeNextPreFetchTriggerMillis also skips summer months
        val summerMorning = Calendar.getInstance().apply {
            set(2026, Calendar.JULY, 15, 7, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val legacyTriggerMs = MoskvenokQrScheduleStore.computeNextPreFetchTriggerMillis(
            config = MoskvenokQrScheduleConfig(autoOpenEnabled = true, entryStartMinutes = 7 * 60 + 30),
            minutesBefore = 5,
            windowStartMinutes = 7 * 60 + 30,
            now = summerMorning,
        )
        val legacyCal = Calendar.getInstance().apply { timeInMillis = legacyTriggerMs }
        assertEquals(Calendar.SEPTEMBER, legacyCal.get(Calendar.MONTH))
        assertEquals(1, legacyCal.get(Calendar.DAY_OF_MONTH))
    }
}

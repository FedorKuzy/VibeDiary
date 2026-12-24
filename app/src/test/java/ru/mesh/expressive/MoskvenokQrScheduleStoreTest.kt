package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.model.CorePeriodItemDTO
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.PeriodScheduleItemDTO
import ru.mesh.expressive.data.repository.MoskvenokRepository
import ru.mesh.expressive.data.repository.MoskvenokSnapshot
import ru.mesh.expressive.util.LessonQrPreFetchKind
import ru.mesh.expressive.util.MoskvenokQrScheduleConfig
import ru.mesh.expressive.util.MoskvenokQrScheduleStore
import ru.mesh.expressive.util.MoskvenokQrSchoolGate
import ru.mesh.expressive.worker.MoskvenokQrSqueezeWorker

class MoskvenokQrScheduleStoreTest {

    private fun settings(
        enabled: Boolean = true,
        beforeFirstMin: Int = 15,
        beforeLastEndMin: Int = 15,
        excludeExtra: Boolean = true,
        preFetchMinutesBefore: Int = 10,
    ) = VibeAdvancedSettings(
        moskvenokLessonPreFetchEnabled = enabled,
        moskvenokBeforeFirstLessonMin = beforeFirstMin,
        moskvenokBeforeLastLessonEndMin = beforeLastEndMin,
        moskvenokExcludeExtraLessons = excludeExtra,
        moskvenokPreFetchMinutesBefore = preFetchMinutesBefore,
    )

    private fun epoch(isoDate: String, hhMm: String): Long =
        MoskvenokQrScheduleStore.parseLocalDateTimeMs(isoDate, hhMm)!!

    private fun schoolDayWithExtras(isoDate: String): List<LessonScheduleItem> = listOf(
        LessonScheduleItem(
            id = "m1",
            subject = "Алгебра",
            date = isoDate,
            startTime = "08:30",
            endTime = "09:15",
        ),
        LessonScheduleItem(
            id = "m2",
            subject = "Русский язык",
            date = isoDate,
            startTime = "10:25",
            endTime = "11:10",
        ),
        LessonScheduleItem(
            id = "m3",
            subject = "Физика",
            date = isoDate,
            startTime = "13:30",
            endTime = "14:15",
        ),
        LessonScheduleItem(
            id = "ae1",
            subject = "Робототехника",
            date = isoDate,
            startTime = "14:30",
            endTime = "15:30",
            source = "AE",
        ),
        LessonScheduleItem(
            id = "ec1",
            subject = "Шахматы",
            date = isoDate,
            startTime = "15:40",
            endTime = "16:40",
            source = "EC",
        ),
        LessonScheduleItem(
            id = "club1",
            subject = "Секция",
            date = isoDate,
            startTime = "17:00",
            endTime = "18:00",
            source = "CUSTOM_CLUB",
        ),
    )

    @Test
    fun `normal school day chain fires before first lesson, keeps fresh in school, fires before last main lesson end, then rolls to next school day`() {
        val wed = "2026-10-14"
        val thu = "2026-10-15"
        val wedLessons = schoolDayWithExtras(wed)
        val thuLessons = listOf(
            LessonScheduleItem(id = "t1", subject = "История", date = thu, startTime = "09:00", endTime = "09:45"),
            LessonScheduleItem(id = "t2", subject = "Химия", date = thu, startTime = "12:30", endTime = "13:15"),
        )
        val s = settings(beforeFirstMin = 15, beforeLastEndMin = 15, excludeExtra = true)

        // 1. Morning before school (07:30): BEFORE_FIRST_LESSON at 08:15, BEFORE_LAST_LESSON_END at 14:00 (excludes AE/EC/CUSTOM_CLUB)
        val morning = MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = wedLessons,
            tomorrowLessons = thuLessons,
            todayIso = wed,
            tomorrowIso = thu,
            nowMs = epoch(wed, "07:30"),
            settings = s,
        )
        assertEquals(2, morning.size)
        assertEquals(LessonQrPreFetchKind.BEFORE_FIRST_LESSON, morning[0].kind)
        assertEquals("08:15", MoskvenokQrScheduleStore.formatEpochHm(morning[0].triggerAtMs))
        assertEquals(LessonQrPreFetchKind.BEFORE_LAST_LESSON_END, morning[1].kind)
        assertEquals("14:00", MoskvenokQrScheduleStore.formatEpochHm(morning[1].triggerAtMs))
        assertEquals("Физика", morning[1].lessonSubject)

        // 2. During school (10:00) with a 20-min QR fetched at 08:15 (already expired): schedules IN_SCHOOL_REFRESH at 10:15 + BEFORE_LAST_LESSON_END at 14:00
        val midSchool = MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = wedLessons,
            tomorrowLessons = thuLessons,
            todayIso = wed,
            tomorrowIso = thu,
            nowMs = epoch(wed, "10:00"),
            settings = s,
            cachedFetchedAtMs = epoch(wed, "08:15"),
            cachedValidTimeMs = 20 * 60_000L,
        )
        assertEquals(2, midSchool.size)
        assertEquals(LessonQrPreFetchKind.IN_SCHOOL_REFRESH, midSchool[0].kind)
        assertEquals("10:15", MoskvenokQrScheduleStore.formatEpochHm(midSchool[0].triggerAtMs))
        assertEquals(LessonQrPreFetchKind.BEFORE_LAST_LESSON_END, midSchool[1].kind)
        assertEquals("14:00", MoskvenokQrScheduleStore.formatEpochHm(midSchool[1].triggerAtMs))

        // 3. During school (10:00) with a 60-min QR fetched at 09:50 (expires 10:50 -> lead 5m -> 10:45):
        val midSchoolTtl = MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = wedLessons,
            tomorrowLessons = thuLessons,
            todayIso = wed,
            tomorrowIso = thu,
            nowMs = epoch(wed, "10:00"),
            settings = s,
            cachedFetchedAtMs = epoch(wed, "09:50"),
            cachedValidTimeMs = 60 * 60_000L,
        )
        assertEquals(LessonQrPreFetchKind.IN_SCHOOL_REFRESH, midSchoolTtl[0].kind)
        assertEquals("10:45", MoskvenokQrScheduleStore.formatEpochHm(midSchoolTtl[0].triggerAtMs))

        // 4. During school (10:00) with a long 24h QR fetched at 08:15: no redundant IN_SCHOOL_REFRESH, only BEFORE_LAST_LESSON_END at 14:00
        val midSchoolLongTtl = MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = wedLessons,
            tomorrowLessons = thuLessons,
            todayIso = wed,
            tomorrowIso = thu,
            nowMs = epoch(wed, "10:00"),
            settings = s,
            cachedFetchedAtMs = epoch(wed, "08:15"),
            cachedValidTimeMs = 24 * 60 * 60_000L,
        )
        assertEquals(1, midSchoolLongTtl.size)
        assertEquals(LessonQrPreFetchKind.BEFORE_LAST_LESSON_END, midSchoolLongTtl[0].kind)
        assertEquals("14:00", MoskvenokQrScheduleStore.formatEpochHm(midSchoolLongTtl[0].triggerAtMs))

        // 5. After last main lesson trigger (14:01) & after school ends (15:00): rolls over cleanly to Thursday 08:45 (15m before 09:00)
        val afterSchool = MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = wedLessons,
            tomorrowLessons = thuLessons,
            todayIso = wed,
            tomorrowIso = thu,
            nowMs = epoch(wed, "15:00"),
            settings = s,
        )
        assertEquals(2, afterSchool.size)
        assertEquals(thu, MoskvenokQrScheduleStore.formatEpochIsoDate(afterSchool[0].triggerAtMs))
        assertEquals("08:45", MoskvenokQrScheduleStore.formatEpochHm(afterSchool[0].triggerAtMs))
        assertEquals("13:00", MoskvenokQrScheduleStore.formatEpochHm(afterSchool[1].triggerAtMs))
    }

    @Test
    fun `fallback school triggers work when today schedule is uncached on Monday morning but never fire on weekends summer or vacations`() {
        val monday = "2026-10-19"
        val tuesday = "2026-10-20"
        val s = settings(beforeFirstMin = 15, beforeLastEndMin = 15)

        // Monday 07:00 with empty cache -> fallback 08:15 and 14:00 so QR refresh still runs!
        val mondayFallback = MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = emptyList(),
            tomorrowLessons = emptyList(),
            todayIso = monday,
            tomorrowIso = tuesday,
            nowMs = epoch(monday, "07:00"),
            settings = s,
        )
        assertEquals(2, mondayFallback.size)
        assertEquals(monday, MoskvenokQrScheduleStore.formatEpochIsoDate(mondayFallback[0].triggerAtMs))
        assertEquals("08:15", MoskvenokQrScheduleStore.formatEpochHm(mondayFallback[0].triggerAtMs))
        assertEquals("14:00", MoskvenokQrScheduleStore.formatEpochHm(mondayFallback[1].triggerAtMs))

        // Saturday 09:00 with empty cache -> rolls over to Monday 08:15 (skips Sat & Sun)
        val sat = "2026-10-17"
        val sun = "2026-10-18"
        val satFallback = MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = emptyList(),
            tomorrowLessons = emptyList(),
            todayIso = sat,
            tomorrowIso = sun,
            nowMs = epoch(sat, "09:00"),
            settings = s,
        )
        assertTrue(satFallback.isNotEmpty())
        assertEquals(monday, MoskvenokQrScheduleStore.formatEpochIsoDate(satFallback[0].triggerAtMs))

        // July summer weekday with empty cache -> emptyList (zero wakeups in summer)
        val july = "2026-07-15"
        val julyNext = "2026-07-16"
        val summerFallback = MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = emptyList(),
            tomorrowLessons = emptyList(),
            todayIso = july,
            tomorrowIso = julyNext,
            nowMs = epoch(july, "09:00"),
            settings = s,
        )
        assertTrue(summerFallback.isEmpty())

        // Vacation day with empty cache -> skips vacation day to next school day
        val vacDay = "2026-10-28"
        val afterVac = "2026-10-29"
        val vacFallback = MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = emptyList(),
            tomorrowLessons = emptyList(),
            todayIso = vacDay,
            tomorrowIso = afterVac,
            nowMs = epoch(vacDay, "07:30"),
            settings = s,
            vacations = listOf(PeriodScheduleItemDTO(date = vacDay, type = "vacation", title = "Осенние каникулы")),
        )
        assertTrue(vacFallback.isNotEmpty())
        assertEquals(afterVac, MoskvenokQrScheduleStore.formatEpochIsoDate(vacFallback[0].triggerAtMs))
    }

    @Test
    fun `resolveLessonsForDay normalizes dd-MM-yyyy keys and strips stale yesterday lessons`() {
        val today = "2026-10-19"
        val friday = "2026-10-16"
        val staleFridayLessons = listOf(
            LessonScheduleItem(id = "f1", subject = "История", date = friday, startTime = "08:30", endTime = "09:15")
        )
        val ddMmLessons = listOf(
            LessonScheduleItem(id = "m1", subject = "Алгебра", date = "19.10.2026", startTime = "08:30", endTime = "09:15")
        )

        // Stale yesterday fallback is filtered out cleanly
        val resolvedEmpty = MoskvenokQrScheduleStore.resolveLessonsForDay(
            weekMap = emptyMap(),
            fallbackList = staleFridayLessons,
            dayIso = today,
        )
        assertTrue(resolvedEmpty.isEmpty())

        // dd.MM.yyyy key in weekMap is matched to yyyy-MM-dd target
        val resolvedDotKey = MoskvenokQrScheduleStore.resolveLessonsForDay(
            weekMap = mapOf("19.10.2026" to ddMmLessons),
            fallbackList = staleFridayLessons,
            dayIso = today,
        )
        assertEquals(1, resolvedDotKey.size)
        assertEquals("Алгебра", resolvedDotKey[0].subject)
    }

    @Test
    fun `legacy entry and exit intervals are allowed by school gate while still blocking summer and vacations`() {
        val wed = "2026-10-14"
        val lessons = schoolDayWithExtras(wed) // main lessons 08:30..14:15 -> lesson window 08:00..14:30
        val legacyConfig = MoskvenokQrScheduleConfig(
            autoOpenEnabled = true,
            entryStartMinutes = 7 * 60 + 30, // 07:30
            entryEndMinutes = 9 * 60,
            exitWindowEnabled = true,
            exitStartMinutes = 15 * 60, // 15:00 (after club)
            exitEndMinutes = 16 * 60,
            weekdaysOnly = true,
        )
        val s = settings(preFetchMinutesBefore = 10)

        // At 07:20 (10m before 07:30 entry window): denied without legacyConfig, ALLOWED with legacyConfig
        val deniedWithoutLegacy = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(wed, "07:20"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = s,
        )
        assertFalse(deniedWithoutLegacy.allowed)

        val allowedEntry = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(wed, "07:20"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = s,
            legacyScheduleConfig = legacyConfig,
        )
        assertTrue(allowedEntry.allowed)

        // At 14:50 (10m before 15:00 exit window): ALLOWED with legacyConfig
        val allowedExit = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(wed, "14:50"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = s,
            legacyScheduleConfig = legacyConfig,
        )
        assertTrue(allowedExit.allowed)

        // Still DENIED during summer and core-period vacations even with legacyConfig
        val deniedSummer = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch("2026-07-15", "07:25"),
            todayLessons = emptyList(),
            vacations = emptyList(),
            settings = s,
            legacyScheduleConfig = legacyConfig,
        )
        assertFalse(deniedSummer.allowed)
        assertEquals(MoskvenokQrSchoolGate.REASON_SUMMER, deniedSummer.reason)

        val deniedVac = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = epoch(wed, "07:25"),
            todayLessons = lessons,
            vacations = emptyList(),
            settings = s,
            corePeriods = listOf(
                CorePeriodItemDTO(id = 1L, name = "Каникулы", beginDate = "2026-10-12", endDate = "2026-10-18", isVacation = true)
            ),
            legacyScheduleConfig = legacyConfig,
        )
        assertFalse(deniedVac.allowed)
        assertEquals(MoskvenokQrSchoolGate.REASON_VACATION, deniedVac.reason)
    }

    @Test
    fun `isCachedQrFresh never treats expired or about-to-expire QR as fresh`() {
        val now = epoch("2026-10-14", "14:00")

        // Fetched 30s ago with 15 min TTL -> fresh (dedupes overlapping triggers)
        val veryFresh = MoskvenokSnapshot(
            enabled = true,
            barcodePayload = "QR1",
            validTimeMs = 15 * 60_000L,
            fetchedAtMs = now - 30_000L,
            isOfflineFallback = false,
        )
        assertTrue(MoskvenokQrSqueezeWorker.isCachedQrFresh(veryFresh, now))

        // Fetched 6 min ago with 5 min TTL (EXPIRED!) -> NOT fresh
        val expiredShortTtl = MoskvenokSnapshot(
            enabled = true,
            barcodePayload = "QR2",
            validTimeMs = 5 * 60_000L,
            fetchedAtMs = now - 6 * 60_000L,
            isOfflineFallback = false,
        )
        assertFalse(MoskvenokQrSqueezeWorker.isCachedQrFresh(expiredShortTtl, now))

        // Fetched 1 min ago with 90s TTL (only 30s left < half TTL 45s) -> NOT fresh
        val almostExpired = MoskvenokSnapshot(
            enabled = true,
            barcodePayload = "QR3",
            validTimeMs = 90_000L,
            fetchedAtMs = now - 60_000L,
            isOfflineFallback = false,
        )
        assertFalse(MoskvenokQrSqueezeWorker.isCachedQrFresh(almostExpired, now))

        // Offline fallback snapshot -> NOT fresh
        val offlineSnap = veryFresh.copy(isOfflineFallback = true)
        assertFalse(MoskvenokQrSqueezeWorker.isCachedQrFresh(offlineSnap, now))
    }

    @Test
    fun `pickFresherSnapshot immediately adopts newer background-refreshed QR over stale UI state`() {
        val oldUi = MoskvenokSnapshot(
            enabled = true,
            barcodePayload = "OLD_QR",
            validTimeMs = 15 * 60_000L,
            fetchedAtMs = 1_000_000L,
            isOfflineFallback = false,
        )
        val freshBg = MoskvenokSnapshot(
            enabled = true,
            barcodePayload = "NEW_BG_QR",
            validTimeMs = 15 * 60_000L,
            fetchedAtMs = 2_000_000L,
            isOfflineFallback = false,
        )

        val merged = MoskvenokRepository.pickFresherSnapshot(oldUi, freshBg)
        assertEquals("NEW_BG_QR", merged.barcodePayload)
        assertEquals(2_000_000L, merged.fetchedAtMs)

        // Newer UI snapshot is preserved when cache is older
        val newerUi = freshBg.copy(barcodePayload = "NEWEST_UI", fetchedAtMs = 3_000_000L)
        assertEquals("NEWEST_UI", MoskvenokRepository.pickFresherSnapshot(newerUi, freshBg).barcodePayload)

        // Offline fallback UI snapshot is replaced by non-fallback cached snapshot
        val offlineUi = newerUi.copy(isOfflineFallback = true)
        assertEquals("NEW_BG_QR", MoskvenokRepository.pickFresherSnapshot(offlineUi, freshBg).barcodePayload)
    }

    @Test
    fun `in-school refresh returns null when both lesson intervals are disabled or on day with zero main lessons`() {
        val wed = "2026-10-14"
        val lessons = schoolDayWithExtras(wed)
        val bothOff = settings(enabled = true, beforeFirstMin = 0, beforeLastEndMin = 0)

        assertNull(
            MoskvenokQrScheduleStore.computeNextInSchoolRefreshTrigger(
                nowMs = epoch(wed, "10:00"),
                todayLessons = lessons,
                todayIso = wed,
                settings = bothOff,
            )
        )

        val onlyExtras = lessons.filter { it.isExtraActivity || it.source == "CUSTOM_CLUB" }
        assertNull(
            MoskvenokQrScheduleStore.computeNextInSchoolRefreshTrigger(
                nowMs = epoch(wed, "10:00"),
                todayLessons = onlyExtras,
                todayIso = wed,
                settings = settings(excludeExtra = true),
            )
        )

        // When excludeExtra = false, extra lessons count as active school day
        assertNotNull(
            MoskvenokQrScheduleStore.computeNextInSchoolRefreshTrigger(
                nowMs = epoch(wed, "15:00"),
                todayLessons = onlyExtras,
                todayIso = wed,
                settings = settings(excludeExtra = false),
            )
        )
    }
}

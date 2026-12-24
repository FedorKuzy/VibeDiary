package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.model.CorePeriodItemDTO
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.PeriodScheduleItemDTO
import ru.mesh.expressive.data.model.VacationPeriodInfo
import ru.mesh.expressive.service.MoskvenokQrTileService
import ru.mesh.expressive.util.CountdownKind
import ru.mesh.expressive.util.StudentToolsHelper
import ru.mesh.expressive.worker.SchoolBunkerSyncWorker
import java.time.LocalDate
import java.util.Calendar

class V44BunkerAndSchoolDaysTest {

    // -------------------------------------------------------------------------
    // #8 Real school days calculator
    // -------------------------------------------------------------------------

    @Test
    fun `countRemainingSchoolDays subtracts weekends accurately for two weeks`() {
        // 2026-03-02 (Monday) -> 2026-03-16 (Monday) = 14 calendar days, 10 school days
        val today = LocalDate.of(2026, 3, 2)
        val target = LocalDate.of(2026, 3, 16)
        assertEquals(10, StudentToolsHelper.countRemainingSchoolDays(today, target, emptyList()))
    }

    @Test
    fun `countRemainingSchoolDays subtracts weekends and vacation periods`() {
        // 2026-04-01 (Wed) -> 2026-04-20 (Mon) = 19 calendar days
        // Weekdays in [Apr 1, Apr 20): Apr 1,2,3 (3) + Apr 6..10 (5) + Apr 13..17 (5) = 13 weekdays
        // Spring vacation Apr 6..Apr 12 removes 5 weekdays -> 8 school days
        val today = LocalDate.of(2026, 4, 1)
        val target = LocalDate.of(2026, 4, 20)
        val vacations = listOf(
            VacationPeriodInfo(
                title = "Весенние каникулы",
                startDate = "2026-04-06",
                endDate = "2026-04-12",
                daysTotal = 7,
            )
        )
        assertEquals(8, StudentToolsHelper.countRemainingSchoolDays(today, target, vacations))
    }

    @Test
    fun `countRemainingSchoolDays handles edge cases zero and weekend only`() {
        val monday = LocalDate.of(2026, 3, 2)
        assertEquals(0, StudentToolsHelper.countRemainingSchoolDays(monday, monday, emptyList()))
        assertEquals(0, StudentToolsHelper.countRemainingSchoolDays(monday, monday.minusDays(3), emptyList()))

        // Saturday -> Monday has 0 weekdays
        val sat = LocalDate.of(2026, 3, 7)
        val nextMon = LocalDate.of(2026, 3, 9)
        assertEquals(0, StudentToolsHelper.countRemainingSchoolDays(sat, nextMon, emptyList()))
    }

    @Test
    fun `buildCountdowns formats subtitle with calendar and real school days`() {
        // 2026-03-02 (Mon) -> vacation starts 2026-03-16 (Mon): 14 calendar days, 10 school days
        val vacations = listOf(
            VacationPeriodInfo(
                title = "Весенние каникулы",
                startDate = "2026-03-16",
                endDate = "2026-03-22",
                daysTotal = 7,
            )
        )
        val countdowns = StudentToolsHelper.buildCountdowns(
            todayIso = "2026-03-02",
            className = "9А",
            vacations = vacations,
        )

        val vacCountdown = countdowns.first { it.kind == CountdownKind.VACATION }
        assertEquals(14, vacCountdown.daysLeft)
        assertEquals(10, vacCountdown.schoolDaysLeft)
        assertEquals("14 дн. · 10 учебн. дн.", vacCountdown.subtitle)

        val ogeCountdown = countdowns.first { it.kind == CountdownKind.OGE }
        assertTrue(ogeCountdown.subtitle.contains("учебн. дн."))
        assertTrue((ogeCountdown.schoolDaysLeft ?: 0) < ogeCountdown.daysLeft)

        val summerCountdown = countdowns.first { it.kind == CountdownKind.SUMMER }
        assertTrue(summerCountdown.subtitle.contains("учебн. дн."))
        assertTrue((summerCountdown.schoolDaysLeft ?: 0) < summerCountdown.daysLeft)
    }

    // -------------------------------------------------------------------------
    // #1 School Bunker sync worker gate & constants
    // -------------------------------------------------------------------------

    private fun epoch(isoDate: String, hhMm: String): Long {
        val dateParts = isoDate.split("-")
        val timeParts = hhMm.split(":")
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, dateParts[0].toInt())
            set(Calendar.MONTH, dateParts[1].toInt() - 1)
            set(Calendar.DAY_OF_MONTH, dateParts[2].toInt())
            set(Calendar.HOUR_OF_DAY, timeParts[0].toInt())
            set(Calendar.MINUTE, timeParts[1].toInt())
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun sampleLessons(isoDate: String): List<LessonScheduleItem> = listOf(
        LessonScheduleItem(
            id = "b1",
            subject = "Математика",
            date = isoDate,
            startTime = "08:30",
            endTime = "09:15",
        ),
        LessonScheduleItem(
            id = "b2",
            subject = "История",
            date = isoDate,
            startTime = "13:00",
            endTime = "13:45",
        ),
    )

    @Test
    fun `schoolBunkerSyncWorker obeys Mon-Fri non-summer non-vacation school hours gate`() {
        val enabledSettings = VibeAdvancedSettings(moskvenokLessonPreFetchEnabled = true)

        // Regular Wednesday morning 08:05 -> allowed
        val weekdayOk = SchoolBunkerSyncWorker.isSyncAllowed(
            nowMs = epoch("2026-10-14", "08:05"),
            todayLessons = sampleLessons("2026-10-14"),
            vacations = emptyList(),
            settings = enabledSettings,
        )
        assertTrue(weekdayOk.allowed)

        // Saturday -> denied
        val saturdayDenied = SchoolBunkerSyncWorker.isSyncAllowed(
            nowMs = epoch("2026-10-17", "08:30"),
            todayLessons = sampleLessons("2026-10-17"),
            vacations = emptyList(),
            settings = enabledSettings,
        )
        assertFalse(saturdayDenied.allowed)
        assertEquals("weekend", saturdayDenied.reason)

        // July summer weekday -> denied
        val summerDenied = SchoolBunkerSyncWorker.isSyncAllowed(
            nowMs = epoch("2026-07-15", "09:00"),
            todayLessons = sampleLessons("2026-07-15"),
            vacations = emptyList(),
            settings = enabledSettings,
        )
        assertFalse(summerDenied.allowed)
        assertEquals("summer", summerDenied.reason)

        // Vacation weekday -> denied
        val vacDenied = SchoolBunkerSyncWorker.isSyncAllowed(
            nowMs = epoch("2026-10-28", "09:00"),
            todayLessons = sampleLessons("2026-10-28"),
            vacations = listOf(PeriodScheduleItemDTO(date = "2026-10-28", type = "vacation", title = "Осенние каникулы")),
            settings = enabledSettings,
        )
        assertFalse(vacDenied.allowed)
        assertEquals("vacation", vacDenied.reason)

        // Core period vacation -> denied
        val coreVacDenied = SchoolBunkerSyncWorker.isSyncAllowed(
            nowMs = epoch("2026-03-25", "09:00"),
            todayLessons = sampleLessons("2026-03-25"),
            vacations = emptyList(),
            settings = enabledSettings,
            corePeriods = listOf(
                CorePeriodItemDTO(
                    id = 1L,
                    name = "Весенние каникулы",
                    beginDate = "2026-03-23",
                    endDate = "2026-03-29",
                    isVacation = true,
                )
            ),
        )
        assertFalse(coreVacDenied.allowed)
        assertEquals("vacation", coreVacDenied.reason)

        // Evening outside school hours -> denied
        val eveningDenied = SchoolBunkerSyncWorker.isSyncAllowed(
            nowMs = epoch("2026-10-14", "20:00"),
            todayLessons = sampleLessons("2026-10-14"),
            vacations = emptyList(),
            settings = enabledSettings,
        )
        assertFalse(eveningDenied.allowed)
        assertEquals("outside_school_hours", eveningDenied.reason)
    }

    @Test
    fun `worker unique name and QR tile extra constants match contract`() {
        assertEquals("school_bunker_morning_sync", SchoolBunkerSyncWorker.UNIQUE_WORK_NAME)
        assertEquals("from_qr_tile", MoskvenokQrTileService.EXTRA_FROM_QR_TILE)
    }
}

package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.CorePeriodItemDTO
import ru.mesh.expressive.data.model.PeriodScheduleItemDTO
import ru.mesh.expressive.data.repository.academicYearStartDate
import ru.mesh.expressive.data.repository.extractVacationDateRanges
import ru.mesh.expressive.data.repository.planAcademicYearDates
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import java.time.DayOfWeek
import java.time.LocalDate

class RatingBackfillPlanTest {

    @Before
    fun setUp() {
        ClassmateRatingDeltaStore.resetForTests()
    }

    @Test
    fun `academicYearStartDate uses current year from September and previous year before September`() {
        assertEquals(LocalDate.of(2025, 9, 1), academicYearStartDate(LocalDate.of(2025, 9, 1)))
        assertEquals(LocalDate.of(2025, 9, 1), academicYearStartDate(LocalDate.of(2025, 12, 31)))
        assertEquals(LocalDate.of(2025, 9, 1), academicYearStartDate(LocalDate.of(2026, 1, 12)))
        assertEquals(LocalDate.of(2025, 9, 1), academicYearStartDate(LocalDate.of(2026, 8, 31)))
        assertEquals(LocalDate.of(2026, 9, 1), academicYearStartDate(LocalDate.of(2026, 9, 1)))
        assertEquals(LocalDate.of(2026, 9, 1), academicYearStartDate(LocalDate.of(2026, 10, 15)))
    }

    @Test
    fun `planAcademicYearDates starts on September 1 and includes weekends because teachers enter grades on weekends`() {
        // 2025-09-01 (Mon) .. 2025-09-12 (Fri): all 12 calendar days, including 09-06 (Sat) & 09-07 (Sun)
        val dates = planAcademicYearDates(
            today = LocalDate.of(2025, 9, 12),
            vacations = emptyList(),
            alreadyStored = emptySet()
        )

        assertEquals(
            listOf(
                "2025-09-01", "2025-09-02", "2025-09-03", "2025-09-04", "2025-09-05",
                "2025-09-06", "2025-09-07",
                "2025-09-08", "2025-09-09", "2025-09-10", "2025-09-11", "2025-09-12"
            ),
            dates
        )
        assertTrue("2025-09-06" in dates)
        assertTrue("2025-09-07" in dates)
    }

    @Test
    fun `planAcademicYearDates crosses calendar year boundary when today is before September`() {
        val today = LocalDate.of(2026, 1, 12) // Monday
        val winterBreak = LocalDate.of(2025, 12, 29)..LocalDate.of(2026, 1, 11)

        val dates = planAcademicYearDates(
            today = today,
            vacations = listOf(winterBreak),
            alreadyStored = emptySet()
        )

        assertEquals("2025-09-01", dates.first())
        assertEquals("2026-01-12", dates.last())
        assertTrue("2025-12-29" in dates)
        assertTrue("2026-01-05" in dates)
        assertTrue("2026-01-09" in dates)
        assertTrue("2025-12-26" in dates)
        assertTrue("2026-01-12" in dates)
    }

    @Test
    fun `planAcademicYearDates includes vacation days while extractVacationDateRanges still parses them`() {
        val scheduleItems = listOf(
            PeriodScheduleItemDTO(date = "2025-09-02", type = "workday", title = "Учебный день"),
            PeriodScheduleItemDTO(date = "2025-09-03", type = "holiday", title = "Праздничный день"),
            PeriodScheduleItemDTO(date = "2025-09-04", type = "vacation", title = "Каникулы")
        )
        val corePeriods = listOf(
            CorePeriodItemDTO(
                id = 1L,
                name = "Осенние каникулы",
                beginDate = "2025-09-09",
                endDate = "2025-09-10",
                isVacation = true
            ),
            CorePeriodItemDTO(
                id = 2L,
                name = "1 четверть",
                beginDate = "2025-09-01",
                endDate = "2025-10-26",
                isVacation = false
            )
        )

        val vacations = extractVacationDateRanges(
            periodsSchedules = scheduleItems,
            corePeriods = corePeriods
        )
        assertTrue(vacations.isNotEmpty())
        val dates = planAcademicYearDates(
            today = LocalDate.of(2025, 9, 12),
            vacations = vacations,
            alreadyStored = emptySet()
        )

        assertEquals(12, dates.size)
        assertTrue("2025-09-03" in dates)
        assertTrue("2025-09-04" in dates)
        assertTrue("2025-09-09" in dates)
    }

    @Test
    fun `planAcademicYearDates skips already stored past dates but always recalculates today`() {
        val alreadyStored = setOf(
            "2025-09-01",
            "2025-09-02T09:15:00Z", // timestamp format must normalize cleanly
            "2025-09-03",
            "2025-09-05" // today — must NOT be skipped!
        )

        val incremental = planAcademicYearDates(
            today = LocalDate.of(2025, 9, 5),
            vacations = emptyList(),
            alreadyStored = alreadyStored,
            force = false
        )
        assertEquals(listOf("2025-09-04", "2025-09-05"), incremental)

        val forced = planAcademicYearDates(
            today = LocalDate.of(2025, 9, 5),
            vacations = emptyList(),
            alreadyStored = alreadyStored,
            force = true
        )
        assertEquals(
            listOf("2025-09-01", "2025-09-02", "2025-09-03", "2025-09-04", "2025-09-05"),
            forced
        )
    }

    @Test
    fun `planAcademicYearDates handles weekend today by including Saturday and Sunday`() {
        // 2025-09-07 is Sunday
        val dates = planAcademicYearDates(
            today = LocalDate.of(2025, 9, 7),
            vacations = emptyList(),
            alreadyStored = setOf("2025-09-01", "2025-09-02", "2025-09-03", "2025-09-04", "2025-09-05")
        )
        assertEquals(listOf("2025-09-06", "2025-09-07"), dates)
    }

    @Test
    fun `year rating history retains 220+ days, round-trips compact v2 and legacy v1 JSON, and feeds deAnonymizeSubjectMarks`() {
        val start = LocalDate.of(2025, 9, 1)
        val batch = mutableListOf<ru.mesh.expressive.feature.marks.ClassmateRatingSnapshot>()
        val totalDays = 200
        for (i in 0 until totalDays) {
            val dateIso = start.plusDays(i.toLong()).toString()
            val avg = when {
                i < 190 -> 4.33
                i < 198 -> 4.50
                else -> 4.44
            }
            val ranks = listOf(
                AcademicClassRankItem(
                    rankPlace = 2,
                    averageMark = avg,
                    averageMark30 = avg,
                    rankPlace30 = 2,
                    personId = "guid-petrov",
                    displayName = "Петров Пётр",
                    profileId = 501L
                )
            )
            ClassmateRatingDeltaStore.buildSnapshotFromRanks(
                period = RatingDeltaPeriod.YEAR,
                subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                ranks = ranks,
                dateIso = dateIso,
                nowMs = 1_700_000_000_000L + i * 86_400_000L
            )?.let { batch.add(it) }
            ClassmateRatingDeltaStore.buildSnapshotFromRanks(
                period = RatingDeltaPeriod.YEAR,
                subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(77L),
                ranks = ranks,
                dateIso = dateIso,
                nowMs = 1_700_000_000_000L + i * 86_400_000L
            )?.let { batch.add(it) }
        }

        ClassmateRatingDeltaStore.recordSnapshotsBatch(context = null, snapshots = batch)

        val storedOverall = ClassmateRatingDeltaStore.getStoredDates(
            context = null,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL
        )
        assertEquals(totalDays, storedOverall.size)

        val storedBySubj = ClassmateRatingDeltaStore.getStoredDatesBySubject(
            context = null,
            period = RatingDeltaPeriod.YEAR
        )
        assertEquals(totalDays, storedBySubj[ClassmateRatingDeltaStore.subjectKeyFor(77L)]?.size)

        // Compact v2 serialization round-trip
        val all = ClassmateRatingDeltaStore.listAllSnapshots(context = null)
        val compactJson = ClassmateRatingDeltaStore.serializeSnapshots(all)
        assertTrue(compactJson.contains("\"v\":2"))
        val restored = ClassmateRatingDeltaStore.deserializeSnapshots(compactJson)
        assertEquals(all.size, restored.size)
        assertEquals("Петров Пётр", restored.first().entries.first().displayName)

        // Legacy v1 JSON backward compatibility
        val legacyJson = """{"snapshots":[{"dateIso":"2025-09-01","period":"YEAR","subjectKey":"ALL","recordedAtMs":123,"entries":[{"personId":"guid-legacy","displayName":"Сидоров","averageMark":4.75,"rankPlace":1,"isCurrentUser":false,"profileId":99}]}]}"""
        val restoredLegacy = ClassmateRatingDeltaStore.deserializeSnapshots(legacyJson)
        assertEquals(1, restoredLegacy.size)
        assertEquals("2025-09-01", restoredLegacy.first().dateIso)
        assertEquals(4.75, restoredLegacy.first().entries.first().averageMark, 1e-6)

        // Multi-day series -> dated history & direct subject de-anonymization
        val studentKey = ClassmateRatingDeltaStore.studentKey("guid-petrov", 501L, "Петров Пётр")
        val dated = ClassmateRatingDeltaStore.getStudentDatedHistory(
            context = null,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.subjectKeyFor(77L),
            studentKey = studentKey
        )
        assertEquals(totalDays, dated.size)
        assertEquals("2025-09-01", dated.first().dateIso)

        val yearAvgs = ClassmateRatingDeltaStore.getStudentYearAvgHistory(
            context = null,
            subjectId = 77L,
            studentKey = studentKey
        )
        assertEquals(totalDays, yearAvgs.size)

        val deanon = ClassmateRatingDeltaStore.deAnonymizeSubjectForStudent(
            context = null,
            subjectId = 77L,
            studentKey = studentKey,
            period = RatingDeltaPeriod.YEAR,
            userSubjectWeightSum = 10
        )
        assertTrue(deanon.isValid)
        assertEquals(9, deanon.estimatedWeightSum)
        assertEquals(ClassmateRatingDeltaStore.CONFIDENCE_EXACT, deanon.confidence)
    }
}

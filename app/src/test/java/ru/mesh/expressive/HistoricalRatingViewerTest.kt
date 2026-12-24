package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.ui.screens.ArchiveRankPoint
import ru.mesh.expressive.ui.screens.academicYearStartIso
import ru.mesh.expressive.ui.screens.archiveIsoToUtcMillis
import ru.mesh.expressive.ui.screens.archiveUtcMillisToIso
import ru.mesh.expressive.ui.screens.clampArchiveDate
import ru.mesh.expressive.ui.screens.computeArchiveVsCurrentDiff
import ru.mesh.expressive.ui.screens.formatArchiveDateDots
import ru.mesh.expressive.ui.screens.formatArchiveDateRu
import ru.mesh.expressive.ui.screens.groupArchiveDatesByMonth
import ru.mesh.expressive.ui.screens.isEndOfMonthCheckpoint
import ru.mesh.expressive.ui.screens.nextAvailableDate
import ru.mesh.expressive.ui.screens.parseArchiveIsoDate
import ru.mesh.expressive.ui.screens.prevAvailableDate
import ru.mesh.expressive.ui.screens.sortArchiveDatesDescending

class HistoricalRatingViewerTest {

    private val today = "2026-12-24"
    private val dates = setOf("2026-12-17", "2026-11-30", "2026-12-01", "2026-12-24", "2026-12-30", "bad", "2026-11-30")

    @Test
    fun sortDescending_dropsInvalidDuplicatesFutureAndToday() {
        assertEquals(
            listOf("2026-12-17", "2026-12-01", "2026-11-30"),
            sortArchiveDatesDescending(dates, today)
        )
    }

    @Test
    fun prev_fromLiveReturnsNewestStored() {
        assertEquals("2026-12-17", prevAvailableDate(dates, null, today))
    }

    @Test
    fun prev_walksBackAndStopsAtOldest() {
        assertEquals("2026-12-01", prevAvailableDate(dates, "2026-12-17", today))
        assertEquals("2026-11-30", prevAvailableDate(dates, "2026-12-01", today))
        assertNull(prevAvailableDate(dates, "2026-11-30", today))
    }

    @Test
    fun prev_fromArbitraryPickedDate() {
        assertEquals("2026-12-01", prevAvailableDate(dates, "2026-12-10", today))
    }

    @Test
    fun next_walksForwardAndNullMeansBackToToday() {
        assertEquals("2026-12-01", nextAvailableDate(dates, "2026-11-30", today))
        assertEquals("2026-12-17", nextAvailableDate(dates, "2026-12-01", today))
        assertNull(nextAvailableDate(dates, "2026-12-17", today))
    }

    @Test
    fun next_inLiveModeIsNull() {
        assertNull(nextAvailableDate(dates, null, today))
    }

    @Test
    fun emptyStore_noSteps() {
        assertNull(prevAvailableDate(emptySet(), null, today))
        assertNull(nextAvailableDate(emptySet(), "2026-12-01", today))
    }

    @Test
    fun groupByMonth_newestFirstWithRussianTitles() {
        val groups = groupArchiveDatesByMonth(dates, today)
        assertEquals(listOf("2026-12", "2026-11"), groups.map { it.monthKey })
        assertEquals("Декабрь 2026", groups[0].title)
        assertEquals(listOf("2026-12-17", "2026-12-01"), groups[0].dates)
        assertEquals("Ноябрь 2026", groups[1].title)
    }

    @Test
    fun formatting() {
        assertEquals("17 дек 2026", formatArchiveDateRu("2026-12-17"))
        assertEquals("5 мая 2026", formatArchiveDateRu("2026-05-05"))
        assertEquals("17.12.2026", formatArchiveDateDots("2026-12-17"))
        assertEquals("05.09.2026", formatArchiveDateDots("2026-09-05"))
        assertEquals("oops", formatArchiveDateDots("oops"))
    }

    @Test
    fun endOfMonthCheckpoint() {
        val stored = setOf("2026-11-28", "2026-11-30", "2026-10-27", "2026-12-17")
        assertTrue(isEndOfMonthCheckpoint("2026-11-30", stored, today))
        // последний сохранённый день завершившегося месяца
        assertTrue(isEndOfMonthCheckpoint("2026-10-27", stored, today))
        assertFalse(isEndOfMonthCheckpoint("2026-11-28", stored, today))
        // текущий месяц не завершён
        assertFalse(isEndOfMonthCheckpoint("2026-12-17", stored, today))
        assertTrue(isEndOfMonthCheckpoint("2024-02-29", emptySet(), today))
    }

    @Test
    fun clampToAcademicYear() {
        assertEquals("2026-09-01", clampArchiveDate("2026-08-15", "2026-09-01", today))
        assertEquals(today, clampArchiveDate("2027-01-10", "2026-09-01", today))
        assertEquals("2026-10-05", clampArchiveDate("2026-10-05", "2026-09-01", today))
        assertEquals(today, clampArchiveDate("garbage", "2026-09-01", today))
    }

    @Test
    fun academicYearStart() {
        assertEquals("2026-09-01", academicYearStartIso("2026-12-24"))
        assertEquals("2025-09-01", academicYearStartIso("2026-05-10"))
        assertEquals("2026-09-01", academicYearStartIso("2026-09-01"))
    }

    @Test
    fun datePickerMillisRoundTrip() {
        val millis = archiveIsoToUtcMillis("2026-12-17")
        assertNotNull(millis)
        assertEquals("2026-12-17", archiveUtcMillisToIso(millis!!))
        assertEquals("1970-01-01", archiveUtcMillisToIso(0L))
        assertEquals("1969-12-31", archiveUtcMillisToIso(-1L))
        assertNull(archiveIsoToUtcMillis("nope"))
    }

    @Test
    fun parseAcceptsTimestampPrefix() {
        assertNotNull(parseArchiveIsoDate("2026-12-17T10:00:00"))
        assertNull(parseArchiveIsoDate("2026-13-45"))
        assertNull(parseArchiveIsoDate(null))
    }

    @Test
    fun diff_improvedSinceThen() {
        val d = computeArchiveVsCurrentDiff(ArchiveRankPoint(5, 4.50), ArchiveRankPoint(3, 4.62))
        assertNotNull(d)
        assertEquals(2, d!!.rankDelta)
        assertEquals(0.12, d.averageDelta, 1e-9)
        assertEquals("сейчас #3 (+2)", d.rankLabel)
        assertEquals("4.50 → 4.62", d.averageLabel)
    }

    @Test
    fun diff_droppedAndUnchanged() {
        val dropped = computeArchiveVsCurrentDiff(ArchiveRankPoint(2, 4.80), ArchiveRankPoint(4, 4.70))!!
        assertEquals(-2, dropped.rankDelta)
        assertEquals("сейчас #4 (-2)", dropped.rankLabel)
        assertTrue(dropped.averageDelta < 0)
        val same = computeArchiveVsCurrentDiff(ArchiveRankPoint(2, 4.80), ArchiveRankPoint(2, 4.80))!!
        assertEquals("сейчас #2 (=)", same.rankLabel)
    }

    @Test
    fun diff_missingOrInvalidSides() {
        assertNull(computeArchiveVsCurrentDiff(null, ArchiveRankPoint(1, 5.0)))
        assertNull(computeArchiveVsCurrentDiff(ArchiveRankPoint(1, 5.0), null))
        assertNull(computeArchiveVsCurrentDiff(ArchiveRankPoint(1, 0.0), ArchiveRankPoint(1, 5.0)))
        assertNull(computeArchiveVsCurrentDiff(ArchiveRankPoint(1, 4.0), ArchiveRankPoint(1, Double.NaN)))
    }

    @Test
    fun diff_noRankPlaceKeepsAverageComparison() {
        val d = computeArchiveVsCurrentDiff(ArchiveRankPoint(0, 4.0), ArchiveRankPoint(3, 4.2))!!
        assertEquals(0, d.rankDelta)
        assertEquals("4.00 → 4.20", d.averageLabel)
    }
}

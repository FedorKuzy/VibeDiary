package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshotEntry
import ru.mesh.expressive.worker.RatingMicroSnapshotPolicy
import java.time.ZoneId
import java.time.ZonedDateTime

class RatingMicroSnapshotPolicyTest {

    private val moscowZone = ZoneId.of("Europe/Moscow")

    private fun zdt(
        year: Int = 2026,
        month: Int = 10,
        day: Int = 14, // Wednesday
        hour: Int = 12,
        minute: Int = 0,
    ): ZonedDateTime = ZonedDateTime.of(year, month, day, hour, minute, 0, 0, moscowZone)

    private fun entry(key: String, avg: Double, rank: Int = 1) = ClassmateRatingSnapshotEntry(
        personId = key,
        displayName = key,
        averageMark = avg,
        rankPlace = rank,
    )

    @Test
    fun allowedWindow_respectsHoursMonToSatAndExcludesSundayAndSummer() {
        // Wednesday 08:00 and 21:00 are allowed
        assertTrue(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(hour = 8, minute = 0)))
        assertTrue(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(hour = 14, minute = 30)))
        assertTrue(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(hour = 21, minute = 0)))

        // Overnight and outside 08:00..21:00 are blocked
        assertFalse(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(hour = 7, minute = 59)))
        assertFalse(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(hour = 21, minute = 1)))
        assertFalse(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(hour = 2, minute = 30)))

        // Saturday allowed (2026-10-17 is Saturday), Sunday blocked (2026-10-18 is Sunday)
        assertTrue(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(day = 17, hour = 11, minute = 0)))
        assertFalse(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(day = 18, hour = 11, minute = 0)))

        // Summer months (June, July, August) are blocked even on weekdays at noon
        assertFalse(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(month = 6, day = 10, hour = 12)))
        assertFalse(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(month = 7, day = 15, hour = 12)))
        assertFalse(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(month = 8, day = 20, hour = 12)))

        // School months (September, May, December) are allowed
        assertTrue(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(month = 9, day = 2, hour = 12)))
        assertTrue(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(month = 5, day = 14, hour = 12)))
        assertTrue(RatingMicroSnapshotPolicy.isAllowedWindow(zdt(month = 12, day = 24, hour = 12)))
    }

    @Test
    fun canStartBurst_checksWindowPlusDelayAndAntiFraud() {
        assertTrue(RatingMicroSnapshotPolicy.canStartBurst(zdt(hour = 20, minute = 48), isAntiFraudBlocked = false))
        // 20:49 + 12 min = 21:01 -> outside allowed window
        assertFalse(RatingMicroSnapshotPolicy.canStartBurst(zdt(hour = 20, minute = 49), isAntiFraudBlocked = false))
        // Anti-fraud cooldown blocks burst
        assertFalse(RatingMicroSnapshotPolicy.canStartBurst(zdt(hour = 13, minute = 0), isAntiFraudBlocked = true))
    }

    @Test
    fun hasAnyAverageChanged_detectsMeaningfulDeltaOnly() {
        val prev = listOf(entry("s1", 4.25), entry("s2", 4.80))
        val same = listOf(entry("s1", 4.25), entry("s2", 4.80))
        val tinyNoise = listOf(entry("s1", 4.252), entry("s2", 4.80))
        val changed = listOf(entry("s1", 4.30), entry("s2", 4.80))

        assertFalse(RatingMicroSnapshotPolicy.hasAnyAverageChanged(emptyList(), changed))
        assertFalse(RatingMicroSnapshotPolicy.hasAnyAverageChanged(prev, emptyList()))
        assertFalse(RatingMicroSnapshotPolicy.hasAnyAverageChanged(prev, same))
        assertFalse(RatingMicroSnapshotPolicy.hasAnyAverageChanged(prev, tinyNoise))
        assertTrue(RatingMicroSnapshotPolicy.hasAnyAverageChanged(prev, changed))
    }

    @Test
    fun nextDecision_schedulesUpToThreeStepsThenStops() {
        val now = zdt(hour = 14, minute = 0)

        val step1 = RatingMicroSnapshotPolicy.nextDecision(
            burstStep = 1,
            consecutiveNoChange = 0,
            changedThisRun = true,
            now = now,
        )
        assertTrue(step1.shouldScheduleNext)
        assertEquals(2, step1.nextBurstStep)
        assertEquals(0, step1.nextConsecutiveNoChange)
        assertEquals(12L, step1.delayMinutes)
        assertNull(step1.stopReason)

        val step2 = RatingMicroSnapshotPolicy.nextDecision(
            burstStep = 2,
            consecutiveNoChange = 0,
            changedThisRun = true,
            now = now.plusMinutes(12),
        )
        assertTrue(step2.shouldScheduleNext)
        assertEquals(3, step2.nextBurstStep)

        val step3 = RatingMicroSnapshotPolicy.nextDecision(
            burstStep = 3,
            consecutiveNoChange = 0,
            changedThisRun = true,
            now = now.plusMinutes(24),
        )
        assertFalse(step3.shouldScheduleNext)
        assertEquals("burst_completed", step3.stopReason)
    }

    @Test
    fun nextDecision_stopsEarlyAfterTwoConsecutiveNoChangeChecks() {
        val now = zdt(hour = 15, minute = 0)

        // First check with no change -> continues (consecutiveNoChange becomes 1)
        val check1 = RatingMicroSnapshotPolicy.nextDecision(
            burstStep = 1,
            consecutiveNoChange = 0,
            changedThisRun = false,
            now = now,
        )
        assertTrue(check1.shouldScheduleNext)
        assertEquals(2, check1.nextBurstStep)
        assertEquals(1, check1.nextConsecutiveNoChange)

        // Second consecutive check with no change -> stops early!
        val check2 = RatingMicroSnapshotPolicy.nextDecision(
            burstStep = 2,
            consecutiveNoChange = check1.nextConsecutiveNoChange,
            changedThisRun = false,
            now = now.plusMinutes(12),
        )
        assertFalse(check2.shouldScheduleNext)
        assertEquals(2, check2.nextConsecutiveNoChange)
        assertEquals("no_change_2_checks", check2.stopReason)

        // If check 2 DID have a change, counter resets to 0 and schedules step 3
        val check2WithChange = RatingMicroSnapshotPolicy.nextDecision(
            burstStep = 2,
            consecutiveNoChange = check1.nextConsecutiveNoChange,
            changedThisRun = true,
            now = now.plusMinutes(12),
        )
        assertTrue(check2WithChange.shouldScheduleNext)
        assertEquals(3, check2WithChange.nextBurstStep)
        assertEquals(0, check2WithChange.nextConsecutiveNoChange)
    }

    @Test
    fun nextDecision_stopsOnAntiFraudOrOutsideAllowedWindow() {
        val blocked = RatingMicroSnapshotPolicy.nextDecision(
            burstStep = 1,
            consecutiveNoChange = 0,
            changedThisRun = true,
            now = zdt(hour = 15, minute = 0),
            isAntiFraudBlocked = true,
        )
        assertFalse(blocked.shouldScheduleNext)
        assertEquals("antifraud_cooldown", blocked.stopReason)

        val tooLate = RatingMicroSnapshotPolicy.nextDecision(
            burstStep = 1,
            consecutiveNoChange = 0,
            changedThisRun = true,
            now = zdt(hour = 20, minute = 50), // +12m = 21:02 -> outside
            isAntiFraudBlocked = false,
        )
        assertFalse(tooLate.shouldScheduleNext)
        assertEquals("outside_allowed_window", tooLate.stopReason)
    }
}

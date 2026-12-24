package ru.mesh.expressive.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RatingScreenPolicyTest {

    @Test
    fun `classmate diary is hidden before 2027-09-01`() {
        assertFalse(isClassmateDiaryAvailableForCurrentAcademicYear(LocalDate.of(2026, 12, 21)))
        assertFalse(isClassmateDiaryAvailableForCurrentAcademicYear(LocalDate.of(2027, 8, 31)))
    }

    @Test
    fun `classmate diary becomes available on and after 2027-09-01`() {
        assertTrue(isClassmateDiaryAvailableForCurrentAcademicYear(LocalDate.of(2027, 9, 1)))
        assertTrue(isClassmateDiaryAvailableForCurrentAcademicYear(LocalDate.of(2027, 10, 15)))
    }
}

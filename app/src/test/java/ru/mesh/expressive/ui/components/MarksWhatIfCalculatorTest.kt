package ru.mesh.expressive.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.RoundingLimits

class MarksWhatIfCalculatorTest {

    @Test
    fun `weighted average calculation handles mixed weights x1 through x5`() {
        // (5*1 + 4*2 + 3*3 + 5*4 + 2*5) / (1 + 2 + 3 + 4 + 5) = (5 + 8 + 9 + 20 + 10) / 15 = 52 / 15 = 3.4666 -> 3.47
        val state = MarksWhatIfCalculator.createFromRawMarks(
            marks = listOf(5 to 1, 4 to 2, 3 to 3, 5 to 4, 2 to 5),
            subjectName = "Алгебра"
        )
        val result = state.result

        assertEquals(3.47, result.currentAverage, 0.001)
        assertEquals(3.47, result.simulatedAverage, 0.001)
        assertEquals(0.0, result.delta, 0.001)
        assertEquals(3, result.currentFinalGrade)
        assertEquals(3, result.simulatedFinalGrade)
        assertFalse(result.hasChanges)
    }

    @Test
    fun `adding hypothetical marks +5x2 and +4x1 updates average and delta`() {
        // Start: 4x1, 4x2 => 12 / 3 = 4.00
        var state = MarksWhatIfCalculator.createFromRawMarks(
            marks = listOf(4 to 1, 4 to 2),
            subjectName = "Физика"
        )
        // Add +5x2 => (12 + 10) / 5 = 22 / 5 = 4.40
        state = MarksWhatIfCalculator.addHypotheticalMark(state, value = 5, weight = 2)
        assertEquals(4.00, state.result.currentAverage, 0.001)
        assertEquals(4.40, state.result.simulatedAverage, 0.001)
        assertEquals(0.40, state.result.delta, 0.001)
        assertEquals(1, state.result.addedCount)
        assertTrue(state.result.hasChanges)

        // Add +4x1 => (22 + 4) / 6 = 26 / 6 = 4.3333 -> 4.33
        state = MarksWhatIfCalculator.addHypotheticalMark(state, value = 4, weight = 1)
        assertEquals(4.33, state.result.simulatedAverage, 0.001)
        assertEquals(0.33, state.result.delta, 0.001)
        assertEquals(2, state.result.addedCount)

        // Reset restores original marks
        val resetState = MarksWhatIfCalculator.reset(state)
        assertEquals(4.00, resetState.result.simulatedAverage, 0.001)
        assertEquals(0.0, resetState.result.delta, 0.001)
        assertEquals(0, resetState.result.addedCount)
        assertFalse(resetState.result.hasChanges)
    }

    @Test
    fun `fixing existing 2x2 to 5x2 and excluding then restoring a real mark`() {
        // Start: 5x1, 2x2, 4x1 => (5 + 4 + 4) / 4 = 13 / 4 = 3.25
        var state = MarksWhatIfCalculator.createFromRawMarks(
            marks = listOf(5 to 1, 2 to 2, 4 to 1),
            subjectName = "Химия"
        )
        assertEquals(3.25, state.result.currentAverage, 0.001)
        assertEquals(3, state.result.currentFinalGrade)

        val twoMarkId = state.marks[1].id

        // Fix 2x2 -> 5x2 => (5 + 10 + 4) / 4 = 19 / 4 = 4.75 (grade 5)
        state = MarksWhatIfCalculator.editMark(state, markId = twoMarkId, newValue = 5, newWeight = 2)
        assertEquals(4.75, state.result.simulatedAverage, 0.001)
        assertEquals(1.50, state.result.delta, 0.001)
        assertEquals(5, state.result.simulatedFinalGrade)
        assertEquals(1, state.result.editedCount)
        assertTrue(state.marks[1].isEdited)

        // Exclude that real mark => active marks: 5x1, 4x1 => 9 / 2 = 4.50 (grade 5)
        state = MarksWhatIfCalculator.toggleExcludeMark(state, markId = twoMarkId)
        assertTrue(state.marks[1].isExcluded)
        assertEquals(4.50, state.result.simulatedAverage, 0.001)
        assertEquals(1, state.result.excludedCount)
        assertEquals(0, state.result.editedCount)

        // Restore that real mark => back to original 2x2 => 3.25
        state = MarksWhatIfCalculator.restoreMark(state, markId = twoMarkId)
        assertFalse(state.marks[1].isExcluded)
        assertFalse(state.marks[1].isEdited)
        assertEquals(3.25, state.result.simulatedAverage, 0.001)
        assertFalse(state.result.hasChanges)
    }

    @Test
    fun `final grade boundary rounding respects 4_49 to 4 and 4_50 to 5`() {
        val standardLimits = RoundingLimits(two = 0.0, three = 2.50, four = 3.50, five = 4.50)

        assertEquals(4, MarksWhatIfCalculator.resolveFinalGrade(4.49, standardLimits))
        assertEquals(5, MarksWhatIfCalculator.resolveFinalGrade(4.50, standardLimits))
        assertEquals(3, MarksWhatIfCalculator.resolveFinalGrade(3.49, standardLimits))
        assertEquals(4, MarksWhatIfCalculator.resolveFinalGrade(3.50, standardLimits))
        assertEquals(2, MarksWhatIfCalculator.resolveFinalGrade(2.49, standardLimits))
        assertEquals(3, MarksWhatIfCalculator.resolveFinalGrade(2.50, standardLimits))
        assertEquals(0, MarksWhatIfCalculator.resolveFinalGrade(0.0, standardLimits))

        // Custom school threshold (e.g. MESH 4.60)
        val meshLimits = RoundingLimits(two = 0.0, three = 2.60, four = 3.60, five = 4.60)
        assertEquals(4, MarksWhatIfCalculator.resolveFinalGrade(4.59, meshLimits))
        assertEquals(5, MarksWhatIfCalculator.resolveFinalGrade(4.60, meshLimits))
    }

    @Test
    fun `simulated class rank updates when classmate averages are provided`() {
        // 7 classmates: 4.90, 4.80, 4.70, 4.55, 4.40, 4.30, 3.90
        val classmates = listOf(4.90, 4.80, 4.70, 4.55, 4.40, 4.30, 3.90)
        // Student starts with 4x1, 4x1 => 4.00 -> 6 students strictly above => rank #7 of 8
        var state = MarksWhatIfCalculator.createFromRawMarks(
            marks = listOf(4 to 1, 4 to 1),
            subjectName = "Информатика",
            classmateAverages = classmates
        )

        val initialRank = state.result.rankSimulation
        assertNotNull(initialRank)
        assertEquals(7, initialRank!!.currentRank)
        assertEquals(7, initialRank.simulatedRank)
        assertEquals(8, initialRank.totalStudents)
        assertEquals(0, initialRank.rankDelta)

        // Add +5x3 => (4 + 4 + 15) / 5 = 23 / 5 = 4.60 -> 3 students strictly above (4.90, 4.80, 4.70) => rank #4!
        state = MarksWhatIfCalculator.addHypotheticalMark(state, value = 5, weight = 3)
        val updatedRank = state.result.rankSimulation
        assertNotNull(updatedRank)
        assertEquals(4.60, state.result.simulatedAverage, 0.001)
        assertEquals(7, updatedRank!!.currentRank)
        assertEquals(4, updatedRank.simulatedRank)
        assertEquals(3, updatedRank.rankDelta)

        // Without classmate averages, rankSimulation is gracefully null
        val noClassmates = MarksWhatIfCalculator.createFromRawMarks(
            marks = listOf(4 to 1, 5 to 1),
            classmateAverages = emptyList()
        )
        assertNull(noClassmates.result.rankSimulation)
    }
}

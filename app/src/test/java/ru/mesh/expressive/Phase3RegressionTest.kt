package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.mesh.expressive.ui.components.CdzAnswerParser
import ru.mesh.expressive.util.cdzPerTaskTotalSeconds

class Phase3RegressionTest {
    @Test fun russianLetterTokens() {
        assertEquals(0, CdzAnswerParser.letterToIndex("\u0430"))
        assertEquals(1, CdzAnswerParser.letterToIndex("\u0431"))
        assertEquals(2, CdzAnswerParser.letterToIndex("\u0432"))
        assertEquals(3, CdzAnswerParser.letterToIndex("\u0433"))
        assertEquals(4, CdzAnswerParser.letterToIndex("\u0434"))
        assertEquals(5, CdzAnswerParser.letterToIndex("\u0435"))
        assertEquals(18, CdzAnswerParser.letterToIndex("\u0443"))
        assertEquals(2, CdzAnswerParser.letterToIndex("\u0412)"))
        assertEquals(-1, CdzAnswerParser.letterToIndex("1"))
    }

    @Test fun perTaskTimerTotal() {
        assertEquals(300L, cdzPerTaskTotalSeconds(30, 10))
        assertEquals(15L, cdzPerTaskTotalSeconds(15, 1))
        assertEquals(1L, cdzPerTaskTotalSeconds(0, 0))
        assertEquals(3_600_000L * 3, cdzPerTaskTotalSeconds(3_600_000, 3))
    }
}
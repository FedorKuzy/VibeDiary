package ru.mesh.expressive.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CdzAnswerAutofillTest {

    @Test
    fun `parses numbered plain text answers with single, multiple, and matching formats`() {
        val raw = """
            1) a
            2) b, c
            3) 1-b, 2-a
            4. 42.5
            Задание 5: фотосинтез
        """.trimIndent()

        val parsed = CdzAnswerParser.parseAnswers(raw)
        assertEquals(5, parsed.size)
        assertEquals("1", parsed[0].taskNumber)
        assertEquals(listOf("a"), parsed[0].values)

        assertEquals("2", parsed[1].taskNumber)
        assertEquals(listOf("b", "c"), parsed[1].values)

        assertEquals("3", parsed[2].taskNumber)
        assertEquals(listOf("1" to "b", "2" to "a"), parsed[2].pairs)

        assertEquals("4", parsed[3].taskNumber)
        assertEquals(listOf("42.5"), parsed[3].values)

        assertEquals("5", parsed[4].taskNumber)
        assertEquals(listOf("фотосинтез"), parsed[4].values)
    }

    @Test
    fun `parses json array and object answer formats`() {
        val json = """{"answers":{"1":"a","2":["b","d"],"3":"120"}}"""
        val parsed = CdzAnswerParser.parseAnswers(json)
        assertEquals(3, parsed.size)
        assertEquals("1", parsed[0].taskNumber)
        assertEquals(listOf("a"), parsed[0].values)
        assertEquals(listOf("b", "d"), parsed[1].values)
        assertEquals(listOf("120"), parsed[2].values)
    }

    @Test
    fun `formatTimerDuration formats mm ss cleanly`() {
        assertEquals("05:00", formatTimerDuration(300))
        assertEquals("00:09", formatTimerDuration(9))
        assertEquals("00:00", formatTimerDuration(-5))
    }

    @Test
    fun `buildCdzAutofillJs and buildCdzAutoFinishJs embed nonce safely`() {
        val answers = CdzAnswerParser.parseAnswers("1) a")
        val fillJs = buildCdzAutofillJs("nonce-123", answers)
        val finishJs = buildCdzAutoFinishJs("nonce-456")
        assertTrue(fillJs.contains("nonce-123"))
        assertTrue(fillJs.contains("onAutofillCompleted"))
        assertTrue(fillJs.contains("selectDropdownValue"))
        assertTrue(finishJs.contains("nonce-456"))
        assertTrue(finishJs.contains("onAutoFinishResult"))
    }

    @Test
    fun `final summary block overrides earlier reasoning numbers for same task number`() {
        val raw = """
            1) Сначала найдем дискриминант = 16
            2) Проверим корень = 4
            Итог:
            1) b
            2) 42
        """.trimIndent()

        val parsed = CdzAnswerParser.parseAnswers(raw)
        assertEquals(2, parsed.size)
        assertEquals(listOf("b"), parsed[0].values)
        assertEquals(listOf("42"), parsed[1].values)
    }

    @Test
    fun `extracts monospace block and cleans markdown and latex noise`() {
        val geminiCopy = """
            Конечно! Вот решение:
            1) Здесь обсуждается вариант **c**.
            ```text
            - **1)** а
            * **2)** $42$
            3) слово1; слово2
            ```
            Удачи!
        """.trimIndent()

        val parsed = CdzAnswerParser.parseAnswers(geminiCopy)
        assertEquals(3, parsed.size)
        assertEquals(listOf("а"), parsed[0].values)
        assertEquals(listOf("42"), parsed[1].values)
        assertEquals(listOf("слово1", "слово2"), parsed[2].values)
    }

    @Test
    fun `buildCdzAutofillJs includes react tracker captured option mapping and pagination traversal`() {
        val answers = CdzAnswerParser.parseAnswers(
            """
            1) а
            2) 1-б, 2-а
            3) 42
            """.trimIndent()
        )
        val fillJs = buildCdzAutofillJs("nonce-paginated", answers)
        assertTrue(fillJs.contains("_valueTracker"))
        assertTrue(fillJs.contains("extractCapturedTaskMap"))
        assertTrue(fillJs.contains("dedupTaskElements"))
        assertTrue(fillJs.contains("findStepNavMap"))
        assertTrue(fillJs.contains("isPaginatedSingleView"))
        assertTrue(fillJs.contains("tryWordBankOrGapFill"))
        assertTrue(fillJs.contains("nonce-paginated"))
        assertTrue(fillJs.contains("onAutofillCompleted"))
    }

    @Test
    fun `buildCdzAutofillJs respects confirmAnswers flag defaulting to true`() {
        val answers = CdzAnswerParser.parseAnswers("1) а")
        val confirmOnJs = buildCdzAutofillJs("nonce-confirm-on", answers)
        val confirmOffJs = buildCdzAutofillJs("nonce-confirm-off", answers, confirmAnswers = false)

        assertTrue(confirmOnJs.contains("CONFIRM_ANSWERS = true"))
        assertTrue(confirmOnJs.contains("findPerTaskConfirmButton"))
        assertTrue(confirmOnJs.contains("maybeConfirmTaskAndContinue"))
        assertTrue(confirmOffJs.contains("CONFIRM_ANSWERS = false"))
    }

    @Test
    fun `buildCdzAutoFinishJs includes multi-step modal confirmation polling across frames`() {
        val finishJs = buildCdzAutoFinishJs("nonce-finish-3step")
        assertTrue(finishJs.contains("nonce-finish-3step"))
        assertTrue(finishJs.contains("collectAllDocs"))
        assertTrue(finishJs.contains("getModalContextSignature"))
        assertTrue(finishJs.contains("confirmKeywords"))
        assertTrue(finishJs.contains("clicksDone >= 3"))
        assertTrue(finishJs.contains("onAutoFinishResult"))
    }

    @Test
    fun `cleanCdzPromptNoise removes loading and chrome noise while preserving question prose`() {
        val noisy = """
            Загрузка
            Загрузка...
            Загрузка... Найдите площадь треугольника со сторонами 3, 4 и 5.
            Идёт загрузка...
            Ответить
            Завершить тест
        """.trimIndent()
        val cleaned = cleanCdzPromptNoise(noisy)
        assertFalse(cleaned.contains("Загрузка"))
        assertFalse(cleaned.contains("Ответить"))
        assertFalse(cleaned.contains("Завершить"))
        assertTrue(cleaned.contains("Найдите площадь треугольника со сторонами 3, 4 и 5."))
    }

    @Test
    fun `buildCdzSystemStyleJs generates style injection when enabled and cleanup when disabled`() {
        val enabledJs = buildCdzSystemStyleJs(
            enabled = true,
            isDarkTheme = true,
            bgHex = "#111318",
            surfaceHex = "#1A1C22",
            surfaceVariantHex = "#24262E",
            primaryHex = "#AEC6FF",
            onPrimaryHex = "#102F60",
            onSurfaceHex = "#E2E2E9",
            onSurfaceVariantHex = "#C4C6D0",
            outlineHex = "#44474F"
        )
        assertTrue(enabledJs.contains("vibe-cdz-system-style"))
        assertTrue(enabledJs.contains("#111318"))
        assertTrue(enabledJs.contains("invert(0.92)"))

        val disabledJs = buildCdzSystemStyleJs(
            enabled = false,
            isDarkTheme = true,
            bgHex = "#111318",
            surfaceHex = "#1A1C22",
            surfaceVariantHex = "#24262E",
            primaryHex = "#AEC6FF",
            onPrimaryHex = "#102F60",
            onSurfaceHex = "#E2E2E9",
            onSurfaceVariantHex = "#C4C6D0",
            outlineHex = "#44474F"
        )
        assertTrue(disabledJs.contains("__meshSystemStyleCss = null"))
        assertTrue(disabledJs.contains("removeAttribute('data-vibe-system-style')"))
    }
}

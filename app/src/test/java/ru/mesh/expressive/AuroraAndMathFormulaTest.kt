package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.ui.components.AiModelCatalog
import ru.mesh.expressive.ui.components.AiModelCategory
import ru.mesh.expressive.ui.components.computeAuroraCascadeDelayMs
import ru.mesh.expressive.ui.components.containsLatexMath
import ru.mesh.expressive.ui.components.formatLatexToUnicodeRich
import ru.mesh.expressive.ui.components.parseOdometerNumericValue

class AuroraAndMathFormulaTest {

    // -------------------------------------------------------------------------
    // NativeMathFormulaText / formatLatexToUnicodeRich
    // -------------------------------------------------------------------------

    @Test
    fun `formatLatexToUnicodeRich converts standard fractions to vulgar Unicode fractions`() {
        assertEquals("½", formatLatexToUnicodeRich("\\frac{1}{2}"))
        assertEquals("⅓", formatLatexToUnicodeRich("\\frac{1}{3}"))
        assertEquals("¼", formatLatexToUnicodeRich("\\frac{1}{4}"))
        assertEquals("¾", formatLatexToUnicodeRich("\\frac{3}{4}"))
        assertEquals("Ответ: ½ + ¼ = ¾", formatLatexToUnicodeRich("Ответ: \$\\frac{1}{2} + \\frac{1}{4} = \\frac{3}{4}\$"))
    }

    @Test
    fun `formatLatexToUnicodeRich converts general and nested fractions cleanly`() {
        assertEquals("(x+1)/(x-1)", formatLatexToUnicodeRich("\\frac{x+1}{x-1}"))
        assertEquals("a/b", formatLatexToUnicodeRich("\\dfrac{a}{b}"))
        assertEquals("(a+b)/2", formatLatexToUnicodeRich("\\(\\frac{a+b}{2}\\)"))
    }

    @Test
    fun `formatLatexToUnicodeRich converts roots including nth roots`() {
        assertEquals("√(x)", formatLatexToUnicodeRich("\\sqrt{x}"))
        assertEquals("√(a² + b²)", formatLatexToUnicodeRich("\$\\sqrt{a^2 + b^2}\$"))
        assertEquals("³√(27) = 3", formatLatexToUnicodeRich("\$\\sqrt[3]{27} = 3\$"))
    }

    @Test
    fun `formatLatexToUnicodeRich converts superscripts and subscripts`() {
        assertEquals("x² + y² = r²", formatLatexToUnicodeRich("\$x^2 + y^2 = r^2\$"))
        assertEquals("x²", formatLatexToUnicodeRich("x^2"))
        assertEquals("xⁿ⁺¹", formatLatexToUnicodeRich("x^{n+1}"))
        assertEquals("H₂O", formatLatexToUnicodeRich("H_2O"))
        assertEquals("H₂O", formatLatexToUnicodeRich("\$H_2O\$"))
        assertEquals("aₙ = a₁ + d · (n - 1)", formatLatexToUnicodeRich("\$a_{n} = a_{1} + d \\cdot (n - 1)\$"))
    }

    @Test
    fun `formatLatexToUnicodeRich converts Greek letters and math operators`() {
        val rendered = formatLatexToUnicodeRich(
            "\$\\alpha + \\beta = \\pi, \\Delta x \\le \\infty, a \\neq b, x \\approx 3.14, \\pm 2 \\times 5 \\rightarrow \\sum \\int\$"
        )
        assertTrue(rendered.contains("α"))
        assertTrue(rendered.contains("β"))
        assertTrue(rendered.contains("π"))
        assertTrue(rendered.contains("Δ"))
        assertTrue(rendered.contains("≤"))
        assertTrue(rendered.contains("∞"))
        assertTrue(rendered.contains("≠"))
        assertTrue(rendered.contains("≈"))
        assertTrue(rendered.contains("±"))
        assertTrue(rendered.contains("×"))
        assertTrue(rendered.contains("→"))
        assertTrue(rendered.contains("∑"))
        assertTrue(rendered.contains("∫"))
    }

    @Test
    fun `formatLatexToUnicodeRich leaves normal Russian text untouched`() {
        val plain = "Решите задачу на странице 42 и запишите ответ."
        assertFalse(containsLatexMath(plain))
        assertEquals(plain, formatLatexToUnicodeRich(plain))

        val singleDollar = "Билет в музей стоит 100\$ на группу."
        assertFalse(containsLatexMath(singleDollar))
        assertEquals(singleDollar, formatLatexToUnicodeRich(singleDollar))
    }

    @Test
    fun `containsLatexMath detects inline delimiters and commands accurately`() {
        assertTrue(containsLatexMath("Найдите \$x^2 + 1\$"))
        assertTrue(containsLatexMath("Формула \\(E = mc^2\\) известна всем"))
        assertTrue(containsLatexMath("\\frac{a}{b}"))
        assertTrue(containsLatexMath("\\sqrt{16}"))
        assertTrue(containsLatexMath("a_{n+1}"))
        assertFalse(containsLatexMath(""))
        assertFalse(containsLatexMath("Обычный текст с числами 2 + 2 = 4"))
    }

    // -------------------------------------------------------------------------
    // AuroraMotionComponents helpers
    // -------------------------------------------------------------------------

    @Test
    fun `computeAuroraCascadeDelayMs staggers by 35ms capped at maxStaggerIndex and respects springEnabled`() {
        assertEquals(0L, computeAuroraCascadeDelayMs(index = 0))
        assertEquals(35L, computeAuroraCascadeDelayMs(index = 1))
        assertEquals(140L, computeAuroraCascadeDelayMs(index = 4))
        assertEquals(280L, computeAuroraCascadeDelayMs(index = 8, maxStaggerIndex = 8))
        assertEquals(280L, computeAuroraCascadeDelayMs(index = 25, maxStaggerIndex = 8))
        assertEquals(0L, computeAuroraCascadeDelayMs(index = 5, springEnabled = false))
    }

    @Test
    fun `parseOdometerNumericValue parses decimal scores cleanly`() {
        assertEquals(4.85, parseOdometerNumericValue("4.85")!!, 0.0001)
        assertEquals(4.72, parseOdometerNumericValue("4,72")!!, 0.0001)
        assertNull(parseOdometerNumericValue("—"))
        assertNull(parseOdometerNumericValue(""))
    }

    // -------------------------------------------------------------------------
    // AiModelCatalog search / filter / URL helpers
    // -------------------------------------------------------------------------

    @Test
    fun `AiModelCatalog includes all required curated models with valid OpenRouter URLs`() {
        val requiredIds = listOf(
            "openrouter/free",
            "deepseek/deepseek-r1:free",
            "deepseek/deepseek-chat-v3-0324:free",
            "qwen/qwen3-235b-a22b:free",
            "meta-llama/llama-4-maverick:free",
            "google/gemini-2.5-flash",
            "google/gemini-2.5-pro",
            "anthropic/claude-sonnet-4",
            "openai/gpt-4.1",
        )
        val presentIds = AiModelCatalog.models.map { it.id }.toSet()
        requiredIds.forEach { id ->
            assertTrue("Expected curated model $id", id in presentIds)
            assertEquals("https://openrouter.ai/$id", AiModelCatalog.openRouterUrl(id))
        }
    }

    @Test
    fun `AiModelCatalog filterModels filters by category and search query`() {
        val freeModels = AiModelCatalog.filterModels(category = AiModelCategory.FREE)
        assertTrue(freeModels.isNotEmpty())
        assertTrue(freeModels.all { it.isFree })

        val mathModels = AiModelCatalog.filterModels(category = AiModelCategory.MATH)
        assertTrue(mathModels.any { it.id == "deepseek/deepseek-r1:free" })
        assertTrue(mathModels.all { m -> m.tags.any { it == "Математика" } })

        val deepSeekQuery = AiModelCatalog.filterModels(query = "deepseek")
        assertEquals(2, deepSeekQuery.size)
        assertTrue(deepSeekQuery.all { it.provider == "DeepSeek" })

        val millionContext = AiModelCatalog.filterModels(query = "1M")
        assertTrue(millionContext.any { it.id == "google/gemini-2.5-flash" })
        assertTrue(millionContext.any { it.id == "meta-llama/llama-4-maverick:free" })
    }

    @Test
    fun `AiModelCatalog filterModels supports favorites category and sorts favorites first`() {
        val favs = setOf("anthropic/claude-sonnet-4", "qwen/qwen3-235b-a22b:free")

        val onlyFavorites = AiModelCatalog.filterModels(
            category = AiModelCategory.FAVORITES,
            favoriteIds = favs,
        )
        assertEquals(2, onlyFavorites.size)
        assertTrue(onlyFavorites.all { it.id in favs })

        val allSorted = AiModelCatalog.filterModels(
            category = AiModelCategory.ALL,
            favoriteIds = favs,
        )
        assertNotNull(allSorted.firstOrNull())
        assertTrue(allSorted[0].id in favs)
        assertTrue(allSorted[1].id in favs)
    }
}

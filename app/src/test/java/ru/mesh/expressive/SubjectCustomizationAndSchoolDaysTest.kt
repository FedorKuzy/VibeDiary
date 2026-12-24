package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.mesh.expressive.data.local.SubjectCustomizationState
import ru.mesh.expressive.data.local.SubjectCustomizationStore
import ru.mesh.expressive.data.local.SubjectIconCatalog
import ru.mesh.expressive.data.local.SubjectIconCategory
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.MealTransaction
import ru.mesh.expressive.data.model.MealTransactionItem
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.data.model.VacationPeriodInfo
import java.time.LocalDate

class SubjectCustomizationAndSchoolDaysTest {

    @Before
    fun setUp() {
        SubjectCustomizationStore.resetAll(null)
    }

    @Test
    fun `formatDisplayName formats emoji, custom name, and original name combinations`() {
        val state = SubjectCustomizationState(
            customNames = mapOf(
                "алгебра и начала анализа" to "Алгебра",
                "информатика" to "Инфа"
            ),
            customEmojis = mapOf(
                "алгебра и начала анализа" to "📐",
                "физика" to "⚡"
            )
        )

        // Emoji + custom name
        assertEquals(
            "📐 Алгебра",
            SubjectCustomizationStore.formatDisplayName("Алгебра и начала анализа", state)
        )
        // Case-insensitive & whitespace trimmed lookup
        assertEquals(
            "📐 Алгебра",
            SubjectCustomizationStore.formatDisplayName("  АЛГЕБРА И НАЧАЛА АНАЛИЗА ", state)
        )
        // Emoji + original name
        assertEquals(
            "⚡ Физика",
            SubjectCustomizationStore.formatDisplayName("Физика", state)
        )
        // Custom name only
        assertEquals(
            "Инфа",
            SubjectCustomizationStore.formatDisplayName("Информатика", state)
        )
        // Untouched original name
        assertEquals(
            "Химия",
            SubjectCustomizationStore.formatDisplayName("Химия", state)
        )
    }

    @Test
    fun `local hide and restore toggles visibility case-insensitively and survives json round trip`() {
        assertFalse(SubjectCustomizationStore.isHidden("ОБЖ", SubjectCustomizationStore.current()))

        val afterHide = SubjectCustomizationStore.setHidden(null, "  ОБЖ ", true)
        assertTrue(SubjectCustomizationStore.isHidden("обж", afterHide))
        assertTrue(SubjectCustomizationStore.isHidden("ОБЖ", afterHide))
        assertFalse(SubjectCustomizationStore.isHidden("История", afterHide))

        // Customize name & emoji + serialize/parse round trip
        SubjectCustomizationStore.setCustomName(null, "История", "Ист.")
        val withEmoji = SubjectCustomizationStore.setCustomEmoji(null, "История", "📜")
        val json = SubjectCustomizationStore.serialize(withEmoji)
        val restored = SubjectCustomizationStore.parse(json)

        assertTrue(SubjectCustomizationStore.isHidden("ОБЖ", restored))
        assertEquals("📜 Ист.", SubjectCustomizationStore.formatDisplayName("История", restored))

        // Toggle restore for single subject
        val afterToggle = SubjectCustomizationStore.toggleHidden(null, "ОБЖ")
        assertFalse(SubjectCustomizationStore.isHidden("ОБЖ", afterToggle))

        // Hide multiple and restore all
        SubjectCustomizationStore.setHidden(null, "Музыка", true)
        SubjectCustomizationStore.setHidden(null, "ИЗО", true)
        assertEquals(2, SubjectCustomizationStore.current().hiddenSubjects.size)

        val cleared = SubjectCustomizationStore.restoreAllHidden(null)
        assertTrue(cleared.hiddenSubjects.isEmpty())
        assertFalse(SubjectCustomizationStore.isHidden("Музыка", cleared))
        assertFalse(SubjectCustomizationStore.isHidden("ИЗО", cleared))
    }

    @Test
    fun `countSchoolDaysUntil skips weekends and handles edge cases cleanly`() {
        // Friday 2026-03-06 to Monday 2026-03-09 -> strictly between are Sat & Sun -> 0 school days
        val fri = LocalDate.of(2026, 3, 6)
        val mon = LocalDate.of(2026, 3, 9)
        assertEquals(0, SubjectCustomizationStore.countSchoolDaysUntil(fri, mon))

        // Monday 2026-03-02 to Friday 2026-03-06 -> strictly between: Tue(3), Wed(4), Thu(5) = 3
        val monStart = LocalDate.of(2026, 3, 2)
        assertEquals(3, SubjectCustomizationStore.countSchoolDaysUntil(monStart, fri))

        // Monday 2026-03-02 to Wednesday 2026-03-11 -> Tue(3), Wed(4), Thu(5), Fri(6), [Sat 7, Sun 8 skipped], Mon(9), Tue(10) = 6
        val nextWed = LocalDate.of(2026, 3, 11)
        assertEquals(6, SubjectCustomizationStore.countSchoolDaysUntil(monStart, nextWed))

        // Same day or target before fromDate -> 0
        assertEquals(0, SubjectCustomizationStore.countSchoolDaysUntil(monStart, monStart))
        assertEquals(0, SubjectCustomizationStore.countSchoolDaysUntil(nextWed, monStart))

        // Excludes vacation weekdays when vacations are provided
        val vacation = VacationPeriodInfo(
            title = "Весенние каникулы",
            startDate = "2026-03-05",
            endDate = "2026-03-09",
            daysTotal = 5
        )
        // Strictly between Mon(2) and Wed(11): Tue(3), Wed(4), [Thu 5..Mon 9 in vacation/weekend], Tue(10) -> 3 school days
        assertEquals(
            3,
            SubjectCustomizationStore.countSchoolDaysUntil(monStart, nextWed, listOf(vacation))
        )
    }

    @Test
    fun `computeTopCafeteriaItems aggregates total spend and returns top 3 frequent items`() {
        val empty = SubjectCustomizationStore.computeTopCafeteriaItems(emptyList())
        assertEquals(0.0, empty.first, 0.001)
        assertTrue(empty.second.isEmpty())

        val items = listOf(
            MealTransactionItem(name = "Пицца школьная", amount = 2, priceRub = 95.0),
            MealTransactionItem(name = "пицца школьная ", amount = 3, priceRub = 95.0),
            MealTransactionItem(name = "Сок яблочный", amount = 4, priceRub = 50.0),
            MealTransactionItem(name = "Булочка с корицей", amount = 2, priceRub = 45.0),
            MealTransactionItem(name = "Чай с лимоном", amount = 1, priceRub = 30.0)
        )

        val (totalSpend, top3) = SubjectCustomizationStore.computeTopCafeteriaItems(items)
        // 5*95 + 4*50 + 2*45 + 1*30 = 475 + 200 + 90 + 30 = 795.0
        assertEquals(795.0, totalSpend, 0.001)
        assertEquals(3, top3.size)
        assertEquals("Пицца школьная" to 5, top3[0])
        assertEquals("Сок яблочный" to 4, top3[1])
        assertEquals("Булочка с корицей" to 2, top3[2])

        // Also verify wrapper for MealTransaction list (mixing itemized and title-only debits + ignoring top-up)
        val txs = listOf(
            MealTransaction(
                id = "1",
                title = "Буфет",
                amountRub = 190.0,
                isDebit = true,
                items = listOf(MealTransactionItem("Пицца школьная", amount = 2, priceRub = 95.0))
            ),
            MealTransaction(
                id = "2",
                title = "Сок яблочный",
                amountRub = 50.0,
                isDebit = true,
                items = emptyList()
            ),
            MealTransaction(
                id = "3",
                title = "Пополнение счёта",
                amountRub = 1000.0,
                isDebit = false
            )
        )
        val (txSpend, txTop) = SubjectCustomizationStore.computeTopCafeteriaStats(txs)
        assertEquals(240.0, txSpend, 0.001)
        assertEquals("Пицца школьная" to 2, txTop[0])
        assertEquals("Сок яблочный" to 1, txTop[1])
    }

    @Test
    fun `computePeriodComparison calculates weighted period averages excluding hidden subjects`() {
        val math = SubjectSummary(
            subject = "Алгебра",
            periods = listOf(
                SubjectPeriodInfo(
                    title = "1 триместр",
                    average = 4.5,
                    marks = listOf(
                        MarkItem(value = 5, weight = 2.0),
                        MarkItem(value = 4, weight = 1.0)
                    ) // (10 + 4) / 3 = 4.6667
                ),
                SubjectPeriodInfo(
                    title = "2 триместр",
                    average = 5.0,
                    marks = listOf(MarkItem(value = 5, weight = 1.0))
                )
            )
        )
        val hiddenSubj = SubjectSummary(
            subject = "ОБЖ",
            periods = listOf(
                SubjectPeriodInfo(
                    title = "1 триместр",
                    average = 3.0,
                    marks = listOf(MarkItem(value = 3, weight = 1.0))
                ),
                SubjectPeriodInfo(
                    title = "2 триместр",
                    average = 3.0,
                    marks = listOf(MarkItem(value = 3, weight = 1.0))
                )
            )
        )

        val state = SubjectCustomizationState(hiddenSubjects = setOf("обж"))
        val comparison = SubjectCustomizationStore.computePeriodComparison(
            subjectSummaries = listOf(math, hiddenSubj),
            state = state,
            showWeighted = true
        )

        assertEquals(2, comparison.size)
        assertEquals("1 триместр", comparison[0].title)
        assertEquals(4.6667, comparison[0].weightedAverage, 0.01)
        assertEquals(1, comparison[0].subjectsCount)
        assertEquals("2 триместр", comparison[1].title)
        assertEquals(5.0, comparison[1].weightedAverage, 0.001)
    }

    @Test
    fun `subject icon catalog provides 5 curated icons per category and persists custom icon selection`() {
        SubjectIconCategory.entries.forEach { category ->
            val icons = SubjectIconCatalog.iconsByCategory[category].orEmpty()
            assertEquals("Category $category must have exactly 5 icons", 5, icons.size)
        }

        assertEquals(SubjectIconCategory.MATH, SubjectIconCatalog.detectCategory("Алгебра и начала анализа"))
        assertEquals(SubjectIconCategory.PHYSICS, SubjectIconCatalog.detectCategory("Физика"))
        assertEquals(SubjectIconCategory.SPORT_SAFETY, SubjectIconCatalog.detectCategory("Физическая культура"))
        assertEquals(SubjectIconCategory.INFORMATICS, SubjectIconCatalog.detectCategory("Информатика и ИКТ"))
        assertEquals(SubjectIconCategory.FOREIGN_LANG, SubjectIconCatalog.detectCategory("Английский язык"))

        val mathIcons = SubjectIconCatalog.curatedIconsForSubject("Геометрия")
        assertEquals(5, mathIcons.size)

        val chosen = mathIcons[2]
        val updated = SubjectCustomizationStore.setCustomIconId(null, "Геометрия", chosen.id)
        assertEquals(chosen.id, SubjectIconCatalog.resolveIconForSubject("Геометрия", updated).id)

        val roundTripped = SubjectCustomizationStore.parse(SubjectCustomizationStore.serialize(updated))
        assertEquals(chosen.id, SubjectIconCatalog.resolveIconForSubject("геометрия", roundTripped).id)
    }
}

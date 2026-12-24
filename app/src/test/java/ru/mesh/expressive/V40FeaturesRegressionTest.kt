package ru.mesh.expressive

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.cdz.CdzAccuracyErrorInjector
import ru.mesh.expressive.feature.cdz.CdzCustomTemplate
import ru.mesh.expressive.feature.cdz.CdzMagicAutoSettings
import ru.mesh.expressive.feature.cdz.CdzTemplateStore
import ru.mesh.expressive.feature.cdz.parseOptions
import ru.mesh.expressive.service.CdzBackgroundSolveService
import ru.mesh.expressive.util.MarkCalculatorEngine
import ru.mesh.expressive.util.MarkWhatIfCalculator

class V40FeaturesRegressionTest {

    // -------------------------------------------------------------------------
    // 3. CdzTemplateStore & CdzMagicAutoSettings.minutesPerTask / MINUTE_PRESETS
    // -------------------------------------------------------------------------

    @Test
    fun cdzMagicAutoSettings_minutesPerTaskAndMinutePresets_workCorrectly() {
        assertEquals(listOf(0, 1, 2, 3, 5, 10), CdzAccuracyErrorInjector.MINUTE_PRESETS)

        val defaultSettings = CdzMagicAutoSettings()
        assertEquals(0, defaultSettings.minutesPerTask)
        assertEquals("0 мин", defaultSettings.minutesLabel())

        val threeMin = defaultSettings.withMinutesPerTask(3)
        assertEquals(180, threeMin.secondsPerTask)
        assertEquals(3, threeMin.minutesPerTask)
        assertEquals("3 мин", threeMin.minutesLabel())

        // Clamping to [0, 60]
        assertEquals(0, defaultSettings.withMinutesPerTask(-5).minutesPerTask)
        assertEquals(60, defaultSettings.withMinutesPerTask(120).minutesPerTask)
        assertEquals(3600, defaultSettings.withMinutesPerTask(120).secondsPerTask)
    }

    @Test
    fun cdzTemplateStore_builtInAndUserSerializationRoundTrip() {
        val builtIns = CdzTemplateStore.builtInTemplates()
        assertEquals(3, builtIns.size)
        assertTrue(builtIns.all { it.isBuiltIn })
        assertEquals(0, builtIns[0].minutesPerTask)
        assertEquals(1, builtIns[1].minutesPerTask)
        assertEquals(2, builtIns[2].minutesPerTask)

        // Conversion to CdzMagicAutoSettings
        val converted = builtIns[2].toMagicSettings()
        assertEquals(75, converted.minAccuracyPct)
        assertEquals(85, converted.maxAccuracyPct)
        assertEquals(2, converted.minutesPerTask)
        assertEquals(120, converted.secondsPerTask)

        val custom = CdzTemplateStore.createTemplateFromSettings(
            name = "  Мой тест  ",
            settings = CdzMagicAutoSettings(minAccuracyPct = 80, maxAccuracyPct = 95).withMinutesPerTask(5),
            id = "tpl_custom_1",
        )
        assertEquals("Мой тест", custom.name)
        assertEquals(5, custom.minutesPerTask)
        assertFalse(custom.isBuiltIn)

        // Built-in entries and blank names are filtered out during serialization
        val rawJson = CdzTemplateStore.serializeUserTemplates(
            listOf(
                builtIns.first(),
                custom,
                CdzCustomTemplate(id = "blank", name = "   ", minAccuracyPct = 90, maxAccuracyPct = 100, minutesPerTask = 1),
            )
        )
        val parsed = CdzTemplateStore.parseUserTemplates(rawJson)
        assertEquals(1, parsed.size)
        assertEquals("tpl_custom_1", parsed[0].id)
        assertEquals("Мой тест", parsed[0].name)
        assertEquals(80, parsed[0].minAccuracyPct)
        assertEquals(95, parsed[0].maxAccuracyPct)
        assertEquals(5, parsed[0].minutesPerTask)
        assertFalse(parsed[0].isBuiltIn)

        // Invalid / empty JSON and null context safety
        assertTrue(CdzTemplateStore.parseUserTemplates(null).isEmpty())
        assertTrue(CdzTemplateStore.parseUserTemplates("not-json").isEmpty())
        assertEquals(3, CdzTemplateStore.loadAll(null).size)
    }

    // -------------------------------------------------------------------------
    // 6. CdzBackgroundSolveService.splitPrefilledAnswersByTest (v4.0.1)
    // -------------------------------------------------------------------------

    @Test
    fun cdzBackgroundSolveService_splitPrefilledAnswersByTest_singleTestPassthrough() {
        val rawJson = """{"answers": [{"task": 1, "answer": "a"}, {"task": 2, "answer": 42}]}"""
        val res = CdzBackgroundSolveService.splitPrefilledAnswersByTest(rawJson, testCount = 1)
        assertEquals(1, res.size)
        assertEquals(rawJson, res[0])

        val rawLines = "1) a\n2) b, c"
        val resLines = CdzBackgroundSolveService.splitPrefilledAnswersByTest(rawLines, testCount = 1)
        assertEquals(listOf(rawLines), resLines)

        assertTrue(CdzBackgroundSolveService.splitPrefilledAnswersByTest(rawJson, testCount = 0).isEmpty())
        assertEquals(listOf("", ""), CdzBackgroundSolveService.splitPrefilledAnswersByTest("   ", testCount = 2))
    }

    @Test
    fun cdzBackgroundSolveService_splitPrefilledAnswersByTest_multiTestJsonContainer() {
        val fencedTestsJson = """
            ```json
            {
              "tests": [
                { "test": 1, "answers": [{ "task": 1, "answer": "a" }] },
                { "test": 2, "answers": [{ "task": 1, "answer": 42 }] }
              ]
            }
            ```
        """.trimIndent()
        val split = CdzBackgroundSolveService.splitPrefilledAnswersByTest(fencedTestsJson, testCount = 2)
        assertEquals(2, split.size)
        assertTrue(split[0].contains("\"answer\":\"a\"") || split[0].contains("\"answer\": \"a\""))
        assertTrue(split[1].contains("42"))

        // Keyed object {"1": {...}, "2": {...}}
        val keyedJson = """{"1": {"answers": [{"task": 1, "answer": "b"}]}, "2": {"answers": [{"task": 1, "answer": "c"}]}}"""
        val splitKeyed = CdzBackgroundSolveService.splitPrefilledAnswersByTest(keyedJson, testCount = 2)
        assertEquals(2, splitKeyed.size)
        assertTrue(splitKeyed[0].contains("\"b\""))
        assertTrue(splitKeyed[1].contains("\"c\""))
    }

    @Test
    fun cdzBackgroundSolveService_splitPrefilledAnswersByTest_sectionHeaders() {
        val markdownSections = """
            ```text
            ### Тест 1: Алгебра
            1) a
            2) 42

            === Тест 2: Геометрия ===
            1) b, c
            2) 1-b, 2-a
            ```
        """.trimIndent()
        val split = CdzBackgroundSolveService.splitPrefilledAnswersByTest(markdownSections, testCount = 2)
        assertEquals(2, split.size)
        assertEquals("1) a\n2) 42", split[0])
        assertEquals("1) b, c\n2) 1-b, 2-a", split[1])
    }

    // -------------------------------------------------------------------------
    // 8. MarkCalculatorEngine: unexpired point excluded until overridden (v4.0.1)
    // -------------------------------------------------------------------------

    @Test
    fun markCalculatorEngine_unexpiredPointExcludedUntilOverridden() {
        val regularFive = MarkItem(id = "m1", subject = "Алгебра", value = 5, rawValue = "5", weight = 1.0)
        val activePointTwo = MarkItem(
            id = "m2",
            subject = "Алгебра",
            value = 2,
            rawValue = "2.",
            isPoint = true,
            pointDate = "2099-12-31",
            weight = 1.0,
        )
        val subject = SubjectSummary(
            subject = "Алгебра",
            averageMark = 5.0,
            marks = listOf(regularFive, activePointTwo),
        )

        val initial = MarkCalculatorEngine.buildInitialExistingMarks(subject)
        assertFalse("Unexpired point must not be included by default", initial[1].isIncludedInCalc)

        val baseRes = MarkCalculatorEngine.calculate(
            subject = subject,
            existingMarks = initial,
            virtualMarks = emptyList(),
            showWeighted = true,
            limits = RoundingLimits(),
        )
        assertEquals(5.0, baseRes.baseAverage, 0.001)
        assertEquals(5.0, baseRes.simAverage, 0.001)
        assertEquals(0.0, baseRes.delta, 0.001)

        // Overriding the active point to 4 must include it in simAverage -> (5 + 4) / 2 = 4.5
        val overridden = listOf(initial[0], initial[1].copy(overrideValue = 4))
        assertTrue("Overridden point must be included in calc", overridden[1].isIncludedInCalc)
        val simRes = MarkCalculatorEngine.calculate(
            subject = subject,
            existingMarks = overridden,
            virtualMarks = emptyList(),
            showWeighted = true,
            limits = RoundingLimits(),
        )
        assertEquals(4.5, simRes.simAverage, 0.001)
    }

    // -------------------------------------------------------------------------
    // 9. MarkWhatIfCalculator: uses active period instead of full-year marks (v4.0.1)
    // -------------------------------------------------------------------------

    @Test
    fun markWhatIfCalculator_usesActivePeriodMarks() {
        val q1Marks = listOf(
            MarkItem(id = "q1_1", subject = "Физика", value = 3, rawValue = "3", weight = 1.0, date = "2026-09-15"),
            MarkItem(id = "q1_2", subject = "Физика", value = 3, rawValue = "3", weight = 1.0, date = "2026-10-10"),
        )
        val q2Marks = listOf(
            MarkItem(id = "q2_1", subject = "Физика", value = 5, rawValue = "5", weight = 1.0, date = "2026-11-15"),
        )
        val subject = SubjectSummary(
            subject = "Физика",
            averageMark = 3.67,
            marks = q1Marks + q2Marks,
            periods = listOf(
                SubjectPeriodInfo(title = "1 четверть", startDate = "2026-09-01", endDate = "2026-10-31", average = 3.0, marks = q1Marks),
                SubjectPeriodInfo(title = "2 четверть", startDate = "2026-11-01", endDate = "2026-12-31", average = 5.0, marks = q2Marks),
            ),
        )

        val line = MarkWhatIfCalculator.formatWhatIfForSubject(subject, showWeighted = true, todayIso = "2026-11-20")
        // With active Q2 (single 5, weight 1): next 5 -> 5.00, next 4 -> 4.50, next 3 -> 4.00, next 2 -> 3.50
        assertEquals("Если след. оценка: 5→5.00 · 4→4.50 · 3→4.00 · 2→3.50", line)
    }

    // -------------------------------------------------------------------------
    // 10. CdzAccuracyErrorInjector: order/multiple & structured types preserve IDs (v4.0.1)
    // -------------------------------------------------------------------------

    @Test
    fun cdzAccuracyErrorInjector_orderMultipleAndStructuredTypes_preserveSchemaIds() {
        val rng = Random(42)

        // answer/order/multiple
        val orderMultiple = JSONObject()
            .put("@answer_type", "answer/order/multiple")
            .put(
                "grouped_options",
                JSONArray().put(
                    JSONObject()
                        .put("order_group_id", "grp_1")
                        .put("ids_order", JSONArray().put("opt_a").put("opt_b").put("opt_c"))
                )
            )
        val mutatedOrder = CdzAccuracyErrorInjector.perturbAnswer(orderMultiple, null, rng)
        val groupObj = mutatedOrder.getJSONArray("grouped_options").getJSONObject(0)
        assertEquals("grp_1", groupObj.getString("order_group_id"))
        val newIdsOrder = groupObj.getJSONArray("ids_order")
        val idsList = (0 until newIdsOrder.length()).map { newIdsOrder.getString(it) }
        assertEquals(setOf("opt_a", "opt_b", "opt_c"), idsList.toSet())
        assertNotEquals(listOf("opt_a", "opt_b", "opt_c"), idsList)

        // answer/gap/text/input
        val gapInput = JSONObject()
            .put("@answer_type", "answer/gap/text/input")
            .put(
                "text_input_answer",
                JSONArray().put(
                    JSONObject()
                        .put("text_id", "txt_1")
                        .put("position_id", "pos_1")
                        .put("input_strings", JSONArray().put("Москва"))
                )
            )
        val mutatedGap = CdzAccuracyErrorInjector.perturbAnswer(gapInput, null, rng)
        val gapItem = mutatedGap.getJSONArray("text_input_answer").getJSONObject(0)
        assertEquals("txt_1", gapItem.getString("text_id"))
        assertEquals("pos_1", gapItem.getString("position_id"))
        assertNotEquals("Москва", gapItem.getJSONArray("input_strings").getString(0))

        // answer/grid
        val gridAns = JSONObject()
            .put("@answer_type", "answer/grid")
            .put(
                "cells",
                JSONArray().put(
                    JSONObject()
                        .put("row", 0)
                        .put("column", 1)
                        .put("input_type", "text")
                        .put("answer", "42")
                )
            )
        val mutatedGrid = CdzAccuracyErrorInjector.perturbAnswer(gridAns, null, rng)
        val cell = mutatedGrid.getJSONArray("cells").getJSONObject(0)
        assertEquals(0, cell.getInt("row"))
        assertEquals(1, cell.getInt("column"))
        assertEquals("text", cell.getString("input_type"))
        assertNotEquals("42", cell.getString("answer"))
    }

    // -------------------------------------------------------------------------
    // 11. CdzModel: option_type/match/timeline/date parsed as source (left) (v4.0.1)
    // -------------------------------------------------------------------------

    @Test
    fun cdzModel_parseOptions_timelineDateIsParsedAsSourceLeft() {
        val answerJson = JSONObject().put(
            "options",
            JSONArray()
                .put(JSONObject().put("id", "d1").put("type", "option_type/match/timeline/date").put("text", "1812"))
                .put(JSONObject().put("id", "e1").put("type", "option_type/match/target").put("text", "Бородино"))
        )
        val options = parseOptions(answerJson)
        val left = options.filter { it.source }
        val right = options.filterNot { it.source }
        assertEquals(1, left.size)
        assertEquals("d1", left[0].id)
        assertEquals(1, right.size)
        assertEquals("e1", right[0].id)
    }

}

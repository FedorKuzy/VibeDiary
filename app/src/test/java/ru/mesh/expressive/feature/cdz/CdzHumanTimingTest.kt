package ru.mesh.expressive.feature.cdz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.service.CdzBackgroundSolveService
import kotlin.math.ceil
import kotlin.math.floor

class CdzHumanTimingTest {

    @Test
    fun `extractGradeNumber extracts Russian grades 1 to 11 and ignores invalid strings`() {
        assertEquals(10, CdzHumanTimingHelper.extractGradeNumber("10-А"))
        assertEquals(10, CdzHumanTimingHelper.extractGradeNumber("10 «А»"))
        assertEquals(8, CdzHumanTimingHelper.extractGradeNumber("8Б"))
        assertEquals(11, CdzHumanTimingHelper.extractGradeNumber("11 класс"))
        assertEquals(7, CdzHumanTimingHelper.extractGradeNumber("7 класс (физмат)"))
        assertEquals(1, CdzHumanTimingHelper.extractGradeNumber("1-А"))
        assertEquals(9, CdzHumanTimingHelper.extractGradeNumber("9"))
        assertNull(CdzHumanTimingHelper.extractGradeNumber(""))
        assertNull(CdzHumanTimingHelper.extractGradeNumber("   "))
        assertNull(CdzHumanTimingHelper.extractGradeNumber(null))
        assertNull(CdzHumanTimingHelper.extractGradeNumber("школьник"))
        assertNull(CdzHumanTimingHelper.extractGradeNumber("2026"))
        assertNull(CdzHumanTimingHelper.extractGradeNumber("12-А"))
    }

    @Test
    fun `formatStudentClassForPrompt and badge labels format grade cleanly`() {
        assertEquals("10-А (10 класс)", CdzHumanTimingHelper.formatStudentClassForPrompt("10-А"))
        assertEquals("8 класс", CdzHumanTimingHelper.formatStudentClassForPrompt("8"))
        assertEquals("11 класс", CdzHumanTimingHelper.formatStudentClassForPrompt("11 класс"))
        assertEquals("школьник", CdzHumanTimingHelper.formatStudentClassForPrompt(null))
        assertEquals("школьник", CdzHumanTimingHelper.formatStudentClassForPrompt("   "))

        assertEquals("ИИ-время (10 кл.): ~6 мин", CdzHumanTimingHelper.formatHumanTimeBadge(6, "10-А", isAiExplicit = true))
        assertEquals("ИИ-время: ~5 мин", CdzHumanTimingHelper.formatHumanTimeBadge(5, "", isAiExplicit = true))
        assertEquals("Оценка (8 кл.): ~4 мин", CdzHumanTimingHelper.formatHumanTimeBadge(4, "8Б", isAiExplicit = false))
    }

    @Test
    fun `parseSingleHumanSeconds parses all aliases and markdown fenced JSON`() {
        val fencedMinutes = """
            Вот ответы:
            ```json
            {
              "human_minutes": 7,
              "answers": [{"task": 1, "answer": "a"}]
            }
            ```
        """.trimIndent()
        assertEquals(420, CdzHumanTimingHelper.parseSingleHumanSeconds(fencedMinutes))

        val camelCase = """{"humanMinutes": 5.5, "answers": []}"""
        assertEquals(330, CdzHumanTimingHelper.parseSingleHumanSeconds(camelCase))

        val estimatedMinutes = """{"estimated_minutes": "8", "answers": []}"""
        assertEquals(480, CdzHumanTimingHelper.parseSingleHumanSeconds(estimatedMinutes))

        val recommendedMinutes = """{"recommended_minutes": 12, "answers": []}"""
        assertEquals(720, CdzHumanTimingHelper.parseSingleHumanSeconds(recommendedMinutes))

        val humanSeconds = """
            ```json
            {"human_seconds": 275, "answers": [{"task": 1, "answer": 42}]}
            ```
        """.trimIndent()
        assertEquals(275, CdzHumanTimingHelper.parseSingleHumanSeconds(humanSeconds))

        val recommendedSeconds = """{"recommended_seconds": 410, "answers": []}"""
        assertEquals(410, CdzHumanTimingHelper.parseSingleHumanSeconds(recommendedSeconds))

        assertNull(CdzHumanTimingHelper.parseSingleHumanSeconds("""{"answers": [{"task": 1, "answer": "a"}]}"""))
    }

    @Test
    fun `clamping enforces realistic 60s to 2700s bounds`() {
        assertEquals(60, CdzHumanTimingHelper.clampHumanMinutesToSeconds(0.1))
        assertEquals(2700, CdzHumanTimingHelper.clampHumanMinutesToSeconds(999.0))
        assertEquals(60, CdzHumanTimingHelper.clampHumanSeconds(5.0))
        assertEquals(2700, CdzHumanTimingHelper.clampHumanSeconds(10_000.0))

        assertEquals(60, CdzHumanTimingHelper.parseSingleHumanSeconds("""{"human_minutes": 0.1, "answers": []}"""))
        assertEquals(2700, CdzHumanTimingHelper.parseSingleHumanSeconds("""{"human_minutes": 999, "answers": []}"""))
        assertEquals(60, CdzHumanTimingHelper.parseSingleHumanSeconds("""{"human_seconds": 12, "answers": []}"""))
        assertEquals(2700, CdzHumanTimingHelper.parseSingleHumanSeconds("""{"human_seconds": 99999, "answers": []}"""))
        assertNull(CdzHumanTimingHelper.parseSingleHumanSeconds("""{"human_minutes": -5, "answers": []}"""))
    }

    @Test
    fun `parseBatchHumanSeconds handles tests array, human_minutes_by_test, and keyed maps`() {
        val batchTestsFenced = """
            ```json
            {
              "tests": [
                { "test": 1, "human_minutes": 4, "answers": [{"task": 1, "answer": "a"}] },
                { "test": 3, "estimated_minutes": 11, "answers": [{"task": 1, "answer": "b"}] },
                { "test": 2, "human_seconds": 450, "answers": [{"task": 1, "answer": 42}] }
              ]
            }
            ```
        """.trimIndent()
        val parsedTests = CdzHumanTimingHelper.parseBatchHumanSeconds(batchTestsFenced, testCount = 3)
        assertEquals(mapOf(0 to 240, 1 to 450, 2 to 660), parsedTests)

        val byTestObjJson = """
            {
              "human_minutes_by_test": { "1": 5, "2": 9 },
              "tests": [
                { "test": 1, "answers": [{"task": 1, "answer": "a"}] },
                { "test": 2, "answers": [{"task": 1, "answer": "b"}] }
              ]
            }
        """.trimIndent()
        assertEquals(
            mapOf(0 to 300, 1 to 540),
            CdzHumanTimingHelper.parseBatchHumanSeconds(byTestObjJson, testCount = 2),
        )

        val byTestArrJson = """{"human_minutes_by_test": [0.1, 999]}"""
        assertEquals(
            mapOf(0 to 60, 1 to 2700),
            CdzHumanTimingHelper.parseBatchHumanSeconds(byTestArrJson, testCount = 2),
        )

        val keyedTestsJson = """
            {
              "1": { "human_minutes": 6, "answers": [{"task": 1, "answer": "a"}] },
              "2": { "recommended_minutes": 8, "answers": [{"task": 1, "answer": "b"}] }
            }
        """.trimIndent()
        assertEquals(
            mapOf(0 to 360, 1 to 480),
            CdzHumanTimingHelper.parseBatchHumanSeconds(keyedTestsJson, testCount = 2),
        )
    }

    @Test
    fun `estimateFallbackSeconds scales by taskCount and gradeNumber within 2 to 20 minutes`() {
        // Clamped minimum (2 min = 120s)
        assertEquals(120, CdzHumanTimingHelper.estimateFallbackSeconds(taskCount = 1, gradeNumber = 3))
        // Clamped maximum (20 min = 1200s)
        assertEquals(1200, CdzHumanTimingHelper.estimateFallbackSeconds(taskCount = 40, gradeNumber = 11))

        val grade4 = CdzHumanTimingHelper.estimateFallbackSeconds(taskCount = 8, gradeNumber = 4)
        val grade10 = CdzHumanTimingHelper.estimateFallbackSeconds(taskCount = 8, gradeNumber = 10)
        assertTrue("10th grade ($grade10) should be >= 4th grade ($grade4)", grade10 > grade4)
        assertTrue(grade4 in 120..1200)
        assertTrue(grade10 in 120..1200)
    }

    @Test
    fun `applyHumanJitter stays within plus-minus 15 percent, at least 45s, and avoids round minutes`() {
        val base = 300 // 5:00
        val minAllowed = maxOf(45, floor(base * 0.85).toInt())
        val maxAllowed = ceil(base * 1.15).toInt()

        val outputs = mutableSetOf<Int>()
        for (seed in 1L..50L) {
            val j = CdzHumanTimingHelper.applyHumanJitter(base, seed)
            assertEquals("Jitter must be deterministic", j, CdzHumanTimingHelper.applyHumanJitter(base, seed))
            assertTrue("Expected $j in $minAllowed..$maxAllowed", j in minAllowed..maxAllowed)
            assertTrue("Expected $j >= 45", j >= 45)
            assertNotEquals("Should avoid exact round minute 5:00", 0, j % 60)
            outputs += j
        }
        assertTrue("Different seeds should produce varied natural durations", outputs.size > 10)

        // Low base value still clamps >= 45s
        assertEquals(45, CdzHumanTimingHelper.applyHumanJitter(30, seed = 42L))
    }

    @Test
    fun `computeBetweenTestPauseSeconds stays within 20 to 45 seconds`() {
        for (seed in 1L..40L) {
            val pause = CdzHumanTimingHelper.computeBetweenTestPauseSeconds(seed)
            assertTrue("Pause $pause should be in 20..45s", pause in 20..45)
        }
    }

    @Test
    fun `buildCdzPromptText includes student class and human_minutes without breaking parseAiScriptResponse`() {
        val task = CdzTask(
            id = 101L,
            group = 0,
            order = 0,
            type = "answer/single",
            question = JSONArray().put(JSONObject().put("text", "Сколько будет 2 + 2?")),
            answer = JSONObject().put(
                "options",
                JSONArray()
                    .put(JSONObject().put("id", "opt1").put("text", "3"))
                    .put(JSONObject().put("id", "opt2").put("text", "4")),
            ),
            serverAnswer = null,
        )

        val prompt = buildCdzPromptText(
            title = "Алгебра",
            tasks = listOf(task),
            mode = CdzPromptMode.SCRIPT,
            copiedImagesCount = 0,
            failedImageLinks = emptyList(),
            imageTagsByTask = emptyMap(),
            studentClassName = "10-А",
        )
        assertTrue(prompt.contains("\"human_minutes\""))
        assertTrue(prompt.contains("10-А (10 класс)"))

        val fallbackPrompt = buildCdzPromptText(
            title = "Алгебра",
            tasks = listOf(task),
            mode = CdzPromptMode.SCRIPT,
            copiedImagesCount = 0,
            failedImageLinks = emptyList(),
            imageTagsByTask = emptyMap(),
            studentClassName = null,
        )
        assertTrue(fallbackPrompt.contains("школьник"))

        val aiResponse = """
            ```json
            {
              "human_minutes": 6,
              "answers": [
                { "task": 1, "answer": "b" }
              ]
            }
            ```
        """.trimIndent()
        val parsed = parseAiScriptResponse(aiResponse, listOf(task))
        assertNull(parsed.error)
        assertEquals(360, parsed.aiHumanSeconds)
        assertNotNull(parsed.answersByTaskId[101L])
        assertEquals("opt2", parsed.answersByTaskId[101L]?.optString("id"))
    }

    @Test
    fun `batch notification text and wait seconds resolver work for human, immediate, override, and gifts`() {
        assertEquals(
            "Тест 2/4 • Алгебра • ИИ-таймер: ост. 4м 20с",
            CdzBackgroundSolveService.formatHumanQueueNotificationText(
                itemNumber = 2,
                totalItems = 4,
                subjectOrTitle = "Алгебра",
                remainingSec = 260,
            ),
        )

        // Gift quest -> always 0s
        assertEquals(
            0,
            CdzBackgroundSolveService.resolveBatchItemWaitSeconds(
                isGiftsPack = true,
                humanModeEnabled = true,
                customMinutesOverride = 5,
                aiHumanSeconds = 300,
                taskCount = 5,
                answeredCount = 5,
                legacyDelaySecPerTask = 60,
                studentGrade = 10,
                seed = 7L,
            ),
        )

        // Immediate mode -> 0s
        assertEquals(
            0,
            CdzBackgroundSolveService.resolveBatchItemWaitSeconds(
                isGiftsPack = false,
                humanModeEnabled = false,
                customMinutesOverride = null,
                aiHumanSeconds = 300,
                taskCount = 5,
                answeredCount = 5,
                legacyDelaySecPerTask = 60,
                studentGrade = 10,
                seed = 7L,
            ),
        )

        // User set 0 ("Сразу") for specific CDZ -> 0s
        assertEquals(
            0,
            CdzBackgroundSolveService.resolveBatchItemWaitSeconds(
                isGiftsPack = false,
                humanModeEnabled = true,
                customMinutesOverride = 0,
                aiHumanSeconds = 300,
                taskCount = 5,
                answeredCount = 5,
                legacyDelaySecPerTask = 0,
                studentGrade = 10,
                seed = 7L,
            ),
        )

        // Custom per-CDZ minutes (4 min = 240s, jitter ±15% -> 204..276)
        val customWait = CdzBackgroundSolveService.resolveBatchItemWaitSeconds(
            isGiftsPack = false,
            humanModeEnabled = true,
            customMinutesOverride = 4,
            aiHumanSeconds = 600,
            taskCount = 5,
            answeredCount = 5,
            legacyDelaySecPerTask = 0,
            studentGrade = 10,
            seed = 7L,
        )
        assertTrue("Expected customWait $customWait in 204..276", customWait in 204..276)

        // AI explicit seconds (360s -> jitter ±15% -> 306..414)
        val aiWait = CdzBackgroundSolveService.resolveBatchItemWaitSeconds(
            isGiftsPack = false,
            humanModeEnabled = true,
            customMinutesOverride = null,
            aiHumanSeconds = 360,
            taskCount = 5,
            answeredCount = 5,
            legacyDelaySecPerTask = 0,
            studentGrade = 10,
            seed = 9L,
        )
        assertTrue("Expected aiWait $aiWait in 306..414", aiWait in 306..414)
    }
}

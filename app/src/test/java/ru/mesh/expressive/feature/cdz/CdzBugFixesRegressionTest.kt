package ru.mesh.expressive.feature.cdz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.CdzLocalResultCache
import ru.mesh.expressive.service.CdzBackgroundSolveService

class CdzBugFixesRegressionTest {

    private fun singleTask(id: Long, options: List<Pair<String, String>>): CdzTask = CdzTask(
        id = id,
        group = 0,
        order = 0,
        type = "answer/single",
        question = JSONArray().put(JSONObject().put("text", "Вопрос")),
        answer = JSONObject().put(
            "options",
            JSONArray().apply {
                options.forEach { (optId, text) ->
                    put(JSONObject().put("id", optId).put("text", text))
                }
            },
        ),
        serverAnswer = null,
    )

    private fun multipleTask(id: Long, options: List<Pair<String, String>>): CdzTask = CdzTask(
        id = id,
        group = 0,
        order = 0,
        type = "answer/multiple",
        question = JSONArray().put(JSONObject().put("text", "Выберите варианты")),
        answer = JSONObject().put(
            "options",
            JSONArray().apply {
                options.forEach { (optId, text) ->
                    put(JSONObject().put("id", optId).put("text", text))
                }
            },
        ),
        serverAnswer = null,
    )

    private fun numberTask(id: Long): CdzTask = CdzTask(
        id = id,
        group = 0,
        order = 0,
        type = "answer/number",
        question = JSONArray().put(JSONObject().put("text", "Введите число")),
        answer = JSONObject().put("type", "answer/number"),
        serverAnswer = null,
    )

    private fun stringMultipleTask(id: Long): CdzTask = CdzTask(
        id = id,
        group = 0,
        order = 0,
        type = "answer/string/multiple",
        question = JSONArray().put(JSONObject().put("text", "Введите несколько слов")),
        answer = JSONObject().put("type", "answer/string/multiple"),
        serverAnswer = null,
    )

    private fun orderTask(id: Long, options: List<Pair<String, String>>): CdzTask = CdzTask(
        id = id,
        group = 0,
        order = 0,
        type = "answer/order",
        question = JSONArray().put(JSONObject().put("text", "Укажите порядок")),
        answer = JSONObject().put(
            "options",
            JSONArray().apply {
                options.forEach { (optId, text) ->
                    put(JSONObject().put("id", optId).put("text", text))
                }
            },
        ),
        serverAnswer = null,
    )

    private fun groupsTask(id: Long): CdzTask {
        val opts = JSONArray()
            .put(JSONObject().put("id", "g1").put("text", "Группа 1").put("type", "option_type/group"))
            .put(JSONObject().put("id", "g2").put("text", "Группа 2").put("type", "option_type/group"))
            .put(JSONObject().put("id", "i1").put("text", "Элемент A"))
            .put(JSONObject().put("id", "i2").put("text", "Элемент B"))
            .put(JSONObject().put("id", "i3").put("text", "Элемент C"))
        return CdzTask(
            id = id,
            group = 0,
            order = 0,
            type = "answer/groups",
            question = JSONArray().put(JSONObject().put("text", "Распределите")),
            answer = JSONObject().put("options", opts),
            serverAnswer = null,
        )
    }

    private fun matchTask(id: Long): CdzTask {
        val opts = JSONArray()
            .put(JSONObject().put("id", "l1").put("text", "Лево 1").put("type", "option_type/match/source"))
            .put(JSONObject().put("id", "l2").put("text", "Лево 2").put("type", "option_type/match/source"))
            .put(JSONObject().put("id", "r1").put("text", "Право 1"))
            .put(JSONObject().put("id", "r2").put("text", "Право 2"))
        return CdzTask(
            id = id,
            group = 0,
            order = 0,
            type = "answer/match",
            question = JSONArray().put(JSONObject().put("text", "Сопоставьте")),
            answer = JSONObject().put("options", opts),
            serverAnswer = null,
        )
    }

    @Test
    fun `sanitizeRelaxedJson strips trailing commas and comments while preserving string literals`() {
        val messy = """
            {
              // комментарий ИИ
              "human_minutes": 7,
              "url": "https://uchebnik.mos.ru/exam/challenge/123?a=1, ] /* keep */",
              "answers": [
                { "task": 1, "answer": "a", }, /* trailing comma */
                { "task": 2, "answer": -3.5, },
              ],
            }
        """.trimIndent()
        val sanitized = CdzHumanTimingHelper.sanitizeRelaxedJson(messy)
        val obj = JSONObject(sanitized)
        assertEquals(7, obj.getInt("human_minutes"))
        assertEquals(
            "https://uchebnik.mos.ru/exam/challenge/123?a=1, ] /* keep */",
            obj.getString("url"),
        )
        assertEquals(2, obj.getJSONArray("answers").length())
    }

    @Test
    fun `parseAiScriptResponse handles trailing commas, markdown fences, and Russian commentary`() {
        val tasks = listOf(
            singleTask(1L, listOf("o1" to "Вариант 1", "o2" to "Вариант 2")),
            numberTask(2L),
        )
        val raw = """
            Конечно! Вот готовые ответы для теста по алгебре (см. [1]):
            ```json
            {
              "human_minutes": 6,
              "answers": [
                { "task": 1, "answer": "b", },
                { "task": 2, "answer": "-3,5", },
              ],
            }
            ```
            Удачи на проверке!
        """.trimIndent()

        val res = parseAiScriptResponse(raw, tasks)
        assertNull(res.error)
        assertEquals(360, res.aiHumanSeconds)
        assertEquals("o2", res.answersByTaskId[1L]?.optString("id"))
        assertEquals(-3.5, res.answersByTaskId[2L]?.optJSONArray("number")?.optDouble(0) ?: 0.0, 0.0001)
    }

    @Test
    fun `answer number supports comma decimals, unicode minuses, fractions, and rejects overflow infinity`() {
        val t1 = numberTask(1L)
        val t2 = numberTask(2L)
        val t3 = numberTask(3L)
        val t4 = numberTask(4L)
        val t5 = numberTask(5L)

        val raw = """
            {
              "answers": [
                { "task": 1, "answer": "3,5" },
                { "task": 2, "answer": "—0,25" },
                { "task": 3, "answer": "-3/4" },
                { "task": 4, "answer": "1 250,5" },
                { "task": 5, "answer": "1e999" }
              ]
            }
        """.trimIndent()

        val res = parseAiScriptResponse(raw, listOf(t1, t2, t3, t4, t5))
        assertNull(res.error)
        assertEquals(3.5, res.answersByTaskId[1L]!!.getJSONArray("number").getDouble(0), 0.0001)
        assertEquals(-0.25, res.answersByTaskId[2L]!!.getJSONArray("number").getDouble(0), 0.0001)
        assertEquals(-0.75, res.answersByTaskId[3L]!!.getJSONArray("number").getDouble(0), 0.0001)
        assertEquals(1250.5, res.answersByTaskId[4L]!!.getJSONArray("number").getDouble(0), 0.0001)
        assertNull("Non-finite overflow must not produce an invalid JSON number", res.answersByTaskId[5L])
    }

    @Test
    fun `answer string multiple handles JSONObject, semicolon string, and JSONArray`() {
        val tasks = listOf(stringMultipleTask(1L), stringMultipleTask(2L), stringMultipleTask(3L))
        val raw = """
            {
              "answers": [
                { "task": 1, "answer": { "2": "второе", "1": "первое" } },
                { "task": 2, "answer": "альфа; бета; гамма" },
                { "task": 3, "answer": ["слово", 42] }
              ]
            }
        """.trimIndent()

        val res = parseAiScriptResponse(raw, tasks)
        assertNull(res.error)
        val a1 = res.answersByTaskId[1L]!!.getJSONArray("answers")
        assertEquals(2, a1.length())
        assertEquals("первое", a1.getJSONObject(0).getJSONArray("strings").getString(0))
        assertEquals("второе", a1.getJSONObject(1).getJSONArray("strings").getString(0))

        val a2 = res.answersByTaskId[2L]!!.getJSONArray("answers")
        assertEquals(3, a2.length())
        assertEquals("бета", a2.getJSONObject(1).getJSONArray("strings").getString(0))

        val a3 = res.answersByTaskId[3L]!!.getJSONArray("answers")
        assertEquals("42", a3.getJSONObject(1).getJSONArray("strings").getString(0))
    }

    @Test
    fun `answer multiple preserves whole-word option instead of splitting characters`() {
        val task = multipleTask(
            id = 10L,
            options = listOf(
                "o1" to "кот",
                "o2" to "дом",
                "o3" to "лес",
                "o4" to "сад",
            ),
        )
        val wholeWordRes = parseAiScriptResponse("""{"answers": [{"task": 1, "answer": "дом"}]}""", listOf(task))
        val ids = wholeWordRes.answersByTaskId[10L]?.getJSONArray("ids")
        assertNotNull(ids)
        assertEquals(1, ids!!.length())
        assertEquals("o2", ids.getString(0))

        val compactLettersRes = parseAiScriptResponse("""{"answers": [{"task": 1, "answer": "ac"}]}""", listOf(task))
        val compactIds = compactLettersRes.answersByTaskId[10L]?.getJSONArray("ids")
        assertNotNull(compactIds)
        assertEquals(listOf("o1", "o3"), (0 until compactIds!!.length()).map { compactIds.getString(it) })
    }

    @Test
    fun `answer order supports arrow chains and numeric-keyed JSON objects`() {
        val task = orderTask(11L, listOf("o1" to "A", "o2" to "B", "o3" to "C"))

        val arrowRes = parseAiScriptResponse("""{"answers": [{"task": 1, "answer": "c → a → b"}]}""", listOf(task))
        val arrowOrder = arrowRes.answersByTaskId[11L]!!.getJSONArray("ids_order")
        assertEquals(listOf("o3", "o1", "o2"), (0 until arrowOrder.length()).map { arrowOrder.getString(it) })

        val mapRes = parseAiScriptResponse(
            """{"answers": [{"task": 1, "answer": {"1": "b", "2": "c", "3": "a"}}]}""",
            listOf(task),
        )
        val mapOrder = mapRes.answersByTaskId[11L]!!.getJSONArray("ids_order")
        assertEquals(listOf("o2", "o3", "o1"), (0 until mapOrder.length()).map { mapOrder.getString(it) })
    }

    @Test
    fun `answer groups handles array format and inverted item-to-group maps`() {
        val task = groupsTask(12L)

        val invertedRes = parseAiScriptResponse(
            """{"answers": [{"task": 1, "answer": {"a": "G1", "b": "G2", "c": "G1"}}]}""",
            listOf(task),
        )
        val invGroups = invertedRes.answersByTaskId[12L]?.getJSONArray("groups")
        assertNotNull(invGroups)
        assertEquals(2, invGroups!!.length())

        val arrayRes = parseAiScriptResponse(
            """{"answers": [{"task": 1, "answer": [{"group": "G1", "items": ["a", "c"]}, {"group": "G2", "items": ["b"]}]}]}""",
            listOf(task),
        )
        val arrGroups = arrayRes.answersByTaskId[12L]?.getJSONArray("groups")
        assertNotNull(arrGroups)
        assertEquals(2, arrGroups!!.length())
    }

    @Test
    fun `answer match resolves Russian letters and numeric right-hand column`() {
        val task = matchTask(13L)
        val res = parseAiScriptResponse(
            """{"answers": [{"task": 1, "answer": {"а": "2", "б": "1"}}]}""",
            listOf(task),
        )
        val matchObj = res.answersByTaskId[13L]?.getJSONObject("match")
        assertNotNull(matchObj)
        assertEquals("r2", matchObj!!.getJSONArray("l1").getString(0))
        assertEquals("r1", matchObj.getJSONArray("l2").getString(0))
    }

    @Test
    fun `parseBatchHumanSeconds parses multi-section headers and relaxed trailing-comma batch JSON`() {
        val sectioned = """
            ### Тест 1
            ```json
            {"human_minutes": 4, "answers": [{"task": 1, "answer": "a",},]}
            ```
            ### Тест 2
            ```json
            {"human_minutes": 9, "answers": [{"task": 1, "answer": "b"}]}
            ```
        """.trimIndent()
        assertEquals(
            mapOf(0 to 240, 1 to 540),
            CdzHumanTimingHelper.parseBatchHumanSeconds(sectioned, testCount = 2),
        )

        val trailingCommaBatch = """
            Вот ответы по двум тестам:
            ```json
            {
              "tests": [
                { "test": 1, "human_minutes": 5, "answers": [{ "task": 1, "answer": "a", }], },
                { "test": 2, "human_minutes": 11, "answers": [{ "task": 1, "answer": 42, }], },
              ],
            }
            ```
        """.trimIndent()
        assertEquals(
            mapOf(0 to 300, 1 to 660),
            CdzHumanTimingHelper.parseBatchHumanSeconds(trailingCommaBatch, testCount = 2),
        )
        val split = CdzBackgroundSolveService.splitPrefilledAnswersByTest(trailingCommaBatch, testCount = 2)
        assertEquals(2, split.size)
        assertTrue(split[0].contains("\"answer\":\"a\""))
        assertTrue(split[1].contains("42"))
    }

    @Test
    fun `CdzLocalResultCache extractChallengeId handles plain, encoded, and double-encoded URLs`() {
        assertEquals(
            "98765",
            CdzLocalResultCache.extractChallengeId("https://uchebnik.mos.ru/exam/challenge/98765?foo=bar"),
        )
        assertEquals(
            "98765",
            CdzLocalResultCache.extractChallengeId(
                "https://school.mos.ru/api/launcher/v2/launch?activity_url=https%3A%2F%2Fuchebnik.mos.ru%2Fexam%2Fchallenge%2F98765",
            ),
        )
        assertEquals(
            "98765",
            CdzLocalResultCache.extractChallengeId(
                "https://school.mos.ru/api/launcher/v2/launch?activity_url=https%253A%252F%252Fuchebnik.mos.ru%252Fexam%252Fchallenge%252F98765",
            ),
        )
    }
}

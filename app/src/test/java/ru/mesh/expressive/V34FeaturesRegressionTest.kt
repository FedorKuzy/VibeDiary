package ru.mesh.expressive

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonMaterialItem
import ru.mesh.expressive.feature.cdz.CdzTask
import ru.mesh.expressive.feature.cdz.parseAiScriptResponse
import ru.mesh.expressive.ui.viewmodel.filterNextDaysPendingHomeworks
import ru.mesh.expressive.util.CdzSourceKind
import ru.mesh.expressive.util.classifyHomeworkCdz
import ru.mesh.expressive.util.extractExternalDomainLabel
import ru.mesh.expressive.util.isExternalNonMeshCdzUrl
import ru.mesh.expressive.util.isMeshNativeCdzUrl

class V34FeaturesRegressionTest {

    // 1. 7-day pending homework window
    @Test
    fun filterNextDaysPendingHomeworks_respectsWindowAndDoneFlag() {
        val items = listOf(
            HomeworkItem(id = "past", subject = "История", rawTargetDate = "2026-04-09", isDone = false),
            HomeworkItem(id = "today", subject = "Алгебра", rawTargetDate = "2026-04-10", isDone = false),
            HomeworkItem(id = "done", subject = "Физика", rawTargetDate = "2026-04-12", isDone = true),
            HomeworkItem(id = "day7", subject = "Химия", rawTargetDate = "2026-04-17", isDone = false),
            HomeworkItem(id = "day8", subject = "Биология", rawTargetDate = "2026-04-18", isDone = false),
        )
        val filtered = filterNextDaysPendingHomeworks(items, todayIso = "2026-04-10", daysAhead = 7)
        assertEquals(listOf("today", "day7"), filtered.map { it.id })
    }

    // 4. CdzSourceClassifier: MЭШ vs External Non-MЭШ vs Plain HW
    @Test
    fun cdzSourceClassifier_distinguishesMeshExternalAndPlainHomework() {
        assertTrue(isMeshNativeCdzUrl("https://uchebnik.mos.ru/exam/challenge/abc123"))
        assertTrue(isMeshNativeCdzUrl("https://mes-physicon.mos.ru/test/42"))
        assertTrue(isMeshNativeCdzUrl("https://school.mos.ru/launcher/test/99"))
        assertFalse(isExternalNonMeshCdzUrl("https://uchebnik.mos.ru/exam/challenge/abc123"))

        assertTrue(isExternalNonMeshCdzUrl("https://www.yaklass.ru/TestWork/Run/12345"))
        assertTrue(isExternalNonMeshCdzUrl("https://uchi.ru/b2t/student/lesson/123"))
        assertTrue(isExternalNonMeshCdzUrl("https://foxford.ru/trainings/555"))
        assertTrue(isExternalNonMeshCdzUrl("https://docs.google.com/forms/d/e/1FAIpQL/viewform"))
        assertEquals("yaklass.ru", extractExternalDomainLabel("https://www.yaklass.ru/TestWork/Run/12345"))
        assertEquals("uchi.ru", extractExternalDomainLabel("https://uchi.ru/b2t/student/lesson/123"))
        assertEquals("docs.google.com", extractExternalDomainLabel("https://docs.google.com/forms/d/e/1FAIpQL/viewform"))

        val meshHw = HomeworkItem(
            id = "mesh",
            subject = "Физика",
            hasDigitalTest = true,
            testMaterials = listOf(
                LessonMaterialItem(title = "ЦДЗ", url = "https://uchebnik.mos.ru/exam/challenge/xyz")
            )
        )
        assertEquals(CdzSourceKind.MESH_CDZ, classifyHomeworkCdz(meshHw))

        val fizikonHw = HomeworkItem(
            id = "fiz",
            subject = "Физика",
            digitalTestUrl = "https://mes-physicon.mos.ru/launcher/123"
        )
        assertEquals(CdzSourceKind.MESH_CDZ, classifyHomeworkCdz(fizikonHw))

        val externalHw = HomeworkItem(
            id = "ext",
            subject = "Математика",
            hasDigitalTest = true,
            digitalTestUrl = "https://www.yaklass.ru/TestWork/Run/12345"
        )
        assertEquals(CdzSourceKind.EXTERNAL_NON_MESH, classifyHomeworkCdz(externalHw))

        val externalDescHw = HomeworkItem(
            id = "ext_desc",
            subject = "Английский",
            description = "Пройти тест: https://docs.google.com/forms/d/e/1FAIpQL/viewform"
        )
        assertEquals(CdzSourceKind.EXTERNAL_NON_MESH, classifyHomeworkCdz(externalDescHw))

        val plainHw = HomeworkItem(
            id = "plain",
            subject = "Литература",
            description = "Прочитать главу 3 и выписать цитаты"
        )
        assertEquals(CdzSourceKind.NONE, classifyHomeworkCdz(plainHw))
    }

    // 5. CdzAiScriptRunner.parseAiScriptResponse line-script bridge for CdzTask
    @Test
    fun parseAiScriptResponse_bridgesLineNumberedScriptToNativeRestPayloads() {
        val taskSingle = CdzTask(
            id = 101L,
            group = 0,
            order = 0,
            type = "answer/single",
            question = JSONArray(),
            answer = JSONObject()
                .put("answer.type", "answer/single")
                .put(
                    "options",
                    JSONArray()
                        .put(JSONObject().put("id", "opt_a").put("text", "Париж"))
                        .put(JSONObject().put("id", "opt_b").put("text", "Лондон"))
                ),
            serverAnswer = null,
        )

        val taskGapText = CdzTask(
            id = 102L,
            group = 0,
            order = 1,
            type = "answer/gap/text/input",
            question = JSONArray(),
            answer = JSONObject()
                .put("answer.type", "answer/gap/text/input")
                .put(
                    "text_position",
                    JSONArray()
                        .put(JSONObject().put("position_id", "p1").put("text_id", "t1").put("position", 5))
                        .put(JSONObject().put("position_id", "p2").put("text_id", "t1").put("position", 15))
                ),
            serverAnswer = null,
        )

        val taskMatch = CdzTask(
            id = 103L,
            group = 0,
            order = 2,
            type = "answer/match",
            question = JSONArray(),
            answer = JSONObject()
                .put("answer.type", "answer/match")
                .put(
                    "options",
                    JSONArray()
                        .put(JSONObject().put("id", "L1").put("text", "H2O").put("type", "option_type/match/source"))
                        .put(JSONObject().put("id", "L2").put("text", "NaCl").put("type", "option_type/match/source"))
                        .put(JSONObject().put("id", "R1").put("text", "Соль").put("type", "option_type/match/target"))
                        .put(JSONObject().put("id", "R2").put("text", "Вода").put("type", "option_type/match/target"))
                ),
            serverAnswer = null,
        )

        val taskGroups = CdzTask(
            id = 104L,
            group = 0,
            order = 3,
            type = "answer/groups",
            question = JSONArray(),
            answer = JSONObject()
                .put("answer.type", "answer/groups")
                .put(
                    "options",
                    JSONArray()
                        .put(JSONObject().put("id", "G_1").put("text", "Металлы").put("type", "option_type/group"))
                        .put(JSONObject().put("id", "G_2").put("text", "Неметаллы").put("type", "option_type/group"))
                        .put(JSONObject().put("id", "I_1").put("text", "Железо"))
                        .put(JSONObject().put("id", "I_2").put("text", "Медь"))
                        .put(JSONObject().put("id", "I_3").put("text", "Кислород"))
                ),
            serverAnswer = null,
        )

        val taskNumber = CdzTask(
            id = 105L,
            group = 0,
            order = 4,
            type = "answer/number",
            question = JSONArray(),
            answer = JSONObject().put("answer.type", "answer/number"),
            serverAnswer = null,
        )

        val lineScript = """
            1) a
            2) слово1; слово2
            3) 1-b, 2-a
            4) Группа1: a, b; Группа2: c
            5) 42
        """.trimIndent()

        val tasks = listOf(taskSingle, taskGapText, taskMatch, taskGroups, taskNumber)
        val parsed = parseAiScriptResponse(lineScript, tasks)

        assertNull("Expected no parse error, got: ${parsed.error}", parsed.error)
        assertEquals(5, parsed.answersByTaskId.size)

        // Task 1: single -> opt_a
        val ans1 = parsed.answersByTaskId[101L]!!
        assertEquals("answer/single", ans1.getString("@answer_type"))
        assertEquals("opt_a", ans1.getString("id"))

        // Task 2: gap/text/input -> слово1, слово2
        val ans2 = parsed.answersByTaskId[102L]!!
        assertEquals("answer/gap/text/input", ans2.getString("@answer_type"))
        val gapEntries = ans2.getJSONArray("text_input_answer")
        assertEquals(2, gapEntries.length())
        assertEquals("слово1", gapEntries.getJSONObject(0).getJSONArray("input_strings").getString(0))
        assertEquals("слово2", gapEntries.getJSONObject(1).getJSONArray("input_strings").getString(0))

        // Task 3: match -> L1->R2, L2->R1
        val ans3 = parsed.answersByTaskId[103L]!!
        assertEquals("answer/match", ans3.getString("@answer_type"))
        val matchObj = ans3.getJSONObject("match")
        assertEquals("R2", matchObj.getJSONArray("L1").getString(0))
        assertEquals("R1", matchObj.getJSONArray("L2").getString(0))

        // Task 4: groups -> G_1: [I_1, I_2], G_2: [I_3]
        val ans4 = parsed.answersByTaskId[104L]!!
        assertEquals("answer/groups", ans4.getString("@answer_type"))
        val groupsArr = ans4.getJSONArray("groups")
        assertEquals(2, groupsArr.length())
        val groupsById = (0 until groupsArr.length()).associate { i ->
            val obj = groupsArr.getJSONObject(i)
            val idsArr = obj.getJSONArray("options_ids")
            val ids = (0 until idsArr.length()).map { j -> idsArr.getString(j) }
            obj.getString("group_id") to ids
        }
        assertEquals(listOf("I_1", "I_2"), groupsById["G_1"])
        assertEquals(listOf("I_3"), groupsById["G_2"])

        // Task 5: number -> 42
        val ans5 = parsed.answersByTaskId[105L]!!
        assertEquals("answer/number", ans5.getString("@answer_type"))
        assertEquals(42L, ans5.getJSONArray("number").getLong(0))
    }
}

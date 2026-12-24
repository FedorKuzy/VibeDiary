package ru.mesh.expressive.feature.cdz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.repository.CdzResultTaskView

class CdzClassmatesExportFormatterTest {

    private fun q(text: String): JSONArray =
        JSONArray().put(JSONObject().put("type", "content/text").put("text", text))

    @Test
    fun `omits incorrect tasks completely and never emits correctness badges or messenger names`() {
        val correctTask = CdzResultTaskView(
            number = 1,
            status = "CORRECT",
            scoreText = "1/1",
            question = q("Столица России?"),
            answer = JSONObject()
                .put("type", "answer/single")
                .put(
                    "options",
                    JSONArray()
                        .put(JSONObject().put("id", "o1").put("text", "Москва"))
                        .put(JSONObject().put("id", "o2").put("text", "Тула"))
                ),
            userAnswer = JSONObject().put("id", "o1"),
            feedback = JSONObject().put("correctness", "CORRECT"),
        )
        val wrongByStatus = CdzResultTaskView(
            number = 2,
            status = "INCORRECT",
            scoreText = "0/1",
            question = q("Неверное задание по статусу"),
            answer = JSONObject().put("type", "answer/string"),
            userAnswer = JSONObject().put("string", "ошибка"),
            feedback = JSONObject()
                .put("correctness", "INCORRECT")
                .put("correct_answer", JSONObject().put("string", "правильно")),
        )
        val wrongByScore = CdzResultTaskView(
            number = 3,
            status = null,
            scoreText = "0/2",
            question = q("Неверное задание по нулевому баллу"),
            answer = JSONObject().put("type", "answer/number"),
            userAnswer = JSONObject().put("number", "99"),
        )
        val wrongByFlag = CdzResultTaskView(
            number = 4,
            status = null,
            scoreText = null,
            question = q("Неверное по флагу isCorrect"),
            answer = JSONObject().put("type", "answer/string"),
            userAnswer = JSONObject().put("string", "неверно"),
            feedback = JSONObject().put("isCorrect", false),
        )
        val unknownStatusAnswered = CdzResultTaskView(
            number = 5,
            status = null,
            scoreText = null,
            question = q("Задание без статуса проверки"),
            answer = JSONObject().put("type", "answer/free"),
            userAnswer = JSONObject().put("string", "Развёрнутый ответ"),
        )

        val result = CdzClassmatesExportFormatter.format(
            title = "Тест по географии",
            tasks = listOf(correctTask, wrongByStatus, wrongByScore, wrongByFlag, unknownStatusAnswered),
        )

        assertEquals(2, result.includedCount)
        assertEquals(3, result.skippedCount)
        assertTrue(result.text.contains("Тест по географии"))
        assertTrue(result.text.contains("1. Столица России?\nОтвет: Москва"))
        assertTrue(result.text.contains("5. Задание без статуса проверки\nОтвет: Развёрнутый ответ"))

        // Неверные задания полностью отсутствуют
        assertFalse(result.text.contains("Неверное задание по статусу"))
        assertFalse(result.text.contains("Неверное задание по нулевому баллу"))
        assertFalse(result.text.contains("Неверное по флагу isCorrect"))

        // Строгий запрет на пометки верности и упоминания мессенджеров
        val lower = result.text.lowercase()
        assertFalse(result.text.contains("✅"))
        assertFalse(result.text.contains("⚠️"))
        assertFalse(result.text.contains("❌"))
        assertFalse(lower.contains("верно"))
        assertFalse(lower.contains("спорно"))
        assertFalse(lower.contains("telegram"))
        assertFalse(lower.contains("телеграм"))
        assertFalse(lower.contains("вконтакте"))
        assertFalse(lower.contains("мессенджер"))
        assertFalse(Regex("""\bвк\b""").containsMatchIn(lower))
        assertFalse(Regex("""\bvk\b""").containsMatchIn(lower))
    }

    @Test
    fun `formats all supported question types cleanly`() {
        val tasks = listOf(
            // 1. single
            CdzResultTaskView(
                number = 1,
                status = "CORRECT",
                question = q("Выберите планету"),
                answer = JSONObject().put("type", "answer/single").put(
                    "options",
                    JSONArray()
                        .put(JSONObject().put("id", "p1").put("text", "Марс"))
                        .put(JSONObject().put("id", "p2").put("text", "Луна"))
                ),
                userAnswer = JSONObject().put("id", "p1"),
            ),
            // 2. multiple
            CdzResultTaskView(
                number = 2,
                status = "CORRECT",
                question = q("Выберите чётные числа"),
                answer = JSONObject().put("type", "answer/multiple").put(
                    "options",
                    JSONArray()
                        .put(JSONObject().put("id", "n1").put("text", "2"))
                        .put(JSONObject().put("id", "n2").put("text", "3"))
                        .put(JSONObject().put("id", "n3").put("text", "4"))
                ),
                userAnswer = JSONObject().put("ids", JSONArray().put("n3").put("n1")),
            ),
            // 3. number
            CdzResultTaskView(
                number = 3,
                status = "CORRECT",
                question = q("Сколько будет 6 * 7?"),
                answer = JSONObject().put("type", "answer/number"),
                userAnswer = JSONObject().put("number", JSONArray().put("42")),
            ),
            // 4. number/interval
            CdzResultTaskView(
                number = 4,
                status = "CORRECT",
                question = q("Укажите промежуток"),
                answer = JSONObject().put("type", "answer/number/interval"),
                userAnswer = JSONObject().put("from", "1").put("to", "5").put("include_to", false),
            ),
            // 5. string / free
            CdzResultTaskView(
                number = 5,
                status = "CORRECT",
                question = q("Как называется процесс питания растений?"),
                answer = JSONObject().put("type", "answer/string"),
                userAnswer = JSONObject().put("string", JSONArray().put("Фотосинтез")),
            ),
            // 6. match / timeline / rebus
            CdzResultTaskView(
                number = 6,
                status = "CORRECT",
                question = q("Сопоставьте формулы и вещества"),
                answer = JSONObject().put("type", "answer/match").put(
                    "options",
                    JSONArray()
                        .put(JSONObject().put("id", "s1").put("type", "option_type/match/source").put("text", "H2O"))
                        .put(JSONObject().put("id", "t1").put("type", "option_type/match/target").put("text", "Вода"))
                ),
                userAnswer = JSONObject().put("match", JSONObject().put("s1", JSONArray().put("t1"))),
            ),
            // 7. timeline
            CdzResultTaskView(
                number = 7,
                status = "CORRECT",
                question = q("Сопоставьте даты и события"),
                answer = JSONObject().put("type", "answer/match/timeline").put(
                    "options",
                    JSONArray()
                        .put(JSONObject().put("id", "d1").put("type", "option_type/match/timeline/date").put("text", "1961"))
                        .put(JSONObject().put("id", "e1").put("text", "Полёт Гагарина"))
                ),
                userAnswer = JSONObject().put("match", JSONObject().put("d1", JSONArray().put("e1"))),
            ),
            // 8. rebus
            CdzResultTaskView(
                number = 8,
                status = "CORRECT",
                question = q("Разгадайте ребус"),
                answer = JSONObject().put("type", "answer/rebus"),
                userAnswer = JSONObject().put("string", "Алгоритм"),
            ),
            // 9. order
            CdzResultTaskView(
                number = 9,
                status = "CORRECT",
                question = q("Расставьте этапы по порядку"),
                answer = JSONObject().put("type", "answer/order").put(
                    "options",
                    JSONArray()
                        .put(JSONObject().put("id", "a").put("text", "Начало"))
                        .put(JSONObject().put("id", "b").put("text", "Финал"))
                ),
                userAnswer = JSONObject().put("ids_order", JSONArray().put("a").put("b")),
            ),
            // 10. order/multiple
            CdzResultTaskView(
                number = 10,
                status = "CORRECT",
                question = q("Упорядочите внутри групп"),
                answer = JSONObject().put("type", "answer/order/multiple").put(
                    "group_options",
                    JSONArray().put(
                        JSONObject().put("order_group_id", "og1").put(
                            "options",
                            JSONArray()
                                .put(JSONObject().put("id", "x1").put("text", "Альфа"))
                                .put(JSONObject().put("id", "x2").put("text", "Бета"))
                        )
                    )
                ),
                userAnswer = JSONObject().put(
                    "grouped_options",
                    JSONArray().put(
                        JSONObject()
                            .put("order_group_id", "og1")
                            .put("ids_order", JSONArray().put("x1").put("x2"))
                    )
                ),
            ),
            // 11. groups
            CdzResultTaskView(
                number = 11,
                status = "CORRECT",
                question = q("Распределите по группам"),
                answer = JSONObject().put("type", "answer/groups").put(
                    "options",
                    JSONArray()
                        .put(JSONObject().put("id", "g1").put("type", "option_type/group").put("text", "Птицы"))
                        .put(JSONObject().put("id", "o1").put("text", "Пингвин"))
                ),
                userAnswer = JSONObject().put(
                    "groups",
                    JSONArray().put(
                        JSONObject().put("group_id", "g1").put("options_ids", JSONArray().put("o1"))
                    )
                ),
            ),
            // 12. inline
            CdzResultTaskView(
                number = 12,
                status = "CORRECT",
                question = JSONArray().put(
                    JSONObject().put("type", "content/text").put("text_id", "t1").put("text", "Вода замерзает при   °C.")
                ),
                answer = JSONObject().put("type", "answer/inline/choice/single").put(
                    "text_position",
                    JSONArray().put(
                        JSONObject()
                            .put("position_id", "p1")
                            .put("text_id", "t1")
                            .put("position", 19)
                            .put("options", JSONArray().put(JSONObject().put("id", "c1").put("text", "0")))
                    )
                ),
                userAnswer = JSONObject().put(
                    "text_position_answer",
                    JSONArray().put(JSONObject().put("text_id", "t1").put("position_id", "p1").put("id", "c1"))
                ),
            ),
            // 13. gap/text/input
            CdzResultTaskView(
                number = 13,
                status = "CORRECT",
                question = q("Вставьте пропущенное слово"),
                answer = JSONObject().put("type", "answer/gap/text/input").put(
                    "text_position",
                    JSONArray().put(JSONObject().put("position_id", "gp1").put("text_id", "t1").put("position", 5))
                ),
                userAnswer = JSONObject().put(
                    "text_input_answer",
                    JSONArray().put(
                        JSONObject()
                            .put("position_id", "gp1")
                            .put("input_strings", JSONArray().put("гравитация"))
                    )
                ),
            ),
            // 14. table
            CdzResultTaskView(
                number = 14,
                status = "CORRECT",
                question = q("Заполните таблицу"),
                answer = JSONObject().put("type", "answer/table").put(
                    "table",
                    JSONObject()
                        .put("rows", 2)
                        .put("columns", 2)
                        .put("columnHeaders", true)
                        .put("rowHeaders", true)
                        .put(
                            "cells",
                            JSONObject()
                                .put("0", JSONObject().put("0", "Величина").put("1", "Единица"))
                                .put("1", JSONObject().put("0", "Сила тока").put("1", ""))
                        )
                ),
                userAnswer = JSONObject().put(
                    "cells",
                    JSONObject().put("1", JSONObject().put("1", "А"))
                ),
            ),
            // 15. grid
            CdzResultTaskView(
                number = 15,
                status = "CORRECT",
                question = q("Заполните сетку"),
                answer = JSONObject().put("type", "answer/grid").put(
                    "cells",
                    JSONArray()
                        .put(JSONObject().put("row", 0).put("column", 0).put("is_header", true).put("text", "Параметр"))
                        .put(JSONObject().put("row", 0).put("column", 1).put("is_header", true).put("text", "Символ"))
                        .put(JSONObject().put("row", 1).put("column", 0).put("is_header", true).put("text", "Ускорение"))
                        .put(
                            JSONObject()
                                .put("row", 1)
                                .put("column", 1)
                                .put("type", "cell/input")
                                .put("options", JSONArray().put(JSONObject().put("id", "go1").put("text", "g")))
                        )
                ),
                userAnswer = JSONObject().put(
                    "cells",
                    JSONArray().put(JSONObject().put("row", 1).put("column", 1).put("option_id", "go1"))
                ),
            ),
        )

        val result = CdzClassmatesExportFormatter.format("Контрольная", tasks)

        assertEquals(15, result.includedCount)
        assertEquals(0, result.skippedCount)
        assertTrue(result.text.contains("Ответ: Марс"))
        assertTrue(result.text.contains("- 2\n- 4"))
        assertTrue(result.text.contains("Ответ: 42"))
        assertTrue(result.text.contains("Ответ: [1; 5)"))
        assertTrue(result.text.contains("Ответ: Фотосинтез"))
        assertTrue(result.text.contains("H2O → Вода"))
        assertTrue(result.text.contains("1961 → Полёт Гагарина"))
        assertTrue(result.text.contains("Ответ: Алгоритм"))
        assertTrue(result.text.contains("- 1) Начало\n- 2) Финал"))
        assertTrue(result.text.contains("Группа 1: Альфа → Бета"))
        assertTrue(result.text.contains("Птицы: Пингвин"))
        assertTrue(result.text.contains("1) 0"))
        assertTrue(result.text.contains("1) гравитация"))
        assertTrue(result.text.contains("Сила тока · Единица: А"))
        assertTrue(result.text.contains("Ускорение · Символ: g"))
    }

    @Test
    fun `returns empty text when all tasks are wrong or unanswered`() {
        val tasks = listOf(
            CdzResultTaskView(
                number = 1,
                status = "INCORRECT",
                scoreText = "0/1",
                question = q("Вопрос 1"),
                answer = JSONObject().put("type", "answer/string"),
                userAnswer = JSONObject().put("string", "неверно"),
            ),
            CdzResultTaskView(
                number = 2,
                status = null,
                question = q("Вопрос 2 без ответа"),
                answer = JSONObject().put("type", "answer/string"),
                userAnswer = null,
            ),
        )
        val result = CdzClassmatesExportFormatter.format("Пустой результат", tasks)
        assertEquals("", result.text)
        assertEquals(0, result.includedCount)
        assertEquals(2, result.skippedCount)
    }
}

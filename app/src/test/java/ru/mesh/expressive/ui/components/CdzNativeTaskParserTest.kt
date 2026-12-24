package ru.mesh.expressive.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.util.CdzMultiQuestHelper
import ru.mesh.expressive.util.QuestPackEntry

class CdzNativeTaskParserTest {

    @Test
    fun `parseNativeCdzTasksFromPayload assigns sequential numbers and strips noise`() {
        val rawPayload = """
            {
              "tasks": [
                {
                  "taskNum": "1",
                  "groupTitle": "Блок 0",
                  "answerType": "answer/string",
                  "text": "Исключите лишнее слово. nolimits"
                },
                {
                  "taskNum": "1",
                  "groupTitle": "Блок 0",
                  "answerType": "answer/single",
                  "text": "Выберите правильный ответ.",
                  "options": [
                    { "id": "optA", "label": "a", "text": "Вариант 1" },
                    { "id": "optB", "label": "b", "text": "Вариант 2" }
                  ],
                  "imageTags": ["Изображение 1"]
                }
              ]
            }
        """.trimIndent()

        val parsed = parseNativeCdzTasksFromPayload(rawPayload)
        assertEquals(2, parsed.size)

        assertEquals("1", parsed[0].number)
        assertEquals("", parsed[0].groupTitle)
        assertEquals("Краткий ответ", parsed[0].typeLabel)
        assertFalse(parsed[0].questionText.contains("nolimits", ignoreCase = true))

        assertEquals("2", parsed[1].number)
        assertEquals("Один вариант", parsed[1].typeLabel)
        assertEquals(2, parsed[1].options.size)
        assertEquals(listOf("Изображение 1"), parsed[1].imageTags)
    }

    @Test
    fun `buildCdzAutofillJs includes duplicate-number guard and confirmAnswers toggle`() {
        val answers = listOf(
            ParsedCdzAnswer(taskNumber = "1", rawAnswer = "слово", values = listOf("слово"))
        )
        val jsConfirm = buildCdzAutofillJs(nonce = "n1", answers = answers, confirmAnswers = true)
        assertTrue(jsConfirm.contains("CONFIRM_ANSWERS = true"))
        assertTrue(jsConfirm.contains("var seqKey = String(i + 1)"))
        assertTrue(jsConfirm.contains("if (tNum && !byNum[tNum])"))

        val jsNoConfirm = buildCdzAutofillJs(nonce = "n2", answers = answers, confirmAnswers = false)
        assertTrue(jsNoConfirm.contains("CONFIRM_ANSWERS = false"))
    }

    @Test
    fun `parseNativeCdzTasksFromPayload parses groupsData, tableData, word bank gaps, and cleans image filenames`() {
        val rawPayload = """
            {
              "tasks": [
                {
                  "number": "1",
                  "answerType": "answer/gap/match/text",
                  "text": "Вставьте слова: [Пропуск 1] и [Пропуск 2]. [Изображение 1: photo_123456_hash.jpg]",
                  "options": [
                    { "text": "глагол", "imageTag": "" },
                    { "text": "существительное", "imageTag": "" }
                  ],
                  "gaps": [
                    { "positionIndex": 1, "options": [] },
                    { "positionIndex": 2, "options": [] }
                  ]
                },
                {
                  "number": "2",
                  "answerType": "answer/groups",
                  "text": "Распределите элементы по группам",
                  "groupsData": {
                    "categories": [{ "text": "Металлы" }, { "text": "Неметаллы" }],
                    "items": [{ "text": "Железо" }, { "text": "Кислород" }]
                  }
                },
                {
                  "number": "3",
                  "answerType": "answer/grid",
                  "text": "Заполните таблицу",
                  "tableData": {
                    "rows": [["Страна", "Столица"], ["Россия", "[Ввод 2:2]"]],
                    "cellOptions": [{ "cell": "[2:2]", "options": [{ "text": "Москва" }, { "text": "Тула" }] }]
                  }
                }
              ]
            }
        """.trimIndent()

        val tasks = parseNativeCdzTasksFromPayload(rawPayload)
        assertEquals(3, tasks.size)

        assertTrue(tasks[0].questionText.contains("[Изображение 1]"))
        assertFalse(tasks[0].questionText.contains("photo_123456_hash.jpg"))
        assertEquals(2, tasks[0].gaps.size)
        assertEquals(2, tasks[0].options.size)
        assertEquals("Вставка слов", tasks[0].typeLabel)

        assertNotNull(tasks[1].groupsData)
        assertEquals(2, tasks[1].groupsData!!.categories.size)
        assertEquals(2, tasks[1].groupsData!!.items.size)
        assertEquals("По группам", tasks[1].typeLabel)

        assertNotNull(tasks[2].tableData)
        assertEquals(2, tasks[2].tableData!!.rows.size)
        assertEquals(1, tasks[2].tableData!!.cellOptions.size)
        assertEquals("[2:2]", tasks[2].tableData!!.cellOptions[0].cell)
    }

    @Test
    fun `splitMultiTestAnswers splits combined AI response per quest header and fallback reset`() {
        val entries = listOf(
            QuestPackEntry(workId = "w1", title = "Дроби", launchUrl = "https://u/1", taskCount = 2, formattedTasksText = ""),
            QuestPackEntry(workId = "w2", title = "Глаголы", launchUrl = "https://u/2", taskCount = 2, formattedTasksText = "")
        )

        val responseWithHeaders = """
            Вот решения:
            ```text
            === Тест 1 ===
            1) a
            2) 0.5; 1.25

            === Тест 2 ===
            1) бежать; прыгать
            2) Группа1: слово1
            ```
        """.trimIndent()

        val split1 = CdzMultiQuestHelper.splitMultiTestAnswers(responseWithHeaders, entries)
        assertEquals("1) a\n2) 0.5; 1.25", split1["w1"])
        assertEquals("1) бежать; прыгать\n2) Группа1: слово1", split1["w2"])

        val responseWithResetOnly = """
            1) a
            2) b
            1) Москва; 1917
        """.trimIndent()
        val split2 = CdzMultiQuestHelper.splitMultiTestAnswers(responseWithResetOnly, entries)
        assertEquals("1) a\n2) b", split2["w1"])
        assertEquals("1) Москва; 1917", split2["w2"])
    }
}

package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ru.mesh.expressive.data.repository.CdzResultException
import ru.mesh.expressive.data.repository.CdzResultRepository
import ru.mesh.expressive.util.MoskvenokQrScheduleConfig
import ru.mesh.expressive.util.MoskvenokQrScheduleStore
import java.util.Calendar

class V35FeaturesRegressionTest {

    // 1. CdzResultRepository: parseResultJson, isRetryableHttpCode, isHtmlResponse
    @Test
    fun cdzResultRepository_parsesGroupedResultsAndStringDoubleAttemptInfo() {
        val groupedJson = """
            {
              "attempt_info": {
                "got_score": "8,5",
                "max_score": 10.0,
                "time_duration": "125000",
                "complete_attempt": "2026-04-10T14:30:45+03:00",
                "attempt_num": "2",
                "amount_correct_answer": "4.0",
                "amount_partially_correct_answer": 1,
                "amount_wrong_answer": "0",
                "amount_missed_answer": 0,
                "amount_waiting_review_answer": "1"
              },
              "results": [
                {
                  "test_group_num": 2,
                  "challenge_tasks": [
                    {
                      "id": 202,
                      "task_order": 1,
                      "score": "1.5",
                      "max_score": "2",
                      "status": "AWAIT_FOR_REVIEW",
                      "question_elements": [{"text": "Вопрос 2"}],
                      "answer": {"type": "answer/text"},
                      "user_answer": {"text": "Мой ответ"},
                      "answer_feedback": {"correctness": "AWAIT_FOR_REVIEW", "teacher_comment": "На проверке"}
                    }
                  ]
                },
                {
                  "test_group_num": 1,
                  "challenge_tasks": [
                    {
                      "id": 101,
                      "task_order": 0,
                      "score": 1,
                      "max_score": 1,
                      "question_elements": [{"text": "Вопрос 1"}],
                      "answer": {"type": "answer/single"},
                      "user_answer": {"id": "opt_1"},
                      "answer_feedback": {"correctness": "CORRECT", "comment": "Отлично!"}
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val result = CdzResultRepository.parseResultJson(groupedJson)
        val info = result.info
        assertNotNull(info)
        assertEquals("8.5/10", info!!.scoreText)
        assertEquals("2:05", info.durationText)
        assertEquals("2026-04-10 14:30:45", info.completedAt)
        assertEquals(2, info.attemptNum)
        assertEquals(4, info.amountCorrect)
        assertEquals(1, info.amountPartiallyCorrect)
        assertEquals(0, info.amountWrong)
        assertEquals(0, info.amountMissed)
        assertEquals(1, info.amountWaiting)

        assertEquals(2, result.tasks.size)
        // Sorted by groupOrder (group 1 before group 2)
        val first = result.tasks[0]
        assertEquals(1, first.number)
        assertEquals("CORRECT", first.status)
        assertEquals("1/1", first.scoreText)
        assertFalse(first.awaitingReview)
        assertEquals("Отлично!", first.feedbackText)

        val second = result.tasks[1]
        assertEquals(2, second.number)
        assertEquals("AWAIT_FOR_REVIEW", second.status)
        assertEquals("1.5/2", second.scoreText)
        assertTrue(second.awaitingReview)
        assertEquals("На проверке", second.feedbackText)
    }

    @Test
    fun cdzResultRepository_parsesFlatTaskLists() {
        val rootArrayJson = """
            [
              {
                "id": 302,
                "task_order": 2,
                "score": 0,
                "max_score": 1,
                "question_elements": [{"text": "Второй"}],
                "answer": {"type": "answer/number"},
                "user_answer": 42,
                "answer_feedback": {"correctness": "INCORRECT"}
              },
              {
                "id": 301,
                "task_order": 1,
                "score": 1,
                "max_score": 1,
                "question_elements": [{"text": "Первый"}],
                "answer": {"type": "answer/number"},
                "user_answer": 7,
                "answer_feedback": {"correctness": "CORRECT"}
              }
            ]
        """.trimIndent()

        val arrayResult = CdzResultRepository.parseResultJson(rootArrayJson)
        assertNull(arrayResult.info)
        assertEquals(2, arrayResult.tasks.size)
        assertEquals("CORRECT", arrayResult.tasks[0].status)
        assertEquals("7", arrayResult.tasks[0].userAnswer?.optString("value"))
        assertEquals("INCORRECT", arrayResult.tasks[1].status)
        assertEquals("42", arrayResult.tasks[1].userAnswer?.optString("value"))

        val wrappedFlatJson = """
            {
              "tasks": [
                {
                  "id": "flat-1",
                  "question_elements": "Просто текст вопроса",
                  "answer": {"type": "answer/text"},
                  "user_answer": "Ответ ученика"
                }
              ]
            }
        """.trimIndent()

        val wrappedResult = CdzResultRepository.parseResultJson(wrappedFlatJson)
        assertEquals(1, wrappedResult.tasks.size)
        assertEquals("Просто текст вопроса", wrappedResult.tasks[0].question.getJSONObject(0).getString("text"))
        assertEquals("Ответ ученика", wrappedResult.tasks[0].userAnswer?.optString("text"))
    }

    @Test
    fun cdzResultRepository_htmlResponseAndRetryableCodes() {
        assertTrue(CdzResultRepository.isHtmlResponse("<!DOCTYPE html><html><body>Login</body></html>"))
        assertTrue(CdzResultRepository.isHtmlResponse("   <html><body>Redirect</body></html>"))
        assertFalse(CdzResultRepository.isHtmlResponse("""{"results": []}"""))
        assertFalse(CdzResultRepository.isHtmlResponse("[]"))

        try {
            CdzResultRepository.parseResultJson("  <!DOCTYPE html><html><body>Auth required</body></html>")
            fail("Expected CdzResultException for HTML response")
        } catch (expected: CdzResultException) {
            assertTrue(expected.message.orEmpty().contains("Сессия МЭШ истекла"))
        }

        assertTrue(CdzResultRepository.isRetryableHttpCode(202))
        assertTrue(CdzResultRepository.isRetryableHttpCode(404))
        assertTrue(CdzResultRepository.isRetryableHttpCode(429))
        assertTrue(CdzResultRepository.isRetryableHttpCode(500))
        assertTrue(CdzResultRepository.isRetryableHttpCode(502))
        assertTrue(CdzResultRepository.isRetryableHttpCode(503))
        assertFalse(CdzResultRepository.isRetryableHttpCode(200))
        assertFalse(CdzResultRepository.isRetryableHttpCode(400))
        assertFalse(CdzResultRepository.isRetryableHttpCode(401))
        assertFalse(CdzResultRepository.isRetryableHttpCode(403))
    }

    // 2. Moskvenok QR Schedule Store: schedule windows, midnight wrap, weekdays, formatting, persistence
    @Test
    fun moskvenokQrScheduleStore_windowMatchingAndMidnightWrap() {
        val defaultCfg = MoskvenokQrScheduleConfig()
        assertTrue(defaultCfg.autoRefreshOnAppOpen)
        assertFalse(defaultCfg.autoOpenEnabled)
        assertEquals(7 * 60 + 30, defaultCfg.entryStartMinutes)
        assertEquals(9 * 60 + 0, defaultCfg.entryEndMinutes)
        assertFalse(defaultCfg.exitWindowEnabled)
        assertEquals(13 * 60 + 30, defaultCfg.exitStartMinutes)
        assertEquals(16 * 60 + 0, defaultCfg.exitEndMinutes)
        assertTrue(defaultCfg.weekdaysOnly)

        // Disabled config never auto-opens
        assertFalse(MoskvenokQrScheduleStore.isWithinScheduleWindow(defaultCfg, Calendar.MONDAY, 8 * 60))

        // Enabled weekday entry window (07:30 - 09:00 inclusive)
        val entryCfg = defaultCfg.copy(autoOpenEnabled = true)
        assertFalse(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryCfg, Calendar.MONDAY, 7 * 60 + 29))
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryCfg, Calendar.MONDAY, 7 * 60 + 30))
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryCfg, Calendar.WEDNESDAY, 8 * 60 + 15))
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryCfg, Calendar.FRIDAY, 9 * 60 + 0))
        assertFalse(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryCfg, Calendar.FRIDAY, 9 * 60 + 1))

        // Weekends blocked when weekdaysOnly == true
        assertFalse(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryCfg, Calendar.SATURDAY, 8 * 60))
        assertFalse(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryCfg, Calendar.SUNDAY, 8 * 60))

        // Weekends allowed when weekdaysOnly == false
        val allDaysCfg = entryCfg.copy(weekdaysOnly = false)
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(allDaysCfg, Calendar.SATURDAY, 8 * 60))
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(allDaysCfg, Calendar.SUNDAY, 8 * 60))

        // Exit window (13:30 - 16:00) only active when exitWindowEnabled == true
        assertFalse(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryCfg, Calendar.TUESDAY, 14 * 60))
        val entryAndExitCfg = entryCfg.copy(exitWindowEnabled = true)
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryAndExitCfg, Calendar.TUESDAY, 13 * 60 + 30))
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryAndExitCfg, Calendar.TUESDAY, 15 * 60))
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryAndExitCfg, Calendar.TUESDAY, 16 * 60))
        assertFalse(MoskvenokQrScheduleStore.isWithinScheduleWindow(entryAndExitCfg, Calendar.TUESDAY, 16 * 60 + 1))

        // Midnight-wrap interval (23:00 - 01:00)
        val wrapCfg = entryCfg.copy(
            entryStartMinutes = 23 * 60,
            entryEndMinutes = 1 * 60,
            weekdaysOnly = false,
        )
        assertFalse(MoskvenokQrScheduleStore.isWithinScheduleWindow(wrapCfg, Calendar.MONDAY, 22 * 60 + 59))
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(wrapCfg, Calendar.MONDAY, 23 * 60))
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(wrapCfg, Calendar.MONDAY, 23 * 60 + 45))
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(wrapCfg, Calendar.TUESDAY, 0))
        assertTrue(MoskvenokQrScheduleStore.isWithinScheduleWindow(wrapCfg, Calendar.TUESDAY, 1 * 60))
        assertFalse(MoskvenokQrScheduleStore.isWithinScheduleWindow(wrapCfg, Calendar.TUESDAY, 1 * 60 + 1))
    }

    @Test
    fun moskvenokQrScheduleStore_formatMinutesAndInMemoryPersistence() {
        assertEquals("00:00", MoskvenokQrScheduleStore.formatMinutesHm(0))
        assertEquals("07:30", MoskvenokQrScheduleStore.formatMinutesHm(7 * 60 + 30))
        assertEquals("09:00", MoskvenokQrScheduleStore.formatMinutesHm(9 * 60))
        assertEquals("13:30", MoskvenokQrScheduleStore.formatMinutesHm(13 * 60 + 30))
        assertEquals("23:59", MoskvenokQrScheduleStore.formatMinutesHm(23 * 60 + 59))
        assertEquals("00:00", MoskvenokQrScheduleStore.formatMinutesHm(24 * 60))
        assertEquals("23:30", MoskvenokQrScheduleStore.formatMinutesHm(-30))
        assertEquals("ru.mesh.vibediary.ACTION_OPEN_MOSKVENOK_QR", MoskvenokQrScheduleStore.ACTION_OPEN_MOSKVENOK_QR)

        MoskvenokQrScheduleStore.resetForTests()
        try {
            val saved = MoskvenokQrScheduleConfig(
                autoRefreshOnAppOpen = false,
                autoOpenEnabled = true,
                entryStartMinutes = 8 * 60,
                entryEndMinutes = 8 * 60 + 45,
                exitWindowEnabled = true,
                exitStartMinutes = 14 * 60,
                exitEndMinutes = 15 * 60,
                weekdaysOnly = true,
            )
            MoskvenokQrScheduleStore.save(null, saved)
            assertEquals(saved, MoskvenokQrScheduleStore.load(null))

            val mondayMorning = Calendar.getInstance().apply {
                set(Calendar.YEAR, 2026)
                set(Calendar.MONTH, Calendar.APRIL)
                set(Calendar.DAY_OF_MONTH, 13) // Monday
                set(Calendar.HOUR_OF_DAY, 8)
                set(Calendar.MINUTE, 15)
            }
            val saturdayMorning = Calendar.getInstance().apply {
                set(Calendar.YEAR, 2026)
                set(Calendar.MONTH, Calendar.APRIL)
                set(Calendar.DAY_OF_MONTH, 18) // Saturday
                set(Calendar.HOUR_OF_DAY, 8)
                set(Calendar.MINUTE, 15)
            }
            assertTrue(MoskvenokQrScheduleStore.shouldAutoOpenNow(null, mondayMorning))
            assertFalse(MoskvenokQrScheduleStore.shouldAutoOpenNow(null, saturdayMorning))
        } finally {
            MoskvenokQrScheduleStore.resetForTests()
        }
    }
}

package ru.mesh.expressive.util

import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshFullMonitorNotificationTest {

    // ==================== 1. ADAPTIVE POLL INTERVAL ====================

    @Test
    fun `resolveEffectivePollIntervalMinutes uses fast interval in daytime and slows down overnight and in quiet hours`() {
        // Active daytime (07:30..21:30)
        assertEquals(2, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 2, hourOfDay = 10))
        assertEquals(2, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 2, hourOfDay = 7, minuteOfHour = 30))
        assertEquals(2, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 2, hourOfDay = 21, minuteOfHour = 29))
        assertEquals(5, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 5, hourOfDay = 14, minuteOfHour = 15))

        // Lower bound clamp (min 2 min)
        assertEquals(2, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 1, hourOfDay = 12))
        assertEquals(2, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 0, hourOfDay = 12))

        // Overnight (21:30..07:30) automatically relaxes to 30 min
        assertEquals(30, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 2, hourOfDay = 21, minuteOfHour = 30))
        assertEquals(30, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 2, hourOfDay = 23, minuteOfHour = 0))
        assertEquals(30, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 2, hourOfDay = 3, minuteOfHour = 15))
        assertEquals(30, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 5, hourOfDay = 7, minuteOfHour = 29))

        // Quiet hours (22:00..08:00) also relax to 30 min even between 07:30 and 08:00
        assertEquals(
            30,
            MarksNotificationManager.resolveEffectivePollIntervalMinutes(
                configuredMin = 2,
                hourOfDay = 7,
                minuteOfHour = 45,
                quietHoursEnabled = true
            )
        )
        assertEquals(
            2,
            MarksNotificationManager.resolveEffectivePollIntervalMinutes(
                configuredMin = 2,
                hourOfDay = 7,
                minuteOfHour = 45,
                quietHoursEnabled = false
            )
        )
        assertEquals(
            2,
            MarksNotificationManager.resolveEffectivePollIntervalMinutes(
                configuredMin = 2,
                hourOfDay = 8,
                minuteOfHour = 0,
                quietHoursEnabled = true
            )
        )

        // Larger user interval is preserved overnight (never sped up)
        assertEquals(60, MarksNotificationManager.resolveEffectivePollIntervalMinutes(configuredMin = 60, hourOfDay = 23))
    }

    // ==================== 2. FINAL / ATTESTATION MARKS ====================

    @Test
    fun `parseMeshFeedEvent formats create_final_mark and update_final_mark as high priority Russian heads-up`() {
        val createJson = JsonObject().apply {
            addProperty("id", "fm_1")
            addProperty("event_type", "create_final_mark")
            addProperty("subject_name", "Алгебра")
            addProperty("new_mark_value", "5")
            addProperty("period_name", "1 полугодие")
        }
        val parsedCreate = MarksNotificationManager.parseMeshFeedEvent(createJson)
        assertNotNull(parsedCreate)
        assertEquals(MeshFeedEventCategory.FINAL_MARK, parsedCreate!!.category)
        assertEquals(MarksNotificationManager.CHANNEL_MESH_EVENTS, parsedCreate.channel)
        assertEquals("MARKS", parsedCreate.openTab)
        assertTrue(parsedCreate.highPriority)
        assertEquals("Итоговая оценка • Алгебра: 5", parsedCreate.title)
        assertTrue(parsedCreate.expandedBody.contains("1 полугодие"))

        val updateJson = JsonObject().apply {
            addProperty("id", "fm_2")
            addProperty("event_type", "update_final_mark")
            addProperty("subject_name", "Физика")
            addProperty("old_mark_value", "4")
            addProperty("new_mark_value", "5")
        }
        val parsedUpdate = MarksNotificationManager.parseMeshFeedEvent(updateJson)
        assertNotNull(parsedUpdate)
        assertEquals("Итоговая оценка • Физика: 4 → 5", parsedUpdate!!.title)

        // Respects notifyFinal = false
        assertNull(MarksNotificationManager.parseMeshFeedEvent(createJson, notifyFinal = false))
    }

    // ==================== 3. HOMEWORK & CDZ ====================

    @Test
    fun `parseMeshFeedEvent formats create_homework with description and due date`() {
        val hwJson = JsonObject().apply {
            addProperty("id", "hw_101")
            addProperty("event_type", "create_homework")
            addProperty("subject_name", "Физика")
            addProperty("new_hw_description", "Параграф 14, решить задачи 1–3")
            addProperty("new_date_prepared_for", "2026-12-26T00:00:00")
        }
        val parsed = MarksNotificationManager.parseMeshFeedEvent(hwJson)
        assertNotNull(parsed)
        assertEquals(MeshFeedEventCategory.HOMEWORK, parsed!!.category)
        assertEquals(MarksNotificationManager.CHANNEL_MESH_EVENTS, parsed.channel)
        assertEquals("HOMEWORK", parsed.openTab)
        assertEquals("Новое ДЗ • Физика", parsed.title)
        assertTrue(parsed.expandedBody.contains("Параграф 14, решить задачи 1–3"))
        assertTrue(parsed.expandedBody.contains("Сдать до 26.12"))
    }

    // ==================== 4. SCHEDULE / LESSON CHANGES ====================

    @Test
    fun `parseMeshFeedEvent formats cancel_lesson and update_lesson with room, time and comment`() {
        val cancelJson = JsonObject().apply {
            addProperty("id", "ls_55")
            addProperty("event_type", "cancel_lesson")
            addProperty("subject_name", "История")
            addProperty("lesson_date", "2026-12-25")
            addProperty("lesson_time", "10:15")
            addProperty("room_number", "304")
            addProperty("comment", "Учитель на конференции")
        }
        val parsed = MarksNotificationManager.parseMeshFeedEvent(cancelJson)
        assertNotNull(parsed)
        assertEquals(MeshFeedEventCategory.SCHEDULE, parsed!!.category)
        assertEquals("SCHEDULE", parsed.openTab)
        assertEquals("Отмена урока • История", parsed.title)
        assertTrue(parsed.expandedBody.contains("25.12, 10:15"))
        assertTrue(parsed.expandedBody.contains("Каб. 304"))
        assertTrue(parsed.expandedBody.contains("Учитель на конференции"))

        val updateRoomJson = JsonObject().apply {
            addProperty("id", "ls_56")
            addProperty("event_type", "update_lesson")
            addProperty("subject_name", "География")
            addProperty("old_room_number", "201")
            addProperty("new_room_number", "405")
        }
        val parsedUpdate = MarksNotificationManager.parseMeshFeedEvent(updateRoomJson)
        assertNotNull(parsedUpdate)
        assertEquals("Изменение урока • География", parsedUpdate!!.title)
        assertTrue(parsedUpdate.expandedBody.contains("Каб. 201 → 405"))

        // Respects notifySchedule = false
        assertNull(MarksNotificationManager.parseMeshFeedEvent(cancelJson, notifySchedule = false))
    }

    // ==================== 5. ATTENDANCE / ABSENCES / LATENESS ====================

    @Test
    fun `parseMeshFeedEvent formats create_absence for absence and lateness`() {
        val absenceJson = JsonObject().apply {
            addProperty("id", "ab_1")
            addProperty("event_type", "create_absence")
            addProperty("subject_name", "Алгебра")
            addProperty("lesson_date", "2026-12-24")
        }
        val parsedAbs = MarksNotificationManager.parseMeshFeedEvent(absenceJson)
        assertNotNull(parsedAbs)
        assertEquals(MeshFeedEventCategory.ATTENDANCE, parsedAbs!!.category)
        assertEquals("ATTENDANCE", parsedAbs.openTab)
        assertEquals("Посещаемость • Алгебра: Отсутствовал", parsedAbs.title)
        assertTrue(parsedAbs.expandedBody.contains("Дата: 24.12"))

        val lateJson = JsonObject().apply {
            addProperty("id", "ab_2")
            addProperty("event_type", "create_absence")
            addProperty("subject_name", "Русский язык")
            addProperty("status", "late")
            addProperty("late_minutes", "10")
        }
        val parsedLate = MarksNotificationManager.parseMeshFeedEvent(lateJson)
        assertNotNull(parsedLate)
        assertEquals("Посещаемость • Русский язык: Опоздание (10 мин)", parsedLate!!.title)
    }

    // ==================== 6. MOSKVENOK / TURNSTILE / CAFETERIA ====================

    @Test
    fun `parseMeshFeedEvent formats turnstile_in, turnstile_out and cafeteria charge`() {
        val turnstileIn = JsonObject().apply {
            addProperty("id", "msk_1")
            addProperty("event_type", "turnstile_in")
            addProperty("datetime", "2026-12-24T08:15:00")
            addProperty("building_name", "Школа №1535, корпус 1")
        }
        val parsedIn = MarksNotificationManager.parseMeshFeedEvent(turnstileIn)
        assertNotNull(parsedIn)
        assertEquals(MeshFeedEventCategory.MOSKVENOK, parsedIn!!.category)
        assertEquals("MOSKVENOK", parsedIn.openTab)
        assertEquals("Москвёнок: Вход в школу", parsedIn.title)
        assertTrue(parsedIn.expandedBody.contains("08:15"))
        assertTrue(parsedIn.expandedBody.contains("Школа №1535"))

        val turnstileOut = JsonObject().apply {
            addProperty("id", "msk_2")
            addProperty("event_type", "turnstile_out")
            addProperty("datetime", "2026-12-24T14:40:00")
        }
        val parsedOut = MarksNotificationManager.parseMeshFeedEvent(turnstileOut)
        assertNotNull(parsedOut)
        assertEquals("Москвёнок: Выход из школы", parsedOut!!.title)

        val mealJson = JsonObject().apply {
            addProperty("id", "msk_3")
            addProperty("event_type", "meal_purchase")
            addProperty("dish_name", "Комплексный обед")
            addProperty("amount", "185")
            addProperty("balance", "640")
        }
        val parsedMeal = MarksNotificationManager.parseMeshFeedEvent(mealJson)
        assertNotNull(parsedMeal)
        assertEquals(MeshFeedEventCategory.MOSKVENOK, parsedMeal!!.category)
        assertEquals("MEALS", parsedMeal.openTab)
        assertEquals("Москвёнок: Списание в буфете", parsedMeal.title)
        assertTrue(parsedMeal.expandedBody.contains("Комплексный обед"))
        assertTrue(parsedMeal.expandedBody.contains("185 ₽"))
        assertTrue(parsedMeal.expandedBody.contains("640 ₽"))
    }

    // ==================== 7. UNKNOWN FUTURE CATCH-ALL & NOISE FILTER ====================

    @Test
    fun `parseMeshFeedEvent handles unknown custom_olympiad_invite catch-all and drops empty metadata noise`() {
        val unknownWithSubj = JsonObject().apply {
            addProperty("id", "unk_1")
            addProperty("event_type", "custom_olympiad_invite")
            addProperty("subject_name", "Информатика")
            addProperty("title", "Приглашение на олимпиаду")
            addProperty("message", "Региональный этап ВсОШ пройдёт 15 января")
            addProperty("teacher_name", "Иванов И.И.")
        }
        val parsed = MarksNotificationManager.parseMeshFeedEvent(unknownWithSubj)
        assertNotNull(parsed)
        assertEquals(MeshFeedEventCategory.OTHER, parsed!!.category)
        assertEquals(MarksNotificationManager.CHANNEL_MESH_EVENTS, parsed.channel)
        assertEquals("МЭШ • Информатика", parsed.title)
        assertTrue(parsed.expandedBody.contains("Приглашение на олимпиаду"))
        assertTrue(parsed.expandedBody.contains("Региональный этап ВсОШ пройдёт 15 января"))
        assertTrue(parsed.expandedBody.contains("От: Иванов И.И."))

        // Empty metadata-only event must be silently ignored (zero spam)
        val noiseJson = JsonObject().apply {
            addProperty("id", "noise_1")
            addProperty("event_type", "internal_sync_heartbeat")
            addProperty("datetime", "2026-12-24T12:00:00")
        }
        assertNull(MarksNotificationManager.parseMeshFeedEvent(noiseJson))

        // When notifyAllMeshEvents is disabled, unknown / HW / Moskvenok events are muted,
        // while explicit final marks and schedule toggles still work
        assertNull(MarksNotificationManager.parseMeshFeedEvent(unknownWithSubj, notifyAllMeshEvents = false))
    }
}

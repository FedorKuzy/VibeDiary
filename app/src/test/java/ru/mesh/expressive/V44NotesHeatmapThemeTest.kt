package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonMaterialItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.util.StudyNoteScope
import ru.mesh.expressive.util.StudyNotesStore
import ru.mesh.expressive.util.TestLoadLevel
import ru.mesh.expressive.util.ThemePresetShareCodec
import ru.mesh.expressive.util.VibeBackupManager
import ru.mesh.expressive.util.VibeBackupPayload
import ru.mesh.expressive.util.computeWeekTestHeatmap
import ru.mesh.expressive.util.decodeThemeCode
import ru.mesh.expressive.util.encodeThemeCode

class V44NotesHeatmapThemeTest {

    @Before
    fun setUp() {
        StudyNotesStore.clearInMemory()
    }

    // -------------------------------------------------------------------------
    // #2 Test Heatmap Helper
    // -------------------------------------------------------------------------

    @Test
    fun `computeWeekTestHeatmap classifies calm moderate and heavy days accurately`() {
        val weekSchedule = mapOf(
            "2026-10-14" to listOf(
                LessonScheduleItem(id = "l3", subject = "Алгебра", date = "2026-10-14"),
                LessonScheduleItem(id = "l4", subject = "Русский язык", date = "2026-10-14"),
            ),
            "2026-10-12" to listOf(
                LessonScheduleItem(id = "l1", subject = "История", date = "2026-10-12"),
            ),
            "2026-10-13" to listOf(
                LessonScheduleItem(
                    id = "l2",
                    subject = "Физика",
                    date = "2026-10-13",
                    testMaterials = listOf(LessonMaterialItem(title = "ЦДЗ по механике")),
                ),
            ),
        )

        val homeworks = listOf(
            HomeworkItem(
                id = "hw1",
                subject = "История",
                description = "Прочитать параграф 12 и ответить на вопросы",
                rawTargetDate = "2026-10-12",
            ),
            HomeworkItem(
                id = "hw2",
                subject = "Алгебра",
                description = "Подготовка к контрольной работе по квадратным уравнениям",
                rawTargetDate = "2026-10-14",
            ),
            HomeworkItem(
                id = "hw3",
                subject = "Русский язык",
                description = "Написать диктант по теме причастия",
                rawTargetDate = "2026-10-14",
            ),
        )

        val heatmap = computeWeekTestHeatmap(
            weekSchedule = weekSchedule,
            homeworks = homeworks,
            subjectSummaries = emptyList(),
        )

        assertEquals(listOf("2026-10-12", "2026-10-13", "2026-10-14"), heatmap.map { it.dateIso })

        assertEquals(TestLoadLevel.CALM, heatmap[0].level)
        assertTrue(heatmap[0].triggers.isEmpty())

        assertEquals(TestLoadLevel.MODERATE, heatmap[1].level)
        assertTrue(heatmap[1].triggers.any { it.contains("ЦДЗ") && it.contains("Физика") })

        assertEquals(TestLoadLevel.HEAVY, heatmap[2].level)
        assertTrue(heatmap[2].triggers.any { it.contains("Контрольная") && it.contains("Алгебра") })
        assertTrue(heatmap[2].triggers.any { it.contains("Диктант") && it.contains("Русский язык") })
    }

    @Test
    fun `computeWeekTestHeatmap considers subjects with frequent weight 2 marks and cdz homeworks`() {
        val weekSchedule = mapOf(
            "2026-10-15" to listOf(
                LessonScheduleItem(id = "l10", subject = "Химия", date = "2026-10-15"),
                LessonScheduleItem(id = "l11", subject = "Геометрия", date = "2026-10-15"),
            ),
        )
        val homeworks = listOf(
            HomeworkItem(
                id = "hw10",
                subject = "Геометрия",
                description = "Выполнить тест онлайн",
                hasDigitalTest = true,
                rawTargetDate = "2026-10-15",
            ),
        )
        val summaries = listOf(
            SubjectSummary(
                subject = "Химия",
                marks = listOf(
                    MarkItem(value = 5, weight = 2.0),
                    MarkItem(value = 4, weight = 3.0),
                    MarkItem(value = 5, weight = 1.0),
                ),
            ),
        )

        val heatmap = computeWeekTestHeatmap(weekSchedule, homeworks, summaries)
        assertEquals(1, heatmap.size)
        val day = heatmap.first()
        assertEquals(TestLoadLevel.HEAVY, day.level)
        assertTrue(day.triggers.any { it.contains("весом ≥2") && it.contains("Химия") })
        assertTrue(day.triggers.any { it.contains("ЦДЗ") && it.contains("Геометрия") })
    }

    // -------------------------------------------------------------------------
    // #4 Theme Presets & Share Codec
    // -------------------------------------------------------------------------

    @Test
    fun `all 4 built-in theme presets apply and match cleanly`() {
        assertEquals(4, ThemePresetShareCodec.presets.size)
        val expectedTitles = listOf("AMOLED Неон", "Матовое стекло", "Минимал бумага", "Киберпанк")
        assertEquals(expectedTitles, ThemePresetShareCodec.presets.map { it.title })

        val base = VibeAdvancedSettings(eveningBackpackEnabled = true, gradeRescueTargetGpa = 4.75)
        ThemePresetShareCodec.presets.forEach { preset ->
            val applied = preset.applyTo(base)
            assertTrue("Preset ${preset.title} should match after applyTo", preset.matches(applied))
            assertEquals(preset, ThemePresetShareCodec.findMatchingPreset(applied))
            // Unrelated settings must be preserved
            assertTrue(applied.eveningBackpackEnabled)
            assertEquals(4.75, applied.gradeRescueTargetGpa, 0.001)
        }
    }

    @Test
    fun `encodeThemeCode and decodeThemeCode round-trip and preserve base non-theme fields`() {
        val custom = VibeAdvancedSettings(
            uiAccentPreset = "BERRY",
            uiCardCornerRadiusDp = 16,
            uiDensityMode = "COMPACT",
            uiGlassBlurPercent = 45,
            scheduleViewMode = "LIST",
            uiShowNextRoomHero = false,
        )
        val code = encodeThemeCode(custom)
        assertTrue(code.startsWith(ThemePresetShareCodec.PREFIX))

        val base = VibeAdvancedSettings(
            morningBriefingEnabled = false,
            hotPointsDaysBefore = 5,
        )
        val decoded = decodeThemeCode(code, base).getOrNull()
        assertNotNull(decoded)
        decoded!!

        assertEquals("BERRY", decoded.uiAccentPreset)
        assertEquals(16, decoded.uiCardCornerRadiusDp)
        assertEquals("COMPACT", decoded.uiDensityMode)
        assertEquals(45, decoded.uiGlassBlurPercent)
        assertEquals("LIST", decoded.scheduleViewMode)
        assertFalse(decoded.uiShowNextRoomHero)

        // Base fields preserved
        assertFalse(decoded.morningBriefingEnabled)
        assertEquals(5, decoded.hotPointsDaysBefore)
    }

    @Test
    fun `decodeThemeCode fails gracefully on malformed codes`() {
        assertTrue(decodeThemeCode("").isFailure)
        assertTrue(decodeThemeCode("WRONG-PREFIX:abc").isFailure)
        assertTrue(decodeThemeCode("VIBE-THEME-1:").isFailure)
        assertTrue(decodeThemeCode("VIBE-THEME-1:%%%not_base64%%%").isFailure)
        assertTrue(decodeThemeCode("VIBE-THEME-1:e30").isFailure) // empty JSON object "{}"
    }

    // -------------------------------------------------------------------------
    // #5 Study Notes Store & Backup Integration
    // -------------------------------------------------------------------------

    @Test
    fun `StudyNotesStore saves reads deletes and publishes state across all scopes`() {
        assertEquals("SUBJECT:Физика", StudyNotesStore.buildKey(StudyNoteScope.SUBJECT, " Физика "))
        assertEquals("HOMEWORK:hw_42", StudyNotesStore.buildKey(StudyNoteScope.HOMEWORK, "hw_42"))
        assertEquals(
            "2026-10-12_Алгебра_3",
            StudyNotesStore.lessonIdentifier("", "2026-10-12T08:30:00", "Алгебра", 3)
        )

        StudyNotesStore.saveNote(null, StudyNoteScope.SUBJECT, "Физика", "F = ma, пересдача в чт")
        StudyNotesStore.saveNote(null, StudyNoteScope.HOMEWORK, "hw_42", "Сделать №145 и №146")
        StudyNotesStore.saveNote(null, StudyNoteScope.LESSON, "lesson_7", "Взять циркуль")

        assertEquals("F = ma, пересдача в чт", StudyNotesStore.getNote(null, StudyNoteScope.SUBJECT, "Физика"))
        assertEquals("Сделать №145 и №146", StudyNotesStore.getNote(null, StudyNoteScope.HOMEWORK, "hw_42"))
        assertEquals("Взять циркуль", StudyNotesStore.getNote(null, StudyNoteScope.LESSON, "lesson_7"))
        assertEquals(3, StudyNotesStore.state.value.size)

        // Serialize / parse round-trip
        val raw = StudyNotesStore.serialize(StudyNotesStore.state.value)
        val parsed = StudyNotesStore.parse(raw)
        assertEquals(StudyNotesStore.state.value, parsed)

        // Deleting removes key cleanly
        StudyNotesStore.deleteNote(null, StudyNoteScope.HOMEWORK, "hw_42")
        assertEquals("", StudyNotesStore.getNote(null, StudyNoteScope.HOMEWORK, "hw_42"))
        assertEquals(2, StudyNotesStore.state.value.size)
    }

    @Test
    fun `VibeBackupManager preserves studyNotes in JSON payload`() {
        val notes = mapOf(
            "SUBJECT:Химия" to "Таблица растворимости",
            "HOMEWORK:99" to "Параграф 8",
            "LESSON:2026-10-15_Химия" to "Лабораторная работа",
        )
        val payload = VibeBackupPayload(studyNotes = notes)
        val json = VibeBackupManager.serializePayload(payload)
        val parsed = VibeBackupManager.parsePayload(json).getOrNull()

        assertNotNull(parsed)
        assertEquals(notes, parsed!!.studyNotes)
    }
}

package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.SubjectCustomizationState
import ru.mesh.expressive.data.local.VibeBackupManager
import ru.mesh.expressive.data.local.VibeLessonNoteItem
import ru.mesh.expressive.data.local.VibeSafeBackupPayload
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshot
import ru.mesh.expressive.feature.marks.ClassmateRatingSnapshotEntry
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import ru.mesh.expressive.ui.components.OnDeskFocusHelper
import ru.mesh.expressive.ui.components.OnDeskLessonPhase
import ru.mesh.expressive.ui.components.VolunteerVerdict
import ru.mesh.expressive.util.ClassChatDigestHelper
import java.time.LocalTime

class VibeBackupAndDigestTest {

    @Test
    fun fullBackup_roundTrip_andZeroSensitiveCredentials() {
        val snap = ClassmateRatingSnapshot(
            dateIso = "2026-10-10",
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
            entries = listOf(
                ClassmateRatingSnapshotEntry(
                    personId = "stub-1",
                    displayName = "Ученик А",
                    averageMark = 4.75,
                    rankPlace = 1,
                    isCurrentUser = true
                )
            ),
            recordedAtMs = 1_700_000_000_000L
        )
        val ratingJson = ClassmateRatingDeltaStore.serializeSnapshots(listOf(snap))

        val payload = VibeSafeBackupPayload(
            ratingHistoryJson = ratingJson,
            manualAnchorsJson = """{"anchors":[{"studentKey":"stub-1","subjectKey":"ALL","date":"2026-10-10","markValue":5,"weight":1}]}""",
            subjectCustomization = SubjectCustomizationState(
                customNames = mapOf("математика" to "Матан"),
                hiddenSubjects = setOf("внеурочка")
            ),
            lessonNotes = mapOf("2026-10-10|алгебра|08:30" to VibeLessonNoteItem(text = "Повторить формулы")),
            studyNotes = mapOf("SUBJECT:Алгебра" to "Шпаргалка по логарифмам"),
            schoolMapJson = """{"floors":[]}""",
            themePresetCode = "VIBE-THEME-1:eyJhIjoiRU1FUkFMRCJ9"
        )

        val serialized = VibeBackupManager.serializeFullBackup(payload)
        assertFalse(
            "Full backup must NEVER contain auth tokens, cookies, or passwords",
            VibeBackupManager.containsSensitiveCredentials(serialized)
        )
        assertTrue(
            "Guard must detect sensitive keys when present",
            VibeBackupManager.containsSensitiveCredentials("""{"auth_token":"secret","cookie":"abc"}""")
        )

        val parsed = VibeBackupManager.parseFullBackup(serialized).getOrThrow()
        assertEquals(VibeSafeBackupPayload.FORMAT_FULL_BACKUP, parsed.format)
        assertEquals("Матан", parsed.subjectCustomization?.customNames?.get("математика"))
        assertEquals("Повторить формулы", parsed.lessonNotes["2026-10-10|алгебра|08:30"]?.text)
        assertEquals("Шпаргалка по логарифмам", parsed.studyNotes["SUBJECT:Алгебра"])
        assertEquals("VIBE-THEME-1:eyJhIjoiRU1FUkFMRCJ9", parsed.themePresetCode)
        assertNotNull(parsed.ratingHistoryJson)
    }

    @Test
    fun mergeRatingHistoryJson_preservesAllUniqueDaysAndPrefersRicherEntries() {
        val localSnaps = listOf(
            ClassmateRatingSnapshot(
                dateIso = "2026-10-01",
                period = RatingDeltaPeriod.YEAR,
                subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entries = listOf(
                    ClassmateRatingSnapshotEntry("stub-1", "Ученик А", 4.50, 2, isCurrentUser = true)
                ),
                recordedAtMs = 1000L
            ),
            ClassmateRatingSnapshot(
                dateIso = "2026-10-02",
                period = RatingDeltaPeriod.YEAR,
                subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entries = listOf(
                    ClassmateRatingSnapshotEntry("stub-1", "Ученик А", 4.55, 1, isCurrentUser = true)
                ),
                recordedAtMs = 2000L
            )
        )

        val incomingSnaps = listOf(
            // Overlapping day with RICHER entries (2 students instead of 1)
            ClassmateRatingSnapshot(
                dateIso = "2026-10-02",
                period = RatingDeltaPeriod.YEAR,
                subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entries = listOf(
                    ClassmateRatingSnapshotEntry("stub-1", "Ученик А", 4.55, 1, isCurrentUser = false),
                    ClassmateRatingSnapshotEntry("stub-2", "Ученик Б", 4.40, 2, isCurrentUser = false)
                ),
                recordedAtMs = 2500L
            ),
            // Two brand-new days from classmate
            ClassmateRatingSnapshot(
                dateIso = "2026-10-03",
                period = RatingDeltaPeriod.YEAR,
                subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entries = listOf(
                    ClassmateRatingSnapshotEntry("stub-1", "Ученик А", 4.60, 1, isCurrentUser = false),
                    ClassmateRatingSnapshotEntry("stub-2", "Ученик Б", 4.45, 2, isCurrentUser = false)
                ),
                recordedAtMs = 3000L
            ),
            ClassmateRatingSnapshot(
                dateIso = "2026-10-04",
                period = RatingDeltaPeriod.YEAR,
                subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entries = listOf(
                    ClassmateRatingSnapshotEntry("stub-2", "Ученик Б", 4.48, 1, isCurrentUser = false)
                ),
                recordedAtMs = 4000L
            )
        )

        val localJson = ClassmateRatingDeltaStore.serializeSnapshots(localSnaps)
        val incomingJson = ClassmateRatingDeltaStore.serializeSnapshots(incomingSnaps)

        val result = VibeBackupManager.mergeRatingHistoryJson(localJson, incomingJson)

        assertEquals(2, result.addedUniqueDatesCount)
        assertEquals(2, result.addedSnapshotsCount)
        assertEquals(1, result.upgradedSnapshotsCount)
        assertEquals(4, result.totalUniqueDatesAfter)
        assertEquals(4, result.totalSnapshotsAfter)

        val mergedSnaps = ClassmateRatingDeltaStore.deserializeSnapshots(result.mergedJson)
        val dates = mergedSnaps.map { it.dateIso }.toSet()
        assertEquals(setOf("2026-10-01", "2026-10-02", "2026-10-03", "2026-10-04"), dates)

        val day2 = mergedSnaps.first { it.dateIso == "2026-10-02" }
        assertEquals(2, day2.entries.size)
        // Local isCurrentUser flag should be preserved during merge
        assertTrue(day2.entries.first { it.personId == "stub-1" }.isCurrentUser)
    }

    @Test
    fun ratingArchiveShare_anonymizesCurrentUserAndExtractsCleanly() {
        val snaps = listOf(
            ClassmateRatingSnapshot(
                dateIso = "2026-11-05",
                period = RatingDeltaPeriod.YEAR,
                subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
                entries = listOf(
                    ClassmateRatingSnapshotEntry("stub-1", "Ученик А", 4.90, 1, isCurrentUser = true)
                )
            )
        )
        val raw = ClassmateRatingDeltaStore.serializeSnapshots(snaps)
        val shareJson = VibeBackupManager.serializeRatingArchiveShare(raw)

        assertFalse(VibeBackupManager.containsSensitiveCredentials(shareJson))
        assertFalse(shareJson.contains("lessonNotes"))

        val extracted = VibeBackupManager.extractRatingHistoryJson(shareJson).getOrThrow()
        val parsed = ClassmateRatingDeltaStore.deserializeSnapshots(extracted)
        assertEquals(1, parsed.size)
        assertFalse(parsed.first().entries.first().isCurrentUser)
    }

    @Test
    fun classChatDigest_formatsHeaderReplacementsCancellationsCdzAndControlWorks() {
        val lessons = listOf(
            LessonScheduleItem(
                lessonNumber = 1,
                subject = "Алгебра",
                startTime = "08:30",
                endTime = "09:15",
                room = "204",
                isReplaced = true,
                isControlWork = true,
                homework = "Повторить параграф 12"
            ),
            LessonScheduleItem(
                lessonNumber = 2,
                subject = "Физика",
                startTime = "09:25",
                endTime = "10:10",
                room = "305",
                isCanceled = true,
                homework = "Не задано"
            ),
            LessonScheduleItem(
                lessonNumber = 3,
                subject = "История",
                startTime = "10:30",
                endTime = "11:15",
                room = "112"
            ),
            LessonScheduleItem(
                lessonNumber = 4,
                subject = "Внеурочка",
                startTime = "11:25",
                endTime = "12:10",
                room = "101"
            )
        )

        val homeworks = listOf(
            HomeworkItem(
                id = "hw-1",
                subject = "История",
                description = "Пройти тест по XIX веку",
                targetDate = "2026-12-25",
                hasDigitalTest = true
            )
        )

        val custom = SubjectCustomizationState(
            customNames = mapOf("алгебра" to "Алгебра (профиль)"),
            hiddenSubjects = setOf("внеурочка")
        )

        // 2026-12-25 is Friday
        val digest = ClassChatDigestHelper.buildTomorrowChatDigest(
            dateIso = "2026-12-25",
            lessons = lessons,
            homeworks = homeworks,
            subjectCustomState = custom
        )

        assertTrue(digest.contains("📅 Расписание и ДЗ на пятницу, 25 декабря"))
        assertTrue(digest.contains("Алгебра (профиль) (каб. 204)"))
        assertTrue(digest.contains("🔄 Замена"))
        assertTrue(digest.contains("❌ Отменён"))
        assertTrue(digest.contains("[ЦДЗ] Пройти тест по XIX веку"))
        assertTrue(digest.contains("⚠️ Контрольная / проверочная"))
        assertFalse("Hidden subjects must not appear in digest", digest.contains("Внеурочка"))
    }

    @Test
    fun onDeskFocusHelper_resolvesOngoingUpcomingAndTomorrowLessons() {
        val today = listOf(
            LessonScheduleItem(lessonNumber = 1, subject = "Русский язык", startTime = "08:30", endTime = "09:15", room = "201"),
            LessonScheduleItem(lessonNumber = 2, subject = "Физика", startTime = "09:30", endTime = "10:15", room = "304")
        )
        val tomorrow = listOf(
            LessonScheduleItem(lessonNumber = 1, subject = "Химия", startTime = "08:30", endTime = "09:15", room = "402")
        )

        val ongoing = OnDeskFocusHelper.resolveFocusLesson(today, tomorrow, LocalTime.of(8, 45))
        assertNotNull(ongoing)
        assertEquals(OnDeskLessonPhase.ONGOING, ongoing!!.phase)
        assertEquals("Русский язык", ongoing.lesson.subject)
        assertEquals("Физика", ongoing.nextLesson?.subject)
        assertEquals(30 * 60, ongoing.remainingSeconds)

        val upcoming = OnDeskFocusHelper.resolveFocusLesson(today, tomorrow, LocalTime.of(9, 20))
        assertNotNull(upcoming)
        assertEquals(OnDeskLessonPhase.UPCOMING_TODAY, upcoming!!.phase)
        assertEquals("Физика", upcoming.lesson.subject)

        val fallbackTomorrow = OnDeskFocusHelper.resolveFocusLesson(today, tomorrow, LocalTime.of(15, 0))
        assertNotNull(fallbackTomorrow)
        assertEquals(OnDeskLessonPhase.TOMORROW_FIRST, fallbackTomorrow!!.phase)
        assertEquals("Химия", fallbackTomorrow.lesson.subject)
    }

    @Test
    fun onDeskFocusHelper_tacticalAdvice_detectsPushToFiveAndGuardFour() {
        val limits = RoundingLimits(three = 2.60, four = 3.60, five = 4.60)

        // 4.50 -> 1 five pushes to (4.5*4 + 5)/5 = 4.60 -> PUSH_TO_FIVE
        val nearFiveSubject = SubjectSummary(
            subject = "Алгебра",
            periods = listOf(
                SubjectPeriodInfo(
                    title = "1 четверть",
                    startDate = "2026-09-01",
                    endDate = "2026-10-31",
                    marks = listOf(
                        MarkItem(value = 5, rawValue = "5", weight = 1.0, date = "2026-09-10"),
                        MarkItem(value = 5, rawValue = "5", weight = 1.0, date = "2026-09-15"),
                        MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-09-20"),
                        MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-09-25")
                    )
                )
            )
        )
        val pushAdvice = OnDeskFocusHelper.buildTacticalAdvice(
            subjectSummary = nearFiveSubject,
            roundingLimits = limits,
            showWeightedGpa = true,
            studyPeriodMode = "QUARTERS",
            todayIso = "2026-10-10"
        )
        assertEquals(VolunteerVerdict.PUSH_TO_FIVE, pushAdvice.verdict)
        assertEquals(1, pushAdvice.fivesNeededForFive)
        assertEquals(4.50, pushAdvice.average, 0.001)

        // 3.67 (4, 4, 3) -> one "3" drops to 3.50 < 3.60 -> GUARD_FOUR
        val fragileFourSubject = SubjectSummary(
            subject = "Физика",
            marks = listOf(
                MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-10-01"),
                MarkItem(value = 4, rawValue = "4", weight = 1.0, date = "2026-10-03"),
                MarkItem(value = 3, rawValue = "3", weight = 1.0, date = "2026-10-05")
            )
        )
        val guardAdvice = OnDeskFocusHelper.buildTacticalAdvice(
            subjectSummary = fragileFourSubject,
            roundingLimits = limits,
            showWeightedGpa = true,
            studyPeriodMode = "AUTO",
            todayIso = "2026-10-10"
        )
        assertEquals(VolunteerVerdict.GUARD_FOUR, guardAdvice.verdict)
        assertTrue(guardAdvice.riskOfDropBelowFour)
    }
}

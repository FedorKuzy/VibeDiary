package ru.mesh.expressive

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.feature.cdz.CdzAccuracyErrorInjector
import ru.mesh.expressive.feature.cdz.CdzTask
import ru.mesh.expressive.ui.theme.PRESET_ACCENTS
import ru.mesh.expressive.util.AppIconOption
import ru.mesh.expressive.util.CdzCollageAndPackageHelper
import ru.mesh.expressive.util.CdzCollageImageInput
import ru.mesh.expressive.util.MarkWhatIfCalculator
import ru.mesh.expressive.util.RatingHistoryStore
import ru.mesh.expressive.util.WeeklyRankPoint
import ru.mesh.expressive.worker.buildTomorrowCdzSummary
import java.util.Calendar
import java.util.TimeZone
import kotlin.random.Random

class V36FeaturesRegressionTest {

    // -------------------------------------------------------------------------
    // 1. Collage Labels
    // -------------------------------------------------------------------------

    @Test
    fun collageLabels_formatsSingleMultiAutoLetteredAndExplicitWithoutHashPrefix() {
        val dummyBytes = byteArrayOf(1, 2, 3)
        val items = listOf(
            CdzCollageImageInput(bytes = dummyBytes, fileName = "a.png", tag = "", taskNumbers = listOf("1")),
            CdzCollageImageInput(bytes = dummyBytes, fileName = "b.png", tag = "", taskNumbers = listOf("3")),
            CdzCollageImageInput(bytes = dummyBytes, fileName = "c.png", tag = "", taskNumbers = listOf("3")),
            CdzCollageImageInput(bytes = dummyBytes, fileName = "d.png", tag = "", taskNumbers = listOf("5"), optionLabel = "условие"),
            CdzCollageImageInput(bytes = dummyBytes, fileName = "e.png", tag = "вариант b", taskNumbers = listOf("5")),
        )

        val labels = CdzCollageAndPackageHelper.buildCellLabels(items)
        assertEquals(
            listOf(
                "Зад. 1",
                "Зад. 3 · a",
                "Зад. 3 · b",
                "Зад. 5 · условие",
                "Зад. 5 · b",
            ),
            labels,
        )
        assertTrue(labels.none { it.startsWith("#") || it.contains("#1") || it.contains("#2") })
    }

    // -------------------------------------------------------------------------
    // 5. Accuracy Error Injector
    // -------------------------------------------------------------------------

    @Test
    fun accuracyErrorInjector_preserves100PctAndPerturbsAt70Pct() {
        val tasks = (1L..10L).map { id ->
            CdzTask(
                id = id,
                group = 1,
                order = id.toInt(),
                type = "answer/single",
                question = JSONArray(),
                answer = JSONObject(
                    """{"options":[{"id":"opt_a","text":"A"},{"id":"opt_b","text":"B"},{"id":"opt_c","text":"C"}]}""",
                ),
                serverAnswer = null,
            )
        }
        val answers = tasks.associate { task ->
            task.id to JSONObject("""{"@answer_type":"answer/single","id":"opt_a"}""")
        }

        // Default 100% leaves answers untouched
        val res100 = CdzAccuracyErrorInjector.applyControlledAccuracy(
            answers = answers,
            tasks = tasks,
            minPct = 100,
            maxPct = 100,
            random = Random(42),
        )
        assertEquals(100, res100.targetAccuracyPct)
        assertEquals(0, res100.intentionalErrorCount)
        assertTrue(res100.perturbedTaskIds.isEmpty())
        answers.forEach { (id, orig) ->
            assertEquals(orig.toString(), res100.adjustedAnswers[id]?.toString())
        }

        // 70% accuracy on 10 tasks -> 3 perturbed answers with valid alternative option IDs
        val res70 = CdzAccuracyErrorInjector.applyControlledAccuracy(
            answers = answers,
            tasks = tasks,
            minPct = 70,
            maxPct = 70,
            random = Random(42),
        )
        assertEquals(70, res70.targetAccuracyPct)
        assertEquals(3, res70.intentionalErrorCount)
        assertEquals(3, res70.perturbedTaskIds.size)
        for (perturbedId in res70.perturbedTaskIds) {
            val newOption = res70.adjustedAnswers[perturbedId]?.optString("id")
            assertTrue("Perturbed option should be opt_b or opt_c, got $newOption", newOption == "opt_b" || newOption == "opt_c")
        }
        for ((id, orig) in answers) {
            if (id !in res70.perturbedTaskIds) {
                assertEquals(orig.toString(), res70.adjustedAnswers[id]?.toString())
            }
        }
    }

    // -------------------------------------------------------------------------
    // 6. What-If GPA Calculator
    // -------------------------------------------------------------------------

    @Test
    fun markWhatIfCalculator_projectsNextMarkAndFormatsNotificationLine() {
        // Current: 32.0 / 7.0 = 4.5714...
        val proj5 = MarkWhatIfCalculator.calculateNextMarkProjection(32.0, 7.0, candidateMark = 5, candidateWeight = 1)
        val proj4 = MarkWhatIfCalculator.calculateNextMarkProjection(32.0, 7.0, candidateMark = 4, candidateWeight = 1)
        val proj3 = MarkWhatIfCalculator.calculateNextMarkProjection(32.0, 7.0, candidateMark = 3, candidateWeight = 1)
        val proj2 = MarkWhatIfCalculator.calculateNextMarkProjection(32.0, 7.0, candidateMark = 2, candidateWeight = 1)

        assertEquals(37.0 / 8.0, proj5, 1e-6)
        assertEquals(36.0 / 8.0, proj4, 1e-6)
        assertEquals(35.0 / 8.0, proj3, 1e-6)
        assertEquals(34.0 / 8.0, proj2, 1e-6)

        // Weighted candidate mark (weight = 2)
        val proj5w2 = MarkWhatIfCalculator.calculateNextMarkProjection(32.0, 7.0, candidateMark = 5, candidateWeight = 2)
        assertEquals(42.0 / 9.0, proj5w2, 1e-6)

        val line = MarkWhatIfCalculator.formatWhatIfGpaNotificationLine(32.0, 7.0)
        assertEquals("Если след. оценка: 5→4.63 · 4→4.50 · 3→4.38 · 2→4.25", line)
        assertEquals("", MarkWhatIfCalculator.formatWhatIfGpaNotificationLine(0.0, 0.0))
    }

    // -------------------------------------------------------------------------
    // 7. Evening CDZ Planner
    // -------------------------------------------------------------------------

    @Test
    fun eveningCdzPlanner_countsOnlyPendingNativeMeshCdzForTomorrow() {
        val tomorrow = "2026-12-13"
        val homeworks = listOf(
            // Pending native MЭШ CDZ for tomorrow -> INCLUDED
            HomeworkItem(
                id = "hw_mesh_1",
                subject = "Алгебра",
                rawTargetDate = tomorrow,
                isDone = false,
                hasDigitalTest = true,
                digitalTestUrl = "https://uchebnik.mos.ru/exam/test/training_spec/12345",
            ),
            // Completed native MЭШ CDZ for tomorrow -> EXCLUDED
            HomeworkItem(
                id = "hw_mesh_done",
                subject = "Русский язык",
                rawTargetDate = tomorrow,
                isDone = true,
                hasDigitalTest = true,
                digitalTestUrl = "https://uchebnik.mos.ru/exam/test/training_spec/99999",
            ),
            // External non-MЭШ CDZ (e.g. Skysmart / Yaklass) for tomorrow -> EXCLUDED
            HomeworkItem(
                id = "hw_ext",
                subject = "Английский язык",
                rawTargetDate = tomorrow,
                isDone = false,
                hasDigitalTest = true,
                digitalTestUrl = "https://edu.skysmart.ru/student/abcdef",
            ),
            // Native MЭШ CDZ for another date -> EXCLUDED
            HomeworkItem(
                id = "hw_other_day",
                subject = "Физика",
                rawTargetDate = "2026-12-15",
                isDone = false,
                hasDigitalTest = true,
                digitalTestUrl = "https://uchebnik.mos.ru/exam/test/training_spec/55555",
            ),
            // Plain text homework without CDZ -> EXCLUDED
            HomeworkItem(
                id = "hw_plain",
                subject = "История",
                rawTargetDate = tomorrow,
                isDone = false,
                hasDigitalTest = false,
                description = "Прочитать параграф 12",
            ),
        )

        val summary = buildTomorrowCdzSummary(homeworks, tomorrow)
        assertEquals(tomorrow, summary.tomorrowIso)
        assertEquals(1, summary.pendingMeshCdzCount)
        assertTrue(summary.hasPendingCdz)
        assertEquals(listOf("Алгебра"), summary.subjects)
        assertEquals(listOf("hw_mesh_1"), summary.homeworkIds)
        assertEquals(1, summary.excludedExternalCount)
    }

    // -------------------------------------------------------------------------
    // 8. Weekly Rating Tracker
    // -------------------------------------------------------------------------

    @Test
    fun ratingHistoryStore_upsertsComputesDeltaAndFormatsIsoWeek() {
        val utc = TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(utc).apply {
            clear()
            set(2026, Calendar.JANUARY, 7, 12, 0, 0) // Wednesday of 2026-W02 (Monday is 05.01)
        }
        val (weekKey, label) = RatingHistoryStore.isoWeekKeyAndLabel(cal.timeInMillis, timeZone = utc)
        assertEquals("2026-W02", weekKey)
        assertEquals("05.01", label)

        val p1 = WeeklyRankPoint("2026-W01", "29.12", rank = 8, averageMark = 4.30, recordedAtMs = 1000L)
        val p2 = WeeklyRankPoint("2026-W02", "05.01", rank = 5, averageMark = 4.65, recordedAtMs = 2000L)
        val p2Updated = WeeklyRankPoint("2026-W02", "05.01", rank = 4, averageMark = 4.72, recordedAtMs = 3000L)

        var history = RatingHistoryStore.upsertSnapshot(emptyList(), p1)
        assertNull(RatingHistoryStore.computeRankDelta(history))

        history = RatingHistoryStore.upsertSnapshot(history, p2)
        assertEquals(2, history.size)
        // Climbed from #8 to #5 -> +3
        assertEquals(3, RatingHistoryStore.computeRankDelta(history))

        // Upserting same week replaces rather than duplicating
        history = RatingHistoryStore.upsertSnapshot(history, p2Updated)
        assertEquals(2, history.size)
        assertEquals(4, history.last().rank)
        // Climbed from #8 to #4 -> +4
        assertEquals(4, RatingHistoryStore.computeRankDelta(history))

        // Drop from #4 to #6 -> -2
        val p3 = WeeklyRankPoint("2026-W03", "12.01", rank = 6, averageMark = 4.50, recordedAtMs = 4000L)
        history = RatingHistoryStore.upsertSnapshot(history, p3, maxWeeks = 2)
        assertEquals(2, history.size)
        assertEquals(listOf("2026-W02", "2026-W03"), history.map { it.weekKey })
        assertEquals(-2, RatingHistoryStore.computeRankDelta(history))
    }

    // -------------------------------------------------------------------------
    // 6. v3.7.0 Icons & Accent Presets
    // -------------------------------------------------------------------------

    @Test
    fun v370_iconsAndAccentsMeetRequirements() {
        val icons = AppIconOption.entries
        assertTrue("Expected >= 33 app icons, got ${icons.size}", icons.size >= 33)
        assertTrue(
            "No icon should contain autist1337 in id or alias",
            icons.none {
                it.id.contains("autist1337", ignoreCase = true) ||
                    it.aliasClassName.contains("autist1337", ignoreCase = true)
            },
        )

        assertTrue("Expected >= 40 preset accents, got ${PRESET_ACCENTS.size}", PRESET_ACCENTS.size >= 40)
    }
}

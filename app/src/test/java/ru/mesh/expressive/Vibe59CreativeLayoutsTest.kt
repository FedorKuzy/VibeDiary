package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.ui.components.BentoCardGeometry
import ru.mesh.expressive.ui.components.BentoCardSpan
import ru.mesh.expressive.ui.components.RoadMap3DMath
import ru.mesh.expressive.ui.components.RoadVehicleStyle

class Vibe59CreativeLayoutsTest {

    private fun sampleDayLessons(): List<LessonScheduleItem> = listOf(
        LessonScheduleItem(
            id = "l1",
            subject = "Алгебра",
            lessonNumber = 1,
            startTime = "08:30",
            endTime = "09:15",
            room = "204",
            teacherName = "Преподаватель А.А."
        ),
        LessonScheduleItem(
            id = "l2",
            subject = "Физика",
            lessonNumber = 2,
            startTime = "09:30",
            endTime = "10:15",
            room = "310",
            teacherName = "Преподаватель Б.Б."
        ),
        LessonScheduleItem(
            id = "l3",
            subject = "Информатика",
            lessonNumber = 3,
            startTime = "10:30",
            endTime = "11:15",
            room = "405",
            teacherName = "Преподаватель В.В."
        ),
        LessonScheduleItem(
            id = "l4",
            subject = "Литература",
            lessonNumber = 4,
            startTime = "11:45",
            endTime = "12:30",
            room = "112",
            teacherName = "Преподаватель Г.Г."
        )
    )

    @Test
    fun roadMap3DMath_computeDayRoadProgress_handlesBoundariesAndMidday() {
        assertEquals(0f, RoadMap3DMath.computeDayRoadProgress(emptyList(), nowMinutes = 600), 0.0001f)

        val lessons = sampleDayLessons() // 08:30 (510) .. 12:30 (750), span = 240 min
        assertEquals(0f, RoadMap3DMath.computeDayRoadProgress(lessons, nowMinutes = 480), 0.0001f)
        assertEquals(0f, RoadMap3DMath.computeDayRoadProgress(lessons, nowMinutes = 510), 0.0001f)
        assertEquals(0.25f, RoadMap3DMath.computeDayRoadProgress(lessons, nowMinutes = 570), 0.001f)
        assertEquals(0.50f, RoadMap3DMath.computeDayRoadProgress(lessons, nowMinutes = 630), 0.001f)
        assertEquals(0.75f, RoadMap3DMath.computeDayRoadProgress(lessons, nowMinutes = 690), 0.001f)
        assertEquals(1f, RoadMap3DMath.computeDayRoadProgress(lessons, nowMinutes = 750), 0.0001f)
        assertEquals(1f, RoadMap3DMath.computeDayRoadProgress(lessons, nowMinutes = 900), 0.0001f)

        val fallbackLessons = listOf(
            LessonScheduleItem(id = "a", subject = "История", lessonNumber = 1, isOngoing = false),
            LessonScheduleItem(id = "b", subject = "Химия", lessonNumber = 2, isOngoing = true)
        )
        val ongoingProgress = RoadMap3DMath.computeDayRoadProgress(fallbackLessons, nowMinutes = 600)
        assertTrue(ongoingProgress in 0.5f..1f)
    }

    @Test
    fun roadMap3DMath_projectPerspectiveY_isMonotonicClampedAndForeshortened() {
        val horizonY = 120f
        val bottomY = 520f

        assertEquals(horizonY, RoadMap3DMath.projectPerspectiveY(0f, horizonY, bottomY), 0.001f)
        assertEquals(bottomY, RoadMap3DMath.projectPerspectiveY(1f, horizonY, bottomY), 0.001f)
        assertEquals(horizonY, RoadMap3DMath.projectPerspectiveY(-0.5f, horizonY, bottomY), 0.001f)
        assertEquals(bottomY, RoadMap3DMath.projectPerspectiveY(1.8f, horizonY, bottomY), 0.001f)

        val yNearHorizon = RoadMap3DMath.projectPerspectiveY(0.2f, horizonY, bottomY)
        val yMid = RoadMap3DMath.projectPerspectiveY(0.5f, horizonY, bottomY)
        val yNearCamera = RoadMap3DMath.projectPerspectiveY(0.8f, horizonY, bottomY)

        assertTrue(horizonY < yNearHorizon)
        assertTrue(yNearHorizon < yMid)
        assertTrue(yMid < yNearCamera)
        assertTrue(yNearCamera < bottomY)
        // Истинная перспектива сжимает дальнюю половину ближе к горизонту
        assertTrue(yMid < (horizonY + bottomY) / 2f)
    }

    @Test
    fun roadMap3DMath_projectRoadHalfWidth_expandsMonotonicallyAndMatchesPerspective() {
        val topHalfW = 24f
        val bottomHalfW = 220f

        assertEquals(topHalfW, RoadMap3DMath.projectRoadHalfWidth(0f, topHalfW, bottomHalfW), 0.001f)
        assertEquals(bottomHalfW, RoadMap3DMath.projectRoadHalfWidth(1f, topHalfW, bottomHalfW), 0.001f)
        assertEquals(topHalfW, RoadMap3DMath.projectRoadHalfWidth(-1f, topHalfW, bottomHalfW), 0.001f)
        assertEquals(bottomHalfW, RoadMap3DMath.projectRoadHalfWidth(2f, topHalfW, bottomHalfW), 0.001f)

        val w1 = RoadMap3DMath.projectRoadHalfWidth(0.25f, topHalfW, bottomHalfW)
        val w2 = RoadMap3DMath.projectRoadHalfWidth(0.55f, topHalfW, bottomHalfW)
        val w3 = RoadMap3DMath.projectRoadHalfWidth(0.85f, topHalfW, bottomHalfW)

        assertTrue(topHalfW < w1 && w1 < w2 && w2 < w3 && w3 < bottomHalfW)

        // Согласованность проекции: относительное расширение ширины совпадает с проекцией Y
        val z = 0.6f
        val yRatio = (RoadMap3DMath.projectPerspectiveY(z, 100f, 500f) - 100f) / 400f
        val wRatio = (RoadMap3DMath.projectRoadHalfWidth(z, topHalfW, bottomHalfW) - topHalfW) / (bottomHalfW - topHalfW)
        assertEquals(yRatio, wRatio, 0.0001f)
    }

    @Test
    fun roadVehicleStyle_exposesAllFourVehicles() {
        assertEquals(4, RoadVehicleStyle.values().size)
        assertEquals(RoadVehicleStyle.SPORTS_CAR, RoadVehicleStyle.fromId("car"))
        assertEquals(RoadVehicleStyle.CYBER_TRUCK, RoadVehicleStyle.fromId("cyber"))
        assertEquals(RoadVehicleStyle.SPACESHIP, RoadVehicleStyle.fromId("ship"))
        assertEquals(RoadVehicleStyle.UFO, RoadVehicleStyle.fromId("ufo"))
        assertEquals(RoadVehicleStyle.SPORTS_CAR, RoadVehicleStyle.fromId("unknown"))
        assertEquals("Спорткар", RoadVehicleStyle.SPORTS_CAR.title)
        assertEquals("Кибер-авто", RoadVehicleStyle.CYBER_TRUCK.title)
        assertEquals("Космолёт", RoadVehicleStyle.SPACESHIP.title)
        assertEquals("НЛО", RoadVehicleStyle.UFO.title)
    }

    @Test
    fun bentoCardGeometry_rotationIsDeterministicAndWithinStrictBounds() {
        val subjects = listOf(
            "Алгебра", "Геометрия", "Физика", "Химия",
            "Биология", "Литература", "Информатика", "История", ""
        )
        var sawPositive = false
        var sawNegative = false

        for (index in 0..24) {
            val subject = subjects[index % subjects.size]
            val first = BentoCardGeometry.computeRotationDegrees(index, subject)
            val second = BentoCardGeometry.computeRotationDegrees(index, subject)

            assertEquals(first, second, 0.0f)
            assertTrue("Rotation $first out of -3.5..3.5", first in -3.5f..3.5f)
            assertTrue("Rotation $first out of -3.2..3.2", first in -3.2f..3.2f)

            if (first > 0f) sawPositive = true
            if (first < 0f) sawNegative = true
        }

        assertTrue("Expected both positive and negative tilt angles", sawPositive && sawNegative)
    }

    @Test
    fun bentoCardGeometry_spanAssignmentIsValidPairedAndDeterministic() {
        assertTrue(BentoCardGeometry.assignSpans(emptyList()).isEmpty())

        val single = listOf(sampleDayLessons().first())
        assertEquals(listOf(BentoCardSpan.WIDE), BentoCardGeometry.assignSpans(single))

        val extended = sampleDayLessons() + listOf(
            LessonScheduleItem(id = "l5", subject = "Английский язык", lessonNumber = 5),
            LessonScheduleItem(id = "l6", subject = "География", lessonNumber = 6),
            LessonScheduleItem(id = "l7", subject = "Биология", lessonNumber = 7)
        )

        val spansA = BentoCardGeometry.assignSpans(extended)
        val spansB = BentoCardGeometry.assignSpans(extended)
        assertEquals(extended.size, spansA.size)
        assertEquals(spansA, spansB)

        // Каждая SQUARE_LEFT должна немедленно закрываться SQUARE_RIGHT
        for (i in spansA.indices) {
            when (spansA[i]) {
                BentoCardSpan.SQUARE_LEFT -> {
                    assertTrue("SQUARE_LEFT at $i must have a following SQUARE_RIGHT", i + 1 < spansA.size)
                    assertEquals(BentoCardSpan.SQUARE_RIGHT, spansA[i + 1])
                }
                BentoCardSpan.SQUARE_RIGHT -> {
                    assertTrue("SQUARE_RIGHT at $i must follow a SQUARE_LEFT", i > 0)
                    assertEquals(BentoCardSpan.SQUARE_LEFT, spansA[i - 1])
                }
                BentoCardSpan.WIDE -> Unit
            }
        }

        // Проверяем также одиночный computeSpan и сборку buildLayoutSpecs
        val validSpans = BentoCardSpan.values().toSet()
        extended.forEachIndexed { idx, lesson ->
            assertTrue(BentoCardGeometry.computeSpan(idx, lesson.subject, extended.size) in validSpans)
        }
        val specs = BentoCardGeometry.buildLayoutSpecs(extended)
        assertEquals(extended.size, specs.size)
        assertTrue(specs.all { it.rotationDegrees in -3.5f..3.5f })
    }
}

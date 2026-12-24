package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.feature.schoolmap.MapPoint2D
import ru.mesh.expressive.feature.schoolmap.SchoolMapPathfinder
import ru.mesh.expressive.feature.schoolmap.SchoolMapWizardParams
import ru.mesh.expressive.feature.schoolmap.SchoolRoomType
import ru.mesh.expressive.feature.schoolmap.buildSchoolMapAiPrompt
import ru.mesh.expressive.feature.schoolmap.computeBarometricAltitudeDeltaMeters
import ru.mesh.expressive.feature.schoolmap.createDemoIrregularSchoolMap
import ru.mesh.expressive.feature.schoolmap.estimateFloorFromPressure
import ru.mesh.expressive.feature.schoolmap.parseSchoolMapJson
import ru.mesh.expressive.feature.schoolmap.serializeSchoolMapJson

class SchoolMapAndBarometerTest {

    @Test
    fun parseComplexPolygonalMap_thirdFloorLargerThanSecond_andExtractsFromAiMarkdown() {
        val aiResponse = """
            Отлично, я разобрал план эвакуации! Вот готовый JSON вашей школы:
            ```json
            {
              "schoolName": "Школа №2026",
              "floorHeightMeters": 3.6,
              "stairs": [
                { "id": "st_main", "label": "Центральная лестница", "x": 30, "y": 50, "connectsFloors": [1, 2, 3] }
              ],
              "floors": [
                {
                  "floor": 2,
                  "label": "2 этаж (компактный)",
                  "outline": [
                    { "x": 20, "y": 20 }, { "x": 70, "y": 20 }, { "x": 70, "y": 65 },
                    { "x": 45, "y": 65 }, { "x": 45, "y": 80 }, { "x": 20, "y": 80 }
                  ],
                  "corridors": [
                    { "first": { "x": 25, "y": 50 }, "second": { "x": 65, "y": 50 } }
                  ],
                  "rooms": [
                    { "id": "r201", "number": "201", "label": "История", "floor": 2, "x": 22, "y": 22, "w": 16, "h": 20, "type": "CLASSROOM" }
                  ]
                },
                {
                  "floor": 3,
                  "label": "3 этаж (П-образный расширенный)",
                  "outline": [
                    { "x": 5, "y": 5 }, { "x": 95, "y": 5 }, { "x": 95, "y": 90 },
                    { "x": 65, "y": 90 }, { "x": 65, "y": 60 }, { "x": 35, "y": 60 },
                    { "x": 35, "y": 90 }, { "x": 5, "y": 90 }
                  ],
                  "corridors": [
                    { "first": { "x": 15, "y": 50 }, "second": { "x": 85, "y": 50 } }
                  ],
                  "rooms": [
                    {
                      "id": "r304",
                      "number": "304",
                      "label": "Физика",
                      "floor": 3,
                      "x": 50,
                      "y": 10,
                      "w": 18,
                      "h": 25,
                      "type": "CLASSROOM"
                    },
                    {
                      "id": "r_hall",
                      "number": "",
                      "label": "Актовый зал",
                      "floor": 3,
                      "x": 70,
                      "y": 10,
                      "w": 22,
                      "h": 30,
                      "type": "OTHER",
                      "polygon": [
                        { "x": 70, "y": 10 }, { "x": 92, "y": 10 }, { "x": 92, "y": 35 },
                        { "x": 84, "y": 40 }, { "x": 70, "y": 40 }
                      ]
                    }
                  ]
                }
              ]
            }
            ```
            Если нужно, уточните расположение буфета!
        """.trimIndent()

        val result = parseSchoolMapJson(aiResponse)
        assertTrue("JSON должен успешно распарситься", result.isSuccess)
        val map = result.getOrThrow()

        assertEquals("Школа №2026", map.schoolName)
        assertEquals(3.6f, map.floorHeightMeters, 0.01f)
        assertEquals(listOf(2, 3), map.availableFloors())

        val floor2 = map.floorByNumber(2)
        val floor3 = map.floorByNumber(3)
        assertNotNull(floor2)
        assertNotNull(floor3)
        assertEquals(6, floor2!!.outline.size)
        assertEquals(8, floor3!!.outline.size)
        assertTrue(
            "Площадь 3-го этажа (${floor3.outlineArea()}) должна быть больше 2-го (${floor2.outlineArea()})",
            floor3.outlineArea() > floor2.outlineArea(),
        )

        val hall = map.roomById("r_hall")
        assertNotNull(hall)
        assertEquals(5, hall!!.polygon.size)
        assertTrue(hall.containsPoint(MapPoint2D(80f, 25f)))

        // Round-trip через serializeSchoolMapJson -> parseSchoolMapJson
        val reparsed = parseSchoolMapJson(serializeSchoolMapJson(map)).getOrThrow()
        assertEquals(map.schoolName, reparsed.schoolName)
        assertEquals(map.floors.size, reparsed.floors.size)
        assertEquals(map.allRooms().size, reparsed.allRooms().size)
        assertEquals(map.stairs.size, reparsed.stairs.size)
    }

    @Test
    fun demoIrregularSchoolMap_hasExpectedFloorsRoomsAndStairs() {
        val demo = createDemoIrregularSchoolMap()
        assertEquals(listOf(1, 2, 3), demo.availableFloors())
        assertEquals(2, demo.stairs.size)

        val f2 = demo.floorByNumber(2)!!
        val f3 = demo.floorByNumber(3)!!
        assertTrue(
            "В демо-карте 3-й этаж должен быть больше 2-го",
            f3.outlineArea() > f2.outlineArea(),
        )

        val numbers = demo.allRooms().map { it.number }.filter { it.isNotBlank() }.toSet()
        for (n in 101..108) assertTrue("Нет кабинета $n", n.toString() in numbers)
        for (n in 201..208) assertTrue("Нет кабинета $n", n.toString() in numbers)
        for (n in 301..312) assertTrue("Нет кабинета $n", n.toString() in numbers)
        assertTrue(demo.allRooms().any { it.type == SchoolRoomType.CANTEEN })
        assertTrue(demo.allRooms().any { it.type == SchoolRoomType.GYM })
        assertTrue(demo.allRooms().any { it.label.contains("Актовый зал", ignoreCase = true) })
    }

    @Test
    fun pathfinder_routesAcrossFloorsViaStaircase() {
        val demo = createDemoIrregularSchoolMap()
        val fromRoom = SchoolMapPathfinder.findRoomByScheduleText(demo, "Каб. 102")
        val toRoom = SchoolMapPathfinder.findRoomByScheduleText(demo, "Каб. 304")
        assertNotNull(fromRoom)
        assertNotNull(toRoom)

        val route = SchoolMapPathfinder.findRoute(demo, fromRoom!!.id, toRoom!!.id)
        assertNotNull("Межэтажный маршрут 102 -> 304 должен быть найден", route)
        route!!

        assertEquals(1, route.floorChanges)
        assertTrue("Должен быть сегмент на 1 этаже", route.segmentsByFloor[1]?.size ?: 0 >= 2)
        assertTrue("Должен быть сегмент на 3 этаже", route.segmentsByFloor[3]?.size ?: 0 >= 2)
        assertNull("Не должно быть лишнего сегмента на 2 этаже при прямом подъёме 1->3", route.segmentsByFloor[2])
        assertTrue("Время маршрута должно быть реалистичным", route.estimatedSeconds >= 20)
        assertTrue(
            "Шаги должны содержать подъём с 1 на 3 этаж",
            route.steps.any { it.contains("Поднимитесь") && it.contains("с 1 на 3 этаж") },
        )
    }

    @Test
    fun pathfinder_matchesScheduleRoomTextVariants() {
        val demo = createDemoIrregularSchoolMap()

        assertEquals("304", SchoolMapPathfinder.findRoomByScheduleText(demo, "Каб. 304")?.number)
        assertEquals("304", SchoolMapPathfinder.findRoomByScheduleText(demo, "кабинет № 304 (3 эт.)")?.number)
        assertEquals("105", SchoolMapPathfinder.findRoomByScheduleText(demo, "к. 105")?.number)
        assertEquals(SchoolRoomType.GYM, SchoolMapPathfinder.findRoomByScheduleText(demo, "Спортзал")?.type)
        assertEquals("Актовый зал", SchoolMapPathfinder.findRoomByScheduleText(demo, "Актовый зал")?.label)
        assertEquals(SchoolRoomType.LIBRARY, SchoolMapPathfinder.findRoomByScheduleText(demo, "Библиотека")?.type)
        assertNull(SchoolMapPathfinder.findRoomByScheduleText(demo, "   "))
    }

    @Test
    fun barometerFormula_estimatesClimbAndDescentFloorsAccurately() {
        val floors = listOf(1, 2, 3, 4)
        val refHpa = 1013.25f
        val floorH = 3.5f

        // Тот же уровень -> refFloor
        assertEquals(
            2,
            estimateFloorFromPressure(
                currentHpa = refHpa,
                refHpa = refHpa,
                refFloor = 2,
                floorHeightMeters = floorH,
                availableFloors = floors,
            ),
        )

        // Подъём на +1 этаж (+3.5 м => давление падает примерно на 0.42 гПа)
        val up1Hpa = 1012.83f
        val deltaUp1 = computeBarometricAltitudeDeltaMeters(up1Hpa, refHpa)
        assertTrue("Δh при подъёме на 1 этаж (~3.5 м), получено $deltaUp1", deltaUp1 in 3.0f..4.0f)
        assertEquals(
            2,
            estimateFloorFromPressure(
                currentHpa = up1Hpa,
                refHpa = refHpa,
                refFloor = 1,
                floorHeightMeters = floorH,
                availableFloors = floors,
            ),
        )

        // Подъём на +2 этажа (+7.0 м => давление падает примерно на 0.84 гПа)
        val up2Hpa = 1012.41f
        assertEquals(
            3,
            estimateFloorFromPressure(
                currentHpa = up2Hpa,
                refHpa = refHpa,
                refFloor = 1,
                floorHeightMeters = floorH,
                availableFloors = floors,
            ),
        )

        // Спуск на -1 этаж (-3.5 м => давление растёт примерно на 0.42 гПа)
        val down1Hpa = 1013.67f
        assertEquals(
            2,
            estimateFloorFromPressure(
                currentHpa = down1Hpa,
                refHpa = refHpa,
                refFloor = 3,
                floorHeightMeters = floorH,
                availableFloors = floors,
            ),
        )

        // Ограничение доступными этажами (не выходит ниже 1 и выше 4)
        assertEquals(
            1,
            estimateFloorFromPressure(
                currentHpa = 1016.0f,
                refHpa = refHpa,
                refFloor = 1,
                floorHeightMeters = floorH,
                availableFloors = floors,
            ),
        )
    }

    @Test
    fun aiPromptBuilder_includesParametersAndClarifyingQuestionsInstruction() {
        val prompt = buildSchoolMapAiPrompt(
            SchoolMapWizardParams(
                schoolName = "Лицей №1535",
                floorCount = 4,
                irregularFloors = true,
                roomNumberingHint = "101–115, 201–215, 301–320, 401–410",
                floorHeightMeters = 3.8f,
            )
        )

        assertTrue(prompt.contains("Лицей №1535"))
        assertTrue(prompt.contains("4"))
        assertTrue(prompt.contains("3.8"))
        assertTrue(prompt.contains("101–115"))
        assertTrue(prompt.contains("уточняющие вопросы"))
        assertTrue(prompt.contains("outline"))
        assertTrue(prompt.contains("connectsFloors"))
        assertTrue(prompt.contains("```json"))
    }
}

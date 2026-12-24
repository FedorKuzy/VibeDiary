package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.feature.schoolmap.AccelerometerStepDetector
import ru.mesh.expressive.feature.schoolmap.BarometerCalibration
import ru.mesh.expressive.feature.schoolmap.HeadingSource
import ru.mesh.expressive.feature.schoolmap.MapPoint2D
import ru.mesh.expressive.feature.schoolmap.PdrConfig
import ru.mesh.expressive.feature.schoolmap.PdrNavigationMode
import ru.mesh.expressive.feature.schoolmap.SchoolFloorPlan
import ru.mesh.expressive.feature.schoolmap.SchoolGpsAnchorConfig
import ru.mesh.expressive.feature.schoolmap.SchoolIndoorPdrEngine
import ru.mesh.expressive.feature.schoolmap.SensorCapabilities
import ru.mesh.expressive.feature.schoolmap.StepSource
import ru.mesh.expressive.feature.schoolmap.TurnDetector
import ru.mesh.expressive.feature.schoolmap.TurnType
import ru.mesh.expressive.feature.schoolmap.advancePointBySteps
import ru.mesh.expressive.feature.schoolmap.createDemoIrregularSchoolMap
import ru.mesh.expressive.feature.schoolmap.distance2D
import ru.mesh.expressive.feature.schoolmap.extractCorridorJunctions
import ru.mesh.expressive.feature.schoolmap.extractGimbalSafeHeadingFromRotationMatrix
import ru.mesh.expressive.feature.schoolmap.mapMatchToCorridors
import ru.mesh.expressive.feature.schoolmap.projectPointToSegment
import ru.mesh.expressive.feature.schoolmap.shortestAngleDeltaDeg
import ru.mesh.expressive.feature.schoolmap.smoothHeadingCircularDeg
import kotlin.math.PI
import kotlin.math.sin

class SchoolIndoorPdrTest {

    @Test
    fun `advancePointBySteps moves accurately along cardinal and diagonal headings`() {
        val origin = MapPoint2D(50f, 50f)
        // 10 шагов * 0.68 м = 6.8 м; масштаб 60 м на 100 ед. -> 11.3333 ед. карты
        val expectedUnits = 10 * 0.68f * (100f / 60f)

        val north = advancePointBySteps(origin, steps = 10, headingDeg = 0f, strideLengthMeters = 0.68f, mapWidthMeters = 60f)
        assertEquals(50f, north.x, 0.01f)
        assertEquals(50f - expectedUnits, north.y, 0.01f)

        val east = advancePointBySteps(origin, steps = 10, headingDeg = 90f, strideLengthMeters = 0.68f, mapWidthMeters = 60f)
        assertEquals(50f + expectedUnits, east.x, 0.01f)
        assertEquals(50f, east.y, 0.01f)

        val south = advancePointBySteps(origin, steps = 10, headingDeg = 180f, strideLengthMeters = 0.68f, mapWidthMeters = 60f)
        assertEquals(50f, south.x, 0.01f)
        assertEquals(50f + expectedUnits, south.y, 0.01f)

        val west = advancePointBySteps(origin, steps = 10, headingDeg = 270f, strideLengthMeters = 0.68f, mapWidthMeters = 60f)
        assertEquals(50f - expectedUnits, west.x, 0.01f)
        assertEquals(50f, west.y, 0.01f)

        val northEast = advancePointBySteps(origin, steps = 10, headingDeg = 45f, strideLengthMeters = 0.68f, mapWidthMeters = 60f)
        assertEquals(expectedUnits, distance2D(origin, northEast), 0.02f)
        assertTrue(northEast.x > origin.x && northEast.y < origin.y)
    }

    @Test
    fun `engine advances position by N steps along corridor and tracks distance`() {
        val map = createDemoIrregularSchoolMap()
        val engine = SchoolIndoorPdrEngine(
            initialMap = map,
            initialConfig = PdrConfig(strideLengthMeters = 0.68f, mapWidthMeters = 60f),
        )
        engine.resetPosition(position = MapPoint2D(20f, 46f), floor = 1, headingDeg = 90f, resetStats = true)

        repeat(8) { idx ->
            engine.onStepDetected(timestampMs = 1_000L + idx * 550L, count = 1, source = StepSource.HARDWARE_STEP_DETECTOR)
        }

        val state = engine.state.value
        val expectedX = 20f + 8 * 0.68f * (100f / 60f)
        assertEquals(8, state.stepCount)
        assertEquals(8 * 0.68f, state.distanceMeters, 0.01f)
        assertEquals(expectedX, state.position.x, 0.15f)
        assertEquals(46f, state.position.y, 0.01f)
        assertTrue(state.estimatedDriftUnits > 0f)
    }

    @Test
    fun `circular heading smoothing has no jump across 360 to 0 boundary`() {
        assertEquals(90f, shortestAngleDeltaDeg(350f, 80f), 0.01f)
        assertEquals(-90f, shortestAngleDeltaDeg(10f, 280f), 0.01f)
        assertEquals(10f, shortestAngleDeltaDeg(355f, 5f), 0.01f)
        assertEquals(-10f, shortestAngleDeltaDeg(5f, 355f), 0.01f)

        val midAcrossNorth = smoothHeadingCircularDeg(previousDeg = 355f, newDeg = 5f, alpha = 0.5f)
        assertEquals(0f, midAcrossNorth, 0.05f)

        val gentleBack = smoothHeadingCircularDeg(previousDeg = 5f, newDeg = 355f, alpha = 0.25f)
        assertEquals(2.5f, gentleBack, 0.05f)
    }

    @Test
    fun `turn detector recognizes right 90 across 350 to 80, left 90, and 180 u-turn`() {
        // 1. Поворот направо 90° через границу 350° -> 80°
        val rightDetector = TurnDetector(windowMs = 2_400L)
        assertNull(rightDetector.onHeading(350f, 0L))
        assertNull(rightDetector.onHeading(20f, 450L))
        assertNull(rightDetector.onHeading(50f, 900L))
        val rightTurn = rightDetector.onHeading(80f, 1_400L)
        assertNotNull("Expected RIGHT_90 across 350->80", rightTurn)
        assertEquals(TurnType.RIGHT_90, rightTurn!!.type)
        assertEquals(90f, rightTurn.deltaYawDeg, 1.0f)
        // Повторное удержание курса не должно дублировать поворот
        assertNull(rightDetector.onHeading(82f, 1_800L))

        // 2. Поворот налево 90° через границу 15° -> 285°
        val leftDetector = TurnDetector(windowMs = 2_400L)
        assertNull(leftDetector.onHeading(15f, 0L))
        assertNull(leftDetector.onHeading(345f, 500L))
        assertNull(leftDetector.onHeading(315f, 1_000L))
        val leftTurn = leftDetector.onHeading(285f, 1_500L)
        assertNotNull("Expected LEFT_90 across 15->285", leftTurn)
        assertEquals(TurnType.LEFT_90, leftTurn!!.type)
        assertEquals(-90f, leftTurn.deltaYawDeg, 1.0f)

        // 3. Разворот на 180° через границу 350° -> 80° -> 170° за 1.8 сек
        val uTurnDetector = TurnDetector(windowMs = 2_400L)
        val detectedTypes = mutableListOf<TurnType>()
        listOf(
            0L to 350f,
            450L to 35f,
            900L to 80f,
            1_350L to 125f,
            1_800L to 170f,
        ).forEach { (ts, h) ->
            uTurnDetector.onHeading(h, ts)?.let { detectedTypes.add(it.type) }
        }
        assertTrue("Expected U_TURN_180 in $detectedTypes", TurnType.U_TURN_180 in detectedTypes)

        // 4. Прямая ходьба с покачиванием ±12° — ложных поворотов быть не должно
        val straightDetector = TurnDetector(windowMs = 2_400L)
        val swayEvents = listOf(0f, 10f, 352f, 8f, 355f, 11f, 350f, 4f).mapIndexedNotNull { i, h ->
            straightDetector.onHeading(h, i * 350L)
        }
        assertTrue("Straight sway must not trigger turns, got $swayEvents", swayEvents.isEmpty())
    }

    @Test
    fun `accelerometer step detector counts walking cadence and rejects hand shake and refractory taps`() {
        // 1. Обычная ходьба ~1.7 Гц (50 Гц выборка, 4.2 сек -> ~7 шагов)
        val walkDetector = AccelerometerStepDetector(minStepIntervalMs = 320L)
        var walkSteps = 0
        for (i in 0..210) {
            val tMs = i * 20L
            val tSec = tMs / 1000.0
            val az = (9.81 + 2.5 * sin(2.0 * PI * 1.7 * tSec)).toFloat()
            if (walkDetector.onSample(0f, 0f, az, tMs, isLinearAcceleration = false)) {
                walkSteps++
            }
        }
        assertTrue("Expected 5..8 walking steps, got $walkSteps", walkSteps in 5..8)

        // 2. Быстрая тряска в руке ~10 Гц — 2-каскадный ФНЧ должен полностью отфильтровать
        val shakeDetector = AccelerometerStepDetector(minStepIntervalMs = 320L)
        var shakeSteps = 0
        for (i in 0..150) {
            val tMs = i * 20L
            val tSec = tMs / 1000.0
            val az = (9.81 + 2.0 * sin(2.0 * PI * 10.0 * tSec)).toFloat()
            if (shakeDetector.onSample(0.4f, -0.4f, az, tMs, isLinearAcceleration = false)) {
                shakeSteps++
            }
        }
        assertEquals("High-frequency hand shake must produce 0 steps", 0, shakeSteps)

        // 3. Проверка рефрактерного периода 320 мс: два резких импульса с интервалом 180 мс -> максимум 1 шаг
        val refractoryDetector = AccelerometerStepDetector(minStepIntervalMs = 320L)
        var rapidSteps = 0
        val sampleTimesAndAz = buildList {
            for (i in 0..15) add(i * 20L to 9.81f) // стабилизация гравитации
            // Импульс 1 около t = 400 мс
            add(340L to 12.5f); add(360L to 14.5f); add(380L to 15.0f); add(400L to 12.0f); add(420L to 9.0f); add(440L to 8.5f)
            // Импульс 2 через 160 мс (t = 540 мс < 320 мс рефрактерного окна!)
            add(480L to 12.5f); add(500L to 15.0f); add(520L to 15.5f); add(540L to 11.5f); add(560L to 8.8f)
        }
        for ((ts, az) in sampleTimesAndAz) {
            if (refractoryDetector.onSample(0f, 0f, az, ts, isLinearAcceleration = false)) {
                rapidSteps++
            }
        }
        assertEquals("Refractory 320ms must accept first impulse and block second rapid impulse", 1, rapidSteps)
    }

    @Test
    fun `mapMatchToCorridors keeps blue dot inside corridors and never lets it walk through walls`() {
        val map = createDemoIrregularSchoolMap()
        val floor1 = map.floorByNumber(1)!!

        // Проверка прямой проекции на горизонтальный отрезок
        val segProj = projectPointToSegment(
            point = MapPoint2D(50f, 20f),
            segStart = MapPoint2D(14f, 46f),
            segEnd = MapPoint2D(86f, 46f),
        )
        assertEquals(50f, segProj.projected.x, 0.01f)
        assertEquals(46f, segProj.projected.y, 0.01f)
        assertEquals(26f, segProj.distance, 0.01f)

        // Точка далеко внутри кабинета 103 (x=42, y=22) должна вернуться строго на коридор y=46
        val matchFromWall = mapMatchToCorridors(MapPoint2D(42f, 22f), floor1, headingDeg = 0f)
        assertEquals(42f, matchFromWall.matchedPoint.x, 0.01f)
        assertEquals(46f, matchFromWall.matchedPoint.y, 0.01f)
        assertFalse(matchFromWall.usedOutlineFallback)

        // Если шагать строго на север (в стену кабинета) от коридора y=46, синяя точка остаётся на коридоре!
        val engine = SchoolIndoorPdrEngine(initialMap = map)
        engine.resetPosition(MapPoint2D(42f, 46f), floor = 1, headingDeg = 0f, resetStats = true)
        repeat(6) { idx ->
            engine.onStepDetected(timestampMs = 1_000L + idx * 500L, count = 1)
        }
        assertEquals(46f, engine.state.value.position.y, 0.05f)
        assertEquals(42f, engine.state.value.position.x, 0.05f)
    }

    @Test
    fun `barometer floor change snaps position to nearest connecting stair and resets drift`() {
        val map = createDemoIrregularSchoolMap()
        val engine = SchoolIndoorPdrEngine(initialMap = map)

        // Стоим на 1 этаже у (62, 46) — ближе к Восточной лестнице (68, 46), чем к Западной (24, 46)
        engine.resetPosition(MapPoint2D(62f, 46f), floor = 1, headingDeg = 90f, resetStats = true)
        engine.onStepDetected(timestampMs = 1_000L, count = 4) // накапливаем небольшой дрейф
        assertTrue(engine.state.value.estimatedDriftUnits > 0f)

        val snappedEast = engine.onBarometerFloorChanged(newFloor = 2)
        assertNotNull(snappedEast)
        assertEquals("stair_east", snappedEast!!.id)
        assertEquals(2, engine.state.value.floor)
        assertEquals(68f, engine.state.value.position.x, 0.01f)
        assertEquals(46f, engine.state.value.position.y, 0.01f)
        assertEquals(0f, engine.state.value.estimatedDriftUnits, 0.001f)

        // Переходим ближе к Западной лестнице (24, 46) на 2 этаже и поднимаемся на 3 этаж по давлению барометра
        engine.resetPosition(MapPoint2D(28f, 46f), floor = 2, headingDeg = 270f, resetStats = false)
        val cal = BarometerCalibration(refPressureHpa = 1013.25f, refFloor = 2)
        // Понижение давления ~0.42 гПа соответствует подъёму на ~3.5 м (+1 этаж -> 3 этаж)
        val estimatedFloor = engine.onBarometerPressure(currentHpa = 1012.83f, calibration = cal)
        assertEquals(3, estimatedFloor)
        assertEquals(3, engine.state.value.floor)
        assertEquals("stair_west", engine.state.value.lastSnappedStair?.id)
        assertEquals(24f, engine.state.value.position.x, 0.01f)
        assertEquals(46f, engine.state.value.position.y, 0.01f)
    }

    @Test
    fun `detecting 90 degree turn near corridor junction snaps position and zeroes drift`() {
        val map = createDemoIrregularSchoolMap()
        val floor1 = map.floorByNumber(1)!!
        val junctions = extractCorridorJunctions(floor1, map.stairsOnFloor(1))
        assertTrue(
            "Expected T-junction near (24, 46) on demo floor 1, found $junctions",
            junctions.any { distance2D(it.point, MapPoint2D(24f, 46f)) < 0.5f },
        )

        val engine = SchoolIndoorPdrEngine(
            initialMap = map,
            initialConfig = PdrConfig(turnSnapRadiusUnits = 8.0f),
        )
        // Идём на восток по коридору y=46 и проскочили перекрёсток (24, 46) из-за дрейфа шагомера на +4.5 ед. -> (28.5, 46)
        engine.resetPosition(MapPoint2D(24.0f, 46f), floor = 1, headingDeg = 90f, resetStats = true)
        engine.onStepDetected(timestampMs = 500L, count = 4) // +4.53 ед. -> x ≈ 28.53, drift > 0
        assertTrue("Position should have drifted past x=24", engine.state.value.position.x > 27.5f)
        assertTrue("Drift must be positive before turn", engine.state.value.estimatedDriftUnits > 0f)

        // Совершаем поворот направо на 90° (с 90° -> 180° на юг в боковой коридор)
        engine.onHeadingSample(rawSensorHeadingDeg = 90f, timestampMs = 1_000L, applySmoothing = false)
        engine.onHeadingSample(rawSensorHeadingDeg = 120f, timestampMs = 1_400L, applySmoothing = false)
        engine.onHeadingSample(rawSensorHeadingDeg = 150f, timestampMs = 1_800L, applySmoothing = false)
        val turn = engine.onHeadingSample(rawSensorHeadingDeg = 180f, timestampMs = 2_200L, applySmoothing = false)

        assertNotNull("Expected RIGHT_90 turn event", turn)
        assertEquals(TurnType.RIGHT_90, turn!!.type)
        assertNotNull("Expected snap to corridor junction (24, 46)", turn.snappedJunction)
        assertEquals(24f, turn.snappedJunction!!.x, 0.05f)
        assertEquals(46f, turn.snappedJunction!!.y, 0.05f)
        assertTrue("Expected positive drift reset distance", turn.driftResetUnits > 3.5f)

        // Позиция и накопленный дрейф обнулены строго в узле перекрёстка!
        assertEquals(24f, engine.state.value.position.x, 0.05f)
        assertEquals(46f, engine.state.value.position.y, 0.05f)
        assertEquals(0f, engine.state.value.estimatedDriftUnits, 0.001f)

        // А если повернули далеко от перекрёстков (> 8 ед., например в центре (46, 46)), телепорта быть не должно
        engine.resetPosition(MapPoint2D(46f, 46f), floor = 1, headingDeg = 90f, resetStats = true)
        engine.onHeadingSample(90f, timestampMs = 5_000L, applySmoothing = false)
        val farTurn = engine.onHeadingSample(180f, timestampMs = 5_800L, applySmoothing = false)
        assertNotNull(farTurn)
        assertNull("Must not snap when farther than 8 units from any junction", farTurn!!.snappedJunction)
        assertEquals(46f, engine.state.value.position.x, 0.01f)
    }

    @Test
    fun `optional GPS anchor ignores poor indoor accuracy over 20m and softly corrects accurate outdoor fix`() {
        val map = createDemoIrregularSchoolMap()
        val anchor = SchoolGpsAnchorConfig(
            anchorLat = 55.7558,
            anchorLon = 37.6173,
            anchorMapPoint = MapPoint2D(36f, 46f),
            anchorFloor = 1,
            mapNorthBearingDeg = 0f,
            maxApplyAccuracyMeters = 15f,
            rejectAccuracyMeters = 20f,
        )
        val engine = SchoolIndoorPdrEngine(
            initialMap = map,
            initialConfig = PdrConfig(mapWidthMeters = 60f, gpsAnchor = anchor),
        )
        engine.resetPosition(MapPoint2D(20f, 46f), floor = 1, headingDeg = 90f, resetStats = true)

        // Внутри здания GPS точность 28 м (> 20 м) -> полностью игнорируется!
        val poorResult = engine.onGpsFix(lat = 55.7558, lon = 37.6173, accuracyMeters = 28f, isInitialFix = true)
        assertFalse(poorResult.applied)
        assertEquals(20f, engine.state.value.position.x, 0.01f)

        // Средняя точность 17 м (>= 15 м) -> тоже игнорируется
        val midResult = engine.onGpsFix(lat = 55.7558, lon = 37.6173, accuracyMeters = 17f, isInitialFix = true)
        assertFalse(midResult.applied)
        assertEquals(20f, engine.state.value.position.x, 0.01f)

        // У входа во дворе точность 6 м (< 15 м) -> мягко подтягивает к якорю на коридоре!
        val goodResult = engine.onGpsFix(lat = 55.7558, lon = 37.6173, accuracyMeters = 6f, isInitialFix = true)
        assertTrue(goodResult.applied)
        assertNotNull(goodResult.correctedPoint)
        assertTrue("Expected soft shift toward anchor x=36", engine.state.value.position.x > 28f)
        assertEquals(46f, engine.state.value.position.y, 0.05f)
    }

    @Test
    fun `sensor capabilities report honest fallback modes and gimbal-safe rotation extraction works`() {
        val full = SensorCapabilities(hasStepDetector = true, hasAccelerometer = true, hasGyroOrRotation = true, hasBarometer = true)
        assertEquals(PdrNavigationMode.FULL_PDR, full.mode)

        val stepsOnly = SensorCapabilities(hasStepDetector = false, hasAccelerometer = true, hasGyroOrRotation = false, hasBarometer = false)
        assertEquals(PdrNavigationMode.STEPS_ONLY, stepsOnly.mode)

        val baroOnly = SensorCapabilities(hasStepDetector = false, hasAccelerometer = false, hasGyroOrRotation = false, hasBarometer = true)
        assertEquals(PdrNavigationMode.BAROMETER_ONLY, baroOnly.mode)

        val manual = SensorCapabilities(hasStepDetector = false, hasAccelerometer = false, hasGyroOrRotation = false, hasBarometer = false)
        assertEquals(PdrNavigationMode.MANUAL_ONLY, manual.mode)

        // Единичная матрица вращения (телефон лежит горизонтально экраном вверх, верхом на север) -> 0°
        val identity = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
            0f, 0f, 1f,
        )
        assertEquals(0f, extractGimbalSafeHeadingFromRotationMatrix(identity)!!, 0.05f)

        // Телефон поднят вертикально на 90° и направлен камерой на восток (+East = -Z устройства) -> 90°
        val verticalEast = floatArrayOf(
            0f, 0f, -1f,
            -1f, 0f, 0f,
            0f, 1f, 0f,
        )
        assertEquals(90f, extractGimbalSafeHeadingFromRotationMatrix(verticalEast)!!, 0.05f)

        // Проверка фоллбека карты без коридоров: удержание внутри контура outline
        val noCorridorFloor = SchoolFloorPlan(
            floor = 1,
            label = "1 этаж",
            outline = listOf(
                MapPoint2D(10f, 10f),
                MapPoint2D(90f, 10f),
                MapPoint2D(90f, 90f),
                MapPoint2D(10f, 90f),
            ),
            rooms = emptyList(),
            corridors = emptyList(),
        )
        val matched = mapMatchToCorridors(MapPoint2D(99f, 50f), noCorridorFloor)
        assertTrue(matched.usedOutlineFallback)
        assertEquals(90f, matched.matchedPoint.x, 0.05f)
        assertEquals(50f, matched.matchedPoint.y, 0.05f)
    }

    @Test
    fun `setStartAtRoom auto-calibrates northOffsetDeg toward corridor exit`() {
        val map = createDemoIrregularSchoolMap()
        val room101 = map.roomById("r_101")!!
        val engine = SchoolIndoorPdrEngine(initialMap = map)

        // Сырой гироскоп сейчас показывает 210°
        engine.onHeadingSample(210f, timestampMs = 100L, source = HeadingSource.GAME_ROTATION_VECTOR, applySmoothing = false)
        // Задаём стартовый кабинет 101 с целью на восток к лестнице (24, 46)
        engine.setStartAtRoom(
            room = room101,
            preferredNextPoint = MapPoint2D(24f, 46f),
            snapToCorridor = true,
            resetStats = true,
        )

        val st = engine.state.value
        assertTrue(st.isCalibrated)
        assertEquals("r_101", st.startRoomId)
        assertEquals(1, st.floor)
        assertEquals(46f, st.position.y, 0.05f)
        // Направление от выхода из 101 (x≈14.5, y=46) к (24, 46) — строго на восток (90°)
        assertEquals(90f, st.headingDeg, 1.0f)
    }
}

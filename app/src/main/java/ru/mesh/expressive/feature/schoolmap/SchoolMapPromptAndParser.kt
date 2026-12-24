package ru.mesh.expressive.feature.schoolmap

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

data class SchoolMapWizardParams(
    val schoolName: String = "",
    val floorCount: Int = 3,
    val irregularFloors: Boolean = true,
    val roomNumberingHint: String = "101–108, 201–208, 301–312",
    val floorHeightMeters: Float = 3.5f,
)

/**
 * Генерирует подробный промпт для внешнего ИИ (ChatGPT / DeepSeek / Gemini),
 * куда пользователь прикрепляет фото плана эвакуации или схемы этажей школы.
 */
fun buildSchoolMapAiPrompt(params: SchoolMapWizardParams): String {
    val cleanName = params.schoolName.trim().ifBlank { "Моя школа" }
    val floors = params.floorCount.coerceIn(1, 6)
    val heightStr = String.format(Locale.US, "%.1f", params.floorHeightMeters.coerceIn(2.2f, 6.0f))
    val numbering = params.roomNumberingHint.trim().ifBlank { "101–108, 201–208, 301–312" }
    val shapeRequirement = if (params.irregularFloors) {
        "Да — этажи имеют сложную НЕ-квадратную форму (Г-образная, П-образная, пристройки, арки; верхние этажи могут быть больше, меньше или другой формы, чем нижние). Опиши контур каждого этажа точным массивом вершин `outline`!"
    } else {
        "Здание преимущественно прямоугольное, но если на фото видны выступы или пристройки — отрази их в `outline`."
    }

    return buildString {
        appendLine("Ты помогаешь оцифровать план школы для интерактивной многоэтажной карты и навигатора в приложении VibeДневник.")
        appendLine("Я прикреплю фото планов эвакуации или схем этажей школы.")
        appendLine()
        appendLine("### Параметры моей школы:")
        appendLine("- Название: $cleanName")
        appendLine("- Количество этажей: $floors")
        appendLine("- Сложная форма этажей / пристройки: $shapeRequirement")
        appendLine("- Подсказка по нумерации кабинетов: $numbering")
        appendLine("- Примерная высота этажа: $heightStr м (для барометра)")
        appendLine()
        appendLine("### ВАЖНО — порядок работы:")
        appendLine("1. Сначала внимательно изучи прикреплённые фото/схемы.")
        appendLine("2. Если на схеме что-то непонятно или плохо читается — **НЕ выдумывай**, а сначала задай мне короткие уточняющие вопросы:")
        appendLine("   - точная форма каждого этажа и наличие пристроек / крыльев (например, отличается ли 3-й этаж от 2-го);")
        appendLine("   - где находятся все лестницы и какие именно этажи каждая лестница соединяет;")
        appendLine("   - нечитаемые номера кабинетов, расположение столовой, спортзала, актового зала, библиотеки, туалетов и главного входа;")
        appendLine("   - как соотносятся этажи друг над другом по координатам (чтобы лестницы совпадали по x, y).")
        appendLine("3. После уточнений (или сразу, если на фото всё однозначно) выдай ОДИН чистый блок ```json ... ``` строго по схеме ниже.")
        appendLine()
        appendLine("### Система координат и правила:")
        appendLine("- Координаты нормализованы от `0` до `100` (`x`: слева направо, `y`: сверху вниз).")
        appendLine("- Все этажи выровнены в общей сетке `0..100` так, чтобы лестницы имели одинаковые `(x, y)` на всех этажах, которые они соединяют.")
        appendLine("- Контур этажа `outline` — замкнутый список точек (от 3 вершин и больше; для Г/П-образного этажа — 6..12 вершин).")
        appendLine("- Для каждого кабинета задай `x, y, w, h` (и опционально `polygon`, если помещение сложной формы).")
        appendLine("- Допустимые значения `type`: `CLASSROOM`, `GYM`, `CANTEEN`, `WC`, `LIBRARY`, `EXIT`, `STAIRS`, `OTHER`.")
        appendLine("- В `corridors` укажи отрезки коридоров `[{\"first\":{\"x\":..,\"y\":..},\"second\":{\"x\":..,\"y\":..}}]`, соединяющие крылья и лестницы.")
        appendLine()
        appendLine("### Формат JSON (`SchoolMapConfig`):")
        appendLine("```json")
        appendLine("{")
        appendLine("  \"schoolName\": \"$cleanName\",")
        appendLine("  \"floorHeightMeters\": $heightStr,")
        appendLine("  \"stairs\": [")
        appendLine("    { \"id\": \"stair_1\", \"label\": \"Главная лестница\", \"x\": 24, \"y\": 48, \"connectsFloors\": [1, 2, 3] }")
        appendLine("  ],")
        appendLine("  \"floors\": [")
        appendLine("    {")
        appendLine("      \"floor\": 1,")
        appendLine("      \"label\": \"1 этаж\",")
        appendLine("      \"outline\": [")
        appendLine("        { \"x\": 8, \"y\": 12 }, { \"x\": 92, \"y\": 12 }, { \"x\": 92, \"y\": 62 },")
        appendLine("        { \"x\": 46, \"y\": 62 }, { \"x\": 46, \"y\": 88 }, { \"x\": 8, \"y\": 88 }")
        appendLine("      ],")
        appendLine("      \"corridors\": [")
        appendLine("        { \"first\": { \"x\": 16, \"y\": 46 }, \"second\": { \"x\": 84, \"y\": 46 } }")
        appendLine("      ],")
        appendLine("      \"rooms\": [")
        appendLine("        { \"id\": \"r_101\", \"number\": \"101\", \"label\": \"Русский язык\", \"floor\": 1, \"x\": 10, \"y\": 14, \"w\": 16, \"h\": 22, \"type\": \"CLASSROOM\" },")
        appendLine("        { \"id\": \"r_canteen\", \"number\": \"\", \"label\": \"Столовая\", \"floor\": 1, \"x\": 62, \"y\": 14, \"w\": 28, \"h\": 24, \"type\": \"CANTEEN\" }")
        appendLine("      ]")
        appendLine("    }")
        appendLine("  ]")
        appendLine("}")
        appendLine("```")
        appendLine("Готов(а) смотреть схему? Задай уточняющие вопросы или сразу сформируй JSON, если я уже прикрепил(а) фото!")
    }
}

/**
 * Извлекает JSON-блок из ответа ИИ (включая ```json ... ``` среди пояснений),
 * парсит, валидирует и нормализует координаты в 0..100.
 */
fun parseSchoolMapJson(raw: String): Result<SchoolMapConfig> = runCatching {
    val jsonCandidate = extractJsonPayload(raw)
        ?: throw IllegalArgumentException("Не найден JSON-объект карты школы. Скопируйте блок ```json ... ``` из ответа ИИ.")

    val root = JsonParser.parseString(jsonCandidate)
        ?.takeIf { it.isJsonObject }
        ?.asJsonObject
        ?: throw IllegalArgumentException("Корень JSON должен быть объектом `{ ... }`.")

    val schoolName = root.optString("schoolName", "school_name", "name")
        ?.takeIf { it.isNotBlank() }
        ?: "Моя школа"
    val floorHeightMeters = (root.optFloat("floorHeightMeters", "floor_height_meters", "floorHeight") ?: 3.5f)
        .coerceIn(2.2f, 6.0f)

    val rawFloorsArray = root.getAsJsonArray("floors")
        ?: throw IllegalArgumentException("В JSON отсутствует массив `floors`.")
    if (rawFloorsArray.size() == 0) {
        throw IllegalArgumentException("Массив `floors` пуст — добавьте хотя бы один этаж.")
    }

    val usedRoomIds = HashSet<String>()
    val parsedFloors = mutableListOf<SchoolFloorPlan>()

    for (floorIdx in 0 until rawFloorsArray.size()) {
        val fObj = rawFloorsArray.get(floorIdx)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
        val floorNum = fObj.optInt("floor", "number", "level") ?: (floorIdx + 1)
        val floorLabel = fObj.optString("label", "name", "title")
            ?.takeIf { it.isNotBlank() }
            ?: "$floorNum этаж"

        val outline = parsePointList(fObj.get("outline"))
        val corridors = parseCorridors(fObj.get("corridors"))

        val rooms = mutableListOf<SchoolRoom>()
        val roomsArr = fObj.get("rooms")?.takeIf { it.isJsonArray }?.asJsonArray
        if (roomsArr != null) {
            for (rIdx in 0 until roomsArr.size()) {
                val rObj = roomsArr.get(rIdx)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val number = rObj.optString("number", "roomNumber", "room_number", "code").orEmpty().trim()
                val label = rObj.optString("label", "name", "title").orEmpty().trim()
                val roomFloor = rObj.optInt("floor") ?: floorNum
                val polygon = parsePointList(rObj.get("polygon"))

                var x = rObj.optFloat("x") ?: Float.NaN
                var y = rObj.optFloat("y") ?: Float.NaN
                var w = rObj.optFloat("w", "width") ?: Float.NaN
                var h = rObj.optFloat("h", "height") ?: Float.NaN

                if (polygon.size >= 3 && (x.isNaN() || y.isNaN() || w.isNaN() || h.isNaN())) {
                    val minX = polygon.minOf { it.x }
                    val minY = polygon.minOf { it.y }
                    val maxX = polygon.maxOf { it.x }
                    val maxY = polygon.maxOf { it.y }
                    if (x.isNaN()) x = minX
                    if (y.isNaN()) y = minY
                    if (w.isNaN()) w = (maxX - minX).coerceAtLeast(2f)
                    if (h.isNaN()) h = (maxY - minY).coerceAtLeast(2f)
                }
                if (x.isNaN() || y.isNaN()) continue
                if (w.isNaN() || w <= 0f) w = 10f
                if (h.isNaN() || h <= 0f) h = 10f

                val rawType = rObj.optString("type", "kind", "category")
                val type = SchoolRoomType.fromRaw(rawType ?: label)

                val baseId = rObj.optString("id")
                    ?.takeIf { it.isNotBlank() }
                    ?: buildString {
                        append("f")
                        append(roomFloor)
                        append("_")
                        append(number.ifBlank { label.ifBlank { "room_${rIdx + 1}" } })
                    }.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9а-яё_-]"), "_")
                var uniqueId = baseId
                var suffix = 2
                while (!usedRoomIds.add(uniqueId)) {
                    uniqueId = "${baseId}_${suffix++}"
                }

                rooms.add(
                    SchoolRoom(
                        id = uniqueId,
                        number = number,
                        label = label.ifBlank { if (number.isNotBlank()) "Кабинет $number" else type.displayName },
                        floor = roomFloor,
                        x = x,
                        y = y,
                        w = w,
                        h = h,
                        type = type,
                        polygon = if (polygon.size >= 3) polygon else emptyList(),
                    )
                )
            }
        }

        val effectiveOutline = if (outline.size >= 3) {
            outline
        } else {
            deriveOutlineFromRoomsAndCorridors(rooms, corridors)
        }

        parsedFloors.add(
            SchoolFloorPlan(
                floor = floorNum,
                label = floorLabel,
                outline = effectiveOutline,
                rooms = rooms,
                corridors = corridors,
            )
        )
    }

    if (parsedFloors.isEmpty()) {
        throw IllegalArgumentException("Не удалось прочитать ни одного этажа из JSON.")
    }
    val totalRooms = parsedFloors.sumOf { it.rooms.size }
    if (totalRooms == 0) {
        throw IllegalArgumentException("На карте нет ни одного кабинета (`rooms`).")
    }

    val floorNumbers = parsedFloors.map { it.floor }.distinct().sorted()
    val usedStairIds = HashSet<String>()
    val parsedStairs = mutableListOf<SchoolStair>()
    val stairsArr = root.get("stairs")?.takeIf { it.isJsonArray }?.asJsonArray
    if (stairsArr != null) {
        for (sIdx in 0 until stairsArr.size()) {
            val sObj = stairsArr.get(sIdx)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val sx = sObj.optFloat("x") ?: continue
            val sy = sObj.optFloat("y") ?: continue
            val sLabel = sObj.optString("label", "name", "title")
                ?.takeIf { it.isNotBlank() }
                ?: "Лестница ${sIdx + 1}"
            val rawConnects = sObj.get("connectsFloors") ?: sObj.get("connects_floors") ?: sObj.get("floors")
            val connects = buildList {
                if (rawConnects != null && rawConnects.isJsonArray) {
                    rawConnects.asJsonArray.forEach { el ->
                        runCatching { el.asInt }.getOrNull()?.let { f ->
                            if (f in floorNumbers) add(f)
                        }
                    }
                }
            }.distinct().sorted().ifEmpty { floorNumbers }

            val baseId = sObj.optString("id")?.takeIf { it.isNotBlank() } ?: "stair_${sIdx + 1}"
            var uniqueId = baseId
            var suffix = 2
            while (!usedStairIds.add(uniqueId)) {
                uniqueId = "${baseId}_${suffix++}"
            }
            parsedStairs.add(
                SchoolStair(
                    id = uniqueId,
                    label = sLabel,
                    x = sx,
                    y = sy,
                    connectsFloors = connects,
                )
            )
        }
    }

    val sortedFloors = parsedFloors.sortedBy { it.floor }
    normalizeSchoolMapCoordinates(
        SchoolMapConfig(
            schoolName = schoolName,
            floorHeightMeters = floorHeightMeters,
            floors = sortedFloors,
            stairs = parsedStairs,
        )
    )
}

/**
 * Сериализует [SchoolMapConfig] в чистый JSON, совместимый с [parseSchoolMapJson]
 * (без проблем со стиранием типов Kotlin Pair и R8/ProGuard).
 */
fun serializeSchoolMapJson(config: SchoolMapConfig): String {
    val root = JsonObject()
    root.addProperty("schoolName", config.schoolName)
    root.addProperty("floorHeightMeters", config.floorHeightMeters)

    val stairsArr = JsonArray()
    config.stairs.forEach { stair ->
        val sObj = JsonObject()
        sObj.addProperty("id", stair.id)
        sObj.addProperty("label", stair.label)
        sObj.addProperty("x", stair.x)
        sObj.addProperty("y", stair.y)
        val cf = JsonArray()
        stair.connectsFloors.forEach { cf.add(it) }
        sObj.add("connectsFloors", cf)
        stairsArr.add(sObj)
    }
    root.add("stairs", stairsArr)

    val floorsArr = JsonArray()
    config.floors.forEach { floor ->
        val fObj = JsonObject()
        fObj.addProperty("floor", floor.floor)
        fObj.addProperty("label", floor.label)

        val outlineArr = JsonArray()
        floor.outline.forEach { outlineArr.add(pointToJson(it)) }
        fObj.add("outline", outlineArr)

        val corridorsArr = JsonArray()
        floor.corridors.forEach { (a, b) ->
            val cObj = JsonObject()
            cObj.add("first", pointToJson(a))
            cObj.add("second", pointToJson(b))
            corridorsArr.add(cObj)
        }
        fObj.add("corridors", corridorsArr)

        val roomsArr = JsonArray()
        floor.rooms.forEach { room ->
            val rObj = JsonObject()
            rObj.addProperty("id", room.id)
            rObj.addProperty("number", room.number)
            rObj.addProperty("label", room.label)
            rObj.addProperty("floor", room.floor)
            rObj.addProperty("x", room.x)
            rObj.addProperty("y", room.y)
            rObj.addProperty("w", room.w)
            rObj.addProperty("h", room.h)
            rObj.addProperty("type", room.type.name)
            if (room.polygon.size >= 3) {
                val polyArr = JsonArray()
                room.polygon.forEach { polyArr.add(pointToJson(it)) }
                rObj.add("polygon", polyArr)
            }
            roomsArr.add(rObj)
        }
        fObj.add("rooms", roomsArr)

        floorsArr.add(fObj)
    }
    root.add("floors", floorsArr)

    return GsonBuilder().setPrettyPrinting().create().toJson(root)
}

/**
 * Встроенная демо-карта 3-этажной школы сложной Г/П-образной формы:
 * - 1 этаж: Г-образный + правое крыло (вход, столовая, спортзал, туалет, кабинеты 101–108)
 * - 2 этаж: компактный Г-образный (меньше 3-го этажа! библиотека, туалет, кабинеты 201–208)
 * - 3 этаж: широкий П-образный с надстроенным крылом и актовым залом (больше 2-го этажа! кабинеты 301–312)
 * - 2 лестницы (Западная и Восточная), соединяющие этажи 1–3.
 */
fun createDemoIrregularSchoolMap(): SchoolMapConfig {
    val stairs = listOf(
        SchoolStair(
            id = "stair_west",
            label = "Западная лестница",
            x = 24f,
            y = 46f,
            connectsFloors = listOf(1, 2, 3),
        ),
        SchoolStair(
            id = "stair_east",
            label = "Восточная лестница",
            x = 68f,
            y = 46f,
            connectsFloors = listOf(1, 2, 3),
        ),
    )

    // 1 этаж: Г-образный корпус с правым крылом для спортзала и столовой
    val floor1Outline = listOf(
        MapPoint2D(6f, 12f),
        MapPoint2D(94f, 12f),
        MapPoint2D(94f, 64f),
        MapPoint2D(44f, 64f),
        MapPoint2D(44f, 88f),
        MapPoint2D(6f, 88f),
    )
    val floor1Corridors = listOf(
        MapPoint2D(14f, 46f) to MapPoint2D(86f, 46f),
        MapPoint2D(24f, 46f) to MapPoint2D(24f, 80f),
        MapPoint2D(68f, 46f) to MapPoint2D(68f, 56f),
    )
    val floor1Rooms = listOf(
        SchoolRoom("r_101", "101", "Начальная школа", 1, 8f, 15f, 13f, 22f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_102", "102", "Русский язык", 1, 22f, 15f, 13f, 22f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_103", "103", "Математика", 1, 36f, 15f, 13f, 22f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_104", "104", "Технология", 1, 50f, 15f, 13f, 22f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_canteen", "", "Столовая", 1, 64f, 15f, 28f, 23f, SchoolRoomType.CANTEEN),
        SchoolRoom("r_exit", "", "Главный вход", 1, 32f, 52f, 11f, 10f, SchoolRoomType.EXIT),
        SchoolRoom("r_105", "105", "Музыка", 1, 8f, 52f, 13f, 16f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_106", "106", "ИЗО", 1, 8f, 70f, 13f, 16f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_107", "107", "ОБЖ", 1, 28f, 66f, 14f, 20f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_108", "108", "Медкабинет", 1, 46f, 51f, 14f, 11f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_wc1", "", "Туалет 1 эт.", 1, 61f, 51f, 7f, 11f, SchoolRoomType.WC),
        SchoolRoom("r_gym", "", "Спортзал", 1, 72f, 50f, 20f, 12f, SchoolRoomType.GYM),
    )

    // 2 этаж: компактная Г-образная геометрия (без правого крыла x > 76 — меньше 3-го этажа!)
    val floor2Outline = listOf(
        MapPoint2D(8f, 14f),
        MapPoint2D(76f, 14f),
        MapPoint2D(76f, 60f),
        MapPoint2D(42f, 60f),
        MapPoint2D(42f, 84f),
        MapPoint2D(8f, 84f),
    )
    val floor2Corridors = listOf(
        MapPoint2D(16f, 46f) to MapPoint2D(72f, 46f),
        MapPoint2D(24f, 46f) to MapPoint2D(24f, 78f),
    )
    val floor2Rooms = listOf(
        SchoolRoom("r_201", "201", "Литература", 2, 10f, 17f, 12f, 21f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_202", "202", "История", 2, 23f, 17f, 12f, 21f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_203", "203", "Обществознание", 2, 36f, 17f, 12f, 21f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_204", "204", "География", 2, 49f, 17f, 12f, 21f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_library", "", "Библиотека", 2, 62f, 17f, 12f, 21f, SchoolRoomType.LIBRARY),
        SchoolRoom("r_205", "205", "Английский", 2, 10f, 52f, 12f, 14f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_206", "206", "Английский", 2, 10f, 68f, 12f, 14f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_207", "207", "Немецкий", 2, 28f, 62f, 12f, 20f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_208", "208", "Биология", 2, 45f, 50f, 14f, 9f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_wc2", "", "Туалет 2 эт.", 2, 60f, 50f, 7f, 9f, SchoolRoomType.WC),
    )

    // 3 этаж: расширенный П-образный корпус с обоими южными крыльями и актовым залом (больше 2-го этажа!)
    val floor3Outline = listOf(
        MapPoint2D(4f, 8f),
        MapPoint2D(96f, 8f),
        MapPoint2D(96f, 90f),
        MapPoint2D(62f, 90f),
        MapPoint2D(62f, 62f),
        MapPoint2D(40f, 62f),
        MapPoint2D(40f, 90f),
        MapPoint2D(4f, 90f),
    )
    val floor3Corridors = listOf(
        MapPoint2D(14f, 46f) to MapPoint2D(88f, 46f),
        MapPoint2D(24f, 46f) to MapPoint2D(24f, 82f),
        MapPoint2D(68f, 46f) to MapPoint2D(68f, 82f),
    )
    val floor3Rooms = listOf(
        SchoolRoom("r_301", "301", "Алгебра", 3, 6f, 11f, 12f, 25f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_302", "302", "Геометрия", 3, 19f, 11f, 12f, 25f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_303", "303", "Информатика", 3, 32f, 11f, 12f, 25f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_304", "304", "Физика", 3, 45f, 11f, 13f, 25f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_305", "305", "Химия", 3, 59f, 11f, 13f, 25f, SchoolRoomType.CLASSROOM),
        SchoolRoom(
            id = "r_assembly",
            number = "",
            label = "Актовый зал",
            floor = 3,
            x = 73f,
            y = 11f,
            w = 21f,
            h = 28f,
            type = SchoolRoomType.OTHER,
            polygon = listOf(
                MapPoint2D(73f, 11f),
                MapPoint2D(94f, 11f),
                MapPoint2D(94f, 36f),
                MapPoint2D(88f, 39f),
                MapPoint2D(73f, 39f),
            ),
        ),
        SchoolRoom("r_306", "306", "Робототехника", 3, 6f, 52f, 14f, 17f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_307", "307", "Информатика 2", 3, 6f, 71f, 14f, 17f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_308", "308", "Астрономия", 3, 27f, 64f, 11f, 24f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_309", "309", "Экономика", 3, 44f, 50f, 14f, 10f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_wc3", "", "Туалет 3 эт.", 3, 59f, 50f, 7f, 10f, SchoolRoomType.WC),
        SchoolRoom("r_310", "310", "Право", 3, 73f, 52f, 21f, 11f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_311", "311", "Проектная лаб.", 3, 73f, 65f, 21f, 11f, SchoolRoomType.CLASSROOM),
        SchoolRoom("r_312", "312", "Медиакласс", 3, 73f, 78f, 21f, 10f, SchoolRoomType.CLASSROOM),
    )

    return SchoolMapConfig(
        schoolName = "Демо-школа №1535 (Г/П-корпус)",
        floorHeightMeters = 3.5f,
        floors = listOf(
            SchoolFloorPlan(1, "1 этаж", floor1Outline, floor1Rooms, floor1Corridors),
            SchoolFloorPlan(2, "2 этаж", floor2Outline, floor2Rooms, floor2Corridors),
            SchoolFloorPlan(3, "3 этаж", floor3Outline, floor3Rooms, floor3Corridors),
        ),
        stairs = stairs,
    )
}

private fun pointToJson(p: MapPoint2D): JsonObject = JsonObject().apply {
    addProperty("x", p.x)
    addProperty("y", p.y)
}

private fun extractJsonPayload(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null

    // 1. Поиск ```json ... ``` или ``` ... ```
    val fenceRegex = Regex("```(?:json|JSON)?\\s*\\n?([\\s\\S]*?)```")
    val fenceMatches = fenceRegex.findAll(trimmed).toList()
    for (match in fenceMatches) {
        val candidate = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (candidate.startsWith("{") && candidate.endsWith("}")) {
            return candidate
        }
        val nested = extractBalancedJsonObject(candidate)
        if (nested != null) return nested
    }

    // 2. Поиск первого сбалансированного JSON-объекта в произвольном тексте
    return extractBalancedJsonObject(trimmed)
}

private fun extractBalancedJsonObject(text: String): String? {
    var start = -1
    var depth = 0
    var inString = false
    var escaped = false
    for (i in text.indices) {
        val ch = text[i]
        if (inString) {
            if (escaped) {
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '"') {
                inString = false
            }
            continue
        }
        when (ch) {
            '"' -> inString = true
            '{' -> {
                if (depth == 0) start = i
                depth++
            }
            '}' -> {
                if (depth > 0) {
                    depth--
                    if (depth == 0 && start >= 0) {
                        return text.substring(start, i + 1)
                    }
                }
            }
        }
    }
    return null
}

private fun parsePoint(element: JsonElement?): MapPoint2D? {
    if (element == null || element.isJsonNull) return null
    if (element.isJsonObject) {
        val obj = element.asJsonObject
        val x = obj.optFloat("x") ?: return null
        val y = obj.optFloat("y") ?: return null
        return MapPoint2D(x, y)
    }
    if (element.isJsonArray) {
        val arr = element.asJsonArray
        if (arr.size() >= 2) {
            val x = runCatching { arr.get(0).asFloat }.getOrNull() ?: return null
            val y = runCatching { arr.get(1).asFloat }.getOrNull() ?: return null
            return MapPoint2D(x, y)
        }
    }
    return null
}

private fun parsePointList(element: JsonElement?): List<MapPoint2D> {
    if (element == null || !element.isJsonArray) return emptyList()
    return element.asJsonArray.mapNotNull { parsePoint(it) }
}

private fun parseCorridors(element: JsonElement?): List<Pair<MapPoint2D, MapPoint2D>> {
    if (element == null || !element.isJsonArray) return emptyList()
    val result = mutableListOf<Pair<MapPoint2D, MapPoint2D>>()
    for (item in element.asJsonArray) {
        if (item.isJsonObject) {
            val obj = item.asJsonObject
            val a = parsePoint(obj.get("first") ?: obj.get("from") ?: obj.get("start") ?: obj.get("a"))
            val b = parsePoint(obj.get("second") ?: obj.get("to") ?: obj.get("end") ?: obj.get("b"))
            if (a != null && b != null) {
                result.add(a to b)
            }
        } else if (item.isJsonArray) {
            val arr = item.asJsonArray
            if (arr.size() >= 2) {
                val a = parsePoint(arr.get(0))
                val b = parsePoint(arr.get(1))
                if (a != null && b != null) {
                    result.add(a to b)
                }
            }
        }
    }
    return result
}

private fun deriveOutlineFromRoomsAndCorridors(
    rooms: List<SchoolRoom>,
    corridors: List<Pair<MapPoint2D, MapPoint2D>>,
): List<MapPoint2D> {
    val pts = buildList {
        rooms.forEach { addAll(it.effectivePolygon) }
        corridors.forEach {
            add(it.first)
            add(it.second)
        }
    }
    if (pts.isEmpty()) {
        return listOf(
            MapPoint2D(8f, 12f),
            MapPoint2D(92f, 12f),
            MapPoint2D(92f, 88f),
            MapPoint2D(8f, 88f),
        )
    }
    val pad = 4f
    val minX = (pts.minOf { it.x } - pad).coerceAtLeast(0f)
    val minY = (pts.minOf { it.y } - pad).coerceAtLeast(0f)
    val maxX = (pts.maxOf { it.x } + pad).coerceAtMost(100f)
    val maxY = (pts.maxOf { it.y } + pad).coerceAtMost(100f)
    return listOf(
        MapPoint2D(minX, minY),
        MapPoint2D(maxX, minY),
        MapPoint2D(maxX, maxY),
        MapPoint2D(minX, maxY),
    )
}

/**
 * Единая нормализация всех этажей в диапазон 0..100 с сохранением пропорций между этажами.
 * Если все координаты уже лежат в 0..100 — значения сохраняются без искажений.
 */
private fun normalizeSchoolMapCoordinates(config: SchoolMapConfig): SchoolMapConfig {
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY

    fun observe(x: Float, y: Float) {
        if (!x.isFinite() || !y.isFinite()) return
        minX = min(minX, x)
        minY = min(minY, y)
        maxX = max(maxX, x)
        maxY = max(maxY, y)
    }

    config.floors.forEach { f ->
        f.outline.forEach { observe(it.x, it.y) }
        f.corridors.forEach { (a, b) ->
            observe(a.x, a.y)
            observe(b.x, b.y)
        }
        f.rooms.forEach { r ->
            if (r.polygon.size >= 3) {
                r.polygon.forEach { observe(it.x, it.y) }
            } else {
                observe(r.x, r.y)
                observe(r.x + r.w, r.y + r.h)
            }
        }
    }
    config.stairs.forEach { observe(it.x, it.y) }

    if (!minX.isFinite() || !maxX.isFinite()) return config
    val alreadyNormalized = minX >= 0f && minY >= 0f && maxX <= 100f && maxY <= 100f
    if (alreadyNormalized) return config

    val spanX = (maxX - minX).coerceAtLeast(1f)
    val spanY = (maxY - minY).coerceAtLeast(1f)
    val uniformScale = 92f / max(spanX, spanY)
    val offsetX = 4f + (92f - spanX * uniformScale) / 2f
    val offsetY = 4f + (92f - spanY * uniformScale) / 2f

    fun mapX(v: Float): Float = ((v - minX) * uniformScale + offsetX).coerceIn(0f, 100f)
    fun mapY(v: Float): Float = ((v - minY) * uniformScale + offsetY).coerceIn(0f, 100f)
    fun mapPt(p: MapPoint2D): MapPoint2D = MapPoint2D(mapX(p.x), mapY(p.y))

    return config.copy(
        floors = config.floors.map { f ->
            f.copy(
                outline = f.outline.map(::mapPt),
                corridors = f.corridors.map { (a, b) -> mapPt(a) to mapPt(b) },
                rooms = f.rooms.map { r ->
                    val newPoly = r.polygon.map(::mapPt)
                    val newX = mapX(r.x)
                    val newY = mapY(r.y)
                    val newW = (r.w * uniformScale).coerceAtLeast(1.5f)
                    val newH = (r.h * uniformScale).coerceAtLeast(1.5f)
                    r.copy(
                        x = newX,
                        y = newY,
                        w = newW,
                        h = newH,
                        polygon = newPoly,
                    )
                },
            )
        },
        stairs = config.stairs.map { s ->
            s.copy(x = mapX(s.x), y = mapY(s.y))
        },
    )
}

private fun JsonObject.optString(vararg keys: String): String? {
    for (key in keys) {
        val el = get(key) ?: continue
        if (el.isJsonPrimitive) {
            val s = runCatching { el.asString }.getOrNull()
            if (s != null) return s
        }
    }
    return null
}

private fun JsonObject.optFloat(vararg keys: String): Float? {
    for (key in keys) {
        val el = get(key) ?: continue
        if (el.isJsonPrimitive) {
            val v = runCatching { el.asFloat }.getOrNull()
            if (v != null && v.isFinite()) return v
        }
    }
    return null
}

private fun JsonObject.optInt(vararg keys: String): Int? {
    for (key in keys) {
        val el = get(key) ?: continue
        if (el.isJsonPrimitive) {
            val v = runCatching { el.asInt }.getOrNull()
            if (v != null) return v
        }
    }
    return null
}

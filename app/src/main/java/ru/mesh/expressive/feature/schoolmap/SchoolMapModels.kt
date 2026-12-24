package ru.mesh.expressive.feature.schoolmap

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Нормализованная 2D-точка на плане этажа в системе координат 0..100
 * (x — слева направо, y — сверху вниз).
 */
data class MapPoint2D(
    val x: Float,
    val y: Float,
)

enum class SchoolRoomType(val displayName: String) {
    CLASSROOM("Кабинет"),
    GYM("Спортзал"),
    CANTEEN("Столовая"),
    WC("Туалет"),
    LIBRARY("Библиотека"),
    EXIT("Вход / Выход"),
    STAIRS("Лестница"),
    OTHER("Помещение"),
    ;

    companion object {
        fun fromRaw(raw: String?): SchoolRoomType {
            val clean = raw?.trim().orEmpty()
            if (clean.isBlank()) return CLASSROOM
            entries.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { return it }
            val lower = clean.lowercase()
            return when {
                lower.contains("спорт") || lower.contains("gym") || lower.contains("физк") -> GYM
                lower.contains("столов") || lower.contains("буфет") || lower.contains("canteen") || lower.contains("кафе") -> CANTEEN
                lower.contains("туал") || lower.contains("wc") || lower.contains("сануз") || lower.contains("уборн") -> WC
                lower.contains("библио") || lower.contains("library") || lower.contains("читаль") -> LIBRARY
                lower.contains("выход") || lower.contains("вход") || lower.contains("exit") || lower.contains("вестиб") || lower.contains("гардероб") -> EXIT
                lower.contains("лестн") || lower.contains("stair") -> STAIRS
                lower.contains("каб") || lower.contains("класс") || lower.contains("class") || lower.contains("аудит") -> CLASSROOM
                else -> OTHER
            }
        }
    }
}

/**
 * Кабинет или функциональное помещение на этаже.
 * Поддерживает как прямоугольник (x, y, w, h), так и произвольный многоугольник [polygon].
 */
data class SchoolRoom(
    val id: String,
    val number: String,
    val label: String,
    val floor: Int,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val type: SchoolRoomType = SchoolRoomType.CLASSROOM,
    val polygon: List<MapPoint2D> = emptyList(),
) {
    val effectivePolygon: List<MapPoint2D>
        get() = if (polygon.size >= 3) {
            polygon
        } else {
            listOf(
                MapPoint2D(x, y),
                MapPoint2D(x + w, y),
                MapPoint2D(x + w, y + h),
                MapPoint2D(x, y + h),
            )
        }

    val center: MapPoint2D
        get() {
            if (polygon.size >= 3) {
                var signedArea = 0.0
                var cx = 0.0
                var cy = 0.0
                for (i in polygon.indices) {
                    val p0 = polygon[i]
                    val p1 = polygon[(i + 1) % polygon.size]
                    val cross = p0.x.toDouble() * p1.y.toDouble() - p1.x.toDouble() * p0.y.toDouble()
                    signedArea += cross
                    cx += (p0.x + p1.x) * cross
                    cy += (p0.y + p1.y) * cross
                }
                if (abs(signedArea) > 1e-4) {
                    val factor = 1.0 / (3.0 * signedArea)
                    return MapPoint2D((cx * factor).toFloat(), (cy * factor).toFloat())
                }
                val avgX = polygon.sumOf { it.x.toDouble() } / polygon.size
                val avgY = polygon.sumOf { it.y.toDouble() } / polygon.size
                return MapPoint2D(avgX.toFloat(), avgY.toFloat())
            }
            return MapPoint2D(x + w / 2f, y + h / 2f)
        }

    val displayTitle: String
        get() = when {
            number.isNotBlank() && label.isNotBlank() && !label.equals(number, ignoreCase = true) ->
                "Каб. $number · $label"
            number.isNotBlank() -> "Каб. $number"
            label.isNotBlank() -> label
            else -> type.displayName
        }

    val shortCaption: String
        get() = when {
            number.isNotBlank() -> number
            label.isNotBlank() -> label.take(12)
            else -> type.displayName
        }

    fun containsPoint(point: MapPoint2D): Boolean {
        if (polygon.size >= 3) {
            return isPointInPolygon(point, polygon)
        }
        return point.x >= x && point.x <= x + w && point.y >= y && point.y <= y + h
    }
}

/**
 * Лестница, связывающая указанные этажи [connectsFloors].
 */
data class SchoolStair(
    val id: String,
    val label: String,
    val x: Float,
    val y: Float,
    val connectsFloors: List<Int>,
) {
    val position: MapPoint2D
        get() = MapPoint2D(x, y)
}

/**
 * План одного этажа.
 * [outline] задаёт произвольный многоугольник этажа (Г-образный, П-образный, с пристройками и т.п.),
 * поэтому разные этажи могут иметь разную форму и площадь.
 */
data class SchoolFloorPlan(
    val floor: Int,
    val label: String,
    val outline: List<MapPoint2D>,
    val rooms: List<SchoolRoom>,
    val corridors: List<Pair<MapPoint2D, MapPoint2D>> = emptyList(),
) {
    fun outlineArea(): Float = polygonArea(outline)

    fun boundingBox(): Pair<MapPoint2D, MapPoint2D> {
        val pts = buildList {
            addAll(outline)
            rooms.forEach { addAll(it.effectivePolygon) }
            corridors.forEach {
                add(it.first)
                add(it.second)
            }
        }
        if (pts.isEmpty()) return MapPoint2D(0f, 0f) to MapPoint2D(100f, 100f)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in pts) {
            minX = min(minX, p.x)
            minY = min(minY, p.y)
            maxX = max(maxX, p.x)
            maxY = max(maxY, p.y)
        }
        return MapPoint2D(minX, minY) to MapPoint2D(maxX, maxY)
    }
}

/**
 * Полная конфигурация многоэтажной карты школы.
 */
data class SchoolMapConfig(
    val schoolName: String,
    val floorHeightMeters: Float = 3.5f,
    val floors: List<SchoolFloorPlan>,
    val stairs: List<SchoolStair>,
) {
    fun allRooms(): List<SchoolRoom> = floors.flatMap { it.rooms }

    fun floorByNumber(floor: Int): SchoolFloorPlan? = floors.firstOrNull { it.floor == floor }

    fun roomById(id: String): SchoolRoom? = allRooms().firstOrNull { it.id == id }

    fun availableFloors(): List<Int> = floors.map { it.floor }.distinct().sorted()

    fun stairsOnFloor(floor: Int): List<SchoolStair> = stairs.filter { floor in it.connectsFloors }
}

/**
 * Вычисляет площадь простого многоугольника по формуле Гаусса (shoelace).
 */
fun polygonArea(points: List<MapPoint2D>): Float {
    if (points.size < 3) return 0f
    var sum = 0.0
    for (i in points.indices) {
        val a = points[i]
        val b = points[(i + 1) % points.size]
        sum += a.x.toDouble() * b.y.toDouble() - b.x.toDouble() * a.y.toDouble()
    }
    return (abs(sum) * 0.5).toFloat()
}

/**
 * Проверка попадания точки внутрь многоугольника (ray-casting).
 */
fun isPointInPolygon(point: MapPoint2D, polygon: List<MapPoint2D>): Boolean {
    if (polygon.size < 3) return false
    var inside = false
    var j = polygon.lastIndex
    for (i in polygon.indices) {
        val xi = polygon[i].x
        val yi = polygon[i].y
        val xj = polygon[j].x
        val yj = polygon[j].y
        val intersects = ((yi > point.y) != (yj > point.y)) &&
            (point.x < (xj - xi) * (point.y - yi) / ((yj - yi).takeIf { abs(it) > 1e-6f } ?: 1e-6f) + xi)
        if (intersects) inside = !inside
        j = i
    }
    return inside
}

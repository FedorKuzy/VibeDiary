package ru.mesh.expressive.feature.schoolmap

import java.util.Locale
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Результат построения маршрута между двумя кабинетами школы.
 */
data class SchoolRoute(
    val steps: List<String>,
    val segmentsByFloor: Map<Int, List<MapPoint2D>>,
    val floorChanges: Int,
    val estimatedSeconds: Int,
)

object SchoolMapPathfinder {
    private const val STAIR_COST_PER_FLOOR = 18f
    private const val METERS_PER_MAP_UNIT = 0.65f
    private const val WALK_SPEED_MPS = 1.25f
    private const val SECONDS_PER_FLOOR_CHANGE = 12

    private data class GraphNode(
        val id: String,
        val floor: Int,
        val point: MapPoint2D,
        val stairId: String? = null,
        val stairLabel: String? = null,
        val roomId: String? = null,
    )

    private data class GraphEdge(
        val toId: String,
        val weight: Float,
        val isStairTransition: Boolean = false,
    )

    /**
     * Находит кратчайший маршрут между двумя кабинетами/помещениями [fromRoomId] и [toRoomId]
     * с учётом коридоров и межэтажных лестниц (алгоритм Дейкстры).
     */
    fun findRoute(
        map: SchoolMapConfig,
        fromRoomId: String,
        toRoomId: String,
    ): SchoolRoute? {
        val fromRoom = map.roomById(fromRoomId) ?: return null
        val toRoom = map.roomById(toRoomId) ?: return null

        if (fromRoom.id == toRoom.id) {
            return SchoolRoute(
                steps = listOf("Вы уже находитесь здесь: ${fromRoom.displayTitle}"),
                segmentsByFloor = mapOf(fromRoom.floor to listOf(fromRoom.center)),
                floorChanges = 0,
                estimatedSeconds = 0,
            )
        }

        val nodes = LinkedHashMap<String, GraphNode>()
        val adj = LinkedHashMap<String, MutableList<GraphEdge>>()

        fun addNode(node: GraphNode) {
            if (!nodes.containsKey(node.id)) {
                nodes[node.id] = node
                adj[node.id] = mutableListOf()
            }
        }

        fun addUndirectedEdge(a: String, b: String, weight: Float, isStair: Boolean = false) {
            if (a == b) return
            val safeWeight = weight.coerceAtLeast(0.05f)
            adj.getOrPut(a) { mutableListOf() }.add(GraphEdge(b, safeWeight, isStair))
            adj.getOrPut(b) { mutableListOf() }.add(GraphEdge(a, safeWeight, isStair))
        }

        val existingFloors = map.floors.map { it.floor }.toSet()

        // 1. Создаём поэтажные графы (комнаты + проекции на коридоры + перекрёстки коридоров + лестницы)
        for (floorPlan in map.floors) {
            val f = floorPlan.floor
            val floorRooms = floorPlan.rooms
            val floorStairs = map.stairsOnFloor(f)
            val segments = floorPlan.corridors.filter { (a, b) -> dist(a, b) > 0.05f }

            val roomNodeIds = mutableListOf<String>()
            for (room in floorRooms) {
                val nodeId = roomNodeId(room.id)
                addNode(
                    GraphNode(
                        id = nodeId,
                        floor = f,
                        point = room.center,
                        roomId = room.id,
                    )
                )
                roomNodeIds.add(nodeId)
            }

            val stairNodeIds = mutableListOf<String>()
            for (stair in floorStairs) {
                val nodeId = stairNodeId(stair.id, f)
                addNode(
                    GraphNode(
                        id = nodeId,
                        floor = f,
                        point = stair.position,
                        stairId = stair.id,
                        stairLabel = stair.label,
                    )
                )
                stairNodeIds.add(nodeId)
            }

            if (segments.isEmpty()) {
                // Если коридоры не заданы, соединяем все узлы этажа напрямую по евклидовой дистанции
                val allFloorIds = roomNodeIds + stairNodeIds
                for (i in allFloorIds.indices) {
                    for (j in i + 1 until allFloorIds.size) {
                        val na = nodes[allFloorIds[i]]!!
                        val nb = nodes[allFloorIds[j]]!!
                        addUndirectedEdge(na.id, nb.id, dist(na.point, nb.point))
                    }
                }
                continue
            }

            // Для каждого отрезка коридора собираем параметры t in [0..1] (концы + перекрёстки + проекции комнат/лестниц)
            val splitPointsPerSegment = Array(segments.size) { mutableListOf<Float>() }
            for (i in segments.indices) {
                splitPointsPerSegment[i].add(0f)
                splitPointsPerSegment[i].add(1f)
            }

            // Пересечения и T-стыки между коридорами
            for (i in segments.indices) {
                val (a1, b1) = segments[i]
                for (j in i + 1 until segments.size) {
                    val (a2, b2) = segments[j]
                    val inter = segmentIntersection(a1, b1, a2, b2)
                    if (inter != null) {
                        splitPointsPerSegment[i].add(inter.first)
                        splitPointsPerSegment[j].add(inter.second)
                    } else {
                        // Проверяем близкие T-стыки (например, конец одного коридора почти касается другого)
                        val pA2On1 = projectOntoSegment(a2, a1, b1)
                        if (pA2On1.second <= 2.5f) splitPointsPerSegment[i].add(pA2On1.first)
                        val pB2On1 = projectOntoSegment(b2, a1, b1)
                        if (pB2On1.second <= 2.5f) splitPointsPerSegment[i].add(pB2On1.first)
                        val pA1On2 = projectOntoSegment(a1, a2, b2)
                        if (pA1On2.second <= 2.5f) splitPointsPerSegment[j].add(pA1On2.first)
                        val pB1On2 = projectOntoSegment(b1, a2, b2)
                        if (pB1On2.second <= 2.5f) splitPointsPerSegment[j].add(pB1On2.first)
                    }
                }
            }

            // Проекции комнат и лестниц на ближайший коридор
            val anchorTargets = mutableListOf<Pair<String, Pair<Int, Float>>>()
            val allAnchors = (roomNodeIds + stairNodeIds).mapNotNull { nodes[it] }
            for (anchor in allAnchors) {
                var bestSegIdx = 0
                var bestT = 0f
                var bestDist = Float.POSITIVE_INFINITY
                for (segIdx in segments.indices) {
                    val (a, b) = segments[segIdx]
                    val (t, d) = projectOntoSegment(anchor.point, a, b)
                    if (d < bestDist) {
                        bestDist = d
                        bestSegIdx = segIdx
                        bestT = t
                    }
                }
                splitPointsPerSegment[bestSegIdx].add(bestT)
                anchorTargets.add(anchor.id to (bestSegIdx to bestT))
            }

            // Создаём объединённые узлы коридоров (сливаем точки ближе 0.6 единиц)
            val corridorNodeIds = mutableListOf<String>()
            fun getOrCreateCorridorNode(p: MapPoint2D): String {
                for (cid in corridorNodeIds) {
                    val existing = nodes[cid]!!
                    if (dist(existing.point, p) <= 0.6f) {
                        return cid
                    }
                }
                val newId = "corr_${f}_${corridorNodeIds.size}"
                addNode(GraphNode(id = newId, floor = f, point = p))
                corridorNodeIds.add(newId)
                return newId
            }

            for (segIdx in segments.indices) {
                val (a, b) = segments[segIdx]
                val sortedTs = splitPointsPerSegment[segIdx]
                    .map { it.coerceIn(0f, 1f) }
                    .sorted()
                var prevId: String? = null
                for (t in sortedTs) {
                    val pt = lerpPoint(a, b, t)
                    val cid = getOrCreateCorridorNode(pt)
                    if (prevId != null && prevId != cid) {
                        val d = dist(nodes[prevId]!!.point, nodes[cid]!!.point)
                        addUndirectedEdge(prevId, cid, d)
                    }
                    prevId = cid
                }
            }

            // Привязываем комнаты и лестницы к их проекциям на коридор
            for ((anchorId, target) in anchorTargets) {
                val (segIdx, t) = target
                val (a, b) = segments[segIdx]
                val pt = lerpPoint(a, b, t)
                val corrId = getOrCreateCorridorNode(pt)
                val d = dist(nodes[anchorId]!!.point, nodes[corrId]!!.point)
                addUndirectedEdge(anchorId, corrId, d)
            }

            // Если в ручном/ИИ JSON есть разорванные участки коридоров — мягко связываем компоненты этажа
            bridgeDisconnectedFloorComponents(
                floorNodeIds = roomNodeIds + stairNodeIds + corridorNodeIds,
                nodes = nodes,
                adj = adj,
                addEdge = { u, v, w -> addUndirectedEdge(u, v, w) },
            )
        }

        // 2. Межэтажные рёбра через лестницы (прямые переходы между всеми этажами лестницы)
        for (stair in map.stairs) {
            val validFloors = stair.connectsFloors.filter { it in existingFloors }.distinct().sorted()
            for (i in validFloors.indices) {
                for (j in i + 1 until validFloors.size) {
                    val f1 = validFloors[i]
                    val f2 = validFloors[j]
                    val id1 = stairNodeId(stair.id, f1)
                    val id2 = stairNodeId(stair.id, f2)
                    if (nodes.containsKey(id1) && nodes.containsKey(id2)) {
                        val cost = abs(f2 - f1) * STAIR_COST_PER_FLOOR
                        addUndirectedEdge(id1, id2, cost, isStair = true)
                    }
                }
            }
        }

        // 3. Дейкстра
        val startId = roomNodeId(fromRoom.id)
        val goalId = roomNodeId(toRoom.id)
        val distMap = HashMap<String, Float>()
        val prevMap = HashMap<String, String>()
        val visited = HashSet<String>()

        data class QueueEntry(val id: String, val distance: Float)
        val pq = PriorityQueue<QueueEntry>(compareBy { it.distance })
        distMap[startId] = 0f
        pq.add(QueueEntry(startId, 0f))

        while (pq.isNotEmpty()) {
            val current = pq.poll() ?: break
            if (!visited.add(current.id)) continue
            if (current.id == goalId) break
            val edges = adj[current.id].orEmpty()
            for (edge in edges) {
                if (edge.toId in visited) continue
                val nextDist = current.distance + edge.weight
                if (nextDist < (distMap[edge.toId] ?: Float.POSITIVE_INFINITY)) {
                    distMap[edge.toId] = nextDist
                    prevMap[edge.toId] = current.id
                    pq.add(QueueEntry(edge.toId, nextDist))
                }
            }
        }

        if (!prevMap.containsKey(goalId)) return null

        // Восстанавливаем путь
        val pathNodes = ArrayList<GraphNode>()
        var cur: String? = goalId
        while (cur != null) {
            nodes[cur]?.let { pathNodes.add(it) }
            cur = prevMap[cur]
        }
        pathNodes.reverse()
        if (pathNodes.size < 2) return null

        // Разбиваем точки маршрута по этажам
        val segmentsByFloor = LinkedHashMap<Int, MutableList<MapPoint2D>>()
        for (node in pathNodes) {
            val list = segmentsByFloor.getOrPut(node.floor) { mutableListOf() }
            if (list.isEmpty() || dist(list.last(), node.point) > 0.15f) {
                list.add(node.point)
            }
        }

        // Считаем переходы между этажами, длину пешего пути и формируем шаги
        var walkUnits = 0f
        var floorTransitions = 0
        var totalFloorDiff = 0
        val steps = mutableListOf<String>()

        steps.add("Выйдите из «${fromRoom.displayTitle}» (${fromRoom.floor} этаж)")

        var segmentStartIndex = 0
        for (i in 1 until pathNodes.size) {
            val prev = pathNodes[i - 1]
            val curr = pathNodes[i]
            if (prev.floor != curr.floor) {
                val segDistUnits = computePathLength(pathNodes, segmentStartIndex, i - 1)
                val segMeters = max(3, (segDistUnits * METERS_PER_MAP_UNIT).roundToInt())
                val stairName = curr.stairLabel ?: prev.stairLabel ?: "лестнице"
                steps.add("Пройдите по ${prev.floor} этажу к «$stairName» (~$segMeters м)")

                val direction = if (curr.floor > prev.floor) "Поднимитесь" else "Спуститесь"
                steps.add("$direction по «$stairName» с ${prev.floor} на ${curr.floor} этаж")
                floorTransitions++
                totalFloorDiff += abs(curr.floor - prev.floor)
                segmentStartIndex = i
            } else {
                walkUnits += dist(prev.point, curr.point)
            }
        }

        val lastSegUnits = computePathLength(pathNodes, segmentStartIndex, pathNodes.lastIndex)
        val lastSegMeters = max(3, (lastSegUnits * METERS_PER_MAP_UNIT).roundToInt())
        steps.add("На ${toRoom.floor} этаже пройдите к «${toRoom.displayTitle}» (~$lastSegMeters м)")
        steps.add("Вы на месте: ${toRoom.displayTitle}")

        val walkSeconds = ((walkUnits * METERS_PER_MAP_UNIT) / WALK_SPEED_MPS).roundToInt()
        val stairSeconds = totalFloorDiff * SECONDS_PER_FLOOR_CHANGE
        val estimatedSeconds = max(10, walkSeconds + stairSeconds)

        return SchoolRoute(
            steps = steps,
            segmentsByFloor = segmentsByFloor.mapValues { it.value.toList() },
            floorChanges = floorTransitions,
            estimatedSeconds = estimatedSeconds,
        )
    }

    /**
     * Матчит текстовое название кабинета из расписания МЭШ (например, `"Каб. 304"`, `"каб. 205А"`,
     * `"Спортзал"`, `"Актовый зал"`, `"Библиотека"`) с кабинетом на карте школы.
     */
    fun findRoomByScheduleText(map: SchoolMapConfig, rawRoom: String): SchoolRoom? {
        val clean = rawRoom.trim()
        if (clean.isBlank()) return null
        val rooms = map.allRooms()
        if (rooms.isEmpty()) return null

        val lower = clean.lowercase(Locale.ROOT)
        val stripped = stripRoomPrefixes(lower)

        // 1. Точное совпадение по номеру
        rooms.firstOrNull { r ->
            r.number.isNotBlank() && (
                r.number.equals(clean, ignoreCase = true) ||
                    r.number.equals(stripped, ignoreCase = true)
                )
        }?.let { return it }

        // 2. Нормализованный номер (без дефисов и пробелов: "304-А" == "304А")
        val compactStripped = stripped.replace(Regex("[\\s\\-._№#]+"), "")
        if (compactStripped.isNotBlank()) {
            rooms.firstOrNull { r ->
                val rn = r.number.lowercase(Locale.ROOT).replace(Regex("[\\s\\-._№#]+"), "")
                rn.isNotBlank() && rn == compactStripped
            }?.let { return it }
        }

        // 3. Извлекаем цифровой номер кабинета с возможной буквой ("Каб. 304 (3 эт.)" -> "304")
        val numberRegex = Regex("(?<!\\d)(\\d{1,4}[а-яёa-z]?)(?!\\d)", RegexOption.IGNORE_CASE)
        val tokens = numberRegex.findAll(stripped).map { it.groupValues[1].lowercase(Locale.ROOT) }.toList()
        for (token in tokens) {
            rooms.firstOrNull { r ->
                r.number.lowercase(Locale.ROOT).replace(Regex("[\\s\\-]+"), "") == token
            }?.let { return it }
        }
        // Если в расписании "304а", а на карте просто "304"
        for (token in tokens) {
            val digitsOnly = token.takeWhile { it.isDigit() }
            if (digitsOnly.isNotBlank()) {
                rooms.firstOrNull { r ->
                    r.number.lowercase(Locale.ROOT).trim() == digitsOnly
                }?.let { return it }
            }
        }

        // 4. Совпадение по названию помещения ("Актовый зал", "Спортзал", "Столовая", "Библиотека")
        rooms.firstOrNull { r ->
            r.label.isNotBlank() && (
                r.label.equals(clean, ignoreCase = true) ||
                    r.label.equals(stripped, ignoreCase = true)
                )
        }?.let { return it }

        rooms.firstOrNull { r ->
            val rl = r.label.lowercase(Locale.ROOT)
            rl.length >= 3 && (lower.contains(rl) || (stripped.length >= 3 && rl.contains(stripped)))
        }?.let { return it }

        // 5. Fallback по типу помещения
        val inferredType = SchoolRoomType.fromRaw(lower)
        if (inferredType != SchoolRoomType.CLASSROOM && inferredType != SchoolRoomType.OTHER) {
            rooms.firstOrNull { it.type == inferredType }?.let { return it }
        }

        return null
    }

    private fun stripRoomPrefixes(lower: String): String {
        return lower
            .replace(Regex("^(кабинет|каб\\.?|ауд\\.?|аудитория|комн\\.?|к\\.)\\s*"), "")
            .replace(Regex("^№\\s*"), "")
            .trim()
    }

    private fun roomNodeId(roomId: String): String = "room:$roomId"

    private fun stairNodeId(stairId: String, floor: Int): String = "stair:$stairId@$floor"

    private fun computePathLength(path: List<GraphNode>, fromIdx: Int, toIdx: Int): Float {
        var total = 0f
        for (i in (fromIdx + 1)..toIdx) {
            total += dist(path[i - 1].point, path[i].point)
        }
        return total
    }

    private fun bridgeDisconnectedFloorComponents(
        floorNodeIds: List<String>,
        nodes: Map<String, GraphNode>,
        adj: Map<String, MutableList<GraphEdge>>,
        addEdge: (String, String, Float) -> Unit,
    ) {
        if (floorNodeIds.size < 2) return
        val floorSet = floorNodeIds.toSet()
        fun findComponents(): List<Set<String>> {
            val seen = HashSet<String>()
            val comps = mutableListOf<Set<String>>()
            for (id in floorNodeIds) {
                if (id in seen) continue
                val comp = LinkedHashSet<String>()
                val queue = ArrayDeque<String>()
                queue.add(id)
                seen.add(id)
                while (queue.isNotEmpty()) {
                    val u = queue.removeFirst()
                    comp.add(u)
                    for (e in adj[u].orEmpty()) {
                        if (!e.isStairTransition && e.toId in floorSet && seen.add(e.toId)) {
                            queue.add(e.toId)
                        }
                    }
                }
                comps.add(comp)
            }
            return comps
        }

        var components = findComponents()
        var guard = 0
        while (components.size > 1 && guard++ < 16) {
            val firstComp = components[0]
            var bestA: String? = null
            var bestB: String? = null
            var bestDist = Float.POSITIVE_INFINITY
            for (cIdx in 1 until components.size) {
                for (a in firstComp) {
                    val pa = nodes[a]?.point ?: continue
                    for (b in components[cIdx]) {
                        val pb = nodes[b]?.point ?: continue
                        val d = dist(pa, pb)
                        if (d < bestDist) {
                            bestDist = d
                            bestA = a
                            bestB = b
                        }
                    }
                }
            }
            if (bestA != null && bestB != null) {
                addEdge(bestA, bestB, bestDist * 1.15f)
            } else {
                break
            }
            components = findComponents()
        }
    }

    private fun dist(a: MapPoint2D, b: MapPoint2D): Float = hypot(a.x - b.x, a.y - b.y)

    private fun lerpPoint(a: MapPoint2D, b: MapPoint2D, t: Float): MapPoint2D =
        MapPoint2D(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

    /**
     * Проецирует точку [p] на отрезок [a]-[b].
     * Возвращает пару `(t in 0..1, distance)`.
     */
    private fun projectOntoSegment(p: MapPoint2D, a: MapPoint2D, b: MapPoint2D): Pair<Float, Float> {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq <= 1e-6f) return 0f to dist(p, a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        val proj = MapPoint2D(a.x + dx * t, a.y + dy * t)
        return t to dist(p, proj)
    }

    /**
     * Находит пересечение двух отрезков (p1-p2) и (p3-p4).
     * Возвращает `(t1, t2)` в `[0..1]`, если пересекаются, иначе `null`.
     */
    private fun segmentIntersection(
        p1: MapPoint2D,
        p2: MapPoint2D,
        p3: MapPoint2D,
        p4: MapPoint2D,
    ): Pair<Float, Float>? {
        val rX = p2.x - p1.x
        val rY = p2.y - p1.y
        val sX = p4.x - p3.x
        val sY = p4.y - p3.y
        val denom = rX * sY - rY * sX
        if (abs(denom) < 1e-5f) return null
        val qpx = p3.x - p1.x
        val qpy = p3.y - p1.y
        val t = (qpx * sY - qpy * sX) / denom
        val u = (qpx * rY - qpy * rX) / denom
        if (t in -0.02f..1.02f && u in -0.02f..1.02f) {
            return t.coerceIn(0f, 1f) to u.coerceIn(0f, 1f)
        }
        return null
    }
}

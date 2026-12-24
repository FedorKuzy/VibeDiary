package ru.mesh.expressive.feature.cdz

import android.content.Context
import java.util.UUID
import kotlin.math.ceil
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject

data class CdzMagicAutoSettings(
    val minAccuracyPct: Int = 100,
    val maxAccuracyPct: Int = 100,
    val secondsPerTask: Int = 0,
    val autoSubmitEnabled: Boolean = true,
) {
    val minutesPerTask: Int
        get() = (secondsPerTask.coerceAtLeast(0) / 60).coerceIn(0, 60)

    fun withMinutesPerTask(minutes: Int): CdzMagicAutoSettings {
        val clamped = minutes.coerceIn(0, 60)
        return copy(secondsPerTask = clamped * 60)
    }

    fun normalized(): CdzMagicAutoSettings {
        val low = minAccuracyPct.coerceIn(50, 100)
        val high = maxAccuracyPct.coerceIn(low, 100)
        return copy(
            minAccuracyPct = low,
            maxAccuracyPct = high,
            secondsPerTask = secondsPerTask.coerceIn(0, 3600),
        )
    }

    fun accuracyRangeLabel(): String {
        val n = normalized()
        return if (n.minAccuracyPct == n.maxAccuracyPct) {
            "${n.minAccuracyPct}%"
        } else {
            "${n.minAccuracyPct}–${n.maxAccuracyPct}%"
        }
    }

    fun minutesLabel(): String = "${minutesPerTask} мин"
}

data class CdzCustomTemplate(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val minAccuracyPct: Int,
    val maxAccuracyPct: Int,
    val minutesPerTask: Int,
    val autoSubmitEnabled: Boolean = true,
    val isBuiltIn: Boolean = false,
) {
    fun toMagicSettings(): CdzMagicAutoSettings {
        val low = minAccuracyPct.coerceIn(50, 100)
        val high = maxAccuracyPct.coerceIn(low, 100)
        val clampedMin = minutesPerTask.coerceIn(0, 60)
        return CdzMagicAutoSettings(
            minAccuracyPct = low,
            maxAccuracyPct = high,
            secondsPerTask = clampedMin * 60,
            autoSubmitEnabled = autoSubmitEnabled,
        ).normalized()
    }
}

data class AccuracyInjectionResult(
    val adjustedAnswers: Map<Long, JSONObject>,
    val targetAccuracyPct: Int,
    val intentionalErrorCount: Int,
    val perturbedTaskIds: Set<Long>,
)

/**
 * Чистый JVM-тестируемый инжектор контролируемых ошибок точности для ЦДЗ
 * и хранилище настроек «Магической автосдачи».
 */
object CdzAccuracyErrorInjector {
    const val PREFS_NAME = "cdz_magic_auto"
    val MINUTE_PRESETS: List<Int> = listOf(0, 1, 2, 3, 5, 10)
    private const val KEY_MIN_ACCURACY = "min_accuracy_pct"
    private const val KEY_MAX_ACCURACY = "max_accuracy_pct"
    private const val KEY_SECONDS_PER_TASK = "seconds_per_task"
    private const val KEY_MINUTES_PER_TASK = "minutes_per_task"
    private const val KEY_AUTO_SUBMIT = "auto_submit_enabled"

    private val METADATA_KEYS = setOf(
        "@answer_type",
        "caseSensitive",
        "case_sensitive",
        "with_order",
    )

    private val PROTECTED_SCHEMA_KEYS = setOf(
        "text_id",
        "position_id",
        "group_id",
        "order_group_id",
        "input_type",
        "cell_id",
        "row",
        "column",
        "type",
        "option_type",
        "question_id",
        "task_id",
    )

    fun load(context: Context?): CdzMagicAutoSettings {
        val prefs = runCatching {
            context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull() ?: return CdzMagicAutoSettings()
        val minPct = prefs.getInt(KEY_MIN_ACCURACY, 100)
        val maxPct = prefs.getInt(KEY_MAX_ACCURACY, 100)
        val secPerTask = if (prefs.contains(KEY_MINUTES_PER_TASK)) {
            prefs.getInt(KEY_MINUTES_PER_TASK, 0).coerceIn(0, 60) * 60
        } else {
            val legacySec = prefs.getInt(KEY_SECONDS_PER_TASK, 0)
            (legacySec.coerceAtLeast(0) / 60).coerceIn(0, 60) * 60
        }
        val autoSubmit = prefs.getBoolean(KEY_AUTO_SUBMIT, true)
        return CdzMagicAutoSettings(
            minAccuracyPct = minPct,
            maxAccuracyPct = maxPct,
            secondsPerTask = secPerTask,
            autoSubmitEnabled = autoSubmit,
        ).normalized()
    }

    fun save(context: Context?, settings: CdzMagicAutoSettings) {
        val normalized = settings.normalized()
        runCatching {
            val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
            prefs.edit()
                .putInt(KEY_MIN_ACCURACY, normalized.minAccuracyPct)
                .putInt(KEY_MAX_ACCURACY, normalized.maxAccuracyPct)
                .putInt(KEY_MINUTES_PER_TASK, normalized.minutesPerTask)
                .putInt(KEY_SECONDS_PER_TASK, normalized.minutesPerTask * 60)
                .putBoolean(KEY_AUTO_SUBMIT, normalized.autoSubmitEnabled)
                .apply()
        }
    }

    fun computeRealisticWaitMinutes(taskCount: Int, minutesPerTask: Int): Int {
        val count = taskCount.coerceAtLeast(0)
        val mins = minutesPerTask.coerceIn(0, 60)
        return (count * mins).coerceAtLeast(0)
    }

    fun computeRealisticWaitSeconds(taskCount: Int, secondsPerTask: Int): Int {
        val count = taskCount.coerceAtLeast(0)
        val sec = secondsPerTask.coerceAtLeast(0)
        return (count * sec).coerceAtLeast(0)
    }

    fun applyControlledAccuracy(
        answers: Map<Long, JSONObject>,
        tasks: List<CdzTask>,
        minPct: Int,
        maxPct: Int,
        random: Random = Random.Default,
    ): AccuracyInjectionResult {
        val low = minPct.coerceIn(50, 100)
        val high = maxPct.coerceIn(low, 100)
        val targetPct = if (low == high) low else random.nextInt(low, high + 1)

        if (targetPct >= 100 || answers.isEmpty()) {
            return AccuracyInjectionResult(
                adjustedAnswers = answers,
                targetAccuracyPct = targetPct,
                intentionalErrorCount = 0,
                perturbedTaskIds = emptySet(),
            )
        }

        val desiredCorrect = ceil(answers.size * targetPct / 100.0).toInt().coerceIn(0, answers.size)
        val errorCount = (answers.size - desiredCorrect).coerceAtLeast(0)
        if (errorCount <= 0) {
            return AccuracyInjectionResult(
                adjustedAnswers = answers,
                targetAccuracyPct = targetPct,
                intentionalErrorCount = 0,
                perturbedTaskIds = emptySet(),
            )
        }

        val taskById = tasks.associateBy { it.id }
        val candidateIds = answers.keys.toList().shuffled(random)
        val adjusted = LinkedHashMap<Long, JSONObject>(answers.size)
        answers.forEach { (id, obj) ->
            adjusted[id] = JSONObject(obj.toString())
        }

        val perturbedIds = linkedSetOf<Long>()
        for (taskId in candidateIds) {
            if (perturbedIds.size >= errorCount) break
            val original = adjusted[taskId] ?: continue
            val before = original.toString()
            val task = taskById[taskId]
            val mutated = perturbAnswer(original, task, random)
            if (mutated.toString() != before) {
                adjusted[taskId] = mutated
                perturbedIds += taskId
            }
        }

        return AccuracyInjectionResult(
            adjustedAnswers = adjusted,
            targetAccuracyPct = targetPct,
            intentionalErrorCount = perturbedIds.size,
            perturbedTaskIds = perturbedIds,
        )
    }

    internal fun perturbAnswer(
        answer: JSONObject,
        task: CdzTask?,
        random: Random,
    ): JSONObject {
        val copy = JSONObject(answer.toString())
        val rawType = (task?.type?.takeIf { it.isNotBlank() } ?: copy.optString("@answer_type")).lowercase()
        val options = task?.let { parseOptions(it.answer) }.orEmpty()

        val handled = when {
            isInlineChoice(rawType) || copy.has("text_position_answer") -> {
                perturbInlineChoice(copy, task, options, random)
            }
            isGapTextInput(rawType) || copy.has("text_input_answer") -> {
                perturbGapTextInput(copy, random)
            }
            rawType == "answer/groups" || (copy.has("groups") && !rawType.contains("order")) -> {
                perturbGroups(copy, options, random)
            }
            rawType == "answer/grid" || copy.optJSONArray("cells") != null -> {
                perturbGrid(copy, options, random)
            }
            rawType == "answer/single" || (rawType.contains("single") && !rawType.contains("inline")) -> {
                perturbSingle(copy, options, random)
            }
            rawType == "answer/multiple" -> {
                perturbMultiple(copy, options, random)
            }
            rawType == "answer/number" || rawType == "answer/number/interval" || rawType.contains("number") -> {
                perturbNumber(copy, random)
            }
            rawType == "answer/string" || rawType == "answer/free" || rawType == "answer/string/multiple" || rawType.contains("string") -> {
                perturbString(copy, random)
            }
            rawType.contains("match") -> {
                perturbMatch(copy, options, random)
            }
            rawType.contains("order") || copy.has("grouped_options") || copy.has("ids_order") -> {
                perturbOrder(copy, random)
            }
            else -> false
        }

        if (!handled) {
            perturbFallbackPrimitive(copy)
        }
        return copy
    }

    private fun perturbSingle(answer: JSONObject, options: List<CdzOption>, random: Random): Boolean {
        val currentId = answer.optString("id").trim()
        val alternatives = options.map { it.id }.filter { it.isNotBlank() && it != currentId }
        if (alternatives.isNotEmpty()) {
            val replacement = alternatives[random.nextInt(alternatives.size)]
            answer.put("id", replacement)
            return true
        }
        if (currentId.isNotBlank()) {
            answer.put("id", mutateTokenString(currentId))
            return true
        }
        return false
    }

    private fun perturbMultiple(answer: JSONObject, options: List<CdzOption>, random: Random): Boolean {
        val arr = answer.optJSONArray("ids") ?: return false
        val currentIds = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableList()
        val allOptionIds = options.map { it.id }.filter { it.isNotBlank() }
        val unselected = allOptionIds.filterNot { it in currentIds }

        when {
            unselected.isNotEmpty() && currentIds.isNotEmpty() -> {
                // Swap one selected option with an unselected option, or toggle one
                val addPick = unselected[random.nextInt(unselected.size)]
                if (currentIds.size == 1 && random.nextBoolean()) {
                    currentIds.add(addPick)
                } else {
                    val replaceIdx = random.nextInt(currentIds.size)
                    currentIds[replaceIdx] = addPick
                }
                answer.put("ids", JSONArray(currentIds.distinct()))
                return true
            }
            currentIds.size >= 2 -> {
                currentIds.removeAt(random.nextInt(currentIds.size))
                answer.put("ids", JSONArray(currentIds))
                return true
            }
            unselected.isNotEmpty() -> {
                currentIds.add(unselected[random.nextInt(unselected.size)])
                answer.put("ids", JSONArray(currentIds))
                return true
            }
        }
        return false
    }

    private fun perturbNumber(answer: JSONObject, random: Random): Boolean {
        val delta = if (random.nextBoolean()) 1 else -1
        val raw = answer.opt("number")
        when (raw) {
            is JSONArray -> {
                if (raw.length() == 0) return false
                val first = raw.opt(0)
                val mutated = mutateNumberValue(first, delta) ?: return false
                val nextArr = JSONArray()
                nextArr.put(mutated)
                for (i in 1 until raw.length()) {
                    nextArr.put(raw.opt(i))
                }
                answer.put("number", nextArr)
                return true
            }
            is Number -> {
                val mutated = mutateNumberValue(raw, delta) ?: return false
                answer.put("number", mutated)
                return true
            }
            is String -> {
                if (raw.isBlank()) return false
                val mutated = mutateNumberInString(raw, delta)
                if (mutated != raw) {
                    answer.put("number", mutated)
                    return true
                }
            }
        }
        return false
    }

    private fun perturbString(answer: JSONObject, random: Random): Boolean {
        val delta = if (random.nextBoolean()) 1 else -1
        val rawString = answer.opt("string")
        when (rawString) {
            is JSONArray -> {
                if (rawString.length() == 0) return false
                val first = rawString.optString(0)
                if (first.isBlank()) return false
                val mutated = mutateTextAnswer(first, delta)
                val nextArr = JSONArray().put(mutated)
                for (i in 1 until rawString.length()) {
                    nextArr.put(rawString.opt(i))
                }
                answer.put("string", nextArr)
                return true
            }
            is String -> {
                if (rawString.isBlank()) return false
                answer.put("string", mutateTextAnswer(rawString, delta))
                return true
            }
        }

        // answer/string/multiple: answers: [{strings: ["..."]}]
        val answersArr = answer.optJSONArray("answers")
        if (answersArr != null && answersArr.length() > 0) {
            val firstObj = answersArr.optJSONObject(0)
            val stringsArr = firstObj?.optJSONArray("strings")
            if (stringsArr != null && stringsArr.length() > 0) {
                val first = stringsArr.optString(0)
                if (first.isNotBlank()) {
                    stringsArr.put(0, mutateTextAnswer(first, delta))
                    return true
                }
            }
        }
        return false
    }

    private fun perturbMatch(answer: JSONObject, options: List<CdzOption>, random: Random): Boolean {
        val matchObj = answer.optJSONObject("match") ?: return false
        val keys = matchObj.keys().asSequence().toList()
        if (keys.size >= 2) {
            val i = random.nextInt(keys.size)
            var j = random.nextInt(keys.size - 1)
            if (j >= i) j += 1
            val k1 = keys[i]
            val k2 = keys[j]
            val v1 = matchObj.opt(k1)
            val v2 = matchObj.opt(k2)
            if (v1?.toString() != v2?.toString()) {
                matchObj.put(k1, v2)
                matchObj.put(k2, v1)
                return true
            }
            // All values identical — try swapping against another target option
        }
        if (keys.isNotEmpty()) {
            val key = keys.first()
            val curArr = matchObj.optJSONArray(key)
            val curTarget = curArr?.optString(0).orEmpty()
            val rightOptions = options.filterNot { it.source }.map { it.id }.filter { it.isNotBlank() && it != curTarget }
            if (rightOptions.isNotEmpty()) {
                matchObj.put(key, JSONArray().put(rightOptions[random.nextInt(rightOptions.size)]))
                return true
            }
        }
        return false
    }

    private fun perturbInlineChoice(
        answer: JSONObject,
        task: CdzTask?,
        options: List<CdzOption>,
        random: Random,
    ): Boolean {
        val arr = answer.optJSONArray("text_position_answer") ?: return false
        if (arr.length() == 0) return false
        val choicesByPos = task?.let { parseInlineChoices(it.answer).associateBy { c -> c.positionId } }.orEmpty()
        val fallbackOptionIds = options.map { it.id }.filter { it.isNotBlank() }

        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val posId = item.optString("position_id").trim()
            val currentId = item.optString("id").trim()
            val posOptions = choicesByPos[posId]?.options?.map { it.id }?.filter { it.isNotBlank() }.orEmpty()
            val pool = posOptions.ifEmpty { fallbackOptionIds }
            val alternatives = pool.filter { it != currentId }
            if (alternatives.isNotEmpty()) {
                item.put("id", alternatives[random.nextInt(alternatives.size)])
                return true
            }
        }
        // Fallback: swap selected option IDs between two positions if they differ
        if (arr.length() >= 2) {
            val first = arr.optJSONObject(0)
            val firstId = first?.optString("id").orEmpty()
            for (i in 1 until arr.length()) {
                val other = arr.optJSONObject(i) ?: continue
                val otherId = other.optString("id")
                if (first != null && firstId.isNotBlank() && otherId.isNotBlank() && firstId != otherId) {
                    first.put("id", otherId)
                    other.put("id", firstId)
                    return true
                }
            }
        }
        val first = arr.optJSONObject(0)
        val firstId = first?.optString("id").orEmpty()
        if (first != null && firstId.isNotBlank()) {
            first.put("id", mutateTokenString(firstId))
            return true
        }
        return false
    }

    private fun perturbGapTextInput(answer: JSONObject, random: Random): Boolean {
        val arr = answer.optJSONArray("text_input_answer") ?: return false
        val delta = if (random.nextBoolean()) 1 else -1
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val strings = item.optJSONArray("input_strings")
            if (strings != null && strings.length() > 0) {
                val cur = strings.optString(0)
                if (cur.isNotBlank()) {
                    strings.put(0, mutateTextAnswer(cur, delta))
                    return true
                }
            }
            val singleStr = item.optString("string")
            if (singleStr.isNotBlank()) {
                item.put("string", mutateTextAnswer(singleStr, delta))
                return true
            }
        }
        return false
    }

    private fun perturbGroups(answer: JSONObject, options: List<CdzOption>, random: Random): Boolean {
        val groupsArr = answer.optJSONArray("groups") ?: return false
        if (groupsArr.length() == 0) return false
        val groupObjs = (0 until groupsArr.length()).mapNotNull { groupsArr.optJSONObject(it) }
        if (groupObjs.isEmpty()) return false

        // Prefer moving one option from a non-empty group to another group
        val nonEmptyIdx = groupObjs.indexOfFirst { (it.optJSONArray("options_ids")?.length() ?: 0) > 0 }
        if (nonEmptyIdx >= 0 && groupObjs.size >= 2) {
            val src = groupObjs[nonEmptyIdx]
            val dstIdx = (nonEmptyIdx + 1) % groupObjs.size
            val dst = groupObjs[dstIdx]
            val srcArr = src.optJSONArray("options_ids")!!
            val dstArr = dst.optJSONArray("options_ids") ?: JSONArray().also { dst.put("options_ids", it) }
            val pickIdx = random.nextInt(srcArr.length())
            val moved = srcArr.optString(pickIdx)
            if (moved.isNotBlank()) {
                val nextSrc = JSONArray()
                for (i in 0 until srcArr.length()) {
                    if (i != pickIdx) nextSrc.put(srcArr.opt(i))
                }
                src.put("options_ids", nextSrc)
                val dstIds = (0 until dstArr.length()).map { dstArr.optString(it) }
                if (moved !in dstIds) {
                    dstArr.put(moved)
                }
                return true
            }
        }

        // Single group in answer: try adding an unassigned option or removing one
        val target = groupObjs.first()
        val idsArr = target.optJSONArray("options_ids") ?: JSONArray().also { target.put("options_ids", it) }
        val currentIds = (0 until idsArr.length()).mapNotNull { idsArr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableList()
        val allItems = options.filterNot { it.isGroup }.map { it.id }.filter { it.isNotBlank() }
        val unassigned = allItems.filterNot { it in currentIds }
        if (unassigned.isNotEmpty()) {
            currentIds.add(unassigned[random.nextInt(unassigned.size)])
            target.put("options_ids", JSONArray(currentIds))
            return true
        }
        if (currentIds.size >= 2) {
            currentIds.removeAt(random.nextInt(currentIds.size))
            target.put("options_ids", JSONArray(currentIds))
            return true
        }
        return false
    }

    private fun perturbGrid(answer: JSONObject, options: List<CdzOption>, random: Random): Boolean {
        val cellsArr = answer.optJSONArray("cells") ?: return false
        val delta = if (random.nextBoolean()) 1 else -1
        val allOptionIds = options.map { it.id }.filter { it.isNotBlank() }

        for (i in 0 until cellsArr.length()) {
            val cell = cellsArr.optJSONObject(i) ?: continue
            val optId = cell.optString("option_id").trim()
            if (optId.isNotBlank()) {
                val alts = allOptionIds.filter { it != optId }
                val replacement = if (alts.isNotEmpty()) alts[random.nextInt(alts.size)] else mutateTokenString(optId)
                cell.put("option_id", replacement)
                return true
            }
            for (arrKey in listOf("option_ids", "ids")) {
                val idsArr = cell.optJSONArray(arrKey) ?: continue
                if (idsArr.length() == 0) continue
                val current = (0 until idsArr.length()).mapNotNull { idsArr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableList()
                val unselected = allOptionIds.filterNot { it in current }
                when {
                    unselected.isNotEmpty() -> {
                        current[random.nextInt(current.size)] = unselected[random.nextInt(unselected.size)]
                        cell.put(arrKey, JSONArray(current.distinct()))
                        return true
                    }
                    current.size >= 2 -> {
                        current.removeAt(random.nextInt(current.size))
                        cell.put(arrKey, JSONArray(current))
                        return true
                    }
                    current.isNotEmpty() -> {
                        current[0] = mutateTokenString(current[0])
                        cell.put(arrKey, JSONArray(current))
                        return true
                    }
                }
            }
            val ansText = cell.optString("answer")
            if (ansText.isNotBlank()) {
                cell.put("answer", mutateTextAnswer(ansText, delta))
                return true
            }
        }
        return false
    }

    private fun perturbOrder(answer: JSONObject, random: Random): Boolean {
        val orderArr = answer.optJSONArray("ids_order")
        if (orderArr != null && orderArr.length() >= 2) {
            swapTwoInArray(orderArr, random)
            return true
        }
        for (groupKey in listOf("grouped_options", "groups")) {
            val groupsArr = answer.optJSONArray(groupKey) ?: continue
            for (g in 0 until groupsArr.length()) {
                val groupObj = groupsArr.optJSONObject(g) ?: continue
                val gOrder = groupObj.optJSONArray("ids_order")
                if (gOrder != null && gOrder.length() >= 2) {
                    swapTwoInArray(gOrder, random)
                    return true
                }
            }
        }
        return false
    }

    private fun swapTwoInArray(arr: JSONArray, random: Random) {
        val size = arr.length()
        if (size < 2) return
        val i = random.nextInt(size)
        var j = random.nextInt(size - 1)
        if (j >= i) j += 1
        val v1 = arr.opt(i)
        val v2 = arr.opt(j)
        arr.put(i, v2)
        arr.put(j, v1)
    }

    private fun perturbFallbackPrimitive(obj: JSONObject): Boolean {
        val keys = obj.keys().asSequence().toList()
        for (key in keys) {
            val lowerKey = key.lowercase()
            if (key in METADATA_KEYS || lowerKey in PROTECTED_SCHEMA_KEYS || lowerKey.endsWith("_id")) continue
            val value = obj.opt(key)
            when (value) {
                is Number -> {
                    val next = mutateNumberValue(value, 1) ?: continue
                    obj.put(key, next)
                    return true
                }
                is String -> {
                    if (value.isNotBlank()) {
                        obj.put(key, mutateTextAnswer(value, 1))
                        return true
                    }
                }
                is Boolean -> {
                    obj.put(key, !value)
                    return true
                }
                is JSONArray -> {
                    val first = value.opt(0)
                    if (first is JSONObject) {
                        for (idx in 0 until value.length()) {
                            val item = value.optJSONObject(idx) ?: continue
                            if (perturbFallbackPrimitive(item)) return true
                        }
                    } else if (value.length() >= 2 && value.opt(0)?.toString() != value.opt(1)?.toString()) {
                        value.put(0, value.opt(1))
                        value.put(1, first)
                        return true
                    } else if (value.length() > 0) {
                        when (first) {
                            is Number -> {
                                val next = mutateNumberValue(first, 1)
                                if (next != null) {
                                    value.put(0, next)
                                    return true
                                }
                            }
                            is String -> {
                                if (first.isNotBlank()) {
                                    value.put(0, mutateTextAnswer(first, 1))
                                    return true
                                }
                            }
                        }
                    }
                }
                is JSONObject -> {
                    if (perturbFallbackPrimitive(value)) return true
                }
            }
        }
        return false
    }

    private fun mutateNumberValue(raw: Any?, delta: Int): Any? {
        return when (raw) {
            is Int -> raw + delta
            is Long -> raw + delta.toLong()
            is Double -> raw + delta.toDouble()
            is Float -> raw + delta.toFloat()
            is String -> {
                val trimmed = raw.trim().replace(',', '.')
                val asLong = trimmed.toLongOrNull()
                if (asLong != null) {
                    (asLong + delta).toString()
                } else {
                    val asDouble = trimmed.toDoubleOrNull()
                    if (asDouble != null) (asDouble + delta).toString() else null
                }
            }
            else -> null
        }
    }

    private fun mutateNumberInString(raw: String, delta: Int): String {
        val regex = Regex("""-?\d+(?:[.,]\d+)?""")
        val match = regex.find(raw)
        if (match != null) {
            val token = match.value
            val normalized = token.replace(',', '.')
            val replacement = normalized.toLongOrNull()?.let { (it + delta).toString() }
                ?: normalized.toDoubleOrNull()?.let { (it + delta).toString() }
            if (replacement != null) {
                return raw.replaceRange(match.range, replacement)
            }
        }
        return mutateTextAnswer(raw, delta)
    }

    private fun mutateTextAnswer(text: String, delta: Int): String {
        val trimmed = text.trim()
        val asLong = trimmed.toLongOrNull()
        if (asLong != null) return (asLong + delta).toString()
        val asDouble = trimmed.replace(',', '.').toDoubleOrNull()
        if (asDouble != null) return (asDouble + delta).toString()
        if (trimmed.length >= 2) {
            val last = trimmed.last()
            val replacement = when {
                last.isDigit() -> if (last == '9') '0' else (last.code + 1).toChar()
                last in 'а'..'я' -> if (last == 'я') 'а' else (last.code + 1).toChar()
                last in 'А'..'Я' -> if (last == 'Я') 'А' else (last.code + 1).toChar()
                last in 'a'..'z' -> if (last == 'z') 'a' else (last.code + 1).toChar()
                last in 'A'..'Z' -> if (last == 'Z') 'A' else (last.code + 1).toChar()
                else -> 'а'
            }
            return trimmed.dropLast(1) + replacement
        }
        return if (trimmed == "0") "1" else "${trimmed}1"
    }

    private fun mutateTokenString(token: String): String {
        return if (token.endsWith("_alt")) "${token}2" else "${token}_alt"
    }
}

/**
 * Координатор активной магической сессии (очередь ЦДЗ по датам/7 дней или пакет квестов за звёзды).
 * Позволяет CdzNativeScreen автоматически продвигать очередь даже при открытии через общий overlay.
 */
object CdzMagicAutoSession {
    @Volatile
    var batchMagicArmed: Boolean = false
        private set

    @Volatile
    private var onCompletedCallback: (() -> Unit)? = null

    @Volatile
    private var onCancelledCallback: (() -> Unit)? = null

    fun armBatchMagic(
        onCompleted: () -> Unit,
        onCancelled: () -> Unit = {},
    ) {
        batchMagicArmed = true
        onCompletedCallback = onCompleted
        onCancelledCallback = onCancelled
    }

    fun armQuestAutoAdvance(
        onCompleted: () -> Unit,
        onCancelled: () -> Unit = {},
    ) {
        batchMagicArmed = false
        onCompletedCallback = onCompleted
        onCancelledCallback = onCancelled
    }

    fun disarm() {
        batchMagicArmed = false
        onCompletedCallback = null
        onCancelledCallback = null
    }

    fun notifyCompleted(): Boolean {
        val cb = onCompletedCallback ?: return false
        cb.invoke()
        return true
    }

    fun notifyCancelled() {
        val cb = onCancelledCallback
        disarm()
        cb?.invoke()
    }
}

/**
 * Хранилище пользовательских и встроенных минутных шаблонов автосдачи ЦДЗ.
 * Сериализация/парсинг чистые (JVM-тестируемые); SharedPreferences полностью null-safe.
 */
object CdzTemplateStore {
    const val PREFS_NAME = "cdz_custom_templates"
    private const val KEY_TEMPLATES_JSON = "templates_json"

    fun builtInTemplates(): List<CdzCustomTemplate> = listOf(
        CdzCustomTemplate(
            id = "builtin_ideal",
            name = "Идеал (100% · 0 мин)",
            minAccuracyPct = 100,
            maxAccuracyPct = 100,
            minutesPerTask = 0,
            autoSubmitEnabled = true,
            isBuiltIn = true,
        ),
        CdzCustomTemplate(
            id = "builtin_careful",
            name = "Аккуратно (90–100% · 1 мин)",
            minAccuracyPct = 90,
            maxAccuracyPct = 100,
            minutesPerTask = 1,
            autoSubmitEnabled = true,
            isBuiltIn = true,
        ),
        CdzCustomTemplate(
            id = "builtin_four",
            name = "На четвёрку (75–85% · 2 мин)",
            minAccuracyPct = 75,
            maxAccuracyPct = 85,
            minutesPerTask = 2,
            autoSubmitEnabled = true,
            isBuiltIn = true,
        ),
    )

    fun createTemplateFromSettings(
        name: String,
        settings: CdzMagicAutoSettings,
        id: String = UUID.randomUUID().toString(),
    ): CdzCustomTemplate {
        val norm = settings.normalized()
        return CdzCustomTemplate(
            id = id.ifBlank { UUID.randomUUID().toString() },
            name = name.trim().take(48),
            minAccuracyPct = norm.minAccuracyPct,
            maxAccuracyPct = norm.maxAccuracyPct,
            minutesPerTask = norm.minutesPerTask,
            autoSubmitEnabled = norm.autoSubmitEnabled,
            isBuiltIn = false,
        )
    }

    fun serializeUserTemplates(templates: List<CdzCustomTemplate>): String {
        val arr = JSONArray()
        templates.filterNot { it.isBuiltIn }.forEach { tpl ->
            val cleanName = tpl.name.trim().take(48)
            if (cleanName.isBlank()) return@forEach
            val low = tpl.minAccuracyPct.coerceIn(50, 100)
            val high = tpl.maxAccuracyPct.coerceIn(low, 100)
            arr.put(
                JSONObject().apply {
                    put("id", tpl.id.ifBlank { UUID.randomUUID().toString() })
                    put("name", cleanName)
                    put("minAccuracyPct", low)
                    put("maxAccuracyPct", high)
                    put("minutesPerTask", tpl.minutesPerTask.coerceIn(0, 60))
                    put("autoSubmitEnabled", tpl.autoSubmitEnabled)
                },
            )
        }
        return arr.toString()
    }

    fun parseUserTemplates(rawJson: String?): List<CdzCustomTemplate> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            val seen = linkedSetOf<String>()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim().take(48)
                    if (name.isBlank()) continue
                    val id = obj.optString("id").trim().ifBlank { UUID.randomUUID().toString() }
                    if (!seen.add(id)) continue
                    val low = obj.optInt("minAccuracyPct", 100).coerceIn(50, 100)
                    val high = obj.optInt("maxAccuracyPct", low).coerceIn(low, 100)
                    val mins = obj.optInt("minutesPerTask", 0).coerceIn(0, 60)
                    val autoSubmit = obj.optBoolean("autoSubmitEnabled", true)
                    add(
                        CdzCustomTemplate(
                            id = id,
                            name = name,
                            minAccuracyPct = low,
                            maxAccuracyPct = high,
                            minutesPerTask = mins,
                            autoSubmitEnabled = autoSubmit,
                            isBuiltIn = false,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun loadUserTemplates(context: Context?): List<CdzCustomTemplate> {
        val raw = runCatching {
            context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.getString(KEY_TEMPLATES_JSON, null)
        }.getOrNull()
        return parseUserTemplates(raw)
    }

    fun loadAll(context: Context?): List<CdzCustomTemplate> =
        builtInTemplates() + loadUserTemplates(context)

    fun saveUserTemplate(
        context: Context?,
        template: CdzCustomTemplate,
    ): List<CdzCustomTemplate> {
        val cleanName = template.name.trim().take(48)
        if (cleanName.isBlank()) return loadAll(context)
        val existing = loadUserTemplates(context).filterNot {
            it.id == template.id || it.name.equals(cleanName, ignoreCase = true)
        }
        val clean = template.copy(
            id = template.id.ifBlank { UUID.randomUUID().toString() },
            name = cleanName,
            minAccuracyPct = template.minAccuracyPct.coerceIn(50, 100),
            maxAccuracyPct = template.maxAccuracyPct.coerceIn(template.minAccuracyPct.coerceIn(50, 100), 100),
            minutesPerTask = template.minutesPerTask.coerceIn(0, 60),
            isBuiltIn = false,
        )
        val next = existing + clean
        persistUserTemplates(context, next)
        return builtInTemplates() + next
    }

    fun deleteUserTemplate(context: Context?, templateId: String): List<CdzCustomTemplate> {
        val next = loadUserTemplates(context).filterNot { it.id == templateId }
        persistUserTemplates(context, next)
        return builtInTemplates() + next
    }

    private fun persistUserTemplates(context: Context?, templates: List<CdzCustomTemplate>) {
        val json = serializeUserTemplates(templates)
        runCatching {
            context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putString(KEY_TEMPLATES_JSON, json)
                ?.apply()
        }
    }
}

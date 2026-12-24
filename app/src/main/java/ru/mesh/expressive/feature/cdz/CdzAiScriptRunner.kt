package ru.mesh.expressive.feature.cdz

import org.json.JSONArray
import org.json.JSONObject
import ru.mesh.expressive.ui.components.CdzAnswerParser
import ru.mesh.expressive.ui.components.ParsedCdzAnswer

enum class CdzPromptMode {
    NORMAL,
    SCRIPT,
}

data class CdzExtractedExport(
    val imagesArray: JSONArray,
    val imageTagsByTask: Map<Int, List<String>>,
    val failedLinks: List<String> = emptyList(),
)

data class CdzAiParseResult(
    val answersByTaskId: Map<Long, JSONObject>,
    val totalInScript: Int,
    val warnings: List<String>,
    val error: String? = null,
    val aiHumanSeconds: Int? = null,
)

/**
 * Собирает список всех изображений из вопросов, вариантов и таблиц-сеток ЦДЗ.
 */
internal fun collectCdzImages(tasks: List<CdzTask>): CdzExtractedExport {
    val imagesArray = JSONArray()
    val seenImageUrls = linkedSetOf<String>()
    val tagsByTask = LinkedHashMap<Int, MutableList<String>>()

    fun addImage(taskNumber: Int, url: String, tag: String) {
        if (url.isBlank()) return
        val fullUrl = cdzAbsoluteUrl(url)
        if (fullUrl.isBlank()) return
        tagsByTask.getOrPut(taskNumber) { mutableListOf() }.add("$tag ($fullUrl)")
        if (!seenImageUrls.add(fullUrl)) return
        imagesArray.put(
            JSONObject()
                .put("url", fullUrl)
                .put("tag", tag)
        )
    }

    tasks.forEachIndexed { idx, task ->
        val taskNumber = idx + 1
        for (bIdx in 0 until task.question.length()) {
            val block = task.question.optJSONObject(bIdx) ?: continue
            collectBlockImages(block, taskNumber, ::addImage)
            val content = block.optJSONArray("content")
            if (content != null) {
                for (pIdx in 0 until content.length()) {
                    val part = content.optJSONObject(pIdx) ?: continue
                    collectBlockImages(part, taskNumber, ::addImage)
                }
            }
        }
        parseOptions(task.answer).forEachIndexed { oIdx, opt ->
            if (opt.imageUrl.isNotBlank()) {
                val desc = opt.description.ifBlank { opt.label().ifBlank { "Вариант ${indexToLetter(oIdx)}" } }
                addImage(taskNumber, opt.imageUrl, "Задание $taskNumber, вариант ${indexToLetter(oIdx)}: $desc")
            }
        }
        parseGrid(task.answer)?.let { grid ->
            grid.rows.forEach { r ->
                grid.columns.forEach { c ->
                    val cell = grid.cell(r, c)
                    if (cell != null && cell.imageUrl.isNotBlank()) {
                        val desc = cell.imageDescription.ifBlank { "Ячейка $r,$c" }
                        addImage(taskNumber, cell.imageUrl, "Задание $taskNumber ($r,$c): $desc")
                    }
                }
            }
        }
    }

    return CdzExtractedExport(
        imagesArray = imagesArray,
        imageTagsByTask = tagsByTask,
    )
}

/**
 * Генерирует строгий скрипт-промпт (JSON-DSL для автозаполнения без пояснений и лишнего текста).
 */
internal fun buildCdzPromptText(
    title: String,
    tasks: List<CdzTask>,
    mode: CdzPromptMode = CdzPromptMode.SCRIPT,
    copiedImagesCount: Int,
    failedImageLinks: List<String>,
    imageTagsByTask: Map<Int, List<String>>,
    studentClassName: String? = null,
): String {
    val sb = StringBuilder()
    val effectiveMode = CdzPromptMode.SCRIPT
    val studentClassLabel = CdzHumanTimingHelper.formatStudentClassForPrompt(studentClassName)
    sb.append("Реши задания из ЦДЗ (тема: ")
    sb.append(title.ifBlank { "ЦДЗ" })
    sb.append(") и верни JSON со СВОИМИ РЕШЁННЫМИ ОТВЕТАМИ для автозаполнения.\n")
    sb.append("Выведи ТОЛЬКО готовый блок скрипта без единого слова пояснений, рассуждений или текста вне блока кода (строго ```json ... ```).\n")
    sb.append("Никаких заглушек: вычисли правильный ответ для каждого задания и запиши его в поле \"answer\".\n\n")
    sb.append("СТРУКТУРА JSON:\n")
    sb.append("{\n")
    sb.append("  \"human_minutes\": <число_минут>,\n")
    sb.append("  \"answers\": [\n")
    sb.append("    { \"task\": <номер_задания>, \"answer\": <вычисленный_ответ> }\n")
    sb.append("  ]\n")
    sb.append("}\n")
    sb.append("Поле \"human_minutes\": оцени реалистично (целое число, обычно от 3 до 20), за сколько минут живой ученик ($studentClassLabel) спокойно прочитает и решит этот тест целиком с учётом класса, предмета, сложности и числа заданий (${tasks.size}).\n\n")
    sb.append("ТИПЫ ПОЛЯ \"answer\":\n")
    sb.append("- single: одна буква верного варианта (\"<буква>\")\n")
    sb.append("- multiple: массив букв ([\"<буква1>\", \"<буква2>\"])\n")
    sb.append("- number: число (42 или 3.14)\n")
    sb.append("- number/interval: строка интервала (\"[x; y)\")\n")
    sb.append("- string / free: строка ответа\n")
    sb.append("- order / order/multiple: массив букв (или {\"G1\": [...], \"G2\": [...]})\n")
    sb.append("- match: {\"<буква_слева>\": \"<номер_справа>\", ...}\n")
    sb.append("- groups: {\"G1\": [\"<буква>\", ...], \"G2\": [...]}\n")
    sb.append("- inline / gap: {\"<номер_пропуска>\": \"<буква>\", ...}\n")
    sb.append("- gap/text/input: {\"<номер_пропуска>\": \"<текст>\", ...}\n")
    sb.append("- table / grid: {\"<строка>,<столбец>\": \"<ответ_или_буква>\", ...}\n\n")

    if (copiedImagesCount > 0) {
        sb.append("[ВНИМАНИЕ: К этому сообщению прикреплены изображения ($copiedImagesCount шт.) из заданий, соотнеси их по меткам к номерам заданий.]\n\n")
    }
    if (failedImageLinks.isNotEmpty()) {
        sb.append("Ссылки на изображения, которые не удалось прикрепить автоматически:\n")
        failedImageLinks.forEach { sb.append("- ").append(it).append('\n') }
        sb.append('\n')
    }

    sb.append("=== ЗАДАНИЯ ===\n\n")

    tasks.forEachIndexed { idx, task ->
        val taskNumber = idx + 1
        sb.append("Задание $taskNumber [${shortTypeHint(task.type)}]:\n")

        val questionText = extractQuestionText(task)
        if (questionText.isNotBlank()) {
            sb.append(questionText).append('\n')
        }

        imageTagsByTask[taskNumber]?.forEach { tag ->
            sb.append("  [Изображение: ").append(tag).append("]\n")
        }

        val parsedOptions = parseOptions(task.answer)
        when {
            task.type == "answer/match" ||
                task.type == "answer/match/timeline" ||
                task.type == "answer/match/rebus" -> {
                val left = parsedOptions.filter { it.source }
                val right = parsedOptions.filterNot { it.source }
                sb.append("  Левый столбец:\n")
                left.forEachIndexed { i, opt ->
                    sb.append("    ").append(indexToLetter(i)).append(") ").append(optionDesc(opt)).append('\n')
                }
                sb.append("  Правый столбец:\n")
                right.forEachIndexed { i, opt ->
                    sb.append("    ").append(i + 1).append(") ").append(optionDesc(opt)).append('\n')
                }
                if (effectiveMode == CdzPromptMode.SCRIPT) {
                    val lastLeft = if (left.isNotEmpty()) indexToLetter(left.lastIndex) else "a"
                    val maxRight = right.size.coerceAtLeast(1)
                    sb.append("  Тип answer: словарь вида {\"<буква a..$lastLeft>\": \"<номер 1..$maxRight>\", ...}\n")
                }
            }
            task.type == "answer/groups" -> {
                val groups = parsedOptions.filter { it.isGroup }
                val items = parsedOptions.filterNot { it.isGroup }
                sb.append("  Группы:\n")
                groups.forEachIndexed { i, opt ->
                    sb.append("    G").append(i + 1).append(": ").append(optionDesc(opt)).append('\n')
                }
                sb.append("  Элементы:\n")
                items.forEachIndexed { i, opt ->
                    sb.append("    ").append(indexToLetter(i)).append(") ").append(optionDesc(opt)).append('\n')
                }
                if (effectiveMode == CdzPromptMode.SCRIPT) {
                    val lastItem = if (items.isNotEmpty()) indexToLetter(items.lastIndex) else "a"
                    val gList = groups.indices.joinToString(", ") { "\"G${it + 1}\": [\"<буквы a..$lastItem>\"]" }
                    sb.append("  Тип answer: словарь {$gList}\n")
                }
            }
            isInlineChoice(task.type) -> {
                val gaps = parseInlineChoices(task.answer)
                if (gaps.isNotEmpty()) {
                    gaps.forEachIndexed { gIdx, choice ->
                        sb.append("  Пропуск ").append(gIdx + 1).append(": ")
                        val optsLine = choice.options.mapIndexed { oIdx, opt ->
                            "${indexToLetter(oIdx)}) ${optionDesc(opt)}"
                        }.joinToString(" | ")
                        sb.append(optsLine).append('\n')
                    }
                    if (effectiveMode == CdzPromptMode.SCRIPT) {
                        val gHints = gaps.indices.joinToString(", ") { "\"${it + 1}\": \"<буква>\"" }
                        sb.append("  Тип answer: словарь {$gHints}\n")
                    }
                } else if (parsedOptions.isNotEmpty()) {
                    sb.append("  Варианты:\n")
                    parsedOptions.forEachIndexed { i, opt ->
                        sb.append("    ").append(indexToLetter(i)).append(") ").append(optionDesc(opt)).append('\n')
                    }
                }
            }
            isGapTextInput(task.type) -> {
                val gaps = parseGapTextInputs(task.answer)
                sb.append("  Пропуски для ввода: ").append(gaps.size).append(" шт.\n")
                if (effectiveMode == CdzPromptMode.SCRIPT && gaps.isNotEmpty()) {
                    val gHints = gaps.indices.joinToString(", ") { "\"${it + 1}\": \"<текст>\"" }
                    sb.append("  Тип answer: словарь {$gHints}\n")
                }
            }
            task.type == "answer/order/multiple" -> {
                val groups = parseOrderMultiple(task.answer)
                groups.forEachIndexed { gIdx, group ->
                    sb.append("  Цепочка G").append(gIdx + 1).append(": ")
                    val optsLine = group.options.mapIndexed { oIdx, opt ->
                        "${indexToLetter(oIdx)}) ${optionDesc(opt)}"
                    }.joinToString(" | ")
                    sb.append(optsLine).append('\n')
                }
                if (effectiveMode == CdzPromptMode.SCRIPT && groups.isNotEmpty()) {
                    val gHints = groups.indices.joinToString(", ") { gIdx ->
                        val lastL = indexToLetter(groups[gIdx].options.lastIndex.coerceAtLeast(0))
                        "\"G${gIdx + 1}\": [\"<буквы a..$lastL>\"]"
                    }
                    sb.append("  Тип answer: словарь {$gHints}\n")
                }
            }
            task.type == "answer/table" -> {
                parseTable(task.answer)?.let { table ->
                    sb.append("  Таблица (координаты строка,столбец от 0):\n")
                    val inputCoords = mutableListOf<String>()
                    for (r in 0 until table.rows) {
                        val cols = mutableListOf<String>()
                        for (c in 0 until table.columns) {
                            if (table.isInput(r, c)) {
                                val coord = "$r,$c"
                                inputCoords += coord
                                cols += "[ввод $coord]"
                            } else {
                                cols += table.value(r, c).ifBlank { "-" }
                            }
                        }
                        sb.append("    ").append(cols.joinToString(" | ")).append('\n')
                    }
                    if (effectiveMode == CdzPromptMode.SCRIPT && inputCoords.isNotEmpty()) {
                        sb.append("  Тип answer: словарь {${inputCoords.joinToString(", ") { "\"$it\": \"<ответ>\"" }}}\n")
                    }
                }
            }
            task.type == "answer/grid" -> {
                parseGrid(task.answer)?.let { grid ->
                    sb.append("  Сетка:\n")
                    val formatHints = mutableListOf<String>()
                    grid.rows.forEach { r ->
                        val rowStr = grid.columns.joinToString(" | ") { c ->
                            val cell = grid.cell(r, c)
                            when {
                                cell == null -> "-"
                                cell.input -> {
                                    val coord = "$r,$c"
                                    if (cell.options.isNotEmpty()) {
                                        val optsStr = cell.options.mapIndexed { i, o ->
                                            "${indexToLetter(i)}) ${optionDesc(o)}"
                                        }.joinToString(", ")
                                        val lastOpt = indexToLetter(cell.options.lastIndex)
                                        formatHints += "\"$coord\": ${if (cell.multiple) "[\"<буквы a..$lastOpt>\"]" else "\"<буква a..$lastOpt>\""}"
                                        "[выбор $coord: $optsStr]"
                                    } else {
                                        formatHints += "\"$coord\": \"<текст>\""
                                        "[ввод $coord]"
                                    }
                                }
                                cell.imageUrl.isNotBlank() && cell.text.isBlank() -> "[фото $r,$c]"
                                else -> cell.text.ifBlank { "-" }
                            }
                        }
                        sb.append("    ").append(rowStr).append('\n')
                    }
                    if (effectiveMode == CdzPromptMode.SCRIPT && formatHints.isNotEmpty()) {
                        sb.append("  Тип answer: словарь {${formatHints.joinToString(", ")}}\n")
                    }
                }
            }
            parsedOptions.isNotEmpty() -> {
                sb.append("  Варианты:\n")
                parsedOptions.forEachIndexed { i, opt ->
                    sb.append("    ").append(indexToLetter(i)).append(") ").append(optionDesc(opt)).append('\n')
                }
                if (effectiveMode == CdzPromptMode.SCRIPT) {
                    val lastLetter = indexToLetter(parsedOptions.lastIndex)
                    val hint = when (task.type) {
                        "answer/multiple" -> "массив из верных букв (диапазон a..$lastLetter)"
                        "answer/order" -> "массив всех букв a..$lastLetter в правильном порядке"
                        else -> "одна верная буква из диапазона a..$lastLetter"
                    }
                    sb.append("  Тип answer: $hint\n")
                }
            }
            else -> {
                if (effectiveMode == CdzPromptMode.SCRIPT) {
                    val hint = when (task.type) {
                        "answer/number" -> "одно число (int/float)"
                        "answer/number/interval" -> "строка интервала (например \"[x; y)\")"
                        else -> "строка с ответом"
                    }
                    sb.append("  Тип answer (ввод): $hint\n")
                }
            }
        }
        sb.append('\n')
    }

    return sb.toString().trim()
}

/**
 * Разбирает сгенерированный нейросетью JSON-скрипт или нумерованный список ответов (`1) a`, `2) слово1; слово2`, `3) 1-b, 2-a`)
 * и переводит ответы в нативный формат API МЭШ.
 */
internal fun parseAiScriptResponse(rawScript: String, tasks: List<CdzTask>): CdzAiParseResult {
    val parsedHumanSeconds = CdzHumanTimingHelper.parseSingleHumanSeconds(rawScript)
    val jsonEntries = extractAndParseJsonEntries(rawScript)
    val entries: List<Pair<Int, Any?>> = if (!jsonEntries.isNullOrEmpty()) {
        jsonEntries
    } else {
        parseLineScriptEntries(rawScript, tasks)
    }

    if (entries.isEmpty()) {
        return CdzAiParseResult(
            answersByTaskId = emptyMap(),
            totalInScript = 0,
            warnings = emptyList(),
            error = "В тексте не найден валидный JSON или нумерованный список ответов (например: 1) a).",
            aiHumanSeconds = parsedHumanSeconds,
        )
    }

    val result = LinkedHashMap<Long, JSONObject>()
    val warnings = mutableListOf<String>()

    entries.forEach { (taskNum, rawValue) ->
        if (taskNum !in 1..tasks.size) {
            warnings += "Задание $taskNum: такого номера нет в тесте"
            return@forEach
        }
        val task = tasks[taskNum - 1]
        if (rawValue == null || rawValue == JSONObject.NULL) {
            warnings += "Задание $taskNum: пустой ответ"
            return@forEach
        }
        val (built, errorMsg) = convertTaskAnswer(taskNum, task, rawValue)
        if (built != null && hasAnswer(built)) {
            result[task.id] = built
        } else {
            warnings += errorMsg ?: "Задание $taskNum: не удалось распознать ответ"
        }
    }

    if (result.isEmpty() && warnings.isEmpty()) {
        return CdzAiParseResult(
            answersByTaskId = emptyMap(),
            totalInScript = 0,
            warnings = emptyList(),
            error = "В скрипте не найдено ни одного ответа.",
            aiHumanSeconds = parsedHumanSeconds,
        )
    }

    return CdzAiParseResult(
        answersByTaskId = result,
        totalInScript = entries.size,
        warnings = warnings,
        aiHumanSeconds = parsedHumanSeconds,
    )
}

private fun parseLineScriptEntries(rawScript: String, tasks: List<CdzTask>): List<Pair<Int, Any?>> {
    val parsedAnswers = CdzAnswerParser.parseAnswers(rawScript)
    if (parsedAnswers.isEmpty()) return emptyList()

    val entries = mutableListOf<Pair<Int, Any?>>()
    for (parsed in parsedAnswers) {
        val taskNum = parsed.taskNumber.trim().toIntOrNull() ?: continue
        val task = tasks.getOrNull(taskNum - 1)
        val rawValue = adaptLineAnswerForTask(parsed, task)
        entries += taskNum to rawValue
    }
    return entries
}

private fun adaptLineAnswerForTask(parsed: ParsedCdzAnswer, task: CdzTask?): Any {
    val rawText = parsed.rawAnswer.trim()
    val type = task?.type.orEmpty()
    val hasOnlyNumericKeyPairs = parsed.pairs.isNotEmpty() &&
        parsed.values.isEmpty() &&
        parsed.pairs.all { it.first.trim().toIntOrNull() != null }

    return when {
        type == "answer/single" -> {
            parsed.values.firstOrNull()?.takeIf { it.isNotBlank() } ?: rawText
        }
        type == "answer/multiple" -> {
            if (parsed.values.isNotEmpty()) JSONArray(parsed.values) else rawText
        }
        type == "answer/string" ||
            type == "answer/free" ||
            type == "answer/number" ||
            type == "answer/number/interval" -> {
            rawText
        }
        type == "answer/string/multiple" -> {
            val parts = when {
                rawText.contains(';') || rawText.contains('\n') ->
                    rawText.split(Regex("[;\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
                parsed.values.size > 1 -> parsed.values
                else -> listOf(rawText).filter { it.isNotEmpty() }
            }
            JSONArray(parts)
        }
        type == "answer/order" -> {
            if (hasOnlyNumericKeyPairs) {
                JSONArray(parsed.pairs.sortedBy { it.first.trim().toInt() }.map { it.second.trim() })
            } else if (parsed.values.isNotEmpty()) {
                JSONArray(parsed.values)
            } else {
                rawText
            }
        }
        type == "answer/match" ||
            type == "answer/match/timeline" ||
            type == "answer/match/rebus" -> {
            if (parsed.pairs.isNotEmpty()) {
                JSONObject().apply {
                    parsed.pairs.forEach { (k, v) -> put(k.trim(), v.trim()) }
                }
            } else {
                rawText
            }
        }
        type == "answer/groups" -> {
            parseGroupLineAnswer(rawText) ?: rawText
        }
        type == "answer/order/multiple" -> {
            parseGroupLineAnswer(rawText) ?: run {
                val chains = rawText.split(Regex("[;\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
                if (chains.isNotEmpty()) {
                    JSONObject().apply {
                        chains.forEachIndexed { idx, chain ->
                            val items = chain.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                            put("G${idx + 1}", JSONArray(items))
                        }
                    }
                } else {
                    rawText
                }
            }
        }
        isInlineChoice(type) -> {
            if (hasOnlyNumericKeyPairs) {
                JSONObject().apply {
                    parsed.pairs.forEach { (k, v) -> put(k.trim(), v.trim()) }
                }
            } else if (parsed.values.isNotEmpty()) {
                JSONArray(parsed.values)
            } else {
                JSONArray().put(rawText)
            }
        }
        isGapTextInput(type) -> {
            if (hasOnlyNumericKeyPairs) {
                JSONObject().apply {
                    parsed.pairs.forEach { (k, v) -> put(k.trim(), v.trim()) }
                }
            } else {
                val gapCount = task?.let { parseGapTextInputs(it.answer).size } ?: 0
                val parts = when {
                    rawText.contains(';') || rawText.contains('\n') ->
                        rawText.split(Regex("[;\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
                    parsed.values.size > 1 && gapCount > 1 -> parsed.values
                    else -> listOf(rawText).filter { it.isNotEmpty() }
                }
                JSONArray(parts)
            }
        }
        type == "answer/table" -> {
            parseCoordLineAnswer(rawText) ?: run {
                val table = task?.let { parseTable(it.answer) }
                val vals = splitFlatValues(rawText, parsed.values)
                if (table != null && vals.isNotEmpty()) {
                    val coords = table.inputCells.sortedWith(compareBy({ it.first }, { it.second }))
                    JSONObject().apply {
                        coords.forEachIndexed { idx, (r, c) ->
                            vals.getOrNull(idx)?.takeIf { it.isNotBlank() }?.let { v ->
                                put("$r,$c", v)
                            }
                        }
                    }
                } else {
                    rawText
                }
            }
        }
        type == "answer/grid" -> {
            parseCoordLineAnswer(rawText) ?: run {
                val grid = task?.let { parseGrid(it.answer) }
                val vals = splitFlatValues(rawText, parsed.values)
                if (grid != null && vals.isNotEmpty()) {
                    val inputCoords = mutableListOf<Pair<Int, Int>>()
                    grid.rows.forEach { r ->
                        grid.columns.forEach { c ->
                            if (grid.cell(r, c)?.input == true) inputCoords += r to c
                        }
                    }
                    JSONObject().apply {
                        inputCoords.forEachIndexed { idx, (r, c) ->
                            vals.getOrNull(idx)?.takeIf { it.isNotBlank() }?.let { v ->
                                put("$r,$c", v)
                            }
                        }
                    }
                } else {
                    rawText
                }
            }
        }
        else -> rawText
    }
}

private fun splitFlatValues(rawText: String, parsedValues: List<String>): List<String> = when {
    rawText.contains(';') || rawText.contains('\n') ->
        rawText.split(Regex("[;\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
    parsedValues.isNotEmpty() -> parsedValues
    else -> listOf(rawText).filter { it.isNotEmpty() }
}

private fun parseGroupLineAnswer(raw: String): JSONObject? {
    val segments = raw.split(Regex("[;\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
    val obj = JSONObject()
    for (seg in segments) {
        val sepIdx = seg.indexOf(':').takeIf { it > 0 }
            ?: seg.indexOf('=').takeIf { it > 0 }
            ?: continue
        val groupKey = seg.substring(0, sepIdx).trim()
        val body = seg.substring(sepIdx + 1).trim()
        if (groupKey.isEmpty() || body.isEmpty()) continue
        val items = body.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (items.isNotEmpty()) {
            obj.put(groupKey, JSONArray(items))
        }
    }
    return obj.takeIf { it.length() > 0 }
}

private fun parseCoordLineAnswer(raw: String): JSONObject? {
    val segments = raw.split(Regex("[;\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
    val obj = JSONObject()
    val coordRegex = Regex("""^(\d+\s*[,xX:]\s*\d+)\s*[:=]\s*(.+)$""")
    for (seg in segments) {
        val m = coordRegex.matchEntire(seg) ?: continue
        val key = m.groupValues[1].replace(Regex("""\s+"""), "")
        val value = m.groupValues[2].trim()
        if (value.isNotEmpty()) obj.put(key, value)
    }
    return obj.takeIf { it.length() > 0 }
}

private fun parseEntriesFromJsonArray(arr: JSONArray): List<Pair<Int, Any?>> {
    val items = mutableListOf<Pair<Int, Any?>>()
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i)
        if (obj != null) {
            val explicitAns = obj.opt("answer") ?: obj.opt("value") ?: obj.opt("ans") ?: obj.opt("answers")
            if (explicitAns != null) {
                val num = extractTaskNumber(obj) ?: (i + 1)
                items += num to explicitAns
            } else {
                val explicitNum = extractTaskNumber(obj)
                if (explicitNum == null && obj.length() > 0) {
                    items += (i + 1) to obj
                } else if (explicitNum != null) {
                    items += explicitNum to null
                }
            }
        } else {
            val rawEl = arr.opt(i)
            if (rawEl != null && rawEl != JSONObject.NULL) {
                items += (i + 1) to rawEl
            }
        }
    }
    return items
}

private fun parseScriptEntries(jsonText: String, depth: Int = 0): List<Pair<Int, Any?>>? {
    if (depth > 3) return null
    val trimmed = CdzHumanTimingHelper.sanitizeRelaxedJson(jsonText).trim()
    val items = mutableListOf<Pair<Int, Any?>>()

    if (trimmed.startsWith("[")) {
        val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return null
        // Если корневой массив оборачивает тесты [{"test": 1, "answers": [...]}], разворачиваем первый непустой тест
        if (arr.length() > 0) {
            val firstObj = arr.optJSONObject(0)
            if (firstObj != null && (firstObj.has("answers") || firstObj.has("tasks") || firstObj.has("solutions"))) {
                parseScriptEntries(firstObj.toString(), depth + 1)?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return parseEntriesFromJsonArray(arr)
    }

    if (trimmed.startsWith("{")) {
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        val arr = obj.optJSONArray("answers")
            ?: obj.optJSONArray("tasks")
            ?: obj.optJSONArray("solutions")
        if (arr != null) {
            return parseEntriesFromJsonArray(arr)
        }

        // Вариант {"answers": {"1": ..., "2": ...}}
        val answersObj = obj.optJSONObject("answers")
            ?: obj.optJSONObject("tasks")
            ?: obj.optJSONObject("solutions")
        if (answersObj != null) {
            parseScriptEntries(answersObj.toString(), depth + 1)?.takeIf { it.isNotEmpty() }?.let { return it }
        }

        // Вариант мульти-тест обёртки {"tests": [{"test": 1, "answers": [...]}]}
        val testsArr = obj.optJSONArray("tests")
        if (testsArr != null && testsArr.length() > 0) {
            for (i in 0 until testsArr.length()) {
                val testElem = testsArr.opt(i) ?: continue
                val unwrapped = when (testElem) {
                    is JSONObject -> parseScriptEntries(testElem.toString(), depth + 1)
                    is JSONArray -> parseScriptEntries(testElem.toString(), depth + 1)
                    else -> null
                }
                if (!unwrapped.isNullOrEmpty()) {
                    return unwrapped
                }
            }
        }

        // Вариант карты {"1": ..., "2": ...}
        val keys = obj.keys()
        var foundNumericKey = false
        while (keys.hasNext()) {
            val key = keys.next()
            val num = key.trim().toIntOrNull()
            if (num != null) {
                foundNumericKey = true
                items += num to obj.opt(key)
            }
        }
        if (foundNumericKey) {
            return items.sortedBy { it.first }
        }
    }

    return null
}

private fun extractTaskNumber(obj: JSONObject): Int? {
    val raw = obj.opt("task") ?: obj.opt("number") ?: obj.opt("num") ?: obj.opt("index")
    return when (raw) {
        is Number -> raw.toInt()
        is String -> raw.trim().toIntOrNull()
        else -> null
    }
}

private val CDZ_FENCED_BLOCK_REGEX = Regex(
    """```(?:[a-zA-Z][a-zA-Z0-9_-]*[ \t]*(?:\r?\n|[ \t]+))?\s*([\s\S]*?)```""",
    RegexOption.IGNORE_CASE,
)
private val CDZ_NUMBERED_LINE_REGEX = Regex(
    """^\s*(?:[-*•]\s*)?(?:(?:задание|вопрос|task|№)\s*)?#?\s*\d{1,3}\s*[).:\-–\]]\s*\S+""",
    RegexOption.IGNORE_CASE,
)

private fun extractAndParseJsonEntries(raw: String): List<Pair<Int, Any?>>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null

    // 1. Сначала проверяем все markdown code-блоки (```json ... ```, ``` ... ```), игнорируя пояснения вокруг
    var bestFenced: List<Pair<Int, Any?>>? = null
    for (match in CDZ_FENCED_BLOCK_REGEX.findAll(trimmed)) {
        val block = match.groupValues[1].trim()
        if (block.isEmpty()) continue
        val direct = if (block.startsWith("{") || block.startsWith("[")) {
            parseScriptEntries(block)?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val parsed = direct ?: extractBestJsonFromUnfencedText(block, allowInlineShortArray = true)
        if (!parsed.isNullOrEmpty() && (bestFenced == null || parsed.size >= bestFenced.size)) {
            bestFenced = parsed
        }
    }
    if (!bestFenced.isNullOrEmpty()) return bestFenced

    // 2. Весь ответ целиком является JSON-объектом или массивом
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
        parseScriptEntries(trimmed)?.takeIf { it.isNotEmpty() }?.let { return it }
    }

    // 3. Поиск валидного JSON среди пояснений ИИ (пропуская скобки вроде [рис. 1] и [1] в тексте)
    return extractBestJsonFromUnfencedText(trimmed, allowInlineShortArray = false)
}

private fun extractBestJsonFromUnfencedText(
    raw: String,
    allowInlineShortArray: Boolean,
): List<Pair<Int, Any?>>? {
    val hasNumberedScriptLines = !allowInlineShortArray &&
        raw.lines().any { CDZ_NUMBERED_LINE_REGEX.containsMatchIn(it) }

    var bestEntries: List<Pair<Int, Any?>>? = null
    var bestPriority = -1

    for ((startIdx, candidate) in findBalancedJsonCandidates(raw)) {
        val isArray = candidate.startsWith("[")
        if (isArray && !allowInlineShortArray) {
            val arr = runCatching { JSONArray(candidate) }.getOrNull() ?: continue
            val hasStructuredObjects = (0 until arr.length()).any { arr.optJSONObject(it) != null }
            // Если текст уже является нумерованным скриптом ("1) a\n2) 42"), не перехватываем инлайн-массивы вроде "1) [1, 2]" или "[рис. 1]"
            if (hasNumberedScriptLines && !hasStructuredObjects) {
                continue
            }
            val lineStart = raw.lastIndexOf('\n', (startIdx - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
            val linePrefix = raw.substring(lineStart, startIdx)
            // Не принимаем одиночную числовую сноску вроде "см. [1]" в обычном тексте за массив ответов
            val isProseFootnote = arr.length() == 1 &&
                arr.opt(0) is Number &&
                linePrefix.trim().isNotEmpty() &&
                !linePrefix.trimEnd().endsWith(":")
            if (isProseFootnote) {
                continue
            }
        }

        val parsed = parseScriptEntries(candidate) ?: continue
        if (parsed.isEmpty()) continue

        val priority = if (candidate.startsWith("{")) 2 else 1
        val better = bestEntries == null ||
            priority > bestPriority ||
            (priority == bestPriority && parsed.size > bestEntries.size)
        if (better) {
            bestEntries = parsed
            bestPriority = priority
        }
    }

    return bestEntries
}

private fun findBalancedJsonCandidates(raw: String): List<Pair<Int, String>> {
    val results = mutableListOf<Pair<Int, String>>()
    var pos = 0
    while (pos < raw.length) {
        val ch = raw[pos]
        if (ch != '{' && ch != '[') {
            pos++
            continue
        }
        val end = findBalancedJsonEnd(raw, pos)
        if (end != null) {
            val slice = CdzHumanTimingHelper.sanitizeRelaxedJson(raw.substring(pos, end + 1))
            val isValidJson = if (ch == '{') {
                runCatching { JSONObject(slice) }.isSuccess
            } else {
                runCatching { JSONArray(slice) }.isSuccess
            }
            if (isValidJson) {
                results += pos to slice
                pos = end + 1
                continue
            }
        }
        pos++
    }
    return results
}

private fun findBalancedJsonEnd(raw: String, start: Int): Int? {
    val openChar = raw[start]
    val closeChar = if (openChar == '{') '}' else ']'
    var depth = 0
    var inString = false
    var escaped = false
    for (i in start until raw.length) {
        val ch = raw[i]
        if (escaped) {
            escaped = false
            continue
        }
        if (ch == '\\' && inString) {
            escaped = true
            continue
        }
        if (ch == '"') {
            inString = !inString
            continue
        }
        if (!inString) {
            if (ch == openChar) depth++
            else if (ch == closeChar) {
                depth--
                if (depth == 0) return i
            }
        }
    }
    return null
}

private fun convertTaskAnswer(
    taskNum: Int,
    task: CdzTask,
    raw: Any,
): Pair<JSONObject?, String?> {
    val options = parseOptions(task.answer)
    return when {
        task.type == "answer/single" -> {
            val picked = when (raw) {
                is JSONArray -> if (raw.length() > 0) raw.opt(0) else null
                else -> raw
            }
            val opt = resolveOption(picked, options)
                ?: return null to "Задание $taskNum: вариант '$picked' не найден"
            JSONObject()
                .put("@answer_type", task.type)
                .put("id", opt.id) to null
        }
        task.type == "answer/multiple" -> {
            val arr = toItemList(raw, options)
            val ids = arr.mapNotNull { resolveOption(it, options)?.id }.distinct()
            if (ids.isEmpty()) {
                return null to "Задание $taskNum: ни один из вариантов не распознан"
            }
            JSONObject()
                .put("@answer_type", task.type)
                .put("ids", JSONArray(ids)) to null
        }
        task.type == "answer/free" -> {
            val text = rawToString(raw).trim()
            if (text.isBlank()) return null to "Задание $taskNum: пустой текстовый ответ"
            JSONObject()
                .put("@answer_type", task.type)
                .put("string", text)
                .put("files", JSONArray()) to null
        }
        task.type == "answer/number" -> {
            val parsedNum = parseFlexibleNumber(rawToString(raw))
                ?.takeIf { it.isFinite() }
                ?: return null to "Задание $taskNum: '${rawToString(raw).trim()}' не является числом"
            val outNum: Any = when {
                parsedNum == 0.0 -> 0L
                parsedNum % 1.0 == 0.0 && parsedNum >= Long.MIN_VALUE.toDouble() && parsedNum <= Long.MAX_VALUE.toDouble() ->
                    parsedNum.toLong()
                else -> parsedNum
            }
            JSONObject()
                .put("@answer_type", task.type)
                .put("number", JSONArray().put(outNum)) to null
        }
        task.type == "answer/number/interval" -> {
            val text = rawToString(raw).trim()
            if (text.isBlank()) return null to "Задание $taskNum: пустой интервал"
            JSONObject()
                .put("@answer_type", task.type)
                .put("number", text) to null
        }
        task.type == "answer/string" -> {
            val text = when (raw) {
                is JSONArray -> (0 until raw.length()).firstNotNullOfOrNull {
                    rawToString(raw.opt(it)).trim().takeIf { s -> s.isNotEmpty() }
                }
                else -> rawToString(raw).trim().takeIf { it.isNotEmpty() }
            } ?: return null to "Задание $taskNum: пустой строковый ответ"
            JSONObject()
                .put("@answer_type", task.type)
                .put("string", JSONArray().put(text))
                .put("caseSensitive", false) to null
        }
        task.type == "answer/string/multiple" -> {
            val strings = when (raw) {
                is JSONArray -> (0 until raw.length()).mapNotNull {
                    rawToString(raw.opt(it)).trim().takeIf { s -> s.isNotEmpty() }
                }
                is JSONObject -> {
                    val keyed = mutableListOf<Pair<Int?, String>>()
                    val ks = raw.keys()
                    while (ks.hasNext()) {
                        val k = ks.next()
                        val v = rawToString(raw.opt(k)).trim()
                        if (v.isNotEmpty()) keyed += k.trim().toIntOrNull() to v
                    }
                    if (keyed.all { it.first != null }) {
                        keyed.sortedBy { it.first }.map { it.second }
                    } else {
                        keyed.map { it.second }
                    }
                }
                else -> {
                    val text = rawToString(raw).trim()
                    if (text.contains(';') || text.contains('\n')) {
                        text.split(Regex("[;\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
                    } else {
                        listOfNotNull(text.takeIf { it.isNotEmpty() })
                    }
                }
            }
            if (strings.isEmpty()) return null to "Задание $taskNum: пустой строковый ответ"
            val answersArr = JSONArray()
            strings.forEachIndexed { idx, s ->
                answersArr.put(
                    JSONObject()
                        .put("id", java.util.UUID.randomUUID().toString())
                        .put("strings", JSONArray().put(s))
                        .put("num", idx)
                        .put("group", 0)
                )
            }
            JSONObject()
                .put("@answer_type", task.type)
                .put("answers", answersArr)
                .put("case_sensitive", false)
                .put("with_order", false) to null
        }
        task.type == "answer/order" -> {
            val items = toItemList(raw, options)
            val resolved = items.mapNotNull { resolveOption(it, options)?.id }.distinct().toMutableList()
            if (resolved.isEmpty()) {
                return null to "Задание $taskNum: не удалось распознать порядок элементов"
            }
            // Если модель пропустила хвост, сохраняем оставшиеся элементы в исходном порядке
            options.forEach { opt ->
                if (opt.id !in resolved) resolved += opt.id
            }
            JSONObject()
                .put("@answer_type", task.type)
                .put("ids_order", JSONArray(resolved)) to null
        }
        task.type == "answer/match" ||
            task.type == "answer/match/timeline" ||
            task.type == "answer/match/rebus" -> {
            val left = options.filter { it.source }
            val right = options.filterNot { it.source }
            val obj = toMatchObject(raw, left)
                ?: return null to "Задание $taskNum: для сопоставления ожидается JSON-объект {\"a\": \"1\"}"
            val pairs = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val leftKey = keys.next()
                val rightVal = obj.opt(leftKey)
                val leftOpt = resolveOption(leftKey, left) ?: continue
                val rightOpt = resolveOption(rightVal, right) ?: continue
                pairs[leftOpt.id] = rightOpt.id
            }
            if (pairs.isEmpty()) {
                return null to "Задание $taskNum: не удалось сопоставить ни одну пару"
            }
            matchAnswer(pairs).put("@answer_type", task.type) to null
        }
        task.type == "answer/groups" -> {
            val groups = options.filter { it.isGroup }
            val items = options.filterNot { it.isGroup }
            val obj = toGroupsObject(raw, groups)
                ?: return null to "Задание $taskNum: для групп ожидается JSON-объект {\"G1\": [\"a\"]}"
            val out = JSONArray()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val gKey = keys.next()
                val groupOpt = resolveGroup(gKey, groups) ?: continue
                val assigned = toItemList(obj.opt(gKey), items)
                    .mapNotNull { resolveOption(it, items)?.id }
                    .distinct()
                if (assigned.isNotEmpty()) {
                    out.put(
                        JSONObject()
                            .put("group_id", groupOpt.id)
                            .put("options_ids", JSONArray(assigned))
                    )
                }
            }
            // Fallback: если ИИ перепутал ключи/значения и вернул {"a": "G1", "b": "G2"}
            if (out.length() == 0) {
                val inverted = LinkedHashMap<String, MutableList<String>>()
                val invKeys = obj.keys()
                while (invKeys.hasNext()) {
                    val itemKey = invKeys.next()
                    val itemOpt = resolveOption(itemKey, items) ?: continue
                    val groupVal = rawToString(obj.opt(itemKey))
                    val groupOpt = resolveGroup(groupVal, groups) ?: continue
                    val list = inverted.getOrPut(groupOpt.id) { mutableListOf() }
                    if (itemOpt.id !in list) list += itemOpt.id
                }
                inverted.forEach { (gId, assigned) ->
                    if (assigned.isNotEmpty()) {
                        out.put(
                            JSONObject()
                                .put("group_id", gId)
                                .put("options_ids", JSONArray(assigned))
                        )
                    }
                }
            }
            if (out.length() == 0) {
                return null to "Задание $taskNum: не распознано ни одной группы"
            }
            JSONObject()
                .put("@answer_type", task.type)
                .put("groups", out) to null
        }
        isInlineChoice(task.type) -> {
            val gaps = parseInlineChoices(task.answer)
            if (gaps.isEmpty()) return null to "Задание $taskNum: пропуски не найдены"
            val selections = mutableListOf<CdzInlineSelection>()
            when (raw) {
                is JSONObject -> {
                    val keys = raw.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val gapIdx = k.trim().toIntOrNull()?.minus(1)
                        val gap = if (gapIdx != null && gapIdx in gaps.indices) gaps[gapIdx]
                        else gaps.firstOrNull { it.positionId == k }
                        if (gap != null) {
                            val opt = resolveOption(raw.opt(k), gap.options) ?: continue
                            selections += CdzInlineSelection(gap.textId, gap.positionId, opt.id)
                        }
                    }
                }
                is JSONArray -> {
                    gaps.forEachIndexed { idx, gap ->
                        if (idx < raw.length()) {
                            val opt = resolveOption(raw.opt(idx), gap.options)
                            if (opt != null) {
                                selections += CdzInlineSelection(gap.textId, gap.positionId, opt.id)
                            }
                        }
                    }
                }
                else -> return null to "Задание $taskNum: для пропусков ожидается объект {\"1\": \"a\"} или массив"
            }
            if (selections.isEmpty()) {
                return null to "Задание $taskNum: не удалось сопоставить ответы к пропускам"
            }
            inlineAnswer(task.type, selections) to null
        }
        isGapTextInput(task.type) -> {
            val gaps = parseGapTextInputs(task.answer)
            if (gaps.isEmpty()) return null to "Задание $taskNum: пропуски для ввода не найдены"
            val entries = mutableListOf<Triple<String, String, String>>()
            when (raw) {
                is JSONObject -> {
                    val keys = raw.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val gapIdx = k.trim().toIntOrNull()?.minus(1)
                        val gap = if (gapIdx != null && gapIdx in gaps.indices) gaps[gapIdx]
                        else gaps.firstOrNull { it.positionId == k }
                        if (gap != null) {
                            val text = rawToString(raw.opt(k)).trim()
                            if (text.isNotEmpty()) {
                                entries += Triple(gap.textId, gap.positionId, text)
                            }
                        }
                    }
                }
                is JSONArray -> {
                    gaps.forEachIndexed { idx, gap ->
                        if (idx < raw.length()) {
                            val text = rawToString(raw.opt(idx)).trim()
                            if (text.isNotEmpty()) {
                                entries += Triple(gap.textId, gap.positionId, text)
                            }
                        }
                    }
                }
                else -> return null to "Задание $taskNum: для пропусков ввода ожидается объект {\"1\": \"текст\"} или массив"
            }
            if (entries.isEmpty()) {
                return null to "Задание $taskNum: ни один пропуск не заполнен"
            }
            gapTextInputAnswer(entries) to null
        }
        task.type == "answer/order/multiple" -> {
            val groups = parseOrderMultiple(task.answer)
            if (groups.isEmpty()) return null to "Задание $taskNum: цепочки не найдены"
            val grouped = LinkedHashMap<String, List<String>>()
            when (raw) {
                is JSONObject -> {
                    groups.forEachIndexed { idx, group ->
                        val rawList = raw.opt("G${idx + 1}")
                            ?: raw.opt("g${idx + 1}")
                            ?: raw.opt("${idx + 1}")
                            ?: raw.opt(group.groupId)
                        val items = toItemList(rawList, group.options)
                        val resolved = items.mapNotNull { resolveOption(it, group.options)?.id }.distinct().toMutableList()
                        if (resolved.isNotEmpty()) {
                            group.options.forEach { opt ->
                                if (opt.id !in resolved) resolved += opt.id
                            }
                            grouped[group.groupId] = resolved
                        }
                    }
                }
                is JSONArray -> {
                    groups.forEachIndexed { idx, group ->
                        if (idx < raw.length()) {
                            val items = toItemList(raw.opt(idx), group.options)
                            val resolved = items.mapNotNull { resolveOption(it, group.options)?.id }.distinct().toMutableList()
                            if (resolved.isNotEmpty()) {
                                group.options.forEach { opt ->
                                    if (opt.id !in resolved) resolved += opt.id
                                }
                                grouped[group.groupId] = resolved
                            }
                        }
                    }
                }
                else -> return null to "Задание $taskNum: ожидается объект {\"G1\": [\"a\", ...]}"
            }
            if (grouped.isEmpty()) {
                return null to "Задание $taskNum: не распознано ни одной цепочки"
            }
            orderMultipleAnswer(grouped) to null
        }
        task.type == "answer/table" -> {
            val table = parseTable(task.answer)
                ?: return null to "Задание $taskNum: таблица не найдена"
            val values = LinkedHashMap<Pair<Int, Int>, String>()
            when (raw) {
                is JSONObject -> {
                    val keys = raw.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val coord = parseCoordKey(k) ?: continue
                        if (!table.isInput(coord.first, coord.second)) continue
                        val text = rawToString(raw.opt(k)).trim()
                        if (text.isNotEmpty()) values[coord] = text
                    }
                }
                is JSONArray -> {
                    for (i in 0 until raw.length()) {
                        val cellObj = raw.optJSONObject(i) ?: continue
                        val r = cellObj.optInt("row", -1)
                        val c = cellObj.optInt("col", cellObj.optInt("column", -1))
                        if (r >= 0 && c >= 0 && table.isInput(r, c)) {
                            val text = rawToString(cellObj.opt("value") ?: cellObj.opt("answer")).trim()
                            if (text.isNotEmpty()) values[r to c] = text
                        }
                    }
                }
                else -> return null to "Задание $taskNum: для таблицы ожидается объект {\"r,c\": \"текст\"}"
            }
            if (values.isEmpty()) {
                return null to "Задание $taskNum: ни одна ячейка таблицы не заполнена"
            }
            tableAnswer(task.type, values) to null
        }
        task.type == "answer/grid" -> {
            val grid = parseGrid(task.answer)
                ?: return null to "Задание $taskNum: сетка не найдена"
            val obj = raw as? JSONObject
                ?: return null to "Задание $taskNum: для сетки ожидается JSON-объект {\"r,c\": ...}"
            val values = LinkedHashMap<Pair<Int, Int>, CdzGridValue>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val coord = parseCoordKey(k) ?: continue
                val cell = grid.cell(coord.first, coord.second) ?: continue
                if (!cell.input) continue
                val v = obj.opt(k)
                if (cell.options.isNotEmpty()) {
                    val pickedIds = toItemList(v, cell.options).mapNotNull { resolveOption(it, cell.options)?.id }.distinct()
                    if (pickedIds.isNotEmpty()) {
                        values[coord] = CdzGridValue(optionIds = pickedIds)
                    }
                } else {
                    val text = rawToString(v).trim()
                    if (text.isNotEmpty()) {
                        values[coord] = CdzGridValue(manual = text)
                    }
                }
            }
            if (values.isEmpty()) {
                return null to "Задание $taskNum: ни одна ячейка сетки не заполнена"
            }
            gridAnswer(task.type, values, grid) to null
        }
        else -> null to "Задание $taskNum: тип '${task.type}' пока не поддерживается автозаполнением"
    }
}

private fun toGroupsObject(raw: Any?, groups: List<CdzOption>): JSONObject? = when (raw) {
    is JSONObject -> raw
    is JSONArray -> {
        val obj = JSONObject()
        for (i in 0 until raw.length()) {
            val el = raw.opt(i) ?: continue
            when (el) {
                is JSONObject -> {
                    val gKey = el.optString("group").ifBlank {
                        el.optString("group_id").ifBlank { el.optString("name") }
                    }.trim()
                    val gItems = el.opt("items") ?: el.opt("options") ?: el.opt("options_ids") ?: el.opt("values")
                    if (gKey.isNotBlank() && gItems != null) {
                        obj.put(gKey, gItems)
                    } else {
                        val ks = el.keys()
                        while (ks.hasNext()) {
                            val k = ks.next()
                            obj.put(k, el.opt(k))
                        }
                    }
                }
                is JSONArray -> {
                    if (i in groups.indices) {
                        obj.put("G${i + 1}", el)
                    }
                }
            }
        }
        obj.takeIf { it.length() > 0 }
    }
    is String -> {
        val t = CdzHumanTimingHelper.sanitizeRelaxedJson(raw).trim()
        when {
            t.startsWith("{") -> runCatching { JSONObject(t) }.getOrNull()
            t.startsWith("[") -> runCatching { JSONArray(t) }.getOrNull()?.let { toGroupsObject(it, groups) }
            else -> parseGroupLineAnswer(t)
        }
    }
    else -> null
}

private fun toItemList(raw: Any?, options: List<CdzOption> = emptyList()): List<Any?> = when (raw) {
    null, JSONObject.NULL -> emptyList()
    is JSONArray -> (0 until raw.length()).map { raw.opt(it) }
    is JSONObject -> {
        val boolSelected = mutableListOf<Any?>()
        val numericEntries = mutableListOf<Pair<Int, Any?>>()
        var allKeysNumeric = raw.length() > 0
        val keys = raw.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = raw.opt(k)
            if (v == true || v.toString().equals("true", ignoreCase = true)) {
                boolSelected += k
            }
            val num = k.trim().toIntOrNull()
            if (num != null) {
                numericEntries += num to v
            } else {
                allKeysNumeric = false
            }
        }
        when {
            boolSelected.isNotEmpty() -> boolSelected
            allKeysNumeric && numericEntries.isNotEmpty() ->
                numericEntries.sortedBy { it.first }.map { it.second }
            else -> emptyList()
        }
    }
    is String -> {
        val t = raw.trim()
        when {
            t.isEmpty() -> emptyList()
            t.startsWith("[") -> runCatching { JSONArray(CdzHumanTimingHelper.sanitizeRelaxedJson(t)) }.getOrNull()?.let { arr ->
                (0 until arr.length()).map { arr.opt(it) }
            } ?: listOf(t)
            t.contains("->") || t.contains('→') ->
                t.split(Regex("""\s*(?:->|→)\s*""")).map { it.trim() }.filter { it.isNotEmpty() }
            t.contains(';') || t.contains('\n') -> t.split(Regex("[;\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
            t.contains(',') -> t.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            // Если строка целиком совпадает с текстом или ID одного из вариантов (например «дом» или «yes»),
            // не разбиваем её посимвольно.
            options.any {
                it.id == t ||
                    normalizeOptionText(it.label()).equals(normalizeOptionText(t), ignoreCase = true) ||
                    normalizeOptionText(it.description).equals(normalizeOptionText(t), ignoreCase = true)
            } -> listOf(t)
            t.contains(' ') && t.split(Regex("""\s+""")).let { parts ->
                parts.size >= 2 && parts.all { p -> p.length == 1 || p.toIntOrNull() != null }
            } -> t.split(Regex("""\s+""")).filter { it.isNotEmpty() }
            t.length in 2..6 && t.all { it in 'a'..'z' || it in 'A'..'Z' || it in 'а'..'я' || it in 'А'..'Я' } ->
                t.map { it.toString() }
            else -> listOf(t)
        }
    }
    else -> listOf(raw)
}

private fun toMatchObject(raw: Any?, leftOptions: List<CdzOption>): JSONObject? {
    when (raw) {
        is JSONObject -> return raw
        is JSONArray -> {
            val obj = JSONObject()
            for (i in 0 until raw.length()) {
                val item = raw.opt(i)
                when (item) {
                    is JSONArray -> if (item.length() >= 2) {
                        obj.put(item.opt(0)?.toString().orEmpty(), item.opt(1))
                    }
                    is JSONObject -> {
                        val l = item.opt("left") ?: item.opt("source") ?: item.opt("key")
                        val r = item.opt("right") ?: item.opt("target") ?: item.opt("value")
                        if (l != null && r != null) {
                            obj.put(l.toString(), r)
                        } else {
                            val ks = item.keys()
                            while (ks.hasNext()) {
                                val k = ks.next()
                                obj.put(k, item.opt(k))
                            }
                        }
                    }
                    else -> {
                        val s = item?.toString()?.trim().orEmpty()
                        val m = Regex("""^([A-Za-zА-Яа-я0-9]+)\s*(?:->|→|[-:=])\s*(.+)$""").find(s)
                        if (m != null) {
                            obj.put(m.groupValues[1].trim(), m.groupValues[2].trim())
                        } else if (i in leftOptions.indices && s.isNotBlank()) {
                            obj.put(leftOptions[i].id, s)
                        }
                    }
                }
            }
            return obj.takeIf { it.length() > 0 }
        }
        is String -> {
            val t = raw.trim()
            if (t.isBlank()) return null
            if (t.startsWith("{")) return runCatching { JSONObject(t) }.getOrNull()
            if (t.startsWith("[")) return runCatching { JSONArray(t) }.getOrNull()?.let { toMatchObject(it, leftOptions) }
            val obj = JSONObject()
            t.split(Regex("[,;\n]+")).forEach { part ->
                val m = Regex("""^([A-Za-zА-Яа-я0-9]+)\s*(?:->|→|[-:=])\s*(.+)$""").find(part.trim())
                if (m != null) obj.put(m.groupValues[1].trim(), m.groupValues[2].trim())
            }
            return obj.takeIf { it.length() > 0 }
        }
        else -> return null
    }
}

private fun parseFlexibleNumber(raw: String): Double? {
    var text = raw.trim()
        .replace('−', '-')
        .replace('–', '-')
        .replace('—', '-')
        .replace('\u00A0', ' ')
        .replace(',', '.')
    if (text.isBlank()) return null
    text = text.replace(Regex("""^[A-Za-zА-Яа-я]+\s*=\s*"""), "").trim()
    val frac = Regex("""^([+-]?\d+(?:\.\d+)?)\s*/\s*([+-]?\d+(?:\.\d+)?)$""").find(text)
    if (frac != null) {
        val num = frac.groupValues[1].toDoubleOrNull()
        val den = frac.groupValues[2].toDoubleOrNull()
        if (num != null && den != null && den != 0.0) {
            val q = num / den
            if (q.isFinite()) return q
        }
    }
    val compact = text.replace(" ", "")
    val parsedCompact = compact.toDoubleOrNull()
    if (parsedCompact != null) return parsedCompact.takeIf { it.isFinite() }
    val numMatch = Regex("""[+-]?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?""").find(compact)
    return numMatch?.value?.toDoubleOrNull()?.takeIf { it.isFinite() }
}

private fun rawToString(raw: Any?): String = when (raw) {
    null, JSONObject.NULL -> ""
    is Number -> {
        val d = raw.toDouble()
        if (d % 1.0 == 0.0) raw.toLong().toString() else raw.toString()
    }
    is JSONArray -> (0 until raw.length()).joinToString("; ") { rawToString(raw.opt(it)) }
    else -> raw.toString()
}

private fun normalizeOptionText(value: String): String =
    value.trim()
        .replace('\u00A0', ' ')
        .replace('−', '-')
        .replace('–', '-')
        .replace(Regex("""\s+"""), " ")

private fun resolveOption(raw: Any?, options: List<CdzOption>): CdzOption? {
    if (raw == null || raw == JSONObject.NULL || options.isEmpty()) return null
    val rawText = if (raw is Number) {
        val d = raw.toDouble()
        if (d % 1.0 == 0.0) raw.toLong().toString() else raw.toString()
    } else {
        raw.toString()
    }
    val token = normalizeOptionText(rawText)
    if (token.isBlank()) return null

    // Точный ID
    options.firstOrNull { it.id == token }?.let { return it }

    // Сначала проверяем совпадение по тексту варианта (чтобы число "2" в вариантах "2", "5", "10" выбрало "2", а не 2-й элемент)
    options.firstOrNull { normalizeOptionText(it.label()).equals(token, ignoreCase = true) }?.let { return it }
    options.firstOrNull { normalizeOptionText(it.description).equals(token, ignoreCase = true) }?.let { return it }

    // Буква ("a", "b", "a)", "а", "б") или ведущий маркер ("a) текст", "1. текст")
    val cleanToken = token.trimEnd(')', '.', ':').trim().lowercase()
    letterToIndex(cleanToken)?.let { idx ->
        if (idx in options.indices) return options[idx]
    }
    val prefixMatch = Regex("""^([A-Za-zА-Яа-я]|\d+)[).:]\s*(.+)$""").find(token)
    if (prefixMatch != null) {
        val marker = prefixMatch.groupValues[1].lowercase()
        val body = normalizeOptionText(prefixMatch.groupValues[2])
        options.firstOrNull { normalizeOptionText(it.label()).equals(body, ignoreCase = true) }?.let { return it }
        letterToIndex(marker)?.let { idx -> if (idx in options.indices) return options[idx] }
        marker.toIntOrNull()?.let { n -> if (n - 1 in options.indices) return options[n - 1] }
    }

    // 1-based число или буква без префикса
    if (raw is Number) {
        val idx = raw.toInt() - 1
        if (idx in options.indices) return options[idx]
    }
    cleanToken.toIntOrNull()?.let { n ->
        val idx = n - 1
        if (idx in options.indices) return options[idx]
    }

    return null
}

private fun resolveGroup(raw: String, groups: List<CdzOption>): CdzOption? {
    val t = raw.trim()
    if (t.isBlank() || groups.isEmpty()) return null
    groups.firstOrNull { it.id == t }?.let { return it }
    groups.firstOrNull { normalizeOptionText(it.label()).equals(normalizeOptionText(t), ignoreCase = true) }?.let { return it }
    Regex("""^(?:группа|гр\.?|group|g)\s*(\d+)$""", RegexOption.IGNORE_CASE)
        .matchEntire(t)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { num ->
            val idx = num - 1
            if (idx in groups.indices) return groups[idx]
        }
    val clean = t.lowercase().removePrefix("g").trimEnd(')', '.', ':').trim()
    clean.toIntOrNull()?.let { num ->
        val idx = num - 1
        if (idx in groups.indices) return groups[idx]
    }
    letterToIndex(clean)?.let { idx ->
        if (idx in groups.indices) return groups[idx]
    }
    return null
}

private fun parseCoordKey(key: String): Pair<Int, Int>? {
    val parts = key.trim().split(',', ';', ':', 'x', 'X')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (parts.size != 2) return null
    val r = parts[0].toIntOrNull() ?: return null
    val c = parts[1].toIntOrNull() ?: return null
    return r to c
}

private fun indexToLetter(index: Int): String {
    if (index < 26) return ('a' + index).toString()
    val first = ('a' + (index / 26) - 1)
    val second = ('a' + (index % 26))
    return "$first$second"
}

private val russianLetterIndexMap = mapOf(
    'а' to 0, 'б' to 1, 'в' to 2, 'г' to 3, 'д' to 4,
    'е' to 5, 'ё' to 5, 'ж' to 6, 'з' to 7, 'и' to 8,
    'й' to 8, 'к' to 9, 'л' to 10, 'м' to 11, 'н' to 12,
    'о' to 13, 'п' to 14, 'р' to 15, 'с' to 16, 'т' to 17,
    'у' to 18, 'ф' to 19, 'х' to 20, 'ц' to 21, 'ч' to 22,
    'ш' to 23, 'щ' to 24, 'э' to 25,
)

private fun letterToIndex(token: String): Int? {
    // Поддержка латиницы a..z (и aa) + русской раскладки а..у (с учётом ё=е, й=и)
    if (token.length == 1) {
        val ch = token[0]
        if (ch in 'a'..'z') return ch - 'a'
        russianLetterIndexMap[ch]?.let { return it }
    }
    if (token.length == 2 && token[0] in 'a'..'z' && token[1] in 'a'..'z') {
        return (token[0] - 'a' + 1) * 26 + (token[1] - 'a')
    }
    return null
}

private fun optionDesc(opt: CdzOption): String {
    val l = toAsciiMathScripts(opt.label())
    val d = toAsciiMathScripts(opt.description)
    return when {
        l.isNotBlank() -> l
        d.isNotBlank() -> "[Фото: $d]"
        opt.imageUrl.isNotBlank() -> "[Фото]"
        else -> "(пусто)"
    }
}

private val unicodeSuperscriptToAscii = mapOf(
    '⁰' to '0', '¹' to '1', '²' to '2', '³' to '3', '⁴' to '4',
    '⁵' to '5', '⁶' to '6', '⁷' to '7', '⁸' to '8', '⁹' to '9',
    '⁺' to '+', '⁻' to '-', '⁼' to '=', '⁽' to '(', '⁾' to ')',
    'ᵃ' to 'a', 'ᵇ' to 'b', 'ᶜ' to 'c', 'ᵈ' to 'd', 'ᵉ' to 'e',
    'ᶠ' to 'f', 'ᵍ' to 'g', 'ʰ' to 'h', 'ⁱ' to 'i', 'ʲ' to 'j',
    'ᵏ' to 'k', 'ˡ' to 'l', 'ᵐ' to 'm', 'ⁿ' to 'n', 'ᵒ' to 'o',
    'ᵖ' to 'p', 'ʳ' to 'r', 'ˢ' to 's', 'ᵗ' to 't', 'ᵘ' to 'u',
    'ᵛ' to 'v', 'ʷ' to 'w', 'ˣ' to 'x', 'ʸ' to 'y', 'ᶻ' to 'z',
)

private val unicodeSubscriptToAscii = mapOf(
    '₀' to '0', '₁' to '1', '₂' to '2', '₃' to '3', '₄' to '4',
    '₅' to '5', '₆' to '6', '₇' to '7', '₈' to '8', '₉' to '9',
    '₊' to '+', '₋' to '-', '₌' to '=', '₍' to '(', '₎' to ')',
    'ₐ' to 'a', 'ₑ' to 'e', 'ₕ' to 'h', 'ᵢ' to 'i', 'ⱼ' to 'j',
    'ₖ' to 'k', 'ₗ' to 'l', 'ₘ' to 'm', 'ₙ' to 'n', 'ₒ' to 'o',
    'ₚ' to 'p', 'ᵣ' to 'r', 'ₛ' to 's', 'ₜ' to 't', 'ᵤ' to 'u',
    'ᵥ' to 'v', 'ₓ' to 'x',
)

private fun toAsciiMathScripts(text: String): String {
    if (text.isEmpty()) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val ch = text[i]
        when {
            ch in unicodeSuperscriptToAscii -> {
                val group = StringBuilder()
                while (i < text.length && text[i] in unicodeSuperscriptToAscii) {
                    group.append(unicodeSuperscriptToAscii[text[i]])
                    i++
                }
                out.append('^')
                if (group.length == 1) out.append(group) else out.append('{').append(group).append('}')
            }
            ch in unicodeSubscriptToAscii -> {
                val group = StringBuilder()
                while (i < text.length && text[i] in unicodeSubscriptToAscii) {
                    group.append(unicodeSubscriptToAscii[text[i]])
                    i++
                }
                out.append('_')
                if (group.length == 1) out.append(group) else out.append('{').append(group).append('}')
            }
            else -> {
                out.append(ch)
                i++
            }
        }
    }
    return out.toString()
}

private fun shortTypeHint(type: String): String = when (type) {
    "answer/single" -> "один выбор"
    "answer/multiple" -> "несколько вариантов"
    "answer/number" -> "число"
    "answer/number/interval" -> "числовой интервал"
    "answer/string" -> "краткий текст"
    "answer/string/multiple" -> "текстовые ответы"
    "answer/free" -> "развёрнутый ответ"
    "answer/order" -> "порядок"
    "answer/order/multiple" -> "порядок (несколько цепочек)"
    "answer/match" -> "соответствие"
    "answer/groups" -> "распределение по группам"
    "answer/inline/choice/single", "answer/gap/match/text" -> "пропуски в тексте"
    "answer/text/line_highlighting/match" -> "выделение в тексте"
    "answer/gap/text/input" -> "ввод в пропуски текста"
    "answer/table" -> "таблица"
    "answer/grid" -> "сетка"
    else -> type
}

internal fun extractQuestionText(task: CdzTask): String {
    val parts = mutableListOf<String>()
    val inlineMarkers = when {
        isInlineChoice(task.type) -> parseInlineChoices(task.answer).map {
            CdzGapInput(positionId = it.positionId, textId = it.textId, position = it.position)
        }
        isGapTextInput(task.type) -> parseGapTextInputs(task.answer)
        else -> emptyList()
    }
    val markersByText = inlineMarkers.groupBy { it.textId }
    val globalGapNumbers = LinkedHashMap<String, Int>()
    inlineMarkers.forEachIndexed { idx, c -> globalGapNumbers[c.positionId] = idx + 1 }

    // Определяем fallback индекс, если text_id у пропусков не совпадает ни с одним блоком
    var fallbackInlineIndex = -1
    if (inlineMarkers.isNotEmpty()) {
        val hasDirectMatch = (0 until task.question.length()).any { idx ->
            val b = task.question.optJSONObject(idx) ?: return@any false
            !markersByText[b.optString("text_id")].isNullOrEmpty()
        }
        if (!hasDirectMatch) {
            fallbackInlineIndex = (0 until task.question.length()).firstOrNull { idx ->
                task.question.optJSONObject(idx)?.optString("text")?.isNotBlank() == true
            } ?: -1
        }
    }

    for (bIdx in 0 until task.question.length()) {
        val block = task.question.optJSONObject(bIdx) ?: continue
        val blockMarkers = markersByText[block.optString("text_id")].orEmpty()
            .ifEmpty { if (bIdx == fallbackInlineIndex) inlineMarkers else emptyList() }
        extractBlockTextParts(block, blockMarkers, globalGapNumbers, parts)
    }
    return parts.joinToString("\n")
}

private fun collectBlockImages(
    block: JSONObject,
    taskNumber: Int,
    addImage: (Int, String, String) -> Unit,
) {
    if (cdzAtomicMediaType(block) == "image") {
        val imgUrl = block.optString("relative_url").ifBlank { block.optString("preview_url") }
        val desc = block.optString("description").trim().ifBlank { "Фото к заданию $taskNumber" }
        addImage(taskNumber, imgUrl, "Задание $taskNumber: $desc")
    }
}

private fun extractBlockTextParts(
    block: JSONObject,
    blockChoices: List<CdzGapInput>,
    gapNumbers: Map<String, Int>,
    out: MutableList<String>,
) {
    val type = block.optString("type").trim()
    val atomic = block.optString("atomic_type").trim()
    if (type == "content/atomic" || cdzAtomicMediaType(block).isNotBlank()) {
        if (cdzAtomicMediaType(block) == "video") {
            val desc = block.optString("description").trim()
            if (desc.isNotBlank()) out += "[Видео: $desc]"
        }
        return
    }
    if (type.startsWith("content/math") || atomic == "math") {
        val math = parseMathContent(block.optString("content").ifBlank { block.optString("text") }, asciiScripts = true)
        if (math.isNotBlank()) out += math
        return
    }
    if (type == "content/table" || block.has("table")) {
        block.optJSONObject("table")?.let { tbl ->
            val formatted = formatTableForPrompt(tbl)
            if (formatted.isNotBlank()) out += formatted
        }
        return
    }

    val rawText = block.optString("text")
    if (rawText.isNotBlank()) {
        val formatted = if (blockChoices.isNotEmpty()) {
            injectGapMarkers(rawText, blockChoices, gapNumbers).trim()
        } else {
            rawText.trim()
        }
        if (formatted.isNotBlank()) out += formatted
    }

    // Вложенные части в block.content (как в CdzQuestion.kt)
    val contentArr = block.optJSONArray("content")
    if (contentArr != null) {
        for (pIdx in 0 until contentArr.length()) {
            val part = contentArr.optJSONObject(pIdx) ?: continue
            extractBlockTextParts(part, emptyList(), gapNumbers, out)
        }
    } else if (rawText.isBlank()) {
        val strContent = block.optString("content").trim()
        if (strContent.isNotBlank() && !strContent.startsWith("[")) {
            out += strContent
        }
    }
}

private fun injectGapMarkers(
    text: String,
    choices: List<CdzGapInput>,
    gapNumbers: Map<String, Int>,
): String {
    val sorted = choices.sortedBy { it.position }
    val out = StringBuilder(text.length + sorted.size * 12)
    var cursor = 0
    sorted.forEach { choice ->
        val pos = choice.position.coerceIn(cursor, text.length)
        if (pos > cursor) {
            out.append(text, cursor, pos)
        }
        val num = gapNumbers[choice.positionId] ?: 1
        out.append(" [Пропуск ").append(num).append("] ")
        cursor = pos
    }
    if (cursor < text.length) {
        out.append(text, cursor, text.length)
    }
    return out.toString()
}

private fun formatTableForPrompt(table: JSONObject): String {
    val cells = table.optJSONObject("cells") ?: return ""
    var rows = table.optInt("rows", 0)
    var cols = table.optInt("columns", 0)
    val rowKeys = cells.keys()
    while (rowKeys.hasNext()) {
        val rk = rowKeys.next()
        val r = rk.toIntOrNull() ?: continue
        rows = maxOf(rows, r + 1)
        val rowObj = cells.optJSONObject(rk) ?: continue
        val colKeys = rowObj.keys()
        while (colKeys.hasNext()) {
            val c = colKeys.next().toIntOrNull() ?: continue
            cols = maxOf(cols, c + 1)
        }
    }
    if (rows <= 0 || cols <= 0) return ""
    val lines = mutableListOf<String>()
    for (r in 0 until rows) {
        val rowObj = cells.optJSONObject(r.toString())
        val rowVals = (0 until cols).map { c ->
            extractTableCellText(rowObj?.opt(c.toString()))
        }
        if (rowVals.any { it.isNotBlank() }) {
            lines += "| " + rowVals.joinToString(" | ") + " |"
        }
    }
    return lines.joinToString("\n")
}

private fun extractTableCellText(value: Any?): String = when (value) {
    null, JSONObject.NULL -> ""
    is JSONArray -> (0 until value.length())
        .mapNotNull { idx -> extractTableCellText(value.opt(idx)).takeIf { it.isNotBlank() } }
        .joinToString(" ")
    is JSONObject -> {
        val t = value.optString("type").trim()
        val a = value.optString("atomic_type").trim()
        if (t.startsWith("content/math") || a == "math") {
            parseMathContent(value.optString("content").ifBlank { value.optString("text") }, asciiScripts = true)
        } else {
            val contentArr = value.optJSONArray("content")
            if (contentArr != null && contentArr.length() > 0) {
                extractTableCellText(contentArr).ifBlank { extractTableCellText(value.opt("text")) }
            } else {
                extractTableCellText(value.opt("text"))
            }
        }
    }
    else -> value.toString()
}.replace(Regex("""\s+"""), " ").trim()

internal enum class CdzAiConfidence(val label: String) {
    HIGH("Высокая"),
    MEDIUM("Средняя"),
    LOW("Низкая"),
}

internal data class CdzAiPreviewItem(
    val taskId: Long,
    val taskNumber: Int,
    val taskTypeLabel: String,
    val displayAnswer: String,
    val answerJson: JSONObject?,
    val confidence: CdzAiConfidence,
    val selected: Boolean = answerJson != null,
    val warning: String? = null,
)

internal fun sanitizeCdzErrorText(raw: String?, maxLen: Int = 0): String {
    val normalized = raw.orEmpty()
        .replace("\r\n", " ")
        .replace('\n', ' ')
        .replace(Regex("""\s*\|\s*\)"""), ")")
    val parts = normalized
        .split('|')
        .map { it.trim().trimEnd('|', '·', '•', ':', ';', ',').trim() }
        .filter { it.isNotBlank() && it != ")" }
    val joined = parts.joinToString(" | ")
        .replace(Regex("""\s*\|\s*\)"""), ")")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()
    if (joined.isBlank()) return ""
    val bounded = if (maxLen > 0 && joined.length > maxLen) {
        joined.take(maxLen).trimEnd { ch ->
            ch.isWhitespace() || ch == '|' || ch == '·' || ch == '•' || ch == ':' || ch == ';' || ch == ',' || ch == '-' || ch == '—' || ch == '('
        }
    } else {
        joined
    }
    return bounded.trimEnd { ch ->
        ch.isWhitespace() || ch == '|' || ch == '·' || ch == '•' || ch == ';' || ch == ','
    }.trim()
}

internal fun buildPreviewItemsFromScript(
    rawScript: String,
    allTasks: List<CdzTask>,
    targetTasks: List<CdzTask>,
): Pair<List<CdzAiPreviewItem>, String?> {
    val parsed = parseAiScriptResponse(rawScript, targetTasks)
    if (parsed.error != null) return emptyList<CdzAiPreviewItem>() to parsed.error
    val taskNumberById = allTasks.mapIndexed { idx, t -> t.id to (idx + 1) }.toMap()
    val items = targetTasks.map { task ->
        val num = taskNumberById[task.id] ?: (targetTasks.indexOf(task) + 1)
        val ans = parsed.answersByTaskId[task.id]
        val conf = if (ans == null) CdzAiConfidence.LOW else CdzAiConfidence.HIGH
        val display = if (ans != null) formatPreviewAnswer(task, ans) else "Не распознано"
        CdzAiPreviewItem(
            taskId = task.id,
            taskNumber = num,
            taskTypeLabel = previewTypeLabel(task.type),
            displayAnswer = display,
            answerJson = ans,
            confidence = conf,
            selected = ans != null,
            warning = null,
        )
    }
    return items to null
}

internal fun formatPreviewAnswer(task: CdzTask, answer: JSONObject): String {
    val optionsById = parseOptions(task.answer).associateBy { it.id }
    return when (task.type) {
        "answer/single" -> {
            val id = answer.optString("id")
            optionsById[id]?.label()?.ifBlank { id } ?: id
        }
        "answer/multiple" -> {
            val arr = answer.optJSONArray("ids") ?: JSONArray()
            (0 until arr.length()).map { i ->
                val id = arr.optString(i)
                optionsById[id]?.label()?.ifBlank { id } ?: id
            }.joinToString(", ")
        }
        "answer/number" -> {
            val arr = answer.optJSONArray("number")
            if (arr != null && arr.length() > 0) arr.opt(0)?.toString().orEmpty()
            else answer.optString("number")
        }
        "answer/number/interval" -> answer.optString("number")
        "answer/free" -> answer.optString("string").take(120)
        "answer/string" -> {
            val arr = answer.optJSONArray("string")
            if (arr != null && arr.length() > 0) arr.optString(0) else answer.optString("string")
        }
        "answer/string/multiple" -> {
            val arr = answer.optJSONArray("answers") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.optJSONArray("strings")?.optString(0)
            }.joinToString("; ")
        }
        "answer/order" -> {
            val arr = answer.optJSONArray("ids_order") ?: JSONArray()
            (0 until arr.length()).mapIndexed { idx, _ ->
                val id = arr.optString(idx)
                "${idx + 1}) ${optionsById[id]?.label()?.ifBlank { id } ?: id}"
            }.joinToString(" → ")
        }
        "answer/order/multiple" -> {
            val groups = parseOrderMultiple(task.answer)
            val sel = orderMultipleSelections(answer, groups)
            groups.mapIndexedNotNull { idx, g ->
                val optById = g.options.associateBy { it.id }
                val list = sel[g.groupId].orEmpty().mapNotNull { optById[it]?.label() }
                if (list.isEmpty()) null else "G${idx + 1}: ${list.joinToString(" → ")}"
            }.joinToString("; ")
        }
        "answer/groups" -> {
            val arr = answer.optJSONArray("groups") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val gObj = arr.optJSONObject(i) ?: return@mapNotNull null
                val gId = gObj.optString("group_id")
                val gLabel = optionsById[gId]?.label()?.ifBlank { gId } ?: gId
                val ids = gObj.optJSONArray("options_ids") ?: JSONArray()
                val items = (0 until ids.length()).map { j ->
                    val id = ids.optString(j)
                    optionsById[id]?.label()?.ifBlank { id } ?: id
                }.filter { it.isNotBlank() }
                if (items.isEmpty()) null else "$gLabel: ${items.joinToString(", ")}"
            }.joinToString("; ")
        }
        "answer/inline/choice/single",
        "answer/gap/match/text",
        "answer/text/line_highlighting/match" -> {
            val choices = parseInlineChoices(task.answer)
            val sel = inlineSelections(answer)
            choices.mapIndexedNotNull { idx, ch ->
                val pickedId = sel[ch.positionId] ?: return@mapIndexedNotNull null
                val label = ch.options.firstOrNull { it.id == pickedId }?.label() ?: pickedId
                "${idx + 1}) $label"
            }.joinToString("; ")
        }
        "answer/gap/text/input" -> {
            val gaps = parseGapTextInputs(task.answer)
            val sel = gapTextInputSelections(answer)
            gaps.mapIndexedNotNull { idx, g ->
                val v = sel[g.positionId]?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
                "${idx + 1}) $v"
            }.joinToString("; ")
        }
        "answer/table" -> {
            val vals = parseTableValues(answer)
            vals.entries.joinToString("; ") { (coord, v) -> "${coord.first},${coord.second}: $v" }.take(120)
        }
        "answer/grid" -> {
            val grid = parseGrid(task.answer)
            val vals = parseGridValues(answer)
            vals.entries.joinToString("; ") { (coord, gv) ->
                val cell = grid?.cell(coord.first, coord.second)
                val opts = cell?.options?.associateBy { it.id }.orEmpty()
                val txt = if (gv.optionIds.isNotEmpty()) {
                    gv.optionIds.joinToString(", ") { id -> opts[id]?.label()?.ifBlank { id } ?: id }
                } else {
                    gv.manual
                }
                "${coord.first},${coord.second}: $txt"
            }.take(120)
        }
        "answer/match", "answer/match/timeline", "answer/match/rebus" -> {
            val matchObj = answer.optJSONObject("match") ?: JSONObject()
            val parts = mutableListOf<String>()
            val ks = matchObj.keys()
            while (ks.hasNext()) {
                val k = ks.next()
                val v = matchObj.optJSONArray(k)?.optString(0).orEmpty()
                val l = optionsById[k]?.label()?.ifBlank { k } ?: k
                val r = optionsById[v]?.label()?.ifBlank { v } ?: v
                parts += "$l → $r"
            }
            parts.joinToString("; ")
        }
        else -> {
            val keys = answer.keys().asSequence().filter { it != "@answer_type" }.toList()
            if (keys.isEmpty()) "Готово" else keys.joinToString(", ") { "$it: ${answer.opt(it)}" }.take(120)
        }
    }.ifBlank { "Готово" }
}

private fun previewTypeLabel(type: String): String = when (type) {
    "answer/single" -> "выбор"
    "answer/multiple" -> "неск. выборов"
    "answer/number" -> "число"
    "answer/number/interval" -> "интервал"
    "answer/string", "answer/string/multiple" -> "текст"
    "answer/free" -> "развёрнутый"
    "answer/order", "answer/order/multiple" -> "порядок"
    "answer/match", "answer/match/timeline", "answer/match/rebus" -> "соответствие"
    "answer/groups" -> "группы"
    "answer/table", "answer/grid" -> "таблица"
    else -> "пропуски"
}

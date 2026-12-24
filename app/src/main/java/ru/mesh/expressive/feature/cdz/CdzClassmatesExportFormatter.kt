package ru.mesh.expressive.feature.cdz

import org.json.JSONArray
import org.json.JSONObject
import ru.mesh.expressive.data.repository.CdzResultTaskView

data class CdzClassmatesExportResult(
    val text: String,
    val includedCount: Int,
    val skippedCount: Int,
)

/**
 * Форматирует вопросы и ответы ЦДЗ в аккуратный текст для одноклассников.
 *
 * Правила:
 * - Поддерживает все типы заданий ЦДЗ (`single`, `multiple`, `number`, `number/interval`,
 *   `string`/`free`/`string/multiple`, `match`/`timeline`/`rebus`, `order`/`order/multiple`,
 *   `groups`, `inline`, `gap/text/input`, `table`, `grid` и фоллбек).
 * - Неверные задания (по статусу/фидбеку или `gotScore == 0` при `maxScore > 0`) полностью исключаются.
 * - Если сервер не вернул флаг верности, включаются все отвеченные задания без каких-либо значков.
 * - В итоговом тексте нет оценочных пометок и упоминаний сторонних сервисов.
 */
object CdzClassmatesExportFormatter {

    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val MULTI_SPACE_REGEX = Regex("""[ \t]+""")
    private val MULTI_NEWLINE_REGEX = Regex("""\n{3,}""")

    private val CORRECT_STATUSES = setOf("correct", "right", "true", "passed")
    private val WRONG_STATUSES = setOf(
        "incorrect",
        "wrong",
        "false",
        "failed",
        "missed",
        "unanswered",
        "partially_correct",
        "partial",
    )

    fun format(
        title: String,
        tasks: List<CdzResultTaskView>,
    ): CdzClassmatesExportResult {
        val header = cleanInlineText(title).ifBlank { "Ответы к ЦДЗ" }
        val blocks = mutableListOf<String>()
        var skipped = 0

        tasks.forEach { task ->
            val decision = evaluateInclusion(task)
            if (!decision) {
                skipped++
                return@forEach
            }
            val payload = selectAnswerPayload(task)
            if (payload == null) {
                skipped++
                return@forEach
            }
            val answerLines = formatAnswerLines(task.answer, payload)
            if (answerLines.isEmpty()) {
                skipped++
                return@forEach
            }
            val questionText = extractQuestionText(task.question, task.answer)
            val taskBlock = buildString {
                if (questionText.isNotBlank()) {
                    append("${task.number}. $questionText")
                } else {
                    append("${task.number}. Задание ${task.number}")
                }
                append('\n')
                if (answerLines.size == 1) {
                    append("Ответ: ${answerLines.first()}")
                } else {
                    appendLine("Ответ:")
                    answerLines.forEachIndexed { idx, line ->
                        if (idx > 0) append('\n')
                        append("- $line")
                    }
                }
            }
            blocks += taskBlock
        }

        if (blocks.isEmpty()) {
            return CdzClassmatesExportResult(
                text = "",
                includedCount = 0,
                skippedCount = skipped,
            )
        }

        val fullText = buildString {
            appendLine(header)
            blocks.forEach { block ->
                appendLine()
                appendLine(block)
            }
        }.trimEnd()

        return CdzClassmatesExportResult(
            text = fullText,
            includedCount = blocks.size,
            skippedCount = skipped,
        )
    }

    /**
     * Определяет, нужно ли включать задание в шпаргалку.
     * - Если задание явно неверное (`isCorrect == false`, статус `INCORRECT`/`WRONG`/`PARTIALLY_CORRECT`,
     *   либо `gotScore == 0` при `maxScore > 0`, либо `gotScore < maxScore`) — исключаем (`false`).
     * - Если задание явно верное — включаем (`true`).
     * - Если сервер не прислал флаг верности и баллов нет — включаем (проверка наличия ответа идёт дальше).
     */
    internal fun evaluateInclusion(task: CdzResultTaskView): Boolean {
        val feedback = task.feedback
        if (feedback != null) {
            if (feedback.has("is_correct") && !feedback.isNull("is_correct")) {
                if (!feedback.optBoolean("is_correct", true)) return false
            }
            if (feedback.has("isCorrect") && !feedback.isNull("isCorrect")) {
                if (!feedback.optBoolean("isCorrect", true)) return false
            }
            val fbCorrectness = feedback.optString("correctness").trim().lowercase()
            if (fbCorrectness in WRONG_STATUSES) return false
            if (fbCorrectness in CORRECT_STATUSES) return true
        }

        val statusLow = task.status?.trim()?.lowercase().orEmpty()
        if (statusLow in WRONG_STATUSES) return false
        if (statusLow in CORRECT_STATUSES) return true

        val parsedScore = parseScorePair(task.scoreText)
        if (parsedScore != null) {
            val (got, max) = parsedScore
            if (max != null && max > 0.0) {
                if (got <= 0.0 || got + 1e-6 < max) return false
                return true
            }
        }

        // Сервер не отдал флаг верности — включаем, если есть ответ.
        return true
    }

    private fun parseScorePair(scoreText: String?): Pair<Double, Double?>? {
        val raw = scoreText?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val parts = raw.split('/').map { it.trim().replace(',', '.') }
        val got = parts.getOrNull(0)?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val max = parts.getOrNull(1)?.toDoubleOrNull()?.takeIf { it.isFinite() }
        return got to max
    }

    private fun selectAnswerPayload(task: CdzResultTaskView): JSONObject? {
        val user = task.userAnswer?.takeIf { hasAnyAnswerPayload(it) }
        if (user != null) return user
        val correct = visibleCorrectAnswer(task.answer, task.feedback)?.takeIf { hasAnyAnswerPayload(it) }
        return correct
    }

    private fun hasAnyAnswerPayload(payload: JSONObject?): Boolean {
        if (payload == null || payload.length() == 0) return false
        if (hasVisibleAnswer(payload)) return true
        // Дополнительная проверка для интервалов, групп, сеток, пропусков и кастомных полей.
        if (payload.optJSONArray("groups")?.length()?.let { it > 0 } == true) return true
        if (payload.optJSONArray("cells")?.length()?.let { it > 0 } == true) return true
        if (payload.optJSONObject("cells")?.length()?.let { it > 0 } == true) return true
        if (payload.optJSONArray("grouped_options")?.length()?.let { it > 0 } == true) return true
        if (payload.optJSONArray("text_position_answer")?.length()?.let { it > 0 } == true) return true
        if (payload.optJSONArray("text_input_answer")?.length()?.let { it > 0 } == true) return true
        if (payload.has("from") || payload.has("to") || payload.has("min") || payload.has("max")) return true
        if (payload.optJSONObject("interval") != null) return true
        if (payload.optString("text").isNotBlank() || payload.optString("value").isNotBlank()) return true
        return false
    }

    internal fun extractQuestionText(elements: JSONArray, answerSchema: JSONObject? = null): String {
        val parts = mutableListOf<String>()

        fun appendClean(raw: String) {
            val clean = cleanInlineText(raw)
            if (clean.isNotBlank()) parts += clean
        }

        fun walk(node: Any?) {
            when (node) {
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        walk(node.opt(i))
                    }
                }
                is JSONObject -> {
                    val type = node.optString("type").trim().lowercase()
                    val atomic = node.optString("atomic_type").trim().lowercase()
                    if (type.startsWith("content/math") || atomic == "math") {
                        val math = parseMathContent(
                            node.optString("content").ifBlank { node.optString("text") }
                        )
                        appendClean(math)
                        return
                    }
                    val text = node.optString("text").trim()
                    if (text.isNotBlank()) appendClean(text)

                    val content = node.opt("content")
                    when (content) {
                        is JSONArray, is JSONObject -> walk(content)
                        is String -> if (content.isNotBlank() && content != text) appendClean(content)
                    }

                    val caption = node.optString("caption").trim()
                    if (caption.isNotBlank() && caption != text) appendClean(caption)

                    val desc = node.optString("description").trim()
                    if (desc.isNotBlank() && text.isBlank() && content == null) appendClean(desc)
                }
                is String -> appendClean(node)
            }
        }

        walk(elements)

        val joined = parts
            .distinct()
            .joinToString(" ")
            .replace(MULTI_SPACE_REGEX, " ")
            .replace(MULTI_NEWLINE_REGEX, "\n\n")
            .trim()

        if (joined.isNotBlank()) return joined

        // Если в question_elements пусто, попробуем заголовок из схемы таблицы/сетки.
        val fallbackDesc = answerSchema?.optString("description")?.let(::cleanInlineText).orEmpty()
        return fallbackDesc
    }

    internal fun formatAnswerLines(
        answerSchema: JSONObject,
        payload: JSONObject,
    ): List<String> {
        val rawType = answerType(answerSchema)
            .ifBlank { payload.optString("@answer_type") }
            .ifBlank { payload.optString("type") }
            .trim()
            .lowercase()

        val options = parseOptions(answerSchema)
        val optionById = options.associateBy { it.id }
        val optionOrder = options.withIndex().associate { (index, option) -> option.id to index }

        fun optionLabel(option: CdzOption?, fallbackId: String): String {
            val text = option?.label()?.let(::cleanInlineText).orEmpty()
            return text.ifBlank { cleanInlineText(fallbackId) }
        }

        val lines: List<String> = when {
            rawType in setOf("answer/single", "single", "answer/multiple", "multiple") -> {
                val ids = collectOptionIds(payload)
                    .sortedBy { optionOrder[it] ?: Int.MAX_VALUE }
                ids.map { id -> optionLabel(optionById[id], id) }.filter { it.isNotBlank() }
            }

            rawType in setOf("answer/number/interval", "number/interval") -> {
                formatIntervalAnswer(payload)
            }

            rawType in setOf("answer/number", "number", "answer/string", "string", "answer/free", "free") -> {
                val direct = textAnswers(payload).map(::cleanInlineText).filter { it.isNotBlank() }
                direct.ifEmpty {
                    listOfNotNull(
                        payload.optString("text").takeIf { it.isNotBlank() }?.let(::cleanInlineText),
                        payload.optString("value").takeIf { it.isNotBlank() }?.let(::cleanInlineText),
                    ).distinct()
                }
            }

            rawType in setOf("answer/string/multiple", "string/multiple") -> {
                val answers = payload.optJSONArray("answers") ?: JSONArray()
                buildList {
                    for (i in 0 until answers.length()) {
                        val item = answers.optJSONObject(i) ?: continue
                        readStringArray(item.optJSONArray("strings"))
                            .map(::cleanInlineText)
                            .filter { it.isNotBlank() }
                            .forEach(::add)
                    }
                }.ifEmpty { textAnswers(payload).map(::cleanInlineText).filter { it.isNotBlank() } }
            }

            rawType in setOf("answer/order", "order") -> {
                val ids = readStringArray(payload.optJSONArray("ids_order"))
                    .ifEmpty { readStringArray(payload.optJSONArray("ids")) }
                ids.mapIndexed { idx, id ->
                    "${idx + 1}) ${optionLabel(optionById[id], id)}"
                }
            }

            rawType in setOf("answer/order/multiple", "order/multiple") -> {
                formatOrderMultiple(answerSchema, payload, optionById, ::optionLabel)
            }

            rawType == "answer/groups" || rawType == "groups" -> {
                formatGroups(payload, optionById, ::optionLabel)
            }

            rawType.contains("match") && !rawType.contains("gap/") && !rawType.contains("line_highlighting") ||
                rawType.contains("timeline") ||
                rawType.contains("rebus") -> {
                formatMatchLike(payload, optionById, ::optionLabel)
            }

            rawType == "answer/inline/choice/single" ||
                rawType == "inline" ||
                rawType.contains("inline") ||
                rawType == "answer/gap/match/text" ||
                rawType == "answer/text/line_highlighting/match" -> {
                formatInlineChoices(answerSchema, payload, optionById, ::optionLabel)
            }

            rawType == "answer/gap/text/input" || rawType == "gap/text/input" -> {
                formatGapTextInput(answerSchema, payload)
            }

            rawType == "answer/gap/match/background/image/selection" -> {
                val positions = imageGapPositions(answerSchema)
                val selected = imageGapSelection(payload, positions)
                if (selected.isNotEmpty()) {
                    listOf("Пропуски: ${selected.joinToString(", ")}")
                } else {
                    emptyList()
                }
            }

            rawType == "answer/table" || rawType == "table" -> {
                formatTable(answerSchema, payload)
            }

            rawType == "answer/grid" || rawType == "grid" -> {
                formatGrid(answerSchema, payload, optionById, ::optionLabel)
            }

            else -> formatUnknownFallback(answerSchema, payload, optionById, ::optionLabel)
        }

        return lines
            .map(::cleanInlineText)
            .filter { it.isNotBlank() }
    }

    private fun formatIntervalAnswer(payload: JSONObject): List<String> {
        val direct = textAnswers(payload).map(::cleanInlineText).filter { it.isNotBlank() }
        if (direct.isNotEmpty()) return direct

        val intervalObj = payload.optJSONObject("interval") ?: payload
        val from = intervalObj.optString("from")
            .ifBlank { intervalObj.optString("min") }
            .ifBlank { intervalObj.optString("left") }
            .trim()
        val to = intervalObj.optString("to")
            .ifBlank { intervalObj.optString("max") }
            .ifBlank { intervalObj.optString("right") }
            .trim()
        if (from.isNotBlank() || to.isNotBlank()) {
            val leftBracket = if (intervalObj.optBoolean("include_from", true) &&
                intervalObj.optBoolean("left_inclusive", true)
            ) "[" else "("
            val rightBracket = if (intervalObj.optBoolean("include_to", true) &&
                intervalObj.optBoolean("right_inclusive", true)
            ) "]" else ")"
            val leftVal = from.ifBlank { "-∞" }
            val rightVal = to.ifBlank { "+∞" }
            return listOf("$leftBracket$leftVal; $rightVal$rightBracket")
        }

        return resultTextValues(payload).map(::cleanInlineText).filter { it.isNotBlank() }
    }

    private fun formatOrderMultiple(
        answerSchema: JSONObject,
        payload: JSONObject,
        optionById: Map<String, CdzOption>,
        optionLabel: (CdzOption?, String) -> String,
    ): List<String> {
        val groupOptions = parseOrderMultiple(answerSchema).associateBy { it.groupId }
        val grouped = payload.optJSONArray("grouped_options") ?: JSONArray()
        return buildList {
            for (i in 0 until grouped.length()) {
                val group = grouped.optJSONObject(i) ?: continue
                val groupId = group.optString("order_group_id").trim()
                val ids = readStringArray(group.optJSONArray("ids_order"))
                val items = ids.map { id ->
                    val opt = groupOptions[groupId]?.options?.firstOrNull { it.id == id } ?: optionById[id]
                    optionLabel(opt, id)
                }.filter { it.isNotBlank() }
                if (items.isNotEmpty()) {
                    val label = optionById[groupId]?.label()?.let(::cleanInlineText)?.takeIf { it.isNotBlank() }
                        ?: "Группа ${i + 1}"
                    add("$label: ${items.joinToString(" → ")}")
                }
            }
        }
    }

    private fun formatGroups(
        payload: JSONObject,
        optionById: Map<String, CdzOption>,
        optionLabel: (CdzOption?, String) -> String,
    ): List<String> {
        val grouped = payload.optJSONArray("groups") ?: JSONArray()
        return buildList {
            for (i in 0 until grouped.length()) {
                val group = grouped.optJSONObject(i) ?: continue
                val groupId = group.optString("order_group_id")
                    .ifBlank { group.optString("group_id") }
                    .trim()
                val ids = readStringArray(
                    group.optJSONArray("options_ids") ?: group.optJSONArray("ids")
                )
                val groupLabel = optionById[groupId]?.label()?.let(::cleanInlineText)?.takeIf { it.isNotBlank() }
                    ?: "Группа ${i + 1}"
                val items = ids.map { id -> optionLabel(optionById[id], id) }.filter { it.isNotBlank() }
                if (items.isNotEmpty()) {
                    add("$groupLabel: ${items.joinToString(", ")}")
                }
            }
        }
    }

    private fun formatMatchLike(
        payload: JSONObject,
        optionById: Map<String, CdzOption>,
        optionLabel: (CdzOption?, String) -> String,
    ): List<String> {
        val matchObj = payload.optJSONObject("match")
        if (matchObj != null && matchObj.length() > 0) {
            val out = mutableListOf<String>()
            val keys = matchObj.keys()
            while (keys.hasNext()) {
                val srcId = keys.next().trim()
                if (srcId.isBlank()) continue
                val rawTarget = matchObj.opt(srcId)
                val targetIds = when (rawTarget) {
                    is JSONArray -> readStringArray(rawTarget)
                    is String -> listOf(rawTarget.trim()).filter { it.isNotBlank() }
                    else -> emptyList()
                }
                if (targetIds.isEmpty()) continue
                val srcLabel = optionLabel(optionById[srcId], srcId)
                val dstLabels = targetIds.map { dstId -> optionLabel(optionById[dstId], dstId) }
                    .filter { it.isNotBlank() }
                if (dstLabels.isNotEmpty()) {
                    out += "$srcLabel → ${dstLabels.joinToString(", ")}"
                }
            }
            if (out.isNotEmpty()) return out
        }

        // Ребусы или timeline иногда хранят порядок в ids_order или текстовый ответ.
        val orderIds = readStringArray(payload.optJSONArray("ids_order"))
        if (orderIds.isNotEmpty()) {
            return orderIds.mapIndexed { idx, id ->
                "${idx + 1}) ${optionLabel(optionById[id], id)}"
            }
        }
        val textVals = textAnswers(payload).map(::cleanInlineText).filter { it.isNotBlank() }
        if (textVals.isNotEmpty()) return textVals
        return resultTextValues(payload)
    }

    private fun formatInlineChoices(
        answerSchema: JSONObject,
        payload: JSONObject,
        optionById: Map<String, CdzOption>,
        optionLabel: (CdzOption?, String) -> String,
    ): List<String> {
        val choices = parseInlineChoices(answerSchema)
        val selected = inlineSelections(payload)
        if (choices.isNotEmpty() && selected.isNotEmpty()) {
            val mapped = choices.mapIndexedNotNull { idx, choice ->
                val optId = selected[choice.positionId] ?: return@mapIndexedNotNull null
                val opt = choice.options.firstOrNull { it.id == optId } ?: optionById[optId]
                "${idx + 1}) ${optionLabel(opt, optId)}"
            }
            if (mapped.isNotEmpty()) return mapped
        }
        if (selected.isNotEmpty()) {
            return selected.values.mapIndexed { idx, optId ->
                "${idx + 1}) ${optionLabel(optionById[optId], optId)}"
            }
        }
        return emptyList()
    }

    private fun formatGapTextInput(
        answerSchema: JSONObject,
        payload: JSONObject,
    ): List<String> {
        val gaps = gapAnswers(payload, answerSchema.optJSONArray("text_position"))
            .filter { it.values.isNotEmpty() }
        if (gaps.isNotEmpty()) {
            return gaps.map { gap ->
                val cleaned = gap.values.map(::cleanInlineText).filter { it.isNotBlank() }
                "${gap.index + 1}) ${cleaned.joinToString(" / ")}"
            }
        }
        // Фоллбек на формат с одиночным полем string внутри text_input_answer.
        val fallback = gapTextInputSelections(payload)
        if (fallback.isNotEmpty()) {
            return fallback.values.mapIndexed { idx, value ->
                "${idx + 1}) ${cleanInlineText(value)}"
            }
        }
        return textAnswers(payload)
    }

    private fun formatTable(
        answerSchema: JSONObject,
        payload: JSONObject,
    ): List<String> {
        val table = parseTable(answerSchema)
        val values = parseTableValues(payload)
        if (values.isEmpty()) return emptyList()

        return values.toSortedMap(compareBy<Pair<Int, Int>>({ it.first }, { it.second }))
            .mapNotNull { (coord, rawVal) ->
                val cleanVal = cleanInlineText(rawVal)
                if (cleanVal.isBlank()) return@mapNotNull null
                val (row, col) = coord
                val rowHeader = table?.takeIf { it.rowHeaders }?.value(row, 0)?.let(::cleanInlineText).orEmpty()
                val colHeader = table?.takeIf { it.columnHeaders }?.value(0, col)?.let(::cleanInlineText).orEmpty()
                val label = when {
                    rowHeader.isNotBlank() && colHeader.isNotBlank() -> "$rowHeader · $colHeader"
                    rowHeader.isNotBlank() -> "$rowHeader (столбец ${col + 1})"
                    colHeader.isNotBlank() -> "Строка $row · $colHeader"
                    else -> "Ячейка [${row + 1}, ${col + 1}]"
                }
                "$label: $cleanVal"
            }
    }

    private fun formatGrid(
        answerSchema: JSONObject,
        payload: JSONObject,
        optionById: Map<String, CdzOption>,
        optionLabel: (CdzOption?, String) -> String,
    ): List<String> {
        val grid = parseGrid(answerSchema)
        val values = parseGridValues(payload)
        if (values.isEmpty()) return emptyList()

        val firstRow = grid?.rows?.firstOrNull()
        val firstCol = grid?.columns?.firstOrNull()

        return values.toSortedMap(compareBy<Pair<Int, Int>>({ it.first }, { it.second }))
            .mapNotNull { (coord, gridVal) ->
                val (row, col) = coord
                val cell = grid?.cell(row, col)
                val resolvedParts = buildList {
                    gridVal.optionIds.forEach { optId ->
                        val opt = cell?.options?.firstOrNull { it.id == optId } ?: optionById[optId]
                        val text = optionLabel(opt, optId)
                        if (text.isNotBlank()) add(text)
                    }
                    val manual = cleanInlineText(gridVal.manual)
                    if (manual.isNotBlank()) add(manual)
                }.distinct()
                if (resolvedParts.isEmpty()) return@mapNotNull null

                val rowHeader = if (firstCol != null && col != firstCol) {
                    grid.cell(row, firstCol)?.takeIf { it.header }?.text?.let(::cleanInlineText).orEmpty()
                } else ""
                val colHeader = if (firstRow != null && row != firstRow) {
                    grid.cell(firstRow, col)?.takeIf { it.header }?.text?.let(::cleanInlineText).orEmpty()
                } else ""

                val label = when {
                    rowHeader.isNotBlank() && colHeader.isNotBlank() -> "$rowHeader · $colHeader"
                    rowHeader.isNotBlank() -> "$rowHeader (столбец $col)"
                    colHeader.isNotBlank() -> "Строка $row · $colHeader"
                    else -> "Ячейка [$row, $col]"
                }
                "$label: ${resolvedParts.joinToString(", ")}"
            }
    }

    private fun formatUnknownFallback(
        answerSchema: JSONObject,
        payload: JSONObject,
        optionById: Map<String, CdzOption>,
        optionLabel: (CdzOption?, String) -> String,
    ): List<String> {
        if (payload.optJSONObject("match")?.length()?.let { it > 0 } == true) {
            return formatMatchLike(payload, optionById, optionLabel)
        }
        if (payload.optJSONArray("groups")?.length()?.let { it > 0 } == true) {
            return formatGroups(payload, optionById, optionLabel)
        }
        if (payload.optJSONArray("grouped_options")?.length()?.let { it > 0 } == true) {
            return formatOrderMultiple(answerSchema, payload, optionById, optionLabel)
        }
        if (payload.optJSONArray("ids_order")?.length()?.let { it > 0 } == true) {
            return readStringArray(payload.optJSONArray("ids_order")).mapIndexed { idx, id ->
                "${idx + 1}) ${optionLabel(optionById[id], id)}"
            }
        }
        if (payload.optJSONArray("text_position_answer")?.length()?.let { it > 0 } == true) {
            return formatInlineChoices(answerSchema, payload, optionById, optionLabel)
        }
        if (payload.optJSONArray("text_input_answer")?.length()?.let { it > 0 } == true) {
            return formatGapTextInput(answerSchema, payload)
        }
        if (payload.optJSONObject("cells") != null) {
            return formatTable(answerSchema, payload)
        }
        if (payload.optJSONArray("cells") != null) {
            return formatGrid(answerSchema, payload, optionById, optionLabel)
        }
        val ids = collectOptionIds(payload)
        if (ids.isNotEmpty()) {
            return ids.map { id -> optionLabel(optionById[id], id) }.filter { it.isNotBlank() }
        }
        val direct = textAnswers(payload).map(::cleanInlineText).filter { it.isNotBlank() }
        if (direct.isNotEmpty()) return direct
        return resultTextValues(payload)
    }

    private fun collectOptionIds(payload: JSONObject): List<String> = buildList {
        addAll(readStringArray(payload.optJSONArray("ids")))
        addAll(readStringArray(payload.optJSONArray("options_ids")))
        if (!payload.isNull("id")) {
            val single = payload.optString("id").trim()
            if (single.isNotBlank()) add(single)
        }
    }.distinct()

    private fun readStringArray(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length())
            .map { array.optString(it).trim() }
            .filter { it.isNotBlank() }
    }

    internal fun cleanInlineText(raw: String): String =
        raw.replace(HTML_TAG_REGEX, " ")
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&#34;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
}

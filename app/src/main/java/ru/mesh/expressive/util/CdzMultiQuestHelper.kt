package ru.mesh.expressive.util

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import ru.mesh.expressive.feature.cdz.CdzGapInput
import ru.mesh.expressive.feature.cdz.CdzOption
import ru.mesh.expressive.feature.cdz.CdzTask
import ru.mesh.expressive.feature.cdz.cdzAbsoluteUrl
import ru.mesh.expressive.feature.cdz.cdzAtomicMediaType
import ru.mesh.expressive.feature.cdz.isGapTextInput
import ru.mesh.expressive.feature.cdz.isInlineChoice
import ru.mesh.expressive.feature.cdz.parseGapTextInputs
import ru.mesh.expressive.feature.cdz.parseGrid
import ru.mesh.expressive.feature.cdz.parseInlineChoices
import ru.mesh.expressive.feature.cdz.parseMathContent
import ru.mesh.expressive.feature.cdz.parseOptions
import ru.mesh.expressive.feature.cdz.parseOrderMultiple
import ru.mesh.expressive.feature.cdz.parseTable
import java.io.ByteArrayOutputStream

data class QuestPackImage(
    val fileName: String,
    val tag: String,
    val bytes: ByteArray,
    val taskNumbers: List<String> = emptyList(),
    val optionLabel: String? = null
)

data class QuestPackEntry(
    val workId: String,
    val title: String,
    val launchUrl: String,
    val taskCount: Int,
    val formattedTasksText: String,
    val images: List<QuestPackImage> = emptyList(),
    val prefilledAnswersText: String = ""
)

data class QuestTaskImageRef(
    val url: String,
    val tag: String,
    val taskNumbers: List<String>,
    val optionLabel: String? = null
)

data class QuestTaskImageExtraction(
    val images: List<QuestTaskImageRef>,
    val imageTagsByTask: Map<Int, List<String>>
)

object CdzMultiQuestHelper {

    private val codeBlockRegex = Regex("""```(?:[a-zA-Z0-9_-]*)?\s*([\s\S]*?)```""")
    private val testHeaderRegex = Regex(
        """^(?:тест|квест|test|quest|работа)\s*№?\s*(\d{1,3})(?:\s*[:.\-–—].*)?$""",
        RegexOption.IGNORE_CASE
    )
    private val taskNumStartRegex = Regex(
        """^\s*(?:[-*•]\s*)?(?:(?:задание|вопрос|task|№)\s*)?#?\s*(\d{1,3})\s*[).:\-–\]]\s*(.+?)\s*$""",
        RegexOption.IGNORE_CASE
    )

    internal fun extractCodeBlockOrRaw(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val blocks = codeBlockRegex.findAll(trimmed)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .toList()
        if (blocks.isEmpty()) return trimmed
        return blocks.lastOrNull { blk ->
            blk.lines().any { line ->
                val cleanHdr = line.trim()
                    .replace(Regex("""^[=\-#*\[\]\s]+"""), "")
                    .replace(Regex("""[=\-#*\[\]:\s]+$"""), "")
                    .trim()
                testHeaderRegex.containsMatchIn(cleanHdr) || taskNumStartRegex.containsMatchIn(line.trim())
            }
        } ?: trimmed
    }

    fun buildMultiQuestAiPrompt(
        entries: List<QuestPackEntry>,
        collageCellGroups: List<List<String>>,
        originalImagesCount: Int
    ): String = buildString {
        appendLine("Реши задания из НЕСКОЛЬКИХ тестов (ЦДЗ) ниже максимально точно.")
        appendLine("СТРОГИЙ ФОРМАТ (ТОЛЬКО СКРИПТ-БЛОК): НИКАКОГО текста, рассуждений или пояснений до и после блока — выведи ТОЛЬКО один моноширинный блок кода ```text ... ```.")
        appendLine()
        appendLine("Список тестов (${entries.size} шт.):")
        entries.forEachIndexed { idx, entry ->
            appendLine("- Тест ${idx + 1}: ${entry.title} (заданий: ${entry.taskCount})")
        }
        if (collageCellGroups.isNotEmpty()) {
            appendLine()
            appendLine("Приложенные 2×2 коллажи с фото (по ячейкам, ТN:K = Тест N, Задание K):")
            collageCellGroups.forEachIndexed { cIdx, cells ->
                appendLine("- Коллаж ${cIdx + 1}: ${cells.joinToString(", ")}")
            }
        } else if (originalImagesCount > 0) {
            appendLine("Изображений приложено: $originalImagesCount шт.")
        }
        appendLine()
        appendLine("ПРАВИЛА ВНУТРИ БЛОКА ```text ... ```:")
        appendLine("- Разделяй тесты строго заголовками `=== Тест 1 ===`, `=== Тест 2 ===` и т.д.")
        appendLine("- Под каждым тестом нумеруй с `1)`: `номер) ответ` — без **, без $, без пояснений.")
        appendLine("- выбор: `1) a` или `1) a, c` | сопоставление / хронология: `2) 1-b, 2-a`")
        appendLine("- пропуски / выпадающие списки / таблица: через `;` (`3) Москва; 1917`) | порядок: `4) b, a, c` | группы: `5) Группа1: п1, п2; Группа2: п3`")
        appendLine()
        appendLine("Пример ответа (весь ответ целиком):")
        appendLine("```text")
        entries.forEachIndexed { idx, _ ->
            appendLine("=== Тест ${idx + 1} ===")
            appendLine("1) a")
            appendLine("2) слово1; слово2")
            if (idx < entries.lastIndex) appendLine()
        }
        appendLine("```")
        entries.forEachIndexed { idx, entry ->
            appendLine()
            appendLine("==================================================")
            appendLine("=== ТЕСТ ${idx + 1}: ${entry.title} ===")
            appendLine("==================================================")
            appendLine(entry.formattedTasksText.trim())
        }
    }.trim()

    /**
     * Splits combined answers (separated by `=== Тест K ===`, quest titles, or task number resets)
     * into a map of `workId -> per-test answers text`.
     */
    fun splitMultiTestAnswers(rawText: String, entries: List<QuestPackEntry>): Map<String, String> {
        if (entries.isEmpty()) return emptyMap()
        val working = extractCodeBlockOrRaw(rawText)
        if (working.isBlank()) return emptyMap()

        val resultBuckets = LinkedHashMap<String, MutableList<String>>()
        var currentEntry: QuestPackEntry? = null
        var sawAnyHeader = false

        for (rawLine in working.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                currentEntry?.let { entry ->
                    resultBuckets.getOrPut(entry.workId) { mutableListOf() }.add("")
                }
                continue
            }

            val strippedHeader = trimmed
                .replace(Regex("""^[=\-#*\[\]\s]+"""), "")
                .replace(Regex("""[=\-#*\[\]:\s]+$"""), "")
                .trim()

            val numMatch = testHeaderRegex.matchEntire(strippedHeader)
            if (numMatch != null) {
                val idx = (numMatch.groupValues[1].toIntOrNull() ?: 0) - 1
                currentEntry = entries.getOrNull(idx)
                sawAnyHeader = true
                continue
            }

            if (strippedHeader.length >= 4 && !taskNumStartRegex.containsMatchIn(trimmed)) {
                val titleMatched = entries.firstOrNull { entry ->
                    val t = entry.title.trim()
                    t.isNotBlank() && (
                        strippedHeader.equals(t, ignoreCase = true) ||
                            strippedHeader.contains(t, ignoreCase = true) ||
                            (strippedHeader.length >= 6 && t.contains(strippedHeader, ignoreCase = true))
                        )
                }
                if (titleMatched != null) {
                    currentEntry = titleMatched
                    sawAnyHeader = true
                    continue
                }
            }

            currentEntry?.let { entry ->
                resultBuckets.getOrPut(entry.workId) { mutableListOf() }.add(trimmed)
            }
        }

        if (sawAnyHeader && resultBuckets.values.any { lines -> lines.any { it.isNotBlank() } }) {
            return resultBuckets.mapValues { (_, lines) ->
                lines.joinToString("\n").trim()
            }.filterValues { it.isNotBlank() }
        }

        if (entries.size == 1) {
            return mapOf(entries.first().workId to working.trim())
        }

        // Fallback: split automatically whenever task numbering resets (e.g. 1), 2), 1), 2))
        val seqBuckets = LinkedHashMap<String, MutableList<String>>()
        var seqIdx = 0
        var lastTaskNum = 0
        for (rawLine in working.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val m = taskNumStartRegex.matchEntire(trimmed)
            if (m != null) {
                val n = m.groupValues[1].toIntOrNull() ?: 0
                if (n == 1 && lastTaskNum > 0 && seqIdx + 1 < entries.size) {
                    seqIdx++
                }
                lastTaskNum = n
            }
            val entry = entries[seqIdx.coerceIn(0, entries.lastIndex)]
            seqBuckets.getOrPut(entry.workId) { mutableListOf() }.add(trimmed)
        }
        return seqBuckets.mapValues { (_, lines) ->
            lines.joinToString("\n").trim()
        }.filterValues { it.isNotBlank() }
    }

    fun buildAndSaveMultiQuestCollagePackage(
        context: Context,
        entries: List<QuestPackEntry>
    ): Result<CdzSavedPackageResult> {
        if (entries.isEmpty()) {
            return Result.failure(IllegalArgumentException("Пакет заданий пуст — сначала выберите и соберите тесты"))
        }
        val stamp = System.currentTimeMillis()
        CdzCollageAndPackageHelper.cleanupLegacyLooseOriginals(context)

        val collageInputs = mutableListOf<CdzCollageImageInput>()
        entries.forEachIndexed { eIdx, entry ->
            entry.images.forEach { img ->
                if (CdzCollageAndPackageHelper.isUsableRasterImage(img.bytes)) {
                    val labeledTasks = if (img.taskNumbers.isNotEmpty()) {
                        img.taskNumbers.map { "Т${eIdx + 1}:$it" }
                    } else {
                        listOf("Т${eIdx + 1}")
                    }
                    val resolvedOptionLabel = img.optionLabel?.trim()?.takeIf { it.isNotBlank() }
                        ?: CdzCollageAndPackageHelper.inferOptionLabelFromTag(img.tag)
                    collageInputs += CdzCollageImageInput(
                        bytes = img.bytes,
                        fileName = img.fileName,
                        tag = "Т${eIdx + 1} ${img.tag}",
                        taskNumbers = labeledTasks,
                        optionLabel = resolvedOptionLabel
                    )
                }
            }
        }

        val originalsZipName = if (collageInputs.isNotEmpty()) {
            CdzCollageAndPackageHelper.saveOriginalsZipToDownloads(
                context = context,
                fileName = "quests_originals_$stamp.zip",
                items = collageInputs
            )
        } else null

        val allCellLabels = CdzCollageAndPackageHelper.buildCellLabels(collageInputs)
        val groups = CdzCollageAndPackageHelper.chunkIntoCollageGroups(collageInputs, maxPerCollage = 4)
        val collageCellGroups = mutableListOf<List<String>>()
        val collageNames = mutableListOf<String>()
        var collageSaved = 0
        var globalOffset = 0

        groups.forEachIndexed { gIdx, group ->
            val groupLabels = allCellLabels.subList(
                globalOffset,
                (globalOffset + group.size).coerceAtMost(allCellLabels.size)
            )
            val generated = CdzCollageAndPackageHelper.renderPhotoCollage(
                group = group,
                startGlobalIndex = globalOffset,
                collageIndex = gIdx + 1,
                totalCollages = groups.size,
                stamp = stamp,
                precomputedLabels = groupLabels
            ) ?: return@forEachIndexed
            globalOffset += group.size
            collageCellGroups += generated.cellLabels
            try {
                val pngOut = ByteArrayOutputStream()
                generated.bitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOut)
                val savedUri = CdzCollageAndPackageHelper.saveCollageToGallery(
                    context = context,
                    bytes = pngOut.toByteArray(),
                    fileName = generated.fileName,
                    mimeType = "image/png"
                )
                if (savedUri != null) {
                    collageSaved++
                    collageNames += generated.fileName
                }
            } finally {
                generated.bitmap.recycle()
            }
        }

        val promptText = buildMultiQuestAiPrompt(
            entries = entries,
            collageCellGroups = collageCellGroups,
            originalImagesCount = collageInputs.size
        )
        val txtContent = CdzCollageAndPackageHelper.buildTxtFileContent(
            title = "Задания за звезды (${entries.size} тестов)",
            promptText = promptText
        )
        val txtName = CdzCollageAndPackageHelper.saveTasksTextFileToDownloads(
            context = context,
            fileName = "quests_pack_$stamp.txt",
            content = txtContent
        )

        return Result.success(
            CdzSavedPackageResult(
                taskCount = entries.sumOf { it.taskCount },
                originalSavedCount = collageInputs.size,
                collageSavedCount = collageSaved,
                collageNames = collageNames,
                originalsZipName = originalsZipName,
                txtFileName = txtName,
                promptText = promptText
            )
        )
    }

    /**
     * Collects deduplicated image references from native REST [CdzTask] questions,
     * options, inline gaps, and grid cells, tracking which task numbers reference each image.
     */
    fun collectTaskImages(tasks: List<CdzTask>): QuestTaskImageExtraction {
        val byUrl = LinkedHashMap<String, MutableImageEntry>()
        val tagsByTask = LinkedHashMap<Int, MutableList<String>>()

        fun addImage(taskNumber: Int, rawUrl: String, tag: String, optionLabel: String? = null) {
            if (rawUrl.isBlank()) return
            val fullUrl = cdzAbsoluteUrl(rawUrl)
            if (fullUrl.isBlank()) return
            val cleanTag = cleanQuestNoise(tag).ifBlank { "Задание $taskNumber: фото" }
            val taskTags = tagsByTask.getOrPut(taskNumber) { mutableListOf() }
            if (cleanTag !in taskTags) {
                taskTags.add(cleanTag)
            }
            val existing = byUrl[fullUrl]
            val numStr = taskNumber.toString()
            if (existing == null) {
                byUrl[fullUrl] = MutableImageEntry(
                    tag = cleanTag,
                    taskNumbers = mutableListOf(numStr),
                    optionLabel = optionLabel?.trim()?.takeIf { it.isNotBlank() }
                )
            } else {
                if (numStr !in existing.taskNumbers) {
                    existing.taskNumbers.add(numStr)
                }
                if (existing.optionLabel == null && !optionLabel.isNullOrBlank()) {
                    existing.optionLabel = optionLabel.trim()
                }
            }
        }

        tasks.forEachIndexed { idx, task ->
            val taskNumber = idx + 1
            val stemImages = mutableListOf<Pair<String, String>>()
            val collectStem: (Int, String, String) -> Unit = { _, rawUrl, desc ->
                if (rawUrl.isNotBlank()) stemImages += rawUrl to desc
            }
            for (bIdx in 0 until task.question.length()) {
                val block = task.question.optJSONObject(bIdx) ?: continue
                collectImagesFromBlock(block, taskNumber, collectStem)
            }

            val optionImages = mutableListOf<Triple<String, String, String?>>()
            fun queueOptionImage(rawUrl: String, tag: String, optLabel: String?) {
                if (rawUrl.isBlank()) return
                optionImages += Triple(rawUrl, tag, optLabel)
            }

            val parsedOptions = parseOptions(task.answer)
            when {
                task.type == "answer/match" ||
                    task.type == "answer/match/timeline" ||
                    task.type == "answer/match/rebus" -> {
                    val (left, right) = splitMatchOptions(task.answer, parsedOptions)
                    left.forEachIndexed { lIdx, opt ->
                        if (opt.imageUrl.isNotBlank()) {
                            val optLbl = (lIdx + 1).toString()
                            val labelPart = cleanQuestNoise(opt.description).ifBlank {
                                cleanQuestNoise(opt.text).ifBlank { "Вариант $optLbl" }
                            }
                            queueOptionImage(opt.imageUrl, "Задание $taskNumber, вариант $optLbl: $labelPart", optLbl)
                        }
                    }
                    right.forEachIndexed { rIdx, opt ->
                        if (opt.imageUrl.isNotBlank()) {
                            val optLbl = formatOptionLabel(rIdx)
                            val labelPart = cleanQuestNoise(opt.description).ifBlank {
                                cleanQuestNoise(opt.text).ifBlank { "Вариант $optLbl" }
                            }
                            queueOptionImage(opt.imageUrl, "Задание $taskNumber, вариант $optLbl: $labelPart", optLbl)
                        }
                    }
                }
                task.type == "answer/groups" -> {
                    val groups = parsedOptions.filter { it.isGroup }
                    val items = parsedOptions.filterNot { it.isGroup }
                    groups.forEachIndexed { gIdx, opt ->
                        if (opt.imageUrl.isNotBlank()) {
                            val optLbl = (gIdx + 1).toString()
                            val labelPart = cleanQuestNoise(opt.description).ifBlank {
                                cleanQuestNoise(opt.text).ifBlank { "Группа $optLbl" }
                            }
                            queueOptionImage(opt.imageUrl, "Задание $taskNumber, вариант $optLbl: $labelPart", optLbl)
                        }
                    }
                    items.forEachIndexed { eIdx, opt ->
                        if (opt.imageUrl.isNotBlank()) {
                            val optLbl = formatOptionLabel(eIdx)
                            val labelPart = cleanQuestNoise(opt.description).ifBlank {
                                cleanQuestNoise(opt.text).ifBlank { "Вариант $optLbl" }
                            }
                            queueOptionImage(opt.imageUrl, "Задание $taskNumber, вариант $optLbl: $labelPart", optLbl)
                        }
                    }
                }
                task.type == "answer/order/multiple" -> {
                    parseOrderMultiple(task.answer).forEach { group ->
                        group.options.forEachIndexed { oIdx, opt ->
                            if (opt.imageUrl.isNotBlank()) {
                                val optLbl = formatOptionLabel(oIdx)
                                val labelPart = cleanQuestNoise(opt.description).ifBlank {
                                    cleanQuestNoise(opt.text).ifBlank { "Вариант $optLbl" }
                                }
                                queueOptionImage(opt.imageUrl, "Задание $taskNumber, вариант $optLbl: $labelPart", optLbl)
                            }
                        }
                    }
                }
                else -> {
                    parsedOptions.forEachIndexed { oIdx, opt ->
                        if (opt.imageUrl.isNotBlank()) {
                            val optLbl = formatOptionLabel(oIdx)
                            val labelPart = cleanQuestNoise(opt.description).ifBlank {
                                cleanQuestNoise(opt.text).ifBlank { "Вариант $optLbl" }
                            }
                            queueOptionImage(opt.imageUrl, "Задание $taskNumber, вариант $optLbl: $labelPart", optLbl)
                        }
                    }
                }
            }

            if (isInlineChoice(task.type)) {
                parseInlineChoices(task.answer).forEachIndexed { gIdx, choice ->
                    choice.options.forEachIndexed { oIdx, opt ->
                        if (opt.imageUrl.isNotBlank()) {
                            val optLbl = formatOptionLabel(oIdx)
                            val labelPart = cleanQuestNoise(opt.description).ifBlank {
                                cleanQuestNoise(opt.text).ifBlank { optLbl }
                            }
                            queueOptionImage(
                                opt.imageUrl,
                                "Задание $taskNumber, пропуск ${gIdx + 1}, вариант $optLbl: $labelPart",
                                optLbl
                            )
                        }
                    }
                }
            }

            parseGrid(task.answer)?.let { grid ->
                grid.rows.forEach { r ->
                    grid.columns.forEach { c ->
                        val cell = grid.cell(r, c) ?: return@forEach
                        if (cell.imageUrl.isNotBlank()) {
                            val desc = cleanQuestNoise(cell.imageDescription).ifBlank { "Ячейка $r,$c" }
                            queueOptionImage(cell.imageUrl, "Задание $taskNumber ($r,$c): $desc", "$r,$c")
                        }
                        cell.options.forEachIndexed { oIdx, opt ->
                            if (opt.imageUrl.isNotBlank()) {
                                val optLbl = formatOptionLabel(oIdx)
                                val desc = cleanQuestNoise(opt.description).ifBlank {
                                    cleanQuestNoise(opt.text).ifBlank { optLbl }
                                }
                                queueOptionImage(
                                    opt.imageUrl,
                                    "Задание $taskNumber ($r,$c), вариант $optLbl: $desc",
                                    optLbl
                                )
                            }
                        }
                    }
                }
            }

            val hasOptionImages = optionImages.isNotEmpty()
            stemImages.forEach { (rawUrl, rawTag) ->
                if (hasOptionImages) {
                    val desc = rawTag.substringAfter(':', rawTag).trim().ifBlank { "Фото к заданию $taskNumber" }
                    addImage(taskNumber, rawUrl, "Задание $taskNumber, условие: $desc", "условие")
                } else {
                    addImage(taskNumber, rawUrl, rawTag, null)
                }
            }
            optionImages.forEach { (rawUrl, tag, optLabel) ->
                addImage(taskNumber, rawUrl, tag, optLabel)
            }
        }

        val refs = byUrl.map { (url, data) ->
            QuestTaskImageRef(
                url = url,
                tag = data.tag,
                taskNumbers = data.taskNumbers.toList(),
                optionLabel = data.optionLabel
            )
        }
        return QuestTaskImageExtraction(
            images = refs,
            imageTagsByTask = tagsByTask
        )
    }

    /**
     * Formats native REST [CdzTask] items into the structured prompt format consumed by
     * [buildMultiQuestAiPrompt] and [CdzCollageAndPackageHelper].
     */
    fun formatTasksForQuestPack(
        title: String,
        tasks: List<CdzTask>,
        imageTagsByTask: Map<Int, List<String>> = emptyMap(),
        failedImageLinks: List<Pair<String, String>> = emptyList()
    ): String {
        val cleanTitle = cleanQuestNoise(title)
        val sb = StringBuilder()
        if (cleanTitle.isNotBlank()) {
            sb.appendLine("Задания ЦДЗ: $cleanTitle")
        } else {
            sb.appendLine("Задания ЦДЗ")
        }

        tasks.forEachIndexed { idx, task ->
            val taskNum = idx + 1
            val typeLabel = humanizeQuestAnswerType(task.type)
            sb.appendLine()
            sb.appendLine("--- Задание $taskNum [$typeLabel] ---")

            val questionText = cleanQuestNoise(extractQuestionText(task))
            if (questionText.isNotBlank()) {
                sb.appendLine("Условие:")
                sb.appendLine(questionText)
            }

            val imgTags = imageTagsByTask[taskNum].orEmpty()
            if (imgTags.isNotEmpty()) {
                sb.appendLine("Изображения: ${imgTags.joinToString(", ")}")
            }

            val parsedOptions = parseOptions(task.answer)
            when {
                task.type == "answer/match" ||
                    task.type == "answer/match/timeline" ||
                    task.type == "answer/match/rebus" -> {
                    val (left, right) = splitMatchOptions(task.answer, parsedOptions)
                    if (left.isNotEmpty()) {
                        sb.appendLine("Левая часть:")
                        left.forEachIndexed { lIdx, opt ->
                            sb.appendLine("${lIdx + 1}) ${formatOptionDesc(opt)}")
                        }
                    }
                    if (right.isNotEmpty()) {
                        sb.appendLine("Правая часть:")
                        right.forEachIndexed { rIdx, opt ->
                            sb.appendLine("${formatOptionLabel(rIdx)}) ${formatOptionDesc(opt)}")
                        }
                    }
                }
                task.type == "answer/groups" -> {
                    val groups = parsedOptions.filter { it.isGroup }
                    val items = parsedOptions.filterNot { it.isGroup }
                    if (groups.isNotEmpty()) {
                        sb.appendLine("Группы / категории:")
                        groups.forEachIndexed { gIdx, opt ->
                            sb.appendLine("${gIdx + 1}) ${formatOptionDesc(opt)}")
                        }
                    }
                    if (items.isNotEmpty()) {
                        sb.appendLine("Элементы для распределения:")
                        items.forEachIndexed { eIdx, opt ->
                            sb.appendLine("${formatOptionLabel(eIdx)}) ${formatOptionDesc(opt)}")
                        }
                    }
                }
                isInlineChoice(task.type) -> {
                    val gaps = parseInlineChoices(task.answer)
                    if (gaps.isNotEmpty()) {
                        sb.appendLine("Позиции / пропуски:")
                        gaps.forEachIndexed { gIdx, choice ->
                            val optsLine = choice.options.mapIndexed { oIdx, opt ->
                                "${formatOptionLabel(oIdx)}) ${formatOptionDesc(opt)}"
                            }.joinToString(" | ")
                            sb.appendLine("  Пропуск ${gIdx + 1}: $optsLine")
                        }
                    }
                }
                isGapTextInput(task.type) -> {
                    val gaps = parseGapTextInputs(task.answer)
                    if (gaps.isNotEmpty()) {
                        sb.appendLine("Позиции / пропуски:")
                        gaps.forEachIndexed { gIdx, _ ->
                            sb.appendLine("  Пропуск ${gIdx + 1}: [текстовый ввод]")
                        }
                    }
                }
                task.type == "answer/order/multiple" -> {
                    val groups = parseOrderMultiple(task.answer)
                    if (groups.isNotEmpty()) {
                        sb.appendLine("Группы для упорядочивания:")
                        groups.forEachIndexed { gIdx, group ->
                            sb.appendLine("  Группа ${gIdx + 1}:")
                            group.options.forEachIndexed { oIdx, opt ->
                                sb.appendLine("  ${formatOptionLabel(oIdx)}) ${formatOptionDesc(opt)}")
                            }
                        }
                    }
                }
                task.type == "answer/table" -> {
                    parseTable(task.answer)?.let { table ->
                        sb.appendLine("Таблица ответа:")
                        for (r in 0 until table.rows) {
                            val rowCells = (0 until table.columns).map { c ->
                                if (table.isInput(r, c)) {
                                    "[Ввод ${r + 1}:${c + 1}]"
                                } else {
                                    cleanQuestNoise(toAsciiMathScripts(table.value(r, c))).ifBlank { "-" }
                                }
                            }
                            sb.appendLine("  | ${rowCells.joinToString(" | ")} |")
                        }
                    }
                }
                task.type == "answer/grid" -> {
                    parseGrid(task.answer)?.let { grid ->
                        sb.appendLine("Таблица ответа:")
                        val cellOptionHints = mutableListOf<String>()
                        grid.rows.forEach { r ->
                            val rowCells = grid.columns.map { c ->
                                val cell = grid.cell(r, c)
                                when {
                                    cell == null -> "-"
                                    cell.input -> {
                                        if (cell.options.isNotEmpty()) {
                                            val optsLine = cell.options.mapIndexed { oIdx, opt ->
                                                "${formatOptionLabel(oIdx)}) ${formatOptionDesc(opt)}"
                                            }.joinToString(" | ")
                                            cellOptionHints += "  Ячейка [$r:$c]: $optsLine"
                                            "[Выбор в [$r:$c]]"
                                        } else {
                                            "[Ввод [$r:$c]]"
                                        }
                                    }
                                    cell.imageUrl.isNotBlank() && cell.text.isBlank() -> "[Фото $r,$c]"
                                    else -> cleanQuestNoise(toAsciiMathScripts(cell.text)).ifBlank { "-" }
                                }
                            }
                            sb.appendLine("  | ${rowCells.joinToString(" | ")} |")
                        }
                        if (cellOptionHints.isNotEmpty()) {
                            sb.appendLine("Варианты для ячеек:")
                            cellOptionHints.forEach { sb.appendLine(it) }
                        }
                    }
                }
                parsedOptions.isNotEmpty() -> {
                    sb.appendLine("Варианты ответа:")
                    parsedOptions.forEachIndexed { oIdx, opt ->
                        sb.appendLine("${formatOptionLabel(oIdx)}) ${formatOptionDesc(opt)}")
                    }
                }
            }
        }

        if (failedImageLinks.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Ссылки на изображения (не удалось скачать):")
            failedImageLinks.forEach { (tag, url) ->
                sb.appendLine("- $tag: $url")
            }
        }

        return sb.toString().trim()
    }

    private data class MutableImageEntry(
        val tag: String,
        val taskNumbers: MutableList<String>,
        var optionLabel: String? = null
    )

    private fun collectImagesFromBlock(
        block: JSONObject,
        taskNumber: Int,
        addImage: (Int, String, String) -> Unit
    ) {
        if (cdzAtomicMediaType(block) == "image" || block.optString("type") == "content/image") {
            val imgUrl = block.optString("relative_url")
                .ifBlank { block.optString("file_url") }
                .ifBlank { block.optString("url") }
                .ifBlank { block.optString("preview_url") }
            val desc = block.optString("description").trim().ifBlank { "Фото к заданию $taskNumber" }
            addImage(taskNumber, imgUrl, "Задание $taskNumber: $desc")
        }
        val content = block.optJSONArray("content")
        if (content != null) {
            for (pIdx in 0 until content.length()) {
                val part = content.optJSONObject(pIdx) ?: continue
                collectImagesFromBlock(part, taskNumber, addImage)
            }
        }
        block.optJSONObject("table")?.optJSONObject("cells")?.let { cells ->
            collectImagesFromJson(cells, taskNumber, addImage)
        }
    }

    private fun collectImagesFromJson(
        node: Any?,
        taskNumber: Int,
        addImage: (Int, String, String) -> Unit
    ) {
        when (node) {
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectImagesFromJson(node.opt(i), taskNumber, addImage)
                }
            }
            is JSONObject -> {
                if (cdzAtomicMediaType(node) == "image" || node.optString("type") == "content/image") {
                    val imgUrl = node.optString("relative_url")
                        .ifBlank { node.optString("file_url") }
                        .ifBlank { node.optString("url") }
                        .ifBlank { node.optString("preview_url") }
                    val desc = node.optString("description").trim().ifBlank { "Фото в таблице $taskNumber" }
                    addImage(taskNumber, imgUrl, "Задание $taskNumber: $desc")
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    collectImagesFromJson(node.opt(keys.next()), taskNumber, addImage)
                }
            }
        }
    }

    private fun splitMatchOptions(
        answer: JSONObject,
        parsedOptions: List<CdzOption>
    ): Pair<List<CdzOption>, List<CdzOption>> {
        val left = parsedOptions.filter { it.source }
        if (left.isNotEmpty()) {
            return left to parsedOptions.filterNot { it.source }
        }
        val rawOptions = answer.optJSONArray("options") ?: return emptyList<CdzOption>() to parsedOptions
        val sourceIds = linkedSetOf<String>()
        for (i in 0 until rawOptions.length()) {
            val raw = rawOptions.optJSONObject(i) ?: continue
            val t = raw.optString("type")
            if (t == "option_type/match/source" || t == "option_type/match/timeline/date") {
                raw.optString("id").trim().takeIf { it.isNotBlank() }?.let(sourceIds::add)
            }
        }
        if (sourceIds.isEmpty()) return emptyList<CdzOption>() to parsedOptions
        return parsedOptions.filter { it.id in sourceIds } to parsedOptions.filterNot { it.id in sourceIds }
    }

    private fun extractQuestionText(task: CdzTask): String {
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

    private fun extractBlockTextParts(
        block: JSONObject,
        blockChoices: List<CdzGapInput>,
        gapNumbers: Map<String, Int>,
        out: MutableList<String>
    ) {
        val type = block.optString("type").trim()
        val atomic = block.optString("atomic_type").trim()
        val mediaType = cdzAtomicMediaType(block)
        if (type == "content/atomic" || mediaType.isNotBlank()) {
            if (mediaType == "video") {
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
                val formatted = formatQuestionTable(tbl)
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
        gapNumbers: Map<String, Int>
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

    private fun formatQuestionTable(table: JSONObject): String {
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

    private fun formatOptionLabel(index: Int): String {
        if (index < 26) return ('a' + index).toString()
        val first = ('a' + (index / 26) - 1)
        val second = ('a' + (index % 26))
        return "$first$second"
    }

    private fun formatOptionDesc(opt: CdzOption): String {
        val l = cleanQuestNoise(toAsciiMathScripts(opt.text))
        val d = cleanQuestNoise(toAsciiMathScripts(opt.description))
        return when {
            l.isNotBlank() && opt.imageUrl.isNotBlank() ->
                "$l [Фото${if (d.isNotBlank()) ": $d" else ""}]"
            l.isNotBlank() -> l
            d.isNotBlank() -> "[Фото: $d]"
            opt.imageUrl.isNotBlank() -> "[Фото]"
            opt.video != null -> "[Видео]"
            else -> "(пусто)"
        }
    }

    private fun humanizeQuestAnswerType(rawType: String): String = when (rawType) {
        "answer/single" -> "Выбор одного варианта"
        "answer/multiple" -> "Выбор нескольких вариантов"
        "answer/number" -> "Числовой ответ"
        "answer/number/interval" -> "Числовой интервал"
        "answer/string" -> "Краткий текстовый ответ"
        "answer/string/multiple" -> "Несколько текстовых ответов"
        "answer/free" -> "Свободный развёрнутый ответ"
        "answer/order" -> "Установление порядка"
        "answer/order/multiple" -> "Упорядочивание по группам"
        "answer/groups" -> "Распределение по группам"
        "answer/match" -> "Сопоставление (пары)"
        "answer/match/timeline" -> "Хронология / сопоставление дат"
        "answer/match/rebus" -> "Ребус / сопоставление"
        "answer/table" -> "Заполнение таблицы"
        "answer/grid" -> "Сетка / таблица"
        "answer/inline/choice/single" -> "Выбор в тексте (выпадающие списки)"
        "answer/gap/match/text" -> "Заполнение пропусков из списка"
        "answer/gap/text/input" -> "Ввод ответа в пропуски текста"
        "answer/color/match" -> "Цветовое выделение текста"
        "answer/gap/match/text/image" -> "Сопоставление текста и изображения"
        "answer/text/line_highlighting/match" -> "Выделение фрагментов текста"
        "answer/gap/match/background/image" -> "Метки на изображении"
        "answer/gap/match/background/image/selection" -> "Выбор областей на изображении"
        else -> rawType.ifBlank { "Задание" }
    }

    private fun cleanQuestNoise(raw: String): String {
        if (raw.isBlank()) return ""
        return raw.replace('\u00A0', ' ')
            .replace(Regex("(?iu)\\b(?:no_?limits|nolimits)\\b"), "")
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex(" ?\\n ?"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private val unicodeSuperscriptToAscii = mapOf(
        '⁰' to '0', '¹' to '1', '²' to '2', '³' to '3', '⁴' to '4',
        '⁵' to '5', '⁶' to '6', '⁷' to '7', '⁸' to '8', '⁹' to '9',
        '⁺' to '+', '⁻' to '-', '⁼' to '=', '⁽' to '(', '⁾' to ')',
        'ᵃ' to 'a', 'ᵇ' to 'b', 'ᶜ' to 'c', 'ᵈ' to 'd', 'ᵉ' to 'e',
        'ᶠ' to 'f', 'ᵍ' to 'g', 'ʰ' to 'h', 'ⁱ' to 'i', 'ʲ' to 'j',
        'ᵏ' to 'k', 'ˡ' to 'l', 'ᵐ' to 'm', 'ⁿ' to 'n', 'ᵒ' to 'o',
        'ᵖ' to 'p', 'ʳ' to 'r', 'ˢ' to 's', 'ᵗ' to 't', 'ᵘ' to 'u',
        'ᵛ' to 'v', 'ʷ' to 'w', 'ˣ' to 'x', 'ʸ' to 'y', 'ᶻ' to 'z'
    )

    private val unicodeSubscriptToAscii = mapOf(
        '₀' to '0', '₁' to '1', '₂' to '2', '₃' to '3', '₄' to '4',
        '₅' to '5', '₆' to '6', '₇' to '7', '₈' to '8', '₉' to '9',
        '₊' to '+', '₋' to '-', '₌' to '=', '₍' to '(', '₎' to ')',
        'ₐ' to 'a', 'ₑ' to 'e', 'ₕ' to 'h', 'ᵢ' to 'i', 'ⱼ' to 'j',
        'ₖ' to 'k', 'ₗ' to 'l', 'ₘ' to 'm', 'ₙ' to 'n', 'ₒ' to 'o',
        'ₚ' to 'p', 'ᵣ' to 'r', 'ₛ' to 's', 'ₜ' to 't', 'ᵤ' to 'u',
        'ᵥ' to 'v', 'ₓ' to 'x'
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
}

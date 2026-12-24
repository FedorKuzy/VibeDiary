package ru.mesh.expressive.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.theme.ScoreGreen
import ru.mesh.expressive.ui.theme.ScoreGreenContainer

data class CdzNativeOptionUi(
    val label: String,
    val text: String,
    val imageTag: String = ""
)

data class CdzNativeGapUi(
    val positionIndex: Int,
    val options: List<CdzNativeOptionUi>
)

data class CdzNativeGroupsUi(
    val categories: List<CdzNativeOptionUi> = emptyList(),
    val items: List<CdzNativeOptionUi> = emptyList()
)

data class CdzNativeOrderGroupUi(
    val title: String,
    val options: List<CdzNativeOptionUi> = emptyList()
)

data class CdzNativeTableCellOptionUi(
    val cell: String,
    val options: List<CdzNativeOptionUi> = emptyList()
)

data class CdzNativeTableUi(
    val rows: List<List<String>> = emptyList(),
    val cellOptions: List<CdzNativeTableCellOptionUi> = emptyList(),
    val markdown: String = ""
)

data class CdzNativeTaskUi(
    val number: String,
    val groupTitle: String,
    val answerType: String,
    val typeLabel: String,
    val questionText: String,
    val options: List<CdzNativeOptionUi> = emptyList(),
    val matchingLeft: List<CdzNativeOptionUi> = emptyList(),
    val matchingRight: List<CdzNativeOptionUi> = emptyList(),
    val gaps: List<CdzNativeGapUi> = emptyList(),
    val groupsData: CdzNativeGroupsUi? = null,
    val orderGroups: List<CdzNativeOrderGroupUi> = emptyList(),
    val tableData: CdzNativeTableUi? = null,
    val imageGaps: List<String> = emptyList(),
    val inputRule: String = "",
    val imageTags: List<String> = emptyList(),
    val promptForAi: String = ""
)

enum class CdzNativeFilter(val title: String) {
    ALL("Все"),
    UNANSWERED("Неотвеченные"),
    ANSWERED("Отвеченные")
}

private fun JsonObject.nStr(key: String): String {
    val el = get(key) ?: return ""
    return if (el.isJsonNull) "" else runCatching { el.asString }.getOrDefault("")
}

private fun JsonObject.nArr(key: String) =
    get(key)?.takeIf { it.isJsonArray }?.asJsonArray

private fun JsonObject.nObj(key: String) =
    get(key)?.takeIf { it.isJsonObject }?.asJsonObject

private val inlineImgFilenameRegex = Regex("""\[Изображение\s+(\d+)\s*:[^\]]*\]""", RegexOption.IGNORE_CASE)
private val gapTokenRegex = Regex("""\[Пропуск\s+(\d+)(?:[^\]]*)\]""", RegexOption.IGNORE_CASE)

internal fun cleanDisplayCdzText(raw: String): String {
    val cleaned = cleanCdzPromptNoise(raw)
    if (cleaned.isBlank()) return ""
    return cleaned
        .replace(inlineImgFilenameRegex) { m -> "[Изображение ${m.groupValues[1]}]" }
        .trim()
}

internal fun extractGapNumbersFromText(text: String): List<Int> {
    val explicit = gapTokenRegex.findAll(text)
        .mapNotNull { it.groupValues[1].toIntOrNull() }
        .distinct()
        .toList()
    if (explicit.isNotEmpty()) return explicit
    val underscores = Regex("""_{3,}""").findAll(text).count()
    return if (underscores > 0) (1..underscores).toList() else emptyList()
}

private fun parseNativeOptionList(arr: com.google.gson.JsonArray?): List<CdzNativeOptionUi> {
    if (arr == null || arr.size() == 0) return emptyList()
    return (0 until arr.size()).map { idx ->
        val lbl = if (idx < 26) ('a' + idx).toString() else (idx + 1).toString()
        val el: JsonElement? = arr[idx]
        if (el != null && el.isJsonObject) {
            val obj = el.asJsonObject
            CdzNativeOptionUi(
                label = lbl,
                text = cleanDisplayCdzText(obj.nStr("text")),
                imageTag = obj.nStr("imageTag").trim()
            )
        } else {
            val txt = if (el == null || el.isJsonNull) "" else runCatching { el.asString }.getOrDefault("")
            CdzNativeOptionUi(label = lbl, text = cleanDisplayCdzText(txt))
        }
    }.filter { it.text.isNotBlank() || it.imageTag.isNotBlank() }
}

internal fun parseNativeCdzTasksFromPayload(rawPayloadJson: String): List<CdzNativeTaskUi> {
    return runCatching {
        val root = JsonParser.parseString(rawPayloadJson).asJsonObject
        val tasksArr = root.nArr("tasks") ?: return emptyList()
        (0 until tasksArr.size()).mapNotNull { i ->
            val t = tasksArr[i]?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val num = t.nStr("number").trim().ifBlank { (i + 1).toString() }
            val rawGroup = cleanDisplayCdzText(t.nStr("groupTitle"))
            val cleanGroup = if (rawGroup.equals("Блок 0", ignoreCase = true)) "" else rawGroup
            val rawType = t.nStr("answerType").trim()
            val typeLabel = when (rawType) {
                "answer/single" -> "Один вариант"
                "answer/multiple" -> "Несколько вариантов"
                "answer/number", "answer/number/interval" -> "Числовой ответ"
                "answer/string", "answer/string/multiple" -> "Краткий ответ"
                "answer/free" -> "Развёрнутый ответ"
                "answer/order", "answer/order/multiple" -> "Порядок"
                "answer/match", "answer/match/timeline", "answer/match/rebus" -> "Сопоставление"
                "answer/inline/choice/single" -> "Выбор из списка"
                "answer/gap/match/text" -> "Вставка слов"
                "answer/gap/text/input" -> "Ввод в пропуски"
                "answer/groups" -> "По группам"
                "answer/table", "answer/grid" -> "Таблица"
                "answer/gap/match/background/image", "answer/gap/match/background/image/free" -> "Зоны на схеме"
                "answer/color/match", "answer/text/line_highlighting/match" -> "Выделение в тексте"
                else -> rawType.substringAfterLast('/').ifBlank { "Задание" }
            }
            val text = cleanDisplayCdzText(t.nStr("text"))
            val inputRule = cleanDisplayCdzText(t.nStr("inputRule"))
                .takeIf { it.isNotBlank() && !it.equals("nolimits", ignoreCase = true) }
                .orEmpty()
            val opts = parseNativeOptionList(t.nArr("options"))
            val matching = t.nObj("matching")
            val matchLeft = matching?.let { parseNativeOptionList(it.nArr("left")) }.orEmpty()
            val matchRight = matching?.let { parseNativeOptionList(it.nArr("right")) }.orEmpty()
            val gapsArr = t.nArr("gaps")
            val gaps = if (gapsArr != null) {
                (0 until gapsArr.size()).mapNotNull { gi ->
                    val gObj = gapsArr[gi]?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    val posIdx = runCatching { gObj.get("positionIndex")?.asInt }.getOrNull() ?: (gi + 1)
                    CdzNativeGapUi(
                        positionIndex = posIdx,
                        options = parseNativeOptionList(gObj.nArr("options"))
                    )
                }
            } else emptyList()

            val groupsObj = t.nObj("groupsData")
            val groupsData = if (groupsObj != null) {
                val cats = parseNativeOptionList(groupsObj.nArr("categories"))
                val gItems = parseNativeOptionList(groupsObj.nArr("items"))
                if (cats.isNotEmpty() || gItems.isNotEmpty()) CdzNativeGroupsUi(cats, gItems) else null
            } else null

            val orderGroupsArr = t.nArr("orderGroups")
            val orderGroups = if (orderGroupsArr != null) {
                (0 until orderGroupsArr.size()).mapNotNull { ogi ->
                    val go = orderGroupsArr[ogi]?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    CdzNativeOrderGroupUi(
                        title = cleanDisplayCdzText(go.nStr("title")).ifBlank { "Группа ${ogi + 1}" },
                        options = parseNativeOptionList(go.nArr("options"))
                    )
                }
            } else emptyList()

            val tableObj = t.nObj("tableData")
            val tableData = if (tableObj != null) {
                val rows = tableObj.nArr("rows")?.mapNotNull { rEl ->
                    if (!rEl.isJsonArray) null else rEl.asJsonArray.map { cEl ->
                        if (cEl.isJsonNull) "" else cleanDisplayCdzText(runCatching { cEl.asString }.getOrDefault(""))
                    }
                }.orEmpty()
                val cellOpts = tableObj.nArr("cellOptions")?.mapNotNull { coEl ->
                    val coObj = coEl?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    CdzNativeTableCellOptionUi(
                        cell = coObj.nStr("cell").trim(),
                        options = parseNativeOptionList(coObj.nArr("options"))
                    )
                }.orEmpty()
                val md = cleanDisplayCdzText(tableObj.nStr("markdown"))
                if (rows.isNotEmpty() || cellOpts.isNotEmpty() || md.isNotBlank()) {
                    CdzNativeTableUi(rows = rows, cellOptions = cellOpts, markdown = md)
                } else null
            } else null

            val imageGaps = t.nArr("imageGaps")?.mapNotNull { zg ->
                when {
                    zg.isJsonObject -> cleanDisplayCdzText(zg.asJsonObject.nStr("label")).takeIf { it.isNotBlank() }
                    zg.isJsonPrimitive -> cleanDisplayCdzText(runCatching { zg.asString }.getOrDefault("")).takeIf { it.isNotBlank() }
                    else -> null
                }
            }.orEmpty()

            val imgTags = t.nArr("imageTags")?.mapNotNull { el ->
                if (el.isJsonNull) null else runCatching { el.asString }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }
            }.orEmpty()

            val promptSummary = buildString {
                if (text.isNotBlank()) appendLine(text)
                if (opts.isNotEmpty()) {
                    opts.forEach { appendLine("${it.label}) ${it.text.ifBlank { "[${it.imageTag}]" }}") }
                }
                if (matchLeft.isNotEmpty()) {
                    appendLine("Левая часть:")
                    matchLeft.forEachIndexed { idx, it -> appendLine("${idx + 1}) ${it.text.ifBlank { "[${it.imageTag}]" }}") }
                }
                if (matchRight.isNotEmpty()) {
                    appendLine("Правая часть:")
                    matchRight.forEach { appendLine("${it.label}) ${it.text.ifBlank { "[${it.imageTag}]" }}") }
                }
                if (groupsData != null) {
                    if (groupsData.categories.isNotEmpty()) {
                        appendLine("Группы: ${groupsData.categories.joinToString("; ") { it.text.ifBlank { "[${it.imageTag}]" } }}")
                    }
                    if (groupsData.items.isNotEmpty()) {
                        appendLine("Элементы: ${groupsData.items.joinToString("; ") { it.text.ifBlank { "[${it.imageTag}]" } }}")
                    }
                }
                if (orderGroups.isNotEmpty()) {
                    orderGroups.forEach { og ->
                        appendLine("${og.title}: ${og.options.joinToString(" | ") { "${it.label}) ${it.text}" }}")
                    }
                }
                if (tableData != null) {
                    if (tableData.markdown.isNotBlank()) {
                        appendLine(tableData.markdown)
                    } else if (tableData.rows.isNotEmpty()) {
                        tableData.rows.forEach { row -> appendLine(row.joinToString(" | ")) }
                    }
                    tableData.cellOptions.forEach { co ->
                        appendLine("Ячейка ${co.cell}: ${co.options.joinToString(" | ") { it.text }}")
                    }
                }
                if (gaps.isNotEmpty()) {
                    gaps.forEach { g ->
                        val gList = if (g.options.isNotEmpty()) {
                            g.options.joinToString(" | ") { "${it.label}) ${it.text}" }
                        } else {
                            "[ввод / банк слов]"
                        }
                        appendLine("Пропуск ${g.positionIndex}: $gList")
                    }
                }
                if (imageGaps.isNotEmpty()) {
                    appendLine("Зоны: ${imageGaps.joinToString(", ")}")
                }
            }.trim()

            CdzNativeTaskUi(
                number = num,
                groupTitle = cleanGroup,
                answerType = rawType,
                typeLabel = typeLabel,
                questionText = text,
                options = opts,
                matchingLeft = matchLeft,
                matchingRight = matchRight,
                gaps = gaps,
                groupsData = groupsData,
                orderGroups = orderGroups,
                tableData = tableData,
                imageGaps = imageGaps,
                inputRule = inputRule,
                imageTags = imgTags,
                promptForAi = promptSummary
            )
        }
    }.getOrDefault(emptyList())
}

internal fun decodeBitmapFromUri(context: Context, uri: Uri): ImageBitmap? {
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)?.asImageBitmap()
        }
    }.getOrNull()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CdzNativeListView(
    tasks: List<CdzNativeTaskUi>,
    imageUriByTag: Map<String, Uri>,
    draftMap: MutableMap<String, String>,
    submittedTasks: Set<String>,
    isLoading: Boolean,
    sessionManager: SessionManager,
    onRefreshTasks: () -> Unit,
    onSwitchToWebView: () -> Unit,
    onDraftUpdated: () -> Unit,
    onSubmitSingleTask: (String, List<ParsedCdzAnswer>) -> Unit,
    onSubmitAllFilled: (List<ParsedCdzAnswer>) -> Unit,
    onFinishTest: () -> Unit
) {
    val context = LocalContext.current
    var activeFilter by remember { mutableStateOf(CdzNativeFilter.ALL) }
    var zoomedImage by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }
    var showFinishConfirm by remember { mutableStateOf(false) }

    val bitmapsByTag = remember { mutableMapOf<String, ImageBitmap?>() }
    LaunchedEffect(imageUriByTag) {
        withContext(Dispatchers.IO) {
            imageUriByTag.forEach { (tag, uri) ->
                if (!bitmapsByTag.containsKey(tag)) {
                    bitmapsByTag[tag] = decodeBitmapFromUri(context, uri)
                }
            }
        }
    }

    val answeredCount = tasks.count { t ->
        t.number in submittedTasks || !draftMap[t.number].isNullOrBlank()
    }
    val visibleTasks = remember(tasks, activeFilter, submittedTasks, draftMap.toMap()) {
        when (activeFilter) {
            CdzNativeFilter.ALL -> tasks
            CdzNativeFilter.ANSWERED -> tasks.filter { it.number in submittedTasks || !draftMap[it.number].isNullOrBlank() }
            CdzNativeFilter.UNANSWERED -> tasks.filter { it.number !in submittedTasks && draftMap[it.number].isNullOrBlank() }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        if (isLoading && tasks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Переключаем ЦДЗ в системный список...",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Собираем задания, варианты ответа и изображения с открытой страницы",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (tasks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(
                        text = "Список заданий пока пуст",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Если тест ещё не начат (на экране кнопка «Начать выполнение» / «Продолжить»), нажмите её в веб-версии и затем обновите список.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(onClick = onRefreshTasks, shape = PillShape) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Обновить")
                        }
                        Button(onClick = onSwitchToWebView, shape = PillShape) {
                            Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Открыть веб-версию")
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp)
            ) {
                // Header card (Progress + Filter + Quick Web Switch)
                item(key = "native_header") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ExpressiveCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Системный список • $answeredCount из ${tasks.size}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Черновики сохраняются автоматически",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FilledTonalButton(
                                        onClick = onRefreshTasks,
                                        shape = PillShape,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = "Обновить", modifier = Modifier.size(16.dp))
                                    }
                                    OutlinedButton(
                                        onClick = onSwitchToWebView,
                                        shape = PillShape,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Text("Веб МЭШ", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }

                            LinearProgressIndicator(
                                progress = {
                                    if (tasks.isEmpty()) 0f else answeredCount.toFloat() / tasks.size.toFloat()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(PillShape)
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CdzNativeFilter.entries.forEach { f ->
                                    FilterChip(
                                        selected = activeFilter == f,
                                        onClick = { activeFilter = f },
                                        label = { Text(f.title, style = MaterialTheme.typography.labelMedium) },
                                        shape = PillShape
                                    )
                                }
                            }
                        }
                    }
                }

                items(visibleTasks, key = { "task_${it.number}" }) { task ->
                    val draftValue = draftMap[task.number].orEmpty()
                    val isSubmitted = task.number in submittedTasks
                    CdzNativeTaskCard(
                        task = task,
                        draftValue = draftValue,
                        isSubmitted = isSubmitted,
                        bitmapsByTag = bitmapsByTag,
                        imageUriByTag = imageUriByTag,
                        onOpenZoom = { tag, bmp -> zoomedImage = tag to bmp },
                        onUpdateDraft = { nextDraft ->
                            if (nextDraft.isBlank()) draftMap.remove(task.number) else draftMap[task.number] = nextDraft
                            onDraftUpdated()
                        },
                        onSubmitSingle = {
                            val parsed = CdzAnswerParser.parseAnswers("${task.number}) $draftValue")
                            if (parsed.isNotEmpty()) {
                                onSubmitSingleTask(task.number, parsed)
                            }
                        }
                    )
                }

                item(key = "native_footer_actions") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ExpressiveCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val allParsed = draftMap.entries.mapNotNull { (num, ans) ->
                                if (ans.isBlank()) null
                                else CdzAnswerParser.parseAnswers("$num) $ans").firstOrNull()
                            }.sortedBy { it.taskNumber.toIntOrNull() ?: Int.MAX_VALUE }

                            Button(
                                onClick = { if (allParsed.isNotEmpty()) onSubmitAllFilled(allParsed) },
                                enabled = allParsed.isNotEmpty(),
                                shape = PillShape,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Отправить все ответы в МЭШ (${allParsed.size})")
                            }

                            FilledTonalButton(
                                onClick = { showFinishConfirm = true },
                                shape = PillShape,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Завершить и сдать тест")
                            }
                        }
                    }
                }
            }
        }
    }

    if (zoomedImage != null) {
        val (tag, bmp) = zoomedImage!!
        var scale by remember { mutableFloatStateOf(1f) }
        Dialog(
            onDismissRequest = { zoomedImage = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.92f))
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 4f)
                        }
                    }
            ) {
                Image(
                    bitmap = bmp,
                    contentDescription = tag,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(18.dp)
                        .clickable { zoomedImage = null }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть",
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }

    if (showFinishConfirm) {
        AlertDialog(
            onDismissRequest = { showFinishConfirm = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
            title = { Text("Завершить тест?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Будет запущено пошаговое нажатие кнопок завершения и подтверждения сдачи на странице ЦДЗ.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinishConfirm = false
                        onFinishTest()
                    },
                    shape = PillShape
                ) {
                    Text("Завершить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFinishConfirm = false }, shape = PillShape) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun CdzNativeTaskCard(
    task: CdzNativeTaskUi,
    draftValue: String,
    isSubmitted: Boolean,
    bitmapsByTag: Map<String, ImageBitmap?>,
    imageUriByTag: Map<String, Uri>,
    onOpenZoom: (String, ImageBitmap) -> Unit,
    onUpdateDraft: (String) -> Unit,
    onSubmitSingle: () -> Unit
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Card Header matching Schedule Card styling
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isSubmitted) ScoreGreenContainer else MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = task.number,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isSubmitted) ScoreGreen else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    Column {
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = if (isSubmitted) "${task.typeLabel} • Отвечено" else task.typeLabel,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (task.groupTitle.isNotBlank()) {
                            Text(
                                text = task.groupTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (task.questionText.isNotBlank()) {
                SelectionContainer {
                    Text(
                        text = task.questionText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Inline Image Thumbnails with Zoom
            if (task.imageTags.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(task.imageTags) { tag ->
                        val bmp = bitmapsByTag[tag] ?: imageUriByTag[tag]?.let { decodeBitmapFromUri(context, it) }
                        if (bmp != null) {
                            Box(
                                modifier = Modifier
                                    .size(width = 160.dp, height = 110.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { onOpenZoom(tag, bmp) }
                            ) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = tag,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Icon(Icons.Rounded.ZoomIn, contentDescription = null, modifier = Modifier.size(13.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(tag, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            if (task.inputRule.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Формат ввода: ${task.inputRule}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Interactive Native Material 3 Controls by ALL MESH answerTypes
            val detectedGapNums = remember(task.questionText) {
                extractGapNumbersFromText(task.questionText)
            }
            val isGapLikeTask = task.answerType == "answer/inline/choice/single" ||
                task.answerType == "answer/gap/match/text" ||
                task.answerType == "answer/gap/text/input" ||
                task.answerType == "answer/gap/match/background/image" ||
                task.answerType == "answer/gap/match/background/image/free" ||
                task.gaps.isNotEmpty() ||
                task.imageGaps.isNotEmpty() ||
                (detectedGapNums.isNotEmpty() && task.matchingLeft.isEmpty() && task.groupsData == null)

            when {
                task.groupsData != null &&
                    task.groupsData.categories.isNotEmpty() &&
                    task.groupsData.items.isNotEmpty() -> {
                    CdzGroupsTaskSection(
                        groupsData = task.groupsData,
                        draftValue = draftValue,
                        bitmapsByTag = bitmapsByTag,
                        imageUriByTag = imageUriByTag,
                        onOpenZoom = onOpenZoom,
                        onUpdateDraft = onUpdateDraft
                    )
                }

                task.answerType == "answer/order/multiple" && task.orderGroups.isNotEmpty() -> {
                    CdzOrderMultipleSection(
                        orderGroups = task.orderGroups,
                        draftValue = draftValue,
                        onUpdateDraft = onUpdateDraft
                    )
                }

                task.tableData != null &&
                    (task.tableData.rows.isNotEmpty() || task.tableData.cellOptions.isNotEmpty()) -> {
                    CdzTableTaskSection(
                        tableData = task.tableData,
                        draftValue = draftValue,
                        onUpdateDraft = onUpdateDraft
                    )
                }

                task.matchingLeft.isNotEmpty() && task.matchingRight.isNotEmpty() -> {
                    val pairMap = remember(draftValue) {
                        val m = mutableMapOf<String, String>()
                        draftValue.split(",", ";").forEach { chunk ->
                            val parts = chunk.split("-", ":", "=")
                            if (parts.size >= 2) {
                                m[parts[0].trim()] = parts[1].trim().lowercase()
                            }
                        }
                        m
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        task.matchingLeft.forEachIndexed { idx, leftOpt ->
                            val leftKey = (idx + 1).toString()
                            var menuExpanded by remember { mutableStateOf(false) }
                            val currentRightLbl = pairMap[leftKey].orEmpty()
                            val currentRightText = task.matchingRight.find {
                                it.label.equals(currentRightLbl, ignoreCase = true)
                            }?.let { "${it.label}) ${it.text.ifBlank { "[${it.imageTag}]" }}" } ?: "Выбрать..."

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CdzOptionThumbnail(
                                        imageTag = leftOpt.imageTag,
                                        bitmapsByTag = bitmapsByTag,
                                        imageUriByTag = imageUriByTag,
                                        onOpenZoom = onOpenZoom
                                    )
                                    Text(
                                        text = "$leftKey) ${leftOpt.text.ifBlank { "[${leftOpt.imageTag}]" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box {
                                        OutlinedButton(
                                            onClick = { menuExpanded = true },
                                            shape = PillShape,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = currentRightText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                                        }
                                        DropdownMenu(
                                            expanded = menuExpanded,
                                            onDismissRequest = { menuExpanded = false }
                                        ) {
                                            task.matchingRight.forEach { rightOpt ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            CdzOptionThumbnail(
                                                                imageTag = rightOpt.imageTag,
                                                                bitmapsByTag = bitmapsByTag,
                                                                imageUriByTag = imageUriByTag,
                                                                onOpenZoom = onOpenZoom
                                                            )
                                                            Text("${rightOpt.label}) ${rightOpt.text.ifBlank { "[${rightOpt.imageTag}]" }}")
                                                        }
                                                    },
                                                    onClick = {
                                                        menuExpanded = false
                                                        val updated = pairMap.toMutableMap()
                                                        updated[leftKey] = rightOpt.label
                                                        val serialized = (1..task.matchingLeft.size)
                                                            .mapNotNull { i -> updated[i.toString()]?.let { "$i-$it" } }
                                                            .joinToString(", ")
                                                        onUpdateDraft(serialized)
                                                    }
                                                )
                                            }
                                            if (currentRightLbl.isNotBlank()) {
                                                DropdownMenuItem(
                                                    text = { Text("Очистить") },
                                                    onClick = {
                                                        menuExpanded = false
                                                        val updated = pairMap.toMutableMap()
                                                        updated.remove(leftKey)
                                                        val serialized = (1..task.matchingLeft.size)
                                                            .mapNotNull { i -> updated[i.toString()]?.let { "$i-$it" } }
                                                            .joinToString(", ")
                                                        onUpdateDraft(serialized)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                isGapLikeTask -> {
                    CdzGapAndWordBankSection(
                        task = task,
                        detectedGapNums = detectedGapNums,
                        draftValue = draftValue,
                        bitmapsByTag = bitmapsByTag,
                        imageUriByTag = imageUriByTag,
                        onOpenZoom = onOpenZoom,
                        onUpdateDraft = onUpdateDraft
                    )
                }

                task.answerType == "answer/order" && task.options.isNotEmpty() -> {
                    val currentOrder = remember(draftValue, task.options.size) {
                        val parsed = draftValue.split(",", ";").map { it.trim().lowercase() }.filter { it.isNotBlank() }
                        val validLabels = task.options.map { it.label.lowercase() }
                        if (parsed.size == validLabels.size && parsed.all { it in validLabels }) parsed
                        else validLabels
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        currentOrder.forEachIndexed { idx, lbl ->
                            val opt = task.options.find { it.label.equals(lbl, ignoreCase = true) }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (opt != null) {
                                        CdzOptionThumbnail(
                                            imageTag = opt.imageTag,
                                            bitmapsByTag = bitmapsByTag,
                                            imageUriByTag = imageUriByTag,
                                            onOpenZoom = onOpenZoom
                                        )
                                    }
                                    Text(
                                        text = "${idx + 1}. ${opt?.text?.ifBlank { "[${opt.imageTag}]" } ?: lbl}",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = "Вверх",
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = idx > 0) {
                                                val list = currentOrder.toMutableList()
                                                val tmp = list[idx - 1]
                                                list[idx - 1] = list[idx]
                                                list[idx] = tmp
                                                onUpdateDraft(list.joinToString(", "))
                                            }
                                            .padding(4.dp)
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = "Вниз",
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = idx < currentOrder.lastIndex) {
                                                val list = currentOrder.toMutableList()
                                                val tmp = list[idx + 1]
                                                list[idx + 1] = list[idx]
                                                list[idx] = tmp
                                                onUpdateDraft(list.joinToString(", "))
                                            }
                                            .padding(4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                task.answerType == "answer/multiple" && task.options.isNotEmpty() -> {
                    val selectedSet = remember(draftValue) {
                        draftValue.split(",", ";")
                            .map { it.trim().lowercase() }
                            .filter { it.isNotEmpty() }
                            .toSet()
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        task.options.forEach { opt ->
                            val lblLow = opt.label.lowercase()
                            val isSelected = lblLow in selectedSet ||
                                (opt.text.isNotBlank() && opt.text.lowercase() in selectedSet)
                            val toggle: () -> Unit = {
                                val nextSet = selectedSet.toMutableSet()
                                if (lblLow in nextSet) nextSet.remove(lblLow) else nextSet.add(lblLow)
                                onUpdateDraft(nextSet.sorted().joinToString(", "))
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(onClick = toggle)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Checkbox(checked = isSelected, onCheckedChange = { toggle() })
                                    CdzOptionThumbnail(
                                        imageTag = opt.imageTag,
                                        bitmapsByTag = bitmapsByTag,
                                        imageUriByTag = imageUriByTag,
                                        onOpenZoom = onOpenZoom
                                    )
                                    Text(
                                        text = "${opt.label}) ${opt.text.ifBlank { "[${opt.imageTag}]" }}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                task.answerType == "answer/single" || (task.options.isNotEmpty() &&
                    task.answerType != "answer/color/match" &&
                    task.answerType != "answer/text/line_highlighting/match") -> {
                    val selectedLbl = draftValue.trim().lowercase()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        task.options.forEach { opt ->
                            val isSelected = selectedLbl == opt.label.lowercase() ||
                                (opt.text.isNotBlank() && selectedLbl == opt.text.lowercase())
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onUpdateDraft(opt.label) }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = { onUpdateDraft(opt.label) }
                                    )
                                    CdzOptionThumbnail(
                                        imageTag = opt.imageTag,
                                        bitmapsByTag = bitmapsByTag,
                                        imageUriByTag = imageUriByTag,
                                        onOpenZoom = onOpenZoom
                                    )
                                    Text(
                                        text = buildString {
                                            append("${opt.label}) ")
                                            append(opt.text.ifBlank { "[${opt.imageTag}]" })
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                else -> {
                    val isNumberType = task.answerType.startsWith("answer/number")
                    val isFreeType = task.answerType == "answer/free"
                    val isHighlightType = task.answerType == "answer/color/match" ||
                        task.answerType == "answer/text/line_highlighting/match"
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isHighlightType) {
                            Text(
                                text = "Для выделения в тексте укажите фрагменты по группам или через «;», при необходимости откройте «Веб МЭШ» для финального штриха.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedTextField(
                            value = draftValue,
                            onValueChange = onUpdateDraft,
                            label = {
                                Text(
                                    when {
                                        isNumberType -> "Число / интервал"
                                        isFreeType -> "Развёрнутый ответ"
                                        else -> "Ваш ответ"
                                    }
                                )
                            },
                            placeholder = {
                                Text(
                                    when {
                                        task.answerType == "answer/number/interval" -> "Например: [-2; 5)"
                                        isNumberType -> "Введите число"
                                        isFreeType -> "Введите текст ответа..."
                                        else -> "Введите ответ (несколько полей через ;)"
                                    }
                                )
                            },
                            minLines = if (isFreeType) 3 else 1,
                            singleLine = !isFreeType && !isHighlightType,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (task.answerType == "answer/number") KeyboardType.Decimal else KeyboardType.Text
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onSubmitSingle,
                    enabled = draftValue.isNotBlank(),
                    shape = PillShape
                ) {
                    Icon(
                        imageVector = if (isSubmitted) Icons.Rounded.Check else Icons.Rounded.Send,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isSubmitted) "Переотправить" else "Ответить")
                }
            }
        }
    }
}

@Composable
private fun CdzOptionThumbnail(
    imageTag: String,
    bitmapsByTag: Map<String, ImageBitmap?>,
    imageUriByTag: Map<String, Uri>,
    onOpenZoom: (String, ImageBitmap) -> Unit
) {
    if (imageTag.isBlank()) return
    val context = LocalContext.current
    val bmp = remember(imageTag, bitmapsByTag[imageTag], imageUriByTag[imageTag]) {
        bitmapsByTag[imageTag] ?: imageUriByTag[imageTag]?.let { decodeBitmapFromUri(context, it) }
    }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = imageTag,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { onOpenZoom(imageTag, bmp) }
        )
    }
}

private data class CdzSlotDescriptor(
    val title: String,
    val options: List<CdzNativeOptionUi>
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CdzGapAndWordBankSection(
    task: CdzNativeTaskUi,
    detectedGapNums: List<Int>,
    draftValue: String,
    bitmapsByTag: Map<String, ImageBitmap?>,
    imageUriByTag: Map<String, Uri>,
    onOpenZoom: (String, ImageBitmap) -> Unit,
    onUpdateDraft: (String) -> Unit
) {
    val slots = remember(task, detectedGapNums) {
        when {
            task.imageGaps.isNotEmpty() -> task.imageGaps.map { lbl ->
                CdzSlotDescriptor(title = lbl, options = emptyList())
            }
            task.gaps.isNotEmpty() -> task.gaps.map { g ->
                val resolvedOpts = when {
                    g.options.isNotEmpty() -> g.options
                    task.answerType == "answer/inline/choice/single" && task.options.isNotEmpty() -> task.options
                    else -> emptyList()
                }
                CdzSlotDescriptor(title = "Пропуск ${g.positionIndex}", options = resolvedOpts)
            }
            detectedGapNums.isNotEmpty() -> detectedGapNums.map { n ->
                val fallbackOpts = if (task.answerType == "answer/inline/choice/single" && task.options.isNotEmpty()) {
                    task.options
                } else emptyList()
                CdzSlotDescriptor(title = "Пропуск $n", options = fallbackOpts)
            }
            else -> listOf(
                CdzSlotDescriptor(
                    title = "Пропуск 1",
                    options = if (task.answerType == "answer/inline/choice/single") task.options else emptyList()
                )
            )
        }
    }

    val currentValues = remember(draftValue, slots.size) {
        val rawParts = draftValue.split(";").map { it.trim() }
        MutableList(slots.size) { idx -> rawParts.getOrNull(idx).orEmpty() }
    }
    var activeSlotIdx by remember(task.number, slots.size) {
        mutableIntStateOf(currentValues.indexOfFirst { it.isBlank() }.takeIf { it >= 0 } ?: 0)
    }
    val hasPerGapDropdowns = slots.any { it.options.isNotEmpty() }
    val sharedWordBank = if (!hasPerGapDropdowns && task.options.isNotEmpty()) task.options else emptyList()

    val commitValues: (List<String>) -> Unit = { updated ->
        val serialized = if (updated.all { it.isBlank() }) "" else updated.joinToString("; ")
        onUpdateDraft(serialized)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Interactive Slots Bar (easy switching & clearing)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (sharedWordBank.isNotEmpty()) "Поля для вставки слов:" else "Пропуски (${slots.size}):",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (currentValues.any { it.isNotBlank() }) {
                TextButton(
                    onClick = {
                        activeSlotIdx = 0
                        onUpdateDraft("")
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text("Очистить", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        if (sharedWordBank.isNotEmpty() || slots.size > 1) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                slots.forEachIndexed { idx, slot ->
                    val valTxt = currentValues.getOrNull(idx).orEmpty()
                    val isActive = idx == activeSlotIdx
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            isActive -> MaterialTheme.colorScheme.primaryContainer
                            valTxt.isNotBlank() -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainer
                        },
                        border = if (isActive) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { activeSlotIdx = idx }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${idx + 1}: ${valTxt.ifBlank { "___" }}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (valTxt.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (valTxt.isNotBlank()) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Очистить пропуск ${idx + 1}",
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable {
                                            val next = currentValues.toMutableList()
                                            next[idx] = ""
                                            activeSlotIdx = idx
                                            commitValues(next)
                                        }
                                )
                            }
                        }
                    }
                }
            }
        }

        when {
            hasPerGapDropdowns -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    slots.forEachIndexed { idx, slot ->
                        if (slot.options.isNotEmpty()) {
                            var expanded by remember { mutableStateOf(false) }
                            val current = currentValues.getOrNull(idx).orEmpty()
                            val matchedOpt = slot.options.find {
                                it.label.equals(current, ignoreCase = true) ||
                                    (it.text.isNotBlank() && it.text.equals(current, ignoreCase = true))
                            }
                            val btnLabel = matchedOpt?.text?.ifBlank { "${matchedOpt.label}) [${matchedOpt.imageTag}]" }
                                ?: current.ifBlank { "${slot.title}: выбрать из списка" }

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = slot.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(end = 8.dp)
                                    )
                                    Box {
                                        OutlinedButton(
                                            onClick = { expanded = true },
                                            shape = PillShape,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = btnLabel,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                                        }
                                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                            slot.options.forEach { opt ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            CdzOptionThumbnail(
                                                                imageTag = opt.imageTag,
                                                                bitmapsByTag = bitmapsByTag,
                                                                imageUriByTag = imageUriByTag,
                                                                onOpenZoom = onOpenZoom
                                                            )
                                                            Text("${opt.label}) ${opt.text.ifBlank { "[${opt.imageTag}]" }}")
                                                        }
                                                    },
                                                    onClick = {
                                                        expanded = false
                                                        val next = currentValues.toMutableList()
                                                        next[idx] = opt.text.ifBlank { opt.label }
                                                        commitValues(next)
                                                    }
                                                )
                                            }
                                            if (current.isNotBlank()) {
                                                DropdownMenuItem(
                                                    text = { Text("Очистить") },
                                                    onClick = {
                                                        expanded = false
                                                        val next = currentValues.toMutableList()
                                                        next[idx] = ""
                                                        commitValues(next)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = currentValues.getOrNull(idx).orEmpty(),
                                onValueChange = { txt ->
                                    val next = currentValues.toMutableList()
                                    next[idx] = txt
                                    commitValues(next)
                                },
                                label = { Text(slot.title) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            sharedWordBank.isNotEmpty() -> {
                Text(
                    text = "Банк слов — нажмите слово, чтобы вставить в ${slots.getOrNull(activeSlotIdx)?.title ?: "пропуск"}:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sharedWordBank.forEach { opt ->
                        val wordToken = opt.text.ifBlank { opt.label }
                        val placedAtIndex = currentValues.indexOfFirst {
                            it.equals(wordToken, ignoreCase = true) ||
                                it.equals(opt.label, ignoreCase = true)
                        }
                        val isUsed = placedAtIndex >= 0
                        Surface(
                            shape = PillShape,
                            color = if (isUsed) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (isUsed) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .clip(PillShape)
                                .clickable {
                                    val next = currentValues.toMutableList()
                                    val targetIdx = activeSlotIdx.coerceIn(0, next.lastIndex)
                                    if (isUsed && placedAtIndex == targetIdx) {
                                        next[placedAtIndex] = ""
                                        activeSlotIdx = placedAtIndex
                                    } else {
                                        if (isUsed) next[placedAtIndex] = ""
                                        next[targetIdx] = wordToken
                                        val nextEmpty = next.indexOfFirst { it.isBlank() }
                                        activeSlotIdx = if (nextEmpty >= 0) nextEmpty else ((targetIdx + 1) % next.size)
                                    }
                                    commitValues(next)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CdzOptionThumbnail(
                                    imageTag = opt.imageTag,
                                    bitmapsByTag = bitmapsByTag,
                                    imageUriByTag = imageUriByTag,
                                    onOpenZoom = onOpenZoom
                                )
                                Text(
                                    text = if (isUsed) {
                                        "${opt.text.ifBlank { opt.label }} • №${placedAtIndex + 1}"
                                    } else {
                                        opt.text.ifBlank { "${opt.label}) [${opt.imageTag}]" }
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isUsed) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isUsed) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    slots.forEachIndexed { idx, slot ->
                        OutlinedTextField(
                            value = currentValues.getOrNull(idx).orEmpty(),
                            onValueChange = { txt ->
                                val next = currentValues.toMutableList()
                                next[idx] = txt
                                commitValues(next)
                            },
                            label = { Text(slot.title) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CdzGroupsTaskSection(
    groupsData: CdzNativeGroupsUi,
    draftValue: String,
    bitmapsByTag: Map<String, ImageBitmap?>,
    imageUriByTag: Map<String, Uri>,
    onOpenZoom: (String, ImageBitmap) -> Unit,
    onUpdateDraft: (String) -> Unit
) {
    val categoryNames = remember(groupsData) {
        groupsData.categories.map { it.text.ifBlank { it.label } }
    }
    var activeCategory by remember(groupsData) {
        mutableStateOf(categoryNames.firstOrNull().orEmpty())
    }
    val itemToCategory = remember(draftValue, groupsData) {
        val assigned = mutableMapOf<String, String>()
        draftValue.split(";").forEach { segment ->
            val colonIdx = segment.indexOf(':')
            if (colonIdx > 0) {
                val rawCat = segment.substring(0, colonIdx).trim()
                val matchedCat = categoryNames.find { it.equals(rawCat, ignoreCase = true) } ?: rawCat
                segment.substring(colonIdx + 1).split(",").forEach { rawItem ->
                    val itemTok = rawItem.trim()
                    if (itemTok.isNotBlank()) {
                        val matchedItem = groupsData.items.find {
                            it.text.equals(itemTok, ignoreCase = true) || it.label.equals(itemTok, ignoreCase = true)
                        }?.let { it.text.ifBlank { it.label } } ?: itemTok
                        assigned[matchedItem] = matchedCat
                    }
                }
            }
        }
        assigned
    }

    val serializeAssignments: (Map<String, String>) -> Unit = { map ->
        val serialized = categoryNames.mapNotNull { cat ->
            val itemsInCat = groupsData.items
                .map { it.text.ifBlank { it.label } }
                .filter { itemTxt -> map[itemTxt].equals(cat, ignoreCase = true) }
            if (itemsInCat.isEmpty()) null else "$cat: ${itemsInCat.joinToString(", ")}"
        }.joinToString("; ")
        onUpdateDraft(serialized)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "1. Выберите группу, 2. Нажмите на элементы ниже:",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            groupsData.categories.forEach { cat ->
                val catName = cat.text.ifBlank { cat.label }
                val count = itemToCategory.values.count { it.equals(catName, ignoreCase = true) }
                FilterChip(
                    selected = activeCategory.equals(catName, ignoreCase = true),
                    onClick = { activeCategory = catName },
                    label = { Text(if (count > 0) "$catName ($count)" else catName) },
                    shape = PillShape
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            groupsData.items.forEach { item ->
                val itemName = item.text.ifBlank { item.label }
                val assignedCat = itemToCategory[itemName]
                var menuExpanded by remember { mutableStateOf(false) }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (!assignedCat.isNullOrBlank()) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            val next = itemToCategory.toMutableMap()
                            if (assignedCat.equals(activeCategory, ignoreCase = true)) {
                                next.remove(itemName)
                            } else if (activeCategory.isNotBlank()) {
                                next[itemName] = activeCategory
                            }
                            serializeAssignments(next)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CdzOptionThumbnail(
                            imageTag = item.imageTag,
                            bitmapsByTag = bitmapsByTag,
                            imageUriByTag = imageUriByTag,
                            onOpenZoom = onOpenZoom
                        )
                        Text(
                            text = item.text.ifBlank { "${item.label}) [${item.imageTag}]" },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Box {
                            OutlinedButton(
                                onClick = { menuExpanded = true },
                                shape = PillShape,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text(
                                    text = assignedCat ?: "Группа...",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                categoryNames.forEach { catName ->
                                    DropdownMenuItem(
                                        text = { Text(catName) },
                                        onClick = {
                                            menuExpanded = false
                                            val next = itemToCategory.toMutableMap()
                                            next[itemName] = catName
                                            serializeAssignments(next)
                                        }
                                    )
                                }
                                if (assignedCat != null) {
                                    DropdownMenuItem(
                                        text = { Text("Убрать") },
                                        onClick = {
                                            menuExpanded = false
                                            val next = itemToCategory.toMutableMap()
                                            next.remove(itemName)
                                            serializeAssignments(next)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CdzOrderMultipleSection(
    orderGroups: List<CdzNativeOrderGroupUi>,
    draftValue: String,
    onUpdateDraft: (String) -> Unit
) {
    val parsedGroups = remember(draftValue, orderGroups) {
        val rawSegments = draftValue.split(";")
        orderGroups.mapIndexed { idx, grp ->
            val validLabels = grp.options.map { it.label.lowercase() }
            val seg = rawSegments.getOrNull(idx).orEmpty()
            val parsed = seg.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
            if (parsed.size == validLabels.size && parsed.all { it in validLabels }) parsed else validLabels
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        orderGroups.forEachIndexed { gIdx, grp ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = grp.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val curOrder = parsedGroups[gIdx]
                    curOrder.forEachIndexed { idx, lbl ->
                        val opt = grp.options.find { it.label.equals(lbl, ignoreCase = true) }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}. ${opt?.text ?: lbl}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = "Вверх",
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = idx > 0) {
                                            val all = parsedGroups.map { it.toMutableList() }.toMutableList()
                                            val tmp = all[gIdx][idx - 1]
                                            all[gIdx][idx - 1] = all[gIdx][idx]
                                            all[gIdx][idx] = tmp
                                            onUpdateDraft(all.joinToString("; ") { it.joinToString(", ") })
                                        }
                                        .padding(4.dp)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ArrowDownward,
                                    contentDescription = "Вниз",
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = idx < curOrder.lastIndex) {
                                            val all = parsedGroups.map { it.toMutableList() }.toMutableList()
                                            val tmp = all[gIdx][idx + 1]
                                            all[gIdx][idx + 1] = all[gIdx][idx]
                                            all[gIdx][idx] = tmp
                                            onUpdateDraft(all.joinToString("; ") { it.joinToString(", ") })
                                        }
                                        .padding(4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class CdzTableInteractiveSlot(
    val label: String,
    val options: List<CdzNativeOptionUi>
)

@Composable
private fun CdzTableTaskSection(
    tableData: CdzNativeTableUi,
    draftValue: String,
    onUpdateDraft: (String) -> Unit
) {
    val interactiveSlots = remember(tableData) {
        val optMap = tableData.cellOptions.associateBy { it.cell }
        val slots = mutableListOf<CdzTableInteractiveSlot>()
        if (tableData.rows.isNotEmpty()) {
            tableData.rows.forEachIndexed { rIdx, row ->
                row.forEachIndexed { cIdx, cellText ->
                    val cellKey = "[${rIdx + 1}:${cIdx + 1}]"
                    val cellOpt = optMap[cellKey]
                    val isEditableCell = cellOpt != null ||
                        cellText.contains("[Ввод", ignoreCase = true) ||
                        cellText.contains("[Выбор", ignoreCase = true)
                    if (isEditableCell) {
                        slots += CdzTableInteractiveSlot(
                            label = "Ячейка $cellKey",
                            options = cellOpt?.options.orEmpty()
                        )
                    }
                }
            }
        }
        if (slots.isEmpty() && tableData.cellOptions.isNotEmpty()) {
            tableData.cellOptions.forEach { co ->
                slots += CdzTableInteractiveSlot(label = "Ячейка ${co.cell}", options = co.options)
            }
        }
        slots
    }

    val currentValues = remember(draftValue, interactiveSlots.size) {
        val raw = draftValue.split(";").map { it.trim() }
        if (interactiveSlots.isNotEmpty()) {
            MutableList(interactiveSlots.size) { idx -> raw.getOrNull(idx).orEmpty() }
        } else mutableListOf(draftValue)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (tableData.rows.isNotEmpty()) {
            val scrollState = rememberScrollState()
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .horizontalScroll(scrollState)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tableData.rows.forEachIndexed { rIdx, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { cell ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (rIdx == 0) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = cell.ifBlank { "—" },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (rIdx == 0) FontWeight.Bold else FontWeight.Normal,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (interactiveSlots.isNotEmpty()) {
            interactiveSlots.forEachIndexed { idx, slot ->
                if (slot.options.isNotEmpty()) {
                    var expanded by remember { mutableStateOf(false) }
                    val cur = currentValues.getOrNull(idx).orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(slot.label, style = MaterialTheme.typography.labelMedium)
                        Box {
                            OutlinedButton(onClick = { expanded = true }, shape = PillShape) {
                                Text(cur.ifBlank { "Выбрать..." }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                slot.options.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text("${opt.label}) ${opt.text}") },
                                        onClick = {
                                            expanded = false
                                            val next = currentValues.toMutableList()
                                            next[idx] = opt.text.ifBlank { opt.label }
                                            onUpdateDraft(if (next.all { it.isBlank() }) "" else next.joinToString("; "))
                                        }
                                    )
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = currentValues.getOrNull(idx).orEmpty(),
                        onValueChange = { txt ->
                            val next = currentValues.toMutableList()
                            next[idx] = txt
                            onUpdateDraft(if (next.all { it.isBlank() }) "" else next.joinToString("; "))
                        },
                        label = { Text(slot.label) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else {
            OutlinedTextField(
                value = draftValue,
                onValueChange = onUpdateDraft,
                label = { Text("Значения ячеек по порядку (через ;)") },
                placeholder = { Text("Например: значение1; значение2") },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

package ru.mesh.expressive.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import ru.mesh.expressive.ui.theme.PillShape

data class ParsedCdzAnswer(
    val taskNumber: String,
    val rawAnswer: String,
    val values: List<String>,
    val pairs: List<Pair<String, String>> = emptyList()
)

object CdzAnswerParser {
    private val lineHeaderRegex = Regex(
        """^\s*(?:[-*•]\s*)?(?:(?:задание|вопрос|task|№)\s*)?#?\s*(\d{1,3})\s*[).:\-–\]]\s*(.+?)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val pairRegex = Regex(
        """^\s*([a-zа-яё0-9]{1,3})\s*(?:[-–—:=]|->)\s*([a-zа-яё0-9.+*/\-\s]{1,40})\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val codeBlockRegex = Regex("""```(?:[a-zA-Z0-9_-]*)?\s*([\s\S]*?)```""")

    private val russianLetterToIndex: Map<Char, Int> = mapOf(
        'а' to 0, 'б' to 1, 'в' to 2, 'г' to 3, 'д' to 4,
        'е' to 5, 'ё' to 5, 'ж' to 6, 'з' to 7, 'и' to 8,
        'й' to 8, 'к' to 9, 'л' to 10, 'м' to 11, 'н' to 12,
        'о' to 13, 'п' to 14, 'р' to 15, 'с' to 16, 'т' to 17,
        'у' to 18, 'ф' to 19, 'х' to 20, 'ц' to 21, 'ч' to 22,
        'ш' to 23, 'щ' to 24, 'э' to 25
    )

    /**
     * Преобразует буквенный токен варианта (латиница `a..z`, `aa` или кириллица `а..у`)
     * в 0-based индекс, либо `-1`, если токен не является буквой варианта.
     */
    fun letterToIndex(token: String): Int {
        val clean = token.trim().lowercase().trimEnd(')', '.', ':', ']')
        if (clean.isEmpty()) return -1
        if (clean.length == 1) {
            val ch = clean[0]
            if (ch in 'a'..'z') return ch - 'a'
            russianLetterToIndex[ch]?.let { return it }
            return -1
        }
        if (clean.length == 2 && clean.all { it in 'a'..'z' }) {
            return (clean[0] - 'a' + 1) * 26 + (clean[1] - 'a')
        }
        return -1
    }

    /**
     * Strips Markdown bullets, bold/code markers, LaTeX delimiters and extracts
     * a monospace code block when AI (e.g. Gemini) wraps final answers in one.
     */
    internal fun sanitizeRawAnswerInput(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""

        val blockCandidate = codeBlockRegex.findAll(trimmed)
            .map { it.groupValues[1].trim() }
            .lastOrNull { blk ->
                blk.isNotBlank() && (blk.lines().any { lineHeaderRegex.containsMatchIn(it.trim()) } || blk.startsWith("{") || blk.startsWith("["))
            }

        val working = blockCandidate ?: trimmed
        return working.lines().joinToString("\n") { rawLine ->
            var s = rawLine.trim()
                .replace("**", "")
                .replace("__", "")
                .replace("`", "")
                .replace("\\(", "")
                .replace("\\)", "")
                .replace("\\[", "")
                .replace("\\]", "")
                .replace("$", "")
                .replace('—', '-')
                .replace('–', '-')
            s = s.replace(Regex("""^\s*[-*•]\s+"""), "")
            s = s.replace(Regex("""^(?:Ответы?|Правильный ответ)\s*:\s*""", RegexOption.IGNORE_CASE), "")
            s.trim()
        }.trim()
    }

    fun parseAnswers(rawInput: String): List<ParsedCdzAnswer> {
        val trimmed = sanitizeRawAnswerInput(rawInput)
        if (trimmed.isEmpty()) return emptyList()

        val jsonParsed = tryParseJsonAnswers(trimmed)
        if (jsonParsed.isNotEmpty()) return jsonParsed

        val collected = linkedMapOf<String, StringBuilder>()
        var currentNum: String? = null

        for (line in trimmed.lines()) {
            val cleanLine = line.trim()
            if (cleanLine.isEmpty()) continue
            val match = lineHeaderRegex.matchEntire(cleanLine)
            if (match != null) {
                currentNum = match.groupValues[1]
                val body = match.groupValues[2].trim()
                // Повторный заголовок с тем же номером (финальный блок в конце ответа ИИ) перезаписывает предыдущий
                collected[currentNum] = StringBuilder(body)
            } else if (currentNum != null) {
                val sb = collected.getOrPut(currentNum) { StringBuilder() }
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(cleanLine)
            }
        }

        if (collected.isEmpty()) {
            // Если пользователь вставил один ответ без номера задания, применяем к первому заданию
            val single = buildParsedItem("1", trimmed)
            return if (single.values.isNotEmpty() || single.pairs.isNotEmpty()) listOf(single) else emptyList()
        }

        return collected.entries.mapNotNull { (num, sb) ->
            val ans = sb.toString().trim()
            if (ans.isEmpty()) null else buildParsedItem(num, ans)
        }
    }

    private val gson = Gson()

    private fun jsonElementToText(el: JsonElement?): String {
        if (el == null || el.isJsonNull) return ""
        return when {
            el.isJsonArray -> el.asJsonArray.mapNotNull { item ->
                if (item.isJsonPrimitive) item.asString.trim().takeIf { it.isNotEmpty() } else null
            }.joinToString(", ")
            el.isJsonPrimitive -> el.asString.trim()
            else -> el.toString().trim()
        }
    }

    private fun tryParseJsonAnswers(raw: String): List<ParsedCdzAnswer> {
        return try {
            val rootElem = JsonParser.parseString(raw)
            when {
                rootElem.isJsonArray -> {
                    val arr = rootElem.asJsonArray
                    val out = mutableListOf<ParsedCdzAnswer>()
                    for (i in 0 until arr.size()) {
                        val el = arr[i]
                        if (!el.isJsonObject) continue
                        val obj = el.asJsonObject
                        val num = obj.get("number")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                            ?.ifBlank { null } ?: (i + 1).toString()
                        val ansElem = obj.get("answer") ?: obj.get("answers") ?: obj.get("value") ?: continue
                        val ansText = jsonElementToText(ansElem)
                        if (ansText.isNotEmpty()) out.add(buildParsedItem(num, ansText))
                    }
                    out
                }
                rootElem.isJsonObject -> {
                    val root = rootElem.asJsonObject
                    val mapObj = root.get("answers")?.takeIf { it.isJsonObject }?.asJsonObject ?: root
                    val out = mutableListOf<ParsedCdzAnswer>()
                    for ((rawKey, ansElem) in mapObj.entrySet()) {
                        val key = rawKey.trim()
                        val ansText = jsonElementToText(ansElem)
                        val num = key.filter(Char::isDigit).ifBlank { key }
                        if (ansText.isNotEmpty()) out.add(buildParsedItem(num, ansText))
                    }
                    out
                }
                else -> emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun buildParsedItem(taskNumber: String, rawAnswer: String): ParsedCdzAnswer {
        val delimiters = if (rawAnswer.contains(';') || rawAnswer.contains('|')) {
            charArrayOf(';', '|', '\n')
        } else {
            charArrayOf(',', ';', '|', '\n')
        }
        val tokens = rawAnswer
            .split(*delimiters)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val pairs = mutableListOf<Pair<String, String>>()
        val values = mutableListOf<String>()

        for (token in tokens) {
            val pMatch = pairRegex.matchEntire(token)
            if (pMatch != null) {
                pairs.add(pMatch.groupValues[1].trim() to pMatch.groupValues[2].trim())
            } else {
                values.add(token)
            }
        }

        if (values.isEmpty() && pairs.isEmpty() && rawAnswer.isNotBlank()) {
            values.add(rawAnswer.trim())
        }

        return ParsedCdzAnswer(
            taskNumber = taskNumber,
            rawAnswer = rawAnswer,
            values = values,
            pairs = pairs
        )
    }

    fun toJsonArray(answers: List<ParsedCdzAnswer>): JsonArray {
        val arr = JsonArray()
        for (item in answers) {
            val obj = JsonObject()
            obj.addProperty("number", item.taskNumber)
            obj.addProperty("raw", item.rawAnswer)
            val valuesArr = JsonArray()
            item.values.forEach { valuesArr.add(it) }
            obj.add("values", valuesArr)
            val pairsArr = JsonArray()
            for ((left, right) in item.pairs) {
                pairsArr.add(JsonObject().apply {
                    addProperty("left", left)
                    addProperty("right", right)
                })
            }
            obj.add("pairs", pairsArr)
            arr.add(obj)
        }
        return arr
    }

    internal fun quoteJsString(value: String): String = gson.toJson(value)
}

fun buildCdzAutofillJs(
    nonce: String,
    answers: List<ParsedCdzAnswer>,
    confirmAnswers: Boolean = true
): String {
    val safeNonce = CdzAnswerParser.quoteJsString(nonce)
    val safeAnswersJson = CdzAnswerParser.toJsonArray(answers).toString()
    val safeConfirmAnswers = if (confirmAnswers) "true" else "false"
    return """
        (function() {
            var NONCE = $safeNonce;
            var ANSWERS = $safeAnswersJson;
            var CONFIRM_ANSWERS = $safeConfirmAnswers;
            var DOLLAR = String.fromCharCode(36);

            function normalizeTxt(s) {
                return String(s || '')
                    .replace(/\u00a0/g, ' ')
                    .replace(/\s+/g, ' ')
                    .trim()
                    .toLowerCase();
            }

            function stripOptPrefix(s) {
                return normalizeTxt(s).replace(/^[a-zа-я0-9]{1,2}[).:\]]\s+/i, '');
            }

            function stripHtml(raw) {
                if (raw === null || raw === undefined) return '';
                var str = String(raw);
                if (!str) return '';
                var div = document.createElement('div');
                div.innerHTML = str;
                var imgs = div.querySelectorAll('img');
                for (var i = 0; i < imgs.length; i++) {
                    var alt = imgs[i].getAttribute('data-tex') || imgs[i].getAttribute('data-latex') || imgs[i].getAttribute('alt') || '';
                    if (alt) imgs[i].replaceWith(document.createTextNode(' ' + alt + ' '));
                }
                return (div.innerText || div.textContent || '').replace(/\s+/g, ' ').trim();
            }

            function collectWindows() {
                var wins = [];
                function visit(w, depth) {
                    if (!w || depth > 3 || wins.indexOf(w) !== -1) return;
                    wins.push(w);
                    try {
                        var frames = w.document ? w.document.querySelectorAll('iframe') : [];
                        for (var i = 0; i < frames.length; i++) {
                            try {
                                if (frames[i].contentWindow && frames[i].contentDocument) {
                                    visit(frames[i].contentWindow, depth + 1);
                                }
                            } catch (e) {}
                        }
                    } catch (e) {}
                }
                visit(window, 0);
                return wins;
            }

            function collectDocs() {
                var wins = collectWindows();
                var docs = [];
                for (var i = 0; i < wins.length; i++) {
                    try {
                        if (wins[i].document && docs.indexOf(wins[i].document) === -1) {
                            docs.push(wins[i].document);
                        }
                    } catch (e) {}
                }
                return docs;
            }

            function isVisible(el) {
                if (!el || !el.getBoundingClientRect) return false;
                try {
                    var win = (el.ownerDocument && el.ownerDocument.defaultView) || window;
                    var cs = win.getComputedStyle ? win.getComputedStyle(el) : null;
                    if (cs && (cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0')) {
                        return false;
                    }
                    var rect = el.getBoundingClientRect();
                    return rect.width > 0 && rect.height > 0;
                } catch (e) {
                    return el.offsetParent !== null;
                }
            }

            function findReduxStoreInWin(win) {
                try {
                    var doc = win.document;
                    if (!doc) return null;
                    var root = doc.getElementById('app') || doc.getElementById('root') || doc.body;
                    if (!root) return null;
                    var keys = Object.keys(root);
                    var startFiber = null;
                    for (var i = 0; i < keys.length; i++) {
                        if (keys[i].indexOf('__reactContainer' + DOLLAR) === 0 ||
                            keys[i].indexOf('__reactFiber' + DOLLAR) === 0 ||
                            keys[i].indexOf('__reactInternalInstance' + DOLLAR) === 0) {
                            startFiber = root[keys[i]];
                            break;
                        }
                    }
                    if (!startFiber) return null;
                    if (startFiber.current && !startFiber.child) startFiber = startFiber.current;
                    var queue = [startFiber];
                    var visited = 0;
                    while (queue.length > 0 && visited < 5000) {
                        var node = queue.shift();
                        visited++;
                        if (!node) continue;
                        var mp = node.memoizedProps;
                        if (mp) {
                            if (mp.store && typeof mp.store.getState === 'function') return mp.store;
                            if (mp.value && mp.value.store && typeof mp.value.store.getState === 'function') return mp.value.store;
                        }
                        var sn = node.stateNode;
                        if (sn && sn.store && typeof sn.store.getState === 'function') return sn.store;
                        if (node.child) queue.push(node.child);
                        if (node.sibling) queue.push(node.sibling);
                    }
                } catch (e) {}
                return null;
            }

            function findAttemptInState(state) {
                if (!state || typeof state !== 'object') return null;
                if (state.PLAYER && state.PLAYER.challengeCurrentAttempt) return state.PLAYER.challengeCurrentAttempt;
                if (state.challengeCurrentAttempt) return state.challengeCurrentAttempt;
                if (state.challenge_test_groups || state.challenge_tasks) return state;
                var keys = Object.keys(state);
                for (var i = 0; i < keys.length; i++) {
                    var slice = state[keys[i]];
                    if (!slice || typeof slice !== 'object') continue;
                    if (slice.challengeCurrentAttempt) return slice.challengeCurrentAttempt;
                    if (slice.currentAttempt) return slice.currentAttempt;
                    if (slice.attempt && (slice.attempt.challenge_test_groups || slice.attempt.groups || slice.attempt.tasks)) return slice.attempt;
                    if (slice.challenge_test_groups || slice.challenge_tasks) return slice;
                }
                return null;
            }

            function extractOptionLabel(o) {
                if (!o) return '';
                return stripHtml(o.text || o.label || o.title || o.content || o.value || '');
            }

            function extractCapturedTaskMap() {
                var byNum = {};
                function collectFromObj(obj) {
                    if (!obj || typeof obj !== 'object') return 0;
                    var rawTasks = [];
                    var groups = obj.challenge_test_groups || obj.test_groups || obj.groups;
                    if (Array.isArray(groups) && groups.length > 0) {
                        for (var g = 0; g < groups.length; g++) {
                            var gt = groups[g] && (groups[g].challenge_tasks || groups[g].tasks);
                            if (Array.isArray(gt)) {
                                for (var ti = 0; ti < gt.length; ti++) rawTasks.push(gt[ti]);
                            }
                        }
                    } else {
                        var flat = obj.challenge_tasks || obj.tasks;
                        if (Array.isArray(flat)) rawTasks = flat;
                    }
                    for (var i = 0; i < rawTasks.length; i++) {
                        var t = rawTasks[i];
                        if (!t) continue;
                        var ans = t.answer || {};
                        var rawOpts = Array.isArray(ans.options) ? ans.options : [];
                        var meta = {
                            answerType: ans.type || t.answerType || '',
                            options: [],
                            left: [],
                            right: [],
                            gaps: []
                        };
                        for (var oi = 0; oi < rawOpts.length; oi++) {
                            var o = rawOpts[oi];
                            if (!o) continue;
                            var lbl = extractOptionLabel(o);
                            if (meta.answerType.indexOf('answer/match') === 0) {
                                if (o.type === 'option_type/match/source' || o.type === 'option_type/match/timeline/date') {
                                    meta.left.push(lbl);
                                } else {
                                    meta.right.push(lbl);
                                }
                            } else if (o.type !== 'option_type/group') {
                                meta.options.push(lbl);
                            }
                        }
                        if (Array.isArray(ans.text_position) && ans.text_position.length > 0) {
                            var sortedGaps = ans.text_position.slice().sort(function(a, b) {
                                return (a.position || 0) - (b.position || 0);
                            });
                            meta.gaps = sortedGaps.map(function(tp) {
                                return Array.isArray(tp.options) ? tp.options.map(extractOptionLabel) : [];
                            });
                        }
                        var seqKey = String(i + 1);
                        byNum[seqKey] = meta;
                        var tNum = (t.taskNum !== undefined && t.taskNum !== null && Number(t.taskNum) > 0)
                            ? String(t.taskNum)
                            : ((t.task_order !== undefined && t.task_order !== null && Number(t.task_order) > 0)
                                ? String(t.task_order)
                                : '');
                        if (tNum && !byNum[tNum]) byNum[tNum] = meta;
                    }
                    return rawTasks.length;
                }

                var wins = collectWindows();
                for (var wi = 0; wi < wins.length; wi++) {
                    try {
                        var captured = wins[wi].__meshCapturedChallengeJson;
                        if (typeof captured === 'string') captured = JSON.parse(captured);
                        if (captured && collectFromObj(captured) > 0) return byNum;
                    } catch (e) {}
                }
                for (var rwi = 0; rwi < wins.length; rwi++) {
                    try {
                        var store = findReduxStoreInWin(wins[rwi]);
                        if (store) {
                            var attempt = findAttemptInState(store.getState());
                            if (attempt && collectFromObj(attempt) > 0) return byNum;
                        }
                    } catch (e) {}
                }
                return byNum;
            }

            function setNativeValue(el, value) {
                if (!el) return false;
                try { if (el.focus) el.focus(); } catch (e) {}
                if (el.isContentEditable) {
                    el.textContent = value;
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                    el.dispatchEvent(new Event('blur', { bubbles: true }));
                    return true;
                }
                var lastValue = el.value;
                var proto = el.tagName === 'TEXTAREA'
                    ? window.HTMLTextAreaElement.prototype
                    : window.HTMLInputElement.prototype;
                var descriptor = Object.getOwnPropertyDescriptor(proto, 'value');
                if (descriptor && descriptor.set) {
                    descriptor.set.call(el, value);
                } else {
                    el.value = value;
                }
                var tracker = el._valueTracker;
                if (tracker && typeof tracker.setValue === 'function') {
                    tracker.setValue(lastValue === value ? (value ? '' : ' ') : lastValue);
                }
                try {
                    el.dispatchEvent(new InputEvent('input', { bubbles: true, cancelable: true, data: value, inputType: 'insertText' }));
                } catch (e) {
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                }
                el.dispatchEvent(new Event('change', { bubbles: true }));
                el.dispatchEvent(new Event('blur', { bubbles: true }));
                return true;
            }

            function letterToIndex(token) {
                var clean = String(token || '').trim().toLowerCase().replace(/[).:\]]+$/g, '');
                if (/^[a-z]$/.test(clean)) {
                    return clean.charCodeAt(0) - 97;
                }
                var ruMap = {
                    'а': 0, 'б': 1, 'в': 2, 'г': 3, 'д': 4, 'е': 5, 'ё': 5, 'ж': 6,
                    'з': 7, 'и': 8, 'й': 8, 'к': 9, 'л': 10, 'м': 11, 'н': 12, 'о': 13,
                    'п': 14, 'р': 15, 'с': 16, 'т': 17, 'у': 18, 'ф': 19, 'х': 20,
                    'ц': 21, 'ч': 22, 'ш': 23, 'щ': 24, 'э': 25
                };
                if (Object.prototype.hasOwnProperty.call(ruMap, clean)) {
                    return ruMap[clean];
                }
                return -1;
            }

            function hasInteractiveControl(el) {
                if (!el || !el.querySelector) return false;
                return el.querySelector(
                    'input:not([type="hidden"]), textarea, select, [role="radio"], [role="checkbox"], [role="combobox"], [aria-haspopup="listbox"], [contenteditable="true"], [draggable="true"], [class*="option"], [class*="Option"], [class*="variant"], [class*="Variant"], [class*="word"], [class*="chip"], button, label'
                ) !== null;
            }

            function dedupTaskElements(rawList) {
                var filtered = [];
                for (var i = 0; i < rawList.length; i++) {
                    var el = rawList[i];
                    if (filtered.indexOf(el) !== -1) continue;
                    var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                    if (!rect || rect.width < 40 || rect.height < 24) continue;
                    if (!hasInteractiveControl(el)) continue;
                    filtered.push(el);
                }
                // Drop outer wrappers that contain 2+ distinct child candidates (e.g., questions-list)
                var withoutWrappers = filtered.filter(function(el, idx) {
                    var childCount = 0;
                    for (var j = 0; j < filtered.length; j++) {
                        if (idx !== j && filtered[j] !== el && el.contains(filtered[j])) {
                            childCount++;
                        }
                    }
                    return childCount < 2;
                });
                // Drop nested inner fragments strictly inside a kept single question card
                return withoutWrappers.filter(function(el) {
                    for (var j = 0; j < withoutWrappers.length; j++) {
                        var other = withoutWrappers[j];
                        if (other !== el && other.contains(el)) return false;
                    }
                    return true;
                });
            }

            function findTaskContainers(docs) {
                var selectorGroups = [
                    '[data-task-number], [data-question-number], [data-testid*="question-card"], [data-testid*="task-card"], [class*="QuestionCard"], [class*="question-card"], [class*="TaskCard"], [class*="task-card"], [class*="ChallengeTask"], [class*="challenge-task"]',
                    '[data-testid*="question"], [data-testid*="task"], [class*="Question"], [class*="question"], [class*="TaskItem"], [class*="task-item"], [class*="Task_"], [class*="task_"], [class*="Exercise"], [class*="exercise"], form'
                ];
                for (var s = 0; s < selectorGroups.length; s++) {
                    var foundAll = [];
                    for (var d = 0; d < docs.length; d++) {
                        try {
                            var nodes = docs[d].querySelectorAll(selectorGroups[s]);
                            for (var k = 0; k < nodes.length; k++) foundAll.push(nodes[k]);
                        } catch (e) {}
                    }
                    var deduped = dedupTaskElements(foundAll);
                    if (deduped.length > 0) return deduped;
                }
                // Search iframes/deep docs first before outer shell body
                for (var dIdx = docs.length - 1; dIdx >= 0; dIdx--) {
                    var doc = docs[dIdx];
                    var fallbackRoot = doc.querySelector('main, [role="main"], #app, #root') || doc.body;
                    if (fallbackRoot && hasInteractiveControl(fallbackRoot)) {
                        return [fallbackRoot];
                    }
                }
                return document.body ? [document.body] : [];
            }

            function isInsideOptionArea(el) {
                return Boolean(el && el.closest && el.closest(
                    '[role="radiogroup"], [class*="option"], [class*="Option"], [class*="variant"], [class*="Variant"], [class*="answer"], [class*="Answer"], [class*="choice"], [class*="Choice"]'
                ));
            }

            function findStepNavMap(docs) {
                var map = {};
                var selectors = [
                    '[role="tab"], [role="tablist"] button, [role="tablist"] a',
                    '[class*="pagination"] button, [class*="Pagination"] button, [class*="pagination"] a, [class*="step"] button, [class*="Step"] button, [class*="task-nav"] button, [class*="TaskNav"] button, [class*="pager"] button, [class*="Pager"] button, [class*="numbers"] button, nav button, nav a',
                    'button, [role="button"], a',
                    '[role="tablist"] div, [role="tablist"] li, [class*="pagination"] li, [class*="pagination"] div, [class*="step"] li, [class*="step"] div'
                ];
                for (var d = 0; d < docs.length; d++) {
                    for (var si = 0; si < selectors.length; si++) {
                        try {
                            var els = docs[d].querySelectorAll(selectors[si]);
                            for (var i = 0; i < els.length; i++) {
                                var b = els[i];
                                if (b.disabled || isInsideOptionArea(b) || !isVisible(b)) continue;
                                var rect = b.getBoundingClientRect();
                                if (rect.width > 120 || rect.height > 84 || rect.width < 12 || rect.height < 12) continue;
                                var txt = (b.innerText || b.textContent || '').trim();
                                var m = txt.match(/^(\d{1,2})$/);
                                if (!m) {
                                    var aria = b.getAttribute('aria-label') || '';
                                    m = aria.match(/(?:Задание|Вопрос|Task|Question|Шаг)\s*(?:№\s*)?(\d{1,2})\b/i);
                                }
                                if (m && !map[m[1]]) {
                                    map[m[1]] = b;
                                }
                            }
                        } catch (e) {}
                    }
                }
                return map;
            }

            function findActiveStepNumber(docs) {
                var navMap = findStepNavMap(docs);
                var nums = Object.keys(navMap);
                for (var i = 0; i < nums.length; i++) {
                    var b = navMap[nums[i]];
                    var cls = ' ' + String(b.className || '').toLowerCase() + ' ';
                    if (b.getAttribute('aria-selected') === 'true' ||
                        b.getAttribute('aria-current') === 'true' ||
                        b.getAttribute('aria-current') === 'step' ||
                        b.getAttribute('aria-current') === 'page' ||
                        /active|current|selected/.test(cls)) {
                        return nums[i];
                    }
                }
                for (var d = 0; d < docs.length; d++) {
                    try {
                        var bodyTxt = (docs[d].body && (docs[d].body.innerText || docs[d].body.textContent)) || '';
                        var m = bodyTxt.match(/(?:Вопрос|Задание|Task|Question|Шаг)\s*(?:№\s*)?(\d{1,2})\s*(?:из|\/)/i);
                        if (m) return m[1];
                    } catch (e) {}
                }
                return null;
            }

            function resolveContainerForTask(item, containers, activeStepNum) {
                var targetNumStr = String(item.number || '').trim();
                if (containers.length === 1) {
                    if (activeStepNum && targetNumStr && targetNumStr !== activeStepNum && ANSWERS.length > 1) {
                        return null;
                    }
                    return containers[0];
                }
                for (var c = 0; c < containers.length; c++) {
                    var cont = containers[c];
                    var attrNum = cont.getAttribute('data-task-number') || cont.getAttribute('data-question-number') || '';
                    if (attrNum && attrNum.trim() === targetNumStr) return cont;
                    var headTxt = (cont.innerText || '').slice(0, 100);
                    var numRe = new RegExp('(?:^|\\b)(?:Задание|Вопрос|Task|№)\\s*' + targetNumStr + '(?:\\b|\\.|\\)|:)', 'i');
                    var bareRe = new RegExp('^\\s*' + targetNumStr + '[\\.)\\s:]');
                    if (targetNumStr && (numRe.test(headTxt) || bareRe.test(headTxt))) return cont;
                }
                var numIdx = (parseInt(targetNumStr, 10) || 1) - 1;
                return (numIdx >= 0 && numIdx < containers.length) ? containers[numIdx] : null;
            }

            function isCheckedNow(inp) {
                return Boolean(inp && (inp.checked || inp.getAttribute('aria-checked') === 'true' || inp.getAttribute('aria-selected') === 'true'));
            }

            function safeClickElement(el) {
                if (!el) return;
                try { if (el.scrollIntoView) el.scrollIntoView({ block: 'nearest', inline: 'nearest' }); } catch (e) {}
                try { el.click(); } catch (e) {}
            }

            function clickInputSafely(inp) {
                if (!inp) return false;
                var wasChecked = isCheckedNow(inp);
                if (wasChecked) return true;
                var rect = inp.getBoundingClientRect ? inp.getBoundingClientRect() : null;
                var target = inp;
                if (!rect || rect.width < 4 || rect.height < 4 || !isVisible(inp)) {
                    var wrapper = inp.closest && inp.closest('label, [role="radio"], [role="checkbox"], [class*="option"], [class*="Option"], [class*="variant"], [class*="Variant"], button, li');
                    if (wrapper) target = wrapper;
                }
                safeClickElement(target);
                if (!isCheckedNow(inp) && target === inp && inp.closest) {
                    var lbl = inp.closest('label');
                    if (lbl) safeClickElement(lbl);
                }
                return true;
            }

            function textMatchesNeedle(candidateTxt, needle) {
                if (!needle) return false;
                var raw = normalizeTxt(candidateTxt);
                var cleaned = stripOptPrefix(candidateTxt);
                var n = normalizeTxt(needle);
                if (!raw || !n) return false;
                return raw === n || cleaned === n || (n.length >= 2 && (raw.indexOf(n) !== -1 || cleaned.indexOf(n) !== -1));
            }

            function getInputLabelText(inp) {
                if (!inp) return '';
                var lbl = inp.closest ? inp.closest('label, [class*="option"], [class*="Option"], [class*="variant"], [class*="Variant"], li, [role="radio"], [role="checkbox"]') : null;
                if (lbl) return lbl.innerText || lbl.textContent || '';
                var id = inp.id;
                if (id && inp.ownerDocument) {
                    try {
                        var forLbl = inp.ownerDocument.querySelector('label[for="' + id + '"]');
                        if (forLbl) return forLbl.innerText || forLbl.textContent || '';
                    } catch (e) {}
                }
                return inp.getAttribute('aria-label') || inp.value || '';
            }

            function dedupOptionCards(container) {
                var raw = Array.from(container.querySelectorAll(
                    'label, [data-testid*="option"], [role="option"], [role="radio"], [role="checkbox"], [class*="option"]:not([class*="options"]):not([class*="OptionList"]), [class*="Option"]:not([class*="Options"]), [class*="variant"], [class*="Variant"]'
                ));
                var filtered = raw.filter(function(el) {
                    if (!isVisible(el)) return false;
                    var t = normalizeTxt(el.innerText || el.textContent || '');
                    return !/^(ответить|проверить|далее|следующ|назад|завершить|очистить|сброс)/.test(t);
                });
                return filtered.filter(function(el) {
                    for (var j = 0; j < filtered.length; j++) {
                        if (filtered[j] !== el && el.contains(filtered[j]) && filtered[j].tagName === 'LABEL') return false;
                    }
                    return true;
                });
            }

            function clickOptionByIndexOrText(container, token, clearOtherCheckboxes, wantedIndexSet, taskMeta) {
                var idx = letterToIndex(token);
                var resolvedText = (taskMeta && taskMeta.options && idx >= 0 && idx < taskMeta.options.length)
                    ? taskMeta.options[idx]
                    : '';
                var inputs = Array.from(container.querySelectorAll('input[type="radio"], input[type="checkbox"], [role="radio"], [role="checkbox"]'));

                if (clearOtherCheckboxes && inputs.length > 0) {
                    var wantedTexts = [];
                    if (wantedIndexSet && taskMeta && taskMeta.options) {
                        for (var wi = 0; wi < wantedIndexSet.length; wi++) {
                            var wIdx = wantedIndexSet[wi];
                            if (wIdx >= 0 && wIdx < taskMeta.options.length) wantedTexts.push(taskMeta.options[wIdx]);
                        }
                    }
                    for (var r = 0; r < inputs.length; r++) {
                        var inp = inputs[r];
                        var isCb = inp.type === 'checkbox' || inp.getAttribute('role') === 'checkbox';
                        if (!isCb || !isCheckedNow(inp)) continue;
                        var keepByIdx = wantedIndexSet && wantedIndexSet.indexOf(r) !== -1;
                        var inpTxt = getInputLabelText(inp);
                        var keepByTxt = wantedTexts.some(function(wt) { return textMatchesNeedle(inpTxt, wt); });
                        if (!keepByIdx && !keepByTxt) {
                            safeClickElement(inp.closest('label') || inp);
                        }
                    }
                }

                // 1. Prefer matching captured MESH option text across inputs or option cards
                if (resolvedText) {
                    for (var ii = 0; ii < inputs.length; ii++) {
                        if (textMatchesNeedle(getInputLabelText(inputs[ii]), resolvedText)) {
                            return clickInputSafely(inputs[ii]);
                        }
                    }
                    var cardsByResolved = dedupOptionCards(container);
                    for (var ci = 0; ci < cardsByResolved.length; ci++) {
                        if (textMatchesNeedle(cardsByResolved[ci].innerText || cardsByResolved[ci].textContent || '', resolvedText)) {
                            safeClickElement(cardsByResolved[ci]);
                            return true;
                        }
                    }
                }

                // 2. Match by option index on native/ARIA inputs
                if (idx >= 0 && idx < inputs.length) {
                    return clickInputSafely(inputs[idx]);
                }

                // 3. Match by raw token text on inputs
                for (var ti = 0; ti < inputs.length; ti++) {
                    if (textMatchesNeedle(getInputLabelText(inputs[ti]), token)) {
                        return clickInputSafely(inputs[ti]);
                    }
                }

                // 4. Match option cards by index or text
                var clickableOpts = dedupOptionCards(container);
                if (idx >= 0 && idx < clickableOpts.length) {
                    safeClickElement(clickableOpts[idx]);
                    return true;
                }
                var needle = normalizeTxt(token);
                if (needle) {
                    var pool = clickableOpts.length > 0
                        ? clickableOpts
                        : Array.from(container.querySelectorAll('button, div[role="button"], li'));
                    for (var j = 0; j < pool.length; j++) {
                        if (!isVisible(pool[j])) continue;
                        var txt = pool[j].innerText || pool[j].textContent || '';
                        if (textMatchesNeedle(txt, needle)) {
                            safeClickElement(pool[j]);
                            return true;
                        }
                    }
                }
                return false;
            }

            function selectDropdownValue(sel, valTok, gapOptions) {
                if (!sel || !sel.options) return false;
                var optIdx = letterToIndex(valTok);
                var resolvedText = (gapOptions && optIdx >= 0 && optIdx < gapOptions.length) ? gapOptions[optIdx] : '';
                if (resolvedText) {
                    for (var ri = 0; ri < sel.options.length; ri++) {
                        if (textMatchesNeedle(sel.options[ri].text || '', resolvedText)) {
                            sel.selectedIndex = ri;
                            sel.dispatchEvent(new Event('change', { bubbles: true }));
                            return true;
                        }
                    }
                }
                var offset = (sel.options.length > 1 && (!sel.options[0].value || /выбер|---/i.test(sel.options[0].text))) ? 1 : 0;
                if (optIdx >= 0 && optIdx + offset < sel.options.length) {
                    sel.selectedIndex = optIdx + offset;
                    sel.dispatchEvent(new Event('change', { bubbles: true }));
                    return true;
                }
                var needle = normalizeTxt(valTok);
                for (var oi = 0; oi < sel.options.length; oi++) {
                    if (textMatchesNeedle(sel.options[oi].text || '', needle)) {
                        sel.selectedIndex = oi;
                        sel.dispatchEvent(new Event('change', { bubbles: true }));
                        return true;
                    }
                }
                return false;
            }

            function collectDropdownMenuOptions(combo) {
                var targetDocs = [];
                if (combo && combo.ownerDocument) targetDocs.push(combo.ownerDocument);
                if (targetDocs.indexOf(document) === -1) targetDocs.push(document);
                var opts = [];
                var sel = '[role="option"], [role="listbox"] > *, [class*="menu-item"], [class*="MenuItem"], [class*="Select__option"], [class*="select__option"], [class*="dropdown"] li, [class*="Dropdown"] li';
                for (var d = 0; d < targetDocs.length; d++) {
                    try {
                        var found = targetDocs[d].querySelectorAll(sel);
                        for (var i = 0; i < found.length; i++) {
                            if (isVisible(found[i]) && opts.indexOf(found[i]) === -1) {
                                opts.push(found[i]);
                            }
                        }
                    } catch (e) {}
                }
                return opts;
            }

            function pickCustomComboOption(opts, valTok, resolvedText) {
                if (!opts || opts.length === 0) return false;
                if (resolvedText) {
                    for (var ri = 0; ri < opts.length; ri++) {
                        if (textMatchesNeedle(opts[ri].innerText || opts[ri].textContent || '', resolvedText)) {
                            safeClickElement(opts[ri]);
                            return true;
                        }
                    }
                }
                var idx = letterToIndex(valTok);
                if (idx >= 0 && idx < opts.length) {
                    safeClickElement(opts[idx]);
                    return true;
                }
                var needle = normalizeTxt(valTok);
                for (var oi = 0; oi < opts.length; oi++) {
                    if (textMatchesNeedle(opts[oi].innerText || opts[oi].textContent || '', needle)) {
                        safeClickElement(opts[oi]);
                        return true;
                    }
                }
                return false;
            }

            function selectCustomComboboxAsync(combo, valTok, gapOptions, done) {
                if (!combo) { done(false); return; }
                var optIdx = letterToIndex(valTok);
                var resolvedText = (gapOptions && optIdx >= 0 && optIdx < gapOptions.length) ? gapOptions[optIdx] : '';
                safeClickElement(combo);
                var opts = collectDropdownMenuOptions(combo);
                if (opts.length > 0) {
                    done(pickCustomComboOption(opts, valTok, resolvedText));
                    return;
                }
                setTimeout(function() {
                    var delayedOpts = collectDropdownMenuOptions(combo);
                    done(pickCustomComboOption(delayedOpts, valTok, resolvedText));
                }, 80);
            }

            function tryPairClickMatching(container, pairs, taskMeta) {
                var leftPool = Array.from(container.querySelectorAll(
                    '[class*="source"] [class*="item"], [class*="left"] [class*="item"], [class*="match-left"] > *, [data-testid*="source"], [class*="Left"] [class*="Item"]'
                )).filter(isVisible);
                var rightPool = Array.from(container.querySelectorAll(
                    '[class*="target"] [class*="item"], [class*="right"] [class*="item"], [class*="match-right"] > *, [data-testid*="target"], [class*="Right"] [class*="Item"]'
                )).filter(isVisible);
                if (leftPool.length === 0 || rightPool.length === 0) return 0;
                var hits = 0;
                for (var i = 0; i < pairs.length; i++) {
                    var pr = pairs[i];
                    var lIdx = (parseInt(pr.left, 10) || (letterToIndex(pr.left) + 1) || (i + 1)) - 1;
                    var leftEl = (lIdx >= 0 && lIdx < leftPool.length) ? leftPool[lIdx] : null;
                    if (!leftEl && taskMeta && taskMeta.left && lIdx >= 0 && lIdx < taskMeta.left.length) {
                        leftEl = leftPool.find(function(el) {
                            return textMatchesNeedle(el.innerText || el.textContent || '', taskMeta.left[lIdx]);
                        });
                    }
                    if (!leftEl) continue;

                    var rIdx = letterToIndex(pr.right);
                    var resolvedR = (taskMeta && taskMeta.right && rIdx >= 0 && rIdx < taskMeta.right.length) ? taskMeta.right[rIdx] : '';
                    var rTarget = null;
                    if (resolvedR) {
                        rTarget = rightPool.find(function(el) {
                            return textMatchesNeedle(el.innerText || el.textContent || '', resolvedR);
                        });
                    }
                    if (!rTarget && rIdx >= 0 && rIdx < rightPool.length) rTarget = rightPool[rIdx];
                    if (!rTarget) {
                        rTarget = rightPool.find(function(el) {
                            return textMatchesNeedle(el.innerText || el.textContent || '', pr.right);
                        });
                    }
                    if (rTarget) {
                        safeClickElement(leftEl);
                        safeClickElement(rTarget);
                        hits++;
                    }
                }
                return hits;
            }

            function tryGroupsFill(container, values, taskMeta) {
                var parsedGroups = [];
                for (var vi = 0; vi < values.length; vi++) {
                    var v = String(values[vi] || '').trim();
                    var colonIdx = v.indexOf(':');
                    if (colonIdx <= 0) continue;
                    var groupName = v.slice(0, colonIdx).trim();
                    var itemsPart = v.slice(colonIdx + 1).trim();
                    if (!groupName || !itemsPart) continue;
                    var itemsList = itemsPart.split(',').map(function(s) { return s.trim(); }).filter(Boolean);
                    if (itemsList.length > 0) {
                        parsedGroups.push({ group: groupName, items: itemsList });
                    }
                }
                if (parsedGroups.length === 0) return 0;

                var zonePool = Array.from(container.querySelectorAll(
                    '[class*="group" i], [class*="category" i], [class*="bucket" i], [class*="column" i], [data-group], [role="tab"]'
                )).filter(isVisible);
                var chipPool = Array.from(container.querySelectorAll(
                    '[draggable="true"], [data-rbd-draggable-id], [class*="item" i], [class*="chip" i], [class*="word" i], button, [role="button"]'
                )).filter(function(el) {
                    if (!isVisible(el)) return false;
                    var t = normalizeTxt(el.innerText || el.textContent || '');
                    return t.length > 0 && !/^(ответить|проверить|далее|очистить|сброс)$/.test(t);
                });

                var hits = 0;
                for (var gi = 0; gi < parsedGroups.length; gi++) {
                    var grp = parsedGroups[gi];
                    var grpIdx = letterToIndex(grp.group);
                    var grpResolved = (taskMeta && taskMeta.groups && grpIdx >= 0 && grpIdx < taskMeta.groups.length)
                        ? taskMeta.groups[grpIdx] : grp.group;
                    var zoneEl = zonePool.find(function(z) {
                        return textMatchesNeedle(z.innerText || z.textContent || '', grpResolved);
                    });
                    if (!zoneEl && grpIdx >= 0 && grpIdx < zonePool.length) {
                        zoneEl = zonePool[grpIdx];
                    }
                    if (!zoneEl) continue;

                    for (var ii = 0; ii < grp.items.length; ii++) {
                        var itemTok = grp.items[ii];
                        var itemEl = chipPool.find(function(ch) {
                            return textMatchesNeedle(ch.innerText || ch.textContent || '', itemTok);
                        });
                        if (itemEl && itemEl !== zoneEl) {
                            safeClickElement(zoneEl);
                            safeClickElement(itemEl);
                            safeClickElement(zoneEl);
                            hits++;
                        }
                    }
                }
                return hits;
            }

            function tryWordBankOrGapFill(container, values, taskMeta) {
                var chips = Array.from(container.querySelectorAll(
                    '[class*="word" i], [class*="chip" i], [class*="tag" i], [draggable="true"], [data-rbd-draggable-id], [class*="bank" i] button, [class*="pool" i] button'
                )).filter(function(el) {
                    if (!isVisible(el)) return false;
                    var t = normalizeTxt(el.innerText || el.textContent || '');
                    return t.length > 0 && !/^(очистить|сброс|ответить|проверить|далее|завершить)$/.test(t);
                });
                var slots = Array.from(container.querySelectorAll(
                    '[class*="gap" i], [class*="blank" i], [class*="slot" i], [class*="drop" i], [data-gap], [data-blank]'
                )).filter(function(el) {
                    return isVisible(el) && !chips.some(function(ch) { return ch === el || ch.contains(el); });
                });
                if (chips.length === 0 && slots.length === 0) return 0;

                var used = [];
                var hits = 0;
                for (var k = 0; k < values.length; k++) {
                    var tok = values[k];
                    var idx = letterToIndex(tok);
                    var gapOpts = (taskMeta && taskMeta.gaps && taskMeta.gaps[k]) || (taskMeta && taskMeta.options) || null;
                    var targetText = (gapOpts && idx >= 0 && idx < gapOpts.length) ? gapOpts[idx] : tok;

                    if (k < slots.length) {
                        var slotInput = slots[k].matches && slots[k].matches('input, textarea')
                            ? slots[k]
                            : (slots[k].querySelector ? slots[k].querySelector('input, textarea') : null);
                        if (slotInput && isVisible(slotInput)) {
                            if (setNativeValue(slotInput, targetText)) {
                                hits++;
                                continue;
                            }
                        }
                    }

                    var chip = null;
                    for (var c = 0; c < chips.length; c++) {
                        if (used.indexOf(chips[c]) !== -1) continue;
                        var chTxt = chips[c].innerText || chips[c].textContent || '';
                        if (textMatchesNeedle(chTxt, targetText) || textMatchesNeedle(chTxt, tok)) {
                            chip = chips[c];
                            break;
                        }
                    }
                    if (!chip && idx >= 0 && idx < chips.length && used.indexOf(chips[idx]) === -1) {
                        chip = chips[idx];
                    }
                    if (chip) {
                        used.push(chip);
                        if (k < slots.length) safeClickElement(slots[k]);
                        safeClickElement(chip);
                        if (k < slots.length && (slots[k].innerText || '').trim() === '') {
                            safeClickElement(slots[k]);
                        }
                        hits++;
                    }
                }
                return hits;
            }

            function fillOneTaskAsync(container, item, taskMeta, done) {
                if (!container || !item) { done(0); return; }
                var textInputs = Array.from(container.querySelectorAll('input[type="text"], input[type="number"], input[type="search"], input[type="tel"], input:not([type]), textarea'))
                    .filter(function(el) {
                        var t = String(el.type || '').toLowerCase();
                        return t !== 'radio' && t !== 'checkbox' && t !== 'hidden' && t !== 'submit' && t !== 'button' && isVisible(el);
                    });
                var selects = Array.from(container.querySelectorAll('select')).filter(isVisible);
                var comboboxes = Array.from(container.querySelectorAll('[role="combobox"], [aria-haspopup="listbox"], [class*="Select__control"], [class*="select__control"]')).filter(isVisible);
                var editables = Array.from(container.querySelectorAll('[contenteditable="true"]')).filter(isVisible);
                var optionInputs = Array.from(container.querySelectorAll('input[type="radio"], input[type="checkbox"], [role="radio"], [role="checkbox"]'));

                if (item.pairs && item.pairs.length > 0) {
                    if (selects.length > 0) {
                        var pairHits = 0;
                        for (var pIdx = 0; pIdx < item.pairs.length; pIdx++) {
                            var pr = item.pairs[pIdx];
                            var selIndex = (parseInt(pr.left, 10) || (letterToIndex(pr.left) + 1) || (pIdx + 1)) - 1;
                            if (selIndex >= 0 && selIndex < selects.length) {
                                var gOpts = (taskMeta && taskMeta.right) || (taskMeta && taskMeta.gaps && taskMeta.gaps[selIndex]) || null;
                                if (selectDropdownValue(selects[selIndex], pr.right, gOpts)) pairHits++;
                            }
                        }
                        if (pairHits > 0) { done(pairHits); return; }
                    }
                    if (comboboxes.length > 0) {
                        var cpIdx = 0;
                        var cbPairHits = 0;
                        function nextPairCombo() {
                            if (cpIdx >= item.pairs.length) {
                                if (cbPairHits > 0) { done(cbPairHits); return; }
                                done(tryPairClickMatching(container, item.pairs, taskMeta));
                                return;
                            }
                            var cpr = item.pairs[cpIdx++];
                            var cbIndex = (parseInt(cpr.left, 10) || (letterToIndex(cpr.left) + 1) || cpIdx) - 1;
                            if (cbIndex >= 0 && cbIndex < comboboxes.length) {
                                var rOpts = (taskMeta && taskMeta.right) || (taskMeta && taskMeta.gaps && taskMeta.gaps[cbIndex]) || null;
                                selectCustomComboboxAsync(comboboxes[cbIndex], cpr.right, rOpts, function(ok) {
                                    if (ok) cbPairHits++;
                                    setTimeout(nextPairCombo, 40);
                                });
                            } else {
                                nextPairCombo();
                            }
                        }
                        nextPairCombo();
                        return;
                    }
                    done(tryPairClickMatching(container, item.pairs, taskMeta));
                    return;
                }

                if (!item.values || item.values.length === 0) {
                    done(0);
                    return;
                }

                var allLetters = item.values.every(function(v) { return letterToIndex(v) >= 0; });
                var wantedIndexes = allLetters ? item.values.map(letterToIndex).filter(function(x) { return x >= 0; }) : null;

                if (optionInputs.length > 0 && (textInputs.length === 0 || allLetters)) {
                    var optHits = 0;
                    for (var vIdx = 0; vIdx < item.values.length; vIdx++) {
                        if (clickOptionByIndexOrText(container, item.values[vIdx], vIdx === 0, wantedIndexes, taskMeta)) optHits++;
                    }
                    done(optHits);
                    return;
                }

                if (selects.length > 0 && textInputs.length > 0 && item.values.length > 1) {
                    var mixed = Array.from(container.querySelectorAll('select, input[type="text"], input[type="number"], input[type="search"], input[type="tel"], input:not([type]), textarea'))
                        .filter(function(el) {
                            if (!isVisible(el)) return false;
                            if (el.tagName === 'SELECT') return true;
                            var t = String(el.type || '').toLowerCase();
                            return t !== 'radio' && t !== 'checkbox' && t !== 'hidden' && t !== 'submit' && t !== 'button';
                        });
                    var mixHits = 0;
                    var selCursor = 0;
                    for (var mIdx = 0; mIdx < Math.min(mixed.length, item.values.length); mIdx++) {
                        var ctrl = mixed[mIdx];
                        if (ctrl.tagName === 'SELECT') {
                            var mGapOpts = (taskMeta && taskMeta.gaps && taskMeta.gaps[selCursor]) || (taskMeta && taskMeta.options) || null;
                            if (selectDropdownValue(ctrl, item.values[mIdx], mGapOpts)) mixHits++;
                            selCursor++;
                        } else if (setNativeValue(ctrl, item.values[mIdx])) {
                            mixHits++;
                        }
                    }
                    done(mixHits);
                    return;
                }

                if (selects.length > 0) {
                    var selHits = 0;
                    for (var sIdx = 0; sIdx < Math.min(selects.length, item.values.length); sIdx++) {
                        var gapOpts = (taskMeta && taskMeta.gaps && taskMeta.gaps[sIdx]) || (taskMeta && taskMeta.options) || null;
                        if (selectDropdownValue(selects[sIdx], item.values[sIdx], gapOpts)) selHits++;
                    }
                    done(selHits);
                    return;
                }

                if (comboboxes.length > 0) {
                    var cIdx = 0;
                    var cbHits = 0;
                    var maxCb = Math.min(comboboxes.length, item.values.length);
                    function nextCombo() {
                        if (cIdx >= maxCb) {
                            done(cbHits);
                            return;
                        }
                        var curIdx = cIdx++;
                        var cbGapOpts = (taskMeta && taskMeta.gaps && taskMeta.gaps[curIdx]) || (taskMeta && taskMeta.options) || null;
                        selectCustomComboboxAsync(comboboxes[curIdx], item.values[curIdx], cbGapOpts, function(ok) {
                            if (ok) cbHits++;
                            setTimeout(nextCombo, 40);
                        });
                    }
                    nextCombo();
                    return;
                }

                if (textInputs.length > 0) {
                    var txtHits = 0;
                    if (textInputs.length === 1 && item.raw && item.values.length > 1 && item.raw.indexOf(';') === -1 && item.raw.indexOf('|') === -1) {
                        if (setNativeValue(textInputs[0], item.raw)) txtHits++;
                    } else {
                        for (var tIdx = 0; tIdx < Math.min(textInputs.length, item.values.length); tIdx++) {
                            if (setNativeValue(textInputs[tIdx], item.values[tIdx])) txtHits++;
                        }
                    }
                    done(txtHits);
                    return;
                }

                if (editables.length > 0) {
                    var edHits = 0;
                    for (var eIdx = 0; eIdx < Math.min(editables.length, item.values.length); eIdx++) {
                        if (setNativeValue(editables[eIdx], item.values[eIdx])) edHits++;
                    }
                    done(edHits);
                    return;
                }

                var hasGroupPairs = item.values.some(function(v) { return String(v || '').indexOf(':') > 0; });
                if (hasGroupPairs) {
                    var grpHits = tryGroupsFill(container, item.values, taskMeta);
                    if (grpHits > 0) {
                        done(grpHits);
                        return;
                    }
                }

                var fallbackHits = 0;
                for (var k = 0; k < item.values.length; k++) {
                    if (clickOptionByIndexOrText(container, item.values[k], k === 0, wantedIndexes, taskMeta)) fallbackHits++;
                }
                if (fallbackHits > 0) {
                    done(fallbackHits);
                    return;
                }
                done(tryWordBankOrGapFill(container, item.values, taskMeta));
            }

            var reported = false;
            var totalFilled = 0;
            function finishAutofill() {
                if (reported) return;
                reported = true;
                if (window.MeshCdzBridge && typeof window.MeshCdzBridge.onAutofillCompleted === 'function') {
                    window.MeshCdzBridge.onAutofillCompleted(NONCE, totalFilled, ANSWERS.length);
                }
            }

            function isConfirmButtonInteractive(btn) {
                if (!btn || btn.disabled) return false;
                if (btn.getAttribute && btn.getAttribute('aria-disabled') === 'true') return false;
                var rect = btn.getBoundingClientRect ? btn.getBoundingClientRect() : null;
                if (!rect || rect.width <= 0 || rect.height <= 0) return false;
                var doc = btn.ownerDocument || document;
                var win = doc.defaultView || window;
                try {
                    var st = win.getComputedStyle(btn);
                    if (st && (st.display === 'none' || st.visibility === 'hidden' || parseFloat(st.opacity || '1') <= 0.05)) {
                        return false;
                    }
                } catch (e) {}
                return true;
            }

            function findPerTaskConfirmButton(container, docs) {
                var confirmPositive = ['ответить', 'подтвердить ответ', 'подтвердить', 'сохранить ответ', 'сохранить', 'принять', 'проверить'];
                var confirmExclude = ['заверш', 'законч', 'сдать', 'отмен', 'назад', 'далее', 'следующ', 'предыдущ', 'пропуск', 'пропуст', 'очист', 'сброс', 'подсказ', 'выйт', 'выход', 'закры'];
                var scopes = [];
                if (container && container.querySelectorAll && container !== document.body) {
                    scopes.push({ root: container, inCard: true });
                }
                for (var di = 0; di < docs.length; di++) {
                    if (docs[di] && docs[di] !== container) {
                        scopes.push({ root: docs[di], inCard: false });
                    }
                }
                var bestBtn = null;
                var bestScore = -1;
                for (var si = 0; si < scopes.length; si++) {
                    var scope = scopes[si];
                    var candidates = scope.root.querySelectorAll('button, [role="button"], input[type="submit"]');
                    for (var ci = 0; ci < candidates.length; ci++) {
                        var btn = candidates[ci];
                        if (!isConfirmButtonInteractive(btn)) continue;
                        var txt = normalizeTxt(btn.innerText || btn.value || btn.textContent || btn.getAttribute('aria-label') || '');
                        if (!txt || txt.length > 48) continue;
                        var blocked = confirmExclude.some(function(ex) { return txt.indexOf(ex) !== -1; });
                        if (blocked) continue;
                        var score = -1;
                        for (var pi = 0; pi < confirmPositive.length; pi++) {
                            var kw = confirmPositive[pi];
                            if (txt === kw) {
                                score = 100 - pi;
                                break;
                            } else if (txt.indexOf(kw) === 0 || txt.indexOf(' ' + kw) !== -1) {
                                score = Math.max(score, 60 - pi);
                            }
                        }
                        if (score < 0) continue;
                        if (scope.inCard) score += 30;
                        if (score > bestScore) {
                            bestScore = score;
                            bestBtn = btn;
                        }
                    }
                }
                return bestBtn;
            }

            function maybeConfirmTaskAndContinue(container, filledCnt, nextFn) {
                if (!CONFIRM_ANSWERS || filledCnt <= 0) {
                    nextFn();
                    return;
                }
                setTimeout(function() {
                    var btn = findPerTaskConfirmButton(container, collectDocs());
                    if (btn) {
                        safeClickElement(btn);
                        setTimeout(nextFn, 170);
                    } else {
                        nextFn();
                    }
                }, 95);
            }

            try {
                var taskMetaByNum = extractCapturedTaskMap();
                var docs = collectDocs();
                var containers = findTaskContainers(docs);
                var stepNavMap = findStepNavMap(docs);
                var activeStepNum = findActiveStepNumber(docs);
                var navKeys = Object.keys(stepNavMap);
                var isPaginatedSingleView = (containers.length <= 1 && navKeys.length >= 2 && ANSWERS.length > 1);

                if (isPaginatedSingleView) {
                    var orderedQueue = [];
                    var deferred = [];
                    for (var qi = 0; qi < ANSWERS.length; qi++) {
                        var qNum = String(ANSWERS[qi].number || '').trim();
                        if (activeStepNum && qNum === activeStepNum) {
                            orderedQueue.push(ANSWERS[qi]);
                        } else {
                            deferred.push(ANSWERS[qi]);
                        }
                    }
                    for (var di = 0; di < deferred.length; di++) orderedQueue.push(deferred[di]);

                    var stepCursor = 0;
                    var switchedTabs = false;
                    function processNextPageTask() {
                        if (stepCursor >= orderedQueue.length) {
                            if (switchedTabs && activeStepNum && stepNavMap[activeStepNum]) {
                                safeClickElement(stepNavMap[activeStepNum]);
                                setTimeout(finishAutofill, 120);
                            } else {
                                finishAutofill();
                            }
                            return;
                        }
                        var item = orderedQueue[stepCursor++];
                        var tNum = String(item.number || '').trim();
                        var curDocs = collectDocs();
                        var curStep = findActiveStepNumber(curDocs);
                        var curMeta = taskMetaByNum[tNum] || null;

                        var freshNav = findStepNavMap(curDocs);
                        var tabBtn = freshNav[tNum] || stepNavMap[tNum];

                        if (curStep === tNum || (!tabBtn && !curStep)) {
                            var curContainers = findTaskContainers(curDocs);
                            var targetCont = resolveContainerForTask(item, curContainers, curStep) || curContainers[0] || null;
                            fillOneTaskAsync(targetCont, item, curMeta, function(cnt) {
                                totalFilled += cnt;
                                maybeConfirmTaskAndContinue(targetCont, cnt, processNextPageTask);
                            });
                            return;
                        }

                        if (!tabBtn) {
                            processNextPageTask();
                            return;
                        }
                        switchedTabs = true;
                        safeClickElement(tabBtn);
                        setTimeout(function() {
                            var nextDocs = collectDocs();
                            var nextStep = findActiveStepNumber(nextDocs);
                            var nextContainers = findTaskContainers(nextDocs);
                            var nextCont = resolveContainerForTask(item, nextContainers, nextStep) || nextContainers[0] || null;
                            fillOneTaskAsync(nextCont, item, curMeta, function(cnt) {
                                totalFilled += cnt;
                                maybeConfirmTaskAndContinue(nextCont, cnt, function() {
                                    setTimeout(processNextPageTask, 60);
                                });
                            });
                        }, 220);
                    }
                    processNextPageTask();
                } else {
                    var syncCursor = 0;
                    function processNextFlatTask() {
                        if (syncCursor >= ANSWERS.length) {
                            finishAutofill();
                            return;
                        }
                        var item = ANSWERS[syncCursor++];
                        var tNum = String(item.number || '').trim();
                        var container = resolveContainerForTask(item, containers, activeStepNum);
                        var meta = taskMetaByNum[tNum] || null;
                        fillOneTaskAsync(container, item, meta, function(cnt) {
                            totalFilled += cnt;
                            maybeConfirmTaskAndContinue(container, cnt, processNextFlatTask);
                        });
                    }
                    processNextFlatTask();
                }
            } catch (e) {
                finishAutofill();
            }
        })();
    """.trimIndent()
}

fun buildCdzAutoFinishJs(nonce: String): String {
    val safeNonce = CdzAnswerParser.quoteJsString(nonce)
    return """
        (function() {
            var NONCE = $safeNonce;
            var initialKeywords = [
                'завершить тест', 'завершить тестирование', 'закончить тест', 'завершить работу',
                'отправить тест', 'сдать тест', 'сдать работу', 'проверить тест',
                'завершить', 'закончить', 'отправить', 'сдать'
            ];
            var confirmKeywords = [
                'подтверд', 'да, заверш', 'да, законч', 'да, отправ', 'да, сдать',
                'продолжить заверш', 'завершить тест', 'завершить тестирование',
                'завершить работу', 'завершить', 'закончить', 'отправить', 'сдать',
                'готово', 'да', 'ok', 'ок'
            ];
            var excludeKeywords = [
                'отмен', 'назад', 'закрыть', 'повтор', 'очист', 'сброс',
                'вернуться', 'остаться', 'продолжить тест', 'продолжить выполн',
                'не заверш', 'нет'
            ];

            function collectAllDocs() {
                var docs = [];
                var visitedWins = [];
                function visit(win, depth) {
                    if (!win || depth > 3 || visitedWins.indexOf(win) !== -1) return;
                    visitedWins.push(win);
                    try {
                        if (win.document) docs.push(win.document);
                        var frames = win.document ? win.document.querySelectorAll('iframe') : [];
                        for (var i = 0; i < frames.length; i++) {
                            try {
                                if (frames[i].contentWindow && frames[i].contentDocument) {
                                    visit(frames[i].contentWindow, depth + 1);
                                }
                            } catch (e) {}
                        }
                    } catch (e) {}
                }
                visit(window, 0);
                return docs;
            }

            function isVisibleAndEnabled(el) {
                if (!el || el.disabled) return false;
                if (el.getAttribute && el.getAttribute('aria-disabled') === 'true') return false;
                var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                if (!rect || rect.width <= 0 || rect.height <= 0) return false;
                var doc = el.ownerDocument || document;
                var win = doc.defaultView || window;
                try {
                    var st = win.getComputedStyle(el);
                    if (st && (st.display === 'none' || st.visibility === 'hidden' || parseFloat(st.opacity || '1') <= 0.05)) {
                        return false;
                    }
                } catch (e) {}
                return true;
            }

            function getBtnText(btn) {
                return String(
                    btn.innerText || btn.value || btn.textContent ||
                    (btn.getAttribute ? (btn.getAttribute('aria-label') || btn.getAttribute('title')) : '') || ''
                ).replace(/\s+/g, ' ').trim().toLowerCase();
            }

            function findModalRoot(el) {
                try {
                    return el.closest('[role="dialog"], [role="alertdialog"], [aria-modal="true"], [class*="modal" i], [class*="Modal"], [class*="dialog" i], [class*="Dialog"], [class*="popup" i], [class*="Popup"], [class*="confirm" i], [class*="Confirm"]');
                } catch (e) {
                    return null;
                }
            }

            function getModalContextSignature() {
                var docs = collectAllDocs();
                var parts = [];
                for (var di = 0; di < docs.length; di++) {
                    var modals = docs[di].querySelectorAll('[role="dialog"], [role="alertdialog"], [aria-modal="true"], [class*="modal" i], [class*="Modal"], [class*="dialog" i], [class*="Dialog"]');
                    for (var mi = 0; mi < modals.length; mi++) {
                        var m = modals[mi];
                        var rect = m.getBoundingClientRect ? m.getBoundingClientRect() : null;
                        if (rect && rect.width > 0 && rect.height > 0) {
                            parts.push((m.innerText || m.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 120));
                        }
                    }
                }
                return parts.join('|');
            }

            function simulateClick(btn) {
                try {
                    if (typeof btn.scrollIntoView === 'function') {
                        btn.scrollIntoView({ block: 'center', inline: 'nearest' });
                    }
                } catch (e) {}
                try {
                    var doc = btn.ownerDocument || document;
                    var win = doc.defaultView || window;
                    ['pointerdown', 'mousedown', 'pointerup', 'mouseup', 'click'].forEach(function(type) {
                        try {
                            btn.dispatchEvent(new win.MouseEvent(type, { bubbles: true, cancelable: true, view: win }));
                        } catch (e) {}
                    });
                } catch (e) {}
                try { btn.click(); } catch (e) {}
            }

            function findBestButton(phase, lastBtn, lastModalSig, curModalSig) {
                var docs = collectAllDocs();
                var keywords = (phase === 0) ? initialKeywords : confirmKeywords;
                var best = null;
                var bestScore = -1;
                var modalSame = (curModalSig === lastModalSig);

                for (var di = 0; di < docs.length; di++) {
                    var btns = docs[di].querySelectorAll('button, [role="button"], input[type="submit"], a[role="button"]');
                    for (var bi = 0; bi < btns.length; bi++) {
                        var btn = btns[bi];
                        if (!isVisibleAndEnabled(btn)) continue;
                        if (btn === lastBtn && modalSame) continue;

                        var text = getBtnText(btn);
                        if (!text || text.length > 64) continue;
                        if (excludeKeywords.some(function(ex) { return text.indexOf(ex) !== -1; })) continue;
                        if (text === 'ответить' || text === 'сохранить ответ') continue;

                        var inModal = !!findModalRoot(btn);
                        if (phase > 0 && curModalSig && !inModal) continue;

                        var tid = String(btn.getAttribute ? (btn.getAttribute('data-testid') || '') : '').toLowerCase();
                        var score = -1;
                        for (var ki = 0; ki < keywords.length; ki++) {
                            var kw = keywords[ki];
                            if (text === kw) {
                                score = 200 - ki * 4;
                                break;
                            } else if (text.indexOf(kw) === 0 || text.indexOf(' ' + kw) !== -1 || text.indexOf(kw) !== -1) {
                                score = Math.max(score, 120 - ki * 4);
                            }
                        }
                        if (score < 0 && tid && (tid.indexOf('finish') !== -1 || tid.indexOf('confirm') !== -1 || (inModal && tid.indexOf('submit') !== -1))) {
                            score = 80;
                        }
                        if (score < 0) continue;
                        if (inModal) score += 150;
                        if (score > bestScore) {
                            bestScore = score;
                            best = btn;
                        }
                    }
                }
                return best;
            }

            function finishReport(triggered) {
                if (window.MeshCdzBridge && typeof window.MeshCdzBridge.onAutoFinishResult === 'function') {
                    window.MeshCdzBridge.onAutoFinishResult(NONCE, !!triggered);
                }
            }

            var clicksDone = 0;
            var maxClicks = 5;
            var ticks = 0;
            var maxTicks = 18;
            var quietPolls = 0;
            var lastClickedBtn = null;
            var lastModalSig = '';

            function runStep() {
                ticks++;
                var curModalSig = getModalContextSignature();
                var candidate = findBestButton(clicksDone, lastClickedBtn, lastModalSig, curModalSig);
                if (candidate) {
                    lastClickedBtn = candidate;
                    lastModalSig = curModalSig;
                    simulateClick(candidate);
                    clicksDone++;
                    quietPolls = 0;
                } else {
                    quietPolls++;
                }

                if (clicksDone === 0 && ticks >= 2) {
                    finishReport(false);
                    return;
                }
                if (clicksDone >= maxClicks || (clicksDone >= 3 && quietPolls >= 2) || (clicksDone >= 1 && quietPolls >= 4) || ticks >= maxTicks) {
                    finishReport(clicksDone > 0);
                    return;
                }
                setTimeout(runStep, 420);
            }

            runStep();
        })();
    """.trimIndent()
}

fun formatTimerDuration(totalSeconds: Int): String {
    val clamped = totalSeconds.coerceAtLeast(0)
    val mins = clamped / 60
    val secs = clamped % 60
    return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
}

@Composable
fun CdzAnswerAutofillDialog(
    initialText: String,
    onReadClipboard: () -> String,
    onOpenWebChat: (() -> Unit)? = null,
    isNormalizingWithAi: Boolean = false,
    onNormalizeWithAi: ((String) -> Unit)? = null,
    defaultConfirmAnswers: Boolean = true,
    onApplyAnswers: (List<ParsedCdzAnswer>, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var inputText by remember(initialText) { mutableStateOf(initialText) }
    var confirmAnswers by remember(defaultConfirmAnswers) { mutableStateOf(defaultConfirmAnswers) }
    val parsed = remember(inputText) { CdzAnswerParser.parseAnswers(inputText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text("Подстановка ответов", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Вставьте ответы в формате «1) a», «2) b, c», «3) 42» или JSON. После подстановки проверьте форму перед отправкой.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedButton(
                    onClick = {
                        val clip = onReadClipboard()
                        if (clip.isNotBlank()) inputText = clip
                    },
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Вставить из буфера обмена")
                }

                if (onNormalizeWithAi != null) {
                    FilledTonalButton(
                        onClick = { onNormalizeWithAi(inputText) },
                        enabled = inputText.isNotBlank() && !isNormalizingWithAi,
                        shape = PillShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isNormalizingWithAi) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isNormalizingWithAi) "Подогнать под МЭШ..." else "Подогнать ИИ под поля МЭШ (без ключа)")
                    }
                }

                if (onOpenWebChat != null) {
                    OutlinedButton(
                        onClick = onOpenWebChat,
                        shape = PillShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Решить в веб-чате без ключа")
                    }
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    label = { Text("Список ответов") },
                    placeholder = { Text("1) a\n2) b, c\n3) 42") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 220.dp),
                    shape = RoundedCornerShape(14.dp)
                )

                if (parsed.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Распознано заданий: ${parsed.size}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            parsed.take(8).forEach { item ->
                                Text(
                                    text = "№${item.taskNumber}: ${item.rawAnswer}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            if (parsed.size > 8) {
                                Text(
                                    text = "и ещё ${parsed.size - 8}...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { confirmAnswers = !confirmAnswers }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = confirmAnswers,
                        onCheckedChange = { confirmAnswers = it }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Подтверждать ответы («Ответить» / «Сохранить»)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApplyAnswers(parsed, confirmAnswers) },
                enabled = parsed.isNotEmpty(),
                shape = PillShape
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Подставить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = PillShape) {
                Text("Отмена")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CdzExecutionTimerDialog(
    remainingSeconds: Int?,
    onSetMinutes: (Int) -> Unit,
    onAddMinutes: (Int) -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit,
    taskCount: Int = 0
) {
    var usePerTaskMode by remember { mutableStateOf(false) }
    var selectedMinutes by remember { mutableStateOf(5) }
    var customInput by remember { mutableStateOf("5") }
    var perTaskSeconds by remember { mutableStateOf(30) }
    var customPerTaskSecInput by remember { mutableStateOf("30") }
    val presets = listOf(1, 3, 5, 10, 15, 20)
    val perTaskPresets = listOf(15 to "15с", 30 to "30с", 60 to "1м", 120 to "2м")
    val effectiveTaskCount = taskCount.coerceAtLeast(1)
    val computedPerTaskTotalSec = (perTaskSeconds.coerceAtLeast(5) * effectiveTaskCount).coerceIn(10, 180 * 60)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Время выполнения ЦДЗ", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (remainingSeconds != null) {
                        "Таймер активен: осталось ${formatTimerDuration(remainingSeconds)}. По истечении времени тест автоматически завершится."
                    } else {
                        "Выберите общее время или время на одно задание — по истечении тест автоматически завершится."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (remainingSeconds != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onAddMinutes(1); onDismiss() },
                            shape = PillShape,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            Text("+1 мин")
                        }
                        OutlinedButton(
                            onClick = { onAddMinutes(5); onDismiss() },
                            shape = PillShape,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            Text("+5 мин")
                        }
                    }
                } else {
                    if (taskCount > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = !usePerTaskMode,
                                onClick = { usePerTaskMode = false },
                                label = { Text("Общее время") },
                                shape = PillShape
                            )
                            FilterChip(
                                selected = usePerTaskMode,
                                onClick = { usePerTaskMode = true },
                                label = { Text("На задание") },
                                shape = PillShape
                            )
                        }
                    }

                    if (usePerTaskMode && taskCount > 0) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            perTaskPresets.forEach { (sec, lbl) ->
                                FilterChip(
                                    selected = perTaskSeconds == sec && customPerTaskSecInput == sec.toString(),
                                    onClick = {
                                        perTaskSeconds = sec
                                        customPerTaskSecInput = sec.toString()
                                    },
                                    label = { Text(lbl) },
                                    shape = PillShape
                                )
                            }
                        }

                        OutlinedTextField(
                            value = customPerTaskSecInput,
                            onValueChange = { txt ->
                                val digits = txt.filter(Char::isDigit).take(4)
                                customPerTaskSecInput = digits
                                digits.toIntOrNull()?.let { perTaskSeconds = it.coerceIn(5, 3600) }
                            },
                            label = { Text("Секунд на задание") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = "Итого для $effectiveTaskCount зад.: ${formatTimerDuration(computedPerTaskTotalSec)} (${perTaskSeconds}с × $effectiveTaskCount)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { mins ->
                                FilterChip(
                                    selected = selectedMinutes == mins && customInput == mins.toString(),
                                    onClick = {
                                        selectedMinutes = mins
                                        customInput = mins.toString()
                                    },
                                    label = { Text("$mins мин") },
                                    shape = PillShape
                                )
                            }
                        }

                        OutlinedTextField(
                            value = customInput,
                            onValueChange = { txt ->
                                val digits = txt.filter(Char::isDigit).take(3)
                                customInput = digits
                                digits.toIntOrNull()?.let { selectedMinutes = it.coerceIn(1, 180) }
                            },
                            label = { Text("Своё время (минуты)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (remainingSeconds != null) {
                Button(
                    onClick = { onCancelTimer(); onDismiss() },
                    shape = PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Остановить")
                }
            } else {
                val minsToStart = if (usePerTaskMode && taskCount > 0) {
                    ((computedPerTaskTotalSec + 59) / 60).coerceIn(1, 180)
                } else {
                    customInput.toIntOrNull()?.coerceIn(1, 180) ?: selectedMinutes
                }
                Button(
                    onClick = { onSetMinutes(minsToStart); onDismiss() },
                    shape = PillShape
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Запустить ($minsToStart мин)")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = PillShape) {
                Text("Закрыть")
            }
        }
    )
}

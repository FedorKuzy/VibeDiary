package ru.mesh.expressive.feature.cdz

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

enum class HumanTimeSource {
    AI_EXPLICIT,
    FALLBACK_ESTIMATE,
}

data class HumanTimingEstimate(
    val baseSeconds: Int,
    val jitteredSeconds: Int,
    val source: HumanTimeSource,
) {
    val baseMinutes: Int
        get() = (baseSeconds / 60.0).roundToInt().coerceAtLeast(1)

    val displayMinutes: Int
        get() = (jitteredSeconds / 60.0).roundToInt().coerceAtLeast(1)
}

/**
 * Pure JVM-testable helper for AI-estimated human solving time (considering student grade/class),
 * JSON parsing (single & batch), clamping, deterministic fallback estimation, and human-like jitter.
 */
object CdzHumanTimingHelper {

    const val MIN_HUMAN_MINUTES: Int = 1
    const val MAX_HUMAN_MINUTES: Int = 45
    const val MIN_HUMAN_SECONDS: Int = MIN_HUMAN_MINUTES * 60
    const val MAX_HUMAN_SECONDS: Int = MAX_HUMAN_MINUTES * 60
    const val MIN_JITTERED_SECONDS: Int = 45
    const val FALLBACK_MIN_MINUTES: Int = 2
    const val FALLBACK_MAX_MINUTES: Int = 20
    const val BETWEEN_TESTS_PAUSE_MIN_SEC: Int = 20
    const val BETWEEN_TESTS_PAUSE_MAX_SEC: Int = 45

    private val MINUTES_KEYS = listOf(
        "human_minutes",
        "humanMinutes",
        "estimated_minutes",
        "estimatedMinutes",
        "recommended_minutes",
        "recommendedMinutes",
    )

    private val SECONDS_KEYS = listOf(
        "human_seconds",
        "humanSeconds",
        "recommended_seconds",
        "recommendedSeconds",
        "estimated_seconds",
        "estimatedSeconds",
    )

    private val BY_TEST_MINUTES_KEYS = listOf(
        "human_minutes_by_test",
        "humanMinutesByTest",
        "estimated_minutes_by_test",
        "recommended_minutes_by_test",
    )

    private val BY_TEST_SECONDS_KEYS = listOf(
        "human_seconds_by_test",
        "humanSecondsByTest",
        "recommended_seconds_by_test",
    )

    private val GRADE_NUMBER_REGEX = Regex("""(?:^|[^\d])(1[01]|[1-9])(?=$|[^\d])""")
    private val FENCED_BLOCK_REGEX = Regex(
        """```(?:[a-zA-Z][a-zA-Z0-9_-]*[ \t]*(?:\r?\n|[ \t]+))?\s*([\s\S]*?)```""",
        RegexOption.IGNORE_CASE,
    )
    private val NUMERIC_STRING_REGEX = Regex(
        """^\s*~?\s*(\d+(?:[.,]\d+)?)\s*(?:мин\.?|min\.?|m|сек\.?|sec\.?|s)?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val KEY_TEST_INDEX_REGEX = Regex(
        """^(?:(?:тест|test)\s*[_#№-]?\s*)?(\d+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val PLAIN_LINE_HUMAN_MINUTES_REGEX = Regex(
        """(?imu)^[ \t]*(?:"?(?:human_minutes|humanMinutes|estimated_minutes|recommended_minutes)"?)\s*[:=]\s*~?\s*(\d+(?:[.,]\d+)?)""",
    )
    private val PLAIN_LINE_HUMAN_SECONDS_REGEX = Regex(
        """(?imu)^[ \t]*(?:"?(?:human_seconds|humanSeconds|recommended_seconds)"?)\s*[:=]\s*~?\s*(\d+(?:[.,]\d+)?)""",
    )

    private val SECTION_HEADER_REGEX = Regex(
        """(?imu)^[ \t]*(?:#{1,6}\s*|={2,}\s*|-{2,}\s*|\*{2}\s*)?(?:тест|test)\s*(?:#|№)?\s*(\d+)(?:\b[^\n]*)?$""",
    )

    /**
     * Strips `//` and `/* ... */` comments and trailing commas before `}` or `]` outside JSON strings,
     * so slightly relaxed LLM JSON output parses reliably with `org.json`.
     */
    fun sanitizeRelaxedJson(raw: String): String {
        if (raw.isEmpty()) return raw
        // Pass 1: strip // and /* ... */ comments outside strings (preserving URLs like https://)
        val noComments = StringBuilder(raw.length)
        var i = 0
        var inString = false
        var escaped = false
        while (i < raw.length) {
            val ch = raw[i]
            if (inString) {
                noComments.append(ch)
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                i++
                continue
            }
            if (ch == '"') {
                inString = true
                noComments.append(ch)
                i++
                continue
            }
            if (ch == '/' && i + 1 < raw.length) {
                val next = raw[i + 1]
                if (next == '/' && (i == 0 || raw[i - 1] != ':')) {
                    i += 2
                    while (i < raw.length && raw[i] != '\n') i++
                    continue
                }
                if (next == '*') {
                    i += 2
                    while (i + 1 < raw.length && !(raw[i] == '*' && raw[i + 1] == '/')) i++
                    i = if (i + 1 < raw.length) i + 2 else raw.length
                    continue
                }
            }
            noComments.append(ch)
            i++
        }

        // Pass 2: strip trailing commas before '}' or ']' outside strings
        val clean = StringBuilder(noComments.length)
        inString = false
        escaped = false
        i = 0
        while (i < noComments.length) {
            val ch = noComments[i]
            if (inString) {
                clean.append(ch)
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                i++
                continue
            }
            if (ch == '"') {
                inString = true
                clean.append(ch)
                i++
                continue
            }
            if (ch == ',') {
                var j = i + 1
                while (j < noComments.length && noComments[j].isWhitespace()) j++
                if (j < noComments.length && (noComments[j] == '}' || noComments[j] == ']')) {
                    i++
                    continue
                }
            }
            clean.append(ch)
            i++
        }
        return clean.toString()
    }
    fun extractGradeNumber(className: String?): Int? {
        val trimmed = className?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val match = GRADE_NUMBER_REGEX.find(trimmed) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it in 1..11 }
    }

    /**
     * Formats student class for the AI prompt (e.g. `"10-Т (10 класс)"`, `"8 класс"`, or `"школьник"` if unknown).
     */
    fun formatStudentClassForPrompt(className: String?): String {
        val trimmed = className?.trim().orEmpty()
        if (trimmed.isEmpty()) return "школьник"
        val grade = extractGradeNumber(trimmed)
        val lower = trimmed.lowercase()
        return when {
            lower.contains("класс") || lower.contains("курс") -> trimmed
            grade != null && trimmed == grade.toString() -> "$grade класс"
            grade != null -> "$trimmed ($grade класс)"
            else -> trimmed
        }
    }

    /**
     * Compact Russian grade badge label, e.g. `"10-А"` -> `"10 кл."`.
     */
    fun shortGradeBadgeLabel(className: String?): String? {
        val grade = extractGradeNumber(className) ?: return null
        return "$grade кл."
    }

    /**
     * Clamps raw seconds into realistic human bounds (`60..2700`, i.e., `1..45` min).
     */
    fun clampHumanSeconds(rawSeconds: Double): Int {
        if (!rawSeconds.isFinite()) return MIN_HUMAN_SECONDS
        return rawSeconds.roundToInt().coerceIn(MIN_HUMAN_SECONDS, MAX_HUMAN_SECONDS)
    }

    /**
     * Clamps raw minutes into realistic human bounds (`1..45` min -> `60..2700` sec).
     */
    fun clampHumanMinutesToSeconds(rawMinutes: Double): Int {
        if (!rawMinutes.isFinite()) return MIN_HUMAN_SECONDS
        return clampHumanSeconds(rawMinutes * 60.0)
    }

    /**
     * Smart deterministic fallback estimate when the AI omits `human_minutes`.
     * Uses ~45-65 sec per task depending on grade, clamped to `2..20` min (`120..1200` sec).
     */
    fun estimateFallbackSeconds(taskCount: Int, gradeNumber: Int? = null): Int {
        val safeCount = taskCount.coerceAtLeast(1)
        val secPerTask = when (gradeNumber) {
            in 1..4 -> 45
            in 5..7 -> 50
            in 8..9 -> 55
            in 10..11 -> 65
            else -> 52
        }
        val raw = safeCount * secPerTask
        return raw.coerceIn(FALLBACK_MIN_MINUTES * 60, FALLBACK_MAX_MINUTES * 60)
    }

    /**
     * Adds natural deterministic human-like jitter within `±15%`, clamped `>= 45s`,
     * avoiding exact round minutes (`5:00`, `6:00`, ...) whenever possible.
     */
    fun applyHumanJitter(baseSeconds: Int, seed: Long): Int {
        val safeBase = baseSeconds.coerceAtLeast(1)
        val minBound = maxOf(MIN_JITTERED_SECONDS, floor(safeBase * 0.85).toInt())
        val maxBound = maxOf(minBound, ceil(safeBase * 1.15).toInt())
        if (minBound >= maxBound) return minBound

        val rng = Random(seed)
        var picked = rng.nextInt(minBound, maxBound + 1)
        if (picked % 60 == 0) {
            val offset = rng.nextInt(7, 20)
            val nudgeDir = if (rng.nextBoolean()) 1 else -1
            val candidates = listOf(
                picked + nudgeDir * offset,
                picked - nudgeDir * offset,
                picked + 1,
                picked - 1,
            )
            picked = candidates.firstOrNull { it in minBound..maxBound && it % 60 != 0 } ?: picked
        }
        return picked.coerceIn(minBound, maxBound)
    }

    /**
     * Deterministic natural pause between consecutive tests in a batch (`20..45` sec).
     */
    fun computeBetweenTestPauseSeconds(seed: Long): Int {
        return Random(seed).nextInt(BETWEEN_TESTS_PAUSE_MIN_SEC, BETWEEN_TESTS_PAUSE_MAX_SEC + 1)
    }

    /**
     * Resolves either the AI-provided seconds or a class-aware fallback estimate, with natural jitter.
     */
    fun resolveTimingEstimate(
        aiSeconds: Int?,
        taskCount: Int,
        gradeNumber: Int?,
        seed: Long,
    ): HumanTimingEstimate {
        val (base, source) = if (aiSeconds != null && aiSeconds > 0) {
            aiSeconds.coerceIn(MIN_HUMAN_SECONDS, MAX_HUMAN_SECONDS) to HumanTimeSource.AI_EXPLICIT
        } else {
            estimateFallbackSeconds(taskCount, gradeNumber) to HumanTimeSource.FALLBACK_ESTIMATE
        }
        val jittered = applyHumanJitter(base, seed)
        return HumanTimingEstimate(
            baseSeconds = base,
            jitteredSeconds = jittered,
            source = source,
        )
    }

    /**
     * Parses AI-estimated human seconds from a single-test JSON response (plain or markdown-fenced).
     */
    fun parseSingleHumanSeconds(rawText: String): Int? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null

        for (candidate in extractJsonCandidates(trimmed)) {
            if (candidate.startsWith("{")) {
                val obj = runCatching { JSONObject(candidate) }.getOrNull() ?: continue
                parseHumanSecondsFromJsonObject(obj)?.let { return it }

                // Check wrapped {"tests": [{"test": 1, "human_minutes": ...}]}
                val testsArr = obj.optJSONArray("tests")
                if (testsArr != null && testsArr.length() > 0) {
                    for (i in 0 until testsArr.length()) {
                        val tObj = testsArr.optJSONObject(i) ?: continue
                        parseHumanSecondsFromJsonObject(tObj)?.let { return it }
                    }
                }

                // Check top-level human_minutes_by_test for single test
                parseByTestMapFromObject(obj, testCount = 1)[0]?.let { return it }
            } else if (candidate.startsWith("[")) {
                val arr = runCatching { JSONArray(candidate) }.getOrNull() ?: continue
                for (i in 0 until arr.length()) {
                    val itemObj = arr.optJSONObject(i) ?: continue
                    parseHumanSecondsFromJsonObject(itemObj)?.let { return it }
                }
            }
        }

        // Safe fallback for plain-text lines explicitly tagged with human_minutes / human_seconds
        PLAIN_LINE_HUMAN_MINUTES_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { numStr ->
            parsePositiveDouble(numStr)?.let { return clampHumanMinutesToSeconds(it) }
        }
        PLAIN_LINE_HUMAN_SECONDS_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { numStr ->
            parsePositiveDouble(numStr)?.let { return clampHumanSeconds(it) }
        }

        return null
    }

    /**
     * Parses per-test AI human seconds (0-based test index -> clamped seconds) from a batch JSON response.
     * Supports:
     * - `{"tests": [{"test": 1, "human_minutes": 6, "answers": [...]}, ...]}`
     * - Top-level `"human_minutes_by_test": {"1": 6, "2": 9}` or `[6, 9]`
     * - Top-level `"human_seconds_by_test": {"1": 360, "2": 540}`
     * - Keyed objects `{"1": {"human_minutes": 6, ...}, "2": {...}}`
     * - Root array `[{"test": 1, "human_minutes": 6, ...}, ...]`
     * - Single-test top-level `"human_minutes"` when `testCount == 1`.
     */
    fun parseBatchHumanSeconds(rawText: String, testCount: Int): Map<Int, Int> {
        if (testCount <= 0) return emptyMap()
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return emptyMap()

        val result = LinkedHashMap<Int, Int>()

        for (candidate in extractJsonCandidates(trimmed)) {
            if (candidate.startsWith("{")) {
                val obj = runCatching { JSONObject(candidate) }.getOrNull() ?: continue

                // 1. Top-level human_minutes_by_test / human_seconds_by_test
                val byTest = parseByTestMapFromObject(obj, testCount)
                byTest.forEach { (idx, sec) -> result.putIfAbsent(idx, sec) }

                // 2. {"tests": [{"test": 1, "human_minutes": 6, ...}, ...]}
                val testsArr = obj.optJSONArray("tests")
                if (testsArr != null) {
                    for (i in 0 until testsArr.length()) {
                        val tObj = testsArr.optJSONObject(i) ?: continue
                        val explicitNum = extractTestIndex(tObj)
                        val slot = (explicitNum ?: (i + 1)) - 1
                        if (slot in 0 until testCount) {
                            parseHumanSecondsFromJsonObject(tObj)?.let { sec ->
                                result[slot] = sec
                            }
                        }
                    }
                }

                // 3. Keyed map {"1": {"human_minutes": ...}, "test2": {...}}
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val m = KEY_TEST_INDEX_REGEX.matchEntire(key.trim()) ?: continue
                    val slot = (m.groupValues[1].toIntOrNull() ?: continue) - 1
                    if (slot !in 0 until testCount) continue
                    val tObj = obj.optJSONObject(key) ?: continue
                    parseHumanSecondsFromJsonObject(tObj)?.let { sec ->
                        result.putIfAbsent(slot, sec)
                    }
                }

                // 4. Top-level single-test human_minutes when testCount == 1
                if (testCount == 1 && !result.containsKey(0)) {
                    parseHumanSecondsFromJsonObject(obj)?.let { sec ->
                        result[0] = sec
                    }
                }

                if (result.isNotEmpty()) break
            } else if (candidate.startsWith("[")) {
                val arr = runCatching { JSONArray(candidate) }.getOrNull() ?: continue
                for (i in 0 until arr.length()) {
                    val tObj = arr.optJSONObject(i) ?: continue
                    val explicitNum = extractTestIndex(tObj)
                    val slot = (explicitNum ?: (i + 1)) - 1
                    if (slot in 0 until testCount) {
                        parseHumanSecondsFromJsonObject(tObj)?.let { sec ->
                            result[slot] = sec
                        }
                    }
                }
                if (result.isNotEmpty()) break
            }
        }

        // If still empty and testCount > 1, support multi-section responses (### Тест 1 ... ### Тест 2 ...)
        // or multiple fenced JSON blocks each carrying its own human_minutes.
        if (result.isEmpty() && testCount > 1) {
            val sectionMatches = SECTION_HEADER_REGEX.findAll(trimmed).toList()
            if (sectionMatches.isNotEmpty()) {
                for (i in sectionMatches.indices) {
                    val m = sectionMatches[i]
                    val start = m.range.last + 1
                    val end = if (i + 1 < sectionMatches.size) sectionMatches[i + 1].range.first else trimmed.length
                    val body = trimmed.substring(start, end).trim()
                    if (body.isBlank()) continue
                    val num = m.groupValues[1].toIntOrNull()
                    val slot = when {
                        num != null && num in 1..testCount -> num - 1
                        i < testCount -> i
                        else -> -1
                    }
                    if (slot in 0 until testCount) {
                        parseSingleHumanSeconds(body)?.let { sec ->
                            result.putIfAbsent(slot, sec)
                        }
                    }
                }
            } else {
                val fencedBlocks = FENCED_BLOCK_REGEX.findAll(trimmed)
                    .map { it.groupValues[1].trim() }
                    .filter { it.isNotBlank() }
                    .toList()
                if (fencedBlocks.size >= 2) {
                    fencedBlocks.forEachIndexed { idx, block ->
                        if (idx in 0 until testCount) {
                            parseSingleHumanSeconds(block)?.let { sec ->
                                result.putIfAbsent(idx, sec)
                            }
                        }
                    }
                }
            }
        }

        // If still empty and testCount == 1, try plain single parser
        if (result.isEmpty() && testCount == 1) {
            parseSingleHumanSeconds(trimmed)?.let { result[0] = it }
        }

        return result
    }

    /**
     * Parses `human_minutes` (and aliases) or `human_seconds` (and aliases) directly from a [JSONObject].
     */
    fun parseHumanSecondsFromJsonObject(obj: JSONObject?): Int? {
        if (obj == null) return null
        for (key in MINUTES_KEYS) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = parsePositiveDouble(obj.opt(key)) ?: continue
            return clampHumanMinutesToSeconds(value)
        }
        for (key in SECONDS_KEYS) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = parsePositiveDouble(obj.opt(key)) ?: continue
            return clampHumanSeconds(value)
        }
        return null
    }

    /**
     * Formats Russian badge label for timer UI, e.g. `"ИИ-время (10 кл.): ~6 мин"`.
     */
    fun formatHumanTimeBadge(
        minutes: Int,
        className: String? = null,
        isAiExplicit: Boolean = true,
    ): String {
        val safeMin = minutes.coerceAtLeast(1)
        val gradeBadge = shortGradeBadgeLabel(className)
        val prefix = if (isAiExplicit) "ИИ-время" else "Оценка"
        return if (gradeBadge != null) {
            "$prefix ($gradeBadge): ~$safeMin мин"
        } else {
            "$prefix: ~$safeMin мин"
        }
    }

    /**
     * Compact Russian countdown string, e.g. `260 -> "4м 20с"`, `35 -> "35с"`, `3665 -> "1ч 01м 05с"`.
     */
    fun formatCountdownCompact(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val hours = safe / 3600
        val mins = (safe % 3600) / 60
        val secs = safe % 60
        return when {
            hours > 0 -> "${hours}ч ${mins.toString().padStart(2, '0')}м ${secs.toString().padStart(2, '0')}с"
            mins > 0 -> "${mins}м ${secs.toString().padStart(2, '0')}с"
            else -> "${secs}с"
        }
    }

    private fun parseByTestMapFromObject(obj: JSONObject, testCount: Int): Map<Int, Int> {
        val out = LinkedHashMap<Int, Int>()
        for (key in BY_TEST_MINUTES_KEYS) {
            if (!obj.has(key) || obj.isNull(key)) continue
            parseByTestContainer(obj.opt(key), testCount, isMinutes = true, out = out)
        }
        for (key in BY_TEST_SECONDS_KEYS) {
            if (!obj.has(key) || obj.isNull(key)) continue
            parseByTestContainer(obj.opt(key), testCount, isMinutes = false, out = out)
        }
        return out
    }

    private fun parseByTestContainer(
        raw: Any?,
        testCount: Int,
        isMinutes: Boolean,
        out: MutableMap<Int, Int>,
    ) {
        when (raw) {
            is JSONArray -> {
                for (i in 0 until raw.length()) {
                    if (i !in 0 until testCount) continue
                    val value = parsePositiveDouble(raw.opt(i)) ?: continue
                    val sec = if (isMinutes) clampHumanMinutesToSeconds(value) else clampHumanSeconds(value)
                    out.putIfAbsent(i, sec)
                }
            }
            is JSONObject -> {
                val keys = raw.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val m = KEY_TEST_INDEX_REGEX.matchEntire(k.trim()) ?: continue
                    val slot = (m.groupValues[1].toIntOrNull() ?: continue) - 1
                    if (slot !in 0 until testCount) continue
                    val value = parsePositiveDouble(raw.opt(k)) ?: continue
                    val sec = if (isMinutes) clampHumanMinutesToSeconds(value) else clampHumanSeconds(value)
                    out.putIfAbsent(slot, sec)
                }
            }
        }
    }

    private fun parsePositiveDouble(raw: Any?): Double? = when (raw) {
        is Number -> raw.toDouble().takeIf { it.isFinite() && it > 0.0 }
        is String -> {
            val match = NUMERIC_STRING_REGEX.matchEntire(raw)
            match?.groupValues?.getOrNull(1)
                ?.replace(',', '.')
                ?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it > 0.0 }
        }
        else -> null
    }

    private fun extractTestIndex(obj: JSONObject): Int? {
        val raw = obj.opt("test") ?: obj.opt("test_number") ?: obj.opt("testNumber") ?: obj.opt("index") ?: obj.opt("num")
        return when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull()
            else -> null
        }
    }

    private fun extractJsonCandidates(raw: String): List<String> {
        val candidates = mutableListOf<String>()
        fun addUnique(slice: String) {
            if (slice.isNotBlank() && slice !in candidates) candidates += slice
        }
        for (match in FENCED_BLOCK_REGEX.findAll(raw)) {
            val block = match.groupValues[1].trim()
            if (block.isEmpty()) continue
            val sanitizedBlock = sanitizeRelaxedJson(block).trim()
            if (sanitizedBlock.startsWith("{") || sanitizedBlock.startsWith("[")) {
                addUnique(sanitizedBlock)
            } else {
                findBalancedJsonSlices(block).forEach(::addUnique)
            }
        }
        val sanitizedRaw = sanitizeRelaxedJson(raw).trim()
        if (sanitizedRaw.startsWith("{") || sanitizedRaw.startsWith("[")) {
            addUnique(sanitizedRaw)
        }
        findBalancedJsonSlices(raw).forEach(::addUnique)
        return candidates
    }

    private fun findBalancedJsonSlices(raw: String): List<String> {
        val slices = mutableListOf<String>()
        var pos = 0
        while (pos < raw.length) {
            val ch = raw[pos]
            if (ch != '{' && ch != '[') {
                pos++
                continue
            }
            val end = findBalancedEnd(raw, pos)
            if (end != null) {
                val slice = raw.substring(pos, end + 1)
                val normalized = sanitizeRelaxedJson(slice)
                val valid = if (ch == '{') {
                    runCatching { JSONObject(normalized) }.isSuccess
                } else {
                    runCatching { JSONArray(normalized) }.isSuccess
                }
                if (valid) {
                    slices += normalized
                    pos = end + 1
                    continue
                }
            }
            pos++
        }
        return slices
    }

    private fun findBalancedEnd(raw: String, start: Int): Int? {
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
}

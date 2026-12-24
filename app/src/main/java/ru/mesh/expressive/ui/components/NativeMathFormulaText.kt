package ru.mesh.expressive.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em

private val STANDARD_VULGAR_FRACTIONS: Map<Pair<String, String>, String> = mapOf(
    ("1" to "2") to "½",
    ("1" to "3") to "⅓",
    ("2" to "3") to "⅔",
    ("1" to "4") to "¼",
    ("3" to "4") to "¾",
    ("1" to "5") to "⅕",
    ("2" to "5") to "⅖",
    ("3" to "5") to "⅗",
    ("4" to "5") to "⅘",
    ("1" to "6") to "⅙",
    ("5" to "6") to "⅚",
    ("1" to "7") to "⅐",
    ("1" to "8") to "⅛",
    ("3" to "8") to "⅜",
    ("5" to "8") to "⅝",
    ("7" to "8") to "⅞",
    ("1" to "9") to "⅑",
    ("1" to "10") to "⅒",
)

private val SUPERSCRIPT_CHAR_MAP: Map<Char, Char> = mapOf(
    '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
    '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
    '+' to '⁺', '-' to '⁻', '−' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
    'a' to 'ᵃ', 'b' to 'ᵇ', 'c' to 'ᶜ', 'd' to 'ᵈ', 'e' to 'ᵉ',
    'f' to 'ᶠ', 'g' to 'ᵍ', 'h' to 'ʰ', 'i' to 'ⁱ', 'j' to 'ʲ',
    'k' to 'ᵏ', 'l' to 'ˡ', 'm' to 'ᵐ', 'n' to 'ⁿ', 'o' to 'ᵒ',
    'p' to 'ᵖ', 'r' to 'ʳ', 's' to 'ˢ', 't' to 'ᵗ', 'u' to 'ᵘ',
    'v' to 'ᵛ', 'w' to 'ʷ', 'x' to 'ˣ', 'y' to 'ʸ', 'z' to 'ᶻ',
    'A' to 'ᴬ', 'B' to 'ᴮ', 'D' to 'ᴰ', 'E' to 'ᴱ', 'G' to 'ᴳ',
    'H' to 'ᴴ', 'I' to 'ᴵ', 'J' to 'ᴶ', 'K' to 'ᴷ', 'L' to 'ᴸ',
    'M' to 'ᴹ', 'N' to 'ᴺ', 'O' to 'ᴼ', 'P' to 'ᴾ', 'R' to 'ᴿ',
    'T' to 'ᵀ', 'U' to 'ᵁ', 'V' to 'ⱽ', 'W' to 'ᵂ',
)

private val SUBSCRIPT_CHAR_MAP: Map<Char, Char> = mapOf(
    '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
    '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
    '+' to '₊', '-' to '₋', '−' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
    'a' to 'ₐ', 'e' to 'ₑ', 'h' to 'ₕ', 'i' to 'ᵢ', 'j' to 'ⱼ',
    'k' to 'ₖ', 'l' to 'ₗ', 'm' to 'ₘ', 'n' to 'ₙ', 'o' to 'ₒ',
    'p' to 'ₚ', 'r' to 'ᵣ', 's' to 'ₛ', 't' to 'ₜ', 'u' to 'ᵤ',
    'v' to 'ᵥ', 'x' to 'ₓ',
)

private val LATEX_SYMBOLS: Map<String, String> = linkedMapOf(
    // Greek lowercase
    "\\varepsilon" to "ε",
    "\\vartheta" to "ϑ",
    "\\varsigma" to "ς",
    "\\varphi" to "φ",
    "\\varpi" to "ϖ",
    "\\varrho" to "ϱ",
    "\\alpha" to "α",
    "\\beta" to "β",
    "\\gamma" to "γ",
    "\\delta" to "δ",
    "\\epsilon" to "ε",
    "\\zeta" to "ζ",
    "\\eta" to "η",
    "\\theta" to "θ",
    "\\iota" to "ι",
    "\\kappa" to "κ",
    "\\lambda" to "λ",
    "\\mu" to "μ",
    "\\nu" to "ν",
    "\\xi" to "ξ",
    "\\omicron" to "ο",
    "\\pi" to "π",
    "\\rho" to "ρ",
    "\\sigma" to "σ",
    "\\tau" to "τ",
    "\\upsilon" to "υ",
    "\\phi" to "φ",
    "\\chi" to "χ",
    "\\psi" to "ψ",
    "\\omega" to "ω",
    // Greek uppercase
    "\\Alpha" to "Α",
    "\\Beta" to "Β",
    "\\Gamma" to "Γ",
    "\\Delta" to "Δ",
    "\\Epsilon" to "Ε",
    "\\Zeta" to "Ζ",
    "\\Eta" to "Η",
    "\\Theta" to "Θ",
    "\\Iota" to "Ι",
    "\\Kappa" to "Κ",
    "\\Lambda" to "Λ",
    "\\Mu" to "Μ",
    "\\Nu" to "Ν",
    "\\Xi" to "Ξ",
    "\\Pi" to "Π",
    "\\Rho" to "Ρ",
    "\\Sigma" to "Σ",
    "\\Tau" to "Τ",
    "\\Upsilon" to "Υ",
    "\\Phi" to "Φ",
    "\\Chi" to "Χ",
    "\\Psi" to "Ψ",
    "\\Omega" to "Ω",
    // Operators & relations (longest first to prevent prefix collisions)
    "\\Longleftrightarrow" to "⟺",
    "\\Longrightarrow" to "⟹",
    "\\Longleftarrow" to "⟸",
    "\\longleftrightarrow" to "⟷",
    "\\longrightarrow" to "⟶",
    "\\longleftarrow" to "⟵",
    "\\Leftrightarrow" to "⇔",
    "\\leftrightarrow" to "↔",
    "\\Rightarrow" to "⇒",
    "\\Leftarrow" to "⇐",
    "\\rightarrow" to "→",
    "\\leftarrow" to "←",
    "\\uparrow" to "↑",
    "\\downarrow" to "↓",
    "\\mapsto" to "↦",
    "\\to" to "→",
    "\\subseteq" to "⊆",
    "\\supseteq" to "⊇",
    "\\subset" to "⊂",
    "\\supset" to "⊃",
    "\\notin" to "∉",
    "\\in" to "∈",
    "\\emptyset" to "∅",
    "\\varnothing" to "∅",
    "\\forall" to "∀",
    "\\exists" to "∃",
    "\\nexists" to "∄",
    "\\neg" to "¬",
    "\\land" to "∧",
    "\\lor" to "∨",
    "\\cdot" to "·",
    "\\cdots" to "⋯",
    "\\ldots" to "…",
    "\\dots" to "…",
    "\\times" to "×",
    "\\div" to "÷",
    "\\pm" to "±",
    "\\mp" to "∓",
    "\\leq" to "≤",
    "\\le" to "≤",
    "\\geq" to "≥",
    "\\ge" to "≥",
    "\\neq" to "≠",
    "\\ne" to "≠",
    "\\approx" to "≈",
    "\\equiv" to "≡",
    "\\cong" to "≅",
    "\\sim" to "∼",
    "\\simeq" to "≃",
    "\\propto" to "∝",
    "\\infty" to "∞",
    "\\sum" to "∑",
    "\\prod" to "∏",
    "\\oint" to "∮",
    "\\int" to "∫",
    "\\partial" to "∂",
    "\\nabla" to "∇",
    "\\cup" to "∪",
    "\\cap" to "∩",
    "\\angle" to "∠",
    "\\triangle" to "△",
    "\\perp" to "⊥",
    "\\parallel" to "∥",
    "\\degree" to "°",
    "\\circ" to "°",
    "\\bullet" to "•",
    "\\star" to "★",
    "\\ast" to "∗",
    "\\prime" to "′",
    "\\therefore" to "∴",
    "\\because" to "∵",
    "\\mathbb{R}" to "ℝ",
    "\\mathbb{N}" to "ℕ",
    "\\mathbb{Z}" to "ℤ",
    "\\mathbb{Q}" to "ℚ",
    "\\mathbb{C}" to "ℂ",
)

private val INLINE_MATH_DELIM_REGEX = Regex(
    """\$\$(.+?)\$\$|\$([^$\n]+?)\$|\\\((.+?)\\\)|\\\[(.+?)\\\]""",
    setOf(RegexOption.DOT_MATCHES_ALL),
)

private val LATEX_COMMAND_DETECT_REGEX = Regex(
    """\\(?:[dt]?frac|sqrt|alpha|beta|gamma|delta|epsilon|varepsilon|zeta|eta|theta|vartheta|iota|kappa|lambda|mu|nu|xi|pi|rho|sigma|tau|upsilon|phi|varphi|chi|psi|omega|Delta|Gamma|Lambda|Pi|Sigma|Phi|Psi|Theta|Omega|cdot|times|div|pm|mp|leq?|geq?|neq?|approx|equiv|infty|sum|prod|int|oint|partial|nabla|rightarrow|leftarrow|leftrightarrow|Rightarrow|Leftarrow|Leftrightarrow|to|in|notin|subset|supset|cup|cap|emptyset|forall|exists|angle|triangle|perp|parallel|degree|circ|text|mathrm|mathbf|mathit|ce|left|right)\b"""
)

private val BRACED_SCRIPT_DETECT_REGEX = Regex("""[A-Za-z0-9)\]}][\^_]\{[^{}]+\}""")
private val SIMPLE_MATH_SCRIPT_DETECT_REGEX = Regex("""(?:^|[^A-Za-z0-9_])(?:[A-Za-z0-9)\]}]\^[0-9a-zA-Z+-]|[A-Z][a-z]?_[0-9]+|[a-z]_[0-9]\b)""")

/**
 * Returns `true` when [input] contains inline LaTeX delimiters (`$...$`, `\(...\)`, `\[...\]`),
 * recognized LaTeX math commands (`\frac`, `\sqrt`, `\pi`, etc.), or math scripts (`x^2`, `x^{2}`, `H_2O`, `a_{n}`).
 * Normal Russian prose without math returns `false` (zero regression).
 */
fun containsLatexMath(input: String): Boolean {
    if (input.isBlank()) return false
    if (INLINE_MATH_DELIM_REGEX.containsMatchIn(input)) return true
    if (LATEX_COMMAND_DETECT_REGEX.containsMatchIn(input)) return true
    if (BRACED_SCRIPT_DETECT_REGEX.containsMatchIn(input)) return true
    if (SIMPLE_MATH_SCRIPT_DETECT_REGEX.containsMatchIn(input)) return true
    return false
}

/**
 * Pure JVM-testable converter transforming inline LaTeX (`$...$`, `\(...\)`, `\[...\]`)
 * and standalone math notation into clean, readable Unicode typography.
 *
 * Normal text without math notation is returned untouched.
 */
fun formatLatexToUnicodeRich(input: String): String {
    if (input.isEmpty()) return input
    val hasDelims = INLINE_MATH_DELIM_REGEX.containsMatchIn(input)
    if (hasDelims) {
        return INLINE_MATH_DELIM_REGEX.replace(input) { match ->
            val inner = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty()
            formatMathExpressionToUnicode(inner)
        }
    }
    if (!containsLatexMath(input)) {
        return input
    }
    return formatMathExpressionToUnicode(input)
}

/**
 * Internal pure math expression formatter producing Unicode output for JVM & plain-text usage.
 */
internal fun formatMathExpressionToUnicode(expr: String): String {
    var text = preprocessLatexWrappers(expr)

    // 1. Fractions \frac{a}{b}, \dfrac{a}{b}, \tfrac{a}{b} (handles nested braces cleanly)
    text = replaceFractionsUnicode(text)

    // 2. Roots \sqrt[n]{x} and \sqrt{x}
    text = replaceRootsUnicode(text)

    // 3. Symbols & Greek letters
    text = replaceLatexSymbols(text)

    // 4. Superscripts & Subscripts -> Unicode super/sub characters
    text = replaceScriptsUnicode(text)

    // 5. Remove leftover grouping braces and normalize spacing
    return text
        .replace("{", "")
        .replace("}", "")
        .replace(Regex("""[ \t]{2,}"""), " ")
        .trim()
}

private fun preprocessLatexWrappers(raw: String): String {
    var text = raw.trim()
    // Strip common sizing/layout modifiers
    text = text
        .replace(Regex("""\\(?:qquad|quad)\b"""), " ")
        .replace(Regex("""\\(?:displaystyle|textstyle|scriptstyle|scriptscriptstyle|limits|nolimits)\b"""), "")
        .replace(Regex("""\\(?:left|right)\."""), "")
        .replace(Regex("""\\(?:left|right|big|Big|bigg|Bigg)\b"""), "")
        .replace(Regex("""\\[,;:!]"""), " ")
        .replace("\\ ", " ")

    // Unwrap formatting wrappers like \text{...}, \mathrm{...}, \ce{...}
    val wrapperRegex = Regex(
        """\\(?:text|textrm|textbf|textit|mathrm|mathbf|mathit|mathsf|mathcal|operatorname|ce|pu|overline|underline|vec|hat|bar|widetilde)\s*\{"""
    )
    var safety = 0
    while (safety++ < 12) {
        val match = wrapperRegex.find(text) ?: break
        val openBraceIdx = match.range.last
        val (inner, afterClose) = readBracedGroup(text, openBraceIdx)
        text = text.substring(0, match.range.first) + inner + text.substring(afterClose)
    }
    return text
}

private fun replaceFractionsUnicode(input: String): String {
    val fracRegex = Regex("""\\[dt]?frac\b""")
    var text = input
    var safety = 0
    while (safety++ < 12) {
        val match = fracRegex.find(text) ?: break
        val afterCmd = skipWhitespace(text, match.range.last + 1)
        val (rawNum, afterNum) = readArgumentOrToken(text, afterCmd)
        val beforeDen = skipWhitespace(text, afterNum)
        val (rawDen, afterDen) = readArgumentOrToken(text, beforeDen)

        val num = formatMathExpressionToUnicode(rawNum)
        val den = formatMathExpressionToUnicode(rawDen)

        val replacement = STANDARD_VULGAR_FRACTIONS[num to den]
            ?: run {
                val formattedNum = wrapFractionPart(num)
                val formattedDen = wrapFractionPart(den)
                "$formattedNum/$formattedDen"
            }

        text = text.substring(0, match.range.first) + replacement + text.substring(afterDen)
    }
    return text
}

private fun wrapFractionPart(part: String): String {
    val trimmed = part.trim()
    if (trimmed.length <= 1) return trimmed
    if (trimmed.startsWith("(") && trimmed.endsWith(")")) return trimmed
    // Simple alphanumeric number/variable like "12" or "xy" doesn't need parens if no operator/space
    val hasOperatorOrSpace = trimmed.any { it == ' ' || it == '+' || it == '-' || it == '−' || it == '/' || it == '·' || it == '×' }
    return if (hasOperatorOrSpace) "($trimmed)" else trimmed
}

private fun replaceRootsUnicode(input: String): String {
    val sqrtRegex = Regex("""\\sqrt\b""")
    var text = input
    var safety = 0
    while (safety++ < 12) {
        val match = sqrtRegex.find(text) ?: break
        var pos = skipWhitespace(text, match.range.last + 1)
        var degreePrefix = ""
        if (pos < text.length && text[pos] == '[') {
            val closeBracket = text.indexOf(']', pos + 1)
            if (closeBracket > pos) {
                val degRaw = text.substring(pos + 1, closeBracket).trim()
                val degFormatted = formatMathExpressionToUnicode(degRaw)
                degreePrefix = toUnicodeSuperscript(degFormatted) ?: degFormatted
                pos = skipWhitespace(text, closeBracket + 1)
            }
        }
        val (rawRadicand, afterRadicand) = readArgumentOrToken(text, pos)
        val radicand = formatMathExpressionToUnicode(rawRadicand)
        val replacement = "${degreePrefix}√($radicand)"
        text = text.substring(0, match.range.first) + replacement + text.substring(afterRadicand)
    }
    return text
}

private fun replaceLatexSymbols(input: String): String {
    var text = input
    // Handle ^\circ -> ° before symbol substitution
    text = text.replace(Regex("""\^\s*\{\s*\\circ\s*\}"""), "°")
    text = text.replace(Regex("""\^\s*\\circ\b"""), "°")

    for ((cmd, sym) in LATEX_SYMBOLS) {
        if (!text.contains(cmd)) continue
        if (cmd.all { it == '\\' || it.isLetter() }) {
            text = Regex(Regex.escape(cmd) + """(?![A-Za-z])""").replace(text, Regex.escapeReplacement(sym))
        } else {
            text = text.replace(cmd, sym)
        }
    }
    return text
}

private fun replaceScriptsUnicode(input: String): String {
    val out = StringBuilder(input.length)
    var i = 0
    while (i < input.length) {
        val ch = input[i]
        if (ch == '^' || ch == '_') {
            val isSup = ch == '^'
            val nextIdx = skipWhitespace(input, i + 1)
            if (nextIdx >= input.length) {
                i++
                continue
            }
            val (rawBody, endIdx) = readArgumentOrToken(input, nextIdx)
            val body = rawBody.trim()
            if (body.isNotEmpty()) {
                val mapped = if (isSup) toUnicodeSuperscript(body) else toUnicodeSubscript(body)
                if (mapped != null) {
                    out.append(mapped)
                } else {
                    // Graceful readable fallback when a character lacks a Unicode super/sub glyph
                    out.append(ch)
                    if (body.length == 1) out.append(body) else out.append('(').append(body).append(')')
                }
            }
            i = endIdx
        } else {
            out.append(ch)
            i++
        }
    }
    return out.toString()
}

private fun toUnicodeSuperscript(text: String): String? {
    val sb = StringBuilder(text.length)
    for (c in text) {
        if (c == ' ') continue
        val mapped = SUPERSCRIPT_CHAR_MAP[c] ?: return null
        sb.append(mapped)
    }
    return sb.toString()
}

private fun toUnicodeSubscript(text: String): String? {
    val sb = StringBuilder(text.length)
    for (c in text) {
        if (c == ' ') continue
        val mapped = SUBSCRIPT_CHAR_MAP[c] ?: return null
        sb.append(mapped)
    }
    return sb.toString()
}

private fun skipWhitespace(text: String, start: Int): Int {
    var idx = start
    while (idx < text.length && text[idx].isWhitespace()) idx++
    return idx
}

private fun readArgumentOrToken(text: String, start: Int): Pair<String, Int> {
    if (start >= text.length) return "" to start
    if (text[start] == '{') {
        return readBracedGroup(text, start)
    }
    if (text[start] == '\\') {
        val cmdMatch = Regex("""^\\[A-Za-z]+""").find(text.substring(start))
        if (cmdMatch != null) {
            return cmdMatch.value to (start + cmdMatch.value.length)
        }
    }
    return text[start].toString() to (start + 1)
}

private fun readBracedGroup(text: String, openIndex: Int): Pair<String, Int> {
    if (openIndex >= text.length || text[openIndex] != '{') {
        return "" to openIndex
    }
    var depth = 0
    val sb = StringBuilder()
    var idx = openIndex
    while (idx < text.length) {
        val c = text[idx]
        if (c == '{') {
            if (depth > 0) sb.append(c)
            depth++
        } else if (c == '}') {
            depth--
            if (depth == 0) {
                return sb.toString() to (idx + 1)
            }
            sb.append(c)
        } else {
            sb.append(c)
        }
        idx++
    }
    return sb.toString() to idx
}

/**
 * Builds a richly styled [AnnotatedString] with real [BaselineShift.Superscript] and
 * [BaselineShift.Subscript] spans for crisp native Compose rendering of LaTeX math.
 */
fun buildMathAnnotatedString(
    input: String,
    mathAccentColor: Color = Color.Unspecified,
): AnnotatedString {
    if (input.isEmpty()) return AnnotatedString("")

    val hasDelims = INLINE_MATH_DELIM_REGEX.containsMatchIn(input)
    if (!hasDelims && !containsLatexMath(input)) {
        return AnnotatedString(input)
    }

    val builder = AnnotatedString.Builder()
    if (hasDelims) {
        var cursor = 0
        for (match in INLINE_MATH_DELIM_REGEX.findAll(input)) {
            if (match.range.first > cursor) {
                builder.append(input.substring(cursor, match.range.first))
            }
            val inner = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty()
            val start = builder.length
            appendStyledMathExpression(builder, inner)
            val end = builder.length
            if (end > start && mathAccentColor != Color.Unspecified) {
                builder.addStyle(
                    SpanStyle(
                        color = mathAccentColor,
                        fontWeight = FontWeight.Medium,
                    ),
                    start = start,
                    end = end,
                )
            }
            cursor = match.range.last + 1
        }
        if (cursor < input.length) {
            builder.append(input.substring(cursor))
        }
    } else {
        appendStyledMathExpression(builder, input)
    }
    return builder.toAnnotatedString()
}

private fun appendStyledMathExpression(
    builder: AnnotatedString.Builder,
    rawExpr: String,
) {
    var text = preprocessLatexWrappers(rawExpr)
    text = replaceLatexSymbols(text)

    var i = 0
    while (i < text.length) {
        // Handle \frac / \dfrac / \tfrac with styled superscript/subscript when concise
        if (text.startsWith("\\frac", i) || text.startsWith("\\dfrac", i) || text.startsWith("\\tfrac", i)) {
            val cmdLen = if (text.startsWith("\\frac", i)) 5 else 6
            val afterCmd = skipWhitespace(text, i + cmdLen)
            val (rawNum, afterNum) = readArgumentOrToken(text, afterCmd)
            val beforeDen = skipWhitespace(text, afterNum)
            val (rawDen, afterDen) = readArgumentOrToken(text, beforeDen)
            val plainNum = formatMathExpressionToUnicode(rawNum)
            val plainDen = formatMathExpressionToUnicode(rawDen)

            val vulgar = STANDARD_VULGAR_FRACTIONS[plainNum to plainDen]
            if (vulgar != null) {
                builder.append(vulgar)
            } else if (plainNum.length <= 6 && plainDen.length <= 6 && !plainNum.contains('/') && !plainDen.contains('/')) {
                val supStart = builder.length
                appendStyledMathExpression(builder, rawNum)
                builder.addStyle(
                    SpanStyle(
                        baselineShift = BaselineShift.Superscript,
                        fontSize = 0.74.em,
                        fontWeight = FontWeight.Medium,
                    ),
                    start = supStart,
                    end = builder.length,
                )
                builder.append("⁄")
                val subStart = builder.length
                appendStyledMathExpression(builder, rawDen)
                builder.addStyle(
                    SpanStyle(
                        baselineShift = BaselineShift.Subscript,
                        fontSize = 0.74.em,
                        fontWeight = FontWeight.Medium,
                    ),
                    start = subStart,
                    end = builder.length,
                )
            } else {
                val wrapNum = plainNum.any { it == ' ' || it == '+' || it == '-' || it == '−' }
                val wrapDen = plainDen.any { it == ' ' || it == '+' || it == '-' || it == '−' }
                if (wrapNum) builder.append("(")
                appendStyledMathExpression(builder, rawNum)
                if (wrapNum) builder.append(")")
                builder.append(" / ")
                if (wrapDen) builder.append("(")
                appendStyledMathExpression(builder, rawDen)
                if (wrapDen) builder.append(")")
            }
            i = afterDen
            continue
        }

        // Handle \sqrt[n]{x} and \sqrt{x}
        if (text.startsWith("\\sqrt", i)) {
            var pos = skipWhitespace(text, i + 5)
            if (pos < text.length && text[pos] == '[') {
                val closeBracket = text.indexOf(']', pos + 1)
                if (closeBracket > pos) {
                    val degRaw = text.substring(pos + 1, closeBracket).trim()
                    val degStart = builder.length
                    appendStyledMathExpression(builder, degRaw)
                    builder.addStyle(
                        SpanStyle(
                            baselineShift = BaselineShift.Superscript,
                            fontSize = 0.70.em,
                        ),
                        start = degStart,
                        end = builder.length,
                    )
                    pos = skipWhitespace(text, closeBracket + 1)
                }
            }
            val (rawRadicand, afterRadicand) = readArgumentOrToken(text, pos)
            builder.append("√(")
            appendStyledMathExpression(builder, rawRadicand)
            builder.append(")")
            i = afterRadicand
            continue
        }

        val ch = text[i]
        if (ch == '^' || ch == '_') {
            val isSup = ch == '^'
            val nextIdx = skipWhitespace(text, i + 1)
            if (nextIdx >= text.length) {
                i++
                continue
            }
            val (rawBody, endIdx) = readArgumentOrToken(text, nextIdx)
            val body = rawBody.trim()
            if (body.isNotEmpty()) {
                val scriptStart = builder.length
                appendStyledMathExpression(builder, body)
                builder.addStyle(
                    SpanStyle(
                        baselineShift = if (isSup) BaselineShift.Superscript else BaselineShift.Subscript,
                        fontSize = 0.74.em,
                    ),
                    start = scriptStart,
                    end = builder.length,
                )
            }
            i = endIdx
            continue
        }

        if (ch == '{' || ch == '}') {
            i++
            continue
        }

        builder.append(ch)
        i++
    }
}

/**
 * Native lightweight Compose LaTeX/Math formula text renderer.
 *
 * Cleanly renders inline `$...$` / `\(...\)` / `\[...\]` and common LaTeX commands
 * (`\frac`, `\sqrt`, Greek letters, operators, superscripts `^`, subscripts `_`)
 * with real [BaselineShift.Superscript] and [BaselineShift.Subscript] typography.
 * Normal text without math is rendered as-is with zero regression.
 */
@Composable
fun NativeMathFormulaText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    mathAccentColor: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val annotated = remember(text, mathAccentColor) {
        buildMathAnnotatedString(
            input = text,
            mathAccentColor = mathAccentColor,
        )
    }
    Text(
        text = annotated,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
    )
}

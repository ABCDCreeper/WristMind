package com.wristmind.app.ui.markdown

/**
 * Single-pass block-level Markdown parser designed for streaming LLM output.
 * Produces immutable [RenderBlock] instances with sequential [RenderBlock.index] keys
 * so completed prefix blocks remain equal across streaming updates.
 */
object IncrementalMarkdownParser {

    private val headingRegex = Regex("""^(#{1,6})\s+(.+)$""")
    private val bulletRegex = Regex("""^\s{0,3}(?:[-*•]|\d+\.)\s+(.+)$""")
    private val inlineDollarMathRegex = Regex("""(?<!\\)\$([^\s$][^$\n]*?[^\s$]|[^\s$])\$""")
    private val blockDollarMathRegex = Regex("""\$\$([\s\S]*?)\$\$""")
    private val parenMathRegex = Regex("""\\\(([\s\S]*?)\\\)""")
    private val bracketMathRegex = Regex("""\\\[([\s\S]*?)\\\]""")
    private val bracedSupRegex = Regex("""\^\{([0-9+\-n]+)\}""")
    private val bareSupRegex = Regex("""\^([0-9]+)(?![a-zA-Z0-9])""")
    private val bracedSubRegex = Regex("""_\{([0-9aehijklmnoprstuvx+\-]+)\}""")
    private val bareSubRegex = Regex("""(?<![a-z]{2})_([0-9]+)(?![0-9_])""")
    private val invisibleDelimRegex = Regex("""\\(?:left|right)\.""")
    private val leftRightRegex = Regex("""\\(?:left|right)(?=\s*[()\[\]|{}⟨⟩])""")
    private val degreeSupRegex = Regex("""\^\{?\\(?:circ|degree)\}?""")

    private val unwrapLatexCommands = listOf(
        "\\text{",
        "\\mathrm{",
        "\\mathbf{",
        "\\mathit{",
        "\\ce{"
    )

    private val latexSymbolRules: List<Pair<Regex, String>> = listOf(
        "\\rightleftharpoons" to "⇌",
        "\\Leftrightarrow" to "⇔",
        "\\Rightarrow" to "⇒",
        "\\rightarrow" to "→",
        "\\leftarrow" to "←",
        "\\downarrow" to "↓",
        "\\therefore" to "∴",
        "\\subseteq" to "⊆",
        "\\triangle" to "△",
        "\\parallel" to "∥",
        "\\because" to "∵",
        "\\partial" to "∂",
        "\\uparrow" to "↑",
        "\\approx" to "≈",
        "\\degree" to "°",
        "\\forall" to "∀",
        "\\exists" to "∃",
        "\\lambda" to "λ",
        "\\propto" to "∝",
        "\\subset" to "⊂",
        "\\notin" to "∉",
        "\\equiv" to "≡",
        "\\times" to "×",
        "\\infty" to "∞",
        "\\alpha" to "α",
        "\\gamma" to "γ",
        "\\delta" to "δ",
        "\\theta" to "θ",
        "\\sigma" to "σ",
        "\\omega" to "ω",
        "\\Delta" to "Δ",
        "\\Sigma" to "Σ",
        "\\Omega" to "Ω",
        "\\nabla" to "∇",
        "\\angle" to "∠",
        "\\cdot" to "·",
        "\\beta" to "β",
        "\\prod" to "∏",
        "\\circ" to "°",
        "\\perp" to "⊥",
        "\\cong" to "≅",
        "\\leq" to "≤",
        "\\geq" to "≥",
        "\\neq" to "≠",
        "\\div" to "÷",
        "\\sum" to "∑",
        "\\int" to "∫",
        "\\cup" to "∪",
        "\\cap" to "∩",
        "\\sim" to "∼",
        "\\le" to "≤",
        "\\ge" to "≥",
        "\\ne" to "≠",
        "\\pm" to "±",
        "\\mp" to "∓",
        "\\pi" to "π",
        "\\mu" to "μ",
        "\\to" to "→",
        "\\in" to "∈"
    ).map { (cmd, unicode) ->
        Regex("""${Regex.escape(cmd)}(?![a-zA-Z])""") to unicode
    }

    private val subscriptMap = mapOf(
        '0' to '₀',
        '1' to '₁',
        '2' to '₂',
        '3' to '₃',
        '4' to '₄',
        '5' to '₅',
        '6' to '₆',
        '7' to '₇',
        '8' to '₈',
        '9' to '₉',
        '+' to '₊',
        '-' to '₋',
        'a' to 'ₐ',
        'e' to 'ₑ',
        'h' to 'ₕ',
        'i' to 'ᵢ',
        'j' to 'ⱼ',
        'k' to 'ₖ',
        'l' to 'ₗ',
        'm' to 'ₘ',
        'n' to 'ₙ',
        'o' to 'ₒ',
        'p' to 'ₚ',
        'r' to 'ᵣ',
        's' to 'ₛ',
        't' to 'ₜ',
        'u' to 'ᵤ',
        'v' to 'ᵥ',
        'x' to 'ₓ'
    )

    private val superscriptMap = mapOf(
        '0' to '⁰',
        '1' to '¹',
        '2' to '²',
        '3' to '³',
        '4' to '⁴',
        '5' to '⁵',
        '6' to '⁶',
        '7' to '⁷',
        '8' to '⁸',
        '9' to '⁹',
        '+' to '⁺',
        '-' to '⁻',
        'n' to 'ⁿ'
    )

    fun parse(markdown: String): List<RenderBlock> {
        if (markdown.isBlank()) return emptyList()

        val normalized = markdown.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')

        val blocks = mutableListOf<RenderBlock>()
        var blockIndex = 0

        var inCodeBlock = false
        var codeFenceLen = 3
        var codeLang = ""
        val codeLines = mutableListOf<String>()

        val paragraphLines = mutableListOf<String>()
        val bulletItems = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraphLines.isNotEmpty()) {
                val joined = paragraphLines.joinToString("\n")
                paragraphLines.clear()
                if (joined.isNotBlank()) {
                    blocks += RenderBlock.Paragraph(
                        index = blockIndex++,
                        spans = parseInline(joined)
                    )
                }
            }
        }

        fun flushBullets() {
            if (bulletItems.isNotEmpty()) {
                val parsedItems = bulletItems.map { parseInline(it) }
                bulletItems.clear()
                blocks += RenderBlock.BulletList(
                    index = blockIndex++,
                    items = parsedItems
                )
            }
        }

        for (line in lines) {
            if (inCodeBlock) {
                val trimmed = line.trim()
                val backtickCount = trimmed.takeWhile { it == '`' }.length
                if (backtickCount >= codeFenceLen && trimmed.length == backtickCount) {
                    blocks += RenderBlock.CodeBlock(
                        index = blockIndex++,
                        language = codeLang,
                        code = codeLines.joinToString("\n"),
                        isClosed = true
                    )
                    codeLines.clear()
                    codeLang = ""
                    inCodeBlock = false
                } else {
                    codeLines += line
                }
                continue
            }

            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                flushParagraph()
                flushBullets()
                continue
            }

            if (trimmed.startsWith("```")) {
                flushParagraph()
                flushBullets()
                val backticks = trimmed.takeWhile { it == '`' }.length
                codeFenceLen = backticks.coerceAtLeast(3)
                codeLang = trimmed.substring(backticks).trim()
                codeLines.clear()
                inCodeBlock = true
                continue
            }

            val headingMatch = headingRegex.matchEntire(trimmed)
            if (headingMatch != null) {
                flushParagraph()
                flushBullets()
                val level = headingMatch.groupValues[1].length
                val text = prettifyMath(headingMatch.groupValues[2].trim())
                blocks += RenderBlock.Heading(
                    index = blockIndex++,
                    level = level,
                    text = text
                )
                continue
            }

            val bulletMatch = bulletRegex.matchEntire(line)
            if (bulletMatch != null) {
                flushParagraph()
                bulletItems += bulletMatch.groupValues[1].trim()
                continue
            }

            flushBullets()
            paragraphLines += line
        }

        if (inCodeBlock) {
            blocks += RenderBlock.CodeBlock(
                index = blockIndex++,
                language = codeLang,
                code = codeLines.joinToString("\n"),
                isClosed = false
            )
        } else {
            flushParagraph()
            flushBullets()
        }

        return blocks
    }

    fun prettifyMath(text: String): String {
        if (text.isEmpty()) return text
        if (!text.contains('\\') && !text.contains('^') && !text.contains('$') && !text.contains('_')) {
            return text
        }

        var result = stripMathDelimiters(text)
        result = expandStructuredLatex(result)
        result = invisibleDelimRegex.replace(result, "")
        result = leftRightRegex.replace(result, "")
        result = degreeSupRegex.replace(result, "°")

        for ((regex, unicode) in latexSymbolRules) {
            result = regex.replace(result, unicode)
        }

        result = bracedSupRegex.replace(result) { match ->
            toSuperscript(match.groupValues[1])
        }
        result = bareSupRegex.replace(result) { match ->
            toSuperscript(match.groupValues[1])
        }
        result = bracedSubRegex.replace(result) { match ->
            toSubscript(match.groupValues[1])
        }
        result = bareSubRegex.replace(result) { match ->
            toSubscript(match.groupValues[1])
        }
        return result
    }

    private fun stripMathDelimiters(text: String): String {
        var out = blockDollarMathRegex.replace(text) { it.groupValues[1].trim() }
        out = parenMathRegex.replace(out) { it.groupValues[1].trim() }
        out = bracketMathRegex.replace(out) { it.groupValues[1].trim() }
        out = inlineDollarMathRegex.replace(out) { match ->
            val inner = match.groupValues[1]
            if (looksLikeMath(inner)) inner else match.value
        }
        return out
    }

    private fun looksLikeMath(inner: String): Boolean {
        if (inner.contains('\\') || inner.contains('^') || inner.contains('_') ||
            inner.contains('=') || inner.contains('+') || inner.contains('*') ||
            inner.contains('<') || inner.contains('>') || inner.contains('{')
        ) {
            return true
        }
        // Single variable or short algebraic token like $x$ or $a/b$ without spaces
        return !inner.contains(' ') && inner.any { it.isLetter() }
    }

    private fun expandStructuredLatex(input: String): String {
        var current = input
        // Bounded iterations handle nested fractions/roots safely in O(N) without recursion.
        repeat(8) {
            val next = expandStructuredLatexPass(current)
            if (next == current) return current
            current = next
        }
        return current
    }

    private fun expandStructuredLatexPass(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            when {
                input.startsWith("\\frac{", i) -> {
                    val numEnd = findMatchingBrace(input, i + 5)
                    if (numEnd != -1 && numEnd + 1 < input.length && input[numEnd + 1] == '{') {
                        val denEnd = findMatchingBrace(input, numEnd + 1)
                        if (denEnd != -1) {
                            val num = input.substring(i + 6, numEnd)
                            val den = input.substring(numEnd + 2, denEnd)
                            sb.append('(').append(num).append(")/(").append(den).append(')')
                            i = denEnd + 1
                            continue
                        }
                    }
                    sb.append(input[i])
                    i++
                }
                input.startsWith("\\sqrt{", i) -> {
                    val argEnd = findMatchingBrace(input, i + 5)
                    if (argEnd != -1) {
                        val arg = input.substring(i + 6, argEnd)
                        sb.append("√(").append(arg).append(')')
                        i = argEnd + 1
                        continue
                    }
                    sb.append(input[i])
                    i++
                }
                else -> {
                    val unwrapCmd = unwrapLatexCommands.firstOrNull { input.startsWith(it, i) }
                    if (unwrapCmd != null) {
                        val openIdx = i + unwrapCmd.length - 1
                        val closeIdx = findMatchingBrace(input, openIdx)
                        if (closeIdx != -1) {
                            sb.append(input.substring(openIdx + 1, closeIdx))
                            i = closeIdx + 1
                            continue
                        }
                    }
                    sb.append(input[i])
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun findMatchingBrace(text: String, openIndex: Int): Int {
        if (openIndex >= text.length || text[openIndex] != '{') return -1
        var depth = 0
        for (idx in openIndex until text.length) {
            when (text[idx]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return idx
                }
            }
        }
        return -1
    }

    private fun toSuperscript(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            sb.append(superscriptMap[ch] ?: return "^$raw")
        }
        return sb.toString()
    }

    private fun toSubscript(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            sb.append(subscriptMap[ch] ?: return "_$raw")
        }
        return sb.toString()
    }

    private fun parseInline(text: String): List<InlineSpan> {
        val spans = mutableListOf<InlineSpan>()
        val plainBuf = StringBuilder()
        var i = 0

        fun flushPlain() {
            if (plainBuf.isNotEmpty()) {
                val prettified = prettifyMath(plainBuf.toString())
                plainBuf.clear()
                if (prettified.isNotEmpty()) {
                    spans += InlineSpan(text = prettified)
                }
            }
        }

        while (i < text.length) {
            when {
                text[i] == '`' -> {
                    val close = text.indexOf('`', i + 1)
                    if (close > i + 1) {
                        flushPlain()
                        spans += InlineSpan(
                            text = text.substring(i + 1, close),
                            code = true
                        )
                        i = close + 1
                        continue
                    }
                }
                text[i] == '[' -> {
                    val closeBracket = text.indexOf(']', i + 1)
                    val nextOpen = text.indexOf('[', i + 1)
                    if (closeBracket > i + 1 &&
                        (nextOpen == -1 || nextOpen > closeBracket) &&
                        closeBracket + 1 < text.length &&
                        text[closeBracket + 1] == '('
                    ) {
                        val closeParen = text.indexOf(')', closeBracket + 2)
                        if (closeParen > closeBracket + 2) {
                            val label = text.substring(i + 1, closeBracket)
                            val url = text.substring(closeBracket + 2, closeParen)
                            if (!label.contains('\n') && !url.contains('\n')) {
                                flushPlain()
                                spans += InlineSpan(
                                    text = prettifyMath(label),
                                    isLink = true
                                )
                                i = closeParen + 1
                                continue
                            }
                        }
                    }
                }
                text.startsWith("***", i) -> {
                    val close = text.indexOf("***", i + 3)
                    if (close > i + 3 &&
                        !text[i + 3].isWhitespace() &&
                        !text[close - 1].isWhitespace()
                    ) {
                        flushPlain()
                        spans += InlineSpan(
                            text = prettifyMath(text.substring(i + 3, close)),
                            bold = true,
                            italic = true
                        )
                        i = close + 3
                        continue
                    }
                    plainBuf.append("***")
                    i += 3
                    continue
                }
                text.startsWith("**", i) -> {
                    val close = text.indexOf("**", i + 2)
                    if (close > i + 2 &&
                        !text[i + 2].isWhitespace() &&
                        !text[close - 1].isWhitespace()
                    ) {
                        flushPlain()
                        spans += InlineSpan(
                            text = prettifyMath(text.substring(i + 2, close)),
                            bold = true
                        )
                        i = close + 2
                        continue
                    }
                    plainBuf.append("**")
                    i += 2
                    continue
                }
                text[i] == '*' -> {
                    val close = text.indexOf('*', i + 1)
                    if (close > i + 1 &&
                        !text[i + 1].isWhitespace() &&
                        !text[close - 1].isWhitespace()
                    ) {
                        flushPlain()
                        spans += InlineSpan(
                            text = prettifyMath(text.substring(i + 1, close)),
                            italic = true
                        )
                        i = close + 1
                        continue
                    }
                }
            }
            plainBuf.append(text[i])
            i++
        }

        flushPlain()
        return spans
    }
}

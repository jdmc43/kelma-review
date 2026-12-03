package tech.kelma.app

/**
 * The answer side of a typed-answer card: what the learner typed against the expected answer, marked the way
 * Anki users know it (`code#typeans` with `typeGood`, `typeBad` and `typeMissed` parts; a `-` stands for each
 * missing character in the typed line). The web review and Immersion follow the same rules, pinned by the
 * shared fixture `type-answer.v1.json`:
 *  - both texts are NFC, a no-break space is a space, runs of spaces count as one, outer spaces are ignored;
 *  - case and diacritics count, unless the template says `type:nc:` (then combining marks are ignored);
 *  - a character and its combining marks are compared as one unit;
 *  - matching takes the longest common run first, then the same on each side of it (Ratcliff/Obershelp).
 * Screen readers get one sentence with both answers; the coloured parts are hidden from them.
 */
internal object TypeAnswerComparison {
    fun html(expected: String, typed: String, ignoreDiacritics: Boolean): String {
        val comparison = Comparison(expected, typed, ignoreDiacritics)
        val visual = when {
            comparison.given.isEmpty() -> escapeHtml(comparison.answer)
            comparison.correct -> part(Part.Good, comparison.answer)
            else -> difference(comparison.expectedUnits, comparison.typedUnits)
        }
        return "<code id=typeans><span class=kelma-sr-only>${escapeHtml(comparison.summary)}</span>" +
            "<span aria-hidden=true>$visual</span></code>"
    }

    /** The comparison in one sentence, as screen readers hear it. */
    fun summary(expected: String, typed: String, ignoreDiacritics: Boolean): String =
        Comparison(expected, typed, ignoreDiacritics).summary

    private class Comparison(expected: String, typed: String, ignoreDiacritics: Boolean) {
        val answer = normalizeAnswerText(expected)
        val given = normalizeAnswerText(typed)
        val expectedUnits = answerUnits(answer, ignoreDiacritics)
        val typedUnits = answerUnits(given, ignoreDiacritics)
        val correct = given.isNotEmpty() && expectedUnits.map { it.key } == typedUnits.map { it.key }
        val summary = when {
            given.isEmpty() -> "Nothing typed. Correct answer: $answer"
            correct -> "Correct answer typed: $answer"
            else -> "You typed: $given. Correct answer: $answer"
        }
    }

    /** Defaults for the comparison; note type styling comes after them and may override any of it. */
    const val Css = "code#typeans{font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;" +
        "white-space:pre-wrap;overflow-wrap:anywhere}" +
        ".typeGood{background:#c8f1d0;color:#0b3d17}" +
        ".typeBad{background:#ffd0d0;color:#5c0b0b;text-decoration:line-through}" +
        ".typeMissed{background:#dedede;color:#262626;text-decoration:underline}" +
        ".nightMode .typeGood{background:#1d5c2c;color:#e4ffe9}" +
        ".nightMode .typeBad{background:#6e1f1f;color:#ffe4e4}" +
        ".nightMode .typeMissed{background:#4a4a4a;color:#f2f2f2}" +
        ".kelma-sr-only{position:absolute!important;width:1px!important;height:1px!important;padding:0!important;" +
        "margin:-1px!important;overflow:hidden!important;clip:rect(0,0,0,0)!important;white-space:nowrap!important;" +
        "border:0!important}"
}

/** What the learner should type, from a field's HTML: its text only, on one line. */
internal fun typeAnswerText(fieldHtml: String): String = normalizeAnswerText(
    decodeAnswerEntities(
        fieldHtml
            .replace(AnswerSound, "")
            .replace(AnswerHiddenElement, "")
            .replace(AnswerComment, "")
            .replace(AnswerBreakTag, " ")
            .replace(AnswerTag, ""),
    ),
)

private enum class Part(val cssClass: String) { Good("typeGood"), Bad("typeBad"), Missed("typeMissed") }

private data class AnswerUnit(val text: String, val key: String)

private data class MatchBlock(val expected: Int, val typed: Int, val size: Int)

private fun normalizeAnswerText(text: String): String =
    normalizeNfc(text).replace('\u00A0', ' ').replace(AnswerSpaces, " ").trim()

/** Each character with the combining marks after it; [ignoreDiacritics] compares without nonspacing marks. */
private fun answerUnits(text: String, ignoreDiacritics: Boolean): List<AnswerUnit> {
    val units = mutableListOf<StringBuilder>()
    var index = 0
    while (index < text.length) {
        val pair = text[index].isHighSurrogate() && text.getOrNull(index + 1)?.isLowSurrogate() == true
        val length = if (pair) 2 else 1
        val combining = !pair && text[index].category in CombiningMarks
        if (combining && units.isNotEmpty()) units.last().append(text[index]) else units += StringBuilder()
            .append(text, index, index + length)
        index += length
    }
    return units.map { unit ->
        val value = unit.toString()
        val key = if (ignoreDiacritics) {
            normalizeNfd(value).filterNot { it.category == CharCategory.NON_SPACING_MARK }
        } else {
            value
        }
        AnswerUnit(value, key)
    }
}

private fun difference(expected: List<AnswerUnit>, typed: List<AnswerUnit>): String {
    val typedParts = mutableListOf<Pair<Part, String>>()
    val expectedParts = mutableListOf<Pair<Part, String>>()
    var expectedAt = 0
    var typedAt = 0
    (matchBlocks(expected, typed) + MatchBlock(expected.size, typed.size, 0)).forEach { block ->
        val extra = typed.subList(typedAt, block.typed)
        val missing = expected.subList(expectedAt, block.expected)
        when {
            extra.isNotEmpty() -> typedParts += Part.Bad to extra.joinToString("") { it.text }
            missing.isNotEmpty() -> typedParts += Part.Missed to "-".repeat(missing.size)
        }
        if (missing.isNotEmpty()) expectedParts += Part.Missed to missing.joinToString("") { it.text }
        if (block.size > 0) {
            typedParts += Part.Good to typed.subList(block.typed, block.typed + block.size).joinToString("") { it.text }
            expectedParts += Part.Good to
                expected.subList(block.expected, block.expected + block.size).joinToString("") { it.text }
        }
        expectedAt = block.expected + block.size
        typedAt = block.typed + block.size
    }
    return parts(typedParts) + "<br><span id=typearrow>&darr;</span><br>" + parts(expectedParts)
}

/** Matching runs in order: the longest first (on a tie, earliest in the typed text), then each side of it. */
private fun matchBlocks(expected: List<AnswerUnit>, typed: List<AnswerUnit>): List<MatchBlock> {
    if (expected.size * typed.size > MaximumComparisonCells) return emptyList()
    val blocks = mutableListOf<MatchBlock>()
    fun visit(expectedFrom: Int, expectedTo: Int, typedFrom: Int, typedTo: Int) {
        val block = longestMatch(expected, expectedFrom, expectedTo, typed, typedFrom, typedTo) ?: return
        visit(expectedFrom, block.expected, typedFrom, block.typed)
        blocks += block
        visit(block.expected + block.size, expectedTo, block.typed + block.size, typedTo)
    }
    visit(0, expected.size, 0, typed.size)
    return blocks
}

private fun longestMatch(
    expected: List<AnswerUnit>,
    expectedFrom: Int,
    expectedTo: Int,
    typed: List<AnswerUnit>,
    typedFrom: Int,
    typedTo: Int,
): MatchBlock? {
    var best: MatchBlock? = null
    var previous = IntArray(expectedTo - expectedFrom + 1)
    for (t in typedFrom until typedTo) {
        val current = IntArray(previous.size)
        for (e in expectedFrom until expectedTo) {
            if (expected[e].key != typed[t].key) continue
            val length = previous[e - expectedFrom] + 1
            current[e - expectedFrom + 1] = length
            if (length > (best?.size ?: 0)) best = MatchBlock(e - length + 1, t - length + 1, length)
        }
        previous = current
    }
    return best
}

private fun parts(parts: List<Pair<Part, String>>): String = buildString {
    var index = 0
    while (index < parts.size) {
        val kind = parts[index].first
        val text = StringBuilder()
        while (index < parts.size && parts[index].first == kind) text.append(parts[index++].second)
        append(part(kind, text.toString()))
    }
}

private fun part(kind: Part, text: String): String = "<span class=${kind.cssClass}>${escapeHtml(text)}</span>"

private fun decodeAnswerEntities(text: String): String = AnswerEntity.replace(text) { match ->
    val name = match.groupValues[1]
    when {
        name.startsWith("#x", ignoreCase = true) -> name.drop(2).toIntOrNull(16)?.let(::codePointText)
        name.startsWith("#") -> name.drop(1).toIntOrNull()?.let(::codePointText)
        else -> NamedAnswerEntities[name]
    } ?: match.value
}

private fun codePointText(codePoint: Int): String? = when {
    codePoint in 1..0xFFFF && codePoint !in 0xD800..0xDFFF -> codePoint.toChar().toString()
    codePoint in 0x10000..0x10FFFF -> {
        val offset = codePoint - 0x10000
        charArrayOf((0xD800 + (offset shr 10)).toChar(), (0xDC00 + (offset and 0x3FF)).toChar()).concatToString()
    }
    else -> null
}

private val CombiningMarks = setOf(
    CharCategory.NON_SPACING_MARK,
    CharCategory.COMBINING_SPACING_MARK,
    CharCategory.ENCLOSING_MARK,
)
private val AnswerSpaces = Regex("[ \\t\\n\\r\\f\\u000B]+")
private val AnswerSound = Regex("""\[sound:[^]]*]""", RegexOption.IGNORE_CASE)
private val AnswerHiddenElement = Regex(
    "<(script|style)\\b[^>]*>.*?</\\1\\s*>",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val AnswerComment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
private val AnswerBreakTag = Regex(
    "</?(?:br|div|p|li|tr|h[1-6]|blockquote|ul|ol|table)\\b[^>]*>",
    RegexOption.IGNORE_CASE,
)
private val AnswerTag = Regex("<[^>]*>")
private val AnswerEntity = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]+);")
private val NamedAnswerEntities = mapOf(
    "amp" to "&",
    "lt" to "<",
    "gt" to ">",
    "quot" to "\"",
    "apos" to "'",
    "nbsp" to " ",
)

// Beyond this many unit pairs (e.g. two 500-character answers) the parts are not matched up.
private const val MaximumComparisonCells = 250_000

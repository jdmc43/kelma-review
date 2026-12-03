package tech.kelma.app

/** How a scheme treats letter case: output follows the typed case, case is ignored, or case selects letters. */
enum class TypingCase(val key: String) {
    Follow("follow"),
    Ignore("ignore"),
    Exact("exact"),
    ;

    companion object {
        fun fromKey(key: String?): TypingCase = entries.firstOrNull { it.key == key } ?: Exact
    }
}

/**
 * A transliteration for typing in a field: "chislo" becomes "число" letter by letter as it is typed.
 *
 * [sequences] map typed Latin keys to output; a longer key rewrites what its shorter prefix produced (`c` → ц,
 * then `h` turns ц into ч). [marks] are combining marks typed after a letter of [markBases] (Greek accents,
 * Hebrew points); a mark of a [markGroups] group replaces the others, typing the same mark again removes it and
 * types the key itself, and marks are put in [markOrder] before composing. [finals] are the end-of-word forms
 * (σ → ς). Typing a whole string one character at a time gives the same result as [convert].
 */
data class TypingScheme(
    val id: String,
    val name: String,
    val language: String,
    val case: TypingCase,
    val sequences: Map<String, String>,
    val marks: Map<String, String> = emptyMap(),
    val markBases: String = "",
    val markGroups: List<String> = emptyList(),
    val markOrder: String = "",
    val finals: Map<Char, Char> = emptyMap(),
    val help: String = "",
    val samples: List<Pair<String, String>> = emptyList(),
    /** A short label for buttons ("Cyrillic"). */
    val shortName: String = name,
) {
    /** What typing one character does: remove [delete] characters before the cursor and insert [insert]. */
    data class Step(val delete: Int, val insert: String)

    private val medials: Map<Char, Char> = finals.entries.associate { (medial, final) -> final to medial }
    private val rules: Map<Char, List<Pair<String, String>>> by lazy(::compileRules)

    /** Typing [typed] right after [before]. */
    fun type(before: String, typed: Char): Step = step(rules, before, typed)

    /** [text] typed from scratch, character by character. */
    fun convert(text: String): String = convertWith(rules, text)

    /** End-of-word letters in the word around [cursor] get their final form; the others their usual form. */
    fun withFinals(text: String, cursor: Int): String {
        if (finals.isEmpty()) return text
        var start = cursor.coerceIn(0, text.length)
        while (start > 0 && text[start - 1].isWordPart()) start--
        var end = cursor.coerceIn(0, text.length)
        while (end < text.length && text[end].isWordPart()) end++
        if (start == end) return text
        val word = text.substring(start, end).toCharArray()
        word.indices.forEach { index ->
            val next = (index + 1 until word.size).firstOrNull { !word[it].isMark() }
            val atEnd = next == null
            val letter = word[index]
            word[index] = when {
                atEnd -> finals[letter] ?: letter
                else -> medials[letter] ?: letter
            }
        }
        return text.substring(0, start) + word.concatToString() + text.substring(end)
    }

    private fun markStep(before: String, key: String): Step? {
        val clusterStart = before.indexOfLast { !it.isMark() }.takeIf { it >= 0 } ?: return null
        val cluster = before.substring(clusterStart)
        val decomposed = normalizeNfd(cluster)
        val base = decomposed.first()
        if (base !in markBases) return null
        val existing = decomposed.drop(1)
        // A two-key mark (Hebrew `:a`) replaces the mark its first key typed.
        val composite = marks.entries.firstOrNull { (markKey, _) ->
            markKey.length > 1 && markKey.last().toString() == key &&
                marks[markKey.dropLast(1)]?.let { it in existing } == true
        }
        if (composite != null) {
            val replaced = marks.getValue(composite.key.dropLast(1))
            return Step(cluster.length, compose(base, existing.replace(replaced, "") + composite.value))
        }
        val mark = marks[key] ?: return null
        if (mark in existing) return Step(cluster.length, normalizeNfc(base + existing.replace(mark, "")) + key)
        val group = markGroups.firstOrNull { mark in it }.orEmpty()
        return Step(cluster.length, compose(base, existing.filterNot { it in group } + mark))
    }

    private fun compose(base: Char, marks: String): String =
        normalizeNfc(base + marks.toList().sortedBy { markOrder.indexOf(it).let { index -> if (index < 0) Int.MAX_VALUE else index } }.joinToString(""))

    private fun step(rules: Map<Char, List<Pair<String, String>>>, before: String, typed: Char): Step {
        val key = normalizeKey(typed)
        val candidates = rules[key].orEmpty()
        candidates.forEach { (context, output) ->
            if (context.isEmpty()) return@forEach
            val tail = before.takeLast(context.length)
            if (tail.length == context.length && comparable(tail) == context) return Step(tail.length, cased(output, tail, typed))
        }
        markStep(before, key.toString())?.let { return it }
        candidates.firstOrNull { it.first.isEmpty() }?.let { (_, output) -> return Step(0, cased(output, "", typed)) }
        return Step(0, typed.toString())
    }

    private fun convertWith(rules: Map<Char, List<Pair<String, String>>>, text: String): String {
        var output = ""
        text.forEach { char ->
            val step = step(rules, output, char)
            output = withFinals(output.dropLast(step.delete) + step.insert, output.length - step.delete + step.insert.length)
        }
        return output
    }

    /** One rule per key: its last character, typed after what its prefix produces, gives its output. */
    private fun compileRules(): Map<Char, List<Pair<String, String>>> {
        val compiled = mutableMapOf<Char, MutableMap<String, String>>()
        sequences.entries.sortedBy { it.key.length }.forEach { (rawKey, output) ->
            val key = rawKey.map(::normalizeKey).joinToString("")
            if (key.isEmpty()) return@forEach
            val context = comparable(convertWith(compiled.ordered(), key.dropLast(1)))
            compiled.getOrPut(key.last()) { mutableMapOf() }.getOrPut(context) { output }
        }
        return compiled.ordered()
    }

    private fun Map<Char, Map<String, String>>.ordered(): Map<Char, List<Pair<String, String>>> =
        mapValues { (_, byContext) -> byContext.entries.sortedByDescending { it.key.length }.map { it.key to it.value } }

    private fun normalizeKey(char: Char): Char = if (case == TypingCase.Exact) char else char.lowercaseChar()

    /** How text before the cursor is compared with a context: final letters as usual ones, case as configured. */
    private fun comparable(text: String): String {
        val usual = text.map { medials[it] ?: it }.joinToString("")
        return if (case == TypingCase.Exact) usual else usual.lowercase()
    }

    private fun cased(output: String, tail: String, typed: Char): String {
        if (case != TypingCase.Follow) return output
        val first = tail.firstOrNull() ?: typed
        if (!first.isUpperCase()) return output
        val allUpper = typed.isUpperCase() && tail.none(Char::isLowerCase)
        return if (allUpper && (tail.isNotEmpty() || output.length > 1)) output.uppercase() else output.replaceFirstChar(Char::uppercaseChar)
    }
}

private fun Char.isMark(): Boolean =
    category == CharCategory.NON_SPACING_MARK || category == CharCategory.COMBINING_SPACING_MARK ||
        category == CharCategory.ENCLOSING_MARK

private fun Char.isWordPart(): Boolean = isLetter() || isMark()

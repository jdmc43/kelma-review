package tech.kelma.app

/**
 * Anki's MathJax maths on cards: `\( … \)` inline and `\[ … \]` display, typeset by the bundled MathJax
 * (see [CardMathEngine]).
 *
 * [regions] finds maths where MathJax does with Anki's settings, so Kelma treats text as maths only where
 * the renderer will typeset it. A run of text ends at any tag except `<br>`, `<wbr>` and comments;
 * openers are found anywhere in a run; inside maths a backslash pairs with the next character and the
 * closing delimiter only counts outside braces; an opener that never closes is skipped. Code, pre, script,
 * style and textarea elements hold no maths, and `$` is never a delimiter.
 */
internal object CardMath {
    fun contains(html: String): Boolean = regions(html).isNotEmpty()

    /** Every maths span in [html], delimiters included. [atoms] (cloze markers) are skipped as plain text. */
    fun regions(html: String, atoms: List<IntRange> = emptyList()): List<IntRange> =
        MathScanner(html, atoms).scan()

    /**
     * TeX that shows [tex] in the card's cloze colour (`.cloze`, which follows the night-mode classes).
     * An alignment cell (`&`, `\\`) cannot sit inside a group, so it stays as it is.
     */
    fun clozeHighlight(tex: String): String =
        if (AlignmentMarker.containsMatchIn(tex)) tex else "$HighlightStart$tex}}"

    /** [text] with each [clozeHighlight] unwrapped, so plain text shows the TeX as written: `\(x^[…]\)`. */
    fun withoutClozeHighlight(text: String): String {
        var start = text.indexOf(HighlightStart)
        if (start < 0) return text
        val plain = StringBuilder(text.length)
        var cursor = 0
        while (start >= 0) {
            val contentStart = start + HighlightStart.length
            val contentEnd = closingBrace(text, contentStart)
            if (contentEnd < 0 || text.getOrNull(contentEnd + 1) != '}') break
            plain.append(text, cursor, start).append(text, contentStart, contentEnd)
            cursor = contentEnd + 2
            start = text.indexOf(HighlightStart, cursor)
        }
        return plain.append(text, cursor, text.length).toString()
    }

    /** The index of the brace closing a group whose content starts at [from], or -1. */
    private fun closingBrace(text: String, from: Int): Int {
        var depth = 0
        var index = from
        while (index < text.length) {
            when (text[index]) {
                '\\' -> index++
                '{' -> depth++
                '}' -> if (depth == 0) return index else depth--
            }
            index++
        }
        return -1
    }

    private const val HighlightStart = "{\\class{cloze}{"
}

private class MathScanner(private val html: String, private val atoms: List<IntRange>) {
    private val found = mutableListOf<IntRange>()
    private var index = 0
    private var nextAtom = 0
    private var open = -1
    private var close = ')'
    private var braces = 0

    fun scan(): List<IntRange> {
        while (true) {
            while (index < html.length) {
                if (skipAtom()) continue
                val char = html[index]
                when {
                    char == '<' && isTagStart(index) -> readTag()
                    open < 0 -> readOutside(char)
                    else -> readInside(char)
                }
            }
            if (open < 0) return found
            abandon()
        }
    }

    private fun skipAtom(): Boolean {
        while (nextAtom < atoms.size && atoms[nextAtom].last < index) nextAtom++
        val atom = atoms.getOrNull(nextAtom)?.takeIf { it.first == index } ?: return false
        index = atom.last + 1
        return true
    }

    private fun readOutside(char: Char) {
        val next = html.getOrNull(index + 1)
        if (char == '\\' && (next == '(' || next == '[')) {
            open = index
            close = if (next == '(') ')' else ']'
            braces = 0
            index += 2
        } else {
            index++
        }
    }

    private fun readInside(char: Char) {
        val next = html.getOrNull(index + 1)
        when {
            char == '\\' && next == close && braces == 0 -> {
                found += open..index + 1
                open = -1
                index += 2
            }
            char == '\\' && next != null && next !in LineBreaks -> index += 2
            else -> {
                if (char == '{') braces++
                if (char == '}' && braces > 0) braces--
                index++
            }
        }
    }

    /** A tag other than `<br>`, `<wbr>` or a comment ends the run of text, so an open span fails there. */
    private fun readTag() {
        if (html.startsWith("<!--", index)) {
            index = html.indexOf("-->", index + 4).let { if (it < 0) html.length else it + 3 }
            return
        }
        val end = html.indexOf('>', index).let { if (it < 0) html.length else it + 1 }
        val name = TagName.find(html.substring(index, end))?.groupValues?.get(1)?.lowercase().orEmpty()
        val closing = html.getOrNull(index + 1) == '/'
        if (name in RunTags) {
            index = end
            return
        }
        if (open >= 0) {
            abandon()
            return
        }
        index = if (!closing && name in NoMathElements) endOfElement(name, end) else end
    }

    private fun endOfElement(name: String, from: Int): Int {
        val closingTag = html.indexOf("</$name", from, ignoreCase = true)
        if (closingTag < 0) return html.length
        return html.indexOf('>', closingTag).let { if (it < 0) html.length else it + 1 }
    }

    /** MathJax looks for the next opener right after one that never closed. */
    private fun abandon() {
        index = open + 2
        open = -1
        nextAtom = 0
    }

    private fun isTagStart(at: Int): Boolean {
        val next = html.getOrNull(at + 1) ?: return false
        return next in 'a'..'z' || next in 'A'..'Z' || next == '/' || next == '!'
    }
}

private val TagName = Regex("""^</?\s*([a-zA-Z][a-zA-Z0-9-]*)""")
private val RunTags = setOf("br", "wbr")
private val NoMathElements = setOf("code", "pre", "script", "style", "textarea", "noscript")
private val LineBreaks = setOf('\n', '\r', '\u2028', '\u2029')
private val AlignmentMarker = Regex("""\\\\|&amp;|&(?![a-zA-Z][a-zA-Z0-9]*;|#[0-9]+;|#[xX][0-9a-fA-F]+;)""")

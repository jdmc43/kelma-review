package tech.kelma.app

/**
 * Browse's search, in Anki's syntax wherever it applies to Kelma, so a search learned in Anki (or sent by a tool made
 * for Anki) finds the same cards here.
 *
 * - Words must all appear (`dog cat`); `or` offers alternatives, `-` excludes, parentheses group, quotes keep words
 *   together (`"a dog"`). `*` stands for any text and `_` for one character; `\` makes the next character plain.
 * - `Field:value` matches a note field whose whole text is `value` (with wildcards: `Word:*dog*`).
 * - `deck:` (with its subdecks), `tag:` (with its child tags; `tag:none`), `note:` (note type), `card:` (template
 *   number or name), `is:new|learn|review|memorizing|stable|suspended|due|local|waiting`, `flag:0`–`7`, `cid:` and
 *   `mid:` (ids), `added:N` (added in the last N days) and Kelma's `created:` dates.
 * - Anki's searches with nothing to search in Kelma (such as `rated:`, `prop:`, `nid:`) find no cards.
 */
internal sealed interface BrowseQuery {
    /** Every part matches; no parts matches every card. */
    data class All(val parts: List<BrowseQuery>) : BrowseQuery

    /** At least one part matches. */
    data class AnyOf(val parts: List<BrowseQuery>) : BrowseQuery

    data class Not(val part: BrowseQuery) : BrowseQuery

    data class Match(val term: BrowseSearchTerm) : BrowseQuery
}

internal sealed interface BrowseSearchTerm {
    /** Plain words: in a field, the deck, the note type or a tag. */
    data class Text(val pattern: SearchPattern) : BrowseSearchTerm

    data class Field(val name: String, val pattern: SearchPattern) : BrowseSearchTerm

    data class Deck(val pattern: SearchPattern) : BrowseSearchTerm

    /** A tag or its child tags; null is `tag:none`, a note without tags. */
    data class Tag(val pattern: SearchPattern?) : BrowseSearchTerm

    data class Notetype(val pattern: SearchPattern) : BrowseSearchTerm

    /** `card:2`: the second template (or cloze 2). */
    data class TemplateNumber(val number: Int) : BrowseSearchTerm

    /** `card:Reverse`: a template by name. */
    data class TemplateName(val pattern: SearchPattern) : BrowseSearchTerm

    /** new, learning, review, suspended, due, local or waiting. */
    data class State(val value: String) : BrowseSearchTerm

    data class Flag(val flag: Int) : BrowseSearchTerm

    data class CardIds(val ids: Set<Long>) : BrowseSearchTerm

    data class NotetypeIds(val ids: Set<Long>) : BrowseSearchTerm

    data class Created(val filter: BrowseCreatedFilter) : BrowseSearchTerm

    data class AddedWithin(val days: Int) : BrowseSearchTerm

    /** A search Kelma can't make (it finds nothing). */
    data class Unsupported(val search: String) : BrowseSearchTerm
}

/**
 * Text to match, as written in a search: `*` any text, `_` one character, `\x` the character x itself. Case is
 * ignored, as in Anki.
 */
internal class SearchPattern private constructor(
    /** The text itself, when it has no wildcards (compared directly, which is faster). */
    private val literal: String,
    private val wildcards: Regex?,
) {
    /** The whole of [value] matches (a field, a deck, a tag, a note type's name). */
    fun matchesWhole(value: String): Boolean = wildcards?.matches(value) ?: literal.equals(value, ignoreCase = true)

    /** It appears somewhere in [value]. */
    fun foundIn(value: String): Boolean =
        wildcards?.containsMatchIn(value) ?: value.contains(literal, ignoreCase = true)

    override fun equals(other: Any?): Boolean =
        other is SearchPattern && literal == other.literal && wildcards?.pattern == other.wildcards?.pattern

    override fun hashCode(): Int = (wildcards?.pattern ?: literal).hashCode()

    override fun toString(): String = wildcards?.pattern ?: literal

    companion object {
        fun of(written: String): SearchPattern {
            val plain = StringBuilder()
            val pattern = StringBuilder()
            var wild = false
            var index = 0
            while (index < written.length) {
                val char = written[index]
                when {
                    char == '\\' && index + 1 < written.length -> {
                        index++
                        plain.append(written[index])
                        pattern.append(Regex.escape(written[index].toString()))
                    }
                    char == '*' -> {
                        wild = true
                        pattern.append(".*")
                    }
                    char == '_' -> {
                        wild = true
                        pattern.append('.')
                    }
                    else -> {
                        plain.append(char)
                        pattern.append(Regex.escape(char.toString()))
                    }
                }
                index++
            }
            val options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            val wildcards = if (wild) Regex(pattern.toString(), options) else null
            return SearchPattern(plain.toString(), wildcards)
        }
    }
}

/** Reads a search as Anki does: `or` binds less tightly than the implied `and`; `-` and parentheses as usual. */
internal fun parseBrowseSearch(search: String): BrowseQuery {
    val tokens = SearchTokens(tokenize(search))
    return tokens.or().also { tokens.skipRest() }
}

private sealed interface SearchToken {
    data object Open : SearchToken

    data object Close : SearchToken

    data object Negate : SearchToken

    data object Or : SearchToken

    data object And : SearchToken

    /** One search, its quotes removed and its escapes kept. */
    data class Atom(val text: String) : SearchToken
}

private class SearchTokens(private val tokens: List<SearchToken>) {
    private var at = 0

    fun or(): BrowseQuery {
        val parts = mutableListOf(and())
        while (peek() == SearchToken.Or) {
            at++
            parts += and()
        }
        return parts.singleOrNull() ?: BrowseQuery.AnyOf(parts)
    }

    private fun and(): BrowseQuery {
        val parts = mutableListOf<BrowseQuery>()
        while (true) {
            when (peek()) {
                null, SearchToken.Close, SearchToken.Or -> break
                SearchToken.And -> at++
                else -> parts += unary()
            }
        }
        return parts.singleOrNull() ?: BrowseQuery.All(parts)
    }

    private fun unary(): BrowseQuery = when (val token = tokens[at++]) {
        SearchToken.Negate -> if (peek() == null) BrowseQuery.All(emptyList()) else BrowseQuery.Not(unary())
        SearchToken.Open -> or().also { if (peek() == SearchToken.Close) at++ }
        is SearchToken.Atom -> BrowseQuery.Match(searchTerm(token.text))
        else -> BrowseQuery.All(emptyList())
    }

    /** A stray `)` while typing is ignored. */
    fun skipRest() {
        at = tokens.size
    }

    private fun peek(): SearchToken? = tokens.getOrNull(at)
}

/** Splits a search into parentheses, `-`, `or`, `and` and searches; quotes and escapes keep text together. */
private fun tokenize(search: String): List<SearchToken> {
    val tokens = mutableListOf<SearchToken>()
    var index = 0
    while (index < search.length) {
        val char = search[index]
        when {
            char.isWhitespace() -> index++
            char == '(' -> tokens += SearchToken.Open.also { index++ }
            char == ')' -> tokens += SearchToken.Close.also { index++ }
            // A minus excludes what follows it; alone (while typing), it is nothing yet.
            char == '-' && (index + 1 == search.length || search[index + 1].isWhitespace()) -> index++
            char == '-' -> tokens += SearchToken.Negate.also { index++ }
            else -> {
                val text = StringBuilder()
                var quoted = false
                var hadQuotes = false
                while (index < search.length) {
                    val next = search[index]
                    if (!quoted && (next.isWhitespace() || next == '(' || next == ')')) break
                    if (next == '\\' && index + 1 < search.length) {
                        text.append(next).append(search[index + 1])
                        index += 2
                        continue
                    }
                    if (next == '"') {
                        quoted = !quoted
                        hadQuotes = true
                    } else {
                        text.append(next)
                    }
                    index++
                }
                val atom = text.toString()
                tokens += when {
                    atom.isEmpty() -> continue
                    hadQuotes -> SearchToken.Atom(atom)
                    atom.equals("or", ignoreCase = true) -> SearchToken.Or
                    atom.equals("and", ignoreCase = true) -> SearchToken.And
                    else -> SearchToken.Atom(atom)
                }
            }
        }
    }
    return tokens
}

/** Anki's searches with nothing to look at in Kelma, which find no cards here. */
private val NotInKelma =
    setOf("nid", "rated", "prop", "dupe", "introduced", "re", "nc", "w", "resched", "preset", "did")

private fun searchTerm(written: String): BrowseSearchTerm {
    val colon = written.indexOfUnescaped(':')
    if (colon <= 0) return BrowseSearchTerm.Text(SearchPattern.of(written))
    val key = written.substring(0, colon).unescaped()
    val value = written.substring(colon + 1)
    return when (key.lowercase()) {
        "deck" -> BrowseSearchTerm.Deck(SearchPattern.of(value))
        "tag" -> BrowseSearchTerm.Tag(if (value.equals("none", ignoreCase = true)) null else SearchPattern.of(value))
        "note" -> BrowseSearchTerm.Notetype(SearchPattern.of(value))
        "card" -> value.toIntOrNull()?.let(BrowseSearchTerm::TemplateNumber)
            ?: BrowseSearchTerm.TemplateName(SearchPattern.of(value))
        "is" -> when (val state = value.lowercase()) {
            "new", "review", "memorizing", "stable", "suspended", "due", "local", "waiting" ->
                BrowseSearchTerm.State(state)
            "learn", "learning" -> BrowseSearchTerm.State("learning")
            else -> BrowseSearchTerm.Unsupported(written)
        }
        "flag" -> value.toIntOrNull()?.takeIf { it in 0..7 }?.let(BrowseSearchTerm::Flag)
            ?: BrowseSearchTerm.Unsupported(written)
        "cid" -> ids(value)?.let(BrowseSearchTerm::CardIds) ?: BrowseSearchTerm.Unsupported(written)
        "mid" -> ids(value)?.let(BrowseSearchTerm::NotetypeIds) ?: BrowseSearchTerm.Unsupported(written)
        "created" -> BrowseSearchTerm.Created(parseBrowseCreatedFilter(value.lowercase()))
        "added" -> value.toIntOrNull()?.takeIf { it > 0 }?.let(BrowseSearchTerm::AddedWithin)
            ?: BrowseSearchTerm.Unsupported(written)
        in NotInKelma -> BrowseSearchTerm.Unsupported(written)
        else -> BrowseSearchTerm.Field(key, SearchPattern.of(value))
    }
}

private fun ids(value: String): Set<Long>? =
    value.split(',').map { it.trim().toLongOrNull() ?: return null }.toSet().takeIf { it.isNotEmpty() }

private fun String.indexOfUnescaped(char: Char): Int {
    var index = 0
    while (index < length) {
        if (this[index] == '\\') index += 2 else if (this[index] == char) return index else index++
    }
    return -1
}

private fun String.unescaped(): String = replace(Regex("""\\(.)"""), "$1")

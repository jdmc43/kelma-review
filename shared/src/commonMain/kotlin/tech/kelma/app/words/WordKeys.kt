package tech.kelma.app.words

import tech.kelma.app.normalizeNfc
import tech.kelma.app.normalizeNfd

/**
 * A language's word rules, from its lexicon net (`rules`): Arabic script folds spellings and strips clitics,
 * Russian and Ukrainian drop stress marks, Romanian writes ș and ț, some languages also find words written
 * without diacritics, Hebrew drops its points (marks), Persian and Urdu write Arabic's ي ى ك as ی ک and drop the
 * zero-width non-joiner (persian). Chinese, Japanese and Thai are written without spaces (unspaced).
 */
internal data class LexiconRules(
    val arabic: Boolean = false,
    val stress: Boolean = false,
    val romanian: Boolean = false,
    val fold: Boolean = false,
    val marks: Boolean = false,
    val persian: Boolean = false,
    val unspaced: Boolean = false,
    val darija: Boolean = false,
) {
    /** Words are also looked up by a folded key ([foldKey]). */
    val folds: Boolean get() = fold || darija
}

// Hebrew's points and cantillation marks (not its letters, maqaf, sof pasuq or geresh).
private fun isHebrewPoint(char: Char): Boolean =
    char.code in 0x0591..0x05BD || char.code == 0x05BF || char.code in 0x05C1..0x05C2 || char.code in 0x05C4..0x05C5 ||
        char.code == 0x05C7

private val ArabicMarkRanges = listOf(
    0x0610..0x061A, 0x064B..0x065F, 0x0670..0x0670, 0x06D6..0x06DC, 0x06DF..0x06E8, 0x06EA..0x06ED, 0x0640..0x0640,
)

internal fun isArabicMark(char: Char): Boolean = ArabicMarkRanges.any { char.code in it }

/** Text without Arabic's optional marks and the tatweel (every language: a card's word is often vowelled). */
internal fun stripArabicMarks(text: String): String = text.filterNot(::isArabicMark)

/** An Arabic word's spelling-free key: no marks, one alef, ى as ي, ة as ه. */
internal fun arabicKey(word: String): String = stripArabicMarks(normalizeNfc(word))
    .map { char ->
        when (char) {
            'أ', 'إ', 'آ', 'ٱ' -> 'ا'
            'ى' -> 'ي'
            'ة' -> 'ه'
            else -> char
        }
    }
    .joinToString("")
    .trim()

/**
 * A written word's key, as Kelma keys words (and as @kelma/words' keys.mjs): NFC, lower case, a typographic
 * apostrophe as the plain one, without Arabic's optional marks; plus the language's [rules].
 */
internal fun wordKey(word: String, rules: LexiconRules = LexiconRules()): String {
    var text = normalizeNfc(word).trim().lowercase().replace('’', '\'').replace('ʼ', '\'')
    if (rules.stress) text = normalizeNfc(normalizeNfd(text).filterNot { it == '\u0300' || it == '\u0301' })
    if (rules.romanian) text = text.replace('ş', 'ș').replace('ţ', 'ț')
    if (rules.marks) text = text.filterNot(::isHebrewPoint)
    if (rules.persian) text = text.replace('ي', 'ی').replace('ى', 'ی').replace('ك', 'ک').replace("\u200c", "")
    text = stripArabicMarks(text)
    return if (rules.arabic) arabicKey(text) else text
}

/** Russian: ё is often written е. The other key a word can be found by, or "". */
internal fun alternateKey(key: String, rules: LexiconRules): String =
    if (rules.stress && 'ё' in key) key.replace('ё', 'е') else ""

/** A key without any diacritic, for text written without them (Romanian "asa" for "așa"); Darija's many spellings as one. */
internal fun foldKey(key: String, rules: LexiconRules = LexiconRules()): String =
    if (rules.darija) foldDarija(key) else normalizeNfc(normalizeNfd(key).filterNot(::isCombiningMark))

private val DarijaNegation = Regex("^ما(\\p{L}{2,})ش$")
private val DarijaPresent = Regex("^كا(?=[نتي]\\p{L}{2})")
private val ArabiziNegation = Regex("^ma(.{3,})(?:ch|sh)$")
private val DoubledLetter = Regex("(.)\\1+")

/**
 * Darija has no fixed spelling (keys.mjs foldDarija). In Arabic script the present's ka- is written كا or ك (كاتخرج, كتخرج),
 * and "not" around the verb joined (ماكانعرفش). In Latin letters: x, 5 and kh; sh and ch; 9 and q; 8 and h; ou, u, w
 * and o; i and y; short e written or not (katkhrej, katkhrj, katxrj); a letter doubled or not.
 */
private fun foldDarija(key: String): String {
    if (key.any { it in '\u0600'..'\u06FF' }) {
        return key.replace(DarijaNegation) { it.groupValues[1] }.replace(DarijaPresent, "ك")
    }
    if (key.none { it in 'a'..'z' }) return key
    return normalizeNfd(key).filterNot(::isCombiningMark)
        .replace(ArabiziNegation) { it.groupValues[1] }
        .replace("kh", "K").replace('x', 'K').replace('5', 'K').replace("gh", "G").replace("sh", "C").replace("ch", "C")
        .replace('9', 'q').replace('8', 'h').replace("ou", "o").replace('u', 'o').replace('w', 'o').replace('y', 'i')
        .filterNot { it == 'e' || it == '2' || it == '\'' }
        .replace(DoubledLetter) { it.groupValues[1] }
}

internal fun isCombiningMark(char: Char): Boolean = when (char.category) {
    CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK -> true
    else -> false
}

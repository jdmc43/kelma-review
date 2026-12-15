package tech.kelma.app.words

import tech.kelma.app.normalizeNfc
import tech.kelma.app.normalizeNfd

/**
 * Romanization rules for the scripts that write their sounds (@kelma/words' romanize-scripts.mjs, checked against
 * its shared fixture): Korean (the Revised Romanization, with its sound changes across syllables); Hindi, Marathi,
 * Nepali, Bengali, Tamil, Telugu (Wiktionary's and ISO 15919's letters, Hindi's silent a dropped); Classical Greek
 * (the scholarly romanization); Japanese kana (modified Hepburn); Bulgarian, Serbian, Macedonian, Belarusian, Kazakh,
 * Georgian and Armenian by their national systems.
 */
internal val ScriptLanguages =
    listOf("ko", "hi", "mr", "ne", "bn", "ta", "te", "grc", "ja", "bg", "sr", "mk", "be", "kk", "ka", "hy")

/** A word in one of these scripts in Latin letters; null: not one of their languages. */
internal fun romanizeScript(word: String, language: String): String? = when (language) {
    "ko" -> romanizeKorean(word)
    "hi", "mr", "ne", "bn", "ta", "te" -> romanizeBrahmic(word, language)
    "grc" -> romanizeClassicalGreek(word)
    "ja" -> romanizeKana(word)
    "bg", "sr", "mk", "be", "kk" -> byTable(word, Cyrillic.getValue(language))
    "ka" -> byTable(word, Georgian)
    "hy" -> byTable(word, Armenian, initialE = true)
    else -> null
}

/** A letter outside the Latin blocks (and the modifier letters the systems use: ʼ ʹ ʻ): one the rules didn't read. */
internal fun hasUnreadLetter(text: String): Boolean = text.any { char ->
    char.isSurrogate() || char.isLetter() && !(char.code <= 0x02FF || char.code in 0x1E00..0x1EFF ||
        char.code in 0x2C60..0x2C7F || char.code in 0xA720..0xA7FF)
}

// ---------------------------------------------------------------- Korean

private val KoInitial = listOf(
    "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h",
)
private val KoAspirated = mapOf(0 to "k", 3 to "t", 12 to "ch")
private val KoMedial = listOf(
    "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we", "wi", "yu", "eu",
    "ui", "i",
)

// Finals by index (0: none), as written at a word's end or before a consonant.
private val KoFinal = listOf(
    "", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "l", "l", "l", "p", "l", "m", "p", "p", "t", "t", "ng", "t",
    "t", "k",
    "t", "p", "t",
)

// A final's sound carried onto a following vowel (linking): 먹어 meogeo.
private val KoFinalLinked = listOf(
    "", "g", "kk", "ks", "n", "nj", "nh", "d", "r", "lg", "lm", "lb", "ls", "lt", "lp", "lh", "m", "b", "ps", "s", "ss",
    "ng",
    "j", "ch", "k", "t", "p", "h",
)

private data class Syllable(val initial: Int, val medial: Int, val final: Int)

private fun romanizeKorean(word: String): String {
    val syllables = mutableListOf<Syllable>()
    val out = StringBuilder()
    fun flush() {
        for ((index, syllable) in syllables.withIndex()) {
            val (initial, medial, final) = syllable
            val next = syllables.getOrNull(index + 1)
            val previous = syllables.getOrNull(index - 1)
            var onset = KoInitial[initial]
            if (previous != null) {
                val before = previous.final
                onset = when {
                    // ㄴ+ㄹ, ㄹ+ㄴ, ㄹ+ㄹ: ll.
                    initial == 5 && (before == 4 || before == 8) -> "l"
                    initial == 2 && before == 8 -> "l"
                    // ㅎ before ㄱ ㄷ ㅈ: their aspirated sound.
                    before == 27 && initial in KoAspirated -> KoAspirated.getValue(initial)
                    // ㄹ after a final that isn't ㄴ or ㄹ: n.
                    initial == 5 && before != 0 -> "n"
                    else -> onset
                }
            }
            var coda = KoFinal[final]
            if (next != null && final != 0) {
                coda = when {
                    next.initial == 11 && final != 21 ->
                        mapOf("nh" to "n", "lh" to "r", "h" to "")[KoFinalLinked[final]] ?: KoFinalLinked[final]
                    next.initial == 2 || next.initial == 6 || (next.initial == 5 && final != 8 && final != 4) ->
                        // Nasalization: k t p before n m (and before an r read n) become ng n m.
                        mapOf("k" to "ng", "t" to "n", "p" to "m")[coda] ?: coda
                    next.initial == 5 && final == 4 -> "l"
                    final == 27 -> ""
                    else -> coda
                }
            }
            out.append(onset).append(KoMedial[medial]).append(coda)
        }
        syllables.clear()
    }
    for (char in word) {
        val code = char.code - 0xAC00
        if (code in 0 until 11172) {
            syllables += Syllable(code / 588, (code % 588) / 28, code % 28)
        } else {
            flush()
            out.append(char)
        }
    }
    flush()
    return out.toString()
}

// ---------------------------------------------------------------- Indic scripts (Devanagari, Bengali, Tamil, Telugu)

// Offsets within each script's Unicode block (they line up across the Brahmic blocks).
private val BrahmicConsonants = mapOf(
    0x15 to "k", 0x16 to "kh", 0x17 to "g", 0x18 to "gh", 0x19 to "ṅ", 0x1a to "c", 0x1b to "ch", 0x1c to "j",
    0x1d to "jh",
    0x1e to "ñ", 0x1f to "ṭ", 0x20 to "ṭh", 0x21 to "ḍ", 0x22 to "ḍh", 0x23 to "ṇ", 0x24 to "t", 0x25 to "th",
    0x26 to "d",
    0x27 to "dh", 0x28 to "n", 0x29 to "ṉ", 0x2a to "p", 0x2b to "ph", 0x2c to "b", 0x2d to "bh", 0x2e to "m",
    0x2f to "y",
    0x30 to "r", 0x31 to "ṟ", 0x32 to "l", 0x33 to "ḷ", 0x34 to "ḻ", 0x35 to "v", 0x36 to "ś", 0x37 to "ṣ", 0x38 to "s",
    0x39 to "h",
)

// Devanagari's nukta letters (Persian and English sounds), combined and precomposed.
private val Nukta = mapOf(
    "k" to "q", "kh" to "x", "g" to "ġ", "j" to "z", "ph" to "f", "ḍ" to "ṛ", "ḍh" to "ṛh", "y" to "ẏ",
)
private val DevanagariNuktaLetters =
    mapOf(0x58 to "q", 0x59 to "x", 0x5a to "ġ", 0x5b to "z", 0x5c to "ṛ", 0x5d to "ṛh", 0x5e to "f", 0x5f to "ẏ")
private val BrahmicVowels = mapOf(
    0x05 to "a", 0x06 to "ā", 0x07 to "i", 0x08 to "ī", 0x09 to "u", 0x0a to "ū", 0x0b to "r̥", 0x0c to "l̥",
    0x0e to "e",
    0x0f to "e", 0x10 to "ai", 0x12 to "o", 0x13 to "o", 0x14 to "au", 0x60 to "r̥̄", 0x0d to "ê", 0x11 to "ô",
)
private val BrahmicSigns = mapOf(
    0x3e to "ā", 0x3f to "i", 0x40 to "ī", 0x41 to "u", 0x42 to "ū", 0x43 to "r̥", 0x44 to "r̥̄", 0x46 to "e",
    0x47 to "e",
    0x48 to "ai", 0x4a to "o", 0x4b to "o", 0x4c to "au", 0x45 to "ê", 0x49 to "ô", 0x62 to "l̥",
)

// Tamil and Telugu write short and long e o apart: ISO's e ē, o ō.
private val SouthVowels = mapOf(0x0e to "e", 0x0f to "ē", 0x12 to "o", 0x13 to "ō")
private val SouthSigns = mapOf(0x46 to "e", 0x47 to "ē", 0x4a to "o", 0x4b to "ō")
private val ScriptBase = mapOf(
    "hi" to 0x0900, "mr" to 0x0900, "ne" to 0x0900, "bn" to 0x0980, "ta" to 0x0B80, "te" to 0x0C00,
)
private val BengaliExtra = mapOf(0x5c to "ṛ", 0x5d to "ṛh", 0x5f to "ẏ")
private const val Candrabindu = "\u0303"

/** A consonant (with its vowel: the inherent one, a sign's, or none: ""), a vowel, a mark, or another character. */
private class BrahmicUnit(
    var consonant: String? = null,
    var vowel: String? = null,
    var inherent: Boolean = false,
    var mark: String? = null,
    val other: String? = null,
)

private fun romanizeBrahmic(word: String, language: String): String {
    val base = ScriptBase.getValue(language)
    val south = language == "ta" || language == "te"
    val inherent = if (language == "bn") "o" else "a"
    val units = mutableListOf<BrahmicUnit>()
    for (char in word) {
        val offset = char.code - base
        if (offset !in 0..0x7f) {
            units += BrahmicUnit(other = char.toString())
            continue
        }
        val last = units.lastOrNull()
        val consonant = BrahmicConsonants[offset]
            ?: DevanagariNuktaLetters[offset]?.takeIf { language != "bn" && base == 0x0900 }
        val sign = (if (south) SouthSigns[offset] else null) ?: BrahmicSigns[offset]
        val vowel = (if (south) SouthVowels[offset] else null) ?: BrahmicVowels[offset]
        when {
            consonant != null -> units += BrahmicUnit(consonant, inherent, inherent = true)
            // Bengali's ড় ঢ় য়.
            language == "bn" && offset in BengaliExtra ->
                units += BrahmicUnit(BengaliExtra.getValue(offset), inherent, inherent = true)
            offset == 0x3c && last?.consonant != null -> last.consonant = Nukta[last.consonant] ?: last.consonant
            offset == 0x4d && last?.consonant != null -> {
                last.vowel = ""
                last.inherent = false
            }
            sign != null && last?.consonant != null -> {
                last.vowel = sign
                last.inherent = false
            }
            vowel != null -> units += BrahmicUnit(vowel = vowel)
            offset == 0x02 -> units += BrahmicUnit(mark = if (south) "ṁ" else "ṃ")
            offset == 0x01 -> units += BrahmicUnit(mark = Candrabindu)
            offset == 0x03 -> units += BrahmicUnit(mark = "ḥ")
            language == "bn" && (offset == 0x70 || offset == 0x71) ->
                units += BrahmicUnit("r", inherent, inherent = true)
            // Khanda ta.
            language == "bn" && offset == 0x4e -> units += BrahmicUnit("t", "", inherent = false)
            else -> units += BrahmicUnit(other = char.toString())
        }
    }
    dropSchwas(units, language)
    // Anusvara: the nasal of the consonant after it (हिंदी hindī), ṃ before anything else (Bengali's ং: ṅ).
    for ((index, unit) in units.withIndex()) {
        if (unit.mark != "ṃ" && unit.mark != "ṁ") continue
        val next = units.getOrNull(index + 1)?.consonant
        val nasal = if (language == "bn") "ṅ" else next?.let(::nasalOf)
        if (nasal != null) unit.mark = nasal
    }
    var out = ""
    for (unit in units) {
        out = when {
            unit.other != null -> out + unit.other
            unit.mark == Candrabindu ->
                if (out.isNotEmpty() && out.last() in "aeiouāīūêô") out + Candrabindu else out + "ṃ"
            unit.mark != null -> out + unit.mark
            else -> out + (unit.consonant ?: "") + (unit.vowel ?: "")
        }
    }
    // Bengali has no long vowels to tell apart: a i u, and its diphthongs oi ou.
    if (language == "bn") {
        out = out.replace("ā", "a").replace("ī", "i").replace("ū", "u").replace("ai", "oi").replace("au", "ou")
    }
    return normalizeNfc(out)
}

private fun nasalOf(consonant: String): String? = when (consonant.firstOrNull()) {
    'k', 'g' -> "ṅ"
    'c', 'j' -> "ñ"
    'ṭ', 'ḍ' -> "ṇ"
    't', 'd', 'n' -> "n"
    'p', 'b', 'm' -> "m"
    else -> null
}

/**
 * The inherent vowel isn't said at a word's end after one consonant (Hindi, Marathi, Nepali, Bengali: कमल kamal; kept
 * after a cluster: सत्य satya), nor (Hindi, Marathi) in V C a C V, read from the end (समझना samajhnā), unless a nasal
 * comes before it (ज़िंदगी zindagī).
 */
private fun dropSchwas(units: List<BrahmicUnit>, language: String) {
    if (language !in listOf("hi", "mr", "ne", "bn")) return
    val letters = units.filter { it.consonant != null || it.vowel != null }
    val last = letters.lastOrNull()
    val before = letters.getOrNull(letters.size - 2)
    val afterCluster = before?.consonant != null && before.vowel == ""
    if (last?.consonant != null && last.inherent && before != null && !afterCluster) {
        last.vowel = ""
    }
    if (language != "hi" && language != "mr") return
    var index = letters.size - 2
    while (index >= 1) {
        val unit = letters[index]
        val previous = letters[index - 1]
        val next = letters[index + 1]
        val nasalBefore = units.getOrNull(units.indexOf(unit) - 1)?.mark in listOf("ṃ", "ṁ")
        if (unit.consonant != null && unit.inherent && !previous.vowel.isNullOrEmpty() && next.consonant != null &&
            !next.vowel.isNullOrEmpty() && !nasalBefore
        ) {
            unit.vowel = ""
            index--
        }
        index--
    }
}

// ---------------------------------------------------------------- Classical Greek

private val ClassicalGreek = mapOf(
    'α' to "a", 'β' to "b", 'γ' to "g", 'δ' to "d", 'ε' to "e", 'ζ' to "z", 'η' to "ē", 'θ' to "th", 'ι' to "i",
    'κ' to "k",
    'λ' to "l", 'μ' to "m", 'ν' to "n", 'ξ' to "x", 'ο' to "o", 'π' to "p", 'ρ' to "r", 'σ' to "s", 'ς' to "s",
    'τ' to "t",
    'υ' to "y", 'φ' to "ph", 'χ' to "kh", 'ψ' to "ps", 'ω' to "ō", 'ϝ' to "w",
)
private const val GreekVowels = "αεηιουω"
private const val Diaeresis = '\u0308'
private const val RoughBreathing = '\u0314'

private class AncientLetter(val char: Char, var marks: String = "") {
    val lower: Char get() = char.lowercaseChar()
}

private fun romanizeClassicalGreek(word: String): String {
    val letters = mutableListOf<AncientLetter>()
    for (char in normalizeNfd(word)) {
        if (char.isCombiningMark() && letters.isNotEmpty()) {
            letters.last().marks += char
        } else {
            letters += AncientLetter(char)
        }
    }
    val out = StringBuilder()
    var rough = false
    var start = true
    var index = 0
    while (index < letters.size) {
        val letter = letters[index]
        val latin = ClassicalGreek[letter.lower]
        if (latin == null) {
            out.append(letter.char).append(letter.marks)
            start = !letter.char.isLetter()
            index++
            continue
        }
        val next = letters.getOrNull(index + 1)
        var text = latin
        var marks = letter.marks
        // Diphthongs: υ is u in αυ ευ ηυ ου, ι joins αι ει οι υι (breathing and accent sit on the second letter).
        if (next != null && next.lower == 'υ' && letter.lower in "αεηο" && Diaeresis !in next.marks) {
            text = latin + "u"
            marks += next.marks
            index++
        } else if (next != null && next.lower == 'ι' && letter.lower in "αεου" && Diaeresis !in next.marks) {
            text = latin + "i"
            marks += next.marks
            index++
        }
        if (RoughBreathing in marks) rough = true
        if (letter.lower == 'ρ' && start) rough = false
        val accent = when {
            '\u0301' in marks -> "\u0301"
            '\u0300' in marks -> "\u0300"
            '\u0342' in marks -> "\u0302"
            else -> ""
        }
        // The accent on the last vowel written; a circumflex replaces a macron (ῶ ô).
        val at = text.indexOfLast { it in "aeiouyēō" }
        if (accent.isNotEmpty() && at >= 0) {
            val vowel = if (accent == "\u0302") mapOf('ē' to 'e', 'ō' to 'o')[text[at]] ?: text[at] else text[at]
            text = text.substring(0, at) + vowel + accent + text.substring(at + 1)
        }
        if ('\u0345' in marks) text += "i" // iota subscript
        // ῥ: a word's first rho is breathed (rh).
        if (letter.lower == 'ρ' && (RoughBreathing in marks || start)) text = "rh"
        if (start && rough && letter.lower in GreekVowels) {
            text = "h$text"
            rough = false
        }
        if (letter.lower == 'γ' && next != null && next.lower in "γκξχ") text = "n"
        out.append(if (letter.char != letter.lower) text.replaceFirstChar { it.uppercaseChar() } else text)
        start = false
        index++
    }
    return normalizeNfc(out.toString())
}

// ---------------------------------------------------------------- Japanese kana

private val Kana = mapOf(
    'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o", 'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke",
    'こ' to "ko", 'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so", 'た' to "ta", 'ち' to "chi",
    'つ' to "tsu", 'て' to "te", 'と' to "to", 'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
    'は' to "ha",
    'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho", 'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
    'や' to "ya", 'ゆ' to "yu", 'よ' to "yo", 'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro", 'わ' to "wa",
    'ゐ' to "i", 'ゑ' to "e", 'を' to "o", 'ん' to "n", 'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
    'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo", 'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de",
    'ど' to "do", 'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo", 'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu",
    'ぺ' to "pe", 'ぽ' to "po", 'ゔ' to "vu", 'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
)
private val SmallY = mapOf('ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo")
private val Macron = mapOf('a' to 'ā', 'i' to 'ī', 'u' to 'ū', 'e' to 'ē', 'o' to 'ō')

// Particles said otherwise than written, as words of their own (Hepburn writes them as said); the greetings too.
private val Particles = mapOf("は" to "wa", "へ" to "e", "こんにちは" to "konnichiwa", "こんばんは" to "konbanwa")

/** Katakana as hiragana (the same sounds), so one table reads both. */
private fun toHiragana(text: String): String =
    text.map { if (it.code in 0x30A1..0x30F6) (it.code - 0x60).toChar() else it }.joinToString("")

private fun romanizeKana(word: String): String {
    Particles[word]?.let { return it }
    val text = toHiragana(word)
    var out = ""
    var double = false
    var index = 0
    while (index < text.length) {
        val char = text[index]
        val next = text.getOrNull(index + 1)
        index++
        if (char == 'っ') {
            double = true
            continue
        }
        if (char == 'ー') {
            if (out.isNotEmpty() && out.last() in Macron) out = out.dropLast(1) + Macron.getValue(out.last())
            continue
        }
        var syllable = Kana[char]
        if (syllable == null) {
            out += char
            double = false
            continue
        }
        if (next != null && next in SmallY && syllable.endsWith("i") && syllable.length > 1) {
            // きゃ kya, しゃ sha, ちゃ cha, じゃ ja.
            val stem = syllable.dropLast(1)
            syllable = (if (stem.endsWith("sh") || stem.endsWith("ch") || stem.endsWith("j")) stem else stem + "y") +
                SmallY.getValue(next).drop(1)
            index++
        } else if (next != null && next in "ぁぃぅぇぉ") {
            // ファ fa, ティ ti, チェ che, ヴァ va, ウェ we: the small vowel replaces the syllable's.
            val consonant = if (syllable.last() in "aiueo") syllable.dropLast(1) else syllable
            syllable = (if (char == 'う') "w" else consonant) + Kana.getValue(next)
            index++
        }
        if (double) {
            syllable = (if (syllable.startsWith("ch")) "t" else syllable.take(1)) + syllable
            double = false
        }
        if (char == 'ん' && next != null && toHiragana(next.toString()).first() in "あいうえおやゆよ") syllable = "n'"
        // Long vowels: おう and おお ō, うう ū (a word's kana as written: とうきょう tōkyō).
        val lastVowel = out.lastOrNull()
        if ((char == 'う' && lastVowel != null && lastVowel in "ou") || (char == 'お' && lastVowel == 'o')) {
            out = out.dropLast(1) + Macron.getValue(out.last())
            continue
        }
        out += syllable
    }
    return out
}

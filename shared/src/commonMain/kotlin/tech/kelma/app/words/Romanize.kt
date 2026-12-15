package tech.kelma.app.words

import tech.kelma.app.normalizeNfc
import tech.kelma.app.normalizeNfd

/**
 * Romanization (@kelma/words' romanize.mjs, checked against its shared fixture): a word in a non-Latin script in
 * Latin letters by fixed rules, offline. Russian BGN/PCGN; Ukrainian the national system (2010); Greek ELOT 743;
 * each with its stress or accent kept. Arabic from its vowel marks with ALA-LC's letters (al- with sun letters
 * assimilated, tāʾ marbūṭa, tanwīn), null for a word written without marks. Darija in the Darija chat alphabet the
 * Darija Open Dataset writes (3 ع, 7 ح, 9 ق, 2 ء).
 */
internal val RomanizedLanguages = listOf("ru", "uk", "el", "ar", "ary")

/** Every language a word can be romanized in by rules (RomanizeScripts.kt adds Korean, the Indic scripts…). */
internal val RuleLanguages = RomanizedLanguages + ScriptLanguages

/** Languages romanized from their net's readings (@kelma/words' reading.mjs): their dictionaries'. */
internal val ReadingLanguages = listOf("zh", "yue", "ja", "he", "fa", "ur", "th")

/** Every language a word can be romanized in. */
internal val RomanLanguages = (RuleLanguages + ReadingLanguages).distinct()

private const val Acute = '\u0301'

internal fun romanize(text: String, language: String): String? {
    val word = normalizeNfc(text)
    if (word.isEmpty()) return null
    return when (language) {
        "ru" -> romanizeCyrillic(word, ::russianLetter)
        "uk" -> romanizeCyrillic(word, ::ukrainianLetter)
        "el" -> romanizeGreek(word)
        "ar" -> romanizeArabic(word, darija = false)
        "ary" -> romanizeArabic(word, darija = true)
        // Letters the rules can't read (Japanese kanji: their reading is a word list's): none.
        else -> romanizeScript(word, language)?.takeUnless(::hasUnreadLetter)?.let(::normalizeNfc)?.ifEmpty { null }
    }
}

/** A lemma's headword and forms romanized ([romanizationsOf]). */
internal data class LemmaRomanizations(val headword: String?, val forms: Map<String, String>) {
    fun of(text: String): String? = forms[text]
}

/**
 * A lemma's headword and forms romanized. A language romanized from its dictionary (Chinese, Japanese, Hebrew…): the
 * net's readings, else the rules. Darija: a form the Darija Open Dataset spells in Latin letters too (the same tags
 * with `latin`: كليت and klit) has that spelling, the headword the Latin one tagged `latin` alone; every other form,
 * the rules. The Latin spellings themselves aren't romanized.
 */
internal fun romanizationsOf(headword: String, forms: List<LemmaForm>, language: String, net: WordNet? = null): LemmaRomanizations {
    if (net != null && language !in RomanizedLanguages) {
        val reading = { word: String -> net.romanOf(word) ?: romanize(word, language) }
        val result = linkedMapOf<String, String>()
        for (form in forms) if (form.form !in result) reading(form.form)?.let { result[form.form] = it }
        return LemmaRomanizations(reading(headword), result)
    }
    if (language !in RuleLanguages) return LemmaRomanizations(null, emptyMap())
    val tagSet = { tags: String -> tags.split(' ').filter { it.isNotBlank() }.distinct().sorted().joinToString(" ") }
    val latin = { text: String -> text.any { it in 'a'..'z' || it in 'A'..'Z' } }
    val latinByTags = mutableMapOf<String, String>()
    var latinHeadword: String? = null
    if (language == "ary") {
        for (form in forms) {
            if (!latin(form.form)) continue
            for (tagging in form.tags) {
                val words = tagging.split(' ')
                if ("latin" !in words) continue
                val rest = tagSet(words.filter { it != "latin" }.joinToString(" "))
                if (rest.isEmpty()) latinHeadword = latinHeadword ?: form.form else latinByTags.getOrPut(rest) { form.form }
            }
        }
    }
    val result = linkedMapOf<String, String>()
    for (form in forms) {
        if (latin(form.form) || form.form in result) continue
        val roman = form.tags.firstNotNullOfOrNull { latinByTags[tagSet(it)] } ?: romanize(form.form, language)
        if (roman != null) result[form.form] = roman
    }
    return LemmaRomanizations(latinHeadword ?: romanize(headword, language), result)
}

// ---------------------------------------------------------------- Cyrillic

private const val CyrillicVowels = "аеёиоуыэюяєіїАЕЁИОУЫЭЮЯЄІЇ"
private val Russian = mapOf(
    'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "yo", 'ж' to "zh", 'з' to "z",
    'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r",
    'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh",
    'щ' to "shch", 'ъ' to "ʺ", 'ы' to "y", 'ь' to "ʹ", 'э' to "e", 'ю' to "yu", 'я' to "ya",
    // The old orthography's letters (dated forms: читаетъ, лѣсъ).
    'ѣ' to "ě", 'і' to "i", 'ѳ' to "f", 'ѵ' to "i", 'ѝ' to "i", 'ѕ' to "z",
)
private val Ukrainian = mapOf(
    'а' to "a", 'б' to "b", 'в' to "v", 'г' to "h", 'ґ' to "g", 'д' to "d", 'е' to "e", 'ж' to "zh", 'з' to "z",
    'и' to "y", 'і' to "i", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r",
    'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh",
    'щ' to "shch", 'ь' to "", '\'' to "", 'ʼ' to "", '’' to "",
    // Russian letters in a Ukrainian word (a loan as written): read as Russian.
    'ъ' to "", 'ы' to "y", 'э' to "e", 'ё' to "yo",
)

// At a word's start, and after it.
private val UkrainianIotated = mapOf(
    'є' to ("ye" to "ie"), 'ї' to ("yi" to "i"), 'й' to ("y" to "i"), 'ю' to ("yu" to "iu"), 'я' to ("ya" to "ia"),
)

private fun russianLetter(lower: Char, previous: Char?, @Suppress("UNUSED_PARAMETER") start: Boolean): String? =
    if (lower == 'е' && (previous == null || previous in CyrillicVowels || previous in "ъьЪЬ")) "ye" else Russian[lower]

private fun ukrainianLetter(lower: Char, previous: Char?, start: Boolean): String? {
    UkrainianIotated[lower]?.let { (initial, after) -> return if (start) initial else after }
    if (lower == 'г' && previous?.lowercaseChar() == 'з') return "gh"
    return Ukrainian[lower]
}

private fun romanizeCyrillic(word: String, letterOf: (Char, Char?, Boolean) -> String?): String {
    val out = StringBuilder()
    var previous: Char? = null
    var start = true
    val capitals = word == word.uppercase() && word != word.lowercase()
    for (char in word) {
        if (char == Acute) {
            withAcute(out)
            continue
        }
        val lower = char.lowercaseChar()
        val latin = letterOf(lower, previous, start)
        if (latin == null) {
            out.append(char)
            start = !char.isLetter()
            previous = if (start) null else char
            continue
        }
        out.append(if (char != lower) capitalised(latin, capitals) else latin)
        previous = char
        start = false
    }
    return normalizeNfc(out.toString())
}

private fun capitalised(latin: String, capitals: Boolean): String = when {
    latin.isEmpty() -> latin
    capitals -> latin.uppercase()
    else -> latin.replaceFirstChar { it.uppercaseChar() }
}

private fun isLatinVowel(char: Char): Boolean = char.lowercaseChar() in "aeiouyāīū"

/** The acute on the last vowel written (а́ → á, я́ → yá). */
private fun withAcute(out: StringBuilder) {
    for (index in out.indices.reversed()) {
        if (isLatinVowel(out[index])) {
            out.insert(index + 1, Acute)
            return
        }
    }
}

private fun withAcute(text: String): String = StringBuilder(text).also(::withAcute).toString()

// ---------------------------------------------------------------- Greek

private val Greek = mapOf(
    'α' to "a", 'β' to "v", 'γ' to "g", 'δ' to "d", 'ε' to "e", 'ζ' to "z", 'η' to "i", 'θ' to "th", 'ι' to "i",
    'κ' to "k", 'λ' to "l", 'μ' to "m", 'ν' to "n", 'ξ' to "x", 'ο' to "o", 'π' to "p", 'ρ' to "r", 'σ' to "s",
    'ς' to "s", 'τ' to "t", 'υ' to "y", 'φ' to "f", 'χ' to "ch", 'ψ' to "ps", 'ω' to "o",
)
private val GreekVoiceless = setOf('θ', 'κ', 'ξ', 'π', 'σ', 'ς', 'τ', 'φ', 'χ', 'ψ')

private class GreekLetter(val char: Char, var marks: String = "") {
    val lower: Char get() = char.lowercaseChar()
    val accented: Boolean get() = Acute in marks || '\u0342' in marks
    val diaeresis: Boolean get() = '\u0308' in marks
}

internal fun Char.isCombiningMark(): Boolean =
    category == CharCategory.NON_SPACING_MARK || category == CharCategory.COMBINING_SPACING_MARK ||
        category == CharCategory.ENCLOSING_MARK

private fun romanizeGreek(word: String): String {
    // Letters with their marks (NFD: ά is α and its accent; ϊ is ι and its diaeresis).
    val letters = mutableListOf<GreekLetter>()
    for (char in normalizeNfd(word)) {
        if (char.isCombiningMark() && letters.isNotEmpty()) letters.last().marks += char else letters += GreekLetter(char)
    }
    val out = StringBuilder()
    var wordStart = true
    var index = 0
    while (index < letters.size) {
        val letter = letters[index]
        val lower = letter.lower
        val next = letters.getOrNull(index + 1)
        val after = letters.getOrNull(index + 2)
        if (Greek[lower] == null) {
            out.append(letter.char).append(letter.marks)
            wordStart = !letter.char.isLetter()
            index++
            continue
        }
        val nextLower = next?.lower
        val nextJoins = next != null && !next.diaeresis
        var consumed = 1
        var accentOn = letter.accented
        val latin = when {
            lower == 'ο' && nextLower == 'υ' && nextJoins -> {
                consumed = 2
                accentOn = accentOn || next?.accented == true
                "ou"
            }
            lower in "αεη" && nextLower == 'υ' && nextJoins -> {
                val voiceless = after == null || Greek[after.lower] == null || after.lower in GreekVoiceless
                consumed = 2
                accentOn = accentOn || next?.accented == true
                Greek.getValue(lower) + if (voiceless) "f" else "v"
            }
            lower == 'μ' && nextLower == 'π' -> {
                consumed = 2
                if (wordStart) "b" else "mp"
            }
            lower == 'ν' && nextLower == 'τ' -> {
                consumed = 2
                if (wordStart) "d" else "nt"
            }
            lower == 'γ' && nextLower == 'κ' -> {
                consumed = 2
                if (wordStart) "g" else "nk"
            }
            lower == 'γ' && nextLower == 'γ' -> {
                consumed = 2
                "ng"
            }
            lower == 'γ' && (nextLower == 'ξ' || nextLower == 'χ') -> "n"
            else -> Greek.getValue(lower)
        }
        val written = if (accentOn) withAcute(latin) else latin
        out.append(if (letter.char != lower) written.replaceFirstChar { it.uppercaseChar() } else written)
        index += consumed
        wordStart = false
    }
    return normalizeNfc(out.toString())
}

// ---------------------------------------------------------------- Arabic script

private const val Fatha = '\u064E'
private const val Damma = '\u064F'
private const val Kasra = '\u0650'
private const val Fathatan = '\u064B'
private const val Dammatan = '\u064C'
private const val Kasratan = '\u064D'
private const val Sukun = '\u0652'
private const val Shadda = '\u0651'
private const val DaggerAlif = '\u0670'
private val VowelMarks = setOf(Fatha, Damma, Kasra, Fathatan, Dammatan, Kasratan, Sukun, Shadda, DaggerAlif)

private val ArabicLetters = mapOf(
    'ء' to "ʾ", 'أ' to "ʾ", 'إ' to "ʾ", 'ؤ' to "ʾ", 'ئ' to "ʾ", 'ب' to "b", 'ت' to "t", 'ث' to "th", 'ج' to "j",
    'ح' to "ḥ", 'خ' to "kh", 'د' to "d", 'ذ' to "dh", 'ر' to "r", 'ز' to "z", 'س' to "s", 'ش' to "sh", 'ص' to "ṣ",
    'ض' to "ḍ", 'ط' to "ṭ", 'ظ' to "ẓ", 'ع' to "ʿ", 'غ' to "gh", 'ف' to "f", 'ق' to "q", 'ك' to "k", 'ل' to "l",
    'م' to "m", 'ن' to "n", 'ه' to "h", 'و' to "w", 'ي' to "y", 'پ' to "p", 'چ' to "ch", 'ژ' to "zh", 'گ' to "g",
    'ڭ' to "g", 'ݣ' to "g", 'ڤ' to "v", 'ڥ' to "v", 'ک' to "k", 'ی' to "y",
)
private val DarijaLetters = ArabicLetters + mapOf(
    'ء' to "2", 'أ' to "2", 'إ' to "2", 'ؤ' to "2", 'ئ' to "2", 'ث' to "t", 'ح' to "7", 'ذ' to "d", 'ش' to "ch",
    'ص' to "s", 'ض' to "d", 'ط' to "t", 'ظ' to "d", 'ع' to "3", 'ق' to "9",
)
private val SunLetters = "تثدذرزسشصضطظلن".toSet()
private val Alifs = setOf('ا', 'ٱ', 'أ', 'إ', 'آ')
private val VowelLetters = Alifs + setOf('ى', 'و', 'ي')

private class ArabicLetter(val char: Char, var marks: String = "")

private fun arabicVowel(marks: String, darija: Boolean): String = when {
    Fathatan in marks -> "an"
    Dammatan in marks -> "un"
    Kasratan in marks -> "in"
    Fatha in marks -> "a"
    Damma in marks -> if (darija) "o" else "u"
    Kasra in marks -> "i"
    DaggerAlif in marks -> if (darija) "a" else "ā"
    else -> ""
}

/** The long ā (Darija: a) after a; the alif silent after tanwīn's an. */
private fun longA(out: StringBuilder, darija: Boolean) {
    when {
        darija -> if (!out.endsWith("a")) out.append('a')
        out.endsWith("a") -> out.setLength(out.length - 1).also { out.append('ā') }
        else -> out.append('ā')
    }
}

/**
 * One word in Arabic script, letter by letter with the marks after each letter: its vowel (or none: sukun),
 * shadda, tanwīn. Darija: chat letters, no macrons, ا و ي read as vowels where no mark says otherwise.
 */
private fun romanizeArabic(word: String, darija: Boolean): String? {
    val letters = mutableListOf<ArabicLetter>()
    for (char in word.replace("\u0640", "")) {
        if (char in VowelMarks || char.code in 0x0653..0x065F) {
            letters.lastOrNull()?.let { it.marks += char }
        } else {
            letters += ArabicLetter(char)
        }
    }
    if (letters.isEmpty()) return null
    val marked = letters.any { letter -> letter.marks.any { it in VowelMarks } }
    if (!darija && !marked) return null
    val table = if (darija) DarijaLetters else ArabicLetters
    val out = StringBuilder()
    var index = 0
    // The article: al- (its sun letter assimilated: ash-shams); Darija's l- (ddar, lktab).
    if (letters.size > 2 && (letters[0].char == 'ا' || letters[0].char == 'ٱ') && letters[1].char == 'ل') {
        val noun = letters[2]
        val sun = noun.char in SunLetters && (Shadda in noun.marks || (darija && noun.marks.isEmpty()))
        val consonant = table[noun.char].orEmpty()
        if (sun && consonant.isNotEmpty()) {
            out.append(if (darija) consonant else "a$consonant-")
            noun.marks = noun.marks.replace(Shadda.toString(), "")
        } else {
            out.append(if (darija) "l" else "al-")
        }
        index = 2
    }
    while (index < letters.size) {
        val letter = letters[index]
        val char = letter.char
        val marks = letter.marks
        val next = letters.getOrNull(index + 1)
        val first = index == 0
        val vowel = arabicVowel(marks, darija)
        val doubled = Shadda in marks
        val silent = Sukun in marks
        index++
        when {
            char == 'آ' -> out.append(if (first) (if (darija) "a" else "ā") else (if (darija) "2a" else "ʾā"))
            char in Alifs -> {
                val hamza = char == 'أ' || char == 'إ'
                when {
                    // A word's first alif: its vowel (initial hamza isn't written: akala, ibn).
                    first -> out.append(vowel.ifEmpty { if (char == 'إ') "i" else "a" })
                    // Nor after the article (al-ashyāʾu).
                    hamza -> out.append(if (out.toString() == "al-") "" else table.getValue(char)).append(vowel)
                    out.endsWith("an") && Fathatan in letters[index - 2].marks -> Unit
                    else -> longA(out, darija)
                }
            }
            char == 'ى' -> if (!out.endsWith("an")) longA(out, darija)
            // Pausal -a; with a case vowel or tanwīn, -at…
            char == 'ة' -> out.append(
                when {
                    vowel.isNotEmpty() -> if (darija) "a" else "t$vowel"
                    out.endsWith("a") -> ""
                    else -> "a"
                },
            )
            (char == 'و' || char == 'ي') && vowel.isEmpty() && !doubled -> {
                val short = if (char == 'و') 'u' else 'i'
                if (!darija) {
                    // A long vowel after its short one (ū after u, ī after i); else a diphthong (aw, ay) or a consonant.
                    if (out.endsWith(short)) {
                        out.setLength(out.length - 1)
                        out.append(if (short == 'u') 'ū' else 'ī')
                    } else {
                        out.append(table.getValue(char))
                    }
                } else {
                    // Darija: between letters a vowel (ou, i); beside a vowel or at a word's start a consonant (w, y).
                    val endsWithVowel = out.lastOrNull()?.let { it in "aeiouāīū" } == true
                    val consonant = first || endsWithVowel || (next != null && next.char in VowelLetters) || silent
                    out.append(
                        when {
                            consonant -> if (char == 'و') "w" else "y"
                            char == 'و' -> "ou"
                            else -> "i"
                        },
                    )
                }
            }
            else -> {
                val consonant = table[char]
                if (consonant == null) out.append(char) else out.append(consonant).append(if (doubled) consonant else "").append(vowel)
            }
        }
    }
    return normalizeNfc(out.toString()).ifEmpty { null }
}

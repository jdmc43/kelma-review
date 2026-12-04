package tech.kelma.app

/*
 * Built-in typing schemes. The letter correspondences follow public conventions, written out here (no table
 * was copied): GOST 7.79-2000 system B / ISO 9 for Russian, ISO 843 (ELOT 743) and TLG Beta Code for Greek,
 * Michigan-Claremont-style points for Hebrew, the 2002 Georgian national romanisation and the standard
 * Georgian keyboard layout, and Buckwalter transliteration for Arabic.
 */

internal val RussianScheme = TypingScheme(
    id = "ru",
    shortName = "Cyrillic",
    name = "Russian (Cyrillic)",
    language = "ru",
    case = TypingCase.Follow,
    sequences = linkedMapOf(
        "a" to "а", "b" to "б", "v" to "в", "g" to "г", "d" to "д", "e" to "е", "yo" to "ё", "zh" to "ж",
        "z" to "з", "i" to "и", "j" to "й", "k" to "к", "l" to "л", "m" to "м", "n" to "н", "o" to "о",
        "p" to "п", "r" to "р", "s" to "с", "t" to "т", "u" to "у", "f" to "ф", "x" to "х", "h" to "х",
        "kh" to "х", "c" to "ц", "ch" to "ч", "sh" to "ш", "shh" to "щ", "w" to "щ", "y" to "ы",
        "'" to "ь", "''" to "ъ", "#" to "ъ", "e'" to "э", "yu" to "ю", "ya" to "я",
        // ISO 9 letters, for keyboards that have them.
        "č" to "ч", "š" to "ш", "ž" to "ж", "ŝ" to "щ", "è" to "э", "û" to "ю", "â" to "я", "ë" to "ё",
        "ʺ" to "ъ", "ʹ" to "ь",
    ),
    help = "ch ч · sh ш · shh or w щ · zh ж · x, h or kh х · c ц · j й · y ы · ' ь · '' ъ · e' э · yo ё · yu ю · ya я",
    samples = listOf(
        "chislo" to "число", "Moskva" to "Москва", "zhena" to "жена", "shhi" to "щи", "e'to" to "это",
        "khorosho" to "хорошо", "sxema" to "схема", "s''ezd" to "съезд", "ob''yasnit'" to "объяснить",
        "SHKOLA" to "ШКОЛА", "Yabloko" to "Яблоко", "čaj" to "чай",
    ),
)

private const val GreekMarkBases = "αεηιουωρΑΕΗΙΟΥΩΡ"
private val GreekMarkGroups = listOf("\u0313\u0314", "\u0301\u0300\u0342")
private const val GreekMarkOrder = "\u0313\u0314\u0308\u0301\u0300\u0342\u0345"

internal val GreekScheme = TypingScheme(
    id = "el",
    shortName = "Greek",
    name = "Greek (th = θ, accents after the vowel)",
    language = "el",
    case = TypingCase.Follow,
    sequences = linkedMapOf(
        "a" to "α", "b" to "β", "v" to "β", "g" to "γ", "d" to "δ", "e" to "ε", "z" to "ζ", "h" to "η",
        "th" to "θ", "q" to "θ", "i" to "ι", "k" to "κ", "l" to "λ", "m" to "μ", "n" to "ν", "x" to "ξ",
        "ks" to "ξ", "o" to "ο", "p" to "π", "r" to "ρ", "s" to "σ", "t" to "τ", "u" to "υ", "y" to "υ",
        "f" to "φ", "ph" to "φ", "kh" to "χ", "ch" to "χ", "ps" to "ψ", "w" to "ω",
        // An apostrophe between two letters keeps them apart.
        "t'h" to "τη", "p'h" to "πη", "k'h" to "κη", "k's" to "κσ", "p's" to "πσ",
    ),
    marks = linkedMapOf(
        "'" to "\u0301", "`" to "\u0300", "~" to "\u0342", "=" to "\u0342", "\"" to "\u0308",
        "(" to "\u0314", ")" to "\u0313", "|" to "\u0345",
    ),
    markBases = GreekMarkBases,
    markGroups = GreekMarkGroups,
    markOrder = GreekMarkOrder,
    finals = mapOf('σ' to 'ς'),
    help = "th θ · ph or f φ · kh or ch χ · ps ψ · x or ks ξ · h η · w ω · after a vowel: ' acute, ` grave, " +
        "~ circumflex, \" diaeresis, ( rough, ) smooth, | iota subscript · t'h τη",
    samples = listOf(
        "mantha'nw" to "μανθάνω", "lo'gos" to "λόγος", "kalhme'ra" to "καλημέρα", "Ellhnika'" to "Ελληνικά",
        "psykhh'" to "ψυχή", "t'hn" to "την", "a)'nthrwpos" to "ἄνθρωπος", "h(me'ra" to "ἡμέρα",
        "tw~|" to "τῷ", "proi\"o'n" to "προϊόν",
    ),
)

/** Beta Code capitals: `*` before the letter, with breathings and accents between them (`*)/a` is Ἄ). */
private fun betaCodeCapitals(letters: Map<String, String>): Map<String, String> {
    val breathings = listOf("" to "", ")" to "\u0313", "(" to "\u0314")
    val accents = listOf("" to "", "/" to "\u0301", "\\" to "\u0300", "=" to "\u0342")
    return buildMap {
        letters.forEach { (key, letter) ->
            val capital = letter.uppercase()
            put("*$key", capital)
            if (capital.first() !in GreekMarkBases) return@forEach
            breathings.forEach { (breathingKey, breathing) ->
                accents.forEach { (accentKey, accent) ->
                    if (breathingKey.isNotEmpty() || accentKey.isNotEmpty()) {
                        put("*$breathingKey$accentKey$key", normalizeNfc(capital + breathing + accent))
                    }
                }
            }
        }
    }
}

private val BetaLetters = linkedMapOf(
    "a" to "α", "b" to "β", "g" to "γ", "d" to "δ", "e" to "ε", "z" to "ζ", "h" to "η", "q" to "θ",
    "i" to "ι", "k" to "κ", "l" to "λ", "m" to "μ", "n" to "ν", "c" to "ξ", "o" to "ο", "p" to "π",
    "r" to "ρ", "s" to "σ", "t" to "τ", "u" to "υ", "f" to "φ", "x" to "χ", "y" to "ψ", "w" to "ω",
    "v" to "ϝ",
)

internal val BetaCodeScheme = TypingScheme(
    id = "grc-beta",
    shortName = "Beta Code",
    name = "Ancient Greek (Beta Code)",
    language = "grc",
    case = TypingCase.Follow,
    sequences = BetaLetters + betaCodeCapitals(BetaLetters) + mapOf(":" to "·"),
    marks = linkedMapOf(
        ")" to "\u0313", "(" to "\u0314", "/" to "\u0301", "\\" to "\u0300", "=" to "\u0342", "+" to "\u0308",
        "|" to "\u0345",
    ),
    markBases = GreekMarkBases,
    markGroups = GreekMarkGroups,
    markOrder = GreekMarkOrder,
    finals = mapOf('σ' to 'ς'),
    help = "q θ · c ξ · x χ · y ψ · w ω · h η · after a vowel: ) smooth, ( rough, / acute, \\ grave, = circumflex, " +
        "+ diaeresis, | iota subscript · capitals: *a, *)/a",
    samples = listOf(
        "manqa/nw" to "μανθάνω", "a)/nqrwpos" to "ἄνθρωπος", "*)/anqrwpos" to "Ἄνθρωπος", "lo/gos" to "λόγος",
        "th=s" to "τῆς", "tw=|" to "τῷ", "*(/omhros" to "Ὅμηρος", "qeo/s" to "θεός",
    ),
)

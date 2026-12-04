package tech.kelma.app

// Hebrew, Georgian and Arabic built-in typing schemes (sources: see TypingSchemeTables.kt).

private const val HebrewLetters = "אבגדהוזחטיכךלמםנןסעפףצץקרשת"
private const val HebrewVowels = "\u05B0\u05B1\u05B2\u05B3\u05B4\u05B5\u05B6\u05B7\u05B8\u05B9\u05BB"

internal val HebrewScheme = TypingScheme(
    id = "he",
    shortName = "Hebrew",
    name = "Hebrew (with niqqud)",
    language = "he",
    case = TypingCase.Exact,
    sequences = linkedMapOf(
        ")" to "א", "b" to "ב", "g" to "ג", "d" to "ד", "h" to "ה", "v" to "ו", "w" to "ו", "z" to "ז",
        "x" to "ח", "T" to "ט", "y" to "י", "k" to "כ", "l" to "ל", "m" to "מ", "n" to "נ", "s" to "ס",
        "(" to "ע", "p" to "פ", "f" to "פ", "c" to "צ", "q" to "ק", "r" to "ר", "sh" to "שׁ", "$" to "שׁ",
        "S" to "שׂ", "&" to "שׂ", "t" to "ת", "U" to "וּ", "O" to "וֹ",
    ),
    marks = linkedMapOf(
        "'" to "\u05BC", "a" to "\u05B7", "A" to "\u05B8", "e" to "\u05B6", "E" to "\u05B5", "i" to "\u05B4",
        "o" to "\u05B9", "u" to "\u05BB", ":" to "\u05B0", ":a" to "\u05B2", ":e" to "\u05B1", ":A" to "\u05B3",
    ),
    markBases = HebrewLetters,
    markGroups = listOf(HebrewVowels),
    finals = mapOf('כ' to 'ך', 'מ' to 'ם', 'נ' to 'ן', 'פ' to 'ף', 'צ' to 'ץ'),
    help = ") א · ( ע · x ח · T ט · c צ · q ק · sh or $ שׁ · S or & שׂ · after a letter: ' dagesh, a patah, " +
        "A qamats, e segol, E tsere, i hiriq, o holam, u qubuts, : sheva, :a :e :A hataf · U וּ · O וֹ",
    samples = listOf(
        "k'Atab" to "כָּתַב", "shAlOm" to "שָׁלוֹם", "yiS:rA)El" to "יִשְׂרָאֵל", "mElek:" to "מֵלֶךְ",
        "):aniy" to "אֲנִי", "b'ayit" to "בַּיִת", "tOrAh" to "תוֹרָה",
    ),
)

private val GeorgianRomanization = linkedMapOf(
    "a" to "ა", "b" to "ბ", "g" to "გ", "d" to "დ", "e" to "ე", "v" to "ვ", "z" to "ზ", "t" to "თ",
    "i" to "ი", "k" to "ქ", "l" to "ლ", "m" to "მ", "n" to "ნ", "o" to "ო", "p" to "ფ", "f" to "ფ",
    "zh" to "ჟ", "r" to "რ", "s" to "ს", "u" to "უ", "gh" to "ღ", "q" to "ყ", "sh" to "შ", "c" to "ც",
    "ch" to "ჩ", "ts" to "ც", "dz" to "ძ", "kh" to "ხ", "x" to "ხ", "j" to "ჯ", "h" to "ჰ",
    // Ejectives take an apostrophe.
    "k'" to "კ", "p'" to "პ", "t'" to "ტ", "q'" to "ყ", "ch'" to "ჭ", "ts'" to "წ", "c'" to "წ",
)

internal val GeorgianScheme = TypingScheme(
    id = "ka",
    shortName = "Georgian",
    name = "Georgian (romanisation)",
    language = "ka",
    case = TypingCase.Ignore,
    sequences = GeorgianRomanization,
    help = "t თ · t' ტ · k ქ · k' კ · p ფ · p' პ · q or q' ყ · ts or c ც · ts' წ · ch ჩ · ch' ჭ · dz ძ · " +
        "zh ჟ · gh ღ · sh შ · kh or x ხ · j ჯ",
    samples = listOf(
        "kartuli" to "ქართული", "gamarjoba" to "გამარჯობა", "madloba" to "მადლობა", "k'atsi" to "კაცი",
        "ts'q'ali" to "წყალი", "sakartvelo" to "საქართველო", "ch'ama" to "ჭამა", "Tbilisi" to "თბილისი",
    ),
)

/** The standard Georgian keyboard: one key per letter; shifted keys without a letter of their own repeat it. */
private val GeorgianKeyboard: Map<String, String> = run {
    val keys = linkedMapOf(
        "a" to "ა", "b" to "ბ", "g" to "გ", "d" to "დ", "e" to "ე", "v" to "ვ", "z" to "ზ", "T" to "თ",
        "i" to "ი", "k" to "კ", "l" to "ლ", "m" to "მ", "n" to "ნ", "o" to "ო", "p" to "პ", "J" to "ჟ",
        "r" to "რ", "s" to "ს", "t" to "ტ", "u" to "უ", "f" to "ფ", "q" to "ქ", "R" to "ღ", "y" to "ყ",
        "S" to "შ", "C" to "ჩ", "c" to "ც", "Z" to "ძ", "w" to "წ", "W" to "ჭ", "x" to "ხ", "j" to "ჯ",
        "h" to "ჰ",
    )
    keys + keys.filterKeys { it.first().isLowerCase() && it.uppercase() !in keys }.mapKeys { it.key.uppercase() }
}

internal val GeorgianKeyboardScheme = TypingScheme(
    id = "ka-kbd",
    shortName = "Georgian keys",
    name = "Georgian (keyboard layout)",
    language = "ka",
    case = TypingCase.Exact,
    sequences = GeorgianKeyboard,
    help = "As the Georgian keyboard: T თ · t ტ · k კ · q ქ · p პ · f ფ · y ყ · c ც · C ჩ · w წ · W ჭ · Z ძ · " +
        "J ჟ · R ღ · S შ · x ხ · j ჯ",
    samples = listOf("qarTuli" to "ქართული", "gamarjoba" to "გამარჯობა", "kaci" to "კაცი", "wyali" to "წყალი"),
)

internal val ArabicScheme = TypingScheme(
    id = "ar",
    shortName = "Arabic",
    name = "Arabic (Buckwalter)",
    language = "ar",
    case = TypingCase.Exact,
    sequences = linkedMapOf(
        "'" to "ء", "|" to "آ", ">" to "أ", "&" to "ؤ", "<" to "إ", "}" to "ئ", "A" to "ا", "b" to "ب",
        "p" to "ة", "t" to "ت", "v" to "ث", "j" to "ج", "H" to "ح", "x" to "خ", "d" to "د", "*" to "ذ",
        "r" to "ر", "z" to "ز", "s" to "س", "$" to "ش", "S" to "ص", "D" to "ض", "T" to "ط", "Z" to "ظ",
        "E" to "ع", "g" to "غ", "_" to "ـ", "f" to "ف", "q" to "ق", "k" to "ك", "l" to "ل", "m" to "م",
        "n" to "ن", "h" to "ه", "w" to "و", "Y" to "ى", "y" to "ي", "F" to "\u064B", "N" to "\u064C",
        "K" to "\u064D", "a" to "\u064E", "u" to "\u064F", "i" to "\u0650", "~" to "\u0651", "o" to "\u0652",
        "`" to "\u0670", "{" to "ٱ", "," to "،", ";" to "؛", "?" to "؟",
    ),
    help = "Buckwalter: A ا · b ب · t ت · v ث · j ج · H ح · x خ · d د · * ذ · $ ش · S ص · D ض · T ط · Z ظ · " +
        "E ع · g غ · p ة · Y ى · ' ء · > أ · < إ · | آ · harakat: a u i o ~ F N K",
    samples = listOf(
        "kitAb" to "كِتاب", "muEal~im" to "مُعَلِّم", ">ahlAF" to "أَهلاً", "AlsalAmu Ealaykum" to "السَلامُ عَلَيكُم",
        "\$ukorAF" to "شُكْراً",
    ),
)

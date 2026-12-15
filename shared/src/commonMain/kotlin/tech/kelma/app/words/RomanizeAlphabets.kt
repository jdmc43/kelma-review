package tech.kelma.app.words

/**
 * The alphabets romanized letter by letter (RomanizeScripts.kt; @kelma/words' romanize-scripts.mjs): Bulgarian's
 * official system (щ sht, ъ a), Serbian's own Latin alphabet, Macedonian's official system, Belarusian and Kazakh
 * BGN/PCGN, Georgian's national system (ejectives with ʼ), Armenian with ու u and ե ye at a word's start.
 */

// ---------------------------------------------------------------- other Cyrillic, Georgian, Armenian

private val CyrillicCommon = mapOf(
    'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ж' to "zh", 'з' to "z", 'и' to "i",
    'й' to "y",
    'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
    'у' to "u",
    'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'ю' to "yu", 'я' to "ya",
)
internal val Cyrillic = mapOf(
    "bg" to CyrillicCommon + mapOf('х' to "h", 'щ' to "sht", 'ъ' to "a", 'ь' to "y", 'ѝ' to "i"),
    "sr" to CyrillicCommon + mapOf(
        'ђ' to "đ", 'ж' to "ž", 'ј' to "j", 'љ' to "lj", 'њ' to "nj", 'ћ' to "ć", 'х' to "h", 'ц' to "c", 'ч' to "č",
        'џ' to "dž",
        'ш' to "š",
    ),
    "mk" to CyrillicCommon + mapOf(
        'ѓ' to "gj", 'ѕ' to "dz", 'ј' to "j", 'љ' to "lj", 'њ' to "nj", 'ќ' to "kj", 'х' to "h", 'ц' to "c",
        'џ' to "dž", 'ж' to "zh",
    ),
    "be" to CyrillicCommon + mapOf(
        'г' to "h", 'ґ' to "g", 'ё' to "yo", 'і' to "i", 'ў' to "w", 'ы' to "y", 'ь' to "ʹ", 'э' to "e", '\'' to "",
        'ʼ' to "",
    ),
    "kk" to CyrillicCommon + mapOf(
        'ә' to "ä", 'ғ' to "gh", 'қ' to "q", 'ң' to "ng", 'ө' to "ö", 'ұ' to "ū", 'ү' to "ü", 'һ' to "h", 'і' to "i",
        'ы' to "y",
        'ё' to "yo", 'щ' to "shch", 'ъ' to "ʺ", 'ь' to "ʹ", 'э' to "e",
    ),
)
internal val Georgian = mapOf(
    'ა' to "a", 'ბ' to "b", 'გ' to "g", 'დ' to "d", 'ე' to "e", 'ვ' to "v", 'ზ' to "z", 'თ' to "t", 'ი' to "i",
    'კ' to "kʼ",
    'ლ' to "l", 'მ' to "m", 'ნ' to "n", 'ო' to "o", 'პ' to "pʼ", 'ჟ' to "zh", 'რ' to "r", 'ს' to "s", 'ტ' to "tʼ",
    'უ' to "u",
    'ფ' to "p", 'ქ' to "k", 'ღ' to "gh", 'ყ' to "qʼ", 'შ' to "sh", 'ჩ' to "ch", 'ც' to "ts", 'ძ' to "dz", 'წ' to "tsʼ",
    'ჭ' to "chʼ", 'ხ' to "kh", 'ჯ' to "j", 'ჰ' to "h",
)
internal val Armenian = mapOf(
    'ա' to "a", 'բ' to "b", 'գ' to "g", 'դ' to "d", 'ե' to "e", 'զ' to "z", 'է' to "ē", 'ը' to "ə", 'թ' to "tʻ",
    'ժ' to "zh",
    'ի' to "i", 'լ' to "l", 'խ' to "kh", 'ծ' to "ts", 'կ' to "k", 'հ' to "h", 'ձ' to "dz", 'ղ' to "gh", 'ճ' to "ch",
    'մ' to "m",
    'յ' to "y", 'ն' to "n", 'շ' to "sh", 'ո' to "o", 'չ' to "chʻ", 'պ' to "p", 'ջ' to "j", 'ռ' to "ṙ", 'ս' to "s",
    'վ' to "v",
    'տ' to "t", 'ր' to "r", 'ց' to "tsʻ", 'փ' to "pʻ", 'ք' to "kʻ", 'օ' to "ō", 'ֆ' to "f", 'և' to "ev",
)

internal fun byTable(word: String, table: Map<Char, String>, initialE: Boolean = false): String {
    val out = StringBuilder()
    var start = true
    var index = 0
    while (index < word.length) {
        val char = word[index]
        val lower = char.lowercaseChar()
        var latin = table[lower]
        if (latin == null) {
            out.append(char)
            start = !char.isLetter()
            index++
            continue
        }
        // Armenian: ու u; ե ye at a word's start.
        if (table === Armenian && lower == 'ո' && word.getOrNull(index + 1)?.lowercaseChar() == 'ւ') {
            latin = "u"
            index++
        } else if (initialE && lower == 'ե' && start) {
            latin = "ye"
        }
        out.append(if (char != lower && latin.isNotEmpty()) latin.replaceFirstChar { it.uppercaseChar() } else latin)
        start = false
        index++
    }
    return out.toString()
}

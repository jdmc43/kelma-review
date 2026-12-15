package tech.kelma.app.words

/** A word of a line and where it is ([start] inclusive, [end] exclusive, in UTF-16 units). */
internal data class LineWord(val text: String, val start: Int, val end: Int)

private fun isWordChar(char: Char): Boolean = char.isLetter() || isCombiningMark(char)
private fun isJoiner(char: Char): Boolean = char == '\'' || char == '’' || char == 'ʼ' || char == '-' || char == '‐'

/**
 * The words of a line (@kelma/words' lineWords): runs of letters and their marks (and the tatweel), with an
 * apostrophe or a hyphen inside a word kept in it (aujourd'hui, s-a, peut-être). Numbers and punctuation are no
 * words.
 */
internal fun lineWords(line: String): List<LineWord> {
    val out = mutableListOf<LineWord>()
    var index = 0
    while (index < line.length) {
        if (!isWordChar(line[index])) {
            index++
            continue
        }
        val start = index
        index++
        while (index < line.length) {
            val char = line[index]
            when {
                isWordChar(char) || char == '\u0640' -> index++
                isJoiner(char) && index + 1 < line.length && isWordChar(line[index + 1]) -> index++
                else -> break
            }
        }
        out += LineWord(line.substring(start, index), start, index)
    }
    return out
}

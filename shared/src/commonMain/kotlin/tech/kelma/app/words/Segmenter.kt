package tech.kelma.app.words

import kotlin.math.ln

// The longest dictionary word a split looks for (in letters).
private const val LongestWord = 16
private const val UnknownPenalty = 12.0

/** A splitter's dictionary: how many words, how often all of them are said, and a line's pieces counted at once. */
internal interface SegmentDictionary {
    val total: Double
    val size: Int
    val longest: Int
    fun counts(keys: Set<String>): Map<String, Int>
}

/** The dictionary in memory (@kelma/words' memoryDictionary): a key's largest count. */
internal class MemorySegmentDictionary(words: Sequence<Pair<String, Int>>) : SegmentDictionary {
    private val weights = HashMap<String, Int>().apply {
        words.forEach { (key, count) -> if (key.isNotEmpty() && (get(key) ?: -1) < count) put(key, count) }
    }
    override val total = weights.values.sumOf { it.toDouble() }
    override val size = weights.size
    override val longest = (weights.keys.maxOfOrNull { letters(it).size } ?: 1).coerceIn(1, LongestWord)
    override fun counts(keys: Set<String>): Map<String, Int> =
        keys.mapNotNull { key -> weights[key]?.let { key to it } }.toMap()
}

/**
 * Splits a line of a language written without spaces (Chinese, Japanese, Thai) into its words, as @kelma/words'
 * segment.mjs: the split whose words are likeliest, by dynamic programming; text in other scripts as written.
 */
internal class Segmenter(private val dictionary: SegmentDictionary, private val keyOf: (String) -> String) {
    private val logTotal = ln(dictionary.total + dictionary.size + 1)

    /** The line's words, where they are. */
    fun words(line: String): List<LineWord> {
        val out = mutableListOf<LineWord>()
        val chars = letters(line)
        var at = 0
        var offset = 0
        var pending = StringBuilder()
        var pendingAt = 0
        fun flush() {
            lineWords(pending.toString(), digits = true).forEach { word ->
                if (word.text.any(Char::isLetter)) out += LineWord(word.text, pendingAt + word.start, pendingAt + word.end)
            }
            pending = StringBuilder()
        }
        while (at < chars.size) {
            if (!isUnspaced(chars[at])) {
                if (pending.isEmpty()) pendingAt = offset
                pending.append(chars[at])
                offset += chars[at].length
                at++
                continue
            }
            flush()
            val run = mutableListOf<String>()
            while (at < chars.size && (isUnspaced(chars[at]) || isMark(chars[at]))) run += chars[at++]
            splitRun(run).forEach { word ->
                if (word.any(Char::isLetter) || word.any(Char::isSurrogate)) out += LineWord(word, offset, offset + word.length)
                offset += word.length
            }
        }
        flush()
        return out
    }

    private fun splitRun(chars: List<String>): List<String> {
        val n = chars.size
        val best = DoubleArray(n + 1) { Double.POSITIVE_INFINITY }
        val from = IntArray(n + 1)
        best[0] = 0.0
        // Where each katakana run starts: an unknown word in katakana is taken whole, however long.
        val runStart = IntArray(n) { -1 }
        for (at in 0 until n) if (isKatakana(chars[at])) runStart[at] = if (at > 0 && runStart[at - 1] >= 0) runStart[at - 1] else at
        fun piece(start: Int, end: Int) = chars.subList(start, end).joinToString("")
        val longest = dictionary.longest
        fun starts(end: Int): List<Int> {
            val usual = (maxOf(0, end - longest) until end).toList()
            val run = runStart[end - 1]
            return if (run >= 0 && run < end - longest) listOf(run) + usual else usual
        }
        val keys = HashSet<String>()
        for (end in 1..n) starts(end).forEach { keys += keyOf(piece(it, end)) }
        val known = dictionary.counts(keys)
        for (end in 1..n) {
            for (start in starts(end)) {
                if (best[start] == Double.POSITIVE_INFINITY) continue
                // A word doesn't start with a combining mark (Thai's vowel signs belong to the letter before).
                if (start > 0 && isMark(chars[start])) continue
                val text = piece(start, end)
                val count = known[keyOf(text)]
                val price = if (count != null) {
                    logTotal - ln(count + 1.0)
                } else {
                    // Unknown: one letter (with its marks) at a time; a word in katakana (a name, a loanword) whole.
                    val single = (start + 1 until end).all { isMark(chars[it]) }
                    val katakana = (start until end).all { isKatakana(chars[it]) } &&
                        (end == n || !isKatakana(chars[end])) && (start == 0 || !isKatakana(chars[start - 1]))
                    if (!single && !katakana) continue
                    logTotal + UnknownPenalty
                }
                if (best[start] + price < best[end]) {
                    best[end] = best[start] + price
                    from[end] = start
                }
            }
        }
        val words = mutableListOf<String>()
        var end = n
        while (end > 0) {
            words.add(0, piece(from[end], end))
            end = from[end]
        }
        // Thai's ๆ repeats the word before it (จริงๆ "really"): one word with it.
        return words.fold(mutableListOf()) { out, word ->
            if (word == "ๆ" && out.isNotEmpty()) out[out.lastIndex] = out.last() + word else out += word
            out
        }
    }
}

/** A text's letters: its characters, a surrogate pair as one. */
private fun letters(text: String): List<String> = buildList {
    var at = 0
    while (at < text.length) {
        val size = if (text[at].isHighSurrogate() && at + 1 < text.length && text[at + 1].isLowSurrogate()) 2 else 1
        add(text.substring(at, at + size))
        at += size
    }
}

private val KatakanaRanges = listOf(0x30A1..0x30FA, 0x30FC..0x30FF, 0x31F0..0x31FF, 0xFF66..0xFF9D)

// Han (with 々 〆 〇), hiragana, katakana (ー, ヶ), Thai, Lao, Khmer, Myanmar; the rarer Han are surrogate pairs.
private val UnspacedRanges = KatakanaRanges + listOf(
    0x2E80..0x2FD5, 0x3005..0x3007, 0x3021..0x3029, 0x3038..0x303B, 0x3400..0x4DBF, 0x4E00..0x9FFF, 0xF900..0xFAFF,
    0x3041..0x3096, 0x309D..0x309F, 0x0E01..0x0E3A, 0x0E40..0x0E5B, 0x0E81..0x0EDF, 0x1780..0x17F9, 0x19E0..0x19FF,
    0x1000..0x109F, 0xA9E0..0xA9FE, 0xAA60..0xAA7F,
)

private fun isKatakana(letter: String): Boolean = letter.length == 1 && KatakanaRanges.any { letter[0].code in it }
private fun isMark(letter: String): Boolean = letter.length == 1 && isCombiningMark(letter[0])
private fun isUnspaced(letter: String): Boolean = letter.length == 2 || UnspacedRanges.any { letter[0].code in it }

package tech.kelma.app.words

import tech.kelma.app.normalizeNfc

// Annotated and plain Arabic script (@kelma/words' arabic-spelling.mjs): when two spellings are the same word.
// A plain spelling can be any of the words its key has; an annotated one says which.

private const val Shadda = '\u0651'
private val Specific = mapOf('أ' to 'ا', 'إ' to 'ا', 'آ' to 'ا', 'ٱ' to 'ا', 'ى' to 'ي', 'ة' to 'ه')
private val OtherMarkRanges = listOf(0x0610..0x061A, 0x0653..0x065F, 0x06D6..0x06DC, 0x06DF..0x06E8, 0x06EA..0x06ED)

/** Tanween, fatha, damma, kasra, shadda, sukun, the dagger alef. */
private fun isVowelMark(char: Char): Boolean = char.code in 0x064B..0x0652 || char.code == 0x0670

/** A spelling as written, marks kept: NFC, no tatweel, no Quranic marks. */
internal fun arabicSpelling(text: String): String =
    normalizeNfc(text).filterNot { it == '\u0640' || OtherMarkRanges.any { range -> it.code in range } }.trim()

internal data class SpelledLetter(val letter: Char, val marks: List<Char>)

/** Letters with their marks. */
internal fun spelledLetters(text: String): List<SpelledLetter> {
    val out = mutableListOf<Pair<Char, MutableList<Char>>>()
    for (char in arabicSpelling(text)) {
        if (isVowelMark(char)) out.lastOrNull()?.second?.add(char) else out += char to mutableListOf()
    }
    return out.map { (letter, marks) -> SpelledLetter(letter, marks.toList()) }
}

/** Whether a spelling says more than its key: marks, or a hamza's seat, ى or ة written. */
internal fun arabicAnnotated(text: String): Boolean = spelledLetters(text).any { it.marks.isNotEmpty() || it.letter in Specific }

/** How two spellings compare (compareSpellings): their letters, then their marks and hamza seats. */
internal enum class SpellingComparison(val id: String) {
    Different("different"),
    Conflict("conflict"),
    Exact("exact"),
    Compatible("compatible"),
    Plain("plain"),
}

internal fun compareSpellings(a: String, b: String): SpellingComparison {
    val x = spelledLetters(a)
    val y = spelledLetters(b)
    if (x.size != y.size) return SpellingComparison.Different
    var same = true
    for (index in x.indices) {
        val p = x[index]
        val q = y[index]
        if ((Specific[p.letter] ?: p.letter) != (Specific[q.letter] ?: q.letter)) return SpellingComparison.Different
        if (p.letter in Specific && q.letter in Specific && p.letter != q.letter) return SpellingComparison.Conflict
        if (p.letter != q.letter) same = false
        val last = index == x.lastIndex
        val v = vowelOf(p.marks, last)
        val w = vowelOf(q.marks, last)
        if (v.isNotEmpty() && w.isNotEmpty() && v != w) return SpellingComparison.Conflict
        val ps = Shadda in p.marks
        val qs = Shadda in q.marks
        if (ps != qs && (if (ps) q.marks.isNotEmpty() else p.marks.isNotEmpty())) return SpellingComparison.Conflict
        if (v != w || ps != qs) same = false
    }
    if (!arabicAnnotated(a) || !arabicAnnotated(b)) {
        return if (same && arabicSpelling(a) == arabicSpelling(b)) SpellingComparison.Exact else SpellingComparison.Plain
    }
    return if (same) SpellingComparison.Exact else SpellingComparison.Compatible
}

/** A letter's vowel (not on the last letter: case endings and pausal forms don't make another word). */
private fun vowelOf(marks: List<Char>, last: Boolean): String =
    if (last) "" else marks.filter { it != Shadda }.toSet().sorted().joinToString("")

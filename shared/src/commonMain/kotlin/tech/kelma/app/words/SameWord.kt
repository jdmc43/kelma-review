package tech.kelma.app.words

/**
 * Two spellings, one word? Arabic script compares their marks and hamza; a plain spelling is the same word as an
 * annotated one in the share of its candidates that the annotated one keeps ("maybe" below 0.95).
 */
internal fun sameWordOf(net: WordNet, arabic: Boolean, a: String, b: String): SameWord {
    if (net.keyOf(a) != net.keyOf(b)) return SameWord(false, 1.0, "different letters")
    if (!arabic) return SameWord(true, 1.0, "same key")
    when (compareSpellings(a, b)) {
        SpellingComparison.Conflict -> return SameWord(false, 0.95, "their marks or hamza disagree: two words")
        SpellingComparison.Exact -> return SameWord(
            true,
            1.0,
            if (arabicAnnotated(a)) "the same marks" else "the same letters, neither annotated",
        )
        else -> Unit
    }
    val (less, more) = if (detail(a) <= detail(b)) a to b else b to a
    val all = net.lookup(less)
    if (all.isEmpty()) return SameWord(null, 0.5, "a word the net doesn't know")
    fun identity(hit: LemmaHit) = "${hit.lemma}|${hit.lemmaSpelling}|${hit.pos}"
    val kept = net.lookup(more).filter { it.marks != "conflict" }.map(::identity).toSet()
    val total = all.sumOf { it.confidence }
    val share = roundConfidence(all.filter { identity(it) in kept }.sumOf { it.confidence } / maxOf(total, 1e-9))
    val candidates = all.mapNotNull { it.lemmaSpelling }.distinct()
    return when {
        share >= 0.95 -> SameWord(true, share, "\"$less\" is almost always this word", candidates)
        share == 0.0 -> SameWord(false, 0.8, "\"$less\" is another word", candidates)
        else -> SameWord(null, share, "\"$less\" can be ${candidates.size} words", candidates)
    }
}

/** How much a spelling says: its marks, and a hamza's seat, ى or ة written. */
private fun detail(text: String): Int =
    spelledLetters(text).sumOf { it.marks.size + if (it.letter in "أإآٱىة") 1 else 0 }

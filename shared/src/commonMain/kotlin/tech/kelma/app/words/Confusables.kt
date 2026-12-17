package tech.kelma.app.words

/**
 * One of the learner's lemmas a hard card's lemma may be confused with: it looks alike (a spelling a letter or two
 * apart, or the same letters without their marks) or means the same on the learner's cards.
 */
internal data class Confusable(
    val id: String,
    val headword: String,
    val meaning: String,
    val stage: WordStage?,
    val looksAlike: Boolean,
    val sameMeaning: Boolean,
    /** The headword romanized (a language written in another script), or null. */
    val roman: String? = null,
)

/** A lemma of the learner's, as the search reads it: its id, headword, stage, and what it means on their cards. */
internal data class LearnerLemma(val id: String, val headword: String, val stage: WordStage?, val meaning: String)

/**
 * The learner's lemmas most likely confused with [lemma] (at most [limit]): those that look alike first (closest
 * spelling), then those that mean the same; a lemma both looks and means alike leads. Ignored lemmas don't count.
 * [key] is the language's key for a spelling (net.keyOf); [unspaced] languages (Chinese, Japanese) compare
 * characters, where one character apart counts from two characters on.
 */
internal fun confusables(
    lemma: LearnerLemma,
    learner: List<LearnerLemma>,
    key: (String) -> String,
    unspaced: Boolean = false,
    limit: Int = 5,
): List<Confusable> {
    val own = foldKey(key(lemma.headword))
    val glosses = glosses(lemma.meaning)
    return learner.asSequence()
        .filter { it.id != lemma.id && it.stage != WordStage.Ignored && it.headword.isNotBlank() }
        .mapNotNull { other ->
            val folded = foldKey(key(other.headword))
            val distance = if (folded == own) 0 else {
                spellingDistance(own, folded, allowedDistance(own, folded, unspaced))
            }
            val looksAlike = distance != null
            val sameMeaning = glosses.isNotEmpty() && glosses.any { it in glosses(other.meaning) }
            if (!looksAlike && !sameMeaning) return@mapNotNull null
            val order = when {
                looksAlike && sameMeaning -> 0
                looksAlike -> 1 + (distance ?: 0)
                else -> 10
            }
            order to Confusable(other.id, other.headword, other.meaning, other.stage, looksAlike, sameMeaning)
        }
        .sortedWith(compareBy({ it.first }, { it.second.headword }))
        .take(limit)
        .map { it.second }
        .toList()
}

// How far apart two keys may be and still look alike: nothing for very short words (every two-letter word is a
// letter from many others), one letter up to six, two from seven; characters (Chinese, Japanese) one from two on.
private fun allowedDistance(a: String, b: String, unspaced: Boolean): Int {
    val length = maxOf(a.length, b.length)
    return when {
        unspaced -> if (length >= 2 && a.length == b.length) 1 else 0
        length <= 2 -> 0
        length <= 6 -> 1
        else -> 2
    }
}

/**
 * The optimal string alignment distance between [a] and [b] (insertions, deletions, substitutions and swapped
 * neighbours each cost one), or null when it is over [limit] (or [limit] is 0 and they differ).
 */
internal fun spellingDistance(a: String, b: String, limit: Int): Int? {
    if (a == b) return 0
    if (limit <= 0 || kotlin.math.abs(a.length - b.length) > limit) return null
    var beforePrevious = IntArray(b.length + 1)
    var previous = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val current = IntArray(b.length + 1)
        current[0] = i
        var rowBest = current[0]
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var value = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            val swapped = i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]
            if (swapped) value = minOf(value, beforePrevious[j - 2] + 1)
            current[j] = value
            rowBest = minOf(rowBest, value)
        }
        if (rowBest > limit) return null
        beforePrevious = previous
        previous = current
    }
    return previous[b.length].takeIf { it <= limit }
}

private val Bracketed = Regex("\\([^)]*\\)|\\[[^]]*]")
private val GlossSeparators = Regex("[,;/|•\\n]| or | oder | ou | o ")
private val LeadingWords = Regex("^(to|a|an|the|der|die|das|le|la|les|el|los|las|il|lo) ")

/**
 * What a meaning says, as short glosses to compare: lower case, without brackets, split at commas, semicolons,
 * slashes and "or", without a leading "to" or article; sentences (over 40 characters) aren't glosses.
 */
internal fun glosses(meaning: String): Set<String> =
    meaning.lowercase().replace(Bracketed, " ").split(GlossSeparators)
        .map { it.trim().trim('.', '!', '?', ':', '"', '\'').trim().replace(LeadingWords, "").trim() }
        .filter { it.length in 2..40 }
        .toSet()

package tech.kelma.app.words

import kotlin.math.floor

/**
 * One lemma a written word can be (@kelma/words' net lookup): its id (`de:Haus`, `ar:عَلَّمَ`), headword, part of
 * speech, frequency, whether the word is the lemma itself, the form's grammatical tags, how it was found ([via]:
 * as written, or a fallback), the net it came from, and how sure that is (0–1). Arabic script adds the lemma's
 * vowelled spelling, the spelling that matched and how its marks compared.
 */
internal data class LemmaHit(
    val id: String,
    val lemma: String,
    val pos: String,
    val count: Int,
    val self: Boolean,
    val tags: List<String>,
    val via: String,
    val from: String,
    val confidence: Double,
    val lemmaSpelling: String? = null,
    val spelling: String? = null,
    val marks: String? = null,
)

internal data class LemmaForm(val form: String, val tags: List<String>)

/** A lemma by its id, with its forms and its rank (1 = the language's most frequent word). */
internal data class LemmaEntry(
    val id: String,
    val lemma: String,
    val pos: String,
    val spelling: String,
    val count: Int,
    val rank: Int,
    val forms: List<LemmaForm>,
)

/** Two spellings, one word? [same] is true, false, or null ("maybe": a plain spelling of several words). */
internal data class SameWord(val same: Boolean?, val confidence: Double, val why: String, val candidates: List<String> = emptyList())

/** A language's words: a lexicon net, a dialect's net over its base's, or either with a learner's own words on top. */
internal interface WordNet {
    val language: String
    val lemmaCount: Int
    fun keyOf(word: String): String
    fun lookup(word: String): List<LemmaHit>
    fun formsOf(word: String): List<LemmaForm>
    fun lemma(id: String): LemmaEntry?
    fun isName(word: String): Boolean

    /** A line's words as the language writes them (split by the net's words where it writes no spaces). */
    fun words(line: String): List<LineWord> = lineWords(line)

    /** The lemmas, most frequent first (the base language's after a dialect's own). */
    fun byFrequency(): List<LemmaEntry>

    /** The word's most likely lemma ("" when the net doesn't know it). */
    fun lemmaOf(word: String): String = lookup(word).firstOrNull()?.lemma.orEmpty()

    /** A word's reading from the net (Chinese, Japanese, Hebrew…), or null: the rules read it, or nothing does. */
    fun romanOf(word: String): String? = null
}

/** Rounded to two decimals as JavaScript's Math.round does (half up), so every port gives the same numbers. */
internal fun roundConfidence(value: Double): Double = floor(value * 100 + 0.5) / 100

/**
 * A dialect's net with its base language's behind it (withBase): a word the dialect knows as written is answered
 * from it alone; otherwise the base's answers follow, their confidence times the dialect's measured factor.
 */
internal class BasedNet(private val dialect: LemmaNet, private val base: WordNet) : WordNet {
    private val factor = dialect.baseConfidence ?: 0.5
    override val language: String get() = dialect.language
    override val lemmaCount: Int get() = dialect.lemmaCount
    override fun keyOf(word: String): String = dialect.keyOf(word)
    override fun isName(word: String): Boolean = dialect.isName(word)
    override fun words(line: String): List<LineWord> = dialect.words(line)

    override fun lookup(word: String): List<LemmaHit> {
        val own = dialect.lookup(word)
        if (own.any { it.via == "" }) return own
        val seen = own.map { it.lemma }.toSet()
        val fallback = base.lookup(word).filter { it.lemma !in seen }.map { it.copy(confidence = roundConfidence(it.confidence * factor)) }
        return (own + fallback).sortedByDescending { it.confidence }
    }

    override fun formsOf(word: String): List<LemmaForm> = dialect.formsOf(word).ifEmpty { base.formsOf(word) }
    override fun lemma(id: String): LemmaEntry? = dialect.lemma(id) ?: base.lemma(id)
    override fun byFrequency(): List<LemmaEntry> = dialect.byFrequency()
    override fun romanOf(word: String): String? = dialect.romanOf(word) ?: base.romanOf(word)
}

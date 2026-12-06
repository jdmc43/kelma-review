package tech.kelma.app.help

import tech.kelma.app.AppPlace
import tech.kelma.app.OptionGuide
import tech.kelma.app.OptionGuides
import kotlin.math.ln

/**
 * One topic of Kelma Review's help, generated from `docs/HELP.md` into [GeneratedHelpTopics]: a learner's
 * question and a short Markdown answer. Lines that start with [DesktopLine] or [PhonesLine] apply to that
 * platform only.
 */
internal data class HelpTopic(
    val id: String,
    val question: String,
    val text: String,
    /** Other words learners use for it; only search reads them. */
    val also: List<String> = emptyList(),
    /** The option explanations ([OptionGuides] ids) the answer relies on. */
    val settings: List<String> = emptyList(),
    /** Places that show it, in [AppPlace.parse] notation. */
    val opens: List<String> = emptyList(),
    /** Assistant tools that can do it for the learner. */
    val assistant: List<String> = emptyList(),
) {
    val places: List<AppPlace> get() = opens.mapNotNull(AppPlace::parse)

    val guides: List<OptionGuide> get() = settings.mapNotNull { id -> OptionGuides.all.firstOrNull { it.id == id } }

    /** The answer for one platform: shared lines plus that platform's lines (as plain lines), without the other's. */
    fun text(desktop: Boolean): String {
        val (own, other) = if (desktop) DesktopLine to PhonesLine else PhonesLine to DesktopLine
        return text.lines().filterNot { it.startsWith(other) }
            .joinToString("\n") { line -> if (line.startsWith(own)) line.removePrefix(own).trim().replaceFirstChar(Char::uppercaseChar) else line }
            .trim()
    }

    companion object {
        const val DesktopLine = "- **Desktop:**"
        const val PhonesLine = "- **Phones:**"
    }
}

/**
 * Kelma Review's bundled help: topics by id, or the best matches for a question. Search is offline and
 * deterministic: words are compared after light stemming, rare words count more than common ones, and a word in
 * the question or its alternatives counts more than one in the answer.
 */
internal class HelpLibrary(val topics: List<HelpTopic> = GeneratedHelpTopics) {
    /** "1.<first 8 hex digits of HELP.md's SHA-256>": the format version and the exact text. */
    val version: String = "$HelpFormatVersion.${GeneratedHelpTopicsSha256.take(8)}"

    private val indexed: List<IndexedTopic> = topics.map(::IndexedTopic)
    private val documentFrequency: Map<String, Int> =
        indexed.flatMap { it.weights.keys }.groupingBy { it }.eachCount()

    fun topic(id: String): HelpTopic? = topics.firstOrNull { it.id == id.trim() }

    fun search(question: String, limit: Int = 3): List<HelpTopic> {
        val words = helpWords(question).distinct()
        if (words.isEmpty()) return emptyList()
        val scored = indexed.map { topic -> topic.topic to words.sumOf { word -> topic.weight(word) * idf(word) } }
            .filter { it.second > 0.0 }
        val best = scored.maxOfOrNull { it.second } ?: return emptyList()
        return scored.filter { it.second >= best * RelevantShare }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    private fun idf(word: String): Double = ln(1.0 + topics.size.toDouble() / (documentFrequency[word] ?: return 0.0))

    private class IndexedTopic(val topic: HelpTopic) {
        val weights: Map<String, Int> = buildMap {
            fun add(text: String, weight: Int) = helpWords(text).forEach { word -> put(word, maxOf(weight, get(word) ?: 0)) }
            add(topic.text, 1)
            topic.settings.forEach { add(it.camelCaseWords(), 2) }
            (topic.also + topic.question).forEach { add(it, 3) }
        }

        fun weight(word: String): Int = weights[word] ?: 0
    }

    private companion object {
        /** Topics scoring below this share of the best match are left out. */
        const val RelevantShare = 0.45
    }
}

internal const val HelpFormatVersion = 1

/** The help bundled with the app (built once: the search index is shared). */
internal val BundledHelp: HelpLibrary by lazy { HelpLibrary() }

/** Lowercase, stemmed words without the little words every question has. */
internal fun helpWords(text: String): List<String> {
    val words = mutableListOf<String>()
    val current = StringBuilder()
    fun flush() {
        if (current.isNotEmpty()) {
            val word = current.toString().lowercase()
            if (word !in StopWords) words += stem(word)
            current.clear()
        }
    }
    text.forEach { char -> if (char.isLetterOrDigit()) current.append(char) else flush() }
    flush()
    return words
}

/** Strips plural and verb endings, then a final "e", so "reverse", "reversed" and "reverses" meet. */
private fun stem(word: String): String {
    val base = when {
        word.length > 4 && word.endsWith("ies") -> word.dropLast(3) + "y"
        word.length > 4 && word.endsWith("sses") -> word.dropLast(2)
        word.length > 5 && word.endsWith("ing") -> word.dropLast(3)
        word.length > 4 && word.endsWith("ed") -> word.dropLast(2)
        word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
        else -> word
    }
    return if (base.length > 4 && base.endsWith("e")) base.dropLast(1) else base
}

private fun String.camelCaseWords(): String = replace(Regex("([a-z])([A-Z])"), "$1 $2")

private val StopWords = setOf(
    "a", "an", "the", "i", "me", "my", "mine", "we", "our", "you", "your", "how", "do", "does", "did", "can",
    "could", "should", "would", "will", "to", "of", "in", "on", "at", "for", "from", "by", "with", "and", "or",
    "is", "are", "was", "be", "it", "its", "this", "that", "these", "those", "what", "why", "where", "when",
    "which", "who", "get", "make", "want", "need", "please", "there", "some", "any", "about", "so", "just", "s",
    "t", "not", "no", "don", "doesn", "isn", "won", "working", "work",
)

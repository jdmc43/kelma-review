package tech.kelma.app.words

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A grammar point: its card, its cell in a paradigm (a tense's person), and how to see it in a text. */
internal class GrammarPoint(
    val id: String,
    val title: String,
    val front: String,
    val back: String,
    val cell: String?,
    val match: List<GrammarMatcher>,
    val rank: Int,
)

/** A common sentence with the lemmas and the grammar points it needs. */
internal class CourseSentence(
    val id: Long,
    val text: String,
    val english: String,
    val roman: String,
    val lemmas: List<String>,
    val grammar: List<String>,
)

/** One way to see a point (course.mjs' matchers: tags, words, a sequence, a pattern). */
internal class GrammarMatcher(
    val tags: List<String>?,
    val without: List<String>?,
    /** Every one of the word's taggings fits, not just one. */
    val every: Boolean,
    val pos: List<String>?,
    val lemmas: List<String>?,
    val words: List<String>?,
    val sequence: List<GrammarMatcher>?,
    val gap: Int,
    val pattern: Regex?,
    val verbless: Boolean,
)

/** A text's word as matchers read it. */
internal class TaggedWord(val key: String, val id: String?, val pos: List<String>, val taggings: List<List<String>>)

/**
 * A point a text uses: which [words] use it, whether they can be nothing else, or a pronoun says which
 * ([sure]), and the words it teaches itself
 * ([taught]: el and la, by the articles' point), which need no card of their own.
 */
internal data class GrammarFound(val id: String, val words: List<Int>, val sure: Boolean, val taught: List<Int> = emptyList())

/** The least confidence of a word's likeliest lemma for its tags to count (course.mjs GRAMMAR_CONFIDENCE). */
private const val GrammarConfidence = 0.1

// Without a pronoun, a form that can be several persons is he, she, it or they.
private val ThirdPersons = listOf("3sg", "3pl", "3msg", "3fsg")
private val ArticleAttached = Regex("^(ال|لل)\\p{L}{2}")

/**
 * A language's course (the lexicon's `<code>.course.json.gz`, `kelma-course` v1): grammar points with their cards,
 * common sentences, and lemmas' meanings. The same rules as @kelma/words' course.mjs, checked against its cases
 * (resources/words/course.json).
 */
internal class Course(
    val language: String,
    val grammar: List<GrammarPoint>,
    val sentences: List<CourseSentence>,
    private val meanings: Map<String, String>,
    private val pronouns: Map<String, List<String>>,
    /** Whom the sentences and forms are from, shown where they are offered. */
    val credits: List<String>,
) {
    private val byId = grammar.associateBy(GrammarPoint::id)

    fun point(id: String): GrammarPoint? = byId[id]
    fun meaning(lemma: String): String = meanings[lemma].orEmpty()

    /** The grammar points a text uses, in the course's order. */
    fun grammarOf(text: String, net: WordNet): List<GrammarFound> {
        val words = taggedWords(text, net)
        val lower = text.lowercase()
        // The persons the sentence's pronouns name (German sie: she or they).
        val named = words.flatMap { pronouns[it.key].orEmpty() }
        val cues = named.ifEmpty { ThirdPersons }
        val found = LinkedHashMap<String, GrammarFound>()
        fun take(point: GrammarPoint, at: List<Int>, sure: Boolean, taught: List<Int> = emptyList()) {
            val had = found[point.id] ?: GrammarFound(point.id, emptyList(), false)
            found[point.id] = GrammarFound(
                point.id, (had.words + at).distinct().sorted(), had.sure || sure, (had.taught + taught).distinct().sorted(),
            )
        }
        // One word's readings compete (its tags); words, constructions and patterns don't.
        val perWord = words.map { mutableListOf<GrammarPoint>() }
        grammar.forEach { point ->
            point.match.forEach { matcher ->
                val reading = matcher.tags != null || matcher.without != null
                places(matcher, words, lower).forEach { at ->
                    if (reading) perWord[at.first()] += point
                    else take(point, at, true, if (matcher.words != null || (matcher.lemmas != null && matcher.pos == null)) at else emptyList())
                }
            }
        }
        perWord.forEachIndexed { at, points ->
            val (cells, beside) = points.distinct().partition { it.cell != null }
            beside.forEach { take(it, listOf(at), true) }
            if (cells.isNotEmpty()) {
                val cued = cells.firstOrNull { it.cell in cues }
                take(cued ?: cells.first(), listOf(at), cells.size == 1 || (cued != null && named.isNotEmpty()))
            }
        }
        return found.values.sortedBy { byId.getValue(it.id).rank }
    }

    companion object {
        private val CourseJson = Json { ignoreUnknownKeys = true }

        /** A course from its JSON text (the gunzipped file). */
        fun parse(text: String): Course = fromJson(CourseJson.parseToJsonElement(text).jsonObject)

        fun fromJson(json: JsonObject): Course {
            require(json["format"]?.jsonPrimitive?.content == "kelma-course") { "Not a course" }
            val lemmas = json.strings("lemmas")
            val grammar = json.getValue("grammar").jsonArray.mapIndexed { rank, element ->
                val point = element.jsonObject
                GrammarPoint(
                    id = point.text("id"), title = point.text("title"), front = point.text("front"), back = point.text("back"),
                    cell = point["cell"]?.jsonPrimitive?.content,
                    // (A pattern this device can't read costs that way of seeing the point, not the course.)
                    match = point.getValue("match").jsonArray.mapNotNull { runCatching { matcherOf(it.jsonObject) }.getOrNull() },
                    rank = rank,
                )
            }
            return Course(
                language = json.text("language"),
                grammar = grammar,
                sentences = json.getValue("sentences").jsonArray.map { element ->
                    val row = element.jsonArray
                    CourseSentence(
                        id = checkNotNull(row[0].jsonPrimitive.longOrNull) { "A sentence without a number" },
                        text = row[1].jsonPrimitive.content,
                        english = row[2].jsonPrimitive.content,
                        roman = row.getOrNull(5)?.jsonPrimitive?.content.orEmpty(),
                        lemmas = row[3].jsonArray.map { lemmas[it.jsonPrimitive.content.toInt()] },
                        grammar = row[4].jsonArray.map { grammar[it.jsonPrimitive.content.toInt()].id },
                    )
                },
                meanings = (json["meanings"] as? JsonArray).orEmpty().associate { element ->
                    element.jsonArray[0].jsonPrimitive.content to element.jsonArray[1].jsonPrimitive.content
                },
                pronouns = (json["pronouns"] as? JsonObject).orEmpty()
                    .mapValues { it.value.jsonPrimitive.content.split(' ').filter(String::isNotEmpty) },
                credits = json.strings("credits"),
            )
        }

        private fun matcherOf(json: JsonObject): GrammarMatcher = GrammarMatcher(
            tags = (json["t"] as? JsonArray)?.texts(),
            without = (json["n"] as? JsonArray)?.texts(),
            every = json["e"]?.jsonPrimitive?.intOrNull == 1,
            pos = (json["p"] as? JsonArray)?.texts(),
            lemmas = (json["l"] as? JsonArray)?.texts(),
            words = (json["w"] as? JsonArray)?.texts(),
            sequence = (json["s"] as? JsonArray)?.map { matcherOf(it.jsonObject) },
            gap = json["g"]?.jsonPrimitive?.intOrNull ?: 0,
            pattern = json["r"]?.jsonPrimitive?.content?.let(::Regex),
            verbless = json["v"]?.jsonPrimitive?.intOrNull == 0,
        )

        private fun JsonObject.text(name: String): String = this[name]?.jsonPrimitive?.content.orEmpty()
        private fun JsonObject.strings(name: String): List<String> = (this[name] as? JsonArray)?.texts().orEmpty()
        private fun List<JsonElement>.texts(): List<String> = map { it.jsonPrimitive.content }
    }
}

/**
 * A word's likeliest lemma. With Arabic's article it isn't a verb: الدار and للدار are the house, though دار is also
 * "he did".
 */
internal fun likeliest(word: String, net: WordNet): LemmaHit? {
    val hits = net.lookup(word)
    val noun = if (ArticleAttached.containsMatchIn(word)) hits.firstOrNull { it.pos != "verb" } else null
    return noun ?: hits.firstOrNull()
}

private fun taggedWords(text: String, net: WordNet): List<TaggedWord> = net.words(text).map { word ->
    val hit = likeliest(word.text, net)
    if (hit == null || hit.confidence < GrammarConfidence) {
        TaggedWord(net.keyOf(word.text), null, emptyList(), emptyList())
    } else {
        // The headword itself: its own cells (gehen: infinitive, we and they, present).
        val taggings = hit.tags.ifEmpty { ownCells(net, hit.id) }.map { it.split(' ') }
        TaggedWord(net.keyOf(word.text), hit.id, hit.pos.split(' '), taggings.ifEmpty { listOf(emptyList()) })
    }
}

private fun ownCells(net: WordNet, id: String): List<String> {
    val lemma = net.lemma(id) ?: return emptyList()
    val key = net.keyOf(lemma.lemma)
    return lemma.forms.filter { net.keyOf(it.form) == key }.flatMap { it.tags }
}

private fun TaggedWord.matches(matcher: GrammarMatcher): Boolean {
    matcher.words?.let { return key in it }
    if (matcher.lemmas != null && id !in matcher.lemmas) return false
    if (matcher.pos != null && matcher.pos.none { it in pos }) return false
    if (matcher.tags == null && matcher.without == null) return matcher.lemmas != null || matcher.pos != null
    fun fits(tagging: List<String>) =
        matcher.tags.orEmpty().all { it in tagging } && matcher.without.orEmpty().none { it in tagging }
    return if (matcher.every) taggings.isNotEmpty() && taggings.all(::fits) else taggings.any(::fits)
}

/** Where a matcher holds: the words of each place, or one empty place for a pattern over the whole text. */
private fun places(matcher: GrammarMatcher, words: List<TaggedWord>, text: String): List<List<Int>> {
    if (matcher.verbless && words.any { "verb" in it.pos }) return emptyList()
    matcher.pattern?.let { return if (it.containsMatchIn(text)) listOf(emptyList()) else emptyList() }
    val sequence = matcher.sequence ?: return words.indices.filter { words[it].matches(matcher) }.map(::listOf)
    val found = mutableListOf<List<Int>>()
    fun follow(step: Int, from: Int, taken: List<Int>): Boolean {
        if (step == sequence.size) {
            found += taken
            return true
        }
        val last = if (taken.isEmpty()) words.lastIndex else minOf(words.lastIndex, from + matcher.gap)
        for (at in from..last) {
            if (words[at].matches(sequence[step]) && follow(step + 1, at + 1, taken + at) && taken.isNotEmpty()) return true
        }
        return false
    }
    follow(0, 0, emptyList())
    return found
}

/** The lemmas a text needs, names left out (the likeliest of each word), and the words the lexicon doesn't know. */
internal fun lemmasOf(text: String, net: WordNet): Pair<List<String>, List<String>> {
    val lemmas = mutableListOf<String>()
    val unknown = mutableListOf<String>()
    net.words(text).forEach { word ->
        val hit = likeliest(word.text, net)
        if (hit != null && hit.confidence >= GrammarConfidence) {
            if (hit.id !in lemmas) lemmas += hit.id
        } else if (!net.isName(word.text)) {
            unknown += word.text
        }
    }
    return lemmas to unknown
}

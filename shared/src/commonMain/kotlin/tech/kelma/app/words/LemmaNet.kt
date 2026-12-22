package tech.kelma.app.words

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Romanian's clitic pronouns, joined to a verb by a hyphen (s-a, l-am, mi-a): the word is the verb (net.mjs). */
private val RomanianClitics = setOf(
    "s", "se", "m", "mă", "ma", "mi", "t", "te", "ți", "ti", "l", "îl", "il", "le", "i", "îi", "ii", "v", "vă", "va", "vi",
    "n", "ne", "ni", "o", "și", "si", "lor", "li",
)

/** How often a link from each source is right: Wiktionary, the Darija Open Dataset, AI (net.mjs). */
internal val SourceReliability = mapOf('w' to 0.97, 'd' to 0.95, 'a' to 0.9)

/** How a word was found: as written, ё as е, without diacritics, without clitics, by a hyphenated word's part. */
private val PathFactor = mapOf("" to 1.0, "alternate" to 0.97, "folded" to 0.85, "clitics" to 0.85, "part" to 0.75)

/** An annotated word against a candidate's spellings. */
private val MarksFactor = mapOf("exact" to 1.0, "compatible" to 1.0, "plain" to 0.9, "conflict" to 0.3)
private val MarksOrder = listOf("exact", "compatible", "plain", "conflict")

internal fun reliability(sources: String?): Double =
    (sources?.ifEmpty { null } ?: "w").maxOfOrNull { SourceReliability[it] ?: 0.8 }?.coerceAtLeast(0.0) ?: 0.0

internal class NetLemma(
    val index: Int,
    val word: String,
    val key: String,
    val pos: String,
    val count: Int,
    /** Its forms when the net is in memory (a net in a database reads them when asked: [NetIndex.formsOf]). */
    val forms: List<NetForm>,
    val sources: String?,
    val spelling: String,
) {
    var id: String = ""
}

internal class NetForm(val form: String, val tagIds: List<Int>, val sources: String?)

/** One key's lemma: its form's tag ids (null: the lemma itself), the link's reliability, the spellings under it. */
internal class NetHit(val lemma: NetLemma, var tags: List<Int>?, var reliability: Double, val spellings: MutableList<String>)

/**
 * A lexicon net (`kelma-lemma-net` v1, the Kelma lexicon's per-language files): which lemmas a written word can
 * be and how sure that is, a lemma's forms, and the frequent names. The same rules as @kelma/words' net.mjs,
 * checked against its fixtures, over an index: the net's JSON in memory ([MemoryNetIndex]), or its SQLite file
 * ([SqlNetIndex]), where a word is looked up instead of every form being held in memory.
 */
internal class LemmaNet(private val index: NetIndex) : WordNet {
    override val language: String get() = index.language
    private val rules: LexiconRules get() = index.rules
    private val tags: List<String> get() = index.tags
    val baseConfidence: Double? get() = index.baseConfidence

    override val lemmaCount: Int get() = index.lemmaCount
    override fun keyOf(word: String): String = wordKey(word, rules)
    override fun romanOf(word: String): String? = index.reading(keyOf(word))
    override fun isName(word: String): Boolean = index.isName(keyOf(word))
    private val segmenter: Segmenter? by lazy { index.dictionary?.let { Segmenter(it, ::keyOf) } }
    override fun words(line: String): List<LineWord> =
        segmenter?.takeIf { rules.unspaced }?.words(line) ?: lineWords(line, digits = rules.darija)

    override fun lookup(word: String): List<LemmaHit> {
        val key = keyOf(word)
        if (key.isEmpty()) return emptyList()
        index.exact(key)?.let { return shape(it, key, "", word) }
        alternateKey(key, rules).takeIf { it.isNotEmpty() }?.let { index.exact(it) }?.let { return shape(it, key, "alternate", word) }
        if (rules.folds) index.folded(foldKey(key, rules))?.let { return shape(it, key, "folded") }
        if (rules.arabic) {
            for (base in arabicBases(word).drop(1)) index.exact(base)?.let { return shape(it, base, "clitics") }
        }
        if ('-' in key) {
            for (part in hyphenParts(key)) {
                (index.exact(part) ?: if (rules.folds) index.folded(foldKey(part, rules)) else null)?.let { return shape(it, part, "part") }
            }
        }
        return emptyList()
    }
    /**
     * A hyphenated word's parts to look up, the likeliest first: the longer ones; in Romanian, a verb's one-letter
     * form too (s-a: a, of avea), after the parts that aren't clitics.
     */
    private fun hyphenParts(key: String): List<String> {
        val parts = key.split('-').filter { it.isNotEmpty() }
        if (!rules.romanian) return parts.filter { it.length > 1 }.sortedByDescending { it.length }
        val verbs = parts.filter { it !in RomanianClitics }.sortedByDescending { it.length }
        return verbs + parts.filter { it.length > 1 && it in RomanianClitics }
    }

    private class Row(val hit: NetHit, val marks: String, val factor: Double, val spelling: String)

    // The word itself as a lemma first, then the lemmas it is a form of, most frequent first; the confidence as
    // net.mjs's shape: reliability × path × (Arabic script) marks × the lemma's share by frequency.
    private fun shape(hits: List<NetHit>, key: String, via: String, written: String = ""): List<LemmaHit> {
        var rows = hits.map { Row(it, "", 1.0, it.spellings.firstOrNull() ?: it.lemma.spelling) }
        if (rules.arabic) {
            val marked = (via == "" || via == "alternate") && arabicAnnotated(written)
            rows = rows.map { row -> if (marked) compareMarks(row, written) else Row(row.hit, "plain", 1.0, row.spelling) }
            if (rows.any { it.marks != "conflict" }) rows = rows.filter { it.marks != "conflict" }
        }
        val total = rows.sumOf { it.hit.lemma.count + 1 }
        return rows.map { row ->
            val lemma = row.hit.lemma
            val share = if (rows.size > 1) (lemma.count + 1).toDouble() / total else 1.0
            LemmaHit(
                id = lemma.id,
                lemma = lemma.word,
                pos = lemma.pos,
                count = lemma.count,
                self = lemma.key == key && row.hit.tags == null,
                tags = row.hit.tags.orEmpty().mapNotNull { tags.getOrNull(it)?.ifEmpty { null } },
                via = via,
                from = language,
                confidence = roundConfidence(row.hit.reliability * (PathFactor[via] ?: 1.0) * row.factor * share),
                lemmaSpelling = if (rules.arabic) lemma.spelling else null,
                spelling = if (rules.arabic) row.spelling else null,
                marks = if (rules.arabic) row.marks else null,
            )
        }.sortedWith(compareByDescending<LemmaHit> { it.confidence }.thenByDescending { it.self }.thenByDescending { it.count })
    }

    private fun compareMarks(row: Row, written: String): Row {
        var best = "conflict"
        var spelling = row.spelling
        for (candidate in row.hit.spellings) {
            val result = compareSpellings(written, candidate)
            val kind = if (result == SpellingComparison.Different) "conflict" else result.id
            if (MarksOrder.indexOf(kind) < MarksOrder.indexOf(best)) {
                best = kind
                spelling = candidate
            }
        }
        return Row(row.hit, best, MarksFactor[best] ?: 1.0, spelling)
    }

    override fun formsOf(word: String): List<LemmaForm> =
        index.lemmasWithKey(keyOf(word)).flatMap { lemma -> index.formsOf(lemma).map { LemmaForm(it.form, tagNames(it.tagIds)) } }

    override fun lemma(id: String): LemmaEntry? = index.lemmaById(id)?.let { lemma ->
        LemmaEntry(
            id = lemma.id,
            lemma = lemma.word,
            pos = lemma.pos,
            spelling = lemma.spelling,
            count = lemma.count,
            rank = index.rankOf(lemma),
            forms = index.formsOf(lemma).map { LemmaForm(it.form, tagNames(it.tagIds)) },
        )
    }

    /** The lemmas, most frequent first, with their ranks (without their forms: [lemma] has them). */
    override fun byFrequency(): List<LemmaEntry> = index.byFrequency()

    private fun tagNames(ids: List<Int>): List<String> = ids.mapNotNull { tags.getOrNull(it)?.ifEmpty { null } }

    /** Two spellings, one word? (net.mjs sameWord: Arabic script compares their marks and hamza.) */
    fun sameWord(a: String, b: String): SameWord = sameWordOf(this, rules.arabic, a, b)

    companion object {
        private val NetJson = Json { ignoreUnknownKeys = true }

        /** A net from its JSON text (the gunzipped `<code>.json.gz`). */
        fun parse(text: String): LemmaNet = fromJson(NetJson.parseToJsonElement(text).jsonObject)

        fun fromJson(json: JsonObject): LemmaNet {
            val rulesJson = json["rules"] as? JsonObject
            fun rule(name: String) = (rulesJson?.get(name))?.jsonPrimitive?.booleanOrNull == true
            val rules = LexiconRules(
                rule("arabic"), rule("stress"), rule("romanian"), rule("fold"), rule("marks"), rule("persian"), rule("unspaced"),
                rule("darija"),
            )
            val keyOf = { word: String -> wordKey(word, rules) }
            val lemmas = (json["lemmas"] as? JsonArray).orEmpty().mapIndexed { index, row -> lemmaOf(index, row.jsonArray, keyOf) }
            return LemmaNet(
                MemoryNetIndex(
                    language = json["language"]?.jsonPrimitive?.content.orEmpty(),
                    rules = rules,
                    tags = (json["tags"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content },
                    names = (json["names"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }.toSet(),
                    lemmas = lemmas,
                    baseConfidence = (json["base"] as? JsonObject)?.get("confidence")?.jsonPrimitive?.doubleOrNull,
                    // A written word's reading (Chinese, Japanese, Hebrew…: languages whose letters don't give the sound).
                    readings = (json["roman"] as? JsonObject).orEmpty().mapValues { it.value.jsonPrimitive.content },
                    words = (json["words"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content },
                    counts = (json["counts"] as? JsonObject).orEmpty().mapValues { it.value.jsonPrimitive.intOrNull ?: 0 },
                ),
            )
        }

        private fun lemmaOf(index: Int, row: JsonArray, keyOf: (String) -> String): NetLemma {
            val word = row[0].jsonPrimitive.content
            val forms = (row.getOrNull(3) as? JsonArray).orEmpty().map { form ->
                val cells = form.jsonArray
                NetForm(
                    form = cells[0].jsonPrimitive.content,
                    tagIds = (cells.getOrNull(1) as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.intOrNull },
                    sources = cells.getOrNull(2)?.stringOrNull(),
                )
            }
            return NetLemma(
                index = index,
                word = word,
                key = keyOf(word),
                pos = row.getOrNull(1)?.stringOrNull().orEmpty(),
                count = row.getOrNull(2)?.jsonPrimitive?.intOrNull ?: 0,
                forms = forms,
                sources = row.getOrNull(4)?.stringOrNull(),
                spelling = row.getOrNull(5)?.stringOrNull()?.ifEmpty { null } ?: word,
            )
        }

        private fun JsonElement.stringOrNull(): String? = (this as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
    }
}

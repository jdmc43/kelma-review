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
private val SourceReliability = mapOf('w' to 0.97, 'd' to 0.95, 'a' to 0.9)

/** How a word was found: as written, ё as е, without diacritics, without clitics, by a hyphenated word's part. */
private val PathFactor = mapOf("" to 1.0, "alternate" to 0.97, "folded" to 0.85, "clitics" to 0.85, "part" to 0.75)

/** An annotated word against a candidate's spellings. */
private val MarksFactor = mapOf("exact" to 1.0, "compatible" to 1.0, "plain" to 0.9, "conflict" to 0.3)
private val MarksOrder = listOf("exact", "compatible", "plain", "conflict")

private fun reliability(sources: String?): Double =
    (sources?.ifEmpty { null } ?: "w").maxOfOrNull { SourceReliability[it] ?: 0.8 }?.coerceAtLeast(0.0) ?: 0.0

internal class NetLemma(
    val index: Int,
    val word: String,
    val key: String,
    val pos: String,
    val count: Int,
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
 * checked against its fixtures.
 */
internal class LemmaNet private constructor(
    override val language: String,
    private val rules: LexiconRules,
    private val tags: List<String>,
    private val names: Set<String>,
    private val lemmas: List<NetLemma>,
    val baseConfidence: Double?,
    private val readings: Map<String, String> = emptyMap(),
) : WordNet {
    private val byId: Map<String, NetLemma>
    private val exact = LinkedHashMap<String, MutableList<NetHit>>()
    private val folded: LinkedHashMap<String, MutableList<NetHit>>? = if (rules.fold) LinkedHashMap() else null
    private val ranked: List<LemmaEntry> by lazy {
        lemmas.sortedWith(compareByDescending<NetLemma> { it.count }.thenBy { it.index })
            .mapIndexed { index, lemma -> entryOf(lemma, index + 1) }
    }
    private val rankById: Map<String, Int> by lazy { ranked.associate { it.id to it.rank } }

    init {
        val spellingCount = lemmas.groupingBy { it.spelling }.eachCount()
        lemmas.forEach { lemma ->
            val shared = (spellingCount[lemma.spelling] ?: 0) > 1
            lemma.id = "$language:${lemma.spelling}" + if (shared) ":${lemma.pos.split(' ').first()}" else ""
        }
        byId = lemmas.associateBy { it.id }
        lemmas.forEach { lemma ->
            put(exact, lemma.key, lemma, null, lemma.sources, lemma.spelling)
            folded?.let { put(it, foldKey(lemma.key), lemma, null, lemma.sources, lemma.spelling) }
            lemma.forms.forEach { form ->
                val key = keyOf(form.form)
                put(exact, key, lemma, if (key == lemma.key) null else form.tagIds, form.sources ?: "w", form.form)
                folded?.let { put(it, foldKey(key), lemma, form.tagIds, form.sources ?: "w", form.form) }
            }
        }
    }

    override val lemmaCount: Int get() = lemmas.size
    override fun keyOf(word: String): String = wordKey(word, rules)
    override fun romanOf(word: String): String? = readings[keyOf(word)]
    override fun isName(word: String): Boolean = keyOf(word) in names

    private fun put(map: MutableMap<String, MutableList<NetHit>>, key: String, lemma: NetLemma, tagIds: List<Int>?, sources: String?, written: String) {
        if (key.isEmpty()) return
        val list = map.getOrPut(key) { mutableListOf() }
        val had = list.firstOrNull { it.lemma === lemma }
        if (had == null) {
            list += NetHit(lemma, tagIds, reliability(sources), mutableListOf(written))
            return
        }
        if (tagIds != null && had.tags != null) had.tags = (had.tags.orEmpty() + tagIds).distinct()
        had.reliability = maxOf(had.reliability, reliability(sources))
        if (written !in had.spellings) had.spellings += written
    }

    override fun lookup(word: String): List<LemmaHit> {
        val key = keyOf(word)
        if (key.isEmpty()) return emptyList()
        exact[key]?.let { return shape(it, key, "", word) }
        alternateKey(key, rules).takeIf { it.isNotEmpty() }?.let { exact[it] }?.let { return shape(it, key, "alternate", word) }
        folded?.get(foldKey(key))?.let { return shape(it, key, "folded") }
        if (rules.arabic) {
            for (base in arabicBases(word).drop(1)) exact[base]?.let { return shape(it, base, "clitics") }
        }
        if ('-' in key) {
            for (part in hyphenParts(key)) (exact[part] ?: folded?.get(foldKey(part)))?.let { return shape(it, part, "part") }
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
        var rows = hits.map { Row(it, "", 1.0, it.spellings.first()) }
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

    override fun formsOf(word: String): List<LemmaForm> {
        val key = keyOf(word)
        return lemmas.filter { it.key == key }.flatMap { lemma -> lemma.forms.map { LemmaForm(it.form, tagNames(it.tagIds)) } }
    }

    override fun lemma(id: String): LemmaEntry? = byId[id]?.let { entryOf(it, rankById[id] ?: 0) }
    override fun byFrequency(): List<LemmaEntry> = ranked

    private fun entryOf(lemma: NetLemma, rank: Int) = LemmaEntry(
        id = lemma.id,
        lemma = lemma.word,
        pos = lemma.pos,
        spelling = lemma.spelling,
        count = lemma.count,
        rank = rank,
        forms = lemma.forms.map { LemmaForm(it.form, tagNames(it.tagIds)) },
    )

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
            )
            val keyOf = { word: String -> wordKey(word, rules) }
            val lemmas = (json["lemmas"] as? JsonArray).orEmpty().mapIndexed { index, row -> lemmaOf(index, row.jsonArray, keyOf) }
            return LemmaNet(
                language = json["language"]?.jsonPrimitive?.content.orEmpty(),
                rules = rules,
                tags = (json["tags"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content },
                names = (json["names"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }.toSet(),
                lemmas = lemmas,
                baseConfidence = (json["base"] as? JsonObject)?.get("confidence")?.jsonPrimitive?.doubleOrNull,
                // A written word's reading (Chinese, Japanese, Hebrew…: languages whose letters don't give the sound).
                readings = (json["roman"] as? JsonObject).orEmpty().mapValues { it.value.jsonPrimitive.content },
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

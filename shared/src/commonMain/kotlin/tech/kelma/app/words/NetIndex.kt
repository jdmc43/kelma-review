package tech.kelma.app.words

/**
 * What a [LemmaNet]'s lookups read (@kelma/words' net index): its lemmas, a key's hits in the order the net built
 * them, a lemma's forms and rank, readings and names. [MemoryNetIndex] holds a net's JSON in memory;
 * [SqlNetIndex] reads its SQLite file (netdb.mjs's format), one word at a time.
 */
internal interface NetIndex {
    val language: String
    val rules: LexiconRules
    val tags: List<String>
    val baseConfidence: Double?
    val lemmaCount: Int

    /** A key's hits as written, or null. */
    fun exact(key: String): List<NetHit>?

    /** A folded key's hits (rules.folds), or null. */
    fun folded(key: String): List<NetHit>?
    fun lemmasWithKey(key: String): List<NetLemma>
    fun lemmaById(id: String): NetLemma?
    fun formsOf(lemma: NetLemma): List<NetForm>

    /** 1 for the language's most frequent lemma. */
    fun rankOf(lemma: NetLemma): Int
    fun byFrequency(): List<LemmaEntry>
    fun reading(key: String): String?
    fun isName(key: String): Boolean

    /** The words a line written without spaces is split by (rules.unspaced), or null. */
    val dictionary: SegmentDictionary? get() = null
}

/** A net's JSON in memory: every form's key and its hits, built as net.mjs builds them. */
internal class MemoryNetIndex(
    override val language: String,
    override val rules: LexiconRules,
    override val tags: List<String>,
    private val names: Set<String>,
    private val lemmas: List<NetLemma>,
    override val baseConfidence: Double?,
    private val readings: Map<String, String> = emptyMap(),
    /** More words to split a line by (unspaced), and how often they are said. */
    private val words: List<String> = emptyList(),
    private val counts: Map<String, Int> = emptyMap(),
) : NetIndex {
    private val byId: Map<String, NetLemma>
    private val exactHits = LinkedHashMap<String, MutableList<NetHit>>()
    private val foldedHits: LinkedHashMap<String, MutableList<NetHit>>? = if (rules.folds) LinkedHashMap() else null
    private val ranked: List<NetLemma> by lazy { lemmas.sortedWith(compareByDescending<NetLemma> { it.count }.thenBy { it.index }) }
    private val rankById: Map<String, Int> by lazy { ranked.withIndex().associate { (at, lemma) -> lemma.id to at + 1 } }

    init {
        // A lemma's id: the language and its headword (Arabic script: vowelled), with its part of speech when two
        // lemmas share the headword (ar:أَنَّ:conj, ar:أَنَّ:verb).
        val spellingCount = lemmas.groupingBy { it.spelling }.eachCount()
        lemmas.forEach { lemma ->
            val shared = (spellingCount[lemma.spelling] ?: 0) > 1
            lemma.id = "$language:${lemma.spelling}" + if (shared) ":${lemma.pos.split(' ').first()}" else ""
        }
        byId = lemmas.associateBy { it.id }
        lemmas.forEach { lemma ->
            put(exactHits, lemma.key, lemma, null, lemma.sources, lemma.spelling)
            foldedHits?.let { put(it, foldKey(lemma.key, rules), lemma, null, lemma.sources, lemma.spelling) }
            lemma.forms.forEach { form ->
                val key = wordKey(form.form, rules)
                put(exactHits, key, lemma, if (key == lemma.key) null else form.tagIds, form.sources ?: "w", form.form)
                foldedHits?.let { put(it, foldKey(key, rules), lemma, form.tagIds, form.sources ?: "w", form.form) }
            }
        }
    }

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

    override val lemmaCount: Int get() = lemmas.size
    override fun exact(key: String): List<NetHit>? = exactHits[key]
    override fun folded(key: String): List<NetHit>? = foldedHits?.get(key)
    override fun lemmasWithKey(key: String): List<NetLemma> = lemmas.filter { it.key == key }
    override fun lemmaById(id: String): NetLemma? = byId[id]
    override fun formsOf(lemma: NetLemma): List<NetForm> = lemma.forms
    override fun rankOf(lemma: NetLemma): Int = rankById[lemma.id] ?: 0
    override fun byFrequency(): List<LemmaEntry> = ranked.mapIndexed { at, lemma ->
        LemmaEntry(lemma.id, lemma.word, lemma.pos, lemma.spelling, lemma.count, at + 1, emptyList())
    }
    override fun reading(key: String): String? = readings[key]
    override fun isName(key: String): Boolean = key in names
    override val dictionary: SegmentDictionary? by lazy {
        if (!rules.unspaced) return@lazy null
        MemorySegmentDictionary(
            lemmas.asSequence().flatMap { lemma ->
                sequenceOf(lemma.key to lemma.count) + lemma.forms.asSequence().map { wordKey(it.form, rules) to lemma.count }
            } + (readings.keys + words).asSequence().map { it to (counts[it] ?: 0) } + counts.asSequence().map { it.key to it.value },
        )
    }
}

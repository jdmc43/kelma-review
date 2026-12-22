package tech.kelma.app.words

/** A candidate of a resolved word, and whether it is one of the learner's lemmas. */
internal data class WordCandidate(
    val id: String,
    val lemma: String,
    val pos: String,
    val tags: List<String>,
    val confidence: Double,
    val spelling: String?,
    val theirs: Boolean,
)

/** A word of a text with its lemma (the learner's candidate, else the most likely), state and dot. */
internal data class ResolvedWord(
    val line: Int,
    val text: String,
    val start: Int,
    val end: Int,
    val lemma: String?,
    val state: WordStage?,
    val sure: Double?,
    val dot: Boolean,
    val name: Boolean,
    val candidates: List<WordCandidate>,
)

/**
 * A net with the learner's corrections (a form added to or removed from a lemma) and their own lemmas on top
 * (withLearner): their words are found by their headwords and forms, ahead of the lexicon's.
 */
internal class LearnerNet(private val net: WordNet, forms: List<WordFormCorrection>, userLemmas: List<UserLemma>) : WordNet by net {
    private val added = LinkedHashMap<String, MutableList<String>>()
    private val removed = LinkedHashMap<String, MutableList<String>>()
    private val own = userLemmas.associateBy { it.lemma }

    init {
        forms.forEach { correction ->
            val map = if (correction.action == "remove") removed else added
            map.getOrPut(net.keyOf(correction.form)) { mutableListOf() } += correction.lemma
        }
        // (A grammar point's title is no word: "Plural".)
        userLemmas.filterNot { isGrammarLemma(it.lemma) }.forEach { lemma ->
            added.getOrPut(net.keyOf(lemma.headword)) { mutableListOf() } += lemma.lemma
            lemma.forms.forEach { form -> added.getOrPut(net.keyOf(form)) { mutableListOf() } += lemma.lemma }
        }
    }

    override fun lookup(word: String): List<LemmaHit> {
        val key = net.keyOf(word)
        val gone = removed[key].orEmpty().toSet()
        val hits = net.lookup(word).filter { it.id !in gone }.toMutableList()
        for (id in added[key].orEmpty()) {
            if (hits.any { it.id == id }) continue
            val entry = own[id]
            val known = net.lemma(id)
            hits.add(
                0,
                LemmaHit(
                    id = id,
                    lemma = entry?.headword ?: known?.lemma ?: id,
                    pos = entry?.pos ?: known?.pos.orEmpty(),
                    count = known?.count ?: 0,
                    self = false,
                    tags = emptyList(),
                    via = "yours",
                    from = net.language,
                    confidence = 1.0,
                ),
            )
        }
        return hits
    }

    /** A lemma: the lexicon's, else the learner's own (rank 0: not in the lexicon). */
    override fun lemma(id: String): LemmaEntry? = net.lemma(id) ?: own[id]?.let { lemma ->
        LemmaEntry(lemma.lemma, lemma.headword, lemma.pos, lemma.headword, 0, 0, lemma.forms.map { LemmaForm(it, emptyList()) })
    }

    override fun lemmaOf(word: String): String = lookup(word).firstOrNull()?.lemma.orEmpty()
}

/** The words of lines of text with their lemma, state, how sure, and new-lemma dot (@kelma/words' resolve). */
internal fun resolveWords(lines: List<String>, net: WordNet, states: Map<String, LemmaState>): List<ResolvedWord> {
    val seen = HashMap<String, ResolvedWord>()
    val out = mutableListOf<ResolvedWord>()
    lines.forEachIndexed { index, line ->
        net.words(line).forEach { word ->
            val resolved = seen.getOrPut(word.text) { resolveOne(word.text, net, states) }
            out += resolved.copy(line = index, start = word.start, end = word.end)
        }
    }
    return out
}

private fun resolveOne(text: String, net: WordNet, states: Map<String, LemmaState>): ResolvedWord {
    val candidates = net.lookup(text)
    val theirs = candidates.filter { it.id in states }.maxByOrNull { it.confidence }
    val name = net.isName(text)
    return ResolvedWord(
        line = 0,
        text = text,
        start = 0,
        end = 0,
        lemma = theirs?.id ?: candidates.firstOrNull()?.id,
        state = theirs?.let { states[it.id]?.state },
        sure = theirs?.confidence ?: candidates.firstOrNull()?.confidence,
        dot = theirs == null && !name,
        name = name,
        candidates = candidates.map { hit ->
            WordCandidate(hit.id, hit.lemma, hit.pos, hit.tags, hit.confidence, hit.lemmaSpelling, hit.id in states)
        },
    )
}

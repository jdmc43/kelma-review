package tech.kelma.app.words

/** One of the learner's lemmas in the Words view. */
internal data class WordRow(
    val id: String,
    val headword: String,
    val pos: String,
    val meaning: String,
    /** Null: not one of the learner's words yet (opened from Next to learn or a search). */
    val stage: WordStage?,
    val from: StateSource?,
    val cards: Int,
    /** 1 = the language's most frequent word; 0 = not in the lexicon (the learner's own word). */
    val rank: Int,
    val marked: Boolean,
    val notes: List<String>,
    val changedAt: Long,
)

internal enum class WordFilter(val label: String) {
    All("All lemmas"),
    Stable("Stable"),
    Memorizing("Memorizing"),
    InReview("In Review"),
    Unreviewed("Unreviewed"),
    Marked("Marked by you"),
    Ignored("Ignored"),
    WithoutCard("Without a card"),
}

internal enum class WordSort(val label: String) {
    Common("Most common first"),
    Recent("Recently changed"),
    Stage("By stage"),
    Alphabetical("A–Z"),
}

/**
 * How much of a language's everyday speech the learner's words make up, from the lexicon's subtitle frequencies:
 * [percent] now, and how many of the most common words they don't have would make it [nextPercent].
 */
internal data class WordCoverage(val percent: Int, val nextPercent: Int, val wordsToNext: Int, val share: Double = percent / 100.0) {
    /** "89%", or with one decimal under 10% ("0.4%": a beginner's first words count). */
    val label: String
        get() = if (share * 100 >= 10) "$percent%" else "${(kotlin.math.floor(share * 1000) / 10)}%".replace(".0%", "%")
}

internal data class WordsOverview(
    val language: String,
    val rows: List<WordRow>,
    val coverage: WordCoverage?,
    val nextToLearn: List<LemmaEntry>,
) {
    val byId: Map<String, WordRow> = rows.associateBy { it.id }

    fun count(filter: WordFilter): Int = rows.count { it.matches(filter) }

    fun stageCount(stage: WordStage): Int = rows.count { it.stage == stage }
}

/** Ignored words count as known: the learner set them aside as words they have (kelma.tech's comprehension). */
private val KnownStages = setOf(WordStage.Memorizing, WordStage.Stable, WordStage.Ignored)

internal fun WordRow.matches(filter: WordFilter): Boolean = when (filter) {
    WordFilter.All -> stage != WordStage.Ignored
    WordFilter.Stable -> stage == WordStage.Stable
    WordFilter.Memorizing -> stage == WordStage.Memorizing
    WordFilter.InReview -> stage == WordStage.InReview
    WordFilter.Unreviewed -> stage == WordStage.Unreviewed
    WordFilter.Marked -> marked && stage != WordStage.Ignored
    WordFilter.Ignored -> stage == WordStage.Ignored
    WordFilter.WithoutCard -> cards == 0 && stage != WordStage.Ignored
}

/**
 * The learner's words in a language, from their data (with this device's cards) and the lexicon: every lemma with
 * a state, its headword, meaning, stage and rank; coverage; and the most common words they don't have yet.
 */
internal fun wordsOverview(language: String, net: WordNet, data: WordData, nextCount: Int = 8): WordsOverview {
    val states = lemmaStates(data).filterKeys { !isGrammarLemma(it) }
    val learner = LearnerNet(net, data.forms, data.userLemmas)
    val meanings = data.meanings.associate { it.lemma to it.meaning }
    val marks = data.marks.associateBy { it.lemma }
    val linkedAt = data.links.groupBy { it.lemma }.mapValues { (_, links) -> links.maxOf { it.at } }
    val rows = states.map { (id, state) ->
        val entry = learner.lemma(id)
        WordRow(
            id = id,
            headword = entry?.spelling ?: id.substringAfterLast(':'),
            pos = entry?.pos.orEmpty(),
            meaning = meanings[id].orEmpty(),
            stage = state.state,
            from = state.from,
            cards = state.cards,
            rank = entry?.rank ?: 0,
            marked = marks[id] != null,
            notes = state.notes,
            changedAt = maxOf(marks[id]?.at ?: 0, linkedAt[id] ?: 0, state.lastReview ?: 0),
        )
    }
    return WordsOverview(language, rows, coverage(net, states), nextToLearn(net, states, nextCount))
}

private fun coverage(net: WordNet, states: Map<String, LemmaState>): WordCoverage? {
    val lemmas = net.byFrequency()
    val total = lemmas.sumOf { it.count.toLong() }
    if (total <= 0) return null
    val known = lemmas.filter { states[it.id]?.state in KnownStages }.sumOf { it.count.toLong() }
    val percent = (known * 100 / total).toInt()
    val share = known.toDouble() / total
    if (percent >= 99) return WordCoverage(percent, percent, 0, share)
    val target = (percent + 1) * total / 100
    var reached = known
    var words = 0
    for (lemma in lemmas) {
        if (reached >= target) break
        if (states[lemma.id]?.state in KnownStages) continue
        reached += lemma.count
        words++
    }
    return WordCoverage(percent, percent + 1, words, share)
}

private fun nextToLearn(net: WordNet, states: Map<String, LemmaState>, count: Int): List<LemmaEntry> =
    net.byFrequency().asSequence().filter { it.id !in states && !net.isName(it.lemma) }.take(count).toList()

/**
 * The rows a filter, a search and a sort show. A search finds a word by any form ("Häusern" finds Haus; plain
 * شرب finds شْرَب), by the start of its headword or meaning, and in a language written in another script by its
 * romanization ([romanOf]: "kitab" finds كِتَاب).
 */
internal fun WordsOverview.visible(
    filter: WordFilter,
    sort: WordSort,
    query: String,
    net: WordNet,
    romanOf: ((WordRow) -> String?)? = null,
): List<WordRow> {
    val text = query.trim()
    val found = if (text.isEmpty()) null else net.lookup(text).map { it.id }.toSet()
    val key = net.keyOf(text)
    val folded = foldRoman(text)
    val byRoman = { row: WordRow ->
        val roman = romanOf?.invoke(row)?.let(::foldRoman)
        roman != null && folded.isNotEmpty() && (roman.startsWith(folded) || (folded.length >= 3 && folded in roman))
    }
    val shown = rows.filter { row ->
        val inFilter = if (text.isEmpty()) row.matches(filter) else filter == WordFilter.All || row.matches(filter)
        inFilter && (
            found == null || row.id in found || net.keyOf(row.headword).startsWith(key) ||
                row.meaning.lowercase().contains(text.lowercase()) || byRoman(row)
            )
    }
    return when (sort) {
        WordSort.Common -> shown.sortedWith(compareBy<WordRow> { if (it.rank == 0) Int.MAX_VALUE else it.rank }.thenBy { it.headword })
        WordSort.Recent -> shown.sortedByDescending { it.changedAt }
        WordSort.Stage -> shown.sortedWith(compareByDescending<WordRow> { it.stage?.ordinal ?: -1 }.thenBy { it.rank })
        WordSort.Alphabetical -> shown.sortedBy { net.keyOf(it.headword) }
    }
}

package tech.kelma.app.words

/** A learning path's three decks, under the language's own. */
internal enum class PathDeck(val title: String) {
    Grammar("Grammar"),
    Vocabulary("Vocabulary"),
    Sentences("Sentences"),
}

/** Cards added without asking; more are the learner's choice (@kelma/words' PATH_ADDS). */
internal const val PathAdds = 5

/** Texts a grammar point must be in, among cards the learner knows, to count as known. */
internal const val KnownInTexts = 3

/** The word id a grammar point is kept under: one of the learner's own words (pos: grammar). */
internal fun grammarLemma(id: String): String = "user:$id"

/** Whether a word id is a grammar point's: not a word to list or count. */
internal fun isGrammarLemma(id: String): Boolean = id.startsWith("user:") && ":g:" in id

/** The note a course's card always gets, on every device: added twice, it is one card. */
internal fun courseGuid(id: String): String = "kelma:$id"

/** A card to learn first: a grammar point's, or a word's ([back] "" when the course has no meaning for it). */
internal data class PathCard(
    val id: String,
    val guid: String,
    val deck: PathDeck,
    val title: String,
    val front: String,
    val back: String,
    val roman: String = "",
) {
    /** The word this card teaches, as KelmaSync links it. */
    val lemma: String get() = if (deck == PathDeck.Grammar) grammarLemma(id) else id
}

/**
 * What a new card needs: the [deck] it belongs in, its lemmas and grammar points, the cards to [add] first (the most basic
 * first), and every note to be learned before it ([needs], those of [add] included).
 */
internal data class PathPlan(
    val deck: PathDeck,
    val lemmas: List<String>,
    val grammar: List<String>,
    val add: List<PathCard>,
    val needs: List<String>,
) {
    val asks: Boolean get() = add.size > PathAdds
}

/** What a learner has in a language: their words' states, and the note of a card that teaches each. */
internal class PathLearner(val states: Map<String, WordStage>, val notes: Map<String, String>)

private val ArticleParts = setOf("article", "det")
private val SentenceEnd = Regex("[.!?。！？؟]\\s*$")

/** One word (with its article, das Haus) makes a word card, more a sentence. */
internal fun pathDeckOf(text: String, net: WordNet): PathDeck {
    val words = net.words(text)
    if (words.size <= 1) return PathDeck.Vocabulary
    if (words.size > 2) return PathDeck.Sentences
    val article = net.lookup(words[0].text).firstOrNull()?.pos?.split(' ').orEmpty().any { it in ArticleParts }
    return if (article && !SentenceEnd.containsMatchIn(text)) PathDeck.Vocabulary else PathDeck.Sentences
}

/** Plans a card for [text] (@kelma/words' planCard, checked against the same cases). */
internal fun planCard(
    text: String,
    net: WordNet,
    course: Course,
    learner: PathLearner,
    deck: PathDeck = pathDeckOf(text, net),
): PathPlan {
    val points = course.grammarOf(text, net)
    val taught = points.flatMap(GrammarFound::taught).toSet()
    val lemmas = mutableListOf<LemmaHit>()
    net.words(text).forEachIndexed { at, word ->
        if (at in taught && deck == PathDeck.Sentences) return@forEachIndexed
        // The learner's own candidate when they have one (a word that can be several), else the likeliest.
        val hit = net.lookup(word.text).firstOrNull { it.id in learner.states } ?: likeliest(word.text, net)
        if (hit == null || (net.isName(word.text) && hit.id !in learner.states) || lemmas.any { it.id == hit.id }) return@forEachIndexed
        lemmas += hit
    }
    val add = mutableListOf<PathCard>()
    val needs = mutableListOf<String>()
    fun need(stateId: String, make: () -> PathCard) {
        val state = learner.states[stateId]
        // Known without a card, or by one learned for good: nothing to learn first.
        if (state == WordStage.Stable || state == WordStage.Ignored) return
        val note = learner.notes[stateId]
        if (note != null) needs += note else if (state == null) add += make()
    }
    points.forEach { found ->
        val point = checkNotNull(course.point(found.id))
        need(grammarLemma(point.id)) {
            PathCard(point.id, courseGuid(point.id), PathDeck.Grammar, point.title, point.front, point.back)
        }
    }
    // A word card teaches its word itself.
    if (deck == PathDeck.Sentences) {
        lemmas.sortedByDescending(LemmaHit::count).forEach { hit -> need(hit.id) { wordCard(hit.id, hit.lemma, net, course) } }
    }
    return PathPlan(deck, lemmas.map(LemmaHit::id), points.map(GrammarFound::id), add, (add.map(PathCard::guid) + needs).distinct())
}

private fun wordCard(id: String, lemma: String, net: WordNet, course: Course): PathCard {
    val front = net.lemma(id)?.spelling?.ifEmpty { null } ?: lemma
    val roman = if (front.any { it in 'a'..'z' || it in 'A'..'Z' }) "" else net.romanOf(front) ?: romanize(front, course.language)
    return PathCard(id, courseGuid(id), PathDeck.Vocabulary, front, front, course.meaning(id), roman.orEmpty())
}

/** The cards a course sentence still needs, for a learner who adds it from the course. */
internal data class ReadySentence(val sentence: CourseSentence, val missing: List<String>)

/** The course's sentences a learner is ready for, easiest first: at most [fresh] new words or points each. */
internal fun readySentences(
    course: Course,
    learner: PathLearner,
    had: Set<Long> = emptySet(),
    fresh: Int = 1,
    limit: Int = 20,
): List<ReadySentence> = course.sentences.asSequence()
    .filter { it.id !in had }
    .map { sentence ->
        ReadySentence(
            sentence,
            sentence.lemmas.filter { it !in learner.states } + sentence.grammar.filter { grammarLemma(it) !in learner.states },
        )
    }
    .filter { it.missing.size <= fresh }
    .take(limit)
    .toList()

/**
 * The course's sentence to add next, or null (path.mjs nextSentence): the most basic one that brings something new, but not
 * too much (more for someone starting out); when there is none, the one with the least missing.
 */
internal fun nextSentence(course: Course, learner: PathLearner, had: Set<Long>): ReadySentence? {
    val most = if (learner.states.size < 40) 4 else if (learner.states.size < 300) 2 else 1
    val open = readySentences(course, learner, had, fresh = Int.MAX_VALUE, limit = Int.MAX_VALUE)
    return open.firstOrNull { it.missing.size in 1..most } ?: open.minByOrNull { it.missing.size }
}

/** The grammar points a learner already knows, from the texts of cards they know (someone who starts with a full deck). */
internal fun knownGrammar(texts: Collection<String>, net: WordNet, course: Course): List<String> {
    val seen = HashMap<String, Int>()
    texts.toSet().forEach { text ->
        course.grammarOf(text, net).filter(GrammarFound::sure).forEach { seen[it.id] = (seen[it.id] ?: 0) + 1 }
    }
    return course.grammar.map(GrammarPoint::id).filter { (seen[it] ?: 0) >= KnownInTexts }
}

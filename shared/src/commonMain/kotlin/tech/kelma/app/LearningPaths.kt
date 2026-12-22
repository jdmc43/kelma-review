package tech.kelma.app

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import tech.kelma.app.words.Course
import tech.kelma.app.words.CourseSentence
import tech.kelma.app.words.PathCard
import tech.kelma.app.words.PathCourses
import tech.kelma.app.words.PathDeck
import tech.kelma.app.words.PathLearner
import tech.kelma.app.words.PathPlan
import tech.kelma.app.words.WordLexicon
import tech.kelma.app.words.WordNet
import tech.kelma.app.words.WordOperation
import tech.kelma.app.words.WordStage
import tech.kelma.app.words.courseGuid
import tech.kelma.app.words.grammarLemma
import tech.kelma.app.words.knownGrammar
import tech.kelma.app.words.lemmaStates
import tech.kelma.app.words.lexiconLanguage
import tech.kelma.app.words.nextSentence
import tech.kelma.app.words.noteFieldText
import tech.kelma.app.words.planCard
import tech.kelma.app.words.wordCards

/** A language's learning path: its Grammar, Vocabulary and Sentences decks under [root]. */
internal data class PathDecks(val language: String, val root: String) {
    fun deck(kind: PathDeck): String = "$root::${kind.title}"
    fun holds(deckName: String): Boolean = deckName.isDeckOrDescendantOf(root)
}

/** What a card added to a path did, enough to take it all back. */
internal data class PathAdded(
    val deckName: String,
    val cards: Int,
    /** The cards added to be learned first. */
    val first: List<PathCard>,
    private val change: PathChange,
) {
    val undo: PathChange get() = change
}

internal data class PathChange(
    val noteGuids: List<String> = emptyList(),
    val links: List<CardLink> = emptyList(),
    val words: List<WordOperation> = emptyList(),
) {
    operator fun plus(other: PathChange) =
        PathChange(noteGuids + other.noteGuids, links + other.links, words + other.words)
}

/** Where a learner is on a path: grammar points known (or being learned) of how many. */
internal data class PathProgress(val known: Int, val learning: Int, val total: Int)

private const val PathPreference = "path."
private const val PathTag = "kelma-path"

/** Share of a field's words the lexicon must know for the field to be the language's. */
private const val FieldInLanguage = 0.6

/**
 * Learning paths: a language's Grammar, Vocabulary and Sentences decks, where a card brings the grammar and the words it
 * needs that the learner hasn't, to be learned first ([planCard]). Which languages have a path, and the deck it is
 * under, is an account preference (`path.<code>`), so it is the same on every device. Decks someone already has stay as
 * they are: only a deck set up as a path, and those under it, work this way.
 */
internal class LearningPaths(
    private val store: PersistentCollectionStore,
    private val lexicon: WordLexicon,
    private val courses: PathCourses,
    /** The downloaded collection, and this device's schedules. */
    private val collection: () -> SyncedCollection,
    private val schedules: () -> Map<Long, LocalCardSchedule>,
    /** Cards were added or taken back: the screens read the collection again. */
    private val changed: suspend () -> Unit = {},
    private val now: () -> Long = ::currentEpochMillis,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    /** The collection as it is now, this device's own cards included. */
    private fun shown(): SyncedCollection = collection().withLocalContent(store.loadLocalContent())

    fun all(): List<PathDecks> = store.preferences.load().let { preferences ->
        preferences.entries.keys.filter { it.startsWith(PathPreference) }.mapNotNull { key ->
            preferences.string(key)?.takeIf(String::isNotBlank)?.let { PathDecks(key.removePrefix(PathPreference), it) }
        }.filter { lexiconLanguage(it.language) != null }
    }

    fun of(deckName: String): PathDecks? = all().filter { it.holds(deckName) }.maxByOrNull { it.root.length }
    fun ofLanguage(language: String): PathDecks? = all().firstOrNull { it.language == language }

    /** Whether a card can be planned without waiting for a download. */
    fun ready(language: String): Boolean = lexicon.cached(language) && courses.cached(language)

    private class Loaded(val net: WordNet, val course: Course, val learner: PathLearner)

    private suspend fun load(language: String): Loaded {
        val net = lexicon.net(language)
        return Loaded(net, courses.course(language), learner(language))
    }

    private fun learner(language: String): PathLearner {
        val shown = shown()
        val data = store.words.effective(language)
        val states = lemmaStates(data.copy(cards = wordCards(shown, schedules(), data.links.map { it.note }.toSet())))
        return PathLearner(
            states.mapValues { it.value.state },
            states.mapNotNull { (id, state) -> state.notes.firstOrNull { it in shown.notes }?.let { id to it } }.toMap(),
        )
    }

    /**
     * Starts a path under [root] (a new deck, or one the learner has): makes its decks, and takes the grammar their known
     * cards already use as known. Returns how many points that was.
     */
    suspend fun start(language: String, root: String): Int = withContext(worker) {
        val loaded = load(language)
        val decks = PathDecks(language, normalizeDeckName(root))
        PathDeck.entries.forEach { store.createLocalDeck(decks.deck(it), now()) }
        store.preferences.set(mapOf(PathPreference + language to JsonPrimitive(decks.root)), now())
        if (language !in store.words.addedLanguages()) store.words.addLanguage(language, now())
        val known = knownGrammar(knownTexts(language, decks), loaded.net, loaded.course)
            .filter { grammarLemma(it) !in loaded.learner.states }
        record(known.flatMap { id ->
            listOf(
                pointWord(language, checkNotNull(loaded.course.point(id)).title, id),
                WordOperation(randomUuidString(), "mark", language, grammarLemma(id), state = WordStage.Stable.id, at = now()),
            )
        })
        changed()
        known.size
    }

    /** The path stops filing cards; its decks and cards stay. */
    suspend fun stop(language: String) = withContext(worker) {
        store.preferences.set(mapOf(PathPreference + language to JsonNull), now())
        Unit
    }

    /** Texts in the language on cards the learner knows: those linked to its words, and the path's own decks'. */
    private fun knownTexts(language: String, decks: PathDecks): Set<String> {
        val shown = shown()
        val linked = store.words.effective(language).links.mapTo(mutableSetOf()) { it.note }
        val known = shown.cards.values.filter { card ->
            (card.noteGuid in linked || decks.holds(card.deckName)) && (schedules()[card.cardId]?.scheduledDays ?: 0) > 0
        }
        return known.mapNotNull { shown.notes[it.noteGuid] }.flatMap { note -> note.fields.take(3).map(::noteFieldText) }
            .filter(String::isNotBlank).toSet()
    }

    /**
     * What a note added to a path's deck needs, or null when its deck is in no path, the language's data isn't here yet, or
     * none of its first fields is in the language.
     */
    suspend fun plan(draft: NewNoteDraft): Pair<PathDecks, PathPlan>? = withContext(worker) {
        val decks = of(draft.deckName)?.takeIf { ready(it.language) } ?: return@withContext null
        val loaded = load(decks.language)
        val text = draft.fields.take(3).map(::noteFieldText).firstInLanguage(loaded.net) ?: return@withContext null
        decks to planCard(text, loaded.net, loaded.course, loaded.learner)
    }

    /** The field with the most words the lexicon knows, if they are most of its words (the first, of equals). */
    private fun List<String>.firstInLanguage(net: WordNet): String? = filter(String::isNotBlank).map { text ->
        val words = net.words(text)
        text to if (words.isEmpty()) 0.0 else words.count { net.lookup(it.text).isNotEmpty() || net.isName(it.text) }.toDouble() / words.size
    }.maxByOrNull { it.second }?.takeIf { it.second >= FieldInLanguage }?.first

    /** Adds the note to its path deck, with [take] of the plan's cards to learn first. */
    suspend fun add(draft: NewNoteDraft, decks: PathDecks, plan: PathPlan, take: List<PathCard>): PathAdded = withContext(worker) {
        write(decks, draft.copy(deckName = decks.deck(plan.deck)), null, plan, take).also { changed() }
    }

    /** Takes back everything [add] or [addSentences] did. */
    suspend fun undo(change: PathChange) = withContext(worker) {
        store.setCardLinks(change.links, linked = false, nowMillis = now())
        val kept = shown().notes
        store.deleteNotes(change.noteGuids.filter { it in kept }, now())
        record(change.words.map { op ->
            when (op.op) {
                "link" -> op.copy(id = randomUuidString(), op = "unlink", how = null, at = now())
                "setMeaning" -> op.copy(id = randomUuidString(), op = "clearMeaning", meaning = null, source = null)
                else -> op.copy(id = randomUuidString(), op = "removeLemma", headword = null, pos = null)
            }
        })
        changed()
    }

    /** Adds [count] of the course's sentences the learner is readiest for, each with what it needs. */
    suspend fun addSentences(language: String, count: Int): PathAdded? = withContext(worker) {
        val decks = ofLanguage(language) ?: return@withContext null
        val loaded = load(language)
        val states = loaded.learner.states.toMutableMap()
        val notes = loaded.learner.notes.toMutableMap()
        val had = shown().notes.keys.mapNotNullTo(mutableSetOf()) { sentenceIdOf(it, language) }
        val added = mutableListOf<PathAdded>()
        repeat(count) {
            val learner = PathLearner(states, notes)
            val next = nextSentence(loaded.course, learner, had) ?: return@repeat
            had += next.sentence.id
            val plan = planCard(next.sentence.text, loaded.net, loaded.course, learner, PathDeck.Sentences)
            val done = write(decks, next.sentence.draft(decks), courseGuid("$language:s:${next.sentence.id}"), plan, plan.add)
            done.first.forEach {
                states[it.lemma] = WordStage.Unreviewed
                notes[it.lemma] = it.guid
            }
            added += done
        }
        if (added.isEmpty()) return@withContext null
        changed()
        PathAdded(decks.deck(PathDeck.Sentences), added.size, added.flatMap(PathAdded::first), added.map(PathAdded::undo).reduce(PathChange::plus))
    }

    suspend fun progress(language: String): PathProgress = withContext(worker) {
        val states = learner(language).states
        val points = courses.course(language).grammar.map { states[grammarLemma(it.id)] }
        val known = points.count { it == WordStage.Memorizing || it == WordStage.Stable || it == WordStage.Ignored }
        PathProgress(known, points.count { it != null } - known, points.size)
    }

    /** Writes the note, the cards it needs first, the links between them, and the words they teach. */
    private fun write(decks: PathDecks, draft: NewNoteDraft, guid: String?, plan: PathPlan, take: List<PathCard>): PathAdded {
        val before = shown().notes.keys
        // (A word the course has no meaning for makes no card: its other side would be empty.)
        val first = take.filter { it.back.isNotBlank() && it.guid !in before }
        val guids = (first.map(PathCard::guid) + listOfNotNull(guid)).iterator()
        val created = store.contentEditor.addNotes(first.map { it.draft(decks) } + draft, madeFrom(first.size + 1)) {
            if (guids.hasNext()) guids.next() else "local-${randomUuidString()}"
        }
        val note = created.last()
        val have = before + first.map(PathCard::guid)
        val links = plan.needs.filter { it in have }.flatMap { need ->
            note.cardOrds.map { ord -> CardLink(CardKey(need, 0), CardKey(note.noteGuid, ord), untilLearned = true) }
        }
        store.setCardLinks(links, linked = true, nowMillis = now())
        val words = first.flatMap { card ->
            listOf(
                if (card.deck == PathDeck.Grammar) {
                    pointWord(decks.language, card.title, card.id)
                } else {
                    WordOperation(randomUuidString(), "setMeaning", decks.language, card.id, meaning = card.back, source = "kelma")
                },
                teaches(decks.language, card.lemma, card.guid),
            )
        } + listOfNotNull(
            // A word card teaches its word; a sentence only uses its words.
            plan.lemmas.firstOrNull()?.takeIf { plan.deck == PathDeck.Vocabulary }?.let { teaches(decks.language, it, note.noteGuid) },
        )
        record(words)
        return PathAdded(draft.deckName, note.cardIds.size, first, PathChange(created.map(CreatedNote::noteGuid), links, words))
    }

    private var lastMade = 0L

    /** When the next [count] cards are made: after those before them, so a path is learned in its order. */
    private fun madeFrom(count: Int): Long = maxOf(now(), lastMade + 1).also { lastMade = it + count - 1 }

    private fun pointWord(language: String, title: String, id: String) =
        WordOperation(randomUuidString(), "addLemma", language, grammarLemma(id), headword = title, pos = "grammar")

    private fun teaches(language: String, lemma: String, note: String) =
        WordOperation(randomUuidString(), "link", language, lemma, note = note, how = "auto", at = now())

    private fun record(operations: List<WordOperation>) {
        if (operations.isEmpty()) return
        store.words.record(operations, now())
        store.wordsChanged()
    }
}

private fun PathCard.draft(decks: PathDecks) = NewNoteDraft(
    NotetypeCatalog.BasicId, decks.deck(deck),
    listOf(if (roman.isBlank()) front else "$front<br><small>$roman</small>", back), listOf(PathTag),
)

private fun CourseSentence.draft(decks: PathDecks) = NewNoteDraft(
    NotetypeCatalog.BasicId, decks.deck(PathDeck.Sentences),
    listOf(if (roman.isBlank()) text else "$text<br><small>$roman</small>", english), listOf(PathTag),
)

private fun sentenceIdOf(guid: String, language: String): Long? =
    guid.substringAfter(courseGuid("$language:s:"), "").toLongOrNull()

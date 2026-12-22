package tech.kelma.app

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.waitUntilExactlyOneExists
import androidx.compose.ui.unit.dp
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import tech.kelma.app.words.LexiconVersion
import tech.kelma.app.words.PathCourses
import tech.kelma.app.words.PathDeck
import tech.kelma.app.words.WordLexicon
import tech.kelma.app.words.WordStage
import tech.kelma.app.words.grammarLemma
import tech.kelma.app.words.lemmaStates
import tech.kelma.db.KelmaDatabase
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A learning path over a real store, with the German and Darija cuts of the shared course cases. */
class LearningPathsTest {
    private val cases = Json.parseToJsonElement(checkNotNull(javaClass.getResource("/words/course.json")).readText()).jsonObject
    private fun gzip(json: JsonObject) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write("$json".encodeToByteArray()) } }.toByteArray()

    private val files = buildMap {
        cases.getValue("nets").jsonObject.forEach { (code, net) -> put("lexicon-$LexiconVersion-$code.json.gz", gzip(net.jsonObject)) }
        cases.getValue("courses").jsonObject.forEach { (code, course) -> put("lexicon-$LexiconVersion-$code.course.json.gz", gzip(course.jsonObject)) }
    }

    private class Setup(val store: PersistentCollectionStore, val paths: LearningPaths) {
        fun content() = SyncedCollection().withLocalContent(store.loadLocalContent())
        fun decks() = content().cards.values.groupBy({ it.deckName }, { content().notes.getValue(it.noteGuid).fields.first() })
    }

    private fun withPaths(block: suspend Setup.() -> Unit) = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        var millis = 1_800_000_000_000L
        val offline: suspend (String) -> ByteArray = { error("no download: $it") }
        val paths = LearningPaths(
            store, WordLexicon({ files[it] }, { _, _ -> }, offline), PathCourses({ files[it] }, { _, _ -> }, offline),
            { SyncedCollection() }, { store.loadLocalReviews().schedules }, now = { millis++ }, worker = Dispatchers.Unconfined,
        )
        try {
            Setup(store, paths).block()
        } finally {
            driver.close()
        }
    }

    private fun note(deck: String, front: String, back: String) = NewNoteDraft(NotetypeCatalog.BasicId, deck, listOf(front, back))

    @Test
    fun aSentenceBringsItsGrammarAndWordsAndWaitsForThem() = withPaths {
        paths.start("de", "German")
        assertEquals(setOf("German", "German::Grammar", "German::Vocabulary", "German::Sentences"), content().deckNames)
        val draft = note("German", "Sie sieht den Mann.", "She sees the man.")
        val (decks, plan) = assertNotNull(paths.plan(draft))
        assertEquals(PathDeck.Sentences, plan.deck)
        val added = paths.add(draft, decks, plan, plan.add)
        val shown = content()
        val sentence = shown.cards.values.single { it.deckName == "German::Sentences" }
        assertEquals(plan.add.filter { it.back.isNotBlank() }.size + 1, shown.cards.size)
        assertTrue(shown.cards.values.any { it.noteGuid == "kelma:de:g:accusative" && it.deckName == "German::Grammar" })
        assertTrue(shown.cards.values.any { it.noteGuid == "kelma:de:Mann" && it.deckName == "German::Vocabulary" })
        // The sentence waits for each of them, only until it is learned.
        val links = store.loadLocalContent().cardLinks
        assertEquals(added.first.map { it.guid }.toSet(), links.map { it.prerequisite.noteGuid }.toSet())
        assertTrue(links.all { it.untilLearned && it.dependent.noteGuid == sentence.noteGuid })
        val waiting = CardPrerequisites(shown, links, emptyMap(), emptyMap()).waitingCardIds
        assertEquals(setOf(sentence.cardId), waiting)
        assertTrue(added.words().startsWith("Added to Sentences, after ${added.first.size} to learn first: "), added.words())

        assertEquals("man", store.words.effective("de").meanings.single { it.lemma == "de:Mann" }.meaning.substringBefore(','), "shown in Lemmas")

        // Again: everything it needs has a card, so only itself is added, and waits too.
        val second = note("German::Vocabulary", "Er sieht den Mann.", "He sees the man.")
        val (_, again) = assertNotNull(paths.plan(second))
        assertTrue(again.add.none { it.id == "de:Mann" || it.id == "de:g:accusative" })
        assertTrue("kelma:de:Mann" in again.needs)

        paths.undo(added.undo)
        assertTrue(content().cards.isEmpty() && store.loadLocalContent().cardLinks.isEmpty())
        assertTrue(store.words.effective("de").let { lemmaStates(it).isEmpty() && it.links.isEmpty() && it.meanings.isEmpty() && it.userLemmas.isEmpty() })
        assertTrue(assertNotNull(paths.plan(second)).second.add.any { it.id == "de:Mann" }, "undone, it is needed again")
    }

    @Test
    fun darijaInLatinLettersIsAWordWithItsGrammar() = withPaths {
        paths.start("ary", "Darija")
        val draft = note("Darija", "you go out", "katkhrj")
        val (decks, plan) = assertNotNull(paths.plan(draft), "the back is the Darija side")
        assertEquals(PathDeck.Vocabulary, plan.deck)
        assertEquals(listOf("ary:g:present-3fsg"), plan.add.map { it.id })
        paths.add(draft, decks, plan, plan.add)
        assertEquals(listOf("you go out"), decks()["Darija::Vocabulary"])
        assertEquals(WordStage.Unreviewed, lemmaStates(store.words.effective("ary").copy(
            cards = tech.kelma.app.words.wordCards(content(), emptyMap(), content().notes.keys),
        ))[plan.lemmas.single()]?.state, "its card teaches the word")
    }

    @Test
    fun onlyAPathsOwnDecksWorkThisWay() = withPaths {
        store.createLocalDeck("Chemistry")
        paths.start("de", "German")
        assertNull(paths.plan(note("Chemistry", "Sie sieht den Mann.", "x")))
        assertNull(paths.plan(note("Germanic history", "Sie sieht den Mann.", "x")))
        assertNull(paths.plan(note("German", "What is a covalent bond?", "Shared electrons")), "no field is German")
        assertNotNull(paths.plan(note("German::Sentences", "Sie sieht den Mann.", "x")))
        paths.stop("de")
        assertNull(paths.plan(note("German", "Sie sieht den Mann.", "x")))
        assertTrue("German::Grammar" in content().deckNames, "its decks stay")
    }

    @Test
    fun sentencesFromTheCourseComeWithWhatTheyNeed() = withPaths {
        paths.start("de", "German")
        val added = assertNotNull(paths.addSentences("de", 3))
        assertEquals(3, added.cards)
        assertEquals(3, content().cards.values.count { it.deckName == "German::Sentences" })
        assertEquals(added.first.size, added.first.distinctBy { it.guid }.size, "a word two sentences share is added once")
        val order = content().cards.values.sortedBy { it.newPosition() }.map { it.noteGuid }
        assertEquals(added.first.map { it.guid }, order.filter { guid -> added.first.any { it.guid == guid } }, "learned in the order they were added")
        val progress = paths.progress("de")
        assertEquals(added.first.count { it.deck == PathDeck.Grammar }, progress.learning)
        assertEquals(0, progress.known)
        val more = assertNotNull(paths.addSentences("de", 3))
        assertEquals(6, content().cards.values.count { it.deckName == "German::Sentences" })
        paths.undo(more.undo)
        assertEquals(3, content().cards.values.count { it.deckName == "German::Sentences" })
    }

    @Test
    fun grammarInKnownCardsCountsAsKnown() = withPaths {
        val texts = listOf("Ich habe das Buch gestern gekauft.", "Ich stehe um sieben auf.", "Ich weiß, dass er kommt.")
        texts.forEach { store.contentEditor.addNotes(listOf(note("German", it, "x"))) }
        val cards = content().cards.values
        cards.forEach { card -> store.recordReview(card, Rating.Easy, 1_799_000_000_000L, 1_000) }
        val known = paths.start("de", "German")
        val states = lemmaStates(store.words.effective("de"))
        assertTrue(known >= 1, "ich, present, is in all three")
        assertEquals(WordStage.Stable, states[grammarLemma("de:g:present-1sg")]?.state)
        assertFalse(states.containsKey(grammarLemma("de:g:genitive")))
        assertEquals(3, content().cards.values.count { it.deckName == "German" }, "cards already there stay where they were")
    }

    /** The Words view's panel: start a path, add sentences, take them back. KELMA_REVIEW_SCREENS: pictures too. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun thePanelStartsAPathAndAddsSentences() = withPaths {
        val setup = this
        runComposeUiTest {
            setContent {
                KelmaTheme {
                    CompositionLocalProvider(LocalLearningPaths provides setup.paths) {
                        Surface { LearningPathPanel("de", WordsColors.of(desktop = true), Modifier.padding(16.dp).width(620.dp)) }
                    }
                }
            }
            fun shoot(name: String) {
                val dir = System.getenv("KELMA_REVIEW_SCREENS")?.takeIf(String::isNotBlank)?.let(::File) ?: return
                ImageIO.write(onNodeWithTag("learning-path").captureToImage().toAwtImage(), "png", File(dir.apply(File::mkdirs), "path-$name.png"))
            }
            waitUntilExactlyOneExists(hasText("Start a German path"))
            shoot("before")
            onNodeWithTag("path-start").performClick()
            onNodeWithTag("path-start-confirm").performClick()
            waitUntilExactlyOneExists(hasText("Add 5 sentences"), 10_000)
            onNodeWithTag("path-sentences").performClick()
            waitUntilExactlyOneExists(hasText("Undo"), 10_000)
            shoot("sentences")
            assertEquals(5, setup.content().cards.values.count { it.deckName == "German::Sentences" })
            onNodeWithText("Undo").performClick()
            waitUntilExactlyOneExists(hasText("Taken back"), 10_000)
            assertTrue(setup.content().cards.isEmpty())
        }
    }

    /** More than five cards: a question first; the first five, or just the card. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun manyCardsAreAskedAbout() = withPaths {
        paths.start("ary", "Darija")
        val adding = PathAdding(paths)
        val draft = note("Darija", "نتا كتخرج مع صحابك كل نهار", "You go out with your friends every day")
        runComposeUiTest {
            var saved: Int? = null
            setContent {
                KelmaTheme { adding.question?.let { PathQuestionDialog(it) } }
                LaunchedEffect(Unit) { saved = adding.save(draft) }
            }
            waitUntilExactlyOneExists(hasTestTag("path-question"), 10_000)
            System.getenv("KELMA_REVIEW_SCREENS")?.takeIf(String::isNotBlank)?.let { dir ->
                ImageIO.write(onNodeWithTag("path-question").captureToImage().toAwtImage(), "png", File(dir, "path-question.png"))
            }
            onNodeWithText("The first 5").performClick()
            waitUntil(timeoutMillis = 10_000) { saved == 1 }
        }
        assertTrue(assertNotNull(adding.notice()).text.startsWith("Added to Sentences, after "))
        assertTrue(content().cards.size in 2..6)
    }
}

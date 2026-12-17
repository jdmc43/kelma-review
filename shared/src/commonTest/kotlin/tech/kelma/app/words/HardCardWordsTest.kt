package tech.kelma.app.words

import tech.kelma.app.SyncNote
import tech.kelma.app.SyncedCollection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The hard-card panel's search of the learner's lemmas for words a hard card's word may be confused with. */
class HardCardWordsTest {
    private fun lemma(id: String, headword: String, meaning: String, stage: WordStage? = WordStage.Memorizing) =
        LearnerLemma(id, headword, stage, meaning)

    @Test
    fun spellingDistanceCountsEditsAndSwappedNeighbours() {
        assertEquals(0, spellingDistance("haus", "haus", 1))
        assertEquals(1, spellingDistance("haus", "hals", 1))
        assertEquals(1, spellingDistance("form", "from", 1))
        assertEquals(2, spellingDistance("bekommen", "bekamen", 2))
        assertNull(spellingDistance("haus", "hund", 1))
        assertNull(spellingDistance("ab", "an", 0))
    }

    @Test
    fun glossesAreShortMeaningsWithoutArticlesOrBrackets() {
        assertEquals(setOf("receive", "get"), glosses("to receive; to get (something)"))
        assertEquals(setOf("house"), glosses("the house"))
        assertEquals(emptySet(), glosses("A long sentence that explains the word instead of glossing it at all."))
    }

    @Test
    fun lookAlikesComeFirstThenSameMeaningsAndIgnoredLemmasDontCount() {
        val hard = lemma("de:bekommen", "bekommen", "to get, receive")
        val learner = listOf(
            hard,
            lemma("de:bekannt", "bekannt", "known"),
            lemma("de:bekämen", "bekämen", "would get"),
            lemma("de:kommen", "kommen", "to come"),
            lemma("de:erhalten", "erhalten", "to receive"),
            lemma("de:bekomen", "bekomen", "nothing", WordStage.Ignored),
            lemma("de:Haus", "Haus", "house"),
        )
        val found = confusables(hard, learner, ::wordKey)
        assertEquals(listOf("de:bekämen", "de:kommen", "de:erhalten"), found.map { it.id })
        assertTrue(found[0].looksAlike && !found[0].sameMeaning)
        assertTrue(found[2].sameMeaning && !found[2].looksAlike)
    }

    @Test
    fun accentsAloneLookAlikeAndShortWordsNeedTheSameLetters() {
        val hard = lemma("es:sé", "sé", "I know")
        val learner = listOf(lemma("es:se", "se", "oneself"), lemma("es:de", "de", "of"))
        assertEquals(listOf("es:se"), confusables(hard, learner, ::wordKey).map { it.id })
    }

    @Test
    fun charactersOneApartLookAlikeFromTwoCharactersOn() {
        val hard = lemma("zh:学生", "学生", "student")
        val learner = listOf(
            lemma("zh:学校", "学校", "school"),
            lemma("zh:生", "生", "be born"),
            lemma("zh:先生", "先生", "sir"),
        )
        val found = confusables(hard, learner, ::wordKey, unspaced = true)
        assertEquals(listOf("zh:先生", "zh:学校"), found.map { it.id })
    }

    @Test
    fun aHardCardsLemmasComeFromItsLinksWithFormsConfusablesAndAnExample() {
        val net = LemmaNet.parse(
            """{"format":"kelma-lemma-net","version":1,"language":"de","rules":{},"tags":["","past"],"lemmas":[""" +
                """["bekommen","verb",900,[["bekam",[1]]],"w"],["kommen","verb",800,[["kam",[1]]],"w"],""" +
                """["erhalten","verb",700,[],"w"]]}""",
        )
        val collection = SyncedCollection(
            notes = listOf(
                SyncNote("n1", fields = listOf("bekommen", "to get")),
                SyncNote("n2", fields = listOf("kommen", "to come")),
                SyncNote("n3", fields = listOf("erhalten", "to get")),
                SyncNote("n4", fields = listOf("Ich bekam gestern einen Brief.", "I got a letter yesterday.")),
            ).associateBy { it.guid },
        )
        val data = WordData(
            links = listOf(WordLink("de:bekommen", "n1"), WordLink("de:kommen", "n2"), WordLink("de:erhalten", "n3")),
            cards = listOf(
                WordCard("n1", 1),
                WordCard("n2", 2, phase = "review", scheduledDays = 3),
                WordCard("n3", 3),
            ),
        )
        val words = hardCardWords("n1", "de", net, data, collection)!!
        val bekommen = words.lemmas.single()
        assertEquals("bekommen", bekommen.headword)
        assertEquals(listOf("de:kommen", "de:erhalten"), bekommen.confusables.map { it.id })
        assertEquals("to come", bekommen.confusables[0].meaning)
        assertTrue(bekommen.confusables[1].sameMeaning)
        assertEquals("Ich bekam gestern einen Brief.", words.example)

        // A note not linked yet: its one-word field the net knows.
        val unlinked = hardCardWords("n1", "de", net, data.copy(links = data.links.drop(1)), collection)!!
        assertEquals("de:bekommen", unlinked.lemmas.single().id)
        assertNull(hardCardWords("n4", "de", net, WordData(), collection))
    }
}

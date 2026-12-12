package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Browse's search reads Anki's syntax (Anki's manual, "Searching"), wherever it applies to Kelma. */
class BrowseSearchTest {
    private val now = 1_800_000_000_000L

    private fun card(
        fields: List<String> = listOf("dog", "Hund"),
        fieldNames: List<String> = listOf("Word", "Meaning"),
        deck: String = "German::Animals",
        tags: List<String> = listOf("animals::pets", "A1"),
        notetype: String = "Vocab",
        notetypeId: Long = 7L,
        template: Int = 0,
        templateName: String = "Recognise",
        createdAtMillis: Long? = now - 2 * MillisPerDay,
        cardId: Long = 11L,
    ) = BrowseSearchContent(
        cardId, notetypeId, notetype, template, templateName, deck, tags, fieldNames, fields, isLocal = false,
        createdAtMillis = createdAtMillis,
    )

    private fun state(
        state: BrowseCardState = BrowseCardState.Memorizing,
        dueMillis: Long? = now - 1,
        flag: Int = 0,
    ) = BrowseSearchState(state, dueMillis, flag, waiting = false)

    private fun finds(search: String, content: BrowseSearchContent = card(), now: BrowseSearchState = state()) =
        parseBrowseSearch(search).matches(content, now, this.now)

    @Test
    fun wordsCombineAndAlternativesBindLooser() {
        assertTrue(finds("dog hund"))
        assertFalse(finds("dog cat"))
        assertTrue(finds("cat or dog"))
        assertTrue(finds("cat OR dog"))
        assertTrue(finds("dog cat or mouse".replace("mouse", "hund")), "(dog and cat) or hund")
        assertFalse(finds("dog (cat or mouse)"))
        assertTrue(finds("dog (cat or hund)"))
        assertTrue(finds("dog and hund"))
        assertTrue(finds(""), "an empty search finds every card")
    }

    @Test
    fun aMinusExcludes() {
        assertFalse(finds("-dog"))
        assertTrue(finds("-cat"))
        assertTrue(finds("dog -(cat or mouse)"))
        assertFalse(finds("-deck:German"))
    }

    @Test
    fun quotesKeepWordsTogetherAndAQuotedOrIsAWord() {
        assertTrue(finds("\"a dog\"", card(fields = listOf("a dog barks", ""))))
        assertFalse(finds("\"a dog\"", card(fields = listOf("a big dog", ""))))
        assertTrue(finds("\"or\"", card(fields = listOf("this or that", ""))))
    }

    @Test
    fun wildcardsStandForTextAndEscapesMakeThemPlain() {
        assertTrue(finds("d*g"))
        assertTrue(finds("d_g"))
        assertFalse(finds("d_g", card(fields = listOf("drag", ""))))
        assertTrue(finds("""\*""", card(fields = listOf("5 * 3", ""))))
        assertFalse(finds("""\*"""))
    }

    @Test
    fun aFieldSearchMatchesTheWholeFieldIgnoringCase() {
        assertTrue(finds("Word:dog"))
        assertTrue(finds("word:DOG"))
        assertFalse(finds("Word:do"))
        assertTrue(finds("Word:do*"))
        assertTrue(finds("\"Meaning:Hund\""))
        assertFalse(finds("Nope:dog"), "a note without the field")
        val extra = card(fields = listOf("x", "a b"), fieldNames = listOf("Front", "Back Extra"))
        assertTrue(finds("\"Back Extra:a b\"", extra))
        assertTrue(finds("""Word:3\:00""", card(fields = listOf("3:00", ""))))
    }

    @Test
    fun asbplayersSearchesFindItsCards() {
        // escapeAnkiQuery escapes " * _ \ : and quotes each search; decks are joined with OR.
        assertTrue(finds("\"Word:dog\" OR \"Word:Hund\""))
        assertTrue(finds("\"Word:5\\*3\"", card(fields = listOf("5*3", ""))))
        assertTrue(finds("\"deck:French\" OR \"deck:German::Animals\""))
        assertFalse(finds("\"deck:French\" OR \"deck:Spanish\""))
    }

    @Test
    fun decksIncludeTheirSubdecksAndTagsTheirChildTags() {
        assertTrue(finds("deck:German"))
        assertTrue(finds("deck:german::animals"))
        assertFalse(finds("deck:Germ"))
        assertTrue(finds("deck:Germ*"))
        assertTrue(finds("deck:*"))
        assertTrue(finds("tag:animals"))
        assertTrue(finds("tag:animals::pets"))
        assertFalse(finds("tag:pets"))
        assertTrue(finds("tag:a1"))
        assertTrue(finds("tag:none", card(tags = emptyList())))
        assertFalse(finds("tag:none"))
    }

    @Test
    fun noteTypesCardsStatesFlagsAndIds() {
        assertTrue(finds("note:vocab"))
        assertFalse(finds("note:voc"), "a note type's whole name, as in Anki")
        assertTrue(finds("note:voc*"))
        assertTrue(finds("card:1"))
        assertFalse(finds("card:2"))
        assertTrue(finds("card:recognise"))
        assertTrue(finds("is:review"))
        assertTrue(finds("is:review", now = state(BrowseCardState.Stable)), "Memorizing and Stable are both in review")
        assertTrue(finds("is:memorizing"))
        assertFalse(finds("is:stable"))
        assertTrue(finds("is:stable", now = state(BrowseCardState.Stable)))
        assertTrue(finds("is:learn", now = state(BrowseCardState.Learning)))
        assertTrue(finds("is:due"))
        assertFalse(finds("is:due", now = state(dueMillis = now + MillisPerDay)))
        assertTrue(finds("flag:0"))
        assertTrue(finds("flag:3", now = state(flag = 3)))
        assertTrue(finds("cid:5,11"))
        assertFalse(finds("cid:5"))
        assertTrue(finds("mid:7"))
        assertTrue(finds("added:3"))
        assertFalse(finds("added:1"))
    }

    @Test
    fun searchesWithNothingToSearchInKelmaFindNothing() {
        assertFalse(finds("rated:1"))
        assertFalse(finds("prop:ivl>3"))
        assertFalse(finds("nid:123"))
        assertTrue(finds("-rated:1"), "and excluding them excludes nothing")
    }

    @Test
    fun aSearchStillBeingTypedFindsWhatItCan() {
        assertTrue(finds("(dog"))
        assertTrue(finds("dog)"))
        assertTrue(finds("dog -"))
        assertTrue(finds("()"))
    }

    @Test
    fun readsIntoTheSameTreeAnkiDoes() {
        assertEquals(
            BrowseQuery.AnyOf(
                listOf(
                    BrowseQuery.All(
                        listOf(
                            BrowseQuery.Match(BrowseSearchTerm.Deck(SearchPattern.of("French"))),
                            BrowseQuery.Not(BrowseQuery.Match(BrowseSearchTerm.Tag(SearchPattern.of("old")))),
                        ),
                    ),
                    BrowseQuery.Match(BrowseSearchTerm.Field("Word", SearchPattern.of("chat"))),
                ),
            ),
            parseBrowseSearch("deck:French -tag:old or Word:chat"),
        )
    }
}

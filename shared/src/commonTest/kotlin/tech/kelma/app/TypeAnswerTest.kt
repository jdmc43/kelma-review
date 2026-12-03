package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class TypeAnswerTest {
    private fun visual(expected: String, typed: String, ignoreDiacritics: Boolean = false) =
        TypeAnswerComparison.html(expected, typed, ignoreDiacritics)
            .substringAfter("<span aria-hidden=true>").removeSuffix("</span></code>")

    @Test
    fun aCorrectAnswerIsOneGoodPart() {
        assertEquals("<span class=typeGood>Guten Morgen</span>", visual("Guten Morgen", "Guten Morgen"))
        assertEquals(
            "<code id=typeans><span class=kelma-sr-only>Correct answer typed: Guten Morgen</span>" +
                "<span aria-hidden=true><span class=typeGood>Guten Morgen</span></span></code>",
            TypeAnswerComparison.html("Guten Morgen", "  Guten   Morgen ", ignoreDiacritics = false),
        )
    }

    @Test
    fun wrongMissingAndExtraCharactersAreMarkedOnBothLines() {
        assertEquals(
            "<span class=typeGood>Gu</span><span class=typeBad>t</span><span class=typeGood>ten Morg</span>" +
                "<span class=typeBad>a</span><span class=typeGood>n</span><br><span id=typearrow>&darr;</span><br>" +
                "<span class=typeGood>Guten Morg</span><span class=typeMissed>e</span><span class=typeGood>n</span>",
            visual("Guten Morgen", "Gutten Morgan"),
        )
        assertEquals(
            "<span class=typeGood>Gu</span><span class=typeMissed>---</span><span class=typeGood> Morgen</span>" +
                "<br><span id=typearrow>&darr;</span><br>" +
                "<span class=typeGood>Gu</span><span class=typeMissed>ten</span><span class=typeGood> Morgen</span>",
            visual("Guten Morgen", "Gu Morgen"),
        )
        // On a tie the earliest match in the typed text wins, as in Anki.
        assertEquals(
            "<span class=typeMissed>-</span><span class=typeGood>a</span><span class=typeBad>c</span>" +
                "<span class=typeGood>t</span><br><span id=typearrow>&darr;</span><br>" +
                "<span class=typeMissed>c</span><span class=typeGood>at</span>",
            visual("cat", "act"),
        )
    }

    @Test
    fun caseAndDiacriticsCountUnlessTheTemplateSaysNc() {
        assertTrue("typeBad>g<" in visual("Guten", "guten"))
        assertTrue("typeMissed>é<" in visual("élite", "elite"))
        assertEquals("<span class=typeGood>élite</span>", visual("élite", "elite", ignoreDiacritics = true))
        val watermelon = "بَطِّيخ"
        assertEquals("<span class=typeGood>$watermelon</span>", visual(watermelon, "بطيخ", ignoreDiacritics = true))
        // Composed and decomposed forms are the same text.
        assertEquals("<span class=typeGood>élite</span>", visual("élite", "e\u0301lite"))
    }

    @Test
    fun aCharacterAndItsCombiningMarksStayTogether() {
        assertEquals(
            "<span class=typeGood>बिल्</span><span class=typeBad>ल</span>" +
                "<br><span id=typearrow>&darr;</span><br>" +
                "<span class=typeGood>बिल्</span><span class=typeMissed>ली</span>",
            visual("बिल्ली", "बिल्ल"),
        )
    }

    @Test
    fun nothingTypedShowsTheAnswerAndTypedHtmlIsEscaped() {
        assertEquals("Guten Morgen", visual("Guten Morgen", ""))
        val html = TypeAnswerComparison.html("a<b", "<img src=x>", ignoreDiacritics = false)
        assertFalse("<img" in html)
        assertTrue("You typed: &lt;img src=x&gt;. Correct answer: a&lt;b" in html)
    }

    @Test
    fun theExpectedAnswerIsTheFieldsTextOnOneLine() {
        assertEquals("Guten Morgen", typeAnswerText("<b>Guten</b>&nbsp;Morgen[sound:guten.mp3]<img src=\"a.png\">"))
        assertEquals("a b c", typeAnswerText("a<br>b<div>c</div>"))
        assertEquals("a & b < c", typeAnswerText("a &amp; b &lt; c<!-- note --><style>.x{}</style>"))
        assertEquals("x y", typeAnswerText("  x\n\n  y  "))
    }

    @Test
    fun typeFieldsBecomeTheAnswerBoxNotTheAnswerText() {
        val card = render(
            "{{Front}}<br>{{type:Back}}",
            "{{FrontSide}}<hr id=answer>{{Back}}",
            "Good morning",
            "Guten Morgen",
        )
        assertEquals(TypeAnswerPrompt("Back", "Guten Morgen"), card.typeAnswer)
        assertFalse("Guten" in card.frontHtml.orEmpty())
        assertEquals("Good morning", card.front)
        // The comparison from the question's box shows below the answer rule, as part of the answer.
        assertEquals(
            "Good morning<br><hr id=answer>${TypeAnswerTemplate.Marker}Guten Morgen",
            card.fullAnswerHtml,
        )
        assertEquals("${TypeAnswerTemplate.Marker}Guten Morgen", card.backHtml)
        val prompt = requireNotNull(card.typeAnswer)
        val shown = TypeAnswerTemplate.answerWithComparison(card.fullAnswerHtml.orEmpty(), prompt, "Guten Morgen")
        assertTrue("<code id=typeans>" in shown && TypeAnswerTemplate.Marker !in shown)
    }

    @Test
    fun theAnswerShowsOneComparisonAtTheLastBox() {
        val card = render("{{Front}} {{type:nc:Back}}", "{{FrontSide}}<hr id=answer>{{type:nc:Back}}", "x", "élite")
        assertEquals(TypeAnswerPrompt("Back", "élite", ignoreDiacritics = true), card.typeAnswer)
        assertEquals("x <hr id=answer>${TypeAnswerTemplate.Marker}", card.fullAnswerHtml)
    }

    @Test
    fun clozeTypingExpectsTheCardsClozesJoinedWithCommas() {
        val definition = Json.parseToJsonElement(
            """{"type":1,"flds":[{"name":"Text"}],"tmpls":[{"name":"Cloze",""" +
                """"qfmt":"{{cloze:Text}}<br>{{type:cloze:Text}}","afmt":"{{cloze:Text}}<br>{{type:cloze:Text}}"}]}""",
        ) as JsonObject
        fun cloze(ord: Int) = CardTemplateRenderer.render(
            SyncCard(cardId = 1, noteGuid = "n", deckName = "D", ord = ord),
            SyncNote(guid = "n", notetypeId = 1, fields = listOf(ParisClozes)),
            SyncNotetype(1, "Cloze", definition),
            emptyMap(),
        ).typeAnswer
        assertEquals(TypeAnswerPrompt("Text", "Paris, Lyon"), cloze(0))
        assertEquals(TypeAnswerPrompt("Text", "France"), cloze(1))
    }

    @Test
    fun noBoxWithoutATypeFieldOnTheQuestionOrWithAnEmptyAnswer() {
        assertNull(render("{{Front}}", "{{FrontSide}}<hr id=answer>{{type:Back}}", "a", "b").typeAnswer)
        assertNull(render("{{Front}}{{type:Back}}", "{{Back}}", "a", "<br>").typeAnswer)
        assertNull(render("{{Front}}{{type:Missing}}", "{{Back}}", "a", "b").typeAnswer)
    }

    private fun render(qfmt: String, afmt: String, front: String, back: String): ReviewCard {
        val definition = Json.parseToJsonElement(
            """{"flds":[{"name":"Front"},{"name":"Back"}],"tmpls":[{"name":"Card 1",""" +
                """"qfmt":${Json.encodeToString(qfmt)},"afmt":${Json.encodeToString(afmt)}}]}""",
        ) as JsonObject
        return CardTemplateRenderer.render(
            SyncCard(cardId = 1, noteGuid = "n", deckName = "D"),
            SyncNote(guid = "n", notetypeId = 1, fields = listOf(front, back)),
            SyncNotetype(1, "Basic (type in the answer)", definition),
            emptyMap(),
        )
    }

    private companion object {
        const val ParisClozes = "{{c1::Paris}} is in {{c2::<b>France</b>}}; {{c1::Lyon::city}} too"
    }
}

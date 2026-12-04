package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class CardMathTest {
    private fun maths(html: String) = CardMath.regions(html).map { html.substring(it) }

    @Test
    fun findsInlineAndDisplayMathsButNeverDollars() {
        assertEquals(listOf("""\(\frac{1}{2}\)""", """\[ y \]"""), maths("""$5 and ${'$'}x$ \(\frac{1}{2}\) \[ y \]"""))
        assertFalse(CardMath.contains("Price: $5, or $$ x $$"))
    }

    @Test
    fun escapedBackslashesAndUnclosedOrMismatchedDelimitersStayText() {
        assertEquals(emptyList(), maths("""a \\(not maths\\) b"""))
        assertEquals(emptyList(), maths("""\( a \] b"""))
        assertEquals(emptyList(), maths("""\(a"""))
        // As in MathJax, the next opener after one that never closes still counts.
        assertEquals(listOf("""\[ b \]"""), maths("""\( a \[ b \]"""))
        assertEquals(listOf("""\(a\)""", """\(b\)"""), maths("""\(a\)\(b\)"""))
    }

    @Test
    fun theClosingDelimiterCountsOnlyOutsideBracesAndAfterUnpairedBackslashes() {
        assertEquals(listOf("""\(\text{\(x\)}\)"""), maths("""\(\text{\(x\)}\)"""))
        assertEquals(listOf("""\(a\\)b\)"""), maths("""\(a\\)b\)"""))
        assertEquals(listOf("""\(a\[b\]c\)"""), maths("""\(a\[b\]c\)"""))
    }

    @Test
    fun mathsStaysInsideOneRunOfText() {
        assertEquals(listOf("\\(a<br>b\\)"), maths("\\(a<br>b\\)"))
        assertEquals(listOf("\\(a<!-- c -->b\\)"), maths("\\(a<!-- c -->b\\)"))
        assertEquals(listOf("\\(a\\)"), maths("<i>\\(a\\)</i>"))
        assertEquals(emptyList(), maths("\\(a <b>x</b> b\\)"))
        assertEquals(emptyList(), maths("<b>\\(</b> y \\)"))
        assertEquals(emptyList(), maths("<code>\\(a\\)</code><pre>\\[b\\]</pre>"))
        assertEquals(listOf("\\(a &lt; b\\)"), maths("\\(a &lt; b\\)"))
    }

    @Test
    fun clozeInsideMathsIsColouredWithTexAndKeepsItsBraces() {
        val card = clozeCard("""\(x^{{c1::2}}\) and {{c2::\(\frac{1}{2}\)}} and \(\frac{ {{c1::a::top}} }{b}\)""")
        assertEquals(
            """\(x^{\class{cloze}{[…]}}\) and \(\frac{1}{2}\) and \(\frac{ {\class{cloze}{[top]}} }{b}\)""",
            card.frontHtml,
        )
        assertEquals(
            """\(x^{\class{cloze}{2}}\) and \(\frac{1}{2}\) and \(\frac{ {\class{cloze}{a}} }{b}\)""",
            card.backHtml,
        )
        // A cloze around whole maths keeps the HTML colour; MathJax's SVG takes it as its own.
        assertEquals(
            """\(x^2\) and <span class=cloze>\(\frac{1}{2}\)</span> and \(\frac{ a }{b}\)""",
            clozeCard("""\(x^{{c1::2}}\) and {{c2::\(\frac{1}{2}\)}} and \(\frac{ {{c1::a::top}} }{b}\)""", 1).backHtml,
        )
    }

    @Test
    fun plainTextShowsTheTexAsWrittenWithoutTheColouring() {
        val card = clozeCard("""\(x^{{c1::2}}\) and \(\frac{ {{c1::a}} }{b}\)""")
        assertEquals("""\(x^[…]\) and \(\frac{ […] }{b}\)""", card.front)
        assertEquals("""\(x^2\) and \(\frac{ a }{b}\)""", card.back)
    }

    @Test
    fun clozeBlanksOutsideMathsGetTheClozeColourAsInAnki() {
        val card = clozeCard("{{c1::Paris}} is the capital of {{c2::France}}")
        assertEquals("<span class=cloze>[…]</span> is the capital of France", card.frontHtml)
        assertEquals("[…] is the capital of France", card.front)
    }

    @Test
    fun alignmentCellsAndEscapedDelimitersAreLeftAlone() {
        val matrix = clozeCard("""\(\begin{pmatrix}{{c1::1 &amp; 2}}\end{pmatrix}\) \\({{c2::x}}\\)""")
        assertEquals("""\(\begin{pmatrix}1 &amp; 2\end{pmatrix}\) \\(x\\)""", matrix.backHtml)
        // The blank replaces the whole cell group, so it can be coloured.
        assertEquals("""\(\begin{pmatrix}{\class{cloze}{[…]}}\end{pmatrix}\) \\(x\\)""", matrix.frontHtml)
        assertEquals(
            """\(\begin{pmatrix}1 &amp; 2\end{pmatrix}\) \\(<span class=cloze>[…]</span>\\)""",
            clozeCard("""\(\begin{pmatrix}{{c1::1 &amp; 2}}\end{pmatrix}\) \\({{c2::x}}\\)""", 1).frontHtml,
        )
    }

    @Test
    fun coloredMathsAndClozeKeepTheirTex() {
        val card = clozeCard("""\(\color{red}{x}+\textcolor{green}{ {{c1::y}} }\)""")
        assertEquals("""\(\color{red}{x}+\textcolor{green}{ {\class{cloze}{y}} }\)""", card.backHtml)
    }

    private fun clozeCard(text: String, ordinal: Int = 0): ReviewCard = CardTemplateRenderer.render(
        SyncCard(cardId = 1, noteGuid = "n", deckName = "Maths", ord = ordinal),
        SyncNote(guid = "n", notetypeId = 1, fields = listOf(text, "")),
        SyncNotetype(1, "Cloze", ClozeDefinition),
        emptyMap(),
    )

    private val ClozeDefinition = Json.parseToJsonElement(
        """{"type":1,"flds":[{"name":"Text"},{"name":"Extra"}],""" +
            """"tmpls":[{"name":"Cloze","ord":0,"qfmt":"{{cloze:Text}}","afmt":"{{cloze:Text}}"}]}""",
    ) as JsonObject
}

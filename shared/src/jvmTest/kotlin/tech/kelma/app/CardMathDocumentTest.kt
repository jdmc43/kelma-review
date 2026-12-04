package tech.kelma.app

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class CardMathDocumentTest {
    @Test
    fun cardDocumentsBringTheEngineOnlyWhenTheyHaveMaths() = runTest {
        CardMathEngine.load()
        val maths = buildCardHtmlDocument(CardHtmlFace("""\(x^2\)""", "", emptyList()), desktop = true)
        val plain = buildCardHtmlDocument(CardHtmlFace("no maths, \$5 or \\\\(x\\\\)", "", emptyList()), desktop = true)

        assertTrue(cardDocumentNeedsFullLoad(maths))
        assertFalse(cardDocumentNeedsFullLoad(plain))
        assertEquals(plain, cardDocumentForLoading(plain))
        val loaded = cardDocumentForLoading(maths)
        assertFalse(CardMathEngine.Placeholder in loaded)
        assertTrue("inlineMath:[['\\\\(','\\\\)']],displayMath:[['\\\\[','\\\\]']]" in loaded)
        assertTrue("processEscapes:false,processEnvironments:false,processRefs:false" in loaded)
        assertTrue("svg:{fontCache:'none'}" in loaded)
        // Card scripts run first; the typeset comes after the card body.
        assertTrue(loaded.indexOf(CardMathEngine.TypesetScript) > loaded.indexOf(CardBodyEndMarker))
    }

    @Test
    fun theBundledEngineIsMathJax322TexSvgFull() = runTest {
        val bytes = requireNotNull(javaClass.classLoader.getResourceAsStream(EngineResource)) { EngineResource }
            .use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("a4354ff94fd868aea0cc6eaaa79a57fda0588646fc46ee3700a349ee0a11cbe6", digest)
        // Inlined in a <script>: it must not close the element early.
        assertFalse("</script" in bytes.decodeToString())
    }

    private companion object {
        const val EngineResource =
            "composeResources/kelmareview.shared.generated.resources/files/mathjax/tex-svg-full.js"
    }
}

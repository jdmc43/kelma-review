package tech.kelma.app

import kelmareview.shared.generated.resources.Res
import kotlin.concurrent.Volatile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi

/**
 * The bundled MathJax 3.2.2 (TeX input, SVG output; Apache-2.0), configured as Anki configures its MathJax.
 *
 * Once the engine is [load]ed, a card document with maths carries [Placeholder] in its head and
 * [TypesetScript] after the card, so prepared documents stay small. The card host swaps in the engine with
 * [cardDocumentForLoading] and always loads such a document in full (see [cardDocumentNeedsFullLoad]).
 * Before that the maths shows as its TeX source. SVG output needs no web fonts and looks the same in
 * every card WebView.
 */
internal object CardMathEngine {
    const val Placeholder = "<!--kelma-math-engine-->"

    /** Runs after the card's own scripts, as Anki typesets after the card is shown. */
    const val TypesetScript =
        "<script id=\"kelma-math-typeset\">if(window.MathJax&&MathJax.typeset)MathJax.typeset();</script>"

    @Volatile
    private var engine: String? = null

    val loaded: Boolean get() = engine != null

    /** Reads the bundled engine once; card preparation calls this before it builds a card with maths. */
    @OptIn(ExperimentalResourceApi::class)
    suspend fun load() {
        if (engine == null) engine = withContext(Dispatchers.Default) { Res.readBytes(EnginePath).decodeToString() }
    }

    /** The scripts that replace [Placeholder]: nothing until [load] has run, so maths shows as source. */
    fun headScripts(): String = engine?.let { "<script>$Configuration</script><script>$it</script>" }.orEmpty()

    private const val EnginePath = "files/mathjax/tex-svg-full.js"

    // Anki's settings: \( \) inline, \[ \] display, no escapes, environments or refs outside delimiters,
    // noerrors and mathtools added, textmacros removed. Kelma typesets once the card is in place.
    private const val Configuration = "window.MathJax={" +
        "tex:{inlineMath:[['\\\\(','\\\\)']],displayMath:[['\\\\[','\\\\]']]," +
        "processEscapes:false,processEnvironments:false,processRefs:false," +
        "packages:{'[+]':['noerrors','mathtools'],'[-]':['textmacros']}}," +
        "svg:{fontCache:'none'},options:{enableMenu:false},startup:{typeset:false}};"
}

/** Whether either side of [card] has maths to typeset. */
internal fun ReviewCard.hasMath(): Boolean = listOfNotNull(frontHtml, fullAnswerHtml).any(CardMath::contains)

/** [html] with the maths engine in place of its placeholder, ready to load into a card WebView. */
internal fun cardDocumentForLoading(html: String): String = if (cardDocumentNeedsFullLoad(html)) {
    html.replace(CardMathEngine.Placeholder, CardMathEngine.headScripts())
} else {
    html
}

/** A document with maths brings its engine, so hosts load it in full instead of swapping the card body. */
internal fun cardDocumentNeedsFullLoad(html: String): Boolean = CardMathEngine.Placeholder in html

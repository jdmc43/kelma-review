package tech.kelma.app

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javafx.application.Platform
import javafx.scene.web.WebEngine
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** The desktop card WebView (JavaFX) typesets a card's maths with the bundled MathJax, offline. */
class DesktopCardMathAcceptanceTest {
    @Test
    fun mathsTypesetsToSvgWithClozeAndColoursOnALightAndADarkCard() {
        runBlocking { CardMathEngine.load() }
        val panelClass = Class.forName("tech.kelma.app.DesktopBrowserCardPanel")
        val panel = AtomicReference<Any>()
        SwingUtilities.invokeAndWait {
            panel.set(panelClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance())
        }
        panelClass.getDeclaredMethod("awaitInitialShell").apply { isAccessible = true }.invoke(panel.get())
        panelClass.getDeclaredMethod("prepareForMount").apply { isAccessible = true }.invoke(panel.get())
        val update = panelClass.declaredMethods.single { it.name == "update" }.apply { isAccessible = true }
        val body = """Inline \(x^{\class{cloze}{[…]}}\), coloured \(\color{red}{y}+\textcolor{green}{z}\)""" +
            """<br>\[\int_0^1 \frac{x^2}{\sqrt{1+x}}\,dx\] \(\ce{H2O}\) and literal \\(text\\) for $5"""
        val css = ".cloze{color:rgb(0,0,255)} .nightMode .cloze{color:rgb(173,216,230)}"
        val html = buildCardHtmlDocument(CardHtmlFace(body, css, emptyList()), desktop = true)

        update.invoke(panel.get(), html, cardDomUpdateScript(html), { _: String -> }, { _: Float -> })

        assertTrue(awaitScript(panel.get(), "document.querySelectorAll('mjx-container > svg').length === 4"))
        assertTrue(awaitScript(panel.get(), "document.querySelectorAll('mjx-container[display=true]').length === 1"))
        assertTrue(awaitScript(panel.get(), "!!document.querySelector('g[fill=red]')"))
        assertTrue(awaitScript(panel.get(), "!!document.querySelector('g[fill=green]')"))
        // The cloze inside maths takes the card's cloze colour: blue on a light card, the night-mode one on dark.
        val clozeColour = "getComputedStyle(document.querySelector('g.cloze')).color"
        val dark = "nightMode" in cardBodyClasses(KelmaDesktopColors.TextPrimary)
        val expected = if (dark) "rgb(173, 216, 230)" else "rgb(0, 0, 255)"
        assertTrue(awaitScript(panel.get(), "$clozeColour === '$expected'"))
        // The source is gone, the escaped delimiters and the dollar stay text, and screen readers get MathML.
        assertTrue(awaitScript(panel.get(), "!document.body.innerText.includes('frac')"))
        assertTrue(awaitScript(panel.get(), "/\\\\\\\\\\(text\\\\\\\\\\) for \\$5/.test(document.body.innerText)"))
        assertTrue(awaitScript(panel.get(), "document.querySelectorAll('mjx-assistive-mml math').length === 4"))
    }

    private fun awaitScript(panel: Any, script: String): Boolean {
        val engine = panel.javaClass.getDeclaredField("webEngine").apply { isAccessible = true }.get(panel) as WebEngine
        repeat(150) {
            val result = AtomicReference(false)
            val ready = CountDownLatch(1)
            Platform.runLater {
                result.set(runCatching { engine.executeScript(script) == true }.getOrDefault(false))
                ready.countDown()
            }
            ready.await(2, TimeUnit.SECONDS)
            if (result.get()) return true
            Thread.sleep(20)
        }
        return false
    }
}

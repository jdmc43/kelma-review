package tech.kelma.app

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javafx.application.Platform
import javafx.scene.web.WebEngine
import javax.swing.SwingUtilities
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertTrue

/** Compiled formatting rules colour the word in the desktop card WebView (JavaFX), with no script. */
class DesktopFormattingRulesAcceptanceTest {
    private val rules = listOf(
        FormattingRule(
            field = "Gender",
            targets = listOf("Word"),
            styles = listOf(
                FormattingValueStyle(listOf("der", "m"), color = "blue"),
                FormattingValueStyle(listOf("die"), color = "red", bold = true),
                FormattingValueStyle(listOf("das"), highlight = "amber"),
            ),
        ),
        FormattingRule("Word", listOf("Word"), FormattingMatch.StartsWith, listOf(FormattingValueStyle(listOf("la"), italic = true))),
    )

    @Test
    fun eachValueGetsItsStyleAndNightModeColoursOnADarkCard() {
        val definition = NotetypeFormatting.compile(
            buildJsonObject {
                putJsonArray("flds") { listOf("Word", "Gender").forEach { addJsonObject { put("name", it) } } }
                putJsonArray("tmpls") {
                    addJsonObject {
                        put("name", "Card 1")
                        put("ord", 0)
                        put("qfmt", "{{Word}}")
                        put("afmt", "{{FrontSide}}")
                    }
                }
                put("css", ".card { font-size: 20px; }")
            }.withFormattingRules(rules),
        )
        val notetype = SyncNotetype(1, "German", definition)
        val faces = listOf("Hund" to "<b>DER</b>", "Katze" to "die", "Haus" to "das", "Mann" to "m f", "la casa" to "", "Ding" to "", "Boot" to "das&nbsp;")
            .mapIndexed { index, (word, gender) ->
                val note = SyncNote("n$index", 1, listOf(word, gender))
                CardTemplateRenderer.render(SyncCard(index.toLong(), note.guid, "D", 0), note, notetype, emptyMap()).frontHtml.orEmpty()
            }
        val body = faces.mapIndexed { index, face -> "<p id=c$index>$face</p>" }.joinToString("")
        val html = buildCardHtmlDocument(CardHtmlFace(body, definition.css(), emptyList()), desktop = true)
        val panel = showInPanel(html)

        val dark = "nightMode" in cardBodyClasses(KelmaDesktopColors.TextPrimary)
        fun color(id: Int) = "getComputedStyle(document.querySelector('#c$id .kelma-fmt')).color"
        fun preset(id: String) = hexRgb(FieldStylePresets.preset(id)?.let { if (dark) it.dark else it.light })!!
        val blue = preset("blue").let { "rgb(${it.red}, ${it.green}, ${it.blue})" }
        val red = preset("red").let { "rgb(${it.red}, ${it.green}, ${it.blue})" }
        assertTrue(awaitScript(panel, "${color(0)} === '$blue'"), "der (any case, inside HTML) is blue")
        assertTrue(awaitScript(panel, "${color(1)} === '$red'"), "die is red")
        assertTrue(awaitScript(panel, "getComputedStyle(document.querySelector('#c1 .kelma-fmt')).fontWeight >= 700"), "die is bold")
        assertTrue(
            awaitScript(panel, "getComputedStyle(document.querySelector('#c2 .kelma-fmt')).backgroundColor.startsWith('rgba(250, 204, 21')"),
            "das is highlighted",
        )
        assertTrue(awaitScript(panel, "${color(3)} === '$blue'"), "one word of \"m f\" is enough")
        assertTrue(awaitScript(panel, "getComputedStyle(document.querySelector('#c4 .kelma-fmt')).fontStyle === 'italic'"), "starts with la")
        assertTrue(awaitScript(panel, "${color(5)} === getComputedStyle(document.body).color"), "an empty value changes nothing")
        assertTrue(
            awaitScript(panel, "getComputedStyle(document.querySelector('#c6 .kelma-fmt')).backgroundColor.startsWith('rgba(250, 204, 21')"),
            "a value followed by a no-break space still matches",
        )
    }

    private fun showInPanel(html: String): Any {
        val panelClass = Class.forName("tech.kelma.app.DesktopBrowserCardPanel")
        val panel = AtomicReference<Any>()
        SwingUtilities.invokeAndWait {
            panel.set(panelClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance())
        }
        panelClass.getDeclaredMethod("awaitInitialShell").apply { isAccessible = true }.invoke(panel.get())
        panelClass.getDeclaredMethod("prepareForMount").apply { isAccessible = true }.invoke(panel.get())
        val update = panelClass.declaredMethods.single { it.name == "update" }.apply { isAccessible = true }
        update.invoke(panel.get(), html, cardDomUpdateScript(html), { _: String -> }, { _: Float -> })
        return panel.get()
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

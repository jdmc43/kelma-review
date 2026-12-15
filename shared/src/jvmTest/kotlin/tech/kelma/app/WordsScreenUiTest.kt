package tech.kelma.app

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import tech.kelma.app.words.WordLexicon
import tech.kelma.app.words.WordOperation
import tech.kelma.app.words.WordStore
import tech.kelma.app.words.WordsController
import tech.kelma.db.KelmaDatabase
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Words view on desktop and phones, over a real store and word list. WORDS_SHOTS=<dir> saves pictures. */
@OptIn(ExperimentalTestApi::class)
class WordsScreenUiTest {
    private val netJson = """{"language":"de","rules":{},"tags":["","dative plural","plural","nominative singular","genitive singular","dative singular","accusative singular","nominative plural","genitive plural","accusative plural",
          "first-person present singular","present second-person singular","present singular third-person","first-person plural present","plural present second-person","plural present third-person",
          "first-person preterite singular","preterite second-person singular","preterite singular third-person","first-person plural preterite","plural preterite second-person","plural preterite third-person",
          "participle past","participle present","infinitive"],
        "lemmas":[["ich","pron",4000,[],"w"],["sein","verb",3000,[],"w"],
                  ["gehen","verb",1500,[["gehen",[24,13,15]],["gehe",[10]],["gehst",[11]],["geht",[12,14]],["ging",[16,18]],["gingst",[17]],["gingen",[19,21]],["gingt",[20]],["gegangen",[22]],["gehend",[23]]],"w"],
                  ["wirklich","adv",900,[],"w"],
                  ["Haus","noun",800,[["Haus",[3,5,6]],["Hauses",[4]],["Häuser",[7,8,9]],["Häusern",[1]]],"w"],
                  ["schön","adj",700,[],"w"],["Freund","noun",600,[],"w"],["warten","verb",500,[],"w"],["Freiheit","noun",300,[],"w"],["Risiko","noun",200,[],"w"]]}"""

    private fun gzip(text: String) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    private fun controller(): WordsController {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = WordStore(KelmaDatabase(driver))
        var id = 0
        fun op(kind: String, lemma: String, state: String? = null, note: String? = null, meaning: String? = null) =
            WordOperation("00000000-0000-4000-8000-%012d".format(++id), kind, "de", lemma, state = state, at = id.toLong(), note = note,
                how = note?.let { "card-maker" }, meaning = meaning, source = meaning?.let { "you" })
        store.addLanguage("de", 1)
        store.record(
            listOf(
                op("mark", "de:ich", "stable"), op("mark", "de:sein", "stable"), op("mark", "de:gehen", "stable"),
                op("mark", "de:wirklich", "memorizing"), op("link", "de:Haus", note = "n1"), op("mark", "de:schön", "memorizing"),
                op("mark", "de:warten", "unreviewed"), op("mark", "de:Freund", "ignored"),
                op("setMeaning", "de:ich", meaning = "I"), op("setMeaning", "de:Haus", meaning = "house, home"), op("setMeaning", "de:gehen", meaning = "to go"),
            ),
            1,
        )
        val net = gzip(netJson)
        val lexicon = WordLexicon({ null }, { _, _ -> }, { net })
        val controller = WordsController(store, lexicon, CoroutineScope(SupervisorJob() + Dispatchers.Default), { 1_000 }, {})
        val collection = SyncedCollection(
            notes = mapOf("n1" to SyncNote("n1", fields = listOf("Haus", "house")), "n2" to SyncNote("n2", fields = listOf("schön", "beautiful"))),
            cards = mapOf(7L to SyncCard(7, "n1", "Deutsch"), 8L to SyncCard(8, "n2", "Deutsch")),
        )
        controller.update(collection, mapOf(7L to LocalCardSchedule(7, ReviewPhase.Review, 9e12.toLong(), 1.0, 5.0, 9, 3, 0, 500)))
        return controller
    }

    private val navigation = WordsNavigation({}, {}, {}, {}, {}, syncing = false)

    // A Russian word list: a language written in another script (its words romanized as the learner chooses).
    private val russianNet = """{"language":"ru","rules":{"stress":true},"tags":["","first-person present singular","present second-person singular",
        "present singular third-person","first-person plural present","plural present second-person","plural present third-person","infinitive"],
        "lemmas":[["читать","verb",900,[["читать",[7]],["чита́ю",[1]],["чита́ешь",[2]],["чита́ет",[3]],["чита́ем",[4]],["чита́ете",[5]],["чита́ют",[6]]],"w"],
                  ["дом","noun",800,[],"w"]]}"""

    private fun russianController(): WordsController {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = WordStore(KelmaDatabase(driver))
        store.addLanguage("ru", 1)
        store.record(listOf(WordOperation("00000000-0000-4000-8000-000000000001", "mark", "ru", "ru:читать", state = "stable", at = 1)), 1)
        val net = gzip(russianNet)
        val controller = WordsController(store, WordLexicon({ null }, { _, _ -> }, { net }), CoroutineScope(SupervisorJob() + Dispatchers.Default), { 1_000 }, {})
        controller.update(SyncedCollection(), emptyMap())
        return controller
    }

    @Test
    fun aLanguageInAnotherScriptAsWrittenHybridOrRomanizedOnly() = runDesktopComposeUiTest(1440, 900) {
        val saved = mutableListOf<Pair<String, String>>()
        KelmaWordScriptsState.scripts = emptyMap()
        KelmaWordScriptsState.save = { language, key -> saved += language to key }
        val controller = russianController()
        setContent {
            CompositionLocalProvider(LocalOpenWords provides {}) {
                KelmaTheme { WordsScreen(controller, navigation, nowMillis = 0, desktop = true) { _, _ -> } }
            }
        }
        waitUntil(timeoutMillis = 10_000) { controller.state.value.overview != null }
        onNodeWithText("читать").assertIsDisplayed()
        onNodeWithTag("words-script").assertIsDisplayed()
        onNodeWithTag("words-script").performClick()
        onNodeWithTag("words-script-hybrid").performClick()
        waitForIdle()
        onNodeWithText("chitatʹ").assertIsDisplayed()
        onNodeWithText("читать").performClick()
        waitForIdle()
        onNodeWithTag("word-roman").assertIsDisplayed()
        onNodeWithText("chitáyu").assertExists()
        onNodeWithText("чита́ю").assertExists()
        save("words-desktop-hybrid")
        onNodeWithTag("words-script").performClick()
        onNodeWithTag("words-script-romanized").performClick()
        waitForIdle()
        onAllNodesWithText("читать").assertCountEquals(0)
        onNodeWithText("chitáyu").assertExists()
        save("words-desktop-romanized")
        assertEquals(listOf("ru" to "hybrid", "ru" to "romanized"), saved)
        KelmaWordScriptsState.save = null
        KelmaWordScriptsState.scripts = emptyMap()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionsProvider.save(name: String) {
        val dir = System.getenv("WORDS_SHOTS") ?: return
        // (The topmost root: a dialog when one is open.)
        ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
    }

    @Test
    fun desktopShowsTheWordsCoverageAndAWordInFull() = runDesktopComposeUiTest(1440, 900) {
        val controller = controller()
        var made: String? = null
        setContent {
            CompositionLocalProvider(LocalOpenWords provides {}) {
                KelmaTheme { WordsScreen(controller, navigation, nowMillis = 0, desktop = true) { detail, _ -> made = detail.row.headword } }
            }
        }
        waitUntil(timeoutMillis = 10_000) { controller.state.value.overview != null }
        onNodeWithText("You know", substring = true).assertIsDisplayed()
        onNodeWithText("Next to learn").assertIsDisplayed()
        onNodeWithText("Deutsch").assertIsDisplayed()
        save("words-desktop-list")
        onNodeWithTag("words-search").performTextInput("Häusern")
        waitForIdle()
        onNodeWithText("house, home").performClick()
        waitForIdle()
        onNodeWithTag("word-headword").assertIsDisplayed()
        onNodeWithText("· from 1 card").assertIsDisplayed()
        onNodeWithText("Haus → house").assertIsDisplayed()
        onNodeWithText("Dative").assertIsDisplayed()
        save("words-desktop")
        onNodeWithTag("word-make-card").performClick()
        assertEquals("Haus", made)
        onNodeWithTag("word-mark").performClick()
        onAllNodesWithText("Ignored").onLast().performClick()
        waitUntil(timeoutMillis = 10_000) { controller.state.value.overview?.byId?.get("de:Haus")?.stage == tech.kelma.app.words.WordStage.Ignored }
        // Link my cards: the deck's other card (schön) linked by the word list; Haus's already was.
        onNodeWithTag("words-link-cards").performClick()
        onAllNodesWithText("Deutsch").onLast().performClick()
        onNodeWithText("Link").performClick()
        waitUntil(timeoutMillis = 10_000) { controller.state.value.data.links.any { it.lemma == "de:schön" && it.how == "auto" } }
        onNodeWithText("Linked 1 card to its lemma", substring = true).assertIsDisplayed()
        assertEquals(controller.state.value.overview?.count(tech.kelma.app.words.WordFilter.All), controller.state.value.languages.single().words, "the language's count follows (as All words counts)")
        save("words-desktop-link")
    }

    @Test
    fun phonesShowTheListThenAWordFullScreen() = runComposeUiTest {
        val controller = controller()
        setContent { KelmaTheme { Box(Modifier.size(400.dp, 860.dp)) { WordsScreen(controller, navigation, nowMillis = 0, desktop = false) { _, _ -> } } } }
        waitUntil(timeoutMillis = 10_000) { controller.state.value.overview != null }
        onNodeWithText("Deutsch ▾").assertIsDisplayed()
        onNodeWithText("You know", substring = true).assertIsDisplayed()
        save("words-phone-list")
        onAllNodesWithTag("words-row")[0].performClick()
        waitForIdle()
        onNodeWithTag("word-headword").assertIsDisplayed()
        onNodeWithTag("word-link").assertIsDisplayed()
        save("words-phone-word")
        // A verb's forms on a phone: persons by tense, then its infinitive and participles.
        onNodeWithContentDescription("Back to lemmas").performClick()
        waitForIdle()
        onAllNodesWithTag("words-row")[2].performClick()
        waitForIdle()
        onNodeWithText("Preterite").assertExists()
        onNodeWithText("2nd sg.").assertExists()
        onNodeWithText("gingst").assertExists()
        onNodeWithText("Past participle").assertExists()
        onNodeWithText("gegangen").assertExists()
        save("words-phone-forms")
    }
}

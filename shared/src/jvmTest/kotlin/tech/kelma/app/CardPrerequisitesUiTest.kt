package tech.kelma.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class CardPrerequisitesUiTest {
    private val base = SyncCard(1, "base", "Chemistry")
    private val built = SyncCard(2, "built", "Chemistry")
    private val collection = SyncedCollection(
        notes = mapOf(
            "base" to SyncNote("base", NotetypeCatalog.BasicId, listOf("Amine group", "NH2")),
            "built" to SyncNote("built", NotetypeCatalog.BasicId, listOf("Amino acid", "drawing")),
        ),
        cards = mapOf(1L to base, 2L to built),
        notetypes = NotetypeCatalog.definitions,
        deckNames = setOf("Chemistry"),
    )

    @Test
    fun linkingAPrerequisiteShowsWhyTheCardWaitsAndRemovingItFreesTheCard() = runComposeUiTest {
        var links by mutableStateOf(emptySet<CardLink>())
        val changes = mutableListOf<Pair<Collection<CardLink>, Boolean>>()
        setContent {
            KelmaTheme {
                val model = CardPrerequisites(collection, links, emptyMap(), emptyMap())
                val host = CardPrerequisitesHost(model) { change, linked ->
                    changes += change to linked
                    links = if (linked) links + change else links - change.toSet()
                    null
                }
                CompositionLocalProvider(LocalCardPrerequisites provides host) {
                    CardPrerequisitesDialog(built.cardId) {}
                }
            }
        }
        onNodeWithTag("prerequisites-status").assertTextContains("New.", substring = true)
        onNodeWithTag("prerequisites-search-needs").performTextInput("amine")
        onNodeWithTag("prerequisites-add-needs").performClick()
        waitUntil(timeoutMillis = 5_000) { links.isNotEmpty() }
        assertEquals(setOf(CardLink(base.cardKey, built.cardKey)), links)
        onNodeWithTag("prerequisites-status").assertTextContains("Waiting for: Amine group (not studied yet)")
        onAllNodesWithTag("prerequisite-graph").assertCountEquals(1)
        onNodeWithText("Remove").performClick()
        waitUntil(timeoutMillis = 5_000) { links.isEmpty() }
        assertEquals(listOf(true, false), changes.map { it.second })
        onNodeWithText("NEEDS · 0").assertIsDisplayed()
    }
}

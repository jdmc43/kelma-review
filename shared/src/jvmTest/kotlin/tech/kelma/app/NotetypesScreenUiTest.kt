package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class NotetypesScreenUiTest {
    private val saves = CopyOnWriteArrayList<Pair<SyncNotetype, NotetypeFieldMap?>>()

    private fun host(collection: SyncedCollection = downloaded()) = NotetypeEditorHost(collection, emptySet(), { null }) { notetype, map ->
        saves += notetype to map
        null
    }

    private val navigation = NotetypesNavigation({}, {}, {}, {}, {}, {})

    @Test
    fun cardsAreAddedNamedAndRemovedThenSavedAfterTheReview() = runComposeUiTest {
        setContent { KelmaTheme { NotetypesScreen(host(), NotetypeTarget(VocabTypeId), syncing = false, navigation) } }

        onNodeWithTag("designer-add-template").performClick()
        onNodeWithTag("designer-template-name").performTextClearance()
        onNodeWithTag("designer-template-name").performTextInput("Reverse")
        onNodeWithText("Article").performClick()
        onNodeWithTag("designer-remove-template").performClick()
        onNodeWithTag("notetype-save").performClick()
        onNodeWithText("• Adds the card Reverse: a card for each note it shows something for.").assertIsDisplayed()
        onNodeWithText("• Removes the card Article and deletes the card it made, with its scheduling.")
            .assertIsDisplayed()
        onNodeWithTag("notetype-save-confirm").performClick()

        waitUntil(timeoutMillis = 5_000) { saves.isNotEmpty() }
        val saved = saves.single().first
        assertEquals(listOf("Recognise", "Reverse"), NotetypeDraft.of(saved).templates.map { it.name })
        assertEquals(listOf(0, 2), saved.definition.templateOrdinals())
    }

    @Test
    fun aNoteTypeNoNoteUsesIsDeletedAfterAskingAndOneInUseSaysSo() = runComposeUiTest {
        val deleted = CopyOnWriteArrayList<Long>()
        val collection = downloaded().withLocalContent(LocalContentSnapshot())
        val delete: suspend (Long) -> String? = { id -> deleted += id; null }
        val host = NotetypeEditorHost(collection, emptySet(), { null }, delete = delete) { _, _ -> null }
        setContent { KelmaTheme { NotetypesScreen(host, NotetypeTarget(VocabTypeId), syncing = false, navigation) } }

        onNodeWithTag("notetype-tab-Fields").performClick()
        onNodeWithTag("notetype-delete").performScrollTo().performClick()
        onNodeWithText("Vocab is in use").assertIsDisplayed()
        onNodeWithText("OK").performClick()
        onNodeWithTag("notetype-row-$ClozeTypeId").performClick()
        onNodeWithTag("notetype-delete").performScrollTo().performClick()
        onNodeWithText("Delete Cloze?").assertIsDisplayed()
        onNodeWithTag("notetype-delete-confirm").performClick()

        waitUntil(timeoutMillis = 5_000) { deleted.isNotEmpty() }
        assertEquals(listOf(ClozeTypeId), deleted.toList())
        waitForIdle()
        onNodeWithText("Choose a note type, or make a new one.").assertIsDisplayed()
        onNodeWithTag("notetype-row-${NotetypeCatalog.BasicId}").performClick()
        onAllNodesWithTag("notetype-delete").assertCountEquals(0)
    }

    @Test
    fun styleAFieldWithButtonsAndSaveAfterTheReview() = runComposeUiTest {
        setContent { KelmaTheme { NotetypesScreen(host(), NotetypeTarget(VocabTypeId), syncing = false, navigation) } }

        onNodeWithTag("notetype-row-$VocabTypeId").assertIsDisplayed()
        onAllNodesWithTag("designer-block").onFirst().performClick()
        onNodeWithContentDescription("Bold").performScrollTo().performClick()
        onNodeWithContentDescription("Size Large").performScrollTo().performClick()
        onNodeWithContentDescription("Colour Blue").performScrollTo().performClick()
        onNodeWithTag("notetype-save").performClick()
        onNodeWithText("• Changes the front of Recognise.").assertIsDisplayed()
        onNodeWithTag("notetype-save-confirm").performClick()

        waitUntil(timeoutMillis = 5_000) { saves.isNotEmpty() }
        val (saved, fieldMap) = saves.single()
        val front = NotetypeDraft.of(saved).templates[0].front
        assertEquals("<div style=\"font-size: 1.4em; font-weight: bold; color: var(--kelma-blue,#2563EB)\">{{Word}}</div>", front)
        assertTrue(CardPalette.nightCss in NotetypeDraft.of(saved).css, "dark-card colours come along")
        assertEquals(null, fieldMap)
        onNodeWithText("Saved. It syncs with your next sync.").assertIsDisplayed()
    }

    @Test
    fun addBlocksAndShowTheFrontOnTheBack() = runComposeUiTest {
        setContent { KelmaTheme { NotetypesScreen(host(), NotetypeTarget(VocabTypeId), syncing = false, navigation) } }

        onNodeWithTag("designer-side-Back").performClick()
        onNodeWithTag("designer-add-block").performScrollTo().performClick()
        onNodeWithText("Field: Article").performClick()
        onNodeWithText("Always ▾").performScrollTo().performClick()
        onNodeWithText("When Article has content").performClick()
        onNodeWithTag("notetype-save").performClick()
        onNodeWithTag("notetype-save-confirm").performClick()

        waitUntil(timeoutMillis = 5_000) { saves.isNotEmpty() }
        assertEquals(
            "{{FrontSide}}<hr id=answer>{{Meaning}}\n{{#Article}}<div>{{Article}}</div>{{/Article}}",
            NotetypeDraft.of(saves.single().first).templates[0].back,
        )
    }

    @Test
    fun fieldChangesFollowIntoTemplatesAndMoveNotes() = runComposeUiTest {
        setContent { KelmaTheme { NotetypesScreen(host(), NotetypeTarget(VocabTypeId, NotetypeTab.Fields), syncing = false, navigation) } }

        onNodeWithTag("field-row-0").performClick()
        onNodeWithTag("field-name-0").performTextClearance()
        onNodeWithTag("field-name-0").performTextInput("German")
        onNodeWithTag("field-rename-0").performClick()
        onNodeWithTag("field-row-1").performClick()
        onNodeWithTag("field-delete-1").performClick()
        onNodeWithText("1 note has text in this field. Deleting it removes that text when you save.").assertIsDisplayed()
        onNodeWithTag("field-delete-confirm").performClick()
        onNodeWithTag("fields-new-name").performTextInput("Example")
        onNodeWithTag("fields-add").performClick()
        onNodeWithText("Saving moves the fields of 1 note of this type to match.").assertIsDisplayed()
        onNodeWithTag("notetype-save").performClick()
        onNode(hasText("• Deletes Meaning and what notes have in it.")).assertIsDisplayed()
        onNodeWithTag("notetype-save-confirm").performClick()

        waitUntil(timeoutMillis = 5_000) { saves.isNotEmpty() }
        val (saved, fieldMap) = saves.single()
        val draft = NotetypeDraft.of(saved)
        assertEquals(listOf("German", "Article", "Example"), draft.fields.map { it.name })
        assertEquals("{{German}}", draft.templates[0].front)
        assertEquals("{{FrontSide}}<hr id=answer>", draft.templates[0].back)
        assertEquals(NotetypeFieldMap(3, listOf(0, 2, null)), fieldMap)
    }

    @Test
    fun aNewNoteTypeStartsFromAPreset() = runComposeUiTest {
        setContent { KelmaTheme { NotetypesScreen(host(), NotetypeTarget(null), syncing = false, navigation) } }

        onNodeWithTag("notetype-new").performClick()
        onNodeWithTag("preset-Cloze").performClick()
        onNodeWithTag("new-notetype-name").assertIsDisplayed()
        onNodeWithTag("new-notetype-create").performClick()

        waitUntil(timeoutMillis = 5_000) { saves.isNotEmpty() }
        val created = NotetypeDraft.of(saves.single().first)
        assertEquals("Cloze 2", created.name)
        assertTrue(created.cloze)
        assertEquals(listOf("Text", "Back Extra"), created.fields.map { it.name })
    }

    @Test
    fun advancedHtmlEditsShowAsCustomBlocks() = runComposeUiTest {
        setContent { KelmaTheme { NotetypesScreen(host(), NotetypeTarget(VocabTypeId), syncing = false, navigation) } }

        onNodeWithTag("designer-source-toggle").performClick()
        onNodeWithTag("template-source").performTextInput("<script>/* mine */</script>")
        onNodeWithTag("designer-source-toggle").performClick()
        onNodeWithText("Kept exactly as written").assertIsDisplayed()
    }

    @Test
    fun phonesGoFromTheListToOneNoteType() = runComposeUiTest {
        val model = NotetypeEditorModel()
        val open: (Long) -> Unit = { id -> host().notetype(id)?.let(model::open) }
        val actions = NotetypesScreenActions(open, {}, {}, null, { it() }, dialogOpen = false)
        setContent { KelmaTheme { MobileNotetypesScreen(model, host(), actions, navigation) } }

        onNodeWithText("Note types").assertIsDisplayed()
        onNodeWithTag("notetype-row-$VocabTypeId").performClick()
        onNodeWithTag("notetype-tab-Cards").assertIsDisplayed()
        onNodeWithTag("designer-preview").assertIsDisplayed()
        onNodeWithTag("notetype-tab-Fields").performClick()
        onNodeWithTag("field-row-0").assertIsDisplayed()
    }
}

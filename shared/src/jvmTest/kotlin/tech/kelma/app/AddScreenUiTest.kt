package tech.kelma.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AddScreenUiTest {
    @Test
    fun desktopEditorValidatesSavesAndClearsTheDraft() = runComposeUiTest {
        val saved = AtomicReference<NewNoteDraft?>(null)
        setContent {
            KelmaTheme {
                AddScreen(
                    deckNames = listOf("French", "Travel"),
                    onBack = {},
                    onSave = { draft ->
                        saved.set(draft)
                        Result.success(1)
                    },
                )
            }
        }

        onNodeWithContentDescription("Choose deck").performClick()
        onNodeWithText("Travel").performClick()
        onNodeWithTag("add-front").performTextInput("bonjour")
        onNodeWithTag("add-back").performTextInput("hello")
        onNodeWithTag("add-tags").performTextInput("french, greeting")
        onNodeWithTag("add-save").performClick()

        waitUntil(timeoutMillis = 5_000) { saved.get() != null }
        assertEquals(
            NewNoteDraft(NotetypeCatalog.BasicId, "Travel", listOf("bonjour", "hello"), listOf("french", "greeting")),
            saved.get(),
        )
        onNodeWithText("Added to Travel").assertIsDisplayed()
        onNodeWithTag("add-front").assertIsDisplayed()
        onNodeWithTag("add-back").assertIsDisplayed()
    }

    @Test
    fun noteTypesOpenFromAddBesideTheAddButton() = runComposeUiTest {
        var opened = 0
        setContent {
            KelmaTheme {
                AddScreen(
                    deckNames = listOf("French"),
                    onBack = {},
                    onSave = { Result.success(1) },
                    onNoteTypes = { opened++ },
                )
            }
        }
        onNodeWithTag("add-note-types").assertIsDisplayed().assertTextContains("Note types")
        onNodeWithTag("add-note-types").performClick()
        waitUntil(timeoutMillis = 5_000) { opened == 1 }
    }

    @Test
    fun anyNoteTypeCanBeAddedIncludingCloze() = runComposeUiTest {
        val cloze = AddNotetype.of(NotetypePreset.Cloze.create("Cloze", emptySet(), 7))
        val saved = AtomicReference<NewNoteDraft?>(null)
        setContent {
            KelmaTheme {
                AddScreen(
                    deckNames = listOf("Science"),
                    notetypes = NotetypeCatalog.builtIns + cloze,
                    onBack = {},
                    onSave = { draft ->
                        saved.set(draft)
                        Result.success(2)
                    },
                )
            }
        }

        onNodeWithText("Basic").performClick()
        onNodeWithText("Cloze").performClick()
        onNodeWithTag("add-front").performTextInput("Water boils at 100 °C")
        onNodeWithTag("add-save").performClick()
        onNodeWithText("Add a cloze deletion: select text and press […] (or type {{c1::text}})").assertIsDisplayed()
        // The button wraps the selection (here the empty cursor at the end) in the next deletion number.
        onNodeWithContentDescription("Cloze deletion c1").performClick()
        onNodeWithTag("add-front").assertTextContains("Water boils at 100 °C{{c1::}}")
        onNodeWithContentDescription("Cloze deletion c2").assertIsDisplayed()
        onNodeWithTag("add-save").performClick()

        waitUntil(timeoutMillis = 5_000) { saved.get() != null }
        assertEquals(NewNoteDraft(7, "Science", listOf("Water boils at 100 °C{{c1::}}", ""), emptyList()), saved.get())
        onNodeWithText("Added 2 cards to Science").assertIsDisplayed()
    }

    @Test
    fun deckGearAddEntryPrefillsThatDeck() = runComposeUiTest {
        setContent {
            KelmaTheme {
                AddScreen(
                    deckNames = listOf("French", "Travel"),
                    initialDeckName = "Travel",
                    onBack = {},
                    onSave = { Result.success(1) },
                )
            }
        }

        onNodeWithText("Travel").assertIsDisplayed()
    }

    @Test
    fun attachmentPickerPersistsMediaBeforeInsertingMarkup() = runComposeUiTest {
        val attached = AtomicReference<PickedMediaFile?>(null)
        val picker = object : MediaPicker {
            override suspend fun pick(kind: AttachmentKind): PickedMediaFile =
                PickedMediaFile("photo one.png", "image/png", byteArrayOf(1, 2, 3))
        }
        setContent {
            KelmaTheme {
                AddScreen(
                    deckNames = listOf("Deck"),
                    mediaPicker = picker,
                    onBack = {},
                    onAttach = { media -> attached.set(media); media.filename },
                    onSave = { Result.success(1) },
                )
            }
        }

        onNodeWithContentDescription("Attach image").performClick()
        waitUntil { attached.get() != null }
        onNodeWithTag("add-front").assertTextContains("<img src=\"photo one.png\">")
        onNodeWithText("Attached photo one.png").assertIsDisplayed()
    }

    @Test
    fun mobileEditorUsesItsOwnStackedPresentation() = runComposeUiTest {
        var saved = false
        setContent {
            var fields by remember {
                mutableStateOf(listOf(AddFieldState("Front"), AddFieldState("Back")))
            }
            var focused by remember { mutableStateOf(0) }
            val state = AddUiState(
                notetypes = NotetypeCatalog.builtIns,
                notetype = NotetypeCatalog.basic,
                deckNames = listOf("French", "Travel"),
                deckName = "French",
                fields = fields,
                focusedField = focused,
                tags = emptyList(),
                tagInput = "",
                saving = false,
                message = null,
                messageIsError = false,
                history = emptyList(),
            )
            val actions = AddActions(
                onSelectNotetype = {},
                onDeckNameChange = {},
                onFieldChange = { index, value ->
                    fields = fields.mapIndexed { i, field -> if (i == index) field.copy(value = value) else field }
                },
                onFocusField = { focused = it },
                onToggleSticky = {},
                onTogglePreview = {},
                onClearFields = {},
                onTagInputChange = {},
                onCommitTag = {},
                onRemoveTag = {},
                onSave = { saved = true },
                onBack = {},
                onSync = {},
            )
            KelmaTheme { MobileAddScreen(state, actions) }
        }

        onNodeWithText("TYPE").assertIsDisplayed()
        onNodeWithTag("add-note-types").assertIsDisplayed().assertTextContains("Note types")
        onNodeWithTag("add-front").performTextInput("hola")
        onNodeWithTag("add-back").performTextInput("hello")
        onNodeWithTag("add-save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved }
    }
}

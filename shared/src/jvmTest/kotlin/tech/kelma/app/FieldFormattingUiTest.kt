package tech.kelma.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class FieldFormattingUiTest {
    /** A collection whose saves land in memory, so the screen recomposes with the saved note type. */
    private class Host(initial: SyncedCollection) {
        var collection by mutableStateOf(initial)
        val saved = mutableListOf<SyncNotetype>()

        fun host() = NotetypeEditorHost(collection, emptySet(), { null }) { notetype, _ ->
            saved += notetype
            collection = collection.copy(notetypes = collection.notetypes + (notetype.notetypeId to notetype))
            null
        }
    }

    @Test
    fun choosingASchemeInAddConvertsAsYouTypeAndCanBeSwitchedOff() = runComposeUiTest {
        val host = Host(SyncedCollection(notetypes = NotetypeCatalog.definitions))
        setContent {
            CompositionLocalProvider(LocalNotetypes provides host.host()) {
                KelmaTheme { AddScreen(deckNames = listOf("Russian"), onBack = {}, onSave = { Result.success(1) }) }
            }
        }

        onNodeWithTag("field-typing-Front").performClick()
        onNodeWithText("Russian (Cyrillic)").performClick()
        waitUntil(timeoutMillis = 5_000) { host.saved.isNotEmpty() }
        assertEquals(FieldTypingSetting("ru"), host.saved.single().definition.fieldTypingSettings()[0])
        "chislo".forEach { onNodeWithTag("add-front").performTextInput(it.toString()) }
        onNodeWithTag("add-front").assertTextContains("число")

        onNodeWithTag("field-typing-Front").performClick()
        onNodeWithText("Convert as I type").performClick()
        onNodeWithTag("add-front").performTextInput("x")
        onNodeWithTag("add-front").assertTextContains("числоx")
        // The other field has no scheme and stays as typed.
        "chislo".forEach { onNodeWithTag("add-back").performTextInput(it.toString()) }
        onNodeWithTag("add-back").assertTextContains("chislo")
    }

    @Test
    fun theNoteEditorConvertsFieldsWithASchemeIncludingMarks() = runComposeUiTest {
        val notetype = vocabulary().let { it.copy(definition = it.definition.withFieldTyping(0, FieldTypingSetting("he"))) }
        val host = Host(SyncedCollection(notetypes = mapOf(notetype.notetypeId to notetype)))
        val row = BrowseCardRow(1, "n1", "", "", "Hebrew", "Vocabulary", emptyList(), BrowseCardState.New, null, false)
        setContent {
            CompositionLocalProvider(LocalNotetypes provides host.host()) {
                KelmaTheme {
                    BrowseInlineEditor(
                        target = BrowseEditTarget(row, listOf("Word", "Gender", "Meaning"), listOf("", "", ""), notetype.notetypeId),
                        titleColor = KelmaDesktopColors.TextMuted,
                        textSecondary = KelmaDesktopColors.TextSecondary,
                        accent = KelmaDesktopColors.Gold,
                        surfaceColor = KelmaDesktopColors.Surface,
                        borderColor = KelmaDesktopColors.Border,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                        contentPadding = 14.dp,
                        onAttach = { it.filename },
                        onSave = { null },
                        onSaved = {},
                        onCancel = {},
                    )
                }
            }
        }

        onNodeWithText("Hebrew").assertIsDisplayed()
        "k'Atab".forEach { onNodeWithTag("browse-edit-field-0").performTextInput(it.toString()) }
        onNodeWithTag("browse-edit-field-0").assertTextContains(normalizeNfc("כָּתַב"), substring = true)
    }

    @Test
    fun formattingRulesStartFromTheNotesAndSaveCompiled() = runComposeUiTest {
        val notetype = vocabulary()
        val notes = listOf("Hund" to "der", "Katze" to "die", "Haus" to "das", "Tisch" to "der").mapIndexed { index, (word, gender) ->
            SyncNote("n$index", notetype.notetypeId, listOf(word, gender, "-"))
        }
        val host = Host(
            SyncedCollection(
                notes = notes.associateBy { it.guid },
                cards = notes.mapIndexed { index, note -> index.toLong() to SyncCard(index.toLong(), note.guid, "German", 0) }.toMap(),
                notetypes = mapOf(notetype.notetypeId to notetype),
            ),
        )
        var open by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalNotetypes provides host.host()) {
                KelmaTheme { if (open) FormattingRulesDialog(notetype.notetypeId) { open = false } }
            }
        }

        onNodeWithText("No rules yet", substring = true).assertIsDisplayed()
        onNodeWithTag("formatting-add-rule").performClick()
        onNodeWithTag("formatting-field-0").assertTextContains("Gender")
        onNodeWithTag("formatting-values-0-0").assertTextEquals("der")
        onNodeWithTag("formatting-values-0-1").assertTextEquals("die")
        onNodeWithTag("formatting-values-0-2").assertTextEquals("das")
        onNodeWithTag("formatting-save").performClick()

        waitUntil(timeoutMillis = 5_000) { host.saved.isNotEmpty() && !open }
        val saved = host.saved.single().definition
        val rule = saved.formattingRules().single()
        assertEquals("Gender", rule.field)
        assertEquals(listOf("Word", "Gender"), rule.targets)
        // The conventional gender colours: der blue, die red, das green.
        assertEquals(mapOf("der" to "blue", "das" to "green", "die" to "red"), rule.styles.associate { it.values.single() to it.color })
        assertTrue(NotetypeFormatting.CssBegin in saved.css())
    }

    private fun vocabulary() = SyncNotetype(
        7,
        "Vocabulary",
        buildJsonObject {
            putJsonArray("flds") { listOf("Word", "Gender", "Meaning").forEach { addJsonObject { put("name", it) } } }
            putJsonArray("tmpls") {
                addJsonObject {
                    put("name", "Card 1")
                    put("ord", 0)
                    put("qfmt", "{{Word}}")
                    put("afmt", "{{FrontSide}}<hr id=answer>{{Gender}} {{Meaning}}")
                }
            }
            put("css", ".card {}")
        },
    )
}

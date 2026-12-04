package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Note types screen hosts the no-code field features: a field's typing and the Formatting tab. */
@OptIn(ExperimentalTestApi::class)
class NotetypesNoCodeFieldsUiTest {
    private val saves = CopyOnWriteArrayList<SyncNotetype>()
    private val navigation = NotetypesNavigation({}, {}, {}, {}, {}, {})

    private fun host() = NotetypeEditorHost(downloaded(), emptySet(), { null }) { notetype, _ ->
        saves += notetype
        null
    }

    @Test
    fun aFieldsTypingIsChosenInItsSettingsAndSavedWithTheNoteType() = runComposeUiTest {
        setContent { KelmaTheme { NotetypesScreen(host(), NotetypeTarget(VocabTypeId, NotetypeTab.Fields), syncing = false, navigation) } }

        onNodeWithTag("field-row-0").performClick()
        onNodeWithTag("field-typing-setting-Word").performScrollTo().performClick()
        onNodeWithText("Hebrew (with niqqud)").performClick()
        onNodeWithText("⌨ Hebrew").performScrollTo()
        onNodeWithTag("notetype-save").performClick()
        onNodeWithText("• Types Word as Hebrew (with niqqud).").assertExists()
        onNodeWithTag("notetype-save-confirm").performClick()

        waitUntil(timeoutMillis = 5_000) { saves.isNotEmpty() }
        assertEquals(FieldTypingSetting("he"), saves.single().definition.fieldTypingSettings()[0])
    }

    @Test
    fun formattingRulesInStylingEditTheDraftAndSaveCarriesThem() = runComposeUiTest {
        setContent { KelmaTheme { NotetypesScreen(host(), NotetypeTarget(VocabTypeId, NotetypeTab.Styling), syncing = false, navigation) } }

        onNodeWithTag("formatting-add-rule").performScrollTo().performClick()
        onNodeWithTag("formatting-field-0").performScrollTo()
        onNodeWithTag("notetype-save").performClick()
        onNodeWithText("• Changes the formatting rules (1 after saving).").assertExists()
        onNodeWithTag("notetype-save-confirm").performClick()

        waitUntil(timeoutMillis = 5_000) { saves.isNotEmpty() }
        val definition = saves.single().definition
        val rule = definition.formattingRules().single()
        assertEquals("Article", rule.field)
        assertEquals(listOf("blue"), rule.styles.map { it.color })
        // The screen saves through CollectionContentEditor in the app; the draft it hands over carries the rules.
        assertTrue(NotetypeFormatting.CssBegin in NotetypeFormatting.compile(definition).let { (it["css"] as kotlinx.serialization.json.JsonPrimitive).content })
    }
}

package tech.kelma.app

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Note types screen's draft and the no-code field features: rules follow fields, generated markup stays out. */
class NotetypeDraftFormattingTest {
    private val rule = FormattingRule(
        "Gender",
        listOf("Word", "Gender"),
        styles = listOf(FormattingValueStyle(listOf("der"), color = "blue")),
    )

    @Test
    fun theDraftShowsTemplatesAndCssWithoutGeneratedMarkupAndSavingCompilesItAgain() {
        val saved = SyncNotetype(9, "German", NotetypeFormatting.compile(german().withFormattingRules(listOf(rule))))
        val draft = NotetypeDraft.of(saved)
        assertEquals("{{Word}}", draft.templates.single().front)
        assertEquals(".card {}", draft.css)
        val again = NotetypeFormatting.compile(draft.toNotetype { 1L }.definition)
        assertEquals(saved.definition.template("qfmt"), again.template("qfmt"))
        assertTrue(NotetypeFormatting.CssBegin in (again["css"] as JsonPrimitive).content)
    }

    @Test
    fun renamingOrDeletingAFieldKeepsTheRulesInStep() {
        val draft = NotetypeDraft.of(SyncNotetype(9, "German", german().withFormattingRules(listOf(rule))))
        val renamed = draft.renameField(1, "Genus")
        assertEquals(listOf(rule.copy(field = "Genus", targets = listOf("Word", "Genus"))), renamed.definition.formattingRules())
        val withoutGender = draft.deleteField(1)
        assertTrue(withoutGender.definition.formattingRules().isEmpty())
        val withoutWord = draft.deleteField(0).definition.formattingRules().single()
        assertEquals(listOf("Gender"), withoutWord.targets)
    }

    @Test
    fun fieldTypingIsAFieldSettingThatSurvivesReorderingAndSaving() {
        val draft = NotetypeDraft.of(SyncNotetype(9, "German", german()))
            .withFieldTyping(0, FieldTypingSetting("ru"))
            .moveField(0, 1)
        val saved = draft.toNotetype { 1L }.definition
        assertEquals(listOf(null, FieldTypingSetting("ru")), saved.fieldTypingSettings())
        assertEquals(listOf(null, null), NotetypeDraft.of(SyncNotetype(9, "German", saved)).withFieldTyping(1, null).toNotetype { 1L }.definition.fieldTypingSettings())
    }

    private fun german(): JsonObject = buildJsonObject {
        putJsonArray("flds") { listOf("Word", "Gender").forEach { addJsonObject { put("name", it) } } }
        putJsonArray("tmpls") {
            addJsonObject {
                put("name", "Card 1")
                put("ord", 0)
                put("qfmt", "{{Word}}")
                put("afmt", "{{FrontSide}}<hr id=answer>{{Gender}}")
            }
        }
        put("css", ".card {}")
    }

    private fun JsonObject.template(side: String): String =
        (((this["tmpls"] as JsonArray)[0] as JsonObject)[side] as JsonPrimitive).content
}

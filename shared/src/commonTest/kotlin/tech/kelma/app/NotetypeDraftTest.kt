package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

class NotetypeDraftTest {
    private val vocabulary = NotetypePreset.BasicReversed.create("Vocabulary", emptySet(), 1_700_000_000_000)

    @Test
    fun renamingAFieldRenamesEveryReference() {
        val template = "{{#Back}}<b>{{Back}}</b>{{/Back}} {{type:nc:Back}} {{tts de_DE speed=0.9:Back}} {{ Back }} {{Backside}}"
        assertEquals(
            "{{#Answer}}<b>{{Answer}}</b>{{/Answer}} {{type:nc:Answer}} {{tts de_DE speed=0.9:Answer}} {{ Answer }} {{Backside}}",
            TemplateFieldReferences.rename(template, "Back", "Answer"),
        )
        val draft = NotetypeDraft.of(vocabulary).renameField(1, "Answer")
        assertEquals(listOf("Front", "Answer"), draft.fields.map { it.name })
        assertEquals("{{Answer}}", draft.templates[1].front)
        assertFalse(draft.fieldsMoved)
    }

    @Test
    fun deletingAFieldRendersAsIfItWereEmpty() {
        assertEquals(
            "<p>Kept</p> <i>no notes</i> !",
            TemplateFieldReferences.remove("<p>Kept</p>{{#Notes}}<hr>{{Notes}}{{/Notes}} {{^Notes}}<i>no notes</i>{{/Notes}} {{Notes}}!", "Notes"),
        )
    }

    @Test
    fun fieldChangesTrackWhereNotesFieldsGo() {
        val draft = NotetypeDraft.of(vocabulary).addField("Example").moveField(2, 0).deleteField(1)
        assertEquals(listOf("Example", "Back"), draft.fields.map { it.name })
        assertEquals(listOf(null, 1), draft.fieldMap)
        assertTrue(draft.fieldsMoved)
        assertEquals(listOf("The front of Card 1 shows no field, so it would never make a card."), draft.problems())
    }

    @Test
    fun fieldNamesFollowAnkiRules() {
        val draft = NotetypeDraft.of(vocabulary)
        listOf("", "  ", "#x", "a:b", "a{b", "Tags", "front").forEach { name ->
            assertFailsWith<IllegalArgumentException>(name) { draft.addField(name) }
        }
        assertEquals("Example", draft.addField("  Example ").fields.last().name)
    }

    @Test
    fun clozeAndOcclusionFieldsAreProtected() {
        val cloze = NotetypeDraft.of(NotetypePreset.Cloze.create("Cloze", emptySet(), 1))
        assertNotNull(cloze.deleteBlocker(0))
        assertNull(cloze.deleteBlocker(1))
        val occlusion = NotetypeDraft.of(NotetypePreset.ImageOcclusion.create("IO", emptySet(), 1))
        assertEquals((0..3).map { true } + false, occlusion.fields.indices.map { occlusion.deleteBlocker(it) != null })
    }

    @Test
    fun savingKeepsUnknownKeysAndGivesNewFieldsAnId() {
        val withExtras = vocabulary.copy(
            definition = JsonObject(
                vocabulary.definition + ("kelmaRules" to JsonPrimitive("kept")) + (
                    "flds" to JsonArray(
                        (vocabulary.definition["flds"] as JsonArray).mapIndexed { index, field ->
                            JsonObject(field.jsonObject + ("kelmaInput" to JsonPrimitive("f$index")) + ("id" to JsonPrimitive(100L + index)))
                        },
                    )
                    ),
            ),
        )
        val saved = NotetypeDraft.of(withExtras).moveField(1, 0).addField("Notes").toNotetype { 777L }
        val fields = (saved.definition["flds"] as JsonArray).map { it.jsonObject }
        assertEquals("kept", saved.definition["kelmaRules"]?.jsonPrimitive?.content)
        assertEquals(listOf("Back", "Front", "Notes"), fields.map { it["name"]?.jsonPrimitive?.content })
        assertEquals(listOf("f1", "f0", null), fields.map { it["kelmaInput"]?.jsonPrimitive?.content })
        assertEquals(listOf(101L, 100L, 777L), fields.map { it.getValue("id").jsonPrimitive.long })
        assertEquals(listOf(0, 1, 2), fields.map { it.getValue("ord").jsonPrimitive.content.toInt() })
        assertEquals("1", saved.definition["sortf"]?.jsonPrimitive?.content)
    }

    @Test
    fun presetsMatchAnkisStockNoteTypes() {
        val basic = NotetypePreset.Basic.create("Basic", emptySet(), 5)
        assertEquals(5L, basic.notetypeId)
        assertEquals(6L, NotetypePreset.Basic.create("Basic", setOf(5L), 5).notetypeId)
        val draft = NotetypeDraft.of(NotetypePreset.TypeAnswer.create("Typing", emptySet(), 1))
        assertEquals("{{Front}}\n\n{{type:Back}}", draft.templates.single().front)
        assertTrue(NotetypeDraft.of(NotetypePreset.Cloze.create("Cloze", emptySet(), 1)).cloze)
        assertEquals(emptyList(), NotetypePreset.entries.flatMap { NotetypeDraft.of(it.create(it.label, emptySet(), 1)).problems() })
    }

    @Test
    fun fieldMapsMoveRevertAndCombine() {
        val map = NotetypeFieldMap(3, listOf(2, null, 0))
        assertEquals(listOf("c", "", "a"), map.apply(listOf("a", "b", "c")))
        assertEquals(listOf("a", "b-synced", "c"), map.revert(listOf("c", "new", "a"), listOf("a0", "b-synced", "c0")))
        assertEquals(listOf("a", "", "c"), map.revert(listOf("c", "new", "a"), null))
        val next = NotetypeFieldMap(3, listOf(2, 0))
        assertEquals(NotetypeFieldMap(3, listOf(0, 2)), map.then(next))
        assertTrue(NotetypeFieldMap(3, listOf(2, 1, 0)).then(NotetypeFieldMap(3, listOf(2, 1, 0))).isIdentity)
    }
}

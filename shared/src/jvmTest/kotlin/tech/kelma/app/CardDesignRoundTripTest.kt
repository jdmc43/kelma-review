package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Designer ↔ HTML on real templates: Anki's stock note types (made by the official Anki library) and complex
 * community-style templates (`resources/templates`, see its README).
 */
class CardDesignRoundTripTest {
    private val sides: List<Pair<String, String>> = listOf("anki-stock-notetypes.json", "community-templates.json").flatMap { file ->
        notetypes(file).flatMap { notetype ->
            val name = notetype.getValue("name").jsonPrimitive.content
            notetype.getValue("templates").jsonArray.map { it.jsonObject }.flatMap { template ->
                val card = template.getValue("name").jsonPrimitive.content
                listOf(
                    "$name / $card front" to template.getValue("qfmt").jsonPrimitive.content,
                    "$name / $card back" to template.getValue("afmt").jsonPrimitive.content,
                )
            }
        }
    }

    @Test
    fun everyTemplateComesBackUnchangedFromTheDesigner() {
        assertTrue(sides.size >= 20, "fixtures loaded")
        sides.forEach { (name, template) -> assertEquals(template, CardLayout.parse(template).html(), name) }
    }

    @Test
    fun designerBlocksRebuildToTheSameBlocks() {
        sides.forEach { (name, template) ->
            val layout = CardLayout.parse(template)
            val rebuilt = layout.copy(blocks = layout.blocks.map { it.edited() })
            val reparsed = CardLayout.parse(rebuilt.html())
            assertEquals(layout.blocks.map(::settings), reparsed.blocks.map(::settings), name)
        }
    }

    @Test
    fun editingOneBlockKeepsEveryOtherPieceOfMarkup() {
        sides.forEach { (name, template) ->
            val layout = CardLayout.parse(template)
            val index = layout.blocks.indexOfFirst { it is FieldBlock }
            if (index < 0) return@forEach
            val field = layout.blocks[index] as FieldBlock
            val edited = layout.replace(index, field.copy(style = field.style.copy(bold = !field.style.bold)))
            val html = edited.html()
            layout.blocks.filterIndexed { i, _ -> i != index }.forEach { block ->
                assertTrue(block.html in html, "$name keeps ${block.html.take(40)}")
            }
            assertEquals(!field.style.bold, (CardLayout.parse(html).blocks[index] as FieldBlock).style.bold, name)
        }
    }

    @Test
    fun ankiStockTemplatesAreFullyDesignable() {
        notetypes("anki-stock-notetypes.json").filter { it.getValue("name").jsonPrimitive.content != "Image Occlusion" }
            .forEach { notetype ->
                notetype.getValue("templates").jsonArray.forEach { template ->
                    listOf("qfmt", "afmt").forEach { side ->
                        val layout = CardLayout.parse(template.jsonObject.getValue(side).jsonPrimitive.content)
                        assertTrue(layout.blocks.none { it is CustomBlock }, "${notetype["name"]} $side: $layout")
                    }
                }
            }
    }

    @Test
    fun presetsAreAnkisStockNoteTypes() {
        val stock = notetypes("anki-stock-notetypes.json").associateBy { it.getValue("name").jsonPrimitive.content }
        NotetypePreset.entries.forEach { preset ->
            val expected = stock.getValue(preset.label)
            val draft = NotetypeDraft.of(preset.create(preset.label, emptySet(), 1))
            assertEquals(expected.getValue("fields").jsonArray.map { it.jsonPrimitive.content }, draft.fields.map { it.name }, preset.label)
            assertEquals(
                expected.getValue("preventDeletion").jsonArray.map { it.jsonPrimitive.content.toBoolean() },
                draft.fields.map { it.preventDeletion },
                preset.label,
            )
            assertEquals(
                expected.getValue("templates").jsonArray.map { it.jsonObject.let { t -> listOf(t["name"], t["qfmt"], t["afmt"]).map { v -> v?.jsonPrimitive?.content } } },
                draft.templates.map { listOf(it.name, it.front, it.back) },
                preset.label,
            )
            assertEquals(expected.getValue("css").jsonPrimitive.content, draft.css, preset.label)
            assertEquals(expected.getValue("type").jsonPrimitive.content == "1", draft.cloze, preset.label)
        }
    }

    @Test
    fun complexMarkupStaysCustom() {
        val medical = notetypes("community-templates.json").first { "Medical" in it.getValue("name").jsonPrimitive.content }
        val back = medical.getValue("templates").jsonArray[0].jsonObject.getValue("afmt").jsonPrimitive.content
        val custom = CardLayout.parse(back).blocks.filterIsInstance<CustomBlock>().joinToString("\n") { it.markup }
        listOf("<script>", "{{#Lecture Notes}}", "<details>", "onclick=\"toggle('notes', this)\"").forEach {
            assertTrue(it in custom, "custom keeps $it")
        }
    }

    private fun settings(block: DesignBlock): DesignBlock = when (block) {
        is FieldBlock -> block.copy(lead = "", source = null, wrapper = block.wrapper ?: BlockWrapper())
        is TextBlock -> block.copy(lead = "", source = null, wrapper = block.wrapper ?: BlockWrapper())
        is TypeAnswerBlock -> block.copy(lead = "", source = null)
        is FrontSideBlock -> block.copy(lead = "", source = null)
        is DividerBlock -> block.copy(lead = "", source = null)
        is CustomBlock -> block.copy(lead = "")
    }

    private fun notetypes(file: String) = Json.parseToJsonElement(
        requireNotNull(javaClass.classLoader.getResourceAsStream("templates/$file")) { file }.use { it.readBytes() }.decodeToString(),
    ).jsonObject.getValue("notetypes").jsonArray.map { it.jsonObject as JsonObject }
}

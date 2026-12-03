package tech.kelma.app

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The note types a new one can start from: Anki's standard ones, with the same fields, templates and styling,
 * so notes made from them behave the same in Anki and on the web.
 */
enum class NotetypePreset(val label: String, val summary: String) {
    Basic("Basic", "A front and a back: one card."),
    BasicReversed("Basic (and reversed card)", "Two cards per note: front → back and back → front."),
    Cloze("Cloze", "Hide parts of a text with {{c1::…}}; one card per deletion."),
    TypeAnswer("Basic (type in the answer)", "Type the back on the front, then see what you got right."),
    ImageOcclusion("Image Occlusion", "Cover parts of a picture; one card per covered area."),
    ;

    /** A new note type of this kind called [name], with an ID unlike any in [existingIds]. */
    fun create(name: String, existingIds: Set<Long>, nowMillis: Long): SyncNotetype {
        var id = nowMillis.coerceAtLeast(1)
        while (id in existingIds) id++
        return SyncNotetype(notetypeId = id, name = name.trim(), definition = definition(name.trim()))
    }

    private fun definition(name: String): JsonObject = when (this) {
        Basic -> standard(name, StockKindBasic, listOf("Front", "Back"), listOf(template("Card 1", "{{Front}}", BasicBack)))
        BasicReversed -> standard(
            name,
            StockKindBasicReversed,
            listOf("Front", "Back"),
            listOf(template("Card 1", "{{Front}}", BasicBack), template("Card 2", "{{Back}}", ReversedBack)),
        )
        Cloze -> standard(
            name,
            StockKindCloze,
            listOf("Text", "Back Extra"),
            listOf(template("Cloze", "{{cloze:Text}}", "{{cloze:Text}}<br>\n{{Back Extra}}")),
            cloze = true,
        )
        TypeAnswer -> standard(
            name,
            StockKindTypeAnswer,
            listOf("Front", "Back"),
            listOf(template("Card 1", "{{Front}}\n\n{{type:Back}}", "{{Front}}\n\n<hr id=answer>\n\n{{type:Back}}")),
        )
        ImageOcclusion -> standard(
            name,
            StockKindImageOcclusion,
            listOf("Occlusion", "Image", "Header", "Back Extra", "Comments"),
            listOf(template("Image Occlusion", OcclusionFront, OcclusionBack)),
            cloze = true,
            css = OcclusionCss,
        )
    }

    private fun standard(
        name: String,
        stockKind: Int,
        fields: List<String>,
        templates: List<JsonObject>,
        cloze: Boolean = false,
        css: String = if (cloze) BasicCss + ClozeCss else BasicCss,
    ): JsonObject = buildJsonObject {
        put("name", name)
        put("type", if (cloze) 1 else 0)
        put("sortf", 0)
        put("originalStockKind", stockKind)
        put(
            "flds",
            JsonArray(
                fields.mapIndexed { index, field ->
                    buildJsonObject {
                        put("name", field)
                        put("ord", index)
                        if (stockKind == StockKindCloze && index == 0) put("preventDeletion", true)
                        if (stockKind == StockKindImageOcclusion) {
                            // Anki's occlusion roles: the editor finds each field by its tag.
                            put("tag", index)
                            put("preventDeletion", index < fields.lastIndex)
                        }
                    }
                },
            ),
        )
        put("tmpls", JsonArray(templates.mapIndexed { index, template -> JsonObject(template + ("ord" to JsonPrimitive(index))) }))
        put("css", css)
    }

    private fun template(name: String, front: String, back: String): JsonObject = buildJsonObject {
        put("name", name)
        put("qfmt", front)
        put("afmt", back)
    }

    private companion object {
        const val StockKindBasic = 1
        const val StockKindBasicReversed = 2
        const val StockKindTypeAnswer = 4
        const val StockKindCloze = 5
        const val StockKindImageOcclusion = 6
        const val BasicBack = "{{FrontSide}}\n\n<hr id=answer>\n\n{{Back}}"
        const val ReversedBack = "{{FrontSide}}\n\n<hr id=answer>\n\n{{Front}}"
        const val BasicCss = ".card {\n    font-family: arial;\n    font-size: 20px;\n    line-height: 1.5;\n" +
            "    text-align: center;\n    color: black;\n    background-color: white;\n}\n"
        const val ClozeCss = ".cloze {\n    font-weight: bold;\n    color: blue;\n}\n.nightMode .cloze {\n    color: lightblue;\n}\n"
        val OcclusionCss = "#image-occlusion-canvas {\n    --inactive-shape-color: #ffeba2;\n" +
            "    --active-shape-color: #ff8e8e;\n    --inactive-shape-border: 1px #212121;\n" +
            "    --active-shape-border: 1px #212121;\n    --highlight-shape-color: #ff8e8e00;\n" +
            "    --highlight-shape-border: 1px #ff8e8e;\n}\n\n" + BasicCss.replace("    line-height: 1.5;\n", "")
        const val OcclusionSetup = "<div id=\"err\"></div>\n<div id=\"image-occlusion-container\">\n    {{Image}}\n" +
            "    <canvas id=\"image-occlusion-canvas\"></canvas>\n</div>\n<script>\ntry {\n" +
            "    anki.imageOcclusion.setup();\n} catch (exc) {\n" +
            "    document.getElementById(\"err\").innerHTML = `Error loading image occlusion. " +
            "Is your Anki version up to date?<br><br>\${exc}`;\n}\n</script>\n"
        const val OcclusionFront = "{{#Header}}<div>{{Header}}</div>{{/Header}}\n" +
            "<div style=\"display: none\">{{cloze:Occlusion}}</div>\n" + OcclusionSetup
        const val OcclusionBack = OcclusionFront + "\n<div><button id=\"toggle\">Toggle Masks</button></div>\n" +
            "{{#Back Extra}}<div>{{Back Extra}}</div>{{/Back Extra}}\n"
    }
}

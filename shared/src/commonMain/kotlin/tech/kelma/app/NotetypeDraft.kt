package tech.kelma.app

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A field of a [NotetypeDraft]. [baseIndex] is its position in the saved note type (null for a new field). */
data class DraftField(val name: String, val baseIndex: Int?, val config: JsonObject = JsonObject(emptyMap())) {
    /** Anki marks fields a kind of note type needs (cloze text, image occlusion's fields) as not deletable. */
    val preventDeletion: Boolean get() = (config["preventDeletion"] as? JsonPrimitive)?.booleanOrNull == true
}

data class DraftTemplate(val name: String, val front: String, val back: String, val config: JsonObject = JsonObject(emptyMap()))

/**
 * A note type being edited: name, fields, card templates and styling. Keys Kelma doesn't edit (in the
 * definition, each field and each template) pass through untouched, so Anki's settings and other Kelma
 * features' settings survive. Field operations keep templates in step (a renamed field is renamed in every
 * template; a deleted one disappears as if it were empty), and [fieldMap] tells how notes' fields move.
 */
data class NotetypeDraft(
    val id: Long,
    val name: String,
    val fields: List<DraftField>,
    val templates: List<DraftTemplate>,
    val css: String,
    val definition: JsonObject,
    val baseFieldCount: Int,
) {
    val cloze: Boolean
        get() = (definition["type"] as? JsonPrimitive)?.intOrNull == 1 ||
            templates.firstOrNull()?.front?.let { TemplateFieldReferences.usesCloze(it) } == true

    /** For each field, its position among the saved note type's fields (null = new), in field order. */
    val fieldMap: List<Int?> get() = fields.map(DraftField::baseIndex)

    /** Whether notes' fields move: a field was added, deleted or reordered (a rename moves nothing). */
    val fieldsMoved: Boolean get() = fieldMap != List(baseFieldCount) { it }

    fun renamed(name: String): NotetypeDraft = copy(name = name)

    fun withCss(css: String): NotetypeDraft = copy(css = css)

    fun withTemplate(index: Int, template: DraftTemplate): NotetypeDraft =
        copy(templates = templates.mapIndexed { i, old -> if (i == index) template else old })

    fun addField(name: String): NotetypeDraft {
        val clean = checkedFieldName(name, except = null)
        return copy(fields = fields + DraftField(clean, null))
    }

    fun renameField(index: Int, name: String): NotetypeDraft {
        val old = fields[index].name
        val clean = checkedFieldName(name, except = index)
        if (clean == old) return this
        return copy(
            fields = fields.mapIndexed { i, field -> if (i == index) field.copy(name = clean) else field },
            templates = templates.map {
                it.copy(
                    front = TemplateFieldReferences.rename(it.front, old, clean),
                    back = TemplateFieldReferences.rename(it.back, old, clean),
                )
            },
            definition = definition.renameFormattingField(old, clean),
        )
    }

    /** Field [index] with its typing conversion replaced (null turns it off). */
    fun withFieldTyping(index: Int, setting: FieldTypingSetting?): NotetypeDraft =
        copy(fields = fields.mapIndexed { i, field -> if (i == index) field.copy(config = field.config.withTyping(setting)) else field })

    /** The note type's formatting rules replaced; saving compiles them into the templates and CSS. */
    fun withFormattingRules(rules: List<FormattingRule>): NotetypeDraft = copy(definition = definition.withFormattingRules(rules))

    fun moveField(from: Int, to: Int): NotetypeDraft {
        if (from !in fields.indices || to !in fields.indices || from == to) return this
        val reordered = fields.toMutableList()
        reordered.add(to, reordered.removeAt(from))
        return copy(fields = reordered)
    }

    /** Why [index] can't be deleted, or null when it can. */
    fun deleteBlocker(index: Int): String? {
        val field = fields[index]
        return when {
            fields.size == 1 -> "A note type needs at least one field."
            cloze && templates.any { TemplateFieldReferences.usesCloze(it.front, field.name) } ->
                "${field.name} holds the cloze deletions. Change the template to use another field first."
            field.preventDeletion -> "${field.name} is required by this kind of note type."
            else -> null
        }
    }

    fun deleteField(index: Int): NotetypeDraft {
        deleteBlocker(index)?.let { throw IllegalArgumentException(it) }
        val name = fields[index].name
        return copy(
            fields = fields.filterIndexed { i, _ -> i != index },
            templates = templates.map {
                it.copy(
                    front = TemplateFieldReferences.remove(it.front, name),
                    back = TemplateFieldReferences.remove(it.back, name),
                )
            },
            definition = definition.removeFormattingField(name),
        )
    }

    /** Templates that use the field (for the delete warning). */
    fun templatesUsing(index: Int): List<String> = templates.filter {
        TemplateFieldReferences.uses(it.front, fields[index].name) || TemplateFieldReferences.uses(it.back, fields[index].name)
    }.map(DraftTemplate::name)

    /** Problems that would make cards fail; saving is refused while there are any. */
    fun problems(): List<String> = buildList {
        if (name.isBlank()) add("Give the note type a name.")
        templates.forEach { template ->
            val front = template.front
            val names = fields.map(DraftField::name).toSet()
            if (cloze && !TemplateFieldReferences.usesCloze(front)) {
                add("The front of ${template.name} needs a cloze block ({{cloze:Field}}).")
            } else if (!cloze && TemplateFieldReferences.fieldsIn(front).none { it in names }) {
                add("The front of ${template.name} shows no field, so it would never make a card.")
            }
            (TemplateFieldReferences.fieldsIn(front) + TemplateFieldReferences.fieldsIn(template.back))
                .filter { it !in names && it !in SpecialTemplateFields }
                .distinct()
                .forEach { add("${template.name} uses {{$it}}, but there is no field called $it.") }
        }
    }

    /** The note type to save. Fields keep their settings; new ones get an Anki field ID from [newFieldId]. */
    fun toNotetype(newFieldId: () -> Long): SyncNotetype {
        val sortField = (definition["sortf"] as? JsonPrimitive)?.intOrNull ?: 0
        val updates = buildMap {
            put("flds", JsonArray(fields.mapIndexed { index, field -> field.json(index, newFieldId) }))
            put(
                "tmpls",
                JsonArray(
                    templates.mapIndexed { index, template ->
                        JsonObject(
                            template.config + mapOf(
                                "name" to JsonPrimitive(template.name),
                                "ord" to JsonPrimitive(index),
                                "qfmt" to JsonPrimitive(template.front),
                                "afmt" to JsonPrimitive(template.back),
                            ),
                        )
                    },
                ),
            )
            put("css", JsonPrimitive(CardPalette.ensureNightCss(css, templates.flatMap { listOf(it.front, it.back) })))
            put("sortf", JsonPrimitive(fields.indexOfFirst { it.baseIndex == sortField }.coerceAtLeast(0)))
            if ("name" in definition) put("name", JsonPrimitive(name))
        }
        return SyncNotetype(notetypeId = id, name = name.trim(), definition = JsonObject(definition + updates))
    }

    private fun DraftField.json(index: Int, newFieldId: () -> Long): JsonObject {
        val withId = if ((config["id"] as? JsonPrimitive)?.longOrNull != null) config else config + ("id" to JsonPrimitive(newFieldId()))
        return JsonObject(withId + mapOf("name" to JsonPrimitive(name), "ord" to JsonPrimitive(index)))
    }

    private fun checkedFieldName(name: String, except: Int?): String {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "A field needs a name." }
        require(clean.first() !in "#/^") { "A field name can't start with #, / or ^." }
        require(clean.none { it in ":\"{}" }) { "A field name can't contain :, \", { or }." }
        require(clean !in SpecialTemplateFields) { "$clean is a name templates use for something else." }
        require(fields.withIndex().none { (i, f) -> i != except && f.name.equals(clean, ignoreCase = true) }) {
            "There is already a field called $clean."
        }
        return clean
    }

    companion object {
        fun of(notetype: SyncNotetype): NotetypeDraft {
            val definition = notetype.definition
            val fieldObjects = (definition["flds"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val fields = if (fieldObjects.isNotEmpty()) {
                fieldObjects.mapIndexed { index, field -> DraftField(field.text("name"), index, field) }
            } else {
                definition.fieldNames(0).mapIndexed { index, name -> DraftField(name, index) }
            }
            // The markup formatting rules generate stays out of the draft; saving compiles it again.
            val generated = FormattingKey in definition
            fun source(html: String) = if (generated) NotetypeFormatting.stripWrappers(html) else html
            val templates = (definition["tmpls"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .sortedBy { (it["ord"] as? JsonPrimitive)?.intOrNull ?: Int.MAX_VALUE }
                .mapIndexed { index, template ->
                    DraftTemplate(
                        template.text("name").ifBlank { "Card ${index + 1}" },
                        source(template.text("qfmt")),
                        source(template.text("afmt")),
                        template,
                    )
                }
            val css = definition.text("css").let { if (generated) NotetypeFormatting.stripCss(it) else it }
            return NotetypeDraft(notetype.notetypeId, notetype.name, fields, templates, css, definition, fields.size)
        }

        private fun JsonObject.text(key: String): String =
            runCatching { getValue(key).jsonPrimitive.content }.getOrDefault("")
    }
}

/** Names a template can use without a field of that name. */
internal val SpecialTemplateFields = setOf("FrontSide", "Tags", "Deck", "Subdeck", "Card", "CardFlag", "Type")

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

/**
 * A card template of a [NotetypeDraft]. Its cards are numbered by its [ord], which it keeps when another template is
 * removed; a new template has none until it's saved.
 */
data class DraftTemplate(
    val name: String,
    val front: String,
    val back: String,
    val config: JsonObject = JsonObject(emptyMap()),
) {
    val ord: Int? get() = (config["ord"] as? JsonPrimitive)?.intOrNull
}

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

    /**
     * A new card template, a copy of template [from] named [name] (or the next "Card N"): each note gets a card of
     * it when it shows something for the note. Cloze note types have one template.
     */
    fun addTemplate(from: Int, name: String? = null): NotetypeDraft {
        require(!cloze) { "A cloze note type has one card template; each cloze deletion makes a card." }
        val source = templates[from]
        val chosen = name ?: generateSequence(templates.size + 1) { it + 1 }.map { "Card $it" }
            .first { candidate -> templates.none { it.name.equals(candidate, ignoreCase = true) } }
        val clean = checkedTemplateName(chosen, except = null)
        return copy(templates = templates + DraftTemplate(clean, source.front, source.back))
    }

    /** Template [index] renamed; a blank or repeated name is a [problems] until it's changed. */
    fun renameTemplate(index: Int, name: String): NotetypeDraft =
        withTemplate(index, templates[index].copy(name = name))

    /** Why template [index] can't be removed, or null when it can. */
    fun removeTemplateBlocker(index: Int): String? = when {
        templates.size == 1 -> "A note type needs at least one card template."
        cloze -> "A cloze note type has one card template."
        else -> null
    }

    /** Template [index] removed: its cards are deleted when the note type is saved. */
    fun removeTemplate(index: Int): NotetypeDraft {
        removeTemplateBlocker(index)?.let { throw IllegalArgumentException(it) }
        return copy(templates = templates.filterIndexed { i, _ -> i != index })
    }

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
        if (templates.any { it.name.isBlank() }) add("Give every card a name.")
        templates.groupBy { it.name.trim().lowercase() }.values.filter { it.size > 1 && it[0].name.isNotBlank() }
            .forEach { add("Two cards are called ${it[0].name.trim()}.") }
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
                    templates.withOrdinals().map { (template, ord) ->
                        JsonObject(
                            template.config + mapOf(
                                "name" to JsonPrimitive(template.name.trim()),
                                "ord" to JsonPrimitive(ord),
                                "qfmt" to JsonPrimitive(template.front),
                                "afmt" to JsonPrimitive(template.back),
                            ),
                        )
                    },
                ),
            )
            removedOrdinals().takeIf { it.isNotEmpty() }?.let { removed ->
                put(RemovedTemplatesKey, JsonArray(removed.map(::JsonPrimitive)))
            }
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

    /** The ordinals of every template removed so far, before and in this draft. */
    private fun removedOrdinals(): List<Int> {
        val kept = templates.mapNotNull(DraftTemplate::ord).toSet()
        return (definition.removedTemplateOrdinals() + definition.templateOrdinals()).filter { it !in kept }.sorted()
    }

    /** Each template with its ordinal: its own, or (new) the next after any it had or has, so none is reused. */
    private fun List<DraftTemplate>.withOrdinals(): List<Pair<DraftTemplate, Int>> {
        val known = mapNotNull(DraftTemplate::ord) + definition.templateOrdinals() +
            definition.removedTemplateOrdinals()
        var next = (known.maxOrNull() ?: -1) + 1
        return map { template -> template to (template.ord ?: next++) }
    }

    private fun checkedTemplateName(name: String, except: Int?): String {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "A card template needs a name." }
        require(templates.withIndex().none { (i, t) -> i != except && t.name.equals(clean, ignoreCase = true) }) {
            "There is already a card template called $clean."
        }
        return clean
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

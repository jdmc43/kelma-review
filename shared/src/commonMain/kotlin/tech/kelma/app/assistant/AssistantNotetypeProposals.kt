package tech.kelma.app.assistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tech.kelma.app.NotetypeFormatting
import tech.kelma.app.SyncNote
import tech.kelma.app.SyncNotetype
import tech.kelma.app.templatePosition
import tech.kelma.app.templateOrdinals

private val TemplateToken = Regex("""\{\{\s*([^{}]+?)\s*\}\}""")
private val SpecialFields = setOf("FrontSide", "Tags", "Deck", "Subdeck", "Card", "CardFlag", "Type")

internal fun AssistantResolver.proposeEditNoteType(arguments: JsonObject): AssistantProposalDraft {
    val notetype = notetype(arguments.requireString("note_type"))
    val names = fieldNames(notetype)
    val templates = (notetype.definition["tmpls"] as? JsonArray).orEmpty().map { it as? JsonObject ?: JsonObject(emptyMap()) }
    val updated = templates.toMutableList()
    val changedOrds = mutableListOf<Int>()
    arguments.objectList("templates", 20).forEach { change ->
        val reference = change.requireString("template")
        val index = templates.indexOfFirst { it.text("name").equals(reference, ignoreCase = true) }
            .takeIf { it >= 0 } ?: reference.toIntOrNull()?.takeIf { it in templates.indices }
            ?: toolError("No template \"$reference\" in ${notetype.name}. Templates: ${notetype.templateNames().joinToString()}")
        val front = change.optString("front")
        val back = change.optString("back")
        if (front == null && back == null) toolError("Template \"$reference\": give front and/or back")
        front?.let { checkTemplate(it, names, "front of ${templates[index].text("name")}") }
        back?.let { checkTemplate(it, names, "back of ${templates[index].text("name")}") }
        if (front != null && notetype.isCloze() && !front.contains("cloze:", ignoreCase = true)) {
            toolError("A cloze note type's front must keep {{cloze:Field}}")
        }
        updated[index] = JsonObject(
            updated[index] + listOfNotNull(front?.let { "qfmt" to JsonPrimitive(it) }, back?.let { "afmt" to JsonPrimitive(it) }),
        )
        changedOrds += notetype.definition.templateOrdinals().getOrElse(index) { index }
    }
    val css = arguments.optString("css")
    if (changedOrds.isEmpty() && css == null) toolError("Give templates and/or css")
    val definition = JsonObject(
        notetype.definition + ("tmpls" to JsonArray(updated)) + listOfNotNull(css?.let { "css" to JsonPrimitive(it) }),
    )
    // Formatting rules stay applied to the new templates and CSS.
    val after = notetype.copy(definition = NotetypeFormatting.compile(definition))
    if (after.definition == notetype.definition) toolError("Nothing would change: the note type already looks like that")
    val sample = previewNote(notetype, arguments.optString("preview_note_id"))
    val ords = (changedOrds.ifEmpty { listOf(0) }).distinct().take(MaxPreviewCards)
    val cards = sample?.let { (note, deck) ->
        ords.map { ord ->
            AssistantCardPreview(
                notetype.templateNames().getOrElse(notetype.definition.templatePosition(ord)) { "Card ${ord + 1}" } +
                    ": " + note.fields.firstOrNull().orEmpty().truncated(40),
                renderPreviewCard(note, notetype, ord, deck),
                renderPreviewCard(note, after, ord, deck),
            )
        }
    }.orEmpty()
    val diffs = changedOrds.distinct().map { index ->
        val old = templates[index]
        val new = updated[index]
        AssistantDiff(
            "Template ${old.text("name")}",
            listOf("Front" to "qfmt", "Back" to "afmt").mapNotNull { (label, side) ->
                val before = NotetypeFormatting.stripWrappers(old.text(side))
                val changed = NotetypeFormatting.stripWrappers(new.text(side))
                AssistantDiffRow(label, before, changed).takeIf { before != changed }
            },
        )
    } + listOfNotNull(
        css?.let {
            AssistantDiff("Styling (CSS)", listOf(AssistantDiffRow("CSS", NotetypeFormatting.stripCss(notetype.definition.text("css")), it)))
        },
    )
    val noteCount = snapshot.collection.notes.values.count { it.notetypeId == notetype.notetypeId }
    return AssistantProposalDraft(
        AssistantChange.UpdateNotetype(notetype, after),
        AssistantPreview(
            "Change note type ${notetype.name}",
            listOf("Affects ${noteCount.plural("note")} of this type"),
            diffs,
            cards = cards,
        ),
        buildJsonObject {
            put("notes_affected", noteCount)
            cards.firstOrNull()?.let {
                put("preview_front_text", it.after.front.truncated(300))
                put("preview_back_text", it.after.back.truncated(300))
            }
        },
    )
}

/** Field references must exist (case-sensitively, as the renderer looks them up) and sections must balance. */
internal fun checkTemplate(template: String, fieldNames: List<String>, where: String) {
    val open = ArrayDeque<String>()
    TemplateToken.findAll(template).forEach { match ->
        val expression = match.groupValues[1].trim()
        val marker = expression.firstOrNull()
        val field = expression.trimStart('#', '^', '/').substringAfterLast(':').trim()
        if (field !in SpecialFields && field !in fieldNames) {
            val hint = fieldNames.firstOrNull { it.equals(field, ignoreCase = true) }?.let { " (did you mean $it?)" }.orEmpty()
            toolError("The $where uses {{$expression}} but there is no field \"$field\"$hint. Fields: ${fieldNames.joinToString()}")
        }
        when (marker) {
            '#', '^' -> open.addLast(field)
            '/' -> if (open.removeLastOrNull() != field) toolError("The $where closes {{/$field}} without a matching opening")
        }
    }
    if (open.isNotEmpty()) toolError("The $where leaves {{#${open.last()}}} unclosed")
}

private fun AssistantResolver.previewNote(notetype: SyncNotetype, noteId: String?): Pair<SyncNote, String>? {
    val note = noteId?.let(::note)?.also {
        if (it.notetypeId != notetype.notetypeId) toolError("preview_note_id is not a ${notetype.name} note")
    } ?: snapshot.collection.notes.values.filter { it.notetypeId == notetype.notetypeId }.maxByOrNull { note ->
        note.fields.count(String::isNotBlank)
    } ?: return null
    return note to (cardsOf(note.guid).firstOrNull()?.deckName ?: "")
}

internal fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()

package tech.kelma.app.assistant

import tech.kelma.app.NoteContent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import tech.kelma.app.NewNoteDraft
import tech.kelma.app.SyncNote
import tech.kelma.app.SyncNotetype
import tech.kelma.app.asPlainCardText
import tech.kelma.app.generatedCardOrds
import tech.kelma.app.isClozeDefinition

/**
 * A change ready for review, with extra facts for the model (for example the rendered preview text) and
 * what preparing it cost (generated media), when the provider reports it.
 */
internal data class AssistantProposalDraft(
    val change: AssistantChange,
    val preview: AssistantPreview,
    val facts: JsonObject = JsonObject(emptyMap()),
    val costUsd: Double? = null,
)

internal fun AssistantResolver.proposeCreateNotes(arguments: JsonObject): AssistantProposalDraft {
    val deck = deckName(arguments.requireString("deck"), mustExist = false)
    val notetype = notetype(arguments.requireString("note_type"))
    val names = fieldNames(notetype)
    val notes = arguments.objectList("notes", 500)
    val drafts = notes.mapIndexed { index, item ->
        val fields = orderedFields(names, item.fieldMap("fields"), base = List(names.size) { "" }, "note ${index + 1}")
        val tags = item.stringList("tags", 30).normalizedTags()
        if (fields.firstOrNull().isNullOrBlank()) toolError("Note ${index + 1}: the first field (${names.first()}) is empty")
        if (generatedCardOrds(notetype, fields, deck).isEmpty()) {
            toolError("Note ${index + 1} would make no cards with ${notetype.name}: fill a field its card fronts use")
        }
        NewNoteDraft(notetype.notetypeId, deck, fields, tags)
    }
    if (drafts.isEmpty()) toolError("`notes` is empty")
    val links = draftLinks(notes)
    val cardCount = drafts.sumOf { generatedCardOrds(notetype, it.fields, deck).size }
    val (diffs, hidden) = drafts.mapIndexed { index, draft ->
        AssistantDiff(
            "New note ${index + 1}",
            names.zip(draft.fields).filter { it.second.isNotBlank() }.map { (name, value) ->
                AssistantDiffRow(name, null, previewValue(value))
            } + listOfNotNull(draft.tags.takeIf { it.isNotEmpty() }?.let { AssistantDiffRow("Tags", null, it.joinToString(" ")) }),
        )
    }.let { diffs ->
        val linkRows = draftLinkRows(links)
        if (linkRows.isEmpty()) diffs else listOf(AssistantDiff("Prerequisites", linkRows.take(60))) + diffs
    }.bounded()
    val cards = drafts.take(MaxPreviewCards).mapIndexed { index, draft ->
        val note = SyncNote("preview-$index", notetype.notetypeId, draft.fields, draft.tags)
        val ord = generatedCardOrds(notetype, draft.fields, deck).first()
        AssistantCardPreview("New note ${index + 1}", null, renderPreviewCard(note, notetype, ord, deck))
    }
    val title = "Add ${drafts.size.plural("note")} (${cardCount.plural("card")}) to $deck"
    return AssistantProposalDraft(
        AssistantChange.CreateNotes(notetype, drafts, links),
        AssistantPreview(title, listOf("Note type: ${notetype.name}"), diffs, hidden, cards),
        buildJsonObject {
            put("cards", cardCount)
            if (links.isNotEmpty()) put("prerequisite_links", links.size)
            put("first_card_front", cards.firstOrNull()?.after?.front.orEmpty().truncated(200))
        },
    )
}

internal fun AssistantResolver.proposeEditNotes(arguments: JsonObject): AssistantProposalDraft {
    val edits = arguments.objectList("edits", 500)
    if (edits.map { it.requireString("note_id") }.toSet().size != edits.size) toolError("Each note may appear once in `edits`")
    val pairs = edits.mapNotNull { edit ->
        val note = note(edit.requireString("note_id"))
        val notetype = snapshot.collection.notetypes[note.notetypeId] ?: toolError("Note ${note.guid} has no note type")
        val fields = orderedFields(fieldNames(notetype), edit.fieldMap("fields"), note.fields, "note ${note.guid}")
        val tags = (note.tags - edit.stringList("remove_tags", 30).toSet() + edit.stringList("add_tags", 30)).normalizedTags()
        val before = NoteContent(note.guid, note.fields, note.tags)
        val after = NoteContent(note.guid, fields, tags)
        if (fields.firstOrNull().isNullOrBlank()) toolError("Note ${note.guid}: the first field cannot be empty")
        (before to after).takeIf { before.fields != after.fields || before.tags.toSet() != after.tags.toSet() }
    }
    return noteUpdateProposal(pairs, "Edit")
}

internal suspend fun AssistantResolver.proposeTagNotes(arguments: JsonObject): AssistantProposalDraft {
    val add = arguments.stringList("add_tags", 30).normalizedTags()
    val remove = arguments.stringList("remove_tags", 30).normalizedTags().map(String::lowercase).toSet()
    if (add.isEmpty() && remove.isEmpty()) toolError("Give add_tags or remove_tags")
    if (add.any { it.any(Char::isWhitespace) }) toolError("Tags cannot contain spaces")
    val selector = arguments.optObject("notes") ?: toolError("`notes` is required")
    val notes = selectCards(selector).map { it.noteGuid }.distinct().map(::note)
    val pairs = notes.mapNotNull { note ->
        val tags = (note.tags.filterNot { it.lowercase() in remove } + add).normalizedTags()
        (NoteContent(note.guid, note.fields, note.tags) to NoteContent(note.guid, note.fields, tags))
            .takeIf { tags.toSet() != note.tags.toSet() }
    }
    return noteUpdateProposal(pairs, "Tag")
}

private fun AssistantResolver.noteUpdateProposal(
    pairs: List<Pair<NoteContent, NoteContent>>,
    verb: String,
): AssistantProposalDraft {
    if (pairs.isEmpty()) toolError("Nothing would change: the notes already look like that")
    val (diffs, hidden) = pairs.map { (before, after) ->
        val note = note(before.noteGuid)
        val names = snapshot.collection.notetypes[note.notetypeId]?.let(::fieldNames).orEmpty()
        val rows = before.fields.indices.mapNotNull { index ->
            val old = before.fields[index]
            val new = after.fields.getOrElse(index) { "" }
            AssistantDiffRow(names.getOrElse(index) { "Field ${index + 1}" }, previewValue(old), previewValue(new))
                .takeIf { old != new }
        } + listOfNotNull(
            AssistantDiffRow("Tags", before.tags.joinToString(" "), after.tags.joinToString(" "))
                .takeIf { before.tags.toSet() != after.tags.toSet() },
        )
        AssistantDiff(note.fields.firstOrNull().orEmpty().asPlainCardText().truncated(80), rows)
    }.bounded()
    val cards = pairs.filter { (before, after) -> before.fields != after.fields }.take(MaxPreviewCards).mapNotNull { (before, after) ->
        val note = note(before.noteGuid)
        val notetype = snapshot.collection.notetypes[note.notetypeId] ?: return@mapNotNull null
        val card = cardsOf(note.guid).firstOrNull() ?: return@mapNotNull null
        AssistantCardPreview(
            note.fields.firstOrNull().orEmpty().asPlainCardText().truncated(60),
            renderPreviewCard(note.copy(tags = before.tags), notetype, card.ord, card.deckName),
            renderPreviewCard(note.copy(fields = after.fields, tags = after.tags), notetype, card.ord, card.deckName),
        )
    }
    return AssistantProposalDraft(
        AssistantChange.UpdateNotes(pairs.map { it.first }, pairs.map { it.second }),
        AssistantPreview("$verb ${pairs.size.plural("note")}", diffs = diffs, hiddenDiffs = hidden, cards = cards),
        buildJsonObject { putJsonArray("note_ids") { pairs.take(50).forEach { add(it.first.noteGuid) } } },
    )
}

/** Merges `{ name: value }` into [base] by note-type field order, rejecting unknown names. */
private fun orderedFields(names: List<String>, values: Map<String, String>, base: List<String>, where: String): List<String> {
    val result = names.indices.map { base.getOrElse(it) { "" } }.toMutableList()
    values.forEach { (name, value) ->
        val index = names.indexOfFirst { it.equals(name.trim(), ignoreCase = true) }
        if (index < 0) toolError("$where: no field \"$name\". Fields: ${names.joinToString()}")
        result[index] = value
    }
    return result
}

internal fun List<String>.normalizedTags(): List<String> =
    map(String::trim).filter(String::isNotEmpty).distinctBy(String::lowercase)

internal fun Int.plural(noun: String): String = if (this == 1) "1 $noun" else "$this ${noun}s"

internal fun SyncNotetype.isCloze(): Boolean = definition.isClozeDefinition()

package tech.kelma.app.assistant

import tech.kelma.app.NoteContent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import tech.kelma.app.SyncMediaFile
import tech.kelma.app.SyncNote
import tech.kelma.app.asPlainCardText

/** Where generated media goes in the field. */
internal enum class MediaPlacement(val wire: String) {
    Append("append"),
    Prepend("prepend"),
    Replace("replace"),
    ;

    /** Pictures go on their own line; audio sits next to the text as a play button. */
    fun place(field: String, marker: String, image: Boolean): String {
        val separator = if (image) "<br>" else " "
        return when {
            this == Replace || field.isBlank() -> marker
            this == Append -> field + separator + marker
            else -> marker + separator + field
        }
    }

    companion object {
        fun parse(value: String?): MediaPlacement {
            if (value.isNullOrBlank()) return Append
            return entries.firstOrNull { it.wire == value.trim().lowercase() }
                ?: toolError("`placement` must be append, prepend or replace")
        }
    }
}

/**
 * `generate_image` / `generate_speech`: generates the file now, stages it in the proposal and previews the
 * card with it. Nothing is written until Apply, so a discarded proposal leaves no file and no upload.
 */
internal suspend fun AssistantResolver.proposeGeneratedMedia(
    tool: String,
    arguments: JsonObject,
    media: AssistantMediaClient,
): AssistantProposalDraft {
    val kind = if (tool == AssistantToolNames.GenerateImage) AssistantMediaKind.Image else AssistantMediaKind.Speech
    if (kind !in media.capabilities) {
        toolError(if (kind == AssistantMediaKind.Image) "This provider cannot generate pictures" else "This provider cannot generate speech")
    }
    val note = note(arguments.requireString("note_id"))
    val notetype = snapshot.collection.notetypes[note.notetypeId] ?: toolError("Note ${note.guid} has no note type")
    val names = fieldNames(notetype)
    val fieldName = arguments.requireString("field")
    val index = names.indexOfFirst { it.equals(fieldName.trim(), ignoreCase = true) }
    if (index < 0) toolError("No field \"$fieldName\". Fields: ${names.joinToString()}")
    val placement = MediaPlacement.parse(arguments.optString("placement"))
    val generated = generate(kind, arguments, media)
    val staged = generated.staged()
    val fields = names.indices.map { note.fields.getOrElse(it) { "" } }.toMutableList()
    fields[index] = placement.place(fields[index], staged.marker(), image = kind == AssistantMediaKind.Image)
    val before = NoteContent(note.guid, note.fields, note.tags)
    val after = NoteContent(note.guid, fields, note.tags)
    val label = note.fields.firstOrNull().orEmpty().asPlainCardText().truncated(40)
    val what = if (kind == AssistantMediaKind.Image) "a picture" else "audio"
    return AssistantProposalDraft(
        AssistantChange.AddMedia(staged, before, after),
        AssistantPreview(
            title = "Add $what to ${names[index]} of “$label”",
            details = listOfNotNull(mediaDetails(kind, generated, staged), generated.attribution?.let { "Source: $it" }),
            diffs = listOf(
                AssistantDiff(label, listOf(AssistantDiffRow(names[index], previewValue(note.fields.getOrElse(index) { "" }), previewValue(fields[index])))),
            ),
            cards = listOfNotNull(mediaPreviewCard(note, fields, label, staged)),
        ),
        buildJsonObject {
            putJsonObject("media") {
                put("kind", if (kind == AssistantMediaKind.Image) "picture" else "audio")
                put("file", staged.filename)
                put("field", names[index])
                put("placement", placement.wire)
            }
        },
        costUsd = generated.costUsd,
    )
}

private suspend fun generate(kind: AssistantMediaKind, arguments: JsonObject, media: AssistantMediaClient): GeneratedMedia =
    when (kind) {
        AssistantMediaKind.Image -> {
            val prompt = arguments.requireString("prompt").trim()
            if (prompt.length > MaxImagePromptChars) toolError("`prompt` is longer than $MaxImagePromptChars characters")
            media.image(prompt, AssistantImageAspect.parse(arguments.optString("aspect")))
        }
        AssistantMediaKind.Speech -> {
            val text = arguments.requireString("text").asPlainCardText().trim()
            if (text.isEmpty()) toolError("`text` has nothing to say")
            if (text.length > MaxSpeechTextChars) toolError("`text` is longer than $MaxSpeechTextChars characters")
            media.speech(text, arguments.requireString("language").trim(), voice = null)
        }
    }

private fun mediaDetails(kind: AssistantMediaKind, generated: GeneratedMedia, staged: StagedMedia): String {
    val noun = if (kind == AssistantMediaKind.Image) "Picture" else "Audio"
    val size = "${(staged.bytes.size + 1_023) / 1_024} KB"
    val cost = generated.costUsd?.let { " · ${formatMediaCost(it)}" }.orEmpty()
    return "$noun by ${generated.model.ifBlank { "the provider" }} · $size$cost"
}

private fun formatMediaCost(value: Double): String {
    val scaled = kotlin.math.round(value * 10_000).toLong()
    return "\$${scaled / 10_000}.${(scaled % 10_000).toString().padStart(4, '0')}"
}

/** The card the media shows on, before and after, opened on the side that changes. */
private fun AssistantResolver.mediaPreviewCard(
    note: SyncNote,
    fields: List<String>,
    label: String,
    staged: StagedMedia,
): AssistantCardPreview? {
    val notetype = snapshot.collection.notetypes[note.notetypeId] ?: return null
    val file = mapOf(staged.filename to SyncMediaFile(staged.filename, "", staged.bytes))
    val previews = cardsOf(note.guid).map { card ->
        val before = renderPreviewCard(note, notetype, card.ord, card.deckName)
        val after = renderPreviewCard(note.copy(fields = fields), notetype, card.ord, card.deckName, file)
        Triple(before, after, before.frontHtml != after.frontHtml)
    }
    val (before, after, frontChanged) = previews.firstOrNull { (before, after, frontChanged) ->
        frontChanged || before.fullAnswerHtml != after.fullAnswerHtml || before.backHtml != after.backHtml
    } ?: previews.firstOrNull() ?: return null
    return AssistantCardPreview(label, before, after, answerSide = !frontChanged)
}

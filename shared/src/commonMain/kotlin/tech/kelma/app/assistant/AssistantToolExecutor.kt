package tech.kelma.app.assistant

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A change waiting for the learner, plus what happened to it. */
internal data class AssistantProposal(
    val id: String,
    /** What Apply writes; null for a proposal reopened from a saved chat, which can no longer be applied. */
    val change: AssistantChange?,
    val preview: AssistantPreview,
    val status: Status = Status.Pending,
    val inverse: AssistantChange? = null,
    val error: String? = null,
) {
    enum class Status { Pending, Applying, Applied, Discarded, Undone, Failed }
}

/**
 * The result for the model, a one-line transcript entry for the learner, and any new proposal. Generated
 * media reports its [costUsd]; a provider failure the learner can fix (consent, plan, key) is [problem].
 */
internal data class AssistantToolOutcome(
    val result: String,
    val activity: String,
    val proposal: AssistantProposal? = null,
    val costUsd: Double? = null,
    val problem: AssistantModelException? = null,
)

/** Server limit for one tool result is 24 000 characters; stay well under it. */
internal const val MaxToolResultChars = 20_000

/**
 * Runs the model's tool calls against the local collection. Reads answer immediately; change tools only
 * build a [AssistantProposal]; media tools generate through [media] first. Mistakes in arguments come back
 * to the model as `{"error": …}`, and so do provider failures, so the conversation stays consistent.
 */
internal class AssistantToolExecutor(
    private val collection: AssistantCollection,
    private val media: () -> AssistantMediaClient = { NoAssistantMedia },
    private val nextProposalId: () -> String,
) {
    suspend fun execute(call: AssistantToolCall): AssistantToolOutcome {
        val name = call.function.name
        return try {
            val arguments = parseToolArguments(call.function.arguments)
            val resolver = AssistantResolver(collection.snapshot(), collection)
            when (name) {
                in ReadToolLabels -> read(name, arguments, resolver)
                else -> propose(name, arguments, resolver)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: AssistantToolException) {
            failed(name, failure.message.orEmpty())
        } catch (failure: IllegalArgumentException) {
            failed(name, failure.message ?: "Invalid request")
        } catch (failure: IllegalStateException) {
            failed(name, failure.message ?: "The collection changed; try again")
        } catch (failure: AssistantModelException) {
            failed(name, failure.message.orEmpty()).copy(problem = failure)
        }
    }

    private suspend fun read(name: String, arguments: JsonObject, resolver: AssistantResolver): AssistantToolOutcome {
        val result = when (name) {
            AssistantToolNames.Overview -> resolver.collectionOverview()
            AssistantToolNames.SearchNotes -> resolver.searchNotes(arguments)
            AssistantToolNames.GetNotes -> resolver.getNotes(arguments)
            AssistantToolNames.GetNoteType -> resolver.getNoteType(arguments)
            AssistantToolNames.ReviewStats -> resolver.reviewStats(arguments, collection.reviews())
            AssistantToolNames.DeckOptions -> resolver.getDeckOptions(arguments)
            else -> toolError("Unknown tool $name")
        }
        return AssistantToolOutcome(fit(result), readActivity(name, arguments, result))
    }

    private suspend fun propose(name: String, arguments: JsonObject, resolver: AssistantResolver): AssistantToolOutcome {
        val draft = when (name) {
            AssistantToolNames.CreateNotes -> resolver.proposeCreateNotes(arguments)
            AssistantToolNames.EditNotes -> resolver.proposeEditNotes(arguments)
            AssistantToolNames.TagNotes -> resolver.proposeTagNotes(arguments)
            AssistantToolNames.EditNoteType -> resolver.proposeEditNoteType(arguments)
            AssistantToolNames.SetFormattingRules -> resolver.proposeFormattingRules(arguments)
            AssistantToolNames.MoveCards -> resolver.proposeMoveCards(arguments)
            AssistantToolNames.RenameDeck -> resolver.proposeRenameDeck(arguments)
            AssistantToolNames.SetDeckOptions -> resolver.proposeDeckOptions(arguments)
            AssistantToolNames.ChangeCards -> resolver.proposeChangeCards(arguments)
            AssistantToolNames.LinkCards -> resolver.proposeLinkCards(arguments)
            AssistantToolNames.GenerateImage, AssistantToolNames.GenerateSpeech ->
                resolver.proposeGeneratedMedia(name, arguments, media())
            else -> toolError("Unknown tool $name")
        }
        val proposal = AssistantProposal(nextProposalId(), draft.change, draft.preview)
        val result = JsonObject(
            buildJsonObject {
                put("proposal_id", proposal.id)
                put("status", "waiting for the learner to review and apply")
                put("summary", draft.preview.title)
            } + draft.facts,
        )
        return AssistantToolOutcome(fit(result), "Prepared: ${draft.preview.title}", proposal, draft.costUsd)
    }

    private fun failed(name: String, message: String) = AssistantToolOutcome(
        buildJsonObject { put("error", message.truncated(1_000)) }.toString(),
        "${ReadToolLabels[name] ?: "Tried a change"}: ${message.truncated(120)}",
    )

    private fun fit(result: JsonObject): String {
        val text = result.toString()
        if (text.length <= MaxToolResultChars) return text
        val shrunk = result.mapValues { (_, value) ->
            if (value is kotlinx.serialization.json.JsonArray && value.size > 1) {
                kotlinx.serialization.json.JsonArray(value.take(value.size / 2))
            } else {
                value
            }
        }
        val truncated = JsonObject(shrunk + ("truncated" to JsonPrimitive(true)))
        return if (truncated.toString().length < text.length) fit(truncated) else text.take(MaxToolResultChars)
    }

    private fun readActivity(name: String, arguments: JsonObject, result: JsonObject): String {
        val label = ReadToolLabels.getValue(name)
        val detail = when (name) {
            AssistantToolNames.SearchNotes -> "“${arguments.optString("query").orEmpty()}” — " +
                ((result["matching_notes"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0).plural("note")
            AssistantToolNames.GetNotes -> arguments.stringList("note_ids", 20).size.plural("note")
            AssistantToolNames.GetNoteType -> arguments.optString("note_type").orEmpty()
            AssistantToolNames.DeckOptions -> arguments.optString("deck").orEmpty()
            AssistantToolNames.ReviewStats -> "${(result["cards"] as? JsonPrimitive)?.content ?: 0} cards"
            else -> ""
        }
        return if (detail.isBlank()) label else "$label: $detail"
    }
}

/** Read tools and how the transcript describes them (so the learner sees what was looked at). */
internal val ReadToolLabels: Map<String, String> = mapOf(
    AssistantToolNames.Overview to "Read the deck and note-type overview",
    AssistantToolNames.SearchNotes to "Searched notes",
    AssistantToolNames.GetNotes to "Read notes",
    AssistantToolNames.GetNoteType to "Read note type",
    AssistantToolNames.ReviewStats to "Read review statistics",
    AssistantToolNames.DeckOptions to "Read deck options",
)

/** What a tool step says while it runs (the model is writing its arguments, or the tool is working). */
private val ToolStartLabels: Map<String, String> = mapOf(
    AssistantToolNames.Overview to "Reading the deck overview…",
    AssistantToolNames.SearchNotes to "Searching notes…",
    AssistantToolNames.GetNotes to "Reading notes…",
    AssistantToolNames.GetNoteType to "Reading the note type…",
    AssistantToolNames.ReviewStats to "Reading review statistics…",
    AssistantToolNames.DeckOptions to "Reading deck options…",
    AssistantToolNames.CreateNotes to "Writing new notes…",
    AssistantToolNames.EditNotes to "Preparing edits…",
    AssistantToolNames.TagNotes to "Preparing tags…",
    AssistantToolNames.EditNoteType to "Preparing a note type change…",
    AssistantToolNames.SetFormattingRules to "Preparing formatting…",
    AssistantToolNames.MoveCards to "Preparing a move…",
    AssistantToolNames.RenameDeck to "Preparing a rename…",
    AssistantToolNames.SetDeckOptions to "Preparing deck options…",
    AssistantToolNames.ChangeCards to "Preparing card changes…",
    AssistantToolNames.LinkCards to "Preparing card links…",
    AssistantToolNames.GenerateImage to "Making a picture…",
    AssistantToolNames.GenerateSpeech to "Making audio…",
)

internal fun toolStartLabel(name: String): String = ToolStartLabels[name] ?: "Working…"

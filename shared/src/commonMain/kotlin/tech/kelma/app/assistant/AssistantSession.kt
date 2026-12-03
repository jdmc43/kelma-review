package tech.kelma.app.assistant

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.kelma.app.currentEpochMillis

/**
 * The card on screen in the reviewer, attached to the learner's messages (only this card). [fields] are
 * the note's fields by name, so "fix the answer" can become an edit without another lookup.
 */
internal data class AssistantCardContext(
    val cardId: Long,
    val noteGuid: String,
    val deckName: String,
    val front: String,
    val back: String,
    val noteType: String = "",
    val fields: List<Pair<String, String>> = emptyList(),
)

internal sealed interface AssistantEntry {
    val key: String

    data class User(override val key: String, val text: String, val card: AssistantCardContext?) : AssistantEntry

    data class Reply(override val key: String, val text: String, val model: String) : AssistantEntry

    /** What a tool looked at or prepared, so the learner can see what the assistant read. */
    data class Activity(override val key: String, val text: String) : AssistantEntry

    data class Proposal(override val key: String, val proposalId: String) : AssistantEntry
}

/**
 * A failure shown above the chat. [retryAtMillis] is when a rate limit allows the next try; [inTool] marks a
 * provider failure inside a tool (the model has already answered), so trying again asks the assistant again.
 */
internal data class AssistantError(
    val kind: AssistantModelException.Kind?,
    val message: String,
    val retryAtMillis: Long? = null,
    val inTool: Boolean = false,
)

internal data class AssistantUiState(
    val entries: List<AssistantEntry> = emptyList(),
    val proposals: Map<String, AssistantProposal> = emptyMap(),
    val busy: Boolean = false,
    val error: AssistantError? = null,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    /** Summed provider-reported cost in US dollars; null until a reply reports one. */
    val costUsd: Double? = null,
    /** The most recently applied proposal; only it offers Undo, so undo order stays consistent. */
    val undoableProposalId: String? = null,
)

/**
 * One assistant conversation. Each learner message runs model → tools → model … until the model answers
 * without tool calls (at most [maxRounds] model calls). Proposals wait for [apply]/[discard]; the next
 * message tells the model what the learner decided.
 */
internal class AssistantSession(
    private val client: () -> AssistantModelClient,
    private val collection: AssistantCollection,
    private val maxRounds: Int = 10,
    media: () -> AssistantMediaClient = { NoAssistantMedia },
    private val now: () -> Long = ::currentEpochMillis,
) {
    private val mutex = Mutex()
    private val history = mutableListOf<AssistantApiMessage>()
    private val decisions = mutableListOf<String>()
    private var counter = 0
    private var lastCardId: Long? = null
    private val executor = AssistantToolExecutor(collection, media) { "p${++counter}" }
    private val mutableState = MutableStateFlow(AssistantUiState())
    val state: StateFlow<AssistantUiState> = mutableState.asStateFlow()

    suspend fun send(text: String, card: AssistantCardContext? = null) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && card == null) return
        mutex.withLock { ask(trimmed, card) }
    }

    /**
     * Tries again after a failure: re-runs the model when the failure stopped it, or asks the assistant to
     * try again when a provider failed inside a tool. Does nothing before a rate limit's Retry-After.
     */
    suspend fun retry() = mutex.withLock {
        val error = state.value.error
        if ((error?.retryAtMillis ?: 0L) > now()) return@withLock
        when {
            history.lastOrNull()?.role in setOf("user", "tool") -> run()
            error?.inTool == true -> ask(RetryRequest, card = null)
        }
    }

    private suspend fun ask(text: String, card: AssistantCardContext?) {
        add(AssistantEntry.User(key(), text, card))
        history += AssistantApiMessage.user(composeUserMessage(text, card))
        decisions.clear()
        run()
    }

    suspend fun apply(proposalId: String) = mutex.withLock {
        val proposal = state.value.proposals[proposalId]?.takeIf { it.status == AssistantProposal.Status.Pending }
            ?: return@withLock
        setProposal(proposal.copy(status = AssistantProposal.Status.Applying))
        try {
            val inverse = collection.apply(proposal.change)
            setProposal(proposal.copy(status = AssistantProposal.Status.Applied, inverse = inverse, error = null))
            mutableState.update { it.copy(undoableProposalId = proposalId.takeIf { inverse != null }) }
            decisions += "The learner applied proposal $proposalId (${proposal.preview.title})."
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            setProposal(proposal.copy(status = AssistantProposal.Status.Failed, error = failure.message ?: "Could not apply"))
        }
    }

    suspend fun discard(proposalId: String) = mutex.withLock {
        val proposal = state.value.proposals[proposalId]?.takeIf { it.status == AssistantProposal.Status.Pending }
            ?: return@withLock
        setProposal(proposal.copy(status = AssistantProposal.Status.Discarded))
        decisions += "The learner discarded proposal $proposalId (${proposal.preview.title})."
    }

    suspend fun undo(proposalId: String) = mutex.withLock {
        if (state.value.undoableProposalId != proposalId) return@withLock
        val proposal = state.value.proposals[proposalId] ?: return@withLock
        val inverse = proposal.inverse ?: return@withLock
        try {
            collection.apply(inverse)
            setProposal(proposal.copy(status = AssistantProposal.Status.Undone))
            mutableState.update { it.copy(undoableProposalId = null) }
            decisions += "The learner undid proposal $proposalId (${proposal.preview.title})."
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            setProposal(proposal.copy(error = "Undo failed: ${failure.message ?: "unknown error"}"))
        }
    }

    suspend fun reset() = mutex.withLock {
        history.clear()
        decisions.clear()
        lastCardId = null
        mutableState.value = AssistantUiState()
    }

    fun dismissError() = mutableState.update { it.copy(error = null) }

    private suspend fun run() {
        mutableState.update { it.copy(busy = true, error = null) }
        try {
            repeat(maxRounds) {
                val reply = client().complete(history.toList())
                mutableState.update {
                    it.copy(
                        promptTokens = it.promptTokens + (reply.usage?.promptTokens ?: 0),
                        completionTokens = it.completionTokens + (reply.usage?.completionTokens ?: 0),
                        costUsd = reply.usage?.cost?.let { cost -> (it.costUsd ?: 0.0) + cost } ?: it.costUsd,
                    )
                }
                val calls = reply.message.toolCalls.orEmpty()
                history += reply.message.copy(role = "assistant", toolCalls = calls.ifEmpty { null })
                reply.message.content?.takeIf(String::isNotBlank)?.let { add(AssistantEntry.Reply(key(), it.trim(), reply.model)) }
                if (calls.isEmpty()) return
                calls.forEach { call -> runTool(call) }
            }
            mutableState.update {
                it.copy(error = AssistantError(null, "The assistant stopped after $maxRounds steps. Ask it to continue."))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: AssistantModelException) {
            mutableState.update { it.copy(error = failure.toError(inTool = false)) }
        } finally {
            mutableState.update { it.copy(busy = false) }
        }
    }

    private suspend fun runTool(call: AssistantToolCall) {
        val outcome = executor.execute(call)
        history += AssistantApiMessage.toolResult(call.id, outcome.result)
        add(AssistantEntry.Activity(key(), outcome.activity))
        outcome.costUsd?.let { cost -> mutableState.update { it.copy(costUsd = (it.costUsd ?: 0.0) + cost) } }
        outcome.problem?.let { problem -> mutableState.update { it.copy(error = problem.toError(inTool = true)) } }
        outcome.proposal?.let { proposal ->
            setProposal(proposal)
            add(AssistantEntry.Proposal(key(), proposal.id))
        }
    }

    private fun composeUserMessage(text: String, card: AssistantCardContext?): String = buildString {
        if (decisions.isNotEmpty()) appendLine("[${decisions.joinToString(" ")}]").appendLine()
        if (card != null) {
            appendCard(card, again = card.cardId == lastCardId)
            appendLine()
        }
        lastCardId = card?.cardId
        append(text.ifEmpty { "Help me with this card." })
    }

    /** The whole card the first time; while the learner stays on it, only its ids. */
    private fun StringBuilder.appendCard(card: AssistantCardContext, again: Boolean) {
        val ids = "card_id ${card.cardId}, note_id ${card.noteGuid}"
        if (again) {
            appendLine("(Still the same card: $ids.)")
            return
        }
        val type = card.noteType.takeIf(String::isNotBlank)?.let { ", note type $it" }.orEmpty()
        appendLine("I'm studying this card ($ids, deck ${card.deckName}$type).")
        appendLine("Question side shows: ${card.front.truncated(400)}")
        if (card.fields.isEmpty()) {
            appendLine("Answer side shows: ${card.back.truncated(1_000)}")
        } else {
            appendLine("Fields:")
            card.fields.forEach { (name, value) -> appendLine("- $name: ${value.truncated(600)}") }
        }
    }

    private fun AssistantModelException.toError(inTool: Boolean) =
        AssistantError(kind, message.orEmpty(), retryAfterMillis?.let { now() + it }, inTool)

    private fun add(entry: AssistantEntry) = mutableState.update { it.copy(entries = it.entries + entry) }

    private fun setProposal(proposal: AssistantProposal) =
        mutableState.update { it.copy(proposals = it.proposals + (proposal.id to proposal)) }

    private fun key(): String = "e${state.value.entries.size}"
}

/** What "Retry" says to the assistant after a provider failed inside a tool. */
internal const val RetryRequest = "Please try that again."

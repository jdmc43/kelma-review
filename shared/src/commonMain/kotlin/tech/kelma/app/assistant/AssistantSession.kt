package tech.kelma.app.assistant

import tech.kelma.app.CollectionAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.kelma.app.AppPlace
import tech.kelma.app.currentEpochMillis
import tech.kelma.app.randomUuidString

/**
 * One assistant conversation. Each learner message runs model → tools → model … until the model answers
 * without tool calls (at most [maxRounds] model calls); its thinking and steps stream into the turn's
 * [AssistantEntry.Work]. Proposals wait for [apply]/[discard]; the next message tells the model what the
 * learner decided. The conversation is saved to [chats] as it goes, so it can be reopened and continued.
 */
internal class AssistantSession(
    private val client: () -> AssistantModelClient,
    private val collection: CollectionAccess,
    private val maxRounds: Int = 10,
    media: () -> AssistantMediaClient = { NoAssistantMedia },
    private val now: () -> Long = ::currentEpochMillis,
    private val chats: AssistantChatStore = NoAssistantChats,
    private val newChatId: () -> String = ::randomUuidString,
) {
    private val mutex = Mutex()
    private val history = mutableListOf<AssistantApiMessage>()
    private val decisions = mutableListOf<String>()
    private var proposalCount = 0
    private var entryCount = 0
    private var lastCardId: Long? = null
    private val executor = AssistantToolExecutor(collection, media) { "p${++proposalCount}" }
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
        save()
        run()
    }

    /**
     * Applies a pending change. A place is returned for the app to open (again, if the learner comes back for
     * it); the model is told the first time.
     */
    suspend fun apply(proposalId: String): AppPlace? = mutex.withLock {
        val proposal = state.value.proposals[proposalId] ?: return@withLock null
        proposal.place?.let { place -> return@withLock open(proposal, place) }
        if (proposal.status != AssistantProposal.Status.Pending) return@withLock null
        val change = proposal.change ?: return@withLock null
        setProposal(proposal.copy(status = AssistantProposal.Status.Applying))
        try {
            val inverse = collection.apply(change)
            setProposal(proposal.copy(status = AssistantProposal.Status.Applied, inverse = inverse, error = null))
            mutableState.update { it.copy(undoableProposalId = proposalId.takeIf { inverse != null }) }
            decisions += "The learner applied proposal $proposalId (${proposal.preview.title})."
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            setProposal(proposal.copy(status = AssistantProposal.Status.Failed, error = failure.message ?: "Could not apply"))
        }
        save()
        null
    }

    private suspend fun open(proposal: AssistantProposal, place: AppPlace): AppPlace? {
        when (proposal.status) {
            AssistantProposal.Status.Applied -> Unit
            AssistantProposal.Status.Pending -> {
                setProposal(proposal.copy(status = AssistantProposal.Status.Applied))
                decisions += "The learner used proposal ${proposal.id} (${place.title})."
                save()
            }
            else -> return null
        }
        return place
    }

    suspend fun discard(proposalId: String) = mutex.withLock {
        val proposal = state.value.proposals[proposalId]?.takeIf { it.status == AssistantProposal.Status.Pending }
            ?: return@withLock
        setProposal(proposal.copy(status = AssistantProposal.Status.Discarded))
        decisions += "The learner discarded proposal $proposalId (${proposal.preview.title})."
        save()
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
        save()
    }

    /** A new, empty chat (the current one is already saved). */
    suspend fun reset() = mutex.withLock { restore(null, null) }

    /** Reopens a saved chat to read or continue it; its proposals show how they ended and offer no Undo. */
    suspend fun open(chatId: String): Boolean = mutex.withLock {
        val snapshot = chats.load(chatId) ?: return@withLock false
        restore(chatId, snapshot)
        true
    }

    private fun restore(chatId: String?, snapshot: AssistantChatSnapshot?) {
        history.clear()
        decisions.clear()
        history += snapshot?.history.orEmpty()
        decisions += snapshot?.decisions.orEmpty()
        snapshot?.proposals.orEmpty().filter { it.expired }.forEach {
            decisions += "Proposal ${it.id} (${it.preview.title}) was not applied and can't be applied any more."
        }
        lastCardId = snapshot?.lastCardId
        entryCount = snapshot?.entryCount ?: 0
        proposalCount = snapshot?.proposalCount ?: 0
        mutableState.value = AssistantUiState(
            entries = snapshot?.entries.orEmpty().map { entry ->
                if (entry is AssistantEntry.Work && entry.live) entry.finish(entry.startedAtMillis) else entry
            },
            proposals = snapshot?.proposals.orEmpty().associate { it.id to it.restore() },
            chatId = chatId,
        )
    }

    fun dismissError() = mutableState.update { it.copy(error = null) }

    private suspend fun run() {
        mutableState.update { it.copy(busy = true, error = null) }
        add(AssistantEntry.Work(key(), startedAtMillis = now()))
        var round: Round? = null
        try {
            repeat(maxRounds) {
                val current = Round().also { round = it }
                val reply = client().complete(history.toList(), current::receive)
                current.finish(reply)
                round = null
                val calls = reply.message.toolCalls.orEmpty()
                history += reply.message.copy(role = "assistant", toolCalls = calls.ifEmpty { null })
                if (calls.isEmpty()) return
                calls.forEach { call -> runTool(call) }
            }
            mutableState.update {
                it.copy(error = AssistantError(null, "The assistant stopped after $maxRounds steps. Ask it to continue."))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: AssistantModelException) {
            round?.abandon()
            mutableState.update { it.copy(error = failure.toError(inTool = false)) }
        } finally {
            mutableState.update { state -> state.updateWork { it.finish(now()) }.copy(busy = false) }
            save()
        }
    }

    /** One model call: streamed thinking and tool starts go to the turn's work, streamed text to a live reply. */
    private inner class Round {
        private var replyKey: String? = null
        private var thought = false

        fun receive(delta: AssistantDelta) {
            when (delta) {
                is AssistantDelta.Thinking -> {
                    thought = true
                    mutableState.update { state -> state.updateWork { it.think(delta.text) } }
                }
                is AssistantDelta.Text -> {
                    val key = replyKey ?: key().also { replyKey = it; add(AssistantEntry.Reply(it, "", "")) }
                    mutableState.update { state -> state.updateReply(key) { it.copy(text = it.text + delta.text) } }
                }
                is AssistantDelta.ToolStarted -> mutableState.update { state ->
                    state.updateWork { it.copy(steps = it.steps + AssistantStep.Tool(toolStartLabel(delta.name), running = true)) }
                }
            }
        }

        /** A call that failed part-way: its streamed text never reached the conversation, so it leaves the transcript. */
        fun abandon() {
            replyKey?.let { key -> mutableState.update { state -> state.updateReply(key) { null } } }
        }

        /** The complete reply replaces what streamed; a model that only returns its thinking at the end shows it now. */
        fun finish(reply: AssistantModelReply) {
            val text = reply.message.content?.trim().orEmpty()
            val live = replyKey
            val newKey = if (live == null && text.isNotEmpty()) key() else null
            mutableState.update { state ->
                val counted = state.updateWork { work ->
                    val withThought = if (!thought && !reply.reasoning.isNullOrBlank()) work.think(reply.reasoning.trim()) else work
                    (reply.usage?.let(withThought::addUsage) ?: withThought).copy(model = reply.model.ifBlank { work.model })
                }
                when {
                    live != null -> counted.updateReply(live) { it.copy(text = text, model = reply.model).takeIf { text.isNotEmpty() } }
                    newKey != null -> counted.copy(entries = counted.entries + AssistantEntry.Reply(newKey, text, reply.model))
                    else -> counted
                }
            }
        }
    }

    private suspend fun runTool(call: AssistantToolCall) {
        mutableState.update { state -> state.updateWork { it.startTool(toolStartLabel(call.function.name)) } }
        val outcome = executor.execute(call)
        history += AssistantApiMessage.toolResult(call.id, outcome.result)
        mutableState.update { state ->
            state.updateWork { work ->
                val done = work.finishTool(outcome.activity)
                outcome.costUsd?.let { done.addUsage(AssistantUsage(cost = it)) } ?: done
            }
        }
        outcome.problem?.let { problem -> mutableState.update { it.copy(error = problem.toError(inTool = true)) } }
        outcome.proposal?.let { proposal ->
            setProposal(proposal)
            add(AssistantEntry.Proposal(key(), proposal.id))
        }
    }

    /** Saves the chat once it has a first message; a failure to save never stops the conversation. */
    private suspend fun save() {
        val current = state.value
        val first = current.entries.firstOrNull { it is AssistantEntry.User } as? AssistantEntry.User ?: return
        val id = current.chatId ?: newChatId().also { id -> mutableState.update { it.copy(chatId = id) } }
        val model = current.entries.filterIsInstance<AssistantEntry.Work>().lastOrNull { it.model.isNotBlank() }?.model.orEmpty()
        val snapshot = AssistantChatSnapshot(
            history = history.toList(),
            entries = current.entries,
            proposals = current.proposals.values.map(AssistantProposal::saved),
            decisions = decisions.toList(),
            lastCardId = lastCardId,
            entryCount = entryCount,
            proposalCount = proposalCount,
        )
        try {
            chats.save(AssistantChatSummary(id, assistantChatTitle(first), model, now(), now()), snapshot, assistantChatSearchText(current.entries))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val message = "This chat could not be saved on this device: ${failure.message ?: "unknown error"}"
            mutableState.update { it.copy(error = it.error ?: AssistantError(null, message)) }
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

    private fun key(): String = "e${entryCount++}"
}

/** What "Retry" says to the assistant after a provider failed inside a tool. */
internal const val RetryRequest = "Please try that again."

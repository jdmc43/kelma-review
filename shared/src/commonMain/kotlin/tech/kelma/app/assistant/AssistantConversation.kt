package tech.kelma.app.assistant

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The card on screen in the reviewer, attached to the learner's messages (only this card). [fields] are
 * the note's fields by name, so "fix the answer" can become an edit without another lookup.
 */
@Serializable
internal data class AssistantCardContext(
    val cardId: Long,
    val noteGuid: String,
    val deckName: String,
    val front: String,
    val back: String,
    val noteType: String = "",
    val fields: List<Pair<String, String>> = emptyList(),
)

/** One item of the transcript. Saved with the chat, so old chats look as they did. */
@Serializable
internal sealed interface AssistantEntry {
    val key: String

    @Serializable
    @SerialName("user")
    data class User(override val key: String, val text: String, val card: AssistantCardContext?) : AssistantEntry

    /**
     * What the assistant did to answer, shown as a collapsible "Thinking…" section above its reply: the model's
     * thoughts and its steps (what it read or prepared). Live until [millis] is set; [usage] sums the turn's
     * model calls and generated media, and [model] is the last model that answered.
     */
    @Serializable
    @SerialName("work")
    data class Work(
        override val key: String,
        val startedAtMillis: Long,
        val steps: List<AssistantStep> = emptyList(),
        val millis: Long? = null,
        val usage: AssistantUsage? = null,
        val model: String = "",
    ) : AssistantEntry {
        val live: Boolean
            get() = millis == null

        /** "Thought for 6 s" when the model shared thoughts, "Worked for 2 s" when it only took steps. */
        val summary: String
            get() {
                val seconds = (((millis ?: 0L) + 999) / 1_000).coerceAtLeast(1)
                val time = if (seconds < 60) "$seconds s" else "${seconds / 60} min ${seconds % 60} s"
                val verb = if (steps.any { it is AssistantStep.Thought }) "Thought" else "Worked"
                val tools = steps.count { it is AssistantStep.Tool }
                return "$verb for $time" + if (tools > 0) " · ${tools.plural("step")}" else ""
            }
    }

    @Serializable
    @SerialName("reply")
    data class Reply(override val key: String, val text: String, val model: String) : AssistantEntry

    @Serializable
    @SerialName("proposal")
    data class Proposal(override val key: String, val proposalId: String) : AssistantEntry
}

@Serializable
internal sealed interface AssistantStep {
    @Serializable
    @SerialName("thought")
    data class Thought(val text: String) : AssistantStep

    /** What a tool read or prepared; [running] while the model writes its arguments or the tool works. */
    @Serializable
    @SerialName("tool")
    data class Tool(val text: String, val running: Boolean = false) : AssistantStep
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
    /** The most recently applied proposal of this session; only it offers Undo, so undo order stays consistent. */
    val undoableProposalId: String? = null,
    /** The saved chat this conversation is (null until the first message). */
    val chatId: String? = null,
) {
    /** This chat's tokens and cost, when the provider reported any (every model call and generated file). */
    val usage: AssistantUsage?
        get() = entries.filterIsInstance<AssistantEntry.Work>().mapNotNull { it.usage }.reduceOrNull(AssistantUsage::plus)
}

/** Replaces the newest [AssistantEntry.Work] (the turn in progress). */
internal fun AssistantUiState.updateWork(transform: (AssistantEntry.Work) -> AssistantEntry.Work): AssistantUiState {
    val index = entries.indexOfLast { it is AssistantEntry.Work }
    if (index < 0) return this
    val work = entries[index] as AssistantEntry.Work
    return copy(entries = entries.toMutableList().also { it[index] = transform(work) })
}

internal fun AssistantUiState.updateReply(key: String, transform: (AssistantEntry.Reply) -> AssistantEntry.Reply?): AssistantUiState =
    copy(entries = entries.mapNotNull { entry -> if (entry is AssistantEntry.Reply && entry.key == key) transform(entry) else entry })

/** Streamed thinking continues the last thought, or starts one after a tool step. */
internal fun AssistantEntry.Work.think(text: String): AssistantEntry.Work {
    val last = steps.lastOrNull()
    return if (last is AssistantStep.Thought) {
        copy(steps = steps.dropLast(1) + AssistantStep.Thought(last.text + text))
    } else {
        copy(steps = steps + AssistantStep.Thought(text))
    }
}

/** A tool about to run: a running step, unless the stream already announced it. */
internal fun AssistantEntry.Work.startTool(label: String): AssistantEntry.Work =
    if (steps.any { it is AssistantStep.Tool && it.running }) this else copy(steps = steps + AssistantStep.Tool(label, running = true))

/** The first running step becomes what the tool read or prepared. */
internal fun AssistantEntry.Work.finishTool(activity: String): AssistantEntry.Work {
    val index = steps.indexOfFirst { it is AssistantStep.Tool && it.running }
    val done = AssistantStep.Tool(activity)
    return copy(steps = if (index < 0) steps + done else steps.toMutableList().also { it[index] = done })
}

internal fun AssistantEntry.Work.addUsage(usage: AssistantUsage): AssistantEntry.Work = copy(usage = this.usage?.plus(usage) ?: usage)

/** Done: how long it took; steps announced but never run are dropped. */
internal fun AssistantEntry.Work.finish(nowMillis: Long): AssistantEntry.Work = copy(
    millis = millis ?: (nowMillis - startedAtMillis).coerceAtLeast(0L),
    steps = steps.filterNot { it is AssistantStep.Tool && it.running },
)

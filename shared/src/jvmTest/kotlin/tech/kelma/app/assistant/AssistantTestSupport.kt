package tech.kelma.app.assistant

import tech.kelma.app.StoreCollectionAccess
import tech.kelma.app.CollectionSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import tech.kelma.app.PersistentCollectionStore
import tech.kelma.app.downloaded
import tech.kelma.app.newStore
import tech.kelma.app.withLocalContent

/**
 * Replays scripted model turns and records every request, so conversations are deterministic. With
 * [thinking], each turn first streams that thought (and its text in two pieces), as a streaming endpoint does.
 */
internal class ScriptedModel(
    private val turns: List<AssistantApiMessage>,
    private val thinking: String? = null,
) : AssistantModelClient {
    val requests = mutableListOf<List<AssistantApiMessage>>()
    override val destination = "fake.invalid"

    override suspend fun complete(messages: List<AssistantApiMessage>, onDelta: (AssistantDelta) -> Unit): AssistantModelReply {
        requests += messages
        val turn = turns.getOrNull(requests.size - 1) ?: error("The script has no turn ${requests.size}")
        if (thinking != null) {
            onDelta(AssistantDelta.Thinking(thinking))
            turn.toolCalls.orEmpty().forEach { onDelta(AssistantDelta.ToolStarted(it.function.name)) }
            turn.content?.let { text -> text.chunked((text.length + 1) / 2).forEach { onDelta(AssistantDelta.Text(it)) } }
        }
        return AssistantModelReply(turn, "fake-model", AssistantUsage(100, 10))
    }
}

/** A live proposal's change (proposals reopened from a saved chat have none). */
internal val AssistantProposal.liveChange: AssistantChange
    get() = checkNotNull(change) { "proposal $id was reopened from a saved chat" }

/** The tool steps of every answer, in order (what the assistant read or prepared). */
internal val AssistantUiState.toolSteps: List<String>
    get() = entries.filterIsInstance<AssistantEntry.Work>().flatMap { it.steps }.filterIsInstance<AssistantStep.Tool>().map { it.text }

internal fun toolTurn(vararg calls: Pair<String, JsonObject>) = AssistantApiMessage(
    role = "assistant",
    toolCalls = calls.mapIndexed { index, (name, arguments) ->
        AssistantToolCall("call-$name-$index", function = AssistantToolFunction(name, arguments.toString()))
    },
)

internal fun textTurn(text: String) = AssistantApiMessage(role = "assistant", content = text)

/**
 * A real SQLite store with the shared test collection, exposed through the production adapter.
 * [onChanged] runs after every applied write (the app republishes its state there).
 */
internal class AssistantFixture(
    val store: PersistentCollectionStore = newStore(),
    private val onChanged: () -> Unit = {},
    downloaded: tech.kelma.app.SyncedCollection = downloaded(),
) {
    var changes = 0
        private set

    init {
        store.replaceCollection(downloaded, nowMillis = 1_000L)
    }

    val collection = StoreCollectionAccess(
        store = store,
        dispatcher = Dispatchers.Unconfined,
        currentSnapshot = ::snapshot,
        onChanged = { _, _ ->
            changes += 1
            onChanged()
        },
        now = { Now },
    )

    fun snapshot(): CollectionSnapshot {
        val state = store.load(nowMillis = Now)
        return CollectionSnapshot(
            collection = state.collection.withLocalContent(state.localContent),
            schedules = state.localReviews.schedules,
            dueDateOverrides = state.localReviews.dueDateOverrides,
            buriedCardIds = state.localReviews.buriedCardIds,
            cardFlags = state.localContent.cardFlags,
            deckOptions = state.localContent.deckOptions,
            nowMillis = Now,
            cardLinks = state.localContent.cardLinks,
            noteChangedAtMillis = state.localContent.noteChangedAtMillis,
        )
    }

    fun executor(): AssistantToolExecutor {
        var next = 0
        return AssistantToolExecutor(collection) { "p${++next}" }
    }

    companion object {
        const val Now = 1_800_000_000_000L
    }
}

internal fun args(builder: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject = buildJsonObject(builder)

internal suspend fun AssistantToolExecutor.run(name: String, arguments: JsonObject): AssistantToolOutcome =
    execute(AssistantToolCall("call-$name", function = AssistantToolFunction(name, arguments.toString())))

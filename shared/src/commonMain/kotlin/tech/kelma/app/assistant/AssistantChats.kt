package tech.kelma.app.assistant

import kotlinx.serialization.Serializable
import tech.kelma.app.AppPlace

/** A saved chat in the history list. */
internal data class AssistantChatSummary(
    val id: String,
    val title: String,
    /** The model that answered last. */
    val model: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/**
 * The assistant's chats, kept only on this device, in the collection's database (so per Kelma Review account
 * and profile). Nothing here is synced or sent anywhere.
 */
internal interface AssistantChatStore {
    /** Newest first; [query] matches titles and what was said. */
    suspend fun list(query: String = ""): List<AssistantChatSummary>

    suspend fun load(id: String): AssistantChatSnapshot?

    /** Creates the chat or updates it; a rename is kept (the title is only set when the chat is created). */
    suspend fun save(chat: AssistantChatSummary, snapshot: AssistantChatSnapshot, searchText: String)

    suspend fun rename(id: String, title: String)

    suspend fun delete(id: String)

    suspend fun deleteAll()
}

/** For conversations that are not kept (tests, previews). */
internal object NoAssistantChats : AssistantChatStore {
    override suspend fun list(query: String) = emptyList<AssistantChatSummary>()

    override suspend fun load(id: String): AssistantChatSnapshot? = null

    override suspend fun save(chat: AssistantChatSummary, snapshot: AssistantChatSnapshot, searchText: String) = Unit

    override suspend fun rename(id: String, title: String) = Unit

    override suspend fun delete(id: String) = Unit

    override suspend fun deleteAll() = Unit
}

/**
 * Everything needed to show a chat again and continue it: the model conversation, the transcript, each
 * proposal's final state (its preview without rendered cards), and what the model hasn't been told yet.
 */
@Serializable
internal data class AssistantChatSnapshot(
    val history: List<AssistantApiMessage>,
    val entries: List<AssistantEntry>,
    val proposals: List<SavedProposal> = emptyList(),
    val decisions: List<String> = emptyList(),
    val lastCardId: Long? = null,
    /** Counters for new entry keys and proposal ids, so a continued chat never reuses one. */
    val entryCount: Int = 0,
    val proposalCount: Int = 0,
)

@Serializable
internal data class SavedProposal(
    val id: String,
    val preview: AssistantPreview,
    val status: AssistantProposal.Status,
    val error: String? = null,
    val place: AppPlace? = null,
) {
    /**
     * A reopened proposal shows how it ended. A change that was never applied can't be applied any more (the
     * collection may have changed, and generated files were not kept): it shows as discarded. A place changes
     * nothing, so it can still be opened.
     */
    fun restore(): AssistantProposal = AssistantProposal(
        id = id,
        change = null,
        preview = preview,
        status = if (expired) AssistantProposal.Status.Discarded else status,
        error = error,
        place = place,
    )

    val expired: Boolean
        get() = place == null && (status == AssistantProposal.Status.Pending || status == AssistantProposal.Status.Applying)
}

internal fun AssistantProposal.saved() = SavedProposal(id, preview, status, error, place)

/** The history list's title: the first message, or the card it was about. */
internal fun assistantChatTitle(first: AssistantEntry.User): String {
    val text = first.text.replace(Whitespace, " ").trim()
    val title = text.ifEmpty { first.card?.front?.replace(Whitespace, " ")?.trim()?.let { "About “$it”" }.orEmpty() }
    return title.ifEmpty { "New chat" }.truncated(80)
}

/** What the history search looks at: the learner's messages and the replies, not the notes tools read. */
internal fun assistantChatSearchText(entries: List<AssistantEntry>): String = entries.mapNotNull { entry ->
    when (entry) {
        is AssistantEntry.User -> entry.text
        is AssistantEntry.Reply -> entry.text
        else -> null
    }
}.joinToString("\n").lowercase()

private val Whitespace = Regex("\\s+")

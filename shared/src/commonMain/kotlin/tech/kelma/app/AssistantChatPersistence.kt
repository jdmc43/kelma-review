package tech.kelma.app

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.kelma.app.assistant.AssistantChatSnapshot
import tech.kelma.app.assistant.AssistantChatStore
import tech.kelma.app.assistant.AssistantChatSummary
import tech.kelma.app.assistant.AssistantJson
import tech.kelma.db.KelmaDatabase

/**
 * The assistant's chats in the collection's database (migration 43): one database per Kelma Review account
 * and profile, so each keeps its own history. Local only: sync, upload and export never read this table, and
 * removing the account's data from this device clears it.
 */
internal class AssistantChatPersistence(
    private val database: KelmaDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AssistantChatStore {
    private val queries = database.assistantChatsQueries

    override suspend fun list(query: String): List<AssistantChatSummary> = withContext(dispatcher) {
        queries.selectAssistantChats(likePattern(query)) { id, title, model, created, updated ->
            AssistantChatSummary(id, title, model, created, updated)
        }.executeAsList()
    }

    override suspend fun load(id: String): AssistantChatSnapshot? = withContext(dispatcher) {
        queries.selectAssistantChatTranscript(id).executeAsOneOrNull()
            ?.let { AssistantJson.decodeFromString<AssistantChatSnapshot>(it) }
    }

    override suspend fun save(chat: AssistantChatSummary, snapshot: AssistantChatSnapshot, searchText: String): Unit =
        withContext(dispatcher) {
            val transcript = AssistantJson.encodeToString(snapshot)
            database.transaction {
                queries.insertAssistantChat(chat.id, chat.title, chat.model, chat.createdAtMillis, chat.updatedAtMillis, searchText, transcript)
                queries.updateAssistantChat(chat.model, chat.updatedAtMillis, searchText, transcript, chat.id)
            }
        }

    override suspend fun rename(id: String, title: String) = withContext(dispatcher) {
        title.trim().takeIf(String::isNotEmpty)?.let { queries.renameAssistantChat(it.take(200), id) }
        Unit
    }

    override suspend fun delete(id: String) = withContext(dispatcher) {
        queries.deleteAssistantChat(id)
        Unit
    }

    override suspend fun deleteAll(): Unit = withContext(dispatcher) { clear() }

    /** Part of removing the account's data from this device. */
    fun clear() {
        queries.deleteAllAssistantChats()
    }

    /** The search text in lowercase with LIKE's wildcards escaped (titles are compared lowercased too). */
    private fun likePattern(query: String): String =
        query.trim().lowercase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}

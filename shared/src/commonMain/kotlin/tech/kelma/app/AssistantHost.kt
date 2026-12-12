package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.Dispatchers
import tech.kelma.app.assistant.AssistantCardContext
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.assistantHttpClient

/** Opens the assistant (desktop toolbar, mobile deck list). */
internal val LocalOpenAssistant = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * One assistant per open collection. It reads and writes through the app's shared [CollectionAccess], so every
 * screen (and the next sync) sees applied changes.
 */
@Composable
internal fun rememberAssistantController(
    store: PersistentCollectionStore,
    collection: CollectionAccess,
    registry: LocalAccountRegistry,
    vault: CredentialVault,
): AssistantController {
    val httpClient = remember { assistantHttpClient() }
    DisposableEffect(httpClient) { onDispose { httpClient.close() } }
    return remember(store, collection, registry, vault) {
        AssistantController(
            storage = registry,
            vault = vault,
            collection = collection,
            httpClient = httpClient,
            io = Dispatchers.Default,
            today = { formatDueDate(currentEpochMillis()) },
            chats = store.assistantChats,
        )
    }
}

/** The reviewer's current card as assistant context: ids, the rendered sides, and its note's fields by name. */
internal fun ReviewCard.assistantContext(collection: SyncedCollection): AssistantCardContext {
    val note = collection.notes[noteGuid]
    val notetype = note?.let { collection.notetypes[it.notetypeId] }
    val names = notetype?.definition?.fieldNames(note.fields.size).orEmpty()
    return AssistantCardContext(
        cardId = id,
        noteGuid = noteGuid,
        deckName = collection.cards[id]?.deckName.orEmpty(),
        front = front,
        back = back,
        noteType = notetype?.name.orEmpty(),
        fields = names.zip(note?.fields.orEmpty()),
    )
}

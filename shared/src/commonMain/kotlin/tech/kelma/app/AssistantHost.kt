package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.Dispatchers
import tech.kelma.app.assistant.AssistantCardContext
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantSnapshot
import tech.kelma.app.assistant.StoreAssistantCollection
import tech.kelma.app.assistant.assistantHttpClient

/** Opens the assistant (desktop toolbar, mobile deck list). */
internal val LocalOpenAssistant = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * One assistant per open collection: it reads the in-memory app state and writes through [store], then
 * publishes fresh local state so every screen (and the next sync) sees applied changes.
 */
@Composable
internal fun rememberAssistantController(
    store: PersistentCollectionStore,
    state: AppState,
    registry: LocalAccountRegistry,
    vault: CredentialVault,
): AssistantController {
    val httpClient = remember { assistantHttpClient() }
    DisposableEffect(httpClient) { onDispose { httpClient.close() } }
    return remember(store, registry, vault) {
        val collection = StoreAssistantCollection(
            store = store,
            dispatcher = Dispatchers.Default,
            currentSnapshot = { assistantSnapshot(state) },
            onChanged = { content, reviews ->
                state.localContent.value = content
                state.localReviews.value = reviews
            },
        )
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

internal fun assistantSnapshot(state: AppState): AssistantSnapshot {
    val local = state.localContent.value
    val reviews = state.localReviews.value
    val collection = state.collection.value.withLocalContent(local)
    val defaults = state.schedulerProfile.value.local.settings.asDeckOptions()
    val deckNames = collection.deckNames + collection.cards.values.map(SyncCard::deckName)
    return AssistantSnapshot(
        collection = collection,
        schedules = reviews.schedules,
        dueDateOverrides = reviews.dueDateOverrides,
        buriedCardIds = reviews.buriedCardIds,
        cardFlags = local.cardFlags,
        deckOptions = deckNames.associateWith { collection.effectiveDeckOptions(it, local.deckOptions, defaults) },
        defaultDeckOptions = defaults,
        nowMillis = currentEpochMillis(),
        cardLinks = local.cardLinks,
    )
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

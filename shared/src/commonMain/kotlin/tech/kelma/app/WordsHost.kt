package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.kelma.app.words.WordDetail
import tech.kelma.app.words.WordLexicon
import tech.kelma.app.words.WordOperation
import tech.kelma.app.words.WordsController

/**
 * The Words view's long-lived parts for the open collection: the lexicon (nets downloaded once, cached on the device
 * under "kelma-lexicon"), the controller, and the word a card is being made for (Make a card links the note it adds).
 */
internal class WordsHost(
    val controller: WordsController,
    private val store: PersistentCollectionStore,
    private val scope: CoroutineScope,
) {
    private var making: Pair<String, String>? = null

    /** Make a card: Add opens filled in with the word and its meaning; the note it adds is linked to the word. */
    fun makeCard(detail: WordDetail, language: String): AppPlace.Add {
        making = language to detail.row.id
        return AppPlace.Add(fields = mapOf("Front" to detail.row.headword, "Back" to detail.row.meaning).filterValues { it.isNotBlank() })
    }

    /** Add saved a note: when it was made for a word, the note teaches it (a link made with the card). */
    fun noteAdded(noteGuid: String) {
        val (language, lemma) = making ?: return
        making = null
        scope.launch {
            withContext(Dispatchers.Default) {
                val link = WordOperation(randomUuidString(), "link", language, lemma, note = noteGuid, how = "card-maker", at = currentEpochMillis())
                store.words.record(listOf(link), currentEpochMillis())
            }
            store.wordsChanged()
        }
    }

    /** Leaving Add without saving: nothing is linked later by mistake. */
    fun cancelMaking() {
        making = null
    }
}

@Composable
internal fun rememberWordsHost(store: PersistentCollectionStore, scope: CoroutineScope): WordsHost {
    val cache = rememberMediaCache("kelma-lexicon")
    val http = remember { defaultHttpClient() }
    DisposableEffect(http) { onDispose { http.close() } }
    return remember(store, cache) {
        val lexicon = WordLexicon(
            read = cache::read,
            write = cache::write,
            download = { url ->
                val response = http.get(url)
                if (!response.status.isSuccess()) throw KelmaSyncException("the server answered ${response.status.value}")
                response.readRawBytes()
            },
        )
        WordsHost(WordsController(store.words, lexicon, scope, ::currentEpochMillis, onChanged = {}), store, scope)
    }
}

/** The Words destination: its states follow reviews (the schedules), edits and words arriving from KelmaSync. */
@Composable
internal fun WordsDestination(
    host: WordsHost,
    store: PersistentCollectionStore,
    collection: SyncedCollection,
    schedules: Map<Long, LocalCardSchedule>,
    nowMillis: Long,
    navigation: WordsNavigation,
    onOpenPlace: (AppPlace) -> Unit,
) {
    val version by store.wordsVersion.collectAsState()
    LaunchedEffect(host, collection, schedules, version) { host.controller.update(collection, schedules) }
    WordsScreen(host.controller, navigation, nowMillis) { detail, language -> onOpenPlace(host.makeCard(detail, language)) }
}

package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use
import tech.kelma.app.words.PathCourses
import tech.kelma.app.words.NetFiles
import tech.kelma.app.words.rememberNetDatabaseOpener
import tech.kelma.app.words.WordDetail
import tech.kelma.app.words.WordLexicon
import tech.kelma.app.words.WordOperation
import tech.kelma.app.words.WordsController
import tech.kelma.app.words.HardCardWords
import tech.kelma.app.words.hardCardWords
import tech.kelma.app.words.lexiconLanguage
import tech.kelma.app.words.wordCards

/**
 * The Words view's long-lived parts for the open collection: the lexicon (nets downloaded once, cached on the device
 * under "kelma-lexicon"), the controller, and the word a card is being made for (Make a card links the note it adds).
 */
internal class WordsHost(
    val controller: WordsController,
    private val store: PersistentCollectionStore,
    private val scope: CoroutineScope,
    private val lexicon: WordLexicon? = null,
    private val courses: PathCourses? = null,
) {
    /** The learning paths over this collection, or null without word data (tests). */
    fun paths(
        collection: () -> SyncedCollection,
        schedules: () -> Map<Long, LocalCardSchedule>,
        changed: suspend () -> Unit,
    ): LearningPaths? {
        return LearningPaths(store, lexicon ?: return null, courses ?: return null, collection, schedules, changed)
    }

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
            // (A database that refuses the link leaves the card unlinked; Link my cards finds it later.)
            runCatching {
                withContext(Dispatchers.Default) {
                    val link = WordOperation(randomUuidString(), "link", language, lemma, note = noteGuid, how = "card-maker", at = currentEpochMillis())
                    store.words.record(listOf(link), currentEpochMillis())
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.onSuccess { store.wordsChanged() }
        }
    }

    /**
     * The hard-card panel's lemmas for a note: from the language it is linked in first, then the learner's other
     * languages, with a net already on this device (nothing downloads during a review); null when none knows it.
     */
    suspend fun hardCardWords(
        noteGuid: String,
        collection: SyncedCollection,
        schedules: Map<Long, LocalCardSchedule>,
    ): HardCardWords? = withContext(Dispatchers.Default) {
        val lexicon = lexicon ?: return@withContext null
        val words = store.words
        val languages = (words.cursors().keys + words.addedLanguages() + words.pending().map { it.language })
            .distinct().filter { lexiconLanguage(it) != null && lexicon.cached(it) }
        val effective = languages.associateWith { words.effective(it) }
        languages.sortedByDescending { code -> effective.getValue(code).links.any { it.note == noteGuid } }
            .firstNotNullOfOrNull { code ->
                val data = effective.getValue(code)
                val cards = wordCards(collection, schedules, data.links.map { it.note }.toSet())
                hardCardWords(noteGuid, code, lexicon.net(code), data.copy(cards = cards), collection)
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
    val openDatabase = rememberNetDatabaseOpener()
    val http = remember { defaultHttpClient() }
    DisposableEffect(http) { onDispose { http.close() } }
    return remember(store, cache) {
        val download: suspend (String) -> ByteArray = { url ->
            val response = http.get(url)
            if (!response.status.isSuccess()) throw KelmaSyncException("the server answered ${response.status.value}")
            response.readRawBytes()
        }
        val lexicon = WordLexicon(
            read = cache::read,
            write = cache::write,
            download = download,
            // Each net is its SQLite file in the cache, streamed there and looked up in place (no language held in memory).
            netFiles = NetFiles(
                pathFor = cache::pathFor,
                fetchTo = { url, file -> streamTo(http, url, file) },
                openDatabase = openDatabase,
                forget = cache::delete,
            ),
        )
        WordsHost(
            WordsController(store.words, lexicon, scope, ::currentEpochMillis, onChanged = {}),
            store, scope, lexicon, PathCourses(cache::read, cache::write, download),
        )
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

/** The words each note teaches (note guid → headwords), for Browse's "Teaches" (empty: none known). */
internal val LocalNoteWords = staticCompositionLocalOf<Map<String, List<String>>> { emptyMap() }

/** A lemma id's headword: `de:Haus` → Haus, `ar:أَنَّ:conj` → أَنَّ, `user:de:moin` → moin. */
internal fun headwordOfLemmaId(id: String): String {
    val parts = id.split(':')
    return if (parts.firstOrNull() == "user") parts.drop(2).joinToString(":") else parts.getOrNull(1) ?: id
}

/** The words each note teaches, read again whenever the learner's words change (never on the UI thread). */
@Composable
internal fun rememberNoteWords(store: PersistentCollectionStore): Map<String, List<String>> {
    val version by store.wordsVersion.collectAsState()
    var noteWords by remember(store) { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    LaunchedEffect(store, version) {
        noteWords = withContext(Dispatchers.Default) {
            val words = store.words
            val languages = (words.cursors().keys + words.addedLanguages() + words.pending().map { it.language }).distinct()
            languages.map(words::effective).flatMap { data ->
                val own = data.userLemmas.associate { it.lemma to it.headword }
                data.links.map { it.note to (own[it.lemma] ?: headwordOfLemmaId(it.lemma)) }
            }.groupBy({ it.first }, { it.second })
                .mapValues { (_, heads) -> heads.distinct() }
        }
    }
    return noteWords
}

/** A URL's body streamed into a file as it arrives (a net's database: up to 15 MB gzipped), never whole in memory. */
internal suspend fun streamTo(http: HttpClient, url: String, file: Path) {
    http.prepareGet(url).execute { response ->
        if (!response.status.isSuccess()) throw KelmaSyncException("the server answered ${response.status.value}")
        val channel = response.bodyAsChannel()
        FileSystem.SYSTEM.sink(file).buffer().use { sink ->
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val read = channel.readAvailable(chunk, 0, chunk.size)
                if (read == -1) break
                if (read > 0) sink.write(chunk, 0, read)
            }
        }
    }
}

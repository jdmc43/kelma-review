package tech.kelma.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** How long a plugin's question waits for the learner before it counts as unanswered. */
internal const val PluginQuestionTimeoutMillis: Long = 5 * 60_000L

/** A question a plugin puts to the learner: one of [choices], or none when dismissed or unanswered. */
internal class PluginQuestion(
    val pluginName: String,
    val title: String,
    val message: String,
    val choices: List<String>,
) {
    internal val answer = CompletableDeferred<String?>()
}

/**
 * What plugins ask of Kelma's screens: places to open, questions for the learner, and [requests] such as the
 * reviewer's controls. The screens act on them in turn (AppContent opens each place as the app's own buttons do, and
 * shows the first question waiting), and keep [shown] up to date with what they show (PluginScreens.kt).
 */
internal class PluginUi {
    private val placeRequests = MutableSharedFlow<AppPlace>(extraBufferCapacity = 16)
    private val waiting = MutableStateFlow<List<PluginQuestion>>(emptyList())
    private val otherRequests = MutableSharedFlow<PluginRequest>(extraBufferCapacity = 16)

    val places: SharedFlow<AppPlace> = placeRequests
    val questions: StateFlow<List<PluginQuestion>> = waiting
    val requests: SharedFlow<PluginRequest> = otherRequests
    val shown = MutableStateFlow(PluginShown())

    /** Cards for Browse to select (it shows the first), kept until Browse shows and selects them. */
    val browseSelectRequest = MutableStateFlow<List<Long>?>(null)

    /** A sort for Browse, kept until Browse shows and sorts by it. */
    val browseSortRequest = MutableStateFlow<BrowseSorting?>(null)

    fun open(place: AppPlace) {
        placeRequests.tryEmit(place)
    }

    fun request(request: PluginRequest) {
        otherRequests.tryEmit(request)
    }

    /** Shows [question] and waits for the learner: their choice, or null when dismissed or after [timeoutMillis]. */
    suspend fun ask(question: PluginQuestion, timeoutMillis: Long = PluginQuestionTimeoutMillis): String? {
        waiting.update { it + question }
        try {
            return withTimeoutOrNull(timeoutMillis) { question.answer.await() }
        } finally {
            waiting.update { it - question }
        }
    }

    fun answer(question: PluginQuestion, choice: String?) {
        question.answer.complete(choice)
    }
}

/** A plugin's own small store: JSON values by key, kept with its installation and deleted with it. */
internal class PluginSettingsStore(
    private val persistence: PluginPersistence,
    private val pluginId: String,
    private val json: Json,
    private val clock: () -> Long = ::currentEpochMillis,
) {
    fun get(key: String): JsonElement? = persistence.setting(pluginId, key)?.let(json::parseToJsonElement)

    fun put(key: String, value: JsonElement) {
        persistence.setSetting(pluginId, key, json.encodeToString(JsonElement.serializer(), value), clock())
    }

    fun remove(key: String) {
        persistence.removeSetting(pluginId, key)
    }

    fun keys(): Set<String> = persistence.settingKeys(pluginId).toSet()
}

/**
 * What a running plugin may use besides registering: the collection (shared with the assistant), Kelma's screens,
 * and its own settings. [collection] and [ui] are null where the app offers none (tests, a build without them).
 */
internal class PluginRuntimeServices(
    val pluginName: String,
    val collection: CollectionAccess?,
    val ui: PluginUi?,
    val settings: PluginSettingsStore,
)

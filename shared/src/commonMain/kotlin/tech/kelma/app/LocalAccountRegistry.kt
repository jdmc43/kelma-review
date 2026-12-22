package tech.kelma.app

import androidx.compose.runtime.Composable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantSettingsStorage

internal const val LegacyCollectionDatabaseName = "kelma.db"
internal const val GuestCollectionDatabaseName = "kelma-guest.db"

@Serializable
internal data class LocalAccountRecord(
    val key: String,
    val endpoint: String,
    val username: String,
    val databaseName: String,
)

@Serializable
private data class LocalAccountRegistryState(
    val initialized: Boolean = false,
    val activeKey: String? = null,
    val accounts: List<LocalAccountRecord> = emptyList(),
    // This device's colour scheme (KelmaColorScheme.key); it outlives accounts.
    val colorScheme: String? = null,
    // Whether the reviewer shows the review round timer on this device (null: on, the default).
    val showReviewRoundTimer: Boolean? = null,
    // Whether the reviewer shows how many cards this review finished for today (null: on, the default).
    val showReviewFinishedCount: Boolean? = null,
    // Assistant provider and endpoint for this device (secrets stay in the credential vault).
    val assistant: AssistantDeviceSettings? = null,
    // This device's answer to "How do you want to start?" (StartChoice.key); null until asked.
    val startChoice: String? = null,
    // How Words shows each language written in another script (language code → WordScript.key).
    val wordScripts: Map<String, String> = emptyMap(),
    val storeRating: StoreRatingState = StoreRatingState(),
)

internal interface LocalAccountRegistryStorage {
    fun read(): String?
    fun write(value: String)
}

@Composable
internal expect fun rememberLocalAccountRegistryStorage(): LocalAccountRegistryStorage

internal class LocalAccountRegistry(
    private val storage: LocalAccountRegistryStorage,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AssistantSettingsStorage {
    private var state = storage.read()?.let { encoded ->
        runCatching { json.decodeFromString<LocalAccountRegistryState>(encoded) }.getOrNull()
    } ?: LocalAccountRegistryState()

    override fun loadAssistantSettings(): AssistantDeviceSettings = state.assistant ?: AssistantDeviceSettings()

    override fun saveAssistantSettings(settings: AssistantDeviceSettings) {
        state = state.copy(assistant = settings)
        persist()
    }

    fun activeDatabaseName(): String = when {
        !state.initialized -> LegacyCollectionDatabaseName
        state.activeKey == null -> GuestCollectionDatabaseName
        else -> state.accounts.firstOrNull { it.key == state.activeKey }?.databaseName
            ?: GuestCollectionDatabaseName
    }

    fun registerCurrent(endpoint: String, username: String, databaseName: String) {
        val normalizedEndpoint = endpoint.trimEnd('/')
        val normalizedUsername = username.trim()
        val key = accountKey(normalizedEndpoint, normalizedUsername)
        val record = LocalAccountRecord(key, normalizedEndpoint, normalizedUsername, databaseName)
        state = state.copy(
            initialized = true,
            activeKey = key,
            accounts = state.accounts.filterNot { it.key == key } + record,
        )
        persist()
    }

    fun databaseName(endpoint: String, username: String): String? {
        val key = accountKey(endpoint, username)
        return state.accounts.firstOrNull { it.key == key }?.databaseName
    }

    fun activate(endpoint: String, username: String): String {
        val normalizedEndpoint = endpoint.trimEnd('/')
        val normalizedUsername = username.trim()
        val key = accountKey(normalizedEndpoint, normalizedUsername)
        val existing = state.accounts.firstOrNull { it.key == key }
        val databaseName = existing?.databaseName ?: "kelma-account-${key.take(24)}.db"
        registerCurrent(normalizedEndpoint, normalizedUsername, databaseName)
        return databaseName
    }

    fun deactivate() {
        state = state.copy(initialized = true, activeKey = null)
        persist()
    }

    fun activeAccount(): LocalAccountRecord? = state.accounts.firstOrNull { it.key == state.activeKey }

    fun remove(endpoint: String, username: String): LocalAccountRecord? {
        val key = accountKey(endpoint, username)
        val removed = state.accounts.firstOrNull { it.key == key } ?: return null
        state = state.copy(
            initialized = true,
            activeKey = state.activeKey.takeUnless { it == key },
            accounts = state.accounts.filterNot { it.key == key },
        )
        persist()
        return removed
    }

    internal fun accounts(): List<LocalAccountRecord> = state.accounts

    fun colorScheme(): KelmaColorScheme = KelmaColorScheme.fromKey(state.colorScheme)

    fun setColorScheme(scheme: KelmaColorScheme) {
        if (state.colorScheme == scheme.key) return
        state = state.copy(colorScheme = scheme.key)
        persist()
    }

    fun showReviewRoundTimer(): Boolean = state.showReviewRoundTimer ?: true

    fun setShowReviewRoundTimer(show: Boolean) {
        if (state.showReviewRoundTimer == show) return
        state = state.copy(showReviewRoundTimer = show)
        persist()
    }

    fun showReviewFinishedCount(): Boolean = state.showReviewFinishedCount ?: true

    fun setShowReviewFinishedCount(show: Boolean) {
        if (state.showReviewFinishedCount == show) return
        state = state.copy(showReviewFinishedCount = show)
        persist()
    }

    /** Counts a deck completed on this day (since 1970), and says whether to ask for a store rating now. */
    fun completedDeckOn(day: Long): Boolean {
        val (rating, ask) = state.storeRating.completedOn(day)
        if (rating != state.storeRating) {
            state = state.copy(storeRating = rating)
            persist()
        }
        return ask
    }

    /** The first-run answer given on this device (before any account was open), or null. */
    fun startChoice(): StartChoice? = StartChoice.of(state.startChoice)

    fun setStartChoice(choice: StartChoice) {
        if (state.startChoice == choice.key) return
        state = state.copy(startChoice = choice.key)
        persist()
    }

    /** How Words shows each language written in another script on this device (language → WordScript.key). */
    fun wordScripts(): Map<String, String> = state.wordScripts

    fun setWordScript(language: String, key: String) {
        if (state.wordScripts[language] == key) return
        state = state.copy(wordScripts = state.wordScripts + (language to key))
        persist()
    }

    private fun persist() {
        storage.write(json.encodeToString(state))
    }
}

internal fun accountKey(endpoint: String, username: String): String =
    SchedulerHistorySha256()
        .update(endpoint.trimEnd('/').lowercase())
        .update("\u0000")
        .update(username.trim().lowercase())
        .hexDigest()

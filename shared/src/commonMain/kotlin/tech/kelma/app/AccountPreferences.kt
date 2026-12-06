package tech.kelma.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import tech.kelma.db.KelmaDatabase

/** KelmaSync lists this capability when it has `GET/PATCH /v2/preferences`. */
internal const val AccountPreferencesCapability = "account_preferences_v1"

/** One shared value and the client time it was set at; [pending] until KelmaSync has confirmed it. */
data class AccountPreference(
    val value: JsonElement,
    val clientTimeMillis: Long,
    val pending: Boolean = false,
)

/**
 * Small values every client of an account shares through KelmaSync: the onboarding steps and tips the learner
 * has finished and whether Options show the advanced settings ([OnboardingKeys]). Each key keeps the value
 * with the newest client time (a tie keeps KelmaSync's), so devices converge whatever order they sync in.
 * A collection without an account keeps them on the device.
 */
data class AccountPreferences(val entries: Map<String, AccountPreference> = emptyMap()) {
    fun boolean(key: String): Boolean? = (entries[key]?.value as? JsonPrimitive)?.booleanOrNull

    fun string(key: String): String? =
        (entries[key]?.value as? JsonPrimitive)?.takeIf { it.isString }?.content

    val pending: Map<String, AccountPreference> get() = entries.filterValues(AccountPreference::pending)

    /** This device's change, newer than what it has for those keys even if its clock is behind. */
    fun set(values: Map<String, JsonElement>, nowMillis: Long): AccountPreferences = copy(
        entries = entries + values.mapValues { (key, value) ->
            val after = entries[key]?.clientTimeMillis?.plus(1) ?: Long.MIN_VALUE
            AccountPreference(value, maxOf(nowMillis, after), pending = true)
        },
    )

    /**
     * Merges KelmaSync's map (from a GET or a PATCH): a key it holds at the same or a newer time replaces this
     * device's and is confirmed; a key this device changed later stays pending, to be sent next time.
     */
    fun reconciledWith(remote: Map<String, AccountPreference>): AccountPreferences = copy(
        entries = (entries.keys + remote.keys).associateWith { key ->
            val local = entries[key]
            val server = remote[key]
            when {
                server == null -> checkNotNull(local)
                local == null || server.clientTimeMillis >= local.clientTimeMillis -> server.copy(pending = false)
                else -> local.copy(pending = true)
            }
        },
    )
}

/** The preferences of the open collection's database (the account's, or the guest collection's). */
internal class AccountPreferencesStore(private val database: KelmaDatabase) {
    private val queries = database.accountPreferencesQueries

    fun load(): AccountPreferences = AccountPreferences(
        queries.selectAccountPreferences { key, valueJson, clientTime, pending ->
            key to AccountPreference(Json.parseToJsonElement(valueJson), clientTime, pending == 1L)
        }.executeAsList().toMap(),
    )

    fun set(values: Map<String, JsonElement>, nowMillis: Long = currentEpochMillis()): AccountPreferences =
        update { it.set(values, nowMillis) }

    /** Applies KelmaSync's map against what is stored now (a change made meanwhile stays pending). */
    fun reconcile(remote: Map<String, AccountPreference>): AccountPreferences = update { it.reconciledWith(remote) }

    private fun update(change: (AccountPreferences) -> AccountPreferences): AccountPreferences =
        database.transactionWithResult {
            queries.lockAccountPreferences()
            val before = load()
            val after = change(before)
            after.entries.filter { (key, entry) -> before.entries[key] != entry }.forEach { (key, entry) ->
                queries.upsertAccountPreference(key, entry.value.toString(), entry.clientTimeMillis, if (entry.pending) 1L else 0L)
            }
            after
        }
}

@Serializable
internal data class AccountPreferencesWire(val preferences: Map<String, AccountPreferenceWire> = emptyMap())

@Serializable
internal data class AccountPreferenceWire(
    val value: JsonElement = JsonNull,
    @SerialName("client_time") val clientTime: String,
)

internal fun Map<String, AccountPreference>.toWire(): AccountPreferencesWire =
    AccountPreferencesWire(mapValues { (_, entry) -> AccountPreferenceWire(entry.value, epochMillisToRfc3339(entry.clientTimeMillis)) })

internal fun AccountPreferencesWire.toPreferences(): Map<String, AccountPreference> =
    preferences.mapNotNull { (key, entry) ->
        rfc3339ToEpochMillis(entry.clientTime)?.let { key to AccountPreference(entry.value, it) }
    }.toMap()

/**
 * Sends this device's pending preferences and takes KelmaSync's (one PATCH, or a GET when nothing is pending).
 * Servers without the capability are skipped: the values then stay on this device. Returns the merged
 * preferences, or null when skipped.
 */
internal suspend fun syncAccountPreferences(
    client: KelmaSyncService,
    store: AccountPreferencesStore,
    token: String,
    capabilities: Set<String>,
): AccountPreferences? {
    if (AccountPreferencesCapability !in capabilities) return null
    val pending = withContext(Dispatchers.Default) { store.load().pending }
    val remote = if (pending.isEmpty()) client.getAccountPreferences(token) else client.patchAccountPreferences(token, pending)
    return withContext(Dispatchers.Default) { store.reconcile(remote) }
}

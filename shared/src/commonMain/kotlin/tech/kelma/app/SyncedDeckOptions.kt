package tech.kelma.app

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

internal fun SyncedCollection.effectiveDeckOptions(
    deckName: String,
    localOptions: Map<String, DeckOptions>,
    fallback: DeckOptions = DeckOptions(),
): DeckOptions = localOptions[deckName]
    // The FSRS-7 switch time, the spread of due dates and spaced retries are the account's (from fallback).
    ?.copy(
        fsrs7SwitchedAtMillis = fallback.fsrs7SwitchedAtMillis,
        fuzzSinceMillis = fallback.fuzzSinceMillis,
        spacedRetriesSinceMillis = fallback.spacedRetriesSinceMillis,
    )
    ?: fallback.withSyncedDeckSettings(deckRecords[deckName]?.config)

/**
 * The deck options every device shares through the deck record's config: the daily limits (`newLimit`,
 * `reviewLimit`, as Anki names them) and the prerequisites switch (`prerequisites: false` = off).
 */
internal data class SyncedDeckSettings(
    val newCardsPerDay: Int?,
    val maximumReviewsPerDay: Int?,
    val usePrerequisites: Boolean,
)

internal fun JsonObject?.syncedDeckSettings(): SyncedDeckSettings = SyncedDeckSettings(
    newCardsPerDay = this?.validDailyLimit("newLimit"),
    maximumReviewsPerDay = this?.validDailyLimit("reviewLimit"),
    usePrerequisites = (this?.get(PrerequisitesConfigKey) as? JsonPrimitive)?.booleanOrNull != false,
)

/** These options with the deck's shared settings from KelmaSync (none for a deck only on this device). */
internal fun DeckOptions.withSyncedDeckSettings(config: JsonObject?): DeckOptions {
    if (config == null) return this
    val settings = config.syncedDeckSettings()
    return copy(
        newCardsPerDay = settings.newCardsPerDay ?: newCardsPerDay,
        maximumReviewsPerDay = settings.maximumReviewsPerDay ?: maximumReviewsPerDay,
        usePrerequisites = settings.usePrerequisites,
    )
}

/** Whether the deck's config on KelmaSync already holds these options' shared settings. */
internal fun JsonObject.holdsSyncedDeckSettings(options: DeckOptions): Boolean {
    val actual = syncedDeckSettings()
    return actual.newCardsPerDay == options.newCardsPerDay &&
        actual.maximumReviewsPerDay == options.maximumReviewsPerDay &&
        actual.usePrerequisites == options.usePrerequisites
}

/** Writes the shared settings into a deck config that already holds the deck's other (unknown) keys. */
internal fun JsonObjectBuilder.putSyncedDeckSettings(options: DeckOptions, existing: Map<String, JsonElement>) {
    existing.forEach { (key, value) -> if (key != PrerequisitesConfigKey) put(key, value) }
    put("newLimit", JsonPrimitive(options.newCardsPerDay))
    put("reviewLimit", JsonPrimitive(options.maximumReviewsPerDay))
    // On is the default: the key appears only when the switch is off.
    if (!options.usePrerequisites) put(PrerequisitesConfigKey, JsonPrimitive(false))
}

private const val PrerequisitesConfigKey = "prerequisites"

private fun JsonObject.validDailyLimit(name: String): Int? =
    (get(name) as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..9_999 }

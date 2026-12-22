package tech.kelma.app

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Card prerequisites on KelmaSync (API.md, "Card prerequisites"). Links arrive with the manifest when asked with
 * `card_links_since` (their own cursor; empty = all), and are sent only to servers that list this capability:
 * KelmaSync rejects unknown request fields, so an older server would refuse the whole batch.
 */
internal const val CardLinksSyncCapability = "card_links_v1"

/** Servers that know `until_learned`; a link that says it stays on this device until the server does. */
internal const val CardLinksUntilLearnedCapability = "card_links_v2"

@Serializable
data class SyncCardLink(
    @SerialName("prerequisite_note_guid") val prerequisiteNoteGuid: String,
    @SerialName("prerequisite_ord") val prerequisiteOrd: Int,
    @SerialName("dependent_note_guid") val dependentNoteGuid: String,
    @SerialName("dependent_ord") val dependentOrd: Int,
    val linked: Boolean,
    @SerialName("intent_id") val intentId: String,
    @SerialName("client_modified_at") val clientModifiedAt: String,
    @SerialName("modified_at") val modifiedAt: String = "",
    @SerialName("until_learned") val untilLearned: Boolean = false,
)

@Serializable
data class CardLinkPushBody(
    @SerialName("prerequisite_note_guid") val prerequisiteNoteGuid: String,
    @SerialName("prerequisite_ord") val prerequisiteOrd: Int,
    @SerialName("dependent_note_guid") val dependentNoteGuid: String,
    @SerialName("dependent_ord") val dependentOrd: Int,
    val linked: Boolean,
    @SerialName("intent_id") val intentId: String,
    @SerialName("client_modified_at") val clientModifiedAt: String,
    // (Left out when false: a server without card_links_v2 refuses a field it doesn't know.)
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("until_learned")
    val untilLearned: Boolean = false,
)

@Serializable
data class CardLinkPushResult(
    val accepted: Boolean,
    val applied: Boolean,
    val link: SyncCardLink,
)

/** A link KelmaSync refused: [reason] is `cycle`, `limit` or `intent_conflict`. */
data class RefusedCardLink(val intentId: String, val reason: String)

internal data class CardLinkUploadResult(
    val uploadedIntentIds: Set<String> = emptySet(),
    val refused: List<RefusedCardLink> = emptyList(),
)

/** Uploads link intents; refused ones come back so this device drops them and shows KelmaSync's links. */
internal suspend fun uploadCardLinks(
    links: List<PendingCardLinkUpload>,
    post: BatchPoster,
    progress: suspend (SyncPushProgress) -> Unit,
): CardLinkUploadResult {
    if (links.isEmpty()) return CardLinkUploadResult()
    progress(SyncPushProgress(SyncPushResource.CardLinks, 0, links.size))
    val uploaded = mutableSetOf<String>()
    val refused = mutableListOf<RefusedCardLink>()
    links.chunked(MaximumBatchPushRecords).forEach { chunk ->
        val response = post(BatchPushRequest(cardLinks = chunk.map(PendingCardLinkUpload::body)), false)
        val conflicts = response.conflicts["card_links"].orEmpty()
        val accepted = response.accepted["card_links"] ?: 0
        if (accepted + conflicts.size != chunk.size || response.cardLinks.size != accepted) {
            throw KelmaSyncException("KelmaSync did not acknowledge every uploaded card link")
        }
        val refusedIntents = conflicts.associate { conflict ->
            (conflict.client["intent_id"] as? JsonPrimitive)?.contentOrNull.orEmpty() to conflict.reason
        }
        if (!chunk.map(PendingCardLinkUpload::intentId).containsAll(refusedIntents.keys)) {
            throw KelmaSyncException("KelmaSync refused a card link this device didn't send")
        }
        chunk.forEach { pending ->
            val reason = refusedIntents[pending.intentId]
            if (reason == null) uploaded += pending.intentId else refused += RefusedCardLink(pending.intentId, reason)
        }
        val done = uploaded.size + refused.size
        progress(SyncPushProgress(SyncPushResource.CardLinks, done, links.size, uploaded.size, refused.size))
    }
    return CardLinkUploadResult(uploaded, refused)
}

/** The sync log's line for links KelmaSync refused. */
internal fun List<RefusedCardLink>.refusalMessage(): String {
    val loops = count { it.reason == "cycle" }
    val links = if (size == 1) "1 prerequisite link wasn't" else "$size prerequisite links weren't"
    return when {
        loops == size -> "$links saved: another device already linked these cards the other way (a loop)."
        loops == 0 -> "$links saved: a card can have at most $MaximumPrerequisitesPerCard prerequisites."
        else -> "$links saved: a loop, or more than $MaximumPrerequisitesPerCard prerequisites for a card."
    }
}

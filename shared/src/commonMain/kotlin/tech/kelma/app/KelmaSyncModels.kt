package tech.kelma.app

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

const val DefaultKelmaSyncEndpoint = "https://sync2.kelma.tech"
internal const val CardFlagSyncCapability = "card_flag_intents_v1"
internal const val ReviewRetractionSyncCapability = "review_retractions_v1"

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
    @SerialName("client_label") val clientLabel: String,
)

@Serializable
data class LoginResponse(
    val token: String,
    @SerialName("client_id") val clientId: String,
)

@Serializable
data class CodeLoginRequest(
    val code: String,
    @SerialName("client_label") val clientLabel: String,
)

/** A sign-in with kelma.tech's one-time code (Google or Apple there): the sync sign-in, whose account it is, and
 * kelma.tech's own token for it. */
@Serializable
data class CodeLoginResponse(
    val token: String,
    @SerialName("client_id") val clientId: String,
    val username: String,
    @SerialName("kelma_token") val kelmaToken: String = "",
)

@Serializable
data class SyncError(
    val error: String = "request_failed",
    val message: String = "",
)

@Serializable
data class SyncManifest(
    val capabilities: Set<String> = emptySet(),
    val notes: List<ManifestEntry> = emptyList(),
    val cards: List<ManifestEntry> = emptyList(),
    val reviews: List<ManifestEntry> = emptyList(),
    @SerialName("review_retractions") val reviewRetractions: List<SyncReviewRetraction> = emptyList(),
    @SerialName("study_days") val studyDays: List<SyncStudyDay> = emptyList(),
    val notetypes: List<ManifestEntry> = emptyList(),
    val decks: List<ManifestEntry> = emptyList(),
    val media: List<ManifestEntry> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList(),
    /** Card prerequisites changed since `card_links_since` (CardLinkSync.kt). */
    @SerialName("card_links") val cardLinks: List<SyncCardLink> = emptyList(),
    @SerialName("server_time") val serverTime: String,
)

@Serializable
data class ManifestEntry(
    val guid: String = "",
    @SerialName("card_id") val cardId: Long = 0,
    @SerialName("review_id") val reviewId: Long = 0,
    @SerialName("notetype_id") val notetypeId: Long = 0,
    val name: String = "",
    val filename: String = "",
    @SerialName("size_bytes") val sizeBytes: Long = 0,
    @SerialName("modified_at") val modifiedAt: String = "",
    @SerialName("study_state") val studyState: CardStudyState = CardStudyState.Active,
    @SerialName("study_state_modified_at") val studyStateModifiedAt: String = "",
    @SerialName("study_state_client_modified_at") val studyStateClientModifiedAt: String = "",
    @SerialName("schedule_reset_through_review_id") val scheduleResetThroughReviewId: Long = 0,
    @SerialName("schedule_reset_modified_at") val scheduleResetModifiedAt: String = "",
    @SerialName("schedule_reset_client_modified_at") val scheduleResetClientModifiedAt: String = "",
    @SerialName("due_date_override_ms") val dueDateOverrideMillis: Long = 0,
    @SerialName("due_date_override_modified_at") val dueDateOverrideModifiedAt: String = "",
    @SerialName("due_date_override_client_modified_at") val dueDateOverrideClientModifiedAt: String = "",
    val mark: SyncNoteMark? = null,
    val flag: SyncCardFlag? = null,
)

@Serializable
data class SyncTombstone(
    val type: String,
    @SerialName("resource_id") val resourceId: String,
)

@Serializable
internal data class MediaFilenamesRequest(
    val filenames: List<String>,
)

@Serializable
internal data class PreparedMediaTarResponse(
    @SerialName("job_id") val jobId: String,
    @SerialName("archive_bytes") val archiveBytes: Long,
    @SerialName("payload_bytes") val payloadBytes: Long,
    val files: Int,
    @SerialName("expires_at") val expiresAt: String,
)

@Serializable
data class BatchPullRequest(
    val notes: List<String> = emptyList(),
    val cards: List<Long> = emptyList(),
    val reviews: List<Long> = emptyList(),
    @SerialName("review_retractions") val reviewRetractions: List<Long> = emptyList(),
    val notetypes: List<Long> = emptyList(),
    val decks: List<String> = emptyList(),
)

@Serializable
data class BatchPullResponse(
    val notes: List<SyncNote> = emptyList(),
    val cards: List<SyncCard> = emptyList(),
    val reviews: List<SyncReview> = emptyList(),
    @SerialName("review_retractions") val reviewRetractions: List<SyncReviewRetraction> = emptyList(),
    val notetypes: List<SyncNotetype> = emptyList(),
    val decks: List<SyncDeck> = emptyList(),
)

@Serializable
data class SyncNoteMark(
    val marked: Boolean,
    @SerialName("intent_id") val intentId: String,
    @SerialName("modified_at") val modifiedAt: String = "",
    @SerialName("client_modified_at") val clientModifiedAt: String,
)

@Serializable
data class SyncCardFlag(
    val flag: Int,
    @SerialName("intent_id") val intentId: String,
    @SerialName("modified_at") val modifiedAt: String = "",
    @SerialName("client_modified_at") val clientModifiedAt: String,
)

@Serializable
data class SyncNote(
    val guid: String,
    @SerialName("notetype_id") val notetypeId: Long = 0,
    val fields: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val checksum: String = "",
    @SerialName("modified_at") val modifiedAt: String = "",
    @SerialName("client_modified_at") val clientModifiedAt: String = "",
    val mark: SyncNoteMark? = null,
)

@Serializable
data class SyncCard(
    @SerialName("card_id") val cardId: Long,
    @SerialName("note_guid") val noteGuid: String,
    @SerialName("deck_name") val deckName: String,
    val ord: Int = 0,
    /** Opaque source payload; only an explicit New-card position may affect New gather order. */
    val scheduling: JsonObject = JsonObject(emptyMap()),
    @SerialName("study_state") val studyState: CardStudyState = CardStudyState.Active,
    @SerialName("study_state_modified_at") val studyStateModifiedAt: String = "",
    @SerialName("study_state_client_modified_at") val studyStateClientModifiedAt: String = "",
    @SerialName("schedule_reset_through_review_id") val scheduleResetThroughReviewId: Long = 0,
    @SerialName("schedule_reset_modified_at") val scheduleResetModifiedAt: String = "",
    @SerialName("schedule_reset_client_modified_at") val scheduleResetClientModifiedAt: String = "",
    @SerialName("due_date_override_ms") val dueDateOverrideMillis: Long = 0,
    @SerialName("due_date_override_modified_at") val dueDateOverrideModifiedAt: String = "",
    @SerialName("due_date_override_client_modified_at") val dueDateOverrideClientModifiedAt: String = "",
    @SerialName("modified_at") val modifiedAt: String = "",
    @SerialName("client_modified_at") val clientModifiedAt: String = "",
    @SerialName("created_at") val createdAt: String? = null,
    val flag: SyncCardFlag? = null,
)

/**
 * Anki stores a New card's gather position in `due`. It is not a due date and
 * is safe to use only when the source explicitly identifies the card as New.
 */
internal val SyncCard.synchronizedFlag: Int
    get() = flag?.flag?.takeIf { it in 0..7 }
        ?: scheduling["flags"]?.jsonPrimitive?.intOrNull?.takeIf { it in 0..7 }
        ?: 0

internal val SyncCard.synchronizedNewPosition: Long?
    get() {
        if (scheduling["type"]?.jsonPrimitive?.intOrNull != 0) return null
        return scheduling["due"]?.jsonPrimitive?.longOrNull?.takeIf { it >= 0L }
    }

@Serializable
data class SyncReview(
    @SerialName("review_id") val reviewId: Long,
    @SerialName("source_card_id") val sourceCardId: Long = 0,
    @SerialName("note_guid") val noteGuid: String = "",
    @SerialName("card_ord") val cardOrd: Int = 0,
    @SerialName("deck_name") val deckName: String = "",
    val ease: Int = 0,
    val interval: Int = 0,
    @SerialName("last_interval") val lastInterval: Int = 0,
    val factor: Int = 0,
    @SerialName("taken_millis") val takenMillis: Int = 0,
    @SerialName("review_kind") val reviewKind: Int = 0,
    val checksum: String = "",
    @SerialName("modified_at") val modifiedAt: String = "",
)

@Serializable
data class SyncReviewRetraction(
    @SerialName("review_id") val reviewId: Long,
    @SerialName("intent_id") val intentId: String,
    @SerialName("client_modified_at") val clientModifiedAt: String,
    @SerialName("modified_at") val modifiedAt: String,
)

@Serializable
data class SyncStudyDay(
    val day: Long,
    @SerialName("deck_name") val deckName: String,
    @SerialName("new_studied") val newStudied: Int = 0,
    @SerialName("review_studied") val reviewStudied: Int = 0,
    @SerialName("learning_studied") val learningStudied: Int = 0,
    @SerialName("milliseconds_studied") val millisecondsStudied: Long = 0,
    @SerialName("modified_at") val modifiedAt: String = "",
)

@Serializable
data class SyncNotetype(
    @SerialName("notetype_id") val notetypeId: Long,
    val name: String,
    val definition: JsonObject = JsonObject(emptyMap()),
    val checksum: String = "",
    @SerialName("modified_at") val modifiedAt: String = "",
    @SerialName("client_modified_at") val clientModifiedAt: String = "",
)

@Serializable
data class SyncDeck(
    val name: String,
    val config: JsonObject = JsonObject(emptyMap()),
    val checksum: String = "",
    @SerialName("modified_at") val modifiedAt: String = "",
    @SerialName("client_modified_at") val clientModifiedAt: String = "",
)

data class SyncMediaFile(
    val filename: String,
    val modifiedAt: String,
    val bytes: ByteArray,
    val sizeBytes: Long = bytes.size.toLong(),
)

data class PullReport(
    val collection: SyncedCollection,
    val downloaded: Int,
    val removed: Int,
    val remoteMediaMissing: Set<String> = emptySet(),
    val downloadedMediaFilenames: Set<String> = emptySet(),
    /** Link rows that changed; stored with [SyncedCollection.cardLinksCursor] (CardLinkPersistence). */
    val cardLinks: List<SyncCardLink> = emptyList(),
)

data class SyncedCollection(
    val notes: Map<String, SyncNote> = emptyMap(),
    val cards: Map<Long, SyncCard> = emptyMap(),
    val reviews: Map<Long, SyncReview> = emptyMap(),
    val reviewRetractions: Map<Long, SyncReviewRetraction> = emptyMap(),
    val studyDays: Map<String, SyncStudyDay> = emptyMap(),
    val notetypes: Map<Long, SyncNotetype> = emptyMap(),
    val deckRecords: Map<String, SyncDeck> = emptyMap(),
    val media: Map<String, SyncMediaFile> = emptyMap(),
    val deckNames: Set<String> = emptySet(),
    val serverTime: String? = null,
    val capabilities: Set<String> = emptySet(),
    /** The card links' own manifest cursor: null until a server that keeps links has sent them all. */
    val cardLinksCursor: String? = null,
) {
    fun apply(
        manifest: SyncManifest,
        pulled: BatchPullResponse,
        downloadedMedia: Map<String, SyncMediaFile> = emptyMap(),
        remoteMediaMissing: Set<String> = emptySet(),
    ): PullReport {
        val nextNotes = notes.toMutableMap()
        val nextCards = cards.toMutableMap()
        val nextReviews = reviews.toMutableMap()
        val nextReviewRetractions = reviewRetractions.toMutableMap()
        val nextStudyDays = studyDays.toMutableMap()
        val nextNotetypes = notetypes.toMutableMap()
        val nextDeckRecords = deckRecords.toMutableMap()
        val nextMedia = media.toMutableMap()
        val nextDeckNames = deckNames.toMutableSet()
        var removed = 0

        manifest.tombstones.forEach { tombstone ->
            when (tombstone.type) {
                "note" -> {
                    if (nextNotes.remove(tombstone.resourceId) != null) removed++
                    val cardIds = nextCards.values.filter { it.noteGuid == tombstone.resourceId }.map { it.cardId }
                    cardIds.forEach { if (nextCards.remove(it) != null) removed++ }
                }
                "card" -> tombstone.resourceId.toLongOrNull()?.let {
                    if (nextCards.remove(it) != null) removed++
                }
                "notetype" -> tombstone.resourceId.toLongOrNull()?.let {
                    if (nextNotetypes.remove(it) != null) removed++
                }
                "deck" -> {
                    if (nextDeckRecords.remove(tombstone.resourceId) != null) removed++
                    nextDeckNames.remove(tombstone.resourceId)
                }
                "media" -> if (nextMedia.remove(tombstone.resourceId) != null) removed++
            }
        }

        pulled.notes.forEach { nextNotes[it.guid] = it }
        pulled.cards.forEach {
            nextCards[it.cardId] = it
            nextDeckNames += it.deckName
        }
        pulled.reviews.forEach { nextReviews[it.reviewId] = it }
        pulled.reviewRetractions.forEach { nextReviewRetractions[it.reviewId] = it }
        manifest.studyDays.forEach { nextStudyDays[it.key()] = it }
        pulled.notetypes.forEach { nextNotetypes[it.notetypeId] = it }
        pulled.decks.forEach {
            nextDeckRecords[it.name] = it
            nextDeckNames += it.name
        }
        nextMedia.putAll(downloadedMedia)

        val next = copy(
            notes = nextNotes,
            cards = nextCards,
            reviews = nextReviews,
            reviewRetractions = nextReviewRetractions,
            studyDays = nextStudyDays,
            notetypes = nextNotetypes,
            deckRecords = nextDeckRecords,
            media = nextMedia,
            deckNames = nextDeckNames,
            serverTime = manifest.serverTime,
            capabilities = manifest.capabilities,
            cardLinksCursor = manifest.serverTime.takeIf { CardLinksSyncCapability in manifest.capabilities },
        )
        return PullReport(
            collection = next,
            downloaded = pulled.notes.size + pulled.cards.size + pulled.reviews.size +
                pulled.reviewRetractions.size + manifest.studyDays.size + pulled.notetypes.size +
                pulled.decks.size + downloadedMedia.size,
            removed = removed,
            remoteMediaMissing = remoteMediaMissing,
            downloadedMediaFilenames = downloadedMedia.keys,
            cardLinks = manifest.cardLinks,
        )
    }

    fun reviewCard(cardId: Long): ReviewCard? {
        val card = cards[cardId] ?: return null
        val note = notes[card.noteGuid] ?: return null
        return CardTemplateRenderer.render(card, note, notetypes[note.notetypeId], media)
    }
}

private fun SyncStudyDay.key(): String = "$day\u0000$deckName"

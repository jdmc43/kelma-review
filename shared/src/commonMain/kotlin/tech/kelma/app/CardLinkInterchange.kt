package tech.kelma.app

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A card prerequisite in Kelma JSON v2 (`cardLinks`). */
@Serializable
data class KelmaJsonCardLink(
    val prerequisite: KelmaJsonCardRef,
    val dependent: KelmaJsonCardRef,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val untilLearned: Boolean = false,
)

@Serializable
data class KelmaJsonCardRef(val noteGuid: String, val cardOrdinal: Int)

/** The ZIP entry where Kelma keeps card prerequisites in the .apkg/.colpkg files it writes (Anki ignores it). */
internal const val CardLinksPackageEntry = "kelma-card-links.json"
internal const val MaxCardLinksEntryBytes = 16 * 1024 * 1024
private const val DamagedCardLinks = "The package's card prerequisites could not be read and were skipped."

/** The same file KelmaSync's importer reads (internal/ankiimport/card_links.go). */
@Serializable
private data class CardLinksPackageFile(val format: String, val version: Int, val links: List<PackageCardLink>)

@Serializable
private data class PackageCardLink(
    val prerequisite: PackageCardRef,
    val dependent: PackageCardRef,
    @SerialName("until_learned") val untilLearned: Boolean = false,
)

@Serializable
private data class PackageCardRef(@SerialName("note_guid") val noteGuid: String, val ord: Int)

/** The links an export carries, and how many it left out because one of their cards is outside the export. */
internal data class ExportedCardLinks(val links: List<CardLink>, val leftOut: Int)

/**
 * Links whose two cards are both in the export (a deck, or the whole collection when [deckName] is null), so the
 * file is self-contained. Links to cards that no longer exist are not counted.
 */
internal fun SyncedCollection.exportedCardLinks(deckName: String?, links: Set<CardLink>): ExportedCardLinks {
    val decks = cards.values.associate { it.cardKey to it.deckName }
    fun selected(key: CardKey) = decks[key]?.let { deckName == null || it.isDeckOrDescendantOf(deckName) }
    val inside = links.filter { selected(it.prerequisite) == true && selected(it.dependent) == true }
    val leftOut = links.count { link ->
        val ends = listOf(selected(link.prerequisite), selected(link.dependent))
        null !in ends && ends.count { it == true } == 1
    }
    return ExportedCardLinks(inside.sortedWith(CardLinkOrder), leftOut)
}

internal fun List<CardLink>.toKelmaJson(): List<KelmaJsonCardLink> = map { link ->
    KelmaJsonCardLink(
        KelmaJsonCardRef(link.prerequisite.noteGuid, link.prerequisite.ord),
        KelmaJsonCardRef(link.dependent.noteGuid, link.dependent.ord),
        link.untilLearned,
    )
}

internal fun List<KelmaJsonCardLink>.fromKelmaJson(): List<CardLink> = map { link ->
    CardLink(
        CardKey(link.prerequisite.noteGuid, link.prerequisite.cardOrdinal),
        CardKey(link.dependent.noteGuid, link.dependent.cardOrdinal),
        link.untilLearned,
    )
}

internal fun encodeCardLinksPackageEntry(links: List<CardLink>): ByteArray = Json.encodeToString(
    CardLinksPackageFile(
        format = "kelma-card-links",
        version = 1,
        links = links.map { link ->
            PackageCardLink(
                PackageCardRef(link.prerequisite.noteGuid, link.prerequisite.ord),
                PackageCardRef(link.dependent.noteGuid, link.dependent.ord),
                link.untilLearned,
            )
        },
    ),
).encodeToByteArray()

/** Reads the package's links entry; a damaged entry costs only the links (with a warning), never the deck. */
internal fun decodeCardLinksPackageEntry(read: () -> ByteArray, json: Json): Pair<List<CardLink>, List<String>> {
    val file = runCatching {
        json.decodeFromString<CardLinksPackageFile>(read().decodeToString(throwOnInvalidSequence = true))
    }.getOrNull()?.takeIf { it.format == "kelma-card-links" && it.version == 1 }
        ?: return emptyList<CardLink>() to listOf(DamagedCardLinks)
    return file.links.map { link ->
        CardLink(
            CardKey(link.prerequisite.noteGuid, link.prerequisite.ord),
            CardKey(link.dependent.noteGuid, link.dependent.ord),
            link.untilLearned,
        )
    } to emptyList()
}

/**
 * Turns links keyed by the file's (note GUID, ordinal) into links between the plan's cards, so the importer's GUID
 * map (a conflicting note becomes a copy) carries them along. Links naming a card the file lacks are skipped.
 */
internal fun importedCardLinks(
    links: List<CardLink>,
    notes: List<ImportedNote>,
    cards: List<ImportedCard>,
    warnings: MutableList<String>,
): List<ImportedCardLink> {
    val noteIds = notes.associate { it.guid to it.sourceId }
    val cardIds = cards.associate { (it.noteSourceId to it.ordinal) to it.sourceId }
    fun card(key: CardKey) = noteIds[key.noteGuid]?.let { cardIds[it to key.ord] }
    val mapped = links.distinct().mapNotNull { link ->
        val prerequisite = card(link.prerequisite) ?: return@mapNotNull null
        val dependent = card(link.dependent) ?: return@mapNotNull null
        ImportedCardLink(prerequisite, dependent, link.untilLearned).takeIf { prerequisite != dependent }
    }
    if (mapped.size < links.distinct().size) {
        warnings += "Card prerequisites naming cards outside the file were skipped."
    }
    return mapped
}

private val CardLinkOrder = compareBy<CardLink>(
    { it.dependent.noteGuid },
    { it.dependent.ord },
    { it.prerequisite.noteGuid },
    { it.prerequisite.ord },
)

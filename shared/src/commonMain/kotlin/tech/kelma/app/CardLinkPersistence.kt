package tech.kelma.app

import tech.kelma.db.KelmaQueries

/**
 * Card prerequisites on this device: KelmaSync's link rows (one per pair ever linked; `linked = false` keeps a
 * removal's clock) overlaid with this device's link intents until KelmaSync shows them. The newest client time
 * wins, ties go to the larger intent id, the same rule as KelmaSync and card flags.
 */
internal class CardLinkPersistence(private val queries: KelmaQueries) {
    /** The links in force: KelmaSync's, with this device's pending changes on top. */
    fun effective(): Set<CardLink> {
        val linked = mutableMapOf<Pair<CardKey, CardKey>, CardLink?>()
        queries.selectSyncCardLinks { prerequisiteGuid, prerequisiteOrd, dependentGuid, dependentOrd, on, _, _, _,
                untilLearned ->
            cardLink(prerequisiteGuid, prerequisiteOrd, dependentGuid, dependentOrd, untilLearned) to (on == 1L)
        }.executeAsList().forEach { (link, on) -> linked[link.pair] = link.takeIf { on } }
        intents().forEach { intent -> linked[intent.link.pair] = intent.link.takeIf { intent.linked } }
        return linked.values.filterNotNull().toSet()
    }

    /**
     * Links or unlinks every given pair. Linking refuses a self link, a link that would close a loop, and more
     * than [MaximumPrerequisitesPerCard] prerequisites for one card, as KelmaSync does. A plain link replaces one
     * made until the card is learned, never the other way round.
     */
    fun change(links: Collection<CardLink>, linked: Boolean, nowMillis: Long) {
        val current = effective()
        val learning = current.filterTo(mutableSetOf(), CardLink::untilLearned)
        val changed = links.distinct()
            .filter { (it in current) != linked || (linked && !it.untilLearned && it in learning) }
        if (linked) {
            val graph = CardLinkGraph(current)
            changed.forEach { link ->
                graph.refusal(link)?.let { throw IllegalArgumentException(it) }
                graph.add(link)
            }
        }
        write(changed, linked, nowMillis)
    }

    /**
     * Links what an import carries. A link that would make a loop or pass the limit is skipped, not refused, so
     * the rest of the file still arrives. Returns how many new links were added and how many were skipped.
     */
    fun import(links: Collection<CardLink>, nowMillis: Long): Pair<Int, Int> {
        val current = effective()
        val graph = CardLinkGraph(current)
        val new = links.distinct().filter { it !in current }
        val added = new.filter { link -> graph.refusal(link) == null && graph.add(link) }
        write(added, true, nowMillis)
        return added.size to new.size - added.size
    }

    private fun write(changed: List<CardLink>, linked: Boolean, nowMillis: Long) {
        val latest = latestTimes()
        changed.forEach { link ->
            queries.upsertLocalCardLinkIntent(
                link.prerequisite.noteGuid,
                link.prerequisite.ord.toLong(),
                link.dependent.noteGuid,
                link.dependent.ord.toLong(),
                if (linked) 1L else 0L,
                randomUuidString(),
                // Later than what this device knows for the pair, even with a clock behind KelmaSync's.
                maxOf(nowMillis, (latest[link] ?: Long.MIN_VALUE) + 1L),
                if (link.untilLearned) 1L else 0L,
            )
        }
    }

    fun pendingUploads(): List<PendingCardLinkUpload> =
        queries.selectPendingLocalCardLinks { prerequisiteGuid, prerequisiteOrd, dependentGuid, dependentOrd,
                linked, intentId, modifiedAt, untilLearned ->
            PendingCardLinkUpload(
                cardLink(prerequisiteGuid, prerequisiteOrd, dependentGuid, dependentOrd, untilLearned),
                linked == 1L,
                intentId,
                modifiedAt,
            )
        }.executeAsList()

    fun markUploaded(intentIds: Collection<String>) = intentIds.forEach(queries::markLocalCardLinkUploaded)

    /** KelmaSync refused these (a loop, a limit): they are dropped, so this device shows KelmaSync's links. */
    fun drop(intentIds: Collection<String>) = intentIds.forEach(queries::deleteLocalCardLinkIntent)

    fun cursor(): String? = queries.selectCardLinkCursor().executeAsOneOrNull()

    /**
     * Stores the link rows of a pull and its cursor, then retires the intents KelmaSync now shows (the same
     * intent, or a newer one won) and retries uploaded intents it doesn't show yet.
     */
    fun applyPulled(rows: List<SyncCardLink>, cursor: String?) {
        rows.forEach { row ->
            queries.upsertSyncCardLink(
                row.prerequisiteNoteGuid,
                row.prerequisiteOrd.toLong(),
                row.dependentNoteGuid,
                row.dependentOrd.toLong(),
                if (row.linked) 1L else 0L,
                row.intentId,
                row.clientModifiedAt,
                row.modifiedAt,
                if (row.untilLearned) 1L else 0L,
            )
        }
        if (cursor == null) queries.clearCardLinkCursor() else queries.setCardLinkCursor(cursor)
        val remote = queries.selectSyncCardLinks { prerequisiteGuid, prerequisiteOrd, dependentGuid, dependentOrd,
                _, intentId, clientModifiedAt, _, _ ->
            cardLink(prerequisiteGuid, prerequisiteOrd, dependentGuid, dependentOrd) to
                (intentId to (rfc3339ToEpochMillis(clientModifiedAt) ?: 0L))
        }.executeAsList().toMap()
        intents().forEach { local ->
            val (remoteIntent, remoteMillis) = remote[local.link] ?: (null to 0L)
            val shown = remoteIntent == local.intentId || remoteMillis > local.clientModifiedAtMillis ||
                (remoteIntent != null && remoteMillis == local.clientModifiedAtMillis && remoteIntent > local.intentId)
            when {
                shown -> queries.deleteLocalCardLinkIntent(local.intentId)
                local.uploaded -> queries.retryLocalCardLink(local.intentId)
            }
        }
    }

    /** KelmaSync's rows and cursor go with the account; [includeIntents] also forgets this device's changes. */
    fun clear(includeIntents: Boolean) {
        queries.clearSyncCardLinks()
        queries.clearCardLinkCursor()
        if (includeIntents) queries.clearLocalCardLinkIntents()
    }

    private fun latestTimes(): Map<CardLink, Long> = buildMap {
        queries.selectSyncCardLinks { prerequisiteGuid, prerequisiteOrd, dependentGuid, dependentOrd,
                _, _, clientModifiedAt, _, _ ->
            cardLink(prerequisiteGuid, prerequisiteOrd, dependentGuid, dependentOrd) to
                (rfc3339ToEpochMillis(clientModifiedAt) ?: Long.MIN_VALUE)
        }.executeAsList().forEach { (link, millis) -> put(link, millis) }
        intents().forEach { put(it.link, maxOf(get(it.link) ?: Long.MIN_VALUE, it.clientModifiedAtMillis)) }
    }

    private fun intents(): List<LocalCardLinkIntent> =
        queries.selectLocalCardLinkIntents { prerequisiteGuid, prerequisiteOrd, dependentGuid, dependentOrd,
                linked, intentId, modifiedAt, uploadState, untilLearned ->
            LocalCardLinkIntent(
                cardLink(prerequisiteGuid, prerequisiteOrd, dependentGuid, dependentOrd, untilLearned),
                linked == 1L,
                intentId,
                modifiedAt,
                uploadState == "uploaded",
            )
        }.executeAsList()
}

internal const val MaximumPrerequisitesPerCard = 100

/** Links as a graph that grows one link at a time, refusing what KelmaSync refuses. */
internal class CardLinkGraph(links: Collection<CardLink>) {
    private val dependents = mutableMapOf<CardKey, MutableSet<CardKey>>()
    private val prerequisiteCounts = mutableMapOf<CardKey, Int>()

    init {
        links.forEach(::add)
    }

    /** Why [link] can't join: a self link, a loop, or a card past [MaximumPrerequisitesPerCard]; null if it can. */
    fun refusal(link: CardLink): String? = when {
        link.prerequisite == link.dependent -> "A card can't be its own prerequisite"
        link.dependent in dependents[link.prerequisite].orEmpty() -> null
        reaches(link.dependent, link.prerequisite) ->
            "This link would make a loop: the cards already build on each other"
        (prerequisiteCounts[link.dependent] ?: 0) >= MaximumPrerequisitesPerCard ->
            "A card can have at most $MaximumPrerequisitesPerCard prerequisites"
        else -> null
    }

    /** Adds [link] without checking it; returns whether it was new. */
    fun add(link: CardLink): Boolean {
        val added = dependents.getOrPut(link.prerequisite) { mutableSetOf() }.add(link.dependent)
        if (added) prerequisiteCounts[link.dependent] = (prerequisiteCounts[link.dependent] ?: 0) + 1
        return added
    }

    /** Whether [target] can be reached from [start] by following links from prerequisite to dependent. */
    private fun reaches(start: CardKey, target: CardKey): Boolean {
        val seen = mutableSetOf(start)
        val pending = mutableListOf(start)
        while (pending.isNotEmpty()) {
            val card = pending.removeAt(pending.lastIndex)
            if (card == target) return true
            dependents[card].orEmpty().forEach { if (seen.add(it)) pending.add(it) }
        }
        return false
    }
}

data class PendingCardLinkUpload(
    val link: CardLink,
    val linked: Boolean,
    val intentId: String,
    val clientModifiedAtMillis: Long,
) {
    val body: CardLinkPushBody
        get() = CardLinkPushBody(
            prerequisiteNoteGuid = link.prerequisite.noteGuid,
            prerequisiteOrd = link.prerequisite.ord,
            dependentNoteGuid = link.dependent.noteGuid,
            dependentOrd = link.dependent.ord,
            linked = linked,
            untilLearned = link.untilLearned,
            intentId = intentId,
            clientModifiedAt = epochMillisToRfc3339(clientModifiedAtMillis),
        )
}

private data class LocalCardLinkIntent(
    val link: CardLink,
    val linked: Boolean,
    val intentId: String,
    val clientModifiedAtMillis: Long,
    val uploaded: Boolean,
)

private val CardLink.pair: Pair<CardKey, CardKey> get() = prerequisite to dependent

private fun cardLink(
    prerequisiteGuid: String,
    prerequisiteOrd: Long,
    dependentGuid: String,
    dependentOrd: Long,
    untilLearned: Long = 0L,
) = CardLink(
    CardKey(prerequisiteGuid, prerequisiteOrd.toInt()),
    CardKey(dependentGuid, dependentOrd.toInt()),
    untilLearned == 1L,
)

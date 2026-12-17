package tech.kelma.app

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import tech.kelma.db.KelmaDatabase

class PersistentCollectionStore(
    private val database: KelmaDatabase,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val scheduler: SchedulingEngine = FsrsScheduler,
    credentialVault: CredentialVault = InMemoryCredentialVault(),
    private val mediaCache: MediaCache = NoOpMediaCache,
) {
    private val queries = database.kelmaQueries
    private val syncTokens = SyncTokenVault(credentialVault)
    private val studyDayPolicies = StudyDayPolicyPersistence(database, json)
    private val localDeckOperations = LocalDeckOperations(database)
    private val localNoteActions = LocalNoteActions(database, json, ::loadCollection, ::loadLocalContent)
    private val scheduleProjection = LocalScheduleProjection(queries, json, scheduler)
    private val collectionWriter = DownloadedCollectionWriter(queries, json, scheduleProjection::rebuild)
    private val mediaAttachments = MediaAttachmentPersistence(queries, json, mediaCache)
    private val collectionImports = CollectionImportPersistence(
        database,
        json,
        scheduler,
        scheduleProjection::rebuild,
        mediaAttachments,
    )
    private val deckPresets = DeckPresetPersistence(database, json, scheduleProjection::rebuild)
    private val schedulerProfiles = SchedulerProfilePersistence(database, json, scheduleProjection::rebuild)
    private val schedulerOptimizer = SchedulerOptimizerPersistence(database, json, schedulerProfiles)
    private val plugins = PluginPersistence(database, json)
    private val pluginRendererAssignments = PluginRendererAssignmentPersistence(database)
    private val browseIndex = BrowseIndexPersistence(database)
    internal val assistantChats = AssistantChatPersistence(database)
    private val syncOutbox = SyncOutboxPersistence(
        database,
        json,
        localDeckOperations,
        // Upload planning and outbox reconciliation only read content/scheduling metadata, never the
        // review history, so skip loading the revlog on these twice-per-cycle hot paths.
        { loadDownloadedCollection(queries, json, includeReviews = false) },
        ::loadLocalContent,
        mediaAttachments::loadDownloadedBytes,
    )
    private val stringList = ListSerializer(String.serializer())

    /** Batch note creation for any note type, card moves, and note-type edits. */
    internal val contentEditor = CollectionContentEditor(database, json, ::loadCollection, ::loadLocalContent)
    /** Onboarding steps, tips seen and other values shared by the account's clients (AccountPreferences.kt). */
    internal val preferences = AccountPreferencesStore(database)
    internal val words = tech.kelma.app.words.WordStore(database)
    private val wordsVersionFlow = kotlinx.coroutines.flow.MutableStateFlow(0L)

    /** Bumped whenever the learner's words change here or arrive from KelmaSync (the Words view reloads). */
    internal val wordsVersion: kotlinx.coroutines.flow.StateFlow<Long> = wordsVersionFlow

    internal fun wordsChanged() {
        wordsVersionFlow.value += 1
    }
    private val cardLinks = CardLinkPersistence(queries)

    fun load(
        nowMillis: Long = currentEpochMillis(),
        recoverOptimizerJobs: Boolean = false,
    ): StoredAppState {
        mediaAttachments.repairCache()
        database.transaction {
            queries.clearBrowseQueryTerms()
            queries.backfillLocalReviewPortableIdentities()
            scheduleProjection.rebuild()
            schedulerProfiles.startUnreviewedCollectionOnFsrs7(nowMillis)
        }
        return StoredAppState(
            auth = loadAuth(),
            collection = loadCollection(),
            localContent = loadLocalContent(),
            localReviews = loadLocalReviews(nowMillis),
            schedulerProfile = schedulerProfiles.load(),
            studyDayPolicy = studyDayPolicies.load(),
            schedulerOptimizer = schedulerOptimizer.load(
                recoverInterrupted = recoverOptimizerJobs,
                nowMillis = nowMillis,
            ),
        )
    }

    internal fun appendSyncLog(progress: SyncProgress, nowMillis: Long = currentEpochMillis()): List<SyncLogEntry> {
        val safeMessage = sanitizeSyncLogMessage(progress.message)
        database.transaction {
            if (progress.replaceLatest) {
                queries.updateLatestSyncLogEntry(
                    occurredAt = nowMillis,
                    level = progress.level.name,
                    message = safeMessage,
                    phase = progress.phase,
                )
            } else {
                queries.insertSyncLogEntry(nowMillis, progress.level.name, progress.phase, safeMessage)
                queries.pruneSyncLogEntries(500)
            }
        }
        return loadSyncLog()
    }

    internal fun loadSyncLog(limit: Long = 500): List<SyncLogEntry> =
        queries.selectSyncLogEntries(limit) { id, occurredAt, level, phase, message ->
            SyncLogEntry(id, occurredAt, SyncLogLevel.valueOf(level), phase, sanitizeSyncLogMessage(message))
        }.executeAsList()

    internal fun clearSyncLog() {
        queries.clearSyncLogEntries()
    }

    internal suspend fun prepareBrowseIndex(collection: SyncedCollection) {
        browseIndex.prepare(collection)
    }

    internal suspend fun loadBrowsePage(
        collection: SyncedCollection,
        request: BrowsePageRequest,
        rebuildIfDirty: Boolean = true,
    ): BrowsePage = browseIndex.loadPage(collection, request, rebuildIfDirty)

    fun saveSignedInState(
        auth: StoredSyncAuth,
        collection: SyncedCollection,
        nowMillis: Long = currentEpochMillis(),
    ): LocalReviewSnapshot {
        val existing = queries.selectAuth().executeAsOneOrNull()
        // The sign-in this one replaces when it was for another server or client; its token goes too.
        val replaced = existing?.takeIf {
            syncTokenVaultKey(it.endpoint, it.client_id) != syncTokenVaultKey(auth.endpoint, auth.clientId)
        }
        val previousToken = if (existing != null && replaced == null) {
            syncTokens.read(auth.endpoint, auth.clientId)
        } else {
            null
        }
        if (replaced != null) mediaAttachments.clearCache()
        mediaAttachments.cache(collection)
        syncTokens.write(auth.endpoint, auth.clientId, auth.token)
        try {
            database.transaction {
                val existingAccount = existing?.let { it.endpoint to it.username }
                if (existingAccount != null && existingAccount != (auth.endpoint to auth.username)) {
                    words.clear()
                    queries.clearLocalSchedules()
                    queries.clearLocalCardFlags()
                    queries.clearLocalCardFlagIntents()
                    cardLinks.clear(includeIntents = true)
                    queries.clearLocalCardBuries()
                    queries.clearLocalNoteBuries()
                    queries.clearLocalCardDueOverrides()
                    queries.clearLocalCardResets()
                    queries.clearLocalReviewEvents()
                    queries.clearLocalReviewRetractionOutbox()
                    queries.clearLocalCards()
                    queries.clearLocalNotes()
                    queries.clearLocalNotetypes()
                    queries.clearLocalNotetypeDeletions()
                    queries.clearLocalDecks()
                    queries.clearLocalDeckOptions()
                    queries.clearLocalMedia()
                    deckPresets.clear()
                    queries.clearLocalDeckOverrides()
                    queries.clearLocalNoteOverrides()
                    queries.clearLocalNoteSync()
                    queries.clearLocalNoteMarks()
                    queries.clearLocalDeckSync()
                    schedulerProfiles.clearAccount()
                    studyDayPolicies.clearAccount()
                    schedulerOptimizer.clear()
                    pluginRendererAssignments.clear()
                    queries.clearCollapsedDeckGroups()
                }
                queries.upsertAuth(auth.clientId, auth.endpoint, auth.username)
                collectionWriter.replace(collection, syncOutbox::reconcileUploadedRows)
                queries.pruneLocalCardDueOverrides()
                queries.pruneLocalNoteBuries()
            }
        } catch (failure: Throwable) {
            try {
                if (previousToken != null) {
                    syncTokens.write(auth.endpoint, auth.clientId, previousToken)
                } else {
                    syncTokens.delete(auth.endpoint, auth.clientId)
                }
            } catch (restoreFailure: Throwable) {
                failure.addSuppressed(restoreFailure)
            }
            throw failure
        }
        mediaAttachments.clearSyncStaging(collection)
        replaced?.let { syncTokens.delete(it.endpoint, it.client_id) }
        return loadLocalReviews(nowMillis)
    }

    fun replaceCollection(
        collection: SyncedCollection,
        nowMillis: Long = currentEpochMillis(),
        mediaFilenamesToCache: Set<String>? = null,
        preserveDownloadedMedia: Boolean = false,
    ): LocalReviewSnapshot {
        mediaAttachments.cache(collection, mediaFilenamesToCache)
        database.transaction {
            collectionWriter.replace(
                collection,
                syncOutbox::reconcileUploadedRows,
                preserveMedia = preserveDownloadedMedia,
            )
            queries.pruneLocalCardDueOverrides()
            queries.pruneLocalNoteBuries()
        }
        mediaAttachments.clearSyncStaging(collection, mediaFilenamesToCache)
        return loadLocalReviews(nowMillis)
    }

    internal fun replaceCollectionIncrementally(
        previous: SyncedCollection,
        collection: SyncedCollection,
        nowMillis: Long = currentEpochMillis(),
        mediaFilenamesToCache: Set<String>? = null,
    ): LocalReviewSnapshot {
        mediaAttachments.cache(collection, mediaFilenamesToCache)
        database.transaction {
            collectionWriter.replaceIncrementally(previous, collection, syncOutbox::reconcileUploadedRows)
            queries.pruneLocalCardDueOverrides()
            queries.pruneLocalNoteBuries()
        }
        mediaAttachments.clearSyncStaging(collection, mediaFilenamesToCache)
        return loadLocalReviews(nowMillis)
    }

    internal fun advanceSyncCursor(
        serverTime: String?,
        capabilities: Set<String>,
        nowMillis: Long = currentEpochMillis(),
    ): LocalReviewSnapshot {
        database.transaction {
            queries.upsertSyncState(serverTime, json.encodeToString(stringList, capabilities.sorted()))
            if (syncOutbox.hasUploadedRows()) {
                syncOutbox.reconcileUploadedRows()
                scheduleProjection.rebuild()
            }
        }
        return loadLocalReviews(nowMillis)
    }

    fun saveDeckOptions(
        deckName: String,
        options: DeckOptions,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot {
        val normalizedName = normalizeDeckName(deckName)
        val validated = options.validated()
        deckPresets.saveDeckOptions(normalizedName, validated, nowMillis)
        return loadLocalContent()
    }

    /** A new preset, which [deckName] (when given) uses. */
    fun createDeckOptionsPreset(
        deckName: String?,
        name: String,
        options: DeckOptions,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot = deckPresets.create(deckName?.let(::normalizeDeckName), name, options, nowMillis)

    fun cloneDeckOptionsPreset(
        deckName: String?,
        sourcePresetId: String,
        name: String,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot = deckPresets.clone(deckName?.let(::normalizeDeckName), sourcePresetId, name, nowMillis)

    fun updateDeckOptionsPreset(
        presetId: String,
        options: DeckOptions,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot {
        deckPresets.update(presetId, options.validated(), nowMillis)
        return loadLocalContent()
    }

    fun assignDeckOptionsPreset(
        deckName: String,
        presetId: String?,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot = deckPresets.assign(normalizeDeckName(deckName), presetId, nowMillis)

    fun renameDeckOptionsPreset(
        presetId: String,
        name: String,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot = deckPresets.rename(presetId, name, nowMillis)

    fun deleteDeckOptionsPreset(
        presetId: String,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot = deckPresets.delete(presetId, nowMillis)

    fun saveMediaAttachment(
        requestedFilename: String,
        mimeType: String,
        bytes: ByteArray,
        nowMillis: Long = currentEpochMillis(),
    ): SavedMediaAttachment = mediaAttachments.save(requestedFilename, mimeType, bytes, nowMillis)

    /** Withdraws a not-yet-uploaded local attachment (see [MediaAttachmentPersistence.withdrawPending]). */
    fun withdrawPendingMedia(filename: String): LocalContentSnapshot? =
        if (mediaAttachments.withdrawPending(filename)) loadLocalContent() else null

    fun queueMissingRemoteMedia(
        filenames: Set<String>,
        nowMillis: Long = currentEpochMillis(),
    ): Int = mediaAttachments.queueRemoteRepairs(filenames, nowMillis)

    fun loadLocalReviewExports(): List<ImmutableReviewExport> {
        val retracted = queries.selectLocalReviewRetractions { reviewId, _, _, _ -> reviewId }
            .executeAsList().toSet()
        return queries.selectAllLocalReviewEvents {
                _, _, noteGuid, cardOrdinal, _, rating, reviewedAt, _, duration, _, _, _, reviewId, _, _ ->
            ImmutableReviewExport(
                reviewId = reviewId.takeIf { it > 0L } ?: reviewedAt,
                noteGuid = noteGuid,
                cardOrdinal = cardOrdinal.toInt(),
                rating = Rating.entries.first { it.name == rating },
                durationMillis = duration,
            )
        }.executeAsList().filterNot { it.reviewId in retracted }
    }

    fun importCollection(
        plan: CollectionImportPlan,
        nowMillis: Long = currentEpochMillis(),
    ): CollectionImportResult {
        val result = collectionImports.import(plan, nowMillis)
        plan.reviews.maxOfOrNull(ImportedReview::reviewId)?.let(schedulerOptimizer::markHistoryChanged)
        return result
    }

    fun createLocalDeck(name: String, nowMillis: Long = currentEpochMillis()): LocalContentSnapshot {
        localDeckOperations.create(name, nowMillis)
        return loadLocalContent()
    }

    fun renameLocalDeck(
        oldName: String,
        newName: String,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot {
        database.transaction {
            localDeckOperations.rename(oldName, newName, nowMillis)
            pluginRendererAssignments.renameDeck(oldName, newName)
        }
        return loadLocalContent()
    }

    fun deleteLocalDeck(
        name: String,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot {
        database.transaction {
            localDeckOperations.delete(name, nowMillis)
            pluginRendererAssignments.deleteDeck(name)
        }
        return loadLocalContent()
    }

    fun addLocalNote(
        draft: AddNoteDraft,
        nowMillis: Long = currentEpochMillis(),
        noteGuid: String = "local-${randomUuidString()}",
    ): AddedLocalNote {
        val deckName = draft.deckName.trim()
        val front = draft.front.trim()
        val back = draft.back.trim()
        require(deckName.isNotEmpty()) { "Choose or enter a deck" }
        require(front.isNotEmpty()) { "Front cannot be empty" }
        require(back.isNotEmpty()) { "Back cannot be empty" }
        val ords = draft.cardOrds.ifEmpty { listOf(0) }.distinct()
        val tags = draft.tags.map(String::trim).filter(String::isNotEmpty).distinct()
        database.transaction {
            deckHierarchyNames(deckName).forEach { queries.insertLocalDeck(it, nowMillis) }
            queries.insertLocalNote(
                noteGuid,
                draft.notetypeId,
                json.encodeToString(stringList, listOf(front, back)),
                json.encodeToString(stringList, tags),
                nowMillis,
            )
            ords.forEach { ord ->
                queries.insertLocalCard(localCardId(noteGuid, ord), noteGuid, deckName, ord.toLong(), nowMillis)
            }
            queries.upsertLocalNoteSync(noteGuid, "upsert", "", nowMillis)
            queries.markBrowseIndexDirty()
        }
        return AddedLocalNote(localCardId(noteGuid, ords.first()), noteGuid, loadLocalContent())
    }

    /** Updates a locally authored note's fields, tags, and deck in place, preserving its schedules. */
    fun updateLocalNote(
        noteGuid: String,
        draft: AddNoteDraft,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot {
        val deckName = draft.deckName.trim()
        require(deckName.isNotEmpty()) { "Choose or enter a deck" }
        require(draft.front.isNotBlank()) { "Front cannot be empty" }
        require(draft.back.isNotBlank()) { "Back cannot be empty" }
        val tags = draft.tags.map(String::trim).filter(String::isNotEmpty).distinct()
        database.transaction {
            deckHierarchyNames(deckName).forEach { queries.insertLocalDeck(it, nowMillis) }
            queries.updateLocalNote(
                fieldsJson = json.encodeToString(stringList, listOf(draft.front.trim(), draft.back.trim())),
                tagsJson = json.encodeToString(stringList, tags),
                guid = noteGuid,
            )
            queries.updateLocalCardDeck(deckName = deckName, guid = noteGuid)
            queries.upsertLocalNoteSync(noteGuid, "upsert", "", nowMillis)
            queries.markBrowseIndexDirty()
        }
        return loadLocalContent()
    }

    /** Updates ordered fields and tags, overlaying downloaded rows so edits survive subsequent pulls. */
    fun updateNoteFields(
        noteGuid: String, fields: List<String>, tags: List<String>, nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot {
        contentEditor.updateNotes(listOf(NoteFieldsUpdate(noteGuid, fields, tags)), nowMillis)
        return loadLocalContent()
    }

    fun setNoteMarked(
        noteGuid: String,
        marked: Boolean,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot = localNoteActions.setMarked(noteGuid, marked, nowMillis)

    fun createNoteCopy(
        noteGuid: String,
        nowMillis: Long = currentEpochMillis(),
        copyGuid: String = "local-${randomUuidString()}",
    ): AddedLocalNote = localNoteActions.createCopy(noteGuid, nowMillis, copyGuid)

    fun deleteLocalNote(
        noteGuid: String,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot = localNoteActions.delete(noteGuid, nowMillis)

    fun setCardFlag(
        cardId: Long,
        flag: Int,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot {
        setCardFlags(mapOf(cardId to flag), nowMillis)
        return loadLocalContent()
    }

    /** Sets several cards' flags in one transaction through the stable-intent flag outbox. */
    internal fun setCardFlags(flags: Map<Long, Int>, nowMillis: Long = currentEpochMillis()) {
        require(flags.values.all { it in 0..7 }) { "Card flag must be between 0 and 7" }
        val downloaded = loadCollection().cards
        val local = loadLocalContent().cards
        val cards = flags.mapKeys { (cardId, _) ->
            downloaded[cardId] ?: local[cardId] ?: error("Card $cardId no longer exists")
        }
        database.transaction {
            cards.forEach { (card, flag) ->
                val remoteTime = card.flag?.clientModifiedAt?.let(::rfc3339ToEpochMillis) ?: Long.MIN_VALUE
                val localTime = queries.selectLocalCardFlagTime(card.noteGuid, card.ord.toLong())
                    .executeAsOneOrNull() ?: Long.MIN_VALUE
                val intentTime = maxOf(nowMillis, maxOf(localTime, remoteTime) + 1L)
                queries.upsertLocalCardFlagIntent(
                    card.noteGuid,
                    card.ord.toLong(),
                    card.cardId,
                    flag.toLong(),
                    randomUuidString(),
                    intentTime,
                )
                if (flag == 0) queries.deleteLocalCardFlag(card.cardId)
                else queries.upsertLocalCardFlag(card.cardId, flag.toLong())
            }
        }
    }

    /** Links or unlinks cards as prerequisites (ReviewFrontier.kt); refuses loops and over-limit links. */
    internal fun setCardLinks(
        links: Collection<CardLink>,
        linked: Boolean,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot {
        database.transaction { cardLinks.change(links, linked, nowMillis) }
        return loadLocalContent()
    }

    /** Stores the link rows a pull brought, with their cursor, and retires the link intents KelmaSync shows. */
    internal fun applyPulledCardLinks(report: PullReport) {
        database.transaction { cardLinks.applyPulled(report.cardLinks, report.collection.cardLinksCursor) }
    }

    fun buryCard(
        cardId: Long,
        nowMillis: Long = currentEpochMillis(),
    ): LocalReviewSnapshot = buryCards(listOf(cardId), nowMillis)

    /** Buries cards until the next study day (device-local, like Bury Card in the reviewer). */
    internal fun buryCards(cardIds: Collection<Long>, nowMillis: Long = currentEpochMillis()): LocalReviewSnapshot {
        val studyDay = studyDayAt(nowMillis, studyDayPolicies.load())
        database.transaction { cardIds.forEach { queries.upsertLocalCardBury(it, studyDay) } }
        return loadLocalReviews(nowMillis)
    }

    internal fun deleteNotes(noteGuids: List<String>, nowMillis: Long = currentEpochMillis()): LocalContentSnapshot =
        localNoteActions.deleteAll(noteGuids, nowMillis)

    internal fun unburyCards(cardIds: Collection<Long>, nowMillis: Long = currentEpochMillis()): LocalReviewSnapshot {
        database.transaction { cardIds.forEach(queries::deleteLocalCardBury) }
        return loadLocalReviews(nowMillis)
    }

    fun buryNote(
        noteGuid: String,
        nowMillis: Long = currentEpochMillis(),
    ): LocalReviewSnapshot = localNoteActions.bury(noteGuid, nowMillis, studyDayPolicies.load())

    fun setCardDueDate(
        cardId: Long,
        dueAtMillis: Long,
        nowMillis: Long = currentEpochMillis(),
    ): LocalReviewSnapshot {
        require(dueAtMillis % MillisPerDay == 0L) { "Due date must begin at a UTC day boundary" }
        val card = loadCollection().cards[cardId] ?: loadLocalContent().cards[cardId]
            ?: error("Card $cardId no longer exists")
        queries.upsertLocalCardDueOverride(
            noteGuid = card.noteGuid,
            cardOrd = card.ord.toLong(),
            cardId = card.cardId,
            dueAtMillis = dueAtMillis,
            clientModifiedAt = nowMillis,
        )
        return loadLocalReviews(nowMillis)
    }

    fun resetCard(
        cardId: Long,
        nowMillis: Long = currentEpochMillis(),
    ): LocalReviewSnapshot {
        val card = loadCollection().cards[cardId] ?: loadLocalContent().cards[cardId]
            ?: error("Card $cardId no longer exists")
        database.transaction {
            queries.upsertLocalCardDueOverride(
                noteGuid = card.noteGuid,
                cardOrd = card.ord.toLong(),
                cardId = card.cardId,
                dueAtMillis = 0L,
                clientModifiedAt = nowMillis,
            )
            val resetThrough = maxOf(
                nowMillis,
                queries.selectMaximumLocalReviewId().executeAsOne().max ?: 0L,
                queries.selectMaximumServerReviewId().executeAsOne().max ?: 0L,
                queries.selectMaximumLocalCardResetReviewId().executeAsOne().max ?: 0L,
                queries.selectMaximumSyncCardResetReviewId().executeAsOne().max ?: 0L,
            )
            queries.upsertLocalCardReset(
                card.noteGuid,
                card.ord.toLong(),
                card.cardId,
                resetThrough,
                nowMillis,
            )
            scheduleProjection.rebuild()
        }
        return loadLocalReviews(nowMillis)
    }

    fun setCardsStudyState(
        cards: List<SyncCard>,
        state: CardStudyState,
        nowMillis: Long = currentEpochMillis(),
    ): LocalContentSnapshot {
        require(cards.isNotEmpty()) { "At least one card is required" }
        database.transaction {
            cards.distinctBy { cardStudyKey(it.noteGuid, it.ord) }.forEach { card ->
                queries.upsertLocalCardStudyState(
                    noteGuid = card.noteGuid,
                    cardOrd = card.ord.toLong(),
                    cardId = card.cardId,
                    studyState = state.name.lowercase(),
                    clientModifiedAt = nowMillis,
                )
            }
            queries.markBrowseIndexDirty()
        }
        return loadLocalContent()
    }

    fun recordReview(
        card: SyncCard,
        rating: Rating,
        reviewedAtMillis: Long = currentEpochMillis(),
        durationMillis: Long = 0,
    ): LocalReviewChange = recordReviewInternal(card, rating, reviewedAtMillis, durationMillis, null, null)

    internal fun recordReviewIncrementally(
        card: SyncCard,
        rating: Rating,
        currentSnapshot: LocalReviewSnapshot,
        options: DeckOptions,
        reviewedAtMillis: Long = currentEpochMillis(),
        durationMillis: Long = 0,
    ): LocalReviewChange = recordReviewInternal(
        card,
        rating,
        reviewedAtMillis,
        durationMillis,
        currentSnapshot,
        options.validated(),
    )

    private fun recordReviewInternal(
        card: SyncCard,
        rating: Rating,
        reviewedAtMillis: Long,
        durationMillis: Long,
        currentSnapshot: LocalReviewSnapshot?,
        optionsOverride: DeckOptions?,
    ): LocalReviewChange {
        lateinit var delta: RecordedReviewDelta
        database.transaction {
            val localDueDate = queries.selectLocalCardDueOverride(
                noteGuid = card.noteGuid,
                cardOrd = card.ord.toLong(),
            ) { _, _, _, dueAtMillis, _, _ -> dueAtMillis }.executeAsOneOrNull()
            val clearedDueDateOverride = (localDueDate ?: card.dueDateOverrideMillis) > 0L
            if (clearedDueDateOverride) {
                queries.upsertLocalCardDueOverride(
                    noteGuid = card.noteGuid,
                    cardOrd = card.ord.toLong(),
                    cardId = card.cardId,
                    dueAtMillis = 0L,
                    clientModifiedAt = reviewedAtMillis,
                )
            }
            val options = optionsOverride
                ?: queries.selectLocalDeckOptionsForDeck(card.deckName).executeAsOneOrNull()
                    ?.let { json.decodeFromString<DeckOptions>(it).validated() }
                ?: schedulerProfiles.activeOptions()
            val before = loadLocalSchedule(queries, card.cardId)
            val wasNew = before == null
            val policy = studyDayPolicies.load()
            val studyDay = studyDayAt(reviewedAtMillis, policy)
            val quotaSnapshot = currentSnapshot
                ?.takeIf { it.studyDay == studyDay }
                ?: loadLocalReviewSnapshot(queries, reviewedAtMillis, policy)
            val reviewCardKey = reviewLimitCardKey(card.noteGuid, card.ord, card.cardId)
            val consumedReviewLimit = before?.phase == ReviewPhase.Review &&
                reviewCardKey !in quotaSnapshot.reviewLimitConsumedCardKeysToday
            val boundedDuration = durationMillis.coerceIn(0, options.maximumAnswerSeconds * 1_000L)
            val lastReviewId = queries.selectMaximumReviewMutationId { value -> value ?: 0L }
                .executeAsOne()
            val reviewId = maxOf(reviewedAtMillis, lastReviewId + 1L)
            val schedule = scheduler.review(
                card.copy(scheduling = JsonObject(emptyMap())),
                before,
                rating,
                reviewedAtMillis,
                null,
                options,
            ).alignedToStudyDay(policy).copy(lastRating = rating)
            upsertLocalSchedule(queries, schedule)
            queries.insertLocalReviewEvent(
                card.cardId,
                card.noteGuid,
                card.ord.toLong(),
                card.deckName,
                rating.name,
                reviewedAtMillis,
                studyDay,
                boundedDuration,
                before?.let { json.encodeToString(it) },
                json.encodeToString(schedule),
                if (wasNew) 1L else 0L,
                if (consumedReviewLimit) 1L else 0L,
                reviewId,
            )
            schedulerOptimizer.markHistoryChanged(reviewId)
            val isLocalCard = queries.countLocalCardById(card.cardId).executeAsOne() > 0L
            delta = RecordedReviewDelta(
                schedule = schedule,
                noteGuid = card.noteGuid,
                cardOrd = card.ord,
                deckName = card.deckName,
                reviewedAtMillis = reviewedAtMillis,
                wasNew = wasNew,
                consumedReviewLimit = consumedReviewLimit,
                clearedDueDateOverride = clearedDueDateOverride,
                pendingDownloadedCardId = card.cardId.takeUnless { isLocalCard },
                durationMillis = boundedDuration,
            )
        }
        val policy = studyDayPolicies.load()
        val snapshot = currentSnapshot
            ?.takeIf { it.studyDay == studyDayAt(reviewedAtMillis, policy) }
            ?.applying(delta, policy)
            ?: loadLocalReviews(reviewedAtMillis)
        return LocalReviewChange(delta.schedule, snapshot)
    }

    fun undoLastReview(
        deckName: String,
        nowMillis: Long = currentEpochMillis(),
    ): UndoneReview? {
        var undoneCardId: Long? = null
        database.transaction {
            val pending = queries.selectLatestLocalReviewEvent(deckName) { eventId, cardId, _ ->
                eventId to cardId
            }.executeAsOneOrNull()
            if (pending != null) {
                queries.deleteLocalReviewEvent(pending.first)
                undoneCardId = pending.second
            } else {
                if (!reviewRetractionSyncEnabled(queries)) return@transaction
                val rawDeckName = queries.selectLocalDeckOverrides { source, replacement -> source to replacement }
                    .executeAsList()
                    .filter { (_, replacement) -> replacement != null && deckName.isDeckOrDescendantOf(replacement) }
                    .maxByOrNull { (_, replacement) -> replacement.orEmpty().length }
                    ?.let { (source, replacement) -> source + deckName.substring(replacement.orEmpty().length) }
                    ?: deckName
                val confirmed = queries.selectLatestSyncReviewForRetraction(rawDeckName) { reviewId, cardId ->
                    reviewId to cardId
                }.executeAsOneOrNull() ?: return@transaction
                queries.insertLocalReviewRetraction(confirmed.first, randomUuidString(), nowMillis)
                undoneCardId = confirmed.second
            }
            schedulerOptimizer.markHistoryChanged(nowMillis)
            scheduleProjection.rebuild()
        }
        return undoneCardId?.let { cardId ->
            UndoneReview(cardId, loadLocalReviews(nowMillis))
        }
    }

    fun signOutPreservingCollection() {
        val signedIn = queries.selectAuth().executeAsOneOrNull()
        database.transaction { queries.clearAuth() }
        signedIn?.let { syncTokens.delete(it.endpoint, it.client_id) }
    }

    /**
     * Forgets this account's sync token, for example after its server rejected it. Only this server's
     * vault entry goes; the account, its collection and unsynced work stay for the next sign-in.
     */
    fun forgetSyncToken() {
        queries.selectAuth().executeAsOneOrNull()?.let { syncTokens.delete(it.endpoint, it.client_id) }
    }

    /** Clears only server-downloaded state so the next sync starts from an empty cursor. */
    fun resetDownloadedCollectionForRedownload(
        nowMillis: Long = currentEpochMillis(),
    ): StoredAppState {
        database.transaction {
            collectionWriter.clear()
            queries.clearLocalSchedules()
            words.clearDownloaded()
        }
        mediaAttachments.clearCache()
        return load(nowMillis)
    }

    fun clearAll() {
        forgetSyncToken()
        database.transaction {
            queries.clearAuth()
            words.clear()
            collectionWriter.clear()
            queries.clearLocalSchedules()
            queries.clearLocalCardFlags()
            queries.clearLocalCardFlagIntents()
            cardLinks.clear(includeIntents = true)
            queries.clearLocalCardBuries()
            queries.clearLocalNoteBuries()
            queries.clearLocalCardDueOverrides()
            queries.clearLocalCardResets()
            queries.clearLocalCardStudyStates()
            queries.clearLocalReviewEvents()
            queries.clearLocalReviewRetractionOutbox()
            queries.clearLocalCards()
            queries.clearLocalNotes()
            queries.clearLocalNotetypes()
            queries.clearLocalDecks()
            queries.clearLocalDeckOptions()
            queries.clearLocalMedia()
            deckPresets.clear()
            queries.clearLocalDeckOverrides()
            queries.clearLocalNoteOverrides()
            queries.clearLocalNoteSync()
            queries.clearLocalNoteMarks()
            queries.clearLocalDeckSync()
            queries.clearLocalCardMoves()
            queries.clearLocalNotetypeEdits()
            queries.clearLocalNotetypeDeletions()
            schedulerProfiles.clearAccount()
            studyDayPolicies.clearAccount()
            schedulerOptimizer.clear()
            plugins.clearAll()
            pluginRendererAssignments.clear()
            queries.clearCollapsedDeckGroups()
            queries.clearSyncLogEntries()
            assistantChats.clear()
        }
        mediaAttachments.clearCache()
    }

    private fun loadAuth(): StoredSyncAuth? {
        val signedIn = queries.selectAuth().executeAsOneOrNull() ?: return null
        val token = syncTokens.read(signedIn.endpoint, signedIn.client_id) ?: return null
        return StoredSyncAuth(token, signedIn.client_id, signedIn.endpoint, signedIn.username)
    }

    private fun loadCollection(): SyncedCollection = loadDownloadedCollection(queries, json)

    fun prepareSyncUpload(): SyncUploadPlan = syncOutbox.prepare().copy(
        schedulerProfile = schedulerProfiles.prepare(),
    )

    internal fun loadPluginRendererAssignments(): PluginRendererAssignmentState =
        pluginRendererAssignments.load()

    internal fun setPluginRendererAssignment(
        scope: PluginRendererScope,
        targetId: String,
        rendererId: String?,
    ): PluginRendererAssignmentState = pluginRendererAssignments.set(scope, targetId, rendererId)

    fun applySyncPushResult(result: SyncPushResult) {
        syncOutbox.apply(result)
        schedulerProfiles.applyPush(result)
    }

    fun resolveSyncConflict(
        conflict: SyncUploadConflict,
        keepLocal: Boolean,
        nowMillis: Long = currentEpochMillis(),
    ) {
        if (conflict.kind == SchedulerProfileConflictKind) {
            schedulerProfiles.resolveConflict(keepLocal, nowMillis)
        } else {
            syncOutbox.resolve(conflict, keepLocal, nowMillis)
            database.transaction { scheduleProjection.rebuild() }
        }
    }

    fun loadSyncConflicts(): List<SyncUploadConflict> = buildList {
        addAll(syncOutbox.conflicts())
        val state = schedulerProfiles.load()
        if (state.syncStatus == SchedulerProfileSyncStatus.Conflict) {
            add(
                SyncUploadConflict(
                    kind = SchedulerProfileConflictKind,
                    resourceKey = "account",
                    serverJson = state.cloud?.let(json::encodeToString).orEmpty(),
                ),
            )
        }
    }

    fun loadSchedulerProfile(): SchedulerProfileState = schedulerProfiles.load()

    fun loadStudyDayPolicy(): AccountStudyDayPolicy = studyDayPolicies.load()

    fun observeCloudStudyDayPolicy(
        policy: AccountStudyDayPolicy,
        nowMillis: Long = currentEpochMillis(),
    ): AccountStudyDayPolicy {
        val previous = studyDayPolicies.load()
        lateinit var observed: AccountStudyDayPolicy
        database.transaction {
            observed = studyDayPolicies.observeCloud(policy, nowMillis)
            if (
                previous.timezoneId != observed.timezoneId ||
                previous.dayStartHour != observed.dayStartHour
            ) {
                scheduleProjection.rebuild()
            }
        }
        return observed
    }

    fun observeCloudSchedulerProfile(
        response: SchedulerProfileResponse,
        nowMillis: Long = currentEpochMillis(),
    ): SchedulerProfileState {
        val before = schedulerProfiles.load()
        schedulerProfiles.observeCloud(response, nowMillis)
        val state = schedulerProfiles.load()
        // Switching to or from a server-only model (RWKV) changes which cards take KelmaSync's dates, and a new
        // FSRS-7 switch time re-dates old answers (policy v2). A followed algorithm change has rebuilt already.
        val serverDatesChanged = (state.cloud?.usesServerDates == true) != (before.cloud?.usesServerDates == true)
        val switchChanged = state.local.version == before.local.version && (
            state.fsrs7SwitchedAtMillis != before.fsrs7SwitchedAtMillis ||
                state.fuzzingSinceMillis != before.fuzzingSinceMillis ||
                state.spacedRetriesSinceMillis != before.spacedRetriesSinceMillis
            )
        if (serverDatesChanged || switchChanged) {
            database.transaction { scheduleProjection.rebuild() }
        }
        return state
    }

    fun applyAccountSchedulerProfile(
        settings: SchedulerProfileSettings,
        publishToCloud: Boolean,
        nowMillis: Long = currentEpochMillis(),
        spreadDays: Int = 0,
    ): SchedulerProfileState = schedulerProfiles.applyLocal(settings, publishToCloud, nowMillis, spreadDays)

    /** How switching the account scheduler to [options] would move due dates (read-only). */
    fun previewSchedulerSwitch(
        options: DeckOptions,
        nowMillis: Long = currentEpochMillis(),
    ): SchedulerSwitchPreview = scheduleProjection.previewSwitch(options.validated(), nowMillis)

    fun applyCloudSchedulerProfileLocally(
        nowMillis: Long = currentEpochMillis(),
    ): SchedulerProfileState = schedulerProfiles.applyCloudLocally(nowMillis)

    fun loadSchedulerOptimizer(recoverInterrupted: Boolean = false): SchedulerOptimizerState =
        schedulerOptimizer.load(recoverInterrupted)

    fun prepareSchedulerOptimization(
        timezoneId: String = kotlinx.datetime.TimeZone.currentSystemDefault().id,
        dayStartHour: Int = 4,
        nowMillis: Long = currentEpochMillis(),
    ): SchedulerOptimizerState = schedulerOptimizer.prepare(timezoneId, dayStartHour, nowMillis)

    fun runSchedulerOptimization(jobId: String): SchedulerOptimizerState =
        schedulerOptimizer.run(jobId)

    fun cancelSchedulerOptimization(
        jobId: String,
        nowMillis: Long = currentEpochMillis(),
    ): SchedulerOptimizerState = schedulerOptimizer.requestCancellation(jobId, nowMillis)

    fun interruptSchedulerOptimization(
        jobId: String,
        nowMillis: Long = currentEpochMillis(),
    ): SchedulerOptimizerState = schedulerOptimizer.interrupt(jobId, nowMillis)

    fun discardSchedulerOptimizerCandidate(
        candidateId: String,
        nowMillis: Long = currentEpochMillis(),
    ): SchedulerOptimizerState = schedulerOptimizer.discardCandidate(candidateId, nowMillis)

    fun applySchedulerOptimizerCandidate(
        candidateId: String,
        publishToCloud: Boolean,
        nowMillis: Long = currentEpochMillis(),
    ): Pair<SchedulerOptimizerState, SchedulerProfileState> =
        schedulerOptimizer.applyCandidate(candidateId, publishToCloud, nowMillis)

    fun loadLocalContent(): LocalContentSnapshot = loadLocalContentSnapshot(queries, json)

    /** The collection as the screens show it: downloaded content with this device's additions and edits. */
    internal fun loadDisplayedCollection(): SyncedCollection = loadCollection().withLocalContent(loadLocalContent())

    internal fun loadDownloadedMedia(filename: String): ByteArray? =
        mediaAttachments.loadDownloadedBytes(filename)

    internal fun loadRecentCardReviewHistory(
        card: SyncCard,
        limit: Int = 10,
    ): List<ReviewHistoryInfo> {
        val boundedLimit = limit.coerceIn(1, 20).toLong()
        val history = linkedMapOf<String, ReviewHistoryInfo>()
        queries.selectRecentSyncReviewsForCard(
            noteGuid = card.noteGuid,
            cardOrd = card.ord.toLong(),
            cardId = card.cardId,
            rowLimit = boundedLimit,
        ) { reviewId, ease, interval, takenMillis ->
            val rating = Rating.entries.getOrNull(ease.toInt() - 1) ?: Rating.Good
            ReviewHistoryInfo(
                key = "review:$reviewId",
                reviewedAtMillis = reviewId,
                rating = rating,
                interval = formatStoredReviewInterval(interval.toInt()),
                takenMillis = takenMillis.toInt(),
                pendingSync = false,
            )
        }.executeAsList().forEach { history[it.key] = it }
        queries.selectRecentLocalReviewsForCard(
            noteGuid = card.noteGuid,
            cardOrd = card.ord.toLong(),
            cardId = card.cardId,
            rowLimit = boundedLimit,
        ) { eventId, reviewId, ratingName, reviewedAt, duration, afterJson, _ ->
            val schedule = runCatching { json.decodeFromString<LocalCardSchedule>(afterJson) }.getOrNull()
            ReviewHistoryInfo(
                key = if (reviewId > 0L) "review:$reviewId" else "local:$eventId",
                reviewedAtMillis = reviewedAt,
                rating = Rating.entries.firstOrNull { it.name == ratingName } ?: Rating.Good,
                interval = schedule?.let { formatReviewInterval(it, reviewedAt) } ?: "—",
                takenMillis = duration.toInt(),
                pendingSync = true,
            )
        }.executeAsList().forEach { history[it.key] = it }
        return history.values.sortedByDescending(ReviewHistoryInfo::reviewedAtMillis).take(limit)
    }

    internal fun withLocalReviewRetractionsForExport(collection: SyncedCollection): SyncedCollection {
        val local = queries.selectLocalReviewRetractions { reviewId, intentId, modifiedAt, _ ->
            reviewId to SyncReviewRetraction(
                reviewId,
                intentId,
                epochMillisToRfc3339(modifiedAt),
                "",
            )
        }.executeAsList().toMap()
        return collection.copy(reviewRetractions = collection.reviewRetractions + local)
    }

    internal fun hydrateMediaForExport(collection: SyncedCollection): SyncedCollection = collection.copy(
        media = collection.media.mapValues { (_, file) ->
            if (file.bytes.isNotEmpty() || file.sizeBytes == 0L) {
                file
            } else {
                val bytes = mediaCache.read(file.filename)
                    ?: error("Downloaded media is unavailable: ${file.filename}")
                require(bytes.size.toLong() == file.sizeBytes) {
                    "Downloaded media size changed: ${file.filename}"
                }
                file.copy(bytes = bytes)
            }
        },
    )

    fun loadLocalReviews(nowMillis: Long = currentEpochMillis()): LocalReviewSnapshot =
        loadLocalReviewSnapshot(queries, nowMillis, studyDayPolicies.load())

    fun listInstalledPlugins(): List<InstalledPlugin> = plugins.list()

    internal fun createPluginHost(
        commands: PluginCommandRegistry,
        events: PluginEventRegistry,
        renderers: PluginRendererRegistry,
        runtimeFactory: PluginRuntimeFactory = ::createPlatformPluginRuntime,
        collection: CollectionAccess? = null,
        ui: PluginUi? = null,
    ): PluginHost = PluginHost(
        plugins,
        json,
        commands,
        events,
        renderers,
        runtimeFactory = runtimeFactory,
        collection = collection,
        ui = ui,
    )

    fun installPluginManifest(
        manifest: PluginManifest,
        nowMillis: Long = currentEpochMillis(),
    ): InstalledPlugin = plugins.install(manifest, nowMillis)

    fun setPluginEnabled(
        pluginId: String,
        enabled: Boolean,
        nowMillis: Long = currentEpochMillis(),
    ): List<InstalledPlugin> = plugins.setEnabled(pluginId, enabled, nowMillis)

    fun uninstallPlugin(pluginId: String) = plugins.uninstall(pluginId)

    fun loadCollapsedDeckIds(): Set<String> = queries.selectCollapsedDeckGroups().executeAsList().toSet()

    fun setDeckCollapsed(deckId: String, collapsed: Boolean) {
        if (collapsed) {
            queries.insertCollapsedDeckGroup(deckId)
        } else {
            queries.deleteCollapsedDeckGroup(deckId)
        }
    }

    /**
     * The stats of [deckName] (else all decks), with its review streak; for all decks, each deck's streak too.
     * [open] is the collection as the app holds it (displayed, with this device's content and reviews); passing it
     * spares reading and replaying it again, the larger part of the time.
     */
    fun loadStudyStats(
        nowMillis: Long = currentEpochMillis(),
        deckName: String? = null,
        open: OpenCollection? = null,
    ): StudyStats {
        val local = open?.local ?: loadLocalContent()
        // Only card projections are needed here; loadStudyStatsReviews reads the history separately,
        // so avoid parsing the entire revlog through the full collection load.
        val collection = open?.collection
            ?: loadDownloadedCollection(queries, json, includeReviews = false).withLocalContent(local)
        val policy = studyDayPolicies.load()
        val reviews = open?.reviews ?: loadLocalReviewSnapshot(queries, nowMillis, policy)
        val history = readReviewDayHistory(database, json, collection, local, reviews, policy, nowMillis)
        val deckNames = collection.deckNames.flatMapTo(mutableSetOf(), ::deckHierarchyNames)
        return calculateStudyStats(
            reviews = loadStudyStatsReviews(queries, policy, local.deckOverrides),
            cards = collection.cards.values,
            schedules = reviews.schedules,
            nowMillis = nowMillis,
            dueDateOverrides = reviews.dueDateOverrides,
            studyDayPolicy = policy,
            deckName = deckName,
        ).copy(
            streak = history.streak(deckName?.let(::listOf) ?: deckNames.filterNot { "::" in it }),
            deckStreaks = if (deckName == null) deckNames.associateWith { history.streak(listOf(it)) } else emptyMap(),
        )
    }

}

/** The collection as the app holds it: displayed (downloaded plus this device's content), that content, and reviews. */
data class OpenCollection(
    val collection: SyncedCollection,
    val local: LocalContentSnapshot,
    val reviews: LocalReviewSnapshot,
)

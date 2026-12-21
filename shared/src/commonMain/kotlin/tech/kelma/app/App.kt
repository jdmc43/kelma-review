package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.kelma.db.KelmaDatabase
import tech.kelma.app.assistant.keepKelmaToken

@Suppress("UNUSED_PARAMETER")
private fun disabledPluginRuntimeFactory(
    pluginId: String,
    capabilities: Set<PluginCapability>,
    files: Map<String, ByteArray>,
    entrypoint: String,
    services: PluginRuntimeServices,
): PluginRuntime = error("Plugins are unavailable in this build")

@Composable
fun App(externalPluginsEnabled: Boolean = true, onQuit: () -> Unit = {}) {
    // Plugins are desktop JARs: the mobile apps have none.
    val pluginsEnabled = externalPluginsEnabled && isDesktopApp
    val accountRegistryStorage = rememberLocalAccountRegistryStorage()
    val accountRegistry = remember(accountRegistryStorage) { LocalAccountRegistry(accountRegistryStorage) }
    // This device's colour scheme: applied at start, kept when changed in Options.
    DisposableEffect(accountRegistry) {
        KelmaColorSchemeState.current = accountRegistry.colorScheme()
        KelmaColorSchemeState.save = accountRegistry::setColorScheme
        KelmaReviewRoundTimerState.enabled = accountRegistry.showReviewRoundTimer()
        KelmaReviewRoundTimerState.save = accountRegistry::setShowReviewRoundTimer
        KelmaReviewFinishedCountState.enabled = accountRegistry.showReviewFinishedCount()
        KelmaReviewFinishedCountState.save = accountRegistry::setShowReviewFinishedCount
        KelmaWordScriptsState.scripts = accountRegistry.wordScripts()
        KelmaWordScriptsState.save = accountRegistry::setWordScript
        StoreRatingPrompt.completed = accountRegistry::completedDeckOn
        onDispose {
            StoreRatingPrompt.completed = null
            KelmaColorSchemeState.save = null
            KelmaReviewRoundTimerState.save = null
            KelmaReviewFinishedCountState.save = null
            KelmaWordScriptsState.save = null
        }
    }
    var databaseName by remember { mutableStateOf(accountRegistry.activeDatabaseName()) }
    var pendingAccountSignIn by remember { mutableStateOf<PendingAccountSignIn?>(null) }
    var openingSavedAccount by remember { mutableStateOf(false) }
    val databaseDriver = rememberDatabaseDriver(databaseName)
    val credentialVault = rememberCredentialVault()
    val mediaCache = rememberMediaCache(databaseName.substringBeforeLast('.'))
    // The open account's server: every saved account syncs with its own one.
    var syncEndpoint by remember {
        mutableStateOf(accountRegistry.activeAccount()?.endpoint ?: DefaultKelmaSyncEndpoint)
    }
    val syncClient = rememberClosable(mediaCache, syncEndpoint) {
        KelmaSyncClient(endpoint = syncEndpoint, mediaCache = mediaCache)
    }
    val accountClient = rememberClosable { KelmaAccountClient() }
    val interchangePlatform = rememberCollectionInterchangePlatform()
    val interchangeService = remember(interchangePlatform.sqliteFiles) {
        CollectionInterchangeService(interchangePlatform.sqliteFiles)
    }
    val store = remember(databaseDriver, credentialVault, mediaCache) {
        PersistentCollectionStore(
            KelmaDatabase(databaseDriver),
            credentialVault = credentialVault,
            mediaCache = mediaCache,
        )
    }
    val appState = remember { AppState() }
    // One way in to the collection, shared by the assistant and plugins.
    val collectionAccess = remember(store, interchangeService) {
        storeCollectionAccess(store, appState, interchangeService)
    }
    val pluginCommands = remember(pluginsEnabled) {
        PluginCommandRegistry().apply { registerKelmaCommands(pluginsEnabled) }
    }
    val pluginEvents = remember { PluginEventRegistry() }
    val pluginRenderers = remember { PluginRendererRegistry() }
    val pluginUi = remember { PluginUi() }
    val pluginHost = remember(store, pluginCommands, pluginEvents, pluginRenderers, pluginsEnabled) {
        store.createPluginHost(
            pluginCommands,
            pluginEvents,
            pluginRenderers,
            runtimeFactory = if (pluginsEnabled) ::createPlatformPluginRuntime else ::disabledPluginRuntimeFactory,
            collection = collectionAccess,
            ui = pluginUi,
        )
    }
    val scope = rememberCoroutineScope()
    val appFocusRequester = remember { FocusRequester() }
    var token by appState.token
    var collection by appState.collection
    var localContent by appState.localContent
    var localReviews by appState.localReviews
    var schedulerProfile by appState.schedulerProfile
    var studyDayPolicy by appState.studyDayPolicy
    var schedulerOptimizer by appState.schedulerOptimizer
    var pluginHostState by appState.pluginHost
    var pluginRendererAssignments by appState.pluginRendererAssignments
    var pluginRenderedCards by appState.pluginRenderedCards
    var studyStats by appState.studyStats
    var collapsedDeckIds by appState.collapsedDeckIds
    var nowMillis by appState.nowMillis
    var selectedDeck by appState.selectedDeck
    var desktopStudyStarted by appState.desktopStudyStarted
    var destination by appState.destination
    var preferredAddDeck by appState.preferredAddDeck
    var preferredOptionsDeck by appState.preferredOptionsDeck
    var optionsSection by appState.optionsSection
    var initialBrowseQuery by appState.initialBrowseQuery
    var showSignIn by appState.showSignIn
    var working by appState.working
    var error by appState.error
    var syncMessage by appState.syncMessage
    var storageFull by appState.storageFull
    var syncConflicts by appState.syncConflicts
    var syncLogs by appState.syncLogs
    var restored by appState.restored

    DisposableEffect(databaseDriver, pluginHost) {
        onDispose {
            pluginHost.close()
            databaseDriver.close()
        }
    }
    LaunchedEffect(Unit) {
        if (isDesktopApp) appFocusRequester.requestFocus()
    }
    // The account's server rejected its token: forget only that entry and ask for the password again.
    // The session drops the token either way; if the vault refuses, the next sign-in overwrites it.
    suspend fun signInAgainAfter(failure: Exception) {
        if (failure !is KelmaSyncTokenRejected) return
        token = null
        showSignIn = true
        try {
            withContext(Dispatchers.Default) { store.forgetSyncToken() }
        } catch (vaultFailure: IllegalStateException) {
            error = listOfNotNull(error, vaultFailure.message).joinToString(" ")
        }
    }
    LaunchedEffect(store, pendingAccountSignIn) {
        val pending = pendingAccountSignIn
        collapsedDeckIds = emptySet()
        suspend fun log(progress: SyncProgress) {
            syncLogs = withContext(Dispatchers.Default) { store.appendSyncLog(progress) }
        }
        suspend fun applyCompletedSync(completed: CompletedSyncCycle) {
            collection = completed.report.collection
            localContent = completed.localContent
            localReviews = completed.localReviews
            schedulerProfile = completed.schedulerProfile
            studyDayPolicy = completed.studyDayPolicy
            studyStats = withContext(Dispatchers.Default) { store.loadStudyStats(nowMillis) }
            syncConflicts = completed.conflicts
            storageFull = completed.pushed.storageFull
        }
        try {
            if (pending == null) {
                val saved = withContext(Dispatchers.Default) {
                    store.load(recoverOptimizerJobs = true)
                }
                token = saved.auth?.token
                collection = saved.collection
                localContent = saved.localContent
                localReviews = saved.localReviews
                schedulerProfile = saved.schedulerProfile
                studyDayPolicy = saved.studyDayPolicy
                schedulerOptimizer = saved.schedulerOptimizer
                syncConflicts = withContext(Dispatchers.Default) { store.loadSyncConflicts() }
                syncLogs = withContext(Dispatchers.Default) { store.loadSyncLog() }
                pluginRendererAssignments = pluginRendererAssignmentsForBuild(
                    pluginsEnabled,
                    withContext(Dispatchers.Default) { store.loadPluginRendererAssignments() },
                )
                saved.auth?.let { auth ->
                    accountRegistry.registerCurrent(auth.endpoint, auth.username, databaseName)
                    if (auth.endpoint.trimEnd('/') != syncEndpoint) syncEndpoint = auth.endpoint.trimEnd('/')
                    showSignIn = false
                    error = null
                    if (openingSavedAccount) {
                        destination = CollectionDestination.Sync
                        log(SyncProgress(phase = "START", message = "Opening saved account and syncing"))
                        val completed = runSyncCycle(syncClient, store, auth.token, saved.collection, ::log)
                        applyCompletedSync(completed)
                        schedulerOptimizer = withContext(Dispatchers.Default) {
                            store.loadSchedulerOptimizer()
                        }
                        syncMessage = completed.report.syncMessage(
                            firstSync = false,
                            uploaded = completed.pushed.uploadedCount,
                        ).takeIf { completed.conflicts.isEmpty() }
                        error = syncConflictMessage(completed.conflicts.size)
                            .takeIf { completed.conflicts.isNotEmpty() }
                    }
                } ?: if (openingSavedAccount) {
                    accountRegistry.deactivate()
                    showSignIn = true
                    error = "This saved account no longer has a token. Sign in once to restore it."
                    databaseName = GuestCollectionDatabaseName
                } else {
                    Unit
                }
            } else {
                syncLogs = withContext(Dispatchers.Default) { store.loadSyncLog() }
                log(SyncProgress(phase = "AUTH", message = "Authenticated; starting account sync"))
                val initialized = initializeAccountSession(store, syncClient, pending, ::log)
                token = pending.auth.token
                collection = initialized.collection
                localContent = initialized.localContent
                localReviews = initialized.localReviews
                schedulerProfile = initialized.schedulerProfile
                studyDayPolicy = initialized.studyDayPolicy
                schedulerOptimizer = initialized.schedulerOptimizer
                syncConflicts = initialized.conflicts
                storageFull = initialized.storageFull
                syncLogs = initialized.syncLogs
                pluginRendererAssignments = initialized.pluginRendererAssignments
                pluginRenderedCards = emptyMap()
                showSignIn = false
                syncMessage = initialized.syncMessage
                error = initialized.error
                // The sign-in's first sync streamed on the Sync tab; once it worked, the decks are what's next.
                if (initialized.error == null) destination = destination.navigate(CollectionNavigationAction.OpenDecks)
            }
            collapsedDeckIds = withContext(Dispatchers.Default) { store.loadCollapsedDeckIds() }
            if (pluginsEnabled) {
                try {
                    pluginHostState = withContext(Dispatchers.Default) { pluginHost.reload() }
                } catch (pluginFailure: Exception) {
                    error = "Collection opened; plugins did not start: ${pluginFailure.message ?: "unknown error"}"
                }
            }
        } catch (exception: Exception) {
            error = exception.userMessage(
                if (pending == null) "Could not open or sync the local collection" else "Could not initialize the local account",
                "KelmaSync",
            )
            runCatching {
                log(SyncProgress(SyncLogLevel.Error, "FAILED", error.orEmpty()))
            }
            signInAgainAfter(exception)
        } finally {
            pendingAccountSignIn = null
            openingSavedAccount = false
            restored = true
            working = false
        }
    }
    // Stats are ready before Stats opens: loaded in the background once the collection is open, and again a moment
    // after its cards or reviews change outside the reviewer (an import, a sync). Leaving the reviewer reloads them at
    // once, from the collection as it is open, as the deck list's Done and Streak columns show them; the reviewed
    // deck's Done already shows the review's finished cards meanwhile (studiedToday).
    var reviewing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(
        store,
        restored,
        ProjectionIdentity(collection),
        ProjectionIdentity(localContent),
        ProjectionIdentity(localReviews),
        selectedDeck?.id,
    ) {
        if (!restored) return@LaunchedEffect
        if (selectedDeck != null) {
            reviewing = selectedDeck?.id
            return@LaunchedEffect
        }
        val leftReview = reviewing != null
        reviewing = null
        if (!leftReview) delay(StatsRefreshDelayMillis)
        val open = OpenCollection(collection.withLocalContent(localContent), localContent, localReviews)
        studyStats = withContext(Dispatchers.Default) { store.loadStudyStats(nowMillis, open = open) }
    }
    LaunchedEffect(syncMessage, error) {
        if (syncMessage != null && error == null) {
            delay(5_000)
            syncMessage = null
        }
    }
    LaunchedEffect(store, studyDayPolicy) {
        var studyDay = studyDayAt(nowMillis, studyDayPolicy)
        while (true) {
            delay(30_000)
            nowMillis = currentEpochMillis()
            val nextStudyDay = studyDayAt(nowMillis, studyDayPolicy)
            if (nextStudyDay != studyDay) {
                val refreshed = withContext(Dispatchers.Default) {
                    store.loadLocalReviews(nowMillis) to store.loadStudyStats(nowMillis)
                }
                localReviews = refreshed.first
                studyStats = refreshed.second
                studyDay = nextStudyDay
            }
        }
    }

    val displayCollection = remember(collection, localContent) {
        collection.withLocalContent(localContent)
    }
    LaunchedEffect(
        store,
        ProjectionIdentity(displayCollection),
        restored,
        working,
        destination,
        selectedDeck?.id,
    ) {
        if (!restored || working || destination != CollectionDestination.Decks || selectedDeck != null) {
            return@LaunchedEffect
        }
        delay(750)
        try {
            withContext(Dispatchers.Default) { store.prepareBrowseIndex(displayCollection) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = "Could not prepare Browse index: ${failure.message ?: "unknown error"}"
        }
    }
    val pendingSyncByDeck = remember(localContent.pendingSyncByDeck, localReviews.pendingSyncByDeck) {
        aggregatePendingDeckChanges(
            localContent.pendingSyncByDeck,
            localReviews.pendingSyncByDeck,
        )
    }
    val deckProjection = rememberBaseDeckProjection(
        collection = displayCollection,
        localContent = localContent,
        localReviews = localReviews,
        nowMillis = nowMillis,
        pendingSyncByDeck = pendingSyncByDeck,
        selectedDeckId = selectedDeck?.id,
        foreground = destination == CollectionDestination.Decks,
    )
    val baseVisibleDecks = deckProjection.decks
    val visibleDecks = baseVisibleDecks
    val savedAccounts = accountRegistry.accounts()
        .map { LocalAccountChoice(it.username, it.endpoint) }
        .sortedBy { it.username.lowercase() }
    val baseActiveDeck = selectedDeck?.let { selected ->
        baseVisibleDecks.firstOrNull { it.id == selected.id } ?: selected
    }
    val activeDeck = remember(ProjectionIdentity(baseActiveDeck), ProjectionIdentity(pluginRenderedCards)) {
        baseActiveDeck?.let { deck ->
            if (pluginRenderedCards.isEmpty()) {
                deck
            } else {
                deck.copy(cards = deck.cards.map { pluginRenderedCards[it.id]?.rendered ?: it })
            }
        }
    }
    val pluginRendererGeneration = pluginHostState.runtimeGeneration
    LaunchedEffect(
        ProjectionIdentity(baseActiveDeck?.cards),
        ProjectionIdentity(pluginRendererAssignments),
        pluginRendererGeneration,
    ) {
        val targetDeck = baseActiveDeck
        if (targetDeck == null) {
            pluginRenderedCards = emptyMap()
            return@LaunchedEffect
        }
        val rendered = withContext(Dispatchers.Default) {
            renderAssignedReviewCards(
                host = pluginHost,
                registry = pluginRenderers,
                assignments = pluginRendererAssignments,
                collection = displayCollection,
                cards = targetDeck.cards,
                runtimeGeneration = pluginRendererGeneration,
                existing = pluginRenderedCards,
            )
        }
        pluginRenderedCards = rendered.cards
        pluginHostState = pluginHost.state()
        rendered.failure?.let { error = "Card renderer failed; original card shown: $it" }
    }
    val undoReview: suspend (String) -> ReviewCard? = { deckName ->
        try {
            val updated = withContext(Dispatchers.Default) {
                store.undoLastReview(deckName) to store.loadSchedulerOptimizer()
            }
            val undone = updated.first
            if (undone == null) {
                null
            } else {
                localReviews = undone.snapshot
                schedulerOptimizer = updated.second
                displayCollection.reviewCard(undone.cardId)
            }
        } catch (exception: Exception) {
            error = exception.message ?: "Could not undo the review"
            null
        }
    }

    val requestSync: () -> Unit = sync@{
        val activeToken = token
        if (activeToken == null) {
            error = null
            showSignIn = true
            return@sync
        }
        if (working || !restored) return@sync
        working = true
        error = null
        syncMessage = null
        scope.launch {
            suspend fun log(progress: SyncProgress) {
                syncLogs = withContext(Dispatchers.Default) { store.appendSyncLog(progress) }
            }
            try {
                log(SyncProgress(phase = "START", message = "Manual sync requested"))
                val completed = runSyncCycle(syncClient, store, activeToken, collection, ::log)
                collection = completed.report.collection
                localReviews = completed.localReviews
                localContent = completed.localContent
                schedulerProfile = completed.schedulerProfile
                studyDayPolicy = completed.studyDayPolicy
                studyStats = withContext(Dispatchers.Default) { store.loadStudyStats(nowMillis) }
                schedulerOptimizer = withContext(Dispatchers.Default) { store.loadSchedulerOptimizer() }
                syncConflicts = completed.conflicts
                storageFull = completed.pushed.storageFull
                if (completed.conflicts.isEmpty()) {
                    syncMessage = completed.report.syncMessage(
                        uploaded = completed.pushed.uploadedCount,
                        firstSync = false,
                    )
                } else {
                    error = syncConflictMessage(completed.conflicts.size)
                }
            } catch (exception: Exception) {
                val saved = withContext(Dispatchers.Default) { store.load() }
                collection = saved.collection
                localContent = saved.localContent
                localReviews = saved.localReviews
                schedulerProfile = saved.schedulerProfile
                studyDayPolicy = saved.studyDayPolicy
                schedulerOptimizer = saved.schedulerOptimizer
                syncConflicts = withContext(Dispatchers.Default) { store.loadSyncConflicts() }
                error = exception.userMessage("Could not sync with KelmaSync", "KelmaSync")
                log(SyncProgress(SyncLogLevel.Error, "FAILED", error.orEmpty()))
                signInAgainAfter(exception)
            } finally {
                working = false
            }
        }
    }

    val redownloadCollection: () -> Unit = redownload@{
        if (working || !restored || token == null) return@redownload
        working = true
        error = null
        syncMessage = null
        scope.launch {
            var syncAfterReset = false
            try {
                val saved = withContext(Dispatchers.Default) {
                    store.resetDownloadedCollectionForRedownload()
                }
                collection = saved.collection
                localContent = saved.localContent
                localReviews = saved.localReviews
                schedulerProfile = saved.schedulerProfile
                studyDayPolicy = saved.studyDayPolicy
                schedulerOptimizer = saved.schedulerOptimizer
                syncConflicts = emptyList()
                syncLogs = withContext(Dispatchers.Default) {
                    store.appendSyncLog(
                        SyncProgress(
                            level = SyncLogLevel.Warning,
                            phase = "RESET",
                            message = "Downloaded collection cleared; starting a complete redownload",
                        ),
                    )
                }
                syncAfterReset = true
            } catch (exception: Exception) {
                error = exception.userMessage("Could not reset the downloaded collection", "KelmaSync")
            } finally {
                working = false
            }
            if (syncAfterReset) requestSync()
        }
    }

    val openDecks: () -> Unit = {
        destination = destination.navigate(CollectionNavigationAction.OpenDecks)
        selectedDeck = null
        desktopStudyStarted = false
        preferredAddDeck = null
        preferredOptionsDeck = null
        optionsSection = null
        initialBrowseQuery = ""
    }
    val openAdd: () -> Unit = {
        preferredAddDeck = null
        destination = destination.navigate(CollectionNavigationAction.OpenAdd)
    }
    val openBrowse: () -> Unit = {
        initialBrowseQuery = ""
        destination = destination.navigate(CollectionNavigationAction.OpenBrowse)
    }
    val openOptions: () -> Unit = {
        preferredOptionsDeck = activeDeck?.id
        optionsSection = null
        destination = destination.navigate(CollectionNavigationAction.OpenOptions)
    }
    val openPlugins: () -> Unit = {
        if (pluginsEnabled) {
            destination = destination.navigate(CollectionNavigationAction.OpenPlugins)
            selectedDeck = null
            desktopStudyStarted = false
        }
    }
    val openStats: () -> Unit = {
        destination = destination.navigate(CollectionNavigationAction.OpenStats)
        selectedDeck = null
        desktopStudyStarted = false
        scope.launch {
            studyStats = withContext(Dispatchers.Default) { store.loadStudyStats(nowMillis) }
        }
    }
    val openWords: () -> Unit = {
        destination = destination.navigate(CollectionNavigationAction.OpenWords)
        selectedDeck = null
        desktopStudyStarted = false
    }
    val openSync: () -> Unit = {
        destination = destination.navigate(CollectionNavigationAction.OpenSync)
        selectedDeck = null
        desktopStudyStarted = false
    }
    suspend fun persistPresetChange(operation: () -> LocalContentSnapshot): String? = try {
        val updated = withContext(Dispatchers.Default) {
            operation() to store.loadLocalReviews(nowMillis)
        }
        localContent = updated.first
        localReviews = updated.second
        null
    } catch (exception: Exception) {
        exception.message ?: "Could not update deck presets"
    }
    val assignPreset: suspend (String, String?) -> String? = { deckName, presetId ->
        persistPresetChange { store.assignDeckOptionsPreset(deckName, presetId) }
    }
    val createPreset: suspend (String, String, DeckOptions) -> String? = { deckName, name, options ->
        persistPresetChange { store.createDeckOptionsPreset(deckName, name, options) }
    }
    val clonePreset: suspend (String, String, String) -> String? = { deckName, presetId, name ->
        persistPresetChange { store.cloneDeckOptionsPreset(deckName, presetId, name) }
    }
    val renamePreset: suspend (String, String) -> String? = { presetId, name ->
        persistPresetChange { store.renameDeckOptionsPreset(presetId, name) }
    }
    val deletePreset: suspend (String) -> String? = { presetId ->
        persistPresetChange { store.deleteDeckOptionsPreset(presetId) }
    }
    // FSRS-7 parameters from the last KelmaSync optimization, kept with their
    // provenance until they are applied.
    var optimizedFsrs7 by remember { mutableStateOf<Fsrs7ProfileSettings?>(null) }
    val applySchedulerSwitch: suspend (DeckOptions, Boolean, Int) -> String? = { options, publish, spreadDays ->
        try {
            val updated = withContext(Dispatchers.Default) {
                val settings = SchedulerProfileSettings.fromDeckOptions(
                    options,
                    fsrs7 = optimizedFsrs7 ?: schedulerProfile.local.settings.fsrs7,
                )
                // Deck options don't carry "Spread out due dates" or "Wait longer after repeated Agains": an FSRS-7
                // profile keeps the account's settings.
                val fsrs7 = settings.algorithm == SchedulerAlgorithm.Fsrs7
                val account = schedulerProfile.local.settings
                val profile = store.applyAccountSchedulerProfile(
                    settings.copy(
                        enableFuzzing = fsrs7 && account.enableFuzzing,
                        enableSpacedRetries = fsrs7 && account.enableSpacedRetries,
                    ),
                    publishToCloud = publish,
                    spreadDays = spreadDays,
                )
                profile to store.loadLocalReviews(nowMillis)
            }
            schedulerProfile = updated.first
            localReviews = updated.second
            null
        } catch (exception: Exception) {
            exception.message ?: "Could not apply the account scheduler profile"
        }
    }
    val applyAccountSchedulerProfile: suspend (DeckOptions, Boolean) -> String? = { options, publish ->
        applySchedulerSwitch(options, publish, 0)
    }
    // Turns one of the account's FSRS-7 settings on or off at once (published when signed in); returns the message.
    val changeAccountSetting: suspend (SchedulerProfileSettings, String) -> String? = { changed, message ->
        try {
            val updated = withContext(Dispatchers.Default) {
                store.applyAccountSchedulerProfile(changed, publishToCloud = token != null) to
                    store.loadLocalReviews(nowMillis)
            }
            schedulerProfile = updated.first
            localReviews = updated.second
            message
        } catch (exception: Exception) {
            exception.message ?: "Could not change the setting"
        }
    }
    val schedulerSwitch = SchedulerSwitchActions(
        preview = { options -> withContext(Dispatchers.Default) { store.previewSchedulerSwitch(options) } },
        optimizeFsrs7 = {
            val activeToken = token ?: throw KelmaSyncException("Sign in to optimize FSRS-7")
            val settings = syncClient.optimizeFsrs7(activeToken).fsrs7
                ?: throw KelmaSyncException("KelmaSync returned no FSRS-7 parameters")
            optimizedFsrs7 = settings
            settings.parameters
        },
        apply = applySchedulerSwitch,
        setSpreading = { on ->
            changeAccountSetting(
                schedulerProfile.local.settings.copy(enableFuzzing = on),
                if (on) "Due dates are spread from your next answers on" else "Due dates are no longer spread",
            )
        },
        setSpacedRetries = { on ->
            changeAccountSetting(
                schedulerProfile.local.settings.copy(enableSpacedRetries = on),
                if (on) {
                    "From now on, a card you keep missing waits 10 minutes, then 20 minutes each time"
                } else {
                    "A card you miss comes back after your first learning step again"
                },
            )
        },
    )
    val applyCloudSchedulerProfile: suspend () -> String? = {
        try {
            val updated = withContext(Dispatchers.Default) {
                val profile = store.applyCloudSchedulerProfileLocally()
                profile to store.loadLocalReviews(nowMillis)
            }
            schedulerProfile = updated.first
            localReviews = updated.second
            null
        } catch (exception: Exception) {
            exception.message ?: "Could not apply the KelmaSync scheduler profile"
        }
    }
    val currentRequestSync by rememberUpdatedState(requestSync)
    val saveStudyDayPolicy: suspend (String, Int) -> String? = save@{ timezoneId, dayStartHour ->
        val activeToken = token ?: return@save "Sign in before changing the account study day"
        try {
            val candidate = studyDayPolicy.copy(
                timezoneId = timezoneId.trim(),
                dayStartHour = dayStartHour,
            ).validated().toCandidate()
            val saved = syncClient.putStudyDayPolicy(activeToken, candidate)
            withContext(Dispatchers.Default) {
                store.observeCloudStudyDayPolicy(saved)
            }
            studyDayPolicy = saved
            localReviews = withContext(Dispatchers.Default) { store.loadLocalReviews(nowMillis) }
            studyStats = withContext(Dispatchers.Default) { store.loadStudyStats(nowMillis) }
            null
        } catch (exception: Exception) {
            exception.message ?: "Could not save the account study-day policy"
        }
    }
    val startSchedulerOptimization: () -> Unit = start@{
        if (schedulerOptimizer.running) return@start
        scope.launch {
            try {
                schedulerOptimizer = withContext(Dispatchers.Default) {
                    store.prepareSchedulerOptimization()
                }
                val jobId = schedulerOptimizer.job?.jobId ?: return@launch
                val poller = launch {
                    while (true) {
                        delay(200)
                        schedulerOptimizer = withContext(Dispatchers.Default) {
                            store.loadSchedulerOptimizer()
                        }
                        if (!schedulerOptimizer.running) break
                    }
                }
                schedulerOptimizer = withContext(Dispatchers.Default) {
                    store.runSchedulerOptimization(jobId)
                }
                poller.cancel()
                error = null
            } catch (exception: Exception) {
                schedulerOptimizer = withContext(Dispatchers.Default) {
                    store.loadSchedulerOptimizer()
                }
                error = exception.message ?: "Could not optimize scheduler parameters"
            }
        }
    }
    val cancelSchedulerOptimization: () -> Unit = {
        schedulerOptimizer.job?.jobId?.let { jobId ->
            scope.launch {
                schedulerOptimizer = withContext(Dispatchers.Default) {
                    store.cancelSchedulerOptimization(jobId)
                }
            }
        }
    }
    val applySchedulerOptimizerCandidate: suspend (Boolean) -> String? = apply@{ publish ->
        val candidateId = schedulerOptimizer.pendingCandidate?.candidateId
            ?: return@apply "Optimizer candidate is no longer available"
        try {
            val applied = withContext(Dispatchers.Default) {
                val result = store.applySchedulerOptimizerCandidate(candidateId, publish)
                Triple(result.first, result.second, store.loadLocalReviews(nowMillis))
            }
            schedulerOptimizer = applied.first
            schedulerProfile = applied.second
            localReviews = applied.third
            null
        } catch (exception: Exception) {
            exception.message ?: "Could not apply optimizer candidate"
        }
    }
    val discardSchedulerOptimizerCandidate: suspend () -> String? = discard@{
        val candidateId = schedulerOptimizer.pendingCandidate?.candidateId
            ?: return@discard "Optimizer candidate is no longer available"
        try {
            schedulerOptimizer = withContext(Dispatchers.Default) {
                store.discardSchedulerOptimizerCandidate(candidateId)
            }
            null
        } catch (exception: Exception) {
            exception.message ?: "Could not discard optimizer candidate"
        }
    }
    AppBackgroundEffect {
        schedulerOptimizer.job?.takeIf { it.status == SchedulerOptimizerJobStatus.Running }?.let { job ->
            scope.launch {
                schedulerOptimizer = withContext(Dispatchers.Default) {
                    store.interruptSchedulerOptimization(job.jobId)
                }
            }
        }
    }
    val setPluginRendererAssignment: suspend (PluginRendererScope, String, String?) -> String? =
        { rendererScope, targetId, rendererId ->
            try {
                pluginRendererAssignments = withContext(Dispatchers.Default) {
                    store.setPluginRendererAssignment(rendererScope, targetId, rendererId)
                }
                pluginRenderedCards = emptyMap()
                null
            } catch (exception: Exception) {
                exception.message ?: "Could not save the renderer assignment"
            }
        }
    val providerLauncher = rememberProviderSignInLauncher()
    LaunchedEffect(accountClient) { appState.providersOffered.value = accountClient.providersOffered() }
    val accountAccess = accountAccessCallbacks(
        state = appState,
        accountRegistry = accountRegistry,
        login = ::syncLogin,
        loginWithCode = ::syncLoginWithCode,
        launchProvider = { providerLauncher.launch(it, DefaultKelmaAccountEndpoint) },
        keepKelmaToken = { email, kelmaToken ->
            withContext(Dispatchers.Default) { keepKelmaToken(accountRegistry, credentialVault, email, kelmaToken) }
        },
        accountService = accountClient,
        scope = scope,
        setPendingSignIn = { pendingAccountSignIn = it },
        setOpeningSavedAccount = { openingSavedAccount = it },
        setDatabaseName = {
            syncEndpoint = accountRegistry.activeAccount()?.endpoint ?: DefaultKelmaSyncEndpoint
            databaseName = it
        },
    )
    val resolveSyncConflict: (SyncUploadConflict, Boolean) -> Unit = { conflict, keepLocal ->
        scope.launch {
            try {
                val updated = resolveSyncConflict(store, conflict, keepLocal)
                localContent = updated.first
                localReviews = updated.second
                syncConflicts = updated.third
                schedulerProfile = withContext(Dispatchers.Default) { store.loadSchedulerProfile() }
                error = null
            } catch (exception: Exception) {
                error = exception.message ?: "Could not resolve the sync conflict"
            }
        }
    }

    val assistantController = rememberAssistantController(store, collectionAccess, accountRegistry, credentialVault)
    val onboarding = rememberOnboarding(store, appState, accountRegistry, syncClient)
    CompositionLocalProvider(LocalOnboarding provides onboarding) {
        AppContent(
            state = appState,
            store = store,
            assistantController = assistantController,
            credentialVault = credentialVault,
            accountRegistry = accountRegistry,
            accountService = accountClient,
            scope = scope,
            appFocusRequester = appFocusRequester,
            displayCollection = displayCollection,
            visibleDecks = visibleDecks,
            decksLoading = deckProjection.loading,
            activeDeck = activeDeck,
            savedAccounts = savedAccounts,
            interchangeDocuments = interchangePlatform.documents,
            interchangeService = interchangeService,
            pluginHost = pluginHost,
            pluginUi = pluginUi,
            pluginCommands = pluginCommands,
            pluginRenderers = pluginRenderers,
            externalPluginsEnabled = pluginsEnabled,
            actions = AppContentActions(
                undoReview = undoReview,
                requestSync = requestSync,
                redownloadCollection = redownloadCollection,
                signIn = accountAccess.signIn,
                providerSignIn = accountAccess.providers,
                registerAccount = accountAccess.registerAccount,
                requestPasswordReset = accountAccess.requestPasswordReset,
                clearAccountAccessFeedback = accountAccess.clearFeedback,
                selectAccount = accountAccess.selectAccount,
                signOut = accountAccess.leaveAccount,
                openDecks = openDecks,
                openAdd = openAdd,
                openBrowse = openBrowse,
                openOptions = openOptions,
                openPlugins = openPlugins,
                openStats = openStats,
                openWords = openWords,
                openSync = openSync,
                assignPreset = assignPreset,
                createPreset = createPreset,
                clonePreset = clonePreset,
                renamePreset = renamePreset,
                deletePreset = deletePreset,
                applyAccountSchedulerProfile = applyAccountSchedulerProfile,
                schedulerSwitch = schedulerSwitch,
                applyCloudSchedulerProfile = applyCloudSchedulerProfile,
                saveStudyDayPolicy = saveStudyDayPolicy,
                startSchedulerOptimization = startSchedulerOptimization,
                cancelSchedulerOptimization = cancelSchedulerOptimization,
                applySchedulerOptimizerCandidate = applySchedulerOptimizerCandidate,
                discardSchedulerOptimizerCandidate = discardSchedulerOptimizerCandidate,
                setPluginRendererAssignment = setPluginRendererAssignment,
                resolveSyncConflict = resolveSyncConflict,
                rwkvModel = remember(syncClient, interchangePlatform.documents) {
                    rwkvModelActions(syncClient, interchangePlatform.documents, { token }, { currentRequestSync() })
                },
                quit = onQuit,
            ),
        )
    }
}

private const val StatsRefreshDelayMillis = 1_500L

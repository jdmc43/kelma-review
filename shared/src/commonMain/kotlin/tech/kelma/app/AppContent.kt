package tech.kelma.app

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import tech.kelma.app.assistant.forgetKelmaToken

@Composable
internal fun AppContent(
    state: AppState,
    store: PersistentCollectionStore,
    assistantController: tech.kelma.app.assistant.AssistantController,
    credentialVault: CredentialVault,
    accountRegistry: LocalAccountRegistry,
    accountService: KelmaAccountService,
    scope: CoroutineScope,
    appFocusRequester: FocusRequester,
    displayCollection: SyncedCollection,
    visibleDecks: List<DeckSummary>,
    decksLoading: Boolean,
    activeDeck: DeckSummary?,
    savedAccounts: List<LocalAccountChoice>,
    interchangeDocuments: CollectionDocumentIO,
    interchangeService: CollectionInterchangeService,
    pluginHost: PluginHost,
    pluginUi: PluginUi,
    pluginCommands: PluginCommandRegistry,
    pluginRenderers: PluginRendererRegistry,
    externalPluginsEnabled: Boolean,
    actions: AppContentActions,
) {
    var token by state.token
    var collection by state.collection
    var localContent by state.localContent
    var localReviews by state.localReviews
    var schedulerProfile by state.schedulerProfile
    var studyDayPolicy by state.studyDayPolicy
    var schedulerOptimizer by state.schedulerOptimizer
    var pluginHostState by state.pluginHost
    var pluginRendererAssignments by state.pluginRendererAssignments
    var pluginRenderedCards by state.pluginRenderedCards
    var studyStats by state.studyStats
    // The open review's deck and its day so far (ReviewScreen's onDayDone), for the deck list when it ends.
    var reviewedDay by remember { mutableStateOf<Pair<String, ReviewStreak>?>(null) }
    var collapsedDeckIds by state.collapsedDeckIds
    val nowMillis by state.nowMillis
    var selectedDeck by state.selectedDeck
    var desktopStudyStarted by state.desktopStudyStarted
    var destination by state.destination
    var preferredAddDeck by state.preferredAddDeck
    var preferredOptionsDeck by state.preferredOptionsDeck
    val optionsSection by state.optionsSection
    var notetypeTarget by state.notetypeTarget
    var preferredAddNotetype by state.preferredAddNotetype
    var initialBrowseQuery by state.initialBrowseQuery
    var showSignIn by state.showSignIn
    var working by state.working
    var error by state.error
    val accountAccessMessage by state.accountAccessMessage
    var syncMessage by state.syncMessage
    val storageFull by state.storageFull
    var syncConflicts by state.syncConflicts
    var syncLogs by state.syncLogs
    val restored by state.restored
    val interchangeUiState = rememberCollectionInterchangeUiState()
    val onboarding = LocalOnboarding.current
    val onboardingFlows = onboarding?.let {
        remember(store, it) {
            OnboardingFlows(state, store, scope, accountRegistry, it) {
                interchangeUiState.requestImport(scope, interchangeDocuments) { message -> error = message }
            }
        }
    }
    // Card prerequisites for Browse, the reviewer and card info (the queue computes the same frontier).
    val cardPrerequisites = remember(
        ProjectionIdentity(displayCollection),
        ProjectionIdentity(localContent.cardLinks),
        ProjectionIdentity(localReviews.schedules),
        ProjectionIdentity(localContent.deckOptions),
    ) {
        CardPrerequisites(displayCollection, localContent.cardLinks, localReviews.schedules, localContent.deckOptions)
    }
    val cardPrerequisitesHost = remember(cardPrerequisites) {
        CardPrerequisitesHost(cardPrerequisites) { links, linked ->
            try {
                localContent = withContext(Dispatchers.Default) { store.setCardLinks(links, linked) }
                null
            } catch (refused: IllegalArgumentException) {
                refused.message ?: "The link could not be saved"
            }
        }
    }
    val browsePageLoader = remember(store, ProjectionIdentity(displayCollection), working, cardPrerequisites) {
        BrowsePageLoader { request ->
            store.loadBrowsePage(
                displayCollection,
                request.copy(waitingCardIds = cardPrerequisites.waitingCardIds),
                rebuildIfDirty = !working,
            )
        }
    }
    val browseFirstPages = rememberBrowseFirstPages(
        account = store,
        loader = browsePageLoader,
        idle = restored && destination == CollectionDestination.Decks && selectedDeck == null,
        nowMillis = nowMillis,
    )
    val syncSummary by rememberKelmaSyncSummary(collection, displayCollection)
    val availableDeckNames = remember(ProjectionIdentity(displayCollection)) {
        deckPickerNames(
            displayCollection.deckNames +
                displayCollection.deckRecords.keys +
                displayCollection.cards.values.map(SyncCard::deckName),
        )
    }
    // The account's options with its FSRS-7 switch time and "Spread out due dates", so the answer buttons and each
    // answer's schedule match the replays.
    val accountDeckOptions = schedulerProfile.local.settings.asDeckOptions().copy(
        fsrs7SwitchedAtMillis = schedulerProfile.fsrs7SwitchedAtMillis,
        fuzzSinceMillis = schedulerProfile.fuzzingSinceMillis,
        spacedRetriesSinceMillis = schedulerProfile.spacedRetriesSinceMillis,
    )
    val effectiveOptionsByDeck = remember(
        availableDeckNames,
        ProjectionIdentity(displayCollection.deckRecords),
        ProjectionIdentity(localContent.deckOptions),
        accountDeckOptions,
    ) {
        availableDeckNames.associateWith { deckName ->
            displayCollection.effectiveDeckOptions(deckName, localContent.deckOptions, accountDeckOptions)
        }
    }
    var pluginWorking by remember { mutableStateOf(false) }
    var pluginMessage by remember { mutableStateOf<String?>(null) }
    var pendingPluginInstall by remember { mutableStateOf<PluginPackage?>(null) }
    var showCommandPalette by remember { mutableStateOf(false) }
    var runningCommandId by remember { mutableStateOf<String?>(null) }
    var commandMessage by remember { mutableStateOf<String?>(null) }
    val completedReviewEvents = remember(pluginHost) { Channel<Rating>(Channel.UNLIMITED) }
    DisposableEffect(completedReviewEvents) {
        onDispose { completedReviewEvents.close() }
    }
    LaunchedEffect(completedReviewEvents, externalPluginsEnabled) {
        for (rating in completedReviewEvents) {
            if (externalPluginsEnabled) {
                try {
                    withContext(Dispatchers.Default) {
                        pluginHost.publish(
                            PluginEvent(
                                "review.completed",
                                mapOf("rating" to PluginValue.StringValue(rating.name)),
                            ),
                        )
                    }
                    pluginHostState = pluginHost.state()
                } catch (pluginFailure: Exception) {
                    error = "Review saved; plugin event failed: ${pluginFailure.message ?: "unknown error"}"
                }
            }
        }
    }
    val paletteCommands = remember(pluginHostState.runtimeGeneration) { pluginCommands.list() }
    val availableRendererIds = remember(pluginHostState.runtimeGeneration) {
        pluginRenderers.list().map(PluginRendererRegistration::rendererId).sorted()
    }

    val undoReview = actions.undoReview
    val requestSync = actions.requestSync
    val openDecks = actions.openDecks
    val openAdd = actions.openAdd
    val openBrowse = actions.openBrowse
    val openOptions = actions.openOptions
    val openPlugins = actions.openPlugins
    val openStats = actions.openStats
    val openWords = actions.openWords
    val wordsHost = rememberWordsHost(store, scope)
    LaunchedEffect(destination) { if (destination != CollectionDestination.Add) wordsHost.cancelMaking() }
    val learningPaths = remember(wordsHost) {
        wordsHost.paths({ state.collection.value }, { state.localReviews.value.schedules }) {
            localContent = withContext(Dispatchers.Default) { store.loadLocalContent() }
        }
    }
    val pathAdding = remember(learningPaths) { learningPaths?.let(::PathAdding) }
    val openSync = actions.openSync
    val assignPreset = actions.assignPreset
    val createPreset = actions.createPreset
    val clonePreset = actions.clonePreset
    val renamePreset = actions.renamePreset
    val deletePreset = actions.deletePreset
    val applyAccountSchedulerProfile = actions.applyAccountSchedulerProfile
    val schedulerSwitch = actions.schedulerSwitch
    val applyCloudSchedulerProfile = actions.applyCloudSchedulerProfile
    val saveStudyDayPolicy = actions.saveStudyDayPolicy
    val startSchedulerOptimization = actions.startSchedulerOptimization
    val cancelSchedulerOptimization = actions.cancelSchedulerOptimization
    val applySchedulerOptimizerCandidate = actions.applySchedulerOptimizerCandidate
    val discardSchedulerOptimizerCandidate = actions.discardSchedulerOptimizerCandidate
    val setPluginRendererAssignment = actions.setPluginRendererAssignment
    val resolveSyncConflict = actions.resolveSyncConflict
    val openNotetypes = { target: NotetypeTarget ->
        notetypeTarget = target
        destination = destination.navigate(CollectionNavigationAction.OpenNoteTypes)
    }

    fun runPluginOperation(operation: suspend () -> PluginHostState) {
        if (pluginWorking || runningCommandId != null) return
        pluginWorking = true
        pluginMessage = null
        scope.launch {
            try {
                pluginHostState = withContext(Dispatchers.Default) { operation() }
            } catch (failure: Exception) {
                pluginMessage = failure.message ?: "Plugin operation failed"
            } finally {
                pluginWorking = false
            }
        }
    }

    fun updateRendererAssignment(scopeType: PluginRendererScope, targetId: String, rendererId: String?) {
        if (pluginWorking || runningCommandId != null) return
        pluginWorking = true
        pluginMessage = null
        scope.launch {
            pluginMessage = setPluginRendererAssignment(scopeType, targetId, rendererId)
            pluginWorking = false
        }
    }

    fun commandContext(): PluginCommandContext = PluginCommandContext(
        screen = when {
            showSignIn -> "sign-in"
            activeDeck != null && isDesktopApp && !desktopStudyStarted -> "deck-overview"
            activeDeck != null -> "review"
            else -> destination.pluginScreenName()
        },
        deckName = activeDeck?.id,
    )

    fun runCommand(commandId: String) {
        if (runningCommandId != null || pluginWorking) return
        runningCommandId = commandId
        commandMessage = null
        val context = commandContext()
        scope.launch {
            try {
                val result = if (isKelmaCommand(commandId)) {
                    when (commandId) {
                        OpenDecksCommand -> openDecks()
                        OpenAddCommand -> openAdd()
                        OpenBrowseCommand -> openBrowse()
                        OpenOptionsCommand -> openOptions()
                        OpenNoteTypesCommand -> openNotetypes(NotetypeTarget(null))
                        OpenStatsCommand -> openStats()
                        OpenSyncLogCommand -> openSync()
                        OpenPluginsCommand -> openPlugins()
                        SyncNowCommand -> requestSync()
                        OpenHelpCommand -> state.showHelp.value = true
                    }
                    PluginValue.StringValue("Command completed")
                } else {
                    withContext(Dispatchers.Default) {
                        pluginCommands.invoke(
                            PluginCommandInvocation(commandId, context = context),
                        )
                    }
                }
                commandMessage = when (result) {
                    is PluginValue.StringValue -> result.value
                    else -> result.toBoundaryJson().toString()
                }.take(2_000)
                pluginMessage = commandMessage
            } catch (failure: Exception) {
                commandMessage = failure.message ?: "Command failed"
                pluginMessage = commandMessage
            } finally {
                pluginHostState = pluginHost.state()
                runningCommandId = null
            }
        }
    }

    val accountDeviceActions = accountDeviceActions(
        accountRegistry = accountRegistry,
        accountService = accountService,
        store = store,
        pluginHost = pluginHost,
        scope = scope,
        isWorking = { working },
        isRestored = { restored },
        setWorking = { working = it },
        setError = { error = it },
        setPluginHostState = { pluginHostState = it },
        leaveAccount = actions.signOut,
        confirmWith = actions.providerSignIn.confirm,
        forgetKelmaToken = { email, signedOutOnly ->
            withContext(Dispatchers.Default) { forgetKelmaToken(accountRegistry, credentialVault, email, signedOutOnly) }
        },
    )
    val providerConfirm = ProviderConfirm(
        offered = state.providersOffered.value,
        confirm = actions.providerSignIn.confirm,
        deleteAccount = accountDeviceActions.deleteKelmaAccountWith,
    )
    val openAssistant = { destination = destination.navigate(CollectionNavigationAction.OpenAssistant) }
    val notetypeHost = remember(ProjectionIdentity(displayCollection), ProjectionIdentity(localContent.notetypeEdits)) {
        suspend fun changeNotetypes(failure: String, change: () -> Unit): String? = try {
            localContent = withContext(Dispatchers.Default) {
                change()
                store.loadLocalContent()
            }
            null
        } catch (exception: Exception) {
            exception.message ?: failure
        }
        NotetypeEditorHost(
            displayCollection,
            localContent.notetypeEdits.keys,
            store::loadDownloadedMedia,
            save = { notetype, fieldMap ->
                changeNotetypes("Could not save the note type") {
                    store.contentEditor.saveNotetype(notetype, fieldMap = fieldMap)
                }
            },
            delete = { id ->
                changeNotetypes("Could not delete the note type") { store.contentEditor.deleteNotetype(id) }
            },
        )
    }
    // One conversation for the Assistant screen and the reviewer's panel.
    val showAdvancedOptions = showsAdvancedOptions(onboarding?.state?.showAdvancedOptions ?: true, optionsSection)
    val changeShowAdvancedOptions = onboarding?.let { host ->
        { show: Boolean ->
            if (!show) state.optionsSection.value = null
            host.setShowAdvancedOptions(show)
        }
    }
    val placeNavigator by rememberUpdatedState(
        AppPlaceNavigator(
            state, actions, openNotetypes,
            importFile = { interchangeUiState.requestImport(scope, interchangeDocuments) { error = it } },
            startTour = { onboardingFlows?.startGuidedReview(StarterDeck.isIn(displayCollection)) },
        ),
    )
    val activeAccount = accountRegistry.activeAccount()?.let { LocalAccountChoice(it.username, it.endpoint) }
    PluginUiHost(
        pluginUi,
        commandContext().screen,
        open = { place -> placeNavigator.open(place) },
        accounts = savedAccounts,
        activeAccount = activeAccount,
    ) { request ->
        when (request) {
            is PluginRequest.FillAdd -> state.pendingAddPrefill.value = request.note
            is PluginRequest.Import -> interchangeUiState.importDocument = request.document
            is PluginRequest.OpenDeck -> placeNavigator.openDeck(request.name, request.study)
            PluginRequest.Quit -> actions.quit()
            is PluginRequest.SwitchAccount -> actions.selectAccount(request.account)
            is PluginRequest.Sync -> scope.launch { request.done.complete(syncForPlugin(state, actions)) }
            is PluginRequest.Reviewer -> Unit
        }
    }
    val assistantModel = rememberAssistantScreenModel(
        assistantController,
        defaultEmail = accountDeviceActions.username
            ?.takeIf { accountDeviceActions.endpoint == null || accountDeviceActions.endpoint == DefaultKelmaSyncEndpoint },
        loadMedia = store::loadDownloadedMedia,
        openPlace = { place -> placeNavigator.open(place) },
    )
    val currentCollection by rememberUpdatedState(displayCollection)
    val reviewAssistant = remember(assistantModel) {
        ReviewAssistant(assistantModel) { card -> card.assistantContext(currentCollection) }
    }
    CompositionLocalProvider(
        LocalOpenStats provides openStats,
        LocalOpenWords provides openWords,
        LocalNoteWords provides rememberNoteWords(store),
        LocalBrowsePageLoader provides browsePageLoader,
        LocalBrowseFirstPages provides browseFirstPages,
        LocalOpenAssistant provides openAssistant,
        LocalProviderConfirm provides providerConfirm,
        LocalReviewAssistant provides reviewAssistant,
        LocalCardPrerequisites provides cardPrerequisitesHost,
        LocalLearningPaths provides learningPaths,
        LocalNotetypes provides notetypeHost,
        LocalPluginUi provides pluginUi,
    ) {
        KelmaTheme {
        Box(
            Modifier.fillMaxSize().then(
                if (!isDesktopApp) Modifier else Modifier
                    .focusRequester(appFocusRequester)
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        val commandModifier = event.isMetaPressed || event.isCtrlPressed
                        when {
                            event.type == KeyEventType.KeyDown && event.key == Key.K && commandModifier -> {
                                showCommandPalette = !showCommandPalette
                                true
                            }
                            event.type == KeyEventType.KeyDown && event.key == Key.S && commandModifier -> {
                                requestSync()
                                true
                            }
                            else -> false
                        }
                    },
            ),
        ) {
        SystemBackNavigation(
            showSignIn = showSignIn,
            destination = destination,
            deckOpen = activeDeck != null,
            onCloseSignIn = {
                showSignIn = false
                actions.clearAccountAccessFeedback()
            },
            onOpenDecks = openDecks,
            onLeaveDeck = {
                selectedDeck = null
                desktopStudyStarted = false
            },
        )
        when {
            showSignIn -> AccountSignInRoute(state, actions, savedAccounts, accountRegistry) { showSignIn = false }
            state.firstRun.value && onboardingFlows != null -> FirstRunScreen(onboardingFlows.firstRunActions)
            destination == CollectionDestination.Sync -> SyncScreen(
                entries = syncLogs,
                signedIn = token != null,
                syncing = working,
                onDecks = openDecks,
                onAdd = openAdd,
                onBrowse = openBrowse,
                onOptions = openOptions,
                onSync = requestSync,
                onRedownloadCollection = actions.redownloadCollection,
                account = accountDeviceActions.username,
                onClear = {
                    scope.launch {
                        withContext(Dispatchers.Default) { store.clearSyncLog() }
                        syncLogs = emptyList()
                    }
                },
            )
            destination == CollectionDestination.Assistant -> AssistantScreen(
                model = assistantModel,
                navigation = AssistantNavigation(
                    openDecks, openAdd, openBrowse, openOptions, openSync, working,
                    onBackToReview = {
                        destination = destination.navigate(CollectionNavigationAction.OpenDecks)
                    }.takeIf { selectedDeck != null },
                ),
            )
            destination == CollectionDestination.NoteTypes -> NotetypesScreen(
                host = notetypeHost,
                target = notetypeTarget,
                syncing = working,
                navigation = NotetypesNavigation(
                    onBack = { destination = destination.navigate(notetypeTarget.returnTo) },
                    onDecks = openDecks,
                    onAdd = openAdd,
                    onBrowse = openBrowse,
                    onOptions = openOptions,
                    onSync = openSync,
                ),
            )
            destination == CollectionDestination.Add -> AddScreen(
                deckNames = availableDeckNames,
                notetypes = remember(ProjectionIdentity(displayCollection.notetypes)) {
                    displayCollection.listedNotetypes().map(AddNotetype::of)
                },
                syncing = working,
                initialDeckName = preferredAddDeck,
                initialNotetypeId = preferredAddNotetype,
                prefill = state.pendingAddPrefill.value,
                onPrefilled = { state.pendingAddPrefill.value = null },
                onBack = openDecks,
                onSync = if (isDesktopApp) openSync else requestSync,
                onOpenSync = openSync,
                onBrowse = openBrowse,
                onOptions = openOptions,
                onEditNotetype = { id, cards ->
                    preferredAddNotetype = id
                    val tab = if (cards) NotetypeTab.Cards else NotetypeTab.Fields
                    openNotetypes(NotetypeTarget(id, tab, CollectionNavigationAction.OpenAdd))
                },
                onNoteTypes = { openNotetypes(NotetypeTarget(null)) },
                onAttach = { media ->
                    val saved = withContext(Dispatchers.Default) {
                        store.saveMediaAttachment(media.filename, media.mimeType, media.bytes)
                    }
                    localContent = saved.content
                    saved.filename
                },
                storageFull = storageFull,
                savedNotice = { pathAdding?.notice() },
                onSave = { draft ->
                    runCatching {
                        // A learning path's deck: the note goes where it belongs, with what it needs first.
                        pathAdding?.save(draft)?.let { return@runCatching it }
                        val (created, content) = withContext(Dispatchers.Default) {
                            store.contentEditor.addNotes(listOf(draft)).single() to store.loadLocalContent()
                        }
                        localContent = content
                        // A card made from Words teaches its word.
                        wordsHost.noteAdded(created.noteGuid)
                        created.cardIds.size
                    }
                },
            )
            destination == CollectionDestination.Browse -> BrowseScreen(
                collection = displayCollection,
                schedules = localReviews.schedules,
                nowMillis = nowMillis,
                dueDateOverrides = localReviews.dueDateOverrides,
                syncing = working,
                initialQuery = initialBrowseQuery,
                loadMedia = store::loadDownloadedMedia,
                onBack = openDecks,
                onDecks = openDecks,
                onSync = if (isDesktopApp) openSync else requestSync,
                onOpenSync = openSync,
                onAdd = openAdd,
                onOptions = openOptions,
                onAttach = { media ->
                    val saved = withContext(Dispatchers.Default) {
                        store.saveMediaAttachment(media.filename, media.mimeType, media.bytes)
                    }
                    localContent = saved.content
                    saved.filename
                },
                onStudyDeck = { deckName ->
                    val deck = visibleDecks.firstOrNull { it.id == deckName } ?: DeckSummary(
                        id = deckName,
                        name = deckName,
                        cards = emptyList(),
                        newCount = 0,
                        learningCount = 0,
                        dueCount = 0,
                        queueLoaded = false,
                    )
                    selectedDeck = deck
                    desktopStudyStarted = !isDesktopApp
                    destination = destination.navigate(CollectionNavigationAction.OpenDecks)
                },
                onSaveEdit = { edit ->
                    try {
                        localContent = withContext(Dispatchers.Default) {
                            store.updateNoteFields(edit.noteGuid, edit.fields, edit.tags)
                        }
                        null
                    } catch (exception: Exception) {
                        exception.message ?: "Could not update the note"
                    }
                },
                onDeleteNote = { row ->
                    scope.launch {
                        try {
                            val updated = withContext(Dispatchers.Default) {
                                store.deleteLocalNote(row.noteGuid) to store.loadLocalReviews()
                            }
                            localContent = updated.first
                            localReviews = updated.second
                        } catch (exception: Exception) {
                            error = exception.message ?: "Could not delete the note"
                        }
                    }
                },
            )
            destination == CollectionDestination.Words -> WordsDestination(
                host = wordsHost,
                store = store,
                collection = displayCollection,
                schedules = localReviews.schedules,
                nowMillis = nowMillis,
                navigation = WordsNavigation(openDecks, openAdd, openBrowse, openOptions, if (isDesktopApp) openSync else requestSync, working),
                onOpenPlace = { place -> placeNavigator.open(place) },
            )
            destination == CollectionDestination.Stats -> StatsScreen(
                stats = studyStats,
                syncing = working,
                onDecks = openDecks,
                onAdd = openAdd,
                onBrowse = openBrowse,
                onOptions = openOptions,
                onSync = openSync,
                deckNames = availableDeckNames,
                loadDeckStats = { deckName -> store.loadStudyStats(nowMillis, deckName) },
                onSaveImage = { name, png ->
                    if (interchangeDocuments.save(name, "image/png", png)) null else "Not saved."
                },
            )
            !pluginNavigationAvailable(externalPluginsEnabled, destination) -> openOptions()
            destination == CollectionDestination.Plugins -> PluginManagerScreen(
                state = pluginHostState,
                busy = pluginWorking || runningCommandId != null,
                message = pluginMessage,
                rendererAssignments = pluginRendererAssignments,
                rendererIds = availableRendererIds,
                deckNames = availableDeckNames,
                noteTypes = displayCollection.notetypes.values.map {
                    RendererNoteTypeTarget(it.notetypeId, it.name)
                },
                onDecks = openDecks,
                onAdd = openAdd,
                onBrowse = openBrowse,
                onOptions = openOptions,
                onCommands = { showCommandPalette = true },
                onSync = openSync,
                onInstall = {
                    if (!pluginWorking) {
                        scope.launch {
                            pluginWorking = true
                            pluginMessage = null
                            try {
                                val document = interchangeDocuments.openPlugin()
                                if (document != null) {
                                    pendingPluginInstall = withContext(Dispatchers.Default) {
                                        pluginHost.prepareInstall(document)
                                    }
                                }
                            } catch (failure: Exception) {
                                pluginMessage = failure.message ?: "Could not install plugin"
                            } finally {
                                pluginWorking = false
                            }
                        }
                    }
                },
                pendingInstall = pendingPluginInstall?.manifest,
                onConfirmInstall = {
                    pendingPluginInstall?.let { pluginPackage ->
                        pendingPluginInstall = null
                        runPluginOperation { pluginHost.install(pluginPackage) }
                    }
                },
                onDismissInstall = { pendingPluginInstall = null },
                onReload = { runPluginOperation(pluginHost::reload) },
                onSafeMode = { enabled -> runPluginOperation { pluginHost.setSafeMode(enabled) } },
                onEnabled = { pluginId, enabled ->
                    runPluginOperation { pluginHost.setEnabled(pluginId, enabled) }
                },
                onUninstall = { pluginId -> runPluginOperation { pluginHost.uninstall(pluginId) } },
                onRunCommand = ::runCommand,
                onAssignRenderer = { rendererScope, targetId, rendererId ->
                    updateRendererAssignment(rendererScope, targetId, rendererId)
                },
                onRemoveRenderer = { rendererScope, targetId ->
                    updateRendererAssignment(rendererScope, targetId, null)
                },
                onLoadLogs = { pluginId ->
                    withContext(Dispatchers.Default) { pluginHost.logs(pluginId) }
                },
            )
            destination == CollectionDestination.Options && isDesktopApp -> DesktopOptionsScreen(
                showAdvanced = showAdvancedOptions,
                onShowAdvancedChange = changeShowAdvancedOptions,
                deckNames = availableDeckNames,
                optionsByDeck = effectiveOptionsByDeck,
                syncing = working,
                schedulerProfile = schedulerProfile,
                studyDayPolicy = studyDayPolicy,
                schedulerOptimizer = schedulerOptimizer,
                deckPresets = localContent.deckPresets,
                signedIn = token != null,
                initialDeckName = preferredOptionsDeck,
                initialSection = optionsSection,
                onDecks = openDecks,
                onAdd = openAdd,
                onBrowse = openBrowse,
                onSync = openSync,
                onCommands = { showCommandPalette = true },
                onPlugins = openPlugins.takeIf { externalPluginsEnabled },
                onSave = { deckName, options ->
                    try {
                        val saved = withContext(Dispatchers.Default) {
                            store.saveDeckOptions(deckName, options) to store.loadLocalReviews(nowMillis)
                        }
                        localContent = saved.first
                        localReviews = saved.second
                        null
                    } catch (exception: Exception) {
                        exception.message ?: "Could not save deck options"
                    }
                },
                onApplyAccountProfile = applyAccountSchedulerProfile,
                schedulerSwitch = schedulerSwitch,
                onApplyCloudProfile = applyCloudSchedulerProfile,
                rwkvModel = actions.rwkvModel.takeIf { token != null },
                onSaveStudyDayPolicy = saveStudyDayPolicy,
                onStartOptimization = startSchedulerOptimization,
                onCancelOptimization = cancelSchedulerOptimization,
                onApplyOptimizerCandidate = applySchedulerOptimizerCandidate,
                onDiscardOptimizerCandidate = discardSchedulerOptimizerCandidate,
                onAssignPreset = assignPreset,
                onCreatePreset = createPreset,
                onClonePreset = clonePreset,
                onRenamePreset = renamePreset,
                onDeletePreset = deletePreset,
            )
            destination == CollectionDestination.Options -> MobileOptionsScreen(
                showAdvanced = showAdvancedOptions,
                onShowAdvancedChange = changeShowAdvancedOptions,
                deckNames = availableDeckNames,
                optionsByDeck = effectiveOptionsByDeck,
                syncing = working,
                schedulerProfile = schedulerProfile,
                studyDayPolicy = studyDayPolicy,
                schedulerOptimizer = schedulerOptimizer,
                deckPresets = localContent.deckPresets,
                signedIn = token != null,
                initialDeckName = preferredOptionsDeck,
                initialSection = optionsSection,
                onDecks = openDecks,
                onBrowse = openBrowse,
                onAdd = openAdd,
                onSyncLog = openSync,
                onSyncNow = requestSync,
                onPlugins = openPlugins.takeIf { externalPluginsEnabled },
                onSave = { deckName, options ->
                    try {
                        val saved = withContext(Dispatchers.Default) {
                            store.saveDeckOptions(deckName, options) to store.loadLocalReviews(nowMillis)
                        }
                        localContent = saved.first
                        localReviews = saved.second
                        null
                    } catch (exception: Exception) {
                        exception.message ?: "Could not save deck options"
                    }
                },
                onApplyAccountProfile = applyAccountSchedulerProfile,
                schedulerSwitch = schedulerSwitch,
                onApplyCloudProfile = applyCloudSchedulerProfile,
                rwkvModel = actions.rwkvModel.takeIf { token != null },
                onSaveStudyDayPolicy = saveStudyDayPolicy,
                onStartOptimization = startSchedulerOptimization,
                onCancelOptimization = cancelSchedulerOptimization,
                onApplyOptimizerCandidate = applySchedulerOptimizerCandidate,
                onDiscardOptimizerCandidate = discardSchedulerOptimizerCandidate,
                onAssignPreset = assignPreset,
                onCreatePreset = createPreset,
                onClonePreset = clonePreset,
                onRenamePreset = renamePreset,
                onDeletePreset = deletePreset,
            )
            activeDeck != null && isDesktopApp && !desktopStudyStarted -> DesktopDeckOverviewScreen(
                deck = activeDeck,
                syncing = working,
                onDecks = { selectedDeck = null },
                onSync = openSync,
                onAdd = openAdd,
                onBrowse = openBrowse,
                onOptions = openOptions,
                onStudy = { desktopStudyStarted = true },
                onShowWaiting = {
                    initialBrowseQuery = browseQualifier("deck", activeDeck.name) + " is:waiting"
                    destination = destination.navigate(CollectionNavigationAction.OpenBrowse)
                },
            )
            activeDeck != null && !activeDeck.queueLoaded -> DeckQueueLoadingScreen(
                deckName = activeDeck.name,
                onBack = {
                    selectedDeck = null
                    desktopStudyStarted = false
                },
            )
            activeDeck != null -> ReviewScreen(
                deck = activeDeck,
                syncing = working,
                canUndo = localReviews.lastReviewDeck?.isDeckOrDescendantOf(activeDeck.id) == true,
                options = effectiveOptionsByDeck[activeDeck.id] ?: accountDeckOptions,
                schedules = localReviews.schedules,
                dueDateOverrides = localReviews.dueDateOverrides,
                studyDayPolicy = localReviews.studyDayPolicy,
                loadCardInfo = loadCardInfo@{ cardId ->
                    val card = displayCollection.cards[cardId] ?: return@loadCardInfo null
                    val recentReviews = withContext(Dispatchers.Default) {
                        store.loadRecentCardReviewHistory(card)
                    }
                    buildReviewCardInfo(
                        cardId = cardId,
                        collection = displayCollection,
                        localReviews = localReviews,
                        effectiveFlags = localContent.cardFlags,
                        options = displayCollection.effectiveDeckOptions(
                            card.deckName,
                            localContent.deckOptions,
                            accountDeckOptions,
                        ),
                        schedulerProfileVersion = schedulerProfile.local.version,
                        cloudSchedulerProfileVersion = schedulerProfile.cloud?.version,
                        schedulerProfileStatus = schedulerProfile.syncStatus.cardInfoLabel,
                        recentReviews = recentReviews,
                    )?.copy(waitingFor = cardPrerequisites.waitingLabel(cardId))
                },
                loadMedia = store::loadDownloadedMedia,
                onSync = if (isDesktopApp) openSync else requestSync,
                onAdd = openAdd,
                onBrowse = openBrowse,
                onOptions = openOptions,
                noteEditTarget = { cardId -> displayCollection.noteEditTarget(cardId) },
                hardCardWordsSource = HardCardWordsSource { noteGuid ->
                    wordsHost.hardCardWords(noteGuid, displayCollection, localReviews.schedules)
                },
                onSaveNoteEdit = { edit ->
                    try {
                        localContent = withContext(Dispatchers.Default) {
                            store.updateNoteFields(edit.noteGuid, edit.fields, edit.tags)
                        }
                        null
                    } catch (exception: Exception) {
                        exception.message ?: "Could not update the note"
                    }
                },
                onEditAttach = { media ->
                    val saved = withContext(Dispatchers.Default) {
                        store.saveMediaAttachment(media.filename, media.mimeType, media.bytes)
                    }
                    localContent = saved.content
                    saved.filename
                },
                onCardFlagged = { cardId, flag ->
                    try {
                        localContent = withContext(Dispatchers.Default) {
                            store.setCardFlag(cardId, flag)
                        }
                        null
                    } catch (exception: Exception) {
                        exception.message ?: "Could not save the card flag"
                    }
                },
                onCardBuried = { cardId ->
                    try {
                        localReviews = withContext(Dispatchers.Default) {
                            store.buryCard(cardId)
                        }
                        null
                    } catch (exception: Exception) {
                        exception.message ?: "Could not bury the card"
                    }
                },
                onNoteMarked = { cardId, marked ->
                    val card = displayCollection.cards[cardId]
                    if (card == null) {
                        "This card is no longer in the collection"
                    } else {
                        try {
                            localContent = withContext(Dispatchers.Default) {
                                store.setNoteMarked(card.noteGuid, marked)
                            }
                            null
                        } catch (exception: Exception) {
                            exception.message ?: "Could not update the note mark"
                        }
                    }
                },
                onNoteBuried = { cardId ->
                    val card = displayCollection.cards[cardId]
                    if (card == null) {
                        "This card is no longer in the collection"
                    } else {
                        try {
                            localReviews = withContext(Dispatchers.Default) {
                                store.buryNote(card.noteGuid)
                            }
                            null
                        } catch (exception: Exception) {
                            exception.message ?: "Could not bury the note"
                        }
                    }
                },
                onCardReset = { cardId ->
                    try {
                        localReviews = withContext(Dispatchers.Default) {
                            store.resetCard(cardId)
                        }
                        null
                    } catch (exception: Exception) {
                        exception.message ?: "Could not reset the card"
                    }
                },
                onCardDueDateSet = { cardId, dueAtMillis ->
                    try {
                        localReviews = withContext(Dispatchers.Default) {
                            store.setCardDueDate(cardId, dueAtMillis)
                        }
                        null
                    } catch (exception: Exception) {
                        exception.message ?: "Could not set the due date"
                    }
                },
                onCardSuspended = { cardId ->
                    val card = displayCollection.cards[cardId]
                    if (card == null) {
                        "This card is no longer in the collection"
                    } else {
                        try {
                            localContent = withContext(Dispatchers.Default) {
                                store.setCardsStudyState(listOf(card), CardStudyState.Suspended)
                            }
                            null
                        } catch (exception: Exception) {
                            exception.message ?: "Could not suspend the card"
                        }
                    }
                },
                onNoteSuspended = { cardId ->
                    val card = displayCollection.cards[cardId]
                    if (card == null) {
                        "This card is no longer in the collection"
                    } else {
                        try {
                            val noteCards = displayCollection.cards.values
                                .filter { it.noteGuid.isNotEmpty() && it.noteGuid == card.noteGuid }
                                .ifEmpty { listOf(card) }
                            localContent = withContext(Dispatchers.Default) {
                                store.setCardsStudyState(noteCards, CardStudyState.Suspended)
                            }
                            null
                        } catch (exception: Exception) {
                            exception.message ?: "Could not suspend the note"
                        }
                    }
                },
                onNoteCopied = { cardId ->
                    val card = displayCollection.cards[cardId]
                    if (card == null) {
                        "This card is no longer in the collection"
                    } else {
                        try {
                            localContent = withContext(Dispatchers.Default) {
                                store.createNoteCopy(card.noteGuid).content
                            }
                            null
                        } catch (exception: Exception) {
                            exception.message ?: "Could not create the note copy"
                        }
                    }
                },
                onNoteDeleted = { cardId ->
                    val card = displayCollection.cards[cardId]
                    if (card == null) {
                        "This card is no longer in the collection"
                    } else {
                        try {
                            val updated = withContext(Dispatchers.Default) {
                                store.deleteLocalNote(card.noteGuid) to store.loadLocalReviews()
                            }
                            localContent = updated.first
                            localReviews = updated.second
                            null
                        } catch (exception: Exception) {
                            exception.message ?: "Could not delete the note"
                        }
                    }
                },
                previewSchedule = { cardId, rating, reviewedAtMillis ->
                    displayCollection.cards[cardId]?.let { card ->
                        FsrsScheduler.review(
                            card = card.copy(scheduling = JsonObject(emptyMap())),
                            previous = localReviews.schedules[cardId],
                            rating = rating,
                            reviewedAtMillis = reviewedAtMillis,
                            serverLastReviewAtMillis = null,
                            options = effectiveOptionsByDeck[activeDeck.id] ?: accountDeckOptions,
                        ).alignedToStudyDay(studyDayPolicy)
                    }
                },
                onCardReviewed = { cardId, rating, durationMillis ->
                    val syncCard = displayCollection.cards[cardId]
                    if (syncCard == null) {
                        error = "This card is no longer in the collection"
                        null
                    } else {
                        try {
                            val previousReviews = localReviews
                            val updated = withContext(Dispatchers.Default) {
                                store.recordReviewIncrementally(
                                    syncCard,
                                    rating,
                                    currentSnapshot = previousReviews,
                                    options = effectiveOptionsByDeck[activeDeck.id] ?: accountDeckOptions,
                                    durationMillis = durationMillis,
                                ) to store.loadSchedulerOptimizer()
                            }
                            localReviews = updated.first.snapshot
                            schedulerOptimizer = updated.second
                            completedReviewEvents.trySend(rating)
                            updated.first.schedule
                        } catch (exception: Exception) {
                            error = exception.message ?: "Could not save the review"
                            null
                        }
                    }
                },
                onUndo = {
                    localReviews.lastReviewDeck
                        ?.takeIf { it.isDeckOrDescendantOf(activeDeck.id) }
                        ?.let { undoReview(it) }
                },
                onBack = {
                    // The deck list shows this review's finished cards at once; the stats reload just after.
                    reviewedDay?.let { (deck, day) -> studyStats = studyStats?.withDeckDay(deck, day) }
                    reviewedDay = null
                    selectedDeck = null
                    desktopStudyStarted = false
                },
                today = studyStats?.deckStreaks?.get(activeDeck.id),
                onDayDone = { day -> reviewedDay = activeDeck.id to day },
            )
            else -> DeckListScreen(
                decks = visibleDecks,
                loading = decksLoading || !restored,
                signedIn = token != null,
                syncing = working || !restored,
                syncMessage = error ?: syncMessage,
                syncMessageIsError = error != null,
                storageFull = storageFull,
                studiedToday = localReviews.reviewedToday,
                studiedMillisToday = localReviews.studiedMillisToday,
                localCardCount = localContent.cardCount,
                syncSummary = syncSummary,
                canUndo = localReviews.canUndo,
                collapsedDeckIds = collapsedDeckIds,
                onDeckCollapsedChange = { deckId, collapsed ->
                    val otherDeckIds = collapsedDeckIds.filterNot { it.equals(deckId, ignoreCase = true) }.toSet()
                    collapsedDeckIds = if (collapsed) otherDeckIds + deckId else otherDeckIds
                    scope.launch {
                        try {
                            withContext(Dispatchers.Default) { store.setDeckCollapsed(deckId, collapsed) }
                        } catch (exception: Exception) {
                            collapsedDeckIds = withContext(Dispatchers.Default) { store.loadCollapsedDeckIds() }
                            error = exception.message ?: "Could not save the deck-list layout"
                        }
                    }
                },
                confirmBeforeUndo = localReviews.lastReviewDeck?.let { deckName ->
                    effectiveOptionsByDeck[deckName]?.confirmBeforeUndo
                } ?: true,
                onAdd = openAdd,
                onCreateDeck = { name ->
                    try {
                        localContent = withContext(Dispatchers.Default) { store.createLocalDeck(name) }
                        null
                    } catch (exception: Exception) {
                        exception.message ?: "Could not create the deck"
                    }
                },
                deckManagement = DeckManagementActions(
                    onAddCards = { deckName ->
                        preferredAddDeck = deckName
                        destination = destination.navigate(CollectionNavigationAction.OpenAdd)
                    },
                    onBrowseCards = { deckName ->
                        initialBrowseQuery = browseQualifier("deck", deckName)
                        destination = destination.navigate(CollectionNavigationAction.OpenBrowse)
                    },
                    onOptions = { deckName ->
                        preferredOptionsDeck = deckName
                        destination = destination.navigate(CollectionNavigationAction.OpenOptions)
                    },
                    onExport = interchangeUiState::requestExport,
                    onRename = { oldName, newName ->
                        try {
                            val updated = withContext(Dispatchers.Default) {
                                Triple(
                                    store.renameLocalDeck(oldName, newName),
                                    store.loadLocalReviews(),
                                    store.loadPluginRendererAssignments(),
                                )
                            }
                            localContent = updated.first
                            localReviews = updated.second
                            pluginRendererAssignments = updated.third
                            null
                        } catch (exception: Exception) {
                            exception.message ?: "Could not rename the deck"
                        }
                    },
                    onDelete = { deckName ->
                        try {
                            val updated = withContext(Dispatchers.Default) {
                                Triple(
                                    store.deleteLocalDeck(deckName),
                                    store.loadLocalReviews(),
                                    store.loadPluginRendererAssignments(),
                                )
                            }
                            localContent = updated.first
                            localReviews = updated.second
                            pluginRendererAssignments = updated.third
                            null
                        } catch (exception: Exception) {
                            exception.message ?: "Could not delete the deck"
                        }
                    },
                ),
                onBrowse = openBrowse,
                onOptions = openOptions,
                onImportFile = {
                    interchangeUiState.requestImport(scope, interchangeDocuments) { error = it }
                },
                onExportCollection = { interchangeUiState.requestExport(null) },
                onUndo = {
                    val deckName = localReviews.lastReviewDeck
                    if (deckName != null && !working) {
                        working = true
                        scope.launch {
                            undoReview(deckName)
                            working = false
                        }
                    }
                },
                onOpenDeck = { deck ->
                    if (deck.toStudy > 0) {
                        selectedDeck = deck
                        desktopStudyStarted = !isDesktopApp
                    }
                },
                onSignIn = {
                    error = null
                    showSignIn = true
                },
                onSync = requestSync,
                onOpenSync = openSync,
                onSwitchAccount = actions.signOut,
                onSignOut = accountDeviceActions.signOut,
                onRemoveFromDevice = accountDeviceActions.removeFromDevice,
                onDeleteKelmaAccount = accountDeviceActions.deleteKelmaAccount,
                activeAccountUsername = accountDeviceActions.username,
                activeAccountServer = accountDeviceActions.endpoint,
                studyPaceMillis = localReviews.studyPace.millisPerAnswer,
                onHelp = { state.showHelp.value = true },
                onTryStarterDeck = onboardingFlows?.let { it::tryStarterDeck }?.takeUnless { StarterDeck.isIn(displayCollection) },
                deckStreaks = studyStats?.deckStreaks.orEmpty(),
            )
        }
        CollectionInterchangeHost(
            uiState = interchangeUiState,
            deckNames = availableDeckNames,
            collection = displayCollection,
            localContent = localContent,
            localReviews = localReviews,
            defaultDeckOptions = schedulerProfile.local.settings.asDeckOptions(),
            nowMillis = nowMillis,
            store = store,
            documents = interchangeDocuments,
            service = interchangeService,
            onImported = { imported ->
                localContent = imported.content
                localReviews = imported.reviews
                schedulerOptimizer = imported.optimizer
            },
            onMessage = { message ->
                error = null
                syncMessage = message
            },
        )
        syncConflicts.firstOrNull()?.let { conflict ->
            SyncConflictDialog(
                conflict = conflict,
                onKeepLocal = if (conflict.kind == "review") null else {
                    { resolveSyncConflict(conflict, true) }
                },
                onUseServer = { resolveSyncConflict(conflict, false) },
            )
        }
        pathAdding?.question?.let { PathQuestionDialog(it) }
        if (state.showHelp.value && onboardingFlows != null) {
            HelpDialog(
                onboardingFlows.helpActions(StarterDeck.isIn(displayCollection), rememberOpenAssistantHelp()),
                onDismiss = { state.showHelp.value = false },
            )
        }
        if (isDesktopApp && showCommandPalette) {
            CommandPalette(
                commands = paletteCommands,
                runningCommandId = runningCommandId,
                message = commandMessage,
                onInvoke = ::runCommand,
                onDismiss = { showCommandPalette = false; commandMessage = null },
            )
        }
        }
        }
    }

}

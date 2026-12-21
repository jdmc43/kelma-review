package tech.kelma.app

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy

/** Shared mutable session state used by the workflow coordinator and screen host. */
internal class AppState {
    val token = mutableStateOf<String?>(null)
    val collection = mutableStateOf(SyncedCollection())
    val localContent = mutableStateOf(LocalContentSnapshot())
    val localReviews = mutableStateOf(LocalReviewSnapshot(), referentialEqualityPolicy())
    val schedulerProfile = mutableStateOf(SchedulerProfileState())
    val studyDayPolicy = mutableStateOf(AccountStudyDayPolicy.systemDefault())
    val schedulerOptimizer = mutableStateOf(SchedulerOptimizerState())
    val pluginHost = mutableStateOf(PluginHostState())
    val pluginRendererAssignments = mutableStateOf(PluginRendererAssignmentState())
    val pluginRenderedCards = mutableStateOf<Map<Long, PluginRenderedCard>>(emptyMap())
    /** Null until loaded for this account: Stats then waits instead of showing zeros. */
    val studyStats = mutableStateOf<StudyStats?>(null)
    val collapsedDeckIds = mutableStateOf<Set<String>>(emptySet())
    val nowMillis = mutableLongStateOf(currentEpochMillis())
    val selectedDeck = mutableStateOf<DeckSummary?>(null)
    val desktopStudyStarted = mutableStateOf(false)
    val destination = mutableStateOf(CollectionDestination.Decks)
    val preferredAddDeck = mutableStateOf<String?>(null)
    val preferredOptionsDeck = mutableStateOf<String?>(null)
    /** The part of Options to show when it opens (from the assistant or a help topic); reset by the next Options. */
    val optionsSection = mutableStateOf<OptionsSectionId?>(null)
    val notetypeTarget = mutableStateOf(NotetypeTarget(null))
    /** The note type Add had open when it went to the Note types screen. */
    val preferredAddNotetype = mutableStateOf<Long?>(null)

    /** A note a plugin asked the Add screen to show, until the screen has applied it. */
    val pendingAddPrefill = mutableStateOf<AddPrefill?>(null)
    val initialBrowseQuery = mutableStateOf("")
    val showSignIn = mutableStateOf(false)
    /** Continue with Apple / Google: the providers kelma.tech offers, and Apple's hidden email waiting on a choice. */
    val providersOffered = mutableStateOf<Set<SignInProvider>>(emptySet())
    val providerPending = mutableStateOf<String?>(null)
    val working = mutableStateOf(false)
    val error = mutableStateOf<String?>(null)
    val accountAccessMessage = mutableStateOf<String?>(null)
    val syncMessage = mutableStateOf<String?>(null)
    /** KelmaSync refused new media at the last sync: the account's storage is full. */
    val storageFull = mutableStateOf<KelmaStorageFull?>(null)
    val syncConflicts = mutableStateOf<List<SyncUploadConflict>>(emptyList())
    val syncLogs = mutableStateOf<List<SyncLogEntry>>(emptyList())
    val restored = mutableStateOf(false)
    /** "How do you want to start?" is showing (a new install, or opened from Help). */
    val firstRun = mutableStateOf(false)
    val showHelp = mutableStateOf(false)

    fun clearDisplayedAccount() {
        token.value = null
        collection.value = SyncedCollection()
        localContent.value = LocalContentSnapshot()
        localReviews.value = LocalReviewSnapshot()
        schedulerProfile.value = SchedulerProfileState()
        studyDayPolicy.value = AccountStudyDayPolicy.systemDefault()
        schedulerOptimizer.value = SchedulerOptimizerState()
        pluginRendererAssignments.value = PluginRendererAssignmentState()
        pluginRenderedCards.value = emptyMap()
        studyStats.value = null
        collapsedDeckIds.value = emptySet()
        selectedDeck.value = null
        desktopStudyStarted.value = false
        destination.value = destination.value.navigate(CollectionNavigationAction.OpenDecks)
        accountAccessMessage.value = null
        storageFull.value = null
        syncConflicts.value = emptyList()
        syncLogs.value = emptyList()
    }
}

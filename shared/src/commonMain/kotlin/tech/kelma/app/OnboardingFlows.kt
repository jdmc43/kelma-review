package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The open collection's onboarding, kept in step with the app: it reads the preferences when a collection
 * opens and after each sync, asks "How do you want to start?" on a new install, gives an account the answer
 * the device got before sign-in, and shares changes with the account's other clients soon after they happen
 * (and with every sync).
 */
@Composable
internal fun rememberOnboarding(
    store: PersistentCollectionStore,
    state: AppState,
    accountRegistry: LocalAccountRegistry,
    syncClient: KelmaSyncService,
): OnboardingHost {
    val scope = rememberCoroutineScope()
    val changes = remember(store) { Channel<Unit>(Channel.CONFLATED) }
    val onboarding = remember(store) {
        OnboardingHost(
            scope = scope,
            load = { withContext(Dispatchers.Default) { store.preferences.load() } },
            save = { values -> withContext(Dispatchers.Default) { store.preferences.set(values) } },
            onChanged = { changes.trySend(Unit) },
            onFailure = { failure -> state.error.value = "Could not save your progress: ${failure.message ?: "unknown error"}" },
        )
    }
    val restored by state.restored
    val serverTime = state.collection.value.serverTime
    suspend fun share() {
        val token = state.token.value ?: return
        try {
            syncAccountPreferences(syncClient, store.preferences, token, state.collection.value.capabilities)
                ?.let { onboarding.reload() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Still pending on this device, so the next sync sends it; the sync activity says why it waited.
            val note = SyncProgress(SyncLogLevel.Warning, "PREFERENCES", "Guided review and tip progress will sync later: ${failure.message}")
            state.syncLogs.value = withContext(Dispatchers.Default) { store.appendSyncLog(note) }
        }
    }
    // Every sync has shared the preferences already: read them again.
    LaunchedEffect(onboarding, serverTime) { if (restored) onboarding.reload() }
    LaunchedEffect(onboarding, restored) {
        if (!restored) return@LaunchedEffect
        onboarding.reload()
        val signedIn = state.token.value != null
        val deviceChoice = accountRegistry.startChoice()
        if (signedIn && deviceChoice != null) onboarding.adoptStart(deviceChoice)
        val newInstall = deviceChoice == null && !signedIn && accountRegistry.accounts().isEmpty() &&
            state.collection.value.cards.isEmpty() && state.localContent.value.cardCount == 0
        if (newInstall) state.firstRun.value = true
        // Signed in: take what the account's other devices did since this one last synced.
        if (signedIn) share()
    }
    LaunchedEffect(onboarding) {
        for (change in changes) {
            delay(PreferenceShareDelayMillis)
            share()
        }
    }
    return onboarding
}

private const val PreferenceShareDelayMillis = 1_500L

/** What first run, Help and the empty deck list do; built by the screen host from the app's actions. */
internal class OnboardingFlows(
    private val state: AppState,
    private val store: PersistentCollectionStore,
    private val scope: CoroutineScope,
    private val accountRegistry: LocalAccountRegistry,
    private val onboarding: OnboardingHost,
    private val importFile: () -> Unit,
) {
    val firstRunActions = FirstRunActions(
        // Lemmas asks which language, then offers its path; the guided review comes with the first card studied.
        onLanguage = {
            choose(StartChoice.New)
            state.destination.value = state.destination.value.navigate(CollectionNavigationAction.OpenWords)
        },
        onNew = {
            choose(StartChoice.New)
            addStarterDeckAndStudy()
        },
        onImmersion = {
            choose(StartChoice.Immersion)
            signInIfNeeded()
        },
        onAnkiImport = {
            choose(StartChoice.Anki)
            importFile()
        },
        onAnkiAddon = {
            choose(StartChoice.Anki)
            signInIfNeeded()
        },
        onSkip = { choose(StartChoice.Skipped) },
    )

    fun helpActions(hasStarterDeck: Boolean, openAssistant: (() -> Unit)?) = HelpActions(
        onStartQuestion = {
            leaveReview()
            state.firstRun.value = true
        },
        onGuidedReview = { startGuidedReview(hasStarterDeck) },
        onShowTipsAgain = {
            onboarding.resetTips()
            state.syncMessage.value = "Tips will show again, once each."
        },
        onAddStarterDeck = ::tryStarterDeck.takeUnless { hasStarterDeck },
        onAskAssistant = openAssistant,
    )

    /** Help's and the assistant's guided review, from its first step: on the starter deck now, else at the next study. */
    fun startGuidedReview(hasStarterDeck: Boolean) {
        onboarding.restartTour()
        if (hasStarterDeck) studyStarterDeck() else state.syncMessage.value = "The guided review starts the next time you study."
    }

    /** The empty deck list's and Help's starter deck: added once, opened in the reviewer, guided if never guided. */
    fun tryStarterDeck() {
        onboarding.startTourIfNew()
        addStarterDeckAndStudy()
    }

    private fun choose(choice: StartChoice) {
        onboarding.chooseStart(choice)
        accountRegistry.setStartChoice(choice)
        state.firstRun.value = false
    }

    private fun signInIfNeeded() {
        if (state.token.value == null) {
            state.error.value = null
            state.showSignIn.value = true
        }
    }

    private fun addStarterDeckAndStudy() {
        scope.launch {
            try {
                val image = StarterDeck.image()
                state.localContent.value = withContext(Dispatchers.Default) {
                    if (StarterDeck.isIn(store.loadDisplayedCollection())) store.loadLocalContent() else store.addStarterDeck(image)
                }
                studyStarterDeck()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state.error.value = "Could not add the starter deck: ${failure.message ?: "unknown error"}"
            }
        }
    }

    /** Opens the starter deck straight in the reviewer (desktop skips its overview), as Browse's Study does. */
    private fun studyStarterDeck() {
        state.selectedDeck.value = DeckSummary(
            id = StarterDeck.DeckName,
            name = StarterDeck.DeckName,
            cards = emptyList(),
            newCount = 0,
            learningCount = 0,
            dueCount = 0,
            queueLoaded = false,
        )
        state.desktopStudyStarted.value = true
        state.destination.value = state.destination.value.navigate(CollectionNavigationAction.OpenDecks)
    }

    private fun leaveReview() {
        state.selectedDeck.value = null
        state.desktopStudyStarted.value = false
        state.destination.value = state.destination.value.navigate(CollectionNavigationAction.OpenDecks)
    }
}

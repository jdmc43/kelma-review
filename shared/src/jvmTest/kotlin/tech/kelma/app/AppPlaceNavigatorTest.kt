package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

/** A place opens through the app's own actions, then sets what that screen should show. */
class AppPlaceNavigatorTest {
    private val state = AppState()
    private val opened = mutableListOf<String>()
    private val navigator = AppPlaceNavigator(
        state,
        recordingActions(state, opened),
        openNotetypes = { target -> opened += "note types ${target.notetypeId}" },
        importFile = { opened += "import" },
        startTour = { opened += "tour" },
    )

    @Test
    fun optionsOpenForTheNamedDeckOrTheOneBeingStudied() {
        state.selectedDeck.value = DeckSummary(id = "Spanish", name = "Spanish", cards = emptyList(), newCount = 0, learningCount = 0, dueCount = 0)
        navigator.open(AppPlace.Options("daily-limits", "German"))
        assertEquals(CollectionDestination.Options, state.destination.value)
        assertEquals("German", state.preferredOptionsDeck.value)
        navigator.open(AppPlace.Options("retention"))
        assertEquals("Spanish", state.preferredOptionsDeck.value, "without a deck: the deck being studied, as Options does")
    }

    @Test
    fun browseAddAndTheOtherPlacesUseTheirScreens() {
        navigator.open(AppPlace.Browse("is:waiting deck:German"))
        assertEquals(CollectionDestination.Browse to "is:waiting deck:German", state.destination.value to state.initialBrowseQuery.value)
        navigator.open(AppPlace.Add("Spanish::Verbs"))
        assertEquals(CollectionDestination.Add to "Spanish::Verbs", state.destination.value to state.preferredAddDeck.value)
        navigator.open(AppPlace.NoteTypes(7L, "Vocab"))
        navigator.open(AppPlace.Stats)
        navigator.open(AppPlace.SyncLog)
        navigator.open(AppPlace.Import)
        navigator.open(AppPlace.Tutorial)
        assertEquals(listOf("browse", "add", "note types 7", "stats", "sync", "import", "tour"), opened)
    }
}

/** The app's actions as App.kt implements the screen ones (destination plus what it resets); the rest do nothing. */
private fun recordingActions(state: AppState, opened: MutableList<String>) = AppContentActions(
    undoReview = { null },
    requestSync = {},
    redownloadCollection = {},
    signIn = { _, _, _ -> },
    registerAccount = { _, _ -> },
    requestPasswordReset = {},
    clearAccountAccessFeedback = {},
    selectAccount = {},
    signOut = {},
    openDecks = { state.destination.value = CollectionDestination.Decks },
    openAdd = {
        opened += "add"
        state.preferredAddDeck.value = null
        state.destination.value = CollectionDestination.Add
    },
    openBrowse = {
        opened += "browse"
        state.initialBrowseQuery.value = ""
        state.destination.value = CollectionDestination.Browse
    },
    openOptions = {
        state.preferredOptionsDeck.value = state.selectedDeck.value?.id
        state.destination.value = CollectionDestination.Options
    },
    openPlugins = {},
    openStats = { opened += "stats" },
    openSync = { opened += "sync" },
    assignPreset = { _, _ -> null },
    createPreset = { _, _, _ -> null },
    clonePreset = { _, _, _ -> null },
    renamePreset = { _, _ -> null },
    deletePreset = { null },
    applyAccountSchedulerProfile = { _, _ -> null },
    schedulerSwitch = SchedulerSwitchActions(),
    applyCloudSchedulerProfile = { null },
    saveStudyDayPolicy = { _, _ -> null },
    startSchedulerOptimization = {},
    cancelSchedulerOptimization = {},
    applySchedulerOptimizerCandidate = { null },
    discardSchedulerOptimizerCandidate = { null },
    setPluginRendererAssignment = { _, _, _ -> null },
    resolveSyncConflict = { _, _ -> },
)

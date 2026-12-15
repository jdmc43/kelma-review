package tech.kelma.app

internal enum class CollectionDestination {
    Decks,
    Add,
    Browse,
    Options,
    Plugins,
    Stats,
    Words,
    Sync,
    Assistant,
    NoteTypes,
}

internal enum class CollectionNavigationAction {
    OpenDecks,
    OpenAdd,
    OpenBrowse,
    OpenOptions,
    OpenPlugins,
    OpenStats,
    OpenWords,
    OpenSync,
    OpenAssistant,
    OpenNoteTypes,
}

/** A single destination replaces stack-like combinations of independent visibility flags. */
internal fun CollectionDestination.navigate(action: CollectionNavigationAction): CollectionDestination = when (action) {
    CollectionNavigationAction.OpenDecks -> CollectionDestination.Decks
    CollectionNavigationAction.OpenAdd -> CollectionDestination.Add
    CollectionNavigationAction.OpenBrowse -> CollectionDestination.Browse
    CollectionNavigationAction.OpenOptions -> CollectionDestination.Options
    CollectionNavigationAction.OpenPlugins -> CollectionDestination.Plugins
    CollectionNavigationAction.OpenStats -> CollectionDestination.Stats
    CollectionNavigationAction.OpenWords -> CollectionDestination.Words
    CollectionNavigationAction.OpenSync -> CollectionDestination.Sync
    CollectionNavigationAction.OpenAssistant -> CollectionDestination.Assistant
    CollectionNavigationAction.OpenNoteTypes -> CollectionDestination.NoteTypes
}

/**
 * Takes the learner to an [AppPlace]: an assistant proposal's "Open" and the help topics' buttons. Screens open
 * through the app's own actions, so a place behaves exactly like the toolbar or tab that leads there.
 */
internal class AppPlaceNavigator(
    private val state: AppState,
    private val actions: AppContentActions,
    private val openNotetypes: (NotetypeTarget) -> Unit,
    private val importFile: () -> Unit,
    private val startTour: () -> Unit,
) {
    fun open(place: AppPlace) {
        when (place) {
            is AppPlace.Options -> {
                actions.openOptions()
                place.deck?.let { state.preferredOptionsDeck.value = it }
                state.optionsSection.value = place.sectionId
            }
            is AppPlace.Browse -> {
                actions.openBrowse()
                state.initialBrowseQuery.value = place.query
            }
            is AppPlace.Add -> {
                actions.openAdd()
                state.preferredAddDeck.value = place.deck
                if (place.notetypeId != null || place.fields.isNotEmpty() || place.tags.isNotEmpty()) {
                    state.pendingAddPrefill.value = AddPrefill(place.deck, place.notetypeId, place.fields, place.tags)
                }
            }
            is AppPlace.NoteTypes -> openNotetypes(NotetypeTarget(place.notetypeId))
            AppPlace.Stats -> actions.openStats()
            AppPlace.SyncLog -> actions.openSync()
            AppPlace.Import -> importFile()
            AppPlace.Tutorial -> startTour()
        }
    }

    /**
     * The deck list, or deck [name] as choosing it there does: its overview, or ([study]) its review. Phones have no
     * overview and study it. Its queue loads once it shows.
     */
    fun openDeck(name: String?, study: Boolean) {
        actions.openDecks()
        if (name == null) return
        state.selectedDeck.value = DeckSummary(name, name, emptyList(), 0, 0, 0, queueLoaded = false)
        state.desktopStudyStarted.value = study || !isDesktopApp
    }
}

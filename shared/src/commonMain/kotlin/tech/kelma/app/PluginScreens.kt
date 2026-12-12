package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update

// How Kelma's screens meet plugins: each screen tells PluginUi what it shows while it shows, and carries out what
// plugins ask of it with its own actions (the reviewer answers as its buttons do).

/** The app's [PluginUi], for the screens that tell plugins what they show; null where plugins don't run. */
internal val LocalPluginUi = staticCompositionLocalOf<PluginUi?> { null }

/** What the screens show plugins now. [screen] is named as plugin commands name it (`decks`, `review`, `add`, …). */
internal data class PluginShown(
    val screen: String = "decks",
    /** Browse's selected card, while Browse shows. */
    val browseSelection: Long? = null,
    val reviewer: PluginReviewerView? = null,
)

/** The reviewer while it shows: its deck, the card it shows (none when it waits or is done), and which side. */
internal data class PluginReviewerView(
    val deck: String,
    val cardId: Long?,
    val answerShown: Boolean,
    val canUndo: Boolean,
)

/** What plugins ask of the app beyond opening places. */
internal sealed interface PluginRequest {
    /** Fill in the open Add screen. */
    data class FillAdd(val note: AddPrefill) : PluginRequest

    /** The import dialog for this file. */
    data class Import(val document: InterchangeDocument) : PluginRequest

    /** The deck list, or a deck: its overview, or ([study]) its review. */
    data class OpenDeck(val name: String?, val study: Boolean = false) : PluginRequest

    data object Quit : PluginRequest

    /** What the reviewer's own controls do. */
    sealed interface Reviewer : PluginRequest {
        data object ShowQuestion : Reviewer

        data object ShowAnswer : Reviewer

        data class Answer(val rating: Rating) : Reviewer

        data object RestartTimer : Reviewer

        data object ReplayAudio : Reviewer

        data object Undo : Reviewer
    }
}

/** Browse tells plugins its selected card, and selects the card a plugin asks for (as a click on its row would). */
@Composable
internal fun PluginBrowseHook(selectedCardId: Long?, select: (Long) -> Unit) {
    val ui = LocalPluginUi.current ?: return
    val currentSelect by rememberUpdatedState(select)
    SideEffect { ui.shown.update { it.copy(browseSelection = selectedCardId) } }
    DisposableEffect(ui) { onDispose { ui.shown.update { it.copy(browseSelection = null) } } }
    LaunchedEffect(ui) {
        ui.browseSelectRequest.filterNotNull().collect { cardId ->
            currentSelect(cardId)
            ui.browseSelectRequest.value = null
        }
    }
}

/** The reviewer tells plugins what it shows, and carries out their requests with its own controls. */
@Composable
internal fun PluginReviewerHook(view: PluginReviewerView, carryOut: (PluginRequest.Reviewer) -> Unit) {
    val ui = LocalPluginUi.current ?: return
    val currentCarryOut by rememberUpdatedState(carryOut)
    SideEffect { ui.shown.update { it.copy(reviewer = view) } }
    DisposableEffect(ui) { onDispose { ui.shown.update { it.copy(reviewer = null) } } }
    LaunchedEffect(ui) { ui.requests.filterIsInstance<PluginRequest.Reviewer>().collect { currentCarryOut(it) } }
}

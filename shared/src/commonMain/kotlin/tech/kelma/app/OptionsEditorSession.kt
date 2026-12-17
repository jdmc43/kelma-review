package tech.kelma.app

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * What a deck's options editor keeps while its draft is rebuilt from the stored options (after Save or a sync):
 * where the page is scrolled and what Save last said. A new deck starts a new session.
 */
@Stable
internal class OptionsEditorSession {
    val scroll = ScrollState(0)
    var message by mutableStateOf<String?>(null)
    var messageIsError by mutableStateOf(false)
}

@Composable
internal fun rememberOptionsEditorSession(deck: String): OptionsEditorSession =
    remember(deck) { OptionsEditorSession() }

/**
 * A deck's options without the account's times (the FSRS-7 switch, spreading and spaced retries since), which the
 * editor doesn't edit: turning an account setting on or off must not rebuild the editor's draft.
 */
internal fun DeckOptions.withoutAccountTimes(): DeckOptions =
    copy(fsrs7SwitchedAtMillis = null, fuzzSinceMillis = null, spacedRetriesSinceMillis = null)

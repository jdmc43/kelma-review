package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tech.kelma.app.assistant.AssistantCardContext
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantEntry
import tech.kelma.app.assistant.AssistantError
import tech.kelma.app.assistant.AssistantModelException
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.AssistantUiState
import tech.kelma.app.assistant.kelmaPlansUrl
import tech.kelma.app.help.BundledHelp

/** Toolbar navigation the assistant screens need (desktop toolbar, mobile back). */
internal data class AssistantNavigation(
    val onDecks: () -> Unit,
    val onAdd: () -> Unit,
    val onBrowse: () -> Unit,
    val onOptions: () -> Unit,
    val onSync: () -> Unit,
    val syncing: Boolean,
    /** Set when the assistant was opened from a review: returns to that review. */
    val onBackToReview: (() -> Unit)? = null,
)

/**
 * The learner's side of the one assistant conversation: the draft, dialogs and the card on screen. There
 * is one per collection, shared by the full Assistant screen and the reviewer's panel, so both show the
 * same chat and the same draft. [openPlace] takes the learner somewhere in the app (a proposal's "Open", or
 * a help topic's button).
 */
internal class AssistantScreenModel(
    val controller: AssistantController,
    val scope: CoroutineScope,
    defaultEmail: String?,
    val loadMedia: (String) -> ByteArray?,
    private val openPlace: (AppPlace) -> Unit = {},
) {
    var defaultEmail by mutableStateOf(defaultEmail)
    var input by mutableStateOf("")
    /** Settings, the model menu, saved chats or this chat's info: a dialog on desktop, in place of the chat on phones. */
    var pane by mutableStateOf<AssistantPane?>(null)
    var showConsent by mutableStateOf(false)
    var privacyExpanded by mutableStateOf(false)
    var selectedProposalId by mutableStateOf<String?>(null)
    private var sendAfterConsent = false

    /** The card on screen in the reviewer, published as the queue moves; null outside a review. */
    var reviewCard by mutableStateOf<AssistantCardContext?>(null)
    private var detachedCardId by mutableStateOf<Long?>(null)

    /** Attached to every message until the learner removes it; the next card attaches again. */
    val card: AssistantCardContext?
        get() = reviewCard?.takeIf { it.cardId != detachedCardId }

    /** A dialog is open (on desktop it must not sit behind the review card's native browser). */
    val dialogOpen: Boolean
        get() = pane != null || showConsent

    fun detachCard() {
        detachedCardId = reviewCard?.cardId
    }

    val actions = AssistantProposalActions(
        onApply = { id -> scope.launch { controller.session.apply(id)?.let(::open) } },
        onDiscard = { id -> scope.launch { controller.session.discard(id) } },
        onUndo = { id -> scope.launch { controller.session.undo(id) } },
    )

    fun send(connection: AssistantConnection) {
        when {
            !connection.ready -> pane = AssistantPane.Settings
            // Unknown (Kelma, still checking) sends anyway: the server answers 428 and the prompt opens then.
            connection.consentAccepted == false -> {
                sendAfterConsent = true
                showConsent = true
            }
            else -> {
                val text = input
                input = ""
                scope.launch { controller.session.send(text, card) }
            }
        }
    }

    /** Asks [question] from the "How do I…?" list (or opens the settings first when the assistant isn't set up). */
    fun ask(question: String, connection: AssistantConnection) {
        pane = null
        input = question
        send(connection)
    }

    fun open(place: AppPlace) {
        pane = null
        openPlace(place)
    }

    fun dismissConsent() {
        showConsent = false
        sendAfterConsent = false
    }

    fun newChat() {
        selectedProposalId = null
        pane = null
        scope.launch { controller.session.reset() }
    }

    /** Reopens a saved chat from the history list. */
    fun openChat(id: String) {
        selectedProposalId = null
        pane = null
        scope.launch { controller.openChat(id) }
    }

    /** Allows the provider, then sends the waiting draft or re-runs the request that asked for consent. */
    fun allow() {
        showConsent = false
        val waiting = sendAfterConsent
        sendAfterConsent = false
        scope.launch {
            val failure = controller.acceptConsent()
            when {
                failure != null -> pane = AssistantPane.Settings
                waiting -> send(controller.connection.value)
                else -> {
                    controller.session.dismissError()
                    controller.session.retry()
                }
            }
        }
    }

    /**
     * The banner button for a failure, or null when there is nothing to do but read it. A plan limit offers
     * Plans only where the app may link to it ([linksToPlans]); elsewhere, Settings to pick another provider.
     */
    fun errorAction(kind: AssistantModelException.Kind?, plansLinks: Boolean, openPlans: () -> Unit): AssistantErrorAction? = when (kind) {
        AssistantModelException.Kind.SignInRequired -> AssistantErrorAction("Settings") { pane = AssistantPane.Settings }
        AssistantModelException.Kind.ConsentRequired -> AssistantErrorAction("Allow") { showConsent = true }
        AssistantModelException.Kind.PlanRequired ->
            if (plansLinks) AssistantErrorAction("Plans", run = openPlans) else AssistantErrorAction("Settings") { pane = AssistantPane.Settings }
        AssistantModelException.Kind.Busy, AssistantModelException.Kind.Unavailable ->
            AssistantErrorAction("Retry", retries = true) { scope.launch { controller.session.retry() } }
        AssistantModelException.Kind.Invalid, null -> null
    }
}

/** The fix offered next to a failure; a retry waits out a rate limit's Retry-After. */
internal class AssistantErrorAction(val label: String, val retries: Boolean = false, val run: () -> Unit)

@Composable
internal fun rememberAssistantScreenModel(
    controller: AssistantController,
    defaultEmail: String?,
    openPlace: (AppPlace) -> Unit = {},
    loadMedia: (String) -> ByteArray?,
): AssistantScreenModel {
    val scope = rememberCoroutineScope()
    val model = remember(controller) { AssistantScreenModel(controller, scope, defaultEmail, loadMedia, openPlace) }
    SideEffect { model.defaultEmail = defaultEmail }
    return model
}

/** The full Assistant screen (desktop toolbar tab, phone sparkle on Decks, or expanded from the review panel). */
@Composable
internal fun AssistantScreen(model: AssistantScreenModel, navigation: AssistantNavigation) {
    val state by model.controller.session.state.collectAsState()
    val settings by model.controller.settings.collectAsState()
    val connection by model.controller.connection.collectAsState()
    AssistantEffects(model, state)
    if (isDesktopApp) {
        DesktopAssistantScreen(model, state, settings, connection, navigation)
    } else {
        MobileAssistantScreen(model, state, settings, connection, navigation)
    }
    AssistantConsentDialog(model, connection)
}

/** What every view of the conversation does while shown: read credentials, react to errors, follow proposals. */
@Composable
internal fun AssistantEffects(model: AssistantScreenModel, state: AssistantUiState) {
    LaunchedEffect(model.controller) { model.controller.refresh() }
    LaunchedEffect(state.error) {
        if (state.error?.kind == AssistantModelException.Kind.ConsentRequired) model.showConsent = true
    }
    // The newest change opens in the desktop's proposal panel; places are buttons in the chat.
    LaunchedEffect(state.proposals.size) {
        state.entries.filterIsInstance<AssistantEntry.Proposal>().lastOrNull { state.proposals[it.proposalId]?.place == null }
            ?.let { model.selectedProposalId = it.proposalId }
    }
}

@Composable
internal fun AssistantErrorArea(
    model: AssistantScreenModel,
    state: AssistantUiState,
    palette: AssistantPalette,
    plansLinks: Boolean = linksToPlans,
) {
    val error = state.error ?: return
    val uriHandler = LocalUriHandler.current
    val action = model.errorAction(error.kind, plansLinks) {
        uriHandler.openUri(kelmaPlansUrl(model.controller.settings.value.kelmaEndpoint))
    }
    val wait = if (action?.retries == true) rememberMillisUntil(error.retryAtMillis) else 0L
    AssistantErrorBanner(
        message = error.bannerMessage(plansLinks),
        actionLabel = action?.label?.let { if (wait > 0) "$it in ${formatAnswerTimer(wait + 999)}" else it },
        actionEnabled = wait <= 0,
        onAction = { action?.run?.invoke() },
        onDismiss = model.controller.session::dismissError,
        palette = palette,
    )
}

/**
 * The banner's words. Without a Plans link, a plan limit is said in the app's own words: Kelma's message
 * names prices and upgrades, which the store apps must not.
 */
internal fun AssistantError.bannerMessage(plansLinks: Boolean): String =
    if (kind == AssistantModelException.Kind.PlanRequired && !plansLinks) AssistantPlanLimitMessage else message

internal const val AssistantPlanLimitMessage =
    "Your Kelma account doesn't cover this right now. You can switch to another provider in Settings."

/** Milliseconds until [atMillis], counting down once a second (0 when it has passed or is unknown). */
@Composable
private fun rememberMillisUntil(atMillis: Long?): Long {
    var now by remember(atMillis) { mutableLongStateOf(currentEpochMillis()) }
    LaunchedEffect(atMillis) {
        while (atMillis != null && now < atMillis) {
            delay(1_000)
            now = currentEpochMillis()
        }
    }
    return ((atMillis ?: 0L) - now).coerceAtLeast(0L)
}

private val Suggestions = listOf(
    "Colour my German nouns by gender: der blue, die red, das green",
    "Turn this list into cards: Baum – tree, Haus – house",
    "Why do I keep failing cards in my hardest deck?",
    "Set my daily limit to 15 new cards",
)

private val CardSuggestions = listOf("The answer is wrong, fix it", "Add a picture", "Add audio", "Split into two cards")

/** "How do I…?" questions the empty chat offers (help topic ids); the rest are in the list. */
private val HelpSuggestions = listOf("lighter-reviews", "waiting", "import-anki")

@Composable
internal fun AssistantEmptyState(
    model: AssistantScreenModel,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    palette: AssistantPalette,
    compact: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = if (compact) 8.dp else 16.dp)) {
        KelmaTip(Tip.Assistant)
        Text(
            if (model.card != null) "Ask about this card or say what to change." else "Ask about your cards or describe a change.",
            color = palette.text,
            fontSize = if (compact) 15.sp else 17.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "The assistant prepares changes as previews. Nothing changes until you apply, and you can undo.",
            color = palette.secondary,
            fontSize = 14.sp,
        )
        if (!connection.ready) {
            val hint = when (settings.provider) {
                AssistantProvider.Kelma ->
                    "Sign in with your Kelma account to start, the same email and password you use for sync (or use your own OpenRouter key)"
                AssistantProvider.OpenRouter -> "Add your OpenRouter key to start"
                AssistantProvider.Custom -> "Set up your endpoint to start"
            }
            TextButton(onClick = { model.pane = AssistantPane.Settings }) { Text(hint, color = palette.accent) }
        }
        SuggestionChips(if (model.card != null) CardSuggestions else Suggestions, model, palette)
        // While reviewing, the card's suggestions come first; the help is one link away.
        if (model.card == null) {
            Text("How do I…?", color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            SuggestionChips(HelpSuggestions.mapNotNull { BundledHelp.topic(it)?.question }, model, palette)
        }
        TextButton(onClick = { model.pane = AssistantPane.Help }, modifier = Modifier.testTag("assistant-help-all")) {
            Text(if (model.card == null) "All questions" else "How do I…?", color = palette.accent)
        }
    }
}

/** Chips that put a suggestion in the composer, to send as it is or edit first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionChips(suggestions: List<String>, model: AssistantScreenModel, palette: AssistantPalette) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        suggestions.forEach { suggestion ->
            AssistChip(
                onClick = { model.input = suggestion },
                label = { Text(suggestion, fontSize = 13.sp) },
                colors = AssistChipDefaults.assistChipColors(labelColor = palette.secondary),
            )
        }
    }
}

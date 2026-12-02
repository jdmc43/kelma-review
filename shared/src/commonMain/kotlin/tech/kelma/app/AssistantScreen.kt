package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tech.kelma.app.assistant.AssistantCardContext
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantEntry
import tech.kelma.app.assistant.AssistantModelException
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.AssistantUiState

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

/** Everything one presentation (desktop or mobile) renders and calls back into. */
internal class AssistantScreenModel(
    val controller: AssistantController,
    val scope: CoroutineScope,
    val defaultEmail: String?,
    val loadMedia: (String) -> ByteArray?,
) {
    var input by mutableStateOf("")
    var card by mutableStateOf<AssistantCardContext?>(null)
    var showSettings by mutableStateOf(false)
    var showConsent by mutableStateOf(false)
    var privacyExpanded by mutableStateOf(false)
    var selectedProposalId by mutableStateOf<String?>(null)

    val actions = AssistantProposalActions(
        onApply = { id -> scope.launch { controller.session.apply(id) } },
        onDiscard = { id -> scope.launch { controller.session.discard(id) } },
        onUndo = { id -> scope.launch { controller.session.undo(id) } },
    )

    fun send(connection: AssistantConnection) {
        when {
            !connection.ready -> showSettings = true
            // Unknown (still checking) sends anyway: the server answers 428 and the prompt opens then.
            connection.provider == AssistantProvider.Kelma && connection.consentAccepted == false -> showConsent = true
            else -> {
                val text = input
                val attached = card
                input = ""
                card = null
                scope.launch { controller.session.send(text, attached) }
            }
        }
    }

    fun newChat() {
        selectedProposalId = null
        scope.launch { controller.session.reset() }
    }

    /** The banner button for a failure, or null when there is nothing to do but read it. */
    fun errorAction(kind: AssistantModelException.Kind?, openPlans: () -> Unit): Pair<String, () -> Unit>? = when (kind) {
        AssistantModelException.Kind.SignInRequired -> "Settings" to { showSettings = true }
        AssistantModelException.Kind.ConsentRequired -> "Allow" to { showConsent = true }
        AssistantModelException.Kind.PlanRequired -> "Plans" to openPlans
        AssistantModelException.Kind.Busy, AssistantModelException.Kind.Unavailable ->
            "Retry" to { scope.launch { controller.session.retry() }; Unit }
        AssistantModelException.Kind.Invalid, null -> null
    }
}

@Composable
internal fun AssistantScreen(
    controller: AssistantController,
    pendingCard: AssistantCardContext?,
    onCardTaken: () -> Unit,
    defaultEmail: String?,
    loadMedia: (String) -> ByteArray?,
    navigation: AssistantNavigation,
) {
    val scope = rememberCoroutineScope()
    val model = remember(controller) { AssistantScreenModel(controller, scope, defaultEmail, loadMedia) }
    val state by controller.session.state.collectAsState()
    val settings by controller.settings.collectAsState()
    val connection by controller.connection.collectAsState()
    LaunchedEffect(controller) { controller.refresh() }
    LaunchedEffect(pendingCard) {
        if (pendingCard != null) {
            model.card = pendingCard
            onCardTaken()
        }
    }
    LaunchedEffect(state.error) {
        if (state.error?.kind == AssistantModelException.Kind.ConsentRequired) model.showConsent = true
    }
    LaunchedEffect(state.proposals.size) {
        state.entries.filterIsInstance<AssistantEntry.Proposal>().lastOrNull()?.let { model.selectedProposalId = it.proposalId }
    }
    if (isDesktopApp) {
        DesktopAssistantScreen(model, state, settings, connection, navigation)
    } else {
        MobileAssistantScreen(model, state, settings, connection, navigation)
    }
    if (model.showConsent) {
        AlertDialog(
            onDismissRequest = { model.showConsent = false },
            title = { Text("Allow AI processing?") },
            text = { Text(AssistantConsentText) },
            confirmButton = {
                TextButton(onClick = {
                    model.showConsent = false
                    scope.launch {
                        val failure = controller.acceptConsent()
                        when {
                            failure != null -> model.showSettings = true
                            model.input.isNotBlank() -> model.send(controller.connection.value)
                            else -> {
                                controller.session.dismissError()
                                controller.session.retry()
                            }
                        }
                    }
                }) { Text("Allow") }
            },
            dismissButton = { TextButton(onClick = { model.showConsent = false }) { Text("Not now") } },
        )
    }
}

@Composable
internal fun AssistantErrorArea(model: AssistantScreenModel, state: AssistantUiState, palette: AssistantPalette) {
    val error = state.error ?: return
    val uriHandler = LocalUriHandler.current
    val action = model.errorAction(error.kind) { uriHandler.openUri("https://kelma.tech/pricing") }
    AssistantErrorBanner(
        message = error.message,
        actionLabel = action?.first,
        onAction = { action?.second?.invoke() },
        onDismiss = model.controller.session::dismissError,
        palette = palette,
    )
}

private val Suggestions = listOf(
    "Colour my German nouns by gender: der blue, die red, das green",
    "Turn this list into cards: Baum – tree, Haus – house",
    "Why do I keep failing cards in my hardest deck?",
    "Set my daily limit to 15 new cards",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssistantEmptyState(
    model: AssistantScreenModel,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    palette: AssistantPalette,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 16.dp)) {
        Text("Ask about your cards or describe a change.", color = palette.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "The assistant reads what it needs from this device's collection and prepares changes as previews. " +
                "Nothing changes until you apply, and you can undo.",
            color = palette.secondary,
            fontSize = 14.sp,
        )
        if (!connection.ready) {
            val hint = when (settings.provider) {
                AssistantProvider.Kelma -> "Sign in to kelma.tech or add an OpenRouter key"
                AssistantProvider.OpenRouter -> "Add your OpenRouter key"
                AssistantProvider.Custom -> "Set up your endpoint"
            }
            TextButton(onClick = { model.showSettings = true }) { Text("$hint to start", color = palette.accent) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (if (model.card != null) listOf("Make a mnemonic for this card", "Split this card into prerequisite cards") else Suggestions)
                .forEach { suggestion ->
                    AssistChip(
                        onClick = { model.input = suggestion },
                        label = { Text(suggestion, fontSize = 13.sp) },
                        colors = AssistChipDefaults.assistChipColors(labelColor = palette.secondary),
                    )
                }
        }
    }
}

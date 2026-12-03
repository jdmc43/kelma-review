package tech.kelma.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.assistant.AssistantCardContext

/** What the reviewer needs to host the assistant: the shared conversation and how to describe a card. */
internal class ReviewAssistant(
    val model: AssistantScreenModel,
    val describe: (ReviewCard) -> AssistantCardContext,
)

/** Provided by the app while an assistant is available; the reviewer then offers its panel. */
internal val LocalReviewAssistant = staticCompositionLocalOf<ReviewAssistant?> { null }

/** The open review's panel, for the entry points inside the reviewer (footer, header, More menu). */
internal val LocalReviewAssistantPanel = staticCompositionLocalOf<ReviewAssistantPanelState?> { null }

/** The desktop shortcut: ⌘J / Ctrl+J (free in the reviewer and in Anki's reviewer). */
internal const val ReviewAssistantShortcutLabel = "⌘/Ctrl+J"

/**
 * The assistant panel of one review: open, expanded to the full Assistant screen, and whether it has the
 * keyboard. Expanding keeps the review mounted, so collapsing returns to the same card, side and timer.
 */
@Stable
internal class ReviewAssistantPanelState(val assistant: ReviewAssistant) {
    var open by mutableStateOf(false)
        private set
    var expanded by mutableStateOf(false)
        private set
    var focused by mutableStateOf(false)
    internal val inputFocus = FocusRequester()
    internal var focusRequests by mutableIntStateOf(0)
        private set

    fun open() {
        open = true
        focusRequests++
    }

    fun close() {
        open = false
        expanded = false
        focused = false
    }

    fun toggle() = if (open) close() else open()

    fun expand() {
        open = true
        expanded = true
    }

    fun collapse() {
        expanded = false
        focusRequests++
    }

    /**
     * The learner is with the assistant rather than the card, so the card's answer time pauses: on phones
     * while the panel covers the card, on desktop while the panel has the keyboard or fills the window.
     */
    fun engaged(desktop: Boolean): Boolean = expanded || (open && (!desktop || focused))

    /** ⌘/Ctrl+J toggles the panel; Esc in the panel closes it. Returns whether the key was handled. */
    fun handleKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val command = event.isMetaPressed || event.isCtrlPressed
        return when {
            command && !event.isAltPressed && !event.isShiftPressed && event.key == Key.J -> {
                toggle()
                true
            }
            event.key == Key.Escape && open && (focused || expanded) -> {
                if (expanded) collapse() else close()
                true
            }
            else -> false
        }
    }
}

@Composable
internal fun rememberReviewAssistantPanel(deckId: String): ReviewAssistantPanelState? {
    val assistant = LocalReviewAssistant.current ?: return null
    return remember(assistant, deckId) { ReviewAssistantPanelState(assistant) }
}

/** Publishes the card on screen to the conversation, and clears it when the review closes. */
@Composable
internal fun FollowReviewCard(panel: ReviewAssistantPanelState?, card: ReviewCard?) {
    if (panel == null) return
    val model = panel.assistant.model
    LaunchedEffect(panel, card) { model.reviewCard = card?.let(panel.assistant.describe) }
    DisposableEffect(panel) { onDispose { model.reviewCard = null } }
}

/**
 * Lays the review out with the panel: desktop puts it beside the card (never over it, because the card is a
 * native browser view that hides anything drawn above it); phones let it take the card's area.
 */
@Composable
internal fun ReviewWithAssistant(
    panel: ReviewAssistantPanelState?,
    desktop: Boolean,
    modifier: Modifier = Modifier,
    review: @Composable (Modifier) -> Unit,
) {
    when {
        panel == null || !panel.open -> review(modifier)
        desktop -> Row(modifier) {
            review(Modifier.weight(1f).fillMaxSize())
            DesktopReviewAssistantPanel(panel, Modifier.width(400.dp).fillMaxSize())
        }
        else -> MobileReviewAssistantPanel(panel, modifier)
    }
}

@Composable
private fun DesktopReviewAssistantPanel(panel: ReviewAssistantPanelState, modifier: Modifier) {
    val palette = assistantPalette(desktop = true)
    Column(
        modifier.background(palette.surface).onFocusChanged { panel.focused = it.hasFocus }
            .testTag("review-assistant-panel").padding(start = 16.dp, end = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelConversation(panel, desktop = true)
    }
}

@Composable
private fun MobileReviewAssistantPanel(panel: ReviewAssistantPanelState, modifier: Modifier) {
    val palette = assistantPalette(desktop = false)
    Column(
        modifier.fillMaxSize().background(palette.background).testTag("review-assistant-panel").padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelConversation(panel, desktop = false)
    }
}

/** The same conversation as the full screen, compact: header, notice, transcript with proposals, composer. */
@Composable
private fun ColumnScope.PanelConversation(panel: ReviewAssistantPanelState, desktop: Boolean) {
    val model = panel.assistant.model
    val state by model.controller.session.state.collectAsState()
    val settings by model.controller.settings.collectAsState()
    val connection by model.controller.connection.collectAsState()
    val palette = assistantPalette(desktop)
    val listState = rememberLazyListState()
    AssistantEffects(model, state)
    LaunchedEffect(panel.focusRequests) { if (desktop && panel.focusRequests > 0) panel.inputFocus.requestFocus() }
    val subtitle = when {
        !connection.ready -> "not set up"
        // Phones: the panel covers the card, so the strip names it.
        !desktop && model.reviewCard != null -> "This card · ${model.reviewCard?.front.orEmpty().oneLine(40)}"
        else -> "via ${connection.destination}"
    }
    PanelHeader(panel, subtitle, palette)
    if (!desktop && model.showSettings) {
        TextButton(onClick = { model.showSettings = false }) { Text("‹ Back to the chat", color = palette.accent) }
        AssistantSettingsPanel(
            model.controller, settings, connection, model.defaultEmail, palette,
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        )
        return
    }
    AssistantPrivacyNotice(connection, palette, model.privacyExpanded) { model.privacyExpanded = !model.privacyExpanded }
    AssistantErrorArea(model, state, palette)
    AssistantTranscript(
        state = state,
        palette = palette,
        listState = listState,
        modifier = Modifier.weight(1f).fillMaxWidth(),
        empty = { AssistantEmptyState(model, settings, connection, palette, compact = true) },
        proposal = { id ->
            state.proposals[id]?.let { proposal ->
                AssistantProposalView(
                    proposal = proposal,
                    canUndo = state.undoableProposalId == proposal.id,
                    palette = palette,
                    desktop = desktop,
                    actions = model.actions,
                    loadMedia = model.loadMedia,
                    richPreview = !desktop,
                )
            }
        },
    )
    AssistantUsageLine(state, palette)
    AssistantInput(
        text = model.input,
        onTextChange = { model.input = it },
        card = model.card,
        onRemoveCard = model::detachCard,
        busy = state.busy,
        onSend = { model.send(connection) },
        palette = palette,
        desktop = desktop,
        focusRequester = panel.inputFocus,
    )
    if (desktop) DesktopAssistantSettingsDialog(model, settings, connection, palette)
    AssistantConsentDialog(model, connection)
}

/** "Assistant · via openrouter.ai" with New chat, Settings, Expand and Close. */
@Composable
private fun PanelHeader(panel: ReviewAssistantPanelState, subtitle: String, palette: AssistantPalette) {
    val model = panel.assistant.model
    Column {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Assistant", color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = palette.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = model::newChat) {
                Icon(Icons.Rounded.Add, contentDescription = "New chat", tint = palette.secondary, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = { model.showSettings = true }, modifier = Modifier.testTag("assistant-settings")) {
                Icon(Icons.Rounded.Settings, contentDescription = "Assistant settings", tint = palette.secondary, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = panel::expand, modifier = Modifier.testTag("review-assistant-expand")) {
                Icon(Icons.Rounded.OpenInFull, contentDescription = "Full screen", tint = palette.secondary, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = panel::close, modifier = Modifier.testTag("review-assistant-close")) {
                Icon(Icons.Rounded.Close, contentDescription = "Close the assistant", tint = palette.secondary)
            }
        }
        HorizontalDivider(color = palette.border)
    }
}

/** The reviewer's footer button: opens or closes the panel; its tooltip names the shortcut. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesktopReviewAssistantButton(panel: ReviewAssistantPanelState) {
    TooltipBox(
        // Beside the button, not above it: above would be the card's native browser view, which hides it.
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Left),
        tooltip = { PlainTooltip { Text("Assistant ($ReviewAssistantShortcutLabel)") } },
        state = rememberTooltipState(),
    ) {
        Surface(
            onClick = panel::toggle,
            modifier = Modifier.height(28.dp).testTag("review-assistant-button")
                .semantics { contentDescription = "Assistant ($ReviewAssistantShortcutLabel)" },
            color = if (panel.open) KelmaDesktopColors.SurfaceHigh else KelmaDesktopColors.UtilityButton,
            shape = RoundedCornerShape(15.dp),
            border = BorderStroke(1.dp, if (panel.open) KelmaDesktopColors.Accent else KelmaDesktopColors.Border),
        ) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = KelmaDesktopColors.Accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("Assistant", color = KelmaDesktopColors.TextPrimary, fontSize = 12.sp)
            }
        }
    }
}

/** The phone reviewer's header button. */
@Composable
internal fun MobileReviewAssistantButton(panel: ReviewAssistantPanelState) {
    IconButton(onClick = panel::toggle, modifier = Modifier.testTag("review-assistant-button")) {
        Icon(
            Icons.Rounded.AutoAwesome,
            contentDescription = if (panel.open) "Close the assistant" else "Assistant",
            tint = if (panel.open) KelmaColors.GoldBright else KelmaColors.GoldSoft,
        )
    }
}

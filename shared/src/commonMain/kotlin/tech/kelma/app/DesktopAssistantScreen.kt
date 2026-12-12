package tech.kelma.app

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantProposal
import tech.kelma.app.assistant.AssistantUiState

/**
 * Desktop: conversation on the left, the selected proposal on the right (wide canvas, persistent
 * Apply/Undo), Cmd/Ctrl+Enter to send. The rendered card sits in a fixed slot because the desktop card
 * browser is a native panel that cannot scroll with Compose content.
 */
@Composable
internal fun DesktopAssistantScreen(
    model: AssistantScreenModel,
    state: AssistantUiState,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    navigation: AssistantNavigation,
) {
    val palette = assistantPalette(desktop = true)
    val listState = rememberLazyListState()
    Surface(Modifier.fillMaxSize(), color = palette.background) {
        Column {
            DesktopTopToolbar(
                navigation.onDecks, navigation.onSync, navigation.onAdd, navigation.onBrowse, navigation.onOptions,
                navigation.syncing, "Assistant",
            )
            Row(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, bottom = 18.dp)) {
                Column(Modifier.weight(1f).widthIn(max = 860.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopAssistantHeader(model, connection, palette, navigation.onBackToReview)
                    AssistantPrivacyNotice(connection, palette, model.privacyExpanded) { model.privacyExpanded = !model.privacyExpanded }
                    AssistantErrorArea(model, state, palette)
                    AssistantTranscript(
                        state = state,
                        palette = palette,
                        listState = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        empty = { AssistantEmptyState(model, settings, connection, palette) },
                        proposal = { id -> state.proposals[id]?.let { DesktopTranscriptProposal(model, it, palette) } },
                    )
                    AssistantInput(
                        text = model.input,
                        onTextChange = { model.input = it },
                        card = model.card,
                        onRemoveCard = model::detachCard,
                        busy = state.busy,
                        onSend = { model.send(connection) },
                        palette = palette,
                        desktop = true,
                    )
                }
                Spacer(Modifier.width(24.dp))
                DesktopProposalPanel(model, state, palette, Modifier.width(480.dp).fillMaxHeight())
            }
        }
    }
    DesktopAssistantPaneDialog(model, state, settings, connection, palette)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopAssistantHeader(
    model: AssistantScreenModel,
    connection: AssistantConnection,
    palette: AssistantPalette,
    onBackToReview: (() -> Unit)?,
) {
    // A narrow chat column moves the actions to a second line instead of squeezing them until a label breaks
    // letter by letter ("New chat" stood as N-e-w c-h-a-t).
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
            Text("Assistant", color = palette.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(14.dp))
            AssistantModelBar(model, connection, palette)
        }
        onBackToReview?.let { HeaderAction("Back to review", palette.accent, onClick = it) }
        HeaderAction("How do I…?", palette.secondary, Modifier.testTag("assistant-help")) {
            model.pane = AssistantPane.Help
        }
        HeaderAction("Chats", palette.secondary, Modifier.testTag("assistant-history")) {
            model.pane = AssistantPane.History
        }
        HeaderAction("New chat", palette.secondary, onClick = model::newChat)
        HeaderAction("Settings", palette.secondary, Modifier.testTag("assistant-settings")) {
            model.pane = AssistantPane.Settings
        }
    }
}

@Composable
private fun HeaderAction(label: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = modifier) {
        Text(label, color = color, maxLines = 1, softWrap = false)
    }
}

/** A change is a row that opens in the proposal panel; a place has nothing to preview, so its button sits in the chat. */
@Composable
private fun DesktopTranscriptProposal(model: AssistantScreenModel, proposal: AssistantProposal, palette: AssistantPalette) {
    if (proposal.place != null) {
        AssistantProposalView(proposal, canUndo = false, palette, desktop = true, model.actions, model.loadMedia)
    } else {
        DesktopProposalRow(proposal, proposal.id == model.selectedProposalId, palette) { model.selectedProposalId = proposal.id }
    }
}

@Composable
private fun DesktopProposalRow(proposal: AssistantProposal, selected: Boolean, palette: AssistantPalette, onSelect: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().clickable(onClick = onSelect),
        color = if (selected) palette.surfaceHigh else palette.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(proposal.preview.title, Modifier.weight(1f), color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (proposal.status == AssistantProposal.Status.Pending) "Review →" else proposal.status.name,
                color = if (proposal.status == AssistantProposal.Status.Pending) palette.accent else palette.muted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun DesktopProposalPanel(model: AssistantScreenModel, state: AssistantUiState, palette: AssistantPalette, modifier: Modifier) {
    val proposal = model.selectedProposalId?.let(state.proposals::get)?.takeIf { it.place == null }
    Column(modifier.background(palette.surface, RoundedCornerShape(14.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Proposed change", color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (proposal == null) {
            Text(
                "Changes the assistant prepares appear here with a preview. Apply one to write it to your collection; " +
                    "it syncs like any edit and can be undone.",
                color = palette.muted,
                fontSize = 13.sp,
            )
            return@Column
        }
        if (proposal.preview.cards.isNotEmpty()) {
            AssistantCardPreviewPanel(
                proposal.preview.cards,
                palette,
                desktop = true,
                loadMedia = model.loadMedia,
                showRichPreview = !model.dialogOpen,
            )
        }
        Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            AssistantProposalView(
                proposal = proposal,
                canUndo = state.undoableProposalId == proposal.id,
                palette = palette,
                desktop = true,
                actions = model.actions,
                loadMedia = model.loadMedia,
                includePreview = false,
            )
        }
    }
}

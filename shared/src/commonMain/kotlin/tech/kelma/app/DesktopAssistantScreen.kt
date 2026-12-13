package tech.kelma.app

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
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
import tech.kelma.app.assistant.AssistantUiState

/**
 * Desktop: the conversation, with the assistant's changes grouped in it and their details in a modal
 * (AssistantProposalGroup.kt); Cmd/Ctrl+Enter sends.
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
    val proposals = AssistantProposalViews(model, state, palette, desktop = true)
    Surface(Modifier.fillMaxSize(), color = palette.background) {
        Column {
            DesktopTopToolbar(
                navigation.onDecks, navigation.onSync, navigation.onAdd, navigation.onBrowse, navigation.onOptions,
                navigation.syncing, "Assistant",
            )
            Box(
                Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, bottom = 18.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier.widthIn(max = 860.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopAssistantHeader(model, connection, palette, navigation.onBackToReview)
                    AssistantPrivacyNotice(connection, palette, model.privacyExpanded) { model.privacyExpanded = !model.privacyExpanded }
                    AssistantErrorArea(model, state, palette)
                    AssistantTranscript(
                        state = state,
                        palette = palette,
                        listState = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        empty = { AssistantEmptyState(model, settings, connection, palette) },
                        proposals = { ids -> proposals.Group(ids) },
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
            }
        }
    }
    DesktopAssistantPaneDialog(model, state, settings, connection, palette)
    proposals.Dialog()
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

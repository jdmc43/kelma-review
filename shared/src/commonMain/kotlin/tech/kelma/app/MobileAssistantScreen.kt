package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
 * Phones: one vertical flow — chat, proposals inline with their preview and Apply/Discard, the input above
 * the keyboard. Settings replace the chat (with Back) instead of a dialog.
 */
@Composable
internal fun MobileAssistantScreen(
    model: AssistantScreenModel,
    state: AssistantUiState,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    navigation: AssistantNavigation,
) {
    val palette = assistantPalette(desktop = false)
    val listState = rememberLazyListState()
    val pane = model.pane
    Scaffold(
        containerColor = palette.background,
        topBar = {
            MobileAssistantTopBar(
                title = pane?.title ?: "Assistant",
                palette = palette,
                onBack = {
                    when {
                        pane != null -> model.pane = null
                        else -> (navigation.onBackToReview ?: navigation.onDecks)()
                    }
                },
                actions = {
                    if (pane == null) {
                        AssistantHelpButton(model, palette, iconSize = 24.dp)
                        AssistantHistoryButton(model, palette, iconSize = 24.dp)
                        if (state.entries.isNotEmpty()) {
                            IconButton(onClick = model::newChat) { Icon(Icons.Rounded.Add, contentDescription = "New chat", tint = palette.secondary) }
                        }
                        IconButton(onClick = { model.pane = AssistantPane.Settings }, modifier = Modifier.testTag("assistant-settings")) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Assistant settings", tint = palette.secondary)
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (pane != null) {
            Column(Modifier.padding(padding).fillMaxSize().imePadding().navigationBarsPadding().padding(20.dp)) {
                AssistantPaneContent(pane, model, state, settings, connection, palette)
            }
            return@Scaffold
        }
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AssistantModelBar(model, connection, palette, Modifier.padding(top = 8.dp))
            AssistantPrivacyNotice(connection, palette, model.privacyExpanded) { model.privacyExpanded = !model.privacyExpanded }
            AssistantErrorArea(model, state, palette)
            AssistantTranscript(
                state = state,
                palette = palette,
                listState = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                empty = { AssistantEmptyState(model, settings, connection, palette) },
                proposal = { id ->
                    state.proposals[id]?.let { proposal ->
                        AssistantProposalView(
                            proposal = proposal,
                            canUndo = state.undoableProposalId == proposal.id,
                            palette = palette,
                            desktop = false,
                            actions = model.actions,
                            loadMedia = model.loadMedia,
                        )
                    }
                },
            )
            AssistantInput(
                text = model.input,
                onTextChange = { model.input = it },
                card = model.card,
                onRemoveCard = model::detachCard,
                busy = state.busy,
                onSend = { model.send(connection) },
                palette = palette,
                desktop = false,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun MobileAssistantTopBar(
    title: String,
    palette: AssistantPalette,
    onBack: () -> Unit,
    actions: @Composable () -> Unit,
) {
    Surface(Modifier.statusBarsPadding(), color = palette.background) {
        Column {
            Row(Modifier.fillMaxWidth().padding(end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = palette.secondary)
                }
                Text(title, color = palette.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                actions()
            }
            HorizontalDivider(color = palette.border)
        }
    }
}

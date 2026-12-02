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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
    Scaffold(
        containerColor = palette.background,
        topBar = {
            MobileAssistantTopBar(
                title = if (model.showSettings) "Assistant settings" else "Assistant",
                subtitle = if (connection.ready) "via ${connection.destination}" else "not set up",
                palette = palette,
                onBack = {
                    when {
                        model.showSettings -> model.showSettings = false
                        else -> (navigation.onBackToReview ?: navigation.onDecks)()
                    }
                },
                onNewChat = model::newChat.takeIf { !model.showSettings && state.entries.isNotEmpty() },
                onSettings = { model.showSettings = true }.takeIf { !model.showSettings },
            )
        },
    ) { padding ->
        if (model.showSettings) {
            AssistantSettingsPanel(
                model.controller,
                settings,
                connection,
                model.defaultEmail,
                palette,
                Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            )
            return@Scaffold
        }
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
            AssistantUsageLine(state, palette)
            AssistantInput(
                text = model.input,
                onTextChange = { model.input = it },
                card = model.card,
                onRemoveCard = { model.card = null },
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
    subtitle: String,
    palette: AssistantPalette,
    onBack: () -> Unit,
    onNewChat: (() -> Unit)?,
    onSettings: (() -> Unit)?,
) {
    Surface(Modifier.statusBarsPadding(), color = palette.background) {
        Column {
            Row(Modifier.fillMaxWidth().padding(end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = palette.secondary)
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = palette.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Text(subtitle, color = palette.muted, fontSize = 12.sp)
                }
                onNewChat?.let {
                    IconButton(onClick = it) { Icon(Icons.Rounded.Add, contentDescription = "New chat", tint = palette.secondary) }
                }
                onSettings?.let {
                    IconButton(onClick = it, modifier = Modifier.testTag("assistant-settings")) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Assistant settings", tint = palette.secondary)
                    }
                }
            }
            HorizontalDivider(color = palette.border)
        }
    }
}

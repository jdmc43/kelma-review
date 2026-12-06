package tech.kelma.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantUiState

/** What can open over the chat: a dialog on desktop, in place of the chat on phones. */
internal enum class AssistantPane(val title: String, val tag: String) {
    Settings("Assistant settings", "assistant-pane-settings"),
    Models("Model", "assistant-pane-models"),
    History("Chats", "assistant-pane-history"),
    Info("About this chat", "assistant-pane-info"),
    Help("How do I…?", "assistant-pane-help"),
}

/** The open pane's content; the model list, the chats and the help scroll themselves, the others scroll as a page. */
@Composable
internal fun ColumnScope.AssistantPaneContent(
    pane: AssistantPane,
    model: AssistantScreenModel,
    state: AssistantUiState,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    palette: AssistantPalette,
) {
    val page = Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).testTag(pane.tag)
    val list = Modifier.fillMaxWidth().weight(1f, fill = false).testTag(pane.tag)
    when (pane) {
        AssistantPane.Settings -> AssistantSettingsPanel(model.controller, settings, connection, model.defaultEmail, palette, page)
        AssistantPane.Models -> AssistantModelPicker(model, settings, connection, palette, list)
        AssistantPane.History -> AssistantHistoryPane(model, state, palette, list)
        AssistantPane.Info -> AssistantInfoPanel(model, state, connection, palette, page)
        AssistantPane.Help -> AssistantHelpPane(model, connection, palette, list)
    }
}

/** Desktop: the open pane as a dialog over the current view (the full screen or the review panel). */
@Composable
internal fun DesktopAssistantPaneDialog(
    model: AssistantScreenModel,
    state: AssistantUiState,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    palette: AssistantPalette,
) {
    val pane = model.pane ?: return
    AlertDialog(
        onDismissRequest = { model.pane = null },
        title = { Text(pane.title) },
        text = {
            Box(Modifier.width(480.dp).heightIn(max = 560.dp)) {
                Column { AssistantPaneContent(pane, model, state, settings, connection, palette) }
            }
        },
        confirmButton = { TextButton(onClick = { model.pane = null }, modifier = Modifier.testTag("assistant-pane-done")) { Text("Done") } },
    )
}

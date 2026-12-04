package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.reasoningEffortLabel

/** The chat header's model menu and ⓘ panel, the same in the review panel and the full screen. */
@Composable
internal fun AssistantModelBar(
    model: AssistantScreenModel,
    connection: AssistantConnection,
    palette: AssistantPalette,
    modifier: Modifier = Modifier,
    maxChipWidth: Dp = 280.dp,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        AssistantModelChip(model, connection, palette, maxChipWidth)
        Spacer(Modifier.width(2.dp))
        IconButton(onClick = { model.pane = AssistantPane.Info }, modifier = Modifier.size(36.dp).testTag("assistant-info")) {
            Icon(Icons.Outlined.Info, contentDescription = "About this chat: model, usage and privacy", tint = palette.secondary, modifier = Modifier.size(18.dp))
        }
    }
}

/** "gemini-3.1-flash-lite · high ▾": opens the model menu. */
@Composable
private fun AssistantModelChip(model: AssistantScreenModel, connection: AssistantConnection, palette: AssistantPalette, maxWidth: Dp) {
    val label = when {
        !connection.ready -> "Set up the assistant"
        else -> connection.modelLabel.ifBlank { "Choose a model" } +
            connection.effort.takeIf(String::isNotBlank)?.let { " · ${reasoningEffortLabel(it).lowercase()}" }.orEmpty()
    }
    Surface(
        onClick = { model.pane = if (connection.ready) AssistantPane.Models else AssistantPane.Settings },
        modifier = Modifier.height(30.dp).widthIn(max = maxWidth).testTag("assistant-model-chip")
            .semantics { contentDescription = "Model: $label. Change model" },
        color = palette.surfaceHigh,
        shape = RoundedCornerShape(15.dp),
        border = BorderStroke(1.dp, palette.border),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = palette.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = palette.muted, modifier = Modifier.size(16.dp))
        }
    }
}

/** Opens the saved chats. */
@Composable
internal fun AssistantHistoryButton(model: AssistantScreenModel, palette: AssistantPalette, iconSize: Dp = 20.dp) {
    IconButton(onClick = { model.pane = AssistantPane.History }, modifier = Modifier.testTag("assistant-history")) {
        Icon(Icons.Rounded.History, contentDescription = "Chats", tint = palette.secondary, modifier = Modifier.size(iconSize))
    }
}

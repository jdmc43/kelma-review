package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.AssistantEntry
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.AssistantUiState
import tech.kelma.app.assistant.AssistantUsage
import tech.kelma.app.assistant.reasoningEffortLabel

/**
 * The chat's ⓘ panel: the model and where requests go, this chat's tokens and cost (per message on demand),
 * whether sending is allowed, and the way to settings. Usage is shown only here, never in the transcript.
 */
@Composable
internal fun AssistantInfoPanel(
    model: AssistantScreenModel,
    state: AssistantUiState,
    connection: AssistantConnection,
    palette: AssistantPalette,
    modifier: Modifier = Modifier,
) {
    var perMessage by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        InfoSection("Model", palette) {
            val effort = connection.effort.takeIf(String::isNotBlank)?.let { " · thinking ${reasoningEffortLabel(it).lowercase()}" }.orEmpty()
            InfoText(connection.modelLabel.ifBlank { "Not set up" } + effort, palette, "assistant-info-model")
            TextButton(onClick = { model.pane = AssistantPane.Models }, modifier = Modifier.testTag("assistant-info-change-model")) {
                Text("Change model", color = palette.accent)
            }
        }
        InfoSection("Where requests go", palette) { InfoText(assistantDestination(connection).replaceFirstChar(Char::uppercase), palette) }
        InfoSection("This chat", palette) {
            InfoText(state.usage?.let(::usageText) ?: "No usage reported yet.", palette, "assistant-info-usage")
            val turns = messageUsage(state)
            if (turns.isNotEmpty()) {
                TextButton(onClick = { perMessage = !perMessage }, modifier = Modifier.testTag("assistant-info-per-message")) {
                    Text(if (perMessage) "Hide per message" else "Per message", color = palette.accent)
                }
                if (perMessage) {
                    turns.forEachIndexed { index, (message, usage) ->
                        InfoText("${index + 1}. “${message.oneLine(48)}” — ${usageText(usage)}", palette)
                    }
                }
            }
            InfoText("Chats are kept on this device until you delete them.", palette)
        }
        InfoSection("Permission", palette) { ConsentLine(model, connection, palette) }
        Row {
            TextButton(onClick = { model.pane = AssistantPane.Settings }, modifier = Modifier.testTag("assistant-info-settings")) {
                Text("Assistant settings", color = palette.accent)
            }
            TextButton(onClick = { model.pane = AssistantPane.History }) { Text("Chats", color = palette.accent) }
        }
    }
}

@Composable
private fun ConsentLine(model: AssistantScreenModel, connection: AssistantConnection, palette: AssistantPalette) {
    val kelma = connection.provider == AssistantProvider.Kelma
    Row(verticalAlignment = Alignment.CenterVertically) {
        val text = when (connection.consentAccepted) {
            true -> if (kelma) "AI processing is allowed for your Kelma account." else "Sending to ${connection.destination} is allowed on this device."
            false -> "Not allowed yet: the assistant asks before your first message."
            null -> if (kelma) "Checked with your Kelma account when you send." else "Not allowed yet."
        }
        Text(text, color = palette.secondary, fontSize = 13.sp, modifier = Modifier.weight(1f).testTag("assistant-info-consent"))
        if (connection.consentAccepted == true && !kelma) {
            TextButton(onClick = { model.scope.launch { model.controller.revokeConsent() } }) { Text("Revoke", color = palette.secondary) }
        }
    }
}

@Composable
private fun InfoSection(title: String, palette: AssistantPalette, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = palette.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun InfoText(text: String, palette: AssistantPalette, tag: String? = null) {
    Text(
        text,
        color = palette.text,
        fontSize = 14.sp,
        modifier = Modifier.padding(vertical = 1.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier),
    )
}

/** Each learner message with what answering it used (every model call and generated file of that turn). */
internal fun messageUsage(state: AssistantUiState): List<Pair<String, AssistantUsage>> {
    val turns = mutableListOf<Pair<String, AssistantUsage>>()
    var message: String? = null
    var usage: AssistantUsage? = null
    fun close() {
        val text = message
        val used = usage
        if (text != null && used != null) turns += text to used
    }
    state.entries.forEach { entry ->
        when (entry) {
            is AssistantEntry.User -> {
                close()
                message = entry.text.ifBlank { "About this card" }
                usage = null
            }
            is AssistantEntry.Work -> entry.usage?.let { used -> usage = usage?.plus(used) ?: used }
            else -> Unit
        }
    }
    close()
    return turns
}

/** "12,345 tokens in · 456 out · $0.0041" (cost when the provider reports it). */
internal fun usageText(usage: AssistantUsage): String {
    val tokens = "${groupThousands(usage.promptTokens)} tokens in · ${groupThousands(usage.completionTokens)} out"
    return usage.cost?.let { "$tokens · ${formatUsd(it)}" } ?: tokens
}

internal fun formatUsd(value: Double): String {
    if (value > 0 && value < 0.0001) return "<\$0.0001"
    val scaled = kotlin.math.round(value * 10_000).toLong()
    return "\$${scaled / 10_000}.${(scaled % 10_000).toString().padStart(4, '0')}"
}

private fun groupThousands(value: Int): String = value.toString().reversed().chunked(3).joinToString(",").reversed()

package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.assistant.AssistantCardContext
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.AssistantEntry
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.AssistantUiState

/** The conversation: learner messages, replies, tool activity (what was read), and proposals. */
@Composable
internal fun AssistantTranscript(
    state: AssistantUiState,
    palette: AssistantPalette,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    empty: @Composable () -> Unit,
    proposal: @Composable (String) -> Unit,
) {
    LaunchedEffect(state.entries.size, state.busy) {
        val last = state.entries.size + if (state.busy) 1 else 0
        if (last > 0) listState.animateScrollToItem(last - 1)
    }
    if (state.entries.isEmpty()) {
        Box(modifier) { empty() }
        return
    }
    LazyColumn(
        modifier = modifier.testTag("assistant-transcript"),
        state = listState,
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(state.entries, key = AssistantEntry::key) { entry ->
            when (entry) {
                is AssistantEntry.User -> UserMessage(entry, palette)
                is AssistantEntry.Reply -> Text(assistantMarkdown(entry.text), color = palette.text, fontSize = 15.sp, lineHeight = 22.sp)
                is AssistantEntry.Activity -> ActivityLine(entry.text, palette)
                is AssistantEntry.Proposal -> proposal(entry.proposalId)
            }
        }
        if (state.busy) {
            item(key = "busy") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = palette.accent, strokeWidth = 2.dp)
                    Text("Thinking…", color = palette.muted, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun UserMessage(entry: AssistantEntry.User, palette: AssistantPalette) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Surface(
            Modifier.widthIn(max = 560.dp),
            color = palette.surfaceHigh,
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                entry.card?.let { Text("About this card: ${it.front.oneLine(80)}", color = palette.muted, fontSize = 12.sp) }
                if (entry.text.isNotEmpty()) Text(entry.text, color = palette.text, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun ActivityLine(text: String, palette: AssistantPalette) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val icon = if (text.startsWith("Prepared")) Icons.Rounded.Edit else Icons.Rounded.Search
        Icon(icon, contentDescription = null, tint = palette.muted, modifier = Modifier.size(14.dp))
        Text(text, color = palette.muted, fontSize = 12.sp)
    }
}

/** Says exactly what leaves the device and where it goes; expandable for details. */
@Composable
internal fun AssistantPrivacyNotice(
    connection: AssistantConnection,
    palette: AssistantPalette,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val where = when (connection.provider) {
        AssistantProvider.Kelma -> "Kelma (${connection.destination.ifBlank { "kelma.tech" }}) and the AI model chosen for your account"
        AssistantProvider.OpenRouter -> openRouterDestination(connection)
        AssistantProvider.Custom -> "your endpoint ${connection.destination}"
    }
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).semantics { contentDescription = "What the assistant sends" },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = palette.muted, modifier = Modifier.size(14.dp))
            Text(
                "Sends your messages and only the cards it looks up to $where. ${if (expanded) "Less" else "Details"}",
                color = palette.muted,
                fontSize = 12.sp,
            )
        }
        if (expanded) {
            Text(
                if (connection.provider == AssistantProvider.Kelma) AssistantPrivacyDetails else AssistantOwnKeyPrivacyDetails,
                Modifier.padding(start = 20.dp, top = 4.dp),
                color = palette.muted,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
    }
}

/** OpenRouter mode: content goes to OpenRouter and the chosen model's provider, never to Kelma. */
internal fun openRouterDestination(connection: AssistantConnection): String {
    val via = if (connection.destination == "openrouter.ai") "OpenRouter" else "OpenRouter at ${connection.destination}"
    val model = connection.chatModel.ifBlank { "the model you chose" }
    return "$via and the provider of $model (not to Kelma)"
}

internal const val AssistantOwnKeyPrivacyDetails =
    "• Sent: what you type, and the notes, note types, deck names, deck options and review statistics the " +
        "assistant reads to answer — each read is listed in the chat. While you review, the card on screen (its " +
        "fields) goes with your message unless you remove it.\n" +
        "• Where: straight from this device to the service you set up (for OpenRouter: OpenRouter and the " +
        "provider of the model you chose). Their terms and privacy policies apply. Kelma does not receive, " +
        "store or bill these requests.\n" +
        "• Pictures and audio you ask for: the picture's description or the text to speak goes to the image or " +
        "speech model you chose there, and the generated file comes back to this device. It is saved to your " +
        "collection only when you apply the proposal, then syncs like a file you attached.\n" +
        "• Not sent: the rest of your collection, media files, your KelmaSync password or token. Your API key " +
        "stays in this device's keychain and is sent only to that service.\n" +
        "• The chat stays on this device until you start a new chat or close the app.\n" +
        "• Nothing in your collection changes until you apply a proposal, and an applied proposal can be undone."

internal const val AssistantPrivacyDetails =
    "• Sent: what you type, and the notes, note types, deck names, deck options and review statistics the " +
        "assistant reads to answer — each read is listed in the chat. While you review, the card on screen (its " +
        "fields) goes with your message unless you remove it.\n" +
        "• Pictures and audio you ask for: the picture's description or the text to speak goes to Kelma and the " +
        "image or speech provider it uses; the generated file comes back to this device and Kelma does not keep " +
        "either. It is saved to your collection only when you apply the proposal.\n" +
        "• Not sent: the rest of your collection, media files, your KelmaSync password or token.\n" +
        "• The chat stays on this device until you start a new chat or close the app; Kelma does not store it.\n" +
        "• Nothing in your collection changes until you apply a proposal, and an applied proposal can be undone."

@Composable
internal fun AssistantInput(
    text: String,
    onTextChange: (String) -> Unit,
    card: AssistantCardContext?,
    onRemoveCard: () -> Unit,
    busy: Boolean,
    onSend: () -> Unit,
    palette: AssistantPalette,
    desktop: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    // Phones: put the keyboard away on send so the answer and its preview have the screen.
    val submit = {
        if (!desktop) {
            keyboard?.hide()
            focus.clearFocus()
        }
        onSend()
    }
    Column(modifier) {
        card?.let { CardChip(it, onRemoveCard, palette) }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp, max = 180.dp).testTag("assistant-input")
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .onPreviewKeyEvent { event ->
                        val send = desktop && event.type == KeyEventType.KeyDown && event.key == Key.Enter &&
                            (event.isMetaPressed || event.isCtrlPressed)
                        if (send && !busy) submit()
                        send
                    },
                placeholder = { Text(if (card != null) "Ask about this card…" else "Ask or describe a change…", color = palette.muted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.text,
                    unfocusedTextColor = palette.text,
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.border,
                    cursorColor = palette.accent,
                ),
                shape = RoundedCornerShape(12.dp),
            )
            IconButton(onClick = submit, enabled = !busy && (text.isNotBlank() || card != null), modifier = Modifier.testTag("assistant-send")) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = palette.accent, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = palette.accent)
                }
            }
        }
        if (desktop) Text("⌘/Ctrl + Enter to send", color = palette.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** "This card · Hund": the card on screen goes with every message until removed; the next card comes back. */
@Composable
private fun CardChip(card: AssistantCardContext, onRemove: () -> Unit, palette: AssistantPalette) {
    Surface(
        color = palette.surfaceHigh,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.padding(bottom = 6.dp).testTag("assistant-card-chip"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
            Text(
                "This card · ${card.front.oneLine(48).ifEmpty { "(empty)" }}",
                color = palette.text,
                fontSize = 12.sp,
                modifier = Modifier.widthIn(max = 320.dp),
                maxLines = 1,
            )
            IconButton(onClick = onRemove, modifier = Modifier.size(32.dp).testTag("assistant-card-chip-remove")) {
                Icon(Icons.Rounded.Close, contentDescription = "Don't attach this card", tint = palette.muted, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** A failure with the fix next to it (sign in, allow AI processing, retry). */
@Composable
internal fun AssistantErrorBanner(
    message: String,
    actionLabel: String?,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    palette: AssistantPalette,
    actionEnabled: Boolean = true,
) {
    Surface(color = palette.surfaceHigh, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, palette.bad)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f).padding(vertical = 8.dp), color = palette.text, fontSize = 13.sp)
            actionLabel?.let {
                TextButton(onClick = onAction, enabled = actionEnabled, modifier = Modifier.testTag("assistant-error-action")) {
                    Text(it, color = if (actionEnabled) palette.accent else palette.muted, fontWeight = FontWeight.SemiBold)
                }
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = palette.muted) }
        }
    }
}

private val Whitespace = Regex("\\s+")

internal fun String.oneLine(limit: Int): String = replace(Whitespace, " ").trim().let { if (it.length > limit) it.take(limit - 1) + "…" else it }

/** "This chat: 12,345 tokens in · 456 out · $0.0041" when the provider reports usage (and cost). */
internal fun assistantUsageText(state: AssistantUiState): String? {
    if (state.promptTokens == 0 && state.completionTokens == 0 && state.costUsd == null) return null
    val tokens = "This chat: ${groupThousands(state.promptTokens)} tokens in · ${groupThousands(state.completionTokens)} out"
    return state.costUsd?.let { "$tokens · ${formatUsd(it)}" } ?: tokens
}

internal fun formatUsd(value: Double): String {
    if (value > 0 && value < 0.0001) return "<\$0.0001"
    val scaled = kotlin.math.round(value * 10_000).toLong()
    return "\$${scaled / 10_000}.${(scaled % 10_000).toString().padStart(4, '0')}"
}

private fun groupThousands(value: Int): String = value.toString().reversed().chunked(3).joinToString(",").reversed()

@Composable
internal fun AssistantUsageLine(state: AssistantUiState, palette: AssistantPalette) {
    val text = assistantUsageText(state) ?: return
    Text(text, color = palette.muted, fontSize = 12.sp, modifier = Modifier.testTag("assistant-usage"))
}

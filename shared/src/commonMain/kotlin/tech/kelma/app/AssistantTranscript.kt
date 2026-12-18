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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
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

/**
 * The conversation: learner messages, each answer's thinking and steps (folded when done), replies and
 * proposals. Usage is in the ⓘ panel, not here.
 */
@Composable
internal fun AssistantTranscript(
    state: AssistantUiState,
    palette: AssistantPalette,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    empty: @Composable () -> Unit,
    /** Proposals made one after another, shown together (AssistantProposalGroup). */
    proposals: @Composable (List<String>) -> Unit,
) {
    LaunchedEffect(state.entries.size, state.chatId) {
        if (state.entries.isNotEmpty()) listState.animateScrollToItem(state.entries.size - 1)
    }
    if (state.entries.isEmpty()) {
        Box(modifier) { empty() }
        return
    }
    // The learner's own open/fold choice per answer; otherwise an answer is open only while it runs.
    val expanded = remember(state.chatId) { mutableStateMapOf<String, Boolean>() }
    LazyColumn(
        modifier = modifier.testTag("assistant-transcript"),
        state = listState,
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(transcriptItems(state.entries), key = { it.first().key }) { run ->
            when (val entry = run.first()) {
                is AssistantEntry.User -> UserMessage(entry, palette)
                is AssistantEntry.Work -> AssistantWorkView(entry, expanded[entry.key], { expanded[entry.key] = !(expanded[entry.key] ?: entry.live) }, palette)
                is AssistantEntry.Reply -> Text(assistantMarkdown(entry.text), color = palette.text, fontSize = 15.sp, lineHeight = 22.sp)
                is AssistantEntry.Proposal -> proposals(run.map { (it as AssistantEntry.Proposal).proposalId })
            }
        }
    }
}

/** The transcript's items: each entry alone, except proposals made one after another, which go together. */
internal fun transcriptItems(entries: List<AssistantEntry>): List<List<AssistantEntry>> = buildList {
    entries.forEach { entry ->
        val last = lastOrNull()
        if (entry is AssistantEntry.Proposal && last?.first() is AssistantEntry.Proposal) {
            set(size - 1, last + entry)
        } else {
            add(listOf(entry))
        }
    }
}

@Composable
private fun UserMessage(entry: AssistantEntry.User, palette: AssistantPalette) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Surface(
            Modifier.widthIn(max = 560.dp),
            color = palette.surfaceHigh,
            shape = kelmaRounded(14.dp),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                entry.card?.let { Text("About this card: ${it.front.oneLine(80)}", color = palette.muted, fontSize = 12.sp) }
                if (entry.text.isNotEmpty()) Text(entry.text, color = palette.text, fontSize = 15.sp)
            }
        }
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
    val where = assistantDestination(connection)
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

/** Who receives the chat: Kelma and the account's model, OpenRouter and the model's provider, or the endpoint. */
internal fun assistantDestination(connection: AssistantConnection): String = when (connection.provider) {
    AssistantProvider.Kelma -> "Kelma (${connection.destination.ifBlank { "kelma.tech" }}) and the AI model chosen for your account"
    AssistantProvider.OpenRouter -> openRouterDestination(connection)
    AssistantProvider.Custom -> "your endpoint ${connection.destination}"
}

/** OpenRouter mode: content goes to OpenRouter and the chosen model's provider, never to Kelma. */
internal fun openRouterDestination(connection: AssistantConnection): String {
    val via = if (connection.destination == "openrouter.ai") "OpenRouter" else "OpenRouter at ${connection.destination}"
    val model = connection.chatModel.ifBlank { "the model you chose" }
    return "$via and the provider of $model (not to Kelma)"
}

internal const val AssistantOwnKeyPrivacyDetails =
    "• Sent: what you type, and the notes, note types, deck names, deck options and review statistics the " +
        "assistant reads to answer; each read is listed in the chat. While you review, the card on screen (its " +
        "fields) goes with your message unless you remove it.\n" +
        "• Where: straight from this device to the service you set up (for OpenRouter: OpenRouter and the " +
        "provider of the model you chose). Their terms and privacy policies apply. Kelma does not receive, " +
        "store or bill these requests.\n" +
        "• Pictures and audio you ask for: the picture's description or the text to speak goes to the image or " +
        "speech model you chose there, and the generated file comes back to this device. It is saved to your " +
        "collection only when you apply the proposal, then syncs like a file you attached.\n" +
        "• Not sent: the rest of your collection, media files, your KelmaSync password or token. Your API key " +
        "stays in this device's keychain and is sent only to that service.\n" +
        "• Chats are kept on this device until you delete them (Chats › Delete); they are never synced or uploaded.\n" +
        "• Nothing in your collection changes until you apply a proposal, and an applied proposal can be undone."

internal const val AssistantPrivacyDetails =
    "• Sent: what you type, and the notes, note types, deck names, deck options and review statistics the " +
        "assistant reads to answer; each read is listed in the chat. While you review, the card on screen (its " +
        "fields) goes with your message unless you remove it.\n" +
        "• Pictures and audio you ask for: the picture's description or the text to speak goes to Kelma and the " +
        "image or speech provider it uses; the generated file comes back to this device and Kelma does not keep " +
        "either. It is saved to your collection only when you apply the proposal.\n" +
        "• Not sent: the rest of your collection, media files, your KelmaSync password or token.\n" +
        "• Chats are kept on this device until you delete them (Chats › Delete); Kelma does not store them.\n" +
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
    val canSend = !busy && (text.isNotBlank() || card != null)
    // The Kelma scheme's desktop composer: the field, then the shortcut and a Send button under it, as a mail
    // window's; the others keep the send icon beside the field.
    val bevelSend = desktop && kelmaLook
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
                shape = kelmaRounded(12.dp),
            )
            if (bevelSend) return@Row
            IconButton(onClick = submit, enabled = canSend, modifier = Modifier.testTag("assistant-send")) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = palette.accent, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = palette.accent)
                }
            }
        }
        if (bevelSend) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("⌘/Ctrl + Enter", color = palette.muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                if (busy) CircularProgressIndicator(Modifier.padding(end = 10.dp).size(16.dp), color = palette.accent, strokeWidth = 2.dp)
                DesktopUtilityButton(
                    label = "Send",
                    modifier = Modifier.testTag("assistant-send").semantics { contentDescription = "Send" },
                    width = 72.dp,
                    enabled = canSend,
                    onClick = submit,
                )
            }
        } else if (desktop) {
            Text("⌘/Ctrl + Enter to send", color = palette.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** "This card · Hund": the card on screen goes with every message until removed; the next card comes back. */
@Composable
private fun CardChip(card: AssistantCardContext, onRemove: () -> Unit, palette: AssistantPalette) {
    Surface(
        color = palette.surfaceHigh,
        shape = kelmaRounded(16.dp),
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
    Surface(color = palette.surfaceHigh, shape = kelmaRounded(10.dp), border = BorderStroke(1.dp, palette.bad)) {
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

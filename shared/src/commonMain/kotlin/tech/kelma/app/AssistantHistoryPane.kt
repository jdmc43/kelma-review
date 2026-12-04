package tech.kelma.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import tech.kelma.app.assistant.AssistantChatSummary
import tech.kelma.app.assistant.AssistantUiState
import tech.kelma.app.assistant.assistantModelLabel
import kotlin.time.Instant

/**
 * Saved chats (on this device, per account and profile): search, open and continue, start a new one, rename,
 * delete one or all. Deleting asks in place first.
 */
@Composable
internal fun AssistantHistoryPane(model: AssistantScreenModel, state: AssistantUiState, palette: AssistantPalette, modifier: Modifier = Modifier) {
    var query by remember { mutableStateOf("") }
    var reloads by remember { mutableIntStateOf(0) }
    var chats by remember { mutableStateOf<Result<List<AssistantChatSummary>>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query, reloads, state.chatId, state.busy) {
        if (query.isNotEmpty()) delay(200)
        chats = model.controller.chats(query)
    }
    fun change(action: suspend () -> String?) {
        model.scope.launch {
            message = action()
            reloads++
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsField("Search chats", query, { query = it }, palette, tag = "assistant-history-search")
        TextButton(onClick = model::newChat, modifier = Modifier.testTag("assistant-history-new")) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
            Text(" New chat", color = palette.accent)
        }
        val list = chats?.getOrNull().orEmpty()
        when {
            chats == null -> Text("Loading chats…", color = palette.muted, fontSize = 13.sp)
            chats?.isFailure == true -> Text(chats?.exceptionOrNull()?.message ?: "Could not read the chats.", color = palette.bad, fontSize = 13.sp)
            list.isEmpty() -> Text(if (query.isBlank()) "No saved chats yet." else "No chat matches “$query”.", color = palette.muted, fontSize = 13.sp)
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("assistant-history-list")) {
            items(list, key = AssistantChatSummary::id) { chat ->
                ChatRow(
                    chat = chat,
                    current = chat.id == state.chatId,
                    palette = palette,
                    onOpen = { model.openChat(chat.id) },
                    onRename = { title -> change { model.controller.renameChat(chat.id, title) } },
                    onDelete = { change { model.controller.deleteChat(chat.id) } },
                )
                HorizontalDivider(color = palette.border)
            }
        }
        message?.let { Text(it, color = palette.bad, fontSize = 13.sp) }
        if (list.isNotEmpty() && query.isBlank()) DeleteAll(palette) { change { model.controller.deleteAllChats() } }
        Text("Chats are kept on this device until you delete them. They are not synced.", color = palette.muted, fontSize = 12.sp)
    }
}

@Composable
private fun ChatRow(
    chat: AssistantChatSummary,
    current: Boolean,
    palette: AssistantPalette,
    onOpen: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (renaming) {
        var title by remember { mutableStateOf(chat.title) }
        Column(Modifier.padding(vertical = 6.dp)) {
            SettingsField("Chat name", title, { title = it }, palette, tag = "assistant-history-rename-field", onDone = {
                renaming = false
                onRename(title)
            })
            Row {
                TextButton(onClick = { renaming = false; onRename(title) }, enabled = title.isNotBlank(), modifier = Modifier.testTag("assistant-history-rename-save")) {
                    Text("Save", color = palette.accent)
                }
                TextButton(onClick = { renaming = false }) { Text("Cancel", color = palette.secondary) }
            }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).testTag("assistant-history-chat-${chat.id}").padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                chat.title,
                color = if (current) palette.accent else palette.text,
                fontSize = 14.sp,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val model = chat.model.takeIf(String::isNotBlank)?.let { " · ${assistantModelLabel(it)}" }.orEmpty()
            Text(formatChatTime(chat.updatedAtMillis) + model, color = palette.muted, fontSize = 12.sp, maxLines = 1)
        }
        if (confirmDelete) {
            TextButton(onClick = onDelete, modifier = Modifier.testTag("assistant-history-delete-confirm")) { Text("Delete", color = palette.bad) }
            TextButton(onClick = { confirmDelete = false }) { Text("Keep", color = palette.secondary) }
        } else {
            IconButton(onClick = { renaming = true }, modifier = Modifier.testTag("assistant-history-rename")) {
                Icon(Icons.Rounded.Edit, contentDescription = "Rename", tint = palette.muted, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag("assistant-history-delete")) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = palette.muted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun DeleteAll(palette: AssistantPalette, onDelete: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (confirm) {
            Text("Delete every saved chat?", color = palette.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { confirm = false; onDelete() }, modifier = Modifier.testTag("assistant-history-delete-all-confirm")) {
                Text("Delete all", color = palette.bad)
            }
            TextButton(onClick = { confirm = false }) { Text("Keep", color = palette.secondary) }
        } else {
            TextButton(onClick = { confirm = true }, modifier = Modifier.testTag("assistant-history-delete-all")) {
                Text("Delete all chats", color = palette.secondary)
            }
        }
    }
}

/** "Today 14:05" or "2026-12-01 14:05", in this device's time zone. */
private fun formatChatTime(epochMillis: Long): String {
    val zone = TimeZone.currentSystemDefault()
    val at = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
    val today = Instant.fromEpochMilliseconds(currentEpochMillis()).toLocalDateTime(zone).date
    val time = "${at.hour.toString().padStart(2, '0')}:${at.minute.toString().padStart(2, '0')}"
    return if (at.date == today) "Today $time" else "${at.date} $time"
}

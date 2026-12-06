package tech.kelma.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

@Composable
fun SyncConflictDialog(
    conflict: SyncUploadConflict,
    onKeepLocal: (() -> Unit)?,
    onUseServer: () -> Unit,
) {
    val resource = when (conflict.kind) {
        "note" -> "note ${conflict.resourceKey}"
        "deck" -> "deck ${conflict.resourceKey}"
        SchedulerProfileConflictKind -> "your account settings"
        NotetypeConflictKind -> "note type ${notetypeConflictName(conflict.serverJson) ?: conflict.resourceKey}"
        else -> "review ${conflict.resourceKey}"
    }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Sync conflict") },
        text = {
            Column {
            Text(
                when (conflict.kind) {
                    "review" ->
                        "Your account already has a different record of this review. " +
                            "Use your account's copy to continue."
                    SchedulerProfileConflictKind ->
                        "Another device changed your account settings at the same time. Keep this device's " +
                            "version to send it again, or use your account's version (this device's own " +
                            "settings stay as they are)."
                    else ->
                        "This device and your account both changed $resource. Which version do you want to keep?"
                },
            )
            KelmaTip(Tip.SyncConflict, Modifier.padding(top = 12.dp))
            }
        },
        confirmButton = {
            onKeepLocal?.let { action ->
                TextButton(onClick = action) { Text("Keep this device's version") }
            }
        },
        dismissButton = {
            TextButton(onClick = onUseServer) { Text("Use the account's version") }
        },
    )
}

/** The note type's name in a conflict's server copy. */
private fun notetypeConflictName(serverJson: String): String? = runCatching {
    (Json.parseToJsonElement(serverJson) as? JsonObject)?.get("name")?.jsonPrimitive?.content
}.getOrNull()?.takeIf(String::isNotBlank)

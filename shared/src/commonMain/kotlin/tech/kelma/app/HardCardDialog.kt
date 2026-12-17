package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Shown when a fourth Again ends a card's learning run ("Wait longer after repeated Agains", FSRS-7's policy v5): more
 * tries today won't help much, so the card comes back tomorrow, and a better card often helps more than repetition.
 */
@Composable
internal fun HardCardDialog(
    onEdit: () -> Unit,
    onSuspend: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("hard-card-dialog"),
        title = { Text("This card is hard to learn right now") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "You missed it four times. More tries today won't help much, so it comes back tomorrow.",
                )
                Text(
                    "A hint, an example, a picture or splitting it into smaller cards often helps more than " +
                        "repeating it.",
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("hard-card-tomorrow")) {
                Text("See it tomorrow")
            }
        },
        dismissButton = {
            Column {
                TextButton(onClick = onEdit, modifier = Modifier.testTag("hard-card-edit")) { Text("Edit the card") }
                TextButton(onClick = onSuspend, modifier = Modifier.testTag("hard-card-suspend")) { Text("Suspend it") }
            }
        },
    )
}

package tech.kelma.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** The questions the reviewer asks before a card or note action that can't be taken back with Undo. */
internal enum class ReviewConfirmation(val title: String, val text: String, val confirm: String) {
    CreateCopy("Create Copy", "Create a new note with the same fields, tags, cards, and decks?", "Create Copy"),
    DeleteNote("Delete Note", "Delete this note and all of its cards? This action will synchronize.", "Delete"),
    ResetCard(
        "Reset Card",
        "Reset this card to New? Its review history will be kept, but this device will schedule it as a new card.",
        "Reset",
    ),
}

@Composable
internal fun ReviewConfirmationDialog(confirmation: ReviewConfirmation, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(confirmation.title) },
        text = { Text(confirmation.text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmation.confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

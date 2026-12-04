package tech.kelma.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colors for the shared Add dialogs so they can match either platform palette. */
data class AddDialogPalette(
    val surface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val codeSurface: Color,
    val border: Color,
)

@Composable
fun EditorHelpDialog(palette: AddDialogPalette, onDismiss: () -> Unit) {
    AddInfoDialog("Editor help", "Formatting and shortcuts", palette, onDismiss) {
        HelpLine("Type", "Choose the note type; each one generates its own cards. Fields… and Cards… change it.", palette)
        HelpLine("Deck", "Pick an existing deck or type a new name to create one.", palette)
        HelpLine("Toolbar", "Bold, italic, underline, super/subscript, color, lists, alignment and math.", palette)
        HelpLine("Pin a field", "Keeps its contents after adding, for entering related cards quickly.", palette)
        HelpLine("Preview", "Shows how a field's formatting will look on the card.", palette)
        HelpLine("Add", "Ctrl or Cmd + Enter adds the note without leaving the keyboard.", palette)
    }
}

@Composable
fun HistoryDialog(history: List<String>, palette: AddDialogPalette, onDismiss: () -> Unit) {
    AddInfoDialog("History", "Added this session", palette, onDismiss) {
        if (history.isEmpty()) {
            Text("Nothing added yet.", color = palette.textMuted, fontSize = 14.sp)
        } else {
            history.forEach { entry ->
                Text(
                    entry,
                    color = palette.textSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun AddInfoDialog(
    title: String,
    subtitle: String,
    palette: AddDialogPalette,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = palette.accent, fontWeight = FontWeight.Bold)
            }
        },
        title = {
            Column {
                Text(title, color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = palette.textMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
        },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                content()
            }
        },
    )
}

@Composable
private fun HelpLine(term: String, description: String, palette: AddDialogPalette) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(term, color = palette.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(description, color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 1.dp))
    }
}

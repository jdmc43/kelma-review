package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Help's entries; an entry is left out when its action is null (no assistant, starter deck already added). */
internal data class HelpActions(
    val onStartQuestion: () -> Unit,
    val onGuidedReview: () -> Unit,
    val onShowTipsAgain: () -> Unit,
    val onAddStarterDeck: (() -> Unit)? = null,
    val onAskAssistant: (() -> Unit)? = null,
)

/** Help (deck list, command palette): the ways in again, the guided review, tips, and the assistant. */
@Composable
internal fun HelpDialog(actions: HelpActions, onDismiss: () -> Unit) {
    fun run(action: () -> Unit): () -> Unit = {
        onDismiss()
        action()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("help-dialog"),
        title = { Text("Help") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.onAskAssistant?.let {
                    HelpEntry(
                        "How do I…?",
                        "Short answers about Kelma Review. Ask the assistant in your own words; it can also do it for you.",
                        "help-assistant",
                        run(it),
                    )
                }
                HelpEntry(
                    "Guided first review",
                    "Two minutes on the real reviewer: revealing, rating, what's due, undo.",
                    "help-guided-review",
                    run(actions.onGuidedReview),
                )
                actions.onAddStarterDeck?.let {
                    HelpEntry("Add the starter deck", "Eleven cards that show each kind of card once.", "help-starter-deck", run(it))
                }
                HelpEntry(
                    "How do you want to start?",
                    "Import from Anki, sign in for your Kelma Immersion cards, or start fresh.",
                    "help-start",
                    run(actions.onStartQuestion),
                )
                HelpEntry("Show tips again", "Each tip shows once more, the next time its feature appears.", "help-tips", run(actions.onShowTipsAgain))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun HelpEntry(title: String, text: String, tag: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        color = if (isDesktopApp) KelmaDesktopColors.SurfaceHigh else KelmaColors.SurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (isDesktopApp) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(title, color = onboardingText(), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(text, color = onboardingSecondary(), fontSize = 13.sp)
        }
    }
}

package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What an empty deck list offers: bring cards in, make your own, or start with Kelma's starter deck. */
internal data class EmptyDeckListActions(
    val onImport: () -> Unit,
    /** Desktop creates an empty deck; phones go to Add, where the first card makes its deck. */
    val onCreate: () -> Unit,
    /** Null once the collection has the starter deck. */
    val onStarterDeck: (() -> Unit)?,
)

@Composable
internal fun EmptyDeckList(actions: EmptyDeckListActions, modifier: Modifier = Modifier) {
    val desktop = isDesktopApp
    Column(modifier.testTag("empty-deck-list"), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("No decks yet", color = onboardingText(), fontSize = if (desktop) 16.sp else 20.sp, fontWeight = FontWeight.Bold)
        Text(
            "Bring cards in, make your own, or start with a small starter deck.",
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
            color = onboardingSecondary(),
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        if (desktop) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                DesktopUtilityButton("Import a file", Modifier.testTag("empty-deck-list-import"), onClick = actions.onImport)
                DesktopUtilityButton("Create a deck", Modifier.testTag("empty-deck-list-create"), onClick = actions.onCreate)
                actions.onStarterDeck?.let {
                    DesktopGoldButton("Try a starter deck", width = 170.dp, height = 30.dp, Modifier.testTag("empty-deck-list-starter"), onClick = it)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                actions.onStarterDeck?.let {
                    Button(
                        onClick = it,
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("empty-deck-list-starter"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = KelmaColors.Gold, contentColor = KelmaColors.Background),
                    ) { Text("Try a starter deck", fontWeight = FontWeight.Bold) }
                }
                MobileEmptyAction("Import a file", "empty-deck-list-import", actions.onImport)
                MobileEmptyAction("Add your first card", "empty-deck-list-create", actions.onCreate)
            }
        }
    }
}

@Composable
private fun MobileEmptyAction(label: String, tag: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(50.dp).testTag(tag),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, KelmaColors.SurfaceBorder),
    ) { Text(label, color = KelmaColors.GoldSoft, fontWeight = FontWeight.SemiBold) }
}

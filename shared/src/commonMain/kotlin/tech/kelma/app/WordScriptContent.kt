package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.words.ShownText
import tech.kelma.app.words.WordScript

/** A word as its language's script setting shows it; Hybrid, its romanization after it, muted. */
@Composable
internal fun ShownWord(shown: ShownText, colors: WordsColors, fontSize: Int, modifier: Modifier = Modifier, color: Color = colors.primary) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(shown.text, color = color, fontSize = fontSize.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        shown.roman?.let { Text(it, color = colors.muted, fontSize = (fontSize - 2).sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Original script ▾ / Hybrid ▾ / Romanized only ▾: for a language written in another script than Latin. */
@Composable
internal fun WordScriptMenu(view: WordsView, colors: WordsColors, fontSize: Int) {
    if (!view.display.romanizes) return
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("words-script")) {
            Text("${view.display.script.label} ▾", color = colors.primary, fontSize = fontSize.sp, maxLines = 1)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            WordScript.entries.forEach { script ->
                DropdownMenuItem(
                    text = { Text(script.label) },
                    onClick = { open = false; view.onScript(script) },
                    modifier = Modifier.testTag("words-script-${script.key}"),
                )
            }
        }
    }
}

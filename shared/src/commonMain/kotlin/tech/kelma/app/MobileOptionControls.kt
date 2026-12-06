package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The phone Options page's controls: each shows, under it, why one would change it (OptionGuides).

@Composable
internal fun <T> MobileEnumOption(
    label: String,
    selected: T,
    choices: List<T>,
    choiceLabel: (T) -> String,
    onSelect: (T) -> Unit,
    tag: String,
    guide: OptionGuide? = null,
    recommended: T? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = KelmaColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
        Box {
            Surface(
                Modifier.fillMaxWidth().clickable { expanded = true }.testTag(tag),
                color = KelmaColors.Background,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, KelmaColors.SurfaceBorder),
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(choiceLabel(selected), Modifier.weight(1f), color = KelmaColors.TextPrimary, fontSize = 14.sp)
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = KelmaColors.TextSecondary)
                }
            }
            DropdownMenu(expanded, { expanded = false }) {
                choices.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(choiceLabel(choice) + if (choice == recommended) " (recommended)" else "") },
                        onClick = { expanded = false; onSelect(choice) },
                    )
                }
            }
        }
        guide?.let { MobileOptionWhy(it) }
    }
}

@Composable
internal fun MobileOptionSection(
    title: String,
    muted: Boolean = false,
    shows: List<OptionsSectionId> = emptyList(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val target = rememberOptionsTargetSection(shows)
    Surface(
        Modifier.fillMaxWidth().then(target.modifier), color = KelmaColors.Surface, shape = RoundedCornerShape(16.dp),
        border = target.border(KelmaColors.SurfaceBorder, KelmaColors.Gold),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = if (muted) KelmaColors.TextMuted else KelmaColors.GoldSoft,
                fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
internal fun MobileToggleOption(
    label: String,
    checked: Boolean,
    tag: String,
    guide: OptionGuide? = null,
    onChecked: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = KelmaColors.TextPrimary, fontSize = 15.sp, lineHeight = 21.sp)
            Switch(checked, onChecked, Modifier.testTag(tag))
        }
        guide?.let { MobileOptionWhy(it) }
    }
}

/** Why one would change a setting, and what Kelma recommends, under the setting. */
@Composable
internal fun MobileOptionWhy(guide: OptionGuide) {
    Text(guide.text, color = KelmaColors.TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
internal fun MobileOptionField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    tag: String? = null,
    supporting: String? = null,
    minLines: Int = 1,
    guide: OptionGuide? = null,
) {
    val help = listOfNotNull(supporting, guide?.text).joinToString(" ").takeIf(String::isNotEmpty)
    OutlinedTextField(
        value, onValueChange,
        modifier = Modifier.fillMaxWidth().then(if (tag == null) Modifier else Modifier.testTag(tag)),
        label = { Text(label) },
        supportingText = help?.let { text -> { Text(text) } },
        minLines = minLines,
        shape = RoundedCornerShape(12.dp),
    )
}

package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The desktop Options page's controls: each shows, under it, why one would change it (OptionGuides).

@Composable
internal fun <T> EnumOption(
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
        Text(label, color = KelmaDesktopColors.TextSecondary, fontSize = 12.sp)
        Box {
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { expanded = true }.testTag(tag),
                color = KelmaDesktopColors.Background,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, KelmaDesktopColors.Border),
            ) {
                Row(
                    Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(choiceLabel(selected), Modifier.weight(1f), color = KelmaDesktopColors.TextPrimary, fontSize = 13.sp)
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = KelmaDesktopColors.TextSecondary)
                }
            }
            DropdownMenu(expanded, { expanded = false }, containerColor = KelmaDesktopColors.Surface) {
                choices.forEach { choice ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                choiceLabel(choice) + if (choice == recommended) " (recommended)" else "",
                                color = KelmaDesktopColors.TextPrimary,
                            )
                        },
                        onClick = { expanded = false; onSelect(choice) },
                    )
                }
            }
        }
        guide?.let { OptionWhy(it) }
    }
}

/** The deck's name as the page title, and the way to change deck: it opens the list of decks. */
@Composable
internal fun DeckSelector(deckNames: List<String>, selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (hovered || expanded) KelmaDesktopColors.SurfaceHigh else Color.Transparent)
                .hoverable(interactions)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = interactions, indication = null) { expanded = true }
                .padding(start = 8.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                .testTag("options-deck-selector"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                selected,
                color = KelmaDesktopColors.TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                Icons.Rounded.ExpandMore,
                contentDescription = "Choose deck",
                tint = KelmaDesktopColors.TextSecondary,
                modifier = Modifier.padding(start = 4.dp).size(24.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 260.dp),
            containerColor = KelmaDesktopColors.Surface,
        ) {
            deckNames.forEach { name ->
                DropdownMenuItem(
                    text = {
                        Text(
                            name,
                            color = KelmaDesktopColors.TextPrimary,
                            fontWeight = if (name == selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    onClick = { onSelect(name); expanded = false },
                )
            }
        }
    }
}

@Composable
internal fun OptionsSection(
    title: String,
    shows: List<OptionsSectionId> = emptyList(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val target = rememberOptionsTargetSection(shows)
    Surface(
        modifier = Modifier.fillMaxWidth().then(target.modifier),
        color = KelmaDesktopColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = target.border(KelmaDesktopColors.Border, KelmaDesktopColors.Accent),
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(title.uppercase(), color = KelmaDesktopColors.TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
internal fun NumberOption(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    tag: String? = null,
    guide: OptionGuide? = null,
) = TextOption(label, value, { onChange(it.filter { char -> char.isDigit() || char == '.' }) }, "", tag = tag, guide = guide)

@Composable
internal fun TextOption(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    minLines: Int = 1,
    tag: String? = null,
    guide: OptionGuide? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth().then(if (tag == null) Modifier else Modifier.testTag(tag)),
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            minLines = minLines,
            singleLine = minLines == 1,
        )
        guide?.let { OptionWhy(it) }
    }
}

@Composable
internal fun ToggleOption(
    label: String,
    checked: Boolean,
    tag: String? = null,
    guide: OptionGuide? = null,
    onChecked: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), color = KelmaDesktopColors.TextPrimary, fontSize = 13.sp)
            Switch(
                checked = checked,
                onCheckedChange = onChecked,
                modifier = if (tag == null) Modifier else Modifier.testTag(tag),
                colors = SwitchDefaults.colors(checkedTrackColor = KelmaDesktopColors.Gold),
            )
        }
        guide?.let { OptionWhy(it) }
    }
}

/** Why one would change a setting, and what Kelma recommends, under the setting. */
@Composable
internal fun OptionWhy(guide: OptionGuide) {
    Text(guide.text, color = KelmaDesktopColors.TextMuted, fontSize = 12.sp, lineHeight = 16.sp)
}

@Composable
internal fun FixedSwitch(label: String, checked: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), color = KelmaDesktopColors.TextPrimary, fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = null, enabled = false)
    }
}

@Composable
internal fun DisabledOption(label: String) {
    Row(
        Modifier.fillMaxWidth().alpha(0.42f).semantics(mergeDescendants = true) { disabled() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), color = KelmaDesktopColors.TextSecondary, fontSize = 13.sp)
        Text("—", color = KelmaDesktopColors.TextMuted)
    }
}

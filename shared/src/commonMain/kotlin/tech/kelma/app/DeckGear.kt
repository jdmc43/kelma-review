package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class DeckAction(val label: String, val icon: ImageVector) {
    AddCards("Add cards", Icons.Rounded.Add),
    BrowseCards("Browse cards", Icons.Rounded.Search),
    Options("Options", Icons.Rounded.Tune),
    Export("Export", Icons.Rounded.FileUpload),
    Rename("Rename", Icons.Rounded.Edit),
    Delete("Delete", Icons.Rounded.Delete),
}

/**
 * The deck list's one ⚙, at the start of its header: choose a deck, then what to do with it. A menu on desktop,
 * a sheet on phones; both list the decks as the deck list does, then the chosen deck's actions. With a single
 * deck there is nothing to choose.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeckGear(decks: List<DeckSummary>, management: DeckManagementActions, desktop: Boolean) {
    var open by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<DeckSummary?>(null) }
    var renaming by remember { mutableStateOf<DeckSummary?>(null) }
    var deleting by remember { mutableStateOf<DeckSummary?>(null) }
    if (decks.isEmpty()) return
    fun show() {
        chosen = decks.singleOrNull()
        open = true
    }
    fun close() {
        open = false
        chosen = null
    }
    fun act(deck: DeckSummary, action: DeckAction) {
        close()
        when (action) {
            DeckAction.AddCards -> management.onAddCards(deck.name)
            DeckAction.BrowseCards -> management.onBrowseCards(deck.name)
            DeckAction.Options -> management.onOptions(deck.name)
            DeckAction.Export -> management.onExport(deck.name)
            DeckAction.Rename -> renaming = deck
            DeckAction.Delete -> deleting = deck
        }
    }
    val steps: @Composable ColumnScope.() -> Unit = {
        when (val deck = chosen) {
            null -> DeckChoices(decks, desktop, onChoose = { chosen = it })
            else -> DeckActions(
                deck = deck,
                desktop = desktop,
                onBack = if (decks.size > 1) ({ chosen = null }) else null,
                onAction = { act(deck, it) },
            )
        }
    }
    if (desktop) {
        Box {
            DesktopIconButton(Icons.Rounded.Settings, "Manage a deck", Modifier.testTag("deck-gear"), ::show)
            DropdownMenu(
                expanded = open,
                onDismissRequest = ::close,
                modifier = Modifier.width(240.dp),
                shape = RoundedCornerShape(12.dp),
                containerColor = KelmaDesktopColors.Surface,
                border = BorderStroke(1.dp, KelmaDesktopColors.Border),
                content = steps,
            )
        }
    } else {
        IconButton(onClick = ::show, modifier = Modifier.size(36.dp).testTag("deck-gear")) {
            Icon(Icons.Rounded.Settings, "Manage a deck", Modifier.size(22.dp), tint = KelmaColors.TextSecondary)
        }
        if (open) {
            ModalBottomSheet(onDismissRequest = ::close, containerColor = KelmaColors.Surface) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp), content = steps)
            }
        }
    }
    renaming?.let { deck ->
        RenameDeckDialog(
            deckName = deck.name,
            existingDeckNames = decks.map(DeckSummary::name).toSet(),
            onRename = { newName -> management.onRename(deck.name, newName) },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { deck ->
        DeleteDeckDialog(
            deckName = deck.name,
            onDelete = { management.onDelete(deck.name) },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun DeckChoices(decks: List<DeckSummary>, desktop: Boolean, onChoose: (DeckSummary) -> Unit) {
    GearTitle("Choose a deck", desktop)
    deckListRows(decks, emptySet()).forEach { row ->
        GearRow(
            label = row.deck.name.substringAfterLast("::"),
            desktop = desktop,
            modifier = Modifier.testTag("deck-gear-choose-${row.deck.id}"),
            indent = ((if (desktop) 14 else 18) * row.depth).dp,
            trailing = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            onClick = { onChoose(row.deck) },
        )
    }
}

@Composable
private fun DeckActions(deck: DeckSummary, desktop: Boolean, onBack: (() -> Unit)?, onAction: (DeckAction) -> Unit) {
    val title = deck.name.split("::").joinToString(" › ")
    if (onBack == null) {
        GearTitle(title, desktop)
    } else {
        GearRow(
            label = title,
            desktop = desktop,
            modifier = Modifier.testTag("deck-gear-back"),
            leading = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            color = gearColor(desktop, secondary = true),
            onClick = onBack,
        )
    }
    GearDivider(desktop)
    DeckAction.entries.forEach { action ->
        if (action == DeckAction.Delete) GearDivider(desktop)
        GearRow(
            label = action.label,
            desktop = desktop,
            modifier = Modifier.testTag("deck-menu-${action.label.lowercase().replace(' ', '-')}"),
            leading = action.icon,
            color = if (action == DeckAction.Delete) KelmaColors.Bad else gearColor(desktop),
            onClick = { onAction(action) },
        )
    }
}

@Composable
private fun GearTitle(text: String, desktop: Boolean) {
    Text(
        text,
        Modifier.padding(horizontal = if (desktop) 14.dp else 24.dp, vertical = if (desktop) 6.dp else 10.dp),
        color = if (desktop) KelmaDesktopColors.TextMuted else KelmaColors.TextPrimary,
        fontSize = if (desktop) 12.sp else 18.sp,
        fontWeight = if (desktop) FontWeight.Normal else FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun GearDivider(desktop: Boolean) = HorizontalDivider(
    Modifier.padding(horizontal = if (desktop) 8.dp else 24.dp, vertical = 4.dp),
    color = if (desktop) KelmaDesktopColors.Border else KelmaColors.Hairline,
)

private fun gearColor(desktop: Boolean, secondary: Boolean = false): Color = when {
    desktop && secondary -> KelmaDesktopColors.TextSecondary
    desktop -> KelmaDesktopColors.TextPrimary
    secondary -> KelmaColors.TextSecondary
    else -> KelmaColors.TextPrimary
}

/** One line of the gear's menu or sheet: compact on desktop, a comfortable touch target on phones. */
@Composable
private fun GearRow(
    label: String,
    desktop: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    leading: ImageVector? = null,
    trailing: ImageVector? = null,
    indent: Dp = 0.dp,
    color: Color = gearColor(desktop),
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (desktop) 34.dp else 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = if (desktop) 14.dp else 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.let {
            Icon(it, contentDescription = null, modifier = Modifier.size(if (desktop) 17.dp else 22.dp), tint = color)
            Spacer(Modifier.width(if (desktop) 12.dp else 18.dp))
        }
        Text(
            label,
            Modifier.weight(1f).padding(start = indent),
            color = color,
            fontSize = if (desktop) 13.sp else 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        trailing?.let {
            Icon(
                it,
                contentDescription = null,
                modifier = Modifier.size(if (desktop) 16.dp else 20.dp),
                tint = if (desktop) KelmaDesktopColors.TextMuted else KelmaColors.TextMuted,
            )
        }
    }
}

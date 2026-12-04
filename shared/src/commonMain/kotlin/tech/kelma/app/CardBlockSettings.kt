package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The selected block's settings: what it shows, its look, and moving or removing it. */
@Composable
internal fun CardBlockSettings(
    block: DesignBlock,
    draft: NotetypeDraft,
    palette: DesignerPalette,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onChange: (DesignBlock) -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit,
) {
    val fields = draft.fields.map(DraftField::name)
    Surface(
        Modifier.fillMaxWidth().padding(start = if (palette.desktop) 16.dp else 8.dp),
        color = palette.background,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (block) {
                is FieldBlock -> FieldSettings(block, fields, palette, onChange)
                is TextBlock -> TextSettings(block, palette, onChange)
                is TypeAnswerBlock -> TypeAnswerSettings(block, fields, palette, onChange)
                is FrontSideBlock -> Note("Shows the whole front again, so the answer reads in context.", palette)
                is DividerBlock -> Note(
                    if (block.answer) "A line where the answer starts; review scrolls here." else "A line between blocks.",
                    palette,
                )
                is CustomBlock -> CustomSettings(block, palette, onChange)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DesignerChip("Move up", false, palette, enabled = canMoveUp) { onMove(-1) }
                DesignerChip("Move down", false, palette, enabled = canMoveDown) { onMove(1) }
                DesignerChip("Remove", false, palette, modifier = Modifier.testTag("designer-remove-block"), onClick = onDelete)
            }
        }
    }
}

@Composable
private fun FieldSettings(block: FieldBlock, fields: List<String>, palette: DesignerPalette, onChange: (DesignBlock) -> Unit) {
    Choice("Field", block.field, fields, palette) { onChange(block.copy(field = it)) }
    StyleControls(block.style, palette) { onChange(block.copy(style = it)) }
    val conditions = listOf("Always") + fields.map { if (it == block.field) "When $it has content" else "Only when $it has content" }
    val current = block.onlyWhen?.let { condition -> fields.indexOf(condition).takeIf { it >= 0 }?.plus(1) } ?: 0
    Choice("Show", conditions[current], conditions, palette) { label ->
        val index = conditions.indexOf(label)
        onChange(block.copy(onlyWhen = if (index <= 0) null else fields[index - 1]))
    }
}

@Composable
private fun TextSettings(block: TextBlock, palette: DesignerPalette, onChange: (DesignBlock) -> Unit) {
    // Kept locally so clearing the box to retype doesn't turn the block into an empty element.
    var text by remember(block.text) { mutableStateOf(block.text) }
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed.replace("{{", "{").replace("}}", "}")
            if (text.isNotBlank()) onChange(block.copy(text = text))
        },
        label = { Text("Text") },
        modifier = Modifier.fillMaxWidth().testTag("designer-text"),
        singleLine = true,
    )
    StyleControls(block.style, palette) { onChange(block.copy(style = it)) }
}

@Composable
private fun TypeAnswerSettings(block: TypeAnswerBlock, fields: List<String>, palette: DesignerPalette, onChange: (DesignBlock) -> Unit) {
    Choice("Answer field", block.field, fields, palette) { onChange(block.copy(field = it)) }
    if (block.mode != "cloze:") {
        Toggle("Ignore accents (é counts as e)", block.mode == "nc:", palette) { onChange(block.copy(mode = if (it) "nc:" else "")) }
    }
    Note("On the back, put another typed-answer box or the front of the card: the comparison shows there.", palette)
}

@Composable
private fun CustomSettings(block: CustomBlock, palette: DesignerPalette, onChange: (DesignBlock) -> Unit) {
    var markup by remember(block.markup) { mutableStateOf(block.markup) }
    Note("HTML the designer has no buttons for (scripts, conditional groups, hand-made layouts). It stays exactly as written.", palette)
    OutlinedTextField(
        value = markup,
        onValueChange = { markup = it },
        modifier = Modifier.fillMaxWidth().testTag("designer-custom-html"),
        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        minLines = 3,
    )
    if (markup != block.markup) {
        DesignerChip("Apply HTML", false, palette, bold = true) { onChange(block.copy(markup = markup)) }
    }
}

/** Bold, italic, underline, size, colour and alignment buttons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StyleControls(style: BlockStyle, palette: DesignerPalette, onChange: (BlockStyle) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StyleButton("B", "Bold", style.bold, palette, TextStyle(fontWeight = FontWeight.Bold)) { onChange(style.copy(bold = !style.bold)) }
        StyleButton("I", "Italic", style.italic, palette, TextStyle(fontStyle = FontStyle.Italic)) { onChange(style.copy(italic = !style.italic)) }
        StyleButton("U", "Underline", style.underline, palette, TextStyle(textDecoration = TextDecoration.Underline)) {
            onChange(style.copy(underline = !style.underline))
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BlockSize.entries.forEach { size ->
            val selected = BlockSize.of(style.fontSize) == size || (size == BlockSize.Normal && style.fontSize == null)
            DesignerChip(size.label, selected, palette, description = "Size ${size.label}") { onChange(style.copy(fontSize = size.css)) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DesignerChip("Default", style.align == null, palette, description = "Default alignment") { onChange(style.copy(align = null)) }
        BlockAlign.entries.forEach { align ->
            DesignerChip(align.label, style.align == align, palette, description = "Align ${align.label}") { onChange(style.copy(align = align)) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Swatch(null, style.colour == null, palette) { onChange(style.copy(colour = null)) }
        CardPalette.colours.forEach { colour ->
            Swatch(colour, CardPalette.colourOf(style.colour) == colour, palette) { onChange(style.copy(colour = colour.css)) }
        }
    }
}

@Composable
private fun StyleButton(label: String, description: String, selected: Boolean, palette: DesignerPalette, look: TextStyle, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.size(palette.control)
            .semantics {
                role = Role.Button
                this.selected = selected
                contentDescription = description
            }
            .clickable(onClick = onClick),
        color = if (selected) palette.surfaceHigh else palette.surface,
        shape = RoundedCornerShape(7.dp),
        border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
    ) {
        Box(contentAlignment = Alignment.Center) { Text(label, color = palette.text, fontSize = 15.sp, style = look) }
    }
}

/** A colour swatch: the light value on the left half, the dark-card value on the right. */
@Composable
private fun Swatch(colour: CardColour?, selected: Boolean, palette: DesignerPalette, onClick: () -> Unit) {
    val size = if (palette.desktop) 26.dp else 36.dp
    Box(
        Modifier.size(size)
            .semantics {
                role = Role.Button
                this.selected = selected
                contentDescription = colour?.label?.let { "Colour $it" } ?: "Default colour"
            }
            .border(if (selected) 2.dp else 1.dp, if (selected) palette.accent else palette.border, CircleShape)
            .padding(3.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (colour == null) {
            Text("–", color = palette.secondary, fontSize = 13.sp)
        } else {
            Row(Modifier.size(size - 6.dp)) {
                Box(Modifier.weight(1f).size(size).background(colour.light.toColor(), RoundedCornerShape(topStart = 50f, bottomStart = 50f)))
                Box(Modifier.weight(1f).size(size).background(colour.dark.toColor(), RoundedCornerShape(topEnd = 50f, bottomEnd = 50f)))
            }
        }
    }
}

@Composable
internal fun Choice(label: String, selected: String, options: List<String>, palette: DesignerPalette, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = palette.secondary, fontSize = 13.sp)
        Box {
            DesignerChip("$selected ▾", false, palette, description = "$label: $selected") { open = true }
            DropdownMenu(open, { open = false }, containerColor = palette.surface) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(option, color = palette.text) }, onClick = { open = false; onSelect(option) })
                }
            }
        }
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, palette: DesignerPalette, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = palette.text, fontSize = 13.sp)
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = palette.accent))
    }
}

@Composable
internal fun Note(text: String, palette: DesignerPalette) = Text(text, color = palette.muted, fontSize = 12.sp)

private fun String.toColor(): Color = Color(removePrefix("#").toLong(16) or 0xFF000000)

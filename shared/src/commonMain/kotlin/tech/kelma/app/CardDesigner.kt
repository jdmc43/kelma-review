package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The card designer for the open template side: its blocks in order, the selected block's settings right
 * under it, and Add block. Every change rewrites the side's template through [CardLayout], so what it builds
 * is ordinary template HTML.
 */
@Composable
internal fun CardDesigner(model: NotetypeEditorModel, palette: DesignerPalette, modifier: Modifier = Modifier) {
    val draft = model.draft ?: return
    val html = model.sideHtml
    val layout = remember(html) { CardLayout.parse(html) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (layout.blocks.isEmpty()) {
            Text("This side is empty. Add a field to show something.", color = palette.muted, fontSize = 13.sp)
        }
        layout.blocks.forEachIndexed { index, block ->
            val selected = model.selectedBlock == index
            BlockRow(block, draft, selected, palette) { model.selectedBlock = if (selected) null else index }
            if (selected) {
                CardBlockSettings(
                    block = block,
                    draft = draft,
                    palette = palette,
                    canMoveUp = index > 0,
                    canMoveDown = index < layout.blocks.lastIndex,
                    onChange = { changed -> model.editLayout { it.replace(index, changed) } },
                    onMove = { offset ->
                        model.editLayout { it.move(index, index + offset) }
                        model.selectedBlock = index + offset
                    },
                    onDelete = {
                        model.editLayout { it.remove(index) }
                        model.selectedBlock = null
                    },
                )
            }
        }
        AddBlockButton(draft, model.side, palette) { block ->
            val at = (model.selectedBlock?.plus(1)) ?: layout.blocks.size
            model.editLayout { it.insert(at, block) }
            model.selectedBlock = at
        }
    }
}

@Composable
private fun BlockRow(block: DesignBlock, draft: NotetypeDraft, selected: Boolean, palette: DesignerPalette, onClick: () -> Unit) {
    val (kind, title, detail) = block.describe(draft)
    Surface(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = if (palette.desktop) 44.dp else 56.dp)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = listOf(kind, title, detail).filter(String::isNotBlank).joinToString(", ")
            }
            .clickable(onClick = onClick)
            .testTag("designer-block"),
        color = if (selected) palette.surfaceHigh else palette.surface,
        shape = RoundedCornerShape(if (palette.desktop) 9.dp else 14.dp),
        border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                kind.uppercase(),
                Modifier.padding(end = 10.dp),
                color = if (block is CustomBlock) palette.muted else palette.accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = palette.text,
                    fontSize = if (palette.desktop) 14.sp else 16.sp,
                    fontFamily = if (block is CustomBlock) FontFamily.Monospace else FontFamily.Default,
                    maxLines = if (block is CustomBlock) 3 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (detail.isNotEmpty()) Text(detail, color = palette.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A block's kind, title and a one-line summary of its settings, as the block list shows them. */
internal fun DesignBlock.describe(draft: NotetypeDraft): Triple<String, String, String> = when (this) {
    is FieldBlock -> Triple(
        if (isCloze) "Cloze" else "Field",
        field,
        listOfNotNull(
            style.summary().takeIf(String::isNotEmpty),
            onlyWhen?.let { if (it == field) "Hidden when empty" else "Only when $it has content" },
            filter.takeIf { it.isNotEmpty() && !isCloze }?.let { "Shown with {{$it…}}" },
            "No field called $field".takeIf { field !in draft.fields.map(DraftField::name) && field !in SpecialTemplateFields },
        ).joinToString(" · "),
    )
    is TextBlock -> Triple("Text", text, style.summary())
    is TypeAnswerBlock -> Triple(
        "Typed answer",
        field,
        when (mode) {
            "nc:" -> "Ignores accents"
            "cloze:" -> "Type the cloze answers"
            else -> "Type the field, then see what you got right"
        },
    )
    is FrontSideBlock -> Triple("Front", "The front of the card", "Shown again above the answer")
    is DividerBlock -> Triple("Divider", if (answer) "Answer starts here" else "Line", "")
    is CustomBlock -> Triple("Custom HTML", markup.trim().take(240), "Kept exactly as written")
}

internal fun BlockStyle.summary(): String = listOfNotNull(
    "Bold".takeIf { bold },
    "Italic".takeIf { italic },
    "Underlined".takeIf { underline },
    fontSize?.let { size -> BlockSize.of(size)?.label ?: "Size $size" },
    colour?.let { CardPalette.colourOf(it)?.label ?: "Colour $it" },
    align?.label,
    "Custom style".takeIf { other.isNotEmpty() },
).joinToString(" · ")

@Composable
private fun AddBlockButton(draft: NotetypeDraft, side: TemplateSide, palette: DesignerPalette, onAdd: (DesignBlock) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val fields = draft.fields.map(DraftField::name)
    Box {
        DesignerChip("+ Add block", selected = false, palette = palette, bold = true, modifier = Modifier.testTag("designer-add-block")) {
            open = true
        }
        DropdownMenu(open, { open = false }, containerColor = palette.surface) {
            @Composable
            fun item(label: String, block: DesignBlock) = DropdownMenuItem(
                text = { Text(label, color = palette.text) },
                onClick = {
                    open = false
                    onAdd(block)
                },
            )
            fields.forEach { item("Field: $it", FieldBlock(it)) }
            if (draft.cloze) fields.forEach { item("Cloze deletions of $it", FieldBlock(it, filter = "cloze:")) }
            HorizontalDivider(color = palette.border)
            item("Text", TextBlock("Text"))
            item("Divider", DividerBlock(answer = side == TemplateSide.Back))
            if (side == TemplateSide.Back) item("The front of the card", FrontSideBlock())
            HorizontalDivider(color = palette.border)
            fields.forEach { item("Typed-answer box: $it", TypeAnswerBlock(it, if (draft.cloze) "cloze:" else "")) }
        }
    }
}

package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Desktop: the note type list on the left, the open note type's editor beside it, the preview on the right. */
@Composable
internal fun DesktopNotetypesScreen(
    model: NotetypeEditorModel,
    host: NotetypeEditorHost,
    actions: NotetypesScreenActions,
    syncing: Boolean,
    navigation: NotetypesNavigation,
) {
    val palette = designerPalette(desktop = true)
    Surface(Modifier.fillMaxSize(), color = palette.background) {
        Column(Modifier.safeContentPadding()) {
            DesktopTopToolbar(
                onDecks = { actions.requestLeave(navigation.onDecks) },
                onSync = { actions.requestLeave(navigation.onSync) },
                onAdd = { actions.requestLeave(navigation.onAdd) },
                onBrowse = { actions.requestLeave(navigation.onBrowse) },
                onOptions = { actions.requestLeave(navigation.onOptions) },
                syncing = syncing,
                // Note types open from Add (beside its Add button).
                activeItem = "Add",
            )
            Row(
                Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 18.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                NotetypeList(model, host, actions, palette, Modifier.width(250.dp).fillMaxHeight())
                if (model.draft == null) {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Text("Choose a note type, or make a new one.", color = palette.secondary)
                    }
                } else {
                    DesktopNotetypeEditor(model, host, actions, palette, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun NotetypeList(model: NotetypeEditorModel, host: NotetypeEditorHost, actions: NotetypesScreenActions, palette: DesignerPalette, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            host.summaries.forEach { summary ->
                val selected = model.draft?.id == summary.id
                Surface(
                    Modifier.fillMaxWidth().semantics { this.selected = selected }.clickable { actions.requestOpen(summary.id) }
                        .testTag("notetype-row-${summary.id}"),
                    color = if (selected) palette.surfaceHigh else palette.surface,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(summary.name, color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(summary.caption(), color = palette.muted, fontSize = 12.sp)
                    }
                }
            }
        }
        Button(
            onClick = actions.requestNew,
            modifier = Modifier.fillMaxWidth().testTag("notetype-new"),
            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceHigh, contentColor = palette.text),
        ) { Text("New note type") }
    }
}

internal fun NotetypeSummary.caption(): String = listOfNotNull(
    if (noteCount == 1) "1 note" else "$noteCount notes",
    "Cloze".takeIf { cloze },
    "Not synced yet".takeIf { unsynced },
).joinToString(" · ")

@Composable
private fun DesktopNotetypeEditor(
    model: NotetypeEditorModel,
    host: NotetypeEditorHost,
    actions: NotetypesScreenActions,
    palette: DesignerPalette,
    modifier: Modifier,
) {
    val draft = model.draft ?: return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft.name,
                onValueChange = { name -> model.edit { it.renamed(name) } },
                label = { Text("Note type") },
                singleLine = true,
                modifier = Modifier.width(300.dp).testTag("notetype-name"),
            )
            NotetypeTab.entries.forEach { tab ->
                DesignerChip(tab.label, model.tab == tab, palette, modifier = Modifier.testTag("notetype-tab-${tab.name}")) { model.tab = tab }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = model::discardChanges, enabled = model.dirty) { Text("Discard changes", color = palette.secondary) }
            Button(
                onClick = actions.requestSave,
                enabled = model.dirty,
                modifier = Modifier.testTag("notetype-save"),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
            ) { Text("Save…", fontWeight = FontWeight.Bold) }
        }
        model.message?.let { Text(it, color = if (model.messageIsError) palette.bad else palette.secondary, fontSize = 13.sp) }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (model.tab != NotetypeTab.Fields) TemplatePicker(model, palette)
                when (model.tab) {
                    NotetypeTab.Fields -> {
                        NotetypeFieldsEditor(model, host, palette)
                        DeleteNotetypeButton(actions, palette)
                    }
                    NotetypeTab.Cards -> TemplateDesignPane(model, palette)
                    NotetypeTab.Styling -> {
                        FormattingPane(model, host, palette)
                        StylingPane(model, palette)
                    }
                }
            }
            if (model.tab != NotetypeTab.Fields) {
                Column(Modifier.width(430.dp)) {
                    CardDesignerPreview(model, host, palette, height = 480.dp, plain = actions.dialogOpen)
                }
            }
        }
    }
}

/**
 * The card templates (each makes a card of every note it shows something for): pick one, add one, name or remove
 * the one open; then the Front/Back switch. A cloze note type has its one template.
 */
@Composable
internal fun TemplatePicker(model: NotetypeEditorModel, palette: DesignerPalette) {
    val draft = model.draft ?: return
    val template = model.template ?: return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!draft.cloze) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                draft.templates.forEachIndexed { index, each ->
                    DesignerChip(each.name, model.templateIndex == index, palette) { model.selectTemplate(index) }
                }
                DesignerChip("+ Card", false, palette, modifier = Modifier.testTag("designer-add-template")) {
                    model.addTemplate()
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = template.name,
                    onValueChange = model::renameTemplate,
                    label = { Text("Card name") },
                    singleLine = true,
                    modifier = Modifier.width(240.dp).testTag("designer-template-name"),
                )
                if (draft.templates.size > 1) {
                    TextButton(
                        onClick = model::removeTemplate,
                        modifier = Modifier.testTag("designer-remove-template"),
                    ) {
                        Text("Remove this card", color = palette.bad)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TemplateSide.entries.forEach { side ->
                DesignerChip(side.label, model.side == side, palette, modifier = Modifier.testTag("designer-side-${side.name}")) { model.selectSide(side) }
            }
        }
    }
}

/** The designer, or the raw template under Advanced. */
@Composable
internal fun TemplateDesignPane(model: NotetypeEditorModel, palette: DesignerPalette) {
    val template = model.template ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        DesignerHeading("${template.name} · ${model.side.label}", palette, Modifier.weight(1f))
        DesignerChip(
            if (model.sourceView) "Back to blocks" else "Advanced: edit HTML",
            model.sourceView,
            palette,
            modifier = Modifier.testTag("designer-source-toggle"),
        ) { model.sourceView = !model.sourceView }
    }
    if (model.sourceView) {
        TemplateSourceEditor(model.sideHtml, "${model.side.label} template (HTML)", model::setSideHtml)
        Note("Anything here the designer has no buttons for shows as a custom HTML block, unchanged.", palette)
    } else {
        CardDesigner(model, palette)
    }
}

/** The note type's CSS, shared by all its cards. */
@Composable
internal fun StylingPane(model: NotetypeEditorModel, palette: DesignerPalette) {
    val draft = model.draft ?: return
    DesignerHeading("Styling", palette)
    Note("CSS for every card of this note type. The designer styles single blocks; use this for the whole card.", palette)
    TemplateSourceEditor(draft.css, "CSS", { css -> model.edit { it.withCss(css) } })
}

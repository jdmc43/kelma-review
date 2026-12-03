package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Phones: the list, then one note type at a time with tabs, the preview above the designer, Save at the bottom. */
@Composable
internal fun MobileNotetypesScreen(
    model: NotetypeEditorModel,
    host: NotetypeEditorHost,
    actions: NotetypesScreenActions,
    navigation: NotetypesNavigation,
) {
    val palette = designerPalette(desktop = false)
    val draft = model.draft
    Scaffold(
        containerColor = palette.background,
        topBar = {
            MobileNotetypesTopBar(
                title = draft?.name?.ifBlank { "Note type" } ?: "Note types",
                palette = palette,
                onBack = { if (draft == null) navigation.onBack() else actions.requestLeave(model::close) },
            )
        },
        bottomBar = {
            Surface(color = palette.background) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (draft == null) {
                        MobileAction("New note type", Modifier.weight(1f).testTag("notetype-new"), palette, onClick = actions.requestNew)
                    } else {
                        OutlinedButton(onClick = model::discardChanges, enabled = model.dirty, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text("Discard", color = palette.secondary)
                        }
                        MobileAction("Save", Modifier.weight(1f).testTag("notetype-save"), palette, enabled = model.dirty, onClick = actions.requestSave)
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (draft == null) MobileNotetypeList(host, actions, palette) else MobileNotetypeEditor(model, host, actions, palette)
        }
    }
}

@Composable
private fun MobileNotetypesTopBar(title: String, palette: DesignerPalette, onBack: () -> Unit) {
    Surface(Modifier.statusBarsPadding(), color = palette.background) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 20.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("notetypes-back")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = palette.text)
            }
            Text(title, color = palette.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MobileNotetypeList(host: NotetypeEditorHost, actions: NotetypesScreenActions, palette: DesignerPalette) {
    Note("Note types decide a note's fields and the cards it makes. Tap one to change its fields and card design.", palette)
    host.summaries.forEach { summary ->
        Surface(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { actions.requestOpen(summary.id) }.testTag("notetype-row-${summary.id}"),
            color = palette.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, palette.border),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(summary.name, color = palette.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(summary.caption(), color = palette.muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun MobileNotetypeEditor(model: NotetypeEditorModel, host: NotetypeEditorHost, actions: NotetypesScreenActions, palette: DesignerPalette) {
    val draft = model.draft ?: return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NotetypeTab.entries.forEach { tab ->
            DesignerChip(tab.label, model.tab == tab, palette, modifier = Modifier.testTag("notetype-tab-${tab.name}")) { model.tab = tab }
        }
    }
    model.message?.let { Text(it, color = if (model.messageIsError) palette.bad else palette.secondary, fontSize = 14.sp) }
    when (model.tab) {
        NotetypeTab.Fields -> {
            OutlinedTextField(
                value = draft.name,
                onValueChange = { name -> model.edit { it.renamed(name) } },
                label = { Text("Note type name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("notetype-name"),
            )
            NotetypeFieldsEditor(model, host, palette)
        }
        NotetypeTab.Cards -> {
            TemplatePicker(model, palette)
            CardDesignerPreview(model, host, palette, height = 260.dp, plain = actions.dialogOpen)
            TemplateDesignPane(model, palette)
        }
        NotetypeTab.Styling -> {
            CardDesignerPreview(model, host, palette, height = 220.dp, plain = actions.dialogOpen)
            FormattingPane(model, host, palette)
            StylingPane(model, palette)
        }
    }
}

@Composable
private fun MobileAction(label: String, modifier: Modifier, palette: DesignerPalette, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
    ) { Text(label, fontWeight = FontWeight.Bold) }
}

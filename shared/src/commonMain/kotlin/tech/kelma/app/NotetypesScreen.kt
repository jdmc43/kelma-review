package tech.kelma.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import kotlin.random.Random
import kotlinx.coroutines.launch

/** Where the Note types screen opens (a note type, null = the list; a tab) and where Back returns. */
internal data class NotetypeTarget(
    val notetypeId: Long?,
    val tab: NotetypeTab = NotetypeTab.Cards,
    val returnTo: CollectionNavigationAction = CollectionNavigationAction.OpenAdd,
)

/** The app navigation the Note types screen offers. */
internal class NotetypesNavigation(
    val onBack: () -> Unit,
    val onDecks: () -> Unit,
    val onAdd: () -> Unit,
    val onBrowse: () -> Unit,
    val onOptions: () -> Unit,
    val onSync: () -> Unit,
)

/** The screen's dialogs and writes, shared by the desktop and phone layouts. */
internal class NotetypesScreenActions(
    val requestOpen: (Long) -> Unit,
    val requestNew: () -> Unit,
    val requestSave: () -> Unit,
    /** Delete the open note type (null for Kelma's built-in ones, which stay). */
    val requestDelete: (() -> Unit)?,
    val requestLeave: (() -> Unit) -> Unit,
    /** True while a dialog covers the screen (desktop then previews without the native browser). */
    val dialogOpen: Boolean,
)

/**
 * Note types: the list, and for the open one its fields, a card designer per template with a live preview,
 * and the styling. Desktop shows list and editor side by side; phones go list → editor.
 */
@Composable
internal fun NotetypesScreen(host: NotetypeEditorHost, target: NotetypeTarget, syncing: Boolean, navigation: NotetypesNavigation) {
    // Opened before the first frame, so the editor doesn't flash its empty state and then jump to the note type.
    val model = remember {
        NotetypeEditorModel().also { model -> host.initial(target)?.let { model.open(it, target.tab) } }
    }
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(target) {
        host.initial(target)?.takeIf { it.notetypeId != model.draft?.id }?.let { model.open(it, target.tab) }
    }
    fun guarded(action: () -> Unit) = if (model.dirty) leaving = action else action()
    val actions = NotetypesScreenActions(
        requestOpen = { id -> guarded { host.notetype(id)?.let { model.open(it) } } },
        requestNew = { guarded { creating = true } },
        requestSave = { reviewing = true },
        requestDelete = model.draft?.id?.takeUnless(::isBuiltInNotetype)?.let { { confirmingDelete = true } },
        requestLeave = ::guarded,
        dialogOpen = creating || reviewing || confirmingDelete || leaving != null,
    )

    if (isDesktopApp) DesktopNotetypesScreen(model, host, actions, syncing, navigation) else MobileNotetypesScreen(model, host, actions, navigation)

    val palette = designerPalette(isDesktopApp)
    if (creating) {
        NewNotetypeDialog(host.collection.notetypes.values.map(SyncNotetype::name).toSet(), palette, onDismiss = { creating = false }) { preset, name ->
            scope.launch {
                val notetype = preset.create(name, host.collection.notetypes.keys, currentEpochMillis())
                val error = host.save(notetype, null)
                creating = false
                if (error == null) {
                    model.open(notetype, NotetypeTab.Cards)
                    model.say("Created ${notetype.name}. Add notes of this type from Add.")
                } else {
                    model.say(error, error = true)
                }
            }
        }
    }
    if (reviewing) {
        SaveNotetypeDialog(model, host, palette, saving, onDismiss = { reviewing = false }) {
            val draft = model.draft ?: return@SaveNotetypeDialog
            saving = true
            scope.launch {
                val notetype = draft.toNotetype { Random.nextLong(1, Long.MAX_VALUE) }
                val fieldMap = NotetypeFieldMap(draft.baseFieldCount, draft.fieldMap).takeIf { draft.fieldsMoved }
                val error = host.save(notetype, fieldMap)
                saving = false
                reviewing = false
                if (error == null) model.saved(notetype) else model.say(error, error = true)
            }
        }
    }
    val open = model.draft
    if (confirmingDelete && open != null) {
        val notes = host.noteCount(open.id)
        DeleteNotetypeDialog(open.name, notes, palette, deleting, onDismiss = { confirmingDelete = false }) {
            deleting = true
            scope.launch {
                val error = host.delete(open.id)
                deleting = false
                confirmingDelete = false
                if (error == null) model.close() else model.say(error, error = true)
            }
        }
    }
    leaving?.let { action ->
        AlertDialog(
            onDismissRequest = { leaving = null },
            containerColor = palette.surface,
            title = { Text("Discard your changes?", color = palette.text) },
            text = { Text("Your changes to ${model.draft?.name.orEmpty()} aren't saved yet.", color = palette.secondary) },
            confirmButton = {
                TextButton(onClick = { leaving = null; model.discardChanges(); action() }) { Text("Discard", color = palette.bad) }
            },
            dismissButton = { TextButton(onClick = { leaving = null }) { Text("Keep editing", color = palette.secondary) } },
        )
    }
}

/** Below the fields: delete the note type (not shown for Kelma's built-in ones). */
@Composable
internal fun DeleteNotetypeButton(actions: NotetypesScreenActions, palette: DesignerPalette) {
    val delete = actions.requestDelete ?: return
    TextButton(onClick = delete, modifier = Modifier.testTag("notetype-delete")) {
        Text("Delete note type…", color = palette.bad)
    }
}

/** The raw template or CSS for power users. Markup the designer can't show appears there as custom HTML. */
@Composable
internal fun TemplateSourceEditor(value: String, label: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth().testTag("template-source"),
        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        minLines = 8,
    )
}

/** The note type a visit opens: the one asked for, else (desktop) the first. */
private fun NotetypeEditorHost.initial(target: NotetypeTarget): SyncNotetype? =
    (target.notetypeId ?: summaries.firstOrNull()?.id?.takeIf { isDesktopApp })?.let(::notetype)

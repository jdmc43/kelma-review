package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The open template rendered with a real note of the type (or sample text when there is none), on the side
 * being designed, light or dark: what the card will look like in review, in Anki and on the web.
 */
@Composable
internal fun CardDesignerPreview(
    model: NotetypeEditorModel,
    host: NotetypeEditorHost,
    palette: DesignerPalette,
    height: Dp,
    /** Desktop overlays (menus, dialogs) can't draw over the native card browser: show the plain renderer then. */
    plain: Boolean = false,
) {
    val draft = model.draft ?: return
    val samples = remember(host, draft.id) { host.sampleNotes(draft.id) }
    val note = samples.getOrNull(model.sampleIndex.coerceAtMost(samples.lastIndex)) ?: draft.sampleNote()
    val rendered = remember(draft, note, model.templateIndex) { previewCard(draft, note, model.templateIndex, host) }
    val card by produceState(rendered, rendered) {
        value = if (rendered.hasUnloadedMedia()) withContext(Dispatchers.Default) { rendered.hydrateMedia(host.loadMedia) } else rendered
    }
    val audioPlayer = remember { createAudioPlayer() }
    DisposableEffect(audioPlayer) { onDispose { audioPlayer.close() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DesignerHeading("Preview", palette, Modifier.weight(1f))
            DesignerChip("Dark", !model.lightPreview, palette, description = "Dark card") { model.lightPreview = false }
            DesignerChip("Light", model.lightPreview, palette, description = "Light card") { model.lightPreview = true }
        }
        Surface(
            Modifier.fillMaxWidth().height(height).testTag("designer-preview"),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, palette.border),
            color = palette.background,
        ) {
            StudyCard(
                card = card,
                showingAnswer = model.side == TemplateSide.Back,
                desktopLayout = palette.desktop,
                onPlayAudio = audioPlayer::play,
                forceFallback = plain,
                light = model.lightPreview,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (samples.isEmpty()) "Sample text: no notes of this type yet" else "Note: ${note.fields.firstOrNull().orEmpty().asPlainCardText()}",
                Modifier.weight(1f),
                color = palette.muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (samples.size > 1) {
                DesignerChip("Next note", false, palette) { model.sampleIndex = (model.sampleIndex + 1) % samples.size }
            }
        }
    }
}

/** The card the preview shows: for cloze types the first deletion the note has. */
internal fun previewCard(draft: NotetypeDraft, note: SyncNote, templateIndex: Int, host: NotetypeEditorHost): ReviewCard {
    // Rendered as it will be saved: with the formatting rules compiled in.
    val notetype = draft.toNotetype { 0L }.let { it.copy(definition = NotetypeFormatting.compile(it.definition)) }
    val ord = if (draft.cloze) {
        (clozeNumbers(note.fields).minOrNull() ?: 1) - 1
    } else {
        notetype.definition.templateOrdinals().getOrElse(templateIndex) { templateIndex }
    }
    val deck = host.deckOf(note)
    return CardTemplateRenderer.render(SyncCard(PreviewCardId - ord, note.guid, deck, ord), note, notetype, host.collection.media)
}

/** Field names as content, so a new note type previews before it has notes. */
internal fun NotetypeDraft.sampleNote(): SyncNote = SyncNote(
    guid = "designer-sample",
    notetypeId = id,
    fields = fields.mapIndexed { index, field ->
        if (cloze && index == 0) "This is a {{c1::${field.name}}} sample." else field.name
    },
)

private const val PreviewCardId = -8_000_000_000_000L

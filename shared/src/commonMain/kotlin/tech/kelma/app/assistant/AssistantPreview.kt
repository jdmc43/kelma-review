package tech.kelma.app.assistant

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import tech.kelma.app.CardTemplateRenderer
import tech.kelma.app.ReviewCard
import tech.kelma.app.SyncCard
import tech.kelma.app.SyncMediaFile
import tech.kelma.app.SyncNote
import tech.kelma.app.SyncNotetype

/**
 * What the learner sees before applying: a summary, field-level diffs, and rendered cards. Saved chats keep
 * the summary and diffs; the rendered cards are only shown while the proposal is live.
 */
@Serializable
internal data class AssistantPreview(
    val title: String,
    val details: List<String> = emptyList(),
    val diffs: List<AssistantDiff> = emptyList(),
    val hiddenDiffs: Int = 0,
    @Transient val cards: List<AssistantCardPreview> = emptyList(),
)

@Serializable
internal data class AssistantDiff(val title: String, val rows: List<AssistantDiffRow>)

/** `before == null` is an addition; `after == null` a removal. */
@Serializable
internal data class AssistantDiffRow(val label: String, val before: String?, val after: String)

/**
 * A rendered card after the change, and before it when the change alters an existing card. [answerSide]
 * opens the preview on the answer when only the answer changes.
 */
internal data class AssistantCardPreview(
    val title: String,
    val before: ReviewCard?,
    val after: ReviewCard,
    val answerSide: Boolean = false,
)

internal const val MaxPreviewDiffs = 40
internal const val MaxPreviewCards = 3
private const val PreviewValueLimit = 600

internal fun previewValue(value: String): String = value.truncated(PreviewValueLimit)

internal fun List<AssistantDiff>.bounded(): Pair<List<AssistantDiff>, Int> =
    take(MaxPreviewDiffs) to (size - MaxPreviewDiffs).coerceAtLeast(0)

/**
 * Renders one card of [note] the way the reviewer would. The collection's media are referenced by name and
 * loaded later by the UI; [staged] files (a proposal's generated media) carry their bytes.
 */
internal fun AssistantResolver.renderPreviewCard(
    note: SyncNote,
    notetype: SyncNotetype,
    ord: Int,
    deckName: String,
    staged: Map<String, SyncMediaFile> = emptyMap(),
): ReviewCard = CardTemplateRenderer.render(
    SyncCard(PreviewCardId - ord, note.guid, deckName, ord),
    note,
    notetype,
    snapshot.collection.media + staged,
)

private const val PreviewCardId = -9_000_000_000_000L

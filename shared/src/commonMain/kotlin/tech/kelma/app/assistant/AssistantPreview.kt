package tech.kelma.app.assistant

import tech.kelma.app.CardTemplateRenderer
import tech.kelma.app.ReviewCard
import tech.kelma.app.SyncCard
import tech.kelma.app.SyncNote
import tech.kelma.app.SyncNotetype

/** What the learner sees before applying: a summary, field-level diffs, and rendered cards. */
internal data class AssistantPreview(
    val title: String,
    val details: List<String> = emptyList(),
    val diffs: List<AssistantDiff> = emptyList(),
    val hiddenDiffs: Int = 0,
    val cards: List<AssistantCardPreview> = emptyList(),
)

internal data class AssistantDiff(val title: String, val rows: List<AssistantDiffRow>)

/** `before == null` is an addition; `after == null` a removal. */
internal data class AssistantDiffRow(val label: String, val before: String?, val after: String)

/** A rendered card after the change, and before it when the change alters an existing card. */
internal data class AssistantCardPreview(val title: String, val before: ReviewCard?, val after: ReviewCard)

internal const val MaxPreviewDiffs = 40
internal const val MaxPreviewCards = 3
private const val PreviewValueLimit = 600

internal fun previewValue(value: String): String = value.truncated(PreviewValueLimit)

internal fun List<AssistantDiff>.bounded(): Pair<List<AssistantDiff>, Int> =
    take(MaxPreviewDiffs) to (size - MaxPreviewDiffs).coerceAtLeast(0)

/** Renders one card of [note] the way the reviewer would (media are hydrated later by the UI). */
internal fun renderPreviewCard(note: SyncNote, notetype: SyncNotetype, ord: Int, deckName: String): ReviewCard =
    CardTemplateRenderer.render(SyncCard(PreviewCardId - ord, note.guid, deckName, ord), note, notetype, emptyMap())

private const val PreviewCardId = -9_000_000_000_000L

package tech.kelma.app

import tech.kelma.plugin.KelmaCardInfo
import tech.kelma.plugin.KelmaDeckOptions
import tech.kelma.plugin.KelmaNote
import tech.kelma.plugin.KelmaNoteType
import tech.kelma.plugin.KelmaPreset
import tech.kelma.plugin.KelmaTemplate
import kotlin.time.Instant

// The app's notes, cards, note types and deck options as the plugin API shows them.

internal fun SyncedCollection.fieldNames(note: SyncNote): List<String> =
    notetypes[note.notetypeId]?.definition?.fieldNames(note.fields.size) ?: List(note.fields.size) { "Field ${it + 1}" }

/** A note as plugins see it; it last changed when KelmaSync says, or later on this device ([changedHere]). */
internal fun SyncNote.toKelma(collection: SyncedCollection, cards: List<SyncCard>, changedHere: Long?): KelmaNote {
    val names = collection.fieldNames(this)
    val byName = LinkedHashMap<String, String>()
    names.forEachIndexed { index, name -> byName[name] = fields.getOrElse(index) { "" } }
    return KelmaNote(
        guid = guid,
        noteTypeId = notetypeId,
        fields = byName,
        tags = tags,
        modifiedAtMillis = maxOf(timestampMillis(clientModifiedAt.ifBlank { modifiedAt }), changedHere ?: 0L),
        cardIds = cards.sortedBy(SyncCard::ord).map(SyncCard::cardId),
    )
}

/** The card's flag as Browse shows it: this device's change, else KelmaSync's. */
internal fun SyncCard.flagIn(snapshot: CollectionSnapshot): Int = snapshot.cardFlags[cardId] ?: flag?.flag ?: 0

internal fun SyncCard.toKelma(snapshot: CollectionSnapshot): KelmaCardInfo {
    val schedule = snapshot.schedules[cardId]
    return KelmaCardInfo(
        id = cardId,
        noteGuid = noteGuid,
        deck = deckName,
        // Its template as the note type now lists them (a removed template leaves a gap in the cards' numbers).
        template = snapshot.collection.notes[noteGuid]?.let { snapshot.collection.notetypes[it.notetypeId] }
            ?.definition?.templatePosition(ord) ?: ord,
        phase = schedule?.phase?.name?.lowercase() ?: "new",
        suspended = studyState == CardStudyState.Suspended,
        buried = cardId in snapshot.buriedCardIds,
        flag = flagIn(snapshot),
        dueAtMillis = snapshot.dueDateOverrides[cardId] ?: schedule?.dueAtMillis,
        intervalDays = if (schedule?.phase == ReviewPhase.Review) schedule.scheduledDays else 0,
        stability = schedule?.stability,
        difficulty = schedule?.difficulty,
        reviews = schedule?.repetitions ?: 0,
        lapses = schedule?.lapses ?: 0,
        // A card changes when it is edited, made on this device, or answered.
        modifiedAtMillis = maxOf(
            timestampMillis(clientModifiedAt.ifBlank { modifiedAt }.ifBlank { createdAt.orEmpty() }),
            schedule?.lastReviewAtMillis ?: 0L,
        ),
    )
}

internal fun SyncNotetype.toKelma(): KelmaNoteType {
    val draft = NotetypeDraft.of(this)
    return KelmaNoteType(
        id = notetypeId,
        name = name,
        cloze = draft.cloze,
        fields = draft.fields.map(DraftField::name),
        templates = draft.templates.map { KelmaTemplate(it.name, it.front, it.back) },
        css = draft.css,
    )
}

/** A stored time as ms since 1970: KelmaSync's ISO 8601, or a number this device wrote; 0 when unknown. */
internal fun timestampMillis(value: String): Long =
    value.toLongOrNull() ?: runCatching { Instant.parse(value).toEpochMilliseconds() }.getOrDefault(0L)

internal fun DeckOptions.toKelma() = KelmaDeckOptions(
    newCardsPerDay = newCardsPerDay,
    maximumReviewsPerDay = maximumReviewsPerDay,
    learningStepsMinutes = learningStepsMinutes,
    relearningStepsMinutes = relearningStepsMinutes,
    desiredRetention = desiredRetention,
    maximumIntervalDays = maximumIntervalDays,
    maximumAnswerSeconds = maximumAnswerSeconds,
    autoplayAudio = autoplayAudio,
    buryNewSiblings = buryNewSiblings,
    buryReviewSiblings = buryReviewSiblings,
    buryInterdayLearningSiblings = buryInterdayLearningSiblings,
    usePrerequisites = usePrerequisites,
)

/**
 * These options with a plugin's [changes]; the rest stay. Steps set to seconds (an Anki import's) stay unless the
 * plugin changed the steps, as with the assistant.
 */
internal fun DeckOptions.with(changes: KelmaDeckOptions): DeckOptions = copy(
    newCardsPerDay = changes.newCardsPerDay,
    maximumReviewsPerDay = changes.maximumReviewsPerDay,
    learningStepsMinutes = changes.learningStepsMinutes,
    relearningStepsMinutes = changes.relearningStepsMinutes,
    fsrsLearningStepsSeconds = fsrsLearningStepsSeconds.takeIf { changes.learningStepsMinutes == learningStepsMinutes },
    fsrsRelearningStepsSeconds =
        fsrsRelearningStepsSeconds.takeIf { changes.relearningStepsMinutes == relearningStepsMinutes },
    desiredRetention = changes.desiredRetention,
    maximumIntervalDays = changes.maximumIntervalDays,
    maximumAnswerSeconds = changes.maximumAnswerSeconds,
    autoplayAudio = changes.autoplayAudio,
    buryNewSiblings = changes.buryNewSiblings,
    buryReviewSiblings = changes.buryReviewSiblings,
    buryInterdayLearningSiblings = changes.buryInterdayLearningSiblings,
    usePrerequisites = changes.usePrerequisites,
).validated()

internal fun DeckOptionsPreset.toKelma(state: DeckPresetState) = KelmaPreset(
    id = id,
    name = name,
    options = options.toKelma(),
    decks = state.assignments.filterValues { it == id }.keys.sortedWith(String.CASE_INSENSITIVE_ORDER),
)

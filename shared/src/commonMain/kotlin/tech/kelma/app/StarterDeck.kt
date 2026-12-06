package tech.kelma.app

import kelmareview.shared.generated.resources.Res
import org.jetbrains.compose.resources.ExperimentalResourceApi

/**
 * Kelma's starter deck for learners new to flashcards: eleven cards, written for Kelma (no copied decks), that
 * show each kind of card once (basic, reversed, cloze, picture, speech, typed answer, maths) in several
 * languages, so it suits whatever language someone is learning. Bundled and offline; the picture is an
 * original drawing (`scripts/draw_starter_apple.py`). Every note is tagged [Tag], so `tag:kelma-starter` finds them.
 */
internal object StarterDeck {
    const val DeckName = "Starter deck"
    const val Tag = "kelma-starter"
    const val ImageFilename = "kelma-starter-apple.png"
    private const val ImageResource = "files/starter/kelma-starter-apple.png"

    /** One note: the kind of note type it needs and its fields in that note type's order. */
    data class Note(val kind: NotetypePreset, val fields: List<String>)

    val notes: List<Note> = listOf(
        Note(
            NotetypePreset.Basic,
            listOf(
                "What do you do when a card appears?",
                "Try to remember the answer <b>before</b> you look, then rate yourself honestly. " +
                    "Honest ratings are what make the schedule work for you.",
            ),
        ),
        Note(
            NotetypePreset.Basic,
            listOf(
                "Why do cards come back on different days?",
                "Each card comes back just before you'd be likely to forget it. Cards you know well wait " +
                    "longer; hard ones come back sooner.",
            ),
        ),
        Note(NotetypePreset.BasicReversed, listOf("gracias", "thank you (Spanish)")),
        Note(
            NotetypePreset.Cloze,
            listOf(
                "Spaced repetition spreads your reviews over {{c1::time}}, so you remember more while studying less.",
                "That's what Kelma does with every card.",
            ),
        ),
        Note(
            NotetypePreset.Basic,
            listOf(
                "<img src=\"$ImageFilename\"><br>What is this called in the language you're learning?",
                "an apple<br>una manzana · une pomme · ein Apfel · una mela · りんご",
            ),
        ),
        Note(
            NotetypePreset.Basic,
            listOf(
                "Listen. What does it mean? [anki:tts lang=es_ES]Buenos días[/anki:tts]",
                "<i>Buenos días</i>: good morning (Spanish)",
            ),
        ),
        Note(NotetypePreset.TypeAnswer, listOf("Type the French word for <b>cat</b>.", "chat")),
        Note(NotetypePreset.Basic, listOf("What is the area of a circle with radius \\(r\\)?", "\\(A = \\pi r^2\\)")),
        Note(NotetypePreset.Basic, listOf("How do you say <b>good night</b> in German?", "Gute Nacht")),
        Note(
            NotetypePreset.Basic,
            listOf(
                "What can the assistant do with a card?",
                "Explain it, fix a typo, add a picture or speech, or split it into easier cards. You see " +
                    "each change first and Apply it to keep it.",
            ),
        ),
    )

    @OptIn(ExperimentalResourceApi::class)
    suspend fun image(): ByteArray = Res.readBytes(ImageResource)

    /** Whether [collection] already has the starter deck's notes (it's offered once). */
    fun isIn(collection: SyncedCollection): Boolean = collection.notes.values.any { Tag in it.tags }
}

/**
 * Adds the starter deck to the open collection: its picture, any note type it needs that the collection lacks
 * (Anki's standard ones, so the notes behave the same in Anki and on the web), and its notes. Everything
 * enters the usual outboxes, so a signed-in account syncs it like cards added by hand.
 */
internal fun PersistentCollectionStore.addStarterDeck(image: ByteArray, nowMillis: Long = currentEpochMillis()): LocalContentSnapshot {
    val saved = saveMediaAttachment(StarterDeck.ImageFilename, "image/png", image, nowMillis)
    var displayed = loadDisplayedCollection()
    val notetypeIds = NotetypePreset.entries.filter { kind -> StarterDeck.notes.any { it.kind == kind } }.associateWith { kind ->
        displayed.starterNotetypeId(kind) ?: kind.create(kind.label, displayed.notetypes.keys, nowMillis).also { created ->
            contentEditor.saveNotetype(created, nowMillis)
            displayed = loadDisplayedCollection()
        }.notetypeId
    }
    contentEditor.addNotes(
        StarterDeck.notes.map { note ->
            NewNoteDraft(
                notetypeId = notetypeIds.getValue(note.kind),
                deckName = StarterDeck.DeckName,
                fields = note.fields.map { it.replace(StarterDeck.ImageFilename, saved.filename) },
                tags = listOf(StarterDeck.Tag),
            )
        },
        nowMillis,
    )
    return loadLocalContent()
}

/** A note type of the collection that has [kind]'s name and fields (Basic ones may be the built-in ones). */
private fun SyncedCollection.starterNotetypeId(kind: NotetypePreset): Long? {
    val expected = kind.create(kind.label, emptySet(), 1).definition
    val fields = expected.fieldNames(0)
    val cloze = expected.isClozeDefinition()
    return listedNotetypes().firstOrNull { notetype ->
        notetype.name.equals(kind.label, ignoreCase = true) &&
            notetype.definition.fieldNames(0) == fields &&
            notetype.definition.isClozeDefinition() == cloze &&
            notetype.definition.templateOrdinals().size == expected.templateOrdinals().size
    }?.notetypeId
}

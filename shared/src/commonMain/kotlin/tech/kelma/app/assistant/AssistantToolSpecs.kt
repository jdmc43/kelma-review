package tech.kelma.app.assistant

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import tech.kelma.app.AppPlace
import tech.kelma.app.OptionsSectionId

/** Tool names shared by the spec, the executor, and the server's allow-list. */
internal object AssistantToolNames {
    const val Overview = "get_collection_overview"
    const val SearchNotes = "search_notes"
    const val GetNotes = "get_notes"
    const val GetNoteType = "get_note_type"
    const val ReviewStats = "get_review_stats"
    const val DeckOptions = "get_deck_options"
    const val HelpTopic = "get_help_topic"
    const val CreateNotes = "create_notes"
    const val EditNotes = "edit_notes"
    const val TagNotes = "tag_notes"
    const val EditNoteType = "edit_note_type"
    const val SetFormattingRules = "set_formatting_rules"
    const val MoveCards = "move_cards"
    const val RenameDeck = "rename_deck"
    const val SetDeckOptions = "set_deck_options"
    const val ChangeCards = "change_cards"
    const val LinkCards = "link_cards"
    const val OpenInApp = "open_in_app"
    const val GenerateImage = "generate_image"
    const val GenerateSpeech = "generate_speech"
}

private const val QueryHelp = "Kelma search: words (all must match the card text), deck:Name (includes subdecks), " +
    "tag:x, note:TypeName, is:new|learning|review|suspended|due|waiting (waiting: held back until its " +
    "prerequisites are answered correctly), created:YYYY-MM-DD or created:A..B. " +
    "Quote values with spaces: deck:\"French verbs\"."

/** Optional field filter applied after the query, so selections can depend on one field's value. */
private fun JsonObjectBuilder.fieldFilter() {
    stringProperty("field", "Optional field name; with `pattern`, keep only notes whose field matches.")
    stringProperty("pattern", "Case-insensitive regular expression tested against the field's plain text.")
}

/** Which cards a change applies to: exactly one of note_ids, card_ids or query (+ optional field filter). */
private fun JsonObjectBuilder.cardSelector(name: String, description: String) {
    objectProperty(name, "$description Give exactly one of note_ids, card_ids or query.") {
        stringArrayProperty("note_ids", "Notes from earlier tool results (all their cards).", 2_000)
        stringArrayProperty("card_ids", "Cards from earlier tool results.", 2_000)
        stringProperty("query", QueryHelp)
        fieldFilter()
    }
}

internal val AssistantReadTools: List<JsonObject> = listOf(
    assistantTool(
        AssistantToolNames.Overview,
        "Summarise the collection: decks with card counts (new, learning, review, due today, suspended), note " +
            "types with field and template names, the most used tags, and totals.",
    ),
    assistantTool(
        AssistantToolNames.SearchNotes,
        "Find notes. Returns at most `limit` notes with truncated plain-text fields, tags and their cards " +
            "(id, deck, state, due date). Use query \"\" with deck:Name to sample a deck.",
        required = listOf("query"),
    ) {
        stringProperty("query", QueryHelp)
        fieldFilter()
        integerProperty("limit", "Notes per page (default 20).", 1, 50)
        integerProperty("offset", "Skip this many matching notes (paging).", 0, 100_000)
    },
    assistantTool(
        AssistantToolNames.GetNotes,
        "Read notes in full: every field's HTML, tags, note type, and each card's deck, state, due date, " +
            "interval, reviews, lapses, flag, FSRS memory (difficulty, stability) and prerequisites (the cards " +
            "it needs, the cards it unlocks, and what it waits for).",
        required = listOf("note_ids"),
    ) { stringArrayProperty("note_ids", "Note ids from earlier tool results.", 20) },
    assistantTool(
        AssistantToolNames.GetNoteType,
        "Read a note type: fields, each card template's front and back HTML, the shared CSS, its formatting " +
            "rules, and how many notes use it.",
        required = listOf("note_type"),
    ) { stringProperty("note_type", "Note type name or id.") },
    assistantTool(
        AssistantToolNames.ReviewStats,
        "Review statistics for matching cards (or the whole collection): reviews and again-rate in the last " +
            "`days`, retention, and the hardest cards (most lapses) with their recent answers. Use for leeches.",
    ) {
        stringProperty("query", "Optional. $QueryHelp")
        stringArrayProperty("note_ids", "Optional: only these notes.", 200)
        integerProperty("days", "Look-back window in days (default 30).", 1, 3_650)
        integerProperty("leech_threshold", "Lapses that make a card a leech (default 8).", 1, 100)
    },
    assistantTool(
        AssistantToolNames.DeckOptions,
        "Read a deck's study options: daily limits, learning steps, desired retention, maximum interval, burying.",
        required = listOf("deck"),
    ) { stringProperty("deck", "Deck name.") },
    assistantTool(
        AssistantToolNames.HelpTopic,
        "Kelma Review's own help: short, accurate topics on how the app works on the learner's device (where " +
            "things are, the steps, what a setting does and its recommended value), with the places that show it " +
            "and the tools that can do it. Call it before answering any question about using Kelma Review. Returns " +
            "the best matching topics and the titles of all others.",
    ) {
        stringProperty("question", "The learner's question in a few English words, e.g. \"import from Anki\".")
        stringProperty("topic", "A topic id from an earlier result, instead of a question.")
    },
)

internal val AssistantChangeTools: List<JsonObject> = listOf(
    assistantTool(
        AssistantToolNames.CreateNotes,
        "Propose new notes in one deck with one note type (for example cards from a list or table, or " +
            "prerequisite cards split from a card). Fields are HTML keyed by field name; missing fields stay empty.",
        required = listOf("deck", "note_type", "notes"),
    ) {
        stringProperty("deck", "Existing or new deck (\"Parent::Child\" makes a subdeck).")
        stringProperty("note_type", "Note type name or id.")
        objectArrayProperty("notes", "The notes to create.", 500, required = listOf("fields")) {
            fieldMapProperty("fields", "{ fieldName: html }")
            stringArrayProperty("tags", "Tags for this note.", 30)
            stringArrayProperty(
                "prerequisite_of",
                "Optional: cards that must wait until this note's cards are answered correctly (card ids, or " +
                    "\"new:N\" for note N of this call, counting from 1). Use it to split a card into steps.",
                20,
            )
            stringArrayProperty(
                "requires",
                "Optional: cards this note's cards wait for (card ids, or \"new:N\" for note N of this call).",
                20,
            )
        }
    },
    assistantTool(
        AssistantToolNames.EditNotes,
        "Propose field or tag edits for specific notes. Only the given fields change; keep their HTML intact.",
        required = listOf("edits"),
    ) {
        objectArrayProperty("edits", "One entry per note.", 500, required = listOf("note_id")) {
            stringProperty("note_id", "Note id from an earlier tool result.")
            fieldMapProperty("fields", "{ fieldName: newHtml } for the fields to replace.")
            stringArrayProperty("add_tags", "Tags to add.", 30)
            stringArrayProperty("remove_tags", "Tags to remove.", 30)
        }
    },
    assistantTool(
        AssistantToolNames.TagNotes,
        "Propose adding or removing tags on every selected note (bulk).",
        required = listOf("notes"),
    ) {
        cardSelector("notes", "The notes to tag.")
        stringArrayProperty("add_tags", "Tags to add.", 30)
        stringArrayProperty("remove_tags", "Tags to remove.", 30)
    },
    assistantTool(
        AssistantToolNames.EditNoteType,
        "Propose changes to a note type's card templates and/or CSS (affects every note of that type). The " +
            "learner sees a rendered before/after preview of a sample card.",
        required = listOf("note_type"),
    ) {
        stringProperty("note_type", "Note type name or id.")
        objectArrayProperty("templates", "Templates to change.", 20, required = listOf("template")) {
            stringProperty("template", "Template name or ordinal (\"0\" is the first).")
            stringProperty("front", "New front (question) HTML.")
            stringProperty("back", "New back (answer) HTML.")
        }
        stringProperty("css", "New complete CSS for the note type.")
        stringProperty("preview_note_id", "Optional note to show in the preview.")
    },
    assistantTool(
        AssistantToolNames.SetFormattingRules,
        "Propose formatting rules for a note type: fields styled by another field's value, e.g. \"colour der " +
            "nouns blue\" = when Gender is der, Word is blue. Kelma writes the template markup and CSS itself (no " +
            "scripts; it also works in Anki). Replaces the note type's rules; the learner sees a rendered preview.",
        required = listOf("note_type", "rules"),
    ) {
        stringProperty("note_type", "Note type name or id.")
        objectArrayProperty(
            "rules",
            "Every rule the note type should have afterwards (keep existing ones from get_note_type; [] removes all).",
            10,
            required = listOf("field", "targets", "styles"),
        ) {
            stringProperty("field", "The field whose value decides the style.")
            stringArrayProperty("targets", "Fields that get the style (the deciding field may be one of them).", 20)
            stringProperty(
                "match",
                "is (default: the field is the value, or one word of it) or starts (the field starts with the value " +
                    "as a word, e.g. the article in a Word field \"der Hund\").",
                listOf("is", "starts"),
            )
            objectArrayProperty("styles", "One entry per group of values.", 30, required = listOf("values")) {
                stringArrayProperty("values", "Field values, case ignored, e.g. [\"der\", \"m\"].", 20)
                stringProperty(
                    "color",
                    "Text colour: blue, red, green, orange, purple, teal, pink, amber, grey or #rrggbb (dark " +
                        "cards get a lighter shade automatically).",
                )
                stringProperty("highlight", "Background highlight: the same colour names or #rrggbb.")
                booleanProperty("bold", "Bold.")
                booleanProperty("italic", "Italic.")
                booleanProperty("underline", "Underline.")
            }
        }
        stringProperty("preview_note_id", "Optional note to show in the preview.")
    },
    assistantTool(
        AssistantToolNames.MoveCards,
        "Propose moving cards to a deck (created if needed). Review history and scheduling are kept.",
        required = listOf("cards", "deck"),
    ) {
        cardSelector("cards", "The cards to move.")
        stringProperty("deck", "Target deck (\"Parent::Child\" makes a subdeck).")
    },
    assistantTool(
        AssistantToolNames.RenameDeck,
        "Propose renaming a deck together with its subdecks (a \"::\" path also moves it under another deck).",
        required = listOf("deck", "new_name"),
    ) {
        stringProperty("deck", "Current deck name.")
        stringProperty("new_name", "New full deck name.")
    },
    assistantTool(
        AssistantToolNames.SetDeckOptions,
        "Propose changing a deck's study options. Omitted options stay as they are.",
        required = listOf("deck"),
    ) {
        stringProperty("deck", "Deck name.")
        integerProperty("new_cards_per_day", "New cards per day.", 0, 9_999)
        integerProperty("maximum_reviews_per_day", "Maximum reviews per day.", 0, 9_999)
        stringProperty("learning_steps", "Learning steps, e.g. \"1m 10m\".")
        stringProperty("relearning_steps", "Relearning steps, e.g. \"10m\".")
        numberProperty("desired_retention", "FSRS desired retention.", 0.7, 0.99)
        integerProperty("maximum_interval_days", "Maximum interval in days.", 1, 36_500)
        booleanProperty("bury_new_siblings", "Bury new siblings until the next day.")
        booleanProperty("bury_review_siblings", "Bury review siblings until the next day.")
    },
    assistantTool(
        AssistantToolNames.ChangeCards,
        "Propose suspending, unsuspending, burying (until tomorrow) or flagging cards.",
        required = listOf("cards", "action"),
    ) {
        cardSelector("cards", "The cards to change.")
        stringProperty("action", "What to do.", listOf("suspend", "unsuspend", "bury", "flag"))
        integerProperty(
            "flag",
            "Flag for action \"flag\": 0 none, 1 red, 2 orange, 3 green, 4 blue, 5 pink, 6 turquoise, 7 purple.",
            0,
            7,
        )
    },
    // Card prerequisites between existing cards.
    assistantTool(
        AssistantToolNames.LinkCards,
        "Propose making cards prerequisites of other cards (or removing such links). A card waits, held back " +
            "from review, until every prerequisite was answered correctly on its latest review. Links every " +
            "listed prerequisite to every listed dependent; loops are refused.",
        required = listOf("action", "prerequisites", "dependents"),
    ) {
        stringProperty("action", "link or unlink.", listOf("link", "unlink"))
        stringArrayProperty("prerequisites", "Card ids to answer correctly first.", 100)
        stringArrayProperty("dependents", "Card ids that wait for them.", 100)
    },
    assistantTool(
        AssistantToolNames.OpenInApp,
        "Propose taking the learner to a place in Kelma Review: an Options section (for a deck), Browse with a " +
            "search, Add, Note types, Stats, the sync log, the import file picker or the guided review (a short " +
            "tour of the reviewer on the starter deck). They see a button and go there only if they press it. For " +
            "things only the learner can do there (importing, the guided review, trying a setting themselves); when " +
            "a change tool can do the task, propose the change instead. This is the only way to point to a screen: " +
            "never write links to the app.",
        required = listOf("place"),
    ) {
        stringProperty("place", "Where to go.", AppPlace.names)
        stringProperty("section", "Options section to show (place options).", OptionsSectionId.ids)
        stringProperty("deck", "Deck name: whose options to show (options) or where new cards go (add).")
        stringProperty("query", "Browse search (place browse). $QueryHelp")
        stringProperty("note_type", "Note type name or id to open (place note_types).")
    },
)

/** Where generated media goes in a field. */
private fun JsonObjectBuilder.mediaTarget() {
    stringProperty("note_id", "Note id from an earlier tool result or the attached card.")
    stringProperty("field", "Field name to put the media in.")
    stringProperty(
        "placement",
        "append (after the field's content, the default), prepend, or replace (the field becomes only the media).",
        listOf("append", "prepend", "replace"),
    )
}

/** Change tools that generate media; offered only when the provider can generate that kind. */
internal val AssistantMediaTools: Map<AssistantMediaKind, JsonObject> = linkedMapOf(
    AssistantMediaKind.Image to assistantTool(
        AssistantToolNames.GenerateImage,
        "Propose adding a generated picture to a note's field. The picture is generated now and shown in the " +
            "preview; nothing is saved until the learner applies it.",
        required = listOf("note_id", "field", "prompt"),
    ) {
        mediaTarget()
        stringProperty(
            "prompt",
            "What the picture shows, in English, at most 1000 characters: concrete subject, simple clear style, " +
                "no text or letters in the picture.",
        )
        stringProperty("aspect", "Picture shape (default square).", listOf("square", "landscape", "portrait"))
    },
    AssistantMediaKind.Speech to assistantTool(
        AssistantToolNames.GenerateSpeech,
        "Propose adding generated speech (an audio recording of `text`) to a note's field. The audio is " +
            "generated now and playable in the preview; nothing is saved until the learner applies it.",
        required = listOf("note_id", "field", "text", "language"),
    ) {
        mediaTarget()
        stringProperty("text", "Exactly what to say, plain text without HTML or cloze markup, at most 500 characters.")
        stringProperty("language", "BCP 47 tag of the text's language, for example de, fr-FR or ja.")
    },
)

/** Every tool, as published in the spec document. */
internal val AssistantTools: List<JsonObject> = AssistantReadTools + AssistantChangeTools + AssistantMediaTools.values

/** The tools a provider can run: every read and change tool plus the media tools it can generate. */
internal fun assistantTools(media: Set<AssistantMediaKind>): List<JsonObject> =
    AssistantReadTools + AssistantChangeTools + AssistantMediaTools.filterKeys { it in media }.values

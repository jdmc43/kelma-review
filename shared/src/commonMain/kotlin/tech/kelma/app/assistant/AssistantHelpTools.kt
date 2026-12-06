package tech.kelma.app.assistant

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import tech.kelma.app.AppPlace
import tech.kelma.app.OptionsSectionId
import tech.kelma.app.help.HelpLibrary
import tech.kelma.app.help.HelpTopic

/**
 * `get_help_topic`: the topics for an id or a question, written for this platform, with the option explanations
 * they rely on, the places that show them and the tools that can do them; then every other topic's title, so the
 * model can ask for a better one.
 */
internal fun HelpLibrary.answer(arguments: JsonObject, desktop: Boolean): JsonObject {
    val id = arguments.optString("topic")?.takeIf(String::isNotBlank)
    val question = arguments.optString("question")?.takeIf(String::isNotBlank)
    if (id == null && question == null) toolError("Give `question` (a few English words) or `topic` (an id from an earlier result)")
    val found = id?.let(::topic)?.let(::listOf) ?: question?.let(::search).orEmpty()
    return buildJsonObject {
        put("help_version", version)
        put("device", if (desktop) "desktop" else "phone")
        putJsonArray("topics") { found.forEach { add(it.json(desktop)) } }
        if (found.isEmpty()) put("note", "No topic matches. Choose one from other_topics, or say what you know and that it may differ.")
        putJsonArray("other_topics") {
            (topics - found.toSet()).forEach { addJsonObject { put("id", it.id); put("title", it.question) } }
        }
    }
}

private fun HelpTopic.json(desktop: Boolean): JsonObject = buildJsonObject {
    put("id", id)
    put("title", question)
    put("answer", text(desktop))
    if (guides.isNotEmpty()) {
        putJsonArray("settings") { guides.forEach { addJsonObject { put("id", it.id); put("explanation", it.text) } } }
    }
    if (places.isNotEmpty()) putJsonArray("can_open") { places.forEach { add(it.arguments()) } }
    if (assistant.isNotEmpty()) putJsonArray("assistant_can") { assistant.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
}

/** The place as `open_in_app` arguments. */
internal fun AppPlace.arguments(): JsonObject = buildJsonObject {
    when (val place = this@arguments) {
        is AppPlace.Options -> {
            put("place", "options")
            place.section?.let { put("section", it) }
            place.deck?.let { put("deck", it) }
        }
        is AppPlace.Browse -> {
            put("place", "browse")
            put("query", place.query)
        }
        is AppPlace.Add -> {
            put("place", "add")
            place.deck?.let { put("deck", it) }
        }
        is AppPlace.NoteTypes -> {
            put("place", "note_types")
            place.name?.let { put("note_type", it) }
        }
        AppPlace.Stats -> put("place", "stats")
        AppPlace.SyncLog -> put("place", "sync_log")
        AppPlace.Import -> put("place", "import")
        AppPlace.Tutorial -> put("place", "tutorial")
    }
}

/** `open_in_app`: a place checked against the collection (decks and note types must exist), shown as a proposal. */
internal suspend fun AssistantResolver.proposeOpenInApp(arguments: JsonObject): AssistantPlaceDraft {
    fun optional(name: String) = arguments.optString(name)?.trim()?.takeIf(String::isNotEmpty)
    val place = when (val name = arguments.requireString("place")) {
        "options" -> AppPlace.Options(
            section = optional("section")?.let { OptionsSectionId.of(it)?.id ?: toolError("No Options section \"$it\". Sections: ${OptionsSectionId.ids.joinToString()}") },
            deck = optional("deck")?.let { deckName(it, mustExist = true) },
        )
        "browse" -> AppPlace.Browse(optional("query").orEmpty())
        "add" -> AppPlace.Add(optional("deck")?.let { deckName(it, mustExist = false) })
        "note_types" -> optional("note_type")?.let(::notetype).let { AppPlace.NoteTypes(it?.notetypeId, it?.name) }
        "stats" -> AppPlace.Stats
        "sync_log" -> AppPlace.SyncLog
        "import" -> AppPlace.Import
        "tutorial" -> AppPlace.Tutorial
        else -> toolError("No place \"$name\". Places: ${AppPlace.names.joinToString()}")
    }
    val matching = (place as? AppPlace.Browse)?.query?.let { countCards(it) }
    return AssistantPlaceDraft(
        place,
        AssistantPreview(place.title, listOfNotNull(matching?.let { "${it.plural("card")} match this search" })),
        buildJsonObject { matching?.let { put("matching_cards", it) } },
    )
}

/** A place ready for the learner to open, with facts for the model (how many cards a search matches). */
internal data class AssistantPlaceDraft(val place: AppPlace, val preview: AssistantPreview, val facts: JsonObject)

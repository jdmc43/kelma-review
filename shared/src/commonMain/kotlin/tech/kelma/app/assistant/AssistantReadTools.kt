package tech.kelma.app.assistant

import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import tech.kelma.app.FormattingKey
import tech.kelma.app.NotetypeFormatting
import tech.kelma.app.SyncCard
import tech.kelma.app.SyncNote
import tech.kelma.app.asPlainCardText
import tech.kelma.app.fieldNames
import tech.kelma.app.formatMinuteSteps
import tech.kelma.app.formattingRules
import tech.kelma.app.label
import tech.kelma.app.withFormattingRules

private const val MaxOverviewDecks = 150
private const val SearchFieldChars = 160
private const val FullFieldChars = 4_000

internal fun AssistantResolver.collectionOverview(): JsonObject {
    val collection = snapshot.collection
    val cardsByDeck = collection.cards.values.groupBy { it.deckName }
    val decks = allDeckNames()
    val tagCounts = collection.notes.values.flatMap { note -> note.tags.map(String::lowercase).distinct() }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(30)
    return buildJsonObject {
        putJsonObject("totals") {
            put("notes", collection.notes.size)
            put("cards", collection.cards.size)
            put("decks", decks.size)
            put("due_now", collection.cards.values.count(::isDue))
            put("suspended", collection.cards.values.count { stateOf(it) == "suspended" })
        }
        putJsonArray("decks") {
            decks.take(MaxOverviewDecks).forEach { deck ->
                val cards = cardsByDeck[deck].orEmpty()
                addJsonObject {
                    put("name", deck)
                    put("cards", cards.size)
                    cards.groupingBy(::stateOf).eachCount().forEach { (state, count) -> put(state, count) }
                    put("due_now", cards.count(::isDue))
                    putJsonArray("note_types") {
                        cards.mapNotNull { collection.notes[it.noteGuid]?.notetypeId }.distinct()
                            .mapNotNull { collection.notetypes[it]?.name }.sorted().forEach { add(it) }
                    }
                }
            }
        }
        if (decks.size > MaxOverviewDecks) put("decks_not_listed", decks.size - MaxOverviewDecks)
        val notesByType = collection.notes.values.groupingBy { it.notetypeId }.eachCount()
        putJsonArray("note_types") {
            collection.notetypes.values.filter { (notesByType[it.notetypeId] ?: 0) > 0 || it.notetypeId < 0 }
                .sortedByDescending { notesByType[it.notetypeId] ?: 0 }.forEach { type ->
                    addJsonObject {
                        put("id", type.notetypeId.toString())
                        put("name", type.name)
                        put("kind", if (type.isCloze()) "cloze" else "normal")
                        putJsonArray("fields") { fieldNames(type).forEach { add(it) } }
                        putJsonArray("templates") { type.templateNames().forEach { add(it) } }
                        put("notes", notesByType[type.notetypeId] ?: 0)
                    }
                }
        }
        putJsonArray("top_tags") {
            tagCounts.forEach { (tag, count) -> addJsonObject { put("tag", tag); put("notes", count) } }
        }
    }
}

/** Notes matching a query, paged by note, each with short plain-text fields and its cards. */
internal suspend fun AssistantResolver.searchNotes(arguments: JsonObject): JsonObject {
    val query = arguments.optString("query").orEmpty()
    val limit = arguments.optInt("limit", 1..50) ?: 20
    val offset = arguments.optInt("offset", 0..100_000) ?: 0
    val cards = filterByField(queryCards(query), arguments.optString("field"), arguments.optString("pattern"))
    val noteIds = cards.map(SyncCard::noteGuid).distinct()
    val page = noteIds.drop(offset).take(limit)
    return buildJsonObject {
        put("matching_notes", noteIds.size)
        put("matching_cards", cards.size)
        put("returned", page.size)
        if (offset + page.size < noteIds.size) put("next_offset", offset + page.size)
        putJsonArray("notes") {
            page.forEach { id -> addJsonObject { noteSummary(this@searchNotes, note(id), SearchFieldChars, detailedCards = false) } }
        }
    }
}

internal fun AssistantResolver.getNotes(arguments: JsonObject): JsonObject {
    val ids = arguments.stringList("note_ids", 20)
    if (ids.isEmpty()) toolError("`note_ids` is empty")
    return buildJsonObject {
        putJsonArray("notes") { ids.forEach { id -> addJsonObject { noteSummary(this@getNotes, note(id), FullFieldChars, detailedCards = true) } } }
    }
}

internal fun AssistantResolver.getNoteType(arguments: JsonObject): JsonObject {
    val type = notetype(arguments.requireString("note_type"))
    val templates = (type.definition["tmpls"] as? JsonArray).orEmpty()
    return buildJsonObject {
        put("id", type.notetypeId.toString())
        put("name", type.name)
        put("kind", if (type.isCloze()) "cloze" else "normal")
        putJsonArray("fields") { fieldNames(type).forEach { add(it) } }
        putJsonArray("templates") {
            templates.forEachIndexed { index, element ->
                val template = element as? JsonObject ?: return@forEachIndexed
                addJsonObject {
                    put("ord", index)
                    put("name", template.text("name"))
                    put("front", NotetypeFormatting.stripWrappers(template.text("qfmt")).truncated(FullFieldChars))
                    put("back", NotetypeFormatting.stripWrappers(template.text("afmt")).truncated(FullFieldChars))
                }
            }
        }
        put("css", NotetypeFormatting.stripCss(type.definition.text("css")).truncated(FullFieldChars))
        type.definition.formattingRules().takeIf { it.isNotEmpty() }?.let { rules ->
            (type.definition.withFormattingRules(rules)[FormattingKey] as? JsonObject)?.get("rules")?.let { put("formatting_rules", it) }
        }
        put("notes", snapshot.collection.notes.values.count { it.notetypeId == type.notetypeId })
    }
}

internal fun AssistantResolver.getDeckOptions(arguments: JsonObject): JsonObject {
    val deck = deckName(arguments.requireString("deck"), mustExist = true)
    val options = snapshot.optionsFor(deck)
    return buildJsonObject {
        put("deck", deck)
        put("new_cards_per_day", options.newCardsPerDay)
        put("maximum_reviews_per_day", options.maximumReviewsPerDay)
        put("learning_steps", formatMinuteSteps(options.learningStepsMinutes))
        put("relearning_steps", formatMinuteSteps(options.relearningStepsMinutes))
        put("desired_retention", options.desiredRetention)
        put("maximum_interval_days", options.maximumIntervalDays)
        put("bury_new_siblings", options.buryNewSiblings)
        put("bury_review_siblings", options.buryReviewSiblings)
    }
}

private fun JsonObjectBuilder.noteSummary(
    resolver: AssistantResolver,
    note: SyncNote,
    fieldChars: Int,
    detailedCards: Boolean,
) = with(resolver) {
    val type = snapshot.collection.notetypes[note.notetypeId]
    val names = type?.definition?.fieldNames(note.fields.size).orEmpty()
    put("note_id", note.guid)
    put("note_type", type?.name ?: "Unknown")
    putJsonObject("fields") {
        note.fields.forEachIndexed { index, value ->
            val text = if (detailedCards) value else value.asPlainCardText()
            put(names.getOrElse(index) { "Field ${index + 1}" }, text.truncated(fieldChars))
        }
    }
    putJsonArray("tags") { note.tags.forEach { add(it) } }
    putJsonArray("cards") {
        cardsOf(note.guid).forEach { card ->
            addJsonObject {
                put("card_id", card.cardId.toString())
                put("template", templateName(type, card.ord))
                put("deck", card.deckName)
                put("state", stateOf(card))
                if (card.cardId in cardPrerequisites.waitingCardIds) put("waiting_for_prerequisites", true)
                dueDate(card)?.let { put("due", it) }
                if (detailedCards) cardDetails(resolver, card)
            }
        }
    }
}

private fun JsonObjectBuilder.cardDetails(resolver: AssistantResolver, card: SyncCard) = with(resolver) {
    val schedule = snapshot.schedules[card.cardId]
    if (schedule != null) {
        put("interval_days", schedule.scheduledDays)
        put("reviews", schedule.repetitions)
        put("lapses", schedule.lapses)
        put("difficulty", (schedule.difficulty * 10).roundToInt() / 10.0)
        put("stability_days", (schedule.stability * 10).roundToInt() / 10.0)
    }
    val flag = snapshot.cardFlags[card.cardId] ?: card.flag?.flag ?: 0
    if (flag != 0) put("flag", flag)
    if (card.cardId in snapshot.buriedCardIds) put("buried", true)
    cardPrerequisites.view(card.cardId)?.takeIf { it.needs.isNotEmpty() || it.unlocks.isNotEmpty() }?.let { view ->
        putJsonArray("needs") { view.needs.mapNotNull { it.cardId }.forEach { add(it.toString()) } }
        putJsonArray("unlocks") { view.unlocks.mapNotNull { it.cardId }.forEach { add(it.toString()) } }
        if (view.waitingFor.isNotEmpty()) {
            putJsonArray("waits_for") {
                view.waitingFor.forEach { (blocker, reason) ->
                    addJsonObject {
                        blocker.cardId?.let { put("card_id", it.toString()) }
                        put("front", blocker.front.truncated(80))
                        put("why", reason.label)
                    }
                }
            }
        }
    }
}

private fun AssistantResolver.isDue(card: SyncCard): Boolean {
    if (stateOf(card) == "suspended" || stateOf(card) == "new") return false
    val due = snapshot.dueDateOverrides[card.cardId] ?: snapshot.schedules[card.cardId]?.dueAtMillis ?: return false
    return due <= snapshot.nowMillis
}

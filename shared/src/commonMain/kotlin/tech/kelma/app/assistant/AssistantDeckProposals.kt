package tech.kelma.app.assistant

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tech.kelma.app.CardStudyState
import tech.kelma.app.DeckOptions
import tech.kelma.app.formatMinuteSteps
import tech.kelma.app.parseMinuteSteps

internal suspend fun AssistantResolver.proposeMoveCards(arguments: JsonObject): AssistantProposalDraft {
    val target = deckName(arguments.requireString("deck"), mustExist = false)
    val cards = selectCards(arguments.optObject("cards") ?: toolError("`cards` is required"))
    val moves = cards.filterNot { it.deckName.equals(target, ignoreCase = true) }.map { CardMove(it, it.deckName, target) }
    if (moves.isEmpty()) toolError("Those cards are already in $target")
    val created = allDeckNames().none { it.equals(target, ignoreCase = true) }
    val rows = moves.groupBy(CardMove::fromDeck).entries.sortedByDescending { it.value.size }.map { (deck, group) ->
        AssistantDiffRow(group.size.plural("card"), deck, target)
    }
    return AssistantProposalDraft(
        AssistantChange.MoveCards(moves),
        AssistantPreview(
            "Move ${moves.size.plural("card")} to $target",
            listOfNotNull("Creates the deck $target".takeIf { created }, "Review history and scheduling stay with the cards"),
            listOf(AssistantDiff("Decks", rows.take(MaxPreviewDiffs))),
        ),
        buildJsonObject { put("cards", moves.size) },
    )
}

internal fun AssistantResolver.proposeRenameDeck(arguments: JsonObject): AssistantProposalDraft {
    val from = deckName(arguments.requireString("deck"), mustExist = true)
    val to = deckName(arguments.requireString("new_name"), mustExist = false)
    if (from == to) toolError("The deck is already called $to")
    if (to.startsWith("$from::", ignoreCase = true)) toolError("A deck cannot move inside itself")
    if (!to.equals(from, ignoreCase = true) && allDeckNames().any { it.equals(to, ignoreCase = true) }) {
        toolError("A deck called $to already exists; move its cards with move_cards instead")
    }
    val subdecks = allDeckNames().count { it.startsWith("$from::", ignoreCase = true) }
    val cards = snapshot.collection.cards.values.count { it.deckName.equals(from, true) || it.deckName.startsWith("$from::", true) }
    return AssistantProposalDraft(
        AssistantChange.RenameDeck(from, to),
        AssistantPreview(
            "Rename deck $from",
            listOfNotNull("${cards.plural("card")} keep their history", "Includes ${subdecks.plural("subdeck")}".takeIf { subdecks > 0 }),
            listOf(AssistantDiff("Deck", listOf(AssistantDiffRow("Name", from, to)))),
        ),
    )
}

internal fun AssistantResolver.proposeDeckOptions(arguments: JsonObject): AssistantProposalDraft {
    val deck = deckName(arguments.requireString("deck"), mustExist = true)
    val before = snapshot.optionsFor(deck)
    fun steps(name: String, current: List<Int>): List<Int> = arguments.optString(name)?.let { text ->
        runCatching { parseMinuteSteps(text) }.getOrElse { toolError("`$name`: ${it.message}") }
    } ?: current
    val learning = steps("learning_steps", before.learningStepsMinutes)
    val relearning = steps("relearning_steps", before.relearningStepsMinutes)
    val after = before.copy(
        newCardsPerDay = arguments.optInt("new_cards_per_day", 0..9_999) ?: before.newCardsPerDay,
        maximumReviewsPerDay = arguments.optInt("maximum_reviews_per_day", 0..9_999) ?: before.maximumReviewsPerDay,
        learningStepsMinutes = learning,
        relearningStepsMinutes = relearning,
        fsrsLearningStepsSeconds = before.fsrsLearningStepsSeconds.takeIf { learning == before.learningStepsMinutes },
        fsrsRelearningStepsSeconds = before.fsrsRelearningStepsSeconds.takeIf { relearning == before.relearningStepsMinutes },
        desiredRetention = arguments.optDouble("desired_retention", 0.7..0.99) ?: before.desiredRetention,
        maximumIntervalDays = arguments.optInt("maximum_interval_days", 1..36_500) ?: before.maximumIntervalDays,
        buryNewSiblings = arguments.optBoolean("bury_new_siblings") ?: before.buryNewSiblings,
        buryReviewSiblings = arguments.optBoolean("bury_review_siblings") ?: before.buryReviewSiblings,
    ).validated()
    val rows = optionRows(before, after)
    if (rows.isEmpty()) toolError("Nothing would change: $deck already has those options")
    return AssistantProposalDraft(
        AssistantChange.UpdateDeckOptions(deck, before, after),
        AssistantPreview("Change options of $deck", diffs = listOf(AssistantDiff("Options", rows))),
    )
}

private fun optionRows(before: DeckOptions, after: DeckOptions): List<AssistantDiffRow> = listOf(
    Triple("New cards per day", before.newCardsPerDay.toString(), after.newCardsPerDay.toString()),
    Triple("Maximum reviews per day", before.maximumReviewsPerDay.toString(), after.maximumReviewsPerDay.toString()),
    Triple("Learning steps", formatMinuteSteps(before.learningStepsMinutes), formatMinuteSteps(after.learningStepsMinutes)),
    Triple("Relearning steps", formatMinuteSteps(before.relearningStepsMinutes), formatMinuteSteps(after.relearningStepsMinutes)),
    Triple("Desired retention", before.desiredRetention.toString(), after.desiredRetention.toString()),
    Triple("Maximum interval (days)", before.maximumIntervalDays.toString(), after.maximumIntervalDays.toString()),
    Triple("Bury new siblings", before.buryNewSiblings.yesNo(), after.buryNewSiblings.yesNo()),
    Triple("Bury review siblings", before.buryReviewSiblings.yesNo(), after.buryReviewSiblings.yesNo()),
).filter { it.second != it.third }.map { (label, old, new) -> AssistantDiffRow(label, old, new) }

private fun Boolean.yesNo() = if (this) "Yes" else "No"

internal suspend fun AssistantResolver.proposeChangeCards(arguments: JsonObject): AssistantProposalDraft {
    val cards = selectCards(arguments.optObject("cards") ?: toolError("`cards` is required"))
    return when (val action = arguments.requireString("action")) {
        "suspend", "unsuspend" -> {
            val target = if (action == "suspend") CardStudyState.Suspended else CardStudyState.Active
            val changes = cards.filter { it.studyState != target }.map { StudyStateChange(it, it.studyState, target) }
            if (changes.isEmpty()) toolError("Those cards are already ${if (action == "suspend") "suspended" else "active"}")
            cardChange(AssistantChange.SetStudyStates(changes), "${action.replaceFirstChar(Char::uppercase)} ${changes.size.plural("card")}")
        }
        "bury" -> {
            val ids = cards.map { it.cardId }.filterNot { it in snapshot.buriedCardIds }
            if (ids.isEmpty()) toolError("Those cards are already buried")
            cardChange(AssistantChange.Bury(ids, bury = true), "Bury ${ids.size.plural("card")} until tomorrow")
        }
        "flag" -> {
            val flag = arguments.optInt("flag", 0..7) ?: toolError("`flag` is required for action flag")
            val before = cards.associate { it.cardId to (snapshot.cardFlags[it.cardId] ?: it.flag?.flag ?: 0) }
                .filterValues { it != flag }
            if (before.isEmpty()) toolError("Those cards already have that flag")
            val title = if (flag == 0) "Remove flags from ${before.size.plural("card")}" else "Flag ${before.size.plural("card")} ${FlagNames[flag]}"
            cardChange(AssistantChange.SetFlags(before, before.mapValues { flag }), title)
        }
        else -> toolError("Unknown action \"$action\"")
    }
}

private fun AssistantResolver.cardChange(change: AssistantChange, title: String): AssistantProposalDraft {
    val affected = when (change) {
        is AssistantChange.SetStudyStates -> change.changes.map { it.card }
        is AssistantChange.Bury -> change.cardIds.mapNotNull(snapshot.collection.cards::get)
        is AssistantChange.SetFlags -> change.after.keys.mapNotNull(snapshot.collection.cards::get)
        else -> emptyList()
    }
    val rows = affected.groupBy { it.deckName }.entries.sortedByDescending { it.value.size }.map { (deck, group) ->
        AssistantDiffRow(deck, null, group.size.plural("card"))
    }
    return AssistantProposalDraft(change, AssistantPreview(title, diffs = listOf(AssistantDiff("Decks", rows.take(MaxPreviewDiffs)))))
}

private val FlagNames = listOf("none", "red", "orange", "green", "blue", "pink", "turquoise", "purple")

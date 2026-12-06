package tech.kelma.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Anki's learn-ahead rule must match KelmaSync and the web and Immersion review core: each checks an identical copy
 * of kelma-learn-ahead-cases.v1.json (kelma_sync_2 internal/studyday/testdata). Kelma Review has no rounds, so the
 * file's roundCases (review breaks) don't apply here.
 */
class LearnAheadFixtureTest {
    private val bytes = checkNotNull(javaClass.getResource("/kelma-learn-ahead-cases.v1.json")) { "fixture missing" }
        .readBytes()
    private val fixture: JsonObject = Json.parseToJsonElement(bytes.decodeToString()).jsonObject

    @Test
    fun deckCountsAndTheNextCardMatchTheSharedCases() {
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("a7dbaf8b088e50ba8fc8fa3b6d0cc5a0c1347714ded4fd8db9b06beae8c38b97", sha)
        assertEquals(DefaultLearnAheadMillis, fixture.getValue("learnAheadMillis").jsonPrimitive.long)
        val rules = fixture.getValue("studyDayPolicy").jsonObject
        val policy = AccountStudyDayPolicy(
            timezoneId = rules.getValue("timeZone").jsonPrimitive.content,
            dayStartHour = rules.getValue("dayStartHour").jsonPrimitive.int,
        )
        fixture.getValue("cases").jsonArray.map(JsonElement::jsonObject).forEach { case ->
            val name = case.getValue("name").jsonPrimitive.content
            val now = case.getValue("nowMillis").jsonPrimitive.long
            val input = case.getValue("cards").jsonArray.map(JsonElement::jsonObject)
            val cards = input.map { card ->
                val id = card.getValue("id").jsonPrimitive.long
                SyncCard(cardId = id, noteGuid = "note-$id", deckName = "Deck")
            }
            val schedules = input.filter { it.getValue("phase").jsonPrimitive.content != "new" }.associate { card ->
                val id = card.getValue("id").jsonPrimitive.long
                id to LocalCardSchedule(
                    cardId = id,
                    phase = when (card.getValue("phase").jsonPrimitive.content) {
                        "review" -> ReviewPhase.Review
                        "relearning" -> ReviewPhase.Relearning
                        else -> ReviewPhase.Learning
                    },
                    dueAtMillis = card.getValue("dueAtMillis").jsonPrimitive.long,
                    stability = 1.0,
                    difficulty = 5.0,
                    scheduledDays = card["scheduledDays"]?.jsonPrimitive?.int ?: 0,
                    repetitions = 1,
                    lapses = 0,
                    lastReviewAtMillis = card.getValue("lastReviewAtMillis").jsonPrimitive.long,
                ).alignedToStudyDay(policy)
            }
            val queue = buildDeckQueue(
                cards = cards, localSchedules = schedules, options = DeckOptions(), remainingNew = 9_999,
                remainingReviews = 9_999, nowMillis = now, studyDayPolicy = policy,
            )
            val counts = queue.groupingBy { card ->
                when (schedules[card.cardId]?.phase) {
                    null -> "new"
                    ReviewPhase.Review -> "review"
                    else -> "learn"
                }
            }.eachCount()
            val expected = case.getValue("expected").jsonObject
            val dueNow = expected.getValue("dueNow").jsonObject
            listOf("new", "learn", "review").forEach { kind ->
                assertEquals(dueNow.getValue(kind).jsonPrimitive.int, counts[kind] ?: 0, "$name: $kind due now")
            }
            val next = if (queue.isEmpty()) {
                null
            } else {
                ReviewSession.start(
                    cards = queue.map { ReviewCard(it.cardId, "front", "back", noteGuid = it.noteGuid) },
                    schedules = schedules,
                    nowMillis = now,
                    studyDayPolicy = policy,
                ).currentCard?.id
            }
            val want = expected.getValue("next").takeUnless { it is JsonNull }?.jsonPrimitive?.long
            assertEquals(want, next, "$name: next card")
        }
    }
}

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
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The web review's stats must show Kelma Review's numbers. The web runs the same cases from an identical
 * copy of study-graphs.v1.json (anki_ai_frontend tests/review-study-stats.test.mjs).
 */
class StudyGraphsFixtureTest {
    private val fixture: JsonObject = Json.parseToJsonElement(
        checkNotNull(javaClass.getResource("/stats/study-graphs.v1.json")) { "fixture missing" }.readText(),
    ).jsonObject
    private val policy = fixture.getValue("policy").jsonObject.let {
        AccountStudyDayPolicy(
            timezoneId = it.getValue("timezone_id").jsonPrimitive.content,
            dayStartHour = it.getValue("day_start_hour").jsonPrimitive.int,
        )
    }
    private val nowMillis = fixture.getValue("now_millis").jsonPrimitive.long
    private val retracted = fixture.getValue("retracted_review_ids").jsonArray.map { it.jsonPrimitive.long }.toSet()
    private val reviews = fixture.getValue("reviews").jsonArray.map(JsonElement::jsonObject)
        .filter { it.long("review_id") !in retracted }
        .map {
            syncedStudyStatsReview(
                reviewId = it.long("review_id"),
                ease = it.long("ease"),
                takenMillis = it.long("taken_millis"),
                deckName = it.getValue("deck_name").jsonPrimitive.content,
                reviewKind = it.long("review_kind"),
                lastInterval = it.long("last_interval"),
                studyDayPolicy = policy,
            )
        }
        .filter { it.rating in 1..4 } // as loadStudyStatsReviews
    private val cardRecords = fixture.getValue("cards").jsonArray.map(JsonElement::jsonObject)
    private val cards = cardRecords.map {
        SyncCard(
            cardId = it.long("card_id"),
            noteGuid = "note-${it.long("card_id")}",
            deckName = it.getValue("deck_name").jsonPrimitive.content,
            studyState = if (it.getValue("study_state").jsonPrimitive.content == "active") {
                CardStudyState.Active
            } else {
                CardStudyState.Suspended
            },
        )
    }
    private val schedules = cardRecords.mapNotNull { card ->
        val schedule = card.getValue("schedule").takeUnless { it is JsonNull }?.jsonObject ?: return@mapNotNull null
        val phase = when (schedule.getValue("phase").jsonPrimitive.content) {
            "review" -> ReviewPhase.Review
            "relearning" -> ReviewPhase.Relearning
            else -> ReviewPhase.Learning
        }
        card.long("card_id") to LocalCardSchedule(
            cardId = card.long("card_id"),
            phase = phase,
            dueAtMillis = schedule.long("due_at_millis"),
            stability = 1.0,
            difficulty = 5.0,
            scheduledDays = schedule.getValue("scheduled_days").jsonPrimitive.int,
            repetitions = 1,
            lapses = 0,
            lastReviewAtMillis = nowMillis - MillisPerDay,
        )
    }.toMap()
    private val overrides = cardRecords.filter { it.long("due_override_millis") > 0 }
        .associate { it.long("card_id") to it.long("due_override_millis") }

    @Test
    fun statsMatchTheWebReviewForEveryScope() {
        fixture.getValue("expected").jsonObject.forEach { (scope, value) ->
            val expected = value.jsonObject
            val stats = calculateStudyStats(
                reviews = reviews,
                cards = cards,
                schedules = schedules,
                nowMillis = nowMillis,
                dueDateOverrides = overrides,
                studyDayPolicy = policy,
                deckName = scope.ifEmpty { null },
            )
            val label = scope.ifEmpty { "all decks" }
            val summary = expected.getValue("summary").jsonObject
            assertEquals(summary.int("total_reviews"), stats.totalReviews, label)
            assertEquals(summary.int("reviews_today"), stats.reviewsToday, label)
            assertEquals(summary.long("studied_millis_today"), stats.studiedMillisToday, label)
            assertEquals(summary.long("total_studied_millis"), stats.totalStudiedMillis, label)
            assertEquals(summary.int("recalled_reviews"), stats.recalledReviews, label)
            assertEquals(summary.int("forgotten_reviews"), stats.forgottenReviews, label)
            // current_streak_days is the web review's count of days in a row; Kelma Review's streak is the blue
            // flame (ReviewStreak.kt, checked by ReviewStreakTest and ReviewDaysTest).
            val cardCounts = expected.getValue("cards").jsonObject
            assertEquals(
                listOf("cards", "new_cards", "learning_cards", "review_cards", "due_cards", "mature_cards").map { cardCounts.int(it) },
                listOf(stats.cards, stats.newCards, stats.learningCards, stats.reviewCards, stats.dueCards, stats.matureCards),
                label,
            )
            assertEquals(expected.long("today"), stats.daily.last().epochDay, label)
            assertEquals(expected.ints("daily_reviews"), stats.daily.map(DailyStudyStats::reviews), label)
            assertGraphs(expected, stats.graphs, label)
        }
    }

    private fun assertGraphs(expected: JsonObject, graphs: StudyGraphs, label: String) {
        val heatmap = expected.getValue("heatmap").jsonObject
        assertEquals(HeatmapDays, graphs.heatmap.size, label)
        assertEquals(heatmap.long("first_epoch_day"), graphs.heatmap.first().epochDay, label)
        assertEquals(
            heatmap.getValue("days").jsonArray.map { it.jsonObject }
                .map { DailyStudyStats(it.long("epoch_day"), it.int("reviews"), it.long("studied_millis")) },
            graphs.heatmap.filter { it.reviews > 0 },
            label,
        )
        assertEquals(expected.int("longest_streak_days"), graphs.longestStreakDays, label)
        assertEquals(expected.int("days_studied_last_year"), graphs.daysStudiedLastYear, label)
        assertEquals(expected.ints("future_due"), graphs.futureDue, label)
        assertEquals(
            expected.getValue("retention").jsonArray.map { it.jsonObject }.map {
                RetentionRow(
                    it.getValue("label").jsonPrimitive.content,
                    it.int("young_passed"), it.int("young_total"), it.int("mature_passed"), it.int("mature_total"),
                )
            },
            graphs.retention,
            label,
        )
        assertEquals(
            expected.getValue("answer_buttons").jsonArray.map { it.jsonObject }
                .map { AnswerButtonRow(it.getValue("label").jsonPrimitive.content, it.ints("counts")) },
            graphs.answerButtons,
            label,
        )
        val hours = expected.getValue("hours").jsonObject
        assertEquals(hours.ints("reviews"), graphs.hours.map(HourStats::reviews), label)
        assertEquals(hours.ints("correct"), graphs.hours.map(HourStats::correct), label)
        assertEquals(
            expected.getValue("intervals").jsonArray.map { it.jsonObject }
                .map { IntervalBucket(it.getValue("label").jsonPrimitive.content, it.int("count")) },
            graphs.intervals,
            label,
        )
    }

    private fun JsonObject.long(name: String) = getValue(name).jsonPrimitive.long
    private fun JsonObject.int(name: String) = getValue(name).jsonPrimitive.int
    private fun JsonObject.ints(name: String) = getValue(name).jsonArray.map { it.jsonPrimitive.int }
}

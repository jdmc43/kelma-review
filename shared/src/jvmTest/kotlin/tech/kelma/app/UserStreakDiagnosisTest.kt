package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.serialization.json.Json
import tech.kelma.db.KelmaDatabase
import java.io.File
import kotlin.test.Test

/**
 * A learner's own collection through the streak's rules, to see each study day as Kelma Review counts it. Runs only
 * with KELMA_USER_DB=<a copy of a kelma-account-*.db> (read from a further copy; nothing is written back);
 * KELMA_DECK picks the deck, KELMA_NOW the moment (Unix ms).
 */
class UserStreakDiagnosisTest {
    @Test
    fun eachStudyDayOfADeck() {
        val source = System.getenv("KELMA_USER_DB")?.let(::File)?.takeIf { it.isFile } ?: return
        val copy = File.createTempFile("kelma-user", ".db").apply { deleteOnExit() }
        source.copyTo(copy, overwrite = true)
        val database = KelmaDatabase(JdbcSqliteDriver("jdbc:sqlite:${copy.absolutePath}"))
        val json = Json { ignoreUnknownKeys = true }
        val queries = database.kelmaQueries
        val local = loadLocalContentSnapshot(queries, json)
        val collection = loadDownloadedCollection(queries, json, includeReviews = false).withLocalContent(local)
        val policy = StudyDayPolicyPersistence(database, json).load()
        val now = System.getenv("KELMA_NOW")?.toLong() ?: currentEpochMillis()
        val reviews = loadLocalReviewSnapshot(queries, now, policy)
        val history = readReviewDayHistory(database, json, collection, local, reviews, policy, now)
        val deck = System.getenv("KELMA_DECK") ?: "Meine Wörter 2026"
        println("policy $policy today ${history.today}")
        println("decks: ${collection.deckNames.filter { "Meine" in it }}")
        for (row in history.rows(listOf(deck)).takeLast(30)) {
            println("${row.day} due ${row.due} served ${row.served} done ${row.done} new ${row.newServed}/${row.newDone} answers ${row.reviews} changed ${row.scheduleChanged} -> ${row.streakDay(row.day, history.today)}")
        }
        println(history.streak(listOf(deck)))
        // A day's cards counted due and not done, one card at a time (KELMA_DAY, else yesterday).
        val day = System.getenv("KELMA_DAY")?.toLong() ?: (history.today - 1)
        val dayOf = { millis: Long -> studyDayAt(millis, policy) }
        val cards = reviewDayCards(database, json, collection, local, reviews, policy, now).filter { it.deck == deck }
        var shown = 0
        var undone = 0
        for (card in cards) {
            val days = reviewDays(listOf(card), history.today, dayOf)
            val own = days.decks[deck] ?: continue
            val at = (day - days.from).toInt()
            if (own.due[at] > 0 && own.done[at] == 0L) {
                undone++
                if (shown++ < 12) {
                    val answers = card.events.filter { it.answer }.takeLast(3)
                        .joinToString { "d${it.day} ivl ${it.interval} e${it.ease} k${it.kind}" }
                    val schedule = reviews.schedules[collection.cards.values.firstOrNull { c -> c.cardKey == card.key }?.cardId]
                    println("  due not done on $day: ${card.key} current ${card.current} answers [$answers] schedule ${schedule?.phase} due d${schedule?.let { dayOf(it.dueAtMillis) }} sd ${schedule?.scheduledDays} last d${schedule?.let { dayOf(it.lastReviewAtMillis) }}")
                }
            }
        }
        println("  $undone cards due and not done on $day")
    }
}

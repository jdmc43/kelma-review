package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Card prerequisites: the device's link intents, KelmaSync's rows, and the sync contract (CardLinkSync.kt). */
class CardLinkSyncTest {
    private val amine = CardKey("amine", 0)
    private val acid = CardKey("acid", 0)
    private val amino = CardKey("amino-acid", 0)

    @Test
    fun linkIntentsOverlayKelmaSyncAndRefuseLoopsAndSelfLinks() = withLinks { links, queries ->
        links.change(listOf(CardLink(amine, amino), CardLink(acid, amino)), linked = true, nowMillis = 1_000)
        assertEquals(setOf(CardLink(amine, amino), CardLink(acid, amino)), links.effective())
        assertEquals(2, links.pendingUploads().size)

        assertFailsWith<IllegalArgumentException> {
            links.change(listOf(CardLink(amino, amine)), linked = true, nowMillis = 2_000)
        }
        assertFailsWith<IllegalArgumentException> {
            links.change(listOf(CardLink(amine, amine)), linked = true, nowMillis = 2_000)
        }
        // Linking what is already linked writes nothing; unlinking writes a newer intent for that pair.
        links.change(listOf(CardLink(amine, amino)), linked = true, nowMillis = 3_000)
        assertEquals(2, links.pendingUploads().size)
        links.change(listOf(CardLink(acid, amino)), linked = false, nowMillis = 4_000)
        assertEquals(setOf(CardLink(amine, amino)), links.effective())
        assertEquals(1, queries.selectLocalCardLinkIntents().executeAsList().count { it.linked == 0L })
    }

    @Test
    fun aPullRetiresIntentsKelmaSyncShowsAndRetriesUploadedOnesItDoesNot() = withLinks { links, _ ->
        links.change(listOf(CardLink(amine, amino), CardLink(acid, amino)), linked = true, nowMillis = 1_000)
        val (first, second) = links.pendingUploads()
        links.markUploaded(listOf(first.intentId, second.intentId))

        // KelmaSync shows the first intent; the second hasn't arrived yet.
        links.applyPulled(listOf(row(first.link, linked = true, intent = first.intentId, at = 1_000)), cursor = "c1")
        assertEquals("c1", links.cursor())
        assertEquals(listOf(second.intentId), links.pendingUploads().map(PendingCardLinkUpload::intentId))
        assertEquals(setOf(first.link, second.link), links.effective())

        // Another device removed the second link later: KelmaSync's newer intent wins here too.
        links.applyPulled(
            listOf(row(second.link, linked = false, intent = "99999999-9999-4999-8999-999999999999", at = 5_000)),
            cursor = "c2",
        )
        assertTrue(links.pendingUploads().isEmpty())
        assertEquals(setOf(first.link), links.effective())

        // A newer change on this device beats what it saw from KelmaSync, even with a clock behind it.
        links.change(listOf(second.link), linked = true, nowMillis = 2_000)
        assertTrue(links.pendingUploads().single().clientModifiedAtMillis > 5_000)
    }

    @Test
    fun linksArriveWithTheirOwnCursorAndAreSentOnlyToServersThatKeepThem() = runBlocking {
        val asked = mutableListOf<String?>()
        val link = SyncCardLink(
            "amine", 0, "amino-acid", 0, true, "11111111-1111-4111-8111-111111111111", "2026-12-02T10:00:00Z",
        )
        val engine = MockEngine { request ->
            asked += request.url.parameters["card_links_since"]
            respondJson(
                SyncManifest(
                    capabilities = setOf(CardLinksSyncCapability),
                    cardLinks = listOf(link),
                    serverTime = "t1",
                ),
            )
        }
        val client = syncClient(engine)

        val first = client.pull("token", SyncedCollection(serverTime = "old"))
        assertEquals(listOf(link), first.cardLinks)
        assertEquals("t1", first.collection.cardLinksCursor)
        client.pull("token", first.collection)
        assertEquals(listOf<String?>("", "t1"), asked.toList())

        // A server without links never gets a cursor, so all links come once it starts keeping them.
        val olderServer = syncClient(MockEngine { respondJson(SyncManifest(serverTime = "t2")) })
        assertNull(olderServer.pull("token", SyncedCollection()).collection.cardLinksCursor)
        client.close()
        olderServer.close()
    }

    @Test
    fun uploadAcknowledgesAcceptedLinksAndReturnsRefusedOnes() = runBlocking {
        val accepted = pending(CardLink(amine, amino), "11111111-1111-4111-8111-111111111111")
        val loop = pending(CardLink(amino, amine), "22222222-2222-4222-8222-222222222222")
        val engine = MockEngine { request ->
            val body = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            val batch = SyncJson.decodeFromString<BatchPushRequest>(body)
            assertEquals(2, batch.cardLinks.size)
            assertTrue("\"modified_at\"" !in body, "the server rejects unknown fields")
            respondJson(
                BatchPushResponse(
                    accepted = mapOf("card_links" to 1),
                    conflicts = mapOf(
                        "card_links" to listOf(
                            SyncPushConflictEntry(
                                reason = "cycle",
                                client = buildJsonObject { put("intent_id", loop.intentId) },
                            ),
                        ),
                    ),
                    cardLinks = listOf(
                        CardLinkPushResult(
                            accepted = true,
                            applied = true,
                            link = SyncCardLink("amine", 0, "amino-acid", 0, true, accepted.intentId, "x"),
                        ),
                    ),
                ),
            )
        }
        val client = syncClient(engine)

        val log = mutableListOf<SyncProgress>()
        val result = client.push(
            "token",
            SyncUploadPlan(cardLinks = listOf(accepted, loop)),
            { log += it.toSyncProgress(replaceLatest = false) },
        )

        assertEquals("Finished card prerequisites · 1 accepted · 1 conflicts", log.last().message)
        assertEquals(SyncLogLevel.Warning, log.last().level, "a refused link is not counted as accepted")
        assertEquals(setOf(accepted.intentId), result.uploadedCardLinkIntentIds)
        assertEquals(listOf(RefusedCardLink(loop.intentId, "cycle")), result.refusedCardLinks)
        assertTrue(result.refusedCardLinks.refusalMessage().contains("loop"))
        client.close()
    }

    @Test
    fun migrationFortyOneAddsLinkTablesAndTheLatestRating() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(
            null,
            """CREATE TABLE local_card_schedules (
                card_id INTEGER NOT NULL PRIMARY KEY, phase TEXT NOT NULL, due_at_ms INTEGER NOT NULL,
                stability REAL NOT NULL, difficulty REAL NOT NULL, scheduled_days INTEGER NOT NULL,
                repetitions INTEGER NOT NULL, lapses INTEGER NOT NULL, last_review_at_ms INTEGER NOT NULL,
                step INTEGER, stability_fast REAL
            )""".trimIndent(),
            0,
        )
        driver.execute(null, "INSERT INTO local_card_schedules VALUES (7,'Review',1000,3.5,5.0,4,2,0,900,NULL,NULL)", 0)
        KelmaDatabase.Schema.migrate(driver, 41, 42)
        KelmaDatabase.Schema.migrate(driver, 49, KelmaDatabase.Schema.version) // the schedules’ count of Agains, the links’ kind
        val queries = KelmaDatabase(driver).kelmaQueries
        assertNull(loadLocalSchedule(queries, 7)?.lastRating)
        upsertLocalSchedule(queries, checkNotNull(loadLocalSchedule(queries, 7)).copy(lastRating = Rating.Again))
        assertEquals(Rating.Again, loadLocalSchedule(queries, 7)?.lastRating)
        CardLinkPersistence(queries).change(listOf(CardLink(amine, amino)), linked = true, nowMillis = 1)
        assertEquals(setOf(CardLink(amine, amino)), CardLinkPersistence(queries).effective())
        driver.close()
    }

    @Test
    fun theDeckSwitchSyncsInTheDeckConfigOnlyWhenOff() {
        val config = buildJsonObject {
            put("newLimit", 5)
            put("someOtherClient", "kept")
        }
        val off = DeckOptions(newCardsPerDay = 5, usePrerequisites = false)
        val written = buildJsonObject { putSyncedDeckSettings(off, config) }
        assertEquals(false, written.syncedDeckSettings().usePrerequisites)
        assertEquals("\"kept\"", written["someOtherClient"].toString())
        assertTrue(written.holdsSyncedDeckSettings(off))
        val on = buildJsonObject { putSyncedDeckSettings(off.copy(usePrerequisites = true), written) }
        assertTrue("prerequisites" !in on)
        assertTrue(DeckOptions(usePrerequisites = false).withSyncedDeckSettings(on).usePrerequisites)
        assertEquals(false, DeckOptions().withSyncedDeckSettings(written).usePrerequisites)
        assertEquals(false, DeckOptions(usePrerequisites = false).withSyncedDeckSettings(null).usePrerequisites)
    }

    private fun pending(link: CardLink, intent: String) = PendingCardLinkUpload(link, true, intent, 1_000)

    private fun row(link: CardLink, linked: Boolean, intent: String, at: Long) = SyncCardLink(
        link.prerequisite.noteGuid,
        link.prerequisite.ord,
        link.dependent.noteGuid,
        link.dependent.ord,
        linked,
        intent,
        epochMillisToRfc3339(at),
        epochMillisToRfc3339(at),
    )

    private fun withLinks(block: (CardLinkPersistence, tech.kelma.db.KelmaQueries) -> Unit) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val queries = KelmaDatabase(driver).kelmaQueries
        try {
            block(CardLinkPersistence(queries), queries)
        } finally {
            driver.close()
        }
    }

    private fun syncClient(engine: MockEngine) = KelmaSyncClient(
        endpoint = "https://contract.kelma.invalid",
        httpClient = HttpClient(engine) { install(ContentNegotiation) { json(SyncJson) } },
    )
}

private val SyncJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

private inline fun <reified T> io.ktor.client.engine.mock.MockRequestHandleScope.respondJson(value: T) = respond(
    content = SyncJson.encodeToString(value),
    status = HttpStatusCode.OK,
    headers = headersOf(HttpHeaders.ContentType, "application/json"),
)

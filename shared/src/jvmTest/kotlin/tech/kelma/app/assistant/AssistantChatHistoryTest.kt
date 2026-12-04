package tech.kelma.app.assistant

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import tech.kelma.app.AssistantChatPersistence
import tech.kelma.app.newStore
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Thinking and steps in each answer, and chats kept on this device: saved, reopened, continued, managed. */
class AssistantChatHistoryTest {
    private fun editHund(meaning: String) = toolTurn(
        AssistantToolNames.EditNotes to args {
            putJsonArray("edits") { addJsonObject { put("note_id", "note-hund"); putJsonObject("fields") { put("Meaning", meaning) } } }
        },
    )

    @Test
    fun thinkingAndStepsStreamIntoTheAnswerAndFoldWhenItIsDone() = runBlocking {
        val fixture = AssistantFixture()
        lateinit var session: AssistantSession
        val seenLive = mutableListOf<AssistantEntry.Work>()
        val model = object : AssistantModelClient {
            override val destination = "fake.invalid"
            var call = 0

            override suspend fun complete(messages: List<AssistantApiMessage>, onDelta: (AssistantDelta) -> Unit): AssistantModelReply {
                call += 1
                onDelta(AssistantDelta.Thinking(if (call == 1) "Find Hund " else "Done, "))
                onDelta(AssistantDelta.Thinking(if (call == 1) "first." else "say so."))
                if (call == 1) onDelta(AssistantDelta.ToolStarted(AssistantToolNames.SearchNotes))
                if (call == 2) onDelta(AssistantDelta.Text("Found "))
                seenLive += session.state.value.entries.filterIsInstance<AssistantEntry.Work>().last()
                if (call == 2) {
                    val live = session.state.value.entries.last() as AssistantEntry.Reply
                    assertEquals("Found ", live.text, "text shows while it streams")
                }
                val turn = if (call == 1) toolTurn(AssistantToolNames.SearchNotes to args { put("query", "Hund") }) else textTurn("Found it: Hund.")
                return AssistantModelReply(turn, "google/gemini-3.1-flash-lite", AssistantUsage(1000, 50, 0.001))
            }
        }
        var clock = 10_000L
        session = AssistantSession({ model }, fixture.collection, now = { clock.also { clock += 3_000 } })

        session.send("Where is Hund?")

        assertTrue(seenLive.all { it.live }, "live while the model writes")
        assertEquals(listOf(AssistantStep.Thought("Find Hund first."), AssistantStep.Tool("Searching notes…", running = true)), seenLive[0].steps)
        val state = session.state.value
        val work = state.entries.filterIsInstance<AssistantEntry.Work>().single()
        assertEquals(
            listOf(
                AssistantStep.Thought("Find Hund first."),
                AssistantStep.Tool("Searched notes: “Hund” — 1 note"),
                AssistantStep.Thought("Done, say so."),
            ),
            work.steps,
        )
        assertTrue(!work.live && work.millis!! > 0)
        assertTrue(work.summary.startsWith("Thought for ") && work.summary.endsWith("· 1 step"), work.summary)
        assertEquals(AssistantUsage(2000, 100, 0.002), work.usage)
        assertEquals("google/gemini-3.1-flash-lite", work.model)
        assertEquals(listOf("Found it: Hund."), state.entries.filterIsInstance<AssistantEntry.Reply>().map { it.text })
        assertEquals(listOf("user", "work", "reply"), state.entries.map { it::class.simpleName!!.lowercase() })
    }

    @Test
    fun modelsWithoutStreamingShowTheirThinkingAndStepsWhenTheyAnswer() = runBlocking {
        val fixture = AssistantFixture()
        val turns = listOf(toolTurn(AssistantToolNames.Overview to args {}), textTurn("Two decks."))
        var call = 0
        val model = object : AssistantModelClient {
            override val destination = "fake.invalid"

            override suspend fun complete(messages: List<AssistantApiMessage>, onDelta: (AssistantDelta) -> Unit) =
                AssistantModelReply(turns[call++], "m", reasoning = "Plain thinking.".takeIf { call == 1 })
        }
        val session = AssistantSession({ model }, fixture.collection)
        session.send("What decks do I have?")
        val work = session.state.value.entries.filterIsInstance<AssistantEntry.Work>().single()
        assertEquals(listOf(AssistantStep.Thought("Plain thinking."), AssistantStep.Tool("Read the deck and note-type overview")), work.steps)
        assertNull(work.usage, "no usage reported, none shown")
        assertNull(session.state.value.usage)
    }

    @Test
    fun anAnswerCutOffPartWayLeavesNoHalfReplyAndRetryAsksAgain() = runBlocking {
        val fixture = AssistantFixture()
        var cut = true
        val model = object : AssistantModelClient {
            override val destination = "fake.invalid"

            override suspend fun complete(messages: List<AssistantApiMessage>, onDelta: (AssistantDelta) -> Unit): AssistantModelReply {
                onDelta(AssistantDelta.Thinking("Checking. "))
                onDelta(AssistantDelta.Text("The answer is"))
                if (cut) throw AssistantModelException(AssistantModelException.Kind.Unavailable, "The answer was cut off. Try again.")
                return AssistantModelReply(textTurn("The answer is fine."), "m")
            }
        }
        val session = AssistantSession({ model }, fixture.collection)
        session.send("Is the answer right?")
        assertEquals("The answer was cut off. Try again.", session.state.value.error?.message)
        assertTrue(session.state.value.entries.none { it is AssistantEntry.Reply }, "the half reply never reached the conversation")
        cut = false
        session.retry()
        assertEquals(listOf("The answer is fine."), session.state.value.entries.filterIsInstance<AssistantEntry.Reply>().map { it.text })
    }

    @Test
    fun chatsAreSavedReopenedWithTheirFinalStateAndContinued() = runBlocking {
        val fixture = AssistantFixture()
        val chats = fixture.store.assistantChats
        val model = ScriptedModel(
            listOf(
                editHund("dog (m.)"), textTurn("Prepared the fix."),
                editHund("Hund, der"), textTurn("Another one."),
                textTurn("Noted."),
            ),
        )
        var clock = 1_000L
        val session = AssistantSession({ model }, fixture.collection, now = { clock++ }, chats = chats, newChatId = { "chat-1" })
        session.send("The meaning of Hund is wrong")
        val first = session.state.value.proposals.values.single()
        session.apply(first.id)
        session.send("And the word too")
        val second = session.state.value.proposals.values.single { it.id != first.id }
        assertEquals("chat-1", session.state.value.chatId)

        val summary = chats.list().single()
        assertEquals("The meaning of Hund is wrong", summary.title)
        assertEquals("fake-model", summary.model)
        assertEquals(listOf(summary), chats.list("HUND"), "search ignores case")
        assertEquals(listOf(summary), chats.list("prepared the fix"), "replies are searched too")
        assertEquals(emptyList(), chats.list("note_type"), "what tools read is not searched")

        // Another session (the app restarted) reopens it.
        val later = AssistantSession({ model }, fixture.collection, chats = chats, newChatId = { "chat-2" })
        assertTrue(later.open("chat-1"))
        val reopened = later.state.value
        assertEquals(session.state.value.entries.map { it.key }, reopened.entries.map { it.key })
        assertEquals(AssistantProposal.Status.Applied, reopened.proposals.getValue(first.id).status)
        assertEquals(AssistantProposal.Status.Discarded, reopened.proposals.getValue(second.id).status, "a pending proposal can't be applied later")
        assertEquals(first.preview.diffs, reopened.proposals.getValue(first.id).preview.diffs, "old chats keep what changed")
        assertNull(reopened.undoableProposalId, "only the current session's newest applied proposal offers Undo")
        later.apply(second.id)
        assertEquals("dog (m.)", fixture.snapshot().collection.notes.getValue("note-hund").fields[1], "a reopened proposal never writes")

        later.send("Thanks")
        val told = model.requests.last().last { it.role == "user" }.content.orEmpty()
        assertTrue("Proposal ${second.id} (${second.preview.title}) was not applied" in told, told)
        assertEquals(3, model.requests.last().count { it.role == "user" }, "the whole conversation continues")
        assertEquals(1, chats.list().size, "continued, not copied")
    }

    @Test
    fun renameDeleteAndDeleteAllManageTheSavedChats() = runBlocking {
        val fixture = AssistantFixture()
        val chats = fixture.store.assistantChats
        var id = 0
        var clock = 0L
        val session = AssistantSession(
            { ScriptedModel(List(4) { textTurn("ok") }) }, fixture.collection, now = { ++clock }, chats = chats, newChatId = { "c${++id}" },
        )
        session.send("first chat")
        session.reset()
        assertNull(session.state.value.chatId)
        session.send("second chat")
        assertEquals(listOf("second chat", "first chat"), chats.list().map { it.title })

        chats.rename("c1", "German nouns")
        session.send("more")
        assertEquals("German nouns", chats.list().first { it.id == "c1" }.title)
        assertEquals("second chat", chats.list().first { it.id == "c2" }.title, "a rename is kept when the chat is saved again")

        chats.delete("c1")
        assertEquals(listOf("c2"), chats.list().map { it.id })
        chats.deleteAll()
        assertTrue(chats.list().isEmpty())
    }

    @Test
    fun theControllerStartsANewChatWhenTheOpenOneIsDeleted() = runBlocking {
        val fixture = AssistantFixture()
        val controller = AssistantController(
            InMemoryAssistantSettingsStorage(AssistantDeviceSettings(AssistantProvider.Custom, customBaseUrl = "https://fake.invalid/v1", customModel = "fake")),
            tech.kelma.app.InMemoryCredentialVault(), fixture.collection, assistantHttpClient(), Dispatchers.Unconfined,
            today = { "2026-12-03" }, chats = fixture.store.assistantChats, modelOverride = ScriptedModel(listOf(textTurn("ok"))),
        )
        controller.session.send("hello")
        val id = controller.session.state.value.chatId!!
        assertNull(controller.deleteChat(id))
        assertNull(controller.session.state.value.chatId)
        assertTrue(controller.session.state.value.entries.isEmpty())
        assertTrue(controller.chats().getOrThrow().isEmpty())
    }

    @Test
    fun chatsBelongToTheAccountsDatabaseAndGoWithItsData() = runBlocking {
        val one = newStore()
        val two = newStore()
        val snapshot = AssistantChatSnapshot(history = emptyList(), entries = listOf(AssistantEntry.User("e0", "hi", null)))
        one.assistantChats.save(AssistantChatSummary("a", "hi", "m", 1, 1), snapshot, "hi")
        assertEquals(1, one.assistantChats.list().size)
        assertTrue(two.assistantChats.list().isEmpty(), "another account or profile has its own chats")
        one.clearAll()
        assertTrue(one.assistantChats.list().isEmpty(), "removing the account's data from this device removes its chats")
    }

    @Test
    fun migration43AddsTheChatTable() = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        driver.execute(null, "DROP TABLE assistant_chats", 0)
        KelmaDatabase.Schema.migrate(driver, 43, 44)
        val chats = AssistantChatPersistence(KelmaDatabase(driver), Dispatchers.Unconfined)
        chats.save(
            AssistantChatSummary("x", "100% sure_of_it", "m", 5, 6),
            AssistantChatSnapshot(history = listOf(AssistantApiMessage.user("100% sure_of_it")), entries = emptyList()),
            "100% sure_of_it",
        )
        assertEquals(listOf("x"), chats.list("100%").map { it.id })
        assertEquals(emptyList(), chats.list("100x"), "LIKE wildcards in a search are literal")
        assertEquals(listOf(AssistantApiMessage.user("100% sure_of_it")), chats.load("x")?.history)
        assertEquals(44L, KelmaDatabase.Schema.version)
    }
}

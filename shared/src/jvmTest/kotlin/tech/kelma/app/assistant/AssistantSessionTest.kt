package tech.kelma.app.assistant

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssistantSessionTest {
    @Test
    fun listToCardsIsProposedThenAppliedAndUndoneInOneStep() = runBlocking {
        val fixture = AssistantFixture()
        val model = ScriptedModel(
            listOf(
                toolTurn(AssistantToolNames.Overview to JsonObject(emptyMap())),
                toolTurn(AssistantToolNames.CreateNotes to createTwoNotes()),
                textTurn("I prepared 2 notes. Review and apply them."),
                textTurn("Done."),
            ),
        )
        val session = AssistantSession({ model }, fixture.collection)

        session.send("Turn this list into cards: Baum - tree, Haus - house")

        val state = session.state.value
        val proposal = state.proposals.values.single()
        assertEquals(AssistantProposal.Status.Pending, proposal.status)
        assertEquals("Add 2 notes (2 cards) to German::Nouns", proposal.preview.title)
        assertTrue(fixture.store.loadLocalContent().notes.isEmpty(), "proposals must not write")
        assertEquals(
            listOf("user", "assistant", "tool", "assistant", "tool", "assistant"),
            model.requests.last().map { it.role } + "assistant",
        )
        assertTrue(model.requests[1].last().content.orEmpty().contains("\"note_types\""))
        assertEquals(listOf("Read the deck and note-type overview", "Prepared: ${proposal.preview.title}"),
            state.entries.filterIsInstance<AssistantEntry.Activity>().map { it.text })
        assertEquals(330, state.promptTokens + state.completionTokens)

        session.apply(proposal.id)
        val notes = fixture.store.loadLocalContent().notes.values
        assertEquals(setOf("Baum", "Haus"), notes.map { it.fields.first() }.toSet())
        assertEquals(proposal.id, session.state.value.undoableProposalId)

        session.undo(proposal.id)
        assertTrue(fixture.store.loadLocalContent().notes.isEmpty())
        assertEquals(AssistantProposal.Status.Undone, session.state.value.proposals.getValue(proposal.id).status)
        assertNull(session.state.value.undoableProposalId)

        session.send("Thanks")
        val told = model.requests.last().last { it.role == "user" }.content.orEmpty()
        assertTrue(told.startsWith("[The learner applied proposal p1"), told)
        assertTrue("undid proposal p1" in told)
    }

    @Test
    fun modelFailuresSurfaceAsActionableErrorsAndRetryKeepsTheConversation() = runBlocking {
        val fixture = AssistantFixture()
        var fail = true
        val model = object : AssistantModelClient {
            override val destination = "fake.invalid"
            override suspend fun complete(messages: List<AssistantApiMessage>): AssistantModelReply {
                if (fail) throw AssistantModelException(AssistantModelException.Kind.ConsentRequired, "Allow AI processing")
                return AssistantModelReply(textTurn("Hello"), "fake")
            }
        }
        val session = AssistantSession({ model }, fixture.collection)
        session.send("Hi")
        assertEquals(AssistantModelException.Kind.ConsentRequired, session.state.value.error?.kind)
        fail = false
        session.retry()
        assertNull(session.state.value.error)
        assertEquals("Hello", (session.state.value.entries.last() as AssistantEntry.Reply).text)
    }

    @Test
    fun askAboutThisCardAttachesOnlyThatCard() = runBlocking {
        val fixture = AssistantFixture()
        val model = ScriptedModel(listOf(textTurn("Try a mnemonic.")))
        val session = AssistantSession({ model }, fixture.collection)
        session.send("Make a mnemonic", AssistantCardContext(11L, "note-hund", "German", "Hund", "dog"))
        val sent = model.requests.single().single().content.orEmpty()
        assertTrue("card_id 11, note_id note-hund, deck German" in sent)
        assertTrue(sent.endsWith("Make a mnemonic"))
    }

    @Test
    fun runawayToolLoopsStopAfterTheRoundLimit() = runBlocking {
        val fixture = AssistantFixture()
        val model = ScriptedModel(List(3) { toolTurn(AssistantToolNames.Overview to JsonObject(emptyMap())) })
        val session = AssistantSession({ model }, fixture.collection, maxRounds = 3)
        session.send("Loop")
        assertEquals(3, model.requests.size)
        assertTrue(session.state.value.error?.message.orEmpty().contains("stopped after 3 steps"))
        assertTrue(!session.state.value.busy)
    }

    private fun createTwoNotes() = args {
        put("deck", "German::Nouns")
        put("note_type", "Vocab")
        putJsonArray("notes") {
            addJsonObject { putJsonObject("fields") { put("Word", "Baum"); put("Meaning", "tree") } }
            addJsonObject {
                putJsonObject("fields") { put("word", "Haus"); put("Meaning", "house") }
                putJsonArray("tags") { add("home") }
            }
        }
    }
}

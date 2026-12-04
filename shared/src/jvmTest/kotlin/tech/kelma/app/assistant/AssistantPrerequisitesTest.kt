package tech.kelma.app.assistant

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import tech.kelma.app.CardKey
import tech.kelma.app.CardLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The assistant proposes card prerequisites like any other change: previewed, applied, undone. */
class AssistantPrerequisitesTest {
    private val recognise = CardKey("note-hund", 0)
    private val article = CardKey("note-hund", 1)

    @Test
    fun linkCardsPreviewsTheEffectAppliesAndUndoes() = runBlocking {
        val fixture = AssistantFixture()
        val executor = fixture.executor()
        val outcome = executor.run(
            AssistantToolNames.LinkCards,
            args {
                put("action", "link")
                putJsonArray("prerequisites") { add("11") }
                putJsonArray("dependents") { add("12") }
            },
        )
        val proposal = assertNotNull(outcome.proposal, outcome.result)
        assertEquals("Link 1 prerequisite", proposal.preview.title)
        assertEquals("needs Hund · card 1", proposal.preview.diffs.single().rows.single().after)
        val effect = proposal.preview.details.single()
        assertTrue(effect.startsWith("Hund · card 2 will wait until"), effect)

        val inverse = assertNotNull(fixture.collection.apply(proposal.liveChange))
        assertEquals(setOf(CardLink(recognise, article)), fixture.store.loadLocalContent().cardLinks)
        val notes = executor.run(AssistantToolNames.GetNotes, args { putJsonArray("note_ids") { add("note-hund") } })
        val read = Json.parseToJsonElement(notes.result).jsonObject
        val cards = read.getValue("notes").jsonArray.single().jsonObject.getValue("cards").jsonArray.map { it.jsonObject }
        assertEquals("11", cards[1].getValue("needs").jsonArray.single().jsonPrimitive.content)
        val why = cards[1].getValue("waits_for").jsonArray.single().jsonObject.getValue("why").jsonPrimitive.content
        assertEquals("not studied yet", why)
        assertTrue(cards[1].getValue("waiting_for_prerequisites").jsonPrimitive.content == "true")

        val loop = executor.run(
            AssistantToolNames.LinkCards,
            args {
                put("action", "link")
                putJsonArray("prerequisites") { add("12") }
                putJsonArray("dependents") { add("11") }
            },
        )
        assertTrue("loop" in loop.result, loop.result)
        fixture.collection.apply(inverse)
        assertTrue(fixture.store.loadLocalContent().cardLinks.isEmpty())
    }

    @Test
    fun splittingACardCreatesItsPrerequisitesInOneProposalAndUndoRemovesThem() = runBlocking {
        val fixture = AssistantFixture()
        val outcome = fixture.executor().run(
            AssistantToolNames.CreateNotes,
            args {
                put("deck", "German")
                put("note_type", "Vocab")
                putJsonArray("notes") {
                    addJsonObject {
                        putJsonObject("fields") { put("Word", "Hu-"); put("Meaning", "first part") }
                        putJsonArray("prerequisite_of") { add("11") }
                    }
                    addJsonObject {
                        putJsonObject("fields") { put("Word", "-nd"); put("Meaning", "second part") }
                        putJsonArray("prerequisite_of") { add("11") }
                        putJsonArray("requires") { add("new:1") }
                    }
                }
            },
        )
        val proposal = assertNotNull(outcome.proposal, outcome.result)
        val links = proposal.preview.diffs.first()
        assertEquals("Prerequisites", links.title)
        assertEquals(listOf("needs New note 1", "needs New note 2", "needs New note 1"), links.rows.map { it.after })
        assertTrue("\"prerequisite_links\":3" in outcome.result, outcome.result)

        val inverse = assertNotNull(fixture.collection.apply(proposal.liveChange))
        val created = fixture.snapshot().collection.notes.values.filter { it.fields.first() in setOf("Hu-", "-nd") }
        assertEquals(2, created.size)
        val stored = fixture.store.loadLocalContent().cardLinks
        assertEquals(3, stored.size)
        val createdGuids = created.map { it.guid }
        assertTrue(stored.all { it.dependent == recognise || it.dependent.noteGuid in createdGuids })

        fixture.collection.apply(inverse)
        assertTrue(fixture.store.loadLocalContent().cardLinks.isEmpty())
        assertTrue(fixture.snapshot().collection.notes.values.none { it.fields.first() in setOf("Hu-", "-nd") })

        val selfLoop = fixture.executor().run(
            AssistantToolNames.CreateNotes,
            args {
                put("deck", "German")
                put("note_type", "Vocab")
                putJsonArray("notes") {
                    addJsonObject {
                        putJsonObject("fields") { put("Word", "x") }
                        putJsonArray("requires") { add("new:2") }
                    }
                    addJsonObject {
                        putJsonObject("fields") { put("Word", "y") }
                        putJsonArray("requires") { add("new:1") }
                    }
                }
            },
        )
        assertTrue("loop" in selfLoop.result, selfLoop.result)
    }
}

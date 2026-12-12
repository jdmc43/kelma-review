package tech.kelma.app.assistant

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import tech.kelma.app.AppPlace
import tech.kelma.app.OptionGuides
import tech.kelma.app.help.BundledHelp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "How do I…?": answers from the bundled help, then the change itself or a button to the right place. */
class AssistantHelpTest {
    @Test
    fun aHowDoIQuestionIsAnsweredFromItsTopicAndOffersThePlace() = runBlocking {
        val fixture = AssistantFixture()
        val model = ScriptedModel(
            listOf(
                toolTurn(AssistantToolNames.HelpTopic to args { put("question", "import from Anki") }),
                toolTurn(AssistantToolNames.OpenInApp to args { put("place", "import") }),
                textTurn("Export from Anki as .apkg, then choose Import File. I added a button for it."),
                textTurn("Glad it worked."),
            ),
        )
        val session = AssistantSession({ model }, fixture.collection)

        session.send("How do I import from Anki?")

        val help = Json.parseToJsonElement(model.requests[1].last().content.orEmpty()).jsonObject
        val topic = help.getValue("topics").jsonArray.first().jsonObject
        assertEquals("import-anki", topic.getValue("id").jsonPrimitive.content)
        assertEquals("desktop", help.getValue("device").jsonPrimitive.content, "the JVM test app is the desktop app")
        assertTrue("**Import File** under the deck list" in topic.getValue("answer").jsonPrimitive.content)
        assertEquals("""[{"place":"import"}]""", topic.getValue("can_open").toString())
        assertTrue(help.getValue("other_topics").jsonArray.size >= BundledHelp.topics.size - 3, "the rest of the index")
        val state = session.state.value
        assertEquals(listOf("Read help: How do I import from Anki?", "Prepared: Import a file"), state.toolSteps)
        val proposal = state.proposals.values.single()
        assertEquals(AppPlace.Import, proposal.place)
        assertNull(proposal.change, "a place changes nothing in the collection")

        assertEquals(AppPlace.Import, session.apply(proposal.id))
        assertEquals(AssistantProposal.Status.Applied, session.state.value.proposals.getValue(proposal.id).status)
        assertEquals(AppPlace.Import, session.apply(proposal.id), "the button opens the place again")
        assertNull(session.state.value.undoableProposalId, "nothing to undo")

        session.send("Done!")
        val told = model.requests.last().last { it.role == "user" }.content.orEmpty()
        assertTrue(told.startsWith("[The learner used proposal p1 (Import a file).]"), told)
        assertEquals(1, Regex("used proposal").findAll(told).count(), "told once")
    }

    @Test
    fun makingReviewsLighterExplainsTheSettingsAndProposesTheChange() = runBlocking {
        val fixture = AssistantFixture()
        val model = ScriptedModel(
            listOf(
                toolTurn(AssistantToolNames.HelpTopic to args { put("question", "make my daily reviews lighter") }),
                toolTurn(
                    AssistantToolNames.SetDeckOptions to args {
                        put("deck", "German")
                        put("new_cards_per_day", 10)
                    },
                ),
                textTurn("Fewer new cards is the gentlest fix. I prepared 10 new cards a day for German."),
            ),
        )
        val session = AssistantSession({ model }, fixture.collection)

        session.send("Make my daily reviews lighter")

        val topic = Json.parseToJsonElement(model.requests[1].last().content.orEmpty()).jsonObject
            .getValue("topics").jsonArray.first().jsonObject
        assertEquals("lighter-reviews", topic.getValue("id").jsonPrimitive.content)
        val settings = topic.getValue("settings").jsonArray.associate {
            it.jsonObject.getValue("id").jsonPrimitive.content to it.jsonObject.getValue("explanation").jsonPrimitive.content
        }
        assertEquals(OptionGuides.NewCardsPerDay.text, settings["newCardsPerDay"], "Kelma's own option explanation")
        assertTrue(settings.getValue("desiredRetention").endsWith("Recommended: 90%."))
        assertEquals("""["set_deck_options"]""", topic.getValue("assistant_can").toString())
        val proposal = session.state.value.proposals.values.single()
        assertEquals(AssistantProposal.Status.Pending, proposal.status, "the offer is a normal previewed proposal")
        session.apply(proposal.id)
        assertEquals(10, fixture.store.loadLocalContent().deckOptions.getValue("German").newCardsPerDay)
        session.undo(proposal.id)
        assertEquals(AssistantProposal.Status.Undone, session.state.value.proposals.getValue(proposal.id).status)
    }

    @Test
    fun helpIsWrittenForThePhoneOnPhonesAndFindsTopicsById() = runBlocking {
        val fixture = AssistantFixture()
        var next = 0
        val phone = AssistantToolExecutor(fixture.collection, desktop = false) { "p${++next}" }
        val result = Json.parseToJsonElement(phone.run(AssistantToolNames.HelpTopic, args { put("topic", "waiting") }).result).jsonObject
        assertEquals("phone", result.getValue("device").jsonPrimitive.content)
        val topic = (result.getValue("topics") as JsonArray).single().jsonObject
        assertEquals("Why is this card waiting?", topic.getValue("title").jsonPrimitive.content)
        assertEquals(
            """[{"place":"browse","query":"is:waiting"},{"place":"options","section":"prerequisites"}]""",
            topic.getValue("can_open").toString(),
        )
        val none = phone.run(AssistantToolNames.HelpTopic, args { put("question", "zqxw blorp") })
        assertTrue("No topic matches" in none.result && "other_topics" in none.result)
        assertEquals("Read help: no matching topic", none.activity)
        val missing = phone.run(AssistantToolNames.HelpTopic, JsonObject(emptyMap()))
        assertTrue(missing.result.startsWith("{\"error\""), missing.result)
    }

    @Test
    fun placesAreCheckedAgainstTheCollection() = runBlocking {
        val fixture = AssistantFixture()
        val executor = fixture.executor()
        fun place(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = runBlocking { executor.run(AssistantToolNames.OpenInApp, args(build)) }

        val options = place { put("place", "options"); put("section", "daily-limits"); put("deck", "german") }
        assertEquals(AppPlace.Options("daily-limits", "German"), options.proposal?.place, "the deck as the collection spells it")
        assertEquals("Open Options › Daily limits for “German”", options.proposal?.preview?.title)
        val browse = place { put("place", "browse"); put("query", "deck:German") }
        assertEquals("""{"proposal_id":"p2","status":"a button the learner can press to go there","summary":"Open Browse: deck:German","matching_cards":2}""", browse.result)
        assertEquals(listOf("2 cards match this search"), browse.proposal?.preview?.details)
        assertEquals(AppPlace.NoteTypes(ClozeTypeIdForTest, "Cloze"), place { put("place", "note_types"); put("note_type", "cloze") }.proposal?.place)
        assertEquals(AppPlace.Tutorial, place { put("place", "tutorial") }.proposal?.place)

        fun error(outcome: AssistantToolOutcome) = Json.parseToJsonElement(outcome.result).jsonObject["error"]?.jsonPrimitive?.content.orEmpty()
        assertTrue(error(place { put("place", "options"); put("deck", "Spanish") }).startsWith("No deck \"Spanish\""))
        assertTrue(error(place { put("place", "options"); put("section", "fonts") }).startsWith("No Options section \"fonts\". Sections: appearance,"))
        assertTrue(error(place { put("place", "note_types"); put("note_type", "Nope") }).startsWith("No note type \"Nope\""))
        assertTrue(error(place { put("place", "settings") }).startsWith("No place \"settings\". Places: options, browse"))
    }

    @Test
    fun aPlaceInAReopenedChatCanStillBeOpened() = runBlocking {
        val fixture = AssistantFixture()
        val model = ScriptedModel(
            listOf(
                toolTurn(
                    AssistantToolNames.OpenInApp to args { put("place", "options"); put("section", "retention") },
                    AssistantToolNames.SetDeckOptions to args { put("deck", "German"); put("desired_retention", 0.85) },
                ),
                textTurn("Here is the setting, and a lower target for German."),
            ),
        )
        val session = AssistantSession({ model }, fixture.collection, chats = fixture.store.assistantChats)
        session.send("Show me desired retention")
        val chatId = checkNotNull(session.state.value.chatId)

        session.reset()
        assertTrue(session.open(chatId))

        val proposals = session.state.value.proposals.values.associateBy { it.place != null }
        assertEquals(AssistantProposal.Status.Pending, proposals.getValue(true).status, "a place changes nothing, so it stays")
        assertEquals(AssistantProposal.Status.Discarded, proposals.getValue(false).status, "an unapplied change expires")
        assertEquals(AppPlace.Options("retention"), session.apply(proposals.getValue(true).id))
    }

    private companion object {
        const val ClozeTypeIdForTest = tech.kelma.app.ClozeTypeId
    }
}

package tech.kelma.app.assistant

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import tech.kelma.app.CardStudyState
import tech.kelma.app.VocabTypeId
import tech.kelma.app.css
import tech.kelma.app.withLocalContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AssistantToolExecutorTest {
    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content

    @Test
    fun searchReturnsNotesWithCardsAndSupportsFieldFilters() = runBlocking {
        val fixture = AssistantFixture()
        val executor = fixture.executor()
        val found = Json.parseToJsonElement(executor.run(AssistantToolNames.SearchNotes, args { put("query", "deck:German") }).result).jsonObject
        assertEquals(1, found.getValue("matching_notes").jsonPrimitive.content.toInt())
        val note = found.getValue("notes").jsonArray.single().jsonObject
        assertEquals("note-hund", note.str("note_id"))
        assertEquals("Hund", note.getValue("fields").jsonObject.str("Word"))
        assertEquals(listOf("Recognise", "Article"), note.getValue("cards").jsonArray.map { it.jsonObject.str("template") })

        val filtered = executor.run(
            AssistantToolNames.SearchNotes,
            args { put("query", ""); put("field", "Article"); put("pattern", "^die$") },
        )
        assertTrue("\"matching_notes\":0" in filtered.result, filtered.result)
        assertTrue(filtered.activity.startsWith("Searched notes"))
    }

    @Test
    fun badArgumentsComeBackToTheModelAsErrors() = runBlocking {
        val executor = AssistantFixture().executor()
        val missing = executor.run(AssistantToolNames.GetNoteType, args { put("note_type", "Nope") })
        assertTrue(missing.result.startsWith("{\"error\":\"No note type \\\"Nope\\\""), missing.result)
        val invalid = executor.execute(AssistantToolCall("x", function = AssistantToolFunction(AssistantToolNames.GetNotes, "{oops")))
        assertTrue("not valid JSON" in invalid.result)
        val unknownField = executor.run(
            AssistantToolNames.EditNotes,
            args { putJsonArray("edits") { addJsonObject { put("note_id", "note-hund"); putJsonObject("fields") { put("Nope", "x") } } } },
        )
        assertTrue("no field \\\"Nope\\\"" in unknownField.result, unknownField.result)
    }

    @Test
    fun editNotesPreviewsDiffsAndRenderedCardsAndUndoRestores() = runBlocking {
        val fixture = AssistantFixture()
        val outcome = fixture.executor().run(
            AssistantToolNames.EditNotes,
            args {
                putJsonArray("edits") {
                    addJsonObject {
                        put("note_id", "note-hund")
                        putJsonObject("fields") { put("Meaning", "dog (m.)") }
                        putJsonArray("add_tags") { add("animal") }
                    }
                }
            },
        )
        val proposal = assertNotNull(outcome.proposal)
        val rows = proposal.preview.diffs.single().rows
        assertEquals(listOf("Meaning", "Tags"), rows.map { it.label })
        assertEquals("dog" to "dog (m.)", rows.first().before to rows.first().after)
        val card = proposal.preview.cards.single()
        assertTrue(card.after.backHtml.orEmpty().contains("dog (m.)"))
        assertTrue(card.before?.backHtml.orEmpty().contains("dog"))

        val inverse = assertNotNull(fixture.collection.apply(proposal.liveChange))
        assertEquals(listOf("Hund", "dog (m.)", "der"), fixture.snapshot().collection.notes.getValue("note-hund").fields)
        fixture.collection.apply(inverse)
        val restored = fixture.snapshot().collection.notes.getValue("note-hund")
        assertEquals(listOf("Hund", "dog", "der"), restored.fields)
        assertTrue("animal" !in restored.tags)
    }

    @Test
    fun noteTypeEditsAreCheckedAndPreviewedBeforeAndAfter() = runBlocking {
        val fixture = AssistantFixture()
        val executor = fixture.executor()
        val typo = executor.run(
            AssistantToolNames.EditNoteType,
            args {
                put("note_type", "Vocab")
                putJsonArray("templates") { addJsonObject { put("template", "Recognise"); put("front", "{{word}}") } }
            },
        )
        assertTrue("did you mean Word?" in typo.result, typo.result)
        val unbalanced = executor.run(
            AssistantToolNames.EditNoteType,
            args {
                put("note_type", "Vocab")
                putJsonArray("templates") { addJsonObject { put("template", "0"); put("front", "{{#Article}}{{Word}}") } }
            },
        )
        assertTrue("unclosed" in unbalanced.result, unbalanced.result)

        val gender = executor.run(
            AssistantToolNames.EditNoteType,
            args {
                put("note_type", "Vocab")
                putJsonArray("templates") {
                    addJsonObject { put("template", "Recognise"); put("front", "<span class=noun data-article=\"{{Article}}\">{{Word}}</span>") }
                }
                put("css", ".noun[data-article=der]{color:blue}.noun[data-article=die]{color:red}.noun[data-article=das]{color:green}")
            },
        )
        val proposal = assertNotNull(gender.proposal, gender.result)
        val preview = proposal.preview.cards.single()
        assertTrue(preview.after.frontHtml.orEmpty().contains("data-article=\"der\""))
        assertTrue(preview.after.cardCss.contains("color:blue"))
        assertTrue(preview.before?.cardCss.orEmpty() == ".card {}")
        assertTrue("\"preview_front_text\":\"Hund\"" in gender.result, gender.result)

        val inverse = assertNotNull(fixture.collection.apply(proposal.liveChange))
        assertTrue(fixture.snapshot().collection.notetypes.getValue(VocabTypeId).definition.css().contains("color:blue"))
        assertEquals(1, fixture.store.prepareSyncUpload().notetypeEdits.size)
        fixture.collection.apply(inverse)
        assertEquals(".card {}", fixture.snapshot().collection.notetypes.getValue(VocabTypeId).definition.css())
    }

    @Test
    fun moveRenameAndOptionsApplyAndUndo() = runBlocking {
        val fixture = AssistantFixture()
        val executor = fixture.executor()
        val move = assertNotNull(
            executor.run(AssistantToolNames.MoveCards, args { putJsonObject("cards") { putJsonArray("card_ids") { add("12") } }; put("deck", "German::Articles") }).proposal,
        )
        assertEquals("Move 1 card to German::Articles", move.preview.title)
        val moveBack = assertNotNull(fixture.collection.apply(move.liveChange))
        assertEquals("German::Articles", fixture.snapshot().collection.cards.getValue(12L).deckName)
        fixture.collection.apply(moveBack)
        assertEquals("German", fixture.snapshot().collection.cards.getValue(12L).deckName)

        val rename = assertNotNull(executor.run(AssistantToolNames.RenameDeck, args { put("deck", "german"); put("new_name", "Deutsch") }).proposal)
        assertEquals(AssistantChange.RenameDeck("German", "Deutsch"), rename.change)
        val renameBack = assertNotNull(fixture.collection.apply(rename.liveChange))
        assertTrue(fixture.snapshot().collection.cards.values.all { it.deckName == "Deutsch" })
        fixture.collection.apply(renameBack)
        assertTrue(fixture.snapshot().collection.cards.values.all { it.deckName == "German" })

        val options = assertNotNull(
            executor.run(AssistantToolNames.SetDeckOptions, args { put("deck", "German"); put("new_cards_per_day", 5); put("learning_steps", "2m 1h") }).proposal,
        )
        assertEquals(listOf("New cards per day", "Learning steps"), options.preview.diffs.single().rows.map { it.label })
        fixture.collection.apply(options.liveChange)
        assertEquals(listOf(2, 60), fixture.snapshot().optionsFor("German").learningStepsMinutes)
        val unchanged = executor.run(AssistantToolNames.SetDeckOptions, args { put("deck", "German"); put("new_cards_per_day", 5) })
        assertTrue("Nothing would change" in unchanged.result)
    }

    @Test
    fun cardChangesSuspendFlagAndBuryWithUndo() = runBlocking {
        val fixture = AssistantFixture()
        val executor = fixture.executor()
        val suspend = assertNotNull(
            executor.run(AssistantToolNames.ChangeCards, args { putJsonObject("cards") { putJsonArray("note_ids") { add("note-hund") } }; put("action", "suspend") }).proposal,
        )
        val resume = assertNotNull(fixture.collection.apply(suspend.liveChange))
        assertTrue(fixture.snapshot().collection.cards.values.all { it.studyState == CardStudyState.Suspended })
        fixture.collection.apply(resume)
        assertTrue(fixture.snapshot().collection.cards.values.all { it.studyState == CardStudyState.Active })

        val flag = assertNotNull(
            executor.run(AssistantToolNames.ChangeCards, args { putJsonObject("cards") { put("query", "deck:German") }; put("action", "flag"); put("flag", 4) }).proposal,
        )
        assertEquals("Flag 2 cards blue", flag.preview.title)
        val unflag = assertNotNull(fixture.collection.apply(flag.liveChange))
        assertEquals(mapOf(11L to 4, 12L to 4), fixture.snapshot().cardFlags)
        fixture.collection.apply(unflag)
        assertTrue(fixture.snapshot().cardFlags.isEmpty())

        val bury = assertNotNull(
            executor.run(AssistantToolNames.ChangeCards, args { putJsonObject("cards") { putJsonArray("card_ids") { add("11") } }; put("action", "bury") }).proposal,
        )
        val unbury = assertNotNull(fixture.collection.apply(bury.liveChange))
        assertEquals(setOf(11L), fixture.snapshot().buriedCardIds)
        fixture.collection.apply(unbury)
        assertTrue(fixture.snapshot().buriedCardIds.isEmpty())
    }

    @Test
    fun tagNotesBySelectorAndReviewStatsForLeeches() = runBlocking {
        val fixture = AssistantFixture()
        val executor = fixture.executor()
        val tag = assertNotNull(
            executor.run(
                AssistantToolNames.TagNotes,
                args {
                    putJsonObject("notes") { put("query", ""); put("field", "Article"); put("pattern", "^der$") }
                    putJsonArray("add_tags") { add("gender::m") }
                },
            ).proposal,
        )
        assertEquals("Tag 1 note", tag.preview.title)

        val card = fixture.store.load().collection.cards.getValue(11L)
        listOf(tech.kelma.app.Rating.Again, tech.kelma.app.Rating.Good, tech.kelma.app.Rating.Again).forEachIndexed { index, rating ->
            fixture.store.recordReview(card, rating, reviewedAtMillis = AssistantFixture.Now - (3 - index) * 86_400_000L)
        }
        val stats = Json.parseToJsonElement(executor.run(AssistantToolNames.ReviewStats, args { put("query", "deck:German") }).result).jsonObject
        assertEquals(3, stats.getValue("reviews_in_window").jsonPrimitive.content.toInt())
        val hardest = stats.getValue("hardest_cards").jsonArray.first().jsonObject
        assertEquals("11", hardest.str("card_id"))
        assertEquals(listOf("again", "good", "again"), hardest.getValue("last_answers").jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun overviewListsDecksNoteTypesAndFields() = runBlocking {
        val fixture = AssistantFixture()
        val overview = Json.parseToJsonElement(fixture.executor().run(AssistantToolNames.Overview, JsonObject(emptyMap())).result).jsonObject
        val vocab = overview.getValue("note_types").jsonArray.map { it.jsonObject }.first { it.str("name") == "Vocab" }
        assertEquals(listOf("Word", "Meaning", "Article"), vocab.getValue("fields").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("German", overview.getValue("decks").jsonArray.single().jsonObject.str("name"))
        assertEquals(2, fixture.snapshot().collection.withLocalContent(fixture.store.loadLocalContent()).cards.size)
    }
}

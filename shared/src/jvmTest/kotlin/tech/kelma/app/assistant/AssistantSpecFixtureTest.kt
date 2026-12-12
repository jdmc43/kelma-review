package tech.kelma.app.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The spec document is a cross-repository contract: Kelma's server checks in the same bytes and uses its
 * prompt and tool list for kelma.tech requests. Regenerate with KELMA_WRITE_ASSISTANT_SPEC=1 and copy the
 * file to anki_ai_fastify `services/review-assistant-spec.v2.json` (the server keeps v1 for older apps).
 */
class AssistantSpecFixtureTest {
    private val fixture = File("../docs/assistant/review-assistant-spec.v2.json")
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    @Test
    fun specDocumentMatchesTheCheckedInFixture() {
        val text = pretty.encodeToString(JsonObject.serializer(), AssistantSpec.document()) + "\n"
        if (System.getenv("KELMA_WRITE_ASSISTANT_SPEC") == "1") fixture.writeText(text)
        assertEquals(fixture.readText(), text, "Regenerate the fixture and update the server copy")
        println("review-assistant-spec.v2.json sha256 " + sha256(text))
    }

    @Test
    fun everyToolHasAUniqueNameAndAStrictObjectSchema() {
        assertEquals(AssistantTools.size, AssistantSpec.toolNames.size)
        assertEquals(ReadToolLabels.keys + changeToolNames() + mediaToolNames(), AssistantSpec.toolNames)
        val document = AssistantSpec.document().toString()
        assertTrue("\"additionalProperties\":false" in document)
        assertTrue(AssistantSpec.systemPrompt("2026-12-01").endsWith("Today is 2026-12-01."))
    }

    private fun changeToolNames() = setOf(
        AssistantToolNames.CreateNotes, AssistantToolNames.EditNotes, AssistantToolNames.TagNotes,
        AssistantToolNames.EditNoteType, AssistantToolNames.SetFormattingRules, AssistantToolNames.MoveCards, AssistantToolNames.RenameDeck,
        AssistantToolNames.SetDeckOptions, AssistantToolNames.ChangeCards, AssistantToolNames.LinkCards,
        AssistantToolNames.OpenInApp,
    )

    @Test
    fun providersOfferOnlyTheMediaToolsTheyCanRun() {
        val names = { media: Set<AssistantMediaKind> -> assistantTools(media).mapNotNull(::assistantToolName).toSet() }
        assertEquals(ReadToolLabels.keys + changeToolNames(), names(emptySet()))
        assertEquals(names(emptySet()) + AssistantToolNames.GenerateImage, names(setOf(AssistantMediaKind.Image)))
        assertEquals(AssistantSpec.toolNames, names(AssistantMediaKind.entries.toSet()))
    }

    private fun mediaToolNames() = setOf(AssistantToolNames.GenerateImage, AssistantToolNames.GenerateSpeech)

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

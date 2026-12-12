package tech.kelma.app.assistant

import tech.kelma.app.NoteContent
import tech.kelma.app.CollectionAccess
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.put
import tech.kelma.app.NewNoteDraft
import tech.kelma.app.SyncPushResult
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A media provider that returns fixed bytes and records what it was asked for. */
internal class FakeMedia(
    override val capabilities: Set<AssistantMediaKind> = AssistantMediaKind.entries.toSet(),
    private val failure: AssistantModelException? = null,
    private val imageBytes: ByteArray = Png,
) : AssistantMediaClient {
    val requests = mutableListOf<String>()

    /** The name a picture from this fake is staged under. */
    fun lastStagedName(): String = GeneratedMedia(AssistantMediaKind.Image, "image/png", imageBytes, "").staged().filename

    override suspend fun image(prompt: String, aspect: AssistantImageAspect): GeneratedMedia {
        requests += "image:$prompt:${aspect.wire}"
        failure?.let { throw it }
        return GeneratedMedia(AssistantMediaKind.Image, "image/png", imageBytes, "fake/image", costUsd = 0.04)
    }

    override suspend fun speech(text: String, language: String, voice: String?): GeneratedMedia {
        requests += "speech:$text:$language"
        failure?.let { throw it }
        return GeneratedMedia(AssistantMediaKind.Speech, "audio/mpeg", Mp3, "fake/voice", attribution = "Hund.ogg · CC BY-SA 4.0")
    }

    companion object {
        val Png = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 1, 2, 3)
        val Mp3 = byteArrayOf(73, 68, 51, 4, 0, 0, 9, 9)
    }
}

class AssistantMediaTest {
    private fun pictureCall(placement: String? = null) = args {
        put("note_id", "note-hund")
        put("field", "meaning")
        put("prompt", "A friendly dog, simple illustration")
        if (placement != null) put("placement", placement)
    }

    @Test
    fun aPictureIsStagedInTheProposalAndNothingIsWrittenUntilApply() = runBlocking {
        val fixture = AssistantFixture()
        val media = FakeMedia()
        val outcome = AssistantToolExecutor(fixture.collection, { media }) { "p1" }.run(AssistantToolNames.GenerateImage, pictureCall())

        val proposal = outcome.proposal ?: error(outcome.result)
        val change = assertIs<AssistantChange.AddMedia>(proposal.change)
        val staged = change.media
        assertTrue(staged.filename.matches(Regex("kelma-picture-[0-9a-f]{12}\\.png")), staged.filename)
        assertEquals("dog<br><img src=\"${staged.filename}\">", change.after.fields[1])
        assertEquals("Add a picture to Meaning of “Hund”", proposal.preview.title)
        val preview = proposal.preview.cards.single()
        assertTrue(preview.answerSide, "the picture is on the answer side")
        assertTrue(preview.after.backImages.single().bytes.contentEquals(FakeMedia.Png), "the preview shows the staged picture")
        assertTrue(preview.before?.backImages.orEmpty().isEmpty())
        assertEquals(listOf("image:A friendly dog, simple illustration:square"), media.requests)
        assertEquals(0.04, outcome.costUsd)
        assertTrue("\"file\":\"${staged.filename}\"" in outcome.result)
        assertTrue(fixture.store.loadLocalContent().media.isEmpty(), "no file before Apply")
        assertNull(fixture.store.loadDownloadedMedia(staged.filename))
        assertEquals("dog", fixture.snapshot().collection.notes.getValue("note-hund").fields[1])

        val inverse = fixture.collection.apply(change)
        assertTrue(fixture.store.loadLocalContent().media.getValue(staged.filename).bytes.contentEquals(FakeMedia.Png))
        assertEquals(change.after.fields[1], fixture.snapshot().collection.notes.getValue("note-hund").fields[1])

        fixture.collection.apply(inverse ?: error("no inverse"))
        assertEquals("dog", fixture.snapshot().collection.notes.getValue("note-hund").fields[1], "Undo restores the field")
        assertTrue(fixture.store.loadLocalContent().media.isEmpty(), "and withdraws the picture it added")
    }

    private suspend fun appliedPicture(
        fixture: AssistantFixture,
        collection: CollectionAccess = fixture.collection,
    ): Pair<String, AssistantChange> {
        val outcome = AssistantToolExecutor(fixture.collection, { FakeMedia() }) { "p1" }.run(AssistantToolNames.GenerateImage, pictureCall())
        val change = assertIs<AssistantChange.AddMedia>(outcome.proposal?.change)
        return change.media.filename to (collection.apply(change) ?: error("no inverse"))
    }

    @Test
    fun undoWithdrawsTheAddedPictureBeforeItUploads() = runBlocking {
        val fixture = AssistantFixture()
        val (file, undo) = appliedPicture(fixture)
        assertEquals(listOf(file), fixture.store.prepareSyncUpload().media.map { it.filename }, "Apply queues the upload")

        fixture.collection.apply(undo)

        assertTrue(fixture.store.prepareSyncUpload().media.isEmpty(), "nothing left to upload")
        assertTrue(fixture.store.loadLocalContent().media.isEmpty())
    }

    @Test
    fun undoKeepsAFileTheCollectionAlreadyHad() = runBlocking {
        val fixture = AssistantFixture()
        val staged = FakeMedia().lastStagedName()
        fixture.store.saveMediaAttachment(staged, "image/png", FakeMedia.Png)
        val (file, undo) = appliedPicture(fixture)
        assertEquals(staged, file)

        fixture.collection.apply(undo)

        assertEquals(setOf(staged), fixture.store.loadLocalContent().media.keys)
    }

    @Test
    fun undoKeepsAFileAnotherNoteUses() = runBlocking {
        val fixture = AssistantFixture()
        val (file, undo) = appliedPicture(fixture)
        val vocab = fixture.snapshot().collection.notetypes.values.first { it.name == "Vocab" }.notetypeId
        fixture.collection.addNotes(listOf(NewNoteDraft(vocab, "German", listOf("Katze", "<img src=\"$file\">", ""), emptyList())))

        fixture.collection.apply(undo)

        assertEquals("dog", fixture.snapshot().collection.notes.getValue("note-hund").fields[1])
        assertEquals(setOf(file), fixture.store.loadLocalContent().media.keys, "the other note still shows it")
    }

    @Test
    fun undoAfterTheUploadLeavesTheFile() = runBlocking {
        val fixture = AssistantFixture()
        val (file, undo) = appliedPicture(fixture)
        fixture.store.applySyncPushResult(SyncPushResult(uploadedMediaFilenames = setOf(file)))

        fixture.collection.apply(undo)

        assertEquals("dog", fixture.snapshot().collection.notes.getValue("note-hund").fields[1])
        assertEquals("uploaded", fixture.store.loadLocalContent().media.getValue(file).uploadState, "already on the server")
    }

    @Test
    fun aFailedApplyLeavesNoFileBehind() = runBlocking {
        val fixture = AssistantFixture()
        val failing = object : CollectionAccess by fixture.collection {
            override suspend fun updateNotes(updates: List<NoteContent>) = throw IllegalStateException("The note was deleted")
        }

        assertFailsWith<IllegalStateException> { appliedPicture(fixture, failing) }

        assertTrue(fixture.store.prepareSyncUpload().media.isEmpty())
        assertTrue(fixture.store.loadLocalContent().media.isEmpty())
        assertEquals("dog", fixture.snapshot().collection.notes.getValue("note-hund").fields[1])
    }

    @Test
    fun applyPointsTheFieldAtTheSavedNameWhenTheNameHoldsOtherBytes() = runBlocking {
        val fixture = AssistantFixture()
        val outcome = AssistantToolExecutor(fixture.collection, { FakeMedia() }) { "p1" }.run(AssistantToolNames.GenerateImage, pictureCall("replace"))
        val change = assertIs<AssistantChange.AddMedia>(outcome.proposal?.change)
        fixture.store.saveMediaAttachment(change.media.filename, "image/png", byteArrayOf(9, 9, 9))

        fixture.collection.apply(change)

        val field = fixture.snapshot().collection.notes.getValue("note-hund").fields[1]
        val saved = Regex("<img src=\"([^\"]+)\">").matchEntire(field)?.groupValues?.get(1) ?: error(field)
        assertNotEquals(change.media.filename, saved, "the clash was renamed")
        assertTrue(fixture.store.loadLocalContent().media.getValue(saved).bytes.contentEquals(FakeMedia.Png))
    }

    @Test
    fun speechIsAPlayableSoundInTheFieldThatHoldsTheWord() = runBlocking {
        val fixture = AssistantFixture()
        val media = FakeMedia()
        val outcome = AssistantToolExecutor(fixture.collection, { media }) { "p1" }.run(
            AssistantToolNames.GenerateSpeech,
            args {
                put("note_id", "note-hund")
                put("field", "Word")
                put("text", "<b>der Hund</b>")
                put("language", "de")
                put("placement", "prepend")
            },
        )
        val change = assertIs<AssistantChange.AddMedia>(outcome.proposal?.change)
        assertEquals("[sound:${change.media.filename}] Hund", change.after.fields[0])
        assertTrue(change.media.filename.endsWith(".mp3"))
        assertEquals(listOf("speech:der Hund:de"), media.requests, "markup is not spoken")
        assertTrue(outcome.proposal?.preview?.details.orEmpty().any { it == "Source: Hund.ogg · CC BY-SA 4.0" })
        assertTrue(outcome.proposal?.preview?.cards?.single()?.answerSide == false, "the word is on the question side")
    }

    @Test
    fun aDiscardedMediaProposalLeavesNoFileAndNoUpload() = runBlocking {
        val fixture = AssistantFixture()
        val model = ScriptedModel(listOf(toolTurn(AssistantToolNames.GenerateImage to pictureCall()), textTurn("Review it.")))
        val session = AssistantSession({ model }, fixture.collection, media = { FakeMedia() })

        session.send("add a picture")
        val proposal = session.state.value.proposals.values.single()
        session.discard(proposal.id)

        assertEquals(AssistantProposal.Status.Discarded, session.state.value.proposals.getValue(proposal.id).status)
        assertTrue(fixture.store.loadLocalContent().media.isEmpty())
        assertTrue(fixture.store.loadLocalContent().notes.isEmpty() && fixture.store.loadLocalContent().overrides.isEmpty())
        assertEquals(0.04, session.state.value.usage?.cost, "the picture's cost is counted in the chat's usage")
    }

    @Test
    fun toolsTheProviderCannotRunComeBackAsErrors() = runBlocking {
        val fixture = AssistantFixture()
        val outcome = AssistantToolExecutor(fixture.collection, { FakeMedia(setOf(AssistantMediaKind.Image)) }) { "p1" }.run(
            AssistantToolNames.GenerateSpeech,
            args { put("note_id", "note-hund"); put("field", "Word"); put("text", "Hund"); put("language", "de") },
        )
        assertNull(outcome.proposal)
        assertTrue("cannot generate speech" in outcome.result, outcome.result)
    }

    @Test
    fun retryWaitsOutARateLimitThenAsksTheAssistantAgain() = runBlocking {
        val fixture = AssistantFixture()
        var now = 1_000_000L
        val limited = AssistantModelException(AssistantModelException.Kind.Busy, "Try again in 2 min.", retryAfterMillis = 120_000L)
        var media: AssistantMediaClient = FakeMedia(failure = limited)
        val model = ScriptedModel(
            listOf(
                toolTurn(AssistantToolNames.GenerateImage to pictureCall()),
                textTurn("Too many pictures right now."),
                toolTurn(AssistantToolNames.GenerateImage to pictureCall()),
                textTurn("Here it is."),
            ),
        )
        val session = AssistantSession({ model }, fixture.collection, media = { media }, now = { now })

        session.send("add a picture")
        val error = session.state.value.error
        assertEquals(AssistantModelException.Kind.Busy, error?.kind)
        assertEquals(now + 120_000L, error?.retryAtMillis)
        assertTrue(error?.inTool == true)

        now += 60_000L
        session.retry()
        assertEquals(2, model.requests.size, "no retry before Retry-After")

        now += 60_000L
        media = FakeMedia()
        session.retry()
        assertEquals(RetryRequest, model.requests[2].last { it.role == "user" }.content)
        assertEquals(AssistantProposal.Status.Pending, session.state.value.proposals.values.single().status)
        assertNull(session.state.value.error)
    }

    @Test
    fun aProviderFailureReachesTheModelAndTheLearnerWithItsFix() = runBlocking {
        val fixture = AssistantFixture()
        val failure = AssistantModelException(AssistantModelException.Kind.PlanRequired, "Pictures need a paid plan.")
        val model = ScriptedModel(listOf(toolTurn(AssistantToolNames.GenerateImage to pictureCall()), textTurn("I couldn't make it.")))
        val session = AssistantSession({ model }, fixture.collection, media = { FakeMedia(failure = failure) })

        session.send("add a picture")

        assertTrue("Pictures need a paid plan." in model.requests.last().last().content.orEmpty())
        assertEquals(AssistantModelException.Kind.PlanRequired, session.state.value.error?.kind)
        assertEquals("I couldn't make it.", (session.state.value.entries.last() as AssistantEntry.Reply).text)
        assertTrue(session.state.value.proposals.isEmpty())
    }
}

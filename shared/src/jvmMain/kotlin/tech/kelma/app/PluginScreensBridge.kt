package tech.kelma.app

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import tech.kelma.plugin.KelmaNewNote
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind
import tech.kelma.plugin.KelmaReviewerState
import tech.kelma.plugin.KelmaScreens
import tech.kelma.plugin.KelmaSettings
import java.io.File

/**
 * [KelmaScreens] (capability `Screens`): places the app opens as its own buttons do, and requests the screens showing
 * carry out with their own controls. What shows is what the screens last told [PluginUi] (PluginScreens.kt).
 */
internal class PluginScreensBridge(
    private val ui: PluginUi?,
    private val collection: CollectionAccess?,
    private val capabilities: Set<PluginCapability>,
) : KelmaScreens {
    override fun browse(query: String) = screens { it.open(AppPlace.Browse(query)) }

    override fun add(note: KelmaNewNote) = screens {
        it.open(AppPlace.Add(deck = note.deck, notetypeId = note.noteTypeId, fields = note.fields, tags = note.tags))
    }

    override fun current(): String = screens { it.shown.value.screen }

    override fun browseSelection(): Long? = screens { it.shown.value.browseSelection.firstOrNull() }

    override fun browseSelectedCards(): List<Long> = screens { it.shown.value.browseSelection }

    override fun selectInBrowse(cardId: Long): Boolean = selectInBrowse(listOf(cardId))

    override fun selectInBrowse(cardIds: List<Long>): Boolean = screens { ui ->
        showing(ui, "browse").also { if (it) ui.browseSelectRequest.value = cardIds }
    }

    override fun sortBrowse(column: String, ascending: Boolean): Boolean = screens { ui ->
        val field = BrowseColumnNames[column.lowercase()] ?: return@screens false
        showing(ui, "browse").also { if (it) ui.browseSortRequest.value = BrowseSorting(field, ascending) }
    }

    override fun fillAdd(note: KelmaNewNote, append: Boolean): Boolean = screens { ui ->
        val prefill = AddPrefill(note.deck, note.noteTypeId, note.fields, note.tags, newNote = false, append = append)
        showing(ui, "add").also { if (it) ui.request(PluginRequest.FillAdd(prefill)) }
    }

    override fun addDraft(): KelmaNewNote? = screens { ui ->
        ui.shown.value.addDraft?.let { KelmaNewNote(it.deck, it.notetypeId, it.fields, it.tags) }
    }

    override fun editNote(guid: String) = screens { ui ->
        val card = open().snapshot().collection.cards.values.filter { it.noteGuid == guid }.minByOrNull(SyncCard::ord)
            ?: throw KelmaPluginException(Kind.NotFound, "There's no note $guid")
        ui.open(AppPlace.Browse("cid:${card.cardId}"))
        ui.browseSelectRequest.value = listOf(card.cardId)
    }

    override fun deckList() = screens { it.request(PluginRequest.OpenDeck(null)) }

    override fun deckOverview(deck: String): Boolean = goTo(deck, study = false)

    override fun study(deck: String): Boolean = goTo(deck, study = true)

    private fun goTo(deck: String, study: Boolean): Boolean = screens { ui ->
        val name = open().snapshot().deckNames().firstOrNull { it.equals(deck, ignoreCase = true) }
        name?.let { ui.request(PluginRequest.OpenDeck(it, study)) } != null
    }

    override fun reviewer(): KelmaReviewerState? = screens { ui ->
        ui.shown.value.reviewer?.let { KelmaReviewerState(it.deck, it.cardId, it.answerShown, it.canUndo) }
    }

    override fun showQuestion(): Boolean =
        inReviewer(PluginRequest.Reviewer.ShowQuestion, done = { it?.answerShown != true }) { it.cardId != null }

    override fun showAnswer(): Boolean =
        inReviewer(PluginRequest.Reviewer.ShowAnswer, done = { it?.answerShown != false }) { it.cardId != null }

    override fun answer(answer: Int): Boolean {
        val rating = Rating.entries.getOrNull(answer - 1)
            ?: throw KelmaPluginException(Kind.Invalid, "An answer is 1 (Forgot), 2 (Slow), 3 (Normal) or 4 (Quick)")
        return inReviewer(PluginRequest.Reviewer.Answer(rating), done = { it?.answerShown != true }) {
            it.cardId != null && it.answerShown
        }
    }

    override fun restartTimer(): Boolean = inReviewer(PluginRequest.Reviewer.RestartTimer) { it.cardId != null }

    override fun replayAudio(): Boolean = inReviewer(PluginRequest.Reviewer.ReplayAudio) { it.cardId != null }

    override fun undo(): Boolean = inReviewer(PluginRequest.Reviewer.Undo) { it.canUndo }

    /**
     * Asks the reviewer to carry out [request] when it shows and [can] do it, then waits briefly until it shows it
     * [done], so the plugin's next call sees the card as it now is.
     */
    private fun inReviewer(
        request: PluginRequest.Reviewer,
        done: (PluginReviewerView?) -> Boolean = { true },
        can: (PluginReviewerView) -> Boolean,
    ): Boolean = screens { ui ->
        val reviewer = ui.shown.value.reviewer
        if (reviewer == null || !can(reviewer)) return@screens false
        ui.request(request)
        withTimeoutOrNull(ReviewerSettleMillis) { ui.shown.first { done(it.reviewer) } }
        true
    }

    override fun importFile(path: String?) = screens { ui ->
        if (path == null) {
            ui.open(AppPlace.Import)
        } else {
            val file = File(path)
            if (!file.isFile) throw KelmaPluginException(Kind.NotFound, "There's no file at $path")
            ui.request(PluginRequest.Import(InterchangeDocument(file.name, file.readBytes())))
        }
    }

    override fun quit() = screens { it.request(PluginRequest.Quit) }

    private fun showing(ui: PluginUi, screen: String): Boolean = ui.shown.value.screen == screen

    private fun <T> screens(block: suspend (PluginUi) -> T): T = pluginCall(capabilities, PluginCapability.Screens) {
        block(ui ?: throw KelmaPluginException(Kind.Unavailable, "Kelma's screens aren't available"))
    }

    private fun open(): CollectionAccess =
        collection ?: throw KelmaPluginException(Kind.Unavailable, "No collection is open")
}

/** Browse's columns by the names plugins sort with. */
private val BrowseColumnNames = mapOf(
    "question" to BrowseSort.Question,
    "answer" to BrowseSort.Answer,
    "deck" to BrowseSort.Deck,
    "stage" to BrowseSort.State,
    "due" to BrowseSort.Due,
    "added" to BrowseSort.Created,
    "tags" to BrowseSort.Tags,
)

/** How long the reviewer gets to show what a plugin asked for before the call returns anyway. */
private const val ReviewerSettleMillis = 2_000L

/** Asks the learner in Kelma's dialog and waits (capability `Screens`, the plugin's own thread). */
internal fun askLearner(
    services: PluginRuntimeServices,
    capabilities: Set<PluginCapability>,
    title: String,
    message: String,
    choices: List<String>,
): String? = pluginCall(capabilities, PluginCapability.Screens) {
    require(title.isNotBlank() && title.length <= 120) { "A question needs a title of up to 120 characters" }
    require(message.length <= 2_000) { "A question's message can be at most 2,000 characters" }
    require(choices.size in 1..4 && choices.all { it.isNotBlank() && it.length <= 40 }) {
        "A question needs one to four choices of up to 40 characters"
    }
    val ui = services.ui ?: throw KelmaPluginException(Kind.Unavailable, "Kelma can't ask questions here")
    ui.ask(PluginQuestion(services.pluginName, title, message, choices))
}

/** [KelmaSettings] over the plugin's own rows in plugin_settings, as JSON-compatible values. */
internal class PluginSettingsBridge(private val store: PluginSettingsStore) : KelmaSettings {
    override fun get(key: String): Any? = store.get(key)?.toJavaValue()

    override fun put(key: String, value: Any?) {
        require(key.isNotBlank() && key.length <= 200) { "A setting's key must be 1 to 200 characters" }
        store.put(key, value.toBoundaryElement())
    }

    override fun remove(key: String) = store.remove(key)

    override fun keys(): Set<String> = store.keys()
}

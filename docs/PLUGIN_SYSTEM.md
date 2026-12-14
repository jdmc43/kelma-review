# Plugin system

## Principle

Plugins are trusted third-party code. Installing one is equivalent to installing software: a plugin
runs inside Kelma Review with the same access to files and network as the app itself. Kelma provides
capability declarations, safe mode, enable/disable, per-plugin failure attribution, and logs, but no
sandbox. Plugin Manager says so before every install.

Plugins are **desktop JARs**. Kelma Review for desktop loads them; the Android and iOS apps have no
plugins. (Earlier versions embedded a Lua 5.4 runtime on every platform; it was removed. A Lua plugin
installed before stays listed, marked as no longer running, until the learner uninstalls it.)

## Package

A plugin is an ordinary `.jar` with a `kelma-plugin.json` manifest at its root:

```json
{
  "id": "org.example.hello",
  "name": "Hello",
  "version": "1.0.0",
  "apiVersion": 1,
  "runtime": "jvm",
  "entrypoint": "org.example.hello.HelloPlugin",
  "capabilities": ["Commands", "Events", "Ui"],
  "dependencies": []
}
```

- `id`: reverse-domain, lower case. Command and renderer ids must start with `<id>.`.
- `version` and dependency `minimumVersion`: semantic `major.minor.patch`.
- `runtime` must be `jvm`; `entrypoint` names a public class implementing
  `tech.kelma.plugin.KelmaPlugin` with a public no-argument constructor, and the JAR must contain it.
- JARs are limited to 16 MiB (64 MiB expanded, 20,000 entries).

Install from **Options → Plugins → Install plugin (.jar)**. Kelma previews the manifest's
capabilities before installing and stores the JAR in its application database.

## API (`tech.kelma.plugin`, API generation 1)

```kotlin
interface KelmaPlugin {
    fun start(context: KelmaPluginContext)
    fun stop() {}
}

interface KelmaPluginContext {
    val pluginId: String
    fun registerCommand(id: String, title: String, handler: KelmaCommandHandler) // Commands
    fun subscribe(event: String, handler: KelmaEventHandler)                     // Events
    fun registerRenderer(id: String, renderer: KelmaCardRenderer)                // Ui
    fun log(level: String, message: String)  // debug, info, warn, error
    val collection: KelmaCollection          // NotesRead to read, NotesWrite to change
    val screens: KelmaScreens                // Screens
    val settings: KelmaSettings              // no capability
    fun ask(title: String, message: String, choices: List<String>): String?     // Screens
}

fun interface KelmaCommandHandler { fun invoke(arguments: Map<String, Any?>): Any? }
fun interface KelmaEventHandler { fun onEvent(name: String, attributes: Map<String, Any?>) }
fun interface KelmaCardRenderer { fun render(card: KelmaCard): KelmaCard }
data class KelmaCard(val html: String, val css: String)
```

Plugins register everything in `start()`; registering requires the matching capability in the
manifest. Values crossing the boundary are JSON-compatible (`null`, `Boolean`, `Number`, `String`,
`List`, `Map<String, *>`); anything else fails the call, attributed to the plugin. Compile against the
Kelma Review desktop JAR as `compileOnly` (the API classes come from the app at run time). Java and
Kotlin plugins both work; see `examples/hello-plugin`.

- **Commands** appear in Cmd/Ctrl+K and Plugin Manager. Every command receives
  `arguments["kelma_context"]` with the current `screen` and, when a deck is open, `deck_name`
  (no note content). Screen values: `sign-in`, `deck-overview`, `review`, `decks`, `add`,
  `browse`, `options`, `plugins`, `stats`, `sync`.
- **Events**: `app.started`, and content-free `review.completed` (with `rating`).
- **Renderers** are pure HTML/CSS transforms of a card side's complete question or answer.
  Learners assign them by deck or note type in Plugin Manager; the nearest assigned deck or parent
  deck wins. Kelma validates 2 MiB HTML and 512 KiB CSS limits, caches results for the active queue,
  and falls back to the unmodified card on failure. WebViews, media, CSP, and navigation stay Kelma's.

## The collection, screens, questions and settings

`context.collection` is the learner's collection as Kelma Review shows it. It is the same way in that the
assistant uses (`CollectionAccess`), so every change goes through the app's own paths: it syncs, shows at once, and
follows the app's rules.

- **Reading (`NotesRead`):**
  - `searchNotes(query)` and `searchCards(query)` take Browse's search and return what Browse finds, in its order.
  - `notes(guids)` gives fields by name and tags; `cards(ids)` gives deck, template, phase, suspended, buried,
    flag, due time, interval, FSRS stability and difficulty, reviews and lapses.
  - Also `decks()`, `noteTypes()` (fields, templates, CSS, cloze), `mediaNames()` and `readMedia(name)`.
  - `exportPackage(deck or null, withScheduling, withMedia)` gives an Anki package as Export writes it.
  - `render(cardId)` gives the question and answer as the reviewer shows them (the answer without the question
    above it), with the note type's CSS. `nextReviews(cardId)` gives what each answer would do now, as the answer
    buttons show it.
  - `reviews(cardIds)` and `reviewsSince(millis)` give the answers in a card's history: when, which answer, how
    long it took, and the intervals once KelmaSync knows them.
  - `reviewedToday()` and `reviewedByDay()` count answers by the learner's study day; `studyDay()` gives today's
    date and when it began and the next begins (the learner's day-start hour).
  - `deckCounts(decks)` gives today's new, learning and review counts as the deck list shows them, and each deck's
    own number of cards. `queue(deck)` gives today's cards in the order the reviewer shows them.
  - `deckOptions(deck)` gives the options a deck is studied with; `presets()` gives each preset with its options
    and decks. `decks()` names each deck's preset.
- **Words (`NotesRead` to read, `NotesWrite` to change):** `wordLanguages()` lists the languages the learner has
  words in (lexicon codes); `words(language)` gives them as Words keeps them: marks, links to notes, form
  corrections, the learner's own words, meanings, and the linked notes' cards as this device schedules them;
  `wordOperations(operations)` records KelmaSync's word operations (mark, link, corrections, own words, meanings),
  shown at once and sent at the next sync, and refuses one KelmaSync would refuse, saying why.
- **Changing (`NotesWrite`):**
  - `addNotes` (all checked before any is added; missing decks are made), `updateNote` (only the fields named),
    `deleteNotes`, `addTags` and `removeTags` (ignoring case), `moveCards`, `setSuspended`.
  - `createDeck`, `deleteDeck`, `renameDeck` (with its subdecks, as the deck's gear does); `createNoteType`, made
    as the Note types screen makes one, and `deleteNoteType` (one no note uses; not Kelma's built-in ones);
    `storeMedia`, which returns the name the file was saved under.
  - `importFile(filename, bytes)` imports as Import does (Anki packages, Kelma's JSON, text); `deleteMedia(name)`
    deletes a file this device added that hasn't synced and no note uses (KelmaSync keeps synced media).
  - `editNoteType(id, edits)` changes a note type with its editor's operations: rename it, set its CSS or a card
    template, add or delete card templates, and add, rename, move or delete fields. Notes' contents move with their
    fields; a renamed field is renamed in the templates. A new template makes its cards; a deleted one's cards go.
    The edits save together, or not at all when one breaks the editor's rules.
  - `saveDeckOptions(deck, options)` saves as the Options screen does: into the deck's preset, or its own options.
    `createPreset`, `clonePreset` (with every option, including those plugins don't see), `updatePreset`,
    `renamePreset`, `deletePreset` (its decks keep its options) and `assignPreset(deck, id or null)`. Options
    plugins don't see, such as FSRS parameters and card order, stay as they are.
  - `answer(cardId, answer, takenMillis)` records an answer as the reviewer does; `reset` (Reset Card),
    `setDueDate(ids, daysFromToday)` (Set Due Date, counted from today's study day), `setFlag` and `setBuried`.
  - `undo()` takes back the newest of the plugin's own changes (notes, tags, moves, flags, suspending, burying,
    deck renames and options, note type edits that don't move fields; `PluginUndo.kt`, with the assistant's
    inverses) and answers given since the plugin started. Deletions, imports, presets, resets and due dates can't
    be undone, and end what Undo reaches. It returns what it undid ("Edit note", "Answer"), or null.
- **Screens (`Screens`):** each call does what the app's own buttons and keys do, and returns at once.
  - `browse(query)`; `add(note)`, which fills in the Add screen for the learner to check and add; `deckList()`,
    `deckOverview(deck)`, `study(deck)`; `editNote(guid)` (Browse, with the note's first card selected);
    `importFile(path or null)` (the import dialog for that file, or the file chooser); `quit()`.
  - `current()` names the screen showing, as plugin commands do. While Browse shows, `browseSelection()` (the card
    it shows), `browseSelectedCards()` (every card selected with ⌘/Ctrl- or Shift-click, the shown one first),
    `selectInBrowse(cardId or cardIds)` and `sortBrowse(column, ascending)`; while the Add screen shows,
    `addDraft()` gives its note as it stands, and `fillAdd(note, append)` replaces (or adds to) the fields and tags
    given and keeps the rest.
  - While the reviewer shows, `reviewer()` gives its deck, card and side, and `showQuestion()`, `showAnswer()`,
    `answer(1–4)` (once the answer shows), `restartTimer()`, `replayAudio()` and `undo()` (which asks first when
    the learner chose so) work its own controls. Each returns false when the reviewer can't do it now.
  - The screens tell plugins what they show through `PluginUi` (`PluginScreens.kt`): Browse, the reviewer and
    `PluginUiHost` each publish their part while they show, and carry out requests with their own actions.
- **Accounts (`Accounts`):** `accounts.list()` and `active()` as the account menu lists them; `switchTo(account)`
  opens another, which stops the plugin (each account has its own collection and plugins); `sync()` syncs as Sync
  does and returns once it's done.
- **Questions (`Screens`):** `ask(title, message, choices)` shows a dialog naming the plugin. It returns the choice
  (one to four), or null when dismissed or unanswered after five minutes.
- **Settings:** `settings` is the plugin's own store of JSON-compatible values, deleted when it is uninstalled.

Kelma identifies a note by its guid and a deck by its name; cards and note types have numeric ids. Results are
snapshots. Calls block until done: make them from the plugin's own threads, or from a command or event handler
(Kelma runs those off its UI thread). A call on Kelma's UI thread fails. Failures are `KelmaPluginException` with a
`kind`: `NotFound`, `Invalid`, `NotAllowed` (the manifest lacks the capability) or `Unavailable`.

## Capabilities

The install dialog lists what each capability lets the plugin do:

| Capability | The learner reads |
|---|---|
| `Commands` | Add commands to the command palette (Cmd/Ctrl+K) |
| `Events` | Notice when you start the app and answer a card |
| `Ui` | Change how cards look |
| `NotesRead` | Read your notes, cards, decks, note types and media |
| `NotesWrite` | Add, change and delete notes, cards, decks and note types, and import files |
| `Screens` | Open Kelma's screens, work the reviewer and ask you questions |
| `Accounts` | See which Kelma accounts are on this device, switch between them and sync |
| `Network` | Use the network, or accept connections from other apps on this computer |

`Files`, `Secrets` and `Workers` are reserved for later API additions. Kelma has no sandbox: a capability is an
honest label, and a guard against mistakes.

## Runtime

Each plugin loads in a class loader of its own whose parent provides the public API. Plugins load in
dependency order (missing, too-old, and cyclic dependencies are blocked with a reason). Kelma calls
`start()` when the plugin loads (startup, install, enable, leaving safe mode) and `stop()` before
unloading it; reloading closes the class loader. A plugin that fails to start, registers without the
capability, or throws from a command, event, or renderer is marked Failed with the reason and logged;
the rest of Kelma keeps running.

## Operational requirements

- Start without plugins (safe mode).
- Attribute errors and startup time to a plugin.
- Disable a plugin without deleting its data; keep renderer assignments while it is unavailable.
- Detect dependency cycles.
- Provide logs and command inspection in Plugin Manager.

## Compatibility

The API is versioned (`apiVersion`) and evolves additively. Plugins must not depend on Kelma's
internal classes: only `tech.kelma.plugin` is public, and the rest may change in any release.
Restart-after-update is acceptable; class unloading on reload is best-effort.

## Platform limits

- Desktop (macOS, Windows, Linux): JAR plugins.
- Android and iOS: no plugins (the plugin runtime, Plugin Manager, and plugin commands are absent).

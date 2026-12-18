# Assistant

Kelma Review has an AI assistant (desktop toolbar **Assistant**; phones: the chat button on Decks; while
studying: the toolbar's **Assistant** on desktop, which toggles the panel, **⌘/Ctrl+J**, the chat button on phones,
or **More › Ask about this card**).
Learners describe what they want — "colour der nouns blue", "turn this list into cards", "the answer is wrong,
fix it", "add a picture", "add audio", "split this card", "why do I keep failing these?", "set my daily
limits" — and the assistant prepares the change instead of the learner editing HTML. It is also the app's help:
"how do I import from Anki?", "make my daily reviews lighter", "why is this card waiting?" are answered from the
help bundled with the app, and where a tool can do it, the answer comes with the change or a button to the place.

## Design

### During review

- **One conversation, two views.** `AssistantScreenModel` (draft, dialogs, the card on screen) wraps the
  controller's single `AssistantSession`; the full Assistant screen and the reviewer's panel both render it,
  so opening either shows the same chat. The panel's expand button shows the full screen *inside* the
  reviewer, so collapsing returns to the same card, side and timer.
- **Desktop:** the panel (`ReviewAssistantPanel.kt`) sits to the right of the card, never over it: the card is
  a heavyweight JavaFX WebView that hides anything drawn above it, and desktop has a single retained card
  browser, so proposal previews in the panel use the lightweight renderer. The learner can keep reviewing with
  the panel open; the answer buttons stay centred between the footer's side buttons and shrink instead of
  overlapping. Entry points: the toolbar's **Assistant** item, which in the reviewer toggles the panel and is
  lit while it is open (its tooltip names the shortcut; the footer has no second button), **⌘/Ctrl+J**
  (toggles; free in the reviewer and in Anki's reviewer) and More › Ask about this card. **Esc** in the panel closes it and gives the keyboard back to the card; while the panel has the
  keyboard, typing never answers or edits the card.
- **Phones:** the header's chat button opens the panel in the card's area (like the note editor), with a
  strip naming the card; closing returns to the same side of the card.
- **The card follows the review.** The reviewer publishes the card on screen; the composer shows a chip
  "This card · <front>" that is attached to every message (ids, note type and the note's fields by name, so
  "fix the answer" needs no lookup; while the learner stays on the card only its ids are repeated). × removes
  it for this card; the next card attaches itself again.
- **Answer time excludes the assistant.** `ReviewAnswerClock` pauses the card's time while the learner is with
  the assistant (phones: panel open; desktop: the panel has the keyboard, or the full screen is open) and the
  answer timer stands still.
- **Applied changes show at once.** Apply and Undo write through the normal outboxes and republish local
  content; the open deck keeps its last projection while the change is re-projected
  (`rememberBaseDeckProjection`), so the reviewer refreshes the current card in place (the same path as the
  reviewer's Edit) instead of reloading the queue.

### Model menu, thinking, usage and saved chats

- **Model menu in the chat header** (`AssistantModelBar`, `AssistantModelPicker.kt`), in the review panel and the
  full screen, the same control for every provider, remembered per provider (`AssistantDeviceSettings.kelmaModel`,
  `openRouterModel`, `customModel`, with their reasoning efforts). Changing model mid-chat continues the same
  conversation (each request asks `AssistantController.currentClient()` afresh).
  - *Kelma account:* the models the account may use, from `GET {kelma}/user/assistant/review/models` (built from the
    kelma.tech assistant's catalogue and AI settings, no second list): name, maker, what it is good for, price tier
    ($ to $$$), whether the plan covers it ("needs a Basic or Pro plan"; personal keys always), who pays (Included
    Usage or the learner's key) and the default. **Automatic** (blank) is the account's kelma.tech choice; a chosen
    model's id (`<credential>::<model>`) and effort go with each chat request, and the server validates and bills
    that model. A server without the menu (404) offers only Automatic.
  - *OpenRouter:* the public tool-capable list (`GET /models?supported_parameters=tools`), searchable, moved here
    from the settings; its reasoning metadata is kept with the choice.
  - *Custom endpoint:* the configured model name, editable.
  - *Thinking effort:* for a model that reasons, chips "Default (minimal) · High · Medium · Low · …". Kelma sends only
    an explicit choice (the server otherwise uses the model's default); OpenRouter is sent the choice or, when the
    catalogue names one, the model's own default effort, so providers such as Gemini share their thoughts
    (`requestedEffort`). Models without reasoning are never asked to reason.
- **Thinking above each reply** (`AssistantEntry.Work`, `AssistantWorkView.kt`). Each answer's work is one entry: the
  model's thoughts and its tool steps ("Searching notes…" while it runs, then "Searched notes: “Hund” — 2 notes",
  "Prepared: Edit 1 note"). It is open and live while the turn runs and folds to "Thought for 6 s · 2 steps" (or
  "Worked for …" without thoughts) when done; the learner can open or fold it. Replies stream into the transcript.
  - *Kelma:* `POST /user/assistant/review/chat/stream` (Server-Sent Events: `reasoning`, `content`, `tool` when a
    tool call starts, then `done` with the JSON route's body, or `error` with its status); a server without the
    route (404) is asked through `POST /user/assistant/review/chat`, whose reply also carries `message.reasoning`.
  - *OpenRouter:* `stream: true` with `reasoning: {effort}` (`CompletionStream` rebuilds tool calls from chunks,
    reads `reasoning`/`reasoning_details`, and the last chunk's usage and cost).
  - *Custom endpoint:* not streamed (servers differ in streaming tool calls); thinking the reply carries
    (`reasoning`, `reasoning_content`) shows when it arrives.
- **Usage only in the ⓘ panel** (`AssistantInfoPanel.kt`): model and effort, where requests go, this chat's tokens and
  cost (per message on demand: each learner message with what answering it used, model calls and generated media),
  whether sending is allowed (with Revoke for third-party providers), and links to settings and chats. The
  transcript shows no token or cost line. Kelma's replies report `usage.cost` when the provider reports it (what
  Included Usage or the learner's key was charged).
- **Saved chats** (`AssistantChats.kt`, `AssistantChatPersistence.kt`, `AssistantHistoryPane.kt`). Chats are kept in
  the collection's database (migration 43, `assistant_chats`), so each Kelma Review account and profile has its own
  history; removing that account's data from this device removes them, and sync, upload and export never read them.
  A chat is saved when its first message is sent and after every turn, Apply, Discard and Undo, as a JSON snapshot:
  the model conversation (to continue it), the transcript (messages, thinking, steps, usage) and each proposal's
  final state with its summary and field diffs (rendered cards and generated files are not kept). The history lists
  chats newest first with title (the first message), date and model; search looks at titles, the learner's messages
  and the replies (not the notes tools read); open and continue, new chat, rename (kept when the chat is saved
  again), delete with an in-place confirmation, and delete all. A reopened chat's proposals show how they ended; one
  never applied shows as discarded and can no longer be applied (the next message tells the model). Only the newest
  applied proposal of the current session offers Undo. The review panel and the full screen share the history, and
  "Ask about this card" starts or continues the open chat as before.
- **Panes:** settings, the model menu, chats and the ⓘ panel open as a dialog on desktop (`DesktopAssistantPaneDialog`;
  the review card's native browser steps aside while one is open) and in place of the chat on phones.

### How do I…? (help that can also do it)

- **Bundled help.** [HELP.md](HELP.md) is the learner-facing help: one topic per question, short, with the steps
  per platform. `HelpTopicsFixtureTest` generates `help/HelpTopicsData.kt` from it (`KELMA_WRITE_HELP=1`), so the
  app carries the help offline and nothing is scraped. A topic names the option explanations it relies on
  (`OptionGuides` ids, so the words and recommended values are the Options screens' own; every option guide
  belongs to a topic), the places that show it and the tools that can do it. `HelpLibrary` (`help/HelpTopics.kt`)
  finds topics by id or by a question: light stemming, rarer words count more, a word in the question or its
  alternatives counts more than one in the answer; offline and deterministic. Its version is
  `1.<HELP.md sha256 prefix>`.
- **`get_help_topic`** (read tool) returns the best matching topics for the learner's device (`device: desktop` or
  `phone`; the other platform's lines are left out), each with its option explanations (`settings`), the places
  that show it as `open_in_app` arguments (`can_open`) and the tools that can do it (`assistant_can`), then the
  titles of every other topic so the model can ask for a better one. Only that leaves the device; the transcript
  shows "Read help: How do I import from Anki?". The prompt tells the model to answer questions about Kelma Review
  from it, not from memory of other apps, and then offer to do it as a proposal: the change itself when a change
  tool can make it (`set_deck_options` for "make my reviews lighter"), otherwise `open_in_app`.
- **`open_in_app`** (proposal tool) offers a button to a place (`AppPlace`): an Options section for a deck
  (`OptionsSectionId`: appearance, study-day, daily-limits, learning-steps, display-order, retention, scheduler,
  burying, prerequisites, audio-and-timer, presets), Browse with a search (the preview says how many cards
  match), Add for a deck, Note types for a note type, Stats, the sync log, the import file picker or the guided
  review (onboarding's tour of the reviewer). Decks and note types are checked against the collection. A place changes nothing in the collection: the
  proposal shows the place and an **Open** button (Choose a file…, Start) with Dismiss; Open goes there through the
  app's own actions (`AppPlaceNavigator`), shows "Opened" and keeps working; the model is told once ("The learner
  used proposal p2"). Places are plain data, so a reopened chat can still open them, and there is nothing to undo.
  On desktop the button sits in the chat (there is nothing to preview in the proposal panel).
- **The "How do I…?" list** (`AssistantPane.Help`, `AssistantHelpPane.kt`): every topic, searchable; a topic opens
  in place with its answer for this platform, **Ask the assistant** (sends the question; without a provider the
  question waits in the composer while the settings open) and buttons to the places it mentions. It works offline
  and without an AI provider. Entry points: "How do I…?" in the chat header (desktop: a text button; phones and the
  review panel: the ? icon), the empty chat's "How do I…?" questions and "All questions", and, from outside the
  assistant (Help, the guided review's last step), `rememberOpenAssistantHelp()`, which opens the review's panel
  while studying and the Assistant screen otherwise.

### Tools, providers and contract

- **Structured tools on the local collection, never scripts.** The model calls tools from
  `assistant/AssistantToolSpecs.kt`; `AssistantToolExecutor` runs them against `AssistantCollection`
  (`StoreAssistantCollection` over `PersistentCollectionStore`). The same Kotlin runs on desktop, Android
  and iOS.
- **Read tools** answer immediately: `get_collection_overview`, `search_notes` (Kelma search syntax plus an
  optional field + regex filter), `get_notes`, `get_note_type` (templates and CSS without the generated
  formatting markup, plus the formatting rules), `get_review_stats` (again-rate, lapses,
  recent answers, siblings with the same answer), `get_deck_options`, `get_help_topic` (above).
- **Change tools only propose**: `create_notes` (any note type, batches up to 500, cards generated from the
  templates/cloze numbers), `edit_notes`, `tag_notes`, `edit_note_type` (templates/CSS, checked field
  references and balanced sections; formatting rules stay applied to the new templates), `set_formatting_rules`
  (field-driven formatting: "colour der nouns blue" becomes the rule "when Gender is der, Word is blue",
  compiled into the templates and CSS, never hand-written CSS; see [CARD_RENDERING.md](CARD_RENDERING.md)),
  `move_cards`, `rename_deck`, `set_deck_options`, `change_cards`
  (suspend, unsuspend, bury, flag), `link_cards` (make cards prerequisites of other cards, or remove such
  links; the preview says which cards would wait). `create_notes` takes per note `prerequisite_of` and
  `requires` (card ids, or `new:N` for note N of the same call), so "split this card" is one proposal: the
  parts are created and linked as the card's prerequisites on Apply, and Undo unlinks and deletes them.
  `get_notes` shows each card's prerequisites, the cards it unlocks and what it waits for; searches take
  `is:waiting`. Each returns an `AssistantProposal` with a preview: field-level diffs and
  rendered cards (before/after for edits and note-type changes, rendered by the reviewer's renderer).
- **Media tools** (offered only when the provider can generate that kind; the tool list sent to the model
  follows `AssistantMediaClient.capabilities`): `generate_image {note_id, field, prompt, aspect?,
  placement?}` and `generate_speech {note_id, field, text, language, placement?}` (`append` by default,
  `prepend`, `replace`). The file is generated when the tool runs and **staged in the proposal**
  (`AssistantChange.AddMedia`, a content-derived name such as `kelma-picture-<sha256…>.png`): the preview
  shows the card before/after with the picture visible or the audio playable, opened on the side that changes.
  Nothing is written until Apply, so a discarded proposal leaves no file and no upload. Apply saves through
  `saveMediaAttachment` (which renames on a checksum clash), points the field at the saved name and edits the
  note. Undo restores the field and withdraws the file the proposal added from the media outbox, so it never
  uploads, unless the collection already had it, another note uses it, or it has already been uploaded; a
  failed Apply withdraws it the same way. Fields use the collection's conventions: `<img src="…">` (on its own line)
  and `[sound:…]`. Provider failures (credits, consent) go back to the model as a tool error and show the
  usual banner with its fix. Generated media's cost is added to the turn's usage in the ⓘ panel.
- **Apply and undo.** Applying runs the app's normal transactional, outboxed writes, so changes sync like
  manual edits. Applying returns the inverse change; **Undo** applies it (one step; the most recent applied
  proposal). Card moves and note-type edits use their own outboxes (`local_card_moves`,
  `local_notetype_edits`, migration 39); note-type conflicts appear in the normal sync-conflict dialog.
- **Model access.**
  - *Kelma account*: `POST {kelma}/user/assistant/review/chat` (`KelmaAssistantClient`). The server owns the
    prompt, bills the account like the kelma.tech assistant and requires account-level AI consent (the app
    asks and records it with `PUT /user/ai-consent`). It needs a kelma.tech sign-in (KelmaSync tokens are not
    accepted by the API); only the returned token is kept, in the OS credential vault. Media: `POST
    {kelma}/user/assistant/review/media` (`KelmaMediaClient`, contract C1) with the same auth, consent and plan
    checks; the server bills `review-assistant-image`/`review-assistant-speech`, stores nothing, and may
    return an attribution for a reused recording, which the proposal shows.
  - *OpenRouter (your own key)*: needs **no** Kelma or KelmaSync account. `openRouterClient` sends to
    `https://openrouter.ai/api/v1` (the base URL is shown only under *Advanced*) with OpenRouter's
    `HTTP-Referer: https://kelma.tech` / `X-Title: Kelma Review` headers and `usage: {include: true}`, so the
    reply's `usage.cost` appears in the ⓘ panel ("12,345 tokens in · 456 out · $0.0023"). The key is checked with
    `GET /key` before it is stored, lives only in the OS vault under `assistant-openrouter:<base URL>` (a key
    is never sent to another URL) and has *Remove key*. The chat model is chosen in the header's model menu
    (above); the default is `google/gemini-3.1-flash-lite` (Kelma's default, tested with these tools). OpenRouter's 402
    is the learner's OpenRouter credit, not a Kelma plan. Media (`OpenRouterMediaClient`): pictures through
    OpenRouter's Images API (`POST /images`, `b64_json`, aspect ratio) with the **Image model** chosen beside
    the chat model (default `google/gemini-2.5-flash-image`, picker from `GET /images/models`); speech through
    its OpenAI-compatible speech API (`POST /audio/speech`, MP3) with the **Speech model** (default
    `x-ai/grok-voice-tts-1.0`, voice `eve`, which speaks every language; the language is passed to xAI as a
    provider option; picker from `GET /audio/speech/models`, a new model starts with its first voice).
  - *Other OpenAI-compatible endpoint* (under *Advanced*): any `…/chat/completions` (`OpenAiCompatibleClient`)
    with a model name and an optional key (vault). Requests go directly from the device; https only, except
    local servers. No media tools are offered.
- **Consent for third-party providers.** Before the first request to OpenRouter or a custom endpoint, a dialog
  names the service, the chat model, the image and speech models and what is sent (App Review 5.1.2(i)).
  Consent is remembered on the device per provider and base URL (`AssistantDeviceSettings.providerConsents`),
  enforced where requests are made (`AssistantController`), and revocable in the assistant settings
  ("Revoke"); the next message asks again. The Kelma provider keeps its account-level consent.
- **Failures say what to do.** The banner above the chat offers the fix: sign-in → Settings, consent → Allow,
  plan or credits → **Plans** (the pricing section of the account's Kelma site, `https://kelma.tech/#pricing`
  by default), a Kelma billing outage (`503 AI_CREDIT_UNAVAILABLE`) or a provider failure → **Retry**. A rate
  limit's Retry-After is honoured: the button counts down ("Retry in 1:45") and only then retries. After a
  failure inside a tool (the model has already answered), Retry asks the assistant to try again.
- **Contract.** `docs/assistant/review-assistant-spec.v2.json` (prompt lines + tools) is generated from
  Kotlin (`AssistantSpecFixtureTest`, `KELMA_WRITE_ASSISTANT_SPEC=1`) and checked in byte-identical on the
  server (`anki_ai_fastify/services/review-assistant-spec.v2.json`, hash pinned in its tests). Version 2 added
  `get_help_topic`, `open_in_app` and the help prompt lines. The server keeps version 1 unchanged and answers each
  app with the prompt and tools of the `spec_version` it sends, so releases before the help never get a tool call
  they can't run. Its production deploy must come before the release that sends version 2.

## Privacy

Only what the task needs leaves the device: the learner's messages, the tool results the model asked for
(each read is listed in the chat, including the help topics it read) and, while reviewing, the card on screen
(its fields) unless the learner removes the chip. The "How do I…?" list itself sends nothing. When the learner asks for a picture or audio, the picture's description or the text to
speak leaves the device too (to Kelma and its image/speech provider, or to the image/speech model chosen on
OpenRouter), and the generated file comes back; it is saved to the collection only when applied, then syncs
like an attached file. Existing media files, the rest of the collection and KelmaSync credentials are never
sent. **Chats are kept on this device until you delete them**: in the collection's database of that account or
profile, never synced, uploaded or exported, and removed with that account's data; the Kelma server stores neither
chats nor media. The notice
above the chat says where requests go; with OpenRouter it names OpenRouter and the chosen model's provider and
says the requests do not go to Kelma; its details describe media.

## Tests

`ContentEditOutboxTest`, `ContentEditPushContractTest` (persistence and sync of moves/note-type edits/batch
notes), `AssistantToolExecutorTest`, `AssistantFormattingTest` (formatting rules: preview, errors, Undo, reads and
template edits without the generated markup), `AssistantSessionTest` (scripted model), `AssistantClientContractTest`
(Ktor `MockEngine`), `AssistantSpecFixtureTest`, `AssistantScreenUiTest`, `AssistantMarkdownTest`,
`OpenRouterAssistantTest` and `AssistantOpenRouterUiTest` (fake OpenRouter: headers, cost, key only in the
vault, model pickers, a full signed-out conversation, consent remembered per base URL and revoked, media by
provider), `AssistantMediaTest` (fake media client: staging, nothing written before Apply, rename on a
checksum clash, Undo, discard leaves nothing, capabilities, provider failures), `AssistantMediaClientContractTest`
(C1 and OpenRouter's Images and speech APIs), `ReviewAssistantPanelUiTest` (desktop panel beside the card,
an applied picture on the card at once, the chip following the queue, ⌘J/Esc, timer exclusion, the phone
panel in the card's area) and `DeckProjectionContinuityUiTest` (the open deck keeps its queue while a
content change is re-projected). `SignedOutOpenRouterAcceptanceTest` (opt-in) runs the whole `App()` on a
fresh, signed-out desktop profile with the real OS vault against a local mock OpenRouter
(`KELMA_SIGNED_OUT_HOME`, `KELMA_OPENROUTER_MOCK_BASE`, `KELMA_OPENROUTER_MOCK_KEY`, `KELMA_SIGNED_OUT_OUT`):
consent, notes, then review → panel → "add a picture" → Apply → the card shows it → Undo.
`AssistantStreamingContractTest` (the Kelma stream route's SSE framing, thinking, tool starts and errors; a buffered
JSON answer; the 404 fallback; the model menu and the chosen model and effort; OpenRouter chunks), `AssistantChatHistoryTest`
(thinking and steps streamed into the answer and folded; non-streamed thinking; chats saved, reopened with their
final proposal states and no Undo, continued; rename kept, delete, delete all; per-account databases and clearing;
migration 43), `AssistantChatHeaderUiTest` (desktop: thinking folds and opens, usage only in the ⓘ panel with per
message, a custom endpoint's model edited, a chat reopened from the history; phone: the Kelma menu with plan, price,
key and thinking effort, history search, rename and delete all; OpenRouter: search and reasoning remembered) and
`ReviewAssistantPanelUiTest` (the panel's model menu and folded thinking on desktop and phones).
`RealAssistantAcceptanceTest` runs real conversations against a real endpoint and a **copy** of a collection
only when `KELMA_ASSISTANT_LIVE_DB`, `KELMA_ASSISTANT_LIVE_TOKEN` and `KELMA_ASSISTANT_LIVE_OUT` are set.
`HelpLibraryTest` (common: learners' questions find their topic, noise finds nothing, each platform's answer,
settings and places), `HelpTopicsFixtureTest` (the bundled topics are generated from HELP.md; ids, word limit, every
setting, place and tool exists, every option guide belongs to a topic), `AssistantHelpTest` (scripted model: a
how-do-I question answered from its topic with the import button, opened twice and told once; "make my reviews
lighter" from the option explanations to a `set_deck_options` proposal applied and undone; the phone wording and
topics by id; places checked against the collection; a place still opens in a reopened chat while an unapplied
change expires), `AppPlaceNavigatorTest` (each place through the app's actions) and `AssistantHelpUiTest` (desktop:
the list without a provider, an answer, the import button, Ask waiting for setup; an answer's place opened from
the chat and again; phones: the list in place of the chat; `rememberOpenAssistantHelp`).

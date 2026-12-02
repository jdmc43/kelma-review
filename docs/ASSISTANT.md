# Assistant

Kelma Review has an AI assistant (desktop toolbar **Assistant**; phones: the sparkle button on Decks; while
studying: **More › Ask about this card**). Learners describe what they want — "colour der nouns blue",
"turn this list into cards", "split this card", "why do I keep failing these?", "set my daily limits" — and
the assistant prepares the change instead of the learner editing HTML.

## Design

- **Structured tools on the local collection, never scripts.** The model calls tools from
  `assistant/AssistantToolSpecs.kt`; `AssistantToolExecutor` runs them against `AssistantCollection`
  (`StoreAssistantCollection` over `PersistentCollectionStore`). The same Kotlin runs on desktop, Android
  and iOS.
- **Read tools** answer immediately: `get_collection_overview`, `search_notes` (Kelma search syntax plus an
  optional field + regex filter), `get_notes`, `get_note_type`, `get_review_stats` (again-rate, lapses,
  recent answers, siblings with the same answer), `get_deck_options`.
- **Change tools only propose**: `create_notes` (any note type, batches up to 500, cards generated from the
  templates/cloze numbers), `edit_notes`, `tag_notes`, `edit_note_type` (templates/CSS, checked field
  references and balanced sections), `move_cards`, `rename_deck`, `set_deck_options`, `change_cards`
  (suspend, unsuspend, bury, flag). Each returns an `AssistantProposal` with a preview: field-level diffs and
  rendered cards (before/after for edits and note-type changes, rendered by the reviewer's renderer).
- **Apply and undo.** Applying runs the app's normal transactional, outboxed writes, so changes sync like
  manual edits. Applying returns the inverse change; **Undo** applies it (one step; the most recent applied
  proposal). Card moves and note-type edits use their own outboxes (`local_card_moves`,
  `local_notetype_edits`, migration 39); note-type conflicts appear in the normal sync-conflict dialog.
- **Model access.**
  - *Kelma account*: `POST {kelma}/user/assistant/review/chat` (`KelmaAssistantClient`). The server owns the
    prompt, bills the account like the kelma.tech assistant and requires account-level AI consent (the app
    asks and records it with `PUT /user/ai-consent`). It needs a kelma.tech sign-in (KelmaSync tokens are not
    accepted by the API); only the returned token is kept, in the OS credential vault.
  - *OpenRouter (your own key)*: needs **no** Kelma or KelmaSync account. `openRouterClient` sends to
    `https://openrouter.ai/api/v1` (the base URL is shown only under *Advanced*) with OpenRouter's
    `HTTP-Referer: https://kelma.tech` / `X-Title: Kelma Review` headers and `usage: {include: true}`, so the
    reply's `usage.cost` appears under the chat ("This chat: … · $0.0023"). The key is checked with
    `GET /key` before it is stored, lives only in the OS vault under `assistant-openrouter:<base URL>` (a key
    is never sent to another URL) and has *Remove key*. The model picker reads the public
    `GET /models?supported_parameters=tools`, keeps tool-capable models, and searches ids and names; the
    default is `google/gemini-3.1-flash-lite` (Kelma's default, tested with these tools). OpenRouter's 402
    is the learner's OpenRouter credit, not a Kelma plan.
  - *Other OpenAI-compatible endpoint* (under *Advanced*): any `…/chat/completions` (`OpenAiCompatibleClient`)
    with a model name and an optional key (vault). Requests go directly from the device; https only, except
    local servers.
- **Contract.** `docs/assistant/review-assistant-spec.v1.json` (prompt lines + tools) is generated from
  Kotlin (`AssistantSpecFixtureTest`, `KELMA_WRITE_ASSISTANT_SPEC=1`) and checked in byte-identical on the
  server (`anki_ai_fastify/services/review-assistant-spec.v1.json`, hash pinned in its tests).

## Privacy

Only what the task needs leaves the device: the learner's messages, the tool results the model asked for
(each read is listed in the chat) and, for "Ask about this card", that card's front and back. Media files,
the rest of the collection and KelmaSync credentials are never sent. The chat stays in memory on the device;
the Kelma server does not store it. The notice above the chat says where requests go; with OpenRouter it
names OpenRouter and the chosen model's provider and says the requests do not go to Kelma.

## Tests

`ContentEditOutboxTest`, `ContentEditPushContractTest` (persistence and sync of moves/note-type edits/batch
notes), `AssistantToolExecutorTest`, `AssistantSessionTest` (scripted model), `AssistantClientContractTest`
(Ktor `MockEngine`), `AssistantSpecFixtureTest`, `AssistantScreenUiTest`, `AssistantMarkdownTest`,
`OpenRouterAssistantTest` and `AssistantOpenRouterUiTest` (fake OpenRouter: headers, cost, key only in the
vault, model picker, a full signed-out conversation). `SignedOutOpenRouterAcceptanceTest` (opt-in) runs the
whole `App()` on a fresh, signed-out desktop profile with the real OS vault against a local mock
OpenRouter (`KELMA_SIGNED_OUT_HOME`, `KELMA_OPENROUTER_MOCK_BASE`, `KELMA_OPENROUTER_MOCK_KEY`,
`KELMA_SIGNED_OUT_OUT`).
`RealAssistantAcceptanceTest` runs real conversations against a real endpoint and a **copy** of a collection
only when `KELMA_ASSISTANT_LIVE_DB`, `KELMA_ASSISTANT_LIVE_TOKEN` and `KELMA_ASSISTANT_LIVE_OUT` are set.

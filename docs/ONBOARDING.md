# Onboarding

New learners get going fast: one first-run question, a starter deck with a guided first review on the real
reviewer, one-time tips, basic options first, and a deck list that says what to do next. Everything is optional
and skippable, and nobody repeats it on another device: progress is kept per account in KelmaSync.

## Per-account state

Onboarding state is a handful of keys in the account's **preferences** (`AccountPreferences.kt`), a small map
of keys to JSON values that KelmaSync keeps per account (`GET/PATCH /v2/preferences`, capability
`account_preferences_v1`, kelma_sync_2 migration 036). Each key keeps the value with the newest client time; a
tie keeps KelmaSync's, so devices converge in any order. Kelma Review stores them in the account's database
(`AccountPreferences.sq`, migration 44) with a `pending` flag until KelmaSync confirms them; they are sent with
every sync and, while signed in, a moment after each change and when the account opens (`rememberOnboarding`). A collection without an
account (the guest collection) keeps them on the device. Servers without the capability are never asked.

| Key | Value | Meaning |
|---|---|---|
| `onboarding.start` | `anki`, `immersion`, `new`, `skipped` | The answer to "How do you want to start?" |
| `options.advanced` | boolean | Options show every setting; absent = shown (accounts from before onboarding keep the full screen) |
| `tour.on` | boolean | The guided first review is running |
| `tour.<step>` | boolean | A step is done: `reveal`, `rate`, `due`, `undo`, `assistant` |
| `tips.<id>` | boolean | A tip was shown (`true`) or should show again (`false`, Help › Show tips again) |

kelma.tech and Kelma Immersion can adopt the same keys later.

## First run

A new install (no saved account, an empty collection, and no answer on this device) opens **How do you want to
start?** (`FirstRunScreen.kt`). Help opens it again at any time.

- **I use Anki:** import a file (`.apkg`/`.colpkg`) or connect the Kelma add-on (sign in to the same account in
  Anki and here; a link opens kelma.tech/downloads). Options start with the advanced settings shown.
- **I make cards in Kelma Immersion:** sign in; the decks appear.
- **I'm new to flashcards:** the starter deck is added and opens in the reviewer with the guided review.
- **Skip for now.**

Every choice except Anki starts Options in the basic view, unless the learner has already chosen Basic or Advanced
(answering again from Help keeps that choice). The answer is also kept on the device
(`LocalAccountRegistry.startChoice`), because it is asked before sign-in: an account that has no answer yet gets
the device's (`OnboardingHost.adoptStart`).

## Starter deck

`StarterDeck.kt`: ten notes and eleven cards written for Kelma (no copied decks), showing each kind of card once in
several languages: two basic cards about how flashcards work, a reversed pair (*gracias* ↔ *thank you*), a cloze,
a picture (`files/starter/kelma-starter-apple.png`, an original drawing made by `scripts/draw_starter_apple.py`),
speech (`[anki:tts lang=es_ES]Buenos días[/anki:tts]`), a typed answer, maths (`\(A = \pi r^2\)`) and a card about
the assistant. It is bundled and offline, uses Anki's standard note types (the collection's own when it has them),
is tagged `kelma-starter`, and is offered once: on the empty deck list, in first run and in Help.

## Guided first review

`GuidedReview.kt` puts coach marks on the real reviewer, never a separate screen. A coach mark is an inline card
between the card and the answer controls (so it never covers the desktop card's native browser view), and the
control it explains gets a gold ring that draws outside it, so nothing moves. Steps, each shown only when the
reviewer shows what it explains:

1. **Reveal** on a question; done when the answer is revealed.
2. **Rate** on the answer: Forgot / Slow / Normal / Quick and the interval on each button; done on rating.
3. **What's due** on the next question: the three counts and what "due" means; Next.
4. **Undo** once there is an answer to undo; Next (or using Undo).
5. **Try asking the assistant** after five answers or when the deck is done; Ask the assistant opens the panel
   on the current card, or Done.

Skip tour ends it; Help › Guided first review starts it again. It resumes at the first unfinished step in any
later review, on any device of the account, and never blocks the reviewer.

## Tips

`KelmaTip(tip)` is the one component for first-time tips: shown the first time its feature appears, recorded as
seen at once (so it never comes back, on any device), dismissed with Got it. Nothing shows before the
collection's preferences have loaded, and the reviewer's tips wait while a coach mark shows.

| Tip | Where |
|---|---|
| Cards waiting for prerequisites | Desktop deck overview, Browse card detail |
| Type your answer | Reviewer, first typed-answer card |
| Maths on cards | Reviewer, first card with maths |
| Ask in plain words | Assistant (screen and review panel), empty chat |
| What's a sync conflict? | Sync conflict dialog |
| Each deck has a menu | Desktop deck list (the ⚙) |
| Search with filters | Browse, under the search field |
| When storage is full | Under the storage-full notice |
| Changing the scheduler | Options › advanced, above the FSRS-6/FSRS-7 switch |

## Basic and advanced options

Options open in the **basic** view for new learners: daily limits, desired retention, appearance and audio.
**Show advanced options** (remembered per account, `options.advanced`) adds everything else: the scheduler
(FSRS-7, RWKV, optimizer, account profile), learning steps, display order, burying, prerequisites, the study day,
presets and the Note types button. Saving from the basic view keeps the hidden values (`DeckOptionsDraft`).

## Next steps

The deck list says what to do next: "Study 46 cards · about 8 min" before studying today, then "Studied 20 cards
in 4 minutes today (12.0s/card) · 26 left, about 5 min" (`StudyEstimate.kt`). The estimate uses the learner's own
pace: the average answer time of the last 30 days, each answer counted up to a minute, from at least five
answers; without that history there is no estimate. An empty deck list offers Import a file, Create a deck (phones:
Add your first card) and Try a starter deck.

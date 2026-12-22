# Kelma Review help

Short answers to the questions learners ask most. The app bundles them: the assistant reads the topic that fits a
question (`get_help_topic`) and the assistant's **How do I…?** list shows them, even offline and without an AI
provider.

<!--
How to edit: each "## " heading is one topic, phrased as the learner's question. The comment under it holds
  id:        stable kebab-case id (never reuse one for another topic)
  also:      other words learners use, comma-separated (search only)
  settings:  option guide ids from OptionGuides.kt whose explanation the answer relies on
  open:      places that show it, separated by ";": options <section>, browse <search>, add, note_types, stats,
             sync_log, import, tutorial (sections: see OptionsSectionId in AppPlace.kt)
  assistant: assistant tools that can do it for the learner
Lines starting with "- **Desktop:**" or "- **Phones:**" are shown only on that platform. Keep answers under about
120 words, in plain words. After editing, regenerate the bundled copy:
  KELMA_WRITE_HELP=1 ./gradlew :shared:jvmTest --tests tech.kelma.app.help.HelpTopicsFixtureTest
-->

## How do I study a deck?
<!--
id: study
also: start, review, learn, begin, session, open deck, show answer
-->
Open a deck, look at the question, try to recall the answer, then reveal it and say how well you knew it.

- **Desktop:** click the deck, then **Study Now**. Press **Space** to show the answer and **1**–**4** for Forgot,
  Slow, Normal and Quick.
- **Phones:** tap the deck, tap **Show answer**, then tap Forgot, Slow, Normal or Quick.

A session ends when today's cards are done. Only new cards up to the daily limit and the cards that are due come
up, so studying a little every day works best.

## What do Forgot, Slow, Normal and Quick do?
<!--
id: answer-buttons
also: rating, grade, buttons, intervals, 1 2 3 4, next review, again, hard, good, easy
-->
Each button tells the scheduler how well you remembered, and the card comes back accordingly. The time above each
button is when you would see the card next.

- **Forgot**: you didn't recall it. The card comes back soon, today.
- **Slow**: you remembered, with real effort. It still counts as remembered; a shorter wait than Normal.
- **Normal**: you remembered. The usual choice.
- **Quick**: it came at once. A longer wait.

They are Anki's Again, Hard, Good and Easy, with the same keys **1**–**4** and colours. Be honest rather than
generous: the scheduler learns from your answers, and pressing Normal for forgotten cards makes them come back too
late. Press Forgot only if you didn't recall it.

## What do Today and All Cards next to each deck mean?
<!--
id: counts
also: due, new cards, learning, counts, numbers, deck list, ready to study, how many, today, progress, bar, stages, unreviewed, in review, memorizing, stable, check mark, done
-->
- **Today**: the cards left for today. A green ✓ means you're done.
- **All Cards** (desktop): a bar of all the deck's cards by stage, in kelma.tech's subtitle colours.

Hover over Today (on phones, touch and hold) to see how many of today's cards are at each stage; over All Cards,
the deck's. While you review, the numbers at the top count today's cards down by stage. The stages:

- **Unreviewed** (blue): not seen yet. Today's are the new cards, up to the deck's daily limit.
- **In Review** (orange): still in their review steps, coming back within minutes or hours.
- **Memorizing** (violet): learned, with under 21 days between reviews.
- **Stable** (green): 21 days or more between reviews.

Memorizing and stable cards come back on the day they're due: when you might soon forget them, which is the best
moment to review.

## How do I undo an answer?
<!--
id: undo
also: undo rating, wrong button, take back, mistake rating
settings: confirmBeforeUndo
-->
You can take back your most recent answer; the card comes back as it was.

- **Desktop:** **Undo** in the review footer, or **Undo** under the deck list.
- **Phones:** the undo arrow at the top of the review screen, or **Undo** on the deck list.

Kelma Review asks before undoing when **Confirm before undo** is on.

## How do I make my daily reviews lighter?
<!--
id: lighter-reviews
also: too many reviews, fewer reviews, less work, backlog, overwhelmed, pile up, behind, reduce workload, less time
settings: newCardsPerDay, maximumReviewsPerDay, desiredRetention
open: options daily-limits; options retention
assistant: set_deck_options
-->
Three settings decide your daily work, in this order of effect:

1. **New cards per day**: every new card brings several reviews over the following weeks. Lowering it is the gentlest
   fix; reviews ease off within a week or two.
2. **Desired retention**: a lower target (say 85% instead of 90%) spaces reviews further apart.
3. **Maximum reviews per day**: a ceiling for busy days. Reviews over it wait, so use it for days off, not as the main fix.

All three are in **Options** for the deck. The assistant can propose new values for your deck.

## How do I change how many cards I study each day?
<!--
id: daily-limits
also: daily limit, new cards per day, reviews per day, limit, more cards, fewer cards
settings: newCardsPerDay, maximumReviewsPerDay
open: options daily-limits
assistant: set_deck_options
-->
Open **Options**, choose the deck at the top, and change **New cards per day** and **Maximum reviews per day** under
**Daily limits**, then **Save**. A parent deck's limits also cap its subdecks. The daily limits sync to your other
devices.

## How do new cards come back on their first day?
<!--
id: learning-steps
also: learning steps, relearning, minutes, 1m 10m, same day, steps
settings: learningSteps, relearningSteps
open: options learning-steps
assistant: set_deck_options
-->
A new card comes back after each **learning step** (for example 1 minute, then 10 minutes) until you answer Normal on
the last one; then the scheduler plans days ahead. A forgotten card goes through the **relearning steps**. Change
them in **Options** for the deck; keep every step under a day.

## How do I change the order of cards?
<!--
id: card-order
also: order, sort, random, shuffle, new before reviews, display order, gather
settings: newCardGatherOrder, newCardSortOrder, newReviewMix, interdayLearningMix, reviewSortOrder
open: options display-order
-->
**Options › Display order** decides which new cards are picked for today (gather order), the order you see them in
(sort order), where new cards appear among reviews, and the order of due reviews. With a backlog, sorting reviews by
ascending retrievability shows the cards you're most likely to have forgotten first.

## Why don't I see both sides of a word on the same day?
<!--
id: siblings
also: bury, siblings, reverse card, both directions, other card, hidden
settings: buryNewSiblings, buryReviewSiblings, buryInterdayLearningSiblings
open: options burying
-->
Cards made from the same note are *siblings*, such as the two directions of a word. Kelma Review holds a sibling
back until tomorrow (**buries** it), so one card doesn't give away the other's answer. The **Burying** settings in
Options turn this on or off for new cards, reviews and cards still being learned.

## Why is this card waiting?
<!--
id: waiting
also: prerequisites, held back, blocked, waits, waiting for, is:waiting, unlock, depends on, not showing
settings: prerequisites
open: browse is:waiting; options prerequisites
assistant: link_cards
-->
A card *waits* when it has **prerequisites**: cards it builds on. It stays out of reviews until every prerequisite
was answered correctly at its latest review; then it comes back by itself. In a learning path a card waits only until it
has been answered once.

- See what a card waits for: **Card Info** or **Prerequisites…** in the review's More menu, or the card in Browse.
- Find all waiting cards: search **is:waiting** in Browse.
- Turn waiting off for a deck: **Options › Prerequisites**.

The assistant can link or unlink prerequisites, and can split a hard card into prerequisite cards.

## What is a learning path?
<!--
id: learning-path
also: learning path, grammar deck, vocabulary deck, sentences deck, course, sentences for my language, learn a language, beginner, words first, darija, tatoeba
settings: prerequisites
open: add
-->
A learning path keeps a language in three decks: **Grammar**, **Vocabulary** and **Sentences**. Add a word or a sentence to
it, and Kelma puts the card in the right deck and adds the grammar and the words it uses that you have no cards for. The new
card waits until you've learned those once; forgetting one of them later doesn't take it away again.

- Start one: **Lemmas**, choose the language, **Start a … path**. (Phones: the deck list's **⋮** menu › **Lemmas**. On a new install, **I'm learning a
  language** goes there.)
- **Add 5 sentences** picks sentences you're ready for, from the most basic up, with what they need.
- **Undo** takes back a card and everything that came with it. If a card needs more than five others, you're asked first.
- Decks you already have stay as they are. **Stop** ends the path and keeps its decks and cards.

There are paths for 24 languages. The sentences are from Tatoeba, and for Darija from the Darija Open Dataset; the verb forms
are from Wiktionary.

## Why do I keep forgetting some cards?
<!--
id: forgetting
also: leech, keep failing, hard cards, difficult, lapses, always wrong, can't remember, mnemonic
assistant: get_review_stats, edit_notes, create_notes, link_cards
-->
Cards you keep failing usually have one of a few causes: two cards that look alike and interfere, a prompt that
allows several answers, missing context, or too much on one card.

Ask the assistant "why do I keep failing these?": it reads your past reviews, names the likely cause and can
propose a fix you preview first, such as a mnemonic, a distinguishing hint or example, or splitting the card into
smaller prerequisite cards.

## How do I suspend, bury or flag a card?
<!--
id: card-actions
also: suspend, bury, flag, hide card, skip card, mark, pause card, reset, due date
assistant: change_cards
-->
While reviewing, open the review's **More** menu (on phones the **⋮** at the top): **Suspend Card** removes it from
reviews until you unsuspend it, **Bury Card** hides it until tomorrow, and **Flag Card** gives it a coloured flag
as a reminder. The same menu has Reset Card, Set Due Date, Card Info, Mark Note (search **tag:marked** in Browse)
and Delete Note.

- **Desktop:** shortcuts: **-** buries, **Shift+2** suspends, **Ctrl/Cmd+1–7** flags.

The assistant can suspend, unsuspend, bury or flag many cards at once.

## How do I control audio and the answer timer?
<!--
id: audio-timer
also: audio, sound, autoplay, play automatically, timer, answer time, seconds, replay
settings: autoplayAudio, maximumAnswerSeconds
open: options audio-and-timer
-->
In **Options**, **Automatically play audio** plays a card's sound as soon as it appears; the play button and
**Replay Audio** (More menu, or **R** on desktop) still work when it's off. **Maximum answer seconds** caps how much
of a long pause counts as answer time in your statistics.

## When does a new study day start?
<!--
id: study-day
also: day start, midnight, 4am, next day, rollover, late night, time zone
settings: studyDay
open: options study-day
-->
By default a new study day starts at 04:00, so late-night reviews count for the day you did them. Change it under
**Options › Account study day**; it applies to every deck and every device of your account.

## What are the keyboard shortcuts?
<!--
id: shortcuts
also: keyboard, keys, hotkeys, shortcut
-->
- **Desktop:** in a review: **Space** shows the answer, **1**–**4** answer Forgot to Quick, **E** edits the note,
  **I** opens Card Info, **R** replays audio, **-** buries the card, **Shift+2** suspends it, **Ctrl/Cmd+1–7** flag it
  and **Ctrl/Cmd+J** opens the assistant. Anywhere: **Ctrl/Cmd+K** opens the command palette and **Ctrl/Cmd+S** syncs.
- **Phones:** Kelma Review uses taps instead of shortcuts; the review's **⋮** menu has every card action.

## How do I add cards?
<!--
id: add-cards
also: new card, create card, add note, make cards, flashcards, list to cards
open: add
assistant: create_notes
-->
Open **Add**, choose the deck (type a new name to create one) and the note type, fill in the fields and save. Each
note makes one or more cards, depending on its type.

- **Desktop:** **Add** in the toolbar.
- **Phones:** the **Add** tab.

The assistant can turn a list or a table into cards: paste it and say which deck.

## Which note type should I use?
<!--
id: note-types
also: basic, reversed, reverse, both directions, cloze, type answer, typing, image occlusion, card type, both ways, fill in the blank
open: note_types
-->
- **Basic**: a front and a back.
- **Basic (and reversed card)**: two cards, front → back and back → front; good for vocabulary both ways.
- **Cloze**: hide parts of a sentence with `{{c1::…}}`; one card per hidden part.
- **Basic (type in the answer)**: you type the back, then see what you got right.
- **Image Occlusion**: cover parts of a picture; one card per covered area.

**Note types**, beside **Add** on the Add screen, shows and edits your note types. **Delete note type…**, under
a type's fields, removes one no note uses (Kelma's built-in types stay).

## How do I change how my cards look?
<!--
id: card-look
also: design, template, layout, font, size, style, css, html, front, back, appearance of cards
open: note_types
assistant: edit_note_type, set_formatting_rules
-->
Open **Add › Note types** and pick the note type. **Cards** arranges each side from blocks (no HTML needed;
raw HTML is under **Advanced**), **Fields** sets each field's typing, and **Styling** holds fonts, colours and
formatting rules. A change applies to every note of that type.

Each card of a note type makes one card per note. **+ Card** adds one (each note gets it when its front shows
something), and **Remove this card** removes the open one with the cards it made.

The assistant can change a note type's design for you; you see the card before and after.

## How do I colour my German nouns by gender?
<!--
id: colour-by-gender
also: color, gender, der die das, formatting rules, highlight, style by field, articles, colour words
assistant: set_formatting_rules, tag_notes
-->
Use a **formatting rule**: "when Gender is *der*, colour Word blue". Kelma Review writes the styling itself, and it
works in Anki too. Find the rules under **Add › Note types › Styling**, or **Formatting** on a card in Browse.

If your notes have no Gender field, a rule can look at the start of the word ("der Hund"). Ask the assistant
"colour der nouns blue, die red, das green": it prepares the rules and shows the cards before you apply them.

## How do I fix a mistake on a card?
<!--
id: fix-card
also: edit card, typo, wrong answer, correct, change text, edit note
assistant: edit_notes
-->
- **Desktop:** while reviewing, press **E** (or **More › Edit**); in Browse, select the card and choose **Edit**.
- **Phones:** while reviewing, **⋮ › Edit**; in Browse, open the card and tap **Edit**.

Or tell the assistant while reviewing: "the answer is wrong, fix it". It checks the facts and proposes the corrected
field for you to apply.

## How do I add a picture or audio to a card?
<!--
id: media
also: image, picture, photo, sound, audio, pronunciation, voice, tts, attach
assistant: generate_image, generate_speech
-->
In **Add** or when editing a note, attach a picture or a sound file to a field. To hear text spoken by your device,
a template can use `{{tts:Field}}`.

While reviewing, ask the assistant "add a picture" or "add audio": it makes one for the card on screen and shows it
in a preview; nothing is saved until you apply it. Whether it can make pictures and audio depends on the assistant's
provider.

## How do I put maths on a card?
<!--
id: maths
also: math, maths, formula, equation, latex, tex, mathjax, chemistry
-->
Write maths between `\(` and `\)` for inline maths, or `\[` and `\]` for a formula on its own line, in TeX
(for example `\(\frac{1}{2}\)`). The **Math and equations** button in Add's formatting toolbar inserts them.
Kelma Review draws the maths on every device, offline, the same way as Anki.

## How do I find cards?
<!--
id: find-cards
also: search, browse, filter, query, look up, find note, anki search, or, wildcard, field
open: browse
-->
Open **Browse** and type a search. It reads Anki's search syntax:

- Words must all appear: `dog cat`. Use `or` for either, `-` to leave out and parentheses to group; `*` stands for
  any text and `_` for one letter.
- **Word:dog** finds notes whose Word field is "dog" (`Word:*dog*` contains it).
- **deck:Name**, **tag:x**, **note:TypeName**, **card:2**, **flag:1**, **is:due**, **is:suspended**, **is:waiting**,
  **added:7** (the last seven days) or **created:2026-12-01**. Quote names with spaces: `deck:"French verbs"`.

The filters beside the list (on phones, the chips under the search) add these for you.

Each card has a stage: **Unreviewed** (`is:new`, blue), **In Review** (`is:learn`, orange), **Memorizing**
(`is:memorizing`, violet: under 21 days between reviews) and **Stable** (`is:stable`, green). `is:review` finds both
of the last two.

On desktop, **↑** and **↓** move through the cards, **Esc** closes the card and then clears the search, and
**Ctrl/Cmd+F** goes back to the search. **Ctrl/Cmd-click** adds a card to the selection and **Shift-click**
selects a run of cards, for plugins that work on the selected cards.

## How do I create, rename or move decks?
<!--
id: decks
also: new deck, rename deck, delete deck, subdeck, move cards, change deck, organise
assistant: rename_deck, move_cards
-->
- **Desktop:** **Create Deck** under the deck list. Name a deck "Parent::Child" to make a subdeck.
- **Phones:** type a new deck name in **Add**.

To rename, delete or export a deck, tap the ⚙ at the top left of the deck list and choose the deck.

To move cards to another deck, or rename a deck from any device, ask the assistant; you review the change first.

## How do I import from Anki?
<!--
id: import-anki
also: anki, apkg, colpkg, import deck, transfer, switch from anki, bring my cards
open: import
-->
In Anki, export a deck or your whole collection (**.apkg** or **.colpkg**, with scheduling and media). Then:

- **Desktop:** **Import File** under the deck list.
- **Phones:** the deck list's **⋮** menu › **Import File**.

Your past reviews come along, so cards keep their schedule. Importing again doesn't duplicate notes you already
have (a note changed in both places is kept as a copy).
Kelma JSON and plain-text files import the same way.

Prefer to keep using Anki? The Kelma add-on for Anki syncs an Anki profile with your Kelma account.

## How do I export or back up my cards?
<!--
id: export
also: backup, save, export deck, apkg, json, other app
-->
- **Desktop:** **Export** under the deck list.
- **Phones:** the deck list's **⋮** menu › **Export Collection**.
- **One deck:** the ⚙ at the top left of the deck list › the deck › **Export**.

Choose **Kelma JSON** for a complete copy (past reviews, presets and note types), an Anki package (**.apkg** or
**.colpkg**) to open in Anki, or plain text.

## How does sync work?
<!--
id: sync
also: sync, cloud, devices, upload, download, other device, kelmasync, conflict, sync log
open: sync_log
-->
Sign in with your Kelma account (or an account on your own sync server) and your cards, past reviews and settings
sync between your devices. You can study offline; changes wait on this device and go up with the next sync. If a card was changed on two devices, Kelma
Review asks which version to keep.

- **Desktop:** the sync button under the deck list (or **Ctrl/Cmd+S**); **Sync** in the toolbar shows the sync log.
- **Phones:** the sync button on the deck list; the **Sync** tab shows the sync log.

## How do I use my own sync server?
<!--
id: sync-server
also: self-hosted, own server, server address, kelmasync server, private server
-->
When signing in, choose **Change** next to *Sync server* and enter its address. Each saved account belongs to one
server, so a Kelma account and a self-hosted one can sit side by side. Accounts on a self-hosted server are created
by whoever runs it.

## What happens when my sync storage is full?
<!--
id: storage-full
also: storage, full, quota, space, media not syncing, gb
-->
Your cards and reviews keep syncing. New pictures and sounds the server refused wait safely on this device and
upload once there is room; the deck list and Add say so.

## How do I sign in, sign out or delete my account?
<!--
id: account
also: sign in, log in, sign out, log out, switch account, delete account, remove data, password
-->
- **Desktop:** **Account…** under the deck list.
- **Phones:** the deck list's **⋮** menu › **Account & privacy**.

There you can switch accounts, **Sign out** (keeps this device's copy), **Remove from this device** (deletes the
local copy; your synced data stays) or **Delete Kelma account** permanently (with your password, or with Apple or Google). Accounts on a self-hosted server are
managed by whoever runs it.

## Where can I get shared decks?
<!--
id: shared-decks
also: shared decks, download decks, premade, ready-made, community decks
open: import
-->
**Get Shared** (desktop: under the deck list; phones: the deck list's **⋮** menu) opens AnkiWeb's shared decks. Download
a deck there, then import the file with **Import File**. To learn a language, see also *What is a learning path?*

## What is desired retention?
<!--
id: retention
also: retention, target, 90%, remember percentage, how often reviews
settings: desiredRetention
open: options retention
assistant: set_deck_options
-->
It's how likely you want to be to remember a card when it comes back. A higher target means more frequent reviews;
a lower one, fewer reviews and more forgetting. Change it in **Options** for the deck.

## What is FSRS, and which version does Kelma use?
<!--
id: fsrs
also: scheduler, algorithm, fsrs-6, fsrs-7, parameters, optimize, optimizer, maximum interval
settings: scheduler, schedulerParameters, maximumInterval
open: options scheduler
-->
FSRS is the memory model that plans when each card comes back. Kelma uses FSRS-7, which plans each card from all
its reviews, same-day ones included; new and forgotten cards go through your learning steps first. An account still
on the older FSRS-6 can switch in Options: switching re-plans your cards, and Kelma Review shows a preview first.

With a few hundred reviews, **Optimize** fits the parameters to your memory; you see the result and choose to try it
on this device only, use it for your account (all apps), or discard it. Find all of this in the scheduler section of **Options**.

## How do I share options between decks?
<!--
id: presets
also: preset, same options, copy options, several decks
settings: presets
open: options presets
-->
Use a **preset**: in **Options › Presets**, create one from the current deck's options and assign it to other decks.
Changing the preset later changes every deck that uses it.

## What is the RWKV model?
<!--
id: rwkv
also: rwkv, neural scheduler, ai scheduler, big model, model upload
open: options scheduler
-->
RWKV is an experimental scheduler that learns from your own past reviews. You upload a model in the scheduler
section of **Options**, your sync server replays your reviews through it, and your cards then follow its dates. Your
server decides who may use the Big model. Removing the model returns your cards to FSRS.

## Where are my statistics?
<!--
id: stats
also: statistics, progress, streak, heatmap, retention rate, history, graphs
open: stats
-->
- **Desktop:** **Stats** in the toolbar.
- **Phones:** the deck list's **⋮** menu › **Stats**.

Stats show reviews per day, your streak, true retention, upcoming reviews, answer buttons, study hours and interval
spread, for all decks or one.

## How does the streak work?
<!--
id: streak
also: blue flame, flame, streak, days in a row, freeze, freezes, lose my streak, keep my streak, rest day, done, percent, ring, progress today
-->
Each deck has a streak: the blue flame, the same as Kelma Immersion's review streak. A day counts when you finish
the deck's cards for that day, new and due. The flame stays dim until today counts.

- A day with nothing to review doesn't count against you.
- A missed day uses a freeze when you have one: one to start, one more for every 7 days that count, at most 2.
- When Kelma changes your schedule (a new scheduler, new settings), the days it reshuffles never cost the streak.

On the deck list, **Streak** shows the flame and its days, and **Done** fills a blue ring as you study, with how much
of the day is done; the ring closes when the day counts. Hover over the flame (on phones, touch and hold) for your best
and the freezes you hold. **Stats** shows the streak for all decks or one. It works out on your device, so it needs no
account and no connection.

## What can the assistant do?
<!--
id: assistant
also: ai, assistant, chat, help me, what can you do
-->
The assistant prepares changes from plain requests: "turn this list into cards", "colour der nouns blue", "the
answer is wrong, fix it", "add a picture", "split this card", "make my reviews lighter". Every change is a preview
you apply or discard, and Undo takes back the last one. It also answers "how do I…?" questions and can take you to
the right screen; its **How do I…?** list (also under **Help**) has these answers even offline and without an AI
provider.

- **Desktop:** **Assistant** in the toolbar (while reviewing it opens the panel beside the card), or **Ctrl/Cmd+J**.
- **Phones:** the chat button on the deck list or in the review.

## How do I set up the assistant?
<!--
id: assistant-setup
also: sign in assistant, openrouter, api key, provider, consent, model, set up ai
-->
Open the assistant's **Settings**. Either sign in with your Kelma account (the same email and password you use for
sync), or paste an OpenRouter key (no Kelma account needed); other OpenAI-compatible servers are under Advanced. Before the first request Kelma Review asks
you to allow sending it there. Choose the model in the chip at the top of the chat.

## How do I see the guided review again?
<!--
id: tour
also: tutorial, tour, guided review, onboarding, introduction, getting started, walkthrough, starter deck, help
open: tutorial
-->
The guided review is a two-minute tour of the reviewer on the starter deck: recalling, then revealing the answer,
the four buttons, what's due and undo, ending with the assistant. Start it again from **Help › Guided first
review**, or ask the assistant to start it. Help can also add the starter deck and show the tips again.

- **Desktop:** **Help** under the deck list (or **Ctrl/Cmd+K** › Help).
- **Phones:** the deck list's **⋮** menu › **Help**.

## How do I change the colours?
<!--
id: appearance
also: theme, colours, color scheme, dark, light, olive, classic, kelma, round timer
open: options appearance
-->
**Options › Appearance** switches the colour scheme between **Classic**, **Kelma olive** and **Kelma** (the look of
Kelma's websites, light or dark with your system); it applies at once on this device. The same section shows or hides the round timer and the count of cards done.

## How do I install a plugin?
<!--
id: plugins
also: plugin, add-on, addon, extension, jar
-->
- **Desktop:** **Options › Plugins** installs a plugin file (.jar). Kelma Review shows what the plugin may do and
  asks before installing; you can disable, reload or uninstall it there.
- **Phones:** plugins are available on desktop only.

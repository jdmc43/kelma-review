# Platform visual language

The application deliberately has separate desktop and mobile presentations. Shared domain behavior does not require identical chrome.

## Brand marks

The plain green star is the general Kelma company mark. Product icons add one clear object to that star: Kelma Immersion uses an open book, while Kelma Review uses a single review card. Kelma Review packages and launchers must use the star-and-card icon on desktop, Android, and iOS; they must not use the plain company star, the Immersion book, or platform-template artwork.

## Color schemes

Kelma Review has three color schemes, chosen under Options › Appearance (applied at once and kept on the device, across accounts): **Classic**, the default, a neutral dark grey with Anki-style blue/red/green counts and light-grey primary actions; **Kelma olive**, the original near-black olive with gold accents described by the token tables below; and **Kelma**, the look of Kelma's websites and Kelma Immersion (`KelmaPalettes.kt`, from their `kelma-theme.css`): warm paper and ink when the system is light, charcoal when it is dark, one Kelma green for actions. Layout and typography (the system's typeface) are the same in all three, and colors change (including card text, links, quote rules, and the audio control in rendered cards). Kelma also takes the sites' shapes (`KelmaBevel.kt`, `KelmaChrome.kt`, `KelmaButtons.kt`): on desktop the toolbar pill becomes a charcoal bar across the window with plain items that light on a 4 dp square; buttons are 5 dp bevels (a top-to-bottom gradient, a 1 px border, a 1 px lip and a faint top highlight), green for the one action (Show Answer, Study Now, Save) and paper or charcoal for the rest, including the answer keys; the deck list is a card with 8 dp corners and a 2 dp lip; corners elsewhere shrink (16 dp and over become 8, 9 to 15 become 6, pills become 5); status lines and deck sync marks are muted ink, and phones' bottom tabs mark the current tab by its green icon and label, without a pill. In the reviewer the card and the assistant panel meet the bar; the footer's Assistant is a utility button like Undo and More, pressed in while the panel is open; the panel has a rule along its edge; and the desktop composer puts the shortcut and a Send button under the field. On the Kelma scheme's light paper the stage and answer colours are deeper shades of the same hues, and a light card is not a night-mode card. On macOS the launch arguments give the title bar the dark appearance; with Kelma the app switches it to follow the system at launch.

| Kelma token | Light | Dark |
|---|---|---|
| Background | `#F5F0E4` | `#131518` |
| Surface (cards, panels, toolbar) | `#FFFDF8` | `#1C1F23` |
| Surface high (hover, selected) | `#EAE3D2` | `#262A30` |
| Border | `#CCC4B4` | `#333842` |
| Text primary / secondary / muted | `#161513` / `#504C45` / `#767065` | `#ECEBE6` / `#B8BBC0` / `#8C9097` |
| Primary action (Show answer, Study Now) | `#1D7A4C` | `#5EC48C` |
| Card stages on paper: Unreviewed / In Review / Memorizing / Stable | `#2563EB` / `#EA580C` / `#7C3AED` / `#15803D` | as below |

| Classic desktop token | Color | Classic mobile token | Color |
|---|---|---|---|
| Background | `#2C2C2C` | Background | `#2C2C2C` |
| Toolbar | `#363636` | Surface | `#333333` |
| Panel | `#303030` | Surface elevated | `#3A3A3A` |
| Hover row | `#393939` | Surface high | `#444444` |
| Border | `#404040` | Surface border | `#4D4D4D` |
| Text primary | `#FCFCFC` | Text primary | `#FCFCFC` |
| Text secondary | `#C9C9C9` | Text secondary | `#BDBDBD` |
| Text muted | `#7C7C7C` | Text muted | `#8A8A8A` |
| KelmaSync accent | `#189747` | Primary action | `#E4E4E4` |
| Primary action | `#E4E4E4` | Good / Bad | `#22C55E` / `#F87171` |
| Answers: Forgot / Slow / Normal / Quick (every dark scheme) | `#F87171` / the stage colours of In Review, Memorizing, Stable | Same | Same |
| Card stages: Unreviewed / In Review / Memorizing / Stable (every dark scheme, kelma.tech's subtitle colours) | `#60A5FA` / `#FB923C` / `#A78BFA` / `#34D399` | Same | Same |

## Kelma Review on mobile

Android and iOS keep their own mobile presentation (in Kelma olive: near-black olive canvases, layered warm surfaces, gold accents, off-white text; in Classic, the neutral greys above), with rounded controls and compact top navigation. This remains true on tablets and in landscape; screen width alone must not switch a mobile device into desktop chrome.

| Kelma olive mobile token | Color |
|---|---|
| Background | `#0F100A` |
| Background alternate | `#141610` |
| Surface | `#1B1D16` |
| Surface elevated | `#24271D` |
| Surface high | `#2D3024` |
| Surface border | `#3A3D31` |
| Hairline | `#2A2C22` |
| Gold | `#C9AC6B` |
| Gold soft | `#DCC48F` |
| Gold bright | `#ECD49A` |
| Text primary | `#F4F1E7` |
| Text secondary | `#ADAEA1` |
| Text muted | `#7B7D70` |

Mobile uses a native five-item bottom navigation bar for Decks, Browse, Add, Options, and Sync, with safe-area-aware compact top app bars. The Add tab is the sole collection-level add affordance; there is no redundant floating Add Card button. Sync-now remains a separate icon action instead of competing with the Sync activity destination; account actions live in overflow rather than a row of wrapping text buttons. Mobile Options provides the same functional persisted scheduling controls—including five display-order selectors—in a touch-first stacked editor while unavailable groups remain muted. iOS keeps native touch dragging and explicitly routes Simulator trackpad-wheel events into each mobile scroll state. Every phone screen uses one top bar (`MobileTopBar`): the screen's name in 22 sp extra bold at a 20 dp inset (after a back arrow on screens that have one), its actions on the right, a fixed 56 dp height and a hairline below, so moving between tabs never moves the title or where the content starts. Actions that are sometimes unavailable stay in place, greyed, instead of appearing and disappearing. Content keeps deliberate 20 dp horizontal gutters. Deck rows retain a 48 dp minimum height even when a leaf row has no disclosure control. Corner radii follow 10, 14, 18, and 22 dp steps. Add is a touch-first stacked editor: Type and Deck selectors, a horizontally scrolling formatting toolbar, large stacked field cards with pin and preview toggles, tag chips, and a persistent bottom action. It does not inherit the desktop footer or columns. Note types (a "Note types" button in the Options top bar, and Add's overflow) is a list of 60 dp note-type cards with a bottom New note type action; a note type opens full screen with a back arrow, Fields/Cards/Styling chips, the live card preview (Dark/Light) above the card designer's stacked block cards, the selected block's settings expanding under it with 44 dp style buttons and colour swatches, and Discard/Save pinned at the bottom. Browse starts with a top-level Deck selector, reveals a separate Subdeck selector with an All option only for decks with descendants, then presents search, horizontal filter chips, a stacked result list, and an in-place detail view rather than the desktop's sidebar and table. Review follows the current Kelma Review mobile presentation: a compact back/count header with Undo and a touch-sized card-options overflow in the top action area (Suspend and Bury actions first), the same default Undo confirmation used by Decks, edge-to-edge bounded card surface, independently scrollable 22sp content, tap-to-reveal behavior, revealed-card left-half Again and right-half Good shortcuts, and fixed bottom Show answer or four-rating controls that remain reachable regardless of card length or media size. Both sides share one control slot as tall as the ratings, so the card never resizes between sides, and saving an answer keeps the controls in place (they dim only if it takes noticeably long). The card's content starts at a fixed inset from the top, so the answer appears below a question that stays put. A chat button in the review header opens the assistant in the card's area with a strip naming the card; closing it returns to the same side of the card. A `{{type:}}` card shows its answer box directly below the card, above Show answer; it takes focus and opens the keyboard when the question appears, and the layout shrinks above the keyboard so the box and Show answer stay visible. Words opens from the Decks menu (⋮) beside Stats, so the bar stays at five items: the language in the top bar, the word list (stage bar, coverage, search, filters), then a word full screen with its forms, cards and actions.

## Kelma Review on desktop

The JVM desktop application follows the supplied Kelma Review desktop references rather than scaling up mobile UI:

- A near-black olive canvas with a centered, bordered Decks/Add/Browse/Options/Stats/Sync pill. Top-level items are text-only; one settings gear starts the deck list's header. Sync opens a detailed persistent activity tab with a visible Sync now button; the deck screen's bottom utility row also exposes a sync icon, Sync action, and Ctrl/Cmd+S hint, and the shortcut runs sync without navigating.
- A narrow rounded deck panel with checkbox marks, hover rows, and one gear at the start of its header (over the marks). Rows read like Anki's deck list (regular-weight 15 sp deck names, 32 dp rows), with two columns after the name: All Cards, a thin bar of the deck's cards by stage in kelma.tech's subtitle colours, and Today, one count (or a ✓ once done). Phones show only Today. Done and Streak columns (desktop and phones) show how much of today is done, as a blue ring that fills, and each deck's review streak: Kelma Immersion's blue flame (`#3B82F6`) and its days, dim until today counts; freezes use Immersion's cyan (`#22D3EE`). Their marks keep fixed places so they line up row to row.
- KelmaSync card/media totals centered above the deck panel.
- A distinct deck-overview screen with counts, a gold Study Now action, and bottom utility controls.
- The deck list's Create Deck utility opens a focused naming dialog; it does not duplicate the toolbar's Add action.
- The deck list's one gear opens a rounded olive menu (a sheet on phones): choose a deck, then Add cards, Browse cards, Options, Export, Rename or Delete. All six actions are enabled; destructive actions use styled confirmation dialogs.
- Options uses a wide two-column desktop workspace of rounded olive setting cards. Every functional setting has a muted 12 sp line under it saying when and why to change it and Kelma's recommended value (`OptionGuides`); dropdowns mark the recommended choice. Phones show the same lines under each setting (13 sp, or as the field's supporting text). Daily limits, learning, FSRS, timer/audio, undo confirmation, maximum interval, and all five display-order selectors are functional and use normal contrast; intentionally unavailable KelmaDesktop fields remain visibly grey and non-interactive.
- A flat reviewer canvas with centered card content, circular gold audio control, and no mobile card shell.
- A `{{type:}}` card's answer box (at most 520 dp wide) sits centered between the card and the bottom bar and holds the keyboard while the question is shown; the answer comparison then appears in the card in Anki's green/red/grey, with dark-scheme variants on dark cards.
- Reviewer counts and actions live against the bottom edge, with Edit and More flanking the gold answer action. An Assistant button beside More (⌘/Ctrl+J) opens a 400 dp assistant panel to the right of the card, never over the card's browser view.
- A native desktop title bar reading `Kelma Review` (no Anki-style profile name: there are no profiles, only accounts).
- Add uses a purpose-built wide note editor: a Type and Deck row, a full formatting toolbar, per-field pin and preview toggles, tag chips, and a Help/Add/History/Close footer with a visible keyboard shortcut. It matches Anki's editor capabilities without copying its legacy dialog styling.
- Note types (the Note types button beside Add on the Add screen; the toolbar lights Add) is a three-part workspace: a 250 dp list of note types with note counts and New note type at the bottom; the open note type's name, Fields/Cards/Styling chips, Discard changes and a gold Save… in one row; and below it the card designer (template and Front/Back chips, rounded block cards with a gold kind label, the selected block's settings inline) beside a 430 dp live preview in the native card browser with Dark/Light chips. Colour swatches show each colour's light and dark-card value side by side.
- Browse uses a three-part workspace: a 220 dp filter sidebar (sentence-case Cards, Decks and Tags sections; state dots; decks as an indented tree), a sortable results table under a 40 dp search field with the card count beside it (44 dp rows, hairline separators, a 3 dp accent bar on the selected row; columns drop as the table narrows), and a 380 dp card detail panel with the deck path, preview, facts and actions. Edit lives at the top of the detail panel and changes the preview surface into an inline source editor; it is not a popup. Save and Cancel share the `Edit note` row above the bordered field surface. The Browse toolbar pill shows the active state.
- Words is a toolbar tab between Browse and Options, a three-part workspace: a 220 dp sidebar (languages with their counts, Add a language, Link my cards, filters with their stage dots and counts), the word list (the count, a stage bar and legend, the coverage card, search and sort, a Word/Meaning/Cards/Common table with rank numbers such as #156, Next to learn along the bottom), and the chosen word's panel (a third of the window, 380–480 dp). A word's forms are tables measured to their content, one line per cell, continued in another block below when wider than the panel; other forms are chips. A language written in another script has a script menu (Original script, Hybrid, Romanized only) before the sort, on phones at the end of the sort line: Hybrid writes a word's romanization after it in muted type in lists and chips, under the headword in secondary type, and as a second muted line in every forms cell (cells 56 dp tall instead of 40 so rows still line up).

| Kelma olive desktop token | Color |
|---|---|
| Background | `#0F100B` |
| Toolbar | `#1B1A12` |
| Panel | `#1C1B13` |
| Hover row | `#393629` |
| Border | `#403821` |
| Text primary | `#F4F1E7` |
| Text secondary | `#C7C2B4` |
| Text muted | `#958B70` |
| KelmaSync accent | `#08A64B` |
| Gold action | `#E8CF91` |
| New | `#86BEF4` |
| Learning | `#FF6B73` |
| Due | `#18C45A` |

## Onboarding

First run is a focused screen in both families: an eyebrow, a 28 sp (desktop) / 32 sp (phones) title, and three full-width choice cards (gold icon tile, bold title, one line of text, chevron; 14/18 dp corners), with Skip for now underneath; the Anki path replaces the cards with Import a file / Connect the Kelma add-on. Tips and the guided review's coach marks share one card: surface colour, a thin gold border, a gold icon or "Guided review · n of 5" eyebrow, a bold title, two lines of text and gold text actions on the right; at most 680 dp wide. In the reviewer the coach mark sits between the card and the answer controls (never over the desktop card's browser view), and the control it explains gets a 2 dp gold ring drawn outside its bounds. Options start with a "Show advanced options" switch card above the basic sections. The empty deck list centres "No decks yet", one line, and Import a file / Create a deck / a gold Try a starter deck (desktop pills in the deck panel; full-width stacked buttons on phones, the starter deck first).

## Shared semantics

Colour means a card's stage everywhere: Unreviewed blue, In Review orange, Memorizing violet, Stable green, on every platform and theme. A word's stage (Words, Browse's Teaches, kelma.tech's subtitles) uses the same colours; an ignored word is muted. The reviewer's counts show today's cards by stage in those colours. The answers are quiet keys (8 dp corners) marked in a colour of their own, on the time until the card comes back (on top) and the answer's face; no coloured lines: Forgot red with a cross, then Slow, Normal and Quick in the colour of the stage a remembered card is on its way to (orange, violet, green), each with a face from flat to beaming. Media, card content, keyboard behavior, and accessibility semantics remain shared even when their containers differ.

## Stats

Stats keeps the summary tiles and adds, in order: a review heatmap (one square per study day, weekday rows starting Monday, darker for busier days by quartile; 53 weeks on desktop, 26 on phones; tapping a day shows its date, reviews and time), the last 30 days, card counts, future due (30 days, overdue counted today), true retention (pass rate of reviews of cards in review, young under 21 days and mature, for today/yesterday/week/month/year/all), answer buttons (last year, Learning/Young/Mature, Again/Hard/Good/Easy segments in the semantic rating colors), reviews by local hour (last 30 days, labels under their bars), and card intervals.

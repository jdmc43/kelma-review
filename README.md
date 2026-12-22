<p align="center">
  <a href="#download">
    <img src="desktopApp/src/main/resources/icon.png" width="112" alt="Kelma Review logo: a green star with a flashcard">
  </a>
</p>

<h1 align="center">Kelma Review</h1>

<p align="center">
  Open-source spaced repetition for your Anki decks, on every platform.
</p>

<p align="center">
  <a href="https://apps.apple.com/app/kelma-review/id6800817799"><img src="docs/images/badges/app-store.svg" height="48" alt="Download on the App Store"></a>
  &nbsp;
  <a href="https://play.google.com/store/apps/details?id=tech.kelma.app"><img src="docs/images/badges/google-play.png" height="48" alt="Get it on Google Play"></a>
</p>

<p align="center">
  <a href="https://github.com/jdmc43/kelma-review/releases/download/v1.0.41/KelmaReview-1.0.41.dmg"><img src="docs/images/badges/macos.png" height="48" alt="Download for macOS"></a>
  &nbsp;
  <a href="https://github.com/jdmc43/kelma-review/releases/download/v1.0.39/KelmaReview-1.0.39.msi"><img src="docs/images/badges/windows.png" height="48" alt="Download for Windows"></a>
  &nbsp;
  <a href="https://github.com/jdmc43/kelma-review/releases/download/v1.0.41/kelmareview_1.0.41_amd64.deb"><img src="docs/images/badges/linux.png" height="48" alt="Download for Linux"></a>
</p>

<p align="center">
  <sub>
    Desktop 1.0.41: macOS for Apple silicon (signed and notarized), Linux DEB, RPM and portable (x86-64); Windows MSI 1.0.39
    <br>
    <a href="#download">All downloads</a>
    ·
    <a href="https://github.com/jdmc43/kelma-review/releases">Release notes</a>
    ·
    <a href="#contributing">Contribute</a>
  </sub>
</p>

<p align="center">
  <img src="docs/images/readme/hero.webp" width="100%" alt="Kelma Review on a Mac, an iPhone and an Android phone, each showing a Spanish flashcard with a photo, the answer, an example sentence and the four answer buttons with their next intervals">
</p>

<p align="center">
  <a href="https://github.com/jdmc43/kelma-review/releases"><img alt="Latest release" src="https://img.shields.io/github/v/release/jdmc43/kelma-review?style=flat-square"></a>
  <a href="#download"><img alt="Platforms: iOS, Android, macOS, Windows, Linux" src="https://img.shields.io/badge/platforms-iOS%20%C2%B7%20Android%20%C2%B7%20macOS%20%C2%B7%20Windows%20%C2%B7%20Linux-4c9a5e?style=flat-square"></a>
  <a href="LICENSE"><img alt="Apache License 2.0" src="https://img.shields.io/badge/license-Apache--2.0-blue?style=flat-square"></a>
  <img alt="Kotlin Multiplatform" src="https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF?style=flat-square&logo=kotlin&logoColor=white">
</p>

Kelma Review is a free flashcard app for iPhone, iPad, Android, macOS, Windows and Linux. It opens your Anki decks
with their media and review history, schedules them with [FSRS](https://github.com/open-spaced-repetition/free-spaced-repetition-scheduler),
and syncs through [KelmaSync](https://github.com/jdmc43/kelma-sync): Kelma's server by default, or one you run
yourself. One Apache-2.0 Kotlin codebase builds every platform, so the desktop and phone apps share one
implementation of scheduling, sync and card rendering.

Kelma Review is made by [Kelma Tech LLC](https://kelma.tech/), which also builds
[Kelma Immersion](https://kelma.tech/), a language-learning app whose cards land in the same account. It is a
clean-room implementation: no code is taken from Anki, and the app and its sync server can be used in open and
proprietary projects alike.

## Download

| Platform | Get it | Notes |
|---|---|---|
| iPhone and iPad | [App Store](https://apps.apple.com/app/kelma-review/id6800817799) | Updates automatically. |
| Android | [Google Play](https://play.google.com/store/apps/details?id=tech.kelma.app) · [APK](https://github.com/jdmc43/kelma-review/releases/download/v1.0.41/KelmaReview-1.0.41-Android.apk) | The APK is for direct install on ARM64 devices. |
| macOS | [DMG](https://github.com/jdmc43/kelma-review/releases/download/v1.0.41/KelmaReview-1.0.41.dmg) | Apple silicon. Signed with Kelma Tech LLC's Developer ID and notarized by Apple. |
| Windows | [MSI](https://github.com/jdmc43/kelma-review/releases/download/v1.0.39/KelmaReview-1.0.39.msi) | x64 installer with a Start menu entry and a desktop shortcut. Not yet code-signed, so Windows SmartScreen may ask you to confirm. |
| Linux | [DEB](https://github.com/jdmc43/kelma-review/releases/download/v1.0.41/kelmareview_1.0.41_amd64.deb) · [RPM](https://github.com/jdmc43/kelma-review/releases/download/v1.0.41/kelmareview-1.0.41-1.x86_64.rpm) · [Portable](https://github.com/jdmc43/kelma-review/releases/download/v1.0.41/KelmaReview-1.0.41-Linux-x64.tar.gz) | x86-64. DEB for Debian and Ubuntu, RPM for Fedora and Red Hat, or the portable tar.gz: extract it anywhere and run `KelmaReview/bin/KelmaReview`. |

The desktop packages and the APK are Kelma Review 1.0.41 (Windows: 1.0.39 for now). The desktop app checks kelma.tech for newer versions and installs them when you choose Update now (also in the account dialog's About section). Verify them with [`SHA256SUMS.txt`](https://github.com/jdmc43/kelma-review/releases/download/v1.0.41/SHA256SUMS.txt). Each release also includes an unsigned IPA for sideloading with AltStore. Older versions and release notes are on the [releases page](https://github.com/jdmc43/kelma-review/releases).

## What's inside

### Learning paths: a language in the right order

Choose *I'm learning a language* on a new install, or open **Lemmas** and start a path. It keeps the language in three
decks: **Grammar**, **Vocabulary** and **Sentences**. Add a word or a sentence of your own, or let Kelma pick sentences
from the most basic up, and it adds the grammar and the words that card needs. The card waits until you have learned them
once; **Undo** takes all of it back, and decks you already have stay as they are.

There are paths for 24 languages, Moroccan Darija among them. The sentences are from [Tatoeba](https://tatoeba.org) and
the Darija Open Dataset, the verb forms from Wiktionary.

### An assistant that works on the card in front of you

<p align="center">
  <img src="docs/images/readme/assistant.webp" width="100%" alt="The reviewer with the assistant panel beside the card: after the request “Add a picture”, the card for “the mountain / la montaña” now shows a generated picture of a snowy peak, and the panel shows the change with Question/Answer and Before/After previews and an Undo button">
</p>

Press **Assistant** (⌘/Ctrl+J) while you review and a panel opens beside the card. Ask in plain words: *the answer
is wrong, fix it*, *add a picture*, *add audio*, *split this into two cards*. Every change arrives as a preview with
the card before and after; nothing changes until you press **Apply**, the card updates in place, and **Undo** takes it
back. Away from the reviewer it turns lists into cards, colours German nouns by gender, changes deck options and
answers "how do I…?" from the built-in help, which also works offline.

It runs with your Kelma account (billed like the kelma.tech assistant), with your own
[OpenRouter](https://openrouter.ai/) key and no Kelma account, or with any OpenAI-compatible endpoint. It asks before
the first request to a service and sends only what a request needs.

### Scheduling: FSRS-6, FSRS-7 and RWKV

- **FSRS-6** is the default, runs on the device, and comes with an optimizer that fits it to your own reviews.
- **FSRS-7** is one switch away. A preview shows how many cards would be due before you apply anything, and you can
  switch back; your review history is kept either way.
- **RWKV** (experimental) is a neural scheduler that runs on your sync server with model weights you supply. On
  Kelma's server the Big model comes with a paid Kelma plan; people who host KelmaSync decide for themselves.

Reviews are stored as a history of answers, and each device works out its schedule from that history, so devices
never overwrite each other's due dates.

<p align="center">
  <img src="docs/images/readme/options.webp" width="100%" alt="Options for a deck: daily limits, desired retention, colour scheme, timers and audio, each with a short explanation of when to change it and the recommended value">
</p>

Every setting says when and why you'd change it, with the recommended value. The basic view shows the essentials;
**Show advanced options** reveals the scheduler, learning steps, display order, presets and the rest.

### Prerequisites

<p align="center">
  <img src="docs/images/readme/prerequisites.webp" width="100%" alt="The Prerequisites dialog for the card “Notes of a C major triad”: a graph with its two prerequisites, “Interval of seven semitones” and “Notes in a major scale”, below it, and the card itself drawn with a dashed border because it is waiting">
</p>

Link a card to the cards it builds on. It waits, out of your daily new cards, until those are answered correctly,
then joins the review. Browse finds waiting cards with `is:waiting`, desktop draws the graph, a deck option turns the
hold-back off, and the links sync and travel with your exports.

### Card design without code

<p align="center">
  <img src="docs/images/readme/note-types.webp" width="100%" alt="The Note types screen: a list of note types, the card designer for the back of a Spanish vocabulary card built from blocks (front, divider, picture, Spanish, example) with style buttons for the selected field, and a live preview on a light card">
</p>

The Note types screen builds card templates from blocks: pick a field, its size, colour and alignment, show it only
when it has content, and watch the preview on a dark or light card. Raw HTML stays available under **Advanced**, and
new note types start from Anki's standard kinds: Basic, reversed, Cloze, Type the answer and Image Occlusion.

<p align="center">
  <img src="docs/images/readme/formatting-rules.webp" width="100%" alt="Formatting rules for a German noun note type: when Gender is der the noun is blue, die red and das green, with a preview of the card “der Tisch” in blue">
</p>

**Formatting rules** colour or style fields by another field's value, such as der blue, die red and das green. Kelma
writes ordinary template markup and CSS, so the colours also show in Anki and on kelma.tech. Fields can also convert
typing as you go, for example Latin letters to Cyrillic, Greek or Hebrew.

### Maths and typed answers

<p align="center">
  <img src="docs/images/readme/maths-typed.webp" width="100%" alt="Two cards: the quadratic formula typeset with MathJax, and a typed answer where 54 was entered for 7 × 8, with the wrong digit marked against the correct 56">
</p>

`\( … \)` and `\[ … \]` are typeset with a bundled MathJax, so maths works offline. `{{type:…}}` fields give you a box
to type in, and the answer side compares what you typed with the answer, as Anki does.

### Your Anki decks, kept intact

- **Import** `.apkg` decks and `.colpkg` collections from current and older Anki versions, with notes, media and
  review history. Notes you already have aren't duplicated.
- **Export** back to `.apkg` or `.colpkg`, to Kelma's JSON format, or to text.
- **Cards render as in Anki:** templates, cloze, image occlusion, `{{tts}}`, audio, right-to-left scripts.
- **Keep using Anki:** the [Kelma add-on](https://kelma.tech/downloads) syncs Anki desktop with the same Kelma
  account, so the same decks and reviews appear in both.

### Sync you can host yourself

Sign in with a Kelma account (free up to 5 GB) and your decks, reviews and media sync between your devices and with
kelma.tech, Kelma Immersion and the Anki add-on. Or point the app at your own KelmaSync server; see
[Self-hosting](#self-hosting). Nothing requires an account: without one, your collection simply stays on the device.

### And the everyday things

<p align="center">
  <img src="docs/images/readme/stats.webp" width="100%" alt="Stats: today's reviews, 90% recall over 5,603 reviews, a 22-day streak, and a review heatmap for the last year">
</p>

Stats with a heatmap, streaks, true retention and upcoming reviews; Browse with Anki-style search; an editor with
formatting and attachments; card flags, marks, burying and due dates; and, on desktop, a ⌘/Ctrl+K command palette and
[plugins](docs/PLUGIN_SYSTEM.md). With the [KelmaConnect](https://github.com/jdmc43/kelma-connect) plugin, tools made
for Anki-Connect, such as asbplayer and Yomitan, add cards to Kelma Review.

<p align="center">
  <img src="docs/images/readme/phones.webp" width="100%" alt="Four phone screens: the deck list and a Spanish card on an iPhone, and the deck list and another Spanish card on an Android phone">
</p>

The phone apps are built from the same code with touch-first layouts; tapping the left or right side of the card
answers Forgot or Normal.

## Quick start

1. [Download](#download) the app and open it. It asks **How do you want to start?**

   <p align="center">
     <img src="docs/images/readme/first-run.webp" width="49%" alt="First run: “How do you want to start?” with three choices: I use Anki, I make cards in Kelma Immersion, and I'm new to flashcards">
     <img src="docs/images/readme/guided-review.webp" width="49%" alt="The guided first review on the real reviewer: step 2 of 5, “How well did you remember?”, explaining the four answer buttons">
   </p>

2. **Coming from Anki?** In Anki, use File › Export to make a `.apkg` (one deck) or `.colpkg` (everything), then
   choose **I use Anki › Import a file**. Your decks appear with their history.
3. **New to flashcards?** Choose **I'm new to flashcards** for a short starter deck and a two-minute guided review.
4. **Sync** whenever you like: **Sync** signs you in to a Kelma account, or **Change** next to *Sync server* points
   the app at another KelmaSync server.

<p align="center">
  <img src="docs/images/readme/decks.webp" width="100%" alt="The deck list after importing an Anki package: nested decks with New, Learn and Due counts and a badge for the cards added on this device">
</p>

## Self-hosting

[KelmaSync](https://github.com/jdmc43/kelma-sync) is the open-source (Apache-2.0) server behind Kelma's own sync. It
runs with Docker or from source on PostgreSQL, keeps media on disk or in Cloudflare R2, and has local accounts, so it
needs nothing from Kelma. To use it, choose **Change** next to *Sync server* when signing in and enter its
address; on phones the address must start with `https://`. Each saved account belongs to one server, so a Kelma account
and a self-hosted one can sit side by side on the same device. The app signs in to accounts that already exist on that
server; how they are created is up to whoever runs it. Newer server features, such as FSRS-7 optimization and RWKV, reach Kelma's hosted server before the
open-source release.

## Privacy

Kelma Review keeps your collection on your device and works without an account. When you sign in, your collection
syncs with the KelmaSync server you chose (kelma.tech unless you pick another). The assistant is off until you set it
up; it sends only what a request needs, to the service you chose, and asks first. There are no ads and no third-party
analytics. The full text is the [Kelma Review privacy policy](https://kelmareview.net/privacy).

## Building from source

The build uses a Java 21 toolchain and expects the scheduler library
[kelma-fsrs-v6](https://github.com/jdmc43/kelma-fsrs-v6) next to this checkout (`../kelma-fsrs-v6`), or wherever
`-PkelmaFsrsPath=<path>` points. Native plugin builds also use the host C compiler, Android NDK 28.2/CMake 3.22.1,
and Xcode's iOS toolchain.

```bash
# Shared and desktop tests
./gradlew :shared:jvmTest

# Desktop development runner (stages an isolated runtime before launch)
./scripts/run-desktop-dev.sh

# Direct Gradle task (do not rebuild other tasks while this process is open)
./gradlew :desktopApp:run

# Android emulator (builds, boots/reuses an AVD, installs, and launches)
./scripts/run-android-emulator.sh

# Build the Android APK without launching an emulator
./gradlew :androidApp:assembleDebug

# iOS simulator, entirely from the CLI
./scripts/run-ios-simulator.sh

# Or open the Xcode project
open iosApp/iosApp.xcodeproj
```

The app is Kotlin Multiplatform 2.4 with Compose Multiplatform 1.11, SQLDelight on SQLite, and a Ktor client for the
KelmaSync v2 protocol. Card templates render in each platform's web view (WKWebView, Android WebView, JavaFX WebKit on
desktop). Sync tokens live in the system keychain (iOS and macOS Keychain, Android Keystore, Windows PasswordVault,
Linux Secret Service), never in the database. [`docs/DESIGN.md`](docs/DESIGN.md) describes the architecture.

## Contributing

Bug reports and ideas are welcome in [issues](https://github.com/jdmc43/kelma-review/issues). Pull requests go to the
`rolling` branch; `main` follows releases. Before you start:

- Read [`AGENTS.md`](AGENTS.md) and [`docs/STYLE.md`](docs/STYLE.md): files stay under about 500 lines, Compose
  stays declarative, and behaviour changes come with deterministic tests ([`docs/TESTING.md`](docs/TESTING.md)).
- Kelma Review is a clean-room implementation. Don't copy code from Anki, ForkiCards or other AGPL projects; knowing
  how their file formats work is fine.

## Documents

- [`docs/DESIGN.md`](docs/DESIGN.md): architecture
- [`docs/FSRS_DESIGN.md`](docs/FSRS_DESIGN.md): scheduling
- [`docs/ANKI_INTERCHANGE.md`](docs/ANKI_INTERCHANGE.md): Anki import and export
- [`docs/ASSISTANT.md`](docs/ASSISTANT.md): the assistant
- [`docs/ONBOARDING.md`](docs/ONBOARDING.md): first run, starter deck and guided review
- [`docs/PLUGIN_SYSTEM.md`](docs/PLUGIN_SYSTEM.md): desktop plugins
- [`docs/HELP.md`](docs/HELP.md): the in-app help
- [`docs/TESTING.md`](docs/TESTING.md), [`docs/RELEASE.md`](docs/RELEASE.md), [`docs/STYLE.md`](docs/STYLE.md), [`docs/VISUAL_PARITY.md`](docs/VISUAL_PARITY.md)

## License

The application is licensed under Apache License 2.0. See [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE). Dependencies remain subject to their own permissive licenses and are summarized in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

## Code signing policy

Free code signing provided by [SignPath.io](https://about.signpath.io/), certificate by [SignPath Foundation](https://signpath.org/) (Windows installers). macOS builds are signed with Kelma Tech LLC's Apple Developer ID and notarized by Apple.

- Committers and reviewers: [jdmc43](https://github.com/jdmc43)
- Approvers: [jdmc43](https://github.com/jdmc43)

Every signed release is built from this repository by GitHub Actions and approved for signing by an approver.

Privacy policy: Kelma Review sends data only to the sync server and account service the user signs in to (KelmaSync; kelma.tech unless another server is chosen). See the [Kelma Review privacy policy](https://kelmareview.net/privacy).

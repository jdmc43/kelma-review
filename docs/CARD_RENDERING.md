# Card rendering compatibility: maths, typed answers and formatting rules

Kelma renders Anki cards the same way on every surface that shows them: Kelma Review (desktop JavaFX WebView,
Android WebView, iOS WKWebView, and its plain fallback), the web review on kelma.tech, and Kelma Immersion's
review breaks. This page covers maths, `{{type:}}` cards and formatting rules. Template, cloze, image occlusion
and `{{tts}}` rendering are described in [DESIGN.md](DESIGN.md).

## Maths (MathJax)

Anki decks write maths for MathJax: `\( … \)` inline and `\[ … \]` display. Kelma typesets it with
**MathJax 3.2.2** (Apache-2.0), TeX input and SVG output, bundled with each app and never fetched at review time.

Why MathJax and not KaTeX:

- **Coverage.** Anki 26.x ships MathJax 3.2.2 (`tex-chtml-full`), so decks are written for exactly this TeX
  dialect: mhchem (`\ce`), `\class`, `\cancel`, `\bbox`, `\require`, AMS environments, and MathJax's
  error handling. KaTeX covers less of it (no `\bbox`, `\enclose`, `\require`; `\class` only with `trust`).
- **Static output.** SVG output needs no web fonts, so the same markup works in every WebView and in the
  web review's and Immersion's script-free card frames. KaTeX needs its fonts inside the frame, and JavaFX's
  WebKit does not load KaTeX's WOFF2 fonts (checked: glyphs fall back to Times, `\mathbb` is lost).
- **Size and speed.** MathJax is larger (Kelma Review bundles `tex-svg-full.js`, 2.2 MB; the web review loads
  a 1.8 MB / 640 KB gzip chunk only when a card has maths). It is loaded only for cards with maths and
  typesets a card in a few milliseconds (JavaFX: about 40 ms to load the document, 15–30 ms to typeset).

Settings, as Anki configures its MathJax: only `\( \)` and `\[ \]` are delimiters (never `$`), no escapes,
environments or `\ref` outside delimiters, `noerrors` and `mathtools` on, `textmacros` off. TeX errors show
the source in MathJax's error style. Each card starts with fresh TeX state, so one card's `\newcommand` never
reaches the next. Links made with `\href` are plain text (card links are inert in Kelma anyway). Screen
readers get MathJax's hidden MathML.

Where it runs:

| Surface | How |
|---|---|
| Kelma Review (all platforms) | Card documents with maths carry a placeholder for the engine (`CardMathEngine`); the card host swaps in the bundled `tex-svg-full.js` when it loads the document and loads such documents in full. MathJax typesets after the card's own scripts, as Anki does. Until the engine is read (first maths card), maths shows as source. |
| Kelma Review plain fallback | Shows the readable TeX source (`\frac{1}{2}`), with the cloze blank as `[…]`. |
| Web review | `cardMathTypeset.js` (mathjax-full 3.2.2 on a DOM-free adaptor) turns the sanitized card HTML into static SVG outside the frame; the frame still runs no scripts. The frame stays empty, not raw, until the typesetter chunk arrives. |
| Immersion review breaks | The same module (copied) typesets in `reviewCardDocument` before the HTML reaches the script-free WebView; the typesetter loads with the first maths card. Checked in the Hermes VM. |

### Where maths is found

Kelma decides what is maths exactly where MathJax does with Anki's settings (`CardMath.regions`, mirrored in
JavaScript): a run of text ends at any tag except `<br>`, `<wbr>` and comments; openers are found anywhere in a
run; inside maths a backslash pairs with the next character and the closing delimiter only counts outside
braces; an opener that never closes is skipped; `code`, `pre`, `script`, `style`, `textarea` and `noscript`
hold no maths. So `\\(x\\)` and `$5` stay text.

### Cloze inside maths

Anki leaves a cloze inside maths uncoloured (`\(x^[...]\)`), which is hard to see. Kelma colours it with TeX,
since HTML inside maths would stop MathJax finding it: `\(x^{{c1::2}}\)` becomes `\(x^{\class{cloze}{[…]}}\)`
on the question and `\(x^{\class{cloze}{2}}\)` on the answer. MathJax's SVG paints in the current colour, so the
note type's `.cloze` colour applies, including `.nightMode .cloze` on dark cards. The braces keep a cloze in a
superscript or fraction in one group. An alignment cell (`&`, `\\`) cannot sit in a group, so a cloze answer
containing one stays uncoloured. A cloze around whole maths (`{{c1::\(\frac12\)}}`) stays an HTML span, and
the SVG takes its colour. Cloze blanks outside maths are `<span class=cloze>[…]</span>`, as in Anki.

Coloured maths (`\color{red}{…}`, `\textcolor{green}{…}`) keeps its colours on light and dark cards.

## Typed answers (`{{type:Field}}`)

Supported: `{{type:Field}}`, `{{type:nc:Field}}` (ignore diacritics) and `{{type:cloze:Field}}` (the card's
cloze answers, separated by `, `). The first typed-answer field on the question counts.

- **Question.** An answer box below the card (Kelma Review: Compose field; web: `<input>`; Immersion:
  `TextInput`). It is app UI rather than part of the card: it keeps the reviewer's keyboard handling and works
  in script-free frames. It is labelled "Type the answer", takes focus when the question appears (phones open
  the keyboard), has autocorrect off, and Enter (or Done) shows the answer. While the box has the keyboard,
  plain keys type: they never answer, reveal or open menus (Ctrl/Cmd shortcuts still work). The answer timer
  runs as usual.
- **Answer.** The comparison replaces the template's `{{type:}}` (one comparison per card, at the last one).
  When it comes from the question through `{{FrontSide}}`, the answer rule moves above it, so the comparison is
  part of the answer.

The comparison is marked the way Anki users know it: `<code id=typeans>` with the typed line, an arrow, and the
correct answer; `typeGood` (right), `typeBad` (wrong or extra, also struck through) and `typeMissed` (missing,
underlined; a `-` per missing character in the typed line). Note type CSS can restyle these classes, as in
Anki. Screen readers get one sentence ("You typed: … Correct answer: …"); the coloured parts are hidden from
them. Rules shared by all surfaces:

- The expected answer is the field's text: media and markup removed, `<br>` and block tags as spaces, entities
  decoded.
- Both texts are NFC; a no-break space is a space; runs of spaces count as one; outer spaces are ignored.
- Case and diacritics count, unless `type:nc:` (then nonspacing marks are ignored).
- A character and its combining marks are one unit, so a vowel sign is never split from its letter.
- Matching takes the longest common run first (on a tie, the earliest in the typed text), then the same on
  each side (Ratcliff/Obershelp). This gives Anki's results for ordinary typos.

## Formatting rules (field-driven formatting)

A note type's **Formatting rules** style fields by another field's value without code: "when **Gender** is
**der**, **Word** is blue". They are stored in the note type (`kelmaFormatting`, synced and conflict-checked
like any note-type edit, ignored by Anki) and **compiled into ordinary template markup and CSS** by
`NotetypeFormatting.compile`, which runs on every note-type save (`CollectionContentEditor.saveNotetype`):

- Every visible reference to a target field is wrapped once:
  `<span class="kelma-fmt kelma-fmt-word" data-kelma-gender="{{text:Gender}}">{{Word}}</span>`. References inside
  tags, `<script>`, `<style>` and comments, sections, `{{type:}}` and `{{tts}}` stay as they are.
- The CSS gets one block between `/* kelma-formatting:begin … */` and `/* kelma-formatting:end */`, one rule per
  value row: `.kelma-fmt-word[data-kelma-gender~="der" i] { color: #2563eb; }` plus `.nightMode`/`.night_mode`
  variants with a lighter colour (named colours are readable at 4.5:1 on light and dark cards; a custom colour
  is lightened for dark cards).
- Attribute selectors instead of class names: any value works (spaces, punctuation, other scripts; CSS-escaped),
  `i` ignores ASCII case (other scripts get their lower, upper and capitalised spellings), an empty field matches
  nothing, "is" also matches one word of the field ("m f") or the word before a no-break space, and "starts
  with" matches a first word (the article of "der Hund") or a prefix ending in punctuation (`l'`, `al-`).
- `{{text:Field}}` is Anki's filter: the field without its HTML (quotes escaped, so it fits in an attribute).
- Compiling strips the previous output first, so it is idempotent; a note type without stored rules (or one that
  lost them on a trip through another app) is left exactly as it is. Clearing every rule removes the markup.

No script is involved, so the rules render in Kelma Review, in the web review's script-free card frame (which
keeps `data-kelma-*` attributes), in Immersion and in Anki after export or sync through the add-on. Rules are
edited on the Note types screen (Styling, above the raw CSS) or in the Formatting rules dialog (Browse › a card ›
Formatting…), with a rendered before/after preview and suggestions from the field's values in your notes, or
proposed by the assistant (`set_formatting_rules`). The Note types screen keeps the generated markup out of the
templates and CSS it shows; renaming or deleting a field updates the rules.

## Shared fixtures

`shared/src/jvmTest/resources/compat/type-answer.v1.json` and `card-math.v1.json` are byte-identical with the
web review's and Immersion's `tests/fixtures` copies (SHA-256 pinned in each repository's tests): typed-answer
comparisons, expected-text extraction, prompts, maths regions, and cloze inside maths. Change all three
together. `field-formatting.v1.json` (a note type with compiled formatting rules and Kelma Review's rendered
cards, regenerated with `KELMA_WRITE_FORMATTING_FIXTURE=1`) is byte-identical with the web review's copy, which
must render the same HTML.

Tests: `CardMathTest`, `TypeAnswerTest`, `CardCompatFixturesTest`, `CardMathDocumentTest` (bundled engine
SHA-256 `a4354ff9…`, document wiring), `DesktopCardMathAcceptanceTest` (JavaFX typesets SVG, cloze colour on the
current scheme, colours, hidden MathML), `TypeAnswerReviewUiTest` (focus, Enter, keys never answer),
`NotetypeFormattingTest` (wrapping, CSS, escaping, idempotence, contrast), `DesktopFormattingRulesAcceptanceTest`
(computed styles in JavaFX WebKit), `FieldFormattingFixtureTest`, `AssistantFormattingTest`, `FieldFormattingUiTest`.

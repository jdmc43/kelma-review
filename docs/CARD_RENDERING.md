# Card rendering compatibility: maths and typed answers

Kelma renders Anki cards the same way on every surface that shows them: Kelma Review (desktop JavaFX WebView,
Android WebView, iOS WKWebView, and its plain fallback), the web review on kelma.tech, and Kelma Immersion's
review breaks. This page covers maths and `{{type:}}` cards. Template, cloze, image occlusion and `{{tts}}`
rendering are described in [DESIGN.md](DESIGN.md).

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

## Shared fixtures

`shared/src/jvmTest/resources/compat/type-answer.v1.json` and `card-math.v1.json` are byte-identical with the
web review's and Immersion's `tests/fixtures` copies (SHA-256 pinned in each repository's tests): typed-answer
comparisons, expected-text extraction, prompts, maths regions, and cloze inside maths. Change all three
together.

Tests: `CardMathTest`, `TypeAnswerTest`, `CardCompatFixturesTest`, `CardMathDocumentTest` (bundled engine
SHA-256 `a4354ff9…`, document wiring), `DesktopCardMathAcceptanceTest` (JavaFX typesets SVG, cloze colour on the
current scheme, colours, hidden MathML), `TypeAnswerReviewUiTest` (focus, Enter, keys never answer).

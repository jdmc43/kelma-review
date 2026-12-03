# Template fixtures for the card designer

- `anki-stock-notetypes.json`: the note types of a new collection made by the official Anki library
  (name, kind, fields, templates, CSS). Regenerate with `make_stock_notetypes.py` (see its docstring).
- `community-templates.json`: complex templates written for these tests in the style of popular shared decks
  (furigana/kanji/hint/tts filters, typed answers, scripts, toggle buttons, conditional sections, comments,
  raw-text elements, attributes with `>` in quotes, unbalanced and upper-case HTML).

`CardDesignRoundTripTest` checks that every template side survives designer → HTML unchanged, that editing
one block changes only that block, and that markup the designer can't show stays intact as custom HTML.

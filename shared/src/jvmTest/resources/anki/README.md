# Anki package fixtures

These are copies of KelmaSync's `internal/ankiimport/testdata` packages. That directory also holds their
generator (`make_packages.py`, run with the official Anki library) and a README describing what Anki's
importer does with each package.

All three are one collection exported three ways: `current.apkg` (current format, with scheduling),
`legacy.apkg` ("Support older Anki versions") and `current-without-scheduling.apkg`. The collection
has 4 notes and 8 cards: a basic-and-reversed note with media, a cloze, an image occlusion and an
all-options note type. It also has a filtered deck, "Kelma Fixture Filtered", holding every card of
"Kelma Fixture Extra" and "Kelma Fixture::Words" and one card of "Kelma Fixture::Places".

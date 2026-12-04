# Typing conversion per field

A field can convert what you type: `chislo` becomes `число`, `mantha'nw` becomes `μανθάνω`, `k'Atab` becomes
`כָּתַב`, letter by letter as you type, without switching keyboards and without scripts in the template.

- **Where:** the field's settings on the Note types screen (Fields › a field › Typing), or the keyboard button in
  the field's header (Add) or at the end of the field (Browse › Edit, the reviewer's Edit), chooses the field's
  scheme; it is stored in the note type with the field
  (`flds[i].kelmaInput = {"scheme": "ru", "map": {…}}`), so it syncs like any note-type edit, every device and the
  web review convert the same way, and Anki ignores it (it keeps the key in its `other` JSON, and Kelma's import
  reads it back). The web review converts with the field's scheme; choosing one happens in Kelma Review.
- **Bypass:** "Convert as I type" in the same menu switches it off for the editing session (the label is struck
  through), and only single typed characters convert: pasted text, deletions and edits stay exactly as they are,
  so the raw text is always editable. Typing a mark key twice gives the key itself (`a''` → `α'`).
- **How it works:** a scheme maps typed keys to letters. A longer key rewrites what its prefix produced (`c` → ц,
  then `h` turns ц into ч), so typing one character at a time gives the same result as converting the whole
  word. Marks (Greek accents and breathings, Hebrew points) attach to the letter before them and are composed
  (NFC); a new accent replaces the old one. Final letters (ς, ך ם ן ף ץ) follow the end of the word as you type.
  Case follows the typed letters in Russian and Greek; Hebrew, Arabic and the Georgian keyboard use case to
  pick letters. The algorithm is `TypingScheme.kt`; the web runs the same one (`src/utils/fieldTyping.js`) on
  the same data.
- **Custom table:** "Custom table…" adds the learner's own rows (what you type → what appears), on top of a
  built-in scheme or on their own, with a box to try it. At most 300 rows, keys up to 8 characters.

## Built-in schemes

| Scheme | Based on | Examples |
|---|---|---|
| Russian (Cyrillic) | GOST 7.79-2000 system B / ISO 9, plus common translit keys (`w` щ, `''` ъ); ISO 9 letters (č š ž ŝ …) also work | `chislo` число, `shhi` щи, `e'to` это, `s''ezd` съезд |
| Greek (th = θ, accents after the vowel) | ISO 843 / ELOT 743 letters; accents and breathings typed after the vowel (`'` `` ` `` `~` `"` `(` `)` `|`); `t'h` keeps τ and η apart | `mantha'nw` μανθάνω, `a)'nthrwpos` ἄνθρωπος, `psykhh'` ψυχή |
| Ancient Greek (Beta Code) | TLG Beta Code: `q` θ, `c` ξ, `x` χ, `y` ψ, diacritics `) ( / \ = + |`, capitals `*a`, `*)/a` | `manqa/nw` μανθάνω, `tw=|` τῷ, `*(/omhros` Ὅμηρος |
| Hebrew (with niqqud) | Michigan-Claremont-style: `)` א, `(` ע, `x` ח, `T` ט, `sh`/`$` שׁ, `S`/`&` שׂ; points after the letter (`'` dagesh, `a` patah, `A` qamats, `:` sheva, `:a` hataf patah …) | `k'Atab` כָּתַב, `shAlOm` שָׁלוֹם, `yiS:rA)El` יִשְׂרָאֵל |
| Arabic (Buckwalter) | Buckwalter transliteration, with Arabic punctuation for `,` `;` `?` | `kitAb` كِتاب, `muEal~im` مُعَلِّم |
| Georgian (romanisation) | 2002 national romanisation; ejectives with `'` (`k'` კ, `ts'` წ) | `kartuli` ქართული, `ts'q'ali` წყალი |
| Georgian (keyboard layout) | the standard Georgian keyboard (one key per letter) | `qarTuli` ქართული, `wyali` წყალი |

The correspondences are facts of those public conventions, written out for Kelma; no table was copied from
another project. `typing-schemes.v1.json` is generated from the Kotlin tables (`KELMA_WRITE_TYPING_SCHEMES=1`)
and the web review ships a byte-identical copy; each scheme's samples are tested on both sides.

## Chinese, Japanese, Korean

Not covered on purpose: the operating system's input method (Pinyin, Zhuyin, Cangjie, Japanese kana–kanji,
Korean Hangul) is the right tool and works in every Kelma field on every platform. Converting syllables to
characters needs a dictionary and candidate selection, which no small permissive library does well enough to
replace the system input method. A custom table still helps with tone marks (for example `a1` → `ā`).

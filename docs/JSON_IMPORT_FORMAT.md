# JSON import format

Gospel can import any text you prepare as a JSON file (Library → **Import a file**).
This is the exact route for texts whose structure you want to state yourself rather than
have recognised from a PDF, EPUB or Word file, and it is the same format the app uses for
its built-in texts and for **Export as JSON**, so you can export a collection, correct it in
a text editor and import it again.

The format describes a collection of **works** (`books`), each divided into **sections**
(`chapters`: numbered chapters, or odes, homilies, parts, titled sections …), each holding
**blocks** (`verses`: numbered verses, or paragraphs and stanzas without numbers). Version 2
(Gospel 1.3) adds the fields marked *2* below; files of version 1 import unchanged.

Two example files are included and are checked by the automated tests:

- [`example-import.json`](example-import.json) — the full format, showing every field
- [`example-flat.json`](example-flat.json) — the simpler one-entry-per-verse layout

Files must be UTF-8 JSON. Comments and trailing commas are tolerated.

---

## Layout 1: books → chapters → verses (recommended)

```json
{
  "format": "canon-collection",
  "formatVersion": 2,
  "collection": {
    "id": "my-translation-2026",
    "name": "My Translation",
    "abbreviation": "MT",
    "language": "en",
    "edition": "First edition",
    "description": "Where the text comes from, copyright, notes.",
    "source": "my-translation.pdf"
  },
  "books": [
    {
      "name": "Genesis",
      "abbreviation": "Gen",
      "chapters": [
        {
          "number": 1,
          "verses": [
            { "number": 1, "text": "In the beginning, God created the heavens and the earth." },
            { "number": 2, "text": "The earth was formless and empty…" }
          ]
        }
      ]
    }
  ]
}
```

### `collection`

| Field | Required | Meaning |
|---|---|---|
| `name` | **yes** | Name shown in the app. You can change it on the review screen. |
| `id` | no | A stable identifier. If you import the same `id` again later (for example a corrected version after removing the old one), your bookmarks, notes and highlights re-attach automatically. If a collection with this `id` is already installed, the new import is still added as a separate collection. |
| `abbreviation` | no | Short form, e.g. `WEB`. |
| `language` | no | Language code, e.g. `en`, `grc`, `he`. |
| `edition`, `description`, `source` | no | Shown in the Library. |
| `revision` | no | A whole number for the version of the content (1 if absent). Used for the built-in texts: when an app update ships a higher revision, the installed copy's text is replaced in place, keeping annotations, its name and its place in the library. |

`format` and `formatVersion` identify the file; they are optional when importing. (The
identifier `canon-collection` dates from the app's first name and is kept for compatibility.)

### `books[]` — in reading order

| Field | Required | Meaning |
|---|---|---|
| `name` | **yes** | Book name. Must be unique within the collection. Bookmarks and notes refer to books by name, so keep names identical between editions of the same text if you want annotations to carry over. |
| `abbreviation` | no | e.g. `Gen`, `1 Cor`. |
| `chapterLabel` | no | The word used for chapters, e.g. `"Psalm"` (shows "Psalm 23" instead of "Chapter 23"). |
| `author` *2* | no | The work's author, as printed. Shown under the work's name; never filled in by guesswork. |
| `intro` | no | Book introduction, shown collapsed above the first chapter. Blank lines separate paragraphs; a paragraph starting `## ` is a heading; one starting `• ` is a bullet. |
| `chapters` | **yes** | List of chapters. |

### `chapters[]`

| Field | Required | Meaning |
|---|---|---|
| `number` | **yes**, unless `label` is given | Chapter number as printed (a whole number). Numbers need not be consecutive: a selection of psalms can use 3, 4, 5, 6, 11 … |
| `label` *2* | no | The section's heading as printed when it is not a plain chapter number: `"Ode 1."`, `"CHAPTER V."`, `"Introduction"`, `"Homily 3"`. A section with a label but no `number` gets an internal key that is never shown. |
| `kind` *2* | no | What the section is: `"chapter"`, `"ode"`, `"psalm"`, `"homily"`, `"book"`, `"part"`, `"section"`, `"titled"` (a section known only by its title) or `"text"` (an undivided work). References use it: *Odes of Solomon – Ode 1:3*. |
| `level` *2* | no | Nesting: `0` for top-level sections, `1` for a section inside the one before it at level 0 (e.g. *Book II › Chapter 3*), and so on. |
| `numbered` *2* | no | `false` when the section has no printed number (its `number`, if any, is only a key). |
| `page` *2* | no | The page of the source document where the section begins. |
| `title` | no | Shown under the chapter heading (e.g. a psalm's title). |
| `intro` | no | Shown at the top of the chapter (collapsed if long). |
| `summary` | no | Shown after the last verse. Line breaks are kept. |
| `verses` | yes | May be empty (`[]`) for a chapter that has no verses in this edition. |
| `commentary` | no | Footnotes or editor's notes: `{ "from": "2", "to": "3", "text": "…" }`. `to` may be omitted for a single verse. Shown under *Footnotes* when a covered verse is tapped, and collapsed at the end of the chapter. |

### `verses[]` — in reading order

| Field | Required | Meaning |
|---|---|---|
| `number` | no | The verse number as printed. A number (`12`) or a string; a letter may follow (`"12a"`, `"0a"`) for editions that insert lettered verses. **Leave it out for a paragraph or stanza that has no number**: such blocks are shown without a number and referred to by position (*Epistle to Diognetus – Chapter 5 – Paragraph 2*). No number is ever invented. |
| `kind` *2* | no | `"verse"`, `"paragraph"` or `"stanza"`. Defaults to `"verse"` for numbered and `"paragraph"` for unnumbered blocks. |
| `key` *2* | no | Internal identifier, used only when a document prints the same verse number twice in a section (the second becomes e.g. `"6~2"` while still showing `6`). Exported files carry it so that annotations re-attach. |
| `page` *2* | no | The page of the source document. |
| `text` | **yes** | The verse text, exactly as it should be read. For poetry, put each line on its own line using `\n`; the app indents continuation lines and wraps long lines neatly. |
| `heading` | no | A section heading printed before this verse. |
| `marker` | no | A short apparatus printed after the verse in small type, e.g. a cross-reference `"[Lk. 3:1] (A)"`. Not part of the verse text (not copied, not searched). Can be hidden in Settings. |
| `tags` | no | List of short lines printed under the verse in small italics, e.g. `["See also the Introduction"]`. Can be hidden in Settings. |

---

## Layout 2: a flat list of verses

Easier to produce from a spreadsheet or a script. Books and chapters are created in
the order they first appear.

```json
{
  "collection": { "name": "My Gospel Text" },
  "verses": [
    { "book": "John", "chapter": 1, "verse": 1, "text": "In the beginning was the Word…" },
    { "book": "John", "chapter": 1, "verse": 2, "text": "The same was in the beginning with God." }
  ]
}
```

Each entry needs `book`, `chapter`, `verse` and `text`; `heading`, `marker` and `tags`
may be added as above.

---

## What the importer checks

Nothing is added until you have seen the review screen and tapped **Import**.

**Errors** (the import is refused until fixed):
- missing collection name, book name, or text of a verse or paragraph; a chapter with neither a number nor a label
- the same book name twice, the same chapter twice in a book, or the same verse key twice in a chapter
- a printed verse number longer than 16 characters or containing spaces

**Warnings** (shown for you to check; the import is allowed):
- printed verse numbering that skips (e.g. 10 → 12) or goes backwards (only printed numbers are checked)
- numbered chapters out of order, sections without text, a chapter whose first verse is not 1
- commentary that refers to a verse that does not exist (it is skipped)

Importing never changes or replaces an existing collection: a second import of the same
text becomes a separate collection, named e.g. "My Translation (2)".

---

## A work with titled sections and unnumbered paragraphs (version 2)

```json
{
  "formatVersion": 2,
  "collection": { "name": "Apostolic Fathers" },
  "books": [
    {
      "name": "Epistle to Diognetus",
      "chapters": [
        { "label": "CHAPTER I.", "kind": "chapter", "number": 1, "title": "Occasion of the epistle.",
          "verses": [
            { "text": "Since I see thee, most excellent Diognetus, exceedingly desirous to learn …" },
            { "text": "I gladly welcome this thy desire …" }
          ] }
      ]
    },
    {
      "name": "Odes of Solomon",
      "chapterLabel": "Ode",
      "chapters": [
        { "label": "Ode 1.", "kind": "ode", "number": 1,
          "verses": [ { "number": 1, "text": "The Lord is on my head like a crown …", "kind": "stanza" } ] }
      ]
    }
  ]
}
```

The first work's blocks have no `number`: they are shown as paragraphs and referred to as
*Epistle to Diognetus – Chapter 1 – Paragraph 2*. The text above is illustrative only.

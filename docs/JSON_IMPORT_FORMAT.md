# JSON import format

Gospel can import any text you prepare as a JSON file (Library → **Import JSON**).
This is the reliable route for texts that do not convert well from PDF, and it is
the same format the app uses for its built-in texts and for **Export as JSON**, so you
can export a collection, correct it in a text editor and import it again.

Two example files are included and are checked by the automated tests:

- [`example-import.json`](example-import.json) — the full format, showing every field
- [`example-flat.json`](example-flat.json) — the simpler one-entry-per-verse layout

Files must be UTF-8 JSON. Comments and trailing commas are tolerated.

---

## Layout 1: books → chapters → verses (recommended)

```json
{
  "format": "canon-collection",
  "formatVersion": 1,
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

`format` and `formatVersion` identify the file; they are optional when importing. (The
identifier `canon-collection` dates from the app's first name and is kept for compatibility.)

### `books[]` — in reading order

| Field | Required | Meaning |
|---|---|---|
| `name` | **yes** | Book name. Must be unique within the collection. Bookmarks and notes refer to books by name, so keep names identical between editions of the same text if you want annotations to carry over. |
| `abbreviation` | no | e.g. `Gen`, `1 Cor`. |
| `chapterLabel` | no | The word used for chapters, e.g. `"Psalm"` (shows "Psalm 23" instead of "Chapter 23"). |
| `intro` | no | Book introduction, shown collapsed above the first chapter. Blank lines separate paragraphs; a paragraph starting `## ` is a heading; one starting `• ` is a bullet. |
| `chapters` | **yes** | List of chapters. |

### `chapters[]`

| Field | Required | Meaning |
|---|---|---|
| `number` | **yes** | Chapter number as printed (a whole number). Numbers need not be consecutive: a selection of psalms can use 3, 4, 5, 6, 11 … |
| `title` | no | Shown under the chapter heading (e.g. a psalm's title). |
| `intro` | no | Shown at the top of the chapter (collapsed if long). |
| `summary` | no | Shown after the last verse. Line breaks are kept. |
| `verses` | yes | May be empty (`[]`) for a chapter that has no verses in this edition. |
| `commentary` | no | Footnotes or editor's notes: `{ "from": "2", "to": "3", "text": "…" }`. `to` may be omitted for a single verse. Shown under *Footnotes* when a covered verse is tapped, and collapsed at the end of the chapter. |

### `verses[]` — in reading order

| Field | Required | Meaning |
|---|---|---|
| `number` | **yes** | The verse number as printed. A number (`12`) or a string; a letter may follow (`"12a"`, `"0a"`) for editions that insert lettered verses. |
| `text` | **yes** | The verse text, exactly as it should be read. For poetry, put each line on its own line using `\n`; the app indents continuation lines and wraps long lines neatly. |
| `heading` | no | A section heading printed before this verse. |
| `marker` | no | A short apparatus printed after the verse in small type, e.g. a cross-reference `"[Lk. 3:1] (A)"`. Not part of the verse text (not copied, not searched). Can be hidden in Settings. |
| `tags` | no | List of short lines printed under the verse in small italics, e.g. `["Doctrine: …"]`. Can be hidden in Settings. |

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
- missing collection name, book name, chapter number, verse number or verse text
- the same book name twice, the same chapter twice in a book, or the same verse twice in a chapter
- a verse number that is not a number optionally followed by a letter

**Warnings** (shown for you to check; the import is allowed):
- verse numbering that skips (e.g. 10 → 12) or goes backwards
- chapters out of order, empty chapters, a chapter whose first verse is not 1
- commentary that refers to a verse that does not exist (it is skipped)

Importing never changes or replaces an existing collection: a second import of the same
text becomes a separate collection, named e.g. "My Translation (2)".

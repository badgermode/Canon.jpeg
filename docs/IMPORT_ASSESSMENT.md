# Import system: assessment of 1.2.0 and the 1.3.0 design

## 1. What 1.2.0 does

| Area | 1.2.0 |
|---|---|
| Formats | PDF (PdfBox-Android, span-level text with font, size and position) and the app's own JSON. Nothing else. |
| PDF parsing | `PdfStructureParser`: drops repeated headers/footers, finds the body size from lines that carry verse numbers, then requires **verse numbers** (`c:v` labels, superscript, small/bold numbers, or numbers at the start of a line). Chapters come from `Chapter n` / `Psalm n` headings, drop caps, or verse 1 restarting. |
| Validation | `CollectionValidator`: every verse label must match `^\d+[a-z]?$`, chapters need integer numbers, and **"No verses were found" is an error**. |
| Data model | Collection → Book → Chapter(`number: Int`) → Verse(`label`). Annotations are keyed by collection uid + book + chapter number + verse label (no foreign keys, with a text snapshot). |
| Reader, navigation | Title "Book n" or "Psalm n"; pickers are Book → Chapter number grid → Verse grid; every verse shows its label. |
| Search | One collection at a time; results shown as `Book c:v`. |
| Library | Ordered alphabetically by name; no manual ordering. |

## 2. Why documents fail

1. **Verse numbers are mandatory.** Any text without them is either refused ("could not find verse numbers") or rejected by the validator. Paragraphs, stanzas and titled sections have no place in the model.
2. **Only two kinds of chapter heading are known.** `Chapter n`, `Psalm n` (and a few others), or the book-name pattern. "Ode 1.", "CHAPTER IV", "Part One", "Homily 3" or titled sections are not recognised.
3. **Headings are found by size and weight only.** A heading printed in the body size and weight is treated as ordinary text, even when it is centred and stands alone.
4. **Verse numbers must be visually distinct.** They must be raised, small or bold, or begin a line. Inline numbers in running prose are not recognised.
5. **Unplaced text is dropped.** Anything outside a recognised verse is discarded, with only a count in the warnings.
6. **Metadata is trusted.** The PDF's metadata title is used as the book name even when it is junk.

### The Odes of Solomon PDF, run through the 1.2.0 importer (measured, not assumed)

The PDF (20 pages, J. Rendel Harris's translation) prints:
- a title, "THE ODES OF SOLOMON.";
- a translator line;
- 42 centred headings "Ode 1." … "Ode 42." in the body font (Ode 2 reads only "missing.");
- under each Ode, a single run-in paragraph whose verse numbers are printed inline, e.g. "… without Him. 2. They wove …".

The 1.2.0 importer produced:

- **Book named `C:\Users\harvey\Documents\aaaodes.wpd`**, the PDF metadata title, not the printed title.
- **33 chapters instead of 42 Odes.** The "Ode n." headings were not recognised; chapters were inferred wherever a line happened to begin with "1", so "chapter 1" is really Ode 4.
- **47 "verses" in total.** Numbers inside lines were ignored, so whole Odes became one or two verses.
- **131 lines silently dropped**, including Ode 1 and Ode 3 (their first number is written "1."), yet the import was marked as allowed.

The document's own numbering is also irregular, so any parser must cope with it rather than trust it blindly:
- Ode 5 has no 10, Ode 7 no 6, Ode 15 no 3.
- Ode 9 and Ode 38 print the same number twice.
- Ode 42 prints 2 twice and 13 after 14.
- Ode 8 has OCR misprints "l2" and "l3", and Ode 38 has "error 4 anything" (a stray digit inside a sentence).
- Ode 23 opens with an editorial note numbered "1." before its real verse 1.

## 3. Design for 1.3.0

**Keep what works.** The 1.2.0 PDF parser reproduces the bundled Bible PDFs word for word, so it stays as the strategy for PDFs with strong verse markers. Everything else goes through the new pipeline, and existing data is migrated, not rebuilt.

### Data model (additive Room migration 1 → 2)

The four existing levels map onto the requested flexible structure:
- **Collection** (translation, anthology, library item)
- **Work** (the existing book table)
- **Section** (the existing chapter table)
- **Content block** (the existing verse table)

No table is dropped or rebuilt. Only columns are added, with defaults that reproduce 1.2.0 behaviour exactly:

- `collections.sortOrder`: custom library order, initialised to the current (alphabetical) order.
- `books.author`: only when the document itself states it.
- `chapters.label`, `kind`, `level`, `numbered`, `page`:
  - `label` is the printed heading ("Ode 1.", "CHAPTER IV", "Introduction").
  - `kind` is chapter, ode, psalm, homily, part, titled, and so on.
  - `level` is the depth in the hierarchy.
  - `numbered` says whether `number` is printed or only an internal sequence.
  - `page` is the source page.
- `verses.kind`, `printedLabel`, `page`:
  - `kind` is verse, paragraph or stanza.
  - `printedLabel` is the visible reference as printed, null for unnumbered blocks.
- Annotation snapshots gain `sectionLabel`, `blockLabel` and `blockKind`, so a bookmark can be shown as "Odes of Solomon – Ode 1 – Paragraph 3" even after its text is removed.

The three identifiers the brief distinguishes are kept apart:
- `verses.label` is the **internal key**, unique in its section. It is unchanged for existing texts, so every bookmark, note and highlight still resolves.
- `printedLabel` is the **visible reference** from the document.
- The **display label** is computed from the two.

Unnumbered blocks get sequential internal keys, and no verse number is ever shown for them.

### Import pipeline

1. **Detect the format by content** (magic bytes, ZIP manifests, XML root), not by file name.
2. **Use a format-specific extractor** that produces one common document model of headings with levels and prominence, paragraphs, line-broken stanzas, superscript/bold number marks, footnotes and source pages:
   - PDF: layout reader plus the legacy Bible parser.
   - TXT: encoding detection, all line-break conventions.
   - Markdown: commonmark.
   - HTML: jsoup.
   - EPUB: OPF spine order, nav/NCX titles, XHTML via jsoup.
   - DOCX and ODT: XML, styles, footnotes.
   - RTF: own parser for groups, control words, `\uN`, `\'hh`, outline levels.
   - XML: TEI, OSIS, Zefania, or generic.
   - JSON: the app's format.
   - DOC: Word 97–2003 binary via its piece table.
3. **Analyse the structure** with several signals:
   - Heading families: a noun plus Arabic, Roman or written number, repeated in sequence; titled headings.
   - The title and byline before the first section; works where section numbering restarts under a stronger heading; hierarchy where one family nests inside another.
   - Verse numbers, chosen by a cost-based sequence fit per section. It weighs position (paragraph start, after punctuation, before a capital), style (superscript, bold, the section's usual "1."/"1" form) and sequence (gaps, duplicates and misprints cost more than matches), and corrects OCR letter-for-digit errors only where the sequence demands it. Numbers that do not fit (dates, references, "error 4 anything") stay in the text.
   - Footnotes, and a confidence level (High / Medium / Low) with the reasons.
4. **Show a preview and allow corrections before anything is written:**
   - rename the work or a section;
   - change a section's type;
   - split or merge sections;
   - raise or lower a section in the hierarchy;
   - switch between numbered verses and unnumbered paragraphs;
   - merge or split blocks.

   Low confidence asks for review. The write is one transaction; extraction runs in the background with progress and Cancel.

### Reader, navigation, annotations, search, library

- Works with titled sections get **Work → Section** pickers listing section titles. Texts with numbered verses keep Book → Chapter → Verse.
- Unnumbered blocks are shown as paragraphs and stanzas without numbers, and can each be selected, bookmarked, noted and highlighted.
- References adapt: "Luke 2:10", "Odes of Solomon – Ode 1:3", "Odes of Solomon – Ode 1 – Paragraph 3".
- Search can cover **all texts**, with these references and highlighted matches.
- The library gets **long-press drag-and-drop ordering**, stored in the database, with Custom / Alphabetical / Recently added views that never overwrite the custom order. New imports are appended.

### Trade-offs and limitations

- **OCR for scanned PDFs is not included.**
  - ML Kit (the only practical on-device engine) sends usage metrics to Google, which contradicts the app's no-analytics promise.
  - The only Tesseract build reachable from this project's repositories is the 2019 tess-two (Tesseract 3.05). It cannot read the available language data, and native OCR cannot be tested in this environment.
  - Scanned PDFs are detected and refused with an explanation instead of producing a wrong text. The pipeline is format-neutral, so an OCR extractor can be added later without changing the model.
- **DOC (Word 97–2003)** is read for text, paragraphs and heading styles from the piece table. Fast-saved or encrypted files are refused with an explanation.
- **Generic JSON** (shapes other than the app's documented format) is refused with a pointer to the format description, because its structure cannot be inferred reliably.

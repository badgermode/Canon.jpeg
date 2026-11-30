# Extraction report: the supplied PDFs

This documents how the two supplied PDFs were inspected, converted into the app's
built-in texts, and verified. The detailed machine-generated reports are in
[`extraction/true-testament-report.md`](extraction/true-testament-report.md) and
[`extraction/psalter-report.md`](extraction/psalter-report.md); the scripts are in
[`tools/pdf-extraction/`](../tools/pdf-extraction/).

## 1. The files

| File | Pages | Producer | Text layer |
|---|---|---|---|
| `true-testament-v7.6-print-with-greek.pdf` | 579 (432×648 pt) | pdf-lib; Noto Serif Regular/Italic/Bold embedded | Yes, fully selectable Unicode (incl. polytonic Greek) |
| `Marcionite_Psalter-1.pdf` | 80 (A5) | ReportLab; EB Garamond, Cormorant SC, Playfair Display | Yes, fully selectable |

Neither PDF contains scanned pages, so **no OCR was needed**, and no text had to be
reconstructed or guessed.

## 2. What they contain

### True Testament — *The Restored Marcionite Canon*, Seventh Edition (v7.6)

By W. C. Muenchow IV; © 2026 True Testament Publishing; CC BY-NC-ND 4.0.

- Front matter (pages i–xxi): introduction, other reconstructions, reader's guide,
  glossary ("Key Words of Our Faith"), note on the Greek text, contents.
- **11 books**: Evangelion (16 chapters), Galatians (6), 1 Corinthians (16),
  2 Corinthians (13), Romans (14), 1 Thessalonians (5), 2 Thessalonians (3),
  Laodiceans (Ephesians) (6), Colossians (4), Philippians (4), Philemon (1).
- Each book: a title page and introduction; then chapters, each with a "Chapter
  introduction", section headings, verses, a "Chapter summary" stating how many
  authentic verses the chapter has (Attested / Probable), and footnote commentary;
  then an end-of-book essay ("Appendix").
- Each verse is printed as: **`TT c:v`** label, English text, the Orthodox reference
  and attestation mark in small italics (`[Lk. 3:1] (A)`), the Greek verse indented
  beneath, and sometimes a "Doctrine:" mark.
- Back matter: "Doctrines of the True Testament" (a topical index that re-quotes
  verses as `Evangelion 1:1 TT`) and "Patristic Witnesses" (a table of references).

### The Marcionite Psalter

- **53 psalms** in two sections: **Core Psalms** (25: 3, 4, 5, 6, 11, 12, 13, 16, 23,
  31, 32, 34, 36, 39, 55, 56, 57, 62, 63, 71, 88, 91, 103, 130, 139) and **Secondly
  Psalms** (28: 7, 17, 22, 37, 38, 41, 46, 54, 61, 67, 70, 73, 86, 92, 93, 97, 98, 100,
  102, 107, 116, 117, 118, 121, 131, 138, 142, 143).
- Each psalm: heading ("Psalm 3"), title, themes line, one-line description, then the
  verses (World English Bible text) set as poetry.

## 3. How they were converted

Plain text extraction loses the information that tells verse text apart from
headings, cross-references, Greek, footnotes and page furniture. Both PDFs were
therefore read span by span with font, size, colour and position (PyMuPDF), and every
kind of element was identified by its typographic signature, for example:

| True Testament element | Signature |
|---|---|
| Verse label | Noto Serif Bold 10 pt, `TT c:v` |
| Verse text | Regular 10 pt, black |
| Orthodox ref + attestation | Italic 8 pt, grey #666666 |
| Greek | Regular 9.5 pt, #1f1f1f, indented |
| Footnote commentary | Italic 8 pt, #404040, page foot |
| Section heading | Bold 11 pt, centred |
| Chapter heading | Bold 16 pt, "Book - Chapter n" |

Lines are re-ordered by position (the content stream is not always in reading order),
and verse text is joined across lines with single spaces (no verse line in either PDF
ends in a hyphen, so nothing had to be de-hyphenated). Parsing of the True Testament
stops at "Doctrines of the True Testament", so index entries can never be mistaken for
verses.

For the Psalter, poetic line breaks are preserved. A continuation line is either a new
poetic line or the wrapped tail of a long line; the typesetter used a measurably
different line spacing for the two (16.6 pt vs 16.2 pt baseline to baseline; 940 and 20
occurrences), which decides every case on the same page exactly. The 27 continuation
lines that begin a new page were decided by a glyph-width test or by the rule that a
wrapped first line is always set at a different indent; each is listed in the Psalter
report.

### What was imported

- **True Testament**, as two collections: **Evangelion** (1 book, 16 chapters, 558
  verses) and **Letters** (the ten letters of Paul, 72 chapters, 963 verses). For each
  verse: text; section headings; the Orthodox reference + attestation mark (as the verse's
  *marker*); doctrine marks (as *tags*); book and chapter introductions; chapter summaries
  (printed wording, line by line); the 538 footnote commentaries, attached to the verses
  they discuss.
- **Psalter**: verse text with poetic lines; psalm title; themes and description (as the
  chapter introduction). Each section is a book; psalms keep their WEB numbers.

### What was not imported (and why)

Front matter, the end-of-book essays, the "Doctrines" index and the "Patristic
Witnesses" table are editorial reference material rather than scripture text; they
remain in the original PDF. Running headers and page numbers were dropped. The Greek
printed under every verse is recognised by its typography — so it can never be mistaken
for English text — but is not included.

## 4. Verification

1. **Against the edition's own numbers.** Every True Testament chapter prints its
   number of authentic verses and how many are Attested (A) and Probable (P). For all
   88 chapters the extracted verse count *and* the A/P counts match the printed summary
   (table in the detailed report). The total is **1,521**, exactly the number stated in
   the edition's note on the Greek text.
2. **Against a second PDF engine.** Every extracted verse — label, complete text and
   marker — was found verbatim and in reading order in the output of poppler's
   `pdftotext`, an independent implementation: **1,521/1,521** True Testament verses
   (Evangelion 558 + Letters 963) and **766/766** Psalter verses.
3. **Psalter completeness.** Each psalm's verses run 1…n without gaps, and n equals the
   standard WEB verse count for that psalm (total 766).
4. **Structure checks.** No duplicate labels, no empty verses, every chapter starts at
   its first verse, every verse block complete (its Greek line found, though not kept),
   every commentary note points to an existing verse.
5. **Independent re-import.** The app's own PDF importer (a different, generic
   implementation, PdfBox-Android) was run on both PDFs in the test suite and produced
   identical references and identical text for every verse.

## 5. Preserved exactly as printed (checked by eye)

These looked like errors to the automatic checks, were compared with the rendered
pages, and are genuine features of the edition:

- **Galatians 3 has no verse 11**: TT 3:10 is followed by TT 3:12 (printed page 157);
  the chapter has 13 verses (3:1–10, 3:12–14), matching its summary.
- **2 Corinthians 4 opens with verse "0a"** (`[2 Cor. 4:3]`), before 4:1 (printed page
  277); the edition's Patristic Witnesses table also lists it as 4:0a. Its footnote,
  printed "TT 4:0–1", is attached to 4:0a–4:1.
- **46 lettered verses** (e.g. Evangelion 2:25a, 2:25b; 1 Corinthians 11:19a–c) sit
  between their neighbours.
- **2 Corinthians 6, 8 and 9 have no authentic verses**; they are kept as chapters
  with their printed summary ("0 of 18 verses preserved…").

## 6. Items needing manual verification

None outstanding. The only judgement calls were the Psalter line-break decisions at page
boundaries (27 cases, listed in the Psalter report); they affect only where a poetic
line breaks, never the words or verse numbers, and each was checked against the
rendered page.

## 7. Regenerating

```
pip install pymupdf          # and poppler-utils for the cross-check
tools/pdf-extraction/run_all.sh <folder containing the two PDFs>
```

This rewrites `app/src/main/assets/library/*.json` and the reports, then runs the
poppler cross-check.

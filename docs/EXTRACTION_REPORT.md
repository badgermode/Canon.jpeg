# Extraction report: the supplied PDFs

This documents how the supplied PDFs were inspected, converted into the app's built-in
texts, and verified. The detailed machine-generated reports are in
[`extraction/true-testament-report.md`](extraction/true-testament-report.md),
[`extraction/psalter-report.md`](extraction/psalter-report.md) and
[`extraction/bsb-new-testament-report.md`](extraction/bsb-new-testament-report.md); the
scripts are in [`tools/pdf-extraction/`](../tools/pdf-extraction/).

## 1. The files

| File | Pages | Producer | Text layer |
|---|---|---|---|
| `true-testament-v7.6-print-with-greek.pdf` | 579 (432×648 pt) | pdf-lib; Noto Serif Regular/Italic/Bold embedded | Yes, fully selectable Unicode (incl. polytonic Greek) |
| `Marcionite_Psalter-1.pdf` | 80 (A5) | ReportLab; EB Garamond, Cormorant SC, Playfair Display | Yes, fully selectable |
| `bsb.pdf` (Berean Standard Bible) | 1,120 (504×756 pt) | Acrobat PDFMaker 26 for Word; Cambria embedded | Yes, fully selectable, tagged |

None of the PDFs contains scanned pages, so **no OCR was needed**, and no text had to be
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
  beneath, and sometimes a "Doctrine:" mark naming a chapter of the "Doctrines" section.
- Back matter: "Doctrines of the True Testament" (a topical index that re-quotes
  verses as `Evangelion 1:1 TT`) and "Patristic Witnesses" (a table of references).

### The Marcionite Psalter

- **53 psalms** in two sections: **Core Psalms** (25: 3, 4, 5, 6, 11, 12, 13, 16, 23,
  31, 32, 34, 36, 39, 55, 56, 57, 62, 63, 71, 88, 91, 103, 130, 139) and **Secondly
  Psalms** (28: 7, 17, 22, 37, 38, 41, 46, 54, 61, 67, 70, 73, 86, 92, 93, 97, 98, 100,
  102, 107, 116, 117, 118, 121, 131, 138, 142, 143).
- Each psalm: heading ("Psalm 3"), title, themes line, one-line description, then the
  verses (World English Bible text) set as poetry.

### Holy Bible, Berean Standard Bible (Bible Hub print edition)

"Printed 2016, 2020, 2022, 2025, 2026 by Bible Hub"; "This text of God's Word has been
dedicated to the public domain."

- Front matter (title, copyright, contents, preface), the Old Testament (pages 5–860),
  **the New Testament (pages 861–1119, Matthew to Revelation)**, and the Weights and
  Measures tables (page 1120). Printed page numbers equal PDF page numbers.
- Each book starts on a new page under its title. Chapters open with a large drop-cap
  number (except in the one-chapter books Philemon, 2 John, 3 John and Jude); verse 1 is
  unnumbered, later verses carry small raised numbers. The text runs in two justified
  columns, with section headings (often followed by parallel passages in italics),
  poetry and Old Testament quotations set line by line, and footnotes at the foot of
  each page, keyed by letters that restart on every page.

Only the New Testament was taken, as requested: nothing before the Matthew title page and
nothing after Revelation 22:21.

## 3. How they were converted

Plain text extraction loses the information that tells verse text apart from
headings, cross-references, Greek, footnotes and page furniture. The PDFs were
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

| Berean Standard Bible element | Signature |
|---|---|
| Running header | Cambria Bold 10.56 pt, top of page (`862 \| Matthew 1:25`) |
| Book title | Cambria Bold 36 pt |
| Chapter number | Cambria Bold 27 pt drop cap |
| Section heading | Cambria Bold 10.56 pt, then parallel passages in Cambria Italic 10.56 pt |
| Verse number | Cambria Bold 8.04 pt, raised |
| Verse text | Cambria 10.56 pt |
| Footnote marker | Cambria Italic 8.04 pt letter, raised |
| Footnote | page foot: Bold Italic 7.56 pt letter, Bold 7.56 pt verse number, Cambria 8.52 pt text |

Lines are re-ordered by position (the content stream is not always in reading order).
Parsing of the True Testament stops at "Doctrines of the True Testament", so index
entries can never be mistaken for verses.

For the Psalter, poetic line breaks are preserved. A continuation line is either a new
poetic line or the wrapped tail of a long line; the typesetter used a measurably
different line spacing for the two (16.6 pt vs 16.2 pt baseline to baseline; 940 and 20
occurrences), which decides every case on the same page exactly. The 27 continuation
lines that begin a new page were decided by a glyph-width test or by the rule that a
wrapped first line is always set at a different indent; each is listed in the Psalter
report.

For the BSB:

- **Columns and lines.** Each page's left column is read before its right column.
  Poetry, quotations and inscriptions are told apart from prose by their indents (two
  poetry indents, a deeper hanging indent for a long line that wraps, centred capitals
  for inscriptions such as THIS IS JESUS, THE KING OF THE JEWS); their printed line breaks
  are kept as separate lines (354 verses). The letters in Acts 15 and 23 and Revelation 2–3
  are indented prose and are joined as prose.
- **Line-end hyphens.** Unlike the other PDFs, the BSB is hyphenated at line ends with an
  ordinary hyphen, which the PDF does not distinguish from a real one. Each of the 2,082
  breaks was decided from how the same word is printed elsewhere in the 1,120 pages,
  where it is not broken: 1,974 are printed elsewhere as one word (joined), 12 with the
  hyphen (kept: *demon-possessed*, *self-control*, *seventy-two*…). 96 words occur nowhere
  else; 89 are ordinary words and names broken by the typesetter (*Syrophoenician*,
  *believer*, *tentmakers*…) and 7 are compounds whose hyphen is part of the spelling
  (*four-drachma*, *co-heirs*, *well-known*, *double-tongued*, *full-grown*,
  *self-indulgence*, *clear-minded*). Every one is listed in the BSB report.
- **Footnotes.** Markers are removed from the verse text; each footnote is attached to
  the verse whose text carries its marker.

### What was imported

- **True Testament**, as two collections: **Evangelion** (1 book, 16 chapters, 558
  verses) and **Letters** (the ten letters of Paul, 72 chapters, 963 verses). For each
  verse: text; section headings; the Orthodox reference + attestation mark (as the verse's
  *marker*); book and chapter introductions; chapter summaries
  (printed wording, line by line); the 538 footnote commentaries, attached to the verses
  they discuss.
- **Psalter**: verse text with poetic lines; psalm title; themes and description (as the
  chapter introduction). Each section is a book; psalms keep their WEB numbers.
- **BSB**, as one collection, **New Testament (BSB)**: the 27 books from Matthew to
  Revelation, 260 chapters, **7,941 verses**; the 994 section headings (with their
  parallel passages); the 1,311 footnotes (translation notes, manuscript readings, Old
  Testament sources), each attached to its verse.

### What was not imported (and why)

Front matter, the end-of-book essays, the "Doctrines" index and the "Patristic
Witnesses" table are editorial reference material rather than scripture text; they
remain in the original PDF. The 309 "Doctrine:" marks printed under verses point into that
"Doctrines" section, so they are recognised (they can never run into the verse text) but
not exported either (since revision 2 of the files, app version 1.3.1). Running headers and page numbers were dropped. The Greek
printed under every verse is recognised by its typography — so it can never be mistaken
for English text — but is not included. From the BSB PDF, everything outside the New
Testament (front matter, the Old Testament, the Weights and Measures tables) was left out,
as requested.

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
   implementation, PdfBox-Android) was run on the True Testament and Psalter PDFs in the
   test suite and produced identical references and identical text for every verse.
6. **BSB numbering.** Every one of the 260 chapters was compared with the standard
   (KJV) verse numbering (7,957 verses). The only differences are the 16 verses the BSB
   leaves out — Matthew 17:21, 18:11, 23:14; Mark 7:16, 9:44, 9:46, 11:26, 15:28; Luke
   17:36, 23:17; John 5:4; Acts 8:37, 15:34, 24:7, 28:29; Romans 16:24 — and for each the
   script found the footnote on the preceding verse that gives its wording ("BYZ and TR
   include 21 But this kind…"). 7,957 − 16 = **7,941**.
7. **BSB footnotes.** All 1,311 footnote letters in the text and all 1,311 footnotes at
   the page feet pair up one to one, and every footnote's printed verse number equals the
   verse that carries its marker.
8. **BSB, every character accounted for.** poppler's text of pages 861–1119 was matched,
   in reading order, against the extraction: all 994 headings and 7,941 verses (with their
   verse numbers and footnote markers in place), all 1,311 footnotes verbatim, each page's
   exact running header (derived from the extracted verses), the book titles and the
   chapter numbers. Nothing in poppler's output is left unexplained. (Whitespace and
   hyphens are ignored in this comparison; the hyphens are checked by point 9.)
9. **BSB against its published digital text.** As an outside check, the extraction was
   compared word for word with the BSB's own digital text in an earlier revision (2016/2020,
   not shipped with the app). **7,726 of the 7,941 verses are word-for-word identical.**
   The other 215 differ only where the translation itself was revised since (for example
   John 2:4 "what is that to you and to Me?" for "why does this concern us?"); none shows
   text lost, doubled or attached to the wrong verse, and no verse boundary differs. Every
   line-end hyphen decision that can be compared agrees with it; this is how the 7
   compounds that occur nowhere else in the PDF were confirmed.

## 5. Preserved exactly as printed (checked by eye)

These looked like errors to the automatic checks, were compared with the rendered
pages, and are genuine features of the editions:

- **Galatians 3 has no verse 11**: TT 3:10 is followed by TT 3:12 (printed page 157);
  the chapter has 13 verses (3:1–10, 3:12–14), matching its summary.
- **2 Corinthians 4 opens with verse "0a"** (`[2 Cor. 4:3]`), before 4:1 (printed page
  277); the edition's Patristic Witnesses table also lists it as 4:0a. Its footnote,
  printed "TT 4:0–1", is attached to 4:0a–4:1.
- **46 lettered verses** (e.g. Evangelion 2:25a, 2:25b; 1 Corinthians 11:19a–c) sit
  between their neighbours.
- **2 Corinthians 6, 8 and 9 have no authentic verses**; they are kept as chapters
  with their printed summary ("0 of 18 verses preserved…").
- **BSB: the 16 omitted verse numbers** are skipped, as printed (see point 6).
- **BSB: 3 John has 14 verses and Revelation 12 has 17**, as printed. (3 John 14 ends
  "Peace to you. The friends here send you greetings. Greet each of our friends there by
  name."; the BSB's footnote notes that some translators begin a verse 15 there.)
- **BSB: John 7:53–8:11 and Mark 16:9–20** are included, as printed; the footnotes on John
  7:52 and Mark 16:8 say that some early manuscripts do not have them.
- **BSB: punctuation spacing.** Narrow spaces printed in ellipses (". . .") and between
  adjacent quotation marks ("Him.’ ”") are kept as narrow spaces.
- **BSB: one heading carries an invisible glyph** (an extra comma set at under 1 pt in
  "The Barren Fig Tree (Mark 11:12–14, 20–25)", Matthew 21:18); it is not part of the
  visible heading and was dropped.

## 6. Items needing manual verification

None outstanding. The judgement calls were the Psalter line-break decisions at page
boundaries (27 cases, listed in the Psalter report), which affect only where a poetic
line breaks, never the words or verse numbers, and each was checked against the rendered
page; and the BSB line-end hyphens in words printed nowhere else in the PDF (96 cases,
listed in the BSB report), each confirmed against the BSB's digital text.

## 7. Regenerating

```
pip install pymupdf          # and poppler-utils for the cross-check
tools/pdf-extraction/run_all.sh <folder containing the PDFs>
```

This rewrites `app/src/main/assets/library/*.json` and the reports for each PDF present
in the folder (`true-testament-v7.6-print-with-greek.pdf`, `Marcionite_Psalter-1.pdf`,
`bsb.pdf`), then runs the poppler cross-checks.

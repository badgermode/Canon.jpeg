# Gospel

<img src="tools/icon/chi-rho-source.png" width="56" align="right" alt="Chi-Rho">

A private, offline library of sacred texts for Android: read, search, bookmark,
annotate and highlight; open a random verse; keep a daily-verse card on the home
screen; and add new texts at any time — from PDF, EPUB, Word (DOCX and DOC), OpenDocument,
RTF, HTML, Markdown, plain text, XML or JSON — all on the phone, with no account, no network
access, no ads and no tracking. Bibles keep their books, chapters and verses; other works
keep their own structure (odes, homilies, titled chapters, paragraphs and stanzas), and no
verse number is ever invented.

<p>
<img src="docs/screenshots/01-home.png" width="200" alt="Home screen">
<img src="docs/screenshots/02-reader-true-testament.png" width="200" alt="Reading the True Testament">
<img src="docs/screenshots/15-reader-bsb.png" width="200" alt="The Beatitudes in the New Testament (BSB)">
<img src="docs/screenshots/10-reader-dark.png" width="200" alt="Dark theme">
</p>
<p>
<img src="docs/screenshots/16-bsb-footnotes.png" width="200" alt="A verse's footnotes">
<img src="docs/screenshots/05-reader-psalter.png" width="200" alt="A psalm, set as poetry">
<img src="docs/screenshots/12-widget.png" width="300" alt="Daily verse widget">
</p>
<p>
<img src="docs/screenshots/17-import-odes.png" width="200" alt="Import preview of the Odes of Solomon PDF">
<img src="docs/screenshots/18-import-section.png" width="200" alt="Correcting a section before importing">
<img src="docs/screenshots/19-reader-odes.png" width="200" alt="Reading Ode 1 after importing">
<img src="docs/screenshots/21-library-order.png" width="200" alt="The library, arranged by drag and drop">
</p>
<p>
<img src="docs/screenshots/22-home-collections.png" width="200" alt="Collections on the home screen">
<img src="docs/screenshots/23-library-collections.png" width="200" alt="Collections in the Library">
</p>
<p>
<img src="docs/screenshots/30-study-home.png" width="200" alt="The Study home">
<img src="docs/screenshots/31-study-genesis-1.png" width="200" alt="Genesis 1 in Hebrew, word by word">
<img src="docs/screenshots/32-study-word-sheet.png" width="200" alt="A word's meaning, grammar and verses">
<img src="docs/screenshots/35-study-john-1.png" width="200" alt="John 1 in Greek">
</p>

---

## Contents

1. [What it does](#what-it-does)
2. [Built-in texts](#built-in-texts)
3. [Install the APK on your phone](#install-the-apk-on-your-phone)
4. [Build the APK yourself](#build-the-apk-yourself)
5. [Signing and updating](#signing-and-updating)
6. [Using Gospel](#using-gospel)
7. [Adding texts](#adding-texts)
8. [Your data, backups and privacy](#your-data-backups-and-privacy)
9. [The daily-verse widget](#the-daily-verse-widget)
10. [Project structure](#project-structure)
11. [Tests](#tests)
12. [Limitations](#limitations)
13. [Licences](#licences)

---

## What it does

| Area | What you get |
|---|---|
| **Home** | Continue Reading card; your **Collections**, each opening to list its texts (tap one to read it); translation/collection selector; Book, Chapter and Verse selectors (Work, Ode, Paragraph and so on for other texts); Random Verse; Search; links to Bookmarks, Notes, Highlights and Library. |
| **Reading** | Serif typography (system serif, EB Garamond or sans), adjustable size and line spacing, clear verse numbers, section headings, chapter introductions, poetry set line by line, previous/next chapter across books, switch translation without losing your place. Texts without verse numbers are shown as their own paragraphs and stanzas, with sections named as printed (*Ode 1*, *Chapter V*, *Introduction*, *Book II › Chapter 3*). Reading position is remembered. |
| **Verse actions** | Tap a verse, paragraph or stanza: bookmark, add or edit notes, highlight (olive, amber, brown, blue), copy, share. References follow the text's structure: *Luke 2:10*, *Odes of Solomon – Ode 1:3*, *Epistle to Diognetus – Chapter 5 – Paragraph 2*. The text's own footnotes are shown too. |
| **Search** | The text you are reading or all texts, as you type. All words must match (any order); put a phrase in "quotes" to match it exactly. Ignores case, accents and punctuation (works for polytonic Greek too). Results show their structural reference, matches are highlighted; tap to open the passage. |
| **Study** | The Hebrew Bible (Hebrew and Aramaic) and the Greek New Testament, word by word: each original word with a transliteration of its dictionary form and an English gloss (Hebrew rows right to left), and the Berean Standard Bible beneath. Tap a word for its meaning (Strong's), grammar in plain words, how the BSB translates it and the other verses where it occurs. Search by Hebrew or Greek word, transliteration, Strong's number (*G3056*) or English. Bookmarks, notes and highlights work as in the reader. Kept apart from the Library and the main reader. |
| **Random verse** | Every verse of the selected collection is equally likely. Open it in its chapter, or draw another. |
| **Bookmarks / Notes / Highlights** | Lists with reference, collection and text; newest first or by reference (texts in your library order); tap to open; remove/edit/delete. Notes can be long, multi-paragraph, several per verse, and are searchable. |
| **Library** | See installed texts, choose the active one, import a file (any supported format) with a preview you can correct, export any text as JSON, rename, remove. Group texts into **collections** with names of your own (the app starts with *Marcionite texts*: Evangelion and Letters); a text can be in several. Arrange texts by long-press and drag (kept in the database; new imports go to the end), or view them alphabetically or by date added without losing your order; reorder the works inside a text. Reinstall removed built-in texts. Move annotations of a removed text to another one. |
| **Widget** | A resizable "daily verse" card: one verse per calendar day, kept through restarts, refresh button, tap to open the verse. |
| **Backup** | Export bookmarks, notes, highlights, reading position and preferences to a file; restore (merges, never duplicates). |
| **Themes** | Light, dark or follow the system; warm parchment colours, muted browns and olives. |

## Built-in texts

Gospel ships with the texts converted from the PDFs supplied for this project.
They are installed on first launch and are ready immediately.

| Collection | Contents | Verses |
|---|---|---|
| **New Testament (BSB)** | The New Testament of the *Berean Standard Bible*, Matthew to Revelation, as one text with its 27 books separate (260 chapters), from the Bible Hub print edition. With its section headings and its 1,311 footnotes. | 7,941 |
| **Evangelion** | The Evangelion (16 chapters) from *True Testament: The Restored Marcionite Canon*, Seventh Edition (v7.6), W. C. Muenchow IV. | 558 |
| **Letters** | The ten letters of Paul from the same edition: Galatians, 1 & 2 Corinthians, Romans, 1 & 2 Thessalonians, Laodiceans (Ephesians), Colossians, Philippians, Philemon (72 chapters). | 963 |
| **The Marcionite Psalter** | Core Psalms (25) and Secondly Psalms (28), World English Bible text, with each psalm's title, themes and description; psalm numbers as in the WEB. | 766 |

Evangelion and Letters are separate collections, so each can be chosen, searched,
drawn from for a random verse and used for the widget on its own. Both keep the
edition's section headings, the Orthodox cross-reference and attestation mark printed
with each verse (e.g. `[Lk. 3:1] (A)`), book and chapter introductions, chapter summaries
and the verse commentary. The Greek printed in the PDF is not included, and neither are the
"Doctrine:" lines printed under some verses: they refer to the book's "Doctrines of the
True Testament" section, which the app does not include.

The New Testament (BSB) is the Berean Standard Bible exactly as printed from Matthew 1:1
to Revelation 22:21; nothing before Matthew or after Revelation was taken. Its section
headings (with their parallel passages) and its footnotes come with it: tap a verse to see
its footnotes, or open the list at the end of each chapter. Poetry and Old Testament
quotations keep their printed line breaks. The BSB leaves out 16 verses that are absent
from the earliest manuscripts (for example Matthew 17:21 and Acts 8:37) and gives their
wording in a footnote on the verse before, so those verse numbers are skipped, as in print.

How these were extracted and checked is described in
[docs/EXTRACTION_REPORT.md](docs/EXTRACTION_REPORT.md). For the BSB: the verse numbering
was compared chapter by chapter with the standard numbering (all 16 differences are the
omitted verses, each explained by its footnote), and every character printed on the
New Testament pages was accounted for by a second, independent PDF engine. For the True
Testament and the Psalter: every verse was
matched against the counts printed in the edition itself (each True Testament chapter
states its number of verses; the edition states 1,521 in total) and confirmed word for
word with a second, independent PDF engine. Numbering peculiarities of the edition are
kept exactly as printed — for example Galatians 3 has no verse 11, 2 Corinthians 4
begins with a verse labelled `0a`, there are 46 lettered verses such as `2:25a`, and
2 Corinthians 6, 8 and 9 contain no verses in this edition.

## Install the APK on your phone

A ready-built, signed APK is in this repository: **[`apk/Gospel-1.4.0.apk`](apk/Gospel-1.4.0.apk)**
(or build your own — see below). Android 8.0 or newer is required.

1. **Get the APK onto the phone** — either open `apk/Gospel-1.4.0.apk` on GitHub in the
   phone's browser and tap the download button, or download it on a computer and copy
   it across with a USB cable (into *Download*), Nearby Share / Quick Share, or any
   file-transfer method you prefer.
2. **Open it** on the phone, e.g. from the *Files* app → *Downloads*.
3. Android will ask you to **allow installs from this source** (the Files app or
   browser you used). Allow it, go back, and tap **Install**.
4. Play Protect may say it doesn't recognise the developer — that is expected for a
   personal app. Choose **Install anyway**.
5. Open **Gospel**. The first launch takes a few seconds while the built-in library is
   prepared.

To add the widget: long-press an empty part of the home screen → **Widgets** →
**Gospel** → drag **Daily verse** onto the home screen. Resize it as you like.

**Updating from version 1.3.2**: install the new APK over the old one. The database gains two
tables for the Study texts, which are prepared in the background on first start (the Study page
shows the progress); the APK is about 6.5 MB larger because of them. Your texts, collections,
bookmarks, notes, highlights and reading position are not changed.

**Updating from version 1.3.1**: install the new APK over the old one. The database gains two
tables for your collections, and the *Marcionite texts* collection (Evangelion and Letters) is
made on first start; nothing else changes.

**Updating from version 1.3.0**: install the new APK over the old one. On first start,
Evangelion and Letters are corrected in place (the "Doctrine:" lines under 309 verses are
removed); your bookmarks, notes, highlights, reading position, the names you gave the texts
and your library order are all kept.

**Updating from version 1.2.0**: install the new APK over the old one. The database is
upgraded in place on first start: every text, bookmark, note and highlight is kept, your
library keeps the order it had (alphabetical), and reading position, preferences and the
widget are untouched. Texts imported before keep their verse numbers exactly as before.

**Updating from version 1.1.0**: install the new APK over the old one. On first start
the New Testament (BSB) is added to your library (this takes a few seconds once);
everything else — your texts, bookmarks, notes, highlights and reading position — stays
as it was.

**Updating from version 1.0.0** (when the app was called Canon): install the new APK over
the old one. The app is renamed, gets its new icon, and on first start replaces the old
"True Testament" and "True Testament (Greek)" collections with Evangelion and Letters.
Bookmarks, notes and highlights move to the matching collection automatically, and your
reading position is kept.

## Build the APK yourself

Requirements: [Android Studio](https://developer.android.com/studio) (recent version,
2026 or newer). It brings its own JDK and downloads the Android SDK it needs.

1. **Open the project**: *File → Open…* and choose this folder (the one containing
   `settings.gradle.kts`). Let Android Studio finish the Gradle sync. If it offers to
   install a missing SDK platform (API 37.2) or build tools, accept.
2. **Build the APK**: *Build → Generate App Bundles or APKs → Generate APKs*
   (in older versions: *Build → Build Bundle(s) / APK(s) → Build APK(s)*).
   To build the release variant, first choose *Build → Select Build Variant…* →
   `release`.
3. **Find the APK**: Android Studio shows a notification with a *locate* link. The
   files are at
   - `app/build/outputs/apk/release/app-release.apk` (release), or
   - `app/build/outputs/apk/debug/app-debug.apk` (debug).

   Both are signed with the same personal key (see below), so either can be installed.
4. **Transfer and install** as described [above](#install-the-apk-on-your-phone).

From a terminal instead: `./gradlew assembleRelease` (macOS/Linux) or
`gradlew.bat assembleRelease` (Windows), with `ANDROID_HOME` pointing at an Android SDK
(or an `sdk.dir=` line in `local.properties`).

The build targets Android 16 (API 36), compiles against API 37.2 (required by the
current AndroidX libraries) and runs on Android 8.0 (API 26) and newer. Code
shrinking is deliberately off: it cannot be tested on a device here, and a missing
rule would only show up as a crash on the phone.

## Signing and updating

Android only installs an update over an existing app if both are signed with **the
same key**. This project contains a personal key for that purpose (the app's internal ID,
`com.canonlibrary.app`, also never changes — that is why renaming the app to Gospel
did not break updates):

```
keystore/canon-personal.jks        ← the key
keystore/keystore.properties       ← its passwords (read by app/build.gradle.kts)
```

Every build — debug and release, in Android Studio or on the command line — is signed
with it, so **any newer APK installs straight over the old one, keeping all your
data**. Keep a backup copy of the `keystore` folder somewhere safe: if it is lost, a new
build cannot update the installed app (you would have to uninstall, after making a
backup in Settings, and reinstall).

If `keystore/keystore.properties` is missing, the build still works but uses your
computer's standard Android debug key, and the result will *not* update an
installation signed with the personal key.

**To update the app:** build (or receive) the newer APK, open it on the phone and tap
**Update**. Your texts, bookmarks, notes, highlights and settings are kept. It is good
practice to raise `versionCode` (and `versionName`) in `app/build.gradle.kts` for each
release, but an equal version code also installs as an update; only a *lower* one is
refused.

## Using Gospel

- **Continue reading** reopens where you left off (the last verse you tapped, or the
  verse at the top of the screen when you left).
- **Go to**: pick Book, Chapter and Verse and tap **Open**. In the reader, tap the title
  (e.g. *Evangelion 4*) for the same picker. Chapter and verse numbers are exactly the
  text's own (Psalm 3, 4, 5, 6, 11…; verse 25a). For works with named sections the picker
  offers Work › Section (listed by name, nested parts indented) › Verse, or the paragraphs
  of the section by their opening words when it has no verse numbers.
- **Collections**: Gospel starts with one, *Marcionite texts*, holding Evangelion and Letters;
  rename it, change its texts or delete it like any other (a deleted one is not made again). In
  the Library, *New collection* gives a name of your own to a group of texts and lets you tick
  the texts in it; a text's ⋮ → *Collections…* chooses the collections it
  is in. Tap a collection to rename it or change its texts; ⋮ → *Delete collection…* removes the
  collection only, never its texts. On the home screen the *Collections* box lists them by name:
  tap one to show its texts, and a text to open it (where you were reading it, or at its beginning).
  Collections are included in backups.
- **Arrange the library**: in the Library, long-press a text (or drag its ⠿ handle) and
  move it; the order is used everywhere texts are listed. The sort button switches to an
  alphabetical or recently-added view, and back; *Use this order as my custom order* is the
  only thing that replaces your arrangement. ⋮ → *Move up/down* does the same without
  dragging, and ⋮ → *Reorder works…* changes the order of the works inside a text.
- **Switch translation**: the 文A icon in the reader, or *Reading* on the home screen.
  Gospel keeps the same book, chapter and verse when the other text has them.
- **Tap a verse** for its actions. Tap it again (or swipe the panel down) to close.
  Verses with a note show a small note mark; bookmarked verses a small ribbon.
- **Text size, font, line spacing, theme**: the *TT* icon in the reader, or Settings.
  Settings can also hide section headings and verse references/marks for a plainer page.
- **Study**: *Study* on the home screen opens the Hebrew Bible and the Greek New Testament.
  *Open* goes to where you were (or the beginning), *Choose passage* to any book and chapter.
  Tap an original word for its sheet; tap the English verse for bookmarks, notes and highlights.
  The *TT* icon can hide the transliteration or the gloss lines. Study keeps its own place in
  each text and never changes the text or position of the main reader. The first start after
  installing prepares the Study texts in the background (a few seconds).
- **Footnotes**: where a text has footnotes (the BSB's translation and manuscript notes,
  the True Testament's commentary), they appear when you tap a verse, and collapsed at
  the end of each chapter.

## Adding texts

Library → **Import a file**, choose it with the system file picker, and Gospel reads it
**on the phone**. The format is recognised from the file's content:

| Format | How it is read |
|---|---|
| **PDF** (with selectable text) | Bibles with clear verse markers (labels, superscript, small or bold numbers) are read by the verse parser; other PDFs by a layout reader that rebuilds paragraphs and stanzas, removes running headers, footers and page numbers, rejoins words broken over lines and keeps footnotes apart. |
| **EPUB** | Reading order from the spine, headings and their levels from the markup and the table of contents, footnotes linked across chapters. DRM-protected books are refused. |
| **Word** (DOCX, and DOC 97–2003) | Heading styles and outline levels, paragraphs, footnotes and endnotes. |
| **OpenDocument** (ODT), **RTF** | Headings, paragraphs and notes. |
| **HTML**, **Markdown** | Heading hierarchy, paragraphs, poems, superscript verse numbers, footnotes. |
| **Plain text** | Any encoding (UTF-8/16, Windows-1252 …) and line endings; wrapped prose is rejoined, poetry keeps its lines; text converted from paginated documents loses its running heads and page numbers. One verse per line with its reference (*John 3:16 For God …*) is read as books, chapters and verses. |
| **XML** | OSIS and Zefania Bibles exactly as they state their structure; TEI (divisions, line groups, notes, page breaks); other XML as headings and paragraphs. |
| **JSON** | Gospel's own format ([docs/JSON_IMPORT_FORMAT.md](docs/JSON_IMPORT_FORMAT.md)): the exact route when you want to state the structure yourself. |

**Structure is recognised, never assumed.** Gospel looks for a title, works, an author or
translator line, and sections — *Chapter 1*, *CHAPTER I*, *Chapter One*, *I.*, *Ode 1*,
*Psalm 23*, *Homily 1*, *Book II*, *Part One*, *Section 3*, or titled headings recognised
from their typography — including sections nested in parts. It checks whether the text
prints verse numbers, telling them apart from footnote marks, dates, list numbers and page
numbers, and keeps the document's own numbering with its irregularities (a missing or
repeated number is kept as printed and reported). A text without verse numbers is kept as
its own paragraphs and stanzas, with no numbers shown and none invented.

**You see the result before anything is added**: the title, works and sections, whether
verse numbers were found, how many blocks there are, the warnings, and how confident the
recognition is (high, medium or low, with the reasons; when it is low you confirm that you
have checked it). You can correct it: rename the collection, a work or a section; change a
section's type (e.g. Chapter → Ode, for one section or all of that type) or its level; split
or merge sections; start a new work at a section or join a work to the one before; switch a
work between numbered verses and paragraphs; join blocks or split a block where a verse
really begins; remove matter such as a table of contents; and undo any of it. Reading runs
in the background with progress and can be cancelled. The text is then written in one
transaction: a cancelled or failed import adds nothing. Each import is a new, separate
collection; the original file is not needed afterwards.

Not supported, with an explanation when tried: scanned PDFs without a text layer (no OCR,
see *Limitations*), DRM-protected EPUBs, password-protected PDFs, and JSON or XML in other
layouts than those listed. Any installed collection can be exported as JSON (Library → ⋮ →
Export as JSON), corrected in a text editor and imported again.

## Your data, backups and privacy

- **Everything stays on the phone.** The app has **no internet permission**, so it
  cannot send anything anywhere. (The only permissions are those the system scheduler
  needs to refresh the widget: run after restart, keep the CPU awake briefly, and see —
  not use — the network state.)
- No account, no registration, no ads, no analytics, no subscriptions, no external
  Bible service.
- Texts, bookmarks, notes and highlights are in a local database; preferences and the
  widget's daily verse in local settings files.
- **Annotations are never tied to a text's survival.** They store their own reference
  and a copy of the verse. If you remove a text, its annotations remain (marked
  *collection removed*) and can be moved to another text in the Library — for example a
  newer edition. Reinstalling a built-in text, or re-importing the same file, re-attaches
  them automatically.
- **Backups**: Settings → **Back up** writes one JSON file with your bookmarks, notes,
  highlights, reading position and preferences. Save it somewhere safe. **Restore**
  merges it into the current data (nothing is deleted; restoring twice adds nothing).
  Android's automatic cloud backup is switched off for this app, so the in-app backup is
  how you keep a copy. Texts you imported can be kept with *Export as JSON*.

## The daily-verse widget

- Shows one random verse from the selected collection for each **calendar day** (your
  phone's local date). The choice is saved, so closing the app or restarting the phone
  doesn't change it.
- A new verse is chosen on the next day. Android does not guarantee background work at
  an exact time (phones save battery by delaying it), so Gospel combines a job shortly
  after midnight, an hourly check, and a check whenever the app is opened, the phone
  restarts or the clock/time zone changes. In practice the new verse appears soon after
  midnight, or as soon as the phone wakes.
- The ↻ button picks a different verse for today. Tapping the card opens the verse in
  the app. Changing the selected translation updates the widget to the same verse in that
  translation where it exists.
- Long verses are shown as fully as the widget size allows; make the widget larger to
  see more.

## Project structure

```
app/src/main/java/com/canonlibrary/app/
  data/            Room database (texts + annotations), repositories, settings (DataStore)
  importer/        DocumentImporter, JSON import/export, validation, the import writer, built-in library
  importer/doc/    format detection and one extractor per format, into a common document model
  importer/analysis/  structure recognition (headings, works, sections, verse numbering), the editable import draft
  importer/pdf/    PDF text extraction (PdfBox-Android), the Bible verse parser
  backup/          backup file format, export and merge-restore
  widget/          daily-verse logic, Glance widget, scheduling (WorkManager)
  ui/              Jetpack Compose screens, navigation, theme
  util/            search normalisation
  study/           the Study texts: installation, words and lexicon, search, morphology decoder
app/src/main/assets/library/   the built-in texts (in the JSON import format)
app/src/main/assets/study/     the Study texts, words and Strong's lexicon (built by tools/study-data)
app/src/test/                  unit, integration and UI tests (Robolectric)
tools/pdf-extraction/          the development-time extraction pipeline (Python)
tools/study-data/              builds the Study data from the Bíblia Interlinear export (Python)
tools/icon/                    the Chi-Rho source image and the icon generator
docs/                          JSON format, extraction report, screenshots, examples
keystore/                      personal signing key (see "Signing and updating")
apk/                           a ready-built release APK
```

Technology: Kotlin, Jetpack Compose with Material 3, Room, DataStore, WorkManager,
Jetpack Glance, PdfBox-Android, jsoup, commonmark-java, Reorderable, kotlinx.serialization. Android Gradle Plugin 9.5,
Kotlin 2.4, Gradle 9.9 (via the wrapper).

## Tests

```
./gradlew testDebugUnitTest
```

The tests run on the JVM (with Robolectric providing Android). Besides the earlier
checks (the built-in library against the editions' own counts, spot-checked verses,
navigation, translation switching, the random verse, search, annotations, backup and
restore, the upgrades from 1.0.0 and 1.1.0, the widget, PDF and JSON import and the main UI
journeys), version 1.3 adds tests on real documents:

| Test | Document | What is checked |
|---|---|---|
| A | Three pages of the Berean Standard Bible PDF (2 John, 3 John, Jude) | Three books found; every verse identical to the verified BSB text (headings kept out of verses, words broken over lines rejoined). |
| B | The BSB's Titus and Philemon as plain text, one verse per line with its reference, and Titus with chapter headings, section headings and inline numbers | Books, chapters and every verse identical; section headings become headings, not verse text. |
| C | The Odes of Solomon PDF (J. Rendel Harris) | 42 odes, once each, in order, with their headings; the document's own verse numbers with its irregularities; nothing numbered that is not numbered in the PDF; every word present and in order compared with an independent extraction (poppler) — the only differences are two verse numbers printed "l2" and "l3"; navigation between odes; annotations with structural references; switching to paragraphs. |
| E | An EPUB with works, chapters and section headings at three heading levels | Two works, chapters, headings and every verse identical. |
| F | Prose without headings (the BSB preface) | One section, its paragraphs and quotations in order, word for word; references by paragraph position. |
| G | The supplied Marcionite Psalter as plain text (poetry, psalms 3, 4, 5, 6, 11 …) | Two parts as works, the 53 psalm numbers and titles, and all 766 verses identical to the verified edition; poem lines kept. |
| H | A 1.2.0 database | Upgraded with every text, bookmark, note and highlight intact and the library order preserved. |
| I | The library screen | Drag by handle and by long press; the order survives a restart; imports go to the end; sort modes do not change the custom order; works reordered inside a collection. |

Version 1.3.1 adds checks that the True Testament carries no "Doctrine:" lines and that an
installed copy is corrected in place with everything personal kept; 1.3.2 adds tests for
collections (making, editing and deleting them, the dialog, the home screen's Collections box
opening a text, backups, and the database upgrade).

Version 1.4.0 adds the Study tab and its tests:

| Test | Data | What is checked |
|---|---|---|
| J | The bundled Study texts, installed as on a phone | Every block and word installed (23,208 Hebrew Bible blocks with 305,516 words; 7,958 Greek New Testament blocks with 137,607 words; 14,204 lexicon entries); hidden from the Library, the reader's pickers and "all texts" search. Genesis 1:1 word by word (Strong's numbers, transliteration, grammar "Preposition + Noun, feminine, singular, absolute"); John 1:1 (λόγος, G3056); Psalm 3's title as its own block, *Psalms 3 – Title*; Daniel 2:4, where the words after "Aramaic" are parsed as Aramaic; John 8:1, which has no Greek counterpart; the verses the BSB leaves out (Matthew 17:21 empty, Romans 16:24 with its Greek). Search by Strong's number, Greek and Hebrew words without accents or points, transliteration and English. Bookmarks and highlights on study blocks, kept through a reinstallation. |
| K | The Study screens | The home screen's Study link, the Study home, Genesis 1 right to left, the word sheet, Psalm 3, Daniel's Aramaic, a bookmark on John 1:1, John 8:1, search by Strong's number, dark theme, Sources and licences; the main reader's text and position untouched. |

The database upgrade to schema 4 (the Study tables) is checked with the earlier upgrades (H).

Test D (the Epistle to Diognetus) is not included: no copy of the text could be obtained
in the development environment. Add `-Proborazzi.test.record=true` to also save
screenshots to `app/build/screenshots/`.

Regenerating the built-in texts from the PDFs: see
[tools/pdf-extraction/README.md](tools/pdf-extraction/README.md).

## Limitations

- **No OCR.** Scanned PDFs (page images without a text layer) are refused with an
  explanation. The OCR engines that run on a phone either send usage data to their maker
  (which this app must not do) or are too unreliable for verse numbers; run such files
  through an OCR program first, then import the result.
- **Structure recognition is heuristic.** It reproduces the test documents exactly, but an
  unusual layout may need corrections on the preview screen — or the JSON route.
- **Word 97–2003 (DOC)** files are read for their text, headings and footnotes; complex
  layouts (text boxes, tables) are read as plain paragraphs.
- **Daily refresh timing** is "soon after midnight", not exactly midnight (see above).

## Licences

- **Evangelion** and **Letters**: from *True Testament*, Seventh Edition (v7.6) © 2026
  True Testament Publishing, licensed CC BY-NC-ND 4.0 (truetestament.org). Included for
  personal, non-commercial use.
- **The Marcionite Psalter**: compiled from the World English Bible (public domain).
- **New Testament (BSB)**: the Berean Standard Bible, produced by Bible Hub and dedicated
  to the public domain (BereanBible.com).
- **Study texts**: Hebrew and Aramaic with morphology from the Open Scriptures Hebrew Bible
  (morphhb, on the Westminster Leningrad Codex), CC BY 4.0; Greek from the SBL Greek New
  Testament, © 2010 Society of Biblical Literature and Logos Bible Software, CC BY 4.0; Greek
  morphology and lemmas from MorphGNT (J. K. Tauber), CC BY-SA 3.0; English verses from the
  Berean Standard Bible (public domain); word glosses and BSB rendering counts from the Bíblia
  Interlinear project, CC BY-SA 4.0; lexicon from James Strong's dictionary (Open Scriptures
  digital edition), CC BY-SA. The glosses are not part of the BSB. The Study data stays under
  CC BY-SA 4.0 if shared. All credits are also in the app, under *Sources and licences*.
- **Noto Serif Hebrew** © 2022 The Noto Project Authors, SIL Open Font License 1.1
  (`app/src/main/assets/licenses/Noto-Serif-Hebrew-OFL.txt`).
- **EB Garamond** © 2010–2012 Georg Duffner, SIL Open Font License 1.1
  (`app/src/main/assets/licenses/EB-Garamond-OFL.txt`).
- **Material Symbols** icons © Google, Apache License 2.0.
- **PdfBox-Android** (Apache PDFBox port), AndroidX, Kotlin libraries, **Reorderable**
  (Calvin Liang): Apache License 2.0.
- **jsoup** © Jonathan Hedley: MIT License. **commonmark-java** © Atlassian and contributors:
  BSD 2-Clause License.

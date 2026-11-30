# Gospel

<img src="tools/icon/chi-rho-source.png" width="56" align="right" alt="Chi-Rho">

A private, offline library of sacred texts for Android: read, search, bookmark,
annotate and highlight; open a random verse; keep a daily-verse card on the home
screen; and add new texts from PDF or JSON files at any time — all on the phone,
with no account, no network access, no ads and no tracking.

<p>
<img src="docs/screenshots/01-home.png" width="200" alt="Home screen">
<img src="docs/screenshots/02-reader-true-testament.png" width="200" alt="Reading the True Testament">
<img src="docs/screenshots/15-reader-bsb.png" width="200" alt="The Beatitudes in the New Testament (BSB)">
<img src="docs/screenshots/10-reader-dark.png" width="200" alt="Dark theme">
</p>
<p>
<img src="docs/screenshots/16-bsb-footnotes.png" width="200" alt="A verse's footnotes">
<img src="docs/screenshots/05-reader-psalter.png" width="200" alt="A psalm, set as poetry">
<img src="docs/screenshots/11-import-review.png" width="200" alt="Reviewing a PDF import">
<img src="docs/screenshots/12-widget.png" width="300" alt="Daily verse widget">
</p>

---

## Contents

1. [What it does](#what-it-does)
2. [Built-in texts](#built-in-texts)
3. [Install the APK on your phone](#install-the-apk-on-your-phone)
4. [Build the APK yourself](#build-the-apk-yourself)
5. [Signing and updating](#signing-and-updating)
6. [Using Gospel](#using-gospel)
7. [Adding texts (PDF and JSON)](#adding-texts-pdf-and-json)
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
| **Home** | Continue Reading card; translation/collection selector; Book, Chapter and Verse selectors; Random Verse; Search; links to Bookmarks, Notes, Highlights and Library. |
| **Reading** | Serif typography (system serif, EB Garamond or sans), adjustable size and line spacing, clear verse numbers, section headings, chapter introductions, poetry set line by line, previous/next chapter across books, switch translation without losing your place. Reading position (collection, book, chapter, verse) is remembered. |
| **Verse actions** | Tap a verse: bookmark, add or edit notes, highlight (olive, amber, brown, blue), copy, share. The text's own footnotes for that verse are shown too. Nothing is permanently on screen. |
| **Search** | Whole collection, as you type. All words must match (any order); put a phrase in "quotes" to match it exactly. Ignores case, accents and punctuation (works for polytonic Greek too). Matches are highlighted; tap to open the passage. |
| **Random verse** | Every verse of the selected collection is equally likely. Open it in its chapter, or draw another. |
| **Bookmarks / Notes / Highlights** | Lists with reference, collection and verse; newest-first or Bible order; tap to open; remove/edit/delete. Notes can be long, multi-paragraph, several per verse, and are searchable. |
| **Library** | See installed texts, choose the active one, import PDF or JSON, export any text as JSON, rename, remove. Reinstall removed built-in texts. Move annotations of a removed text to another one. |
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
with each verse (e.g. `[Lk. 3:1] (A)`), doctrine marks, book and chapter introductions,
chapter summaries and the verse commentary. The Greek printed in the PDF is not included.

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

A ready-built, signed APK is in this repository: **[`apk/Gospel-1.2.0.apk`](apk/Gospel-1.2.0.apk)**
(or build your own — see below). Android 8.0 or newer is required.

1. **Get the APK onto the phone** — either open `apk/Gospel-1.2.0.apk` on GitHub in the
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
  text's own (Psalm 3, 4, 5, 6, 11…; verse 25a).
- **Switch translation**: the 文A icon in the reader, or *Reading* on the home screen.
  Gospel keeps the same book, chapter and verse when the other text has them.
- **Tap a verse** for its actions. Tap it again (or swipe the panel down) to close.
  Verses with a note show a small note mark; bookmarked verses a small ribbon.
- **Text size, font, line spacing, theme**: the *TT* icon in the reader, or Settings.
  Settings can also hide section headings and verse references/marks for a plainer page.
- **Footnotes**: where a text has footnotes (the BSB's translation and manuscript notes,
  the True Testament's commentary), they appear when you tap a verse, and collapsed at
  the end of each chapter.

## Adding texts (PDF and JSON)

Library → **Import PDF** or **Import JSON**, choose a file with the system file
picker, and Gospel reads it **on the phone**. You then see a review screen with the name
(editable), the books, chapters and verses found, and any warnings. Nothing is added
until you tap **Import**; a failed or cancelled import adds nothing. Each import becomes
a new, separate collection — existing texts and annotations are never changed. The
original file is not needed afterwards.

**PDF import** works with PDFs that contain selectable text. It recognises:
- verse numbers printed as labels (`1:1`, `TT 1:1`), superscripts, small or bold
  numbers, or (as a last resort) numbers at the start of lines;
- chapter headings such as *Chapter 3*, *Psalm 23*, *Genesis 3*, *Romans – Chapter 3*,
  large chapter numbers, or (with a warning) verse numbering starting again at 1;
- book titles (large headings), section headings, poetry line breaks;
- and leaves out running headers, page numbers, footnotes, and lines in another script
  printed alongside the main text (e.g. Greek under English).

It was verified on the two supplied PDFs: both import with every reference and every
word identical to the carefully checked built-in versions. It also handles a
conventional two-column Bible layout (tested), and refuses — with an explanation —
scanned PDFs without a text layer, files that are not PDFs, and PDFs without
recognisable verse numbers.

**JSON import** is the reliable alternative for anything PDF conversion cannot do. The
format is simple and documented in [docs/JSON_IMPORT_FORMAT.md](docs/JSON_IMPORT_FORMAT.md),
with two example files in `docs/`. Any installed collection can be exported in the same
format (Library → ⋮ → Export as JSON), corrected in a text editor and imported again.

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
  importer/        JSON import/export, validation, the import writer, built-in library
  importer/pdf/    PDF text extraction (PdfBox-Android) and structure detection
  backup/          backup file format, export and merge-restore
  widget/          daily-verse logic, Glance widget, scheduling (WorkManager)
  ui/              Jetpack Compose screens, navigation, theme
  util/            search normalisation
app/src/main/assets/library/   the built-in texts (in the JSON import format)
app/src/test/                  unit, integration and UI tests (Robolectric)
tools/pdf-extraction/          the development-time extraction pipeline (Python)
tools/icon/                    the Chi-Rho source image and the icon generator
docs/                          JSON format, extraction report, screenshots, examples
keystore/                      personal signing key (see "Signing and updating")
apk/                           a ready-built release APK
```

Technology: Kotlin, Jetpack Compose with Material 3, Room, DataStore, WorkManager,
Jetpack Glance, PdfBox-Android, kotlinx.serialization. Android Gradle Plugin 9.5,
Kotlin 2.4, Gradle 9.9 (via the wrapper).

## Tests

```
./gradlew testDebugUnitTest
```

58 tests run on the JVM (with Robolectric providing Android), covering: the built-in
library against the editions' own counts; spot-checked verses (including the BSB's
headings, poetry, footnotes, whole words at line ends and the verses it gives only in
footnotes); numbering peculiarities; no duplicate or empty verses; chapter navigation across books;
translation switching; statistical uniformity of the random verse; search; bookmarks,
notes and highlights; orphaned annotations and moving them; re-attachment on reinstall;
backup and idempotent restore; the upgrade from 1.0.0 (collections replaced,
annotations and reading position carried over); the daily verse across days, restarts
and translation changes; the widget's layout; PDF import of both supplied PDFs (compared word for word),
of a synthetic two-column Bible, and refusal of scanned/invalid/unnumbered files; JSON
import and its error messages; the example files; and the main UI journeys (reading,
annotating, search, random verse, library, settings, dark theme, widget deep link,
importing through the review screen). Add `-Proborazzi.test.record=true` to also save
screenshots to `app/build/screenshots/`.

Regenerating the built-in texts from the PDFs: see
[tools/pdf-extraction/README.md](tools/pdf-extraction/README.md).

## Limitations

- **No OCR.** Scanned PDFs (page images without a text layer) are refused with an
  explanation. OCR of verse numbers is unreliable enough to produce wrong references,
  which this app must not do; run such files through an OCR tool first, or prepare the
  text as JSON.
- **PDF import is heuristic.** It reproduces both supplied PDFs exactly and handles
  common Bible layouts, but unusual layouts may need a look at the warnings on the
  review screen — or the JSON route.
- **Daily refresh timing** is "soon after midnight", not exactly midnight (see above).

## Licences

- **Evangelion** and **Letters**: from *True Testament*, Seventh Edition (v7.6) © 2026
  True Testament Publishing, licensed CC BY-NC-ND 4.0 (truetestament.org). Included for
  personal, non-commercial use.
- **The Marcionite Psalter**: compiled from the World English Bible (public domain).
- **New Testament (BSB)**: the Berean Standard Bible, produced by Bible Hub and dedicated
  to the public domain (BereanBible.com).
- **EB Garamond** © 2010–2012 Georg Duffner, SIL Open Font License 1.1
  (`app/src/main/assets/licenses/EB-Garamond-OFL.txt`).
- **Material Symbols** icons © Google, Apache License 2.0.
- **PdfBox-Android** (Apache PDFBox port), AndroidX, Kotlin libraries: Apache License 2.0.

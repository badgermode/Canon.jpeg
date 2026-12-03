# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

**Gospel** (formerly "Canon"; package `com.canonlibrary.app`) is a private, offline Android reader for sacred
texts: read, search, bookmark, note, highlight, random verse, daily-verse widget, and import of texts from
PDF, EPUB, DOCX, DOC, ODT, RTF, HTML, Markdown, TXT, XML and JSON. Kotlin, Jetpack Compose (Material 3),
Room, DataStore, WorkManager, Glance, PdfBox-Android, jsoup, commonmark, Reorderable. One Gradle module (`:app`).
The README is the user-facing manual (install, features, release notes per version, test overview).

## Commands

```
./gradlew :app:compileDebugKotlin                     # quick compile check
./gradlew :app:testDebugUnitTest                      # all tests (JVM + Robolectric, ~10 min)
./gradlew :app:testDebugUnitTest --tests "com.canonlibrary.app.data.GroupsTest"
./gradlew :app:testDebugUnitTest --tests "com.canonlibrary.app.ui.AppUiTest.readingJourney"
./gradlew :app:testDebugUnitTest -Proborazzi.test.record=true   # also writes app/build/screenshots/*.png
./gradlew :app:assembleRelease                        # app/build/outputs/apk/release/app-release.apk
```

The Android SDK path comes from `local.properties` (`sdk.dir=`), written by the cloud environment's setup
script (platform 37.2, build-tools 37.0.0 under /opt/android-sdk). Results: `app/build/test-results/testDebugUnitTest/*.xml`.

**Release routine** (every version so far): raise `versionCode`/`versionName` in `app/build.gradle.kts`;
update README (APK link, an "Updating from version x" note, test notes); run the full suite; `assembleRelease`;
check with `apksigner verify --print-certs` (certificate SHA-256 must stay `4757d1ba…5160`) and
`aapt2 dump badging` (no INTERNET permission); replace the single `apk/Gospel-<version>.apk` (the previous
APK is removed); copy chosen screenshots to `docs/screenshots/`.

**Built-in texts** are regenerated, never hand-edited: `tools/pdf-extraction/run_all.sh <dir with the PDFs>`
(Python + PyMuPDF + poppler's pdftotext; every verse is cross-checked against poppler; reports go to
`docs/extraction/`). The source PDFs used for tests are in `app/src/test/resources/pdf/`; the full BSB PDF is not in the repo.

## Architecture (the parts that span many files)

**Naming trap.** In code, `CollectionEntity` is an installed *text* (the UI says "text"); `BookEntity` is a *work*,
`ChapterEntity` a *section*, `VerseEntity` a *block*. What the UI calls **Collections** (user-named groups of texts,
1.3.2) are `TextGroupEntity` / `TextGroupMemberEntity` / `GroupRepository`.

**Model: Collection → Work → Section → Block, with three separate identifiers** (`data/db/Entities.kt`):
- `verses.label` is the internal key ("3", "6~2" for a second printed 6, "p1" for an unnumbered paragraph);
  `printedLabel` is the number as printed, **null for unnumbered blocks, which never show a number**;
  the display reference comes from `data/Refs.kt` (e.g. "Luke 2:10", "Odes of Solomon – Ode 1:3",
  "Epistle to Diognetus – Chapter 5 – Paragraph 2"). Never show internal keys; never invent verse numbers.
- `chapters.number` is a key (the printed number when unique); `label`, `kind` (`SectionKind`: chapter, ode,
  psalm, titled, text …), `level` (nesting) and `numbered` describe how it is shown. Plain Bible chapters have `label = null`.
- `seq` columns are collection-wide positions used for navigation, random verse and search order.

**Annotations are not foreign-keyed.** Bookmarks/notes/highlights store `(collectionUid, bookName, chapter,
verseLabel)` plus a snapshot (text, `verseSeq`, `sectionLabel`/`blockLabel`/`blockKind`). Removing a text keeps
them ("orphans", movable in the Library); a text installed again with the same `uid` re-attaches them.
So `uid` stability matters: built-in texts use the JSON `collection.id`; imports use the file's id or
`<format>-<sha256 prefix>`; group members are stored by text `uid` for the same reason.

**Startup** (`AppContainer.start()`, the manual DI root): search re-index if the normaliser changed →
`BundledLibrary.installNew()` (each built-in text once, tracked in DataStore) → `refreshChanged()` (a bundled
file whose `collection.revision` is higher replaces the installed text in place via `LibraryWriter.replaceContent`,
keeping id, name and library position) → `retireReplacedBuiltIns()` (`BundledLibrary.RETIRED`, from the 1.1
split) → `installDefaultGroups()` ("Marcionite texts", once) → `ensureCurrentCollection()`. The UI waits on `ready`.

**Import pipeline** (`importer/`): `DocumentImporter` → `doc/FormatDetector` (by content, not extension) →
one extractor per format in `importer/doc/` → `SourceDocument` (headings/paragraphs with layout signals,
notes) or `preParsed` (JSON, OSIS/Zefania XML, and PDFs with ≥10 strong verse markers, which use the legacy
`pdf/PdfStructureParser`; other PDFs use `doc/PdfLayoutReader`) → `analysis/StructureAnalyzer` (heading
families via `HeadingPatterns`, works, title/byline, per-work verses-vs-paragraphs decision, confidence) with
`Segmenter` + `VerseNumbering` (dynamic-programming fit of printed numbers, irregularities kept and reported) →
`analysis/ImportDraft` (the editable preview: rename, retype, split/merge, levels, numbering switch, undo) →
`toParsed()` → `CollectionValidator` → `LibraryWriter.write` (one transaction; cancel/failure leaves nothing).
UI: `ui/library/ImportScreen.kt`. Scanned PDFs are refused (no OCR, see constraints).

**Ordering.** `collections.sortOrder` is the user's drag-and-drop order; `LibrarySort` (DataStore) only changes
the view. `AppContainer.orderedCollections` is the one list every screen and picker uses (and `textGroups`
lists group members in that order). `LibraryDao.reorderBooks` renumbers book ordinals and chapter/verse `seq`
by first "parking" them at negative values, because those columns have unique indices.

**Database** (`data/db/CanonDatabase.kt`): schema 1 = 1.2.0, 2 = 1.3.0 (flexible structure, sortOrder,
annotation snapshots), 3 = 1.3.2 (collections tables), 4 = Study (`study_words`, `lexicon`). Migrations are additive and never destructive (user
notes live here); schemas are exported to `app/schemas/` and exposed to tests through the **debug** assets
source set (MigrationTestHelper reads them as assets). `canon.db` and the application id must never change.

**Study** (`study/`, `ui/study/`, branch `claude/study-tab`, released in 1.4.0): the interlinear Hebrew Bible and
Greek NT are ordinary collections with `sourceType = "study"` and uids `study-hebrew-bible` / `study-greek-nt`
(BSB as block text), so search, annotations and backups work unchanged. `LibraryRepository.collections` and
"all texts" search exclude them (`allCollections` includes them, used for orphan detection). `StudyLibrary`
installs them from `assets/study` in the background after `ready` (not in tests unless
`TestEnv.container(installStudy = true)` or `installIfNeeded()` is called); a text counts as installed once
its revision is recorded in DataStore, so an interrupted install reruns. Words go to `study_words` (by
`verseId`, so a reinstall rewrites them), the lexicon to `lexicon`. The reader shows study mode for these texts
(`StudyVerseItem`, `WordSheet`); positions are stored per study text (`studyPosition`), never in the main
position/current text. `Nav.reader` pops to the Study home when it is on the stack. Block key `"title"` is a
psalm title (`Refs.unnumberedName` → "Title"). 17 Greek verses have empty BSB text (kept so the numbering stays
whole; Romans 16:24 and Revelation 12:18 have Greek). Transliteration is the lemma's (from the lexicon).

**Other pieces:** `data/SettingsRepository` (DataStore: reader prefs, reading position, current text, sort,
search scope, bundled/default-group bookkeeping); `backup/BackupManager` (JSON of annotations, preferences and
collections; restore merges by uid, idempotent); `widget/` (daily verse, Glance + WorkManager);
`ui/CanonRoot.kt` (NavHost routes); screens get ViewModels via `viewModel { XViewModel(container) }`.

## Constraints that come from the user

- No INTERNET permission, no analytics, nothing leaves the phone (this is why ML Kit OCR was rejected).
- The personal signing key and its passwords are committed on purpose (`keystore/`), as are the texts: updates
  must be signed with the same key to install over the existing app.
- True Testament (Evangelion, Letters) is CC BY-NC-ND: leave out whole elements, don't rewrite the author's
  sentences. Its "Doctrine:" lines were left out in 1.3.1 (revision 2 of those files).
- Test fixtures must be real documents (the user forbade invented samples for the Odes test); the fixtures
  in `app/src/test/resources/` are all real text.
- Code shrinking is off deliberately (it cannot be verified on a device here).

## Testing notes

- `TestEnv.container()` gives an in-memory app; `TestEnv.withLibrary()` also installs the built-in texts
  (and so the default "Marcionite texts" collection).
- Robolectric quirk: with a phone display configured (`@Config(qualifiers = Pixel5/Pixel7)`), any dialog
  containing a text field never becomes idle (`AppNotIdleException`), the Library's Rename dialog included.
  Test such dialogs without device qualifiers (`ui/CollectionDialogTest`) and drive the rest through data.
- On the home screen the "Library" link sits below the Collections box: `performScrollTo()` before clicking.
- Simulated restarts (two containers on the same files) must `cancelAndJoin` the first DataStore scope.
- `ImportFixturesTest` holds tests A–G on real documents (BSB pages, the Odes of Solomon compared word for word
  with poppler, an EPUB, the Psalter as plain text, …); `MigrationTest` (H); `LibraryOrderTest` (I).

## State of the work and open decisions

- All work since the initial commit is on branch `ccr-bccde619-vl0tvj`; `main` still has only the initial
  commit (merging was offered, never requested). Latest release: 1.4.0 (Study tab), on branch `claude/study-tab-bemezp`.
- Study tab built on `claude/study-tab` (tests J `study/StudyDataTest`, K `ui/StudyUiTest`); released as 1.4.0. Possible follow-ups: per-word Greek transliteration of the inflected form.
- Test D (Epistle to Diognetus) was never run: no copy of the text could be fetched here; the user may supply one.
- Waiting on the user: whether to strip the "(Systematic Theology, …)" citations from 372 of the 538
  True Testament footnotes (they point into a part of the book the app leaves out).
- Collections group whole texts; grouping individual books inside texts was offered as an extension.
- Version history: 1.0 Canon (True Testament + Greek) → 1.1 renamed Gospel, Evangelion/Letters split, Greek dropped
  → 1.2 BSB New Testament built in → 1.3.0 import overhaul, structure-aware reader, library ordering
  → 1.3.1 doctrine lines removed → 1.3.2 collections, default "Marcionite texts"
  → 1.4.0 Study tab (interlinear Hebrew Bible and Greek NT).

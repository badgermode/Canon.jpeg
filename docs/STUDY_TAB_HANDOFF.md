# Study tab: handoff for the build session

Repo: github.com/badgermode/Canon.jpeg, branch `claude/study-tab` (based on `ccr-bccde619-vl0tvj`). Run in the
"Canon.jpeg" cloud environment (it has the Android SDK). Read the repo's CLAUDE.md first.
Plan: https://claude.ai/artifact/9waNVN9ERhjr8HwM4bdect

## Already done (commit on the branch)
- `tools/study-data/build_study.py` (+ README) builds, from the Bíblia Interlinear gh-pages export:
  - `app/src/main/assets/study/study-hebrew-bible.json`, `study-greek-nt.json`: canon-collection v2, verse text = BSB.
    Psalm titles are unnumbered blocks with `key: "title"`; Psalms has `chapterLabel: "Psalm"`.
  - `words-hebrew-bible.tsv`, `words-greek-nt.tsv`: `book\tchapter\tblockKey\tword…`, word = 6 fields joined by U+001F:
    original | Strong's key (H123, G123, or particles Hb/Hc/Hd/Hi/Hk/Hl/Hs) | gloss (hyphen-joined multiword) |
    morphology (OSHB codes like `HVqp3fs`, `HR/Ncfsa`; MorphGNT-style like `V-3AAI-S--`) | gloss kind ("" aligned, "l", "r") | Greek lemma.
    A line with no words = no counterpart in the original (28 such blocks).
  - `lexicon.tsv`: key, lemma, transliteration, pronunciation, origin, definition, BSB renderings with counts.
  - `docs/extraction/study-report.md`.

## Peter's decisions
- Data from Bíblia Interlinear (not his EPUB/PDFs). Reuse data, not its code (Svelte/web). Licence CC BY-SA 4.0: credit sources; add a Sources and licences screen.
- Minimalist, same style as the main app. Hebrew Bible and Greek NT as separate entities.
- Each word: original / transliteration / English stacked (Hebrew rows right to left); full BSB verse beneath.
- Tap a word: longer definition with alternative meanings (lexicon + parsed morphology + "translated as" list + other verses).
- Same search, highlights, bookmarks, notes as the main app.
- Defaults (not objected to): "Study" link on the home screen (no tab bar), Christian OT book order, Study texts hidden from Library/main reader.
- Ask Peter before opening a PR, merging, or releasing.

## Remaining steps
1. Schema 4 (additive): study words + lexicon tables; migration test; install the two study texts like built-ins with a "study" marker so they stay out of the Library.
2. Study home and reading screen (Compose), RTL for Hebrew, Noto Serif Hebrew (OFL) font; strip nothing more from data.
3. Word sheet with morphology decoder (Hebrew OSHB + Greek).
4. Search: original word, transliteration, Strong's number (e.g. G3056).
5. Sources and licences screen.
6. Tests on real verses (Gen 1:1, John 1:1, a Psalm title, Daniel Aramaic, John 8:1 no-original), screenshots.

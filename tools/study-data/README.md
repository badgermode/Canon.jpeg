# Study data (development only)

`build_study.py` makes the data of the Study texts (the interlinear Hebrew Bible and Greek
New Testament) from the open data exported by the Bíblia Interlinear project. It is not
part of the app; it is kept so the files in `app/src/main/assets/study/` can be audited or
regenerated. Those files are never edited by hand.

```
git clone -b gh-pages https://github.com/josafams/biblia-interlinear /path/to/bi
python3 -I tools/study-data/build_study.py /path/to/bi .
```

Needs only Python 3. Writes `app/src/main/assets/study/` and `docs/extraction/study-report.md`
(counts, gloss kinds, lexicon coverage, and a verse-by-verse comparison of the New Testament
English text with the built-in BSB New Testament). Exits non-zero if a check fails: verse
numbers that differ between the original and the English, a word without a gloss, a Strong's
number without a lexicon entry, New Testament book names that differ from the built-in BSB.

## Sources and licences

| Layer | Source | Licence |
|---|---|---|
| Hebrew and Aramaic, morphology | Open Scriptures Hebrew Bible (morphhb), Westminster Leningrad Codex | CC BY 4.0 (WLC public domain) |
| Greek | SBL Greek New Testament, © 2010 Society of Biblical Literature and Logos Bible Software | CC BY 4.0 |
| Greek morphology and lemmas | MorphGNT, J. K. Tauber | CC BY-SA 3.0 |
| English verses | Berean Standard Bible | Public domain |
| Word glosses (aligned with the BSB), BSB rendering counts | Bíblia Interlinear project | CC BY-SA 4.0 |
| Lexicon | James Strong's dictionary, Open Scriptures digital edition, via Bíblia Interlinear | CC BY-SA |

Because the glosses and lexicon are CC BY-SA, the files in `assets/study/` stay under
CC BY-SA 4.0 if they are ever shared, with the credits above (also in each collection's
description). The app's own code is not affected.

The English verse text comes from an earlier BSB edition than the 2026 print edition of the
built-in New Testament; the report lists where the two differ (mostly punctuation and small
rewordings).

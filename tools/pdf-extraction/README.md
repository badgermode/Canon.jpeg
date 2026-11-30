# PDF extraction pipeline (development only)

These scripts converted the supplied PDFs into the built-in texts in
`app/src/main/assets/library/`. They are not part of the app and are not needed to
build or use it — the app imports PDFs itself (Library → Import PDF). They are kept so
the built-in texts can be audited or regenerated.

| Script | Purpose |
|---|---|
| `pdfspans.py` | Reads every text span with font, size, colour and position (PyMuPDF). |
| `extract_true_testament.py` | True Testament v7.6 → `true-testament-evangelion.json` + `true-testament-letters.json` (the Greek is recognised so it never leaks into the English, but is not exported), with a chapter-by-chapter check against the printed chapter summaries. |
| `extract_psalter.py` | The Marcionite Psalter → `marcionite-psalter.json`, preserving poetic lines. |
| `extract_bsb_nt.py` | Berean Standard Bible (Bible Hub print edition) → `bsb-new-testament.json`: the New Testament only (Matthew–Revelation, pages 861–1119), with headings, footnotes and poetic lines; line-end hyphens resolved from the rest of the PDF; numbering compared with the standard versification. |
| `crosscheck_poppler.py` | Confirms every extracted verse verbatim with poppler's `pdftotext`; for the BSB, accounts for every character printed on the New Testament pages. |
| `run_all.sh` | Runs everything and writes the reports to `docs/extraction/`. |

```
pip install pymupdf                 # poppler-utils provides pdftotext
./run_all.sh /path/to/folder/with/the/pdfs
```

Expected PDF names: `true-testament-v7.6-print-with-greek.pdf`, `Marcionite_Psalter-1.pdf`
and `bsb.pdf`; each text is regenerated only if its PDF is in the folder. Each extractor
exits non-zero if any check fails. See `docs/EXTRACTION_REPORT.md` for what is checked
and why.

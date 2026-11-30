#!/usr/bin/env bash
# Regenerate the bundled library JSON (and extraction reports) from the two
# supplied PDFs, then cross-check every verse with a second PDF engine.
#
#   tools/pdf-extraction/run_all.sh <dir-containing-the-pdfs>
#
# Requires: python3 with PyMuPDF (pip install pymupdf) and poppler-utils (pdftotext).
set -euo pipefail
SRC="${1:?usage: run_all.sh <dir with the PDFs>}"
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/app/src/main/assets/library"
REPORTS="$ROOT/docs/extraction"
PY="${PYTHON:-python3}"
mkdir -p "$OUT" "$REPORTS"
TT="$SRC/true-testament-v7.6-print-with-greek.pdf"
PS="$SRC/Marcionite_Psalter-1.pdf"
cd "$HERE"
"$PY" extract_true_testament.py "$TT" "$OUT"
"$PY" extract_psalter.py "$PS" "$OUT"
mv "$OUT"/*-report.md "$REPORTS"/
"$PY" crosscheck_poppler.py tt "$TT" "$OUT/true-testament-evangelion.json" "$OUT/true-testament-letters.json"
"$PY" crosscheck_poppler.py psalter "$PS" "$OUT/marcionite-psalter.json"
echo "Library JSON written to $OUT; reports in $REPORTS"

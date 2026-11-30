#!/usr/bin/env bash
# Regenerate the bundled library JSON (and extraction reports) from the supplied
# PDFs, then cross-check every verse with a second PDF engine.
#
#   tools/pdf-extraction/run_all.sh <dir-containing-the-pdfs>
#
# Expected file names (each text is regenerated only if its PDF is present):
#   true-testament-v7.6-print-with-greek.pdf   -> true-testament-evangelion.json, true-testament-letters.json
#   Marcionite_Psalter-1.pdf                   -> marcionite-psalter.json
#   bsb.pdf  (Berean Standard Bible, Bible Hub print edition, 1,120 pages)
#                                              -> bsb-new-testament.json
#
# Requires: python3 with PyMuPDF (pip install pymupdf) and poppler-utils (pdftotext).
set -euo pipefail
SRC="${1:?usage: run_all.sh <dir with the PDFs>}"
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/app/src/main/assets/library"
REPORTS="$ROOT/docs/extraction"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
PY="${PYTHON:-python3}"
mkdir -p "$OUT" "$REPORTS"
TT="$SRC/true-testament-v7.6-print-with-greek.pdf"
PS="$SRC/Marcionite_Psalter-1.pdf"
BSB="$SRC/bsb.pdf"
cd "$HERE"
done_any=0

if [[ -f "$TT" ]]; then
  "$PY" extract_true_testament.py "$TT" "$WORK"
  "$PY" crosscheck_poppler.py tt "$TT" "$WORK/true-testament-evangelion.json" "$WORK/true-testament-letters.json"
  mv "$WORK"/true-testament-*.json "$OUT"/
  done_any=1
else
  echo "skipping the True Testament: $TT not found"
fi

if [[ -f "$PS" ]]; then
  "$PY" extract_psalter.py "$PS" "$WORK"
  "$PY" crosscheck_poppler.py psalter "$PS" "$WORK/marcionite-psalter.json"
  mv "$WORK"/marcionite-psalter.json "$OUT"/
  done_any=1
else
  echo "skipping the Psalter: $PS not found"
fi

if [[ -f "$BSB" ]]; then
  "$PY" extract_bsb_nt.py "$BSB" "$WORK"
  # the .crosscheck.json (text with the footnote markers in place) is only for this check
  "$PY" crosscheck_poppler.py bsb "$BSB" "$WORK/bsb-new-testament.json" "$WORK/bsb-new-testament.crosscheck.json"
  mv "$WORK"/bsb-new-testament.json "$OUT"/
  done_any=1
else
  echo "skipping the Berean Standard Bible: $BSB not found"
fi

mv "$WORK"/*-report.md "$REPORTS"/ 2>/dev/null || true
[[ $done_any == 1 ]] || { echo "no PDFs found in $SRC"; exit 1; }
echo "Library JSON written to $OUT; reports in $REPORTS"

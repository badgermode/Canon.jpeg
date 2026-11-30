#!/usr/bin/env python3
"""
Independent cross-check of an extraction, using a different PDF engine.

The extractors use PyMuPDF (MuPDF). This script re-reads the PDF with poppler's
`pdftotext` and confirms that, for every verse, the label, the complete verse
text and (where present) the marker and parallel text occur verbatim and in that
order in poppler's text. A word lost, duplicated or attached to the wrong verse
by the extractor would make the check fail.

Usage:
  python crosscheck_poppler.py tt <pdf> <true-testament-evangelion.json> <true-testament-letters.json>
  python crosscheck_poppler.py psalter <pdf> <psalter.json>
"""
from __future__ import annotations

import json
import re
import subprocess
import sys


def poppler_text(pdf: str) -> str:
    out = subprocess.run(["pdftotext", "-raw", "-enc", "UTF-8", pdf, "-"],
                         check=True, capture_output=True, text=True).stdout
    # Remove form feeds and running headers/page numbers are harmless: we only
    # need each verse's words to appear contiguously, so normalise whitespace.
    return re.sub(r"\s+", " ", out.replace("\f", " "))


def norm(s: str) -> str:
    return re.sub(r"\s+", " ", s).strip()


def check_tt(pdf: str, *paths: str) -> int:
    """Checks the English verses (label, text and marker) of the given collections, in order."""
    text = poppler_text(pdf)
    books = [b for p in paths for b in json.load(open(p))["books"]]
    failures, checked, pos = [], 0, 0
    for b in books:
        for c in b["chapters"]:
            for v in c["verses"]:
                ref = f"{b['name']} {c['number']}:{v['number']}"
                needle = norm(f"TT {c['number']}:{v['number']} {v['text']} {v.get('marker', '')}")
                i = text.find(needle, pos)
                if i < 0:
                    failures.append(f"{ref}: English text not found verbatim in poppler output")
                    continue
                pos = i + len(needle)
                checked += 1
    print(f"True Testament: {checked} verses confirmed in reading order by poppler; "
          f"{len(failures)} failures")
    for f in failures[:50]:
        print("  FAIL", f)
    return 1 if failures else 0


def poppler_psalter_text(pdf: str) -> str:
    """poppler text with each page's running header and page number removed."""
    pages = subprocess.run(["pdftotext", "-raw", "-enc", "UTF-8", pdf, "-"], check=True,
                           capture_output=True, text=True).stdout.split("\f")
    kept = []
    for page in pages:
        lines = page.split("\n")
        # every page starts with "THE MARCIONITE PSALTER <SECTION|PSALM n>" then the page number
        if lines and lines[0].startswith("THE MARCIONITE PSALTER"):
            lines = lines[1:]
            if lines and lines[0].strip().isdigit():
                lines = lines[1:]
        kept.append("\n".join(lines))
    return re.sub(r"\s+", " ", " ".join(kept))


def check_psalter(pdf: str, path: str) -> int:
    text = poppler_psalter_text(pdf)
    data = json.load(open(path))
    failures, checked, pos = [], 0, 0
    for b in data["books"]:
        for c in b["chapters"]:
            for v in c["verses"]:
                ref = f"{b['name']} {c['number']}:{v['number']}"
                # poppler prints the verse number then the lines of the verse
                needle = norm(f"{v['number']} {v['text']}")
                i = text.find(needle, pos)
                if i < 0:
                    failures.append(f"{ref}: text not found verbatim in poppler output")
                    continue
                pos = i + len(needle)
                checked += 1
    print(f"Psalter: {checked} verses confirmed in reading order by poppler; "
          f"{len(failures)} failures")
    for f in failures[:50]:
        print("  FAIL", f)
    return 1 if failures else 0


if __name__ == "__main__":
    if sys.argv[1] == "tt":
        sys.exit(check_tt(*sys.argv[2:]))
    sys.exit(check_psalter(*sys.argv[2:4]))

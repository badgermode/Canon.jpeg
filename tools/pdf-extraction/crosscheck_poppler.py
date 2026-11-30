#!/usr/bin/env python3
"""
Independent cross-check of an extraction, using a different PDF engine.

The extractors use PyMuPDF (MuPDF). This script re-reads the PDF with poppler's
`pdftotext` and confirms that, for every verse, the label, the complete verse
text and (where present) the marker and parallel text occur verbatim and in that
order in poppler's text. A word lost, duplicated or attached to the wrong verse
by the extractor would make the check fail.

For the Berean Standard Bible the check is stricter: every character poppler
prints on the New Testament pages must be accounted for, in order, by the
extraction (headings, verse numbers, verse text, footnote markers, footnotes) or
by page furniture (running headers, book titles, chapter drop caps).

Usage:
  python crosscheck_poppler.py tt <pdf> <true-testament-evangelion.json> <true-testament-letters.json>
  python crosscheck_poppler.py psalter <pdf> <psalter.json>
  python crosscheck_poppler.py bsb <pdf> <bsb-new-testament.json> <bsb-new-testament.crosscheck.json>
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


def check_bsb(pdf: str, path: str, aid_path: str, first: int = 861, last: int = 1119) -> int:
    """Complete coverage check of the BSB New Testament pages.

    Whitespace and hyphens are ignored on both sides (line-end hyphens are a matter
    of layout; how each was resolved is checked separately in the extraction
    report); every other character must match.
    """
    out = subprocess.run(["pdftotext", "-f", str(first), "-l", str(last), "-raw", "-enc", "UTF-8", pdf, "-"],
                         check=True, capture_output=True, text=True).stdout
    pages = out.split("\f")[: last - first + 1]
    squash = lambda t: re.sub(r"[\s\u00a0\u2009\u202f-]+", "", t)
    data = json.load(open(path))
    aid = json.load(open(aid_path))
    failures: list[str] = []

    # the JSON must be exactly the cross-check text without the marker letters
    for b in data["books"]:
        for c in b["chapters"]:
            for v in c["verses"]:
                ref = f"{b['name']} {c['number']}:{v['number']}"
                a = aid["verses"].get(ref)
                if a is None or re.sub(r"\{[a-z]{1,2}\}", "", a["text"]) != v["text"] or a["heading"] != v.get("heading"):
                    failures.append(f"{ref}: JSON and cross-check text differ")

    # Running headers: an even page shows the first verse that begins on it
    # ("862 | Matthew 1:25"), an odd page the last ("Matthew 4:18 | 863"). Each page's
    # expected header is derived from the extraction and must be present exactly.
    starting: dict[int, list[str]] = {}
    for ref, v in aid["verses"].items():
        starting.setdefault(v["pages"][0], []).append(ref)
    title_pages = {pg for pg, _ in aid["titles"]}
    stream, starts = "", []
    for i, pg in enumerate(pages):
        pno = first + i
        text = squash(pg)
        refs = starting.get(pno, [])
        if refs:
            ref = refs[0] if pno % 2 == 0 else refs[-1]
            header = f"{pno}|{squash(ref)}" if pno % 2 == 0 else f"{squash(ref)}|{pno}"
            k = text.find(header)
            if k >= 0:
                text = text[:k] + text[k + len(header):]
            elif pno not in title_pages:
                failures.append(f"page {pno}: running header {header!r} not found")
        starts.append(len(stream))
        stream += text

    # furniture allowed between body items, per page
    allowed: dict[int, list[str]] = {p: [] for p in range(first, last + 1)}
    for pg, letter, verse, text in aid["footnotes"]:
        allowed[pg].append(squash(letter + verse + text))
    for pg, title in aid["titles"]:
        allowed[pg].append(squash(title))
    for ref, v in aid["verses"].items():
        if ref.endswith(":1") and not v["printed_number"]:
            allowed[v["pages"][0]].append(ref.rsplit(" ", 1)[1].split(":")[0])   # drop cap
    for ref, hidden in aid.get("hidden", []):
        allowed[aid["verses"][ref]["pages"][0]].append(squash(hidden))

    def page_at(pos: int) -> int:
        i = 0
        while i + 1 < len(starts) and starts[i + 1] <= pos:
            i += 1
        return first + i

    used: set[tuple[int, str]] = set()

    def explain(gap: str, p0: int, p1: int, commit: bool = False) -> str:
        """What is left of `gap` after removing the furniture of pages p0..p1."""
        rest, hits = gap, []
        for p, t in sorted(((p, t) for p in range(p0, p1 + 1) for t in allowed[p]),
                           key=lambda pt: len(pt[1]), reverse=True):
            i = rest.find(t)
            if i >= 0:
                rest = rest[:i] + rest[i + len(t):]
                hits.append((p, t))
        if commit and not rest:
            used.update(hits)
        return rest

    def locate(needle: str, pos: int, depth: int = 0):
        """Find `needle` at or after `pos`; it may be interrupted where a page ends (by
        the page's drop caps and footnotes). Returns (start, end) or None."""
        i = stream.find(needle, pos)
        if i >= 0:
            return i, i + len(needle)
        if depth >= 3:
            return None
        # the part before the page break must lie on this page or the next (a parallel
        # passage elsewhere can share a long opening)
        limit = starts[min(page_at(pos) - first + 2, len(starts) - 1)]
        for k in range(len(needle) - 1, 0, -1):
            i = stream.find(needle[:k], pos, limit)
            if i < 0:
                continue
            # the interruption (the end of a page, or a drop cap the PDF draws in the
            # middle of the text) must be fully explained by page furniture; the rest of
            # the verse may also occur inside a footnote first, so try each occurrence
            # (a shorter split is tried when this one fails: the verse's next letter can
            # also be the first letter of the footnotes that follow, "One|a 9 That is")
            start = i + k
            while start < limit:
                nxt = locate(needle[k:], start, depth + 1)
                if nxt is None:
                    break
                j, end = nxt
                if not explain(stream[i + k:j], page_at(i + k), page_at(j)):
                    explain(stream[i + k:j], page_at(i + k), page_at(j), commit=True)
                    return i, end
                start = j + 1
        return None

    items = []
    for ref, v in aid["verses"].items():
        if v["heading"]:
            items.append((ref + " (heading)", squash(v.get("heading_printed") or v["heading"])))
        label = ref.rsplit(":", 1)[1] if v["printed_number"] else ""
        items.append((ref, squash(label + re.sub(r"\{([a-z]{1,2})\}", r"\1", v["text"]))))
    pos, checked, unexplained = 0, 0, []
    for ref, needle in items:
        found = locate(needle, pos)
        if found is None:
            failures.append(f"{ref}: not found in order in poppler's text")
            continue
        i, end = found
        if i > pos:
            rest = explain(stream[pos:i], page_at(pos), page_at(i), commit=True)
            if rest:
                unexplained.append(f"before {ref}: {rest[:120]!r}")
        pos = end
        checked += 1
    tail = explain(stream[pos:], page_at(pos), last, commit=True)
    if tail:
        unexplained.append(f"after the last verse: {tail[:120]!r}")
    for pg, letter, verse, text in aid["footnotes"]:
        if (pg, squash(letter + verse + text)) not in used:
            failures.append(f"page {pg}: footnote {letter} not found verbatim in poppler's text")
    print(f"Berean Standard Bible NT: {checked}/{len(items)} headings and verses confirmed in reading order "
          f"by poppler, with all {len(aid['footnotes'])} footnotes, every running header, book title and "
          f"chapter number accounted for; {len(unexplained)} unexplained characters; {len(failures)} failures")
    for f in (failures + unexplained)[:60]:
        print("  FAIL", f)
    return 1 if failures or unexplained else 0


if __name__ == "__main__":
    if sys.argv[1] == "tt":
        sys.exit(check_tt(*sys.argv[2:]))
    if sys.argv[1] == "bsb":
        sys.exit(check_bsb(*sys.argv[2:5]))
    sys.exit(check_psalter(*sys.argv[2:4]))

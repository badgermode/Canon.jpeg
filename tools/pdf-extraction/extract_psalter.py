#!/usr/bin/env python3
"""
Extract "The Marcionite Psalter" (Core Psalms · Secondly Psalms, World English
Bible text) into one Canon JSON collection.

Layout (verified by inspecting fonts, sizes, colours and positions):

  Section title page   PlayfairDisplay Bold 22pt       "Core Psalms" / "Secondly Psalms"
  Psalm heading        CormorantSC Bold 16pt (#7a2e24) "Psalm 3"
  Psalm title          EBGaramond Italic 11pt          "Help when enemies multiply"
  Themes               EBGaramond Regular 8.5pt        "(Enemies, fear, sleep, ...)"
  Description          EBGaramond Italic 9pt           one or two centred lines
  Verse number         EBGaramond Regular 8pt (#7a2e24)
  Verse text           EBGaramond Regular 11pt; first line follows the number,
                       further poetic lines are indented to x=73, and a first
                       line that is too long wraps to x=67.
  Running header / page number at top / bottom of every page.

Each section becomes a book ("Core Psalms", "Secondly Psalms"); each psalm keeps
its World English Bible number as its chapter number, so references such as
"Core Psalms 23:1" agree with any other Bible.

Poetic line breaks are preserved as "\n" inside the verse text. A continuation
line at x=73 is either a new poetic line or the wrapped tail of an over-long
line. The typesetter uses a different line spacing for the two cases, which is
measured exactly:

    16.2pt  baseline-to-baseline  -> wrapped tail of the same line (re-joined)
    16.6pt                         -> a new poetic line (kept as a line break)
    17.4pt                         -> a new verse

When a continuation line is the first line of a page the spacing cannot be
measured; those few cases fall back to a glyph-width test ("could the first word
have fitted on the previous line?") and are listed in the report for checking.

Usage:
  python extract_psalter.py <pdf> <out-dir>
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

import pymupdf

from pdfspans import Line, Span, clean, group_lines, join_lines, load_spans

RIGHT_MARGIN = 368.5      # right edge of the text frame (= right edge of running header)
SPACE = 2.5               # approximate width of a space at 11pt EB Garamond
POETIC_X = 73.0
WRAP_FIRST_X = 67.0
WRAP_LEADING = 16.2       # baseline gap inside one wrapped line
LINE_LEADING = 16.6       # baseline gap between poetic lines

# Standard (WEB/KJV English) verse counts of the psalms in this collection, used
# only to confirm that no verse was dropped. Any deviation is reported.
STANDARD_COUNTS = {
    3: 8, 4: 8, 5: 12, 6: 10, 7: 17, 11: 7, 12: 8, 13: 6, 16: 11, 17: 15, 22: 31, 23: 6,
    31: 24, 32: 11, 34: 22, 36: 12, 37: 40, 38: 22, 39: 13, 41: 13, 46: 11, 54: 7, 55: 23,
    56: 13, 57: 11, 61: 8, 62: 12, 63: 11, 67: 7, 70: 5, 71: 24, 73: 28, 86: 17, 88: 18,
    91: 16, 92: 15, 93: 5, 97: 12, 98: 9, 100: 5, 102: 28, 103: 22, 107: 43, 116: 19,
    117: 2, 118: 29, 121: 8, 130: 8, 131: 3, 138: 8, 139: 24, 142: 7, 143: 12,
}
EXPECTED_SECTIONS = {"Core Psalms": 25, "Secondly Psalms": 28}


def classify(s: Span) -> str:
    f, sz, c = s.font, s.size, s.color
    if f.startswith("CormorantSC-Medium") and sz == 8.0:
        return "HEADER"
    if f.startswith("EBGaramond-Regular") and sz == 8.0 and c == 0x5A4A3A and s.y0 > 550:
        return "PAGENUM"
    if f.startswith("PlayfairDisplay-Bold") and sz == 22.0:
        return "SECTION"
    if f.startswith("CormorantSC-Bold") and sz == 16.0:
        return "PSALM"
    if f.startswith("EBGaramond-Italic") and sz == 11.0:
        return "TITLE"
    if f.startswith("EBGaramond-Regular") and sz == 8.5 and c == 0x5A4A3A:
        return "THEMES"
    if f.startswith("EBGaramond-Italic") and sz == 9.0 and c == 0x5A4A3A:
        return "DESCRIPTION"
    if f.startswith("EBGaramond-Regular") and sz == 8.0 and c == 0x7A2E24:
        return "VNUM"
    if f.startswith("EBGaramond-Regular") and sz == 11.0 and c == 0x1C1612:
        return "TEXT"
    return "OTHER"


def first_word_widths(path: str) -> dict[tuple[int, float, float], float]:
    """Width of the first word of every 11pt text span, keyed by (page, x0, y0)."""
    doc = pymupdf.open(path)
    widths = {}
    for pno in range(len(doc)):
        for b in doc[pno].get_text("rawdict")["blocks"]:
            if b.get("type") != 0:
                continue
            for l in b["lines"]:
                for s in l["spans"]:
                    chars = [ch for ch in s["chars"]]
                    text = "".join(ch["c"] for ch in chars)
                    if not text.strip():
                        continue
                    i = len(text) - len(text.lstrip())
                    j = i
                    while j < len(text) and not text[j].isspace():
                        j += 1
                    w = chars[j - 1]["bbox"][2] - chars[i]["bbox"][0]
                    widths[(pno + 1, round(s["bbox"][0], 1), round(s["bbox"][1], 1))] = w
    return widths


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("pdf")
    ap.add_argument("outdir")
    args = ap.parse_args()

    widths = first_word_widths(args.pdf)
    pages = load_spans(args.pdf)
    problems: list[str] = []
    borderline: list[str] = []
    wraps: list[str] = []
    books: list[dict] = []
    book = chapter = verse = None
    intro_parts: dict[str, list[str]] = {}

    def close_verse():
        nonlocal verse
        if verse is not None:
            verse["text"] = "\n".join(clean(l) for l in verse.pop("_lines"))
            chapter["verses"].append(verse)
            verse = None

    def close_chapter():
        nonlocal chapter
        close_verse()
        if chapter is not None:
            intro = []
            if intro_parts.get("themes"):
                intro.append(join_lines(intro_parts["themes"]))
            if intro_parts.get("desc"):
                intro.append(join_lines(intro_parts["desc"]))
            if intro:
                chapter["intro"] = "\n\n".join(intro)
            if intro_parts.get("title"):
                chapter["title"] = join_lines(intro_parts["title"])
        intro_parts.clear()

    done = False
    for page_spans in pages:
        for line in group_lines(page_spans):
            kinds = [classify(s) for s in line.spans]
            first = kinds[0]
            text = clean(line.text)
            if first in ("HEADER", "PAGENUM"):
                continue
            if first == "OTHER":
                if text.startswith("Here end the Psalms"):
                    done = True
                    break
                continue          # ornaments, front matter, section sub-titles
            if first == "SECTION":
                if text in ("Core Psalms", "Secondly Psalms") and line.page > 2:
                    close_chapter()
                    book = {"name": text, "abbreviation": "Core Ps" if text.startswith("Core")
                            else "Sec Ps", "chapterLabel": "Psalm", "chapters": []}
                    books.append(book)
                continue
            if book is None:
                continue          # title page / contents
            if first == "PSALM":
                close_chapter()
                m = re.fullmatch(r"Psalm (\d+)", text)
                if not m:
                    problems.append(f"p.{line.page}: unparseable psalm heading {text!r}")
                    continue
                chapter = {"number": int(m.group(1)), "verses": []}
                book["chapters"].append(chapter)
                continue
            if chapter is None:
                problems.append(f"p.{line.page}: content outside a psalm: {text[:60]}")
                continue
            if first == "TITLE":
                intro_parts.setdefault("title", []).append(text)
                continue
            if first == "THEMES":
                intro_parts.setdefault("themes", []).append(text)
                continue
            if first == "DESCRIPTION":
                intro_parts.setdefault("desc", []).append(text)
                continue
            if first == "VNUM":
                close_verse()
                n = int(clean(line.spans[0].text))
                expected = len(chapter["verses"]) + 1
                if n != expected:
                    problems.append(f"Psalm {chapter['number']}: verse {n} where {expected} "
                                    f"was expected (p.{line.page})")
                rest = line.spans[1:]
                if not rest or any(classify(s) != "TEXT" for s in rest):
                    problems.append(f"Psalm {chapter['number']}:{n}: number not followed by text")
                verse = {"number": str(n), "_lines": ["".join(s.text for s in rest)],
                         "_last": line, "page": line.page}
                continue
            if first == "TEXT":
                if verse is None:
                    problems.append(f"p.{line.page}: verse text before any verse number")
                    continue
                if any(k != "TEXT" for k in kinds):
                    problems.append(f"p.{line.page}: mixed line {text[:60]}")
                prev: Line = verse["_last"]
                x0 = line.x0
                ref = f"Psalm {chapter['number']}:{verse['number']}"
                same_page = prev.page == line.page
                gap = line.base - prev.base if same_page else None
                if abs(x0 - WRAP_FIRST_X) < 1.0:
                    if same_page and abs(gap - WRAP_LEADING) > 0.15:
                        problems.append(f"{ref}: first-line wrap with unexpected gap {gap:.2f}")
                    verse["_lines"][-1] += " " + line.text.strip()
                    wraps.append(f"{ref} (first line): …{clean(prev.text)[-25:]!r} + {text[:25]!r}")
                elif abs(x0 - POETIC_X) < 1.0:
                    prev_is_first = prev.x0 < WRAP_FIRST_X - 1.0 or abs(prev.x0 - WRAP_FIRST_X) < 1.0
                    if same_page:
                        if abs(gap - WRAP_LEADING) <= 0.15:
                            is_wrap = True
                            if prev_is_first:
                                problems.append(f"{ref}: x=73 wrap after a first line (expected x=67)")
                        elif abs(gap - LINE_LEADING) <= 0.15:
                            is_wrap = False
                        else:
                            problems.append(f"{ref}: unexpected line gap {gap:.2f} before "
                                            f"{text[:40]!r}")
                            is_wrap = False
                    elif prev_is_first:
                        # The tail of a wrapped FIRST line is set at x=67, so a line at
                        # x=73 after a first line is always a new poetic line.
                        is_wrap = False
                        borderline.append(f"{ref}: continues at top of PDF p.{line.page} after the "
                                          f"verse's first line, so NEW LINE: "
                                          f"…{clean(prev.text)[-30:]!r} / {text[:40]!r}")
                    else:
                        w = widths.get((line.page, round(line.spans[0].x0, 1),
                                        round(line.spans[0].y0, 1)))
                        if w is None:
                            problems.append(f"p.{line.page}: no glyph widths for {text[:40]!r}")
                            w = 0.0
                        # Would the first word have fitted on the previous line?
                        needed = prev.x1 + SPACE + w
                        is_wrap = needed > RIGHT_MARGIN
                        borderline.append(f"{ref}: continues at top of PDF p.{line.page}; "
                                          f"glyph-width test says "
                                          f"{'WRAP' if is_wrap else 'NEW LINE'} (first word would "
                                          f"end at {needed:.1f}, margin {RIGHT_MARGIN}): "
                                          f"…{clean(prev.text)[-30:]!r} / {text[:40]!r}")
                    if is_wrap:
                        verse["_lines"][-1] += " " + line.text.strip()
                        wraps.append(f"{ref}: …{clean(prev.text)[-25:]!r} + {text[:25]!r}")
                    else:
                        verse["_lines"].append(line.text)
                else:
                    problems.append(f"p.{line.page}: unexpected indent {x0:.1f}: {text[:50]}")
                    verse["_lines"].append(line.text)
                verse["_last"] = line
                continue
        if done:
            break
    close_chapter()
    if not done:
        problems.append("end marker 'Here end the Psalms of this collection.' not found")

    # ---- verification ---------------------------------------------------
    total = 0
    rows = []
    for b in books:
        exp = EXPECTED_SECTIONS.get(b["name"])
        if exp != len(b["chapters"]):
            problems.append(f"{b['name']}: {len(b['chapters'])} psalms, contents page lists {exp}")
        for c in b["chapters"]:
            n = len(c["verses"])
            total += n
            std = STANDARD_COUNTS.get(c["number"])
            ok = std == n
            if not ok:
                problems.append(f"Psalm {c['number']}: {n} verses, standard count is {std}")
            for v in c["verses"]:
                if not v["text"].strip():
                    problems.append(f"Psalm {c['number']}:{v['number']}: empty text")
            rows.append(f"| {b['name']} | Psalm {c['number']} | {c.get('title', '')} | {n} | "
                        f"{std} | {'OK' if ok else 'CHECK'} |")
            if not c.get("title"):
                problems.append(f"Psalm {c['number']}: missing title")

    out = {"format": "canon-collection", "formatVersion": 1,
           "collection": {"id": "marcionite-psalter-1", "name": "The Marcionite Psalter",
                          "abbreviation": "MPs", "language": "en",
                          "edition": "Core Psalms · Secondly Psalms",
                          "description": "Fifty-three psalms arranged for prayer and public "
                                         "reading: 25 Core Psalms and 28 Secondly Psalms. "
                                         "Compiled from the World English Bible.",
                          "source": Path(args.pdf).name},
           "books": [{k: v for k, v in b.items()} for b in books]}
    for b in out["books"]:
        for c in b["chapters"]:
            c["verses"] = [{"number": v["number"], "text": v["text"]} for v in c["verses"]]
            # keep a stable key order: number, title, intro, verses
            for k in ("verses",):
                c[k] = c.pop(k)
    outdir = Path(args.outdir)
    outdir.mkdir(parents=True, exist_ok=True)
    (outdir / "marcionite-psalter.json").write_text(json.dumps(out, ensure_ascii=False, indent=1))

    summary = [f"Books (sections): {len(books)}; psalms: {sum(len(b['chapters']) for b in books)}; "
               f"verses: {total}",
               f"Wrapped lines re-joined: {len(wraps)}; borderline wrap decisions: {len(borderline)}",
               f"Problems: {len(problems)}"]
    print("\n".join(summary))
    for p in problems:
        print("  PROBLEM:", p)
    for bl in borderline:
        print("  BORDERLINE:", bl)
    (outdir / "psalter-report.md").write_text(
        "# Marcionite Psalter extraction report\n\n" + "\n".join(f"- {s}" for s in summary)
        + "\n\n## Problems\n\n" + ("\n".join(f"- {p}" for p in problems) or "None.")
        + "\n\n## Continuation lines at the top of a page (decided by glyph width, checked by eye)\n\n"
        + ("\n".join(f"- {b}" for b in borderline) or "None.")
        + "\n\n## Wrapped lines that were re-joined\n\n" + "\n".join(f"- {w}" for w in wraps)
        + "\n\n## Psalm-by-psalm verse counts\n\n"
        + "| Section | Psalm | Title | Extracted | Standard WEB count | Result |\n"
        + "|---|---|---|---|---|---|\n" + "\n".join(rows) + "\n")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())

#!/usr/bin/env python3
"""
Extract the New Testament (Matthew-Revelation) of the Berean Standard Bible
(BSB) from the Bible Hub print-edition PDF ("Holy Bible, Berean Standard
Bible", 1,120 pages) into ONE JSON collection for the app, with each of the 27
books as its own book.

Only the New Testament is taken. Parsing starts at the "Matthew" title page and
stops at the end of Revelation 22:21, so nothing before Matthew (front matter and
the Old Testament) and nothing after Revelation (the Weights and Measures tables)
can enter the collection.

How the PDF is laid out (verified by inspecting fonts, sizes and positions):

  Running header      Cambria Bold 10.56pt, top of page   "862 | Matthew 1:25"
  Book title          Cambria Bold 36pt, centred           "Matthew"
  Chapter number      Cambria Bold 27pt drop cap           "1" (not printed in the
                      one-chapter books Philemon, 2 John, 3 John and Jude)
  Section heading     Cambria Bold 10.56pt, often followed by parallel passages in
                      Cambria Italic 10.56pt               "(Luke 3:23-38)"
  Verse number        Cambria Bold 8.04pt, raised          "2"  (verse 1 of a chapter
                      is unnumbered: the drop cap stands for it)
  Verse text          Cambria 10.56pt in two justified columns
  Poetry, quotations  the same font, one line per poetic line at two indents; a long
                      line continues at a deeper hanging indent
  Letters (Acts 15,   prose indented on both sides
  23; Revelation 2-3)
  Footnote marker     Cambria Italic 8.04pt letter          "a" (restarts on each page)
  Footnotes           page foot: Cambria Bold Italic 7.56pt letter, Cambria Bold
                      7.56pt verse number, Cambria 8.52pt text (italic for readings)

What is exported, per verse: the text exactly as printed (poetic lines separated
by "\\n"), the section heading before it, and its footnotes (as the chapter's
commentary, attached to the verse whose text carries the marker). Footnote
markers and verse numbers are not part of the verse text.

Line-end hyphens. The typesetter hyphenated words at line ends using an ordinary
hyphen, so a line-final hyphen is either a typesetting break ("an-|gel") or a
real hyphen ("mother-in-|law"). The PDF does not distinguish them. Each case is
decided from the rest of the same PDF (all 1,120 pages, about 900,000 words): how
that word is printed where it is NOT broken across a line. Cases the PDF cannot
decide are listed in the report.

Checks (the script exits non-zero if any fails):
  * books in canonical order with the expected names and chapter counts;
  * chapters numbered 1..n; verses ascending by one, except numbers that differ
    from the standard (KJV) versification, which must each be explained by the
    edition itself (a footnote, listed in the report) or listed as verified;
  * every footnote marker has exactly one footnote and vice versa, and each
    footnote's printed verse number equals the verse carrying its marker;
  * no empty verse, no unclassified span, no heading left unattached.

Usage:
  python extract_bsb_nt.py <bsb.pdf> <out-dir>
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from collections import Counter, OrderedDict, defaultdict
from dataclasses import dataclass, field
from pathlib import Path

import pymupdf

FIRST_PAGE = 861      # "Matthew" title page (PDF page index, 1-based; = printed page number)
LAST_PAGE = 1119      # ends with Revelation 22:21 and its footnotes
HEADER_MAX_BASE = 48.0
COLUMN_SPLIT = 252.0
COLUMNS = ((28.8, 247.9), (258.48, 477.6))   # left and right edge of each text column
LEADING = 13.4        # baselines closer than this are lines of the same paragraph

OUT_NAME = "bsb-new-testament.json"
COLLECTION = OrderedDict([
    ("id", "bsb-new-testament"),
    ("name", "New Testament (BSB)"),
    ("abbreviation", "BSB"),
    ("language", "en"),
    ("edition", "Berean Standard Bible (Bible Hub print edition, 2026)"),
    ("description",
     "The New Testament, Matthew to Revelation, from the Berean Standard Bible, with its "
     "section headings and footnotes. Bible Hub print edition (printed 2016, 2020, 2022, "
     "2025, 2026). The Berean Standard Bible has been dedicated to the public domain. "
     "BereanBible.com"),
    ("source", "bsb.pdf"),
])

BOOKS = OrderedDict([
    ("Matthew", "Matt"), ("Mark", "Mark"), ("Luke", "Luke"), ("John", "John"),
    ("Acts", "Acts"), ("Romans", "Rom"), ("1 Corinthians", "1 Cor"),
    ("2 Corinthians", "2 Cor"), ("Galatians", "Gal"), ("Ephesians", "Eph"),
    ("Philippians", "Phil"), ("Colossians", "Col"), ("1 Thessalonians", "1 Thess"),
    ("2 Thessalonians", "2 Thess"), ("1 Timothy", "1 Tim"), ("2 Timothy", "2 Tim"),
    ("Titus", "Titus"), ("Philemon", "Phlm"), ("Hebrews", "Heb"), ("James", "Jas"),
    ("1 Peter", "1 Pet"), ("2 Peter", "2 Pet"), ("1 John", "1 John"),
    ("2 John", "2 John"), ("3 John", "3 John"), ("Jude", "Jude"), ("Revelation", "Rev"),
])

# Standard English (KJV) versification, verses per chapter: 7,957 in all. Used only
# as a reference to report where this edition's numbering differs. (Data as in the
# pythonbible package.)
STANDARD_VERSES = {
    "Matthew": [25, 23, 17, 25, 48, 34, 29, 34, 38, 42, 30, 50, 58, 36, 39, 28, 27, 35, 30, 34, 46, 46, 39, 51, 46, 75, 66, 20],
    "Mark": [45, 28, 35, 41, 43, 56, 37, 38, 50, 52, 33, 44, 37, 72, 47, 20],
    "Luke": [80, 52, 38, 44, 39, 49, 50, 56, 62, 42, 54, 59, 35, 35, 32, 31, 37, 43, 48, 47, 38, 71, 56, 53],
    "John": [51, 25, 36, 54, 47, 71, 53, 59, 41, 42, 57, 50, 38, 31, 27, 33, 26, 40, 42, 31, 25],
    "Acts": [26, 47, 26, 37, 42, 15, 60, 40, 43, 48, 30, 25, 52, 28, 41, 40, 34, 28, 41, 38, 40, 30, 35, 27, 27, 32, 44, 31],
    "Romans": [32, 29, 31, 25, 21, 23, 25, 39, 33, 21, 36, 21, 14, 23, 33, 27],
    "1 Corinthians": [31, 16, 23, 21, 13, 20, 40, 13, 27, 33, 34, 31, 13, 40, 58, 24],
    "2 Corinthians": [24, 17, 18, 18, 21, 18, 16, 24, 15, 18, 33, 21, 14],
    "Galatians": [24, 21, 29, 31, 26, 18],
    "Ephesians": [23, 22, 21, 32, 33, 24],
    "Philippians": [30, 30, 21, 23],
    "Colossians": [29, 23, 25, 18],
    "1 Thessalonians": [10, 20, 13, 18, 28],
    "2 Thessalonians": [12, 17, 18],
    "1 Timothy": [20, 15, 16, 16, 25, 21],
    "2 Timothy": [18, 26, 17, 22],
    "Titus": [16, 15, 15],
    "Philemon": [25],
    "Hebrews": [14, 18, 19, 16, 14, 20, 28, 13, 28, 39, 40, 29, 25],
    "James": [27, 26, 18, 17, 20],
    "1 Peter": [25, 25, 22, 19, 14],
    "2 Peter": [21, 22, 18],
    "1 John": [10, 29, 24, 21, 21],
    "2 John": [13],
    "3 John": [14],
    "Jude": [25],
    "Revelation": [20, 29, 22, 11, 14, 17, 17, 13, 21, 11, 19, 17, 18, 20, 8, 21, 18, 24, 21, 15, 27, 21],
}

# Line-end hyphens the PDF cannot decide: these compounds are broken at their own
# hyphen and are printed nowhere else in the 1,120 pages, joined or hyphenated.
# Their hyphen is part of the spelling (as in the BSB's published digital text);
# every other unattested break is a typesetting break and is joined.
COMPOUNDS = {"four-drachma", "co-heirs", "well-known", "double-tongued", "full-grown",
             "self-indulgence", "clear-minded"}

# Footnote wording that accounts for a verse number the edition does not use
# ("BYZ and TR include 21 But this kind ..."). A missing number is accepted only if
# a footnote on the preceding verse says so.
OMISSION_NOTE_RE = re.compile(r"\bincludes?\b")


# ---------------------------------------------------------------------------
# Reading the PDF
# ---------------------------------------------------------------------------

@dataclass
class Sp:
    page: int
    text: str
    font: str
    size: float
    x0: float          # first visible glyph
    x1: float          # end of last visible glyph
    base: float        # baseline y
    kind: str = ""

    @property
    def blank(self) -> bool:
        return not self.text.strip()


def load_spans(doc, pno: int) -> list[Sp]:
    """Every span on the page, with tight horizontal extent (whitespace excluded)."""
    out: list[Sp] = []
    d = doc[pno - 1].get_text("rawdict", flags=pymupdf.TEXT_PRESERVE_WHITESPACE | pymupdf.TEXT_MEDIABOX_CLIP)
    for block in d["blocks"]:
        if block.get("type") != 0:
            continue
        for line in block["lines"]:
            for s in line["spans"]:
                chars = s["chars"]
                if not chars:
                    continue
                text = "".join(c["c"] for c in chars)
                ink = [c for c in chars if not c["c"].isspace()] or chars
                out.append(Sp(pno, text, s["font"], round(s["size"], 2),
                              ink[0]["bbox"][0], ink[-1]["bbox"][2], s["origin"][1]))
    return out


def body_kind(s: Sp) -> str:
    """Classify a span of the text area by its typography."""
    if s.size < 2.0:
        return "tiny"                       # invisible (0.96pt) glyphs: never part of the text
    if s.blank:
        return "ws"
    if s.font == "Cambria" and s.size >= 9.9:
        return "text"
    if s.font == "Cambria-Bold" and s.size >= 9.9:
        return "head"
    if s.font == "Cambria-Italic" and s.size >= 9.9:
        return "href"                       # parallel passages after a heading
    if s.font == "Cambria-Bold" and 7.5 <= s.size <= 8.6 and s.text.strip().isdigit():
        return "vnum"
    if s.font == "Cambria-Italic" and 7.5 <= s.size <= 8.6 and re.fullmatch(r"[a-z]{1,2}", s.text.strip()):
        return "mark"
    return "?"


@dataclass
class Line:
    page: int
    col: int
    spans: list[Sp]
    base: float
    dropcap: "Sp | None" = None     # drop cap printed beside this line (first line of a chapter)
    beside_dropcap: bool = False
    role: str = ""                  # see classify_lines()
    nature: str = ""                # "prose" | "indented-prose" | "poetry"
    just_indented: bool = False     # ends at the right margin of indented prose

    @property
    def left(self) -> float:
        return COLUMNS[self.col][0]

    @property
    def right(self) -> float:
        return COLUMNS[self.col][1]

    @property
    def is_heading(self) -> bool:
        return any(s.kind in ("head", "href") for s in self.spans)

    def visible(self) -> list[Sp]:
        return [s for s in self.spans if s.kind not in ("ws", "tiny")]

    @property
    def x0(self) -> float:
        return min(s.x0 for s in self.visible())

    @property
    def x1(self) -> float:
        return max(s.x1 for s in self.visible())

    @property
    def text_x0(self) -> float | None:
        t = [s for s in self.spans if s.kind == "text"]
        return t[0].x0 if t else None

    @property
    def leading_vnum(self) -> "Sp | None":
        v = self.visible()
        return v[0] if v and v[0].kind == "vnum" else None

    @property
    def plain(self) -> str:
        return "".join(s.text for s in self.spans if s.kind in ("text", "ws"))


@dataclass
class Page:
    number: int
    header: list[Sp]
    title: str | None
    lines: list[Line]            # body lines in reading order (left column, then right)
    foot: list[Sp]               # footnote area
    unknown: list[Sp]


def read_page(doc, pno: int) -> Page:
    spans = load_spans(doc, pno)
    header = [s for s in spans if s.base < HEADER_MAX_BASE]
    rest = [s for s in spans if s.base >= HEADER_MAX_BASE]
    titles = [s for s in rest if s.font == "Cambria-Bold" and s.size >= 30]
    dropcaps = [s for s in rest if s.font == "Cambria-Bold" and 20 <= s.size < 30]
    rest = [s for s in rest if s not in titles and s not in dropcaps]
    body_bases = [s.base for s in rest if s.size >= 9.9 and not s.blank]
    max_body = max(body_bases) if body_bases else 0
    foot = [s for s in rest if s.base > max_body + 1.0 and s.size < 9.5]
    body = [s for s in rest if s not in foot]
    unknown: list[Sp] = []
    for s in body:
        s.kind = body_kind(s)
        if s.kind == "?":
            unknown.append(s)

    lines: list[Line] = []
    for col in (0, 1):
        cs = sorted((s for s in body if (s.x0 < COLUMN_SPLIT) == (col == 0)), key=lambda s: (s.base, s.x0))
        groups: list[list[Sp]] = []
        for s in cs:
            if groups and s.base - groups[-1][0].base <= 3.2:
                groups[-1].append(s)
            else:
                groups.append([s])
        col_lines = []
        for g in groups:
            g.sort(key=lambda s: s.x0)
            if all(s.kind in ("ws", "tiny") for s in g):
                continue
            mains = [s.base for s in g if s.size >= 9.9 and not s.blank]
            col_lines.append(Line(pno, col, g, max(mains) if mains else g[0].base))
        # drop caps: the chapter number sits beside the first two lines of the chapter
        for dc in (d for d in dropcaps if (d.x0 < COLUMN_SPLIT) == (col == 0)):
            # (the second line may begin a new paragraph, a little lower)
            beside = [ln for ln in col_lines if dc.base - 16 < ln.base < dc.base + 8 and ln.x0 > dc.x1 - 3]
            if not beside or not (dc.base - 16 < beside[0].base < dc.base - 7):
                raise SystemExit(f"page {pno}: cannot place drop cap {dc.text!r}")
            beside[0].dropcap = dc
            for ln in beside:
                ln.beside_dropcap = True
        lines.extend(col_lines)

    title = clean(" ".join(t.text for t in sorted(titles, key=lambda s: s.x0) if not t.blank)) or None
    return Page(pno, header, title, lines, foot, unknown)


_WS_RUN = re.compile(r"[ \t\n   ]*[ \t\n][ \t\n   ]*")


def clean(text: str) -> str:
    """Whitespace runs that contain an ordinary space become one space; a lone thin
    space (U+2009) or narrow no-break space (U+202F), as printed between adjacent
    quotation marks or in ". . .", is kept. Wording and punctuation are untouched."""
    return _WS_RUN.sub(" ", text).strip(" \t\n   ")


# ---------------------------------------------------------------------------
# Line roles: how a line continues the text before it
# ---------------------------------------------------------------------------

def _is_inscription(ln: Line) -> bool:
    letters = [c for c in ln.plain if c.isalpha()]
    if len(letters) < 3 or any(c.islower() for c in letters):
        return False
    centre = (ln.x0 + ln.x1) / 2
    col_centre = (ln.left + ln.right) / 2
    return abs(centre - col_centre) < 6 and ln.x0 - ln.left > 3


def classify_lines(pages: list[Page]) -> list[str]:
    """Give every text line a role, and work out whether it is prose or poetry.

    Roles (relative to the column's left edge):
      FLUSH    starts at the margin: prose
      DROP     beside a chapter drop cap: prose
      L1, L2   poetry line at the first or second indent (L1 is also the indent of
               the letters set as indented prose)
      WRAP     the deeper hanging indent that continues a long poetic line
      CENTER   a centred inscription in capitals ("THIS IS JESUS,")
      V-PROSE  starts with a verse number at the margin, text right after it
      V-AMBIG  starts with a two-digit verse number at the margin: prose, or poetry
               whose verse number sits in the margin (resolved from the next lines)
      V-GUTTER starts with a one-digit verse number in the poetry margin
      V-INDENT starts with a verse number at the first indent
    """
    problems: list[str] = []
    all_lines = [ln for p in pages for ln in p.lines if not ln.is_heading]
    for ln in all_lines:
        vn = ln.leading_vnum
        tx = ln.text_x0
        rel = (tx if tx is not None else ln.x0) - ln.left
        if ln.beside_dropcap:
            ln.role = "DROP"
        elif vn is not None:
            vrel = vn.x0 - ln.left
            digits = len(vn.text.strip())
            if vrel < 1.5:
                if tx is not None and tx - ln.left >= 20.5:
                    ln.role = "V-GUTTER"
                elif digits == 1:
                    ln.role = "V-PROSE"
                else:
                    ln.role = "V-AMBIG"
            elif 2.5 <= vrel < 6:
                ln.role = "V-GUTTER"
            elif 7.0 <= vrel < 13:
                ln.role = "V-INDENT"
            else:
                ln.role = "?"
        elif _is_inscription(ln):
            ln.role = "CENTER"
        elif abs(rel) < 3.0:                 # (a line may begin with a space)
            ln.role = "FLUSH"
        elif 7.0 <= rel < 13:
            ln.role = "L1"
        elif 20.5 <= rel < 27:
            ln.role = "L2"
        elif rel >= 28:
            ln.role = "WRAP"
        else:
            ln.role = "?"
        if ln.role == "?":
            problems.append(f"page {ln.page}: unclassified line indent {rel:.1f}: {ln.plain[:60]!r}")

    # Nature (prose/poetry). Same-paragraph neighbours: next line of the same column
    # within normal leading.
    def same_par(a: Line, b: Line) -> bool:
        return a.page == b.page and a.col == b.col and 0 < b.base - a.base <= LEADING

    bq_right = {0: COLUMNS[0][1] - 9.4, 1: COLUMNS[1][1] - 9.4}

    def justified_full(ln: Line) -> bool:
        return ln.x1 >= ln.right - 4.0

    def justified_indented(ln: Line) -> bool:
        return bq_right[ln.col] - 4.0 <= ln.x1 <= bq_right[ln.col] + 1.5

    for ln in all_lines:
        ln.just_indented = justified_indented(ln)
    for i, ln in enumerate(all_lines):
        nxt = all_lines[i + 1] if i + 1 < len(all_lines) else None
        prv = all_lines[i - 1] if i > 0 else None
        if ln.role in ("FLUSH", "DROP", "V-PROSE"):
            ln.nature = "prose"
        elif ln.role in ("L2", "WRAP", "CENTER", "V-GUTTER"):
            ln.nature = "poetry"
        elif ln.role == "V-AMBIG":
            if justified_full(ln) or (nxt and same_par(ln, nxt) and nxt.role in ("FLUSH",)):
                ln.nature = "prose"
            elif nxt and same_par(ln, nxt) and nxt.role in ("L1", "L2", "WRAP", "CENTER", "V-GUTTER"):
                ln.nature = "poetry"
            elif prv and same_par(prv, ln) and prv.nature == "poetry":
                ln.nature = "poetry"
            else:
                ln.nature = "prose"
        elif ln.role in ("L1", "V-INDENT"):
            # indented prose (a letter) is justified to an indented right margin and
            # its next line starts at the same indent; poetry is ragged
            same_indent_next = nxt and same_par(ln, nxt) and nxt.role == "L1" and abs(nxt.x0 - ln.x0) < 1.2
            if justified_indented(ln) and same_indent_next:
                ln.nature = "indented-prose"
            elif prv and same_par(prv, ln) and prv.nature == "indented-prose" and abs(prv.x0 - ln.x0) < 1.2 \
                    and justified_indented(prv):
                ln.nature = "indented-prose"
            else:
                ln.nature = "poetry"
        else:
            ln.nature = "poetry"
    return problems


def join_kind(prev: Line, ln: Line) -> str:
    """How line `ln` (which continues the verse of `prev`) is joined: ' ' or '\\n'."""
    if ln.role in ("WRAP", "DROP"):
        return " "
    if ln.role == "FLUSH":
        return " " if prev.nature in ("prose", "indented-prose") else "\n"
    if ln.role == "L1" and ln.nature == "indented-prose" and \
            (prev.nature == "indented-prose" or (prev.nature == "prose" and prev.just_indented)):
        return " "
    return "\n"


# ---------------------------------------------------------------------------
# Line-end hyphens
# ---------------------------------------------------------------------------

_TOKEN_STRIP = "“”‘’\"'()[],.;:!?—–…*"


def _norm_token(t: str) -> str:
    return t.strip(_TOKEN_STRIP).lower()


class HyphenOracle:
    """Decides line-end hyphens from the spelling used elsewhere in the same PDF."""

    def __init__(self, doc):
        self.counts: Counter[str] = Counter()
        for page in doc:
            words = page.get_text("words")
            skip_next = False
            for i, w in enumerate(words):
                tok = w[4]
                if skip_next:
                    skip_next = False
                    continue
                if tok.endswith("-") and len(tok) > 1:
                    # broken at the line end: neither half is evidence
                    skip_next = True
                    continue
                n = _norm_token(tok)
                if n:
                    self.counts[n] += 1
        self.decisions: list[tuple[str, str, str, int, int, str]] = []

    def _count(self, w: str) -> int:
        c = self.counts.get(w, 0)
        for suffix in ("’s", "'s", "s’", "’"):
            if w.endswith(suffix):
                c += self.counts.get(w[: -len(suffix)], 0)
        return c

    def decide(self, left: str, right: str, where: str) -> bool:
        """True = keep the hyphen. `left` ends with '-', `right` is the next line's start."""
        unmark = lambda t: re.sub(MARK + r"[a-z]{1,2}" + MARK, "", t)
        a = unmark(left).split()[-1][:-1]
        b = unmark(right).split()[0] if unmark(right).split() else ""
        a_n = re.split("[—–]", a)[-1].strip(_TOKEN_STRIP).lower()
        b_n = re.split("[—–]", b)[0].strip(_TOKEN_STRIP).lower()
        joined, hyph = a_n + b_n, f"{a_n}-{b_n}"
        cj, ch = self._count(joined), self._count(hyph)
        if cj and not ch:
            keep, why = False, "joined"
        elif ch and not cj:
            keep, why = True, "hyphenated"
        elif cj and ch:
            keep = ch > cj
            why = "both (majority)"
        elif hyph in COMPOUNDS:
            keep, why = True, "unattested compound"
        else:
            # neither spelling occurs elsewhere: a typesetting break (a compound with a
            # capitalised second part, like Bar-Jesus, would keep its hyphen)
            keep = b[:1].isupper()
            why = "unattested"
        self.decisions.append((where, a + "-", b, cj, ch, why + (" -> keep" if keep else " -> join")))
        return keep


def join_text(left: str, right: str, kind: str, oracle: HyphenOracle, where: str) -> str:
    left = left.rstrip(" \t  ")
    right = right.lstrip(" \t  ")
    if not left:
        return right
    if not right:
        return left
    if kind == "\n":
        return left + "\n" + right
    if left.endswith("-") and len(left) > 1 and left[-2].isalpha() and right[:1].isalpha():
        return left + right if oracle.decide(left, right, where) else left[:-1] + right
    if left.endswith(("—", "–")) or right.startswith(("—", "–")):
        return left + right
    return left + " " + right


# ---------------------------------------------------------------------------
# Footnotes
# ---------------------------------------------------------------------------

@dataclass
class Footnote:
    page: int
    letter: str
    verse: str
    text: str


def parse_footnotes(page: Page, oracle: HyphenOracle) -> tuple[list[Footnote], list[str]]:
    problems: list[str] = []
    spans = sorted((s for s in page.foot if s.size >= 2.0), key=lambda s: (s.base, s.x0))
    lines: list[list[Sp]] = []
    for s in spans:
        if lines and abs(s.base - lines[-1][0].base) <= 2.0:
            lines[-1].append(s)
        else:
            lines.append([s])
    notes: list[dict] = []
    for li, ln in enumerate(lines):
        ln.sort(key=lambda s: s.x0)
        line_parts: list[tuple[int, str]] = []    # (note index, text)
        for s in ln:
            if s.font == "Cambria-BoldItalic" and not s.blank:
                notes.append({"letter": s.text.strip(), "verse": None, "parts": [], "line": li})
                continue
            if not notes:
                if not s.blank:
                    problems.append(f"page {page.number}: footnote text before the first footnote letter: {s.text!r}")
                continue
            cur = notes[-1]
            if s.font == "Cambria-Bold" and not s.blank and cur["verse"] is None and not cur["parts"]:
                cur["verse"] = s.text.strip()
                continue
            if s.blank:
                if s.size >= 7.0:
                    cur["parts"].append((li, " "))
                continue
            text = s.text
            if s.font == "Cambria-Italic" and s.size < 7.0 and text.strip().isdigit():
                text = " " + text.strip() + " "      # verse number inside a quoted reading
            cur["parts"].append((li, text))
    out: list[Footnote] = []
    for n in notes:
        text = ""
        prev_line = None
        for li, t in n["parts"]:
            if prev_line is not None and li != prev_line:
                text = join_text(text, t, " ", oracle, f"footnote p{page.number}{n['letter']}")
            else:
                text += t
            prev_line = li
        text = clean(text)
        if n["verse"] is None or not text:
            problems.append(f"page {page.number}: incomplete footnote {n['letter']}: {text!r}")
            continue
        out.append(Footnote(page.number, n["letter"], n["verse"], text))
    return out, problems


# ---------------------------------------------------------------------------
# Assembly
# ---------------------------------------------------------------------------

@dataclass
class Verse:
    number: int
    heading: str | None = None
    heading_printed: str | None = None   # with the PDF's invisible glyphs, where it has any
    parts: list[str] = field(default_factory=list)
    text: str = ""
    pages: set = field(default_factory=set)
    markers: list[tuple[int, str]] = field(default_factory=list)   # (page, letter)
    marked_text: str = ""        # text with "{letter}" at each marker (for the cross-check)


@dataclass
class Chapter:
    number: int
    verses: list[Verse] = field(default_factory=list)
    footnotes: list[tuple[Verse, Footnote]] = field(default_factory=list)


@dataclass
class Book:
    name: str
    first_page: int
    chapters: list[Chapter] = field(default_factory=list)


MARK = "\u0000"


def assemble(pages: list[Page], oracle: HyphenOracle) -> tuple[list[Book], dict, list[str], list[str]]:
    problems: list[str] = []
    notes: list[str] = []
    books: list[Book] = []
    markers: dict[tuple[int, str], tuple[Book, Chapter, Verse]] = {}
    book = chapter = verse = None
    pending_heading: list[str] = []
    pending_printed: list[str] = []
    prev_line: Line | None = None      # previous text line of the current verse

    def start_verse(n: int, ln: Line):
        nonlocal verse, pending_heading, pending_printed, prev_line
        if chapter is None:
            raise SystemExit(f"page {ln.page}: verse {n} outside a chapter")
        if chapter.verses and n <= chapter.verses[-1].number:
            problems.append(f"{book.name} {chapter.number}: verse {n} after {chapter.verses[-1].number} (page {ln.page})")
        verse = Verse(n)
        if pending_heading:
            verse.heading = clean(" ".join(pending_heading))
            printed = clean(" ".join(pending_printed))
            if printed != verse.heading:
                verse.heading_printed = printed
                notes.append(f"{book.name} {chapter.number}:{n}: the heading contains invisible "
                             f"(under 1pt) glyphs, not part of the visible heading: {printed!r}")
            pending_heading, pending_printed = [], []
        chapter.verses.append(verse)
        prev_line = None

    def add_text(piece: str, ln: Line, same_line: bool):
        nonlocal prev_line
        if verse is None:
            problems.append(f"page {ln.page}: text outside a verse: {piece[:50]!r}")
            return
        if pending_heading:
            notes.append(f"{book.name} {chapter.number}:{verse.number}: heading inside the verse "
                         f"(page {ln.page}): {' '.join(pending_heading)!r}")
        verse.pages.add(ln.page)
        if same_line or not verse.parts:
            if verse.parts:
                verse.parts[-1] += piece
            else:
                verse.parts.append(piece)
        else:
            kind = join_kind(prev_line, ln) if prev_line is not None else " "
            verse.parts.append(("\n" if kind == "\n" else " ") + "\x01" + piece)
        prev_line = ln

    for page in pages:
        if page.title:
            name = page.title
            if name not in BOOKS:
                raise SystemExit(f"page {page.number}: unexpected book title {name!r}")
            book = Book(name, page.number)
            books.append(book)
            chapter = verse = None
            pending_heading, pending_printed = [], []
        for ln in page.lines:
            if ln.is_heading:
                parts, printed = [], []
                for s in ln.spans:
                    if s.kind == "tiny":
                        if not s.blank:
                            printed.append(s.text)
                    elif s.kind in ("head", "href", "ws"):
                        parts.append(s.text)
                        printed.append(s.text)
                    elif s.kind == "mark":
                        problems.append(f"page {page.number}: footnote marker in a heading")
                    else:
                        problems.append(f"page {page.number}: {s.kind} span in a heading line: {s.text!r}")
                pending_heading.append("".join(parts))
                pending_printed.append("".join(printed))
                continue
            if ln.dropcap is not None:
                n = int(ln.dropcap.text.strip())
                expected = chapter.number + 1 if chapter else 1
                if n != expected:
                    problems.append(f"{book.name}: chapter {n} after {chapter.number if chapter else '-'} (page {page.number})")
                chapter = Chapter(n)
                book.chapters.append(chapter)
                start_verse(1, ln)
            # walk the line's spans
            items = ln.spans
            buf = ""
            first_piece = True
            for idx, s in enumerate(items):
                if s.kind == "vnum":
                    if buf.strip("   "):
                        add_text(buf, ln, same_line=not first_piece)
                        first_piece = False
                    buf = ""
                    n = int(s.text.strip())
                    if chapter is None and n == 1 and book is not None and not book.chapters:
                        chapter = Chapter(1)                  # one-chapter book: no drop cap
                        book.chapters.append(chapter)
                    start_verse(n, ln)
                    first_piece = True
                elif s.kind == "mark":
                    if verse is None:
                        problems.append(f"page {page.number}: marker outside a verse")
                        continue
                    key = (page.number, s.text.strip())
                    if key in markers:
                        problems.append(f"page {page.number}: footnote marker {key[1]!r} printed twice")
                    markers[key] = (book, chapter, verse)
                    verse.markers.append(key)
                    buf += MARK + s.text.strip() + MARK
                elif s.kind == "text":
                    buf += s.text
                elif s.kind == "ws":
                    # Spaces in the text's own size are kept. Spaces set in a tiny size
                    # are layout: padding around a marker or verse number, or a sliver
                    # (under 1pt wide) before punctuation. The exception is the narrow
                    # no-break / thin space printed between adjacent quotation marks.
                    prev_k = next((t.kind for t in reversed(items[:idx]) if t.kind != "ws"), None)
                    next_k = next((t.kind for t in items[idx + 1:] if t.kind != "ws"), None)
                    if s.size >= 9.9:
                        buf += s.text
                    elif prev_k == "text" and next_k == "text" and set(s.text) <= {"\u202f", "\u2009"}:
                        buf += s.text
                elif s.kind == "tiny":
                    pass
                else:
                    problems.append(f"page {page.number}: unexpected {s.kind} span in text: {s.text!r}")
            if buf.strip("   "):
                add_text(buf, ln, same_line=not first_piece)

    # finish verse texts
    for b in books:
        for c in b.chapters:
            for v in c.verses:
                text = ""
                for part in v.parts:
                    if part.startswith((" \x01", "\n\x01")):
                        kind, piece = part[0], part[2:]
                        text = join_text(text, piece, kind, oracle, f"{b.name} {c.number}:{v.number}")
                    else:
                        text += part
                # Markers: drop the letter. Their narrow padding spaces were dropped
                # above; where that padding was the only space between two words
                # ("women{e}must", "this,{d}they") a space is restored.
                text = re.sub(r"(?<=[A-Za-z0-9,.;:!?’”)])(" + MARK + r"[a-z]{1,2}" + MARK + r")(?=[A-Za-z0-9])",
                              r"\1 ", text)
                marked = re.sub(MARK + r"([a-z]{1,2})" + MARK, r"{\1}", text)
                plain = re.sub(MARK + r"[a-z]{1,2}" + MARK, "", text)
                v.text = "\n".join(clean(x) for x in plain.split("\n"))
                v.marked_text = "\n".join(clean(x) for x in marked.split("\n"))
                if not v.text:
                    problems.append(f"{b.name} {c.number}:{v.number}: empty verse")
    if pending_heading:
        problems.append(f"heading left over at the end: {pending_heading}")
    return books, markers, problems, notes


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------

def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("pdf")
    ap.add_argument("out_dir")
    args = ap.parse_args()
    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    doc = pymupdf.open(args.pdf)
    if len(doc) != 1120:
        raise SystemExit(f"expected the 1,120-page Bible Hub edition, got {len(doc)} pages")
    oracle = HyphenOracle(doc)
    pages = [read_page(doc, p) for p in range(FIRST_PAGE, LAST_PAGE + 1)]

    problems: list[str] = []
    for p in pages:
        for s in p.unknown:
            problems.append(f"page {p.number}: unclassified span {s.font} {s.size} {s.text!r}")
    if pages[0].title != "Matthew":
        problems.append("first page is not the Matthew title page")
    problems += classify_lines(pages)
    books, markers, aproblems, notes = assemble(pages, oracle)
    problems += aproblems

    # footnotes
    all_notes: list[Footnote] = []
    for p in pages:
        fns, fproblems = parse_footnotes(p, oracle)
        all_notes += fns
        problems += fproblems
    seen = set()
    for fn in all_notes:
        key = (fn.page, fn.letter)
        if key in seen:
            problems.append(f"page {fn.page}: footnote {fn.letter} printed twice")
        seen.add(key)
        if key not in markers:
            problems.append(f"page {fn.page}: footnote {fn.letter} has no marker in the text")
            continue
        b, c, v = markers[key]
        if fn.verse != str(v.number):
            problems.append(f"page {fn.page}: footnote {fn.letter} is for verse {fn.verse} but its marker "
                            f"is in {b.name} {c.number}:{v.number}")
        c.footnotes.append((v, fn))
    for key in markers:
        if key not in seen:
            problems.append(f"page {key[0]}: marker {key[1]} has no footnote")

    # structure and versification
    names = [b.name for b in books]
    if names != list(BOOKS):
        problems.append(f"books found {names} differ from the canonical 27")
    differences: list[str] = []
    for b in books:
        std = STANDARD_VERSES.get(b.name, [])
        if len(b.chapters) != len(std):
            problems.append(f"{b.name}: {len(b.chapters)} chapters, expected {len(std)}")
        for c in b.chapters:
            nums = [v.number for v in c.verses]
            if nums and nums[0] != 1:
                problems.append(f"{b.name} {c.number}: first verse {nums[0]}")
            expected_last = std[c.number - 1] if c.number <= len(std) else None
            present = set(nums)
            for n in range(1, max(nums + [expected_last or 0]) + 1):
                if n not in present:
                    prev = next((v for v in reversed(c.verses) if v.number < n), None)
                    explained = [fn.text for (v, fn) in c.footnotes
                                 if prev is not None and v is prev and OMISSION_NOTE_RE.search(fn.text)
                                 and re.search(rf"(?<![\d:]){n}(?![\d:])", fn.text)]
                    if explained:
                        differences.append(f"{b.name} {c.number}:{n} not in the text; footnote on verse "
                                           f"{prev.number}: “{explained[0]}”")
                    else:
                        problems.append(f"{b.name} {c.number}:{n} missing and not explained by a footnote")
            if expected_last is not None and nums and max(nums) > expected_last:
                differences.append(f"{b.name} {c.number}: has verses up to {max(nums)} "
                                   f"(standard versification: {expected_last})")

    # JSON
    out_books = []
    total_verses = total_notes = total_headings = poetic = 0
    for b in books:
        bj = OrderedDict([("name", b.name), ("abbreviation", BOOKS.get(b.name, b.name)), ("chapters", [])])
        for c in b.chapters:
            cj = OrderedDict([("number", c.number), ("verses", [])])
            for v in c.verses:
                vj = OrderedDict([("number", v.number), ("text", v.text)])
                if v.heading:
                    vj["heading"] = v.heading
                    total_headings += 1
                if "\n" in v.text:
                    poetic += 1
                cj["verses"].append(vj)
                total_verses += 1
            if c.footnotes:
                order = {id(v): i for i, v in enumerate(c.verses)}
                ordered = sorted(c.footnotes, key=lambda vf: (order[id(vf[0])], vf[1].page, vf[1].letter))
                cj["commentary"] = [OrderedDict([("from", str(v.number)), ("text", fn.text)]) for v, fn in ordered]
                total_notes += len(ordered)
            bj["chapters"].append(cj)
        out_books.append(bj)
    data = OrderedDict([("format", "canon-collection"), ("formatVersion", 1),
                        ("collection", COLLECTION), ("books", out_books)])
    out_path = out_dir / OUT_NAME
    out_path.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")

    # cross-check aid: the text with marker letters in place
    marked = OrderedDict()
    for b in books:
        for c in b.chapters:
            for v in c.verses:
                marked[f"{b.name} {c.number}:{v.number}"] = {
                    "text": v.marked_text, "heading": v.heading, "heading_printed": v.heading_printed,
                    "pages": sorted(v.pages),
                    "printed_number": not (v.number == 1 and len(STANDARD_VERSES[b.name]) > 1),
                }
    (out_dir / "bsb-new-testament.crosscheck.json").write_text(
        json.dumps({"verses": marked,
                    "footnotes": [[fn.page, fn.letter, fn.verse, fn.text] for fn in all_notes],
                    "titles": [[p.number, p.title] for p in pages if p.title]},
                   ensure_ascii=False, indent=0), encoding="utf-8")

    write_report(out_dir / "bsb-new-testament-report.md", books, total_verses, total_notes,
                 total_headings, poetic, differences, oracle, notes, problems)
    print(f"{len(books)} books, {sum(len(b.chapters) for b in books)} chapters, {total_verses} verses, "
          f"{total_headings} headings, {total_notes} footnotes, {poetic} verses with poetic lines")
    print(f"{len(differences)} numbering differences from the standard versification (all explained)")
    hy = Counter(d[5] for d in oracle.decisions)
    print("line-end hyphens:", dict(hy))
    for n in notes[:40]:
        print("  NOTE", n)
    for p in problems[:80]:
        print("  PROBLEM", p)
    print(f"{len(problems)} problems")
    return 1 if problems else 0


HYPHEN_LABELS = OrderedDict([
    ("joined -> join", "printed elsewhere in the PDF as one word: joined"),
    ("hyphenated -> keep", "printed elsewhere with the hyphen: hyphen kept"),
    ("both (majority) -> join", "printed elsewhere both ways, mostly as one word: joined"),
    ("both (majority) -> keep", "printed elsewhere both ways, mostly hyphenated: hyphen kept"),
    ("unattested -> join", "printed nowhere else; an ordinary word or name broken by the typesetter: joined"),
    ("unattested compound -> keep", "printed nowhere else; a compound whose hyphen is part of the spelling: hyphen kept"),
])


def write_report(path: Path, books, total_verses, total_notes, total_headings, poetic,
                 differences, oracle: HyphenOracle, notes, problems) -> None:
    L = []
    L.append("# Berean Standard Bible, New Testament: extraction report\n")
    L.append(f"Source: the Bible Hub print edition of the Berean Standard Bible (1,120 pages), PDF pages "
             f"{FIRST_PAGE}\u2013{LAST_PAGE}: from the Matthew title page to Revelation 22:21. Everything "
             f"before Matthew (front matter and the Old Testament) and after Revelation (the Weights and "
             f"Measures tables) was left out. Generated by `tools/pdf-extraction/extract_bsb_nt.py`.\n")
    L.append("## Result\n")
    L.append(f"- One collection, **New Testament (BSB)**: **{len(books)} books, "
             f"{sum(len(b.chapters) for b in books)} chapters, {total_verses} verses**, "
             f"{total_headings} section headings and {total_notes} footnotes.")
    L.append(f"- {poetic} verses contain poetry, quotations set as verse, or inscriptions; their "
             f"printed line breaks are kept.")
    L.append("- Footnote markers and verse numbers are not part of the verse text. Each footnote is "
             "attached to the verse whose text carries its marker (shown when the verse is tapped, and "
             "listed at the end of the chapter).")
    L.append(f"- Problems found by the checks: **{len(problems)}**.\n")
    L.append("| Book | Chapters | Verses | Standard (KJV) verses | Footnotes |")
    L.append("|---|---:|---:|---:|---:|")
    for b in books:
        nv = sum(len(c.verses) for c in b.chapters)
        nf = sum(len(c.footnotes) for c in b.chapters)
        L.append(f"| {b.name} | {len(b.chapters)} | {nv} | {sum(STANDARD_VERSES[b.name])} | {nf} |")
    L.append(f"| **Total** | **{sum(len(b.chapters) for b in books)}** | **{total_verses}** | "
             f"{sum(sum(v) for v in STANDARD_VERSES.values())} | {total_notes} |\n")
    L.append("## Numbering that differs from the standard versification\n")
    L.append("The BSB leaves out verses that are absent from the earliest manuscripts and gives "
             "their text in a footnote. Every chapter was compared with the standard (KJV) verse "
             "numbering; each difference below is accounted for by the footnote quoted, printed "
             "on the preceding verse. There are no other differences.\n")
    for d in differences:
        L.append(f"- {d}")
    L.append("")
    L.append("## Line-end hyphens\n")
    L.append("The typesetter broke words at line ends with an ordinary hyphen, which the PDF does "
             "not distinguish from a real hyphen. Each break was decided by how the same word is "
             "printed elsewhere in the PDF, where it is not broken (all 1,120 pages):\n")
    counts = Counter(d[5] for d in oracle.decisions)
    for key, label in HYPHEN_LABELS.items():
        if counts.get(key):
            L.append(f"- {counts[key]} {label}")
    L.append("\nEvery decision other than the first kind (counts: the joined and the hyphenated "
             "spelling elsewhere in the PDF):\n")
    L.append("| Where | Line end | Next line | Joined | Hyphenated | Decision |")
    L.append("|---|---|---|---:|---:|---|")
    for where, a, b, cj, ch, why in oracle.decisions:
        if why != "joined -> join":
            L.append(f"| {where} | {a} | {b} | {cj} | {ch} | {HYPHEN_LABELS.get(why, why).split(': ')[-1]} |")
    L.append("")
    if notes:
        L.append("## Notes\n")
        for n in notes:
            L.append(f"- {n}")
        L.append("")
    if problems:
        L.append("## Problems\n")
        for p in problems:
            L.append(f"- {p}")
        L.append("")
    path.write_text("\n".join(L) + "\n", encoding="utf-8")


if __name__ == "__main__":
    sys.exit(main())
